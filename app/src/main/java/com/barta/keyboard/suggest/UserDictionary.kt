package com.barta.keyboard.suggest

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.concurrent.Executors

/**
 * What Barta learns from the user's typing: word counts and word pairs (bigrams), per language.
 * Kept in memory for fast lookups and saved to a local SQLite database (never backed up; phase 6
 * may sync it). Only [learn] adds to it, and the service calls it only where learning is allowed.
 */
class UserDictionary private constructor(context: Context) {

    private val db = Helper(context.applicationContext)
    private val io = Executors.newSingleThreadExecutor()

    /** lang -> word -> count */
    private val words = HashMap<String, HashMap<String, Int>>()
    /** lang -> previous word -> next word -> count */
    private val pairs = HashMap<String, HashMap<String, HashMap<String, Int>>>()

    @Volatile
    var loaded = false
        private set

    init {
        io.execute { loadAll() }
    }

    @Synchronized
    fun wordsStartingWith(lang: String, prefix: String, limit: Int): List<Pair<String, Int>> {
        val map = words[lang] ?: return emptyList()
        val key = prefix.lowercase()
        return map.entries.asSequence()
            .filter { it.key.startsWith(key) }
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key to it.value }
            .toList()
    }

    @Synchronized
    fun count(lang: String, word: String): Int = words[lang]?.get(word.lowercase()) ?: 0

    @Synchronized
    fun next(lang: String, previous: String, limit: Int): List<Pair<String, Int>> {
        val map = pairs[lang]?.get(previous.lowercase()) ?: return emptyList()
        return map.entries.sortedByDescending { it.value }.take(limit).map { it.key to it.value }
    }

    @Synchronized
    fun pairCount(lang: String, previous: String, word: String): Int =
        pairs[lang]?.get(previous.lowercase())?.get(word.lowercase()) ?: 0

    /** Counts [word], and the pair [previous] → [word] when there is a previous word. */
    fun learn(word: String, previous: String?) {
        if (!WordText.learnable(word)) return
        val lang = WordText.lang(word)
        val w = word.lowercase()
        val p = previous?.takeIf { WordText.learnable(it) && WordText.lang(it) == lang }?.lowercase()
        synchronized(this) {
            words.getOrPut(lang) { HashMap() }.merge(w, 1, Int::plus)
            if (p != null) pairs.getOrPut(lang) { HashMap() }.getOrPut(p) { HashMap() }.merge(w, 1, Int::plus)
        }
        val now = System.currentTimeMillis()
        io.execute {
            val d = db.writableDatabase
            // Plain insert-or-ignore + update: Android 10 has no SQLite upsert.
            d.beginTransaction()
            try {
                d.execSQL("INSERT OR IGNORE INTO words(lang, word, count, last) VALUES(?, ?, 0, ?)", arrayOf<Any>(lang, w, now))
                d.execSQL("UPDATE words SET count = count + 1, last = ? WHERE lang = ? AND word = ?", arrayOf<Any>(now, lang, w))
                if (p != null) {
                    d.execSQL("INSERT OR IGNORE INTO pairs(lang, w1, w2, count, last) VALUES(?, ?, ?, 0, ?)", arrayOf<Any>(lang, p, w, now))
                    d.execSQL("UPDATE pairs SET count = count + 1, last = ? WHERE lang = ? AND w1 = ? AND w2 = ?", arrayOf<Any>(now, lang, p, w))
                }
                d.setTransactionSuccessful()
            } finally {
                d.endTransaction()
            }
        }
    }

    /** "Clear dictionary" in settings. */
    fun clear() {
        synchronized(this) {
            words.clear()
            pairs.clear()
        }
        io.execute {
            val d = db.writableDatabase
            d.delete("words", null, null)
            d.delete("pairs", null, null)
        }
    }

    /** Number of learned words, for the settings screen. */
    @Synchronized
    fun size(): Int = words.values.sumOf { it.size }

    private fun loadAll() {
        val d = db.readableDatabase
        val w = HashMap<String, HashMap<String, Int>>()
        val p = HashMap<String, HashMap<String, HashMap<String, Int>>>()
        d.rawQuery("SELECT lang, word, count FROM words", null).use { c ->
            while (c.moveToNext()) w.getOrPut(c.getString(0)) { HashMap() }[c.getString(1)] = c.getInt(2)
        }
        d.rawQuery("SELECT lang, w1, w2, count FROM pairs", null).use { c ->
            while (c.moveToNext()) {
                p.getOrPut(c.getString(0)) { HashMap() }.getOrPut(c.getString(1)) { HashMap() }[c.getString(2)] = c.getInt(3)
            }
        }
        synchronized(this) {
            // Merge with anything learned while loading.
            w.forEach { (lang, m) -> m.forEach { (k, v) -> words.getOrPut(lang) { HashMap() }.merge(k, v, Int::plus) } }
            p.forEach { (lang, m) ->
                m.forEach { (a, inner) -> inner.forEach { (b, v) -> pairs.getOrPut(lang) { HashMap() }.getOrPut(a) { HashMap() }.merge(b, v, Int::plus) } }
            }
            loaded = true
        }
    }

    private class Helper(context: Context) : SQLiteOpenHelper(context, "user_dictionary.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE words(lang TEXT NOT NULL, word TEXT NOT NULL, count INTEGER NOT NULL, last INTEGER NOT NULL, PRIMARY KEY(lang, word))")
            db.execSQL("CREATE TABLE pairs(lang TEXT NOT NULL, w1 TEXT NOT NULL, w2 TEXT NOT NULL, count INTEGER NOT NULL, last INTEGER NOT NULL, PRIMARY KEY(lang, w1, w2))")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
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
