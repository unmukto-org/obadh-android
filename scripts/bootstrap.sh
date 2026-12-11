#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
command -v cargo >/dev/null || { echo "install rustup first: https://rustup.rs"; exit 1; }
command -v cargo-ndk >/dev/null || cargo install cargo-ndk
python3 "$here/fetch-models.py"
"$here/build-rust-android.sh"
# The same bridge for this machine: the unit tests run the real engine through it.
(cd "$here/../rust/obadh-jni" && cargo build --release --locked)
# Voice typing's recognizer needs cmake and ninja. Without them the app still builds,
# with no microphone key (docs/voice-typing.md).
if command -v cmake >/dev/null && command -v ninja >/dev/null; then
  "$here/build-sherpa-onnx-android.sh"
else
  echo "cmake or ninja not found: skipping the speech runtime; this build will have no voice typing" >&2
fi
