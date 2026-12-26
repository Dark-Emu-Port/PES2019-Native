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
            children, projection, null, null, null
        ) ?: error("Não foi possível listar a pasta do jogo.")

        cursor.use {
            while (it.moveToNext()) {
                val id = it.getString(0)
                val name = it.getString(1) ?: continue
                val mime = it.getString(2)

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR ||
                    !name.endsWith(".dll", ignoreCase = true)
                ) continue

                val uri = DocumentsContract
                    .buildDocumentUriUsingTree(treeUri, id)

                result[normalize(name)] = LibraryInfo(
                    name, "Não analisada", uri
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

        private fun read(offset: Long, size: Int): ByteBuffer {
            require(
                offset >= 0 && size > 0 &&
                offset <= length &&
                size.toLong() <= length - offset
            ) { "Leitura fora dos limites da DLL." }

            val bytes = ByteArray(size)
            file.seek(offset)
            file.readFully(bytes)

            return ByteBuffer.wrap(bytes)
                .order(ByteOrder.LITTLE_ENDIAN)
        }

        private fun u16(b: ByteBuffer, i: Int): Int =
            b.getShort(i).toInt() and 0xFFFF

        private fun u32(b: ByteBuffer, i: Int): Long =
            b.getInt(i).toLong() and 0xFFFFFFFFL

        private fun offset(rva: Long, size: Int): Long {
            require(rva > 0 && size > 0)

            if (rva < headers && size <= headers - rva) {
                return rva
            }

            val section = sections.firstOrNull {
                rva >= it.va &&
                    rva - it.va < it.rawSize
            } ?: error("RVA não localizado: 0x${rva.toString(16)}")

            val delta = rva - section.va
            require(size.toLong() <= section.rawSize - delta)

            return section.raw + delta
        }

        private fun at(rva: Long, size: Int): ByteBuffer =
            read(offset(rva, size), size)

        private fun ascii(rva: Long): String {
            val bytes = ArrayList<Byte>()
            for (i in 0 until MAX_STRING) {
                val value = at(rva + i, 1).get(0)
                if (value == 0.toByte()) {
                    return bytes.toByteArray().toString(Charsets.US_ASCII)
                }
                bytes.add(value)
            }
            error("Texto de exportação sem terminador.")
        }

        fun parse(): ExportTable {
            val dos = read(0, 64)
            require(u16(dos, 0) == 0x5A4D) { "MZ inválido." }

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

            val optional = read(peOffset + 24, optionalSize)
            val magic = u16(optional, 0)
            require(magic == 0x10B || magic == 0x20B)

            headers = u32(optional, 60)

            val sectionTable = read(
                peOffset + 24 + optionalSize, count * 40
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

            val countOffset = if (magic == 0x20B) 108 else 92
            val directory = if (magic == 0x20B) 112 else 96

            val names = mutableMapOf<String, Export>()
            val ordinals = mutableMapOf<Long, Export>()

            if (optionalSize < countOffset + 4 ||
                u32(optional, countOffset) == 0L
            ) return ExportTable(arch, names, ordinals)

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

            require(functionCount <= MAX_EXPORTS &&
                nameCount <= MAX_EXPORTS
            ) { "Limite de exportações excedido." }

            val entries = mutableMapOf<Long, Export>()

            for (i in 0 until functionCount.toInt()) {
                val rva = u32(at(functionsRva + i * 4L, 4), 0)
                if (rva == 0L) continue

                val forwarder = if (
                    rva >= exportRva &&
                    rva - exportRva < exportSize
                ) ascii(rva) else null

                val entry = Export(rva, forwarder)
                entries[i.toLong()] = entry
                ordinals[ordinalBase + i] = entry
            }

            for (i in 0 until nameCount.toInt()) {
                val nameRva = u32(at(namesRva + i * 4L, 4), 0)
                val index = u16(at(indexesRva + i * 2L, 2), 0)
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
        val temp = File.createTempFile("pes_dll_", ".tmp", context.cacheDir)

        try {
            val input = context.contentResolver.openInputStream(library.uri)
                ?: error("Não foi possível abrir ${library.name}.")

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
                    readExports(context, lib).also { cache[key] = it }
                } catch (e: Exception) {
                    errors[key] = e.message ?: "Erro de leitura."
                    null
                }
            }

            val names = importedNames.distinctBy { normalize(it) }
            var present = 0
            var system = 0
            var missing = 0
            var found = 0
            var forwarded = 0
            var absent = 0
            var pending = 0
            var unreadable = 0
            var incompatible = 0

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
                            appendLine("  Sistema Windows: ausente na pasta")
                        } else {
                            missing++
                            appendLine("  DLL ausente")
                        }
                        if (functions != null) pending += functions.size
                        continue
                    }

                    present++
                    val table = load(name)

                    if (table == null) {
                        unreadable++
                        pending += functions?.size ?: 0
                        appendLine("  Erro: ${errors[key]}")
                        continue
                    }

                    appendLine("  Arquitetura: ${table.architecture}")
                    if (table.architecture != "AMD64 / x86-64") {
                        incompatible++
                        appendLine("  AVISO: arquitetura diferente de x86-64")
                    }

                    if (functions == null) {
                        appendLine("  Funções não fornecidas para validação")
                        continue
                    }

                    var localFound = 0
                    var localForwarded = 0
                    var localAbsent = 0

                    for (function in functions) {
                        val label = function.name
                            ?: "#${function.ordinal ?: "?"}"

                        val entry = when {
                            function.ordinal != null ->
                                table.ordinals[function.ordinal]
                            function.name != null ->
                                table.names[function.name]
                            else -> null
                        }

                        when {
                            entry == null -> {
                                absent++
                                localAbsent++
                                appendLine("  AUSENTE: $label")
                            }
                            entry.forwarder != null -> {
                                forwarded++
                                localForwarded++
                                appendLine("  FORWARDER: $label -> ${entry.forwarder}")
                            }
                            else -> {
                                found++
                                localFound++
                            }
                        }
                    }

                    appendLine("  Encontradas diretamente: $localFound")
                    appendLine("  Encaminhadas: $localForwarded")
                    appendLine("  Ausentes: $localAbsent")
                }
            }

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
                appendLine("Encontradas diretamente: $found")
                appendLine("Encaminhadas (forwarders): $forwarded")
                appendLine("Ausentes nas DLLs lidas: $absent")
                appendLine("Pendentes de validação: $pending")
                appendLine("DLLs ilegíveis: $unreadable")
                appendLine("DLLs com arquitetura diferente: $incompatible")
                appendLine()
                appendLine("DETALHES")
                appendLine("----------------------------------------")
                append(details)
                appendLine()
                appendLine("RESULTADO")
                when {
                    imports.isEmpty() ->
                        appendLine("Somente inventário de DLLs; funções não fornecidas.")
                    missing > 0 || absent > 0 ||
                        unreadable > 0 || incompatible > 0 ->
                        appendLine("ATENÇÃO: existem pendências ou incompatibilidades.")
                    else ->
                        appendLine("Verificação local concluída.")
                }
                appendLine("DLLs de sistema e forwarders ainda exigem resolução.")
                appendLine("Nenhum arquivo do jogo foi modificado.")
            }

            InspectionResult(true, report)
        } catch (e: Exception) {
            InspectionResult(
                false,
                "ERRO NA INSPEÇÃO DE DLLs\n${e.message ?: "Erro desconhecido."}"
            )
        }
    }
}
