package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

object GameLibraryInspector {

    data class LibraryInfo(
        val name: String,
        val architecture: String,
        val uri: Uri
    )

    data class InspectionResult(
        val success: Boolean,
        val report: String
    )

    private data class Symbol(
        val name: String? = null,
        val ordinal: Long? = null
    ) {
        fun display(): String = name ?: "#$ordinal"
    }

    private data class Dependency(
        val name: String,
        val functions: List<Symbol>
    )

    private data class ExportTable(
        val names: Set<String>,
        val ordinals: Set<Long>,
        val forwardedNames: Map<String, String>,
        val forwardedOrdinals: Map<Long, String>
    )

    private data class Section(
        val virtualAddress: Long,
        val rawSize: Long,
        val rawPointer: Long
    )

    private data class PeInfo(
        val architecture: String,
        val imports: List<Dependency>,
        val exports: ExportTable
    )

    private data class ParsedLibrary(
        val library: LibraryInfo,
        val pe: PeInfo? = null,
        val error: String? = null
    )

    private data class Resolution(
        val status: String,
        val detail: String,
        val forwarded: Boolean = false,
        val reason: String = "",
        val targetDll: String = "",
        val targetSymbol: String = ""
    )

    private data class Stats(
        var local: Int = 0,
        var windows: Int = 0,
        var runtime: Int = 0,
        var unknown: Int = 0,
        var matched: Int = 0,
        var missing: Int = 0,
        var forwarded: Int = 0,
        var pending: Int = 0,
        var unusual: Int = 0,
        var architectureWarnings: Int = 0,
        var readErrors: Int = 0
    )

    private fun normalize(name: String): String =
        name.lowercase(Locale.ROOT)

    private fun architecture(machine: Int): String =
        when (machine) {
            0x014C -> "x86 (32 bits)"
            0x8664 -> "x86-64 (64 bits)"
            0xAA64 -> "ARM64"
            0x01C4 -> "ARM (32 bits)"
            else -> "Machine 0x%04X".format(machine)
        }

    private fun u16(file: RandomAccessFile): Int {
        val a = file.readUnsignedByte()
        val b = file.readUnsignedByte()
        return a or (b shl 8)
    }

    private fun u32(file: RandomAccessFile): Long {
        val a = file.readUnsignedByte().toLong()
        val b = file.readUnsignedByte().toLong()
        val c = file.readUnsignedByte().toLong()
        val d = file.readUnsignedByte().toLong()

        return a or (b shl 8) or
            (c shl 16) or (d shl 24)
    }

    private fun u64(file: RandomAccessFile): Long {
        val low = u32(file)
        val high = u32(file)
        return low or (high shl 32)
    }

    private fun classify(name: String): String {
        val n = normalize(name)

        if (
            n.startsWith("api-ms-win-") ||
            n.startsWith("ext-ms-win-")
        ) return "Windows"

        if (
            n.startsWith("vcruntime") ||
            n.startsWith("msvcp") ||
            n.startsWith("concrt") ||
            n.startsWith("vcomp") ||
            n == "ucrtbase.dll" ||
            n == "msvcrt.dll"
        ) return "Runtime"

        val windows = setOf(
            "kernel32.dll", "kernelbase.dll",
            "ntdll.dll", "user32.dll",
            "gdi32.dll", "advapi32.dll",
            "shell32.dll", "shlwapi.dll",
            "comdlg32.dll", "comctl32.dll",
            "ole32.dll", "oleaut32.dll",
            "ws2_32.dll", "winmm.dll",
            "version.dll", "imm32.dll",
            "setupapi.dll", "crypt32.dll",
            "bcrypt.dll", "secur32.dll",
            "iphlpapi.dll", "psapi.dll",
            "dbghelp.dll", "d3d9.dll",
            "d3d11.dll", "d3d12.dll",
            "dxgi.dll", "dinput8.dll",
            "dsound.dll", "mscoree.dll",
            "xinput1_3.dll", "xinput1_4.dll",
            "xaudio2_7.dll", "xaudio2_9.dll",
            "d3dcompiler_47.dll", "opengl32.dll",
            "winhttp.dll", "wininet.dll",
            "mswsock.dll", "normaliz.dll",
            "cfgmgr32.dll", "powrprof.dll",
            "dwmapi.dll", "uxtheme.dll"
        )

        return if (n in windows) "Windows" else "Desconhecida"
    }

