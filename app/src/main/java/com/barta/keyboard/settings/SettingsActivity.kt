package com.barta.keyboard.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.text.InputType
import android.content.SharedPreferences
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.barta.keyboard.R
import com.barta.keyboard.ai.AiPrompts
import com.barta.keyboard.ai.AiProvider
import com.barta.keyboard.ai.AiRunner
import com.barta.keyboard.ai.AiSettings
import com.barta.keyboard.ai.PhoneSpeech
import com.barta.keyboard.ai.VoiceEngine
import com.barta.keyboard.ai.RefineAction
import com.barta.keyboard.ai.SecureStore
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import kotlin.math.roundToInt

/**
 * Setup steps, a test field and the phase-1 settings. Built in code to keep it in one place.
 * Later phases add sections here: keys (encrypted), AI provider, learning, sync, clipboard.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var statusText: TextView
    private lateinit var content: LinearLayout
    private val refreshers = mutableListOf<() -> Unit>()

    private val textColor by lazy { ContextCompat.getColor(this, R.color.settings_text) }
    private val subColor by lazy { ContextCompat.getColor(this, R.color.settings_subtext) }
    private val accent by lazy { ContextCompat.getColor(this, R.color.settings_accent) }
    private val cardColor by lazy { ContextCompat.getColor(this, R.color.settings_card) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = KeyboardSettings.prefs(this)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        scroll.addView(content)
        setContentView(scroll)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        buildHeader()
        buildSetup()
        buildLayoutSection()
        buildKeysSection()
        buildTextCorrectionSection()
        buildAiSection()
        buildClipboardSection()
        buildResetButton()
        buildFooter()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
        refreshers.forEach { it() }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshers.forEach { it() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The keyboard picker is a dialog: refresh when it closes.
        if (hasFocus) {
            updateStatus()
            refreshers.forEach { it() }
        }
    }

    // ---------------------------------------------------------------- sections

    private fun buildHeader() {
        content.addView(text(getString(R.string.app_name), 28f, textColor, bold = true))
        content.addView(text(getString(R.string.settings_subtitle), 15f, subColor).apply {
            setPadding(0, dp(2), 0, dp(16))
        })
    }

    private fun buildSetup() {
        val card = card()
        card.addView(sectionTitle(R.string.setup_title))
        statusText = text("", 14f, subColor).apply { setPadding(0, 0, 0, dp(8)) }
        card.addView(statusText)
        card.addView(button(R.string.setup_enable) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        card.addView(button(R.string.setup_switch) {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        })
        val test = EditText(this).apply {
            hint = getString(R.string.test_field_hint)
            setTextColor(textColor)
            setHintTextColor(subColor)
            minLines = 2
        }
        card.addView(test, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
        content.addView(card)
    }

    private fun buildLayoutSection() {
        val d = KeyboardSettings.DEFAULT
        val card = card()
        card.addView(sectionTitle(R.string.section_layout))
        card.addView(switchRow(R.string.pref_number_row, R.string.pref_number_row_summary, KeyboardSettings.NUMBER_ROW, d.numberRow))
        card.addView(switchRow(R.string.pref_large_number_row, null, KeyboardSettings.LARGE_NUMBER_ROW, d.largeNumberRow))
        card.addView(switchRow(R.string.pref_hide_hints, R.string.pref_hide_hints_summary, KeyboardSettings.HIDE_HINTS, d.hideHints))
        card.addView(sliderRow(R.string.pref_height_portrait, null, KeyboardSettings.HEIGHT_PORTRAIT, d.heightPortrait, 50, 130, 5, R.string.value_percent))
        card.addView(sliderRow(R.string.pref_height_landscape, null, KeyboardSettings.HEIGHT_LANDSCAPE, d.heightLandscape, 50, 130, 5, R.string.value_percent))
        card.addView(switchRow(R.string.pref_always_enter, R.string.pref_always_enter_summary, KeyboardSettings.ALWAYS_SHOW_ENTER, d.alwaysShowEnter))
        content.addView(card)
    }

    private fun buildKeysSection() {
        val d = KeyboardSettings.DEFAULT
        val card = card()
        card.addView(sectionTitle(R.string.section_keys))
        card.addView(sliderRow(R.string.pref_long_press, null, KeyboardSettings.LONG_PRESS_MS, d.longPressMs, 100, 700, 10, R.string.value_ms))
        card.addView(sliderRow(R.string.pref_popup_anim, R.string.pref_popup_anim_summary, KeyboardSettings.POPUP_ANIM_MS, d.popupAnimMs, 0, 300, 10, R.string.value_ms))
        card.addView(sliderRow(R.string.pref_popup_dismiss, R.string.pref_popup_dismiss_summary, KeyboardSettings.POPUP_DISMISS_MS, d.popupDismissMs, 0, 500, 10, R.string.value_ms))
        card.addView(sliderRow(R.string.pref_space_cursor_delay, R.string.pref_space_cursor_delay_summary, KeyboardSettings.SPACE_CURSOR_DELAY_MS, d.spaceCursorDelayMs, 300, 2000, 50, R.string.value_ms))
        card.addView(sliderRow(R.string.pref_space_cursor_speed, null, KeyboardSettings.SPACE_CURSOR_SPEED, d.spaceCursorSpeed, 50, 300, 10, R.string.value_plain))
        card.addView(choiceRow(R.string.pref_vibration, KeyboardSettings.VIBRATION, d.vibration))
        card.addView(choiceRow(R.string.pref_sound, KeyboardSettings.SOUND, d.sound))
        content.addView(card)
    }

    private fun buildTextCorrectionSection() {
        val d = KeyboardSettings.DEFAULT
        val card = card()
        card.addView(sectionTitle(R.string.section_text_correction))
        card.addView(switchRow(R.string.pref_show_suggestions, null, KeyboardSettings.SHOW_SUGGESTIONS, d.showSuggestions))
        card.addView(switchRow(R.string.pref_personalized, R.string.pref_personalized_summary, KeyboardSettings.PERSONALIZED_SUGGESTIONS, d.personalizedSuggestions))
        card.addView(switchRow(R.string.pref_next_word, null, KeyboardSettings.NEXT_WORD_SUGGESTIONS, d.nextWordSuggestions))
        card.addView(switchRow(R.string.pref_pause_learning, R.string.pref_pause_learning_summary, KeyboardSettings.PAUSE_LEARNING, d.pauseLearning))
        val dict = com.barta.keyboard.suggest.UserDictionary.get(this)
        val count = text("", 13f, subColor)
        val refreshCount: () -> Unit = { count.text = getString(R.string.pref_dictionary_size, dict.size()) }
        refreshers += refreshCount
        refreshCount()
        card.addView(count)
        card.addView(button(R.string.pref_clear_dictionary) {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pref_clear_dictionary)
                .setMessage(R.string.pref_clear_dictionary_confirm)
                .setNegativeButton(R.string.ai_cancel, null)
                .setPositiveButton(R.string.pref_clear_dictionary_yes) { _, _ ->
                    dict.clear()
                    refreshCount()
                }
                .show()
        })
        content.addView(card)
    }

    private fun buildAiSection() {
        val ai = AiSettings.get(this)
        val secrets = SecureStore.get(this)
        val card = card()
        card.addView(sectionTitle(R.string.section_ai))

        // Microphone permission: the keyboard itself cannot ask for it.
        val micRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        micRow.addView(text(getString(R.string.pref_mic), 16f, textColor), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val micState = text("", 14f, accent)
        micRow.addView(micState)
        card.addView(micRow)
        val micButton = button(R.string.pref_mic_allow) {
            @Suppress("DEPRECATION")
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
        }
        card.addView(micButton)
        val refreshMic: () -> Unit = {
            val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            micState.text = if (granted) getString(R.string.pref_mic_allowed) else ""
            micButton.visibility = if (granted) View.GONE else View.VISIBLE
        }
        refreshers += refreshMic
        refreshMic()
        card.addView(voiceEngineRow(ai))

        card.addView(text(getString(R.string.pref_ai_provider) + ": " + ai.provider.label, 14f, subColor).apply { setPadding(0, dp(10), 0, 0) })
        card.addView(keyRow(R.string.pref_gemini_key, null, SecureStore.Secret.GEMINI_KEY, secrets))

        val testStatus = text("", 13f, subColor)
        card.addView(button(R.string.pref_key_test) {
            testStatus.text = getString(R.string.pref_key_testing)
            AiRunner.run({
                AiProvider.create(applicationContext).fromText(
                    AiPrompts.system(ai),
                    AiPrompts.refine("ami kal theke kaj ta shuru korbo", RefineAction.FIX),
                )
            }) { r ->
                testStatus.text = r.fold(
                    { getString(R.string.pref_key_ok, it.model, it.elapsedMs.toInt()) + "\n" + it.message },
                    { AiRunner.message(it) },
                )
            }
        })
        card.addView(testStatus)

        card.addView(textRow(R.string.pref_model, ai.model, singleLine = true) { ai.model = it })
        card.addView(textRow(R.string.pref_fallback_model, ai.fallbackModel, singleLine = true) { ai.fallbackModel = it })
        card.addView(textRow(R.string.pref_style, ai.styleGuide, singleLine = false) { ai.styleGuide = it })
        card.addView(textRow(R.string.pref_examples, ai.examples, singleLine = false) { ai.examples = it })
        content.addView(card)
    }

    /** Fast (phone speech recognition + AI fix) or the whole recording to the AI. */
    private fun voiceEngineRow(ai: AiSettings): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(4))
        }
        col.addView(text(getString(R.string.pref_voice_engine), 16f, textColor))
        val group = MaterialButtonToggleGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        val ids = listOf(
            VoiceEngine.PHONE to R.string.pref_voice_engine_phone,
            VoiceEngine.AI_AUDIO to R.string.pref_voice_engine_audio,
        ).associate { (engine, label) ->
            val b = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                id = View.generateViewId()
                text = getString(label)
                isAllCaps = false
                maxLines = 1
            }
            group.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            engine to b.id
        }
        ids[ai.voiceEngine]?.let { group.check(it) }
        group.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            ids.entries.firstOrNull { it.value == checkedId }?.let { ai.voiceEngine = it.key }
        }
        col.addView(group, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        val summary = if (PhoneSpeech.available(this)) R.string.pref_voice_engine_summary else R.string.pref_voice_engine_unavailable
        col.addView(text(getString(summary), 13f, subColor))
        return col
    }

    /** A secret key: shows only a masked form; paste a new one, Save or Remove. */
    private fun keyRow(@StringRes title: Int, @StringRes summary: Int?, secret: SecureStore.Secret, secrets: SecureStore): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        col.addView(text(getString(title), 16f, textColor))
        if (summary != null) col.addView(text(getString(summary), 13f, subColor))
        val state = text("", 14f, accent)
        col.addView(state)
        val field = EditText(this).apply {
            hint = getString(R.string.pref_key_hint)
            setTextColor(textColor)
            setHintTextColor(subColor)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        col.addView(field)
        val refresh = {
            val v = secrets.get(secret)
            state.text = if (v.isEmpty()) getString(R.string.pref_key_none) else SecureStore.mask(v)
        }
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(button(R.string.pref_key_save) {
            if (field.text.isNotBlank()) {
                secrets.set(secret, field.text.toString())
                field.setText("")
                refresh()
                Toast.makeText(this, R.string.pref_key_saved, Toast.LENGTH_LONG).show()
            }
        }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) } })
        buttons.addView(button(R.string.pref_key_clear) {
            secrets.set(secret, "")
            refresh()
        }.apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        col.addView(buttons)
        refresh()
        return col
    }

    /** A text setting with its own Save button. */
    private fun textRow(@StringRes title: Int, value: String, singleLine: Boolean, save: (String) -> Unit): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        col.addView(text(getString(title), 15f, textColor))
        val field = EditText(this).apply {
            setText(value)
            setTextColor(textColor)
            textSize = 14f
            if (singleLine) {
                isSingleLine = true
            } else {
                minLines = 3
                maxLines = 8
                gravity = Gravity.TOP
            }
        }
        col.addView(field)
        col.addView(button(R.string.pref_text_save) {
            save(field.text.toString())
            Toast.makeText(this, R.string.pref_text_saved, Toast.LENGTH_SHORT).show()
        })
        return col
    }

    private fun buildClipboardSection() {
        val card = card()
        card.addView(sectionTitle(R.string.section_clipboard))
        card.addView(
            choiceRow(
                R.string.pref_clipboard_keep,
                KeyboardSettings.CLIPBOARD_KEEP,
                KeyboardSettings.DEFAULT.clipboardKeep,
                listOf(
                    ClipKeep.HOUR to R.string.keep_hour,
                    ClipKeep.DAY to R.string.keep_day,
                    ClipKeep.WEEK to R.string.keep_week,
                    ClipKeep.FOREVER to R.string.keep_forever,
                ),
            ),
        )
        card.addView(text(getString(R.string.pref_clipboard_keep_summary), 13f, subColor))
        content.addView(card)
    }

    private fun buildResetButton() {
        content.addView(button(R.string.reset_defaults) {
            val language = prefs.getString(KeyboardSettings.LANGUAGE_ID, null)
            prefs.edit().clear().apply {
                if (language != null) putString(KeyboardSettings.LANGUAGE_ID, language)
            }.apply()
            refreshers.forEach { it() }
            Toast.makeText(this, R.string.reset_done, Toast.LENGTH_SHORT).show()
        })
    }

    private fun buildFooter() {
        @Suppress("DEPRECATION")
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        content.addView(text(getString(R.string.version_footer, version), 12f, subColor).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        })
    }

    // ---------------------------------------------------------------- status

    private fun updateStatus() {
        if (!::statusText.isInitialized) return
        val imm = getSystemService(InputMethodManager::class.java)
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith("$packageName/") == true
        statusText.setText(
            when {
                current -> R.string.setup_status_ready
                enabled -> R.string.setup_status_enabled
                else -> R.string.setup_status_disabled
            },
        )
        statusText.setTextColor(if (current) accent else subColor)
    }

    // ---------------------------------------------------------------- row builders

    private fun switchRow(@StringRes title: Int, @StringRes summary: Int?, key: String, default: Boolean): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(text(getString(title), 16f, textColor))
        summary?.let { texts.addView(text(getString(it), 13f, subColor)) }
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = MaterialSwitch(this)
        val refresh: () -> Unit = { sw.isChecked = prefs.getBoolean(key, default) }
        refresh()
        refreshers += refresh
        sw.setOnCheckedChangeListener { _, checked ->
            if (prefs.getBoolean(key, default) != checked) prefs.edit().putBoolean(key, checked).apply()
        }
        row.setOnClickListener { sw.toggle() }
        row.addView(sw)
        return row
    }

    private fun sliderRow(
        @StringRes title: Int,
        @StringRes summary: Int?,
        key: String,
        default: Int,
        min: Int,
        max: Int,
        step: Int,
        @StringRes valueFormat: Int,
    ): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        header.addView(text(getString(title), 16f, textColor), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val valueText = text("", 15f, accent)
        header.addView(valueText)
        col.addView(header)
        summary?.let { col.addView(text(getString(it), 13f, subColor)) }

        fun snap(v: Int): Int {
            val clamped = v.coerceIn(min, max)
            return min + ((clamped - min).toFloat() / step).roundToInt() * step
        }

        val slider = Slider(this).apply {
            valueFrom = min.toFloat()
            valueTo = max.toFloat()
            stepSize = step.toFloat()
            setLabelFormatter { getString(valueFormat, it.roundToInt()) }
        }
        val refresh: () -> Unit = {
            val v = snap(prefs.getInt(key, default))
            slider.value = v.toFloat()
            valueText.text = getString(valueFormat, v)
        }
        refresh()
        refreshers += refresh
        slider.addOnChangeListener { _, value, _ -> valueText.text = getString(valueFormat, value.roundToInt()) }
        slider.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) = Unit
            override fun onStopTrackingTouch(slider: Slider) {
                prefs.edit().putInt(key, slider.value.roundToInt()).apply()
            }
        })
        col.addView(slider)
        return col
    }

    private fun choiceRow(@StringRes title: Int, key: String, default: FeedbackMode): View =
        choiceRow(
            title,
            key,
            default,
            listOf(
                FeedbackMode.SYSTEM to R.string.feedback_system,
                FeedbackMode.ON to R.string.feedback_on,
                FeedbackMode.OFF to R.string.feedback_off,
            ),
        )

    private fun <E : Enum<E>> choiceRow(@StringRes title: Int, key: String, default: E, modes: List<Pair<E, Int>>): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }
        col.addView(text(getString(title), 16f, textColor))
        val group = MaterialButtonToggleGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        val ids = modes.map { (mode, label) ->
            val b = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                id = View.generateViewId()
                text = getString(label)
                isAllCaps = false
                tag = mode
                // Four short labels must fit on a narrow phone.
                setPaddingRelative(dp(2), paddingTop, dp(2), paddingBottom)
                maxLines = 1
            }
            group.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            mode to b.id
        }.toMap()
        val refresh: () -> Unit = {
            val current = modes.map { it.first }.firstOrNull { it.name == prefs.getString(key, null) } ?: default
            ids[current]?.let { group.check(it) }
        }
        refresh()
        refreshers += refresh
        group.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val mode = ids.entries.firstOrNull { it.value == checkedId }?.key ?: return@addOnButtonCheckedListener
            prefs.edit().putString(key, mode.name).apply()
        }
        col.addView(group, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        return col
    }

    // ---------------------------------------------------------------- small views

    private fun card(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(cardColor)
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        }

    private fun sectionTitle(@StringRes res: Int) =
        text(getString(res), 14f, accent, bold = true).apply { setPadding(0, 0, 0, dp(6)) }

    private fun button(@StringRes res: Int, onClick: () -> Unit) =
        MaterialButton(this).apply {
            text = getString(res)
            isAllCaps = false
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

    private fun text(value: String, sizeSp: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = sizeSp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_MIC = 1
    }
}
