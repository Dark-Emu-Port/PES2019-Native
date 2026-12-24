package com.pesnative

/**
 * Estados possíveis de uma função da UCRTBASE.
 *
 * IDENTIFIED: função encontrada na análise.
 * PLANNED: implementação planejada.
 * IMPLEMENTED: implementação concluída e testada.
 * UNSUPPORTED: função ainda não suportada.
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
     * Nome normalizado para pesquisas.
     */
    fun normalizedName(): String =
        name.lowercase()

    /**
     * Verifica se a função já possui implementação.
     */
    fun isImplemented(): Boolean =
        status == UcrtFunctionStatus.IMPLEMENTED

    /**
     * Verifica se a função ainda precisa ser implementada.
     */
    fun needsImplementation(): Boolean =
        status == UcrtFunctionStatus.IDENTIFIED ||
        status == UcrtFunctionStatus.PLANNED
}
