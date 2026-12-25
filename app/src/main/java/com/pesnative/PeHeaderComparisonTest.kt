package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.nio.ByteBuffer
import java.nio.ByteOrder

object PeHeaderComparisonTest {
    private data class Header(
        val base: Long, val entry: Long, val flags: Int, val dll: Int,
        val relocRva: Long, val relocSize: Long, val sections: List<String>
    )
    private fun read(ctx: Context, uri: Uri): Header {
        val stream = ctx.contentResolver.openInputStream(uri) ?: error("Não foi possível abrir o arquivo")
        return stream.use { input ->
            fun bytes(n: Int): ByteArray {
                val a = ByteArray(n)
                var pos = 0
                while (pos < n) {
                    val r = input.read(a, pos, n-pos)
                    if (r <= 0) error("Cabeçalho incompleto")
                    pos += r
                }
                return a
            }
            fun buf(a: ByteArray) = ByteBuffer.wrap(a).order(ByteOrder.LITTLE_ENDIAN)
            val dos = buf(bytes(64))
            require((dos.getShort(0).toInt() and 65535) == 0x5a4d) { "MZ inválido" }
            val off = dos.getInt(60)
            require(off in 64..1048576) { "Offset PE inválido" }
            bytes(off-64)
            val coff = buf(bytes(24))
            require(coff.getInt(0) == 0x4550) { "PE inválido" }
            fun u16(b: ByteBuffer, p: Int) = b.getShort(p).toInt() and 65535
            fun u32(b: ByteBuffer, p: Int) = b.getInt(p).toLong() and 0xffffffffL
            require(u16(coff, 4) == 0x8664) { "Não é AMD64" }
            val count = u16(coff, 6)
            val optSize = u16(coff, 20)
            require(count in 1..96 && optSize >= 160) { "Tabela PE inválida" }
            val opt = buf(bytes(optSize))
            require(u16(opt, 0) == 0x20b) { "Não é PE32+" }
            val dirs = u32(opt, 108)
            val hasReloc = dirs > 5 && optSize >= 160
            val names = (0 until count).map {
                val raw = bytes(40).copyOfRange(0, 8)
                val end = raw.indexOf(0.toByte()).let { if (it < 0) 8 else it }
                String(raw, 0, end, Charsets.US_ASCII)
            }
            Header(opt.getLong(24), u32(opt, 16), u16(coff, 22), u16(opt, 70),
                if (hasReloc) u32(opt, 152) else 0L,
                if (hasReloc) u32(opt, 156) else 0L, names)
        }
    }
    fun run(ctx: Context, tree: Uri): Pair<Boolean, String> {
        val resolver = ctx.contentResolver
        val root = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, root)
        val files = mutableMapOf<String, Uri>()
        resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                if (name.equals("PES2019.exe", true) || name.equals("PES2019_original.exe", true))
                    files[name.lowercase(java.util.Locale.ROOT)] =
                        DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
            }
        } ?: error("Não foi possível listar a pasta")
        val a = read(ctx, files["pes2019.exe"] ?: error("PES2019.exe não encontrado"))
        val b = read(ctx, files["pes2019_original.exe"] ?: error("PES2019_original.exe não encontrado"))
        fun hex(n: Long) = "0x" + java.lang.Long.toHexString(n).uppercase(java.util.Locale.ROOT)
        fun yes(v: Boolean) = if (v) "SIM" else "NÃO"
        fun report(name: String, h: Header) = """
            $name
            ImageBase: ${hex(h.base)}
            EntryPoint RVA: ${hex(h.entry)}
            Characteristics: ${hex(h.flags.toLong())}
            RELOCS_STRIPPED: ${yes(h.flags and 1 != 0)}
            DllCharacteristics: ${hex(h.dll.toLong())}
            DYNAMIC_BASE: ${yes(h.dll and 0x40 != 0)}
            Relocações RVA: ${hex(h.relocRva)}
            Relocações tamanho: ${h.relocSize} bytes
            Seção .reloc: ${yes(h.sections.any { it == ".reloc" })}
            Seções: ${h.sections.joinToString(", ")}
        """.trimIndent()
        return true to ("PES 2019 NATIVE\nCOMPARAÇÃO DE CABEÇALHOS PE\n" +
            "========================================\n" + report("PES2019.exe", a) +
            "\n\n" + report("PES2019_original.exe", b) +
            "\n\nCAMPOS COM DIFERENÇAS\n" +
            "ImageBase: ${yes(a.base != b.base)}\nEntryPoint: ${yes(a.entry != b.entry)}\n" +
            "Characteristics: ${yes(a.flags != b.flags)}\nDllCharacteristics: ${yes(a.dll != b.dll)}\n" +
            "Diretório de relocações: ${yes(a.relocRva != b.relocRva || a.relocSize != b.relocSize)}\n" +
            "\nRESULTADO: LEITURA CONCLUÍDA")
    }
}
