package com.pesnative

import java.util.Locale

object DependencyClassifier {

    private val categories = listOf(
        "Sistema e interface",
        "Gráficos",
        "Áudio",
        "Controles",
        "Rede",
        "Runtime C/C++",
        "Outras dependências"
    )

    fun classify(libraryName: String): String {
        val name = libraryName
            .substringAfterLast('\\')
            .substringAfterLast('/')
            .lowercase(Locale.ROOT)
            .removeSuffix(".dll")

        return when {
            name.startsWith("d3d") ||
            name.startsWith("dxgi") ||
            name == "opengl32" ||
            name == "vulkan-1" ||
            name == "dcomp" ||
            name == "dwrite" -> "Gráficos"

            name.startsWith("xaudio") ||
            name.startsWith("xact") ||
            name.startsWith("x3daudio") ||
            name == "dsound" ||
            name == "mmdevapi" ||
            name == "avrt" -> "Áudio"

            name.startsWith("xinput") ||
            name == "dinput8" ||
            name == "hid" -> "Controles"

            name.startsWith("ws2_") ||
            name == "wininet" ||
            name == "winhttp" ||
            name == "iphlpapi" ||
            name == "dnsapi" -> "Rede"

            name.startsWith("msvcr") ||
            name.startsWith("msvcp") ||
            name.startsWith("vcruntime") ||
            name == "ucrtbase" ||
            name.startsWith("api-ms-win-crt-") ->
                "Runtime C/C++"

            name in setOf(
                "kernel32", "kernelbase", "ntdll",
                "user32", "gdi32", "advapi32",
                "shell32", "shlwapi", "ole32",
                "oleaut32", "comdlg32", "comctl32",
                "winmm", "version", "psapi"
            ) -> "Sistema e interface"

            else -> "Outras dependências"
        }
    }

    fun buildReport(
        imports: List<PeAnalyzer.ImportedLibrary>
    ): String = buildString {

        appendLine("MAPA DETALHADO DE DEPENDÊNCIAS")
        appendLine("==============================")
        appendLine("DLLs: ${imports.size}")
        appendLine(
            "Símbolos importados: " +
                imports.sumOf { it.functions.size }
        )

        if (imports.isEmpty()) {
            appendLine()
            appendLine("Nenhuma importação disponível.")
            return@buildString
        }

        val grouped = imports.groupBy {
            classify(it.name)
        }

        for (category in categories) {
            val libraries = grouped[category]
                ?.sortedBy {
                    it.name.lowercase(Locale.ROOT)
                }
                .orEmpty()

            if (libraries.isEmpty()) continue

            appendLine()
            appendLine(category.uppercase(Locale.ROOT))
            appendLine("------------------------------")

            for (library in libraries) {
                appendLine()
                appendLine(
                    "${library.name}: " +
                        "${library.functions.size} símbolos"
                )

                if (library.functions.isEmpty()) {
                    appendLine("  Nenhum símbolo disponível.")
                    continue
                }

                for ((index, function) in
                    library.functions.withIndex()
                ) {
                    val symbolName = function.name
                        ?.takeIf { it.isNotBlank() }

                    val description = if (symbolName != null) {
                        symbolName
                    } else {
                        "Ordinal #${function.ordinal}"
                    }

                    appendLine(
                        "  ${index + 1}. $description"
                    )
                }
            }
        }

        appendLine()
        appendLine("==============================")
        appendLine("FIM DO MAPA DE DEPENDÊNCIAS")
        appendLine()
        appendLine(
            "Categorias preliminares por nome da DLL."
        )
        appendLine(
            "Este relatório não verifica compatibilidade " +
                "com Android."
        )
    }
}
