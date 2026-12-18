#!/usr/bin/env bash
# Builds libfileexplorer_core.so for Android into ../app/src/main/jniLibs/<abi>/
# One-time setup:
#   rustup update            (Rust 1.85 or newer)
#   rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
#   cargo install cargo-ndk
#   export ANDROID_NDK_HOME=<path to NDK>   (Android Studio > SDK Manager > SDK Tools > NDK (Side by side))
set -euo pipefail
cd "$(dirname "$0")"
command -v cargo-ndk >/dev/null || { echo "cargo-ndk missing: cargo install cargo-ndk"; exit 1; }
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to your NDK folder}"
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o ../app/src/main/jniLibs build --release
echo "OK -> app/src/main/jniLibs/*/libfileexplorer_core.so"
