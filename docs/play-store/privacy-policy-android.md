# Privacy policy: Android section (draft for obadh.unmukto.org/privacy/)

Google Play requires a public privacy policy URL that covers the app. The current
page at <https://obadh.unmukto.org/privacy/> says that Android is planned and that
its details "will be described here before they are released". Before the first
Play release, the owner adds the sections below to `obadh-website/src/copy/privacy/en.ts`
(and `bn.ts`), updates the scope paragraph and the `updated` date, and publishes.
The Play Console field then takes `https://obadh.unmukto.org/privacy/`.

Reviewed against obadh-android `release/play-readiness` (0.2.5, versionCode 7),
Google Play build (`-PplayStore`), and again for voice typing in 0.3.0
(`feature/voice-typing`). Re-check before each release that changes what
the app sends or keeps.

Suggested edit to the scope paragraph:

> This page describes the released apps: Obadh 1.0.1 for iPhone and iPad, Obadh 1.1
> for Mac, and Obadh 0.3.0 for Android. Linux, Windows and ChromeOS are planned;
> their privacy details will be described here before they are released.

---

## On Android, typing stays on the phone; GIF search is the exception you turn on

`id: 'android-networking'`

Transliteration, corrections, next-word suggestions, emoji search and learning run
on the phone, against data that ships inside the app. They work without a
connection, and the keyboard does not send what you type to a server.

The Android app connects to two places, each only when you ask: KLIPY, for GIF and
sticker search, and GitHub, once, to download the speech model for voice typing
(below). First, KLIPY. The first time you open GIFs or stickers, Obadh asks before
enabling it, and you can turn it off again in Settings, under GIFs & stickers. With
it on, the words you type into the GIF or sticker search box, and a note of which
item you sent, go to KLIPY's API with a random identifier created for this
installation. Ordinary typing, the text around the cursor, the app you are typing
into, your clipboard and your learned words are never part of those requests. GIF
and sticker search is not available in password fields or in incognito mode.

KLIPY receives your IP address with each request, as any server does, and handles
it under the [KLIPY privacy policy](https://klipy.com/support/privacy-policy).
Obadh has no server of its own and receives none of this.

Obadh keeps up to 20 recently sent GIFs and 20 recently sent stickers, as references
(not the files), and a small cache of preview thumbnails (at most 64 files and 6 MiB,
removed after 7 days without use). The animations you send are fetched fresh each
time, held in memory only long enough for the receiving app to read them, and never
written to storage. **Clear local recents & thumbnails** under GIFs & stickers
removes both.

## Voice typing on Android listens on the phone and nowhere else

`id: 'android-voice'`

Voice typing turns Bangla speech into text inside the keyboard. The recognizer and
its speech model run on the phone. The audio is not stored, not sent to Obadh, and
not sent to anyone else; there is no server to send it to.

The microphone is open only while you dictate: from the moment you tap the
microphone key until you stop, type, cancel, leave the field, or eight seconds pass
without a voice. Android shows its microphone indicator for exactly that time. During
a dictation the audio is held in memory, and it is erased when the dictation ends.
The words become text in the field you are typing in, like typed words, and are not
kept anywhere else. Voice typing never starts in a password field.

The speech model (about 29 MB) is not part of the app. The first time you use voice
typing, Obadh offers to download it from the project's public files on GitHub
(github.com/unmukto-org/obadh-speech). That download is an ordinary file request:
GitHub receives your IP address, as any server does, and nothing about you or what
you type. Obadh checks the file against a fingerprint built into the app before
using it. You can delete the model under Settings, Voice typing.

Android asks for the microphone permission the first time you use voice typing. If
you never use it, Obadh never asks, and the permission stays off.

The version of Obadh on GitHub can also download an optional swipe-typing library
from GitHub when you ask for it. The Google Play version does not include that
download.

## What the Android keyboard reads while you type

`id: 'android-reading'`

Android gives the active keyboard the keys you press, and lets it read the text
around the cursor to edit the current word and suggest the next one. Obadh uses
them for that, on the phone. Android shows a warning for every keyboard you turn
on, because any keyboard could collect what you type; it is the same warning for
every keyboard and does not mean Obadh does.

Learning, clipboard history and GIF search are off in password fields and when an
app asks for incognito typing.

## Everything it keeps on your Android phone

`id: 'on-android'`

All of this sits in the app's private storage. Android backup is turned off for
Obadh, so none of it is copied to a cloud backup.

- **Learned words and personal suggestions.** In fields where learning is enabled,
  Obadh saves Bangla words you enter and counts how often they follow the previous
  word. It uses this to offer suggestions and remember spellings you choose to keep.
  This information stays on this device. To remove it, open Settings › Privacy ›
  Delete learned words. Turn learning off under Corrections & suggestions.
- **Clipboard history**, if you leave it on: text you copy while Obadh is the
  keyboard, up to a fixed number of items. It skips password fields, incognito
  mode and anything an app marks as sensitive.
- **Text shortcuts** you create, **recent emoji** and the skin tone you chose for each.
- **A keyboard photo**, if you choose one: a resized copy of the picture you
  picked through Android's photo picker. Obadh does not ask for access to your
  photo library.
- **GIF and sticker recents and thumbnails**, as above.
- **The speech model for voice typing**, if you downloaded it. It is the same file
  for everyone and holds nothing about you. No audio and no dictated text is kept.
- **Your settings**, and the stars from the typing lessons.

Obadh also reads Android's personal dictionary, the one other keyboards on the phone
share, to suggest English words you have added there, and can add words to it when
you ask.

## Erase what it has learned on Android

`id: 'android-erase'`

- Settings › Privacy › **Delete learned words** removes learned words and personal
  suggestions. The built-in suggestions stay.
- Settings › Clipboard › **Delete clipboard history** removes saved clipboard items.
- Settings › GIFs & stickers › **Clear local recents & thumbnails** removes media
  recents and the preview cache.
- Uninstalling Obadh removes everything above.

Obadh holds no copy of any of this anywhere else, so there is nothing to request
from the project. Searches already sent to KLIPY are covered by KLIPY's policy.

## Android permissions

`id: 'android-permissions'`

- **Internet** and **network state**: GIF and sticker search, after you turn it on,
  and the one-time speech model download.
- **Microphone**: voice typing, only while you dictate. Asked for the first time you
  use it.
- **Vibrate**: key-press haptics.
- **Read and write the user dictionary**: Android's shared personal dictionary,
  above.
- **Run at startup**: so the keyboard's spell checker and dictionaries are ready
  after a restart.
- **Foreground service** and **wake lock**: declared by the Android Jetpack
  WorkManager library, which Obadh uses for short background clean-up tasks. Obadh
  does not run a foreground service.

There is no location, contacts, camera or photo-library permission,
no advertising identifier and no analytics or crash-reporting SDK.

## Check it yourself (Android)

Add to the existing "Check every line of this yourself" section:

> In `obadh-android` at the released tag, `app/src/main/kotlin/org/unmukto/obadh/media/KlipyClient.kt`
> makes the requests to KLIPY: search, trending, item lookup, media download and the
> share notice. `voice/VoiceModel.kt` makes the only other request from the Google Play
> build, the speech model download, and holds the fingerprints it is checked against.
> `voice/MicrophoneCapture` (in `VoiceCapture.kt`) is the only code that opens the
> microphone, and `voice/VoiceAudioRing.kt` is the only place audio is held. `AndroidManifest.xml`
> in `app/` and `integration/heliboard/` lists the permissions above.
