package com.barta.keyboard.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.barta.keyboard.R
import com.barta.keyboard.settings.KeyboardSettings
import com.barta.keyboard.settings.PopupAnim
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

enum class ShiftState { OFF, ON, LOCKED }

/**
 * Draws the keys and turns touches into key events. Knows nothing about text editing: every
 * decision about what a key does is made by the [Listener] (the input method service).
 *
 * Touch model (like AOSP LatinIME):
 * - character keys commit on release; a second finger landing first commits the earlier key,
 *   so fast two-thumb typing keeps its order;
 * - sliding a finger onto another character key moves the press to that key;
 * - holding a key with long-press choices opens the popup; sliding picks a choice;
 * - delete fires on press and repeats while held;
 * - holding space opens the cursor mode, a horizontal swipe on space switches language.
 */
class KeyboardView(context: Context) : View(context) {

    interface Listener {
        /** Finger went down on a key: play vibration and sound. */
        fun onKeyPressFeedback(key: Key)

        /** A key was activated. [text] is the resolved text for CHAR, SPACE and TAB keys. */
        fun onKeyTap(key: Key, text: String)

        fun onShiftLongPress()
        /** A key with [Key.longAction] was held (English x / c / v). */
        fun onKeyLongAction(key: Key)
        /** A swipe to the left that started on ⌫: delete the whole field. */
        fun onDeleteSwipe()
        fun onSpaceSwipe(direction: Int)
        fun onSpaceCursorStart()
        fun onSpaceCursorMove(steps: Int)
        fun onSpaceCursorEnd()
    }

    class PlacedKey(val key: Key, val rect: RectF, val row: Int)

    var listener: Listener? = null
    var overlay: PopupOverlayView? = null

    var theme: KeyboardTheme = KeyboardTheme.navy(context)
        set(value) {
            field = value
            invalidate()
        }

    var settings: KeyboardSettings = KeyboardSettings.DEFAULT

    /** Height of a standard letter row, gaps included. */
    var rowHeightPx: Float = 54f * resources.displayMetrics.density
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    var shiftState: ShiftState = ShiftState.OFF
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var spaceBarName: String = ""
        set(value) {
            field = value
            invalidate()
        }

    /** Icon of the Enter key, chosen by the service from the field's action. */
    var enterIcon: KeyIcon = KeyIcon.ENTER
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val hGap = dp(6f)
    private val vGap = dp(6f)
    private val corner = dp(4f)
    private val spaceSwipeThreshold = dp(20f)
    private val deleteSwipeThreshold = dp(48f)

    /**
     * Name of the language a space-bar slide in [direction] (+1 right, -1 left) would switch to.
     * Set by the service; shown in the box that floats above the space bar while sliding.
     */
    var languageNameFor: ((direction: Int) -> String)? = null

