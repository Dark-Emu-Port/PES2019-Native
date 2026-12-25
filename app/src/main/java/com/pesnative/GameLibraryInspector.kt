package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.DataInputStream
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

    private fun normalize(name: String): String {
        return name.trim().lowercase(Locale.ROOT)
    }

    private fun readUInt16LE(
        input: DataInputStream
    ): Int {
        val b0 = input.readUnsignedByte()
        val b1 = input.readUnsignedByte()

        return b0 or (b1 shl 8)
    }

    private fun readUInt32LE(
        input: DataInputStream
    ): Long {
        val b0 = input.readUnsignedByte().toLong()
        val b1 = input.readUnsignedByte().toLong()
        val b2 = input.readUnsignedByte().toLong()
        val b3 = input.readUnsignedByte().toLong()

        return b0 or
            (b1 shl 8) or
            (b2 shl 16) or
            (b3 shl 24)
    }

    private fun skipFully(
        input: DataInputStream,
        bytes: Long
    ) {
        require(bytes >= 0L)

        var remaining = bytes

        while (remaining > 0L) {
            val skipped = input.skip(remaining)

            if (skipped > 0L) {
                remaining -= skipped
            } else {
                input.readByte()
                remaining--
            }
        }
    }

    private fun readArchitecture(
        context: Context,
        uri: Uri
    ): String {

        return try {

            val stream = context.contentResolver
                .openInputStream(uri)
                ?: return "Não identificada"

            DataInputStream(
                stream.buffered()
            ).use { input ->

                val mz = readUInt16LE(input)

                if (mz != 0x5A4D) {
                    return "Não é PE"
                }

                // e_lfanew está no offset 0x3C.
                skipFully(input, 0x3CL - 2L)

                val peOffset = readUInt32LE(input)

                // Evita offsets inválidos ou excessivos.
                if (peOffset < 0x40L ||
                    peOffset > 16L * 1024L * 1024L
                ) {
                    return "PE inválido"
                }

                skipFully(input, peOffset - 0x40L)

                val signature = readUInt32LE(input)

                if (signature != 0x00004550L) {
                    return "PE inválido"
                }

                when (val machine = readUInt16LE(input)) {

                    0x014C -> "x86"

                    0x8664 -> "x86-64"

                    0xAA64 -> "ARM64"

                    0x01C0,
                    0x01C2,
                    0x01C4 -> "ARM"

                    0x0200 -> "IA-64"

                    else -> {
                        val hex = machine
                            .toString(16)
                            .uppercase(Locale.ROOT)

                        "Desconhecida (0x$hex)"
                    }
                }
            }

        } catch (e: Exception) {
            "Erro de leitura"
        }
    }

    fun inspect(
        context: Context,
        treeUri: Uri,
        importedNames: List<String>,
        fileName: String = "PES2019.exe"
    ): InspectionResult {

        val report = StringBuilder()

        report.appendLine("PES 2019 NATIVE")
        report.appendLine("ANÁLISE DE BIBLIOTECAS DLL")
        report.appendLine("========================================")
        report.appendLine("Executável selecionado: $fileName")
        report.appendLine()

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
            ) ?: throw IllegalStateException(
                "Não foi possível acessar a pasta do jogo."
            )

            cursor.use { c ->

                val idIndex = c.getColumnIndexOrThrow(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID
                )

                val nameIndex = c.getColumnIndexOrThrow(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                )

                val mimeIndex = c.getColumnIndexOrThrow(
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                )

                while (c.moveToNext()) {

                    val mime = c.getString(mimeIndex)

                    if (mime ==
                        DocumentsContract.Document.MIME_TYPE_DIR
                    ) {
                        continue
                    }

                    val name = c.getString(nameIndex)
                        ?: continue

                    if (!name.endsWith(
                            ".dll",
                            ignoreCase = true
                        )
                    ) {
                        continue
                    }

                    val documentId = c.getString(idIndex)
                        ?: continue

                    val documentUri = DocumentsContract
                        .buildDocumentUriUsingTree(
                            treeUri,
                            documentId
                        )

                    libraries.add(
                        LibraryInfo(
                            name = name,
                            architecture = readArchitecture(
                                context,
                                documentUri
                            ),
                            uri = documentUri
                        )
                    )
                }
            }

            val sortedLibraries = libraries.sortedBy {
                normalize(it.name)
            }

            val libraryMap = sortedLibraries.associateBy {
                normalize(it.name)
            }

            val imports = importedNames
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { normalize(it) }
                .sortedBy { normalize(it) }

            val present = imports.filter {
                libraryMap.containsKey(normalize(it))
            }

            val missing = imports.filter {
                !libraryMap.containsKey(normalize(it))
            }

            val systemNames = setOf(
                "kernel32.dll",
                "kernelbase.dll",
                "ntdll.dll",
                "user32.dll",
                "gdi32.dll",
                "advapi32.dll",
                "ole32.dll",
                "oleaut32.dll",
                "shell32.dll",
                "shlwapi.dll",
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
                "rpcrt4.dll",
                "d3d11.dll",
                "dxgi.dll",
                "dinput8.dll",
                "xinput1_3.dll",
                "xinput1_4.dll",
                "xinput9_1_0.dll",
                "ucrtbase.dll"
            )

            fun isPossibleSystemLibrary(
                name: String
            ): Boolean {

                val normalized = normalize(name)

                return normalized in systemNames ||
                    normalized.startsWith("api-ms-win-") ||
                    normalized.startsWith("ext-ms-win-")
            }

            val possibleSystem = missing.filter {
                isPossibleSystemLibrary(it)
            }

            val otherMissing = missing.filterNot {
                isPossibleSystemLibrary(it)
            }

            report.appendLine("RESUMO")
            report.appendLine("----------------------------------------")
            report.appendLine(
                "DLLs na pasta: ${sortedLibraries.size}"
            )
            report.appendLine(
                "DLLs importadas distintas: ${imports.size}"
            )
            report.appendLine(
                "Importadas presentes: ${present.size}"
            )
            report.appendLine(
                "Importadas ausentes na pasta: ${missing.size}"
            )
            report.appendLine(
                "Possíveis DLLs do Windows: ${possibleSystem.size}"
            )
            report.appendLine(
                "Outras DLLs ausentes: ${otherMissing.size}"
            )
            report.appendLine()

            report.appendLine("DLLs IMPORTADAS PRESENTES")
            report.appendLine("----------------------------------------")

            if (present.isEmpty()) {
                report.appendLine("Nenhuma.")
            } else {
                present.forEach { name ->

                    val library = libraryMap[
                        normalize(name)
                    ]

                    report.appendLine(
                        "$name | " +
                            "${library?.architecture} | OK"
                    )
                }
            }

            report.appendLine()
            report.appendLine("POSSÍVEIS DLLs DO WINDOWS")
            report.appendLine("----------------------------------------")

            if (possibleSystem.isEmpty()) {
                report.appendLine("Nenhuma.")
            } else {
                possibleSystem.forEach { name ->
                    report.appendLine(
                        "$name | Ausente na pasta"
                    )
                }
            }

            report.appendLine()
            report.appendLine("OUTRAS DLLs AUSENTES")
            report.appendLine("----------------------------------------")

            if (otherMissing.isEmpty()) {
                report.appendLine("Nenhuma.")
            } else {
                otherMissing.forEach { name ->
                    report.appendLine(
                        "$name | Verificar dependência"
                    )
                }
            }

            report.appendLine()
            report.appendLine("TODAS AS DLLs DA PASTA")
            report.appendLine("----------------------------------------")

            if (sortedLibraries.isEmpty()) {
                report.appendLine("Nenhuma DLL encontrada.")
            } else {

                sortedLibraries.forEach { library ->

                    val imported = imports.any {
                        normalize(it) ==
                            normalize(library.name)
                    }

                    val status = if (imported) {
                        "Importada"
                    } else {
                        "Não importada diretamente"
                    }

                    report.appendLine(
                        "${library.name} | " +
                            "${library.architecture} | $status"
                    )
                }
            }

            report.appendLine()
            report.appendLine("OBSERVAÇÕES")
            report.appendLine("----------------------------------------")
            report.appendLine(
                "A ausência de uma DLL na pasta não significa " +
                    "necessariamente que ela esteja faltando."
            )
            report.appendLine(
                "A classificação de DLLs do Windows é indicativa."
            )
            report.appendLine(
                "Esta análise não valida funções exportadas " +
                    "nem garante compatibilidade de execução."
            )
            report.appendLine()
            report.appendLine("RESULTADO: ANÁLISE CONCLUÍDA")

            InspectionResult(
                success = true,
                report = report.toString()
            )

        } catch (e: Exception) {

            report.appendLine()
            report.appendLine("RESULTADO: ERRO")
            report.appendLine(
                e.message ?: e.javaClass.simpleName
            )

            InspectionResult(
                success = false,
                report = report.toString()
            )
        }
    }
}
