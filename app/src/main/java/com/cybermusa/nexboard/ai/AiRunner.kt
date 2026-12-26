package com.cybermusa.nexboard.ai

import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Runs AI calls on one background thread and hands the result back on the main thread. */
object AiRunner {

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** A running call; [cancel] stops it and drops its result, so the next one need not wait for it. */
    class Job {
        @Volatile
        var cancelled = false
            private set

        internal var future: Future<*>? = null

        fun cancel() {
            cancelled = true
            future?.cancel(true)
        }
    }

    fun <T> run(work: () -> T, done: (Result<T>) -> Unit): Job {
        val job = Job()
        job.future = executor.submit {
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
