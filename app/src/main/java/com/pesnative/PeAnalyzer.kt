package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.nio.ByteBuffer
import java.nio.ByteOrder

object PeAnalyzer {

    private const val MAX_SECTIONS = 96
    private const val MAX_IMPORT_DLLS = 512
    private const val MAX_FUNCTIONS_PER_DLL = 4096
    private const val MAX_TOTAL_FUNCTIONS = 16384
    private const val MAX_STRING_BYTES = 512

    data class Section(
        val name: String,
        val virtualSize: Long,
        val virtualAddress: Long,
        val rawSize: Long,
        val rawPointer: Long
    )

    data class ImportedFunction(
        val name: String? = null,
        val ordinal: Long? = null,
        val hint: Int? = null
    )

    data class ImportedLibrary(
        val name: String,
        val functions: List<ImportedFunction>
    )

    data class AnalysisResult(
        val success: Boolean,
        val report: String,
        val sections: List<Section> = emptyList(),
        val imports: List<ImportedLibrary> = emptyList()
    )

    private fun u16(buffer: ByteBuffer, offset: Int): Int {
        return buffer.getShort(offset).toInt() and 0xFFFF
    }

    private fun u32(buffer: ByteBuffer, offset: Int): Long {
        return buffer.getInt(offset).toLong() and 0xFFFFFFFFL
    }

    private fun hex(value: Long): String {
        return "0x" + value.toString(16).uppercase()
    }

