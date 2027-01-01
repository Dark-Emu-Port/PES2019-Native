#include <jni.h>

#include <algorithm>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <deque>
#include <string>
#include <vector>

namespace {

class VirtualConsole {
public:
    std::deque<int> input;
    std::deque<wchar_t> wideInput;

    std::string output;
    std::wstring wideOutput;

    int getch() {
        if (input.empty()) return -1;

        int value = input.front();
        input.pop_front();
        return value;
    }

    int getche() {
        int value = getch();
        if (value >= 0) putch(value);
        return value;
    }

    int kbhit() const {
        return input.empty() ? 0 : 1;
    }

    int ungetch(int value) {
        if (value < 0 || value > 255) return -1;

        input.push_front(value);
        return value;
    }

    int putch(int value) {
        if (value < 0 || value > 255) return -1;

        output.push_back(static_cast<char>(value));
        return value;
    }

    int cputs(const char* value) {
        if (value == nullptr) return -1;

        output.append(value);
        return 0;
    }

    int cprintf(const char* format, ...) {
        if (format == nullptr) return -1;

        char buffer[512];

        va_list args;
        va_start(args, format);
        int result = std::vsnprintf(
            buffer,
            sizeof(buffer),
            format,
            args
        );
        va_end(args);

        if (result < 0 ||
            static_cast<size_t>(result) >= sizeof(buffer)) {
            return -1;
        }

        output.append(buffer);
        return result;
    }

    wint_t getwch() {
        if (wideInput.empty()) return static_cast<wint_t>(-1);

        wchar_t value = wideInput.front();
        wideInput.pop_front();
        return static_cast<wint_t>(value);
    }

    wint_t getwche() {
        wint_t value = getwch();

        if (value != static_cast<wint_t>(-1)) {
            putwch(static_cast<wchar_t>(value));
        }

        return value;
    }

    int ungetwch(wchar_t value) {
        if (value < 0) return -1;

        wideInput.push_front(value);
        return static_cast<int>(value);
    }

    wint_t putwch(wchar_t value) {
        wideOutput.push_back(value);
        return static_cast<wint_t>(value);
    }

    int cputws(const wchar_t* value) {
        if (value == nullptr) return -1;

        wideOutput.append(value);
        return 0;
    }

