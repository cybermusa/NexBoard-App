package com.cybermusa.nexboard.suggest

import com.cybermusa.nexboard.language.BanglaPhonetic

/** Which word a phonetic spelling most likely means, see [Suggester.soundFix]. */
object SoundFix {

    /** Seldom words are no better guess than what was typed. */
    private const val MAX_RANK = 60_000
    /** From this rank on, a "word" is as likely a misspelling in the lists' sources. */
    private const val RARE_RANK = 15_000

    /**
     * [letters]: the English letters typed; [key]: the lookup key of the Bangla they gave. Null when
     * that is most likely the word meant.
     */
    fun find(letters: String, key: String, list: WordList, sounds: SoundIndex, blocked: (String) -> Boolean): String? {
        val own = list.rank(key)
        val same = sounds.same(BanglaSound.of(key)).filter { it.key != key && it.rank <= MAX_RANK && !blocked(it.key) }
        if (same.isEmpty()) {
            if (own in 0..RARE_RANK) return null
            val altMatches = BanglaPhonetic.altBangla(letters)
                .flatMap { sounds.same(BanglaSound.of(BanglaText.key(it))) }
                .filter { it.key != key && it.rank <= MAX_RANK && !blocked(it.key) }
            return altMatches.minByOrNull { it.rank }?.word
        }
        // A double letter typed, or not, counts: "chotto" is ছোট্ট, not ছোট.
        val strict = BanglaSound.of(key, strict = true)
        fun cost(w: WordList.Found) = (w.rank + 10) * if (BanglaSound.of(w.key, strict = true) == strict) 1 else 6
        val best = same.minBy(::cost)

        // "valo", "kono": an o typed at the end is ো where that is as usual a word.
        if (letters.endsWith("o") && key.last() in 'ক'..'হ') {
            val open = same.filter { it.key.endsWith('\u09CB') && cost(it) <= 5 * cost(best) }.minByOrNull(::cost)
            if (open != null && (own < 0 || open.rank < own)) return open.word
        }
        if (own < 0) {
            val altBest = BanglaPhonetic.altBangla(letters)
                .flatMap { sounds.same(BanglaSound.of(BanglaText.key(it))) }
                .filter { it.key != key && it.rank <= MAX_RANK && !blocked(it.key) }
                .minByOrNull { it.rank }
            return if (altBest != null && altBest.rank * 2 < best.rank) altBest.word else best.word
        }
        // A real word: kept when it was spelled with care (capitals, joined letters) …
        if (letters.any { it !in 'a'..'z' } || "rr" in letters) return null
        if (own <= RARE_RANK && '\u09CD' in key) return null
        // … or when the other one is not far more common: জে → যে, ছাই → চাই.
        val times = if (own > RARE_RANK) 6 else 15
        if (own + 10 > times * cost(best)) return best.word
        // Check alternate phonetic forms (e.g. English loanwords, -se/-che, b/v) if typed form is rare.
        if (own > RARE_RANK) {
            val altBest = BanglaPhonetic.altBangla(letters)
                .flatMap { sounds.same(BanglaSound.of(BanglaText.key(it))) }
                .filter { it.key != key && it.rank <= MAX_RANK && !blocked(it.key) }
                .minByOrNull { it.rank }
            if (altBest != null && own + 10 > 6 * (altBest.rank + 10)) return altBest.word
        }
        return null
    }
}
