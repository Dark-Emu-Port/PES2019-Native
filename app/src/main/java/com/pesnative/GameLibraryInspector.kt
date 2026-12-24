package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.DataInputStream
import java.util.Locale

object GameLibraryInspector {

    data class LibraryInfo(
        val name: String,
        val architecture: String
    )

    data class InspectionResult(
        val success: Boolean,
        val report: String
    )

    private fun normalize(name: String): String =
        name.lowercase(Locale.ROOT)

    private fun readArchitecture(
        context: Context,
        uri: Uri
    ): String {
        return try {
            val stream = context.contentResolver
                .openInputStream(uri)
                ?: return "Não foi possível abrir"

            DataInputStream(stream).use { input ->
                val header = ByteArray(64)
                input.readFully(header)

                if (header[0] != 0x4D.toByte() ||
                    header[1] != 0x5A.toByte()
                ) {
                    return "Não é PE"
                }

                val peOffset =
                    (header[60].toLong() and 0xFF) or
                    ((header[61].toLong() and 0xFF) shl 8) or
                    ((header[62].toLong() and 0xFF) shl 16) or
                    ((header[63].toLong() and 0xFF) shl 24)

                if (peOffset < 64 || peOffset > 16_777_216L) {
                    return "Cabeçalho PE inválido"
                }

                var remaining = peOffset - 64
                val buffer = ByteArray(8192)

                while (remaining > 0) {
                    val count = input.read(
                        buffer,
                        0,
                        minOf(remaining, buffer.size.toLong()).toInt()
                    )

                    if (count <= 0) {
                        return "Cabeçalho incompleto"
                    }

                    remaining -= count
                }

                val signature = ByteArray(4)
                input.readFully(signature)

                if (signature[0] != 0x50.toByte() ||
                    signature[1] != 0x45.toByte() ||
                    signature[2] != 0.toByte() ||
                    signature[3] != 0.toByte()
                ) {
                    return "Assinatura PE inválida"
                }

                val low = input.readUnsignedByte()
                val high = input.readUnsignedByte()
                val machine = low or (high shl 8)

                when (machine) {
                    0x014C -> "x86 (32 bits)"
                    0x8664 -> "x86-64 (64 bits)"
                    0xAA64 -> "ARM64"
                    0x01C4 -> "ARM (32 bits)"
                    else -> "Machine 0x%04X".format(machine)
                }
            }
        } catch (e: Exception) {
            "Erro de leitura: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun inspect(
        context: Context,
        treeUri: Uri,
        importedNames: List<String>
    ): InspectionResult {
        return try {
            val resolver = context.contentResolver
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)

            val childrenUri =
                DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri,
                    rootId
                )

            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )

            val localLibraries = mutableListOf<LibraryInfo>()

            val cursor = resolver.query(
                childrenUri,
                projection,
                null,
                null,
                null
            ) ?: return InspectionResult(
                false,
                "Não foi possível listar a pasta."
            )

            cursor.use {
                val idIndex = it.getColumnIndexOrThrow(projection[0])
                val nameIndex = it.getColumnIndexOrThrow(projection[1])
                val mimeIndex = it.getColumnIndexOrThrow(projection[2])

                while (it.moveToNext()) {
                    val name = it.getString(nameIndex) ?: continue
                    val mime = it.getString(mimeIndex)

                    if (mime ==
                        DocumentsContract.Document.MIME_TYPE_DIR
                    ) continue

                    if (!name.endsWith(".dll", ignoreCase = true)) {
                        continue
                    }

                    val documentId = it.getString(idIndex)
                    val uri =
                        DocumentsContract.buildDocumentUriUsingTree(
                            treeUri,
                            documentId
                        )

                    localLibraries.add(
                        LibraryInfo(
                            name,
                            readArchitecture(context, uri)
                        )
                    )
                }
            }

            val imports = importedNames
                .map { normalize(it) }
                .distinct()
                .sorted()

            val localByName = localLibraries.groupBy {
                normalize(it.name)
            }

            val found = imports.filter {
                localByName.containsKey(it)
            }

            val absent = imports.filterNot {
                localByName.containsKey(it)
            }

            val report = buildString {
                appendLine("RELATÓRIO DE BIBLIOTECAS PES 2019")
                appendLine("================================")
                appendLine()
                appendLine("Acesso à pasta: OK")
                appendLine("DLLs na raiz: ${localLibraries.size}")
                appendLine("Importações distintas: ${imports.size}")
                appendLine("Importadas presentes na raiz: ${found.size}")
                appendLine("Importadas ausentes na raiz: ${absent.size}")
                appendLine()

                appendLine("DLLs LOCAIS")
                appendLine("--------------------------")

                if (localLibraries.isEmpty()) {
                    appendLine("Nenhuma DLL encontrada na raiz.")
                }

                localLibraries.sortedBy { normalize(it.name) }
                    .forEach { lib ->
                        val status =
                            if (normalize(lib.name) in imports) {
                                "IMPORTADA"
                            } else {
                                "NÃO IMPORTADA DIRETAMENTE"
                            }

                        appendLine("${lib.name}")
                        appendLine("  Arquitetura: ${lib.architecture}")
                        appendLine("  Estado: $status")
                    }

                appendLine()
                appendLine("IMPORTADAS PRESENTES NA RAIZ")
                appendLine("--------------------------")
                if (found.isEmpty()) appendLine("Nenhuma.")
                found.forEach { appendLine(it) }

                appendLine()
                appendLine("IMPORTADAS AUSENTES NA RAIZ")
                appendLine("--------------------------")
                if (absent.isEmpty()) appendLine("Nenhuma.")
                absent.forEach { appendLine(it) }

                appendLine()
                appendLine("OBSERVAÇÕES")
                appendLine("--------------------------")
                appendLine("A busca considera somente a raiz selecionada.")
                appendLine("Ausente na raiz não significa ausente no sistema.")
                appendLine("DLLs carregadas dinamicamente podem não aparecer nas importações.")
                appendLine("A arquitetura não garante compatibilidade com Android.")
                appendLine("Nenhum arquivo foi modificado ou executado.")
            }

            InspectionResult(true, report)
        } catch (e: Exception) {
            InspectionResult(
                false,
                "Falha na inspeção: ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }
}
