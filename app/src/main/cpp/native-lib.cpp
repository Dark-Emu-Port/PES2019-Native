#include <jni.h>
#include <cstdlib>
#include <cstddef>
#include <cstring>
#include <cstdio>
#include <cstdint>
#include <unordered_map>
#include <mutex>

// ==========================================
// LIMITES DO GERENCIADOR
// ==========================================

static constexpr size_t MAX_BLOCK_SIZE =
    64ULL * 1024ULL * 1024ULL;

static constexpr size_t MAX_TOTAL_MEMORY =
    128ULL * 1024ULL * 1024ULL;

static constexpr size_t MAX_ALLOCATIONS = 4096;

// ==========================================
// CONTROLE DE MEMÓRIA
// ==========================================

static std::unordered_map<void*, size_t> allocations;

static std::mutex allocationMutex;

static size_t allocatedBytes = 0;

// ==========================================
// FUNÇÕES C DE MEMÓRIA
// ==========================================

extern "C" {

__attribute__((visibility("default")))
void* pes_malloc(size_t size) {
    return std::malloc(size);
}

__attribute__((visibility("default")))
void* pes_calloc(size_t count, size_t size) {
    return std::calloc(count, size);
}

__attribute__((visibility("default")))
void* pes_realloc(void* memory, size_t size) {
    return std::realloc(memory, size);
}

__attribute__((visibility("default")))
void pes_free(void* memory) {
    std::free(memory);
}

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
    const char* architecture = "Desconhecida";

#if defined(__aarch64__)
    architecture = "ARM64";
#elif defined(__arm__)
    architecture = "ARM32";
#elif defined(__x86_64__)
    architecture = "x86_64";
#elif defined(__i386__)
    architecture = "x86";
#endif

    char result[512];

    std::snprintf(
        result,
        sizeof(result),
        "PES2019 Native Runtime\n"
        "Plataforma: Android\n"
        "Arquitetura: %s\n"
        "Biblioteca: libpesnative.so\n"
        "JNI: Ativo\n"
        "Gerenciador de memoria: Ativo",
        architecture
    );

    return env->NewStringUTF(result);
}

// ==========================================
// TESTE BÁSICO DE MEMÓRIA
// ==========================================

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeTestMemory(
    JNIEnv*,
    jobject
) {
    void* memory = pes_malloc(1024);

    if (memory == nullptr) {
        return JNI_FALSE;
    }

    std::memset(memory, 0, 1024);

    void* resized = pes_realloc(memory, 2048);

    if (resized == nullptr) {
        pes_free(memory);
        return JNI_FALSE;
    }

    unsigned char* zeroMemory =
        static_cast<unsigned char*>(
            pes_calloc(16, sizeof(unsigned char))
        );

    if (zeroMemory == nullptr) {
        pes_free(resized);
        return JNI_FALSE;
    }

    bool valid = true;

    for (int i = 0; i < 16; i++) {
        if (zeroMemory[i] != 0) {
            valid = false;
            break;
        }
    }

    pes_free(zeroMemory);
    pes_free(resized);

    return valid ? JNI_TRUE : JNI_FALSE;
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
    if (requestedSize <= 0) {
        return 0;
    }

    const uint64_t requested =
        static_cast<uint64_t>(requestedSize);

    if (requested > MAX_BLOCK_SIZE) {
        return 0;
    }

    const size_t size =
        static_cast<size_t>(requested);

    std::lock_guard<std::mutex> lock(allocationMutex);

    if (allocations.size() >= MAX_ALLOCATIONS) {
        return 0;
    }

    if (size > MAX_TOTAL_MEMORY - allocatedBytes) {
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
        reinterpret_cast<uintptr_t>(memory)
    );
}

// ==========================================
// LIBERAR UM BLOCO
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
        static_cast<uintptr_t>(address)
    );

    std::lock_guard<std::mutex> lock(allocationMutex);

    auto it = allocations.find(memory);

    if (it == allocations.end()) {
        return JNI_FALSE;
    }

    allocatedBytes -= it->second;

    std::free(it->first);

    allocations.erase(it);

    return JNI_TRUE;
}

// ==========================================
// CONSULTAR MEMÓRIA UTILIZADA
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

// ==========================================
// CONTAR BLOCOS ALOCADOS
// ==========================================

extern "C"
JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeGetAllocationCount(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(allocationMutex);

    return static_cast<jint>(allocations.size());
}

// ==========================================
// LIBERAR TODOS OS BLOCOS
// ==========================================

extern "C"
JNIEXPORT jint JNICALL
Java_com_pesnative_NativeRuntime_nativeFreeAll(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(allocationMutex);

    jint released = 0;

    for (auto& allocation : allocations) {
        std::free(allocation.first);
        released++;
    }

    allocations.clear();

    allocatedBytes = 0;

    return released;
}

// ==========================================
// INICIALIZAÇÃO JNI
// ==========================================

JNIEXPORT jint JNICALL
JNI_OnLoad(
    JavaVM* vm,
    void* reserved
) {
    (void)vm;
    (void)reserved;

    return JNI_VERSION_1_6;
}
