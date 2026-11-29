#!/usr/bin/env bash
# 编译 Rust Core 为 Android 动态库 + 生成 Kotlin 绑定
#
# 前置依赖（只需一次）:
#   cargo install cargo-ndk
#   rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
#
# 用法: ./tools/build-rust.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

ANDROID_ABIS=("arm64-v8a" "armeabi-v7a" "x86_64")
JNI_DIR="$ROOT/android/app/src/main/jniLibs"
KOTLIN_DIR="$ROOT/android/app/src/main/java"

echo "==> [1/3] 编译 Rust Core 到 Android ABI..."
cargo ndk \
  -t arm64-v8a \
  -t armeabi-v7a \
  -t x86_64 \
  -o "$JNI_DIR" \
  build --release -p moontv-core

echo "==> [2/3] 生成 Kotlin 绑定 (UniFFI)..."
cargo run -p moontv-core --bin uniffi-bindgen -- \
  generate --library "$JNI_DIR/arm64-v8a/libmoontv_core.so" \
  --language kotlin \
  --out-dir "$KOTLIN_DIR" \
  --config "$ROOT/core/uniffi.toml"

echo "==> [3/3] 检查产物..."
ls -lh "$JNI_DIR"/*/libmoontv_core.so
find "$KOTLIN_DIR/com/moontv/core" -type f 2>/dev/null || true

echo ""
echo "✓ 完成。现在用 Android Studio 打开 android/ 即可构建 APK。"
echo "  首次打开时 IDE 会自动下载 gradle-wrapper.jar 和依赖。"
