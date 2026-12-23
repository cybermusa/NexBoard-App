package com.barta.keyboard.language

/**
 * Bangla typed with English letters: "ami" → আমি, "bangladesh" → বাংলাদেশ. The same spelling rules
 * people know from Avro and other phonetic keyboards, written for Barta; checked against another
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
    private val WORDS: Map<String, String> = mapOf(
        "amra" to "আমরা", "tomra" to "তোমরা", "apni" to "আপনি", "apnar" to "আপনার", "apnake" to "আপনাকে",
        "apnara" to "আপনারা", "jonno" to "জন্য", "jodi" to "যদি", "dukkho" to "দুঃখ", "dhaka" to "ঢাকা",
        "hridoy" to "হৃদয়", "bidyut" to "বিদ্যুৎ", "ujjol" to "উজ্জ্বল", "chittagong" to "চট্টগ্রাম",
        "eid" to "ঈদ", "school" to "স্কুল", "college" to "কলেজ", "university" to "ইউনিভার্সিটি",
        "phone" to "ফোন", "mobile" to "মোবাইল", "facebook" to "ফেসবুক", "messenger" to "মেসেঞ্জার",
        "whatsapp" to "হোয়াটসঅ্যাপ", "youtube" to "ইউটিউব", "google" to "গুগল", "internet" to "ইন্টারনেট",
        "computer" to "কম্পিউটার", "laptop" to "ল্যাপটপ", "office" to "অফিস", "doctor" to "ডাক্তার",
        "hospital" to "হাসপাতাল", "bus" to "বাস", "train" to "ট্রেন", "bike" to "বাইক", "ticket" to "টিকেট",
        "bank" to "ব্যাংক", "video" to "ভিডিও", "photo" to "ফটো", "picture" to "পিকচার", "camera" to "ক্যামেরা",
        "gallery" to "গ্যালারি", "class" to "ক্লাস", "sir" to "স্যার", "madam" to "ম্যাডাম", "ok" to "ওকে",
        "okay" to "ওকে", "sorry" to "সরি", "please" to "প্লিজ", "thanks" to "থ্যাংকস", "welcome" to "ওয়েলকাম",
        "hello" to "হ্যালো", "good" to "গুড", "nice" to "নাইস", "best" to "বেস্ট", "cool" to "কুল",
        "super" to "সুপার", "great" to "গ্রেট", "fine" to "ফাইন", "busy" to "বিজি", "free" to "ফ্রি",
        "ready" to "রেডি", "wait" to "ওয়েট", "perfect" to "পারফেক্ট", "code" to "কোড", "coding" to "কোডিং",
        "font" to "ফন্ট", "update" to "আপডেট", "message" to "মেসেজ", "copy" to "কপি", "paste" to "পেস্ট",
        "file" to "ফাইল", "link" to "লিঙ্ক", "app" to "অ্যাপ", "apps" to "অ্যাপস", "system" to "সিস্টেম",
        "page" to "পেজ", "group" to "গ্রুপ", "post" to "পোস্ট", "comment" to "কমেন্ট", "share" to "শেয়ার",
        "like" to "লাইক", "fix" to "ফিক্স", "setting" to "সেটিং", "settings" to "সেটিংস",
        "keyboard" to "কিবোর্ড", "gboard" to "জিবোর্ড", "nexboard" to "নেক্সবোর্ড", "gemini" to "জেমিনি",
        "screen" to "স্ক্রিন", "screenshot" to "স্ক্রিনশট", "voice" to "ভয়েস", "call" to "কল",
        "chat" to "চ্যাট", "number" to "নাম্বার", "time" to "টাইম", "date" to "ডেট", "online" to "অনলাইন",
        "offline" to "অফলাইন", "account" to "অ্যাকাউন্ট", "profile" to "প্রোফাইল", "password" to "পাসওয়ার্ড",
        "email" to "ইমেইল", "browser" to "ব্রাউজার", "chrome" to "ক্রোম", "android" to "অ্যান্ড্রয়েড",
        "iphone" to "আইফোন", "samsung" to "স্যামসাং", "vivo" to "ভিভো", "download" to "ডাউনলোড",
        "upload" to "আপলোড", "install" to "ইনস্টল", "uninstall" to "আনইনস্টল", "login" to "লগইন",
        "logout" to "লগআউট", "cancel" to "ক্যান্সেল", "delete" to "ডিলিট", "save" to "সেভ", "send" to "সেন্ড",
        "open" to "ওপেন", "close" to "ক্লোজ", "start" to "স্টার্ট", "stop" to "স্টপ", "check" to "চেক",
        "click" to "ক্লিক", "button" to "বাটন", "theme" to "থিম", "style" to "স্টাইল", "size" to "সাইজ",
        "type" to "টাইপ", "line" to "লাইন", "site" to "সাইট", "note" to "নোট", "home" to "হোম",
        "game" to "গেম", "live" to "লাইভ", "price" to "প্রাইস", "order" to "অর্ডার", "payment" to "পেমেন্ট",
        "client" to "ক্লায়েন্ট", "business" to "বিজনেস", "company" to "কোম্পানি", "service" to "সার্ভিস",
        "support" to "সাপোর্ট", "problem" to "প্রবলেম", "solution" to "সলিউশন", "option" to "অপশন",
        "version" to "ভার্সন", "server" to "সার্ভার", "network" to "নেটওয়ার্ক", "wifi" to "ওয়াইফাই",
        "data" to "ডাটা", "battery" to "ব্যাটারি", "charger" to "চার্জার", "music" to "মিউজিক",
        "movie" to "মুভি", "status" to "স্ট্যাটাস", "story" to "স্টোরি", "channel" to "চ্যানেল",
        "contact" to "কন্টাক্ট", "custom" to "কাস্টম", "design" to "ডিজাইন", "error" to "এরর",
        "result" to "রেজাল্ট", "friend" to "ফ্রেন্ড", "family" to "ফ্যামিলি", "location" to "লোকেশন",
        "address" to "অ্যাড্রেস", "delivery" to "ডেলিভারি", "bkash" to "বিকাশ", "rocket" to "রকেট",
        "icon" to "আইকন", "color" to "কালার", "list" to "লিস্ট", "menu" to "মেনু", "search" to "সার্চ",
        "backup" to "ব্যাকআপ", "restore" to "রিস্টোর", "sync" to "সিঙ্ক", "reset" to "রিসেট",
        "restart" to "রিস্টার্ট", "power" to "পাওয়ার", "volume" to "ভলিউম", "sound" to "সাউন্ড",
        "audio" to "অডিও", "record" to "রেকর্ড", "text" to "টেক্সট", "word" to "ওয়ার্ড", "emoji" to "ইমোজি",
        "sticker" to "স্টিকার", "pdf" to "পিডিএফ", "apk" to "এপিকে", "build" to "বিল্ড",
        "release" to "রিলিজ", "github" to "গিটহাব", "commit" to "কমিট", "push" to "পুশ",
        "script" to "স্ক্রিপ্ট", "prompt" to "প্রম্পট", "model" to "মডেল", "token" to "টোকেন",
        "admin" to "অ্যাডমিন", "user" to "ইউজার", "member" to "মেম্বার", "owner" to "ওনার",
        "review" to "রিভিউ", "report" to "রিপোর্ট", "block" to "ব্লক", "verify" to "ভেরিফাই",
        "recover" to "রিকভার", "recovery" to "রিকভারি", "suspend" to "সাসপেন্ড", "disable" to "ডিসেবল",
        "active" to "অ্যাক্টিভ", "boost" to "বুস্ট", "follow" to "ফলো", "follower" to "ফলোয়ার",
        "subscribe" to "সাবস্ক্রাইব", "watch" to "ওয়াচ", "play" to "প্লে", "pause" to "পজ",
        "next" to "নেক্সট", "back" to "ব্যাক", "skip" to "স্কিপ", "confirm" to "কনফার্ম",
        "connect" to "কানেক্ট", "control" to "কন্ট্রোল", "complete" to "কমপ্লিট", "create" to "ক্রিয়েট",
        "edit" to "এডিট", "remove" to "রিমুভ", "clear" to "ক্লিয়ার", "select" to "সিলেক্ট",
        "direct" to "ডাইরেক্ট", "local" to "লোকাল", "public" to "পাবলিক", "private" to "প্রাইভেট",
        "special" to "স্পেশাল", "original" to "অরিজিনাল", "default" to "ডিফল্ট", "normal" to "নরমাল",
        "simple" to "সিম্পল", "basic" to "বেসিক", "premium" to "প্রিমিয়াম", "total" to "টোটাল",
        "final" to "ফাইনাল", "extra" to "এক্সট্রা", "double" to "ডাবল", "single" to "সিঙ্গেল",
        "center" to "সেন্টার", "middle" to "মিডল", "full" to "ফুল", "short" to "শর্ট",
        "smart" to "স্মার্ট", "auto" to "অটো", "manual" to "ম্যানুয়াল",
    )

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
     * Alternate phonetic Bangla spellings for English loanwords typed in Avro (e.g. "c" -> ক/স,
     * silent trailing "e", trailing "y" -> ই, "tion" -> শন, "ge" -> জ), used by [SoundFix] and
     * [Suggester] to match dictionary words just like Gboard.
     */
    fun altBangla(letters: String): List<String> {
        val low = letters.lowercase()
        if (low.length < 2 || low.any { !isLetter(it) }) return emptyList()
        val forms = LinkedHashSet<String>()
        var f = low
            .replace("tion", "shon")
            .replace("sion", "shon")
            .replace("ck", "k")
        if (f.endsWith("ge") && f.length > 3) f = f.dropLast(2) + "j"
        if (f.endsWith("y") && f.length > 2) f = f.dropLast(1) + "i"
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
        // Silent trailing 'e' after a consonant (e.g. code -> kod, save -> sav, online -> onlin).
        if (cFixed.length >= 4 && cFixed.endsWith("e") && cFixed[cFixed.length - 2] !in "aeiou") {
            val noE = cFixed.dropLast(1)
            forms += noE
            // English magic-e vowel shifts: aCe -> eC (save -> sev), iCe -> aiC (file -> fail).
            if (noE.length >= 3) {
                val vIdx = noE.length - 2
                when (noE[vIdx]) {
                    'a' -> forms += noE.substring(0, vIdx) + "e" + noE.last()
                    'i' -> forms += noE.substring(0, vIdx) + "ai" + noE.last()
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
