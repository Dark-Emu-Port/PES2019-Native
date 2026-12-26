#pragma once

#include <cstddef>
#include <cstdint>
#include <cstring>
#include <memory>
#include <sstream>
#include <string>

// Funções definidas em native-lib.cpp.
extern "C" void* pes_malloc(std::size_t size);
extern "C" void* pes_calloc(
        std::size_t count, std::size_t size);
extern "C" void* pes_realloc(
        void* pointer, std::size_t size);
extern "C" void pes_free(void* pointer);

inline std::string runMemoryRuntimeTest() {
    std::ostringstream report;
    bool passed = true;

    report << "PES 2019 NATIVE\n"
           << "TESTE DE MEMORIA DO RUNTIME\n"
           << "========================================\n";

    auto check = [&](const char* name, bool ok) {
        report << name << ": "
               << (ok ? "OK" : "FALHOU") << "\n";
        if (!ok) passed = false;
    };

    // Liberação automática mesmo se o teste sair antes.
    using Block = std::unique_ptr<void, decltype(&pes_free)>;

    Block block(pes_malloc(64), &pes_free);
    check("malloc (64 bytes)", block != nullptr);

    if (block) {
        std::memset(block.get(), 0x5A, 64);

        void* resized = pes_realloc(block.get(), 128);
        check("realloc (128 bytes)", resized != nullptr);

        if (resized) {
            // realloc pode mover ou manter o bloco.
            block.release();
            block.reset(resized);

            const auto* bytes =
                    static_cast<const std::uint8_t*>(block.get());

            bool preserved = true;
            for (std::size_t i = 0; i < 64; ++i) {
                if (bytes[i] != 0x5A) {
                    preserved = false;
                    break;
                }
            }
            check("Dados preservados", preserved);
        }

        block.reset();
        check("Chamada free do bloco", true);
    }

    Block zeroed(pes_calloc(64, 1), &pes_free);
    check("calloc (64 bytes)", zeroed != nullptr);

    if (zeroed) {
        const auto* bytes =
                static_cast<const std::uint8_t*>(zeroed.get());

        bool allZero = true;
        for (std::size_t i = 0; i < 64; ++i) {
            if (bytes[i] != 0) {
                allZero = false;
                break;
            }
        }

        check("Zeragem do calloc", allZero);
        zeroed.reset();
        check("Chamada free do calloc", true);
    }

    report << "\nRESULTADO: "
           << (passed ? "APROVADO" : "REPROVADO")
           << "\n"
           << "Execucao do jogo: NAO\n"
           << "Compatibilidade Windows: NAO VALIDADA\n"
           << "Vazamentos: NAO MEDIDOS\n";

    return report.str();
}
