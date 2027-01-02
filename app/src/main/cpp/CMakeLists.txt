cmake_minimum_required(VERSION 3.22.1)

project(PES2019Native LANGUAGES C CXX)

# ============================================================
# CONFIGURACAO DO PROJETO
# ============================================================

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# ============================================================
# BIBLIOTECA NATIVA PRINCIPAL
# ============================================================

add_library(
    pesnative
    SHARED

    # --------------------------------------------------------
    # RUNTIME PRINCIPAL
    # --------------------------------------------------------

    native-lib.cpp
    NativeDeepTestSuite.cpp

    # --------------------------------------------------------
    # TRADUTOR ARM64 / X64
    # --------------------------------------------------------

    Arm64Translator.cpp
    TranslatorTest.cpp
    X64Decoder.cpp

    # --------------------------------------------------------
    # COMPATIBILIDADE DE MEMORIA WINDOWS
    # --------------------------------------------------------

    WindowsMemoryCompat.cpp

    # --------------------------------------------------------
    # CARREGADOR PE
    # --------------------------------------------------------

    PeLoader.cpp
    PeSession.cpp

    # --------------------------------------------------------
    # UCRT - CTYPE
    # --------------------------------------------------------

    native-lib-ucrt-ctype.cpp

    # --------------------------------------------------------
    # UCRT - WCTYPE
    # --------------------------------------------------------

    native-lib-ucrt-wctype.cpp

    # --------------------------------------------------------
    # UCRT - WCHAR
    # --------------------------------------------------------

    native-lib-ucrt-wchar.cpp

    # --------------------------------------------------------
    # UCRT - CONVERSAO WCHAR
    # --------------------------------------------------------

    native-lib-ucrt-wchar-convert.cpp

    # --------------------------------------------------------
    # UCRT - MULTIBYTE
    # --------------------------------------------------------

    native-lib-ucrt-multibyte.cpp

    # --------------------------------------------------------
    # UCRT - LOCALE
    # --------------------------------------------------------

    native-lib-ucrt-locale.cpp

    # --------------------------------------------------------
    # UCRT - ENVIRONMENT
    # --------------------------------------------------------

    native-lib-ucrt-environment.cpp

    # --------------------------------------------------------
    # UCRT - PROCESS
    # --------------------------------------------------------

    native-lib-ucrt-process.cpp

    # --------------------------------------------------------
    # UCRT - THREADS
    # --------------------------------------------------------

    native-lib-ucrt-threads.cpp

    # --------------------------------------------------------
    # UCRT - FILESYSTEM
    # --------------------------------------------------------

    native-lib-ucrt-filesystem.cpp

    # --------------------------------------------------------
    # UCRT - ERROR
    # --------------------------------------------------------

    native-lib-ucrt-error.cpp

    # --------------------------------------------------------
    # UCRT - SIGNAL
    # --------------------------------------------------------

    native-lib-ucrt-signal.cpp

    # --------------------------------------------------------
    # UCRT - SEARCH / SORT
    # --------------------------------------------------------

    native-lib-ucrt-search-sort.cpp

    # --------------------------------------------------------
    # UCRT - CONIO
    # --------------------------------------------------------

    native-lib-ucrt-conio.cpp

    # --------------------------------------------------------
    # UCRT - RUNTIME
    # --------------------------------------------------------

    native-lib-ucrt-runtime.cpp
)

# ============================================================
# DIRETORIOS DE INCLUSAO
# ============================================================

target_include_directories(
    pesnative
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

# ============================================================
# DEFINICOES DE COMPILACAO
# ============================================================

target_compile_definitions(
    pesnative
    PRIVATE

    PESNATIVE_ANDROID=1
    PESNATIVE_UCRT_TESTS=1

    # Threads
    PESNATIVE_UCRT_THREADS=1

    # Filesystem
    PESNATIVE_UCRT_FILESYSTEM=1

    # Error
    PESNATIVE_UCRT_ERROR=1

    # Signal
    PESNATIVE_UCRT_SIGNAL=1

    # Search / Sort
    PESNATIVE_UCRT_SEARCH_SORT=1

    # CONIO
    PESNATIVE_UCRT_CONIO=1

    # Runtime
    PESNATIVE_UCRT_RUNTIME=1
)

# ============================================================
# OPCOES DE COMPILACAO C++
# ============================================================

target_compile_options(
    pesnative
    PRIVATE

    -Wall
    -Wextra
    -Wno-unused-parameter
)

# ============================================================
# BIBLIOTECAS ANDROID
# ============================================================

find_library(
    ANDROID_LOG_LIBRARY
    log
)

target_link_libraries(
    pesnative
    PRIVATE
    ${ANDROID_LOG_LIBRARY}
)

# ============================================================
# CONFIGURACAO DOS MODULOS
# ============================================================

message(STATUS "========================================")
message(STATUS "PES 2019 NATIVE - CONFIGURACAO CMAKE")
message(STATUS "========================================")

message(STATUS "Arquitetura alvo: Android ARM64")
message(STATUS "Linguagem: C++17")
message(STATUS "Biblioteca: pesnative")

message(STATUS "Deep Test Suite: INCLUDED")

message(STATUS "Tradutor ARM64/X64: ENABLED")
message(STATUS "Windows Memory Compatibility: ENABLED")
message(STATUS "PE Loader: ENABLED")
message(STATUS "PE Session: ENABLED")

message(STATUS "UCRT CTYPE: ENABLED")
message(STATUS "UCRT WCTYPE: ENABLED")
message(STATUS "UCRT WCHAR: ENABLED")
message(STATUS "UCRT WCHAR CONVERT: ENABLED")
message(STATUS "UCRT MULTIBYTE: ENABLED")
message(STATUS "UCRT LOCALE: ENABLED")
message(STATUS "UCRT ENVIRONMENT: ENABLED")
message(STATUS "UCRT PROCESS: ENABLED")
message(STATUS "UCRT THREADS: ENABLED")
message(STATUS "UCRT FILESYSTEM: ENABLED")
message(STATUS "UCRT ERROR: ENABLED")
message(STATUS "UCRT SIGNAL: ENABLED")
message(STATUS "UCRT SEARCH/SORT: ENABLED")
message(STATUS "UCRT CONIO: ENABLED")
message(STATUS "UCRT RUNTIME: ENABLED")

message(STATUS "Heap tests: INCLUDED IN native-lib.cpp")

message(STATUS "========================================")
message(STATUS "PES 2019 NATIVE - CMAKE CONFIGURED")
message(STATUS "========================================")
