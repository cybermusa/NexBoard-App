package com.cybermusa.nexboard.keyboard

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The "Log taps" usage log (debug aid, off by default, never in password fields). Each tap goes
 * to logcat (tag [TAG]) and is appended to `files/tap_log.txt` on this phone, so typing over days
 * can be analysed later to improve key positions and suggestions. Nothing leaves the phone.
 *
 * Read it from the PC (debug build): `adb shell run-as com.cybermusa.nexboard cat files/tap_log.txt`.
 * At [MAX_BYTES] the file moves to `tap_log.old.txt` (replacing the older one) and a new file
 * starts, so at most about 2 × [MAX_BYTES] is kept.
 */
object TapLog {
    const val TAG = "NexBoardTaps"
    const val FILE = "tap_log.txt"
    private const val OLD_FILE = "tap_log.old.txt"
    private const val MAX_BYTES = 4L * 1024 * 1024

    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "NexBoardTapLog").apply { isDaemon = true } }
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    /** Logs [line] now and appends it to the file on a background thread. */
    fun write(context: Context, line: String) {
        Log.d(TAG, line)
        val dir = context.applicationContext.filesDir
        val time = System.currentTimeMillis()
        writer.execute {
            runCatching {
                val file = File(dir, FILE)
                if (file.length() > MAX_BYTES) {
                    val old = File(dir, OLD_FILE)
                    old.delete()
                    file.renameTo(old)
                }
                file.appendText(stamp.format(Date(time)) + " " + line + "\n", Charsets.UTF_8)
            }
        }
    }

    /** Size of both log files together, in bytes. */
    fun size(context: Context): Long {
        val dir = context.applicationContext.filesDir
        return File(dir, FILE).length() + File(dir, OLD_FILE).length()
    }

    /** [TypingReport] over both log files, oldest first; null without taps. Not on the main thread. */
    fun report(context: Context, head: List<String>): String? {
        val dir = context.applicationContext.filesDir
        val files = listOf(File(dir, OLD_FILE), File(dir, FILE)).filter { it.exists() }
        return TypingReport.build(files.asSequence().flatMap { f -> f.readLines(Charsets.UTF_8) }, head)
    }

    /** Deletes both log files (on the background thread, after any pending lines). */
    fun clear(context: Context, done: () -> Unit = {}) {
        val dir = context.applicationContext.filesDir
        writer.execute {
            File(dir, FILE).delete()
            File(dir, OLD_FILE).delete()
            done()
        }
    }
}
