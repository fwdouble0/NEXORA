
cmake_minimum_required(VERSION 3.22.1)

project("nexora_core" LANGUAGES C CXX ASM)

add_library(
    nexora_core
    SHARED
    native-lib.cpp
)

add_library(
    nexora_playfab_stub
    SHARED
    playfab_stub.S
)

set_target_properties(
    nexora_playfab_stub
    PROPERTIES
    OUTPUT_NAME "PlayFabMultiplayer"
    PREFIX "lib"
    LIBRARY_OUTPUT_DIRECTORY "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}"
)

add_library(
    nexora_malloc_redirect_stub
    SHARED
    malloc_redirect_stub.S
)

set_target_properties(
    nexora_malloc_redirect_stub
    PROPERTIES
    OUTPUT_NAME "MallocRedirect"
    PREFIX "lib"
    LIBRARY_OUTPUT_DIRECTORY "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}"
)

find_library(log-lib log)

target_link_libraries(
    nexora_core
    ${log-lib}
    ${CMAKE_DL_LIBS}
)
