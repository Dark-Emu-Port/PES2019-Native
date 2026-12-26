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
#include <utility>
#include <vector>

namespace peswin {
namespace {

// ======================================================
// LIMITES DE MEMORIA
// ======================================================

constexpr std::size_t MAX_REGION_SIZE =
    64u * 1024u * 1024u;

constexpr std::size_t MAX_TOTAL_SIZE =
    128u * 1024u * 1024u;

// ======================================================
// ESTRUTURA DE UMA RESERVA
// ======================================================

struct Region {
    void* base = nullptr;
    std::size_t size = 0;

    // Estado e protecao de cada pagina.
    std::vector<std::uint8_t> committed;
    std::vector<std::uint32_t> protection;
};

std::mutex regionMutex;

std::map<std::uintptr_t, Region> regions;

std::size_t totalReserved = 0;

// ======================================================
// TAMANHO DE PAGINA
// ======================================================

std::size_t pageSize() {
    static const long value = sysconf(_SC_PAGESIZE);

    return value > 0
        ? static_cast<std::size_t>(value)
        : 4096u;
}

bool alignSize(
    std::size_t input,
    std::size_t& output
) {
    const std::size_t page = pageSize();

    if (input == 0 || input > MAX_REGION_SIZE) {
        return false;
    }

    if (input >
        std::numeric_limits<std::size_t>::max()
            - (page - 1)) {
        return false;
    }

    output = ((input + page - 1) / page) * page;

    return output <= MAX_REGION_SIZE;
}

// ======================================================
// CONVERSAO DE PROTECAO
// ======================================================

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

// ======================================================
// LOCALIZACAO DE REGIAO
// Deve ser chamada com regionMutex bloqueado.
// ======================================================

using RegionIterator =
    std::map<std::uintptr_t, Region>::iterator;

RegionIterator findRegion(const void* address) {
    if (address == nullptr) {
        return regions.end();
    }

    const auto target =
        reinterpret_cast<std::uintptr_t>(address);

    auto it = regions.upper_bound(target);

    if (it == regions.begin()) {
        return regions.end();
    }

    --it;

    const auto base = it->first;

    if (target < base ||
        target - base >= it->second.size) {
        return regions.end();
    }

    return it;
}

// ======================================================
// CALCULO DO INTERVALO DE PAGINAS
// ======================================================

bool getPageRange(
    const Region& region,
    const void* address,
    std::size_t size,
    std::size_t& first,
    std::size_t& count
) {
    if (address == nullptr || size == 0) {
        return false;
    }

    const auto base =
        reinterpret_cast<std::uintptr_t>(region.base);

    const auto target =
        reinterpret_cast<std::uintptr_t>(address);

    if (target < base) {
        return false;
    }

    const std::size_t offset = target - base;

    if (offset >= region.size ||
        size > region.size - offset) {
        return false;
    }

    const std::size_t page = pageSize();

    first = offset / page;

    const std::size_t last =
        (offset + size - 1) / page;

    count = last - first + 1;

    return true;
}

void* pageAddress(
    const Region& region,
    std::size_t index
) {
    return static_cast<unsigned char*>(region.base)
        + index * pageSize();
}

// ======================================================
// VIRTUAL ALLOC
// ======================================================

void* virtualAlloc(
    void* requestedAddress,
    std::size_t size,
    std::uint32_t allocationType,
    std::uint32_t protection
) {
    const int nativeProtection =
        toNativeProtection(protection);

    if (nativeProtection < 0) {
        return nullptr;
    }

    std::size_t alignedSize = 0;

    if (!alignSize(size, alignedSize)) {
        return nullptr;
    }

    std::lock_guard<std::mutex> lock(regionMutex);

    // --------------------------------------------------
    // COMMIT EM RESERVA EXISTENTE
    // --------------------------------------------------

    if (requestedAddress != nullptr) {
        if (allocationType != MEM_COMMIT) {
            return nullptr;
        }

        auto it = findRegion(requestedAddress);

        if (it == regions.end()) {
            return nullptr;
        }

        Region& region = it->second;

        std::size_t first = 0;
        std::size_t count = 0;

        if (!getPageRange(
                region,
                requestedAddress,
                size,
                first,
                count
            )) {
            return nullptr;
        }

        // Esta versao exige paginas ainda reservadas.
        for (std::size_t i = first;
             i < first + count; ++i) {
            if (region.committed[i] != 0) {
                return nullptr;
            }
        }

        void* start = pageAddress(region, first);

        const std::size_t length =
            count * pageSize();

        if (mprotect(
                start,
                length,
                nativeProtection
            ) != 0) {
            return nullptr;
        }

        for (std::size_t i = first;
             i < first + count; ++i) {
            region.committed[i] = 1;
            region.protection[i] = protection;
        }

        return start;
    }

    // --------------------------------------------------
    // NOVA RESERVA
    // --------------------------------------------------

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

    try {
        Region region;

        region.base = memory;
        region.size = alignedSize;

        const std::size_t pages =
            alignedSize / pageSize();

        region.committed.assign(
            pages,
            commit ? 1 : 0
        );

        region.protection.assign(
            pages,
            commit ? protection : PAGE_NOACCESS
        );

        const auto result = regions.emplace(
            reinterpret_cast<std::uintptr_t>(memory),
            std::move(region)
        );

        if (!result.second) {
            munmap(memory, alignedSize);
            return nullptr;
        }

        totalReserved += alignedSize;

        return memory;

    } catch (const std::bad_alloc&) {
        munmap(memory, alignedSize);
        return nullptr;
    }
}

// ======================================================
// VIRTUAL FREE
// ======================================================

bool virtualFree(
    void* address,
    std::size_t size,
    std::uint32_t freeType
) {
    if (address == nullptr) {
        return false;
    }

    std::lock_guard<std::mutex> lock(regionMutex);

    // --------------------------------------------------
    // RELEASE: LIBERAR RESERVA COMPLETA
    // --------------------------------------------------

    if (freeType == MEM_RELEASE) {
        if (size != 0) {
            return false;
        }

        auto it = regions.find(
            reinterpret_cast<std::uintptr_t>(address)
        );

        if (it == regions.end()) {
            return false;
        }

        Region& region = it->second;

        if (munmap(region.base, region.size) != 0) {
            return false;
        }

        totalReserved -= region.size;
        regions.erase(it);

        return true;
    }

    // --------------------------------------------------
    // DECOMMIT: DESCONFIRMAR PAGINAS
    // --------------------------------------------------

    if (freeType != MEM_DECOMMIT) {
        return false;
    }

    auto it = findRegion(address);

    if (it == regions.end()) {
        return false;
    }

    Region& region = it->second;

    // Tamanho zero: desconfirmar a reserva inteira.
    if (size == 0) {
        if (address != region.base) {
            return false;
        }

        size = region.size;
    }

    std::size_t first = 0;
    std::size_t count = 0;

    if (!getPageRange(
            region,
            address,
            size,
            first,
            count
        )) {
        return false;
    }

    void* start = pageAddress(region, first);

    const std::size_t length =
        count * pageSize();

    if (mprotect(start, length, PROT_NONE) != 0) {
        return false;
    }

    // Descarta o conteudo fisico das paginas.
    // A reserva de enderecos permanece ativa.
    const bool discarded =
        madvise(start, length, MADV_DONTNEED) == 0;

    for (std::size_t i = first;
         i < first + count; ++i) {
        region.committed[i] = 0;
        region.protection[i] = PAGE_NOACCESS;
    }

    return discarded;
}

// ======================================================
// VIRTUAL PROTECT
// ======================================================

bool virtualProtect(
    void* address,
    std::size_t size,
    std::uint32_t newProtection,
    std::uint32_t* oldProtection
) {
    if (address == nullptr ||
        oldProtection == nullptr ||
        size == 0) {
        return false;
    }

    const int nativeProtection =
        toNativeProtection(newProtection);

    if (nativeProtection < 0) {
        return false;
    }

    std::lock_guard<std::mutex> lock(regionMutex);

    auto it = findRegion(address);

    if (it == regions.end()) {
        return false;
    }

    Region& region = it->second;

    std::size_t first = 0;
    std::size_t count = 0;

    if (!getPageRange(
            region,
            address,
            size,
            first,
            count
        )) {
        return false;
    }

    // Todas as paginas devem estar confirmadas.
    for (std::size_t i = first;
         i < first + count; ++i) {
        if (region.committed[i] == 0) {
            return false;
        }
    }

    const std::uint32_t previous =
        region.protection[first];

    void* start = pageAddress(region, first);

    const std::size_t length =
        count * pageSize();

    if (mprotect(
            start,
            length,
            nativeProtection
        ) != 0) {
        return false;
    }

    for (std::size_t i = first;
         i < first + count; ++i) {
        region.protection[i] = newProtection;
    }

    *oldProtection = previous;

    return true;
}

// ======================================================
// VIRTUAL QUERY
// ======================================================

bool virtualQuery(
    const void* address,
    MemoryBasicInformation* information
) {
    if (address == nullptr ||
        information == nullptr) {
        return false;
    }

    std::lock_guard<std::mutex> lock(regionMutex);

    auto it = findRegion(address);

    if (it == regions.end()) {
        return false;
    }

    const Region& region = it->second;

    const auto base =
        reinterpret_cast<std::uintptr_t>(region.base);

    const auto target =
        reinterpret_cast<std::uintptr_t>(address);

    const std::size_t page = pageSize();

    const std::size_t index =
        (target - base) / page;

    const auto state = region.committed[index];
    const auto protection = region.protection[index];

    std::size_t first = index;
    std::size_t end = index + 1;

    // Expandir para paginas contiguas equivalentes.
    while (first > 0 &&
           region.committed[first - 1] == state &&
           region.protection[first - 1] == protection) {
        --first;
    }

    while (end < region.committed.size() &&
           region.committed[end] == state &&
           region.protection[end] == protection) {
        ++end;
    }

    information->baseAddress =
        pageAddress(region, first);

    information->regionSize =
        (end - first) * page;

    information->state = state != 0
        ? MEM_COMMIT_STATE
        : MEM_RESERVE_STATE;

    information->protect = protection;
    information->type = MEM_PRIVATE;

    return true;
}

// ======================================================
// RELATORIO DE TESTES
// ======================================================

std::string testReport() {
    std::ostringstream report;

    report << "PES 2019 NATIVE\n";
    report << "TESTE AVANCADO DE MEMORIA WINDOWS\n";
    report << "================================\n\n";

    const std::size_t page = pageSize();
    const std::size_t size = page * 3;

    report << "Tamanho da pagina: "
           << page << " bytes\n";

    report << "Reserva de teste: "
           << size << " bytes\n\n";

    bool passed = true;

    auto check = [&](const char* name, bool result) {
        report << name << ": "
               << (result ? "OK" : "FALHOU")
               << "\n";

        if (!result) {
            passed = false;
        }
    };

    // --------------------------------------------------
    // RESERVA DE TRES PAGINAS
    // --------------------------------------------------

    void* memory = virtualAlloc(
        nullptr,
        size,
        MEM_RESERVE,
        PAGE_READWRITE
    );

    check("VirtualAlloc RESERVE", memory != nullptr);

    if (memory == nullptr) {
        report << "\nResultado: REPROVADO\n";
        return report.str();
    }

    auto* bytes =
        static_cast<unsigned char*>(memory);

    MemoryBasicInformation info {};

    bool queried = virtualQuery(memory, &info);

    check(
        "VirtualQuery RESERVE",
        queried &&
        info.state == MEM_RESERVE_STATE &&
        info.regionSize == size
    );

    // --------------------------------------------------
    // COMMIT DE PAGINA CENTRAL
    // --------------------------------------------------

    void* middle = virtualAlloc(
        bytes + page,
        page,
        MEM_COMMIT,
        PAGE_READWRITE
    );

    check(
        "VirtualAlloc COMMIT parcial",
        middle == bytes + page
    );

    if (middle == nullptr) {
        check(
            "VirtualFree RELEASE",
            virtualFree(memory, 0, MEM_RELEASE)
        );

        report << "\nResultado: REPROVADO\n";
        return report.str();
    }

    auto* middleBytes =
        static_cast<unsigned char*>(middle);

    middleBytes[0] = 0x5A;
    middleBytes[page - 1] = 0xA5;

    check(
        "Escrita e integridade",
        middleBytes[0] == 0x5A &&
        middleBytes[page - 1] == 0xA5
    );

    queried = virtualQuery(middle, &info);

    check(
        "VirtualQuery COMMIT",
        queried &&
        info.state == MEM_COMMIT_STATE &&
        info.protect == PAGE_READWRITE &&
        info.regionSize == page
    );

    // --------------------------------------------------
    // PROTECAO DA PAGINA CENTRAL
    // --------------------------------------------------

    std::uint32_t oldProtection = 0;

    const bool protectedOk = virtualProtect(
        middle,
        page,
        PAGE_READONLY,
        &oldProtection
    );

    check(
        "VirtualProtect READONLY",
        protectedOk &&
        oldProtection == PAGE_READWRITE
    );

    queried = virtualQuery(middle, &info);

    check(
        "VirtualQuery READONLY",
        queried &&
        info.protect == PAGE_READONLY
    );

    // --------------------------------------------------
    // RESTAURACAO DA PROTECAO
    // --------------------------------------------------

    std::uint32_t previous = 0;

    const bool restored = virtualProtect(
        middle,
        page,
        PAGE_READWRITE,
        &previous
    );

    check(
        "VirtualProtect READWRITE",
        restored && previous == PAGE_READONLY
    );

    // --------------------------------------------------
    // COMMIT DAS OUTRAS PAGINAS
    // --------------------------------------------------

    void* first = virtualAlloc(
        bytes,
        page,
        MEM_COMMIT,
        PAGE_READWRITE
    );

    void* last = virtualAlloc(
        bytes + page * 2,
        page,
        MEM_COMMIT,
        PAGE_READWRITE
    );

    check(
        "COMMIT primeira pagina",
        first == bytes
    );

    check(
        "COMMIT ultima pagina",
        last == bytes + page * 2
    );

    queried = virtualQuery(memory, &info);

    check(
        "VirtualQuery paginas contiguas",
        queried &&
        info.state == MEM_COMMIT_STATE &&
        info.regionSize == size
    );

    // --------------------------------------------------
    // DECOMMIT PARCIAL
    // --------------------------------------------------

    const bool decommitted = virtualFree(
        middle,
        page,
        MEM_DECOMMIT
    );

    check("VirtualFree DECOMMIT parcial", decommitted);

    queried = virtualQuery(middle, &info);

    check(
        "VirtualQuery apos DECOMMIT",
        queried &&
        info.state == MEM_RESERVE_STATE &&
        info.regionSize == page
    );

    // --------------------------------------------------
    // NOVO COMMIT
    // --------------------------------------------------

    void* recommitted = virtualAlloc(
        middle,
        page,
        MEM_COMMIT,
        PAGE_READWRITE
    );

    check(
        "VirtualAlloc RECOMMIT",
        recommitted == middle
    );

    if (recommitted != nullptr && decommitted) {
        auto* data =
            static_cast<unsigned char*>(recommitted);

        check(
            "Pagina zerada apos RECOMMIT",
            data[0] == 0 &&
            data[page - 1] == 0
        );
    }

    // --------------------------------------------------
    // LIBERACAO COMPLETA
    // --------------------------------------------------

    const bool released = virtualFree(
        memory,
        0,
        MEM_RELEASE
    );

    check("VirtualFree RELEASE", released);

    if (released) {
        check(
            "Regiao removida do registro",
            !virtualQuery(memory, &info)
        );
    }

    report << "\nResultado: "
           << (passed ? "APROVADO" : "REPROVADO")
           << "\n";

    return report.str();
}

} // namespace peswin
