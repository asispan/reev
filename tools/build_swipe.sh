#!/bin/bash
# Build libreev_swipe.so for both phone ABIs. Output is not committed; run once before building the app.
#   ./tools/build_swipe.sh          phone libraries (needs the Android NDK)
#   ./tools/build_swipe.sh host     this machine's build, so JVM tests can check it: REEV_JNI=$PWD/build/swipe-host
set -euo pipefail
cd "$(dirname "$0")/.."
SRC=app/src/main/cpp/swipe.c
FLAGS=(-O3 -ffp-contract=off -Wall -Werror -shared -fPIC)

if [ "${1:-}" = host ]; then
  case $(uname -s) in Darwin) os=darwin ext=dylib;; *) os=linux ext=so;; esac
  mkdir -p build/swipe-host
  cc "${FLAGS[@]}" -I "$JAVA_HOME/include" -I "$JAVA_HOME/include/$os" "$SRC" -lm -o "build/swipe-host/libreev_swipe.$ext"
  exit
fi

# Same SDK and NDK discovery as build_tinyasr.sh.
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
NDK=${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -1)}
[ -d "$NDK" ] || { echo "Android NDK not found: set ANDROID_NDK_HOME" >&2; exit 1; }
BIN=$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)
build() { # abi, clang prefix
  mkdir -p "app/src/main/jniLibs/$1"
  # 16 KB pages: required by Play for apps targeting Android 15 and later.
  "$BIN/${2}26-clang" "${FLAGS[@]}" -Wl,-z,max-page-size=16384 -Wl,-soname,libreev_swipe.so -s "$SRC" -lm \
    -o "app/src/main/jniLibs/$1/libreev_swipe.so"
}
build arm64-v8a aarch64-linux-android
build armeabi-v7a armv7a-linux-androideabi
