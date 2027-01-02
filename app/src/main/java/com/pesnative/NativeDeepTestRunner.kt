package com.pesnative

/**
 * Executa microtestes aprofundados do runtime nativo.
 * Não adiciona botão à interface: a integração visual fica para depois
 * da conclusão e validação de todos os módulos.
 */
object NativeDeepTestRunner {

    private external fun nativeDeepTestSuiteReport(): String

    fun run(): String {
        val runtime = NativeRuntime.initialize()
        if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
            return "RESULTADO: BLOQUEADO\n${runtime.message}"
        }

        return try {
            nativeDeepTestSuiteReport()
        } catch (error: UnsatisfiedLinkError) {
            "RESULTADO: BLOQUEADO\nJNI da bateria de microtestes indisponível: ${error.message}"
        } catch (error: Exception) {
            "RESULTADO: REPROVADO\nFalha ao executar a bateria: ${error.message}"
        }
    }
}
