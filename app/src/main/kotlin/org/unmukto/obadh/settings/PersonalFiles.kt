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

    /** The clear marker, 0 before anything was ever cleared. */
    @Synchronized fun readMarker(): Long =
        runCatching { marker.readText().trim().toLong() }.getOrDefault(0L).coerceAtLeast(0L)

    /** Raise the marker above both its stored value and [atLeast]; returns the new marker. */
    @Synchronized fun raiseMarker(atLeast: Long = 0L): Long {
        val next = maxOf(readMarker(), atLeast) + 1
        replace(marker, next.toString().toByteArray())
        return next
    }

    fun read(): ByteArray? = runCatching { store.readBytes() }.getOrNull()

    fun write(bytes: ByteArray) = replace(store, bytes)

    /** Whether [bytes] are a personal store at all (any version); anything else is deleted, not kept. */
    fun isPersonalStore(bytes: ByteArray) = bytes.size >= MAGIC.size && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    /** Keep a store that does not import apart, never overwritten; false when it could not be moved. */
    fun keepAside(now: Long): Boolean = store.renameTo(File(dir, "${store.name}.unreadable-$now"))

    /** The store and every copy kept apart. */
    fun deleteAll(): Boolean {
        dir.listFiles { f -> f.name.startsWith("${store.name}.unreadable-") }?.forEach { it.delete() }
        return !store.exists() || store.delete()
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
