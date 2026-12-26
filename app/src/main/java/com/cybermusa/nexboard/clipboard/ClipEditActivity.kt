package com.cybermusa.nexboard.clipboard

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.cybermusa.nexboard.R
import com.google.android.material.button.MaterialButton

/**
 * Lightweight editor activity launched when the user taps Edit on a clipboard card.
 * Allows editing with NexBoard itself and saves straight back into [ClipboardHistory].
 */
class ClipEditActivity : AppCompatActivity() {

    private var clipId: Long = -1L
    private lateinit var editor: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        clipId = intent.getLongExtra(EXTRA_CLIP_ID, -1L)
        val history = ClipboardHistory.get(this)
        val clip = history.getById(clipId)
        if (clip == null || clip.sensitive) {
            finish()
            return
        }

        val bgColor = ContextCompat.getColor(this, R.color.settings_background)
        val cardColor = ContextCompat.getColor(this, R.color.settings_card)
        val raisedColor = ContextCompat.getColor(this, R.color.settings_raised)
        val textColor = ContextCompat.getColor(this, R.color.settings_text)
        val subColor = ContextCompat.getColor(this, R.color.settings_subtext)
        val accentColor = ContextCompat.getColor(this, R.color.settings_accent)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
        }

        val cardBg = GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            setColor(cardColor)
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            setPadding(dp(20), dp(18), dp(20), dp(16))
        }

        val titleView = TextView(this).apply {
            setText(R.string.clip_edit_title)
            textSize = 20f
            setTextColor(textColor)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, dp(12))
        }
        card.addView(titleView)

        val fieldBg = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(raisedColor)
        }
        editor = EditText(this).apply {
            setText(clip.text)
            setSelection(clip.text.length)
            setHint(R.string.clip_edit_hint)
            setTextColor(textColor)
            setHintTextColor(subColor)
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 4
            maxLines = 10
            gravity = Gravity.TOP or Gravity.START
            background = fieldBg
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        card.addView(editor, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, 0)
        }
        val cancelBtn = TextView(this).apply {
            setText(R.string.clip_cancel)
            setTextColor(accentColor)
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { finish() }
        }
        val saveBtn = MaterialButton(this).apply {
            setText(R.string.clip_save)
            isAllCaps = false
            setOnClickListener {
                val updated = editor.text?.toString().orEmpty()
                if (updated.isNotBlank()) {
                    history.update(clipId, updated)
                }
                finish()
            }
        }
        buttons.addView(cancelBtn)
        buttons.addView(saveBtn)
        card.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(wrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        editor.requestFocus()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_CLIP_ID = "clip_id"

        fun launch(context: Context, clipId: Long) {
            val intent = Intent(context, ClipEditActivity::class.java).apply {
                putExtra(EXTRA_CLIP_ID, clipId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }
}
