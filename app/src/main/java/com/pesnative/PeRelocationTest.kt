package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.RandomAccessFile

object PeRelocationTest {
    private data class Section(val rva: Long, val virtualSize: Long,
                               val raw: Long, val rawSize: Long)

    fun run(context: Context, tree: Uri): Pair<Boolean, String> {
        val file = File.createTempFile("pes_reloc_", ".tmp", context.cacheDir)
        try {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(
                tree, DocumentsContract.getTreeDocumentId(tree))
            val resolver = context.contentResolver
            var target: Uri? = null
            resolver.query(children, arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            ), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    if (c.getString(1).equals("PES2019.exe", true)) {
                        target = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
                        break
                    }
                }
            }
            val uri = target ?: error("PES2019.exe não encontrado na pasta.")
            val input = resolver.openInputStream(uri) ?: error("Não foi possível abrir o arquivo.")
            input.use { src ->
                file.outputStream().use { dst ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        total += n
                        require(total <= 512L * 1024 * 1024) { "Arquivo acima do limite de 512 MB." }
                        dst.write(buf, 0, n)
                    }
                }
            }
            return RandomAccessFile(file, "r").use { inspect(it) }
        } catch (e: Exception) {
            return false to "PES 2019 NATIVE\nVALIDAÇÃO DE RELOCAÇÕES PE\n\nERRO: ${e.message ?: "Falha de leitura"}"
        } finally {
            file.delete()
        }
    }

    private fun inspect(f: RandomAccessFile): Pair<Boolean, String> {
        val length = f.length()
        fun u16(pos: Long): Int {
            require(pos >= 0 && pos <= length - 2) { "Leitura fora do arquivo." }
            f.seek(pos)
            return f.readUnsignedByte() or (f.readUnsignedByte() shl 8)
        }
        fun u32(pos: Long): Long = u16(pos).toLong() or (u16(pos + 2).toLong() shl 16)
        require(u16(0) == 0x5a4d) { "Assinatura MZ inválida." }
        val pe = u32(0x3c)
        require(u32(pe) == 0x4550L) { "Assinatura PE inválida." }
        val machine = u16(pe + 4)
        val count = u16(pe + 6)
        val optSize = u16(pe + 20)
        val opt = pe + 24
        require(machine == 0x8664 && u16(opt) == 0x20b) { "Esperado PE32+ AMD64." }
        require(optSize >= 112 && count in 1..96) { "Cabeçalho PE inválido." }
        val imageSize = u32(opt + 56)
        val headers = u32(opt + 60)
        val dirs = u32(opt + 108)
        val table = opt + optSize
        require(table + count * 40L <= length) { "Tabela de seções incompleta." }
        val sections = (0 until count).map { i ->
            val p = table + i * 40L
            Section(u32(p + 12), u32(p + 8), u32(p + 20), u32(p + 16))
        }
        val report = StringBuilder("PES 2019 NATIVE\nVALIDAÇÃO DE RELOCAÇÕES PE\n========================================\n")
        report.appendLine("Arquivo: PES2019.exe")
        report.appendLine("Formato: PE32+ / AMD64")
        if (dirs <= 5) {
            report.appendLine("Diretório de relocações: AUSENTE")
            report.appendLine("RESULTADO: NÃO APLICÁVEL")
            return false to report.toString()
        }
        require(optSize >= 112 + 6 * 8) { "Diretório fora do cabeçalho opcional." }
        val rva = u32(opt + 112 + 5 * 8)
        val size = u32(opt + 112 + 5 * 8 + 4)
        if (rva == 0L && size == 0L) {
            report.appendLine("Diretório de relocações: AUSENTE")
            report.appendLine("RESULTADO: NÃO APLICÁVEL")
            return false to report.toString()
        }
        report.appendLine("Diretório de relocações: PRESENTE")
        report.appendLine("RVA: 0x${rva.toString(16)}")
        report.appendLine("Tamanho: $size bytes")
        require(rva != 0L && size >= 8 && rva + size <= imageSize) { "Diretório fora da imagem." }
        fun offset(r: Long, n: Long): Long {
            require(n >= 0 && r >= 0 && r + n <= imageSize) { "RVA fora da imagem." }
            if (r < headers && r + n <= headers && r + n <= length) return r
            val s = sections.firstOrNull { r >= it.rva && r - it.rva < it.rawSize &&
                r - it.rva + n <= it.rawSize }
                ?: error("Diretório não mapeado em dados do arquivo.")
            val pos = s.raw + r - s.rva
            require(pos + n <= length) { "Dados fora do arquivo." }
            return pos
        }
        val start = offset(rva, size)
        report.appendLine("Offset: $start")
        var pos = 0L
        var blocks = 0
        var dir64 = 0L
        var absolute = 0L
        var unknown = 0L
        var invalid = 0L
        while (pos < size) {
            require(size - pos >= 8) { "Cabeçalho de bloco incompleto." }
            val page = u32(start + pos)
            val block = u32(start + pos + 4)
            require(block >= 8 && block % 2 == 0L && block <= size - pos) {
                "Tamanho de bloco inválido no offset $pos."
            }
            require(page % 4096 == 0L) { "RVA de página desalinhado." }
            var entry = 8L
            while (entry < block) {
                val v = u16(start + pos + entry)
                val type = v ushr 12
                val target = page + (v and 0xfff)
                when (type) {
                    0 -> absolute++
                    10 -> {
                        dir64++
                        if (target + 8 > imageSize) invalid++
                    }
                    else -> unknown++
                }
                entry += 2
            }
            blocks++
            pos += block
        }
        val ok = invalid == 0L && unknown == 0L
        report.appendLine("Blocos lidos: $blocks")
        report.appendLine("Entradas DIR64: $dir64")
        report.appendLine("Entradas ABSOLUTE: $absolute")
        report.appendLine("Entradas desconhecidas: $unknown")
        report.appendLine("Alvos DIR64 fora da imagem: $invalid")
        report.appendLine("Nenhuma relocação foi aplicada.")
        report.appendLine("RESULTADO: ${if (ok) "APROVADO" else "REVISAR"}")
        return ok to report.toString()
    }
}
