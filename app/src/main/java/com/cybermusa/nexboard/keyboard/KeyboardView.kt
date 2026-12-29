package com.cybermusa.nexboard.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.settings.KeyboardSettings
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ShiftState { OFF, ON, LOCKED }

/**
 * Draws the keys and turns touches into key events. Knows nothing about text editing: every
 * decision about what a key does is made by the [Listener] (the input method service).
 *
 * Touch model (like AOSP LatinIME):
 * - character keys commit on release; a second finger landing first commits the earlier key
 *   (space and shift too), so fast two-thumb typing keeps its order;
 * - the page keys (?123, ABC, =\<) switch on press, so a symbol tapped while the finger is still
 *   on ?123 is not lost; sliding from a page key onto a character types it and goes back;
 * - sliding a finger onto another character key moves the press to that key;
 * - holding a key with long-press choices opens the popup; sliding picks a choice;
 * - delete fires on press and repeats while held;
 * - Default theme: holding space still opens the cursor mode; sliding on space moves a carousel of
 *   language names (drawn by [PopupOverlayView]) and switches language on release;
 * - Material theme: sliding on space moves the cursor at once; holding it shows the languages.
 */
class KeyboardView(context: Context) : View(context) {

    interface Listener {
        /** Finger went down on a key: play vibration and sound. */
        fun onKeyPressFeedback(key: Key)

        /** Smart touch: the letter meant by a press near the edge of [hit], next to the [near] letters. */
        fun smartLetter(hit: Char, near: List<Char>): Char = hit

        /** A key was activated. [text] is the resolved text for CHAR, SPACE and TAB keys. */
        fun onKeyTap(key: Key, text: String)

        fun onShiftLongPress()
        /** A key with [Key.longAction] was held (English x / c / v). */
        fun onKeyLongAction(key: Key)
        /** A swipe to the left that started on ⌫: delete the whole field. */
        fun onDeleteSwipe()
        fun onSpaceSwipe(direction: Int)
        /** A language chosen from the popup of a held space bar: its place in [languageNames]. */
        fun onLanguagePicked(index: Int)
        fun onSpaceCursorStart()
        fun onSpaceCursorMove(steps: Int)
        fun onSpaceCursorEnd()
    }

    class PlacedKey(val key: Key, val rect: RectF, val row: Int) {
        // What onDraw draws for this key, worked out once per layout / shift / size (spec B5).
        internal var drawnFor = -1
        internal var text = ""
        internal var face: Typeface? = null
        internal var size = 0f
        internal var x = 0f
        internal var y = 0f
        internal var hint: String? = null
        internal var hintFace: Typeface? = null
        internal var hintSize = 0f
        internal var hintX = 0f
        internal var hintY = 0f
    }

    var listener: Listener? = null
    var overlay: PopupOverlayView? = null

    var theme: KeyboardTheme = KeyboardTheme.navy(context)
        set(value) {
            field = value
            applyShape()
            icons.clear()
            placeKeys()
            invalidate()
        }

    var settings: KeyboardSettings = KeyboardSettings.DEFAULT
        set(value) {
            if (field != value) {
                field = value
                drawVersion++
                invalidate()
            }
        }

    /** Bumped whenever a key's label or hint would look different; see [prepareDraw]. */
    private var drawVersion = 0

    /**
     * Debug aid ("Log taps" setting): each tap goes to [TapLog] (logcat and a file on the phone).
     * The service turns it off in password fields.
     */
    var logTaps: Boolean = false

    /** Height of a standard letter row, gaps included. */
    var rowHeightPx: Float = 54f * resources.displayMetrics.density
        set(value) {
            if (field != value) {
                field = value
                drawVersion++
                placeKeys()
                requestLayout()
                invalidate()
            }
        }

