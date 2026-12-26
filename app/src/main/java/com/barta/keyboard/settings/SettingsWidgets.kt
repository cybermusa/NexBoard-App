package com.barta.keyboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.barta.keyboard.R
import com.barta.keyboard.keyboard.KeyboardPage
import com.barta.keyboard.keyboard.KeyboardTheme
import com.barta.keyboard.keyboard.KeyboardView
import com.barta.keyboard.keyboard.LayoutFactory
import com.barta.keyboard.language.LanguageRegistry
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The real keyboard, drawn small, at the top of the settings. It takes no touches and follows
 * the theme, number row, height and letter size as they change.
 */
@SuppressLint("ViewConstructor")
class KeyboardPreview(context: Context, private val prefs: SharedPreferences) : FrameLayout(context) {

    private val keys = KeyboardView(context)
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> update() }

    init {
        val d = resources.displayMetrics.density
        keys.setPadding((2 * d).toInt(), (4 * d).toInt(), (2 * d).toInt(), (4 * d).toInt())
        addView(keys, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        contentDescription = context.getString(R.string.preview_label)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        keys.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        clipToOutline = true
        update()
    }

    /** Touches go to the page (so it scrolls), never to the keys. */
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        prefs.registerOnSharedPreferenceChangeListener(listener)
        update()
    }

    override fun onDetachedFromWindow() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        super.onDetachedFromWindow()
    }

    private fun update() {
        val settings = KeyboardSettings.load(context)
        val theme = KeyboardTheme.of(context, settings.style)
        val language = LanguageRegistry.current(settings)
        keys.theme = theme
        keys.settings = settings
        keys.setKeyboardLayout(LayoutFactory.build(language, KeyboardPage.ALPHA, settings, false, false))
        keys.spaceBarName = if (theme.material) language.nativeName else language.spaceBarName
        val chosen = LanguageRegistry.chosen(settings)
        keys.languageNames = chosen.map { it.nativeName }
        keys.languageIndex = chosen.indexOf(language)
        keys.rowHeightPx = rowHeight(settings, theme) * SCALE
        background = GradientDrawable().apply {
            cornerRadius = 14 * resources.displayMetrics.density
            setColor(theme.background)
        }
        keys.invalidate()
    }

    /** The row height the keyboard itself uses in portrait (see the service's applySettingsToView). */
    private fun rowHeight(settings: KeyboardSettings, theme: KeyboardTheme): Float {
        val system = Resources.getSystem().displayMetrics
        val screen = maxOf(system.heightPixels, system.widthPixels) / system.density
        val rows = when {
            !settings.showNumberRow -> 4.0f
            theme.material -> 4.53f
            settings.largeNumberRow -> 4.85f
            else -> 4.60f
        }
        val base = (screen * if (settings.showNumberRow) 0.295f else 0.265f).coerceIn(210f, 270f)
        val target = (base * settings.heightPortrait.coerceIn(50, 130) / 80f).coerceIn(170f, 310f)
        return target / rows * resources.displayMetrics.density
    }

    private companion object {
        const val SCALE = 0.72f
    }
}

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
