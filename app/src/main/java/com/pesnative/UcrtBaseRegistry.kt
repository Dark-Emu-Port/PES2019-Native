package com.pesnative

import java.util.Locale

object UcrtBaseRegistry {

    private val functions =
        linkedMapOf<String, UcrtBaseFunction>()

    private fun normalize(name: String): String =
        name.trim().lowercase(Locale.ROOT)

    // ==================================================
    // FUNÇÕES DE MEMÓRIA
    // ==================================================

    private val memoryFunctions = setOf(
        "malloc", "calloc", "realloc", "free",
        "_malloc_base", "_calloc_base",
        "_realloc_base", "_free_base",
        "_aligned_malloc", "_aligned_free",
        "_aligned_realloc", "_aligned_offset_malloc",
        "_aligned_offset_realloc",
        "_msize", "_aligned_msize",
        "memcpy", "memmove", "memset", "memcmp",
        "memchr", "memcpy_s", "memmove_s"
    )

    private val criticalMemoryFunctions = setOf(
        "malloc", "calloc", "realloc", "free",
        "memcpy", "memmove", "memset",
        "_aligned_malloc", "_aligned_free"
    )

    // ==================================================
    // FUNÇÕES DE STRINGS
    // ==================================================

    private val stringPrefixes = listOf(
        "str", "_str", "wcs", "_wcs",
        "wcsc", "mbs", "_mbs",
        "tow", "wct", "mbtow", "wctom"
    )

    // ==================================================
    // 21 FUNÇÕES DE STRINGS VALIDADAS
    // ==================================================

    private val testedStringFunctions = listOf(
        "strlen",
        "strcmp",
        "strcpy",
        "strncpy",
        "strcat",
        "strchr",
        "strstr",
        "_stricmp",
        "strncmp",
        "strnlen",
        "strrchr",
        "strspn",
        "strcspn",
        "strpbrk",
        "_strnicmp",
        "strtok",
        "_strlwr",
        "_strupr",
        "_strrev",
        "_strset",
        "_strnset"
    )

    // ==================================================
    // 13 FUNÇÕES DE ENTRADA E SAÍDA VALIDADAS
    // ==================================================

    private val testedStdioFunctions = listOf(
        "printf",
        "sprintf",
        "snprintf",
        "puts",
        "putchar",
        "fopen",
        "fclose",
        "fread",
        "fwrite",
        "fseek",
        "ftell",
        "feof",
        "ferror"
    )

    // ==================================================
    // 20 FUNÇÕES MATEMÁTICAS VALIDADAS
    // ==================================================

    private val testedMathFunctions = listOf(
        "abs",
        "labs",
        "llabs",
        "sqrt",
        "pow",
        "ceil",
        "floor",
        "round",
        "trunc",
        "sin",
        "cos",
        "tan",
        "asin",
        "acos",
        "atan",
        "atan2",
        "log",
        "log10",
        "exp",
        "fmod"
    )

    // ==================================================
    // 9 FUNÇÕES DE DATA E HORA VALIDADAS
    // ==================================================

    private val testedTimeFunctions = listOf(
        "time",
        "clock",
        "difftime",
        "mktime",
        "localtime",
        "gmtime",
        "asctime",
        "ctime",
        "strftime"
    )

    // ==================================================
    // 13 FUNÇÕES CTYPE VALIDADAS
    // ==================================================

    private val testedCtypeFunctions = listOf(
        "isalpha",
        "isdigit",
        "isalnum",
        "islower",
        "isupper",
        "isspace",
        "ispunct",
        "isxdigit",
        "isprint",
        "isgraph",
        "iscntrl",
        "tolower",
        "toupper"
    )

    // ==================================================
    // 13 FUNÇÕES WCTYPE VALIDADAS
    // ==================================================

    private val testedWctypeFunctions = listOf(
        "iswalpha",
        "iswdigit",
        "iswalnum",
        "iswlower",
        "iswupper",
        "iswspace",
        "iswpunct",
        "iswxdigit",
        "iswprint",
        "iswgraph",
        "iswcntrl",
        "towlower",
        "towupper"
    )

