#include "WindowsMemoryCompat.h"

#include <sys/mman.h>
#include <unistd.h>

#include <algorithm>
#include <cstdint>
#include <map>
#include <mutex>
#include <sstream>
#include <string>

namespace peswin {
namespace {

constexpr std::size_t MAX_REGION_SIZE = 64u * 1024u * 1024u;
constexpr std::size_t MAX_TOTAL_SIZE = 128u * 1024u * 1024u;

struct Region {
    void* base;
    std::size_t size;
    bool committed;
    std::uint32_t protection;
};

std::mutex regionMutex;
std::map<std::uintptr_t, Region> regions;
std::size_t totalReserved = 0;

std::size_t pageSize() {
    static const long value = sysconf(_SC_PAGESIZE);
    return value > 0 ? static_cast<std::size_t>(value) : 4096u;
}

bool alignSize(std::size_t input, std::size_t& output) {
    const std::size_t page = pageSize();

    if (input == 0 || input > MAX_REGION_SIZE) {
        return false;
    }

    if (input > SIZE_MAX - (page - 1)) {
        return false;
    }

    output = ((input + page - 1) / page) * page;
    return output <= MAX_REGION_SIZE;
}

int toNativeProtection(std::uint32_t protection) {
    switch (protection) {
        case PAGE_NOACCESS:
            return PROT_NONE;

        case PAGE_READONLY:
            return PROT_READ;

        case PAGE_READWRITE:
            return PROT_READ | PROT_WRITE;

        case PAGE_EXECUTE_READ:
            return PROT_READ | PROT_EXEC;

        case PAGE_EXECUTE_READWRITE:
            return PROT_READ | PROT_WRITE | PROT_EXEC;

        default:
            return -1;
    }
}

std::map<std::uintptr_t, Region>::iterator findRegion(
    const void* address
) {
    const auto target = reinterpret_cast<std::uintptr_t>(address);

    auto it = regions.upper_bound(target);

    if (it == regions.begin()) {
        return regions.end();
    }

    --it;

    const auto base = it->first;

    if (target < base || target - base >= it->second.size) {
        return regions.end();
    }

    return it;
}

} // namespace

void* virtualAlloc(
    void* requestedAddress,
    std::size_t size,
    std::uint32_t allocationType,
    std::uint32_t protection
) {
    const int nativeProtection = toNativeProtection(protection);

    if (nativeProtection < 0) {
        return nullptr;
    }

    std::size_t alignedSize = 0;

    if (!alignSize(size, alignedSize)) {
        return nullptr;
    }

    std::lock_guard<std::mutex> lock(regionMutex);

    // Commit em uma região previamente reservada.
    if (requestedAddress != nullptr) {
        if (allocationType != MEM_COMMIT) {
            return nullptr;
        }

        auto it = regions.find(
            reinterpret_cast<std::uintptr_t>(requestedAddress)
        );

        if (it == regions.end() ||
            it->second.committed ||
            it->second.size != alignedSize) {
            return nullptr;
        }

        if (mprotect(
                it->second.base,
                it->second.size,
                nativeProtection
            ) != 0) {
            return nullptr;
        }

        it->second.committed = true;
        it->second.protection = protection;

        return it->second.base;
    }

    // Nova reserva: aceita RESERVE ou RESERVE | COMMIT.
    if (allocationType != MEM_RESERVE &&
        allocationType != (MEM_RESERVE | MEM_COMMIT)) {
        return nullptr;
    }

    if (alignedSize > MAX_TOTAL_SIZE - totalReserved) {
        return nullptr;
    }

    const bool commit =
        (allocationType & MEM_COMMIT) != 0;

    const int initialProtection =
        commit ? nativeProtection : PROT_NONE;

    void* memory = mmap(
        nullptr,
        alignedSize,
        initialProtection,
        MAP_PRIVATE | MAP_ANONYMOUS,
        -1,
        0
    );

    if (memory == MAP_FAILED) {
        return nullptr;
    }

    Region region {
        memory,
        alignedSize,
        commit,
        commit ? protection : PAGE_NOACCESS
    };

    regions.emplace(
        reinterpret_cast<std::uintptr_t>(memory),
        region
    );

    totalReserved += alignedSize;

    return memory;
}

bool virtualFree(
    void* address,
    std::size_t size,
    std::uint32_t freeType
) {
    if (address == nullptr) {
        return false;
    }

    std::lock_guard<std::mutex> lock(regionMutex);

    auto it = regions.find(
        reinterpret_cast<std::uintptr_t>(address)
    );

    if (it == regions.end()) {
        return false;
    }

    Region& region = it->second;

    if (size != 0 && size != region.size) {
        return false;
    }

    if (freeType == MEM_DECOMMIT) {
        if (!region.committed) {
            return false;
        }

        if (mprotect(region.base, region.size, PROT_NONE) != 0) {
            return false;
        }

        madvise(region.base, region.size, MADV_DONTNEED);

        region.committed = false;
        region.protection = PAGE_NOACCESS;

        return true;
    }

    if (freeType == MEM_RELEASE) {
        if (size != 0) {
            return false;
        }

        if (munmap(region.base, region.size) != 0) {
            return false;
        }

        totalReserved -= region.size;
        regions.erase(it);

        return true;
    }

    return false;
}

bool virtualProtect(
    void* address,
    std::size_t size,
    std::uint32_t newProtection,
    std::uint32_t* oldProtection
) {
    if (address == nullptr || oldProtection == nullptr) {
        return false;
    }

    const int nativeProtection =
        toNativeProtection(newProtection);

    if (nativeProtection < 0) {
        return false;
    }

    std::lock_guard<std::mutex> lock(regionMutex);

    auto it = regions.find(
        reinterpret_cast<std::uintptr_t>(address)
    );

    if (it == regions.end()) {
        return false;
    }

    Region& region = it->second;

    // Nesta versão, a proteção é aplicada à região inteira.
    if (!region.committed || size != region.size) {
        return false;
    }

    if (mprotect(
            region.base,
            region.size,
            nativeProtection
        ) != 0) {
        return false;
    }

    *oldProtection = region.protection;
    region.protection = newProtection;

    return true;
}

bool virtualQuery(
    const void* address,
    MemoryBasicInformation* information
) {
    if (address == nullptr || information == nullptr) {
        return false;
    }

    std::lock_guard<std::mutex> lock(regionMutex);

    auto it = findRegion(address);

    if (it == regions.end()) {
        return false;
    }

    const Region& region = it->second;

    information->baseAddress = region.base;
    information->regionSize = region.size;
    information->state = region.committed
        ? MEM_COMMIT_STATE
        : MEM_RESERVE_STATE;
    information->protect = region.protection;
    information->type = MEM_PRIVATE;

    return true;
}

std::string testReport() {
    std::ostringstream report;

    report << "PES 2019 NATIVE\n";
    report << "TESTE DE MEMORIA WINDOWS\n";
    report << "================================\n";

    const std::size_t page = pageSize();
    const std::size_t testSize = page * 2;

    void* memory = virtualAlloc(
        nullptr,
        testSize,
        MEM_RESERVE,
        PAGE_READWRITE
    );

    if (memory == nullptr) {
        report << "Reserva: FALHOU\n";
        report << "Resultado: REPROVADO\n";
        return report.str();
    }

    report << "VirtualAlloc RESERVE: OK\n";

    void* committed = virtualAlloc(
        memory,
        testSize,
        MEM_COMMIT,
        PAGE_READWRITE
    );

    if (committed == nullptr) {
        virtualFree(memory, 0, MEM_RELEASE);
        report << "VirtualAlloc COMMIT: FALHOU\n";
        report << "Resultado: REPROVADO\n";
        return report.str();
    }

    report << "VirtualAlloc COMMIT: OK\n";

    auto* bytes = static_cast<unsigned char*>(committed);

    bytes[0] = 0x5A;
    bytes[page] = 0xA5;

    report << "Escrita de teste: "
           << ((bytes[0] == 0x5A && bytes[page] == 0xA5)
               ? "OK\n" : "FALHOU\n");

    MemoryBasicInformation info {};

    const bool queried = virtualQuery(memory, &info);

    report << "VirtualQuery: "
           << (queried ? "OK\n" : "FALHOU\n");

    std::uint32_t oldProtection = 0;

    const bool protectedOk = virtualProtect(
        memory,
        testSize,
        PAGE_READONLY,
        &oldProtection
    );

    report << "VirtualProtect: "
           << (protectedOk ? "OK\n" : "FALHOU\n");

    const bool released = virtualFree(
        memory,
        0,
        MEM_RELEASE
    );

    report << "VirtualFree RELEASE: "
           << (released ? "OK\n" : "FALHOU\n");

    const bool passed =
        queried && protectedOk && released &&
        bytes != nullptr;

    report << "Resultado: "
           << (passed ? "APROVADO" : "REPROVADO")
           << "\n";

    return report.str();
}

} // namespace peswin
