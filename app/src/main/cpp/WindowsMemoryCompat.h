#pragma once

#include <cstddef>
#include <cstdint>
#include <string>

namespace peswin {

// Valores compatíveis com os códigos Win32 mais usados.
// Esta implementação é uma camada experimental sobre mmap/mprotect do Android.
constexpr std::uint32_t MEM_COMMIT   = 0x1000;
constexpr std::uint32_t MEM_RESERVE  = 0x2000;
constexpr std::uint32_t MEM_DECOMMIT = 0x4000;
constexpr std::uint32_t MEM_RELEASE  = 0x8000;

constexpr std::uint32_t PAGE_NOACCESS          = 0x01;
constexpr std::uint32_t PAGE_READONLY           = 0x02;
constexpr std::uint32_t PAGE_READWRITE          = 0x04;
constexpr std::uint32_t PAGE_EXECUTE_READ       = 0x20;
constexpr std::uint32_t PAGE_EXECUTE_READWRITE  = 0x40;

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

// Reserva uma região ou confirma páginas de uma reserva existente.
// requestedAddress não nulo é aceito somente para MEM_COMMIT dentro
// de uma região previamente reservada por esta camada.
void* virtualAlloc(
    void* requestedAddress,
    std::size_t size,
    std::uint32_t allocationType,
    std::uint32_t protection
);

// MEM_DECOMMIT exige endereço e tamanho alinhados à página.
// MEM_RELEASE exige o endereço-base da reserva e size == 0.
bool virtualFree(
    void* address,
    std::size_t size,
    std::uint32_t freeType
);

// Altera a proteção de um intervalo de páginas já confirmadas.
// oldProtection recebe a proteção da primeira página do intervalo.
bool virtualProtect(
    void* address,
    std::size_t size,
    std::uint32_t newProtection,
    std::uint32_t* oldProtection
);

// Retorna o subintervalo contíguo, dentro da reserva, que possui
// o mesmo estado e a mesma proteção da página consultada.
bool virtualQuery(
    const void* address,
    MemoryBasicInformation* information
);

std::string testReport();

} // namespace peswin