    // ==================================================
    // 13 FUNÇÕES WCHAR
    // ==================================================

    private val testedWcharFunctions = listOf(
        "wcslen",
        "wcscmp",
        "wcsncmp",
        "wcscpy",
        "wcsncpy",
        "wcscat",
        "wcsncat",
        "wcschr",
        "wcsrchr",
        "wcsstr",
        "wcspbrk",
        "wcsspn",
        "wcscspn"
    )

    // ==================================================
    // 7 FUNÇÕES DE CONVERSÃO NUMÉRICA WCHAR
    // ==================================================

    private val testedWcharConvertFunctions = listOf(
        "wcstol",
        "wcstoul",
        "wcstoll",
        "wcstoull",
        "wcstof",
        "wcstod",
        "wcstold"
    )

    // ==================================================
    // 9 FUNÇÕES MULTIBYTE
    // ==================================================

    private val testedMultibyteFunctions = listOf(
        "mbstowcs",
        "wcstombs",
        "mbsrtowcs",
        "wcsrtombs",
        "mbrtowc",
        "wcrtomb",
        "mbsinit",
        "btowc",
        "wctob"
    )

    // ==================================================
    // 6 FUNÇÕES LOCALE
    // ==================================================

    private val testedLocaleFunctions = listOf(
        "setlocale",
        "localeconv",
        "strcoll",
        "strxfrm",
        "wcscoll",
        "wcsxfrm"
    )

    // ==================================================
    // 4 FUNÇÕES DE AMBIENTE TESTÁVEIS NO ANDROID
    // ==================================================

    private val testedEnvironmentFunctions = listOf(
        "getenv",
        "setenv",
        "unsetenv",
        "putenv"
    )

    // ==================================================
    // FUNÇÕES DE AMBIENTE MICROSOFT UCRT
    // ==================================================

    private val microsoftEnvironmentFunctions = setOf(
        "getenv_s",
        "_getenv_s",
        "_putenv",
        "_putenv_s",
        "_dupenv_s",
        "_wdupenv_s",
        "_wgetenv",
        "_wputenv",
        "_wputenv_s"
    )

    // ==================================================
    // ENTRADA E SAÍDA
    // ==================================================

    private val stdioPrefixes = listOf(
        "printf", "fprintf", "sprintf",
        "snprintf", "vprintf", "vfprintf",
        "vsprintf", "vsnprintf",
        "wprintf", "fwprintf", "swprintf",
        "vwprintf", "vfwprintf", "vswprintf",
        "_printf", "_fprintf", "_sprintf",
        "_snprintf", "_vprintf", "_vfprintf",
        "_vsnprintf", "scanf", "fscanf",
        "sscanf", "wscanf", "fwscanf",
        "swscanf", "puts", "putchar",
        "_stdio", "__stdio"
    )

    // ==================================================
    // ARQUIVOS
    // ==================================================

    private val filePrefixes = listOf(
        "fopen", "freopen", "fclose",
        "fread", "fwrite", "fseek", "ftell",
        "fget", "fput", "ferror", "feof",
        "fflush", "clearerr", "rewind",
        "setvbuf", "_fopen", "_wfopen",
        "_freopen", "_wfreopen",
        "_open", "_wopen", "_close",
        "_read", "_write", "_lseek",
        "_file", "_fileno", "_get_osfhandle",
        "_isatty", "_stat", "_wstat",
        "_access", "_waccess"
    )

    // ==================================================
    // MATEMÁTICA
    // ==================================================

    private val mathFunctions = setOf(
        "sin", "cos", "tan", "asin", "acos",
        "atan", "atan2", "sqrt", "pow",
        "exp", "log", "log10", "floor",
        "ceil", "round", "trunc", "fmod",
        "fabs", "abs", "labs", "llabs",
        "sinf", "cosf", "tanf", "asinf",
        "acosf", "atanf", "atan2f",
        "sqrtf", "powf", "expf", "logf",
        "log10f", "floorf", "ceilf",
        "roundf", "truncf", "fmodf", "fabsf",
        "sinh", "cosh", "tanh",
        "sinhf", "coshf", "tanhf"
    )

