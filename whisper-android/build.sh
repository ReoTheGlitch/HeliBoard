#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# Builds whisper.cpp (offline speech recognition, MIT) with a small JNI bridge for the app (64-bit ARM, needs the
# Android NDK in ANDROID_NDK_HOME, cmake and git) and for this computer, which the unit tests load.
# Two libraries for the phone: libwhisper_jni.so runs on every 64-bit ARM phone, libwhisper_jni_fp16.so is faster on
# ARMv8.2 phones with half floats and dot product (most phones from about 2019 on); the app picks one at runtime.
set -e
cd "$(dirname "$0")"
WHISPER_VERSION=v1.9.6
JOBS=${JOBS:-2}
if [ ! -d whisper.cpp ]; then
    git clone --depth 1 --branch $WHISPER_VERSION https://github.com/ggml-org/whisper.cpp.git whisper.cpp
fi
NDK=${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/28.0.13004108}
android() { # name, extra flags
    cmake -S . -B build/android-$1 -G Ninja -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a \
        -DANDROID_PLATFORM=android-21 -DWHISPER_JNI_NAME=$1 -DCMAKE_C_FLAGS="$2" -DCMAKE_CXX_FLAGS="$2"
    cmake --build build/android-$1 --target $1 -j "$JOBS"
    cp build/android-$1/lib$1.so ../app/src/main/jniLibs/arm64-v8a/
}
android whisper_jni "-march=armv8-a"
android whisper_jni_fp16 "-march=armv8.2-a+fp16+dotprod"
cmake -S . -B build/host -G Ninja -DCMAKE_BUILD_TYPE=Release
cmake --build build/host --target whisper_jni -j "$JOBS"
