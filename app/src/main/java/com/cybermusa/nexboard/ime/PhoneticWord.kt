package com.cybermusa.nexboard.ime

import com.cybermusa.nexboard.language.BanglaPhonetic

/**
 * The word being typed with English letters (phonetic Bangla): the letters typed, and the Bangla
 * shown for them in the text box (as composing text, underlined by most apps).
 */
class PhoneticWord {

    private val typed = StringBuilder()
    private var before: Char? = null

    /** The Bangla in the text box now. */
    var shown = ""
        private set

    /** The English letters typed. */
    val letters: String get() = typed.toString()

    val isActive: Boolean get() = typed.isNotEmpty()

    /** Adds a letter; [before] is the character in front of the word, used when this letter starts it. */
    fun add(letter: Char, before: Char?): String {
        if (typed.isEmpty()) this.before = before
        typed.append(letter)
        return convert()
    }

    /** ⌫: takes letters back until the Bangla changes ("bhalo" → ভাল needs two: the o is not seen). */
    fun removeLast(): String {
        val was = shown
        while (typed.isNotEmpty()) {
            typed.setLength(typed.length - 1)
            if (convert() != was) break
        }
        return shown
    }

    fun clear() {
        typed.setLength(0)
        shown = ""
    }

    private fun convert(): String {
        shown = BanglaPhonetic.convert(typed.toString(), before)
        return shown
    }
}
