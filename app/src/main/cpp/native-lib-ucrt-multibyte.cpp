#include <jni.h>

#include <cwchar>
#include <cstdlib>
#include <climits>
#include <cerrno>
#include <cstring>
#include <string>
#include <sstream>
#include <vector>

// ==================================================
// PES 2019 NATIVE
// TESTE DAS FUNCOES MULTIBYTE / WCHAR
//
// Biblioteca testada: Android Bionic
// Nao substitui a Microsoft UCRT.
// ==================================================

namespace {

struct TestResult {
    std::string name;
    bool passed;
};

bool test_mbstowcs() {
    const char input[] = "PES 2019";
    wchar_t output[32] = {};

    const std::size_t count =
        std::mbstowcs(output, input, 32);

    return count == 8 &&
           std::wcscmp(output, L"PES 2019") == 0;
}

bool test_wcstombs() {
    const wchar_t input[] = L"PES 2019";
    char output[32] = {};

    const std::size_t count =
        std::wcstombs(output, input, sizeof(output));

    return count == 8 &&
           std::strcmp(output, "PES 2019") == 0;
}

bool test_mbsrtowcs() {
    const char input[] = "NATIVE";
    const char* source = input;
    wchar_t output[32] = {};

    const std::size_t count =
        std::mbsrtowcs(output, &source, 32, nullptr);

    return count == 6 &&
           source == nullptr &&
           std::wcscmp(output, L"NATIVE") == 0;
}

bool test_wcsrtombs() {
    const wchar_t input[] = L"NATIVE";
    const wchar_t* source = input;
    char output[32] = {};

    const std::size_t count =
        std::wcsrtombs(output, &source, sizeof(output), nullptr);

    return count == 6 &&
           source == nullptr &&
           std::strcmp(output, "NATIVE") == 0;
}

bool test_mbrtowc() {
    std::mbstate_t state = {};
    wchar_t output = 0;

    const char input[] = "A";

    const std::size_t count =
        std::mbrtowc(&output, input, 1, &state);

    return count == 1 && output == L'A';
}

bool test_wcrtomb() {
    std::mbstate_t state = {};
    char output[MB_LEN_MAX] = {};

    const std::size_t count =
        std::wcrtomb(output, L'B', &state);

    return count == 1 && output[0] == 'B';
}

bool test_mbsinit() {
    std::mbstate_t state = {};

    return std::mbsinit(&state) != 0;
}

bool test_btowc() {
    const wint_t result = std::btowc('C');

    return result != WEOF &&
           result == static_cast<wint_t>(L'C');
}

bool test_wctob() {
    const int result = std::wctob(L'D');

    return result == 'D';
}

std::string buildReport(
    const std::vector<TestResult>& results
) {
    std::ostringstream report;

    int approved = 0;
    int failed = 0;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES MULTIBYTE WCHAR UCRT\n"
        << "========================================\n";

    for (const auto& result : results) {
        report << result.name << ": "
               << (result.passed ? "OK" : "FALHOU")
               << '\n';

        if (result.passed) {
            ++approved;
        } else {
            ++failed;
        }
    }

    report
        << "\nFuncoes verificadas: " << results.size()
        << "\nAprovadas: " << approved
        << "\nFalhas: " << failed
        << "\n========================================\n";

    report
        << "RESULTADO: "
        << (failed == 0 ? "APROVADO" : "REPROVADO")
        << "\n\n";

    report
        << "Biblioteca utilizada: Android Bionic\n"
        << "Microsoft UCRT substituida: NAO\n"
        << "IAT do executavel alterada: NAO\n"
        << "Executavel PES 2019 executado: NAO\n";

    return report.str();
}

} // namespace

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtMultibyteFunctionsReport(
    JNIEnv* env,
    jobject /* thiz */
) {
    std::vector<TestResult> results = {
        {"mbstowcs", test_mbstowcs()},
        {"wcstombs", test_wcstombs()},
        {"mbsrtowcs", test_mbsrtowcs()},
        {"wcsrtombs", test_wcsrtombs()},
        {"mbrtowc", test_mbrtowc()},
        {"wcrtomb", test_wcrtomb()},
        {"mbsinit", test_mbsinit()},
        {"btowc", test_btowc()},
        {"wctob", test_wctob()}
    };

    const std::string output = buildReport(results);

    return env->NewStringUTF(output.c_str());
}
