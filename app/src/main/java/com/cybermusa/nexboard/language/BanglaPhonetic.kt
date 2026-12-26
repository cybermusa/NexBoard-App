package com.cybermusa.nexboard.language

/**
 * Bangla typed with English letters: "ami" → আমি, "bangladesh" → বাংলাদেশ. The same spelling rules
 * people know from Avro and other phonetic keyboards, written for NexBoard; checked against another
 * phonetic keyboard on the same phone (see `BanglaPhoneticTest`).
 *
 * Capitals count: t ত / T ট, d দ / D ড, n ন / N ণ, r র / R ড়, i ই / I ঈ, u উ / U ঊ, o (inherent
 * vowel) / O ও, S শ / s স, Sh ষ, Z ্য, y য় / after a consonant ্য. "rr" before a consonant is reph,
 * "rri" is ঋ.
 *
 * The whole word is worked out again on every key, so "s" (স) becomes শ when "h" follows.
 */
object BanglaPhonetic {

    /** What the text ends with, which decides the form of the next vowel or consonant. */
    private enum class End { START, CONSONANT, VOWEL, MARK }

    /** Letters by their English spelling; longer spellings win. */
    private val CONSONANTS: Map<String, String> = mapOf(
        "kkh" to "ক্ষ", "kSh" to "ক্ষ", "kh" to "খ", "k" to "ক", "q" to "ক",
        "gh" to "ঘ", "gg" to "জ্ঞ", "GG" to "জ্ঞ", "g" to "গ", "G" to "গ", "Ng" to "ঙ",
        "ch" to "ছ", "c" to "চ", "C" to "চ", "jNG" to "জ্ঞ", "jh" to "ঝ", "j" to "জ", "J" to "জ", "NG" to "ঞ",
        "Th" to "ঠ", "T" to "ট", "Dh" to "ঢ", "D" to "ড", "N" to "ণ",
        "th" to "থ", "t" to "ত", "dh" to "ধ", "d" to "দ", "n" to "ন",
        "ph" to "ফ", "f" to "ফ", "p" to "প", "bh" to "ভ", "v" to "ভ", "b" to "ব", "m" to "ম",
        "z" to "য", "r" to "র", "l" to "ল",
        "Sh" to "ষ", "sh" to "শ", "S" to "শ", "s" to "স", "h" to "হ",
        "Rh" to "ঢ়", "R" to "ড়",
    )

    private const val HASANTA = '্'

    /** Pairs that join when typed without a vowel between them. Others stay side by side ("bolte" বলতে). */
    private val JOINS: Set<String> = (
        "কক কট কত কম কল কস কষ গধ গন গণ গম গল ঘন ঙক ঙখ ঙগ ঙঘ ঙম " +
            "চচ চছ চঞ জজ জঝ জঞ ঞচ ঞছ ঞজ ঞঝ টট ডড ণট ণঠ ণড ণঢ ণণ ণন ণম " +
            "তত তথ তন তম থম দগ দঘ দদ দধ দভ দম নট নঠ নড নত নথ নদ নধ নন নম নস " +
            "পট পত পন পপ পল পস ফল বজ বদ বধ বব বল ভল মন মফ মভ মপ মব মম মল " +
            "লক লগ লট লড লপ লম লল লফ শচ শছ শন শম শল ষক ষট ষঠ ষণ ষপ ষফ ষম " +
            "সক সখ সট সত সথ সন সপ সফ সম সল হন হণ হম হল"
        ).split(' ').toSet()

    /** Common words whose usual English spelling gives something else by the rules. [SUFFIXES] may follow. */
    private val WORDS: Map<String, String> get() = AvroLexicon.WORDS

    private val SUFFIXES = setOf("r", "e", "er", "te", "ta", "ti", "ke", "o", "i", "der", "gulo", "guli")

    /**
     * The Bangla for [typed]. Characters that are no English letters stay as they are.
     * [before]: the character already in the text right before it, so a vowel added to a finished
     * word takes the right form ("কর" + "e" → করে).
     */
    fun convert(typed: String, before: Char? = null): String {
        val start = endOf(before)
        return (if (start == End.START) word(typed) else null) ?: spell(typed, start)
    }

