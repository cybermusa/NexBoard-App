package com.barta.keyboard.settings

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.annotation.StringRes
import com.barta.keyboard.R
import com.barta.keyboard.ai.AiPrompts
import com.barta.keyboard.ai.AiProvider
import com.barta.keyboard.ai.AiRunner
import com.barta.keyboard.ai.AiSettings
import com.barta.keyboard.ai.PhoneSpeech
import com.barta.keyboard.ai.RefineAction
import com.barta.keyboard.ai.SecureStore
import com.barta.keyboard.ai.VoiceEngine
import com.barta.keyboard.keyboard.TapLog
import com.barta.keyboard.suggest.UserDictionary
import com.google.android.material.button.MaterialButton

/** The settings pages (spec E1). The main page lists the groups; each group has its own page. */
enum class SettingsPage(@StringRes val title: Int) {
    MAIN(R.string.app_name),
    LAYOUT(R.string.section_layout),
    KEYS(R.string.section_keys),
    TEXT(R.string.section_text_correction),
    VOICE_AI(R.string.section_ai),
    CLIPBOARD(R.string.section_clipboard),
    ADVANCED(R.string.section_advanced),
}

/** What the pages need from the activity that hosts them. */
interface SettingsHost {
    val rows: SettingsRows
    val prefs: SharedPreferences
    fun openPage(page: SettingsPage)
    fun requestMicPermission()
    /** Learn from a text file (spec D8): opens the system file picker. */
    fun pickTextFileToLearn()
}

/** Builds one page into [into]. */
object SettingsPages {

    fun build(page: SettingsPage, host: SettingsHost, into: LinearLayout) {
        when (page) {
            SettingsPage.MAIN -> main(host, into)
            SettingsPage.LAYOUT -> layout(host, into)
            SettingsPage.KEYS -> keys(host, into)
            SettingsPage.TEXT -> text(host, into)
            SettingsPage.VOICE_AI -> voiceAi(host, into)
            SettingsPage.CLIPBOARD -> clipboard(host, into)
            SettingsPage.ADVANCED -> advanced(host, into)
        }
    }

    private val d = KeyboardSettings.DEFAULT

    /** Adds one card holding [items], under an optional subheader. */
    private fun section(host: SettingsHost, into: LinearLayout, @StringRes sub: Int?, vararg items: View) {
        val r = host.rows
        if (sub != null) into.addView(r.subheader(sub))
        val card = r.card()
        items.forEach { r.add(card, it) }
        into.addView(card)
    }

    // ---------------------------------------------------------------- main

