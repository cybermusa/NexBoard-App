package com.cybermusa.nexboard.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.core.graphics.ColorUtils
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.keyboard.GlassDrawable
import com.cybermusa.nexboard.keyboard.KeyboardTheme

/** The themes side by side, each as a small keyboard. Slides sideways. */
internal object ThemePicker {

    private val themes: List<Pair<KeyboardStyle, Int>> = listOf(
        KeyboardStyle.CLEAR to R.string.theme_clear,
        KeyboardStyle.EMBER to R.string.theme_ember,
        KeyboardStyle.LIME to R.string.theme_lime,
        KeyboardStyle.FROST to R.string.theme_frost,
        KeyboardStyle.COPPER to R.string.theme_copper,
        KeyboardStyle.MINT to R.string.theme_mint,
        KeyboardStyle.GRAPHITE to R.string.theme_graphite,
        KeyboardStyle.GOLD to R.string.theme_gold,
        KeyboardStyle.PEACOCK to R.string.theme_peacock,
        KeyboardStyle.PEACH to R.string.theme_peach,
        KeyboardStyle.SKY to R.string.theme_sky,
        KeyboardStyle.MATERIAL to R.string.theme_material,
        KeyboardStyle.DEFAULT to R.string.theme_default,
    )

    fun create(r: SettingsRows, context: Context, get: () -> KeyboardStyle, set: (KeyboardStyle) -> Unit): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val cards = themes.map { (style, name) -> card(r, context, style, name) { set(style); r.refreshAll() }.also(row::addView) }
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
        val refresh: () -> Unit = {
            val current = get()
            themes.forEachIndexed { i, (style, _) -> cards[i].isSelected = style == current }
        }
        refresh()
        r.refreshers += refresh
        // The theme in use may lie outside the first few.
        scroll.post {
            val chosen = cards.firstOrNull { it.isSelected } ?: return@post
            scroll.scrollTo((chosen.left - (scroll.width - chosen.width) / 2).coerceAtLeast(0), 0)
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = r.dp(12) }
            addView(scroll)
            addView(r.text(context.getString(R.string.theme_clear_note), 13f, r.subColor).apply { setPadding(r.dp(4), r.dp(8), r.dp(4), 0) })
        }
    }

    private fun card(r: SettingsRows, context: Context, style: KeyboardStyle, @StringRes name: Int, onTap: () -> Unit): View {
        val label = r.text(context.getString(name), 13f, r.textColor).apply {
            gravity = Gravity.CENTER
            setPadding(0, r.dp(6), 0, r.dp(4))
        }
        val picture = ThemePicture(context, KeyboardTheme.of(context, style))
        return object : LinearLayout(context) {
            override fun setSelected(selected: Boolean) {
                super.setSelected(selected)
                label.setTextColor(if (selected) r.accent else r.textColor)
                picture.foreground = if (selected) {
                    GradientDrawable().apply {
                        cornerRadius = r.dp(12).toFloat()
                        setStroke(r.dp(2), r.accent)
                    }
                } else {
                    null
                }
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            contentDescription = context.getString(name)
            addView(picture, LinearLayout.LayoutParams(r.dp(112), r.dp(76)))
            addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = r.dp(10) }
            setOnClickListener { onTap() }
        }
    }

    /** A few keys on the theme's background. */
    private class ThemePicture(context: Context, private val theme: KeyboardTheme) : View(context) {
        private val dp = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp * 0.75f }
        private val glass = if (theme.seeThrough) GlassDrawable(theme) else null

        init {
            background = GradientDrawable().apply { cornerRadius = 12 * dp; setColor(theme.background) }
            clipToOutline = true
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            glass?.setBounds(0, 0, w, h)
        }

        override fun onDraw(canvas: Canvas) {
            if (theme.clear) drawBehind(canvas)
            glass?.draw(canvas)
            val pad = 7 * dp
            val gap = 3 * dp
            val keyW = (width - 2 * pad - 6 * gap) / 7
            val keyH = (height - 2 * pad - 3 * gap) / 4
            for (row in 0 until 3) {
                val y = pad + row * (keyH + gap)
                val color = if (row == 0 && theme.seeThrough) theme.digitKey else theme.key
                for (i in 0 until 7) key(canvas, pad + i * (keyW + gap), y, keyW, keyH, color)
            }
            val y = pad + 3 * (keyH + gap)
            key(canvas, pad, y, keyW, keyH, theme.functionKey)
            key(canvas, pad + keyW + gap, y, 4 * keyW + 3 * gap, keyH, theme.key)
            key(canvas, pad + 5 * (keyW + gap), y, 2 * keyW + gap, keyH, if (theme.seeThrough) theme.enterKey else theme.accent)
        }

        /** Something to look through, for the see-through theme. */
        private fun drawBehind(canvas: Canvas) {
            paint.color = if (theme.light) 0xFFDCEBDD.toInt() else 0xFF14283C.toInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }

        private fun key(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int) {
            paint.color = color
            canvas.drawRoundRect(x, y, x + w, y + h, 2.5f * dp, 2.5f * dp, paint)
            if (theme.keyEdge == 0) return
            edge.color = ColorUtils.setAlphaComponent(theme.keyEdge, Color.alpha(theme.keyEdge) / 2)
            canvas.drawLine(x + 2 * dp, y, x + w - 2 * dp, y, edge)
        }
    }
}
