package com.barta.keyboard.ai

import android.content.Context
import android.content.SharedPreferences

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

    private val sp = prefs(context)

    var provider: AiProviderId
        get() = AiProviderId.entries.firstOrNull { it.name == sp.getString(K_PROVIDER, null) } ?: AiProviderId.GEMINI
        set(v) = sp.edit().putString(K_PROVIDER, v.name).apply()

    /** A saved old default counts as "not set", so it moves to the new default. */
    var model: String
        get() = (sp.getString(K_MODEL, null) ?: "").takeUnless { it == OLD_DEFAULT_MODEL }.orEmpty().ifBlank { DEFAULT_MODEL }
        set(v) = sp.edit().putString(K_MODEL, v.trim().removePrefix("models/")).apply()

    /** Used when the main model is busy. */
    var fallbackModel: String
        get() = sp.getString(K_FALLBACK, null).takeUnless { it == OLD_DEFAULT_FALLBACK } ?: DEFAULT_FALLBACK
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
        const val K_PROVIDER = "provider"
        const val K_MODEL = "model"
        const val K_FALLBACK = "fallback_model"
        const val K_STYLE = "style_guide"
        const val K_EXAMPLES = "examples"
        private const val K_VOICE_MODE = "voice_mode"

        /**
         * Gemini 3.5 Flash-Lite (changed 2026-12-19). With it set on the S25, voice and AI
         * answered in 2–3 s, about 10× faster than the old "gemini-flash-lite-latest" alias.
         */
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        /** Gemini 3.8 Flash, Google's newest stable Flash (2026-12-19): used when Flash-Lite is busy. */
        const val DEFAULT_FALLBACK = "gemini-3.8-flash"

        /** The defaults before 2026-12-19, moved to the new ones when found saved. */
        private const val OLD_DEFAULT_MODEL = "gemini-flash-lite-latest"
        private const val OLD_DEFAULT_FALLBACK = "gemini-flash-latest"

        /** The user's style for messages to clients (English and Vietnamese). */
        val DEFAULT_STYLE = """
            - I help clients recover hacked, disabled or locked social media accounts.
            - Tone: calm, polite, professional and reassuring. The client is often stressed.
            - Simple, clear wording, because many clients are not native speakers.
            - Short paragraphs. No emojis. No sign-off at the end (these are chat messages).
            - Start with "Hi <name>," only when I mention the client's name.
            - Never promise a guaranteed result or an exact time unless I said it.
        """.trimIndent()

        fun prefs(context: Context): SharedPreferences =
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

        @Volatile
        private var instance: AiSettings? = null

        fun get(context: Context): AiSettings =
            instance ?: synchronized(this) {
                instance ?: AiSettings(context).also { instance = it }
            }
    }
}
