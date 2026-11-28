package org.unmukto.obadh

import org.junit.Assert.*
import org.junit.Test
import helium314.keyboard.latin.obadh.ObadhSwipeCompatibility
import org.unmukto.obadh.app.AppScreen
import org.unmukto.obadh.app.SettingsIndex
import org.unmukto.obadh.app.searchSettings
import java.io.File

class SettingsSearchTest {
    private fun titles(q: String) = searchSettings(q).map { it.title }

    @Test fun blankQueryFindsNothing() {
        assertTrue(titles("").isEmpty())
        assertTrue(titles("   ").isEmpty())
    }

    @Test fun titleMatchesRankFirst() {
        assertEquals("Vibration strength", titles("vibration").first())
        assertEquals("Clipboard", titles("clipboard").first())
    }

    @Test fun matchIsCaseInsensitiveAndAllWordsMustHit() {
        assertTrue("Number row" in titles("NUMBER ROW"))
        assertTrue(titles("number zebra").isEmpty())
    }

    @Test fun keywordsFindSettingsByOtherNames() {
        assertTrue("Vibration strength" in titles("haptic"))
        assertTrue("Gesture cursor control" in titles("trackpad"))
    }

    @Test fun sameTitleResultsAreTellApartByPath() {
        val hits = searchSettings("auto-correction")
        assertEquals(setOf("Corrections & suggestions › Bangla", "Corrections & suggestions › English"),
            hits.filter { it.title == "Auto-correction" }.map { it.path }.toSet())
    }

    /** Google Play requires the policy to be reachable inside the app, not only on the listing. */
    @Test fun privacyPolicyIsFindableAndPublic() {
        assertEquals(AppScreen.Privacy, searchSettings("privacy policy").first().screen)
        assertTrue(org.unmukto.obadh.app.PRIVACY_POLICY_URL.startsWith("https://obadh.unmukto.org/"))
    }

    @Test fun mediaSettingsOpenTheirOwnActivity() {
        assertNull(searchSettings("klipy").first { it.title == "Online GIFs & stickers" }.screen)
    }

    /** A toggle or choice row without an index entry would be unfindable; fail loudly instead. */
    @Test fun everyToggleAndChoiceRowIsIndexed() {
        val root = File("src/main/kotlin/org/unmukto/obadh")
        val sources = File(root, "app").listFiles { f -> f.extension == "kt" }.orEmpty().toList() +
            File(root, "media/MediaSettingsActivity.kt")
        val row = Regex("""(?:PrefToggle|ChoiceRow|ToggleRow)\(\s*"([^"]+)"""")
        val indexed = SettingsIndex.all.map { it.title }.toSet()
        // Play builds hide the swipe-library row, so its entry is deliberately left out there.
        val hidden = if (ObadhSwipeCompatibility.downloadsAllowed()) emptySet() else setOf("Swipe typing")
        val missing = sources.flatMap { f -> row.findAll(f.readText()).map { it.groupValues[1] } }.toSet() - indexed - hidden
        assertTrue("Add to SettingsIndex: $missing", missing.isEmpty())
    }

    /** The app and keyboard modules read -PplayStore separately; they must agree. */
    @Test fun playBuildsLeaveOutTheSwipeLibraryDownload() {
        assertEquals(!BuildConfig.PLAY_STORE, ObadhSwipeCompatibility.downloadsAllowed())
        assertEquals(!BuildConfig.PLAY_STORE, "Swipe typing" in SettingsIndex.all.map { it.title })
        assertEquals(if (BuildConfig.PLAY_STORE) "Gestures" else "Glide typing", AppScreen.Gestures.title)
    }

    @Test fun everyScreenIsReachableFromTheIndex() {
        val covered = SettingsIndex.all.mapNotNull { it.screen }.toSet()
        val missing = AppScreen.entries.filter { it != AppScreen.Settings } - covered
        assertTrue("Screens without an index entry: $missing", missing.isEmpty())
    }
}
