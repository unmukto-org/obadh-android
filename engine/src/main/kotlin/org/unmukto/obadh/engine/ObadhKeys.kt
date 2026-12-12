package org.unmukto.obadh.engine

/** Calls that need no model, so they work before one is open. Thread-safe. */
object ObadhKeys {
    /** The engine's bound on the keys of the word being typed (`obadh.h`). */
    const val MAX_SCALARS = 64
    const val MAX_BYTES = 256

    /** Keys the engine ranks and suggests for; a longer word gets only its literal. */
    fun withinBound(keys: String): Boolean =
        keys.codePointCount(0, keys.length) <= MAX_SCALARS && keys.toByteArray().size <= MAX_BYTES

    /**
     * The deterministic literal for raw keys as typed: exactly the literal `rank` returns. Keys past
     * the bound, which `obadh_transliterate_keys` refuses, go through the unbounded transliterator
     * after the same key preparation, so a word of any length keeps its text.
     */
    fun literal(keys: String): String = when {
        keys.isEmpty() -> ""
        withinBound(keys) -> String(ObadhNative.transliterateKeys(keys.toByteArray()), Charsets.UTF_8)
        else -> unbounded(keys)
    }

    /** The deterministic engine, one for the process. */
    private val engine: Long by lazy { ObadhNative.engineNew() }

    internal fun unbounded(keys: String): String =
        String(ObadhNative.transliterate(engine, engineKeys(keys).toByteArray()), Charsets.UTF_8)

    /**
     * The engine's key preparation (`generator::engine_keys`): a single `q` after `t` or `T` is
     * the khanda-ta escape and becomes two backticks; `tqq` stays as typed.
     */
    internal fun engineKeys(raw: String): String {
        fun hit(i: Int) = (raw[i] == 't' || raw[i] == 'T') && raw.getOrNull(i + 1) == 'q' && raw.getOrNull(i + 2) != 'q'
        if (raw.indices.none(::hit)) return raw
        val out = StringBuilder(raw.length + 2)
        var i = 0
        while (i < raw.length) {
            if (hit(i)) {
                out.append(raw[i]).append("``")
                i += 2
            } else {
                out.append(raw[i])
                i++
            }
        }
        return out.toString()
    }
}
