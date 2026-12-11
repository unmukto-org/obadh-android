package org.unmukto.obadh.engine

/**
 * Answers about the text before the cursor (`obadh_session_*`). Retains its model and borrows
 * [personal] when given (learning-off typing passes none). Calls are serialized with the personal
 * store's other calls; a session answers for one text field at a time and is resynchronized with
 * [sync] when the text before the cursor changes other than by typing.
 */
class ObadhSession(model: ObadhModel, private val personal: ObadhPersonal?) : AutoCloseable {
    private val lock: Any = personal?.lock ?: Any()
    private var handle: Long = synchronized(lock) {
        model.withHandle { m -> ObadhNative.sessionNew(m, personal?.handle ?: 0L) }
    }

    companion object {
        /** `rank` mode bit: append the generator's own list for an auto-insert gate. */
        const val MODE_GATE = 1
        /** The longest list `rank`'s gate section and `suggest` return. */
        const val MAX_LIST = 8
    }

    /** Recompute obadh-lm's state for [committed] (the text before the cursor). */
    fun sync(committed: String): Int = synchronized(lock) { ObadhNative.sessionSync(handle, committed.toByteArray()) }

    /** Next words after [committed], best first, at most [limit]. */
    fun nextWords(committed: String, limit: Int, now: Long): List<NextWord> = synchronized(lock) {
        PackedRecords.parseNextWords(ObadhNative.sessionSuggest(handle, committed.toByteArray(), limit, now, null))
    }

    /** obadh-lm's log-probability of each word as the next word after [committed]. */
    fun score(committed: String, words: List<String>): List<WordScore> = synchronized(lock) {
        PackedRecords.parseScores(ObadhNative.sessionScore(handle, committed.toByteArray(), PackedRecords.packWords(words), null))
    }

    /**
     * The candidates for raw [keys] after [committed], in the learned order the bar shows. With
     * [gateLimit] > 0 the answer also carries the generator's own list (at most that many) for
     * an auto-insert gate. Reads no personal evidence.
     */
    fun rank(committed: String, keys: String, now: Long, gateLimit: Int = 0): Ranking = synchronized(lock) {
        val mode = if (gateLimit > 0) MODE_GATE else 0
        PackedRecords.parseRanking(
            ObadhNative.sessionRank(handle, committed.toByteArray(), keys.toByteArray(), now, mode, gateLimit, null),
            gate = gateLimit > 0,
        )
    }

    override fun close() = synchronized(lock) {
        if (handle != 0L) ObadhNative.sessionFree(handle)
        handle = 0L
    }
}
