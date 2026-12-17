package com.barta.keyboard.emoji

import android.content.Context
import android.graphics.Paint

class Emoji(val group: String, val text: String, val name: String, val skinTones: List<String>)

/**
 * Emoji list from `assets/emoji.txt` (generated from Unicode's emoji-test.txt, in CLDR order).
 * Emojis the phone's font cannot draw are left out, so newer emojis appear only on newer phones.
 */
object EmojiData {

    /** Tabs after search and recent, with the emoji used as the tab label. */
    val groups = listOf(
        "smileys" to "😀",
        "nature" to "🐻",
        "food" to "🍔",
        "activity" to "⚽",
        "travel" to "🚗",
        "objects" to "💡",
        "symbols" to "❤️",
        "flags" to "🏁",
    )

    @Volatile
    private var all: List<Emoji>? = null

    fun load(context: Context): List<Emoji> {
        all?.let { return it }
        synchronized(this) {
            all?.let { return it }
            val paint = Paint()
            val list = context.assets.open("emoji.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.filter { it.isNotEmpty() && !it.startsWith("#") }
                    .mapNotNull { line ->
                        val parts = line.split('|')
                        if (parts.size < 3) return@mapNotNull null
                        val text = parts[1]
                        if (!paint.hasGlyph(text)) return@mapNotNull null
                        val tones = parts.getOrNull(3).orEmpty().split(' ').filter { it.isNotEmpty() && paint.hasGlyph(it) }
                        Emoji(parts[0], text, parts[2], tones)
                    }
                    .toList()
            }
            all = list
            return list
        }
    }

    fun inGroup(context: Context, group: String) = load(context).filter { it.group == group }

    /** Emojis whose name contains every word of [query] (English names, e.g. "heart", "smile"). */
    fun search(context: Context, query: String): List<Emoji> {
        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return load(context).filter { e -> words.all { w -> e.name.contains(w) } }.take(60)
    }

    // ------------------------------------------------------------ recent

    private const val PREFS = "barta_emoji"
    private const val RECENT = "recent"
    private const val MAX_RECENT = 36

    fun recent(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(RECENT, "")!!
            .split('\n')
            .filter { it.isNotEmpty() }

    fun addRecent(context: Context, emoji: String) {
        val list = (listOf(emoji) + recent(context).filter { it != emoji }).take(MAX_RECENT)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(RECENT, list.joinToString("\n")).apply()
    }

    /** The emoji (with variants) for a recent entry, when it is in the list. */
    fun find(context: Context, text: String): Emoji? = load(context).firstOrNull { it.text == text }
}
