package com.cybermusa.nexboard.keyboard

import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Turns the tap log ([TapLog]) into counts that show where typing goes wrong, without the text
 * that was typed: how often each key was hit, corrected and how far off centre, which key was
 * meant when another was hit, long presses, and how fast a symbol follows ?123. Nothing in it is
 * in typing order; digits are counted together, and rare keys and key pairs are left out.
 *
 * A wrong key is found by its correction: letters, then ⌫, then other letters. The first letter
 * typed back differently is the one that was wrong ("শ" deleted, "চ" typed: চ was meant). Picked
 * suggestions are not in the log, so only pairs of keys that lie next to each other are listed.
 */
object TypingReport {

    private class Tap(
        val time: Long, val how: String, val key: String, val row: Int,
        val x: Float, val y: Float, val dx: Float, val dy: Float, val ms: Int,
    ) {
        val isChar get() = key.length > 2 && key.startsWith("'") && key.endsWith("'")
        /** In lower case: R and r are the same key. */
        val char = if (isChar) key.substring(1, key.length - 1).lowercase(Locale.ROOT) else ""
        val typed get() = isChar && (how == "tap" || how == "roll")
        /** False when the finger slid here from ?123: where it went down says nothing about this key. */
        val aimed get() = abs(dx) < SLID_X_DP && abs(dy) < SLID_Y_DP
    }

    private class KeyStats {
        var taps = 0
        var aimed = 0
        var corrected = 0
        var sumDx = 0.0
        var sumDy = 0.0
        var sumDx2 = 0.0
        val ms = ArrayList<Int>()
    }

    private class Miss { var count = 0; var sumDx = 0.0; var sumDy = 0.0 }

    /** One typed key on the undo stack; [left] = its code points not deleted yet (য় has two). */
    private class Typed(val tap: Tap, var left: Int)

    private val LINE = Regex(
        """^(\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3}) (popup:.*?|\S+) key=(.+?) down=(.+?) row=(-?\d+) """ +
            """at=(-?\d+),(-?\d+) up=\S+ dx=(-?[\d.]+) dy=(-?[\d.]+) ms=(\d+)$""",
    )