    // ==================================================
    // TEMPO
    // ==================================================

    private val timeFunctions = setOf(
        "time", "_time64", "_time32",
        "clock", "difftime", "_difftime64",
        "_difftime32", "localtime",
        "localtime_s", "_localtime64",
        "_localtime64_s", "gmtime",
        "gmtime_s", "_gmtime64",
        "_gmtime64_s", "mktime", "_mktime64",
        "strftime", "wcsftime", "_ftime64",
        "_ftime64_s", "_tzset"
    )

    // ==================================================
    // INICIALIZAÇÃO E RUNTIME
    // ==================================================

    private val runtimePrefixes = listOf(
        "_initterm", "_initialize", "_configure",
        "_seh", "__seh", "__security",
        "__report", "_invalid_parameter",
        "_invoke_watson", "_errno", "__errno",
        "_get_errno", "_set_errno",
        "_set_invalid_parameter",
        "_crt", "__crt", "_purecall",
        "_set_app_type", "_register",
        "_execute_onexit", "_initialize_onexit",
        "_cexit", "_c_exit", "atexit",
        "abort", "exit", "_exit"
    )

    // ==================================================
    // CLASSIFICAÇÃO
    // ==================================================

    private fun categoryFor(name: String): String {
        val n = normalize(name)

        return when {
            n in memoryFunctions -> "Memória"

            n in testedEnvironmentFunctions ||
                n in microsoftEnvironmentFunctions ->
                "Ambiente"

            n in testedCtypeFunctions ->
                "Caracteres"

            n in testedWctypeFunctions ->
                "Caracteres wide"

            n in testedWcharConvertFunctions ->
                "Conversão numérica wide"

            n in testedWcharFunctions ->
                "Strings wide"

            n in testedMultibyteFunctions ->
                "Conversão multibyte"

            n in testedLocaleFunctions ->
                "Locale"

            n in timeFunctions -> "Tempo"

            n in mathFunctions -> "Matemática"

            stdioPrefixes.any { n.startsWith(it) } ->
                "Entrada e saída formatada"

            filePrefixes.any { n.startsWith(it) } ->
                "Arquivos"

            runtimePrefixes.any { n.startsWith(it) } ->
                "Inicialização e runtime"

            stringPrefixes.any { n.startsWith(it) } ->
                "Strings e caracteres"

            n.startsWith("_lock") ||
                n.startsWith("_unlock") ||
                n.startsWith("_mtx") ||
                n.startsWith("_beginthread") ||
                n.startsWith("_endthread") ->
                "Threads e sincronização"

            n.startsWith("_getenv") ||
                n.startsWith("getenv") ||
                n.startsWith("_putenv") ||
                n.startsWith("_wdupenv") ||
                n.startsWith("_dupenv") ->
                "Ambiente"

            else -> "Outras"
        }
    }

    // ==================================================
    // PRIORIDADES
    // ==================================================

    private fun priorityFor(
        name: String,
        category: String
    ): UcrtFunctionPriority {
        val n = normalize(name)

        return when {
            n in criticalMemoryFunctions ->
                UcrtFunctionPriority.CRITICAL

            category == "Memória" ||
                category == "Inicialização e runtime" ||
                category == "Threads e sincronização" ||
                category == "Arquivos" ->
                UcrtFunctionPriority.HIGH

            category == "Matemática" ||
                category == "Caracteres" ||
                category == "Caracteres wide" ||
                category == "Strings wide" ||
                category == "Conversão numérica wide" ||
                category == "Conversão multibyte" ||
                category == "Locale" ||
                category == "Ambiente" ||
                category == "Strings e caracteres" ||
                category == "Tempo" ||
                category == "Entrada e saída formatada" ->
                UcrtFunctionPriority.NORMAL

            else ->
                UcrtFunctionPriority.LOW
        }
    }

    // ==================================================
    // IDENTIFICAÇÃO
    // ==================================================

