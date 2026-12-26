package com.cybermusa.nexboard.ai

/**
 * Shows the user what a Vietnamese client will read: a separate, literal Vietnamese → English
 * translation by the AI, of the Vietnamese text only. (Google Cloud Translation was dropped: it
 * needs a paid account.) Blocking: call off the main thread.
 */
object VietnameseCheck {

    /** Letters only Vietnamese uses (ă ơ ư đ and the stacked tone marks). */
    val VI_LETTERS = Regex("[ăơưđĂƠƯĐạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ]")

    fun looksVietnamese(text: String) = VI_LETTERS.containsMatchIn(text)

    fun toEnglish(provider: AiProvider, vietnamese: String): Result<String> = runCatching {
        provider.fromText(AiPrompts.viCheckSystem(), AiPrompts.viCheck(vietnamese)).message
            .ifBlank { throw AiException("The AI gave an empty translation.") }
    }
}
