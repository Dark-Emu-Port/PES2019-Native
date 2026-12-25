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

    // ==========================================
    // INICIALIZAÇÃO DO RUNTIME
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

        val architecture =
            System.getProperty("os.arch") ?: "Desconhecida"

        return RuntimeInfo(
            state = state,
            libraryName = LIBRARY_NAME,
            architecture = architecture,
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

        message =
            "Biblioteca nativa ainda não carregada."
    }

    // ==========================================
    // DIAGNÓSTICO NATIVO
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

        if (!isLoaded()) {
            return false
        }

        return nativeTestMemory()
    }

    // ==========================================
    // GERENCIADOR DE MEMÓRIA NATIVA
    // ==========================================

    private external fun nativeAllocate(
        size: Long
    ): Long

    private external fun nativeFree(
        address: Long
    ): Boolean

    private external fun nativeGetAllocatedBytes(): Long

    private external fun nativeGetAllocationCount(): Int

    private external fun nativeFreeAll(): Int

    fun allocate(size: Long): Long {

        if (!isLoaded()) {
            return 0L
        }

        return nativeAllocate(size)
    }

    fun free(address: Long): Boolean {

        if (!isLoaded()) {
            return false
        }

        return nativeFree(address)
    }

    fun getAllocatedBytes(): Long {

        if (!isLoaded()) {
            return 0L
        }

        return nativeGetAllocatedBytes()
    }

    fun getAllocationCount(): Int {

        if (!isLoaded()) {
            return 0
        }

        return nativeGetAllocationCount()
    }

    fun freeAll(): Int {

        if (!isLoaded()) {
            return 0
        }

        return nativeFreeAll()
    }

    // ==========================================
    // GERENCIADOR DE THREADS NATIVAS
    // ==========================================

    private external fun nativeCreateThread(): Int

    private external fun nativeStopThread(
        id: Int
    ): Boolean

    private external fun nativeStopAllThreads(): Boolean

    private external fun nativeIsThreadRunning(
        id: Int
    ): Boolean

    private external fun nativeGetThreadIterations(
        id: Int
    ): Long

    private external fun nativeGetThreadCount(): Int

    private external fun nativeGetTotalThreadIterations(): Long

    fun createNativeThread(): Int {

        if (!isLoaded()) {
            return -1
        }

        return nativeCreateThread()
    }

    fun stopNativeThread(id: Int): Boolean {

        if (!isLoaded() || id <= 0) {
            return false
        }

        return nativeStopThread(id)
    }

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

        if (!isLoaded() || id <= 0) {
            return false
        }

        return nativeIsThreadRunning(id)
    }

    fun getNativeThreadIterations(id: Int): Long {

        if (!isLoaded() || id <= 0) {
            return 0L
        }

        return nativeGetThreadIterations(id)
    }

    fun getNativeThreadCount(): Int {

        if (!isLoaded()) {
            return 0
        }

        return nativeGetThreadCount()
    }

    fun getTotalNativeThreadIterations(): Long {

        if (!isLoaded()) {
            return 0L
        }

        return nativeGetTotalThreadIterations()
    }

    // ==========================================
    // COMPATIBILIDADE COM WORKER ANTERIOR
    // ==========================================

    @Synchronized
    fun startWorker(): Boolean {

        if (!isLoaded()) {
            return false
        }

        if (workerId > 0 &&
            isNativeThreadRunning(workerId)) {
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

        if (workerId <= 0) {
            return 0L
        }

        return getNativeThreadIterations(workerId)
    }

    // ==========================================
    // TAREFAS INDIVIDUAIS DE SOMA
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

        if (!isLoaded() || id <= 0) {
            return false
        }

        return nativeRequestSumTask(id)
    }

    fun requestSumTaskWithLimit(
        id: Int,
        limit: Long
    ): Boolean {

        if (!isLoaded() || id <= 0) {
            return false
        }

        return nativeRequestSumTaskWithLimit(id, limit)
    }

    fun getSumTaskResult(id: Int): Long {

        if (!isLoaded() || id <= 0) {
            return -2L
        }

        return nativeGetSumTaskResult(id)
    }

    // ==========================================
    // NOVO: FILA DE TAREFAS NATIVAS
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

    // ==========================================
    // ADICIONAR TAREFA À FILA
    // ==========================================

    fun enqueueSumTask(limit: Long): Int {

        if (!isLoaded()) {
            return -1
        }

        return nativeEnqueueSumTask(limit)
    }

    // ==========================================
    // CONSULTAR ESTADO DA TAREFA
    // ==========================================

    fun getTaskState(id: Int): Int {

        if (!isLoaded() || id <= 0) {
            return TASK_NOT_FOUND
        }

        return nativeGetTaskState(id)
    }

    fun getTaskStateName(id: Int): String {

        return when (getTaskState(id)) {

            TASK_PENDING -> "PENDENTE"

            TASK_RUNNING -> "EXECUTANDO"

            TASK_COMPLETED -> "CONCLUÍDA"

            TASK_CANCELLED -> "CANCELADA"

            else -> "NÃO ENCONTRADA"
        }
    }

    // ==========================================
    // CONSULTAR RESULTADO DA TAREFA
    // ==========================================

    fun getTaskResult(id: Int): Long {

        if (!isLoaded() || id <= 0) {
            return -2L
        }

        return nativeGetTaskResult(id)
    }

    // ==========================================
    // CONTAGEM DE TAREFAS
    // ==========================================

    fun getTaskCount(): Int {

        if (!isLoaded()) {
            return 0
        }

        return nativeGetTaskCount()
    }

    fun getPendingTaskCount(): Int {

        if (!isLoaded()) {
            return 0
        }

        return nativeGetPendingTaskCount()
    }

    // ==========================================
    // LIMPAR TAREFAS FINALIZADAS
    // ==========================================

    fun clearFinishedTasks(): Int {

        if (!isLoaded()) {
            return 0
        }

        return nativeClearFinishedTasks()
    }
}