    int cgets(char* buffer, size_t capacity) {
        if (buffer == nullptr || capacity < 3) return -1;

        const size_t maximum =
            static_cast<unsigned char>(buffer[0]);

        if (maximum == 0 || maximum + 2 > capacity) {
            return -1;
        }

        size_t count = 0;

        while (!input.empty() && count < maximum) {
            int value = getch();

            if (value < 0 || value == '\n' || value == '\r') {
                break;
            }

            buffer[count + 2] = static_cast<char>(value);
            ++count;
        }

        buffer[1] = static_cast<char>(count);
        buffer[count + 2] = '\0';

        return static_cast<int>(count);
    }
};

} // namespace

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtConioFunctionsReport(
    JNIEnv* env,
    jobject
) {
    VirtualConsole console;

    int passed = 0;
    int failed = 0;
    int executed = 0;

    std::string details;

    auto test = [&](const char* name, bool result) {
        ++executed;

        if (result) {
            ++passed;
            details += name;
            details += ": OK\n";
        } else {
            ++failed;
            details += name;
            details += ": FALHA\n";
        }
    };

    // 01 - Estado inicial sem entrada
    test("01 Entrada inicialmente vazia",
         console.kbhit() == 0);

    // 02 - getch sem entrada não bloqueia
    test("02 getch sem entrada",
         console.getch() == -1);

    // 03 - ungetch e getch
    test("03 ungetch e getch",
         console.ungetch('A') == 'A' &&
         console.getch() == 'A');

    // 04 - kbhit com entrada
    console.input.push_back('B');
    test("04 kbhit com entrada",
         console.kbhit() == 1);

    // 05 - getch consome entrada
    test("05 getch consome entrada",
         console.getch() == 'B' &&
         console.kbhit() == 0);

    // 06 - getche devolve caractere
    console.input.push_back('C');
    test("06 getche",
         console.getche() == 'C');

    // 07 - getche ecoa caractere
    test("07 Eco de getche",
         !console.output.empty() &&
         console.output.back() == 'C');

    // 08 - putch
    test("08 putch",
         console.putch('D') == 'D' &&
         console.output.back() == 'D');

    // 09 - putch rejeita valor negativo
    test("09 putch valor negativo",
         console.putch(-1) == -1);

    // 10 - putch rejeita valor acima de 255
    test("10 putch valor acima de 255",
         console.putch(256) == -1);

    // 11 - cputs
    test("11 cputs",
         console.cputs("PES") == 0 &&
         console.output.size() >= 3 &&
         console.output.substr(
             console.output.size() - 3
         ) == "PES");

    // 12 - cputs rejeita nulo
    test("12 cputs nulo",
         console.cputs(nullptr) == -1);

    // 13 - cprintf
    int formatted = console.cprintf(
        "FPS:%d",
        60
    );

    test("13 cprintf",
         formatted == 6 &&
         console.output.size() >= 6 &&
         console.output.substr(
             console.output.size() - 6
         ) == "FPS:60");

    // 14 - cprintf rejeita formato nulo
    test("14 cprintf nulo",
         console.cprintf(nullptr) == -1);

    // 15 - múltiplos caracteres na fila
    console.input.clear();
    console.input.push_back('X');
    console.input.push_back('Y');
    console.input.push_back('Z');

    test("15 Ordem da fila de entrada",
         console.getch() == 'X' &&
         console.getch() == 'Y' &&
         console.getch() == 'Z');

    // 16 - ungetch rejeita valor inválido
    test("16 ungetch valor inválido",
         console.ungetch(256) == -1);

    // 17 - ungetch mantém ordem de prioridade
    console.input.clear();
    console.input.push_back('2');
    console.ungetch('1');

    test("17 Prioridade de ungetch",
         console.getch() == '1' &&
         console.getch() == '2');

    // 18 - getwch sem entrada
    test("18 getwch sem entrada",
         console.getwch() == static_cast<wint_t>(-1));

    // 19 - ungetwch e getwch
    test("19 ungetwch e getwch",
         console.ungetwch(L'A') == L'A' &&
         console.getwch() == L'A');

    // 20 - getwche
    console.wideInput.push_back(L'B');

    test("20 getwche",
         console.getwche() == L'B');

    // 21 - eco de getwche
    test("21 Eco de getwche",
         !console.wideOutput.empty() &&
         console.wideOutput.back() == L'B');

    // 22 - putwch
    test("22 putwch",
         console.putwch(L'C') == L'C' &&
         console.wideOutput.back() == L'C');

    // 23 - cputws
    test("23 cputws",
         console.cputws(L"PES NATIVE") == 0 &&
         console.wideOutput.size() >= 10);

    // 24 - cputws nulo
    test("24 cputws nulo",
         console.cputws(nullptr) == -1);

    // 25 - cgets entrada simples
    {
        VirtualConsole inputConsole;
        inputConsole.input.push_back('P');
        inputConsole.input.push_back('E');
        inputConsole.input.push_back('S');

        char buffer[16] = {};
        buffer[0] = 8;

        int count = inputConsole.cgets(
            buffer,
            sizeof(buffer)
        );

        test("25 cgets entrada simples",
             count == 3 &&
             buffer[1] == 3 &&
             std::strcmp(buffer + 2, "PES") == 0);
    }

    // 26 - cgets respeita limite
    {
        VirtualConsole inputConsole;

        inputConsole.input.push_back('A');
        inputConsole.input.push_back('B');
        inputConsole.input.push_back('C');
        inputConsole.input.push_back('D');

        char buffer[8] = {};
        buffer[0] = 2;

        int count = inputConsole.cgets(
            buffer,
            sizeof(buffer)
        );

        test("26 cgets limite de entrada",
             count == 2 &&
             buffer[1] == 2 &&
             buffer[2] == 'A' &&
             buffer[3] == 'B' &&
             buffer[4] == '\0');
    }

    // 27 - cgets termina com nova linha
    {
        VirtualConsole inputConsole;

        inputConsole.input.push_back('O');
        inputConsole.input.push_back('K');
        inputConsole.input.push_back('\n');

        char buffer[8] = {};
        buffer[0] = 5;

        int count = inputConsole.cgets(
            buffer,
            sizeof(buffer)
        );

        test("27 cgets fim de linha",
             count == 2 &&
             std::strcmp(buffer + 2, "OK") == 0);
    }

    // 28 - cgets rejeita buffer nulo
    {
        VirtualConsole inputConsole;

        test("28 cgets buffer nulo",
             inputConsole.cgets(
                 nullptr,
                 8
             ) == -1);
    }

    // 29 - cgets rejeita capacidade insuficiente
    {
        VirtualConsole inputConsole;

        char buffer[2] = {};

        test("29 cgets capacidade insuficiente",
             inputConsole.cgets(
                 buffer,
                 sizeof(buffer)
             ) == -1);
    }

    // 30 - isolamento entre consoles
    {
        VirtualConsole first;
        VirtualConsole second;

        first.putch('A');

        test("30 Isolamento de consoles",
             first.output == "A" &&
             second.output.empty());
    }

    std::string report;

    report += "PES 2019 NATIVE\n";
    report += "TESTE DAS FUNCOES CONIO UCRT\n";
    report += "========================================\n\n";

    report += "Ambiente: Android NDK / Bionic / ARM64\n";
    report += "Implementacao exercitada: shim CONIO virtual PES Native\n";
    report += "Console fisico: NAO utilizado\n";
    report += "Entrada bloqueante: NAO utilizada\n";
    report += "Microsoft UCRT real: NAO VERIFICADA\n\n";

    report += "Detalhes dos testes:\n";
    report += details;

    report += "\nMicrotestes executados: ";
    report += std::to_string(executed);
    report += "/30\n";

    report += "Microtestes aprovados: ";
    report += std::to_string(passed);
    report += "/30\n";

    report += "Falhas: ";
    report += std::to_string(failed);
    report += "\n\n";

    report += "IAT alterada: NAO\n";
    report += "Executavel PES 2019 iniciado: NAO\n\n";

    report += failed == 0
        ? "RESULTADO: APROVADO\n"
        : "RESULTADO: REPROVADO\n";

    return env->NewStringUTF(report.c_str());
}
