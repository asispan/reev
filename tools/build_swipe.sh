#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
ndk=${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/Library/Android/sdk}/ndk/27.1.12297006}
case $(uname -s) in Darwin) host=darwin-x86_64;; Linux) host=linux-x86_64;; *) exit 1;; esac
for abi in arm64-v8a armeabi-v7a; do
    arch=aarch64-linux-android
    if [[ $abi == armeabi-v7a ]]; then arch=armv7a-linux-androideabi; fi
    mkdir -p "app/src/main/jniLibs/$abi"
    "$ndk/toolchains/llvm/prebuilt/$host/bin/${arch}26-clang" -O3 -ffp-contract=off -Wall -Werror -shared -fPIC -Wl,-z,max-page-size=16384 -o "app/src/main/jniLibs/$abi/libreev_swipe.so" app/src/main/cpp/swipe.c -lm
done
