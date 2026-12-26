package com.cybermusa.nexboard.ime

import android.content.Context
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import com.cybermusa.nexboard.keyboard.Key
import com.cybermusa.nexboard.keyboard.KeyCode
import com.cybermusa.nexboard.settings.FeedbackMode
import com.cybermusa.nexboard.settings.KeyboardSettings

/**
 * Key vibration and key sound.
 * "System default" follows the phone's own settings: Haptic feedback for vibration and
 * Touch sounds for the click.
 *
 * The phone's Touch sounds switch is read once and then kept up to date by an observer, not read
 * on every key press: that read is a call into another process (spec B2).
 */
class KeyFeedback(private val context: Context) {

    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    @Volatile private var touchSounds = readTouchSounds()

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            touchSounds = readTouchSounds()
        }
    }

    init {
        runCatching {
            context.contentResolver.registerContentObserver(
                Settings.System.getUriFor(Settings.System.SOUND_EFFECTS_ENABLED), false, observer,
            )
        }
    }

    /** Reads the phone's Touch sounds switch again (when the keyboard opens). */
    fun refresh() {
        touchSounds = readTouchSounds()
    }

    fun release() {
        runCatching { context.contentResolver.unregisterContentObserver(observer) }
    }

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
            FeedbackMode.SYSTEM -> touchSounds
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

    private fun readTouchSounds(): Boolean =
        runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 0) == 1 }
            .getOrDefault(false)
}
