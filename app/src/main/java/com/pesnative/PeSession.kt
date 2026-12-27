package com.pesnative

import android.content.Context
import android.net.Uri

object PeSession {
    private external fun nativeOpen(fd: Int): String
    private external fun nativeStatus(): String
    private external fun nativeClose()

    fun open(context: Context, uri: Uri): String {
        val runtime = NativeRuntime.initialize()
        if (runtime.state != NativeRuntime.RuntimeState.LOADED) return runtime.message
        return try {
            val fd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: return "Não foi possível abrir o arquivo."
            fd.use { nativeOpen(it.fd) }
        } catch (e: Exception) {
            "Erro: ${e.message}"
        }
    }
    fun status(): String = nativeStatus()
    fun close() = nativeClose()
}
