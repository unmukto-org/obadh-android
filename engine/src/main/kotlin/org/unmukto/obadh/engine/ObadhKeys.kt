package org.unmukto.obadh.engine

/** Calls that need no model, so they work before one is open. Thread-safe. */
object ObadhKeys {
    /** The deterministic literal for raw keys as typed: exactly the literal `rank` returns. */
    fun literal(keys: String): String =
        if (keys.isEmpty()) "" else String(ObadhNative.transliterateKeys(keys.toByteArray()), Charsets.UTF_8)
}
