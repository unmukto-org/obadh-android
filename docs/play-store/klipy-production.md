# KLIPY production key

The existing `Obadh-Android` key is in **Testing** mode: 100 requests per hour, which a
public release would exhaust quickly. Production removes the limit. Nothing here has
been submitted; the owner does each step in their own KLIPY partner account.

Sources, read on 2026-11-27: the Partner Panel guide
(<https://klipy.com/blog/klipy-partner-panel>), <https://docs.klipy.com/getting-started.md>,
<https://docs.klipy.com/attribution>, <https://docs.klipy.com/integration-requirements>,
<https://klipy.com/support/api-terms> (updated June 23, 2026),
<https://klipy.com/support/terms-services> and <https://klipy.com/support/privacy-policy>.
The live form is behind the login and may differ from the published guide. KLIPY
publishes no review checklist or turnaround time.

Read again on 2026-11-29: nothing in the requirements below has changed. The attribution
page, the seven integration requirements, the 100 requests per hour testing limit, the
three form fields and the 25 MB recording limit read as described here. The API Terms
and the Privacy Policy still say "Last Updated: Jun 23, 2026"; the Terms of Service say
"Last Updated: Nov 26, 2026", with the same age clause (13, and 16 in the EEA, which
that page defines to include the UK). The two `docs.klipy.com` pages render their text
with scripts; append `.md` to the address to read them plainly.

## What the production request asks for

In the Partner Panel (<https://partner.klipy.com>), on the key's card: **⋯ › Request
Production**. The form has three fields, then **Apply**. The answer arrives by email
and in the panel.

| Field | Suggested answer |
|---|---|
| App Category | The closest option to **Keyboard** (or **Communication / Messaging** if there is no keyboard option; Utilities as a last resort). |
| Estimated Monthly Active Users (MAU) | The owner's own estimate. A first Play release with no install base: **under 10,000**. |
| Screen recording (max 25 MB) | The recording described below. |

At key level there is also an optional **App URL**. Once the Play listing exists, set it
to `https://play.google.com/store/apps/details?id=org.unmukto.obadh`; until then,
`https://github.com/unmukto-org/obadh-android`. If the key's **Advertisements** toggle
is shown, leave it **off**. The app drops any ad entries, and the listing and Data
safety form say there are no ads.

Whether approval keeps the same key string or issues a new one is not documented. If a
new key is issued, store it next to the testing key (for example
`~/.config/obadh/klipy-production-key`, mode 600) and never commit it.

## The screen recording

KLIPY reviews the integration from this video, so it should show every requirement
below. Record on a phone or the emulator with a testing-key build, in a real messaging
app, portrait, about 60 to 90 seconds, under 25 MB:

1. A chat draft with the Obadh keyboard up. Type a few Bangla words.
2. Tap the **GIF** toolbar control. The picker opens on trending, with the
   **Search KLIPY** placeholder and the **Powered by KLIPY** mark visible.
3. Search `bangla`, scroll a little so paging is visible, tap a GIF. It lands in the
   chat draft as an attachment and the typed text is still there.
4. Tap the **sticker** control, search `hello` (or `ভালোবাসা`), send a sticker.
5. Open the clock (recents) toggle to show local recents.
6. Optional: Obadh settings › GIFs & stickers, showing the opt-in switch, the
   **Powered by KLIPY** header and **Clear local recents & thumbnails**.

`adb shell screenrecord --bit-rate 4000000 /sdcard/klipy.mp4` (stop with Ctrl-C, then
`adb pull`) on the emulator stays well under 25 MB for 90 seconds. Keep the file out of
the repository: it contains provider artwork.

**Recorded on 2026-11-29** on the `obadh-api35` emulator with the testing key, in a
QKSMS draft: `~/Dev/obadh-native-research/klipy/obadh-klipy-review.mp4` (1080×2340,
89 s, 10.2 MB), with still frames, the unedited takes and a README beside it. It shows
steps 1 to 6. Things learned making it:

- Start the emulator with `-no-audio` and put the status bar in demo mode
  (`settings put global sysui_demo_allowed 1`, then the `com.android.systemui.demo`
  broadcasts).
- Clear local recents first. With recents present the picker opens on them, not on
  trending.
- Type each search word quickly. The 600 ms debounce otherwise sends a search per
  pause, and a take costs about 15 of the 100 hourly requests as it is.
- `screenrecord` writes a frame only when the screen changes, so a recording that ends
  on a still page loses that page. End on a small scroll.

## Integration requirements, checked against the code

| KLIPY requirement | Status in Obadh |
|---|---|
| "Search KLIPY" as the search placeholder (**required**, attribution page) | Done: `MediaSearchActivity.kt` sets `hint = "Search KLIPY"` for both GIFs and stickers. |
| "Powered by KLIPY" mark where content is shown (optional) | Done: official unmodified marks, light/dark variant chosen by contrast (`docs/third-party/klipy.md`). |
| Visible brand attribution; say the app is independently developed and not a KLIPY product (API Terms §3, §4) | Done: GIFs & stickers settings opens with the official **Powered by KLIPY** mark and "Obadh is independently developed by Unmukto. It is not a KLIPY product."; About › KLIPY repeats the sentence and opens that page. No KLIPY mark in the app name or icon. |
| Show creator/source attribution when supplied (§5) | Done: shown on the item and in long-press details when the response has it. |
| Use media URLs as returned; load media directly from KLIPY; no proxy (integration requirements 1 to 3) | Done: requests go from the device straight to `api.klipy.com`; media only from `static.klipy.com` URLs exactly as returned; redirects off. |
| No caching except search-result thumbnails (§1, requirement 2) | Done: only bounded thumbnails are cached. **Needs written confirmation**, see below. |
| Results in the order and composition returned; KLIPY content in its own section; no mixing with other providers (requirements 4 and 5, §1) | Done for order and mixing: GIFs and stickers are separate KLIPY-only pickers, no other provider. **Note**: the client skips an item if its media fails safety checks (non-KLIPY host, oversize, malformed), and skips ad entries. Requirement 4 reads "Do not independently reorder, insert, remove, suppress, replace, or filter returned results. Any approved filtering must be configured through the KLIPY Partner Panel", so mention it in the request; the note below does. |
| Share trigger on send | Done: `POST /{kind}/share/{slug}` with `customer_id` and `q` (empty for trending and recents), only after the receiving app accepts the item. |
| `customer_id` consistent per user | Done: one random UUID per installation, no Android ID or advertising ID. |
| Content filter | `content_filter=high`, `locale=bd`. Blocked terms can also be set at <https://partner.klipy.com/manage-content>. |
| Report endpoint | Not implemented. KLIPY documents `POST .../report/{slug}` but does not make a report option mandatory. Optional follow-up. |
| Minimum age | KLIPY's Terms of Service exclude users under 13 (16 in the EEA). In Play Console's target audience, do not select any age group under 13. |

### One point to raise with KLIPY in writing

Android keyboards cannot hand a URL to the receiving app; they must give it a content
URI. Obadh downloads the chosen animation from the returned KLIPY URL, holds it in
memory (never on storage) for at most 90 seconds while the receiving app reads it, and
then drops it. The integration requirements say not to "store, mirror, re-host, rewrite,
or retain copies of KLIPY media unless KLIPY has approved a different delivery method in
writing". Suggested note for the request, or an email to developers@klipy.com:

> Obadh is an Android keyboard (org.unmukto.obadh). Android's rich-content API
> (InputConnection.commitContent) requires a keyboard to pass the receiving app a
> content URI rather than a web URL. When a user sends a GIF or sticker, Obadh
> downloads the selected file directly from the static.klipy.com URL in your response,
> keeps it only in memory, grants the receiving app temporary read access, and
> discards it after at most 90 seconds. Nothing is written to storage, re-hosted or
> reused; each send fetches the file again. Only search-result thumbnails are cached
> (at most 64 files, 6 MiB, 7 days). We also skip results whose media fails our safety
> checks, and any ad entries, since monetization is off. Please confirm this delivery
> method is approved for production.

A fuller version of this note, with the same facts laid out for an email, is in
`~/Dev/obadh-native-research/klipy/klipy-delivery-confirmation-note.txt`. Nothing has
been sent.

Keep KLIPY's reply with the project records.

## After approval

1. Build the Play bundle with the production key:
   `./gradlew :app:bundleRelease -PplayStore -PklipyProduction -PklipyKeyFile=$HOME/.config/obadh/klipy-production-key`
   (with `keystore.properties` present so the bundle is signed with the upload key).
2. Install a build from it (`bundletool build-apks` then `install-apks`) and send one
   GIF and one sticker before uploading.
3. Update `docs/stickers.md` and `docs/klipy-evaluation.md`: the key is production.
4. If CI should build Play bundles, add the key as a repository secret
   (`KLIPY_APP_KEY`) and pass `-PklipyProduction` in that job only.
