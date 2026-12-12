# Building, installing, releasing

## Setup

### Local command-line development on macOS

```bash
source scripts/dev-env.sh         # existing JDK 17 and ~/Library/Android/sdk
./scripts/bootstrap.sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
emulator -avd obadh-api35 -no-snapshot -no-boot-anim
# In another shell:
source scripts/dev-env.sh
./gradlew :app:installDebug
```

The minimal SDK setup is command-line tools, `platform-tools`,
`platforms;android-37.0`, `build-tools;36.0.0`, and `ndk;27.0.12077973`.
For device testing, use one `system-images;android-35;default;arm64-v8a` image
with the `emulator` package. The local `obadh-api35` AVD has snapshots disabled
to avoid saving duplicate virtual-machine state. Android Studio, Google Play
images, extra SDK platforms, and a separate Gradle installation are optional.
Reuse the pinned Rust toolchain and the model
files in the neighboring iOS checkout. Keep the shared Gradle dependency cache
for subsequent builds; `cargo clean --manifest-path rust/obadh-jni/Cargo.toml`
can reclaim native build intermediates when needed (the next native build will
then recompile). The sourceable environment script applies only to the current
shell and does not change your default Java installation.

You need:

- **JDK 17 or 21.** Android Studio's bundled JDK works
  (`/Applications/Android Studio.app/Contents/jbr/Contents/Home` on macOS).
- **The Android SDK**, with platform 37.0, build tools 36.0.0 and an **NDK**. `ANDROID_HOME` should point
  at the SDK, or put `sdk.dir=...` in `local.properties` (git-ignored).
- **rustup.** The toolchain (Rust 1.89.0 with the three Android targets) is pinned
  in `rust/obadh-jni/rust-toolchain.toml` and installs itself on first use.
- **cargo-ndk** (`cargo install cargo-ndk`).
- **Python 3** and network access to Hugging Face and GitHub for the first model
  fetch (or a local copy, see Models).

```bash
./scripts/bootstrap.sh      # fetch the models, then build the native library
./gradlew :app:assembleDebug
```

The Gradle wrapper is committed. `app/build.gradle.kts` stamps the build with the
git revision (`-dirty` for an uncommitted tree) and a UTC time, shown in
Settings › Version, so you can tell what is actually installed.

## The Rust bridge

```bash
./scripts/build-rust-android.sh   # shipped arm64-v8a only; optional ABI arguments must be requested explicitly
```

Rerun after any change under `rust/`. `jniLibs/` is git-ignored. The script
removes the engine's own `libobadh_engine-*.so` that `cargo-ndk` also emits: our
library links the engine statically, so that copy is dead weight in every ABI.

Adding an engine call means: add the function to `rust/obadh-jni/src/lib.rs`
(one `Java_org_unmukto_obadh_engine_ObadhNative_*` function that marshals bytes
into one `cabi` call), declare it `external` in `ObadhNative.kt`, wrap it in the
handle it belongs to (`ObadhModel`, `ObadhPersonal` or `ObadhSession`), decode its
packed record in `PackedRecords.kt`, and rebuild the library. `cargo build --release`
in `rust/obadh-jni` builds the same bridge for the host, which the real-engine unit
tests load.

## The speech runtime

```bash
./scripts/build-sherpa-onnx-android.sh   # needs cmake and ninja; a few minutes the first time
```

Builds `app/src/main/jniLibs/arm64-v8a/libobadh_voice.so` for voice typing: sherpa-onnx
1.13.8 and ONNX Runtime 1.28.2, pinned by commit and checksum, with text to speech
compiled out, linked with Obadh's JNI shim in `native/obadh-voice`. It reruns only when
the recipe or the shim changes. `bootstrap.sh` calls it when the tools are present.
Without the library the app builds and runs with no microphone key. The speech model
is not part of any build: the app downloads it on request. See
[voice-typing.md](voice-typing.md).

## Models

```bash
python3 scripts/fetch-models.py
```

