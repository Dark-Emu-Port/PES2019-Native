package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel

/** Diagnóstico somente: não executa código, não resolve imports ou relocations. */
object PeImageMappingTest {
    private const val LIMIT = 384L * 1024 * 1024
    private data class Section(val name: String, val va: Long, val virtual: Long,
                               val raw: Long, val offset: Long)
    private fun u16(f: RandomAccessFile, p: Long): Int {
        f.seek(p); return f.readUnsignedByte() or (f.readUnsignedByte() shl 8)
    }
    private fun u32(f: RandomAccessFile, p: Long): Long {
        return u16(f,p).toLong() or (u16(f,p+2).toLong() shl 16)
    }
    private fun executable(context: Context, tree: Uri): Uri {
        val id = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        context.contentResolver.query(children, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == "PES2019.exe")
                return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
        }
        error("PES2019.exe não encontrado na pasta selecionada.")
    }
    fun run(context: Context, tree: Uri): Pair<Boolean, String> {
        val started = android.os.SystemClock.elapsedRealtime()
        var source: File? = null
        var image: File? = null
        val log = StringBuilder("PES 2019 NATIVE\nMAPEAMENTO DE SEÇÕES PE (DIAGNÓSTICO)\n========================================\n")
        var ok = false
        try {
            val uri = executable(context, tree)
            val srcFile = File.createTempFile("pes_pe_src_", ".tmp", context.cacheDir)
            source = srcFile
            val input = context.contentResolver.openInputStream(uri) ?: error("Não foi possível abrir o executável.")
            input.use { src -> srcFile.outputStream().use { dst ->
                val buf = ByteArray(65536); var total = 0L
                while (true) {
                    val n = src.read(buf); if (n < 0) break
                    total += n; require(total <= LIMIT) { "Arquivo excede 384 MiB." }
                    dst.write(buf,0,n)
                }
            } }
            RandomAccessFile(srcFile, "r").use { f ->
                val length = f.length()
                require(length >= 64 && u16(f,0) == 0x5a4d) { "Cabeçalho MZ inválido." }
                val pe = u32(f,0x3c)
                require(pe >= 64 && pe + 24 <= length && u32(f,pe) == 0x4550L) { "Cabeçalho PE inválido." }
                require(u16(f,pe+4) == 0x8664) { "Esperado PE x86-64." }
                val count = u16(f,pe+6); val optSize = u16(f,pe+20).toLong()
                val opt = pe+24; val table = opt+optSize
                require(count in 1..96 && optSize >= 112 && table + count*40L <= length) { "Tabela de seções inválida." }
                require(u16(f,opt) == 0x20b) { "Esperado PE32+." }
                val entry = u32(f,opt+16); val size = u32(f,opt+56); val headers = u32(f,opt+60)
                require(size in 1..LIMIT && headers >= table+count*40L && headers <= size && headers <= length) { "Tamanho de imagem/cabeçalho inválido ou acima do limite de 384 MiB." }
                val sections = (0 until count).map { i ->
                    val p = table+i*40L; val name = ByteArray(8); f.seek(p); f.readFully(name)
                    Section(String(name, Charsets.US_ASCII).trimEnd('\u0000'), u32(f,p+12), u32(f,p+8), u32(f,p+16), u32(f,p+20))
                }
                var end = headers
                for (s in sections.sortedBy { it.va }) {
                    val span = maxOf(s.virtual,s.raw)
                    if (span == 0L) continue
                    require(s.va >= end && s.va + span <= size) { "Limites ou sobreposição virtual: ${s.name}" }
                    require(s.raw == 0L || (s.offset >= headers && s.offset+s.raw <= length)) { "Dados fora do arquivo: ${s.name}" }
                    end = s.va+span
                }
                require(entry < size && sections.any { entry >= it.va && entry < it.va+maxOf(it.virtual,it.raw) }) { "Entry point fora das seções." }
                log.append("Arquivo: PES2019.exe\nImagem: $size bytes\nCabeçalhos: $headers bytes\nSeções: $count\nEntry RVA: 0x${entry.toString(16)}\n\n")
                val imgFile = File.createTempFile("pes_pe_img_", ".tmp", context.cacheDir)
                image = imgFile
                RandomAccessFile(imgFile,"rw").use { out ->
                    out.setLength(size)
                    val mem = out.channel.map(FileChannel.MapMode.READ_WRITE,0,size)
                    val buf = ByteArray(65536); val check = ByteArray(65536)
                    fun copyAndCheck(from: Long, to: Long, bytes: Long) {
                        var pos = 0L
                        while (pos < bytes) {
                            val n = minOf(buf.size.toLong(),bytes-pos).toInt()
                            f.seek(from+pos); f.readFully(buf,0,n)
                            mem.position((to+pos).toInt()); mem.put(buf,0,n)
                            mem.position((to+pos).toInt()); mem.get(check,0,n)
                            for (j in 0 until n) require(buf[j] == check[j]) { "Falha na verificação de cópia." }
                            pos += n
                        }
                    }
                    copyAndCheck(0,0,headers)
                    for (s in sections) {
                        if (s.raw > 0) copyAndCheck(s.offset,s.va,s.raw)
                        var p = s.raw
                        while (p < s.virtual) {
                            val n = minOf(buf.size.toLong(),s.virtual-p).toInt()
                            mem.position((s.va+p).toInt()); mem.get(check,0,n)
                            for (j in 0 until n) require(check[j] == 0.toByte()) { "Área não zerada: ${s.name}" }
                            p += n
                        }
                        log.append("${s.name}: RVA=0x${s.va.toString(16)} virtual=${s.virtual} raw=${s.raw} offset=${s.offset} OK\n")
                    }
                    // O arquivo temporário novo é zerado pelo sistema; o mapeamento é descartado pelo GC.
                }
            }
            ok = true
        } catch (e: Exception) {
            log.append("\nErro: ${e.message ?: e.javaClass.simpleName}\n")
        } catch (e: OutOfMemoryError) {
            log.append("\nMemória insuficiente para o mapeamento.\n")
        } finally {
            val removedImage = image?.delete() ?: true
            val removedSource = source?.delete() ?: true
            log.append("\nTemporários removidos: ${if (removedImage && removedSource) "SIM" else "NÃO"}\n")
            if (!removedImage || !removedSource) ok = false
        }
        log.append("Tempo: ${android.os.SystemClock.elapsedRealtime()-started} ms\nRESULTADO: ${if (ok) "APROVADO" else "REPROVADO"}\n")
        return ok to log.toString()
    }
}
