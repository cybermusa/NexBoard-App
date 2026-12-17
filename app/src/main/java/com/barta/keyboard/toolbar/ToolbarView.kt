package com.barta.keyboard.toolbar

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.barta.keyboard.R
import com.barta.keyboard.keyboard.BanglaFont
import com.barta.keyboard.keyboard.KeyboardTheme

/** The toolbar buttons, left to right. */
enum class ToolbarButton { TOGGLE, EMOJI, CLIPBOARD, TEXT_EDIT, NUMPAD, AI, SETTINGS, MIC }

/**
 * The strip above the keys: toggle | emoji | clipboard | text-edit | 123 | AI ✨ | ⋯ | mic.
 *
 * The toggle hides the middle buttons (only the toggle and mic stay). Phase 5 shows the 3-slot
 * suggestion strip in [buttonArea] while typing, with the toggle and mic still visible. The strip
 * also gives the key preview and the long-press popup room above the number row.
 */
@SuppressLint("ViewConstructor")
class ToolbarView(
    context: Context,
    private val theme: KeyboardTheme,
    private val onButton: (ToolbarButton, View) -> Unit,
    /** A suggestion was tapped. */
    private val onSuggestion: (String, View) -> Unit,
    /** The ••• under the middle suggestion was tapped. */
    private val onMoreSuggestions: (View) -> Unit,
) : FrameLayout(context) {

    /** The middle buttons; hidden by the toggle, and where phase 5 shows suggestions. */
    val buttonArea: LinearLayout
    private val buttons = mutableMapOf<ToolbarButton, View>()
    private val numpadLabel: TextView
    private var collapsed = false

    /** The 3-slot suggestion strip, shown in place of [buttonArea] while typing. */
    private val strip: LinearLayout
    private val slots = mutableListOf<TextView>()
    private val more: TextView
    private var suggestions: List<String> = emptyList()
    /** The T button: a fixed T inside two arrows that turn on every tap (like Ridmik's). */
    private val toggleRing: ImageView

    init {
        setBackgroundColor(theme.background)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        buttonArea = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        toggleRing = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_toolbar_toggle_ring)?.mutate()?.apply { setTint(theme.label) })
        }
        val toggle = FrameLayout(context).apply {
            setBackgroundResource(ripple())
            isClickable = true
            contentDescription = context.getString(R.string.toolbar_toggle)
            setOnClickListener { onButton(ToolbarButton.TOGGLE, it) }
            addView(toggleRing, LayoutParams(dp(26), dp(26), Gravity.CENTER))
            addView(ImageView(context).apply {
                setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_toolbar_toggle_t)?.mutate()?.apply { setTint(theme.label) })
            }, LayoutParams(dp(26), dp(26), Gravity.CENTER))
        }
        row.addView(toggle, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        val middle = FrameLayout(context)
        middle.addView(buttonArea, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        strip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = GONE
        }
        // Slot order: second best | best | third best (the best one sits in the middle).
        for (i in 0 until 3) {
            if (i > 0) strip.addView(View(context).apply { setBackgroundColor(theme.popup) }, LinearLayout.LayoutParams(dp(1), dp(20)))
            val slot = TextView(context).apply {
                gravity = Gravity.CENTER
                textSize = 16f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(theme.label)
                setBackgroundResource(ripple())
                setPadding(dp(4), 0, dp(4), 0)
                setOnClickListener { v -> (v.tag as? String)?.let { onSuggestion(it, v) } }
            }
            slots += slot
            if (i == 1) {
                val cell = FrameLayout(context)
                cell.addView(slot, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                strip.addView(cell, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.2f))
            } else {
                strip.addView(slot, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
        }
        more = TextView(context).apply {
            text = "•••"
            textSize = 9f
            gravity = Gravity.CENTER
            setTextColor(theme.hint)
            contentDescription = context.getString(R.string.suggest_more)
            setOnClickListener { onMoreSuggestions(it) }
        }
        ((slots[1].parent) as FrameLayout).addView(more, LayoutParams(dp(36), dp(14), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        middle.addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        row.addView(middle, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 6f))
        row.addView(icon(ToolbarButton.MIC, R.drawable.ic_tb_mic, R.string.toolbar_mic), LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        addToArea(icon(ToolbarButton.EMOJI, R.drawable.ic_tb_emoji, R.string.toolbar_emoji))
        addToArea(icon(ToolbarButton.CLIPBOARD, R.drawable.ic_tb_clipboard, R.string.toolbar_clipboard))
        addToArea(icon(ToolbarButton.TEXT_EDIT, R.drawable.ic_tb_text_edit, R.string.toolbar_text_edit))

        numpadLabel = TextView(context).apply {
            text = "123"
            textSize = 8.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(0, 0, 0, 0)
            contentDescription = context.getString(R.string.toolbar_numpad)
        }
        val numpad = FrameLayout(context).apply {
            setBackgroundResource(ripple())
            isClickable = true
            setOnClickListener { onButton(ToolbarButton.NUMPAD, it) }
            addView(numpadLabel, LayoutParams(dp(17), dp(17), Gravity.CENTER))
        }
        buttons[ToolbarButton.NUMPAD] = numpad
        addToArea(numpad)
        addToArea(icon(ToolbarButton.AI, R.drawable.ic_tb_ai, R.string.toolbar_ai))
        addToArea(icon(ToolbarButton.SETTINGS, R.drawable.ic_tb_more, R.string.toolbar_settings))
        setActive(null)
    }

    /**
     * Highlights the button of the open page (emoji, clipboard, text-edit or numpad). Like Ridmik,
     * the icons are filled and soft grey; the mic is a darker grey and the AI icon keeps its green.
     */
    fun setActive(active: ToolbarButton?) {
        buttons.forEach { (b, v) ->
            val color = when {
                b == active -> theme.accent
                b == ToolbarButton.MIC -> ContextCompat.getColor(context, R.color.kb_toolbar_mic)
                else -> theme.label
            }
            when {
                b == ToolbarButton.AI -> Unit
                b == ToolbarButton.NUMPAD -> {
                    // A filled square with the digits cut out in the background colour.
                    numpadLabel.setTextColor(theme.background)
                    numpadLabel.background = GradientDrawable().apply {
                        cornerRadius = dp(4).toFloat()
                        setColor(color)
                    }
                }
                v is ImageButton -> v.drawable?.setTint(color)
            }
        }
    }

    /** The toggle: hide or show the middle buttons. */
    fun toggleCollapsed() {
        collapsed = !collapsed
        spinToggle()
        updateMiddle()
    }

    /** T pressed while suggestions show: back to the buttons. */
    fun showButtons() {
        collapsed = false
        suggestions = emptyList()
        spinToggle()
        updateMiddle()
    }

    /** The arrows turn half a circle; the T stays upright. */
    private fun spinToggle() {
        toggleRing.animate().cancel()
        val from = toggleRing.rotation % 360f
        toggleRing.rotation = from
        toggleRing.animate().rotation(from + 180f).setDuration(320L)
            .setInterpolator(DecelerateInterpolator(1.5f)).start()
    }

    /** Shows the strip with [list] (best first), or the buttons when it is empty. */
    fun showSuggestions(list: List<String>) {
        suggestions = list
        val order = listOf(1, 0, 2) // best in the middle
        slots.forEachIndexed { i, slot ->
            val word = list.getOrNull(order[i])
            slot.text = word ?: ""
            slot.tag = word
            slot.isClickable = word != null
            // Bangla words in Kalpurush, like the keys; the best one (middle) is bold.
            val face = if (word != null && BanglaFont.isBangla(word)) BanglaFont.typeface(context) else null
            slot.setTypeface(face, if (i == 1) Typeface.BOLD else Typeface.NORMAL)
        }
        more.visibility = if (list.size > 3) VISIBLE else GONE
        updateMiddle()
    }

    val showingSuggestions: Boolean get() = suggestions.isNotEmpty()

    /**
     * Like Ridmik: the middle shows either the buttons or the 3-slot strip (empty when there is
     * nothing to suggest). The swap is instant; only the T's arrows move.
     */
    private fun updateMiddle() {
        val stripOn = suggestions.isNotEmpty() || collapsed
        strip.visibility = if (stripOn) VISIBLE else GONE
        buttonArea.visibility = if (stripOn) INVISIBLE else VISIBLE
    }

    private fun addToArea(v: View) {
        buttonArea.addView(v, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    private fun icon(button: ToolbarButton, res: Int, description: Int): ImageButton =
        ImageButton(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, res)?.mutate())
            setBackgroundResource(ripple())
            contentDescription = context.getString(description)
            setOnClickListener { onButton(button, it) }
            buttons[button] = this
        }

    private fun ripple(): Int {
        val outValue = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true)
        return outValue.resourceId
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val HEIGHT_DP = 44
    }
}
