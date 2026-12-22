package com.barta.keyboard.settings

import android.Manifest
import android.app.Dialog
import android.content.Intent
import android.content.IntentSender
import android.content.SharedPreferences
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnNextLayout
import com.barta.keyboard.R
import com.barta.keyboard.backup.SyncJob
import com.barta.keyboard.suggest.TextLearner
import com.barta.keyboard.suggest.UserDictionary
import com.barta.keyboard.update.Release
import com.barta.keyboard.update.UpdateJob
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The settings screen (spec Part E; one screen since v0.7.3): title, status, the groups, which
 * open in place, and a test field pinned at the bottom. The keyboard comes up only when the user
 * taps that field (v0.7.4); it then stays while settings change, so every change is seen on it.
 * The activity only hosts: rows are built by [SettingsRows], groups by [SettingsPages].
 */
class SettingsActivity : AppCompatActivity(), SettingsHost {

    override lateinit var prefs: SharedPreferences
    override lateinit var rows: SettingsRows
    override lateinit var backup: BackupController
    override lateinit var update: UpdateController
    private lateinit var scroll: ScrollView
    private lateinit var testField: EditText
    private val groups = LinkedHashMap<SettingsGroup, SettingsRows.Group>()
    private var open: SettingsGroup? = null
    private var keyboardUp = false
    /** This screen was only built again (phone turned, dark mode). */
    private var turned = false
    /** The keyboard was up when a dialog took the focus: bring it back afterwards. */
    private var keyboardWasUp = false
    private var reportText: String? = null
    /** Barta itself opened what covers this screen (file picker, installer, browser): coming back is no new visit. */
    private var ownTrip = false
    private var updatePopup: Dialog? = null

