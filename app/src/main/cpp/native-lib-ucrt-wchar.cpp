#include <jni.h>

#include <cwchar>
#include <string>
#include <sstream>
#include <vector>
#include <cstddef>

// ==================================================
// PES 2019 NATIVE
// TESTE DAS FUNÇÕES WCHAR UCRT
//
// Funções testadas:
// wcslen
// wcscmp
// wcsncmp
// wcscpy
// wcsncpy
// wcscat
// wcsncat
// wcschr
// wcsrchr
// wcsstr
// wcspbrk
// wcsspn
// wcscspn
//
// Observação:
// Este módulo testa as funções wide disponíveis
// na biblioteca C do Android (Bionic).
//
// Não substitui a Microsoft UCRT.
// Não altera a IAT do executável PES 2019.
// ==================================================

namespace {

struct TestResult {
    const char* name;
    bool passed;
};

void addResult(
    std::vector<TestResult>& results,
    const char* name,
    bool passed
) {
    results.push_back({name, passed});
}

// ==================================================
// EXECUÇÃO DOS TESTES WCHAR
// ==================================================

std::string runWcharTests() {

    std::vector<TestResult> results;

    // --------------------------------------------------
    // 1. wcslen
    // --------------------------------------------------

    {
        const wchar_t text[] = L"PES 2019";

        bool ok = std::wcslen(text) == 8;

        addResult(results, "wcslen", ok);
    }

    // --------------------------------------------------
    // 2. wcscmp
    // --------------------------------------------------

    {
        const wchar_t first[] = L"PES";
        const wchar_t second[] = L"PES";
        const wchar_t different[] = L"FIFA";

        bool ok =
            std::wcscmp(first, second) == 0 &&
            std::wcscmp(first, different) != 0;

        addResult(results, "wcscmp", ok);
    }

    // --------------------------------------------------
    // 3. wcsncmp
    // --------------------------------------------------

    {
        const wchar_t first[] = L"PES2019";
        const wchar_t second[] = L"PES2020";

        bool ok =
            std::wcsncmp(first, second, 3) == 0 &&
            std::wcsncmp(first, second, 7) != 0;

        addResult(results, "wcsncmp", ok);
    }

    // --------------------------------------------------
    // 4. wcscpy
    // --------------------------------------------------

    {
        wchar_t destination[32] = {};

        const wchar_t source[] = L"PES 2019";

        wchar_t* returned =
            std::wcscpy(destination, source);

        bool ok =
            returned == destination &&
            std::wcscmp(destination, source) == 0;

        addResult(results, "wcscpy", ok);
    }

    // --------------------------------------------------
    // 5. wcsncpy
    // --------------------------------------------------

    {
        wchar_t destination[32] = {};

        const wchar_t source[] = L"PES 2019";

        std::wcsncpy(destination, source, 3);

        bool ok =
            destination[0] == L'P' &&
            destination[1] == L'E' &&
            destination[2] == L'S' &&
            destination[3] == L'\0';

        addResult(results, "wcsncpy", ok);
    }

    // --------------------------------------------------
    // 6. wcscat
    // --------------------------------------------------

    {
        wchar_t destination[32] = L"PES";

        const wchar_t source[] = L" 2019";

        wchar_t* returned =
            std::wcscat(destination, source);

        bool ok =
            returned == destination &&
            std::wcscmp(destination, L"PES 2019") == 0;

        addResult(results, "wcscat", ok);
    }

    // --------------------------------------------------
    // 7. wcsncat
    // --------------------------------------------------

    {
        wchar_t destination[32] = L"PES";

        const wchar_t source[] = L"2019";

        wchar_t* returned =
            std::wcsncat(destination, source, 2);

        bool ok =
            returned == destination &&
            std::wcscmp(destination, L"PES20") == 0;

        addResult(results, "wcsncat", ok);
    }

    // --------------------------------------------------
    // 8. wcschr
    // --------------------------------------------------

    {
        const wchar_t text[] = L"PES 2019";

        const wchar_t* found =
            std::wcschr(text, L'2');

        bool ok =
            found != nullptr &&
            *found == L'2' &&
            std::wcscmp(found, L"2019") == 0 &&
            std::wcschr(text, L'X') == nullptr;

        addResult(results, "wcschr", ok);
    }

    // --------------------------------------------------
    // 9. wcsrchr
    // --------------------------------------------------

    {
        const wchar_t text[] = L"PES 2019 PES";

        const wchar_t* found =
            std::wcsrchr(text, L'P');

        bool ok =
            found != nullptr &&
            std::wcscmp(found, L"PES") == 0 &&
            std::wcsrchr(text, L'X') == nullptr;

        addResult(results, "wcsrchr", ok);
    }

    // --------------------------------------------------
    // 10. wcsstr
    // --------------------------------------------------

    {
        const wchar_t text[] = L"PES 2019 Native";

        const wchar_t* found =
            std::wcsstr(text, L"2019");

        bool ok =
            found != nullptr &&
            std::wcscmp(found, L"2019 Native") == 0 &&
            std::wcsstr(text, L"FIFA") == nullptr;

        addResult(results, "wcsstr", ok);
    }

    // --------------------------------------------------
    // 11. wcspbrk
    // --------------------------------------------------

    {
        const wchar_t text[] = L"PES 2019";

        const wchar_t characters[] = L"0123456789";

        const wchar_t* found =
            std::wcspbrk(text, characters);

        bool ok =
            found != nullptr &&
            *found == L'2';

        addResult(results, "wcspbrk", ok);
    }

    // --------------------------------------------------
    // 12. wcsspn
    // --------------------------------------------------

    {
        const wchar_t text[] = L"12345PES";

        const wchar_t accepted[] = L"0123456789";

        std::size_t length =
            std::wcsspn(text, accepted);

        bool ok = length == 5;

        addResult(results, "wcsspn", ok);
    }

    // --------------------------------------------------
    // 13. wcscspn
    // --------------------------------------------------

    {
        const wchar_t text[] = L"PES 2019";

        const wchar_t rejected[] = L"0123456789";

        std::size_t length =
            std::wcscspn(text, rejected);

        bool ok = length == 4;

        addResult(results, "wcscspn", ok);
    }

    // ==================================================
    // GERAÇÃO DO RELATÓRIO
    // ==================================================

    std::ostringstream report;

    int passed = 0;
    int failed = 0;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES WCHAR UCRT\n"
        << "========================================\n";

    for (const auto& result : results) {

        report
            << result.name
            << ": "
            << (result.passed ? "OK" : "FALHOU")
            << "\n";

        if (result.passed) {
            passed++;
        } else {
            failed++;
        }
    }

    report
        << "\nFuncoes verificadas: "
        << results.size()
        << "\n";

    report
        << "Aprovadas: "
        << passed
        << "\n";

    report
        << "Falhas: "
        << failed
        << "\n";

    report
        << "========================================\n";

    if (failed == 0 && passed == 13) {

        report
            << "RESULTADO: APROVADO\n";

    } else {

        report
            << "RESULTADO: REPROVADO\n";
    }

    report
        << "\n"
        << "Biblioteca utilizada: Android Bionic\n"
        << "Microsoft UCRT substituida: NAO\n"
        << "IAT do executavel alterada: NAO\n"
        << "Executavel PES 2019 executado: NAO\n";

    return report.str();
}

} // namespace

// ==================================================
// JNI
//
// Deve corresponder exatamente a:
//
// private external fun
// nativeUcrtWcharFunctionsReport(): String
//
// Em NativeRuntime.kt
// ==================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtWcharFunctionsReport(
        JNIEnv* env,
        jobject /* thiz */) {

    const std::string report = runWcharTests();

    return env->NewStringUTF(report.c_str());
}
