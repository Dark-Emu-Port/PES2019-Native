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
    // HEAP
    // ==================================================

    private val testedHeapFunctions = listOf(
        "malloc",
        "calloc",
        "realloc",
        "free"
    )

    // ==================================================
    // STRINGS
    // ==================================================

    private val stringPrefixes = listOf(
        "str", "_str", "wcs", "_wcs",
        "wcsc", "mbs", "_mbs",
        "tow", "wct", "mbtow", "wctom"
    )

    private val testedStringFunctions = listOf(
        "strlen", "strcmp", "strcpy", "strncpy",
        "strcat", "strchr", "strstr", "_stricmp",
        "strncmp", "strnlen", "strrchr", "strspn",
        "strcspn", "strpbrk", "_strnicmp",
        "strtok", "_strlwr", "_strupr",
        "_strrev", "_strset", "_strnset"
    )

    // ==================================================
    // ENTRADA E SAÍDA
    // ==================================================

    private val testedStdioFunctions = listOf(
        "printf", "sprintf", "snprintf",
        "puts", "putchar", "fopen", "fclose",
        "fread", "fwrite", "fseek", "ftell",
        "feof", "ferror"
    )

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

    private val testedMathFunctions = listOf(
        "abs", "labs", "llabs", "sqrt", "pow",
        "ceil", "floor", "round", "trunc",
        "sin", "cos", "tan", "asin", "acos",
        "atan", "atan2", "log", "log10",
        "exp", "fmod"
    )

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
    // DATA E HORA
    // ==================================================

    private val testedTimeFunctions = listOf(
        "time", "clock", "difftime",
        "mktime", "localtime", "gmtime",
        "asctime", "ctime", "strftime"
    )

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
    // CTYPE
    // ==================================================

    private val testedCtypeFunctions = listOf(
        "isalpha", "isdigit", "isalnum",
        "islower", "isupper", "isspace",
        "ispunct", "isxdigit", "isprint",
        "isgraph", "iscntrl", "tolower",
        "toupper"
    )

    // ==================================================
    // WCTYPE
    // ==================================================

    private val testedWctypeFunctions = listOf(
        "iswalpha", "iswdigit", "iswalnum",
        "iswlower", "iswupper", "iswspace",
        "iswpunct", "iswxdigit", "iswprint",
        "iswgraph", "iswcntrl", "towlower",
        "towupper"
    )

    // ==================================================
    // WCHAR
    // ==================================================

    private val testedWcharFunctions = listOf(
        "wcslen", "wcscmp", "wcsncmp",
        "wcscpy", "wcsncpy", "wcscat",
        "wcsncat", "wcschr", "wcsrchr",
        "wcsstr", "wcspbrk", "wcsspn",
        "wcscspn"
    )

    // ==================================================
    // CONVERSÃO NUMÉRICA WCHAR
    // ==================================================

    private val testedWcharConvertFunctions = listOf(
        "wcstol", "wcstoul", "wcstoll",
        "wcstoull", "wcstof", "wcstod",
        "wcstold"
    )

    // ==================================================
    // MULTIBYTE
    // ==================================================

    private val testedMultibyteFunctions = listOf(
        "mbstowcs", "wcstombs",
        "mbsrtowcs", "wcsrtombs",
        "mbrtowc", "wcrtomb",
        "mbsinit", "btowc", "wctob"
    )

    // ==================================================
    // LOCALE
    // ==================================================

    private val testedLocaleFunctions = listOf(
        "setlocale", "localeconv",
        "strcoll", "strxfrm",
        "wcscoll", "wcsxfrm"
    )

    // ==================================================
    // AMBIENTE
    // ==================================================

    private val testedEnvironmentFunctions = listOf(
        "getenv",
        "setenv",
        "unsetenv",
        "putenv"
    )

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

    private val environmentPrefixes = listOf(
        "getenv",
        "_getenv",
        "setenv",
        "unsetenv",
        "putenv",
        "_putenv",
        "_dupenv",
        "_wdupenv",
        "_wgetenv",
        "_wputenv"
    )

    // ==================================================
    // PROCESSO
    // ==================================================

    private val testedProcessFunctions = listOf(
        "_getpid"
    )

    private val microsoftProcessFunctions = setOf(
        "_getpid",
        "_cwait",
        "_pclose",
        "_popen",
        "_wpopen",
        "_wsystem",
        "_spawnl",
        "_spawnle",
        "_spawnlp",
        "_spawnlpe",
        "_spawnv",
        "_spawnve",
        "_spawnvp",
        "_spawnvpe",
        "_wspawnl",
        "_wspawnle",
        "_wspawnlp",
        "_wspawnlpe",
        "_wspawnv",
        "_wspawnve",
        "_wspawnvp",
        "_wspawnvpe",
        "_execl",
        "_execle",
        "_execlp",
        "_execlpe",
        "_execv",
        "_execve",
        "_execvp",
        "_execvpe",
        "_wexecl",
        "_wexecle",
        "_wexeclp",
        "_wexeclpe",
        "_wexecv",
        "_wexecve",
        "_wexecvp",
        "_wexecvpe"
    )

    private val processPrefixes = listOf(
        "_getpid",
        "getpid",
        "system",
        "_wsystem",
        "_spawn",
        "_wspawn",
        "_exec",
        "_wexec",
        "_cwait",
        "_popen",
        "_wpopen",
        "_pclose"
    )

    // ==================================================
    // THREADS
    // ==================================================

    private val testedThreadsFunctions = listOf(
        "std::thread",
        "std::mutex",
        "std::atomic",
        "cooperative_thread_stop"
    )

    private val microsoftThreadsFunctions = setOf(
        "_beginthread",
        "_beginthreadex",
        "_endthread",
        "_endthreadex",
        "_getptd",
        "_getptd_noexit"
    )

    private val threadsPrefixes = listOf(
        "_beginthread",
        "_endthread",
        "_getptd",
        "_lock",
        "_unlock",
        "_mtx",
        "std::thread",
        "std::mutex",
        "std::atomic",
        "cooperative_thread_stop"
    )

    // ==================================================
    // FILESYSTEM POSIX / BIONIC
    // ==================================================

    private val testedFilesystemFunctions = listOf(
        "mkdir",
        "rmdir",
        "open",
        "close",
        "read",
        "write",
        "lseek",
        "stat",
        "access",
        "rename",
        "unlink",
        "getcwd",
        "opendir",
        "readdir",
        "closedir"
    )

    // ==================================================
    // ERROR
    // ==================================================

    private val testedErrorFunctions = listOf(
        "errno",
        "strerror",
        "strerror_s",
        "perror",
        "_get_errno",
        "_set_errno",
        "_get_doserrno",
        "_set_doserrno"
    )

    private val microsoftErrorFunctions = setOf(
        "_get_errno",
        "_set_errno",
        "_get_doserrno",
        "_set_doserrno",
        "strerror_s"
    )

    private val errorPrefixes = listOf(
        "errno",
        "_errno",
        "__errno",
        "_get_errno",
        "_set_errno",
        "_get_doserrno",
        "_set_doserrno",
        "strerror",
        "perror"
    )

    // ==================================================
    // SIGNAL
    // ==================================================

    private val testedSignalFunctions = listOf(
        "signal",
        "raise"
    )

    private val microsoftSignalFunctions = setOf(
        "signal",
        "raise"
    )

    private val testedPosixSignalFunctions = listOf(
        "sigaction",
        "sigemptyset",
        "sigfillset",
        "sigaddset",
        "sigdelset",
        "sigismember",
        "sigprocmask",
        "sigpending",
        "pthread_sigmask"
    )

    private val signalPrefixes = listOf(
        "signal",
        "raise",
        "_signal"
    )

    // ==================================================
    // SEARCH / SORT
    // ==================================================

    private val testedSearchSortFunctions = listOf(
        "qsort",
        "bsearch"
    )

    private val microsoftSearchSortFunctions = setOf(
        "qsort",
        "bsearch"
    )

    private val searchSortPrefixes = listOf(
        "qsort",
        "bsearch",
        "_lfind",
        "_lsearch",
        "_qsort"
    )

    // ==================================================
    // RUNTIME
    // ==================================================

    /*
     * Testes seguros do runtime C++ disponíveis no Android.
     *
     * Estes símbolos não representam a implementação
     * Microsoft UCRT. São equivalentes/recursos do runtime
     * C++ utilizado pelo aplicativo Android.
     *
     * Nenhuma função de encerramento do processo,
     * inicialização interna do CRT ou manipulador fatal
     * deve ser executada pelos testes deste grupo.
     */

    private val testedRuntimeFunctions = listOf(
        "std::uncaught_exceptions",
        "std::current_exception",
        "std::get_terminate",
        "std::set_terminate",
        "std::get_new_handler",
        "std::set_new_handler"
    )

    /*
     * Funções Microsoft CRT/UCRT relacionadas à inicialização,
     * configuração e gerenciamento interno do runtime.
     *
     * A presença nesta lista significa que o símbolo foi
     * catalogado, não que esteja implementado ou testado.
     */

    private val microsoftRuntimeFunctions = setOf(
        "_initterm",
        "_initterm_e",
        "_initialize_onexit_table",
        "_register_onexit_function",
        "_execute_onexit_table",
        "_crt_atexit",
        "_crt_at_quick_exit",
        "_cexit",
        "_c_exit",
        "_set_app_type",
        "_configure_narrow_argv",
        "_configure_wide_argv",
        "_initialize_narrow_environment",
        "_initialize_wide_environment",
        "_get_initial_narrow_environment",
        "_get_initial_wide_environment",
        "_get_narrow_winmain_command_line",
        "_get_wide_winmain_command_line",
        "_set_invalid_parameter_handler",
        "_get_invalid_parameter_handler",
        "_invalid_parameter",
        "_invalid_parameter_noinfo",
        "_invalid_parameter_noinfo_noreturn",
        "_invoke_watson",
        "_purecall",
        "_amsg_exit"
    )

    private val runtimePrefixes = listOf(
        "_initterm",
        "_initialize",
        "_configure",
        "_seh",
        "__seh",
        "__security",
        "__report",
        "_invalid_parameter",
        "_invoke_watson",
        "_set_invalid_parameter",
        "_crt",
        "__crt",
        "_purecall",
        "_set_app_type",
        "_register",
        "_execute_onexit",
        "_initialize_onexit",
        "_cexit",
        "_c_exit",
        "_crt_atexit",
        "_crt_at_quick_exit",
        "_amsg_exit",
        "atexit",
        "at_quick_exit",
        "std::uncaught_exceptions",
        "std::current_exception",
        "std::get_terminate",
        "std::set_terminate",
        "std::get_new_handler",
        "std::set_new_handler",
        "abort",
        "exit",
        "_exit"
    )

    // ==================================================
    // CLASSIFICAÇÃO
    // ==================================================

    private fun categoryFor(name: String): String {

        val n = normalize(name)

        return when {

            n in testedSignalFunctions ||
                n in microsoftSignalFunctions ||
                signalPrefixes.any { n.startsWith(it) } ->
                "Sinais e tratamento de sinais"

            n in testedPosixSignalFunctions ->
                "Sinais POSIX/Bionic"

            // ERROR deve ser verificado antes de RUNTIME.
            n in testedErrorFunctions ||
                n in microsoftErrorFunctions ||
                errorPrefixes.any { n.startsWith(it) } ->
                "Error e tratamento de erros"

            n in testedSearchSortFunctions ||
                n in microsoftSearchSortFunctions ||
                searchSortPrefixes.any { n.startsWith(it) } ->
                "Pesquisa e ordenação"

            n in memoryFunctions ->
                "Memória"

            n in testedEnvironmentFunctions ||
                n in microsoftEnvironmentFunctions ||
                environmentPrefixes.any { n.startsWith(it) } ->
                "Ambiente"

            n in testedProcessFunctions ||
                n in microsoftProcessFunctions ||
                processPrefixes.any { n.startsWith(it) } ->
                "Processo"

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

            n in timeFunctions ->
                "Tempo"

            n in mathFunctions ->
                "Matemática"

            n in testedFilesystemFunctions ->
                "Filesystem POSIX/Bionic"

            stdioPrefixes.any { n.startsWith(it) } ->
                "Entrada e saída formatada"

            filePrefixes.any { n.startsWith(it) } ->
                "Arquivos"

            // RUNTIME antes de THREADS e STRINGS.
            n in testedRuntimeFunctions ||
                n in microsoftRuntimeFunctions ||
                runtimePrefixes.any { n.startsWith(it) } ->
                "Inicialização e runtime"

            threadsPrefixes.any { n.startsWith(it) } ->
                "Threads e sincronização"

            stringPrefixes.any { n.startsWith(it) } ->
                "Strings e caracteres"

            else ->
                "Outras"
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
                category == "Arquivos" ||
                category == "Filesystem POSIX/Bionic" ||
                category == "Error e tratamento de erros" ||
                category == "Sinais e tratamento de sinais" ||
                category == "Sinais POSIX/Bionic" ->
                UcrtFunctionPriority.HIGH

            category == "Matemática" ||
                category == "Caracteres" ||
                category == "Caracteres wide" ||
                category == "Strings wide" ||
                category == "Conversão numérica wide" ||
                category == "Conversão multibyte" ||
                category == "Locale" ||
                category == "Ambiente" ||
                category == "Processo" ||
                category == "Strings e caracteres" ||
                category == "Tempo" ||
                category == "Entrada e saída formatada" ||
                category == "Pesquisa e ordenação" ->
                UcrtFunctionPriority.NORMAL

            else ->
                UcrtFunctionPriority.LOW
        }
    }

    // ==================================================
    // IDENTIFICAÇÃO
    // ==================================================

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
            description =
                "Símbolo identificado na análise estática."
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
                    existing.dependencies +
                        function.dependencies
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
    // REGISTRO CENTRALIZADO
    // ==================================================

    @Synchronized
    private fun markFunctionsImplemented(
        names: List<String>
    ): Int {

        var updated = 0

        for (name in names) {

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
    // HEAP
    // ==================================================

    fun markHeapFunctionsImplemented(): Int =
        markFunctionsImplemented(testedHeapFunctions)

    fun testedHeapFunctionsCount(): Int =
        testedHeapFunctions.size

    fun testedHeapFunctions(): List<String> =
        testedHeapFunctions.toList()

    // ==================================================
    // STRINGS
    // ==================================================

    fun markStringFunctionsImplemented(): Int =
        markFunctionsImplemented(testedStringFunctions)

    fun testedStringFunctionsCount(): Int =
        testedStringFunctions.size

    fun testedStringFunctions(): List<String> =
        testedStringFunctions.toList()

    // ==================================================
    // STDIO
    // ==================================================

    fun markStdioFunctionsImplemented(): Int =
        markFunctionsImplemented(testedStdioFunctions)

    fun testedStdioFunctionsCount(): Int =
        testedStdioFunctions.size

    fun testedStdioFunctions(): List<String> =
        testedStdioFunctions.toList()

    // ==================================================
    // MATEMÁTICA
    // ==================================================

    fun markMathFunctionsImplemented(): Int =
        markFunctionsImplemented(testedMathFunctions)

    fun testedMathFunctionsCount(): Int =
        testedMathFunctions.size

    fun testedMathFunctions(): List<String> =
        testedMathFunctions.toList()

    // ==================================================
    // DATA E HORA
    // ==================================================

    fun markTimeFunctionsImplemented(): Int =
        markFunctionsImplemented(testedTimeFunctions)

    fun testedTimeFunctionsCount(): Int =
        testedTimeFunctions.size

    fun testedTimeFunctions(): List<String> =
        testedTimeFunctions.toList()

    // ==================================================
    // CTYPE
    // ==================================================

    fun markCtypeFunctionsImplemented(): Int =
        markFunctionsImplemented(testedCtypeFunctions)

    fun testedCtypeFunctionsCount(): Int =
        testedCtypeFunctions.size

    fun testedCtypeFunctions(): List<String> =
        testedCtypeFunctions.toList()

    // ==================================================
    // WCTYPE
    // ==================================================

    fun markWctypeFunctionsImplemented(): Int =
        markFunctionsImplemented(testedWctypeFunctions)

    fun testedWctypeFunctionsCount(): Int =
        testedWctypeFunctions.size

    fun testedWctypeFunctions(): List<String> =
        testedWctypeFunctions.toList()

    // ==================================================
    // WCHAR
    // ==================================================

    fun markWcharFunctionsImplemented(): Int =
        markFunctionsImplemented(testedWcharFunctions)

    fun testedWcharFunctionsCount(): Int =
        testedWcharFunctions.size

    fun testedWcharFunctions(): List<String> =
        testedWcharFunctions.toList()

    // ==================================================
    // CONVERSÃO NUMÉRICA WCHAR
    // ==================================================

    fun markWcharConvertFunctionsImplemented(): Int =
        markFunctionsImplemented(testedWcharConvertFunctions)

    fun testedWcharConvertFunctionsCount(): Int =
        testedWcharConvertFunctions.size

    fun testedWcharConvertFunctions(): List<String> =
        testedWcharConvertFunctions.toList()

    // ==================================================
    // MULTIBYTE
    // ==================================================

    fun markMultibyteFunctionsImplemented(): Int =
        markFunctionsImplemented(testedMultibyteFunctions)

    fun testedMultibyteFunctionsCount(): Int =
        testedMultibyteFunctions.size

    fun testedMultibyteFunctions(): List<String> =
        testedMultibyteFunctions.toList()

    // ==================================================
    // LOCALE
    // ==================================================

    fun markLocaleFunctionsImplemented(): Int =
        markFunctionsImplemented(testedLocaleFunctions)

    fun testedLocaleFunctionsCount(): Int =
        testedLocaleFunctions.size

    fun testedLocaleFunctions(): List<String> =
        testedLocaleFunctions.toList()

    // ==================================================
    // AMBIENTE
    // ==================================================

    fun markEnvironmentFunctionsImplemented(): Int =
        markFunctionsImplemented(testedEnvironmentFunctions)

    fun testedEnvironmentFunctionsCount(): Int =
        testedEnvironmentFunctions.size

    fun testedEnvironmentFunctions(): List<String> =
        testedEnvironmentFunctions.toList()

    fun microsoftEnvironmentFunctions(): List<String> =
        microsoftEnvironmentFunctions.toList()

    // ==================================================
    // PROCESSO
    // ==================================================

    fun markProcessFunctionsImplemented(): Int =
        markFunctionsImplemented(testedProcessFunctions)

    fun testedProcessFunctionsCount(): Int =
        testedProcessFunctions.size

    fun testedProcessFunctions(): List<String> =
        testedProcessFunctions.toList()

    fun microsoftProcessFunctions(): List<String> =
        microsoftProcessFunctions.toList()

    // ==================================================
    // THREADS
    // ==================================================

    fun markThreadsFunctionsImplemented(): Int =
        markFunctionsImplemented(testedThreadsFunctions)

    fun testedThreadsFunctionsCount(): Int =
        testedThreadsFunctions.size

    fun testedThreadsFunctions(): List<String> =
        testedThreadsFunctions.toList()

    fun microsoftThreadsFunctions(): List<String> =
        microsoftThreadsFunctions.toList()

    // ==================================================
    // FILESYSTEM
    // ==================================================

    fun markFilesystemFunctionsImplemented(): Int =
        markFunctionsImplemented(testedFilesystemFunctions)

    fun testedFilesystemFunctionsCount(): Int =
        testedFilesystemFunctions.size

    fun testedFilesystemFunctions(): List<String> =
        testedFilesystemFunctions.toList()

    // ==================================================
    // ERROR
    // ==================================================

    fun markErrorFunctionsImplemented(): Int =
        markFunctionsImplemented(testedErrorFunctions)

    fun testedErrorFunctionsCount(): Int =
        testedErrorFunctions.size

    fun testedErrorFunctions(): List<String> =
        testedErrorFunctions.toList()

    fun microsoftErrorFunctions(): List<String> =
        microsoftErrorFunctions.toList()

    // ==================================================
    // SIGNAL
    // ==================================================

    fun markSignalFunctionsImplemented(): Int =
        markFunctionsImplemented(testedSignalFunctions)

    fun testedSignalFunctionsCount(): Int =
        testedSignalFunctions.size

    fun testedSignalFunctions(): List<String> =
        testedSignalFunctions.toList()

    fun microsoftSignalFunctions(): List<String> =
        microsoftSignalFunctions.toList()

    @Synchronized
    fun markPosixSignalFunctionsImplemented(): Int =
        markFunctionsImplemented(testedPosixSignalFunctions)

    fun testedPosixSignalFunctionsCount(): Int =
        testedPosixSignalFunctions.size

    fun testedPosixSignalFunctions(): List<String> =
        testedPosixSignalFunctions.toList()

    // ==================================================
    // SEARCH / SORT
    // ==================================================

    @Synchronized
    fun markSearchSortFunctionsImplemented(): Int =
        markFunctionsImplemented(testedSearchSortFunctions)

    fun testedSearchSortFunctionsCount(): Int =
        testedSearchSortFunctions.size

    fun testedSearchSortFunctions(): List<String> =
        testedSearchSortFunctions.toList()

    fun microsoftSearchSortFunctions(): List<String> =
        microsoftSearchSortFunctions.toList()

    // ==================================================
    // RUNTIME
    // ==================================================

    /*
     * Marca somente os testes do runtime C++ Android.
     *
     * Não marca os símbolos Microsoft UCRT como verificados.
     * A função só deve ser chamada após aprovação de todos
     * os testes e microtestes do relatório RUNTIME.
     */

    @Synchronized
    fun markRuntimeFunctionsImplemented(): Int =
        markFunctionsImplemented(testedRuntimeFunctions)

    fun testedRuntimeFunctionsCount(): Int =
        testedRuntimeFunctions.size

    fun testedRuntimeFunctions(): List<String> =
        testedRuntimeFunctions.toList()

    fun microsoftRuntimeFunctions(): List<String> =
        microsoftRuntimeFunctions.toList()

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

        fun implementedCount(names: List<String>): Int {
            val normalizedNames = names.mapTo(HashSet()) {
                normalize(it)
            }

            return values.count {
                normalize(it.name) in normalizedNames &&
                    it.status == UcrtFunctionStatus.IMPLEMENTED
            }
        }

        val heapImplemented =
            implementedCount(testedHeapFunctions)

        val processImplemented =
            implementedCount(testedProcessFunctions)

        val threadsImplemented =
            implementedCount(testedThreadsFunctions)

        val filesystemImplemented =
            implementedCount(testedFilesystemFunctions)

        val errorImplemented =
            implementedCount(testedErrorFunctions)

        val signalImplemented =
            implementedCount(testedSignalFunctions)

        val posixSignalImplemented =
            implementedCount(testedPosixSignalFunctions)

        val searchSortImplemented =
            implementedCount(testedSearchSortFunctions)

        val runtimeImplemented =
            implementedCount(testedRuntimeFunctions)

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
            },

            // HEAP

            "heap_total" to testedHeapFunctions.size,
            "heap_tested" to heapImplemented,
            "heap_implemented" to heapImplemented,
            "heap_not_tested" to
                (testedHeapFunctions.size - heapImplemented),

            // PROCESS

            "process_total" to microsoftProcessFunctions.size,
            "process_tested" to processImplemented,
            "process_implemented" to processImplemented,
            "process_not_tested" to
                (microsoftProcessFunctions.size - processImplemented),

            // THREADS

            "threads_total" to microsoftThreadsFunctions.size,
            "threads_tested" to threadsImplemented,
            "threads_implemented" to threadsImplemented,
            "threads_not_tested" to
                (microsoftThreadsFunctions.size - threadsImplemented),

            "threads_equivalent_total" to
                testedThreadsFunctions.size,

            "threads_microsoft_ucrt_verified" to 0,

            // FILESYSTEM POSIX/BIONIC

            "filesystem_total" to testedFilesystemFunctions.size,

            "filesystem_tested" to filesystemImplemented,

            "filesystem_implemented" to filesystemImplemented,

            "filesystem_not_tested" to
                (testedFilesystemFunctions.size - filesystemImplemented),

            "filesystem_microsoft_ucrt_verified" to 0,

            // ERROR

            "error_total" to testedErrorFunctions.size,

            "error_tested" to errorImplemented,

            "error_implemented" to errorImplemented,

            "error_not_tested" to
                (testedErrorFunctions.size - errorImplemented),

            "error_microsoft_ucrt_verified" to 0,

            // SIGNAL - APIs C

            "signal_total" to testedSignalFunctions.size,

            "signal_tested" to signalImplemented,

            "signal_implemented" to signalImplemented,

            "signal_not_tested" to
                (testedSignalFunctions.size - signalImplemented),

            "signal_microsoft_ucrt_total" to
                microsoftSignalFunctions.size,

            "signal_microsoft_ucrt_verified" to 0,

            // SIGNAL - POSIX/BIONIC

            "signal_posix_total" to
                testedPosixSignalFunctions.size,

            "signal_posix_tested" to
                posixSignalImplemented,

            "signal_posix_implemented" to
                posixSignalImplemented,

            "signal_posix_not_tested" to
                (testedPosixSignalFunctions.size -
                    posixSignalImplemented),

            "signal_posix_microsoft_ucrt_verified" to 0,

            // SEARCH / SORT - APIs C

            "search_sort_total" to
                testedSearchSortFunctions.size,

            "search_sort_tested" to
                searchSortImplemented,

            "search_sort_implemented" to
                searchSortImplemented,

            "search_sort_not_tested" to
                (testedSearchSortFunctions.size -
                    searchSortImplemented),

            "search_sort_microsoft_ucrt_total" to
                microsoftSearchSortFunctions.size,

            "search_sort_microsoft_ucrt_verified" to 0,

            // RUNTIME - ANDROID C++ RUNTIME

            "runtime_total" to testedRuntimeFunctions.size,

            "runtime_tested" to runtimeImplemented,

            "runtime_implemented" to runtimeImplemented,

            "runtime_not_tested" to
                (testedRuntimeFunctions.size - runtimeImplemented),

            "runtime_equivalent_total" to
                testedRuntimeFunctions.size,

            // Microsoft UCRT permanece sem verificação real.

            "runtime_microsoft_ucrt_total" to
                microsoftRuntimeFunctions.size,

            "runtime_microsoft_ucrt_verified" to 0,

            "runtime_microsoft_ucrt_not_verified" to
                microsoftRuntimeFunctions.size
        )
    }
}
