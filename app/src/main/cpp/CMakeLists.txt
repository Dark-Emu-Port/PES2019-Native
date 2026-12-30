cmake_minimum_required(VERSION 3.22.1)

project("pesnative")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(
    pesnative
    SHARED

    # Runtime principal
    native-lib.cpp

    # Tradutor ARM64
    Arm64Translator.cpp
    TranslatorTest.cpp

    # Decoder x64
    X64Decoder.cpp

    # Compatibilidade de memória Windows
    WindowsMemoryCompat.cpp

    # Carregador PE
    PeLoader.cpp
    PeSession.cpp

    # Testes UCRT
    native-lib-ucrt-ctype.cpp
    native-lib-ucrt-wctype.cpp
    native-lib-ucrt-wchar.cpp
    native-lib-ucrt-wchar-convert.cpp
    native-lib-ucrt-multibyte.cpp
    native-lib-ucrt-locale.cpp
    native-lib-ucrt-environment.cpp
    native-lib-ucrt-process.cpp
    native-lib-ucrt-threads.cpp

    # FILESYSTEM
    native-lib-ucrt-filesystem.cpp

    # ERROR
    native-lib-ucrt-error.cpp
)

target_include_directories(
    pesnative
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

find_library(
    android-log-lib
    log
)

target_link_libraries(
    pesnative
    PRIVATE
    ${android-log-lib}
)

target_compile_options(
    pesnative
    PRIVATE
    -Wall
    -Wextra
    -Wno-unused-parameter
)

target_compile_definitions(
    pesnative
    PRIVATE
    PESNATIVE_ANDROID=1
    PESNATIVE_UCRT_TESTS=1
    PESNATIVE_UCRT_THREADS=1
    PESNATIVE_UCRT_FILESYSTEM=1
    PESNATIVE_UCRT_ERROR=1
)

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

message(STATUS "Teste HEAP UCRT: JNI incluido em native-lib.cpp")

message(STATUS "========================================")
