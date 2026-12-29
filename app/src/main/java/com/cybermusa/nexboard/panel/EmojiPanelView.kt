package com.cybermusa.nexboard.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.emoji.Emoji
import com.cybermusa.nexboard.emoji.EmojiData
import com.cybermusa.nexboard.keyboard.KeyFonts
import com.cybermusa.nexboard.keyboard.KeyboardTheme

/**
 * Gboard-style Material You emoji panel:
 *   top bar: round back button | pill Search bar | scrollable monochrome category icons with accent circle highlight
 *   continuous vertical scroll list across all categories with section headers and large 8-column emojis
 *   bottom row: ABC | pill-highlighted emoji tab | pill-highlighted :-) tab | clean backspace icon
 */
@SuppressLint("ViewConstructor")
class EmojiPanelView(
    context: Context,
    private val theme: KeyboardTheme,
    private val actions: PanelActions,
) : FrameLayout(context) {

    private sealed class ListItem {
        data class Header(val tabIndex: Int, val title: String) : ListItem()
        data class Row(val tabIndex: Int, val emojis: List<Emoji>, val isKaomoji: Boolean = false) : ListItem()
    }

    private val listView: ListView
    private val message: TextView
    private val adapter = SectionedEmojiAdapter()
    private var toneStrip: View? = null
    private var currentTab = -1
    private var showingKaomoji = false
    private val headerPositions = IntArray(CATEGORY_TITLES.size) { -1 }
    private val emojiTab: FrameLayout
    private val emojiTabIcon: ImageView
    private val kaomojiTab: TextView
    private val tabCells: List<FrameLayout>
    private val tabIcons: List<ImageView>
    private val tabScroll: HorizontalScrollView

    init {
        setBackgroundColor(theme.surface)
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        // Top bar: Back circle | Search pill | Scrollable monochrome category tabs
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(4))
        }

        val back = ImageView(context).apply {
            setImageDrawable(PanelUi.icon(context, R.drawable.ic_back, theme.label))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.emoji_back)
            background = PanelUi.pane(context, theme) { oval(theme.key) }
            setOnClickListener {
                actions.keyFeedback(it)
                actions.closePanel()
            }
        }
        topBar.addView(back, LinearLayout.LayoutParams(dp(38), dp(38)))

        // Gboard-style Search pill with crisp vector search icon + properly centered label
        val searchPill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(14), 0)
            background = PanelUi.pane(context, theme) { PanelUi.rounded(theme.key, dp(19).toFloat()) }
            setOnClickListener {
                actions.keyFeedback(it)
                actions.startEmojiSearch()
            }
        }
        val searchIcon = ImageView(context).apply {
            setImageDrawable(PanelUi.icon(context, R.drawable.ic_key_search, theme.hint))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        searchPill.addView(searchIcon, LinearLayout.LayoutParams(dp(18), dp(18)))
        val searchLabel = TextView(context).apply {
            text = context.getString(R.string.emoji_search_short)
            textSize = 14.5f
            maxLines = 1
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
            typeface = KeyFonts.regular(context)
            setTextColor(theme.hint)
            setPadding(dp(8), 0, 0, 0)
        }
        searchPill.addView(searchLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        topBar.addView(searchPill, LinearLayout.LayoutParams(dp(124), dp(38)).apply {
            marginStart = dp(8)
            marginEnd = dp(6)
        })

        // Monochrome Material You category tabs inside a smooth horizontal scroll strip
        val tabStrip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val cells = mutableListOf<FrameLayout>()
        val icons = mutableListOf<ImageView>()
        CATEGORY_ICONS.forEachIndexed { i, iconRes ->
            val icon = ImageView(context).apply {
                setImageDrawable(PanelUi.icon(context, iconRes, theme.hint))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            val cell = FrameLayout(context).apply {
                isClickable = true
                contentDescription = CATEGORY_TITLES[i]
                addView(icon, LayoutParams(dp(20), dp(20), Gravity.CENTER))
                setOnClickListener {
                    actions.keyFeedback(it)
                    jumpToTab(i)
                }
            }
            cells += cell
            icons += icon
            tabStrip.addView(cell, LinearLayout.LayoutParams(dp(38), dp(38)).apply {
                marginEnd = dp(2)
            })
        }
        tabScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(tabStrip, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        topBar.addView(tabScroll, LinearLayout.LayoutParams(0, dp(38), 1f))
        column.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        tabCells = cells
        tabIcons = icons

        // Continuous vertical emoji list across all categories (Gboard-style up/down scrolling)
        val middle = FrameLayout(context)
        listView = ListView(context).apply {
            divider = null
            dividerHeight = 0
            isVerticalScrollBarEnabled = false
            selector = android.graphics.drawable.ColorDrawable(0)
            setPadding(dp(2), 0, dp(2), dp(2))
            clipToPadding = false
            adapter = this@EmojiPanelView.adapter
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(view: AbsListView?, scrollState: Int) {
                    if (scrollState != AbsListView.OnScrollListener.SCROLL_STATE_IDLE) hideTones()
                }

                override fun onScroll(view: AbsListView?, first: Int, visible: Int, total: Int) {
                    if (showingKaomoji || total == 0) return
                    val item = this@EmojiPanelView.adapter.items.getOrNull(first) ?: return
                    val tab = when (item) {
                        is ListItem.Header -> item.tabIndex
                        is ListItem.Row -> item.tabIndex
                    }
                    if (tab in tabCells.indices && tab != currentTab) {
                        highlightTab(tab)
                    }
                }
            })
        }
        middle.addView(listView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        message = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextColor(theme.hint)
            textSize = 14.5f
            typeface = KeyFonts.regular(context)
            visibility = GONE
        }
        middle.addView(message, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        column.addView(middle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Gboard-style Bottom bar: ABC | Emoji pill | :-) pill | Backspace icon
        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(6))
        }
        val abc = TextView(context).apply {
            text = context.getString(R.string.emoji_abc)
            gravity = Gravity.CENTER
            textSize = 15f
            includeFontPadding = false
            typeface = KeyFonts.medium(context)
            setTextColor(theme.label)
            background = PanelUi.pane(context, theme, theme.functionKey) { PanelUi.rounded(theme.background, dp(18).toFloat()) }
            setOnClickListener {
                actions.keyFeedback(it)
                actions.closePanel()
            }
        }
        bottom.addView(abc, LinearLayout.LayoutParams(dp(58), dp(38)))

        val centerTabs = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        emojiTabIcon = ImageView(context).apply {
            setImageDrawable(PanelUi.icon(context, R.drawable.ic_m_emoji, theme.popupSelectedLabel))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        emojiTab = FrameLayout(context).apply {
            isClickable = true
            contentDescription = context.getString(R.string.toolbar_emoji)
            addView(emojiTabIcon, LayoutParams(dp(20), dp(20), Gravity.CENTER))
            setOnClickListener {
                actions.keyFeedback(it)
                if (showingKaomoji) {
                    loadAllCategories(startTab = 0)
                } else {
                    jumpToTab(if (currentTab < 0) 0 else currentTab)
                }
            }
        }
        centerTabs.addView(emojiTab, LinearLayout.LayoutParams(dp(64), dp(36)).apply { marginEnd = dp(8) })

        kaomojiTab = TextView(context).apply {
            text = ":-)"
            gravity = Gravity.CENTER
            textSize = 15f
            includeFontPadding = false
            typeface = KeyFonts.medium(context)
            setTextColor(theme.label)
            setOnClickListener {
                actions.keyFeedback(it)
                showKaomoji()
            }
        }
        centerTabs.addView(kaomojiTab, LinearLayout.LayoutParams(dp(64), dp(36)))
        bottom.addView(centerTabs, LinearLayout.LayoutParams(0, dp(38), 1f))

        val delete = ImageView(context).apply {
            setImageDrawable(PanelUi.icon(context, if (theme.material) R.drawable.ic_m_delete else R.drawable.ic_key_delete, theme.label))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.edit_delete)
            background = PanelUi.pane(context, theme, theme.functionKey) { PanelUi.rounded(theme.background, dp(18).toFloat()) }
            PanelUi.repeatOnHold(this) {
                actions.keyFeedback(this)
                actions.deleteOne()
            }
        }
        bottom.addView(delete, LinearLayout.LayoutParams(dp(58), dp(38)))
        column.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** Opens with all categories stacked vertically, jumping to Recent (or Smileys if empty). */
    fun open() {
        hideTones()
        val start = if (EmojiData.recent(context).isEmpty()) 1 else 0
        loadAllCategories(start)
    }

    private fun loadAllCategories(startTab: Int) {
        hideTones()
        showingKaomoji = false
        styleBottom(kaomoji = false)
        headerPositions.fill(-1)

        val built = ArrayList<ListItem>()
        // Recent section
        val recents = EmojiData.recent(context).map { text -> EmojiData.find(context, text) ?: Emoji("", text, "", emptyList()) }
        if (recents.isNotEmpty()) {
            headerPositions[0] = built.size
            built += ListItem.Header(0, CATEGORY_TITLES[0])
            recents.chunked(COLUMNS).forEach { chunk ->
                built += ListItem.Row(0, chunk)
            }
        }
        // All emoji groups stacked vertically for smooth up/down scrolling
        for (i in 1 until CATEGORY_TITLES.size) {
            val group = EmojiData.groups.getOrNull(i - 1) ?: continue
            val list = EmojiData.inGroup(context, group.first)
            if (list.isEmpty()) continue
            headerPositions[i] = built.size
            built += ListItem.Header(i, CATEGORY_TITLES[i])
            list.chunked(COLUMNS).forEach { chunk ->
                built += ListItem.Row(i, chunk)
            }
        }

        adapter.items = built
        showMessage(null)

        val target = if (headerPositions[startTab] >= 0) startTab else (headerPositions.indexOfFirst { it >= 0 }.takeIf { it >= 0 } ?: 1)
        highlightTab(target)
        val pos = headerPositions[target].coerceAtLeast(0)
        listView.smoothScrollBy(0, 0)
        listView.setSelectionFromTop(pos, 0)
        listView.post {
            if (!showingKaomoji) {
                listView.smoothScrollBy(0, 0)
                listView.setSelectionFromTop(pos, 0)
                highlightTab(target)
            }
        }
    }

    private fun jumpToTab(index: Int) {
        hideTones()
        if (showingKaomoji) {
            loadAllCategories(index)
            return
        }
        if (index == 0 && headerPositions[0] < 0) {
            // No recent emojis yet: show empty message briefly or stay on Smileys.
            highlightTab(0)
            showMessage(context.getString(R.string.emoji_recent_empty))
            return
        }
        showMessage(null)
        val pos = headerPositions.getOrNull(index) ?: -1
        if (pos >= 0) {
            highlightTab(index)
            listView.setSelectionFromTop(pos, 0)
        }
    }

    private fun highlightTab(index: Int) {
        currentTab = index
        tabCells.forEachIndexed { i, cell ->
            val selected = i == index
            cell.background = if (!selected) null else if (theme.seeThrough) PanelUi.rounded(theme.accent, dp(PanelUi.PANE_DP.toInt()).toFloat()) else oval(theme.accent)
            tabIcons[i].drawable?.setTint(if (selected) theme.popupSelectedLabel else theme.hint)
        }
        scrollTabIntoView(index)
    }

    private fun scrollTabIntoView(index: Int) {
        val cell = tabCells.getOrNull(index) ?: return
        tabScroll.post {
            val targetX = (cell.left - (tabScroll.width - cell.width) / 2).coerceAtLeast(0)
            tabScroll.smoothScrollTo(targetX, 0)
        }
    }

    private fun showKaomoji() {
        hideTones()
        showingKaomoji = true
        styleBottom(kaomoji = true)
        tabCells.forEachIndexed { i, cell ->
            cell.background = null
            tabIcons[i].drawable?.setTint(theme.hint)
        }
        currentTab = -1
        val built = ArrayList<ListItem>()
        built += ListItem.Header(-1, "Emoticons")
        KAOMOJI.map { Emoji("", it, "", emptyList()) }.chunked(3).forEach { chunk ->
            built += ListItem.Row(-1, chunk, isKaomoji = true)
        }
        adapter.items = built
        listView.setSelection(0)
        showMessage(null)
    }

    private fun styleBottom(kaomoji: Boolean) {
        fun pill(active: Boolean): android.graphics.drawable.Drawable {
            val fill = if (active) theme.accent else theme.key
            return PanelUi.pane(context, theme, fill) { PanelUi.rounded(fill, dp(18).toFloat()) }
        }
        emojiTab.background = pill(!kaomoji)
        emojiTabIcon.drawable?.setTint(if (kaomoji) theme.label else theme.popupSelectedLabel)
        kaomojiTab.background = pill(kaomoji)
        kaomojiTab.setTextColor(if (kaomoji) theme.popupSelectedLabel else theme.label)
    }

    private fun showMessage(text: String?) {
        message.text = text
        message.visibility = if (text == null) GONE else VISIBLE
        listView.visibility = if (text == null) VISIBLE else INVISIBLE
    }

    private fun pick(text: String) {
        hideTones()
        actions.insertText(text)
        if (text !in KAOMOJI) EmojiData.addRecent(context, text)
    }

    private fun showTones(emoji: Emoji, cell: View) {
        hideTones()
        val choices = listOf(emoji.text) + emoji.skinTones
        val size = cell.width.coerceAtLeast(dp(42))
        val strip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = PanelUi.rounded(theme.popup, dp(14).toFloat())
            elevation = dp(6).toFloat()
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        choices.forEach { c ->
            strip.addView(
                TextView(context).apply {
                    text = c
                    textSize = 30f
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    background = PanelUi.pressable(PanelUi.rounded(theme.popup, dp(10).toFloat()), theme)
                    setOnClickListener {
                        actions.keyFeedback(it)
                        pick(c)
                    }
                },
                LinearLayout.LayoutParams(size, size),
            )
        }
        val loc = IntArray(2)
        val mine = IntArray(2)
        cell.getLocationInWindow(loc)
        getLocationInWindow(mine)
        val contentWidth = size * choices.size + dp(8)
        val maxWidth = (width - dp(16)).coerceAtLeast(size + dp(8))
        val popupWidth = contentWidth.coerceAtMost(maxWidth)
        val popupView: View = if (contentWidth > maxWidth) {
            HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                background = PanelUi.rounded(theme.popup, dp(14).toFloat())
                elevation = dp(6).toFloat()
                strip.background = null
                strip.elevation = 0f
                addView(strip, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, size + dp(8)))
            }
        } else {
            strip
        }
        val x = (loc[0] - mine[0] + cell.width / 2 - popupWidth / 2).coerceIn(dp(8), (width - popupWidth - dp(8)).coerceAtLeast(0))
        val y = (loc[1] - mine[1] - size - dp(8)).coerceAtLeast(0)
        addView(popupView, LayoutParams(popupWidth, size + dp(8)).apply {
            leftMargin = x
            topMargin = y
        })
        toneStrip = popupView
    }

    private fun hideTones() {
        toneStrip?.let { removeView(it) }
        toneStrip = null
    }

    private fun oval(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun dp(v: Int) = PanelUi.dp(context, v.toFloat())

    private inner class SectionedEmojiAdapter : BaseAdapter() {
        var items: List<ListItem> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 3
        override fun getItemViewType(position: Int) = when (val it = items[position]) {
            is ListItem.Header -> TYPE_HEADER
            is ListItem.Row -> if (it.isKaomoji) TYPE_KAOMOJI_ROW else TYPE_EMOJI_ROW
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            return when (val item = items[position]) {
                is ListItem.Header -> {
                    val tv = (convertView as? TextView) ?: TextView(context).apply {
                        textSize = 13.5f
                        maxLines = 1
                        includeFontPadding = false
                        typeface = KeyFonts.medium(context)
                        setTextColor(theme.hint)
                        setPadding(dp(12), dp(8), dp(12), dp(4))
                        layoutParams = AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, AbsListView.LayoutParams.WRAP_CONTENT)
                    }
                    tv.text = item.title
                    tv
                }
                is ListItem.Row -> {
                    val cols = if (item.isKaomoji) 3 else COLUMNS
                    val rowHeight = if (item.isKaomoji) dp(44) else dp(48)
                    val row = (convertView as? LinearLayout)?.takeIf { it.childCount == cols } ?: LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, rowHeight)
                        repeat(cols) {
                            addView(
                                TextView(context).apply {
                                    gravity = Gravity.CENTER
                                    includeFontPadding = false
                                    setTextColor(theme.label)
                                    background = PanelUi.pressable(PanelUi.rounded(theme.surface, dp(10).toFloat()), theme)
                                },
                                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f),
                            )
                        }
                    }
                    for (i in 0 until cols) {
                        val tv = row.getChildAt(i) as TextView
                        val emoji = item.emojis.getOrNull(i)
                        if (emoji != null) {
                            tv.visibility = View.VISIBLE
                            tv.text = emoji.text
                            tv.textSize = if (item.isKaomoji) 16f else 33f
                            tv.isClickable = true
                            tv.setOnClickListener {
                                actions.keyFeedback(it)
                                pick(emoji.text)
                            }
                            if (emoji.skinTones.isNotEmpty()) {
                                tv.isLongClickable = true
                                tv.setOnLongClickListener {
                                    actions.keyFeedback(it)
                                    showTones(emoji, it)
                                    true
                                }
                            } else {
                                tv.isLongClickable = false
                                tv.setOnLongClickListener(null)
                            }
                        } else {
                            tv.text = ""
                            tv.visibility = View.INVISIBLE
                            tv.isClickable = false
                            tv.isLongClickable = false
                            tv.setOnClickListener(null)
                            tv.setOnLongClickListener(null)
                        }
                    }
                    row
                }
            }
        }
    }

    companion object {
        const val COLUMNS = 8
        private const val TYPE_HEADER = 0
        private const val TYPE_EMOJI_ROW = 1
        private const val TYPE_KAOMOJI_ROW = 2
        private val CATEGORY_ICONS = intArrayOf(
            R.drawable.ic_recent,
            R.drawable.ic_emoji_cat_smileys,
            R.drawable.ic_emoji_cat_nature,
            R.drawable.ic_emoji_cat_food,
            R.drawable.ic_emoji_cat_activity,
            R.drawable.ic_emoji_cat_travel,
            R.drawable.ic_emoji_cat_objects,
            R.drawable.ic_emoji_cat_symbols,
            R.drawable.ic_emoji_cat_flags,
        )
        private val CATEGORY_TITLES = arrayOf(
            "Recent Emoji",
            "Smileys & Emotion",
            "Animals & Nature",
            "Food & Drink",
            "Activities",
            "Travel & Places",
            "Objects",
            "Symbols",
            "Flags",
        )
        private val KAOMOJI = listOf(
            ":-)", ":-(", ";-)", ":-D", ":-P", ":-O", ":'(", "<3", "^_^",
            "-_-", "T_T", "o_O", ">_<", "^o^", "(^_^)/", "(T_T)", "¯\\_(ツ)_/¯", "(◕‿◕)",
        )
    }
}

