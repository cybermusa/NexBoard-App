package com.barta.keyboard.settings

import android.content.Context
import android.content.SharedPreferences

enum class FeedbackMode { SYSTEM, ON, OFF }

/**
 * How the key popup moves. QUICK (default): appears at once, a tiny grow and a tiny shrink, no fade.
 * The older v0.5.5 styles: smooth slow-down, steady, a small bounce, or a fade without growing.
 */
enum class PopupAnim { QUICK, SMOOTH, LINEAR, BOUNCE, FADE }

/** How long unpinned clipboard items are kept. */
enum class ClipKeep(val millis: Long) {
    HOUR(3_600_000L),
    DAY(86_400_000L),
    WEEK(7 * 86_400_000L),
    FOREVER(0L),
}

/**
 * Snapshot of the keyboard settings. The service reloads it every time the keyboard opens and
 * whenever a value changes. Later phases add their own fields here (suggestions, learning, sync…);
 * secret keys get their own encrypted store in phase 4 and never live in these preferences.
 */
data class KeyboardSettings(
    val numberRow: Boolean = true,
    val largeNumberRow: Boolean = false,
    val hideHints: Boolean = false,
    val heightPortrait: Int = 80,
    val heightLandscape: Int = 80,
    val alwaysShowEnter: Boolean = true,
    val longPressMs: Int = 230,
    val popupDismissMs: Int = 0,
    val popupAnimMs: Int = 70,
    val popupAnimStyle: PopupAnim = PopupAnim.QUICK,
    val spaceCursorDelayMs: Int = 1000,
    val spaceCursorSpeed: Int = 150,
    val vibration: FeedbackMode = FeedbackMode.SYSTEM,
    val sound: FeedbackMode = FeedbackMode.SYSTEM,
    val languageId: String = "en",
    val clipboardKeep: ClipKeep = ClipKeep.DAY,
    val showSuggestions: Boolean = true,
    val personalizedSuggestions: Boolean = true,
    val nextWordSuggestions: Boolean = true,
    val pauseLearning: Boolean = false,
) {
    companion object {
        const val FILE = "barta_settings"

        const val NUMBER_ROW = "number_row"
        const val LARGE_NUMBER_ROW = "large_number_row"
        const val HIDE_HINTS = "hide_hints"
        const val HEIGHT_PORTRAIT = "height_portrait"
        const val HEIGHT_LANDSCAPE = "height_landscape"
        const val ALWAYS_SHOW_ENTER = "always_show_enter"
        const val LONG_PRESS_MS = "long_press_ms"
        const val POPUP_DISMISS_MS = "popup_dismiss_ms"
        const val POPUP_ANIM_MS = "popup_anim_ms"
        const val POPUP_ANIM_STYLE = "popup_anim_style"
        const val SPACE_CURSOR_DELAY_MS = "space_cursor_delay_ms"
        const val SPACE_CURSOR_SPEED = "space_cursor_speed"
        const val VIBRATION = "vibration"
        const val SOUND = "sound"
        const val LANGUAGE_ID = "language_id"
        const val CLIPBOARD_KEEP = "clipboard_keep"
        const val SHOW_SUGGESTIONS = "show_suggestions"
        const val PERSONALIZED_SUGGESTIONS = "personalized_suggestions"
        const val NEXT_WORD_SUGGESTIONS = "next_word_suggestions"
        const val PAUSE_LEARNING = "pause_learning"

        val DEFAULT = KeyboardSettings()

        fun prefs(context: Context): SharedPreferences =
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

        fun load(context: Context): KeyboardSettings {
            val p = prefs(context)
            val d = DEFAULT
            return KeyboardSettings(
                numberRow = p.getBoolean(NUMBER_ROW, d.numberRow),
                largeNumberRow = p.getBoolean(LARGE_NUMBER_ROW, d.largeNumberRow),
                hideHints = p.getBoolean(HIDE_HINTS, d.hideHints),
                heightPortrait = p.getInt(HEIGHT_PORTRAIT, d.heightPortrait),
                heightLandscape = p.getInt(HEIGHT_LANDSCAPE, d.heightLandscape),
                alwaysShowEnter = p.getBoolean(ALWAYS_SHOW_ENTER, d.alwaysShowEnter),
                longPressMs = p.getInt(LONG_PRESS_MS, d.longPressMs),
                popupDismissMs = p.getInt(POPUP_DISMISS_MS, d.popupDismissMs),
                popupAnimMs = p.getInt(POPUP_ANIM_MS, d.popupAnimMs),
                popupAnimStyle = PopupAnim.entries.firstOrNull { it.name == p.getString(POPUP_ANIM_STYLE, null) } ?: d.popupAnimStyle,
                spaceCursorDelayMs = p.getInt(SPACE_CURSOR_DELAY_MS, d.spaceCursorDelayMs),
                spaceCursorSpeed = p.getInt(SPACE_CURSOR_SPEED, d.spaceCursorSpeed),
                vibration = feedback(p.getString(VIBRATION, null), d.vibration),
                sound = feedback(p.getString(SOUND, null), d.sound),
                languageId = p.getString(LANGUAGE_ID, d.languageId) ?: d.languageId,
                clipboardKeep = ClipKeep.entries.firstOrNull { it.name == p.getString(CLIPBOARD_KEEP, null) } ?: d.clipboardKeep,
                showSuggestions = p.getBoolean(SHOW_SUGGESTIONS, d.showSuggestions),
                personalizedSuggestions = p.getBoolean(PERSONALIZED_SUGGESTIONS, d.personalizedSuggestions),
                nextWordSuggestions = p.getBoolean(NEXT_WORD_SUGGESTIONS, d.nextWordSuggestions),
                pauseLearning = p.getBoolean(PAUSE_LEARNING, d.pauseLearning),
            )
        }

        private fun feedback(value: String?, default: FeedbackMode): FeedbackMode =
            FeedbackMode.entries.firstOrNull { it.name == value } ?: default
    }
}
