package com.pesnative

object NativeRuntime {

    // ==========================================
    // ESTADO DO RUNTIME
    // ==========================================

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

    @Volatile
    private var state = RuntimeState.NOT_LOADED

    @Volatile
    private var message =
        "Biblioteca nativa ainda não carregada."

    private var workerId = -1

    // ==========================================
    // ESTADOS DAS TAREFAS
    // ==========================================

    const val TASK_NOT_FOUND = -1
    const val TASK_PENDING = 0
    const val TASK_RUNNING = 1
    const val TASK_COMPLETED = 2
    const val TASK_CANCELLED = 3
    const val TASK_PAUSED = 4

    // ==========================================
    // INICIALIZAÇÃO
    // ==========================================

    @Synchronized
    fun initialize(): RuntimeInfo {
        if (state == RuntimeState.LOADED) {
            return getInfo()
        }

        try {
            System.loadLibrary(LIBRARY_NAME)
            state = RuntimeState.LOADED
            message =
                "Biblioteca nativa carregada e JNI funcionando."
        } catch (e: UnsatisfiedLinkError) {
            state = RuntimeState.ERROR
            message =
                "Erro ao carregar biblioteca nativa: " +
                    (e.message ?: "Erro desconhecido")
        } catch (e: SecurityException) {
            state = RuntimeState.ERROR
            message =
                "Acesso à biblioteca nativa negado: " +
                    (e.message ?: "Erro desconhecido")
        }

        return getInfo()
    }

    fun getInfo(): RuntimeInfo {
        return RuntimeInfo(
            state = state,
            libraryName = LIBRARY_NAME,
            architecture =
                System.getProperty("os.arch") ?: "Desconhecida",
            message = message
        )
    }

    fun isLoaded(): Boolean {
        return state == RuntimeState.LOADED
    }

    @Synchronized
    fun resetStatus() {
        if (isLoaded()) {
            stopAllNativeThreads()
            clearFinishedTasks()
            freeAll()
        }

        workerId = -1
        state = RuntimeState.NOT_LOADED
        message = "Biblioteca nativa ainda não carregada."
    }

    // ==========================================
    // DIAGNÓSTICO
    // ==========================================

    private external fun nativeGetInfo(): String

    private external fun nativeTestMemory(): Boolean

    fun getNativeInfo(): String {
        if (!isLoaded()) {
            return "Biblioteca nativa não carregada."
        }

        return nativeGetInfo()
    }

    fun testMemory(): Boolean {
        return isLoaded() && nativeTestMemory()
    }

    // ==========================================
    // MEMÓRIA NATIVA
    // ==========================================

    private external fun nativeAllocate(size: Long): Long

    private external fun nativeFree(address: Long): Boolean

    private external fun nativeGetAllocatedBytes(): Long

    private external fun nativeGetAllocationCount(): Int

    private external fun nativeFreeAll(): Int

    fun allocate(size: Long): Long {
        return if (isLoaded()) {
            nativeAllocate(size)
        } else {
            0L
        }
    }

    fun free(address: Long): Boolean {
        return isLoaded() && nativeFree(address)
    }

    fun getAllocatedBytes(): Long {
        return if (isLoaded()) {
            nativeGetAllocatedBytes()
        } else {
            0L
        }
    }

    fun getAllocationCount(): Int {
        return if (isLoaded()) {
            nativeGetAllocationCount()
        } else {
            0
        }
    }

    fun freeAll(): Int {
        return if (isLoaded()) {
            nativeFreeAll()
        } else {
            0
        }
    }

    // ==========================================
    // THREADS NATIVAS
    // ==========================================

    private external fun nativeCreateThread(): Int

    private external fun nativeStopThread(id: Int): Boolean

    private external fun nativeStopAllThreads(): Boolean

    private external fun nativeIsThreadRunning(id: Int): Boolean

    private external fun nativeGetThreadIterations(id: Int): Long

    private external fun nativeGetThreadCount(): Int

    private external fun nativeGetTotalThreadIterations(): Long

    fun createNativeThread(): Int {
        return if (isLoaded()) {
            nativeCreateThread()
        } else {
            -1
        }
    }

    fun stopNativeThread(id: Int): Boolean {
        return isLoaded() &&
            id > 0 &&
            nativeStopThread(id)
    }

    // A chamada aguarda o encerramento das threads.
    // Execute fora da thread principal do Android.

    @Synchronized
    fun stopAllNativeThreads(): Boolean {
        if (!isLoaded()) {
            return false
        }

        val stopped = nativeStopAllThreads()

        if (stopped) {
            workerId = -1
        }

        return stopped
    }

    fun isNativeThreadRunning(id: Int): Boolean {
        return isLoaded() &&
            id > 0 &&
            nativeIsThreadRunning(id)
    }

