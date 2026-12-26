package com.pesnative

import java.util.Locale

object DependencyClassifier {

    private const val IMPLEMENTED = "Implementado"
    private const val NEEDS_TRANSLATION = "Precisa de tradução"
    private const val NOT_IMPLEMENTED = "Não implementado"
    private const val NOT_VERIFIED = "Não verificado"

    private val categories = listOf(
        "Sistema e interface",
        "Gráficos",
        "Áudio",
        "Controles",
        "Rede",
        "Runtime C/C++",
        "Outras dependências"
    )

    private val systemLibraries = setOf(
        "kernel32", "kernelbase", "ntdll",
        "user32", "gdi32", "advapi32",
        "shell32", "shlwapi", "ole32",
        "oleaut32", "comdlg32", "comctl32",
        "version", "psapi", "winmm",
        "secur32", "bcrypt", "crypt32",
        "rpcrt4", "setupapi", "cfgmgr32"
    )

    private val graphicsLibraries = setOf(
        "opengl32", "vulkan-1", "dxgi",
        "d3d9", "d3d10", "d3d11", "d3d12",
        "d3dcompiler", "dcomp", "dwrite",
        "d2d1", "d3dx9", "d3dx10", "d3dx11"
    )

    private val audioLibraries = setOf(
        "dsound", "mmdevapi", "avrt",
        "xaudio2", "xactengine",
        "x3daudio", "audioclient"
    )

    private val inputLibraries = setOf(
        "xinput", "dinput8", "hid"
    )

    private val networkLibraries = setOf(
        "wininet", "winhttp", "iphlpapi",
        "dnsapi", "ws2_32", "mswsock",
        "wship6", "netapi32"
    )

    private fun normalizeLibrary(libraryName: String): String {
        return libraryName
            .substringAfterLast('\\')
            .substringAfterLast('/')
            .lowercase(Locale.ROOT)
            .removeSuffix(".dll")
    }

    fun classify(libraryName: String): String {
        val name = normalizeLibrary(libraryName)

        return when {
            name.startsWith("d3d") ||
            name.startsWith("dxgi") ||
            name.startsWith("d2d") ||
            name in graphicsLibraries -> "Gráficos"

            name.startsWith("xaudio") ||
            name.startsWith("xact") ||
            name.startsWith("x3daudio") ||
            name in audioLibraries -> "Áudio"

            name.startsWith("xinput") ||
            name in inputLibraries -> "Controles"

            name.startsWith("ws2_") ||
            name in networkLibraries -> "Rede"

            name.startsWith("msvcr") ||
            name.startsWith("msvcp") ||
            name.startsWith("vcruntime") ||
            name.startsWith("api-ms-win-crt-") ||
            name == "ucrtbase" -> "Runtime C/C++"

            name in systemLibraries -> "Sistema e interface"

            else -> "Outras dependências"
        }
    }

    /**
     * Classificação preliminar de uma função importada.
     *
     * Não significa que a função já foi implementada.
     * A confirmação depende de uma implementação real
     * e de testes de equivalência.
     */
    fun classifyFunction(
        libraryName: String,
        functionName: String?,
        ordinal: Long?
    ): String {

        val library = normalizeLibrary(libraryName)

        val symbol = functionName
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return NOT_VERIFIED

        val lowerSymbol = symbol.lowercase(Locale.ROOT)

        // Bibliotecas proprietárias sem integração identificada.
        if (
            library == "steam_api64" ||
            library.startsWith("ansel")
        ) {
            return NOT_IMPLEMENTED
        }

        // Bibliotecas gráficas Windows.
        if (
            library.startsWith("d3d") ||
            library.startsWith("dxgi") ||
            library in graphicsLibraries
        ) {
            return NEEDS_TRANSLATION
        }

        // Áudio Windows.
        if (
            library.startsWith("xaudio") ||
            library.startsWith("xact") ||
            library.startsWith("x3daudio") ||
            library in audioLibraries
        ) {
            return NEEDS_TRANSLATION
        }

        // Controles Windows.
        if (
            library.startsWith("xinput") ||
            library in inputLibraries
        ) {
            return NEEDS_TRANSLATION
        }

        // Rede Windows.
        if (library in networkLibraries) {
            return NEEDS_TRANSLATION
        }

        // Runtime C/C++.
        if (
            library.startsWith("msvcr") ||
            library.startsWith("msvcp") ||
            library.startsWith("vcruntime") ||
            library.startsWith("api-ms-win-crt-") ||
            library == "ucrtbase"
        ) {
            return NEEDS_TRANSLATION
        }

        // APIs do sistema Windows.
        if (library in systemLibraries) {

            val androidNativeEquivalentCandidates = setOf(
                "virtualalloc",
                "virtualfree",
                "virtualprotect",
                "createfilew",
                "readfile",
                "writefile",
                "closehandle",
                "getmodulehandlew",
                "getprocaddress",
                "loadlibraryw",
                "getsysteminfo",
                "gettickcount",
                "sleep",
                "createeventw",
                "setevent",
                "resetevent",
                "waitforsingleobject",
                "createmutexw",
                "releasemutex",
                "initializecriticalsection",
                "entercriticalsection",
                "leavecriticalsection",
                "deletecriticalsection",
                "getlasterror",
                "setlasterror",
                "getcommandlinew",
                "getenvironmentvariablew",
                "getcurrentprocessid",
                "getcurrentthreadid"
            )

            return if (lowerSymbol in androidNativeEquivalentCandidates) {
                NEEDS_TRANSLATION
            } else {
                NEEDS_TRANSLATION
            }
        }

        // DLL desconhecida ou função sem regra específica.
        return NOT_VERIFIED
    }

