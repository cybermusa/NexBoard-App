package com.cybermusa.nexboard.ime

import android.view.inputmethod.InputConnection

/**
 * Up to [SIZE] characters before the cursor, kept by the keyboard itself (spec B7), so typing does
 * not ask the app for its text on every key. NexBoard's own commits and deletes update it; a cursor
 * change NexBoard did not cause (a tap in the text, the app clearing the field, a selection) makes it
 * stale, and the next use reads the app once.
 *
 * Cursor reports from the app can lag behind fast typing, so the positions NexBoard has just passed
 * through still count as its own until the newest one is confirmed.
 */
class TextCache {

    private val buf = StringBuilder()
    private var valid = false
    /** The buffer starts at the start of the field (the app had fewer than [SIZE] characters). */
    private var atStart = false
    /** Where the cursor should be after NexBoard's own edits, or -1 when not known. */
    private var cursor = -1
    private val passed = IntArray(PASSED)
    private var passedCount = 0

    /** The text before the cursor (at most [SIZE] characters); reads the app only when stale. */
    fun before(ic: InputConnection): CharSequence? {
        if (valid) return buf
        val t = ic.getTextBeforeCursor(SIZE, 0) ?: return null
        buf.setLength(0)
        buf.append(t)
        atStart = t.length < SIZE
        valid = true
        return buf
    }

    val isValid: Boolean get() = valid

    /** NexBoard committed [text] at the cursor. */
    fun committed(text: CharSequence) {
        move(text.length)
        if (!valid) return
        buf.append(text)
        if (buf.length > SIZE * 2) {
            buf.delete(0, buf.length - SIZE)
            atStart = false
        }
    }

    /** NexBoard deleted [count] characters before the cursor. */
    fun deleted(count: Int) {
        move(-count)
        if (!valid) return
        if (count > buf.length) {
            valid = false
            return
        }
        buf.setLength(buf.length - count)
        // Too little left to judge words and sentence starts: read again next time.
        if (!atStart && buf.length < SIZE / 2) valid = false
    }

    /** NexBoard put [text] in place of the last [count] characters (the word being typed), as one edit. */
    fun replaced(count: Int, text: CharSequence) {
        move(text.length - count)
        if (!valid) return
        if (count > buf.length) {
            valid = false
            return
        }
        buf.setLength(buf.length - count)
        buf.append(text)
        if (!atStart && buf.length < SIZE / 2) valid = false
    }

    /** Any other edit (paste, AI, undo, cursor moves): read the app next time. */
    fun invalidate() {
        valid = false
        cursor = -1
        passedCount = 0
    }

    /**
     * A cursor report from the app. Returns true when it was NexBoard's own edit, false when the
     * text or cursor changed some other way (the cache is then stale).
     */
    fun onSelection(selStart: Int, selEnd: Int): Boolean {
        if (selStart == selEnd && cursor >= 0) {
            if (selStart == cursor) {
                passedCount = 0
                return true
            }
            for (i in 0 until passedCount) if (passed[i] == selStart) return true
        }
        valid = false
        cursor = if (selStart == selEnd) selStart else -1
        passedCount = 0
        return false
    }

    /** A new text box: nothing known yet. */
    fun reset(selStart: Int, selEnd: Int) {
        valid = false
        cursor = if (selStart >= 0 && selStart == selEnd) selStart else -1
        passedCount = 0
    }

    private fun move(by: Int) {
        if (cursor < 0) return
        if (passedCount == PASSED) {
            // Too many reports pending: stop guessing.
            invalidate()
            return
        }
        passed[passedCount++] = cursor
        cursor = (cursor + by).coerceAtLeast(0)
    }

    companion object {
        const val SIZE = 64
        private const val PASSED = 12
    }
}
