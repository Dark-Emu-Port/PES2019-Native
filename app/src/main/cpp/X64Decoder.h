#pragma once
#include <cstddef>
#include <cstdint>
#include <vector>
#include <string>

namespace pesx64 {
enum class Op { Nop, MovImm64 };
struct Instruction {
    Op op = Op::Nop;
    std::uint8_t reg = 0;
    std::uint64_t immediate = 0;
    std::size_t length = 0;
};
// Decode one instruction at offset. On failure, out is unchanged.
bool decode(const std::uint8_t* bytes, std::size_t size,
            std::size_t offset, Instruction& out, std::string& error);
}
