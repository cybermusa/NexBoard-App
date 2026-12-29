package com.cybermusa.nexboard.keyboard

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.settings.KeyboardStyle

/** Sizes of the keys and boxes, in dp. */
data class KeyShape(
    val hGap: Float = 6f,
    val vGap: Float = 6f,
    val corner: Float = 4f,
    val previewCorner: Float = 4f,
    val popupCorner: Float = 6f,
    /** Row height compared with the Default theme, at the same "Keyboard height" setting. */
    val rowScale: Float = 1f,
    val toolbarHeight: Int = 44,
    /** Space above the first and under the last row of keys; null = the Default theme's fixed padding. */
    val topSpace: Float? = null,
    val bottomSpace: Float? = null,
    /** Extra room between the keyboard and the system's navigation bar. */
    val navigationRoom: Float = 12f,
    /** The upper corners of the whole keyboard. */
    val topCorner: Float = 0f,
    /** The first and last key of the bottom row have fully round ends (Material). */
    val roundEnds: Boolean = true,
)

/**
 * Colours and shapes of the keyboard: [navy] (Default), [material] (light or dark with the phone)
 * and the glass themes ([GlassThemes]), whose keys let the background through. The Default theme's look is fixed: every field added for another theme has the
 * Default look as its default value.
 */
