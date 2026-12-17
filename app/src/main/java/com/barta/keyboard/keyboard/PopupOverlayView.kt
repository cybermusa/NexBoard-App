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
import android.view.animation.AnimationUtils
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.graphics.ColorUtils
import com.barta.keyboard.settings.PopupAnim
import kotlin.math.abs
import kotlin.math.max

/**
 * Transparent layer above the toolbar and the keys. Draws the key preview and the long-press
 * popup, so they can reach above the keyboard rows. It never takes touches: the finger stays
 * tracked by [KeyboardView].
 *
 * Key previews come in two families:
 * - [PopupAnim.QUICK] (default): one preview per press, drawn at full opacity from the first frame.
 *   It grows a little (98 % → 100 %, slowing down) and on release shrinks a little (100 % → 94 %,
 *   speeding up) before it disappears. A release waits for the grow to finish, so a fast tap never
 *   reverses mid-way. Sliding to another key starts a new preview while the old one shrinks.
 *   Same model as AOSP LatinIME's key preview (KeyPreviewChoreographer / KeyPreviewAnimators,
 *   Apache 2.0); Barta's own code, time-based instead of animators, so a press allocates nothing.
 * - The older styles (Smooth, Linear, Bounce, Fade): one shared preview that grows and fades.
 */
class PopupOverlayView(context: Context) : View(context) {

    var theme: KeyboardTheme = KeyboardTheme.navy(context)

