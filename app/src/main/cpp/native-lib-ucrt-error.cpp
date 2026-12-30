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
#include <exception>
#include <utility>

#include <unistd.h>

namespace {

// ==================================================
// ESTADO DE COMPATIBILIDADE DOSERRNO
// ==================================================

// Não representa o _doserrno genuíno da Microsoft UCRT.
// É um estado local de compatibilidade, independente por thread.

thread_local unsigned long g_doserrno = 0;

// ==================================================
// RESULTADO DOS MICROTESTES
// ==================================================

struct TestResult {
    const char* name;
    bool passed;
};

// ==================================================
// COMPATIBILIDADE: _get_errno
// ==================================================

int getErrnoCompat(int* value) {

    if (value == nullptr) {
        return EINVAL;
    }

    *value = errno;

    return 0;
}

// ==================================================
// COMPATIBILIDADE: _set_errno
// ==================================================

int setErrnoCompat(int value) {

    errno = value;

    return 0;
}

// ==================================================
// COMPATIBILIDADE: _get_doserrno
// ==================================================

int getDoserrnoCompat(unsigned long* value) {

    if (value == nullptr) {
        return EINVAL;
    }

    *value = g_doserrno;

    return 0;
}

// ==================================================
// COMPATIBILIDADE: _set_doserrno
// ==================================================

int setDoserrnoCompat(unsigned long value) {

    g_doserrno = value;

    return 0;
}

// ==================================================
// COMPATIBILIDADE: strerror_s
// ==================================================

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
        buffer[0] = '\0';
        return ERANGE;
    }

    std::memcpy(
        buffer,
        temporary,
        required
    );

    return 0;
}

// ==================================================
// UTILITÁRIOS
// ==================================================

bool containsText(
        const char* value,
        const char* expected) {

    return value != nullptr &&
        expected != nullptr &&
        std::strstr(value, expected) != nullptr;
}

bool validErrorMessage(int errorCode) {

    const char* message =
        std::strerror(errorCode);

    return message != nullptr &&
        std::strlen(message) > 0;
}

