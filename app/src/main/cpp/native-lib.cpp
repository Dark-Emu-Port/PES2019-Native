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

// ==========================================
// CONFIGURAÇÕES DE MEMÓRIA
// ==========================================

static constexpr size_t MAX_BLOCK_SIZE =
    64ULL * 1024ULL * 1024ULL;

static constexpr size_t MAX_TOTAL_MEMORY =
    128ULL * 1024ULL * 1024ULL;

static constexpr size_t MAX_ALLOCATIONS = 4096;

static std::unordered_map<void*, size_t> allocations;
static std::mutex allocationMutex;
static size_t allocatedBytes = 0;

// ==========================================
// CONFIGURAÇÕES DAS THREADS E TAREFAS
// ==========================================

static constexpr int MAX_NATIVE_THREADS = 8;

static constexpr int64_t SUM_LIMIT = 1000000LL;
static constexpr int64_t MAX_SUM_LIMIT = 100000000LL;

static constexpr size_t MAX_TASKS = 256;

// ==========================================
// ESTADOS DAS TAREFAS
// ==========================================

enum class TaskState : int {
    PENDING = 0,
    RUNNING = 1,
    COMPLETED = 2,
    CANCELLED = 3
};

struct NativeTask {
    int id = 0;
    int64_t limit = 0;
    int64_t result = -1;
    TaskState state = TaskState::PENDING;
};

// ==========================================
// GERENCIADOR DA FILA
// ==========================================

static std::mutex taskMutex;

static std::unordered_map<
    int,
    std::shared_ptr<NativeTask>
> nativeTasks;

static std::deque<
    std::shared_ptr<NativeTask>
> pendingTasks;

static int nextTaskId = 1;

// Deve ser chamada com taskMutex bloqueado.
static int generateTaskId() {
    for (size_t attempt = 0;
         attempt <= MAX_TASKS;
         ++attempt) {

        int id = nextTaskId;

        nextTaskId =
            nextTaskId == INT_MAX
                ? 1
                : nextTaskId + 1;

        if (nativeTasks.find(id) == nativeTasks.end()) {
            return id;
        }
    }

    return -1;
}

// ==========================================
// ESTRUTURA DE UMA THREAD NATIVA
// ==========================================

struct NativeWorker {
    int id = 0;
    std::thread thread;

    std::atomic<bool> running{false};
    std::atomic<bool> stopRequested{false};
    std::atomic<uint64_t> iterations{0};

    // Compatibilidade com os testes anteriores.
    std::atomic<bool> sumRequested{false};
    std::atomic<bool> sumStarted{false};
    std::atomic<int64_t> sumLimit{SUM_LIMIT};
    std::atomic<int64_t> sumResult{-1};
};

static std::unordered_map<
    int,
    std::shared_ptr<NativeWorker>
> nativeWorkers;

static std::mutex nativeWorkersMutex;
static int nextNativeThreadId = 1;

// Deve ser chamada com nativeWorkersMutex bloqueado.
static int generateThreadId() {
    for (int attempt = 0;
         attempt <= MAX_NATIVE_THREADS;
         ++attempt) {

        int id = nextNativeThreadId;

        nextNativeThreadId =
            nextNativeThreadId == INT_MAX
                ? 1
                : nextNativeThreadId + 1;

        if (nativeWorkers.find(id) == nativeWorkers.end()) {
            return id;
        }
    }

    return -1;
}

// ==========================================
// PROCESSAR UMA TAREFA DA FILA
// ==========================================

