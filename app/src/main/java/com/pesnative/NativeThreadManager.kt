package com.pesnative

object NativeThreadManager {

    enum class ThreadState {
        STOPPED,
        RUNNING,
        ERROR
    }

    data class ThreadInfo(
        val id: Int,
        val state: ThreadState,
        val iterations: Long,
        val message: String
    )

    private const val MAX_THREADS = 8

    @Synchronized
    fun create(): Int {
        if (!NativeRuntime.isLoaded()) return -1

        return try {
            if (getActiveCount() >= MAX_THREADS) return -1
            NativeRuntime.createNativeThread()
        } catch (e: Exception) {
            -1
        }
    }

    fun stop(id: Int): Boolean {
        if (!NativeRuntime.isLoaded() || id <= 0) return false

        return try {
            NativeRuntime.stopNativeThread(id)
        } catch (e: Exception) {
            false
        }
    }

    fun stopAll(): Boolean {
        if (!NativeRuntime.isLoaded()) return false

        return try {
            NativeRuntime.stopAllNativeThreads()
        } catch (e: Exception) {
            false
        }
    }

    fun isRunning(id: Int): Boolean {
        if (!NativeRuntime.isLoaded()) return false

        return try {
            NativeRuntime.isNativeThreadRunning(id)
        } catch (e: Exception) {
            false
        }
    }

    fun getIterations(id: Int): Long {
        if (!NativeRuntime.isLoaded()) return 0L

        return try {
            NativeRuntime.getNativeThreadIterations(id)
        } catch (e: Exception) {
            0L
        }
    }

    fun getActiveCount(): Int {
        if (!NativeRuntime.isLoaded()) return 0

        return try {
            NativeRuntime.getNativeThreadCount()
        } catch (e: Exception) {
            0
        }
    }

    fun getTotalIterations(): Long {
        if (!NativeRuntime.isLoaded()) return 0L

        return try {
            NativeRuntime.getTotalNativeThreadIterations()
        } catch (e: Exception) {
            0L
        }
    }

    fun getInfo(id: Int): ThreadInfo {
        if (!NativeRuntime.isLoaded()) {
            return ThreadInfo(
                id,
                ThreadState.ERROR,
                0L,
                "Runtime nativo não carregado."
            )
        }

        return try {
            val running = isRunning(id)
            val iterations = getIterations(id)

            ThreadInfo(
                id = id,
                state = if (running) {
                    ThreadState.RUNNING
                } else {
                    ThreadState.STOPPED
                },
                iterations = iterations,
                message = if (running) {
                    "Thread nativa em execução."
                } else {
                    "Thread parada ou inexistente."
                }
            )
        } catch (e: Exception) {
            ThreadInfo(
                id,
                ThreadState.ERROR,
                0L,
                e.message ?: "Erro ao consultar thread."
            )
        }
    }

    // Compatibilidade com a interface antiga.

    @Synchronized
    fun start(): Boolean {
        return NativeRuntime.startWorker()
    }

    @Synchronized
    fun stop(): Boolean {
        return NativeRuntime.stopWorker()
    }

    fun isRunning(): Boolean {
        return getActiveCount() > 0
    }

    fun getIterations(): Long {
        return getTotalIterations()
    }
}
