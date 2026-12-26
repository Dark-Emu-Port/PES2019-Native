#pragma once

#include <cstdint>
#include <cstddef>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <sstream>
#include <string>

// Implementadas em native-lib.cpp
extern "C" void* pes_malloc(size_t size);
extern "C" void pes_free(void* pointer);

inline int64_t readProcessRssKb() {
    std::ifstream status("/proc/self/status");
    std::string line;

    while (std::getline(status, line)) {
        if (line.rfind("VmRSS:", 0) == 0) {
            long long kb = 0;
            if (std::sscanf(
                    line.c_str(), "VmRSS: %lld", &kb
                ) == 1 && kb >= 0) {
                return static_cast<int64_t>(kb);
            }
        }
    }

    return -1;
}

inline std::string runMemoryLeakTest() {
    constexpr int CYCLES = 10000;
    constexpr size_t BLOCK_SIZE = 4096;

    int allocated = 0;
    int released = 0;
    int verified = 0;
    int allocationFailures = 0;
    int integrityFailures = 0;

    const int64_t rssBefore = readProcessRssKb();

    for (int i = 0; i < CYCLES; ++i) {
        void* block = pes_malloc(BLOCK_SIZE);

        if (!block) {
            ++allocationFailures;
            break;
        }

        ++allocated;

        const unsigned char pattern =
                static_cast<unsigned char>(i & 0xFF);

        std::memset(block, pattern, BLOCK_SIZE);

        const auto* bytes =
                static_cast<const unsigned char*>(block);

        bool valid = true;

        for (size_t j = 0; j < BLOCK_SIZE; ++j) {
            if (bytes[j] != pattern) {
                valid = false;
                break;
            }
        }

        if (valid) {
            ++verified;
        } else {
            ++integrityFailures;
        }

        pes_free(block);
        ++released;

        if (!valid) break;
    }

    const int64_t rssAfter = readProcessRssKb();

    const bool passed =
            allocated == CYCLES &&
            released == allocated &&
            verified == CYCLES &&
            allocationFailures == 0 &&
            integrityFailures == 0;

    std::ostringstream report;

    report << "PES 2019 NATIVE\n"
           << "TESTE DE CICLOS E VAZAMENTOS\n"
           << "========================================\n"
           << "Ciclos solicitados: " << CYCLES << "\n"
           << "Tamanho por bloco: " << BLOCK_SIZE
           << " bytes\n"
           << "Blocos alocados: " << allocated << "\n"
           << "Blocos liberados: " << released << "\n"
           << "Blocos verificados: " << verified << "\n"
           << "Saldo de blocos do teste: "
           << allocated - released << "\n"
           << "Falhas de alocacao: "
           << allocationFailures << "\n"
           << "Falhas de integridade: "
           << integrityFailures << "\n\n";

    if (rssBefore >= 0 && rssAfter >= 0) {
        report << "RSS antes: " << rssBefore << " KiB\n"
               << "RSS depois: " << rssAfter << " KiB\n"
               << "Variacao RSS: "
               << rssAfter - rssBefore << " KiB\n";
    } else {
        report << "RSS: indisponivel\n";
    }

    report << "\nRESULTADO: "
           << (passed ? "APROVADO" : "REPROVADO")
           << "\n"
           << "Escopo: ciclos deste teste\n"
           << "Vazamentos globais: NAO VALIDADOS\n"
           << "Execucao do jogo: NAO\n";

    return report.str();
}
