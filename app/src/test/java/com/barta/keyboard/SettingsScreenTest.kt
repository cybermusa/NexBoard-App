package com.barta.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import com.barta.keyboard.settings.FatSlider
import com.barta.keyboard.settings.KeyboardSettings
import com.barta.keyboard.settings.KeyboardStyle
import com.barta.keyboard.settings.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h873dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenTest {

    private fun launch(): SettingsActivity {
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        idle()
        return a
    }

    private fun idle() {
        repeat(5) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) }
    }

    private fun all(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    private fun shown(a: SettingsActivity) = all(a.window.decorView).filter { it.isShown }

    private fun texts(a: SettingsActivity) = shown(a).filterIsInstance<TextView>().map { it.text.toString() }

    private fun tap(a: SettingsActivity, label: String) {
        var v: View = shown(a).filterIsInstance<TextView>().first { it.text.toString() == label }
        while (!v.hasOnClickListeners()) v = v.parent as View
        v.performClick()
        idle()
    }

    private fun shot(a: SettingsActivity, name: String) {
        val root = a.window.decorView
        val w = root.width
        val h = root.height
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val small = Bitmap.createScaledBitmap(bitmap, w / 2, h / 2, true)
        File("build/shots").mkdirs()
        File("build/shots/$name.png").outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun drag(v: View, dx: Float, dy: Float) {
        val t = SystemClock.uptimeMillis()
        val x = v.width * 0.3f
        val y = v.height / 2f
        fun send(action: Int, px: Float, py: Float) {
            val e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, px, py, 0)
            v.dispatchTouchEvent(e)
            e.recycle()
        }
        send(MotionEvent.ACTION_DOWN, x, y)
        for (i in 1..10) send(MotionEvent.ACTION_MOVE, x + dx * i / 10, y + dy * i / 10)
        send(MotionEvent.ACTION_UP, x + dx, y + dy)
        idle()
    }

    @Test
    fun homeWhenActive() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val id = app.packageName + "/com.barta.keyboard.ime.BartaImeService"
        val info = android.view.inputmethod.InputMethodInfo(app.packageName, "com.barta.keyboard.ime.BartaImeService", "NexBoard", null)
        shadowOf(app.getSystemService(android.view.inputmethod.InputMethodManager::class.java))
            .setEnabledInputMethodInfoList(com.google.common.collect.ImmutableList.of(info))
        android.provider.Settings.Secure.putString(app.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD, id)
        val a = launch()
        assertTrue("Keyboard is active" in texts(a))
        assertTrue(texts(a).containsAll(listOf("Appearance & layout", "Keys", "Text correction", "Voice & AI")))
        assertTrue(all(a.window.decorView).none { it is com.barta.keyboard.keyboard.KeyboardView })
        shot(a, "1-home")
        val scroll = shown(a).filterIsInstance<android.widget.ScrollView>().first()
        scroll.scrollTo(0, 100000)
        idle()
        assertTrue("Advanced" in texts(a))
        shot(a, "11-bottom")
    }

    @Test
    fun homeAndEveryPage() {
        val a = launch()
        val pages = listOf(
            "Appearance & layout" to "2-appearance",
            "Keys" to "3-keys",
            "Text correction" to "4-text",
            "Voice & AI" to "5-voice",
            "Clipboard" to "6-clipboard",
            "Backup & sync" to "7-backup",
            "Advanced" to "8-advanced",
        )
        for ((label, name) in pages) {
            val b = launch()
            tap(b, label)
            shot(b, name)
        }
    }

    @Test
    fun appearanceControlsWork() {
        val a = launch()
        val prefs = KeyboardSettings.prefs(a)
        prefs.edit().clear().commit()
        tap(a, "Appearance & layout")
        assertEquals(KeyboardStyle.MATERIAL, KeyboardSettings.load(a).style)

        for (label in listOf("Spelling fix", "Letter symbols", "Always Enter")) {
            val before = KeyboardSettings.load(a)
            tap(a, label)
            assertTrue(label, before != KeyboardSettings.load(a))
        }
        val row = KeyboardSettings.load(a).materialNumberRow
        tap(a, "Number row")
        assertEquals(!row, KeyboardSettings.load(a).materialNumberRow)

        tap(a, "Navy")
        assertEquals(KeyboardStyle.DEFAULT, KeyboardSettings.load(a).style)
        assertTrue(texts(a).containsAll(listOf("Hide hints", "Large number row")))
        assertTrue("Letter symbols" !in texts(a))
        for (label in listOf("Hide hints", "Large number row")) {
            val before = KeyboardSettings.load(a)
            tap(a, label)
            assertTrue(label, before != KeyboardSettings.load(a))
        }
        shot(a, "9-navy")

        tap(a, "Compact")
        assertEquals(68, KeyboardSettings.load(a).heightPortrait)
        assertEquals(68, KeyboardSettings.load(a).heightLandscape)

        val slider = shown(a).filterIsInstance<FatSlider>().first()
        drag(slider, 0f, 200f)
        assertEquals("scrolling must not change it", 68, KeyboardSettings.load(a).heightPortrait)
        drag(slider, slider.width * 0.3f, 0f)
        val moved = KeyboardSettings.load(a).heightPortrait
        assertTrue("slid right: $moved", moved in 80..100)
        assertEquals(moved, slider.value)
    }

    @Test
    fun searchFiltersTheListAndBringsItBack() {
        val a = launch()
        val search = all(a.window.decorView).first { it.contentDescription == a.getString(R.string.emoji_search_short) }
        search.performClick()
        idle()
        val field = shown(a).filterIsInstance<EditText>().first()
        field.setText("clip")
        idle()
        assertTrue("Voice & AI" !in texts(a))
        assertTrue("Clipboard" in texts(a))
        shot(a, "10-search")
        search.performClick()
        idle()
        assertTrue("Voice & AI" in texts(a))
    }
}
