
cmake_minimum_required(VERSION 3.22.1)

project("nexora_core")

add_library(
    nexora_core
    SHARED
    native-lib.cpp
)

find_library(
    log-lib
    log
)

target_link_libraries(
    nexora_core
    ${log-lib}
    ${CMAKE_DL_LIBS}
)
