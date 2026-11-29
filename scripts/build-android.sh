#!/usr/bin/env bash
#
# 构建 unfetch Android 全功能版 APK：
#   1. 将 core/ 交叉编译为 Android arm64-v8a 可执行库 libunfetch_core.so
#   2. 调用 Gradle 编译安装包（默认 debug，传 release 构建已签名正式版 APK）
#
# 用法：
#   ./scripts/build-android.sh           # 构建 debug APK (arm64-v8a)
#   ./scripts/build-android.sh release   # 构建已签名 release APK 到 dist-android/
#   INCLUDE_X86_64=1 ./scripts/build-android.sh  # 同时包含 x86_64（模拟器用）

set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$(pwd)"

BUILD_TYPE="${1:-debug}"
JNILIBS="$ROOT/android/app/src/main/jniLibs"
VERSION=$(grep -m1 '"version"' "$ROOT/package.json" | sed -E 's/.*"version": *"([^"]+)".*/\1/')

echo "==> [1/2] Cross-compiling Go core for Android (arm64-v8a)"
mkdir -p "$JNILIBS/arm64-v8a"
(
  cd "$ROOT/core"
  CGO_ENABLED=0 GOOS=linux GOARCH=arm64 go build -ldflags="-s -w" -o "$JNILIBS/arm64-v8a/libunfetch_core.so" .
)
ls -lh "$JNILIBS/arm64-v8a/libunfetch_core.so"

GRADLE_EXTRA_ARGS=()
if [ "${INCLUDE_X86_64:-0}" = "1" ]; then
  echo "==> Cross-compiling Go core for Android (x86_64 emulator)"
  mkdir -p "$JNILIBS/x86_64"
  (
    cd "$ROOT/core"
    CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -ldflags="-s -w" -o "$JNILIBS/x86_64/libunfetch_core.so" .
  )
  GRADLE_EXTRA_ARGS+=("-PincludeX86_64=true")
fi

echo "==> [2/2] Building Android APK ($BUILD_TYPE)"
cd "$ROOT/android"
if [ "$BUILD_TYPE" = "release" ]; then
  ./gradlew assembleRelease ${GRADLE_EXTRA_ARGS[@]+"${GRADLE_EXTRA_ARGS[@]}"}
  RAW_APK="$ROOT/android/app/build/outputs/apk/release/app-release.apk"
  if [ ! -f "$RAW_APK" ]; then
    RAW_APK="$ROOT/android/app/build/outputs/apk/release/app-release-unsigned.apk"
  fi
  mkdir -p "$ROOT/dist-android"
  OUT_APK="$ROOT/dist-android/unfetch-${VERSION}-android-arm64-v8a.apk"
  cp -f "$RAW_APK" "$OUT_APK"

  APKSIGNER=$(ls -d /opt/homebrew/share/android-commandlinetools/build-tools/*/apksigner 2>/dev/null | tail -n 1 || true)
  if [ -n "$APKSIGNER" ]; then
    echo "==> Verifying APK signature"
    "$APKSIGNER" verify --print-certs "$OUT_APK"
  fi

  echo ""
  echo "==> Done! Release APK 输出路径："
  ls -lh "$OUT_APK"
  shasum -a 256 "$OUT_APK"
else
  ./gradlew assembleDebug ${GRADLE_EXTRA_ARGS[@]+"${GRADLE_EXTRA_ARGS[@]}"}
  APK="$ROOT/android/app/build/outputs/apk/debug/app-debug.apk"
  echo ""
  echo "==> Done! Debug APK 输出路径："
  ls -lh "$APK"
fi