/**
 * Shown in place of the toolbar while searching emojis: back arrow, the typed words, then the
 * matching emojis. The letters are typed on the normal English keys below it.
 */
@SuppressLint("ViewConstructor")
class EmojiSearchBar(
    context: Context,
    private val theme: KeyboardTheme,
    private val onBack: () -> Unit,
    private val onPick: (String) -> Unit,
    private val feedback: (View) -> Unit,
    private val onClear: () -> Unit = {},
) : LinearLayout(context) {

    private val query: TextView
    private val hintView: TextView
    private val cursor: View
    private val clearBtn: TextView
    private val results: LinearLayout
    private var cursorOn = true
    private val blink = object : Runnable {
        override fun run() {
            if (visibility != VISIBLE) return
            cursorOn = !cursorOn
            cursor.visibility = if (cursorOn) VISIBLE else INVISIBLE
            postDelayed(this, 530L)
        }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(theme.surface)
        val back = ImageView(context).apply {
            setImageDrawable(PanelUi.icon(context, R.drawable.ic_back, theme.label))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.emoji_back)
            setOnClickListener {
                feedback(it)
                onBack()
            }
        }
        addView(back, LayoutParams(dp(42), LayoutParams.MATCH_PARENT))

        val pill = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(17).toFloat()
                setColor(theme.key)
                setStroke(dp(1).coerceAtLeast(2), theme.accent)
            }
        }
        query = TextView(context).apply {
            textSize = 15f
            includeFontPadding = false
            typeface = KeyFonts.regular(context)
            setTextColor(theme.label)
            maxLines = 1
            maxWidth = dp(92)
            ellipsize = TextUtils.TruncateAt.START
            gravity = Gravity.CENTER_VERTICAL
            visibility = GONE
        }
        cursor = View(context).apply {
            setBackgroundColor(theme.accent)
        }
        hintView = TextView(context).apply {
            textSize = 15f
            includeFontPadding = false
            typeface = KeyFonts.regular(context)
            setTextColor(theme.hint)
            setText(R.string.emoji_search_hint)
            maxLines = 1
            gravity = Gravity.CENTER_VERTICAL
        }
        clearBtn = TextView(context).apply {
            text = "✕"
            textSize = 13f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(theme.hint)
            visibility = GONE
            setOnClickListener {
                feedback(it)
                onClear()
            }
        }
        pill.addView(query, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        pill.addView(cursor, LayoutParams(dp(2), dp(18)).apply { marginStart = dp(1) })
        pill.addView(hintView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(2) })
        pill.addView(View(context), LayoutParams(0, 1, 1f))
        pill.addView(clearBtn, LayoutParams(dp(24), dp(24)))
        addView(pill, LayoutParams(dp(136), dp(34)))

        results = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(results)
        }
        addView(scroll, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(4) })
    }

    fun show(text: String, found: List<Emoji>) {
        val hasText = text.isNotEmpty()
        query.text = text
        query.visibility = if (hasText) VISIBLE else GONE
        hintView.visibility = if (hasText) GONE else VISIBLE
        clearBtn.visibility = if (hasText) VISIBLE else GONE
        removeCallbacks(blink)
        cursorOn = true
        cursor.visibility = VISIBLE
        if (visibility == VISIBLE) postDelayed(blink, 530L)
        results.removeAllViews()
        if (text.isNotBlank() && found.isEmpty()) {
            results.addView(TextView(context).apply {
                setText(R.string.emoji_no_results)
                setTextColor(theme.hint)
                textSize = 14f
                setPadding(dp(8), 0, dp(8), 0)
            })
        }
        found.forEach { e ->
            results.addView(
                TextView(context).apply {
                    this.text = e.text
                    textSize = 28f
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    background = PanelUi.pressable(PanelUi.rounded(theme.surface, dp(6).toFloat()), theme)
                    setOnClickListener {
                        feedback(it)
                        onPick(e.text)
                    }
                },
                LayoutParams(dp(44), dp(44)),
            )
        }
        (results.parent as? HorizontalScrollView)?.scrollTo(0, 0)
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        removeCallbacks(blink)
        if (visibility == VISIBLE) {
            cursorOn = true
            cursor.visibility = VISIBLE
            postDelayed(blink, 530L)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(blink)
        super.onDetachedFromWindow()
    }

    private fun dp(v: Int) = PanelUi.dp(context, v.toFloat())
}
