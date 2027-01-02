#include <jni.h>
#include <cstdlib>
#include <cstddef>
#include <cstring>
#include <cstdint>
#include <climits>
#include <utility>
#include <unordered_map>
#include <mutex>
#include <thread>
#include <atomic>
#include <chrono>
#include <memory>
#include <vector>
#include <deque>
#include <condition_variable>
#include <algorithm>
#include <string>
#include <exception>
#include <sstream>
#include <fstream>
#include <cstdio>
#include <cmath>
#include <ctime>
#include <limits>
#include <cstdarg>
#include <unistd.h>

#include "PeLoader.h"
#include "MemoryRuntimeTest.h"
#include "MemoryLeakTest.h"
#include "WindowsMemoryCompat.h"
#include "TranslatorTest.h"

// ==================================================
// GERENCIADOR DE MEMÓRIA
// ==================================================

static constexpr size_t MAX_BLOCK_SIZE =
        64ULL * 1024 * 1024;

static constexpr size_t MAX_TOTAL_MEMORY =
        128ULL * 1024 * 1024;

static constexpr size_t MAX_ALLOCATIONS = 4096;

static std::unordered_map<void*, size_t> allocations;
static std::mutex allocationMutex;
static size_t allocatedBytes = 0;

// ==================================================
// THREADS E TAREFAS
// ==================================================

static constexpr int MAX_NATIVE_THREADS = 8;
static constexpr int64_t SUM_LIMIT = 1000000LL;
static constexpr int64_t MAX_SUM_LIMIT = 100000000LL;
static constexpr size_t MAX_TASKS = 256;

enum class TaskState : int {
    PENDING = 0,
    RUNNING = 1,
    COMPLETED = 2,
    CANCELLED = 3,
    PAUSED = 4
};

struct NativeTask {
    int id = 0;
    int64_t limit = 0;
    int64_t result = -1;
    int64_t progress = 0;
    bool pauseRequested = false;
    TaskState state = TaskState::PENDING;
};

static std::mutex taskMutex;
static std::condition_variable taskCondition;

static std::unordered_map<
        int, std::shared_ptr<NativeTask>> nativeTasks;

static std::deque<
        std::shared_ptr<NativeTask>> pendingTasks;

static int nextTaskId = 1;

static int generateTaskId() {
    // taskMutex deve estar bloqueado.
    for (size_t i = 0; i <= MAX_TASKS; ++i) {
        int id = nextTaskId;
        nextTaskId = id == INT_MAX ? 1 : id + 1;

        if (nativeTasks.find(id) == nativeTasks.end()) {
            return id;
        }
    }
    return -1;
}

struct NativeWorker {
    int id = 0;
    std::thread thread;

    std::atomic<bool> running{false};
    std::atomic<bool> stopRequested{false};
    std::atomic<uint64_t> iterations{0};

    std::atomic<bool> sumRequested{false};
    std::atomic<bool> sumStarted{false};
    std::atomic<bool> sumBusy{false};

    std::atomic<int64_t> sumLimit{SUM_LIMIT};
    std::atomic<int64_t> sumResult{-1};
};

static std::unordered_map<
        int, std::shared_ptr<NativeWorker>> nativeWorkers;

static std::mutex nativeWorkersMutex;
static int nextNativeThreadId = 1;

static int generateThreadId() {
    // nativeWorkersMutex deve estar bloqueado.
    for (int i = 0; i <= MAX_NATIVE_THREADS; ++i) {
        int id = nextNativeThreadId;
        nextNativeThreadId = id == INT_MAX ? 1 : id + 1;

        if (nativeWorkers.find(id) == nativeWorkers.end()) {
            return id;
        }
    }
    return -1;
}

// nativeWorkersMutex deve estar bloqueado antes de chamar esta função.
static bool hasActiveNativeWorkerLocked() {
    for (const auto& entry : nativeWorkers) {
        const auto& worker = entry.second;
        if (worker &&
            worker->running.load() &&
            !worker->stopRequested.load()) {
            return true;
        }
    }
    return false;
}

// taskMutex deve estar bloqueado.
static void cancelPendingTasksLocked() {
    for (auto& task : pendingTasks) {
        if (task && task->state == TaskState::PENDING) {
            task->result = -1;
            task->state = TaskState::CANCELLED;
        }
    }
    pendingTasks.clear();
}

// ==================================================
// PROCESSAMENTO DA FILA
// ==================================================

static void processNextTask(
        const std::shared_ptr<NativeWorker>& worker) {

    std::shared_ptr<NativeTask> task;

    {
        std::lock_guard<std::mutex> lock(taskMutex);

        if (worker->stopRequested.load() ||
            pendingTasks.empty()) {
            return;
        }

        task = pendingTasks.front();
        pendingTasks.pop_front();
        task->state = TaskState::RUNNING;
    }

    int64_t sum = 0;
    int64_t next = 1;

    constexpr int64_t CHUNK_SIZE = 4096;

    while (next <= task->limit) {
        {
            std::unique_lock<std::mutex> lock(taskMutex);

            if (task->pauseRequested &&
                !worker->stopRequested.load()) {

                task->state = TaskState::PAUSED;

                taskCondition.wait(lock, [&] {
                    return !task->pauseRequested ||
                           worker->stopRequested.load();
                });

                if (!worker->stopRequested.load()) {
                    task->state = TaskState::RUNNING;
                }
            }

            if (worker->stopRequested.load()) {
                task->result = -1;
                task->state = TaskState::CANCELLED;
                return;
            }
        }

        const int64_t end = std::min(
                next + CHUNK_SIZE - 1,
                task->limit
        );

        for (; next <= end; ++next) {
            sum += next;
        }

        {
            std::lock_guard<std::mutex> lock(taskMutex);
            task->progress = next - 1;
        }
    }

    {
        std::lock_guard<std::mutex> lock(taskMutex);

        if (worker->stopRequested.load()) {
            task->result = -1;
            task->state = TaskState::CANCELLED;
        } else {
            task->result = sum;
            task->state = TaskState::COMPLETED;
        }
    }
}

static void runNativeWorker(
        const std::shared_ptr<NativeWorker>& worker) {

    while (!worker->stopRequested.load()) {

        if (worker->sumRequested.load() &&
            !worker->sumStarted.exchange(true)) {

            const int64_t limit = worker->sumLimit.load();
            int64_t sum = 0;
            bool cancelled = false;

            for (int64_t i = 1; i <= limit; ++i) {
                if (worker->stopRequested.load()) {
                    cancelled = true;
                    break;
                }
                sum += i;
            }

            worker->sumResult.store(cancelled ? -1 : sum);

            // Libera a solicitação antes de aceitar a próxima.
            worker->sumRequested.store(false);
            worker->sumStarted.store(false);
            worker->sumBusy.store(false);
        }

        if (worker->stopRequested.load()) {
            break;
        }

        processNextTask(worker);
        worker->iterations.fetch_add(1);

        std::this_thread::sleep_for(
                std::chrono::milliseconds(10)
        );
    }

    worker->sumResult.store(-1);
    worker->sumRequested.store(false);
    worker->sumStarted.store(false);
    worker->sumBusy.store(false);
    worker->running.store(false);
}

// ==================================================
// FUNÇÕES DE MEMÓRIA NATIVA
// ==================================================

extern "C" void* pes_malloc(size_t size) {
    if (size == 0 || size > MAX_BLOCK_SIZE) {
        return nullptr;
    }
    return std::malloc(size);
}

extern "C" void* pes_calloc(size_t count, size_t size) {
    if (!count || !size ||
        count > SIZE_MAX / size ||
        count * size > MAX_BLOCK_SIZE) {
        return nullptr;
    }
    return std::calloc(count, size);
}

extern "C" void* pes_realloc(void* pointer, size_t size) {
    if (size > MAX_BLOCK_SIZE) return nullptr;

    if (!size) {
        std::free(pointer);
        return nullptr;
    }
    return std::realloc(pointer, size);
}

extern "C" void pes_free(void* pointer) {
    std::free(pointer);
}

// ==================================================
// JNI: DIAGNÓSTICO
// ==================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeGetInfo(
        JNIEnv* env, jobject) {

    return env->NewStringUTF(
        "PES2019 Native Runtime\n"
        "Plataforma: Android\n"
        "Arquitetura: ARM64\n"
        "Biblioteca: libpesnative.so\n"
        "JNI: Ativo\n"
        "Gerenciador de memoria: Ativo\n"
        "Gerenciador de multiplas threads: Ativo\n"
        "Limite de threads: 8\n"
        "Tarefas de soma: Limites individuais\n"
        "Fila de tarefas: Ativa\n"
        "Limite de tarefas armazenadas: 256\n"
        "Cancelamento no encerramento: Ativo\n"
        "Pausa e retomada: Ativas\n"
        "Progresso de tarefas: Ativo\n"
        "Carregador PE: Integrado\n"
        "Carregamento PE por descritor: Ativo\n"
        "Teste de memoria UCRTBASE: Integrado\n"
        "Teste de ciclos de memoria: Integrado\n"
        "Teste de estabilidade: Integrado\n"
        "Compatibilidade de memoria Windows: Integrada\n"
        "Diagnostico do tradutor: Integrado\n"
        "Teste isolado das funcoes UCRT: Integrado"
    );
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeTestMemory(
        JNIEnv*, jobject) {

    const size_t size = 1024;
    void* memory = pes_malloc(size);

    if (!memory) return JNI_FALSE;

    std::memset(memory, 0x11, size);

    void* resized = pes_realloc(memory, size * 2);

    if (!resized) {
        pes_free(memory);
        return JNI_FALSE;
    }

    void* zero = pes_calloc(16, sizeof(uint32_t));

    if (!zero) {
        pes_free(resized);
        return JNI_FALSE;
    }

    pes_free(zero);
    pes_free(resized);

    return JNI_TRUE;
}

// ==================================================
// JNI: TESTE DE MEMÓRIA UCRTBASE
// ==================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeMemoryRuntimeReport(
        JNIEnv* env, jobject) {

    try {
        const std::string report = runMemoryRuntimeTest();
        return env->NewStringUTF(report.c_str());
    } catch (const std::exception&) {
        return env->NewStringUTF(
                "ERRO NO TESTE DE MEMORIA."
        );
    } catch (...) {
        return env->NewStringUTF(
                "ERRO: falha inesperada no teste de memoria."
        );
    }
}

// ==================================================
// JNI: TESTE DE CICLOS E VAZAMENTOS DE MEMÓRIA
// ==================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeMemoryLeakReport(
        JNIEnv* env, jobject) {

    try {
        const std::string report = runMemoryLeakTest();
        return env->NewStringUTF(report.c_str());
    } catch (const std::exception&) {
        return env->NewStringUTF(
                "ERRO: falha no teste de ciclos de memoria."
        );
    } catch (...) {
        return env->NewStringUTF(
                "ERRO: falha inesperada em memoria."
        );
    }
}

