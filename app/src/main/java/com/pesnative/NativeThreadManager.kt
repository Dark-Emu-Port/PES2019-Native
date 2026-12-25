package com.pesnative

object NativeThreadManager {

    enum class ThreadState {
        STOPPED,
        RUNNING,
        ERROR
    }

    data class ThreadInfo(
        val state: ThreadState,
        val iterations: Long,
        val message: String
    )

    @Synchronized
    fun start(): Boolean {
        if (!NativeRuntime.isLoaded()) {
            return false
        }

        return try {
            NativeRuntime.startWorker()
        } catch (e: Exception) {
            false
        }
    }

    @Synchronized
    fun stop(): Boolean {
        if (!NativeRuntime.isLoaded()) {
            return false
        }

        return try {
            NativeRuntime.stopWorker()
        } catch (e: Exception) {
            false
        }
    }

    fun isRunning(): Boolean {
        return try {
            NativeRuntime.isWorkerRunning()
        } catch (e: Exception) {
            false
        }
    }

    fun getIterations(): Long {
        return try {
            NativeRuntime.getWorkerIterations()
        } catch (e: Exception) {
            0L
        }
    }

    fun getInfo(): ThreadInfo {
        if (!NativeRuntime.isLoaded()) {
            return ThreadInfo(
                state = ThreadState.ERROR,
                iterations = 0L,
                message = "Runtime nativo não carregado."
            )
        }

        return try {
            val running = isRunning()
            val iterations = getIterations()

            ThreadInfo(
                state = if (running) {
                    ThreadState.RUNNING
                } else {
                    ThreadState.STOPPED
                },
                iterations = iterations,
                message = if (running) {
                    "Thread nativa em execução."
                } else {
                    "Thread nativa parada."
                }
            )

        } catch (e: Exception) {
            ThreadInfo(
                state = ThreadState.ERROR,
                iterations = 0L,
                message = e.message ?: "Erro ao consultar thread."
            )
        }
    }
}
