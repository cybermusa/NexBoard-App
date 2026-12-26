package com.cybermusa.nexboard.suggest

/** The word being typed and the word before it, read from the text before the cursor. */
data class WordContext(
    /** Letters (or email/phone token) typed so far of the current word ("" right after a space). */
    val prefix: String,
    /** The previous word in the same sentence, or null. */
    val previous: String?,
)

/** Finding words, email addresses, and phone numbers in text. Works for Bangla and English. */
object WordText {

    fun isWordChar(c: Char): Boolean {
        if (Character.isLetter(c)) return true
        if (c == '‌' || c == '‍') return true
        return when (Character.getType(c).toByte()) {
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
            else -> false
        }
    }

    fun isBangla(word: String) = word.any { it in 'ঀ'..'৿' }

    fun lang(word: String) = if (isBangla(word)) "bn" else "en"

    fun isEmailChar(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '.' || c == '_' || c == '-' || c == '+' || c == '@'

    /** Complete email address, e.g. user.name123@gmail.com. */
    fun isEmail(word: String): Boolean {
        if (word.length !in 5..MAX_EMAIL) return false
        val at = word.indexOf('@')
        if (at <= 0 || at != word.lastIndexOf('@') || at >= word.length - 3) return false
        val local = word.substring(0, at)
        val domain = word.substring(at + 1)
        if (local.startsWith('.') || local.endsWith('.') || local.contains("..")) return false
        if (!local.all { isEmailChar(it) && it != '@' }) return false
        val lastDot = domain.lastIndexOf('.')
        if (lastDot <= 0 || lastDot >= domain.length - 2 || domain.contains("..")) return false
        if (!domain.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == '-' }) return false
        val tld = domain.substring(lastDot + 1)
        return tld.length >= 2 && tld.all { it in 'a'..'z' || it in 'A'..'Z' }
    }

    /** Complete phone number (7 to 15 ASCII digits, optional leading '+'), excluding short codes/OTPs. */
    fun isPhoneNumber(word: String): Boolean {
        if (word.isEmpty()) return false
        val digits = if (word[0] == '+') word.substring(1) else word
        return digits.length in 7..15 && digits.all { it in '0'..'9' }
    }

    fun isEmailOrPhone(word: String): Boolean = isEmail(word) || isPhoneNumber(word)

    /** Phone number being typed: at least 2 chars starting with '+' or digit, all remaining ASCII digits. */
    fun isPhonePrefix(token: String): Boolean {
        if (token.length !in 2..16) return false
        val start = if (token[0] == '+') 1 else 0
        if (start >= token.length) return false
        return (start until token.length).all { token[it] in '0'..'9' }
    }

    /** Alphanumeric username/email local-part prefix (e.g. musa123, cyber.musa), excluding plain sentence dots. */
    private fun isHandlePrefix(token: String): Boolean {
        if (token.length !in 2..MAX_EMAIL) return false
        if (token.endsWith('.')) return false
        if (!token[0].isLetterOrDigit()) return false
        var hasAsciiLetter = false
        var hasHandleChar = false
        for (c in token) {
            when {
                c in 'a'..'z' || c in 'A'..'Z' -> hasAsciiLetter = true
                c in '0'..'9' || c == '.' || c == '_' || c == '-' || c == '+' -> hasHandleChar = true
                else -> return false
            }
        }
        return hasAsciiLetter && hasHandleChar
    }

    /**
     * Reads the current word (or email/phone token) and the word before it.
     * Links (containing /, :, \, #) return null so URLs are not polluted into suggestions.
     */
    fun context(before: CharSequence): WordContext? {
        var t = before.length
        while (t > 0 && !before[t - 1].isWhitespace()) t--
        val token = before.substring(t)
        if (token.isNotEmpty() && token.length <= MAX_EMAIL && token.none { it == '/' || it == ':' || it == '\\' || it == '#' }) {
            if (token.indexOf('@') > 0 && token.all { isEmailChar(it) }) {
                return WordContext(token, null)
            }
            if (isPhonePrefix(token)) {
                return WordContext(token, null)
            }
            if (isHandlePrefix(token)) {
                return WordContext(token, null)
            }
        }

        var i = before.length
        while (i > 0 && isPartOfWord(before, i - 1)) i--
        val prefix = before.substring(i)
        if (i > 0 && isTokenGlue(before[i - 1])) return null
        if (prefix.length > MAX_WORD) return null

        // The previous word: only across spaces (not across . ? ! । , or a new line).
        var j = i
        while (j > 0 && before[j - 1] == ' ') j--
        if (j == i) return WordContext(prefix, null)
        var k = j
        while (k > 0 && isPartOfWord(before, k - 1)) k--
        if (k == j || (k > 0 && isTokenGlue(before[k - 1]))) return WordContext(prefix, null)
        return WordContext(prefix, before.substring(k, j))
    }

    private fun isPartOfWord(s: CharSequence, idx: Int) = isWordChar(s[idx]) || isInnerApostrophe(s, idx)

    /** Learnable entries: regular words, complete email addresses, and complete phone numbers (no OTPs). */
    fun learnable(word: String): Boolean =
        (word.length in 1..MAX_WORD && word.all { isWordChar(it) || it == '\'' } && isWordChar(word[0])) ||
            isEmail(word) ||
            isPhoneNumber(word)

    private fun isInnerApostrophe(s: CharSequence, idx: Int) =
        s[idx] == '\'' && idx > 0 && idx + 1 < s.length && s[idx - 1].isLetter() && s[idx + 1].isLetter()

    private fun isTokenGlue(c: Char) = c.isDigit() || c == '@' || c == '/' || c == '_' || c == '.' || c == '#' || c == ':' || c == '\\'

    const val MAX_WORD = 30
    const val MAX_EMAIL = 64
}
