package org.unmukto.obadh.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** The decoders against byte layouts written out by hand from `obadh.h`. */
class PackedRecordsTest {
    private class Bytes {
        val out = ByteArrayOutputStream()
        fun u8(v: Int) = apply { out.write(v) }
        fun u16(v: Int) = apply { u8(v and 0xFF); u8((v shr 8) and 0xFF) }
        fun u32(v: Int) = apply { for (i in 0 until 4) u8((v shr (8 * i)) and 0xFF) }
        fun u64(v: Long) = apply { for (i in 0 until 8) u8(((v shr (8 * i)) and 0xFF).toInt()) }
        fun f32(v: Float) = u32(java.lang.Float.floatToIntBits(v))
        fun str(s: String) = apply { val b = s.toByteArray(); u32(b.size); out.write(b) }
        fun short(s: String) = apply { val b = s.toByteArray(); u8(b.size); out.write(b) }
        fun evidence(source: Int, edit: Int, repair: Int, frequency: Long, confidence: Int) =
            u8(source).u16(edit).u16(repair).u64(frequency).u16(confidence)
        fun bytes(): ByteArray = out.toByteArray()
    }

    @Test fun stringListRoundTripsEmptyAndBangla() {
        val bytes = Bytes().u32(2).str("আমি").str("").bytes()
        assertEquals(listOf("আমি", ""), PackedRecords.parseStringList(bytes))
        assertEquals(listOf("আমি"), PackedRecords.parseStringList(bytes.copyOf(bytes.size - 1)))
    }

    @Test fun detailedRecordsCarrySentinelsAsNull() {
        val bytes = Bytes().u32(2)
            .str("ভালো").evidence(12, 0, 0xFFFF, 116_866, 944)
            .str("মানুষ").evidence(7, 3, 0, 95_278, 0xFFFF).bytes()
        val parsed = PackedRecords.parseDetailedCorrections(bytes)
        assertEquals(listOf(
            DetailedCorrection("ভালো", 12, 0, null, 116_866, 944),
            DetailedCorrection("মানুষ", 7, 3, 0, 95_278, null),
        ), parsed)
        // A record cut short is dropped, never half read.
        assertEquals(parsed.take(1), PackedRecords.parseDetailedCorrections(bytes.copyOf(bytes.size - 1)))
    }

    @Test fun rankingKeepsLearnedOrderGeneratorIndexAndGate() {
        val bytes = Bytes().u32(3).u32(1).f32(0.05f)
            .str("ভালো").u8(0).u32(1).evidence(12, 0, 0xFFFF, 116_866, 944).f32(0.7f)
            .str("ভাল").u8(1).u32(0).evidence(0, 0, 0xFFFF, 7005, 0xFFFF).f32(0.2f)
            .str("ভালোই").u8(2).u32(-1).u8(0xFF).u16(0).u16(0xFFFF).u64(0).u16(0xFFFF).f32(0.05f)
            .u32(2).str("ভাল").evidence(0, 0, 0xFFFF, 7005, 0xFFFF).str("ভালো").evidence(12, 0, 0xFFFF, 116_866, 944)
            .bytes()
        val ranking = PackedRecords.parseRanking(bytes, gate = true)
        assertTrue(ranking.probabilities)
        assertEquals(listOf("ভালো", "ভাল", "ভালোই"), ranking.items.map { it.text })
        assertEquals(listOf(1, 0, null), ranking.items.map { it.generatorIndex })
        assertEquals("ভাল", ranking.literal?.text)
        assertTrue(ranking.items[2].proposed)
        assertNull(ranking.items[2].evidence)
        assertEquals(944, ranking.items[0].evidence?.confidence)
        assertEquals(listOf("ভাল", "ভালো"), ranking.gate?.map { it.text })
        assertEquals(0.7f, ranking.items[0].probability)
        // Without the gate mode nothing follows the items.
        assertNull(PackedRecords.parseRanking(bytes, gate = false).gate)
        assertEquals(Ranking.EMPTY, PackedRecords.parseRanking(ByteArray(3), gate = true))
    }

    @Test fun nextWordsReadFlags() {
        val bytes = Bytes().u32(2).str("ভালো").u8(3).f32(-1.5f).str("আছি").u8(2).f32(-2f).bytes()
        assertEquals(listOf(NextWord("ভালো", true, true, -1.5f), NextWord("আছি", false, true, -2f)),
            PackedRecords.parseNextWords(bytes))
    }

    @Test fun wordEmojiReadsWordsCovered() {
        val bytes = Bytes().u8(2).u8(2).short("🎂").short("🎉").bytes()
        assertEquals(WordEmoji(2, listOf("🎂", "🎉")), PackedRecords.parseWordEmoji(bytes))
        assertEquals(WordEmoji.NONE, PackedRecords.parseWordEmoji(byteArrayOf(0, 0)))
    }

    @Test fun scoresAndPackedWords() {
        val bytes = Bytes().u32(2).f32(-3f).u8(1).f32(-9f).u8(2).bytes()
        assertEquals(listOf(WordScore(-3f, true, false), WordScore(-9f, false, true)), PackedRecords.parseScores(bytes))
        assertEquals(Bytes().u32(2).str("আমি").str("").bytes().toList(), PackedRecords.packWords(listOf("আমি", "")).toList())
    }

    @Test fun modelPartsReadBitsAndRankerOutcome() {
        val parts = ModelParts(0b11111 or (0 shl 8))
        assertTrue(parts.complete)
        val missing = ModelParts(0b10011 or (ObadhStatus.NOT_SUPPLIED shl 8))
        assertEquals(false, missing.complete)
        assertEquals(ObadhStatus.NOT_SUPPLIED, missing.rankerOutcome)
    }
}
