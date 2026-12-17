package com.barta.keyboard.suggest

import android.content.Context

/**
 * A built-in word list (assets/words_<lang>.txt, most frequent first), searchable by prefix.
 * English keys are lower case, so "i" finds "I".
 */
class WordList private constructor(private val keys: Array<String>, private val words: Array<String>, private val ranks: IntArray) {

    /** Up to [limit] words starting with [prefix] (lower-cased for English), most frequent first. */
    fun complete(prefix: String, limit: Int): List<Pair<String, Int>> {
        if (prefix.isEmpty()) return emptyList()
        var lo = 0
        var hi = keys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (keys[mid] < prefix) lo = mid + 1 else hi = mid
        }
        val found = ArrayList<Pair<String, Int>>()
        var i = lo
        while (i < keys.size && keys[i].startsWith(prefix)) {
            found += words[i] to ranks[i]
            i++
        }
        found.sortBy { it.second }
        return if (found.size > limit) found.subList(0, limit) else found
    }

    /** The word's rank (0 = most frequent), or -1 when it is not in the list. */
    fun rank(word: String): Int {
        val key = word.lowercase()
        var lo = 0
        var hi = keys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (keys[mid] < key) lo = mid + 1 else hi = mid
        }
        return if (lo < keys.size && keys[lo] == key) ranks[lo] else -1
    }

    companion object {
        fun load(context: Context, lang: String): WordList {
            val ranked = context.assets.open("words_$lang.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
            }
            val order = ranked.indices.sortedBy { ranked[it].lowercase() }
            return WordList(
                keys = Array(order.size) { ranked[order[it]].lowercase() },
                words = Array(order.size) { ranked[order[it]] },
                ranks = IntArray(order.size) { order[it] },
            )
        }
    }
}
