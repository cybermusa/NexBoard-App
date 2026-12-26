package com.cybermusa.nexboard.suggest

import android.content.Context
import org.json.JSONObject

/**
 * The user's text shortcuts ("adr" → the whole address), in a preferences file of their own on
 * this phone, so "Reset to defaults" leaves them alone.
 */
class TextShortcuts(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Shortcut (lower case) → text, in the order of the shortcuts. */
    fun all(): Map<String, String> {
        val json = runCatching { JSONObject(prefs.getString(KEY, null) ?: "{}") }.getOrDefault(JSONObject())
        return json.keys().asSequence().sorted().associateWith { json.getString(it) }
    }

    /** The text for the word just typed, or null when it is no shortcut. */
    fun expansion(typed: String): String? {
        if (typed.length !in MIN_KEY..MAX_KEY) return null
        return all()[typed.lowercase()]
    }

    fun put(shortcut: String, text: String) = save(all() + (shortcut.lowercase() to text))

    fun remove(shortcut: String) = save(all() - shortcut)

    private fun save(map: Map<String, String>) {
        prefs.edit().putString(KEY, JSONObject(map).toString()).apply()
    }

    companion object {
        private const val FILE = "barta_shortcuts"
        private const val KEY = "shortcuts"
        const val MIN_KEY = 2
        const val MAX_KEY = 20

        /** A shortcut is one short word: no spaces. */
        fun isValidKey(shortcut: String): Boolean =
            shortcut.length in MIN_KEY..MAX_KEY && shortcut.none { it.isWhitespace() }
    }
}
