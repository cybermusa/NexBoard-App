package com.cybermusa.nexboard.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.update.AppUpdate
import com.cybermusa.nexboard.update.Installer
import com.cybermusa.nexboard.update.Release

/** The steps behind the "Update available" card and popup: looking for a version, downloading, installing. */
class UpdateController(private val activity: AppCompatActivity) {

    /** Redraws the card. */
    var onChange: () -> Unit = {}
    /** Shows the popup with the new version. */
    var onOffer: (Release) -> Unit = {}
    /** Not told yet on this visit to the settings. */
    private var untold = false
    /** How much is downloaded, while downloading. */
    private var percent: Int? = null
    /** Android has the new version and is installing it, or asking about it. */
    private var installing = false
    private var checking = false
    private var failed = false
    private var installFailed = false
    /** The phone's "Install unknown apps" page is open for NexBoard. */
    private var allowing = false
    /** The user came back from that page without allowing it: the next tap goes on without. */
    private var notAllowed = false

    val offer: Release? get() = AppUpdate.known(activity)
    /** Busy with an update: downloading or installing. */
    val downloading: Boolean get() = percent != null || installing

    /** The line under the card's title. */
    fun status(release: Release): String = when {
        percent != null -> activity.getString(R.string.update_downloading, percent)
        installing -> activity.getString(R.string.update_installing)
        allowing -> activity.getString(R.string.update_allow)
        notAllowed -> activity.getString(R.string.update_not_allowed)
        installFailed -> activity.getString(R.string.update_install_failed)
        failed -> activity.getString(R.string.update_failed)
        else -> activity.getString(R.string.update_summary, AppUpdate.installed(activity), Formatter.formatShortFileSize(activity, release.size))
    }

    /**
     * The user came to the settings: looks for a new version and tells it in a popup, once per
     * visit. Quiet when there is none or the look fails. With a slow connection, a version found
     * earlier is told without waiting.
     */
    fun arrived() {
        untold = true
        check { tell() }
        if (offer != null) activity.window.decorView.postDelayed(::tell, TELL_ANYWAY_MS)
    }

    private fun tell() {
        val release = offer ?: return
        if (!untold || downloading || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        untold = false
        onOffer(release)
    }

    /** "Check for updates": tells the result. */
    fun checkNow() = check { result ->
        untold = false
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

    /** The settings are on the screen (again): hears how an install goes. */
    fun shown() {
        Installer.listener = ::installNews
        installNews()
        if (allowing) {
            allowing = false
            if (activity.packageManager.canRequestPackageInstalls()) start() else notAllowed = true
            onChange()
        }
        if (AppUpdate.justUpdated(activity)) {
            Toast.makeText(activity, activity.getString(R.string.update_done, AppUpdate.installed(activity)), Toast.LENGTH_LONG).show()
        }
    }

    fun closed() {
        if (Installer.listener == ::installNews) Installer.listener = null
    }

    /** Android wants to ask the user, or the install stopped. */
    private fun installNews() {
        Installer.question?.let { question ->
            if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                Installer.question = null
                runCatching { activity.startActivity(question) }.onFailure { Installer.stopped = true }
            }
        }
        Installer.refused?.let { file ->
            if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                Installer.refused = null
                installing = false
                installFailed = runCatching { activity.startActivity(AppUpdate.installer(activity, file)) }.isFailure
                onChange()
            }
        }
        val failure = Installer.stopped ?: return
        Installer.stopped = null
        installing = false
        installFailed = failure
        onChange()
    }

    /**
     * Opens the phone's page to allow NexBoard to install apps. Without that the phone asks at
     * every update, and some makers' Androids never offer to allow it for good. False: no need.
     */
    private fun askToAllow(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || notAllowed || activity.packageManager.canRequestPackageInstalls()) return false
        val page = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
        if (runCatching { activity.startActivity(page) }.isFailure) return false
        allowing = true
        toast(R.string.update_allow)
        onChange()
        return true
    }

    /** Downloads the new version and installs it. */
    fun start() {
        val noted = offer ?: return
        if (downloading || askToAllow()) return
        notAllowed = false
        percent = 0
        failed = false
        installFailed = false
        Installer.listener = ::installNews
        onChange()
        val app = activity.applicationContext
        background({
            // The noted release may be gone by now: older ones get deleted when a newer one is out.
            val release = runCatching { AppUpdate.check(app) }.getOrDefault(noted) ?: noted
            AppUpdate.updating(app, release.version)
            val file = AppUpdate.download(app, release) { p ->
                activity.runOnUiThread {
                    percent = p
                    onChange()
                }
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@background file
            activity.runOnUiThread {
                percent = null
                installing = true
                onChange()
            }
            // Should that not work, the file still goes to Android's installer screen.
            runCatching { Installer.install(app, file) }
                .onFailure { Log.w("NexBoardUpdate", "install: ${it.message}") }
                .fold({ null }, { file })
        }) { result ->
            percent = null
            // A file left to open: this Android always asks, or the quiet install did not start.
            failed = result.mapCatching { file ->
                if (file != null) {
                    installing = false
                    activity.startActivity(AppUpdate.installer(activity, file))
                }
            }.onFailure {
                installing = false
                Log.w("NexBoardUpdate", "update: ${it.message}")
            }.isFailure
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
        }, "NexBoardUpdate").start()
    }

    private fun toast(@StringRes res: Int) = Toast.makeText(activity, res, Toast.LENGTH_LONG).show()

    private companion object {
        const val TELL_ANYWAY_MS = 2500L
    }
}