    /**
     * Cria um registro somente se ainda não existir.
     * Nunca altera o status de um registro existente.
     */
    @Synchronized
    fun identify(name: String): UcrtBaseFunction? {

        val key = normalize(name)

        if (key.isEmpty()) return null

        functions[key]?.let {
            return it
        }

        val category = categoryFor(name)

        val function = UcrtBaseFunction(
            name = name.trim(),
            category = category,
            priority = priorityFor(name, category),
            status = UcrtFunctionStatus.IDENTIFIED,
            description = "Símbolo identificado na análise estática."
        )

        functions[key] = function

        return function
    }

    // ==================================================
    // REGISTRO
    // ==================================================

    @Synchronized
    fun register(function: UcrtBaseFunction): Boolean {

        val key = normalize(function.name)

        if (key.isEmpty()) return false

        val existing = functions[key]

        if (existing != null) {

            functions[key] = existing.copy(
                category = function.category,
                priority = function.priority,
                description = function.description.ifBlank {
                    existing.description
                },
                dependencies = (
                    existing.dependencies + function.dependencies
                ).distinct()
            )

            return false
        }

        functions[key] = function

        return true
    }

    @Synchronized
    fun registerAll(
        items: Collection<UcrtBaseFunction>
    ): Int {

        var added = 0

        for (item in items) {
            if (register(item)) {
                added++
            }
        }

        return added
    }

    // ==================================================
    // BUSCA
    // ==================================================

    @Synchronized
    fun find(name: String): UcrtBaseFunction? =
        functions[normalize(name)]

    // ==================================================
    // LISTAGEM
    // ==================================================

    @Synchronized
    fun all(): List<UcrtBaseFunction> =
        functions.values.toList()

    @Synchronized
    fun byCategory(
        category: String
    ): List<UcrtBaseFunction> =
        functions.values.filter {
            it.category.equals(category, true)
        }

    @Synchronized
    fun byPriority(
        priority: UcrtFunctionPriority
    ): List<UcrtBaseFunction> =
        functions.values.filter {
            it.priority == priority
        }

    // ==================================================
    // STATUS
    // ==================================================

    @Synchronized
    fun pending(): List<UcrtBaseFunction> =
        functions.values.filter {
            it.needsImplementation()
        }

    @Synchronized
    fun implemented(): List<UcrtBaseFunction> =
        functions.values.filter {
            it.isImplemented()
        }

    @Synchronized
    fun updateStatus(
        name: String,
        status: UcrtFunctionStatus
    ): Boolean {

        val key = normalize(name)

        val current = functions[key] ?: return false

        functions[key] = current.copy(
            status = status
        )

        return true
    }

    // ==================================================
    // REGISTRO DAS 21 FUNÇÕES DE STRINGS IMPLEMENTADAS
    // ==================================================

    @Synchronized
    fun markStringFunctionsImplemented(): Int {

        var updated = 0

        for (name in testedStringFunctions) {

            val function = identify(name) ?: continue

            if (function.status != UcrtFunctionStatus.IMPLEMENTED) {

                if (updateStatus(
                        name,
                        UcrtFunctionStatus.IMPLEMENTED
                    )
                ) {
                    updated++
                }
            }
        }

        return updated
    }

    fun testedStringFunctionsCount(): Int =
        testedStringFunctions.size

    fun testedStringFunctions(): List<String> =
        testedStringFunctions.toList()

    // ==================================================
    // REGISTRO DAS 13 FUNÇÕES DE ENTRADA E SAÍDA
    // ==================================================

    @Synchronized
    fun markStdioFunctionsImplemented(): Int {

        var updated = 0

        for (name in testedStdioFunctions) {

            val function = identify(name) ?: continue

            if (function.status != UcrtFunctionStatus.IMPLEMENTED) {

                if (updateStatus(
                        name,
                        UcrtFunctionStatus.IMPLEMENTED
                    )
                ) {
                    updated++
                }
            }
        }

        return updated
    }

    fun testedStdioFunctionsCount(): Int =
        testedStdioFunctions.size

    fun testedStdioFunctions(): List<String> =
        testedStdioFunctions.toList()

    // ==================================================
    // REGISTRO DAS 20 FUNÇÕES MATEMÁTICAS IMPLEMENTADAS
    // ==================================================

