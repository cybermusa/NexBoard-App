package com.barta.keyboard.settings

import android.Manifest
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Toast
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.barta.keyboard.R
import com.barta.keyboard.ai.AiPrompts
import com.barta.keyboard.ai.AiProvider
import com.barta.keyboard.ai.AiRunner
import com.barta.keyboard.ai.AiSettings
import com.barta.keyboard.ai.PhoneSpeech
import com.barta.keyboard.ai.RefineAction
import com.barta.keyboard.ai.Reply
import com.barta.keyboard.ai.SecureStore
import com.barta.keyboard.ai.VoiceEngine
import com.barta.keyboard.keyboard.TapLog
import com.barta.keyboard.suggest.TextShortcuts
import com.barta.keyboard.suggest.UserDictionary
import com.barta.keyboard.update.AppUpdate
import com.barta.keyboard.update.Release
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The settings groups. All are on one screen (v0.7.3, the user's choice; before, each was a page):
 * tapping one opens its rows under it and closes the one that was open. [color] marks the group.
 */
enum class SettingsGroup(@DrawableRes val icon: Int, @StringRes val title: Int, @StringRes val summary: Int, @ColorRes val color: Int) {
    LAYOUT(R.drawable.ic_set_palette, R.string.section_layout, R.string.group_layout_summary, R.color.group_layout),
    KEYS(R.drawable.ic_set_keyboard, R.string.section_keys, R.string.group_keys_summary, R.color.group_keys),
    TEXT(R.drawable.ic_set_spellcheck, R.string.section_text_correction, R.string.group_text_summary, R.color.group_text),
    VOICE_AI(R.drawable.ic_mic, R.string.section_ai, R.string.group_ai_summary, R.color.group_ai),
    CLIPBOARD(R.drawable.ic_clipboard, R.string.section_clipboard, R.string.group_clipboard_summary, R.color.group_clipboard),
    BACKUP(R.drawable.ic_set_sync, R.string.section_backup, R.string.group_backup_summary, R.color.group_backup),
    ADVANCED(R.drawable.ic_set_tune, R.string.section_advanced, R.string.group_advanced_summary, R.color.group_advanced),
}

/** What the groups need from the activity that hosts them. */
interface SettingsHost {
    val rows: SettingsRows
    val prefs: SharedPreferences
    val backup: BackupController
    val update: UpdateController
    fun requestMicPermission()
    /** Learn from a text file (spec D8): opens the system file picker. */
    fun pickTextFileToLearn()
    /** Saves the typing report where the user chooses. */
    fun saveReport(text: String)
}

/** Builds the top of the settings screen and the rows of each group. */
object SettingsPages {

    fun fill(group: SettingsGroup, host: SettingsHost, into: LinearLayout) {
        when (group) {
            SettingsGroup.LAYOUT -> layout(host, into)
            SettingsGroup.KEYS -> keys(host, into)
            SettingsGroup.TEXT -> text(host, into)
            SettingsGroup.VOICE_AI -> voiceAi(host, into)
            SettingsGroup.CLIPBOARD -> clipboard(host, into)
            SettingsGroup.BACKUP -> backup(host, into)
            SettingsGroup.ADVANCED -> advanced(host, into)
        }
    }

    private val d = KeyboardSettings.DEFAULT

    /** Adds [items], inside a Pixel Expressive card with inset dividers, under an optional subheader. */
    private fun section(host: SettingsHost, into: LinearLayout, @StringRes sub: Int?, vararg items: View) {
        val r = host.rows
        if (sub != null) into.addView(r.subheader(sub))
        val part = r.card()
        items.forEach { r.add(part, it) }
        into.addView(part)
    }

    // ---------------------------------------------------------------- top and bottom of the screen

    /** The status and update cards at the top of the settings home screen. */
    fun top(host: SettingsHost, into: LinearLayout) {
        val r = host.rows
        val ctx = into.context

        // Status: whether NexBoard is the current keyboard, the one button that fits, and a preview.
        val hero = r.card().apply {
            background = r.rounded(ctx.getColor(R.color.settings_card), 26)
            setPadding(r.dp(10), r.dp(10), r.dp(10), r.dp(10))
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = r.dp(9)
        }
        val status = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(r.dp(8), r.dp(2), r.dp(8), r.dp(8))
        }
        val refreshStatus: () -> Unit = {
            status.removeAllViews()
            val imm = ctx.getSystemService(InputMethodManager::class.java)
            val enabled = imm.enabledInputMethodList.any { it.packageName == ctx.packageName }
            val current = isCurrentKeyboard(ctx)
            if (current) {
                val line = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val words = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(r.text(ctx.getString(R.string.status_active), 15f, r.textColor, bold = true))
                    addView(r.linkButton(ctx.getString(R.string.setup_switch_other)) { imm.showInputMethodPicker() }.apply {
                        (this as android.widget.TextView).textSize = 13f
                        minHeight = r.dp(32)
                    })
                }
                line.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                val halo = android.widget.FrameLayout(ctx).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(ctx.getColor(R.color.settings_accent_halo))
                    }
                    addView(
                        View(ctx).apply {
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(r.accent)
                            }
                        },
                        android.widget.FrameLayout.LayoutParams(r.dp(12), r.dp(12), Gravity.CENTER),
                    )
                }
                line.addView(halo, LinearLayout.LayoutParams(r.dp(24), r.dp(24)))
                status.addView(line)
            } else {
                status.addView(r.text(ctx.getString(if (enabled) R.string.setup_status_enabled else R.string.setup_status_disabled), 14f, r.subColor).apply { setPadding(0, r.dp(6), 0, 0) })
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
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = r.dp(8)
                    },
                )
            }
        }
        hero.addView(status)
        hero.addView(KeyboardPreview(ctx, host.prefs))
        refreshStatus()
        r.refreshers += refreshStatus
        into.addView(hero)
        into.addView(updateCard(host, ctx))
    }

    /** "Update available", shown only when there is a newer version. */
    private fun updateCard(host: SettingsHost, ctx: Context): View {
        val r = host.rows
        val update = host.update
        val title = r.text("", 16f, r.textColor, bold = true)
        val status = r.text("", 13f, r.subColor).apply { setPadding(0, r.dp(4), 0, r.dp(4)) }
        val button = MaterialButton(ctx).apply {
            setText(R.string.update_button)
            isAllCaps = false
            setOnClickListener { update.start() }
        }
        val buttons = LinearLayout(ctx).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            addView(r.linkButton(ctx.getString(R.string.update_page)) { update.showPage() }.apply { setPadding(r.dp(12), 0, r.dp(12), 0) })
            addView(button)
        }
        val card = r.card().apply {
            setPadding(r.dp(16), r.dp(14), r.dp(12), r.dp(6))
            (background as GradientDrawable).setColor(ctx.getColor(R.color.settings_update))
            addView(title)
            addView(status)
            addView(buttons)
        }
        val refresh: () -> Unit = {
            val release = update.offer
            card.visibility = if (release == null) View.GONE else View.VISIBLE
            if (release != null) {
                title.text = ctx.getString(R.string.update_title, release.version)
                status.text = update.status(release)
                button.isEnabled = !update.downloading
            }
        }
        refresh()
        update.onChange = refresh
        r.refreshers += refresh
        return card
    }

    /** "Update available" as a popup, with an X to close it. [onUpdate]: the download has started. */
    fun updatePopup(host: SettingsHost, ctx: Context, release: Release, onUpdate: () -> Unit): Dialog {
        val r = host.rows
        val dialog = MaterialAlertDialogBuilder(ctx).create()
        val close = ImageButton(ctx).apply {
            setImageResource(R.drawable.ic_close)
            imageTintList = ColorStateList.valueOf(r.subColor)
            contentDescription = ctx.getString(R.string.update_close)
            r.ripple(this, borderless = true)
            setOnClickListener { dialog.dismiss() }
        }
        val head = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(r.text(ctx.getString(R.string.update_title, release.version), 18f, r.textColor, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(close, LinearLayout.LayoutParams(r.dp(48), r.dp(48)))
        }
        val buttons = LinearLayout(ctx).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            addView(r.linkButton(ctx.getString(R.string.update_page)) { host.update.showPage() }.apply { setPadding(r.dp(12), 0, r.dp(12), 0) })
            addView(
                MaterialButton(ctx).apply {
                    setText(R.string.update_button)
                    isAllCaps = false
                    setOnClickListener {
                        dialog.dismiss()
                        host.update.start()
                        onUpdate()
                    }
                },
            )
        }
        dialog.setView(
            LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(r.dp(24), r.dp(12), r.dp(12), r.dp(12))
                addView(head)
                addView(r.text(host.update.status(release), 15f, r.subColor).apply { setPadding(0, r.dp(4), r.dp(12), r.dp(12)) })
                addView(buttons)
            },
        )
        dialog.show()
        return dialog
    }

    /** The end of the screen: the version, and who made NexBoard. */
    fun version(host: SettingsHost, into: LinearLayout) {
        val r = host.rows
        val ctx = into.context
        into.addView(r.text(ctx.getString(R.string.version_footer, AppUpdate.installed(ctx)), 12f, r.subColor).apply {
            gravity = Gravity.CENTER
            setPadding(0, r.dp(8), 0, 0)
        })
        into.addView(r.linkButton(ctx.getString(R.string.update_check)) { host.update.checkNow() }.apply {
            setPadding(r.dp(12), 0, r.dp(12), 0)
            layoutParams = centred()
        })
    }

    private fun centred() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL }

    // ---------------------------------------------------------------- groups

    private fun layout(host: SettingsHost, into: LinearLayout) {
        val r = host.rows
        val preview = r.card().apply {
            background = r.rounded(into.context.getColor(R.color.settings_card), 26)
            setPadding(r.dp(10), r.dp(10), r.dp(10), r.dp(10))
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = r.dp(9)
            addView(KeyboardPreview(into.context, host.prefs))
        }
        into.addView(preview)
        // Each theme has its own switches for the number row and the small characters.
        val materialTiles = r.tileGrid(
            r.toggleTile(R.string.pref_number_row, R.string.pref_number_row_summary_material, KeyboardSettings.MATERIAL_NUMBER_ROW, d.materialNumberRow),
            r.toggleTile(R.string.tile_spelling, R.string.pref_phonetic_fix_summary, KeyboardSettings.PHONETIC_FIX, d.phoneticFix),
            r.toggleTile(R.string.tile_symbols, R.string.pref_material_symbols_summary, KeyboardSettings.MATERIAL_SYMBOLS, d.materialSymbols),
            r.toggleTile(R.string.tile_enter, R.string.pref_always_enter_summary, KeyboardSettings.ALWAYS_SHOW_ENTER, d.alwaysShowEnter),
        )
        val defaultTiles = r.tileGrid(
            r.toggleTile(R.string.pref_number_row, R.string.pref_number_row_summary, KeyboardSettings.NUMBER_ROW, d.numberRow),
            r.toggleTile(R.string.tile_spelling, R.string.pref_phonetic_fix_summary, KeyboardSettings.PHONETIC_FIX, d.phoneticFix),
            r.toggleTile(R.string.tile_hints, R.string.pref_hide_hints_summary, KeyboardSettings.HIDE_HINTS, d.hideHints),
            r.toggleTile(R.string.tile_enter, R.string.pref_always_enter_summary, KeyboardSettings.ALWAYS_SHOW_ENTER, d.alwaysShowEnter),
            r.toggleTile(R.string.pref_large_number_row, null, KeyboardSettings.LARGE_NUMBER_ROW, d.largeNumberRow),
        )
        val showTiles: () -> Unit = {
            val material = KeyboardSettings.load(into.context).material
            materialTiles.visibility = if (material) View.VISIBLE else View.GONE
            defaultTiles.visibility = if (material) View.GONE else View.VISIBLE
        }
        showTiles()
        r.refreshers += showTiles
        into.addView(
            r.segmented(
                listOf(KeyboardStyle.DEFAULT to R.string.theme_default, KeyboardStyle.MATERIAL to R.string.theme_material),
                get = { KeyboardSettings.load(into.context).style },
                set = { host.prefs.edit().putString(KeyboardSettings.STYLE, it.name).apply() },
            ),
        )
        into.addView(materialTiles)
        into.addView(defaultTiles)
        into.addView(
            r.segmented(
                listOf(68 to R.string.height_compact, 80 to R.string.height_normal, 96 to R.string.height_extra_tall),
                get = {
                    val h = KeyboardSettings.load(into.context).heightPortrait
                    when {
                        h <= 73 -> 68
                        h >= 90 -> 96
                        else -> 80
                    }
                },
                set = { preset ->
                    host.prefs.edit()
                        .putInt(KeyboardSettings.HEIGHT_PORTRAIT, preset)
                        .putInt(KeyboardSettings.HEIGHT_LANDSCAPE, preset)
                        .apply()
                },
            ),
        )
        into.addView(r.valueRow(R.string.slider_portrait, null, KeyboardSettings.HEIGHT_PORTRAIT, d.heightPortrait, 50, 130, 1, R.string.value_percent, alone = true))
        into.addView(r.valueRow(R.string.slider_landscape, null, KeyboardSettings.HEIGHT_LANDSCAPE, d.heightLandscape, 50, 130, 1, R.string.value_percent, alone = true))
        into.addView(r.valueRow(R.string.pref_letter_size, null, KeyboardSettings.LETTER_SIZE, d.letterSize, 80, 130, 1, R.string.value_percent, alone = true))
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
        val stayRow = r.valueRow(R.string.pref_popup_dismiss, R.string.pref_popup_dismiss_summary, KeyboardSettings.POPUP_DISMISS_MS, d.popupDismissMs, 0, 500, 10, R.string.value_ms)
        val showStay: () -> Unit = {
            stayRow.visibility = if (KeyboardSettings.load(into.context).keyPopup) View.VISIBLE else View.GONE
        }
        showStay()
        r.refreshers += showStay
        section(host, into, R.string.sub_key_popup,
            r.switchRow(
                R.string.pref_key_popup, R.string.pref_key_popup_summary,
                get = { KeyboardSettings.load(into.context).keyPopup },
                set = {
                    host.prefs.edit().putBoolean(KeyboardSettings.KEY_POPUP, it).apply()
                    showStay()
                },
            ),
            r.valueRow(R.string.pref_popup_anim, R.string.pref_popup_anim_summary, KeyboardSettings.POPUP_ANIM_MS, d.popupAnimMs, 0, 300, 10, R.string.value_ms),
            stayRow)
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
            r.switchRow(R.string.pref_next_word, null, KeyboardSettings.NEXT_WORD_SUGGESTIONS, d.nextWordSuggestions),
            r.switchRow(R.string.pref_autocorrect, R.string.pref_autocorrect_summary, KeyboardSettings.AUTOCORRECT, d.autoCorrect))
        val shortcuts = TextShortcuts(ctx)
        section(host, into, R.string.sub_shortcuts,
            r.expandRow(R.string.pref_shortcuts, ctx.getString(R.string.pref_shortcuts_summary), { shortcuts.all().size.toString() }) { shortcutList(host, shortcuts, it) })
        val dict = UserDictionary.get(ctx)
        section(host, into, R.string.sub_learning,
            r.switchRow(R.string.pref_pause_learning, R.string.pref_pause_learning_summary, KeyboardSettings.PAUSE_LEARNING, d.pauseLearning),
            r.expandRow(R.string.pref_learned_words, ctx.getString(R.string.pref_learned_words_summary), { dict.size().toString() }) { learnedWords(host, dict, it) },
            r.expandRow(R.string.pref_removed_words, ctx.getString(R.string.pref_removed_words_summary), { dict.removedWords().size.toString() }) { removedWords(host, dict, it) },
            r.actionRow(R.string.pref_learn_file, ctx.getString(R.string.pref_learn_file_summary)) { host.pickTextFileToLearn() }.view,
            r.actionRow(R.string.pref_clear_dictionary, danger = true) {
                val message = if (host.backup.state.connected) R.string.pref_clear_dictionary_confirm_sync else R.string.pref_clear_dictionary_confirm
                r.confirm(R.string.pref_clear_dictionary, message, R.string.pref_clear_dictionary_yes) {
                    dict.clear()
                    r.refreshAll()
                }
            }.view)
    }

    /** The learned words, most used first, with a search; Delete forgets one word. */
    private fun learnedWords(host: SettingsHost, dict: UserDictionary, into: LinearLayout) {
        val r = host.rows
        val ctx = into.context
        val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        var query = ""
        var limit = WORDS_SHOWN
        fun show() {
            val words = dict.learnedWords(query)
            list.removeAllViews()
            if (words.isEmpty()) {
                list.addView(r.text(ctx.getString(if (query.isBlank()) R.string.learned_none else R.string.learned_not_found), 14f, r.subColor).apply { setPadding(0, r.dp(12), 0, r.dp(12)) })
            }
            for ((lang, e) in words.take(limit)) {
                list.addView(r.wordRow(e.word, ctx.getString(R.string.learned_count, e.count), R.string.learned_delete, danger = true) {
                    dict.forget(lang, e.word)
                    r.refreshAll()
                    show()
                })
            }
            if (words.size > limit) {
                list.addView(r.linkButton(ctx.getString(R.string.show_more, words.size - limit)) {
                    limit += WORDS_SHOWN * 4
                    show()
                })
            }
        }
        into.addView(r.searchField(R.string.learned_search) {
            query = it
            limit = WORDS_SHOWN
            show()
        })
        into.addView(list)
        show()
    }

    /** The text shortcuts, each with Delete, and a button to add one. */
    private fun shortcutList(host: SettingsHost, shortcuts: TextShortcuts, into: LinearLayout) {
        val r = host.rows
        val ctx = into.context
        fun show() {
            into.removeAllViews()
            val all = shortcuts.all()
            if (all.isEmpty()) into.addView(r.text(ctx.getString(R.string.shortcut_none), 14f, r.subColor).apply { setPadding(0, 0, 0, r.dp(8)) })
            for ((key, text) in all) {
                val preview = text.lineSequence().first().take(24)
                into.addView(r.wordRow(key, preview, R.string.learned_delete, danger = true) {
                    shortcuts.remove(key)
                    r.refreshAll()
                    show()
                })
            }
            into.addView(r.linkButton(ctx.getString(R.string.shortcut_add)) {
                r.pairDialog(R.string.shortcut_add, R.string.shortcut_key, R.string.shortcut_text, R.string.shortcut_bad) { key, text ->
                    val ok = TextShortcuts.isValidKey(key) && text.isNotBlank()
                    if (ok) {
                        shortcuts.put(key, text)
                        r.refreshAll()
                        show()
                    }
                    ok
                }
            })
        }
        show()
    }

    /** The words removed from suggestions; Restore lets one come back. */
    private fun removedWords(host: SettingsHost, dict: UserDictionary, into: LinearLayout) {
        val r = host.rows
        val ctx = into.context
        fun show() {
            into.removeAllViews()
            val words = dict.removedWords()
            if (words.isEmpty()) into.addView(r.text(ctx.getString(R.string.removed_none), 14f, r.subColor).apply { setPadding(0, 0, 0, r.dp(8)) })
            for ((lang, key) in words) {
                into.addView(r.wordRow(key, null, R.string.removed_restore, danger = false) {
                    dict.unblock(lang, key)
                    r.refreshAll()
                    show()
                })
            }
        }
        show()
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
                    AiPrompts.refine("ami kal theke kaj ta shuru korbo", RefineAction.FIX), Reply.PARAGRAPHS,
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
        fun openKeyPage() {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AiProvider.GEMINI_KEY_PAGE))) }
        }
        // Only while there is no key.
        val getKey = r.actionRow(R.string.pref_key_get, ctx.getString(R.string.pref_key_get_summary)) { openKeyPage() }
        val refreshGetKey: () -> Unit = {
            getKey.view.visibility = if (secrets.has(SecureStore.Secret.GEMINI_KEY)) View.GONE else View.VISIBLE
        }
        refreshGetKey()
        r.refreshers += refreshGetKey
        section(host, into, R.string.sub_ai,
            r.infoRow(ctx.getString(R.string.pref_ai_provider)) { ai.provider.label },
            r.keyRow(R.string.pref_gemini_key, SecureStore.Secret.GEMINI_KEY, secrets) { openKeyPage() },
            getKey.view,
            test.view)
        section(host, into, R.string.sub_models,
            r.textRow(R.string.pref_model, { ai.model }, singleLine = true) { ai.model = it },
            r.textRow(R.string.pref_fallback_model, { ai.fallbackModel }, singleLine = true) { ai.fallbackModel = it })
        section(host, into, R.string.sub_writing,
            r.textRow(R.string.pref_style, { ai.styleGuide }, singleLine = false) { ai.styleGuide = it },
            r.textRow(R.string.pref_examples, { ai.examples }, singleLine = false, help = R.string.pref_examples_help) { ai.examples = it })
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

    /** Backup file and sync (v0.7.4). The steps are in [BackupController]. */
    private fun backup(host: SettingsHost, into: LinearLayout) {
        val r = host.rows
        val ctx = into.context
        val b = host.backup
        fun str(@StringRes res: Int) = ctx.getString(res)
        fun note(@StringRes res: Int): (LinearLayout) -> Unit = { it.addView(r.text(str(res), 14f, r.subColor).apply { setLineSpacing(0f, 1.15f) }) }

        val password = r.actionRow(R.string.backup_password) { b.changePassword() }
        val refreshPassword: () -> Unit = {
            password.setSummary(str(if (b.hasPassword) R.string.backup_password_set else R.string.backup_password_none))
            password.view.visibility = if (b.state.lock) View.VISIBLE else View.GONE
        }
        refreshPassword()
        r.refreshers += refreshPassword
        section(host, into, R.string.sub_backup_lock,
            r.switchRow(R.string.backup_lock, R.string.backup_lock_summary, { b.state.lock }) { b.setLock(it) },
            password.view,
            r.expandRow(R.string.backup_why, null, null, note(R.string.backup_why_text)),
            r.expandRow(R.string.backup_what, null, null, note(R.string.backup_what_text)))

        val save = r.actionRow(R.string.backup_save) { b.save() }
        val restore = r.actionRow(R.string.backup_restore) { b.restore() }
        section(host, into, R.string.sub_backup_file,
            save.view,
            restore.view)

        // Both forms of the Drive part are built; the one that fits is shown.
        into.addView(r.subheader(R.string.sub_backup_drive))
        val connect = r.actionRow(R.string.sync_connect) { b.connect() }
        val off = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        section(host, off, null,
            connect.view)
        val on = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val now = r.actionRow(R.string.sync_now) { b.syncNow() }
        val account = r.actionRow(R.string.sync_account) {}
        account.view.isEnabled = false
        section(host, on, null,
            account.view,
            now.view,
            r.switchRow(R.string.sync_daily, R.string.sync_daily_summary, { b.state.daily }) { b.setDaily(it) },
            r.actionRow(R.string.sync_stop, danger = true) {
                r.confirm(R.string.sync_stop, R.string.sync_stop_confirm, R.string.sync_stop_yes) { b.stopSync() }
            }.view)
        into.addView(off)
        into.addView(on)
        val refreshSync: () -> Unit = {
            off.visibility = if (b.state.connected) View.GONE else View.VISIBLE
            on.visibility = if (b.state.connected) View.VISIBLE else View.GONE
            account.setSummary(b.state.account)
            now.setSummary(b.status())
            fun summary(row: SettingsRows.ActionRow, step: BackupController.Step, @StringRes text: Int) =
                row.setSummary(str(if (b.busy == step) R.string.sync_working else text))
            summary(save, BackupController.Step.SAVE, R.string.backup_save_summary)
            summary(restore, BackupController.Step.RESTORE, R.string.backup_restore_summary)
            summary(connect, BackupController.Step.SYNC, R.string.sync_connect_summary)
        }
        refreshSync()
        r.refreshers += refreshSync
    }

    private fun advanced(host: SettingsHost, into: LinearLayout) {
        val r = host.rows
        val ctx = into.context
        val size = r.infoRow(ctx.getString(R.string.sub_tap_log)) { Formatter.formatShortFileSize(ctx, TapLog.size(ctx)) }
        section(host, into, R.string.sub_tap_log,
            r.switchRow(R.string.pref_log_taps, R.string.pref_log_taps_summary, KeyboardSettings.LOG_TAPS, d.logTaps),
            size,
            r.expandRow(R.string.pref_report, ctx.getString(R.string.pref_report_summary), null) { report(host, it) },
            r.actionRow(R.string.pref_tap_log_delete, danger = true) {
                TapLog.clear(ctx) {
                    size.post {
                        r.refreshAll()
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
                    r.refreshAll()
                    Toast.makeText(ctx, R.string.reset_done, Toast.LENGTH_SHORT).show()
                }
            }.view)
    }

    /** Works out the typing report off the main thread and shows it, with a button to save it. */
    private fun report(host: SettingsHost, into: LinearLayout) {
        val r = host.rows
        val ctx = into.context
        val status = r.text(ctx.getString(R.string.report_working), 14f, r.subColor)
        into.addView(status)
        val s = KeyboardSettings.load(ctx)
        val head = listOf(
            "NexBoard ${AppUpdate.installed(ctx)}, height ${s.heightPortrait} %, theme ${s.style.name.lowercase()}, number row ${if (s.showNumberRow) "on" else "off"}, long press ${s.longPressMs} ms",
        )
        val app = ctx.applicationContext
        Thread {
            val text = runCatching { TapLog.report(app, head) }.getOrNull()
            into.post {
                if (status.parent !== into) return@post // closed meanwhile
                if (text == null) {
                    status.text = ctx.getString(R.string.report_none)
                    return@post
                }
                into.removeView(status)
                into.addView(r.linkButton(ctx.getString(R.string.report_save)) { host.saveReport(text) })
                into.addView(r.text(text, 12f, r.subColor).apply { setTextIsSelectable(true) })
            }
        }.start()
    }

    /** Is NexBoard the keyboard in use? */
    fun isCurrentKeyboard(ctx: Context): Boolean =
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("${ctx.packageName}/") == true

    private const val WORDS_SHOWN = 25
}
