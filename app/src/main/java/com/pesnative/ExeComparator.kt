package com.pesnative

import android.content.Context
import android.net.Uri
import java.security.MessageDigest

object ExeComparator {

    private const val ORIGINAL = "PES2019_original.exe"
    private const val CURRENT = "PES2019.exe"

    private fun sha256(
        context: Context,
        uri: Uri
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)

        val stream = context.contentResolver.openInputStream(uri)
            ?: error("Não foi possível abrir o executável.")

        stream.use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }

        return digest.digest().joinToString("") {
            "%02x".format(it.toInt() and 0xFF)
        }
    }

    private fun importSet(
        result: PeAnalyzer.AnalysisResult
    ): Set<String> {
        return result.imports.flatMap { library ->
            library.functions.map { function ->
                val symbol = function.name
                    ?: "ordinal:${function.ordinal}"

                "${library.name.lowercase()}!$symbol"
            }
        }.toSet()
    }

    fun compare(
        context: Context,
        treeUri: Uri
    ): String {
        return try {
            val currentUri = PeAnalyzer.findExecutable(
                context, treeUri, CURRENT
            ) ?: error("$CURRENT não encontrado.")

            val originalUri = PeAnalyzer.findExecutable(
                context, treeUri, ORIGINAL
            ) ?: error("$ORIGINAL não encontrado.")

            val current = PeAnalyzer.analyze(context, currentUri)
            val original = PeAnalyzer.analyze(context, originalUri)

            require(current.success) { current.report }
            require(original.success) { original.report }

            val currentHash = sha256(context, currentUri)
            val originalHash = sha256(context, originalUri)

            val currentImports = importSet(current)
            val originalImports = importSet(original)

            val currentDlls = current.imports
                .map { it.name.lowercase() }.toSet()

            val originalDlls = original.imports
                .map { it.name.lowercase() }.toSet()

            buildString {
                appendLine("COMPARAÇÃO PES 2019")
                appendLine("==========================")
                appendLine()
                appendLine("SHA-256")
                appendLine("$CURRENT:")
                appendLine(currentHash)
                appendLine("$ORIGINAL:")
                appendLine(originalHash)
                appendLine()

                if (currentHash == originalHash) {
                    appendLine("Hashes iguais: arquivos praticamente idênticos.")
                } else {
                    appendLine("Hashes diferentes: arquivos diferentes.")
                }

                appendLine()
                appendLine("SEÇÕES")
                appendLine("--------------------------")
                appendLine("Atual: ${current.sections.size}")
                appendLine("Original: ${original.sections.size}")

                val currentSections = current.sections
                    .associateBy { it.name }

                val originalSections = original.sections
                    .associateBy { it.name }

                val names = currentSections.keys +
                    originalSections.keys

                for (name in names.sorted()) {
                    val a = currentSections[name]
                    val b = originalSections[name]

                    when {
                        a == null -> appendLine(
                            "$name: somente no original"
                        )

                        b == null -> appendLine(
                            "$name: somente no atual"
                        )

                        a == b -> appendLine(
                            "$name: metadados iguais"
                        )

                        else -> {
                            appendLine("$name: metadados diferentes")
                            appendLine("  Atual: $a")
                            appendLine("  Original: $b")
                        }
                    }
                }

                appendLine()
                appendLine("IMPORTAÇÕES")
                appendLine("--------------------------")
                appendLine("DLLs atuais: ${currentDlls.size}")
                appendLine("DLLs originais: ${originalDlls.size}")
                appendLine("Símbolos atuais: ${currentImports.size}")
                appendLine("Símbolos originais: ${originalImports.size}")

                appendLine()
                appendLine("DLLs somente no atual:")
                (currentDlls - originalDlls).sorted()
                    .forEach { appendLine("- $it") }

                appendLine()
                appendLine("DLLs somente no original:")
                (originalDlls - currentDlls).sorted()
                    .forEach { appendLine("- $it") }

                appendLine()
                appendLine("Funções somente no atual:")
                (currentImports - originalImports).sorted()
                    .forEach { appendLine("- $it") }

                appendLine()
                appendLine("Funções somente no original:")
                (originalImports - currentImports).sorted()
                    .forEach { appendLine("- $it") }

                if (current.report.contains("AVISOS") ||
                    original.report.contains("AVISOS")
                ) {
                    appendLine()
                    appendLine("ATENÇÃO: o analisador emitiu avisos.")
                    appendLine("A comparação pode estar incompleta.")
                }

                appendLine()
                appendLine("==========================")
                appendLine("FIM DA COMPARAÇÃO")
            }
        } catch (e: Exception) {
            "ERRO NA COMPARAÇÃO\n${e.message ?: "Erro desconhecido."}"
        }
    }
}
