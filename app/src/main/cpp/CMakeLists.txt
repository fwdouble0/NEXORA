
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
)

# Use the final library name as the CMake target name.
# This avoids a separate OUTPUT_NAME mapping.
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
