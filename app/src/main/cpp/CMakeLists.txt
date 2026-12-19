
cmake_minimum_required(VERSION 3.22.1)

project("nexora_core" LANGUAGES C CXX ASM)

add_library(
    nexora_core
    SHARED
    native-lib.cpp
)

add_library(
    PlayFabMultiplayer
    SHARED
    playfab_stub.S
)

add_library(
    MallocRedirect
    SHARED
    malloc_redirect_stub.c
)

find_library(log-lib log)

target_link_libraries(
    nexora_core
    ${log-lib}
    ${CMAKE_DL_LIBS}
)