    private fun readAt(
        context: Context,
        uri: Uri,
        offset: Long,
        size: Int
    ): ByteBuffer {
        require(offset >= 0 && size > 0)

        val bytes = ByteArray(size)
        val stream = context.contentResolver.openInputStream(uri)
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
                val count = input.read(bytes, total, size - total)

                if (count <= 0) {
                    error("Leitura incompleta no offset ${hex(offset)}.")
                }

                total += count
            }
        }

        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    }

    private fun sectionForRva(
        rva: Long,
        sections: List<Section>
    ): Section? {
        return sections.firstOrNull {
            val length = maxOf(it.virtualSize, it.rawSize)
            rva >= it.virtualAddress &&
                rva - it.virtualAddress < length
        }
    }

    private fun rvaToOffset(
        rva: Long,
        size: Int,
        sections: List<Section>,
        headersSize: Long
    ): Long {
        require(rva >= 0 && size > 0)

        if (rva < headersSize && size.toLong() <= headersSize - rva) {
            return rva
        }

        val section = sectionForRva(rva, sections)
            ?: error("RVA sem seção correspondente: ${hex(rva)}")

        val delta = rva - section.virtualAddress

        require(delta <= section.rawSize &&
            size.toLong() <= section.rawSize - delta) {
            "RVA não possui dados suficientes no arquivo: ${hex(rva)}"
        }

        return section.rawPointer + delta
    }

    private fun readAsciiRva(
        context: Context,
        uri: Uri,
        rva: Long,
        sections: List<Section>,
        headersSize: Long
    ): String {
        val section = sectionForRva(rva, sections)

        val available = if (rva < headersSize) {
            headersSize - rva
        } else if (section != null) {
            section.rawSize - (rva - section.virtualAddress)
        } else {
            0L
        }

        val size = minOf(available, MAX_STRING_BYTES.toLong()).toInt()
        require(size > 0) { "String fora dos dados do arquivo." }

        val offset = rvaToOffset(rva, size, sections, headersSize)
        val buffer = readAt(context, uri, offset, size)
        val bytes = ByteArray(size)
        buffer.get(bytes)

        val end = bytes.indexOf(0.toByte())
        require(end >= 0) { "String sem terminador dentro do limite." }

        return String(bytes, 0, end, Charsets.US_ASCII)
    }

    private fun readImports(
        context: Context,
        uri: Uri,
        sections: List<Section>,
        headersSize: Long,
        importRva: Long,
        importSize: Long,
        is64Bit: Boolean,
        warnings: MutableList<String>
    ): List<ImportedLibrary> {
        if (importRva == 0L || importSize == 0L) {
            return emptyList()
        }

        val libraries = mutableListOf<ImportedLibrary>()
        val thunkSize = if (is64Bit) 8 else 4
        val maxDescriptors = minOf(
            importSize / 20,
            MAX_IMPORT_DLLS.toLong()
        ).toInt()

        var totalFunctions = 0
        var foundEnd = false

        for (index in 0 until maxDescriptors) {
            try {
                val descriptorRva = importRva + index * 20L
                val descriptorOffset = rvaToOffset(
                    descriptorRva, 20, sections, headersSize
                )
                val descriptor = readAt(
                    context, uri, descriptorOffset, 20
                )

                val originalThunk = u32(descriptor, 0)
                val timeStamp = u32(descriptor, 4)
                val forwarder = u32(descriptor, 8)
                val nameRva = u32(descriptor, 12)
                val firstThunk = u32(descriptor, 16)

                if (originalThunk == 0L && timeStamp == 0L &&
                    forwarder == 0L && nameRva == 0L &&
                    firstThunk == 0L
                ) {
                    foundEnd = true
                    break
                }

                require(nameRva != 0L) {
                    "Descritor sem nome de DLL."
                }

                val dllName = readAsciiRva(
                    context, uri, nameRva, sections, headersSize
                )

                val functions = mutableListOf<ImportedFunction>()
                val thunkRva = if (originalThunk != 0L) {
                    originalThunk
                } else {
                    firstThunk
                }

                if (thunkRva == 0L) {
                    warnings.add("$dllName: tabela de funções ausente.")
                } else {
                    var thunkEnded = false

                    try {
                        for (i in 0 until MAX_FUNCTIONS_PER_DLL) {
                            if (totalFunctions >= MAX_TOTAL_FUNCTIONS) {
                                warnings.add("Limite total de funções atingido.")
                                break
                            }

                            val currentRva = thunkRva + i.toLong() * thunkSize
                            val offset = rvaToOffset(
                                currentRva, thunkSize, sections, headersSize
                            )
                            val thunk = readAt(context, uri, offset, thunkSize)

                            val value = if (is64Bit) {
                                thunk.getLong(0)
                            } else {
                                u32(thunk, 0)
                            }

                            if (value == 0L) {
                                thunkEnded = true
                                break
                            }

                            val byOrdinal = if (is64Bit) {
                                (value and Long.MIN_VALUE) != 0L
                            } else {
                                (value and 0x80000000L) != 0L
                            }

                            if (byOrdinal) {
                                functions.add(
                                    ImportedFunction(
                                        ordinal = value and 0xFFFFL
                                    )
                                )
                            } else {
                                require(value in 1L..0xFFFFFFFFL) {
                                    "RVA de função inválido."
                                }

                                val hintOffset = rvaToOffset(
                                    value, 2, sections, headersSize
                                )
                                val hint = u16(
                                    readAt(context, uri, hintOffset, 2), 0
                                )
                                val functionName = readAsciiRva(
                                    context, uri, value + 2,
                                    sections, headersSize
                                )

                                functions.add(
                                    ImportedFunction(
                                        name = functionName,
                                        hint = hint
                                    )
                                )
                            }

                            totalFunctions++
                        }

                        if (!thunkEnded) {
                            warnings.add(
                                "$dllName: tabela de funções incompleta ou limitada."
                            )
                        }
                    } catch (e: Exception) {
                        warnings.add(
                            "$dllName: ${e.message ?: "Erro nas funções."}"
                        )
                    }
                }

                libraries.add(ImportedLibrary(dllName, functions))
            } catch (e: Exception) {
                warnings.add(
                    "Descritor $index: ${e.message ?: "Erro de leitura."}"
                )
                break
            }
        }

        if (!foundEnd) {
            warnings.add(
                "O fim da tabela de importações não foi confirmado."
            )
        }

        return libraries
    }

    fun findExecutable(
        context: Context,
        treeUri: Uri,
        fileName: String = "PES2019.exe"
    ): Uri? {
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri, rootId
        )

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        context.contentResolver.query(
            childrenUri, projection, null, null, null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val name = cursor.getString(1)
                val mime = cursor.getString(2)

                if (name.equals(fileName, ignoreCase = true) &&
                    mime != DocumentsContract.Document.MIME_TYPE_DIR
                ) {
                    return DocumentsContract.buildDocumentUriUsingTree(
                        treeUri, id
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

            val coff = readAt(context, uri, peOffset, 24)
            require(coff.getInt(0) == 0x00004550) {
                "Assinatura PE inválida."
            }

            val machine = u16(coff, 4)
            val sectionCount = u16(coff, 6)
            val optionalSize = u16(coff, 20)

            require(sectionCount in 1..MAX_SECTIONS) {
                "Quantidade de seções inválida."
            }
            require(optionalSize >= 64) {
                "Optional Header inválido."
            }

            val optional = readAt(
                context, uri, peOffset + 24, optionalSize
            )
            val magic = u16(optional, 0)
            require(magic == 0x10B || magic == 0x20B) {
                "Formato PE não suportado."
            }

            val is64Bit = magic == 0x20B
            val format = if (is64Bit) "PE32+" else "PE32"

            val architecture = when (machine) {
                0x014C -> "x86 (32 bits)"
                0x8664 -> "AMD64 / x86-64"
                0xAA64 -> "ARM64"
                0x01C4 -> "ARM"
                else -> "Desconhecida"
            }

            val entryPoint = u32(optional, 16)
            val imageSize = u32(optional, 56)
            val headersSize = u32(optional, 60)

            val sectionOffset = peOffset + 24 + optionalSize
            val sectionTable = readAt(
                context, uri, sectionOffset, sectionCount * 40
            )

            val sections = mutableListOf<Section>()

            for (index in 0 until sectionCount) {
                val base = index * 40
                val nameBytes = ByteArray(8)

                for (i in 0 until 8) {
                    nameBytes[i] = sectionTable.get(base + i)
                }

                val zero = nameBytes.indexOf(0.toByte())
                val length = if (zero >= 0) zero else 8
                val name = String(
                    nameBytes, 0, length, Charsets.US_ASCII
                )

                sections.add(
                    Section(
                        name = name,
                        virtualSize = u32(sectionTable, base + 8),
                        virtualAddress = u32(sectionTable, base + 12),
                        rawSize = u32(sectionTable, base + 16),
                        rawPointer = u32(sectionTable, base + 20)
                    )
                )
            }

            val warnings = mutableListOf<String>()
            val directoryCountOffset = if (is64Bit) 108 else 92
            val directoryStart = if (is64Bit) 112 else 96
            var importRva = 0L
            var importSize = 0L

            if (optionalSize >= directoryCountOffset + 4) {
                val directoryCount = u32(optional, directoryCountOffset)

                if (directoryCount >= 2) {
                    val importDirectory = directoryStart + 8

                    if (optionalSize >= importDirectory + 8) {
                        importRva = u32(optional, importDirectory)
                        importSize = u32(optional, importDirectory + 4)
                    } else {
                        warnings.add("Diretório de importação incompleto.")
                    }
                }
            } else {
                warnings.add("Contagem de diretórios indisponível.")
            }

            val imports = try {
                readImports(
                    context, uri, sections, headersSize,
                    importRva, importSize, is64Bit, warnings
                )
            } catch (e: Exception) {
                warnings.add(e.message ?: "Erro ao ler importações.")
                emptyList()
            }

            val entrySection = sectionForRva(entryPoint, sections)

            val report = buildString {
                appendLine("ANÁLISE PE - PES 2019")
                appendLine("==========================")
                appendLine("Assinatura MZ: OK")
                appendLine("Offset PE: $peOffset")
                appendLine("Assinatura PE: OK")
                appendLine("Machine: 0x%04X".format(machine))
                appendLine("Arquitetura: $architecture")
                appendLine("Formato: $format")
                appendLine("Seções: $sectionCount")
                appendLine("Optional Header: $optionalSize bytes")
                appendLine("Entry Point RVA: ${hex(entryPoint)}")
                appendLine("Seção de entrada: ${entrySection?.name ?: "Não localizada"}")
                appendLine("SizeOfImage: $imageSize bytes")
                appendLine("SizeOfHeaders: $headersSize bytes")
                appendLine()
                appendLine("TABELA DE SEÇÕES")
                appendLine("--------------------------")

                sections.forEach { section ->
                    appendLine("Nome: ${section.name}")
                    appendLine("  Virtual Address: ${hex(section.virtualAddress)}")
                    appendLine("  Virtual Size: ${section.virtualSize}")
                    appendLine("  Raw Size: ${section.rawSize}")
                    appendLine("  Raw Pointer: ${hex(section.rawPointer)}")
                }

                appendLine()
                appendLine("IMPORTAÇÕES")
                appendLine("--------------------------")
                appendLine("Import Directory RVA: ${hex(importRva)}")
                appendLine("Import Directory Size: $importSize bytes")
                appendLine("DLLs encontradas: ${imports.size}")
                appendLine("Funções encontradas: ${imports.sumOf { it.functions.size }}")

                if (imports.isEmpty()) {
                    appendLine("Nenhuma importação identificada nesta leitura.")
                }

                imports.forEachIndexed { index, library ->
                    appendLine()
                    appendLine("${index + 1}. ${library.name}")
                    appendLine("   Funções: ${library.functions.size}")

                    library.functions.forEach { function ->
                        if (function.ordinal != null) {
                            appendLine("   - Ordinal: ${function.ordinal}")
                        } else {
                            appendLine("   - ${function.name} (Hint: ${function.hint})")
                        }
                    }
                }

                if (warnings.isNotEmpty()) {
                    appendLine()
                    appendLine("AVISOS")
                    appendLine("--------------------------")
                    warnings.forEach { appendLine("- $it") }
                }

                appendLine()
                appendLine("==========================")
                appendLine("FIM DA ANÁLISE PE")
            }

            AnalysisResult(
                success = true,
                report = report,
                sections = sections,
                imports = imports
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
            val uri = findExecutable(context, treeUri, fileName)
                ?: return AnalysisResult(
                    success = false,
                    report = "Executável não encontrado: $fileName"
                )

            val result = analyze(context, uri)
            result.copy(report = "Arquivo: $fileName\n\n${result.report}")
        } catch (e: Exception) {
            AnalysisResult(
                success = false,
                report = "Erro ao localizar executável: " +
                    (e.message ?: "Erro desconhecido.")
            )
        }
    }
}
