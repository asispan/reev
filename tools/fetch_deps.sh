#!/bin/bash
# Fetch the sherpa-onnx Android AAR (Apache-2.0) used for on-device Parakeet. Not committed (49 MB).
# The download is pinned to a release and checked against its SHA-256 before the build may use it.
set -euo pipefail
cd "$(dirname "$0")/.."
VER=2.0.1
SHA256=a8d09d1d32f3eb8520482c6d3d43fae674681c5b050385967c70a3c2c9bf0ee7
OUT=app/libs/sherpa-onnx-$VER.aar
mkdir -p app/libs
if [ ! -f "$OUT" ]; then
  curl -fL -o "$OUT.tmp" "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$VER/sherpa-onnx-$VER.aar"
  mv "$OUT.tmp" "$OUT"
fi
GOT=$( (command -v sha256sum >/dev/null && sha256sum "$OUT" || shasum -a 256 "$OUT") | cut -d' ' -f1)
if [ "$GOT" != "$SHA256" ]; then
  echo "sherpa-onnx AAR checksum mismatch: got $GOT, want $SHA256" >&2
  rm -f "$OUT"; exit 1
fi
ls -l "$OUT"

# Silero speech detector (MIT), bundled so hands-free dictation can stop when you do.
VAD_SHA256=c36d490aff5ab924ca6c7aeec4d8f6bd3d22db6fa17611b9c5b17eae58ac3a20
VAD=app/src/main/assets/silero_vad.int8.onnx
if [ ! -f "$VAD" ]; then
  curl -fL -o "$VAD.tmp" "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.int8.onnx"
  mv "$VAD.tmp" "$VAD"
fi
GOT=$( (command -v sha256sum >/dev/null && sha256sum "$VAD" || shasum -a 256 "$VAD") | cut -d' ' -f1)
if [ "$GOT" != "$VAD_SHA256" ]; then
  echo "silero_vad checksum mismatch: got $GOT, want $VAD_SHA256" >&2
  rm -f "$VAD"; exit 1
fi
ls -l "$VAD"
