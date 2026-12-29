#include <jni.h>

#include <clocale>
#include <cstring>
#include <cwchar>
#include <sstream>
#include <string>
#include <vector>

// ==================================================
// PES 2019 NATIVE
// TESTE DAS FUNCOES LOCALE UCRT
//
// Funcoes testadas:
// setlocale
// localeconv
// strcoll
// strxfrm
// wcscoll
// wcsxfrm
//
// Implementacao de teste usando Android Bionic.
// Nao substitui a Microsoft UCRT.
// ==================================================

namespace {

struct TestResult {
    const char* name;
    bool passed;
};

std::string getLocaleFunctionsReport() {

    std::vector<TestResult> results;

    // Guarda a localidade atual para restauracao.
    const char* currentLocale =
        std::setlocale(LC_ALL, nullptr);

    std::string previousLocale =
        currentLocale != nullptr
            ? currentLocale
            : "C";

    // --------------------------------------------------
    // 1. setlocale
    // --------------------------------------------------

    const char* selectedLocale =
        std::setlocale(LC_ALL, "C");

    bool setlocaleOK =
        selectedLocale != nullptr &&
        std::strcmp(selectedLocale, "C") == 0;

    results.push_back({
        "setlocale",
        setlocaleOK
    });

    // --------------------------------------------------
    // 2. localeconv
    // --------------------------------------------------

    bool localeconvOK = false;

    if (setlocaleOK) {

        struct lconv* info = std::localeconv();

        if (info != nullptr &&
            info->decimal_point != nullptr &&
            info->thousands_sep != nullptr) {

            localeconvOK =
                std::strcmp(info->decimal_point, ".") == 0 &&
                std::strcmp(info->thousands_sep, "") == 0;
        }
    }

    results.push_back({
        "localeconv",
        localeconvOK
    });

    // --------------------------------------------------
    // 3. strcoll
    // --------------------------------------------------

    int stringCompare =
        std::strcoll("alpha", "beta");

    bool strcollOK = stringCompare < 0;

    results.push_back({
        "strcoll",
        strcollOK
    });

    // --------------------------------------------------
    // 4. strxfrm
    // --------------------------------------------------

    const char* firstString = "alpha";
    const char* secondString = "beta";

    std::size_t firstLength =
        std::strxfrm(nullptr, firstString, 0);

    std::size_t secondLength =
        std::strxfrm(nullptr, secondString, 0);

    std::vector<char> firstTransformed(
        firstLength + 1,
        '\0'
    );

    std::vector<char> secondTransformed(
        secondLength + 1,
        '\0'
    );

    std::size_t firstWritten =
        std::strxfrm(
            firstTransformed.data(),
            firstString,
            firstTransformed.size()
        );

    std::size_t secondWritten =
        std::strxfrm(
            secondTransformed.data(),
            secondString,
            secondTransformed.size()
        );

    int transformedCompare =
        std::strcmp(
            firstTransformed.data(),
            secondTransformed.data()
        );

    bool strxfrmOK =
        firstWritten == firstLength &&
        secondWritten == secondLength &&
        ((transformedCompare < 0) ==
         (std::strcoll(firstString, secondString) < 0));

    results.push_back({
        "strxfrm",
        strxfrmOK
    });

    // --------------------------------------------------
    // 5. wcscoll
    // --------------------------------------------------

    int wideCompare =
        std::wcscoll(L"alpha", L"beta");

    bool wcscollOK = wideCompare < 0;

    results.push_back({
        "wcscoll",
        wcscollOK
    });

    // --------------------------------------------------
    // 6. wcsxfrm
    // --------------------------------------------------

    const wchar_t* firstWide = L"alpha";
    const wchar_t* secondWide = L"beta";

    std::size_t firstWideLength =
        std::wcsxfrm(nullptr, firstWide, 0);

    std::size_t secondWideLength =
        std::wcsxfrm(nullptr, secondWide, 0);

    std::vector<wchar_t> firstWideTransformed(
        firstWideLength + 1,
        L'\0'
    );

    std::vector<wchar_t> secondWideTransformed(
        secondWideLength + 1,
        L'\0'
    );

    std::size_t firstWideWritten =
        std::wcsxfrm(
            firstWideTransformed.data(),
            firstWide,
            firstWideTransformed.size()
        );

    std::size_t secondWideWritten =
        std::wcsxfrm(
            secondWideTransformed.data(),
            secondWide,
            secondWideTransformed.size()
        );

    int wideTransformedCompare =
        std::wcscmp(
            firstWideTransformed.data(),
            secondWideTransformed.data()
        );

    bool wcsxfrmOK =
        firstWideWritten == firstWideLength &&
        secondWideWritten == secondWideLength &&
        ((wideTransformedCompare < 0) ==
         (std::wcscoll(firstWide, secondWide) < 0));

    results.push_back({
        "wcsxfrm",
        wcsxfrmOK
    });

    // --------------------------------------------------
    // Restaura a localidade anterior.
    // --------------------------------------------------

    std::setlocale(
        LC_ALL,
        previousLocale.c_str()
    );

    // --------------------------------------------------
    // RELATORIO
    // --------------------------------------------------

    int approved = 0;
    int failed = 0;

    std::ostringstream report;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES LOCALE UCRT\n"
        << "========================================\n";

    for (const TestResult& result : results) {

        report
            << result.name
            << ": "
            << (result.passed ? "OK" : "FALHOU")
            << "\n";

        if (result.passed) {
            approved++;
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
        << approved
        << "\n";

    report
        << "Falhas: "
        << failed
        << "\n";

    report
        << "========================================\n";

    report
        << "RESULTADO: "
        << (failed == 0 ? "APROVADO" : "REPROVADO")
        << "\n\n";

    report
        << "Biblioteca utilizada: Android Bionic\n";

    report
        << "Microsoft UCRT substituida: NAO\n";

    report
        << "IAT do executavel alterada: NAO\n";

    report
        << "Executavel PES 2019 executado: NAO\n";

    return report.str();
}

} // namespace

// ==================================================
// JNI
// ==================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtLocaleFunctionsReport(
    JNIEnv* env,
    jobject /* thiz */
) {

    std::string report;

    try {

        report = getLocaleFunctionsReport();

    } catch (...) {

        report =
            "PES 2019 NATIVE\n"
            "TESTE DAS FUNCOES LOCALE UCRT\n"
            "========================================\n"
            "Falha inesperada durante os testes.\n"
            "RESULTADO: REPROVADO\n";
    }

    return env->NewStringUTF(report.c_str());
}
