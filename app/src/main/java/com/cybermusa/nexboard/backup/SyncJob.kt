package com.cybermusa.nexboard.backup

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log

/** The daily sync, run by Android when the phone is online. Not part of the keyboard itself. */
class SyncJob : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        Thread({
            // What went wrong is kept in BackupState and shown in settings; the next day tries again.
            runCatching { Backup.sync(app) }.onFailure { Log.w("NexBoardSync", "daily sync: ${it.message}") }
            jobFinished(params, false)
        }, "NexBoardSync").start()
        return true
    }

    /** Stopped by Android (offline again): try later. A half-done sync harms nothing. */
    override fun onStopJob(params: JobParameters) = true

    companion object {
        private const val ID = 1
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        /** Sets the daily job up or stops it, as the settings say. Safe to call often. */
        fun update(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            val state = BackupState(context)
            if (!state.connected || !state.daily) {
                jobs.cancel(ID)
            } else if (jobs.getPendingJob(ID)?.service != ComponentName(context, SyncJob::class.java)) {
                jobs.schedule(
                    JobInfo.Builder(ID, ComponentName(context, SyncJob::class.java))
                        .setPeriodic(DAY_MS)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPersisted(true)
                        .build(),
                )
            }
        }
    }
}
