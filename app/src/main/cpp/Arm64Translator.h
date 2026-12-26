#pragma once
#include "X64Decoder.h"

namespace pesx64 {
// Experimental register mapping: x86 register index -> AArch64 X0..X15.
// Output words are data only; no executable memory or ABI entry/exit.
struct Translation {
    std::vector<std::uint32_t> words;
    std::size_t consumed = 0;
};
bool translate(const std::uint8_t* bytes, std::size_t size,
               Translation& out, std::string& error);
}
