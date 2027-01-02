#include <jni.h>

#include "PeLoader.h"
#include "WindowsMemoryCompat.h"
#include "X64Decoder.h"
#include "Arm64Translator.h"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstring>
#include <functional>
#include <limits>
#include <mutex>
#include <sstream>
#include <string>
#include <thread>
#include <vector>
#include <exception>
#include <unistd.h>

// The suite exercises the same JNI entry points used by NativeRuntime.
// These functions do not dereference JNIEnv; nullptr is safe for these calls.
extern "C" JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeAllocate(JNIEnv*, jobject, jlong);
extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeFree(JNIEnv*, jobject, jlong);
extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeFillMemoryPattern(
    JNIEnv*, jobject, jlong, jlong, jint);
extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeVerifyMemoryPattern(
    JNIEnv*, jobject, jlong, jlong, jint);
extern "C" JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetAllocatedBytes(JNIEnv*, jobject);
extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetAllocationCount(JNIEnv*, jobject);

extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeCreateThread(JNIEnv*, jobject);
extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeStopThread(JNIEnv*, jobject, jint);
extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeStopAllThreads(JNIEnv*, jobject);
extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeIsThreadRunning(JNIEnv*, jobject, jint);
extern "C" JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetThreadIterations(JNIEnv*, jobject, jint);
extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetThreadCount(JNIEnv*, jobject);
extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeRequestSumTaskWithLimit(
    JNIEnv*, jobject, jint, jlong);
extern "C" JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetSumTaskResult(JNIEnv*, jobject, jint);
extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeEnqueueSumTask(JNIEnv*, jobject, jlong);
extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetTaskState(JNIEnv*, jobject, jint);
extern "C" JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetTaskResult(JNIEnv*, jobject, jint);
extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetTaskCount(JNIEnv*, jobject);
extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetPendingTaskCount(JNIEnv*, jobject);
extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeClearFinishedTasks(JNIEnv*, jobject);
extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativePauseTask(JNIEnv*, jobject, jint);
extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeResumeTask(JNIEnv*, jobject, jint);

namespace {

constexpr jint TASK_PENDING = 0;
constexpr jint TASK_RUNNING = 1;
constexpr jint TASK_COMPLETED = 2;
constexpr jint TASK_CANCELLED = 3;
constexpr jint TASK_PAUSED = 4;
constexpr jint MAX_NATIVE_THREADS_TEST = 8;
constexpr jint MAX_TASKS_TEST = 256;
constexpr jlong MAX_SUM_LIMIT_TEST = 100000000LL;
constexpr jlong MAX_BLOCK_SIZE_TEST = 64LL * 1024LL * 1024LL;
constexpr jint MAX_ALLOCATIONS_TEST = 4096;

class TestReport {
public:
    void check(const std::string& name, bool ok) {
        ++total_;
        if (ok) ++passed_; else ++failed_;
        stream_ << (ok ? "[APROVADO] " : "[REPROVADO] ") << name << '\n';
    }

    void skip(const std::string& name, const std::string& reason) {
        ++skipped_;
        stream_ << "[INCONCLUSIVO] " << name << " - " << reason << '\n';
    }

    void section(const char* name) {
        stream_ << "\n" << name << "\n";
        stream_ << "----------------------------------------\n";
    }

