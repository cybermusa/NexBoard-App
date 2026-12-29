package com.cybermusa.nexboard.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.keyboard.KeyFonts
import com.cybermusa.nexboard.keyboard.KeyboardTheme
import com.cybermusa.nexboard.toolbar.ToolbarButton
import com.cybermusa.nexboard.toolbar.ToolbarView

/**
 * Material theme menu panel: every tool as a tile (two rows of four), opened with the top-left
 * Menu button. Includes an "Edit" toggle to add or remove buttons on the 7-slot top toolbar
 * (Menu + up to 5 customizable middle tools + Mic), keeping every existing icon intact.
 */
@SuppressLint("ViewConstructor")
class MenuPanelView(
    context: Context,
    private val theme: KeyboardTheme,
    private val onTool: (ToolbarButton, View) -> Unit,
    private val onLanguage: (View) -> Unit,
    private val activeButtons: () -> List<ToolbarButton> = { ToolbarView.DEFAULT_ORDER },
    private val onToolbarOrderChanged: (List<ToolbarButton>) -> Unit = {},
) : LinearLayout(context) {

    private data class TileHolder(
        val button: ToolbarButton?,
        val container: FrameLayout,
        val badge: TextView,
        val pinDot: View,
    )

    private val holders = mutableListOf<TileHolder>()
    private val titleView: TextView
    private val editButton: TextView
    private var editing = false
    private val resetTitleRunnable = Runnable { updateHeader() }

    init {
        orientation = VERTICAL
        setBackgroundColor(theme.surface)
        isClickable = true // taps between the tiles do not reach the keys below
        setPadding(dp(8), dp(4), dp(8), dp(8))

        // Compact header with Edit / Done pill for customizing the 5 middle toolbar slots.
        titleView = TextView(context).apply {
            textSize = 13f
            typeface = if (theme.seeThrough) KeyFonts.medium(context) else Typeface.DEFAULT_BOLD
            setTextColor(theme.hint)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
        }
        editButton = TextView(context).apply {
            textSize = 12f
            typeface = if (theme.seeThrough) KeyFonts.medium(context) else Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                editing = !editing
                refresh()
            }
        }
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(4))
            addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(editButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        fun tool(icon: Int, label: Int, button: ToolbarButton) = tile(icon, label, button) { onTool(button, it) }
        row(
            tool(R.drawable.ic_m_emoji, R.string.toolbar_emoji, ToolbarButton.EMOJI),
            tool(R.drawable.ic_m_numpad, R.string.toolbar_numpad, ToolbarButton.NUMPAD),
            tool(R.drawable.ic_text_edit, R.string.toolbar_text_edit, ToolbarButton.TEXT_EDIT),
            tool(R.drawable.ic_m_clipboard, R.string.toolbar_clipboard, ToolbarButton.CLIPBOARD),
        )
        row(
            tool(R.drawable.ic_m_ai, R.string.toolbar_ai, ToolbarButton.AI),
            tool(R.drawable.ic_tb_mic, R.string.toolbar_mic, ToolbarButton.MIC),
            tile(R.drawable.ic_m_language, R.string.menu_language, null) { onLanguage(it) },
            tool(R.drawable.ic_m_settings, R.string.toolbar_settings, ToolbarButton.SETTINGS),
        )
        refresh()
    }

    /** Refreshes the header, pin indicators, and +/- badges to match the live toolbar. */
    fun refresh() {
        removeCallbacks(resetTitleRunnable)
        val active = activeButtons()
        updateHeader(active.size)
        editButton.text = if (editing) "Done" else "Edit"
        editButton.setTextColor(if (editing) theme.background else theme.label)
        val pillColor = if (editing) theme.accent else theme.key
        editButton.background = PanelUi.pane(context, theme, pillColor) { PanelUi.rounded(pillColor, dp(14).toFloat()) }

        val addBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFF2E7D32.toInt())
        }
        val removeBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFFC62828.toInt())
        }

        holders.forEach { h ->
            val customizable = h.button != null && h.button in ToolbarView.ALL_MIDDLE_BUTTONS
            val onBar = customizable && h.button in active
            h.container.alpha = if (editing && !customizable) 0.45f else 1f
            h.pinDot.visibility = if (!editing && onBar) VISIBLE else GONE
            if (editing && customizable) {
                h.badge.visibility = VISIBLE
                h.badge.text = if (onBar) "-" else "+"
                h.badge.background = if (onBar) removeBg.constantState?.newDrawable()?.mutate() else addBg.constantState?.newDrawable()?.mutate()
            } else {
                h.badge.visibility = GONE
            }
        }
    }

    private fun updateHeader(activeCount: Int = activeButtons().size) {
        titleView.setTextColor(theme.hint)
        titleView.text = if (editing) {
            "Toolbar ($activeCount/${ToolbarView.MAX_MIDDLE_BUTTONS}) - tap to add/remove"
        } else {
            context.getString(R.string.toolbar_menu)
        }
    }

    private fun showFullHint() {
        removeCallbacks(resetTitleRunnable)
        titleView.setTextColor(theme.accent)
        titleView.text = "Max ${ToolbarView.MAX_MIDDLE_BUTTONS} tools on bar - remove 1 first"
        postDelayed(resetTitleRunnable, 2200L)
    }

    private fun toggleButtonOnBar(button: ToolbarButton) {
        val current = activeButtons().toMutableList()
        if (button in current) {
            current.remove(button)
            onToolbarOrderChanged(current)
            refresh()
        } else {
            if (current.size >= ToolbarView.MAX_MIDDLE_BUTTONS) {
                showFullHint()
                return
            }
            current.add(button)
            onToolbarOrderChanged(current)
            refresh()
        }
    }

    private fun row(vararg tiles: View) {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        tiles.forEach { row.addView(it, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }) }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun tile(icon: Int, label: Int, button: ToolbarButton?, onClick: (View) -> Unit): View {
        val box = FrameLayout(context).apply {
            background = PanelUi.pane(context, theme) { PanelUi.rounded(theme.key, dp(16).toFloat()) }
            contentDescription = context.getString(label)
        }
        val content = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            addView(ImageView(context).apply { setImageDrawable(PanelUi.icon(context, icon, if (theme.seeThrough) theme.accent else theme.label)) }, LayoutParams(dp(24), dp(24)))
            addView(
                TextView(context).apply {
                    setText(label)
                    textSize = 12f
                    if (theme.seeThrough) typeface = KeyFonts.regular(context)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    setTextColor(theme.label)
                    setPadding(dp(2), dp(6), dp(2), 0)
                },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
            )
        }
        box.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val pinDot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ColorUtils.setAlphaComponent(theme.accent, 190))
            }
            visibility = GONE
        }
        box.addView(
            pinDot,
            FrameLayout.LayoutParams(dp(6), dp(6), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(8)
                marginEnd = dp(8)
            },
        )

        val badge = TextView(context).apply {
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            visibility = GONE
        }
        box.addView(
            badge,
            FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(6)
                marginEnd = dp(6)
            },
        )

        box.setOnClickListener { v ->
            if (editing) {
                if (button != null && button in ToolbarView.ALL_MIDDLE_BUTTONS) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    toggleButtonOnBar(button)
                }
            } else {
                onClick(v)
            }
        }

        holders += TileHolder(button, box, badge, pinDot)
        return box
    }

    override fun onDetachedFromWindow() {
        editing = false
        super.onDetachedFromWindow()
    }

    private fun dp(v: Int) = PanelUi.dp(context, v.toFloat())
}
