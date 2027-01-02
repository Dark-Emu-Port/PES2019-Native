#include <jni.h>

#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <climits>

#include <fcntl.h>
#include <unistd.h>

#include <atomic>
#include <mutex>
#include <sstream>
#include <string>
#include <thread>
#include <vector>

namespace {

thread_local unsigned long g_compat_doserrno = 0;

std::mutex g_error_test_mutex;

constexpr unsigned long DOSERRNO_MAX_VALUE =
    static_cast<unsigned long>(UINT32_MAX);

// ============================================================
// PRESERVAÇÃO DO ESTADO ORIGINAL
// ============================================================

struct ErrorStateGuard {
    int saved_errno;
    unsigned long saved_doserrno;

    ErrorStateGuard()
        : saved_errno(errno),
          saved_doserrno(g_compat_doserrno) {
    }

    ~ErrorStateGuard() {
        errno = saved_errno;
        g_compat_doserrno = saved_doserrno;
    }

    ErrorStateGuard(const ErrorStateGuard&) = delete;
    ErrorStateGuard& operator=(const ErrorStateGuard&) = delete;
};

// ============================================================
// CAMADA DE COMPATIBILIDADE
// Não representa a implementação Microsoft UCRT.
// ============================================================

int compat_get_errno(int* value) {
    if (value == nullptr) {
        return EINVAL;
    }

    *value = errno;
    return 0;
}

int compat_set_errno(int value) {
    errno = value;
    return 0;
}

int compat_get_doserrno(unsigned long* value) {
    if (value == nullptr) {
        return EINVAL;
    }

    *value = g_compat_doserrno;
    return 0;
}

int compat_set_doserrno(unsigned long value) {
    if (value > DOSERRNO_MAX_VALUE) {
        return ERANGE;
    }

    g_compat_doserrno = value;
    return 0;
}

// Adaptador local inspirado em strerror_s.
// Não é a função Microsoft UCRT strerror_s.

int compat_strerror_s(
    char* destination,
    size_t destination_size,
    int error_code
) {
    if (destination == nullptr) {
        return EINVAL;
    }

    if (destination_size == 0) {
        return EINVAL;
    }

    destination[0] = '\0';

    const char* message = std::strerror(error_code);

    if (message == nullptr) {
        return EINVAL;
    }

    const size_t message_size = std::strlen(message);

    if (message_size >= destination_size) {
        destination[0] = '\0';
        return ERANGE;
    }

    std::memcpy(
        destination,
        message,
        message_size + 1
    );

    return 0;
}

// ============================================================
// RESULTADOS DOS TESTES
// ============================================================

struct TestResults {
    int executed = 0;
    int passed = 0;
    int failed = 0;

    std::ostringstream details;

    void check(const char* name, bool result) {
        ++executed;

        if (result) {
            ++passed;
            details << "[OK] " << name << '\n';
        } else {
            ++failed;
            details << "[FALHA] " << name << '\n';
        }
    }
};

// ============================================================
// RESTAURAÇÃO SEGURA DO STDERR
// ============================================================

class StderrRedirect {
public:
    explicit StderrRedirect(int target_fd)
        : saved_fd_(-1),
          active_(false) {

        saved_fd_ = ::dup(STDERR_FILENO);

        if (saved_fd_ < 0) {
            return;
        }

        if (std::fflush(stderr) != 0) {
            ::close(saved_fd_);
            saved_fd_ = -1;
            return;
        }

        if (::dup2(target_fd, STDERR_FILENO) < 0) {
            ::close(saved_fd_);
            saved_fd_ = -1;
            return;
        }

        active_ = true;
    }

    ~StderrRedirect() {
        restore();
    }

    bool active() const {
        return active_;
    }

    bool restore() {
        if (!active_) {
            return saved_fd_ >= 0;
        }

        std::fflush(stderr);

        const bool restored =
            ::dup2(saved_fd_, STDERR_FILENO) >= 0;

        ::close(saved_fd_);

        saved_fd_ = -1;
        active_ = false;

        return restored;
    }

