package com.pesnative

import android.content.Context
import android.net.Uri
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

object ExeComparator {

    private const val BUFFER_SIZE = 65536

    private data class SectionHash(
        val section: PeAnalyzer.Section,
        val hash: String
    )

    private data class Directory(
        val address: Long,
        val size: Long
    )

    private data class Header(
        val fields: Map<String, Long>,
        val directories: List<Directory>
    )

    private val directoryNames = listOf(
        "Export",
        "Import",
        "Resource",
        "Exception",
        "Security",
        "Base Relocation",
        "Debug",
        "Architecture",
        "Global Pointer",
        "TLS",
        "Load Config",
        "Bound Import",
        "IAT",
        "Delay Import",
        "CLR",
        "Reserved"
    )

    fun compare(
        context: Context,
        treeUri: Uri
    ): String {

        val report = StringBuilder()

        report.appendLine("COMPARAÇÃO PES 2019")
        report.appendLine("==========================")

        try {
            val uriA = PeAnalyzer.findExecutable(
                context, treeUri, "PES2019.exe"
            ) ?: error("PES2019.exe não encontrado.")

            val uriB = PeAnalyzer.findExecutable(
                context, treeUri, "PES2019_original.exe"
            ) ?: error("PES2019_original.exe não encontrado.")

            report.appendLine("Arquivo A: PES2019.exe")
            report.appendLine("Arquivo B: PES2019_original.exe")
            report.appendLine()

            val a = PeAnalyzer.analyze(context, uriA)
            val b = PeAnalyzer.analyze(context, uriB)

            if (!a.success || !b.success) {
                if (!a.success) report.appendLine(a.report)
                if (!b.success) report.appendLine(b.report)
                return report.toString()
            }

            val hashA = hashRange(context, uriA, 0, null)
            val hashB = hashRange(context, uriB, 0, null)

            report.appendLine("SHA-256 DOS ARQUIVOS")
            report.appendLine("--------------------------")
            report.appendLine("A: $hashA")
            report.appendLine("B: $hashB")
            report.appendLine(
                "Resultado: ${status(hashA == hashB)}"
            )

            val headerA = readHeader(context, uriA)
            val headerB = readHeader(context, uriB)

            var headerDifferences = 0

            report.appendLine()
            report.appendLine("CABEÇALHOS PE")
            report.appendLine("--------------------------")

            val keys = headerA.fields.keys +
                headerB.fields.keys

            for (key in keys) {
                val valueA = headerA.fields[key]
                val valueB = headerB.fields[key]

                val equal = valueA == valueB
                if (!equal) headerDifferences++

                report.appendLine(
                    "$key: ${status(equal)}"
                )
                report.appendLine("  A: ${hex(valueA)}")
                report.appendLine("  B: ${hex(valueB)}")
            }

            report.appendLine()
            report.appendLine("DIRETÓRIOS DE DADOS")
            report.appendLine("--------------------------")

            var directoryDifferences = 0
            val count = maxOf(
                headerA.directories.size,
                headerB.directories.size
            )

            for (i in 0 until count) {
                val dirA = headerA.directories.getOrNull(i)
                val dirB = headerB.directories.getOrNull(i)

                val equal = dirA == dirB
                if (!equal) directoryDifferences++

                val name = directoryNames.getOrNull(i)
                    ?: "Diretório $i"

                report.appendLine()
                report.appendLine("$i. $name: ${status(equal)}")
                report.appendLine("  A: ${directoryText(dirA)}")
                report.appendLine("  B: ${directoryText(dirB)}")
            }

            report.appendLine()
            report.appendLine("IMPORTAÇÕES")
            report.appendLine("--------------------------")

            val dllsA = a.imports.map {
                it.name.lowercase()
            }.toSet()

            val dllsB = b.imports.map {
                it.name.lowercase()
            }.toSet()

            val symbolsA = symbols(a.imports)
            val symbolsB = symbols(b.imports)

            report.appendLine("DLLs A: ${dllsA.size}")
            report.appendLine("DLLs B: ${dllsB.size}")
            report.appendLine("Símbolos A: ${symbolsA.size}")
            report.appendLine("Símbolos B: ${symbolsB.size}")
            report.appendLine("DLLs iguais: ${dllsA == dllsB}")
            report.appendLine(
                "Símbolos iguais: ${symbolsA == symbolsB}"
            )

            for (symbol in (symbolsA - symbolsB).sorted()) {
                report.appendLine("Somente A: $symbol")
            }

            for (symbol in (symbolsB - symbolsA).sorted()) {
                report.appendLine("Somente B: $symbol")
            }

            if (a.report.contains("AVISOS\n") ||
                b.report.contains("AVISOS\n")
            ) {
                report.appendLine()
                report.appendLine(
                    "Atenção: a análise PE apresentou avisos. " +
                    "A comparação de importações pode ser parcial."
                )
            }

            report.appendLine()
            report.appendLine("HASHES DAS SEÇÕES")
            report.appendLine("--------------------------")

            val sectionsA = sectionHashes(context, uriA, a)
            val remainingB = sectionHashes(
                context, uriB, b
            ).toMutableList()

            val totalB = remainingB.size

            var equalSections = 0
            var differentSections = 0
            var unmatched = 0

            for ((index, itemA) in sectionsA.withIndex()) {
                val s = itemA.section

                val match = remainingB.indexOfFirst {
                    it.section.name == s.name &&
                    it.section.virtualAddress == s.virtualAddress
                }

                report.appendLine()
                report.appendLine("Seção ${index + 1}: ${s.name}")

                if (match < 0) {
                    unmatched++
                    report.appendLine("Sem correspondência em B.")
                    continue
                }

                val itemB = remainingB.removeAt(match)

                report.appendLine("Tamanho A: ${s.rawSize} bytes")
                report.appendLine(
                    "Tamanho B: ${itemB.section.rawSize} bytes"
                )

                val equal = itemA.hash == itemB.hash

                if (equal) {
                    equalSections++
                } else {
                    differentSections++
                }

                report.appendLine("Conteúdo: ${status(equal)}")

                if (!equal) {
                    report.appendLine("SHA A: ${itemA.hash}")
                    report.appendLine("SHA B: ${itemB.hash}")
                }
            }

            for (item in remainingB) {
                unmatched++
                report.appendLine(
                    "Somente em B: ${item.section.name}"
                )
            }

            report.appendLine()
            report.appendLine("RESUMO")
            report.appendLine("==========================")
            report.appendLine(
                "Diferenças nos campos PE: $headerDifferences"
            )
            report.appendLine(
                "Diretórios diferentes: $directoryDifferences"
            )
            report.appendLine("Seções A: ${sectionsA.size}")
            report.appendLine("Seções B: $totalB")
            report.appendLine("Conteúdo igual: $equalSections")
            report.appendLine(
                "Conteúdo diferente: $differentSections"
            )
            report.appendLine("Sem correspondência: $unmatched")
            report.appendLine()
            report.appendLine("Nenhum arquivo foi modificado.")

        } catch (e: Exception) {
            report.appendLine()
            report.appendLine("ERRO NA COMPARAÇÃO")
            report.appendLine(
                e.message ?: e.javaClass.simpleName
            )
        }

        return report.toString()
    }

