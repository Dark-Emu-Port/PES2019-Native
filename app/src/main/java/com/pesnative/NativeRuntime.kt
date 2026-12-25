package com.pesnative

object NativeRuntime {

    enum class RuntimeState {
        NOT_LOADED,
        LOADED,
        ERROR
    }

    data class RuntimeInfo(
        val state: RuntimeState,
        val libraryName: String,
        val architecture: String,
        val message: String
    )

    private const val LIBRARY_NAME = "pesnative"

    private const val MAX_SUM_LIMIT = 100_000_000L

    @Volatile
    private var state = RuntimeState.NOT_LOADED

    @Volatile
    private var errorMessage = ""

    @Volatile
    private var legacyWorkerId = -1

    // ==========================================
    // MÉTODOS NATIVOS DO RUNTIME
    // ==========================================

    private external fun nativeGetInfo(): String
    private external fun nativeTestMemory(): Boolean

    // ==========================================
    // MÉTODOS NATIVOS DE MEMÓRIA
    // ==========================================

    private external fun nativeAllocate(size: Long): Long
    private external fun nativeFree(address: Long): Boolean
    private external fun nativeGetAllocatedBytes(): Long
    private external fun nativeGetAllocationCount(): Int
    private external fun nativeFreeAll(): Int

    // ==========================================
    // MÉTODOS NATIVOS DE MÚLTIPLAS THREADS
    // ==========================================

    private external fun nativeCreateThread(): Int
    private external fun nativeStopThread(id: Int): Boolean
    private external fun nativeStopAllThreads(): Boolean
    private external fun nativeIsThreadRunning(id: Int): Boolean
    private external fun nativeGetThreadIterations(id: Int): Long
    private external fun nativeGetThreadCount(): Int
    private external fun nativeGetTotalThreadIterations(): Long

    // ==========================================
    // MÉTODOS NATIVOS DE TAREFAS
    // ==========================================

    // Compatibilidade com o teste anterior.
    private external fun nativeRequestSumTask(id: Int): Boolean

    // Nova tarefa com limite individual.
    private external fun nativeRequestSumTaskWithLimit(
        id: Int,
        limit: Long
    ): Boolean

    private external fun nativeGetSumTaskResult(id: Int): Long

    // ==========================================
    // INICIALIZAR BIBLIOTECA NATIVA
    // ==========================================

    @Synchronized
    fun initialize(): RuntimeInfo {
        if (state == RuntimeState.LOADED) return getInfo()

        return try {
            System.loadLibrary(LIBRARY_NAME)
            nativeGetInfo()

            state = RuntimeState.LOADED
            errorMessage = ""

            getInfo()
        } catch (e: UnsatisfiedLinkError) {
            state = RuntimeState.ERROR
            errorMessage = e.message ?: "Erro ao carregar biblioteca."
            getInfo()
        } catch (e: SecurityException) {
            state = RuntimeState.ERROR
            errorMessage = e.message ?: "Permissão negada."
            getInfo()
        }
    }

    // ==========================================
    // INFORMAÇÕES DO RUNTIME
    // ==========================================

    fun getInfo(): RuntimeInfo {
        val architecture =
            System.getProperty("os.arch") ?: "Desconhecida"

        return RuntimeInfo(
            state = state,
            libraryName = LIBRARY_NAME,
            architecture = architecture,
            message = when (state) {
                RuntimeState.NOT_LOADED ->
                    "Biblioteca ainda não inicializada."

                RuntimeState.LOADED ->
                    "Biblioteca nativa carregada e JNI funcionando."

                RuntimeState.ERROR ->
                    errorMessage
            }
        )
    }

    fun getNativeInfo(): String {
        if (!isLoaded()) return "Biblioteca nativa não carregada."

        return try {
            nativeGetInfo()
        } catch (e: UnsatisfiedLinkError) {
            "Erro na comunicação JNI: ${e.message}"
        }
    }

    fun testMemory(): Boolean {
        if (!isLoaded()) return false

        return try {
            nativeTestMemory()
        } catch (e: UnsatisfiedLinkError) {
            false
        }
    }

    // ==========================================
    // GERENCIADOR DE MEMÓRIA
    // ==========================================

    fun allocate(size: Long): Long {
        if (!isLoaded() || size <= 0L) return 0L

        return try {
            nativeAllocate(size)
        } catch (e: UnsatisfiedLinkError) {
            0L
        }
    }

    fun free(address: Long): Boolean {
        if (!isLoaded() || address == 0L) return false

        return try {
            nativeFree(address)
        } catch (e: UnsatisfiedLinkError) {
            false
        }
    }

    fun getAllocatedBytes(): Long {
        if (!isLoaded()) return 0L

        return try {
            nativeGetAllocatedBytes()
        } catch (e: UnsatisfiedLinkError) {
            0L
        }
    }

