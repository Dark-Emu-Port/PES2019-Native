#pragma once
#include <array>
#include <cstdint>
#include <cstddef>

namespace pesx64 {
// Encoding order: RAX, RCX, RDX, RBX, RSP, RBP, RSI, RDI, R8..R15.
struct CpuState {
    std::array<std::uint64_t, 16> gpr{};
    std::uint64_t rip = 0;
    std::uint64_t rflags = 0x2;
};
}
