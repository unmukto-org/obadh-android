package org.unmukto.obadh.settings

import android.content.Context
import org.json.JSONArray

data class ClipEntry(val text: String, val pinned: Boolean)

/**
 * The clipboard history and pins Obadh 0.1 kept in private SharedPreferences. The native host
 * keeps its own; [NativeDataMigration][org.unmukto.obadh.keyboard.NativeDataMigration] moves
 * these into it once, and the privacy control clears them.
 */
class ClipboardHistory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("obadh_clipboard", Context.MODE_PRIVATE)
    private var items: MutableList<String> = load(KEY)
    private var pins: MutableList<String> = load(KEY_PINNED)

    /** Pinned first (newest pin first), then the history, newest first. */
    @Synchronized
    fun all(): List<ClipEntry> = pins.map { ClipEntry(it, true) } + items.map { ClipEntry(it, false) }

    /** Everything, pins too (the privacy control). */
    @Synchronized
    fun clear() {
        items.clear()
        pins.clear()
        prefs.edit().remove(KEY).remove(KEY_PINNED).apply()
    }

    private fun load(key: String): MutableList<String> {
        val raw = prefs.getString(key, null) ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { arr.getString(it) }
        } catch (_: Exception) { mutableListOf() }
    }

    companion object {
        private const val KEY = "items"
        private const val KEY_PINNED = "pinned"
    }
}
