package com.pesnative

import java.util.Locale

object UcrtBaseAnalyzer {

    data class AnalysisResult(
        val totalOccurrences: Int,
        val uniqueFunctions: Int,
        val registeredFunctions: Int,
        val categories: Map<String, Int>,
        val priorities: Map<String, Int>
    )

    private fun normalize(name: String): String =
        name.trim().lowercase(Locale.ROOT)

    private val criticalFunctions = setOf(
        "malloc",
        "calloc",
        "realloc",
        "free",
        "memcpy",
        "memmove",
        "memset",
        "memcmp",
        "abort",
        "exit",
        "_exit",
        "_errno"
    )

    private val highPriorityFunctions = setOf(
        "fopen",
        "fopen_s",
        "fclose",
        "fread",
        "fwrite",
        "fflush",
        "strlen",
        "strcmp",
        "strncmp",
        "strcpy",
        "strncpy",
        "sqrt",
        "pow",
        "sin",
        "cos",
        "_beginthreadex",
        "_endthreadex",
        "__stdio_common_vsprintf",
        "__stdio_common_vsprintf_s"
    )

    private fun priority(name: String): UcrtFunctionPriority {
        val n = normalize(name)

        return when {
            n in criticalFunctions ->
                UcrtFunctionPriority.CRITICAL

            n in highPriorityFunctions ->
                UcrtFunctionPriority.HIGH

            else ->
                UcrtFunctionPriority.NORMAL
        }
    }

    private fun dependencies(name: String): List<String> {
        val n = normalize(name)

        return when (n) {
            "calloc" -> listOf("malloc", "memset")
            "realloc" -> listOf("malloc", "free", "memcpy")
            "strdup", "_strdup" -> listOf("malloc", "memcpy")
            "memcpy_s" -> listOf("memcpy")
            "strcpy_s" -> listOf("strlen", "memcpy")
            "fread", "fwrite" -> listOf(
                "__stdio_common_vfprintf"
            )
            else -> emptyList()
        }
    }

    /**
     * Recebe as funções encontradas no relatório
     * e registra cada nome único.
     *
     * O mapa contém:
     * categoria -> (nome da função -> ocorrências)
     */
    @Synchronized
    fun analyze(
        functionsByCategory: Map<String, Map<String, Int>>
    ): AnalysisResult {

        var totalOccurrences = 0
        var registered = 0

        val categories = sortedMapOf<String, Int>()
        val priorities = sortedMapOf<String, Int>()

        for ((category, functions) in functionsByCategory) {
            var categoryOccurrences = 0

            for ((name, occurrences) in functions) {
                if (name.isBlank() || occurrences <= 0) continue

                val normalized = normalize(name)
                val functionPriority = priority(normalized)

                val function = UcrtBaseFunction(
                    name = normalized,
                    category = category,
                    priority = functionPriority,
                    status = UcrtFunctionStatus.IDENTIFIED,
                    description = "Identificada na análise de imports do PES 2019.",
                    dependencies = dependencies(normalized)
                )

                if (UcrtBaseRegistry.register(function)) {
                    registered++
                }

                categoryOccurrences += occurrences
                totalOccurrences += occurrences

                val priorityName = functionPriority.name

                priorities[priorityName] =
                    (priorities[priorityName] ?: 0) + 1
            }

            categories[category] = categoryOccurrences
        }

        val unique = UcrtBaseRegistry.all().size

        return AnalysisResult(
            totalOccurrences = totalOccurrences,
            uniqueFunctions = unique,
            registeredFunctions = registered,
            categories = categories,
            priorities = priorities
        )
    }

    fun analyzeSingle(
        name: String,
        category: String
    ): UcrtBaseFunction {
        val normalized = normalize(name)

        return UcrtBaseFunction(
            name = normalized,
            category = category,
            priority = priority(normalized),
            status = UcrtFunctionStatus.IDENTIFIED,
            description = "Função identificada manualmente.",
            dependencies = dependencies(normalized)
        ).also {
            UcrtBaseRegistry.register(it)
        }
    }
}
