package com.pesnative

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document

object GameFolderInspector {

    data class Entry(
        val name: String,
        val isDirectory: Boolean
    )

    data class Result(
        val entries: List<Entry>,
        val executables: List<String>,
        val error: String? = null
    )

    fun inspect(context: Context, treeUri: Uri): Result {
        val entries = mutableListOf<Entry>()

        return try {
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri =
                DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri,
                    rootId
                )

            val projection = arrayOf(
                Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_MIME_TYPE
            )

            val cursor = context.contentResolver.query(
                childrenUri,
                projection,
                null,
                null,
                null
            ) ?: return Result(
                emptyList(),
                emptyList(),
                "O Android não retornou o conteúdo da pasta."
            )

            cursor.use {
                val nameIndex = it.getColumnIndexOrThrow(
                    Document.COLUMN_DISPLAY_NAME
                )
                val mimeIndex = it.getColumnIndexOrThrow(
                    Document.COLUMN_MIME_TYPE
                )

                while (it.moveToNext()) {
                    val name = it.getString(nameIndex) ?: continue
                    val mime = it.getString(mimeIndex)

                    entries.add(
                        Entry(
                            name = name,
                            isDirectory =
                                mime == Document.MIME_TYPE_DIR
                        )
                    )
                }
            }

            val executables = entries
                .filter {
                    !it.isDirectory &&
                        it.name.endsWith(".exe", ignoreCase = true)
                }
                .map { it.name }

            Result(
                entries = entries.sortedBy { it.name.lowercase() },
                executables = executables
            )
        } catch (e: Exception) {
            Result(
                entries = emptyList(),
                executables = emptyList(),
                error = e.message ?: "Não foi possível ler a pasta."
            )
        }
    }
}
