package com.pesnative

/**
 * Comunicação entre Kotlin e a biblioteca nativa PES2019.
 *
 * Esta camada permite testar a biblioteca ARM64.
 * Ainda não executa o PES 2019.
 */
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

    /**
     * Métodos JNI implementados em native-lib.cpp.
     */
    private external fun nativeGetInfo(): String

    private external fun nativeTestMemory(): Boolean

    /**
     * Carrega a biblioteca e verifica a comunicação JNI.
     */
    @Synchronized
    fun initialize(): RuntimeInfo {
        if (state == RuntimeState.LOADED) {
            return getInfo()
        }

        return try {
            System.loadLibrary(LIBRARY_NAME)

            // Verifica se a comunicação JNI funciona.
            nativeGetInfo()

            state = RuntimeState.LOADED
            errorMessage = ""

            getInfo()

        } catch (e: UnsatisfiedLinkError) {
            state = RuntimeState.ERROR
            errorMessage =
                e.message ?: "Erro ao carregar a biblioteca nativa."

            getInfo()

        } catch (e: SecurityException) {
            state = RuntimeState.ERROR
            errorMessage =
                e.message ?: "Permissão negada."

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

    /**
     * Retorna informações da biblioteca C++.
     */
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

    /**
     * Testa malloc, calloc, realloc e free.
     */
    fun testMemory(): Boolean {
        if (!isLoaded()) {
            return false
        }

        return try {
            nativeTestMemory()
        } catch (e: UnsatisfiedLinkError) {
            false
        }
    }

    fun isLoaded(): Boolean =
        state == RuntimeState.LOADED

    /**
     * Reinicia somente o estado lógico.
     * Não descarrega bibliotecas da JVM.
     */
    @Synchronized
    fun resetStatus() {
        state = RuntimeState.NOT_LOADED
        errorMessage = ""
    }
}
