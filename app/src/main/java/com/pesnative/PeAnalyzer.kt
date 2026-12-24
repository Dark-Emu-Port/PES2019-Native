package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

object PeAnalyzer {

    private const val MAX_SECTIONS = 96
    private const val MAX_DLLS = 512
    private const val MAX_FUNCTIONS_PER_DLL = 4096
    private const val MAX_TOTAL_FUNCTIONS = 16384
    private const val MAX_STRING_BYTES = 512
    private const val CACHE_PAGE_SIZE = 65536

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

    private fun u16(b: ByteBuffer, offset: Int): Int =
        b.getShort(offset).toInt() and 0xFFFF

    private fun u32(b: ByteBuffer, offset: Int): Long =
        b.getInt(offset).toLong() and 0xFFFFFFFFL

    private fun hex(value: Long): String =
        "0x" + value.toString(16).uppercase()

    private class Reader(
        private val channel: FileChannel
    ) {
        private var pageStart = -1L
        private var page = ByteArray(0)
        private val length = channel.size()

        private fun loadPage(offset: Long) {
            val start = offset / CACHE_PAGE_SIZE * CACHE_PAGE_SIZE

            if (start == pageStart) return

            val count = minOf(
                CACHE_PAGE_SIZE.toLong(),
                length - start
            ).toInt()

            require(count > 0) {
                "Posição fora do arquivo: ${hex(offset)}"
            }

            val data = ByteArray(count)
            val buffer = ByteBuffer.wrap(data)

            var position = start

            while (buffer.hasRemaining()) {
                val n = channel.read(buffer, position)
                check(n > 0) {
                    "Falha na leitura do arquivo."
                }
                position += n
            }

            page = data
            pageStart = start
        }

        fun read(offset: Long, size: Int): ByteBuffer {
            require(
                offset >= 0 &&
                size > 0 &&
                offset <= length &&
                size.toLong() <= length - offset
            ) {
                "Leitura fora dos limites: ${hex(offset)}"
            }

            val result = ByteArray(size)
            var copied = 0

            while (copied < size) {
                val current = offset + copied
                loadPage(current)

                val index = (current - pageStart).toInt()
                val count = minOf(
                    size - copied,
                    page.size - index
                )

                check(count > 0)

                page.copyInto(
                    result,
                    copied,
                    index,
                    index + count
                )

                copied += count
            }

            return ByteBuffer.wrap(result)
                .order(ByteOrder.LITTLE_ENDIAN)
        }

        fun ascii(offset: Long, maxBytes: Int): String {
            require(maxBytes > 0)

            val count = minOf(
                MAX_STRING_BYTES.toLong(),
                maxBytes.toLong(),
                length - offset
            ).toInt()

            require(count > 0)

            val data = ByteArray(count)
            read(offset, count).get(data)

            val end = data.indexOf(0.toByte())

            require(end >= 0) {
                "Texto sem terminador dentro do limite."
            }

            return String(data, 0, end, Charsets.US_ASCII)
        }
    }

    private fun sectionForRva(
        rva: Long,
        sections: List<Section>
    ): Section? = sections.firstOrNull {
        rva >= it.virtualAddress &&
            rva - it.virtualAddress <
            maxOf(it.virtualSize, it.rawSize)
    }

    private fun offsetFor(
        rva: Long,
        size: Int,
        sections: List<Section>,
        headersSize: Long
    ): Long {
        require(rva >= 0 && size > 0)

        if (rva < headersSize &&
            size.toLong() <= headersSize - rva
        ) return rva

        val section = sectionForRva(rva, sections)
            ?: error("RVA não localizado: ${hex(rva)}")

        val delta = rva - section.virtualAddress

        require(
            delta <= section.rawSize &&
            size.toLong() <= section.rawSize - delta
        ) {
            "RVA sem dados suficientes no arquivo."
        }

        return section.rawPointer + delta
    }

    private fun asciiRva(
        reader: Reader,
        rva: Long,
        sections: List<Section>,
        headersSize: Long
    ): String {
        val offset = offsetFor(
            rva, 1, sections, headersSize
        )

        val available = if (rva < headersSize) {
            headersSize - rva
        } else {
            val section = sectionForRva(rva, sections)
                ?: error("Seção não localizada.")

            section.rawSize - (rva - section.virtualAddress)
        }

        return reader.ascii(
            offset,
            minOf(available, MAX_STRING_BYTES.toLong()).toInt()
        )
    }

    fun findExecutable(
        context: Context,
        treeUri: Uri,
        fileName: String = "PES2019.exe"
    ): Uri? {
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)

        val children = DocumentsContract
            .buildChildDocumentsUriUsingTree(treeUri, rootId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        context.contentResolver.query(
            children, projection, null, null, null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val name = cursor.getString(1)
                val mime = cursor.getString(2)

                if (name.equals(fileName, ignoreCase = true) &&
                    mime != DocumentsContract.Document.MIME_TYPE_DIR
                ) {
                    return DocumentsContract
                        .buildDocumentUriUsingTree(treeUri, id)
                }
            }
        }

