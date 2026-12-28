#include <jni.h>

#include <cctype>
#include <cstdint>
#include <cstdio>
#include <string>
#include <sstream>
#include <locale>

// ============================================================
// PES 2019 NATIVE
// TESTES DE FUNÇÕES CTYPE UCRT
//
// Implementação local baseada na biblioteca C do Android.
// Não substitui a UCRT do Windows.
// ============================================================

namespace PesCtype {

struct TestResult {
    std::string name;
    bool passed;
};

static bool testIsAlpha() {
    return std::isalpha('A') &&
           std::isalpha('z') &&
           !std::isalpha('7');
}

static bool testIsDigit() {
    return std::isdigit('0') &&
           std::isdigit('9') &&
           !std::isdigit('A');
}

static bool testIsAlnum() {
    return std::isalnum('A') &&
           std::isalnum('7') &&
           !std::isalnum('@');
}

static bool testIsLower() {
    return std::islower('a') &&
           std::islower('z') &&
           !std::islower('A');
}

static bool testIsUpper() {
    return std::isupper('A') &&
           std::isupper('Z') &&
           !std::isupper('a');
}

static bool testIsSpace() {
    return std::isspace(' ') &&
           std::isspace('\n') &&
           std::isspace('\t') &&
           !std::isspace('A');
}

static bool testIsPunct() {
    return std::ispunct('!') &&
           std::ispunct('.') &&
           !std::ispunct('A') &&
           !std::ispunct('5');
}

static bool testIsXDigit() {
    return std::isxdigit('0') &&
           std::isxdigit('9') &&
           std::isxdigit('A') &&
           std::isxdigit('f') &&
           !std::isxdigit('G');
}

static bool testIsPrint() {
    return std::isprint('A') &&
           std::isprint(' ') &&
           !std::isprint('\n');
}

static bool testIsGraph() {
    return std::isgraph('A') &&
           std::isgraph('!') &&
           !std::isgraph(' ') &&
           !std::isgraph('\n');
}

static bool testIsCntrl() {
    return std::iscntrl('\n') &&
           std::iscntrl('\t') &&
           std::iscntrl(0x7F) &&
           !std::iscntrl('A');
}

static bool testToLower() {
    return std::tolower('A') == 'a' &&
           std::tolower('Z') == 'z' &&
           std::tolower('b') == 'b';
}

static bool testToUpper() {
    return std::toupper('a') == 'A' &&
           std::toupper('z') == 'Z' &&
           std::toupper('B') == 'B';
}

static bool testUnsignedCharSafety() {
    const unsigned char value = 0xFF;

    // A conversão para unsigned char evita comportamento indefinido
    // ao passar valores negativos para as funções ctype.
    return std::isalpha(static_cast<unsigned char>(value)) >= 0 &&
           std::isdigit(static_cast<unsigned char>(value)) == 0;
}

static const TestResult tests[] = {
    {"isalpha", testIsAlpha()},
    {"isdigit", testIsDigit()},
    {"isalnum", testIsAlnum()},
    {"islower", testIsLower()},
    {"isupper", testIsUpper()},
    {"isspace", testIsSpace()},
    {"ispunct", testIsPunct()},
    {"isxdigit", testIsXDigit()},
    {"isprint", testIsPrint()},
    {"isgraph", testIsGraph()},
    {"iscntrl", testIsCntrl()},
    {"tolower", testToLower()},
    {"toupper", testToUpper()},
    {"unsigned char safety", testUnsignedCharSafety()}
};

static std::string generateReport() {
    std::ostringstream report;

    int passed = 0;
    int failed = 0;

    report << "PES 2019 NATIVE\n";
    report << "TESTE DAS FUNCOES CTYPE UCRT\n";
    report << "========================================\n";

    for (const auto& test : tests) {
        report << test.name << ": "
               << (test.passed ? "OK" : "FALHOU")
               << "\n";

        if (test.passed) {
            ++passed;
        } else {
            ++failed;
        }
    }

    report << "\n";
    report << "Funcoes verificadas: "
           << (passed + failed) << "\n";

    report << "Aprovadas: " << passed << "\n";
    report << "Falharam: " << failed << "\n";

    report << "\n";
    report << "IMPLEMENTACAO: biblioteca C do Android\n";
    report << "ESCOPO: classificacao de caracteres ASCII\n";
    report << "SEGURANCA: argumentos convertidos para unsigned char\n";
    report << "UCRT WINDOWS: nao substituida\n";
    report << "IAT: nao alterada\n";
    report << "PES 2019: nao executado\n";

    report << "\n";

    report << (failed == 0
        ? "RESULTADO: APROVADO"
        : "RESULTADO: REPROVADO");

    return report.str();
}

} // namespace PesCtype

// ============================================================
// JNI
// ============================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtCtypeFunctionsReport(
        JNIEnv* env,
        jobject /* thiz */) {

    try {
        const std::string report = PesCtype::generateReport();

        return env->NewStringUTF(report.c_str());

    } catch (...) {
        return env->NewStringUTF(
            "PES 2019 NATIVE\n"
            "TESTE DAS FUNCOES CTYPE UCRT\n"
            "ERRO: falha ao gerar relatorio.\n"
            "RESULTADO: REPROVADO"
        );
    }
}
