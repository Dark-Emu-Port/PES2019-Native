cmake_minimum_required(VERSION 3.22.1)

project(PES2019Native LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(NATIVE_SOURCE
    "${CMAKE_CURRENT_SOURCE_DIR}/native-lib.cpp"
)

if(NOT EXISTS "${NATIVE_SOURCE}")
    message(FATAL_ERROR
        "Arquivo native-lib.cpp nao encontrado em: ${NATIVE_SOURCE}"
    )
endif()

add_library(
    pesnative
    SHARED
    "${NATIVE_SOURCE}"
)

target_compile_options(
    pesnative
    PRIVATE
    -Wall
    -Wextra
)

find_library(
    log-lib
    log
)

target_link_libraries(
    pesnative
    ${log-lib}
)