    private fun word(typed: String): String? {
        val lookup = if (typed.length >= 2 && typed[0].isUpperCase() && typed.drop(1).all { it.isLowerCase() }) {
            typed.lowercase()
        } else {
            typed
        }
        WORDS[lookup]?.let { return it }
        for (n in lookup.length - 1 downTo maxOf(3, lookup.length - 4)) {
            val stem = WORDS[lookup.substring(0, n)] ?: continue
            var suffix = lookup.substring(n)
            if (suffix !in SUFFIXES) continue
            // The e of "phone" / "code" is not heard: ফোন + ের, কোড + ে.
            val silent = lookup[n - 1] == 'e' && endOf(stem.last()) == End.CONSONANT
            if (silent && suffix == "r") suffix = "er"
            // "phonei", "jodio": ই and ও stand on their own there.
            if (suffix == "i") return stem + "ই"
            if (suffix == "o") return stem + "ও"
            return stem + spell(suffix, if (lookup[n - 1] in "aiou") End.VOWEL else endOf(stem.last()))
        }
        return null
    }

    /**
     * Alternate phonetic Bangla spellings for English loanwords and everyday Bangla chat variants
     * typed in Avro (e.g. "excuse" -> এক্সকিউজ, "morning" -> মর্নিং, "igh" -> াই, "ture" -> চার,
     * "uCe" -> ইউ+ব্যঞ্জন, "tion"/"sion" -> শন/জন, "r"+consonant -> রেফ, silent trailing "e",
     * "-se"/"-che" verbs), used by [SoundFix] and [Suggester] to match dictionary words accurately.
     */
    fun altBangla(letters: String): List<String> {
        val low = letters.lowercase()
        if (low.length < 2 || low.any { !isLetter(it) }) return emptyList()
        val forms = LinkedHashSet<String>()

        var f = low
            .replace("tion", "shon")
            .replace("ture", "car")
            .replace("ious", "ias")
            .replace("eous", "ias")
            .replace("ous", "as")
            .replace("igh", "ai")
            .replace("dge", "j")
            .replace("ck", "k")
            .replace("ph", "f")
            .replace("qu", "kw")
        if (f.startsWith("kn") && f.length > 2) f = f.substring(1)
        if (f.startsWith("wr") && f.length > 2) f = f.substring(1)
        if (f.startsWith("wh") && f.length > 2) f = "w" + f.substring(2)
        if (f.contains("sion")) {
            forms += f.replace("sion", "jon")
            f = f.replace("sion", "shon")
        }
        if (f.contains("sure")) {
            forms += f.replace("sure", "jar")
            f = f.replace("sure", "shar")
        }
        if (f.endsWith("ge") && f.length > 3) f = f.dropLast(2) + "j"
        if (f.endsWith("ce") && f.length > 3) f = f.dropLast(2) + "s"
        if (f.endsWith("y") && f.length > 2) {
            forms += f.dropLast(1) + "ai"
            f = f.dropLast(1) + "i"
        }

        // Replace 'c' (not 'ch') with 's' before e/i/y and 'k' elsewhere.
        val cFixed = buildString(f.length) {
            for (idx in f.indices) {
                val ch = f[idx]
                if (ch == 'c' && f.getOrNull(idx + 1) != 'h') {
                    val next = f.getOrNull(idx + 1)
                    append(if (next == 'e' || next == 'i' || next == 'y') 's' else 'k')
                } else {
                    append(ch)
                }
            }
        }
        if (cFixed != low) forms += cFixed

        // English vowel digraphs: ee/ea -> i, oo -> u, ou/ow -> au & o.
        val vowelFixed = cFixed
            .replace("ee", "i")
            .replace("ea", "i")
            .replace("oo", "u")
        if (vowelFixed != cFixed) forms += vowelFixed
        if ("ou" in vowelFixed || "ow" in vowelFixed) {
            forms += vowelFixed.replace("ou", "au").replace("ow", "au")
            forms += vowelFixed.replace("ou", "o").replace("ow", "o")
        }

        // English 'r' before a consonant often maps to Bangla reph (র্): morning -> morrning (মর্নিং).
        val rephFixed = vowelFixed.replace(Regex("(?<=[aeiou])r(?=[bcdfghjklmnpqstvwxz])"), "rr")
        if (rephFixed != vowelFixed) forms += rephFixed

        // Silent trailing 'e' and English magic-e vowel shifts:
        // aCe -> eC (save -> sev), iCe -> aiC (file -> fail), uCe -> iuC / iuj (excuse -> exkiuj, cute -> kiut).
        for (base in listOf(cFixed, vowelFixed, rephFixed).distinct()) {
            if (base.length >= 4 && base.endsWith("e") && base[base.length - 2] !in "aeiou") {
                val noE = base.dropLast(1)
                forms += noE
                if (noE.length >= 3) {
                    val vIdx = noE.length - 2
                    val lastC = noE.last()
                    when (noE[vIdx]) {
                        'a' -> forms += noE.substring(0, vIdx) + "e" + lastC
                        'i' -> forms += noE.substring(0, vIdx) + "ai" + lastC
                        'u' -> {
                            forms += noE.substring(0, vIdx) + "iu" + lastC
                            if (lastC == 's') forms += noE.substring(0, vIdx) + "iuj"
                        }
                    }
                }
            }
        }

        // 'y' between consonants sounds like 'i' (system -> sistem).
        val yFixed = cFixed.replace(Regex("(?<=[^aeiou])y(?=[^aeiou])"), "i")
        if (yFixed != cFixed && yFixed != low) forms += yFixed

        // Leading 'u' before consonant often sounds like 'a' in loanwords (update -> apdet).
        if (cFixed.startsWith("u") && cFixed.length >= 3 && cFixed[1] !in "aeiou") {
            forms += "a" + cFixed.substring(1)
            if (cFixed.length >= 4 && cFixed.endsWith("e") && cFixed[cFixed.length - 2] !in "aeiou") {
                val noE = "a" + cFixed.substring(1, cFixed.length - 1)
                forms += noE
                if (noE.length >= 3 && noE[noE.length - 2] == 'a') {
                    forms += noE.substring(0, noE.length - 2) + "e" + noE.last()
                }
            }
        }

        // Colloquial Bangla verb endings typed with 's' instead of 'ch': korse -> korche, kortesi -> kortechi.
        val verbFixes = listOf(
            "tesen" to "techen", "tesi" to "techi", "tese" to "teche",
            "silam" to "chilam", "silo" to "chilo", "sila" to "chila",
            "ssen" to "cchen", "sse" to "chhe", "se" to "che", "si" to "chi",
        )
        for ((from, to) in verbFixes) {
            if (low.length > from.length + 1 && low.endsWith(from)) {
                forms += low.dropLast(from.length) + to
                break
            }
        }

        // Leading 'a' sometimes represents 'o' (avro -> ovro).
        if (low.startsWith("a") && low.length >= 3 && low[1] !in "aeiou") {
            forms += "o" + low.substring(1)
        }
        // 'b' <-> 'v' for everyday chat spellings (kibabe -> kivabe, abro -> avro).
        if ('b' in low || 'v' in low) {
            forms += low.replace('b', 'v')
            forms += low.replace('v', 'b')
        }
        // 'be' at start often corresponds to 'ব্য' (bepar -> bZapar, bebohar -> bZobohar).
        if (low.startsWith("be") && low.length >= 4) {
            forms += "bZa" + low.substring(2)
            forms += "bZo" + low.substring(2)
        }
        // Collapse repeated consonants (somossa -> somosa).
        val collapsed = low.replace(Regex("([bcdfghjklmnpqrstvwxyz])\\1+"), "$1")
        if (collapsed != low) forms += collapsed

        return forms.map { spell(it, End.START) }.distinct()
    }