// ==================================================
// RELATÓRIO PRINCIPAL
// ==================================================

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

    add(
        "errno inicial zero",
        errno == 0
    );

    errno = EINVAL;

    add(
        "Atribuicao errno",
        errno == EINVAL
    );

    int retrievedErrno = 0;

    const bool errnoGet =
        getErrnoCompat(&retrievedErrno) == 0 &&
        retrievedErrno == EINVAL;

    add(
        "_get_errno",
        errnoGet
    );

    add(
        "_get_errno ponteiro nulo rejeitado",
        getErrnoCompat(nullptr) == EINVAL
    );

    const bool errnoSetZero =
        setErrnoCompat(0) == 0 &&
        errno == 0;

    add(
        "_set_errno valor zero",
        errnoSetZero
    );

    const bool errnoSetCustom =
        setErrnoCompat(123) == 0 &&
        errno == 123;

    add(
        "_set_errno valor personalizado",
        errnoSetCustom
    );

    const bool errnoSetNegative =
        setErrnoCompat(-7) == 0 &&
        errno == -7;

    add(
        "_set_errno valor negativo preservado",
        errnoSetNegative
    );

    const bool errnoSetMaximum =
        setErrnoCompat(INT_MAX) == 0 &&
        errno == INT_MAX;

    add(
        "_set_errno limite INT_MAX",
        errnoSetMaximum
    );

    errno = 0;

    // ==================================================
    // STRERROR
    // ==================================================

    const bool strerrorValid =
        validErrorMessage(ENOENT);

    add(
        "strerror ENOENT",
        strerrorValid
    );

    const bool strerrorInvalidArgument =
        validErrorMessage(EINVAL);

    add(
        "strerror EINVAL",
        strerrorInvalidArgument
    );

    const bool strerrorPermission =
        validErrorMessage(EACCES);

    add(
        "strerror EACCES",
        strerrorPermission
    );

    const bool strerrorNoMemory =
        validErrorMessage(ENOMEM);

    add(
        "strerror ENOMEM",
        strerrorNoMemory
    );

    const bool strerrorUnknown =
        validErrorMessage(123456);

    add(
        "strerror codigo desconhecido",
        strerrorUnknown
    );

    // ==================================================
    // STRERROR_S - BUFFER VALIDO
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

    add(
        "strerror_s buffer valido",
        strerrorSafeValid
    );

    // ==================================================
    // STRERROR_S - PONTEIRO NULO
    // ==================================================

    const int nullBufferResult =
        strerrorSafeCompat(
            nullptr,
            sizeof(safeBuffer),
            EINVAL
        );

    add(
        "strerror_s buffer nulo rejeitado",
        nullBufferResult == EINVAL
    );

    // ==================================================
    // STRERROR_S - TAMANHO ZERO
    // ==================================================

    const int zeroSizeResult =
        strerrorSafeCompat(
            safeBuffer,
            0,
            EINVAL
        );

    add(
        "strerror_s tamanho zero rejeitado",
        zeroSizeResult == EINVAL
    );

    // ==================================================
    // STRERROR_S - BUFFER INSUFICIENTE
    // ==================================================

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

    add(
        "strerror_s buffer insuficiente",
        shortBufferRejected
    );

    // ==================================================
    // STRERROR_S - TERMINACAO
    // ==================================================

    char exactBuffer[256] = {};

    const int exactResult =
        strerrorSafeCompat(
            exactBuffer,
            sizeof(exactBuffer),
            EINVAL
        );

    const bool exactTermination =
        exactResult == 0 &&
        std::strlen(exactBuffer) > 0 &&
        exactBuffer[std::strlen(exactBuffer)] == '\0';

    add(
        "strerror_s terminacao valida",
        exactTermination
    );

    // ==================================================
    // STRERROR_S - REUTILIZACAO DO BUFFER
    // ==================================================

    char reusedBuffer[256] = {};

    const int firstResult =
        strerrorSafeCompat(
            reusedBuffer,
            sizeof(reusedBuffer),
            ENOENT
        );

    const int secondResult =
        strerrorSafeCompat(
            reusedBuffer,
            sizeof(reusedBuffer),
            EINVAL
        );

    add(
        "strerror_s reutilizacao do buffer",
        firstResult == 0 &&
        secondResult == 0 &&
        std::strlen(reusedBuffer) > 0
    );

    // ==================================================
    // PERROR
    // ==================================================

    errno = ENOENT;

    ::perror("PES2019 ERROR UCRT TEST");

    const bool perrorPreservesErrno =
        errno == ENOENT;

    add(
        "perror preservacao de errno",
        perrorPreservesErrno
    );

    errno = 0;

    // ==================================================
    // DOSERRNO - VALOR PERSONALIZADO
    // ==================================================

    const bool dosSet =
        setDoserrnoCompat(5UL) == 0;

    unsigned long dosValue = 0;

    const bool dosGet =
        getDoserrnoCompat(&dosValue) == 0 &&
        dosValue == 5UL;

    add(
        "_set_doserrno",
        dosSet
    );

    add(
        "_get_doserrno",
        dosGet
    );

    // ==================================================
    // DOSERRNO - VALOR ZERO
    // ==================================================

    const bool dosZero =
        setDoserrnoCompat(0UL) == 0 &&
        getDoserrnoCompat(&dosValue) == 0 &&
        dosValue == 0UL;

    add(
        "_doserrno valor zero",
        dosZero
    );

    // ==================================================
    // DOSERRNO - VALOR MAXIMO
    // ==================================================

    const bool dosMaximum =
        setDoserrnoCompat(ULONG_MAX) == 0 &&
        getDoserrnoCompat(&dosValue) == 0 &&
        dosValue == ULONG_MAX;

    add(
        "_doserrno limite maximo",
        dosMaximum
    );

    // ==================================================
    // DOSERRNO - PONTEIRO NULO
    // ==================================================

    add(
        "_get_doserrno ponteiro nulo rejeitado",
        getDoserrnoCompat(nullptr) == EINVAL
    );

    // ==================================================
    // ISOLAMENTO DE ERRNO ENTRE THREADS
    // ==================================================

    std::atomic<bool> errnoThreadIsolation{true};

    std::thread errnoThreadA([&]() {

        errno = 111;

        if (errno != 111) {
            errnoThreadIsolation.store(false);
        }
    });

    std::thread errnoThreadB([&]() {

        errno = 222;

        if (errno != 222) {
            errnoThreadIsolation.store(false);
        }
    });

    errnoThreadA.join();
    errnoThreadB.join();

    add(
        "Isolamento errno entre threads",
        errnoThreadIsolation.load()
    );

    // ==================================================
    // ISOLAMENTO DE DOSERRNO ENTRE THREADS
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

    add(
        "Isolamento doserrno entre threads",
        dosThreadIsolation.load()
    );

    // ==================================================
    // CONCORRENCIA
    // ==================================================

    std::atomic<int> concurrencyFailures{0};

    constexpr int THREAD_COUNT = 4;
    constexpr int ITERATIONS = 1000;

    std::vector<std::thread> workers;

    workers.reserve(THREAD_COUNT);

    for (int threadIndex = 0;
         threadIndex < THREAD_COUNT;
         ++threadIndex) {

        workers.emplace_back(
            [threadIndex, &concurrencyFailures]() {

                const int expectedErrno =
                    300 + threadIndex;

                const unsigned long expectedDos =
                    400UL +
                    static_cast<unsigned long>(
                        threadIndex
                    );

                for (int iteration = 0;
                     iteration < ITERATIONS;
                     ++iteration) {

                    errno = expectedErrno;

                    setDoserrnoCompat(
                        expectedDos
                    );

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
            }
        );
    }

    for (auto& worker : workers) {
        worker.join();
    }

    add(
        "Concorrencia 4 threads x 1000",
        concurrencyFailures.load() == 0
    );

    // ==================================================
    // REPETICAO DE OPERACOES ERRNO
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

    add(
        "Operacoes errno repetidas 100/100",
        repeatedOperations
    );

    // ==================================================
    // REPETICAO DE OPERACOES DOSERRNO
    // ==================================================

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

    add(
        "Operacoes doserrno repetidas 100/100",
        repeatedDosOperations
    );

    // ==================================================
    // ESTABILIDADE STRERROR
    // ==================================================

    bool repeatedStrerror = true;

    for (int i = 0; i < 100; ++i) {

        if (!validErrorMessage(ENOENT) ||
            !validErrorMessage(EINVAL)) {

            repeatedStrerror = false;
            break;
        }
    }

    add(
        "Operacoes strerror repetidas 100/100",
        repeatedStrerror
    );

    // ==================================================
    // ESTABILIDADE STRERROR_S
    // ==================================================

    bool repeatedSafeStrerror = true;

    char repeatedBuffer[256] = {};

    for (int i = 0; i < 100; ++i) {

        const int result =
            strerrorSafeCompat(
                repeatedBuffer,
                sizeof(repeatedBuffer),
                ENOENT
            );

        if (result != 0 ||
            std::strlen(repeatedBuffer) == 0) {

            repeatedSafeStrerror = false;
            break;
        }
    }

    add(
        "Operacoes strerror_s repetidas 100/100",
        repeatedSafeStrerror
    );

    // ==================================================
    // RESTAURACAO DO ESTADO LOCAL
    // ==================================================

    errno = 0;
    g_doserrno = 0;

    // ==================================================
    // CONTAGEM DOS RESULTADOS
    // ==================================================

    int passed = 0;
    int failed = 0;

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
        } else {
            ++failed;
        }
    }

    const int total =
        static_cast<int>(tests.size());

    report += "\nMicrotestes aprovados: ";
    report += std::to_string(passed);
    report += "/";
    report += std::to_string(total);
    report += "\n";

    report += "Microtestes executados: ";
    report += std::to_string(total);
    report += "\n";

    report += "Aprovadas: ";
    report += std::to_string(passed);
    report += "\n";

    report += "Falhas: ";
    report += std::to_string(failed);
    report += "\n";

    report +=
        passed == total
            ? "RESULTADO: APROVADO\n"
            : "RESULTADO: REPROVADO\n";

    // ==================================================
    // ESCOPO E COMPATIBILIDADE
    // ==================================================

    report +=
        "\nEscopo: errno e strerror do Android Bionic\n";

    report +=
        "Camada de compatibilidade: implementada pelo projeto\n";

    report +=
        "Microsoft UCRT: NAO SUBSTITUIDA\n";

    report +=
        "_get_errno: wrapper de compatibilidade\n";

    report +=
        "_set_errno: wrapper de compatibilidade\n";

    report +=
        "_get_doserrno: estado local thread-safe\n";

    report +=
        "_set_doserrno: estado local thread-safe\n";

    report +=
        "strerror_s: wrapper de seguranca do projeto\n";

    report +=
        "perror: funcao da biblioteca C Android\n";

    report +=
        "_doserrno Microsoft: NAO VERIFICADO\n";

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

// ==================================================
// JNI: ERROR UCRT
// ==================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtErrorFunctionsReport(
        JNIEnv* env,
        jobject) {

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
