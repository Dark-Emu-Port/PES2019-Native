#include <jni.h>
#include <cstdlib>
#include <cstddef>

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

JNIEXPORT jint JNICALL JNI_OnLoad(
    JavaVM* vm,
    void* reserved
) {
    (void) vm;
    (void) reserved;

    return JNI_VERSION_1_6;
}
