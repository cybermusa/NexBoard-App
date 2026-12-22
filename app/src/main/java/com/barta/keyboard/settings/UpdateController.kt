package com.barta.keyboard.settings

import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import com.barta.keyboard.R
import com.barta.keyboard.update.AppUpdate
import com.barta.keyboard.update.Release

/** The steps behind the "Update available" card: looking for a version, downloading, installing. */
class UpdateController(private val activity: AppCompatActivity) {

    /** Redraws the card. */
    var onChange: () -> Unit = {}
    /** How much is downloaded, while downloading. */
    private var percent: Int? = null
    private var checking = false
    private var failed = false

    val offer: Release? get() = AppUpdate.known(activity)
    val downloading: Boolean get() = percent != null

    /** The line under the card's title. */
    fun status(release: Release): String = when {
        percent != null -> activity.getString(R.string.update_downloading, percent)
        failed -> activity.getString(R.string.update_failed)
        else -> activity.getString(R.string.update_summary, AppUpdate.installed(activity), Formatter.formatShortFileSize(activity, release.size))
    }

    /** Looks for a new version when the last look is a few hours old. Quiet when it fails. */
    fun checkIfDue() {
        if (System.currentTimeMillis() - AppUpdate.lastCheck(activity) > FRESH_MS) check { }
    }

    /** "Check for updates": tells the result. */
    fun checkNow() = check { result ->
        when {
            result.isFailure -> toast(R.string.update_check_failed)
            result.getOrNull() == null -> toast(R.string.update_none)
            else -> toast(R.string.update_found)
        }
    }

    private fun check(done: (Result<Release?>) -> Unit) {
        if (checking) return
        checking = true
        val app = activity.applicationContext
        background({ AppUpdate.check(app) }) {
            checking = false
            onChange()
            done(it)
        }
    }

    /** Downloads the new version and hands it to Android's installer. */
    fun start() {
        val noted = offer ?: return
        if (downloading) return
        percent = 0
        failed = false
        onChange()
        val app = activity.applicationContext
        background({
            // The noted release may be gone by now: older ones get deleted when a newer one is out.
            val release = runCatching { AppUpdate.check(app) }.getOrDefault(noted) ?: noted
            AppUpdate.download(app, release) { p ->
                activity.runOnUiThread {
                    percent = p
                    onChange()
                }
            }
        }) { result ->
            percent = null
            failed = result.mapCatching { activity.startActivity(AppUpdate.installer(activity, it)) }
                .onFailure { Log.w("BartaUpdate", "update: ${it.message}") }.isFailure
            onChange()
        }
    }

    fun showPage() {
        val page = offer?.page ?: return
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page))) }
    }

    /** Runs [job] off the main thread, then [done] with its result, unless the screen is gone. */
    private fun <T> background(job: () -> T, done: (Result<T>) -> Unit) {
        Thread({
            val result = runCatching(job)
            activity.runOnUiThread { if (!activity.isDestroyed) done(result) }
        }, "BartaUpdate").start()
    }

    private fun toast(@StringRes res: Int) = Toast.makeText(activity, res, Toast.LENGTH_LONG).show()

    private companion object {
        const val FRESH_MS = 6 * 60 * 60 * 1000L
    }
}