    /** The space bar being slid (like Ridmik: the next language's name floats above it). */
    private var slideKey: PlacedKey? = null
    private var slideDx = 0f
    private val slidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private var layout: KeyboardLayout? = null
    private var layoutGeneration = 0
    private val placed = ArrayList<PlacedKey>()
    private val rowBands = ArrayList<FloatArray>()

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    // Like Ridmik: corner hints are bold, so they read clearly in grey next to the soft labels.
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.DEFAULT_BOLD
    }
    private val trianglePath = Path()
    private val icons = HashMap<KeyIcon, Drawable>()

    private var cursorModeActive = false

    // ---------------------------------------------------------------- layout

    fun setKeyboardLayout(newLayout: KeyboardLayout) {
        cancelAllPointers()
        layout = newLayout
        layoutGeneration++
        requestLayout()
        placeKeys()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val rowsHeight = layout?.rows?.sumOf { (it.heightFactor * rowHeightPx).toDouble() } ?: 0.0
        val h = paddingTop + paddingBottom + rowsHeight.toInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        placeKeys()
    }

    private fun placeKeys() {
        placed.clear()
        rowBands.clear()
        val current = layout ?: return
        val available = (width - paddingLeft - paddingRight).toFloat()
        if (available <= 0f) return
        var y = paddingTop.toFloat()
        current.rows.forEachIndexed { rowIndex, row ->
            val rh = row.heightFactor * rowHeightPx
            val units = row.keys.sumOf { it.width.toDouble() }.toFloat().coerceAtLeast(1f)
            val unit = available / units
            var x = paddingLeft.toFloat()
            for (key in row.keys) {
                val kw = key.width * unit
                if (!key.isSpacer) {
                    val rect = RectF(x + hGap / 2, y + vGap / 2, x + kw - hGap / 2, y + rh - vGap / 2)
                    placed += PlacedKey(key, rect, rowIndex)
                }
                x += kw
            }
            rowBands += floatArrayOf(y, y + rh)
            y += rh
        }
    }

    private fun findKey(x: Float, y: Float): PlacedKey? {
        if (rowBands.isEmpty()) return null
        var row = rowBands.indexOfFirst { y >= it[0] && y < it[1] }
        if (row < 0) row = if (y < rowBands.first()[0]) 0 else rowBands.lastIndex
        var best: PlacedKey? = null
        var bestDist = Float.MAX_VALUE
        for (pk in placed) {
            if (pk.row != row) continue
            val d = when {
                x < pk.rect.left -> pk.rect.left - x
                x > pk.rect.right -> x - pk.rect.right
                else -> 0f
            }
            if (d < bestDist) {
                bestDist = d
                best = pk
            }
        }
        return best
    }

    // ---------------------------------------------------------------- drawing

    private val shifted get() = shiftState != ShiftState.OFF

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(theme.background)
        // Quick style: a letter key under its preview keeps its normal colour; the preview is the feedback.
        val quick = settings.popupAnimStyle == PopupAnim.QUICK
        val pressedKeys = pointers.values.filter {
            it.mode != Mode.DONE && !(quick && it.mode == Mode.NORMAL && it.pk.key.code == KeyCode.CHAR && it.pk.key.displayLabel(shifted).isNotEmpty())
        }.map { it.pk.key }.toSet()
        for (pk in placed) {
            val key = pk.key
            val r = pk.rect
            val pressed = key in pressedKeys
            val deleteArmed = key.code == KeyCode.DELETE && pointers.values.any { it.deleteSwiped }
            keyPaint.color = when {
                deleteArmed -> theme.accent
                pressed -> theme.keyPressed
                else -> releaseFade(key)?.let { ColorUtils.blendARGB(theme.key, theme.keyPressed, it) } ?: theme.key
            }
            canvas.drawRoundRect(r, corner, corner, keyPaint)
            when {
                key.code == KeyCode.SPACE && key.label.isEmpty() -> drawSpace(canvas, r)
                key.icon != null -> drawIcon(canvas, key, r)
                else -> drawLabel(canvas, key, r)
            }
            val hint = key.hintFor(shifted)
            if (!settings.hideHints && hint != null) {
                hintPaint.color = theme.hint
                // Ridmik: bold hints on the English letter keys, regular ones elsewhere.
                val latinLetter = key.displayLabel(shifted).firstOrNull()?.let { it in 'a'..'z' || it in 'A'..'Z' } == true
                val hintScale = BanglaFont.apply(context, hintPaint, hint, if (latinLetter) Typeface.DEFAULT_BOLD else Typeface.DEFAULT)
                hintPaint.textSize = rowHeightPx * (if (latinLetter) 0.24f else 0.22f) * hintScale
                val fm = hintPaint.fontMetrics
                BanglaFont.drawText(canvas, drawableText(hint), r.right - dp(5f), r.top + dp(2f) - fm.ascent, hintPaint)
            }
        }
        drawSlideBox(canvas)
    }

    /**
     * Ridmik's language slide: while a finger slides on space, a box over the row above the space
     * bar shows the language it would switch to, in bold; the name follows the finger and is
     * clipped by the box. The space bar itself stays still.
     */
    /** Keys let go a moment ago (twice the popup animation setting): their pressed colour fades out instead of blinking off. */
    private val releasedAt = HashMap<Key, Long>()

    private fun releaseFade(key: Key): Float? {
        val at = releasedAt[key] ?: return null
        // Quick style: a released key goes back to its normal colour at once, like AOSP LatinIME.
        if (settings.popupAnimStyle == PopupAnim.QUICK) {
            releasedAt.remove(key)
            return null
        }
        val fadeMs = settings.popupAnimMs * 2f
        val f = if (fadeMs <= 0f) 0f else 1f - (android.os.SystemClock.uptimeMillis() - at) / fadeMs
        if (f <= 0f) {
            releasedAt.remove(key)
            return null
        }
        postInvalidateOnAnimation()
        return f
    }

    private fun drawSlideBox(canvas: Canvas) {
        val pk = slideKey ?: return
        val name = languageNameFor?.invoke(if (slideDx >= 0f) 1 else -1) ?: return
        val above = rowBands.getOrNull(pk.row - 1) ?: return
        val box = RectF(pk.rect.left, above[0] + vGap / 2, pk.rect.right, above[1] - vGap / 2)
        keyPaint.color = theme.background
        canvas.drawRoundRect(box, corner, corner, keyPaint)
        slidePaint.color = theme.label
        slidePaint.textSize = rowHeightPx * 0.38f * BanglaFont.apply(context, slidePaint, name, Typeface.DEFAULT_BOLD)
        val fm = slidePaint.fontMetrics
        canvas.save()
        canvas.clipRect(box)
        canvas.drawText(drawableText(name), box.centerX() + slideDx, box.centerY() - (fm.ascent + fm.descent) / 2f, slidePaint)
        canvas.restore()
    }

    private fun drawLabel(canvas: Canvas, key: Key, r: RectF) {
        val text = drawableText(key.displayLabel(shifted))
        if (text.isEmpty()) return
        labelPaint.color = theme.label
        val fontScale = BanglaFont.apply(context, labelPaint, text)
        labelPaint.textSize = fontScale * when (key.labelSize) {
            LabelSize.LARGE -> rowHeightPx * 0.40f
            LabelSize.MEDIUM -> min(rowHeightPx * 0.40f, r.height() * 0.80f)
            LabelSize.SMALL -> rowHeightPx * 0.28f
        }
        val maxW = r.width() * 0.85f
        val w = labelPaint.measureText(text)
        if (w > maxW && w > 0f) labelPaint.textSize *= maxW / w
        val fm = labelPaint.fontMetrics
        // Digits with a corner hint sit a little left, so the hint never touches them on narrow phones.
        val cx = if (key.labelSize == LabelSize.MEDIUM && key.hintFor(shifted) != null && !settings.hideHints) {
            r.centerX() - r.width() * 0.12f
        } else {
            r.centerX()
        }
        // Like Ridmik, letters sit a little below the middle, under the corner hint.
        val drop = if (key.code == KeyCode.CHAR && key.labelSize != LabelSize.SMALL) r.height() * 0.04f else 0f
        BanglaFont.drawText(canvas, text, cx, r.centerY() + drop - (fm.ascent + fm.descent) / 2f, labelPaint)
    }

    private fun drawSpace(canvas: Canvas, r: RectF) {
        val color = if (cursorModeActive) theme.accent else theme.hint
        labelPaint.color = color
        labelPaint.textSize = rowHeightPx * 0.32f * BanglaFont.apply(context, labelPaint, spaceBarName)
        val fm = labelPaint.fontMetrics
        val cy = r.centerY()
        if (!cursorModeActive) {
            canvas.drawText(drawableText(spaceBarName), r.centerX(), cy - (fm.ascent + fm.descent) / 2f, labelPaint)
        }
        // ◀ ▶ arrows: the space bar switches language by swiping, and moves the cursor when held.
        val half = labelPaint.measureText(spaceBarName) / 2f
        val offset = min(r.width() * 0.42f, max(r.width() * 0.31f, half + dp(18f)))
        val size = rowHeightPx * 0.12f
        keyPaint.color = color
        drawTriangle(canvas, r.centerX() - offset, cy, size, left = true)
        drawTriangle(canvas, r.centerX() + offset, cy, size, left = false)
    }

    private fun drawTriangle(canvas: Canvas, cx: Float, cy: Float, size: Float, left: Boolean) {
        trianglePath.reset()
        if (left) {
            trianglePath.moveTo(cx - size * 0.6f, cy)
            trianglePath.lineTo(cx + size * 0.6f, cy - size)
            trianglePath.lineTo(cx + size * 0.6f, cy + size)
        } else {
            trianglePath.moveTo(cx + size * 0.6f, cy)
            trianglePath.lineTo(cx - size * 0.6f, cy - size)
            trianglePath.lineTo(cx - size * 0.6f, cy + size)
        }
        trianglePath.close()
        canvas.drawPath(trianglePath, keyPaint)
    }

    private fun drawIcon(canvas: Canvas, key: Key, r: RectF) {
        val (icon, tint) = when (key.code) {
            KeyCode.SHIFT -> when (shiftState) {
                ShiftState.OFF -> KeyIcon.SHIFT to theme.icon
                ShiftState.ON -> KeyIcon.SHIFT to theme.accent
                ShiftState.LOCKED -> KeyIcon.CAPS to theme.accent
            }
            KeyCode.ENTER -> enterIcon to theme.label
            KeyCode.DELETE -> KeyIcon.DELETE to if (pointers.values.any { it.deleteSwiped }) theme.background else theme.icon
            else -> (key.icon ?: return) to theme.label
        }
        val d = iconDrawable(icon) ?: return
        val size = min(rowHeightPx * 0.46f, r.height() * 0.8f)
        val left = (r.centerX() - size / 2).toInt()
        val top = (r.centerY() - size / 2).toInt()
        d.setBounds(left, top, left + size.toInt(), top + size.toInt())
        d.setTint(tint)
        d.draw(canvas)
    }

    private fun iconDrawable(icon: KeyIcon): Drawable? =
        icons.getOrPut(icon) {
            val res = when (icon) {
                KeyIcon.SHIFT -> R.drawable.ic_key_shift
                KeyIcon.CAPS -> R.drawable.ic_key_caps
                KeyIcon.DELETE -> R.drawable.ic_key_delete
                KeyIcon.ENTER -> R.drawable.ic_key_enter
                KeyIcon.SEARCH -> R.drawable.ic_key_search
                KeyIcon.SEND -> R.drawable.ic_key_send
                KeyIcon.EMOJI -> R.drawable.ic_key_emoji
                KeyIcon.TAB -> R.drawable.ic_key_tab
            }
            ContextCompat.getDrawable(context, res)?.mutate() ?: return null
        }

    // ---------------------------------------------------------------- touch

    private enum class Mode { NORMAL, POPUP, CURSOR, DONE }

    private inner class Pointer(var pk: PlacedKey, val downX: Float, val downY: Float) {
        val downAt = android.os.SystemClock.uptimeMillis()
        var mode = Mode.NORMAL
        var lastX = downX
        var spaceSwiped = false
        var deleteSwiped = false
        var cursorAnchorX = 0f
        var choices: List<String> = emptyList()
        var cells: List<RectF> = emptyList()
        var selected = 0
        val longPress = Runnable { onLongPress(this) }
        val repeat = Runnable { onRepeat(this) }

        fun cancelCallbacks() {
            removeCallbacks(longPress)
            removeCallbacks(repeat)
        }
    }

    private val pointers = LinkedHashMap<Int, Pointer>()

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                handleDown(event.getPointerId(i), event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    handleMove(event.getPointerId(i), event.getX(i), event.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = event.actionIndex
                handleUp(event.getPointerId(i), event.getX(i))
            }
            MotionEvent.ACTION_CANCEL -> cancelAllPointers()
        }
        return true
    }

    private fun handleDown(id: Int, x: Float, y: Float) {
        // Rolling typing: a new finger commits the character keys still held by other fingers.
        val generation = layoutGeneration
        for (other in pointers.values.toList()) {
            if (other.mode == Mode.NORMAL && other.pk.key.code == KeyCode.CHAR) {
                other.cancelCallbacks()
                other.mode = Mode.DONE
                overlay?.hidePreview(other)
                commitTap(other)
            }
        }
        if (generation != layoutGeneration) return
        val pk = findKey(x, y) ?: return
        val p = Pointer(pk, x, y)
        pointers[id] = p
        val key = pk.key
        listener?.onKeyPressFeedback(key)
        when (key.code) {
            KeyCode.CHAR -> {
                showPreview(p, pk)
                if (hasLongPress(key)) postDelayed(p.longPress, settings.longPressMs.toLong())
            }
            KeyCode.SHIFT -> postDelayed(p.longPress, settings.longPressMs.toLong())
            KeyCode.DELETE -> {
                listener?.onKeyTap(key, "")
                postDelayed(p.repeat, REPEAT_START_MS)
            }
            KeyCode.SPACE -> postDelayed(p.longPress, settings.spaceCursorDelayMs.toLong())
            else -> Unit
        }
        invalidate()
    }

    private fun handleMove(id: Int, x: Float, y: Float) {
        val p = pointers[id] ?: return
        p.lastX = x
        when (p.mode) {
            Mode.NORMAL -> {
                val key = p.pk.key
                if (key.code == KeyCode.SPACE) {
                    val dx = x - p.downX
                    if (!p.spaceSwiped && abs(dx) > spaceSwipeThreshold && abs(dx) > abs(y - p.downY)) {
                        p.spaceSwiped = true
                        removeCallbacks(p.longPress)
                    }
                    // The next language's name floats above the space bar and follows the finger.
                    if (p.spaceSwiped) {
                        slideKey = p.pk
                        slideDx = dx
                        invalidate()
                    }
                } else if (key.code == KeyCode.DELETE) {
                    val dx = x - p.downX
                    val armed = -dx > deleteSwipeThreshold && abs(dx) > abs(y - p.downY)
                    if (armed && !p.deleteSwiped) {
                        p.deleteSwiped = true
                        removeCallbacks(p.repeat)
                        listener?.onKeyPressFeedback(key)
                        invalidate()
                    } else if (p.deleteSwiped && -dx < deleteSwipeThreshold / 2) {
                        p.deleteSwiped = false // slid back: cancelled
                        invalidate()
                    }
                } else if (key.code == KeyCode.CHAR) {
                    val nk = findKey(x, y) ?: return
                    if (nk !== p.pk && nk.key.code == KeyCode.CHAR && movedOffKey(p.pk, x, y)) {
                        p.pk = nk
                        removeCallbacks(p.longPress)
                        showPreview(p, nk)
                        if (hasLongPress(nk.key)) {
                            postDelayed(p.longPress, settings.longPressMs.toLong())
                        }
                        invalidate()
                    }
                }
            }
            Mode.POPUP -> {
                val first = p.cells.firstOrNull() ?: return
                val ox = overlayOffsetX()
                val index = floor((x + ox - first.left) / first.width()).toInt()
                p.selected = index.coerceIn(0, p.cells.lastIndex)
                overlay?.selectPopup(p.selected)
            }
            Mode.CURSOR -> {
                val step = dp(1500f / settings.spaceCursorSpeed.coerceAtLeast(10))
                val steps = ((x - p.cursorAnchorX) / step).toInt()
                if (steps != 0) {
                    p.cursorAnchorX += steps * step
                    listener?.onSpaceCursorMove(steps)
                }
            }
            Mode.DONE -> Unit
        }
    }

    private fun handleUp(id: Int, x: Float) {
        val p = pointers.remove(id) ?: return
        p.cancelCallbacks()
        val key = p.pk.key
        if (p.mode != Mode.DONE && settings.popupAnimStyle != PopupAnim.QUICK) {
            releasedAt[key] = android.os.SystemClock.uptimeMillis()
        }
        when (p.mode) {
            Mode.NORMAL -> when (key.code) {
                KeyCode.CHAR -> commitTap(p)
                KeyCode.SPACE -> {
                    slideKey = null
                    val dx = x - p.downX
                    when {
                        // Released away from the start (or a quick flick): switch language.
                        (p.spaceSwiped && abs(dx) > spaceSwipeThreshold) || isFlick(p, x) ->
                            listener?.onSpaceSwipe(if (dx > 0) 1 else -1)
                        // Slid back to the start: cancelled, nothing typed.
                        p.spaceSwiped -> Unit
                        else -> listener?.onKeyTap(key, " ")
                    }
                }
                KeyCode.TAB -> listener?.onKeyTap(key, key.output)
                KeyCode.DELETE -> if (p.deleteSwiped) listener?.onDeleteSwipe()
                KeyCode.SPACER -> Unit
                else -> listener?.onKeyTap(key, "")
            }
            Mode.POPUP -> {
                overlay?.hidePopup()
                p.choices.getOrNull(p.selected)?.let { listener?.onKeyTap(key, it) }
            }
            Mode.CURSOR -> {
                cursorModeActive = false
                listener?.onSpaceCursorEnd()
            }
            Mode.DONE -> Unit
        }
        overlay?.hidePreview(p, settings.popupDismissMs.toLong())
        invalidate()
    }

    private fun commitTap(p: Pointer) {
        val key = p.pk.key
        listener?.onKeyTap(key, key.outputText(shifted))
    }

    private fun onLongPress(p: Pointer) {
        if (p.mode != Mode.NORMAL) return
        val key = p.pk.key
        when (key.code) {
            KeyCode.CHAR -> if (key.longAction != 0) {
                p.mode = Mode.DONE
                overlay?.hidePreview(p, animate = false)
                listener?.onKeyPressFeedback(key)
                listener?.onKeyLongAction(key)
                invalidate()
            } else {
                openPopup(p)
            }
            KeyCode.SHIFT -> {
                p.mode = Mode.DONE
                listener?.onShiftLongPress()
            }
            KeyCode.SPACE -> {
                if (p.spaceSwiped) return
                slideKey = null
                p.mode = Mode.CURSOR
                p.cursorAnchorX = p.lastX
                cursorModeActive = true
                listener?.onSpaceCursorStart()
                invalidate()
            }
            else -> Unit
        }
    }

    /** A quick short flick on space also switches language, like Ridmik. */
    private fun isFlick(p: Pointer, x: Float): Boolean {
        val dx = abs(x - p.downX)
        val ms = (android.os.SystemClock.uptimeMillis() - p.downAt).coerceAtLeast(1L)
        return dx > dp(16f) && ms < 300L && dx / ms > dp(0.35f)
    }

    private fun hasLongPress(key: Key) = key.longAction != 0 || key.longPressChoices(shifted).isNotEmpty()

    private fun onRepeat(p: Pointer) {
        if (p.mode != Mode.NORMAL || p.pk.key.code != KeyCode.DELETE) return
        listener?.onKeyTap(p.pk.key, "")
        postDelayed(p.repeat, REPEAT_INTERVAL_MS)
    }

    private fun openPopup(p: Pointer) {
        val key = p.pk.key
        val choices = key.longPressChoices(shifted).map { key.choiceText(it, shifted) }
        if (choices.isEmpty()) return
        val ov = overlay ?: return
        p.mode = Mode.POPUP
        p.choices = choices
        p.selected = 0
        ov.hidePreview(p, animate = false) // the long-press popup replaces it at once

        val ox = overlayOffsetX()
        val oy = overlayOffsetY()
        val r = p.pk.rect
        val cellW = max(r.width() * 1.1f, dp(34f))
        val cellH = rowHeightPx * 0.95f
        val margin = dp(2f)
        val total = cellW * choices.size
        var left = r.centerX() + ox - cellW / 2
        if (left + total > ov.width - margin) left = ov.width - margin - total
        if (left < margin) left = margin
        val top = max(0f, r.top + oy - cellH - dp(4f))
        p.cells = choices.indices.map { i ->
            RectF(left + i * cellW, top, left + (i + 1) * cellW, top + cellH)
        }
        // Start on the cell under the finger (the corner hint when the popup is not shifted).
        val index = floor((p.lastX + ox - left) / cellW).toInt()
        p.selected = index.coerceIn(0, choices.lastIndex)
        ov.showPopup(p.cells, choices, p.selected)
        listener?.onKeyPressFeedback(key)
        invalidate()
    }

    /**
     * Sliding to a neighbour key counts only once the finger is [HYSTERESIS_DP] past the old key's
     * edge, so a finger resting on the border does not flip the preview back and forth
     * (AOSP LatinIME's key hysteresis distance, 8 dp).
     */
    private fun movedOffKey(old: PlacedKey, x: Float, y: Float): Boolean {
        val r = old.rect
        val dx = if (x < r.left) r.left - x else if (x > r.right) x - r.right else 0f
        val dy = if (y < r.top) r.top - y else if (y > r.bottom) y - r.bottom else 0f
        val h = dp(HYSTERESIS_DP)
        return dx * dx + dy * dy >= h * h
    }

    private fun showPreview(p: Pointer, pk: PlacedKey) {
        val ov = overlay ?: return
        val label = pk.key.displayLabel(shifted)
        if (label.isEmpty()) return
        val ox = overlayOffsetX()
        val oy = overlayOffsetY()
        val r = pk.rect
        if (settings.popupAnimStyle == PopupAnim.QUICK) {
            // Measured on Ridmik (same phone, screen recording): the preview is a tall box a shade
            // lighter than the key, 15 dp wider, from 1.14 key heights above the key down over
            // 80 % of the key, with the letter (82 % of the key height) centred in the part above
            // the key, so the finger never covers it.
            val qw = r.width() + dp(15f)
            val qLeft = (r.centerX() + ox - qw / 2).coerceIn(0f, max(0f, ov.width - qw))
            val keyTop = r.top + oy
            val qTop = max(0f, keyTop - r.height() * 1.14f)
            val qBottom = keyTop + r.height() * 0.8f
            ov.showPreview(p, pk.key, RectF(qLeft, qTop, qLeft + qw, qBottom), label, textBottom = keyTop, textSize = r.height() * 0.82f)
            return
        }
        val w = max(r.width() * 1.35f, dp(40f))
        val h = rowHeightPx * 1.05f
        var left = r.centerX() + ox - w / 2
        left = left.coerceIn(0f, max(0f, ov.width - w))
        val top = max(0f, r.top + oy - h - dp(4f))
        ov.showPreview(p, pk.key, RectF(left, top, left + w, top + h), label)
    }

    private val locSelf = IntArray(2)
    private val locOverlay = IntArray(2)

    private fun overlayOffsetX(): Float {
        val ov = overlay ?: return 0f
        getLocationInWindow(locSelf)
        ov.getLocationInWindow(locOverlay)
        return (locSelf[0] - locOverlay[0]).toFloat()
    }

    private fun overlayOffsetY(): Float {
        val ov = overlay ?: return 0f
        getLocationInWindow(locSelf)
        ov.getLocationInWindow(locOverlay)
        return (locSelf[1] - locOverlay[1]).toFloat()
    }

    /** Drops every finger without firing anything (layout change, keyboard hidden). */
    fun cancelAllPointers() {
        for (p in pointers.values) p.cancelCallbacks()
        val hadCursor = pointers.values.any { it.mode == Mode.CURSOR }
        pointers.clear()
        cursorModeActive = false
        slideKey = null
        overlay?.hideAll()
        if (hadCursor) listener?.onSpaceCursorEnd()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelAllPointers()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val REPEAT_START_MS = 400L
        private const val REPEAT_INTERVAL_MS = 50L
        private const val HYSTERESIS_DP = 8f
    }
}
