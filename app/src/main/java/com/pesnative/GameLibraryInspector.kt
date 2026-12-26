package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

object GameLibraryInspector {

    private const val MAX_DLL_SIZE = 512L * 1024 * 1024
    private const val MAX_SECTIONS = 96
    private const val MAX_EXPORTS = 100000
    private const val MAX_STRING = 512
    private const val MAX_FORWARD_DEPTH = 32

    data class LibraryInfo(
        val name: String,
        val architecture: String,
        val uri: Uri
    )

    data class InspectionResult(
        val success: Boolean,
        val report: String
    )

    private data class Section(
        val va: Long,
        val virtualSize: Long,
        val raw: Long,
        val rawSize: Long
    )

    private data class Export(
        val rva: Long,
        val forwarder: String?
    )

    private data class ExportTable(
        val architecture: String,
        val names: Map<String, Export>,
        val ordinals: Map<Long, Export>
    )

    private enum class ResolutionStatus {
        DIRECT,
        FORWARDED,
        SYSTEM,
        MISSING_DLL,
        MISSING_FUNCTION,
        INVALID_DLL,
        INCOMPATIBLE,
        CYCLE,
        DEPTH_LIMIT,
        INVALID_FORWARDER
    }

    private data class Resolution(
        val status: ResolutionStatus,
        val path: String,
        val targetDll: String? = null,
        val targetName: String? = null,
        val targetOrdinal: Long? = null,
        val forwarded: Boolean = false
    )

    private data class UcrtImportInfo(
        val name: String,
        val registered: UcrtBaseFunction?,
        val direct: Boolean = false,
        val forwarded: Boolean = false
    )

    private fun ucrtStatusLabel(
        status: UcrtFunctionStatus
    ): String = when (status) {
        UcrtFunctionStatus.IDENTIFIED -> "IDENTIFICADA"
        UcrtFunctionStatus.PLANNED -> "PLANEJADA"
        UcrtFunctionStatus.IMPLEMENTED -> "IMPLEMENTADA"
        UcrtFunctionStatus.UNSUPPORTED -> "NÃO SUPORTADA"
    }

    private val windowsLibraries = setOf(
        "kernel32.dll", "kernelbase.dll", "ntdll.dll",
        "user32.dll", "gdi32.dll", "gdi32full.dll",
        "advapi32.dll", "shell32.dll", "shlwapi.dll",
        "ole32.dll", "oleaut32.dll", "combase.dll",
        "comdlg32.dll", "comctl32.dll", "rpcrt4.dll",
        "ws2_32.dll", "winmm.dll", "version.dll",
        "imm32.dll", "setupapi.dll", "cfgmgr32.dll",
        "bcrypt.dll", "crypt32.dll", "secur32.dll",
        "wintrust.dll", "winhttp.dll", "wininet.dll",
        "iphlpapi.dll", "mswsock.dll", "dnsapi.dll",
        "dwmapi.dll", "uxtheme.dll", "psapi.dll",
        "msvcrt.dll", "ucrtbase.dll", "normaliz.dll",
        "dinput8.dll", "xinput1_4.dll", "dxgi.dll",
        "d3d11.dll", "d3d9.dll", "d3dcompiler_47.dll"
    )

    private fun normalize(name: String): String =
        name.lowercase(Locale.ROOT)

    private fun isSystem(name: String): Boolean {
        val n = normalize(name)

        return n in windowsLibraries ||
            n.startsWith("api-ms-win-") ||
            n.startsWith("ext-ms-win-")
    }

    private fun architecture(machine: Int): String =
        when (machine) {
            0x8664 -> "AMD64 / x86-64"
            0x014C -> "x86"
            0xAA64 -> "ARM64"
            0x01C4 -> "ARM"
            else -> "Desconhecida (0x${machine.toString(16)})"
        }

