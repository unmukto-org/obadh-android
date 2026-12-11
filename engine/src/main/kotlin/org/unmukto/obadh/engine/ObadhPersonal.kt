package org.unmukto.obadh.engine

/**
 * The user's personal store (`OBPERSONAL_V4`). One writer: the process that owns it. Every call
 * holds [lock], which every [ObadhSession] that borrows this store also holds, so learning,
 * import, clear and export never overlap a query (the C ABI's rule). Close the sessions that
 * borrow it before closing it.
 */
class ObadhPersonal : AutoCloseable {
    internal val lock = Any()
    internal var handle: Long = ObadhNative.personalNew()
        private set

    /** Learning events, with the C ABI's codes. */
    enum class Event(val code: Int) {
        /** The user's own spelling, committed as typed. */
        TYPED(0),
        /** An automatic substitution the user kept. */
        AUTO_KEPT(1),
        /** A suggestion the user tapped. */
        TAPPED(2),
        /** The user chose the literal over an offered correction. */
        EXPLICIT_KEEP(3),
        /** The user undid an automatic correction; the word is the restored literal. */
        UNDO(4),
    }

    /** A learned event's receipt for [unlearn]; 0 when nothing was learned. */
    data class Learned(val receipt: Long, val status: Int)

    /**
     * Replace the store with exported bytes, read against the durable clear [marker]. A snapshot
     * from before the marker imports empty; anything else that is not [ObadhStatus.OK] leaves the
     * store unchanged.
     */
    fun import(bytes: ByteArray, marker: Long, now: Long): Int =
        synchronized(lock) { ObadhNative.personalImport(handle, bytes, marker, now) }

    /** The store as opaque bytes for [import]. */
    fun export(): ByteArray = synchronized(lock) { ObadhNative.personalExport(handle) }

    /** The clear generation the store was last cleared to. */
    val generation: Long get() = synchronized(lock) { ObadhNative.personalGeneration(handle) }

    /** Forget everything and take [generation] as the store's clear generation. */
    fun clear(generation: Long) = synchronized(lock) { ObadhNative.personalClear(handle, generation) }

    /** Learn [word] committed after [committed]. [model] lets the store tell lexicon words apart. */
    fun learn(model: ObadhModel?, committed: String, word: String, event: Event, now: Long): Learned {
        val status = IntArray(1)
        val receipt = synchronized(lock) {
            if (model == null) {
                ObadhNative.personalLearn(handle, 0L, committed.toByteArray(), word.toByteArray(), event.code, now, status)
            } else {
                model.withHandle { m ->
                    ObadhNative.personalLearn(handle, m, committed.toByteArray(), word.toByteArray(), event.code, now, status)
                }
            }
        }
        return Learned(receipt, status[0])
    }

    /** Undo what one learned event still contributes; false when the receipt no longer applies. */
    fun unlearn(receipt: Long): Boolean =
        receipt != 0L && synchronized(lock) { ObadhNative.personalUnlearn(handle, receipt) } == ObadhStatus.OK

    /** Whether [word] has earned protection from automatic replacement. */
    fun isProtected(word: String, now: Long): Boolean =
        word.isNotEmpty() && synchronized(lock) { ObadhNative.personalIsProtected(handle, word.toByteArray(), now) }

    override fun close() = synchronized(lock) {
        if (handle != 0L) ObadhNative.personalFree(handle)
        handle = 0L
    }
}