    private fun spell(typed: String, start: End): String {
        val out = StringBuilder()
        var end = start
        /** The last letter typed was a consonant with no vowel after it, so the next one may join it. */
        var open = false
        var i = 0
        fun at(k: Int) = typed.getOrNull(i + k)
        fun starts(s: String) = typed.startsWith(s, i)
        fun vowel(own: String, sign: String, length: Int, afterVowel: String = own) {
            out.append(if (open || end == End.CONSONANT) sign else if (end == End.VOWEL) afterVowel else own)
            end = End.VOWEL
            open = false
            i += length
        }
        fun consonant(letter: String, length: Int) {
            // "nj" ঞ্জ, "nc" ঞ্চ: before these letters ন is written ঞ.
            if (open && out.last() == 'ন' && letter[0] in "চছজঝ") out.setCharAt(out.lastIndex, 'ঞ')
            if (open && joins(out, letter)) out.append(HASANTA)
            out.append(letter)
            end = End.CONSONANT
            open = true
            i += length
        }
        while (i < typed.length) {
            val c = typed[i]
            when {
                starts("rri") -> vowel("ঋ", "ৃ", 3)
                // Reph: র্ on the consonant that follows.
                starts("rr") && at(2)?.let { it.isLetter() && it.lowercaseChar() !in "aeiou" && it != 'r' } == true -> {
                    out.append("র্")
                    end = End.START
                    open = false
                    i += 2
                }
                starts("OI") -> vowel("ঐ", "ৈ", 2)
                starts("OU") -> vowel("ঔ", "ৌ", 2)
                starts("oo") -> vowel("উ", "ু", 2)
                starts("ee") -> vowel("ঈ", "ী", 2)
                // "raat", "gaan": a long a, not two.
                starts("aa") -> vowel("আ", "া", 2, afterVowel = "য়া")
                c == 'a' || c == 'A' -> vowel("আ", "া", 1, afterVowel = "য়া")
                c == 'i' -> vowel("ই", "ি", 1)
                c == 'I' -> vowel("ঈ", "ী", 1)
                c == 'u' -> vowel("উ", "ু", 1)
                c == 'U' -> vowel("ঊ", "ূ", 1)
                c == 'e' || c == 'E' -> vowel("এ", "ে", 1)
                c == 'O' -> vowel("ও", "ো", 1)
                c == 'o' -> vowel("অ", "", 1, afterVowel = "ও")
                starts("ngg") -> consonant("ঙ্গ", 3)
                starts("ng") -> {
                    // ং, but with a vowel after it ঙ্গ: "song" সং, "songe" সঙ্গে.
                    if (at(2)?.let { it in "aeiouAEIOU" } == true) {
                        consonant("ঙ্গ", 2)
                    } else {
                        out.append("ং")
                        end = End.MARK
                        open = false
                        i += 2
                    }
                }
                // Written many ways in chats: "hochche", "hocchhe", "kichhu".
                starts("chchh") || starts("chch") -> {
                    consonant("চ", 0)
                    consonant("ছ", if (starts("chchh")) 5 else 4)
                }
                starts("chh") -> consonant("ছ", 3)
                (c == 'y' || c == 'Y' || c == 'Z') && open -> {
                    // র‍্য needs the joiner, else it would be reph on য.
                    out.append(if (out.endsWith("র") && !out.endsWith("্র")) "\u200D্য" else "্য")
                    i++
                }
                c == 'Z' -> consonant("য", 1)
                c == 'y' || c == 'Y' -> {
                    out.append(if (c == 'y' && end == End.START) "ইয়" else "য়")
                    end = End.CONSONANT
                    open = false
                    i++
                }
                c == 'w' || c == 'W' -> if (open) {
                    out.append("্ব")
                    i++
                } else {
                    out.append("ও")
                    end = End.VOWEL
                    i++
                }
                c == 'x' || c == 'X' -> {
                    if (end == End.START) out.append("এ")
                    consonant("ক্স", 1)
                }
                else -> {
                    val spelling = (3 downTo 1).firstNotNullOfOrNull { n -> spellingAt(typed, i, n) }
                    if (spelling != null) {
                        consonant(CONSONANTS.getValue(spelling.first), spelling.second)
                    } else {
                        out.append(c)
                        end = endOf(c)
                        open = false
                        i++
                    }
                }
            }
        }
        return out.toString()
    }

