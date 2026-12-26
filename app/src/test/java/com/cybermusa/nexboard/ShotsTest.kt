package com.cybermusa.nexboard

import android.app.Activity
import android.content.ClipData
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import com.cybermusa.nexboard.clipboard.ClipboardHistory
import com.cybermusa.nexboard.ime.NexBoardImeService
import com.cybermusa.nexboard.settings.KeyboardSettings
import com.cybermusa.nexboard.settings.SettingsActivity
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h873dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShotsTest {

    private val app get() = RuntimeEnvironment.getApplication()

    private fun idle() {
        repeat(6) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) }
    }

    private fun all(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()

    private fun save(bitmap: Bitmap, name: String) {
        File("build/shots").mkdirs()
        File("build/shots/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun keyboard(name: String, night: Boolean, prefs: Map<String, Any>, open: Int? = null, clips: List<String> = emptyList(), tile: String? = null, symbols: Boolean = false) {
        try {
            RuntimeEnvironment.setQualifiers(if (night) "+night" else "+notnight")
            KeyboardSettings.prefs(app).edit().clear().apply {
                for ((k, v) in prefs) if (v is Boolean) putBoolean(k, v) else putString(k, v as String)
            }.commit()
            val history = ClipboardHistory.get(app)
            clips.forEachIndexed { i, t -> history.add(ClipData.newPlainText("c$i", t)) }
            val service = Robolectric.buildService(NexBoardImeService::class.java).create().get()
            val root = service.onCreateInputView()
            val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
            activity.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
            runCatching { service.onStartInputView(info, false) }.onFailure { println("start $name: $it") }
            idle()
            if (open != null) {
                all(root).first { it.contentDescription == app.getString(open) }.performClick()
                idle()
            }
            if (tile != null) {
                var v: View = all(root).filterIsInstance<TextView>().first { it.text.toString() == tile }
                while (!v.hasOnClickListeners()) v = v.parent as View
                v.performClick()
                idle()
            }
            if (symbols) {
                val keys = all(root).filterIsInstance<com.cybermusa.nexboard.keyboard.KeyboardView>().first()
                val t = android.os.SystemClock.uptimeMillis()
                for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                    keys.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 30, action, keys.width * 0.07f, keys.height - 40f, 0))
                    idle()
                }
            }
            val w = root.width
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            root.layout(0, 0, w, root.measuredHeight)
            idle()
            val bitmap = Bitmap.createBitmap(w, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            println("shot $name ${bitmap.width}x${bitmap.height}")
            save(bitmap, name)
        } catch (e: Throwable) {
            println("FAIL $name: $e")
            e.stackTrace.take(8).forEach { println("   $it") }
        }
    }

    private val english = mapOf<String, Any>(KeyboardSettings.LANGUAGE_ID to "en")

    @Test fun k1() = keyboard("kb-material-light", false, english)
    @Test fun k2() = keyboard("kb-material-dark", true, english + (KeyboardSettings.MATERIAL_NUMBER_ROW to true))
    @Test fun k3() = keyboard("kb-navy", true, english + (KeyboardSettings.STYLE to "DEFAULT"))
    @Test fun k4() = keyboard("kb-bangla", true, mapOf(KeyboardSettings.STYLE to "DEFAULT", KeyboardSettings.LANGUAGE_ID to "bn_probhat", KeyboardSettings.BANGLA_TYPING to "PROBHAT"))
    @Test fun p1() = keyboard("panel-emoji", true, english, R.string.toolbar_menu, tile = "Emoji")
    @Test fun p2() = keyboard(
        "panel-clipboard", true, english, R.string.toolbar_clipboard,
        listOf("See you at 5 pm", "আগামীকাল সকালে দেখা হবে", "https://github.com/cybermusa/NexBoard-App", "Thank you so much!"),
    )
    @Test fun p3() = keyboard("panel-edit", true, english, R.string.toolbar_text_edit)
    @Test fun p4() = keyboard("panel-menu", true, english, R.string.toolbar_menu)
    @Test fun p5() = keyboard("panel-numpad", true, english, R.string.toolbar_menu, tile = "Number pad")
    @Test fun p7() = keyboard("kb-symbols", true, english, symbols = true)
    @Test fun p6() = keyboard("panel-ai", true, english, R.string.toolbar_ai)

    private fun settings(name: String, label: String?) {
        RuntimeEnvironment.setQualifiers("+notnight")
        KeyboardSettings.prefs(app).edit().clear().commit()
        val id = app.packageName + "/com.cybermusa.nexboard.ime.NexBoardImeService"
        val info = android.view.inputmethod.InputMethodInfo(app.packageName, "com.cybermusa.nexboard.ime.NexBoardImeService", "NexBoard", null)
        shadowOf(app.getSystemService(android.view.inputmethod.InputMethodManager::class.java))
            .setEnabledInputMethodInfoList(com.google.common.collect.ImmutableList.of(info))
        android.provider.Settings.Secure.putString(app.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD, id)
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        idle()
        if (label != null) {
            var v: View = all(a.window.decorView).filterIsInstance<TextView>().first { it.isShown && it.text.toString() == label }
            while (!v.hasOnClickListeners()) v = v.parent as View
            v.performClick()
            idle()
        }
        val root = a.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        save(bitmap, name)
    }

    @Test fun s1() = settings("settings-home", null)
    @Test fun s2() = settings("settings-appearance", "Appearance & layout")
    @Test fun s3() = settings("settings-voice", "Voice & AI")

    @Test fun icon() {
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val d = app.getDrawable(R.mipmap.ic_launcher_round)!!
        d.setBounds(0, 0, 256, 256)
        d.draw(Canvas(bitmap))
        save(bitmap, "icon")
    }
}