    private fun main(host: SettingsHost, into: LinearLayout) {
        val r = host.rows
        val ctx = into.context
        into.addView(r.text(ctx.getString(R.string.app_name), 28f, r.textColor, bold = true))
        into.addView(r.text(ctx.getString(R.string.settings_subtitle), 15f, r.subColor).apply {
            setPadding(0, r.dp(2), 0, r.dp(16))
        })

        // Status: only while Barta is not the current keyboard, the one button that is needed.
        val status = r.card().apply { setPadding(r.dp(16), r.dp(14), r.dp(16), r.dp(14)) }
        val refreshStatus: () -> Unit = {
            status.removeAllViews()
            val imm = ctx.getSystemService(InputMethodManager::class.java)
            val enabled = imm.enabledInputMethodList.any { it.packageName == ctx.packageName }
            val current = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.startsWith("${ctx.packageName}/") == true
            if (current) {
                val line = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                line.addView(
                    View(ctx).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(ctx.getColor(R.color.settings_ok))
                        }
                    },
                    LinearLayout.LayoutParams(r.dp(10), r.dp(10)).apply { marginEnd = r.dp(12) },
                )
                line.addView(r.text(ctx.getString(R.string.setup_status_ready), 15f, r.textColor))
                status.addView(line)
            } else {
                status.addView(r.text(ctx.getString(if (enabled) R.string.setup_status_enabled else R.string.setup_status_disabled), 14f, r.subColor))
                status.addView(
                    MaterialButton(ctx).apply {
                        text = ctx.getString(if (enabled) R.string.setup_switch else R.string.setup_enable)
                        isAllCaps = false
                        setOnClickListener {
                            if (enabled) {
                                ctx.getSystemService(InputMethodManager::class.java).showInputMethodPicker()
                            } else {
                                ctx.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                            }
                        }
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = r.dp(10) },
                )
            }
        }
        refreshStatus()
        r.refreshers += refreshStatus
        into.addView(status)

        val testCard = r.card().apply { setPadding(r.dp(16), r.dp(4), r.dp(16), r.dp(8)) }
        testCard.addView(
            EditText(ctx).apply {
                hint = ctx.getString(R.string.test_field_hint)
                // Like a chat box: sentence capitals and new lines, so auto-caps can be tried here.
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                    android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                setTextColor(r.textColor)
                setHintTextColor(r.subColor)
                minLines = 2
                backgroundTintList = android.content.res.ColorStateList.valueOf(r.accent)
            },
        )
        into.addView(testCard)

        val groups = r.card()
        r.add(groups, r.groupRow(R.drawable.ic_set_palette, R.string.section_layout, R.string.group_layout_summary) { host.openPage(SettingsPage.LAYOUT) })
        r.add(groups, r.groupRow(R.drawable.ic_set_keyboard, R.string.section_keys, R.string.group_keys_summary) { host.openPage(SettingsPage.KEYS) })
        r.add(groups, r.groupRow(R.drawable.ic_set_spellcheck, R.string.section_text_correction, R.string.group_text_summary) { host.openPage(SettingsPage.TEXT) })
        r.add(groups, r.groupRow(R.drawable.ic_mic, R.string.section_ai, R.string.group_ai_summary) { host.openPage(SettingsPage.VOICE_AI) })
        r.add(groups, r.groupRow(R.drawable.ic_clipboard, R.string.section_clipboard, R.string.group_clipboard_summary) { host.openPage(SettingsPage.CLIPBOARD) })
        r.add(groups, r.groupRow(R.drawable.ic_set_tune, R.string.section_advanced, R.string.group_advanced_summary) { host.openPage(SettingsPage.ADVANCED) })
        into.addView(groups)

        @Suppress("DEPRECATION")
        val version = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
        into.addView(r.text(ctx.getString(R.string.version_footer, version), 12f, r.subColor).apply {
            gravity = Gravity.CENTER
            setPadding(0, r.dp(8), 0, 0)
        })
    }

    // ---------------------------------------------------------------- groups

    private fun layout(host: SettingsHost, into: LinearLayout) {
        val r = host.rows
        section(
            host, into, null,
            r.switchRow(R.string.pref_number_row, R.string.pref_number_row_summary, KeyboardSettings.NUMBER_ROW, d.numberRow),
            r.switchRow(R.string.pref_large_number_row, null, KeyboardSettings.LARGE_NUMBER_ROW, d.largeNumberRow),
            r.switchRow(R.string.pref_hide_hints, R.string.pref_hide_hints_summary, KeyboardSettings.HIDE_HINTS, d.hideHints),
            r.valueRow(R.string.pref_height_portrait, null, KeyboardSettings.HEIGHT_PORTRAIT, d.heightPortrait, 50, 130, 5, R.string.value_percent),
            r.valueRow(R.string.pref_height_landscape, null, KeyboardSettings.HEIGHT_LANDSCAPE, d.heightLandscape, 50, 130, 5, R.string.value_percent),
            r.switchRow(R.string.pref_always_enter, R.string.pref_always_enter_summary, KeyboardSettings.ALWAYS_SHOW_ENTER, d.alwaysShowEnter),
        )
    }

    private val feedbackModes = listOf(
        FeedbackMode.SYSTEM to R.string.feedback_system,
        FeedbackMode.ON to R.string.feedback_on,
        FeedbackMode.OFF to R.string.feedback_off,
    )

    private fun keys(host: SettingsHost, into: LinearLayout) {
        val r = host.rows
        section(host, into, R.string.sub_press,
            r.valueRow(R.string.pref_long_press, null, KeyboardSettings.LONG_PRESS_MS, d.longPressMs, 100, 700, 10, R.string.value_ms))
        section(host, into, R.string.sub_key_popup,
            r.valueRow(R.string.pref_popup_anim, R.string.pref_popup_anim_summary, KeyboardSettings.POPUP_ANIM_MS, d.popupAnimMs, 0, 300, 10, R.string.value_ms),
            r.valueRow(R.string.pref_popup_dismiss, R.string.pref_popup_dismiss_summary, KeyboardSettings.POPUP_DISMISS_MS, d.popupDismissMs, 0, 500, 10, R.string.value_ms))
        section(host, into, R.string.sub_feedback,
            r.prefChoiceRow(R.string.pref_vibration, KeyboardSettings.VIBRATION, d.vibration, feedbackModes),
            r.prefChoiceRow(R.string.pref_sound, KeyboardSettings.SOUND, d.sound, feedbackModes))
        section(host, into, R.string.sub_space,
            r.valueRow(R.string.pref_space_cursor_delay, R.string.pref_space_cursor_delay_summary, KeyboardSettings.SPACE_CURSOR_DELAY_MS, d.spaceCursorDelayMs, 300, 2000, 50, R.string.value_ms),
            r.valueRow(R.string.pref_space_cursor_speed, null, KeyboardSettings.SPACE_CURSOR_SPEED, d.spaceCursorSpeed, 50, 300, 10, R.string.value_plain))
    }

    private fun text(host: SettingsHost, into: LinearLayout) {
        val r = host.rows
        val ctx = into.context
        section(host, into, R.string.sub_suggestions,
            r.switchRow(R.string.pref_show_suggestions, null, KeyboardSettings.SHOW_SUGGESTIONS, d.showSuggestions),
            r.switchRow(R.string.pref_personalized, R.string.pref_personalized_summary, KeyboardSettings.PERSONALIZED_SUGGESTIONS, d.personalizedSuggestions),
            r.switchRow(R.string.pref_next_word, null, KeyboardSettings.NEXT_WORD_SUGGESTIONS, d.nextWordSuggestions))
        val dict = UserDictionary.get(ctx)
        section(host, into, R.string.sub_learning,
            r.switchRow(R.string.pref_pause_learning, R.string.pref_pause_learning_summary, KeyboardSettings.PAUSE_LEARNING, d.pauseLearning),
            r.infoRow(ctx.getString(R.string.pref_learned_words)) { dict.size().toString() },
            r.actionRow(R.string.pref_learn_file, ctx.getString(R.string.pref_learn_file_summary)) { host.pickTextFileToLearn() }.view,
            r.actionRow(R.string.pref_clear_dictionary, danger = true) {
                r.confirm(R.string.pref_clear_dictionary, R.string.pref_clear_dictionary_confirm, R.string.pref_clear_dictionary_yes) {
                    dict.clear()
                    r.refreshers.forEach { it() }
                }
            }.view)
    }

    private fun voiceAi(host: SettingsHost, into: LinearLayout) {
        val r = host.rows
        val ctx = into.context
        val ai = AiSettings.get(ctx)
        val secrets = SecureStore.get(ctx)

        val mic = r.actionRow(R.string.pref_mic) { host.requestMicPermission() }
        val refreshMic: () -> Unit = {
            val granted = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            mic.setSummary(ctx.getString(if (granted) R.string.pref_mic_allowed else R.string.pref_mic_tap))
            mic.view.isEnabled = !granted
        }
        refreshMic()
        r.refreshers += refreshMic
        val engineNote = ctx.getString(if (PhoneSpeech.available(ctx)) R.string.pref_voice_engine_summary else R.string.pref_voice_engine_unavailable)
        section(host, into, R.string.sub_voice,
            mic.view,
            r.choiceRow(
                R.string.pref_voice_engine,
                listOf(VoiceEngine.PHONE to R.string.pref_voice_engine_phone, VoiceEngine.AI_AUDIO to R.string.pref_voice_engine_audio),
                get = { ai.voiceEngine },
                set = { ai.voiceEngine = it },
                note = engineNote,
            ))

        val test = r.actionRow(R.string.pref_key_test, ctx.getString(R.string.pref_key_test_summary)) { row ->
            row.setSummary(ctx.getString(R.string.pref_key_testing))
            AiRunner.run({
                AiProvider.create(ctx.applicationContext).fromText(
                    AiPrompts.system(ai),
                    AiPrompts.refine("ami kal theke kaj ta shuru korbo", RefineAction.FIX),
                )
            }) { result ->
                row.setSummary(
                    result.fold(
                        { ctx.getString(R.string.pref_key_ok, it.model, it.elapsedMs.toInt()) + "\n" + it.message },
                        { AiRunner.message(it) },
                    ),
                )
            }
        }
        section(host, into, R.string.sub_ai,
            r.infoRow(ctx.getString(R.string.pref_ai_provider)) { ai.provider.label },
            r.keyRow(R.string.pref_gemini_key, SecureStore.Secret.GEMINI_KEY, secrets),
            test.view)
        section(host, into, R.string.sub_models,
            r.textRow(R.string.pref_model, { ai.model }, singleLine = true) { ai.model = it },
            r.textRow(R.string.pref_fallback_model, { ai.fallbackModel }, singleLine = true) { ai.fallbackModel = it })
        section(host, into, R.string.sub_writing,
            r.textRow(R.string.pref_style, { ai.styleGuide }, singleLine = false) { ai.styleGuide = it },
            r.textRow(R.string.pref_examples, { ai.examples }, singleLine = false) { ai.examples = it })
    }

    private fun clipboard(host: SettingsHost, into: LinearLayout) {
        val r = host.rows
        section(host, into, null,
            r.prefChoiceRow(
                R.string.pref_clipboard_keep,
                KeyboardSettings.CLIPBOARD_KEEP,
                d.clipboardKeep,
                listOf(
                    ClipKeep.HOUR to R.string.keep_hour,
                    ClipKeep.DAY to R.string.keep_day,
                    ClipKeep.WEEK to R.string.keep_week,
                    ClipKeep.FOREVER to R.string.keep_forever,
                ),
                note = into.context.getString(R.string.pref_clipboard_keep_summary),
            ))
    }

    private fun advanced(host: SettingsHost, into: LinearLayout) {
        val r = host.rows
        val ctx = into.context
        val size = r.infoRow(ctx.getString(R.string.sub_tap_log)) { Formatter.formatShortFileSize(ctx, TapLog.size(ctx)) }
        section(host, into, R.string.sub_tap_log,
            r.switchRow(R.string.pref_log_taps, R.string.pref_log_taps_summary, KeyboardSettings.LOG_TAPS, d.logTaps),
            size,
            r.actionRow(R.string.pref_tap_log_delete, danger = true) {
                TapLog.clear(ctx) {
                    size.post {
                        r.refreshers.forEach { it() }
                        Toast.makeText(ctx, R.string.pref_tap_log_deleted, Toast.LENGTH_SHORT).show()
                    }
                }
            }.view)
        section(host, into, R.string.sub_reset,
            r.actionRow(R.string.reset_defaults, danger = true) {
                r.confirm(R.string.reset_defaults, R.string.reset_confirm, R.string.reset_confirm_yes) {
                    // Only the keyboard settings file; the keyboard language stays.
                    val language = host.prefs.getString(KeyboardSettings.LANGUAGE_ID, null)
                    host.prefs.edit().clear().apply {
                        if (language != null) putString(KeyboardSettings.LANGUAGE_ID, language)
                    }.apply()
                    r.refreshers.forEach { it() }
                    Toast.makeText(ctx, R.string.reset_done, Toast.LENGTH_SHORT).show()
                }
            }.view)
    }
}
