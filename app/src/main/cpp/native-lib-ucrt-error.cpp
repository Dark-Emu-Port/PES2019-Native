#include <jni.h>

#include <cerrno>
#include <climits>
#include <cstdio>
#include <cstring>
#include <string>
#include <thread>
#include <atomic>
#include <vector>
#include <cstddef>

#include <unistd.h>

// ============================================================
// ERROR UCRT - COMPATIBILIDADE ANDROID / BIONIC
// ============================================================

// Emulação local de _doserrno.
// Não representa a implementação Microsoft UCRT.
static thread_local unsigned long g_doserrno = 0;

// ============================================================
// RESULTADO DOS TESTES
// ============================================================

struct TestResult {
    std::string name;
    bool passed;
};

static void addResult(
    std::vector<TestResult>& results,
    const std::string& name,
    bool passed
) {
    results.push_back({name, passed});
}

// ============================================================
// COMPATIBILIDADE COM ERRNO
// ============================================================

static bool getErrnoCompat(int* value) {

    if (value == nullptr) {
        return false;
    }

    *value = errno;
    return true;
}

static bool setErrnoCompat(int value) {

    errno = value;

    return errno == value;
}

// ============================================================
// COMPATIBILIDADE COM DOSERRNO
// ============================================================

static bool getDoserrnoCompat(unsigned long* value) {

    if (value == nullptr) {
        return false;
    }

    *value = g_doserrno;
    return true;
}

static bool setDoserrnoCompat(unsigned long value) {

    g_doserrno = value;

    return g_doserrno == value;
}

// ============================================================
// STRERROR - COMPATIBILIDADE SEGURA
// ============================================================

static bool strerrorSafeCompat(
    char* buffer,
    size_t bufferSize,
    int errorCode
) {

    if (buffer == nullptr || bufferSize == 0) {
        return false;
    }

    buffer[0] = '\0';

    char temporary[256] = {};

    /*
     * CORREÇÃO:
     *
     * No ambiente Android NDK utilizado pelo projeto,
     * strerror_r() retorna char*.
     *
     * O retorno pode apontar para temporary ou para
     * uma área de memória interna da implementação.
     */

    char* result = ::strerror_r(
        errorCode,
        temporary,
        sizeof(temporary)
    );

    if (result == nullptr || result[0] == '\0') {
        return false;
    }

    const size_t resultLength = std::strlen(result);

    if (resultLength >= bufferSize) {
        return false;
    }

    std::memcpy(
        buffer,
        result,
        resultLength + 1
    );

    return true;
}

// ============================================================
// STRERROR_S - WRAPPER DE COMPATIBILIDADE
// ============================================================

static int strerrorSafeWrapper(
    char* buffer,
    size_t bufferSize,
    int errorCode
) {

    if (buffer == nullptr || bufferSize == 0) {
        return EINVAL;
    }

    buffer[0] = '\0';

    if (!strerrorSafeCompat(
            buffer,
            bufferSize,
            errorCode
        )) {

        return ERANGE;
    }

    return 0;
}

// ============================================================
// TESTE DE ISOLAMENTO DE THREADS
// ============================================================

static bool testThreadIsolation() {

    constexpr int THREAD_COUNT = 4;

    std::atomic<int> failures{0};

    std::vector<std::thread> workers;

    workers.reserve(THREAD_COUNT);

    for (int i = 0; i < THREAD_COUNT; ++i) {

        workers.emplace_back([i, &failures]() {

            const int expectedErrno = 100 + i;

            const unsigned long expectedDoserrno =
                static_cast<unsigned long>(200 + i);

            errno = expectedErrno;
            g_doserrno = expectedDoserrno;

            for (int iteration = 0; iteration < 1000; ++iteration) {

                if (errno != expectedErrno) {
                    failures.fetch_add(1);
                }

                if (g_doserrno != expectedDoserrno) {
                    failures.fetch_add(1);
                }
            }
        });
    }

    for (auto& worker : workers) {
        worker.join();
    }

    return failures.load() == 0;
}

// ============================================================
// TESTE DE CONCORRÊNCIA
// ============================================================

static bool testConcurrentErrorOperations() {

    constexpr int THREAD_COUNT = 4;
    constexpr int ITERATIONS = 1000;

    std::atomic<int> failures{0};

    std::vector<std::thread> workers;

    workers.reserve(THREAD_COUNT);

    for (int i = 0; i < THREAD_COUNT; ++i) {

        workers.emplace_back([i, &failures]() {

            const int expected = 300 + i;

            for (int j = 0; j < ITERATIONS; ++j) {

                errno = expected;

                int value = 0;

                if (!getErrnoCompat(&value)) {
                    failures.fetch_add(1);
                    continue;
                }

                if (value != expected) {
                    failures.fetch_add(1);
                }

                const unsigned long dosValue =
                    static_cast<unsigned long>(400 + i);

                if (!setDoserrnoCompat(dosValue)) {
                    failures.fetch_add(1);
                }

                unsigned long readDos = 0;

                if (!getDoserrnoCompat(&readDos)) {
                    failures.fetch_add(1);
                }

                if (readDos != dosValue) {
                    failures.fetch_add(1);
                }
            }
        });
    }

    for (auto& worker : workers) {
        worker.join();
    }

    return failures.load() == 0;
}

