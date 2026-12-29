#!/bin/bash
# Build libreev_tinyasr.so (tinyasr, GPL-3.0-or-later, plus Reev's JNI bridge) for both phone ABIs.
# The source is pinned to a commit and has no third-party crates. Output is not committed; run this once
# before building the app. Needs rustup and the Android NDK.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$PWD
REPO=https://github.com/dkaraush/tinyasr.git
COMMIT=39021c5372df3d311c9968583c60331e03ab097b
API=26
SRC=$ROOT/build/tinyasr-src
OUT=$ROOT/app/src/main/jniLibs

SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}
NDK=${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -1)}
[ -d "$NDK" ] || { echo "Android NDK not found: set ANDROID_NDK_HOME" >&2; exit 1; }
BIN=$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)

# Models are big and only needed at runtime: check out the code alone.
if [ "$(git -C "$SRC" rev-parse HEAD 2>/dev/null || true)" != "$COMMIT" ]; then
  rm -rf "$SRC"; mkdir -p "$SRC"
  git -C "$SRC" init -q
  git -C "$SRC" remote add origin "$REPO"
  git -C "$SRC" sparse-checkout set --no-cone '/src/' '/include/' '/Cargo.toml' '/LICENSE' '/README.md'
  git -C "$SRC" fetch -q --depth 1 --filter=blob:none origin "$COMMIT"
  git -C "$SRC" checkout -q FETCH_HEAD
fi
[ "$(git -C "$SRC" rev-parse HEAD)" = "$COMMIT" ] || { echo "tinyasr is not at the pinned commit" >&2; exit 1; }
[ -z "$(git -C "$SRC" status --porcelain --untracked-files=no)" ] || { echo "tinyasr source was modified" >&2; exit 1; }

rustup target add aarch64-linux-android armv7-linux-androideabi

build() { # abi, rust target, clang prefix, extra rustc flags
  local abi=$1 target=$2 clang="$BIN/$3$API-clang" extra=${4:-}
  # Remap paths so the shipped library doesn't carry the builder's home directory.
  RUSTFLAGS="--remap-path-prefix=$SRC=tinyasr --remap-path-prefix=$HOME=~ $extra" \
    cargo build --quiet --release --features c-api --target "$target" \
      --manifest-path "$SRC/Cargo.toml" --target-dir "$ROOT/build/tinyasr-target"
  mkdir -p "$OUT/$abi"
  # 16 KB pages: required by Play for apps targeting Android 15 and later.
  "$clang" -shared -fPIC -O2 -Wall -Wextra -Werror -I "$SRC/include" app/src/main/cpp/tinyasr_jni.c \
    "$ROOT/build/tinyasr-target/$target/release/libtinyasr.a" \
    -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,-z,max-page-size=16384 -Wl,--no-undefined -Wl,-soname,libreev_tinyasr.so \
    -s -lm -ldl -o "$OUT/$abi/libreev_tinyasr.so"
}
build arm64-v8a aarch64-linux-android aarch64-linux-android
# NEON is off by default for this target, but its SIMD kernels need it (as does the NDK's own armv7 default).
build armeabi-v7a armv7-linux-androideabi armv7a-linux-androideabi "-C target-feature=+neon"
ls -l "$OUT"/*/libreev_tinyasr.so
