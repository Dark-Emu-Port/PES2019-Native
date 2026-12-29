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

    # Tradução ARM64
    Arm64Translator.cpp
    TranslatorTest.cpp

    # Decodificador x64
    X64Decoder.cpp

    # Compatibilidade de memória Windows
    WindowsMemoryCompat.cpp

    # Carregamento PE
    PeLoader.cpp
    PeSession.cpp

    # Testes UCRT - CTYPE
    native-lib-ucrt-ctype.cpp

    # Testes UCRT - WCTYPE
    native-lib-ucrt-wctype.cpp

    # Testes UCRT - WCHAR
    native-lib-ucrt-wchar.cpp

    # Testes UCRT - conversão numérica WCHAR
    native-lib-ucrt-wchar-convert.cpp

    # Testes UCRT - conversões multibyte
    native-lib-ucrt-multibyte.cpp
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
)
