cmake_minimum_required(VERSION 3.22.1)
project(pesnative LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
add_library(pesnative SHARED
    native-lib.cpp
    PeLoader.cpp
    PeSession.cpp
    WindowsMemoryCompat.cpp
    X64Decoder.cpp
    Arm64Translator.cpp
    TranslatorTest.cpp
)
target_include_directories(pesnative PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_features(pesnative PRIVATE cxx_std_17)
find_library(log-lib log)
find_library(android-lib android)
target_link_libraries(pesnative PRIVATE ${log-lib} ${android-lib})
