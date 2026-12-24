package com.pesnative

object NativeMemoryManager {

    data class MemoryInfo(
        val allocatedBytes: Long,
        val allocationCount: Int,
        val allocatedMegabytes: Double
    )

    fun allocate(size: Long): Long {
        return NativeRuntime.allocate(size)
    }

    fun free(address: Long): Boolean {
        return NativeRuntime.free(address)
    }

    fun getInfo(): MemoryInfo {
        val bytes = NativeRuntime.getAllocatedBytes()

        return MemoryInfo(
            allocatedBytes = bytes,
            allocationCount = NativeRuntime.getAllocationCount(),
            allocatedMegabytes = bytes / (1024.0 * 1024.0)
        )
    }

    fun releaseAll(): Int {
        return NativeRuntime.freeAll()
    }

    fun isAvailable(): Boolean {
        return NativeRuntime.isLoaded()
    }
}
