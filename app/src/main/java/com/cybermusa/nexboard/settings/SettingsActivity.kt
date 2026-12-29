package com.cybermusa.nexboard.settings

import android.Manifest
import android.app.Dialog
import android.content.Intent
import android.content.IntentSender
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnNextLayout
import androidx.core.widget.doAfterTextChanged
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.backup.SyncJob
import com.cybermusa.nexboard.suggest.TextLearner
import com.cybermusa.nexboard.suggest.UserDictionary
import com.cybermusa.nexboard.update.Release
import com.cybermusa.nexboard.update.UpdateJob
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pixel Expressive (Android 16) settings screen: a clean home page with segmented category cards
 * and live search, plus dedicated slide-in sub-pages for each settings group.
 */
class SettingsActivity : AppCompatActivity(), SettingsHost {

    override lateinit var prefs: SharedPreferences
    override lateinit var rows: SettingsRows
    override lateinit var backup: BackupController
    override lateinit var update: UpdateController

    private lateinit var root: LinearLayout
    private lateinit var homePage: LinearLayout
    private lateinit var homeScroll: ScrollView
    private lateinit var clearSearchBtn: ImageButton
    private lateinit var searchField: EditText
    private lateinit var emptySearchView: TextView
    private lateinit var subPage: LinearLayout
    private lateinit var subTitle: TextView
    private lateinit var subScroll: ScrollView
    private lateinit var subContent: LinearLayout

    private val groupItems = LinkedHashMap<SettingsGroup, View>()
    private lateinit var groupsBox: LinearLayout
    private var subRefreshers: List<() -> Unit> = emptyList()
    private var open: SettingsGroup? = null
    private var searchOpen = false
    /** The theme this screen was built in. */
    private var style = KeyboardStyle.CLEAR
    /** This screen was only built again (phone turned, dark mode). */
    private var turned = false
    private var reportText: String? = null
    /** NexBoard itself opened what covers this screen (file picker, installer, browser): coming back is no new visit. */
    private var ownTrip = false
    private var updatePopup: Dialog? = null

