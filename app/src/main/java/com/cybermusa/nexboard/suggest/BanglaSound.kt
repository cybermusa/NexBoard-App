package com.cybermusa.nexboard.suggest

/**
 * How a Bangla word sounds, as a short code: words people spell the same with English letters have
 * the same code. "manush" gives মানুশ, which sounds like মানুষ; "jabo" gives জাব, like যাব.
 *
 * Told apart: k/kh, g/gh, t/th, d/dh, p/ph, b/bh. Not told apart: শ ষ স, ন ণ, জ য, ত ট, থ ঠ, দ ড,
 * ধ ঢ, র ড় ঢ়, চ ছ, long and short i and u, a double and a single letter, and ো or no vowel sign.
 * Not heard: ্য and ্ব under most letters, ঁ, ঃ.
 */
object BanglaSound {

    private const val HASANTA = '\u09CD'
    private const val NUKTA = '\u09BC'

    private val LETTERS: Map<Char, Char> = buildMap {
        fun all(letters: String, code: Char) = letters.forEach { put(it, code) }
        all("ক", 'k'); all("খ", 'K'); all("গ", 'g'); all("ঘ", 'G'); all("ঙং", 'N')
        all("চছ", 'c'); all("জয", 'j'); all("ঝ", 'J'); all("ঞনণ", 'n')
        all("টতৎ", 't'); all("ঠথ", 'T'); all("ডদ", 'd'); all("ঢধ", 'D')
        all("প", 'p'); all("ফ", 'f'); all("ব", 'b'); all("ভ", 'v'); all("ম", 'm')
        all("র", 'r'); all("ল", 'l'); all("শষস", 's'); all("হ", 'h')
        all("আ\u09BE", 'a'); all("\u09BF\u09C0", 'i'); all("\u09C1\u09C2", 'u'); all("এ\u09C7", 'e')
        all("ইঈ\u09C8", 'I'); all("উঊ\u09CC", 'U'); all("অও", 'o')
    }

    /** @param strict a double letter, or one with ্য or ্ব under it, is told apart from a single one. */
    fun of(word: String, strict: Boolean = false): String {
        val out = StringBuilder(word.length)
        var i = 0
        while (i < word.length) {
            val c = word[i]
            val joined = i > 0 && word[i - 1] == HASANTA
            var step = 1
            when {
                word.startsWith("অ\u09CDযা", i) -> { out.append('a'); step = 4 }
                word.startsWith("জ\u09CDঞ", i) -> { add(out, 'g', joined, strict); step = 3 }
                // "kkh": ক্ষ and ঃখ. At the start of a word it sounds like খ.
                word.startsWith("ক\u09CDষ", i) -> { out.append(if (i == 0) 'K' else 'X'); step = 3 }
                word.startsWith("ক\u09CDখ", i) -> { out.append('X'); step = 3 }
                word.startsWith("ঃখ", i) -> { out.append('X'); step = 2 }
                word.startsWith("ঙ\u09CDগ", i) -> { out.append('N'); step = 3 }
                word.startsWith("হ\u09CDয", i) && i > 0 -> { add(out, 'J', joined, strict); step = 3 }
                c == '\u09DC' || c == '\u09DD' -> out.append('r')
                c == '\u09DF' -> {
                    val vowelNext = word.getOrNull(i + 1)?.let { it in '\u09BE'..'\u09CC' } == true
                    out.append(if (vowelNext) '.' else 'y')
                }
                word.getOrNull(i + 1) == NUKTA -> {
                    step = 2
                    // য় between two vowels is hardly heard: হয়েছে is typed "hoyeche" and "hoeche" (হএছে).
                    val vowelNext = word.getOrNull(i + 2)?.let { it in '\u09BE'..'\u09CC' } == true
                    out.append(if (c != 'য') 'r' else if (vowelNext) '.' else 'y')
                }
                // Heard as a double letter (বিশ্ব, সমস্যা), but after র, ল and ম as themselves (পর্ব, পর্যন্ত).
                joined && c == 'য' && word.getOrNull(i - 2) != 'র' ||
                    joined && c == 'ব' && word.getOrNull(i - 2)?.let { it in "রলম" } != true && !word.startsWith("উদ\u09CDব") ->
                    if (strict && i > 2) out.lastOrNull()?.let { out.append(it) }
                (c == 'এ' || c == 'আ') && i > 0 -> out.append('.').append(if (c == 'এ') 'e' else 'a')
                c == 'ঋ' || c == '\u09C3' -> out.append("ri")
                c == 'ঐ' -> out.append("oI")
                c == 'ঔ' -> out.append("oU")
                else -> LETTERS[c]?.let { add(out, it, joined || it == 's' || it == 'c', strict) }
            }
            i += step
        }
        return out.toString()
    }

    /** Adds a consonant; a double one ("ত্ত", "ত্থ") counts once. */
    private fun add(out: StringBuilder, code: Char, joined: Boolean, strict: Boolean) {
        val last = out.lastOrNull()
        if (joined && !strict && last != null && last.lowercaseChar() == code.lowercaseChar() && last !in "aeiouIU") out.setLength(out.length - 1)
        out.append(code)
    }
}

/** The words of a [WordList] by their [BanglaSound]. */
class SoundIndex(private val list: WordList) {

    private val sounds: Array<String>
    private val at: IntArray

    init {
        val all = Array(list.size) { BanglaSound.of(list.found(it).key) }
        val order = all.indices.sortedWith(compareBy { all[it] })
        sounds = Array(order.size) { all[order[it]] }
        at = IntArray(order.size) { order[it] }
    }

    /** The words that sound exactly like [sound], most frequent first. */
    fun same(sound: String): List<WordList.Found> = collect(sound) { it == sound }

    /** Up to [limit] words that start with [sound], most frequent first. */
    fun starting(sound: String, limit: Int): List<WordList.Found> = collect(sound) { it.startsWith(sound) }.take(limit)

    private inline fun collect(sound: String, fits: (String) -> Boolean): List<WordList.Found> {
        if (sound.isEmpty()) return emptyList()
        var lo = 0
        var hi = sounds.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sounds[mid] < sound) lo = mid + 1 else hi = mid
        }
        val found = ArrayList<WordList.Found>()
        while (lo < sounds.size && fits(sounds[lo])) found += list.found(at[lo++])
        found.sortBy { it.rank }
        return found
    }
}
