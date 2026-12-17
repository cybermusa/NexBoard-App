package com.barta.keyboard.keyboard

import android.animation.Animator
import android.animation.TimeInterpolator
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
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import com.barta.keyboard.settings.PopupAnim
import kotlin.math.abs

/**
 * Transparent layer above the toolbar and the keys. Draws the key preview and the long-press
 * popup, so they can reach above the keyboard rows. It never takes touches: the finger stays
 * tracked by [KeyboardView].
 */
class PopupOverlayView(context: Context) : View(context) {

    var theme: KeyboardTheme = KeyboardTheme.navy(context)

    private val density = resources.displayMetrics.density
    private val corner = 6f * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }

    private var previewRect: RectF? = null
    private var previewLabel = ""

    private var popupCells: List<RectF> = emptyList()
    private var popupLabels: List<String> = emptyList()
    private var popupSelected = 0

    // Smooth in / out, so the preview and the popup grow from the key instead of blinking.
    private var previewProgress = 0f
    private var previewAnimator: ValueAnimator? = null
    private var popupProgress = 0f

    /** Key popup animation length from settings; 0 turns the animation off. */
    var animMs = 70

    /** Key popup animation style from settings. */
    var animStyle = PopupAnim.SMOOTH

    private fun interpolatorFor(showing: Boolean): TimeInterpolator = when (animStyle) {
        PopupAnim.LINEAR -> LinearInterpolator()
        PopupAnim.BOUNCE -> if (showing) OvershootInterpolator(2.5f) else DecelerateInterpolator()
        PopupAnim.SMOOTH, PopupAnim.FADE -> DecelerateInterpolator()
    }

    /** Size at progress [p]: grows from [from] to full, except in Fade, which only fades. */
    private fun scaleAt(p: Float, from: Float) = if (animStyle == PopupAnim.FADE) 1f else from + (1f - from) * p
    private var popupAnimator: ValueAnimator? = null

    private val hidePreviewRunnable = Runnable {
        previewAnimator?.cancel()
        previewAnimator = animate(previewProgress, 0f, animMs * 13L / 10L, { previewProgress = it }) {
            previewRect = null
        }
    }

    private fun animate(from: Float, to: Float, ms: Long, update: (Float) -> Unit, end: (() -> Unit)? = null): ValueAnimator =
        ValueAnimator.ofFloat(from, to).apply {
            duration = (ms * abs(to - from)).toLong().coerceAtLeast(0L)
            interpolator = interpolatorFor(showing = to > from)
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

    fun showPreview(rect: RectF, label: String) {
        removeCallbacks(hidePreviewRunnable)
        previewRect = rect
        previewLabel = drawableText(label)
        // Grows in on a new press; sliding to the next key while it shows just moves it.
        if (previewProgress < 1f) {
            previewAnimator?.cancel()
            previewAnimator = animate(previewProgress, 1f, animMs.toLong(), { previewProgress = it })
        }
        invalidate()
    }

    fun hidePreview(delayMs: Long = 0) {
        removeCallbacks(hidePreviewRunnable)
        if (delayMs <= 0) hidePreviewRunnable.run() else postDelayed(hidePreviewRunnable, delayMs)
    }

    fun showPopup(cells: List<RectF>, labels: List<String>, selected: Int) {
        popupCells = cells
        popupLabels = labels.map(::drawableText)
        popupSelected = selected
        popupAnimator?.cancel()
        popupAnimator = animate(popupProgress, 1f, animMs * 16L / 10L, { popupProgress = it })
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
        popupAnimator = animate(popupProgress, 0f, animMs * 11L / 10L, { popupProgress = it }) {
            popupCells = emptyList()
            popupLabels = emptyList()
        }
    }

    fun hideAll() {
        removeCallbacks(hidePreviewRunnable)
        previewAnimator?.cancel()
        popupAnimator?.cancel()
        previewProgress = 0f
        popupProgress = 0f
        previewRect = null
        popupCells = emptyList()
        popupLabels = emptyList()
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = false

    override fun onDraw(canvas: Canvas) {
        previewRect?.let { r ->
            val p = previewProgress
            if (p <= 0f) return@let
            canvas.save()
            // Grows up out of the key: anchored at the preview's bottom middle.
            val scale = scaleAt(p, 0.82f)
            canvas.scale(scale, scale, r.centerX(), r.bottom)
            setColor(bgPaint, theme.popup, p)
            canvas.drawRoundRect(r, corner, corner, bgPaint)
            drawCentered(canvas, previewLabel, r, r.height() * 0.5f, p)
            canvas.restore()
        }
        if (popupCells.isNotEmpty() && popupProgress > 0f) {
            val p = popupProgress
            val first = popupCells.first()
            val last = popupCells.last()
            canvas.save()
            val scale = scaleAt(p, 0.9f)
            canvas.scale(scale, scale, (first.left + last.right) / 2f, last.bottom)
            setColor(bgPaint, theme.popup, p)
            canvas.drawRoundRect(first.left, first.top, last.right, last.bottom, corner, corner, bgPaint)
            popupCells.forEachIndexed { i, cell ->
                if (i == popupSelected) {
                    setColor(bgPaint, theme.popupSelected, p)
                    canvas.drawRoundRect(cell, corner, corner, bgPaint)
                }
                drawCentered(canvas, popupLabels[i], cell, cell.height() * 0.45f, p)
            }
            canvas.restore()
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

}
