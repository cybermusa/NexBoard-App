package com.cybermusa.nexboard.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.cybermusa.nexboard.keyboard.KeyIcon

/**
 * What we need to know about the focused text field.
 *
 * Password fields type exactly like any other field (no keyboard switch, no popup, no visible
 * change). The only difference, used from phase 5 on: [learningAllowed] is false, so nothing
 * typed there is saved to the learning dictionary.
 */
data class EditorState(
    val inputType: Int,
    val isPassword: Boolean,
    val noPersonalizedLearning: Boolean,
    val isNumeric: Boolean,
    val isEmail: Boolean = false,
    val isPhone: Boolean = false,
    val isMultiLine: Boolean,
    val isChatField: Boolean,
    /** Editor action Enter performs, or null when Enter inserts a new line / sends a key event. */
    val enterAction: Int?,
    val enterIcon: KeyIcon,
    /** False for passwords, numbers, emails, links and fields that ask for no suggestions. */
    val suggestionsAllowed: Boolean = false,
    /** False where only English letters make sense: passwords, emails, links, numbers and fields without text. */
    val phoneticAllowed: Boolean = false,
) {
    val learningAllowed: Boolean get() = !isPassword && !noPersonalizedLearning

    companion object {
        val NONE = from(null)

        fun from(info: EditorInfo?): EditorState {
            val type = info?.inputType ?: InputType.TYPE_NULL
            val cls = type and InputType.TYPE_MASK_CLASS
            val variation = type and InputType.TYPE_MASK_VARIATION
            val options = info?.imeOptions ?: 0

            val isPassword = when (cls) {
                InputType.TYPE_CLASS_TEXT ->
                    variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
            val isEmail = cls == InputType.TYPE_CLASS_TEXT && (
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
                )
            val isPhone = cls == InputType.TYPE_CLASS_PHONE
            val isNumeric = cls == InputType.TYPE_CLASS_NUMBER ||
                isPhone ||
                cls == InputType.TYPE_CLASS_DATETIME

            val noEnterAction = options and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
            val action = options and EditorInfo.IME_MASK_ACTION
            val enterAction = when {
                info == null || noEnterAction -> null
                info.actionLabel != null -> info.actionId
                action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED -> null
                else -> action
            }
            val enterIcon = when {
                noEnterAction -> KeyIcon.ENTER
                action == EditorInfo.IME_ACTION_SEARCH -> KeyIcon.SEARCH
                action == EditorInfo.IME_ACTION_SEND -> KeyIcon.SEND
                else -> KeyIcon.ENTER
            }

            return EditorState(
                inputType = type,
                isPassword = isPassword,
                noPersonalizedLearning = options and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0,
                isNumeric = isNumeric,
                isEmail = isEmail,
                isPhone = isPhone,
                isMultiLine = cls == InputType.TYPE_CLASS_TEXT && type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0,
                isChatField = cls == InputType.TYPE_CLASS_TEXT && variation == InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
                enterAction = enterAction,
                enterIcon = enterIcon,
                // Match Gboard: keep suggestion strip active on text, email, phone, and login fields,
                // disabling only for passwords, URLs, and non-text date/null fields.
                suggestionsAllowed = !isPassword && (
                    (cls == InputType.TYPE_CLASS_TEXT && variation != InputType.TYPE_TEXT_VARIATION_URI) ||
                        isPhone ||
                        cls == InputType.TYPE_CLASS_NUMBER
                    ),
                phoneticAllowed = cls == InputType.TYPE_CLASS_TEXT && !isPassword &&
                    !isEmail &&
                    variation != InputType.TYPE_TEXT_VARIATION_URI,
            )
        }
    }
}
