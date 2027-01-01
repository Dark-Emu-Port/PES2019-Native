package com.pesnative

object NativeRuntime {

    // ==================================================
    // ESTADOS DAS TAREFAS NATIVAS
    // ==================================================

    const val TASK_NOT_FOUND = -1
    const val TASK_PENDING = 0
    const val TASK_RUNNING = 1
    const val TASK_COMPLETED = 2
    const val TASK_CANCELLED = 3
    const val TASK_PAUSED = 4

    // ==================================================
    // ESTADO DO RUNTIME
    // ==================================================

    enum class RuntimeState {
        UNINITIALIZED,
        LOADED,
        ERROR
    }

    data class RuntimeInfo(
        val state: RuntimeState,
        val message: String,
        val nativeInfo: String = "",
        val libraryName: String = "pesnative",
        val architecture: String =
            System.getProperty("os.arch") ?: "desconhecida"
    )

    private const val LIBRARY_NAME = "pesnative"

    @Volatile
    private var runtimeState = RuntimeState.UNINITIALIZED

    @Volatile
    private var errorMessage = ""

    @Volatile
    private var nativeInfo = ""

    @Volatile
    private var legacyWorkerId = -1

    // ==================================================
    // JNI: DIAGNÓSTICO E INICIALIZAÇÃO
    // ==================================================

    private external fun nativeGetInfo(): String
    private external fun nativeTestMemory(): Boolean

    // ==================================================
    // JNI: TESTES DE MEMÓRIA
    // ==================================================

    private external fun nativeMemoryRuntimeReport(): String
    private external fun nativeMemoryLeakReport(): String
    private external fun nativeRuntimeStabilityReport(): String

    // ==================================================
    // JNI: TESTES DAS FUNÇÕES UCRT
    // ==================================================

    private external fun nativeUcrtMemoryFunctionsReport(): String
    private external fun nativeUcrtStringFunctionsReport(): String

    private external fun nativeUcrtStdioFunctionsReport(
        cacheDirectory: String
    ): String

    private external fun nativeUcrtMathFunctionsReport(): String
    private external fun nativeUcrtTimeFunctionsReport(): String
    private external fun nativeUcrtCtypeFunctionsReport(): String
    private external fun nativeUcrtWctypeFunctionsReport(): String

    private external fun nativeUcrtWcharFunctionsReport(): String
    private external fun nativeUcrtWcharConvertFunctionsReport(): String
    private external fun nativeUcrtMultibyteFunctionsReport(): String
    private external fun nativeUcrtLocaleFunctionsReport(): String
    private external fun nativeUcrtEnvironmentFunctionsReport(): String
    private external fun nativeUcrtProcessFunctionsReport(): String
    private external fun nativeUcrtThreadsFunctionsReport(): String

    // ==================================================
    // JNI: HEAP UCRT
    // ==================================================

    private external fun nativeUcrtHeapFunctionsReport(): String

    // ==================================================
    // JNI: FILESYSTEM UCRT
    // ==================================================

    private external fun nativeUcrtFilesystemFunctionsReport(
        cacheDirectory: String
    ): String

    // ==================================================
    // JNI: ERROR UCRT
    // ==================================================

    private external fun nativeUcrtErrorFunctionsReport(): String

    // ==================================================
    // JNI: SIGNAL UCRT
    // ==================================================

    private external fun nativeUcrtSignalFunctionsReport(): String

    // ==================================================
    // JNI: SEARCH / SORT UCRT
    // ==================================================

    private external fun nativeUcrtSearchSortFunctionsReport(): String

    // ==================================================
    // JNI: CONIO UCRT
    // ==================================================

    private external fun nativeUcrtConioFunctionsReport(): String

    // ==================================================
    // JNI: RUNTIME UCRT
    // ==================================================

    private external fun nativeUcrtRuntimeFunctionsReport(): String

    // ==================================================
    // JNI: COMPATIBILIDADE WINDOWS E TRADUTOR
    // ==================================================

    private external fun nativeWindowsMemoryReport(): String
    private external fun nativeTranslatorReport(): String

    // ==================================================
    // JNI: GERENCIADOR DE MEMÓRIA
    // ==================================================

