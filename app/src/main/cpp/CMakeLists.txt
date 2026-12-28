cmake_minimum_required(VERSION 3.22.1)

project("pesnative")

# ==================================================
# CONFIGURAÇÃO DO C++ 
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

    # ==================================================
    # TESTES UCRT
    # ==================================================

    # Memória
    native-lib-ucrt-memory.cpp

    # Strings
    native-lib-ucrt-strings.cpp

    # Entrada e saída
    native-lib-ucrt-stdio.cpp

    # Matemática
    native-lib-ucrt-math.cpp

    # Data e hora
    native-lib-ucrt-time.cpp

    # Classificação de caracteres
    native-lib-ucrt-ctype.cpp

    # Classificação de caracteres wide
    native-lib-ucrt-wctype.cpp

    # Manipulação de strings wide
    native-lib-ucrt-wchar.cpp
)

# ==================================================
# DIRETÓRIOS DE INCLUSÃO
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

# ==================================================
# LINKAGEM
# ==================================================

target_link_libraries(
    pesnative
    ${android-log-lib}
)

# ==================================================
# OPÇÕES DE COMPILAÇÃO
# ==================================================

target_compile_options(
    pesnative
    PRIVATE
    -Wall
    -Wextra
    -Wno-unused-parameter
)

# ==================================================
# DEFINIÇÕES
# ==================================================

target_compile_definitions(
    pesnative
    PRIVATE
    PESNATIVE_ANDROID=1
    PESNATIVE_UCRT_TESTS=1
)
