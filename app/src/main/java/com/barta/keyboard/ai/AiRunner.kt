package com.barta.keyboard.ai

import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/** Runs AI calls on one background thread and hands the result back on the main thread. */
object AiRunner {

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** A running call; [cancel] means its result is dropped (the network call may still finish). */
    class Job {
        @Volatile
        var cancelled = false
            private set

        fun cancel() {
            cancelled = true
        }
    }

    fun <T> run(work: () -> T, done: (Result<T>) -> Unit): Job {
        val job = Job()
        executor.execute {
            val result = runCatching(work)
            main.post { if (!job.cancelled) done(result) }
        }
        return job
    }

    /** The message to show for a failed call. */
    fun message(e: Throwable): String = when (e) {
        is AiException -> e.message ?: "Something went wrong"
        else -> "Something went wrong (${e.javaClass.simpleName})"
    }
}