    private fun symbols(
        imports: List<PeAnalyzer.ImportedLibrary>
    ): Set<String> = imports.flatMap { library ->
        library.functions.map { function ->
            val symbol = function.name ?: "#${function.ordinal}"
            "${library.name.lowercase()}:$symbol"
        }
    }.toSet()

    private fun sectionHashes(
        context: Context,
        uri: Uri,
        result: PeAnalyzer.AnalysisResult
    ): List<SectionHash> = result.sections.map { section ->
        SectionHash(
            section,
            hashRange(
                context,
                uri,
                section.rawPointer,
                section.rawSize
            )
        )
    }

    private fun readHeader(
        context: Context,
        uri: Uri
    ): Header {

        val dos = readAt(context, uri, 0, 64)

        require(u16(dos, 0) == 0x5A4D) {
            "Assinatura MZ inválida."
        }

        val peOffset = u32(dos, 0x3C)

        require(peOffset in 64L..16777216L) {
            "Offset PE inválido."
        }

        val coff = readAt(context, uri, peOffset, 24)

        require(coff.getInt(0) == 0x00004550) {
            "Assinatura PE inválida."
        }

        val optionalSize = u16(coff, 20)
        require(optionalSize >= 64)

        val opt = readAt(
            context, uri, peOffset + 24, optionalSize
        )

        val magic = u16(opt, 0)
        require(magic == 0x10B || magic == 0x20B) {
            "Formato PE não suportado."
        }

        val is64 = magic == 0x20B

        val imageBase = if (is64) {
            opt.getLong(24)
        } else {
            u32(opt, 28)
        }

        val fields = linkedMapOf(
            "Offset PE" to peOffset,
            "Machine" to u16(coff, 4).toLong(),
            "Number of Sections" to u16(coff, 6).toLong(),
            "Optional Header Size" to optionalSize.toLong(),
            "Characteristics" to u16(coff, 22).toLong(),
            "PE Magic" to magic.toLong(),
            "Entry Point RVA" to u32(opt, 16),
            "Image Base" to imageBase,
            "Section Alignment" to u32(opt, 32),
            "File Alignment" to u32(opt, 36),
            "Size of Image" to u32(opt, 56),
            "Size of Headers" to u32(opt, 60)
        )

        val countOffset = if (is64) 108 else 92
        val directoryStart = if (is64) 112 else 96

        require(optionalSize >= countOffset + 4) {
            "Contagem de diretórios indisponível."
        }

        val directoryCount = u32(opt, countOffset)
        val available = (optionalSize - directoryStart) / 8

        require(directoryCount <= available.toLong()) {
            "Tabela de diretórios incompleta."
        }

        fields["Number of Data Directories"] = directoryCount

        val directories = mutableListOf<Directory>()

        for (i in 0 until directoryCount.toInt()) {
            val offset = directoryStart + i * 8

            directories.add(
                Directory(
                    address = u32(opt, offset),
                    size = u32(opt, offset + 4)
                )
            )
        }

        return Header(fields, directories)
    }