    /** The report as plain text, or null when the log has no taps. [head]: version and settings. */
    fun build(lines: Sequence<String>, head: List<String>): String? {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val taps = ArrayList<Tap>()
        for (line in lines) {
            val g = LINE.find(line)?.groupValues ?: continue
            val time = try { stamp.parse(g[1])?.time } catch (_: ParseException) { null } ?: continue
            taps += Tap(time, g[2], g[3], g[5].toInt(), g[6].toFloat(), g[7].toFloat(), g[8].toFloat(), g[9].toFloat(), g[10].toInt())
        }
        if (taps.isEmpty()) return null

        val keys = HashMap<String, KeyStats>()
        // Key centres in dp, to know which keys lie next to each other.
        val centres = HashMap<String, FloatArray>()
        val misses = HashMap<Pair<String, String>, Miss>()
        val popups = HashMap<Pair<String, String>, IntArray>()
        val gaps = ArrayList<Int>()
        var farFixes = 0
        var deletes = 0
        var rolls = 0
        var swipes = 0
        var switches = 0
        var pageKey = 0
        var pageNothing = 0
        val pageGaps = ArrayList<Int>()

        val stack = ArrayList<Typed>()
        val removed = ArrayDeque<Tap>()
        var popupBefore: Pair<String, String>? = null
        var lastChar: Tap? = null
        var toSymbols: Tap? = null
        var before: Tap? = null

        fun forgetStack() { stack.clear(); removed.clear() }

        for (t in taps) {
            before?.let { if (t.time - it.time > PAUSE_MS) forgetStack() }
            before = t

            // ?123, then a symbol: how long it took, or whether the page was left with nothing typed.
            toSymbols?.let { p ->
                if (t.isChar && t.how != "press") {
                    val gap = (t.time - p.time).toInt()
                    if (gap in 0..PAUSE_MS) pageGaps += gap
                    toSymbols = null
                } else if (t.key == "TO_ALPHA") {
                    pageNothing++
                    toSymbols = null
                }
            }

            val popupJustTyped = popupBefore
            popupBefore = null
            when {
                t.typed -> {
                    val s = keys.getOrPut(group(t.char)) { KeyStats() }
                    s.taps++
                    if (t.aimed) {
                        s.aimed++
                        s.sumDx += t.dx
                        s.sumDy += t.dy
                        s.sumDx2 += t.dx * t.dx
                        s.ms += t.ms
                    }
                    centres.getOrPut(t.char) { floatArrayOf(t.x - t.dx, t.y - t.dy) }
                    if (t.how == "roll") rolls++
                    lastChar?.let { (t.time - it.time).let { g -> if (g in 1..2000) gaps += g.toInt() } }
                    lastChar = t

                    removed.removeFirstOrNull()?.let { wrong ->
                        if (wrong.char != t.char) {
                            if (nextTo(centres[wrong.char], centres[t.char])) {
                                misses.getOrPut(wrong.char to t.char) { Miss() }.let {
                                    it.count++
                                    it.sumDx += wrong.dx
                                    it.sumDy += wrong.dy
                                }
                            } else {
                                farFixes++
                            }
                            removed.clear()
                        }
                    }
                    stack += Typed(t, t.char.codePointCount(0, t.char.length))
                }
                t.how.startsWith("popup:") -> {
                    val choice = (if (t.isChar) group(t.char) else t.key) to group(t.how.removePrefix("popup:"))
                    popups.getOrPut(choice) { IntArray(2) }[0]++
                    popupBefore = choice
                    forgetStack()
                }
                t.key == "DELETE" && t.how == "swipe" -> { swipes++; forgetStack() }
                t.key == "DELETE" -> {
                    deletes++
                    popupJustTyped?.let { popups.getValue(it)[1]++ }
                    // Held ⌫ repeats, and the log does not say how often: start over.
                    if (t.ms > HOLD_MS) forgetStack() else stack.lastOrNull()?.let { last ->
                        if (--last.left == 0) {
                            stack.removeAt(stack.lastIndex)
                            removed.addFirst(last.tap)
                            keys[group(last.tap.char)]?.let { it.corrected++ }
                        }
                    }
                }
                t.key == "SPACE" && t.how == "switch" -> { switches++; forgetStack() }
                t.key == "SPACE" -> { stack.clear(); removed.clear() }
                t.key == "TO_SYMBOLS" -> { pageKey++; toSymbols = t }
                t.key == "ENTER" || t.key == "EMOJI" -> forgetStack()
            }
            if (stack.size > 200) stack.subList(0, 100).clear()
        }

        val chars = keys.values.sumOf { it.taps }
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val out = StringBuilder()
        fun line(s: String = "") { out.append(s).append('\n') }
        fun f(v: Double) = String.format(Locale.US, "%+.1f", v)

        line("NexBoard typing report (counts only, no typed text)")
        head.forEach { line(it) }
        line("Days: ${day.format(taps.first().time)} to ${day.format(taps.last().time)}")
        line()
        line("TOTALS")
        line("Letters and symbols: $chars")
        line("Backspace: $deletes" + if (chars > 0) " (${percent(deletes, chars)} of letters)" else "")
        line("Next key hit before the last was up: ${percent(rolls, max(chars, 1))}")
        median(gaps)?.let { line("Time between letters: $it ms (median)") }
        line("Backspace swipes: $swipes, language slides: $switches")
        line()

        line("WRONG KEY (hit -> meant, times, where the finger was)")
        val shown = misses.entries.filter { it.value.count >= MIN_PAIR }.sortedByDescending { it.value.count }.take(40)
        for ((pair, m) in shown) {
            line("${pair.first} -> ${pair.second}  ${m.count}x  dx ${f(m.sumDx / m.count)} dy ${f(m.sumDy / m.count)} dp")
        }
        if (shown.isEmpty()) line("None seen at least $MIN_PAIR times")
        line("Other corrections: ${farFixes + misses.values.filter { it.count < MIN_PAIR }.sumOf { it.count }}")
        line()

        line("?123 KEY")
        line("Pressed: $pageKey, left with nothing typed: $pageNothing")
        median(pageGaps)?.let { line("Time to the symbol: $it ms (median)") }
        line()

        line("LONG PRESS (key: choice, times, deleted right after)")
        val pops = popups.entries.filter { it.value[0] >= MIN_PAIR }.sortedByDescending { it.value[0] }.take(20)
        for ((k, n) in pops) line("${k.first}: ${k.second}  ${n[0]}x, ${n[1]} deleted")
        if (pops.isEmpty()) line("None seen at least $MIN_PAIR times")
        line()

        line("KEYS (times, deleted, off centre in dp, spread, press time)")
        for ((k, s) in keys.entries.filter { it.value.taps >= MIN_KEY }.sortedByDescending { it.value.taps }) {
            val n = max(s.aimed, 1)
            val dx = s.sumDx / n
            val spread = sqrt(max(0.0, s.sumDx2 / n - dx * dx))
            line("$k  ${s.taps}x, ${percent(s.corrected, s.taps)}, dx ${f(dx)} dy ${f(s.sumDy / n)}, ${String.format(Locale.US, "%.1f", spread)}, ${median(s.ms) ?: 0} ms")
        }
        val rare = keys.values.filter { it.taps < MIN_KEY }
        if (rare.isNotEmpty()) line("Keys with fewer than $MIN_KEY taps: ${rare.size}")
        return out.toString()
    }

    /** All digits count as one key, so no number can be guessed from the report. */
    private fun group(char: String) = if (char.length == 1 && char[0].isDigit()) "digits" else char

    private fun nextTo(a: FloatArray?, b: FloatArray?): Boolean =
        a != null && b != null && abs(a[0] - b[0]) < NEAR_X_DP && abs(a[1] - b[1]) < NEAR_Y_DP

    private fun percent(part: Int, whole: Int) = String.format(Locale.US, "%.1f%%", 100.0 * part / whole)

    private fun median(values: List<Int>): Int? = if (values.isEmpty()) null else values.sorted()[values.size / 2]

    private const val PAUSE_MS = 10_000
    private const val HOLD_MS = 400
    private const val MIN_PAIR = 2
    private const val MIN_KEY = 5
    private const val SLID_X_DP = 48f
    private const val SLID_Y_DP = 40f
    private const val NEAR_X_DP = 48f
    private const val NEAR_Y_DP = 70f
}