    @Synchronized
    fun markMathFunctionsImplemented(): Int {

        var updated = 0

        for (name in testedMathFunctions) {

            val function = identify(name) ?: continue

            if (function.status != UcrtFunctionStatus.IMPLEMENTED) {

                if (updateStatus(
                        name,
                        UcrtFunctionStatus.IMPLEMENTED
                    )
                ) {
                    updated++
                }
            }
        }

        return updated
    }

    fun testedMathFunctionsCount(): Int =
        testedMathFunctions.size

    fun testedMathFunctions(): List<String> =
        testedMathFunctions.toList()

    // ==================================================
    // REGISTRO DAS 9 FUNÇÕES DE DATA E HORA
    // ==================================================

    @Synchronized
    fun markTimeFunctionsImplemented(): Int {

        var updated = 0

        for (name in testedTimeFunctions) {

            val function = identify(name) ?: continue

            if (function.status != UcrtFunctionStatus.IMPLEMENTED) {

                if (updateStatus(
                        name,
                        UcrtFunctionStatus.IMPLEMENTED
                    )
                ) {
                    updated++
                }
            }
        }

        return updated
    }

    fun testedTimeFunctionsCount(): Int =
        testedTimeFunctions.size

    fun testedTimeFunctions(): List<String> =
        testedTimeFunctions.toList()

    // ==================================================
    // REGISTRO DAS 13 FUNÇÕES CTYPE IMPLEMENTADAS
    // ==================================================

    @Synchronized
    fun markCtypeFunctionsImplemented(): Int {

        var updated = 0

        for (name in testedCtypeFunctions) {

            val function = identify(name) ?: continue

            if (function.status != UcrtFunctionStatus.IMPLEMENTED) {

                if (updateStatus(
                        name,
                        UcrtFunctionStatus.IMPLEMENTED
                    )
                ) {
                    updated++
                }
            }
        }

        return updated
    }

    fun testedCtypeFunctionsCount(): Int =
        testedCtypeFunctions.size

    fun testedCtypeFunctions(): List<String> =
        testedCtypeFunctions.toList()

    // ==================================================
    // REGISTRO DAS 13 FUNÇÕES WCTYPE
    // ==================================================

    @Synchronized
    fun markWctypeFunctionsImplemented(): Int {

        var updated = 0

        for (name in testedWctypeFunctions) {

            identify(name) ?: continue

            val current = find(name) ?: continue

            if (current.status != UcrtFunctionStatus.IMPLEMENTED) {
                if (updateStatus(
                        name,
                        UcrtFunctionStatus.IMPLEMENTED
                    )
                ) {
                    updated++
                }
            }
        }

        return updated
    }

    fun testedWctypeFunctionsCount(): Int =
        testedWctypeFunctions.size

    fun testedWctypeFunctions(): List<String> =
        testedWctypeFunctions.toList()

    // ==================================================
    // REGISTRO DAS 13 FUNÇÕES WCHAR
    // ==================================================

    @Synchronized
    fun markWcharFunctionsImplemented(): Int {

        var updated = 0

        for (name in testedWcharFunctions) {

            identify(name) ?: continue

            val current = find(name) ?: continue

            if (current.status != UcrtFunctionStatus.IMPLEMENTED) {
                if (updateStatus(
                        name,
                        UcrtFunctionStatus.IMPLEMENTED
                    )
                ) {
                    updated++
                }
            }
        }

        return updated
    }

    fun testedWcharFunctionsCount(): Int =
        testedWcharFunctions.size

    fun testedWcharFunctions(): List<String> =
        testedWcharFunctions.toList()

    // ==================================================
    // REGISTRO DAS 7 FUNÇÕES DE CONVERSÃO WCHAR
    // ==================================================

    @Synchronized
    fun markWcharConvertFunctionsImplemented(): Int {

        var updated = 0

        for (name in testedWcharConvertFunctions) {

            identify(name) ?: continue

            val current = find(name) ?: continue

            if (current.status != UcrtFunctionStatus.IMPLEMENTED) {
                if (updateStatus(
                        name,
                        UcrtFunctionStatus.IMPLEMENTED
                    )
                ) {
                    updated++
                }
            }
        }

        return updated
    }

