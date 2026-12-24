package com.pesnative

import android.content.Context
import android.net.Uri
import java.io.InputStream
import java.security.MessageDigest

object ExeComparator {

    private const val BUFFER_SIZE = 64 * 1024

    private data class SectionHash(
        val name: String,
        val virtualAddress: Long,
        val rawPointer: Long,
        val rawSize: Long,
        val hash: String
    )

    fun compare(
        context: Context,
        treeUri: Uri
    ): String {

        val report = StringBuilder()

        report.appendLine("COMPARAÇÃO PES 2019")
        report.appendLine("==========================")

        try {
            val firstUri = PeAnalyzer.findExecutable(
                context,
                treeUri,
                "PES2019.exe"
            ) ?: return "Erro: PES2019.exe não encontrado."

            val secondUri = PeAnalyzer.findExecutable(
                context,
                treeUri,
                "PES2019_original.exe"
            ) ?: return "Erro: PES2019_original.exe não encontrado."

            report.appendLine("Arquivo A: PES2019.exe")
            report.appendLine("Arquivo B: PES2019_original.exe")
            report.appendLine()

            val first = PeAnalyzer.analyze(context, firstUri)
            val second = PeAnalyzer.analyze(context, secondUri)

            if (!first.success || !second.success) {
                report.appendLine("Falha na análise PE.")

                if (!first.success) {
                    report.appendLine(first.report)
                }

                if (!second.success) {
                    report.appendLine(second.report)
                }

                return report.toString()
            }

            val firstHash = hashFile(context, firstUri)
            val secondHash = hashFile(context, secondUri)

            report.appendLine("SHA-256 DOS ARQUIVOS")
            report.appendLine("--------------------------")
            report.appendLine("A: $firstHash")
            report.appendLine("B: $secondHash")
            report.appendLine(
                if (firstHash == secondHash)
                    "Resultado: iguais"
                else
                    "Resultado: diferentes"
            )
            report.appendLine()

            report.appendLine("IMPORTAÇÕES")
            report.appendLine("--------------------------")

            val importsA = first.imports.flatMap { library ->
                library.functions.map { function ->
                    val symbol = function.name
                        ?: "#${function.ordinal}"

                    "${library.name.lowercase()}:$symbol"
                }
            }.toSet()

            val importsB = second.imports.flatMap { library ->
                library.functions.map { function ->
                    val symbol = function.name
                        ?: "#${function.ordinal}"

                    "${library.name.lowercase()}:$symbol"
                }
            }.toSet()

            val dllsA = first.imports
                .map { it.name.lowercase() }.toSet()

            val dllsB = second.imports
                .map { it.name.lowercase() }.toSet()

            report.appendLine("DLLs A: ${dllsA.size}")
            report.appendLine("DLLs B: ${dllsB.size}")
            report.appendLine("Símbolos A: ${importsA.size}")
            report.appendLine("Símbolos B: ${importsB.size}")
            report.appendLine(
                "DLLs iguais: ${dllsA == dllsB}"
            )
            report.appendLine(
                "Símbolos iguais: ${importsA == importsB}"
            )

            val onlyA = importsA - importsB
            val onlyB = importsB - importsA

            if (onlyA.isNotEmpty()) {
                report.appendLine("Somente em A:")
                onlyA.sorted().forEach {
                    report.appendLine("  $it")
                }
            }

            if (onlyB.isNotEmpty()) {
                report.appendLine("Somente em B:")
                onlyB.sorted().forEach {
                    report.appendLine("  $it")
                }
            }

            report.appendLine()
            report.appendLine("HASHES DAS SEÇÕES")
            report.appendLine("--------------------------")

            val sectionsA = first.sections.map { section ->
                SectionHash(
                    name = section.name,
                    virtualAddress = section.virtualAddress,
                    rawPointer = section.rawPointer,
                    rawSize = section.rawSize,
                    hash = hashRange(
                        context,
                        firstUri,
                        section.rawPointer,
                        section.rawSize
                    )
                )
            }

            val sectionsB = second.sections.map { section ->
                SectionHash(
                    name = section.name,
                    virtualAddress = section.virtualAddress,
                    rawPointer = section.rawPointer,
                    rawSize = section.rawSize,
                    hash = hashRange(
                        context,
                        secondUri,
                        section.rawPointer,
                        section.rawSize
                    )
                )
            }

            var equal = 0
            var different = 0
            var unmatched = 0

            val remainingB = sectionsB.toMutableList()

            sectionsA.forEachIndexed { index, a ->

                val matchIndex = remainingB.indexOfFirst {
                    it.name == a.name &&
                    it.virtualAddress == a.virtualAddress
                }

                report.appendLine()
                report.appendLine(
                    "Seção ${index + 1}: ${a.name}"
                )

                if (matchIndex < 0) {
                    unmatched++
                    report.appendLine(
                        "Sem seção correspondente em B."
                    )
                    return@forEachIndexed
                }

                val b = remainingB.removeAt(matchIndex)

                report.appendLine(
                    "Tamanho A: ${a.rawSize} bytes"
                )
                report.appendLine(
                    "Tamanho B: ${b.rawSize} bytes"
                )

                if (a.hash == b.hash) {
                    equal++
                    report.appendLine("Conteúdo: IGUAL")
                } else {
                    different++
                    report.appendLine("Conteúdo: DIFERENTE")
                    report.appendLine("SHA A: ${a.hash}")
                    report.appendLine("SHA B: ${b.hash}")
                }
            }

            remainingB.forEach {
                unmatched++
                report.appendLine(
                    "Somente em B: ${it.name}"
                )
            }

            report.appendLine()
            report.appendLine("RESUMO")
            report.appendLine("==========================")
            report.appendLine("Seções A: ${sectionsA.size}")
            report.appendLine("Seções B: ${sectionsB.size}")
            report.appendLine("Conteúdo igual: $equal")
            report.appendLine("Conteúdo diferente: $different")
            report.appendLine("Sem correspondência: $unmatched")

            if (different == 0 && unmatched == 0 &&
                firstHash != secondHash
            ) {
                report.appendLine()
                report.appendLine(
                    "Os dados brutos das seções coincidem, " +
                    "mas os arquivos completos diferem. " +
                    "A diferença pode estar nos cabeçalhos, " +
                    "intervalos entre seções ou dados adicionais."
                )
            }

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

    private fun hashFile(
        context: Context,
        uri: Uri
    ): String {

        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)

        val stream = context.contentResolver
            .openInputStream(uri)
            ?: error("Não foi possível abrir o arquivo.")

        stream.use { input ->
            while (true) {
                val count = input.read(buffer)

                if (count < 0) break
                if (count == 0) continue

                digest.update(buffer, 0, count)
            }
        }

        return toHex(digest.digest())
    }

    private fun hashRange(
        context: Context,
        uri: Uri,
        offset: Long,
        size: Long
    ): String {

        require(offset >= 0 && size >= 0) {
            "Intervalo de seção inválido."
        }

        val digest = MessageDigest.getInstance("SHA-256")

        if (size == 0L) {
            return toHex(digest.digest())
        }

        val buffer = ByteArray(BUFFER_SIZE)

        val stream = context.contentResolver
            .openInputStream(uri)
            ?: error("Não foi possível abrir o executável.")

        stream.use { input ->

            skipFully(input, offset)

            var remaining = size

            while (remaining > 0L) {

                val requested = minOf(
                    remaining,
                    buffer.size.toLong()
                ).toInt()

                val count = input.read(
                    buffer,
                    0,
                    requested
                )

                if (count < 0) {
                    error(
                        "Fim inesperado do arquivo " +
                        "durante a leitura da seção."
                    )
                }

                if (count == 0) continue

                digest.update(buffer, 0, count)
                remaining -= count.toLong()
            }
        }

        return toHex(digest.digest())
    }

    private fun skipFully(
        input: InputStream,
        amount: Long
    ) {

        var remaining = amount
        val buffer = ByteArray(BUFFER_SIZE)

        while (remaining > 0L) {

            val skipped = input.skip(remaining)

            if (skipped > 0L) {
                remaining -= skipped
                continue
            }

            val count = input.read(
                buffer,
                0,
                minOf(
                    remaining,
                    buffer.size.toLong()
                ).toInt()
            )

            if (count < 0) {
                error("Offset além do fim do arquivo.")
            }

            remaining -= count.toLong()
        }
    }

    private fun toHex(bytes: ByteArray): String {
        return bytes.joinToString("") {
            "%02x".format(it.toInt() and 0xff)
        }
    }
}
