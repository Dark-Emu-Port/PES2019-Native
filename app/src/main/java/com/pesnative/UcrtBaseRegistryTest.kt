package com.pesnative

import java.util.Locale

object UcrtBaseRegistryTest {

    private const val EXPECTED_COUNT = 91

    data class TestResult(
        val passed: Boolean,
        val report: String
    )

    fun run(): TestResult {
        val functions = UcrtBaseRegistry.all()
        val stats = UcrtBaseRegistry.statistics()

        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        fun normalize(name: String): String =
            name.trim().lowercase(Locale.ROOT)

        val total = functions.size

        // 1. Verificar se o registro está preenchido.
        if (total == 0) {
            errors.add(
                "Registro vazio. Analise as DLLs antes do teste."
            )
        } else if (total != EXPECTED_COUNT) {
            warnings.add(
                "Esperadas $EXPECTED_COUNT funções no último " +
                    "relatório; encontradas $total."
            )
        }

        // 2. Verificar nomes vazios e duplicados.
        val emptyNames = functions.count {
            normalize(it.name).isEmpty()
        }

        if (emptyNames > 0) {
            errors.add("Nomes vazios: $emptyNames")
        }

        val duplicates = functions
            .groupBy { normalize(it.name) }
            .filterValues { it.size > 1 }
            .keys

        if (duplicates.isNotEmpty()) {
            errors.add(
                "Nomes duplicados: ${duplicates.joinToString()}"
            )
        }

        // 3. Verificar consultas por nome.
        var lookupErrors = 0

        for (function in functions) {
            val found = UcrtBaseRegistry.find(function.name)

            val upperFound = UcrtBaseRegistry.find(
                function.name.uppercase(Locale.ROOT)
            )

            val paddedFound = UcrtBaseRegistry.find(
                "  ${function.name}  "
            )

            if (
                found != function ||
                upperFound != function ||
                paddedFound != function
            ) {
                lookupErrors++
            }
        }

        if (lookupErrors > 0) {
            errors.add(
                "Falhas na consulta por nome: $lookupErrors"
            )
        }

        if (UcrtBaseRegistry.find("   ") != null) {
            errors.add("Consulta vazia retornou uma função.")
        }

        // 4. Contar os estados.
        val identified = functions.count {
            it.status == UcrtFunctionStatus.IDENTIFIED
        }

        val planned = functions.count {
            it.status == UcrtFunctionStatus.PLANNED
        }

        val implemented = functions.count {
            it.status == UcrtFunctionStatus.IMPLEMENTED
        }

        val unsupported = functions.count {
            it.status == UcrtFunctionStatus.UNSUPPORTED
        }

        val statusTotal =
            identified + planned + implemented + unsupported

        if (statusTotal != total) {
            errors.add("A soma dos estados não corresponde ao total.")
        }

        // 5. Contar as prioridades.
        val critical = functions.count {
            it.priority == UcrtFunctionPriority.CRITICAL
        }

        val high = functions.count {
            it.priority == UcrtFunctionPriority.HIGH
        }

        val normal = functions.count {
            it.priority == UcrtFunctionPriority.NORMAL
        }

        val low = functions.count {
            it.priority == UcrtFunctionPriority.LOW
        }

        if (critical + high + normal + low != total) {
            errors.add("A soma das prioridades está incorreta.")
        }

        // 6. Validar as estatísticas do registro.
        val expectedStats = mapOf(
            "total" to total,
            "identified" to identified,
            "planned" to planned,
            "implemented" to implemented,
            "unsupported" to unsupported,
            "critical" to critical,
            "high" to high
        )

        for ((key, expected) in expectedStats) {
            if (stats[key] != expected) {
                errors.add(
                    "Estatística '$key': " +
                        "${stats[key]} em vez de $expected."
                )
            }
        }

        // 7. Validar consultas por prioridade.
        for (priority in UcrtFunctionPriority.values()) {
            val expected = functions.filter {
                it.priority == priority
            }.toSet()

            val actual = UcrtBaseRegistry
                .byPriority(priority)

            if (
                actual.size != expected.size ||
                actual.toSet() != expected
            ) {
                errors.add(
                    "Consulta por prioridade incorreta: $priority"
                )
            }
        }

        // 8. Validar consultas por categoria.
        val categories = functions
            .map { it.category }
            .distinctBy { normalize(it) }
            .sortedBy { normalize(it) }

        for (category in categories) {
            val expected = functions.filter {
                it.category.equals(category, ignoreCase = true)
            }.toSet()

            val actual = UcrtBaseRegistry.byCategory(category)

            if (
                actual.size != expected.size ||
                actual.toSet() != expected
            ) {
                errors.add(
                    "Consulta por categoria incorreta: $category"
                )
            }
        }

        // 9. Validar listas de implementação.
        val implementedList = UcrtBaseRegistry.implemented()
        val pendingList = UcrtBaseRegistry.pending()

        val expectedImplemented = functions.filter {
            it.isImplemented()
        }.toSet()

        val expectedPending = functions.filter {
            it.needsImplementation()
        }.toSet()

        if (
            implementedList.size != expectedImplemented.size ||
            implementedList.toSet() != expectedImplemented
        ) {
            errors.add("Lista de implementadas inconsistente.")
        }

        if (
            pendingList.size != expectedPending.size ||
            pendingList.toSet() != expectedPending
        ) {
            errors.add("Lista de pendentes inconsistente.")
        }

        if (implementedList.size != implemented) {
            errors.add(
                "Contagem de funções implementadas inconsistente."
            )
        }

        val passed = errors.isEmpty()

        val report = buildString {
            appendLine("PES 2019 NATIVE")
            appendLine("VALIDAÇÃO DO REGISTRO UCRTBASE")
            appendLine("========================================")
            appendLine("Modo: somente leitura")
            appendLine("Referência anterior: $EXPECTED_COUNT")
            appendLine("Total registrado: $total")
            appendLine()

            appendLine("ESTADOS")
            appendLine("Identificadas: $identified")
            appendLine("Planejadas: $planned")
            appendLine("Implementadas: $implemented")
            appendLine("Não suportadas: $unsupported")
            appendLine("Pendentes: ${pendingList.size}")
            appendLine()

            appendLine("PRIORIDADES")
            appendLine("Crítica: $critical")
            appendLine("Alta: $high")
            appendLine("Normal: $normal")
            appendLine("Baixa: $low")
            appendLine()

            appendLine("CATEGORIAS")
            for (category in categories) {
                val count = functions.count {
                    it.category.equals(category, ignoreCase = true)
                }
                appendLine("$category: $count")
            }
            appendLine()

            appendLine("CONSULTAS")
            appendLine("Nomes duplicados: ${duplicates.size}")
            appendLine("Nomes vazios: $emptyNames")
            appendLine("Falhas por nome: $lookupErrors")
            appendLine("Erros de validação: ${errors.size}")
            appendLine("Avisos: ${warnings.size}")

            if (warnings.isNotEmpty()) {
                appendLine()
                appendLine("AVISOS")
                warnings.forEach { appendLine("- $it") }
            }

            if (errors.isNotEmpty()) {
                appendLine()
                appendLine("ERROS")
                errors.forEach { appendLine("- $it") }
            }

            appendLine()
            appendLine(
                if (passed) {
                    "RESULTADO: REGISTRO APROVADO"
                } else {
                    "RESULTADO: REGISTRO REPROVADO"
                }
            )
            appendLine("Execução de funções Windows: NÃO")
        }

        return TestResult(
            passed = passed,
            report = report
        )
    }
}
