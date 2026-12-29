package com.cybermusa.nexboard.panel

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.keyboard.KeyFonts
import com.cybermusa.nexboard.keyboard.KeyboardTheme

/** Small building blocks shared by the voice and ✨ panels. */
internal class AiUi(private val context: Context, private val theme: KeyboardTheme, private val actions: PanelActions) {

    fun dp(v: Int) = PanelUi.dp(context, v.toFloat())

    fun text(value: CharSequence = "", size: Float = 15f, color: Int = theme.label, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = face(bold)
        }

    /** The letters of the keys in the themes that have them, else the phone's. */
    private fun face(bold: Boolean): Typeface = when {
        !theme.seeThrough -> if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        bold -> KeyFonts.medium(context)
        else -> KeyFonts.regular(context)
    }

    /** A rounded button; [primary] is filled with the accent colour. */
    fun button(label: CharSequence, primary: Boolean = false, onClick: () -> Unit) =
        TextView(context).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(if (primary) theme.background else theme.label)
            typeface = face(primary)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = PanelUi.pane(context, theme, if (primary) theme.accent else theme.key) {
                if (primary) {
                    PanelUi.rounded(theme.accent, dp(18).toFloat())
                } else {
                    PanelUi.rounded(theme.key, dp(18).toFloat(), dp(1), theme.line)
                }
            }
            setOnClickListener {
                actions.keyFeedback(it)
                onClick()
            }
        }

    /** A chip that shows whether it is selected. */
    fun chip(label: CharSequence, onClick: () -> Unit) =
        TextView(context).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = face(bold = false)
            // All chips are equally high, whatever letters they hold.
            minHeight = dp(34)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setOnClickListener {
                actions.keyFeedback(it)
                onClick()
            }
        }

    fun styleChip(chip: TextView, selected: Boolean) {
        val ink = if (selected) theme.background else theme.label
        chip.setTextColor(ink)
        chip.compoundDrawableTintList = ColorStateList.valueOf(ink)
        chip.background = PanelUi.pane(context, theme, if (selected) theme.accent else theme.key) {
            if (selected) {
                PanelUi.rounded(theme.accent, dp(14).toFloat())
            } else {
                PanelUi.rounded(theme.key, dp(14).toFloat(), dp(1), theme.line)
            }
        }
    }

    fun row(gravity: Int = Gravity.CENTER) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        this.gravity = gravity
    }

    fun gapH(v: Int) = View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(v), 1) }

    /**
     * The preview: the main text on top and, under a line, the check text (English back-translation
     * of Vietnamese, or the Bangla meaning of a voice message).
     */
    fun preview(main: String, checkTitle: String, check: String, checkColor: Int = theme.hint): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = PanelUi.pane(context, theme) { PanelUi.rounded(theme.key, dp(10).toFloat()) }
        }
        box.addView(text(main, 16f).apply { setTextIsSelectable(false) })
        box.addView(View(context).apply { setBackgroundColor(theme.line) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(10)
            bottomMargin = dp(8)
        })
        box.addView(text(checkTitle, 12f, theme.accent, bold = true))
        box.addView(text(check, 15f, checkColor))
        return ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(box)
        }
    }

    fun closeLabel() = context.getString(R.string.ai_close)
}
