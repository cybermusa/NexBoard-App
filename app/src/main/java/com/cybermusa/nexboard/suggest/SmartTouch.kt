package com.cybermusa.nexboard.suggest

/** Words in order with running totals of their weights: how much of the typing goes on in a given way. */
class LetterIndex private constructor(private val keys: Array<String>, private val sums: DoubleArray) {

    /** The total weight of the words that start with [prefix]. */
    fun weight(prefix: String): Double = sums[lowerBound(prefix + '\uFFFF')] - sums[lowerBound(prefix)]

    private fun lowerBound(key: String): Int {
        var lo = 0
        var hi = keys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (keys[mid] < key) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        fun of(entries: List<Pair<String, Double>>): LetterIndex {
            val sorted = entries.sortedBy { it.first }
            val sums = DoubleArray(sorted.size + 1)
            sorted.forEachIndexed { i, e -> sums[i + 1] = sums[i] + e.second }
            return LetterIndex(Array(sorted.size) { sorted[it].first }, sums)
        }
    }
}

/**
 * Smart touch: a press near the edge of a letter key goes to the neighbouring letter when the word
 * typed so far very likely goes on with that one. A press in the middle of a key is never changed.
 */
object SmartTouch {
    /** The neighbour must be this many times more likely than the letter pressed. */
    private const val RATIO = 4.0
    /** And not merely the least unlikely of two rare ones. */
    private const val FLOOR = 150.0

    /** The letter meant: [hit], or one of the [near] letters. [prefix] is what is typed so far, lower case. */
    fun pick(prefix: String, hit: Char, near: List<Char>, weight: (String) -> Double): Char {
        if (prefix.isEmpty() || near.isEmpty()) return hit
        var best = hit
        var bar = maxOf(weight(prefix + hit) * RATIO, FLOOR)
        for (letter in near) {
            val w = weight(prefix + letter)
            if (w > bar) {
                best = letter
                bar = w
            }
        }
        return best
    }
}

/** Bangla words the way they are typed in English letters, for phonetic typing and Banglish. */
object BanglaLatin {

    private val VOWELS = mapOf(
        'অ' to "o", 'আ' to "a", 'ই' to "i", 'ঈ' to "i", 'উ' to "u", 'ঊ' to "u", 'ঋ' to "ri",
        'এ' to "e", 'ঐ' to "oi", 'ও' to "o", 'ঔ' to "ou",
    )
    private val SIGNS = mapOf(
        'া' to "a", 'ি' to "i", 'ী' to "i", 'ু' to "u", 'ূ' to "u", 'ৃ' to "ri",
        'ে' to "e", 'ৈ' to "oi", 'ো' to "o", 'ৌ' to "ou",
    )
    /** First as Avro spells it, second as people often type it in chat. */
    private val CONSONANTS: Map<Char, Pair<String, String>> = mapOf(
        'ক' to ("k" to "k"), 'খ' to ("kh" to "kh"), 'গ' to ("g" to "g"), 'ঘ' to ("gh" to "gh"), 'ঙ' to ("ng" to "ng"),
        'চ' to ("c" to "ch"), 'ছ' to ("ch" to "s"), 'জ' to ("j" to "j"), 'ঝ' to ("jh" to "jh"), 'ঞ' to ("n" to "n"),
        'ট' to ("t" to "t"), 'ঠ' to ("th" to "th"), 'ড' to ("d" to "d"), 'ঢ' to ("dh" to "dh"), 'ণ' to ("n" to "n"),
        'ত' to ("t" to "t"), 'থ' to ("th" to "th"), 'দ' to ("d" to "d"), 'ধ' to ("dh" to "dh"), 'ন' to ("n" to "n"),
        'প' to ("p" to "p"), 'ফ' to ("f" to "ph"), 'ব' to ("b" to "b"), 'ভ' to ("bh" to "v"), 'ম' to ("m" to "m"),
        'য' to ("j" to "z"), 'র' to ("r" to "r"), 'ল' to ("l" to "l"), 'শ' to ("sh" to "s"), 'ষ' to ("sh" to "s"),
        'স' to ("s" to "sh"), 'হ' to ("h" to "h"), '\u09DC' to ("r" to "r"), '\u09DD' to ("rh" to "r"), '\u09DF' to ("y" to "y"),
        'ৎ' to ("t" to "t"),
    )
    private const val HASANT = '্'
    private const val NUKTA = '়'

    /** The ways [word] is likely typed; empty when it is not Bangla. */
    fun spellings(word: String): List<String> {
        val out = LinkedHashSet<String>(4)
        for (chat in listOf(false, true)) {
            for (inner in listOf(true, false)) out += spell(word, chat, inner) ?: return emptyList()
        }
        return out.toList()
    }

    /** [inner]: also sound the unwritten vowel before a last consonant, কেমন "kemon" (করল stays "korl"). */
    private fun spell(word: String, chat: Boolean, inner: Boolean): String? {
        val out = StringBuilder()
        var i = 0
        while (i < word.length) {
            var c = word[i]
            // ড় ঢ় য় may be stored as the letter and a dot.
            if (i + 1 < word.length && word[i + 1] == NUKTA) {
                c = when (c) { 'ড' -> '\u09DC'; 'ঢ' -> '\u09DD'; 'য' -> '\u09DF'; else -> c }
                i++
            }
            val consonant = CONSONANTS[c]
            if (consonant != null) {
                // য-ফলা is typed "y".
                val yPhola = c == 'য' && i > 0 && word[i - 1] == HASANT
                out.append(if (yPhola) "y" else if (chat) consonant.second else consonant.first)
                // The first syllable's unwritten vowel is heard and typed: করে "kore".
                val next = word.getOrNull(i + 1)
                if (next != null && next in CONSONANTS) {
                    val last = i + 2 == word.length || (i + 3 == word.length && word[i + 2] == NUKTA)
                    if (out.none { it in "aeiou" } || (inner && last)) out.append('o')
                }
            } else {
                out.append(
                    VOWELS[c] ?: SIGNS[c] ?: when (c) {
                        'ং' -> "ng"
                        'ঃ' -> "h"
                        HASANT, 'ঁ', '\u200C', '\u200D' -> ""
                        else -> return null
                    },
                )
            }
            i++
        }
        return out.toString().takeIf { it.isNotEmpty() }
    }
}
