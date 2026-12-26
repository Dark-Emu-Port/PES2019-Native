package com.pesnative

import android.content.Context
import android.net.Uri

object PeLoader {

    private external fun nativeTest(input: ByteArray): String
    private external fun nativeTestFd(fd: Int): String

    fun test(input: ByteArray): String {
        val runtime = NativeRuntime.initialize()

        if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
            return runtime.message
        }

        return nativeTest(input)
    }

    fun testFile(context: Context, uri: Uri): String {
        val runtime = NativeRuntime.initialize()

        if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
            return runtime.message
        }

        return try {
            val descriptor = context.contentResolver
                .openFileDescriptor(uri, "r")
                ?: return "ERRO: não foi possível abrir o arquivo."

            descriptor.use {
                nativeTestFd(it.fd)
            }
        } catch (e: Exception) {
            "RESULTADO: NÃO CARREGADO\n" +
                (e.message ?: "Falha ao abrir o arquivo.")
        }
    }
}
