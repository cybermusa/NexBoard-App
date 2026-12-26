package com.cybermusa.nexboard.suggest

import android.content.Context

/**
 * Built-in next words (spec D5): assets/pairs_<lang>.txt, one line per word,
 * `word<TAB>next1 next2 … next6`, most common next word first. Built by
 * `tools/build_wordlists.py`. A missing file gives an empty list.
 */
class PairList private constructor(private val map: HashMap<String, Array<String>>) {

    /** The next words after the word with [previousKey], most common first (at most 6). */
    fun next(previousKey: String): Array<String> = map[previousKey] ?: EMPTY

    val size: Int get() = map.size

    companion object {
        private val EMPTY = emptyArray<String>()

        fun load(context: Context, lang: String): PairList {
            val map = HashMap<String, Array<String>>()
            runCatching {
                context.assets.open("pairs_$lang.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        if (line.isEmpty() || line.startsWith("#")) continue
                        val tab = line.indexOf('\t')
                        if (tab <= 0) continue
                        val key = BanglaText.key(line.substring(0, tab))
                        val next = line.substring(tab + 1).split(' ').filter { it.isNotEmpty() }.map(BanglaText::normalize)
                        if (next.isNotEmpty()) map[key] = next.toTypedArray()
                    }
                }
            }
            return PairList(map)
        }
    }
}
