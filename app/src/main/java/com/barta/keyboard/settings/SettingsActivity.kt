package com.barta.keyboard.settings

import android.Manifest
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.barta.keyboard.R
import com.barta.keyboard.suggest.TextLearner
import com.barta.keyboard.suggest.UserDictionary

/**
 * The settings screen (spec Part E): a main page listing the groups, and one page per group.
 * The activity only hosts: rows are built by [SettingsRows], pages by [SettingsPages].
 */
class SettingsActivity : AppCompatActivity(), SettingsHost {

    override lateinit var prefs: SharedPreferences
    override lateinit var rows: SettingsRows
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var topTitle: TextView
    private var page = SettingsPage.MAIN

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = openPage(SettingsPage.MAIN)
    }

    /** Learn from a text file (spec D8): the system file picker. */
    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::learnFromFile) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = KeyboardSettings.prefs(this)
        rows = SettingsRows(this, prefs)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@SettingsActivity, R.color.settings_background))
        }
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(rows.dp(4), 0, rows.dp(16), 0)
        }
        topBar.addView(
            ImageButton(this).apply {
                setImageResource(R.drawable.ic_back)
                imageTintList = ColorStateList.valueOf(rows.textColor)
                background = null
                contentDescription = getString(R.string.settings_back)
                setOnClickListener { openPage(SettingsPage.MAIN) }
            },
            LinearLayout.LayoutParams(rows.dp(48), rows.dp(48)),
        )
        topTitle = rows.text("", 20f, rows.textColor).apply { setPadding(rows.dp(8), 0, 0, 0) }
        topBar.addView(topTitle)
        root.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rows.dp(56)))

        scroll = ScrollView(this).apply { isFillViewport = true }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(rows.dp(16), rows.dp(16), rows.dp(16), rows.dp(24))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        onBackPressedDispatcher.addCallback(this, back)

        val saved = savedInstanceState?.getString(STATE_PAGE)
        openPage(SettingsPage.entries.firstOrNull { it.name == saved } ?: SettingsPage.MAIN)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PAGE, page.name)
    }

    override fun openPage(page: SettingsPage) {
        this.page = page
        rows.refreshers.clear()
        content.removeAllViews()
        SettingsPages.build(page, this, content)
        val main = page == SettingsPage.MAIN
        topBar.visibility = if (main) View.GONE else View.VISIBLE
        topTitle.text = if (main) "" else getString(page.title)
        back.isEnabled = !main
        scroll.scrollTo(0, 0)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The keyboard picker is a dialog: refresh when it closes.
        if (hasFocus) refresh()
    }

    private fun refresh() = rows.refreshers.toList().forEach { it() }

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
        private const val STATE_PAGE = "page"
        private const val MAX_LEARN_BYTES = 5 * 1024 * 1024
    }
}
