package com.cybermusa.nexboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.cybermusa.nexboard.R
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A thick slider with its name and value written inside. Slide sideways to change the value by
 * single steps from where it is; ↺ (only when changed) brings the default back.
 */
@SuppressLint("ViewConstructor")
class FatSlider(
    context: Context,
    private val label: String,
    private val min: Int,
    private val max: Int,
    private val step: Int,
    trackColor: Int,
    private val format: (Int) -> String,
    private val onChange: (Int) -> Unit,
    private val onReset: () -> Unit,
) : View(context) {

    var value = min
        private set
    private var changed = false

    private val d = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private fun color(res: Int) = ContextCompat.getColor(context, res)
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = trackColor }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(R.color.settings_accent_dim) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = color(R.color.settings_accent) }
    private val name = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = color(R.color.settings_text)
        textSize = sp(14.5f)
        typeface = ResourcesCompat.getFont(context, R.font.google_sans_medium)
    }
    private val number = TextPaint(name).apply {
        color = color(R.color.settings_accent)
        textSize = sp(17f)
        textAlign = Paint.Align.RIGHT
    }
    private val resetMark = TextPaint(number).apply {
        color = color(R.color.settings_subtext)
        textSize = sp(20f)
        textAlign = Paint.Align.CENTER
    }
    private val clip = Path()
    private val box = RectF()
    private var resetLeft = 0f
    private var resetRight = 0f

    private var downX = 0f
    private var downY = 0f
    private var startValue = 0
    private var dragging = false

    init {
        isFocusable = true
        describe()
    }

    fun show(newValue: Int, isChanged: Boolean) {
        value = newValue
        changed = isChanged
        describe()
        invalidate()
    }

    private fun describe() {
        contentDescription = "$label ${format(value)}"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), maxOf((52 * d).toInt(), (sp(17f) * 2.6f).toInt()))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        box.set(0f, 0f, w, h)
        clip.reset()
        clip.addRoundRect(box, 18 * d, 18 * d, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawRect(box, track)
        val bar = 4 * d
        val x = bar + (w - bar) * (value - min) / (max - min).toFloat()
        canvas.drawRect(0f, 0f, x, h, fill)

        val pad = 18 * d
        val text = format(value)
        val baseline = h / 2 - (name.ascent() + name.descent()) / 2
        canvas.drawText(text, w - pad, h / 2 - (number.ascent() + number.descent()) / 2, number)
        var right = w - pad - number.measureText(text)
        if (changed) {
            resetRight = right - 4 * d
            resetLeft = resetRight - 40 * d
            canvas.drawText("↺", (resetLeft + resetRight) / 2, h / 2 - (resetMark.ascent() + resetMark.descent()) / 2, resetMark)
            right = resetLeft
        }
        val room = right - pad - 8 * d
        val shownName = TextUtils.ellipsize(label, name, room, TextUtils.TruncateAt.END).toString()
        canvas.drawText(shownName, pad, baseline, name)

        // The line at the end of the fill never strikes through the words: there it is two short marks.
        val crossesText = (x > pad - 4 * d && x - bar < pad + name.measureText(shownName) + 4 * d) ||
            (x > right - 4 * d && x - bar < w - pad + 4 * d)
        if (crossesText) {
            val mark = h * 0.22f
            canvas.drawRect(x - bar, 0f, x, mark, edge)
            canvas.drawRect(x - bar, h - mark, x, h, edge)
        } else {
            canvas.drawRect(x - bar, 0f, x, h, edge)
        }
        canvas.restore()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                startValue = value
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                // Only a sideways slide changes the value: scrolling the page must not.
                if (!dragging && abs(dx) > slop && abs(dx) > abs(event.y - downY)) {
                    dragging = true
                    downX = event.x
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else if (dragging) {
                    set(startValue + dx / width * (max - min))
                }
            }
            MotionEvent.ACTION_UP -> {
                val tap = !dragging && abs(event.x - downX) <= slop && abs(event.y - downY) <= slop
                if (tap && changed && event.x >= resetLeft && event.x <= resetRight) onReset()
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }

    private fun set(raw: Float) {
        val snapped = min + ((raw.coerceIn(min.toFloat(), max.toFloat()) - min) / step).roundToInt() * step
        if (snapped != value) onChange(snapped)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        @Suppress("DEPRECATION")
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, min.toFloat(), max.toFloat(), value.toFloat(),
        )
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> {
            set((value + step).toFloat())
            true
        }
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> {
            set((value - step).toFloat())
            true
        }
        else -> super.performAccessibilityAction(action, arguments)
    }

}