    var shiftState: ShiftState = ShiftState.OFF
        set(value) {
            if (field != value) {
                field = value
                drawVersion++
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

    /** The light on the upper edge of glass keys, made for keys of height [edgeFor]. */
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = resources.displayMetrics.density }
    private var edgeFor = 0f

    private var hGap = 0f
    private var corner = 0f

    private fun applyShape() {
        hGap = dp(theme.shape.hGap)
        corner = dp(theme.shape.corner)
        edgeFor = 0f
    }

    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val deleteSwipeThreshold = dp(48f)

    /**
     * Name of the language a space-bar slide in [direction] (+1 right, -1 left) would switch to.
     * Set by the service; shown in the slide box above the space bar.
     */
    var languageNameFor: ((direction: Int) -> String)? = null

    /** The languages offered when space is held (Material), and the one in use. */
    var languageNames: List<String> = emptyList()
    var languageIndex = 0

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

    init {
        applyShape()
    }

    // ---------------------------------------------------------------- layout

    fun setKeyboardLayout(newLayout: KeyboardLayout) {
        cancelAllPointers()
        layout = newLayout
        layoutGeneration++
        applySpace()
        requestLayout()
        placeKeys()
        invalidate()
    }

    /** Material: the first and the last key keep their distance from the edges, whatever the gap between the rows. */
    private fun applySpace() {
        val shape = theme.shape
        val gap = layout?.vGap ?: shape.vGap
        if (shape.topSpace == null || shape.bottomSpace == null) return
        setPadding(paddingLeft, dp(shape.topSpace - gap / 2).roundToInt(), paddingRight, dp(shape.bottomSpace - gap / 2).roundToInt())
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
        drawVersion++
        placed.clear()
        rowBands.clear()
        val current = layout ?: return
        val available = (width - paddingLeft - paddingRight).toFloat()
        if (available <= 0f) return
        val widthDp = available / density
        val effectiveHGap = when {
            widthDp < 340f -> (hGap * (widthDp / 340f)).coerceAtLeast(dp(2.5f))
            widthDp > 600f -> min(hGap * 1.25f, dp(8f))
            else -> hGap
        }
        val vGap = dp(current.vGap ?: theme.shape.vGap)
        var y = paddingTop.toFloat()
        current.rows.forEachIndexed { rowIndex, row ->
            val rh = row.heightFactor * rowHeightPx
            val units = row.keys.sumOf { it.width.toDouble() }.toFloat().coerceAtLeast(1f)
            val unit = available / units
            var x = paddingLeft.toFloat()
            for (key in row.keys) {
                val kw = key.width * unit
                if (!key.isSpacer) {
                    val gapX = min(effectiveHGap, kw * 0.20f)
                    val rect = RectF(x + gapX / 2, y + vGap / 2, x + kw - gapX / 2, y + rh - vGap / 2)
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

    /** The letter of a key that types one of a to z, or null. */
    private fun letterOf(pk: PlacedKey): Char? =
        pk.key.takeIf { it.code == KeyCode.CHAR }?.output?.singleOrNull()?.lowercaseChar()?.takeIf { it in 'a'..'z' }

    /**
     * Smart touch: the neighbouring key meant by a press at [x], [y] on [hit], or null to keep
     * [hit]. Only the outer quarter of a key is in doubt.
     */
    private fun smartKey(hit: PlacedKey, x: Float, y: Float): PlacedKey? {
        val pressed = letterOf(hit) ?: return null
        val r = hit.rect
        val edgeX = r.width() * TOUCH_EDGE
        val edgeY = r.height() * TOUCH_EDGE
        val near = ArrayList<PlacedKey>(2)
        if (x < r.left + edgeX) placed.lastOrNull { it.row == hit.row && it.rect.right <= r.left }?.let { near += it }
        if (x > r.right - edgeX) placed.firstOrNull { it.row == hit.row && it.rect.left >= r.right }?.let { near += it }
        val row = when {
            y < r.top + edgeY -> hit.row - 1
            y > r.bottom - edgeY -> hit.row + 1
            else -> -1
        }
        if (row in rowBands.indices) findKey(x, (rowBands[row][0] + rowBands[row][1]) / 2)?.let { near += it }
        val letters = near.mapNotNull(::letterOf)
        if (letters.isEmpty()) return null
        val meant = listener?.smartLetter(pressed, letters) ?: return null
        return if (meant == pressed) null else near.firstOrNull { letterOf(it) == meant }
    }

    // ---------------------------------------------------------------- drawing

    private val shifted get() = shiftState != ShiftState.OFF

    /** Keys drawn pressed this frame; reused, so onDraw allocates nothing. */
    private val pressedNow = ArrayList<Key>(10)

    override fun onDraw(canvas: Canvas) {
        if (theme.surface != 0) canvas.drawColor(theme.surface)
        val glassKeys = theme.keyEdge != 0
        // A letter key under its preview keeps its normal colour; the preview is the feedback.
        pressedNow.clear()
        var deleteArmed = false
        for (p in pointers.values) {
            if (drawnPressed(p)) pressedNow += p.pk.key
            if (p.deleteSwiped) deleteArmed = true
        }
        for (i in placed.indices) {
            val pk = placed[i]
            prepareDraw(pk)
            val key = pk.key
            val r = pk.rect
            keyPaint.color = when {
                deleteArmed && key.code == KeyCode.DELETE -> theme.accent
                pressedNow.contains(key) -> theme.keyPressed
                key.code == KeyCode.ENTER -> theme.enterKey
                isFunction(key) -> theme.functionKey
                glassKeys && isDigit(key) -> theme.digitKey
                else -> theme.key // a released key goes back at once, like AOSP LatinIME
            }
            val radius = when {
                key.round && theme.shape.roundEnds -> r.height() / 2f
                theme.material && layout?.page == KeyboardPage.NUMPAD -> dp(8f)
                else -> corner
            }
            canvas.drawRoundRect(r, radius, radius, keyPaint)
            if (glassKeys && key.code != KeyCode.ENTER) drawEdge(canvas, r, radius)
            when {
                key.code == KeyCode.SPACE && key.label.isEmpty() -> drawSpace(canvas, r)
                key.icon == KeyIcon.NUMPAD -> drawNumpadIcon(canvas, r)
                key.icon != null -> drawIcon(canvas, key, r, deleteArmed)
                pk.text.isNotEmpty() -> {
                    labelPaint.color = if (key.code == KeyCode.ENTER) theme.enterLabel else if (isFunction(key)) theme.functionLabel else theme.label
                    labelPaint.typeface = pk.face
                    labelPaint.textSize = pk.size
                    BanglaFont.drawText(canvas, pk.text, pk.x, pk.y, labelPaint)
                }
            }
            val hint = pk.hint
            if (hint != null) {
                hintPaint.color = theme.hint
                hintPaint.typeface = pk.hintFace
                hintPaint.textSize = pk.hintSize
                BanglaFont.drawText(canvas, hint, pk.hintX, pk.hintY, hintPaint)
            }
        }
    }

    /** Google Sans in the Material theme (medium for ?123 and the like), else the phone's font. */
    private fun latinFont(small: Boolean): Typeface = when {
        !theme.material -> Typeface.DEFAULT
        small -> KeyFonts.medium(context)
        else -> KeyFonts.regular(context)
    }

    private fun isFunction(key: Key) = key.function || key.code in FUNCTION_KEYS

    /** A key of the number row (not the large ones of the number pad). */
    private fun isDigit(key: Key): Boolean {
        val c = key.label.singleOrNull() ?: return false
        return (c in '0'..'9' || c in '\u09E6'..'\u09EF') && layout?.page != KeyboardPage.NUMPAD
    }

    private fun drawEdge(canvas: Canvas, r: RectF, radius: Float) {
        if (edgeFor != r.height()) {
            edgeFor = r.height()
            edgePaint.shader = GlassDrawable.keyEdge(theme.keyEdge, edgeFor)
        }
        val half = edgePaint.strokeWidth / 2f
        canvas.save()
        canvas.translate(r.left, r.top)
        canvas.drawRoundRect(half, half, r.width() - half, r.height() - half, radius, radius, edgePaint)
        canvas.restore()
    }

    /** Works out the label and hint text, font, size and place of [pk] once (spec B5). */
    private fun prepareDraw(pk: PlacedKey) {
        if (pk.drawnFor == drawVersion) return
        pk.drawnFor = drawVersion
        val key = pk.key
        val r = pk.rect
        val material = theme.material
        val hintShown = key.hintFor(shifted) != null && (key.keepHint || !settings.symbolHintsHidden)
        pk.text = ""
        if (!(key.code == KeyCode.SPACE && key.label.isEmpty()) && key.icon == null) {
            val text = drawableText(key.displayLabel(shifted))
            if (text.isNotEmpty()) {
                val small = key.labelSize == LabelSize.SMALL
                val fontScale = BanglaFont.apply(context, labelPaint, text, latinFont(small))
                val letters = settings.letterSize / 100f
                val isNumpad = layout?.page == KeyboardPage.NUMPAD
                val singleChar = text.singleOrNull()
                val isNumpadDigit = isNumpad && singleChar != null && (singleChar in '0'..'9' || singleChar in '\u09E6'..'\u09EF')
                val isNumpadOp = isNumpad && key.function && singleChar != null && singleChar in "+-*/%="
                var size = fontScale * when {
                    isNumpadDigit -> min(r.height() * (if (material) 0.66f else 0.58f) * letters, r.height() * 0.76f)
                    isNumpadOp -> min(r.height() * 0.48f * letters, r.height() * 0.60f)
                    key.labelSize == LabelSize.LARGE -> rowHeightPx * (if (!material) 0.40f else if (hintShown && BanglaFont.isBangla(text)) 0.42f else 0.456f) * letters
                    key.labelSize == LabelSize.MEDIUM -> min(rowHeightPx * 0.40f, r.height() * 0.80f) * letters
                    else -> rowHeightPx * (if (material) 0.317f else 0.28f)
                }
                if (!isNumpadDigit) size = min(size, r.height() * 0.76f)
                labelPaint.textSize = size
                val maxW = r.width() * 0.86f
                val w = labelPaint.measureText(text)
                if (w > maxW && w > 0f) size *= maxW / w
                labelPaint.textSize = size
                val fm = labelPaint.fontMetrics
                // Digits with a corner hint sit a little left, so the hint never touches them on narrow phones.
                val cx = if (key.labelSize == LabelSize.MEDIUM && hintShown) {
                    r.centerX() - r.width() * 0.12f
                } else {
                    r.centerX()
                }
                // Like Ridmik, letters sit a little below the middle, under the corner hint.
                // Material: a Bangla letter goes a little further down, away from its shift character.
                val drop = when {
                    key.code != KeyCode.CHAR || small -> 0f
                    // Larger letters go a little further down, so they stay clear of the hint.
                    !material -> r.height() * (0.04f + if (hintShown) max(0f, letters - 1f) * 0.15f else 0f)
                    hintShown && BanglaFont.isBangla(text) -> r.height() * 0.11f
                    else -> 0f
                }
                pk.text = text
                pk.face = labelPaint.typeface
                pk.size = size
                pk.x = cx
                pk.y = if (material) r.centerY() + drop + materialBaseline(key, text, fm) else r.centerY() + drop - (fm.ascent + fm.descent) / 2f
            }
        }
        val hint = key.hintFor(shifted)
        if (hintShown && hint != null) {
            // Ridmik: bold hints on the English letter keys, regular ones elsewhere.
            val latinLetter = key.displayLabel(shifted).firstOrNull()?.let { it in 'a'..'z' || it in 'A'..'Z' } == true
            val hintFont = if (material) KeyFonts.medium(context) else if (latinLetter) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val hintScale = BanglaFont.apply(context, hintPaint, hint, hintFont)
            hintPaint.textSize = rowHeightPx * (if (material && latinLetter) 0.19f else if (latinLetter) 0.24f else 0.22f) * hintScale
            val fm = hintPaint.fontMetrics
            pk.hint = drawableText(hint)
            pk.hintFace = hintPaint.typeface
            pk.hintSize = hintPaint.textSize
            pk.hintX = r.right - dp(if (material) 3f else 5f)
            pk.hintY = r.top + dp(2f) - fm.ascent
        } else {
            pk.hint = null
        }
    }

    /**
     * How far below the key's middle the text line is, as in Google's keyboard: small letters are
     * centred by the height of an x, capitals and digits by their own height, so a small letter
     * sits higher than it would on the capitals' line. Comma, full stop and ?123 are a little up.
     */
    private fun materialBaseline(key: Key, text: String, fm: Paint.FontMetrics): Float {
        val c = text.singleOrNull() ?: ' '
        val like = if (c in 'a'..'z') "x" else if (c in 'A'..'Z' || c in '0'..'9') "H" else null
        if (like != null) {
            labelPaint.getTextBounds(like, 0, 1, textBounds)
            return textBounds.height() / 2f
        }
        val up = if (key.labelSize == LabelSize.SMALL) 0.015f else if (c == ',' || c == '.') 0.025f else 0f
        return -(fm.ascent + fm.descent) / 2f - rowHeightPx * up
    }

    private val textBounds = Rect()

    /** The 12 / 34 of the key that opens the number pad. */
    private fun drawNumpadIcon(canvas: Canvas, r: RectF) {
        labelPaint.color = theme.label
        labelPaint.typeface = KeyFonts.medium(context)
        labelPaint.textSize = rowHeightPx * 0.24f
        labelPaint.letterSpacing = 0.12f
        val line = rowHeightPx * 0.225f
        val middle = r.centerY() - (labelPaint.ascent() + labelPaint.descent()) / 2f
        canvas.drawText("12", r.centerX(), middle - line / 2f, labelPaint)
        canvas.drawText("34", r.centerX(), middle + line / 2f, labelPaint)
        labelPaint.letterSpacing = 0f
    }

    private fun drawSpace(canvas: Canvas, r: RectF) {
        val color = if (cursorModeActive) theme.accent else theme.hint
        labelPaint.color = color
        val label = drawableText(spaceBarName)
        var spaceSize = min(
            rowHeightPx * (if (theme.material) 0.286f else 0.32f),
            r.height() * 0.56f,
        ) * BanglaFont.apply(context, labelPaint, spaceBarName, latinFont(small = false))
        labelPaint.textSize = spaceSize
        val maxSpaceW = r.width() * 0.78f
        val sw = labelPaint.measureText(label)
        if (sw > maxSpaceW && sw > 0f) {
            spaceSize *= maxSpaceW / sw
            labelPaint.textSize = spaceSize
        }
        val fm = labelPaint.fontMetrics
        val cy = r.centerY()
        if (!cursorModeActive) {
            canvas.drawText(label, r.centerX(), cy - (fm.ascent + fm.descent) / 2f, labelPaint)
        }
        // Material shows the arrows only while the cursor moves.
        if (theme.material && !cursorModeActive) return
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

    private fun drawIcon(canvas: Canvas, key: Key, r: RectF, deleteArmed: Boolean) {
        val icon = when (key.code) {
            KeyCode.SHIFT -> when (shiftState) {
                ShiftState.LOCKED -> KeyIcon.CAPS
                ShiftState.ON -> KeyIcon.SHIFT_ON
                ShiftState.OFF -> KeyIcon.SHIFT
            }
            KeyCode.ENTER -> enterIcon
            KeyCode.DELETE -> KeyIcon.DELETE
            else -> key.icon ?: return
        }
        val tint = if (theme.material) {
            if (deleteArmed && key.code == KeyCode.DELETE) theme.background else if (key.code == KeyCode.ENTER) theme.enterLabel else if (isFunction(key)) theme.functionLabel else theme.label
        } else when (key.code) {
            KeyCode.SHIFT -> if (shiftState == ShiftState.OFF) theme.icon else theme.accent
            KeyCode.DELETE -> if (deleteArmed) theme.background else theme.icon
            else -> theme.label
        }
        val d = iconDrawable(icon) ?: return
        val size = min(rowHeightPx * (if (theme.material) materialIconSize(icon) else 0.46f), r.height() * 0.85f)
        val left = (r.centerX() - size / 2).toInt()
        val top = (r.centerY() - size / 2).toInt()
        d.setBounds(left, top, left + size.toInt(), top + size.toInt())
        d.setTint(tint)
        d.draw(canvas)
    }

    /** Icon sizes compared with the row height, so each looks as large as in Google's keyboard. */
    private fun materialIconSize(icon: KeyIcon): Float = when (icon) {
        KeyIcon.DELETE, KeyIcon.SHIFT, KeyIcon.SHIFT_ON, KeyIcon.CAPS -> 0.61f
        KeyIcon.ENTER -> 0.58f
        KeyIcon.EMOJI -> 0.49f
        else -> 0.49f
    }

    private fun iconDrawable(icon: KeyIcon): Drawable? =
        icons.getOrPut(icon) {
            val material = theme.material
            val res = when (icon) {
                KeyIcon.SHIFT -> if (material) R.drawable.ic_m_shift else R.drawable.ic_key_shift
                KeyIcon.SHIFT_ON -> if (material) R.drawable.ic_m_shift_on else R.drawable.ic_key_shift
                KeyIcon.CAPS -> if (material) R.drawable.ic_m_caps else R.drawable.ic_key_caps
                KeyIcon.DELETE -> if (material) R.drawable.ic_m_delete else R.drawable.ic_key_delete
                KeyIcon.ENTER -> if (material) R.drawable.ic_m_enter else R.drawable.ic_key_enter
                KeyIcon.SEARCH -> R.drawable.ic_key_search
                KeyIcon.SEND -> R.drawable.ic_key_send
                KeyIcon.EMOJI -> if (material) R.drawable.ic_m_emoji else R.drawable.ic_key_emoji
                KeyIcon.TAB -> R.drawable.ic_key_tab
                KeyIcon.NUMPAD -> return null // drawn as text, see drawNumpadIcon
            }
            ContextCompat.getDrawable(context, res)?.mutate() ?: return null
        }

    // ---------------------------------------------------------------- touch

    /** PAGE: the finger is still on a page key (?123, ABC, =\<) that has already switched the page. */
    private enum class Mode { NORMAL, PAGE, POPUP, CURSOR, DONE }

    private inner class Pointer(var pk: PlacedKey, val downX: Float, val downY: Float) {
        val downAt = SystemClock.uptimeMillis()
        /** The key first hit; [pk] changes when the finger slides to another key. */
        val downKey = pk
        var mode = Mode.NORMAL
        /** Smart touch gave this press to a neighbour: a still finger stays on it. */
        var adjusted = false
        var lastX = downX
        var lastY = downY
        var spaceSwiped = false
        var deleteSwiped = false
        var cursorAnchorX = 0f
        var cursorMoved = false
        var choices: List<String> = emptyList()
        var cells: List<RectF> = emptyList()
        var selected = 0
        /** Where the finger was when the languages opened: the choice changes only once it moves. */
        var popupAnchorX = Float.NaN
        /** Slid from a page key onto a character: the page key's page to go back to after typing it. */
        var returnTo: Key? = null
        var pageReturns = true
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
        if (!pageJustChanged()) bottomOnScreen = event.rawY - event.y + height
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                handleDown(event.getPointerId(i), event.getX(i), touchY(event, i))
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    handleMove(event.getPointerId(i), event.getX(i), touchY(event, i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = event.actionIndex
                handleUp(event.getPointerId(i), event.getX(i), touchY(event, i))
            }
            MotionEvent.ACTION_CANCEL -> cancelAllPointers()
        }
        return true
    }

    /** Where the bottom of the keys is on the screen; it stays there when a page has another height. */
    private var bottomOnScreen = 0f
    private var pageChangedAt = 0L

    private fun pageJustChanged() = SystemClock.uptimeMillis() - pageChangedAt < PAGE_SETTLE_MS

    /**
     * The touch's y on the keys as they are placed now. With the number row off, the symbols page
     * is one row taller than the letters: the keys are placed at once, but the window grows some
     * frames later, and until then touches are still measured from the old top. So just after a
     * page change y is worked out from the screen position and the bottom edge, which do not move.
     */
    private fun touchY(event: MotionEvent, index: Int): Float {
        val bottom = rowBands.lastOrNull()?.get(1)
        if (bottom == null || !pageJustChanged()) return event.getY(index)
        return event.getRawY(index) - bottomOnScreen + bottom + paddingBottom
    }

    private fun changePage(key: Key) {
        pageChangedAt = SystemClock.uptimeMillis()
        listener?.onKeyTap(key, "")
    }

    private fun handleDown(id: Int, x: Float, y: Float) {
        // Rolling typing: a new finger commits the character, space and shift keys still held by
        // other fingers, so their order stays right and a capital is not lost.
        val generation = layoutGeneration
        for (other in pointers.values.toList()) {
            if (other.mode != Mode.NORMAL) continue
            val code = other.pk.key.code
            val rolls = code == KeyCode.CHAR || code == KeyCode.SHIFT || (code == KeyCode.SPACE && !other.spaceSwiped)
            if (!rolls) continue
            other.cancelCallbacks()
            other.mode = Mode.DONE
            overlay?.hidePreview(other)
            logTap(other, "roll", other.lastX, other.lastY)
            when (code) {
                KeyCode.CHAR -> commitTap(other)
                KeyCode.SPACE -> listener?.onKeyTap(other.pk.key, " ")
                else -> listener?.onKeyTap(other.pk.key, "")
            }
            if (code != KeyCode.CHAR || !settings.keyPopup) invalidate()
        }
        if (generation != layoutGeneration) return
        val hit = findKey(x, y) ?: return
        val meant = smartKey(hit, x, y)
        val pk = meant ?: hit
        val p = Pointer(pk, x, y)
        p.adjusted = meant != null
        pointers[id] = p
        val key = pk.key
        // The preview first, then vibration and sound (spec B3): the preview's first frame matters most.
        if (key.code == KeyCode.CHAR) showPreview(p, pk)
        listener?.onKeyPressFeedback(key)
        when (key.code) {
            KeyCode.CHAR -> {
                if (hasLongPress(key)) postDelayed(p.longPress, settings.longPressMs.toLong())
            }
            KeyCode.SHIFT -> postDelayed(p.longPress, settings.longPressMs.toLong())
            KeyCode.DELETE -> {
                listener?.onKeyTap(key, "")
                postDelayed(p.repeat, REPEAT_START_MS)
            }
            KeyCode.SPACE -> postDelayed(
                p.longPress,
                if (theme.material) max(settings.longPressMs.toLong(), LANGUAGE_HOLD_MS) else settings.spaceCursorDelayMs.toLong(),
            )
            KeyCode.TO_SYMBOLS, KeyCode.TO_SYMBOLS_2, KeyCode.TO_ALPHA -> {
                pressPageKey(id, p)
                return
            }
            else -> Unit
        }
        // A letter key under its preview looks the same pressed or not, so only other keys need a redraw (spec B4).
        if (drawnPressed(p)) invalidate()
    }

    /**
     * A page key switches at once, on press (like AOSP LatinIME). Before v0.7.3 it switched on
     * release, so with fast typing a "?" tapped before the finger had left ?123 hit the old page
     * and was dropped by the switch. The new layout drops all pointers; this finger is kept, on the
     * key now at its place, so it can slide on to a character.
     */
    private fun pressPageKey(id: Int, p: Pointer) {
        val key = p.pk.key
        // Counted from the bottom: with the number row off, the symbols page is one row taller.
        val rowFromBottom = rowBands.size - p.pk.row
        p.pageReturns = layout?.page != KeyboardPage.NUMPAD
        logTap(p, "press", p.downX, p.downY)
        p.mode = Mode.PAGE
        changePage(key)
        val row = rowBands.size - rowFromBottom
        p.pk = placed.firstOrNull { it.row == row && it.key.code in PAGE_KEYS } ?: return
        pointers[id] = p
        invalidate()
    }

    /** True when the key under [p] is drawn in its pressed colour: a letter key only when it shows no preview. */
    private fun drawnPressed(p: Pointer): Boolean =
        p.mode != Mode.DONE &&
            !(settings.keyPopup && p.mode == Mode.NORMAL && p.pk.key.code == KeyCode.CHAR && p.pk.key.displayLabel(shifted).isNotEmpty())

    private fun handleMove(id: Int, x: Float, y: Float) {
        val p = pointers[id] ?: return
        p.lastX = x
        p.lastY = y
        when (p.mode) {
            Mode.NORMAL -> {
                val key = p.pk.key
                if (key.code == KeyCode.SPACE) {
                    val dx = x - p.downX
                    val dy = y - p.downY
                    // Moving past the touch slop, any way, ends the wait for the cursor mode
                    // (it needs a still finger), so a slide never turns into a cursor move.
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) removeCallbacks(p.longPress)
                    // The slide box shows only for a real sideways slide (spec C3), so a thumb
                    // drifting a few dp on a fast tap shows nothing.
                    val slides = abs(dx) >= dp(SPACE_SLIDE_START_DP) && abs(dx) >= abs(dy)
                    if (slides && theme.material) {
                        startCursor(p, x)
                    } else if (slides && !p.spaceSwiped) {
                        p.spaceSwiped = true
                        startSlide(p.pk)
                    }
                    if (p.spaceSwiped) overlay?.moveSlide(dx)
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
                    if (p.adjusted) {
                        if (abs(x - p.downX) <= touchSlop && abs(y - p.downY) <= touchSlop) return
                        p.adjusted = false
                    }
                    val nk = findKey(x, y) ?: return
                    if (nk !== p.pk && nk.key.code == KeyCode.CHAR && movedOffKey(p.pk, x, y)) {
                        val wasPressed = drawnPressed(p)
                        p.pk = nk
                        removeCallbacks(p.longPress)
                        showPreview(p, nk)
                        if (hasLongPress(nk.key)) {
                            postDelayed(p.longPress, settings.longPressMs.toLong())
                        }
                        if (wasPressed || drawnPressed(p)) invalidate()
                    }
                }
            }
            Mode.PAGE -> {
                val nk = findKey(x, y) ?: return
                if (nk.key.code == KeyCode.CHAR && movedOffKey(p.pk, x, y, PAGE_SLIDE_DP)) {
                    if (p.pageReturns) p.returnTo = p.pk.key
                    p.mode = Mode.NORMAL
                    p.pk = nk
                    showPreview(p, nk)
                    if (hasLongPress(nk.key)) postDelayed(p.longPress, settings.longPressMs.toLong())
                    invalidate()
                }
            }
            Mode.POPUP -> {
                val first = p.cells.firstOrNull() ?: return
                if (abs(x - p.popupAnchorX) < touchSlop) return
                p.popupAnchorX = Float.NaN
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
                    p.cursorMoved = true
                    listener?.onSpaceCursorMove(steps)
                }
            }
            Mode.DONE -> Unit
        }
    }

    private fun handleUp(id: Int, x: Float, y: Float) {
        val p = pointers.remove(id) ?: return
        p.cancelCallbacks()
        val redraw = drawnPressed(p) || p.deleteSwiped
        val key = p.pk.key
        when (p.mode) {
            Mode.NORMAL -> when (key.code) {
                // Slid from a page key and back onto it: nothing is typed.
                KeyCode.CHAR -> if (p.returnTo == null || findKey(x, y)?.key?.code !in PAGE_KEYS) {
                    logTap(p, "tap", x, y)
                    commitTap(p)
                }
                KeyCode.SPACE -> {
                    val dx = x - p.downX
                    val direction = if (dx > 0) 1 else -1
                    // Only a long slide switches (spec C3): no flick rule, which fast taps set off.
                    val switch = p.spaceSwiped && abs(dx) >= max(dp(SPACE_SWITCH_MIN_DP), SPACE_SWITCH_FRACTION * p.pk.rect.width())
                    logTap(p, if (switch) "switch" else if (p.spaceSwiped) "slide" else "tap", x, y)
                    // The box glides first: switching rebuilds the keys, which would drop a slide still held.
                    if (p.spaceSwiped) overlay?.endSlide(if (switch) direction else 0)
                    when {
                        switch -> listener?.onSpaceSwipe(direction)
                        // Slid, but not far enough: the box springs back and a space is typed,
                        // like the reference (spec C2), so a drifting thumb loses no spaces.
                        else -> listener?.onKeyTap(key, " ")
                    }
                }
                KeyCode.TAB -> {
                    logTap(p, "tap", x, y)
                    listener?.onKeyTap(key, key.output)
                }
                KeyCode.DELETE -> {
                    logTap(p, if (p.deleteSwiped) "swipe" else "tap", x, y)
                    if (p.deleteSwiped) listener?.onDeleteSwipe()
                }
                KeyCode.SPACER -> Unit
                else -> {
                    logTap(p, "tap", x, y)
                    listener?.onKeyTap(key, "")
                }
            }
            Mode.POPUP -> {
                overlay?.hidePopup()
                val choice = p.choices.getOrNull(p.selected)
                logTap(p, "popup:" + (choice ?: "none"), x, y)
                if (key.code == KeyCode.SPACE) {
                    listener?.onLanguagePicked(p.selected)
                } else {
                    choice?.let { listener?.onKeyTap(key, it) }
                }
            }
            Mode.CURSOR -> {
                cursorModeActive = false
                listener?.onSpaceCursorEnd()
                // A thumb that only drifted on a fast space moved nothing: it still types the space.
                if (theme.material && !p.cursorMoved) listener?.onKeyTap(key, " ")
            }
            Mode.PAGE, Mode.DONE -> Unit
        }
        overlay?.hidePreview(p, settings.popupDismissMs.toLong())
        // Slid from ?123 to a symbol: typed, so back to the page before.
        if (p.mode != Mode.DONE) p.returnTo?.let(::changePage)
        if (redraw) invalidate()
    }

    private fun commitTap(p: Pointer) {
        val key = p.pk.key
        listener?.onKeyTap(key, key.outputText(shifted))
    }

    /**
     * One logcat line per tap (only with "Log taps" on): what was typed ([how]: tap, roll = sent
     * early because the next finger came down, popup:<choice>, slide, switch, swipe), the key
     * chosen and the key first hit, the down and up points in dp from the keyboard's top left, how
     * far the down point was from the chosen key's centre (dx, dy in dp; + is right / down), and
     * how long the finger was down.
     */
    private fun logTap(p: Pointer, how: String, upX: Float, upY: Float) {
        if (!logTaps) return
        val r = p.pk.rect
        val ms = SystemClock.uptimeMillis() - p.downAt
        val line = String.format(
            java.util.Locale.US,
            "%s key=%s down=%s row=%d at=%.0f,%.0f up=%.0f,%.0f dx=%.1f dy=%.1f ms=%d",
            how, tapName(p.pk.key), tapName(p.downKey.key), p.pk.row,
            p.downX / density, p.downY / density, upX / density, upY / density,
            (p.downX - r.centerX()) / density, (p.downY - r.centerY()) / density, ms,
        )
        TapLog.write(context, line)
    }

    private fun tapName(key: Key): String =
        if (key.code == KeyCode.CHAR) "'" + key.displayLabel(shifted) + "'" else key.code.name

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
                if (theme.material) openLanguages(p) else startCursor(p, p.lastX)
            }
            else -> Unit
        }
    }

    /** From here on the finger on the space bar moves the text cursor. */
    private fun startCursor(p: Pointer, x: Float) {
        removeCallbacks(p.longPress)
        p.mode = Mode.CURSOR
        p.cursorAnchorX = x
        cursorModeActive = true
        listener?.onSpaceCursorStart()
        invalidate()
    }

    /** Space held (Material): the languages show above it with the next one chosen; letting go switches. */
    private fun openLanguages(p: Pointer) {
        val ov = overlay ?: return
        val names = languageNames
        if (names.size < 2 || p.pk.key.label.isNotEmpty()) return
        p.mode = Mode.POPUP
        p.choices = names
        p.selected = (languageIndex + 1) % names.size
        val r = p.pk.rect
        val cellW = min(max(r.width() / names.size, dp(84f)), (ov.width - dp(8f)) / names.size)
        val cellH = rowHeightPx * 0.95f
        // The chosen name sits under the finger, so it stays chosen without a slide.
        val left = (p.lastX + overlayOffsetX() - cellW * (p.selected + 0.5f)).coerceIn(dp(4f), max(dp(4f), ov.width - dp(4f) - cellW * names.size))
        val top = max(0f, r.top + overlayOffsetY() - cellH - dp(4f))
        p.cells = names.indices.map { RectF(left + it * cellW, top, left + (it + 1) * cellW, top + cellH) }
        p.popupAnchorX = p.lastX
        ov.showPopup(p.cells, names, p.selected)
        listener?.onKeyPressFeedback(p.pk.key)
        invalidate()
    }

    /**
     * Like Ridmik's language slide: a box as wide as the space bar sits right on top of it, as tall
     * as 60 % of a key preview; the names in it follow the finger.
     */
    private fun startSlide(pk: PlacedKey) {
        val ov = overlay ?: return
        val ox = overlayOffsetX()
        val oy = overlayOffsetY()
        val r = pk.rect
        val bottom = r.top + oy
        val h = dp(PREVIEW_HEIGHT_DP) * 0.6f
        val box = RectF(r.left + ox, max(0f, bottom - h), r.right + ox, bottom)
        val toRight = languageNameFor?.invoke(1) ?: return
        val toLeft = languageNameFor?.invoke(-1) ?: return
        ov.showSlide(box, spaceBarName, fromLeft = toRight, fromRight = toLeft, textSize = rowHeightPx * 0.38f)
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
    private fun movedOffKey(old: PlacedKey, x: Float, y: Float, byDp: Float = HYSTERESIS_DP): Boolean {
        val r = old.rect
        val dx = if (x < r.left) r.left - x else if (x > r.right) x - r.right else 0f
        val dy = if (y < r.top) r.top - y else if (y > r.bottom) y - r.bottom else 0f
        val h = dp(byDp)
        return dx * dx + dy * dy >= h * h
    }

    private fun showPreview(p: Pointer, pk: PlacedKey) {
        if (!settings.keyPopup) return
        val ov = overlay ?: return
        val label = pk.key.displayLabel(shifted)
        if (label.isEmpty()) return
        val ox = overlayOffsetX()
        val oy = overlayOffsetY()
        val r = pk.rect
        // As on the reference keyboard (spec A2): a box 122 dp tall whose bottom sits 50 dp below
        // the key's top, as wide as the key + 8 dp (40 dp in landscape), with the letter (82 % of
        // the key height) centred above a 45 dp band at the bottom, so the finger never covers it.
        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val qw = if (landscape) dp(PREVIEW_WIDTH_LANDSCAPE_DP) else r.width() + dp(PREVIEW_EXTRA_WIDTH_DP)
        val qLeft = (r.centerX() + ox - qw / 2).coerceIn(0f, max(0f, ov.width - qw))
        val keyTop = r.top + oy
        val qBottom = keyTop + dp(PREVIEW_BELOW_KEY_TOP_DP)
        val qTop = max(0f, qBottom - dp(PREVIEW_HEIGHT_DP))
        ov.showPreview(
            p, pk.key, RectF(qLeft, qTop, qLeft + qw, qBottom), label,
            textBottom = qBottom - dp(PREVIEW_TEXT_BAND_DP), textSize = r.height() * 0.82f,
        )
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
        /** Smart touch looks at presses this far in from a key's edge, as a share of the key. */
        private const val TOUCH_EDGE = 0.25f
        private const val HYSTERESIS_DP = 8f
        /** The page keys: they switch on press. A slide on to a character starts this far past the key. */
        private val PAGE_KEYS = setOf(KeyCode.TO_SYMBOLS, KeyCode.TO_SYMBOLS_2, KeyCode.TO_ALPHA)
        private const val PAGE_SLIDE_DP = 16f
        private const val PAGE_SETTLE_MS = 600L
        /** Drawn in the theme's function-key colour. */
        private val FUNCTION_KEYS = setOf(
            KeyCode.SHIFT, KeyCode.DELETE, KeyCode.ENTER, KeyCode.TO_SYMBOLS, KeyCode.TO_SYMBOLS_2, KeyCode.TO_ALPHA,
        )
        /** Space held this long (at least) shows the languages, so a slow space never switches. */
        private const val LANGUAGE_HOLD_MS = 400L
        /** Key preview, as on the reference keyboard (spec A2). */
        private const val PREVIEW_HEIGHT_DP = 122f
        private const val PREVIEW_BELOW_KEY_TOP_DP = 50f
        private const val PREVIEW_EXTRA_WIDTH_DP = 8f
        private const val PREVIEW_WIDTH_LANDSCAPE_DP = 40f
        private const val PREVIEW_TEXT_BAND_DP = 45f
        /**
         * A space-bar slide switches language past max(20 dp, 35 % of the space bar): about
         * 60-70 dp on a phone (the user chose a long slide; the reference uses 0.8 x space width).
         */
        private const val SPACE_SWITCH_MIN_DP = 20f
        private const val SPACE_SWITCH_FRACTION = 0.35f
        /** The slide box starts only past this sideways distance. */
        private const val SPACE_SLIDE_START_DP = 16f
    }
}
