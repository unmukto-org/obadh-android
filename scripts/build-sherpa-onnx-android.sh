#!/usr/bin/env bash
# Builds app/src/main/jniLibs/<abi>/libobadh_voice.so for voice typing.
#
# One shared library: Obadh's JNI shim (native/obadh-voice) with sherpa-onnx's C API,
# its C++ dependencies and ONNX Runtime linked in statically. Text to speech and
# speaker diarization are compiled out, as on iOS and macOS. Upstream's prebuilt
# Android libraries have TTS on, which links eSpeak NG (GPL-3.0-or-later) and
# piper-phonemize; Obadh only recognizes speech, and the script fails if any trace
# of them reaches the library.
#
# Pinned by tag AND commit for sherpa-onnx and by checksum for ONNX Runtime (the
# same versions obadh-ios and obadh-macos build). sherpa-onnx's CMake fetches its
# other C++ dependencies, each pinned by URL hash.
#
# Needs: git, cmake, ninja and the Android NDK (ANDROID_NDK_HOME or
# $ANDROID_HOME/ndk/27.0.12077973). A few minutes; work files go to
# build/sherpa-onnx (override with SHERPA_ONNX_BUILD_DIR).
#
# Usage: scripts/build-sherpa-onnx-android.sh [--force]
set -euo pipefail

VERSION="1.13.8"
COMMIT="11afbd009a7f8c08f4bcf2fc1b265d0df4670fbf"
ORT_VERSION="1.28.2"
# The static arm64 ONNX Runtime sherpa-onnx's own CMake downloads for Android.
# Checked here as well, so a changed pin upstream cannot pass unnoticed.
ORT_SHA256="bc68410f35f13df82c260830bf476ee5565f5efd0ec7622297829a929613c6c0"
ABI="arm64-v8a"
MIN_SDK="26"
NDK_VERSION="27.0.12077973"
# Bumped whenever the build recipe or the shim's native surface changes.
RECIPE="${VERSION}-asr-only-android-1"

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK="${SHERPA_ONNX_BUILD_DIR:-$ROOT_DIR/build/sherpa-onnx}"
SHIM="$ROOT_DIR/native/obadh-voice"
DEST="$ROOT_DIR/app/src/main/jniLibs/$ABI/libobadh_voice.so"
SRC="$WORK/src"
OUT="$WORK/build/android-$ABI"

sha256() { if command -v sha256sum >/dev/null 2>&1; then sha256sum "$@" | cut -d' ' -f1; else shasum -a 256 "$@" | cut -d' ' -f1; fi; }
# The stamp covers the recipe and the shim's sources, so editing the shim rebuilds.
STAMP_VALUE="$RECIPE $(cat "$SHIM/obadh_voice_jni.cc" "$SHIM/CMakeLists.txt" "$SHIM/exports.map" | sha256)"
if [[ "${1:-}" != "--force" && -f "$DEST" && "$(cat "$DEST.stamp" 2>/dev/null)" == "$STAMP_VALUE" ]]; then
  echo "libobadh_voice.so ($RECIPE) already present"
  exit 0
fi

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  ANDROID_NDK_HOME="${ANDROID_HOME:?set ANDROID_HOME or ANDROID_NDK_HOME}/ndk/$NDK_VERSION"
fi
TOOLCHAIN="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"
[[ -f "$TOOLCHAIN" ]] || { echo "No Android NDK at $ANDROID_NDK_HOME" >&2; exit 1; }
for tool in git cmake ninja; do
  command -v "$tool" >/dev/null 2>&1 || { echo "$tool is required" >&2; exit 1; }
done
if [[ "$(uname -s)" == Darwin ]]; then JOBS="$(sysctl -n hw.ncpu)"; else JOBS="$(nproc)"; fi

mkdir -p "$WORK"

# Source at the pinned tag, checked against the pinned commit.
if [[ ! -d "$SRC/.git" || "$(git -C "$SRC" rev-parse HEAD)" != "$COMMIT" ]]; then
  rm -rf "$SRC"
  echo "Cloning sherpa-onnx v$VERSION"
  git -c advice.detachedHead=false clone --quiet --depth 1 --branch "v$VERSION" https://github.com/k2-fsa/sherpa-onnx.git "$SRC"
fi
actual="$(git -C "$SRC" rev-parse HEAD)"
if [[ "$actual" != "$COMMIT" ]]; then
  echo "sherpa-onnx v$VERSION is $actual, expected $COMMIT" >&2
  exit 1
