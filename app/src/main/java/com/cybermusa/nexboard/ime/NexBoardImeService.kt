package com.cybermusa.nexboard.ime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import android.inputmethodservice.InputMethodService
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.ExtractedTextRequest
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.util.Log
import android.widget.Toast
import com.cybermusa.nexboard.clipboard.ClipboardHistory
import com.cybermusa.nexboard.emoji.EmojiData
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.keyboard.Key
import com.cybermusa.nexboard.keyboard.KeyCode
import com.cybermusa.nexboard.keyboard.KeyboardPage
import com.cybermusa.nexboard.keyboard.KeyboardTheme
import com.cybermusa.nexboard.keyboard.GlassDrawable
import com.cybermusa.nexboard.keyboard.KeyboardView
import com.cybermusa.nexboard.keyboard.LayoutFactory
import com.cybermusa.nexboard.keyboard.PopupOverlayView
import com.cybermusa.nexboard.keyboard.ShiftState
import com.cybermusa.nexboard.language.BanglaPhonetic
import com.cybermusa.nexboard.language.EnglishLanguage
import com.cybermusa.nexboard.language.InputLanguage
import com.cybermusa.nexboard.language.LanguageRegistry
import com.cybermusa.nexboard.panel.AiPanelView
import com.cybermusa.nexboard.panel.AiSource
import com.cybermusa.nexboard.panel.ClipboardPanelView
import com.cybermusa.nexboard.panel.EditPadView
import com.cybermusa.nexboard.panel.EmojiPanelView
import com.cybermusa.nexboard.panel.EmojiSearchBar
import com.cybermusa.nexboard.panel.KeyAreaLayout
import com.cybermusa.nexboard.panel.MenuPanelView
import com.cybermusa.nexboard.panel.MoreSuggestionsView
import com.cybermusa.nexboard.panel.PanelActions
import com.cybermusa.nexboard.panel.VoicePanelView
import com.cybermusa.nexboard.settings.KeyboardSettings
import com.cybermusa.nexboard.settings.SettingsActivity
import com.cybermusa.nexboard.suggest.SmartTouch
import com.cybermusa.nexboard.suggest.Suggester
import com.cybermusa.nexboard.suggest.TextShortcuts
import com.cybermusa.nexboard.suggest.WordContext
import com.cybermusa.nexboard.suggest.WordText
import com.cybermusa.nexboard.toolbar.ToolbarButton
import com.cybermusa.nexboard.toolbar.ToolbarView
import com.cybermusa.nexboard.update.AppUpdate
import com.cybermusa.nexboard.update.UpdateJob
import java.util.Locale

/**
 * The NexBoard keyboard.
 *
 * Where later phases plug in:
 * - Languages: each [InputLanguage] in [LanguageRegistry] (English, Bangla Probhat, Bangla typed
 *   with English letters); the space-bar swipe cycles through the ones chosen in the settings.
 *   For the last one [phonetic] holds the word being typed, shown as composing text; every other
 *   edit, panel or cursor move ends that word first ([endPhonetic]).
 * - Toolbar pages (3): [ToolbarView] buttons open panels (emoji, clipboard, text-edit pad) that
 *   cover [keyboardView] inside [keyArea], at the same height. Emoji search types on the English
 *   keys, into [EmojiSearchBar] shown in place of the toolbar.
 * - Voice and AI (4): the mic and ✨ buttons open [VoicePanelView] and [AiPanelView]; they talk
 *   to the AI through `ai.AiProvider` and insert with [insertText] / [replaceAiSource], so Undo
 *   covers them. Off in password fields.
 * - Suggestions (5): [refreshSuggestions] fills the toolbar's 3-slot strip from `suggest.Suggester`
 *   (built-in word lists + the user's learned words); [learnCurrentWord] learns only where
 *   [learningOn] (never in password fields).
 * - Sync (6): runs from the settings activity / a WorkManager job, not from this service.
 */
