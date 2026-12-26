package com.cybermusa.nexboard.ai

import android.util.Base64
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Live speech-to-text over one WebSocket to Gemini's Live API (a transcription-only model).
 *
 * The audio goes out while the user is still speaking and the words come back piece by piece,
 * so at Stop only the last moment is still being written. The text then goes to the normal AI
 * as text (fast), which writes the message in the chosen mode.
 *
 * - [open] at the start of recording (the connection is made while the user talks).
 * - [send] every 100 ms frame of 16 kHz PCM. Frames wait in a queue until the session is ready.
 * - [finish] at Stop: tells the server the audio is over and waits a moment for the last words.
 *   Returns null if streaming did not work; the caller then sends the whole recording instead.
 *
 * Plain "VERBATIM" mode: each final piece is the text of one stretch of speech, appended in order.
 * The API key goes in the URL, as the Live API requires; the URL is never logged.
 */
class LiveTranscript(private val key: String) {

    private val lock = Object()
    private var ws: WebSocket? = null
    private var gen = 0
    private var model = workingModel ?: MODELS.first()
    private var ready = false
    private var closed = false
    private var failure: String? = null
    private val queue = ArrayList<String>()

    private val finals = StringBuilder()
    private var interim = ""
    private var lastMessageAt = 0L
    private var lastFinalAt = 0L
    private var pieces = 0
    private val startedAt = now()
    private var readyAfter = -1L

    /** For the timing log: how the stream went (no text). */
    @Volatile
    var trace = ""
        private set

    /** The words heard so far (finished pieces plus the current guess), for the live view. */
    val textSoFar: String
        get() = synchronized(lock) { join(finals.toString(), interim) }

    fun open() = synchronized(lock) { connect() }

    private fun connect() {
        val request = try {
            Request.Builder().url("$ENDPOINT?key=$key").build()
        } catch (e: Exception) {
            failLocked("bad url")
            return
        }
        ws = HTTP.newWebSocket(request, Listener(++gen))
    }

    private fun setupJson(): String = JSONObject().put(
        "setup",
        JSONObject()
            .put("model", "models/$model")
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT")))
            // Restrict live transcription strictly to Bangla and English (block Hindi/other languages).
            .put(
                "inputAudioTranscription",
                JSONObject().put("languageCodes", JSONArray().put("bn-BD").put("en-US")),
            ),
    ).toString()

    /** One frame of 16 kHz mono 16-bit little-endian PCM. Safe to call from any thread. */
    fun send(pcm: ByteArray) {
        val data = Base64.encodeToString(pcm, Base64.NO_WRAP)
        out("{\"realtimeInput\":{\"audio\":{\"data\":\"$data\",\"mimeType\":\"audio/pcm;rate=16000\"}}}")
    }

    private fun out(msg: String) = synchronized(lock) {
        if (failure != null || closed) return@synchronized
        if (ready) ws?.send(msg) else if (queue.size < MAX_QUEUE) queue.add(msg)
    }

    /**
     * Ends the audio and waits for the last words. Returns the whole text ("" if nothing was
     * said), or null if the stream broke or never got ready, so the caller uses the recording.
     */
    fun finish(): String? {
        val endAt = now()
        synchronized(lock) {
            if (failure == null && !closed) {
                val end = "{\"realtimeInput\":{\"audioStreamEnd\":true}}"
                if (ready) ws?.send(end) else queue.add(end)
            }
            // The user was quiet for a while before Stop and nothing is pending: all words are in.
            val settled = interim.isBlank() && lastMessageAt > 0 && endAt - lastMessageAt > SETTLED_MS
            val minWait = if (settled) 0L else MIN_WAIT_MS
            while (true) {
                val t = now()
                if (failure != null) {
                    trace = trace("failed: $failure")
                    return null
                }
                if (!ready && t - endAt >= NOT_READY_MS) {
                    trace = trace("never ready")
                    return null
                }
                val finalAfterEnd = lastFinalAt >= endAt
                val quiet = t - lastMessageAt >= QUIET_MS
                if (ready && interim.isBlank() && quiet && (finalAfterEnd || t - endAt >= minWait)) break
                if (t - endAt >= MAX_WAIT_MS) break
                try {
                    lock.wait(40)
                } catch (e: InterruptedException) {
                    return null
                }
            }
            val text = join(finals.toString(), interim).trim()
            trace = trace("waited ${now() - endAt} ms after Stop, ${if (interim.isBlank()) "all final" else "last words were a guess"}")
            return text
        }
    }

    fun close() {
        val socket = synchronized(lock) {
            if (closed) return
            closed = true
            lock.notifyAll()
            ws
        }
        try {
            socket?.close(1000, null)
        } catch (_: Exception) {
        }
    }

    private fun trace(end: String) =
        "model $model, ready after ${readyAfter} ms, $pieces pieces, $end"

