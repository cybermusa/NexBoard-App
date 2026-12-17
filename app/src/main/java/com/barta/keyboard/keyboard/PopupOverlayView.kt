package com.barta.keyboard.keyboard

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.animation.AnimationUtils
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.max

/**
 * Transparent layer above the toolbar and the keys. Draws the key preview and the long-press
 * popup, so they can reach above the keyboard rows. It never takes touches: the finger stays
 * tracked by [KeyboardView].
 *
 * Key preview: one preview per press, drawn at full opacity from the first frame. It grows a
 * little (98 % → 100 %, slowing down) and on release shrinks a little (100 % → 94 %, speeding up)
 * before it disappears. A release waits for the grow to finish, so a fast tap never reverses
 * mid-way. Sliding to another key starts a new preview while the old one shrinks.
 * Same model as AOSP LatinIME's key preview (KeyPreviewChoreographer / KeyPreviewAnimators,
 * Apache 2.0); Barta's own code, time-based instead of animators, so a press allocates nothing.
 *
 * Long-press popup: there at once, fades out in about 100 ms (AOSP more-keys panel).
 */
class PopupOverlayView(context: Context) : View(context) {

    var theme: KeyboardTheme = KeyboardTheme.navy(context)

    private val density = resources.displayMetrics.density
    private val corner = 6f * density
    private val previewCorner = 2f * density
    private val textRect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }

    /** Key popup animation length from settings (grow + shrink together); 0 turns it off. */
    var animMs = 70

    // ------------------------------------------------------------ key previews

    private class KeyPreview {
        var token: Any? = null // the finger holding it; null once released
        var key: Any? = null
        val rect = RectF()
        var label = ""
        var textBottom = 0f // the label is centred between the top and this line (above the finger)
        var textSize = 0f
        var shownAt = 0L
        var releaseAt = Long.MAX_VALUE // finger up + stay time
    }

    private val previews = ArrayList<KeyPreview>(4)
    private val previewPool = ArrayDeque<KeyPreview>(4)

    // 17 ms grow + 53 ms shrink at the default 70 ms; system "Animator duration scale" applies.
    private fun showMs(): Long = (animMs * 17L / 70L * ValueAnimator.getDurationScale()).toLong()
    private fun dismissMs(): Long = (animMs * 53L / 70L * ValueAnimator.getDurationScale()).toLong()

    private val previewTick = Runnable { invalidate() }

    // ------------------------------------------------------------ long-press popup

    private var popupCells: List<RectF> = emptyList()
    private var popupLabels: List<String> = emptyList()
    private var popupSelected = 0
    private var popupProgress = 0f
    private var popupAnimator: ValueAnimator? = null

    private fun animate(from: Float, to: Float, ms: Long, update: (Float) -> Unit, end: (() -> Unit)? = null): ValueAnimator =
        ValueAnimator.ofFloat(from, to).apply {
            duration = (ms * abs(to - from)).toLong().coerceAtLeast(0L)
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                update(it.animatedValue as Float)
                invalidate()
            }
            if (end != null) {
                addListener(object : AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                    }

                    override fun onAnimationEnd(animation: Animator) {
                        if (!cancelled) {
                            end()
                            invalidate()
                        }
                    }
                })
            }
            start()
        }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /**
     * Shows the preview of [key] for the finger [token]. A finger that already holds a preview
     * (it slid to another key) lets the old one shrink away while the new one grows.
     */
    fun showPreview(token: Any, key: Any, rect: RectF, label: String, textBottom: Float = rect.bottom, textSize: Float = rect.height() * 0.5f) {
        val now = AnimationUtils.currentAnimationTimeMillis()
        releasePreview(token, now, 0L, animate = true)
        // The same key pressed again while its last preview still shrinks: that one goes at once.
        for (i in previews.indices.reversed()) {
            if (previews[i].key === key) recycle(i)
        }
        val p = previewPool.removeLastOrNull() ?: KeyPreview()
        p.token = token
        p.key = key
        p.rect.set(rect)
        p.label = drawableText(label)
        p.textBottom = textBottom
        p.textSize = textSize
        p.shownAt = now
        p.releaseAt = Long.MAX_VALUE
        previews.add(p)
        invalidate()
    }

    /** The finger [token] let go: its preview leaves after [delayMs] (the stay time), or at once without [animate]. */
    fun hidePreview(token: Any, delayMs: Long = 0, animate: Boolean = true) {
        releasePreview(token, AnimationUtils.currentAnimationTimeMillis(), delayMs.coerceAtLeast(0L), animate)
    }

    private fun releasePreview(token: Any, now: Long, delayMs: Long, animate: Boolean) {
        var changed = false
        for (i in previews.indices.reversed()) {
            val p = previews[i]
            if (p.token !== token) continue
            changed = true
            if (animate) { // with animation 0 it still keeps the stay time, then vanishes
                p.token = null
                p.releaseAt = now + delayMs
            } else {
                recycle(i)
            }
        }
        if (changed) invalidate()
    }

    private fun recycle(index: Int) {
        val p = previews.removeAt(index)
        p.token = null
        p.key = null
        previewPool.addLast(p)
    }

    fun showPopup(cells: List<RectF>, labels: List<String>, selected: Int) {
        popupCells = cells
        popupLabels = labels.map(::drawableText)
        popupSelected = selected
        popupAnimator?.cancel()
        popupProgress = 1f // there at once (AOSP more-keys fade-in 0 ms)
        invalidate()
    }

    fun selectPopup(index: Int) {
        if (index != popupSelected) {
            popupSelected = index
            invalidate()
        }
    }

    fun hidePopup() {
        if (popupCells.isEmpty()) return
        popupAnimator?.cancel()
        // Fades out in 100 ms at the default 70 (AOSP more-keys fade-out).
        popupAnimator = animate(popupProgress, 0f, animMs * 10L / 7L, { popupProgress = it }) {
            popupCells = emptyList()
            popupLabels = emptyList()
        }
    }

    fun hideAll() {
        removeCallbacks(previewTick)
        popupAnimator?.cancel()
        popupProgress = 0f
        for (i in previews.indices.reversed()) recycle(i)
        popupCells = emptyList()
        popupLabels = emptyList()
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = false

    override fun onDraw(canvas: Canvas) {
        drawPreviews(canvas)
        if (popupCells.isNotEmpty() && popupProgress > 0f) {
            val p = popupProgress
            val first = popupCells.first()
            val last = popupCells.last()
            setColor(bgPaint, theme.popup, p)
            canvas.drawRoundRect(first.left, first.top, last.right, last.bottom, corner, corner, bgPaint)
            popupCells.forEachIndexed { i, cell ->
                if (i == popupSelected) {
                    setColor(bgPaint, theme.popupSelected, p)
                    canvas.drawRoundRect(cell, corner, corner, bgPaint)
                }
                drawCentered(canvas, popupLabels[i], cell, cell.height() * 0.45f, p)
            }
        }
    }

    /** Draws every key preview at its point in time and books the next frame it needs. */
    private fun drawPreviews(canvas: Canvas) {
        if (previews.isEmpty()) return
        val now = AnimationUtils.currentAnimationTimeMillis()
        val showMs = showMs()
        val dismissMs = dismissMs()
        var moving = false
        var wakeAt = Long.MAX_VALUE
        var i = 0
        while (i < previews.size) {
            val p = previews[i]
            val grown = p.shownAt + showMs
            // The shrink never starts before the grow has ended.
            val shrinkAt = if (p.releaseAt == Long.MAX_VALUE) Long.MAX_VALUE else max(p.releaseAt, grown)
            val scale: Float
            if (now < grown) {
                val t = (now - p.shownAt).toFloat() / showMs
                scale = SHOW_FROM + (1f - SHOW_FROM) * (1f - (1f - t) * (1f - t)) // slows down
                moving = true
            } else if (now < shrinkAt) {
                scale = 1f
                if (shrinkAt != Long.MAX_VALUE) wakeAt = minOf(wakeAt, shrinkAt)
            } else {
                val t = if (dismissMs <= 0L) 1f else (now - shrinkAt).toFloat() / dismissMs
                if (t >= 1f) {
                    recycle(i)
                    continue
                }
                scale = 1f - (1f - DISMISS_TO) * t * t // speeds up
                moving = true
            }
            val r = p.rect
            canvas.save()
            canvas.scale(1f, scale, r.centerX(), r.bottom) // only the height moves, from the bottom middle
            bgPaint.color = ColorUtils.blendARGB(theme.key, theme.popup, 0.25f) // a shade lighter than the key
            canvas.drawRoundRect(r, previewCorner, previewCorner, bgPaint)
            textRect.set(r.left, r.top, r.right, p.textBottom)
            drawCentered(canvas, p.label, textRect, p.textSize, 1f)
            canvas.restore()
            i++
        }
        removeCallbacks(previewTick)
        if (moving) {
            postInvalidateOnAnimation()
        } else if (wakeAt != Long.MAX_VALUE) {
            postDelayed(previewTick, (wakeAt - now).coerceAtLeast(1L))
        }
    }

    private fun setColor(paint: Paint, color: Int, fraction: Float) {
        paint.color = color
        paint.alpha = (Color.alpha(color) * fraction).toInt().coerceIn(0, 255)
    }

    private fun drawCentered(canvas: Canvas, text: String, r: RectF, size: Float, fraction: Float) {
        setColor(textPaint, theme.label, fraction)
        textPaint.textSize = size * BanglaFont.apply(context, textPaint, text)
        val maxW = r.width() * 0.85f
        val w = textPaint.measureText(text)
        if (w > maxW && w > 0f) textPaint.textSize *= maxW / w
        val fm = textPaint.fontMetrics
        BanglaFont.drawText(canvas, text, r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    private companion object {
        const val SHOW_FROM = 0.98f
        const val DISMISS_TO = 0.94f
    }
}
