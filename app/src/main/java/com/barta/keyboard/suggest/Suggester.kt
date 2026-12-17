package com.barta.keyboard.suggest

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * Picks the suggestions for the strip: completions of the word being typed, or next words after a
 * space. Built-in word lists give the start; the user's own words and word pairs push their
 * choices up. No autocorrect: a suggestion is only used when tapped.
 */
class Suggester(context: Context) {

    private val app = context.applicationContext
    private val lists = ConcurrentHashMap<String, WordList>()
    val user = UserDictionary.get(app)

    init {
        // Load both lists in the background so the first keystrokes are not slowed down.
        Thread {
            for (lang in listOf("bn", "en")) runCatching { lists[lang] = WordList.load(app, lang) }
        }.start()
    }

    /**
     * Up to [MAX] suggestions, best first. [keyboardLang] decides the language when nothing is
     * typed yet ("bn" or "en").
     */
    fun suggest(ctx: WordContext, keyboardLang: String, personalized: Boolean, nextWord: Boolean): List<String> {
        val prefix = ctx.prefix
        val prev = ctx.previous
        if (prefix.isEmpty()) {
            if (!nextWord || !personalized || prev == null) return emptyList()
            return user.next(WordText.lang(prev), prev, MAX).map { it.first }
        }
        val lang = WordText.lang(prefix)
        val key = prefix.lowercase()
        val scores = HashMap<String, Long>()
        lists[lang]?.complete(key, 60)?.forEach { (word, rank) ->
            scores[word.lowercase()] = maxOf(scores[word.lowercase()] ?: 0, baseScore(rank))
        }
        if (personalized) {
            user.wordsStartingWith(lang, key, 40).forEach { (word, count) ->
                val rank = lists[lang]?.rank(word) ?: -1
                scores[word] = (if (rank >= 0) baseScore(rank) else 0) + count * USER_WEIGHT
            }
            if (prev != null) {
                user.next(lang, prev, 40).forEach { (word, count) ->
                    if (word.startsWith(key)) scores[word] = (scores[word] ?: 0) + count * PAIR_WEIGHT
                }
            }
        }
        scores.remove(key)
        val display = HashMap<String, String>()
        lists[lang]?.complete(key, 60)?.forEach { (word, _) -> display[word.lowercase()] = word }
        return scores.entries
            .sortedByDescending { it.value }
            .take(MAX)
            .map { matchCase(prefix, display[it.key] ?: it.key) }
    }

    /** Called when a word is finished or a suggestion is picked, only where learning is allowed. */
    fun learn(word: String, previous: String?) = user.learn(word, previous)

    private fun baseScore(rank: Int): Long = 1_000_000L / (rank + 100)

    /** "Hel" → "Hello", "HEL" → "HELLO"; Bangla has no case. */
    private fun matchCase(prefix: String, word: String): String = when {
        prefix.length > 1 && prefix.all { !it.isLetter() || it.isUpperCase() } && prefix.any { it.isLetter() } -> word.uppercase()
        prefix[0].isUpperCase() -> word.replaceFirstChar { it.uppercaseChar() }
        else -> word
    }

    companion object {
        const val MAX = 18
        private const val USER_WEIGHT = 3_000L
        private const val PAIR_WEIGHT = 20_000L
    }
}
