package com.cybermusa.nexboard.keyboard

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.cybermusa.nexboard.R

/**
 * The Latin font of the Material theme: Google Sans (SIL Open Font License, see
 * `docs/licenses/GoogleSans-OFL.txt`), cut down to Latin letters, digits and symbols. Bangla text
 * keeps Kalpurush ([BanglaFont]); anything else falls back to the phone's fonts.
 */
object KeyFonts {
    @Volatile private var regularFace: Typeface? = null
    @Volatile private var mediumFace: Typeface? = null

    fun regular(context: Context): Typeface =
        regularFace ?: load(context, R.font.google_sans_regular, "sans-serif").also { regularFace = it }

    fun medium(context: Context): Typeface =
        mediumFace ?: load(context, R.font.google_sans_medium, "sans-serif-medium").also { mediumFace = it }

    private fun load(context: Context, id: Int, fallback: String): Typeface =
        runCatching { ResourcesCompat.getFont(context.applicationContext, id) }.getOrNull()
            ?: Typeface.create(fallback, Typeface.NORMAL)
}
