package com.barta.keyboard.language

/** The languages the space-bar swipe cycles through, in order. */
object LanguageRegistry {
    val all: List<InputLanguage> = listOf(EnglishLanguage, BanglaProbhatLanguage)

    fun byId(id: String?): InputLanguage = all.firstOrNull { it.id == id } ?: all.first()

    /** The next (direction > 0) or previous (direction < 0) language, wrapping around. */
    fun neighbour(current: InputLanguage, direction: Int): InputLanguage {
        val i = all.indexOf(current).coerceAtLeast(0)
        val step = if (direction >= 0) 1 else -1
        return all[(i + step + all.size) % all.size]
    }
}
