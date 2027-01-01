package com.pesnative

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.os.SystemClock
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentLinkedQueue

class MainActivity : Activity() {

    private val prefs by lazy {
        getSharedPreferences("pes_settings", MODE_PRIVATE)
    }

    private val folderKey = "game_folder_uri"
    private val folderRequest = 1001

    private lateinit var page: LinearLayout

    private var analyzing = false
    private var loadingDialog: AlertDialog? = null

    @Volatile
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (hasFolderAccess()) {
            showHome()
        } else {
            showFolderSetup()
        }
    }

    override fun onDestroy() {
        destroyed = true

        loadingDialog?.dismiss()
        loadingDialog = null

        // Os testes em segundo plano fazem sua própria limpeza.
        // Não executar um join nativo na thread da interface.
        if (!analyzing) {
            Thread {
                try {
                    if (NativeRuntime.isLoaded()) {
                        NativeThreadManager.stop()
                    }
                } catch (_: Exception) {
                } catch (_: LinkageError) {
                }
            }.start()
        }

        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun newPage() {
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.rgb(15, 20, 30))

        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(32), dp(24), dp(24))
        }

        scroll.addView(page)
        setContentView(scroll)
    }

    private fun heading(value: String) {
        val view = TextView(this).apply {
            text = value
            textSize = 26f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(20))
        }

        page.addView(view)
    }

    private fun paragraph(value: String) {
        val view = TextView(this).apply {
            text = value
            textSize = 16f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(16))
        }

        page.addView(view)
    }

    private fun button(
        label: String,
        action: () -> Unit
    ) {
        val view = Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)

            backgroundTintList = ColorStateList.valueOf(
                Color.rgb(35, 83, 150)
            )

            setOnClickListener { action() }
        }

        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(54)
        ).apply {
            bottomMargin = dp(10)
        }

        page.addView(view, params)
    }

    // ==========================================
    // SELEÇÃO DA PASTA
    // ==========================================

    private fun folderUri(): Uri? {
        val saved = prefs.getString(folderKey, null)
            ?: return null

        return try {
            Uri.parse(saved)
        } catch (_: Exception) {
            null
        }
    }

    private fun hasFolderAccess(): Boolean {
        val uri = folderUri() ?: return false

        return contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
    }

    private fun showFolderSetup() {
        newPage()
        heading("PES 2019 Native")

        paragraph(
            "Selecione a pasta que contém os arquivos " +
            "do PES 2019 para PC."
        )

        button("Selecionar pasta do jogo") {
            selectFolder()
        }

        button("Sair") {
            finish()
        }
    }

    private fun selectFolder() {
        if (analyzing) return

        val intent = Intent(
            Intent.ACTION_OPEN_DOCUMENT_TREE
        ).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }

        try {
            startActivityForResult(intent, folderRequest)
        } catch (_: Exception) {
            message(
                "Erro",
                "Não foi possível abrir o seletor de pastas."
            )
        }
    }

    @Deprecated("Usado para seleção da pasta")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode != folderRequest ||
            resultCode != RESULT_OK
        ) return

        val uri = data?.data ?: return

        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )

            prefs.edit()
                .putString(folderKey, uri.toString())
                .apply()

            showHome()
            showFolderReport()

        } catch (e: Exception) {
            message(
                "Erro de permissão",
                e.message ?: "Selecione a pasta novamente."
            )
        }
    }

    // ==========================================
    // TELA PRINCIPAL
    // ==========================================

    private fun showHome() {
        newPage()
        heading("PES 2019 Native")
        paragraph("Launcher Android • ARM64")

        button("Iniciar jogo") {
            checkGame()
        }

        button("Analisar compatibilidade ARM64") {
            analyzeArm64Compatibility()
        }

        button("Diagnóstico completo") {
            runCompleteDiagnostic()
        }

        button("Teste de estresse") {
            showStressTests()
        }

        button("Diagnóstico do Runtime Nativo") {
            showNativeRuntime()
        }

        button("Diagnóstico do tradutor x86-64 → ARM64") {
            testTranslator()
        }

        button("Gerenciador de Memória Nativa") {
            showNativeMemoryManager()
        }

        button("Testar funções de memória UCRT") {
            testUcrtMemoryFunctions()
        }

        button("Testar funções HEAP UCRT") {
            testUcrtHeapFunctions()
        }

        button("Testar funções de Strings UCRT") {
            testUcrtStringFunctions()
        }

        button("Testar funções de Entrada e Saída UCRT") {
            testUcrtStdioFunctions()
        }

        button("Testar funções Matemáticas UCRT") {
            testUcrtMathFunctions()
        }

        button("Testar funções de Data e Hora UCRT") {
            testUcrtTimeFunctions()
        }

        button("Testar funções CTYPE UCRT") {
            testUcrtCtypeFunctions()
        }

        button("Testar funções WCTYPE UCRT") {
            testUcrtWctypeFunctions()
        }

        button("Testar funções WCHAR UCRT") {
            testUcrtWcharFunctions()
        }

        button("Testar conversões numéricas WCHAR UCRT") {
            testUcrtWcharConvertFunctions()
        }

        button("Testar funções MULTIBYTE UCRT") {
            testUcrtMultibyteFunctions()
        }

        button("Testar funções ENVIRONMENT UCRT") {
            testUcrtEnvironmentFunctions()
        }

        button("Testar funções PROCESS UCRT") {
            testUcrtProcessFunctions()
        }

        button("Testar funções THREADS UCRT") {
            testUcrtThreadsFunctions()
        }

        button("Testar funções FILESYSTEM UCRT") {
            testUcrtFilesystemFunctions()
        }

        button("Testar funções ERROR UCRT") {
            testUcrtErrorFunctions()
        }

        button("Testar funções SIGNAL UCRT") {
            testUcrtSignalFunctions()
        }

        button("Testar funções SEARCH / SORT UCRT") {
            testUcrtSearchSortFunctions()
        }

        button("Testar funções CONIO UCRT") {
            testUcrtConioFunctions()
        }

        button("Testar funções RUNTIME UCRT") {
            testUcrtRuntimeFunctions()
        }

        button("Estatísticas do Registro UCRT") {
            showUcrtRegistryStatistics()
        }

        button("Gerenciador de Threads Nativas") {
            showNativeThreadManager()
        }

        button("Testar tarefa nativa") {
            testNativeSumTask()
        }

        button("Testar múltiplas threads") {
            testMultipleNativeThreads()
        }

        button("Testar fila de tarefas nativas") {
            testNativeTaskQueue()
        }

        button("Teste de saturação da fila") {
            testNativeQueueSaturation()
        }

        button("Teste de encerramento da fila") {
            testNativeQueueShutdown()
        }

        // NOVO BOTÃO
        button("Teste de encerramento em execução") {
            testNativeShutdownWhileRunning()
        }

        button("Teste de encerramento de múltiplos workers") {
            testNativeMultiWorkerShutdown()
        }

        button("Teste de estabilidade (8 workers / 24 tarefas)") {
            testNativeRuntimeStability()
        }

        button("Teste de estresse repetitivo (10 ciclos)") {
            testNativeRepeatedStress()
        }

        button("Teste de capacidade máxima (256 tarefas)") {
            testNativeQueueCapacity()
        }

        button("Teste de estresse da memória nativa (20 ciclos)") {
            testNativeMemoryStress()
        }

        button("Teste de limites e recuperação da memória nativa") {
            testNativeMemoryLimitsAndRecovery()
        }

        button("Teste de capacidade máxima da memória (4.096 blocos)") {
            testNativeMemoryAllocationCapacity()
        }

        button("Teste do limite total de memória (128 MB)") {
            confirmNativeMemoryTotalLimitTest()
        }

        button("Teste de estresse JNI (8 workers / 8.000 operações)") {
            testNativeMemoryConcurrency()
        }

        button("Teste de fragmentação e reutilização da memória nativa") {
            testNativeMemoryFragmentation()
        }

        button("Teste de integridade e liberação individual da memória nativa") {
            testNativeMemoryIntegrity()
        }

        button("Teste de mapeamento das seções PE") {
            testPeImageMapping()
        }

        button("Validar carregador PE nativo") {
            validateNativePeLoader()
        }

        button("Abrir sessão PE") {
            runPeSessionAction("Abrir sessão PE") {
                val treeUri = folderUri()
                if (treeUri == null || !hasFolderAccess()) {
                    "Selecione novamente a pasta do jogo."
                } else {
                    val resolver = applicationContext.contentResolver
                    val rootId = DocumentsContract.getTreeDocumentId(treeUri)
                    val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootId)
                    val projection = arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                    )
                    var executable: Uri? = null
                    val cursor = resolver.query(children, projection, null, null, null)
                        ?: throw IllegalStateException("Não foi possível listar a pasta.")
                    cursor.use {
                        val id = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val name = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val type = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        while (it.moveToNext()) {
                            if (it.getString(name).equals("PES2019.exe", ignoreCase = true) &&
                                it.getString(type) != DocumentsContract.Document.MIME_TYPE_DIR
                            ) {
                                executable = DocumentsContract.buildDocumentUriUsingTree(treeUri, it.getString(id))
                                break
                            }
                        }
                    }
                    val uri = executable
                    if (uri == null) "PES2019.exe não encontrado na raiz da pasta."
                    else PeSession.open(applicationContext, uri)
                }
            }
        }

        button("Status da sessão PE") {
            runPeSessionAction("Status da sessão PE") {
                val runtime = NativeRuntime.initialize()
                if (runtime.state == NativeRuntime.RuntimeState.LOADED) PeSession.status()
                else runtime.message
            }
        }

        button("Fechar sessão PE") {
            runPeSessionAction("Fechar sessão PE") {
                val runtime = NativeRuntime.initialize()
                if (runtime.state == NativeRuntime.RuntimeState.LOADED) {
                    PeSession.close()
                    "Solicitação de fechamento concluída."
                } else runtime.message
            }
        }

        button("Analisar pasta do jogo") {
            showFolderReport()
        }

        button("Analisar executável PE") {
            showExecutableSelection()
        }

        button("Comparar executáveis") {
            compareExecutables()
        }

        button("Mapa de dependências") {
            showDependencyMap()
        }

        button("Analisar bibliotecas DLL") {
            showLibraryReport()
        }

        button("Configurações gráficas") {
            showGraphics()
        }

        button("Configurações de controles") {
            showControls()
        }

        button("Alterar pasta do jogo") {
            selectFolder()
        }

        button("Sair") {
            finish()
        }
    }

    // ==========================================
    // DIAGNÓSTICO DO RUNTIME NATIVO
    // ==========================================

    private fun runCompleteDiagnostic() {
        if (analyzing) return
        startLoading("Diagnóstico completo", "Executando testes funcionais. Aguarde.")
        Thread {
            val report = StringBuilder("PES 2019 NATIVE\nDIAGNÓSTICO COMPLETO\n========================\n")
            try {
                val runtime = NativeRuntime.initialize()
                report.append("Runtime: ${runtime.state}\n${runtime.message}\n${runtime.nativeInfo}\n")
                if (runtime.state == NativeRuntime.RuntimeState.LOADED) {
                    fun section(name: String, test: () -> String) {
                        report.append("\n--- $name ---\n")
                        try {
                            report.append(test()).append('\n')
                        } catch (e: Exception) {
                            report.append("Falha: ${e.message}\n")
                        } catch (e: LinkageError) {
                            report.append("Erro JNI: ${e.message}\n")
                        }
                    }
                    section("Memória básica") {
                        if (NativeRuntime.testMemory()) "APROVADO" else "FALHOU"
                    }
                    section("Runtime de memória") { NativeRuntime.testMemoryRuntime() }
                    section("Ciclos e vazamentos") { NativeRuntime.testMemoryLeaks() }
                    section("Compatibilidade de memória Windows") { NativeRuntime.testWindowsMemoryCompatibility() }
                    section("Estabilidade do runtime") { NativeRuntime.testRuntimeStability() }
                    section("Tradutor x86-64 → ARM64") { NativeRuntime.testTranslator() }
                } else {
                    report.append("Testes ignorados: runtime indisponível.\n")
                }
            } catch (e: Exception) {
                report.append("Erro: ${e.message}\n")
            } catch (e: LinkageError) {
                report.append("Erro JNI: ${e.message}\n")
            }
            runOnUiThread {
                if (finishLoading()) showReport("Diagnóstico completo", report.toString(), false)
            }
        }.start()
    }

    private fun showStressTests() {
        if (analyzing) return
        val labels = arrayOf(
            "Memória: 128 MB",
            "Memória: 4.096 blocos",
            "Fila: 256 tarefas",
            "Estresse repetitivo: 10 ciclos",
            "Estresse de memória: 20 ciclos",
            "Concorrência JNI: 8 workers"
        )
        AlertDialog.Builder(this)
            .setTitle("Teste de estresse")
            .setItems(labels) { _, index ->
                AlertDialog.Builder(this)
                    .setTitle(labels[index])
                    .setMessage("Este teste pode consumir bastante memória e processamento. Encerre outras tarefas antes de continuar.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Executar") { _, _ ->
                        when (index) {
                            0 -> confirmNativeMemoryTotalLimitTest()
                            1 -> testNativeMemoryAllocationCapacity()
                            2 -> testNativeQueueCapacity()
                            3 -> testNativeRepeatedStress()
                            4 -> testNativeMemoryStress()
                            5 -> testNativeMemoryConcurrency()
                        }
                    }
                    .show()
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun showNativeRuntime() {
        if (analyzing) return

        startLoading(
            "Diagnóstico do Runtime Nativo",
            "Carregando libpesnative.so.\n\n" +
            "Verificando comunicação JNI e memória ARM64."
        )

        Thread {
            val report = try {
                val runtime = NativeRuntime.initialize()

                buildString {
                    appendLine("PES 2019 NATIVE")
                    appendLine("DIAGNÓSTICO DO RUNTIME")
                    appendLine("==============================")
                    appendLine()

                    appendLine("ESTADO DA BIBLIOTECA")
                    appendLine("------------------------------")
                    appendLine("Estado: ${runtime.state}")
                    appendLine("Biblioteca: ${runtime.libraryName}")
                    appendLine(
                        "Arquitetura do sistema: " +
                        runtime.architecture
                    )
                    appendLine("Mensagem: ${runtime.message}")
                    appendLine()

                    if (runtime.state ==
                        NativeRuntime.RuntimeState.LOADED
                    ) {
                        appendLine("INFORMAÇÕES NATIVAS")
                        appendLine("------------------------------")
                        appendLine(NativeRuntime.getNativeInfo())
                        appendLine()

                        appendLine("TESTE DE MEMÓRIA")
                        appendLine("------------------------------")

                        val memoryTest =
                            NativeRuntime.testMemory()

                        val status = if (memoryTest) {
                            "OK"
                        } else {
                            "FALHOU OU TESTE INCOMPLETO"
                        }

                        appendLine("malloc: $status")
                        appendLine("calloc: $status")
                        appendLine("realloc: $status")
                        appendLine("free: $status")
                        appendLine()

                        appendLine(
                            "Resultado: " +
                            if (memoryTest) {
                                "APROVADO"
                            } else {
                                "REPROVADO"
                            }
                        )
                    } else {
                        appendLine("RUNTIME NATIVO NÃO CARREGADO")
                        appendLine(runtime.message)
                    }

                    appendLine()
                    appendLine("==============================")
                    appendLine("FIM DO DIAGNÓSTICO")
                }

            } catch (e: Exception) {
                "ERRO NO DIAGNÓSTICO\n\n" +
                (e.message ?: "Erro desconhecido.")
            } catch (e: LinkageError) {
                "ERRO JNI\n\n${e.message}"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    "Diagnóstico do Runtime",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // GERENCIADOR DE MEMÓRIA NATIVA
    // ==========================================

    private fun showNativeMemoryManager() {
        if (analyzing) return

        val runtime = NativeRuntime.initialize()

        if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
            message("Runtime indisponível", runtime.message)
            return
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }

        val information = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.WHITE)
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(8), 0, dp(16))
        }

        val status = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(8), 0, dp(12))
        }

        fun refreshInformation() {
            val info = NativeMemoryManager.getInfo()

            information.text = buildString {
                appendLine("MEMÓRIA NATIVA")
                appendLine("--------------------------")
                appendLine(
                    "Memória utilizada: %.2f MB".format(
                        Locale.US,
                        info.allocatedMegabytes
                    )
                )
                appendLine("Bytes alocados: ${info.allocatedBytes}")
                appendLine("Blocos ativos: ${info.allocationCount}")
                appendLine()
                appendLine("Limite total: 128 MB")
                appendLine("Limite por bloco: 64 MB")
            }
        }

        fun addActionButton(
            label: String,
            action: () -> Unit
        ) {
            val actionButton = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 14f
                setTextColor(Color.WHITE)

                backgroundTintList = ColorStateList.valueOf(
                    Color.rgb(35, 83, 150)
                )

                setOnClickListener {
                    action()
                    refreshInformation()
                }
            }

            container.addView(
                actionButton,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(48)
                ).apply {
                    bottomMargin = dp(8)
                }
            )
        }

        container.addView(information)
        container.addView(status)

        val scroll = ScrollView(this).apply {
            addView(container)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Gerenciador de Memória")
            .setView(scroll)
            .setNegativeButton("Fechar", null)
            .create()

        addActionButton("Alocar 1 MB") {
            val address =
                NativeMemoryManager.allocate(1024L * 1024L)

            status.text = if (address != 0L) {
                "Alocação de 1 MB realizada com sucesso."
            } else {
                "Não foi possível alocar memória."
            }
        }

        addActionButton("Liberar último bloco") {
            val released = NativeMemoryManager.freeLast()

            status.text = if (released) {
                "Último bloco liberado com sucesso."
            } else {
                "Não existem blocos para liberar."
            }
        }

        addActionButton("Liberar todos os blocos") {
            val released = NativeMemoryManager.releaseAll()
            status.text = "$released bloco(s) liberado(s)."
        }

        addActionButton("Atualizar informações") {
            status.text = "Informações atualizadas."
        }

        refreshInformation()
        dialog.show()
    }

    // ==========================================
    // TESTE DE ESTRESSE DA MEMÓRIA NATIVA - 20 CICLOS
    // ==========================================

    private fun testNativeMemoryStress() {
        if (analyzing) return

        startLoading(
            "Estresse da memória nativa",
            "Executando 20 ciclos de alocação e liberação.\n\n" +
            "Cada ciclo tentará alocar 16 blocos de 1 MB, liberar 4 individualmente " +
            "e liberar os blocos restantes em lote."
        )

        Thread {
            val cycles = 20
            val allocationsPerCycle = 16
            val individualFreesPerCycle = 4
            val blockSize = 1024L * 1024L
            val cycleReports = mutableListOf<String>()

            var totalAccepted = 0
            var totalRejected = 0
            var totalIndividualFreed = 0
            var totalBatchFreed = 0
            var successfulCycles = 0
            var peakBytes = 0L
            var finalBytes = -1L
            var finalBlocks = -1
            var error: String? = null
            val startedAt = SystemClock.elapsedRealtime()

            try {
                val runtime = NativeRuntime.initialize()
                if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
                    throw IllegalStateException(runtime.message)
                }

                val initialInfo = NativeMemoryManager.getInfo()
                if (initialInfo.allocationCount != 0 || initialInfo.allocatedBytes != 0L) {
                    throw IllegalStateException(
                        "O teste exige a memória nativa vazia. " +
                        "Há ${initialInfo.allocationCount} bloco(s) e " +
                        "${initialInfo.allocatedBytes} byte(s) já alocados. " +
                        "Libere-os no Gerenciador de Memória e tente novamente."
                    )
                }

                for (cycle in 1..cycles) {
                    if (destroyed) throw InterruptedException("Teste interrompido.")

                    var cycleAccepted = 0
                    var cycleRejected = 0
                    var cycleIndividualFreed = 0
                    var cycleBatchFreed = 0
                    var cycleError: String? = null

                    try {
                        repeat(allocationsPerCycle) {
                            val address = NativeMemoryManager.allocate(blockSize)
                            if (address != 0L) {
                                cycleAccepted++
                                totalAccepted++
                            } else {
                                cycleRejected++
                                totalRejected++
                            }

                            val info = NativeMemoryManager.getInfo()
                            if (info.allocatedBytes > peakBytes) {
                                peakBytes = info.allocatedBytes
                            }
                        }

                        repeat(individualFreesPerCycle) {
                            if (NativeMemoryManager.freeLast()) {
                                cycleIndividualFreed++
                                totalIndividualFreed++
                            }
                        }

                        cycleBatchFreed = NativeMemoryManager.releaseAll()
                        totalBatchFreed += cycleBatchFreed

                        val after = NativeMemoryManager.getInfo()
                        if (after.allocationCount != 0 || after.allocatedBytes != 0L) {
                            cycleError = "A memória não ficou vazia após a liberação em lote."
                        }

                        if (cycleAccepted != allocationsPerCycle ||
                            cycleIndividualFreed != individualFreesPerCycle ||
                            cycleBatchFreed != allocationsPerCycle - individualFreesPerCycle ||
                            cycleError != null
                        ) {
                            cycleError = cycleError ?: "Quantidade inesperada de alocações ou liberações."
                        } else {
                            successfulCycles++
                        }

                        cycleReports.add(
                            "Ciclo $cycle: aceitas $cycleAccepted/$allocationsPerCycle, " +
                            "rejeitadas $cycleRejected, individuais $cycleIndividualFreed, " +
                            "em lote $cycleBatchFreed, restante ${after.allocationCount} bloco(s) / " +
                            "${after.allocatedBytes} bytes" +
                            (if (cycleError == null) " - OK" else " - FALHA: $cycleError")
                        )

                        if (cycleError != null) {
                            throw IllegalStateException("Ciclo $cycle: $cycleError")
                        }
                    } catch (e: Exception) {
                        // Garante a limpeza dos blocos deste ciclo em caso de falha.
                        try { NativeMemoryManager.releaseAll() } catch (_: Exception) {}
                        throw e
                    }
                }

            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: LinkageError) {
                error = "Falha JNI: ${e.message}"
            } finally {
                try {
                    val finalInfo = NativeMemoryManager.getInfo()
                    finalBytes = finalInfo.allocatedBytes
                    finalBlocks = finalInfo.allocationCount
                } catch (_: Exception) {
                    finalBytes = -1L
                    finalBlocks = -1
                } catch (_: LinkageError) {
                    finalBytes = -1L
                    finalBlocks = -1
                }
            }

            val elapsed = SystemClock.elapsedRealtime() - startedAt
            val approved = error == null &&
                successfulCycles == cycles &&
                totalAccepted == cycles * allocationsPerCycle &&
                totalRejected == 0 &&
                totalIndividualFreed == cycles * individualFreesPerCycle &&
                totalBatchFreed == cycles * (allocationsPerCycle - individualFreesPerCycle) &&
                finalBytes == 0L && finalBlocks == 0

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DE ESTRESSE DA MEMÓRIA NATIVA")
                appendLine("========================================")
                appendLine()
                appendLine("CONFIGURAÇÃO")
                appendLine("----------------------------------------")
                appendLine("Ciclos solicitados: $cycles")
                appendLine("Ciclos aprovados: $successfulCycles / $cycles")
                appendLine("Alocações por ciclo: $allocationsPerCycle")
                appendLine("Tamanho por bloco: 1 MB")
                appendLine("Pico teórico por ciclo: 16 MB")
                appendLine("Liberações individuais por ciclo: $individualFreesPerCycle")
                appendLine("Liberação em lote: blocos restantes")
                appendLine()
                appendLine("RESULTADOS GERAIS")
                appendLine("----------------------------------------")
                appendLine("Alocações aceitas: $totalAccepted")
                appendLine("Alocações rejeitadas: $totalRejected")
                appendLine("Liberações individuais: $totalIndividualFreed")
                appendLine("Blocos liberados em lote: $totalBatchFreed")
                appendLine("Pico observado: %.2f MB".format(Locale.US, peakBytes / (1024.0 * 1024.0)))
                appendLine("Memória final: $finalBytes bytes")
                appendLine("Blocos finais: $finalBlocks")
                appendLine("Tempo total: $elapsed ms")
                appendLine()
                appendLine("RESULTADOS POR CICLO")
                appendLine("----------------------------------------")
                cycleReports.forEach { appendLine(it) }
                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("----------------------------------------")
                    appendLine(error)
                }
                appendLine()
                appendLine("========================================")
                appendLine("RESULTADO: ${if (approved) "APROVADO" else "REPROVADO"}")
                appendLine("========================================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread
                showReport(
                    if (approved) "Estresse de memória aprovado" else "Resultado do estresse de memória",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DE LIMITES E RECUPERAÇÃO DA MEMÓRIA NATIVA
    // ==========================================

    private fun testNativeMemoryLimitsAndRecovery() {
        if (analyzing) return

        startLoading(
            "Limites da memória nativa",
            "Validando entradas inválidas, o limite de 64 MB por bloco " +
            "e a recuperação após uma solicitação rejeitada.\n\n" +
            "O teste mantém o pico real próximo de 65 MB e não força " +
            "a alocação total de 128 MB."
        )

        Thread {
            val mb = 1024L * 1024L
            val maxBlockBytes = 64L * mb
            val oversizedBytes = maxBlockBytes + 1L
            val steps = mutableListOf<String>()

            var zeroRejected = false
            var negativeRejected = false
            var oversizedRejected = false
            var maxBlockAccepted = false
            var smallBlockAfterRejectAccepted = false
            var releasedAfterMainTest = -1
            var recoveryAllocationAccepted = false
            var recoveryBlockFreed = false
            var finalBytes = -1L
            var finalBlocks = -1
            var initialMemoryWasEmpty = false
            var ownsTestMemory = false
            var error: String? = null
            var peakBytes = 0L
            val startedAt = SystemClock.elapsedRealtime()

            try {
                val runtime = NativeRuntime.initialize()
                if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
                    throw IllegalStateException(runtime.message)
                }

                val initial = NativeMemoryManager.getInfo()
                if (initial.allocatedBytes != 0L || initial.allocationCount != 0) {
                    throw IllegalStateException(
                        "O teste exige a memória nativa vazia. Foram encontrados " +
                        "${initial.allocationCount} bloco(s) e ${initial.allocatedBytes} bytes. " +
                        "Libere os blocos existentes antes de iniciar."
                    )
                }
                initialMemoryWasEmpty = true
                ownsTestMemory = true
                steps.add("Estado inicial: 0 bytes / 0 blocos - OK")

                // Solicitações inválidas não devem alterar o estado do gerenciador.
                zeroRejected = NativeMemoryManager.allocate(0L) == 0L
                negativeRejected = NativeMemoryManager.allocate(-1L) == 0L
                oversizedRejected = NativeMemoryManager.allocate(oversizedBytes) == 0L

                val afterInvalid = NativeMemoryManager.getInfo()
                val invalidStateUnchanged =
                    afterInvalid.allocatedBytes == 0L && afterInvalid.allocationCount == 0

                steps.add("Tamanho zero rejeitado: ${if (zeroRejected) "SIM" else "NÃO"}")
                steps.add("Tamanho negativo rejeitado: ${if (negativeRejected) "SIM" else "NÃO"}")
                steps.add("Bloco de 64 MB + 1 byte rejeitado: ${if (oversizedRejected) "SIM" else "NÃO"}")
                steps.add("Estado inalterado após entradas inválidas: ${if (invalidStateUnchanged) "SIM" else "NÃO"}")

                if (!zeroRejected || !negativeRejected || !oversizedRejected || !invalidStateUnchanged) {
                    throw IllegalStateException("Uma entrada inválida não foi rejeitada corretamente ou alterou o estado da memória.")
                }

                // Testa o tamanho máximo permitido sem exceder o limite total configurado.
                val maxAddress = NativeMemoryManager.allocate(maxBlockBytes)
                maxBlockAccepted = maxAddress != 0L
                if (!maxBlockAccepted) {
                    throw IllegalStateException(
                        "A alocação de 64 MB não foi aceita. O limite configurado pode estar correto, " +
                        "mas o sistema não disponibilizou memória suficiente para concluir este teste."
                    )
                }

                var current = NativeMemoryManager.getInfo()
                peakBytes = maxOf(peakBytes, current.allocatedBytes)
                val exactMaxStateOk = current.allocatedBytes == maxBlockBytes && current.allocationCount == 1
                steps.add("Bloco de 64 MB aceito: SIM")
                steps.add("Contabilização de 64 MB / 1 bloco: ${if (exactMaxStateOk) "OK" else "FALHA"}")
                if (!exactMaxStateOk) {
                    throw IllegalStateException("A contabilização após a alocação de 64 MB está incorreta.")
                }

                // A solicitação acima de 64 MB deve falhar sem danificar a alocação existente.
                val secondOversized = NativeMemoryManager.allocate(oversizedBytes)
                val stateAfterSecondReject = NativeMemoryManager.getInfo()
                val rejectionPreservedState = secondOversized == 0L &&
                    stateAfterSecondReject.allocatedBytes == maxBlockBytes &&
                    stateAfterSecondReject.allocationCount == 1
                steps.add("Nova solicitação acima de 64 MB rejeitada: ${if (secondOversized == 0L) "SIM" else "NÃO"}")
                steps.add("Alocação existente preservada após rejeição: ${if (rejectionPreservedState) "SIM" else "NÃO"}")
                if (!rejectionPreservedState) {
                    throw IllegalStateException("A rejeição de uma solicitação excessiva alterou o estado existente.")
                }

                // Confirma que o gerenciador continua aceitando alocações válidas.
                val smallAddress = NativeMemoryManager.allocate(1L * mb)
                smallBlockAfterRejectAccepted = smallAddress != 0L
                current = NativeMemoryManager.getInfo()
                peakBytes = maxOf(peakBytes, current.allocatedBytes)
                val combinedStateOk = current.allocatedBytes == 65L * mb && current.allocationCount == 2
                steps.add("Bloco adicional de 1 MB após rejeição: ${if (smallBlockAfterRejectAccepted) "ACEITO" else "REJEITADO"}")
                steps.add("Contabilização combinada de 65 MB / 2 blocos: ${if (combinedStateOk) "OK" else "FALHA"}")
                if (!smallBlockAfterRejectAccepted || !combinedStateOk) {
                    throw IllegalStateException("O gerenciador não se recuperou corretamente após a rejeição.")
                }

                releasedAfterMainTest = NativeMemoryManager.releaseAll()
                current = NativeMemoryManager.getInfo()
                val bulkReleaseOk = releasedAfterMainTest == 2 &&
                    current.allocatedBytes == 0L && current.allocationCount == 0
                steps.add("Liberação em lote: $releasedAfterMainTest bloco(s)")
                steps.add("Estado vazio após liberação: ${if (bulkReleaseOk) "SIM" else "NÃO"}")
                if (!bulkReleaseOk) {
                    throw IllegalStateException("A liberação em lote não deixou a memória vazia.")
                }

                // Teste final de recuperação: alocar e liberar novamente após a limpeza.
                val recoveryAddress = NativeMemoryManager.allocate(1L * mb)
                recoveryAllocationAccepted = recoveryAddress != 0L
                recoveryBlockFreed = recoveryAllocationAccepted && NativeMemoryManager.freeLast()
                val recoveryInfo = NativeMemoryManager.getInfo()
                val recoveryStateOk = recoveryInfo.allocatedBytes == 0L && recoveryInfo.allocationCount == 0
                steps.add("Nova alocação após limpeza: ${if (recoveryAllocationAccepted) "ACEITA" else "REJEITADA"}")
                steps.add("Liberação individual após recuperação: ${if (recoveryBlockFreed) "SIM" else "NÃO"}")
                steps.add("Estado final da recuperação: ${if (recoveryStateOk) "0 bytes / 0 blocos" else "INVÁLIDO"}")
                if (!recoveryAllocationAccepted || !recoveryBlockFreed || !recoveryStateOk) {
                    throw IllegalStateException("O gerenciador não recuperou o funcionamento normal após a limpeza.")
                }
            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: LinkageError) {
                error = "Falha JNI: ${e.message}"
            } finally {
                if (ownsTestMemory) {
                    try {
                        NativeMemoryManager.releaseAll()
                    } catch (_: Exception) {
                    } catch (_: LinkageError) {
                    }
                }
                try {
                    val finalInfo = NativeMemoryManager.getInfo()
                    finalBytes = finalInfo.allocatedBytes
                    finalBlocks = finalInfo.allocationCount
                } catch (_: Exception) {
                    finalBytes = -1L
                    finalBlocks = -1
                } catch (_: LinkageError) {
                    finalBytes = -1L
                    finalBlocks = -1
                }
            }

            val elapsed = SystemClock.elapsedRealtime() - startedAt
            val approved = error == null && initialMemoryWasEmpty &&
                zeroRejected && negativeRejected && oversizedRejected &&
                maxBlockAccepted && smallBlockAfterRejectAccepted &&
                releasedAfterMainTest == 2 && recoveryAllocationAccepted &&
                recoveryBlockFreed && finalBytes == 0L && finalBlocks == 0

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DE LIMITES E RECUPERAÇÃO DA MEMÓRIA NATIVA")
                appendLine("================================================")
                appendLine()
                appendLine("LIMITES CONFIGURADOS")
                appendLine("----------------------------------------")
                appendLine("Máximo por bloco: 64 MB")
                appendLine("Máximo total: 128 MB")
                appendLine("Pico real planejado: 65 MB")
                appendLine("Observação: o limite total de 128 MB não foi saturado para evitar pressão excessiva de memória no aparelho.")
                appendLine()
                appendLine("RESULTADOS")
                appendLine("----------------------------------------")
                steps.forEach { appendLine(it) }
                appendLine()
                appendLine("Pico observado: %.2f MB".format(Locale.US, peakBytes / (1024.0 * 1024.0)))
                appendLine("Blocos liberados na limpeza principal: $releasedAfterMainTest")
                appendLine("Memória final: $finalBytes bytes")
                appendLine("Blocos finais: $finalBlocks")
                appendLine("Tempo total: $elapsed ms")
                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("----------------------------------------")
                    appendLine(error)
                }
                appendLine()
                appendLine("================================================")
                appendLine("RESULTADO: ${if (approved) "APROVADO" else "REPROVADO"}")
                appendLine("================================================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread
                showReport(
                    if (approved) "Limites de memória aprovados" else "Resultado do teste de limites",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DE CAPACIDADE MÁXIMA DE ALOCAÇÕES NATIVAS
    // ==========================================

    private fun testNativeMemoryAllocationCapacity() {
        if (analyzing) return

        val maxAllocations = 4096
        val blockBytes = 1024L
        val recoveryCount = 32

        startLoading(
            "Capacidade máxima da memória",
            "Testando até 4.096 blocos nativos de 1 KB (aproximadamente 4 MB).\n\n" +
                "O teste verifica a rejeição do bloco 4.097, libera alguns blocos " +
                "e confirma se as posições liberadas podem ser reutilizadas."
        )

        Thread {
            val steps = mutableListOf<String>()
            var initialEmpty = false
            var accepted = 0
            var rejected4097 = false
            var countAtLimit = -1
            var bytesAtLimit = -1L
            var preservedAtLimit = false
            var individualFreed = 0
            var reallocated = 0
            var releaseAllCount = -1
            var finalBytes = -1L
            var finalBlocks = -1
            var peakBytes = 0L
            var error: String? = null
            var ownsTestMemory = false
            val startedAt = SystemClock.elapsedRealtime()

            try {
                val runtime = NativeRuntime.initialize()
                if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
                    throw IllegalStateException(runtime.message)
                }

                val initial = NativeMemoryManager.getInfo()
                if (initial.allocatedBytes != 0L || initial.allocationCount != 0) {
                    throw IllegalStateException(
                        "O teste exige a memória nativa vazia. Foram encontrados " +
                            "${initial.allocationCount} bloco(s) e ${initial.allocatedBytes} bytes. " +
                            "Libere os blocos existentes antes de iniciar."
                    )
                }
                initialEmpty = true
                ownsTestMemory = true
                steps.add("Estado inicial: 0 bytes / 0 blocos - OK")

                // Cada bloco tem apenas 1 KB: 4.096 blocos totalizam cerca de 4 MB.
                while (accepted < maxAllocations) {
                    val address = NativeMemoryManager.allocate(blockBytes)
                    if (address == 0L) break
                    accepted++
                    if (accepted % 512 == 0) {
                        val info = NativeMemoryManager.getInfo()
                        peakBytes = maxOf(peakBytes, info.allocatedBytes)
                    }
                }

                val atLimit = NativeMemoryManager.getInfo()
                countAtLimit = atLimit.allocationCount
                bytesAtLimit = atLimit.allocatedBytes
                peakBytes = maxOf(peakBytes, bytesAtLimit)
                val reachedLimit = accepted == maxAllocations &&
                    countAtLimit == maxAllocations &&
                    bytesAtLimit == maxAllocations * blockBytes
                steps.add("Blocos aceitos: $accepted / $maxAllocations")
                steps.add("Contabilização no limite: $countAtLimit bloco(s) / $bytesAtLimit bytes")
                steps.add("Capacidade de 4.096 blocos atingida: ${if (reachedLimit) "SIM" else "NÃO"}")
                if (!reachedLimit) {
                    throw IllegalStateException(
                        "A capacidade máxima não foi atingida. O gerenciador aceitou " +
                            "$accepted bloco(s) e registrou ${atLimit.allocationCount}. " +
                            "Pode haver limite adicional ou falta de memória."
                    )
                }

                // A solicitação 4.097 deve ser recusada sem alterar o estado.
                val extraAddress = NativeMemoryManager.allocate(blockBytes)
                val afterExtra = NativeMemoryManager.getInfo()
                rejected4097 = extraAddress == 0L
                preservedAtLimit = afterExtra.allocationCount == maxAllocations &&
                    afterExtra.allocatedBytes == maxAllocations * blockBytes
                steps.add("Alocação 4.097 rejeitada: ${if (rejected4097) "SIM" else "NÃO"}")
                steps.add("Estado preservado após rejeição: ${if (preservedAtLimit) "SIM" else "NÃO"}")
                if (!rejected4097 || !preservedAtLimit) {
                    throw IllegalStateException("O limite de alocações não foi aplicado corretamente.")
                }

                // Libera 32 blocos e confirma que 32 novas alocações são aceitas.
                repeat(recoveryCount) {
                    if (NativeMemoryManager.freeLast()) individualFreed++ else return@repeat
                }
                val afterIndividual = NativeMemoryManager.getInfo()
                val individualStateOk = individualFreed == recoveryCount &&
                    afterIndividual.allocationCount == maxAllocations - recoveryCount &&
                    afterIndividual.allocatedBytes == (maxAllocations - recoveryCount) * blockBytes
                steps.add("Liberações individuais: $individualFreed / $recoveryCount")
                steps.add("Contabilização após liberações: ${afterIndividual.allocationCount} bloco(s) / ${afterIndividual.allocatedBytes} bytes")
                if (!individualStateOk) {
                    throw IllegalStateException("As liberações individuais não produziram o estado esperado.")
                }

                repeat(recoveryCount) {
                    if (NativeMemoryManager.allocate(blockBytes) != 0L) reallocated++ else return@repeat
                }
                val afterReallocation = NativeMemoryManager.getInfo()
                val reallocationStateOk = reallocated == recoveryCount &&
                    afterReallocation.allocationCount == maxAllocations &&
                    afterReallocation.allocatedBytes == maxAllocations * blockBytes
                peakBytes = maxOf(peakBytes, afterReallocation.allocatedBytes)
                steps.add("Novas alocações após liberar espaço: $reallocated / $recoveryCount")
                steps.add("Capacidade restaurada: ${if (reallocationStateOk) "SIM" else "NÃO"}")
                if (!reallocationStateOk) {
                    throw IllegalStateException("O gerenciador não reutilizou corretamente os espaços liberados.")
                }

                releaseAllCount = NativeMemoryManager.releaseAll()
                val afterCleanup = NativeMemoryManager.getInfo()
                val cleanupOk = releaseAllCount == maxAllocations &&
                    afterCleanup.allocatedBytes == 0L && afterCleanup.allocationCount == 0
                steps.add("Liberação em lote: $releaseAllCount bloco(s)")
                steps.add("Estado vazio após limpeza: ${if (cleanupOk) "SIM" else "NÃO"}")
                if (!cleanupOk) {
                    throw IllegalStateException("A limpeza em lote não removeu todos os blocos.")
                }
            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: LinkageError) {
                error = "Falha JNI: ${e.message}"
            } finally {
                if (ownsTestMemory) {
                    try {
                        NativeMemoryManager.releaseAll()
                    } catch (_: Exception) {
                    } catch (_: LinkageError) {
                    }
                }
                try {
                    val finalInfo = NativeMemoryManager.getInfo()
                    finalBytes = finalInfo.allocatedBytes
                    finalBlocks = finalInfo.allocationCount
                } catch (_: Exception) {
                    finalBytes = -1L
                    finalBlocks = -1
                } catch (_: LinkageError) {
                    finalBytes = -1L
                    finalBlocks = -1
                }
            }

            val elapsed = SystemClock.elapsedRealtime() - startedAt
            val approved = error == null && initialEmpty &&
                accepted == maxAllocations && rejected4097 && preservedAtLimit &&
                individualFreed == recoveryCount && reallocated == recoveryCount &&
                releaseAllCount == maxAllocations && finalBytes == 0L && finalBlocks == 0

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DE CAPACIDADE MÁXIMA DA MEMÓRIA NATIVA")
                appendLine("================================================")
                appendLine()
                appendLine("CONFIGURAÇÃO")
                appendLine("----------------------------------------")
                appendLine("Limite configurado: 4.096 blocos")
                appendLine("Tamanho por bloco: 1.024 bytes")
                appendLine("Memória máxima deste teste: 4 MB")
                appendLine("Liberações para recuperação: $recoveryCount")
                appendLine()
                appendLine("RESULTADOS")
                appendLine("----------------------------------------")
                steps.forEach { appendLine(it) }
                appendLine()
                appendLine("Pico observado: $peakBytes bytes")
                appendLine("Tempo total: $elapsed ms")
                appendLine("Memória final: $finalBytes bytes")
                appendLine("Blocos finais: $finalBlocks")
                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("----------------------------------------")
                    appendLine(error)
                }
                appendLine()
                appendLine("================================================")
                appendLine("RESULTADO: ${if (approved) "APROVADO" else "REPROVADO"}")
                appendLine("================================================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread
                showReport(
                    if (approved) "Capacidade de memória aprovada" else "Resultado do teste de capacidade",
                    report,
                    false
                )
            }
        }.start()
    }


    // ==========================================
    // TESTE DO LIMITE TOTAL DE MEMÓRIA NATIVA
    // ==========================================

    private fun confirmNativeMemoryTotalLimitTest() {
        if (analyzing) return

        AlertDialog.Builder(this)
            .setTitle("Teste de memória nativa — 128 MB")
            .setMessage(
                "Este teste tentará reservar até 128 MB de memória nativa " +
                    "em 32 blocos de 4 MB.\n\n" +
                    "A memória será liberada automaticamente ao final, inclusive " +
                    "se ocorrer uma falha. Feche outros aplicativos antes de continuar.\n\n" +
                    "Deseja iniciar?"
            )
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Iniciar") { _, _ ->
                testNativeMemoryTotalLimit()
            }
            .show()
    }

    private fun testNativeMemoryTotalLimit() {
        if (analyzing) return

        val totalLimitBytes = 128L * 1024L * 1024L
        val blockBytes = 4L * 1024L * 1024L
        val expectedBlocks = (totalLimitBytes / blockBytes).toInt()

        startLoading(
            "Testando limite de 128 MB",
            "Alocando até 32 blocos de 4 MB. A memória será liberada ao terminar."
        )

        Thread {
            val steps = mutableListOf<String>()
            var initialEmpty = false
            var accepted = 0
            var countAtLimit = -1
            var bytesAtLimit = -1L
            var extraRejected = false
            var statePreserved = false
            var freedForRecovery = false
            var recoveryAccepted = false
            var recoveryStateOk = false
            var releaseAllCount = -1
            var finalBytes = -1L
            var finalBlocks = -1
            var peakBytes = 0L
            var error: String? = null
            var ownsTestMemory = false
            val startedAt = SystemClock.elapsedRealtime()

            try {
                val runtime = NativeRuntime.initialize()
                if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
                    throw IllegalStateException(runtime.message)
                }

                val initial = NativeMemoryManager.getInfo()
                if (initial.allocatedBytes != 0L || initial.allocationCount != 0) {
                    throw IllegalStateException(
                        "O teste exige a memória nativa vazia. Foram encontrados " +
                            "${initial.allocationCount} bloco(s) e ${initial.allocatedBytes} bytes. " +
                            "Libere os blocos existentes antes de iniciar."
                    )
                }
                initialEmpty = true
                ownsTestMemory = true
                steps.add("Estado inicial: 0 bytes / 0 blocos - OK")

                // Cada bloco respeita o limite individual de 64 MB.
                while (accepted < expectedBlocks) {
                    val address = NativeMemoryManager.allocate(blockBytes)
                    if (address == 0L) break
                    accepted++

                    if (accepted % 4 == 0 || accepted == expectedBlocks) {
                        val info = NativeMemoryManager.getInfo()
                        peakBytes = maxOf(peakBytes, info.allocatedBytes)
                    }
                }

                val atLimit = NativeMemoryManager.getInfo()
                countAtLimit = atLimit.allocationCount
                bytesAtLimit = atLimit.allocatedBytes
                peakBytes = maxOf(peakBytes, bytesAtLimit)

                val reachedLimit = accepted == expectedBlocks &&
                    countAtLimit == expectedBlocks &&
                    bytesAtLimit == totalLimitBytes

                steps.add("Blocos aceitos: $accepted / $expectedBlocks")
                steps.add("Contabilização no limite: $countAtLimit bloco(s) / $bytesAtLimit bytes")
                steps.add("Limite total de 128 MB atingido: ${if (reachedLimit) "SIM" else "NÃO"}")

                if (!reachedLimit) {
                    throw IllegalStateException(
                        "Não foi possível atingir 128 MB. Foram aceitos $accepted bloco(s), " +
                            "com ${atLimit.allocatedBytes} bytes contabilizados. " +
                            "O dispositivo pode não ter memória disponível suficiente."
                    )
                }

                // A menor solicitação válida também deve ser rejeitada quando o total está cheio.
                val extraAddress = NativeMemoryManager.allocate(1L)
                val afterExtra = NativeMemoryManager.getInfo()
                extraRejected = extraAddress == 0L
                statePreserved = afterExtra.allocationCount == expectedBlocks &&
                    afterExtra.allocatedBytes == totalLimitBytes

                steps.add("Alocação adicional de 1 byte rejeitada: ${if (extraRejected) "SIM" else "NÃO"}")
                steps.add("Estado preservado após rejeição: ${if (statePreserved) "SIM" else "NÃO"}")

                if (!extraRejected || !statePreserved) {
                    throw IllegalStateException(
                        "O limite total não foi aplicado corretamente ou o estado foi alterado."
                    )
                }

                // Libera um bloco de 4 MB e tenta recuperá-lo com uma alocação de mesmo tamanho.
                freedForRecovery = NativeMemoryManager.freeLast()
                val afterFree = NativeMemoryManager.getInfo()
                val freeStateOk = freedForRecovery &&
                    afterFree.allocationCount == expectedBlocks - 1 &&
                    afterFree.allocatedBytes == totalLimitBytes - blockBytes

                steps.add("Liberação individual de 4 MB: ${if (freedForRecovery) "SIM" else "NÃO"}")
                if (!freeStateOk) {
                    throw IllegalStateException("A liberação individual não produziu o estado esperado.")
                }

                recoveryAccepted = NativeMemoryManager.allocate(blockBytes) != 0L
                val afterRecovery = NativeMemoryManager.getInfo()
                recoveryStateOk = recoveryAccepted &&
                    afterRecovery.allocationCount == expectedBlocks &&
                    afterRecovery.allocatedBytes == totalLimitBytes

                peakBytes = maxOf(peakBytes, afterRecovery.allocatedBytes)
                steps.add("Nova alocação de 4 MB após liberação: ${if (recoveryAccepted) "SIM" else "NÃO"}")
                steps.add("Limite de 128 MB restaurado: ${if (recoveryStateOk) "SIM" else "NÃO"}")

                if (!recoveryStateOk) {
                    throw IllegalStateException("A recuperação da memória liberada falhou.")
                }

                releaseAllCount = NativeMemoryManager.releaseAll()
                val afterCleanup = NativeMemoryManager.getInfo()
                val cleanupOk = releaseAllCount == expectedBlocks &&
                    afterCleanup.allocatedBytes == 0L &&
                    afterCleanup.allocationCount == 0

                steps.add("Liberação em lote: $releaseAllCount bloco(s)")
                steps.add("Estado vazio após limpeza: ${if (cleanupOk) "SIM" else "NÃO"}")

                if (!cleanupOk) {
                    throw IllegalStateException("A liberação em lote não removeu todas as alocações.")
                }
            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: OutOfMemoryError) {
                error = "Memória insuficiente para concluir o teste: ${e.message ?: "OutOfMemoryError"}"
            } catch (e: LinkageError) {
                error = "Falha JNI: ${e.message}"
            } finally {
                if (ownsTestMemory) {
                    try {
                        NativeMemoryManager.releaseAll()
                    } catch (_: Exception) {
                    } catch (_: LinkageError) {
                    }
                }
                try {
                    val finalInfo = NativeMemoryManager.getInfo()
                    finalBytes = finalInfo.allocatedBytes
                    finalBlocks = finalInfo.allocationCount
                } catch (_: Exception) {
                    finalBytes = -1L
                    finalBlocks = -1
                } catch (_: LinkageError) {
                    finalBytes = -1L
                    finalBlocks = -1
                }
            }

            val elapsed = SystemClock.elapsedRealtime() - startedAt
            val approved = error == null && initialEmpty &&
                accepted == expectedBlocks && countAtLimit == expectedBlocks &&
                bytesAtLimit == totalLimitBytes && extraRejected && statePreserved &&
                freedForRecovery && recoveryAccepted && recoveryStateOk &&
                releaseAllCount == expectedBlocks && finalBytes == 0L && finalBlocks == 0

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DO LIMITE TOTAL DA MEMÓRIA NATIVA")
                appendLine("================================================")
                appendLine()
                appendLine("CONFIGURAÇÃO")
                appendLine("----------------------------------------")
                appendLine("Limite total configurado: 134.217.728 bytes (128 MB)")
                appendLine("Tamanho por bloco: 4.194.304 bytes (4 MB)")
                appendLine("Blocos necessários: $expectedBlocks")
                appendLine("Limite individual por bloco: 64 MB")
                appendLine()
                appendLine("RESULTADOS")
                appendLine("----------------------------------------")
                steps.forEach { appendLine(it) }
                appendLine()
                appendLine("Pico observado: $peakBytes bytes")
                appendLine("Tempo total: $elapsed ms")
                appendLine("Memória final: $finalBytes bytes")
                appendLine("Blocos finais: $finalBlocks")
                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("----------------------------------------")
                    appendLine(error)
                }
                appendLine()
                appendLine("================================================")
                appendLine("RESULTADO: ${if (approved) "APROVADO" else "REPROVADO"}")
                appendLine("================================================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread
                showReport(
                    if (approved) "Limite total de memória aprovado" else "Resultado do teste de 128 MB",
                    report,
                    false
                )
            }
        }.start()
    }


    // ==========================================
    // TESTE DE CONCORRÊNCIA DA MEMÓRIA NATIVA
    // ==========================================

    private fun testNativeMemoryConcurrency() {
        if (analyzing) return

        val workerCount = 8
        val iterationsPerWorker = 1_000
        val blockSizes = longArrayOf(
            256L, 512L, 1_024L, 2_048L,
            4_096L, 8_192L, 16_384L, 32_768L
        )
        val expectedOperations = workerCount * iterationsPerWorker

        startLoading(
            "Estresse JNI da memória",
            "Inicializando libpesnative.so e executando 8 workers simultâneos. " +
                "Cada worker fará 1.000 operações diretas de alocação, gravação, " +
                "verificação e liberação JNI."
        )

        Thread {
            val startedAt = SystemClock.elapsedRealtime()
            val ready = CountDownLatch(workerCount)
            val startGate = CountDownLatch(1)
            val done = CountDownLatch(workerCount)

            val allocationsOk = AtomicInteger(0)
            val fillsOk = AtomicInteger(0)
            val verifiesOk = AtomicInteger(0)
            val freesOk = AtomicInteger(0)
            val allocationFailures = AtomicInteger(0)
            val operationFailures = AtomicInteger(0)
            val freeFailures = AtomicInteger(0)
            val activeWorkers = AtomicInteger(0)
            val peakActiveWorkers = AtomicInteger(0)
            val exceptions = ConcurrentLinkedQueue<String>()
            val liveAddresses = ConcurrentLinkedQueue<Long>()

            var runtimeLoaded = false
            var initialEmpty = false
            var completedWorkers = 0
            var timedOut = false
            var cleanupCount = 0
            var finalBytes = -1L
            var finalBlocks = -1
            var error: String? = null

            try {
                // Não confiar no estado anterior: carregar e validar neste fluxo.
                val runtimeInfo = NativeRuntime.initialize()
                runtimeLoaded =
                    runtimeInfo.state == NativeRuntime.RuntimeState.LOADED &&
                    NativeRuntime.isLoaded()

                if (!runtimeLoaded) {
                    throw IllegalStateException(
                        "A inicialização não confirmou o carregamento de libpesnative.so. " +
                            "Estado: ${runtimeInfo.state}. " +
                            "Mensagem: ${runtimeInfo.message}. " +
                            "isLoaded(): ${NativeRuntime.isLoaded()}"
                    )
                }

                val initialInfo = NativeMemoryManager.getInfo()
                if (initialInfo.allocatedBytes != 0L ||
                    initialInfo.allocationCount != 0
                ) {
                    throw IllegalStateException(
                        "O teste exige memória nativa vazia. Estado encontrado: " +
                            "${initialInfo.allocatedBytes} bytes / " +
                            "${initialInfo.allocationCount} blocos. " +
                            "Libere os blocos antes de executar o teste."
                    )
                }
                initialEmpty = true

                repeat(workerCount) { workerIndex ->
                    Thread({
                        var countedActive = false
                        try {
                            ready.countDown()
                            if (!startGate.await(15, TimeUnit.SECONDS)) {
                                exceptions.add(
                                    "Worker ${workerIndex + 1}: tempo esgotado aguardando o início."
                                )
                                return@Thread
                            }

                            val active = activeWorkers.incrementAndGet()
                            countedActive = true
                            while (true) {
                                val peak = peakActiveWorkers.get()
                                if (active <= peak ||
                                    peakActiveWorkers.compareAndSet(peak, active)
                                ) break
                            }

                            repeat(iterationsPerWorker) { iteration ->
                                val size = blockSizes[
                                    (workerIndex + iteration) % blockSizes.size
                                ]
                                val seed = (workerIndex + 1) * 100_003 + iteration

                                // Chamadas diretas ao NativeRuntime: sem o lock do NativeMemoryManager.
                                val address = NativeRuntime.allocate(size)
                                if (address == 0L) {
                                    allocationFailures.incrementAndGet()
                                    exceptions.add(
                                        "Worker ${workerIndex + 1}, operação ${iteration + 1}: alocação JNI falhou."
                                    )
                                    return@repeat
                                }

                                allocationsOk.incrementAndGet()
                                liveAddresses.add(address)

                                try {
                                    val filled = NativeRuntime.fillMemoryPattern(
                                        address, size, seed
                                    )
                                    if (filled) {
                                        fillsOk.incrementAndGet()
                                    } else {
                                        operationFailures.incrementAndGet()
                                        exceptions.add(
                                            "Worker ${workerIndex + 1}, operação ${iteration + 1}: gravação do padrão falhou."
                                        )
                                    }

                                    if (filled) {
                                        val verified = NativeRuntime.verifyMemoryPattern(
                                            address, size, seed
                                        )
                                        if (verified) {
                                            verifiesOk.incrementAndGet()
                                        } else {
                                            operationFailures.incrementAndGet()
                                            exceptions.add(
                                                "Worker ${workerIndex + 1}, operação ${iteration + 1}: verificação do padrão falhou."
                                            )
                                        }
                                    }
                                } finally {
                                    if (NativeRuntime.free(address)) {
                                        freesOk.incrementAndGet()
                                        liveAddresses.remove(address)
                                    } else {
                                        freeFailures.incrementAndGet()
                                        exceptions.add(
                                            "Worker ${workerIndex + 1}, operação ${iteration + 1}: liberação JNI falhou."
                                        )
                                    }
                                }

                                if (iteration % 8 == 0) Thread.yield()
                            }
                        } catch (e: Exception) {
                            exceptions.add(
                                "Worker ${workerIndex + 1}: ${e.message ?: e.javaClass.simpleName}"
                            )
                        } catch (e: LinkageError) {
                            exceptions.add(
                                "Worker ${workerIndex + 1}: erro JNI - ${e.message}"
                            )
                        } finally {
                            if (countedActive) activeWorkers.decrementAndGet()
                            done.countDown()
                        }
                    }, "PesJniMemoryWorker-${workerIndex + 1}").start()
                }

                if (!ready.await(15, TimeUnit.SECONDS)) {
                    throw IllegalStateException(
                        "Nem todos os 8 workers ficaram prontos."
                    )
                }

                startGate.countDown()
                timedOut = !done.await(90, TimeUnit.SECONDS)
                completedWorkers = workerCount - done.count.toInt()

                if (timedOut) {
                    throw IllegalStateException(
                        "Tempo limite de 90 segundos aguardando os workers."
                    )
                }
            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
                startGate.countDown()
            } catch (e: LinkageError) {
                error = "Falha JNI: ${e.message}"
                startGate.countDown()
            } finally {
                // Só limpar depois de todos os workers terminarem; não liberar memória
                // que ainda possa estar sendo usada por uma thread ativa.
                if (!timedOut && runtimeLoaded) {
                    liveAddresses.toList().forEach { address ->
                        try {
                            if (NativeRuntime.free(address)) {
                                cleanupCount++
                                liveAddresses.remove(address)
                            }
                        } catch (e: Exception) {
                            if (error == null) {
                                error = "Falha na limpeza de um bloco: ${e.message}"
                            }
                        } catch (e: LinkageError) {
                            if (error == null) {
                                error = "Falha JNI durante a limpeza: ${e.message}"
                            }
                        }
                    }

                    try {
                        val finalInfo = NativeMemoryManager.getInfo()
                        finalBytes = finalInfo.allocatedBytes
                        finalBlocks = finalInfo.allocationCount
                    } catch (e: Exception) {
                        if (error == null) {
                            error = "Não foi possível consultar a memória final: ${e.message}"
                        }
                    } catch (e: LinkageError) {
                        if (error == null) {
                            error = "Falha JNI ao consultar a memória final: ${e.message}"
                        }
                    }
                }
            }

            val approved = error == null && runtimeLoaded && initialEmpty &&
                !timedOut && completedWorkers == workerCount &&
                allocationsOk.get() == expectedOperations &&
                fillsOk.get() == expectedOperations &&
                verifiesOk.get() == expectedOperations &&
                freesOk.get() == expectedOperations &&
                allocationFailures.get() == 0 &&
                operationFailures.get() == 0 &&
                freeFailures.get() == 0 &&
                exceptions.isEmpty() &&
                peakActiveWorkers.get() >= 2 &&
                finalBytes == 0L && finalBlocks == 0

            val elapsed = SystemClock.elapsedRealtime() - startedAt
            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DE ESTRESSE JNI DA MEMÓRIA")
                appendLine("================================================")
                appendLine()
                appendLine("CONFIGURAÇÃO")
                appendLine("----------------------------------------")
                appendLine("Biblioteca nativa carregada: ${if (runtimeLoaded) "SIM" else "NÃO"}")
                appendLine("Workers solicitados: $workerCount")
                appendLine("Ciclos por worker: $iterationsPerWorker")
                appendLine("Operações esperadas: $expectedOperations")
                appendLine("Tamanhos dos blocos: ${blockSizes.first()} a ${blockSizes.last()} bytes")
                appendLine("Chamadas: allocate / fillPattern / verifyPattern / free")
                appendLine("Acesso: NativeRuntime direto, sem sincronização Kotlin do gerenciador")
                appendLine()
                appendLine("RESULTADOS")
                appendLine("----------------------------------------")
                appendLine("Estado inicial vazio: ${if (initialEmpty) "SIM" else "NÃO"}")
                appendLine("Workers concluídos: $completedWorkers / $workerCount")
                appendLine("Pico de workers simultaneamente ativos: ${peakActiveWorkers.get()}")
                appendLine("Alocações JNI: ${allocationsOk.get()} / $expectedOperations")
                appendLine("Gravações de padrão: ${fillsOk.get()} / $expectedOperations")
                appendLine("Verificações de padrão: ${verifiesOk.get()} / $expectedOperations")
                appendLine("Liberações JNI: ${freesOk.get()} / $expectedOperations")
                appendLine("Falhas de alocação: ${allocationFailures.get()}")
                appendLine("Falhas de gravação/verificação: ${operationFailures.get()}")
                appendLine("Falhas de liberação: ${freeFailures.get()}")
                appendLine("Blocos recuperados na limpeza: $cleanupCount")
                appendLine("Endereços pendentes após limpeza: ${liveAddresses.size}")
                appendLine("Memória final: $finalBytes bytes")
                appendLine("Blocos finais: $finalBlocks")
                appendLine("Tempo total: $elapsed ms")
                if (exceptions.isNotEmpty()) {
                    appendLine()
                    appendLine("DETALHES DAS FALHAS")
                    appendLine("----------------------------------------")
                    exceptions.take(20).forEach { appendLine(it) }
                }
                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("----------------------------------------")
                    appendLine(error)
                }
                appendLine()
                appendLine("================================================")
                appendLine("RESULTADO: ${if (approved) "APROVADO" else "REPROVADO"}")
                appendLine("================================================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread
                showReport(
                    if (approved) "Concorrência JNI aprovada" else "Resultado da concorrência JNI",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DE INTEGRIDADE E LIBERAÇÃO INDIVIDUAL
    // ==========================================

    private fun testNativeMemoryIntegrity() {
        if (analyzing) return

        data class TestBlock(val address: Long, val size: Long, val seed: Int)
        val sizes = longArrayOf(256L, 512L, 1024L, 2048L, 4096L, 8192L, 16384L, 32768L)
        val initialCount = 64
        val releaseCount = 32
        val replacementCount = 32

        startLoading(
            "Teste de integridade da memória nativa",
            "Gravando padrões nos blocos, liberando endereços alternados e verificando os dados restantes."
        )

        Thread {
            val startedAt = SystemClock.elapsedRealtime()
            val live = ArrayList<TestBlock>()
            var initialAllocations = 0
            var initialPatternsWritten = 0
            var initialPatternsVerified = 0
            var individualReleases = 0
            var doubleFreeRejected = false
            var survivorsVerified = 0
            var replacementsAllocated = 0
            var replacementsWritten = 0
            var allFinalPatternsVerified = false
            var expectedBytes = 0L
            var cleanupCount = -1
            var finalBytes = -1L
            var finalBlocks = -1
            var error: String? = null

            try {
                val runtime = NativeRuntime.initialize()
                if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
                    throw IllegalStateException(runtime.message)
                }
                val before = NativeMemoryManager.getInfo()
                if (before.allocatedBytes != 0L || before.allocationCount != 0) {
                    throw IllegalStateException("O teste exige memória vazia: ${before.allocatedBytes} bytes / ${before.allocationCount} blocos.")
                }

                repeat(initialCount) { index ->
                    val size = sizes[index % sizes.size]
                    val seed = index + 101
                    val address = NativeMemoryManager.allocate(size)
                    if (address == 0L) throw IllegalStateException("Falha na alocação inicial ${index + 1}.")
                    initialAllocations++
                    if (!NativeRuntime.fillMemoryPattern(address, size, seed)) {
                        throw IllegalStateException("Falha ao gravar padrão no bloco ${index + 1}.")
                    }
                    initialPatternsWritten++
                    live.add(TestBlock(address, size, seed))
                }

                live.forEachIndexed { index, block ->
                    if (!NativeRuntime.verifyMemoryPattern(block.address, block.size, block.seed)) {
                        throw IllegalStateException("Integridade inicial divergente no bloco ${index + 1}.")
                    }
                    initialPatternsVerified++
                }

                val releasedAddresses = ArrayList<Long>()
                val survivors = ArrayList<TestBlock>()
                live.forEachIndexed { index, block ->
                    if (index % 2 == 0) {
                        if (!NativeMemoryManager.free(block.address)) {
                            throw IllegalStateException("Falha na liberação individual do bloco ${index + 1}.")
                        }
                        individualReleases++
                        releasedAddresses.add(block.address)
                    } else {
                        survivors.add(block)
                    }
                }
                live.clear()
                live.addAll(survivors)

                if (releasedAddresses.isNotEmpty()) {
                    doubleFreeRejected = !NativeRuntime.free(releasedAddresses.first())
                    if (!doubleFreeRejected) throw IllegalStateException("A segunda liberação de um endereço foi aceita indevidamente.")
                }

                live.forEachIndexed { index, block ->
                    if (!NativeRuntime.verifyMemoryPattern(block.address, block.size, block.seed)) {
                        throw IllegalStateException("Dados alterados após liberações no bloco sobrevivente ${index + 1}.")
                    }
                    survivorsVerified++
                }

                repeat(replacementCount) { index ->
                    val size = sizes[(index * 3 + 2) % sizes.size]
                    val seed = index + 1001
                    val address = NativeMemoryManager.allocate(size)
                    if (address == 0L) throw IllegalStateException("Falha na nova alocação ${index + 1}.")
                    replacementsAllocated++
                    if (!NativeRuntime.fillMemoryPattern(address, size, seed)) {
                        throw IllegalStateException("Falha ao gravar padrão na nova alocação ${index + 1}.")
                    }
                    replacementsWritten++
                    live.add(TestBlock(address, size, seed))
                }

                var verified = 0
                live.forEachIndexed { index, block ->
                    if (!NativeRuntime.verifyMemoryPattern(block.address, block.size, block.seed)) {
                        throw IllegalStateException("Integridade final divergente no bloco ativo ${index + 1}.")
                    }
                    verified++
                }
                allFinalPatternsVerified = verified == live.size && live.size == 64
                if (!allFinalPatternsVerified) throw IllegalStateException("Nem todos os padrões finais foram verificados.")

                val info = NativeMemoryManager.getInfo()
                expectedBytes = live.sumOf { it.size }
                if (info.allocationCount != live.size || info.allocatedBytes != expectedBytes) {
                    throw IllegalStateException("Contadores divergentes: esperado ${live.size} blocos / $expectedBytes bytes; recebido ${info.allocationCount} / ${info.allocatedBytes}.")
                }
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } catch (e: LinkageError) {
                error = "Falha JNI: ${e.message}"
            } finally {
                try {
                    cleanupCount = NativeMemoryManager.releaseAll()
                } catch (e: Exception) {
                    if (error == null) error = "Falha na limpeza: ${e.message}"
                } catch (e: LinkageError) {
                    if (error == null) error = "Falha JNI durante a limpeza: ${e.message}"
                }
                try {
                    val finalInfo = NativeMemoryManager.getInfo()
                    finalBytes = finalInfo.allocatedBytes
                    finalBlocks = finalInfo.allocationCount
                } catch (e: Exception) {
                    if (error == null) error = "Falha ao consultar estado final: ${e.message}"
                } catch (e: LinkageError) {
                    if (error == null) error = "Falha JNI ao consultar estado final: ${e.message}"
                }
            }

            val approved = error == null && initialAllocations == initialCount &&
                initialPatternsWritten == initialCount && initialPatternsVerified == initialCount &&
                individualReleases == releaseCount && doubleFreeRejected &&
                survivorsVerified == releaseCount && replacementsAllocated == replacementCount &&
                replacementsWritten == replacementCount && allFinalPatternsVerified &&
                finalBytes == 0L && finalBlocks == 0
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DE INTEGRIDADE E LIBERAÇÃO INDIVIDUAL DA MEMÓRIA NATIVA")
                appendLine("================================================")
                appendLine()
                appendLine("CONFIGURAÇÃO")
                appendLine("----------------------------------------")
                appendLine("Blocos iniciais: $initialCount")
                appendLine("Tamanhos: 256 bytes a 32 KB")
                appendLine("Liberação: endereços alternados (fora da ordem LIFO)")
                appendLine("Novas alocações: $replacementCount")
                appendLine()
                appendLine("RESULTADOS")
                appendLine("----------------------------------------")
                appendLine("Alocações iniciais: $initialAllocations / $initialCount")
                appendLine("Padrões gravados: $initialPatternsWritten / $initialCount")
                appendLine("Padrões verificados inicialmente: $initialPatternsVerified / $initialCount")
                appendLine("Liberações individuais: $individualReleases / $releaseCount")
                appendLine("Segunda liberação rejeitada: ${if (doubleFreeRejected) "SIM" else "NÃO"}")
                appendLine("Blocos sobreviventes íntegros: $survivorsVerified / $releaseCount")
                appendLine("Novas alocações: $replacementsAllocated / $replacementCount")
                appendLine("Padrões gravados nas novas alocações: $replacementsWritten / $replacementCount")
                appendLine("Integridade de todos os blocos finais: ${if (allFinalPatternsVerified) "APROVADA" else "REPROVADA"}")
                appendLine("Bytes esperados antes da limpeza: $expectedBytes")
                appendLine("Blocos liberados na limpeza: $cleanupCount")
                appendLine("Memória final: $finalBytes bytes")
                appendLine("Blocos finais: $finalBlocks")
                appendLine("Tempo total: $elapsed ms")
                if (error != null) { appendLine(); appendLine("ERRO"); appendLine("----------------------------------------"); appendLine(error) }
                appendLine()
                appendLine("OBSERVAÇÃO TÉCNICA")
                appendLine("----------------------------------------")
                appendLine("Os padrões são gravados e verificados no próprio bloco nativo por JNI, sob o mutex do gerenciador. O teste verifica integridade dos dados enquanto os blocos permanecem alocados e rejeição de endereço já liberado; não mede fragmentação física do heap.")
                appendLine()
                appendLine("================================================")
                appendLine("RESULTADO: ${if (approved) "APROVADO" else "REPROVADO"}")
                appendLine("================================================")
            }
            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread
                showReport(if (approved) "Integridade da memória aprovada" else "Resultado do teste de integridade", report, false)
            }
        }.start()
    }

    // ==========================================
    // TESTE DE FRAGMENTAÇÃO LÓGICA / REUTILIZAÇÃO
    // ==========================================

    private fun testNativeMemoryFragmentation() {
        if (analyzing) return

        val blockSizes = longArrayOf(
            256L, 512L, 1024L, 2048L, 4096L, 8192L, 16384L, 32768L
        )
        val initialBlocks = 64
        val blocksToRelease = 32
        val replacementBlocks = 32

        startLoading(
            "Teste de fragmentação da memória nativa",
            "Alocando blocos de tamanhos variados, liberando parte deles " +
                "e realizando novas alocações. Aguarde."
        )

        Thread {
            val startedAt = SystemClock.elapsedRealtime()
            val liveSizes = ArrayList<Long>()
            var initialEmpty = false
            var initialAllocations = 0
            var releasedBlocks = 0
            var replacementAllocations = 0
            var expectedBytesAfterRelease = -1L
            var expectedBytesAfterReplacement = -1L
            var releaseStateCorrect = false
            var replacementStateCorrect = false
            var cleanupCount = -1
            var finalBytes = -1L
            var finalBlocks = -1
            var error: String? = null

            try {
                val runtime = NativeRuntime.initialize()
                if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
                    throw IllegalStateException(runtime.message)
                }

                val initial = NativeMemoryManager.getInfo()
                if (initial.allocatedBytes != 0L || initial.allocationCount != 0) {
                    throw IllegalStateException(
                        "O teste exige memória nativa vazia. Estado encontrado: " +
                            "${initial.allocatedBytes} bytes / ${initial.allocationCount} blocos."
                    )
                }
                initialEmpty = true

                repeat(initialBlocks) { index ->
                    val size = blockSizes[index % blockSizes.size]
                    val address = NativeMemoryManager.allocate(size)
                    if (address == 0L) {
                        throw IllegalStateException("Alocação ${index + 1} de $size bytes foi rejeitada.")
                    }
                    liveSizes.add(size)
                    initialAllocations++
                }

                val afterInitial = NativeMemoryManager.getInfo()
                val expectedInitialBytes = liveSizes.sum()
                if (afterInitial.allocationCount != initialBlocks ||
                    afterInitial.allocatedBytes != expectedInitialBytes
                ) {
                    throw IllegalStateException(
                        "Contabilização inicial divergente: esperado $initialBlocks blocos / " +
                            "$expectedInitialBytes bytes; recebido ${afterInitial.allocationCount} / " +
                            "${afterInitial.allocatedBytes}."
                    )
                }

                // A API disponível expõe freeLast(), não liberação por endereço.
                // Portanto, removemos os últimos blocos em ordem LIFO e registramos
                // explicitamente os tamanhos para conferir os contadores.
                repeat(blocksToRelease) {
                    if (!NativeMemoryManager.freeLast()) {
                        throw IllegalStateException("Falha ao liberar bloco ${it + 1}.")
                    }
                    liveSizes.removeAt(liveSizes.lastIndex)
                    releasedBlocks++
                }

                expectedBytesAfterRelease = liveSizes.sum()
                val afterRelease = NativeMemoryManager.getInfo()
                releaseStateCorrect =
                    afterRelease.allocationCount == initialBlocks - blocksToRelease &&
                    afterRelease.allocatedBytes == expectedBytesAfterRelease

                if (!releaseStateCorrect) {
                    throw IllegalStateException(
                        "Contabilização após liberações divergente: esperado " +
                            "${initialBlocks - blocksToRelease} blocos / $expectedBytesAfterRelease bytes; " +
                            "recebido ${afterRelease.allocationCount} / ${afterRelease.allocatedBytes}."
                    )
                }

                repeat(replacementBlocks) { index ->
                    val size = blockSizes[(index * 3 + 2) % blockSizes.size]
                    val address = NativeMemoryManager.allocate(size)
                    if (address == 0L) {
                        throw IllegalStateException("Nova alocação ${index + 1} de $size bytes foi rejeitada.")
                    }
                    liveSizes.add(size)
                    replacementAllocations++
                }

                expectedBytesAfterReplacement = liveSizes.sum()
                val afterReplacement = NativeMemoryManager.getInfo()
                replacementStateCorrect =
                    afterReplacement.allocationCount == initialBlocks &&
                    afterReplacement.allocatedBytes == expectedBytesAfterReplacement

                if (!replacementStateCorrect) {
                    throw IllegalStateException(
                        "Contabilização após novas alocações divergente: esperado " +
                            "$initialBlocks blocos / $expectedBytesAfterReplacement bytes; " +
                            "recebido ${afterReplacement.allocationCount} / ${afterReplacement.allocatedBytes}."
                    )
                }
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } catch (e: LinkageError) {
                error = "Falha JNI: ${e.message}"
            } finally {
                try {
                    cleanupCount = NativeMemoryManager.releaseAll()
                } catch (e: Exception) {
                    if (error == null) error = "Falha na limpeza: ${e.message}"
                } catch (e: LinkageError) {
                    if (error == null) error = "Falha JNI durante a limpeza: ${e.message}"
                }

                try {
                    val finalInfo = NativeMemoryManager.getInfo()
                    finalBytes = finalInfo.allocatedBytes
                    finalBlocks = finalInfo.allocationCount
                } catch (e: Exception) {
                    if (error == null) error = "Falha ao consultar estado final: ${e.message}"
                } catch (e: LinkageError) {
                    if (error == null) error = "Falha JNI ao consultar estado final: ${e.message}"
                }
            }

            val approved = error == null && initialEmpty &&
                initialAllocations == initialBlocks &&
                releasedBlocks == blocksToRelease &&
                replacementAllocations == replacementBlocks &&
                releaseStateCorrect && replacementStateCorrect &&
                finalBytes == 0L && finalBlocks == 0
            val elapsed = SystemClock.elapsedRealtime() - startedAt

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DE FRAGMENTAÇÃO LÓGICA E REUTILIZAÇÃO DA MEMÓRIA NATIVA")
                appendLine("================================================")
                appendLine()
                appendLine("CONFIGURAÇÃO")
                appendLine("----------------------------------------")
                appendLine("Blocos iniciais: $initialBlocks")
                appendLine("Tamanhos utilizados: 256 bytes a 32 KB")
                appendLine("Liberações intermediárias: $blocksToRelease")
                appendLine("Novas alocações: $replacementBlocks")
                appendLine("Padrão de liberação: LIFO (último bloco alocado, primeiro liberado)")
                appendLine()
                appendLine("RESULTADOS")
                appendLine("----------------------------------------")
                appendLine("Estado inicial vazio: ${if (initialEmpty) "SIM" else "NÃO"}")
                appendLine("Alocações iniciais: $initialAllocations / $initialBlocks")
                appendLine("Liberações intermediárias: $releasedBlocks / $blocksToRelease")
                appendLine("Contabilização após liberações: ${if (releaseStateCorrect) "CORRETA" else "INCORRETA"}")
                appendLine("Bytes esperados após liberações: $expectedBytesAfterRelease")
                appendLine("Novas alocações: $replacementAllocations / $replacementBlocks")
                appendLine("Contabilização após novas alocações: ${if (replacementStateCorrect) "CORRETA" else "INCORRETA"}")
                appendLine("Bytes esperados após novas alocações: $expectedBytesAfterReplacement")
                appendLine("Blocos liberados na limpeza final: $cleanupCount")
                appendLine("Memória final: $finalBytes bytes")
                appendLine("Blocos finais: $finalBlocks")
                appendLine("Tempo total: $elapsed ms")
                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("----------------------------------------")
                    appendLine(error)
                }
                appendLine()
                appendLine("OBSERVAÇÃO TÉCNICA")
                appendLine("----------------------------------------")
                appendLine("Este teste valida alocações de tamanhos variados, liberação LIFO, " +
                    "reutilização e consistência dos contadores. A API atual não libera " +
                    "por endereço; portanto, este teste não mede diretamente buracos " +
                    "intercalados no heap nem fragmentação física.")
                appendLine()
                appendLine("================================================")
                appendLine("RESULTADO: ${if (approved) "APROVADO" else "REPROVADO"}")
                appendLine("================================================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread
                showReport(
                    if (approved) "Teste de memória aprovado" else "Resultado do teste de memória",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // GERENCIADOR DE THREADS NATIVAS
    // ==========================================

    private fun showNativeThreadManager() {
        if (analyzing) return

        val runtime = NativeRuntime.initialize()

        if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
            message("Runtime indisponível", runtime.message)
            return
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(16))
        }

        val scrollView = ScrollView(this).apply {
            isFillViewport = false
            addView(container)
        }

        val information = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.WHITE)
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(8), 0, dp(16))
        }

        val status = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(8), 0, dp(12))
        }

        val handler = Handler(Looper.getMainLooper())
        var polling = false

        fun refreshInformation() {
            val info = NativeThreadManager.getInfo()

            information.text = buildString {
                appendLine("GERENCIADOR DE THREADS")
                appendLine("--------------------------------")
                appendLine("Estado: ${info.state}")
                appendLine(
                    "Thread ativa: " +
                    if (NativeThreadManager.isRunning()) {
                        "SIM"
                    } else {
                        "NÃO"
                    }
                )
                appendLine("Iterações: ${info.iterations}")
                appendLine()
                appendLine("Biblioteca: libpesnative.so")
                appendLine("Execução: C++ / JNI")
                appendLine("Limite de workers: 8")
                appendLine("Teste múltiplo: 2 workers")
            }
        }

        fun addActionButton(
            label: String,
            action: () -> Unit
        ) {
            val actionButton = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 14f
                setTextColor(Color.WHITE)

                backgroundTintList = ColorStateList.valueOf(
                    Color.rgb(35, 83, 150)
                )

                setOnClickListener {
                    try {
                        action()
                        refreshInformation()
                    } catch (e: Exception) {
                        status.text =
                            "Erro: ${e.message ?: "Falha na operação."}"
                    } catch (e: LinkageError) {
                        status.text = "Erro JNI: ${e.message}"
                    }
                }
            }

            container.addView(
                actionButton,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(52)
                ).apply {
                    bottomMargin = dp(8)
                }
            )
        }

        container.addView(information)
        container.addView(status)

        addActionButton("INICIAR THREAD NATIVA") {
            val started = NativeThreadManager.start()

            status.text = if (started) {
                "Thread nativa iniciada com sucesso."
            } else {
                "Não foi possível iniciar a thread."
            }
        }

        addActionButton("ENCERRAR THREAD NATIVA") {
            val stopped = NativeThreadManager.stop()

            status.text = if (stopped) {
                "Thread encerrada com segurança."
            } else {
                "Não foi possível confirmar o encerramento."
            }
        }

        addActionButton("ATUALIZAR INFORMAÇÕES") {
            status.text = "Informações atualizadas."
        }

        refreshInformation()

        val dialog = AlertDialog.Builder(this)
            .setTitle("Gerenciador de Threads")
            .setView(scrollView)
            .setNegativeButton("FECHAR", null)
            .create()

        val updateTask = object : Runnable {
            override fun run() {
                if (!polling || destroyed) return

                refreshInformation()
                handler.postDelayed(this, 500)
            }
        }

        dialog.setOnShowListener {
            polling = true
            handler.post(updateTask)
        }

        dialog.setOnDismissListener {
            polling = false
            handler.removeCallbacks(updateTask)
        }

        dialog.show()
    }

    // ==========================================
    // TESTE DE TAREFA NATIVA
    // ==========================================

    private fun testNativeSumTask() {
        if (analyzing) return

        startLoading(
            "Teste de tarefa nativa",
            "Criando uma thread C++ e calculando a soma " +
            "de 1 até 1.000.000.\n\n" +
            "Aguarde o resultado."
        )

        Thread {
            val expected = 500000500000L
            var workerId = -1
            var stopped = false
            var result = -1L
            var elapsedMs = 0L
            var error: String? = null

            try {
                val runtime = NativeRuntime.initialize()

                if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
                    throw IllegalStateException(runtime.message)
                }

                workerId = NativeRuntime.createNativeThread()

                if (workerId <= 0) {
                    throw IllegalStateException(
                        "Não foi possível criar a thread nativa."
                    )
                }

                val startedAt = SystemClock.elapsedRealtime()

                if (!NativeRuntime.requestSumTask(workerId)) {
                    throw IllegalStateException(
                        "A thread não aceitou a tarefa de soma."
                    )
                }

                val deadline = startedAt + 5000L

                while (
                    !destroyed &&
                    SystemClock.elapsedRealtime() < deadline
                ) {
                    val current =
                        NativeRuntime.getSumTaskResult(workerId)

                    if (current > 0L) {
                        result = current
                        break
                    }

                    Thread.sleep(50)
                }

                elapsedMs =
                    SystemClock.elapsedRealtime() - startedAt

                if (result < 0L) {
                    error = if (destroyed) {
                        "Teste cancelado pelo encerramento da tela."
                    } else {
                        "Tempo limite de 5 segundos atingido."
                    }
                }

            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: LinkageError) {
                error = "Falha na ligação JNI: ${e.message}"
            } finally {
                if (workerId > 0) {
                    try {
                        stopped =
                            NativeRuntime.stopNativeThread(workerId)
                    } catch (e: Exception) {
                        error = error ?:
                            "Falha ao encerrar a thread: ${e.message}"
                    } catch (e: LinkageError) {
                        error = error ?:
                            "Falha JNI ao encerrar: ${e.message}"
                    }
                }
            }

            val approved =
                error == null && result == expected && stopped

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DE TAREFA NATIVA")
                appendLine("==============================")
                appendLine()
                appendLine("RUNTIME")
                appendLine("------------------------------")
                appendLine("Biblioteca: libpesnative.so")
                appendLine("Linguagem: C++ / JNI")
                appendLine("ID da thread: $workerId")
                appendLine()
                appendLine("TAREFA")
                appendLine("------------------------------")
                appendLine("Operação: soma de 1 até 1.000.000")
                appendLine("Valor esperado: $expected")
                appendLine(
                    "Valor obtido: " +
                    if (result >= 0L) result.toString()
                    else "Não disponível"
                )
                appendLine("Tempo de espera: $elapsedMs ms")
                appendLine()
                appendLine("ENCERRAMENTO")
                appendLine("------------------------------")
                appendLine(
                    "Thread encerrada: " +
                    if (stopped) "SIM" else "NÃO"
                )

                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("------------------------------")
                    appendLine(error)
                }

                appendLine()
                appendLine("==============================")
                appendLine(
                    "RESULTADO: " +
                    if (approved) "APROVADO" else "REPROVADO"
                )
                appendLine("==============================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    if (approved) "Tarefa nativa aprovada"
                    else "Resultado da tarefa nativa",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DE MÚLTIPLAS THREADS NATIVAS
    // ==========================================

    private fun testMultipleNativeThreads() {
        if (analyzing) return

        startLoading(
            "Teste de múltiplas threads",
            "Criando duas threads nativas independentes.\n\n" +
            "Thread 1: soma de 1 até 1.000.000.\n" +
            "Thread 2: soma de 1 até 2.000.000.\n\n" +
            "Aguarde a conclusão."
        )

        Thread {
            val limits = longArrayOf(1_000_000L, 2_000_000L)

            val expected = limits.map { n ->
                n * (n + 1L) / 2L
            }

            val ids = IntArray(2) { -1 }
            val results = LongArray(2) { -1L }
            val elapsed = LongArray(2) { -1L }
            val accepted = BooleanArray(2)
            val stopped = BooleanArray(2)

            var error: String? = null

            try {
                val runtime = NativeRuntime.initialize()

                if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
                    throw IllegalStateException(runtime.message)
                }

                for (i in ids.indices) {
                    ids[i] = NativeRuntime.createNativeThread()

                    if (ids[i] <= 0) {
                        throw IllegalStateException(
                            "Não foi possível criar a thread ${i + 1}."
                        )
                    }
                }

                if (ids[0] == ids[1]) {
                    throw IllegalStateException(
                        "As threads receberam o mesmo ID."
                    )
                }

                val startedAt = LongArray(2)

                for (i in ids.indices) {
                    startedAt[i] = SystemClock.elapsedRealtime()

                    accepted[i] =
                        NativeRuntime.requestSumTaskWithLimit(
                            ids[i],
                            limits[i]
                        )

                    if (!accepted[i]) {
                        throw IllegalStateException(
                            "A thread ${i + 1} recusou a tarefa."
                        )
                    }
                }

                val deadline = startedAt[0] + 5000L

                while (
                    !destroyed &&
                    SystemClock.elapsedRealtime() < deadline
                ) {
                    for (i in ids.indices) {
                        if (results[i] < 0L) {
                            val current =
                                NativeRuntime.getSumTaskResult(ids[i])

                            if (current > 0L) {
                                results[i] = current
                                elapsed[i] =
                                    SystemClock.elapsedRealtime() -
                                    startedAt[i]
                            }
                        }
                    }

                    if (results.all { it > 0L }) break

                    Thread.sleep(10)
                }

                if (results.any { it < 0L }) {
                    error = if (destroyed) {
                        "Teste interrompido pelo encerramento da tela."
                    } else {
                        "Tempo limite de 5 segundos atingido."
                    }
                }

            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: LinkageError) {
                error = "Falha na ligação JNI: ${e.message}"
            } finally {
                for (i in ids.indices) {
                    if (ids[i] <= 0) continue
                    if (i == 1 && ids[1] == ids[0]) continue

                    try {
                        stopped[i] =
                            NativeRuntime.stopNativeThread(ids[i])
                    } catch (e: Exception) {
                        error = error ?:
                            "Erro ao encerrar thread: ${e.message}"
                    } catch (e: LinkageError) {
                        error = error ?:
                            "Erro JNI ao encerrar: ${e.message}"
                    }
                }
            }

            val distinct =
                ids.all { it > 0 } && ids[0] != ids[1]

            val approved =
                error == null &&
                distinct &&
                accepted.all { it } &&
                stopped.all { it } &&
                results.indices.all { results[it] == expected[it] }

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DE MÚLTIPLAS THREADS")
                appendLine("==============================")
                appendLine()
                appendLine("RUNTIME")
                appendLine("------------------------------")
                appendLine("Biblioteca: libpesnative.so")
                appendLine("Linguagem: C++ / JNI")
                appendLine("Threads solicitadas: 2")
                appendLine()

                for (i in ids.indices) {
                    appendLine("THREAD ${i + 1}")
                    appendLine("------------------------------")
                    appendLine("ID: ${ids[i]}")
                    appendLine("Limite: ${limits[i]}")
                    appendLine(
                        "Tarefa aceita: " +
                        if (accepted[i]) "SIM" else "NÃO"
                    )
                    appendLine("Valor esperado: ${expected[i]}")
                    appendLine(
                        "Valor obtido: " +
                        if (results[i] > 0L) results[i].toString()
                        else "Não disponível"
                    )
                    appendLine(
                        "Tempo de espera: " +
                        if (elapsed[i] >= 0L) "${elapsed[i]} ms"
                        else "Não disponível"
                    )
                    appendLine(
                        "Cálculo: " +
                        if (results[i] == expected[i]) "OK"
                        else "FALHOU"
                    )
                    appendLine(
                        "Thread encerrada: " +
                        if (stopped[i]) "SIM" else "NÃO"
                    )
                    appendLine()
                }

                appendLine("INDEPENDÊNCIA")
                appendLine("------------------------------")
                appendLine(
                    "IDs distintos: " +
                    if (distinct) "SIM" else "NÃO"
                )

                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("------------------------------")
                    appendLine(error)
                }

                appendLine()
                appendLine("==============================")
                appendLine(
                    "RESULTADO: " +
                    if (approved) "APROVADO" else "REPROVADO"
                )
                appendLine("==============================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    if (approved) "Múltiplas threads aprovadas"
                    else "Resultado de múltiplas threads",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DA FILA DE TAREFAS NATIVAS
    // ==========================================

    private fun testNativeTaskQueue() {
        if (analyzing) return

        startLoading(
            "Teste da fila de tarefas",
            "Criando duas threads nativas e enviando " +
            "três tarefas para a fila.\n\n" +
            "Aguarde a conclusão."
        )

        Thread {
            val limits = longArrayOf(
                1_000_000L,
                2_000_000L,
                3_000_000L
            )

            val expected = limits.map { n ->
                n * (n + 1L) / 2L
            }

            val workerIds = mutableListOf<Int>()
            val taskIds = mutableListOf<Int>()
            val results = LongArray(limits.size) { -1L }

            val states = IntArray(limits.size) {
                NativeRuntime.TASK_NOT_FOUND
            }

            var stoppedCount = 0
            var removedCount = 0
            var elapsedMs = 0L
            var error: String? = null

            val startedAt = SystemClock.elapsedRealtime()

            try {
                val runtime = NativeRuntime.initialize()

                if (runtime.state !=
                    NativeRuntime.RuntimeState.LOADED
                ) {
                    throw IllegalStateException(runtime.message)
                }

                repeat(2) {
                    val id = NativeRuntime.createNativeThread()

                    if (id <= 0) {
                        throw IllegalStateException(
                            "Não foi possível criar as duas threads."
                        )
                    }

                    workerIds.add(id)
                }

                for (limit in limits) {
                    val id = NativeRuntime.enqueueSumTask(limit)

                    if (id <= 0) {
                        throw IllegalStateException(
                            "A fila recusou a tarefa de limite $limit."
                        )
                    }

                    taskIds.add(id)
                }

                val deadline = startedAt + 5000L

                while (
                    !destroyed &&
                    SystemClock.elapsedRealtime() < deadline
                ) {
                    for (i in taskIds.indices) {
                        states[i] =
                            NativeRuntime.getTaskState(taskIds[i])

                        if (states[i] ==
                            NativeRuntime.TASK_COMPLETED
                        ) {
                            results[i] =
                                NativeRuntime.getTaskResult(taskIds[i])
                        }
                    }

                    if (states.all {
                            it == NativeRuntime.TASK_COMPLETED
                        }
                    ) {
                        break
                    }

                    if (states.any {
                            it == NativeRuntime.TASK_CANCELLED ||
                            it == NativeRuntime.TASK_NOT_FOUND
                        }
                    ) {
                        throw IllegalStateException(
                            "Uma tarefa foi cancelada ou não encontrada."
                        )
                    }

                    Thread.sleep(10)
                }

                if (states.any {
                        it != NativeRuntime.TASK_COMPLETED
                    }
                ) {
                    error = if (destroyed) {
                        "Teste interrompido pelo encerramento da tela."
                    } else {
                        "Tempo limite de 5 segundos atingido."
                    }
                }

            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: LinkageError) {
                error = "Falha na ligação JNI: ${e.message}"
            } finally {
                elapsedMs =
                    SystemClock.elapsedRealtime() - startedAt

                for (id in workerIds.distinct()) {
                    try {
                        if (NativeRuntime.stopNativeThread(id)) {
                            stoppedCount++
                        }
                    } catch (e: Exception) {
                        error = error ?:
                            "Erro ao encerrar thread $id: ${e.message}"
                    } catch (e: LinkageError) {
                        error = error ?:
                            "Erro JNI ao encerrar thread $id."
                    }
                }

                try {
                    if (NativeRuntime.isLoaded() &&
                        taskIds.isNotEmpty()
                    ) {
                        removedCount =
                            NativeRuntime.clearFinishedTasks()
                    }
                } catch (e: Exception) {
                    error = error ?:
                        "Erro na limpeza: ${e.message}"
                } catch (e: LinkageError) {
                    error = error ?: "Erro JNI na limpeza."
                }
            }

            val approved =
                error == null &&
                workerIds.size == 2 &&
                workerIds.distinct().size == 2 &&
                stoppedCount == 2 &&
                taskIds.size == limits.size &&
                taskIds.distinct().size == limits.size &&
                states.all {
                    it == NativeRuntime.TASK_COMPLETED
                } &&
                results.indices.all {
                    results[it] == expected[it]
                }

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DA FILA DE TAREFAS")
                appendLine("==============================")
                appendLine()
                appendLine("THREADS")
                appendLine("------------------------------")
                appendLine("Threads criadas: ${workerIds.size}")
                appendLine("IDs: ${workerIds.joinToString()}")
                appendLine("Threads encerradas: $stoppedCount")
                appendLine()
                appendLine("TAREFAS")
                appendLine("------------------------------")
                appendLine("Tarefas enviadas: ${taskIds.size}")
                appendLine()

                for (i in limits.indices) {
                    appendLine("TAREFA ${i + 1}")

                    if (i >= taskIds.size) {
                        appendLine("Estado: NÃO ENVIADA")
                        appendLine()
                        continue
                    }

                    appendLine("ID: ${taskIds[i]}")
                    appendLine("Limite: ${limits[i]}")
                    appendLine("Estado: ${taskStateName(states[i])}")
                    appendLine("Esperado: ${expected[i]}")
                    appendLine(
                        "Resultado: " +
                        if (results[i] >= 0L) {
                            results[i].toString()
                        } else {
                            "Indisponível"
                        }
                    )
                    appendLine(
                        "Validação: " +
                        if (results[i] == expected[i]) "OK"
                        else "FALHOU"
                    )
                    appendLine()
                }

                appendLine("LIMPEZA")
                appendLine("------------------------------")
                appendLine(
                    "Tarefas finalizadas removidas: $removedCount"
                )
                appendLine("Tempo de espera: $elapsedMs ms")

                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("------------------------------")
                    appendLine(error)
                }

                appendLine()
                appendLine("==============================")
                appendLine(
                    "RESULTADO: " +
                    if (approved) "APROVADO" else "REPROVADO"
                )
                appendLine("==============================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    if (approved) "Fila de tarefas aprovada"
                    else "Resultado da fila de tarefas",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // ESTADOS DAS TAREFAS
    // ==========================================

    private fun taskStateName(state: Int): String {
        return when (state) {
            NativeRuntime.TASK_PENDING -> "PENDENTE"
            NativeRuntime.TASK_RUNNING -> "EXECUTANDO"
            NativeRuntime.TASK_COMPLETED -> "CONCLUÍDA"
            NativeRuntime.TASK_CANCELLED -> "CANCELADA"
            else -> "NÃO ENCONTRADA"
        }
    }

    // ==========================================
    // TESTE DE SATURAÇÃO DA FILA
    // 2 THREADS / 5 TAREFAS
    // ==========================================

    private fun testNativeQueueSaturation() {
        if (analyzing) return

        startLoading(
            "Teste de saturação da fila",
            "Criando 2 threads nativas e enviando " +
            "5 tarefas de soma para a fila.\n\n" +
            "Verificando resultados, estados e limpeza.\n\n" +
            "Aguarde a conclusão."
        )

        Thread {
            val limits = longArrayOf(
                1_000_000L,
                2_000_000L,
                3_000_000L,
                4_000_000L,
                5_000_000L
            )

            val expected = limits.map { n ->
                n * (n + 1L) / 2L
            }

            val workerIds = mutableListOf<Int>()
            val taskIds = mutableListOf<Int>()

            val results = LongArray(limits.size) { -1L }

            val states = IntArray(limits.size) {
                NativeRuntime.TASK_NOT_FOUND
            }

            var stoppedCount = 0
            var removedCount = 0

            var initialTaskCount = -1
            var initialPendingCount = -1

            var peakPendingCount = 0
            var peakRunningCount = 0
            var peakCompletedCount = 0

            var finalTaskCount = -1
            var finalPendingCount = -1

            var elapsedMs = 0L
            var error: String? = null

            val startedAt = SystemClock.elapsedRealtime()

            try {
                val runtime = NativeRuntime.initialize()

                if (runtime.state !=
                    NativeRuntime.RuntimeState.LOADED
                ) {
                    throw IllegalStateException(runtime.message)
                }

                initialTaskCount =
                    NativeRuntime.getTaskCount()

                initialPendingCount =
                    NativeRuntime.getPendingTaskCount()

                repeat(2) {
                    if (destroyed) {
                        throw IllegalStateException(
                            "Teste interrompido."
                        )
                    }

                    val id =
                        NativeRuntime.createNativeThread()

                    if (id <= 0) {
                        throw IllegalStateException(
                            "Falha ao criar a thread ${it + 1}."
                        )
                    }

                    workerIds.add(id)
                }

                if (workerIds.distinct().size != 2) {
                    throw IllegalStateException(
                        "As threads receberam IDs repetidos."
                    )
                }

                for (limit in limits) {
                    if (destroyed) {
                        throw IllegalStateException(
                            "Teste interrompido."
                        )
                    }

                    val id =
                        NativeRuntime.enqueueSumTask(limit)

                    if (id <= 0) {
                        throw IllegalStateException(
                            "A fila recusou a tarefa " +
                            "com limite $limit."
                        )
                    }

                    taskIds.add(id)

                    peakPendingCount = maxOf(
                        peakPendingCount,
                        NativeRuntime.getPendingTaskCount()
                    )
                }

                if (taskIds.distinct().size != limits.size) {
                    throw IllegalStateException(
                        "Foram encontrados IDs de tarefas repetidos."
                    )
                }

                val deadline = startedAt + 10000L

                while (
                    !destroyed &&
                    SystemClock.elapsedRealtime() < deadline
                ) {
                    var pendingNow = 0
                    var runningNow = 0
                    var completedNow = 0

                    for (i in taskIds.indices) {
                        if (states[i] ==
                            NativeRuntime.TASK_COMPLETED
                        ) {
                            completedNow++
                            continue
                        }

                        states[i] =
                            NativeRuntime.getTaskState(taskIds[i])

                        when (states[i]) {
                            NativeRuntime.TASK_PENDING -> {
                                pendingNow++
                            }

                            NativeRuntime.TASK_RUNNING -> {
                                runningNow++
                            }

                            NativeRuntime.TASK_COMPLETED -> {
                                results[i] =
                                    NativeRuntime.getTaskResult(
                                        taskIds[i]
                                    )

                                completedNow++
                            }

                            NativeRuntime.TASK_CANCELLED -> {
                                throw IllegalStateException(
                                    "A tarefa ${taskIds[i]} " +
                                    "foi cancelada."
                                )
                            }

                            else -> {
                                throw IllegalStateException(
                                    "A tarefa ${taskIds[i]} " +
                                    "não foi encontrada."
                                )
                            }
                        }
                    }

                    peakPendingCount = maxOf(
                        peakPendingCount,
                        pendingNow,
                        NativeRuntime.getPendingTaskCount()
                    )

                    peakRunningCount = maxOf(
                        peakRunningCount,
                        runningNow
                    )

                    peakCompletedCount = maxOf(
                        peakCompletedCount,
                        completedNow
                    )

                    if (completedNow == limits.size) {
                        break
                    }

                    Thread.sleep(5)
                }

                if (states.any {
                        it != NativeRuntime.TASK_COMPLETED
                    }
                ) {
                    error = if (destroyed) {
                        "Teste interrompido pelo encerramento da tela."
                    } else {
                        "Tempo limite de 10 segundos atingido."
                    }
                }

            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: LinkageError) {
                error = "Falha na ligação JNI: ${e.message}"
            } finally {
                elapsedMs =
                    SystemClock.elapsedRealtime() - startedAt

                for (id in workerIds.distinct()) {
                    try {
                        if (NativeRuntime.stopNativeThread(id)) {
                            stoppedCount++
                        } else {
                            error = error ?:
                                "Não foi possível encerrar thread $id."
                        }
                    } catch (e: Exception) {
                        error = error ?:
                            "Erro ao encerrar thread $id: ${e.message}"
                    } catch (e: LinkageError) {
                        error = error ?:
                            "Erro JNI ao encerrar thread $id."
                    }
                }

                if (NativeRuntime.isLoaded()) {
                    try {
                        if (taskIds.isNotEmpty()) {
                            removedCount =
                                NativeRuntime.clearFinishedTasks()
                        }

                        finalTaskCount =
                            NativeRuntime.getTaskCount()

                        finalPendingCount =
                            NativeRuntime.getPendingTaskCount()

                    } catch (e: Exception) {
                        error = error ?:
                            "Erro na limpeza: ${e.message}"
                    } catch (e: LinkageError) {
                        error = error ?:
                            "Erro JNI na limpeza da fila."
                    }
                }
            }

            val completedCount = states.count {
                it == NativeRuntime.TASK_COMPLETED
            }

            val validCount = results.indices.count {
                results[it] == expected[it]
            }

            val distinctWorkers =
                workerIds.size == 2 &&
                workerIds.distinct().size == 2

            val distinctTasks =
                taskIds.size == limits.size &&
                taskIds.distinct().size == limits.size

            val cleanupOk =
                removedCount >= limits.size &&
                finalTaskCount == 0 &&
                finalPendingCount == 0

            val approved =
                error == null &&
                distinctWorkers &&
                distinctTasks &&
                stoppedCount == 2 &&
                completedCount == limits.size &&
                validCount == limits.size &&
                cleanupOk

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DE SATURAÇÃO DA FILA")
                appendLine("==============================")
                appendLine()

                appendLine("CONFIGURAÇÃO")
                appendLine("------------------------------")
                appendLine("Biblioteca: libpesnative.so")
                appendLine("Linguagem: C++ / JNI")
                appendLine("Threads solicitadas: 2")
                appendLine("Tarefas solicitadas: ${limits.size}")
                appendLine("Tempo limite: 10 segundos")
                appendLine()

                appendLine("ESTADO INICIAL")
                appendLine("------------------------------")
                appendLine("Tarefas existentes: $initialTaskCount")
                appendLine("Tarefas pendentes: $initialPendingCount")
                appendLine()

                appendLine("THREADS")
                appendLine("------------------------------")
                appendLine("Threads criadas: ${workerIds.size}")
                appendLine("IDs: ${workerIds.joinToString()}")
                appendLine(
                    "IDs distintos: " +
                    if (distinctWorkers) "SIM" else "NÃO"
                )
                appendLine("Threads encerradas: $stoppedCount")
                appendLine()

                appendLine("FILA DE TAREFAS")
                appendLine("------------------------------")
                appendLine("Tarefas enviadas: ${taskIds.size}")
                appendLine(
                    "IDs distintos: " +
                    if (distinctTasks) "SIM" else "NÃO"
                )
                appendLine(
                    "Pico observado de pendentes: $peakPendingCount"
                )
                appendLine(
                    "Pico observado de execução: $peakRunningCount"
                )
                appendLine(
                    "Pico observado de concluídas: $peakCompletedCount"
                )
                appendLine()

                for (i in limits.indices) {
                    appendLine("TAREFA ${i + 1}")
                    appendLine("------------------------------")
                    appendLine("Limite: ${limits[i]}")

                    if (i >= taskIds.size) {
                        appendLine("Estado: NÃO ENVIADA")
                        appendLine("Validação: FALHOU")
                        appendLine()
                        continue
                    }

                    appendLine("ID: ${taskIds[i]}")
                    appendLine("Estado: ${taskStateName(states[i])}")
                    appendLine("Esperado: ${expected[i]}")

                    appendLine(
                        "Resultado: " +
                        if (results[i] >= 0L) {
                            results[i].toString()
                        } else {
                            "Indisponível"
                        }
                    )

                    appendLine(
                        "Validação: " +
                        if (
                            states[i] ==
                            NativeRuntime.TASK_COMPLETED &&
                            results[i] == expected[i]
                        ) {
                            "OK"
                        } else {
                            "FALHOU"
                        }
                    )

                    appendLine()
                }

                appendLine("RESUMO")
                appendLine("------------------------------")
                appendLine("Tarefas concluídas: $completedCount")
                appendLine("Resultados corretos: $validCount")
                appendLine("Tempo de espera: $elapsedMs ms")
                appendLine()

                appendLine("LIMPEZA")
                appendLine("------------------------------")
                appendLine(
                    "Tarefas finalizadas removidas: $removedCount"
                )
                appendLine("Tarefas restantes: $finalTaskCount")
                appendLine("Tarefas pendentes: $finalPendingCount")
                appendLine(
                    "Fila vazia: " +
                    if (
                        finalTaskCount == 0 &&
                        finalPendingCount == 0
                    ) {
                        "SIM"
                    } else {
                        "NÃO"
                    }
                )

                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("------------------------------")
                    appendLine(error)
                }

                appendLine()
                appendLine("==============================")
                appendLine(
                    "RESULTADO: " +
                    if (approved) "APROVADO" else "REPROVADO"
                )
                appendLine("==============================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    if (approved) "Saturação da fila aprovada"
                    else "Resultado da saturação da fila",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DE ENCERRAMENTO DA FILA NATIVA
    // ==========================================

    private fun testNativeQueueShutdown() {
        if (analyzing) return

        startLoading(
            "Teste de encerramento da fila",
            "Verificando cancelamento de tarefas, " +
            "encerramento de threads e reinicialização.\n\n" +
            "Aguarde a conclusão."
        )

        Thread {
            val taskIds = mutableListOf<Int>()

            var restartWorkerId = -1
            var restartTaskId = -1

            var pendingBefore = -1
            var cancelledCount = 0
            var workersAfter = -1
            var pendingAfter = -1
            var removedCount = -1
            var tasksAfterCleanup = -1

            var restartState = NativeRuntime.TASK_NOT_FOUND
            var restartResult = -1L
            var error: String? = null

            var ownsQueue = false

            val restartLimit = 1_000_000L

            val expected =
                restartLimit * (restartLimit + 1L) / 2L

            val startedAt = SystemClock.elapsedRealtime()

            try {
                val runtime = NativeRuntime.initialize()

                if (runtime.state !=
                    NativeRuntime.RuntimeState.LOADED
                ) {
                    throw IllegalStateException(runtime.message)
                }

                // Não interromper workers ou tarefas de outro teste.
                if (NativeRuntime.getNativeThreadCount() != 0 ||
                    NativeRuntime.getTaskCount() != 0
                ) {
                    throw IllegalStateException(
                        "O gerenciador não está vazio. " +
                        "Encerre as threads e finalize a fila " +
                        "antes de executar este teste."
                    )
                }

                ownsQueue = true

                // Enfileirar sem workers para garantir
                // que as tarefas permaneçam pendentes.
                for (limit in longArrayOf(
                    1_000_000L,
                    2_000_000L,
                    3_000_000L,
                    4_000_000L,
                    5_000_000L
                )) {
                    if (destroyed) {
                        throw IllegalStateException(
                            "Teste interrompido."
                        )
                    }

                    val id = NativeRuntime.enqueueSumTask(limit)

                    if (id <= 0) {
                        throw IllegalStateException(
                            "Falha ao enfileirar tarefa."
                        )
                    }

                    taskIds.add(id)
                }

                pendingBefore =
                    NativeRuntime.getPendingTaskCount()

                if (pendingBefore != taskIds.size) {
                    throw IllegalStateException(
                        "A quantidade de tarefas pendentes " +
                        "não corresponde à esperada."
                    )
                }

                NativeRuntime.stopAllNativeThreads()

                workersAfter =
                    NativeRuntime.getNativeThreadCount()

                pendingAfter =
                    NativeRuntime.getPendingTaskCount()

                for (id in taskIds) {
                    if (NativeRuntime.getTaskState(id) ==
                        NativeRuntime.TASK_CANCELLED
                    ) {
                        cancelledCount++
                    }
                }

                if (workersAfter != 0 ||
                    pendingAfter != 0 ||
                    cancelledCount != taskIds.size
                ) {
                    throw IllegalStateException(
                        "O encerramento não cancelou todas " +
                        "as tarefas ou deixou workers ativos."
                    )
                }

                removedCount =
                    NativeRuntime.clearFinishedTasks()

                tasksAfterCleanup =
                    NativeRuntime.getTaskCount()

                if (tasksAfterCleanup != 0) {
                    throw IllegalStateException(
                        "Restaram tarefas após a limpeza."
                    )
                }

                if (destroyed) {
                    throw IllegalStateException(
                        "Teste interrompido."
                    )
                }

                restartWorkerId =
                    NativeRuntime.createNativeThread()

                if (restartWorkerId <= 0) {
                    throw IllegalStateException(
                        "Não foi possível reiniciar o worker."
                    )
                }

                restartTaskId =
                    NativeRuntime.enqueueSumTask(restartLimit)

                if (restartTaskId <= 0) {
                    throw IllegalStateException(
                        "A fila reiniciada recusou a tarefa."
                    )
                }

                val deadline =
                    SystemClock.elapsedRealtime() + 5000L

                while (
                    !destroyed &&
                    SystemClock.elapsedRealtime() < deadline
                ) {
                    restartState =
                        NativeRuntime.getTaskState(restartTaskId)

                    if (restartState ==
                        NativeRuntime.TASK_COMPLETED
                    ) {
                        restartResult =
                            NativeRuntime.getTaskResult(restartTaskId)
                        break
                    }

                    if (restartState ==
                        NativeRuntime.TASK_CANCELLED ||
                        restartState ==
                        NativeRuntime.TASK_NOT_FOUND
                    ) {
                        break
                    }

                    Thread.sleep(10)
                }

                if (restartState !=
                    NativeRuntime.TASK_COMPLETED ||
                    restartResult != expected
                ) {
                    throw IllegalStateException(
                        "A tarefa de reinicialização falhou " +
                        "ou excedeu o tempo limite."
                    )
                }

            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: LinkageError) {
                error = "Erro JNI: ${e.message}"
            } finally {
                if (ownsQueue) {
                    try {
                        NativeRuntime.stopAllNativeThreads()
                        NativeRuntime.clearFinishedTasks()
                    } catch (e: Exception) {
                        error = error ?:
                            "Falha na limpeza: ${e.message}"
                    } catch (e: LinkageError) {
                        error = error ?:
                            "Falha JNI na limpeza: ${e.message}"
                    }
                }
            }

            val elapsedMs =
                SystemClock.elapsedRealtime() - startedAt

            val approved =
                error == null &&
                taskIds.size == 5 &&
                taskIds.distinct().size == 5 &&
                pendingBefore == 5 &&
                cancelledCount == 5 &&
                workersAfter == 0 &&
                pendingAfter == 0 &&
                removedCount == 5 &&
                tasksAfterCleanup == 0 &&
                restartWorkerId > 0 &&
                restartTaskId > 0 &&
                restartState == NativeRuntime.TASK_COMPLETED &&
                restartResult == expected

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DE ENCERRAMENTO DA FILA")
                appendLine("==============================")
                appendLine()

                appendLine("CANCELAMENTO")
                appendLine("------------------------------")
                appendLine("Tarefas enviadas: ${taskIds.size}")
                appendLine("IDs: ${taskIds.joinToString()}")
                appendLine("Pendentes antes: $pendingBefore")
                appendLine("Canceladas: $cancelledCount")
                appendLine("Pendentes depois: $pendingAfter")
                appendLine("Workers depois: $workersAfter")
                appendLine()

                appendLine("LIMPEZA")
                appendLine("------------------------------")
                appendLine("Tarefas removidas: $removedCount")
                appendLine("Tarefas restantes: $tasksAfterCleanup")
                appendLine()

                appendLine("REINICIALIZAÇÃO")
                appendLine("------------------------------")
                appendLine("Worker: $restartWorkerId")
                appendLine("Tarefa: $restartTaskId")
                appendLine("Estado: ${taskStateName(restartState)}")
                appendLine("Esperado: $expected")
                appendLine("Resultado: $restartResult")
                appendLine()

                appendLine("Tempo total: $elapsedMs ms")

                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("------------------------------")
                    appendLine(error)
                }

                appendLine()
                appendLine("==============================")
                appendLine(
                    "RESULTADO: " +
                    if (approved) "APROVADO" else "REPROVADO"
                )
                appendLine("==============================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    "Resultado do encerramento da fila",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // NOVO: TESTE DE ENCERRAMENTO COM TAREFA
    // EM EXECUÇÃO
    // ==========================================

    private fun testNativeShutdownWhileRunning() {
        if (analyzing) return

        startLoading(
            "Encerramento em execução",
            "Iniciando uma tarefa nativa longa e " +
            "solicitando o encerramento durante sua execução.\n\n" +
            "Depois, verificando se a fila pode reiniciar."
        )

        Thread {
            val longLimit = 100_000_000L
            val restartLimit = 1_000_000L
            val expected = restartLimit * (restartLimit + 1L) / 2L

            var workerId = -1
            var taskId = -1
            var restartWorkerId = -1
            var restartTaskId = -1

            var observedRunning = false
            var shutdownRequested = false
            var ownsQueue = false

            var stateBefore = NativeRuntime.TASK_NOT_FOUND
            var stateAfter = NativeRuntime.TASK_NOT_FOUND
            var restartState = NativeRuntime.TASK_NOT_FOUND

            var restartResult = -1L
            var workersAfter = -1
            var pendingAfter = -1
            var remainingTasks = -1
            var shutdownMs = -1L
            var error: String? = null

            val startedAt = SystemClock.elapsedRealtime()

            try {
                val runtime = NativeRuntime.initialize()

                if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
                    throw IllegalStateException(runtime.message)
                }

                if (NativeRuntime.getNativeThreadCount() != 0 ||
                    NativeRuntime.getTaskCount() != 0
                ) {
                    throw IllegalStateException(
                        "Encerre as threads e limpe a fila " +
                        "antes de executar este teste."
                    )
                }

                ownsQueue = true

                workerId = NativeRuntime.createNativeThread()

                if (workerId <= 0) {
                    throw IllegalStateException(
                        "Não foi possível criar o worker."
                    )
                }

                taskId = NativeRuntime.enqueueSumTask(longLimit)

                if (taskId <= 0) {
                    throw IllegalStateException(
                        "Não foi possível enfileirar a tarefa."
                    )
                }

                val deadline = SystemClock.elapsedRealtime() + 5000L

                while (!destroyed &&
                    SystemClock.elapsedRealtime() < deadline
                ) {
                    stateBefore = NativeRuntime.getTaskState(taskId)

                    if (stateBefore == NativeRuntime.TASK_RUNNING) {
                        observedRunning = true
                        break
                    }

                    if (stateBefore == NativeRuntime.TASK_COMPLETED ||
                        stateBefore == NativeRuntime.TASK_CANCELLED ||
                        stateBefore == NativeRuntime.TASK_NOT_FOUND
                    ) {
                        break
                    }

                    Thread.yield()
                }

                if (destroyed) {
                    throw IllegalStateException("Teste interrompido.")
                }

                if (observedRunning) {
                    val shutdownStart = SystemClock.elapsedRealtime()

                    shutdownRequested = true
                    NativeRuntime.stopAllNativeThreads()

                    shutdownMs =
                        SystemClock.elapsedRealtime() - shutdownStart

                    stateAfter = NativeRuntime.getTaskState(taskId)
                    workersAfter = NativeRuntime.getNativeThreadCount()
                    pendingAfter = NativeRuntime.getPendingTaskCount()

                    if (workersAfter != 0 || pendingAfter != 0) {
                        throw IllegalStateException(
                            "Restaram workers ou tarefas pendentes."
                        )
                    }

                    if (stateAfter != NativeRuntime.TASK_CANCELLED &&
                        stateAfter != NativeRuntime.TASK_COMPLETED
                    ) {
                        throw IllegalStateException(
                            "A tarefa não atingiu um estado terminal."
                        )
                    }

                    NativeRuntime.clearFinishedTasks()

                    if (NativeRuntime.getTaskCount() != 0) {
                        throw IllegalStateException(
                            "A fila não ficou vazia após a limpeza."
                        )
                    }

                    if (destroyed) {
                        throw IllegalStateException("Teste interrompido.")
                    }

                    restartWorkerId =
                        NativeRuntime.createNativeThread()

                    if (restartWorkerId <= 0) {
                        throw IllegalStateException(
                            "Falha ao reiniciar o worker."
                        )
                    }

                    restartTaskId =
                        NativeRuntime.enqueueSumTask(restartLimit)

                    if (restartTaskId <= 0) {
                        throw IllegalStateException(
                            "Falha ao enfileirar a tarefa de reinício."
                        )
                    }

                    val restartDeadline =
                        SystemClock.elapsedRealtime() + 5000L

                    while (!destroyed &&
                        SystemClock.elapsedRealtime() < restartDeadline
                    ) {
                        restartState =
                            NativeRuntime.getTaskState(restartTaskId)

                        if (restartState == NativeRuntime.TASK_COMPLETED) {
                            restartResult =
                                NativeRuntime.getTaskResult(restartTaskId)
                            break
                        }

                        if (restartState == NativeRuntime.TASK_CANCELLED ||
                            restartState == NativeRuntime.TASK_NOT_FOUND
                        ) {
                            break
                        }

                        Thread.sleep(5)
                    }

                    if (restartState != NativeRuntime.TASK_COMPLETED ||
                        restartResult != expected
                    ) {
                        throw IllegalStateException(
                            "A tarefa de reinicialização falhou."
                        )
                    }
                }

            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: LinkageError) {
                error = "Erro JNI: ${e.message}"
            } finally {
                if (ownsQueue) {
                    try {
                        NativeRuntime.stopAllNativeThreads()
                        NativeRuntime.clearFinishedTasks()
                        remainingTasks = NativeRuntime.getTaskCount()
                    } catch (e: Exception) {
                        error = error ?:
                            "Falha na limpeza: ${e.message}"
                    } catch (e: LinkageError) {
                        error = error ?:
                            "Falha JNI na limpeza: ${e.message}"
                    }
                }
            }

            val approved =
                error == null &&
                observedRunning &&
                shutdownRequested &&
                stateAfter == NativeRuntime.TASK_CANCELLED &&
                workersAfter == 0 &&
                pendingAfter == 0 &&
                remainingTasks == 0 &&
                restartState == NativeRuntime.TASK_COMPLETED &&
                restartResult == expected

            val inconclusive =
                error == null &&
                (
                    stateBefore == NativeRuntime.TASK_COMPLETED ||
                    stateAfter == NativeRuntime.TASK_COMPLETED
                )

            val result = when {
                approved -> "APROVADO"
                inconclusive -> "INCONCLUSIVO"
                else -> "REPROVADO"
            }

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("ENCERRAMENTO EM EXECUÇÃO")
                appendLine("==============================")
                appendLine()

                appendLine("TAREFA LONGA")
                appendLine("------------------------------")
                appendLine("Worker: $workerId")
                appendLine("Tarefa: $taskId")
                appendLine("Limite: $longLimit")
                appendLine(
                    "Execução observada: " +
                    if (observedRunning) "SIM" else "NÃO"
                )
                appendLine("Estado antes: ${taskStateName(stateBefore)}")
                appendLine()

                appendLine("ENCERRAMENTO")
                appendLine("------------------------------")
                appendLine(
                    "Solicitado: " +
                    if (shutdownRequested) "SIM" else "NÃO"
                )
                appendLine("Estado depois: ${taskStateName(stateAfter)}")
                appendLine("Workers restantes: $workersAfter")
                appendLine("Pendentes restantes: $pendingAfter")
                appendLine("Tempo de encerramento: $shutdownMs ms")
                appendLine()

                appendLine("REINICIALIZAÇÃO")
                appendLine("------------------------------")
                appendLine("Worker: $restartWorkerId")
                appendLine("Tarefa: $restartTaskId")
                appendLine("Estado: ${taskStateName(restartState)}")
                appendLine("Esperado: $expected")
                appendLine("Obtido: $restartResult")
                appendLine()

                appendLine("LIMPEZA")
                appendLine("------------------------------")
                appendLine("Tarefas restantes: $remainingTasks")
                appendLine(
                    "Tempo total: " +
                    "${SystemClock.elapsedRealtime() - startedAt} ms"
                )

                if (inconclusive) {
                    appendLine()
                    appendLine(
                        "A tarefa pode ter terminado antes do " +
                        "cancelamento. Execute o teste novamente."
                    )
                }

                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("------------------------------")
                    appendLine(error)
                }

                appendLine()
                appendLine("==============================")
                appendLine("RESULTADO: $result")
                appendLine("==============================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    "Encerramento em execução: $result",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DE ENCERRAMENTO DE MÚLTIPLOS WORKERS
    // 3 WORKERS / 6 TAREFAS
    // ==========================================

    private fun testNativeMultiWorkerShutdown() {
        if (analyzing) return

        startLoading(
            "Encerramento de múltiplos workers",
            "Criando 3 workers e enviando 6 tarefas longas.\n\n" +
            "O teste aguardará tarefas em execução e tarefas pendentes, " +
            "solicitará o encerramento e verificará a reinicialização."
        )

        Thread {
            val workerIds = mutableListOf<Int>()
            val taskIds = mutableListOf<Int>()
            val limits = LongArray(6) { 100_000_000L }

            val statesBefore = IntArray(6) {
                NativeRuntime.TASK_NOT_FOUND
            }
            val statesAfter = IntArray(6) {
                NativeRuntime.TASK_NOT_FOUND
            }

            var ownsQueue = false
            var shutdownRequested = false
            var shutdownSucceeded = false

            var runningBefore = 0
            var pendingBefore = -1
            var cancelledAfter = 0
            var workersAfter = -1
            var pendingAfter = -1

            var restartWorkerId = -1
            var restartTaskId = -1
            var restartState = NativeRuntime.TASK_NOT_FOUND
            var restartResult = -1L
            val restartLimit = 1_000_000L
            val restartExpected =
                restartLimit * (restartLimit + 1L) / 2L

            var removedCount = -1
            var tasksAfterCleanup = -1
            var shutdownMs = -1L
            var error: String? = null

            val startedAt = SystemClock.elapsedRealtime()

            try {
                val runtime = NativeRuntime.initialize()

                if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
                    throw IllegalStateException(runtime.message)
                }

                // O teste precisa ser isolado para não encerrar
                // workers ou remover tarefas de outra operação.
                if (NativeRuntime.getNativeThreadCount() != 0 ||
                    NativeRuntime.getTaskCount() != 0
                ) {
                    throw IllegalStateException(
                        "O gerenciador não está vazio. Encerre as threads " +
                        "e limpe a fila antes de executar este teste."
                    )
                }

                ownsQueue = true

                repeat(3) { index ->
                    if (destroyed) {
                        throw IllegalStateException("Teste interrompido.")
                    }

                    val id = NativeRuntime.createNativeThread()
                    if (id <= 0) {
                        throw IllegalStateException(
                            "Não foi possível criar o worker ${index + 1}."
                        )
                    }
                    workerIds.add(id)
                }

                if (workerIds.distinct().size != 3) {
                    throw IllegalStateException(
                        "Os workers não receberam IDs exclusivos."
                    )
                }

                for (limit in limits) {
                    if (destroyed) {
                        throw IllegalStateException("Teste interrompido.")
                    }

                    val id = NativeRuntime.enqueueSumTask(limit)
                    if (id <= 0) {
                        throw IllegalStateException(
                            "A fila recusou uma das seis tarefas."
                        )
                    }
                    taskIds.add(id)
                }

                if (taskIds.distinct().size != 6) {
                    throw IllegalStateException(
                        "Foram encontrados IDs de tarefas repetidos."
                    )
                }

                // Aguarda os três workers pegarem uma tarefa cada.
                // As outras três devem continuar pendentes na fila.
                val observeDeadline =
                    SystemClock.elapsedRealtime() + 7000L

                var observedRequiredLayout = false

                while (!destroyed &&
                    SystemClock.elapsedRealtime() < observeDeadline
                ) {
                    runningBefore = 0

                    for (i in taskIds.indices) {
                        statesBefore[i] =
                            NativeRuntime.getTaskState(taskIds[i])

                        if (statesBefore[i] == NativeRuntime.TASK_RUNNING) {
                            runningBefore++
                        }
                    }

                    pendingBefore =
                        NativeRuntime.getPendingTaskCount()

                    if (runningBefore == 3 && pendingBefore == 3) {
                        observedRequiredLayout = true
                        break
                    }

                    if (statesBefore.any {
                            it == NativeRuntime.TASK_COMPLETED ||
                            it == NativeRuntime.TASK_CANCELLED ||
                            it == NativeRuntime.TASK_NOT_FOUND
                        }
                    ) {
                        // Não prosseguir com um cenário diferente
                        // do que este teste pretende validar.
                        break
                    }

                    Thread.sleep(2)
                }

                if (destroyed) {
                    throw IllegalStateException("Teste interrompido.")
                }

                if (!observedRequiredLayout) {
                    throw IllegalStateException(
                        "Não foi possível observar exatamente 3 tarefas " +
                        "em execução e 3 pendentes dentro do prazo."
                    )
                }

                val shutdownStart = SystemClock.elapsedRealtime()
                shutdownRequested = true
                shutdownSucceeded = NativeRuntime.stopAllNativeThreads()
                shutdownMs =
                    SystemClock.elapsedRealtime() - shutdownStart

                if (!shutdownSucceeded) {
                    throw IllegalStateException(
                        "O runtime não confirmou o encerramento global."
                    )
                }

                workersAfter = NativeRuntime.getNativeThreadCount()
                pendingAfter = NativeRuntime.getPendingTaskCount()

                for (i in taskIds.indices) {
                    statesAfter[i] =
                        NativeRuntime.getTaskState(taskIds[i])

                    if (statesAfter[i] == NativeRuntime.TASK_CANCELLED) {
                        cancelledAfter++
                    }
                }

                if (workersAfter != 0 ||
                    pendingAfter != 0 ||
                    cancelledAfter != 6
                ) {
                    throw IllegalStateException(
                        "O encerramento não cancelou todas as tarefas " +
                        "ou deixou workers/tarefas pendentes."
                    )
                }

                val removedBeforeRestart =
                    NativeRuntime.clearFinishedTasks()

                if (removedBeforeRestart != 6 ||
                    NativeRuntime.getTaskCount() != 0
                ) {
                    throw IllegalStateException(
                        "A limpeza das seis tarefas anteriores falhou."
                    )
                }

                if (destroyed) {
                    throw IllegalStateException("Teste interrompido.")
                }

                // Verifica se o runtime aceita novos workers e tarefas.
                restartWorkerId = NativeRuntime.createNativeThread()
                if (restartWorkerId <= 0) {
                    throw IllegalStateException(
                        "Não foi possível criar um worker após o encerramento."
                    )
                }

                restartTaskId = NativeRuntime.enqueueSumTask(restartLimit)
                if (restartTaskId <= 0) {
                    throw IllegalStateException(
                        "A fila reiniciada recusou a nova tarefa."
                    )
                }

                val restartDeadline =
                    SystemClock.elapsedRealtime() + 5000L

                while (!destroyed &&
                    SystemClock.elapsedRealtime() < restartDeadline
                ) {
                    restartState =
                        NativeRuntime.getTaskState(restartTaskId)

                    if (restartState == NativeRuntime.TASK_COMPLETED) {
                        restartResult =
                            NativeRuntime.getTaskResult(restartTaskId)
                        break
                    }

                    if (restartState == NativeRuntime.TASK_CANCELLED ||
                        restartState == NativeRuntime.TASK_NOT_FOUND
                    ) {
                        break
                    }

                    Thread.sleep(5)
                }

                if (restartState != NativeRuntime.TASK_COMPLETED ||
                    restartResult != restartExpected
                ) {
                    throw IllegalStateException(
                        "A tarefa de reinicialização não foi concluída corretamente."
                    )
                }

            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: LinkageError) {
                error = "Erro JNI: ${e.message}"
            } finally {
                if (ownsQueue) {
                    try {
                        NativeRuntime.stopAllNativeThreads()
                        removedCount = NativeRuntime.clearFinishedTasks()
                        tasksAfterCleanup = NativeRuntime.getTaskCount()
                    } catch (e: Exception) {
                        error = error ?: "Falha na limpeza: ${e.message}"
                    } catch (e: LinkageError) {
                        error = error ?: "Falha JNI na limpeza: ${e.message}"
                    }
                }
            }

            val elapsedMs =
                SystemClock.elapsedRealtime() - startedAt

            val approved =
                error == null &&
                workerIds.size == 3 &&
                workerIds.distinct().size == 3 &&
                taskIds.size == 6 &&
                taskIds.distinct().size == 6 &&
                runningBefore == 3 &&
                pendingBefore == 3 &&
                shutdownRequested &&
                shutdownSucceeded &&
                cancelledAfter == 6 &&
                workersAfter == 0 &&
                pendingAfter == 0 &&
                restartWorkerId > 0 &&
                restartTaskId > 0 &&
                restartState == NativeRuntime.TASK_COMPLETED &&
                restartResult == restartExpected &&
                tasksAfterCleanup == 0

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("ENCERRAMENTO DE MÚLTIPLOS WORKERS")
                appendLine("==============================")
                appendLine()

                appendLine("CRIAÇÃO DOS WORKERS")
                appendLine("------------------------------")
                appendLine("Workers solicitados: 3")
                appendLine("Workers criados: ${workerIds.size}")
                appendLine("IDs: ${workerIds.joinToString()}")
                appendLine()

                appendLine("FILA ANTES DO ENCERRAMENTO")
                appendLine("------------------------------")
                appendLine("Tarefas enviadas: ${taskIds.size}")
                appendLine("Tarefas em execução: $runningBefore")
                appendLine("Tarefas pendentes: $pendingBefore")
                appendLine()

                for (i in taskIds.indices) {
                    appendLine("TAREFA ${i + 1}")
                    appendLine("------------------------------")
                    appendLine("ID: ${taskIds[i]}")
                    appendLine("Limite: ${limits[i]}")
                    appendLine(
                        "Estado antes: ${taskStateName(statesBefore[i])}"
                    )
                    appendLine(
                        "Estado depois: ${taskStateName(statesAfter[i])}"
                    )
                    appendLine()
                }

                appendLine("ENCERRAMENTO")
                appendLine("------------------------------")
                appendLine(
                    "Solicitado: " +
                    if (shutdownRequested) "SIM" else "NÃO"
                )
                appendLine(
                    "Confirmado pelo runtime: " +
                    if (shutdownSucceeded) "SIM" else "NÃO"
                )
                appendLine("Tarefas canceladas: $cancelledAfter / 6")
                appendLine("Workers restantes: $workersAfter")
                appendLine("Pendentes restantes: $pendingAfter")
                appendLine("Tempo de encerramento: $shutdownMs ms")
                appendLine()

                appendLine("REINICIALIZAÇÃO")
                appendLine("------------------------------")
                appendLine("Worker: $restartWorkerId")
                appendLine("Tarefa: $restartTaskId")
                appendLine("Estado: ${taskStateName(restartState)}")
                appendLine("Esperado: $restartExpected")
                appendLine("Obtido: $restartResult")
                appendLine()

                appendLine("LIMPEZA")
                appendLine("------------------------------")
                appendLine("Registros removidos: $removedCount")
                appendLine("Tarefas restantes: $tasksAfterCleanup")
                appendLine("Tempo total: $elapsedMs ms")

                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("------------------------------")
                    appendLine(error)
                }

                appendLine()
                appendLine("==============================")
                appendLine(
                    "RESULTADO: " +
                    if (approved) "APROVADO" else "REPROVADO"
                )
                appendLine("==============================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    if (approved) "Múltiplos workers aprovados"
                    else "Resultado do encerramento múltiplo",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // RELATÓRIO COMPLETO: PASTA + DLLs
    // ==========================================


    // ==========================================
    // TESTE DE ESTABILIDADE COM CARGA MÁXIMA
    // ==========================================

    private fun testNativeRuntimeStability() {
        if (analyzing) return

        startLoading(
            "Estabilidade do runtime nativo",
            "Criando 8 workers e enviando 24 tarefas.\n\n" +
            "O teste verificará os resultados, a concorrência, " +
            "o encerramento, a limpeza e a reinicialização."
        )

        Thread {
            val workerIds = mutableListOf<Int>()
            val taskIds = mutableListOf<Int>()

            val taskLimit = 5_000_000L
            val taskCount = 24
            val workerCount = 8
            val expected = taskLimit * (taskLimit + 1L) / 2L
            val results = LongArray(taskCount) { -1L }
            val states = IntArray(taskCount) {
                NativeRuntime.TASK_NOT_FOUND
            }

            var peakRunning = 0
            var completedCount = 0
            var failedCount = 0
            var pendingBeforeStop = -1
            var workersAfterStop = -1
            var pendingAfterStop = -1
            var shutdownConfirmed = false
            var shutdownMs = -1L

            var restartWorkerId = -1
            var restartTaskId = -1
            var restartState = NativeRuntime.TASK_NOT_FOUND
            var restartResult = -1L
            val restartLimit = 100_000L
            val restartExpected =
                restartLimit * (restartLimit + 1L) / 2L

            var removedCount = -1
            var tasksAfterCleanup = -1
            var ownsRuntimeResources = false
            var error: String? = null

            val startedAt = SystemClock.elapsedRealtime()

            try {
                val runtime = NativeRuntime.initialize()

                if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
                    throw IllegalStateException(runtime.message)
                }

                if (NativeRuntime.getNativeThreadCount() != 0 ||
                    NativeRuntime.getTaskCount() != 0
                ) {
                    throw IllegalStateException(
                        "O gerenciador não está vazio. Encerre os workers " +
                        "e limpe as tarefas antes de executar o teste."
                    )
                }

                ownsRuntimeResources = true

                repeat(workerCount) { index ->
                    if (destroyed) {
                        throw IllegalStateException("Teste interrompido.")
                    }

                    val id = NativeRuntime.createNativeThread()
                    if (id <= 0) {
                        throw IllegalStateException(
                            "Falha ao criar o worker ${index + 1}."
                        )
                    }
                    workerIds.add(id)
                }

                if (workerIds.size != workerCount ||
                    workerIds.distinct().size != workerCount
                ) {
                    throw IllegalStateException(
                        "Os 8 workers não foram criados com IDs exclusivos."
                    )
                }

                repeat(taskCount) {
                    if (destroyed) {
                        throw IllegalStateException("Teste interrompido.")
                    }

                    val id = NativeRuntime.enqueueSumTask(taskLimit)
                    if (id <= 0) {
                        throw IllegalStateException(
                            "A fila recusou a tarefa ${it + 1}."
                        )
                    }
                    taskIds.add(id)
                }

                if (taskIds.size != taskCount ||
                    taskIds.distinct().size != taskCount
                ) {
                    throw IllegalStateException(
                        "Foram encontrados IDs de tarefas repetidos."
                    )
                }

                val deadline =
                    SystemClock.elapsedRealtime() + 30_000L

                while (!destroyed &&
                    SystemClock.elapsedRealtime() < deadline
                ) {
                    var runningNow = 0
                    completedCount = 0
                    failedCount = 0

                    for (i in taskIds.indices) {
                        states[i] =
                            NativeRuntime.getTaskState(taskIds[i])

                        when (states[i]) {
                            NativeRuntime.TASK_RUNNING -> runningNow++
                            NativeRuntime.TASK_COMPLETED -> completedCount++
                            NativeRuntime.TASK_CANCELLED,
                            NativeRuntime.TASK_NOT_FOUND -> failedCount++
                        }
                    }

                    if (runningNow > peakRunning) {
                        peakRunning = runningNow
                    }

                    if (completedCount == taskCount) {
                        break
                    }

                    if (failedCount > 0) {
                        throw IllegalStateException(
                            "Uma ou mais tarefas foram canceladas ou desapareceram."
                        )
                    }

                    Thread.sleep(2)
                }

                if (destroyed) {
                    throw IllegalStateException("Teste interrompido.")
                }

                completedCount = 0
                failedCount = 0

                for (i in taskIds.indices) {
                    states[i] =
                        NativeRuntime.getTaskState(taskIds[i])

                    if (states[i] == NativeRuntime.TASK_COMPLETED) {
                        results[i] =
                            NativeRuntime.getTaskResult(taskIds[i])
                        completedCount++

                        if (results[i] != expected) {
                            failedCount++
                        }
                    } else {
                        failedCount++
                    }
                }

                if (completedCount != taskCount || failedCount != 0) {
                    throw IllegalStateException(
                        "Nem todas as 24 tarefas concluíram com o resultado esperado."
                    )
                }

                pendingBeforeStop =
                    NativeRuntime.getPendingTaskCount()

                if (pendingBeforeStop != 0) {
                    throw IllegalStateException(
                        "Ainda existem tarefas pendentes após a conclusão."
                    )
                }

                val shutdownStart = SystemClock.elapsedRealtime()
                shutdownConfirmed = NativeRuntime.stopAllNativeThreads()
                shutdownMs =
                    SystemClock.elapsedRealtime() - shutdownStart

                if (!shutdownConfirmed) {
                    throw IllegalStateException(
                        "O runtime não confirmou o encerramento dos workers."
                    )
                }

                workersAfterStop = NativeRuntime.getNativeThreadCount()
                pendingAfterStop = NativeRuntime.getPendingTaskCount()

                if (workersAfterStop != 0 || pendingAfterStop != 0) {
                    throw IllegalStateException(
                        "O encerramento deixou workers ou tarefas pendentes."
                    )
                }

                val removedBeforeRestart =
                    NativeRuntime.clearFinishedTasks()

                if (removedBeforeRestart != taskCount ||
                    NativeRuntime.getTaskCount() != 0
                ) {
                    throw IllegalStateException(
                        "Não foi possível limpar os 24 registros concluídos."
                    )
                }

                if (destroyed) {
                    throw IllegalStateException("Teste interrompido.")
                }

                restartWorkerId = NativeRuntime.createNativeThread()
                if (restartWorkerId <= 0) {
                    throw IllegalStateException(
                        "Falha ao criar worker após o teste de carga."
                    )
                }

                restartTaskId =
                    NativeRuntime.enqueueSumTask(restartLimit)

                if (restartTaskId <= 0) {
                    throw IllegalStateException(
                        "Falha ao enviar tarefa após a reinicialização."
                    )
                }

                val restartDeadline =
                    SystemClock.elapsedRealtime() + 5000L

                while (!destroyed &&
                    SystemClock.elapsedRealtime() < restartDeadline
                ) {
                    restartState =
                        NativeRuntime.getTaskState(restartTaskId)

                    if (restartState == NativeRuntime.TASK_COMPLETED) {
                        restartResult =
                            NativeRuntime.getTaskResult(restartTaskId)
                        break
                    }

                    if (restartState == NativeRuntime.TASK_CANCELLED ||
                        restartState == NativeRuntime.TASK_NOT_FOUND
                    ) {
                        break
                    }

                    Thread.sleep(5)
                }

                if (restartState != NativeRuntime.TASK_COMPLETED ||
                    restartResult != restartExpected
                ) {
                    throw IllegalStateException(
                        "A tarefa após a reinicialização falhou."
                    )
                }

            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: LinkageError) {
                error = "Erro JNI: ${e.message}"
            } finally {
                if (ownsRuntimeResources) {
                    try {
                        NativeRuntime.stopAllNativeThreads()
                        removedCount = NativeRuntime.clearFinishedTasks()
                        tasksAfterCleanup = NativeRuntime.getTaskCount()
                    } catch (e: Exception) {
                        error = error ?: "Falha na limpeza: ${e.message}"
                    } catch (e: LinkageError) {
                        error = error ?: "Falha JNI na limpeza: ${e.message}"
                    }
                }
            }

            val elapsedMs =
                SystemClock.elapsedRealtime() - startedAt

            val approved =
                error == null &&
                workerIds.size == workerCount &&
                workerIds.distinct().size == workerCount &&
                taskIds.size == taskCount &&
                taskIds.distinct().size == taskCount &&
                completedCount == taskCount &&
                failedCount == 0 &&
                peakRunning > 0 &&
                pendingBeforeStop == 0 &&
                shutdownConfirmed &&
                workersAfterStop == 0 &&
                pendingAfterStop == 0 &&
                restartWorkerId > 0 &&
                restartTaskId > 0 &&
                restartState == NativeRuntime.TASK_COMPLETED &&
                restartResult == restartExpected &&
                tasksAfterCleanup == 0

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DE ESTABILIDADE SOB CARGA")
                appendLine("==============================")
                appendLine()

                appendLine("WORKERS")
                appendLine("------------------------------")
                appendLine("Workers solicitados: $workerCount")
                appendLine("Workers criados: ${workerIds.size}")
                appendLine("IDs: ${workerIds.joinToString()}")
                appendLine("Pico de tarefas simultâneas: $peakRunning")
                appendLine()

                appendLine("TAREFAS")
                appendLine("------------------------------")
                appendLine("Tarefas enviadas: $taskCount")
                appendLine("Limite por tarefa: $taskLimit")
                appendLine("Tarefas concluídas: $completedCount / $taskCount")
                appendLine("Resultados incorretos/falhas: $failedCount")
                appendLine("Resultado esperado por tarefa: $expected")

                for (i in taskIds.indices) {
                    appendLine()
                    appendLine("TAREFA ${i + 1}")
                    appendLine("ID: ${taskIds.getOrNull(i) ?: -1}")
                    appendLine(
                        "Estado: " +
                        when (states[i]) {
                            NativeRuntime.TASK_COMPLETED -> "CONCLUÍDA"
                            NativeRuntime.TASK_RUNNING -> "EXECUTANDO"
                            NativeRuntime.TASK_PENDING -> "PENDENTE"
                            NativeRuntime.TASK_CANCELLED -> "CANCELADA"
                            NativeRuntime.TASK_PAUSED -> "PAUSADA"
                            else -> "DESCONHECIDO"
                        }
                    )
                    appendLine("Esperado: $expected")
                    appendLine("Obtido: ${results[i]}")
                    appendLine(
                        "Verificação: " +
                        if (results[i] == expected &&
                            states[i] == NativeRuntime.TASK_COMPLETED
                        ) "CORRETO" else "FALHOU"
                    )
                }

                appendLine()
                appendLine("ENCERRAMENTO")
                appendLine("------------------------------")
                appendLine("Pendentes antes: $pendingBeforeStop")
                appendLine("Confirmado pelo runtime: ${if (shutdownConfirmed) "SIM" else "NÃO"}")
                appendLine("Workers restantes: $workersAfterStop")
                appendLine("Pendentes restantes: $pendingAfterStop")
                appendLine("Tempo de encerramento: $shutdownMs ms")

                appendLine()
                appendLine("REINICIALIZAÇÃO")
                appendLine("------------------------------")
                appendLine("Worker: $restartWorkerId")
                appendLine("Tarefa: $restartTaskId")
                appendLine(
                    "Estado: " +
                    if (restartState == NativeRuntime.TASK_COMPLETED)
                        "CONCLUÍDA" else "NÃO CONCLUÍDA"
                )
                appendLine("Esperado: $restartExpected")
                appendLine("Obtido: $restartResult")

                appendLine()
                appendLine("LIMPEZA")
                appendLine("------------------------------")
                appendLine("Registros removidos: $removedCount")
                appendLine("Tarefas restantes: $tasksAfterCleanup")
                appendLine("Tempo total: $elapsedMs ms")

                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("------------------------------")
                    appendLine(error)
                }

                appendLine()
                appendLine("==============================")
                appendLine(
                    "RESULTADO: " +
                    if (approved) "APROVADO" else "REPROVADO"
                )
                appendLine("==============================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    if (approved) "Estabilidade aprovada"
                    else "Resultado do teste de estabilidade",
                    report,
                    false
                )
            }
        }.start()
    }


    // ==========================================
    // TESTE DE ESTRESSE REPETITIVO - 10 CICLOS
    // ==========================================

    private fun testNativeRepeatedStress() {
        if (analyzing) return

        startLoading(
            "Teste de estresse repetitivo",
            "Executando 10 ciclos com 8 workers e 24 tarefas por ciclo.\n\n" +
            "O teste verificará resultados, encerramento e limpeza em cada ciclo."
        )

        Thread {
            val cycles = 10
            val workerCount = 8
            val taskCount = 24
            val taskLimit = 5_000_000L
            val expected = taskLimit * (taskLimit + 1L) / 2L

            val cycleReports = mutableListOf<String>()
            var totalWorkersCreated = 0
            var totalTasksSubmitted = 0
            var totalTasksCompleted = 0
            var totalWrongResults = 0
            var totalRecordsRemoved = 0
            var peakRunningOverall = 0
            var successfulCycles = 0
            var totalShutdownMs = 0L
            var totalCycleMs = 0L
            var finalWorkers = -1
            var finalPending = -1
            var finalTaskCount = -1
            var ownsRuntimeResources = false
            var error: String? = null

            val startedAt = SystemClock.elapsedRealtime()

            try {
                val runtime = NativeRuntime.initialize()
                if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
                    throw IllegalStateException(runtime.message)
                }

                if (NativeRuntime.getNativeThreadCount() != 0 ||
                    NativeRuntime.getTaskCount() != 0
                ) {
                    throw IllegalStateException(
                        "O gerenciador não está vazio. Encerre os workers " +
                        "e limpe as tarefas antes de iniciar o teste."
                    )
                }

                ownsRuntimeResources = true

                for (cycle in 1..cycles) {
                    if (destroyed) {
                        throw IllegalStateException("Teste interrompido pelo usuário.")
                    }

                    val cycleStart = SystemClock.elapsedRealtime()
                    val workerIds = mutableListOf<Int>()
                    val taskIds = mutableListOf<Int>()
                    val taskResults = LongArray(taskCount) { -1L }
                    val taskStates = IntArray(taskCount) {
                        NativeRuntime.TASK_NOT_FOUND
                    }

                    var cyclePeakRunning = 0
                    var cycleCompleted = 0
                    var cycleWrong = 0
                    var cycleShutdownConfirmed = false
                    var cycleShutdownMs = -1L
                    var cycleRemoved = -1
                    var cycleWorkersAfterStop = -1
                    var cyclePendingAfterStop = -1
                    var cycleError: String? = null

                    try {
                        repeat(workerCount) { workerIndex ->
                            val workerId = NativeRuntime.createNativeThread()
                            if (workerId <= 0) {
                                throw IllegalStateException(
                                    "Ciclo $cycle: falha ao criar worker ${workerIndex + 1}."
                                )
                            }
                            workerIds.add(workerId)
                        }

                        if (workerIds.size != workerCount ||
                            workerIds.distinct().size != workerCount
                        ) {
                            throw IllegalStateException(
                                "Ciclo $cycle: IDs de workers inválidos ou repetidos."
                            )
                        }

                        totalWorkersCreated += workerIds.size

                        repeat(taskCount) { taskIndex ->
                            val taskId = NativeRuntime.enqueueSumTask(taskLimit)
                            if (taskId <= 0) {
                                throw IllegalStateException(
                                    "Ciclo $cycle: falha ao enviar tarefa ${taskIndex + 1}."
                                )
                            }
                            taskIds.add(taskId)
                        }

                        if (taskIds.size != taskCount ||
                            taskIds.distinct().size != taskCount
                        ) {
                            throw IllegalStateException(
                                "Ciclo $cycle: IDs de tarefas inválidos ou repetidos."
                            )
                        }

                        totalTasksSubmitted += taskIds.size

                        val deadline =
                            SystemClock.elapsedRealtime() + 30_000L

                        while (!destroyed &&
                            SystemClock.elapsedRealtime() < deadline
                        ) {
                            var runningNow = 0
                            var completedNow = 0
                            var failedNow = 0

                            for (i in taskIds.indices) {
                                taskStates[i] =
                                    NativeRuntime.getTaskState(taskIds[i])

                                when (taskStates[i]) {
                                    NativeRuntime.TASK_RUNNING -> runningNow++
                                    NativeRuntime.TASK_COMPLETED -> completedNow++
                                    NativeRuntime.TASK_CANCELLED,
                                    NativeRuntime.TASK_NOT_FOUND -> failedNow++
                                }
                            }

                            if (runningNow > cyclePeakRunning) {
                                cyclePeakRunning = runningNow
                            }

                            if (completedNow == taskCount) break

                            if (failedNow > 0) {
                                throw IllegalStateException(
                                    "Ciclo $cycle: tarefa cancelada ou não encontrada."
                                )
                            }

                            Thread.sleep(2)
                        }

                        if (destroyed) {
                            throw IllegalStateException("Teste interrompido pelo usuário.")
                        }

                        for (i in taskIds.indices) {
                            taskStates[i] =
                                NativeRuntime.getTaskState(taskIds[i])

                            if (taskStates[i] == NativeRuntime.TASK_COMPLETED) {
                                taskResults[i] =
                                    NativeRuntime.getTaskResult(taskIds[i])
                                cycleCompleted++

                                if (taskResults[i] != expected) {
                                    cycleWrong++
                                }
                            } else {
                                cycleWrong++
                            }
                        }

                        if (cycleCompleted != taskCount || cycleWrong != 0) {
                            throw IllegalStateException(
                                "Ciclo $cycle: resultados incompletos ou incorretos."
                            )
                        }

                        val pendingBeforeStop =
                            NativeRuntime.getPendingTaskCount()

                        if (pendingBeforeStop != 0) {
                            throw IllegalStateException(
                                "Ciclo $cycle: existem tarefas pendentes antes do encerramento."
                            )
                        }

                        val shutdownStart = SystemClock.elapsedRealtime()
                        cycleShutdownConfirmed =
                            NativeRuntime.stopAllNativeThreads()
                        cycleShutdownMs =
                            SystemClock.elapsedRealtime() - shutdownStart
                        totalShutdownMs += cycleShutdownMs

                        if (!cycleShutdownConfirmed) {
                            throw IllegalStateException(
                                "Ciclo $cycle: runtime não confirmou o encerramento."
                            )
                        }

                        cycleWorkersAfterStop =
                            NativeRuntime.getNativeThreadCount()
                        cyclePendingAfterStop =
                            NativeRuntime.getPendingTaskCount()

                        if (cycleWorkersAfterStop != 0 ||
                            cyclePendingAfterStop != 0
                        ) {
                            throw IllegalStateException(
                                "Ciclo $cycle: sobraram workers ou tarefas pendentes."
                            )
                        }

                        cycleRemoved = NativeRuntime.clearFinishedTasks()
                        totalRecordsRemoved += cycleRemoved

                        val remaining = NativeRuntime.getTaskCount()
                        if (cycleRemoved != taskCount || remaining != 0) {
                            throw IllegalStateException(
                                "Ciclo $cycle: limpeza incompleta ($remaining registros restantes)."
                            )
                        }

                        totalTasksCompleted += cycleCompleted
                        totalWrongResults += cycleWrong
                        if (cyclePeakRunning > peakRunningOverall) {
                            peakRunningOverall = cyclePeakRunning
                        }

                        successfulCycles++
                    } catch (e: Exception) {
                        cycleError = e.message ?: "Erro desconhecido."
                        throw e
                    } finally {
                        // Garante que um ciclo com falha também não deixe workers ativos.
                        try {
                            NativeRuntime.stopAllNativeThreads()
                            val remaining = NativeRuntime.getTaskCount()
                            if (remaining > 0) {
                                val removed = NativeRuntime.clearFinishedTasks()
                                if (cycleRemoved < 0) {
                                    cycleRemoved = removed
                                    totalRecordsRemoved += removed
                                }
                            }
                        } catch (cleanupError: Exception) {
                            cycleError = cycleError
                                ?: "Falha na limpeza do ciclo: ${cleanupError.message}"
                        }
                    }

                    val cycleElapsed =
                        SystemClock.elapsedRealtime() - cycleStart
                    totalCycleMs += cycleElapsed

                    cycleReports.add(
                        buildString {
                            appendLine("CICLO $cycle")
                            appendLine("------------------------------")
                            appendLine("Workers criados: ${workerIds.size} / $workerCount")
                            appendLine("Tarefas enviadas: ${taskIds.size} / $taskCount")
                            appendLine("Tarefas concluídas: $cycleCompleted / $taskCount")
                            appendLine("Resultados incorretos: $cycleWrong")
                            appendLine("Pico simultâneo: $cyclePeakRunning")
                            appendLine("Encerramento confirmado: ${if (cycleShutdownConfirmed) "SIM" else "NÃO"}")
                            appendLine("Tempo de encerramento: $cycleShutdownMs ms")
                            appendLine("Workers restantes: $cycleWorkersAfterStop")
                            appendLine("Pendentes restantes: $cyclePendingAfterStop")
                            appendLine("Registros removidos: $cycleRemoved")
                            appendLine("Tempo do ciclo: $cycleElapsed ms")
                            if (cycleError != null) {
                                appendLine("Erro: $cycleError")
                            }
                        }
                    )
                }
            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: LinkageError) {
                error = "Erro JNI: ${e.message}"
            } finally {
                if (ownsRuntimeResources) {
                    try {
                        NativeRuntime.stopAllNativeThreads()
                        if (NativeRuntime.getTaskCount() > 0) {
                            totalRecordsRemoved +=
                                NativeRuntime.clearFinishedTasks()
                        }
                        finalWorkers = NativeRuntime.getNativeThreadCount()
                        finalPending = NativeRuntime.getPendingTaskCount()
                        finalTaskCount = NativeRuntime.getTaskCount()
                    } catch (cleanupError: Exception) {
                        error = error
                            ?: "Falha na limpeza final: ${cleanupError.message}"
                    } catch (cleanupError: LinkageError) {
                        error = error
                            ?: "Falha JNI na limpeza final: ${cleanupError.message}"
                    }
                }
            }

            val elapsedMs =
                SystemClock.elapsedRealtime() - startedAt

            val approved =
                error == null &&
                successfulCycles == cycles &&
                totalWorkersCreated == cycles * workerCount &&
                totalTasksSubmitted == cycles * taskCount &&
                totalTasksCompleted == cycles * taskCount &&
                totalWrongResults == 0 &&
                peakRunningOverall > 0 &&
                finalWorkers == 0 &&
                finalPending == 0 &&
                finalTaskCount == 0

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DE ESTRESSE REPETITIVO")
                appendLine("==============================")
                appendLine()
                appendLine("CONFIGURAÇÃO")
                appendLine("------------------------------")
                appendLine("Ciclos solicitados: $cycles")
                appendLine("Workers por ciclo: $workerCount")
                appendLine("Tarefas por ciclo: $taskCount")
                appendLine("Limite por tarefa: $taskLimit")
                appendLine("Resultado esperado por tarefa: $expected")
                appendLine()
                appendLine("RESUMO GERAL")
                appendLine("------------------------------")
                appendLine("Ciclos aprovados: $successfulCycles / $cycles")
                appendLine("Workers criados no total: $totalWorkersCreated")
                appendLine("Tarefas enviadas: $totalTasksSubmitted")
                appendLine("Tarefas concluídas: $totalTasksCompleted")
                appendLine("Resultados incorretos: $totalWrongResults")
                appendLine("Pico simultâneo observado: $peakRunningOverall")
                appendLine("Tempo acumulado de encerramento: $totalShutdownMs ms")
                appendLine("Registros removidos: $totalRecordsRemoved")
                appendLine()
                appendLine("DETALHES DOS CICLOS")
                appendLine("==============================")
                appendLine()
                cycleReports.forEach {
                    appendLine(it)
                    appendLine()
                }
                appendLine("LIMPEZA FINAL")
                appendLine("------------------------------")
                appendLine("Workers restantes: $finalWorkers")
                appendLine("Tarefas pendentes: $finalPending")
                appendLine("Registros restantes: $finalTaskCount")
                appendLine("Tempo dos ciclos: $totalCycleMs ms")
                appendLine("Tempo total: $elapsedMs ms")
                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("------------------------------")
                    appendLine(error)
                }
                appendLine()
                appendLine("==============================")
                appendLine(
                    "RESULTADO: " +
                    if (approved) "APROVADO" else "REPROVADO"
                )
                appendLine("==============================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    if (approved) "Estresse repetitivo aprovado"
                    else "Resultado do teste de estresse",
                    report,
                    false
                )
            }
        }.start()
    }


    // ==========================================
    // TESTE DE CAPACIDADE MÁXIMA DA FILA
    // ==========================================

    private fun testNativeQueueCapacity() {
        if (analyzing) return

        startLoading(
            "Teste de capacidade máxima da fila",
            "Preenchendo a fila com 256 tarefas antes de iniciar os workers.\n\n" +
            "Depois será testada a recusa da tarefa 257, o processamento, " +
            "a limpeza e a reutilização do runtime."
        )

        Thread {
            val maxTasks = 256
            val workerCount = 8
            val taskLimit = 100_000L
            val expected = taskLimit * (taskLimit + 1L) / 2L

            val taskIds = mutableListOf<Int>()
            val workerIds = mutableListOf<Int>()
            val taskResults = mutableListOf<Long>()
            val taskStates = mutableListOf<Int>()

            var acceptedTasks = 0
            var overflowTaskId = -1
            var overflowRejected = false
            var pendingBeforeWorkers = -1
            var allPendingBeforeWorkers = false
            var peakRunning = 0
            var completedTasks = 0
            var wrongResults = 0
            var workersCreated = 0
            var shutdownConfirmed = false
            var shutdownMs = -1L
            var workersAfterStop = -1
            var pendingAfterStop = -1
            var removedRecords = -1
            var tasksAfterCleanup = -1

            var restartWorkerId = -1
            var restartTaskId = -1
            var restartResult = -1L
            var restartState = NativeRuntime.TASK_NOT_FOUND
            val restartLimit = 10_000L
            val restartExpected =
                restartLimit * (restartLimit + 1L) / 2L

            var ownsRuntimeResources = false
            var error: String? = null
            val startedAt = SystemClock.elapsedRealtime()

            try {
                val runtime = NativeRuntime.initialize()
                if (runtime.state != NativeRuntime.RuntimeState.LOADED) {
                    throw IllegalStateException(runtime.message)
                }

                if (NativeRuntime.getNativeThreadCount() != 0 ||
                    NativeRuntime.getTaskCount() != 0
                ) {
                    throw IllegalStateException(
                        "O gerenciador não está vazio. Encerre os workers " +
                        "e limpe as tarefas antes de executar o teste."
                    )
                }

                ownsRuntimeResources = true

                // Enche a fila antes de criar workers para impedir
                // que tarefas sejam consumidas durante o teste de limite.
                repeat(maxTasks) { index ->
                    if (destroyed) {
                        throw IllegalStateException("Teste interrompido.")
                    }

                    val id = NativeRuntime.enqueueSumTask(taskLimit)
                    if (id <= 0) {
                        throw IllegalStateException(
                            "A fila recusou prematuramente a tarefa ${index + 1}."
                        )
                    }
                    taskIds.add(id)
                }

                acceptedTasks = taskIds.size

                overflowTaskId = NativeRuntime.enqueueSumTask(taskLimit)
                overflowRejected = overflowTaskId <= 0

                if (!overflowRejected) {
                    // Guarda o registro extra para processá-lo e limpá-lo
                    // com segurança, embora a capacidade esperada tenha falhado.
                    taskIds.add(overflowTaskId)
                }

                pendingBeforeWorkers =
                    NativeRuntime.getPendingTaskCount()

                allPendingBeforeWorkers =
                    taskIds.all {
                        NativeRuntime.getTaskState(it) ==
                            NativeRuntime.TASK_PENDING
                    }

                if (pendingBeforeWorkers != taskIds.size ||
                    !allPendingBeforeWorkers
                ) {
                    throw IllegalStateException(
                        "A fila não manteve todas as tarefas pendentes antes dos workers."
                    )
                }

                repeat(workerCount) { index ->
                    if (destroyed) {
                        throw IllegalStateException("Teste interrompido.")
                    }

                    val id = NativeRuntime.createNativeThread()
                    if (id <= 0) {
                        throw IllegalStateException(
                            "Falha ao criar o worker ${index + 1}."
                        )
                    }
                    workerIds.add(id)
                }

                workersCreated = workerIds.size

                if (workersCreated != workerCount ||
                    workerIds.distinct().size != workerCount
                ) {
                    throw IllegalStateException(
                        "Não foi possível criar os 8 workers com IDs exclusivos."
                    )
                }

                val deadline =
                    SystemClock.elapsedRealtime() + 60_000L

                while (!destroyed &&
                    SystemClock.elapsedRealtime() < deadline
                ) {
                    var runningNow = 0
                    var completedNow = 0
                    var failedNow = 0

                    for (id in taskIds) {
                        when (NativeRuntime.getTaskState(id)) {
                            NativeRuntime.TASK_RUNNING -> runningNow++
                            NativeRuntime.TASK_COMPLETED -> completedNow++
                            NativeRuntime.TASK_CANCELLED,
                            NativeRuntime.TASK_NOT_FOUND -> failedNow++
                        }
                    }

                    if (runningNow > peakRunning) {
                        peakRunning = runningNow
                    }

                    if (completedNow == taskIds.size) break

                    if (failedNow > 0) {
                        throw IllegalStateException(
                            "Uma ou mais tarefas foram canceladas ou desapareceram."
                        )
                    }

                    Thread.sleep(3)
                }

                if (destroyed) {
                    throw IllegalStateException("Teste interrompido.")
                }

                for (id in taskIds) {
                    val state = NativeRuntime.getTaskState(id)
                    taskStates.add(state)

                    if (state == NativeRuntime.TASK_COMPLETED) {
                        val result = NativeRuntime.getTaskResult(id)
                        taskResults.add(result)
                        completedTasks++

                        if (result != expected) {
                            wrongResults++
                        }
                    } else {
                        taskResults.add(-1L)
                        wrongResults++
                    }
                }

                if (completedTasks != taskIds.size || wrongResults != 0) {
                    throw IllegalStateException(
                        "Nem todas as tarefas concluíram com o resultado esperado."
                    )
                }

                if (NativeRuntime.getPendingTaskCount() != 0) {
                    throw IllegalStateException(
                        "Ainda existem tarefas pendentes após o processamento."
                    )
                }

                val shutdownStart = SystemClock.elapsedRealtime()
                shutdownConfirmed =
                    NativeRuntime.stopAllNativeThreads()
                shutdownMs =
                    SystemClock.elapsedRealtime() - shutdownStart

                if (!shutdownConfirmed) {
                    throw IllegalStateException(
                        "O runtime não confirmou o encerramento dos workers."
                    )
                }

                workersAfterStop = NativeRuntime.getNativeThreadCount()
                pendingAfterStop = NativeRuntime.getPendingTaskCount()

                if (workersAfterStop != 0 || pendingAfterStop != 0) {
                    throw IllegalStateException(
                        "O encerramento deixou workers ou tarefas pendentes."
                    )
                }

                removedRecords = NativeRuntime.clearFinishedTasks()
                tasksAfterCleanup = NativeRuntime.getTaskCount()

                if (removedRecords != taskIds.size ||
                    tasksAfterCleanup != 0
                ) {
                    throw IllegalStateException(
                        "A limpeza não removeu todos os registros."
                    )
                }

                if (destroyed) {
                    throw IllegalStateException("Teste interrompido.")
                }

                restartWorkerId = NativeRuntime.createNativeThread()
                if (restartWorkerId <= 0) {
                    throw IllegalStateException(
                        "Falha ao criar worker após liberar a fila."
                    )
                }

                restartTaskId =
                    NativeRuntime.enqueueSumTask(restartLimit)

                if (restartTaskId <= 0) {
                    throw IllegalStateException(
                        "A fila não aceitou tarefa após a limpeza."
                    )
                }

                val restartDeadline =
                    SystemClock.elapsedRealtime() + 5000L

                while (!destroyed &&
                    SystemClock.elapsedRealtime() < restartDeadline
                ) {
                    restartState =
                        NativeRuntime.getTaskState(restartTaskId)

                    if (restartState == NativeRuntime.TASK_COMPLETED) {
                        restartResult =
                            NativeRuntime.getTaskResult(restartTaskId)
                        break
                    }

                    if (restartState == NativeRuntime.TASK_CANCELLED ||
                        restartState == NativeRuntime.TASK_NOT_FOUND
                    ) {
                        break
                    }

                    Thread.sleep(5)
                }

                if (restartState != NativeRuntime.TASK_COMPLETED ||
                    restartResult != restartExpected
                ) {
                    throw IllegalStateException(
                        "A tarefa de verificação após a limpeza falhou."
                    )
                }

            } catch (e: Exception) {
                error = e.message ?: "Erro desconhecido."
            } catch (e: LinkageError) {
                error = "Erro JNI: ${e.message}"
            } finally {
                if (ownsRuntimeResources) {
                    try {
                        NativeRuntime.stopAllNativeThreads()
                        if (NativeRuntime.getTaskCount() > 0) {
                            val extraRemoved =
                                NativeRuntime.clearFinishedTasks()
                            if (removedRecords < 0) {
                                removedRecords = extraRemoved
                            }
                        }
                        if (workersAfterStop < 0) {
                            workersAfterStop =
                                NativeRuntime.getNativeThreadCount()
                        }
                        if (pendingAfterStop < 0) {
                            pendingAfterStop =
                                NativeRuntime.getPendingTaskCount()
                        }
                        if (tasksAfterCleanup < 0) {
                            tasksAfterCleanup =
                                NativeRuntime.getTaskCount()
                        }
                    } catch (cleanupError: Exception) {
                        error = error
                            ?: "Falha na limpeza final: ${cleanupError.message}"
                    } catch (cleanupError: LinkageError) {
                        error = error
                            ?: "Falha JNI na limpeza final: ${cleanupError.message}"
                    }
                }
            }

            val elapsedMs =
                SystemClock.elapsedRealtime() - startedAt

            val approved =
                error == null &&
                acceptedTasks == maxTasks &&
                overflowRejected &&
                pendingBeforeWorkers == maxTasks &&
                allPendingBeforeWorkers &&
                workersCreated == workerCount &&
                completedTasks == maxTasks &&
                wrongResults == 0 &&
                peakRunning > 0 &&
                shutdownConfirmed &&
                workersAfterStop == 0 &&
                pendingAfterStop == 0 &&
                removedRecords == maxTasks &&
                tasksAfterCleanup == 0 &&
                restartWorkerId > 0 &&
                restartTaskId > 0 &&
                restartState == NativeRuntime.TASK_COMPLETED &&
                restartResult == restartExpected

            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("TESTE DE CAPACIDADE MÁXIMA DA FILA")
                appendLine("==============================")
                appendLine()
                appendLine("CONFIGURAÇÃO")
                appendLine("------------------------------")
                appendLine("Capacidade esperada: $maxTasks tarefas")
                appendLine("Workers: $workerCount")
                appendLine("Limite por tarefa: $taskLimit")
                appendLine("Resultado esperado: $expected")
                appendLine()
                appendLine("PREENCHIMENTO DA FILA")
                appendLine("------------------------------")
                appendLine("Tarefas aceitas: $acceptedTasks / $maxTasks")
                appendLine("Tarefa 257 rejeitada: ${if (overflowRejected) "SIM" else "NÃO"}")
                appendLine("ID retornado para tarefa 257: $overflowTaskId")
                appendLine("Tarefas pendentes antes dos workers: $pendingBeforeWorkers")
                appendLine("Todas pendentes antes dos workers: ${if (allPendingBeforeWorkers) "SIM" else "NÃO"}")
                appendLine()
                appendLine("PROCESSAMENTO")
                appendLine("------------------------------")
                appendLine("Workers criados: $workersCreated / $workerCount")
                appendLine("IDs: ${workerIds.joinToString()}")
                appendLine("Pico simultâneo: $peakRunning")
                appendLine("Tarefas processadas: $completedTasks / ${taskIds.size}")
                appendLine("Resultados incorretos: $wrongResults")
                appendLine()

                for (i in taskIds.indices) {
                    appendLine("TAREFA ${i + 1}")
                    appendLine("ID: ${taskIds[i]}")
                    appendLine(
                        "Estado: " +
                        if (taskStates.getOrNull(i) ==
                            NativeRuntime.TASK_COMPLETED
                        ) "CONCLUÍDA" else "FALHOU"
                    )
                    appendLine("Esperado: $expected")
                    appendLine("Obtido: ${taskResults.getOrNull(i) ?: -1L}")
                    appendLine(
                        "Verificação: " +
                        if (taskResults.getOrNull(i) == expected)
                            "CORRETO" else "FALHOU"
                    )
                    appendLine()
                }

                appendLine("ENCERRAMENTO")
                appendLine("------------------------------")
                appendLine("Confirmado pelo runtime: ${if (shutdownConfirmed) "SIM" else "NÃO"}")
                appendLine("Tempo de encerramento: $shutdownMs ms")
                appendLine("Workers restantes: $workersAfterStop")
                appendLine("Pendentes restantes: $pendingAfterStop")
                appendLine()
                appendLine("LIMPEZA E REUTILIZAÇÃO")
                appendLine("------------------------------")
                appendLine("Registros removidos: $removedRecords")
                appendLine("Registros restantes: $tasksAfterCleanup")
                appendLine("Worker após limpeza: $restartWorkerId")
                appendLine("Tarefa após limpeza: $restartTaskId")
                appendLine(
                    "Estado da tarefa: " +
                    if (restartState == NativeRuntime.TASK_COMPLETED)
                        "CONCLUÍDA" else "FALHOU"
                )
                appendLine("Resultado esperado: $restartExpected")
                appendLine("Resultado obtido: $restartResult")
                appendLine()
                appendLine("Tempo total: $elapsedMs ms")

                if (error != null) {
                    appendLine()
                    appendLine("ERRO")
                    appendLine("------------------------------")
                    appendLine(error)
                }

                appendLine()
                appendLine("==============================")
                appendLine(
                    "RESULTADO: " +
                    if (approved) "APROVADO" else "REPROVADO"
                )
                appendLine("==============================")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    if (approved) "Capacidade máxima aprovada"
                    else "Resultado do teste de capacidade",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES DE MEMÓRIA UCRT
    // ==========================================

    private fun testUcrtMemoryFunctions() {
        if (analyzing) return

        startLoading(
            "Teste das funções de memória UCRT",
            "Validando malloc, calloc, realloc e free " +
                "por meio da camada de compatibilidade nativa."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtMemoryFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES DE MEMÓRIA UCRT\n" +
                    "========================================\n\n" +
                    "Falha durante o teste: ${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES DE MEMÓRIA UCRT\n" +
                    "========================================\n\n" +
                    "Falha JNI: ${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved = report.contains("APROVADO", ignoreCase = true) &&
                    !report.contains("REPROVADO", ignoreCase = true)

                showReport(
                    if (approved) "Funções de memória UCRT aprovadas"
                    else "Resultado do teste de memória UCRT",
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES HEAP UCRT
    // ==========================================

    private fun testUcrtHeapFunctions() {
        if (analyzing) return

        startLoading(
            "Teste das funções HEAP UCRT",
            "Validando malloc, calloc, realloc e free " +
                "na camada de gerenciamento de memória nativa."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtHeapFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES HEAP UCRT\n" +
                    "========================================\n\n" +
                    "Falha durante o teste: " +
                    "${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES HEAP UCRT\n" +
                    "========================================\n\n" +
                    "Falha JNI: " +
                    "${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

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
                    UcrtBaseRegistry.markHeapFunctionsImplemented()
                }

                showReport(
                    if (approved) {
                        "Funções HEAP UCRT aprovadas"
                    } else {
                        "Resultado do teste HEAP UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES DE STRINGS UCRT
    // ==========================================

    private fun testUcrtStringFunctions() {
        if (analyzing) return

        startLoading(
            "Teste das funções de Strings UCRT",
            "Validando strlen, strcmp, strcpy, strncpy, " +
                "strcat, strchr, strstr e _stricmp."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtStringFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES DE STRINGS UCRT\n" +
                    "========================================\n\n" +
                    "Falha durante o teste: " +
                    "${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES DE STRINGS UCRT\n" +
                    "========================================\n\n" +
                    "Falha JNI: " +
                    "${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("APROVADO", ignoreCase = true) &&
                    !report.contains("REPROVADO", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções de Strings UCRT aprovadas"
                    } else {
                        "Resultado do teste de Strings UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES DE ENTRADA E SAÍDA UCRT
    // ==========================================

    private fun testUcrtStdioFunctions() {
        if (analyzing) return

        startLoading(
            "Teste das funções de Entrada e Saída UCRT",
            "Validando printf, sprintf, snprintf, puts, putchar " +
                "e operações básicas de arquivos no cache privado do aplicativo."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtStdioFunctions(
                    cacheDir.absolutePath
                )
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES DE ENTRADA E SAÍDA UCRT\n" +
                    "========================================\n\n" +
                    "Falha durante o teste: ${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES DE ENTRADA E SAÍDA UCRT\n" +
                    "========================================\n\n" +
                    "Falha JNI: ${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções de Entrada e Saída UCRT aprovadas"
                    } else {
                        "Resultado do teste de Entrada e Saída UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES MATEMÁTICAS UCRT
    // ==========================================

    private fun testUcrtMathFunctions() {
        if (analyzing) return

        startLoading(
            "Teste das funções Matemáticas UCRT",
            "Validando abs, labs, llabs, sqrt, pow, ceil, floor, round, " +
                "trunc, sin, cos, tan, asin, acos, atan, atan2, log, " +
                "log10, exp e fmod."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtMathFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES MATEMÁTICAS UCRT\n" +
                    "========================================\n\n" +
                    "Falha durante o teste: ${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES MATEMÁTICAS UCRT\n" +
                    "========================================\n\n" +
                    "Falha JNI: ${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções Matemáticas UCRT aprovadas"
                    } else {
                        "Resultado do teste Matemático UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES DE DATA E HORA UCRT
    // ==========================================

    private fun testUcrtTimeFunctions() {
        if (analyzing) return

        startLoading(
            "Teste das funções de Data e Hora UCRT",
            "Validando time, clock, difftime, mktime, localtime, " +
                "gmtime, asctime, ctime e strftime."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtTimeFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\\n" +
                    "TESTE DAS FUNÇÕES DE DATA E HORA UCRT\\n" +
                    "========================================\\n\\n" +
                    "Falha durante o teste: ${e.message ?: "Erro desconhecido."}\\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\\n" +
                    "TESTE DAS FUNÇÕES DE DATA E HORA UCRT\\n" +
                    "========================================\\n\\n" +
                    "Falha JNI: ${e.message ?: "Método nativo indisponível."}\\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções de Data e Hora UCRT aprovadas"
                    } else {
                        "Resultado do teste de Data e Hora UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES CTYPE UCRT
    // ==========================================

    private fun testUcrtCtypeFunctions() {
        if (analyzing) return

        startLoading(
            "Teste das funções CTYPE UCRT",
            "Validando isalpha, isdigit, isalnum, islower, isupper, " +
                "isspace, ispunct, isxdigit, isprint, isgraph, " +
                "iscntrl, tolower e toupper."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtCtypeFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES CTYPE UCRT\n" +
                    "========================================\n\n" +
                    "Falha durante o teste: ${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES CTYPE UCRT\n" +
                    "========================================\n\n" +
                    "Falha JNI: ${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções CTYPE UCRT aprovadas"
                    } else {
                        "Resultado do teste CTYPE UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES WCTYPE UCRT
    // ==========================================

    private fun testUcrtWctypeFunctions() {
        if (analyzing) return

        startLoading(
            "Teste das funções WCTYPE UCRT",
            "Validando iswalpha, iswdigit, iswalnum, iswlower, iswupper, " +
                "iswspace, iswpunct, iswxdigit, iswprint, iswgraph, " +
                "iswcntrl, towlower e towupper, incluindo a segurança WEOF."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtWctypeFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES WCTYPE UCRT\n" +
                    "========================================\n\n" +
                    "Falha durante o teste: ${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES WCTYPE UCRT\n" +
                    "========================================\n\n" +
                    "Falha JNI: ${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções WCTYPE UCRT aprovadas"
                    } else {
                        "Resultado do teste WCTYPE UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES WCHAR UCRT
    // ==========================================

    private fun testUcrtWcharFunctions() {
        if (analyzing) return

        startLoading(
            "Teste das funções WCHAR UCRT",
            "Validando wcslen, wcscmp, wcsncmp, wcscpy, wcsncpy, " +
                "wcscat, wcsncat, wcschr, wcsrchr, wcsstr, " +
                "wcspbrk, wcsspn e wcscspn."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtWcharFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES WCHAR UCRT\n" +
                    "========================================\n\n" +
                    "Falha durante o teste: ${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES WCHAR UCRT\n" +
                    "========================================\n\n" +
                    "Falha JNI: ${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções WCHAR UCRT aprovadas"
                    } else {
                        "Resultado do teste WCHAR UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS CONVERSÕES NUMÉRICAS WCHAR UCRT
    // ==========================================

    private fun testUcrtWcharConvertFunctions() {
        if (analyzing) return

        startLoading(
            "Conversões numéricas WCHAR UCRT",
            "Validando wcstol, wcstoul, wcstoll, wcstoull, " +
                "wcstof, wcstod e wcstold."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtWcharConvertFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS CONVERSÕES NUMÉRICAS WCHAR UCRT\n" +
                    "========================================\n\n" +
                    "Falha durante o teste: ${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS CONVERSÕES NUMÉRICAS WCHAR UCRT\n" +
                    "========================================\n\n" +
                    "Falha JNI: ${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Conversões numéricas WCHAR aprovadas"
                    } else {
                        "Resultado das conversões numéricas WCHAR"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES MULTIBYTE UCRT
    // ==========================================

    private fun testUcrtMultibyteFunctions() {
        if (analyzing) return

        startLoading(
            "Funções MULTIBYTE UCRT",
            "Validando mbstowcs, wcstombs, mbsrtowcs, wcsrtombs, " +
                "mbrtowc, wcrtomb, mbsinit, btowc e wctob."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtMultibyteFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES MULTIBYTE UCRT\n" +
                    "========================================\n\n" +
                    "Falha durante o teste: ${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES MULTIBYTE UCRT\n" +
                    "========================================\n\n" +
                    "Falha JNI: ${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções MULTIBYTE UCRT aprovadas"
                    } else {
                        "Resultado do teste MULTIBYTE UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES ENVIRONMENT UCRT
    // ==========================================

    private fun testUcrtEnvironmentFunctions() {
        if (analyzing) return

        startLoading(
            "Funções ENVIRONMENT UCRT",
            "Validando getenv, setenv, unsetenv e putenv."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtEnvironmentFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\\n" +
                    "TESTE DAS FUNÇÕES ENVIRONMENT UCRT\\n" +
                    "========================================\\n\\n" +
                    "Falha durante o teste: ${e.message ?: "Erro desconhecido."}\\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\\n" +
                    "TESTE DAS FUNÇÕES ENVIRONMENT UCRT\\n" +
                    "========================================\\n\\n" +
                    "Falha JNI: ${e.message ?: "Método nativo indisponível."}\\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções ENVIRONMENT UCRT aprovadas"
                    } else {
                        "Resultado do teste ENVIRONMENT UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES PROCESS UCRT
    // ==========================================

    private fun testUcrtProcessFunctions() {
        if (analyzing) return

        startLoading(
            "Funções PROCESS UCRT",
            "Validando as funções de processo disponíveis no runtime nativo."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtProcessFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES PROCESS UCRT\n" +
                    "========================================\n\n" +
                    "Falha durante o teste: ${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES PROCESS UCRT\n" +
                    "========================================\n\n" +
                    "Falha JNI: ${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções PROCESS UCRT aprovadas"
                    } else {
                        "Resultado do teste PROCESS UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES THREADS UCRT
    // ==========================================

    private fun testUcrtThreadsFunctions() {
        if (analyzing) return

        startLoading(
            "Funções THREADS UCRT",
            "Validando criação, sincronização, operações atômicas " +
                "e encerramento cooperativo de threads no runtime C++ do Android."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtThreadsFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES THREADS UCRT\n" +
                    "========================================\n\n" +
                    "Falha durante o teste: ${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNÇÕES THREADS UCRT\n" +
                    "========================================\n\n" +
                    "Falha JNI: ${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções THREADS UCRT aprovadas"
                    } else {
                        "Resultado do teste THREADS UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES FILESYSTEM UCRT
    // ==========================================

    private fun testUcrtFilesystemFunctions() {
        if (analyzing) return

        startLoading(
            "Funções FILESYSTEM UCRT",
            "Testando arquivos, diretórios, leitura, gravação, " +
                "metadados, operações inválidas e limpeza isolada."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtFilesystemFunctions(
                    cacheDir.absolutePath
                )
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNCOES FILESYSTEM UCRT\n" +
                    "ERRO: ${e.message}\nRESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", true) &&
                    !report.contains("RESULTADO: REPROVADO", true)

                showReport(
                    if (approved) {
                        "Funções FILESYSTEM UCRT aprovadas"
                    } else {
                        "Resultado do teste FILESYSTEM UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES ERROR UCRT
    // ==========================================

    private fun testUcrtErrorFunctions() {
        if (analyzing) return

        startLoading(
            "Funções ERROR UCRT",
            "Validando errno, mensagens de erro, strerror, strerror_s, " +
                "perror, wrappers de doserrno, isolamento entre threads " +
                "e estabilidade."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtErrorFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNCOES ERROR UCRT\n" +
                    "ERRO: ${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNCOES ERROR UCRT\n" +
                    "ERRO JNI: ${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true) &&
                    report.contains("Falhas: 0", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções ERROR UCRT aprovadas"
                    } else {
                        "Resultado do teste ERROR UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES SIGNAL UCRT
    // ==========================================

    private fun testUcrtSignalFunctions() {
        if (analyzing) return

        startLoading(
            "Funções SIGNAL UCRT",
            "Validando signal() e raise(), além das operações POSIX/Bionic " +
                "de conjuntos, máscaras e sinais pendentes. Os handlers e " +
                "as máscaras serão restaurados ao final do teste."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtSignalFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNCOES SIGNAL UCRT\n" +
                    "ERRO: ${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNCOES SIGNAL UCRT\n" +
                    "ERRO JNI: ${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true) &&
                    report.contains("Microtestes aprovados: 29/29", ignoreCase = true) &&
                    report.contains("Falhas: 0", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções SIGNAL UCRT aprovadas"
                    } else {
                        "Resultado do teste SIGNAL UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES SEARCH / SORT UCRT
    // ==========================================

    private fun testUcrtSearchSortFunctions() {
        if (analyzing) return

        startLoading(
            "Funções SEARCH / SORT UCRT",
            "Validando qsort() e bsearch() com arrays numéricos, " +
                "valores duplicados, estruturas, comparadores, limites, " +
                "pesquisas existentes e inexistentes. O teste exercita " +
                "a implementação da biblioteca C do Android (Bionic), " +
                "não a Microsoft UCRT real."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtSearchSortFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\\n" +
                    "TESTE DAS FUNCOES SEARCH / SORT UCRT\\n" +
                    "ERRO: ${e.message ?: "Erro desconhecido."}\\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\\n" +
                    "TESTE DAS FUNCOES SEARCH / SORT UCRT\\n" +
                    "ERRO JNI: ${e.message ?: "Método nativo indisponível."}\\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true) &&
                    report.contains("Falhas: 0", ignoreCase = true)

                showReport(
                    if (approved) {
                        "Funções SEARCH / SORT aprovadas"
                    } else {
                        "Resultado do teste SEARCH / SORT UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES CONIO UCRT
    // ==========================================

    private fun testUcrtConioFunctions() {
        if (analyzing) return

        startLoading(
            "Funções CONIO UCRT",
            "Testando o console virtual do PES Native: entrada e saída, " +
                "eco, fila de caracteres, funções wide e limites de buffer. " +
                "O teste não utiliza console físico nem entrada bloqueante. " +
                "Ele não comprova a Microsoft UCRT real."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtConioFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\\n" +
                    "TESTE DAS FUNCOES CONIO UCRT\\n" +
                    "ERRO: ${e.message ?: "Erro desconhecido."}\\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\\n" +
                    "TESTE DAS FUNCOES CONIO UCRT\\n" +
                    "ERRO JNI: ${e.message ?: "Método nativo indisponível."}\\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true) &&
                    report.contains("Microtestes executados: 30/30", ignoreCase = true) &&
                    report.contains("Microtestes aprovados: 30/30", ignoreCase = true) &&
                    report.contains("Falhas: 0", ignoreCase = true) &&
                    report.contains(
                        "Microsoft UCRT real: NAO VERIFICADA",
                        ignoreCase = true
                    )

                showReport(
                    if (approved) {
                        "Console virtual CONIO aprovado"
                    } else {
                        "Resultado do teste CONIO UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // TESTE DAS FUNÇÕES RUNTIME UCRT
    // ==========================================

    private fun testUcrtRuntimeFunctions() {
        if (analyzing) return

        startLoading(
            "Funções RUNTIME UCRT",
            "Executando os testes seguros do runtime C++ disponível no " +
                "Android: estado de exceções, exception_ptr, handlers de " +
                "terminação e de alocação, além da identificação do padrão " +
                "C++. Nenhum handler fatal será disparado e nenhuma função " +
                "exit(), abort() ou equivalente será executada. " +
                "Este teste não valida a Microsoft UCRT real."
        )

        Thread {
            val report = try {
                NativeRuntime.testUcrtRuntimeFunctions()
            } catch (e: Exception) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNCOES RUNTIME UCRT\n" +
                    "ERRO: ${e.message ?: "Erro desconhecido."}\n" +
                    "RESULTADO: REPROVADO"
            } catch (e: LinkageError) {
                "PES 2019 NATIVE\n" +
                    "TESTE DAS FUNCOES RUNTIME UCRT\n" +
                    "ERRO JNI: ${e.message ?: "Método nativo indisponível."}\n" +
                    "RESULTADO: REPROVADO"
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                val approved =
                    report.contains("RESULTADO: APROVADO", ignoreCase = true) &&
                    !report.contains("RESULTADO: REPROVADO", ignoreCase = true) &&
                    report.contains("Microtestes executados: 10/10", ignoreCase = true) &&
                    report.contains("Microtestes aprovados: 10/10", ignoreCase = true) &&
                    report.contains("Falhas: 0", ignoreCase = true) &&
                    report.contains(
                        "Microsoft UCRT real: NAO VERIFICADA",
                        ignoreCase = true
                    )

                showReport(
                    if (approved) {
                        "Runtime C++ do Android aprovado"
                    } else {
                        "Resultado do teste RUNTIME UCRT"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // ESTATÍSTICAS DO REGISTRO UCRT
    // ==========================================

    private fun showUcrtRegistryStatistics() {
        if (analyzing) return

        // O teste nativo de strings ASCII já foi aprovado anteriormente.
        // Atualiza o registro Kotlin sem executar novamente o teste nativo.
        UcrtBaseRegistry.markStringFunctionsImplemented()

        val testedStringFunctions =
            UcrtBaseRegistry.testedStringFunctions()
        val testedStdioFunctions =
            UcrtBaseRegistry.testedStdioFunctions()
        val testedMathFunctions =
            UcrtBaseRegistry.testedMathFunctions()
        val testedTimeFunctions =
            UcrtBaseRegistry.testedTimeFunctions()
        val testedCtypeFunctions =
            UcrtBaseRegistry.testedCtypeFunctions()
        val testedWctypeFunctions =
            UcrtBaseRegistry.testedWctypeFunctions()
        val testedWcharFunctions =
            UcrtBaseRegistry.testedWcharFunctions()
        val testedWcharConvertFunctions =
            UcrtBaseRegistry.testedWcharConvertFunctions()
        val testedMultibyteFunctions =
            UcrtBaseRegistry.testedMultibyteFunctions()

        val testedFilesystemFunctions =
            UcrtBaseRegistry.testedFilesystemFunctions()

        val implementedStringCount = testedStringFunctions.count { name ->
            UcrtBaseRegistry.find(name)?.status ==
                UcrtFunctionStatus.IMPLEMENTED
        }

        val implementedStdioCount = testedStdioFunctions.count { name ->
            UcrtBaseRegistry.find(name)?.status ==
                UcrtFunctionStatus.IMPLEMENTED
        }

        val implementedMathCount = testedMathFunctions.count { name ->
            UcrtBaseRegistry.find(name)?.status ==
                UcrtFunctionStatus.IMPLEMENTED
        }

        val implementedTimeCount = testedTimeFunctions.count { name ->
            UcrtBaseRegistry.find(name)?.status ==
                UcrtFunctionStatus.IMPLEMENTED
        }

        val implementedCtypeCount = testedCtypeFunctions.count { name ->
            UcrtBaseRegistry.find(name)?.status ==
                UcrtFunctionStatus.IMPLEMENTED
        }

        val implementedWctypeCount = testedWctypeFunctions.count { name ->
            UcrtBaseRegistry.find(name)?.status ==
                UcrtFunctionStatus.IMPLEMENTED
        }

        val implementedWcharCount = testedWcharFunctions.count { name ->
            UcrtBaseRegistry.find(name)?.status ==
                UcrtFunctionStatus.IMPLEMENTED
        }

        val implementedWcharConvertCount =
            testedWcharConvertFunctions.count { name ->
                UcrtBaseRegistry.find(name)?.status ==
                    UcrtFunctionStatus.IMPLEMENTED
            }

        val implementedMultibyteCount =
            testedMultibyteFunctions.count { name ->
                UcrtBaseRegistry.find(name)?.status ==
                    UcrtFunctionStatus.IMPLEMENTED
            }

        val pendingStringCount =
            testedStringFunctions.size - implementedStringCount
        val pendingStdioCount =
            testedStdioFunctions.size - implementedStdioCount
        val pendingMathCount =
            testedMathFunctions.size - implementedMathCount
        val pendingTimeCount =
            testedTimeFunctions.size - implementedTimeCount
        val pendingCtypeCount =
            testedCtypeFunctions.size - implementedCtypeCount
        val pendingWctypeCount =
            testedWctypeFunctions.size - implementedWctypeCount
        val pendingWcharCount =
            testedWcharFunctions.size - implementedWcharCount
        val pendingWcharConvertCount =
            testedWcharConvertFunctions.size - implementedWcharConvertCount
        val pendingMultibyteCount =
            testedMultibyteFunctions.size - implementedMultibyteCount

        val implementedFilesystemCount =
            testedFilesystemFunctions.count { name ->
                UcrtBaseRegistry.find(name)?.status ==
                    UcrtFunctionStatus.IMPLEMENTED
            }

        val pendingFilesystemCount =
            testedFilesystemFunctions.size - implementedFilesystemCount

        val statistics = UcrtBaseRegistry.statistics()

        val report = buildString {
            appendLine("PES 2019 NATIVE")
            appendLine("ESTATISTICAS DO REGISTRO UCRT")
            appendLine("========================================")
            appendLine()

            appendLine("FUNCOES DE STRINGS")
            appendLine("----------------------------------------")
            appendLine("Funcoes testadas: ${testedStringFunctions.size}")
            appendLine("IMPLEMENTED: $implementedStringCount")
            appendLine("PENDENTES: $pendingStringCount")
            appendLine()
            appendLine("STATUS INDIVIDUAL - STRINGS")
            appendLine("----------------------------------------")

            testedStringFunctions.forEach { name ->
                val status = UcrtBaseRegistry.find(name)
                    ?.status?.name ?: "NAO REGISTRADA"
                appendLine("$name: $status")
            }

            appendLine()
            appendLine("FUNCOES DE ENTRADA E SAIDA")
            appendLine("----------------------------------------")
            appendLine("Funcoes testadas: ${testedStdioFunctions.size}")
            appendLine("IMPLEMENTED: $implementedStdioCount")
            appendLine("PENDENTES: $pendingStdioCount")
            appendLine()
            appendLine("STATUS INDIVIDUAL - ENTRADA E SAIDA")
            appendLine("----------------------------------------")

            testedStdioFunctions.forEach { name ->
                val status = UcrtBaseRegistry.find(name)
                    ?.status?.name ?: "NAO REGISTRADA"
                appendLine("$name: $status")
            }

            appendLine()
            appendLine("FUNCOES MATEMATICAS")
            appendLine("----------------------------------------")
            appendLine("Funcoes testadas: ${testedMathFunctions.size}")
            appendLine("IMPLEMENTED: $implementedMathCount")
            appendLine("PENDENTES: $pendingMathCount")
            appendLine()
            appendLine("STATUS INDIVIDUAL - MATEMATICA")
            appendLine("----------------------------------------")

            testedMathFunctions.forEach { name ->
                val status = UcrtBaseRegistry.find(name)
                    ?.status?.name ?: "NAO REGISTRADA"
                appendLine("$name: $status")
            }

            appendLine()
            appendLine("FUNCOES DE DATA E HORA")
            appendLine("----------------------------------------")
            appendLine("Funcoes testadas: ${testedTimeFunctions.size}")
            appendLine("IMPLEMENTED: $implementedTimeCount")
            appendLine("PENDENTES: $pendingTimeCount")
            appendLine()
            appendLine("STATUS INDIVIDUAL - DATA E HORA")
            appendLine("----------------------------------------")

            testedTimeFunctions.forEach { name ->
                val status = UcrtBaseRegistry.find(name)
                    ?.status?.name ?: "NAO REGISTRADA"
                appendLine("$name: $status")
            }

            appendLine()
            appendLine("FUNCOES CTYPE (CLASSIFICACAO E CONVERSAO DE CARACTERES)")
            appendLine("----------------------------------------")
            appendLine("Funcoes testadas: ${testedCtypeFunctions.size}")
            appendLine("IMPLEMENTED: $implementedCtypeCount")
            appendLine("PENDENTES: $pendingCtypeCount")
            appendLine()
            appendLine("STATUS INDIVIDUAL - CTYPE")
            appendLine("----------------------------------------")

            testedCtypeFunctions.forEach { name ->
                val status = UcrtBaseRegistry.find(name)
                    ?.status?.name ?: "NAO REGISTRADA"
                appendLine("$name: $status")
            }

            appendLine()
            appendLine("FUNCOES WCTYPE (CLASSIFICACAO E CONVERSAO WIDE)")
            appendLine("----------------------------------------")
            appendLine("Funcoes testadas: ${testedWctypeFunctions.size}")
            appendLine("IMPLEMENTED: $implementedWctypeCount")
            appendLine("PENDENTES: $pendingWctypeCount")
            appendLine()
            appendLine("STATUS INDIVIDUAL - WCTYPE")
            appendLine("----------------------------------------")

            testedWctypeFunctions.forEach { name ->
                val status = UcrtBaseRegistry.find(name)
                    ?.status?.name ?: "NAO REGISTRADA"
                appendLine("$name: $status")
            }

            appendLine()
            appendLine("FUNCOES WCHAR (STRINGS WIDE)")
            appendLine("----------------------------------------")
            appendLine("Funcoes testadas: ${testedWcharFunctions.size}")
            appendLine("IMPLEMENTED: $implementedWcharCount")
            appendLine("PENDENTES: $pendingWcharCount")
            appendLine()
            appendLine("STATUS INDIVIDUAL - WCHAR")
            appendLine("----------------------------------------")

            testedWcharFunctions.forEach { name ->
                val status = UcrtBaseRegistry.find(name)
                    ?.status?.name ?: "NAO REGISTRADA"
                appendLine("$name: $status")
            }

            appendLine()
            appendLine("CONVERSOES NUMERICAS WCHAR")
            appendLine("----------------------------------------")
            appendLine("Funcoes testadas: ${testedWcharConvertFunctions.size}")
            appendLine("IMPLEMENTED: $implementedWcharConvertCount")
            appendLine("PENDENTES: $pendingWcharConvertCount")
            appendLine()
            appendLine("STATUS INDIVIDUAL - WCHAR CONVERSAO NUMERICA")
            appendLine("----------------------------------------")

            testedWcharConvertFunctions.forEach { name ->
                val status = UcrtBaseRegistry.find(name)
                    ?.status?.name ?: "NAO REGISTRADA"
                appendLine("$name: $status")
            }

            appendLine()
            appendLine("FUNCOES MULTIBYTE")
            appendLine("----------------------------------------")
            appendLine("Funcoes testadas: ${testedMultibyteFunctions.size}")
            appendLine("IMPLEMENTED: $implementedMultibyteCount")
            appendLine("PENDENTES: $pendingMultibyteCount")
            appendLine()
            appendLine("STATUS INDIVIDUAL - MULTIBYTE")
            appendLine("----------------------------------------")

            testedMultibyteFunctions.forEach { name ->
                val status = UcrtBaseRegistry.find(name)
                    ?.status?.name ?: "NAO REGISTRADA"
                appendLine("$name: $status")
            }

            appendLine()
            appendLine("ESTATISTICAS GERAIS DO REGISTRO")
            appendLine("----------------------------------------")
            appendLine("Total de registros: ${statistics["total"] ?: 0}")
            appendLine("IMPLEMENTED: ${statistics["implemented"] ?: 0}")
            appendLine("IDENTIFIED: ${statistics["identified"] ?: 0}")
            appendLine("PLANNED: ${statistics["planned"] ?: 0}")
            appendLine("UNSUPPORTED: ${statistics["unsupported"] ?: 0}")
            appendLine()
            appendLine("FUNCOES RUNTIME - EQUIVALENTES C++ ANDROID")
            appendLine("----------------------------------------")
            appendLine("Total no grupo: ${statistics["runtime_total"] ?: 0}")
            appendLine("Testadas: ${statistics["runtime_tested"] ?: 0}")
            appendLine("IMPLEMENTED: ${statistics["runtime_implemented"] ?: 0}")
            appendLine("Nao testadas: ${statistics["runtime_not_tested"] ?: 0}")
            appendLine("Equivalentes C++ Android: ${statistics["runtime_equivalent_total"] ?: 0}")
            appendLine("Microsoft UCRT real verificada: ${statistics["runtime_microsoft_ucrt_verified"] ?: 0}")
            appendLine("Microsoft UCRT real nao verificada: ${statistics["runtime_microsoft_ucrt_not_verified"] ?: 0}")
            appendLine()
            appendLine("========================================")
            appendLine(
                "RESULTADO STRINGS: " +
                    if (pendingStringCount == 0) "APROVADO" else "PENDENTE"
            )
            appendLine(
                "RESULTADO ENTRADA E SAIDA: " +
                    if (pendingStdioCount == 0) "APROVADO" else "PENDENTE"
            )
            appendLine(
                "RESULTADO MATEMATICA: " +
                    if (pendingMathCount == 0) "APROVADO" else "PENDENTE"
            )
            appendLine(
                "RESULTADO DATA E HORA: " +
                    if (pendingTimeCount == 0) "APROVADO" else "PENDENTE"
            )
            appendLine(
                "RESULTADO CTYPE: " +
                    if (pendingCtypeCount == 0) "APROVADO" else "PENDENTE"
            )
            appendLine(
                "RESULTADO WCTYPE: " +
                    if (pendingWctypeCount == 0) "APROVADO" else "PENDENTE"
            )
            appendLine(
                "RESULTADO WCHAR: " +
                    if (pendingWcharCount == 0) "APROVADO" else "PENDENTE"
            )
            appendLine(
                "RESULTADO CONVERSAO NUMERICA WCHAR: " +
                    if (pendingWcharConvertCount == 0) "APROVADO" else "PENDENTE"
            )
            appendLine(
                "RESULTADO MULTIBYTE: " +
                    if (pendingMultibyteCount == 0) "APROVADO" else "PENDENTE"
            )

            appendLine()
            appendLine("FUNCOES FILESYSTEM")
            appendLine("----------------------------------------")
            appendLine("Funcoes mapeadas/testadas: ${testedFilesystemFunctions.size}")
            appendLine("IMPLEMENTED: $implementedFilesystemCount")
            appendLine("PENDENTES: $pendingFilesystemCount")
            appendLine()
            appendLine("STATUS INDIVIDUAL - FILESYSTEM")
            appendLine("----------------------------------------")
            testedFilesystemFunctions.forEach { name ->
                val status = UcrtBaseRegistry.find(name)
                    ?.status?.name ?: "NAO REGISTRADA"
                appendLine("$name: $status")
            }
            appendLine(
                "RESULTADO FILESYSTEM: " +
                    if (pendingFilesystemCount == 0) "APROVADO" else "PENDENTE"
            )
            appendLine("========================================")
            appendLine()
            appendLine("Nota: status do registro Kotlin em memoria.")
            appendLine("O teste nativo nao foi executado novamente.")
            appendLine("As funcoes de entrada e saida, matematicas, data/hora, CTYPE, WCTYPE, WCHAR,")
            appendLine("conversao numerica WCHAR, MULTIBYTE e FILESYSTEM so sao marcadas apos a aprovacao dos testes nativos.")
        }

        showReport(
            "Estatísticas do Registro UCRT",
            report,
            false
        )
    }

    private fun testTranslator() {
        if (analyzing) return
        startLoading("Tradutor x86-64 → ARM64", "Verificando o decodificador e a geração de código ARM64.")
        Thread {
            val report = try {
                NativeRuntime.testTranslator()
            } catch (e: Exception) {
                "Erro no diagnóstico do tradutor: ${e.message}"
            }
            runOnUiThread {
                if (finishLoading()) showReport("Diagnóstico do tradutor", report, false)
            }
        }.start()
    }

    private fun runPeSessionAction(title: String, action: () -> String) {
        if (analyzing) return
        startLoading(title, "Aguarde a operação da sessão PE.")
        Thread {
            val report = try {
                action()
            } catch (e: Exception) {
                "Erro: ${e.message ?: "Falha desconhecida."}"
            } catch (e: LinkageError) {
                "Erro JNI: ${e.message ?: "Falha na ligação nativa."}"
            }
            runOnUiThread {
                if (finishLoading()) showReport(title, report, false)
            }
        }.start()
    }

    private fun validateNativePeLoader() {
        if (analyzing) return
        val treeUri = folderUri()
        if (treeUri == null || !hasFolderAccess()) {
            showFolderSetup()
            return
        }
        startLoading(
            "Carregador PE nativo",
            "Localizando e validando PES2019.exe.\n\nO código do jogo não será executado."
        )
        val resolver = applicationContext.contentResolver
        val ctx = applicationContext
        Thread {
            val report = try {
                val rootId = DocumentsContract.getTreeDocumentId(treeUri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                )
                var executableUri: Uri? = null
                val cursor = resolver.query(childrenUri, projection, null, null, null)
                    ?: throw IllegalStateException("Não foi possível listar a pasta.")
                cursor.use {
                    val idIndex = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIndex = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val typeIndex = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    while (it.moveToNext()) {
                        if (it.getString(nameIndex).equals("PES2019.exe", ignoreCase = true) &&
                            it.getString(typeIndex) != DocumentsContract.Document.MIME_TYPE_DIR
                        ) {
                            executableUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, it.getString(idIndex))
                            break
                        }
                    }
                }
                val uri = executableUri
                if (uri == null) {
                    "RESULTADO: NÃO VALIDADO\nPES2019.exe não encontrado na raiz da pasta."
                } else {
                    "PES 2019 NATIVE\nVALIDAÇÃO DO CARREGADOR PE NATIVO\n" +
                        "========================================\n" +
                        "Arquivo: PES2019.exe\nMétodo: descritor de arquivo\n\n" +
                        PeLoader.testFile(ctx, uri) + "\n\nExecução do jogo: NÃO"
                }
            } catch (e: Exception) {
                "ERRO NA VALIDAÇÃO PE\n" + (e.message ?: "Falha desconhecida.")
            } catch (e: LinkageError) {
                "ERRO JNI\n" + (e.message ?: "Falha na ligação nativa.")
            }
            runOnUiThread {
                if (finishLoading()) showReport("Validação do carregador PE", report, false)
            }
        }.start()
    }

    private fun testPeImageMapping() {
        if (analyzing) return
        val uri = folderUri()
        if (uri == null || !hasFolderAccess()) {
            showFolderSetup()
            return
        }
        startLoading("Mapeamento PE", "Copiando e verificando as seções de PES2019.exe.\nAguarde a conclusão.")
        val ctx = applicationContext
        Thread {
            val result = try {
                PeImageMappingTest.run(ctx, uri)
            } catch (e: Exception) {
                false to ("Erro no teste PE: " + (e.message ?: "desconhecido"))
            }
            runOnUiThread {
                if (finishLoading()) showReport(
                    if (result.first) "Mapeamento PE aprovado" else "Resultado do mapeamento PE",
                    result.second, false
                )
            }
        }.start()
    }

    private fun showFolderReport() {
        if (analyzing) return

        val uri = folderUri()

        if (uri == null || !hasFolderAccess()) {
            showFolderSetup()
            return
        }

        startLoading(
            "Análise completa do PES 2019",
            "Verificando a pasta, as importações de " +
            "PES2019.exe e as bibliotecas DLL.\n\n" +
            "Aguarde a conclusão."
        )

        val appContext = applicationContext

        Thread {
            val report = try {
                val folder =
                    GameFolderInspector.inspect(appContext, uri)

                val folderReport = buildString {
                    appendLine("RELATÓRIO PES 2019 NATIVE")
                    appendLine("==========================")

                    if (folder.error != null) {
                        appendLine("Erro: ${folder.error}")
                    } else {
                        appendLine("Acesso à pasta: OK")
                        appendLine("Itens: ${folder.entries.size}")

                        appendLine(
                            "Pastas: " +
                            folder.entries.count { it.isDirectory }
                        )

                        appendLine(
                            "Arquivos: " +
                            folder.entries.count { !it.isDirectory }
                        )

                        appendLine(
                            "Executáveis: ${folder.executables.size}"
                        )

                        appendLine()
                        appendLine("ARQUIVOS .EXE")
                        appendLine("--------------------------")

                        if (folder.executables.isEmpty()) {
                            appendLine(
                                "Nenhum .exe encontrado na raiz."
                            )
                        } else {
                            folder.executables.forEach {
                                appendLine(it)
                            }
                        }

                        appendLine()
                        appendLine("CONTEÚDO DA PASTA")
                        appendLine("--------------------------")

                        folder.entries.forEach { entry ->
                            val type = if (entry.isDirectory) {
                                "[PASTA]"
                            } else {
                                "[ARQUIVO]"
                            }

                            appendLine("$type ${entry.name}")
                        }
                    }
                }

                val libraryReport = if (folder.error != null) {
                    "Inspeção de DLLs não executada: erro na pasta."
                } else {
                    try {
                        val analysis = PeAnalyzer.analyzeGame(
                            context = appContext,
                            treeUri = uri,
                            fileName = "PES2019.exe"
                        )

                        if (!analysis.success) {
                            "Falha ao analisar PES2019.exe:\n" +
                            analysis.report
                        } else {
                            val inspection =
                                GameLibraryInspector.inspect(
                                    context = appContext,
                                    treeUri = uri,
                                    importedNames =
                                        analysis.imports.map {
                                            it.name
                                        },
                                    fileName = "PES2019.exe",
                                    imports = analysis.imports
                                )

                            inspection.report
                        }
                    } catch (e: Exception) {
                        "Erro na inspeção de DLLs: " +
                        (e.message ?: "Erro desconhecido.")
                    }
                }

                buildString {
                    appendLine(folderReport)
                    appendLine()
                    appendLine("ANÁLISE DE BIBLIOTECAS DLL")
                    appendLine("==========================")
                    appendLine(libraryReport)
                    appendLine()
                    appendLine("==========================")
                    appendLine("FIM DO RELATÓRIO")
                }

            } catch (e: Exception) {
                "ERRO NA ANÁLISE COMPLETA\n" +
                (e.message ?: "Erro desconhecido.")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    "Relatório completo do PES 2019",
                    report,
                    true
                )
            }
        }.start()
    }

    // ==========================================
    // SELEÇÃO E ANÁLISE PE
    // ==========================================

    private fun showExecutableSelection() {
        if (analyzing) return

        if (!hasFolderAccess()) {
            showFolderSetup()
            return
        }

        val files = arrayOf(
            "PES2019.exe",
            "PES2019_original.exe"
        )

        AlertDialog.Builder(this)
            .setTitle("Selecionar executável")
            .setItems(files) { _, index ->
                analyzeExecutable(files[index])
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun analyzeExecutable(fileName: String) {
        if (analyzing) return

        val uri = folderUri()

        if (uri == null || !hasFolderAccess()) {
            showFolderSetup()
            return
        }

        startLoading(
            "Analisando executável",
            "Arquivo: $fileName\n\n" +
            "Lendo cabeçalhos PE, seções e importações.\n\n" +
            "Aguarde a conclusão da análise."
        )

        val appContext = applicationContext

        Thread {
            val result = try {
                PeAnalyzer.analyzeGame(
                    context = appContext,
                    treeUri = uri,
                    fileName = fileName
                )
            } catch (e: Exception) {
                PeAnalyzer.AnalysisResult(
                    success = false,
                    report = "Erro na análise: " +
                        (e.message ?: "Erro desconhecido.")
                )
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    if (result.success) "Análise PE concluída"
                    else "Erro na análise PE",
                    result.report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // MAPA DE DEPENDÊNCIAS
    // ==========================================

    private fun showDependencyMap() {
        if (analyzing) return

        val uri = folderUri()

        if (uri == null || !hasFolderAccess()) {
            showFolderSetup()
            return
        }

        startLoading(
            "Mapa de dependências",
            "Arquivo: PES2019.exe\n\n" +
            "Lendo importações e classificando DLLs.\n\n" +
            "Aguarde a conclusão."
        )

        val appContext = applicationContext

        Thread {
            val result = try {
                val analysis = PeAnalyzer.analyzeGame(
                    context = appContext,
                    treeUri = uri,
                    fileName = "PES2019.exe"
                )

                if (analysis.success) {
                    val report = buildString {
                        appendLine("Arquivo: PES2019.exe")
                        appendLine()

                        append(
                            DependencyClassifier.buildReport(
                                analysis.imports
                            )
                        )
                    }

                    true to report
                } else {
                    false to analysis.report
                }

            } catch (e: Exception) {
                false to (
                    "Erro ao gerar mapa de dependências:\n" +
                    (e.message ?: "Erro desconhecido.")
                )
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    if (result.first) "Mapa de dependências"
                    else "Erro no mapa de dependências",
                    result.second,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // ANÁLISE DE BIBLIOTECAS DLL
    // ==========================================

    private fun showLibraryReport() {
        if (analyzing) return

        val uri = folderUri()

        if (uri == null || !hasFolderAccess()) {
            showFolderSetup()
            return
        }

        startLoading(
            "Analisando bibliotecas DLL",
            "Lendo as importações de PES2019.exe.\n\n" +
            "Identificando as DLLs na pasta do jogo e " +
            "verificando suas arquiteturas.\n\n" +
            "Aguarde a conclusão."
        )

        val appContext = applicationContext

        Thread {
            val result = try {
                val analysis = PeAnalyzer.analyzeGame(
                    context = appContext,
                    treeUri = uri,
                    fileName = "PES2019.exe"
                )

                if (!analysis.success) {
                    GameLibraryInspector.InspectionResult(
                        success = false,
                        report = "Não foi possível analisar " +
                            "PES2019.exe.\n\n" + analysis.report
                    )
                } else {
                    val importedNames = analysis.imports.map {
                        it.name
                    }

                    GameLibraryInspector.inspect(
                        context = appContext,
                        treeUri = uri,
                        importedNames = importedNames,
                        fileName = "PES2019.exe",
                        imports = analysis.imports
                    )
                }

            } catch (e: Exception) {
                GameLibraryInspector.InspectionResult(
                    success = false,
                    report = "Erro na análise de bibliotecas:\n" +
                        (e.message ?: "Erro desconhecido.")
                )
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    if (result.success) "Relatório de bibliotecas DLL"
                    else "Erro na análise de bibliotecas",
                    result.report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // COMPARAÇÃO DE EXECUTÁVEIS
    // ==========================================

    private fun compareExecutables() {
        if (analyzing) return

        val uri = folderUri()

        if (uri == null || !hasFolderAccess()) {
            showFolderSetup()
            return
        }

        startLoading(
            "Comparando executáveis",
            "Arquivos:\n" +
            "PES2019.exe\n" +
            "PES2019_original.exe\n\n" +
            "Calculando SHA-256 e comparando " +
            "seções e importações.\n\n" +
            "Aguarde a conclusão."
        )

        val appContext = applicationContext

        Thread {
            val report = try {
                ExeComparator.compare(
                    context = appContext,
                    treeUri = uri
                )
            } catch (e: Exception) {
                "ERRO NA COMPARAÇÃO\n" +
                (e.message ?: "Erro desconhecido.")
            }

            runOnUiThread {
                if (!finishLoading()) return@runOnUiThread

                showReport(
                    if (report.startsWith("ERRO NA COMPARAÇÃO")) {
                        "Erro na comparação"
                    } else {
                        "Comparação dos executáveis"
                    },
                    report,
                    false
                )
            }
        }.start()
    }

    // ==========================================
    // CARREGAMENTO
    // ==========================================

    private fun startLoading(
        title: String,
        description: String
    ) {
        analyzing = true

        loadingDialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(description)
            .setCancelable(false)
            .create()

        loadingDialog?.show()
    }

    private fun finishLoading(): Boolean {
        analyzing = false

        if (destroyed || isFinishing || isDestroyed) {
            return false
        }

        loadingDialog?.dismiss()
        loadingDialog = null

        return true
    }

    // ==========================================
    // RELATÓRIOS
    // ==========================================

    private fun showReport(
        title: String,
        report: String,
        allowFolderChange: Boolean
    ) {
        val reportText = TextView(this).apply {
            text = report
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        val scroll = ScrollView(this).apply {
            addView(reportText)
        }

        val builder = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton("Copiar relatório") { _, _ ->
                copyReport(report)
            }
            .setNegativeButton("Fechar", null)

        if (allowFolderChange) {
            builder.setNeutralButton("Alterar pasta") { _, _ ->
                selectFolder()
            }
        }

        builder.show()
    }

    private fun copyReport(report: String) {
        val clipboard = getSystemService(
            Context.CLIPBOARD_SERVICE
        ) as ClipboardManager

        val clip = ClipData.newPlainText(
            "Relatório PES 2019",
            report
        )

        clipboard.setPrimaryClip(clip)

        Toast.makeText(
            this,
            "Relatório copiado!",
            Toast.LENGTH_SHORT
        ).show()
    }

    // ==========================================
    // VERIFICAÇÃO DO JOGO
    // ==========================================

    // Diagnóstico combinado: não executa o código x86-64 do jogo.
    private fun analyzeArm64Compatibility() {
        if (analyzing) return
        val uri = folderUri()
        if (uri == null || !hasFolderAccess()) {
            showFolderSetup()
            return
        }
        startLoading(
            "Compatibilidade ARM64",
            "Verificando runtime, executável e bibliotecas do jogo."
        )
        val appContext = applicationContext
        Thread {
            val report = buildString {
                appendLine("PES 2019 NATIVE")
                appendLine("COMPATIBILIDADE ARM64")
                appendLine("============================")
                appendLine()
                try {
                    val runtime = NativeRuntime.initialize()
                    appendLine("RUNTIME ANDROID")
                    appendLine("Estado: ${runtime.state}")
                    appendLine(runtime.message)
                    if (runtime.state == NativeRuntime.RuntimeState.LOADED) {
                        appendLine("Arquitetura: ${runtime.architecture}")
                        try {
                            appendLine("Memória básica: ${if (NativeRuntime.testMemory()) "OK" else "FALHOU"}")
                            appendLine("Compatibilidade de memória:")
                            appendLine(NativeRuntime.testWindowsMemoryCompatibility())
                            appendLine("Tradutor (diagnóstico):")
                            appendLine(NativeRuntime.testTranslator())
                        } catch (e: Exception) {
                            appendLine("Falha nos testes: ${e.message}")
                        } catch (e: LinkageError) {
                            appendLine("Falha JNI: ${e.message}")
                        }
                    }
                } catch (e: Exception) {
                    appendLine("Erro no runtime: ${e.message}")
                } catch (e: LinkageError) {
                    appendLine("Erro JNI: ${e.message}")
                }
                appendLine()
                try {
                    val analysis = PeAnalyzer.analyzeGame(
                        context = appContext,
                        treeUri = uri,
                        fileName = "PES2019.exe"
                    )
                    appendLine("EXECUTÁVEL PE")
                    appendLine(analysis.report)
                    if (analysis.success) {
                        appendLine()
                        appendLine("BIBLIOTECAS DLL")
                        val libraries = GameLibraryInspector.inspect(
                            context = appContext,
                            treeUri = uri,
                            importedNames = analysis.imports.map { it.name },
                            fileName = "PES2019.exe",
                            imports = analysis.imports
                        )
                        appendLine(libraries.report)
                    } else {
                        appendLine("Análise de DLLs ignorada: falha na análise PE.")
                    }
                } catch (e: Exception) {
                    appendLine("Erro na análise dos arquivos: ${e.message}")
                } catch (e: LinkageError) {
                    appendLine("Erro JNI: ${e.message}")
                }
                appendLine()
                appendLine("LIMITAÇÃO")
                appendLine("Este relatório não executa o jogo nem garante compatibilidade.")
                appendLine("A execução exige tradução x86-64 para ARM64 e implementação das APIs Windows e gráficas necessárias.")
            }
            runOnUiThread {
                if (finishLoading()) showReport("Compatibilidade ARM64", report, false)
            }
        }.start()
    }

    private fun checkGame() {
        if (analyzing) return

        val uri = folderUri()

        if (uri == null || !hasFolderAccess()) {
            showFolderSetup()
            return
        }

        val result = GameFolderInspector.inspect(this, uri)

        when {
            result.error != null -> {
                message("Erro de leitura", result.error)
            }

            result.executables.isEmpty() -> {
                AlertDialog.Builder(this)
                    .setTitle("Executável não encontrado")
                    .setMessage(
                        "Nenhum arquivo .exe foi encontrado " +
                        "na raiz da pasta selecionada."
                    )
                    .setPositiveButton("Analisar") { _, _ ->
                        showFolderReport()
                    }
                    .setNegativeButton("Alterar pasta") { _, _ ->
                        selectFolder()
                    }
                    .show()
            }

            else -> {
                message(
                    "Verificação concluída",
                    "Executáveis encontrados:\n\n" +
                    result.executables.joinToString("\n") +
                    "\n\nA execução do jogo de PC ainda não " +
                    "foi implementada. Use Analisar executável PE " +
                    "para verificar a estrutura do jogo."
                )
            }
        }
    }

    // ==========================================
    // CONFIGURAÇÕES
    // ==========================================

    private fun choice(
        title: String,
        key: String,
        options: Array<String>
    ) {
        val current = prefs.getInt(key, 0)
            .coerceIn(0, options.lastIndex)

        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(
                options,
                current
            ) { dialog, index ->
                prefs.edit()
                    .putInt(key, index)
                    .apply()

                dialog.dismiss()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showGraphics() {
        newPage()
        heading("Gráficos")

        button("Resolução") {
            choice(
                "Resolução",
                "resolution",
                arrayOf("720p", "900p", "1080p")
            )
        }

        button("Qualidade gráfica") {
            choice(
                "Qualidade",
                "quality",
                arrayOf("Baixa", "Média", "Alta")
            )
        }

        button("Limite de FPS") {
            choice(
                "FPS",
                "fps",
                arrayOf("30 FPS", "60 FPS")
            )
        }

        paragraph(
            "As opções são salvas para uso futuro pelo runtime."
        )

        button("Voltar") {
            showHome()
        }
    }

    private fun showControls() {
        newPage()
        heading("Controles")

        button("Modo de controle") {
            choice(
                "Modo de controle",
                "control_mode",
                arrayOf("Toque", "Gamepad")
            )
        }

        paragraph(
            "A integração dos controles com o jogo " +
            "será implementada posteriormente."
        )

        button("Voltar") {
            showHome()
        }
    }

    // ==========================================
    // MENSAGENS
    // ==========================================

    private fun message(
        title: String,
        content: String
    ) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(content)
            .setPositiveButton("OK", null)
            .show()
    }
}