// ==================================================
// JNI: GERENCIAMENTO DE MEMÓRIA
// ==================================================

extern "C" JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeAllocate(
        JNIEnv*, jobject, jlong requestedSize) {

    if (requestedSize <= 0 ||
        requestedSize > static_cast<jlong>(MAX_BLOCK_SIZE)) {
        return 0;
    }

    const size_t size = static_cast<size_t>(requestedSize);

    std::lock_guard<std::mutex> lock(allocationMutex);

    if (allocations.size() >= MAX_ALLOCATIONS ||
        allocatedBytes > MAX_TOTAL_MEMORY - size) {
        return 0;
    }

    void* memory = std::malloc(size);
    if (!memory) return 0;

    std::memset(memory, 0, size);

    try {
        allocations.emplace(memory, size);
    } catch (...) {
        std::free(memory);
        return 0;
    }

    allocatedBytes += size;

    return static_cast<jlong>(
            reinterpret_cast<intptr_t>(memory)
    );
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeFree(
        JNIEnv*, jobject, jlong address) {

    if (!address) return JNI_FALSE;

    void* memory = reinterpret_cast<void*>(
            static_cast<intptr_t>(address)
    );

    std::lock_guard<std::mutex> lock(allocationMutex);

    auto it = allocations.find(memory);
    if (it == allocations.end()) return JNI_FALSE;

    allocatedBytes -= it->second;
    std::free(memory);
    allocations.erase(it);

    return JNI_TRUE;
}

// ==================================================
// JNI: INTEGRIDADE DA MEMÓRIA
// ==================================================

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeFillMemoryPattern(
        JNIEnv*, jobject, jlong address,
        jlong requestedSize, jint seed) {

    if (address == 0 || requestedSize <= 0 ||
        requestedSize > static_cast<jlong>(MAX_BLOCK_SIZE)) {
        return JNI_FALSE;
    }

    void* memory = reinterpret_cast<void*>(
            static_cast<intptr_t>(address)
    );

    const size_t size = static_cast<size_t>(requestedSize);

    std::lock_guard<std::mutex> lock(allocationMutex);

    auto it = allocations.find(memory);

    if (it == allocations.end() || size > it->second) {
        return JNI_FALSE;
    }

    auto* bytes = static_cast<uint8_t*>(memory);
    const uint32_t base = static_cast<uint32_t>(seed);

    for (size_t i = 0; i < size; ++i) {
        bytes[i] = static_cast<uint8_t>(
                (i * 31ULL + base * 17ULL + (i >> 3))
                & 0xFFULL
        );
    }

    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeVerifyMemoryPattern(
        JNIEnv*, jobject, jlong address,
        jlong requestedSize, jint seed) {

    if (address == 0 || requestedSize <= 0 ||
        requestedSize > static_cast<jlong>(MAX_BLOCK_SIZE)) {
        return JNI_FALSE;
    }

    void* memory = reinterpret_cast<void*>(
            static_cast<intptr_t>(address)
    );

    const size_t size = static_cast<size_t>(requestedSize);

    std::lock_guard<std::mutex> lock(allocationMutex);

    auto it = allocations.find(memory);

    if (it == allocations.end() || size > it->second) {
        return JNI_FALSE;
    }

    const auto* bytes = static_cast<const uint8_t*>(memory);
    const uint32_t base = static_cast<uint32_t>(seed);

    for (size_t i = 0; i < size; ++i) {
        const uint8_t expected = static_cast<uint8_t>(
                (i * 31ULL + base * 17ULL + (i >> 3))
                & 0xFFULL
        );

        if (bytes[i] != expected) return JNI_FALSE;
    }

    return JNI_TRUE;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetAllocatedBytes(
        JNIEnv*, jobject) {

    std::lock_guard<std::mutex> lock(allocationMutex);
    return static_cast<jlong>(allocatedBytes);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetAllocationCount(
        JNIEnv*, jobject) {

    std::lock_guard<std::mutex> lock(allocationMutex);
    return static_cast<jint>(allocations.size());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeFreeAll(
        JNIEnv*, jobject) {

    std::lock_guard<std::mutex> lock(allocationMutex);

    const jint count = static_cast<jint>(allocations.size());

    for (auto& entry : allocations) {
        std::free(entry.first);
    }

    allocations.clear();
    allocatedBytes = 0;

    return count;
}

// ==================================================
// JNI: THREADS
// ==================================================

extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeCreateThread(
        JNIEnv*, jobject) {

    std::lock_guard<std::mutex> lock(nativeWorkersMutex);

    if (nativeWorkers.size() >= MAX_NATIVE_THREADS) {
        return -1;
    }

    const int id = generateThreadId();
    if (id <= 0) return -1;

    std::shared_ptr<NativeWorker> worker;

    try {
        worker = std::make_shared<NativeWorker>();
        worker->id = id;
        worker->running.store(true);

        nativeWorkers.emplace(id, worker);

        worker->thread = std::thread([worker] {
            runNativeWorker(worker);
        });

        return id;
    } catch (...) {
        if (worker) {
            worker->stopRequested.store(true);
            worker->running.store(false);
        }

        nativeWorkers.erase(id);
        return -1;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeStopThread(
        JNIEnv*, jobject, jint id) {

    std::shared_ptr<NativeWorker> worker;
    std::thread threadToJoin;

    {
        std::lock_guard<std::mutex> workersLock(nativeWorkersMutex);

        auto it = nativeWorkers.find(id);
        if (it == nativeWorkers.end()) return JNI_FALSE;

        worker = it->second;

        {
            std::lock_guard<std::mutex> tasksLock(taskMutex);
            worker->stopRequested.store(true);

            // Sem outro worker, a fila não pode continuar pendente.
            if (nativeWorkers.size() == 1) {
                cancelPendingTasksLocked();
            }
        }

        taskCondition.notify_all();

        if (worker->thread.joinable()) {
            threadToJoin = std::move(worker->thread);
        }

        nativeWorkers.erase(it);
    }

    if (threadToJoin.joinable()) {
        threadToJoin.join();
    }

    worker->running.store(false);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeStopAllThreads(
        JNIEnv*, jobject) {

    std::vector<std::thread> threadsToJoin;

    {
        std::lock_guard<std::mutex> workersLock(
                nativeWorkersMutex
        );

        try {
            threadsToJoin.reserve(nativeWorkers.size());
        } catch (...) {
            return JNI_FALSE;
        }

        {
            std::lock_guard<std::mutex> tasksLock(taskMutex);

            for (auto& entry : nativeWorkers) {
                entry.second->stopRequested.store(true);
            }

            cancelPendingTasksLocked();
        }

        taskCondition.notify_all();

        for (auto& entry : nativeWorkers) {
            auto& worker = entry.second;

            if (worker->thread.joinable()) {
                threadsToJoin.push_back(
                        std::move(worker->thread)
                );
            }
        }

        nativeWorkers.clear();
    }

    for (auto& thread : threadsToJoin) {
        if (thread.joinable()) thread.join();
    }

    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeIsThreadRunning(
        JNIEnv*, jobject, jint id) {

    std::lock_guard<std::mutex> lock(nativeWorkersMutex);
    auto it = nativeWorkers.find(id);

    return it != nativeWorkers.end() &&
           it->second->running.load()
           ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetThreadIterations(
        JNIEnv*, jobject, jint id) {

    std::lock_guard<std::mutex> lock(nativeWorkersMutex);
    auto it = nativeWorkers.find(id);

    return it == nativeWorkers.end()
           ? 0
           : static_cast<jlong>(it->second->iterations.load());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetThreadCount(
        JNIEnv*, jobject) {

    std::lock_guard<std::mutex> lock(nativeWorkersMutex);
    return static_cast<jint>(nativeWorkers.size());
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetTotalThreadIterations(
        JNIEnv*, jobject) {

    std::lock_guard<std::mutex> lock(nativeWorkersMutex);
    uint64_t total = 0;

    for (const auto& entry : nativeWorkers) {
        total += entry.second->iterations.load();
    }

    return static_cast<jlong>(total);
}

// ==================================================
// JNI: SOMA INDIVIDUAL
// ==================================================

static jboolean requestSumTask(jint id, jlong limit) {
    if (id <= 0 || limit <= 0 || limit > MAX_SUM_LIMIT) {
        return JNI_FALSE;
    }

    std::lock_guard<std::mutex> lock(nativeWorkersMutex);
    auto it = nativeWorkers.find(id);
    if (it == nativeWorkers.end()) return JNI_FALSE;

    auto& worker = it->second;
    if (!worker ||
        !worker->running.load() ||
        worker->stopRequested.load()) {
        return JNI_FALSE;
    }

    bool expected = false;
    if (!worker->sumBusy.compare_exchange_strong(expected, true)) {
        return JNI_FALSE;
    }

    worker->sumLimit.store(static_cast<int64_t>(limit));
    worker->sumResult.store(-1);
    worker->sumStarted.store(false);
    worker->sumRequested.store(true);

    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeRequestSumTask(
        JNIEnv*, jobject, jint id) {

    return requestSumTask(id, SUM_LIMIT);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeRequestSumTaskWithLimit(
        JNIEnv*, jobject, jint id, jlong limit) {

    return requestSumTask(id, limit);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetSumTaskResult(
        JNIEnv*, jobject, jint id) {

    if (id <= 0) return -2;

    std::lock_guard<std::mutex> lock(nativeWorkersMutex);
    auto it = nativeWorkers.find(id);

    return it == nativeWorkers.end()
           ? -2
           : static_cast<jlong>(it->second->sumResult.load());
}

// ==================================================
// JNI: FILA DE TAREFAS
// ==================================================

extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeEnqueueSumTask(
        JNIEnv*, jobject, jlong limit) {

    if (limit <= 0 || limit > MAX_SUM_LIMIT) return -1;

    // Ordem global dos locks: workers -> tasks.
    std::lock_guard<std::mutex> workersLock(nativeWorkersMutex);
    if (!hasActiveNativeWorkerLocked()) return -1;

    std::lock_guard<std::mutex> tasksLock(taskMutex);
    if (nativeTasks.size() >= MAX_TASKS) return -1;

    const int id = generateTaskId();
    if (id <= 0) return -1;

    try {
        auto task = std::make_shared<NativeTask>();
        task->id = id;
        task->limit = static_cast<int64_t>(limit);

        nativeTasks.emplace(id, task);

        try {
            pendingTasks.push_back(task);
        } catch (...) {
            nativeTasks.erase(id);
            throw;
        }

        taskCondition.notify_one();
        return id;

    } catch (...) {
        return -1;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetTaskState(
        JNIEnv*, jobject, jint id) {

    std::lock_guard<std::mutex> lock(taskMutex);
    auto it = nativeTasks.find(id);

    return it == nativeTasks.end()
           ? -1 : static_cast<jint>(it->second->state);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetTaskResult(
        JNIEnv*, jobject, jint id) {

    std::lock_guard<std::mutex> lock(taskMutex);
    auto it = nativeTasks.find(id);

    if (it == nativeTasks.end()) return -2;
    if (it->second->state == TaskState::CANCELLED) return -3;
    if (it->second->state != TaskState::COMPLETED) return -1;

    return static_cast<jlong>(it->second->result);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetTaskCount(
        JNIEnv*, jobject) {

    std::lock_guard<std::mutex> lock(taskMutex);
    return static_cast<jint>(nativeTasks.size());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetPendingTaskCount(
        JNIEnv*, jobject) {

    std::lock_guard<std::mutex> lock(taskMutex);
    return static_cast<jint>(pendingTasks.size());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeClearFinishedTasks(
        JNIEnv*, jobject) {

    std::lock_guard<std::mutex> lock(taskMutex);
    jint removed = 0;

    for (auto it = nativeTasks.begin();
         it != nativeTasks.end();) {

        const TaskState state = it->second->state;

        if (state == TaskState::COMPLETED ||
            state == TaskState::CANCELLED) {
            it = nativeTasks.erase(it);
            ++removed;
        } else {
            ++it;
        }
    }

    return removed;
}

// ==================================================
// JNI: PAUSA, RETOMADA E PROGRESSO
// ==================================================

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativePauseTask(
        JNIEnv*, jobject, jint id) {

    std::lock_guard<std::mutex> lock(taskMutex);
    auto it = nativeTasks.find(id);

    if (it == nativeTasks.end()) return JNI_FALSE;

    auto& task = it->second;

    if (task->state != TaskState::RUNNING ||
        task->pauseRequested) {
        return JNI_FALSE;
    }

    task->pauseRequested = true;
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeResumeTask(
        JNIEnv*, jobject, jint id) {

    {
        std::lock_guard<std::mutex> lock(taskMutex);
        auto it = nativeTasks.find(id);

        if (it == nativeTasks.end() ||
            it->second->state != TaskState::PAUSED) {
            return JNI_FALSE;
        }

        it->second->pauseRequested = false;
    }

    taskCondition.notify_all();
    return JNI_TRUE;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetTaskProgress(
        JNIEnv*, jobject, jint id) {

    std::lock_guard<std::mutex> lock(taskMutex);
    auto it = nativeTasks.find(id);

    return it == nativeTasks.end()
           ? -1
           : static_cast<jlong>(it->second->progress);
}

// ==================================================
// JNI: CARREGADOR PE POR BYTEARRAY
// ==================================================

// Mantém o limite de 64 MiB.
// Não executa o entry point nem instruções x86-64.

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_PeLoader_nativeTest(
        JNIEnv* env, jobject, jbyteArray fileBytes) {

    if (fileBytes == nullptr) {
        return env->NewStringUTF(
                "ERRO: arquivo PE nao informado."
        );
    }

    const jsize length = env->GetArrayLength(fileBytes);

    constexpr jsize MAX_FILE_SIZE = 64 * 1024 * 1024;

    if (length <= 0 || length > MAX_FILE_SIZE) {
        return env->NewStringUTF(
                "ERRO: arquivo vazio ou acima de 64 MB."
        );
    }

    jbyte* bytes = env->GetByteArrayElements(
            fileBytes, nullptr
    );

    if (bytes == nullptr) return nullptr;

    std::string report;

    try {
        report = testPeLoad(
                reinterpret_cast<const unsigned char*>(bytes),
                static_cast<std::size_t>(length)
        );
    } catch (const std::exception&) {
        report = "ERRO NO PE LOADER.";
    } catch (...) {
        report = "ERRO: falha inesperada no PE Loader.";
    }

    env->ReleaseByteArrayElements(
            fileBytes, bytes, JNI_ABORT
    );

    return env->NewStringUTF(report.c_str());
}

// ==================================================
// JNI: CARREGADOR PE POR DESCRITOR
// ==================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_PeLoader_nativeTestFd(
        JNIEnv* env, jobject, jint fd) {

    if (fd < 0) {
        return env->NewStringUTF(
                "RESULTADO: NAO CARREGADO\n"
                "Descritor de arquivo invalido."
        );
    }

    std::string report;

    try {
        report = testPeLoadFd(fd);
    } catch (const std::exception&) {
        report = "ERRO NO PE LOADER.";
    } catch (...) {
        report = "ERRO: falha inesperada no PE Loader.";
    }

    return env->NewStringUTF(report.c_str());
}

// ==================================================
// TESTE DE ESTABILIDADE DO RUNTIME
// ==================================================

namespace {

constexpr int STABILITY_WORKERS = 2;
constexpr int STABILITY_TASKS = 100;
constexpr size_t STABILITY_BLOCK_SIZE = 4096;

struct StabilityTask {
    int id = 0;
    int64_t limit = 0;
};

struct StabilityState {
    std::mutex mutex;
    std::condition_variable condition;

    std::deque<StabilityTask> queue;

    bool stopping = false;

    int completed = 0;
    int integrityFailures = 0;
    int allocationFailures = 0;
    int workerFailures = 0;
    int blocksAllocated = 0;
    int blocksFreed = 0;
    int workersExited = 0;

    std::vector<bool> seen =
            std::vector<bool>(STABILITY_TASKS, false);
};

static int64_t stabilityReadRssKiB() {
    std::ifstream file("/proc/self/status");

    if (!file.is_open()) return -1;

    std::string line;

    while (std::getline(file, line)) {
        if (line.compare(0, 6, "VmRSS:") == 0) {
            std::istringstream input(line.substr(6));
            int64_t value = -1;

            if (input >> value) return value;
            return -1;
        }
    }

    return -1;
}

static void stabilityWorker(StabilityState& state) {
    try {
        for (;;) {
            StabilityTask task;

            {
                std::unique_lock<std::mutex> lock(
                        state.mutex
                );

                state.condition.wait(lock, [&] {
                    return state.stopping ||
                           !state.queue.empty();
                });

                if (state.stopping) break;

                task = state.queue.front();
                state.queue.pop_front();
            }

            std::unique_ptr<void, decltype(&pes_free)> block(
                    pes_malloc(STABILITY_BLOCK_SIZE),
                    &pes_free
            );

            if (!block) {
                std::lock_guard<std::mutex> lock(state.mutex);
                ++state.allocationFailures;
                ++state.completed;
                state.condition.notify_all();
                continue;
            }

            auto* bytes = static_cast<uint8_t*>(block.get());

            const uint32_t seed =
                    static_cast<uint32_t>(task.id + 1);

            for (size_t i = 0; i < STABILITY_BLOCK_SIZE; ++i) {
                bytes[i] = static_cast<uint8_t>(
                        (i * 31ULL + seed * 17ULL +
                         (i >> 3)) & 0xFFULL
                );
            }

            bool valid = true;

            for (size_t i = 0; i < STABILITY_BLOCK_SIZE; ++i) {
                const uint8_t expected =
                        static_cast<uint8_t>(
                                (i * 31ULL + seed * 17ULL +
                                 (i >> 3)) & 0xFFULL
                        );

                if (bytes[i] != expected) {
                    valid = false;
                    break;
                }
            }

            block.reset();

            int64_t sum = 0;

            for (int64_t i = 1; i <= task.limit; ++i) {
                sum += i;
            }

            const int64_t expectedSum =
                    task.limit * (task.limit + 1) / 2;

            {
                std::lock_guard<std::mutex> lock(state.mutex);

                ++state.blocksAllocated;
                ++state.blocksFreed;

                if (!valid || sum != expectedSum) {
                    ++state.integrityFailures;
                }

                if (task.id < 0 ||
                    task.id >= STABILITY_TASKS ||
                    state.seen[task.id]) {

                    ++state.integrityFailures;
                } else {
                    state.seen[task.id] = true;
                }

                ++state.completed;
            }

            state.condition.notify_all();
        }
    } catch (...) {
        std::lock_guard<std::mutex> lock(state.mutex);
        ++state.workerFailures;
    }

    {
        std::lock_guard<std::mutex> lock(state.mutex);
        ++state.workersExited;
    }

    state.condition.notify_all();
}

struct StabilityWorkerGuard {
    StabilityState& state;
    std::vector<std::thread>& workers;

    void stopAndJoin() {
        {
            std::lock_guard<std::mutex> lock(state.mutex);
            state.stopping = true;
        }

        state.condition.notify_all();

        for (auto& worker : workers) {
            if (worker.joinable()) worker.join();
        }
    }

    ~StabilityWorkerGuard() {
        stopAndJoin();
    }
};

static std::string runRuntimeStabilityTest() {
    StabilityState state;
    std::vector<std::thread> workers;

    StabilityWorkerGuard guard{state, workers};

    const int64_t rssBefore = stabilityReadRssKiB();

    int created = 0;
    bool setupFailed = false;
    bool timedOut = false;

    try {
        workers.reserve(STABILITY_WORKERS);

        for (int i = 0; i < STABILITY_WORKERS; ++i) {
            workers.emplace_back([&state] {
                stabilityWorker(state);
            });

            ++created;
        }

        {
            std::lock_guard<std::mutex> lock(state.mutex);

            for (int i = 0; i < STABILITY_TASKS; ++i) {
                state.queue.push_back({
                    i,
                    10000LL + i
                });
            }
        }

        state.condition.notify_all();

        {
            std::unique_lock<std::mutex> lock(state.mutex);

            const bool finished = state.condition.wait_for(
                    lock,
                    std::chrono::seconds(30),
                    [&] {
                        return state.completed >= STABILITY_TASKS ||
                               state.workerFailures > 0;
                    }
            );

            timedOut = !finished;
        }
    } catch (...) {
        setupFailed = true;
    }

    guard.stopAndJoin();

    const int64_t rssAfter = stabilityReadRssKiB();

    const int balance =
            state.blocksAllocated - state.blocksFreed;

    const bool approved =
            !setupFailed &&
            !timedOut &&
            created == STABILITY_WORKERS &&
            state.workersExited == created &&
            state.completed == STABILITY_TASKS &&
            state.blocksAllocated == STABILITY_TASKS &&
            balance == 0 &&
            state.allocationFailures == 0 &&
            state.integrityFailures == 0 &&
            state.workerFailures == 0;

    std::ostringstream report;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DE ESTABILIDADE DO RUNTIME\n"
        << "========================================\n"
        << "Workers solicitados: "
        << STABILITY_WORKERS << "\n"
        << "Workers criados: "
        << created << "\n"
        << "Workers encerrados: "
        << state.workersExited << "\n"
        << "Tarefas solicitadas: "
        << STABILITY_TASKS << "\n"
        << "Tarefas processadas: "
        << state.completed << "\n"
        << "Tamanho por bloco: "
        << STABILITY_BLOCK_SIZE << " bytes\n"
        << "Blocos alocados: "
        << state.blocksAllocated << "\n"
        << "Blocos liberados: "
        << state.blocksFreed << "\n"
        << "Saldo de blocos do teste: "
        << balance << "\n"
        << "Falhas de alocacao: "
        << state.allocationFailures << "\n"
        << "Falhas de integridade: "
        << state.integrityFailures << "\n"
        << "Falhas de workers: "
        << state.workerFailures << "\n"
        << "Falha na preparacao: "
        << (setupFailed ? "SIM" : "NAO") << "\n"
        << "Tempo limite excedido: "
        << (timedOut ? "SIM" : "NAO") << "\n\n";

    if (rssBefore >= 0 && rssAfter >= 0) {
        report
            << "RSS antes: " << rssBefore << " KiB\n"
            << "RSS depois: " << rssAfter << " KiB\n"
            << "Variacao RSS: "
            << (rssAfter - rssBefore) << " KiB\n\n";
    } else {
        report << "RSS: indisponivel\n\n";
    }

    report
        << "RESULTADO: "
        << (approved ? "APROVADO" : "REPROVADO")
        << "\n"
        << "Escopo: workers, fila e blocos privados "
           "deste teste\n"
        << "Fila global: NAO ALTERADA\n"
        << "Vazamentos globais: NAO VALIDADOS\n"
        << "Execucao do jogo: NAO\n";

    return report.str();
}

} // namespace

// ==================================================
// JNI: TESTE DE ESTABILIDADE DO RUNTIME
// ==================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeRuntimeStabilityReport(
        JNIEnv* env, jobject) {

    try {
        const std::string report = runRuntimeStabilityTest();
        return env->NewStringUTF(report.c_str());
    } catch (const std::exception&) {
        return env->NewStringUTF(
                "ERRO: falha no teste de estabilidade."
        );
    } catch (...) {
        return env->NewStringUTF(
                "ERRO: falha inesperada no runtime."
        );
    }
}

// ==================================================
// JNI: COMPATIBILIDADE DE MEMÓRIA WINDOWS
// ==================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeWindowsMemoryReport(
        JNIEnv* env, jobject) {

    try {
        const std::string report = peswin::testReport();
        return env->NewStringUTF(report.c_str());

    } catch (const std::exception&) {
        return env->NewStringUTF(
                "ERRO: falha no teste de memoria Windows."
        );

    } catch (...) {
        return env->NewStringUTF(
                "ERRO: falha inesperada na compatibilidade Windows."
        );
    }
}

// ==================================================
// JNI: DIAGNÓSTICO DO TRADUTOR
// ==================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeTranslatorReport(
        JNIEnv* env, jobject) {

    try {
        const std::string report =
                pesx64::translatorTestReport();

        return env->NewStringUTF(report.c_str());
    } catch (...) {
        return env->NewStringUTF(
                "ERRO: falha no diagnostico do tradutor."
        );
    }
}

// ==================================================
// TESTE ISOLADO DAS FUNÇÕES DE MEMÓRIA UCRT
// ==================================================

namespace {

static std::string runUcrtMemoryFunctionsTest() {

    constexpr size_t INITIAL_SIZE = 256;
    constexpr size_t EXPANDED_SIZE = 1024;
    constexpr size_t ZERO_COUNT = 32;
    constexpr size_t ZERO_SIZE = sizeof(uint32_t);

    bool mallocOk = false;
    bool callocOk = false;
    bool reallocOk = false;
    bool freeOk = false;
    bool overflowOk = false;
    bool rejectedReallocOk = false;

    size_t allocatedBlocks = 0;
    size_t freedBlocks = 0;

    std::unique_ptr<void, decltype(&pes_free)> block(
            pes_malloc(INITIAL_SIZE),
            &pes_free
    );

    if (block) {
        ++allocatedBlocks;

        auto* bytes = static_cast<uint8_t*>(block.get());

        for (size_t i = 0; i < INITIAL_SIZE; ++i) {
            bytes[i] = static_cast<uint8_t>(
                    (i * 31 + 17) & 0xFF
            );
        }

        mallocOk = true;

        for (size_t i = 0; i < INITIAL_SIZE; ++i) {
            const uint8_t expected =
                    static_cast<uint8_t>(
                            (i * 31 + 17) & 0xFF
                    );

            if (bytes[i] != expected) {
                mallocOk = false;
                break;
            }
        }

        void* rejected = pes_realloc(
                block.get(),
                MAX_BLOCK_SIZE + 1
        );

        if (rejected == nullptr) {
            rejectedReallocOk = true;

            for (size_t i = 0; i < INITIAL_SIZE; ++i) {
                const uint8_t expected =
                        static_cast<uint8_t>(
                                (i * 31 + 17) & 0xFF
                        );

                if (bytes[i] != expected) {
                    rejectedReallocOk = false;
                    break;
                }
            }
        } else {
            block.release();
            block.reset(rejected);
        }

        void* resized = pes_realloc(
                block.get(),
                EXPANDED_SIZE
        );

        if (resized != nullptr) {
            block.release();
            block.reset(resized);

            const auto* resizedBytes =
                    static_cast<const uint8_t*>(block.get());

            reallocOk = true;

            for (size_t i = 0; i < INITIAL_SIZE; ++i) {
                const uint8_t expected =
                        static_cast<uint8_t>(
                                (i * 31 + 17) & 0xFF
                        );

                if (resizedBytes[i] != expected) {
                    reallocOk = false;
                    break;
                }
            }
        }

        block.reset();
        ++freedBlocks;
    }

    std::unique_ptr<void, decltype(&pes_free)> zeroBlock(
            pes_calloc(ZERO_COUNT, ZERO_SIZE),
            &pes_free
    );

    if (zeroBlock) {
        ++allocatedBlocks;

        const auto* bytes =
                static_cast<const uint8_t*>(zeroBlock.get());

        callocOk = true;

        for (size_t i = 0; i < ZERO_COUNT * ZERO_SIZE; ++i) {
            if (bytes[i] != 0) {
                callocOk = false;
                break;
            }
        }

        zeroBlock.reset();
        ++freedBlocks;
    }

    void* overflow = pes_calloc(SIZE_MAX, 2);

    overflowOk = (overflow == nullptr);

    if (overflow != nullptr) {
        pes_free(overflow);
    }

    freeOk = allocatedBlocks == 2 &&
             freedBlocks == allocatedBlocks;

    const bool approved =
            mallocOk &&
            callocOk &&
            reallocOk &&
            freeOk &&
            overflowOk &&
            rejectedReallocOk;

    auto status = [](bool ok) -> const char* {
        return ok ? "OK" : "FALHOU";
    };

    std::ostringstream report;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES DE MEMORIA UCRT\n"
        << "========================================\n"
        << "malloc: " << status(mallocOk) << "\n"
        << "calloc: " << status(callocOk) << "\n"
        << "realloc: " << status(reallocOk) << "\n"
        << "free: " << status(freeOk) << "\n"
        << "Overflow calloc: " << status(overflowOk) << "\n"
        << "Realloc rejeitado: "
        << status(rejectedReallocOk) << "\n"
        << "Blocos alocados: " << allocatedBlocks << "\n"
        << "Blocos liberados: " << freedBlocks << "\n"
        << "Saldo de blocos do teste: "
        << (allocatedBlocks - freedBlocks) << "\n\n"
        << "RESULTADO: "
        << (approved ? "APROVADO" : "REPROVADO")
        << "\n"
        << "Escopo: funcoes locais de memoria\n"
        << "Registro UCRT: NAO ALTERADO\n"
        << "Execucao do jogo: NAO\n";

    return report.str();
}

} // namespace

// ==================================================
// JNI: RELATÓRIO DAS FUNÇÕES DE MEMÓRIA UCRT
// ==================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtMemoryFunctionsReport(
        JNIEnv* env, jobject) {

    try {
        const std::string report =
                runUcrtMemoryFunctionsTest();

        return env->NewStringUTF(report.c_str());

    } catch (const std::exception&) {

        return env->NewStringUTF(
                "ERRO: falha no teste das funcoes UCRT."
        );

    } catch (...) {

        return env->NewStringUTF(
                "ERRO: falha inesperada no teste UCRT."
        );
    }
}

// ==================================================
// JNI: RELATORIO DAS FUNCOES HEAP UCRT
// ==================================================
// Reutiliza o teste isolado ja existente de malloc/calloc/
// realloc/free. Nao cria um segundo teste nem altera o registro.

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtHeapFunctionsReport(
        JNIEnv* env, jobject) {

    try {
        std::string report = runUcrtMemoryFunctionsTest();

        const std::string oldTitle =
                "TESTE DAS FUNCOES DE MEMORIA UCRT";
        const std::string newTitle =
                "TESTE DAS FUNCOES HEAP UCRT";

        const std::size_t titlePosition = report.find(oldTitle);
        if (titlePosition != std::string::npos) {
            report.replace(
                    titlePosition,
                    oldTitle.size(),
                    newTitle
            );
        }

        const std::string oldScope =
                "Escopo: funcoes locais de memoria";
        const std::string newScope =
                "Escopo: malloc, calloc, realloc e free locais";

        const std::size_t scopePosition = report.find(oldScope);
        if (scopePosition != std::string::npos) {
            report.replace(
                    scopePosition,
                    oldScope.size(),
                    newScope
            );
        }

        return env->NewStringUTF(report.c_str());

    } catch (const std::exception&) {
        return env->NewStringUTF(
                "ERRO: falha no teste das funcoes HEAP UCRT."
        );

    } catch (...) {
        return env->NewStringUTF(
                "ERRO: falha inesperada no teste HEAP UCRT."
        );
    }
}

// ==================================================
// IMPLEMENTAÇÕES LOCAIS DE STRINGS UCRT
// ==================================================

// Estas funções são implementações locais de teste.
// Não substituem automaticamente a UCRT do Windows
// nem alteram a IAT do executável PES2019.exe.

namespace pesucrt {

static size_t ucrt_strlen(const char* text) {
    if (text == nullptr) return 0;

    size_t length = 0;

    while (text[length] != '\0') {
        ++length;
    }

    return length;
}

static int ucrt_strcmp(
        const char* left,
        const char* right) {

    if (left == nullptr || right == nullptr) {
        return left == right ? 0 : (left == nullptr ? -1 : 1);
    }

    while (*left != '\0' &&
           *left == *right) {
        ++left;
        ++right;
    }

    const unsigned char a =
            static_cast<unsigned char>(*left);

    const unsigned char b =
            static_cast<unsigned char>(*right);

    return static_cast<int>(a) - static_cast<int>(b);
}

static char* ucrt_strcpy(
        char* destination,
        const char* source) {

    if (destination == nullptr || source == nullptr) {
        return nullptr;
    }

    char* result = destination;

    while ((*destination++ = *source++) != '\0') {
        // Cópia até o terminador.
    }

    return result;
}

static char* ucrt_strncpy(
        char* destination,
        const char* source,
        size_t count) {

    if (destination == nullptr || source == nullptr) {
        return nullptr;
    }

    char* result = destination;
    size_t i = 0;

    for (; i < count && source[i] != '\0'; ++i) {
        destination[i] = source[i];
    }

    // strncpy completa o restante com bytes nulos.
    for (; i < count; ++i) {
        destination[i] = '\0';
    }

    return result;
}

static char* ucrt_strcat(
        char* destination,
        const char* source) {

    if (destination == nullptr || source == nullptr) {
        return nullptr;
    }

    char* result = destination;

    while (*destination != '\0') {
        ++destination;
    }

    while ((*destination++ = *source++) != '\0') {
        // Concatenação até o terminador.
    }

    return result;
}

static char* ucrt_strchr(
        const char* text,
        int character) {

    if (text == nullptr) return nullptr;

    const unsigned char target =
            static_cast<unsigned char>(character);

    while (true) {
        if (static_cast<unsigned char>(*text) == target) {
            return const_cast<char*>(text);
        }

        if (*text == '\0') {
            break;
        }

        ++text;
    }

    return nullptr;
}

static char* ucrt_strstr(
        const char* text,
        const char* search) {

    if (text == nullptr || search == nullptr) {
        return nullptr;
    }

    if (*search == '\0') {
        return const_cast<char*>(text);
    }

    for (const char* current = text;
         *current != '\0';
         ++current) {

        const char* a = current;
        const char* b = search;

        while (*a != '\0' &&
               *b != '\0' &&
               *a == *b) {
            ++a;
            ++b;
        }

        if (*b == '\0') {
            return const_cast<char*>(current);
        }
    }

    return nullptr;
}

static unsigned char asciiLower(unsigned char value) {
    if (value >= 'A' && value <= 'Z') {
        return static_cast<unsigned char>(
                value - 'A' + 'a'
        );
    }

    return value;
}

static unsigned char asciiUpper(unsigned char value) {
    if (value >= 'a' && value <= 'z') {
        return static_cast<unsigned char>(
                value - 'a' + 'A'
        );
    }

    return value;
}

// Compatibilidade local estilo Microsoft CRT.
// Estas rotinas trabalham somente com ASCII.
static char* ucrt_strlwr(char* text) {
    if (text == nullptr) return nullptr;

    for (char* current = text; *current != '\0'; ++current) {
        *current = static_cast<char>(
                asciiLower(static_cast<unsigned char>(*current))
        );
    }

    return text;
}

static char* ucrt_strupr(char* text) {
    if (text == nullptr) return nullptr;

    for (char* current = text; *current != '\0'; ++current) {
        *current = static_cast<char>(
                asciiUpper(static_cast<unsigned char>(*current))
        );
    }

    return text;
}

static char* ucrt_strrev(char* text) {
    if (text == nullptr) return nullptr;

    size_t length = ucrt_strlen(text);
    if (length < 2) return text;

    size_t left = 0;
    size_t right = length - 1;

    while (left < right) {
        const char temporary = text[left];
        text[left] = text[right];
        text[right] = temporary;
        ++left;
        --right;
    }

    return text;
}

static char* ucrt_strset(char* text, int character) {
    if (text == nullptr) return nullptr;

    const char replacement = static_cast<char>(
            static_cast<unsigned char>(character)
    );

    for (char* current = text; *current != '\0'; ++current) {
        *current = replacement;
    }

    return text;
}

static char* ucrt_strnset(
        char* text,
        int character,
        size_t count) {

    if (text == nullptr) return nullptr;

    const char replacement = static_cast<char>(
            static_cast<unsigned char>(character)
    );

    size_t i = 0;
    while (i < count && text[i] != '\0') {
        text[i] = replacement;
        ++i;
    }

    return text;
}

static int ucrt_stricmp(
        const char* left,
        const char* right) {

    if (left == nullptr || right == nullptr) {
        return left == right ? 0 : (left == nullptr ? -1 : 1);
    }

    while (*left != '\0' && *right != '\0') {
        const unsigned char a = asciiLower(
                static_cast<unsigned char>(*left)
        );

        const unsigned char b = asciiLower(
                static_cast<unsigned char>(*right)
        );

        if (a != b) {
            return static_cast<int>(a) -
                   static_cast<int>(b);
        }

        ++left;
        ++right;
    }

    const unsigned char a = asciiLower(
            static_cast<unsigned char>(*left)
    );

    const unsigned char b = asciiLower(
            static_cast<unsigned char>(*right)
    );

    return static_cast<int>(a) - static_cast<int>(b);
}


static int ucrt_strncmp(
        const char* left,
        const char* right,
        size_t count) {

    if (count == 0) return 0;

    if (left == nullptr || right == nullptr) {
        return left == right ? 0 : (left == nullptr ? -1 : 1);
    }

    for (size_t i = 0; i < count; ++i) {
        const unsigned char a =
                static_cast<unsigned char>(left[i]);
        const unsigned char b =
                static_cast<unsigned char>(right[i]);

        if (a != b) {
            return static_cast<int>(a) -
                   static_cast<int>(b);
        }

        if (a == '\0') return 0;
    }

    return 0;
}

static size_t ucrt_strnlen(
        const char* text,
        size_t maximum) {

    if (text == nullptr) return 0;

    size_t length = 0;

    while (length < maximum && text[length] != '\0') {
        ++length;
    }

    return length;
}

static char* ucrt_strrchr(
        const char* text,
        int character) {

    if (text == nullptr) return nullptr;

    const unsigned char target =
            static_cast<unsigned char>(character);

    const char* last = nullptr;

    while (true) {
        if (static_cast<unsigned char>(*text) == target) {
            last = text;
        }

        if (*text == '\0') break;
        ++text;
    }

    return const_cast<char*>(last);
}

static bool ucrt_contains(
        const char* set,
        unsigned char character) {

    if (set == nullptr) return false;

    while (*set != '\0') {
        if (static_cast<unsigned char>(*set) == character) {
            return true;
        }
        ++set;
    }

    return false;
}

static size_t ucrt_strspn(
        const char* text,
        const char* accepted) {

    if (text == nullptr || accepted == nullptr) return 0;

    size_t length = 0;

    while (text[length] != '\0' &&
           ucrt_contains(
                   accepted,
                   static_cast<unsigned char>(text[length]))) {
        ++length;
    }

    return length;
}

static size_t ucrt_strcspn(
        const char* text,
        const char* rejected) {

    if (text == nullptr) return 0;
    if (rejected == nullptr) return ucrt_strlen(text);

    size_t length = 0;

    while (text[length] != '\0' &&
           !ucrt_contains(
                   rejected,
                   static_cast<unsigned char>(text[length]))) {
        ++length;
    }

    return length;
}

static char* ucrt_strpbrk(
        const char* text,
        const char* accepted) {

    if (text == nullptr || accepted == nullptr) return nullptr;

    while (*text != '\0') {
        if (ucrt_contains(
                accepted,
                static_cast<unsigned char>(*text))) {
            return const_cast<char*>(text);
        }
        ++text;
    }

    return nullptr;
}

static int ucrt_strnicmp(
        const char* left,
        const char* right,
        size_t count) {

    if (count == 0) return 0;

    if (left == nullptr || right == nullptr) {
        return left == right ? 0 : (left == nullptr ? -1 : 1);
    }

    for (size_t i = 0; i < count; ++i) {
        const unsigned char a = asciiLower(
                static_cast<unsigned char>(left[i]));
        const unsigned char b = asciiLower(
                static_cast<unsigned char>(right[i]));

        if (a != b) {
            return static_cast<int>(a) -
                   static_cast<int>(b);
        }

        if (a == '\0') return 0;
    }

    return 0;
}

static char* ucrt_strtok(
        char* text,
        const char* delimiters) {

    static thread_local char* nextToken = nullptr;

    if (delimiters == nullptr) return nullptr;

    if (text != nullptr) nextToken = text;
    if (nextToken == nullptr) return nullptr;

    while (*nextToken != '\0' &&
           ucrt_contains(
                   delimiters,
                   static_cast<unsigned char>(*nextToken))) {
        ++nextToken;
    }

    if (*nextToken == '\0') {
        nextToken = nullptr;
        return nullptr;
    }

    char* token = nextToken;

    while (*nextToken != '\0' &&
           !ucrt_contains(
                   delimiters,
                   static_cast<unsigned char>(*nextToken))) {
        ++nextToken;
    }

    if (*nextToken != '\0') {
        *nextToken = '\0';
        ++nextToken;
    } else {
        nextToken = nullptr;
    }

    return token;
}

} // namespace pesucrt

// ==================================================
// TESTE ISOLADO DAS FUNÇÕES DE STRINGS UCRT
// ==================================================

namespace {

static std::string runUcrtStringFunctionsTest() {

    bool strlenOk = false;
    bool strcmpOk = false;
    bool strcpyOk = false;
    bool strncpyOk = false;
    bool strcatOk = false;
    bool strchrOk = false;
    bool strstrOk = false;
    bool stricmpOk = false;
    bool strncmpOk = false;
    bool strnlenOk = false;
    bool strrchrOk = false;
    bool strspnOk = false;
    bool strcspnOk = false;
    bool strpbrkOk = false;
    bool strnicmpOk = false;
    bool strtokOk = false;
    bool strlwrOk = false;
    bool struprOk = false;
    bool strrevOk = false;
    bool strsetOk = false;
    bool strnsetOk = false;

    // strlen
    strlenOk =
            pesucrt::ucrt_strlen("PES 2019") == 8 &&
            pesucrt::ucrt_strlen("") == 0;

    // strcmp
    strcmpOk =
            pesucrt::ucrt_strcmp("PES", "PES") == 0 &&
            pesucrt::ucrt_strcmp("ABC", "ABD") < 0 &&
            pesucrt::ucrt_strcmp("ABD", "ABC") > 0;

    // strcpy
    {
        char destination[32] = {};
        char* result = pesucrt::ucrt_strcpy(
                destination, "PES 2019");

        strcpyOk =
                result == destination &&
                std::strcmp(destination, "PES 2019") == 0;
    }

    // strncpy
    {
        char destination[8] = {
                'X', 'X', 'X', 'X', 'X', 'X', 'X', 'X'
        };

        char* result = pesucrt::ucrt_strncpy(
                destination, "PES", sizeof(destination));

        strncpyOk =
                result == destination &&
                destination[0] == 'P' &&
                destination[1] == 'E' &&
                destination[2] == 'S' &&
                destination[3] == '\0' &&
                destination[4] == '\0' &&
                destination[7] == '\0';
    }

    // strcat
    {
        char destination[32] = "PES ";
        char* result = pesucrt::ucrt_strcat(
                destination, "2019");

        strcatOk =
                result == destination &&
                std::strcmp(destination, "PES 2019") == 0;
    }

    // strchr
    {
        const char text[] = "PES 2019";
        char* found = pesucrt::ucrt_strchr(text, '2');
        char* missing = pesucrt::ucrt_strchr(text, 'X');
        char* terminator = pesucrt::ucrt_strchr(text, '\0');

        strchrOk =
                found == text + 4 &&
                missing == nullptr &&
                terminator == text + 8;
    }

    // strstr
    {
        const char text[] = "PES 2019 Native";
        char* found = pesucrt::ucrt_strstr(text, "2019");
        char* missing = pesucrt::ucrt_strstr(text, "FIFA");
        char* emptySearch = pesucrt::ucrt_strstr(text, "");

        strstrOk =
                found == text + 4 &&
                missing == nullptr &&
                emptySearch == text;
    }

    // _stricmp (ASCII)
    stricmpOk =
            pesucrt::ucrt_stricmp("PES 2019", "pes 2019") == 0 &&
            pesucrt::ucrt_stricmp("ABC", "ABD") < 0 &&
            pesucrt::ucrt_stricmp("ABD", "ABC") > 0;

    // strncmp
    strncmpOk =
            pesucrt::ucrt_strncmp("PES 2019", "PES 2020", 4) == 0 &&
            pesucrt::ucrt_strncmp("ABC", "ABD", 3) < 0 &&
            pesucrt::ucrt_strncmp("ABC", "XYZ", 0) == 0;

    // strnlen
    strnlenOk =
            pesucrt::ucrt_strnlen("PES 2019", 3) == 3 &&
            pesucrt::ucrt_strnlen("PES 2019", 20) == 8 &&
            pesucrt::ucrt_strnlen("", 10) == 0;

    // strrchr
    {
        const char text[] = "PES 2019 PES";
        char* lastP = pesucrt::ucrt_strrchr(text, 'P');
        char* terminator = pesucrt::ucrt_strrchr(text, '\0');
        char* missing = pesucrt::ucrt_strrchr(text, 'X');

        strrchrOk =
                lastP == text + 9 &&
                terminator == text + 12 &&
                missing == nullptr;
    }

    // strspn
    strspnOk =
            pesucrt::ucrt_strspn("12345PES", "0123456789") == 5 &&
            pesucrt::ucrt_strspn("PES2019", "PES") == 3 &&
            pesucrt::ucrt_strspn("", "PES") == 0;

    // strcspn
    strcspnOk =
            pesucrt::ucrt_strcspn("PES2019", "0123456789") == 3 &&
            pesucrt::ucrt_strcspn("PES", "XYZ") == 3 &&
            pesucrt::ucrt_strcspn("", "PES") == 0;

    // strpbrk
    {
        const char text[] = "PES 2019 Native";
        char* found = pesucrt::ucrt_strpbrk(text, "0123456789");
        char* missing = pesucrt::ucrt_strpbrk(text, "XYZ");

        strpbrkOk =
                found == text + 4 &&
                missing == nullptr;
    }

    // _strnicmp (ASCII)
    strnicmpOk =
            pesucrt::ucrt_strnicmp("PES 2019", "pes 2020", 4) == 0 &&
            pesucrt::ucrt_strnicmp("ABC", "ABD", 3) < 0 &&
            pesucrt::ucrt_strnicmp("ABC", "XYZ", 0) == 0;

    // strtok
    {
        char text[] = ",PES,,2019,Native,";
        char* first = pesucrt::ucrt_strtok(text, ",");
        char* second = pesucrt::ucrt_strtok(nullptr, ",");
        char* third = pesucrt::ucrt_strtok(nullptr, ",");
        char* fourth = pesucrt::ucrt_strtok(nullptr, ",");

        strtokOk =
                first != nullptr && std::strcmp(first, "PES") == 0 &&
                second != nullptr && std::strcmp(second, "2019") == 0 &&
                third != nullptr && std::strcmp(third, "Native") == 0 &&
                fourth == nullptr;
    }

    // _strlwr (ASCII)
    {
        char text[] = "PES 2019 Native";
        char* result = pesucrt::ucrt_strlwr(text);

        strlwrOk =
                result == text &&
                std::strcmp(text, "pes 2019 native") == 0;
    }

    // _strupr (ASCII)
    {
        char text[] = "pes 2019 Native";
        char* result = pesucrt::ucrt_strupr(text);

        struprOk =
                result == text &&
                std::strcmp(text, "PES 2019 NATIVE") == 0;
    }

    // _strrev
    {
        char text[] = "PES 2019";
        char* result = pesucrt::ucrt_strrev(text);
        char empty[] = "";

        strrevOk =
                result == text &&
                std::strcmp(text, "9102 SEP") == 0 &&
                pesucrt::ucrt_strrev(empty) == empty &&
                std::strcmp(empty, "") == 0;
    }

    // _strset
    {
        char text[] = "PES 2019";
        char* result = pesucrt::ucrt_strset(text, 'X');

        strsetOk =
                result == text &&
                std::strcmp(text, "XXXXXXXX") == 0;
    }

    // _strnset
    {
        char text[] = "PES 2019";
        char* result = pesucrt::ucrt_strnset(text, 'X', 3);
        char unchanged[] = "PES";
        char* zeroCount = pesucrt::ucrt_strnset(unchanged, 'X', 0);

        strnsetOk =
                result == text &&
                std::strcmp(text, "XXX 2019") == 0 &&
                zeroCount == unchanged &&
                std::strcmp(unchanged, "PES") == 0;
    }

    const bool approved =
            strlenOk && strcmpOk && strcpyOk && strncpyOk &&
            strcatOk && strchrOk && strstrOk && stricmpOk &&
            strncmpOk && strnlenOk && strrchrOk && strspnOk &&
            strcspnOk && strpbrkOk && strnicmpOk && strtokOk &&
            strlwrOk && struprOk && strrevOk && strsetOk &&
            strnsetOk;

    auto status = [](bool ok) -> const char* {
        return ok ? "OK" : "FALHOU";
    };

    std::ostringstream report;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES DE STRINGS UCRT\n"
        << "========================================\n"
        << "strlen: " << status(strlenOk) << "\n"
        << "strcmp: " << status(strcmpOk) << "\n"
        << "strcpy: " << status(strcpyOk) << "\n"
        << "strncpy: " << status(strncpyOk) << "\n"
        << "strcat: " << status(strcatOk) << "\n"
        << "strchr: " << status(strchrOk) << "\n"
        << "strstr: " << status(strstrOk) << "\n"
        << "_stricmp (ASCII): " << status(stricmpOk) << "\n"
        << "strncmp: " << status(strncmpOk) << "\n"
        << "strnlen: " << status(strnlenOk) << "\n"
        << "strrchr: " << status(strrchrOk) << "\n"
        << "strspn: " << status(strspnOk) << "\n"
        << "strcspn: " << status(strcspnOk) << "\n"
        << "strpbrk: " << status(strpbrkOk) << "\n"
        << "_strnicmp (ASCII): " << status(strnicmpOk) << "\n"
        << "strtok: " << status(strtokOk) << "\n"
        << "_strlwr (ASCII): " << status(strlwrOk) << "\n"
        << "_strupr (ASCII): " << status(struprOk) << "\n"
        << "_strrev: " << status(strrevOk) << "\n"
        << "_strset: " << status(strsetOk) << "\n"
        << "_strnset: " << status(strnsetOk) << "\n\n"
        << "RESULTADO: "
        << (approved ? "APROVADO" : "REPROVADO")
        << "\n"
        << "Funcoes verificadas: 21\n"
        << "Escopo: implementacoes locais de strings ASCII\n"
        << "IAT do executavel: NAO ALTERADA\n"
        << "UCRT do Windows: NAO SUBSTITUIDA\n"
        << "Execucao do jogo: NAO\n";

    return report.str();
}

} // namespace

// ==================================================
// JNI: RELATÓRIO DAS FUNÇÕES DE STRINGS UCRT
// ==================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtStringFunctionsReport(
        JNIEnv* env, jobject) {

    try {
        const std::string report =
                runUcrtStringFunctionsTest();

        return env->NewStringUTF(report.c_str());

    } catch (const std::exception&) {

        return env->NewStringUTF(
                "ERRO: falha no teste das funcoes de strings UCRT."
        );

    } catch (...) {

        return env->NewStringUTF(
                "ERRO: falha inesperada no teste de strings UCRT."
        );
    }
}


// ==================================================
// IMPLEMENTACOES LOCAIS DE ENTRADA E SAIDA UCRT
// ==================================================

// Estas funcoes encapsulam a biblioteca C fornecida pelo Android (Bionic).
// Sao testes locais de compatibilidade: nao substituem a UCRT do Windows,
// nao alteram a IAT do PES2019.exe e nao executam o jogo.

namespace pesucrt {

static int ucrt_printf(const char* format, ...) {
    if (format == nullptr) return -1;

    va_list args;
    va_start(args, format);
    const int result = std::vprintf(format, args);
    va_end(args);
    return result;
}

static int ucrt_sprintf(char* destination, const char* format, ...) {
    if (destination == nullptr || format == nullptr) return -1;

    va_list args;
    va_start(args, format);
    const int result = std::vsprintf(destination, format, args);
    va_end(args);
    return result;
}

static int ucrt_snprintf(
        char* destination, size_t capacity,
        const char* format, ...) {
    if (format == nullptr || (destination == nullptr && capacity != 0)) {
        return -1;
    }

    va_list args;
    va_start(args, format);
    const int result = std::vsnprintf(destination, capacity, format, args);
    va_end(args);
    return result;
}

static int ucrt_puts(const char* text) {
    if (text == nullptr) return EOF;
    return std::puts(text);
}

static int ucrt_putchar(int character) {
    return std::putchar(character);
}

static FILE* ucrt_fopen(const char* path, const char* mode) {
    if (path == nullptr || mode == nullptr) return nullptr;
    return std::fopen(path, mode);
}

static int ucrt_fclose(FILE* file) {
    if (file == nullptr) return EOF;
    return std::fclose(file);
}

static size_t ucrt_fread(
        void* destination, size_t size, size_t count, FILE* file) {
    if (file == nullptr || (destination == nullptr && size != 0 && count != 0)) {
        return 0;
    }
    return std::fread(destination, size, count, file);
}

static size_t ucrt_fwrite(
        const void* source, size_t size, size_t count, FILE* file) {
    if (file == nullptr || (source == nullptr && size != 0 && count != 0)) {
        return 0;
    }
    return std::fwrite(source, size, count, file);
}

static int ucrt_fseek(FILE* file, long offset, int origin) {
    if (file == nullptr) return -1;
    return std::fseek(file, offset, origin);
}

static long ucrt_ftell(FILE* file) {
    if (file == nullptr) return -1L;
    return std::ftell(file);
}

static int ucrt_feof(FILE* file) {
    if (file == nullptr) return 0;
    return std::feof(file);
}

static int ucrt_ferror(FILE* file) {
    if (file == nullptr) return 1;
    return std::ferror(file);
}

static void ucrt_clearerr(FILE* file) {
    if (file != nullptr) std::clearerr(file);
}

// ==================================================
// IMPLEMENTACOES LOCAIS DE FUNCOES MATEMATICAS UCRT
// ==================================================

// Wrappers sobre a biblioteca matematica C/C++ do Android.
// Nao substituem a UCRT do Windows nem alteram a IAT.

static int ucrt_abs(int value) {
    return std::abs(value);
}

static long ucrt_labs(long value) {
    return std::labs(value);
}

static long long ucrt_llabs(long long value) {
    return std::llabs(value);
}

static double ucrt_sqrt(double value) {
    return std::sqrt(value);
}

static double ucrt_pow(double base, double exponent) {
    return std::pow(base, exponent);
}

static double ucrt_ceil(double value) {
    return std::ceil(value);
}

static double ucrt_floor(double value) {
    return std::floor(value);
}

static double ucrt_round(double value) {
    return std::round(value);
}

static double ucrt_trunc(double value) {
    return std::trunc(value);
}

static double ucrt_sin(double value) {
    return std::sin(value);
}

static double ucrt_cos(double value) {
    return std::cos(value);
}

static double ucrt_tan(double value) {
    return std::tan(value);
}

static double ucrt_asin(double value) {
    return std::asin(value);
}

static double ucrt_acos(double value) {
    return std::acos(value);
}

static double ucrt_atan(double value) {
    return std::atan(value);
}

static double ucrt_atan2(double y, double x) {
    return std::atan2(y, x);
}

static double ucrt_log(double value) {
    return std::log(value);
}

static double ucrt_log10(double value) {
    return std::log10(value);
}

static double ucrt_exp(double value) {
    return std::exp(value);
}

static double ucrt_fmod(double value, double divisor) {
    return std::fmod(value, divisor);
}

} // namespace pesucrt

// ==================================================
// TESTE ISOLADO DAS FUNCOES MATEMATICAS UCRT
// ==================================================

namespace {

static std::string runUcrtMathFunctionsTest() {
    constexpr double PI = 3.14159265358979323846;
    constexpr double EPSILON = 1e-9;

    auto near = [=](double actual, double expected) {
        return std::isfinite(actual) &&
               std::fabs(actual - expected) <= EPSILON;
    };

    const bool absOk = pesucrt::ucrt_abs(-42) == 42;
    const bool labsOk = pesucrt::ucrt_labs(-42000L) == 42000L;
    const bool llabsOk =
            pesucrt::ucrt_llabs(-42000000000LL) == 42000000000LL;
    const bool sqrtOk = near(pesucrt::ucrt_sqrt(81.0), 9.0);
    const bool powOk = near(pesucrt::ucrt_pow(2.0, 10.0), 1024.0);
    const bool ceilOk = near(pesucrt::ucrt_ceil(2.2), 3.0);
    const bool floorOk = near(pesucrt::ucrt_floor(2.8), 2.0);
    const bool roundOk =
            near(pesucrt::ucrt_round(2.6), 3.0) &&
            near(pesucrt::ucrt_round(-2.6), -3.0);
    const bool truncOk =
            near(pesucrt::ucrt_trunc(2.8), 2.0) &&
            near(pesucrt::ucrt_trunc(-2.8), -2.0);
    const bool sinOk = near(pesucrt::ucrt_sin(PI / 2.0), 1.0);
    const bool cosOk = near(pesucrt::ucrt_cos(0.0), 1.0);
    const bool tanOk = near(pesucrt::ucrt_tan(PI / 4.0), 1.0);
    const bool asinOk = near(pesucrt::ucrt_asin(1.0), PI / 2.0);
    const bool acosOk = near(pesucrt::ucrt_acos(1.0), 0.0);
    const bool atanOk = near(pesucrt::ucrt_atan(1.0), PI / 4.0);
    const bool atan2Ok = near(pesucrt::ucrt_atan2(1.0, 1.0), PI / 4.0);
    const bool logOk = near(pesucrt::ucrt_log(std::exp(1.0)), 1.0);
    const bool log10Ok = near(pesucrt::ucrt_log10(1000.0), 3.0);
    const bool expOk = near(pesucrt::ucrt_exp(1.0), std::exp(1.0));
    const bool fmodOk = near(pesucrt::ucrt_fmod(17.0, 5.0), 2.0);

    const bool results[] = {
        absOk, labsOk, llabsOk, sqrtOk, powOk,
        ceilOk, floorOk, roundOk, truncOk, sinOk,
        cosOk, tanOk, asinOk, acosOk, atanOk,
        atan2Ok, logOk, log10Ok, expOk, fmodOk
    };

    int passed = 0;
    for (bool result : results) {
        if (result) ++passed;
    }

    const bool approved = passed == 20;
    auto status = [](bool ok) -> const char* {
        return ok ? "OK" : "FALHOU";
    };

    std::ostringstream report;
    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES MATEMATICAS UCRT\n"
        << "========================================\n"
        << "abs: " << status(absOk) << "\n"
        << "labs: " << status(labsOk) << "\n"
        << "llabs: " << status(llabsOk) << "\n"
        << "sqrt: " << status(sqrtOk) << "\n"
        << "pow: " << status(powOk) << "\n"
        << "ceil: " << status(ceilOk) << "\n"
        << "floor: " << status(floorOk) << "\n"
        << "round: " << status(roundOk) << "\n"
        << "trunc: " << status(truncOk) << "\n"
        << "sin: " << status(sinOk) << "\n"
        << "cos: " << status(cosOk) << "\n"
        << "tan: " << status(tanOk) << "\n"
        << "asin: " << status(asinOk) << "\n"
        << "acos: " << status(acosOk) << "\n"
        << "atan: " << status(atanOk) << "\n"
        << "atan2: " << status(atan2Ok) << "\n"
        << "log: " << status(logOk) << "\n"
        << "log10: " << status(log10Ok) << "\n"
        << "exp: " << status(expOk) << "\n"
        << "fmod: " << status(fmodOk) << "\n\n"
        << "Funcoes verificadas: 20\n"
        << "Funcoes aprovadas: " << passed << "\n"
        << "RESULTADO: "
        << (approved ? "APROVADO" : "REPROVADO") << "\n"
        << "Escopo: wrappers locais sobre a biblioteca matematica "
           "do Android\n"
        << "IAT do executavel: NAO ALTERADA\n"
        << "UCRT do Windows: NAO SUBSTITUIDA\n"
        << "Execucao do jogo: NAO\n";

    return report.str();
}

} // namespace

// ==================================================
// JNI: RELATORIO DAS FUNCOES MATEMATICAS UCRT
// ==================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtMathFunctionsReport(
        JNIEnv* env, jobject) {
    try {
        const std::string report = runUcrtMathFunctionsTest();
        return env->NewStringUTF(report.c_str());
    } catch (const std::exception&) {
        return env->NewStringUTF(
                "ERRO: falha no teste das funcoes matematicas UCRT.");
    } catch (...) {
        return env->NewStringUTF(
                "ERRO: falha inesperada no teste matematico UCRT.");
    }
}

// ==================================================
// TESTE ISOLADO DAS FUNCOES DE ENTRADA E SAIDA UCRT
// ==================================================

namespace {

static std::string runUcrtStdioFunctionsTest(
        const std::string& cacheDirectory) {

    bool printfOk = false;
    bool sprintfOk = false;
    bool snprintfOk = false;
    bool putsOk = false;
    bool putcharOk = false;
    bool fopenOk = false;
    bool fcloseOk = false;
    bool freadOk = false;
    bool fwriteOk = false;
    bool fseekOk = false;
    bool ftellOk = false;
    bool feofOk = false;
    bool ferrorOk = false;

    // printf, puts e putchar escrevem somente mensagens curtas no stdout.
    printfOk = pesucrt::ucrt_printf("%s", "UCRT-STDIO") == 10;
    putsOk = pesucrt::ucrt_puts("PES 2019 NATIVE - teste puts") >= 0;
    putcharOk = pesucrt::ucrt_putchar('\n') == '\n';

    // sprintf: o buffer de destino tem capacidade suficiente.
    {
        char buffer[64] = {};
        const int written = pesucrt::ucrt_sprintf(
                buffer, "%s %d", "PES", 2019);
        sprintfOk = written == 8 &&
                    std::strcmp(buffer, "PES 2019") == 0;
    }

    // snprintf: verifica retorno e truncamento com terminador nulo.
    {
        char buffer[8] = {};
        const int required = pesucrt::ucrt_snprintf(
                buffer, sizeof(buffer), "%s", "PES 2019 Native");

        snprintfOk = required == 15 &&
                     std::strcmp(buffer, "PES 201") == 0 &&
                     buffer[sizeof(buffer) - 1] == '\0';
    }

    // Cria um nome exclusivo dentro do cache privado do aplicativo.
    // O arquivo temporario e removido ao final do teste.
    std::string temporaryPath;
    int temporaryFd = -1;

    if (!cacheDirectory.empty()) {
        temporaryPath = cacheDirectory;
        if (temporaryPath.back() != '/') temporaryPath.push_back('/');
        temporaryPath += "pes_ucrt_stdio_XXXXXX";

        temporaryFd = ::mkstemp(temporaryPath.data());
    }

    FILE* file = nullptr;

    if (temporaryFd >= 0) {
        ::close(temporaryFd);

        // mkstemp criou o nome exclusivo; fopen testa a abertura CRT.
        file = pesucrt::ucrt_fopen(temporaryPath.c_str(), "w+b");
        fopenOk = file != nullptr;
    }

    const char payload[] = "PES 2019 NATIVE";
    constexpr size_t payloadSize = sizeof(payload) - 1;

    if (file != nullptr) {
        const size_t written = pesucrt::ucrt_fwrite(
                payload, 1, payloadSize, file);

        fwriteOk = written == payloadSize &&
                   std::fflush(file) == 0;

        const long positionAfterWrite = pesucrt::ucrt_ftell(file);
        ftellOk = positionAfterWrite ==
                  static_cast<long>(payloadSize);

        fseekOk = pesucrt::ucrt_fseek(file, 0, SEEK_SET) == 0;

        char readBuffer[sizeof(payload)] = {};
        const size_t read = pesucrt::ucrt_fread(
                readBuffer, 1, payloadSize, file);

        freadOk = read == payloadSize &&
                  std::memcmp(readBuffer, payload, payloadSize) == 0;

        // feof so deve ficar verdadeiro depois de uma leitura alem do EOF.
        const bool eofBeforeExtraRead =
                pesucrt::ucrt_feof(file) == 0;

        char extraByte = '\0';
        const size_t extraRead = pesucrt::ucrt_fread(
                &extraByte, 1, 1, file);

        feofOk = eofBeforeExtraRead &&
                 extraRead == 0 &&
                 pesucrt::ucrt_feof(file) != 0;

        // Verifica o estado sem erro e a limpeza explicita da flag.
        ferrorOk = pesucrt::ucrt_ferror(file) == 0;
        pesucrt::ucrt_clearerr(file);
        ferrorOk = ferrorOk && pesucrt::ucrt_ferror(file) == 0;

        fcloseOk = pesucrt::ucrt_fclose(file) == 0;
        file = nullptr;
    }

    if (file != nullptr) {
        pesucrt::ucrt_fclose(file);
    }

    if (!temporaryPath.empty()) {
        std::remove(temporaryPath.c_str());
    }

    const bool approved =
            printfOk && sprintfOk && snprintfOk &&
            putsOk && putcharOk && fopenOk && fcloseOk &&
            freadOk && fwriteOk && fseekOk && ftellOk &&
            feofOk && ferrorOk;

    auto status = [](bool ok) -> const char* {
        return ok ? "OK" : "FALHOU";
    };

    std::ostringstream report;

    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES DE ENTRADA E SAIDA UCRT\n"
        << "========================================\n"
        << "printf: " << status(printfOk) << "\n"
        << "sprintf: " << status(sprintfOk) << "\n"
        << "snprintf: " << status(snprintfOk) << "\n"
        << "puts: " << status(putsOk) << "\n"
        << "putchar: " << status(putcharOk) << "\n"
        << "fopen: " << status(fopenOk) << "\n"
        << "fclose: " << status(fcloseOk) << "\n"
        << "fread: " << status(freadOk) << "\n"
        << "fwrite: " << status(fwriteOk) << "\n"
        << "fseek: " << status(fseekOk) << "\n"
        << "ftell: " << status(ftellOk) << "\n"
        << "feof: " << status(feofOk) << "\n"
        << "ferror: " << status(ferrorOk) << "\n\n"
        << "Funcoes verificadas: 13\n"
        << "RESULTADO: "
        << (approved ? "APROVADO" : "REPROVADO") << "\n"
        << "Escopo: wrappers locais sobre a libc do Android\n"
        << "Arquivo de teste: cache privado do aplicativo\n"
        << "Arquivo temporario removido: "
        << (!temporaryPath.empty() ? "SIM" : "NAO") << "\n"
        << "IAT do executavel: NAO ALTERADA\n"
        << "UCRT do Windows: NAO SUBSTITUIDA\n"
        << "Execucao do jogo: NAO\n";

    return report.str();
}

} // namespace

// ==================================================
// JNI: RELATORIO DAS FUNCOES DE ENTRADA E SAIDA UCRT
// ==================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtStdioFunctionsReport(
        JNIEnv* env, jobject, jstring cacheDirectory) {

    if (cacheDirectory == nullptr) {
        return env->NewStringUTF(
                "ERRO: diretorio de cache nao informado.");
    }

    const char* directoryChars =
            env->GetStringUTFChars(cacheDirectory, nullptr);

    if (directoryChars == nullptr) return nullptr;

    std::string directory(directoryChars);
    env->ReleaseStringUTFChars(cacheDirectory, directoryChars);

    try {
        const std::string report =
                runUcrtStdioFunctionsTest(directory);
        return env->NewStringUTF(report.c_str());
    } catch (const std::exception&) {
        return env->NewStringUTF(
                "ERRO: falha no teste das funcoes stdio UCRT.");
    } catch (...) {
        return env->NewStringUTF(
                "ERRO: falha inesperada no teste stdio UCRT.");
    }
}



// ==================================================
// IMPLEMENTACOES LOCAIS DE DATA E HORA UCRT
// ==================================================

// Wrappers locais sobre a biblioteca C do Android (Bionic).
// Nao substituem a UCRT do Windows nem alteram a IAT do executavel.

namespace pesucrt {

static std::time_t ucrt_time(std::time_t* destination) {
    return std::time(destination);
}

static std::clock_t ucrt_clock() {
    return std::clock();
}

static double ucrt_difftime(std::time_t end, std::time_t begin) {
    return std::difftime(end, begin);
}

static std::time_t ucrt_mktime(std::tm* value) {
    if (value == nullptr) return static_cast<std::time_t>(-1);
    return std::mktime(value);
}

static std::tm* ucrt_localtime(
        const std::time_t* value,
        std::tm* destination) {
    if (value == nullptr || destination == nullptr) return nullptr;
    return ::localtime_r(value, destination);
}

static std::tm* ucrt_gmtime(
        const std::time_t* value,
        std::tm* destination) {
    if (value == nullptr || destination == nullptr) return nullptr;
    return ::gmtime_r(value, destination);
}

static char* ucrt_asctime(
        const std::tm* value,
        char* destination,
        size_t capacity) {
    if (value == nullptr || destination == nullptr || capacity < 26) {
        return nullptr;
    }
    return ::asctime_r(value, destination);
}

static char* ucrt_ctime(
        const std::time_t* value,
        char* destination,
        size_t capacity) {
    if (value == nullptr || destination == nullptr || capacity < 26) {
        return nullptr;
    }
    std::tm brokenDown{};
    if (ucrt_localtime(value, &brokenDown) == nullptr) return nullptr;
    return ucrt_asctime(&brokenDown, destination, capacity);
}

static size_t ucrt_strftime(
        char* destination,
        size_t capacity,
        const char* format,
        const std::tm* value) {
    if (destination == nullptr || capacity == 0 ||
        format == nullptr || value == nullptr) {
        return 0;
    }
    return std::strftime(destination, capacity, format, value);
}

} // namespace pesucrt

// ==================================================
// TESTE ISOLADO DAS FUNCOES DE DATA E HORA UCRT
// ==================================================

namespace {

static std::string runUcrtTimeFunctionsTest() {
    const std::time_t before = pesucrt::ucrt_time(nullptr);
    std::time_t captured = 0;
    const std::time_t now = pesucrt::ucrt_time(&captured);
    const std::time_t after = pesucrt::ucrt_time(nullptr);

    const bool timeOk =
            now != static_cast<std::time_t>(-1) &&
            captured == now && before <= now && now <= after;

    const std::clock_t clockValue = pesucrt::ucrt_clock();
    const bool clockOk = clockValue != static_cast<std::clock_t>(-1);

    const bool difftimeOk =
            std::fabs(pesucrt::ucrt_difftime(200, 150) - 50.0) < 1e-9 &&
            std::fabs(pesucrt::ucrt_difftime(150, 200) + 50.0) < 1e-9;

    // Data civil fixa: 2024-01-02 03:04:05.
    std::tm known{};
    known.tm_year = 124;
    known.tm_mon = 0;
    known.tm_mday = 2;
    known.tm_hour = 3;
    known.tm_min = 4;
    known.tm_sec = 5;
    known.tm_isdst = -1;

    std::tm normalized = known;
    const std::time_t converted = pesucrt::ucrt_mktime(&normalized);
    const bool mktimeOk =
            converted != static_cast<std::time_t>(-1) &&
            normalized.tm_year == 124 &&
            normalized.tm_mon == 0 &&
            normalized.tm_mday == 2 &&
            normalized.tm_hour == 3 &&
            normalized.tm_min == 4 &&
            normalized.tm_sec == 5;

    std::tm local{};
    const bool localtimeOk =
            timeOk &&
            pesucrt::ucrt_localtime(&now, &local) != nullptr &&
            local.tm_year >= 100 && local.tm_year <= 300 &&
            local.tm_mon >= 0 && local.tm_mon <= 11 &&
            local.tm_mday >= 1 && local.tm_mday <= 31;

    std::tm utc{};
    const bool gmtimeOk =
            timeOk &&
            pesucrt::ucrt_gmtime(&now, &utc) != nullptr &&
            utc.tm_year >= 100 && utc.tm_year <= 300 &&
            utc.tm_mon >= 0 && utc.tm_mon <= 11 &&
            utc.tm_mday >= 1 && utc.tm_mday <= 31;

    char asctimeBuffer[64]{};
    const bool asctimeOk =
            gmtimeOk &&
            pesucrt::ucrt_asctime(&utc, asctimeBuffer,
                                  sizeof(asctimeBuffer)) != nullptr &&
            std::strlen(asctimeBuffer) >= 25 &&
            asctimeBuffer[24] == '\n';

    char ctimeBuffer[64]{};
    const bool ctimeOk =
            timeOk &&
            pesucrt::ucrt_ctime(&now, ctimeBuffer,
                                sizeof(ctimeBuffer)) != nullptr &&
            std::strlen(ctimeBuffer) >= 25 &&
            ctimeBuffer[24] == '\n';

    char formatted[64]{};
    const size_t formattedLength =
            pesucrt::ucrt_strftime(
                    formatted, sizeof(formatted),
                    "%Y-%m-%d %H:%M:%S", &known);
    const bool strftimeOk =
            formattedLength == 19 &&
            std::strcmp(formatted, "2024-01-02 03:04:05") == 0;

    const bool results[] = {
        timeOk, clockOk, difftimeOk, mktimeOk, localtimeOk,
        gmtimeOk, asctimeOk, ctimeOk, strftimeOk
    };

    int passed = 0;
    for (bool result : results) {
        if (result) ++passed;
    }

    const bool approved = passed == 9;
    auto status = [](bool ok) -> const char* {
        return ok ? "OK" : "FALHOU";
    };

    std::ostringstream report;
    report
        << "PES 2019 NATIVE\n"
        << "TESTE DAS FUNCOES DE DATA E HORA UCRT\n"
        << "========================================\n"
        << "time: " << status(timeOk) << "\n"
        << "clock: " << status(clockOk) << "\n"
        << "difftime: " << status(difftimeOk) << "\n"
        << "mktime: " << status(mktimeOk) << "\n"
        << "localtime: " << status(localtimeOk) << "\n"
        << "gmtime: " << status(gmtimeOk) << "\n"
        << "asctime: " << status(asctimeOk) << "\n"
        << "ctime: " << status(ctimeOk) << "\n"
        << "strftime: " << status(strftimeOk) << "\n\n"
        << "Funcoes verificadas: 9\n"
        << "Funcoes aprovadas: " << passed << "\n"
        << "RESULTADO: "
        << (approved ? "APROVADO" : "REPROVADO") << "\n"
        << "Escopo: wrappers locais sobre a biblioteca C do Android\n"
        << "Fuso horario: configuracao local do dispositivo\n"
        << "IAT do executavel: NAO ALTERADA\n"
        << "UCRT do Windows: NAO SUBSTITUIDA\n"
        << "Execucao do jogo: NAO\n";

    return report.str();
}

} // namespace

// ==================================================
// JNI: RELATORIO DAS FUNCOES DE DATA E HORA UCRT
// ==================================================

extern "C" JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeUcrtTimeFunctionsReport(
        JNIEnv* env, jobject) {
    try {
        const std::string report = runUcrtTimeFunctionsTest();
        return env->NewStringUTF(report.c_str());
    } catch (const std::exception&) {
        return env->NewStringUTF(
                "ERRO: falha no teste das funcoes de data e hora UCRT.");
    } catch (...) {
        return env->NewStringUTF(
                "ERRO: falha inesperada no teste de data e hora UCRT.");
    }
}


// ==================================================
// INICIALIZAÇÃO JNI
// ==================================================

extern "C" JNIEXPORT jint JNICALL
JNI_OnLoad(JavaVM*, void*) {
    return JNI_VERSION_1_6;
}
