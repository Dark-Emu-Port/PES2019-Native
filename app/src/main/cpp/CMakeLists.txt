cmake_minimum_required(VERSION 3.22.1)

project("pesnative" LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

set(NATIVE_SOURCE
        "${CMAKE_CURRENT_SOURCE_DIR}/native-lib.cpp"
)

add_library(
        pesnative
        SHARED
        "${NATIVE_SOURCE}"
        PeLoader.cpp
)

target_include_directories(
        pesnative
        PRIVATE
        "${CMAKE_CURRENT_SOURCE_DIR}"
)

find_library(
        log-lib
        log
)

find_package(Threads REQUIRED)

target_link_libraries(
        pesnative
        PRIVATE
        ${log-lib}
        Threads::Threads
)