static void processNextTask(
    const std::shared_ptr<NativeWorker>& worker
) {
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

    for (int64_t i = 1; i <= task->limit; ++i) {
        if (worker->stopRequested.load()) {
            break;
        }

        sum += i;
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

// ==========================================
// LOOP DE UMA THREAD
// ==========================================

static void runNativeWorker(
    const std::shared_ptr<NativeWorker>& worker
) {
    while (!worker->stopRequested.load()) {
        // Teste individual anterior.
        if (worker->sumRequested.load() &&
            !worker->sumStarted.exchange(true)) {

            const int64_t limit = worker->sumLimit.load();
            int64_t sum = 0;

            for (int64_t i = 1; i <= limit; ++i) {
                if (worker->stopRequested.load()) {
                    break;
                }

                sum += i;
            }

            if (!worker->stopRequested.load()) {
                worker->sumResult.store(sum);
            }
        }

        // Sistema de tarefas compartilhadas.
        processNextTask(worker);

        worker->iterations.fetch_add(1);

        std::this_thread::sleep_for(
            std::chrono::milliseconds(10)
        );
    }

    worker->running.store(false);
}

// ==========================================
// FUNÇÕES NATIVAS DE MEMÓRIA
// ==========================================

extern "C"
void* pes_malloc(size_t size) {
    if (size == 0 || size > MAX_BLOCK_SIZE) {
        return nullptr;
    }

    return std::malloc(size);
}

extern "C"
void* pes_calloc(size_t count, size_t size) {
    if (count == 0 || size == 0) {
        return nullptr;
    }

    if (count > SIZE_MAX / size) {
        return nullptr;
    }

    if (count * size > MAX_BLOCK_SIZE) {
        return nullptr;
    }

    return std::calloc(count, size);
}

extern "C"
void* pes_realloc(void* pointer, size_t size) {
    if (size > MAX_BLOCK_SIZE) {
        return nullptr;
    }

    if (size == 0) {
        std::free(pointer);
        return nullptr;
    }

    return std::realloc(pointer, size);
}

extern "C"
void pes_free(void* pointer) {
    std::free(pointer);
}

// ==========================================
// INFORMAÇÕES DO RUNTIME
// ==========================================

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeGetInfo(
    JNIEnv* env,
    jobject
) {
    const char* information =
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
        "Cancelamento no encerramento: Ativo";

    return env->NewStringUTF(information);
}

// ==========================================
// TESTE DE MEMÓRIA
// ==========================================

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeTestMemory(
    JNIEnv*,
    jobject
) {
    const size_t testSize = 1024;

    void* memory = pes_malloc(testSize);

    if (memory == nullptr) {
        return JNI_FALSE;
    }

    std::memset(memory, 0x11, testSize);

    void* resized = pes_realloc(memory, testSize * 2);

    if (resized == nullptr) {
        pes_free(memory);
        return JNI_FALSE;
    }

    memory = resized;

    void* zeroMemory = pes_calloc(
        16,
        sizeof(uint32_t)
    );

    if (zeroMemory == nullptr) {
        pes_free(memory);
        return JNI_FALSE;
    }

    pes_free(zeroMemory);
    pes_free(memory);

    return JNI_TRUE;
}

// ==========================================
// ALOCAR MEMÓRIA
// ==========================================

extern "C"
JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeAllocate(
    JNIEnv*,
    jobject,
    jlong requestedSize
) {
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

    if (memory == nullptr) {
        return 0;
    }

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

// ==========================================
// LIBERAR MEMÓRIA
// ==========================================

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeFree(
    JNIEnv*,
    jobject,
    jlong address
) {
    if (address == 0) {
        return JNI_FALSE;
    }

    void* memory = reinterpret_cast<void*>(
        static_cast<intptr_t>(address)
    );

    std::lock_guard<std::mutex> lock(allocationMutex);

    auto iterator = allocations.find(memory);

    if (iterator == allocations.end()) {
        return JNI_FALSE;
    }

    allocatedBytes -= iterator->second;

    std::free(memory);
    allocations.erase(iterator);

    return JNI_TRUE;
}

// ==========================================
// CONSULTAR MEMÓRIA
// ==========================================

extern "C"
JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetAllocatedBytes(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(allocationMutex);

    return static_cast<jlong>(allocatedBytes);
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetAllocationCount(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(allocationMutex);

    return static_cast<jint>(allocations.size());
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeFreeAll(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(allocationMutex);

    jint released = static_cast<jint>(allocations.size());

    for (auto& allocation : allocations) {
        std::free(allocation.first);
    }

    allocations.clear();
    allocatedBytes = 0;

    return released;
}

// ==========================================
// CRIAR THREAD NATIVA
// ==========================================

extern "C"
JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeCreateThread(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(nativeWorkersMutex);

    if (nativeWorkers.size() >= MAX_NATIVE_THREADS) {
        return -1;
    }

    int id = generateThreadId();

    if (id <= 0) {
        return -1;
    }

    std::shared_ptr<NativeWorker> worker;

    try {
        worker = std::make_shared<NativeWorker>();

        worker->id = id;
        worker->running.store(true);

        nativeWorkers.emplace(id, worker);

        worker->thread = std::thread([worker]() {
            runNativeWorker(worker);
        });

        return id;

    } catch (...) {
        if (worker != nullptr) {
            worker->stopRequested.store(true);
            worker->running.store(false);
        }

        nativeWorkers.erase(id);

        return -1;
    }
}

// ==========================================
// ENCERRAR UMA THREAD
// ==========================================

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeStopThread(
    JNIEnv*,
    jobject,
    jint id
) {
    std::shared_ptr<NativeWorker> worker;
    std::thread threadToJoin;

    {
        std::lock_guard<std::mutex> lock(nativeWorkersMutex);

        auto iterator = nativeWorkers.find(id);

        if (iterator == nativeWorkers.end()) {
            return JNI_FALSE;
        }

        worker = iterator->second;
        worker->stopRequested.store(true);

        if (worker->thread.joinable()) {
            threadToJoin = std::move(worker->thread);
        }

        nativeWorkers.erase(iterator);
    }

    if (threadToJoin.joinable()) {
        threadToJoin.join();
    }

    worker->running.store(false);

    return JNI_TRUE;
}

// ==========================================
// ENCERRAR TODAS AS THREADS E CANCELAR A FILA
// ==========================================

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeStopAllThreads(
    JNIEnv*,
    jobject
) {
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
            std::lock_guard<std::mutex> tasksLock(
                taskMutex
            );

            // Impedir que os workers iniciem novas tarefas.
            for (auto& entry : nativeWorkers) {
                entry.second->stopRequested.store(true);
            }

            // Cancelar as tarefas que ainda não começaram.
            for (auto& task : pendingTasks) {
                task->result = -1;
                task->state = TaskState::CANCELLED;
            }

            // As tarefas continuam registradas em nativeTasks
            // para consulta do relatório.
            pendingTasks.clear();
        }

        // Retirar as threads do registro antes do join.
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

    // Aguardar sem manter os mutexes bloqueados.
    for (auto& thread : threadsToJoin) {
        if (thread.joinable()) {
            thread.join();
        }
    }

    return JNI_TRUE;
}

// ==========================================
// CONSULTAR THREADS
// ==========================================

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeIsThreadRunning(
    JNIEnv*,
    jobject,
    jint id
) {
    std::lock_guard<std::mutex> lock(nativeWorkersMutex);

    auto iterator = nativeWorkers.find(id);

    if (iterator == nativeWorkers.end()) {
        return JNI_FALSE;
    }

    return iterator->second->running.load()
        ? JNI_TRUE
        : JNI_FALSE;
}

extern "C"
JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetThreadIterations(
    JNIEnv*,
    jobject,
    jint id
) {
    std::lock_guard<std::mutex> lock(nativeWorkersMutex);

    auto iterator = nativeWorkers.find(id);

    if (iterator == nativeWorkers.end()) {
        return 0;
    }

    return static_cast<jlong>(
        iterator->second->iterations.load()
    );
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetThreadCount(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(nativeWorkersMutex);

    return static_cast<jint>(nativeWorkers.size());
}

extern "C"
JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetTotalThreadIterations(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(nativeWorkersMutex);

    uint64_t total = 0;

    for (const auto& entry : nativeWorkers) {
        total += entry.second->iterations.load();
    }

    return static_cast<jlong>(total);
}

// ==========================================
// TAREFAS INDIVIDUAIS ANTERIORES
// ==========================================

static jboolean requestSumTask(
    jint id,
    jlong limit
) {
    if (id <= 0 ||
        limit <= 0 ||
        limit > MAX_SUM_LIMIT) {
        return JNI_FALSE;
    }

    std::lock_guard<std::mutex> lock(nativeWorkersMutex);

    auto iterator = nativeWorkers.find(id);

    if (iterator == nativeWorkers.end()) {
        return JNI_FALSE;
    }

    auto& worker = iterator->second;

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

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeRequestSumTask(
    JNIEnv*,
    jobject,
    jint id
) {
    return requestSumTask(id, SUM_LIMIT);
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeRequestSumTaskWithLimit(
    JNIEnv*,
    jobject,
    jint id,
    jlong limit
) {
    return requestSumTask(id, limit);
}

extern "C"
JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetSumTaskResult(
    JNIEnv*,
    jobject,
    jint id
) {
    if (id <= 0) {
        return -2;
    }

    std::lock_guard<std::mutex> lock(nativeWorkersMutex);

    auto iterator = nativeWorkers.find(id);

    if (iterator == nativeWorkers.end()) {
        return -2;
    }

    return static_cast<jlong>(
        iterator->second->sumResult.load()
    );
}

// ==========================================
// ADICIONAR TAREFA À FILA
// ==========================================

extern "C"
JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeEnqueueSumTask(
    JNIEnv*,
    jobject,
    jlong limit
) {
    if (limit <= 0 || limit > MAX_SUM_LIMIT) {
        return -1;
    }

    std::lock_guard<std::mutex> lock(taskMutex);

    if (nativeTasks.size() >= MAX_TASKS) {
        return -1;
    }

    int id = generateTaskId();

    if (id <= 0) {
        return -1;
    }

    try {
        auto task = std::make_shared<NativeTask>();

        task->id = id;
        task->limit = static_cast<int64_t>(limit);
        task->state = TaskState::PENDING;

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

// ==========================================
// CONSULTAR ESTADO DA TAREFA
// ==========================================

extern "C"
JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetTaskState(
    JNIEnv*,
    jobject,
    jint id
) {
    std::lock_guard<std::mutex> lock(taskMutex);

    auto iterator = nativeTasks.find(id);

    if (iterator == nativeTasks.end()) {
        return -1;
    }

    return static_cast<jint>(iterator->second->state);
}

// ==========================================
// CONSULTAR RESULTADO DA TAREFA
// ==========================================

extern "C"
JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetTaskResult(
    JNIEnv*,
    jobject,
    jint id
) {
    std::lock_guard<std::mutex> lock(taskMutex);

    auto iterator = nativeTasks.find(id);

    if (iterator == nativeTasks.end()) {
        return -2;
    }

    const auto& task = iterator->second;

    if (task->state == TaskState::CANCELLED) {
        return -3;
    }

    if (task->state != TaskState::COMPLETED) {
        return -1;
    }

    return static_cast<jlong>(task->result);
}

// ==========================================
// CONTAR TAREFAS ARMAZENADAS
// ==========================================

extern "C"
JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetTaskCount(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(taskMutex);

    return static_cast<jint>(nativeTasks.size());
}

// ==========================================
// CONTAR TAREFAS PENDENTES
// ==========================================

extern "C"
JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetPendingTaskCount(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(taskMutex);

    return static_cast<jint>(pendingTasks.size());
}

// ==========================================
// LIMPAR TAREFAS FINALIZADAS
// ==========================================

extern "C"
JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeClearFinishedTasks(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(taskMutex);

    jint removed = 0;

    for (auto iterator = nativeTasks.begin();
         iterator != nativeTasks.end();) {

        TaskState state = iterator->second->state;

        if (state == TaskState::COMPLETED ||
            state == TaskState::CANCELLED) {

            iterator = nativeTasks.erase(iterator);
            ++removed;

        } else {
            ++iterator;
        }
    }

    return removed;
}

// ==========================================
// INICIALIZAÇÃO JNI
// ==========================================

extern "C"
JNIEXPORT jint JNICALL
JNI_OnLoad(
    JavaVM*,
    void*
) {
    return JNI_VERSION_1_6;
}
