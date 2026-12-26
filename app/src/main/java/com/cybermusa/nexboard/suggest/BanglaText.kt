package com.cybermusa.nexboard.suggest

import java.text.Normalizer
import java.util.Locale

/**
 * One spelling form for every word (spec D2), used when loading the word and pair lists, for the
 * typed prefix, when learning, and for every lookup. `tools/build_wordlists.py` applies the same
 * rules on the PC.
 *
 * - Unicode NFC: ড় ঢ় য় stay letter + nukta (NFC never composes them, and decomposes the single
 *   code points other keyboards type), ো and ৌ become one code point each.
 * - One apostrophe: ’ ‘ become '.
 * - Lookup keys (not the stored word) also drop ZWJ / ZWNJ and are lower case, so text typed by
 *   other keyboards still matches.
 */
object BanglaText {

    private const val ZWNJ = '\u200C'
    private const val ZWJ = '\u200D'

    /** The stored and shown form of [word]. */
    fun normalize(word: String): String {
        val n = if (Normalizer.isNormalized(word, Normalizer.Form.NFC)) word else Normalizer.normalize(word, Normalizer.Form.NFC)
        return if (n.indexOf('’') < 0 && n.indexOf('‘') < 0) n else n.replace('’', '\'').replace('‘', '\'')
    }

    /** The lookup key of [word]: normalized, lower case, without ZWJ / ZWNJ. */
    fun key(word: String): String {
        val n = normalize(word).lowercase(Locale.ROOT)
        return if (n.indexOf(ZWJ) < 0 && n.indexOf(ZWNJ) < 0) n else n.filter { it != ZWJ && it != ZWNJ }
    }
}
