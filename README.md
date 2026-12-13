# Obadh-Android: Modern Bangla Typing App for Android

[![CI](https://github.com/unmukto-org/obadh-android/actions/workflows/ci.yml/badge.svg)](https://github.com/unmukto-org/obadh-android/actions/workflows/ci.yml)

**Obadh** (অবাধ) is a project to modernize Bangla typing across all major
platforms. At its core is
[obadh_engine](https://github.com/unmukto-org/obadh_engine), a deterministic
Roman-to-Bangla transliteration engine and runtime SDK written in Rust: fast,
accurate, dictionary-free at the core, with FST correction, the obadh-lm word
model and personal learning as separable layers. This repository is the **Android deliverable**:
a native keyboard (`InputMethodService`) for phones and tablets, built on that
engine and on the same philosophy as [obadh-ios](../obadh-ios).

The Android keyboard uses one native editor and gesture pipeline for Bangla and
English. Obadh supplies Bangla transliteration, correction, prediction and learning
through its C ABI and derives the Bangla phonetic glide vocabulary from those same
models. The Android foundation supplies English correction and the optional swipe
decoder. Shared settings apply to both languages. Enable Swipe typing in setup
or Gestures, then tap Download for the optional background transfer. See
[the integration guide](docs/heliboard-integration.md).

You type roman, it composes Bangla live.

Letter-key shortcuts: `tq` → **ৎ**, `qq` → **ঁ**. For example, `sotq` → **সৎ**
and `baqq` → **বাঁ**.

## What it does

- **Live native composition.** Roman input renders Bangla immediately through the
  engine. Android's composing region and editor transactions handle insertion,
  deletion and cursor updates. Mid-word edits preserve surrounding text.
- **Autocorrect that knows its place.** The ribbon shows the deterministic
  output first, then engine-ranked corrections. Optional auto-insert commits a
  correction on space only when a strict, measurable confidence gate passes, and
  tapping your own quoted spelling protects it. ([the gate](docs/autocorrect.md))
- **Ranking, next words and personal learning** from obadh-lm, the engine's
  on-device word model, which reads the text before the cursor, and the engine's
  personal store, which learns from what you commit.
- **Emoji, the way you actually say it.** Inline emoji suggestions for the word
  or phrase being typed (ভালোবাসা → ❤️, শুভ জন্মদিন → 🎂), and a full emoji panel with categories, recents,
  skin tones, and English and Bangla search. ([the pipeline](docs/emoji.md))
- **Bangla numerals and punctuation:** ০–৯, `৳` and `।`, with double-space full
  stops in the active language. Numeric, email and password fields retain literal
  Android input behavior.
- **Voice typing in Bangla, on the device.** Tap the microphone and speak; words
  appear as they are recognized, and the punctuation keys add marks. The keyboard
  records and recognizes by itself with sherpa-onnx and a 29 MB model downloaded once
  and checked by SHA-256. Audio is never stored or sent. [How it works](docs/voice-typing.md).
- **Bangla and English glide typing.** One optional decoder and switch. Glide the
  phonetic spelling (`ami` → `আমি`, `valo` → `ভালো`) in Bangla; English keeps its
  native decoder. [Bangla glide architecture and vocabulary](docs/bangla-glide.md).
- **Native gestures.** Swipe space to switch Bangla/English, move upward from space
  for the cursor trackpad, or swipe backspace to delete. Hold X/C/V for native
  cut/copy/paste popups. Each shared control has one setting.
- **Android keyboard and Material settings.** Gboard-measured default geometry and
  light/dark colors, wallpaper/fixed/photo themes, key borders, number row, size and
  tablet split choices. Shared native toolbar, clipboard and emoji panels accompany
  organized Material preference screens.
- **On-device typing.** Models, learning and clipboard remain private on the device.
  Network access serves explicit optional downloads (the swipe library, the speech model) and opt-in KLIPY GIF/sticker search.
  Recents cache small previews; offline sticker packs are excluded. See [media design, privacy and attribution](docs/stickers.md).

## Getting started

```bash
git clone <this repo> && cd obadh-android
./scripts/bootstrap.sh             # fetches the pinned models, builds the native library
./gradlew :app:testDebugUnitTest   # unit tests against the real artifacts
./gradlew :app:installDebug        # install on a connected device
```

Requirements: JDK 17 or 21 (Android Studio's bundled one works), the Android SDK
with an NDK, [rustup](https://rustup.rs) (the toolchain is pinned in
`rust/obadh-jni/rust-toolchain.toml`), and `cargo-ndk`. For voice typing also `cmake`
and `ninja`; without them the app builds with no microphone key. Then turn Obadh on in
**Settings › System › Languages & input › On-screen keyboard**; the app walks
you through it. Details and the engine-bump workflow:
[docs/build-and-release.md](docs/build-and-release.md).

Signed APKs are on the [Releases](https://github.com/unmukto-org/obadh-android/releases)
page; allow installs from your browser or file manager, install, then turn Obadh on.

## How it's built

The engine owns transliteration, correction ranking, and suggestion lookup; the
Android layer owns touch, layout, input-connection mutation, haptics, and
policy. They meet at a deliberately thin JNI layer over the engine's C ABI that
moves UTF-8 buffers and packed records, nothing else. The `:keyboard` module owns the native editor and keyboard views; `:engine` owns
the shared bridge. The small checked adapter is described in the integration guide.

| Doc | Covers |
|---|---|
| [architecture.md](docs/architecture.md) | Components, the JNI boundary, threading, the composer boundary, state and storage |
| [text-composition.md](docs/text-composition.md) | Composition reference; native behavior links to the integration guide |
| [autocorrect.md](docs/autocorrect.md) | The engine/client policy split and the auto-insert confidence gate |
| [emoji.md](docs/emoji.md) | Data, inline suggestions, the panel, search, recents, skin tones |
| [voice-typing.md](docs/voice-typing.md) | On-device Bangla dictation: recording in the keyboard, the model download, the listening bar, measurements |
| [gboard-parity.md](docs/gboard-parity.md) | Native geometry, colors, feature scope and measured Gboard comparisons |
| [testing.md](docs/testing.md) | Unit tests, what is and is not verified, manual checks |
| [build-and-release.md](docs/build-and-release.md) | Setup, the Rust bridge, device install, engine bumps |
| [KNOWN-ISSUES.md](KNOWN-ISSUES.md) | Open issues, evidence, and what remains unverified |
| [CHANGELOG.md](CHANGELOG.md) | What changed and when |

For the engine itself (the transliteration model, the artifacts, the philosophy
of a dictionary-free core) read the
[obadh_engine README](https://github.com/unmukto-org/obadh_engine). For the iOS
counterpart, [obadh-ios](../obadh-ios) is the reference: where the two differ,
the docs here say so.

## Project layout

```
app/src/main/kotlin/org/unmukto/obadh/
  engine/      Correction gate, bar, emoji-tap and learning policy
  keyboard/    Native service adapter and bilingual feature runtime
  emoji/       Data stores, the panel view, recents, skin tones
  voice/       Voice typing: capture, recognition pipeline, text reconciler, model download
  settings/    Preferences, the personal store's files, model installer, install state
  app/         The containing app (Compose): setup, settings, about, privacy
engine/src/     Shared Kotlin bridge to the engine C ABI
integration/heliboard/ Pinned native-host preparation, extension seam and tests
app/src/debug/ Debug-only native editor probe and recorded-speech capture (excluded from release)
app/src/test/  Unit tests (real artifacts, no device)
rust/obadh-jni/ JNI shim over obadh_engine's cabi feature
native/obadh-voice/ JNI shim over sherpa-onnx's C API, for voice typing
scripts/        Bootstrap, model fetch, native build, emulator suites and measurements
docs/           The documents above
```

## Testing

Behaviour is verified against the real thing where it can be: unit tests run
against the real generated artifacts, and a debug probe drives the actual native IME and framework editor. What cannot be verified without a device
(touch gestures, rotation, host-app quirks) is listed honestly in
[KNOWN-ISSUES.md](KNOWN-ISSUES.md). [docs/testing.md](docs/testing.md) has the map.


## License

The combined Android application is GPL-3.0-only; see [LICENSE](LICENSE).
HeliBoard/AOSP and icon notices remain in [third-party licenses](docs/third-party/heliboard).
Obadh Engine remains MIT licensed. Its emoticon mappings derive from
[wooorm/emoticon 4.1.0](https://github.com/wooorm/emoticon/tree/5b43e4c3e6fe43601790cc888a5e655fa9c1ffc4)
(MIT, copyright Titus Wormer). Its learned transliteration model is trained on
AI4Bharat Aksharantar (CC BY 4.0 and CC0) and BanglaTLit (MIT). Its built-in
suggestion safety list derives in part from MIT, Apache-2.0, CC BY 4.0 and CC0 sources.

Obadh Engine uses obadh-lm (MIT) to rank Bangla corrections and suggest the next word.
Obadh trained it on private Bangla literature, news articles whose licence is unrecorded,
Bangla Wikipedia (CC BY-SA 4.0), BanglaTLit (MIT), Bengali YouTube drama comments
(CC BY 4.0) and Tatoeba sentences (CC BY 2.0 FR). See the model card for sources and
credits. [obadh-lm model card](https://huggingface.co/unmukto/obadh-lm)

The separate correction ranker was trained by Obadh on romanized Bangla from
BanglaTLit (MIT, Copyright (c) 2024 Aplycaebous) and the Dakshina dataset’s
romanized Wikipedia sentences (CC BY-SA 4.0, Roark et al., 2020). No text is included.

These notices and license texts ship in
[the app's license assets](app/src/main/assets/licenses) and are readable from About → Obadh Engine.
Voice typing links sherpa-onnx (Apache-2.0), ONNX Runtime (MIT) and their components,
built without text to speech, and downloads the vosk-model-small-streaming-bn speech
model by Alpha Cephei (Apache-2.0), quantized by Obadh; their notices are in
[the license assets](app/src/main/assets/licenses/voice-typing.txt) and under About › Voice typing.
The optional Google swipe library is a separate,
user-requested download and is not included in the APK or covered by the app's GPL.
