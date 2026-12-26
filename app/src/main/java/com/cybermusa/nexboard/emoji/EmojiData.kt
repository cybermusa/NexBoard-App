package com.cybermusa.nexboard.emoji

import android.content.Context
import android.graphics.Paint

class Emoji(val group: String, val text: String, val name: String, val skinTones: List<String>)

/**
 * Emoji list from `assets/emoji.txt` (generated from Unicode's emoji-test.txt, in CLDR order).
 * Emojis the phone's font cannot draw are left out, so newer emojis appear only on newer phones.
 */
object EmojiData {

    /** Tabs after search and recent, with the emoji used as the tab label. */
    val groups = listOf(
        "smileys" to "😀",
        "nature" to "🐻",
        "food" to "🍔",
        "activity" to "⚽",
        "travel" to "🚗",
        "objects" to "💡",
        "symbols" to "❤️",
        "flags" to "🏁",
    )

    @Volatile
    private var all: List<Emoji>? = null

    fun load(context: Context): List<Emoji> {
        all?.let { return it }
        synchronized(this) {
            all?.let { return it }
            val paint = Paint()
            val list = context.assets.open("emoji.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.filter { it.isNotEmpty() && !it.startsWith("#") }
                    .mapNotNull { line ->
                        val parts = line.split('|')
                        if (parts.size < 3) return@mapNotNull null
                        val text = parts[1]
                        if (!paint.hasGlyph(text)) return@mapNotNull null
                        val tones = parts.getOrNull(3).orEmpty().split(' ').filter { it.isNotEmpty() && paint.hasGlyph(it) }
                        Emoji(parts[0], text, parts[2], tones)
                    }
                    .toList()
            }
            all = list
            return list
        }
    }

    /**
     * Emojis for a category grid. Collapses the 29 repetitive Unicode 15.1 monochrome "family: ..."
     * silhouette variants into the long-press popup of the single main family emoji (👪), keeping
     * the grid clean and colorful like Gboard while preserving all variants on long-press and search.
     */
    fun inGroup(context: Context, group: String): List<Emoji> {
        val items = load(context).filter { it.group == group }
        if (group != "smileys") return items
        val familyVariants = items.filter { it.name.startsWith("family:") }.map { it.text }
        if (familyVariants.isEmpty()) return items
        return items.mapNotNull { e ->
            when {
                e.name.startsWith("family:") -> null
                e.name == "family" -> Emoji(e.group, e.text, e.name, (e.skinTones + familyVariants).distinct())
                else -> e
            }
        }
    }

    /** Smart ranked emoji search (supports English & Bangla keywords; returns recent/popular when blank). */
    fun search(context: Context, query: String): List<Emoji> {
        val allEmojis = load(context)
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            val recents = recent(context).mapNotNull { r -> allEmojis.firstOrNull { it.text == r } }
            if (recents.isNotEmpty()) return recents.take(30)
            val defaults = listOf("😀", "😂", "❤️", "🔥", "👍", "🙏", "😍", "😭", "🎉", "✨", "😊", "👌")
            return defaults.mapNotNull { d -> allEmojis.firstOrNull { it.text == d } }
        }
        val words = q.split(' ').filter { it.isNotBlank() }
        val scored = ArrayList<Pair<Int, Emoji>>()
        val seen = HashSet<String>()

        // Tier 0: exact curated match (English or Bangla keyword)
        CURATED[q]?.let { exact ->
            allEmojis.firstOrNull { it.text == exact }?.let {
                if (seen.add(it.text)) scored += 0 to it
            }
        }
        // Curated prefix matches (e.g. "valob" -> ❤️, "emerg" -> 🚨)
        if (q.length >= 2) {
            for ((k, v) in CURATED) {
                if (k.startsWith(q) && k != q) {
                    allEmojis.firstOrNull { it.text == v }?.let {
                        if (seen.add(it.text)) scored += 1 to it
                    }
                }
            }
        }

