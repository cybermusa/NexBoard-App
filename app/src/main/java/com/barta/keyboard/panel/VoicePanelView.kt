package com.barta.keyboard.panel

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import com.barta.keyboard.R
import com.barta.keyboard.ai.AiPrompts
import com.barta.keyboard.ai.AiProvider
import com.barta.keyboard.ai.AiResult
import com.barta.keyboard.ai.AiRunner
import com.barta.keyboard.ai.AiSettings
import com.barta.keyboard.ai.AudioRecorder
import com.barta.keyboard.ai.GoogleTranslate
import com.barta.keyboard.ai.RefineAction
import com.barta.keyboard.ai.SecureStore
import com.barta.keyboard.ai.VoiceMode
import com.barta.keyboard.keyboard.KeyboardTheme

/**
 * Voice typing. Opening the panel starts recording at once in the chosen mode (বাংলা / EN / VI);
 * Stop sends the audio to the AI, which returns the message:
 * - বাংলা and EN: inserted straight away (Undo can take it back).
 * - VI: preview first, with the official Google Translate Vietnamese → English under it.
 * - Listen: records a client's voice message from the speaker; shows the transcript and its
 *   Bangla meaning.
 *
 * Fail-safe: a finished recording is kept ([AudioRecorder.pending]) until its text is in. If the
 * AI call fails it can be sent again, and if the keyboard closed mid-way, the next open offers it.
 */