    private fun readAt(
        context: Context,
        uri: Uri,
        offset: Long,
        size: Int
    ): ByteBuffer {

        require(offset >= 0 && size > 0)

        val input = context.contentResolver.openInputStream(uri)
            ?: error("Não foi possível abrir o executável.")

        val bytes = ByteArray(size)

        input.use {
            skipFully(it, offset)

            var position = 0
            while (position < size) {
                val n = it.read(bytes, position, size - position)

                check(n > 0) {
                    "Fim inesperado do arquivo."
                }

                position += n
            }
        }

        return ByteBuffer.wrap(bytes)
            .order(ByteOrder.LITTLE_ENDIAN)
    }

    private fun hashRange(
        context: Context,
        uri: Uri,
        offset: Long,
        size: Long?
    ): String {

        require(offset >= 0)
        require(size == null || size >= 0)

        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)

        val input = context.contentResolver.openInputStream(uri)
            ?: error("Não foi possível abrir o executável.")

        input.use {
            skipFully(it, offset)

            var remaining = size

            while (remaining == null || remaining > 0L) {
                val requested = if (remaining == null) {
                    buffer.size
                } else {
                    minOf(remaining, buffer.size.toLong()).toInt()
                }

                val n = it.read(buffer, 0, requested)

                if (n < 0) {
                    check(remaining == null || remaining == 0L) {
                        "Seção termina além do fim do arquivo."
                    }
                    break
                }

                check(n > 0) {
                    "Falha na leitura do arquivo."
                }

                digest.update(buffer, 0, n)

                if (remaining != null) {
                    remaining -= n.toLong()
                }
            }
        }

        return digest.digest().joinToString("") {
            "%02x".format(it.toInt() and 0xFF)
        }
    }

    private fun skipFully(input: InputStream, amount: Long) {
        var remaining = amount
        val buffer = ByteArray(BUFFER_SIZE)

        while (remaining > 0) {
            val skipped = input.skip(remaining)

            if (skipped > 0) {
                remaining -= skipped
            } else {
                val n = input.read(
                    buffer,
                    0,
                    minOf(remaining, buffer.size.toLong()).toInt()
                )

                check(n > 0) {
                    "Offset além do fim do arquivo."
                }

                remaining -= n.toLong()
            }
        }
    }

    private fun u16(b: ByteBuffer, offset: Int): Int =
        b.getShort(offset).toInt() and 0xFFFF

    private fun u32(b: ByteBuffer, offset: Int): Long =
        b.getInt(offset).toLong() and 0xFFFFFFFFL

    private fun hex(value: Long?): String =
        value?.let {
            "0x" + java.lang.Long.toUnsignedString(it, 16).uppercase()
        } ?: "Ausente"

    private fun status(equal: Boolean): String =
        if (equal) "IGUAL" else "DIFERENTE"

    private fun directoryText(directory: Directory?): String {
        if (directory == null) return "Ausente"

        return "Endereço=${hex(directory.address)}, " +
            "Tamanho=${directory.size} bytes"
    }
}