    fun getNativeThreadIterations(id: Int): Long {
        return if (isLoaded() && id > 0) {
            nativeGetThreadIterations(id)
        } else {
            0L
        }
    }

    fun getNativeThreadCount(): Int {
        return if (isLoaded()) {
            nativeGetThreadCount()
        } else {
            0
        }
    }

    fun getTotalNativeThreadIterations(): Long {
        return if (isLoaded()) {
            nativeGetTotalThreadIterations()
        } else {
            0L
        }
    }

    // ==========================================
    // COMPATIBILIDADE COM WORKER ANTERIOR
    // ==========================================

    @Synchronized
    fun startWorker(): Boolean {
        if (!isLoaded()) {
            return false
        }

        if (workerId > 0 && isNativeThreadRunning(workerId)) {
            return true
        }

        workerId = createNativeThread()

        return workerId > 0
    }

    @Synchronized
    fun stopWorker(): Boolean {
        if (!isLoaded() || workerId <= 0) {
            return false
        }

        val stopped = stopNativeThread(workerId)

        if (stopped) {
            workerId = -1
        }

        return stopped
    }

    @Synchronized
    fun isWorkerRunning(): Boolean {
        return workerId > 0 &&
            isNativeThreadRunning(workerId)
    }

    @Synchronized
    fun getWorkerIterations(): Long {
        return getNativeThreadIterations(workerId)
    }

    // ==========================================
    // TAREFAS INDIVIDUAIS
    // ==========================================

    private external fun nativeRequestSumTask(
        id: Int
    ): Boolean

    private external fun nativeRequestSumTaskWithLimit(
        id: Int,
        limit: Long
    ): Boolean

    private external fun nativeGetSumTaskResult(
        id: Int
    ): Long

    fun requestSumTask(id: Int): Boolean {
        return isLoaded() &&
            id > 0 &&
            nativeRequestSumTask(id)
    }

    fun requestSumTaskWithLimit(
        id: Int,
        limit: Long
    ): Boolean {
        return isLoaded() &&
            id > 0 &&
            nativeRequestSumTaskWithLimit(id, limit)
    }

    fun getSumTaskResult(id: Int): Long {
        return if (isLoaded() && id > 0) {
            nativeGetSumTaskResult(id)
        } else {
            -2L
        }
    }

    // ==========================================
    // FILA DE TAREFAS NATIVAS
    // ==========================================

    private external fun nativeEnqueueSumTask(
        limit: Long
    ): Int

    private external fun nativeGetTaskState(
        id: Int
    ): Int

    private external fun nativeGetTaskResult(
        id: Int
    ): Long

    private external fun nativeGetTaskCount(): Int

    private external fun nativeGetPendingTaskCount(): Int

    private external fun nativeClearFinishedTasks(): Int

    fun enqueueSumTask(limit: Long): Int {
        return if (isLoaded()) {
            nativeEnqueueSumTask(limit)
        } else {
            -1
        }
    }

    fun getTaskState(id: Int): Int {
        return if (isLoaded() && id > 0) {
            nativeGetTaskState(id)
        } else {
            TASK_NOT_FOUND
        }
    }

    fun getTaskStateName(id: Int): String {
        return when (getTaskState(id)) {
            TASK_PENDING -> "PENDENTE"
            TASK_RUNNING -> "EXECUTANDO"
            TASK_COMPLETED -> "CONCLUÍDA"
            TASK_CANCELLED -> "CANCELADA"
            TASK_PAUSED -> "PAUSADA"
            else -> "NÃO ENCONTRADA"
        }
    }

    fun getTaskResult(id: Int): Long {
        return if (isLoaded() && id > 0) {
            nativeGetTaskResult(id)
        } else {
            -2L
        }
    }

    fun getTaskCount(): Int {
        return if (isLoaded()) {
            nativeGetTaskCount()
        } else {
            0
        }
    }

    fun getPendingTaskCount(): Int {
        return if (isLoaded()) {
            nativeGetPendingTaskCount()
        } else {
            0
        }
    }

    fun clearFinishedTasks(): Int {
        return if (isLoaded()) {
            nativeClearFinishedTasks()
        } else {
            0
        }
    }

    // ==========================================
    // PAUSA E RETOMADA DE TAREFAS
    // ==========================================

    private external fun nativePauseTask(
        id: Int
    ): Boolean

    private external fun nativeResumeTask(
        id: Int
    ): Boolean

    private external fun nativeGetTaskProgress(
        id: Int
    ): Long

    fun pauseTask(id: Int): Boolean {
        return isLoaded() &&
            id > 0 &&
            nativePauseTask(id)
    }

    fun resumeTask(id: Int): Boolean {
        return isLoaded() &&
            id > 0 &&
            nativeResumeTask(id)
    }

    fun getTaskProgress(id: Int): Long {
        return if (isLoaded() && id > 0) {
            nativeGetTaskProgress(id)
        } else {
            -1L
        }
    }
}