    private fun listLibraries(
        context: Context,
        treeUri: Uri
    ): Map<String, LibraryInfo> {

        val root = DocumentsContract.getTreeDocumentId(treeUri)

        val children = DocumentsContract
            .buildChildDocumentsUriUsingTree(treeUri, root)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        val result = mutableMapOf<String, LibraryInfo>()

        val cursor = context.contentResolver.query(
            children,
            projection,
            null,
            null,
            null
        ) ?: error("Não foi possível listar a pasta do jogo.")

        cursor.use {
            while (it.moveToNext()) {

                val id = it.getString(0)
                val name = it.getString(1) ?: continue
                val mime = it.getString(2)

                if (
                    mime == DocumentsContract.Document.MIME_TYPE_DIR ||
                    !name.endsWith(".dll", ignoreCase = true)
                ) {
                    continue
                }

                val uri = DocumentsContract
                    .buildDocumentUriUsingTree(treeUri, id)

                result[normalize(name)] = LibraryInfo(
                    name = name,
                    architecture = "Não analisada",
                    uri = uri
                )
            }
        }

        return result
    }

    private class PeReader(
        private val file: RandomAccessFile
    ) {

        private val length = file.length()
        private val sections = mutableListOf<Section>()
        private var headers = 0L

        private fun read(
            offset: Long,
            size: Int
        ): ByteBuffer {

            require(
                offset >= 0 &&
                    size > 0 &&
                    offset <= length &&
                    size.toLong() <= length - offset
            ) {
                "Leitura fora dos limites da DLL."
            }

            val bytes = ByteArray(size)

            file.seek(offset)
            file.readFully(bytes)

            return ByteBuffer.wrap(bytes)
                .order(ByteOrder.LITTLE_ENDIAN)
        }

        private fun u16(
            b: ByteBuffer,
            i: Int
        ): Int =
            b.getShort(i).toInt() and 0xFFFF

        private fun u32(
            b: ByteBuffer,
            i: Int
        ): Long =
            b.getInt(i).toLong() and 0xFFFFFFFFL

        private fun offset(
            rva: Long,
            size: Int
        ): Long {

            require(rva > 0 && size > 0)

            if (rva < headers && size <= headers - rva) {
                return rva
            }

            val section = sections.firstOrNull {
                rva >= it.va &&
                    rva - it.va < it.rawSize
            } ?: error(
                "RVA não localizado: 0x${rva.toString(16)}"
            )

            val delta = rva - section.va

            require(size.toLong() <= section.rawSize - delta)

            return section.raw + delta
        }

        private fun at(
            rva: Long,
            size: Int
        ): ByteBuffer =
            read(offset(rva, size), size)

        private fun ascii(rva: Long): String {

            val bytes = ArrayList<Byte>()

            for (i in 0 until MAX_STRING) {

                val value = at(rva + i, 1).get(0)

                if (value == 0.toByte()) {
                    return bytes.toByteArray()
                        .toString(Charsets.US_ASCII)
                }

                bytes.add(value)
            }

            error("Texto de exportação sem terminador.")
        }

        fun parse(): ExportTable {

            val dos = read(0, 64)

            require(u16(dos, 0) == 0x5A4D) {
                "MZ inválido."
            }

            val peOffset = u32(dos, 0x3C)
            val coff = read(peOffset, 24)

            require(coff.getInt(0) == 0x00004550) {
                "Assinatura PE inválida."
            }

            val arch = architecture(u16(coff, 4))
            val count = u16(coff, 6)
            val optionalSize = u16(coff, 20)

            require(count in 1..MAX_SECTIONS)
            require(optionalSize >= 64)

            val optional = read(
                peOffset + 24,
                optionalSize
            )

            val magic = u16(optional, 0)

            require(magic == 0x10B || magic == 0x20B)

            headers = u32(optional, 60)

            val sectionTable = read(
                peOffset + 24 + optionalSize,
                count * 40
            )

            for (i in 0 until count) {

                val base = i * 40

                sections.add(
                    Section(
                        va = u32(sectionTable, base + 12),
                        virtualSize = u32(sectionTable, base + 8),
                        raw = u32(sectionTable, base + 20),
                        rawSize = u32(sectionTable, base + 16)
                    )
                )
            }

            val countOffset =
                if (magic == 0x20B) 108 else 92

            val directory =
                if (magic == 0x20B) 112 else 96

            val names = mutableMapOf<String, Export>()
            val ordinals = mutableMapOf<Long, Export>()

            if (
                optionalSize < countOffset + 4 ||
                u32(optional, countOffset) == 0L
            ) {
                return ExportTable(arch, names, ordinals)
            }

            require(optionalSize >= directory + 8)

            val exportRva = u32(optional, directory)
            val exportSize = u32(optional, directory + 4)

            if (exportRva == 0L || exportSize == 0L) {
                return ExportTable(arch, names, ordinals)
            }

            require(exportSize >= 40)

            val dir = at(exportRva, 40)

            val ordinalBase = u32(dir, 16)
            val functionCount = u32(dir, 20)
            val nameCount = u32(dir, 24)
            val functionsRva = u32(dir, 28)
            val namesRva = u32(dir, 32)
            val indexesRva = u32(dir, 36)

            require(
                functionCount <= MAX_EXPORTS &&
                    nameCount <= MAX_EXPORTS
            ) {
                "Limite de exportações excedido."
            }

            val entries = mutableMapOf<Long, Export>()

            for (i in 0 until functionCount.toInt()) {

                val rva = u32(
                    at(functionsRva + i * 4L, 4),
                    0
                )

                if (rva == 0L) continue

                val forwarder = if (
                    rva >= exportRva &&
                    rva - exportRva < exportSize
                ) {
                    ascii(rva)
                } else {
                    null
                }

                val entry = Export(rva, forwarder)

                entries[i.toLong()] = entry
                ordinals[ordinalBase + i] = entry
            }

            for (i in 0 until nameCount.toInt()) {

                val nameRva = u32(
                    at(namesRva + i * 4L, 4),
                    0
                )

                val index = u16(
                    at(indexesRva + i * 2L, 2),
                    0
                )

                val entry = entries[index.toLong()] ?: continue

                names[ascii(nameRva)] = entry
            }

            return ExportTable(arch, names, ordinals)
        }
    }

