package com.barta.keyboard.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.barta.keyboard.R
import com.barta.keyboard.emoji.Emoji
import com.barta.keyboard.emoji.EmojiData
import com.barta.keyboard.keyboard.KeyboardTheme
import kotlin.math.abs

/**
 * Emoji panel:
 *   top tabs: search, recent, smileys, nature, food, activity, travel, objects, symbols, flags
 *   9-column grid; long-press an emoji with skin tones to pick one
 *   bottom row: ABC | emoji tab | GIF tab | ⌫
 */
@SuppressLint("ViewConstructor")
class EmojiPanelView(
    context: Context,
    private val theme: KeyboardTheme,
    private val actions: PanelActions,
) : FrameLayout(context) {

    private val grid: GridView
    private val message: TextView
    private val adapter = EmojiAdapter()
    private var toneStrip: View? = null
    private var currentTab = -1
    private val gifTab: TextView
    private val emojiTab: TextView
    private val tabRowViews: List<View>

    init {
        setBackgroundColor(theme.background)
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        // Top tabs.
        val tabRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val back = ImageView(context).apply {
            setImageDrawable(PanelUi.icon(context, R.drawable.ic_back, theme.icon))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.emoji_abc)
            background = PanelUi.rounded(theme.key, dp(20).toFloat())
            setOnClickListener {
                actions.keyFeedback(it)
                actions.closePanel()
            }
        }
        tabRow.addView(back, LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(6) })
        val search = TextView(context).apply {
            text = "\uD83D\uDD0D " + context.getString(R.string.emoji_tab_search)
            textSize = 14f
            maxLines = 1
            gravity = Gravity.CENTER
            setTextColor(theme.label)
            background = PanelUi.rounded(theme.key, dp(20).toFloat())
            setOnClickListener {
                actions.keyFeedback(it)
                actions.startEmojiSearch()
            }
        }
        tabRow.addView(search, LinearLayout.LayoutParams(0, dp(38), 3f).apply {
            marginStart = dp(4)
            marginEnd = dp(4)
        })
        val recent = ImageView(context).apply {
            setImageDrawable(PanelUi.icon(context, R.drawable.ic_recent, theme.icon))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.emoji_tab_recent)
        }
        val tabViews = mutableListOf<View>(recent)
        EmojiData.groups.forEach { (_, label) ->
            tabViews += TextView(context).apply {
                text = label
                textSize = 18f
                gravity = Gravity.CENTER
            }
        }
        tabViews.forEachIndexed { i, v ->
            v.setOnClickListener {
                actions.keyFeedback(it)
                showTab(i)
            }
            // Grey category icons.
            val grey = Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }
            v.setLayerType(View.LAYER_TYPE_HARDWARE, grey)
            tabRow.addView(v, LinearLayout.LayoutParams(0, dp(38), 1f))
        }
        column.addView(tabRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)))
        tabRowViews = tabViews

        // Grid, with a message in its place when there is nothing to show. A sideways swipe on it
        // moves to the next / previous category.
        val middle = SwipeFrame(context)
        grid = GridView(context).apply {
            numColumns = COLUMNS
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            isVerticalScrollBarEnabled = false
            selector = PanelUi.rounded(theme.keyPressed, dp(6).toFloat())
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
            textSize = 15f
            visibility = GONE
        }
        middle.addView(message, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        column.addView(middle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Bottom row: ABC | emoji | :-) | ⌫
        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(4))
        }
        val abc = bottomText(context.getString(R.string.emoji_abc)) { actions.closePanel() }
        bottom.addView(abc, LinearLayout.LayoutParams(0, dp(40), 1.5f))
        emojiTab = bottomText("☺") { showTab(if (currentTab < 0) 1 else currentTab) }
        bottom.addView(emojiTab, LinearLayout.LayoutParams(0, dp(40), 1f))
        gifTab = bottomText(":-)") { showKaomoji() }
        bottom.addView(gifTab, LinearLayout.LayoutParams(0, dp(40), 1f))
        bottom.addView(View(context), LinearLayout.LayoutParams(0, dp(40), 2f))
        val delete = ImageView(context).apply {
            setImageDrawable(PanelUi.icon(context, R.drawable.ic_key_delete, theme.icon))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = context.getString(R.string.edit_delete)
            background = PanelUi.pressable(PanelUi.rounded(theme.key, dp(4).toFloat()), theme)
            PanelUi.repeatOnHold(this) {
                actions.keyFeedback(this)
                actions.deleteOne()
            }
        }
        bottom.addView(delete, LinearLayout.LayoutParams(0, dp(40), 1.5f).apply { marginStart = dp(4) })
        column.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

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
        tabRowViews.forEachIndexed { i, v ->
            v.background = if (i == index) PanelUi.rounded(theme.popup, dp(6).toFloat()) else null
            v.alpha = if (i == index) 1f else 0.7f
        }
        styleBottom(gif = false)
        val list = if (index == 0) {
            EmojiData.recent(context).map { text -> EmojiData.find(context, text) ?: Emoji("", text, "", emptyList()) }
        } else {
            EmojiData.inGroup(context, EmojiData.groups[index - 1].first)
        }
        adapter.items = list
        grid.setSelection(0)
        showMessage(if (list.isEmpty()) context.getString(R.string.emoji_recent_empty) else null)
    }

    /**
     * Swipe left = next category, swipe right = previous (like turning pages). The grid follows
     * the finger, then the new category slides in from the side it came from.
     */
    private fun swipeTab(direction: Int) {
        val next = currentTab + direction
        if (currentTab < 0 || next !in tabRowViews.indices) {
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
        styleBottom(gif = true)
        tabRowViews.forEach { it.background = null }
        currentTab = -1
        grid.numColumns = 3
        adapter.items = KAOMOJI.map { Emoji("", it, "", emptyList()) }
        grid.setSelection(0)
        showMessage(null)
    }

    private fun styleBottom(gif: Boolean) {
        val on = PanelUi.rounded(theme.popup, dp(6).toFloat())
        emojiTab.background = if (gif) null else on
        gifTab.background = if (gif) on else null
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
        val size = cell.width.coerceAtLeast(dp(36))
        val strip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = PanelUi.rounded(theme.popup, dp(8).toFloat())
            elevation = dp(4).toFloat()
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        choices.forEach { c ->
            strip.addView(
                TextView(context).apply {
                    text = c
                    textSize = 24f
                    gravity = Gravity.CENTER
                    background = PanelUi.pressable(PanelUi.rounded(theme.popup, dp(6).toFloat()), theme)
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
        val stripWidth = size * choices.size + dp(4)
        val x = (loc[0] - mine[0] + cell.width / 2 - stripWidth / 2).coerceIn(0, (width - stripWidth).coerceAtLeast(0))
        val y = (loc[1] - mine[1] - size - dp(6)).coerceAtLeast(0)
        addView(strip, LayoutParams(stripWidth, size + dp(4)).apply {
            leftMargin = x
            topMargin = y
        })
        toneStrip = strip
    }

    private fun hideTones() {
        toneStrip?.let { removeView(it) }
        toneStrip = null
    }

    private fun bottomText(label: String, onClick: () -> Unit) =
        TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(theme.label)
            setOnClickListener {
                actions.keyFeedback(it)
                onClick()
            }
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
                textSize = 25f
                setTextColor(theme.label)
                layoutParams = AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, dp(44))
            }
            tv.text = items[position].text
            tv.textSize = if (tv.text.toString() in KAOMOJI) 16f else 29f
            return tv
        }
    }

    companion object {
        const val COLUMNS = 8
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
            setTextColor(theme.label)
            setHintTextColor(theme.hint)
            hint = context.getString(R.string.emoji_search_hint)
            maxLines = 1
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
            background = PanelUi.rounded(theme.key, dp(16).toFloat())
        }
        addView(query, LayoutParams(dp(120), dp(32)))
        results = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val scroll = android.widget.HorizontalScrollView(context).apply {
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
        (results.parent as? android.widget.HorizontalScrollView)?.scrollTo(0, 0)
    }

    private fun dp(v: Int) = PanelUi.dp(context, v.toFloat())
}