        for (e in allEmojis) {
            if (e.text in seen) continue
            val name = e.name.lowercase()
            if (!words.all { name.contains(it) }) continue
            val nameWords = name.split(' ', '-', ':')
            val tier = when {
                name == q -> 1
                words.size == 1 && (name.endsWith(" $q") || name.startsWith("$q ")) && !name.contains("with $q") && nameWords.size <= 3 -> 2
                words.all { w -> nameWords.any { it == w } } && !name.contains("with $q") -> 3
                words.all { w -> nameWords.any { it == w } } -> 4
                words.all { w -> nameWords.any { it.startsWith(w) } } -> 5
                else -> 6
            }
            seen.add(e.text)
            scored += tier to e
        }
        scored.sortBy { it.first }
        return scored.take(60).map { it.second }
    }

    // ------------------------------------------------------------ recent

    private const val PREFS = "barta_emoji"
    private const val RECENT = "recent"
    private const val MAX_RECENT = 36

    fun recent(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(RECENT, "")!!
            .split('\n')
            .filter { it.isNotEmpty() }

    fun addRecent(context: Context, emoji: String) {
        val list = (listOf(emoji) + recent(context).filter { it != emoji }).take(MAX_RECENT)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(RECENT, list.joinToString("\n")).apply()
    }

    /** The emoji (with variants) for a recent entry, when it is in the list. */
    fun find(context: Context, text: String): Emoji? = load(context).firstOrNull { it.text == text }

    // ------------------------------------------------------------ strip suggestions

    private val CURATED = mapOf(
        // Emotions & reactions (English + Bangla)
        "love" to "❤️", "heart" to "❤️", "valobasha" to "❤️", "bhalobasha" to "❤️", "ভালোবাসা" to "❤️", "ভালবাসা" to "❤️",
        "happy" to "😊", "smile" to "😊", "glad" to "😊", "khushi" to "😊", "খুশি" to "😊",
        "haha" to "😂", "hehe" to "😄", "lol" to "😂", "lmao" to "🤣", "laugh" to "😂", "funny" to "😂", "হাহা" to "😂", "হাসি" to "😂",
        "sad" to "😢", "cry" to "😭", "crying" to "😭", "kanna" to "😭", "কান্না" to "😭", "দুঃখ" to "😢", "মনখারাপ" to "😔",
        "angry" to "😠", "mad" to "😡", "rag" to "😠", "রাগ" to "😠",
        "sorry" to "🙏", "thanks" to "🙏", "thank" to "🙏", "please" to "🙏", "pray" to "🤲", "dhonnobad" to "🙏", "ধন্যবাদ" to "🙏", "দোয়া" to "🤲", "মাফ" to "🙏",
        "ok" to "👌", "okay" to "👌", "good" to "👍", "nice" to "👍", "great" to "👍", "awesome" to "🔥", "best" to "🏆", "ভালো" to "👍", "সুন্দর" to "✨",
        "cool" to "😎", "wow" to "😮", "omg" to "😱", "shock" to "😱", "think" to "🤔", "thinking" to "🤔",
        "kiss" to "😘", "hug" to "🤗", "wink" to "😉", "cute" to "🥰", "miss" to "🥺",
        "sleep" to "😴", "sleepy" to "😴", "tired" to "😫", "ghum" to "😴", "ঘুম" to "😴",
        "sick" to "🤒", "fever" to "🤒", "জ্বর" to "🤒", "অসুস্থ" to "🤒",
        "clap" to "👏", "congrats" to "🎉", "congratulations" to "🎉", "party" to "🎉", "অভিনন্দন" to "🎉",
        "yes" to "✅", "done" to "✅", "no" to "❌", "stop" to "🛑", "wait" to "⏳",
        "hi" to "👋", "hello" to "👋", "bye" to "👋", "goodbye" to "👋", "হ্যালো" to "👋",
        // Emergency, alerts, safety, health
        "emergency" to "🚨", "alert" to "🚨", "urgent" to "🚨", "police" to "🚓", "ambulance" to "🚑", "জরুরি" to "🚨",
        "warning" to "⚠️", "danger" to "⚠️", "fire" to "🔥", "আগুন" to "🔥",
        "hospital" to "🏥", "doctor" to "🩺", "medicine" to "💊", "ডাক্তার" to "🩺", "হাসপাতাল" to "🏥", "ওষুধ" to "💊",
        // Everyday objects, work, money, tech
        "phone" to "📱", "call" to "📞", "ফোন" to "📞", "কল" to "📞",
        "money" to "💰", "cash" to "💵", "taka" to "💰", "টাকা" to "💰", "pay" to "💳", "bank" to "🏦",
        "work" to "💼", "office" to "🏢", "meeting" to "📅", "কাজ" to "💼", "অফিস" to "🏢",
        "home" to "🏠", "house" to "🏠", "বাড়ি" to "🏠", "বাসা" to "🏠",
        "school" to "🏫", "college" to "🎓", "university" to "🎓", "study" to "📚", "book" to "📖", "বই" to "📖", "পড়া" to "📚",
        "time" to "⏰", "clock" to "⏰", "alarm" to "⏰", "সময়" to "⏰",
        "idea" to "💡", "music" to "🎵", "song" to "🎶", "গান" to "🎵",
        "photo" to "📸", "camera" to "📷", "video" to "🎬", "ছবি" to "📸", "ভিডিও" to "🎬",
        "gift" to "🎁", "present" to "🎁", "উপহার" to "🎁", "birthday" to "🎂", "cake" to "🎂", "জন্মদিন" to "🎂",
        "lock" to "🔒", "password" to "🔒", "key" to "🔑", "search" to "🔍", "link" to "🔗", "mail" to "📧", "email" to "📧",
        "star" to "⭐", "sparkle" to "✨", "magic" to "✨", "rocket" to "🚀", "fast" to "⚡", "power" to "⚡",
        // Food & drink
        "food" to "🍽️", "eat" to "🍽️", "hungry" to "😋", "খাবার" to "🍽️", "ক্ষুধা" to "😋",
        "tea" to "☕", "coffee" to "☕", "চা" to "☕", "কফি" to "☕",
        "water" to "💧", "পানি" to "💧", "জল" to "💧",
        "rice" to "🍚", "ভাত" to "🍚", "biryani" to "🍛", "বিরিয়ানি" to "🍛",
        "pizza" to "🍕", "burger" to "🍔", "mango" to "🥭", "আম" to "🥭", "apple" to "🍎", "banana" to "🍌", "fish" to "🐟", "মাছ" to "🐟",
        // Nature, weather, animals, travel, sports
        "sun" to "☀️", "morning" to "🌅", "সূর্য" to "☀️", "সকাল" to "🌅",
        "moon" to "🌙", "night" to "🌙", "চাঁদ" to "🌙", "রাত" to "🌙", "eid" to "🌙", "ঈদ" to "🌙",
        "rain" to "🌧️", "বৃষ্টি" to "🌧️", "cloud" to "☁️", "cold" to "🥶", "hot" to "🥵", "গরম" to "🥵", "শীত" to "🥶",
        "flower" to "🌸", "rose" to "🌹", "ফুল" to "🌸", "গোলাপ" to "🌹", "tree" to "🌳", "গাছ" to "🌳",
        "cat" to "🐱", "বিড়াল" to "🐱", "dog" to "🐶", "কুকুর" to "🐶", "bird" to "🐦", "পাখি" to "🐦", "tiger" to "🐯", "বাঘ" to "🐯",
        "car" to "🚗", "গাড়ি" to "🚗", "bus" to "🚌", "বাস" to "🚌", "train" to "🚆", "ট্রেন" to "🚆",
        "plane" to "✈️", "flight" to "✈️", "বিমান" to "✈️", "bike" to "🏍️", "বাইক" to "🏍️", "travel" to "✈️",
        "cricket" to "🏏", "ক্রিকেট" to "🏏", "football" to "⚽", "ফুটবল" to "⚽", "game" to "🎮", "win" to "🏆",
        "bangladesh" to "🇧🇩", "বাংলাদেশ" to "🇧🇩",
    )

    private val INDEX_STOP = setOf(
        "face", "with", "and", "the", "for", "from", "man", "woman", "person", "people",
        "sign", "button", "symbol", "mark", "light", "dark", "medium", "small", "large",
        "open", "closed", "right", "left", "up", "down", "top", "back", "front", "side",
        "red", "blue", "green", "yellow", "black", "white", "orange", "purple", "brown",
        "one", "two", "three", "hand", "hands", "eyes", "mouth", "head", "body", "flag",
        "pointing", "smiling", "grinning", "looking", "holding", "wearing", "skin", "tone",
    )

    @Volatile
    private var wordIndex: Map<String, String>? = null

    private fun index(context: Context): Map<String, String> {
        wordIndex?.let { return it }
        synchronized(this) {
            wordIndex?.let { return it }
            val map = HashMap<String, String>(2048)
            val emojis = load(context)
            // First pass: single-word exact emoji names take highest priority (e.g. "guitar" -> 🎸).
            for (e in emojis) {
                val n = e.name.trim().lowercase()
                if (' ' !in n && n.length >= 3 && n !in INDEX_STOP) {
                    map.putIfAbsent(n, e.text)
                }
            }
            // Second pass: distinctive words inside multi-word emoji names.
            for (e in emojis) {
                for (w in e.name.lowercase().split(' ', '-', ':')) {
                    if (w.length >= 4 && w !in INDEX_STOP) {
                        map.putIfAbsent(w, e.text)
                    }
                }
            }
            wordIndex = map
            return map
        }
    }

    /** Returns a matching emoji for the first candidate word that maps to one, or null. */
    fun suggest(context: Context, candidates: List<String>): String? {
        for (raw in candidates) {
            val w = raw.trim().lowercase()
            if (w.length < 2) continue
            CURATED[w]?.let { return it }
        }
        val idx = index(context)
        for (raw in candidates) {
            val w = raw.trim().lowercase()
            if (w.length < 3) continue
            idx[w]?.let { return it }
            if (w.endsWith("s") && w.length >= 4) {
                idx[w.dropLast(1)]?.let { return it }
            }
        }
        return null
    }

    /** True when [text] is an emoji suggestion rather than a normal word. */
    fun isEmoji(text: String): Boolean {
        if (text.isEmpty()) return false
        var hasNonAscii = false
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (Character.isLetterOrDigit(cp)) return false
            if (cp > 0x7F) hasNonAscii = true
            i += Character.charCount(cp)
        }
        return hasNonAscii
    }
}
