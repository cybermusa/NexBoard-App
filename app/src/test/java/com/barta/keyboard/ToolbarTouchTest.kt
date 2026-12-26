package com.barta.keyboard

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import com.barta.keyboard.settings.KeyboardStyle
import com.barta.keyboard.keyboard.KeyboardTheme
import com.barta.keyboard.toolbar.ToolbarButton
import com.barta.keyboard.toolbar.ToolbarView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ToolbarTouchTest {
    private val clicks = mutableListOf<ToolbarButton>()
    private var order = ToolbarView.DEFAULT_ORDER
    private lateinit var bar: ToolbarView
    private var down = 0L

    private fun setUp(style: KeyboardStyle) {
        clicks.clear()
        order = ToolbarView.DEFAULT_ORDER
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        bar = ToolbarView(activity, KeyboardTheme.of(activity, style), { b, _ -> clicks += b }, { _, _ -> }, { }, { },
            onOrderChanged = { order = it })
        activity.setContentView(bar, ViewGroup.LayoutParams(700, 100))
        layout()
    }

    private fun layout() {
        bar.measure(MeasureSpec.makeMeasureSpec(700, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY))
        bar.layout(0, 0, 700, 100)
    }

    /** Centre of the middle slot [index] (0..4), in the toolbar's own coordinates. */
    private fun centre(index: Int): Pair<Float, Float> {
        val area = bar.buttonArea
        var v: View = area.getChildAt(index)
        var x = v.width / 2f
        var y = v.height / 2f
        while (v !== bar) {
            x += v.left
            y += v.top
            v = v.parent as View
        }
        return x to y
    }

    private fun send(action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) down = now
        val e = MotionEvent.obtain(down, now, action, x, y, 0)
        bar.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun pause(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun press(index: Int, ms: Long, end: Int = MotionEvent.ACTION_UP) {
        val (x, y) = centre(index)
        send(MotionEvent.ACTION_DOWN, x, y)
        pause(ms)
        send(end, x, y)
        pause(500)
    }

    private fun styles(test: () -> Unit) = KeyboardStyle.values().forEach { setUp(it); test() }

    @Test fun quickTapClicksOnce() = styles {
        ToolbarView.DEFAULT_ORDER.forEachIndexed { i, b ->
            clicks.clear()
            press(i, 60)
            assertEquals(listOf(b), clicks)
        }
    }

    @Test fun slowPressStillClicks() = styles {
        ToolbarView.DEFAULT_ORDER.forEachIndexed { i, b ->
            for (ms in longArrayOf(300, 600, 1500)) {
                clicks.clear()
                press(i, ms)
                assertEquals(listOf(b), clicks)
            }
        }
    }

    @Test fun cancelledPressDoesNotClick() = styles {
        press(1, 600, MotionEvent.ACTION_CANCEL)
        assertEquals(emptyList<ToolbarButton>(), clicks)
    }

    private fun drag(from: Int, to: Int, backAgain: Boolean = false) {
        val (x0, y) = centre(from)
        val slot = bar.buttonArea.getChildAt(from).width.toFloat()
        send(MotionEvent.ACTION_DOWN, x0, y)
        pause(400)
        var x = x0
        fun slide(target: Float) {
            while (x != target) {
                x = if (target > x) minOf(x + slot / 5, target) else maxOf(x - slot / 5, target)
                send(MotionEvent.ACTION_MOVE, x, y)
                layout()
                pause(20)
            }
        }
        slide(x0 + (to - from) * slot)
        if (backAgain) slide(x0)
        send(MotionEvent.ACTION_UP, x, y)
        pause(500)
    }

    @Test fun dragGoesAllTheWayRightAndLeft() = styles {
        val first = ToolbarView.DEFAULT_ORDER.first()
        drag(0, 4)
        assertEquals(ToolbarView.DEFAULT_ORDER.drop(1) + first, order)
        drag(4, 0)
        assertEquals(ToolbarView.DEFAULT_ORDER, order)
        assertEquals(emptyList<ToolbarButton>(), clicks)
    }

    @Test fun dragThereAndBackDoesNotClick() = styles {
        drag(1, 3, backAgain = true)
        assertEquals(ToolbarView.DEFAULT_ORDER, order)
        assertEquals(emptyList<ToolbarButton>(), clicks)
    }
}
