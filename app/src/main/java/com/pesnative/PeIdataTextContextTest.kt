package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.util.Locale

object PeIdataTextContextTest {
    fun run(ctx: Context, tree: Uri): Pair<Boolean, String> {
        val root = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, root)
        val files = mutableMapOf<String, Uri>()
        ctx.contentResolver.query(children, arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
        ), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1)?.lowercase(Locale.ROOT) ?: continue
                if (name == "pes2019.exe" || name == "pes2019_original.exe")
                    files[name] = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
            }
        } ?: error("Não foi possível listar a pasta")
        val report = StringBuilder("PES 2019 NATIVE\nCONTEXTO DE TEXTO .idata\n========================================\n")
        val offsets = longArrayOf(0x2703A02L, 0x2726163L)
        for (name in listOf("pes2019.exe", "pes2019_original.exe")) {
            val uri = files[name] ?: error("Arquivo não encontrado: $name")
            report.append("\n$name\n")
            for (offset in offsets) {
                val start = offset - 64
                val data = ByteArray(129)
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    var left = start
                    val scratch = ByteArray(65536)
                    while (left > 0) {
                        val n = input.skip(left)
                        if (n > 0) left -= n else {
                            val r = input.read(scratch, 0, minOf(left, scratch.size.toLong()).toInt())
                            if (r <= 0) error("Offset fora do arquivo")
                            left -= r
                        }
                    }
                    var pos = 0
                    while (pos < data.size) {
                        val n = input.read(data, pos, data.size - pos)
                        if (n <= 0) error("Trecho incompleto")
                        pos += n
                    }
                } ?: error("Falha ao abrir arquivo")
                fun printable(b: Byte): Boolean = (b.toInt() and 255) in 32..126
                var i = 0
                report.append("\nPonto 0x${offset.toString(16).uppercase(Locale.ROOT)}\n")
                while (i < data.size) {
                    if (!printable(data[i])) { i++; continue }
                    val first = i
                    while (i < data.size && printable(data[i])) i++
                    if (i - first >= 3) {
                        val text = String(data, first, i - first, Charsets.US_ASCII)
                        val at = (start + first).toString(16).uppercase(Locale.ROOT)
                        val cut = if (first == 0 || i == data.size) " [trecho possivelmente cortado]" else ""
                        report.append("0x$at: $text$cut\n")
                    }
                }
                val hex = (56..72).joinToString(" ") { String.format(Locale.ROOT, "%02X", data[it].toInt() and 255) }
                report.append("Hex perto do ponto (8 antes, 8 depois): $hex\n")
            }
        }
        report.append("\nRESULTADO: LEITURA CONCLUÍDA\nOffsets fixos do relatório anterior; textos candidatos, sem validar a tabela de importações.\n")
        return true to report.toString()
    }
}