    /** The spelling of [n] letters at [i], and how many letters it takes. Capitals without a meaning of their own count as small. */
    private fun spellingAt(typed: String, i: Int, n: Int): Pair<String, Int>? {
        if (i + n > typed.length) return null
        val s = typed.substring(i, i + n)
        if (s in CONSONANTS) return s to n
        val low = s.map { if (it in "BCFHKLMPQVX") it.lowercaseChar() else it }.joinToString("")
        return if (low in CONSONANTS) low to n else null
    }

    /** Does [letter] join the consonant [out] ends with? */
    private fun joins(out: StringBuilder, letter: String): Boolean {
        val last = lastConsonant(out) ?: return false
        val first = letter[0]
        if (letter == "ড়" || letter == "ঢ়") return false
        // ্র goes under (nearly) every consonant.
        if (first == 'র') return last != 'র' && last != 'ঞ' && last != 'ণ' && last != 'ঙ'
        return "$last$first" in JOINS
    }

    private fun lastConsonant(out: StringBuilder): Char? = out.lastOrNull()?.takeIf { it in 'ক'..'হ' }

    private fun endOf(c: Char?): End = when (c) {
        null -> End.START
        in 'ক'..'হ', '\u09BC', 'ৎ' -> if (c == 'ৎ') End.MARK else End.CONSONANT
        in 'অ'..'ঔ', in 'া'..'ৌ' -> End.VOWEL
        'ং', 'ঃ', 'ঁ' -> End.MARK
        else -> End.START
    }

    fun isLetter(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z'

    /** Marks on long press that go into the word being typed as they are. */
    fun isMark(c: Char): Boolean = c == 'ঁ' || c == 'ঃ' || c == 'ৎ' || c == HASANTA
}
