package com.cybermusa.nexboard.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One clipboard item. Sensitive items (passwords, OTPs from password managers) are shown masked. */
data class Clip(
    val id: Long,
    val text: String,
    val time: Long,
    val pinned: Boolean,
    val sensitive: Boolean,
)

/**
 * Local clipboard history. Stored only in the app's private files (excluded from backup) and
 * never synced. Sensitive items are kept in memory only and deleted after [SENSITIVE_KEEP_MS];
 * other unpinned items go after the time chosen in settings; pinned items stay until removed.
 * Always keeps each copied entry intact as a single card (never splits multi-part text).
 */
class ClipboardHistory private constructor(context: Context) {

    private val file = File(context.filesDir, "clipboard.json")
    private val prefs = context.getSharedPreferences("barta_clipboard", Context.MODE_PRIVATE)
    private val items = mutableListOf<Clip>()
    private val listeners = mutableListOf<() -> Unit>()
    private var nextId = 1L

    /** Whether new clipboard copies are recorded (Gboard-style header toggle). */
    var enabled: Boolean
        get() = prefs.getBoolean(ENABLED_KEY, true)
        set(value) {
            if (enabled == value) return
            prefs.edit().putBoolean(ENABLED_KEY, value).apply()
            listeners.toList().forEach { it() }
        }

    init {
        load()
    }

    fun addListener(l: () -> Unit) {
        listeners += l
    }

    fun removeListener(l: () -> Unit) {
        listeners -= l
    }

    /** Items to show, newest first, after removing expired ones. */
    fun items(keepMs: Long, now: Long = System.currentTimeMillis()): List<Clip> {
        prune(keepMs, now)
        return items.sortedWith(compareByDescending<Clip> { it.pinned }.thenByDescending { it.time })
    }

    fun getById(id: Long): Clip? = items.firstOrNull { it.id == id }

    /** Returns the newly added clip, or null if skipped (disabled, blank, or already seen). */
    fun add(clip: ClipData?, now: Long = System.currentTimeMillis()): Clip? {
        if (!enabled) return null
        if (clip == null || clip.itemCount == 0) return null
        val text = clip.getItemAt(0).text?.toString() ?: return null
        if (text.isBlank()) return null
        // The same clip seen again (the keyboard reads the clipboard each time it opens), also
        // after the user removed it from the history.
        val hash = text.hashCode()
        if (prefs.getInt(LAST_SEEN, 0) == hash && prefs.contains(LAST_SEEN)) return null
        val editor = prefs.edit().putInt(LAST_SEEN, hash)
        if (prefs.contains(LAST_CONSUMED_HASH) && prefs.getInt(LAST_CONSUMED_HASH, 0) != hash) {
            editor.remove(LAST_CONSUMED_HASH).remove(LAST_CONSUMED_ID)
        }
        editor.apply()
        val sensitive = isSensitive(clip.description)
        val old = items.firstOrNull { it.text == text }
        if (old != null) items.remove(old)
        val added = Clip(nextId++, text, now, pinned = old?.pinned == true, sensitive = sensitive)
        items += added
        // Keep the list small: at most MAX_UNPINNED unpinned items.
        val unpinned = items.filter { !it.pinned }.sortedByDescending { it.time }
        if (unpinned.size > MAX_UNPINNED) items.removeAll(unpinned.drop(MAX_UNPINNED).toSet())
        changed()
        return added
    }

    /** Most recently copied clip within [maxAgeMs] that has not yet been used or dismissed. */
    fun latestRecent(now: Long = System.currentTimeMillis(), maxAgeMs: Long = 3 * 60_000L): Clip? {
        if (!enabled) return null
        val newest = items.maxByOrNull { it.time } ?: return null
        if (isQuickPasteConsumed(newest)) return null
        return if (now - newest.time <= maxAgeMs) newest else null
    }

    /** Marks a clip as already offered/used so switching apps or keyboards never shows it again. */
    fun markQuickPasteConsumed(clip: Clip) {
        prefs.edit()
            .putLong(LAST_CONSUMED_ID, clip.id)
            .putInt(LAST_CONSUMED_HASH, clip.text.hashCode())
            .apply()
    }

    /** Marks copied text as used (for example when pasted directly from the Clipboard panel). */
    fun markQuickPasteConsumedText(text: String) {
        if (text.isBlank()) return
        prefs.edit()
            .putInt(LAST_CONSUMED_HASH, text.hashCode())
            .apply()
    }

