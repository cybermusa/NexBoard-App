package com.cybermusa.nexboard.settings

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import com.cybermusa.nexboard.keyboard.GlassDrawable

/** The light on the rim of a pane of glass: bright along the top, fading down the sides. */
internal class PaneEdge(private val color: Int, private val radius: Float, width: Float) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = width }

    override fun onBoundsChange(bounds: Rect) {
        paint.shader = GlassDrawable.keyEdge(color, bounds.height() * 1.6f)
    }

    override fun draw(canvas: Canvas) {
        val half = paint.strokeWidth / 2f
        canvas.drawRoundRect(bounds.left + half, bounds.top + half, bounds.right - half, bounds.bottom - half, radius, radius, paint)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
