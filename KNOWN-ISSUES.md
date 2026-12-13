# Known issues

The entries below cover the native keyboard host and engine issues it exposes. See
[the integration guide](docs/heliboard-integration.md) and
[the editor tests](docs/testing.md). The JVM tests run the real engine, and the
emulator suites drive the installed APK with real-model correction and the JNI
bridge; what physical phones and tablets still need to confirm is listed per entry.

Updated: **2026-12-13**. Only open issues and what remains unverified belong here.
Resolved work belongs in [CHANGELOG.md](CHANGELOG.md). Add dated evidence to the
relevant issue, and remove an entry when its acceptance checks pass.

**Scope** · The native host built from this repository. Entries name the
physical devices used alongside the Android 15 ARM64 emulator and the JVM tests.

| ID | Open issue | Status |
|---|---|---|
| [KI-003](#ki-003) | Merged words after a space (`jukto borrno`) | Emulator keeps the space; reporting phone not confirmed |
| [KI-004](#ki-004) | Physical tablet/vendor-inset validation | Emulator Gboard parity measured |
| [KI-005](#ki-005) | Engine fingerprint pin and real-data calibration in CI | PR check passed, awaiting a run on main |
| [KI-006](#ki-006) | Voice typing has never run on a phone | Emulator only |
| [KI-007](#ki-007) | Engine latency at typing pace on the Galaxy S25 Ultra | Engine 1.1.0 design item |

<a id="ki-003"></a>

## KI-003: Merged words after a space (`jukto borrno`)

**Known:** a user reported the space before a word disappearing so two words
became one, on a Xiaomi M2003J15SC running Android 12 (MIUI). The keyboard commits
each word through the foundation's composing region, and the emulator suite types
words across a space at one key per millisecond and keeps the space (the phrase
emoji check types `shuvo jonmodin` and expects শুভ জন্মদিন).

**Not confirmed:** the cause was never reproduced, and the keyboard has not been
driven on that phone: Xiaomi blocks injected `adb` input unless "USB debugging
(Security settings)" is on ([device notes](docs/testing.md#device-notes)), so it is
a manual check ([manual checklist](docs/testing.md#manual-checklist-for-a-device), step 3).

**Acceptance:** typing `jukto borrno` on a MIUI phone keeps the space; then remove
this entry.

<a id="ki-004"></a>

## KI-004: Physical-device geometry verification remaining

The current native host has measured Gboard comparisons for phone and tablet
portrait/landscape in both system themes, recorded in
[docs/gboard-parity.md](docs/gboard-parity.md). Physical tablet/vendor-inset
verification remains outstanding.

**Acceptance:** repeat the automated measurement and touch checklist on physical
phones/tablets, including cutouts and gesture/three-button navigation.

<a id="ki-005"></a>

## KI-005: Engine fingerprint pin and real-data calibration in CI

An engine bump that silently swaps data must fail loudly. `EngineIntegrationTest`
loads the host build of the bridge and the fetched models, pins the model set's
fingerprint and runs the iOS calibration cases at space (`valo`, `plz`, `jonno`,
`bondu`, `banhla`, `manus` corrected; common words never overridden; deliberate
spellings never reach the learned channel). CI builds the host bridge and runs the
unit tests with `OBADH_REQUIRE_ENGINE=1`, so these tests fail there instead of
skipping. `scripts/test-native-keyboard.py` repeats the checks on the emulator
through the installed APK.

**2026-12-12, engine 1.0.1:** the local run with `OBADH_REQUIRE_ENGINE=1` executes
`EngineIntegrationTest` (10 tests) and `TypingCasesTest`, none skipped, and the
emulator suite reads version 1.0.1, C ABI 4 and the pinned fingerprint from the
installed APK. The [PR check for `2b75235`](https://github.com/unmukto-org/obadh-android/actions/runs/49037891970/job/150837008656)
passes. A run on `main` remains.

**Acceptance:** one CI run on `main` shows `EngineIntegrationTest` executed, not
skipped; then remove this entry.

<a id="ki-006"></a>

## KI-006: Voice typing has never run on a phone

**Known (2026-11-28):** on the API 35 emulator the keyboard records with the real
`AudioRecord`, dictates recordings to the expected Bangla, and loads the model in about
half a second ([docs/voice-typing.md](docs/voice-typing.md#measurements)). The emulator
runs on a desktop processor and hears no real microphone.

**Not verified:** a real microphone and room, speed and memory on a phone processor,
audio focus against real apps and calls, how chat apps draw a composing region several
words long, device makers' permission dialogs, TalkBack, and the model download on a
mobile connection. The list is in
[docs/voice-typing.md](docs/voice-typing.md#open-items).

**Acceptance:** `scripts/test-native-voice.py` is emulator-only, so this is a manual
pass of that list on at least one mid-range phone, with the measured figures added to
the document.

<a id="ki-007"></a>

## KI-007: Engine latency at typing pace on ARM64 hardware

**Owner** · Obadh engine 1.1.0 design.

At 130 ms between inputs on the Galaxy S25 Ultra, engine 1.0.1 took 7.54 ms
at the median and 15.24 ms at p99 for rank. The complete letter callback took
7.84 ms at the median and 15.51 ms at p99 against an 8 ms design budget. The
diagnostic used 294 letter callbacks with the same ARM64 JNI binary as Release.
In two earlier signed Release replays, letter p99 was 13.19 to 13.34 ms for
engine 1.0.1 and 20.76 to 21.35 ms on `main`. [Device measurements](docs/testing.md#galaxy-s25-ultra-android-17)

In a separate native probe at the same pace, a new-context next-word query
took 16.62 ms at the median and 30.93 ms at p99. That slow sample spent
10.21 ms in the transformer step and 12.26 ms scoring the rare-word
vocabulary. Default, display-priority, and 8 ms Android performance-hint modes
gave letter p99 of 15.51, 17.42, and 15.59 ms, respectively. The worker keeps
default scheduling.

With a settled open word, held-space prefetch and immediate publication cut
median Release key-up to bar publication from 105.93 ms on `main` to 10.12 ms.
The slowest of eight presses per build took 106.94 and 13.07 ms, respectively.
Next-word work for a new context without prefetch can still exceed 16 ms.
The full Release replay with fast, unsettled spaces remains open.

The first-word Release memory check was 0.47 to 3.17 MiB higher in private
dirty memory and 30.11 to 34.25 MiB higher in private clean memory. This
characterizes the first six seconds around that commit. Peak Release memory
over the full typing replay remains open.