    fun getAllocationCount(): Int {
        if (!isLoaded()) return 0

        return try {
            nativeGetAllocationCount()
        } catch (e: UnsatisfiedLinkError) {
            0
        }
    }

    fun freeAll(): Int {
        if (!isLoaded()) return 0

        return try {
            nativeFreeAll()
        } catch (e: UnsatisfiedLinkError) {
            0
        }
    }

    // ==========================================
    // GERENCIADOR DE MÚLTIPLAS THREADS
    // ==========================================

    fun createNativeThread(): Int {
        if (!isLoaded()) return -1

        return try {
            nativeCreateThread()
        } catch (e: UnsatisfiedLinkError) {
            -1
        }
    }

    fun stopNativeThread(id: Int): Boolean {
        if (!isLoaded() || id <= 0) return false

        return try {
            nativeStopThread(id)
        } catch (e: UnsatisfiedLinkError) {
            false
        }
    }

    fun stopAllNativeThreads(): Boolean {
        if (!isLoaded()) return false

        return try {
            nativeStopAllThreads()
        } catch (e: UnsatisfiedLinkError) {
            false
        }
    }

    fun isNativeThreadRunning(id: Int): Boolean {
        if (!isLoaded() || id <= 0) return false

        return try {
            nativeIsThreadRunning(id)
        } catch (e: UnsatisfiedLinkError) {
            false
        }
    }

    fun getNativeThreadIterations(id: Int): Long {
        if (!isLoaded() || id <= 0) return 0L

        return try {
            nativeGetThreadIterations(id)
        } catch (e: UnsatisfiedLinkError) {
            0L
        }
    }

    fun getNativeThreadCount(): Int {
        if (!isLoaded()) return 0

        return try {
            nativeGetThreadCount()
        } catch (e: UnsatisfiedLinkError) {
            0
        }
    }

    fun getTotalNativeThreadIterations(): Long {
        if (!isLoaded()) return 0L

        return try {
            nativeGetTotalThreadIterations()
        } catch (e: UnsatisfiedLinkError) {
            0L
        }
    }

    // ==========================================
    // TAREFA DE SOMA PADRÃO
    // ==========================================

    fun requestSumTask(id: Int): Boolean {
        if (!isLoaded() || id <= 0) return false

        return try {
            nativeRequestSumTask(id)
        } catch (e: UnsatisfiedLinkError) {
            false
        }
    }

    // ==========================================
    // TAREFA DE SOMA COM LIMITE INDIVIDUAL
    // ==========================================

    fun requestSumTaskWithLimit(
        id: Int,
        limit: Long
    ): Boolean {
        if (!isLoaded() || id <= 0) return false
        if (limit <= 0L || limit > MAX_SUM_LIMIT) return false

        return try {
            nativeRequestSumTaskWithLimit(id, limit)
        } catch (e: UnsatisfiedLinkError) {
            false
        }
    }

    // ==========================================
    // CONSULTAR RESULTADO DA SOMA
    // ==========================================

    // -1: resultado ainda não disponível.
    // -2: ID inválido, thread inexistente ou erro JNI.
    // >= 0: resultado calculado.

    fun getSumTaskResult(id: Int): Long {
        if (!isLoaded() || id <= 0) return -2L

        return try {
            nativeGetSumTaskResult(id)
        } catch (e: UnsatisfiedLinkError) {
            -2L
        }
    }

    // ==========================================
    // COMPATIBILIDADE COM O GERENCIADOR ANTIGO
    // ==========================================

    @Synchronized
    fun startWorker(): Boolean {
        if (!isLoaded() || legacyWorkerId > 0) return false

        val id = createNativeThread()

        if (id <= 0) return false

        legacyWorkerId = id
        return true
    }

    @Synchronized
    fun stopWorker(): Boolean {
        if (!isLoaded()) return false

        val id = legacyWorkerId

        if (id <= 0) return true

        val stopped = stopNativeThread(id)

        if (stopped) {
            legacyWorkerId = -1
        }

        return stopped
    }

    fun isWorkerRunning(): Boolean {
        val id = legacyWorkerId
        return id > 0 && isNativeThreadRunning(id)
    }

    fun getWorkerIterations(): Long {
        val id = legacyWorkerId
        return if (id > 0) getNativeThreadIterations(id) else 0L
    }

    // ==========================================
    // ESTADO DO RUNTIME
    // ==========================================

    fun isLoaded(): Boolean =
        state == RuntimeState.LOADED

    @Synchronized
    fun resetStatus() {
        state = RuntimeState.NOT_LOADED
        errorMessage = ""
        legacyWorkerId = -1
    }
}
