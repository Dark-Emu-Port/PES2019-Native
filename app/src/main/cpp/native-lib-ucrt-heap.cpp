#include <jni.h>

#include <cstdlib>
#include <cstring>
#include <malloc.h>
#include <cstdint>
#include <sstream>
#include <string>

namespace {

struct HeapTestResult {
    const char* name;
    bool approved;
};

// ==================================================
// TESTE MALLOC / FREE
// ==================================================

HeapTestResult testMallocFree() {

    void* block = std::malloc(256);

    if (block == nullptr) {
        return {"Alocacao e liberacao malloc/free", false};
    }

    std::memset(block, 0x5A, 256);

    const auto* bytes =
        static_cast<const unsigned char*>(block);

    const bool valid =
        bytes[0] == 0x5A &&
        bytes[255] == 0x5A;

    std::free(block);

    return {"Alocacao e liberacao malloc/free", valid};
}

// ==================================================
// TESTE CALLOC
// ==================================================

HeapTestResult testCalloc() {

    constexpr std::size_t count = 64;
    constexpr std::size_t size = sizeof(unsigned int);

    void* block = std::calloc(count, size);

    if (block == nullptr) {
        return {"Inicializacao zero com calloc", false};
    }

    const auto* bytes =
        static_cast<const unsigned char*>(block);

    bool valid = true;

    for (std::size_t i = 0; i < count * size; ++i) {

        if (bytes[i] != 0) {
            valid = false;
            break;
        }
    }

    std::free(block);

    return {"Inicializacao zero com calloc", valid};
}

// ==================================================
// TESTE REALLOC
// ==================================================

HeapTestResult testRealloc() {

    auto* block =
        static_cast<unsigned char*>(std::malloc(32));

    if (block == nullptr) {
        return {"Redimensionamento com realloc", false};
    }

    for (std::size_t i = 0; i < 32; ++i) {
        block[i] = static_cast<unsigned char>(i + 1);
    }

    void* resized = std::realloc(block, 128);

    if (resized == nullptr) {

        std::free(block);

        return {"Redimensionamento com realloc", false};
    }

    auto* bytes =
        static_cast<unsigned char*>(resized);

    bool valid = true;

    for (std::size_t i = 0; i < 32; ++i) {

        if (bytes[i] != static_cast<unsigned char>(i + 1)) {
            valid = false;
            break;
        }
    }

    std::free(resized);

    return {"Redimensionamento com realloc", valid};
}

// ==================================================
// TESTE TAMANHO DO BLOCO
// ==================================================

HeapTestResult testMallocUsableSize() {

    void* block = std::malloc(128);

    if (block == nullptr) {
        return {
            "Consulta de tamanho com malloc_usable_size",
            false
        };
    }

    const std::size_t usable =
        malloc_usable_size(block);

    const bool valid = usable >= 128;

    std::free(block);

    return {
        "Consulta de tamanho com malloc_usable_size",
        valid
    };
}

// ==================================================
// TESTE DE ALOCACAO ALINHADA
// ==================================================

HeapTestResult testAlignedAllocation() {

    void* block = nullptr;

    const int result =
        posix_memalign(&block, 64, 256);

    if (result != 0 || block == nullptr) {
        return {
            "Alocacao alinhada com posix_memalign",
            false
        };
    }

    const bool valid =
        (reinterpret_cast<std::uintptr_t>(block) % 64U) == 0U;

    std::free(block);

    return {
        "Alocacao alinhada com posix_memalign",
        valid
    };
}

// ==================================================
// EXECUCAO DOS TESTES
// ==================================================

std::string runHeapTests() {

    const HeapTestResult results[] = {
        testMallocFree(),
        testCalloc(),
        testRealloc(),
        testMallocUsableSize(),
        testAlignedAllocation()
    };

    int approved = 0;

    for (const auto& result : results) {

        if (result.approved) {
            ++approved;
        }
    }

    const int total =
        static_cast<int>(sizeof(results) / sizeof(results[0]));

    const int failed = total - approved;

    std::ostringstream report;

    report << "PES 2019 NATIVE\n";
    report << "TESTE DAS FUNCOES DE HEAP UCRT\n";
    report << "========================================\n";

    for (const auto& result : results) {

        report << result.name
               << ": "
               << (result.approved ? "OK" : "FALHOU")
               << '\n';
    }

    report << "\nComportamentos equivalentes verificados: "
           << total << '\n';

    report << "Aprovados: " << approved << '\n';
    report << "Falhas: " << failed << '\n';

    report << "========================================\n";

    report << "RESULTADO: "
           << (failed == 0 ? "APROVADO" : "REPROVADO")
           << '\n';

    report << "\nBiblioteca utilizada: Android Bionic / Android C++ Runtime\n";
    report << "Alocacao: malloc/calloc/realloc/free\n";
    report << "Tamanho do bloco: malloc_usable_size\n";
    report << "Alinhamento: posix_memalign\n";

    report << "Microsoft UCRT substituida: NAO\n";
    report << "Heap do Windows acessado: NAO\n";
    report << "IAT do executavel alterada: NAO\n";
    report << "Executavel PES 2019 executado: NAO\n";

    return report.str();
}

} // namespace

// ==================================================
// JNI
// ==================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtHeapFunctionsReport(
    JNIEnv* env,
    jobject /* thiz */
) {

    try {

        const std::string report = runHeapTests();

        return env->NewStringUTF(report.c_str());

    } catch (...) {

        return env->NewStringUTF(
            "PES 2019 NATIVE\n"
            "TESTE DAS FUNCOES DE HEAP UCRT\n"
            "RESULTADO: REPROVADO\n"
            "Falha interna ao gerar o relatorio."
        );
    }
}
