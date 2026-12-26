package com.cybermusa.nexboard.ime

import android.os.SystemClock
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/**
 * Undo / Redo for what the keyboard changes in the field.
 *
 * Before an edit, the whole field text is saved (one snapshot per word while typing, one per
 * paste, clipboard insert, Delete all and, later, per AI or voice insert). Undo puts the saved text
 * back, changing only the part that differs. Works in apps that share their text with the
 * keyboard (most do); in the others Undo does nothing.
 *
 * Reading the field can copy up to 50,000 characters, so for typing and deleting the snapshot is
 * taken while the keys are quiet ([prepare], 150 ms after the last edit) and used at the next
 * key if nothing changed since (spec B6). Paste, AI, voice and Delete all still read the field
 * live.
 */
class UndoHistory {

    enum class Kind { TYPING, DELETE, BIG }

    private class Snapshot(val text: String, val selStart: Int, val selEnd: Int)

    private val undo = ArrayDeque<Snapshot>()
    private val redo = ArrayDeque<Snapshot>()
    private var lastKind: Kind? = null
    private var lastAt = 0L
    private var lastWasSpace = false
    /** Counts edits and outside changes; a ready snapshot is good only for the count it was taken at. */
    private var edits = 0
    private var ready: Snapshot? = null
    private var readyAt = -1

    fun clear() {
        undo.clear()
        redo.clear()
        lastKind = null
        ready = null
    }

    /** Takes the snapshot for the next typing or delete group now, while the keys are quiet. */
    fun prepare(ic: InputConnection?) {
        ic ?: return
        ready = snapshot(ic)
        readyAt = edits
    }

    /** The text or cursor changed without NexBoard (a tap in the text, the app's own edit). */
    fun outsideChange() {
        edits++
    }

    /** Call before the keyboard changes the field. [isSpace]: the typed text is a space or newline. */
    fun beforeEdit(ic: InputConnection?, kind: Kind, isSpace: Boolean = false) {
        ic ?: return
        val now = SystemClock.uptimeMillis()
        val newGroup = kind == Kind.BIG ||
            kind != lastKind ||
            now - lastAt > GROUP_GAP_MS ||
            (kind == Kind.TYPING && lastWasSpace && !isSpace)
        lastKind = kind
        lastAt = now
        lastWasSpace = isSpace
        val fresh = ready?.takeIf { readyAt == edits && kind != Kind.BIG }
        edits++
        ready = null
        if (!newGroup) return
        val snap = fresh ?: snapshot(ic) ?: return
        if (undo.lastOrNull()?.text == snap.text) {
            redo.clear()
            return
        }
        undo.addLast(snap)
        while (undo.size > MAX_STEPS) undo.removeFirst()
        redo.clear()
    }

    /**
     * For a swipe on ⌫: the tap that started the swipe already deleted a character and saved a
     * snapshot. If that just happened, the delete-all joins it, so one Undo brings back everything.
     * Returns false when a new snapshot is needed.
     */
    fun joinRecentDelete(): Boolean {
        if (lastKind != Kind.DELETE || SystemClock.uptimeMillis() - lastAt > GROUP_GAP_MS) return false
        lastKind = Kind.BIG
        return true
    }

    fun undo(ic: InputConnection?): Boolean = step(ic, undo, redo)

    fun redo(ic: InputConnection?): Boolean = step(ic, redo, undo)

    private fun step(ic: InputConnection?, from: ArrayDeque<Snapshot>, to: ArrayDeque<Snapshot>): Boolean {
        ic ?: return false
        val current = snapshot(ic) ?: return false
        // Skip saved states equal to what is there now.
        while (from.isNotEmpty() && from.last().text == current.text) from.removeLast()
        val target = from.removeLastOrNull() ?: return false
        to.addLast(current)
        restore(ic, current.text, target)
        lastKind = null
        edits++
        ready = null
        return true
    }

    private fun restore(ic: InputConnection, current: String, target: Snapshot) {
        var prefix = 0
        val max = minOf(current.length, target.text.length)
        while (prefix < max && current[prefix] == target.text[prefix]) prefix++
        var suffix = 0
        while (suffix < max - prefix &&
            current[current.length - 1 - suffix] == target.text[target.text.length - 1 - suffix]
        ) suffix++
        // Do not split a surrogate pair.
        if (prefix > 0 && Character.isHighSurrogate(current[prefix - 1])) prefix--
        if (suffix > 0 && Character.isLowSurrogate(current[current.length - suffix])) suffix--
        ic.beginBatchEdit()
        ic.finishComposingText()
        ic.setSelection(prefix, current.length - suffix)
        ic.commitText(target.text.substring(prefix, target.text.length - suffix), 1)
        val len = target.text.length
        ic.setSelection(target.selStart.coerceIn(0, len), target.selEnd.coerceIn(0, len))
        ic.endBatchEdit()
    }

    /** The whole field text, or null when the app does not share it. */
    fun fieldText(ic: InputConnection): String? = snapshot(ic)?.text

    private fun snapshot(ic: InputConnection): Snapshot? {
        val request = ExtractedTextRequest().apply { hintMaxChars = MAX_CHARS }
        val et = ic.getExtractedText(request, 0) ?: return null
        val text = et.text?.toString() ?: return null
        if (et.startOffset != 0 || text.length >= MAX_CHARS) return null
        return Snapshot(text, et.selectionStart.coerceAtLeast(0), et.selectionEnd.coerceAtLeast(0))
    }

    companion object {
        private const val MAX_STEPS = 40
        private const val MAX_CHARS = 50_000
        private const val GROUP_GAP_MS = 1500L
    }
}
