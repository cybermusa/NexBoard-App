package com.cybermusa.nexboard.suggest

import com.cybermusa.nexboard.language.AvroLexicon
import com.cybermusa.nexboard.language.BanglaPhonetic

/**
 * Autocorrect for English: the spelling a finished word should get, or null to leave it as typed.
 *
 * It is careful on purpose, because Banglish is typed on the same keys ("valo", "hobe"): only a
 * word the English list does not have is changed, only by one small typing slip, only into a
 * common word, and never when the letters spell a Bangla word.
 */
object AutoCorrect {

    /** Slips that need their own answer. None of the keys is an English word of its own. */
    private val FIXED = mapOf(
        "i" to "I", "im" to "I'm", "ive" to "I've", "dont" to "don't", "didnt" to "didn't",
        "doesnt" to "doesn't", "isnt" to "isn't", "wasnt" to "wasn't", "thats" to "that's",
        "youre" to "you're", "theyre" to "they're", "tommorow" to "tomorrow", "teh" to "the", "hte" to "the",
    )

    /** Everyday Banglish whose letter-by-letter Bangla is not the word meant. */
    private val CHAT = setOf("thik", "lage", "lagse", "hosse", "hocche", "hoise", "gese", "korsi", "parsi", "dekhsi", "bolsi", "bujhsi")

    private val ROWS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    /** How far each row starts to the right of the top one, in key widths. */
    private val OFFSET = listOf(0.0, 0.5, 1.5)
    private const val VOWELS = "aeiou"

    /** A correction must be among this many most frequent English words. */
    private const val COMMON = 20_000
    /** A neighbour-key slip is a weaker sign, so the word must be more common still. */
    private const val VERY_COMMON = 8_000
    /** Rarer Bangla spellings than this are chance matches ("plese"), not Banglish. */
    private const val BANGLA_COMMON = 25_000
    /** A previous word this common is taken as English even if it also spells Bangla ("to", "are"). */
    private const val SURELY_ENGLISH = 3_000

    /**
     * [typed]: the finished word. [previous]: the word before it in the same sentence, or null.
     * [english] and [bangla]: the built-in word lists. [isOwnWord]: a word the user has typed
     * before and so means. [isBlocked]: a word removed from suggestions.
     */
    fun correct(
        typed: String,
        previous: String?,
        english: WordList,
        bangla: WordList,
        isOwnWord: (String) -> Boolean,
        isBlocked: (String) -> Boolean,
    ): String? {
        if (typed.isEmpty() || !typed.all { it in 'a'..'z' || it in 'A'..'Z' }) return null
        val lower = typed.lowercase()
        val capital = typed[0].isUpperCase()
        // "NASA", "iPhone": written that way on purpose.
        if (typed.drop(1).any { it.isUpperCase() }) return null
        // A capital in the middle of a sentence is most likely a name.
        if (capital && previous != null && lower != "i" && lower !in FIXED) return null
        if (isOwnWord(lower)) return null
        // In a Banglish sentence nothing is touched.
        if (previous != null && looksBangla(previous, english, bangla)) return null

        FIXED[lower]?.let { fixed ->
            val result = if (capital) fixed.replaceFirstChar { it.uppercaseChar() } else fixed
            return result.takeIf { it != typed }
        }
        if (lower.length < 3 || english.rank(lower) >= 0 || spellsBangla(lower, bangla)) return null

        var best: String? = null
        var bestScore = Int.MAX_VALUE
        fun consider(candidate: String, weight: Int, limit: Int) {
            val rank = english.rank(candidate)
            if (rank < 0 || rank >= limit || isBlocked(candidate)) return
            // Names and the like are never put in by themselves.
            if (english.word(candidate) != candidate) return
            val score = (rank + 100) * weight
            if (score < bestScore) {
                bestScore = score
                best = candidate
            }
        }

        // Two letters swapped: "teh" → "the".
        for (i in 0 until lower.length - 1) {
            val c = lower.toCharArray()
            val t = c[i]; c[i] = c[i + 1]; c[i + 1] = t
            consider(String(c), 1, COMMON)
        }
        // Three letters are too few to guess from in any other way.
        if (lower.length >= 4) {
            // A letter too many, not the first.
            for (i in 1 until lower.length) {
                val doubled = lower[i] == lower[i - 1]
                consider(lower.removeRange(i, i + 1), if (doubled) 1 else 3, COMMON)
            }
            // A letter left out, not the first: "plese" → "please".
            for (i in 1..lower.length) {
                for (ch in 'a'..'z') consider(lower.substring(0, i) + ch + lower.substring(i), 2, COMMON)
            }
            // The key next to the right one, or a wrong vowel. The first letter is trusted:
            // "kemon" is not a slip for "lemon".
            for (i in 1 until lower.length) {
                for (ch in 'a'..'z') {
                    if (ch == lower[i]) continue
                    val vowel = lower.length >= 6 && ch in VOWELS && lower[i] in VOWELS
                    if (!vowel && !neighbours(ch, lower[i])) continue
                    consider(lower.substring(0, i) + ch + lower.substring(i + 1), 4, VERY_COMMON)
                }
            }
        }
        val found = best ?: return null
        return if (capital) found.replaceFirstChar { it.uppercaseChar() } else found
    }

    /** The letters are a Bangla word typed with English letters. */
    private fun spellsBangla(lower: String, bangla: WordList): Boolean =
        lower in AvroLexicon.WORDS || lower in CHAT ||
            bangla.rank(BanglaText.key(BanglaPhonetic.convert(lower))) in 0 until BANGLA_COMMON

    private fun looksBangla(word: String, english: WordList, bangla: WordList): Boolean {
        val lower = word.lowercase()
        if (!lower.all { it in 'a'..'z' }) return false
        val rank = english.rank(lower)
        return (rank < 0 || rank >= SURELY_ENGLISH) && spellsBangla(lower, bangla)
    }

    private fun neighbours(a: Char, b: Char): Boolean {
        val (rowA, xA) = place(a)
        val (rowB, xB) = place(b)
        val across = kotlin.math.abs(xA - xB)
        return when (kotlin.math.abs(rowA - rowB)) {
            0 -> across <= 1.0
            1 -> across < 1.0
            else -> false
        }
    }

    private fun place(c: Char): Pair<Int, Double> {
        val row = ROWS.indexOfFirst { c in it }
        return row to ROWS[row].indexOf(c) + OFFSET[row]
    }
}
