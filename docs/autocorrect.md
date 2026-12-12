# Autocorrect, auto-insert, and learning

The native suggestion adapter applies this policy through `NativeObadhFeatures`. Its typed slot is first, automatic correction is centered, and literal spellings remain explicitly selectable. See [the native integration guide](heliboard-integration.md) for current ownership and validation.

The [engine](https://github.com/nsssayom/obadh_engine) supplies *signals*; this
client owns *policy*. That split is deliberate and shared with iOS: a
data-dependent policy the engine's CI cannot test (it runs without the data
artifacts) should not live in the engine. The engine ships provenance
(`obadh_model_detailed` and the gate section of `obadh_session_rank`: per-candidate
channel, costs, frequency and confidence, plus `obadh_model_frequency` as the
baseline signal) and states plainly that whether to silently apply a correction
"is a client decision." The full rationale is in
[obadh-ios/docs/autocorrect.md](../../obadh-ios/docs/autocorrect.md); this
document records what the Android port does and where it differs.

## The suggestion flow

The inline composition is the deterministic transliteration of the keys
(`obadh_transliterate_keys`). Past the engine's key bound (64 letters or 256 bytes)
the word takes its literal from `obadh_transliterate` after the same key preparation,
with no rank, correction or emoji, so a long word is never lost. One background `obadh_session_rank` query on the
worker, for the committed text before the open word and the keys, supplies both
lists the bar needs: the candidates in the learned order (obadh-lm and the ranker
reorder the generator's candidates for this context), and the generator's own list
with its provenance (the gate section). The bar shows the typed literal first, then
the learned order, six words in all; the correction space would commit sits beside
the literal, in the center. Stale generations are discarded when the result returns
to the main thread. The last 32 answers are cached by context and keys, so the
commit-time query below usually costs nothing.

**Exact English loanwords are the exception to literal-first behavior.** The
engine matches them case-insensitively (source 9, Roman repair cost 0). The
highest-ranked exact match leads the ribbon and commits on Space, Return or
punctuation, even with Auto-Insert Corrections off. The literal is the quoted,
tappable second entry. Exact matches bypass typo costs, frequency thresholds and
learned-spelling protection; explicitly tapping the literal still commits that
spelling. Fuzzy loanwords never receive this exception. Once the bar shows the
engine's answer for the open word, an exact loanword the bar does not show is not
applied; a commit that comes before the answer has no bar to check against, so the
loanword applies there and takes the place beside the literal.

Other input keeps literal-first ordering, quoting non-dictionary literals.
Keeping a spelling (tapping the quoted literal) teaches the personal store an
explicit keep, and the engine then protects it from ordinary auto-insertion. If a
delimiter arrives before the background result, the composer runs the same query
once at commit, synchronously, so neither loanword acceptance nor the gate depends
on typing speed. (iOS commits the literal there unless the word is an exact
loanword. Android runs the full gate, which costs one rank call when the cache
misses; rank's cost is in [testing.md](testing.md#engine-latency).)

## The auto-insert gate

Ordinary correction is on by default (Settings › Correction › Bangla
Auto-correction); a stored choice is kept. After the exact-loanword policy above,
when enabled, space commits the top correction instead of the literal only when
the gate passes (`AutoInsertGate`). The gate reads the generator's own order, never
the learned order the bar shows, so ranking can change what the bar offers but not
what space commits; the chosen correction must still be one of the six offered.
Space commits only the entry beside the literal, and only when it is the gate's
choice.

**The learned channel (source 12).** The learned roman-to-Bangla model
(`translit.bin`, 3.6 MB) is one part of the model set; without it the rule-based
channels answer alone. Its candidates rank first in the generator's order and carry
a calibrated confidence in thousandths (0xFFFF = none). A source 12 candidate fires at confidence
**900** or more, regardless of edit cost. Between **500** and 900 it fires only
through the rare-baseline ratio rule below (hurdles 3 and 4), which keeps
`bondu`→বন্ধু (891) firing. On the engine's open benchmark 900 fixes 37 to 42% of
casually typed words for 0.4% wrong changes; 950 would miss ভালো (944).
Deliberate Obadh spellings (a capital after the first letter, digits, symbols such
as `TrYak`, `kSh`, `praNer`, `12`) never reach the channel.

Every other channel passes only when **every** hurdle passes:

1. **Confident channel.** The candidate must come from a typo-shaped channel:
   edit-distance, diacritic edit, orthographic vowel-length, consonant confusion,
   roman-repair-exact, or loanword-exact. Completion and fuzzy channels never
   fire; *unknown channel codes never fire* (the codes are frozen and
   append-only).
2. **Per-channel cost ceiling.** Costs are channel-specific weighted distances,
   not grapheme counts: মানুস→মানুষ reports edit cost 3 through
   consonant-confusion for a single swap. Ceilings: confusion ≤ 3, everything
   else ≤ 1, roman repair ≤ 1.
3. **Frequency floor** (40): the correction must be a common-enough real word.
4. **Baseline rule.** The typed literal must be a non-word, *or* a rare lexicon
   word that the correction out-frequencies **50×**. The ratio is what fixes
   `manus`→মানুষ and `bondu`→বন্ধু, whose typed forms are themselves lexicon
   entries.
5. **Not protected** by the personal store (`obadh_personal_is_protected`: a
   spelling kept explicitly, or one restored by undo), neither the typed literal
   nor the correction. This applies to source 12 too.

**Undo with backspace.** Backspace right after a commit that changed the typed
word (a correction or an exact loanword) puts back what was typed, as native
keyboards do. This reuses the foundation's revert-autocorrect path
(`InputLogic.revertCommit`, a phantom space remains); the checked seam then calls
`ObadhExtension.reverted`. The personal store unlearns the substitution once, by the
receipt its learning returned, and learns the restored literal as an undo, which
keeps that spelling from ordinary auto-insert from then on, unless learning is off
or incognito. Exact loanwords still bypass protection, as above.

The constants are identical to iOS and are calibrated against the real
artifacts. `AutoInsertGate` is unit-tested for the structural rules (unknown and
completion channels never fire, protected words never fire, the frequency floor,
the 50× ratio on the `manus` case and the source 12 confidence rule), and on the
real engine for the gate section matching `obadh_model_detailed`. The emulator
suite (`scripts/test-native-keyboard.py`) pins the model set's fingerprint and runs
the iOS real-data cases against the installed engine: `valo`, `plz`, `jonno`, `bondu`, `banhla` and `manus`
are corrected by source 12; `amar`, `tumi`, `kemon`, `bangla`, `korchi` and `ami`
are never overridden; deliberate spellings never reach source 12. CI does not run
them yet; see [KNOWN-ISSUES.md](../KNOWN-ISSUES.md#ki-005).

## Next-word suggestions and personal learning

After a word commits, or when the cursor moves clear of a word, the bar offers up
to six next words from `obadh_session_suggest` for the committed text before the
cursor: obadh-lm's predictions, with words the personal store has seen in that
context first. With learning off or in incognito, a session without the store
answers, for the bar's corrections as for next words. A field that opens with the cursor clear of a word shows the foundation's
neutral strip (toolbar or clipboard suggestion) until typing or a cursor move.

Each Bangla commit teaches the store one event, with the text before the word:

| Commit | Event |
|---|---|
| Space or punctuation keeps the typed literal | typed (0) |
| Space or punctuation commits the gate's correction or an exact loanword | auto kept (1) |
| A glide word | auto kept (1) |
| A tapped candidate other than the literal, or a tapped next word | tapped (2) |
| A tapped quoted literal | explicit keep (3) |
| Backspace undoes a substitution | unlearn the substitution's receipt, then undo (4) on the literal |

A word reopened by the cursor learns only when a tap changes it; a mid-word
fragment edit and non-Bangla text never learn. The store is written at most once a
second (a write is scheduled one second after the first learning event that finds
none pending), atomically to `filesDir/obadh-personal.bin` in the engine's export
format. A write still waiting goes at once when the keyboard process may end: when
installing swipe typing restarts it, and when the keyboard service is destroyed. The
store imports once per process, so nothing learned is replaced by what is on disk. An
export that is not a store (the bridge returns nothing when the engine call fails) is
logged and never written, so the saved learning stays. A store that
does not import is kept apart (`obadh-personal.bin.unreadable-<marker>-<time>`)
until the next clear. Learning saved by earlier versions in other formats, with
the backup and unfinished write its AtomicFile may have left, is deleted on start.

Settings › Privacy › **Delete learned words** raises a marker
(`filesDir/obadh-personal.clear`, a generation number), off the main thread, before
it asks the keyboard process to clear; a marker the disk refuses, or one that exists
but does not read, fails the deletion with the settings app's retry message (it is
never taken for 0, which would let cleared learning import again). The keyboard clears
the store at the marker's generation and deletes the file, the copies kept apart and
any unfinished write, and reports the deletion done only when none of them is left.
It checks the marker before every write, and writes nothing while the marker does not
read; an earlier snapshot imports as an empty store at that generation. So learning
that was cleared never comes back, even when the keyboard was not running at the
time. Its next start then deletes the copies kept apart under an earlier marker. A
keyboard that starts while the marker does not read imports nothing and learns
nothing until it does.