    /*
     * ETAPA 10
     *
     * Classificação diagnóstica das funções encaminhadas
     * para ucrtbase.dll.
     *
     * Não implementa as funções nem garante compatibilidade.
     */
    private fun classifyRuntimeFunction(symbol: String): String {
        val n = normalize(symbol)

        val conversion = setOf(
            "atof", "atoi", "atol", "atoll",
            "strtof", "strtod", "strtold",
            "strtol", "strtoll", "strtoul", "strtoull",
            "_strtoi64", "_strtoui64",
            "_wtoi", "_wtol", "_wtoi64",
            "wcstof", "wcstod", "wcstold",
            "wcstol", "wcstoll", "wcstoul", "wcstoull",
            "mbstowcs", "mbstowcs_s",
            "wcstombs", "wcstombs_s",
            "mbtowc", "wctomb", "btowc", "wctob",
            "_ui64tow_s", "_i64tow_s"
        )

        val memory = setOf(
            "malloc", "calloc", "realloc", "free",
            "_callnewh", "_aligned_malloc",
            "_aligned_free", "_aligned_realloc",
            "_aligned_offset_malloc",
            "_aligned_offset_realloc",
            "_recalloc", "_expand",
            "_msize", "_strdup", "_wcsdup",
            "_dupenv_s"
        )

        val math = setOf(
            "sqrt", "sqrtf", "sqrtl",
            "pow", "powf", "powl",
            "sin", "sinf", "sinl",
            "cos", "cosf", "cosl",
            "tan", "tanf", "tanl",
            "asin", "asinf", "acos", "acosf",
            "atan", "atanf", "atan2", "atan2f",
            "log", "logf", "log10", "log10f",
            "exp", "expf", "exp2", "exp2f",
            "fabs", "fabsf", "fabsl",
            "fmod", "fmodf", "remainder",
            "floor", "floorf", "ceil", "ceilf",
            "trunc", "round", "roundf",
            "frexp", "ldexp", "modf",
            "copysign", "hypot", "cbrt", "cbrtf",
            "isnan", "_isnan", "_finite"
        )

        val fileIo = setOf(
            "fopen", "fopen_s",
            "_wfopen", "_wfopen_s",
            "_fsopen", "_wfsopen",
            "fclose", "fflush",
            "fread", "fwrite",
            "fseek", "_fseeki64",
            "ftell", "_ftelli64",
            "fgetpos", "fsetpos",
            "fgetc", "getc", "getchar",
            "fputc", "putc", "putchar",
            "fgets", "fputs",
            "fgetwc", "fputwc",
            "ungetc", "ungetwc",
            "feof", "ferror",
            "setvbuf", "setbuf",
            "_lock_file", "_unlock_file",
            "_get_stream_buffer_pointers",
            "__acrt_iob_func",
            "__stdio_common_vfprintf",
            "__stdio_common_vfscanf",
            "__stdio_common_vfwprintf",
            "__stdio_common_vsprintf",
            "__stdio_common_vsprintf_s",
            "__stdio_common_vsnprintf_s",
            "__stdio_common_vswprintf",
            "__stdio_common_vswprintf_s",
            "__stdio_common_vsscanf"
        )

        val locale = setOf(
            "setlocale", "localeconv",
            "_create_locale", "_free_locale",
            "_get_current_locale",
            "_lock_locales", "_unlock_locales",
            "isalpha", "isalnum", "isdigit",
            "iscntrl", "islower", "isupper",
            "isspace", "isxdigit",
            "iswalnum", "iswalpha", "iswdigit",
            "iswspace", "iswxdigit",
            "tolower", "toupper",
            "towlower", "towupper",
            "__lc_codepage_func",
            "__lc_collate_cp_func",
            "__lc_locale_name_func",
            "___lc_codepage_func",
            "___lc_collate_cp_func",
            "___lc_locale_name_func",
            "___mb_cur_max_func",
            "__pctype_func"
        )

        val threads = setOf(
            "_beginthread", "_beginthreadex",
            "_endthread", "_endthreadex",
            "_getptd", "_getptd_noexit"
        )

        val environment = setOf(
            "_wgetcwd", "_getcwd",
            "_wchdir", "_chdir",
            "getenv", "getenv_s",
            "_dupenv_s", "_environ",
            "_wenviron", "__p___argc",
            "__p___argv"
        )

        val startup = setOf(
            "_execute_onexit_table",
            "_register_onexit_function",
            "_initialize_onexit_table",
            "_initterm", "_initterm_e",
            "_crt_atexit", "_cexit", "_c_exit",
            "abort", "terminate", "exit",
            "_exit", "_Exit",
            "_errno", "_get_errno",
            "_set_errno",
            "_invalid_parameter_noinfo",
            "_invalid_parameter_noinfo_noreturn",
            "_seh_filter_dll",
            "_initialize_narrow_environment",
            "_initialize_wide_environment",
            "_configure_narrow_argv",
            "_configure_wide_argv",
            "_set_new_handler"
        )

        val timeDate = setOf(
            "time", "_time64",
            "clock", "difftime",
            "mktime", "_mktime64",
            "gmtime", "localtime",
            "gmtime_s", "localtime_s",
            "_gmtime64_s", "_localtime64_s",
            "asctime", "ctime",
            "strftime", "_strftime",
            "_wcsftime", "_wcsftime_l",
            "_getdays", "_getmonths",
            "_gettnames", "_w_getdays",
            "_w_getmonths", "_w_gettnames"
        )

        val utilities = setOf(
            "rand", "rand_s", "srand",
            "qsort", "bsearch",
            "abs", "labs", "llabs",
            "div", "ldiv", "lldiv",
            "imaxabs", "imaxdiv"
        )

        val strings = setOf(
            "strcmp", "strncmp",
            "strcpy", "strncpy",
            "strcat", "strncat",
            "strlen", "strnlen",
            "strchr", "strrchr",
            "strstr", "strtok", "strtok_s",
            "strcspn", "strspn", "strpbrk",
            "strerror", "strerror_s",
            "stricmp", "_stricmp",
            "_strnicmp",
            "strcmp_s", "strcpy_s",
            "strcat_s", "strncpy_s",
            "strncat_s", "memcpy",
            "memcpy_s", "memmove",
            "memset", "memcmp",
            "wcslen", "wcsnlen",
            "wcscmp", "wcsncmp",
            "wcscpy", "wcscpy_s",
            "wcsncat", "wcsncat_s",
            "wcscat", "wcscat_s",
            "_wcsicmp", "_wcsnicmp",
            "__strncnt"
        )

        return when {
            n in conversion ->
                "CONVERSAO NUMERICA E CODIFICACAO"

            n in memory ||
                n.startsWith("_aligned_") ->
                "MEMORIA E ALOCACAO"

            n in math ->
                "MATEMATICA"

            n in fileIo ||
                n.startsWith("__stdio_common_") ->
                "ARQUIVOS E ENTRADA/SAIDA"

            n in locale ||
                n.startsWith("__lc_") ||
                n.startsWith("___lc_") ||
                n.startsWith("__pctype") ->
                "LOCALIZACAO E CARACTERES"

            n in threads ||
                n.startsWith("_beginthread") ||
                n.startsWith("_endthread") ->
                "THREADS"

            n in environment ->
                "AMBIENTE E SISTEMA"

            n in startup ->
                "INICIALIZACAO E ENCERRAMENTO"

            n in timeDate ||
                n.startsWith("_getdays") ||
                n.startsWith("_getmonths") ||
                n.startsWith("_gettnames") ||
                n.startsWith("_w_get") ||
                n.startsWith("_wcsftime") ->
                "TEMPO E DATA"

            n in utilities ->
                "UTILITARIOS"

            n in strings ||
                n.startsWith("str") ||
                n.startsWith("wcs") ||
                n.startsWith("mem") ->
                "STRINGS E MANIPULACAO DE TEXTO"

            else ->
                "OUTRAS FUNCOES"
        }
    }

