package com.barta.keyboard.ai

import android.content.Context

/** The voice button's output language. */
enum class VoiceMode(val label: String, val language: String) {
    BN("বাংলা", "Bangla"),
    EN("EN", "English"),
    VI("VI", "Vietnamese"),
}

/**
 * How voice typing turns speech into text.
 * - PHONE: the phone's own speech recognition writes the words, then the AI fixes the text (fast).
 * - AI_AUDIO: the whole recording goes to the AI (slower, often more accurate).
 */
enum class VoiceEngine { PHONE, AI_AUDIO }

/** Which AI service answers. Only Gemini for now; a new provider is a new class plus a value here. */
enum class AiProviderId(val label: String) { GEMINI("Gemini") }

/**
 * Voice and AI settings that are not secret (model names, style guide, last voice mode).
 * Keys are in [SecureStore], never here.
 */
class AiSettings private constructor(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var provider: AiProviderId
        get() = AiProviderId.entries.firstOrNull { it.name == sp.getString(K_PROVIDER, null) } ?: AiProviderId.GEMINI
        set(v) = sp.edit().putString(K_PROVIDER, v.name).apply()

    var model: String
        get() = (sp.getString(K_MODEL, null) ?: "").ifBlank { DEFAULT_MODEL }
        set(v) = sp.edit().putString(K_MODEL, v.trim().removePrefix("models/")).apply()

    /** Used when the main model is busy. */
    var fallbackModel: String
        get() = sp.getString(K_FALLBACK, null) ?: DEFAULT_FALLBACK
        set(v) = sp.edit().putString(K_FALLBACK, v.trim().removePrefix("models/")).apply()

    var styleGuide: String
        get() = sp.getString(K_STYLE, null) ?: DEFAULT_STYLE
        set(v) = sp.edit().putString(K_STYLE, v).apply()

    var examples: String
        get() = sp.getString(K_EXAMPLES, "") ?: ""
        set(v) = sp.edit().putString(K_EXAMPLES, v).apply()

    /** Starts on বাংলা and remembers the last choice. */
    var voiceMode: VoiceMode
        get() = VoiceMode.entries.firstOrNull { it.name == sp.getString(K_VOICE_MODE, null) } ?: VoiceMode.BN
        set(v) = sp.edit().putString(K_VOICE_MODE, v.name).apply()

    var voiceEngine: VoiceEngine
        get() = VoiceEngine.entries.firstOrNull { it.name == sp.getString(K_VOICE_ENGINE, null) } ?: VoiceEngine.PHONE
        set(v) = sp.edit().putString(K_VOICE_ENGINE, v.name).apply()

    companion object {
        const val K_VOICE_ENGINE = "voice_engine"
        private const val FILE = "barta_ai"
        private const val K_PROVIDER = "provider"
        private const val K_MODEL = "model"
        private const val K_FALLBACK = "fallback_model"
        private const val K_STYLE = "style_guide"
        private const val K_EXAMPLES = "examples"
        private const val K_VOICE_MODE = "voice_mode"

        /** Google's alias for its newest Flash-Lite model: fast and rarely overloaded. */
        const val DEFAULT_MODEL = "gemini-flash-lite-latest"
        /** Bigger Flash model, used when Flash-Lite is busy. */
        const val DEFAULT_FALLBACK = "gemini-flash-latest"

        /** The user's style for messages to clients (English and Vietnamese). */
        val DEFAULT_STYLE = """
            - I help clients recover hacked, disabled or locked social media accounts.
            - Tone: calm, polite, professional and reassuring. The client is often stressed.
            - Simple, clear wording, because many clients are not native speakers.
            - Short paragraphs. No emojis. No sign-off at the end (these are chat messages).
            - Start with "Hi <name>," only when I mention the client's name.
            - Never promise a guaranteed result or an exact time unless I said it.
        """.trimIndent()

        @Volatile
        private var instance: AiSettings? = null

        fun get(context: Context): AiSettings =
            instance ?: synchronized(this) {
                instance ?: AiSettings(context).also { instance = it }
            }
    }
}
