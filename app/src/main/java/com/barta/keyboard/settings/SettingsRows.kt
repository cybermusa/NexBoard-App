package com.barta.keyboard.settings

import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.barta.keyboard.R
import com.barta.keyboard.ai.SecureStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlin.math.roundToInt

/**
 * Row builders for the settings pages (spec Part E2): switch, value (slider in a dialog), choice
 * (single-choice dialog), text and key (field in a dialog), action, info and group rows, plus
 * cards with dividers and small subheaders. Every row reads its value through a refresher, so
 * [refreshers] brings a page up to date after a reset or a permission answer.
 */
class SettingsRows(private val activity: AppCompatActivity, private val prefs: SharedPreferences) {

    val refreshers = mutableListOf<() -> Unit>()

    val textColor = color(R.color.settings_text)
    val subColor = color(R.color.settings_subtext)
    val accent = color(R.color.settings_accent)
    private val cardColor = color(R.color.settings_card)
    private val raisedColor = color(R.color.settings_raised)
    private val dividerColor = color(R.color.settings_divider)
    val dangerColor = color(R.color.settings_danger)
    private val switchOff = color(R.color.settings_switch_off)

    private fun color(res: Int) = ContextCompat.getColor(activity, res)

    fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    private fun str(@StringRes res: Int) = activity.getString(res)

    fun text(value: CharSequence, sizeSp: Float, color: Int, bold: Boolean = false) =
        TextView(activity).apply {
            text = value
            textSize = sizeSp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    // ---------------------------------------------------------------- cards

    /** A rounded card. Add rows with [add], which puts a 1 dp divider between them. */
    fun card(): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(cardColor)
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        }

    fun add(card: LinearLayout, row: View) {
        if (card.childCount > 0) {
            card.addView(
                View(activity).apply { setBackgroundColor(dividerColor) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                    marginStart = dp(16)
                    marginEnd = dp(16)
                },
            )
        }
        card.addView(row)
    }

    /** Small accent heading above a card on a group page. */
    fun subheader(@StringRes res: Int): TextView =
        text(str(res), 13f, accent, bold = true).apply { setPadding(dp(16), dp(8), dp(16), dp(8)) }

    // ---------------------------------------------------------------- row basics

