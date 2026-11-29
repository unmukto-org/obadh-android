# Known issues

The entries below describe the legacy 0.1.0 canvas host. The current Android native
host uses different layout and composition machinery; see
[the integration guide](docs/heliboard-integration.md) and
[actual editor tests](docs/testing.md). Real-model correction and JNI now have
emulator coverage; fingerprint pins and physical-host/device diversity remain
additional validation work.

Updated: **2026-10-09**. Only open issues and what remains unverified belong here.
Resolved work belongs in [CHANGELOG.md](CHANGELOG.md). Add dated evidence to the
relevant issue, and remove an entry when its acceptance checks pass.

**Scope:** `0.1.0`. Device evidence comes from one phone: a Xiaomi
M2003J15SC on Android 12 (MIUI), 1080×2340, 440 dpi, used over wireless debugging.
There is no tablet and no other phone. Everything labelled *built, not verified*
was reviewed as a rendering or a unit test, not driven on a device.

| ID | Open issue | Status |
|---|---|---|
| [KI-003](#ki-003) | Merged words after a space (`jukto borrno`) | Fix shipped, not confirmed |
| [KI-004](#ki-004) | Physical tablet/vendor-inset validation | Emulator Gboard parity measured |
| [KI-005](#ki-005) | Engine fingerprint pins and real-data calibration run on the emulator only, not in CI | Gap |
| [KI-006](#ki-006) | Voice typing has never run on a phone | Emulator only |

<a id="ki-003"></a>

## KI-003: Merged words after a space (`jukto borrno`)

**Known:** the user reported the space before a word disappearing so two words
became one. **Suspected cause:** rewrites used `KEYCODE_DEL` events and re-read the
text until its length matched a target; a host that applies key events late would
make that loop over-delete. **Fix:** rewrites now delete exactly the known suffix
with one `deleteSurroundingText`. A unit test with a late-applying host covers it.

**Not confirmed:** the cause was never reproduced (the phone could not be driven),
and the user has not reported back that the problem is gone.

**Acceptance:** typing `jukto borrno` on the affected host keeps the space.

<a id="ki-004"></a>

## KI-004: Physical-device geometry verification remaining

The current native host has measured Gboard comparisons for phone and tablet
portrait/landscape in both system themes, recorded in
[docs/gboard-parity.md](docs/gboard-parity.md). Legacy iPad-derived geometry is no
longer registered. Physical tablet/vendor-inset verification remains outstanding.

**Acceptance:** repeat the automated measurement and touch checklist on physical
phones/tablets, including cutouts and gesture/three-button navigation.

<a id="ki-005"></a>

## KI-005: Engine fingerprint pins and real-data calibration run on the emulator only

iOS pins the autocorrect, autosuggest and transliteration fingerprints and runs the
auto-insert calibration against the real artifacts, so an engine bump that silently
swaps data fails loudly. Since engine 0.10, `scripts/test-native-keyboard.py` does the
same on the emulator through the debug probe: it pins all three fingerprints to the
iOS values and runs the iOS calibration cases (`valo`, `plz`, `jonno`, `bondu`,
`banhla`, `manus` corrected; common words never overridden; deliberate spellings
never reach the learned channel). CI still runs only the JVM tests, which check the
gate structurally and never load the native library.

**Acceptance:** CI runs these checks (an instrumented test or the emulator suite),
so an engine bump cannot merge without them.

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
