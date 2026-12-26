package com.cybermusa.nexboard.ai

import android.content.Context
import java.io.File

/** What the AI returns: the text, and its Bangla meaning when the text is not Bangla. */
data class AiResult(
    val message: String,
    val meaningBn: String = "",
    val language: String = "",
    val model: String = "",
    val elapsedMs: Long = 0,
    /** For the timing log: which models were asked, and how each try went. */
    val tries: String = "",
)

/** An error to show to the user as it is (plain English). [tries]: see [AiResult.tries]. */
class AiException(message: String, val tries: String = "") : Exception(message)

/** The form of a reply. */
enum class Reply {
    /** One text. */
    TEXT,
    /**
     * A message as a list of paragraphs, joined with empty lines. Asked for one text, the
     * fast models write everything as one block, whatever the rules say (seen 2026-12-22).
     */
    PARAGRAPHS,
    /** One text and its Bangla meaning ([AiResult.meaningBn]); only when it is shown, because it doubles the work. */
    WITH_MEANING,
}

/**
 * One AI service. Calls block: run them off the main thread. Add a provider by writing a class
 * and a value in [AiProviderId]; the keyboard only talks to this interface.
 */
interface AiProvider {
    /** [system] is the system prompt from [AiPrompts.system]. */
    fun fromAudio(audio: File, mimeType: String, system: String, task: String, reply: Reply): AiResult

    fun fromText(system: String, prompt: String, reply: Reply = Reply.TEXT): AiResult

    /** Opens the connection ahead of the real call (while the user is still speaking). */
    fun warmUp() = Unit

    companion object {
        /** Where a Gemini key is made. */
        const val GEMINI_KEY_PAGE = "https://aistudio.google.com/apikey"

        fun create(context: Context): AiProvider = when (AiSettings.get(context).provider) {
            AiProviderId.GEMINI -> GeminiProvider(SecureStore.get(context), AiSettings.get(context))
        }
    }
}
