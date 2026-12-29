package com.cybermusa.nexboard.panel

import android.annotation.SuppressLint
import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.keyboard.BanglaFont
import com.cybermusa.nexboard.keyboard.KeyboardTheme

/** The ••• under the middle suggestion: more suggestions in a grid, three to a row. */
@SuppressLint("ViewConstructor")
class MoreSuggestionsView(
    context: Context,
    private val theme: KeyboardTheme,
    private val actions: PanelActions,
) : FrameLayout(context) {

    private val ui = AiUi(context, theme, actions)
    private val rows = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
    }

    init {
        setBackgroundColor(theme.surface)
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(rows)
        }
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** The cell showing "Remove …?" after a long-press, or null. */
    private var asking: TextView? = null
    private val endAskRunnable = Runnable { endAsk() }

    private fun endAsk() {
        val cell = asking ?: return
        asking = null
        removeCallbacks(endAskRunnable)
        cell.removeCallbacks(endAskRunnable)
        cell.text = cell.tag as? String ?: cell.text
        cell.setTextColor(theme.label)
    }

    fun show(words: List<String>) {
        asking = null
        rows.removeAllViews()
        words.chunked(3).forEach { chunk ->
            val line = ui.row()
            chunk.forEachIndexed { i, word ->
                if (i > 0) line.addView(ui.gapH(8))
                val cell = TextView(context).apply {
                    text = word
                    textSize = 16f
                    if (BanglaFont.isBangla(word)) typeface = BanglaFont.typeface(context)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(theme.label)
                    background = PanelUi.pane(context, theme) { PanelUi.rounded(theme.key, ui.dp(8).toFloat()) }
                    setOnClickListener {
                        actions.keyFeedback(it)
                        if (asking == this) {
                            // Second tap on "Remove …?": remove it (spec D9).
                            asking = null
                            actions.removeSuggestion(word)
                            show(words - word)
                        } else {
                            actions.pickSuggestion(word)
                        }
                    }
                    setOnLongClickListener {
                        endAsk()
                        asking = this
                        it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        text = context.getString(R.string.suggest_remove_ask, word)
                        setTextColor(theme.hint)
                        tag = word
                        postDelayed(endAskRunnable, 4_000L)
                        true
                    }
                }
                line.addView(cell, LinearLayout.LayoutParams(0, ui.dp(46), 1f))
            }
            repeat(3 - chunk.size) {
                line.addView(ui.gapH(8))
                line.addView(TextView(context), LinearLayout.LayoutParams(0, ui.dp(46), 1f))
            }
            rows.addView(line, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = ui.dp(8)
            })
        }
        rows.addView(ui.button(context.getString(R.string.ai_back_to_keys)) { actions.closePanel() }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
    }
}
