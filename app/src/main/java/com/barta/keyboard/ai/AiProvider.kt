package com.barta.keyboard.ai

import android.content.Context
import java.io.File

/** What the AI returns: the text, and its Bangla meaning when the text is not Bangla. */
data class AiResult(
    val message: String,
    val meaningBn: String = "",
    val language: String = "",
    val model: String = "",
    val elapsedMs: Long = 0,
)

/** An error to show to the user as it is (plain English). */
class AiException(message: String) : Exception(message)

/**
 * One AI service. Calls block: run them off the main thread. Add a provider by writing a class
 * and a value in [AiProviderId]; the keyboard only talks to this interface.
 */
interface AiProvider {
    /**
     * [system] is the system prompt from [AiPrompts.system]. [withMeaning]: also write the
     * Bangla meaning ([AiResult.meaningBn]); only when it is shown, because it doubles the work.
     */
    fun fromAudio(audio: File, mimeType: String, system: String, task: String, withMeaning: Boolean = false): AiResult

    fun fromText(system: String, prompt: String, withMeaning: Boolean = false): AiResult

    /** Opens the connection ahead of the real call (while the user is still speaking). */
    fun warmUp() = Unit

    companion object {
        fun create(context: Context): AiProvider = when (AiSettings.get(context).provider) {
            AiProviderId.GEMINI -> GeminiProvider(SecureStore.get(context), AiSettings.get(context))
        }
    }
}