    /** Back closes the open group first. */
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeGroup()
    }

    /** Learn from a text file (spec D8): the system file picker. */
    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::learnFromFile) }

    private val saveFile = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val text = reportText
        if (uri != null && text != null) {
            val saved = runCatching {
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            }.isSuccess
            Toast.makeText(this, if (saved) R.string.report_saved else R.string.report_save_failed, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = KeyboardSettings.prefs(this)
        rows = SettingsRows(this, prefs)
        backup = BackupController(this, rows)
        update = UpdateController(this)
        update.onOffer = ::offerUpdate
        turned = savedInstanceState != null
        SyncJob.update(this)
        UpdateJob.schedule(this)
        reportText = savedInstanceState?.getString(STATE_REPORT)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@SettingsActivity, R.color.settings_background))
            // Takes the first focus, so the test field does not open the keyboard by itself.
            isFocusableInTouchMode = true
            defaultFocusHighlightEnabled = false // else a real keyboard's first key tints the whole page
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(rows.dp(16), rows.dp(16), rows.dp(16), rows.dp(16))
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(testBar())
        setContentView(root)

        SettingsPages.top(this, content)
        for (g in SettingsGroup.entries) {
            val view = rows.Group(g.icon, g.title, g.summary, g.color) { SettingsPages.fill(g, this, it) }
            view.onTap { if (open == g) closeGroup() else openGroup(g, animate = true) }
            groups[g] = view
            content.addView(view.card)
        }
        SettingsPages.version(this, content)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            val grew = bars.bottom > v.paddingBottom
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            // A higher keyboard must not hide the slider that is making it higher.
            val row = rows.changedRow
            if (grew && row != null && row.isAttachedToWindow) {
                // Only after the new padding is laid out is the row known to be covered.
                v.doOnNextLayout { v.post { row.requestRectangleOnScreen(Rect(0, 0, row.width, row.height), true) } }
            }
            keyboardUp = insets.isVisible(WindowInsetsCompat.Type.ime())
            insets
        }
        onBackPressedDispatcher.addCallback(this, back)
        // Just started: the word counts are 0 until the dictionary is read.
        UserDictionary.get(this).afterLoading { runOnUiThread { if (!isDestroyed) refresh() } }

        val saved = savedInstanceState?.getString(STATE_GROUP)
        SettingsGroup.entries.firstOrNull { it.name == saved }?.let { openGroup(it, animate = false) }
    }

    /** The test field, like a message box right above the keyboard. */
    private fun testBar(): LinearLayout {
        testField = EditText(this).apply {
            id = R.id.settings_test_field
            hint = getString(R.string.test_field_hint)
            // Like a chat box: sentence capitals and new lines, so auto-caps can be tried here.
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setTextColor(rows.textColor)
            setHintTextColor(rows.subColor)
            textSize = 16f
            maxLines = 3
            background = GradientDrawable().apply {
                cornerRadius = rows.dp(12).toFloat()
                setColor(ContextCompat.getColor(this@SettingsActivity, R.color.settings_raised))
            }
            setPadding(rows.dp(16), rows.dp(10), rows.dp(16), rows.dp(10))
        }
        return LinearLayout(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@SettingsActivity, R.color.settings_card))
            setPadding(rows.dp(12), rows.dp(8), rows.dp(12), rows.dp(8))
            addView(testField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_GROUP, open?.name)
        outState.putString(STATE_REPORT, reportText)
    }

    private fun openGroup(group: SettingsGroup, animate: Boolean) {
        val view = groups.getValue(group)
        open?.let { old ->
            if (animate) holdInPlace(view.card)
            groups.getValue(old).close(animate)
        }
        open = group
        rows.changedRow = null
        back.isEnabled = true
        view.open(animate) { bringIntoView(view.card) }
    }

    /** While the group above closes, the scroll position takes up its height: the tapped header stays under the finger. */
    private fun holdInPlace(card: View) {
        val at = card.top - scroll.scrollY
        val until = SystemClock.uptimeMillis() + SettingsRows.EXPAND_MS + 50
        scroll.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (SystemClock.uptimeMillis() > until) scroll.viewTreeObserver.removeOnPreDrawListener(this)
                else scroll.scrollBy(0, card.top - scroll.scrollY - at)
                return true
            }
        })
    }

    private fun closeGroup() {
        open?.let { groups.getValue(it).close(animate = true) }
        open = null
        back.isEnabled = false
    }

    /** Scrolls so the open group starts at the top, unless all of it already shows. */
    private fun bringIntoView(card: View) {
        if (open?.let { groups[it]?.card } !== card) return
        val whole = card.top >= scroll.scrollY && card.bottom <= scroll.scrollY + scroll.height
        if (!whole) scroll.smoothScrollTo(0, card.top - rows.dp(8))
    }

    /** Brings the keyboard back on the test field after a dialog closed it. */
    private fun showKeyboard() {
        if (!keyboardUp) WindowCompat.getInsetsController(window, testField).show(WindowInsetsCompat.Type.ime())
    }

    /** Every visit to the settings looks for a new Barta; turning the phone is no new visit. */
    override fun onStart() {
        super.onStart()
        if (!ownTrip && !turned) update.arrived()
        turned = false
    }

    override fun onResume() {
        super.onResume()
        ownTrip = false
        refresh()
    }

    override fun onDestroy() {
        updatePopup?.dismiss()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        super.startActivityForResult(intent, requestCode, options)
        ownTrip = true
    }

    /** Google's own window for Drive. */
    @Suppress("DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun startIntentSenderForResult(
        intent: IntentSender, requestCode: Int, fillInIntent: Intent?, flagsMask: Int, flagsValues: Int, extraFlags: Int, options: Bundle?,
    ) {
        super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options)
        ownTrip = true
    }

    /** A new version was found: a popup, closed with its X. The card at the top stays. */
    private fun offerUpdate(release: Release) {
        if (updatePopup?.isShowing == true) return
        updatePopup = SettingsPages.updatePopup(this, this, release) { scroll.post { scroll.scrollTo(0, 0) } }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            // The keyboard picker is a dialog: refresh when it closes.
            refresh()
            if (keyboardWasUp && testField.hasFocus()) scroll.post { showKeyboard() }
            keyboardWasUp = false
        } else {
            keyboardWasUp = keyboardUp
        }
    }

    private fun refresh() = rows.refreshAll()

    override fun saveReport(text: String) {
        reportText = text
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        runCatching { saveFile.launch("barta_typing_report_$day.txt") }
            .onFailure { Toast.makeText(this, R.string.report_save_failed, Toast.LENGTH_SHORT).show() }
    }

    override fun requestMicPermission() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
        }
    }

    override fun pickTextFileToLearn() {
        runCatching { pickFile.launch(arrayOf("text/plain")) }
            .onFailure { Toast.makeText(this, R.string.pref_learn_file_failed, Toast.LENGTH_SHORT).show() }
    }

    /**
     * Reads the file off the main thread, splits it into words and pairs and learns them in one
     * transaction. The text is not kept. Runs even while learning is paused: the user started it.
     */
    private fun learnFromFile(uri: Uri) {
        val size = contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        } ?: -1L
        if (size > MAX_LEARN_BYTES) {
            Toast.makeText(this, R.string.pref_learn_file_too_big, Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, R.string.pref_learn_file_working, Toast.LENGTH_SHORT).show()
        val app = applicationContext
        Thread {
            val text = runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    val bytes = input.readNBytesCompat(MAX_LEARN_BYTES + 1)
                    if (bytes.size > MAX_LEARN_BYTES) null else String(bytes, Charsets.UTF_8)
                }
            }.getOrNull()
            if (text == null) {
                runOnUiThread { Toast.makeText(app, R.string.pref_learn_file_failed, Toast.LENGTH_LONG).show() }
                return@Thread
            }
            UserDictionary.get(app).learnBatch(TextLearner.extract(text)) { n ->
                runOnUiThread {
                    Toast.makeText(app, getString(R.string.pref_learn_file_done, n), Toast.LENGTH_LONG).show()
                    refresh()
                }
            }
        }.start()
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (out.size() < limit) {
            val n = read(buf, 0, minOf(buf.size, limit - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    companion object {
        private const val REQUEST_MIC = 1
        private const val STATE_GROUP = "group"
        private const val STATE_REPORT = "report"
        private const val MAX_LEARN_BYTES = 5 * 1024 * 1024
    }
}
