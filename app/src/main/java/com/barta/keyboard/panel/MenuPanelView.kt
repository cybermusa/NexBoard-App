package com.barta.keyboard.panel

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.barta.keyboard.R
import com.barta.keyboard.keyboard.KeyboardTheme
import com.barta.keyboard.toolbar.ToolbarButton

/** Material theme: every tool as a tile, two rows of four. Opened with the first toolbar button. */
@SuppressLint("ViewConstructor")
class MenuPanelView(
    context: Context,
    private val theme: KeyboardTheme,
    private val onTool: (ToolbarButton, View) -> Unit,
    private val onLanguage: (View) -> Unit,
) : LinearLayout(context) {

    init {
        orientation = VERTICAL
        setBackgroundColor(theme.background)
        isClickable = true // taps between the tiles do not reach the keys below
        setPadding(dp(8), dp(4), dp(8), dp(8))
        fun tool(icon: Int, label: Int, button: ToolbarButton) = tile(icon, label) { onTool(button, it) }
        row(
            tool(R.drawable.ic_m_emoji, R.string.toolbar_emoji, ToolbarButton.EMOJI),
            tool(R.drawable.ic_m_numpad, R.string.toolbar_numpad, ToolbarButton.NUMPAD),
            tool(R.drawable.ic_text_edit, R.string.toolbar_text_edit, ToolbarButton.TEXT_EDIT),
            tool(R.drawable.ic_m_clipboard, R.string.toolbar_clipboard, ToolbarButton.CLIPBOARD),
        )
        row(
            tool(R.drawable.ic_m_ai, R.string.toolbar_ai, ToolbarButton.AI),
            tool(R.drawable.ic_tb_mic, R.string.toolbar_mic, ToolbarButton.MIC),
            tile(R.drawable.ic_m_language, R.string.menu_language) { onLanguage(it) },
            tool(R.drawable.ic_m_settings, R.string.toolbar_settings, ToolbarButton.SETTINGS),
        )
    }

    private fun row(vararg tiles: View) {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        tiles.forEach { row.addView(it, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }) }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun tile(icon: Int, label: Int, onClick: (View) -> Unit): View =
        LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            background = PanelUi.pressable(PanelUi.rounded(theme.key, dp(16).toFloat()), theme)
            contentDescription = context.getString(label)
            addView(ImageView(context).apply { setImageDrawable(PanelUi.icon(context, icon, theme.label)) }, LayoutParams(dp(24), dp(24)))
            addView(
                TextView(context).apply {
                    setText(label)
                    textSize = 12f
                    gravity = Gravity.CENTER
                    maxLines = 1
                    setTextColor(theme.label)
                    setPadding(dp(2), dp(6), dp(2), 0)
                },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
            )
            setOnClickListener { onClick(it) }
        }

    private fun dp(v: Int) = PanelUi.dp(context, v.toFloat())
}