    private fun readExports(
        context: Context,
        library: LibraryInfo
    ): ExportTable {

        val temp = File.createTempFile(
            "pes_dll_",
            ".tmp",
            context.cacheDir
        )

        try {
            val input = context.contentResolver
                .openInputStream(library.uri)
                ?: error(
                    "Não foi possível abrir ${library.name}."
                )

            input.use { source ->

                temp.outputStream().use { target ->

                    val buffer = ByteArray(65536)
                    var total = 0L

                    while (true) {

                        val count = source.read(buffer)

                        if (count < 0) break
                        if (count == 0) continue

                        total += count

                        require(total <= MAX_DLL_SIZE) {
                            "DLL excede o limite de 512 MB."
                        }

                        target.write(buffer, 0, count)
                    }
                }
            }

            return RandomAccessFile(temp, "r").use {
                PeReader(it).parse()
            }

        } finally {
            temp.delete()
        }
    }

    private fun libraryName(name: String): String {

        val normalized = normalize(name.trim())

        return if (normalized.endsWith(".dll")) {
            normalized
        } else {
            "$normalized.dll"
        }
    }

    fun inspect(
        context: Context,
        treeUri: Uri,
        importedNames: List<String>,
        fileName: String = "PES2019.exe",
        imports: List<PeAnalyzer.ImportedLibrary> = emptyList()
    ): InspectionResult {

        return try {

            val libraries = listLibraries(context, treeUri)

            val cache = mutableMapOf<String, ExportTable>()
            val errors = mutableMapOf<String, String>()

            fun load(name: String): ExportTable? {

                val key = normalize(name)

                cache[key]?.let { return it }

                if (key in errors) return null

                val lib = libraries[key] ?: return null

                return try {

                    readExports(context, lib).also {
                        cache[key] = it
                    }

                } catch (e: Exception) {

                    errors[key] =
                        e.message ?: "Erro de leitura."

                    null
                }
            }

            fun resolve(
                initialDll: String,
                initialName: String?,
                initialOrdinal: Long?
            ): Resolution {

                var dll = normalize(initialDll)
                var symbol = initialName
                var ordinal = initialOrdinal

                val visited = mutableSetOf<String>()
                val chain = mutableListOf<String>()

                for (depth in 0 until MAX_FORWARD_DEPTH) {

                    val label = symbol ?: "#${ordinal ?: "?"}"
                    val node = "$dll!$label"

                    chain.add(node)

                    if (!visited.add(node)) {
                        return Resolution(
                            ResolutionStatus.CYCLE,
                            chain.joinToString(" -> ")
                        )
                    }

                    if (dll !in libraries) {

                        val status = if (isSystem(dll)) {
                            ResolutionStatus.SYSTEM
                        } else {
                            ResolutionStatus.MISSING_DLL
                        }

                        return Resolution(
                            status = status,
                            path = chain.joinToString(" -> "),
                            targetDll = dll,
                            targetName = symbol,
                            targetOrdinal = ordinal,
                            forwarded = depth > 0
                        )
                    }

                    val table = load(dll)
                        ?: return Resolution(
                            ResolutionStatus.INVALID_DLL,
                            chain.joinToString(" -> ")
                        )

                    if (table.architecture != "AMD64 / x86-64") {
                        return Resolution(
                            ResolutionStatus.INCOMPATIBLE,
                            chain.joinToString(" -> ")
                        )
                    }

                    val entry = if (ordinal != null) {
                        table.ordinals[ordinal]
                    } else {
                        symbol?.let { table.names[it] }
                    }

                    if (entry == null) {
                        return Resolution(
                            ResolutionStatus.MISSING_FUNCTION,
                            chain.joinToString(" -> ")
                        )
                    }

                    val forwarder = entry.forwarder

                    if (forwarder == null) {

                        val status = if (depth == 0) {
                            ResolutionStatus.DIRECT
                        } else {
                            ResolutionStatus.FORWARDED
                        }

                        return Resolution(
                            status = status,
                            path = chain.joinToString(" -> "),
                            targetDll = dll,
                            targetName = symbol,
                            targetOrdinal = ordinal,
                            forwarded = depth > 0
                        )
                    }

                    val separator = forwarder.lastIndexOf('.')

                    if (
                        separator <= 0 ||
                        separator >= forwarder.lastIndex
                    ) {
                        return Resolution(
                            ResolutionStatus.INVALID_FORWARDER,
                            chain.joinToString(" -> ") +
                                " -> $forwarder"
                        )
                    }

                    dll = libraryName(
                        forwarder.substring(0, separator)
                    )

                    val target = forwarder.substring(separator + 1)

                    if (target.startsWith("#")) {

                        ordinal = target.substring(1).toLongOrNull()
                        symbol = null

                        if (ordinal == null || ordinal < 0) {
                            return Resolution(
                                ResolutionStatus.INVALID_FORWARDER,
                                chain.joinToString(" -> ")
                            )
                        }

                    } else {

                        symbol = target
                        ordinal = null
                    }
                }

                return Resolution(
                    ResolutionStatus.DEPTH_LIMIT,
                    chain.joinToString(" -> ")
                )
            }

            val names = importedNames.distinctBy {
                normalize(it)
            }

            // Registro dos destinos UCRTBASE encontrados.
            // Símbolos PE diferenciam maiúsculas e minúsculas.
            val ucrtImports =
                linkedMapOf<String, UcrtImportInfo>()

            // NOVO: cadastro automático no registro UCRTBASE.
            fun recordUcrt(result: Resolution) {

                if (result.targetDll != "ucrtbase.dll") return

                val symbol = result.targetName
                val ordinal = result.targetOrdinal

                val key = symbol
                    ?: ordinal?.let { "#$it" }
                    ?: return

                val previous = ucrtImports[key]

                // Ordinais não identificam o nome da função.
                // identify() preserva registros existentes.
                val registered = symbol?.let {
                    UcrtBaseRegistry.identify(it)
                }

                ucrtImports[key] = UcrtImportInfo(
                    name = key,
                    registered = registered,
                    direct = previous?.direct == true ||
                        !result.forwarded,
                    forwarded = previous?.forwarded == true ||
                        result.forwarded
                )
            }

            var present = 0
            var system = 0
            var missing = 0
            var unreadable = 0
            var incompatible = 0

            val totals =
                mutableMapOf<ResolutionStatus, Int>()

            fun count(status: ResolutionStatus): Int =
                totals[status] ?: 0

            val details = buildString {

                for (name in names) {

                    val key = normalize(name)
                    val lib = libraries[key]

                    val functions = imports.firstOrNull {
                        normalize(it.name) == key
                    }?.functions

                    appendLine()
                    appendLine(name)

                    if (lib == null) {

                        if (isSystem(name)) {

                            system++

                            appendLine(
                                "  Sistema Windows: ausente na pasta"
                            )

                        } else {

                            missing++
                            appendLine("  DLL ausente")
                        }

                    } else {

                        present++

                        val table = load(key)

                        if (table == null) {

                            unreadable++
                            appendLine("  Erro: ${errors[key]}")

                        } else {

                            appendLine(
                                "  Arquitetura: ${table.architecture}"
                            )

                            if (
                                table.architecture != "AMD64 / x86-64"
                            ) {

                                incompatible++

                                appendLine(
                                    "  AVISO: arquitetura diferente de x86-64"
                                )
                            }
                        }
                    }

                    if (functions == null) {

                        appendLine(
                            "  Funções não fornecidas para validação"
                        )

                        continue
                    }

                    val local =
                        mutableMapOf<ResolutionStatus, Int>()

                    for (function in functions) {

                        val label = function.name
                            ?: "#${function.ordinal ?: "?"}"

                        val result = resolve(
                            key,
                            function.name,
                            function.ordinal
                        )

                        // Identifica e cadastra o destino UCRTBASE.
                        recordUcrt(result)

                        totals[result.status] =
                            count(result.status) + 1

                        local[result.status] =
                            (local[result.status] ?: 0) + 1

                        when (result.status) {

                            ResolutionStatus.DIRECT -> Unit

                            ResolutionStatus.FORWARDED ->
                                appendLine(
                                    "  ENCAMINHADA OK: ${result.path}"
                                )

                            ResolutionStatus.SYSTEM ->
                                appendLine(
                                    "  DEPENDE DO WINDOWS: ${result.path}"
                                )

                            else ->
                                appendLine(
                                    "  ${result.status}: " +
                                        "$label | ${result.path}"
                                )
                        }
                    }

                    val direct =
                        local[ResolutionStatus.DIRECT] ?: 0

                    val forwarded =
                        local[ResolutionStatus.FORWARDED] ?: 0

                    val windows =
                        local[ResolutionStatus.SYSTEM] ?: 0

                    appendLine("  Diretas: $direct")
                    appendLine("  Encaminhadas resolvidas: $forwarded")
                    appendLine("  Dependentes do Windows: $windows")

                    appendLine(
                        "  Outras pendências: " +
                            (functions.size - direct - forwarded - windows)
                    )
                }
            }

            val resolved = count(ResolutionStatus.DIRECT) +
                count(ResolutionStatus.FORWARDED)

            val totalFunctions = totals.values.sum()
            val pending = totalFunctions - resolved

            // Estatísticas dos símbolos UCRTBASE desta análise.
            val ucrtFunctions = ucrtImports.values.toList()

            val ucrtRegistered = ucrtFunctions.count {
                it.registered != null
            }

            val ucrtUnregistered = ucrtFunctions.count {
                it.registered == null
            }

            val ucrtIdentified = ucrtFunctions.count {
                it.registered?.status == UcrtFunctionStatus.IDENTIFIED
            }

            val ucrtPlanned = ucrtFunctions.count {
                it.registered?.status == UcrtFunctionStatus.PLANNED
            }

            val ucrtImplemented = ucrtFunctions.count {
                it.registered?.status == UcrtFunctionStatus.IMPLEMENTED
            }

            val ucrtUnsupported = ucrtFunctions.count {
                it.registered?.status == UcrtFunctionStatus.UNSUPPORTED
            }

            val ucrtDirect = ucrtFunctions.count { it.direct }
            val ucrtForwarded = ucrtFunctions.count { it.forwarded }

            val report = buildString {

                appendLine("PES 2019 NATIVE")
                appendLine("VALIDAÇÃO DE FUNÇÕES DAS DLLs")
                appendLine("========================================")
                appendLine("Executável: $fileName")
                appendLine("DLLs na pasta: ${libraries.size}")
                appendLine("Importações diretas: ${names.size}")
                appendLine("DLLs presentes: $present")
                appendLine("Sistema Windows ausente: $system")
                appendLine("Outras DLLs ausentes: $missing")

                appendLine()
                appendLine("FUNÇÕES")
                appendLine("Total analisado: $totalFunctions")

                appendLine(
                    "Encontradas diretamente: " +
                        count(ResolutionStatus.DIRECT)
                )

                appendLine(
                    "Encaminhadas resolvidas: " +
                        count(ResolutionStatus.FORWARDED)
                )

                appendLine(
                    "Dependentes do Windows: " +
                        count(ResolutionStatus.SYSTEM)
                )

                appendLine(
                    "DLL de destino ausente: " +
                        count(ResolutionStatus.MISSING_DLL)
                )

                appendLine(
                    "Funções não encontradas: " +
                        count(ResolutionStatus.MISSING_FUNCTION)
                )

                appendLine(
                    "DLL inválida ou ilegível: " +
                        count(ResolutionStatus.INVALID_DLL)
                )

                appendLine(
                    "Arquitetura incompatível: " +
                        count(ResolutionStatus.INCOMPATIBLE)
                )

                appendLine(
                    "Ciclos de encaminhamento: " +
                        count(ResolutionStatus.CYCLE)
                )

                appendLine(
                    "Limite de encaminhamento: " +
                        count(ResolutionStatus.DEPTH_LIMIT)
                )

                appendLine(
                    "Encaminhamentos inválidos: " +
                        count(ResolutionStatus.INVALID_FORWARDER)
                )

                appendLine()
                appendLine("RESUMO")
                appendLine("Funções resolvidas localmente: $resolved")
                appendLine("Funções pendentes: $pending")
                appendLine("DLLs ilegíveis: $unreadable")
                appendLine("DLLs incompatíveis: $incompatible")

                appendLine()
                appendLine("REGISTRO UCRTBASE")
                appendLine("----------------------------------------")
                appendLine("Funções distintas: ${ucrtFunctions.size}")
                appendLine("Importadas diretamente: $ucrtDirect")
                appendLine("Encontradas por encaminhamento: $ucrtForwarded")
                appendLine("Cadastradas: $ucrtRegistered")
                appendLine("Não cadastradas: $ucrtUnregistered")
                appendLine("Identificadas: $ucrtIdentified")
                appendLine("Planejadas: $ucrtPlanned")
                appendLine("Implementadas: $ucrtImplemented")
                appendLine("Não suportadas: $ucrtUnsupported")

                appendLine()
                appendLine("FUNÇÕES UCRTBASE")

                if (ucrtFunctions.isEmpty()) {
                    appendLine(
                        "  Nenhum destino UCRTBASE identificado."
                    )
                }

                for (item in ucrtFunctions.sortedBy { it.name }) {

                    val origin = when {
                        item.direct && item.forwarded ->
                            "DIRETA E ENCAMINHADA"

                        item.forwarded -> "ENCAMINHADA"

                        else -> "DIRETA"
                    }

                    val registered = item.registered

                    if (registered == null) {

                        appendLine(
                            "  ${item.name} | $origin | NÃO CADASTRADA"
                        )

                    } else {

                        appendLine(
                            "  ${item.name} | $origin | " +
                                "${ucrtStatusLabel(registered.status)} | " +
                                "${registered.priority} | " +
                                registered.category
                        )
                    }
                }

                appendLine()
                appendLine(
                    "Observação: destinos encaminhados são identificados " +
                        "estaticamente. Cadastro não comprova execução."
                )

                appendLine()
                appendLine("DETALHES")
                appendLine("----------------------------------------")
                append(details)
                appendLine()
                appendLine("RESULTADO")

                when {

                    imports.isEmpty() || totalFunctions == 0 ->
                        appendLine(
                            "Somente inventário; funções não fornecidas."
                        )

                    missing > 0 ||
                        unreadable > 0 ||
                        incompatible > 0 ||
                        pending > count(ResolutionStatus.SYSTEM) ->
                        appendLine(
                            "ATENÇÃO: existem pendências ou incompatibilidades."
                        )

                    count(ResolutionStatus.SYSTEM) > 0 ->
                        appendLine(
                            "Validação local concluída; " +
                                "há dependências do Windows."
                        )

                    else ->
                        appendLine(
                            "Todas as funções fornecidas foram " +
                                "localizadas nas DLLs locais."
                        )
                }

                appendLine("Execução de código: NÃO")
                appendLine("Nenhum arquivo do jogo foi modificado.")
            }

            InspectionResult(true, report)

        } catch (e: Exception) {

            InspectionResult(
                false,
                "ERRO NA INSPEÇÃO DE DLLs\n" +
                    (e.message ?: "Erro desconhecido.")
            )
        }
    }
}
