package org.unmukto.obadh.settings

import java.io.File
import java.io.FileOutputStream

/**
 * The personal store on disk: its exported bytes, written only by the keyboard process, and the
 * clear marker, a generation that only grows. Clearing raises the marker first (from whichever
 * process asks), so a store written before the clear can never come back: the engine imports an
 * older snapshot as an empty store, and the keyboard checks the marker before every save.
 * Plain files, each replaced by writing a temporary file and renaming it over the old one.
 */
class PersonalFiles(private val dir: File) {
    val store = File(dir, "obadh-personal.bin")
    private val marker = File(dir, "obadh-personal.clear")
    private val asidePrefix = "${store.name}.unreadable-"

    /**
     * The clear marker, 0 before anything was ever cleared. A marker that exists but does not
     * read as one throws: taking it for 0 would let learning saved before a clear import again,
     * and a clear raised from it would write a marker below the one already given.
     */
    @Synchronized fun readMarker(): Long {
        if (!marker.exists()) return 0L
        val value = marker.readText().trim().toLongOrNull()
        check(value != null && value > 0) { "The clear marker does not read" }
        return value
    }

    /** Raise the marker above both its stored value and [atLeast]; returns the new marker. */
    @Synchronized fun raiseMarker(atLeast: Long = 0L): Long {
        val next = maxOf(readMarker(), atLeast) + 1
        replace(marker, next.toString().toByteArray())
        return next
    }

    fun read(): ByteArray? = runCatching { store.readBytes() }.getOrNull()

    /** Replace the store; bytes that are not a store (an empty export) never replace it. */
    fun write(bytes: ByteArray) {
        check(isPersonalStore(bytes)) { "Not a personal store (${bytes.size} bytes); the saved learning is kept" }
        replace(store, bytes)
    }

    /** Whether [bytes] are a personal store at all (any version); anything else is deleted, not kept. */
    fun isPersonalStore(bytes: ByteArray) = bytes.size >= MAGIC.size && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    /**
     * Keep a store that does not import apart, never overwritten, until a clear: its name carries
     * the clear [marker] it was kept under. False when it could not be moved.
     */
    fun keepAside(marker: Long, now: Long): Boolean = store.renameTo(File(dir, "$asidePrefix$marker-$now"))

    /** Delete the copies kept apart before the clear [marker]: a clear removes them too. */
    fun dropKeptAside(marker: Long) {
        keptAside().orEmpty().filter { (it.name.removePrefix(asidePrefix).substringBefore('-', "").toLongOrNull() ?: 0L) < marker }
            .forEach { it.delete() }
    }

    /**
     * Delete the file an earlier learning format kept, which does not import into the engine's
     * store, with the backup and unfinished write its AtomicFile may have left beside it.
     */
    fun dropPreviousFormat() {
        for (suffix in listOf("", ".bak", ".new")) File(dir, "personal-autosuggest.bin$suffix").delete()
    }

    /**
     * Delete the store, every copy kept apart and a write a crash left behind. True only when
     * none of them is left: a clear that leaves learning on disk is not reported as done.
     */
    fun deleteAll(): Boolean {
        val kept = keptAside() ?: return false
        val all = kept + File(dir, ".${store.name}.tmp") + store
        all.forEach { it.delete() }
        return all.none { it.exists() }
    }

    /** The copies kept apart; null when the directory exists but cannot be listed. */
    private fun keptAside(): List<File>? {
        if (!dir.exists()) return emptyList()
        return dir.listFiles { f -> f.name.startsWith(asidePrefix) }?.toList()
    }

    private fun replace(target: File, bytes: ByteArray) {
        dir.mkdirs()
        val temporary = File(dir, ".${target.name}.tmp")
        FileOutputStream(temporary).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        check(temporary.renameTo(target)) { "Could not replace ${target.name}" }
    }

    companion object {
        private val MAGIC = "OBPERSONAL_".toByteArray()
    }
}
