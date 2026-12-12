# SPDX-License-Identifier: GPL-3.0-only
# JNI bridge from the keyboard to llama.cpp (https://github.com/ggml-org/llama.cpp, MIT), a local language model
# for the writing tools. Built with build.sh into app/src/main/jniLibs.
# llama.cpp and ggml are linked in statically and not exported, so another library with its own ggml
# (e.g. whisper.cpp) can be in the same app.
cmake_minimum_required(VERSION 3.14...3.28)
project(winter_llm C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(CMAKE_VISIBILITY_INLINES_HIDDEN ON)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)

add_subdirectory(llama.cpp llama EXCLUDE_FROM_ALL)

find_package(JNI QUIET)

add_library(winter_llm SHARED src/winter_llm.cpp)
target_link_libraries(winter_llm PRIVATE llama)
if (ANDROID)
    target_link_libraries(winter_llm PRIVATE log)
elseif (JNI_FOUND)
    target_include_directories(winter_llm PRIVATE ${JNI_INCLUDE_DIRS})
endif()
# only the JNI functions are visible, the static ggml stays inside
target_link_options(winter_llm PRIVATE -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,-z,max-page-size=16384)
