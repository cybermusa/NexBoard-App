package com.cybermusa.nexboard.keyboard

import com.cybermusa.nexboard.language.InputLanguage
import com.cybermusa.nexboard.settings.KeyboardSettings

/**
 * The key grid of the Material theme, arranged like Google's keyboard: comma before emoji, the
 * digits on the top letter row (long press), and symbols and number pages with the keys where its
 * users expect them. The letters of each language stay where they are in the Default theme.
 *
 * Every page has the same height, with or without the number row.
 */
internal object MaterialLayout {

    /**
     * Row heights with the number row on, top to bottom: like Google's keyboard, five rows are each
     * a little lower and closer together than four (measured from a screenshot of Google's keyboard).
     */
    private val FIVE_ROWS = listOf(0.905f, 0.905f, 0.905f, 0.905f, 0.910f)
    private const val FIVE_ROWS_GAP = 8f
    private const val BANGLA_DIGITS = "১২৩৪৫৬৭৮৯০"
    private const val LATIN_DIGITS = "1234567890"

    fun build(
        language: InputLanguage,
        page: KeyboardPage,
        settings: KeyboardSettings,
        enterAsEmoji: Boolean,
        numpadBangla: Boolean,
    ): KeyboardLayout {
        val rows = mutableListOf<KeyRow>()
        val extraRow = settings.showNumberRow
        val enter = if (enterAsEmoji) {
            Key(KeyCode.EMOJI, icon = KeyIcon.EMOJI, width = 1.5f, function = true, round = true)
        } else {
            Key(KeyCode.ENTER, icon = KeyIcon.ENTER, width = 1.5f, round = true)
        }
        when (page) {
            KeyboardPage.ALPHA -> {
                if (extraRow) rows += numberRow(language)
                rows += letterRows(language, digitsOnTop = !extraRow)
                rows += KeyRow(
                    listOf(
                        pageKey(KeyCode.TO_SYMBOLS, language.symbolsKeyLabel),
                        fn(","),
                        Key(KeyCode.EMOJI, icon = KeyIcon.EMOJI),
                        Key(KeyCode.SPACE, width = 4f),
                        language.periodKey().with(function = true),
                        enter,
                    ),
                )
            }
            KeyboardPage.SYMBOLS -> {
                val currency = if (language.id == "en") {
                    sym("$", "৳", "€", "£", "¥", "₹", "¢")
                } else {
                    sym("৳", "$", "€", "£", "¥", "₹", "¢")
                }
                rows += numberRow(language)
                rows += KeyRow(
                    listOf(
                        sym("@"), sym("#"), currency, sym("_"), sym("&"),
                        sym("-", "–", "—", "·"), sym("+", "±"), sym("(", "<", "{", "["), sym(")", ">", "}", "]"), sym("/"),
                    ),
                )
                rows += KeyRow(
                    listOf(
                        Key(KeyCode.TO_SYMBOLS_2, label = "=\\<", width = 1.5f, labelSize = LabelSize.SMALL),
                        sym("*", "★", "†", "‡"), sym("\"", "“", "”", "«", "»"), sym("'", "‘", "’", "‹", "›"),
                        sym(":", "ঃ"), sym(";"), sym("!", "¡"), sym("?", "¿"),
                        Key(KeyCode.DELETE, icon = KeyIcon.DELETE, width = 1.5f),
                    ),
                )
                rows += symbolsBottomRow(language, fn(","), fn("."), enter)
                val factor = if (extraRow) 1.1325f else 1.0f
                return KeyboardLayout(page, rows.map { KeyRow(it.keys, factor) }, if (extraRow) FIVE_ROWS_GAP else null)
            }
            KeyboardPage.SYMBOLS_2 -> {
                rows += KeyRow(MORE_SYMBOLS)
                rows += KeyRow("£¢€¥^°={}\\".map { sym(it.toString()) })
                rows += KeyRow(
                    listOf(
                        Key(KeyCode.TO_SYMBOLS, label = language.symbolsKeyLabel, width = 1.5f, labelSize = LabelSize.SMALL),
                        sym("%", "‰"), sym("©"), sym("®"), sym("™"), sym("✓", "✗"), sym("["), sym("]"),
                        Key(KeyCode.DELETE, icon = KeyIcon.DELETE, width = 1.5f),
                    ),
                )
                rows += symbolsBottomRow(language, fn("<"), fn(">"), enter)
                val factor = if (extraRow) 1.1325f else 1.0f
                return KeyboardLayout(page, rows.map { KeyRow(it.keys, factor) }, if (extraRow) FIVE_ROWS_GAP else null)
            }
            KeyboardPage.NUMPAD -> {
                val factor = if (extraRow) 1.1325f else 1.0f
                val numpad = numpadRows(language, numpadBangla, enter).map { KeyRow(it.keys, factor) }
                return KeyboardLayout(page, numpad, 6.5f)
            }
        }
        if (!extraRow) return KeyboardLayout(page, rows)
        return KeyboardLayout(page, rows.mapIndexed { i, row -> KeyRow(row.keys, FIVE_ROWS[i]) }, FIVE_ROWS_GAP)
    }

