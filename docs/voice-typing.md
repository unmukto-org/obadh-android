# Voice typing

Bangla dictation in the keyboard, from 0.3.0. Speech is recognized on the phone. Audio
and text never leave it. The recognizer and the model are the ones obadh-ios and
obadh-macos ship, so the same speech gives the same text on all three.

What differs on Android is everything around them. An iOS keyboard extension cannot
record, so on iOS the containing app records and hands text back. An Android input
method can record itself, so here the keyboard opens the microphone, recognizes, and
writes into the field while the user speaks. There is no trip to an app and no second
process.

Until this release the microphone key switched to the device's voice input method,
which meant Google, audio sent to a server, and nothing at all on a phone without
Google's app.

## Using it

The microphone key is at the right end of the toolbar. The first time, two things are
missing and the key leads to each: the speech model (it opens the app's Voice typing
screen, which downloads it) and the microphone permission (Android's dialog appears
over the app being typed in).

After that:

- Tap the microphone and speak. Tap it again to stop.
- Words appear as they are recognized. Settled words are ordinary text. The words still
  forming are underlined, like a word being typed, and may change.
- The toolbar becomes a listening bar: Cancel, the state (Starting, Listening,
  Finishing), a level meter, and the microphone key drawn as Stop.
- `.` `,` `?` `!` `;` `:` `-` `(` `)` `"` place that mark after the words spoken so
  far. The full stop gives the daari (।), as it does when typing Bangla. Shift and the
  symbols page do not interrupt, which is how `?` and `!` are reached.
- Any other key ends the dictation, keeps what was heard, and then does what it always
  does. The first word typed after a dictation gets its space.
- Cancel stops and drops the underlined words. Words already settled stay.
- Eight seconds without a voice ends it.
- Moving the cursor, leaving the field or hiding the keyboard ends it and keeps its text.

Only Bangla is recognized. English spoken mid-sentence comes out as Bangla sounds.

## Design decisions

### 1. The keyboard records, with `RECORD_AUDIO`

`MicrophoneCapture` opens an `AudioRecord` (source `VOICE_RECOGNITION`, 16 kHz mono,
16-bit) inside `ObadhInputMethodService`'s process for the length of one dictation.
There is no foreground service and no `FOREGROUND_SERVICE_MICROPHONE` permission.

Why that is allowed: since Android 11 an app may use the microphone only while it is in
use. Android binds a visible input method with the foreground capabilities of the
system itself, so a keyboard on screen counts. Measured on the API 35 emulator while
dictating: `cmd appops get org.unmukto.obadh RECORD_AUDIO` reports `Uid mode:
foreground` and `allow (running)`, and `dumpsys audio` lists the recording as
`src:VOICE_RECOGNITION not silenced`. `scripts/test-native-voice.py --microphone`
asserts both, and that the recording is over when the dictation ends.

The corollary is that the dictation must not outlive the keyboard. Hiding the keyboard,
a new field and the service being destroyed all end it at once.

**Asking for the permission.** An input method has no activity, so Android cannot show
the runtime dialog from it. Two places ask:

- `VoicePermissionActivity`: see-through, in its own task, shows only Android's dialog
  and finishes. The keyboard starts it when the microphone key is pressed without the
  permission. Finishing returns to the app the user was typing in.
- The app's Voice typing screen has the same request as a button, for doing it ahead
  of time.

States:

