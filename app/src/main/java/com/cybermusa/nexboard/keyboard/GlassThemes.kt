package com.cybermusa.nexboard.keyboard

import androidx.core.graphics.ColorUtils
import com.cybermusa.nexboard.settings.KeyboardStyle

/** The colours of the glass themes. They share the Material arrangement of the keys. */
internal object GlassThemes {

    private val shape = KeyShape(
        hGap = 5f, vGap = 7f, corner = 7f, previewCorner = 10f, popupCorner = 12f, rowScale = 0.87f, toolbarHeight = 42,
        topSpace = 4f, bottomSpace = 10f, navigationRoom = 0f, topCorner = 18f, roundEnds = false,
    )

    /** Dark glass: white letters on light panes. */
    private fun dark(base: Long, veil: Long, accent: Long, onAccent: Long, enter: Long, glows: List<Glow>) =
        build(false, Glass(base.toInt(), glows, veil.toInt()), 0, 0xFFFFFFFF, 0x2BFFFFFF, 0x1AFFFFFF, 0x6B060E14, 0x5CFFFFFF, accent, onAccent, enter, onAccent)

    /** Light glass: dark letters on white panes. */
    private fun light(base: Long, veil: Long, label: Long, function: Long, accent: Long, glows: List<Glow>, enter: Long = accent) =
        build(true, Glass(base.toInt(), glows, veil.toInt()), 0, label, 0xA8FFFFFF, 0x57FFFFFF, function, 0xE6FFFFFF, accent, 0xFFFFFFFF, enter, 0xFFFFFFFF)

    /** Shows what is behind the keyboard, blurred. Light or dark with the phone. */
    fun clear(night: Boolean): KeyboardTheme {
        val theme = if (night) {
            build(false, null, 0x8C14181D, 0xFFF1F5F9, 0x26FFFFFF, 0x14FFFFFF, 0x4D000000, 0x33FFFFFF, 0xFFC6F94F, 0xFF101806, 0xFFF1F5F9, 0xFF14181D)
        } else {
            build(true, null, 0x8CDFE3E9, 0xFF17201C, 0xD1FFFFFF, 0x85FFFFFF, 0x21233A4A, 0xF2FFFFFF, 0xFF3F6212, 0xFFFFFFFF, 0xFF17201C, 0xFFFFFFFF)
        }
        // The blur behind has straight corners.
        return theme.copy(shape = shape.copy(topCorner = 0f))
    }

    /** Under NexBoard's own screens in the see-through theme. */
    val clearPageDark = Glass(
        0xFF0D1214.toInt(),
        listOf(g(340, 20, 120, 60, 0xFF55771F), g(10, 150, 110, 80, 0xFF1B565B), g(320, 330, 140, 60, 0xFF274A3E)),
        0x4D0A0E10,
    )
    val clearPageLight = Glass(
        0xFFE6ECF1.toInt(),
        listOf(g(335, 15, 130, 60, 0xFFC4E3A6), g(10, 150, 110, 80, 0xFFB4DCE4), g(310, 335, 140, 60, 0xFFCDD6F6)),
        0x2EFFFFFF,
    )

    private fun build(
        light: Boolean, glass: Glass?, tint: Long, label: Long, key: Long, digit: Long, function: Long, edge: Long,
        accent: Long, onAccent: Long, enter: Long, onEnter: Long,
    ): KeyboardTheme {
        val ink = label.toInt()
        // One plain colour for what must not be seen through: popups, menus, letters on the accent.
        val solid = glass?.let { ColorUtils.compositeColors(it.veil, it.base) } ?: ColorUtils.setAlphaComponent(tint.toInt(), 255)
        val raised = if (light) ColorUtils.blendARGB(solid, 0xFFFFFFFF.toInt(), 0.75f) else ColorUtils.blendARGB(solid, 0xFFFFFFFF.toInt(), 0.16f)
        return KeyboardTheme(
            background = solid,
            key = key.toInt(),
            keyPressed = ColorUtils.setAlphaComponent(ink, if (light) 0x38 else 0x66),
            popup = raised,
            popupSelected = accent.toInt(),
            label = ink,
            hint = ColorUtils.setAlphaComponent(ink, 0xC8),
            icon = ink,
            accent = accent.toInt(),
            toolbarMic = ink,
            previewBlend = raised,
            previewBlendRatio = 1f,
            functionKey = function.toInt(),
            functionLabel = ink,
            popupSelectedLabel = onAccent.toInt(),
            line = ColorUtils.setAlphaComponent(ink, 0x30),
            chip = ColorUtils.blendARGB(raised, ink, 0.10f),
            popupDim = 0.5f,
            light = light,
            material = true,
            shape = shape,
            glass = glass,
            tint = tint.toInt(),
            digitKey = digit.toInt(),
            enterKey = enter.toInt(),
            enterLabel = onEnter.toInt(),
            keyEdge = edge.toInt(),
        )
    }

