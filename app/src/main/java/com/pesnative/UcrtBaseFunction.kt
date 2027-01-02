package com.pesnative

import java.util.Locale

/**
 * Estados possíveis de uma função identificada na UCRTBASE.
 *
 * IDENTIFIED: símbolo encontrado na análise estática.
 * PLANNED: implementação planejada.
 * IMPLEMENTED: implementação Microsoft concluída e validada.
 * UNSUPPORTED: função não suportada.
 */
enum class UcrtFunctionStatus {
    IDENTIFIED,
    PLANNED,
    IMPLEMENTED,
    UNSUPPORTED
}

/**
 * Prioridade estimada para implementação.
 */
enum class UcrtFunctionPriority {
    CRITICAL,
    HIGH,
    NORMAL,
    LOW
}

/**
 * Representa uma função identificada na UCRTBASE.
 *
 * A aprovação de um teste de equivalente Android não deve
 * alterar automaticamente o status para IMPLEMENTED.
 */
data class UcrtBaseFunction(
    val name: String,
    val category: String,
    val priority: UcrtFunctionPriority =
        UcrtFunctionPriority.NORMAL,
    val status: UcrtFunctionStatus =
        UcrtFunctionStatus.IDENTIFIED,
    val description: String = "",
    val dependencies: List<String> = emptyList()
) {

    /**
     * Nome normalizado para pesquisas e comparações.
     */
    fun normalizedName(): String =
        name.trim().lowercase(Locale.ROOT)

    /**
     * Verifica se a implementação Microsoft foi concluída.
     */
    fun isImplemented(): Boolean =
        status == UcrtFunctionStatus.IMPLEMENTED

    /**
     * Verifica se a função ainda precisa ser implementada.
     */
    fun needsImplementation(): Boolean =
        status == UcrtFunctionStatus.IDENTIFIED ||
        status == UcrtFunctionStatus.PLANNED

    /**
     * Verifica se o nome da função é válido.
     */
    fun isValid(): Boolean =
        name.isNotBlank() &&
        category.isNotBlank()

    /**
     * Retorna uma cópia com dependências normalizadas.
     */
    fun normalizedDependencies(): List<String> =
        dependencies
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }
}