        return null
    }

    private fun readImports(
        reader: Reader,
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
        val count = minOf(
            importSize / 20,
            MAX_DLLS.toLong()
        ).toInt()

        var total = 0
        var ended = false

        for (index in 0 until count) {
            try {
                val descriptor = reader.read(
                    offsetFor(
                        importRva + index * 20L,
                        20, sections, headersSize
                    ),
                    20
                )

                val originalThunk = u32(descriptor, 0)
                val timestamp = u32(descriptor, 4)
                val forwarder = u32(descriptor, 8)
                val nameRva = u32(descriptor, 12)
                val firstThunk = u32(descriptor, 16)

                if (originalThunk == 0L && timestamp == 0L &&
                    forwarder == 0L && nameRva == 0L &&
                    firstThunk == 0L
                ) {
                    ended = true
                    break
                }

                require(nameRva != 0L) {
                    "Descritor sem nome de DLL."
                }

                val dllName = asciiRva(
                    reader, nameRva, sections, headersSize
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
                            if (total >= MAX_TOTAL_FUNCTIONS) break

                            val thunk = reader.read(
                                offsetFor(
                                    thunkRva + i.toLong() * thunkSize,
                                    thunkSize, sections, headersSize
                                ),
                                thunkSize
                            )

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

                                val hint = u16(
                                    reader.read(
                                        offsetFor(
                                            value, 2,
                                            sections, headersSize
                                        ),
                                        2
                                    ),
                                    0
                                )

                                val name = asciiRva(
                                    reader, value + 2,
                                    sections, headersSize
                                )

                                functions.add(
                                    ImportedFunction(
                                        name = name,
                                        hint = hint
                                    )
                                )
                            }

                            total++
                        }
                    } catch (e: Exception) {
                        warnings.add(
                            "$dllName: ${e.message ?: "Erro de leitura."}"
                        )
                    }

                    if (!thunkEnded) {
                        warnings.add(
                            "$dllName: lista de funções incompleta."
                        )
                    }
                }

                libraries.add(
                    ImportedLibrary(dllName, functions)
                )

                if (total >= MAX_TOTAL_FUNCTIONS) {
                    warnings.add("Limite total de funções atingido.")
                    break
                }

            } catch (e: Exception) {
                warnings.add(
                    "Descritor $index: ${e.message ?: "Erro de leitura."}"
                )
                break
            }
        }

        if (!ended) {
            warnings.add(
                "O fim da tabela de importações não foi confirmado."
            )
        }

        return libraries
    }

    private fun analyzeReader(reader: Reader): AnalysisResult {
        val dos = reader.read(0, 64)

        require(u16(dos, 0) == 0x5A4D) {
            "Assinatura MZ inválida."
        }

        val peOffset = u32(dos, 0x3C)

        require(peOffset in 64L..16777216L) {
            "Offset PE inválido."
        }

        val coff = reader.read(peOffset, 24)

        require(coff.getInt(0) == 0x00004550) {
            "Assinatura PE inválida."
        }

        val machine = u16(coff, 4)
        val sectionCount = u16(coff, 6)
        val optionalSize = u16(coff, 20)

        require(sectionCount in 1..MAX_SECTIONS)
        require(optionalSize >= 64)

        val optional = reader.read(
            peOffset + 24, optionalSize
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

        val table = reader.read(
            peOffset + 24 + optionalSize,
            sectionCount * 40
        )

        val sections = mutableListOf<Section>()

        for (index in 0 until sectionCount) {
            val base = index * 40
            val bytes = ByteArray(8)

            for (i in 0 until 8) {
                bytes[i] = table.get(base + i)
            }

            val zero = bytes.indexOf(0.toByte())
            val length = if (zero >= 0) zero else 8

            val name = String(
                bytes, 0, length, Charsets.US_ASCII
            )

            sections.add(
                Section(
                    name = name,
                    virtualSize = u32(table, base + 8),
                    virtualAddress = u32(table, base + 12),
                    rawSize = u32(table, base + 16),
                    rawPointer = u32(table, base + 20)
                )
            )
        }

        val warnings = mutableListOf<String>()
        val countOffset = if (is64Bit) 108 else 92
        val directoryStart = if (is64Bit) 112 else 96

        var importRva = 0L
        var importSize = 0L

        if (optionalSize >= countOffset + 4) {
            val directoryCount = u32(optional, countOffset)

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

        val imports = readImports(
            reader, sections, headersSize,
            importRva, importSize, is64Bit, warnings
        )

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

        return AnalysisResult(
            success = true,
            report = report,
            sections = sections,
            imports = imports
        )
    }

    fun analyze(
        context: Context,
        uri: Uri
    ): AnalysisResult {
        var temporaryFile: File? = null

        return try {
            val resolver = context.contentResolver

            val descriptor = resolver.openFileDescriptor(uri, "r")
                ?: error("Não foi possível abrir o arquivo.")

            descriptor.use { pfd ->
                val input = java.io.FileInputStream(pfd.fileDescriptor)

                val seekable = try {
                    val channel = input.channel
                    channel.position(0)
                    channel.size() > 0
                } catch (e: Exception) {
                    false
                }

                if (seekable) {
                    analyzeReader(Reader(input.channel))
                } else {
                    input.close()

                    val temp = File.createTempFile(
                        "pes_pe_", ".tmp", context.cacheDir
                    )
                    temporaryFile = temp

                    val stream = resolver.openInputStream(uri)
                        ?: error("Não foi possível ler o executável.")

                    stream.use { source ->
                        temp.outputStream().use { target ->
                            source.copyTo(target, 65536)
                        }
                    }

                    RandomAccessFile(temp, "r").use { file ->
                        analyzeReader(Reader(file.channel))
                    }
                }
            }
        } catch (e: Exception) {
            AnalysisResult(
                success = false,
                report = "ERRO NA ANÁLISE PE\n" +
                    (e.message ?: "Erro desconhecido.")
            )
        } finally {
            temporaryFile?.delete()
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