fi
ORT_PIN="$SRC/cmake/onnxruntime-android-aarch64-static.cmake"
grep -q "onnxruntime-android-arm64-v8a-static_lib-${ORT_VERSION}.zip" "$ORT_PIN" \
  && grep -q "SHA256=${ORT_SHA256}" "$ORT_PIN" \
  || { echo "sherpa-onnx v$VERSION no longer pins ONNX Runtime $ORT_VERSION ($ORT_SHA256)" >&2; exit 1; }

# The compiled tree is reused across runs, but only for the same recipe.
if [[ "$(cat "$OUT/.recipe" 2>/dev/null)" != "$RECIPE" ]]; then
  rm -rf "$OUT"
  mkdir -p "$OUT"
  echo "$RECIPE" > "$OUT/.recipe"
fi

android_flags=(
  -G Ninja
  -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN"
  -DANDROID_ABI="$ABI"
  -DANDROID_PLATFORM="android-$MIN_SDK"
  -DANDROID_STL=c++_static
  -DCMAKE_BUILD_TYPE=Release
)

if [[ ! -f "$OUT/install/lib/libsherpa-onnx-c-api.a" ]]; then
  echo "Building sherpa-onnx for Android $ABI (log: $OUT/sherpa.log)"
  cmake -S "$SRC" -B "$OUT/sherpa" "${android_flags[@]}" \
    -DCMAKE_INSTALL_PREFIX="$OUT/install" \
    -DCMAKE_C_FLAGS="-ffunction-sections -fdata-sections" \
    -DCMAKE_CXX_FLAGS="-ffunction-sections -fdata-sections" \
    -DBUILD_SHARED_LIBS=OFF \
    -DSHERPA_ONNX_ENABLE_C_API=ON \
    -DSHERPA_ONNX_ENABLE_TTS=OFF \
    -DSHERPA_ONNX_ENABLE_SPEAKER_DIARIZATION=OFF \
    -DSHERPA_ONNX_ENABLE_BINARY=OFF \
    -DSHERPA_ONNX_BUILD_C_API_EXAMPLES=OFF \
    -DSHERPA_ONNX_ENABLE_PYTHON=OFF \
    -DSHERPA_ONNX_ENABLE_TESTS=OFF \
    -DSHERPA_ONNX_ENABLE_CHECK=OFF \
    -DSHERPA_ONNX_ENABLE_PORTAUDIO=OFF \
    -DSHERPA_ONNX_ENABLE_JNI=OFF \
    -DSHERPA_ONNX_ENABLE_WEBSOCKET=OFF \
    > "$OUT/sherpa.log" 2>&1 \
  && cmake --build "$OUT/sherpa" -j "$JOBS" --target install >> "$OUT/sherpa.log" 2>&1 \
  || { tail -40 "$OUT/sherpa.log" >&2; echo "Building sherpa-onnx failed, see $OUT/sherpa.log" >&2; exit 1; }
else
  echo "Reusing the compiled sherpa-onnx tree"
fi

echo "Linking libobadh_voice.so (log: $OUT/shim.log)"
rm -rf "$OUT/shim"
cmake -S "$SHIM" -B "$OUT/shim" "${android_flags[@]}" -DSHERPA_PREFIX="$OUT/install" > "$OUT/shim.log" 2>&1 \
  && cmake --build "$OUT/shim" -j "$JOBS" >> "$OUT/shim.log" 2>&1 \
  || { tail -40 "$OUT/shim.log" >&2; echo "Linking the voice library failed, see $OUT/shim.log" >&2; exit 1; }

LIBRARY="$OUT/shim/libobadh_voice.so"
STRIP="$(ls "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-strip | head -1)"
"$STRIP" --strip-unneeded "$LIBRARY"

# Guard: nothing from eSpeak NG or piper-phonemize may reach the library. Upstream's
# TTS build carries dozens of these strings. ("wespeaker" is a speaker embedding
# model name in sherpa-onnx itself, hence the [^w].)
hits="$(strings -a "$LIBRARY" | grep -E '(^|[^w])espeak|ESPEAK|eSpeak[- ]?[Nn][Gg]|[Pp]iper|phontab|phonindex|phondata' || true)"
if [[ -n "$hits" ]]; then
  echo "$LIBRARY still contains text to speech code:" >&2
  echo "$hits" | head -5 >&2
  exit 1
fi

mkdir -p "$(dirname "$DEST")"
cp "$LIBRARY" "$DEST"
echo "$STAMP_VALUE" > "$DEST.stamp"
echo "Installed $DEST ($(wc -c < "$DEST" | tr -d ' ') bytes)"