    fun testedWcharConvertFunctionsCount(): Int =
        testedWcharConvertFunctions.size

    fun testedWcharConvertFunctions(): List<String> =
        testedWcharConvertFunctions.toList()

    // ==================================================
    // REGISTRO DAS 9 FUNÇÕES MULTIBYTE
    // ==================================================

    @Synchronized
    fun markMultibyteFunctionsImplemented(): Int {

        var updated = 0

        for (name in testedMultibyteFunctions) {

            identify(name) ?: continue

            val current = find(name) ?: continue

            if (current.status != UcrtFunctionStatus.IMPLEMENTED) {

                if (updateStatus(
                        name,
                        UcrtFunctionStatus.IMPLEMENTED
                    )
                ) {
                    updated++
                }
            }
        }

        return updated
    }

    fun testedMultibyteFunctionsCount(): Int =
        testedMultibyteFunctions.size

    fun testedMultibyteFunctions(): List<String> =
        testedMultibyteFunctions.toList()

    // ==================================================
    // REGISTRO DAS 6 FUNÇÕES LOCALE
    // ==================================================

    @Synchronized
    fun markLocaleFunctionsImplemented(): Int {

        var updated = 0

        for (name in testedLocaleFunctions) {

            identify(name) ?: continue

            val current = find(name) ?: continue

            if (current.status != UcrtFunctionStatus.IMPLEMENTED) {

                if (updateStatus(
                        name,
                        UcrtFunctionStatus.IMPLEMENTED
                    )
                ) {
                    updated++
                }
            }
        }

        return updated
    }

    fun testedLocaleFunctionsCount(): Int =
        testedLocaleFunctions.size

    fun testedLocaleFunctions(): List<String> =
        testedLocaleFunctions.toList()

    // ==================================================
    // REGISTRO DAS 4 FUNÇÕES DE AMBIENTE
    // ==================================================

    @Synchronized
    fun markEnvironmentFunctionsImplemented(): Int {

        var updated = 0

        for (name in testedEnvironmentFunctions) {

            identify(name) ?: continue

            val current = find(name) ?: continue

            if (current.status != UcrtFunctionStatus.IMPLEMENTED) {

                if (updateStatus(
                        name,
                        UcrtFunctionStatus.IMPLEMENTED
                    )
                ) {
                    updated++
                }
            }
        }

        return updated
    }

    // ==================================================
    // QUANTIDADE DE FUNÇÕES DE AMBIENTE
    // ==================================================

    fun testedEnvironmentFunctionsCount(): Int =
        testedEnvironmentFunctions.size

    // ==================================================
    // LISTA DE FUNÇÕES DE AMBIENTE
    // ==================================================

    fun testedEnvironmentFunctions(): List<String> =
        testedEnvironmentFunctions.toList()

    // ==================================================
    // REMOÇÃO
    // ==================================================

    @Synchronized
    fun remove(name: String): Boolean =
        functions.remove(normalize(name)) != null

    // ==================================================
    // LIMPEZA
    // ==================================================

    @Synchronized
    fun clear() {
        functions.clear()
    }

    // ==================================================
    // ESTATÍSTICAS
    // ==================================================

    @Synchronized
    fun statistics(): Map<String, Int> {

        val values = functions.values

        return mapOf(
            "total" to values.size,

            "identified" to values.count {
                it.status == UcrtFunctionStatus.IDENTIFIED
            },

            "planned" to values.count {
                it.status == UcrtFunctionStatus.PLANNED
            },

            "implemented" to values.count {
                it.status == UcrtFunctionStatus.IMPLEMENTED
            },

            "unsupported" to values.count {
                it.status == UcrtFunctionStatus.UNSUPPORTED
            },

            "critical" to values.count {
                it.priority == UcrtFunctionPriority.CRITICAL
            },

            "high" to values.count {
                it.priority == UcrtFunctionPriority.HIGH
            }
        )
    }
}
