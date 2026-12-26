package com.cybermusa.nexboard.ai

import android.util.Base64
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Gemini over its REST API, with the user's own key (ported from VoiceQuill's GeminiClient).
 * Main model Flash-Lite. When it has not answered after a moment, or says it is busy, the backup
 * model is asked beside it and the first answer is used ([FirstAnswer]); after a longer wait both
 * are asked once more. The later tries go over a second connection, because a call can also hang
 * on a dead one. Every message has a hard total time limit, so a busy Gemini gives an error with
 * "Send again" instead of a long wait. The HTTP clients keep their connections open between
 * calls, and [warmUp] opens the first one while the user is still speaking.
 */
class GeminiProvider(
    private val secrets: SecureStore,
    private val settings: AiSettings,
) : AiProvider {

    override fun fromAudio(audio: File, mimeType: String, system: String, task: String, reply: Reply): AiResult {
        val data = Base64.encodeToString(audio.readBytes(), Base64.NO_WRAP)
        val parts = JSONArray()
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", mimeType).put("data", data)))
            .put(JSONObject().put("text", task))
        return generate(system, parts, AUDIO_STARTS_MS, AUDIO_TOTAL_MS, reply)
    }

    override fun fromText(system: String, prompt: String, reply: Reply): AiResult =
        generate(system, JSONArray().put(JSONObject().put("text", prompt)), TEXT_STARTS_MS, textTotalMs(prompt), reply)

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

    private fun generate(system: String, parts: JSONArray, startsMs: List<Long>, totalMs: Long, reply: Reply): AiResult {
        val key = secrets.get(SecureStore.Secret.GEMINI_KEY)
        if (key.isBlank()) throw AiException("Add your Gemini API key in NexBoard settings (Voice & AI).")

        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put(
                "generationConfig", JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("responseSchema", schema(reply)),
            )

        val primary = settings.model
        val models = (listOf(primary) + settings.fallbackModel.split(',').map { it.trim() }).filter { it.isNotEmpty() }.distinct()
        val started = System.currentTimeMillis()
        val log = TryLog(started)
        val out: MutableMap<String, AiException> = ConcurrentHashMap()
        try {
            return FirstAnswer.of(
                startsMs, totalMs,
                timedOut = { AiException(errorMessage(primary, 504, "")) },
            ) { index, onStop ->
                // Main and backups in turn, without a model that is over its limit or does not exist.
                val first = index % models.size
                val model = (models.drop(first) + models.take(first)).firstOrNull { it !in out }
                    ?: throw FirstAnswer.Hopeless(out.getValue(primary))
                val left = (started + totalMs - System.currentTimeMillis()).coerceAtLeast(1)
                ask(model, model == primary, if (index == 0) HTTP else HTTP_AGAIN, key, body, left, onStop, log, out)
            }.let { it.copy(elapsedMs = System.currentTimeMillis() - started, tries = log.toString()) }
        } catch (e: AiException) {
            throw AiException(e.message.orEmpty(), log.toString())
        }
    }

    /** One try: asks [model], again without the thinking setting if it does not know that one. */
    private fun ask(
        model: String, isMain: Boolean, http: OkHttpClient, key: String, body: JSONObject,
        timeoutMs: Long, onStop: (() -> Unit) -> Unit, log: TryLog, out: MutableMap<String, AiException>,
    ): AiResult {
        val asked = System.currentTimeMillis()
        while (true) {
            val mode = thinkModes[model] ?: ThinkMode.MINIMAL
            try {
                val text = post(http, model, key, payloadFor(body, mode), timeoutMs, onStop)
                thinkModes[model] = mode
                return parse(text).copy(model = model).also { log.add(model, asked, "ok") }
            } catch (e: HttpError) {
                // This model does not accept that way of turning thinking down: try the next way.
                if (e.code == 400 && mode != ThinkMode.NONE && rejectsThinking(e.body)) {
                    thinkModes[model] = ThinkMode.entries[mode.ordinal + 1]
                    continue
                }
                log.add(model, asked, "HTTP ${e.code}" + QUOTA.find(e.body)?.let { " ${it.groupValues[1]}" }.orEmpty())
                val error = AiException(errorMessage(model, e.code, e.body))
                // A wrong key or main model should be seen and fixed, not covered by the backup.
                if (isMain && !e.retryable) throw FirstAnswer.Hopeless(error)
                if (e.code !in 500..599) out[model] = error
                throw error
            } catch (e: UnknownHostException) {
                log.add(model, asked, "offline")
                throw FirstAnswer.Hopeless(offline(e))
            } catch (e: IOException) {
                log.add(model, asked, e.javaClass.simpleName)
                throw offline(e)
            } catch (e: AiException) {
                log.add(model, asked, "no text")
                throw e
            }
        }
    }

    private fun offline(e: IOException) = AiException("No internet connection (${e.message ?: e.javaClass.simpleName})")

    /** How each try went ("gemini-3.5-flash-lite at 0 HTTP 503 after 210"), for the timing log. */
    private class TryLog(private val started: Long) {
        private val lines = ArrayList<String>()

        @Synchronized
        fun add(model: String, asked: Long, how: String) {
            lines += "$model at ${asked - started} $how after ${System.currentTimeMillis() - asked}"
        }

        @Synchronized
        override fun toString() = lines.joinToString(", ")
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

    private fun post(
        http: OkHttpClient, model: String, key: String, payload: ByteArray, timeoutMs: Long, onStop: (() -> Unit) -> Unit,
    ): String {
        val request = Request.Builder()
            .url("$BASE/models/$model:streamGenerateContent?alt=sse")
            .header("x-goog-api-key", key)
            .post(payload.toRequestBody(JSON))
            .build()
        val call = http.newBuilder()
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
            .newCall(request)
        onStop { call.cancel() }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw HttpError(response.code, response.body?.string().orEmpty())
                }
                val reader = response.body?.charStream()?.buffered() ?: return ""
                val textOut = StringBuilder()
                var finishReason = "?"
                var blockReason = ""
                reader.use { r ->
                    while (true) {
                        val line = r.readLine() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data.isEmpty() || data == "[DONE]") continue
                        val chunk = try { JSONObject(data) } catch (_: JSONException) { continue }
                        val reason = chunk.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
                        if (reason.isNotEmpty()) blockReason = reason
                        val cands = chunk.optJSONArray("candidates") ?: continue
                        if (cands.length() == 0) continue
                        val cand = cands.getJSONObject(0)
                        cand.optString("finishReason").takeIf { it.isNotEmpty() }?.let { finishReason = it }
                        val parts = cand.optJSONObject("content")?.optJSONArray("parts") ?: continue
                        for (i in 0 until parts.length()) {
                            val part = parts.getJSONObject(i)
                            if (part.optBoolean("thought")) continue
                            textOut.append(part.optString("text"))
                        }
                    }
                }
                val combined = textOut.toString().trim()
                if (combined.isEmpty()) {
                    if (blockReason.isNotEmpty()) throw AiException("Gemini gave no reply ($blockReason)")
                    throw AiException("Empty reply ($finishReason)")
                }
                return JSONObject()
                    .put("candidates", JSONArray().put(
                        JSONObject()
                            .put("finishReason", finishReason)
                            .put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", combined))))
                    ))
                    .toString()
            }
        } catch (e: java.net.SocketTimeoutException) {
            throw HttpError(504, "")
        }
    }

    /** The language comes first: once it has written "Banglish", the model keeps to it. */
    private fun schema(reply: Reply): JSONObject {
        val fields = when (reply) {
            Reply.TEXT -> listOf("language", "message")
            Reply.PARAGRAPHS -> listOf("language", "paragraphs")
            Reply.WITH_MEANING -> listOf("language", "message", "meaning_bn")
        }
        val text = JSONObject().put("type", "STRING")
        val props = JSONObject()
        fields.forEach { props.put(it, if (it == "paragraphs") JSONObject().put("type", "ARRAY").put("items", text) else text) }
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
            return AiResult(stripDashes(raw))
        }
        val msg = json.optJSONArray("paragraphs")?.let { list ->
            (0 until list.length()).map { stripDashes(list.optString(it)) }.filter { it.isNotEmpty() }.joinToString("\n\n")
        } ?: stripDashes(json.optString("message"))
        return AiResult(
            message = msg,
            meaningBn = stripDashes(json.optString("meaning_bn")),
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
        private val EDGE_DASH_START = Regex("(^|[\\n,.:;!?।])\\s*[\\u2014\\u2013]\\s*")
        private val EDGE_DASH_END = Regex("\\s*[\\u2014\\u2013]\\s*($|\\n)")
        private val MID_DASH = Regex("\\s*[\\u2014\\u2013]\\s*")

        /** Never allow em dashes or en dashes in any AI output. */
        internal fun stripDashes(s: String): String = s
            .replace(EDGE_DASH_START) { it.groupValues[1] }
            .replace(EDGE_DASH_END) { it.groupValues[1] }
            .replace(MID_DASH, ", ")
            .trim()

        /** Which limit a 429 is about, a name like "GenerateRequestsPerDayPerProjectPerModel-FreeTier". */
        private val QUOTA = Regex("\"quotaId\"\\s*:\\s*\"([\\w-]+)\"")
        /**
         * When each try starts beside the ones still running: main model, then the backups in turn. Flash-Lite usually answers text
         * in 1.4 s; on the S25 (17–22 December) one call in ten was stuck for more than 5 s.
         */
        private val TEXT_STARTS_MS = listOf(0L, 1_100L, 3_000L, 5_500L)
        private val AUDIO_STARTS_MS = listOf(0L, 4_000L, 9_000L)
        /** Hard limits for one whole call, all tries included. */
        private const val AUDIO_TOTAL_MS = 40_000L

        /** Longer texts take longer to write. */
        private fun textTotalMs(prompt: String) = (12_000L + prompt.length * 3L).coerceAtMost(30_000L)

        private const val BASE = "https://generativelanguage.googleapis.com/v1beta"
        private val JSON = "application/json; charset=utf-8".toMediaType()

        /** One client for all calls, so the connection to Gemini is kept open and reused. */
        private val HTTP: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .build()
        }

        /** The same with its own connection, for the later tries. */
        private val HTTP_AGAIN: OkHttpClient by lazy { HTTP.newBuilder().connectionPool(ConnectionPool()).build() }

        /** Which thinking setting each model accepted, so a refusal is only paid for once. */
        private val thinkModes = ConcurrentHashMap<String, ThinkMode>()
    }
}
