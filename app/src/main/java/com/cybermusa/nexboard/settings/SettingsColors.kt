package com.cybermusa.nexboard.settings

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import androidx.annotation.StyleRes
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.keyboard.Glass
import com.cybermusa.nexboard.keyboard.GlassDrawable
import com.cybermusa.nexboard.keyboard.GlassThemes
import com.cybermusa.nexboard.keyboard.KeyboardTheme

/** The colours of NexBoard's own screens: those of the chosen keyboard theme. */
class SettingsColors private constructor(private val theme: KeyboardTheme) {

    private val light = theme.light
    private fun ink(alpha: Int) = ColorUtils.setAlphaComponent(theme.label, alpha)
    private fun tone(alpha: Int) = ColorUtils.setAlphaComponent(theme.accent, alpha)

    val text = theme.label
    val sub = if (theme.seeThrough) ink(0xC4) else theme.hint
    val accent = theme.accent
    val onAccent = if (theme.material) theme.popupSelectedLabel else theme.background
    val onAccentSub = ColorUtils.setAlphaComponent(onAccent, 0xCC)
    /** Panes of glass on a glass page; plain cards in the other themes. */
    val card = if (!theme.seeThrough) theme.key else if (light) 0x99FFFFFF.toInt() else 0x5C08141B
    /** The light on the upper edge of a pane; 0 = none. */
    val cardEdge = if (!theme.seeThrough) 0 else if (light) 0xCCFFFFFF.toInt() else 0x45FFFFFF
    val raised = ink(if (light) 0x14 else 0x1F)
    val divider = ink(0x1F)
    val switchOff = ink(0x33)
    val sliderFill = tone(0x4D)
    val updateCard = ColorUtils.compositeColors(tone(0x2E), card)
    val danger = if (light) 0xFFB3261E.toInt() else 0xFFFFB4AB.toInt()
    /** The card that says NexBoard is on: filled like the Enter key. */
    val hero = if (theme.seeThrough) theme.enterKey else accent
    val onHero = if (theme.seeThrough) theme.enterLabel else onAccent

    /** What the whole page lies on. */
    fun page(): Drawable {
        val glass = theme.glass ?: if (theme.clear) clearPage() else null
        return if (glass == null) ColorDrawable(theme.background) else GlassDrawable(theme.copy(glass = glass), sheet = false)
    }

    /** Behind these screens there is nothing to see through to, so the see-through theme gets quiet lights of its own. */
    private fun clearPage(): Glass = if (light) GlassThemes.clearPageLight else GlassThemes.clearPageDark

    /** Lets the page reach behind the system bars, with their icons in the right tone. Call after the content is set. */
    fun dress(activity: Activity) {
        val window = activity.window
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        window.isNavigationBarContrastEnforced = false
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    companion object {
        fun of(context: Context): SettingsColors = of(context, KeyboardSettings.load(context).style)

        fun of(context: Context, style: KeyboardStyle) = SettingsColors(KeyboardTheme.of(context, style))

        /** The same colours for dialogs, buttons and switches, which read them from the app theme. */
        @StyleRes
        fun appTheme(context: Context, style: KeyboardStyle): Int {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            return when (style) {
                KeyboardStyle.DEFAULT -> R.style.Theme_NexBoard_Navy
                KeyboardStyle.MATERIAL -> if (night) R.style.Theme_NexBoard_MaterialDark else R.style.Theme_NexBoard_MaterialLight
                KeyboardStyle.CLEAR -> if (night) R.style.Theme_NexBoard_ClearDark else R.style.Theme_NexBoard_ClearLight
                KeyboardStyle.EMBER -> R.style.Theme_NexBoard_Ember
                KeyboardStyle.LIME -> R.style.Theme_NexBoard_Lime
                KeyboardStyle.FROST -> R.style.Theme_NexBoard_Frost
                KeyboardStyle.COPPER -> R.style.Theme_NexBoard_Copper
                KeyboardStyle.MINT -> R.style.Theme_NexBoard_Mint
                KeyboardStyle.GRAPHITE -> R.style.Theme_NexBoard_Graphite
                KeyboardStyle.GOLD -> R.style.Theme_NexBoard_Gold
                KeyboardStyle.PEACOCK -> R.style.Theme_NexBoard_Peacock
                KeyboardStyle.PEACH -> R.style.Theme_NexBoard_Peach
                KeyboardStyle.SKY -> R.style.Theme_NexBoard_Sky
            }
        }
    }
}
