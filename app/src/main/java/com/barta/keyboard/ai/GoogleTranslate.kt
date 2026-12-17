package com.barta.keyboard.ai

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The official Google Cloud Translation API (Basic, v2), with the user's own key. Used only to
 * show what a Vietnamese client will read: Vietnamese → English. No AI fallback, and never the
 * unofficial key-less endpoint. Blocking: call it off the main thread.
 */
class GoogleTranslate(private val secrets: SecureStore) {

    val hasKey: Boolean get() = secrets.has(SecureStore.Secret.TRANSLATE_KEY)

    fun viToEn(text: String): String {
        val key = secrets.get(SecureStore.Secret.TRANSLATE_KEY)
        if (key.isBlank()) throw AiException("Add a Google Translate key in settings")
        val form = listOf("q" to text, "source" to "vi", "target" to "en", "format" to "text")
            .joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }
        val conn = (URL("https://translation.googleapis.com/language/translate/v2").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
            setRequestProperty("x-goog-api-key", key)
        }
        try {
            conn.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                throw AiException(
                    when (code) {
                        400, 401, 403 -> "The Google Translate key is wrong, or the Cloud Translation API is not turned on for it. (HTTP $code)"
                        429 -> "Google Translate limit reached. (HTTP 429)"
                        else -> "Google Translate failed. (HTTP $code)"
                    },
                )
            }
            val translations = JSONObject(body).getJSONObject("data").getJSONArray("translations")
            return translations.getJSONObject(0).getString("translatedText")
        } catch (e: IOException) {
            throw AiException("No internet connection for Google Translate")
        } finally {
            conn.disconnect()
        }
    }
}