    /** The digits, as large as the letters. */
    private fun numberRow(language: InputLanguage) = KeyRow(language.numberRow().map { it.with(labelSize = LabelSize.LARGE) })

    private fun sym(label: String, vararg popup: String) = Key(KeyCode.CHAR, label = label, popup = popup.toList())

    private fun fn(label: String, vararg popup: String, width: Float = 1f) =
        Key(KeyCode.CHAR, label = label, popup = popup.toList(), width = width, function = true)

    private fun pageKey(code: KeyCode, label: String) =
        Key(code, label = label, width = 1.5f, labelSize = LabelSize.SMALL, round = true)

    private val MORE_SYMBOLS = "~`|•√π÷×§∆".map { if (it == '§') sym("§", "¶") else sym(it.toString()) }

    private fun digits(bangla: Boolean) = (if (bangla) BANGLA_DIGITS else LATIN_DIGITS).map { it.toString() }

    /**
     * The letters. With [digitsOnTop], the first ten keys of the top row also have a digit: shown
     * and first on a long press in English; in Bangla the shift character keeps that place, and
     * the digit is the next choice.
     */
    private fun letterRows(language: InputLanguage, digitsOnTop: Boolean): List<KeyRow> =
        language.letterRows().mapIndexed { r, row ->
            KeyRow(
                row.keys.mapIndexed { i, key ->
                    val digit = if (digitsOnTop && r == 0) digits(!language.hasLetterCase).getOrNull(i) else null
                    when {
                        key.code != KeyCode.CHAR -> key
                        !language.hasLetterCase && !language.phonetic -> key.with(popup = key.popup + listOfNotNull(digit), keepHint = true)
                        digit != null -> key.with(hint = digit, shiftHint = digit, popup = listOfNotNull(key.hint) + key.popup, keepHint = true)
                        else -> key
                    }
                },
                row.heightFactor,
            )
        }

    private fun symbolsBottomRow(language: InputLanguage, left: Key, right: Key, enter: Key) =
        KeyRow(
            listOf(
                pageKey(KeyCode.TO_ALPHA, language.alphabetKeyLabel),
                left,
                Key(KeyCode.TO_NUMPAD, icon = KeyIcon.NUMPAD),
                Key(KeyCode.SPACE, width = 4f),
                right,
                enter,
            ),
        )

    /**
     *   +   1 2 3  %
     *   -   4 5 6  space
     *   *   7 8 9  ⌫
     *   ABC  ,  !?#  0  ১২৩  .  enter
     */
    private fun numpadRows(language: InputLanguage, bangla: Boolean, enter: Key): List<KeyRow> {
        val own = digits(bangla)
        val other = digits(!bangla)
        val wide = 7f / 3f
        fun digit(i: Int) = Key(KeyCode.CHAR, label = own[i], popup = listOf(other[i]), width = wide, labelSize = LabelSize.LARGE)
        return listOf(
            KeyRow(listOf(fn("+", "=", width = 1.5f), digit(0), digit(1), digit(2), fn("%", width = 1.5f))),
            KeyRow(listOf(fn("-", "(", ")", width = 1.5f), digit(3), digit(4), digit(5), Key(KeyCode.SPACE, label = "␣", width = 1.5f, labelSize = LabelSize.MEDIUM, function = true))),
            KeyRow(
                listOf(
                    Key(KeyCode.CHAR, label = "*", hint = "/", popup = listOf("#"), width = 1.5f, function = true, keepHint = true),
                    digit(6), digit(7), digit(8),
                    Key(KeyCode.DELETE, icon = KeyIcon.DELETE, width = 1.5f),
                ),
            ),
            KeyRow(
                listOf(
                    pageKey(KeyCode.TO_ALPHA, language.alphabetKeyLabel),
                    fn(","),
                    Key(KeyCode.TO_SYMBOLS, label = "!?#", width = wide - 1f, labelSize = LabelSize.SMALL),
                    digit(9),
                    Key(KeyCode.NUMPAD_DIGITS, label = if (bangla) "123" else "১২৩", width = wide - 1f, labelSize = LabelSize.SMALL),
                    fn("."),
                    enter,
                ),
            ),
        )
    }
}