data class KeyboardTheme(
    val background: Int,
    val key: Int,
    val keyPressed: Int,
    val popup: Int,
    val popupSelected: Int,
    val label: Int,
    val hint: Int,
    val icon: Int,
    val accent: Int,
    val toolbarMic: Int,
    /** Key preview colour: the key blended with this colour (spec A3); themes may change both. */
    val previewBlend: Int = 0xFF51607A.toInt(),
    val previewBlendRatio: Float = 0.30f,
    /** Shift, ⌫, Enter, the page keys, comma and full stop. */
    val functionKey: Int = key,
    val functionLabel: Int = label,
    val popupSelectedLabel: Int = label,
    /** Thin lines and outlines in the toolbar and the panels. */
    val line: Int = popup,
    /** Small round buttons on the clipboard cards. */
    val chip: Int = popupSelected,
    /** How much of the keyboard is covered with the background colour under a long-press popup. */
    val popupDim: Float = 0f,
    /** A light background: the system draws its navigation buttons dark. */
    val light: Boolean = false,
    /** The Material arrangement and icons (see [LayoutFactory] and the toolbar). */
    val material: Boolean = false,
    val shape: KeyShape = KeyShape(),
    /** The background of a glass theme; [background] is then its plain colour, for popups and menus. */
    val glass: Glass? = null,
    /** See-through theme: the colour laid over what is behind the keyboard. 0 = not see-through. */
    val tint: Int = 0,
    val digitKey: Int = key,
    val enterKey: Int = functionKey,
    val enterLabel: Int = functionLabel,
    /** The light on the upper edge of the keys and of the keyboard; 0 = none. */
    val keyEdge: Int = 0,
) {
    /** The see-through theme. */
    val clear: Boolean get() = tint != 0
    /** The background is drawn once, behind everything ([GlassDrawable]); keys and panels sit on it. */
    val seeThrough: Boolean get() = glass != null || clear
    /** What the toolbar, the keys and the panels fill their own area with. */
    val surface: Int get() = if (seeThrough) 0 else background
    /** Buttons that look like the bare background until they are pressed. */
    val flatKey: Int get() = if (seeThrough) digitKey else background

    /** The key preview and space-slide box colour. */
    val preview: Int = ColorUtils.blendARGB(key, previewBlend, previewBlendRatio)

    companion object {
        fun of(context: Context, style: KeyboardStyle): KeyboardTheme =
            when (style) {
                KeyboardStyle.DEFAULT -> navy(context)
                KeyboardStyle.MATERIAL -> material(context)
                KeyboardStyle.CLEAR -> GlassThemes.clear(isNight(context))
                else -> GlassThemes.of(style) ?: material(context)
            }

        private fun isNight(context: Context): Boolean =
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

        fun navy(context: Context): KeyboardTheme {
            fun c(id: Int) = ContextCompat.getColor(context, id)
            return KeyboardTheme(
                background = c(R.color.kb_background),
                key = c(R.color.kb_key),
                keyPressed = c(R.color.kb_key_pressed),
                popup = c(R.color.kb_popup),
                popupSelected = c(R.color.kb_popup_selected),
                label = c(R.color.kb_label),
                hint = c(R.color.kb_hint),
                icon = c(R.color.kb_icon),
                accent = c(R.color.kb_accent),
                toolbarMic = c(R.color.kb_toolbar_mic),
            )
        }

        private val materialShape = KeyShape(
            hGap = 4.6f, vGap = 8f, corner = 6f, previewCorner = 12f, popupCorner = 20f, rowScale = 0.87f, toolbarHeight = 40,
            topSpace = 5f, bottomSpace = 10f, navigationRoom = 0f,
        )

        /** Follows the phone's light or dark mode and, on Android 12+, its Material You colours. */
        private fun material(context: Context): KeyboardTheme {
            val night = isNight(context)
            fun phone(id: Int) = ContextCompat.getColor(context, id)
            fun mix(a: Int, b: Int, part: Float) = ColorUtils.blendARGB(a, b, part)
            val background: Int
            val key: Int
            val functionKey: Int
            val label: Int
            val functionLabel: Int
            val hint: Int
            val accent: Int
            val onAccent: Int
            if (Build.VERSION.SDK_INT >= 31) {
                // Material's tone t is the phone colour numbered 1000 - 10 t; tones in between are mixed.
                val neutral = mapOf(
                    10 to phone(android.R.color.system_neutral1_900), 20 to phone(android.R.color.system_neutral1_800),
                    30 to phone(android.R.color.system_neutral1_700), 90 to phone(android.R.color.system_neutral1_100),
                    95 to phone(android.R.color.system_neutral1_50),
                )
                background = if (night) mix(neutral.getValue(10), neutral.getValue(20), 0.2f) else mix(neutral.getValue(90), neutral.getValue(95), 0.8f)
                key = if (night) mix(neutral.getValue(20), neutral.getValue(30), 0.4f) else 0xFFFFFFFF.toInt()
                functionKey = phone(if (night) android.R.color.system_accent2_700 else android.R.color.system_accent2_100)
                label = neutral.getValue(if (night) 90 else 10)
                functionLabel = phone(if (night) android.R.color.system_accent2_100 else android.R.color.system_accent2_900)
                hint = phone(if (night) android.R.color.system_neutral2_200 else android.R.color.system_neutral2_700)
                accent = phone(if (night) android.R.color.system_accent1_200 else android.R.color.system_accent1_600)
                onAccent = if (night) phone(android.R.color.system_accent1_800) else 0xFFFFFFFF.toInt()
            } else {
                fun c(dark: Long, light: Long) = (if (night) dark else light).toInt()
                background = c(0xFF1E1F22, 0xFFEEF0F4)
                key = c(0xFF38393D, 0xFFFFFFFF)
                functionKey = c(0xFF3E4759, 0xFFD9E2F6)
                label = c(0xFFE3E2E6, 0xFF1B1B1F)
                functionLabel = c(0xFFDAE2F9, 0xFF121C2F)
                hint = c(0xFFC4C6D0, 0xFF44464F)
                accent = c(0xFFA9C7FF, 0xFF335F9F)
                onAccent = c(0xFF08305F, 0xFFFFFFFF)
            }
            return KeyboardTheme(
                background = background,
                key = key,
                keyPressed = mix(key, label, 0.16f),
                popup = if (night) mix(key, label, 0.06f) else key,
                popupSelected = accent,
                label = label,
                hint = hint,
                icon = label,
                accent = accent,
                toolbarMic = label,
                previewBlend = mix(functionKey, label, 0.05f),
                previewBlendRatio = 1f,
                functionKey = functionKey,
                functionLabel = functionLabel,
                popupSelectedLabel = onAccent,
                line = mix(background, label, 0.18f),
                chip = functionKey,
                popupDim = 0.62f,
                light = !night,
                material = true,
                shape = materialShape,
            )
        }
    }
}
