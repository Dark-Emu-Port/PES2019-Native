#include "X64Decoder.h"

namespace pesx64 {
bool decode(const std::uint8_t* bytes, std::size_t size,
            std::size_t offset, Instruction& out, std::string& error) {
    error.clear();
    if (!bytes || offset >= size) {
        error = "Entrada vazia ou offset invalido";
        return false;
    }
    std::size_t p = offset;
    std::uint8_t rex = 0;
    if (bytes[p] >= 0x40 && bytes[p] <= 0x4F) {
        rex = bytes[p++];
        if (p == size) { error = "Prefixo REX incompleto"; return false; }
    }
    const auto opcode = bytes[p++];
    Instruction ins;
    if (opcode == 0x90 && rex == 0) {
        ins.op = Op::Nop;
    } else if (opcode >= 0xB8 && opcode <= 0xBF && (rex & 0x08)) {
        if (size - p < 8) { error = "MOV imm64 incompleto"; return false; }
        ins.op = Op::MovImm64;
        ins.reg = static_cast<std::uint8_t>((opcode - 0xB8) | ((rex & 1) << 3));
        for (unsigned i = 0; i < 8; ++i)
            ins.immediate |= std::uint64_t(bytes[p++]) << (i * 8);
    } else {
        error = "Opcode ou prefixo ainda nao suportado";
        return false;
    }
    ins.length = p - offset;
    out = ins;
    return true;
}
}
