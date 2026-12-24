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

    @Volatile
    private var state = RuntimeState.NOT_LOADED

    @Volatile
    private var errorMessage = ""

    private external fun nativeGetInfo(): String
    private external fun nativeTestMemory(): Boolean

    private external fun nativeAllocate(size: Long): Long
    private external fun nativeFree(address: Long): Boolean
    private external fun nativeGetAllocatedBytes(): Long
    private external fun nativeGetAllocationCount(): Int
    private external fun nativeFreeAll(): Int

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
        if (!isLoaded()) {
            return "Biblioteca nativa não carregada."
        }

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

    // ======================================
    // GERENCIADOR DE MEMÓRIA NATIVA
    // ======================================

    fun allocate(size: Long): Long {
        if (!isLoaded()) return 0L
        if (size <= 0L) return 0L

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

    fun isLoaded(): Boolean =
        state == RuntimeState.LOADED

    @Synchronized
    fun resetStatus() {
        state = RuntimeState.NOT_LOADED
        errorMessage = ""
    }
}