Fetches the six files of the engine's model set into
`app/src/main/assets/ObadhModels/engine` and the emoji panel's two catalogs into
`app/src/main/assets/ObadhModels/emoji` (all git-ignored). The engine's list is its
`models.lock`, read from the `obadh_engine` crate Cargo resolves for the bridge, so
the models always match the pinned engine: `bn.fst`, `en_bn_loanwords.fst`,
`translit.bin`, `ranker.obrank`, `obadh-lm.obnlm` (31 MB) and `bn_emoji.bin`, each
downloaded from its Hugging Face repository at a fixed commit and checked against
its SHA-256. The two panel catalogs come from a fixed obadh-ios commit with their
SHA-256 in the script. Nothing is committed to git. `--from DIR` copies matching files
from a local directory instead of downloading (each is still checked), and `--check`
verifies what is there without fetching. Every APK and bundle build runs `--check` before it merges
assets (`:app:checkModels`), so a build after an engine bump fails until the models
match the new `models.lock`, rather than packaging stale ones.

Every file ships in the APK, obadh-lm included. The engine opens files by path, and
APK assets are not files, so the first start after an install or update copies them
to `filesDir/models/<version code>-<install time>/` (`ModelInstaller`), staged and
renamed so a half-copied set is never opened, and deletes the previous set. The APK
**deflates** them (about 13 MB smaller than storing them raw) and the copy inflates
as it goes: 343 ms on the Android 15 emulator, once per install. Until the model
opens the keyboard types with the deterministic transliteration, which needs no
model, and the emoji panel loads on its own.

## Size

Engine 1.0.0 (measured 2026-12-11, optimized ARM64 release APK built without the
voice library, signed with the debug key, against `main` at 2260bad built the same
way): **41.29 MB** against 33.61 MB (+7.67 MB). obadh-lm takes the n-gram's place
and is about the same size raw (31.07 against 32.62 MB), but it is weights that
deflate to 80% where the n-gram went to 54%: 24.92 MB in the APK against 17.64 MB.
The ranker and the word emoji index add 0.08 MB deflated, the inline emoji file
they replace was 0.04 MB, and the bridge library is 1.22 MB against 0.87 MB.
Installed apps hold 1.4 MB less in `filesDir/models` (45.05 MB of models).

Measured on 2026-10-07 (decimal MB; the release build is unsigned and universal,
all three ABIs).

| | Before | After |
|---|---|---|
| Release APK (download) | 43.0 MB | **19.0 MB** |
| Debug APK | 52.5 MB | 28.1 MB |
| Installed on the phone (APK + extracted models) | about 83 MB | about 58 MB |

What is in the release APK: the three model groups are 39.8 MB raw and about 15.8 MB
deflated (autosuggest n-gram 29.5 → 10.9 MB, autocorrect FSTs 8.9 → 4.5 MB, emoji
1.3 → 0.3 MB); the native library is 1.9 MB across three ABIs; code and resources
are about 1.3 MB. A per-ABI split (a Play app bundle) saves only about 1.2 MB more,
because the native libraries are small.

The remaining cost is that the models exist twice on the device: compressed in the
APK and extracted in `filesDir/models` (45.05 MB with engine 1.0.0). Removing the second copy needs the
engine to open a model from a file descriptor and offset, which means storing the
assets uncompressed again (the two are mutually exclusive) and a change in
`obadh_engine`, shared with iOS. Smaller models are the other lever, and also an
engine-side change.

## Engine version bumps

1. Branch.
2. Bump the exact `obadh_engine = { version = "=x.y.z" }` pin in
   `rust/obadh-jni/Cargo.toml` to a release published on crates.io, so CI resolves it
   from the registry.
3. `cargo update -p obadh_engine` in `rust/obadh-jni`, then `./scripts/bootstrap.sh`:
   the model fetch follows the bumped crate's `models.lock`. A different C ABI version
   means `EngineInfo.ABI_VERSION`, the JNI shim and the Kotlin wrappers change with it.
