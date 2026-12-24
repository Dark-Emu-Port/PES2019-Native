package com.pesnative

import java.util.Locale

object UcrtBaseRegistry {

    private val functions =
        linkedMapOf<String, UcrtBaseFunction>()

    private fun normalize(name: String): String =
        name.trim().lowercase(Locale.ROOT)

    @Synchronized
    fun register(function: UcrtBaseFunction): Boolean {
        val key = normalize(function.name)

        if (key.isEmpty()) return false

        val existing = functions[key]

        if (existing != null) {
            functions[key] = existing.copy(
                category = function.category,
                priority = function.priority,
                description = function.description.ifBlank {
                    existing.description
                },
                dependencies = (
                    existing.dependencies + function.dependencies
                ).distinct()
            )

            return false
        }

        functions[key] = function
        return true
    }

    @Synchronized
    fun registerAll(
        items: Collection<UcrtBaseFunction>
    ): Int {
        var added = 0

        for (item in items) {
            if (register(item)) added++
        }

        return added
    }

    @Synchronized
    fun find(name: String): UcrtBaseFunction? =
        functions[normalize(name)]

    @Synchronized
    fun all(): List<UcrtBaseFunction> =
        functions.values.toList()

    @Synchronized
    fun byCategory(
        category: String
    ): List<UcrtBaseFunction> =
        functions.values.filter {
            it.category.equals(category, true)
        }

    @Synchronized
    fun byPriority(
        priority: UcrtFunctionPriority
    ): List<UcrtBaseFunction> =
        functions.values.filter {
            it.priority == priority
        }

    @Synchronized
    fun pending(): List<UcrtBaseFunction> =
        functions.values.filter {
            it.needsImplementation()
        }

    @Synchronized
    fun implemented(): List<UcrtBaseFunction> =
        functions.values.filter {
            it.isImplemented()
        }

    @Synchronized
    fun updateStatus(
        name: String,
        status: UcrtFunctionStatus
    ): Boolean {
        val key = normalize(name)
        val current = functions[key] ?: return false

        functions[key] = current.copy(status = status)
        return true
    }

    @Synchronized
    fun remove(name: String): Boolean =
        functions.remove(normalize(name)) != null

    @Synchronized
    fun clear() {
        functions.clear()
    }

    @Synchronized
    fun statistics(): Map<String, Int> {
        val values = functions.values

        return mapOf(
            "total" to values.size,
            "identified" to values.count {
                it.status == UcrtFunctionStatus.IDENTIFIED
            },
            "planned" to values.count {
                it.status == UcrtFunctionStatus.PLANNED
            },
            "implemented" to values.count {
                it.status == UcrtFunctionStatus.IMPLEMENTED
            },
            "unsupported" to values.count {
                it.status == UcrtFunctionStatus.UNSUPPORTED
            },
            "critical" to values.count {
                it.priority == UcrtFunctionPriority.CRITICAL
            },
            "high" to values.count {
                it.priority == UcrtFunctionPriority.HIGH
            }
        )
    }
}
