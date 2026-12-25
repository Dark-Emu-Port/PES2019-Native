#include <jni.h>

#include <cstdlib>
#include <cstddef>
#include <cstring>
#include <cstdio>
#include <cstdint>

#include <unordered_map>
#include <mutex>
#include <thread>
#include <atomic>
#include <chrono>

// ==========================================
// CONFIGURAÇÕES DO GERENCIADOR DE MEMÓRIA
// ==========================================

static constexpr size_t MAX_BLOCK_SIZE =
    64ULL * 1024ULL * 1024ULL;

static constexpr size_t MAX_TOTAL_MEMORY =
    128ULL * 1024ULL * 1024ULL;

static constexpr size_t MAX_ALLOCATIONS = 4096;

// ==========================================
// VARIÁVEIS DO GERENCIADOR DE MEMÓRIA
// ==========================================

static std::unordered_map<void*, size_t> allocations;

static std::mutex allocationMutex;

static size_t allocatedBytes = 0;

// ==========================================
// GERENCIADOR DE THREADS NATIVAS
// ==========================================

static std::thread workerThread;

static std::mutex workerMutex;

static std::atomic<bool> workerRunning(false);

static std::atomic<bool> workerStopRequested(false);

static std::atomic<uint64_t> workerIterations(0);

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

    size_t total = count * size;

    if (total > MAX_BLOCK_SIZE) {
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
// INFORMAÇÕES DO RUNTIME NATIVO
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
        "Gerenciador de threads: Ativo";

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

    void* resized = pes_realloc(
        memory,
        testSize * 2
    );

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
// ALOCAR MEMÓRIA NATIVA
// ==========================================

extern "C"
JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeAllocate(
    JNIEnv*,
    jobject,
    jlong requestedSize
) {
    if (requestedSize <= 0) {
        return 0;
    }

    size_t size = static_cast<size_t>(requestedSize);

    if (size > MAX_BLOCK_SIZE) {
        return 0;
    }

    std::lock_guard<std::mutex> lock(
        allocationMutex
    );

    if (allocations.size() >= MAX_ALLOCATIONS) {
        return 0;
    }

    if (allocatedBytes > MAX_TOTAL_MEMORY - size) {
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
// LIBERAR MEMÓRIA NATIVA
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

    std::lock_guard<std::mutex> lock(
        allocationMutex
    );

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
// CONSULTAR MEMÓRIA ALOCADA
// ==========================================

extern "C"
JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetAllocatedBytes(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(
        allocationMutex
    );

    return static_cast<jlong>(
        allocatedBytes
    );
}

// ==========================================
// CONSULTAR QUANTIDADE DE ALOCAÇÕES
// ==========================================

extern "C"
JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetAllocationCount(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(
        allocationMutex
    );

    return static_cast<jint>(
        allocations.size()
    );
}

// ==========================================
// LIBERAR TODA A MEMÓRIA GERENCIADA
// ==========================================

extern "C"
JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeFreeAll(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(
        allocationMutex
    );

    jint released = static_cast<jint>(
        allocations.size()
    );

    for (auto& allocation : allocations) {
        std::free(allocation.first);
    }

    allocations.clear();

    allocatedBytes = 0;

    return released;
}

// ==========================================
// INICIAR THREAD NATIVA
// ==========================================

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeStartWorker(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(
        workerMutex
    );

    if (workerRunning.load()) {
        return JNI_FALSE;
    }

    if (workerThread.joinable()) {
        workerThread.join();
    }

    workerStopRequested.store(false);

    workerIterations.store(0);

    try {
        workerRunning.store(true);

        workerThread = std::thread([]() {

            while (!workerStopRequested.load()) {

                workerIterations.fetch_add(1);

                std::this_thread::sleep_for(
                    std::chrono::milliseconds(10)
                );
            }

            workerRunning.store(false);
        });

        return JNI_TRUE;

    } catch (...) {

        workerRunning.store(false);

        workerStopRequested.store(true);

        return JNI_FALSE;
    }
}

// ==========================================
// ENCERRAR THREAD NATIVA
// ==========================================

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeStopWorker(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(
        workerMutex
    );

    workerStopRequested.store(true);

    if (workerThread.joinable()) {
        workerThread.join();
    }

    workerRunning.store(false);

    return JNI_TRUE;
}

// ==========================================
// CONSULTAR ESTADO DA THREAD
// ==========================================

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeIsWorkerRunning(
    JNIEnv*,
    jobject
) {
    return workerRunning.load()
        ? JNI_TRUE
        : JNI_FALSE;
}

// ==========================================
// CONSULTAR ITERAÇÕES DA THREAD
// ==========================================

extern "C"
JNIEXPORT jlong JNICALL
Java_com_pesnative_NativeRuntime_nativeGetWorkerIterations(
    JNIEnv*,
    jobject
) {
    return static_cast<jlong>(
        workerIterations.load()
    );
}

// ==========================================
// INICIALIZAÇÃO JNI
// ==========================================

JNIEXPORT jint JNICALL
JNI_OnLoad(
    JavaVM*,
    void*
) {
    return JNI_VERSION_1_6;
}
