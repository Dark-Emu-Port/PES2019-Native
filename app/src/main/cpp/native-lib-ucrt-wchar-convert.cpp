#include <jni.h>

#include <cwchar>
#include <string>
#include <sstream>
#include <vector>
#include <cstddef>
#include <cerrno>
#include <climits>
#include <cfloat>
#include <cmath>

// ==================================================
// PES 2019 NATIVE
// TESTE DAS FUNCOES DE CONVERSAO NUMERICA WCHAR
//
// Funcoes testadas:
// wcstol
// wcstoul
// wcstoll
// wcstoull
// wcstof
// wcstod
// wcstold
//
// Observacao:
// Testes realizados usando Android Bionic.
//
// Nao substitui a Microsoft UCRT.
// Nao altera a IAT do executavel PES 2019.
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
// COMPARACAO DE PONTO FLUTUANTE
// ==================================================

bool approximatelyEqual(
    long double first,
    long double second,
    long double tolerance
) {
    return std::fabsl(first - second) <= tolerance;
}

// ==================================================
// EXECUCAO DOS TESTES
// ==================================================

std::string runWcharConvertTests() {

    std::vector<TestResult> results;

    // --------------------------------------------------
    // 1. wcstol
    // --------------------------------------------------

    {
        wchar_t* end = nullptr;

        const wchar_t decimal[] = L"12345 PES";
        long value = std::wcstol(decimal, &end, 10);

        bool decimalOk =
            value == 12345 &&
            end != nullptr &&
            std::wcscmp(end, L" PES") == 0;

        const wchar_t hexadecimal[] = L"0x2A";
        end = nullptr;

        long hexValue =
            std::wcstol(hexadecimal, &end, 0);

        bool hexOk =
            hexValue == 42 &&
            end != nullptr &&
            *end == L'\0';

        const wchar_t invalid[] = L"PES";
        end = nullptr;

        long invalidValue =
            std::wcstol(invalid, &end, 10);

        bool invalidOk =
            invalidValue == 0 &&
            end == invalid;

        addResult(
            results,
            "wcstol",
            decimalOk && hexOk && invalidOk
        );
    }

    // --------------------------------------------------
    // 2. wcstoul
    // --------------------------------------------------

    {
        wchar_t* end = nullptr;

        const wchar_t decimal[] = L"12345";
        unsigned long value =
            std::wcstoul(decimal, &end, 10);

        bool decimalOk =
            value == 12345UL &&
            end != nullptr &&
            *end == L'\0';

        const wchar_t hexadecimal[] = L"0xFF";
        end = nullptr;

        unsigned long hexValue =
            std::wcstoul(hexadecimal, &end, 0);

        bool hexOk =
            hexValue == 255UL &&
            end != nullptr &&
            *end == L'\0';

        const wchar_t invalid[] = L"ABC";
        end = nullptr;

        unsigned long invalidValue =
            std::wcstoul(invalid, &end, 10);

        bool invalidOk =
            invalidValue == 0UL &&
            end == invalid;

        addResult(
            results,
            "wcstoul",
            decimalOk && hexOk && invalidOk
        );
    }

    // --------------------------------------------------
    // 3. wcstoll
    // --------------------------------------------------

    {
        wchar_t* end = nullptr;

        const wchar_t positive[] = L"123456789012";
        long long positiveValue =
            std::wcstoll(positive, &end, 10);

        bool positiveOk =
            positiveValue == 123456789012LL &&
            end != nullptr &&
            *end == L'\0';

        const wchar_t negative[] = L"-987654321";
        end = nullptr;

        long long negativeValue =
            std::wcstoll(negative, &end, 10);

        bool negativeOk =
            negativeValue == -987654321LL &&
            end != nullptr &&
            *end == L'\0';

        addResult(
            results,
            "wcstoll",
            positiveOk && negativeOk
        );
    }

    // --------------------------------------------------
    // 4. wcstoull
    // --------------------------------------------------

    {
        wchar_t* end = nullptr;

        const wchar_t decimal[] = L"123456789012345";
        unsigned long long value =
            std::wcstoull(decimal, &end, 10);

        bool decimalOk =
            value == 123456789012345ULL &&
            end != nullptr &&
            *end == L'\0';

        const wchar_t hexadecimal[] = L"0xABCDEF";
        end = nullptr;

        unsigned long long hexValue =
            std::wcstoull(hexadecimal, &end, 0);

        bool hexOk =
            hexValue == 11259375ULL &&
            end != nullptr &&
            *end == L'\0';

        addResult(
            results,
            "wcstoull",
            decimalOk && hexOk
        );
    }

    // --------------------------------------------------
    // 5. wcstof
    // --------------------------------------------------

    {
        wchar_t* end = nullptr;

        const wchar_t decimal[] = L"123.5 PES";

        float value =
            std::wcstof(decimal, &end);

        bool decimalOk =
            approximatelyEqual(
                static_cast<long double>(value),
                123.5L,
                0.0001L
            ) &&
            end != nullptr &&
            std::wcscmp(end, L" PES") == 0;

        const wchar_t negative[] = L"-45.25";
        end = nullptr;

        float negativeValue =
            std::wcstof(negative, &end);

        bool negativeOk =
            approximatelyEqual(
                static_cast<long double>(negativeValue),
                -45.25L,
                0.0001L
            ) &&
            end != nullptr &&
            *end == L'\0';

        addResult(
            results,
            "wcstof",
            decimalOk && negativeOk
        );
    }

    // --------------------------------------------------
    // 6. wcstod
    // --------------------------------------------------

    {
        wchar_t* end = nullptr;

        const wchar_t decimal[] = L"3.1415926535";

        double value =
            std::wcstod(decimal, &end);

        bool decimalOk =
            approximatelyEqual(
                static_cast<long double>(value),
                3.1415926535L,
                0.000000001L
            ) &&
            end != nullptr &&
            *end == L'\0';

        const wchar_t exponent[] = L"1.25e2";
        end = nullptr;

        double exponentValue =
            std::wcstod(exponent, &end);

        bool exponentOk =
            approximatelyEqual(
                static_cast<long double>(exponentValue),
                125.0L,
                0.000000001L
            ) &&
            end != nullptr &&
            *end == L'\0';

        addResult(
            results,
            "wcstod",
            decimalOk && exponentOk
        );
    }

    // --------------------------------------------------
    // 7. wcstold
    // --------------------------------------------------

    {
        wchar_t* end = nullptr;

        const wchar_t decimal[] = L"123.456789";

        long double value =
            std::wcstold(decimal, &end);

        bool decimalOk =
            approximatelyEqual(
                value,
                123.456789L,
                0.000000001L
            ) &&
            end != nullptr &&
            *end == L'\0';

        const wchar_t exponent[] = L"2.5e3";
        end = nullptr;

        long double exponentValue =
            std::wcstold(exponent, &end);

        bool exponentOk =
            approximatelyEqual(
                exponentValue,
                2500.0L,
                0.000000001L
            ) &&
            end != nullptr &&
            *end == L'\0';

        addResult(
            results,
            "wcstold",
            decimalOk && exponentOk
        );
    }

    // ==================================================
    // GERACAO DO RELATORIO
    // ==================================================

    std::ostringstream report;

    int passed = 0;
    int failed = 0;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES DE CONVERSAO NUMERICA WCHAR UCRT\n"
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

    if (failed == 0 && passed == 7) {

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
// nativeUcrtWcharConvertFunctionsReport(): String
//
// Em NativeRuntime.kt
// ==================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtWcharConvertFunctionsReport(
    JNIEnv* env,
    jobject /* thiz */
) {
    const std::string report = runWcharConvertTests();

    return env->NewStringUTF(report.c_str());
}
