package com.barta.keyboard.suggest

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.TreeMap
import java.util.concurrent.Executors

/**
 * What Barta learns from the user's typing: word counts and word pairs (bigrams), per language,
 * each with the time it was last used. Kept in memory for fast lookups and saved to a local SQLite
 * database (never backed up; the sync phase may read it). Words removed from suggestions
 * (long-press → Remove, spec D9) are kept in a blocked list.
 *
 * Every word is stored in [BanglaText.normalize] form (English in lower case) and looked up by
 * [BanglaText.key]. Learned words sit in a sorted map per language, so a prefix search reads only
 * its own range (spec D6).
 */
class UserDictionary private constructor(context: Context) {

    /** A learned word or pair: the stored word, how often it was used, and when last (ms). */
    class Entry(val word: String, var count: Int, var last: Long)

    private val db = Helper(context.applicationContext)
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "BartaDictionary") }

    /** lang -> key -> entry */
    private val words = HashMap<String, TreeMap<String, Entry>>()
    /** lang -> previous key -> next key -> entry */
    private val pairs = HashMap<String, HashMap<String, HashMap<String, Entry>>>()
    /** lang -> blocked keys */
    private val blocked = HashMap<String, HashSet<String>>()

    @Volatile
    var loaded = false
        private set

    init {
        io.execute { loadAll() }
    }

    /** Learned words whose key starts with [prefixKey], at most [limit], most used first. */
    @Synchronized
    fun wordsStartingWith(lang: String, prefixKey: String, limit: Int): List<Entry> {
        val map = words[lang] ?: return emptyList()
        if (prefixKey.isEmpty()) return emptyList()
        return map.subMap(prefixKey, true, prefixKey + '\uFFFF', false).values
            .sortedByDescending { it.count }
            .take(limit)
            .map { Entry(it.word, it.count, it.last) }
    }

    @Synchronized
    fun entry(lang: String, key: String): Entry? = words[lang]?.get(key)?.let { Entry(it.word, it.count, it.last) }

    /** The user's next words after the word with key [previousKey], most used first. */
    @Synchronized
    fun next(lang: String, previousKey: String, limit: Int): List<Entry> {
        val map = pairs[lang]?.get(previousKey) ?: return emptyList()
        return map.values.sortedByDescending { it.count }.take(limit).map { Entry(it.word, it.count, it.last) }
    }

    @Synchronized
    fun pair(lang: String, previousKey: String, key: String): Entry? =
        pairs[lang]?.get(previousKey)?.get(key)?.let { Entry(it.word, it.count, it.last) }

    @Synchronized
    fun isBlocked(lang: String, key: String): Boolean = blocked[lang]?.contains(key) == true

    /**
     * Counts [word] ([weight] times: 1 when typed, 2 when a suggestion was picked, spec D7), and
     * the pair [previous] → [word] when there is a previous word.
     */
    fun learn(word: String, previous: String?, weight: Int = 1) {
        val item = prepare(word, previous) ?: return
        val now = System.currentTimeMillis()
        synchronized(this) { addInMemory(item, weight, now) }
        io.execute { write(listOf(item), weight, now) }
    }

    /**
     * Learns many words and pairs in one database transaction (Learn from a text file, spec D8).
     * Runs on the dictionary thread; [done] gets the number of words learned (on that thread).
     */
    fun learnBatch(items: List<Pair<String, String?>>, done: (Int) -> Unit) {
        io.execute {
            val prepared = items.mapNotNull { (w, p) -> prepare(w, p) }
            val now = System.currentTimeMillis()
            synchronized(this) { prepared.forEach { addInMemory(it, 1, now) } }
            write(prepared, 1, now)
            done(prepared.size)
        }
    }

    /**
     * Removes [word] from suggestions (spec D9): deletes the learned word and every learned pair
     * that ends in it, and blocks it, built-in words too.
     */
    fun block(word: String) {
        val norm = BanglaText.normalize(word)
        val lang = WordText.lang(norm)
        val key = BanglaText.key(norm)
        synchronized(this) {
            words[lang]?.remove(key)
            pairs[lang]?.values?.forEach { it.remove(key) }
            blocked.getOrPut(lang) { HashSet() }.add(key)
        }
        io.execute {
            val d = db.writableDatabase
            d.beginTransaction()
            try {
                d.execSQL("DELETE FROM words WHERE lang = ? AND word = ?", arrayOf<Any>(lang, stored(norm, lang)))
                d.execSQL("DELETE FROM pairs WHERE lang = ? AND w2 = ?", arrayOf<Any>(lang, stored(norm, lang)))
                d.execSQL("INSERT OR IGNORE INTO blocked(lang, word) VALUES(?, ?)", arrayOf<Any>(lang, key))
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
    }

    /** "Clear dictionary" in settings: learned words, pairs and the blocked list. */
    fun clear() {
        synchronized(this) {
            words.clear()
            pairs.clear()
            blocked.clear()
        }
        io.execute {
            val d = db.writableDatabase
            d.delete("words", null, null)
            d.delete("pairs", null, null)
            d.delete("blocked", null, null)
        }
    }

    /** Number of learned words, for the settings screen. */
    @Synchronized
    fun size(): Int = words.values.sumOf { it.size }

    // ---------------------------------------------------------------- inside

    private class Item(val lang: String, val word: String, val key: String, val prevWord: String?, val prevKey: String?)

    /** English is stored in lower case (as before v0.7); Bangla as typed, normalized. */
    private fun stored(norm: String, lang: String) = if (lang == "en") norm.lowercase() else norm

    private fun prepare(word: String, previous: String?): Item? {
        if (!WordText.learnable(word)) return null
        val norm = BanglaText.normalize(word)
        val lang = WordText.lang(norm)
        val p = previous?.takeIf { WordText.learnable(it) }?.let(BanglaText::normalize)?.takeIf { WordText.lang(it) == lang }
        return Item(lang, stored(norm, lang), BanglaText.key(norm), p?.let { stored(it, lang) }, p?.let(BanglaText::key))
    }

    private fun addInMemory(item: Item, weight: Int, now: Long) {
        val e = words.getOrPut(item.lang) { TreeMap() }.getOrPut(item.key) { Entry(item.word, 0, now) }
        e.count += weight
        e.last = now
        if (item.prevKey != null) {
            val pe = pairs.getOrPut(item.lang) { HashMap() }.getOrPut(item.prevKey) { HashMap() }.getOrPut(item.key) { Entry(item.word, 0, now) }
            pe.count += weight
            pe.last = now
        }
    }

    private fun write(items: List<Item>, weight: Int, now: Long) {
        if (items.isEmpty()) return
        val d = db.writableDatabase
        // Plain insert-or-ignore + update: Android 10 has no SQLite upsert.
        d.beginTransaction()
        try {
            for (it in items) {
                d.execSQL("INSERT OR IGNORE INTO words(lang, word, count, last) VALUES(?, ?, 0, ?)", arrayOf<Any>(it.lang, it.word, now))
                d.execSQL("UPDATE words SET count = count + ?, last = ? WHERE lang = ? AND word = ?", arrayOf<Any>(weight, now, it.lang, it.word))
                if (it.prevWord != null) {
                    d.execSQL("INSERT OR IGNORE INTO pairs(lang, w1, w2, count, last) VALUES(?, ?, ?, 0, ?)", arrayOf<Any>(it.lang, it.prevWord, it.word, now))
                    d.execSQL("UPDATE pairs SET count = count + ?, last = ? WHERE lang = ? AND w1 = ? AND w2 = ?", arrayOf<Any>(weight, now, it.lang, it.prevWord, it.word))
                }
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    private fun loadAll() {
        val d = db.readableDatabase
        val w = HashMap<String, TreeMap<String, Entry>>()
        val p = HashMap<String, HashMap<String, HashMap<String, Entry>>>()
        val b = HashMap<String, HashSet<String>>()
        // Rows written before v0.7 may not be normalized: same-key rows are added together here.
        d.rawQuery("SELECT lang, word, count, last FROM words", null).use { c ->
            while (c.moveToNext()) {
                val lang = c.getString(0)
                val word = BanglaText.normalize(c.getString(1))
                val e = w.getOrPut(lang) { TreeMap() }.getOrPut(BanglaText.key(word)) { Entry(word, 0, 0L) }
                e.count += c.getInt(2)
                e.last = maxOf(e.last, c.getLong(3))
            }
        }
        d.rawQuery("SELECT lang, w1, w2, count, last FROM pairs", null).use { c ->
            while (c.moveToNext()) {
                val lang = c.getString(0)
                val w2 = BanglaText.normalize(c.getString(2))
                val e = p.getOrPut(lang) { HashMap() }.getOrPut(BanglaText.key(c.getString(1))) { HashMap() }
                    .getOrPut(BanglaText.key(w2)) { Entry(w2, 0, 0L) }
                e.count += c.getInt(3)
                e.last = maxOf(e.last, c.getLong(4))
            }
        }
        d.rawQuery("SELECT lang, word FROM blocked", null).use { c ->
            while (c.moveToNext()) b.getOrPut(c.getString(0)) { HashSet() }.add(c.getString(1))
        }
        synchronized(this) {
            // Merge with anything learned while loading.
            w.forEach { (lang, m) ->
                val target = words.getOrPut(lang) { TreeMap() }
                m.forEach { (k, e) ->
                    val t = target[k]
                    if (t == null) target[k] = e else { t.count += e.count; t.last = maxOf(t.last, e.last) }
                }
            }
            p.forEach { (lang, m) ->
                m.forEach { (a, inner) ->
                    val target = pairs.getOrPut(lang) { HashMap() }.getOrPut(a) { HashMap() }
                    inner.forEach { (k, e) ->
                        val t = target[k]
                        if (t == null) target[k] = e else { t.count += e.count; t.last = maxOf(t.last, e.last) }
                    }
                }
            }
            b.forEach { (lang, set) -> blocked.getOrPut(lang) { HashSet() }.addAll(set) }
            loaded = true
        }
    }

    private class Helper(context: Context) : SQLiteOpenHelper(context, "user_dictionary.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE words(lang TEXT NOT NULL, word TEXT NOT NULL, count INTEGER NOT NULL, last INTEGER NOT NULL, PRIMARY KEY(lang, word))")
            db.execSQL("CREATE TABLE pairs(lang TEXT NOT NULL, w1 TEXT NOT NULL, w2 TEXT NOT NULL, count INTEGER NOT NULL, last INTEGER NOT NULL, PRIMARY KEY(lang, w1, w2))")
            createBlocked(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) createBlocked(db)
        }

        private fun createBlocked(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS blocked(lang TEXT NOT NULL, word TEXT NOT NULL, PRIMARY KEY(lang, word))")
        }
    }

    companion object {
        @Volatile
        private var instance: UserDictionary? = null

        fun get(context: Context): UserDictionary =
            instance ?: synchronized(this) {
                instance ?: UserDictionary(context).also { instance = it }
            }
    }
}
