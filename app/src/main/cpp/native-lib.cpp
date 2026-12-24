#include <jni.h>
#include <cstdlib>
#include <cstddef>
#include <cstring>

// ==========================================
// FUNÇÕES DE MEMÓRIA NATIVAS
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
// INFORMAÇÕES DA BIBLIOTECA
// ==========================================

extern "C"
JNIEXPORT jstring JNICALL
Java_com_pesnative_NativeRuntime_nativeGetInfo(
        JNIEnv* env,
        jobject /* instance */) {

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

    const char* info =
        "PES2019 Native Runtime\n"
        "Plataforma: Android\n"
        "Arquitetura: ";

    char result[256];

    std::snprintf(
        result,
        sizeof(result),
        "%s%s\n"
        "Biblioteca: libpesnative.so\n"
        "JNI: Ativo\n"
        "Memoria nativa: Disponivel",
        info,
        architecture
    );

    return env->NewStringUTF(result);
}

// ==========================================
// TESTE DE MEMÓRIA
// ==========================================

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_pesnative_NativeRuntime_nativeTestMemory(
        JNIEnv* env,
        jobject /* instance */) {

    (void) env;

    // Teste malloc
    void* memory = pes_malloc(1024);

    if (memory == nullptr) {
        return JNI_FALSE;
    }

    std::memset(memory, 0, 1024);

    // Teste realloc
    void* resized = pes_realloc(memory, 2048);

    if (resized == nullptr) {
        pes_free(memory);
        return JNI_FALSE;
    }

    // Teste calloc
    unsigned char* zeroMemory =
        static_cast<unsigned char*>(
            pes_calloc(16, sizeof(unsigned char))
        );

    if (zeroMemory == nullptr) {
        pes_free(resized);
        return JNI_FALSE;
    }

    // Verifica inicialização com zeros
    bool valid = true;

    for (int i = 0; i < 16; i++) {
        if (zeroMemory[i] != 0) {
            valid = false;
            break;
        }
    }

    // Libera as alocações
    pes_free(zeroMemory);
    pes_free(resized);

    return valid ? JNI_TRUE : JNI_FALSE;
}

// ==========================================
// INICIALIZAÇÃO JNI
// ==========================================

JNIEXPORT jint JNICALL
JNI_OnLoad(
        JavaVM* vm,
        void* reserved) {

    (void) vm;
    (void) reserved;

    return JNI_VERSION_1_6;
}
