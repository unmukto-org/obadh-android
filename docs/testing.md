# Testing

Behavior is verified against the real thing where that is possible without a
device, and the remainder is listed honestly in [KNOWN-ISSUES.md](../KNOWN-ISSUES.md).

## Unit tests

```bash
(cd rust/obadh-jni && cargo build --release)   # the bridge for this machine; bootstrap.sh does this
OBADH_REQUIRE_ENGINE=1 ./gradlew :app:testDebugUnitTest :engine:testDebugUnitTest :keyboard:testDebugUnitTest
```

They are plain JVM tests: no emulator, no device, no Robolectric. 147 tests across the
three modules. The real-engine tests load the host build of the bridge and the fetched
models; without them they skip, and with `OBADH_REQUIRE_ENGINE=1` (CI) they fail instead.

| Suite | Tests | Covers |
|---|---|---|
| `CoreLogicTest` | 12 | The `qq` backspace unit; the auto-insert gate (unknown and completion channels never fire, protected words, the frequency floor, the 50× ratio on `manus`, the learned channel's 900 confidence floor and its 500 floor for the ratio rule, one- and two-letter words, the generator's order, a target the bar does not offer, exact loanwords with auto-insert off, a loanword the bar does not show once it shows the answer, and one committed before the answer); the bar's layout; the word emoji tap (a word replaces, a phrase follows, after a commit at the caret); the learning event for every kind of commit |
| `PersonalFilesTest` | 7 | The store's files: an empty export never replaces saved learning; a clear removes the copies kept apart under earlier markers and any unfinished write; a delete that leaves the store, a kept copy or an unfinished write behind is not reported as done; the earlier format goes with its AtomicFile siblings; a marker the disk refuses fails the clear without throwing; a marker that exists but does not read (empty, not a number, 0, negative, a directory) fails the clear and is left as it was |
| `FieldKindTest` | 6 | The fields the engine may read: never a password (text, visible, web or number), number, phone or date, whatever the settings; every other Bangla text field is read (names, addresses, messages, no-suggestion flags), English is not, and email follows smart fields; a browser address bar (a web address field, as Chrome marks its search box) types the keyboard's language; a no-learning field (incognito, personalized suggestions off) is still read and ranked but never learns |
| `EngineIntegrationTest` | 10 | On the **real engine**: every model part opens and the ranker binds; the model set's fingerprint and the iOS calibration cases at space; rank's learned order and gate section against `obadh_model_detailed`; exact loanwords on the bar they commit from, before and after the answer; next words with and without the personal store, and session sync; the context the keyboard passes reads as the whole text in learning, next words and rank (a Bangla word 600 units back, one long token, past the window, a surrogate pair at the cut); undo unlearning once and protecting the literal; the clear marker with the store's files (older snapshots import empty, newer ones are refused, unreadable files are kept apart); word and phrase emoji; the keys literal without a model |
| `TypingCasesTest` | 3 | The engine's shared typing cases (vendored from obadh_engine v1.0.1 in `src/test/resources/typing-cases`) through Android's policies: 58 cases apply, the rest are skipped by named reason (other platforms' field options, smileys, keys Android handles natively); every literal and every recorded engine answer is checked against this build |
| `EmojiStoresTest` | 5 | Against the **real panel artifacts**: the catalog and English search, skin-tone grouping, Bangla search (exact, prefix, miss, fuzzy), recents eviction, variant preferences |
| `ObadhKeysTest` (`:engine`) | 3 | On the host bridge: the engine's key bound, the same literal from the keys call and the unbounded transliterator, and words of 65, 100 and 300 letters keeping their text |
| `PackedRecordsTest` (`:engine`) | 7 | Decoding every packed record of C ABI 4, sentinels and truncation included |
| `DebugParityTest` (`:keyboard`) | 1 | The debug build waits for a commit's suggestions as long as release (200 ms) |
| `ObadhContextTest` (`:keyboard`) | 2 | The text before the cursor: the open word is left out; a long text is passed one unit longer than the engine's window, never splitting a surrogate pair; the connection's cache holds the context and an open word |

`EmojiStoresTest` needs the panel artifacts: run `python3 scripts/fetch-models.py`
first. If they are absent it skips rather than fails.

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

The suite resets the keyboard's learning through the debug `reset_learning` command
(the settings app's clear) before the checks that depend on it, so it can be rerun on
the same AVD. It ends with one personal-prediction fixture learned. Do not run
automation on a personal device.

The checks start with the installed engine itself: engine version, C ABI 4, every
model part opened with the set's fingerprint pinned, and the iOS real-data correction
cases through the probe (the learned channel corrects `valo`, `plz`, `jonno`, `bondu`,
`banhla` and `manus`; it never overrides `amar`, `tumi`, `kemon`, `bangla`, `korchi`
or `ami`; `TrYak`, `kSh`, `praNer`, `12` and `,` never reach it), then the personal
store in a store of its own (below). In the editor they type the same words at space
and check that backspace right after `valo ` restores ভাল, which is then kept. The
host matrix checks the bar after an empty field (the neutral strip), a newline, a
dari and a full stop. They also cover both languages, fast boundaries, correction
policy (an exact loanword committed before the answer and from the bar that shows it),
words of 65, 100 and 300 letters past the engine's key bound, the text the engine
reads when a field opens (never a password, number or English field's, whose text
and keys are not ranked either), no read at all for context or a shortcut in password,
number, email or English fields (the probe counts every such read), a no-learning field
that still ranks and learns nothing, next-word prediction, personal OOV words in the
actual strip and saved to the store, Delete learned words in the settings app clearing
the keyboard, a clear marker raised while the keyboard was not running, a keyboard
restart (as installing swipe typing makes) keeping a word whose save was still
waiting, incognito/learning-off queries,
shortcuts and pairs on/off, email/numeric fields, a word emoji replacing its word, a
phrase emoji following its phrase and an emoji after a commit going in at the caret,
double-space punctuation, cursor edits, return actions and language switches.
It also checks shared native controls, manual spelling protection, volume cursor
handling and sensitive clipboard exclusions. Probe overrides leave canonical app
settings unchanged. Learning and clipboard tests create local fixtures; use a
development emulator and clear those fixtures through the app's Privacy/Clipboard
controls afterward. Debug tooling is entirely excluded from the release APK.

Nine native combiner checks (`:keyboard`) verify the seam,
including Roman snapshots retained across boundary flushes and, on the host bridge, a word past
the engine's 64-letter key bound that keeps growing, commits, and returns under the bound on backspace. One palette test checks WCAG 4.5:1 label contrast for the system light/dark themes.
Three catalog checks cover fixed reference RGB values, immutable theme IDs, 25 light/28 dark
gradient counts, monotonic stops, numerical meshes and measured key opacity.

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
checks actual Bangla native decoding, phonetic aliases, continuous spacing, the
whole text before a glided word reaching learning (the spaces glides put in, and
after 600 characters of text),
tap/glide transitions (letters right after a glided word start the next word, and
taps replayed before a glided word is decoded keep both words),
punctuation, whole-word deletion, bilingual switching,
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

The debug `personalization_probe` command opens a personal store of its own on the
keyboard's model, teaches it a synthetic OOV word after আমার and checks that a session
with the store offers it and one without does not, that a clear at a marker forgets it,
that an older snapshot imports empty against the marker, and that export and import
round-trip. It frees its handles and does not change the user's store.

## Engine latency

```sh
python3 scripts/measure-engine-latency.py [--rounds 3] [--cold 5]
```

The keyboard times its own typing path when `log.tag.ObadhTimings` is `D`, in any
build; the script turns that on, types Bangla prose, moves the cursor ten times,
restarts the keyboard for cold opens and reads the keyboard process's memory. A debug
build is driven through the probe at 10 keys per second. A release build is driven by
taps on its soft keys in the media recipient, about 3 keys per second so that each
`input` process starts while the keyboard is idle; record the key positions first with
`scripts/test-release-keyboard.py --record-geometry` on the debug build.

Measured 2026-12-12 with obadh_engine 1.0.1 on the `obadh-review-api35` emulator
(Android 15, arm64, 4 cores, on an Apple M3 Max), next-word prediction on, in
milliseconds:

| Event | Budget (p99) | Release p50 / p95 / p99 | Debug p50 / p95 / p99 |
|---|---|---|---|
| Letter: the bar for the open word | 8 | 1.59 / 2.56 / 4.46 | 2.18 / 5.62 / 7.44 |
| Space: next words | 16 | 4.87 / 6.38 / 10.19 | 5.45 / 8.64 / 9.78 |
| Space: one learning event | with next words | 0.03 / 0.07 / 0.17 | 0.06 / 0.26 / 0.41 |
| Sync after a cursor move | 100 | 0.06 / 1.20 / 4.21 | 1.38 / 6.52 / 6.52 |
| Cold open of the model | 150 | 119 (max 139, 8 opens) | 96 to 116 |
| Store write, on the worker | none | 2.94 / 11.43 / 21.07 | 2.96 / 7.65 / 23.22 |

Every event is within its budget. A letter's cost is `obadh_session_rank`, which grows with
the length of the keys; the keyboard calls it once per keystroke and keeps the last 32
answers. After the typing, the release keyboard process holds 97 to 101 MB (PSS, two
runs). The emulator shares the host, so runs vary with its load: of three debug runs, two
measured a letter p99 of 7.44 and 7.76 ms and one 14.31 ms with every event about twice as
slow, and one release run of five cold opens had one of 205 ms.

## Main-thread time at a commit

```sh
ANDROID_SERIAL=emulator-5554 python3 scripts/measure-commit-latency.py [--rounds 30]
```

The debug probe replays timed touches on the key view and logs how long the main thread
took over each one. Each round types fast in a fresh Bangla field: letters 45 ms apart and
space 20 ms after the last one, before the bar has the open word's answer, so the commit
asks the engine and waits for it; and two glides, each started 600 ms after the last tap
(HeliBoard reads a stroke that starts sooner after fast typing as a tap) and followed 30 ms
after the lift by space or the next word's first letter. The script also reports how many
rounds left the text as typed. Swipe typing must be installed.

Measured 2026-12-12 with obadh_engine 1.0.1 on the `obadh-review-api35` emulator, 40
rounds (host load 10 to 21), main-thread milliseconds against the 16 ms budget; all 40
rounds left the text as typed:

| Event | p50 / p95 / p99 |
|---|---|
| Space after typed letters | 3.48 / 9.05 / 12.43 |
| Space after a glide | 0.93 / 2.60 / 3.32 |
| Letter after a glide | 0.81 / 3.35 / 3.99 |
| Glide lift | 0.20 / 1.04 / 4.04 |
| Letter | 0.49 / 2.06 / 6.12 |

### Galaxy S25 Ultra (Android 17)

On December 13, 2026, two interleaved runs each compared `main` at `2260bad`
(engine 0.11.0) and `feature/engine-1.0` at `2b75235` (engine 1.0.1). Both
used optimized, signed ARM64 APKs with separate application IDs. Real key taps
typed the same Bangla prose into a separate editor. These are durations inside
the keyboard's suggestion callback, not touch-to-display timings. Cold open
measures opening the models, excluding the first APK-to-storage copy.

| Measure | Limit | Main, runs 1 / 2 | Engine 1.0.1, runs 1 / 2 |
|---|---:|---:|---:|
| Letter p99 (ms) | 8 | 21.35 / 20.76 | 13.34 / 13.19 |
| Next words p99 (ms) | 16 | 0.61 / 0.71 | 28.07 / 28.44 |
| Cursor sync p99 (ms) | 100 | | 4.97 / 4.31 |
| Cold model open max (ms) | 150 | 7 / 12 | 79 / 83 |
| Keyboard PSS after typing (MiB) | | 152.6 / 150.0 | 177.2 / 177.9 |

The four runs produced 269 to 270 letter samples and 53 to 54 next-word
samples each. Each cold-open maximum is from two opens. PSS is Android's
proportional resident memory measurement. The candidate grows by 11.5 and
26.3 MiB from the first loaded editor to the end of typing, and holds about
25 to 28 MiB more than `main` after the same workload. The S25 letter and
next-word budgets are open ([KI-007](../KNOWN-ISSUES.md#ki-007)).

Two Debug touch replays per build, 15 rounds each, typed `ami`, glided
`bhalo`, typed `kemon`, glided `achi`, then immediately typed `tumi`. The
candidate kept the expected text in all 30 rounds. Main missed the last word
in all 30. Main-thread commit p99 was 7.66 and 8.00 ms on the candidate,
and 13.21 and 12.05 ms on main, within the 16 ms commit budget in each run.

#### Held-space predictions

When the bar has settled the open Bangla word, pressing Space can prepare
predictions for the text that a normal release would commit. The regular
release query publishes the bar. Sliding off, entering cursor mode, pressing
another key, and changing fields cancel queued work. A confirmed soft Space
release asks for its bar without the 100 ms typing debounce.

On the S25, eight paired Debug touch replays used 70 ms holds. Prefetch on and
off produced identical editor text and suggestion order. With prefetch on,
the median next-word callback fell from 12.54 to 0.29 ms. Release to bar
publication fell from 28.70 to 12.91 ms at the median, with maxima of 32.01
and 18.54 ms. Touch-down to publication was 82.54 ms at the median with
prefetch on, including the hold. Holding Space for cursor mode neither
committed the word nor published a new bar. This sample measures bar
publication on the UI thread. It does not measure the display frame.

A signed Release smoke test waited for the letter's rank callback, then used
eight consecutive 70 ms holds in one editor. It verified the committed text
at every space. The median and maximum were 0.21 and 0.34 ms in the next-word
callback, 11.28 and 12.70 ms from release to bar publication, and 84.67 and
90.01 ms from touch-down to bar publication. This tests the settled path.
Fast commits with an unsettled bar and the letter budget still need a full
Release replay.

In a matched signed Release comparison, each build committed আমি eight times
in the same independent editor after a 70 ms Space hold. Publication after
release took 105.93 ms median and 106.94 ms max on `main`, and 10.12 ms median
and 13.07 ms max on the candidate. The callbacks themselves took 0.15 and
0.22 ms at the median, respectively. The candidate meets 16 ms from release in
this settled-space sample. [Remaining engine work](../KNOWN-ISSUES.md#ki-007)

## What is not covered

- Other physical devices, vendor fonts and insets, and diverse third-party
  editors still need release validation. Tablet layouts are measured on the emulator.
- Handler timings measure work inside the keyboard. Touch-to-display latency is separate.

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
