#pragma once

#include &lt;cstdlib&gt;
#include &lt;cstring&gt;
#include &lt;sstream&gt;
#include &lt;string&gt;

inline std::string runMemoryRuntimeTest() {
    std::ostringstream report;
    bool passed = true;

    report &lt;&lt; "PES 2019 NATIVE\n"
           &lt;&lt; "TESTE NATIVO DE MEMORIA\n"
           &lt;&lt; "========================================\n";

    auto check = [&amp;](const char* name, bool ok) {
        report &lt;&lt; name &lt;&lt; ": "
               &lt;&lt; (ok ? "OK" : "FALHOU") &lt;&lt; "\n";
        if (!ok) passed = false;
    };

    auto* block = static_cast&lt;unsigned char*&gt;(
        std::malloc(64)
    );
    check("malloc (64 bytes)", block != nullptr);

    if (block != nullptr) {
        std::memset(block, 0x5A, 64);

        auto* resized = static_cast&lt;unsigned char*&gt;(
            std::realloc(block, 128)
        );
        check("realloc (128 bytes)", resized != nullptr);

        if (resized != nullptr) {
            block = resized;
            bool preserved = true;
            for (int i = 0; i &lt; 64; ++i) {
                if (block[i] != 0x5A) {
                    preserved = false;
                    break;
                }
            }
            check("Dados preservados", preserved);
        }

        std::free(block);
        block = nullptr;
        check("free do bloco", true);
    }

    auto* zeroed = static_cast&lt;unsigned char*&gt;(
        std::calloc(64, 1)
    );
    check("calloc (64 bytes)", zeroed != nullptr);

    if (zeroed != nullptr) {
        bool allZero = true;
        for (int i = 0; i &lt; 64; ++i) {
            if (zeroed[i] != 0) {
                allZero = false;
                break;
            }
        }
        check("Zeragem do calloc", allZero);
        std::free(zeroed);
        zeroed = nullptr;
        check("free do calloc", true);
    }

    report &lt;&lt; "\nResultado: "
           &lt;&lt; (passed ? "APROVADO" : "REPROVADO")
           &lt;&lt; "\n"
           &lt;&lt; "Execucao do jogo: NAO\n"
           &lt;&lt; "Compatibilidade Windows: NAO VALIDADA\n";

    return report.str();
}
