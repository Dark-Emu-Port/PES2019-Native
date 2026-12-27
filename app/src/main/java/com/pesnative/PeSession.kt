package com.pesnative

import android.content.Context
import android.net.Uri

object PeSession {

    private external fun nativeOpen(fd: Int): String
    private external fun nativeStatus(): String
    private external fun nativeClose()

    private external fun nativeUcrtNames(): Array<String>

    fun open(context: Context, uri: Uri): String {
        val runtime = NativeRuntime.initialize()

        if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
            return runtime.message
        }

        return try {
            val fd = context.contentResolver
                .openFileDescriptor(uri, "r")
                ?: return "Não foi possível abrir o arquivo."

            val report = fd.use {
                nativeOpen(it.fd)
            }

            if (report.startsWith("ERRO:")) {
                return report
            }

            val names = nativeUcrtNames()

            names.forEach { name ->
                UcrtBaseRegistry.identify(name)
            }

            val functions = names.mapNotNull {
                UcrtBaseRegistry.find(it)
            }

            val counts = functions.groupingBy {
                it.status
            }.eachCount()

            buildString {
                append(report)
                append("\n\nREGISTRO UCRT DA SESSÃO\n")
                append("========================================\n")
                append("Símbolos únicos por nome: ${names.size}\n")

                for (status in UcrtFunctionStatus.values()) {
                    append("${status.name}: ${counts[status] ?: 0}\n")
                }

                append("\nFUNÇÕES POR PRIORIDADE\n")

                for (priority in UcrtFunctionPriority.values()) {
                    val count = functions.count {
                        it.priority == priority
                    }
                    append("${priority.name}: $count\n")
                }

                append("\nFUNÇÕES CRÍTICAS\n")

                functions.filter {
                    it.priority == UcrtFunctionPriority.CRITICAL
                }.forEach {
                    append("${it.name} | ${it.status}\n")
                }
            }
        } catch (e: Exception) {
            "Erro: ${e.message}"
        }
    }

    fun status(): String {
        return nativeStatus()
    }

    fun close() {
        nativeClose()
    }
}
