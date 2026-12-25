package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.RandomAccessFile

object PeRelocationHeaderTest {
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
            return false to "PES 2019 NATIVE\nDIAGNÓSTICO DO CABEÇALHO PE\n\nERRO: ${e.message ?: "Falha de leitura"}"
        } finally {
            file.delete()
        }
    }

    private fun inspect(f: RandomAccessFile): Pair<Boolean, String> {
        val length = f.length()
        fun u16(p: Long): Int {
            require(p >= 0 && p <= length - 2) { "Leitura fora do arquivo." }
            f.seek(p)
            return f.readUnsignedByte() or (f.readUnsignedByte() shl 8)
        }
        fun u32(p: Long): Long = u16(p).toLong() or (u16(p + 2).toLong() shl 16)
        fun hex(v: Long) = "0x" + v.toString(16).uppercase()
        require(u16(0) == 0x5a4d) { "MZ inválido." }
        val pe = u32(0x3c)
        require(u32(pe) == 0x4550L) { "PE inválido." }
        val machine = u16(pe + 4)
        val count = u16(pe + 6)
        val optSize = u16(pe + 20)
        val flags = u16(pe + 22)
        val opt = pe + 24
        require(machine == 0x8664 && u16(opt) == 0x20b) { "Esperado PE32+ AMD64." }
        require(optSize >= 112 && count in 1..96) { "Cabeçalho inválido." }
        val base = u32(opt + 24) or (u32(opt + 28) shl 32)
        val dll = u16(opt + 70)
        val dirs = u32(opt + 108)
        val table = opt + optSize
        require(table + count * 40L <= length) { "Tabela de seções incompleta." }
        val report = StringBuilder("PES 2019 NATIVE\nDIAGNÓSTICO DO CABEÇALHO PE\n========================================\n")
        report.appendLine("Arquivo: PES2019.exe")
        report.appendLine("Formato: PE32+ / AMD64")
        report.appendLine("ImageBase: " + java.lang.Long.toUnsignedString(base, 16).uppercase().let { "0x$it" })
        report.appendLine("Characteristics: ${hex(flags.toLong())}")
        report.appendLine("RELOCS_STRIPPED: ${if (flags and 1 != 0) "SIM" else "NÃO"}")
        report.appendLine("DllCharacteristics: ${hex(dll.toLong())}")
        report.appendLine("DYNAMIC_BASE (ASLR): ${if (dll and 0x40 != 0) "SIM" else "NÃO"}")
        report.appendLine("NumberOfRvaAndSizes: $dirs")
        if (dirs > 5) {
            require(optSize >= 160) { "Diretório fora do cabeçalho opcional." }
            val rva = u32(opt + 152)
            val size = u32(opt + 156)
            report.appendLine("Relocações RVA: ${hex(rva)}")
            report.appendLine("Relocações tamanho: $size bytes")
            report.appendLine("Diretório: ${if (rva == 0L && size == 0L) "AUSENTE" else if (rva == 0L || size == 0L) "INCONSISTENTE" else "PRESENTE"}")
        } else report.appendLine("Diretório: NÃO DECLARADO")
        val names = mutableListOf<String>()
        for (i in 0 until count) {
            f.seek(table + i * 40L)
            val bytes = ByteArray(8)
            f.readFully(bytes)
            names.add(String(bytes, Charsets.US_ASCII).trimEnd('\u0000'))
        }
        report.appendLine("Seção .reloc: ${if (names.any { it.equals(".reloc", true) }) "SIM" else "NÃO"}")
        report.appendLine("Seções: ${names.joinToString(", ")}")
        report.appendLine("RESULTADO: LEITURA CONCLUÍDA")
        return true to report.toString()
    }
}
