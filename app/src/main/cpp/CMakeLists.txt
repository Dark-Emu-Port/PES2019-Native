cmake_minimum_required(VERSION 3.22.1)

project(PES2019Native LANGUAGES C CXX)

# ==========================================
# PADRÃO C++
# ==========================================

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# ==========================================
# SUPORTE A THREADS NATIVAS
# ==========================================

find_package(Threads REQUIRED)

# ==========================================
# ARQUIVO FONTE
# ==========================================

set(NATIVE_SOURCE
    "${CMAKE_CURRENT_SOURCE_DIR}/native-lib.cpp"
)

if(NOT EXISTS "${NATIVE_SOURCE}")
    message(FATAL_ERROR
        "Arquivo native-lib.cpp nao encontrado em: ${NATIVE_SOURCE}"
    )
endif()

# ==========================================
# BIBLIOTECA NATIVA PESNATIVE
# ==========================================

add_library(
    pesnative
    SHARED
    "${NATIVE_SOURCE}"
)

# ==========================================
# OPÇÕES DE COMPILAÇÃO
# ==========================================

target_compile_options(
    pesnative
    PRIVATE
    -Wall
    -Wextra
)

# ==========================================
# BIBLIOTECA ANDROID LOG
# ==========================================

find_library(
    log-lib
    log
)

if(NOT log-lib)
    message(FATAL_ERROR
        "Biblioteca Android log nao encontrada."
    )
endif()

# ==========================================
# LIGAÇÃO DAS BIBLIOTECAS
# ==========================================

target_link_libraries(
    pesnative
    PRIVATE
    ${log-lib}
    Threads::Threads
)

# ==========================================
# CONFIGURAÇÃO ARM64
# ==========================================

if(ANDROID)
    if(NOT ANDROID_ABI STREQUAL "arm64-v8a")
        message(FATAL_ERROR
            "Arquitetura invalida. Esperado: arm64-v8a"
        )
    endif()
endif()

# ==========================================
# DEFINIÇÕES DO PROJETO
# ==========================================

target_compile_definitions(
    pesnative
    PRIVATE
    PES2019_NATIVE_RUNTIME=1
    PES2019_NATIVE_THREADS=1
    PES2019_NATIVE_MEMORY=1
)

# ==========================================
# VISIBILIDADE
# ==========================================

set_target_properties(
    pesnative
    PROPERTIES
    OUTPUT_NAME "pesnative"
)
