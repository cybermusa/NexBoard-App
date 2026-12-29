package com.cybermusa.nexboard.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import android.widget.Toast
import androidx.core.content.IntentCompat
import com.cybermusa.nexboard.R

/** What Android says about an install by [Installer], and that a new version is in place. */
class InstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Toast.makeText(context, context.getString(R.string.update_done, AppUpdate.installed(context)), Toast.LENGTH_LONG).show()
            return
        }
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> return
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                Installer.question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
            }
            else -> {
                Log.w("NexBoardUpdate", "install $status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                Installer.stopped = status != PackageInstaller.STATUS_FAILURE_ABORTED
            }
        }
        Installer.listener?.invoke()
    }
}
