package com.cybermusa.nexboard.settings

import android.content.Context
import android.content.SharedPreferences

enum class FeedbackMode { SYSTEM, ON, OFF }

/** The look and arrangement of the keyboard (setting "Theme"). */
/** DEFAULT is Navy. CLEAR shows what is behind the keyboard, blurred; the others after it are coloured glass. */
enum class KeyboardStyle { DEFAULT, MATERIAL, CLEAR, EMBER, LIME, FROST, COPPER, MINT, GRAPHITE, GOLD, PEACOCK, PEACH, SKY }

/** How Bangla is typed: on Probhat keys, with English letters ("ami" → আমি), or both, as two languages. */
enum class BanglaTyping { PROBHAT, PHONETIC, BOTH }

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
    val style: KeyboardStyle = KeyboardStyle.CLEAR,
    /** Number row of the Default theme; Material has its own switch, see [showNumberRow]. */
    val numberRow: Boolean = true,
    val largeNumberRow: Boolean = true,
    val hideHints: Boolean = false,
    /** Material theme: the digits sit on the top letter row instead, as long as this is off. */
    val materialNumberRow: Boolean = true,
    /** Material theme: show @ # & … on the English letter keys. A long press types them either way. */
    val materialSymbols: Boolean = false,
    val heightPortrait: Int = 80,
    val heightLandscape: Int = 80,
    /** Letters and digits on the keys, in percent of the size that goes with the keyboard height. */
    val letterSize: Int = 100,
    val alwaysShowEnter: Boolean = true,
    val longPressMs: Int = 230,
    /** The letter shown above the finger on each tap. The long-press popup comes either way. */
    val keyPopup: Boolean = true,
    val popupDismissMs: Int = 0,
    val popupAnimMs: Int = 70,
    val spaceCursorDelayMs: Int = 1000,
    val spaceCursorSpeed: Int = 150,
    val vibration: FeedbackMode = FeedbackMode.SYSTEM,
    val sound: FeedbackMode = FeedbackMode.SYSTEM,
    val languageId: String = "en",
    val banglaTyping: BanglaTyping = BanglaTyping.PHONETIC,
    /** Phonetic: a finished word that is no Bangla word becomes the one that sounds the same (জাব → যাব). */
    val phoneticFix: Boolean = true,
    /** English: put a typing slip right after a space. */
    val autoCorrect: Boolean = true,
    /** A press near the edge of a key goes to the letter the word very likely goes on with. */
    val smartTouch: Boolean = true,
    val clipboardKeep: ClipKeep = ClipKeep.DAY,
    val showSuggestions: Boolean = true,
    val personalizedSuggestions: Boolean = true,
    val nextWordSuggestions: Boolean = true,
    val pauseLearning: Boolean = false,
    /** Debug aid: each key tap goes to logcat (tag NexBoardTaps). Never in password fields. */
    val logTaps: Boolean = false,
    /** Comma-separated order of the movable middle toolbar buttons. */
    val toolbarOrder: String = DEFAULT_TOOLBAR_ORDER,
) {
    /** The Material arrangement of the keys: every theme but Navy. */
    val material: Boolean get() = style != KeyboardStyle.DEFAULT
    val showNumberRow: Boolean get() = if (material) materialNumberRow else numberRow
    val symbolHintsHidden: Boolean get() = if (material) !materialSymbols else hideHints

    companion object {
        // Stored names keep their first spelling, so saved data survives updates.
        const val FILE = "barta_settings"

        const val STYLE = "keyboard_style"
        const val MATERIAL_NUMBER_ROW = "material_number_row"
        const val MATERIAL_SYMBOLS = "material_symbols"
        const val NUMBER_ROW = "number_row"
        const val LARGE_NUMBER_ROW = "large_number_row"
        const val HIDE_HINTS = "hide_hints"
        const val HEIGHT_PORTRAIT = "height_portrait"
        const val HEIGHT_LANDSCAPE = "height_landscape"
        const val LETTER_SIZE = "letter_size"
        const val ALWAYS_SHOW_ENTER = "always_show_enter"
        const val LONG_PRESS_MS = "long_press_ms"
        const val KEY_POPUP = "key_popup"
        const val POPUP_DISMISS_MS = "popup_dismiss_ms"
        const val POPUP_ANIM_MS = "popup_anim_ms"
        const val SPACE_CURSOR_DELAY_MS = "space_cursor_delay_ms"
        const val SPACE_CURSOR_SPEED = "space_cursor_speed"
        const val VIBRATION = "vibration"
        const val SOUND = "sound"
        const val LANGUAGE_ID = "language_id"
        const val BANGLA_TYPING = "bangla_typing"
        const val PHONETIC_FIX = "phonetic_fix"
        const val AUTOCORRECT = "autocorrect"
        const val SMART_TOUCH = "smart_touch"
        const val CLIPBOARD_KEEP = "clipboard_keep"
        const val SHOW_SUGGESTIONS = "show_suggestions"
        const val PERSONALIZED_SUGGESTIONS = "personalized_suggestions"
        const val NEXT_WORD_SUGGESTIONS = "next_word_suggestions"
        const val PAUSE_LEARNING = "pause_learning"
        const val LOG_TAPS = "log_taps"
        const val TOOLBAR_ORDER = "toolbar_order"
        const val DEFAULT_TOOLBAR_ORDER = "TEXT_EDIT,CLIPBOARD,NUMPAD,AI,SETTINGS"

        val DEFAULT = KeyboardSettings()

        fun prefs(context: Context): SharedPreferences =
            context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

        // Up to v0.5.9 a "popup_anim_style" string was saved too. Nothing reads it any more, so an
        // old value on a phone changes nothing.
        fun load(context: Context): KeyboardSettings {
            val p = prefs(context)
            val d = DEFAULT
            return KeyboardSettings(
                style = KeyboardStyle.entries.firstOrNull { it.name == p.getString(STYLE, null) } ?: d.style,
                materialNumberRow = p.getBoolean(MATERIAL_NUMBER_ROW, d.materialNumberRow),
                materialSymbols = p.getBoolean(MATERIAL_SYMBOLS, d.materialSymbols),
                numberRow = p.getBoolean(NUMBER_ROW, d.numberRow),
                largeNumberRow = p.getBoolean(LARGE_NUMBER_ROW, d.largeNumberRow),
                hideHints = p.getBoolean(HIDE_HINTS, d.hideHints),
                heightPortrait = p.getInt(HEIGHT_PORTRAIT, d.heightPortrait),
                heightLandscape = p.getInt(HEIGHT_LANDSCAPE, d.heightLandscape),
                letterSize = p.getInt(LETTER_SIZE, d.letterSize),
                alwaysShowEnter = p.getBoolean(ALWAYS_SHOW_ENTER, d.alwaysShowEnter),
                longPressMs = p.getInt(LONG_PRESS_MS, d.longPressMs),
                keyPopup = p.getBoolean(KEY_POPUP, d.keyPopup),
                popupDismissMs = p.getInt(POPUP_DISMISS_MS, d.popupDismissMs),
                popupAnimMs = p.getInt(POPUP_ANIM_MS, d.popupAnimMs),
                spaceCursorDelayMs = p.getInt(SPACE_CURSOR_DELAY_MS, d.spaceCursorDelayMs),
                spaceCursorSpeed = p.getInt(SPACE_CURSOR_SPEED, d.spaceCursorSpeed),
                vibration = feedback(p.getString(VIBRATION, null), d.vibration),
                sound = feedback(p.getString(SOUND, null), d.sound),
                languageId = p.getString(LANGUAGE_ID, d.languageId) ?: d.languageId,
                banglaTyping = BanglaTyping.entries.firstOrNull { it.name == p.getString(BANGLA_TYPING, null) } ?: d.banglaTyping,
                phoneticFix = p.getBoolean(PHONETIC_FIX, d.phoneticFix),
                autoCorrect = p.getBoolean(AUTOCORRECT, d.autoCorrect),
                smartTouch = p.getBoolean(SMART_TOUCH, d.smartTouch),
                clipboardKeep = ClipKeep.entries.firstOrNull { it.name == p.getString(CLIPBOARD_KEEP, null) } ?: d.clipboardKeep,
                showSuggestions = p.getBoolean(SHOW_SUGGESTIONS, d.showSuggestions),
                personalizedSuggestions = p.getBoolean(PERSONALIZED_SUGGESTIONS, d.personalizedSuggestions),
                nextWordSuggestions = p.getBoolean(NEXT_WORD_SUGGESTIONS, d.nextWordSuggestions),
                pauseLearning = p.getBoolean(PAUSE_LEARNING, d.pauseLearning),
                logTaps = p.getBoolean(LOG_TAPS, d.logTaps),
                toolbarOrder = p.getString(TOOLBAR_ORDER, d.toolbarOrder) ?: d.toolbarOrder,
            )
        }

        private fun feedback(value: String?, default: FeedbackMode): FeedbackMode =
            FeedbackMode.entries.firstOrNull { it.name == value } ?: default
    }
}
