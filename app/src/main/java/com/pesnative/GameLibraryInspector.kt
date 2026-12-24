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
        fun display(): String =
            name ?: "Ordinal: $ordinal"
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

    private fun readPe(
        context: Context,
        uri: Uri
    ): PeInfo {
        val temp = File.createTempFile(
            "pes_dll_",
            ".tmp",
            context.cacheDir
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
                            val offset = section.rawPointer + delta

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

                // EXPORTAÇÕES
                val names = mutableSetOf<String>()
                val ordinals = mutableSetOf<Long>()
                val forwardedNames = mutableMapOf<String, String>()
                val forwardedOrdinals = mutableMapOf<Long, String>()

                val (exportRva, exportSize) = exportDirectory

                if (exportRva != 0L && exportSize != 0L) {
                    val exportOffset = rvaToOffset(exportRva, 40)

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
                            val nameRva = u32(file)
                            val name = readString(nameRva)

                            names.add(name)

                            forwardedOrdinals[ordinal]?.let {
                                forwardedNames[name] = it
                            }
                        }
                    }
                }

                // IMPORTAÇÕES
                val imports = mutableListOf<Dependency>()
                val (importRva, importSize) = importDirectory

                if (importRva != 0L && importSize != 0L) {
                    val descriptorLimit = minOf(
                        importSize / 20,
                        4096L
                    ).toInt()

                    var terminated = false

                    for (i in 0 until descriptorLimit) {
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

                        val thunkRva = if (originalThunk != 0L) {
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

                                val value = if (is64) {
                                    u64(file)
                                } else {
                                    u32(file)
                                }

                                if (value == 0L) {
                                    thunkTerminated = true
                                    break
                                }

                                val byOrdinal = if (is64) {
                                    value < 0
                                } else {
                                    (value and 0x80000000L) != 0L
                                }

                                if (byOrdinal) {
                                    functions.add(
                                        Symbol(
                                            ordinal = value and 0xFFFFL
                                        )
                                    )
                                } else {
                                    require(value in 1..0xFFFFFFFFL) {
                                        "RVA de importação inválido"
                                    }

                                    val name = readString(value + 2)

                                    functions.add(
                                        Symbol(name = name)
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

    private fun isWindowsComponent(name: String): Boolean {
        val normalized = normalize(name)

        if (
            normalized.startsWith("api-ms-win-") ||
            normalized.startsWith("ext-ms-win-")
        ) {
            return true
        }

        return normalized in setOf(
            "kernel32.dll",
            "kernelbase.dll",
            "ntdll.dll",
            "user32.dll",
            "gdi32.dll",
            "advapi32.dll",
            "shell32.dll",
            "shlwapi.dll",
            "ole32.dll",
            "oleaut32.dll",
            "comdlg32.dll",
            "comctl32.dll",
            "ws2_32.dll",
            "winmm.dll",
            "version.dll",
            "imm32.dll",
            "setupapi.dll",
            "crypt32.dll",
            "bcrypt.dll",
            "secur32.dll",
            "iphlpapi.dll",
            "psapi.dll",
            "dbghelp.dll",
            "ucrtbase.dll",
            "msvcrt.dll",
            "d3d11.dll",
            "d3d12.dll",
            "dxgi.dll",
            "dinput8.dll",
            "xinput1_3.dll",
            "xinput1_4.dll",
            "xaudio2_7.dll",
            "xaudio2_9.dll",
            "d3dcompiler_47.dll",
            "opengl32.dll",
            "winhttp.dll",
            "wininet.dll",
            "mswsock.dll",
            "normaliz.dll",
            "cfgmgr32.dll",
            "powrprof.dll",
            "dwmapi.dll",
            "uxtheme.dll"
        )
    }

    fun inspect(
        context: Context,
        treeUri: Uri,
        importedNames: List<String>
    ): InspectionResult {
        return try {
            val resolver = context.contentResolver

            val rootId = DocumentsContract
                .getTreeDocumentId(treeUri)

            val childrenUri = DocumentsContract
                .buildChildDocumentsUriUsingTree(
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
                val idIndex = it.getColumnIndexOrThrow(projection[0])
                val nameIndex = it.getColumnIndexOrThrow(projection[1])
                val mimeIndex = it.getColumnIndexOrThrow(projection[2])

                while (it.moveToNext()) {
                    val name = it.getString(nameIndex)
                        ?: continue

                    if (
                        it.getString(mimeIndex) ==
                        DocumentsContract.Document.MIME_TYPE_DIR
                    ) {
                        continue
                    }

                    if (!name.endsWith(".dll", true)) continue

                    val uri = DocumentsContract
                        .buildDocumentUriUsingTree(
                            treeUri,
                            it.getString(idIndex)
                        )

                    libraries.add(
                        LibraryInfo(
                            name = name,
                            architecture = "A analisar",
                            uri = uri
                        )
                    )
                }
            }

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

            var localEdges = 0
            var windowsEdges = 0
            var unknownEdges = 0
            var matchedSymbols = 0
            var missingSymbols = 0
            var forwardedSymbols = 0
            var failedLibraries = 0

            val dependencyReport = buildString {
                for (entry in parsed) {
                    appendLine()
                    appendLine(entry.library.name)
                    appendLine("--------------------------")

                    val pe = entry.pe

                    if (pe == null) {
                        failedLibraries++
                        appendLine("Erro de leitura: ${entry.error}")
                        continue
                    }

                    appendLine("Arquitetura: ${pe.architecture}")
                    appendLine("Nomes exportados: ${pe.exports.names.size}")
                    appendLine("Ordinais exportados: ${pe.exports.ordinals.size}")
                    appendLine(
                        "Exportações encaminhadas: " +
                            pe.exports.forwardedOrdinals.size
                    )

                    appendLine("Dependências: ${pe.imports.size}")

                    if (pe.imports.isEmpty()) {
                        appendLine("Nenhuma importação estática identificada.")
                    }

                    for (dep in pe.imports) {
                        val depName = normalize(dep.name)
                        val candidates = localByName[depName].orEmpty()

                        appendLine()
                        appendLine("  ${dep.name}")
                        appendLine("    Símbolos importados: ${dep.functions.size}")

                        if (candidates.isEmpty()) {
                            if (isWindowsComponent(depName)) {
                                windowsEdges++
                                appendLine("    Estado: possível componente Windows")
                            } else {
                                unknownEdges++
                                appendLine("    Estado: ausente na raiz")
                            }

                            continue
                        }

                        localEdges++

                        if (candidates.size > 1) {
                            appendLine("    Estado: múltiplas DLLs com esse nome")
                            continue
                        }

                        val target = candidates.first().pe

                        if (target == null) {
                            appendLine("    Estado: presente, mas não analisável")
                            continue
                        }

                        appendLine("    Estado: presente na raiz")

                        if (target.architecture != pe.architecture) {
                            appendLine("    AVISO: arquiteturas diferentes")
                        }

                        var matched = 0
                        var forwarded = 0
                        val missing = mutableListOf<String>()

                        for (symbol in dep.functions) {
                            val exists = when {
                                symbol.name != null ->
                                    symbol.name in target.exports.names

                                symbol.ordinal != null ->
                                    symbol.ordinal in target.exports.ordinals

                                else -> false
                            }

                            if (!exists) {
                                missing.add(symbol.display())
                                continue
                            }

                            matched++

                            val forward = when {
                                symbol.name != null ->
                                    target.exports.forwardedNames[symbol.name]

                                symbol.ordinal != null ->
                                    target.exports.forwardedOrdinals[symbol.ordinal]

                                else -> null
                            }

                            if (forward != null) {
                                forwarded++
                                appendLine(
                                    "    Encaminhada: ${symbol.display()} -> $forward"
                                )
                            }
                        }

                        matchedSymbols += matched
                        missingSymbols += missing.size
                        forwardedSymbols += forwarded

                        appendLine("    Encontrados: $matched")
                        appendLine("    Não encontrados: ${missing.size}")
                        appendLine("    Encaminhados: $forwarded")

                        for (symbol in missing) {
                            appendLine("    Faltando: $symbol")
                        }
                    }
                }
            }

            val report = buildString {
                appendLine("RELATÓRIO PES 2019 — ETAPA 6")
                appendLine("================================")
                appendLine()
                appendLine("DLLs na raiz: ${libraries.size}")
                appendLine("Importações distintas do EXE: ${exeImports.size}")
                appendLine("Importadas presentes: ${found.size}")
                appendLine("Importadas ausentes: ${absent.size}")
                appendLine("DLLs com erro de leitura: $failedLibraries")
                appendLine()

                appendLine("DLLs LOCAIS")
                appendLine("--------------------------")

                for (entry in parsed) {
                    val lib = entry.library

                    val status = if (normalize(lib.name) in exeImports) {
                        "IMPORTADA PELO EXE"
                    } else {
                        "NÃO IMPORTADA DIRETAMENTE PELO EXE"
                    }

                    appendLine(lib.name)
                    appendLine("  Arquitetura: ${lib.architecture}")
                    appendLine("  Estado: $status")

                    if (entry.error != null) {
                        appendLine("  Erro: ${entry.error}")
                    }
                }

                appendLine()
                appendLine("IMPORTAÇÕES DO EXE AUSENTES NA RAIZ")
                appendLine("--------------------------")

                if (absent.isEmpty()) {
                    appendLine("Nenhuma.")
                }

                for (name in absent) {
                    val type = if (isWindowsComponent(name)) {
                        "possível componente Windows"
                    } else {
                        "dependência não identificada"
                    }

                    appendLine("$name — $type")
                }

                appendLine()
                appendLine("COMPARAÇÃO DO EXE COM DLLs LOCAIS")
                appendLine("================================")

                if (peResult == null || !peResult.success) {
                    appendLine("Falha ao analisar o EXE.")

                    if (peResult != null) {
                        appendLine(peResult.report)
                    }
                } else {
                    for (name in found) {
                        appendLine()
                        appendLine(name)
                        appendLine("--------------------------")

                        val candidates = localByName[name].orEmpty()

                        if (candidates.size != 1) {
                            appendLine("Nome de DLL ambíguo.")
                            continue
                        }

                        val pe = candidates.first().pe

                        if (pe == null) {
                            appendLine("Não foi possível ler a DLL.")
                            continue
                        }

                        val required = exeFunctions[name]
                            .orEmpty()
                            .flatMap { it.functions }

                        var matched = 0
                        var forwarded = 0
                        val missing = mutableListOf<String>()

                        for (function in required) {
                            val symbolName = function.name
                            val ordinal = function.ordinal

                            val exists = when {
                                symbolName != null ->
                                    symbolName in pe.exports.names

                                ordinal != null ->
                                    ordinal in pe.exports.ordinals

                                else -> false
                            }

                            if (!exists) {
                                missing.add(
                                    symbolName ?: "Ordinal: $ordinal"
                                )
                                continue
                            }

                            matched++

                            val forward = when {
                                symbolName != null ->
                                    pe.exports.forwardedNames[symbolName]

                                ordinal != null ->
                                    pe.exports.forwardedOrdinals[ordinal]

                                else -> null
                            }

                            if (forward != null) {
                                forwarded++
                                appendLine(
                                    "Encaminhada: " +
                                        "${symbolName ?: ordinal} -> $forward"
                                )
                            }
                        }

                        appendLine("Arquitetura: ${pe.architecture}")
                        appendLine("Importadas: ${required.size}")
                        appendLine("Encontradas: $matched")
                        appendLine("Não encontradas: ${missing.size}")
                        appendLine("Encaminhadas: $forwarded")

                        for (symbol in missing) {
                            appendLine("  Faltando: $symbol")
                        }
                    }
                }

                appendLine()
                appendLine("DEPENDÊNCIAS ENTRE DLLs")
                appendLine("================================")
                append(dependencyReport)

                appendLine()
                appendLine("RESUMO DAS DEPENDÊNCIAS ENTRE DLLs")
                appendLine("================================")
                appendLine("Relações com DLL local: $localEdges")
                appendLine("Possíveis componentes Windows: $windowsEdges")
                appendLine("Ausentes não classificadas: $unknownEdges")
                appendLine("Símbolos locais encontrados: $matchedSymbols")
                appendLine("Símbolos locais ausentes: $missingSymbols")
                appendLine("Símbolos encaminhados usados: $forwardedSymbols")
                appendLine("DLLs com erro: $failedLibraries")

                appendLine()
                appendLine("OBSERVAÇÕES")
                appendLine("--------------------------")
                appendLine("Busca limitada à raiz selecionada.")
                appendLine("Classificação Windows é uma estimativa.")
                appendLine("Encaminhamentos são identificados, não resolvidos.")
                appendLine("Importações dinâmicas e atrasadas não são analisadas.")
                appendLine("Símbolos presentes não garantem compatibilidade.")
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