    fun isQuickPasteConsumed(clip: Clip): Boolean {
        if (prefs.contains(LAST_CONSUMED_ID) && prefs.getLong(LAST_CONSUMED_ID, -1L) == clip.id) return true
        if (prefs.contains(LAST_CONSUMED_HASH) && prefs.getInt(LAST_CONSUMED_HASH, 0) == clip.text.hashCode()) return true
        return false
    }

    fun setPinned(id: Long, pinned: Boolean) {
        val i = items.indexOfFirst { it.id == id }
        if (i < 0) return
        items[i] = items[i].copy(pinned = pinned)
        changed()
    }

    fun setPinnedMany(ids: Set<Long>, pinned: Boolean) {
        if (ids.isEmpty()) return
        var anyChanged = false
        for (i in items.indices) {
            if (items[i].id in ids && items[i].pinned != pinned) {
                items[i] = items[i].copy(pinned = pinned)
                anyChanged = true
            }
        }
        if (anyChanged) changed()
    }

    fun update(id: Long, newText: String) {
        if (newText.isBlank()) return
        val i = items.indexOfFirst { it.id == id }
        if (i < 0) return
        items[i] = items[i].copy(text = newText)
        changed()
    }

    fun delete(id: Long) {
        if (items.removeAll { it.id == id }) changed()
    }

    /** Deletes matching clips and returns them so Undo can restore them. */
    fun deleteAndReturn(ids: Set<Long>): List<Clip> {
        if (ids.isEmpty()) return emptyList()
        val removed = items.filter { it.id in ids }
        if (removed.isNotEmpty()) {
            items.removeAll { it.id in ids }
            changed()
        }
        return removed
    }

    /** Restores previously deleted clips (for Undo snackbar). */
    fun restoreAll(clips: List<Clip>) {
        if (clips.isEmpty()) return
        var added = false
        for (c in clips) {
            if (items.none { it.id == c.id }) {
                items += c
                nextId = maxOf(nextId, c.id + 1)
                added = true
            }
        }
        if (added) changed()
    }

    fun clearUnpinned() {
        if (items.removeAll { !it.pinned }) changed()
    }

    /** Removes expired items. Returns true when something was removed. */
    fun prune(keepMs: Long, now: Long = System.currentTimeMillis()): Boolean {
        val removed = items.removeAll { clip ->
            when {
                clip.sensitive -> now - clip.time > SENSITIVE_KEEP_MS
                clip.pinned -> false
                keepMs <= 0 -> false
                else -> now - clip.time > keepMs
            }
        }
        if (removed) changed()
        return removed
    }

    private fun isSensitive(description: ClipDescription?): Boolean {
        val extras = description?.extras ?: return false
        val key = if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE"
        return extras.getBoolean(key, false)
    }

    private fun changed() {
        save()
        listeners.toList().forEach { it() }
    }

    private fun load() {
        if (!file.exists()) return
        runCatching {
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val clip = Clip(
                    id = o.getLong("id"),
                    text = o.getString("text"),
                    time = o.getLong("time"),
                    pinned = o.optBoolean("pinned"),
                    sensitive = o.optBoolean("sensitive"),
                )
                items += clip
                nextId = maxOf(nextId, clip.id + 1)
            }
        }
    }

    /** Sensitive items stay in memory only, never on disk. */
    private fun save() {
        val arr = JSONArray()
        items.filter { !it.sensitive }.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("text", c.text)
                    .put("time", c.time)
                    .put("pinned", c.pinned)
                    .put("sensitive", c.sensitive),
            )
        }
        runCatching { file.writeText(arr.toString()) }
    }

    companion object {
        const val SENSITIVE_KEEP_MS = 60_000L
        private const val MAX_UNPINNED = 60
        private const val LAST_SEEN = "last_seen_hash"
        private const val LAST_CONSUMED_ID = "last_consumed_clip_id"
        private const val LAST_CONSUMED_HASH = "last_consumed_clip_hash"
        private const val ENABLED_KEY = "clipboard_enabled"

        @Volatile
        private var instance: ClipboardHistory? = null

        fun get(context: Context): ClipboardHistory =
            instance ?: synchronized(this) {
                instance ?: ClipboardHistory(context.applicationContext).also { instance = it }
            }
    }
}
