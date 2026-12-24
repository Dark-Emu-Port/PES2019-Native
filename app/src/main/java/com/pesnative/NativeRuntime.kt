package com.pesnative

/**
 * Preparação da camada de comunicação com código nativo.
 *
 * Esta classe não executa o PES 2019.
 * A biblioteca JNI será desenvolvida nas próximas etapas.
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
     * Tenta carregar a biblioteca nativa.
     *
     * Enquanto libpesnative.so não existir,
     * o estado permanecerá NOT_LOADED.
     */
    @Synchronized
    fun initialize(): RuntimeInfo {
        if (state == RuntimeState.LOADED) {
            return getInfo()
        }

        return try {
            System.loadLibrary(LIBRARY_NAME)

            state = RuntimeState.LOADED
            errorMessage = ""

            getInfo()
        } catch (e: UnsatisfiedLinkError) {
            state = RuntimeState.ERROR
            errorMessage = e.message ?: "Biblioteca nativa não encontrada."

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
                    "Biblioteca nativa carregada."

                RuntimeState.ERROR ->
                    errorMessage
            }
        )
    }

    fun isLoaded(): Boolean =
        state == RuntimeState.LOADED

    /**
     * Reinicia apenas o estado lógico.
     * Não descarrega bibliotecas já carregadas pela JVM.
     */
    @Synchronized
    fun resetStatus() {
        state = RuntimeState.NOT_LOADED
        errorMessage = ""
    }
}
