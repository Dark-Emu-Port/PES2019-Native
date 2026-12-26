#include "WindowsMemoryCompat.h"

#include <sys/mman.h>
#include <unistd.h>

#include <algorithm>
#include <cerrno>
#include <cstdint>
#include <limits>
#include <map>
#include <mutex>
#include <new>
#include <sstream>
#include <vector>

namespace peswin {
namespace {

constexpr std::size_t MAX_REGION_SIZE = 64u * 1024u * 1024u;
constexpr std::size_t MAX_TOTAL_SIZE  = 128u * 1024u * 1024u;

struct Region {
    void* base = nullptr;
    std::size_t size = 0;
    // Cada entrada representa uma página da reserva.
    // committed[i] == false significa página reservada, mas não confirmada.
    std::vector<std::uint8_t> committed;
    std::vector<std::uint32_t> protection;
};

std::mutex regionMutex;
std::map<std::uintptr_t, Region> regions;
std::size_t totalReserved = 0;

std::size_t pageSize() {
    static const long value = sysconf(_SC_PAGESIZE);
    return value > 0 ? static_cast<std::size_t>(value) : 4096u;
}

bool isPageAligned(const void* address) {
    return (reinterpret_cast<std::uintptr_t>(address) % pageSize()) == 0;
}

bool alignSize(std::size_t input, std::size_t& output) {
    const std::size_t page = pageSize();

    if (input == 0 || input > MAX_REGION_SIZE) {
        return false;
    }

    if (input > std::numeric_limits<std::size_t>::max() - (page - 1)) {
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
    const std::uintptr_t target =
        reinterpret_cast<std::uintptr_t>(address);

    auto it = regions.upper_bound(target);
    if (it == regions.begin()) {
        return regions.end();
    }

    --it;
    const std::uintptr_t base = it->first;

    if (target < base || target - base >= it->second.size) {
        return regions.end();
    }

    return it;
}

bool getPageRange(
    const Region& region,
    const void* address,
    std::size_t size,
    std::size_t& firstPage,
    std::size_t& pageCount
) {
    if (address == nullptr || size == 0 || !isPageAligned(address)) {
        return false;
    }

    const std::uintptr_t base =
        reinterpret_cast<std::uintptr_t>(region.base);
    const std::uintptr_t start =
        reinterpret_cast<std::uintptr_t>(address);

    if (start < base || start - base >= region.size) {
        return false;
    }

    if (size > std::numeric_limits<std::uintptr_t>::max() - start) {
        return false;
    }

    const std::size_t offset = static_cast<std::size_t>(start - base);
    if (offset % pageSize() != 0) {
        return false;
    }

    std::size_t alignedSize = 0;
    if (!alignSize(size, alignedSize)) {
        return false;
    }

    if (alignedSize > region.size - offset) {
        return false;
    }

    firstPage = offset / pageSize();
    pageCount = alignedSize / pageSize();

    return pageCount > 0 &&
           firstPage <= region.committed.size() &&
           pageCount <= region.committed.size() - firstPage;
}

bool isKnownProtection(std::uint32_t protection) {
    return toNativeProtection(protection) >= 0;
}

} // namespace

void* virtualAlloc(
    void* requestedAddress,
    std::size_t size,
    std::uint32_t allocationType,
    std::uint32_t protection
) {
    if (!isKnownProtection(protection)) {
        return nullptr;
    }

    std::size_t alignedSize = 0;
    if (!alignSize(size, alignedSize)) {
        return nullptr;
    }

    std::lock_guard<std::mutex> lock(regionMutex);

    // Confirma páginas dentro de uma reserva existente.
    if (requestedAddress != nullptr) {
        if (allocationType != MEM_COMMIT) {
            return nullptr;
        }

        auto it = findRegion(requestedAddress);
        if (it == regions.end()) {
            return nullptr;
        }

        Region& region = it->second;
        std::size_t firstPage = 0;
        std::size_t pageCount = 0;

        if (!getPageRange(
                region, requestedAddress, alignedSize,
                firstPage, pageCount)) {
            return nullptr;
        }

        // Não permite confirmar novamente páginas já confirmadas.
        for (std::size_t i = firstPage; i < firstPage + pageCount; ++i) {
            if (region.committed[i] != 0) {
                return nullptr;
            }
        }

        const std::size_t offset = firstPage * pageSize();
        void* target = static_cast<unsigned char*>(region.base) + offset;

        if (mprotect(target, alignedSize, toNativeProtection(protection)) != 0) {
            return nullptr;
        }

        for (std::size_t i = firstPage; i < firstPage + pageCount; ++i) {
            region.committed[i] = 1;
            region.protection[i] = protection;
        }

        return target;
    }

    // Nova reserva. Endereço solicitado exato não é implementado.
    if (allocationType != MEM_RESERVE &&
        allocationType != (MEM_RESERVE | MEM_COMMIT)) {
        return nullptr;
    }

    if (totalReserved > MAX_TOTAL_SIZE ||
        alignedSize > MAX_TOTAL_SIZE - totalReserved) {
        return nullptr;
    }

    const bool commit = (allocationType & MEM_COMMIT) != 0;
    const int initialProtection =
        commit ? toNativeProtection(protection) : PROT_NONE;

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

    Region region;
    region.base = memory;
    region.size = alignedSize;

    try {
        const std::size_t pageCount = alignedSize / pageSize();
        region.committed.assign(pageCount, commit ? 1u : 0u);
        region.protection.assign(
            pageCount,
            commit ? protection : PAGE_NOACCESS
        );

        const auto inserted = regions.emplace(
            reinterpret_cast<std::uintptr_t>(memory),
            std::move(region)
        );

        if (!inserted.second) {
            munmap(memory, alignedSize);
            return nullptr;
        }
    } catch (...) {
        munmap(memory, alignedSize);
        return nullptr;
    }

    totalReserved += alignedSize;
    return memory;
}

bool virtualFree(
    void* address,
    std::size_t size,
    std::uint32_t freeType
) {
    if (address == nullptr || !isPageAligned(address)) {
        return false;
    }

    std::lock_guard<std::mutex> lock(regionMutex);

    auto it = findRegion(address);
    if (it == regions.end()) {
        return false;
    }

    Region& region = it->second;

    if (freeType == MEM_DECOMMIT) {
        std::size_t firstPage = 0;
        std::size_t pageCount = 0;

        if (!getPageRange(region, address, size, firstPage, pageCount)) {
            return false;
        }

        for (std::size_t i = firstPage; i < firstPage + pageCount; ++i) {
            if (region.committed[i] == 0) {
                return false;
            }
        }

        const std::size_t offset = firstPage * pageSize();
        void* target = static_cast<unsigned char*>(region.base) + offset;

        if (mprotect(target, pageCount * pageSize(), PROT_NONE) != 0) {
            return false;
        }

        // madvise é uma otimização; mprotect já garantiu o bloqueio de acesso.
        (void)madvise(target, pageCount * pageSize(), MADV_DONTNEED);

        for (std::size_t i = firstPage; i < firstPage + pageCount; ++i) {
            region.committed[i] = 0;
            region.protection[i] = PAGE_NOACCESS;
        }

        return true;
    }

    if (freeType == MEM_RELEASE) {
        // No modelo Win32, release usa o endereço-base e tamanho zero.
        if (size != 0 || address != region.base) {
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
    if (address == nullptr || oldProtection == nullptr ||
        !isKnownProtection(newProtection) || !isPageAligned(address)) {
        return false;
    }

    std::lock_guard<std::mutex> lock(regionMutex);

    auto it = findRegion(address);
    if (it == regions.end()) {
        return false;
    }

    Region& region = it->second;
    std::size_t firstPage = 0;
    std::size_t pageCount = 0;

    if (!getPageRange(region, address, size, firstPage, pageCount)) {
        return false;
    }

    for (std::size_t i = firstPage; i < firstPage + pageCount; ++i) {
        if (region.committed[i] == 0) {
            return false;
        }
    }

    const std::size_t offset = firstPage * pageSize();
    void* target = static_cast<unsigned char*>(region.base) + offset;
    const std::size_t length = pageCount * pageSize();

    if (mprotect(target, length, toNativeProtection(newProtection)) != 0) {
        return false;
    }

    *oldProtection = region.protection[firstPage];

    for (std::size_t i = firstPage; i < firstPage + pageCount; ++i) {
        region.protection[i] = newProtection;
    }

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
    const std::uintptr_t base =
        reinterpret_cast<std::uintptr_t>(region.base);
    const std::uintptr_t target =
        reinterpret_cast<std::uintptr_t>(address);

    const std::size_t pageIndex =
        static_cast<std::size_t>(target - base) / pageSize();

    if (pageIndex >= region.committed.size()) {
        return false;
    }

    const bool committed = region.committed[pageIndex] != 0;
    const std::uint32_t protection = region.protection[pageIndex];

    // Expande para trás e para frente enquanto estado e proteção forem iguais.
    std::size_t first = pageIndex;
    std::size_t last = pageIndex + 1;

    while (first > 0) {
        const std::size_t previous = first - 1;
        if ((region.committed[previous] != 0) != committed ||
            region.protection[previous] != protection) {
            break;
        }
        --first;
    }

    while (last < region.committed.size()) {
        if ((region.committed[last] != 0) != committed ||
            region.protection[last] != protection) {
            break;
        }
        ++last;
    }

    information->baseAddress =
        static_cast<unsigned char*>(region.base) + first * pageSize();
    information->regionSize = (last - first) * pageSize();
    information->state = committed ? MEM_COMMIT_STATE : MEM_RESERVE_STATE;
    information->protect = protection;
    information->type = MEM_PRIVATE;

    return true;
}

std::string testReport() {
    std::ostringstream report;
    report << "PES 2019 NATIVE\n";
    report << "TESTE AVANCADO DE MEMORIA WINDOWS\n";
    report << "========================================\n";

    const std::size_t page = pageSize();
    const std::size_t testSize = page * 3;

    void* memory = virtualAlloc(
        nullptr, testSize, MEM_RESERVE, PAGE_READWRITE
    );

    if (memory == nullptr) {
        report << "VirtualAlloc RESERVE: FALHOU\n";
        report << "Resultado: REPROVADO\n";
        return report.str();
    }
    report << "VirtualAlloc RESERVE: OK\n";

    bool allPassed = true;
    bool released = false;

    auto record = [&](const char* name, bool ok) {
        report << name << ": " << (ok ? "OK\n" : "FALHOU\n");
        allPassed = allPassed && ok;
    };

    void* committed = virtualAlloc(
        memory, testSize, MEM_COMMIT, PAGE_READWRITE
    );
    record("VirtualAlloc COMMIT (3 paginas)", committed != nullptr);

    if (committed != nullptr) {
        auto* bytes = static_cast<unsigned char*>(committed);
        bytes[0] = 0x5A;
        bytes[page] = 0xA5;
        bytes[page * 2] = 0x3C;

        record(
            "Escrita e leitura de teste",
            bytes[0] == 0x5A &&
            bytes[page] == 0xA5 &&
            bytes[page * 2] == 0x3C
        );

        MemoryBasicInformation info {};
        const bool queryBefore = virtualQuery(
            static_cast<unsigned char*>(memory) + page, &info
        );
        record(
            "VirtualQuery COMMIT",
            queryBefore &&
            info.state == MEM_COMMIT_STATE &&
            info.regionSize == testSize
        );

        std::uint32_t oldProtection = 0;
        const bool protectedMiddle = virtualProtect(
            static_cast<unsigned char*>(memory) + page,
            page,
            PAGE_READONLY,
            &oldProtection
        );
        record(
            "VirtualProtect de pagina parcial",
            protectedMiddle && oldProtection == PAGE_READWRITE
        );

        MemoryBasicInformation middleInfo {};
        MemoryBasicInformation firstInfo {};
        const bool queryMiddle = virtualQuery(
            static_cast<unsigned char*>(memory) + page, &middleInfo
        );
        const bool queryFirst = virtualQuery(memory, &firstInfo);

        record(
            "VirtualQuery apos protecao parcial",
            queryMiddle && queryFirst &&
            middleInfo.protect == PAGE_READONLY &&
            middleInfo.regionSize == page &&
            firstInfo.protect == PAGE_READWRITE &&
            firstInfo.regionSize == page
        );

        const bool decommitted = virtualFree(
            static_cast<unsigned char*>(memory) + page,
            page,
            MEM_DECOMMIT
        );
        record("VirtualFree DECOMMIT de pagina parcial", decommitted);

        MemoryBasicInformation decommitInfo {};
        const bool queryDecommit = virtualQuery(
            static_cast<unsigned char*>(memory) + page,
            &decommitInfo
        );
        record(
            "VirtualQuery pagina desconfirmada",
            queryDecommit &&
            decommitInfo.state == MEM_RESERVE_STATE &&
            decommitInfo.protect == PAGE_NOACCESS &&
            decommitInfo.regionSize == page
        );

        void* recommitted = virtualAlloc(
            static_cast<unsigned char*>(memory) + page,
            page,
            MEM_COMMIT,
            PAGE_READWRITE
        );
        record("VirtualAlloc COMMIT apos DECOMMIT", recommitted != nullptr);

        if (recommitted != nullptr) {
            auto* middle = static_cast<unsigned char*>(recommitted);
            middle[0] = 0x7B;
            record("Escrita apos novo COMMIT", middle[0] == 0x7B);
        }
    }

    released = virtualFree(memory, 0, MEM_RELEASE);
    record("VirtualFree RELEASE", released);

    report << "Resultado: "
           << (allPassed && released ? "APROVADO" : "REPROVADO")
           << "\n";

    return report.str();
}

} // namespace peswin
