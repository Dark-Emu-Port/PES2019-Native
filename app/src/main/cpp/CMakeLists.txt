cmake_minimum_required(VERSION 3.22.1)

project(pesnative LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(pesnative SHARED
    native-lib.cpp

    # Carregador PE
    PeLoader.cpp
    PeSession.cpp

    # Compatibilidade Windows
    WindowsMemoryCompat.cpp

    # Tradução x64 para ARM64
    X64Decoder.cpp
    Arm64Translator.cpp
    TranslatorTest.cpp

    # Compatibilidade UCRT
    native-lib-ucrt-ctype.cpp
    native-lib-ucrt-wctype.cpp
)

target_include_directories(pesnative PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

target_compile_features(pesnative PRIVATE cxx_std_17)

find_library(log-lib log)
find_library(android-lib android)

target_link_libraries(pesnative PRIVATE
    ${log-lib}
    ${android-lib}
)
