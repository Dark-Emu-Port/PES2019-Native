cmake_minimum_required(VERSION 3.22.1)

project(pesnative LANGUAGES C CXX)

# ======================================================
# CONFIGURACAO C++
# ======================================================

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# ======================================================
# BIBLIOTECA NATIVA ANDROID
# ======================================================

add_library(
    pesnative
    SHARED

    # Runtime JNI
    native-lib.cpp

    # Carregador PE
    PeLoader.cpp

    # Compatibilidade de memoria Windows
    WindowsMemoryCompat.cpp

    # Tradutor x86-64 para ARM64
    X64Decoder.cpp
    Arm64Translator.cpp
    TranslatorTest.cpp
)

# ======================================================
# DIRETORIO DOS HEADERS
# ======================================================

target_include_directories(
    pesnative
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

# ======================================================
# RECURSOS DO COMPILADOR
# ======================================================

target_compile_features(
    pesnative
    PRIVATE
    cxx_std_17
)

# ======================================================
# BIBLIOTECAS DO ANDROID
# ======================================================

find_library(
    log-lib
    log
)

find_library(
    android-lib
    android
)

target_link_libraries(
    pesnative
    PRIVATE
    ${log-lib}
    ${android-lib}
)
