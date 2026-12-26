package com.barta.keyboard.settings

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.annotation.StringRes
import com.barta.keyboard.R

/** The settings home: one tile per group, in different sizes. */
class HomeTiles(private val context: Context, private val r: SettingsRows, private val open: (SettingsGroup) -> Unit) {

    private val card = context.getColor(R.color.settings_card)
    private val gap get() = r.dp(9)

    fun build(): View {
        val page = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val first = line()
        first.addView(appearance(), cell(0, ViewGroup.LayoutParams.MATCH_PARENT))
        val stack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        stack.addView(small(SettingsGroup.KEYS, R.string.section_keys, R.string.tile_keys_summary, 98), full(0))
        stack.addView(small(SettingsGroup.TEXT, R.string.section_text_correction, R.string.tile_text_summary, 98), full(gap))
        first.addView(stack, cell(gap, ViewGroup.LayoutParams.WRAP_CONTENT))
        page.addView(first, full(0))

        page.addView(voice(), full(gap))

        val third = line()
        third.addView(small(SettingsGroup.CLIPBOARD, R.string.section_clipboard, R.string.tile_clipboard_summary, 90), cell(0, ViewGroup.LayoutParams.MATCH_PARENT))
        third.addView(small(SettingsGroup.BACKUP, R.string.tile_backup_title, R.string.tile_backup_summary, 90), cell(gap, ViewGroup.LayoutParams.MATCH_PARENT))
        page.addView(third, full(gap))

        page.addView(advanced(), full(gap))
        return page
    }

    private fun line() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        isBaselineAligned = false
    }

    private fun full(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = top }

    private fun cell(start: Int, height: Int) = LinearLayout.LayoutParams(0, height, 1f).apply { marginStart = start }

    private fun box(group: SettingsGroup, fill: Int, minDp: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = r.rounded(fill, 24)
        clipToOutline = true
        minimumHeight = r.dp(minDp)
        setPadding(r.dp(14), r.dp(13), r.dp(14), r.dp(13))
        r.foregroundRipple(this)
        setOnClickListener { open(group) }
    }

    private fun icon(group: SettingsGroup, tint: Int) = ImageView(context).apply {
        setImageResource(group.icon)
        imageTintList = ColorStateList.valueOf(tint)
    }

    private fun LinearLayout.iconThenSpace(group: SettingsGroup, tint: Int) {
        addView(icon(group, tint), LinearLayout.LayoutParams(r.dp(24), r.dp(24)))
        addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
    }

    private fun LinearLayout.words(@StringRes title: Int, @StringRes summary: Int, size: Float, color: Int, sub: Int) {
        addView(r.text(context.getString(title), size, color, bold = true).apply { setPadding(0, r.dp(6), 0, 0) })
        addView(r.text(context.getString(summary), 12.5f, sub))
    }

    private fun small(group: SettingsGroup, @StringRes title: Int, @StringRes summary: Int, minDp: Int): View =
        box(group, card, minDp).apply {
            iconThenSpace(group, r.accent)
            words(title, summary, 14.5f, r.textColor, r.subColor)
        }

    private fun appearance(): View {
        val group = SettingsGroup.LAYOUT
        return box(group, r.accent, 205).apply {
            addView(icon(group, r.onAccent), LinearLayout.LayoutParams(r.dp(24), r.dp(24)))
            addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
            addView(swatches())
            addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
            words(R.string.section_layout, R.string.tile_layout_summary, 21f, r.onAccent, context.getColor(R.color.settings_on_accent_sub))
        }
    }

    /** Three overlapping dots: the colours of the keyboard themes. */
    private fun swatches() = FrameLayout(context).apply {
        listOf(r.onAccent, 0xFFFFFFFF.toInt(), context.getColor(R.color.kb_background)).forEachIndexed { i, color ->
            addView(
                View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(color)
                        setStroke(r.dp(3), r.accent)
                    }
                },
                FrameLayout.LayoutParams(r.dp(40), r.dp(40)).apply { marginStart = r.dp(28) * i },
            )
        }
    }

    private fun voice(): View {
        val group = SettingsGroup.VOICE_AI
        return box(group, card, 82).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            (background as GradientDrawable).setStroke(r.dp(1), context.getColor(R.color.settings_accent_line))
            val words = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                words(R.string.section_ai, R.string.tile_ai_summary, 14.5f, r.textColor, r.subColor)
            }
            addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = r.dp(10) })
            val mic = FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(r.accent)
                }
                addView(icon(group, r.onAccent), FrameLayout.LayoutParams(r.dp(28), r.dp(28), Gravity.CENTER))
            }
            addView(mic, LinearLayout.LayoutParams(r.dp(52), r.dp(52)))
        }
    }

    private fun advanced(): View {
        val group = SettingsGroup.ADVANCED
        return box(group, card, 50).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(icon(group, r.subColor), LinearLayout.LayoutParams(r.dp(22), r.dp(22)).apply { marginEnd = r.dp(14) })
            addView(r.text(context.getString(R.string.section_advanced), 14.5f, r.textColor, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(r.text("›", 20f, r.subColor))
        }
    }
}
