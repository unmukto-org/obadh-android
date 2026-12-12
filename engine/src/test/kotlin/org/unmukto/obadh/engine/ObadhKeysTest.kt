package org.unmukto.obadh.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The literal at any length, on the host build of the bridge (cargo build --release in rust/obadh-jni). */
class ObadhKeysTest {
    @Before fun needTheBridge() {
        val loaded = runCatching { EngineInfo.abiVersion() == EngineInfo.ABI_VERSION }.getOrDefault(false)
        if (loaded) return
        if (System.getenv("OBADH_REQUIRE_ENGINE") == "1") fail("The host bridge library is required (OBADH_REQUIRE_ENGINE=1)")
        assumeTrue("The host bridge library absent", false)
    }

    @Test fun theBoundIsTheEngines() {
        assertTrue(ObadhKeys.withinBound("a".repeat(64)))
        assertFalse(ObadhKeys.withinBound("a".repeat(65)))
        assertTrue(ObadhKeys.withinBound("আ".repeat(64))) // 192 bytes
        assertFalse(ObadhKeys.withinBound("আ".repeat(86))) // 258 bytes
        // The keys call refuses past the bound: that is what the unbounded path is for.
        assertEquals("", String(ObadhNative.transliterateKeys("a".repeat(65).toByteArray()), Charsets.UTF_8))
    }

    @Test fun bothPathsGiveTheSameLiteral() {
        val keys = listOf("a", "ami", "bangla", "jukto", "borrno", "utqpol", "tq", "Tq", "tqq", "tQ", "tqqo",
            "tqtq", "t``", "cha^d", "aqq", "kSh", "praNer", "TrYak", "rri", "ha".repeat(32), "a".repeat(64))
        for (k in keys) assertEquals(k, ObadhKeys.literal(k), ObadhKeys.unbounded(k))
        assertEquals("ut``pol", ObadhKeys.engineKeys("utqpol"))
        assertEquals("tqq", ObadhKeys.engineKeys("tqq"))
        assertEquals("tQ", ObadhKeys.engineKeys("tQ"))
    }

    @Test fun aWordPastTheBoundKeepsItsText() {
        assertTrue(ObadhKeys.literal("a".repeat(65)).length > ObadhKeys.literal("a".repeat(64)).length)
        val syllable = ObadhKeys.literal("ha")
        assertEquals("হা", syllable)
        for (letters in listOf(64, 65, 100, 300)) {
            val keys = "ha".repeat(letters / 2) + "h".repeat(letters % 2)
            val tail = if (letters % 2 == 1) ObadhKeys.literal("h") else ""
            assertEquals(letters.toString(), syllable.repeat(letters / 2) + tail, ObadhKeys.literal(keys))
        }
    }
}
