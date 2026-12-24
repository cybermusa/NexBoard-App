package com.barta.keyboard.settings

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
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.FrameLayout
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnNextLayout
import androidx.core.widget.doAfterTextChanged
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
 * Pixel Expressive (Android 16) settings screen: a clean home page with segmented category cards
 * and live search, dedicated slide-in sub-pages for each settings group, and a live test field
 * pinned at the bottom so keyboard changes can be tried immediately from any page.
 */
class SettingsActivity : AppCompatActivity(), SettingsHost {

    override lateinit var prefs: SharedPreferences
    override lateinit var rows: SettingsRows
    override lateinit var backup: BackupController
    override lateinit var update: UpdateController

    private lateinit var root: LinearLayout
    private lateinit var homePage: LinearLayout
    private lateinit var homeScroll: ScrollView
    private lateinit var searchBarContainer: LinearLayout
    private lateinit var searchField: EditText
    private lateinit var emptySearchView: TextView
    private lateinit var subPage: LinearLayout
    private lateinit var subTitle: TextView
    private lateinit var subScroll: ScrollView
    private lateinit var subContent: LinearLayout
    private lateinit var testField: EditText

    private val groupItems = LinkedHashMap<SettingsGroup, SettingsRows.ExpressiveItem>()
    private var subRefreshers: List<() -> Unit> = emptyList()
    private var open: SettingsGroup? = null
    private var searchOpen = false
    private var keyboardUp = false
    /** This screen was only built again (phone turned, dark mode). */
    private var turned = false
    /** The keyboard was up when a dialog took the focus: bring it back afterwards. */
    private var keyboardWasUp = false
    private var reportText: String? = null
    /** Barta itself opened what covers this screen (file picker, installer, browser): coming back is no new visit. */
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

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@SettingsActivity, R.color.settings_background))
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
        root.addView(testBar())
        setContentView(root)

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

    private fun buildHomePage(): LinearLayout {
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Top App Bar: NexBoard title + Search action button
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = rows.dp(56)
            setPadding(rows.dp(20), rows.dp(8), rows.dp(8), rows.dp(4))
        }
        topBar.addView(
            rows.text(getString(R.string.app_name), 24f, rows.textColor, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val searchBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_key_search)
            imageTintList = ColorStateList.valueOf(rows.textColor)
            contentDescription = getString(R.string.emoji_search_short)
            rows.ripple(this, borderless = true)
            setOnClickListener { if (searchOpen) closeSearch() else openSearch() }
        }
        topBar.addView(searchBtn, LinearLayout.LayoutParams(rows.dp(48), rows.dp(48)))
        page.addView(topBar)

        // Collapsible pill search bar
        searchField = EditText(this).apply {
            hint = getString(R.string.settings_search_hint)
            setTextColor(rows.textColor)
            setHintTextColor(rows.subColor)
            textSize = 15f
            isSingleLine = true
            background = null
            setPadding(rows.dp(16), rows.dp(10), rows.dp(8), rows.dp(10))
            doAfterTextChanged { filterGroups(it?.toString().orEmpty()) }
        }
        val clearSearchBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_close)
            imageTintList = ColorStateList.valueOf(rows.subColor)
            contentDescription = getString(R.string.update_close)
            rows.ripple(this, borderless = true)
            setOnClickListener {
                if (searchField.text.isNotEmpty()) searchField.setText("") else closeSearch()
            }
        }
        val searchPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = rows.dp(24).toFloat()
                setColor(ContextCompat.getColor(this@SettingsActivity, R.color.settings_raised))
            }
            addView(searchField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(clearSearchBtn, LinearLayout.LayoutParams(rows.dp(42), rows.dp(42)))
        }
        searchBarContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(rows.dp(16), rows.dp(4), rows.dp(16), rows.dp(8))
            addView(searchPill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        page.addView(searchBarContainer)

        val homeContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(rows.dp(16), rows.dp(4), rows.dp(16), rows.dp(16))
        }
        SettingsPages.top(this, homeContent)

        val groupsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (g in SettingsGroup.entries) {
            val item = rows.expressiveGroupRow(g.icon, g.title, g.summary) { openGroup(g, animate = true) }
            groupItems[g] = item
            groupsBox.addView(item.card)
        }
        updateSegmentedCorners()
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
            rows.ripple(this, borderless = true)
            setOnClickListener { closeGroup() }
        }
        subTitle = rows.text("", 20f, rows.textColor, bold = true).apply {
            setPadding(rows.dp(8), 0, 0, 0)
        }
        topBar.addView(backBtn, LinearLayout.LayoutParams(rows.dp(48), rows.dp(48)))
        topBar.addView(subTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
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

    /** The test field, styled as a Material 3 pill right above the keyboard. */
    private fun testBar(): LinearLayout {
        testField = EditText(this).apply {
            id = R.id.settings_test_field
            hint = getString(R.string.test_field_hint)
            // Like a chat box: sentence capitals and new lines, so auto-caps can be tried here.
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setTextColor(rows.textColor)
            setHintTextColor(rows.subColor)
            textSize = 15f
            maxLines = 3
            background = GradientDrawable().apply {
                cornerRadius = rows.dp(24).toFloat()
                setColor(ContextCompat.getColor(this@SettingsActivity, R.color.settings_raised))
            }
            setPadding(rows.dp(18), rows.dp(11), rows.dp(18), rows.dp(11))
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@SettingsActivity, R.color.settings_background))
        }
        wrap.addView(
            View(this).apply { setBackgroundColor(ContextCompat.getColor(this@SettingsActivity, R.color.settings_divider)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rows.dp(1)),
        )
        val inner = LinearLayout(this).apply {
            setPadding(rows.dp(14), rows.dp(8), rows.dp(14), rows.dp(10))
            addView(testField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        wrap.addView(inner)
        return wrap
    }

    private fun openSearch() {
        searchOpen = true
        searchBarContainer.visibility = View.VISIBLE
        searchField.requestFocus()
        WindowCompat.getInsetsController(window, searchField).show(WindowInsetsCompat.Type.ime())
        updateBackState()
    }

    private fun closeSearch() {
        searchOpen = false
        searchField.setText("")
        searchBarContainer.visibility = View.GONE
        root.requestFocus()
        WindowCompat.getInsetsController(window, searchField).hide(WindowInsetsCompat.Type.ime())
        updateBackState()
    }

    private fun filterGroups(rawQuery: String) {
        val q = rawQuery.trim().lowercase(Locale.ROOT)
        var visibleCount = 0
        for ((g, item) in groupItems) {
            val hay = buildString {
                append(getString(g.title))
                append(' ')
                append(getString(g.summary))
                append(' ')
                append(groupKeywords(g))
            }.lowercase(Locale.ROOT)
            val match = q.isEmpty() || hay.contains(q)
            item.card.visibility = if (match) View.VISIBLE else View.GONE
            if (match) visibleCount++
        }
        updateSegmentedCorners()
        emptySearchView.visibility = if (visibleCount == 0) View.VISIBLE else View.GONE
    }

    private fun updateSegmentedCorners() {
        val visible = groupItems.values.filter { it.card.visibility == View.VISIBLE }
        val lastIdx = visible.lastIndex
        visible.forEachIndexed { index, item ->
            item.setPosition(isFirst = index == 0, isLast = index == lastIdx)
        }
    }

    private fun groupKeywords(g: SettingsGroup): String = when (g) {
        SettingsGroup.LAYOUT -> "theme material navy number row symbols bangla phonetic height letter size enter"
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

        subTitle.setText(group.title)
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
            if (keyboardWasUp && testField.hasFocus()) root.post { showKeyboard() }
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
        private val PAGE_EASE = PathInterpolator(0.2f, 0f, 0f, 1f)
    }
}
