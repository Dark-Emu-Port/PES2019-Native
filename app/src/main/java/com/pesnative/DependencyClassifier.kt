package com.pesnative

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
            .lowercase(java.util.Locale.ROOT)
            .removeSuffix(".dll")

        return when {
            name.startsWith("d3d") ||
            name.startsWith("dxgi") ||
            name.startsWith("d3dx") ||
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
            name.startsWith("api-ms-win-crt-") -> "Runtime C/C++"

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
        appendLine("MAPA DE DEPENDÊNCIAS PES 2019")
        appendLine("=============================")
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

        val grouped = imports.groupBy { classify(it.name) }

        for (category in categories) {
            val libraries = grouped[category]
                ?.sortedBy { it.name.lowercase() }
                .orEmpty()

            if (libraries.isEmpty()) continue

            appendLine()
            appendLine(category.uppercase())
            appendLine("-----------------------------")

            for (library in libraries) {
                appendLine(
                    "${library.name}: " +
                        "${library.functions.size} símbolos"
                )
            }
        }

        appendLine()
        appendLine("Classificação preliminar pelo nome da DLL.")
        appendLine("Não verifica compatibilidade com Android.")
    }
}
