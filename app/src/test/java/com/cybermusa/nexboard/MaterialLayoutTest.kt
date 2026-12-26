package com.cybermusa.nexboard

import com.cybermusa.nexboard.keyboard.Key
import com.cybermusa.nexboard.keyboard.KeyCode
import com.cybermusa.nexboard.keyboard.KeyboardLayout
import com.cybermusa.nexboard.keyboard.KeyboardPage
import com.cybermusa.nexboard.keyboard.LayoutFactory
import com.cybermusa.nexboard.language.LanguageRegistry
import com.cybermusa.nexboard.settings.KeyboardSettings
import com.cybermusa.nexboard.settings.KeyboardStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The key grid of the Material theme against the Default one. */
class MaterialLayoutTest {

    private val default = KeyboardSettings(style = KeyboardStyle.DEFAULT)
    private val material = KeyboardSettings(style = KeyboardStyle.MATERIAL)

    private fun pages(settings: KeyboardSettings, languageId: String): List<KeyboardLayout> =
        KeyboardPage.entries.map { LayoutFactory.build(LanguageRegistry.byId(languageId), it, settings, enterAsEmoji = false) }

    private fun KeyboardLayout.keys(): List<Key> = rows.flatMap { it.keys }

    /** Everything a page can type: taps and long presses, with and without shift. */
    private fun typed(layouts: List<KeyboardLayout>): Set<String> =
        layouts.flatMap { it.keys() }.filter { it.code == KeyCode.CHAR }.flatMap { k ->
            listOf(false, true).flatMap { shift -> k.longPressChoices(shift) + k.outputText(shift) }
        }.toSet()

    @Test
    fun `everything the Default theme types can be typed`() {
        for (id in listOf("en", "bn_probhat")) {
            val missing = typed(pages(default, id)) - typed(pages(material, id))
            assertEquals("$id lost characters", emptySet<String>(), missing)
        }
    }

    @Test
    fun `every page has the same height, with and without the number row`() {
        for (id in listOf("en", "bn_probhat")) for (row in listOf(false, true)) {
            val heights = pages(material.copy(materialNumberRow = row), id).map { p -> p.rows.sumOf { it.heightFactor.toDouble() } }
            heights.forEach { assertEquals("$id, number row $row", heights.first(), it, 0.001) }
        }
    }

    @Test
    fun `letters stay where the Default theme has them`() {
        for (id in listOf("en", "bn_probhat")) {
            val old = pages(default, id).first().rows.drop(1).dropLast(1)
            val new = pages(material, id).first().rows.dropLast(1)
            assertEquals(old.size, new.size)
            old.zip(new).forEach { (a, b) ->
                assertEquals(a.keys.map { it.label to it.width }, b.keys.map { it.label to it.width })
            }
        }
    }

    @Test
    fun `digits sit on the top row, first on a long press in English`() {
        val top = pages(material, "en").first().rows.first().keys
        assertEquals("1234567890", top.joinToString("") { it.longPressChoices(false).first() })
        assertTrue(top.all { it.keepHint })
        val bangla = pages(material, "bn_probhat").first().rows.first().keys
        assertEquals("ধ", bangla.first().longPressChoices(false).first())
        "১২৩৪৫৬৭৮৯০".forEachIndexed { i, d -> assertTrue(d.toString() in bangla[i].longPressChoices(false)) }
        // With the number row on, the letters are as in the Default theme.
        val withRow = pages(material.copy(materialNumberRow = true), "en").first()
        assertEquals("1", withRow.rows[0].keys.first().label)
        assertEquals("৳", withRow.rows[1].keys.first().longPressChoices(false).first())
    }

    @Test
    fun `bottom row is page key, comma, emoji, space, full stop, enter`() {
        val bottom = pages(material, "en").first().rows.last().keys
        assertEquals(listOf(KeyCode.TO_SYMBOLS, KeyCode.CHAR, KeyCode.EMOJI, KeyCode.SPACE, KeyCode.CHAR, KeyCode.ENTER), bottom.map { it.code })
        assertEquals(",", bottom[1].label)
    }

    @Test
    fun `the Default theme keeps its keys`() {
        val alpha = pages(default, "en").first()
        assertEquals(5, alpha.rows.size)
        assertEquals(listOf(KeyCode.TO_SYMBOLS, KeyCode.EMOJI, KeyCode.CHAR, KeyCode.SPACE, KeyCode.CHAR, KeyCode.ENTER), alpha.rows.last().keys.map { it.code })
        assertTrue(alpha.keys().none { it.function || it.round || it.keepHint })
    }
}
