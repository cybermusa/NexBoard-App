package com.cybermusa.nexboard.backup

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * NexBoard's own hidden folder in the user's Google Drive (v0.7.7), through Drive's web interface. The
 * permission is `drive.appdata`: NexBoard sees this folder and nothing else in Drive, and the user's
 * other apps do not see it. It holds one file, the sync file ([Backup]).
 *
 * [token] gives the access token; when Google refuses one it is called again with that token, once.
 * Everything blocks, and throws only [BackupException].
 */
class DriveFolder(private val base: String = "https://www.googleapis.com", private val token: (refused: String?) -> String) {

    /** The Gmail address of this Drive, to show in settings and to ask the same account next time. */
    fun email(): String =
        JSONObject(String(call(url("drive/v3/about", "fields" to "user(emailAddress)")))).getJSONObject("user").getString("emailAddress")

    /**
     * The id of the sync file, null when no phone has synced yet. When two phones started at the
     * same moment there are two: every phone takes the older one.
     */
    fun find(): String? {
        val found = call(
            url(
                "drive/v3/files",
                "spaces" to FOLDER,
                "q" to "name = '$FILE' and trashed = false",
                "orderBy" to "createdTime",
                "fields" to "files(id)",
            ),
        )
        return JSONObject(String(found)).optJSONArray("files")?.optJSONObject(0)?.getString("id")
    }

    fun read(id: String): ByteArray = call(url("drive/v3/files/$id", "alt" to "media"))

    /** Replaces the file [id], or makes it when null. */
    fun write(id: String?, bytes: ByteArray) {
        val content = bytes.toRequestBody(BYTES)
        val answer = if (id != null) {
            call(url("upload/drive/v3/files/$id", "uploadType" to "media", "fields" to "md5Checksum")) { patch(content) }
        } else {
            val about = JSONObject().put("name", FILE).put("parents", JSONArray().put(FOLDER))
            val body = MultipartBody.Builder().setType("multipart/related".toMediaType())
                .addPart(about.toString().toRequestBody(JSON))
                .addPart(content)
                .build()
            call(url("upload/drive/v3/files", "uploadType" to "multipart", "fields" to "md5Checksum")) { post(body) }
        }
        val md5 = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
        if (JSONObject(String(answer)).optString("md5Checksum") != md5) throw BackupException(BackupProblem.FAILED)
    }

    private fun url(path: String, vararg query: Pair<String, String>): HttpUrl =
        "$base/$path".toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()

    private fun call(url: HttpUrl, method: Request.Builder.() -> Request.Builder = { get() }): ByteArray {
        var pass = token(null)
        var renewed = false
        var again = true
        while (true) {
            val request = Request.Builder().url(url).header("Authorization", "Bearer $pass").method().build()
            val (code, body) = try {
                HTTP.newCall(request).execute().use { it.code to body(it.body!!.byteStream()) }
            } catch (e: IOException) {
                throw BackupException(BackupProblem.OFFLINE, e)
            }
            when {
                code in 200..299 -> return body
                code == 401 && !renewed -> {
                    renewed = true
                    pass = token(pass)
                }
                (code == 429 || code >= 500) && again -> {
                    again = false
                    Thread.sleep(PAUSE_MS)
                }
                else -> throw BackupException(problem(code, String(body)), IOException("Drive HTTP $code"))
            }
        }
    }

    private fun body(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > BackupFile.MAX_BYTES) throw BackupException(BackupProblem.BAD_FILE)
        }
    }

    private fun problem(code: Int, body: String): BackupProblem = when {
        code == 401 -> BackupProblem.NEED_GOOGLE
        code != 403 -> BackupProblem.FAILED
        "accessNotConfigured" in body || "SERVICE_DISABLED" in body -> BackupProblem.NOT_REGISTERED
        "insufficientPermissions" in body || "SCOPE_INSUFFICIENT" in body -> BackupProblem.NEED_GOOGLE
        "storageQuotaExceeded" in body -> BackupProblem.DRIVE_FULL
        else -> BackupProblem.FAILED
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        private const val FOLDER = "appDataFolder"
        private const val FILE = "barta_sync.barta"
        private const val PAUSE_MS = 1_500L
        private val BYTES = "application/octet-stream".toMediaType()
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val HTTP: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).callTimeout(90, TimeUnit.SECONDS).build()
        }
    }
}
