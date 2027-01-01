cmake_minimum_required(VERSION 3.22.1)

project("pesnative")

# ==================================================
# CONFIGURAÇÃO DO C++
# ==================================================

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# ==================================================
# BIBLIOTECA NATIVA PRINCIPAL
# ==================================================

add_library(
    pesnative
    SHARED

    # Runtime principal
    native-lib.cpp

    # Tradutor ARM64 / x86-64
    Arm64Translator.cpp
    TranslatorTest.cpp
    X64Decoder.cpp

    # Compatibilidade Windows
    WindowsMemoryCompat.cpp

    # Carregamento e sessão PE
    PeLoader.cpp
    PeSession.cpp

    # ==================================================
    # TESTES UCRT
    # ==================================================

    # CTYPE
    native-lib-ucrt-ctype.cpp

    # WCTYPE
    native-lib-ucrt-wctype.cpp

    # WCHAR
    native-lib-ucrt-wchar.cpp

    # Conversão WCHAR
    native-lib-ucrt-wchar-convert.cpp

    # MULTIBYTE
    native-lib-ucrt-multibyte.cpp

    # LOCALE
    native-lib-ucrt-locale.cpp

    # ENVIRONMENT
    native-lib-ucrt-environment.cpp

    # PROCESS
    native-lib-ucrt-process.cpp

    # THREADS
    native-lib-ucrt-threads.cpp

    # FILESYSTEM
    native-lib-ucrt-filesystem.cpp

    # ERROR
    native-lib-ucrt-error.cpp

    # SIGNAL
    native-lib-ucrt-signal.cpp

    # SEARCH / SORT
    native-lib-ucrt-search-sort.cpp

    # CONIO
    native-lib-ucrt-conio.cpp
)

# ==================================================
# DIRETÓRIOS DE INCLUSÃO
# ==================================================

target_include_directories(
    pesnative
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

# ==================================================
# BIBLIOTECA ANDROID LOG
# ==================================================

find_library(
    android-log-lib
    log
)

# ==================================================
# VINCULAÇÃO DAS BIBLIOTECAS
# ==================================================

target_link_libraries(
    pesnative
    PRIVATE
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
# DEFINIÇÕES DE COMPILAÇÃO
# ==================================================

target_compile_definitions(
    pesnative
    PRIVATE

    # Plataforma
    PESNATIVE_ANDROID=1

    # Testes UCRT
    PESNATIVE_UCRT_TESTS=1

    # THREADS
    PESNATIVE_UCRT_THREADS=1

    # FILESYSTEM
    PESNATIVE_UCRT_FILESYSTEM=1

    # ERROR
    PESNATIVE_UCRT_ERROR=1

    # SIGNAL
    PESNATIVE_UCRT_SIGNAL=1

    # SEARCH / SORT
    PESNATIVE_UCRT_SEARCH_SORT=1

    # CONIO
    PESNATIVE_UCRT_CONIO=1
)

# ==================================================
# MENSAGENS DE CONFIGURAÇÃO
# ==================================================

message(STATUS "========================================")
message(STATUS "PES 2019 NATIVE - CONFIGURACAO NATIVA")
message(STATUS "========================================")

message(STATUS "Projeto: pesnative")
message(STATUS "Linguagem: C++17")
message(STATUS "Plataforma: Android")
message(STATUS "Arquitetura esperada: ARM64")
message(STATUS "Biblioteca: libpesnative.so")

message(STATUS "Tradutor ARM64 / x86-64: habilitado")
message(STATUS "Compatibilidade Windows: habilitada")
message(STATUS "Carregador PE: habilitado")

message(STATUS "UCRT CTYPE: habilitado")
message(STATUS "UCRT WCTYPE: habilitado")
message(STATUS "UCRT WCHAR: habilitado")
message(STATUS "UCRT WCHAR CONVERT: habilitado")
message(STATUS "UCRT MULTIBYTE: habilitado")
message(STATUS "UCRT LOCALE: habilitado")
message(STATUS "UCRT ENVIRONMENT: habilitado")
message(STATUS "UCRT PROCESS: habilitado")
message(STATUS "UCRT THREADS: habilitado")
message(STATUS "UCRT HEAP: habilitado no runtime principal")
message(STATUS "UCRT FILESYSTEM: habilitado")
message(STATUS "UCRT ERROR: habilitado")
message(STATUS "UCRT SIGNAL: habilitado")
message(STATUS "UCRT SEARCH / SORT: habilitado")
message(STATUS "UCRT CONIO virtual: habilitado")

message(STATUS "========================================")
message(STATUS "Configuracao CMake concluida")
message(STATUS "========================================")
