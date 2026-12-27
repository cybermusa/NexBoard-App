package com.cybermusa.nexboard.suggest

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.cybermusa.nexboard.language.AvroLexicon
import com.cybermusa.nexboard.language.BanglaPhonetic
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min
import kotlin.math.pow

/**
 * Picks the suggestions for the strip: completions of the word being typed, or next words after a
 * space. Built-in word and pair lists give the start; the user's own words and word pairs push
 * their choices up (spec D7). Words one letter off are found too (D3). No autocorrect: a
 * suggestion is only used when tapped.
 *
 * [suggest] runs on a background thread (the service's suggestion thread); the lists it reads are
 * either read-only or synchronized.
 */
class Suggester(context: Context) {

    private val app = context.applicationContext
    private val lists = ConcurrentHashMap<String, WordList>()
    private val pairLists = ConcurrentHashMap<String, PairList>()
    val user = UserDictionary.get(app)

    // Load the lists in the background so the first keystrokes are not slowed down.
    private val loader = Thread {
            for (lang in listOf("bn", "en")) {
                runCatching { lists[lang] = WordList.load(app, lang) }
                pairLists[lang] = PairList.load(app, lang)
            }
        }.also { it.start() }

    /** The Bangla words by their sound, for phonetic typing. Read when it is first used. */
    @Volatile
    private var sounds: SoundIndex? = null

    /** Gets the phonetic index ready. Takes a moment: not on the main thread. */
    fun prepareSounds() {
        if (sounds == null) lists["bn"]?.let { sounds = SoundIndex(it) }
    }

    /** For smart touch: the built-in words, and the user's own, by their English letters. */
    @Volatile
    private var englishTouch: LetterIndex? = null
    @Volatile
    private var banglishTouch: LetterIndex? = null
    @Volatile
    private var ownEnglishTouch: LetterIndex? = null
    @Volatile
    private var ownBanglaTouch: LetterIndex? = null

    /** Gets smart touch ready and takes in newly learned words. Takes a moment: not on the main thread. */
    @Synchronized
    fun prepareTouch() {
        loader.join() // the keyboard may open before the lists are read
        val english = lists["en"] ?: return
        val bangla = lists["bn"] ?: return
        if (englishTouch == null) {
            englishTouch = LetterIndex.of((0 until english.size).map { english.found(it) }.map { it.key to builtInWord(it.rank) })
        }
        if (banglishTouch == null) {
            val entries = ArrayList<Pair<String, Double>>()
            for (i in 0 until bangla.size) {
                val found = bangla.found(i)
                if (found.rank < TOUCH_BANGLA_WORDS) BanglaLatin.spellings(found.word).forEach { entries += it to builtInWord(found.rank) }
            }
            AvroLexicon.WORDS.keys.forEach { entries += it.lowercase() to LEXICON_WEIGHT }
            banglishTouch = LetterIndex.of(entries)
        }
        val own = user.learnedWords("")
        ownEnglishTouch = LetterIndex.of(own.filter { it.first == "en" }.map { it.second.word.lowercase() to userWord(it.second) })
        ownBanglaTouch = LetterIndex.of(own.filter { it.first == "bn" }.flatMap { (_, e) -> BanglaLatin.spellings(e.word).map { it to userWord(e) } })
    }

    /**
     * How likely the typing goes on as [prefix] (English letters, lower case). [phonetic]: Bangla
     * typed with English letters; otherwise English, where Banglish counts too. 0 until ready.
     */
    fun touchWeight(prefix: String, phonetic: Boolean): Double {
        val banglish = banglishTouch?.weight(prefix) ?: return 0.0
        return if (phonetic) {
            banglish + (ownBanglaTouch?.weight(prefix) ?: 0.0)
        } else {
            (englishTouch?.weight(prefix) ?: 0.0) + (ownEnglishTouch?.weight(prefix) ?: 0.0) + banglish / 2
        }
    }

    /**
     * Phonetic typing: the word meant by [word], typed as [letters], when that is no Bangla word (or
     * a far less common one) and another one sounds the same: জাব → যাব. Null: leave it as it is.
     * Quick enough for a key press.
     */
    fun soundFix(word: String, letters: String): String? {
        val key = BanglaText.key(word)
        if ((user.entry("bn", key)?.count ?: 0) >= 2) return null // the user's own word
        return SoundFix.find(letters, key, lists["bn"] ?: return null, sounds ?: return null) { user.isBlocked("bn", it) }
    }

