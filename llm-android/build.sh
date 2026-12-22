#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# Builds the local language model library (llama.cpp) for the app, 64-bit ARM only, and for this computer,
# which the unit tests and a manual run can load.
# Needs git, cmake, ninja (or make) and the Android NDK in ANDROID_NDK_HOME.
set -e
cd "$(dirname "$0")"
LLAMA_TAG=b13209
JOBS=${JOBS:-2}
if [ ! -d llama.cpp ]; then
    git clone --depth 1 --branch "$LLAMA_TAG" https://github.com/ggml-org/llama.cpp llama.cpp
fi
GENERATOR=$(command -v ninja >/dev/null && echo Ninja || echo "Unix Makefiles")

# the phone: armv8.2-a with dot product and half precision. Many cheaper 64-bit phones (Cortex-A53 and A73 cores) were sold
# without them long after 2018, there the library would crash, so LocalLlm.kt checks the processor before loading it.
# llama.cpp needs Android 7 (API 24), on older versions the library does not load and the AI writing does not run
cmake -S . -B build-android -G "$GENERATOR" \
    -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-24 -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release -DGGML_NATIVE=OFF -DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16
cmake --build build-android --target winter_llm -j "$JOBS"
"$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-strip --strip-unneeded build-android/libwinter_llm.so
cp build-android/libwinter_llm.so ../app/src/main/jniLibs/arm64-v8a/

# this computer, for the tests
if [ -z "$SKIP_HOST" ]; then
    cmake -S . -B build-host -G "$GENERATOR" -DCMAKE_BUILD_TYPE=Release -DGGML_NATIVE=OFF
    cmake --build build-host --target winter_llm -j "$JOBS"
fi
