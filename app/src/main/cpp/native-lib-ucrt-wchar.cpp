#include <jni.h>

#include <cwchar>
#include <cstddef>
#include <string>
#include <sstream>
#include <vector>

namespace {

struct TestResult {
    const char* name;
    bool passed;
};

bool testWcslen() {
    const wchar_t value[] = L"PES 2019";
    return std::wcslen(value) == 8;
}

bool testWcscmp() {
    const wchar_t a[] = L"PES";
    const wchar_t b[] = L"PES";
    const wchar_t c[] = L"FIFA";
    return std::wcscmp(a, b) == 0 && std::wcscmp(a, c) > 0;
}

bool testWcsncmp() {
    const wchar_t a[] = L"PES 2019";
    const wchar_t b[] = L"PES 2020";
    return std::wcsncmp(a, b, 3) == 0 &&
           std::wcsncmp(a, b, 5) < 0;
}

bool testWcscpy() {
    const wchar_t source[] = L"PES NATIVE";
    wchar_t destination[32] = {};
    std::wcscpy(destination, source);
    return std::wcscmp(destination, source) == 0;
}

bool testWcsncpy() {
    const wchar_t source[] = L"PES";
    wchar_t destination[8] = {L'X', L'X', L'X', L'X',
                              L'X', L'X', L'X', L'X'};

    std::wcsncpy(destination, source, 5);

    return destination[0] == L'P' &&
           destination[1] == L'E' &&
           destination[2] == L'S' &&
           destination[3] == L'\0' &&
           destination[4] == L'\0';
}

bool testWcscat() {
    wchar_t destination[32] = L"PES";
    const wchar_t suffix[] = L" 2019";

    std::wcscat(destination, suffix);
    return std::wcscmp(destination, L"PES 2019") == 0;
}

bool testWcsncat() {
    wchar_t destination[32] = L"PES";
    const wchar_t suffix[] = L" 2019";

    std::wcsncat(destination, suffix, 3);
    return std::wcscmp(destination, L"PES 2") == 0;
}

bool testWcschr() {
    const wchar_t value[] = L"PES 2019";
    const wchar_t* found = std::wcschr(value, L'2');

    return found != nullptr && *found == L'2' &&
           std::wcscmp(found, L"2019") == 0;
}

bool testWcsrchr() {
    const wchar_t value[] = L"PES PES";
    const wchar_t* found = std::wcsrchr(value, L'P');

    return found != nullptr && std::wcscmp(found, L"PES") == 0;
}

bool testWcsstr() {
    const wchar_t value[] = L"PES 2019 NATIVE";
    const wchar_t* found = std::wcsstr(value, L"2019");

    return found != nullptr && std::wcscmp(found, L"2019 NATIVE") == 0;
}

bool testWcspbrk() {
    const wchar_t value[] = L"PES 2019";
    const wchar_t* found = std::wcspbrk(value, L"09");

    return found != nullptr && *found == L'0';
}

bool testWcsspn() {
    const wchar_t value[] = L"PPPPES 2019";
    return std::wcsspn(value, L"P") == 4;
}

bool testWcscspn() {
    const wchar_t value[] = L"PES 2019";
    return std::wcscspn(value, L"0123456789") == 4;
}

std::string buildReport() {
    const std::vector<TestResult> tests = {
        {"wcslen", testWcslen()},
        {"wcscmp", testWcscmp()},
        {"wcsncmp", testWcsncmp()},
        {"wcscpy", testWcscpy()},
        {"wcsncpy", testWcsncpy()},
        {"wcscat", testWcscat()},
        {"wcsncat", testWcsncat()},
        {"wcschr", testWcschr()},
        {"wcsrchr", testWcsrchr()},
        {"wcsstr", testWcsstr()},
        {"wcspbrk", testWcspbrk()},
        {"wcsspn", testWcsspn()},
        {"wcscspn", testWcscspn()}
    };

    int passed = 0;
    int failed = 0;

    std::ostringstream report;
    report << "PES 2019 NATIVE\n";
    report << "TESTE DAS FUNCOES WCHAR UCRT\n";
    report << "========================================\n";

    for (const TestResult& test : tests) {
        report << test.name << ": "
               << (test.passed ? "OK" : "FALHOU") << "\n";

        if (test.passed) {
            ++passed;
        } else {
            ++failed;
        }
    }

    // Verificacao extra: buffers usados nos testes possuem terminador
    // e as operacoes limitadas preservaram o espaco esperado.
    wchar_t safetyBuffer[8] = {};
    const wchar_t safetySource[] = L"ABC";
    std::wcsncpy(safetyBuffer, safetySource, 7);

    const bool bufferSafety =
            safetyBuffer[0] == L'A' &&
            safetyBuffer[1] == L'B' &&
            safetyBuffer[2] == L'C' &&
            safetyBuffer[3] == L'\0' &&
            safetyBuffer[7] == L'\0';

    report << "Buffer safety: "
           << (bufferSafety ? "OK" : "FALHOU") << "\n";

    if (bufferSafety) {
        ++passed;
    } else {
        ++failed;
    }

    const int total = static_cast<int>(tests.size()) + 1;

    report << "\nFuncoes verificadas: " << total << "\n";
    report << "Aprovadas: " << passed << "\n";
    report << "Falharam: " << failed << "\n\n";

    report << "IMPLEMENTACAO: biblioteca C/C++ do Android\n";
    report << "ESCOPO: operacoes locais com strings wchar_t\n";
    report << "OBSERVACAO: wchar_t no Android pode diferir do "
              "UTF-16 wchar_t do Windows\n";
    report << "UCRT WINDOWS: nao substituida\n";
    report << "IAT: nao alterada\n";
    report << "PES 2019: nao executado\n\n";

    report << "RESULTADO: "
           << (failed == 0 ? "APROVADO" : "REPROVADO");

    return report.str();
}

} // namespace

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtWcharFunctionsReport(
        JNIEnv* env,
        jobject /* thiz */) {
    const std::string report = buildReport();
    return env->NewStringUTF(report.c_str());
}