open class NexBoardImeService : InputMethodService(), KeyboardView.Listener, PanelActions,
    SharedPreferences.OnSharedPreferenceChangeListener {

    private enum class Panel { NONE, EDIT, CLIPBOARD, EMOJI, VOICE, AI, MORE, MENU }

    private lateinit var settings: KeyboardSettings
    private lateinit var theme: KeyboardTheme
    private lateinit var feedback: KeyFeedback

    private var inputRoot: InputRootView? = null
    private var keyboardView: KeyboardView? = null
    private var keyArea: KeyAreaLayout? = null
    private var topBar: FrameLayout? = null
    private var toolbar: ToolbarView? = null
    private var searchBar: EmojiSearchBar? = null
    private var editPad: EditPadView? = null
    private var clipboardPanel: ClipboardPanelView? = null
    private var emojiPanel: EmojiPanelView? = null
    private var voicePanel: VoicePanelView? = null
    private var aiPanel: AiPanelView? = null
    private var morePanel: MoreSuggestionsView? = null
    private var menuPanel: MenuPanelView? = null

    // Suggestions (phase 5).
    private lateinit var suggester: Suggester
    private val mainHandler = Handler(Looper.getMainLooper())
    private val refreshRunnable = Runnable { refreshSuggestions() }
    private var suggestions: List<String> = emptyList()
    private var pendingEmailOrPhone: String? = null
    /** Suggestions are worked out on this thread (spec B1/D1); a newer request drops older results. */
    private val suggestThread = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "NexBoardSuggest") }
    private var suggestGeneration = 0
    /** The toggle hid the strip; it comes back when the typed word changes. */
    private var hiddenForPrefix: String? = null
    private var hasSelection = false
    private var selStart = -1
    private var selEnd = -1
    /** Changes with every new text box, so a late AI result never lands in the wrong one. */
    private var fieldToken = 0

    private var panel = Panel.NONE
    private var emojiSearch: String? = null
    private val undoHistory = UndoHistory()
    /** The text before the cursor, kept by NexBoard so typing does not read the app on every key (spec B7). */
    private val textCache = TextCache()
    /** Takes the Undo snapshot while idle, not on the key press (spec B6). */
    private val undoPrepare = Runnable { undoHistory.prepare(currentInputConnection) }
    private lateinit var clipboard: ClipboardHistory
    private var clipboardManager: ClipboardManager? = null
    private var offeredClipId: Long = -1L
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { captureClip() }

    private var language: InputLanguage = LanguageRegistry.all.first()
    /** The Bangla word being typed with English letters. */
    private val phonetic = PhoneticWord()
    /** The last word a space or full stop put right, so ⌫ straight after it brings the typed one back. */
    private var lastFix: PhoneticFix? = null
    private var page = KeyboardPage.ALPHA
    private var shift = ShiftState.OFF
    private var lastShiftTapAt = 0L
    /** Numpad digit grid: Bangla (from the toolbar) or English (number and phone fields). */
    private var numpadBangla = false
    private var editor = EditorState.NONE

    /** [learn]: taking it back means the typed word is meant, so it is remembered (autocorrect). */
    private class PhoneticFix(val typed: String, val inserted: String, val learn: Boolean = false)

    // Autocorrect and text shortcuts.
    private lateinit var shortcuts: TextShortcuts
    /** The word ⌫ just brought back: it is left alone the next time it ends. */
    private var keptWord: String? = null
    /** Words the user brought back from autocorrect: never corrected again while the keyboard runs. */
    private val neverCorrect = HashSet<String>()

    // Space-bar cursor state.
    private var cursorText: CharSequence? = null
    private var cursorBase = 0
    private var cursorPos = 0
    private var cursorActive = false

    override fun onCreate() {
        super.onCreate()
        settings = KeyboardSettings.load(this)
        theme = KeyboardTheme.of(this, settings.style)
        feedback = KeyFeedback(this)
        language = LanguageRegistry.current(settings)
        KeyboardSettings.prefs(this).registerOnSharedPreferenceChangeListener(this)
        clipboard = ClipboardHistory.get(this)
        suggester = Suggester(this)
        shortcuts = TextShortcuts(this)
        clipboardManager = (getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager)?.also {
            it.addPrimaryClipChangedListener(clipListener)
        }
        UpdateJob.schedule(this)
        // Read the emoji list early, so the emoji panel opens at once.
        Thread { EmojiData.load(applicationContext) }.start()
    }

    override fun onDestroy() {
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        KeyboardSettings.prefs(this).unregisterOnSharedPreferenceChangeListener(this)
        feedback.release()
        mainHandler.removeCallbacks(refreshRunnable)
        suggestThread.shutdownNow()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- views

    /**
     * Builds the keyboard again when its theme changed: another choice in the settings, the phone's
     * light / dark switch, or new wallpaper colours. True when it did.
     */
    private fun updateTheme(): Boolean {
        if (keyboardView == null || KeyboardTheme.of(this, settings.style) == theme) return false
        setInputView(onCreateInputView())
        return true
    }

    override fun onCreateInputView(): View {
        settings = KeyboardSettings.load(this)
        theme = KeyboardTheme.of(this, settings.style)
        val root = InputRootView(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (theme.seeThrough) {
                background = GlassDrawable(theme)
                clipToOutline = true
            } else {
                setBackgroundColor(theme.background)
            }
            roomDp = theme.shape.navigationRoom
        }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val top = FrameLayout(this)
        val bar = ToolbarView(
            this,
            theme,
            ::onToolbarButton,
            ::onSuggestionTap,
            ::onMoreSuggestions,
            ::removeSuggestion,
            initialOrder = ToolbarView.parseOrder(settings.toolbarOrder),
            onOrderChanged = ::saveToolbarOrder,
        )
        top.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val search = EmojiSearchBar(this, theme, onBack = ::endEmojiSearch, onPick = ::pickSearchedEmoji, feedback = ::keyFeedback, onClear = { emojiSearch = ""; showSearchBar() })
        search.visibility = View.GONE
        top.addView(search, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        column.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(theme.shape.toolbarHeight)))

        val area = KeyAreaLayout(this)
        val kv = KeyboardView(this).apply {
            listener = this@NexBoardImeService
            theme = this@NexBoardImeService.theme
            setPadding(dp(2), 0, dp(2), dp(4))
            languageNameFor = { dir -> neighbour(dir).spaceBarName }
        }
        area.addView(kv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(area, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val overlay = PopupOverlayView(this).apply { theme = this@NexBoardImeService.theme }
        root.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.content = column
        root.overlay = overlay
        kv.overlay = overlay

        // Keep the keys above the navigation bar when the window is drawn behind it (Android 15+);
        // the theme's background then fills the area under the system's hide-keyboard button.
        // All system bars, not only navigationBars(): the bar Android draws inside the keyboard
        // window (hide and switch-keyboard buttons) can be reported as a caption bar. See InputRootView.
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()).bottom
            val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val cutout = if (landscape) insets.getInsets(WindowInsetsCompat.Type.displayCutout()) else null
            root.setSafeInsets(cutout?.left ?: 0, cutout?.right ?: 0, bottom)
            insets
        }

        inputRoot = root
        keyboardView = kv
        keyArea = area
        topBar = top
        toolbar = bar
        searchBar = search
        editPad = null
        clipboardPanel = null
        emojiPanel = null
        voicePanel?.stopAll()
        aiPanel?.stopAll()
        voicePanel = null
        aiPanel = null
        morePanel = null
        menuPanel = null
        panel = Panel.NONE
        emojiSearch = null
        applySettingsToView()
        rebuildLayout()
        return root
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val root = inputRoot ?: return
        val decorH = window?.window?.decorView?.height ?: return
        if (root.height > 0 && decorH >= root.height && !isFullscreenMode) {
            val top = decorH - root.height
            outInsets.contentTopInsets = top
            outInsets.visibleTopInsets = top
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        if (!restarting) flushPendingEmailOrPhone()
        super.onStartInput(attribute, restarting)
        if (!restarting) fieldToken++
    }

    override fun onFinishInput() {
        flushPendingEmailOrPhone()
        super.onFinishInput()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        settings = KeyboardSettings.load(this)
        updateTheme()
        toolbar?.setOrder(ToolbarView.parseOrder(settings.toolbarOrder))
        feedback.refresh()
        editor = EditorState.from(info)
        endPhonetic()
        lastFix = null
        language = LanguageRegistry.current(settings)
        if (language.phonetic) suggestThread.execute { suggester.prepareSounds() }
        if (settings.smartTouch) Thread { suggester.prepareTouch() }.start()
        if (emojiSearch != null) {
            emojiSearch = null
            showSearchBar()
        }
        if (!restarting) {
            toolbar?.showUpdateDot(AppUpdate.known(this) != null)
            page = if (editor.isNumeric) KeyboardPage.NUMPAD else KeyboardPage.ALPHA
            // Number and phone fields usually accept only English digits.
            numpadBangla = false
            shift = ShiftState.OFF
            undoHistory.clear()
            emojiSearch = null
            showPanel(Panel.NONE)
        }
        showSearchBar()
        captureClip()
        maybeShowRecentPastePill()
        selStart = info?.initialSelStart ?: -1
        selEnd = info?.initialSelEnd ?: -1
        hasSelection = info != null && info.initialSelStart != info.initialSelEnd
        textCache.reset(info?.initialSelStart ?: -1, info?.initialSelEnd ?: -1)
        hiddenForPrefix = null
        scheduleRefresh()
        colourNavigationBar()
        inputRoot?.requestApplyInsets()
        applySettingsToView()
        rebuildLayout()
        updateAutoCaps()
    }

    private fun colourNavigationBar() {
        val w = window.window ?: return
        @Suppress("DEPRECATION")
        w.navigationBarColor = when {
            // Android 15+ draws the keyboard's own background there.
            theme.seeThrough && Build.VERSION.SDK_INT >= 35 -> Color.TRANSPARENT
            theme.clear -> theme.tint
            else -> theme.background
        }
        w.isNavigationBarContrastEnforced = !theme.seeThrough
        if (theme.seeThrough) w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val blurs = theme.clear && Build.VERSION.SDK_INT >= 31 && getSystemService(WindowManager::class.java).isCrossWindowBlurEnabled
        if (Build.VERSION.SDK_INT >= 31) w.setBackgroundBlurRadius(if (blurs) dp(BLUR_DP) else 0)
        (inputRoot?.background as? GlassDrawable)?.blurred = blurs
        WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightNavigationBars = theme.light
    }

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        if (emojiSearch != null && !configChange) {
            exitEmojiSearchToKeyboard()
        }
        return super.onShowInputRequested(flags, configChange)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        flushPendingEmailOrPhone()
        keyboardView?.cancelAllPointers()
        endCursorMode()
        endPhonetic()
        // Never keep recording, or keep a request going, once the keyboard is hidden.
        if (panel == Panel.VOICE || panel == Panel.AI || panel == Panel.MORE) showPanel(Panel.NONE)
        mainHandler.removeCallbacks(refreshRunnable)
        mainHandler.removeCallbacks(undoPrepare)
        suggestGeneration++
        suggestions = emptyList()
        toolbar?.clearQuickPill()
        toolbar?.showSuggestions(suggestions)
        if (emojiSearch != null) {
            emojiSearch = null
            showSearchBar()
        }
        super.onFinishInputView(finishingInput)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (updateTheme()) colourNavigationBar()
        applySettingsToView()
        rebuildLayout()
        inputRoot?.requestApplyInsets()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        val old = settings
        settings = KeyboardSettings.load(this)
        val next = LanguageRegistry.current(settings)
        if (next != language) endPhonetic()
        language = next
        if (next.phonetic) suggestThread.execute { suggester.prepareSounds() }
        // A language change from our own space-bar swipe has already rebuilt the keys.
        toolbar?.setOrder(ToolbarView.parseOrder(settings.toolbarOrder))
        menuPanel?.refresh()
        if (old.copy(languageId = settings.languageId, toolbarOrder = settings.toolbarOrder) == settings) return
        if (keyboardView != null) {
            if (updateTheme()) colourNavigationBar()
            applySettingsToView()
            rebuildLayout()
        }
    }

    private fun applySettingsToView() {
        val kv = keyboardView ?: return
        kv.settings = settings
        kv.logTaps = settings.logTaps && !editor.isPassword
        kv.overlay?.animMs = settings.popupAnimMs
        val sysDm = Resources.getSystem().displayMetrics
        val dm = resources.displayMetrics
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val sysHdp = sysDm.heightPixels / sysDm.density
        val percent = (if (landscape) settings.heightLandscape else settings.heightPortrait).coerceIn(50, 130)
        val userScale = percent / 80f
        val effectiveRows = when {
            !settings.showNumberRow -> 4.0f
            theme.material -> 4.53f
            settings.largeNumberRow -> 4.85f
            else -> 4.60f
        }
        // Key-area height from system displayMetrics, clamped to ~210-270dp (Portrait) and ~150-190dp (Landscape),
        // then scaled by user height preset/slider with safe bounds.
        val baseKeysDp = if (landscape) {
            (sysHdp * 0.40f).coerceIn(150f, 190f)
        } else {
            val share = if (settings.showNumberRow) 0.295f else 0.265f
            (sysHdp * share).coerceIn(210f, 270f)
        }
        val targetKeysDp = (baseKeysDp * userScale).coerceIn(
            if (landscape) 125f else 170f,
            if (landscape) 220f else 310f,
        )
        kv.rowHeightPx = (targetKeysDp / effectiveRows) * dm.density
        kv.invalidate()
    }

    private fun rebuildLayout() {
        val kv = keyboardView ?: return
        val enterAsEmoji = !settings.alwaysShowEnter && editor.isChatField
        val lang = activeLanguage
        kv.setKeyboardLayout(LayoutFactory.build(lang, page, settings, enterAsEmoji, numpadBangla))
        kv.spaceBarName = if (theme.material) lang.nativeName else lang.spaceBarName
        val chosen = LanguageRegistry.chosen(settings)
        kv.languageNames = chosen.map { it.nativeName }
        kv.languageIndex = chosen.indexOf(lang)
        kv.enterIcon = editor.enterIcon
        kv.shiftState = shift
    }

    /** Emoji search always types on the English letters, and so do passwords and emails when Bangla is typed with them. */
    private val activeLanguage: InputLanguage
        get() = if (emojiSearch != null || (language.phonetic && !editor.phoneticAllowed)) EnglishLanguage else language

    private fun neighbour(direction: Int) = LanguageRegistry.neighbour(LanguageRegistry.chosen(settings), language, direction)

    private fun setPage(newPage: KeyboardPage) {
        if (page == newPage) return
        page = newPage
        rebuildLayout()
        if (page == KeyboardPage.ALPHA) updateAutoCaps()
    }

    private fun setShift(state: ShiftState) {
        shift = state
        keyboardView?.shiftState = state
    }

    // ---------------------------------------------------------------- KeyboardView.Listener

    override fun smartLetter(hit: Char, near: List<Char>): Char {
        if (!settings.smartTouch || page != KeyboardPage.ALPHA || emojiSearch != null || !editor.suggestionsAllowed) return hit
        val byLetters = activeLanguage.phonetic
        val prefix = when {
            byLetters -> phonetic.letters
            activeLanguage.id == "en" -> currentWordContext()?.prefix.orEmpty()
            else -> return hit
        }
        if (!prefix.all { it in 'a'..'z' || it in 'A'..'Z' }) return hit
        return SmartTouch.pick(prefix.lowercase(), hit, near) { suggester.touchWeight(it, byLetters) }
    }

    override fun onKeyPressFeedback(key: Key) {
        val kv = keyboardView ?: return
        feedback.onKeyPress(kv, key, settings)
    }

    override fun onKeyTap(key: Key, text: String) {
        toolbar?.clearQuickPill()
        if (emojiSearch != null && onSearchKey(key, text)) return
        val fixed = lastFix
        lastFix = null
        when (key.code) {
            KeyCode.CHAR -> {
                undoHistory.beforeEdit(currentInputConnection, UndoHistory.Kind.TYPING)
                if (!typePhonetic(text)) {
                    if (text.length == 1 && shouldFinishWordBefore(text[0])) finishWord(text)
                    commitText(text)
                }
                if (shift == ShiftState.ON) setShift(ShiftState.OFF)
            }
            KeyCode.SPACE -> {
                finishWord(" ")
                undoHistory.beforeEdit(currentInputConnection, UndoHistory.Kind.TYPING, isSpace = true)
                commitText(" ")
            }
            KeyCode.TAB -> commitText("\t")
            KeyCode.DELETE -> {
                pendingEmailOrPhone = null
                undoHistory.beforeEdit(currentInputConnection, UndoHistory.Kind.DELETE)
                if (!deletePhonetic() && !takeBackFix(fixed)) deleteBackward()
            }
            KeyCode.ENTER -> {
                // What Enter sends is what the text box shows; only a new line puts the word right.
                if (editor.enterAction == null && editor.isMultiLine) finishWord("\n") else learnCurrentWord()
                handleEnter()
            }
            KeyCode.SHIFT -> onShiftTap()
            KeyCode.TO_ALPHA -> setPage(KeyboardPage.ALPHA)
            KeyCode.TO_SYMBOLS -> setPage(KeyboardPage.SYMBOLS)
            KeyCode.TO_SYMBOLS_2 -> setPage(KeyboardPage.SYMBOLS_2)
            KeyCode.NUMPAD_DIGITS -> {
                numpadBangla = !numpadBangla
                rebuildLayout()
            }
            KeyCode.EMOJI -> showEmojiPanel()
            KeyCode.TO_NUMPAD -> openNumpad(bangla = false)
            KeyCode.SPACER -> Unit
        }
        scheduleRefresh()
    }

    override fun onShiftLongPress() {
        if (cycleSelectedTextCase()) return
        setShift(ShiftState.LOCKED)
        lastShiftTapAt = 0L
    }

    /** English x / c / v held: Cut / Copy / Paste (paste and cut can be undone). */
    override fun onKeyLongAction(key: Key) {
        if (key.longAction == 0) return
        Log.d(KEYS_TAG, "long-press ${key.label}: action ${key.longAction}")
        contextAction(key.longAction)
        scheduleRefresh()
    }

    /** Swipe left from ⌫: delete the whole field; one Undo brings it back. */
    override fun onDeleteSwipe() {
        deleteAll(fromSwipe = true)
        scheduleRefresh()
    }

    override fun onSpaceSwipe(direction: Int) {
        switchLanguage(neighbour(direction))
    }

    override fun onLanguagePicked(index: Int) {
        LanguageRegistry.chosen(settings).getOrNull(index)?.let(::switchLanguage)
    }

    private fun switchLanguage(next: InputLanguage) {
        if (emojiSearch != null || next == language) return
        endPhonetic()
        language = next
        setShift(ShiftState.OFF)
        KeyboardSettings.prefs(this).edit().putString(KeyboardSettings.LANGUAGE_ID, next.id).apply()
        rebuildLayout()
        updateAutoCaps()
    }

    /** The numpad; when it already shows these digits, back to letters. The toolbar's 123 opens Bangla digits. */
    private fun openNumpad(bangla: Boolean = false) {
        showPanel(Panel.NONE)
        if (page == KeyboardPage.NUMPAD && numpadBangla == bangla) {
            setPage(KeyboardPage.ALPHA)
        } else {
            numpadBangla = bangla
            if (page == KeyboardPage.NUMPAD) rebuildLayout() else setPage(KeyboardPage.NUMPAD)
        }
        updateToolbarActive()
    }

    override fun onSpaceCursorStart() {
        val ic = currentInputConnection ?: return
        endPhonetic()
        textCache.invalidate()
        cursorActive = true
        val request = ExtractedTextRequest().apply { hintMaxChars = 100_000 }
        val extracted = ic.getExtractedText(request, 0)
        if (extracted?.text != null && extracted.selectionEnd >= 0) {
            cursorText = extracted.text
            cursorBase = extracted.startOffset
            cursorPos = extracted.selectionEnd
        } else {
            cursorText = null
        }
    }

    override fun onSpaceCursorMove(steps: Int) {
        if (!cursorActive) return
        val ic = currentInputConnection ?: return
        val text = cursorText
        if (text != null) {
            val next = TextEditing.moveByCodePoints(text, cursorPos, steps)
            if (next != cursorPos) {
                cursorPos = next
                ic.setSelection(cursorBase + next, cursorBase + next)
            }
        } else {
            // The app does not share its text: fall back to arrow keys.
            val code = if (steps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
            repeat(kotlin.math.abs(steps)) { sendDownUpKeyEvents(code) }
        }
    }

    override fun onSpaceCursorEnd() {
        endCursorMode()
        updateAutoCaps()
    }

    private fun endCursorMode() {
        cursorActive = false
        cursorText = null
    }

    // ---------------------------------------------------------------- editing

    /** A letter of a Bangla word typed with English letters. False: [text] is typed as it is. */
    private fun typePhonetic(text: String): Boolean {
        val c = text.singleOrNull() ?: return false
        if (!activeLanguage.phonetic || page != KeyboardPage.ALPHA) return false
        if (!BanglaPhonetic.isLetter(c) && !(phonetic.isActive && BanglaPhonetic.isMark(c))) return false
        val ic = currentInputConnection ?: return true
        val before = if (phonetic.isActive) null else textCache.before(ic)?.lastOrNull()
        val was = phonetic.shown.length
        showPhonetic(was, phonetic.add(c, before))
        return true
    }

    /** ⌫ in that word: back to how it was some letters ago. False when no such word is being typed. */
    private fun deletePhonetic(): Boolean {
        val was = phonetic.shown.length
        if (was == 0) return false
        showPhonetic(was, phonetic.removeLast())
        return true
    }

    /** Puts [text] in the text box in place of the [was] characters shown for the word so far. */
    private fun showPhonetic(was: Int, text: String) {
        currentInputConnection?.setComposingText(text, 1)
        if (hasSelection) textCache.invalidate() else textCache.replaced(was, text)
        afterEdit()
    }

    /** The word typed with English letters is done: it is plain text from now on. */
    private fun endPhonetic() {
        if (!phonetic.isActive) return
        phonetic.clear()
        currentInputConnection?.finishComposingText()
    }

    /**
     * A space, a new line or punctuation ([end]) follows the word being typed: it is put right when
     * it was typed with English letters and is no Bangla word (জাব → যাব), and learned.
     */
    private fun finishWord(end: String) {
        val kept = keptWord
        keptWord = null
        if (expandShortcut(end, kept)) return
        val typed = phonetic.shown
        if (typed.isEmpty()) {
            autoCorrect(end, kept)
            return learnCurrentWord()
        }
        val word = if (editor.phoneticAllowed) suggester.soundFix(typed, phonetic.letters) else null
        if (word != null && settings.phoneticFix) {
            showPhonetic(typed.length, word)
            lastFix = PhoneticFix(typed, word + end)
        }
        endPhonetic()
        // With "put right" off, a spelling that is no word is not worth remembering.
        if (word == null || settings.phoneticFix) learnCurrentWord()
    }

    /** The word just finished is a text shortcut: its whole text takes its place. */
    private fun expandShortcut(end: String, kept: String?): Boolean {
        if (editor.isPassword || editor.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        // In email and link fields only a space or a new line expands: a full stop is part of the address.
        if (end != " " && end != "\n" && (end !in WORD_ENDS || !editor.phoneticAllowed)) return false
        val ic = currentInputConnection ?: return false
        if (hasSelection || inMiddleOfWord(ic)) return false
        val shown = phonetic.shown
        // On the phonetic Bangla keys the shortcut is in the English letters, not in the Bangla shown.
        val typed = if (shown.isNotEmpty()) phonetic.letters else
            textCache.before(ic)?.takeLastWhile { !it.isWhitespace() }?.toString() ?: return false
        if (typed == kept) return false
        val text = shortcuts.expansion(typed) ?: return false
        undoHistory.beforeEdit(ic, UndoHistory.Kind.BIG)
        val length = if (shown.isNotEmpty()) shown.length else typed.length
        endPhonetic()
        replaceBeforeCursor(ic, length, text)
        lastFix = PhoneticFix(typed, text + end)
        return true
    }

    /** English only: puts a slip in the word just finished right. ⌫ straight after takes it back. */
    private fun autoCorrect(end: String, kept: String?) {
        if (!settings.autoCorrect || end !in WORD_ENDS || hasSelection || !autoCorrectAllowed()) return
        val ic = currentInputConnection ?: return
        val context = currentWordContext() ?: return
        val typed = context.prefix
        if (typed.isEmpty() || typed == kept || typed.lowercase() in neverCorrect) return
        val fixed = suggester.autoCorrection(typed, context.previous) ?: return
        if (inMiddleOfWord(ic)) return
        undoHistory.beforeEdit(ic, UndoHistory.Kind.BIG)
        replaceBeforeCursor(ic, typed.length, fixed)
        lastFix = PhoneticFix(typed, fixed + end, learn = true)
    }

    /** Plain English text: not passwords, emails, links, names, addresses or fields that want no suggestions. */
    private fun autoCorrectAllowed(): Boolean {
        val variation = editor.inputType and InputType.TYPE_MASK_VARIATION
        return activeLanguage.id == "en" && editor.phoneticAllowed &&
            editor.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0 &&
            variation != InputType.TYPE_TEXT_VARIATION_PERSON_NAME &&
            variation != InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS &&
            variation != InputType.TYPE_TEXT_VARIATION_FILTER
    }

    private fun inMiddleOfWord(ic: InputConnection): Boolean =
        ic.getTextAfterCursor(1, 0)?.firstOrNull()?.let(Character::isLetterOrDigit) == true

    private fun replaceBeforeCursor(ic: InputConnection, length: Int, text: String) {
        ic.beginBatchEdit()
        ic.deleteSurroundingText(length, 0)
        ic.commitText(text, 1)
        ic.endBatchEdit()
        textCache.replaced(length, text)
        afterEdit()
    }

    /** ⌫ straight after a word was put right: the word as typed is back, and stays when it ends again. */
    private fun takeBackFix(fix: PhoneticFix?): Boolean {
        val ic = currentInputConnection ?: return false
        if (fix == null || hasSelection) return false
        // A long shortcut text is more than the cache holds: then the app is asked.
        val before = if (fix.inserted.length > TextCache.SIZE) ic.getTextBeforeCursor(fix.inserted.length, 0) else textCache.before(ic)
        if (before?.endsWith(fix.inserted) != true) return false
        ic.beginBatchEdit()
        ic.deleteSurroundingText(fix.inserted.length, 0)
        ic.commitText(fix.typed, 1)
        ic.endBatchEdit()
        textCache.replaced(fix.inserted.length, fix.typed)
        afterEdit()
        keptWord = fix.typed
        if (fix.learn) {
            neverCorrect += fix.typed.lowercase()
            if (learningOn()) suggester.learn(fix.typed, null, weight = 2)
        }
        return true
    }

    private fun commitText(text: String) {
        val ic = currentInputConnection ?: return
        endPhonetic()
        if (editor.inputType == InputType.TYPE_NULL && text.length == 1) {
            sendKeyChar(text[0])
            textCache.invalidate()
        } else {
            ic.commitText(text, 1)
            // Typing over a selection replaces it: the cache cannot follow that.
            if (hasSelection) textCache.invalidate() else textCache.committed(text)
        }
        afterEdit()
    }

    private fun deleteBackward() {
        val ic = currentInputConnection ?: return
        endPhonetic()
        // Only ask the app for the selection when there is one (spec B8).
        if (hasSelection) {
            val selected = ic.getSelectedText(0)
            if (!selected.isNullOrEmpty()) {
                ic.commitText("", 1)
                textCache.invalidate()
                afterEdit()
                return
            }
        }
        val before = textCache.before(ic)
        if (before.isNullOrEmpty() || editor.inputType == InputType.TYPE_NULL) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            textCache.invalidate()
            afterEdit()
            return
        }
        val count = TextEditing.charsToDelete(before)
        ic.deleteSurroundingText(count, 0)
        textCache.deleted(count)
        afterEdit()
    }

    /** After each edit: the Undo snapshot is taken once the keys go quiet (spec B6). */
    private fun afterEdit() {
        mainHandler.removeCallbacks(undoPrepare)
        mainHandler.postDelayed(undoPrepare, UNDO_PREPARE_MS)
    }

    private fun handleEnter() {
        val ic = currentInputConnection ?: return
        endPhonetic()
        val action = editor.enterAction
        when {
            action != null -> {
                ic.performEditorAction(action)
                textCache.invalidate()
            }
            editor.isMultiLine -> {
                undoHistory.beforeEdit(ic, UndoHistory.Kind.TYPING, isSpace = true)
                ic.commitText("\n", 1)
                if (hasSelection) textCache.invalidate() else textCache.committed("\n")
                afterEdit()
            }
            else -> {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                textCache.invalidate()
            }
        }
    }

    private fun onShiftTap() {
        if (cycleSelectedTextCase()) return
        val now = SystemClock.uptimeMillis()
        val doubleTap = now - lastShiftTapAt < DOUBLE_TAP_MS
        val next = when {
            shift == ShiftState.LOCKED -> ShiftState.OFF
            doubleTap -> ShiftState.LOCKED
            shift == ShiftState.ON -> ShiftState.OFF
            else -> ShiftState.ON
        }
        lastShiftTapAt = if (next == ShiftState.LOCKED) 0L else now
        setShift(next)
    }

    /**
     * Cycles the capitalization of currently selected text (ALL CAPS -> lowercase -> Title Case)
     * while keeping the text highlighted for consecutive Shift taps, matching Gboard / Ridmik.
     * Uses 3-tier selection reading so it works across EditText, Compose, WebView, and chat apps.
     */
    private fun cycleSelectedTextCase(): Boolean {
        val ic = currentInputConnection ?: return false
        var extracted = try {
            ic.getExtractedText(ExtractedTextRequest(), 0)
        } catch (_: Exception) {
            null
        }

        var selected: String? = try {
            ic.getSelectedText(0)?.toString()
        } catch (_: Exception) {
            null
        }
        if (selected.isNullOrEmpty() && Build.VERSION.SDK_INT >= 31) {
            val surr = try {
                ic.getSurroundingText(0, 0, 0)
            } catch (_: Exception) {
                null
            }
            if (surr != null) {
                val s = minOf(surr.selectionStart, surr.selectionEnd)
                val e = maxOf(surr.selectionStart, surr.selectionEnd)
                if (s >= 0 && e > s && e <= surr.text.length) {
                    selected = surr.text.subSequence(s, e).toString()
                }
            }
        }
        val extText = extracted?.text
        if (selected.isNullOrEmpty() && extracted != null && extText != null) {
            val s = minOf(extracted.selectionStart, extracted.selectionEnd)
            val e = maxOf(extracted.selectionStart, extracted.selectionEnd)
            if (s >= 0 && e > s && e <= extText.length) {
                selected = extText.subSequence(s, e).toString()
            }
        }
        val sel = selected
        if (sel.isNullOrEmpty()) return false
        if (!sel.any { it.isLetter() && it.lowercaseChar() != it.uppercaseChar() }) return false

        val locale = Locale.getDefault()
        val lower = sel.lowercase(locale)
        val upper = sel.uppercase(locale)
        val title = toTitleCase(sel, locale)

        val (transformed, nextShift) = when (sel) {
            upper -> lower to ShiftState.OFF
            lower -> title to ShiftState.ON
            title -> upper to ShiftState.LOCKED
            else -> upper to ShiftState.LOCKED
        }

        var start = if (selStart >= 0 && selEnd >= 0) minOf(selStart, selEnd) else -1
        val end = if (selStart >= 0 && selEnd >= 0) maxOf(selStart, selEnd) else -1
        if (start < 0 || end - start != sel.length) {
            if (extracted == null) {
                extracted = try {
                    ic.getExtractedText(ExtractedTextRequest(), 0)
                } catch (_: Exception) {
                    null
                }
            }
            val ext = extracted
            if (ext != null && ext.selectionStart >= 0 && ext.selectionEnd >= 0) {
                val base = ext.startOffset.coerceAtLeast(0)
                start = base + minOf(ext.selectionStart, ext.selectionEnd)
            } else {
                start = -1
            }
        }

        undoHistory.beforeEdit(ic, UndoHistory.Kind.BIG)
        ic.beginBatchEdit()
        try {
            ic.finishComposingText()
            ic.commitText(transformed, 1)
            if (start >= 0) {
                val newEnd = start + transformed.length
                ic.setSelection(start, newEnd)
                selStart = start
                selEnd = newEnd
                hasSelection = true
            }
        } finally {
            ic.endBatchEdit()
        }
        textCache.invalidate()
        lastShiftTapAt = 0L
        setShift(nextShift)
        return true
    }

    private fun toTitleCase(text: String, locale: Locale): String {
        val out = StringBuilder(text.length)
        var startOfWord = true
        for (ch in text) {
            if (ch.isLetter()) {
                if (startOfWord) {
                    out.append(ch.toString().uppercase(locale))
                    startOfWord = false
                } else {
                    out.append(ch.toString().lowercase(locale))
                }
            } else {
                out.append(ch)
                startOfWord = ch != '\'' && ch != '\u2019'
            }
        }
        return out.toString()
    }

    /** Turns shift on at the start of a sentence, when the field asks for it. */
    private fun updateAutoCaps() {
        if (page != KeyboardPage.ALPHA || !language.hasLetterCase || shift == ShiftState.LOCKED || cursorActive || hasSelection) return
        val ic = currentInputConnection ?: return
        val type = editor.inputType
        // From NexBoard's own copy of the text before the cursor, the same rule the app uses (spec B7).
        val before = if (type == InputType.TYPE_NULL) null else textCache.before(ic)
        val caps = before != null && android.text.TextUtils.getCapsMode(before, before.length, type) != 0
        setShift(if (caps) ShiftState.ON else ShiftState.OFF)
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        selStart = newSelStart
        selEnd = newSelEnd
        hasSelection = newSelStart != newSelEnd
        // A change NexBoard did not make (a tap in the text, the app clearing the box…): the text
        // cache and the idle Undo snapshot are out of date.
        if (!textCache.onSelection(newSelStart, newSelEnd)) {
            undoHistory.outsideChange()
            if (emojiSearch != null) exitEmojiSearchToKeyboard()
            // Still at the end of the word being typed: then only its place was not known before.
            if (candidatesEnd < 0 || newSelStart != candidatesEnd || newSelEnd != candidatesEnd) endPhonetic()
        }
        if (oldSelStart != newSelStart || oldSelEnd != newSelEnd) {
            updateAutoCaps()
            scheduleRefresh()
        }
    }

    private fun showEmojiPanel() {
        showPanel(Panel.EMOJI)
        emojiPanel?.open()
    }

    // ---------------------------------------------------------------- toolbar and panels

    private fun onToolbarButton(button: ToolbarButton, view: View) {
        keyFeedback(view)
        when (button) {
            // From any panel (clipboard, emoji, text-edit, voice, AI…) or the numpad / symbols
            // pages, T goes back to the letter keys.
            ToolbarButton.TOGGLE -> if (toolbar?.showingQuickPill == true) {
                toolbar?.clearQuickPill()
            } else if (panel != Panel.NONE || page != KeyboardPage.ALPHA) {
                closePanel()
            } else if (toolbar?.showingSuggestions == true) {
                hiddenForPrefix = currentWordContext()?.prefix ?: ""
                suggestGeneration++
                suggestions = emptyList()
                toolbar?.showButtons()
            } else if (theme.material) {
                showPanel(Panel.MENU)
            } else {
                toolbar?.toggleCollapsed()
            }
            ToolbarButton.EMOJI -> if (panel == Panel.EMOJI) closePanel() else showEmojiPanel()
            ToolbarButton.CLIPBOARD -> togglePanel(Panel.CLIPBOARD)
            ToolbarButton.TEXT_EDIT -> togglePanel(Panel.EDIT)
            ToolbarButton.NUMPAD -> openNumpad()
            ToolbarButton.SETTINGS -> openSettings()
            ToolbarButton.MIC -> if (panel == Panel.VOICE) closePanel() else if (aiAllowed()) {
                showPanel(Panel.VOICE)
                voicePanel?.open()
            }
            ToolbarButton.AI -> if (panel == Panel.AI) closePanel() else if (aiAllowed()) {
                showPanel(Panel.AI)
                aiPanel?.open()
            }
        }
    }

    private fun togglePanel(p: Panel) = showPanel(if (panel == p) Panel.NONE else p)

    /** Shows one panel over the keys (same height), or the keys again for [Panel.NONE]. */
    private fun showPanel(p: Panel) {
        val area = keyArea ?: return
        val kv = keyboardView ?: return
        kv.cancelAllPointers()
        endPhonetic()
        panel = p
        val view: View? = when (p) {
            Panel.NONE -> null
            Panel.EDIT -> editPad ?: EditPadView(this, theme, this).also { editPad = it }
            Panel.CLIPBOARD -> clipboardPanel
                ?: ClipboardPanelView(this, theme, clipboard, { settings.clipboardKeep.millis }, this).also { clipboardPanel = it }
            Panel.EMOJI -> emojiPanel ?: EmojiPanelView(this, theme, this).also { emojiPanel = it }
            Panel.VOICE -> voicePanel ?: VoicePanelView(this, theme, this).also { voicePanel = it }
            Panel.AI -> aiPanel ?: AiPanelView(this, theme, this).also { aiPanel = it }
            Panel.MENU -> (menuPanel ?: MenuPanelView(
                this,
                theme,
                onTool = ::onToolbarButton,
                onLanguage = {
                    keyFeedback(it)
                    closePanel()
                    switchLanguage(neighbour(1))
                },
                activeButtons = { ToolbarView.parseOrder(settings.toolbarOrder) },
                onToolbarOrderChanged = ::saveToolbarOrder,
            ).also { menuPanel = it }).also { it.refresh() }
            Panel.MORE -> morePanel ?: MoreSuggestionsView(this, theme, this).also { morePanel = it }
        }
        if (p != Panel.VOICE) voicePanel?.stopAll()
        if (p != Panel.AI) aiPanel?.stopAll()
        listOfNotNull(editPad, clipboardPanel, emojiPanel, voicePanel, aiPanel, morePanel, menuPanel).forEach { v ->
            if (v !== view && v.parent != null) area.removeView(v)
        }
        val cfg = resources.configuration
        val portrait = cfg.orientation != Configuration.ORIENTATION_LANDSCAPE
        val maxPanelDp = ((if (cfg.screenHeightDp > 0) cfg.screenHeightDp else 640) * 0.48f).toInt().coerceAtLeast(220)
        area.minPanelHeight = when {
            portrait && (p == Panel.EMOJI || p == Panel.CLIPBOARD) -> dp(minOf(EMOJI_PANEL_MIN_DP, maxPanelDp))
            portrait && (p == Panel.VOICE || p == Panel.AI) -> dp(minOf(AI_PANEL_MIN_DP, maxPanelDp))
            else -> 0
        }
        val wasHidden = kv.visibility != View.VISIBLE
        if (view != null && view.parent == null) {
            area.addView(view)
            fadeIn(view)
        }
        kv.visibility = if (view == null) View.VISIBLE else View.INVISIBLE
        if (view == null && wasHidden) fadeIn(kv)
        if (p != Panel.NONE) toolbar?.clearQuickPill()
        if (p == Panel.CLIPBOARD) clipboardPanel?.refresh()
        if (p != Panel.MORE) scheduleRefresh()
        topBar?.visibility = if ((p == Panel.EMOJI && emojiSearch == null) || p == Panel.CLIPBOARD) View.GONE else View.VISIBLE
        updateToolbarActive()
    }

    /** A short fade and lift, so panels and keys do not just jump in. */
    private fun fadeIn(v: View) {
        v.animate().cancel()
        v.alpha = 0f
        v.translationY = resources.displayMetrics.density * 10f
        v.animate().alpha(1f).translationY(0f).setDuration(170L)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }

    private fun updateToolbarActive() {
        toolbar?.setActive(
            when {
                panel == Panel.EMOJI -> ToolbarButton.EMOJI
                panel == Panel.CLIPBOARD -> ToolbarButton.CLIPBOARD
                panel == Panel.EDIT -> ToolbarButton.TEXT_EDIT
                panel == Panel.VOICE -> ToolbarButton.MIC
                panel == Panel.AI -> ToolbarButton.AI
                page == KeyboardPage.NUMPAD -> ToolbarButton.NUMPAD
                else -> null
            },
        )
    }

    override fun closePanel() {
        showPanel(Panel.NONE)
        if (page != KeyboardPage.ALPHA) setPage(KeyboardPage.ALPHA)
        updateToolbarActive()
    }

    override fun insertText(text: String) {
        val fromClipboard = panel == Panel.CLIPBOARD
        val big = fromClipboard || text.length > 8 || text.any { it.isWhitespace() }
        undoHistory.beforeEdit(currentInputConnection, if (big) UndoHistory.Kind.BIG else UndoHistory.Kind.TYPING)
        commitText(text)
        if (fromClipboard) {
            clipboard.markQuickPasteConsumedText(text)
            showUndoPill()
        }
    }

    private fun saveToolbarOrder(order: List<ToolbarButton>) {
        val serialized = ToolbarView.serializeOrder(order)
        settings = settings.copy(toolbarOrder = serialized)
        toolbar?.setOrder(ToolbarView.parseOrder(serialized))
        menuPanel?.refresh()
        KeyboardSettings.prefs(this).edit().putString(KeyboardSettings.TOOLBAR_ORDER, serialized).commit()
    }

    override fun insertDictation(text: String) {
        val before = currentInputConnection?.getTextBeforeCursor(1, 0)
        val needsSpace = !before.isNullOrEmpty() && !before[0].isWhitespace() && text.firstOrNull()?.isWhitespace() == false
        undoHistory.beforeEdit(currentInputConnection, UndoHistory.Kind.BIG)
        commitText(if (needsSpace) " $text" else text)
    }

    override fun deleteOne() {
        undoHistory.beforeEdit(currentInputConnection, UndoHistory.Kind.DELETE)
        deleteBackward()
    }

    override fun keyFeedback(view: View) {
        feedback.onKeyPress(view, PANEL_KEY, settings)
    }

    // ---------------------------------------------------------------- PanelActions: text-edit pad

    override fun moveCursor(keyCode: Int, select: Boolean) {
        val ic = currentInputConnection ?: return
        endPhonetic()
        textCache.invalidate()
        val now = SystemClock.uptimeMillis()
        val meta = if (select) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        if (select) ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta))
        if (select) ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0, 0))
    }

    /**
     * Cut / Copy / Paste (long-press x / c / v and the text-edit pad). Many apps (Messenger,
     * browsers, other non-standard editors) ignore performContextMenuAction, so NexBoard does the
     * work itself through the clipboard. Like Ridmik, Cut and Copy with nothing selected take the
     * whole text box. In a password field copying is left to the app (so it stays blocked), and
     * never for the whole box.
     */
    override fun contextAction(id: Int) {
        val ic = currentInputConnection ?: return
        endPhonetic()
        textCache.invalidate()
        val cm = clipboardManager
        when (id) {
            android.R.id.copy, android.R.id.cut -> {
                val cut = id == android.R.id.cut
                if (editor.isPassword || cm == null) {
                    if (hasSelection) {
                        if (cut) undoHistory.beforeEdit(ic, UndoHistory.Kind.BIG)
                        ic.performContextMenuAction(id)
                    }
                    return
                }
                val selected = ic.getSelectedText(0)
                Log.d(KEYS_TAG, "cut/copy: selected ${selected?.length ?: -1} chars, hasSelection=$hasSelection")
                if (!selected.isNullOrEmpty()) {
                    cm.setPrimaryClip(ClipData.newPlainText(null, selected))
                    if (cut) {
                        undoHistory.beforeEdit(ic, UndoHistory.Kind.BIG)
                        ic.commitText("", 1)
                    }
                    copiedToast(cut)
                    return
                }
                if (hasSelection) {
                    // The app keeps the selected text to itself: let it do the work.
                    if (cut) undoHistory.beforeEdit(ic, UndoHistory.Kind.BIG)
                    ic.performContextMenuAction(id)
                    return
                }
                // Nothing selected: the whole text box.
                val all = undoHistory.fieldText(ic)
                Log.d(KEYS_TAG, "cut/copy whole box: ${all?.length ?: -1} chars")
                if (all == null) {
                    // The app does not share its text: select everything, then ask the app.
                    if (cut) undoHistory.beforeEdit(ic, UndoHistory.Kind.BIG)
                    ic.performContextMenuAction(android.R.id.selectAll)
                    ic.performContextMenuAction(id)
                    return
                }
                if (all.isEmpty()) {
                    Toast.makeText(this, R.string.text_box_empty, Toast.LENGTH_SHORT).show()
                    return
                }
                cm.setPrimaryClip(ClipData.newPlainText(null, all))
                if (cut) {
                    undoHistory.beforeEdit(ic, UndoHistory.Kind.BIG)
                    ic.beginBatchEdit()
                    ic.setSelection(0, all.length)
                    ic.commitText("", 1)
                    ic.endBatchEdit()
                }
                copiedToast(cut)
            }
            android.R.id.paste -> {
                val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)
                Log.d(KEYS_TAG, "paste: clipboard ${text?.length ?: -1} chars")
                if (text.isNullOrEmpty()) {
                    Toast.makeText(this, R.string.clipboard_nothing_to_paste, Toast.LENGTH_SHORT).show()
                    return
                }
                undoHistory.beforeEdit(ic, UndoHistory.Kind.BIG)
                ic.commitText(text, 1)
            }
            else -> ic.performContextMenuAction(id)
        }
    }

    /** Android 13+ shows its own "Copied" note; older phones get a short toast. */
    private fun copiedToast(cut: Boolean) {
        if (android.os.Build.VERSION.SDK_INT < 33) {
            Toast.makeText(this, if (cut) R.string.cut_done else R.string.copied, Toast.LENGTH_SHORT).show()
        }
    }

    override fun undo() {
        endPhonetic()
        textCache.invalidate()
        undoHistory.undo(currentInputConnection)
    }

    override fun redo() {
        endPhonetic()
        textCache.invalidate()
        undoHistory.redo(currentInputConnection)
    }

    override fun deleteAll() = deleteAll(fromSwipe = false)

    private fun deleteAll(fromSwipe: Boolean) {
        val ic = currentInputConnection ?: return
        endPhonetic()
        textCache.invalidate()
        if (!fromSwipe || !undoHistory.joinRecentDelete()) undoHistory.beforeEdit(ic, UndoHistory.Kind.BIG)
        val text = undoHistory.fieldText(ic)
        ic.beginBatchEdit()
        if (text != null) {
            ic.setSelection(0, text.length)
        } else {
            ic.performContextMenuAction(android.R.id.selectAll)
        }
        ic.commitText("", 1)
        ic.endBatchEdit()
    }

    // ---------------------------------------------------------------- PanelActions: voice and AI

    /** Voice and AI are off in password fields: nothing typed there leaves the phone. */
    private fun aiAllowed(): Boolean {
        if (!editor.isPassword) return true
        Toast.makeText(this, R.string.ai_not_in_password, Toast.LENGTH_SHORT).show()
        return false
    }

    override fun fieldToken(): Int = fieldToken

    override fun aiSource(): AiSource? {
        val ic = currentInputConnection ?: return null
        val selected = ic.getSelectedText(0)?.toString()
        if (!selected.isNullOrBlank()) return AiSource(selected, true, fieldToken)
        val before = ic.getTextBeforeCursor(AI_MAX_CHARS, 0)?.toString()
        if (before.isNullOrBlank()) return null
        return AiSource(before, false, fieldToken)
    }

    override fun replaceAiSource(source: AiSource, text: String): Boolean {
        val ic = currentInputConnection ?: return false
        endPhonetic()
        textCache.invalidate()
        if (source.token != fieldToken) return false
        if (source.isSelection) {
            if (ic.getSelectedText(0)?.toString() != source.text) return false
            undoHistory.beforeEdit(ic, UndoHistory.Kind.BIG)
            ic.commitText(text, 1)
        } else {
            if (ic.getTextBeforeCursor(source.text.length, 0)?.toString() != source.text) return false
            undoHistory.beforeEdit(ic, UndoHistory.Kind.BIG)
            ic.beginBatchEdit()
            ic.deleteSurroundingText(source.text.length, 0)
            ic.commitText(text, 1)
            ic.endBatchEdit()
        }
        return true
    }

    // ---------------------------------------------------------------- suggestions

    /** Like the reference: suggestions follow 100 ms after the last key (spec B1). */
    private fun scheduleRefresh() {
        mainHandler.removeCallbacks(refreshRunnable)
        mainHandler.postDelayed(refreshRunnable, SUGGEST_DELAY_MS)
    }

    private fun shouldFinishWordBefore(ch: Char): Boolean {
        if (WordText.isWordChar(ch) || ch == '\'' || ch in '0'..'9' || ch == '@' || ch == '_' || ch == '+' || ch == '-') {
            return false
        }
        if (ch == '.') {
            val prefix = currentWordContext()?.prefix
            if (prefix != null && prefix.contains('@')) return false
        }
        return true
    }

    private fun flushPendingEmailOrPhone() {
        if (learningOn()) {
            val live = currentWordContext()?.prefix
            if (live != null && WordText.isEmailOrPhone(live)) pendingEmailOrPhone = live
        }
        val pending = pendingEmailOrPhone ?: return
        pendingEmailOrPhone = null
        suggester.learn(pending, null)
    }

    private fun suggestionsWanted(): Boolean =
        settings.showSuggestions && editor.suggestionsAllowed && panel == Panel.NONE &&
            emojiSearch == null && (page != KeyboardPage.NUMPAD || editor.isNumeric) && !cursorActive && !hasSelection

    /** Learning is silently off in password fields, no-learning fields and while paused. */
    private fun learningOn(): Boolean = editor.learningAllowed && editor.suggestionsAllowed && !settings.pauseLearning

    private fun currentWordContext(): WordContext? {
        val ic = currentInputConnection ?: return null
        val before = textCache.before(ic) ?: return null
        return WordText.context(before)
    }

    private fun refreshSuggestions() {
        val bar = toolbar ?: return
        if (panel == Panel.MORE) return
        val ctx = if (suggestionsWanted()) currentWordContext() else null
        if (learningOn()) {
            val token = ctx?.prefix
            if (token != null && WordText.isEmailOrPhone(token)) {
                pendingEmailOrPhone = token
            } else if (token.isNullOrEmpty()) {
                flushPendingEmailOrPhone()
            }
        }
        if (hiddenForPrefix != null && ctx?.prefix != hiddenForPrefix) hiddenForPrefix = null
        val generation = ++suggestGeneration
        if (ctx == null || hiddenForPrefix != null) {
            suggestions = emptyList()
            bar.showSuggestions(suggestions)
            return
        }
        // The text is read here; the lists are searched on the suggestion thread.
        val lang = if (language.id.startsWith("bn")) "bn" else "en"
        val personalized = settings.personalizedSuggestions
        val nextWord = settings.nextWordSuggestions
        val byLetters = activeLanguage.phonetic
        val fix = phonetic.letters.takeIf { it.isNotEmpty() && settings.phoneticFix }
        // While Bangla is typed with English letters, the strip is: letters | Bangla | another word.
        val english = phonetic.letters
        val isEmailField = editor.isEmail
        val isPhoneField = editor.isPhone
        suggestThread.execute {
            val list = runCatching {
                val found = suggester.suggest(ctx, lang, personalized, nextWord, byLetters, fix, isEmailField, isPhoneField)
                val base = if (english.isEmpty() || ctx.prefix.isEmpty()) {
                    if (ctx.prefix.isNotEmpty() && found.isNotEmpty() && found.none { it.equals(ctx.prefix, ignoreCase = true) }) {
                        listOf(found.first(), ctx.prefix) + found.drop(1)
                    } else if (ctx.prefix.isNotEmpty() && found.isEmpty()) {
                        // No word goes on like this: the strip keeps showing what is typed.
                        listOf(ctx.prefix)
                    } else {
                        found
                    }
                } else {
                    // The middle one is what a space puts in; the left one is the letters as typed.
                    val main = fix?.let { suggester.soundFix(ctx.prefix, it) } ?: ctx.prefix
                    listOf(main, english) + found.filter { it != main && it != english }
                }
                val emojiCandidates = if (ctx.prefix.isNotEmpty()) {
                    listOfNotNull(ctx.prefix, base.firstOrNull(), english.takeIf { it.isNotEmpty() })
                } else {
                    listOfNotNull(ctx.previous)
                }
                val emoji = EmojiData.suggest(this@NexBoardImeService, emojiCandidates)
                when {
                    emoji == null -> base
                    base.size >= 2 -> listOf(base[0], base[1], emoji) + base.drop(2)
                    base.size == 1 -> listOf(base[0], emoji)
                    ctx.prefix.isNotEmpty() -> listOf(ctx.prefix, emoji)
                    else -> base
                }
            }
                .onFailure { Log.w(KEYS_TAG, "suggest failed", it) }
                .getOrDefault(emptyList())
            mainHandler.post {
                if (generation != suggestGeneration || panel == Panel.MORE) return@post
                suggestions = list
                toolbar?.showSuggestions(list)
            }
        }
    }

    /** Called before a space, Enter or punctuation: the word just finished is learned. */
    private fun learnCurrentWord() {
        if (!learningOn()) return
        val ctx = currentWordContext() ?: return
        if (ctx.prefix.isNotEmpty()) {
            suggester.learn(ctx.prefix, ctx.previous)
            if (ctx.prefix == pendingEmailOrPhone) pendingEmailOrPhone = null
        }
    }

    private fun onSuggestionTap(word: String, view: View) {
        keyFeedback(view)
        pickSuggestion(word)
    }

    private fun onMoreSuggestions(view: View) {
        keyFeedback(view)
        val rest = suggestions.drop(3)
        if (rest.isEmpty()) return
        showPanel(Panel.MORE)
        morePanel?.show(rest)
        toolbar?.showSuggestions(suggestions.take(3))
    }

    /** Replaces the word being typed (or adds the next word) with [word] and a space. */
    override fun pickSuggestion(word: String) {
        val ic = currentInputConnection ?: return
        endPhonetic()
        lastFix = null
        val ctx = currentWordContext()
        undoHistory.beforeEdit(ic, UndoHistory.Kind.BIG)
        ic.beginBatchEdit()
        val prefix = ctx?.prefix.orEmpty()
        if (prefix.isNotEmpty()) {
            ic.deleteSurroundingText(prefix.length, 0)
            textCache.deleted(prefix.length)
        }
        val committed = if (WordText.isEmailOrPhone(word)) word else "$word "
        ic.commitText(committed, 1)
        textCache.committed(committed)
        if (WordText.isEmailOrPhone(word)) pendingEmailOrPhone = null
        ic.endBatchEdit()
        afterEdit()
        if (EmojiData.isEmoji(word)) {
            EmojiData.addRecent(this, word)
        } else if (learningOn()) {
            // A picked word counts twice: the user chose it (spec D7).
            suggester.learn(word, ctx?.previous, weight = 2)
        }
        if (shift == ShiftState.ON) setShift(ShiftState.OFF)
        if (panel == Panel.MORE) showPanel(Panel.NONE)
        scheduleRefresh()
    }

    /** Long-press → Remove on a suggestion (spec D9). Works even while learning is paused. */
    override fun removeSuggestion(word: String) {
        suggester.remove(word)
        suggestions = suggestions - word
        Toast.makeText(this, R.string.suggest_removed, Toast.LENGTH_SHORT).show()
        if (panel != Panel.MORE) {
            toolbar?.showSuggestions(suggestions)
            scheduleRefresh()
        }
    }

    // ---------------------------------------------------------------- clipboard

    /** Saves what was just copied (the keyboard may read the clipboard while it is the active one). */
    private fun captureClip() {
        if (!clipboard.enabled) return
        val clip = try {
            clipboardManager?.primaryClip
        } catch (_: SecurityException) {
            null
        }
        val added = clipboard.add(clip)
        clipboard.prune(settings.clipboardKeep.millis)
        if (added != null && panel == Panel.NONE && emojiSearch == null) {
            showPastePill(added)
        }
    }

    private fun maybeShowRecentPastePill() {
        if (panel != Panel.NONE || emojiSearch != null || toolbar?.showingQuickPill == true) return
        val latest = clipboard.latestRecent() ?: return
        if (latest.id != offeredClipId && !clipboard.isQuickPasteConsumed(latest)) {
            showPastePill(latest)
        }
    }

    private fun showPastePill(clip: com.cybermusa.nexboard.clipboard.Clip) {
        offeredClipId = clip.id
        clipboard.markQuickPasteConsumed(clip)
        val preview = if (clip.sensitive) "••••••••" else clip.text.replace('\n', ' ').trim()
        if (preview.isEmpty()) return
        toolbar?.showQuickPill(R.drawable.ic_clip_paste, preview) { v ->
            keyFeedback(v)
            clipboard.markQuickPasteConsumed(clip)
            undoHistory.beforeEdit(currentInputConnection, UndoHistory.Kind.BIG)
            commitText(clip.text)
            showUndoPill()
        }
    }

    private fun showUndoPill() {
        toolbar?.showQuickPill(R.drawable.ic_clip_undo, getString(R.string.clip_undo)) { v ->
            keyFeedback(v)
            undo()
            showRedoPill()
        }
    }

    private fun showRedoPill() {
        toolbar?.showQuickPill(R.drawable.ic_clip_redo, getString(R.string.clip_redo)) { v ->
            keyFeedback(v)
            redo()
            showUndoPill()
        }
    }

    // ---------------------------------------------------------------- emoji search

    override fun startEmojiSearch() {
        endPhonetic()
        emojiSearch = ""
        showPanel(Panel.NONE)
        page = KeyboardPage.ALPHA
        setShift(ShiftState.OFF)
        rebuildLayout()
        showSearchBar()
    }

    private fun endEmojiSearch() {
        emojiSearch = null
        showSearchBar()
        rebuildLayout()
        showEmojiPanel()
    }

    /** Leaves emoji search and returns straight to normal keyboard typing. */
    private fun exitEmojiSearchToKeyboard() {
        if (emojiSearch == null) return
        emojiSearch = null
        showSearchBar()
        rebuildLayout()
        scheduleRefresh()
    }

    private fun pickSearchedEmoji(emoji: String) {
        undoHistory.beforeEdit(currentInputConnection, UndoHistory.Kind.TYPING)
        commitText(emoji)
        EmojiData.addRecent(this, emoji)
    }

    /** Keys go into the search words while searching. Returns false for keys handled normally. */
    private fun onSearchKey(key: Key, text: String): Boolean {
        val q = emojiSearch ?: return false
        when (key.code) {
            KeyCode.CHAR -> emojiSearch = (q + text).lowercase()
            KeyCode.SPACE -> emojiSearch = "$q "
            KeyCode.DELETE -> emojiSearch = if (q.isEmpty()) q else q.substring(0, q.offsetByCodePoints(q.length, -1))
            KeyCode.ENTER -> {
                exitEmojiSearchToKeyboard()
                return true
            }
            KeyCode.EMOJI -> {
                endEmojiSearch()
                return true
            }
            else -> return false
        }
        if (shift == ShiftState.ON) setShift(ShiftState.OFF)
        showSearchBar()
        return true
    }

    private fun showSearchBar() {
        val q = emojiSearch
        topBar?.visibility = if (panel == Panel.EMOJI && q == null) View.GONE else View.VISIBLE
        searchBar?.visibility = if (q == null) View.GONE else View.VISIBLE
        toolbar?.visibility = if (q == null) View.VISIBLE else View.INVISIBLE
        if (q != null) searchBar?.show(q, EmojiData.search(this, q))
    }

    override fun openSettings() {
        val intent = Intent(this, SettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        requestHideSelf(0)
        startActivity(intent)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        /** How strongly the see-through theme blurs what is behind it. */
        private const val BLUR_DP = 28
        /** Logcat tag for the x / c / v long-press actions (debugging cut / copy / paste). */
        private const val KEYS_TAG = "NexBoardKeys"
        /** What ends a word for autocorrect and shortcuts. */
        private val WORD_ENDS = setOf(" ", "\n", ".", ",", "!", "?", "।")
        private const val SUGGEST_DELAY_MS = 100L
        private const val UNDO_PREPARE_MS = 150L
        /** Letter-row height at 100 %; the default 80 % matches Ridmik's default size. */
        private const val PORTRAIT_ROW_DP = 68f
        /** What the voice and AI panels need to show their last button. */
        private const val AI_PANEL_MIN_DP = 268
        private const val EMOJI_PANEL_MIN_DP = 360
        private const val LANDSCAPE_ROW_DP = 46f
        private const val DOUBLE_TAP_MS = 350L
        private val PANEL_KEY = Key(KeyCode.CHAR, "")
        /** How much text before the cursor the ✨ button rewrites. */
        private const val AI_MAX_CHARS = 4000
    }
}