4. Regenerate the glide vocabulary ([bangla-glide.md](bangla-glide.md#rebuilding-the-model))
   and update `MODEL_FINGERPRINT` in `scripts/test-native-keyboard.py` when the model
   set changes. Vendor the engine's typing cases into `app/src/test/resources/typing-cases`.
5. `cargo build --release` in `rust/obadh-jni`, then
   `OBADH_REQUIRE_ENGINE=1 ./gradlew :app:testDebugUnitTest :engine:testDebugUnitTest :keyboard:testDebugUnitTest`,
   then install, run the emulator suites and check **About** shows the engine
   version through its C ABI.
6. Commit.

Every model file is pinned by SHA-256 at fetch time; the emulator suite also checks
the opened set's fingerprint. See [KNOWN-ISSUES.md](../KNOWN-ISSUES.md#ki-005).

## Device install

```bash
./gradlew :app:installDebug
```

or `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

### Wireless debugging

On the phone: **Developer options › Wireless debugging › Pair device with pairing
code**. Then:

```bash
adb pair <ip>:<pairing-port>        # enter the six-digit code
adb devices -l                      # the phone appears as an mDNS service
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

The connect port differs from the pairing port and changes when wireless
debugging is toggled. Some vendors (Xiaomi) refuse injected input and
`adb shell ime` unless extra developer options are on; see
[testing.md](testing.md#device-notes). Android requires the user to turn a new
keyboard on and select it themselves, so the app's setup flow is the way in.

## Build types

| Type | Purpose |
|---|---|
| `debug` | Release behaviour plus test tooling: the probe activity and receiver the emulator suites drive, recorded speech in place of the microphone (`VoiceFileCapture`), swipe decode timings (tag `ObadhGestureTiming`), and the `screen` launch extra that opens a settings screen directly. |
| `release` | R8-minified, with a keep rule for the JNI entry class. It **builds** (`./gradlew :app:assembleRelease`, about 41 MB, see [Size](#size)), has been run on a device, and is signed with the release key (see Signing). |

## Signing

Android refuses to install an unsigned APK ("App not installed as package appears
to be invalid"), and a plain `assembleRelease` with no key is unsigned.

| Build | Signed with | Use |
|---|---|---|
| `./gradlew :app:assembleRelease -PdebugSign` | the local debug key | Testing a release build on a device that already has the debug build: same signature, so it installs over it. **Not shippable.** Output: `app/build/outputs/apk/release/app-release.apk`. |
| `./gradlew :app:assembleRelease` with `keystore.properties` | your release key | The shippable build. |
| `./gradlew :app:assembleRelease` with neither | unsigned | Cannot be installed. |

`keystore.properties` lives at the repo root and is git-ignored, as are `*.jks` and
`*.keystore`. It has four keys: `storeFile` (a path, relative to the repo root or
absolute), `storePassword`, `keyAlias`, `keyPassword`. Create the key once with
`keytool -genkeypair -v -keystore <file>.jks -alias obadh -keyalg RSA -keysize 4096
-validity 10000`, and **back the keystore up outside the repo**: an app signed with a
lost key can never be updated. A debug-key build and a release-key build cannot be
installed over each other; uninstall one first, which clears its settings.

Verify a signature with `$ANDROID_HOME/build-tools/<version>/apksigner verify
--print-certs <apk>`.

## Google Play

Google Play builds take `-PplayStore`: it leaves out the swipe-library download, which
Play's Device and Network Abuse policy does not allow, and Gradle refuses a release app
bundle without it. `./gradlew :app:bundleRelease -PplayStore` writes
`app/build/outputs/bundle/release/app-release.aab`, signed with `keystore.properties`
as the upload key when present. Requirements, signing choices, listing, Data safety
answers and the owner checklist are in [play-store/README.md](play-store/README.md).

## CI and releases

Two GitHub Actions workflows live in `.github/workflows/`.

- **`ci.yml`** runs on every push to `main` and every pull request: it fetches the models
  (`scripts/fetch-models.py`), builds the native library for the shipped ARM64 ABI and the
  bridge for the host, runs the unit tests with `OBADH_REQUIRE_ENGINE=1` so the real-engine
  tests cannot skip, and builds the debug APK, which it uploads as an artifact (14 days).
  The engine comes from crates.io through the exact pin, and the models from its
  `models.lock`.
- **`release.yml`** runs when a tag `v*` is pushed. It refuses a tag that does not match
  `versionName` in `app/build.gradle.kts` or that has no matching section in
  [CHANGELOG.md](../CHANGELOG.md) (that section becomes the release notes), runs the tests,
  builds `assembleRelease` signed with the release key, checks the signature with
  `apksigner verify`, and publishes a GitHub release with `obadh-<tag>.apk` and its
  `.sha256`.

### The release key

The key is a 4096-bit RSA PKCS12 keystore (alias `obadh`, valid 10 000 days). CI reads it
from four repository secrets: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`. The workflow writes `keystore.properties` and
the keystore into the runner's temp directory and deletes them at the end. **The keystore is
the app's identity: an update must be signed with the same key, and a lost key cannot be
replaced.** Keep an offline backup of the `.jks` and its passwords; the secrets in GitHub
cannot be read back.

### Cutting a release

1. Bump `versionName` and `versionCode` in `app/build.gradle.kts`.
2. Move the finished entries in `CHANGELOG.md` under a heading `## v<version> — <date>`.
3. Commit and push `main`, and wait for CI to pass.
4. Tag and push the tag:

   ```bash
   git tag -a v0.1.0 -m "Obadh 0.1.0"
   git push origin v0.1.0
   ```

5. The release workflow publishes the signed APK. Install it and check Settings › Version
   before announcing it: R8 can strip JNI-reachable code, so run the release build, not
   only the debug one.

Sideloading note: a debug build and a release build are signed with different keys, so
Android will not install one over the other; uninstall first, which clears the settings.


The combined native host requires `python3 scripts/prepare-heliboard.py`
after building Rust and before Gradle. This prepares the immutable source pin without
another Git history or SDK. `:engine` shares Obadh's existing JNI binaries; `:keyboard`
builds the upstream Latin native library. The current combined APK is ARM64 only so
that both native libraries are present for every shipped ABI. Local release testing:
`./gradlew --max-workers=4 :app:assembleRelease -PdebugSign`. The optional swipe binary
is downloaded only on user request and is not included in the release APK.

Engine 0.10 (app 0.3.0, measured 28 November) grows the optimized release APK from
24.27 to 33.43 MB (+9.16 MB decimal) and the Play bundle from 26.51 to 35.58 MB.
The V4 next-word n-gram is 32.62 MB raw and 17.64 MB deflated, against 29.49 and
10.62 MB before (+7.02 MB): its smoothed probabilities compress less well. The
learned transliteration model `translit.bin` is 3.62 MB raw and 2.29 MB deflated,
the JNI library grows by about 120 KB and the license texts by about 57 KB.
Installed apps gain 6.8 MB more in `filesDir/models`.

Voice typing (app 0.3.0, measured 28 November) adds `libobadh_voice.so`, 21.29 MB
(7.74 MB deflated): the release APK goes from 33.43 to 54.89 MB, because native
libraries are stored uncompressed, and the Play bundle from 35.58 to 43.71 MB. The
28.57 MB speech model is in neither; the app downloads it on request. See
[voice-typing.md](voice-typing.md#size).

The combined optimized ARM64 APK measured on 9 October is about **22 MiB**
(23.1 MB decimal). The app and native module pin the same existing NDK 27; this
allows AGP to strip native symbols rather than packaging roughly 7 MB of debug
information. Rust and English builds use 16 KB max/common-page-size flags.
CI checks the packaged ELF and ZIP entries with `scripts/check-apk-native.py`;
see [native packaging validation](testing.md#native-release-packaging).
The pinned optional swipe decoder is offered only on compatible 4 KB-page devices,
with an unavailable state elsewhere. It is never required for ordinary typing.
