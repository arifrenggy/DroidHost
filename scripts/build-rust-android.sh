#!/usr/bin/env bash
# Build the Rust core for arm64-v8a and copy it into the app's jniLibs.
#
# Requirements:
#   - Rust with the aarch64-linux-android target:
#       rustup target add aarch64-linux-android
#   - Android NDK. Point ANDROID_NDK_HOME at it, or keep the NDK under
#     ~/workspace/tools/android-sdk/ndk/<version> (the layout used by
#     the project's local toolchain).
#
# The library is built for API 26, matching the app's minSdk.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
API_LEVEL=26
TARGET=aarch64-linux-android
OUT_DIR="$ROOT/app/src/main/jniLibs/arm64-v8a"

NDK_HOME="${ANDROID_NDK_HOME:-}"
if [ -z "$NDK_HOME" ]; then
    for candidate in "$HOME"/workspace/tools/android-sdk/ndk/*; do
        if [ -d "$candidate/toolchains/llvm" ]; then
            NDK_HOME="$candidate"
        fi
    done
fi
if [ -z "$NDK_HOME" ] || [ ! -d "$NDK_HOME/toolchains/llvm" ]; then
    echo "Android NDK not found. Set ANDROID_NDK_HOME." >&2
    exit 1
fi

TOOLCHAIN="$NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
LINKER="$TOOLCHAIN/aarch64-linux-android${API_LEVEL}-clang"
if [ ! -x "$LINKER" ]; then
    echo "NDK linker not found: $LINKER" >&2
    exit 1
fi

export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$LINKER"
export CC_aarch64_linux_android="$LINKER"
export AR_aarch64_linux_android="$TOOLCHAIN/llvm-ar"

cd "$ROOT/rust/droidhost-core"
cargo build --release --target "$TARGET"

mkdir -p "$OUT_DIR"
cp "target/$TARGET/release/libdroidhost_core.so" "$OUT_DIR/libdroidhost_core.so"
echo "Copied libdroidhost_core.so to $OUT_DIR"
ls -lh "$OUT_DIR/libdroidhost_core.so"
