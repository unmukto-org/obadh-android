package org.unmukto.obadh.emoji

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Opens the emoji panel's catalogs from the installed models directory, memory-mapped. */
object EmojiModels {
    private fun map(file: File): ByteBuffer? {
        if (!file.exists()) return null
        return runCatching {
            RandomAccessFile(file, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
        }.getOrNull()
    }

    /** ~1 MB catalog: names, keywords and variants for the panel, search and recents. */
    fun dataStore(modelsDir: File): EmojiDataStore =
        map(File(modelsDir, "emoji/emoji.bin"))?.let(EmojiDataStore::decode) ?: EmojiDataStore.EMPTY

    /** The Bangla search index for the panel. */
    fun banglaSearchStore(modelsDir: File): BanglaEmojiSearchStore =
        map(File(modelsDir, "emoji/emoji-bn-search.bin"))?.let(BanglaEmojiSearchStore::decode)
            ?: BanglaEmojiSearchStore.EMPTY
}
