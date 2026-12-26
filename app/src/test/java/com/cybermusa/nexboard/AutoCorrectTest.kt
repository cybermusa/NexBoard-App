package com.cybermusa.nexboard

import com.cybermusa.nexboard.suggest.AutoCorrect
import com.cybermusa.nexboard.suggest.TextShortcuts
import com.cybermusa.nexboard.suggest.WordList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** English autocorrect with the real word lists, and what a text shortcut may be. */
class AutoCorrectTest {

    private val english by lazy { WordList.read(File("src/main/assets/words_en.txt").inputStream()) }
    private val bangla by lazy { WordList.read(File("src/main/assets/words_bn.txt").inputStream()) }

    private fun fix(word: String, previous: String? = null, own: Boolean = false) =
        AutoCorrect.correct(word, previous, english, bangla, { own }, { false })

    private fun words(text: String) = text.trim().split(Regex("\\s+"))

    @Test
    fun putsSlipsRight() {
        val pairs = words(
            "teh=the Teh=The recieve=receive thier=their adress=address becuase=because plese=please " +
                "thnks=thanks mesage=message clinet=client acount=account wiht=with i=I dont=don't",
        ).map { it.substringBefore('=') to it.substringAfter('=') }
        assertEquals(pairs.map { it.second }, pairs.map { fix(it.first) })
    }

    @Test
    fun leavesBanglishAlone() {
        val changed = words(
            "ami tumi apni kemon valo bhalo korbo korsi hobe achi ache acho koto taka dhonnobad lagbe jabo " +
                "nai ektu amar tomar kaj dibo pabo bhai apu bolbo bujhsi parbo ekhon kivabe keno kintu " +
                "thik thikache accha lage hosse hoise gese janaben pathao nibo khub abar kisu tahole",
        ).mapNotNull { word -> fix(word)?.let { "$word->$it" } }
        assertEquals(emptyList<String>(), changed)
    }

    @Test
    fun leavesNamesAndOwnWordsAlone() {
        for (word in words("hello NASA iPhone Rahim bkash nagad wifi apk github")) assertNull(word, fix(word))
        assertNull(fix("Recieve", previous = "hello"))
        assertNull(fix("recieve", own = true))
        assertNull(fix("teh", previous = "korbo"))
        assertEquals("the", fix("teh", previous = "to"))
    }

    @Test
    fun aShortcutIsOneShortWord() {
        assertTrue(TextShortcuts.isValidKey("adr"))
        assertFalse(TextShortcuts.isValidKey("a"))
        assertFalse(TextShortcuts.isValidKey("my address"))
    }
}