    private external fun nativeAllocate(requestedSize: Long): Long
    private external fun nativeFree(address: Long): Boolean
    private external fun nativeGetAllocatedBytes(): Long
    private external fun nativeGetAllocationCount(): Int
    private external fun nativeFreeAll(): Int

    private external fun nativeFillMemoryPattern(
        address: Long,
        requestedSize: Long,
        seed: Int
    ): Boolean

    private external fun nativeVerifyMemoryPattern(
        address: Long,
        requestedSize: Long,
        seed: Int
    ): Boolean

    // ==================================================
    // JNI: THREADS E WORKERS
    // ==================================================

    private external fun nativeCreateThread(): Int
    private external fun nativeStopThread(id: Int): Boolean
    private external fun nativeStopAllThreads(): Boolean
    private external fun nativeIsThreadRunning(id: Int): Boolean
    private external fun nativeGetThreadIterations(id: Int): Long
    private external fun nativeGetThreadCount(): Int
    private external fun nativeGetTotalThreadIterations(): Long

    // ==================================================
    // JNI: SOMA INDIVIDUAL
    // ==================================================

    private external fun nativeRequestSumTask(id: Int): Boolean

    private external fun nativeRequestSumTaskWithLimit(
        id: Int,
        limit: Long
    ): Boolean

    private external fun nativeGetSumTaskResult(id: Int): Long

    // ==================================================
    // JNI: FILA DE TAREFAS
    // ==================================================

    private external fun nativeEnqueueSumTask(limit: Long): Int
    private external fun nativeGetTaskState(id: Int): Int
    private external fun nativeGetTaskResult(id: Int): Long
    private external fun nativeGetTaskCount(): Int
    private external fun nativeGetPendingTaskCount(): Int
    private external fun nativeClearFinishedTasks(): Int

    // ==================================================
    // JNI: PAUSA, RETOMADA E PROGRESSO
    // ==================================================

    private external fun nativePauseTask(id: Int): Boolean
    private external fun nativeResumeTask(id: Int): Boolean
    private external fun nativeGetTaskProgress(id: Int): Long

    // ==================================================
    // INICIALIZAÇÃO
    // ==================================================

    @Synchronized
    fun initialize(): RuntimeInfo {

        if (runtimeState == RuntimeState.LOADED) {
            return RuntimeInfo(
                state = runtimeState,
                message = "Runtime nativo carregado.",
                nativeInfo = nativeInfo,
                libraryName = LIBRARY_NAME
            )
        }

        return try {

            System.loadLibrary(LIBRARY_NAME)

            nativeInfo = nativeGetInfo()

            runtimeState = RuntimeState.LOADED
            errorMessage = ""

            RuntimeInfo(
                state = RuntimeState.LOADED,
                message = "Biblioteca nativa carregada e JNI funcionando.",
                nativeInfo = nativeInfo,
                libraryName = LIBRARY_NAME
            )

        } catch (e: UnsatisfiedLinkError) {

            runtimeState = RuntimeState.ERROR
            nativeInfo = ""
            errorMessage =
                "Erro ao carregar biblioteca nativa: ${e.message}"

            RuntimeInfo(
                state = RuntimeState.ERROR,
                message = errorMessage,
                libraryName = LIBRARY_NAME
            )

        } catch (e: SecurityException) {

            runtimeState = RuntimeState.ERROR
            nativeInfo = ""
            errorMessage =
                "Permissão negada ao carregar biblioteca: ${e.message}"

            RuntimeInfo(
                state = RuntimeState.ERROR,
                message = errorMessage,
                libraryName = LIBRARY_NAME
            )

        } catch (e: Exception) {

            runtimeState = RuntimeState.ERROR
            nativeInfo = ""
            errorMessage =
                "Falha na inicialização do runtime: ${e.message}"

            RuntimeInfo(
                state = RuntimeState.ERROR,
                message = errorMessage,
                libraryName = LIBRARY_NAME
            )
        }
    }

    // ==================================================
    // INFORMAÇÕES DO RUNTIME
    // ==================================================

    fun getInfo(): RuntimeInfo = initialize()

    fun getNativeInfo(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {
            nativeGetInfo()
        } catch (e: UnsatisfiedLinkError) {
            "Erro JNI ao consultar informações: ${e.message}"
        } catch (e: Exception) {
            "Erro ao consultar informações: ${e.message}"
        }
    }

