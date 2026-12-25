
package com.pesnative

import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

object NativeMemoryConcurrencyTest {

    private const val WORKERS = 8
    private const val OPERATIONS_PER_WORKER = 100
    private const val TOTAL_OPERATIONS =
        WORKERS * OPERATIONS_PER_WORKER

    private val BLOCK_SIZES = longArrayOf(
        256L,
        512L,
        1024L,
        2048L,
        4096L,
        8192L,
        16384L,
        32768L
    )

    fun runTest(): String {

        if (!NativeRuntime.isLoaded()) {
            return "ERRO: Runtime nativo não está carregado."
        }

        val initialBytes = NativeRuntime.getAllocatedBytes()
        val initialBlocks = NativeRuntime.getAllocationCount()

        if (initialBytes != 0L || initialBlocks != 0) {
            return """
                TESTE NÃO EXECUTADO

                A memória nativa não está vazia.

                Bytes iniciais: $initialBytes
                Blocos iniciais: $initialBlocks

                Libere os blocos anteriores antes de executar.
            """.trimIndent()
        }

        val allocations = AtomicInteger(0)
        val patternsWritten = AtomicInteger(0)
        val patternsVerified = AtomicInteger(0)
        val releases = AtomicInteger(0)

        val errors = ConcurrentLinkedQueue<String>()

        val ready = CountDownLatch(WORKERS)
        val start = CountDownLatch(1)

        val executor = Executors.newFixedThreadPool(WORKERS)

        val startTime = System.nanoTime()

        try {
            val tasks = (0 until WORKERS).map { worker ->

                Callable {

                    var currentAddress = 0L

                    ready.countDown()

                    try {
                        start.await()

                        repeat(OPERATIONS_PER_WORKER) { operation ->

                            val size = BLOCK_SIZES[
                                (worker + operation) % BLOCK_SIZES.size
                            ]

                            val seed = worker * 1000 + operation + 1

                            val address = NativeRuntime.allocate(size)

                            if (address == 0L) {
                                errors.add(
                                    "Worker $worker: falha na alocação $operation."
                                )
                                return@repeat
                            }

                            currentAddress = address
                            allocations.incrementAndGet()

                            val written = NativeRuntime.fillMemoryPattern(
                                address,
                                size,
                                seed
                            )

                            if (written) {
                                patternsWritten.incrementAndGet()
                            } else {
                                errors.add(
                                    "Worker $worker: falha ao gravar padrão $operation."
                                )
                            }

                            val verified = if (written) {
                                NativeRuntime.verifyMemoryPattern(
                                    address,
                                    size,
                                    seed
                                )
                            } else {
                                false
                            }

                            if (verified) {
                                patternsVerified.incrementAndGet()
                            } else {
                                errors.add(
                                    "Worker $worker: integridade inválida na operação $operation."
                                )
                            }

                            val released = NativeRuntime.free(address)

                            if (released) {
                                releases.incrementAndGet()
                            } else {
                                errors.add(
                                    "Worker $worker: falha ao liberar bloco $operation."
                                )
                            }

                            currentAddress = 0L
                        }

                    } catch (e: Exception) {

                        errors.add(
                            "Worker $worker: ${e.message ?: "erro desconhecido"}"
                        )

                    } finally {

                        if (currentAddress != 0L) {
                            if (NativeRuntime.free(currentAddress)) {
                                releases.incrementAndGet()
                            } else {
                                errors.add(
                                    "Worker $worker: falha na limpeza de emergência."
                                )
                            }
                        }
                    }
                }
            }

            val futures = tasks.map { executor.submit(it) }

            val allReady = ready.await(15, TimeUnit.SECONDS)

            if (!allReady) {
                errors.add("Nem todos os workers ficaram prontos.")
            }

            start.countDown()

            futures.forEachIndexed { index, future ->
                try {
                    future.get(60, TimeUnit.SECONDS)
                } catch (e: Exception) {
                    errors.add(
                        "Falha na execução do worker $index: " +
                            (e.message ?: "erro desconhecido")
                    )
                }
            }

        } catch (e: Exception) {

            errors.add(
                "Erro geral: ${e.message ?: "erro desconhecido"}"
            )

        } finally {

            start.countDown()
            executor.shutdown()

            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                executor.shutdownNow()
            }
        }

        val finalBytes = NativeRuntime.getAllocatedBytes()
        val finalBlocks = NativeRuntime.getAllocationCount()

        val elapsedMs =
            (System.nanoTime() - startTime) / 1_000_000L

        val allOperationsCompleted =
            allocations.get() == TOTAL_OPERATIONS &&
            patternsWritten.get() == TOTAL_OPERATIONS &&
            patternsVerified.get() == TOTAL_OPERATIONS &&
            releases.get() == TOTAL_OPERATIONS

        val memoryClean =
            finalBytes == 0L && finalBlocks == 0

        val approved =
            allOperationsCompleted &&
            memoryClean &&
            errors.isEmpty()

        return buildString {

            appendLine("PES 2019 NATIVE")
            appendLine("TESTE DE CONCORRÊNCIA DA MEMÓRIA NATIVA")
            appendLine("========================================")
            appendLine()

            appendLine("CONFIGURAÇÃO")
            appendLine("----------------------------------------")
            appendLine("Workers: $WORKERS")
            appendLine("Operações por worker: $OPERATIONS_PER_WORKER")
            appendLine("Operações totais: $TOTAL_OPERATIONS")
            appendLine("Tamanhos: 256 bytes a 32 KB")
            appendLine("Execução: simultânea")
            appendLine()

            appendLine("RESULTADOS")
            appendLine("----------------------------------------")
            appendLine(
                "Alocações concluídas: ${allocations.get()} / $TOTAL_OPERATIONS"
            )
            appendLine(
                "Padrões gravados: ${patternsWritten.get()} / $TOTAL_OPERATIONS"
            )
            appendLine(
                "Padrões verificados: ${patternsVerified.get()} / $TOTAL_OPERATIONS"
            )
            appendLine(
                "Liberações concluídas: ${releases.get()} / $TOTAL_OPERATIONS"
            )
            appendLine()

            appendLine("MEMÓRIA")
            appendLine("----------------------------------------")
            appendLine("Bytes iniciais: $initialBytes")
            appendLine("Blocos iniciais: $initialBlocks")
            appendLine("Bytes finais: $finalBytes")
            appendLine("Blocos finais: $finalBlocks")
            appendLine("Memória final zerada: ${if (memoryClean) "SIM" else "NÃO"}")
            appendLine()

            appendLine("ERROS")
            appendLine("----------------------------------------")
            appendLine("Total de erros: ${errors.size}")

            errors.take(20).forEach {
                appendLine("- $it")
            }

            if (errors.size > 20) {
                appendLine("Outros erros: ${errors.size - 20}")
            }

            appendLine()
            appendLine("Tempo total: $elapsedMs ms")
            appendLine()
            appendLine("========================================")
            appendLine(
                "RESULTADO: ${if (approved) "APROVADO" else "REPROVADO"}"
            )
        }
    }
}
