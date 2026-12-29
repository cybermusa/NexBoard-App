package com.cybermusa.nexboard.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.annotation.RequiresApi
import java.io.File

/**
 * Installs a downloaded NexBoard over this one (Android 12 and newer). Android then needs no
 * question from the user when NexBoard may install apps; else it asks first. What it answers comes
 * to [InstallReceiver]. Android itself checks that the new APK has the same signing key.
 */
object Installer {

    /** Told when [question] or [stopped] is set. Main thread. */
    var listener: (() -> Unit)? = null

    /** Android's question to the user, waiting to be opened. */
    var question: Intent? = null

    /** The install ended without a new version: true when it failed, false when the user said no. */
    var stopped: Boolean? = null

    /**
     * The phone refused without asking the user, as some makers' Androids do (Xiaomi): the APK, to
     * open in the phone's own installer screen instead.
     */
    var refused: File? = null

    /** The APK of the running install, and whether the user was asked about it. */
    private var apk: File? = null
    private var asked = false

    /** Hands [file] to Android. Blocks while it is copied. */
    @RequiresApi(31)
    fun install(context: Context, file: File) {
        val installer = context.packageManager.packageInstaller
        // An earlier try that was never answered.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        question = null
        stopped = null
        refused = null
        apk = file
        asked = false
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, file.length()).use { to ->
                file.inputStream().use { it.copyTo(to) }
                session.fsync(to)
            }
            // Mutable: Android adds its answer to the intent.
            val answer = PendingIntent.getBroadcast(
                context,
                id,
                Intent(context, InstallReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(answer.intentSender)
        }
    }

    /** Android's question to the user came. */
    fun ask(intent: Intent?) {
        asked = true
        question = intent
    }

    /** The install ended without a new version; [byUser]: Android says it was called off. */
    fun stop(byUser: Boolean) {
        val file = apk
        if (!asked && file != null) refused = file else stopped = !byUser
        apk = null
    }
}
