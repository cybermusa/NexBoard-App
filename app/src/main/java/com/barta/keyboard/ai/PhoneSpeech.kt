package com.barta.keyboard.ai

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * The phone's own speech recognition (Android [SpeechRecognizer], usually Google's), used as the
 * fast voice path: speech → raw text here, then the AI only fixes the text.
 *
 * The recognizer stops by itself after a pause, so while the user has not tapped Stop it is
 * started again and the pieces are joined. Main thread only.
 */
class PhoneSpeech(private val context: Context, private val listener: Listener) {

    interface Listener {
        /** Text so far: finished pieces plus the live guess for the current one. */
        fun onText(text: String)

        /** 0..100, for the level bar. */
        fun onLevel(level: Int)

        /** Recognition is over (after [stop], or a fatal error). [text] may be empty. */
        fun onDone(text: String, error: Int?)
    }

    private var recognizer: SpeechRecognizer? = null
    private val pieces = mutableListOf<String>()
    private var live = ""
    private var stopping = false
    private var finished = false
    private var languageTag = "bn-BD"

    /** When Stop was tapped, to log how long the last piece took to arrive. */
    var stopTappedAt = 0L
        private set

    val text: String get() = (pieces + live).filter { it.isNotBlank() }.joinToString(" ").trim()

    fun start(languageTag: String) {
        this.languageTag = languageTag
        pieces.clear()
        live = ""
        stopping = false
        finished = false
        listen()
    }

    /** Ends recognition; [Listener.onDone] follows when the last piece is in. */
    fun stop() {
        if (finished) return
        stopping = true
        stopTappedAt = SystemClock.uptimeMillis()
        val r = recognizer
        if (r == null) finish(null) else r.stopListening()
    }

    /** Drops everything with no callback. */
    fun cancel() {
        finished = true
        release()
    }

    /** One recognizer for the whole message: re-creating it after each piece loses the connection. */
    private fun listen() {
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also {
            it.setRecognitionListener(callbacks)
            recognizer = it
        }
        r.startListening(intent())
    }

    private fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        // Let the user pause to think before the recognizer closes a piece. Google's service
        // reads these as Int (a Long is ignored), whatever the docs say.
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500)
        if (Build.VERSION.SDK_INT >= 33) putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
    }

    private val callbacks = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onRmsChanged(rmsdB: Float) {
            // Roughly -2 (silence) to 10 (loud speech).
            listener.onLevel(((rmsdB + 2f) * 100f / 12f).toInt().coerceIn(0, 100))
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (finished) return
            live = best(partialResults) ?: return
            listener.onText(text)
        }

        override fun onResults(results: Bundle?) {
            if (finished) return
            val piece = best(results).orEmpty()
            live = ""
            if (piece.isNotBlank()) pieces += piece
            Log.i(TAG, "phone speech piece ${pieces.size}: ${piece.length} chars")
            listener.onText(text)
            if (stopping) finish(null) else listen()
        }

        override fun onError(error: Int) {
            if (finished) return
            Log.i(TAG, "phone speech error $error (stopping=$stopping)")
            // A pause with nothing heard ends a piece: just keep listening.
            val pause = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            if (pause && !stopping) {
                if (live.isNotBlank()) pieces += live
                live = ""
                listen()
                return
            }
            if (live.isNotBlank()) pieces += live
            live = ""
            finish(if (pause || text.isNotEmpty()) null else error)
        }
    }

    private fun finish(error: Int?) {
        if (finished) return
        finished = true
        release()
        listener.onDone(text, error)
    }

    private fun release() {
        recognizer?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
        }
        recognizer = null
    }

    private fun best(b: Bundle?): String? =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()

    companion object {
        private const val TAG = "BartaAi"

        fun available(context: Context) = SpeechRecognizer.isRecognitionAvailable(context)

        /**
         * The language the recognizer listens for. The user mostly speaks Bangla, also for EN
         * and VI output, and Bangla recognition still writes English words it hears (in Bangla
         * or English letters), which the AI can read. English recognition turns Bangla into
         * nonsense, so Bangla is the safer choice for every mode.
         */
        @Suppress("UNUSED_PARAMETER")
        fun languageFor(mode: VoiceMode) = "bn-BD"
    }
}
