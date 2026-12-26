package com.cybermusa.nexboard.language

import com.cybermusa.nexboard.settings.BanglaTyping
import com.cybermusa.nexboard.settings.KeyboardSettings

object LanguageRegistry {
    val all: List<InputLanguage> = listOf(EnglishLanguage, BanglaProbhatLanguage, BanglaPhoneticLanguage)

    fun byId(id: String?): InputLanguage = all.firstOrNull { it.id == id } ?: all.first()

    /** The languages the space-bar swipe cycles through, in order: English and the chosen Bangla. */
    fun chosen(settings: KeyboardSettings): List<InputLanguage> =
        all.filter {
            when (it) {
                BanglaProbhatLanguage -> settings.banglaTyping != BanglaTyping.PHONETIC
                BanglaPhoneticLanguage -> settings.banglaTyping != BanglaTyping.PROBHAT
                else -> true
            }
        }

    /** The language in use. When its way of typing Bangla was switched off, the other one. */
    fun current(settings: KeyboardSettings): InputLanguage {
        val saved = byId(settings.languageId)
        val chosen = chosen(settings)
        return if (saved in chosen) saved else chosen.last()
    }

    /** The next (direction > 0) or previous (direction < 0) of [languages], wrapping around. */
    fun neighbour(languages: List<InputLanguage>, current: InputLanguage, direction: Int): InputLanguage {
        val i = languages.indexOf(current).coerceAtLeast(0)
        val step = if (direction >= 0) 1 else -1
        return languages[(i + step + languages.size) % languages.size]
    }
}