// ============================================================
// CONSTRUÇÃO DO RELATÓRIO
// ============================================================

static std::string buildReport() {

    std::vector<TestResult> results;

    char errorBuffer[256] = {};

    // --------------------------------------------------------
    // ERRNO
    // --------------------------------------------------------

    errno = 0;

    addResult(
        results,
        "errno inicial: OK",
        errno == 0
    );

    errno = EINVAL;

    addResult(
        results,
        "errno atribuicao: OK",
        errno == EINVAL
    );

    int errnoValue = 0;

    addResult(
        results,
        "_get_errno equivalente: OK",
        getErrnoCompat(&errnoValue) &&
        errnoValue == EINVAL
    );

    addResult(
        results,
        "_set_errno equivalente: OK",
        setErrnoCompat(ERANGE) &&
        errno == ERANGE
    );

    addResult(
        results,
        "errno INT_MAX: OK",
        setErrnoCompat(INT_MAX) &&
        errno == INT_MAX
    );

    addResult(
        results,
        "_get_errno argumento nulo: OK",
        !getErrnoCompat(nullptr)
    );

    // --------------------------------------------------------
    // STRERROR
    // --------------------------------------------------------

    addResult(
        results,
        "strerror EINVAL: OK",
        strerrorSafeCompat(
            errorBuffer,
            sizeof(errorBuffer),
            EINVAL
        ) &&
        errorBuffer[0] != '\0'
    );

    addResult(
        results,
        "strerror EACCES: OK",
        strerrorSafeCompat(
            errorBuffer,
            sizeof(errorBuffer),
            EACCES
        ) &&
        errorBuffer[0] != '\0'
    );

    addResult(
        results,
        "strerror ENOMEM: OK",
        strerrorSafeCompat(
            errorBuffer,
            sizeof(errorBuffer),
            ENOMEM
        ) &&
        errorBuffer[0] != '\0'
    );

    addResult(
        results,
        "strerror buffer reutilizado: OK",
        strerrorSafeCompat(
            errorBuffer,
            sizeof(errorBuffer),
            EINVAL
        ) &&
        errorBuffer[0] != '\0'
    );

    addResult(
        results,
        "strerror buffer nulo: OK",
        !strerrorSafeCompat(
            nullptr,
            sizeof(errorBuffer),
            EINVAL
        )
    );

    addResult(
        results,
        "strerror buffer tamanho zero: OK",
        !strerrorSafeCompat(
            errorBuffer,
            0,
            EINVAL
        )
    );

    // --------------------------------------------------------
    // STRERROR_S
    // --------------------------------------------------------

    int strerrorResult = strerrorSafeWrapper(
        errorBuffer,
        sizeof(errorBuffer),
        EINVAL
    );

    addResult(
        results,
        "strerror_s equivalente: OK",
        strerrorResult == 0 &&
        errorBuffer[0] != '\0'
    );

    strerrorResult = strerrorSafeWrapper(
        nullptr,
        sizeof(errorBuffer),
        EINVAL
    );

    addResult(
        results,
        "strerror_s buffer nulo: OK",
        strerrorResult == EINVAL
    );

    strerrorResult = strerrorSafeWrapper(
        errorBuffer,
        0,
        EINVAL
    );

    addResult(
        results,
        "strerror_s tamanho invalido: OK",
        strerrorResult == EINVAL
    );

    // --------------------------------------------------------
    // PERror
    // --------------------------------------------------------

    errno = EINVAL;

    const int savedErrno = errno;

    std::perror(
        "PES2019-Native ERROR UCRT teste"
    );

    addResult(
        results,
        "perror execucao: OK",
        true
    );

    addResult(
        results,
        "perror preservacao errno: OK",
        errno == savedErrno
    );

    // --------------------------------------------------------
    // DOSERRNO
    // --------------------------------------------------------

    addResult(
        results,
        "_set_doserrno equivalente: OK",
        setDoserrnoCompat(1234UL)
    );

    unsigned long doserrnoValue = 0;

    addResult(
        results,
        "_get_doserrno equivalente: OK",
        getDoserrnoCompat(&doserrnoValue) &&
        doserrnoValue == 1234UL
    );

    addResult(
        results,
        "_get_doserrno argumento nulo: OK",
        !getDoserrnoCompat(nullptr)
    );

    addResult(
        results,
        "_doserrno valor limite: OK",
        setDoserrnoCompat(ULONG_MAX) &&
        g_doserrno == ULONG_MAX
    );

    // --------------------------------------------------------
    // ISOLAMENTO DE THREADS
    // --------------------------------------------------------

    addResult(
        results,
        "Isolamento errno entre threads: OK",
        testThreadIsolation()
    );

    addResult(
        results,
        "Isolamento doserrno entre threads: OK",
        []() {

            const unsigned long original = g_doserrno;

            g_doserrno = 9876UL;

            const bool isolated =
                testThreadIsolation() &&
                g_doserrno == 9876UL;

            g_doserrno = original;

            return isolated;
        }()
    );

    // --------------------------------------------------------
    // CONCORRÊNCIA
    // --------------------------------------------------------

    addResult(
        results,
        "Concorrencia errno e doserrno: OK",
        testConcurrentErrorOperations()
    );

    // --------------------------------------------------------
    // ESTABILIDADE
    // --------------------------------------------------------

    bool stabilityPassed = true;

    for (int i = 0; i < 100; ++i) {

        char temporary[128] = {};

        if (!strerrorSafeCompat(
                temporary,
                sizeof(temporary),
                EINVAL
            )) {

            stabilityPassed = false;
            break;
        }

        if (temporary[0] == '\0') {
            stabilityPassed = false;
            break;
        }

        if (strerrorSafeWrapper(
                temporary,
                sizeof(temporary),
                ENOMEM
            ) != 0) {

            stabilityPassed = false;
            break;
        }
    }

    addResult(
        results,
        "Estabilidade repeticao 100 vezes: OK",
        stabilityPassed
    );

    // --------------------------------------------------------
    // CONTAGEM DOS RESULTADOS
    // --------------------------------------------------------

    int passed = 0;
    int failed = 0;

    for (const auto& result : results) {

        if (result.passed) {
            ++passed;
        } else {
            ++failed;
        }
    }

    // --------------------------------------------------------
    // RELATÓRIO FINAL
    // --------------------------------------------------------

    std::string report;

    report +=
        "PES 2019 NATIVE\n"
        "TESTE DAS FUNCOES ERROR UCRT\n"
        "========================================\n";

    for (const auto& result : results) {

        report += result.name;

        report += result.passed
            ? "\n"
            : " - FALHOU\n";
    }

    report +=
        "========================================\n";

    report +=
        "Microtestes executados: " +
        std::to_string(results.size()) +
        "\n";

    report +=
        "Microtestes aprovados: " +
        std::to_string(passed) +
        "/" +
        std::to_string(results.size()) +
        "\n";

    report +=
        "Aprovadas: " +
        std::to_string(passed) +
        "\n";

    report +=
        "Falhas: " +
        std::to_string(failed) +
        "\n";

    report +=
        "========================================\n";

    report +=
        failed == 0
            ? "RESULTADO: APROVADO\n"
            : "RESULTADO: REPROVADO\n";

    report +=
        "\nESCOPO DE COMPATIBILIDADE\n"
        "========================================\n"
        "Ambiente: Android NDK / Bionic\n"
        "errno: equivalente POSIX/Bionic\n"
        "strerror: equivalente POSIX/Bionic\n"
        "perror: equivalente POSIX/Bionic\n"
        "strerror_s: wrapper de compatibilidade do projeto\n"
        "_get_errno: wrapper de compatibilidade do projeto\n"
        "_set_errno: wrapper de compatibilidade do projeto\n"
        "_get_doserrno: emulacao local thread_local\n"
        "_set_doserrno: emulacao local thread_local\n"
        "Microsoft UCRT: NAO SUBSTITUIDA\n"
        "_doserrno Microsoft: NAO VERIFICADO\n"
        "IAT do executavel: NAO ALTERADA\n"
        "PES2019.exe: NAO EXECUTADO\n"
        "Arquivos do usuario: NAO ACESSADOS\n"
        "========================================\n";

    return report;
}

// ============================================================
// JNI - ERROR UCRT
// ============================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtErrorFunctionsReport(
    JNIEnv* env,
    jobject
) {

    if (env == nullptr) {
        return nullptr;
    }

    try {

        const std::string report = buildReport();

        return env->NewStringUTF(
            report.c_str()
        );

    } catch (...) {

        const char* error =
            "PES 2019 NATIVE\n"
            "TESTE ERROR UCRT\n"
            "RESULTADO: REPROVADO\n"
            "Falhas: 1\n"
            "Erro interno ao gerar relatorio.\n";

        return env->NewStringUTF(error);
    }
}
