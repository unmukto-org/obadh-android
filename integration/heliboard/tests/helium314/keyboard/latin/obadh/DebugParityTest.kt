// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.obadh

import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.common.Constants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where typing depends on a value, the debug build uses release's. */
class DebugParityTest {
    @Test fun aCommitWaitsForItsSuggestionsAsLongAsInRelease() {
        assertTrue("runs against the debug build", BuildConfig.DEBUG)
        // Read at run time: the value the debug build carries, not one inlined at compile time.
        assertEquals(200, Constants::class.java.getField("GET_SUGGESTED_WORDS_TIMEOUT").getInt(null))
    }
}
