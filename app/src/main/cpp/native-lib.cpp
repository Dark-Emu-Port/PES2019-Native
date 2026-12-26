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

#include "PeLoader.h"
#include "MemoryRuntimeTest.h"
#include "MemoryLeakTest.h"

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

            for (int64_t i = 1; i <= limit; ++i) {
                if (worker->stopRequested.load()) break;
                sum += i;
            }

            if (!worker->stopRequested.load()) {
                worker->sumResult.store(sum);
            }
        }

        processNextTask(worker);
        worker->iterations.fetch_add(1);

        std::this_thread::sleep_for(
                std::chrono::milliseconds(10)
        );
    }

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
        "Teste de ciclos de memoria: Integrado"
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
    } catch (const std::exception& e) {
        const std::string report =
                std::string("ERRO NO TESTE DE MEMORIA: ") +
                e.what();

        return env->NewStringUTF(report.c_str());
    } catch (...) {
        return env->NewStringUTF(
                "ERRO: falha inesperada no teste de memoria."
        );
    }
}

// ==================================================
// NOVO JNI: TESTE DE CICLOS E VAZAMENTOS DE MEMÓRIA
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
                "ERRO: falha inesperada no teste de memoria."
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

    size_t size = static_cast<size_t>(requestedSize);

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

    jint count = static_cast<jint>(allocations.size());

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

    int id = generateThreadId();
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
        std::lock_guard<std::mutex> lock(nativeWorkersMutex);

        auto it = nativeWorkers.find(id);
        if (it == nativeWorkers.end()) return JNI_FALSE;

        worker = it->second;

        {
            std::lock_guard<std::mutex> tasksLock(taskMutex);
            worker->stopRequested.store(true);
        }

        taskCondition.notify_all();

        if (worker->thread.joinable()) {
            threadToJoin = std::move(worker->thread);
        }

        nativeWorkers.erase(it);
    }

    if (threadToJoin.joinable()) threadToJoin.join();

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

            for (auto& task : pendingTasks) {
                task->result = -1;
                task->state = TaskState::CANCELLED;
            }

            pendingTasks.clear();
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

    if (!worker->running.load() ||
        worker->stopRequested.load() ||
        worker->sumRequested.load()) {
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

    std::lock_guard<std::mutex> lock(taskMutex);

    if (nativeTasks.size() >= MAX_TASKS) return -1;

    int id = generateTaskId();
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

        TaskState state = it->second->state;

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

// Teste antigo: mantém o limite de 64 MiB.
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

    if (bytes == nullptr) {
        return nullptr;
    }

    std::string report;

    try {
        report = testPeLoad(
                reinterpret_cast<const unsigned char*>(bytes),
                static_cast<std::size_t>(length)
        );
    } catch (const std::exception& e) {
        report = std::string("ERRO NO PE LOADER: ") + e.what();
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

// O Kotlin mantém o ParcelFileDescriptor aberto durante
// esta chamada e fecha o descritor ao terminar.
//
// O carregador lê o arquivo por partes, sem criar um
// ByteArray com o executável inteiro.
//
// Não executa o código x86-64 do programa Windows.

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
    } catch (const std::exception& e) {
        report = std::string("ERRO NO PE LOADER: ") + e.what();
    } catch (...) {
        report = "ERRO: falha inesperada no PE Loader.";
    }

    return env->NewStringUTF(report.c_str());
}

// ==================================================
// INICIALIZAÇÃO JNI
// ==================================================

extern "C" JNIEXPORT jint JNICALL
JNI_OnLoad(JavaVM*, void*) {
    return JNI_VERSION_1_6;
}
