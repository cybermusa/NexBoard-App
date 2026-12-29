package com.cybermusa.nexboard.keyboard

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils

/** A soft light behind the keys. Place and size are for a keyboard of 390 x 346, and stretch with it. */
data class Glow(val x: Float, val y: Float, val rx: Float, val ry: Float, val color: Int)

/** What lies under glass keys: a colour with soft lights on it, and a thin [veil] over both. */
data class Glass(val base: Int, val glows: List<Glow>, val veil: Int)

/**
 * The background of a glass theme, drawn from colours alone: no picture is kept in the app. For
 * the see-through theme it is only a tint; what shows through it is blurred by the window.
 */
class GlassDrawable(
    private val theme: KeyboardTheme,
    /** With a lit, rounded upper edge, as the keyboard has; a whole page has none. */
    private val sheet: Boolean = true,
) : Drawable() {

    private val density = Resources.getSystem().displayMetrics.density

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density }
    private val lights: List<Paint> = theme.glass?.glows.orEmpty().map { glow ->
        fun part(alpha: Float) = ColorUtils.setAlphaComponent(glow.color, (alpha * 255).toInt())
        Paint().apply {
            isDither = true
            // How an evenly coloured oval looks after a strong blur.
            shader = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(part(0.92f), part(0.83f), part(0.48f), part(0.14f), part(0f)),
                floatArrayOf(0f, 0.3f, 0.55f, 0.78f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
    }
    private val box = RectF()
    private val corner = if (sheet) theme.shape.topCorner * density else 0f

    /** The see-through theme: the phone blurs what is behind now. Without that, less shows through. */
    var blurred = true
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }

    override fun draw(canvas: Canvas) {
        box.set(bounds)
        val glass = theme.glass
        fill.color = when {
            glass != null -> glass.base
            blurred -> theme.tint
            else -> ColorUtils.setAlphaComponent(theme.tint, UNBLURRED_ALPHA)
        }
        canvas.drawRect(box, fill)
        if (glass != null) {
            val sx = box.width() / 390f
            val sy = box.height() / 346f
            glass.glows.forEachIndexed { i, glow ->
                canvas.save()
                canvas.translate(box.left + glow.x * sx, box.top + glow.y * sy)
                canvas.scale((glow.rx + SPREAD) * sx, (glow.ry + SPREAD) * sy)
                canvas.drawCircle(0f, 0f, 1f, lights[i])
                canvas.restore()
            }
            fill.color = glass.veil
            canvas.drawRect(box, fill)
        }
        if (!sheet) return
        // A thin light along the top edge, as on a sheet of glass.
        edge.color = theme.keyEdge
        val half = density / 2f
        canvas.save()
        canvas.clipRect(box.left, box.top, box.right, box.top + corner.coerceAtLeast(density))
        canvas.drawRoundRect(box.left - half, box.top + half, box.right + half, box.bottom + 2 * corner + density, corner, corner, edge)
        canvas.restore()
    }

    /** Rounds the top; the lower corners lie outside the view. */
    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom + corner.toInt() + 1, corner)
        outline.alpha = 0f
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        private const val SPREAD = 84f
        private const val UNBLURRED_ALPHA = 0xD6

        /** The light on the upper edge of a glass key of height [h]; it fades out down the sides. */
        fun keyEdge(color: Int, h: Float): Shader =
            LinearGradient(0f, 0f, 0f, h * 0.45f, color, ColorUtils.setAlphaComponent(color, 0), Shader.TileMode.CLAMP)
    }
}
