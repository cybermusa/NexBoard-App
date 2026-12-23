package com.barta.keyboard.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.barta.keyboard.R
import com.barta.keyboard.emoji.Emoji
import com.barta.keyboard.emoji.EmojiData
import com.barta.keyboard.keyboard.KeyFonts
import com.barta.keyboard.keyboard.KeyboardTheme
import kotlin.math.abs

/**
 * Gboard-style Material You emoji panel:
 *   top bar: round back button | pill Search bar | scrollable monochrome category icons with accent circle highlight
 *   section label ("Recent Emoji", "Smileys & Emotion", etc.)
 *   8-column emoji grid with sideways category swipe and long-press skin-tone picker
 *   bottom row: ABC | pill-highlighted emoji tab | pill-highlighted :-) tab | clean backspace icon
 */
@SuppressLint("ViewConstructor")
class EmojiPanelView(
    context: Context,
    private val theme: KeyboardTheme,
    private val actions: PanelActions,
) : FrameLayout(context) {

    private val grid: GridView
    private val message: TextView
    private val sectionHeader: TextView
    private val adapter = EmojiAdapter()
    private var toneStrip: View? = null
    private var currentTab = -1
    private val emojiTab: FrameLayout
    private val emojiTabIcon: ImageView
    private val kaomojiTab: TextView
    private val tabCells: List<FrameLayout>
    private val tabIcons: List<ImageView>
    private val tabScroll: HorizontalScrollView

    init {
        setBackgroundColor(theme.background)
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
            background = PanelUi.pressable(oval(theme.key), theme)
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
            background = PanelUi.pressable(PanelUi.rounded(theme.key, dp(19).toFloat()), theme)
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
                    showTab(i)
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

        // Subtle section header label (e.g. "Recent Emoji", "Smileys & Emotion") like Gboard
        sectionHeader = TextView(context).apply {
            textSize = 13f
            maxLines = 1
            includeFontPadding = false
            typeface = KeyFonts.medium(context)
            setTextColor(theme.hint)
            setPadding(dp(14), dp(6), dp(14), dp(4))
        }
        column.addView(sectionHeader, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Grid, with a message in its place when there is nothing to show. A sideways swipe on it
        // moves to the next / previous category.
        val middle = SwipeFrame(context)
        grid = GridView(context).apply {
            numColumns = COLUMNS
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            isVerticalScrollBarEnabled = false
            setPadding(dp(6), dp(2), dp(6), dp(2))
            clipToPadding = false
            selector = PanelUi.rounded(theme.keyPressed, dp(10).toFloat())
            adapter = this@EmojiPanelView.adapter
            setOnItemClickListener { _, view, position, _ ->
                actions.keyFeedback(view)
                pick(this@EmojiPanelView.adapter.getItem(position).text)
            }
            setOnItemLongClickListener { _, view, position, _ ->
                val emoji = this@EmojiPanelView.adapter.getItem(position)
                if (emoji.skinTones.isEmpty()) return@setOnItemLongClickListener false
                actions.keyFeedback(view)
                showTones(emoji, view)
                true
            }
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(view: AbsListView?, scrollState: Int) {
                    if (scrollState != AbsListView.OnScrollListener.SCROLL_STATE_IDLE) hideTones()
                }

                override fun onScroll(view: AbsListView?, first: Int, visible: Int, total: Int) = Unit
            })
        }
        middle.addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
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
            background = PanelUi.pressable(PanelUi.rounded(theme.background, dp(18).toFloat()), theme)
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
                showTab(if (currentTab < 0) 1 else currentTab)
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
            background = PanelUi.pressable(PanelUi.rounded(theme.background, dp(18).toFloat()), theme)
            PanelUi.repeatOnHold(this) {
                actions.keyFeedback(this)
                actions.deleteOne()
            }
        }
        bottom.addView(delete, LinearLayout.LayoutParams(dp(58), dp(38)))
        column.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** Opens on Recent when there are recent emojis, otherwise on Smileys. */
    fun open() {
        hideTones()
        showTab(if (EmojiData.recent(context).isEmpty()) 1 else 0)
    }

    private fun showTab(index: Int) {
        hideTones()
        currentTab = index
        grid.numColumns = COLUMNS
        sectionHeader.text = CATEGORY_TITLES[index]
        tabCells.forEachIndexed { i, cell ->
            val selected = i == index
            cell.background = if (selected) oval(theme.accent) else null
            tabIcons[i].drawable?.setTint(if (selected) theme.popupSelectedLabel else theme.hint)
        }
        scrollTabIntoView(index)
        styleBottom(kaomoji = false)
        val list = if (index == 0) {
            EmojiData.recent(context).map { text -> EmojiData.find(context, text) ?: Emoji("", text, "", emptyList()) }
        } else {
            EmojiData.inGroup(context, EmojiData.groups[index - 1].first)
        }
        adapter.items = list
        grid.setSelection(0)
        showMessage(if (list.isEmpty()) context.getString(R.string.emoji_recent_empty) else null)
    }

    private fun scrollTabIntoView(index: Int) {
        val cell = tabCells.getOrNull(index) ?: return
        tabScroll.post {
            val targetX = (cell.left - (tabScroll.width - cell.width) / 2).coerceAtLeast(0)
            tabScroll.smoothScrollTo(targetX, 0)
        }
    }

    /**
     * Swipe left = next category, swipe right = previous (like turning pages). The grid follows
     * the finger, then the new category slides in from the side it came from.
     */
    private fun swipeTab(direction: Int) {
        val next = currentTab + direction
        if (currentTab < 0 || next !in tabCells.indices) {
            grid.animate().translationX(0f).setDuration(SLIDE_MS).start()
            return
        }
        val w = grid.width.toFloat()
        grid.animate().translationX(-direction * w).alpha(0f).setDuration(SLIDE_MS).withEndAction {
            showTab(next)
            grid.translationX = direction * w * 0.35f
            grid.animate().translationX(0f).alpha(1f).setDuration(SLIDE_MS + 40)
                .setInterpolator(DecelerateInterpolator()).start()
        }.start()
    }

    /** Catches sideways swipes over the grid; vertical scrolling and taps go to the grid. */
    private inner class SwipeFrame(context: Context) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var swiping = false

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x
                    downY = ev.y
                    swiping = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    if (grid.visibility == VISIBLE && abs(dx) > slop * 2 && abs(dx) > abs(dy) * 1.5f) {
                        swiping = true
                        hideTones()
                        grid.animate().cancel()
                        return true
                    }
                }
            }
            return false
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            if (!swiping) return false
            val dx = ev.x - downX
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    grid.translationX = dx * 0.6f
                    grid.alpha = 1f - (abs(dx) / width.coerceAtLeast(1)).coerceIn(0f, 0.6f)
                }
                MotionEvent.ACTION_UP -> {
                    swiping = false
                    if (abs(dx) > dp(48)) {
                        swipeTab(if (dx < 0) 1 else -1)
                    } else {
                        grid.animate().translationX(0f).alpha(1f).setDuration(SLIDE_MS).start()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    swiping = false
                    grid.animate().translationX(0f).alpha(1f).setDuration(SLIDE_MS).start()
                }
            }
            return true
        }
    }

    private fun showKaomoji() {
        hideTones()
        styleBottom(kaomoji = true)
        tabCells.forEachIndexed { i, cell ->
            cell.background = null
            tabIcons[i].drawable?.setTint(theme.hint)
        }
        currentTab = -1
        sectionHeader.text = "Emoticons"
        grid.numColumns = 3
        adapter.items = KAOMOJI.map { Emoji("", it, "", emptyList()) }
        grid.setSelection(0)
        showMessage(null)
    }

    private fun styleBottom(kaomoji: Boolean) {
        val activePill = PanelUi.rounded(theme.accent, dp(18).toFloat())
        val idlePill = PanelUi.rounded(theme.key, dp(18).toFloat())
        emojiTab.background = PanelUi.pressable(if (kaomoji) idlePill else activePill, theme)
        emojiTabIcon.drawable?.setTint(if (kaomoji) theme.label else theme.popupSelectedLabel)
        kaomojiTab.background = PanelUi.pressable(if (kaomoji) activePill else idlePill, theme)
        kaomojiTab.setTextColor(if (kaomoji) theme.popupSelectedLabel else theme.label)
    }

    private fun showMessage(text: String?) {
        message.text = text
        message.visibility = if (text == null) GONE else VISIBLE
        grid.visibility = if (text == null) VISIBLE else INVISIBLE
    }

    private fun pick(text: String) {
        hideTones()
        actions.insertText(text)
        if (text !in KAOMOJI) EmojiData.addRecent(context, text)
    }

    private fun showTones(emoji: Emoji, cell: View) {
        hideTones()
        val choices = listOf(emoji.text) + emoji.skinTones
        val size = cell.width.coerceAtLeast(dp(38))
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
                    textSize = 25f
                    gravity = Gravity.CENTER
                    background = PanelUi.pressable(PanelUi.rounded(theme.popup, dp(10).toFloat()), theme)
                    setOnClickListener {
                        actions.keyFeedback(it)
                        pick(c)
                    }
                },
                LinearLayout.LayoutParams(size, size),
            )
        }
        // Place it just above the long-pressed emoji, kept inside the panel.
        val loc = IntArray(2)
        val mine = IntArray(2)
        cell.getLocationInWindow(loc)
        getLocationInWindow(mine)
        val stripWidth = size * choices.size + dp(8)
        val x = (loc[0] - mine[0] + cell.width / 2 - stripWidth / 2).coerceIn(0, (width - stripWidth).coerceAtLeast(0))
        val y = (loc[1] - mine[1] - size - dp(8)).coerceAtLeast(0)
        addView(strip, LayoutParams(stripWidth, size + dp(8)).apply {
            leftMargin = x
            topMargin = y
        })
        toneStrip = strip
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

    private inner class EmojiAdapter : BaseAdapter() {
        var items: List<Emoji> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val tv = (convertView as? TextView) ?: TextView(context).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(theme.label)
                layoutParams = AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, dp(45))
            }
            tv.text = items[position].text
            tv.textSize = if (tv.text.toString() in KAOMOJI) 16f else 28f
            return tv
        }
    }

    companion object {
        const val COLUMNS = 8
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
        private const val SLIDE_MS = 120L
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
) : LinearLayout(context) {

    private val query: TextView
    private val results: LinearLayout

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(theme.background)
        val back = ImageView(context).apply {
            setImageDrawable(PanelUi.icon(context, R.drawable.ic_back, theme.label))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.emoji_back)
            setOnClickListener {
                feedback(it)
                onBack()
            }
        }
        addView(back, LayoutParams(dp(44), LayoutParams.MATCH_PARENT))
        query = TextView(context).apply {
            textSize = 15f
            includeFontPadding = false
            typeface = KeyFonts.regular(context)
            setTextColor(theme.label)
            setHintTextColor(theme.hint)
            hint = context.getString(R.string.emoji_search_hint)
            maxLines = 1
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
            background = PanelUi.rounded(theme.key, dp(17).toFloat())
        }
        addView(query, LayoutParams(dp(128), dp(34)))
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
        query.text = text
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
                    textSize = 24f
                    gravity = Gravity.CENTER
                    background = PanelUi.pressable(PanelUi.rounded(theme.background, dp(6).toFloat()), theme)
                    setOnClickListener {
                        feedback(it)
                        onPick(e.text)
                    }
                },
                LayoutParams(dp(42), dp(42)),
            )
        }
        (results.parent as? HorizontalScrollView)?.scrollTo(0, 0)
    }

    private fun dp(v: Int) = PanelUi.dp(context, v.toFloat())
}
