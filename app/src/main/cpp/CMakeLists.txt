cmake_minimum_required(VERSION 3.22.1)

project(PES2019Native)

add_library(
    pesnative
    SHARED
    native-lib.cpp
)

target_compile_features(
    pesnative
    PRIVATE
    cxx_std_17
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