    private fun readPe(
        context: Context,
        uri: Uri
    ): PeInfo {
        val temp = File.createTempFile(
            "pes_dll_", ".tmp", context.cacheDir
        )

        try {
            val stream = context.contentResolver
                .openInputStream(uri)
                ?: error("Não foi possível abrir a DLL")

            stream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0L

                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (n == 0) continue

                        total += n

                        require(total <= 536_870_912L) {
                            "DLL excede o limite de 512 MB"
                        }

                        output.write(buffer, 0, n)
                    }
                }
            }

            return RandomAccessFile(temp, "r").use { file ->
                val length = file.length()

                fun seek(position: Long, size: Long) {
                    require(
                        position >= 0 &&
                        size >= 0 &&
                        position <= length - size
                    ) {
                        "Posição inválida no arquivo"
                    }

                    file.seek(position)
                }

                seek(0, 64)

                require(u16(file) == 0x5A4D) {
                    "Assinatura MZ inválida"
                }

                seek(0x3C, 4)
                val peOffset = u32(file)

                seek(peOffset, 24)

                require(u32(file) == 0x00004550L) {
                    "Assinatura PE inválida"
                }

                val machine = u16(file)
                val sectionCount = u16(file)

                require(sectionCount in 1..96) {
                    "Quantidade de seções inválida"
                }

                seek(peOffset + 20, 2)
                val optionalSize = u16(file)
                val optional = peOffset + 24

                seek(optional, optionalSize.toLong())
                val magic = u16(file)

                val directoryOffset = when (magic) {
                    0x10B -> 96L
                    0x20B -> 112L
                    else -> error("Formato PE desconhecido")
                }

                require(optionalSize >= directoryOffset) {
                    "Cabeçalho opcional incompleto"
                }

                val is64 = magic == 0x20B

                seek(optional + 60, 4)
                val headersSize = u32(file)

                seek(optional + directoryOffset - 4, 4)
                val directoryCount = u32(file)

                fun directory(index: Int): Pair<Long, Long> {
                    if (index.toLong() >= directoryCount) {
                        return 0L to 0L
                    }

                    val relative = directoryOffset + index * 8L

                    require(relative + 8 <= optionalSize) {
                        "Diretório PE incompleto"
                    }

                    seek(optional + relative, 8)

                    return u32(file) to u32(file)
                }

                val exportDirectory = directory(0)
                val importDirectory = directory(1)

                val sections = mutableListOf<Section>()
                val sectionStart = optional + optionalSize

                for (i in 0 until sectionCount) {
                    seek(sectionStart + i * 40L + 12, 12)

                    val va = u32(file)
                    val rawSize = u32(file)
                    val rawPointer = u32(file)

                    sections.add(
                        Section(va, rawSize, rawPointer)
                    )
                }

                fun rvaToOffset(
                    rva: Long,
                    size: Long
                ): Long {
                    require(rva >= 0 && size >= 0)

                    if (
                        rva < headersSize &&
                        size <= headersSize - rva &&
                        rva <= length - size
                    ) {
                        return rva
                    }

                    for (section in sections) {
                        val delta = rva - section.virtualAddress

                        if (
                            delta >= 0 &&
                            delta <= section.rawSize &&
                            size <= section.rawSize - delta
                        ) {
                            val offset =
                                section.rawPointer + delta

                            require(offset <= length - size) {
                                "Seção fora do arquivo"
                            }

                            return offset
                        }
                    }

                    error("RVA não mapeado: $rva")
                }

                fun readString(rva: Long): String {
                    val result = StringBuilder()

                    for (i in 0 until 4096) {
                        val offset = rvaToOffset(rva + i, 1)
                        seek(offset, 1)

                        val byte = file.readUnsignedByte()

                        if (byte == 0) {
                            return result.toString()
                        }

                        result.append(byte.toChar())
                    }

                    error("String PE sem terminador")
                }

                val names = mutableSetOf<String>()
                val ordinals = mutableSetOf<Long>()

                val forwardedNames =
                    mutableMapOf<String, String>()

                val forwardedOrdinals =
                    mutableMapOf<Long, String>()

                val (exportRva, exportSize) = exportDirectory

                if (exportRva != 0L && exportSize != 0L) {
                    val exportOffset =
                        rvaToOffset(exportRva, 40)

                    seek(exportOffset + 16, 24)

                    val ordinalBase = u32(file)
                    val functionCount = u32(file)
                    val nameCount = u32(file)
                    val functionsRva = u32(file)
                    val namesRva = u32(file)
                    val nameOrdinalsRva = u32(file)

                    require(
                        functionCount <= 1_000_000 &&
                        nameCount <= 1_000_000
                    ) {
                        "Tabela de exportação muito grande"
                    }

                    if (functionCount > 0) {
                        val functionsOffset = rvaToOffset(
                            functionsRva,
                            functionCount * 4
                        )

                        for (i in 0 until functionCount.toInt()) {
                            seek(functionsOffset + i * 4L, 4)

                            val functionRva = u32(file)

                            if (functionRva == 0L) continue

                            val ordinal = ordinalBase + i
                            ordinals.add(ordinal)

                            if (
                                functionRva >= exportRva &&
                                functionRva < exportRva + exportSize
                            ) {
                                forwardedOrdinals[ordinal] =
                                    readString(functionRva)
                            }
                        }
                    }

                    if (nameCount > 0) {
                        val namesOffset = rvaToOffset(
                            namesRva,
                            nameCount * 4
                        )

                        val indicesOffset = rvaToOffset(
                            nameOrdinalsRva,
                            nameCount * 2
                        )

                        for (i in 0 until nameCount.toInt()) {
                            seek(indicesOffset + i * 2L, 2)

                            val index = u16(file).toLong()

                            require(index < functionCount) {
                                "Índice de exportação inválido"
                            }

                            val ordinal = ordinalBase + index

                            if (ordinal !in ordinals) continue

                            seek(namesOffset + i * 4L, 4)

                            val name = readString(u32(file))
                            names.add(name)

                            forwardedOrdinals[ordinal]?.let {
                                forwardedNames[name] = it
                            }
                        }
                    }
                }

                val imports = mutableListOf<Dependency>()
                val (importRva, importSize) = importDirectory

                if (importRva != 0L && importSize != 0L) {
                    val limit = minOf(
                        importSize / 20,
                        4096L
                    ).toInt()

                    var terminated = false

                    for (i in 0 until limit) {
                        val descriptor = rvaToOffset(
                            importRva + i * 20L,
                            20
                        )

                        seek(descriptor, 20)

                        val originalThunk = u32(file)
                        val timestamp = u32(file)
                        val forwarderChain = u32(file)
                        val nameRva = u32(file)
                        val firstThunk = u32(file)

                        if (
                            originalThunk == 0L &&
                            timestamp == 0L &&
                            forwarderChain == 0L &&
                            nameRva == 0L &&
                            firstThunk == 0L
                        ) {
                            terminated = true
                            break
                        }

                        require(nameRva != 0L) {
                            "Nome de dependência inválido"
                        }

                        val dllName = readString(nameRva)

                        val thunkRva =
                            if (originalThunk != 0L) {
                                originalThunk
                            } else {
                                firstThunk
                            }

                        val functions = mutableListOf<Symbol>()

                        if (thunkRva != 0L) {
                            val step = if (is64) 8L else 4L
                            var thunkTerminated = false

                            for (j in 0 until 65536) {
                                val offset = rvaToOffset(
                                    thunkRva + j * step,
                                    step
                                )

                                seek(offset, step)

                                val value =
                                    if (is64) u64(file)
                                    else u32(file)

                                if (value == 0L) {
                                    thunkTerminated = true
                                    break
                                }

                                val byOrdinal =
                                    if (is64) value < 0
                                    else (value and 0x80000000L) != 0L

                                if (byOrdinal) {
                                    functions.add(
                                        Symbol(
                                            ordinal = value and 0xFFFFL
                                        )
                                    )
                                } else {
                                    require(
                                        value in 1..0xFFFFFFFFL
                                    ) {
                                        "RVA de importação inválido"
                                    }

                                    functions.add(
                                        Symbol(
                                            name = readString(value + 2)
                                        )
                                    )
                                }
                            }

                            require(thunkTerminated) {
                                "Tabela de importações muito grande"
                            }
                        }

                        imports.add(
                            Dependency(dllName, functions)
                        )
                    }

                    require(terminated) {
                        "Tabela de dependências incompleta"
                    }
                }

                PeInfo(
                    architecture = architecture(machine),
                    imports = imports,
                    exports = ExportTable(
                        names,
                        ordinals,
                        forwardedNames,
                        forwardedOrdinals
                    )
                )
            }
        } finally {
            temp.delete()
        }
    }

    private fun resolveSymbol(
        dllName: String,
        symbol: Symbol,
        localByName: Map<String, List<ParsedLibrary>>
    ): Resolution {
        var currentDll = normalize(dllName)
        var currentSymbol = symbol
        var forwarded = false

        val visited = mutableSetOf<String>()
        val chain = mutableListOf<String>()

        fun result(
            status: String,
            reason: String,
            suffix: String = ""
        ): Resolution = Resolution(
            status = status,
            detail = (
                chain + listOf(suffix).filter {
                    it.isNotEmpty()
                }
            ).joinToString(" -> "),
            forwarded = forwarded,
            reason = reason,
            targetDll = currentDll,
            targetSymbol = currentSymbol.display()
        )

        repeat(32) {
            val key =
                "$currentDll!${currentSymbol.display()}"

            if (!visited.add(key)) {
                return result(
                    "PENDENTE",
                    "CICLO",
                    "Ciclo: $key"
                )
            }

            chain.add(key)

            val candidates =
                localByName[currentDll].orEmpty()

            if (candidates.isEmpty()) {
                val type = classify(currentDll)

                return result(
                    "PENDENTE",
                    "AUSENTE_$type",
                    "Ausente na raiz: $type"
                )
            }

            if (candidates.size != 1) {
                return result(
                    "PENDENTE",
                    "NOME_AMBIGUO",
                    "Nome ambíguo"
                )
            }

            val pe = candidates.first().pe
                ?: return result(
                    "PENDENTE",
                    "ERRO_LEITURA",
                    "DLL não analisável"
                )

            val exports = pe.exports

            val exists = when {
                currentSymbol.name != null ->
                    currentSymbol.name in exports.names

                currentSymbol.ordinal != null ->
                    currentSymbol.ordinal in exports.ordinals

                else -> false
            }

            if (!exists) {
                return result(
                    "AUSENTE",
                    "SIMBOLO_AUSENTE"
                )
            }

            val target = when {
                currentSymbol.name != null ->
                    exports.forwardedNames[currentSymbol.name]

                currentSymbol.ordinal != null ->
                    exports.forwardedOrdinals[currentSymbol.ordinal]

                else -> null
            }

            if (target == null) {
                return result(
                    "OK",
                    "RESOLVIDO"
                )
            }

            forwarded = true

            val separator = target.lastIndexOf('.')

            if (
                separator <= 0 ||
                separator >= target.length - 1
            ) {
                return result(
                    "PENDENTE",
                    "ENCAMINHAMENTO_INVALIDO",
                    "Formato não reconhecido: $target"
                )
            }

            val module = target.substring(0, separator)
            val targetSymbol = target.substring(separator + 1)

            currentDll = normalize(
                if (module.endsWith(".dll", true)) {
                    module
                } else {
                    "$module.dll"
                }
            )

            currentSymbol =
                if (targetSymbol.startsWith("#")) {
                    val ordinal =
                        targetSymbol.drop(1).toLongOrNull()

                    if (
                        ordinal == null ||
                        ordinal !in 0..65535
                    ) {
                        return result(
                            "PENDENTE",
                            "ORDINAL_INVALIDO",
                            "Ordinal inválido: $target"
                        )
                    }

                    Symbol(ordinal = ordinal)
                } else {
                    Symbol(name = targetSymbol)
                }
        }

        return result(
            "PENDENTE",
            "LIMITE_ENCAMINHAMENTOS",
            "Limite de encaminhamentos"
        )
    }

    fun inspect(
        context: Context,
        treeUri: Uri,
        importedNames: List<String>
    ): InspectionResult {
        return try {
            val resolver = context.contentResolver

            val rootId =
                DocumentsContract.getTreeDocumentId(treeUri)

            val childrenUri =
                DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri,
                    rootId
                )

            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )

            val libraries = mutableListOf<LibraryInfo>()

            val cursor = resolver.query(
                childrenUri,
                projection,
                null,
                null,
                null
            ) ?: return InspectionResult(
                false,
                "Não foi possível listar a pasta."
            )

            cursor.use {
                val idIndex =
                    it.getColumnIndexOrThrow(projection[0])

                val nameIndex =
                    it.getColumnIndexOrThrow(projection[1])

                val mimeIndex =
                    it.getColumnIndexOrThrow(projection[2])

                while (it.moveToNext()) {
                    val name =
                        it.getString(nameIndex) ?: continue

                    if (
                        it.getString(mimeIndex) ==
                        DocumentsContract.Document.MIME_TYPE_DIR
                    ) continue

                    if (!name.endsWith(".dll", true)) continue

                    val uri =
                        DocumentsContract.buildDocumentUriUsingTree(
                            treeUri,
                            it.getString(idIndex)
                        )

                    libraries.add(
                        LibraryInfo(
                            name,
                            "A analisar",
                            uri
                        )
                    )
                }
            }

            val stats = Stats()

            val parsed = libraries
                .sortedBy { normalize(it.name) }
                .map { lib ->
                    try {
                        val pe = readPe(context, lib.uri)

                        ParsedLibrary(
                            library = lib.copy(
                                architecture = pe.architecture
                            ),
                            pe = pe
                        )
                    } catch (e: Exception) {
                        stats.readErrors++

                        ParsedLibrary(
                            library = lib,
                            error = e.message
                                ?: e.javaClass.simpleName
                        )
                    }
                }

            val localByName = parsed.groupBy {
                normalize(it.library.name)
            }

            val exeImports = importedNames
                .map { normalize(it) }
                .distinct()
                .sorted()

            val found = exeImports.filter {
                localByName.containsKey(it)
            }

            val absent = exeImports.filterNot {
                localByName.containsKey(it)
            }

            val peResult = try {
                PeAnalyzer.analyzeGame(context, treeUri)
            } catch (e: Exception) {
                null
            }

            val exeFunctions = peResult?.imports
                ?.groupBy { normalize(it.name) }
                .orEmpty()

            val pendingByReason =
                sortedMapOf<String, Int>()

            val pendingByDll =
                sortedMapOf<String, Int>()

            // ETAPA 10: ocorrências de funções por categoria.
            val runtimeFunctionsByCategory =
                sortedMapOf<String, MutableMap<String, Int>>()

            fun countResolution(result: Resolution) {
                when (result.status) {
                    "OK" -> stats.matched++
                    "AUSENTE" -> stats.missing++

                    else -> {
                        stats.pending++

                        val reason = result.reason.ifEmpty {
                            "NAO_CLASSIFICADO"
                        }

                        pendingByReason[reason] =
                            (pendingByReason[reason] ?: 0) + 1

                        if (result.targetDll.isNotEmpty()) {
                            pendingByDll[result.targetDll] =
                                (pendingByDll[result.targetDll] ?: 0) + 1
                        }

                        if (
                            result.targetDll == "ucrtbase.dll" &&
                            result.targetSymbol.isNotEmpty()
                        ) {
                            val category =
                                classifyRuntimeFunction(
                                    result.targetSymbol
                                )

                            val functions =
                                runtimeFunctionsByCategory
                                    .getOrPut(category) {
                                        sortedMapOf()
                                    }

                            functions[result.targetSymbol] =
                                (functions[result.targetSymbol] ?: 0) + 1
                        }
                    }
                }

                if (result.forwarded) {
                    stats.forwarded++
                }
            }

            val directReport = buildString {
                if (peResult == null || !peResult.success) {
                    appendLine("Falha ao analisar o EXE.")

                    if (peResult != null) {
                        appendLine(peResult.report)
                    }
                } else {
                    for (name in found) {
                        appendLine()
                        appendLine(name)

                        val required = exeFunctions[name]
                            .orEmpty()
                            .flatMap { it.functions }

                        var ok = 0
                        var missing = 0
                        var pending = 0
                        var forwarded = 0

                        for (function in required) {
                            val result = resolveSymbol(
                                name,
                                Symbol(
                                    name = function.name,
                                    ordinal = function.ordinal
                                ),
                                localByName
                            )

                            countResolution(result)

                            when (result.status) {
                                "OK" -> ok++
                                "AUSENTE" -> missing++
                                else -> pending++
                            }

                            if (result.forwarded) {
                                forwarded++
                            }

                            if (
                                result.forwarded ||
                                result.status != "OK"
                            ) {
                                appendLine(
                                    "  ${result.status}: ${result.detail}"
                                )
                            }
                        }

                        appendLine("  Importados: ${required.size}")
                        appendLine("  Resolvidos: $ok")
                        appendLine("  Símbolos ausentes: $missing")
                        appendLine("  Pendentes: $pending")
                        appendLine("  Encaminhados: $forwarded")
                    }
                }
            }

            val dependencyReport = buildString {
                for (entry in parsed) {
                    appendLine()
                    appendLine(entry.library.name)
                    appendLine("--------------------------")

                    val pe = entry.pe

                    if (pe == null) {
                        appendLine(
                            "Erro de leitura: ${entry.error}"
                        )
                        continue
                    }

                    appendLine("Arquitetura: ${pe.architecture}")

                    appendLine(
                        "Nomes exportados: ${pe.exports.names.size}"
                    )

                    appendLine(
                        "Ordinais exportados: ${pe.exports.ordinals.size}"
                    )

                    appendLine(
                        "Exportações encaminhadas: " +
                            pe.exports.forwardedOrdinals.size
                    )

                    appendLine("Dependências: ${pe.imports.size}")

                    for (dep in pe.imports) {
                        val depName = normalize(dep.name)
                        val candidates =
                            localByName[depName].orEmpty()

                        appendLine()
                        appendLine("  ${dep.name}")

                        appendLine(
                            "    Símbolos importados: " +
                                dep.functions.size
                        )

                        if (!depName.endsWith(".dll")) {
                            stats.unusual++

                            appendLine(
                                "    AVISO: nome de dependência incomum"
                            )
                        }

                        if (candidates.isEmpty()) {
                            val type = classify(depName)

                            when (type) {
                                "Windows" -> stats.windows++
                                "Runtime" -> stats.runtime++
                                else -> stats.unknown++
                            }

                            appendLine("    Estado: ausente na raiz")
                            appendLine("    Classificação: $type")
                            continue
                        }

                        stats.local++

                        if (candidates.size != 1) {
                            appendLine("    Estado: nome ambíguo")
                            continue
                        }

                        val target = candidates.first().pe

                        if (target == null) {
                            appendLine(
                                "    Estado: presente, não analisável"
                            )
                            continue
                        }

                        appendLine("    Estado: presente na raiz")

                        if (target.architecture != pe.architecture) {
                            stats.architectureWarnings++

                            appendLine(
                                "    AVISO: arquiteturas diferentes"
                            )
                        }

                        var ok = 0
                        var missing = 0
                        var pending = 0
                        var forwarded = 0

                        for (symbol in dep.functions) {
                            val result = resolveSymbol(
                                depName,
                                symbol,
                                localByName
                            )

                            countResolution(result)

                            when (result.status) {
                                "OK" -> ok++
                                "AUSENTE" -> missing++
                                else -> pending++
                            }

                            if (result.forwarded) {
                                forwarded++
                            }

                            if (
                                result.forwarded ||
                                result.status != "OK"
                            ) {
                                appendLine(
                                    "    ${result.status}: ${result.detail}"
                                )
                            }
                        }

                        appendLine("    Resolvidos: $ok")
                        appendLine("    Símbolos ausentes: $missing")
                        appendLine("    Pendentes: $pending")
                        appendLine("    Encaminhados: $forwarded")
                    }
                }
            }

            /*
             * ETAPA 11:
             * Integra as funções identificadas na UCRTBASE
             * com o analisador e o registro central.
             *
             * As categorias e ocorrências são enviadas ao
             * UcrtBaseAnalyzer para cadastro e planejamento.
             */
            val ucrtAnalysis = UcrtBaseAnalyzer.analyze(
                runtimeFunctionsByCategory.mapValues {
                    (_, functions) -> functions.toMap()
                }
            )

            val totalRuntimeOccurrences =
                runtimeFunctionsByCategory.values.sumOf {
                    functions -> functions.values.sum()
                }

            val uniqueRuntimeFunctions =
                runtimeFunctionsByCategory.values.sumOf {
                    functions -> functions.size
                }

            val uniqueOccurrences =
                runtimeFunctionsByCategory.values
                    .flatMap { it.entries }
                    .groupBy { it.key }
                    .mapValues { (_, entries) ->
                        entries.sumOf { it.value }
                    }

            val topFunctions = uniqueOccurrences.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, Int>> {
                        it.value
                    }.thenBy { it.key }
                )
                .take(20)

            val report = buildString {
                appendLine("RELATÓRIO PES 2019 — ETAPA 11")
                appendLine("================================")
                appendLine()

                appendLine("DLLs na raiz: ${libraries.size}")

                appendLine(
                    "Importações distintas do EXE: ${exeImports.size}"
                )

                appendLine("Importadas presentes: ${found.size}")
                appendLine("Importadas ausentes: ${absent.size}")

                appendLine(
                    "DLLs com erro de leitura: ${stats.readErrors}"
                )

                appendLine()
                appendLine("DLLs LOCAIS")
                appendLine("--------------------------")

                for (entry in parsed) {
                    val lib = entry.library
                    val direct =
                        normalize(lib.name) in exeImports

                    appendLine(lib.name)
                    appendLine(
                        "  Arquitetura: ${lib.architecture}"
                    )

                    appendLine(
                        if (direct) {
                            "  Estado: IMPORTADA PELO EXE"
                        } else {
                            "  Estado: NÃO IMPORTADA DIRETAMENTE"
                        }
                    )

                    entry.error?.let {
                        appendLine("  Erro: $it")
                    }
                }

                appendLine()
                appendLine("IMPORTAÇÕES DO EXE AUSENTES NA RAIZ")
                appendLine("--------------------------")

                if (absent.isEmpty()) {
                    appendLine("Nenhuma.")
                }

                for (name in absent) {
                    appendLine("$name — ${classify(name)}")
                }

                appendLine()
                appendLine("COMPARAÇÃO DO EXE COM DLLs LOCAIS")
                appendLine("================================")
                append(directReport)

                appendLine()
                appendLine("DEPENDÊNCIAS ENTRE DLLs")
                appendLine("================================")
                append(dependencyReport)

                appendLine()
                appendLine("RESUMO — ETAPA 11")
                appendLine("================================")

                appendLine("Relações com DLL local: ${stats.local}")
                appendLine("Ausentes Windows: ${stats.windows}")
                appendLine("Ausentes runtime: ${stats.runtime}")
                appendLine("Ausentes não classificadas: ${stats.unknown}")
                appendLine("Símbolos resolvidos: ${stats.matched}")
                appendLine("Símbolos ausentes: ${stats.missing}")
                appendLine("Símbolos pendentes: ${stats.pending}")
                appendLine("Símbolos encaminhados: ${stats.forwarded}")
                appendLine("Nomes incomuns: ${stats.unusual}")

                appendLine(
                    "Avisos de arquitetura: ${stats.architectureWarnings}"
                )

                appendLine("DLLs com erro: ${stats.readErrors}")

                appendLine()
                appendLine("PENDÊNCIAS POR MOTIVO")
                appendLine("--------------------------")

                if (pendingByReason.isEmpty()) {
                    appendLine("Nenhuma.")
                } else {
                    for ((reason, count) in pendingByReason) {
                        appendLine("$reason: $count")
                    }
                }

                appendLine()
                appendLine("PENDÊNCIAS POR DLL DE DESTINO")
                appendLine("--------------------------")

                if (pendingByDll.isEmpty()) {
                    appendLine("Nenhuma.")
                } else {
                    for ((dll, count) in pendingByDll) {
                        appendLine("$dll: $count")
                    }
                }

                appendLine()
                appendLine("FUNÇÕES DO UCRTBASE POR CATEGORIA")
                appendLine("================================")

                if (runtimeFunctionsByCategory.isEmpty()) {
                    appendLine("Nenhuma função pendente identificada.")
                } else {
                    for (
                        (category, functions)
                        in runtimeFunctionsByCategory
                    ) {
                        val occurrences =
                            functions.values.sum()

                        appendLine()
                        appendLine(
                            "$category — $occurrences ocorrências"
                        )

                        appendLine(
                            "Funções únicas: ${functions.size}"
                        )

                        appendLine("--------------------------")

                        for ((function, count) in functions) {
                            appendLine(
                                "  $function: $count ocorrência(s)"
                            )
                        }
                    }
                }

                appendLine()
                appendLine("RANKING — FUNÇÕES MAIS FREQUENTES")
                appendLine("--------------------------")

                if (topFunctions.isEmpty()) {
                    appendLine("Nenhuma função identificada.")
                } else {
                    topFunctions.forEachIndexed { index, entry ->
                        appendLine(
                            "${index + 1}. ${entry.key}: " +
                                "${entry.value} ocorrência(s)"
                        )
                    }
                }

                appendLine()
                appendLine("RESUMO DAS FUNÇÕES UCRTBASE")
                appendLine("--------------------------")

                appendLine(
                    "Ocorrências pendentes: $totalRuntimeOccurrences"
                )

                appendLine(
                    "Funções únicas: $uniqueRuntimeFunctions"
                )

                appendLine(
                    "Categorias identificadas: " +
                        runtimeFunctionsByCategory.size
                )

                appendLine(
                    "Funções no ranking: ${topFunctions.size}"
                )

                /*
                 * ETAPA 11:
                 * Estatísticas do registro central UCRTBASE.
                 */
                appendLine()
                appendLine("REGISTRO DE FUNÇÕES — ETAPA 11")
                appendLine("--------------------------")

                appendLine(
                    "Ocorrências analisadas: " +
                        "${ucrtAnalysis.totalOccurrences}"
                )

                appendLine(
                    "Funções únicas no registro: " +
                        "${ucrtAnalysis.uniqueFunctions}"
                )

                appendLine(
                    "Novas funções cadastradas: " +
                        "${ucrtAnalysis.registeredFunctions}"
                )

                appendLine()
                appendLine("PRIORIDADES DE IMPLEMENTAÇÃO")
                appendLine("--------------------------")

                if (ucrtAnalysis.priorities.isEmpty()) {
                    appendLine("Nenhuma prioridade identificada.")
                } else {
                    for (
                        (priority, count)
                        in ucrtAnalysis.priorities
                    ) {
                        appendLine("$priority: $count")
                    }
                }

                val registryStats =
                    UcrtBaseRegistry.statistics()

                appendLine()
                appendLine("ESTADO DO REGISTRO")
                appendLine("--------------------------")

                appendLine(
                    "Total cadastrado: ${registryStats["total"] ?: 0}"
                )

                appendLine(
                    "Identificadas: ${registryStats["identified"] ?: 0}"
                )

                appendLine(
                    "Planejadas: ${registryStats["planned"] ?: 0}"
                )

                appendLine(
                    "Implementadas: ${registryStats["implemented"] ?: 0}"
                )

                appendLine(
                    "Não suportadas: ${registryStats["unsupported"] ?: 0}"
                )

                appendLine(
                    "Prioridade crítica: ${registryStats["critical"] ?: 0}"
                )

                appendLine(
                    "Prioridade alta: ${registryStats["high"] ?: 0}"
                )

                appendLine()
                appendLine("OBSERVAÇÕES")
                appendLine("--------------------------")

                appendLine("Busca limitada à raiz selecionada.")
                appendLine("Classificação de bibliotecas é estimativa.")

                appendLine(
                    "Contagens de símbolos incluem EXE e DLLs."
                )

                appendLine(
                    "Ocorrências representam importações analisadas, " +
                        "não chamadas durante a execução."
                )

                appendLine(
                    "Funções únicas são nomes distintos identificados."
                )

                appendLine(
                    "Encaminhamentos são verificados na raiz."
                )

                appendLine(
                    "Importações dinâmicas e atrasadas não analisadas."
                )

                appendLine(
                    "Símbolos presentes não garantem compatibilidade."
                )

                appendLine(
                    "Categorias UCRT são classificações diagnósticas."
                )

                appendLine(
                    "Prioridades são estimativas iniciais de planejamento."
                )

                appendLine(
                    "Dependências registradas ainda precisam ser validadas."
                )

                appendLine(
                    "Nenhuma função UCRT foi implementada nesta etapa."
                )

                appendLine(
                    "O registro UCRTBASE permanece em memória."
                )

                appendLine("Nenhum arquivo original foi modificado.")
                appendLine("Nenhum executável ou DLL foi executado.")
                appendLine("FIM DO RELATÓRIO")
            }

            InspectionResult(true, report)

        } catch (e: Exception) {
            InspectionResult(
                false,
                "Falha na inspeção: " +
                    (e.message ?: e.javaClass.simpleName)
            )
        }
    }
}