    fun buildReport(
        imports: List<PeAnalyzer.ImportedLibrary>
    ): String = buildString {

        appendLine("MAPA DE COMPATIBILIDADE WINDOWS / ANDROID")
        appendLine("========================================")
        appendLine("DLLs analisadas: ${imports.size}")

        val totalFunctions = imports.sumOf {
            it.functions.size
        }

        appendLine("Símbolos importados: $totalFunctions")

        if (imports.isEmpty()) {
            appendLine()
            appendLine("Nenhuma importação disponível.")
            return@buildString
        }

        val results = imports.flatMap { library ->
            library.functions.map { function ->

                val status = classifyFunction(
                    library.name,
                    function.name,
                    function.ordinal
                )

                val symbolName = function.name
                    ?.takeIf { it.isNotBlank() }
                    ?: "Ordinal #${function.ordinal}"

                SymbolResult(
                    library = library.name,
                    category = classify(library.name),
                    symbol = symbolName,
                    status = status
                )
            }
        }

        val implemented = results.count {
            it.status == IMPLEMENTED
        }

        val needsTranslation = results.count {
            it.status == NEEDS_TRANSLATION
        }

        val notImplemented = results.count {
            it.status == NOT_IMPLEMENTED
        }

        val notVerified = results.count {
            it.status == NOT_VERIFIED
        }

        appendLine()
        appendLine("RESUMO DA COMPATIBILIDADE")
        appendLine("------------------------------")
        appendLine("Implementadas: $implemented")
        appendLine("Precisam de tradução: $needsTranslation")
        appendLine("Não implementadas: $notImplemented")
        appendLine("Não verificadas: $notVerified")

        appendLine()
        appendLine("DISTRIBUIÇÃO POR CATEGORIA")
        appendLine("------------------------------")

        for (category in categories) {
            val categoryResults = results.filter {
                it.category == category
            }

            if (categoryResults.isEmpty()) continue

            appendLine()
            appendLine("$category: ${categoryResults.size}")

            appendLine(
                "  Implementadas: " +
                    categoryResults.count {
                        it.status == IMPLEMENTED
                    }
            )

            appendLine(
                "  Precisam de tradução: " +
                    categoryResults.count {
                        it.status == NEEDS_TRANSLATION
                    }
            )

            appendLine(
                "  Não implementadas: " +
                    categoryResults.count {
                        it.status == NOT_IMPLEMENTED
                    }
            )

            appendLine(
                "  Não verificadas: " +
                    categoryResults.count {
                        it.status == NOT_VERIFIED
                    }
            )
        }

        appendLine()
        appendLine("DETALHAMENTO DAS FUNÇÕES")
        appendLine("==============================")

        for (category in categories) {

            val categoryResults = results
                .filter { it.category == category }
                .sortedWith(
                    compareBy(
                        { it.library.lowercase(Locale.ROOT) },
                        { it.symbol.lowercase(Locale.ROOT) }
                    )
                )

            if (categoryResults.isEmpty()) continue

            appendLine()
            appendLine(category.uppercase(Locale.ROOT))
            appendLine("------------------------------")

            val grouped = categoryResults.groupBy {
                it.library
            }

            for ((libraryName, symbols) in grouped) {

                appendLine()
                appendLine(
                    "$libraryName: ${symbols.size} funções"
                )

                for (symbol in symbols) {
                    appendLine(
                        "  [${symbol.status}] ${symbol.symbol}"
                    )
                }
            }
        }

        appendLine()
        appendLine("==============================")
        appendLine("FIM DO RELATÓRIO")
        appendLine()
        appendLine("IMPORTANTE:")
        appendLine(
            "Esta classificação é preliminar e baseada " +
                "no nome das DLLs e funções."
        )
        appendLine(
            "Nenhuma função é considerada implementada " +
                "sem comprovação de uma implementação real."
        )
        appendLine(
            "Precisa de tradução significa que a API " +
                "Windows exige uma camada de compatibilidade."
        )
        appendLine(
            "Não implementada indica uma dependência " +
                "sem integração identificada neste classificador."
        )
        appendLine(
            "Não verificada indica que ainda faltam " +
                "informações para uma conclusão."
        )
    }

    private data class SymbolResult(
        val library: String,
        val category: String,
        val symbol: String,
        val status: String
    )
}
