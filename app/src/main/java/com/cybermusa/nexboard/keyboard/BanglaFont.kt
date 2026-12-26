package com.cybermusa.nexboard.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface

/**
 * The font for Bangla text on the keys, popups and suggestions: uses the phone's default system
 * sans-serif Bangla font (Noto Sans Bengali), matching Gboard instead of bundled Kalpurush.
 */
object BanglaFont {
    const val SCALE = 1f

    @Suppress("UNUSED_PARAMETER")
    fun typeface(context: Context): Typeface = Typeface.DEFAULT

    fun isBangla(text: CharSequence): Boolean = text.any { it in 'ঀ'..'৿' }

    fun drawText(canvas: Canvas, text: String, x: Float, y: Float, paint: Paint) {
        canvas.drawText(text, x, y, paint)
    }

    /**
     * Sets [paint]'s typeface for [text] (system default Bangla for Bangla, [latin] otherwise)
     * and returns the size factor to apply to its text size.
     */
    fun apply(context: Context, paint: Paint, text: CharSequence, latin: Typeface = Typeface.DEFAULT): Float =
        if (isBangla(text)) {
            paint.typeface = if (latin.isBold) Typeface.DEFAULT_BOLD else typeface(context)
            SCALE
        } else {
            paint.typeface = latin
            1f
        }
}