| State | What the user sees |
| --- | --- |
| Never asked | Android's dialog. Allow: "Microphone allowed. Tap the microphone to talk." Nothing starts recording behind a dialog; the next press does. |
| Refused once | A short message. The next press shows the dialog again. |
| Refused twice, or blocked by a device policy | Android answers without a dialog. Obadh then shows its own: what the microphone is for, **Open settings** (Obadh's page in Android settings) and Cancel. The Voice typing screen shows **Open Android settings** in place of **Allow microphone**. |
| Revoked later in Settings | Android restarts the app. The next press asks again. |

Android does not tell an app that a dialog was dismissed rather than refused. Both
report "no rationale", so the blocked state is recognized by the answer arriving within
450 ms, before any dialog could have been read.

### 2. Model delivery: a verified download, the same in both builds

The model is 28.6 MB (22.7 MB compressed) and must not be in git. Three ways to get it
onto a phone were compared.

| | Verified download on request (built) | Play Asset Delivery, install-time | Play Asset Delivery, on-demand or fast-follow |
| --- | --- | --- | --- |
| Works in the GitHub APK | Yes | No. An APK would have to bundle the model (about +23 MB) or download it anyway | No |
| Works in the Play bundle | Yes | Yes | Yes |
| Code paths | One, tested once | Two: asset pack on Play, something else on GitHub | Two |
| Extra library | None | None. The pack is a split APK read through `AssetManager` | `com.google.android.play:asset-delivery`, under the Play Core SDK terms: not open source, so not something a GPL-3.0 app should link, and absent from a non-Play phone |
| Cost to someone who never dictates | Nothing | About 23 MB more to download, 28.6 MB installed, cannot be deleted | Nothing |
| Storage when used | 28.6 MB, deletable in the app | 57 MB: sherpa-onnx opens files by path, so the pack's files must be copied out, and the pack itself stays | 28.6 MB |
| Network use by Obadh | One download from GitHub, when asked | None | Through Play |
| Integrity | SHA-256 of every file, pinned in the app | Play's signature | Play's signature |
| Owner work | None | A new asset-pack module, the model fetched at build time, Play Console review of a larger bundle | The same, plus the library |

The download is what is built, for both `-PplayStore` and the GitHub APK. It keeps one
code path, costs nothing to people who do not dictate, and adds no proprietary library.
Google Play's Device and Network Abuse policy forbids downloading executable code from
outside Play. A speech model is data that ONNX Runtime, which ships inside the APK,
interprets. The recognizer itself is never downloaded, which is why it adds to the APK
size in both builds (see Size).

An install-time asset pack is the alternative if the owner wants the Play build to
make no network request for voice typing at all. It needs no code from Google, only a
second source for the same four files, and `VoiceModelStore` would copy them out and
verify them against the same manifest. It is not built.

How the download works (`VoiceModel.kt`, `VoiceModelDownload.kt`), following
[obadh-speech's client rules](https://github.com/unmukto-org/obadh-speech/blob/main/docs/clients.md):

- **Pinned.** `VoiceModel.FILES` holds the name, size and SHA-256 of the four files of
  release `bn-streaming-int8-1`, compiled into the app. A manifest downloaded next to
  the files is never read. "Latest" is never followed, so a new release cannot change
  what this version loads.
- **One address.** `BuildConfig.VOICE_MODEL_BASE_URL`, set in `app/build.gradle.kts`
  (`-PvoiceModelBaseUrl=` overrides it; Gradle refuses anything but `https://`). Today
  it is `https://github.com/unmukto-org/obadh-speech/releases/download/bn-streaming-int8-1/`.
  If the files move, only this changes; what the app accepts does not.
- **Verified before it has a trusted name.** Each file is written to `<name>.part` in
  `filesDir/voice/bn-streaming-int8-1/`. Only when its size and SHA-256 match is it
  renamed into place. A mismatch deletes it. More bytes than the pinned size are
  refused while downloading. The recognizer only ever opens the final names.
- **Private.** `filesDir`, which no other app can read or write.
- **Resumable.** An interrupted file continues from its `.part` with an HTTP `Range`
  request (GitHub's release storage honours it). A server that ignores the range
  restarts that file.
- **Cancellable.** Between any two reads. The partial file stays for next time.
- **Away from typing.** WorkManager runs it in the app's main process with a
  connected-network constraint. The keyboard process never touches the network for it.
- **Deletable.** Voice typing › Delete speech model.

Each microphone press checks that the four files are present with their exact sizes
(four `stat` calls). The full hashes are checked when the files are installed, not on
every press: re-reading 28.6 MB would add to every start, and the directory is
writable only by Obadh.

The model's `LICENSE.txt` and `NOTICE.txt` are not downloaded. Their text is in the
APK (About › Voice typing), so it is there before the model is.

### 3. Not a system `RecognitionService`, for now

Android lets an app offer speech recognition to other apps by implementing
`android.speech.RecognitionService`. Obadh does not, and the recommendation is to leave
it out of 0.3.0. From Android's documentation and source, not tested here:

- **Few apps would reach it.** `SpeechRecognizer.createSpeechRecognizer(context)`
  binds the device's default recognizer, which on current Android follows the chosen
  digital assistant rather than a setting of its own. `createOnDeviceSpeechRecognizer`
  (Android 12) binds only the service the device maker configured. An app can name
  Obadh's component explicitly, but it has to know Obadh exists.
- **It records for other apps while Obadh is not on screen.** That is exactly what the
  while-in-use rule blocks. Only the system's default recognizer is exempt. Anything
  else needs a foreground service of type `microphone` with a notification, and a
  foreground-service declaration on Google Play.
- **It is another privacy surface.** Audio of a different app's user flows through
  Obadh's process, with attribution to pass on (`AttributionSource`), concurrent
  callers to refuse, and a Data safety answer to revisit.
- **Bangla only.** Most callers ask for the device language and would get a refusal.

It is neither small nor clean. If it is wanted later, `VoiceRecognitionPipeline` has no
dependency on the keyboard and could be driven by such a service unchanged.

### 4. The listening state

The bar replaces the tools and candidates for as long as a dictation runs. The keys
below stay, so punctuation can be typed.

| | |
| --- | --- |
| Start and stop | The microphone key. While listening it is drawn as Stop on the keyboard's action colour and is named "Stop voice typing". |
| State | "Starting…" (microphone open, model loading), "Listening", "Finishing…" (the last words are being recognized). |
| Level | `ObadhVoiceMeter`: recent loudness as bars in the keyboard's own text colour, newest beside the key. -50 dBFS reads as nothing, -10 dBFS as full. |
| Cancel | The X at the left. Drops the underlined words. |
| Messages | Shown in the bar for 2.5 s after it ends: see below. |

| Situation | Message |
| --- | --- |
| No model | None. The key opens Voice typing in the app, which has the download. |
| No permission | Android's dialog, or Obadh's own when Android no longer shows one. |
| A call is ringing or in progress (`AudioManager.mode`) | "Voice typing is unavailable during a call". Nothing is opened. |
| Another app takes audio focus, or Android silences the recording | "Another app took the microphone". The text so far stays. |
| `AudioRecord` cannot start or stops with an error | "The microphone could not be opened" |
| The model cannot be loaded | "The speech model could not be loaded" |
| Recognition falls 60 s behind the microphone | "Voice typing fell behind and stopped" |
| Eight seconds of silence | "Stopped listening" |
| Password field | The key is not shown. If it is reached another way: "Voice typing is off in password fields". |

**Password fields never record.** The check comes first in `VoiceSessionMachine`,
before the model or the permission is even looked at, and a dictation in progress ends
when the field changes.

**No audio is stored or sent.** Samples go from `AudioRecord` into `VoiceAudioRing`, a
fixed buffer in memory, and from there into the recognizer. The ring is zeroed and the
model freed when the dictation ends. No code under `voice/` opens a file for writing
except the model download, and none opens a socket except that download. The log
(`ObadhVoice`) has durations and failures, never text or audio. Android shows its own
microphone indicator while the keyboard records.

**Other sound.** A dictation asks for transient audio focus, so that a well-behaved
music or video app pauses while the user speaks and resumes after. Not checked against
real apps; see Open items.

**TalkBack.** The state label is a polite live region, so "Starting", "Listening" and
the messages are spoken as they change. Cancel and the microphone key have names
("Cancel voice typing", "Voice typing", "Stop voice typing"). The meter is decorative
and hidden from accessibility. Targets are 48 dp. Not yet checked with TalkBack
running; see Open items.

### 5. Memory and battery

A recognizer is created for each dictation and destroyed when it ends, as on iOS and
macOS. The library itself is loaded on first use, on the recognition thread, never at
keyboard start. In exchange for the load time below, the keyboard, which stays alive
for as long as the phone is on, holds no model between dictations. Audio that arrives
while the model loads waits in the ring, so the first word is not lost.

Decoding is greedy search on two threads, as on the other platforms: beam search
rewrites words already shown.

## Measurements

`scripts/test-native-voice.py --measure 16`: sixteen synthetic recordings (57 s of
audio: eight read sentences, eight casual messages), each dictated at the speed of
speech through the real keyboard into a real `EditText`, one fresh recognizer per
recording. Debug build, `obadh-api35` emulator (Android 15, arm64 guest on an Apple M3
Max under the hypervisor, four cores).

| | Median | Worst |
| --- | --- | --- |
| Model load (library already loaded; the first dictation after the keyboard starts took 0.60 s) | 0.50 s | 0.53 s |
| First text after the microphone key | 0.77 s | 1.42 s |
| Stop to final text, including the 0.45 s post-roll | 0.45 s | 0.47 s |
| Real-time factor (time inside the recognizer per second of audio) | 0.022 | 0.024 |
| Keyboard process memory (PSS), idle | 143 MB | |
| Keyboard process memory (PSS), peak while dictating | | 219 MB |
| The same, five seconds after the last dictation | 162 MB | |

So a dictation costs about 75 MB while it runs. The recognizer's memory is freed when
it ends; the process stays about 20 MB above where it began because the allocator
keeps emptied pages for a while, as on macOS. Sixteen dictations in a row did not
ratchet the peak upward (201 to 219 MB throughout).

The first-text figure is the model's: it emits after about 0.64 s of audio, and the
model finishes loading inside that time. The one slow start (1.42 s) is a recording
that opens with a short pause.

Word error rate over the sixteen recordings was 22%. The set mixes read sentences
with casual messages full of English words, which the model writes as Bangla sounds.

A dictation of pure silence through the real `AudioRecord` ended by itself after 8.4 s.

**What these do and do not say.** The emulator runs arm64 code natively on a desktop
processor, so the times are a floor, not a phone's. The macOS figures on the same
machine are 0.26 s to load and a real-time factor of 0.017, so the Android runtime and
JNI path cost little. A mid-range phone core is several times slower than this one. At
a real-time factor of 0.025 here, recognition keeps up with speech with a wide margin
even at ten times the cost, but the load time and the first-text delay will be longer
and have to be measured on a phone. Memory is the more portable figure, since it is
set by the model and ONNX Runtime rather than the processor.

## Text insertion

`VoiceTranscriptBuilder` (ported from obadh-ios) splits each hypothesis into committed
words and a tentative tail: the last word is held back, a word commits once two
consecutive hypotheses agree on it, and a pause or the end commits everything.
`VoiceDraftReconciler` turns that into "newly committed text, then the new tail".

On iOS the tail is document text that has to be found and verified before it is
rewritten. An Android input method owns a composing region, as a macOS one owns marked
text, so each step is one `commitText` and one `setComposingText`. Committed text is
never touched again.

The writes go through the keyboard's own `RichInputConnection` (three small checked
patches, `obadhVoiceBegin`, `obadhVoiceWrite` and `obadhVoiceEnd`), not around it, so
its cursor bookkeeping stays true and typing afterwards behaves as usual. A word being
typed when the microphone is pressed is committed first.

Spacing: a space before the dictation only when the cursor follows a word. Dictated
text ends without a space, so a mark typed next attaches to it. The next typed word
gets its space from the keyboard's existing "phantom space", the one used after a
glided word.

A selection change the keyboard did not cause ends the dictation. The text stays where
it is and nothing more is written.

Punctuation (`VoicePunctuation`): a mark is pinned by word position, not character
offset, so a revision of the word being spoken cannot swallow it. Its position comes
from the audio: once the speech the key followed has ended and the recognizer has
caught up, the words so far are committed and the mark is pinned after them.

Stopping: the microphone runs for 0.45 s more, so the last word is whole, then the
recognizer reads to the end and everything is committed. A key, a cursor move or
losing the field cannot wait for that and keep what is on screen. If the recognizer has
not answered four seconds after a stop, what is on screen stays.

## Model and runtime

| | |
| --- | --- |
| Model | `alphacep/vosk-model-small-streaming-bn` 0.60, Zipformer2 streaming transducer, int8 encoder and joiner, float decoder. Apache-2.0. |
| Files | `encoder.int8.onnx`, `decoder.onnx`, `joiner.int8.onnx`, `tokens.txt`: 28,572,809 bytes, the same bytes obadh-ios downloads and obadh-macos bundles. |
| Runtime | sherpa-onnx 1.13.8 with ONNX Runtime 1.28.2, CPU, 2 threads |
| Decoding | Greedy search. Endpoint after 1.2 s of silence following speech. |

`scripts/build-sherpa-onnx-android.sh` builds the runtime from source at a pinned tag
and commit, for arm64-v8a, into one library, `libobadh_voice.so`: Obadh's JNI shim
(`native/obadh-voice`, six functions) with sherpa-onnx's C API, its C++ dependencies
and ONNX Runtime linked in statically. Text to speech and speaker diarization are
compiled out. Upstream's prebuilt Android libraries include TTS, which links eSpeak NG
(GPL-3.0-or-later) and piper-phonemize. Obadh's build has none of it, and the script
fails if a trace of it reaches the library. ONNX Runtime is the static arm64 build
sherpa-onnx pins, checked again here by SHA-256.

The library exports only the six JNI functions, is linked with 16 KB page alignment
(`max-page-size` and `common-page-size` 16384) and passes
`scripts/check-apk-native.py` in the release APK.

The library is not in git either. A build without it still works: `BuildConfig.VOICE_TYPING`
is false, the microphone key and the Voice typing settings are absent, and nothing
else changes. CI builds it and caches the result.

## Size

Measured on this branch on 28 November 2026, arm64 only, R8, debug-signed.

| | Before | With voice typing |
| --- | --- | --- |
| `libobadh_voice.so` | | 21.29 MB (7.74 MB deflated) |
| GitHub release APK (native libraries stored uncompressed, as 16 KB devices require) | 33.43 MB | 54.89 MB |
| Google Play bundle (`.aab`) | 35.58 MB | 43.71 MB |
| Speech model, downloaded on request, not in either | | 28.57 MB |

A Play install downloads compressed splits, so its increase is close to the deflated
figure, about 8 MB. A GitHub APK grows by the full 21 MB.

The recognizer cannot be downloaded on Google Play (it is executable code), so it is
in every APK. Most of it is ONNX Runtime's full operator set. A minimal ONNX Runtime
build with only the operators this model uses would be much smaller. That means
building ONNX Runtime from source, which neither iOS nor macOS does yet; it is the
size lever to pull next, for all three.

## Tests

JVM tests (`./gradlew :app:testDebugUnitTest`), no device, model or microphone:

- `VoiceTextTest` (12): the transcript builder (hold-back, agreement, pauses, NFC),
  the reconciler (spacing, commits, stale snapshots), punctuation (the daari, pairs,
  spacing, pinned and pending marks), and two hundred random recognizer histories in
  which committed text never changes.
- `VoiceSessionMachineTest` (11): every transition. A password field refuses before
  anything is asked, the model is checked before the permission, each failure releases
  the microphone, and no phase is a trap.
- `VoicePipelineTest` (9): the pipeline with a scripted recognizer: the post-roll,
  audio spoken while the model loads, pauses, marks pinned from the audio, an overrun
  ring stopping the dictation rather than splicing audio, and the model freed and the
  audio zeroed on close.
- `VoiceModelTest` (12): the pinned manifest; a download verified and moved into
  place; a tampered file (same size, one byte changed) deleted and never given a
  trusted name; wrong sizes; a file altered after install; resume by `Range`; a
  server that ignores ranges; a foreign partial file; cancel; a missing file; plain
  HTTP refused. It runs against a local server. When this machine has the real model
  files it also checks them against the pinned hashes.

On the emulator, `ANDROID_SERIAL=emulator-5554 python3 scripts/test-native-voice.py`
(a debug build: recordings are dictated in place of the microphone through
`VoiceFileCapture`, which is in the debug source set and not compiled into release):

- the model installed by the app's own download from the public release;
- a recording dictated after a word being typed, by pressing the real toolbar key: the
  typed word, a space, then the speech, within a word-error bound against the
  reference, and nothing shown while listening changed at the stop;
- typing afterwards gets its space;
- `.` and `?` typed while dictating end up as `।?` after the words;
- Cancel, a typed letter, the symbols page, a cursor move, leaving the field;
- a password field, a missing model, and the permission dialog refused twice;
- with `--microphone`: the real `AudioRecord` in the keyboard, the app-op and audio
  service state while it runs, and the stop after eight seconds of silence.

The recordings come from `~/Dev/obadh-voice-models/eval/tts200` (`OBADH_VOICE_EVAL`),
the set the other two platforms use. They are not in the repository.

Checked by hand on the same emulator, 28 November 2026:

- With the network off, Download shows "Waiting for a connection" and writes nothing;
  the model is installed six seconds after the network returns.
- The optimized Google Play configuration (`assembleRelease -PplayStore -PdebugSign`,
  R8, no KLIPY key), driven only by touches in a separate app: the microphone key
  starts a dictation, Android's green microphone indicator appears, the model loads
  (0.64 s, so the JNI names survive R8), and silence ends it with the recording
  released. That build shows no GIF or sticker controls.
- Space, Return, backspace and a comma right after or during a dictation: one space,
  a new line, one character deleted, and a comma attached to the last word.
- All eight existing suites pass on the debug build with voice typing in it
  (`test-native-keyboard` 80, `-toolbar` 15, `-appearance` 18, `-layout` 4, `-shift` 4,
  `-touch` 8, `test-touch-accuracy` 15, `test-bangla-glide` 27).

Not exercised on the emulator: cancelling or losing the connection in the middle of
the download. It finishes in a few seconds here; the JVM tests cover both.

**Emulator audio.** Start the emulator with `-no-audio` for `--microphone`. With host
audio on, this AVD hangs and then dies the moment the guest starts recording (most likely macOS
asking for the microphone on behalf of the emulator process, with nobody to answer).
That happened twice while this was written. It also took the installed Obadh package
with it once, because an install was in flight; the app's data survived.

## Open items

Everything below needs a phone.

- The real microphone: level, automatic gain and noise suppression under
  `VOICE_RECOGNITION` on real hardware, and the 8 s silence rule in a noisy room.
- Speed on a phone processor: model load, first-text delay and real-time factor on a
  mid-range and a low-end arm64 phone. Heat and battery over a long dictation.
- Memory pressure: whether a phone with 3 GB or 4 GB of memory keeps the keyboard
  alive while it holds the recognizer.
- Audio focus against real apps: music, a video call, an incoming call mid-dictation,
  a Bluetooth headset microphone.
- Host apps: how WhatsApp, Messenger, Chrome and Google Docs draw a composing region
  several words long, and whether any of them reports selection changes, or restarts
  input after each edit, in a way that ends a dictation early. Both end it by design;
  only the debug `EditText` has been tried.
- The permission dialog as device makers draw it (Samsung, Xiaomi).
- TalkBack, run by hand.
- The model download on a slow or metered connection, and a resume after a real drop.
- A 16 KB-page device loading `libobadh_voice.so`.
- Accuracy is the model's, measured in obadh-ios: about 20% word error on read Indian
  Bangla, 27% on read Bangladeshi Bangla, and weaker on casual speech and English
  loanwords.
