package com.barta.keyboard.ime

import android.content.Context
import android.view.View
import android.widget.FrameLayout

/**
 * Root of the keyboard window. Its height is the height of [content] (toolbar + keys) only.
 * The popup [overlay] is then stretched to exactly that size. Without this the overlay, which is
 * MATCH_PARENT, made the keyboard window as tall as the whole screen.
 */
class InputRootView(context: Context) : FrameLayout(context) {

    lateinit var content: View
    lateinit var overlay: View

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
