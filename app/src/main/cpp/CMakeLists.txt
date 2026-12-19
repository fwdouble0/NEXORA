
cmake_minimum_required(VERSION 3.22.1)

project(nexora_core LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(
    nexora_core
    SHARED
    native-lib.cpp
)

add_library(
    PlayFabMultiplayer
    SHARED
    playfab_stub.c
)

add_library(
    MallocRedirect
    SHARED
    malloc_redirect_stub.c
)

find_library(log-lib log)

target_link_libraries(
    nexora_core
    PRIVATE
    ${log-lib}
    ${CMAKE_DL_LIBS}
)