    private fun rowBase(clickable: Boolean): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            if (clickable) {
                val tv = TypedValue()
                activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setBackgroundResource(tv.resourceId)
                isClickable = true
                isFocusable = true
            }
        }

    /** Title plus an optional second line; returns the column and the second line. */
    private fun texts(title: String, summaryColor: Int = subColor, titleColor: Int = textColor): Pair<LinearLayout, TextView> {
        val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(title, 16f, titleColor))
        val summary = text("", 13f, summaryColor).apply { visibility = View.GONE }
        col.addView(summary)
        return col to summary
    }

    private fun TextView.show(value: CharSequence?) {
        text = value ?: ""
        visibility = if (value.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private val weight get() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) }

    // ---------------------------------------------------------------- rows

    /** A switch; the whole row toggles it. */
    fun switchRow(@StringRes title: Int, @StringRes summary: Int?, key: String, default: Boolean): View {
        val row = rowBase(clickable = true)
        val (col, sub) = texts(str(title))
        sub.show(summary?.let(::str))
        row.addView(col, weight)
        val sw = MaterialSwitch(activity).apply {
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(accent, switchOff),
            )
        }
        val refresh: () -> Unit = { sw.isChecked = prefs.getBoolean(key, default) }
        refresh()
        refreshers += refresh
        sw.setOnCheckedChangeListener { _, checked ->
            if (prefs.getBoolean(key, default) != checked) prefs.edit().putBoolean(key, checked).apply()
        }
        row.setOnClickListener { sw.toggle() }
        row.addView(sw)
        return row
    }

    /** A number: the value in accent under the title; tap opens a slider dialog (OK saves). */
    fun valueRow(@StringRes title: Int, @StringRes summary: Int?, key: String, default: Int, min: Int, max: Int, step: Int, @StringRes format: Int): View {
        val row = rowBase(clickable = true)
        val (col, sub) = texts(str(title), summaryColor = accent)
        row.addView(col, weight)
        fun snap(v: Int): Int {
            val clamped = v.coerceIn(min, max)
            return min + ((clamped - min).toFloat() / step).roundToInt() * step
        }
        val refresh: () -> Unit = { sub.show(activity.getString(format, snap(prefs.getInt(key, default)))) }
        refresh()
        refreshers += refresh
        row.setOnClickListener {
            val big = text("", 32f, accent, bold = true).apply { gravity = Gravity.CENTER }
            val slider = Slider(activity).apply {
                valueFrom = min.toFloat()
                valueTo = max.toFloat()
                stepSize = step.toFloat()
                value = snap(prefs.getInt(key, default)).toFloat()
                setLabelFormatter { activity.getString(format, it.roundToInt()) }
                isTickVisible = false
                addOnChangeListener { _, v, _ -> big.text = activity.getString(format, v.roundToInt()) }
            }
            big.text = activity.getString(format, slider.value.roundToInt())
            val box = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(8), dp(24), 0)
                summary?.let { addView(text(str(it), 13f, subColor).apply { setPadding(0, 0, 0, dp(8)) }) }
                addView(big)
                addView(slider)
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(title)
                .setView(box)
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.dialog_ok) { _, _ ->
                    prefs.edit().putInt(key, slider.value.roundToInt()).apply()
                    refresh()
                }
                .show()
        }
        return row
    }

    /** One of a few choices: the current one as the summary; tap opens a single-choice dialog. */
    fun <E> choiceRow(@StringRes title: Int, options: List<Pair<E, Int>>, get: () -> E, set: (E) -> Unit, note: String? = null): View {
        val row = rowBase(clickable = true)
        val (col, sub) = texts(str(title), summaryColor = accent)
        row.addView(col, weight)
        val noteView = text(note ?: "", 13f, subColor).apply { visibility = if (note.isNullOrEmpty()) View.GONE else View.VISIBLE }
        col.addView(noteView)
        val refresh: () -> Unit = {
            val current = get()
            sub.show(options.firstOrNull { it.first == current }?.second?.let(::str))
        }
        refresh()
        refreshers += refresh
        row.setOnClickListener {
            val current = options.indexOfFirst { it.first == get() }
            MaterialAlertDialogBuilder(activity)
                .setTitle(title)
                .setSingleChoiceItems(options.map { str(it.second) }.toTypedArray(), current) { dialog, which ->
                    set(options[which].first)
                    refresh()
                    dialog.dismiss()
                }
                .setNegativeButton(R.string.dialog_cancel, null)
                .show()
        }
        return row
    }

    /** A choice stored in the keyboard preferences as the enum's name. */
    fun <E : Enum<E>> prefChoiceRow(@StringRes title: Int, key: String, default: E, options: List<Pair<E, Int>>, note: String? = null): View =
        choiceRow(
            title,
            options,
            get = { options.map { it.first }.firstOrNull { it.name == prefs.getString(key, null) } ?: default },
            set = { prefs.edit().putString(key, it.name).apply() },
            note = note,
        )

    /** A text value: its first line as the summary (or "Not set"); tap edits it in a dialog. */
    fun textRow(@StringRes title: Int, get: () -> String, singleLine: Boolean, set: (String) -> Unit): View {
        val row = rowBase(clickable = true)
        val (col, sub) = texts(str(title))
        row.addView(col, weight)
        val refresh: () -> Unit = {
            val v = get().trim()
            sub.show(if (v.isEmpty()) str(R.string.pref_key_none) else v.lineSequence().first().take(80))
            sub.maxLines = 1
            sub.ellipsize = android.text.TextUtils.TruncateAt.END
        }
        refresh()
        refreshers += refresh
        row.setOnClickListener {
            val (box, field) = textField(singleLine, password = false)
            field.setText(get())
            MaterialAlertDialogBuilder(activity)
                .setTitle(title)
                .setView(box)
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.dialog_save) { _, _ ->
                    set(field.text?.toString().orEmpty())
                    refresh()
                    Toast.makeText(activity, R.string.pref_text_saved, Toast.LENGTH_SHORT).show()
                }
                .show()
        }
        return row
    }

    /** A secret key: only a masked form is shown; the dialog has Remove / Cancel / Save. */
    fun keyRow(@StringRes title: Int, secret: SecureStore.Secret, secrets: SecureStore): View {
        val row = rowBase(clickable = true)
        val (col, sub) = texts(str(title), summaryColor = accent)
        row.addView(col, weight)
        val refresh: () -> Unit = {
            val v = secrets.get(secret)
            sub.show(if (v.isEmpty()) str(R.string.pref_key_none) else SecureStore.mask(v))
        }
        refresh()
        refreshers += refresh
        row.setOnClickListener {
            val (box, field) = textField(singleLine = true, password = true)
            field.hint = str(R.string.pref_key_hint)
            MaterialAlertDialogBuilder(activity)
                .setTitle(title)
                .setView(box)
                .setNeutralButton(R.string.pref_key_clear) { _, _ ->
                    secrets.set(secret, "")
                    refresh()
                }
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.dialog_save) { _, _ ->
                    val v = field.text?.toString()?.trim().orEmpty()
                    if (v.isNotEmpty()) {
                        secrets.set(secret, v)
                        refresh()
                        Toast.makeText(activity, R.string.pref_key_saved, Toast.LENGTH_LONG).show()
                    }
                }
                .show()
                .getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL)?.setTextColor(dangerColor)
        }
        return row
    }

    private fun textField(singleLine: Boolean, password: Boolean): Pair<View, TextInputEditText> {
        val layout = TextInputLayout(activity).apply {
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            setBoxCornerRadii(dp(8).toFloat(), dp(8).toFloat(), dp(8).toFloat(), dp(8).toFloat())
            boxStrokeColor = accent
            hintTextColor = ColorStateList.valueOf(accent)
            if (password) endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
        }
        val field = TextInputEditText(layout.context).apply {
            setTextColor(textColor)
            setHintTextColor(subColor)
            textSize = 15f
            if (password) {
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else if (singleLine) {
                isSingleLine = true
            } else {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                minLines = 3
                maxLines = 8
                gravity = Gravity.TOP or Gravity.START
            }
        }
        layout.addView(field)
        val frame = FrameLayout(activity).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(layout)
        }
        return frame to field
    }

    /** A row that runs something; [summary] can be changed later (for example a test result). */
    class ActionRow(val view: View, private val summaryView: TextView) {
        fun setSummary(value: CharSequence?) {
            summaryView.text = value ?: ""
            summaryView.visibility = if (value.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
    }

    fun actionRow(@StringRes title: Int, summary: String? = null, danger: Boolean = false, onClick: (ActionRow) -> Unit): ActionRow {
        val row = rowBase(clickable = true)
        val (col, sub) = texts(str(title), titleColor = if (danger) dangerColor else textColor)
        row.addView(col, weight)
        val action = ActionRow(row, sub)
        action.setSummary(summary)
        row.setOnClickListener { onClick(action) }
        return action
    }

    /** A title and a value, not tappable. */
    fun infoRow(title: String, value: () -> String): View {
        val row = rowBase(clickable = false)
        row.addView(text(title, 16f, textColor), weight)
        val v = text("", 15f, subColor)
        row.addView(v)
        val refresh: () -> Unit = { v.text = value() }
        refresh()
        refreshers += refresh
        return row
    }

    /** A row on the main page that opens a group page. */
    fun groupRow(@DrawableRes icon: Int, @StringRes title: Int, @StringRes summary: Int, onClick: () -> Unit): View {
        val row = rowBase(clickable = true)
        val tile = FrameLayout(activity).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(raisedColor)
            }
        }
        tile.addView(
            ImageView(activity).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(accent)
            },
            FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER),
        )
        row.addView(tile, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(16) })
        val (col, sub) = texts(str(title))
        sub.show(str(summary))
        row.addView(col, weight)
        row.addView(
            ImageView(activity).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = ColorStateList.valueOf(subColor)
            },
            LinearLayout.LayoutParams(dp(24), dp(24)),
        )
        row.setOnClickListener { onClick() }
        return row
    }

    /** Asks before a destructive action; [yes] is drawn in the danger colour. */
    fun confirm(@StringRes title: Int, @StringRes message: Int, @StringRes yes: Int, onYes: () -> Unit) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(yes) { _, _ -> onYes() }
            .show()
            .getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)?.setTextColor(dangerColor)
    }
}
