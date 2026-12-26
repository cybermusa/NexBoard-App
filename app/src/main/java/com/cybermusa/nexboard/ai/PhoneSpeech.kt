package com.cybermusa.nexboard.ai

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.speech.RecognitionService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
 * started again and the pieces are joined. Uses [Context.getApplicationContext], defers restarts
 * via main [Handler], and retries once on ERROR_CLIENT (5) to avoid Android 13-15 IME binding races.
 */
class PhoneSpeech(context: Context, private val listener: Listener) {

    interface Listener {
        /** Text so far: finished pieces plus the live guess for the current one. */
        fun onText(text: String)

        /** 0..100, for the level bar. */
        fun onLevel(level: Int)

        /** Recognition is over (after [stop], or a fatal error). [text] may be empty. */
        fun onDone(text: String, error: Int?)
    }

    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private val pieces = mutableListOf<String>()
    private var live = ""
    private var stopping = false
    private var finished = false
    private var languageTag = "bn-BD"
    private var clientRetries = 0
    private val restartRunnable = Runnable { if (!finished && !stopping) listen() }

    /** When Stop was tapped, to log how long the last piece took to arrive. */
    var stopTappedAt = 0L
        private set

    val text: String get() = (pieces + live).filter { it.isNotBlank() }.joinToString(" ").trim()

    /**
     * What happened, for [VoiceStats]: one entry per piece ("r12" final result of 12 chars,
     * "p12" final was empty so the 12-char live guess was kept, "s12" the live guess restarted
     * after a pause so its 12 chars were kept as a piece, "e7" error 7). Lengths only.
     */
    val trace = mutableListOf<String>()

    /** Where the current recognizer session's pieces start in [pieces]. */
    private var sessionStart = 0

    fun start(languageTag: String) {
        this.languageTag = languageTag
        pieces.clear()
        live = ""
        stopping = false
        finished = false
        clientRetries = 0
        trace.clear()
        handler.removeCallbacks(restartRunnable)
        listen()
    }

    /** Ends recognition; [Listener.onDone] follows when the last piece is in. */
    fun stop() {
        if (finished) return
        stopping = true
        handler.removeCallbacks(restartRunnable)
        stopTappedAt = SystemClock.uptimeMillis()
        val r = recognizer
        if (r == null) finish(null) else r.stopListening()
    }

    /** Drops everything with no callback. */
    fun cancel() {
        finished = true
        handler.removeCallbacks(restartRunnable)
        release()
    }

