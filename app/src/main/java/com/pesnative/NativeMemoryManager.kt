package com.pesnative

object NativeMemoryManager {

    data class MemoryInfo(
        val allocatedBytes: Long,
        val allocationCount: Int,
        val allocatedMegabytes: Double
    )

    private val managedAddresses = mutableListOf<Long>()

    @Synchronized
    fun allocate(size: Long): Long {
        if (!NativeRuntime.isLoaded() || size <= 0L) {
            return 0L
        }

        val address = NativeRuntime.allocate(size)

        if (address != 0L) {
            managedAddresses.add(address)
        }

        return address
    }

    @Synchronized
    fun free(address: Long): Boolean {
        if (address == 0L) return false

        if (!managedAddresses.contains(address)) {
            return false
        }

        val released = NativeRuntime.free(address)

        if (released) {
            managedAddresses.remove(address)
        }

        return released
    }

    @Synchronized
    fun freeLast(): Boolean {
        val address = managedAddresses.lastOrNull()
            ?: return false

        return free(address)
    }

    @Synchronized
    fun getInfo(): MemoryInfo {
        val bytes = NativeRuntime.getAllocatedBytes()

        return MemoryInfo(
            allocatedBytes = bytes,
            allocationCount = NativeRuntime.getAllocationCount(),
            allocatedMegabytes = bytes / (1024.0 * 1024.0)
        )
    }

    @Synchronized
    fun releaseAll(): Int {
        val released = NativeRuntime.freeAll()

        managedAddresses.clear()

        return released
    }

    @Synchronized
    fun getManagedCount(): Int {
        return managedAddresses.size
    }

    fun isAvailable(): Boolean {
        return NativeRuntime.isLoaded()
    }
}
