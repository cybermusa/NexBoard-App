package com.cybermusa.nexboard.suggest

import com.cybermusa.nexboard.keyboard.KeyCode
import com.cybermusa.nexboard.language.BanglaProbhatLanguage
import com.cybermusa.nexboard.language.EnglishLanguage
import com.cybermusa.nexboard.language.InputLanguage

/**
 * Help for a mistyped letter (spec D3): the spellings one edit away from a typed prefix, so the
 * word meant still shows when one letter is wrong. Suggestions only; nothing is replaced on its
 * own.
 *
 * Edits: a commonly confused letter (Bangla list below, both directions); a neighbour key on the
 * keyboard, or the same key's other output (normal ↔ shift, so দ/ধ, ক/খ); one letter left out;
 * two letters swapped; ্ or ় added. Neighbours come from NexBoard's own key rows, worked out once.
 */
object TypoVariants {

    const val MAX = 300

    private val CONFUSED_BN: List<Pair<String, String>> = listOf(
        "ি" to "ী", "ু" to "ূ", "ই" to "ঈ", "উ" to "ঊ",
        "স" to "শ", "স" to "ষ", "শ" to "ষ", "ন" to "ণ", "জ" to "য",
        "র" to "ড়", "ত" to "ৎ", "ঙ" to "ং", "ে" to "ৈ", "ো" to "ৌ", "ঋ" to "রি",
    ).map { (a, b) -> BanglaText.normalize(a) to BanglaText.normalize(b) }

    /** lang → typed output → the outputs it is easily mixed up with. */
    private val swaps: Map<String, Map<String, Set<String>>> by lazy {
        mapOf(
            "bn" to merge(neighbours(BanglaProbhatLanguage, withShift = true), CONFUSED_BN),
            "en" to neighbours(EnglishLanguage, withShift = false),
        )
    }

    /** Spellings one edit away from [prefixKey] (a lookup key), at most [MAX], without it. */
    fun of(prefixKey: String, lang: String): Set<String> {
        val out = LinkedHashSet<String>()
        if (prefixKey.length < 2) return out
        val table = swaps[lang].orEmpty()
        val longest = table.keys.maxOfOrNull { it.length } ?: 1

        fun add(s: String): Boolean {
            if (s.isNotEmpty() && s != prefixKey) out += BanglaText.key(s)
            return out.size < MAX
        }

        // 1. Swap a letter (one or more chars, like য় or রি) for one it is mixed up with.
        for (i in prefixKey.indices) {
            for (len in 1..minOf(longest, prefixKey.length - i)) {
                val piece = prefixKey.substring(i, i + len)
                val others = table[piece] ?: continue
                for (o in others) if (!add(prefixKey.substring(0, i) + o + prefixKey.substring(i + len))) return out
            }
        }
        // 2. One letter left out (typed one too many). The last letter is left out only by
        // [withoutLast]: searching words that start with the shorter prefix would ignore it.
        for (i in 0 until prefixKey.lastIndex) if (!add(prefixKey.removeRange(i, i + 1))) return out
        // 3. Two neighbouring letters swapped.
        for (i in 0 until prefixKey.length - 1) {
            val c = prefixKey.toCharArray()
            val t = c[i]; c[i] = c[i + 1]; c[i + 1] = t
            if (!add(String(c))) return out
        }
        // 4. A missing ্ (hasanta) or ় (nukta).
        if (lang == "bn") {
            for (i in 1..prefixKey.length) {
                for (mark in MARKS) if (!add(prefixKey.substring(0, i) + mark + prefixKey.substring(i))) return out
            }
        }
        return out
    }

    private val MARKS = listOf("্", "়")

    /** [prefixKey] without its last letter: a match only as a whole word, not as a prefix. */
    fun withoutLast(prefixKey: String): String? = if (prefixKey.length < 3) null else prefixKey.dropLast(1)

    /**
     * Neighbours on the letter rows: keys next to each other in a row, and keys in the row above or
     * below whose centre is less than one key width away. Rows are stretched to the keyboard width,
     * so positions are fractions of the row.
     */
    private fun neighbours(language: InputLanguage, withShift: Boolean): Map<String, Set<String>> {
        class P(val outs: List<String>, val centre: Float, val width: Float)

        val rows = language.letterRows().map { row ->
            val total = row.keys.sumOf { it.width.toDouble() }.toFloat()
            var x = 0f
            val placed = ArrayList<P>()
            for (k in row.keys) {
                val w = k.width / total
                if (k.code == KeyCode.CHAR && k.output.isNotEmpty()) {
                    val outs = buildList {
                        add(BanglaText.key(k.output))
                        if (withShift) k.shiftLabel?.let { add(BanglaText.key(it)) }
                    }.distinct()
                    placed += P(outs, x + w / 2, w)
                }
                x += w
            }
            placed
        }
        val map = HashMap<String, MutableSet<String>>()
        fun link(a: String, b: String) {
            if (a == b) return
            map.getOrPut(a) { LinkedHashSet() } += b
        }
        for ((r, row) in rows.withIndex()) {
            for ((i, p) in row.withIndex()) {
                // The same key's other output.
                for (a in p.outs) for (b in p.outs) link(a, b)
                val near = ArrayList<P>()
                row.getOrNull(i - 1)?.let(near::add)
                row.getOrNull(i + 1)?.let(near::add)
                for (other in listOfNotNull(rows.getOrNull(r - 1), rows.getOrNull(r + 1))) {
                    other.filterTo(near) { kotlin.math.abs(it.centre - p.centre) < p.width }
                }
                for (n in near) for (a in p.outs) for (b in n.outs) link(a, b)
            }
        }
        return map
    }

    private fun merge(base: Map<String, Set<String>>, pairs: List<Pair<String, String>>): Map<String, Set<String>> {
        val map = HashMap<String, MutableSet<String>>()
        base.forEach { (k, v) -> map.getOrPut(k) { LinkedHashSet() } += v }
        for ((a, b) in pairs) {
            map.getOrPut(a) { LinkedHashSet() } += b
            map.getOrPut(b) { LinkedHashSet() } += a
        }
        return map
    }
}
