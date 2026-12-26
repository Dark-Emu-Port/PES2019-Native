#include "Arm64Translator.h"
#include <utility>

namespace pesx64 {
bool translate(const std::uint8_t* bytes, std::size_t size,
               Translation& out, std::string& error) {
    out = {};
    error.clear();
    if (!bytes || size == 0) { error = "Bloco vazio"; return false; }
    Translation result;
    while (result.consumed < size) {
        Instruction ins;
        if (!decode(bytes, size, result.consumed, ins, error)) {
            error += " no offset " + std::to_string(result.consumed);
            return false;
        }
        if (ins.op == Op::Nop) {
            result.words.push_back(0xD503201Fu); // A64 NOP
        } else if (ins.op == Op::MovImm64) {
            // MOVZ Xd, imm16; MOVK Xd, imm16, LSL #16/#32/#48.
            for (unsigned i = 0; i < 4; ++i) {
                const auto part = static_cast<std::uint32_t>((ins.immediate >> (16 * i)) & 0xFFFFu);
                const std::uint32_t base = i == 0 ? 0xD2800000u : 0xF2800000u;
                result.words.push_back(base | (i << 21) | (part << 5) | ins.reg);
            }
        }
        result.consumed += ins.length;
    }
    out = std::move(result);
    return true;
}
}