    private fun listen() {
        if (finished) return
        val r = recognizer ?: createBestRecognizer(appContext).also {
            it.setRecognitionListener(callbacks)
            recognizer = it
        }
        sessionStart = pieces.size
        try {
            r.startListening(intent())
        } catch (e: Exception) {
            Log.w(TAG, "startListening failed", e)
            handleClientRetry(SpeechRecognizer.ERROR_CLIENT)
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        handler.removeCallbacks(restartRunnable)
        handler.postDelayed(restartRunnable, delayMs)
    }

    /** Recreates the recognizer once on ERROR_CLIENT (5) or ERROR_RECOGNIZER_BUSY (8). */
    private fun handleClientRetry(error: Int): Boolean {
        if (stopping || clientRetries >= MAX_CLIENT_RETRIES) return false
        clientRetries++
        trace += "retry$error"
        release()
        scheduleRestart(CLIENT_RETRY_DELAY_MS)
        return true
    }

    private fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
        // Let the user pause to think before the recognizer closes a piece. Google's service
        // reads these as Int (a Long is ignored), whatever the docs say.
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_000)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_000)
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
            val next = best(partialResults) ?: return
            Log.i(TAG, "partial ${next.length} (was ${live.length}, same start ${live.commonPrefixWith(next).length}) " +
                "unstable ${partialResults?.getString(UNSTABLE_TEXT)?.length ?: -1} keys ${partialResults?.keySet()}")
            if (live.isNotBlank() && (next.isBlank() || restarted(live, next))) {
                pieces += live
                trace += "s${live.length}"
            }
            live = next
            listener.onText(text)
        }

        override fun onResults(results: Bundle?) {
            if (finished) return
            val result = best(results).orEmpty()
            val piece = result.ifBlank { live }
            trace += if (result.isBlank() && live.isNotBlank()) "p${live.length}" else "r${result.length}"
            val kept = pieces.subList(sessionStart.coerceAtMost(pieces.size), pieces.size)
            if (result.isNotBlank() && kept.isNotEmpty() && result.length >= (kept + live).joinToString(" ").length * 7 / 10) {
                kept.clear()
                trace += "w"
            }
            live = ""
            if (piece.isNotBlank()) pieces += piece
            Log.i(TAG, "phone speech piece ${pieces.size}: ${trace.last()} (stopping=$stopping)")
            listener.onText(text)
            if (stopping) finish(null) else scheduleRestart(RESTART_DELAY_MS)
        }

        override fun onError(error: Int) {
            if (finished) return
            Log.i(TAG, "phone speech error $error (stopping=$stopping)")
            trace += "e$error"
            val pause = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            if (pause && !stopping) {
                if (live.isNotBlank()) pieces += live
                live = ""
                scheduleRestart(RESTART_DELAY_MS)
                return
            }
            val transient = error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
            if (transient && handleClientRetry(error)) {
                if (live.isNotBlank()) pieces += live
                live = ""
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
        handler.removeCallbacks(restartRunnable)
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

    private fun restarted(old: String, next: String): Boolean {
        if (old.isBlank() || next.isBlank() || next.length >= old.length) return false
        val common = old.commonPrefixWith(next).length
        return common * 2 < next.length || next.length * 2 < old.length
    }

    private fun best(b: Bundle?): String? =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()

    companion object {
        private const val TAG = "NexBoardAi"
        private const val RESTART_DELAY_MS = 60L
        private const val CLIENT_RETRY_DELAY_MS = 150L
        private const val MAX_CLIENT_RETRIES = 1

        /** Google's recognizer puts the not-yet-stable end of a partial guess here. */
        private const val UNSTABLE_TEXT = "android.speech.extra.UNSTABLE_TEXT"

        fun available(context: Context) =
            findGoogleService(context.applicationContext) != null ||
                SpeechRecognizer.isRecognitionAvailable(context.applicationContext)

        /**
         * On Chinese ROMs (Vivo OriginOS, ColorOS CN, HyperOS CN), the system default recognizer
         * is a Chinese voice engine (e.g. Jovi) that rejects Bangla with ERROR_CLIENT (5).
         * Binding directly to Google's RecognitionService bypasses the broken Chinese default.
         */
        private fun createBestRecognizer(context: Context): SpeechRecognizer {
            val google = findGoogleService(context)
            if (google != null) {
                Log.i(TAG, "binding speech recognizer directly to ${google.flattenToShortString()}")
                return SpeechRecognizer.createSpeechRecognizer(context, google)
            }
            return SpeechRecognizer.createSpeechRecognizer(context)
        }

        private fun findGoogleService(context: Context): ComponentName? {
            val services = runCatching {
                context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
            }.getOrNull().orEmpty()
            for (pkg in GOOGLE_SPEECH_PACKAGES) {
                val match = services.firstOrNull { it.serviceInfo?.packageName == pkg }?.serviceInfo
                if (match != null) return ComponentName(match.packageName, match.name)
            }
            return null
        }

        private val GOOGLE_SPEECH_PACKAGES = listOf(
            "com.google.android.tts",
            "com.google.android.as",
            "com.google.android.googlequicksearchbox",
        )

        @Suppress("UNUSED_PARAMETER")
        fun languageFor(mode: VoiceMode) = "bn-BD"
    }
}
