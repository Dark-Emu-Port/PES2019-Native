cmake_minimum_required(VERSION 3.22.1)

project("pesnative")

# ==================================================
# CONFIGURACAO C++
# ==================================================

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# ==================================================
# BIBLIOTECA NATIVA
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

    # Compatibilidade Windows
    WindowsMemoryCompat.cpp

    # Carregador PE
    PeLoader.cpp
    PeSession.cpp

    # Testes UCRT existentes
    native-lib-ucrt-ctype.cpp
    native-lib-ucrt-wctype.cpp
    native-lib-ucrt-wchar.cpp
    native-lib-ucrt-wchar-convert.cpp
    native-lib-ucrt-multibyte.cpp

    # Novo módulo LOCALE
    native-lib-ucrt-locale.cpp
)

# ==================================================
# INCLUDES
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
# DEFINICOES
# ==================================================

target_compile_definitions(
    pesnative
    PRIVATE
    PESNATIVE_ANDROID=1
    PESNATIVE_UCRT_TESTS=1
)
