cmake_minimum_required(VERSION 3.22.1)

project("pesnative")

# ==================================================
# CONFIGURACAO DO C++
# ==================================================

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# ==================================================
# BIBLIOTECA NATIVA PES 2019
# ==================================================

add_library(
    pesnative
    SHARED

    # --------------------------------------------------
    # RUNTIME PRINCIPAL
    # --------------------------------------------------

    native-lib.cpp

    # --------------------------------------------------
    # TRADUTOR ARM64
    # --------------------------------------------------

    Arm64Translator.cpp
    TranslatorTest.cpp

    # --------------------------------------------------
    # DECODER X64
    # --------------------------------------------------

    X64Decoder.cpp

    # --------------------------------------------------
    # COMPATIBILIDADE DE MEMORIA WINDOWS
    # --------------------------------------------------

    WindowsMemoryCompat.cpp

    # --------------------------------------------------
    # CARREGADOR PE
    # --------------------------------------------------

    PeLoader.cpp
    PeSession.cpp

    # --------------------------------------------------
    # TESTES UCRT - CTYPE
    # --------------------------------------------------

    native-lib-ucrt-ctype.cpp

    # --------------------------------------------------
    # TESTES UCRT - WCTYPE
    # --------------------------------------------------

    native-lib-ucrt-wctype.cpp

    # --------------------------------------------------
    # TESTES UCRT - WCHAR
    # --------------------------------------------------

    native-lib-ucrt-wchar.cpp

    # --------------------------------------------------
    # TESTES UCRT - CONVERSAO NUMERICA WCHAR
    # --------------------------------------------------

    native-lib-ucrt-wchar-convert.cpp

    # --------------------------------------------------
    # TESTES UCRT - MULTIBYTE
    # --------------------------------------------------

    native-lib-ucrt-multibyte.cpp

    # --------------------------------------------------
    # TESTES UCRT - LOCALE
    # --------------------------------------------------

    native-lib-ucrt-locale.cpp

    # --------------------------------------------------
    # TESTES UCRT - AMBIENTE
    # --------------------------------------------------

    native-lib-ucrt-environment.cpp

    # --------------------------------------------------
    # TESTES UCRT - PROCESSO
    # --------------------------------------------------

    native-lib-ucrt-process.cpp

    # --------------------------------------------------
    # TESTES UCRT - THREADS
    # --------------------------------------------------

    native-lib-ucrt-threads.cpp
)

# ==================================================
# DIRETORIO DE INCLUDES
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
    PRIVATE
    ${android-log-lib}
)

# ==================================================
# OPCOES DE COMPILACAO
# ==================================================

target_compile_options(
    pesnative
    PRIVATE

    -Wall
    -Wextra
    -Wno-unused-parameter
)

# ==================================================
# DEFINICOES DO PROJETO
# ==================================================

target_compile_definitions(
    pesnative
    PRIVATE

    PESNATIVE_ANDROID=1
    PESNATIVE_UCRT_TESTS=1
    PESNATIVE_UCRT_THREADS=1
)

# ==================================================
# INFORMACOES DE CONFIGURACAO
# ==================================================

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
message(STATUS "Teste HEAP UCRT: JNI incluido em native-lib.cpp")

message(STATUS "========================================")
