#include <jni.h>

#include <cwctype>
#include <cstdio>
#include <sstream>
#include <string>

namespace PesWctype {

struct TestResult {
    const char* name;
    bool passed;
};

static std::string buildReport() {
    const TestResult tests[] = {
        {"iswalpha", std::iswalpha(static_cast<wint_t>(L'A')) != 0},
        {"iswdigit", std::iswdigit(static_cast<wint_t>(L'7')) != 0},
        {"iswalnum", std::iswalnum(static_cast<wint_t>(L'B')) != 0 &&
                      std::iswalnum(static_cast<wint_t>(L'8')) != 0},
        {"iswlower", std::iswlower(static_cast<wint_t>(L'a')) != 0},
        {"iswupper", std::iswupper(static_cast<wint_t>(L'Z')) != 0},
        {"iswspace", std::iswspace(static_cast<wint_t>(L' ')) != 0 &&
                      std::iswspace(static_cast<wint_t>(L'\n')) != 0},
        {"iswpunct", std::iswpunct(static_cast<wint_t>(L'!')) != 0},
        {"iswxdigit", std::iswxdigit(static_cast<wint_t>(L'F')) != 0 &&
                       std::iswxdigit(static_cast<wint_t>(L'9')) != 0},
        {"iswprint", std::iswprint(static_cast<wint_t>(L'A')) != 0},
        {"iswgraph", std::iswgraph(static_cast<wint_t>(L'A')) != 0},
        {"iswcntrl", std::iswcntrl(static_cast<wint_t>(L'\n')) != 0},
        {"towlower", std::towlower(static_cast<wint_t>(L'Q')) ==
                      static_cast<wint_t>(L'q')},
        {"towupper", std::towupper(static_cast<wint_t>(L'q')) ==
                      static_cast<wint_t>(L'Q')}
    };

    constexpr int functionCount = static_cast<int>(sizeof(tests) / sizeof(tests[0]));
    int approved = 0;

    std::ostringstream report;
    report << "PES 2019 NATIVE\n";
    report << "TESTE DAS FUNCOES CTYPE WIDE UCRT\n";
    report << "========================================\n";

    for (const TestResult& test : tests) {
        report << test.name << ": " << (test.passed ? "OK" : "FALHOU") << '\n';
        if (test.passed) {
            ++approved;
        }
    }

    const bool weofSafe =
        std::iswalpha(WEOF) == 0 &&
        std::iswdigit(WEOF) == 0 &&
        std::towlower(WEOF) == WEOF &&
        std::towupper(WEOF) == WEOF;

    report << "WEOF safety: " << (weofSafe ? "OK" : "FALHOU") << '\n';

    const int total = functionCount + 1;
    const int totalApproved = approved + (weofSafe ? 1 : 0);

    report << "\nFuncoes verificadas: " << total << '\n';
    report << "Aprovadas: " << totalApproved << '\n';
    report << "Falharam: " << (total - totalApproved) << '\n';
    report << "\nIMPLEMENTACAO: biblioteca C/C++ do Android\n";
    report << "ESCOPO: classificacao e conversao wide no locale ativo\n";
    report << "OBSERVACAO: resultados de caracteres nao ASCII dependem do locale\n";
    report << "UCRT WINDOWS: nao substituida\n";
    report << "IAT: nao alterada\n";
    report << "PES 2019: nao executado\n\n";
    report << "RESULTADO: " << (totalApproved == total ? "APROVADO" : "REPROVADO");

    return report.str();
}

} // namespace PesWctype

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtWctypeFunctionsReport(
        JNIEnv* env,
        jobject /* thiz */) {
    const std::string report = PesWctype::buildReport();
    return env->NewStringUTF(report.c_str());
}
