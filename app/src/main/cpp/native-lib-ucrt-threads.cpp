#include <jni.h>

#include <atomic>
#include <cstdint>
#include <mutex>
#include <sstream>
#include <string>
#include <thread>
#include <vector>

// ==================================================
// PES 2019 NATIVE
// TESTE DE THREADS UCRT
//
// Implementacao de teste baseada em C++17.
//
// IMPORTANTE:
// std::thread nao implementa diretamente
// _beginthread ou _beginthreadex da Microsoft UCRT.
//
// O teste verifica recursos equivalentes de
// gerenciamento de threads no Android.
// ==================================================

namespace {

std::mutex testMutex;

// ==================================================
// RESULTADOS
// ==================================================

struct ThreadTestResult {

    std::string name;

    bool approved = false;

    std::string detail;
};

// ==================================================
// TESTE DE CRIACAO E EXECUCAO
// ==================================================

ThreadTestResult testThreadCreation() {

    std::atomic<int> executions{0};

    try {

        std::thread worker([&executions]() {

            executions.fetch_add(
                1,
                std::memory_order_relaxed
            );

        });

        worker.join();

        const bool approved =
            executions.load(
                std::memory_order_relaxed
            ) == 1;

        return {
            "Criacao e execucao de thread",
            approved,
            approved
                ? "OK"
                : "Numero inesperado de execucoes"
        };

    } catch (...) {

        return {
            "Criacao e execucao de thread",
            false,
            "Falha ao criar ou executar thread"
        };
    }
}

// ==================================================
// TESTE DE SINCRONIZACAO
// ==================================================

ThreadTestResult testThreadSynchronization() {

    std::mutex mutex;

    int counter = 0;

    constexpr int threadCount = 4;
    constexpr int iterations = 1000;

    std::vector<std::thread> workers;

    try {

        for (int i = 0; i < threadCount; ++i) {

            workers.emplace_back([&]() {

                for (int j = 0; j < iterations; ++j) {

                    std::lock_guard<std::mutex> lock(
                        mutex
                    );

                    ++counter;
                }
            });
        }

        for (auto& worker : workers) {

            if (worker.joinable()) {
                worker.join();
            }
        }

        const int expected =
            threadCount * iterations;

        const bool approved =
            counter == expected;

        return {
            "Sincronizacao com mutex",
            approved,
            approved
                ? "OK"
                : "Contador diferente do esperado"
        };

    } catch (...) {

        // Garante que threads criadas sejam encerradas
        // antes da destruicao dos objetos capturados.

        for (auto& worker : workers) {

            if (worker.joinable()) {

                worker.join();
            }
        }

        return {
            "Sincronizacao com mutex",
            false,
            "Falha durante sincronizacao"
        };
    }
}

// ==================================================
// TESTE DE ATOMIC
// ==================================================

ThreadTestResult testAtomicOperations() {

    std::atomic<int> counter{0};

    constexpr int threadCount = 4;
    constexpr int iterations = 1000;

    std::vector<std::thread> workers;

    try {

        for (int i = 0; i < threadCount; ++i) {

            workers.emplace_back([&counter]() {

                for (int j = 0; j < iterations; ++j) {

                    counter.fetch_add(
                        1,
                        std::memory_order_relaxed
                    );
                }
            });
        }

        for (auto& worker : workers) {

            if (worker.joinable()) {
                worker.join();
            }
        }

        const int expected =
            threadCount * iterations;

        const bool approved =
            counter.load(
                std::memory_order_relaxed
            ) == expected;

        return {
            "Operacoes atomicas",
            approved,
            approved
                ? "OK"
                : "Contador atomico incorreto"
        };

    } catch (...) {

        for (auto& worker : workers) {

            if (worker.joinable()) {
                worker.join();
            }
        }

        return {
            "Operacoes atomicas",
            false,
            "Falha nas operacoes atomicas"
        };
    }
}

// ==================================================
// TESTE DE ENCERRAMENTO CONTROLADO
// ==================================================

ThreadTestResult testThreadTermination() {

    std::atomic<bool> started{false};
    std::atomic<bool> stopRequested{false};
    std::atomic<bool> finished{false};

    try {

        std::thread worker([&]() {

            started.store(
                true,
                std::memory_order_release
            );

            while (
                !stopRequested.load(
                    std::memory_order_acquire
                )
            ) {

                std::this_thread::yield();
            }

            finished.store(
                true,
                std::memory_order_release
            );
        });

        // Aguarda a thread iniciar.
        while (
            !started.load(
                std::memory_order_acquire
            )
        ) {

            std::this_thread::yield();
        }

        // Solicita encerramento cooperativo.
        stopRequested.store(
            true,
            std::memory_order_release
        );

        // Aguarda encerramento.
        worker.join();

        const bool approved =
            finished.load(
                std::memory_order_acquire
            );

        return {
            "Encerramento controlado de thread",
            approved,
            approved
                ? "OK"
                : "Thread nao confirmou encerramento"
        };

    } catch (...) {

        return {
            "Encerramento controlado de thread",
            false,
            "Falha no encerramento controlado"
        };
    }
}

// ==================================================
// EXECUCAO DOS TESTES
// ==================================================

std::string runThreadTests() {

    std::lock_guard<std::mutex> lock(testMutex);

    std::vector<ThreadTestResult> results;

    results.push_back(
        testThreadCreation()
    );

    results.push_back(
        testThreadSynchronization()
    );

    results.push_back(
        testAtomicOperations()
    );

    results.push_back(
        testThreadTermination()
    );

    int approved = 0;
    int failed = 0;

    std::ostringstream report;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES DE THREADS UCRT\n"
        << "========================================\n";

    for (const auto& result : results) {

        report
            << result.name
            << ": "
            << (result.approved ? "OK" : "FALHOU")
            << "\n";

        if (result.approved) {
            ++approved;
        } else {
            ++failed;
        }
    }

    report
        << "\n"
        << "Funcoes equivalentes verificadas: "
        << results.size()
        << "\n"

        << "Aprovadas: "
        << approved
        << "\n"

        << "Falhas: "
        << failed
        << "\n"

        << "========================================\n"

        << "RESULTADO: "
        << (
            failed == 0
                ? "APROVADO"
                : "REPROVADO"
        )
        << "\n"

        << "\n"
        << "Biblioteca utilizada: Android C++ Runtime\n"

        << "Implementacao: C++17 std::thread\n"

        << "Mutex: std::mutex\n"

        << "Atomic: std::atomic\n"

        << "\n"
        << "Microsoft UCRT substituida: NAO\n"

        << "IAT do executavel alterada: NAO\n"

        << "Executavel PES 2019 executado: NAO\n";

    return report.str();
}

} // namespace

// ==================================================
// JNI
// ==================================================

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtThreadsFunctionsReport(
    JNIEnv* env,
    jobject /* thiz */
) {

    const std::string report =
        runThreadTests();

    return env->NewStringUTF(
        report.c_str()
    );
}