    private fun g(x: Int, y: Int, rx: Int, ry: Int, color: Long) = Glow(x.toFloat(), y.toFloat(), rx.toFloat(), ry.toFloat(), color.toInt())

    fun of(style: KeyboardStyle): KeyboardTheme? = when (style) {
        KeyboardStyle.EMBER -> dark(
            0xFF10222C, 0x4D0A161D, 0xFFFFB48A, 0xFF11242E, 0xF2FFFFFF,
            listOf(g(330, 40, 120, 80, 0xFFDE7A40), g(20, 130, 120, 100, 0xFF1F7F8C), g(330, 310, 150, 70, 0xFFA8503C), g(70, 340, 150, 80, 0xFF186878)),
        )
        KeyboardStyle.LIME -> dark(
            0xFF0E1D16, 0x5208140E, 0xFFC6F94F, 0xFF101806, 0xFFC6F94F,
            listOf(g(50, 40, 130, 80, 0xFF7FA82A), g(350, 150, 120, 100, 0xFF1E6B4C), g(60, 330, 150, 80, 0xFF1C5A45), g(320, 340, 130, 70, 0xFF6E9426)),
        )
        KeyboardStyle.FROST -> light(
            0xFFDCE6EC, 0x2EFFFFFF, 0xFF13242C, 0x2E466476, 0xFF0F6277,
            listOf(g(330, 40, 130, 90, 0xFFF5C9A8), g(20, 120, 130, 100, 0xFFA9D4DE), g(320, 320, 150, 80, 0xFFC8C4EC), g(60, 340, 140, 70, 0xFFBFE0D2)),
            enter = 0xFF13242C,
        )
        KeyboardStyle.COPPER -> dark(
            0xFF1C120E, 0x4D140C08, 0xFFF2B78F, 0xFF321708, 0xFFF2B78F,
            listOf(g(60, 30, 130, 80, 0xFFB8683C), g(350, 110, 110, 90, 0xFF5A3222), g(310, 340, 150, 70, 0xFFC07A50), g(30, 310, 120, 80, 0xFF3E241A)),
        )
        KeyboardStyle.MINT -> light(
            0xFFDDF1E6, 0x2EFFFFFF, 0xFF0C2F22, 0x291E684C, 0xFF12734F,
            listOf(g(330, 30, 130, 90, 0xFFA5E0C4), g(20, 110, 120, 90, 0xFFD3EFB0), g(300, 330, 150, 80, 0xFFA9DDE0), g(50, 340, 130, 70, 0xFFC4EBD2)),
        )
        KeyboardStyle.GRAPHITE -> dark(
            0xFF131416, 0x4D0A0B0C, 0xFF9CC3FF, 0xFF17181A, 0xF2FFFFFF,
            listOf(g(70, 20, 150, 70, 0xFF6E7379), g(350, 180, 110, 90, 0xFF3C4046), g(120, 350, 170, 60, 0xFF565A60)),
        )
        KeyboardStyle.GOLD -> dark(
            0xFF17120A, 0x4D120D05, 0xFFF3C75F, 0xFF2A1D05, 0xFFF3C75F,
            listOf(g(320, 30, 130, 80, 0xFFC08A2C), g(30, 120, 110, 90, 0xFF5E4214), g(80, 345, 160, 60, 0xFFA8741F), g(350, 300, 100, 80, 0xFF3E2C10)),
        )
        KeyboardStyle.PEACOCK -> dark(
            0xFF04211F, 0x4D031818, 0xFF8FF0CF, 0xFF03291F, 0xFF8FF0CF,
            listOf(g(40, 40, 130, 90, 0xFF12A08E), g(350, 60, 110, 80, 0xFF1560A0), g(330, 330, 140, 80, 0xFF0F8A5C), g(60, 340, 130, 70, 0xFF0E5F7E)),
        )
        KeyboardStyle.PEACH -> light(
            0xFFF8E4DA, 0x2EFFFFFF, 0xFF3A1A14, 0x2996503E, 0xFFC8432F,
            listOf(g(330, 30, 130, 90, 0xFFFFB59A), g(20, 110, 130, 90, 0xFFFFD9A8), g(310, 330, 150, 80, 0xFFF6B3BE), g(50, 340, 140, 70, 0xFFFBD3C2)),
        )
        KeyboardStyle.SKY -> light(
            0xFFD9E8FA, 0x29FFFFFF, 0xFF0E2748, 0x2B265496, 0xFF1B62D1,
            listOf(g(50, 30, 140, 90, 0xFF8FC2F7), g(350, 120, 120, 90, 0xFFB9D2FF), g(310, 340, 150, 70, 0xFFA6E0EE), g(40, 330, 120, 80, 0xFFC9DCFB)),
        )
        else -> null
    }
}
