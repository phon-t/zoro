#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CORE_DIR="$ROOT_DIR/core"

echo "==> 1. Building host libzoro_core.so & generating UniFFI bindings"
cd "$CORE_DIR"
cargo build --lib --release

HOST_LIB="$CORE_DIR/target/release/libzoro_core.so"
if [[ ! -f "$HOST_LIB" ]]; then
  HOST_LIB="$CORE_DIR/target/release/libzoro_core.dylib"
fi

# Generate Kotlin bindings for Android
mkdir -p "$ROOT_DIR/android/app/src/main/java"
cargo run --bin uniffi-bindgen -- generate \
  --library "$HOST_LIB" \
  --language kotlin \
  --out-dir "$ROOT_DIR/android/app/src/main/java"

# Generate Swift bindings for iOS companion
mkdir -p "$ROOT_DIR/ios/ZoroCore/Generated"
cargo run --bin uniffi-bindgen -- generate \
  --library "$HOST_LIB" \
  --language swift \
  --out-dir "$ROOT_DIR/ios/ZoroCore/Generated"

# Copy host Linux library so JVM/Robolectric tests can load real Rust core
if [[ -f "$CORE_DIR/target/release/libzoro_core.so" ]]; then
  mkdir -p "$ROOT_DIR/android/app/src/test/resources/linux-x86-64"
  cp "$CORE_DIR/target/release/libzoro_core.so" "$ROOT_DIR/android/app/src/test/resources/linux-x86-64/libzoro_core.so"
fi

echo "==> 2. Cross-compiling Rust core for Android (arm64-v8a & x86_64)"
NDK_DIR="${ANDROID_NDK_HOME:-}"
if [[ -z "$NDK_DIR" ]]; then
  NDK_DIR="$(ls -d "${ANDROID_HOME:-/opt/android-sdk}/ndk/"* 2>/dev/null | sort -V | tail -n1 || true)"
fi

if [[ -z "$NDK_DIR" || ! -d "$NDK_DIR" ]]; then
  echo "ERROR: Android NDK not found under ANDROID_HOME/ndk" >&2
  exit 1
fi

TOOLCHAIN="$NDK_DIR/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CC_aarch64_linux_android="$TOOLCHAIN/aarch64-linux-android26-clang"
export AR_aarch64_linux_android="$TOOLCHAIN/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$TOOLCHAIN/aarch64-linux-android26-clang"

export CC_x86_64_linux_android="$TOOLCHAIN/x86_64-linux-android26-clang"
export AR_x86_64_linux_android="$TOOLCHAIN/llvm-ar"
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$TOOLCHAIN/x86_64-linux-android26-clang"

cargo build --lib --release --target aarch64-linux-android
cargo build --lib --release --target x86_64-linux-android

mkdir -p "$ROOT_DIR/android/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$ROOT_DIR/android/app/src/main/jniLibs/x86_64"
cp "$CORE_DIR/target/aarch64-linux-android/release/libzoro_core.so" \
   "$ROOT_DIR/android/app/src/main/jniLibs/arm64-v8a/libzoro_core.so"
cp "$CORE_DIR/target/x86_64-linux-android/release/libzoro_core.so" \
   "$ROOT_DIR/android/app/src/main/jniLibs/x86_64/libzoro_core.so"

echo "==> Done! Native libraries and UniFFI Kotlin/Swift bindings are ready."
ls -lh "$ROOT_DIR/android/app/src/main/jniLibs/arm64-v8a/libzoro_core.so" \
       "$ROOT_DIR/android/app/src/main/jniLibs/x86_64/libzoro_core.so" \
       "$ROOT_DIR/android/app/src/main/java/uniffi/zoro_core/zoro_core.kt" \
       "$ROOT_DIR/ios/ZoroCore/Generated/zoro_core.swift"
