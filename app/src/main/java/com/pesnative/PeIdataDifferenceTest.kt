package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

object PeIdataDifferenceTest {
    private data class Section(val name: String, val offset: Long, val size: Long)
    private fun open(ctx: Context, uri: Uri): InputStream =
        ctx.contentResolver.openInputStream(uri) ?: error("Falha ao abrir arquivo")
    private fun readFully(input: InputStream, data: ByteArray, count: Int) {
        var pos = 0
        while (pos < count) {
            val n = input.read(data, pos, count - pos)
            if (n <= 0) error("Arquivo terminou antes do esperado")
            pos += n
        }
    }
    private fun skip(input: InputStream, count: Long) {
        var left = count
        val scratch = ByteArray(8192)
        while (left > 0) {
            val n = input.skip(left)
            if (n > 0) left -= n else {
                val r = input.read(scratch, 0, minOf(left, scratch.size.toLong()).toInt())
                if (r <= 0) error("Offset fora do arquivo")
                left -= r
            }
        }
    }
    private fun sections(ctx: Context, uri: Uri): List<Section> = open(ctx, uri).use { input ->
        fun bytes(n: Int): ByteBuffer {
            val a = ByteArray(n); readFully(input, a, n)
            return ByteBuffer.wrap(a).order(ByteOrder.LITTLE_ENDIAN)
        }
        fun u16(b: ByteBuffer, i: Int) = b.getShort(i).toInt() and 65535
        fun u32(b: ByteBuffer, i: Int) = b.getInt(i).toLong() and 0xffffffffL
        val dos = bytes(64)
        require(u16(dos, 0) == 0x5a4d) { "MZ inválido" }
        val off = u32(dos, 60)
        require(off in 64L..1048576L) { "Offset PE inválido" }
        skip(input, off - 64)
        val coff = bytes(24)
        require(coff.getInt(0) == 0x4550 && u16(coff, 4) == 0x8664) { "PE AMD64 inválido" }
        val count = u16(coff, 6)
        val optSize = u16(coff, 20)
        require(count in 1..96 && optSize >= 2) { "Tabela inválida" }
        require(u16(bytes(optSize), 0) == 0x20b) { "Não é PE32+" }
        (0 until count).map {
            val b = bytes(40)
            val raw = ByteArray(8); b.get(raw)
            val end = raw.indexOf(0.toByte()).let { if (it < 0) 8 else it }
            Section(String(raw, 0, end, Charsets.US_ASCII), u32(b, 20), u32(b, 16))
        }
    }
    fun run(ctx: Context, tree: Uri): Pair<Boolean, String> {
        val root = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, root)
        val files = mutableMapOf<String, Uri>()
        ctx.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1)?.lowercase(Locale.ROOT) ?: continue
                if (name == "pes2019.exe" || name == "pes2019_original.exe")
                    files[name] = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
            }
        } ?: error("Não foi possível listar a pasta")
        val a = files["pes2019.exe"] ?: error("PES2019.exe não encontrado")
        val b = files["pes2019_original.exe"] ?: error("PES2019_original.exe não encontrado")
        val sa = sections(ctx, a).singleOrNull { it.name == ".idata" } ?: error("Seção .idata ausente ou duplicada em A")
        val sb = sections(ctx, b).singleOrNull { it.name == ".idata" } ?: error("Seção .idata ausente ou duplicada em B")
        fun hex(n: Long) = "0x" + n.toString(16).uppercase(Locale.ROOT)
        fun byte(n: Byte) = String.format(Locale.ROOT, "%02X", n.toInt() and 255)
        val report = StringBuilder("PES 2019 NATIVE\nDIFERENÇAS NA SEÇÃO .idata\n========================================\n")
        report.append("A: PES2019.exe\nB: PES2019_original.exe\n")
        report.append("Tamanho A: ${sa.size}; B: ${sb.size} bytes\n")
        var total = 0L
        var pos = 0L
        val common = minOf(sa.size, sb.size)
        open(ctx, a).use { x -> open(ctx, b).use { y ->
            skip(x, sa.offset); skip(y, sb.offset)
            val p = ByteArray(65536); val q = ByteArray(65536)
            while (pos < common) {
                val n = minOf(common - pos, p.size.toLong()).toInt()
                readFully(x, p, n); readFully(y, q, n)
                for (i in 0 until n) if (p[i] != q[i]) {
                    val offset = pos + i
                    total++
                    if (total <= 100) {
                        report.append("\nDiferença $total: seção +${hex(offset)}\n")
                        report.append("A arquivo ${hex(sa.offset + offset)}: ${byte(p[i])}\n")
                        report.append("B arquivo ${hex(sb.offset + offset)}: ${byte(q[i])}\n")
                    }
                }
                pos += n
            }
        } }
        report.append("\nBytes diferentes na parte comum: $total\n")
        if (total > 100) report.append("Exibidas apenas as primeiras 100 diferenças.\n")
        report.append("Diferença de tamanho: ${kotlin.math.abs(sa.size - sb.size)} bytes\n")
        report.append("RESULTADO: LEITURA CONCLUÍDA\nSomente .idata; não identifica automaticamente DLL ou função.\n")
        return true to report.toString()
    }
}
