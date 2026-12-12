# Google Play release readiness

State on 2026-11-27, branch `release/play-readiness`, version 0.2.5 (versionCode 7).
Obadh has never been on Google Play, so it is a **new app** there. Everything in this
folder can be done without the owner's accounts except the steps marked **Owner**.

| File | What it is |
|---|---|
| [listing.md](listing.md) | App name, short and full description |
| [privacy-policy-android.md](privacy-policy-android.md) | Android section to add to obadh.unmukto.org/privacy before release |
| [klipy-production.md](klipy-production.md) | KLIPY production key: the form, the recording, requirement check |
| `images/` | Icon, feature graphic, phone and tablet screenshots |

## Requirements and where the app stands

Read from Google's pages on 2026-11-27.

| Requirement | Source | Status |
|---|---|---|
| New apps and updates target **API 36** since 31 Aug 2026; extensions ended 1 Nov 2026 | [Target API requirements](https://developer.android.com/google/play/requirements/target-sdk) | **Done**: `targetSdk = 36`. compileSdk stays 37. |
| Native code supports **16 KB pages**: every ELF LOAD segment aligned to 16 KB, uncompressed `.so` zip-aligned to 16 KB | [Page sizes](https://developer.android.com/guide/practices/page-sizes), [Play technical quality](https://support.google.com/googleplay/android-developer/answer/17492799) | **Done, static**: bundle config `PAGE_ALIGNMENT_16K`; `zipalign -c -P 16` and `scripts/check-apk-native.py` pass on the arm64 splits bundletool generates. Not run on a 16 KB kernel (see Testing). |
| New apps publish an **Android App Bundle** | [App bundles](https://developer.android.com/guide/app-bundle) | **Done**: `./gradlew :app:bundleRelease -PplayStore` (about 36 MB). |
| **Play App Signing** is mandatory for new apps | [App signing](https://developer.android.com/studio/publish/app-signing) | **Owner** decision, below. |
| No downloading executable code from outside Play | [Device and Network Abuse](https://support.google.com/googleplay/android-developer/answer/9888379) | **Done**: Play builds leave out the swipe-library download. |
| Privacy policy: public, non-geofenced, not a PDF, linked in Play Console **and** in the app | [User Data](https://support.google.com/googleplay/android-developer/answer/10144311) | In-app link **done**. The page itself does not cover Android yet: **Owner** publishes the draft. |
| Data safety form | [Data safety](https://support.google.com/googleplay/android-developer/answer/10787469) | Answers below. **Owner** enters them. |
| Personal accounts created after 13 Nov 2023: closed test with **12 testers for 14 days** before production | [Testing requirements](https://support.google.com/googleplay/android-developer/answer/14151465) | **Owner**, if the account is personal. |
| Foreground service type declaration | [FGS policy](https://support.google.com/googleplay/android-developer/answer/13392821) | Not needed: no `FOREGROUND_SERVICE_*` type permission and no foreground service is started. The plain `FOREGROUND_SERVICE` permission comes from WorkManager's manifest. |
| Sensitive permissions (photos, `QUERY_ALL_PACKAGES`, `REQUEST_INSTALL_PACKAGES`, accessibility) | Developer Program Policy | None requested. Keyboard photos use the system photo picker. |
| `RECORD_AUDIO` (from 0.3.0, voice typing) | [Permissions and APIs that access sensitive information](https://support.google.com/googleplay/android-developer/answer/9888170), [User Data](https://support.google.com/googleplay/android-developer/answer/10144311) | A runtime permission, not one of the restricted ones with a declaration form. It must be requested in context, be necessary for a feature the listing describes, and be covered by the privacy policy. **Done in the app** (asked on the first microphone press; listing and policy drafts updated). **Owner** publishes the policy section and answers Data safety as below. Re-read both pages before submitting. |
| Listing assets: icon 512×512 32-bit PNG; feature graphic 1024×500 without alpha; 2 to 8 phone screenshots, 9:16, long side at most 2.3× the short side | [Preview assets](https://support.google.com/googleplay/android-developer/answer/9866151) | Produced in `images/`. |

## Policy: the swipe library

The GitHub build can download Google's swipe-typing library
(`libjni_latinimegoogle.so`) from a pinned GitHub URL. Google Play's Device and Network
Abuse policy says an app "may not download executable code (such as dex, JAR, .so files)
from a source other than Google Play", so the Play build must not offer it.

`-PplayStore` sets `DOWNLOADED_SWIPE_LIBRARY = false` in the keyboard module. That
turns off `ObadhSwipeCompatibility`, the one gate that offers, downloads and loads the
library (it already handled 16 KB devices the same way), hides the Swipe typing row and
the onboarding section, and renames the Glide typing screen to Gestures. Space-bar,
cursor and delete gestures stay. Bangla and English glide typing are therefore GitHub
only, and the listing does not mention them. `SettingsSearchTest` checks that the app
and keyboard modules agree on the flag.

Gradle refuses a release bundle without `-PplayStore`, and refuses `-PplayStore`
together with the KLIPY testing key.

## Building the Play bundle

```sh
source scripts/dev-env.sh
./scripts/bootstrap.sh && python3 scripts/prepare-heliboard.py
./gradlew :app:testDebugUnitTest :keyboard:testDebugUnitTest
./gradlew :app:bundleRelease -PplayStore -PklipyProduction -PklipyKeyFile="$HOME/.config/obadh/klipy-production-key"
# app/build/outputs/bundle/release/app-release.aab
```

Without a KLIPY key the bundle builds with GIFs and stickers hidden, which is a valid
release if production approval has not arrived. With `keystore.properties` present the
bundle is signed with that key, which Play treats as the **upload key**.

Check before uploading:

```sh
bundletool dump config --bundle app/build/outputs/bundle/release/app-release.aab | grep -A2 uncompressNativeLibraries
bundletool build-apks --bundle app/build/outputs/bundle/release/app-release.aab --output /tmp/obadh.apks
unzip -o /tmp/obadh.apks -d /tmp/obadh-apks
zipalign -c -P 16 -v 4 /tmp/obadh-apks/splits/base-arm64_v8a.apk
python3 scripts/check-apk-native.py /tmp/obadh-apks/splits/base-arm64_v8a.apk
```

## Signing: what exists and the owner's choice

What exists: the release key is a 4096-bit RSA PKCS12 keystore, alias `obadh`. CI reads
it from the repository secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`; GitHub releases since 0.1.0 are signed
with it. There is **no** `keystore.properties` or `.jks` in this checkout and none was
created. The owner's offline backup of the `.jks` is the only readable copy.

Play App Signing has two options. Decide before the first upload; it cannot be changed
later for that key.

1. **Google generates the app signing key** (the default). Upload with the existing
   `obadh` key as the upload key. Simple, but Play installs carry Google's signature,
   so a GitHub APK and a Play install cannot update each other: users switching must
   uninstall, which deletes their settings and learned words.
2. **Use the existing `obadh` key as the app signing key.** In Play Console choose
   *Use a different key* › *Export and upload a key from Java keystore*, run Google's
   PEPK tool on the backed-up `.jks`, and upload the encrypted output. Then create a
   **new** upload key (`keytool -genkeypair -alias upload ...`) and register its
   certificate. Play and GitHub builds then share a signature and update each other.

Option 2 keeps one identity across both channels and is the better fit for an app
that already ships on GitHub. It also means Google holds a copy of that key.

## Data safety answers (Play Console › App content › Data safety)

These describe the Play build with KLIPY enabled. If the first release ships without a
KLIPY key, the answer to the first question is **No**.

- **Does your app collect or share any of the required user data types?** Yes.
- **Is all of the user data collected by your app encrypted in transit?** Yes (HTTPS only).
- **Do you provide a way for users to request that their data is deleted?** No. Obadh
  has no server and holds no user data; local data is deleted in the app or by
  uninstalling. (KLIPY's own deletion process is in its privacy policy.)

| Data type | Collected | Shared | Optional | Ephemeral | Purpose |
|---|---|---|---|---|---|
| App activity › **In-app search history** (GIF and sticker search terms) | Yes | No | Yes | No | App functionality |
| App activity › **App interactions** (which GIF or sticker was sent) | Yes | No | Yes | No | App functionality |
| Device or other IDs (random per-installation identifier sent to KLIPY) | Yes | No | Yes | No | App functionality |

Why "Shared: No": the requests go to KLIPY only when the user searches or sends in the
GIF and sticker pickers, which Play exempts as a transfer "based on a specific
user-initiated action" that the user expects, and KLIPY serves the content on Obadh's
behalf. It is still declared as collected, because it leaves the device.

Not declared, because it never leaves the device: typed text, learned words, clipboard
history, text shortcuts, the keyboard photo, emoji recents and settings. There is no
location, contacts, financial, health, photo or file collection, no crash logs or
diagnostics, and no advertising ID.

**Voice typing (from 0.3.0).** The app has the microphone permission, so Play Console
will ask about audio. Answer that **Audio › Voice or sound recordings** is **not
collected and not shared**: Google's Data safety guidance counts data as collected
only when it is transmitted off the device, and says data processed only on the device
need not be declared. Obadh recognizes speech on the phone, keeps the audio in memory
for the length of a dictation and sends it nowhere ([voice-typing.md](../voice-typing.md)).
The one request voice typing makes is the speech model download from GitHub, which
carries no user data. If Obadh ever sends audio anywhere, this answer changes.

Downloading the model is within the Device and Network Abuse policy quoted below: it is
data for the recognizer, which itself ships inside the bundle, not executable code.

## Other App content declarations

| Section | Answer |
|---|---|
| Privacy policy | `https://obadh.unmukto.org/privacy/` (after the Android section is published) |
| App access | All functionality is available without special access. Add instructions anyway: "Settings › System › Keyboard › On-screen keyboard › Obadh: turn on, then choose it from the keyboard picker. The app's first screen walks through it." |
| Ads | No, the app does not contain ads. |
| Content rating (IARC) | Category: Utility, Productivity, Communication or Other. No violence, sexual content, profanity, drugs, gambling or user-to-user communication inside the app. The app can show third-party GIFs from a search service, filtered at KLIPY's "high" setting; answer the "unrestricted internet / third-party content" style question accordingly. Expected rating: Everyone or Teen depending on that answer. |
| Target audience | 13 and over (13–15, 16–17, 18+). KLIPY's terms exclude children under 13. Not designed for children. |
| News app | No |
| Government app | No |
| Financial features | None |
| Health | None |
| Data safety | Above |

Store settings: category **Tools** (where Gboard and other keyboards sit), contact email
(Owner), website `https://obadh.unmukto.org`.

## Owner checklist, in order

For 0.3.0 with voice typing, three additions to the steps below: publish the voice
typing section of the privacy policy (step 1), use the listing text that mentions it
(step 6), and give the Data safety answer for audio above (step 8). No asset pack and
no permission declaration form are needed for the design that is built. If an
install-time asset pack is wanted instead of the download, see
[voice-typing.md](../voice-typing.md#2-model-delivery-a-verified-download-the-same-in-both-builds).

1. **Website**: add the Android sections from `privacy-policy-android.md` to
   `obadh-website/src/copy/privacy/en.ts` (and `bn.ts`), update the scope line and
   `updated` date, deploy, and check `https://obadh.unmukto.org/privacy/` loads.
2. **KLIPY**: request production for the key (see `klipy-production.md`), with the
   screen recording and the delivery-method note. Wait for approval. The first Play
   release can ship without a key if needed; GIFs and stickers then stay hidden.
3. **Play Console account** (<https://play.google.com/console>): confirm the account
   type, identity verification and the developer name, and that `org.unmukto.obadh` is
   not registered elsewhere.
4. **Create app**: Home › *Create app*. Name `Obadh: Bangla Keyboard`, default language
   English (United States), App, Free. Accept the declarations.
5. **App signing**: choose option 1 or 2 above when Play asks during the first release
   (Test and release › Setup › App signing).
6. **Main store listing**: Grow users › Store presence › Main store listing. Paste from
   `listing.md`; upload `images/icon-512.png`, `images/feature-graphic.png`, the phone
   screenshots and, optionally, the tablet ones.
7. **Store settings**: category Tools, contact details.
8. **App content**: Policy and programs › App content. Work through every section with
   the answers above.
9. **Build** the signed bundle (Building the Play bundle, above) with
   `keystore.properties` pointing at the upload key, and verify it.
10. **Testing**: Test and release › Testing › Closed testing (or Internal testing
    first). Create a track, add testers (12 or more for 14 continuous days if the
    account is personal and was created after 13 Nov 2023), upload the `.aab`, write
    release notes, roll out.
11. **Production**: after the testing requirement is met, Dashboard › *Apply for
    production*, answer the questionnaire, then Test and release › Production ›
    *Create new release* with the same bundle.
12. **Pre-launch report**: read it after each upload (Test and release › Testing ›
    Pre-launch report) for crashes, accessibility and 16 KB warnings on real devices.

## Testing done on 2026-11-27

All on the `obadh-api35` emulator (Android 15, arm64), app targeting API 36.

- Unit tests: 76 pass (`:app` 64, `:keyboard` 12), in both default and `-PplayStore`
  configurations.
- Debug build, existing emulator suites:
  - `test-native-keyboard.py`: 62 pass (Bangla composition, next word, loanwords,
    corrections, personal learning, incognito, shortcuts, emoji search, punctuation,
    return actions, language switching). On a reused emulator run
    `adb shell pm clear org.unmukto.obadh` first; a protected spelling left by an
    earlier run makes the calibrated `manus` check fail.
  - `test-native-touch.py`: 8 pass, after pointing its picker step at the globe key.
    Its glide step needs the optional decoder installed through the app first.
  - `test-native-appearance.py`: 18 pass, after updating it for the renamed themes.
  - `test-native-toolbar.py`, `test-native-shift.py`, `test-native-layout.py`: pass.
  - `test-native-media.py` with the KLIPY testing key: 9 pass (GIF and WebP delivery,
    scoped URI grants, recents, rotation, password and incognito guards).
- Play release build (`-PplayStore -PdebugSign`, R8, no KLIPY key) driven only by
  touches in AOSP Messaging: Bangla composition, the correction strip (মানুস offers
  মানুষ), next-word suggestions, the ❤️ suggestion for ভালোবাসি, the emoji panel,
  Bangla digits and ৳ on the symbols page, light and dark system themes, rotation
  with a word in progress, and recovery after killing the `:keyboard` process (it
  restarts, stays selected and keeps typing). The Swipe typing row and onboarding
  section are absent and the screen reads Gestures.

Not verified here: a 16 KB page-size kernel, and Android 16 or later itself. The API
36.1 (`google_apis`, `google_apis_ps16k`) and API 37 system images do not start on this
Mac (macOS 27, emulator 37.2.12): the emulator reports that HVF is unavailable for
them, even with no other emulator running, and falls back to a software CPU that never
finishes booting. The API 35 image runs normally. Play's pre-launch report (real devices, including
Android 16) and a Pixel 8 or later with the 16 KB developer option are the remaining
ways to check. The app does not override `onBackPressed` or opt out of edge-to-edge,
so the API 36 back and edge-to-edge changes should not affect it, but that is an
inference until it runs on Android 16.

## When the new engine lands

The engine bump procedure is in [build-and-release.md](../build-and-release.md#engine-version-bumps).
For Play specifically:

- The `rust/obadh-jni/Cargo.toml` pin (the models follow the crate's `models.lock`
  through `scripts/fetch-models.py`) and the derived Bangla glide asset
  (`app/src/main/assets/ObadhGesture`, checked by `scripts/check-bangla-gesture.py`)
  move together.
- `scripts/test-native-keyboard.py` and `EngineIntegrationTest` assert C ABI **4**
  and pin the model set's fingerprint; update them if the ABI or a model changes.
- Bump `versionCode` (Play rejects a reused one) and `versionName`. Installed apps
  copy the models again after every install or update.
- Rebuild the bundle and repeat the 16 KB checks above; `build-rust-android.sh` already
  passes the 16 KB linker flags.
- If the engine starts sending anything off the device, the Data safety answers and
  the privacy page change before release.
- Update the "Reviewed against" line in `privacy-policy-android.md` and the website.
- The Play build still ships the Bangla glide asset even though glide is off there.
  It could be left out of Play builds to save space.
