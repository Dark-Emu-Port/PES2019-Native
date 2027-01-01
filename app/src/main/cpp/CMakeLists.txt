cmake_minimum_required(VERSION 3.22.1)

project("pesnative")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# ======================================================
# BIBLIOTECA NATIVA PRINCIPAL
# ======================================================

add_library(
    pesnative
    SHARED

    # ==================================================
    # RUNTIME PRINCIPAL
    # ==================================================
    native-lib.cpp

    # ==================================================
    # TRADUTOR ARM64
    # ==================================================
    Arm64Translator.cpp
    TranslatorTest.cpp

    # ==================================================
    # DECODER X64
    # ==================================================
    X64Decoder.cpp

    # ==================================================
    # COMPATIBILIDADE DE MEMORIA WINDOWS
    # ==================================================
    WindowsMemoryCompat.cpp

    # ==================================================
    # CARREGADOR PE
    # ==================================================
    PeLoader.cpp
    PeSession.cpp

    # ==================================================
    # TESTES UCRT - CTYPE / WCHAR / OUTROS
    # ==================================================
    native-lib-ucrt-ctype.cpp
    native-lib-ucrt-wctype.cpp
    native-lib-ucrt-wchar.cpp
    native-lib-ucrt-wchar-convert.cpp
    native-lib-ucrt-multibyte.cpp
    native-lib-ucrt-locale.cpp
    native-lib-ucrt-environment.cpp
    native-lib-ucrt-process.cpp
    native-lib-ucrt-threads.cpp

    # ==================================================
    # TESTES UCRT - FILESYSTEM
    # ==================================================
    native-lib-ucrt-filesystem.cpp

    # ==================================================
    # TESTES UCRT - ERROR
    # ==================================================
    native-lib-ucrt-error.cpp

    # ==================================================
    # TESTES UCRT - SIGNAL
    # ==================================================
    native-lib-ucrt-signal.cpp

    # ==================================================
    # TESTES UCRT - SEARCH / SORT
    # ==================================================
    native-lib-ucrt-search-sort.cpp
)

# ======================================================
# INCLUDES
# ======================================================

target_include_directories(
    pesnative
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

# ======================================================
# ANDROID LOG
# ======================================================

find_library(
    android-log-lib
    log
)

target_link_libraries(
    pesnative
    PRIVATE
    ${android-log-lib}
)

# ======================================================
# OPCOES DE COMPILACAO
# ======================================================

target_compile_options(
    pesnative
    PRIVATE
    -Wall
    -Wextra
    -Wno-unused-parameter
)

# ======================================================
# DEFINICOES DO PROJETO
# ======================================================

target_compile_definitions(
    pesnative
    PRIVATE

    PESNATIVE_ANDROID=1

    PESNATIVE_UCRT_TESTS=1
    PESNATIVE_UCRT_THREADS=1
    PESNATIVE_UCRT_FILESYSTEM=1
    PESNATIVE_UCRT_ERROR=1
    PESNATIVE_UCRT_SIGNAL=1
    PESNATIVE_UCRT_SEARCH_SORT=1
)

# ======================================================
# RELATORIO DE CONFIGURACAO
# ======================================================

message(STATUS "========================================")
message(STATUS "PES 2019 NATIVE")
message(STATUS "Configuracao CMake")
message(STATUS "========================================")

message(STATUS "Biblioteca: pesnative")
message(STATUS "Linguagem: C++")
message(STATUS "Padrao: C++17")
message(STATUS "Arquitetura Android: ARM64")

message(STATUS "Testes UCRT: Habilitados")

message(STATUS "Tradutor ARM64: Incluido")
message(STATUS "Decoder x64: Incluido")
message(STATUS "Carregador PE: Incluido")
message(STATUS "Compatibilidade de memoria: Incluida")

message(STATUS "Testes CTYPE: Incluidos")
message(STATUS "Testes WCTYPE: Incluidos")
message(STATUS "Testes WCHAR: Incluidos")
message(STATUS "Conversao WCHAR: Incluida")
message(STATUS "Conversao MULTIBYTE: Incluida")
message(STATUS "Testes LOCALE: Incluidos")
message(STATUS "Testes ENVIRONMENT: Incluidos")
message(STATUS "Testes PROCESS: Incluidos")
message(STATUS "Testes THREADS: Incluidos")
message(STATUS "Testes FILESYSTEM: Incluidos")
message(STATUS "Testes ERROR: Incluidos")
message(STATUS "Testes SIGNAL: Incluidos")
message(STATUS "Testes SEARCH / SORT: Incluidos")

message(STATUS "APIs SEARCH / SORT: qsort e bsearch")
message(STATUS "Implementacao exercitada no Android: Bionic")

message(STATUS "Teste HEAP UCRT: JNI incluido em native-lib.cpp")

message(STATUS "========================================")