    StderrRedirect(const StderrRedirect&) = delete;
    StderrRedirect& operator=(const StderrRedirect&) = delete;

private:
    int saved_fd_;
    bool active_;
};

// ============================================================
// CAPTURA DE STDERR PARA TESTAR perror()
//
// IMPORTANTE:
// Esta função é chamada por runErrorTests(), que já mantém
// g_error_test_mutex bloqueado.
// Não bloquear novamente aqui evita deadlock.
// ============================================================

bool test_perror_capture() {
    const int previous_errno = errno;

    FILE* temporary = std::tmpfile();

    if (temporary == nullptr) {
        errno = previous_errno;
        return false;
    }

    bool output_valid = false;
    bool restored = false;

    {
        StderrRedirect redirect(
            ::fileno(temporary)
        );

        if (redirect.active()) {
            errno = EINVAL;

            ::perror("PES2019_NATIVE_ERROR_TEST");

            const bool flushed =
                std::fflush(stderr) == 0;

            restored = redirect.restore();

            if (flushed && restored) {
                std::rewind(temporary);

                char buffer[512] = {};

                const size_t bytes_read =
                    std::fread(
                        buffer,
                        1,
                        sizeof(buffer) - 1,
                        temporary
                    );

                buffer[bytes_read] = '\0';

                output_valid =
                    bytes_read > 0 &&
                    std::strstr(
                        buffer,
                        "PES2019_NATIVE_ERROR_TEST"
                    ) != nullptr;
            }
        }
    }

    std::fclose(temporary);

    errno = previous_errno;

    return restored && output_valid;
}

// ============================================================
// TESTES PRINCIPAIS
// ============================================================

std::string runErrorTests() {
    std::lock_guard<std::mutex> test_lock(
        g_error_test_mutex
    );

    ErrorStateGuard state_guard;

    TestResults t;

    const int original_errno = errno;

    const unsigned long original_doserrno =
        g_compat_doserrno;

    // --------------------------------------------------------
    // 01 - errno
    // --------------------------------------------------------

    errno = 0;

    t.check(
        "errno pode ser inicializado em zero",
        errno == 0
    );

    errno = 0;

    const int invalid_fd =
        ::open(
            "/pes2019_native_path_that_does_not_exist",
            O_RDONLY
        );

    const bool open_failed =
        invalid_fd < 0 && errno != 0;

    if (invalid_fd >= 0) {
        ::close(invalid_fd);
    }

    t.check(
        "operacao invalida define errno",
        open_failed
    );

    // --------------------------------------------------------
    // 02 - strerror
    // --------------------------------------------------------

    const char* invalid_argument_message =
        std::strerror(EINVAL);

    t.check(
        "strerror retorna mensagem para EINVAL",
        invalid_argument_message != nullptr &&
        std::strlen(invalid_argument_message) > 0
    );

    const char* missing_file_message =
        std::strerror(ENOENT);

    t.check(
        "strerror retorna mensagem para ENOENT",
        missing_file_message != nullptr &&
        std::strlen(missing_file_message) > 0
    );

    const char* unknown_message =
        std::strerror(INT_MAX);

    t.check(
        "strerror trata codigo desconhecido",
        unknown_message != nullptr &&
        std::strlen(unknown_message) > 0
    );

    // --------------------------------------------------------
    // 03 - adaptador seguro strerror_s
    // --------------------------------------------------------

    char message_buffer[256] = {};

    const int safe_result =
        compat_strerror_s(
            message_buffer,
            sizeof(message_buffer),
            EINVAL
        );

    t.check(
        "strerror_s compativel aceita buffer valido",
        safe_result == 0
    );

    const size_t message_length =
        std::strnlen(
            message_buffer,
            sizeof(message_buffer)
        );

    t.check(
        "strerror_s compativel produz texto terminado",
        message_buffer[0] != '\0' &&
        message_length > 0 &&
        message_length < sizeof(message_buffer)
    );

    char small_buffer[2] = {'X', 'X'};

    const int small_result =
        compat_strerror_s(
            small_buffer,
            sizeof(small_buffer),
            EINVAL
        );

    t.check(
        "strerror_s rejeita buffer insuficiente",
        small_result == ERANGE &&
        small_buffer[0] == '\0'
    );

    const int null_buffer_result =
        compat_strerror_s(
            nullptr,
            sizeof(message_buffer),
            EINVAL
        );

    t.check(
        "strerror_s rejeita destino nulo",
        null_buffer_result == EINVAL
    );

    char zero_size_buffer[1] = {'X'};

    const int zero_size_result =
        compat_strerror_s(
            zero_size_buffer,
            0,
            EINVAL
        );

    t.check(
        "strerror_s rejeita tamanho zero",
        zero_size_result == EINVAL
    );

    // --------------------------------------------------------
    // 04 - _set_errno / _get_errno
    // --------------------------------------------------------

    const int set_errno_result =
        compat_set_errno(ERANGE);

    t.check(
        "_set_errno compativel define ERANGE",
        set_errno_result == 0 &&
        errno == ERANGE
    );

    int retrieved_errno = -1;

    const int get_errno_result =
        compat_get_errno(&retrieved_errno);

    t.check(
        "_get_errno compativel recupera valor",
        get_errno_result == 0 &&
        retrieved_errno == ERANGE
    );

    const int get_errno_null =
        compat_get_errno(nullptr);

    t.check(
        "_get_errno rejeita ponteiro nulo",
        get_errno_null == EINVAL
    );

    const int set_errno_zero =
        compat_set_errno(0);

    t.check(
        "_set_errno aceita restauracao para zero",
        set_errno_zero == 0 &&
        errno == 0
    );

    // --------------------------------------------------------
    // 05 - _get_doserrno / _set_doserrno
    // --------------------------------------------------------

    const int set_doserrno_result =
        compat_set_doserrno(1234UL);

    t.check(
        "_set_doserrno compativel aceita valor valido",
        set_doserrno_result == 0 &&
        g_compat_doserrno == 1234UL
    );

    unsigned long retrieved_doserrno = 0;

    const int get_doserrno_result =
        compat_get_doserrno(&retrieved_doserrno);

    t.check(
        "_get_doserrno compativel recupera valor",
        get_doserrno_result == 0 &&
        retrieved_doserrno == 1234UL
    );

    const int get_doserrno_null =
        compat_get_doserrno(nullptr);

    t.check(
        "_get_doserrno rejeita ponteiro nulo",
        get_doserrno_null == EINVAL
    );

    const int set_doserrno_max =
        compat_set_doserrno(DOSERRNO_MAX_VALUE);

    t.check(
        "_set_doserrno aceita limite de 32 bits",
        set_doserrno_max == 0 &&
        g_compat_doserrno == DOSERRNO_MAX_VALUE
    );

    const int set_doserrno_overflow =
        compat_set_doserrno(
            DOSERRNO_MAX_VALUE + 1UL
        );

    t.check(
        "_set_doserrno rejeita overflow",
        set_doserrno_overflow == ERANGE &&
        g_compat_doserrno == DOSERRNO_MAX_VALUE
    );

    const int set_doserrno_null_state =
        compat_set_doserrno(0UL);

    t.check(
        "_set_doserrno aceita limpeza do estado",
        set_doserrno_null_state == 0 &&
        g_compat_doserrno == 0UL
    );

    // --------------------------------------------------------
    // 06 - perror
    // --------------------------------------------------------

    const bool perror_ok =
        test_perror_capture();

    t.check(
        "perror escreve mensagem no stderr",
        perror_ok
    );

    // --------------------------------------------------------
    // 07 - isolamento entre threads
    // --------------------------------------------------------

    constexpr int THREAD_COUNT = 4;
    constexpr int THREAD_ITERATIONS = 1000;

    std::atomic<int> errno_thread_failures{0};
    std::atomic<int> doserrno_thread_failures{0};

    const int main_errno_before_threads = errno;

    const unsigned long main_doserrno_before_threads =
        g_compat_doserrno;

    std::vector<std::thread> workers;

    bool thread_creation_ok = true;
    bool thread_join_ok = true;

    try {
        workers.reserve(THREAD_COUNT);

        for (int thread_index = 0;
             thread_index < THREAD_COUNT;
             ++thread_index) {

            workers.emplace_back(
                [thread_index,
                 &errno_thread_failures,
                 &doserrno_thread_failures]() {

                    const int expected_errno =
                        1000 + thread_index;

                    const unsigned long expected_doserrno =
                        2000UL +
                        static_cast<unsigned long>(
                            thread_index
                        );

                    for (int iteration = 0;
                         iteration < THREAD_ITERATIONS;
                         ++iteration) {

                        errno = expected_errno;

                        g_compat_doserrno =
                            expected_doserrno;

                        if (errno != expected_errno) {
                            errno_thread_failures.fetch_add(
                                1,
                                std::memory_order_relaxed
                            );
                        }

                        if (g_compat_doserrno !=
                            expected_doserrno) {

                            doserrno_thread_failures.fetch_add(
                                1,
                                std::memory_order_relaxed
                            );
                        }
                    }
                }
            );
        }
    } catch (...) {
        thread_creation_ok = false;
    }

    // Sempre aguarda as threads que conseguiram ser criadas.

    for (std::thread& worker : workers) {
        if (worker.joinable()) {
            try {
                worker.join();
            } catch (...) {
                thread_join_ok = false;

                if (worker.joinable()) {
                    try {
                        worker.detach();
                    } catch (...) {
                        thread_join_ok = false;
                    }
                }
            }
        }
    }

    const bool all_threads_created =
        thread_creation_ok &&
        workers.size() == THREAD_COUNT;

    const bool all_threads_joined =
        thread_join_ok;

    t.check(
        "criacao das quatro threads concluida",
        all_threads_created
    );

    t.check(
        "threads finalizadas corretamente",
        all_threads_joined
    );

    t.check(
        "errno permanece isolado entre threads",
        all_threads_created &&
        all_threads_joined &&
        errno_thread_failures.load(
            std::memory_order_relaxed
        ) == 0
    );

    t.check(
        "doserrno compativel permanece isolado entre threads",
        all_threads_created &&
        all_threads_joined &&
        doserrno_thread_failures.load(
            std::memory_order_relaxed
        ) == 0
    );

    t.check(
        "estado principal permanece isolado das threads",
        errno == main_errno_before_threads &&
        g_compat_doserrno ==
            main_doserrno_before_threads
    );

    // --------------------------------------------------------
    // 08 - estabilidade e repeticao
    // --------------------------------------------------------

    bool stability_ok = true;

    for (int i = 0; i < 500; ++i) {
        char repeated_buffer[128] = {};

        if (compat_strerror_s(
                repeated_buffer,
                sizeof(repeated_buffer),
                EINVAL
            ) != 0 ||
            repeated_buffer[0] == '\0' ||
            std::strnlen(
                repeated_buffer,
                sizeof(repeated_buffer)
            ) >= sizeof(repeated_buffer)) {

            stability_ok = false;
            break;
        }

        const int value = 3000 + i;

        if (compat_set_errno(value) != 0 ||
            errno != value) {

            stability_ok = false;
            break;
        }

        int read_value = -1;

        if (compat_get_errno(&read_value) != 0 ||
            read_value != value) {

            stability_ok = false;
            break;
        }
    }

    t.check(
        "500 ciclos de estabilidade sem falhas",
        stability_ok
    );

    // --------------------------------------------------------
    // 09 - restauração do estado original
    // --------------------------------------------------------

    errno = original_errno;
    g_compat_doserrno = original_doserrno;

    t.check(
        "estado errno restaurado",
        errno == original_errno
    );

    t.check(
        "estado doserrno restaurado",
        g_compat_doserrno == original_doserrno
    );

    // --------------------------------------------------------
    // RELATÓRIO
    // --------------------------------------------------------

    std::ostringstream report;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES ERROR UCRT\n"
        << "========================================\n\n";

    report
        << "Ambiente: Android NDK / Bionic / ARM64\n"
        << "Runtime exercitado: Bionic / C++ Android\n"
        << "Camada de compatibilidade: PES2019-Native\n"
        << "Microsoft UCRT real: NAO VERIFICADA\n"
        << "IAT do executavel alterada: NAO\n"
        << "Executavel PES 2019 iniciado: NAO\n\n";

    report
        << "Funcoes exercitadas:\n"
        << "errno: SIM\n"
        << "strerror: SIM\n"
        << "strerror_s: ADAPTADOR DE COMPATIBILIDADE\n"
        << "perror: SIM\n"
        << "_get_errno: WRAPPER DE COMPATIBILIDADE\n"
        << "_set_errno: WRAPPER DE COMPATIBILIDADE\n"
        << "_get_doserrno: WRAPPER DE COMPATIBILIDADE\n"
        << "_set_doserrno: WRAPPER DE COMPATIBILIDADE\n\n";

    report
        << "Microtestes executados: "
        << t.executed << '\n';

    report
        << "Microtestes aprovados: "
        << t.passed << '/'
        << t.executed << '\n';

    report
        << "Aprovadas: "
        << t.passed << '\n';

    report
        << "Falhas: "
        << t.failed << "\n\n";

    report << t.details.str() << '\n';

    report
        << "Microsoft UCRT real: NAO VERIFICADA\n";

    report
        << "RESULTADO: "
        << (t.failed == 0 ? "APROVADO" : "REPROVADO")
        << '\n';

    return report.str();
}

} // namespace

// ============================================================
// JNI
// ============================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtErrorFunctionsReport(
    JNIEnv* env,
    jobject /* thiz */
) {
    try {
        const std::string report =
            runErrorTests();

        return env->NewStringUTF(
            report.c_str()
        );

    } catch (...) {
        const char* error =
            "PES 2019 NATIVE\n"
            "TESTE DAS FUNCOES ERROR UCRT\n"
            "Falha interna inesperada no executor de testes.\n"
            "Microsoft UCRT real: NAO VERIFICADA\n"
            "RESULTADO: REPROVADO";

        return env->NewStringUTF(error);
    }
}
