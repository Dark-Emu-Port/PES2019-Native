package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.nio.ByteBuffer
import java.nio.ByteOrder

object PeAnalyzer {

    data class Section(
        val name: String,
        val virtualSize: Long,
        val virtualAddress: Long,
        val rawSize: Long,
        val rawPointer: Long
    )

    data class AnalysisResult(
        val success: Boolean,
        val report: String,
        val sections: List<Section> = emptyList()
    )

    private fun u16(
        buffer: ByteBuffer,
        offset: Int
    ): Int {
        return buffer.getShort(offset).toInt() and 0xFFFF
    }

    private fun u32(
        buffer: ByteBuffer,
        offset: Int
    ): Long {
        return buffer.getInt(offset).toLong() and 0xFFFFFFFFL
    }

    private fun readAt(
        context: Context,
        uri: Uri,
        offset: Long,
        size: Int
    ): ByteBuffer {
        require(offset >= 0 && size > 0)

        val bytes = ByteArray(size)

        val stream = context.contentResolver
            .openInputStream(uri)
            ?: error("Não foi possível abrir o arquivo.")

        stream.use { input ->
            var remaining = offset

            while (remaining > 0) {
                val skipped = input.skip(remaining)

                if (skipped > 0) {
                    remaining -= skipped
                } else {
                    if (input.read() == -1) {
                        error("Fim inesperado do arquivo.")
                    }
                    remaining--
                }
            }

            var total = 0

            while (total < size) {
                val count = input.read(
                    bytes,
                    total,
                    size - total
                )

                if (count <= 0) {
                    error("Cabeçalho incompleto.")
                }

                total += count
            }
        }

        return ByteBuffer.wrap(bytes)
            .order(ByteOrder.LITTLE_ENDIAN)
    }

    fun findExecutable(
        context: Context,
        treeUri: Uri,
        fileName: String = "PES2019.exe"
    ): Uri? {
        val rootId = DocumentsContract
            .getTreeDocumentId(treeUri)

        val childrenUri = DocumentsContract
            .buildChildDocumentsUriUsingTree(
                treeUri,
                rootId
            )

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        context.contentResolver.query(
            childrenUri,
            projection,
            null,
            null,
            null
        )?.use { cursor ->

            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val name = cursor.getString(1)
                val mime = cursor.getString(2)

                if (
                    name.equals(fileName, ignoreCase = true) &&
                    mime != DocumentsContract.Document.MIME_TYPE_DIR
                ) {
                    return DocumentsContract
                        .buildDocumentUriUsingTree(
                            treeUri,
                            id
                        )
                }
            }
        }

        return null
    }

    fun analyze(
        context: Context,
        uri: Uri
    ): AnalysisResult {

        return try {
            val dos = readAt(context, uri, 0, 64)

            require(u16(dos, 0) == 0x5A4D) {
                "Assinatura MZ inválida."
            }

            val peOffset = u32(dos, 0x3C)

            require(peOffset in 64L..16777216L) {
                "Offset PE inválido ou fora do limite."
            }

            val coff = readAt(
                context,
                uri,
                peOffset,
                24
            )

            require(coff.getInt(0) == 0x00004550) {
                "Assinatura PE inválida."
            }

            val machine = u16(coff, 4)
            val sectionCount = u16(coff, 6)
            val optionalSize = u16(coff, 20)

            require(sectionCount in 1..96) {
                "Quantidade de seções inválida."
            }

            require(optionalSize >= 64) {
                "Optional Header inválido."
            }

            val optional = readAt(
                context,
                uri,
                peOffset + 24,
                optionalSize
            )

            val magic = u16(optional, 0)

            val format = when (magic) {
                0x10B -> "PE32"
                0x20B -> "PE32+"
                else -> "Desconhecido"
            }

            val architecture = when (machine) {
                0x014C -> "x86 (32 bits)"
                0x8664 -> "AMD64 / x86-64"
                0xAA64 -> "ARM64"
                0x01C4 -> "ARM"
                else -> "Desconhecida"
            }

            val entryPoint = u32(optional, 16)
            val imageSize = u32(optional, 56)

            val sectionOffset =
                peOffset + 24 + optionalSize

            val sectionTable = readAt(
                context,
                uri,
                sectionOffset,
                sectionCount * 40
            )

            val sections = mutableListOf<Section>()

            for (index in 0 until sectionCount) {
                val base = index * 40

                val nameBytes = ByteArray(8)

                for (i in 0 until 8) {
                    nameBytes[i] = sectionTable
                        .get(base + i)
                }

                val name = String(
                    nameBytes,
                    Charsets.US_ASCII
                ).trimEnd('\u0000')

                sections.add(
                    Section(
                        name = name,
                        virtualSize = u32(
                            sectionTable, base + 8
                        ),
                        virtualAddress = u32(
                            sectionTable, base + 12
                        ),
                        rawSize = u32(
                            sectionTable, base + 16
                        ),
                        rawPointer = u32(
                            sectionTable, base + 20
                        )
                    )
                )
            }

            val report = buildString {
                appendLine("ANÁLISE PE - PES 2019")
                appendLine("==========================")
                appendLine("Assinatura MZ: OK")
                appendLine("Offset PE: $peOffset")
                appendLine("Assinatura PE: OK")
                appendLine(
                    "Machine: 0x%04X".format(machine)
                )
                appendLine("Arquitetura: $architecture")
                appendLine("Formato: $format")
                appendLine("Seções: $sectionCount")
                appendLine(
                    "Optional Header: $optionalSize bytes"
                )
                appendLine(
                    "Entry Point RVA: 0x%X".format(entryPoint)
                )
                appendLine("SizeOfImage: $imageSize bytes")
                appendLine()
                appendLine("TABELA DE SEÇÕES")
                appendLine("--------------------------")

                sections.forEach { section ->
                    appendLine("Nome: ${section.name}")
                    appendLine(
                        "  Virtual Address: 0x%X".format(
                            section.virtualAddress
                        )
                    )
                    appendLine(
                        "  Virtual Size: ${section.virtualSize}"
                    )
                    appendLine(
                        "  Raw Size: ${section.rawSize}"
                    )
                    appendLine(
                        "  Raw Pointer: 0x%X".format(
                            section.rawPointer
                        )
                    )
                }

                appendLine()
                appendLine("==========================")
                appendLine("FIM DA ANÁLISE PE")
            }

            AnalysisResult(
                success = true,
                report = report,
                sections = sections
            )

        } catch (e: Exception) {
            AnalysisResult(
                success = false,
                report = "ERRO NA ANÁLISE PE\n" +
                    (e.message ?: "Erro desconhecido.")
            )
        }
    }

    fun analyzeGame(
        context: Context,
        treeUri: Uri,
        fileName: String = "PES2019.exe"
    ): AnalysisResult {

        return try {
            val uri = findExecutable(
                context,
                treeUri,
                fileName
            ) ?: return AnalysisResult(
                success = false,
                report = "Executável não encontrado: $fileName"
            )

            val result = analyze(context, uri)

            result.copy(
                report = "Arquivo: $fileName\n\n${result.report}"
            )
        } catch (e: Exception) {
            AnalysisResult(
                success = false,
                report = "Erro ao localizar executável: " +
                    (e.message ?: "Erro desconhecido.")
            )
        }
    }
}