    /** English autocorrect for the finished word [typed], or null to leave it (see [AutoCorrect]). */
    fun autoCorrection(typed: String, previous: String?): String? {
        // Without both lists a Banglish word cannot be told from a slip.
        val english = lists["en"] ?: return null
        val bangla = lists["bn"] ?: return null
        return AutoCorrect.correct(
            typed, previous, english, bangla,
            isOwnWord = { (user.entry("en", BanglaText.key(it))?.count ?: 0) >= 2 },
            isBlocked = { user.isBlocked("en", BanglaText.key(it)) },
        )
    }

    /**
     * Up to [MAX] suggestions, best first. [keyboardLang] decides the language when nothing is
     * typed yet ("bn" or "en"). [phonetic]: the word was typed with English letters, so words that
     * sound the same count, not neighbour keys. [fix]: its letters, when a space will put it right;
     * then the first suggestion is what the space puts in ([soundFix]) and the second the word as typed.
     */
    fun suggest(
        ctx: WordContext,
        keyboardLang: String,
        personalized: Boolean,
        nextWord: Boolean,
        phonetic: Boolean = false,
        fix: String? = null,
        emailField: Boolean = false,
        phoneField: Boolean = false,
    ): List<String> {
        val started = SystemClock.elapsedRealtimeNanos()
        val prev = ctx.previous?.let(BanglaText::normalize)
        val result = if (ctx.prefix.isEmpty()) {
            when {
                emailField && personalized -> user.emails(limit = MAX)
                    .filter { !user.isBlocked("en", BanglaText.key(it.word)) }
                    .map { it.word }
                phoneField && personalized -> user.phoneNumbers(limit = MAX)
                    .filter { !user.isBlocked("en", BanglaText.key(it.word)) }
                    .map { it.word }
                !nextWord || prev == null -> emptyList()
                else -> nextWords(WordText.lang(prev), BanglaText.key(prev), personalized)
            }
        } else {
            if (phonetic) prepareSounds()
            val fixed = fix?.let { soundFix(ctx.prefix, it) }
            val found = completions(ctx.prefix, prev, personalized, phonetic, fix, emailField, phoneField)
            if (fixed == null) found else (listOf(fixed, ctx.prefix) + (found - fixed)).take(MAX)
        }
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "suggest '${ctx.prefix}' in ${(SystemClock.elapsedRealtimeNanos() - started) / 1000} µs")
        }
        return result
    }

    /** Nothing typed after a space: built-in and the user's next words after [prevKey]. */
    private fun nextWords(lang: String, prevKey: String, personalized: Boolean): List<String> {
        val list = lists[lang]
        val scores = HashMap<String, Double>()
        val shown = HashMap<String, String>()
        pairLists[lang]?.next(prevKey)?.forEachIndexed { pos, word ->
            val key = BanglaText.key(word)
            scores[key] = (scores[key] ?: 0.0) + builtInPair(pos)
            shown.putIfAbsent(key, word)
        }
        if (personalized) {
            for (e in user.next(lang, prevKey, 40)) {
                val key = BanglaText.key(e.word)
                scores[key] = (scores[key] ?: 0.0) + userPair(e)
                shown.putIfAbsent(key, e.word)
            }
        }
        // Tie-breaker: the built-in word's own score, a tenth of it.
        for (key in scores.keys.toList()) {
            val rank = list?.rank(key) ?: -1
            if (rank >= 0) scores[key] = scores.getValue(key) + builtInWord(rank) / 10
        }
        return scores.entries
            .filter { !user.isBlocked(lang, it.key) }
            .sortedByDescending { it.value }
            .take(MAX)
            .map { list?.word(it.key) ?: shown[it.key] ?: it.key }
    }

    /** Words starting with the typed [prefix], plus words one letter off (score ÷ 4, or ÷ 1.5 for the closest). */
    private fun completions(
        prefix: String,
        prev: String?,
        personalized: Boolean,
        phonetic: Boolean,
        letters: String? = null,
        emailField: Boolean = false,
        phoneField: Boolean = false,
    ): List<String> {
        val lang = WordText.lang(prefix)
        val prefixKey = BanglaText.key(prefix)
        val list = lists[lang]
        val prevKey = prev?.takeIf { WordText.lang(it) == lang }?.let(BanglaText::key)

        // Next words after the previous word, by key: they push matching completions up.
        val builtInNext = HashMap<String, Int>()
        if (prevKey != null) pairLists[lang]?.next(prevKey)?.forEachIndexed { pos, w -> builtInNext.putIfAbsent(BanglaText.key(w), pos) }
        val userNext = HashMap<String, UserDictionary.Entry>()
        if (prevKey != null && personalized) user.next(lang, prevKey, 60).forEach { userNext[BanglaText.key(it.word)] = it }

        val scores = HashMap<String, Double>()
        val shown = HashMap<String, String>()

        fun score(key: String, rank: Int): Double {
            var s = if (rank >= 0) builtInWord(rank) else 0.0
            if (personalized) {
                val e = user.entry(lang, key)
                if (e != null) {
                    val isEmail = WordText.isEmail(e.word)
                    val isPhone = WordText.isPhoneNumber(e.word)
                    // Regular unknown words need two uses to hide typos, but saved emails and phone numbers appear immediately.
                    if (rank < 0 && !isEmail && !isPhone && e.count < 2) return -1.0
                    s += userWord(e)
                    if (isEmail && (emailField || prefix.contains('@'))) s += 50_000.0
                    if (isPhone && (phoneField || WordText.isPhonePrefix(prefix))) s += 50_000.0
                } else if (rank < 0) {
                    return -1.0
                }
            } else if (rank < 0) {
                return -1.0
            }
            builtInNext[key]?.let { s += builtInPair(it) }
            userNext[key]?.let { s += userPair(it) }
            return s
        }

        fun consider(key: String, word: String, rank: Int, divide: Double) {
            if (key == prefixKey || user.isBlocked(lang, key)) return
            val s = score(key, rank)
            if (s <= 0) return
            val v = s / divide
            if (v > (scores[key] ?: 0.0)) {
                scores[key] = v
                shown.putIfAbsent(key, word)
            }
        }

        fun search(key: String, builtInLimit: Int, userLimit: Int, divide: Double) {
            list?.complete(key, builtInLimit)?.forEach { consider(it.key, it.word, it.rank, divide) }
            if (personalized) {
                for (e in user.wordsStartingWith(lang, key, userLimit)) {
                    val k = BanglaText.key(e.word)
                    consider(k, e.word, list?.rank(k) ?: -1, divide)
                }
            }
        }

        search(prefixKey, 60, 40, 1.0)
        // The previous word's next words that start with the prefix, even if far down the list.
        for ((k, _) in builtInNext) if (k.startsWith(prefixKey)) consider(k, list?.word(k) ?: k, list?.rank(k) ?: -1, 1.0)
        for ((k, e) in userNext) if (k.startsWith(prefixKey)) consider(k, e.word, list?.rank(k) ?: -1, 1.0)

        val sounds = if (phonetic && lang == "bn") sounds else null
        if (sounds != null) {
            // Typed with English letters: a word that sounds the same is most likely the one meant.
            val sound = BanglaSound.of(prefixKey)
            sounds.same(sound).forEach { consider(it.key, it.word, it.rank, SAME_SOUND_DIVIDE) }
            sounds.starting(sound, 30).forEach { consider(it.key, it.word, it.rank, SOUND_DIVIDE) }
            if (!letters.isNullOrEmpty()) {
                val altDivide = if ((list?.rank(prefixKey) ?: -1) < 0) SAME_SOUND_DIVIDE * 1.5 else SOUND_DIVIDE
                for (alt in BanglaPhonetic.altBangla(letters)) {
                    val altSound = BanglaSound.of(BanglaText.key(alt))
                    if (altSound != sound) {
                        sounds.same(altSound).forEach { consider(it.key, it.word, it.rank, altDivide) }
                        sounds.starting(altSound, 15).forEach { consider(it.key, it.word, it.rank, SOUND_DIVIDE * 1.2) }
                    }
                }
            }
        }

        // Help for a mistyped letter: only words not already found by the exact prefix.
        // The closest word is a whole word one letter off ("আমী" → "আমি"): it counts more than a
        // longer word that only starts that way ("আমিও"), unless what is typed is a word itself.
        val exact = scores.keys.toHashSet()
        val typedIsWord = (list?.rank(prefixKey) ?: -1) >= 0 || (personalized && (user.entry(lang, prefixKey)?.count ?: 0) >= 2)
        for (variant in if (phonetic) emptySet() else TypoVariants.of(prefixKey, lang)) {
            // Not for a letter left out: "or" is no close match while "wor(ld)" is being typed.
            val wholeDivide = if (typedIsWord || variant.length < prefixKey.length) TYPO_DIVIDE else TYPO_WHOLE_DIVIDE
            list?.complete(variant, 8)?.forEach {
                if (it.key !in exact) consider(it.key, it.word, it.rank, if (it.key == variant) wholeDivide else TYPO_DIVIDE)
            }
            if (personalized) {
                for (e in user.wordsStartingWith(lang, variant, 8)) {
                    val k = BanglaText.key(e.word)
                    if (k !in exact) consider(k, e.word, list?.rank(k) ?: -1, if (k == variant) wholeDivide else TYPO_DIVIDE)
                }
            }
        }
        // A letter too many ("helloo"): only when what is typed starts hardly any word, or "he"
        // would be offered all the way through "hello".
        TypoVariants.withoutLast(prefixKey)?.takeIf { it !in exact && exact.size < 2 && !phonetic }?.let { k ->
            val word = list?.word(k) ?: user.entry(lang, k)?.word?.takeIf { personalized }
            if (word != null) consider(k, word, list?.rank(k) ?: -1, TYPO_DIVIDE)
        }

        // If the user typed "name@" or "name@gm", offer a quick "@gmail.com" completion after any saved matches.
        val atIdx = prefix.indexOf('@')
        if (atIdx > 0 && atIdx == prefix.lastIndexOf('@')) {
            val local = prefix.substring(0, atIdx)
            val dom = prefix.substring(atIdx + 1).lowercase()
            if (local.all { WordText.isEmailChar(it) && it != '@' } && "gmail.com".startsWith(dom) && dom != "gmail.com") {
                val candidate = "${local.lowercase()}@gmail.com"
                if (candidate !in scores && !user.isBlocked("en", candidate)) {
                    scores[candidate] = 500.0
                    shown[candidate] = candidate
                }
            }
        }

        return scores.entries
            .sortedByDescending { it.value }
            .take(MAX)
            .map { matchCase(prefix, list?.word(it.key) ?: shown[it.key] ?: it.key) }
    }

    /**
     * Called when a word is finished ([weight] 1) or a suggestion is picked ([weight] 2), only
     * where learning is allowed.
     */
    fun learn(word: String, previous: String?, weight: Int = 1) = user.learn(word, previous, weight)

    /** Long-press → Remove on a suggestion (spec D9). */
    fun remove(word: String) = user.block(word)

    // ---------------------------------------------------------------- scores (spec D7)

    private fun builtInWord(rank: Int): Double = 1_000_000.0 / (rank + 100)

    private fun userWord(e: UserDictionary.Entry): Double = 1_200.0 * min(e.count, 8) * fade(e.last)

    private fun builtInPair(position: Int): Double = 12_000.0 * (6 - position.coerceIn(0, 5)) / 6

    private fun userPair(e: UserDictionary.Entry): Double = 15_000.0 * min(e.count, 5) * fade(e.last)

    /** A word or pair not used for two months counts half. */
    private fun fade(last: Long): Double {
        val days = (System.currentTimeMillis() - last).coerceAtLeast(0L) / DAY_MS
        return 0.5.pow(days / 60.0)
    }

    /** "Hel" → "Hello", "HEL" → "HELLO"; Bangla has no case. */
    private fun matchCase(prefix: String, word: String): String = when {
        WordText.isEmailOrPhone(word) -> word
        prefix.length > 1 && prefix.all { !it.isLetter() || it.isUpperCase() } && prefix.any { it.isLetter() } -> word.uppercase()
        prefix[0].isUpperCase() -> word.replaceFirstChar { it.uppercaseChar() }
        else -> word
    }

    companion object {
        const val MAX = 18
        /** The most common Bangla words, enough to guess the next letter. */
        private const val TOUCH_BANGLA_WORDS = 30_000
        private const val LEXICON_WEIGHT = 500.0
        private const val TYPO_DIVIDE = 4.0
        private const val TYPO_WHOLE_DIVIDE = 1.5
        /** Phonetic typing: a word with the same sound, and one that starts with it. */
        private const val SAME_SOUND_DIVIDE = 0.25
        private const val SOUND_DIVIDE = 1.3
        private const val DAY_MS = 86_400_000.0
        private const val TAG = "NexBoardSuggest"
    }
}
