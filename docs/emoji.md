# Emoji: suggestions, search, and the data pipeline

The native emoji panel and search use `NativeObadhFeatures` for bilingual results and remembered variants; the panel/view details below (`EmojiPanelView`) are kept as reference. See [the native integration guide](heliboard-integration.md) for current ownership and validation.

Bangla word emoji come from the engine's model set (`bn_emoji.bin`, a part of
the obadh_engine 1.0.0 models). The panel's catalog and Bangla search index are the
iOS artifacts **byte for byte**, pinned to an obadh-ios commit with their SHA-256
in `scripts/fetch-models.py`, and Android ports only their readers. The generation
pipeline and ranking rationale of those two are documented in
[obadh-ios/docs/emoji.md](../../obadh-ios/docs/emoji.md).

## Artifacts

| File | Format | Used for |
|---|---|---|
| `engine/bn_emoji.bin` (~100 KB) | The engine's word emoji index, words and phrases | Inline Bangla suggestions (`obadh_model_word_emoji`) |
| `emoji/emoji.bin` (~1 MB) | `OBEMOJI1`, items + token postings | The panel catalog and English search |
| `emoji/emoji-bn-search.bin` (~130 KB) | `OBEMOJIBN1`, token → ≤16 ranked emoji | Bangla search |

The engine reads its index through the model handle. The other two are read in
pure Kotlin (`emoji/`), memory-mapped from the models directory the installer
populates, and load on their own: the panel never waits for the engine.

## Inline suggestions

When a Bangla word is being composed, up to three emoji appear in the ribbon's
third slot (the top two text candidates always survive). The engine looks them up
for the words that end the committed text plus the open word, so a phrase can
match as well as a word: শুভ জন্মদিন finds 🎂 as a phrase, জন্মদিন alone finds it
as a word. A match never reaches across a line break or a sentence mark.

What a tap does depends on what matched (`WordEmojiPolicy`):

- **A word's emoji replaces the open word**, because the typed word was the emoji's
  query; nothing is learned.
- **A phrase's emoji follows the phrase.** The open word commits as typed and is
  learned once like any typed word, then a space and the emoji:
  শুভ জন্মদিন + 🎂 gives "শুভ জন্মদিন 🎂".
- **After a commit**, the emoji for the words before the caret stay on the ribbon
  after the next words until the next letter, so the space does not snatch away
  the suggestion the user was reaching for; a pick goes in at the caret.

The remembered skin tone is applied from a key-value lookup; the catalog is not
loaded for this.

## The panel

The emoji key opens a custom-drawn panel (`EmojiPanelView`): a horizontally
flinging four-row grid of sections with recents first, a category bar that tracks
the scroll position, ⌫ with the native-like repeat curve, and a search button.
Long-pressing an emoji that has skin-tone variants opens a popup; dragging picks
a tone, which is remembered per emoji and used everywhere (grid, search, ribbon).

- **Lazy catalog.** The ~1 MB catalog is decoded on the worker thread the first
  time the panel opens and cached. The typing path never touches it.
- **Device font.** Android versions lag Unicode, so every emoji is filtered with
  `Paint.hasGlyph`; one the device cannot draw would render as a box.
- **Cell size** scales with the grid's row height, so four rows fit the short
  panel of a phone in landscape.
- **Recents** are pure most-recently-used order, one screenful. A time-decayed
  use count (half-life two weeks) decides only what *leaves* a full list, so a
  weekly favourite survives a burst of one-off novelty (`EmojiRecentStore`).

## Search

The search button turns the panel into a field and one row of results, with the
letter keyboard beneath it. English search is the catalog's token index with
exact, prefix, substring and edit-distance matching and phrase boosts. Every
term of a multi-word query must match, skin-tone variants are hidden unless the
query mentions skin or tone, and results cap at 40.

Bangla search types Roman and transliterates it into the field with the engine
(`tq`/`qq` included), then searches `emoji-bn-search.bin`: exact and prefix, AND
of terms, with a grapheme edit-distance fuzzy fallback against the closed keyword
vocabulary. That index loads only when Bangla search is first used. The in-bar
`EN`/`বাং` chip toggles the language for the session, and Settings › Search
Language sets which one search opens in.

## Verification

`EngineIntegrationTest` checks the engine's word emoji on the real model: a word
and a phrase resolve with their word counts, trailing space still matches, a
sentence mark stops the match, and no answer has more than three emoji or a
skin-tone variant. `CoreLogicTest` covers the tap rule. `EmojiStoresTest` runs
against the real panel artifacts: the catalog loads and searches, skin tones
group behind the base emoji, Bangla search covers exact, prefix, miss and fuzzy,
and recents evict by decayed score. The emulator suite taps a word's emoji, a
phrase's emoji and an emoji after a commit. The panel, search mode and gestures are
checked by hand on a device.
