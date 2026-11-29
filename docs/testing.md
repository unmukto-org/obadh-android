# Testing

Behavior is verified against the real thing where that is possible without a
device, and the remainder is listed honestly in [KNOWN-ISSUES.md](../KNOWN-ISSUES.md).

## Unit tests (51)

```bash
./gradlew :app:testDebugUnitTest :keyboard:testDebugUnitTest
```

They are plain JVM tests: no emulator, no device, no Robolectric.

| Suite | Tests | Covers |
|---|---|---|
| `CoreLogicTest` | 13 | The `tq` / `qq` input rules and backspace units; stale autocorrect results being dropped; the auto-insert gate (unknown and completion channels never fire, protected words, the frequency floor, the 50× ratio on `manus`, the learned channel's 900 confidence floor and its 500 floor for the ratio rule); the ABI v3 detailed-record layout with its trailing confidence; in-place composition (append-only rendering, reshape, never deleting foreign text, the exact-deletion regression with a host whose key-event deletes land late); packed-record parsing; smart punctuation |
| `EmojiStoresTest` | 8 | Against the **real artifacts**: curated words, misses and normalization, the three-emoji cap with no skin-tone variants, the catalog and English search, skin-tone grouping, Bangla search (exact, prefix, miss, fuzzy), recents eviction, variant preferences |
| `KeyboardLayoutTest` | 17 | Family selection from smallest width; row structure per family; Tab and Caps Lock only where the family has them; the compact home row; the extended number row and pages that never resize; one backspace and one return per page; command-row structure; the unchanged phone layout; secondary glyphs; the number pad's digits and its lack of a language key; and the landscape rules |

`EmojiStoresTest` needs the artifacts: run `./scripts/sync-models.sh` first. If
they are absent it skips rather than fails.

## Actual native editor regressions

The debug-only `NativeKeyboardProbeActivity` supplies a real framework EditText;
its receiver drives the actual service, JNI library and InputConnection. Run:

```sh
source scripts/dev-env.sh
python3 scripts/prepare-heliboard.py
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
python3 scripts/test-native-keyboard.py
```

The suite keeps two fixture spellings (মানুস by tapping the literal, ভাল by undoing a
correction) and removes exactly those through the debug `forget_spelling` command at
its start and end, so it can be rerun on the same AVD. Its personal-prediction fixture
still stays until Privacy → Delete learned words. Do not run automation on a personal
device.

The 80 checks start with the installed engine itself: engine version, C ABI v3, the
three model fingerprints pinned to the iOS values, and the iOS real-data correction
cases through the probe (the learned channel corrects `valo`, `plz`, `jonno`, `bondu`,
`banhla` and `manus`; it never overrides `amar`, `tumi`, `kemon`, `bangla`, `korchi`
or `ami`; `TrYak`, `kSh`, `praNer`, `12` and `,` never reach it), then a personal
snapshot saved on the pre-0.10 n-gram imports (below). In the editor they
type the same words at space and check that backspace right after `valo ` restores
ভাল, which is then kept. They also cover both languages, fast boundaries, correction policy, next-word
prediction, personal OOV words in the actual strip, incognito/learning-off queries,
shortcuts and pairs on/off, email/numeric fields, emoji selection,
double-space punctuation, cursor edits, return actions and language switches.
It also checks shared native controls, manual spelling protection, volume cursor
handling and sensitive clipboard exclusions. Probe overrides leave canonical app
settings unchanged. Learning and clipboard tests create local fixtures; use a
development emulator and clear those fixtures through the app's Privacy/Clipboard
controls afterward. Debug tooling is entirely excluded from the release APK.

Root JVM suites have 41 checks; six native combiner checks verify the seam,
including Roman snapshots retained across boundary flushes. One palette test checks WCAG 4.5:1 label contrast for the system light/dark themes.
Three catalog checks cover fixed reference RGB values, immutable theme IDs, 25 light/28 dark
gradient counts, monotonic stops, numerical meshes and measured key opacity. Legacy canvas-layout
checks below are reference coverage, not native screenshot comparisons.

## Actual touch regressions

```sh
python3 scripts/test-native-touch.py
```

This reads the renderer's key coordinates but sends real Android touch events for
letters, globe, long-space language picking, space-swipe switching and English
word glide, plus typing/restoration in one-handed and floating modes for both
languages. The optional swipe decoder must already be installed via the app's
switch. Touch fixtures use the same debug editor and do not add an emulator image.

`ANDROID_SERIAL=emulator-5554 python3 scripts/test-bangla-glide.py` additionally
checks actual Bangla native decoding, phonetic aliases, continuous spacing,
tap/glide transitions, punctuation, whole-word deletion, bilingual switching,
protected fields, incognito and resized phone/tablet layouts in both orientations.
`ANDROID_SERIAL=emulator-5554 python3 scripts/test-native-shift.py` checks actual
Shift and Caps Lock touches: `t` → `ত`, Shift + `t` → `ট`, one-shot release,
locked `R` → `ড়`, unchanged English casing and literal password input.
See [Bangla glide](bangla-glide.md) for model regeneration and accuracy limits.

`ANDROID_SERIAL=emulator-5554 python3 scripts/test-touch-accuracy.py` replays timed,
overlapping pointers through the debug probe's `touch` command, which dispatches real
`MotionEvent`s to the key view. `adb shell input` cannot overlap two fingers or hold a
timing; this can, so two-thumb rollover, drift during a press and hold durations are
replayed exactly. The checks cover rollover order with either finger lifting first, a
three-key roll and a space rolled between two letters; touches in the padding at the
screen edges and above the top row (once more with a real `input tap`); a space press
that drifts 12 dp or 30 dp without reaching the language slide, and the 70 dp slide that
still switches language; a backspace press drifting 15 dp right or 20 dp left, the 52 dp
delete slide and key repeat after a drift; and, when the swipe decoder is installed, a
Bangla glide that starts on C after a 200 ms dwell. `ObadhTouchPolicyTest` (8 JVM checks
in `:keyboard`) covers the same rules without an emulator. The reference behaviour was
measured on the installed Gboard 18.4.1 with real taps and swipes; wide tablet margins
stay dead beyond 10 dp, as they do there.
The same guide includes the touch-only optimized APK smoke test with an independent
recipient, covering both word-glide languages and media handoff without debug probes.

## Voice typing

```sh
ANDROID_SERIAL=emulator-5554 python3 scripts/test-native-voice.py [--microphone] [--measure 16]
```

Dictates recordings in place of the microphone (a debug-only capture) through the real
toolbar key into the debug editor, and checks the committed Bangla, the spacing, marks
typed while dictating, Cancel, the keys and cursor moves that end a dictation, a
password field, a missing model and the microphone permission dialog. The speech model
is installed by the app's own verified download. `--microphone` also opens the real
`AudioRecord`; start the emulator with `-no-audio` for that, because this AVD hangs
when the guest records with host audio on. The recordings come from
`~/Dev/obadh-voice-models/eval/tts200` and are not in the repository. JVM coverage
(`VoiceTextTest`, `VoiceSessionMachineTest`, `VoicePipelineTest`, `VoiceModelTest`, 44
checks) needs none of that. Details, measurements and what still needs a phone are in
[voice-typing.md](voice-typing.md#tests).

## Gboard geometry and theme comparison

The real installed Gboard and Obadh are measured with actual touch input on one
resized Android 15 ARM64 emulator. This avoids extra emulator images. See
[gboard-parity.md](gboard-parity.md) for the pinned reference, profiles, tolerances,
results and remaining physical-device validation.

```sh
python3 scripts/keyboard-parity.py --keyboard gboard --output build/parity/gboard-system
python3 scripts/keyboard-parity.py --keyboard obadh --output build/parity/obadh \
  --compare-with build/parity/gboard-system
```

Select Gboard System Auto, key borders on and English QWERTY first. Select Obadh
System Auto / borders on / default height / automatic tablet layout.
The harness checks the keyboard is actually visible and the theme has settled,
then restores viewport, rotation, system night mode and selected IME even on failure.
Screenshots and JSON remain ignored build artifacts; no Google artwork is packaged.

Live appearance regression:

```sh
python3 scripts/test-native-appearance.py
```

This changes the actual Material settings, then samples the rendered keyboard
background and key fills in both languages. It checks repeated Light/Dark switches,
wallpaper palettes and border removal without restarting the IME. This catches the
case where preference values update but a cached view still renders the old theme.
It also verifies Cancel leaves the active theme unchanged. Photo regression:

```sh
ANDROID_SERIAL=emulator-5554 python3 scripts/test-native-photo.py
```

On the isolated rooted QA AVD, this creates a tiny fixture, exercises the system picker,
crop/brightness, real activity rotation, Done/Cancel without saving a gallery image, Apply, actual bilingual typing,
re-edit/back and deletion with active-theme fallback. It removes its own gallery theme
and device photo. It does not delete existing themes. Always set `ANDROID_SERIAL`
when the Gboard comparison emulator is also running.

Real toolbar interactions:

```sh
ANDROID_SERIAL=emulator-5554 python3 scripts/test-native-toolbar.py
```

The thirteen checks touch the seven fixed controls, the in-keyboard tools grid and Back,
composing-candidate restoration, language switching, clipboard, comma/emoji hold, private theme destination, microphone
placeholder and password guards in both languages. They also verify the standard
Android preferences route. Debug probes only read control coordinates for these touches;
they do not invoke the tested actions. Reset the fixture to its alphabet layout before
starting a new editor because native utility panels intentionally retain their state.

Tablet policy regression:

```sh
ANDROID_SERIAL=emulator-5554 python3 scripts/test-native-layout.py
```

Four actual UI checks verify manual split overrides and that explicitly selecting
Automatic restores adaptive tablet geometry in both languages. It resizes the
existing QA AVD, restores its viewport afterward and leaves Automatic selected.
Reselect Automatic before the parity matrix to clear deliberate toolbar overrides.

The debug `personalization_probe` command creates isolated C ABI handles, trains a
synthetic OOV word and checks learned predictions, model-only incognito results,
editor-context mismatch, learning-context reset, snapshot preservation and deletion. It frees its handles
and does not change the user's personal dictionary.

The `legacy_snapshot_probe` command, run by the emulator suite, imports
`app/src/debug/assets/personal-autosuggest-pre-0.10.bin` into an isolated handle. That
snapshot was exported through the engine 0.10.0 C ABI on the pre-0.10 n-gram (fingerprint
12903309268127864731) after learning সমুদ্রে, আছো and ঝুমঝুমি after আমি গেলাম. The
check passes when all three surface after আমি গেলাম, the re-export carries the new
fingerprint and still imports, and a foreign fingerprint is rejected.

## What is not covered

- Physical devices, vendor fonts/insets, Android 17 runtime and diverse third-party
  editors still need release validation. Emulated tablet configurations are measured;
  this is not a claim of physical tablet certification.
- Handler timings describe the emulator, not a hardware touch-to-photon guarantee.
- Legacy preview tests describe the previous canvas layout and are reference coverage.
- Engine model fingerprints are pinned by the emulator suite, not yet in CI.

## Native release packaging

```sh
python3 scripts/test-apk-native.py
python3 scripts/check-apk-native.py app/build/outputs/apk/release/app-release.apk
```

Four safety counterexamples check page-rounded RELRO protection. The actual APK
check verifies ARM64-only ELF LOAD alignment, safe RELRO ranges, uncompressed native
entries and 16 KB ZIP payload alignment without extracting another build tree.
The Rust and English libraries use both max/common-page-size linker flags. AndroidX
path has a partial RELRO page with its mutable data on a separate page; the check
verifies no writable LOAD bytes outside RELRO are protected by Bionic's outward
rounding. See [Bionic's implementation](https://android.googlesource.com/platform/bionic/+/refs/heads/main/linker/linker_phdr.cpp).
These static checks do not replace runtime validation on a 16 KB kernel. The
pinned optional decoder has an unsafe mutable tail and is not loaded or offered
on devices with pages larger than 4 KB. Ordinary English and Bangla remain available.

## Device notes

Some phones will not accept injected input from `adb` (Xiaomi blocks it unless
"USB debugging (Security settings)" is enabled), and `adb shell ime enable/set`
needs `WRITE_SECURE_SETTINGS`. In that case a screenshot (`adb exec-out screencap
-p`) works but taps do not, so interaction has to be done by hand. The debug
activities accept launch extras so screens can be reached without taps:

```bash
adb shell am start -n org.unmukto.obadh/.app.MainActivity --es screen about
```

(`screen`: settings, appearance, preferences, correction, gestures, clipboard, shortcuts,
emoji, privacy, about, advanced, setup. Honoured only in debuggable builds. Setup now
uses one page rather than separate welcome/setup/done steps.)

## Manual checklist for a device

For the containing app, review the category index and Advanced overflow menu;
change a switch and a single-choice setting, then restart to check persistence.
Add, edit and delete a text shortcut, including duplicate and unsaved-change
handling. Check the clipboard deletion confirmation and About's build-details
disclosure. Review light/dark mode and large system text; preference rows must
grow with wrapped labels rather than overlap. The 2026-10-09 review used the
Android 15 ARM64 emulator at normal and 150% font size. Android 17 device
behavior remains unverified; compile SDK 37.0 supports the current Material
library. Target SDK is 36, the level Google Play requires for new apps and updates
since 31 August 2026.

1. Enable and select Obadh; the app's banner and setup screen update on their own
   when you choose it in the picker.
2. Type `ami` → আমি; `sotq` → সৎ; `baqq` → বাঁ; backspace removes `qq` as one unit.
3. Type `jukto borrno`; the two words stay separate.
4. Space, double-space (dari), numbers, symbols, shift, caps lock.
5. Open the emoji panel: scroll, jump categories, long-press a hand for tones,
   search in English and in Bangla, return.
6. On a tablet: every key and long-press symbols, split/full layout, keyboard
   tools and rotation with the keyboard open.
7. Switch away and back: the word is kept. Open recents with the keyboard up: the
   card must show the keys at the bottom (see "Window shape" in
   [text-composition.md](text-composition.md)).


## Optional swipe setup

In onboarding or Gestures, switch Swipe typing on. Check the native Download/Cancel
dialog; Cancel must leave the switch off. With connectivity disabled, Download must
show waiting and allow cancellation. Return to Home and kill the background settings
process (not Android's force-stop, which suppresses receivers), then restore network.
The transfer must finish and install without bringing settings to the foreground.
After completion, English and Bangla word glide must enter words; toggling off/on must reuse
the installed library. Check retry UI for a removed/failed download, and run
`SwipeLibraryVerifierTest` for corruption, oversized data and interruption cleanup.
Repeat download and typing in the optimized release: debug verification alone does
not catch native/R8 packaging failures. APK is ARM64 only for this migration preview.
