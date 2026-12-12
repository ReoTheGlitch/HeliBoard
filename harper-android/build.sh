#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-only
# Builds the Harper grammar checker library for the app (needs Rust, cargo-ndk and the Android NDK in ANDROID_NDK_HOME)
# and for this computer, which the unit tests load.
# rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android && cargo install cargo-ndk
set -e
cd "$(dirname "$0")"
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o ../app/src/main/jniLibs build --release
cargo build --release