    // ------------------------------------------------------------ from the server

    private fun onMessage(raw: String) {
        val json = try {
            JSONObject(raw)
        } catch (_: Exception) {
            return
        }
        synchronized(lock) {
            when {
                json.has("setupComplete") -> {
                    ready = true
                    readyAfter = now() - startedAt
                    workingModel = model
                    queue.forEach { ws?.send(it) }
                    queue.clear()
                }
                json.has("error") -> failLocked("server error")
                json.has("serverContent") -> {
                    val content = json.optJSONObject("serverContent") ?: return
                    val final = textOf(content, "inputTranscription", "input_transcription")
                    val guess = textOf(content, "interimInputTranscription", "interim_input_transcription")
                    if (guess != null) {
                        interim = guess
                        lastMessageAt = now()
                    }
                    if (final != null) {
                        addFinal(final)
                        interim = ""
                        lastMessageAt = now()
                        lastFinalAt = lastMessageAt
                    }
                }
            }
            lock.notifyAll()
        }
    }

    private fun textOf(content: JSONObject, vararg names: String): String? {
        for (n in names) content.optJSONObject(n)?.let { if (it.has("text")) return it.optString("text") }
        return null
    }

    /** Appends a finished piece, skipping it if the server sent the same words twice. */
    private fun addFinal(piece: String) {
        val p = piece.trim()
        if (p.isEmpty()) return
        val have = norm(finals.toString())
        val add = norm(p)
        if (add.length >= 8 && have.endsWith(add)) return
        pieces++
        if (finals.isNotEmpty()) finals.append(' ')
        finals.append(p)
    }

    private fun onClosed(id: Int, code: Int, reason: String) = synchronized(lock) {
        if (id != gen || closed || failure != null) return@synchronized
        // The newer model is not available for this key: try the older one, keeping the audio.
        val next = MODELS.getOrNull(MODELS.indexOf(model) + 1)
        if (!ready && next != null && MODEL_MISSING.containsMatchIn(reason)) {
            Log.i(TAG, "live model $model refused ($code), trying $next")
            model = next
            connect()
            return@synchronized
        }
        failLocked("closed $code ${scrub(reason).take(80)}")
    }

    private fun failLocked(reason: String) {
        if (failure == null) {
            failure = reason
            Log.i(TAG, "live transcript: $reason")
        }
        lock.notifyAll()
    }

    private fun scrub(s: String) = if (key.isBlank()) s else s.replace(key, "…")

    private inner class Listener(private val id: Int) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronized(lock) {
                if (id != gen || closed) {
                    webSocket.close(1000, null)
                    return
                }
                ws = webSocket
            }
            webSocket.send(setupJson())
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (id == gen) this@LiveTranscript.onMessage(text)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (id == gen) this@LiveTranscript.onMessage(bytes.utf8())
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            onClosed(id, code, reason)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            synchronized(lock) {
                if (id != gen || closed) return
                failLocked("${t.javaClass.simpleName} (http ${response?.code ?: 0})")
            }
        }
    }

    companion object {
        private const val TAG = "NexBoardAi"
        private const val ENDPOINT =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

        /** Newest first; the next one is tried if a model is refused. */
        private val MODELS = listOf("gemini-transcribe-live-1", "gemini-3.5-transcribe-live")
        private val MODEL_MISSING = Regex("not found|not supported|unsupported|invalid|model", RegexOption.IGNORE_CASE)

        /** The model that worked last time, so a refusal is only paid for once. */
        @Volatile
        private var workingModel: String? = null

        /** No new words for this long after the last message: the text is settled. */
        private const val QUIET_MS = 120L
        /** Wait at least this long after Stop for words still on their way... */
        private const val MIN_WAIT_MS = 200L
        /** ...unless the last message is older than this (the user was quiet before Stop). */
        private const val SETTLED_MS = 900L
        /** Never wait longer than this after Stop; then the current guess is used. */
        private const val MAX_WAIT_MS = 1_100L
        /** Still no session this long after Stop: use the recording instead. */
        private const val NOT_READY_MS = 1_200L
        /** About 10 minutes of 100 ms frames. */
        private const val MAX_QUEUE = 6_000

        private val HTTP: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(15, TimeUnit.SECONDS)
                .build()
        }

        private fun now() = System.nanoTime() / 1_000_000

        /** Letters, digits and Bangla vowel signs only, lower case: for spotting repeats. */
        private fun norm(t: String) = buildString {
            for (c in t) {
                val type = Character.getType(c)
                if (c.isLetterOrDigit() || type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt()) {
                    append(c.lowercaseChar())
                }
            }
        }

        private fun join(a: String, b: String): String = when {
            b.isBlank() -> a
            a.isBlank() -> b
            else -> "${a.trimEnd()} ${b.trim()}"
        }
    }
}
