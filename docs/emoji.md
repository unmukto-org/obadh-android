# Emoji: suggestions, search, and the data pipeline

The native emoji panel and search use `NativeObadhFeatures` for bilingual results and remembered variants. See [the native integration guide](heliboard-integration.md) for ownership and validation.

Bangla word emoji come from the engine's model set (`bn_emoji.bin`, a part of
the model set pinned by the engine). The panel's catalog and Bangla search index are the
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

The emoji key opens the native host's panel: its grid, categories, recents and
backspace are the host's own. Obadh adds skin tones from the catalog. Long-pressing
an emoji lists its variants (`emojiVariants`), and the tone picked is remembered per
emoji (`EmojiVariantPreferenceStore`) and shown wherever the emoji appears: the
grid, search and the bar (`preferredEmoji`).

Recents and clipboard pins saved by Obadh 0.1 are merged into the host's lists once,
on the first start (`NativeDataMigration`).

## Search

Emoji search, in the panel's search field and inline in the bar, asks Obadh first
(`emojiSearch`) and takes up to 32 results:

- **Bangla script** searches `emoji-bn-search.bin`: exact and prefix, AND of terms,
  with a grapheme edit-distance fuzzy fallback against the closed keyword vocabulary.
- **Anything else** searches the catalog's English token index: exact, prefix,
  substring and edit-distance matching with phrase boosts. Every term of a
  multi-word query must match, and skin-tone variants are hidden unless the query
  mentions skin or tone.
- **Roman Bangla.** A Roman query with no English match is transliterated word by
  word (`ObadhKeys.literal`) and searched in the Bangla index, so no language switch
  is needed.

The host's own emoji dictionaries add their results after Obadh's in the panel's
search, and answer inline search only when Obadh finds nothing. Settings › Search
Language sets the search field's input language. Tap a result to insert it.
**Done** closes the search and returns to the draft.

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