@SuppressLint("ViewConstructor")
class VoicePanelView(
    context: Context,
    private val theme: KeyboardTheme,
    private val actions: PanelActions,
) : FrameLayout(context) {

    private val ui = AiUi(context, theme, actions)
    private val settings = AiSettings.get(context)
    private val recorder = AudioRecorder(context)
    private val handler = Handler(Looper.getMainLooper())
    private var job: AiRunner.Job? = null
    private var listening = false
    private var startedAt = 0L

    private val modeChips = mutableMapOf<VoiceMode, android.widget.TextView>()
    private val listenChip: android.widget.TextView
    private val body = FrameLayout(context)

    private val ticker = object : Runnable {
        override fun run() {
            if (!recorder.isRecording) return
            updateRecording()
            handler.postDelayed(this, 120L)
        }
    }

    // Recording state views, kept to update the timer and level.
    private var timerText: android.widget.TextView? = null
    private var levelBar: View? = null
    private var levelTrack: FrameLayout? = null

    init {
        setBackgroundColor(theme.background)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
        }
        val top = ui.row(Gravity.CENTER_VERTICAL)
        VoiceMode.entries.forEach { m ->
            val chip = ui.chip(m.label) { chooseMode(m) }
            modeChips[m] = chip
            top.addView(chip)
            top.addView(ui.gapH(6))
        }
        top.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        listenChip = ui.chip(context.getString(R.string.voice_listen)) { toggleListen() }
        top.addView(listenChip)
        column.addView(top)
        column.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = ui.dp(8) })
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        styleChips()
    }

    /** Called each time the mic button opens the panel. */
    fun open() {
        listening = false
        styleChips()
        if (recorder.waiting() != null) showPending() else start()
    }

    /** Called when the panel closes or the keyboard hides: stop without sending. */
    fun stopAll(keepRecording: Boolean = true) {
        handler.removeCallbacks(ticker)
        if (recorder.isRecording) {
            // The keyboard closed while recording: keep a real recording for the next open.
            val long = SystemClock.uptimeMillis() - startedAt > 2_000
            if (keepRecording && long && recorder.stop()) recorder.keep() else recorder.cancel()
        }
        job?.cancel()
        job = null
    }

    private fun chooseMode(m: VoiceMode) {
        settings.voiceMode = m
        if (listening) {
            listening = false
            stopAll()
            styleChips()
            start()
        } else {
            styleChips()
        }
    }

    private fun toggleListen() {
        listening = !listening
        stopAll()
        styleChips()
        start()
    }

    private fun styleChips() {
        val mode = settings.voiceMode
        modeChips.forEach { (m, chip) -> ui.styleChip(chip, !listening && m == mode) }
        ui.styleChip(listenChip, listening)
    }

    // ------------------------------------------------------------ states

    private fun start() {
        stopAll()
        recorder.pending.delete() // a new recording replaces one that was never sent
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showError(context.getString(R.string.voice_need_mic), context.getString(R.string.voice_open_settings)) { actions.openSettings() }
            return
        }
        try {
            recorder.start()
        } catch (e: Exception) {
            showError(context.getString(R.string.voice_mic_busy), context.getString(R.string.ai_try_again)) { start() }
            return
        }
        startedAt = SystemClock.uptimeMillis()
        showRecording()
        handler.post(ticker)
    }

    private fun showRecording() {
        val col = column()
        col.addView(
            ui.text(context.getString(if (listening) R.string.voice_hint_listen else R.string.voice_hint_speak), 14f, theme.hint).apply {
                gravity = Gravity.CENTER
            },
        )
        val timer = ui.text("0:00", 28f, theme.label, bold = true).apply { gravity = Gravity.CENTER }
        col.addView(timer, wrap().apply { topMargin = ui.dp(6) })
        val track = FrameLayout(context).apply { background = PanelUi.rounded(theme.key, ui.dp(3).toFloat()) }
        val bar = View(context).apply { background = PanelUi.rounded(theme.accent, ui.dp(3).toFloat()) }
        track.addView(bar, LayoutParams(0, LayoutParams.MATCH_PARENT))
        col.addView(track, LinearLayout.LayoutParams(ui.dp(180), ui.dp(6)).apply { topMargin = ui.dp(8) })

        val stop = ImageView(context).apply {
            setImageDrawable(PanelUi.icon(context, R.drawable.ic_stop, theme.background))
            scaleType = ImageView.ScaleType.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(theme.accent)
            }
            contentDescription = context.getString(R.string.voice_stop)
            setOnClickListener {
                actions.keyFeedback(it)
                finishRecording()
            }
        }
        col.addView(stop, LinearLayout.LayoutParams(ui.dp(64), ui.dp(64)).apply { topMargin = ui.dp(12) })
        col.addView(ui.button(context.getString(R.string.ai_cancel)) { cancel() }, wrap().apply { topMargin = ui.dp(10) })
        setBody(col)
        timerText = timer
        levelTrack = track
        levelBar = bar
    }

    private fun updateRecording() {
        val secs = (SystemClock.uptimeMillis() - startedAt) / 1000
        timerText?.text = "%d:%02d".format(secs / 60, secs % 60)
        val track = levelTrack ?: return
        val bar = levelBar ?: return
        val w = track.width * recorder.level() / 100
        if (bar.layoutParams.width != w) {
            bar.layoutParams = bar.layoutParams.apply { width = w }
        }
        if (secs * 1000 >= AudioRecorder.MAX_DURATION_MS) finishRecording()
    }

    private fun finishRecording() {
        handler.removeCallbacks(ticker)
        val elapsed = SystemClock.uptimeMillis() - startedAt
        if (!recorder.stop()) {
            val message = if (elapsed < 1_500) R.string.voice_too_short else R.string.voice_no_audio
            showError(context.getString(message), context.getString(R.string.ai_try_again)) { start() }
            return
        }
        send(recorder.keep(), listening)
    }

    /** Sends a kept recording to the AI. On failure the same audio can be sent again. */
    private fun send(file: java.io.File, listen: Boolean) {
        showWorking()
        val mode = settings.voiceMode
        val token = actions.fieldToken()
        val mime = recorder.mimeType
        val appContext = context.applicationContext
        job = AiRunner.run({
            val provider = AiProvider.create(appContext)
            val system = AiPrompts.system(settings)
            var result = provider.fromAudio(file, mime, system, if (listen) AiPrompts.listen() else AiPrompts.compose(mode))
            // VI mode must give Vietnamese. If the model answered in English anyway, translate it.
            if (!listen && mode == VoiceMode.VI && result.message.isNotBlank() && !isVietnamese(result)) {
                result = provider.fromText(system, AiPrompts.refine(result.message, RefineAction.TO_VI))
            }
            val vi = !listen && (mode == VoiceMode.VI || isVietnamese(result))
            val viCheck = if (vi) translateCheck(appContext, result.message) else null
            Triple(result, viCheck, vi)
        }) { r ->
            job = null
            r.onSuccess { (result, check, vi) ->
                file.delete()
                onResult(result, check, vi, listen, token)
            }
            r.onFailure {
                showError(
                    AiRunner.message(it),
                    context.getString(R.string.voice_send_again),
                    secondary = context.getString(R.string.voice_speak_again) to { start() },
                ) { send(file, listen) }
            }
        }
    }

    /** The keyboard closed before the last recording became text: offer to send it now. */
    private fun showPending() {
        val col = column()
        col.addView(ui.text(context.getString(R.string.voice_pending), 15f).apply { gravity = Gravity.CENTER }, wrap())
        val buttons = ui.row()
        buttons.addView(ui.button(context.getString(R.string.voice_pending_delete)) { start() })
        buttons.addView(ui.gapH(10))
        buttons.addView(ui.button(context.getString(R.string.voice_pending_send), primary = true) { send(recorder.pending, false) })
        col.addView(buttons, wrap().apply { topMargin = ui.dp(14) })
        setBody(col)
    }

    private fun onResult(result: AiResult, check: Result<String>?, vi: Boolean, listen: Boolean, token: Int) {
        if (result.message.isBlank()) {
            showError(context.getString(R.string.voice_no_speech), context.getString(R.string.voice_speak_again)) { start() }
            return
        }
        when {
            listen -> showListenResult(result)
            vi -> showViPreview(result.message, check, token)
            else -> {
                if (actions.fieldToken() != token) {
                    showError(context.getString(R.string.ai_field_changed), context.getString(R.string.voice_speak_again)) { start() }
                    return
                }
                actions.insertDictation(result.message)
                actions.closePanel()
            }
        }
    }

    private fun showViPreview(message: String, check: Result<String>?, token: Int) {
        val col = column(Gravity.TOP)
        val checkText = check?.fold({ it }, { AiRunner.message(it) }) ?: context.getString(R.string.ai_need_translate_key)
        col.addView(ui.preview(message, context.getString(R.string.ai_check_title), checkText), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val buttons = ui.row()
        buttons.addView(ui.button(context.getString(R.string.voice_speak_again)) { start() })
        buttons.addView(ui.gapH(10))
        buttons.addView(ui.button(context.getString(R.string.ai_insert), primary = true) {
            if (actions.fieldToken() != token) {
                showError(context.getString(R.string.ai_field_changed), context.getString(R.string.voice_speak_again)) { start() }
                return@button
            }
            actions.insertDictation(message)
            actions.closePanel()
        })
        col.addView(buttons, wrap().apply { topMargin = ui.dp(8) })
        setBody(col)
    }

    private fun showListenResult(result: AiResult) {
        val col = column(Gravity.TOP)
        col.addView(
            ui.preview(result.message, context.getString(R.string.voice_meaning_title), result.meaningBn.ifBlank { result.message }, theme.label),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        val buttons = ui.row()
        buttons.addView(ui.button(context.getString(R.string.voice_listen_again)) { start() })
        buttons.addView(ui.gapH(10))
        buttons.addView(ui.button(ui.closeLabel(), primary = true) { actions.closePanel() })
        col.addView(buttons, wrap().apply { topMargin = ui.dp(8) })
        setBody(col)
    }

    private fun showWorking() {
        val col = column()
        col.addView(ProgressBar(context).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(theme.accent)
        }, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)))
        col.addView(
            ui.text(context.getString(if (listening) R.string.voice_working_listen else R.string.voice_working), 15f).apply { gravity = Gravity.CENTER },
            wrap().apply { topMargin = ui.dp(10) },
        )
        col.addView(ui.button(context.getString(R.string.ai_cancel)) { cancel() }, wrap().apply { topMargin = ui.dp(12) })
        setBody(col)
    }

    private fun showError(message: String, retryLabel: String, secondary: Pair<String, () -> Unit>? = null, retry: () -> Unit) {
        val col = column()
        col.addView(ui.text(message, 15f).apply { gravity = Gravity.CENTER }, wrap())
        val buttons = ui.row()
        buttons.addView(ui.button(ui.closeLabel()) { actions.closePanel() })
        buttons.addView(ui.gapH(10))
        if (secondary != null) {
            buttons.addView(ui.button(secondary.first, onClick = secondary.second))
            buttons.addView(ui.gapH(10))
        }
        buttons.addView(ui.button(retryLabel, primary = true, onClick = retry))
        col.addView(buttons, wrap().apply { topMargin = ui.dp(14) })
        setBody(col)
    }

    private fun cancel() {
        stopAll(keepRecording = false)
        recorder.pending.delete()
        actions.closePanel()
    }

    private fun column(gravity: Int = Gravity.CENTER) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        this.gravity = gravity or Gravity.CENTER_HORIZONTAL
    }

    private fun wrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    private fun setBody(v: View) {
        timerText = null
        levelBar = null
        levelTrack = null
        body.removeAllViews()
        body.addView(v, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onDetachedFromWindow() {
        stopAll()
        super.onDetachedFromWindow()
    }

    companion object {
        /** Letters only Vietnamese uses (ă ơ ư đ and the stacked tone marks). */
        private val VI_LETTERS = Regex("[ăơưđĂƠƯĐạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ]")

        private fun isVietnamese(r: AiResult) =
            r.language.contains("viet", ignoreCase = true) && VI_LETTERS.containsMatchIn(r.message)

        private fun translateCheck(context: Context, text: String): Result<String>? {
            val translate = GoogleTranslate(SecureStore.get(context))
            if (!translate.hasKey) return null
            return runCatching { translate.viToEn(text) }
        }
    }
}
