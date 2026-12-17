package com.barta.keyboard.ai

import android.util.Base64
import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Gemini over its REST API, with the user's own key (ported from VoiceQuill's GeminiClient).
 * Main model Flash-Lite. When it is busy (429/5xx or no reply in time) it is tried twice more
 * after short waits, and only then the backup model: the backup is a bigger "thinking" model that
 * can take 20 s or more, which is what made some voice messages take 20–40 s (seen on 2026-12-17:
 * Flash-Lite 503, then the backup timed out after 20 s, then Flash-Lite answered in 1.6 s).
 * Every call has a hard total time limit, so a busy Gemini gives an error with "Send again"
 * instead of a long wait. One shared HTTP client keeps the connection open between calls, and
 * [warmUp] opens it while the user is still speaking.
 */
class GeminiProvider(
    private val secrets: SecureStore,
    private val settings: AiSettings,
) : AiProvider {

    override fun fromAudio(audio: File, mimeType: String, system: String, task: String, withMeaning: Boolean): AiResult {
        val data = Base64.encodeToString(audio.readBytes(), Base64.NO_WRAP)
        val parts = JSONArray()
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", mimeType).put("data", data)))
            .put(JSONObject().put("text", task))
        return generate(system, parts, AUDIO_TIMEOUT_MS, AUDIO_TOTAL_MS, withMeaning)
    }

    override fun fromText(system: String, prompt: String, withMeaning: Boolean): AiResult =
        generate(system, JSONArray().put(JSONObject().put("text", prompt)), TEXT_TIMEOUT_MS, TEXT_TOTAL_MS, withMeaning)

    override fun warmUp() {
        val key = secrets.get(SecureStore.Secret.GEMINI_KEY)
        if (key.isBlank()) return
        runCatching {
            val request = Request.Builder()
                .url("$BASE/models?pageSize=1")
                .header("x-goog-api-key", key)
                .build()
            HTTP.newCall(request).execute().close()
        }
    }

    private fun generate(system: String, parts: JSONArray, readTimeoutMs: Int, totalMs: Long, withMeaning: Boolean): AiResult {
        val key = secrets.get(SecureStore.Secret.GEMINI_KEY)
        if (key.isBlank()) throw AiException("Add your Gemini API key in Barta settings (Voice & AI).")

        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put(
                "generationConfig", JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("responseSchema", schema(withMeaning)),
            )

        val primary = settings.model
        val backup = settings.fallbackModel.takeIf { it.isNotBlank() && it != primary }
        val plan = listOfNotNull(
            primary to 0L,
            primary to FIRST_RETRY_DELAY_MS,
            primary to RETRY_DELAY_MS,
            backup?.let { it to 0L },
        )

        val started = System.currentTimeMillis()
        var lastError: AiException? = null
        val deadline = started + totalMs
        for ((model, delay) in plan) {
            if (delay > 0) Thread.sleep(delay)
            while (true) {
                val left = deadline - System.currentTimeMillis()
                if (left < MIN_ATTEMPT_MS) throw lastError ?: AiException("Gemini took too long to reply. Please try again.")
                val mode = thinkModes[model] ?: ThinkMode.MINIMAL
                val attemptStart = System.currentTimeMillis()
                try {
                    val text = post(model, key, payloadFor(body, mode), minOf(readTimeoutMs.toLong(), left))
                    Log.i(TAG, "$model ok in ${System.currentTimeMillis() - attemptStart} ms (thinking $mode)")
                    thinkModes[model] = mode
                    return parse(text).copy(model = model, elapsedMs = System.currentTimeMillis() - started)
                } catch (e: HttpError) {
                    Log.i(TAG, "$model HTTP ${e.code} after ${System.currentTimeMillis() - attemptStart} ms")
                    // This model does not accept that way of turning thinking down: try the next way.
                    if (e.code == 400 && mode != ThinkMode.NONE && rejectsThinking(e.body)) {
                        thinkModes[model] = ThinkMode.entries[mode.ordinal + 1]
                        continue
                    }
                    lastError = AiException(errorMessage(model, e.code, e.body))
                    if (!e.retryable) throw lastError
                    break
                }
            }
        }
        throw lastError ?: AiException("Something went wrong")
    }

    /** How we ask the model to skip most of its "thinking", which is what makes replies slow. */
    private enum class ThinkMode { MINIMAL, LOW, NONE }

    private fun rejectsThinking(body: String) =
        body.contains("thinking", ignoreCase = true) || body.contains("invalid argument", ignoreCase = true)

    private fun payloadFor(base: JSONObject, mode: ThinkMode): ByteArray {
        val body = JSONObject(base.toString())
        val config = body.getJSONObject("generationConfig")
        when (mode) {
            ThinkMode.MINIMAL -> config.put("thinkingConfig", JSONObject().put("thinkingLevel", "minimal"))
            ThinkMode.LOW -> config.put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
            ThinkMode.NONE -> Unit
        }
        return body.toString().toByteArray(Charsets.UTF_8)
    }

    private class HttpError(val code: Int, val body: String) : Exception() {
        val retryable: Boolean get() = code == 429 || code in 500..599
    }

    private fun post(model: String, key: String, payload: ByteArray, readTimeoutMs: Long): String {
        val request = Request.Builder()
            .url("$BASE/models/$model:generateContent")
            .header("x-goog-api-key", key)
            .post(payload.toRequestBody(JSON))
            .build()
        val client = HTTP.newBuilder()
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw HttpError(response.code, text)
                return text
            }
        } catch (e: java.net.SocketTimeoutException) {
            throw HttpError(504, "")
        } catch (e: IOException) {
            throw AiException("No internet connection (${e.message ?: e.javaClass.simpleName})")
        }
    }

    /** The reply fields. The Bangla meaning only when it is shown (Listen): it doubles the writing. */
    private fun schema(withMeaning: Boolean): JSONObject {
        val fields = if (withMeaning) listOf("message", "meaning_bn", "language") else listOf("message", "language")
        val props = JSONObject()
        fields.forEach { props.put(it, JSONObject().put("type", "STRING")) }
        return JSONObject()
            .put("type", "OBJECT")
            .put("properties", props)
            .put("required", JSONArray(fields))
            .put("propertyOrdering", JSONArray(fields))
    }

    private fun parse(text: String): AiResult {
        val root = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw AiException("Could not read Gemini's reply")
        }
        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val reason = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            throw AiException("Gemini gave no reply" + if (reason.isNotEmpty()) " ($reason)" else "")
        }
        val candidate = candidates.getJSONObject(0)
        val parts = candidate.optJSONObject("content")?.optJSONArray("parts")
        val out = StringBuilder()
        for (i in 0 until (parts?.length() ?: 0)) {
            val part = parts!!.getJSONObject(i)
            if (part.optBoolean("thought")) continue
            out.append(part.optString("text"))
        }
        val raw = out.toString().trim()
        if (raw.isEmpty()) throw AiException("Empty reply (${candidate.optString("finishReason", "?")})")
        val json = try {
            JSONObject(raw.removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
        } catch (e: JSONException) {
            return AiResult(raw)
        }
        return AiResult(
            message = json.optString("message").trim(),
            meaningBn = json.optString("meaning_bn").trim(),
            language = json.optString("language").trim(),
        )
    }

    private fun errorMessage(model: String, code: Int, body: String): String {
        val apiMessage = try {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        } catch (e: JSONException) {
            ""
        }
        val hint = when (code) {
            400 -> if (apiMessage.contains("API key", ignoreCase = true)) "The Gemini key is wrong." else "Bad request."
            401, 403 -> "The Gemini key is wrong or has no permission."
            404 -> "Model $model was not found. Check the model name in settings."
            429 -> "Gemini limit reached. Try again a bit later."
            504 -> "Gemini took too long to reply. Please try again."
            in 500..599 -> "Gemini is busy right now. Try again a bit later."
            else -> "Something went wrong."
        }
        return "$hint (HTTP $code)"
    }

    companion object {
        private const val TAG = "BartaAi"
        private const val FIRST_RETRY_DELAY_MS = 300L
        private const val RETRY_DELAY_MS = 1_200L
        /**
         * Flash-Lite answers text in 1–2.5 s; a call still waiting after this is stuck, so retry.
         * Was 10 s: on 2026-12-17 one call hung for the full 10 s, and the retry took 1 s.
         */
        private const val TEXT_TIMEOUT_MS = 5_000
        private const val AUDIO_TIMEOUT_MS = 30_000
        /** Hard limits for one whole call, retries included. */
        private const val TEXT_TOTAL_MS = 12_000L
        private const val AUDIO_TOTAL_MS = 40_000L
        /** Not worth starting another try with less time than this left. */
        private const val MIN_ATTEMPT_MS = 2_500L
        private const val BASE = "https://generativelanguage.googleapis.com/v1beta"
        private val JSON = "application/json; charset=utf-8".toMediaType()

        /** One client for all calls, so the connection to Gemini is kept open and reused. */
        private val HTTP: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .build()
        }

        /** Which thinking setting each model accepted, so a refusal is only paid for once. */
        private val thinkModes = ConcurrentHashMap<String, ThinkMode>()
    }
}
