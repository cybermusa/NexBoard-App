package com.cybermusa.nexboard.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** A NexBoard on GitHub: its version, the APK with its SHA-256, and the page that tells what is new. */
data class Release(val version: String, val apk: String, val sha256: String, val size: Long, val page: String)

/**
 * New versions, from the releases of NexBoard's own GitHub page. A release counts when it is the
 * latest one there, has an APK and a higher version than this app. Nothing about the user or the
 * phone is sent. Android installs an APK over NexBoard only when it has the same signing key.
 */
object AppUpdate {

    private const val PAGE = "https://github.com/cybermusa/NexBoard-App/releases/"
    private const val LATEST = "https://api.github.com/repos/cybermusa/NexBoard-App/releases/latest"
    private const val FOLDER = "update"
    private const val K_LATEST = "latest"
    private const val K_UPDATING = "updating"

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("barta_update", Context.MODE_PRIVATE)

    /** The version of this app. It cannot change while the app runs. */
    @Volatile
    private var installed: String? = null

    fun installed(context: Context): String =
        installed ?: context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty().also { installed = it }

    /** The newer version found by the last check, or null. Quick: no network. */
    fun known(context: Context): Release? =
        prefs(context).getString(K_LATEST, null)?.let(::parse)?.takeIf { isNewer(it.version, installed(context)) }

    /** Asks GitHub for the latest release. Blocks; throws [IOException] when that does not work. */
    fun check(context: Context): Release? {
        val request = Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json").header("Cache-Control", "no-cache").build()
        val answer = http.newCall(request).execute().use {
            if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
            it.body!!.string()
        }
        prefs(context).edit().putString(K_LATEST, answer).apply()
        return known(context).also { if (it == null) File(context.cacheDir, FOLDER).deleteRecursively() }
    }

    /** The user asked for [version] to be installed. */
    fun updating(context: Context, version: String) = prefs(context).edit().putString(K_UPDATING, version).apply()

    /** Is this the first look at a version the user asked for? True once. */
    fun justUpdated(context: Context): Boolean {
        if (prefs(context).getString(K_UPDATING, null) != installed(context)) return false
        prefs(context).edit().remove(K_UPDATING).apply()
        return true
    }

    /** Reads GitHub's answer; null when it is not a usable NexBoard release. */
    fun parse(json: String): Release? = runCatching {
        val o = JSONObject(json)
        val assets = o.getJSONArray("assets")
        val apk = (0 until assets.length()).map(assets::getJSONObject).first { it.getString("name").endsWith(".apk") }
        Release(
            version = o.getString("tag_name").removePrefix("v"),
            apk = apk.getString("browser_download_url").also { require(it.startsWith(PAGE)) },
            sha256 = apk.getString("digest").also { require(it.startsWith("sha256:")) }.removePrefix("sha256:"),
            size = apk.getLong("size"),
            page = o.getString("html_url").also { require(it.startsWith(PAGE)) },
        )
    }.getOrNull()

    /** Is version [a] ("0.7.10") higher than [b] ("0.7.9")? */
    fun isNewer(a: String, b: String): Boolean {
        val x = numbers(a) ?: return false
        val y = numbers(b) ?: return false
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d > 0
        }
        return false
    }

    private fun numbers(version: String): List<Int>? =
        version.split('.').map { it.toIntOrNull() ?: return null }

    /** Downloads the APK of [release], or takes the one already here, and checks it. Blocks. */
    fun download(context: Context, release: Release, onPercent: (Int) -> Unit): File {
        val folder = File(context.cacheDir, FOLDER)
        val file = File(folder, "NexBoard-${release.version}.apk")
        if (file.length() == release.size && sha256(file) == release.sha256) return file
        folder.deleteRecursively()
        folder.mkdirs()
        http.newCall(Request.Builder().url(release.apk).build()).execute().use { answer ->
            if (!answer.isSuccessful) throw IOException("HTTP ${answer.code}")
            val buffer = ByteArray(64 * 1024)
            var done = 0L
            var shown = -1
            file.outputStream().use { out ->
                val from = answer.body!!.byteStream()
                while (true) {
                    val n = from.read(buffer)
                    if (n < 0) break
                    done += n
                    if (done > release.size) throw IOException("larger than expected")
                    out.write(buffer, 0, n)
                    val percent = (done * 100 / release.size).toInt()
                    if (percent != shown) onPercent(percent)
                    shown = percent
                }
            }
        }
        if (sha256(file) != release.sha256 || !isNewerNexBoard(context, file)) {
            file.delete()
            throw IOException("not the expected file")
        }
        return file
    }

    private fun isNewerNexBoard(context: Context, file: File): Boolean {
        val packages = context.packageManager
        val inside = packages.getPackageArchiveInfo(file.path, 0) ?: return false
        val mine = packages.getPackageInfo(context.packageName, 0)
        return inside.packageName == context.packageName &&
            PackageInfoCompat.getLongVersionCode(inside) > PackageInfoCompat.getLongVersionCode(mine)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { from ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = from.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Opens Android's own installer, which asks the user before it installs (Android 10 and 11). */
    fun installer(context: Context, file: File): Intent =
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.update", file), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