    fun isLoaded(): Boolean =
        runtimeState == RuntimeState.LOADED

    fun getState(): RuntimeState = runtimeState

    fun getErrorMessage(): String = errorMessage

    fun getLibraryName(): String = LIBRARY_NAME

    fun getArchitecture(): String =
        System.getProperty("os.arch") ?: "desconhecida"

    @Synchronized
    fun resetStatus() {

        if (runtimeState != RuntimeState.LOADED) {
            runtimeState = RuntimeState.UNINITIALIZED
            nativeInfo = ""
        }

        errorMessage = ""
    }

    // ==================================================
    // TESTE BÁSICO DE MEMÓRIA
    // ==================================================

    fun testMemory(): Boolean {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return false
        }

        return try {
            nativeTestMemory()
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: Exception) {
            false
        }
    }

    // ==================================================
    // TESTE DO GERENCIADOR DE MEMÓRIA
    // ==================================================

    fun testMemoryRuntime(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {
            nativeMemoryRuntimeReport()
        } catch (e: UnsatisfiedLinkError) {
            "Função JNI indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste de memória: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES DE MEMÓRIA UCRT
    // ==================================================

    fun testUcrtMemoryFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {
            nativeUcrtMemoryFunctionsReport()
        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções de memória UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES DE STRINGS UCRT
    // ==================================================

    fun testUcrtStringFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report = nativeUcrtStringFunctionsReport()

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO")

            if (approved) {
                UcrtBaseRegistry.markStringFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste de strings UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções de strings UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES DE ENTRADA E SAÍDA UCRT
    // ==================================================

    fun testUcrtStdioFunctions(cacheDirectory: String): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        if (cacheDirectory.isBlank()) {
            return "Diretório de cache inválido."
        }

        return try {

            val report =
                nativeUcrtStdioFunctionsReport(cacheDirectory)

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO")

            if (approved) {
                UcrtBaseRegistry.markStdioFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste de entrada e saída UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções de entrada e saída UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES MATEMÁTICAS UCRT
    // ==================================================

    fun testUcrtMathFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report = nativeUcrtMathFunctionsReport()

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO")

            if (approved) {
                UcrtBaseRegistry.markMathFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste matemático UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções matemáticas UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES DE DATA E HORA UCRT
    // ==================================================

    fun testUcrtTimeFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report = nativeUcrtTimeFunctionsReport()

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO")

            if (approved) {
                UcrtBaseRegistry.markTimeFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste de data e hora UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções de data e hora UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES CTYPE UCRT
    // ==================================================

    fun testUcrtCtypeFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report = nativeUcrtCtypeFunctionsReport()

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO")

            if (approved) {
                UcrtBaseRegistry.markCtypeFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste CTYPE UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções CTYPE UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES WCTYPE UCRT
    // ==================================================

    fun testUcrtWctypeFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report = nativeUcrtWctypeFunctionsReport()

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO")

            if (approved) {
                UcrtBaseRegistry.markWctypeFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste WCTYPE UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções WCTYPE UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES WCHAR UCRT
    // ==================================================

    fun testUcrtWcharFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report = nativeUcrtWcharFunctionsReport()

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO")

            if (approved) {
                UcrtBaseRegistry.markWcharFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste WCHAR UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções WCHAR UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES DE CONVERSÃO NUMÉRICA WCHAR UCRT
    // ==================================================

    fun testUcrtWcharConvertFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report =
                nativeUcrtWcharConvertFunctionsReport()

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO")

            if (approved) {
                UcrtBaseRegistry.markWcharConvertFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste de conversão WCHAR UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções de conversão WCHAR UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES MULTIBYTE UCRT
    // ==================================================

    fun testUcrtMultibyteFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report =
                nativeUcrtMultibyteFunctionsReport()

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO")

            if (approved) {
                UcrtBaseRegistry.markMultibyteFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste MULTIBYTE UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções MULTIBYTE UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES LOCALE UCRT
    // ==================================================

    fun testUcrtLocaleFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report =
                nativeUcrtLocaleFunctionsReport()

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO")

            if (approved) {
                UcrtBaseRegistry.markLocaleFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste LOCALE UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções LOCALE UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES ENVIRONMENT UCRT
    // ==================================================

    fun testUcrtEnvironmentFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report =
                nativeUcrtEnvironmentFunctionsReport()

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO")

            if (approved) {
                UcrtBaseRegistry.markEnvironmentFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste ENVIRONMENT UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções ENVIRONMENT UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES PROCESS UCRT
    // ==================================================

    fun testUcrtProcessFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report =
                nativeUcrtProcessFunctionsReport()

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO") &&
                report.contains("_getpid: OK")

            if (approved) {
                UcrtBaseRegistry.markProcessFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste PROCESS UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções PROCESS UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES THREADS UCRT
    // ==================================================

    fun testUcrtThreadsFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report =
                nativeUcrtThreadsFunctionsReport()

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO") &&
                report.contains("Funcoes equivalentes verificadas: 4") &&
                report.contains("Aprovadas: 4") &&
                report.contains("Falhas: 0")

            if (approved) {
                UcrtBaseRegistry.markThreadsFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste THREADS UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções THREADS UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES HEAP UCRT
    // ==================================================

    fun testUcrtHeapFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report =
                nativeUcrtHeapFunctionsReport()

            val requiredResults = listOf(
                "malloc: OK",
                "calloc: OK",
                "realloc: OK",
                "free: OK",
                "Overflow calloc: OK",
                "Realloc rejeitado: OK",
                "Blocos alocados: 2",
                "Blocos liberados: 2",
                "Saldo de blocos do teste: 0"
            )

            val approved =
                report.contains("RESULTADO: APROVADO") &&
                !report.contains("RESULTADO: REPROVADO") &&
                requiredResults.all { result ->
                    report.contains(result, ignoreCase = true)
                }

            if (approved) {
                UcrtBaseRegistry.markHeapFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste HEAP UCRT indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções HEAP UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES FILESYSTEM UCRT
    // ==================================================

    fun testUcrtFilesystemFunctions(
        cacheDirectory: String
    ): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        if (cacheDirectory.isBlank()) {
            return "Diretório de cache inválido."
        }

        return try {

            val report =
                nativeUcrtFilesystemFunctionsReport(cacheDirectory)

            val approved =
                report.contains(
                    "RESULTADO: APROVADO",
                    ignoreCase = true
                ) &&
                !report.contains(
                    "RESULTADO: REPROVADO",
                    ignoreCase = true
                )

            if (approved) {
                UcrtBaseRegistry.markFilesystemFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste FILESYSTEM UCRT indisponível: ${e.message}"
        } catch (e: SecurityException) {
            "Permissão negada durante o teste FILESYSTEM UCRT: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções FILESYSTEM UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES ERROR UCRT
    // ==================================================

    fun testUcrtErrorFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report =
                nativeUcrtErrorFunctionsReport()

            val approved =
                report.contains(
                    "RESULTADO: APROVADO",
                    ignoreCase = true
                ) &&
                !report.contains(
                    "RESULTADO: REPROVADO",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Microtestes executados: 26",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Microtestes aprovados: 26/26",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Falhas: 0",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Microsoft UCRT real: NAO VERIFICADA",
                    ignoreCase = true
                )

            if (approved) {
                UcrtBaseRegistry.markErrorFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste ERROR UCRT indisponível: ${e.message}"
        } catch (e: SecurityException) {
            "Permissão negada durante o teste ERROR UCRT: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções ERROR UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES SIGNAL UCRT
    // ==================================================

    fun testUcrtSignalFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report =
                nativeUcrtSignalFunctionsReport()

            val approved =
                report.contains(
                    "RESULTADO: APROVADO",
                    ignoreCase = true
                ) &&
                !report.contains(
                    "RESULTADO: REPROVADO",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Microtestes aprovados: 29/29",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Falhas: 0",
                    ignoreCase = true
                )

            if (approved) {
                UcrtBaseRegistry.markSignalFunctionsImplemented()
                UcrtBaseRegistry.markPosixSignalFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste SIGNAL UCRT indisponível: ${e.message}"
        } catch (e: SecurityException) {
            "Permissão negada durante o teste SIGNAL UCRT: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções SIGNAL UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES SEARCH / SORT UCRT
    // ==================================================

    fun testUcrtSearchSortFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report =
                nativeUcrtSearchSortFunctionsReport()

            val approved =
                report.contains(
                    "RESULTADO: APROVADO",
                    ignoreCase = true
                ) &&
                !report.contains(
                    "RESULTADO: REPROVADO",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Microtestes executados: 29/29",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Microtestes aprovados: 29/29",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Falhas: 0",
                    ignoreCase = true
                )

            if (approved) {
                UcrtBaseRegistry.markSearchSortFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste SEARCH / SORT UCRT indisponível: ${e.message}"
        } catch (e: SecurityException) {
            "Permissão negada durante o teste SEARCH / SORT UCRT: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções SEARCH / SORT UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES CONIO UCRT
    // ==================================================

    fun testUcrtConioFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report =
                nativeUcrtConioFunctionsReport()

            val approved =
                report.contains(
                    "RESULTADO: APROVADO",
                    ignoreCase = true
                ) &&
                !report.contains(
                    "RESULTADO: REPROVADO",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Microtestes executados: 30/30",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Microtestes aprovados: 30/30",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Falhas: 0",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Microsoft UCRT real: NAO VERIFICADA",
                    ignoreCase = true
                )

            // CONIO virtual: não marca funções Microsoft UCRT.
            @Suppress("UNUSED_VARIABLE")
            val virtualShimApproved = approved

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste CONIO UCRT indisponível: ${e.message}"
        } catch (e: SecurityException) {
            "Permissão negada durante o teste CONIO UCRT: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções CONIO UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DAS FUNÇÕES RUNTIME UCRT
    // ==================================================

    fun testUcrtRuntimeFunctions(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {

            val report =
                nativeUcrtRuntimeFunctionsReport()

            /*
             * Os testes exercitam recursos do runtime C++
             * disponível no Android.
             *
             * Não comprovam a implementação real da
             * Microsoft UCRT.
             */

            val approved =
                report.contains(
                    "RESULTADO: APROVADO",
                    ignoreCase = true
                ) &&
                !report.contains(
                    "RESULTADO: REPROVADO",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Microtestes executados: 10/10",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Microtestes aprovados: 10",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Falhas: 0",
                    ignoreCase = true
                ) &&
                report.contains(
                    "Microsoft UCRT real: NAO VERIFICADA",
                    ignoreCase = true
                )

            if (approved) {
                UcrtBaseRegistry.markRuntimeFunctionsImplemented()
            }

            report

        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do teste RUNTIME UCRT indisponível: ${e.message}"
        } catch (e: SecurityException) {
            "Permissão negada durante o teste RUNTIME UCRT: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste das funções RUNTIME UCRT: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DE CICLOS E VAZAMENTOS
    // ==================================================

    fun testMemoryLeaks(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {
            nativeMemoryLeakReport()
        } catch (e: UnsatisfiedLinkError) {
            "Função JNI indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste de vazamentos: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DE ESTABILIDADE DO RUNTIME
    // ==================================================

    fun testRuntimeStability(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {
            nativeRuntimeStabilityReport()
        } catch (e: UnsatisfiedLinkError) {
            "Função JNI indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste de estabilidade: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DO TRADUTOR
    // ==================================================

    fun testTranslator(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {
            nativeTranslatorReport()
        } catch (e: UnsatisfiedLinkError) {
            "Função JNI do tradutor indisponível: ${e.message}"
        } catch (e: Exception) {
            "Falha no diagnóstico do tradutor: ${e.message}"
        }
    }

    // ==================================================
    // TESTE DE COMPATIBILIDADE DE MEMÓRIA WINDOWS
    // ==================================================

    fun testWindowsMemoryCompatibility(): String {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return runtime.message
        }

        return try {
            nativeWindowsMemoryReport()
        } catch (e: UnsatisfiedLinkError) {
            "Função JNI indisponível para compatibilidade de memória Windows: ${e.message}"
        } catch (e: Exception) {
            "Falha no teste de compatibilidade de memória Windows: ${e.message}"
        }
    }

    // ==================================================
    // GERENCIADOR DE MEMÓRIA
    // ==================================================

    fun allocate(size: Long): Long {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return 0L
        }

        if (size <= 0L) {
            return 0L
        }

        return try {
            nativeAllocate(size)
        } catch (e: UnsatisfiedLinkError) {
            0L
        } catch (e: Exception) {
            0L
        }
    }

    fun free(address: Long): Boolean {

        if (!isLoaded() || address == 0L) {
            return false
        }

        return try {
            nativeFree(address)
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: Exception) {
            false
        }
    }

    fun getAllocatedBytes(): Long {

        if (!isLoaded()) return 0L

        return try {
            nativeGetAllocatedBytes()
        } catch (e: UnsatisfiedLinkError) {
            0L
        } catch (e: Exception) {
            0L
        }
    }

    fun getAllocationCount(): Int {

        if (!isLoaded()) return 0

        return try {
            nativeGetAllocationCount()
        } catch (e: UnsatisfiedLinkError) {
            0
        } catch (e: Exception) {
            0
        }
    }

    fun freeAll(): Int {

        if (!isLoaded()) return 0

        return try {
            nativeFreeAll()
        } catch (e: UnsatisfiedLinkError) {
            0
        } catch (e: Exception) {
            0
        }
    }

    // ==================================================
    // INTEGRIDADE DE MEMÓRIA
    // ==================================================

    fun fillMemoryPattern(
        address: Long,
        size: Long,
        seed: Int
    ): Boolean {

        if (!isLoaded() ||
            address == 0L ||
            size <= 0L
        ) {
            return false
        }

        return try {
            nativeFillMemoryPattern(address, size, seed)
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: Exception) {
            false
        }
    }

    fun verifyMemoryPattern(
        address: Long,
        size: Long,
        seed: Int
    ): Boolean {

        if (!isLoaded() ||
            address == 0L ||
            size <= 0L
        ) {
            return false
        }

        return try {
            nativeVerifyMemoryPattern(address, size, seed)
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: Exception) {
            false
        }
    }

    // ==================================================
    // CRIAÇÃO DE THREADS NATIVAS
    // ==================================================

    fun createNativeThread(): Int {

        val runtime = initialize()

        if (runtime.state != RuntimeState.LOADED) {
            return -1
        }

        return try {
            nativeCreateThread()
        } catch (e: UnsatisfiedLinkError) {
            -1
        } catch (e: Exception) {
            -1
        }
    }

    fun stopNativeThread(id: Int): Boolean {

        if (!isLoaded() || id <= 0) {
            return false
        }

        return try {
            nativeStopThread(id)
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: Exception) {
            false
        }
    }

    fun stopAllNativeThreads(): Boolean {

        if (!isLoaded()) return false

        return try {
            nativeStopAllThreads()
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: Exception) {
            false
        }
    }

    fun isNativeThreadRunning(id: Int): Boolean {

        if (!isLoaded() || id <= 0) {
            return false
        }

        return try {
            nativeIsThreadRunning(id)
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: Exception) {
            false
        }
    }

    fun getNativeThreadIterations(id: Int): Long {

        if (!isLoaded() || id <= 0) {
            return 0L
        }

        return try {
            nativeGetThreadIterations(id)
        } catch (e: UnsatisfiedLinkError) {
            0L
        } catch (e: Exception) {
            0L
        }
    }

    fun getNativeThreadCount(): Int {

        if (!isLoaded()) return 0

        return try {
            nativeGetThreadCount()
        } catch (e: UnsatisfiedLinkError) {
            0
        } catch (e: Exception) {
            0
        }
    }

    fun getTotalNativeThreadIterations(): Long {

        if (!isLoaded()) return 0L

        return try {
            nativeGetTotalThreadIterations()
        } catch (e: UnsatisfiedLinkError) {
            0L
        } catch (e: Exception) {
            0L
        }
    }

    // ==================================================
    // TAREFAS DE SOMA INDIVIDUAL
    // ==================================================

    fun requestSumTask(id: Int): Boolean {

        if (!isLoaded() || id <= 0) {
            return false
        }

        return try {
            nativeRequestSumTask(id)
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: Exception) {
            false
        }
    }

    fun requestSumTask(
        id: Int,
        limit: Long
    ): Boolean {

        if (!isLoaded() ||
            id <= 0 ||
            limit <= 0L
        ) {
            return false
        }

        return try {
            nativeRequestSumTaskWithLimit(id, limit)
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: Exception) {
            false
        }
    }

    fun requestSumTaskWithLimit(
        id: Int,
        limit: Long
    ): Boolean {

        return requestSumTask(
            id = id,
            limit = limit
        )
    }

    fun getSumTaskResult(id: Int): Long {

        if (!isLoaded() || id <= 0) {
            return -2L
        }

        return try {
            nativeGetSumTaskResult(id)
        } catch (e: UnsatisfiedLinkError) {
            -2L
        } catch (e: Exception) {
            -2L
        }
    }

    // ==================================================
    // FILA DE TAREFAS
    // ==================================================

    fun enqueueSumTask(limit: Long): Int {

        if (!isLoaded() || limit <= 0L) {
            return TASK_NOT_FOUND
        }

        return try {
            nativeEnqueueSumTask(limit)
        } catch (e: UnsatisfiedLinkError) {
            TASK_NOT_FOUND
        } catch (e: Exception) {
            TASK_NOT_FOUND
        }
    }

    fun getTaskState(id: Int): Int {

        if (!isLoaded() || id <= 0) {
            return TASK_NOT_FOUND
        }

        return try {
            nativeGetTaskState(id)
        } catch (e: UnsatisfiedLinkError) {
            TASK_NOT_FOUND
        } catch (e: Exception) {
            TASK_NOT_FOUND
        }
    }

    fun getTaskResult(id: Int): Long {

        if (!isLoaded() || id <= 0) {
            return -2L
        }

        return try {
            nativeGetTaskResult(id)
        } catch (e: UnsatisfiedLinkError) {
            -2L
        } catch (e: Exception) {
            -2L
        }
    }

    fun getTaskCount(): Int {

        if (!isLoaded()) return 0

        return try {
            nativeGetTaskCount()
        } catch (e: UnsatisfiedLinkError) {
            0
        } catch (e: Exception) {
            0
        }
    }

    fun getPendingTaskCount(): Int {

        if (!isLoaded()) return 0

        return try {
            nativeGetPendingTaskCount()
        } catch (e: UnsatisfiedLinkError) {
            0
        } catch (e: Exception) {
            0
        }
    }

    fun clearFinishedTasks(): Int {

        if (!isLoaded()) return 0

        return try {
            nativeClearFinishedTasks()
        } catch (e: UnsatisfiedLinkError) {
            0
        } catch (e: Exception) {
            0
        }
    }

    // ==================================================
    // PAUSA E RETOMADA DE TAREFAS
    // ==================================================

    fun pauseTask(id: Int): Boolean {

        if (!isLoaded() || id <= 0) {
            return false
        }

        return try {
            nativePauseTask(id)
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: Exception) {
            false
        }
    }

    fun resumeTask(id: Int): Boolean {

        if (!isLoaded() || id <= 0) {
            return false
        }

        return try {
            nativeResumeTask(id)
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: Exception) {
            false
        }
    }

    fun getTaskProgress(id: Int): Long {

        if (!isLoaded() || id <= 0) {
            return -1L
        }

        return try {
            nativeGetTaskProgress(id)
        } catch (e: UnsatisfiedLinkError) {
            -1L
        } catch (e: Exception) {
            -1L
        }
    }

    // ==================================================
    // COMPATIBILIDADE COM WORKERS ANTIGOS
    // ==================================================

    @Synchronized
    fun startWorker(): Boolean {

        if (legacyWorkerId > 0 &&
            isNativeThreadRunning(legacyWorkerId)
        ) {
            return true
        }

        legacyWorkerId = createNativeThread()

        return legacyWorkerId > 0
    }

    @Synchronized
    fun stopWorker(): Boolean {

        val id = legacyWorkerId

        if (id <= 0) return false

        val stopped = stopNativeThread(id)

        if (stopped) {
            legacyWorkerId = -1
        }

        return stopped
    }

    fun isWorkerRunning(): Boolean {

        return legacyWorkerId > 0 &&
            isNativeThreadRunning(legacyWorkerId)
    }

    fun getWorkerIterations(): Long {

        if (legacyWorkerId <= 0) return 0L

        return getNativeThreadIterations(legacyWorkerId)
    }
}
