package com.cybermusa.nexboard.suggest

/**
 * Splits text into the words and word pairs NexBoard learns (spec D4 step 1 and D8), by the same
 * rules as the typing path:
 * - a word is a run of word characters ([WordText.isWordChar]) with apostrophes only between
 *   letters;
 * - a word touching a digit, @, /, _, #, :, \ or a dot inside a token is dropped, and it breaks the
 *   pair chain;
 * - a pair is two words with only spaces between them; any other character (punctuation, a new
 *   line, । ? !) breaks the chain.
 * `tools/build_wordlists.py` follows the same rules.
 */
object TextLearner {

    /** Every learnable word in [text] with the word before it (or null). */
    fun extract(text: CharSequence): List<Pair<String, String?>> {
        val out = ArrayList<Pair<String, String?>>()
        var prev: String? = null
        var i = 0
        val n = text.length
        var onlySpacesSincePrev = true
        while (i < n) {
            val c = text[i]
            if (WordText.isWordChar(c) && !(c == '\u200C' || c == '\u200D')) {
                // Read one word.
                val start = i
                while (i < n && (WordText.isWordChar(text[i]) || innerApostrophe(text, i))) i++
                val word = text.substring(start, i)
                val glued = (start > 0 && glue(text, start - 1)) || (i < n && glue(text, i))
                if (glued || !WordText.learnable(word)) {
                    prev = null
                } else {
                    out += word to (if (onlySpacesSincePrev) prev else null)
                    prev = word
                }
                onlySpacesSincePrev = true
                continue
            }
            if (c != ' ' && c != '\t' && c != '\u00A0') onlySpacesSincePrev = false
            if (!onlySpacesSincePrev) prev = null
            i++
        }
        return out
    }

    private fun innerApostrophe(s: CharSequence, i: Int): Boolean {
        val c = s[i]
        if (c != '\'' && c != '’') return false
        return i > 0 && i + 1 < s.length && s[i - 1].isLetter() && s[i + 1].isLetter()
    }

    /** True when [s][i] glues a word into a token (number, email, link, tag, time). */
    private fun glue(s: CharSequence, i: Int): Boolean {
        val c = s[i]
        if (c.isDigit() || c == '@' || c == '/' || c == '_' || c == '#' || c == ':' || c == '\\') return true
        // A dot inside a token ("example.com", "e.g"), not a full stop before a space or the end.
        if (c == '.') {
            val before = i > 0 && !s[i - 1].isWhitespace()
            val after = i + 1 < s.length && !s[i + 1].isWhitespace() && s[i + 1] != '.'
            return before && after
        }
        return false
    }
}
