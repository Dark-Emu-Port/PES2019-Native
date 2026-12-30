#include <jni.h>

#include <signal.h>
#include <pthread.h>
#include <errno.h>

#include <mutex>
#include <sstream>
#include <string>

namespace {

// Os handlers fazem somente uma atribuição sig_atomic_t, operação segura
// para uso dentro de um signal handler.
volatile sig_atomic_t g_signal_handler_calls = 0;
volatile sig_atomic_t g_sigaction_handler_calls = 0;
std::mutex g_signal_test_mutex;

void ucrt_signal_test_handler(int) {
    g_signal_handler_calls = g_signal_handler_calls + 1;
}

void posix_sigaction_test_handler(int) {
    g_sigaction_handler_calls = g_sigaction_handler_calls + 1;
}

class SignalHandlerRestore {
public:
    SignalHandlerRestore() = default;
    SignalHandlerRestore(const SignalHandlerRestore&) = delete;
    SignalHandlerRestore& operator=(const SignalHandlerRestore&) = delete;

    ~SignalHandlerRestore() {
        if (signal_installed_) {
            (void)::signal(signal_number_, previous_signal_handler_);
        }
        if (sigaction_installed_) {
            (void)::sigaction(sigaction_number_, &previous_sigaction_, nullptr);
        }
        if (pthread_mask_saved_) {
            (void)::pthread_sigmask(SIG_SETMASK, &previous_pthread_mask_, nullptr);
        }
        if (process_mask_saved_) {
            (void)::sigprocmask(SIG_SETMASK, &previous_process_mask_, nullptr);
        }
    }

    void saveSignal(int number, void (*previous)(int)) {
        signal_number_ = number;
        previous_signal_handler_ = previous;
        signal_installed_ = true;
    }

    void saveSigaction(int number, const struct sigaction& previous) {
        sigaction_number_ = number;
        previous_sigaction_ = previous;
        sigaction_installed_ = true;
    }

    void savePthreadMask(const sigset_t& previous) {
        previous_pthread_mask_ = previous;
        pthread_mask_saved_ = true;
    }

    void saveProcessMask(const sigset_t& previous) {
        previous_process_mask_ = previous;
        process_mask_saved_ = true;
    }

private:
    bool signal_installed_ = false;
    int signal_number_ = 0;
    void (*previous_signal_handler_)(int) = SIG_DFL;

    bool sigaction_installed_ = false;
    int sigaction_number_ = 0;
    struct sigaction previous_sigaction_ {};

    bool pthread_mask_saved_ = false;
    sigset_t previous_pthread_mask_ {};

    bool process_mask_saved_ = false;
    sigset_t previous_process_mask_ {};
};

struct TestResults {
    int executed = 0;
    int passed = 0;
    int failed = 0;
    std::ostringstream details;

