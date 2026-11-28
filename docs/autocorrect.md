# Autocorrect, auto-insert, and learning

The active native suggestion adapter reuses this policy through `NativeObadhFeatures`. Its typed slot is first, automatic correction is centered, and literal spellings remain explicitly selectable. See [the native integration guide](heliboard-integration.md) for current ownership and validation.

The [engine](https://github.com/nsssayom/obadh_engine) supplies *signals*; this
client owns *policy*. That split is deliberate and shared with iOS: a
data-dependent policy the engine's CI cannot test (it runs without the data
artifacts) should not live in the engine. The engine ships provenance
(`suggest_detailed`: per-candidate channel, costs, frequency, plus
`word_frequency` as the baseline signal) and states plainly that whether to
silently apply a correction "is a client decision." The full rationale is in
[obadh-ios/docs/autocorrect.md](../../obadh-ios/docs/autocorrect.md); this
document records what the Android port does and where it differs.

## The suggestion flow

The inline composition remains the deterministic transliteration. One background
`detailedCorrections` query on the worker executor supplies both ribbon
candidates and their provenance; stale generations are discarded when the result
returns to the main thread.

**Exact English loanwords are the exception to literal-first behavior.** The
engine matches them case-insensitively (source 9, Roman repair cost 0). The
highest-ranked exact match leads the ribbon and commits on Space, Return or
punctuation, even with Auto-Insert Corrections off. The literal is the quoted,
tappable second entry. Exact matches bypass typo costs, frequency thresholds and
learned-spelling protection; explicitly tapping the literal still commits that
spelling. Fuzzy loanwords never receive this exception.

Other input retains literal-first ordering, quoting non-dictionary literals.
Keeping a spelling (tapping the quoted literal) protects it from ordinary
auto-insertion. If a delimiter arrives before the background result, the
composer resolves the token once at commit so loanword acceptance does not
depend on typing speed.

## The auto-insert gate

Ordinary correction is on by default (Settings › Correction › Bangla
Auto-correction); a stored choice is kept. After the exact-loanword policy above,
when enabled, space commits the top correction instead of the literal only when
the gate passes (`AutoInsertGate`).

**The learned channel (source 12).** Engine 0.10 (C ABI v3) adds a learned
roman-to-Bangla model, `translit.bin` (3.6 MB), loaded after the autocorrect
handle opens; a missing file leaves the rule-based channels only. Its candidates
rank first and carry a calibrated confidence in thousandths (each detailed record
gains a trailing `u16`, 0xFFFF = none). A source 12 candidate fires at confidence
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
5. **Not user-protected** (a previously kept spelling). This applies to source 12
   too.

**Undo with backspace.** Backspace right after a commit that changed the typed
word (a correction or an exact loanword) puts back what was typed, as native
keyboards do. This reuses the foundation's revert-autocorrect path
(`InputLogic.revertCommit`, a phantom space remains); the checked seam then calls
`ObadhExtension.reverted`, which keeps the restored Bangla spelling from ordinary
auto-insert from then on, unless learning is off or incognito. Exact loanwords
still bypass protection, as above.

The constants are identical to iOS and are calibrated against the real
artifacts. `AutoInsertGate` is unit-tested for the structural rules (unknown and
completion channels never fire, protected words never fire, the frequency floor,
the 50× ratio on the `manus` case, the v3 record layout and the source 12
confidence rule). The emulator suite (`scripts/test-native-keyboard.py`) pins the
three model fingerprints to the iOS values and runs the iOS real-data cases
against the installed engine: `valo`, `plz`, `jonno`, `bondu`, `banhla` and `manus`
are corrected by source 12; `amar`, `tumi`, `kemon`, `bangla`, `korchi` and `ami`
are never overridden; deliberate spellings never reach source 12. CI does not run
them yet; see [KNOWN-ISSUES.md](../KNOWN-ISSUES.md#ki-005).

## Next-word suggestions and personal learning

After a word commits, the ribbon offers next-word candidates from the bundled
n-gram model merged with a personal overlay of learned words. Learning is
engine-side and bounded. The client persists the exported snapshot in
`filesDir/personal-autosuggest.bin` and the engine validates its fingerprint on
import, so a snapshot from an unrelated artifact is dropped, never merged. Engine
0.10's V4 n-gram (32.6 MB, fingerprint 10748285845343771082) extends the previous
vocabulary and lists it as a legacy prefix, so snapshots saved before the update
still import and the next export carries the new fingerprint. Kept spellings are stored by `LearnedWordStore` (bounded, local).

The settings screen's **Privacy › Clear Learned Words** removes the snapshot and
the kept words. A running keyboard process may still hold the in-memory overlay
until it restarts; the iOS app behaves the same way.
