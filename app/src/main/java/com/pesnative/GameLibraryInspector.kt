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

    private data class ExportTable(
        val names: Set<String>,
        val ordinals: Set<Long>
    )

    private data class Section(
        val virtualAddress: Long,
        val rawSize: Long,
        val rawPointer: Long
    )

    private val targets = setOf(
        "steam_api64.dll",
        "anselsdk64.dll",
        "msvcp140.dll",
        "vcruntime140.dll"
    )

    private fun normalize(name: String): String =
        name.lowercase(Locale.ROOT)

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

    private fun readArchitecture(
        context: Context,
        uri: Uri
    ): String {
        return try {
            val stream = context.contentResolver
                .openInputStream(uri)
                ?: return "Não foi possível abrir"

            stream.use { input ->
                val header = ByteArray(64)
                var total = 0

                while (total < header.size) {
                    val n = input.read(
                        header,
                        total,
                        header.size - total
                    )

                    if (n <= 0) {
                        return "Cabeçalho incompleto"
                    }

                    total += n
                }

                if (header[0] != 0x4D.toByte() ||
                    header[1] != 0x5A.toByte()
                ) {
                    return "Não é PE"
                }

                val offset =
                    (header[60].toLong() and 255) or
                    ((header[61].toLong() and 255) shl 8) or
                    ((header[62].toLong() and 255) shl 16) or
                    ((header[63].toLong() and 255) shl 24)

                if (offset < 64 || offset > 16_777_216L) {
                    return "Cabeçalho PE inválido"
                }

                var remaining = offset - 64
                val buffer = ByteArray(8192)

                while (remaining > 0) {
                    val n = input.read(
                        buffer,
                        0,
                        minOf(
                            remaining,
                            buffer.size.toLong()
                        ).toInt()
                    )

                    if (n <= 0) {
                        return "Cabeçalho incompleto"
                    }

                    remaining -= n
                }

                val pe = ByteArray(6)
                var read = 0

                while (read < pe.size) {
                    val n = input.read(
                        pe,
                        read,
                        pe.size - read
                    )

                    if (n <= 0) {
                        return "Cabeçalho PE incompleto"
                    }

                    read += n
                }

                if (pe[0] != 0x50.toByte() ||
                    pe[1] != 0x45.toByte() ||
                    pe[2] != 0.toByte() ||
                    pe[3] != 0.toByte()
                ) {
                    return "Assinatura PE inválida"
                }

                val machine =
                    (pe[4].toInt() and 255) or
                    ((pe[5].toInt() and 255) shl 8)

                when (machine) {
                    0x014C -> "x86 (32 bits)"
                    0x8664 -> "x86-64 (64 bits)"
                    0xAA64 -> "ARM64"
                    0x01C4 -> "ARM (32 bits)"
                    else -> "Machine 0x%04X".format(machine)
                }
            }
        } catch (e: Exception) {
            "Erro de leitura: ${e.message}"
        }
    }

    private fun readExports(
        context: Context,
        uri: Uri
    ): ExportTable {
        val temp = File.createTempFile(
            "pes_exports_",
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
                val pe = u32(file)

                seek(pe, 24)
                require(u32(file) == 0x00004550L) {
                    "Assinatura PE inválida"
                }

                u16(file)
                val sectionCount = u16(file)

                require(sectionCount in 1..96) {
                    "Quantidade de seções inválida"
                }

                seek(pe + 20, 2)
                val optionalSize = u16(file)
                val optional = pe + 24

                seek(optional, optionalSize.toLong())
                val magic = u16(file)

                val directoryOffset = when (magic) {
                    0x20B -> 112L
                    0x10B -> 96L
                    else -> error("Formato PE desconhecido")
                }

                require(optionalSize >= directoryOffset + 8) {
                    "Diretório de exportação incompleto"
                }

                seek(optional + 60, 4)
                val headersSize = u32(file)

                seek(optional + directoryOffset - 4, 4)
                val directoryCount = u32(file)

                if (directoryCount == 0L) {
                    return@use ExportTable(
                        emptySet(),
                        emptySet()
                    )
                }

                seek(optional + directoryOffset, 8)
                val exportRva = u32(file)
                val exportSize = u32(file)

                if (exportRva == 0L || exportSize == 0L) {
                    return@use ExportTable(
                        emptySet(),
                        emptySet()
                    )
                }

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
                    if (rva < headersSize &&
                        size <= headersSize - rva &&
                        rva <= length - size
                    ) {
                        return rva
                    }

                    for (section in sections) {
                        val delta = rva - section.virtualAddress

                        if (delta >= 0 &&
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

                val exportOffset = rvaToOffset(
                    exportRva,
                    40
                )

                seek(exportOffset + 16, 24)

                val ordinalBase = u32(file)
                val functionCount = u32(file)
                val nameCount = u32(file)
                val functionsRva = u32(file)
                val namesRva = u32(file)
                val nameOrdinalsRva = u32(file)

                require(functionCount <= 1_000_000 &&
                    nameCount <= 1_000_000
                ) {
                    "Tabela de exportação muito grande"
                }

                val ordinals = mutableSetOf<Long>()
                val names = mutableSetOf<String>()

                if (functionCount > 0) {
                    val functionsOffset = rvaToOffset(
                        functionsRva,
                        functionCount * 4
                    )

                    for (i in 0 until functionCount.toInt()) {
                        seek(functionsOffset + i * 4L, 4)
                        val functionRva = u32(file)

                        if (functionRva != 0L) {
                            ordinals.add(ordinalBase + i)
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

                        if (ordinalBase + index !in ordinals) {
                            continue
                        }

                        seek(namesOffset + i * 4L, 4)
                        val nameRva = u32(file)

                        val name = StringBuilder()
                        var terminated = false

                        for (j in 0 until 4096) {
                            val offset = rvaToOffset(
                                nameRva + j,
                                1
                            )

                            seek(offset, 1)
                            val byte = file.readUnsignedByte()

                            if (byte == 0) {
                                terminated = true
                                break
                            }

                            name.append(byte.toChar())
                        }

                        require(terminated) {
                            "Nome de exportação inválido"
                        }

                        names.add(name.toString())
                    }
                }

                ExportTable(names, ordinals)
            }
        } finally {
            temp.delete()
        }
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
                val idIndex = it.getColumnIndexOrThrow(
                    projection[0]
                )

                val nameIndex = it.getColumnIndexOrThrow(
                    projection[1]
                )

                val mimeIndex = it.getColumnIndexOrThrow(
                    projection[2]
                )

                while (it.moveToNext()) {
                    val name = it.getString(nameIndex)
                        ?: continue

                    if (it.getString(mimeIndex) ==
                        DocumentsContract.Document.MIME_TYPE_DIR
                    ) continue

                    if (!name.endsWith(".dll", true)) {
                        continue
                    }

                    val uri = DocumentsContract
                        .buildDocumentUriUsingTree(
                            treeUri,
                            it.getString(idIndex)
                        )

                    libraries.add(
                        LibraryInfo(
                            name,
                            readArchitecture(context, uri),
                            uri
                        )
                    )
                }
            }

            val imports = importedNames
                .map { normalize(it) }
                .distinct()
                .sorted()

            val localByName = libraries.groupBy {
                normalize(it.name)
            }

            val found = imports.filter {
                localByName.containsKey(it)
            }

            val absent = imports.filterNot {
                localByName.containsKey(it)
            }

            // Obtém também os nomes e ordinais importados.
            val peResult = PeAnalyzer.analyzeGame(
                context,
                treeUri
            )

            val importedFunctions = peResult.imports
                .groupBy { normalize(it.name) }

            val report = buildString {
                appendLine("RELATÓRIO DE BIBLIOTECAS PES 2019")
                appendLine("================================")
                appendLine()
                appendLine("Acesso à pasta: OK")
                appendLine("DLLs na raiz: ${libraries.size}")
                appendLine("Importações distintas: ${imports.size}")
                appendLine("Importadas presentes: ${found.size}")
                appendLine("Importadas ausentes: ${absent.size}")
                appendLine()

                appendLine("DLLs LOCAIS")
                appendLine("--------------------------")

                libraries.sortedBy {
                    normalize(it.name)
                }.forEach { lib ->
                    val status = if (
                        normalize(lib.name) in imports
                    ) {
                        "IMPORTADA"
                    } else {
                        "NÃO IMPORTADA DIRETAMENTE"
                    }

                    appendLine(lib.name)
                    appendLine("  Arquitetura: ${lib.architecture}")
                    appendLine("  Estado: $status")
                }

                appendLine()
                appendLine("IMPORTADAS AUSENTES NA RAIZ")
                appendLine("--------------------------")

                if (absent.isEmpty()) appendLine("Nenhuma.")
                absent.forEach { appendLine(it) }

                appendLine()
                appendLine("COMPARAÇÃO DE EXPORTAÇÕES")
                appendLine("==========================")

                if (!peResult.success) {
                    appendLine("Falha ao analisar o EXE.")
                    appendLine(peResult.report)
                } else {
                    for (target in targets.sorted()) {
                        appendLine()
                        appendLine(target)
                        appendLine("--------------------------")

                        val lib = localByName[target]
                            ?.firstOrNull()

                        if (lib == null) {
                            appendLine("DLL não encontrada na raiz.")
                            continue
                        }

                        val required = importedFunctions[target]
                            .orEmpty()
                            .flatMap { it.functions }

                        if (required.isEmpty()) {
                            appendLine("Sem importações diretas identificadas.")
                            continue
                        }

                        try {
                            val exports = readExports(
                                context,
                                lib.uri
                            )

                            appendLine("Arquitetura: ${lib.architecture}")
                            appendLine("Nomes exportados: ${exports.names.size}")
                            appendLine("Ordinais exportados: ${exports.ordinals.size}")

                            var matched = 0
                            val missing = mutableListOf<String>()

                            for (function in required) {
                                val name = function.name
                                val ordinal = function.ordinal

                                val exists = when {
                                    name != null ->
                                        name in exports.names

                                    ordinal != null ->
                                        ordinal in exports.ordinals

                                    else -> false
                                }

                                if (exists) {
                                    matched++
                                } else {
                                    missing.add(
                                        name ?: "Ordinal: $ordinal"
                                    )
                                }
                            }

                            appendLine("Importadas: ${required.size}")
                            appendLine("Encontradas: $matched")
                            appendLine("Não encontradas: ${missing.size}")

                            if (missing.isEmpty()) {
                                appendLine("RESULTADO: símbolos encontrados.")
                            } else {
                                appendLine("SÍMBOLOS NÃO ENCONTRADOS:")
                                missing.forEach {
                                    appendLine("  - $it")
                                }
                            }
                        } catch (e: Exception) {
                            appendLine(
                                "Erro ao ler exportações: " +
                                    (e.message ?: e.javaClass.simpleName)
                            )
                        }
                    }
                }

                appendLine()
                appendLine("OBSERVAÇÕES")
                appendLine("--------------------------")
                appendLine("Busca limitada à raiz selecionada.")
                appendLine("DLL ausente na raiz pode ser do Windows.")
                appendLine("Importações dinâmicas não são verificadas.")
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
