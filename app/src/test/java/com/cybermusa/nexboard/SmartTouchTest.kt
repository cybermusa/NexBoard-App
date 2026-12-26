package com.cybermusa.nexboard

import com.cybermusa.nexboard.suggest.BanglaLatin
import com.cybermusa.nexboard.suggest.LetterIndex
import com.cybermusa.nexboard.suggest.SmartTouch
import com.cybermusa.nexboard.suggest.WordList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Smart touch with the real word lists. */
class SmartTouchTest {

    private val english by lazy { WordList.read(File("src/main/assets/words_en.txt").inputStream()) }
    private val bangla by lazy { WordList.read(File("src/main/assets/words_bn.txt").inputStream()) }

    private val banglish by lazy {
        LetterIndex.of((0 until bangla.size).map { bangla.found(it) }.filter { it.rank < 30_000 }
            .flatMap { f -> BanglaLatin.spellings(f.word).map { it to 1_000_000.0 / (f.rank + 100) } })
    }
    private val words by lazy {
        LetterIndex.of((0 until english.size).map { english.found(it) }.map { it.key to 1_000_000.0 / (it.rank + 100) })
    }

    @Test
    fun spellsBanglaInEnglishLetters() {
        assertTrue("musa" in BanglaLatin.spellings("মুছা"))
        assertTrue("kortechi" in BanglaLatin.spellings("করতেছি"))
        assertTrue("kemon" in BanglaLatin.spellings("কেমন"))
        assertTrue("ami" in BanglaLatin.spellings("আমি"))
        assertEquals(emptyList<String>(), BanglaLatin.spellings("hello"))
    }

    @Test
    fun aNeighbourWinsOnlyWhenFarMoreLikely() {
        // "th" goes on with e, not w or r, far more often.
        assertEquals('e', SmartTouch.pick("th", 'w', listOf('e'), words::weight))
        // A likely letter stays.
        assertEquals('e', SmartTouch.pick("th", 'e', listOf('w', 'r'), words::weight))
        assertEquals('a', SmartTouch.pick("th", 'a', listOf('e'), words::weight))
        // Nothing typed yet: the key pressed.
        assertEquals('w', SmartTouch.pick("", 'w', listOf('e'), words::weight))
        // Banglish: "am" goes on with i, not u or o.
        assertEquals('i', SmartTouch.pick("am", 'u', listOf('i'), banglish::weight))
    }

    @Test
    fun bothLettersUnlikelyKeepsThePress() {
        assertEquals('q', SmartTouch.pick("zzzz", 'q', listOf('w'), words::weight))
    }

    @Test
    fun printsSomeChoices() {
        for ((prefix, hit, near) in listOf(Triple("mu", 'a', "s"), Triple("mu", 'd', "s"), Triple("mus", 's', "a"), Triple("kemo", 'm', "n"), Triple("kor", 'r', "t"))) {
            val w = { p: String -> banglish.weight(p) }
            println("PICK $prefix hit=$hit near=$near -> ${SmartTouch.pick(prefix, hit, near.toList(), w)}  ${w(prefix + hit).toInt()} vs ${w(prefix + near).toInt()}")
        }
    }
}
