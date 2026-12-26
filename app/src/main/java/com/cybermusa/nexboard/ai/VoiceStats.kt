package com.cybermusa.nexboard.ai

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Timings of the last voice messages and ✨ rewrites, failed ones too, one line each, in
 * files/voice_timings.txt. Only for comparing speed; no text is stored, only lengths.
 */
object VoiceStats {
    private const val TAG = "NexBoardAi"
    private const val KEEP_LINES = 200

    fun log(context: Context, line: String) {
        Log.i(TAG, line)
        runCatching {
            val f = File(context.filesDir, "voice_timings.txt")
            val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
            val lines = (if (f.exists()) f.readLines() else emptyList()) + "$time $line"
            f.writeText(lines.takeLast(KEEP_LINES).joinToString("\n", postfix = "\n"))
        }
    }
}
