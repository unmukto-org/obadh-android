# Architecture

Obadh Android has three modules: `:app` owns product settings and the Bangla
adapter; `:keyboard` owns the native editor, layouts, gestures and English runtime;
`:engine` owns the shared Kotlin/JNI bridge through C ABI version 4.
`rust/obadh-jni/Cargo.toml` pins the engine version.
The engine owns transliteration, the generator's corrections,
ranking them with the obadh-lm word model, next words, word emoji, personal learning
and the spelling protection learning implies. Android owns UI, asset installation,
the auto-insert gate, the bar's layout, which events teach the store, and editor
transactions.

The keyboard service runs in `:keyboard`; the Material application runs separately.
One canonical configuration is delivered explicitly to the service. There is no
second Bangla keyboard implementation registered, and no independent settings
catalog for English. Data deletion commands run in the owning process and return
an acknowledgement to the app.

The shared bridge passes UTF-8 buffers and packed records across JNI and checks
the ABI version. It has three handles. `ObadhModel` holds every model file, opened
once from one directory; it is immutable and answers from any thread without a
lock. `ObadhPersonal` is the personal store, with one writer: the keyboard process.
`ObadhSession` answers rank, next words and scores for the committed text before
the cursor, passed long enough for the engine's own 4096-byte window, so the engine
reads what it would read from the whole text; a session and the store it borrows
share one lock. The key-to-Bangla literal needs no model and stays
synchronous. Opening the model, suggestions, learning, session resynchronization
after a cursor move, bilingual emoji search and coalesced store writes run on
workers, and the emoji panel never waits for the model. Composer generations reject
stale suggestion results. Boundary commits use the current correction policy.

Bangla learning is the engine's personal store, saved as the engine exports it
(`obadh-personal.bin`) and cleared against a marker file (`obadh-personal.clear`)
that the settings app raises before it asks the keyboard to clear, so a write in
flight can never bring cleared learning back. English uses the native dictionary. Native clipboard
history uses a private database; root preferences and emoji variant selections use
small key-value stores. Optional swipe download is handled by Android
DownloadManager plus verification WorkManager; no typing data is uploaded.

See [the integration guide](heliboard-integration.md) for the seam map, settings
ownership, field behavior, performance constraints, source preparation and update
workflow. [Autocorrect](autocorrect.md) documents the policy reused by the adapter.
[Text composition](text-composition.md) keeps the reasoning of a removed direct-text
controller as marked reference; the generated native host and owned extension are the runtime.
