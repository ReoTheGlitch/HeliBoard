# SPDX-License-Identifier: GPL-3.0-only
# JNI bridge from the keyboard to whisper.cpp (https://github.com/ggml-org/whisper.cpp, MIT), offline speech recognition.
# Built with build.sh into app/src/main/jniLibs, and for this computer for the unit tests.
cmake_minimum_required(VERSION 3.14)
project(whisper_jni C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(WHISPER_SRC "${CMAKE_CURRENT_SOURCE_DIR}/whisper.cpp" CACHE PATH "whisper.cpp sources")

# one library with everything inside, only the CPU, no OpenMP (would need its own .so on Android)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_BLAS OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
if (ANDROID)
    # all 64-bit ARM phones; build.sh sets -march for the faster variant
    set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
endif()

add_subdirectory(${WHISPER_SRC} whisper EXCLUDE_FROM_ALL)

if (NOT DEFINED WHISPER_JNI_NAME)
    set(WHISPER_JNI_NAME whisper_jni)
endif()
add_library(${WHISPER_JNI_NAME} SHARED src/whisper_jni.cpp)
target_link_libraries(${WHISPER_JNI_NAME} PRIVATE whisper)
target_compile_options(${WHISPER_JNI_NAME} PRIVATE -fvisibility=hidden -ffunction-sections -fdata-sections)
target_link_options(${WHISPER_JNI_NAME} PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL -s)
if (ANDROID)
    find_library(LOG_LIB log)
    target_link_libraries(${WHISPER_JNI_NAME} PRIVATE ${LOG_LIB})
    # 16 KB pages (Android 15+)
    target_link_options(${WHISPER_JNI_NAME} PRIVATE -Wl,-z,max-page-size=16384)
else()
    find_package(JNI REQUIRED)
    target_include_directories(${WHISPER_JNI_NAME} PRIVATE ${JNI_INCLUDE_DIRS})
endif()
