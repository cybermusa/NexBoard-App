package com.cybermusa.nexboard.update

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log

/** Looks for a new version once a day. It only notes it: the user starts the download in settings. */
class UpdateJob : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        Thread({
            runCatching { AppUpdate.check(app) }.onFailure { Log.w("NexBoardUpdate", "daily check: ${it.message}") }
            jobFinished(params, false)
        }, "NexBoardUpdate").start()
        return true
    }

    override fun onStopJob(params: JobParameters) = false // the next day tries again

    companion object {
        private const val ID = 2
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        /** Sets the daily check up. Safe to call often. */
        fun schedule(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            // A job saved by an earlier version can point at a class that is gone: set it again.
            if (jobs.getPendingJob(ID)?.service == ComponentName(context, UpdateJob::class.java)) return
            jobs.schedule(
                JobInfo.Builder(ID, ComponentName(context, UpdateJob::class.java))
                    .setPeriodic(DAY_MS)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build(),
            )
        }
    }
}