    void check(const char* name, bool ok) {
        ++executed;
        if (ok) {
            ++passed;
            details << "[OK] " << name << '\n';
        } else {
            ++failed;
            details << "[FALHA] " << name << '\n';
        }
    }
};

std::string runSignalTests() {
    // Serializa o uso dos handlers e das máscaras de sinais neste processo.
    std::lock_guard<std::mutex> lock(g_signal_test_mutex);
    TestResults t;
    SignalHandlerRestore restore;

    // ------------------------------------------------------------
    // API C / UCRT: signal() e raise(). SIGINT nunca é levantado
    // enquanto estiver com o handler padrão instalado.
    // ------------------------------------------------------------
    g_signal_handler_calls = 0;
    errno = 0;
    void (*previous_signal)(int) = ::signal(SIGINT, ucrt_signal_test_handler);
    const bool signal_installed = previous_signal != SIG_ERR;
    if (signal_installed) restore.saveSignal(SIGINT, previous_signal);
    t.check("signal(SIGINT, handler) instala handler", signal_installed);

    const int raise_result = signal_installed ? ::raise(SIGINT) : -1;
    t.check("raise(SIGINT) retorna zero", signal_installed && raise_result == 0);
    t.check("raise(SIGINT) chama handler instalado", g_signal_handler_calls == 1);

    // A restauração ocorre pelo guard no fim da função. Consultar signal()
    // para obter o handler atual não é portável, portanto verificamos a
    // reinstalação explícita do handler anterior ao final do escopo abaixo.
    t.check("signal handler executado uma única vez", g_signal_handler_calls == 1);

    // ------------------------------------------------------------
    // POSIX/Bionic: sigset_t e operações de conjuntos.
    // ------------------------------------------------------------
    sigset_t set;
    t.check("sigemptyset inicializa conjunto vazio", ::sigemptyset(&set) == 0);
    t.check("sigismember confirma conjunto inicialmente vazio",
            ::sigismember(&set, SIGUSR1) == 0);
    t.check("sigaddset adiciona SIGUSR1", ::sigaddset(&set, SIGUSR1) == 0);
    t.check("sigismember confirma SIGUSR1 presente",
            ::sigismember(&set, SIGUSR1) == 1);
    t.check("sigdelset remove SIGUSR1", ::sigdelset(&set, SIGUSR1) == 0);
    t.check("sigismember confirma SIGUSR1 removido",
            ::sigismember(&set, SIGUSR1) == 0);
    t.check("sigfillset preenche conjunto", ::sigfillset(&set) == 0);
    t.check("sigismember confirma SIGTERM no conjunto cheio",
            ::sigismember(&set, SIGTERM) == 1);

    errno = 0;
    const int invalid_member = ::sigismember(&set, 0);
    t.check("sigismember rejeita numero de sinal invalido",
            invalid_member == -1 && errno == EINVAL);
    errno = 0;
    const int invalid_add = ::sigaddset(&set, 0);
    t.check("sigaddset rejeita numero de sinal invalido",
            invalid_add == -1 && errno == EINVAL);
    errno = 0;
    const int invalid_delete = ::sigdelset(&set, 0);
    t.check("sigdelset rejeita numero de sinal invalido",
            invalid_delete == -1 && errno == EINVAL);

    // ------------------------------------------------------------
    // POSIX/Bionic: sigaction() com SIGUSR1.
    // O teste bloqueia temporariamente SIGUSR1, verifica se já existe
    // sinal pendente, instala o handler e só então libera o sinal para
    // a thread atual. Isso evita depender da máscara herdada pela thread.
    // ------------------------------------------------------------
    struct sigaction action {};
    struct sigaction previous_action {};
    action.sa_handler = posix_sigaction_test_handler;
    action.sa_flags = 0;
    (void)::sigemptyset(&action.sa_mask);
    g_sigaction_handler_calls = 0;

    sigset_t sigusr1_set;
    sigset_t previous_sigusr1_mask;
    sigset_t delivery_mask;
    sigset_t pending_before_action;

    const bool sigusr1_set_ready =
        ::sigemptyset(&sigusr1_set) == 0 &&
        ::sigaddset(&sigusr1_set, SIGUSR1) == 0;

    const int block_sigusr1_result = sigusr1_set_ready
        ? ::pthread_sigmask(
              SIG_BLOCK,
              &sigusr1_set,
              &previous_sigusr1_mask)
        : EINVAL;
    const bool sigusr1_temporarily_blocked =
        block_sigusr1_result == 0;

    const bool pending_query_ok =
        sigusr1_temporarily_blocked &&
        ::sigpending(&pending_before_action) == 0;
    const bool sigusr1_was_already_pending =
        pending_query_ok &&
        ::sigismember(&pending_before_action, SIGUSR1) == 1;

    const bool action_installed =
        sigusr1_temporarily_blocked &&
        pending_query_ok &&
        !sigusr1_was_already_pending &&
        ::sigaction(SIGUSR1, &action, &previous_action) == 0;

    if (action_installed) {
        restore.saveSigaction(SIGUSR1, previous_action);
    }
    t.check("sigaction instala handler temporario", action_installed);

    // Copia a máscara original e remove somente SIGUSR1. Os demais sinais
    // permanecem exatamente como estavam antes do teste.
    bool delivery_mask_ready = false;
    if (action_installed) {
        delivery_mask = previous_sigusr1_mask;
        delivery_mask_ready = ::sigdelset(&delivery_mask, SIGUSR1) == 0;
    }

    const int delivery_mask_result = delivery_mask_ready
        ? ::pthread_sigmask(SIG_SETMASK, &delivery_mask, nullptr)
        : EINVAL;

    const bool sigusr1_ready_for_raise =
        action_installed && delivery_mask_result == 0;

    const int sigaction_raise_result =
        sigusr1_ready_for_raise ? ::raise(SIGUSR1) : -1;

    t.check("raise(SIGUSR1) retorna zero com sigaction",
            sigusr1_ready_for_raise && sigaction_raise_result == 0);

    t.check("sigaction handler recebe SIGUSR1",
            sigusr1_ready_for_raise &&
            sigaction_raise_result == 0 &&
            g_sigaction_handler_calls == 1);

    // Restaura a máscara original da thread mesmo quando a instalação ou
    // a entrega do sinal falha. O guard também mantém a restauração geral.
    if (sigusr1_temporarily_blocked) {
        (void)::pthread_sigmask(
            SIG_SETMASK,
            &previous_sigusr1_mask,
            nullptr);
    }

    // ------------------------------------------------------------
    // POSIX/Bionic: sigprocmask e sigpending. Bloqueamos SIGUSR2, mas
    // não o levantamos; assim não deixamos sinal pendente no processo.
    // ------------------------------------------------------------
    sigset_t block_set;
    sigset_t previous_process_mask;
    (void)::sigemptyset(&block_set);
    (void)::sigaddset(&block_set, SIGUSR2);
    const int process_mask_result =
        ::sigprocmask(SIG_BLOCK, &block_set, &previous_process_mask);
    const bool process_mask_ok = process_mask_result == 0;
    if (process_mask_ok) restore.saveProcessMask(previous_process_mask);
    t.check("sigprocmask bloqueia SIGUSR2", process_mask_ok);

    sigset_t pending_set;
    const bool pending_ok = ::sigpending(&pending_set) == 0;
    t.check("sigpending consulta sinais pendentes", pending_ok);
    t.check("SIGUSR2 nao fica pendente sem ser gerado",
            pending_ok && ::sigismember(&pending_set, SIGUSR2) == 0);

    sigset_t current_process_mask;
    const bool current_mask_read =
        ::sigprocmask(SIG_SETMASK, nullptr, &current_process_mask) == 0;
    t.check("sigprocmask consulta mascara atual", current_mask_read);
    t.check("mascara atual contem SIGUSR2 bloqueado",
            current_mask_read &&
            ::sigismember(&current_process_mask, SIGUSR2) == 1);

    // ------------------------------------------------------------
    // POSIX/Bionic: pthread_sigmask no thread atual, restaurando a
    // máscara anterior antes de sair.
    // ------------------------------------------------------------
    sigset_t thread_set;
    sigset_t previous_thread_mask;
    (void)::sigemptyset(&thread_set);
    (void)::sigaddset(&thread_set, SIGUSR1);
    const int thread_mask_result =
        ::pthread_sigmask(SIG_BLOCK, &thread_set, &previous_thread_mask);
    const bool thread_mask_ok = thread_mask_result == 0;
    if (thread_mask_ok) restore.savePthreadMask(previous_thread_mask);
    t.check("pthread_sigmask bloqueia SIGUSR1 no thread atual", thread_mask_ok);

    sigset_t current_thread_mask;
    const int thread_read_result =
        ::pthread_sigmask(SIG_SETMASK, nullptr, &current_thread_mask);
    t.check("pthread_sigmask consulta mascara do thread",
            thread_read_result == 0);
    t.check("mascara do thread contem SIGUSR1 bloqueado",
            thread_read_result == 0 &&
            ::sigismember(&current_thread_mask, SIGUSR1) == 1);

    // Restauração explícita antecipada para poder testar a operação de
    // desbloqueio e evitar que o restante do código herde a máscara alterada.
    if (thread_mask_ok) {
        const int thread_restore_result =
            ::pthread_sigmask(SIG_SETMASK, &previous_thread_mask, nullptr);
        t.check("pthread_sigmask restaura mascara anterior",
                thread_restore_result == 0);
    } else {
        t.check("pthread_sigmask restaura mascara anterior", false);
    }

    if (process_mask_ok) {
        const int process_restore_result =
            ::sigprocmask(SIG_SETMASK, &previous_process_mask, nullptr);
        t.check("sigprocmask restaura mascara anterior",
                process_restore_result == 0);
    } else {
        t.check("sigprocmask restaura mascara anterior", false);
    }

    // Restaura handlers antes de encerrar o relatório. O guard continua
    // como proteção adicional em caso de retorno excepcional.
    if (action_installed) {
        const bool restored =
            ::sigaction(SIGUSR1, &previous_action, nullptr) == 0;
        t.check("sigaction restaura handler anterior", restored);
    } else {
        t.check("sigaction restaura handler anterior", false);
    }

    // O handler signal(SIGINT) será restaurado pelo guard ao sair. Os testes
    // não disparam SIGINT novamente após a instalação.

    std::ostringstream report;
    report << "PES 2019 NATIVE\n";
    report << "TESTE DAS FUNCOES SIGNAL UCRT\n\n";
    report << "Ambiente: Android NDK / Bionic / ARM64\n";
    report << "API C compatibilidade UCRT exercitada: signal, raise\n";
    report << "Recursos POSIX/Bionic exercitados: sigaction, sigemptyset, "
              "sigfillset, sigaddset, sigdelset, sigismember, sigprocmask, "
              "sigpending, pthread_sigmask\n";
    report << "Sinais fatais: NAO executados\n";
    report << "Microsoft UCRT real: NAO verificada\n";
    report << "IAT: NAO alterada\n\n";
    report << "Microtestes executados: " << t.executed << '\n';
    report << "Microtestes aprovados: " << t.passed << '/' << t.executed << '\n';
    report << "Aprovadas: " << t.passed << '\n';
    report << "Falhas: " << t.failed << "\n\n";
    report << t.details.str() << '\n';
    report << "RESULTADO: " << (t.failed == 0 ? "APROVADO" : "REPROVADO") << '\n';
    return report.str();
}

} // namespace

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtSignalFunctionsReport(
    JNIEnv* env,
    jobject /* thiz */) {
    try {
        const std::string report = runSignalTests();
        return env->NewStringUTF(report.c_str());
    } catch (...) {
        const char* error =
            "PES 2019 NATIVE\nTESTE DAS FUNCOES SIGNAL UCRT\n"
            "Falha interna inesperada no executor de testes.\n"
            "RESULTADO: REPROVADO";
        return env->NewStringUTF(error);
    }
}
