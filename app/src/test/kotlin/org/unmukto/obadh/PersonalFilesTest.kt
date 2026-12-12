package org.unmukto.obadh

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.unmukto.obadh.settings.KeyboardDataCommands
import org.unmukto.obadh.settings.PersonalFiles
import java.io.File
import java.nio.file.Files

/** The personal store's files: what a save, a clear and a load leave on disk. */
class PersonalFilesTest {
    private val dir = Files.createTempDirectory("obadh-personal").toFile()
    private val files = PersonalFiles(dir)
    private val store = "OBPERSONAL_STORE".toByteArray() + ByteArray(32) { it.toByte() }

    @After fun removeTheDirectory() { dir.deleteRecursively() }

    private fun names() = dir.list().orEmpty().sorted()

    @Test fun anEmptyExportNeverReplacesTheSavedLearning() {
        files.write(store)
        for (bytes in listOf(ByteArray(0), "OBPERSONAL".toByteArray())) {
            assertTrue(runCatching { files.write(bytes) }.isFailure)
            assertArrayEquals(store, files.read())
        }
        assertEquals(listOf("obadh-personal.bin"), names())
    }

    @Test fun aClearRemovesWhatWasKeptApartBeforeIt() {
        files.write(store)
        assertTrue(files.keepAside(1, 100))
        files.write(store)
        assertTrue(files.keepAside(3, 200))
        File(dir, "obadh-personal.bin.unreadable-12345").writeBytes(store) // no marker in the name
        // A clear to marker 3 removes the copies kept under markers before it, and only those.
        files.dropKeptAside(3)
        assertEquals(listOf("obadh-personal.bin.unreadable-3-200"), names())
        files.dropKeptAside(4)
        assertEquals(emptyList<String>(), names())
    }

    @Test fun deletingLeavesNothingOnDisk() {
        files.write(store)
        assertTrue(files.keepAside(0, 100))
        files.write(store)
        File(dir, ".obadh-personal.bin.tmp").writeBytes(store) // a write a crash interrupted
        files.raiseMarker()
        assertTrue(files.deleteAll())
        assertEquals(listOf("obadh-personal.clear"), names())
    }

    @Test fun aDeleteThatLeavesLearningBehindIsNotReportedAsDone() {
        // A non-empty directory under each name stands in for a file the disk refuses to delete.
        for (name in listOf("obadh-personal.bin", "obadh-personal.bin.unreadable-1-100", ".obadh-personal.bin.tmp")) {
            dir.listFiles().orEmpty().forEach { it.deleteRecursively() }
            files.write(store)
            File(dir, name).apply { if (name == "obadh-personal.bin") delete(); mkdirs() }
            File(dir, "$name/held").writeBytes(store)
            assertFalse(name, files.deleteAll())
            assertTrue(name, File(dir, name).exists())
        }
    }

    @Test fun aMarkerThatDoesNotReadFailsTheClear() = runBlocking {
        val marker = File(dir, "obadh-personal.clear")
        for (content in listOf("", "x", "0", "-3", "12a")) {
            marker.writeText(content)
            assertTrue(content, runCatching { files.readMarker() }.isFailure)
            // Never raised from 0 to 1: the clear fails, and the marker is left as it was.
            assertTrue(content, KeyboardDataCommands.raiseClearMarker(dir).isFailure)
            assertEquals(content, marker.readText())
        }
        marker.delete()
        marker.mkdirs() // a marker that cannot be read at all
        assertTrue(runCatching { files.readMarker() }.isFailure)
        assertTrue(KeyboardDataCommands.raiseClearMarker(dir).isFailure)
        marker.delete()
        assertEquals(0L, files.readMarker())
        assertEquals(1L, KeyboardDataCommands.raiseClearMarker(dir).getOrThrow())
        marker.writeText("7\n")
        assertEquals(7L, files.readMarker())
    }

    @Test fun theEarlierFormatGoesWithItsAtomicFileSiblings() {
        for (name in listOf("personal-autosuggest.bin", "personal-autosuggest.bin.bak", "personal-autosuggest.bin.new"))
            File(dir, name).writeBytes(store)
        files.write(store)
        files.dropPreviousFormat()
        assertEquals(listOf("obadh-personal.bin"), names())
    }

    @Test fun aMarkerTheDiskRefusesFailsTheClearWithoutThrowing() = runBlocking {
        assertEquals(1L, KeyboardDataCommands.raiseClearMarker(dir).getOrThrow())
        assertEquals(2L, KeyboardDataCommands.raiseClearMarker(dir).getOrThrow())
        // A directory that cannot be written, as on a full disk: a plain file stands in for it.
        val blocked = File(dir, "blocked").apply { writeText("") }
        assertTrue(KeyboardDataCommands.raiseClearMarker(blocked).isFailure)
        assertFalse(File(blocked, "obadh-personal.clear").exists())
    }
}
