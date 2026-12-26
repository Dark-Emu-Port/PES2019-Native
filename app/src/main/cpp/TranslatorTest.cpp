#include "TranslatorTest.h"
#include "Arm64Translator.h"
#include "X64CpuState.h"

#include <cstdint>
#include <sstream>
#include <string>
#include <vector>
#include <cstring>
#include <cerrno>

#if defined(__aarch64__) && defined(__ANDROID__)
#include <sys/mman.h>
#endif

namespace pesx64 {
namespace {
// Only called with the fixed, built-in MOV RAX / NOP test blocks below.
// No game bytes or user-provided code are executed.
bool executeRaxTest(const Translation& t, std::uint64_t expected,
                    std::string& detail) {
#if defined(__aarch64__) && defined(__ANDROID__)
    if (t.words.empty() || t.words.size() > 16) {
        detail = "Bloco invalido";
        return false;
    }
    const std::size_t bytes = (t.words.size() + 1) * sizeof(std::uint32_t);
    void* mem = mmap(nullptr, bytes, PROT_READ | PROT_WRITE,
                     MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (mem == MAP_FAILED) {
        detail = "mmap falhou: " + std::string(std::strerror(errno));
        return false;
    }
    std::memcpy(mem, t.words.data(), t.words.size() * sizeof(std::uint32_t));
    const std::uint32_t ret = 0xD65F03C0u; // RET
    std::memcpy(static_cast<char*>(mem) + t.words.size() * sizeof(ret),
                &ret, sizeof(ret));
    if (mprotect(mem, bytes, PROT_READ | PROT_EXEC) != 0) {
        detail = "mprotect falhou: " + std::string(std::strerror(errno));
        munmap(mem, bytes);
        return false;
    }
    auto* begin = static_cast<char*>(mem);
    __builtin___clear_cache(begin, begin + bytes);
    using TestFn = std::uint64_t (*)();
    const auto fn = reinterpret_cast<TestFn>(mem);
    const std::uint64_t actual = fn();
    munmap(mem, bytes);
    std::ostringstream s;
    s << "obtido 0x" << std::hex << actual
      << ", esperado 0x" << expected;
    detail = s.str();
    return actual == expected;
#else
    (void)t;
    (void)expected;
    detail = "Execucao disponivel apenas no Android ARM64";
    return false;
#endif
}
} // namespace

std::string translatorTestReport() {
    std::ostringstream report;
    report << "PES 2019 NATIVE\nDIAGNOSTICO DO TRADUTOR x86-64 -> ARM64\n"
              "========================================\n\n";
    bool passed = true;
    auto check = [&](const char* name, bool ok) {
        report << name << ": " << (ok ? "OK" : "FALHOU") << '\n';
        if (!ok) passed = false;
    };
    CpuState cpu;
    check("Estado CPU inicial", cpu.gpr.size() == 16 && cpu.rip == 0 && cpu.rflags == 2);
    const std::uint8_t input[] = {
        0x48,0xB8,0x88,0x77,0x66,0x55,0x44,0x33,0x22,0x11,
        0x90, 0x49,0xB8,1,0,0,0,0,0,0,0
    };
    Instruction ins;
    std::string error;
    bool ok = decode(input, sizeof(input), 0, ins, error);
    check("Decoder MOV RAX", ok && ins.op == Op::MovImm64 && ins.reg == 0 &&
          ins.length == 10 && ins.immediate == 0x1122334455667788ULL);
    ok = decode(input, sizeof(input), 10, ins, error);
    check("Decoder NOP", ok && ins.op == Op::Nop && ins.length == 1);
    ok = decode(input, sizeof(input), 11, ins, error);
    check("Decoder MOV R8", ok && ins.op == Op::MovImm64 && ins.reg == 8 &&
          ins.length == 10 && ins.immediate == 1);
    Translation result;
    ok = translate(input, sizeof(input), result, error);
    check("Traducao do bloco", ok && result.consumed == sizeof(input));
    const std::vector<std::uint32_t> expected = {
        0xD28EF100u, 0xF2AAACC0u, 0xF2C66880u, 0xF2E22440u,
        0xD503201Fu, 0xD2800028u, 0xF2A00008u, 0xF2C00008u, 0xF2E00008u
    };
    check("Palavras ARM64 esperadas", ok && result.words == expected);
    check("MOV truncado rejeitado", !decode(input, 5, 0, ins, error));
    const std::uint8_t unsupported[] = {0xCC};
    check("Opcode desconhecido rejeitado", !translate(unsupported, sizeof(unsupported), result, error) &&
          result.words.empty() && result.consumed == 0);

    report << "\nEXECUCAO CONTROLADA ARM64\n";
#if defined(__aarch64__) && defined(__ANDROID__)
    // The first MOV and NOP only. X0 is the AArch64 return register.
    // Do not execute the full block: it has no ABI wrapper.
    const std::uint64_t values[] = {0, 1, 0x1122334455667788ULL, UINT64_MAX};
    for (const auto value : values) {
        std::uint8_t block[11] = {0x48, 0xB8};
        for (unsigned i = 0; i < 8; ++i)
            block[2 + i] = static_cast<std::uint8_t>(value >> (8 * i));
        block[10] = 0x90;
        Translation translated;
        std::string detail;
        const bool generated = translate(block, sizeof(block), translated, error);
        bool success = false;
        if (generated && translated.consumed == sizeof(block) &&
            translated.words.size() == 5) {
            success = executeRaxTest(translated, value, detail);
        } else {
            detail = "Falha na traducao";
        }
        std::ostringstream label;
        label << "MOV RAX 0x" << std::hex << value;
        check(label.str().c_str(), success);
        report << "  " << detail << '\n';
    }
#else
    report << "IGNORADO: requer Android ARM64.\n";
    passed = false;
#endif
    report << "\nResultado: " << (passed ? "APROVADO" : "REPROVADO") << '\n';
    report << "Escopo: MOV imm64 e NOP; nao executa o jogo.\n";
    return report.str();
}
} // namespace pesx64
