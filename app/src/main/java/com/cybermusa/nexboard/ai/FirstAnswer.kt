package com.cybermusa.nexboard.ai

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Asks several times and takes the first answer. A try that is slow is not stopped: the next one
 * starts beside it, so one stuck call costs a short wait and never the whole message. (Until
 * v0.7.5 a slow model was asked again and again until the time was over, and the backup model
 * never had its turn: every "HTTP 504" came from that.)
 */
object FirstAnswer {

    /** Thrown by a try when asking again cannot help (a wrong key): the wait ends at once. */
    class Hopeless(val error: Exception) : Exception(error)

    /**
     * Try number i starts [startsAt]`[i]` ms after the first. When a try fails the next one takes its
     * place sooner: at once the first time, then after a growing pause, and as long as there is time
     * (a busy Gemini is often free again a few seconds later). [call] gets that number and a function to say how to stop it; the tries still
     * running at the end are stopped that way. Blocks; an interrupt stops everything.
     * [timedOut] makes the error when no try has said anything within [totalMs].
     */
    fun <T> of(
        startsAt: List<Long>,
        totalMs: Long,
        timedOut: () -> Exception,
        call: (index: Int, onStop: (() -> Unit) -> Unit) -> T,
    ): T {
        val started = now()
        val answers = LinkedBlockingQueue<Result<T>>()
        val stops = CopyOnWriteArrayList<() -> Unit>()
        val over = AtomicBoolean()
        val onStop = { stop: () -> Unit ->
            stops += stop
            if (over.get()) stop() // this try had only just started when another one answered
        }
        var next = 0
        var running = 0
        var failed = 0
        var instead = Long.MAX_VALUE // when a new try takes the place of the one that failed last
        var lastError: Throwable? = null
        try {
            while (true) {
                val at = now() - started
                if (at >= totalMs) throw lastError ?: timedOut()
                val due = when {
                    totalMs - at < MIN_TRY_MS -> Long.MAX_VALUE
                    next == 0 -> 0L
                    else -> minOf(instead, startsAt.getOrNull(next) ?: Long.MAX_VALUE)
                }
                if (due <= at) {
                    val index = next++
                    running++
                    instead = Long.MAX_VALUE
                    POOL.execute { answers.put(runCatching { call(index, onStop) }) }
                    continue
                }
                if (running == 0 && due == Long.MAX_VALUE) throw lastError ?: timedOut()
                val answer = answers.poll(minOf(due, totalMs) - at, TimeUnit.MILLISECONDS) ?: continue
                running--
                instead = now() - started + PAUSES_MS[minOf(failed++, PAUSES_MS.size - 1)]
                val error = answer.exceptionOrNull() ?: return answer.getOrThrow()
                if (error is Hopeless) throw error.error
                lastError = error
            }
        } finally {
            over.set(true)
            stops.forEach { runCatching(it) }
        }
    }

    private fun now() = System.nanoTime() / 1_000_000

    /** The wait after the first, second… failure. */
    private val PAUSES_MS = listOf(0L, 700L, 1_500L, 2_500L)
    /** Not worth starting another try with less time than this left. */
    private const val MIN_TRY_MS = 1_500L

    private val POOL = Executors.newCachedThreadPool { r -> Thread(r, "nexboard-ai-try").apply { isDaemon = true } }
}
