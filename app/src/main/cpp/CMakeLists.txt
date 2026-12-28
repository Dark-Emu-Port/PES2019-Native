cmake_minimum_required(VERSION 3.22.1)

project("pesnative")

# ==================================================
# CONFIGURAÇÃO DO C++
# ==================================================

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# ==================================================
# BIBLIOTECA NATIVA PESNATIVE
# ==================================================

add_library(
    pesnative
    SHARED

    # Runtime principal e JNI
    native-lib.cpp

    # ==================================================
    # TRADUTOR X64 PARA ARM64
    # ==================================================

    Arm64Translator.cpp
    TranslatorTest.cpp
    X64Decoder.cpp

    # ==================================================
    # COMPATIBILIDADE DE MEMÓRIA WINDOWS
    # ==================================================

    WindowsMemoryCompat.cpp

    # ==================================================
    # CARREGADOR PE
    # ==================================================

    PeLoader.cpp
    PeSession.cpp

    # ==================================================
    # TESTES UCRT - CTYPE
    # ==================================================

    native-lib-ucrt-ctype.cpp

    # ==================================================
    # TESTES UCRT - WCTYPE
    # ==================================================

    native-lib-ucrt-wctype.cpp

    # ==================================================
    # TESTES UCRT - WCHAR
    # ==================================================

    native-lib-ucrt-wchar.cpp
)

# ==================================================
# DIRETÓRIO DOS HEADERS
# ==================================================

target_include_directories(
    pesnative
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

# ==================================================
# BIBLIOTECAS ANDROID
# ==================================================

find_library(
    android-log-lib
    log
)

target_link_libraries(
    pesnative
    ${android-log-lib}
)

# ==================================================
# OPÇÕES DE COMPILAÇÃO
# ==================================================

target_compile_options(
    pesnative
    PRIVATE
    -Wall
    -Wextra
    -Wno-unused-parameter
)

# ==================================================
# DEFINIÇÕES DO PROJETO
# ==================================================

target_compile_definitions(
    pesnative
    PRIVATE
    PESNATIVE_ANDROID=1
    PESNATIVE_UCRT_TESTS=1
)
