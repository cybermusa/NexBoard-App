package com.barta.keyboard.ime

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import com.barta.keyboard.keyboard.Key
import com.barta.keyboard.keyboard.KeyCode
import com.barta.keyboard.settings.FeedbackMode
import com.barta.keyboard.settings.KeyboardSettings

/**
 * Key vibration and key sound.
 * "System default" follows the phone's own settings: Haptic feedback for vibration and
 * Touch sounds for the click.
 */
class KeyFeedback(private val context: Context) {

    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun onKeyPress(view: View, key: Key, settings: KeyboardSettings) {
        when (settings.vibration) {
            FeedbackMode.SYSTEM -> view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            @Suppress("DEPRECATION")
            FeedbackMode.ON -> view.performHapticFeedback(
                HapticFeedbackConstants.KEYBOARD_TAP,
                HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
            )
            FeedbackMode.OFF -> Unit
        }
        val playSound = when (settings.sound) {
            FeedbackMode.SYSTEM -> systemTouchSounds()
            FeedbackMode.ON -> true
            FeedbackMode.OFF -> false
        }
        if (playSound) {
            val effect = when (key.code) {
                KeyCode.DELETE -> AudioManager.FX_KEYPRESS_DELETE
                KeyCode.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
                KeyCode.ENTER -> AudioManager.FX_KEYPRESS_RETURN
                else -> AudioManager.FX_KEYPRESS_STANDARD
            }
            audio.playSoundEffect(effect, -1f)
        }
    }

    private fun systemTouchSounds(): Boolean =
        Settings.System.getInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 0) == 1
}
