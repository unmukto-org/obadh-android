package org.unmukto.obadh.engine

/**
 * Decoders for the engine's packed little-endian records (`obadh.h`). Pure and JVM-testable.
 * A truncated or malformed record decodes to what was read before the damage, never throws.
 */
object PackedRecords {
    private class Reader(val b: ByteArray) {
        var at = 0
        fun has(n: Int) = n >= 0 && at + n <= b.size
        fun u8(): Int = b[at++].toInt() and 0xFF
        fun u16(): Int = (b[at].toInt() and 0xFF or ((b[at + 1].toInt() and 0xFF) shl 8)).also { at += 2 }
        fun u32(): Int {
            val v = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or
                ((b[at + 2].toInt() and 0xFF) shl 16) or ((b[at + 3].toInt() and 0xFF) shl 24)
            at += 4
            return v
        }
        fun u64(): Long {
            var v = 0L
            for (i in 0 until 8) v = v or ((b[at + i].toLong() and 0xFF) shl (8 * i))
            at += 8
            return v
        }
        fun f32(): Float = java.lang.Float.intBitsToFloat(u32())
        /** `[u32 len][utf8]`, or null when the bytes are short. */
        fun str(): String? {
            if (!has(4)) return null
            val len = u32()
            if (len < 0 || !has(len)) return null
            return String(b, at, len, Charsets.UTF_8).also { at += len }
        }
        /** `[u8 len][utf8]`. */
        fun shortStr(): String? {
            if (!has(1)) return null
            val len = u8()
            if (!has(len)) return null
            return String(b, at, len, Charsets.UTF_8).also { at += len }
        }
    }

    private const val EVIDENCE_BYTES = 1 + 2 + 2 + 8 + 2

    /** `[u32 count]` then count x `[u32 len][utf8]`. */
    fun parseStringList(bytes: ByteArray): List<String> {
        val r = Reader(bytes)
        if (!r.has(4)) return emptyList()
        val count = r.u32()
        val items = ArrayList<String>(count.coerceIn(0, 64))
        repeat(count.coerceAtLeast(0)) { items += r.str() ?: return items }
        return items
    }

    private fun Reader.evidence(text: String): DetailedCorrection? {
        if (!has(EVIDENCE_BYTES)) return null
        val source = u8()
        val edit = u16()
        val repair = u16()
        val frequency = u64()
        val confidence = u16()
        return DetailedCorrection(text, source, edit, repair.takeUnless { it == 0xFFFF }, frequency, confidence.takeUnless { it == 0xFFFF })
    }

    private fun Reader.detailed(): List<DetailedCorrection> {
        if (!has(4)) return emptyList()
        val count = u32()
        val items = ArrayList<DetailedCorrection>(count.coerceIn(0, 16))
        repeat(count.coerceAtLeast(0)) {
            val text = str() ?: return items
            items += evidence(text) ?: return items
        }
        return items
    }

    /**
     * `[u32 count]` then per record `[str text][u8 source][u16 edit][u16 repair, 0xFFFF = none]
     * [u64 frequency][u16 confidence, 0xFFFF = none]`.
     */
    fun parseDetailedCorrections(bytes: ByteArray): List<DetailedCorrection> = Reader(bytes).detailed()

    /**
     * `[u32 count][u32 flags][f32 none]`, then per item `[str text][u8 item_flags]
     * [u32 generator_index][u8 source][u16 edit_cost][u16 roman_repair_cost][u64 frequency]
     * [u16 confidence][f32 probability]`; with the gate mode, the detailed list after it.
     */
    fun parseRanking(bytes: ByteArray, gate: Boolean): Ranking {
        val r = Reader(bytes)
        if (!r.has(12)) return Ranking.EMPTY
        val count = r.u32()
        val flags = r.u32()
        val none = r.f32()
        val items = ArrayList<RankedItem>(count.coerceIn(0, 16))
        var complete = true
        for (i in 0 until count.coerceAtLeast(0)) {
            val text = r.str()
            if (text == null || !r.has(1 + 4 + EVIDENCE_BYTES + 4)) { complete = false; break }
            val itemFlags = r.u8()
            val index = r.u32()
            val evidence = r.evidence(text)!!
            val probability = r.f32()
            val offered = index != -1
            items += RankedItem(text, itemFlags and 1 != 0, itemFlags and 2 != 0,
                if (offered) index else null, if (offered) evidence else null, probability)
        }
        val gateList = if (gate && complete) r.detailed() else null
        return Ranking(flags, none, items, gateList)
    }

    /** `[u32 count]`, then per entry `[str text][u8 flags][f32 score]`. */
    fun parseNextWords(bytes: ByteArray): List<NextWord> {
        val r = Reader(bytes)
        if (!r.has(4)) return emptyList()
        val count = r.u32()
        val items = ArrayList<NextWord>(count.coerceIn(0, 8))
        repeat(count.coerceAtLeast(0)) {
            val text = r.str() ?: return items
            if (!r.has(5)) return items
            val flags = r.u8()
            items += NextWord(text, flags and 1 != 0, flags and 2 != 0, r.f32())
        }
        return items
    }

    /** `[u8 words][u8 count]`, then per emoji `[u8 len][utf8]`. */
    fun parseWordEmoji(bytes: ByteArray): WordEmoji {
        val r = Reader(bytes)
        if (!r.has(2)) return WordEmoji.NONE
        val words = r.u8()
        val count = r.u8()
        val emoji = ArrayList<String>(count)
        repeat(count) { emoji += r.shortStr() ?: return WordEmoji(words, emoji) }
        return if (emoji.isEmpty()) WordEmoji.NONE else WordEmoji(words, emoji)
    }

    /** `[u32 count]`, then per word `[f32 log_probability][u8 flags]`. */
    fun parseScores(bytes: ByteArray): List<WordScore> {
        val r = Reader(bytes)
        if (!r.has(4)) return emptyList()
        val count = r.u32()
        val items = ArrayList<WordScore>(count.coerceIn(0, 64))
        repeat(count.coerceAtLeast(0)) {
            if (!r.has(5)) return items
            val value = r.f32()
            val flags = r.u8()
            items += WordScore(value, flags and 1 != 0, flags and 2 != 0)
        }
        return items
    }

    /** `[u32 count]` then `[u32 len][utf8]` per word: the word list `score` reads. */
    fun packWords(words: List<String>): ByteArray {
        val encoded = words.map { it.toByteArray() }
        val out = java.io.ByteArrayOutputStream(4 + encoded.sumOf { 4 + it.size })
        fun u32(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF); out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF) }
        u32(encoded.size)
        encoded.forEach { u32(it.size); out.write(it) }
        return out.toByteArray()
    }
}
