#pragma once

#include <cstddef>
#include <cstdint>
#include <string>

namespace peswin {

constexpr std::uint32_t MEM_COMMIT   = 0x1000;
constexpr std::uint32_t MEM_RESERVE  = 0x2000;
constexpr std::uint32_t MEM_DECOMMIT = 0x4000;
constexpr std::uint32_t MEM_RELEASE  = 0x8000;

constexpr std::uint32_t PAGE_NOACCESS         = 0x01;
constexpr std::uint32_t PAGE_READONLY         = 0x02;
constexpr std::uint32_t PAGE_READWRITE        = 0x04;
constexpr std::uint32_t PAGE_EXECUTE_READ     = 0x20;
constexpr std::uint32_t PAGE_EXECUTE_READWRITE = 0x40;

constexpr std::uint32_t MEM_PRIVATE       = 0x20000;
constexpr std::uint32_t MEM_RESERVE_STATE = 0x2000;
constexpr std::uint32_t MEM_COMMIT_STATE  = 0x1000;

struct MemoryBasicInformation {
    void* baseAddress;
    std::size_t regionSize;
    std::uint32_t state;
    std::uint32_t protect;
    std::uint32_t type;
};

void* virtualAlloc(
    void* requestedAddress,
    std::size_t size,
    std::uint32_t allocationType,
    std::uint32_t protection
);

bool virtualFree(
    void* address,
    std::size_t size,
    std::uint32_t freeType
);

bool virtualProtect(
    void* address,
    std::size_t size,
    std::uint32_t newProtection,
    std::uint32_t* oldProtection
);

bool virtualQuery(
    const void* address,
    MemoryBasicInformation* information
);

std::string testReport();

} // namespace peswin