    std::string finish() const {
        std::ostringstream out;
        out << "PES 2019 NATIVE\n";
        out << "BATERIA DE MICROTESTES NATIVOS\n";
        out << "========================================\n";
        out << stream_.str() << '\n';
        out << "Microtestes executados: " << total_ << '\n';
        out << "Aprovados: " << passed_ << '\n';
        out << "Reprovados: " << failed_ << '\n';
        out << "Inconclusivos/ignorados: " << skipped_ << '\n';
        const char* status = failed_ ? "REPROVADO" :
                             skipped_ ? "INCONCLUSIVO" : "APROVADO";
        out << "RESULTADO: " << status << '\n';
        out << "Execucao do PES 2019: NAO\n";
        out << "UCRT Microsoft: NAO VALIDADA POR ESTA BATERIA\n";
        return out.str();
    }

private:
    std::ostringstream stream_;
    int total_ = 0;
    int passed_ = 0;
    int failed_ = 0;
    int skipped_ = 0;
};

bool waitFor(const std::function<bool()>& predicate,
             std::chrono::milliseconds timeout) {
    const auto deadline = std::chrono::steady_clock::now() + timeout;
    while (std::chrono::steady_clock::now() < deadline) {
        if (predicate()) return true;
        std::this_thread::sleep_for(std::chrono::milliseconds(1));
    }
    return predicate();
}

jlong nativeBytes() {
    return Java_com_pesnative_NativeRuntime_nativeGetAllocatedBytes(nullptr, nullptr);
}
jint nativeAllocationCount() {
    return Java_com_pesnative_NativeRuntime_nativeGetAllocationCount(nullptr, nullptr);
}
jlong nativeAllocate(jlong size) {
    return Java_com_pesnative_NativeRuntime_nativeAllocate(nullptr, nullptr, size);
}
bool nativeFree(jlong address) {
    return Java_com_pesnative_NativeRuntime_nativeFree(nullptr, nullptr, address) == JNI_TRUE;
}
bool nativeFill(jlong address, jlong size, jint seed) {
    return Java_com_pesnative_NativeRuntime_nativeFillMemoryPattern(
        nullptr, nullptr, address, size, seed) == JNI_TRUE;
}
bool nativeVerify(jlong address, jlong size, jint seed) {
    return Java_com_pesnative_NativeRuntime_nativeVerifyMemoryPattern(
        nullptr, nullptr, address, size, seed) == JNI_TRUE;
}
jint createWorker() {
    return Java_com_pesnative_NativeRuntime_nativeCreateThread(nullptr, nullptr);
}
bool stopWorker(jint id) {
    return Java_com_pesnative_NativeRuntime_nativeStopThread(nullptr, nullptr, id) == JNI_TRUE;
}
bool stopAllWorkers() {
    return Java_com_pesnative_NativeRuntime_nativeStopAllThreads(nullptr, nullptr) == JNI_TRUE;
}
jint workerCount() {
    return Java_com_pesnative_NativeRuntime_nativeGetThreadCount(nullptr, nullptr);
}
jint enqueueTask(jlong limit) {
    return Java_com_pesnative_NativeRuntime_nativeEnqueueSumTask(nullptr, nullptr, limit);
}
jint taskState(jint id) {
    return Java_com_pesnative_NativeRuntime_nativeGetTaskState(nullptr, nullptr, id);
}
jlong taskResult(jint id) {
    return Java_com_pesnative_NativeRuntime_nativeGetTaskResult(nullptr, nullptr, id);
}
jint taskCount() {
    return Java_com_pesnative_NativeRuntime_nativeGetTaskCount(nullptr, nullptr);
}
jint pendingTaskCount() {
    return Java_com_pesnative_NativeRuntime_nativeGetPendingTaskCount(nullptr, nullptr);
}
jint clearFinishedTasks() {
    return Java_com_pesnative_NativeRuntime_nativeClearFinishedTasks(nullptr, nullptr);
}

void runMemoryMicrotests(TestReport& report) {
    report.section("MEMORIA NATIVA / ALOCADOR");
    const jint baselineCount = nativeAllocationCount();
    const jlong baselineBytes = nativeBytes();

    report.check("malloc rejeita tamanho zero", nativeAllocate(0) == 0);
    report.check("malloc rejeita tamanho negativo", nativeAllocate(-1) == 0);
    report.check("malloc rejeita bloco acima de 64 MiB",
                 nativeAllocate(MAX_BLOCK_SIZE_TEST + 1) == 0);

    const jlong block = nativeAllocate(128);
    report.check("alocacao de 128 bytes", block != 0);
    if (block != 0) {
        report.check("preenchimento de padrao", nativeFill(block, 128, 0x1357));
        report.check("verificacao do padrao", nativeVerify(block, 128, 0x1357));
        report.check("verificacao rejeita tamanho maior que o bloco",
                     !nativeVerify(block, 129, 0x1357));
        report.check("preenchimento rejeita tamanho maior que o bloco",
                     !nativeFill(block, 129, 0x1357));
        report.check("liberacao valida", nativeFree(block));
        report.check("dupla liberacao rejeitada", !nativeFree(block));
    } else {
        report.skip("microtestes de padrao e liberacao", "alocacao inicial indisponivel");
    }
    report.check("liberacao de endereco invalido rejeitada", !nativeFree(1));
    report.check("padrao rejeita endereco invalido", !nativeVerify(1, 1, 0));

    const jlong remainingSlots = std::max<jlong>(0, MAX_ALLOCATIONS_TEST - baselineCount);
    const jlong totalLimit = 128LL * 1024LL * 1024LL;
    if (baselineCount >= MAX_ALLOCATIONS_TEST ||
        baselineBytes > totalLimit - remainingSlots) {
        report.skip("limite de 4096 alocacoes", "runtime ja utiliza recursos que impedem testar o limite sem interferencia");
    } else {
        std::vector<jlong> addresses;
        addresses.reserve(static_cast<std::size_t>(MAX_ALLOCATIONS_TEST - baselineCount));
        bool reachedCapacity = true;
        while (nativeAllocationCount() < MAX_ALLOCATIONS_TEST) {
            const jlong address = nativeAllocate(1);
            if (address == 0) {
                reachedCapacity = false;
                break;
            }
            addresses.push_back(address);
        }
        const bool capRejectsNext = nativeAllocationCount() == MAX_ALLOCATIONS_TEST &&
                                    nativeAllocate(1) == 0;
        for (jlong address : addresses) nativeFree(address);
        report.check("limite maximo de 4096 alocacoes", reachedCapacity && capRejectsNext);
        report.check("contagem de alocacoes restaurada", nativeAllocationCount() == baselineCount);
        report.check("bytes alocados restaurados", nativeBytes() == baselineBytes);
    }
}

void runWorkerAndQueueMicrotests(TestReport& report) {
    report.section("WORKERS, SOMAS E FILA DE TAREFAS");
    if (workerCount() != 0 || taskCount() != 0) {
        report.skip("bateria de workers e fila", "runtime ja possui workers ou tarefas; nenhum estado foi alterado");
        return;
    }

    struct CleanupGuard {
        ~CleanupGuard() {
            stopAllWorkers();
            clearFinishedTasks();
        }
    } cleanupGuard;

    report.check("fila rejeita tarefa sem worker", enqueueTask(100) == -1);
    report.check("fila rejeita limite zero", enqueueTask(0) == -1);
    report.check("fila rejeita limite acima do maximo",
                 enqueueTask(MAX_SUM_LIMIT_TEST + 1) == -1);

    std::vector<jint> ids(12, -1);
    std::vector<std::thread> creators;
    std::atomic<int> creatorFailures{0};
    try {
        for (std::size_t i = 0; i < ids.size(); ++i) {
            creators.emplace_back([&, i] { ids[i] = createWorker(); });
        }
    } catch (...) {
        ++creatorFailures;
    }
    for (auto& thread : creators) if (thread.joinable()) thread.join();

    const int created = static_cast<int>(std::count_if(
        ids.begin(), ids.end(), [](jint id) { return id > 0; }));
    report.check("limite concorrente de oito workers", created == MAX_NATIVE_THREADS_TEST &&
                 workerCount() == MAX_NATIVE_THREADS_TEST && creatorFailures.load() == 0);
    report.check("nono worker rejeitado", createWorker() == -1);

    jint firstWorker = -1;
    for (jint id : ids) if (id > 0) { firstWorker = id; break; }
    if (firstWorker > 0) {
        report.check("worker permanece ativo", 
            Java_com_pesnative_NativeRuntime_nativeIsThreadRunning(nullptr, nullptr, firstWorker) == JNI_TRUE);
        report.check("worker incrementa iteracoes", waitFor([&] {
            return Java_com_pesnative_NativeRuntime_nativeGetThreadIterations(
                nullptr, nullptr, firstWorker) > 0;
        }, std::chrono::seconds(2)));

        const bool firstAccepted =
            Java_com_pesnative_NativeRuntime_nativeRequestSumTaskWithLimit(
                nullptr, nullptr, firstWorker, 10) == JNI_TRUE;
        const bool firstCompleted = firstAccepted && waitFor([&] {
            return Java_com_pesnative_NativeRuntime_nativeGetSumTaskResult(
                nullptr, nullptr, firstWorker) == 55;
        }, std::chrono::seconds(3));
        report.check("primeira soma individual: 1..10 = 55", firstCompleted);

        bool secondAccepted = false;
        if (firstCompleted) {
            secondAccepted = waitFor([&] {
                return Java_com_pesnative_NativeRuntime_nativeRequestSumTaskWithLimit(
                    nullptr, nullptr, firstWorker, 100) == JNI_TRUE;
            }, std::chrono::seconds(2));
        }
        const bool secondCompleted = secondAccepted && waitFor([&] {
            return Java_com_pesnative_NativeRuntime_nativeGetSumTaskResult(
                nullptr, nullptr, firstWorker) == 5050;
        }, std::chrono::seconds(3));
        report.check("worker reutilizavel: segunda soma = 5050", secondCompleted);
    } else {
        report.skip("somas individuais", "nenhum worker foi criado");
    }

    report.check("encerramento de todos os workers", stopAllWorkers() && workerCount() == 0);

    // Task completion and result verification.
    const jint completionWorker = createWorker();
    if (completionWorker > 0) {
        const jint task = enqueueTask(100);
        const bool completed = task > 0 && waitFor([&] {
            return taskState(task) == TASK_COMPLETED;
        }, std::chrono::seconds(5));
        report.check("tarefa conclui e informa resultado", completed && taskResult(task) == 5050);
        report.check("limpeza remove tarefa concluida", clearFinishedTasks() >= 1 && taskCount() == 0);
        stopAllWorkers();
    } else {
        report.skip("conclusao de tarefa", "worker indisponivel");
    }

    // Pause/resume uses a long task so the state transitions can be observed.
    const jint pauseWorker = createWorker();
    if (pauseWorker > 0) {
        const jint task = enqueueTask(MAX_SUM_LIMIT_TEST);
        const bool running = task > 0 && waitFor([&] {
            return taskState(task) == TASK_RUNNING;
        }, std::chrono::seconds(3));
        const bool pauseAccepted = running &&
            Java_com_pesnative_NativeRuntime_nativePauseTask(nullptr, nullptr, task) == JNI_TRUE;
        const bool paused = pauseAccepted && waitFor([&] {
            return taskState(task) == TASK_PAUSED;
        }, std::chrono::seconds(3));
        const bool resumeAccepted = paused &&
            Java_com_pesnative_NativeRuntime_nativeResumeTask(nullptr, nullptr, task) == JNI_TRUE;
        const bool resumed = resumeAccepted && waitFor([&] {
            return taskState(task) == TASK_RUNNING;
        }, std::chrono::seconds(2));
        stopAllWorkers();
        report.check("pausa, estado PAUSED e retomada", running && pauseAccepted && paused && resumeAccepted && resumed);
        report.check("tarefa ativa cancelada ao parar workers",
                     task > 0 && taskState(task) == TASK_CANCELLED);
        clearFinishedTasks();
    } else {
        report.skip("pausa e retomada", "worker indisponivel");
    }

    // Saturate the production queue. The map counts both queued and running tasks.
    const jint saturationWorker = createWorker();
    if (saturationWorker > 0) {
        std::vector<jint> taskIds;
        taskIds.reserve(MAX_TASKS_TEST);
        for (int i = 0; i < MAX_TASKS_TEST; ++i) {
            const jint id = enqueueTask(MAX_SUM_LIMIT_TEST);
            if (id > 0) taskIds.push_back(id);
            else break;
        }
        const bool full = taskIds.size() == static_cast<std::size_t>(MAX_TASKS_TEST) &&
                          taskCount() == MAX_TASKS_TEST;
        const bool overflowRejected = enqueueTask(100) == -1;
        stopAllWorkers();
        const bool noPendingLeft = pendingTaskCount() == 0;
        bool noOrphanedTasks = true;
        for (jint id : taskIds) {
            const jint state = taskState(id);
            if (state == TASK_PENDING || state == TASK_RUNNING || state == TASK_PAUSED) {
                noOrphanedTasks = false;
                break;
            }
        }
        report.check("fila aceita exatamente 256 tarefas", full);
        report.check("tarefa 257 rejeitada", overflowRejected);
        report.check("parada cancela fila pendente sem deixar tarefas orfas",
                     noPendingLeft && noOrphanedTasks);
        clearFinishedTasks();
    } else {
        report.skip("saturacao da fila", "worker indisponivel");
    }

    // Stopping the last worker must cancel all tasks that have not completed.
    const jint lastWorker = createWorker();
    if (lastWorker > 0) {
        const jint a = enqueueTask(MAX_SUM_LIMIT_TEST);
        const jint b = enqueueTask(MAX_SUM_LIMIT_TEST);
        const bool stopped = stopWorker(lastWorker);
        const bool cancelled = a > 0 && b > 0 &&
            taskState(a) == TASK_CANCELLED && taskState(b) == TASK_CANCELLED;
        report.check("parar ultimo worker cancela tarefas restantes", stopped && cancelled);
        report.check("fila vazia apos parar ultimo worker", pendingTaskCount() == 0);
        clearFinishedTasks();
    } else {
        report.skip("cancelamento ao parar ultimo worker", "worker indisponivel");
    }

    // Always leave the runtime clean for the app.
    stopAllWorkers();
    clearFinishedTasks();
    report.check("runtime de workers limpo ao final", workerCount() == 0 && taskCount() == 0);
}

void put16(std::vector<unsigned char>& b, std::size_t p, std::uint16_t v) {
    b[p] = static_cast<unsigned char>(v);
    b[p + 1] = static_cast<unsigned char>(v >> 8);
}
void put32(std::vector<unsigned char>& b, std::size_t p, std::uint32_t v) {
    for (unsigned i = 0; i < 4; ++i) b[p + i] = static_cast<unsigned char>(v >> (8 * i));
}
void put64(std::vector<unsigned char>& b, std::size_t p, std::uint64_t v) {
    for (unsigned i = 0; i < 8; ++i) b[p + i] = static_cast<unsigned char>(v >> (8 * i));
}

std::vector<unsigned char> makeMinimalPe(unsigned sections = 1) {
    std::vector<unsigned char> b(sections == 1 ? 1024 : 1536, 0);
    b[0] = 'M'; b[1] = 'Z';
    put32(b, 0x3c, 0x80);
    const std::size_t pe = 0x80;
    b[pe] = 'P'; b[pe + 1] = 'E';
    put16(b, pe + 4, 0x8664);
    put16(b, pe + 6, static_cast<std::uint16_t>(sections));
    put16(b, pe + 20, 240);
    put16(b, pe + 22, 0x0022);
    const std::size_t opt = pe + 24;
    put16(b, opt, 0x20b);
    put32(b, opt + 16, 0x1000);
    put64(b, opt + 24, 0x140000000ULL);
    put32(b, opt + 32, 0x1000);
    put32(b, opt + 36, 0x200);
    put32(b, opt + 56, 0x2000);
    put32(b, opt + 60, 0x200);
    put16(b, opt + 68, 3);
    put32(b, opt + 108, 16);
    const std::size_t table = opt + 240;
    const unsigned char name[8] = {'.','t','e','x','t',0,0,0};
    std::memcpy(b.data() + table, name, sizeof(name));
    put32(b, table + 8, 16);
    put32(b, table + 12, 0x1000);
    put32(b, table + 16, 0x200);
    put32(b, table + 20, 0x200);
    put32(b, table + 36, 0x60000020);
    if (sections > 1) {
        const std::size_t second = table + 40;
        const unsigned char name2[8] = {'.','d','a','t','a',0,0,0};
        std::memcpy(b.data() + second, name2, sizeof(name2));
        put32(b, second + 8, 16);
        put32(b, second + 12, 0x1000); // Deliberate overlap for the negative test.
        put32(b, second + 16, 0x200);
        put32(b, second + 20, 0x400);
        put32(b, second + 36, 0x40000040);
    }
    return b;
}

void runPeMicrotests(TestReport& report) {
    report.section("PE LOADER - ENTRADAS VALIDAS E MALFORMADAS");
    const auto valid = makeMinimalPe();
    const std::string validReport = testPeLoad(valid.data(), valid.size());
    report.check("PE32+ AMD64 minimo valido aceito",
        validReport.find("Resultado: CABECALHOS E MAPEAMENTO APROVADOS") != std::string::npos);
    report.check("buffer nulo rejeitado", testPeLoad(nullptr, 0).find("REPROVADO") != std::string::npos);

    auto bad = valid; bad[0] = 'X';
    report.check("assinatura DOS invalida rejeitada", testPeLoad(bad.data(), bad.size()).find("REPROVADO") != std::string::npos);
    bad = valid; put32(bad, 0x3c, 0xfffffff0U);
    report.check("offset PE fora do arquivo rejeitado", testPeLoad(bad.data(), bad.size()).find("REPROVADO") != std::string::npos);
    bad = valid; bad[0x80] = 'X';
    report.check("assinatura PE invalida rejeitada", testPeLoad(bad.data(), bad.size()).find("REPROVADO") != std::string::npos);
    bad = valid; put16(bad, 0x84, 0x014c);
    report.check("arquitetura x86 de 32 bits rejeitada", testPeLoad(bad.data(), bad.size()).find("REPROVADO") != std::string::npos);
    bad = valid; put16(bad, 0x98, 0x10b);
    report.check("Optional Header PE32 rejeitado", testPeLoad(bad.data(), bad.size()).find("REPROVADO") != std::string::npos);
    bad = valid; put32(bad, 0x98 + 36, 3);
    report.check("FileAlignment invalido rejeitado", testPeLoad(bad.data(), bad.size()).find("REPROVADO") != std::string::npos);
    bad = valid; put32(bad, 0x80 + 24 + 240 + 20, 0xfffff000U);
    report.check("secao com dados brutos fora do arquivo rejeitada", testPeLoad(bad.data(), bad.size()).find("REPROVADO") != std::string::npos);
    bad = valid; put32(bad, 0x80 + 24 + 240 + 36, 0x40000040U);
    report.check("entry point em secao nao executavel rejeitado", testPeLoad(bad.data(), bad.size()).find("REPROVADO") != std::string::npos);
    bad = makeMinimalPe(2);
    report.check("secoes virtuais sobrepostas rejeitadas", testPeLoad(bad.data(), bad.size()).find("REPROVADO") != std::string::npos);
    bad = valid;
    put32(bad, 0x98 + 112 + 8, 0x3000); // Import directory RVA not covered by a section.
    put32(bad, 0x98 + 112 + 12, 20);
    report.check("diretorio de importacao fora das secoes rejeitado", testPeLoad(bad.data(), bad.size()).find("REPROVADO") != std::string::npos);
    bad = valid; bad.resize(400);
    report.check("arquivo PE truncado rejeitado", testPeLoad(bad.data(), bad.size()).find("REPROVADO") != std::string::npos);
}

void runWindowsMemoryMicrotests(TestReport& report) {
    report.section("WINDOWS MEMORY COMPAT - RESERVA E PAGINAS");
    const long pageValue = sysconf(_SC_PAGESIZE);
    const std::size_t page = pageValue > 0 ? static_cast<std::size_t>(pageValue) : 4096U;
    using namespace peswin;

    report.check("reserva rejeita tamanho zero",
        virtualAlloc(nullptr, 0, MEM_RESERVE, PAGE_READWRITE) == nullptr);
    report.check("reserva rejeita protecao desconhecida",
        virtualAlloc(nullptr, page, MEM_RESERVE, 0xdeadU) == nullptr);
    report.check("COMMIT sem reserva rejeitado",
        virtualAlloc(reinterpret_cast<void*>(page), page, MEM_COMMIT, PAGE_READWRITE) == nullptr);
    report.check("consulta de endereco invalido rejeitada", [&] {
        MemoryBasicInformation info{};
        return !virtualQuery(reinterpret_cast<void*>(1), &info);
    }());

    void* base = virtualAlloc(nullptr, page * 3, MEM_RESERVE, PAGE_READWRITE);
    report.check("MEM_RESERVE de tres paginas", base != nullptr);
    if (!base) return;

    MemoryBasicInformation info{};
    const bool reserveQuery = virtualQuery(base, &info) && info.state == MEM_RESERVE_STATE;
    report.check("VirtualQuery identifica pagina reservada", reserveQuery);
    report.check("COMMIT que ultrapassa a reserva rejeitado",
        virtualAlloc(static_cast<unsigned char*>(base) + page * 2,
                     page * 2, MEM_COMMIT, PAGE_READWRITE) == nullptr);

    void* committed = virtualAlloc(base, page * 3, MEM_COMMIT, PAGE_READWRITE);
    report.check("MEM_COMMIT de tres paginas", committed == base);
    report.check("COMMIT duplicado rejeitado",
        virtualAlloc(base, page, MEM_COMMIT, PAGE_READWRITE) == nullptr);

    if (committed) {
        auto* bytes = static_cast<unsigned char*>(committed);
        bytes[0] = 0x5a; bytes[page] = 0xa5; bytes[page * 2] = 0x3c;
        report.check("leitura e escrita nas tres paginas",
            bytes[0] == 0x5a && bytes[page] == 0xa5 && bytes[page * 2] == 0x3c);

        report.check("DECOMMIT rejeita endereco desalinhado",
            !virtualFree(bytes + 1, page, MEM_DECOMMIT));
        std::uint32_t oldProtection = 0;
        const bool protectedPage = virtualProtect(bytes + page, page, PAGE_READONLY, &oldProtection);
        MemoryBasicInformation middle{};
        const bool queryMiddle = virtualQuery(bytes + page, &middle);
        report.check("VirtualProtect parcial e VirtualQuery", protectedPage &&
            oldProtection == PAGE_READWRITE && queryMiddle &&
            middle.protect == PAGE_READONLY && middle.regionSize == page);

        report.check("VirtualProtect rejeita endereco desalinhado",
            !virtualProtect(bytes + 1, page, PAGE_READWRITE, nullptr));
        report.check("DECOMMIT da pagina central",
            virtualFree(bytes + page, page, MEM_DECOMMIT));
        MemoryBasicInformation decommitted{};
        report.check("VirtualQuery confirma pagina desconfirmada",
            virtualQuery(bytes + page, &decommitted) &&
            decommitted.state == MEM_RESERVE_STATE && decommitted.protect == PAGE_NOACCESS);
        report.check("COMMIT novamente apos DECOMMIT",
            virtualAlloc(bytes + page, page, MEM_COMMIT, PAGE_READWRITE) == bytes + page);
    }

    report.check("MEM_RELEASE da reserva", virtualFree(base, 0, MEM_RELEASE));
    report.check("duplo MEM_RELEASE rejeitado", !virtualFree(base, 0, MEM_RELEASE));
    report.check("MEM_RELEASE rejeita tamanho diferente de zero", [&] {
        void* p = virtualAlloc(nullptr, page, MEM_RESERVE, PAGE_READWRITE);
        if (!p) return false;
        const bool rejected = !virtualFree(p, page, MEM_RELEASE);
        const bool cleaned = virtualFree(p, 0, MEM_RELEASE);
        return rejected && cleaned;
    }());

    void* reserveCommit = virtualAlloc(nullptr, page, MEM_RESERVE | MEM_COMMIT, PAGE_READWRITE);
    const bool reserveCommitOk = reserveCommit != nullptr;
    const bool reserveCommitRelease = reserveCommit && virtualFree(reserveCommit, 0, MEM_RELEASE);
    report.check("MEM_RESERVE | MEM_COMMIT e liberacao", reserveCommitOk && reserveCommitRelease);

    constexpr std::size_t MAX_REGION_TEST = 64u * 1024u * 1024u;
    void* regionA = virtualAlloc(nullptr, MAX_REGION_TEST, MEM_RESERVE, PAGE_READWRITE);
    void* regionB = regionA ? virtualAlloc(nullptr, MAX_REGION_TEST, MEM_RESERVE, PAGE_READWRITE) : nullptr;
    void* regionC = regionB ? virtualAlloc(nullptr, page, MEM_RESERVE, PAGE_READWRITE) : nullptr;
    const bool reachedTotalCap = regionA && regionB && regionC == nullptr;
    if (regionC) virtualFree(regionC, 0, MEM_RELEASE);
    if (regionB) virtualFree(regionB, 0, MEM_RELEASE);
    if (regionA) virtualFree(regionA, 0, MEM_RELEASE);
    if (regionA && regionB) {
        report.check("limite total de reserva de 128 MiB", reachedTotalCap);
    } else {
        report.skip("limite total de reserva de 128 MiB", "reserva de 64 MiB indisponivel no ambiente");
    }
}

void runTranslatorMicrotests(TestReport& report) {
    report.section("DECODER X86-64 E TRADUTOR ARM64 EXPERIMENTAL");
    using namespace pesx64;
    std::string error;
    Instruction instruction;
    const std::uint8_t nop[] = {0x90};
    report.check("NOP decodificado", decode(nop, sizeof(nop), 0, instruction, error) &&
        instruction.op == Op::Nop && instruction.length == 1);

    const std::uint8_t movRax[] = {0x48,0xB8,0x88,0x77,0x66,0x55,0x44,0x33,0x22,0x11};
    report.check("MOV RAX, imm64 little-endian", decode(movRax, sizeof(movRax), 0, instruction, error) &&
        instruction.op == Op::MovImm64 && instruction.reg == 0 &&
        instruction.immediate == 0x1122334455667788ULL && instruction.length == 10);

    const std::uint8_t movR8[] = {0x49,0xB8,1,0,0,0,0,0,0,0};
    report.check("REX.B seleciona R8", decode(movR8, sizeof(movR8), 0, instruction, error) &&
        instruction.op == Op::MovImm64 && instruction.reg == 8 && instruction.immediate == 1);

    const std::uint8_t movR15[] = {0x49,0xBF,0xff,0xff,0xff,0xff,0xff,0xff,0xff,0xff};
    report.check("REX.B seleciona R15 e preserva UINT64_MAX", decode(movR15, sizeof(movR15), 0, instruction, error) &&
        instruction.reg == 15 && instruction.immediate == UINT64_MAX);

    Instruction preserved; preserved.op = Op::MovImm64; preserved.reg = 7;
    preserved.immediate = 123; preserved.length = 9;
    const bool truncatedRejected = !decode(movRax, 5, 0, preserved, error);
    report.check("MOV imm64 truncado rejeitado sem alterar saida",
        truncatedRejected && preserved.op == Op::MovImm64 && preserved.reg == 7 &&
        preserved.immediate == 123 && preserved.length == 9);
    const std::uint8_t rexOnly[] = {0x48};
    report.check("prefixo REX incompleto rejeitado", !decode(rexOnly, sizeof(rexOnly), 0, instruction, error));
    const std::uint8_t noW[] = {0x40,0xB8,1,0,0,0,0,0,0,0};
    report.check("MOV sem REX.W rejeitado", !decode(noW, sizeof(noW), 0, instruction, error));
    const std::uint8_t int3[] = {0xCC};
    report.check("opcode INT3 nao suportado rejeitado", !decode(int3, sizeof(int3), 0, instruction, error));
    report.check("offset igual ao tamanho rejeitado", !decode(nop, sizeof(nop), sizeof(nop), instruction, error));
    report.check("ponteiro nulo rejeitado", !decode(nullptr, 1, 0, instruction, error));

    Translation translated;
    const std::uint8_t block[] = {0x90,0x48,0xB8,1,0,0,0,0,0,0,0};
    const bool translatedOk = translate(block, sizeof(block), translated, error);
    report.check("bloco NOP + MOV traduzido", translatedOk &&
        translated.consumed == sizeof(block) && translated.words.size() == 5 &&
        translated.words[0] == 0xD503201Fu);
    const std::uint8_t unsupported[] = {0x90,0xCC};
    report.check("bloco parcialmente invalido nao deixa traducao parcial",
        !translate(unsupported, sizeof(unsupported), translated, error) &&
        translated.words.empty() && translated.consumed == 0);
    report.check("bloco vazio rejeitado", !translate(nullptr, 0, translated, error) &&
        translated.words.empty() && translated.consumed == 0);
}

std::mutex suiteMutex;
std::string runSuite() {
    std::lock_guard<std::mutex> suiteLock(suiteMutex);
    TestReport report;
    runMemoryMicrotests(report);
    runWorkerAndQueueMicrotests(report);
    runWindowsMemoryMicrotests(report);
    runPeMicrotests(report);
    runTranslatorMicrotests(report);
    return report.finish();
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeDeepTestRunner_nativeDeepTestSuiteReport(
    JNIEnv* env, jobject) {
    try {
        const std::string result = runSuite();
        return env->NewStringUTF(result.c_str());
    } catch (const std::exception& error) {
        const std::string message = std::string("ERRO: ") + error.what();
        return env->NewStringUTF(message.c_str());
    } catch (...) {
        return env->NewStringUTF("ERRO: falha inesperada na bateria de microtestes nativos.");
    }
}
