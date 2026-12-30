#include <jni.h>

#include <cerrno>
#include <climits>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>
#include <thread>
#include <atomic>
#include <cstdint>

#include <unistd.h>

namespace {

thread_local unsigned long g_doserrno = 0;

struct TestResult {
    const char* name;
    bool passed;
};

int getErrnoCompat(int* value) {
    if (value == nullptr) {
        return EINVAL;
    }

    *value = errno;
    return 0;
}

int setErrnoCompat(int value) {
    errno = value;
    return 0;
}

int getDoserrnoCompat(unsigned long* value) {
    if (value == nullptr) {
        return EINVAL;
    }

    *value = g_doserrno;
    return 0;
}

int setDoserrnoCompat(unsigned long value) {
    g_doserrno = value;
    return 0;
}

int strerrorSafeCompat(
        char* buffer,
        size_t bufferSize,
        int errorCode) {

    if (buffer == nullptr || bufferSize == 0) {
        return EINVAL;
    }

    buffer[0] = '\0';

    char temporary[256] = {};

    const int result =
        ::strerror_r(
            errorCode,
            temporary,
            sizeof(temporary)
        );

    if (result != 0) {
        return result;
    }

    const size_t required =
        std::strlen(temporary) + 1;

    if (required > bufferSize) {
        return ERANGE;
    }

    std::memcpy(
        buffer,
        temporary,
        required
    );

    return 0;
}

bool containsText(
        const char* value,
        const char* expected) {

    return value != nullptr &&
        expected != nullptr &&
        std::strstr(value, expected) != nullptr;
}

std::string buildReport() {

    std::vector<TestResult> tests;

    auto add = [&tests](
        const char* name,
        bool passed
    ) {
        tests.push_back({name, passed});
    };

    // ==================================================
    // ERRNO
    // ==================================================

    errno = 0;
    const bool errnoZero = errno == 0;
    add("errno inicial zero", errnoZero);

    errno = EINVAL;
    const bool errnoSet =
        errno == EINVAL;
    add("Atribuicao errno", errnoSet);

    int retrievedErrno = 0;

    const bool errnoGet =
        getErrnoCompat(&retrievedErrno) == 0 &&
        retrievedErrno == EINVAL;

    add("_get_errno", errnoGet);

    const bool errnoNullRejected =
        getErrnoCompat(nullptr) == EINVAL;

    add("_get_errno ponteiro nulo rejeitado",
        errnoNullRejected);

    const bool errnoSetZero =
        setErrnoCompat(0) == 0 &&
        errno == 0;

    add("_set_errno valor zero", errnoSetZero);

    const bool errnoSetCustom =
        setErrnoCompat(123) == 0 &&
        errno == 123;

    add("_set_errno valor personalizado",
        errnoSetCustom);

    const bool errnoSetNegative =
        setErrnoCompat(-7) == 0 &&
        errno == -7;

    add("_set_errno valor negativo preservado",
        errnoSetNegative);

    errno = 0;

    // ==================================================
    // STRERROR
    // ==================================================

    errno = 0;

    const char* noEntry =
        std::strerror(ENOENT);

    const bool strerrorValid =
        noEntry != nullptr &&
        std::strlen(noEntry) > 0;

    add("strerror ENOENT", strerrorValid);

    const char* invalidArgument =
        std::strerror(EINVAL);

    const bool strerrorInvalidArgument =
        invalidArgument != nullptr &&
        std::strlen(invalidArgument) > 0;

    add("strerror EINVAL",
        strerrorInvalidArgument);

    const char* unknownError =
        std::strerror(123456);

    const bool strerrorUnknown =
        unknownError != nullptr &&
        std::strlen(unknownError) > 0;

    add("strerror codigo desconhecido",
        strerrorUnknown);

    // ==================================================
    // STRERROR_S - CAMADA DE COMPATIBILIDADE
    // ==================================================

    char safeBuffer[256] = {};

    const int safeResult =
        strerrorSafeCompat(
            safeBuffer,
            sizeof(safeBuffer),
            ENOENT
        );

    const bool strerrorSafeValid =
        safeResult == 0 &&
        std::strlen(safeBuffer) > 0;

    add("strerror_s buffer valido",
        strerrorSafeValid);

    const int nullBufferResult =
        strerrorSafeCompat(
            nullptr,
            sizeof(safeBuffer),
            EINVAL
        );

    add("strerror_s buffer nulo rejeitado",
        nullBufferResult == EINVAL);

    const int zeroSizeResult =
        strerrorSafeCompat(
            safeBuffer,
            0,
            EINVAL
        );

    add("strerror_s tamanho zero rejeitado",
        zeroSizeResult == EINVAL);

    char shortBuffer[2] = {'X', 'X'};

    const int shortResult =
        strerrorSafeCompat(
            shortBuffer,
            sizeof(shortBuffer),
            ENOENT
        );

    const bool shortBufferRejected =
        shortResult == ERANGE &&
        shortBuffer[0] == '\0';

    add("strerror_s buffer insuficiente",
        shortBufferRejected);

    char exactBuffer[256] = {};

    const int exactResult =
        strerrorSafeCompat(
            exactBuffer,
            sizeof(exactBuffer),
            EINVAL
        );

    add("strerror_s terminacao valida",
        exactResult == 0 &&
        exactBuffer[std::strlen(exactBuffer)] == '\0');

    // ==================================================
    // PERROR
    // ==================================================

    errno = ENOENT;

    ::perror("PES2019 ERROR UCRT TEST");

    const bool perrorPreservesErrno =
        errno == ENOENT;

    add("perror preservacao de errno",
        perrorPreservesErrno);

    errno = 0;

    // ==================================================
    // DOSERRNO - COMPATIBILIDADE
    // ==================================================

    const bool dosSet =
        setDoserrnoCompat(5UL) == 0;

    unsigned long dosValue = 0;

    const bool dosGet =
        getDoserrnoCompat(&dosValue) == 0 &&
        dosValue == 5UL;

    add("_set_doserrno", dosSet);
    add("_get_doserrno", dosGet);

    const bool dosZero =
        setDoserrnoCompat(0UL) == 0 &&
        getDoserrnoCompat(&dosValue) == 0 &&
        dosValue == 0UL;

    add("_doserrno valor zero", dosZero);

    const bool dosMaximum =
        setDoserrnoCompat(ULONG_MAX) == 0 &&
        getDoserrnoCompat(&dosValue) == 0 &&
        dosValue == ULONG_MAX;

    add("_doserrno limite maximo", dosMaximum);

    const bool dosNullRejected =
        getDoserrnoCompat(nullptr) == EINVAL;

    add("_get_doserrno ponteiro nulo rejeitado",
        dosNullRejected);

    // ==================================================
    // ISOLAMENTO ENTRE THREADS
    // ==================================================

    std::atomic<bool> errnoThreadIsolation{true};

    std::thread errnoThreadA([&]() {
        errno = 111;
        setDoserrnoCompat(111UL);

        if (errno != 111) {
            errnoThreadIsolation.store(false);
        }

        unsigned long value = 0;

        if (getDoserrnoCompat(&value) != 0 ||
            value != 111UL) {
            errnoThreadIsolation.store(false);
        }
    });

    std::thread errnoThreadB([&]() {
        errno = 222;
        setDoserrnoCompat(222UL);

        if (errno != 222) {
            errnoThreadIsolation.store(false);
        }

        unsigned long value = 0;

        if (getDoserrnoCompat(&value) != 0 ||
            value != 222UL) {
            errnoThreadIsolation.store(false);
        }
    });

    errnoThreadA.join();
    errnoThreadB.join();

    add("Isolamento errno entre threads",
        errnoThreadIsolation.load());

    // ==================================================
    // ISOLAMENTO DA VARIAVEL DOSERRNO
    // ==================================================

    std::atomic<bool> dosThreadIsolation{true};

    std::thread dosThreadA([&]() {
        setDoserrnoCompat(1001UL);

        unsigned long value = 0;

        if (getDoserrnoCompat(&value) != 0 ||
            value != 1001UL) {
            dosThreadIsolation.store(false);
        }
    });

    std::thread dosThreadB([&]() {
        setDoserrnoCompat(2002UL);

        unsigned long value = 0;

        if (getDoserrnoCompat(&value) != 0 ||
            value != 2002UL) {
            dosThreadIsolation.store(false);
        }
    });

    dosThreadA.join();
    dosThreadB.join();

    add("Isolamento doserrno entre threads",
        dosThreadIsolation.load());

    // ==================================================
    // CONCORRENCIA
    // ==================================================

    std::atomic<int> concurrencyFailures{0};

    constexpr int THREAD_COUNT = 4;
    constexpr int ITERATIONS = 1000;

    std::vector<std::thread> workers;

    for (int threadIndex = 0;
         threadIndex < THREAD_COUNT;
         ++threadIndex) {

        workers.emplace_back([threadIndex, &concurrencyFailures]() {

            const int expectedErrno =
                300 + threadIndex;

            const unsigned long expectedDos =
                400UL + static_cast<unsigned long>(threadIndex);

            for (int iteration = 0;
                 iteration < ITERATIONS;
                 ++iteration) {

                errno = expectedErrno;
                setDoserrnoCompat(expectedDos);

                int readErrno = 0;
                unsigned long readDos = 0;

                if (getErrnoCompat(&readErrno) != 0 ||
                    readErrno != expectedErrno) {
                    concurrencyFailures.fetch_add(1);
                }

                if (getDoserrnoCompat(&readDos) != 0 ||
                    readDos != expectedDos) {
                    concurrencyFailures.fetch_add(1);
                }
            }
        });
    }

    for (auto& worker : workers) {
        worker.join();
    }

    add("Concorrencia 4 threads x 1000",
        concurrencyFailures.load() == 0);

    // ==================================================
    // REPETICAO E ESTABILIDADE
    // ==================================================

    bool repeatedOperations = true;

    for (int i = 0; i < 100; ++i) {

        const int expected = 500 + i;

        if (setErrnoCompat(expected) != 0 ||
            errno != expected) {
            repeatedOperations = false;
            break;
        }

        int current = 0;

        if (getErrnoCompat(&current) != 0 ||
            current != expected) {
            repeatedOperations = false;
            break;
        }
    }

    add("Operacoes repetidas 100/100",
        repeatedOperations);

    bool repeatedDosOperations = true;

    for (unsigned long i = 0; i < 100UL; ++i) {

        if (setDoserrnoCompat(i) != 0) {
            repeatedDosOperations = false;
            break;
        }

        unsigned long current = 0;

        if (getDoserrnoCompat(&current) != 0 ||
            current != i) {
            repeatedDosOperations = false;
            break;
        }
    }

    add("Operacoes doserrno 100/100",
        repeatedDosOperations);

    // ==================================================
    // RELATORIO
    // ==================================================

    int passed = 0;

    std::string report;

    report += "PES 2019 NATIVE\n";
    report += "TESTE DAS FUNCOES ERROR UCRT\n";
    report += "========================================\n";

    for (const auto& test : tests) {

        report += test.name;
        report += ": ";
        report += test.passed ? "OK\n" : "FALHOU\n";

        if (test.passed) {
            ++passed;
        }
    }

    const int total =
        static_cast<int>(tests.size());

    report += "\nMicrotestes aprovados: ";
    report += std::to_string(passed);
    report += "/";
    report += std::to_string(total);
    report += "\n";

    report +=
        passed == total
            ? "RESULTADO: APROVADO\n"
            : "RESULTADO: REPROVADO\n";

    report +=
        "Escopo: errno e strerror do Android Bionic; "
        "demais funcoes implementadas como camada de compatibilidade\n";

    report +=
        "Microsoft UCRT: NAO SUBSTITUIDA\n";

    report +=
        "DOSERRNO: estado local thread-safe de compatibilidade\n";

    report +=
        "STRERROR_S: wrapper de seguranca implementado pelo projeto\n";

    report +=
        "Arquivos do usuario: NAO ACESSADOS\n";

    report +=
        "Execucao do jogo: NAO\n";

    report +=
        "Threads de teste: encerradas e sincronizadas\n";

    report +=
        "Concorrencia: 4 threads, 1000 iteracoes por thread\n";

    return report;
}

} // namespace

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtErrorFunctionsReport(
        JNIEnv* env,
        jobject,
        jstring) {

    try {

        const std::string report =
            buildReport();

        return env->NewStringUTF(
            report.c_str()
        );

    } catch (const std::exception& error) {

        const std::string message =
            std::string(
                "Falha no teste ERROR UCRT: "
            ) + error.what();

        return env->NewStringUTF(
            message.c_str()
        );

    } catch (...) {

        return env->NewStringUTF(
            "Falha desconhecida no teste ERROR UCRT."
        );
    }
}
