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

    # Runtime principal
    native-lib.cpp

    # Tradutor ARM64 / x64
    Arm64Translator.cpp
    TranslatorTest.cpp
    X64Decoder.cpp

    # Compatibilidade de memoria Windows
    WindowsMemoryCompat.cpp

    # Carregador PE
    PeLoader.cpp
    PeSession.cpp

    # ==================================================
    # TESTES UCRT
    # ==================================================

    # Memoria
    native-lib-ucrt-memory.cpp

    # Strings
    native-lib-ucrt-strings.cpp

    # Entrada e saida
    native-lib-ucrt-stdio.cpp

    # Matematica
    native-lib-ucrt-math.cpp

    # Data e hora
    native-lib-ucrt-time.cpp

    # CTYPE
    native-lib-ucrt-ctype.cpp

    # WCTYPE
    native-lib-ucrt-wctype.cpp

    # WCHAR
    native-lib-ucrt-wchar.cpp

    # Conversao numerica WCHAR
    native-lib-ucrt-wchar-convert.cpp

    # Conversoes MULTIBYTE
    native-lib-ucrt-multibyte.cpp

    # LOCALE
    native-lib-ucrt-locale.cpp
)

# ==================================================
# DIRETORIOS DE INCLUDES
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
)
