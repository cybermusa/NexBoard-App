package com.cybermusa.nexboard.ime

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/**
 * Root of the keyboard window. Its height is the height of [content] (toolbar + keys) only.
 * The popup [overlay] is then stretched to exactly that size. Without this the overlay, which is
 * MATCH_PARENT, made the keyboard window as tall as the whole screen.
 *
 * It also keeps the keys clear of the system's navigation bar at the bottom.
 */
class InputRootView(context: Context) : FrameLayout(context) {

    lateinit var content: View
    lateinit var overlay: View

    /** Safe insets from system bars and display cutouts (left, right, bottom). */
    var leftInset = 0
        private set
    var rightInset = 0
        private set
    var barInset = 0
        set(value) {
            field = value
            keepClear()
        }

    fun setSafeInsets(left: Int, right: Int, bottom: Int) {
        if (leftInset == left && rightInset == right && barInset == bottom) return
        leftInset = left.coerceAtLeast(0)
        rightInset = right.coerceAtLeast(0)
        barInset = bottom.coerceAtLeast(0)
        keepClear()
    }

    /** Extra room above the system bar, in dp; set by the theme. */
    var roomDp = 12f
        set(value) {
            field = value
            keepClear()
        }

    private val place = IntArray(2)

    init {
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { keepClear() } }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // A keyboard built again in an open window (another theme) gets no insets by itself.
        requestApplyInsets()
    }

    private fun keepClear() {
        val bar = maxOf(barInset, systemButtonsHeight())
        // A little room above the system buttons, as other keyboards leave.
        val bottom = if (bar > 0) bar + (roomDp * resources.displayMetrics.density).toInt() else 0
        if (leftInset != paddingLeft || rightInset != paddingRight || bottom != paddingBottom) {
            setPadding(leftInset, 0, rightInset, bottom)
        }
    }

    /**
     * How far Android's own buttons (hide keyboard, switch keyboard) reach over this view. Android
     * draws them inside the keyboard window, on top of the keys. Measured on screen, so the keys
     * stay clear even on a phone that reports no bar at all.
     */
    private fun systemButtonsHeight(): Int {
        val window = rootView as? ViewGroup ?: return 0
        for (i in 0 until window.childCount) {
            val v = window.getChildAt(i)
            if (v.visibility != VISIBLE || v.height == 0 || !v.javaClass.name.endsWith("NavigationBarFrame")) continue
            getLocationInWindow(place)
            val myBottom = place[1] + height
            v.getLocationInWindow(place)
            return (myBottom - place[1]).coerceIn(0, v.height)
        }
        return 0
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        measureChild(content, widthMeasureSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val innerWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        overlay.measure(
            MeasureSpec.makeMeasureSpec(innerWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(content.measuredHeight, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(width, content.measuredHeight + paddingTop + paddingBottom)
    }
}