    /** Back closes the open sub-page first, then search if active. */
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            when {
                open != null -> closeGroup()
                searchOpen -> closeSearch()
            }
        }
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
        style = KeyboardSettings.load(this).style
        setTheme(SettingsColors.appTheme(this, style))
        super.onCreate(savedInstanceState)
        prefs = KeyboardSettings.prefs(this)
        rows = SettingsRows(this, prefs)
        // Another theme chosen: this screen takes its colours too.
        rows.refreshers += { if (KeyboardSettings.load(this).style != style && !isFinishing) root.post { recreate() } }
        backup = BackupController(this, rows)
        update = UpdateController(this)
        update.onOffer = ::offerUpdate
        turned = savedInstanceState != null
        SyncJob.update(this)
        UpdateJob.schedule(this)
        reportText = savedInstanceState?.getString(STATE_REPORT)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rows.colors.page()
            // Takes the first focus, so the test field does not open the keyboard by itself.
            isFocusableInTouchMode = true
            defaultFocusHighlightEnabled = false // else a real keyboard's first key tints the whole page
        }

        val pageContainer = FrameLayout(this)
        homePage = buildHomePage()
        subPage = buildSubPage()
        pageContainer.addView(homePage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        pageContainer.addView(subPage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        root.addView(pageContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        rows.colors.dress(this)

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
            insets
        }
        onBackPressedDispatcher.addCallback(this, back)
        // Just started: the word counts are 0 until the dictionary is read.
        UserDictionary.get(this).afterLoading { runOnUiThread { if (!isDestroyed) refresh() } }

        val saved = savedInstanceState?.getString(STATE_GROUP)
        SettingsGroup.entries.firstOrNull { it.name == saved }?.let { openGroup(it, animate = false) }
    }

    private fun buildHomePage(): LinearLayout {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // The name, and the search field under it.
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = rows.dp(64)
            setPadding(rows.dp(20), rows.dp(14), rows.dp(20), rows.dp(6))
        }
        topBar.addView(
            rows.text(getString(R.string.app_name), 32f, rows.textColor, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        page.addView(topBar)

                searchField = EditText(this).apply {
            hint = getString(R.string.settings_search_hint)
            setTextColor(rows.textColor)
            setHintTextColor(rows.subColor)
            textSize = 15f
            isSingleLine = true
            background = null
            setPadding(rows.dp(12), rows.dp(10), rows.dp(8), rows.dp(10))
            doAfterTextChanged {
                clearSearchBtn.visibility = if (it.isNullOrEmpty()) View.INVISIBLE else View.VISIBLE
                filterGroups(it?.toString().orEmpty())
            }
            setOnFocusChangeListener { _, focused ->
                if (focused) searchOpen = true
                updateBackState()
            }
        }
        clearSearchBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_close)
            imageTintList = ColorStateList.valueOf(rows.subColor)
            contentDescription = getString(R.string.update_close)
            rows.ripple(this, borderless = true)
            visibility = View.INVISIBLE
            setOnClickListener { searchField.setText("") }
        }
        val searchPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rows.rounded(rows.colors.card, 16)
            foreground = rows.edge(16)
            setPadding(rows.dp(14), 0, rows.dp(4), 0)
            minimumHeight = rows.dp(48)
            addView(
                ImageView(this@SettingsActivity).apply {
                    setImageResource(R.drawable.ic_key_search)
                    imageTintList = ColorStateList.valueOf(rows.textColor)
                },
                LinearLayout.LayoutParams(rows.dp(20), rows.dp(20)),
            )
            addView(searchField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(clearSearchBtn, LinearLayout.LayoutParams(rows.dp(42), rows.dp(42)))
        }
        val searchBarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(rows.dp(16), rows.dp(4), rows.dp(16), rows.dp(8))
            addView(searchPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        page.addView(searchBarContainer)

        val homeContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(rows.dp(16), rows.dp(4), rows.dp(16), rows.dp(16))
        }
        SettingsPages.top(this, homeContent)

        groupsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (g in SettingsGroup.entries) {
            groupItems[g] = rows.groupTile(g.icon, g.title, g.summary) { openGroup(g, animate = true) }
        }
        placeTiles(groupItems.values)
        homeContent.addView(groupsBox)

        emptySearchView = rows.text(getString(R.string.settings_search_empty), 14f, rows.subColor).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, rows.dp(24), 0, rows.dp(24))
        }
        homeContent.addView(emptySearchView)

        SettingsPages.version(this, homeContent)

        homeScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(homeContent)
        }
        page.addView(homeScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return page
    }

    private fun buildSubPage(): LinearLayout {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = rows.dp(56)
            setPadding(rows.dp(8), rows.dp(8), rows.dp(16), rows.dp(4))
        }
        val backBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            imageTintList = ColorStateList.valueOf(rows.textColor)
            contentDescription = getString(R.string.ai_back)
            round(this)
            setOnClickListener { closeGroup() }
        }
        subTitle = rows.text("", 20f, rows.textColor, bold = true).apply {
            gravity = Gravity.CENTER
        }
        topBar.addView(backBtn, LinearLayout.LayoutParams(rows.dp(46), rows.dp(46)).apply { marginStart = rows.dp(8) })
        topBar.addView(subTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // As wide as the back button, so the title sits in the middle.
        topBar.addView(View(this), LinearLayout.LayoutParams(rows.dp(46), rows.dp(46)))
        page.addView(topBar)

        subContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(rows.dp(16), rows.dp(4), rows.dp(16), rows.dp(16))
        }
        subScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(subContent)
        }
        page.addView(subScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return page
    }

    /** A button in a filled circle. */
    private fun round(button: View) {
        button.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(rows.colors.card)
        }
        button.clipToOutline = true
        rows.foregroundRipple(button)
    }

    private fun closeSearch() {
        searchOpen = false
        searchField.setText("")
        root.requestFocus()
        WindowCompat.getInsetsController(window, searchField).hide(WindowInsetsCompat.Type.ime())
        updateBackState()
    }

    private fun filterGroups(rawQuery: String) {
        val q = rawQuery.trim().lowercase(Locale.ROOT)
        val found = groupItems.filterKeys { g ->
            val hay = "${getString(g.title)} ${getString(g.summary)} ${groupKeywords(g)}".lowercase(Locale.ROOT)
            q.isEmpty() || hay.contains(q)
        }
        placeTiles(found.values)
        emptySearchView.visibility = if (found.isEmpty()) View.VISIBLE else View.GONE
    }

    /** Lays [tiles] out two to a line. */
    private fun placeTiles(tiles: Collection<View>) {
        groupItems.values.forEach { (it.parent as? ViewGroup)?.removeView(it) }
        groupsBox.removeAllViews()
        groupsBox.addView(rows.tileGrid(*tiles.toTypedArray()))
    }

    private fun groupKeywords(g: SettingsGroup): String = when (g) {
        SettingsGroup.LAYOUT -> "theme color colour glass clear blur ember lime frost copper mint graphite gold peacock peach sky material navy number row symbols bangla phonetic height letter size enter"
        SettingsGroup.KEYS -> "long press popup vibration haptic sound space bar cursor"
        SettingsGroup.TEXT -> "suggestions personalized next word dictionary learned words removed words learn file clear"
        SettingsGroup.VOICE_AI -> "microphone voice typing gemini api key model fallback style writing"
        SettingsGroup.CLIPBOARD -> "clipboard copied history keep hour day week forever"
        SettingsGroup.BACKUP -> "backup restore password google drive sync daily"
        SettingsGroup.ADVANCED -> "tap log typing report reset defaults"
    }

    private fun updateBackState() {
        back.isEnabled = open != null || searchOpen
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_GROUP, open?.name)
        outState.putString(STATE_REPORT, reportText)
    }

    private fun openGroup(group: SettingsGroup, animate: Boolean) {
        homePage.animate().cancel()
        subPage.animate().cancel()

        if (subRefreshers.isNotEmpty()) {
            rows.refreshers.removeAll(subRefreshers)
            subRefreshers = emptyList()
        }
        subContent.removeAllViews()
        val before = rows.refreshers.size
        SettingsPages.fill(group, this, subContent)
        subRefreshers = rows.refreshers.drop(before)

        subTitle.setText(if (group == SettingsGroup.LAYOUT) R.string.tile_layout_title else group.title)
        subScroll.scrollTo(0, 0)
        open = group
        rows.changedRow = null
        updateBackState()

        if (!animate) {
            homePage.visibility = View.GONE
            subPage.visibility = View.VISIBLE
            subPage.alpha = 1f
            subPage.translationX = 0f
        } else {
            homePage.visibility = View.GONE
            subPage.visibility = View.VISIBLE
            subPage.translationX = rows.dp(28).toFloat()
            subPage.alpha = 0f
            subPage.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(220L)
                .setInterpolator(PAGE_EASE)
                .start()
        }
    }

    private fun closeGroup() {
        if (open == null) return
        homePage.animate().cancel()
        subPage.animate().cancel()

        open = null
        rows.changedRow = null
        updateBackState()

        if (subRefreshers.isNotEmpty()) {
            rows.refreshers.removeAll(subRefreshers)
            subRefreshers = emptyList()
        }

        homePage.visibility = View.VISIBLE
        homePage.translationX = -rows.dp(14).toFloat()
        homePage.alpha = 0f
        homePage.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(200L)
            .setInterpolator(PAGE_EASE)
            .start()

        subPage.animate()
            .translationX(rows.dp(24).toFloat())
            .alpha(0f)
            .setDuration(160L)
            .setInterpolator(PAGE_EASE)
            .withEndAction {
                if (open == null) {
                    subPage.visibility = View.GONE
                    subContent.removeAllViews()
                }
            }
            .start()
    }

    /** Every visit to the settings looks for a new NexBoard; turning the phone is no new visit. */
    override fun onStart() {
        super.onStart()
        update.shown()
        if (!ownTrip && !turned) update.arrived()
        turned = false
    }

    override fun onResume() {
        super.onResume()
        ownTrip = false
        refresh()
    }

    override fun onDestroy() {
        update.closed()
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
        updatePopup = SettingsPages.updatePopup(this, this, release) {
            if (open != null) closeGroup()
            homeScroll.post { homeScroll.scrollTo(0, 0) }
        }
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
        }
    }

    private fun refresh() = rows.refreshAll()

    override fun saveReport(text: String) {
        reportText = text
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        runCatching { saveFile.launch("nexboard_typing_report_$day.txt") }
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
        private val PAGE_EASE = PathInterpolator(0.2f, 0f, 0f, 1f)
    }
}