    private val density = resources.displayMetrics.density
    private val corner = 6f * density
    private val quickCorner = 2f * density
    private val textRect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }

    /** Key popup animation length from settings (in Quick: grow + shrink together); 0 turns it off. */
    var animMs = 70

    /** Key popup animation style from settings. */
    var animStyle = PopupAnim.QUICK
        set(value) {
            if (field != value) {
                field = value
                hideAll()
            }
        }

    // ------------------------------------------------------------ Quick previews

    private class QuickPreview {
        var token: Any? = null // the finger holding it; null once released
        var key: Any? = null
        val rect = RectF()
        var label = ""
        var textBottom = 0f // the label is centred between the top and this line (above the finger)
        var textSize = 0f
        var shownAt = 0L
        var releaseAt = Long.MAX_VALUE // finger up + stay time
    }

    private val quick = ArrayList<QuickPreview>(4)
    private val quickPool = ArrayDeque<QuickPreview>(4)

    // 17 ms grow + 53 ms shrink at the default 70 ms; system "Animator duration scale" applies.
    private fun showMs(): Long = (animMs * 17L / 70L * ValueAnimator.getDurationScale()).toLong()
    private fun dismissMs(): Long = (animMs * 53L / 70L * ValueAnimator.getDurationScale()).toLong()

    private val quickTick = Runnable { invalidate() }

    // ------------------------------------------------------------ older styles

    private var previewRect: RectF? = null
    private var previewLabel = ""
    private val classicHeld = HashSet<Any>(4)

    // Smooth in / out, so the preview and the popup grow from the key instead of blinking.
    private var previewProgress = 0f
    private var previewAnimator: ValueAnimator? = null

    private fun interpolatorFor(showing: Boolean): TimeInterpolator = when (animStyle) {
        PopupAnim.LINEAR -> LinearInterpolator()
        PopupAnim.BOUNCE -> if (showing) OvershootInterpolator(2.5f) else DecelerateInterpolator()
        PopupAnim.QUICK, PopupAnim.SMOOTH, PopupAnim.FADE -> DecelerateInterpolator()
    }

    /** Size at progress [p]: grows from [from] to full, except in Fade, which only fades. */
    private fun scaleAt(p: Float, from: Float) = if (animStyle == PopupAnim.FADE || animStyle == PopupAnim.QUICK) 1f else from + (1f - from) * p

    private val hidePreviewRunnable = Runnable {
        previewAnimator?.cancel()
        previewAnimator = animate(previewProgress, 0f, animMs * 13L / 10L, { previewProgress = it }) {
            previewRect = null
        }
    }

    // ------------------------------------------------------------ long-press popup

    private var popupCells: List<RectF> = emptyList()
    private var popupLabels: List<String> = emptyList()
    private var popupSelected = 0
    private var popupProgress = 0f
    private var popupAnimator: ValueAnimator? = null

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

    /**
     * Shows the preview of [key] for the finger [token]. A finger that already holds a preview
     * (it slid to another key) lets the old one shrink away while the new one grows.
     */
    fun showPreview(token: Any, key: Any, rect: RectF, label: String, textBottom: Float = rect.bottom, textSize: Float = rect.height() * 0.5f) {
        if (animStyle != PopupAnim.QUICK) {
            classicHeld.add(token)
            showClassic(rect, label)
            return
        }
        val now = AnimationUtils.currentAnimationTimeMillis()
        releaseQuick(token, now, 0L, animate = true)
        // The same key pressed again while its last preview still shrinks: that one goes at once.
        for (i in quick.indices.reversed()) {
            if (quick[i].key === key) recycle(i)
        }
        val p = quickPool.removeLastOrNull() ?: QuickPreview()
        p.token = token
        p.key = key
        p.rect.set(rect)
        p.label = drawableText(label)
        p.textBottom = textBottom
        p.textSize = textSize
        p.shownAt = now
        p.releaseAt = Long.MAX_VALUE
        quick.add(p)
        invalidate()
    }

    /** The finger [token] let go: its preview leaves after [delayMs] (the stay time), or at once without [animate]. */
    fun hidePreview(token: Any, delayMs: Long = 0, animate: Boolean = true) {
        if (animStyle != PopupAnim.QUICK) {
            if (classicHeld.remove(token) && classicHeld.isEmpty()) hideClassic(delayMs)
            return
        }
        releaseQuick(token, AnimationUtils.currentAnimationTimeMillis(), delayMs.coerceAtLeast(0L), animate)
    }

    private fun releaseQuick(token: Any, now: Long, delayMs: Long, animate: Boolean) {
        var changed = false
        for (i in quick.indices.reversed()) {
            val p = quick[i]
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
        val p = quick.removeAt(index)
        p.token = null
        p.key = null
        quickPool.addLast(p)
    }

    private fun showClassic(rect: RectF, label: String) {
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

    private fun hideClassic(delayMs: Long) {
        removeCallbacks(hidePreviewRunnable)
        // Posted even with no delay: a new finger's press right after keeps the preview up and just moves it.
        postDelayed(hidePreviewRunnable, delayMs.coerceAtLeast(0L))
    }

    fun showPopup(cells: List<RectF>, labels: List<String>, selected: Int) {
        popupCells = cells
        popupLabels = labels.map(::drawableText)
        popupSelected = selected
        popupAnimator?.cancel()
        if (animStyle == PopupAnim.QUICK) {
            popupProgress = 1f // Quick: the long-press popup is there at once (AOSP more-keys fade-in 0 ms)
        } else {
            popupAnimator = animate(popupProgress, 1f, animMs * 16L / 10L, { popupProgress = it })
        }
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
        // Quick: fades out in 100 ms at the default 70 (AOSP more-keys fade-out); the others shrink and fade.
        val outMs = if (animStyle == PopupAnim.QUICK) animMs * 10L / 7L else animMs * 11L / 10L
        popupAnimator = animate(popupProgress, 0f, outMs, { popupProgress = it }) {
            popupCells = emptyList()
            popupLabels = emptyList()
        }
    }

    fun hideAll() {
        removeCallbacks(hidePreviewRunnable)
        removeCallbacks(quickTick)
        previewAnimator?.cancel()
        popupAnimator?.cancel()
        previewProgress = 0f
        popupProgress = 0f
        previewRect = null
        classicHeld.clear()
        for (i in quick.indices.reversed()) recycle(i)
        popupCells = emptyList()
        popupLabels = emptyList()
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = false

    override fun onDraw(canvas: Canvas) {
        drawQuick(canvas)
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

    /** Draws every Quick preview at its point in time and books the next frame it needs. */
    private fun drawQuick(canvas: Canvas) {
        if (quick.isEmpty()) return
        val now = AnimationUtils.currentAnimationTimeMillis()
        val showMs = showMs()
        val dismissMs = dismissMs()
        var moving = false
        var wakeAt = Long.MAX_VALUE
        var i = 0
        while (i < quick.size) {
            val p = quick[i]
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
            canvas.drawRoundRect(r, quickCorner, quickCorner, bgPaint)
            textRect.set(r.left, r.top, r.right, p.textBottom)
            drawCentered(canvas, p.label, textRect, p.textSize, 1f)
            canvas.restore()
            i++
        }
        removeCallbacks(quickTick)
        if (moving) {
            postInvalidateOnAnimation()
        } else if (wakeAt != Long.MAX_VALUE) {
            postDelayed(quickTick, (wakeAt - now).coerceAtLeast(1L))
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
