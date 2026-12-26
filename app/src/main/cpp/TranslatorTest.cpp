#include "TranslatorTest.h"
#include "Arm64Translator.h"
#include "X64CpuState.h"
#include <sstream>
#include <vector>

namespace pesx64 {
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
    // MOV RAX, 0x1122334455667788; NOP; MOV R8, 1.
    const std::uint8_t input[] = {
        0x48,0xB8,0x88,0x77,0x66,0x55,0x44,0x33,0x22,0x11,
        0x90, 0x49,0xB8,1,0,0,0,0,0,0,0
    };
    Instruction ins;
    std::string error;
    bool ok = decode(input, sizeof(input), 0, ins, error);
    check("Decoder MOV RAX", ok && ins.reg == 0 && ins.length == 10 &&
          ins.immediate == 0x1122334455667788ULL);
    ok = decode(input, sizeof(input), 11, ins, error);
    check("Decoder MOV R8", ok && ins.reg == 8 && ins.immediate == 1);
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
    check("Opcode desconhecido rejeitado", !translate(unsupported, sizeof(unsupported), result, error) && result.words.empty());
    report << "\nModo: somente geracao de codigo, sem execucao\nResultado: "
           << (passed ? "APROVADO" : "REPROVADO") << '\n';
    return report.str();
}
}
