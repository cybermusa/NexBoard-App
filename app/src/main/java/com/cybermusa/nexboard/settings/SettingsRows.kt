package com.cybermusa.nexboard.settings

import android.animation.ValueAnimator
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.animation.doOnCancel
import androidx.core.animation.doOnEnd
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.widget.doAfterTextChanged
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.ai.SecureStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlin.math.roundToInt

/**
 * Row builders for the settings screen (spec Part E2; v0.7.3: everything opens in place): switch,
 * value (slider in the row), choice (choices under the row), text and key (field in a dialog),
 * action, info, expanding and word rows, the groups, and small subheaders. Every row reads its
 * value through a refresher, so [refreshers] brings the screen up to date after a reset or a
 * permission answer.
 */
class SettingsRows(private val activity: AppCompatActivity, private val prefs: SharedPreferences) {

    val refreshers = mutableListOf<() -> Unit>()

    /** The value row changed last: kept in view when the keyboard grows over it. */
    var changedRow: View? = null

    fun refreshAll() = refreshers.toList().forEach { it() }

    val textColor = color(R.color.settings_text)
    val subColor = color(R.color.settings_subtext)
    val accent = color(R.color.settings_accent)
    private val cardColor = color(R.color.settings_card)
    private val raisedColor = color(R.color.settings_raised)
    private val dividerColor = color(R.color.settings_divider)
    val dangerColor = color(R.color.settings_danger)
    val onAccent = color(R.color.settings_on_accent)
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

    /** A Pixel Expressive rounded card. Add rows with [add], which puts a 1 dp divider between them. */
    fun card(): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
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

    /** Rows that show and hide together, with the same dividers as in a [card]. */
    fun together(vararg rows: View): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            rows.forEach { add(this, it) }
        }

    /** Small accent heading above a settings card. */
    fun subheader(@StringRes res: Int): TextView =
        text(str(res), 13f, accent, bold = true).apply { setPadding(dp(8), dp(12), dp(8), dp(6)) }

    // ---------------------------------------------------------------- row basics

    private fun rowBase(clickable: Boolean): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            if (clickable) ripple(this)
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
    fun switchRow(@StringRes title: Int, @StringRes summary: Int?, key: String, default: Boolean): View =
        switchRow(title, summary, { prefs.getBoolean(key, default) }) { prefs.edit().putBoolean(key, it).apply() }

    fun switchRow(@StringRes title: Int, @StringRes summary: Int?, get: () -> Boolean, set: (Boolean) -> Unit): View {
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
        val refresh: () -> Unit = { sw.isChecked = get() }
        refresh()
        refreshers += refresh
        sw.setOnCheckedChangeListener { _, checked -> if (get() != checked) set(checked) }
        row.setOnClickListener { sw.toggle() }
        row.addView(sw)
        return row
    }

    /**
     * A number on a thick slider. Every step is saved at once, so an open keyboard shows it live.
     * [alone]: the slider stands on the page by itself, not inside a card.
     */
    fun valueRow(@StringRes title: Int, @StringRes summary: Int?, key: String, default: Int, min: Int, max: Int, step: Int, @StringRes format: Int, alone: Boolean = false): View {
        fun snap(v: Int): Int {
            val clamped = v.coerceIn(min, max)
            return min + ((clamped - min).toFloat() / step).roundToInt() * step
        }
        fun current() = snap(prefs.getInt(key, default))
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            if (!alone) setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        lateinit var slider: FatSlider
        val refresh: () -> Unit = { slider.show(current(), current() != snap(default)) }
        fun save(v: Int) {
            val s = snap(v)
            changedRow = box
            if (s != current()) prefs.edit().putInt(key, s).apply()
            refresh()
        }
        slider = FatSlider(
            activity, str(title), min, max, step, if (alone) cardColor else raisedColor,
            format = { activity.getString(format, it) }, onChange = ::save, onReset = { save(default) },
        )
        box.addView(slider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        summary?.let { box.addView(text(str(it), 13f, subColor).apply { setPadding(dp(10), dp(6), dp(10), 0) }) }
        if (alone) {
            box.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) }
        }
        refresh()
        refreshers += refresh
        return box
    }

    /** A pill with one choice filled in. */
    fun <E> segmented(options: List<Pair<E, Int>>, get: () -> E, set: (E) -> Unit): View {
        val pill = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(cardColor, 30)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) }
        }
        val parts = options.map { (value, label) ->
            text(str(label), 14f, textColor).apply {
                gravity = Gravity.CENTER
                minHeight = dp(44)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    set(value)
                    refreshAll()
                }
                pill.addView(this, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        }
        val refresh: () -> Unit = {
            val current = get()
            options.forEachIndexed { i, o ->
                val on = o.first == current
                parts[i].isSelected = on
                parts[i].background = if (on) rounded(accent, 26) else null
                parts[i].setTextColor(if (on) onAccent else textColor)
                parts[i].setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        refresh()
        refreshers += refresh
        return pill
    }

    /** An on/off button: filled when on. A long press says what it does. */
    fun toggleTile(@StringRes title: Int, @StringRes hint: Int?, key: String, default: Boolean): View {
        fun on() = prefs.getBoolean(key, default)
        val tile = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(70)
            setPadding(dp(20), dp(10), dp(14), dp(10))
            clipToOutline = true
        }
        val name = text(str(title), 14.5f, textColor, bold = true)
        val state = text("", 12.5f, subColor)
        tile.addView(name)
        tile.addView(state)
        foregroundRipple(tile)
        tile.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Switch"
                info.isCheckable = true
                @Suppress("DEPRECATION")
                info.isChecked = on()
            }
        }
        val refresh: () -> Unit = {
            val checked = on()
            tile.background = rounded(if (checked) accent else cardColor, if (checked) 18 else 30)
            name.setTextColor(if (checked) onAccent else textColor)
            state.setTextColor(if (checked) color(R.color.settings_on_accent_sub) else subColor)
            state.setText(if (checked) R.string.state_on else R.string.state_off)
        }
        tile.setOnClickListener {
            prefs.edit().putBoolean(key, !on()).apply()
            refreshAll()
        }
        if (hint != null) {
            tile.setOnLongClickListener {
                Toast.makeText(activity, hint, Toast.LENGTH_LONG).show()
                true
            }
        }
        refresh()
        refreshers += refresh
        return tile
    }

    /** [tiles] two to a line; a last one alone takes the whole line. */
    fun tileGrid(vararg tiles: View): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            for (pair in tiles.toList().chunked(2)) {
                val line = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                pair.forEachIndexed { i, tile ->
                    line.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) marginStart = dp(9) })
                }
                addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) })
            }
        }

    fun rounded(fill: Int, radiusDp: Int) = GradientDrawable().apply {
        cornerRadius = dp(radiusDp).toFloat()
        setColor(fill)
    }

    /** A small tappable text used as a button. */
    fun tapText(label: String, sizeSp: Float, @StringRes description: Int, color: Int = accent): TextView =
        text(label, sizeSp, color).apply {
            gravity = Gravity.CENTER
            contentDescription = str(description)
            ripple(this, borderless = true)
        }

    fun ripple(view: View, borderless: Boolean = false) {
        val tv = TypedValue()
        val attr = if (borderless) android.R.attr.selectableItemBackgroundBorderless else android.R.attr.selectableItemBackground
        activity.theme.resolveAttribute(attr, tv, true)
        view.setBackgroundResource(tv.resourceId)
        view.isClickable = true
        view.isFocusable = true
    }

    /** Ripple drawn over a custom rounded background without replacing it. */
    fun foregroundRipple(view: View) {
        val tv = TypedValue()
        activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        view.foreground = ContextCompat.getDrawable(activity, tv.resourceId)
        view.isClickable = true
        view.isFocusable = true
    }

    /** Android 16 Material 3 Expressive segmented list item for the Settings home screen. */
    class ExpressiveItem(val card: LinearLayout, private val shape: GradientDrawable, private val outerPx: Float, private val innerPx: Float) {
        fun setPosition(isFirst: Boolean, isLast: Boolean) {
            val top = if (isFirst) outerPx else innerPx
            val bottom = if (isLast) outerPx else innerPx
            shape.cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
            card.invalidateOutline()
        }
    }

    fun expressiveGroupRow(
        @DrawableRes icon: Int,
        @StringRes title: Int,
        @StringRes summary: Int,
        onClick: () -> Unit,
    ): ExpressiveItem {
        val outer = dp(20).toFloat()
        val inner = dp(4).toFloat()
        val cardShape = GradientDrawable().apply {
            setColor(cardColor)
            cornerRadii = floatArrayOf(inner, inner, inner, inner, inner, inner, inner, inner)
        }
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(68)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = cardShape
            clipToOutline = true
            foregroundRipple(this)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(2)
            }
            setOnClickListener { onClick() }
        }
        val badge = FrameLayout(activity).apply {
            background = GradientDrawable().apply {
                this.shape = GradientDrawable.OVAL
                setColor(raisedColor)
            }
        }
        val iconView = ImageView(activity).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(accent)
        }
        badge.addView(iconView, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        row.addView(badge, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(16) })

        val (col, sub) = texts(str(title))
        (col.getChildAt(0) as TextView).apply {
            textSize = 16f
            setTypeface(typeface, Typeface.NORMAL)
        }
        sub.apply {
            setPadding(0, dp(2), 0, 0)
            show(str(summary))
        }
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return ExpressiveItem(row, cardShape, outer, inner)
    }

    /** One of a few choices: the current one as the summary; tap opens the choices under the row. */
    fun <E> choiceRow(@StringRes title: Int, options: List<Pair<E, Int>>, get: () -> E, set: (E) -> Unit, note: String? = null): View {
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val row = rowBase(clickable = true)
        val (col, sub) = texts(str(title), summaryColor = accent)
        row.addView(col, weight)
        if (!note.isNullOrEmpty()) col.addView(text(note, 13f, subColor))
        val arrow = chevron()
        row.addView(arrow, LinearLayout.LayoutParams(dp(24), dp(24)))
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, 0, 0, dp(8))
        }
        var opened = false
        fun open(show: Boolean) {
            opened = show
            slide(list, show)
            turn(arrow, show)
        }
        val buttons = options.map { (value, label) ->
            RadioButton(activity).apply {
                text = str(label)
                textSize = 15f
                setTextColor(this@SettingsRows.textColor)
                buttonTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, subColor))
                minimumHeight = dp(44)
                setPadding(dp(8), 0, 0, 0)
                list.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(16) })
                tag = value
            }
        }
        val refresh: () -> Unit = {
            val current = get()
            sub.show(options.firstOrNull { it.first == current }?.second?.let(::str))
            options.forEachIndexed { i, o -> buttons[i].isChecked = o.first == current }
        }
        options.forEachIndexed { i, o ->
            buttons[i].setOnClickListener {
                set(o.first)
                refresh()
                open(false)
            }
        }
        refresh()
        refreshers += refresh
        row.setOnClickListener { open(!opened) }
        box.addView(row)
        box.addView(list)
        return box
    }

    private fun chevron() = ImageView(activity).apply {
        setImageResource(R.drawable.ic_chevron_right)
        imageTintList = ColorStateList.valueOf(subColor)
        rotation = 90f
    }

    /** Points a [chevron] down (closed) or up (open). */
    private fun turn(arrow: View, open: Boolean) {
        arrow.animate().rotation(if (open) 270f else 90f).setDuration(EXPAND_MS).start()
    }

    /**
     * A row that opens more under itself. [fill] builds the inside each time it opens; it is
     * dropped again on closing. [value] is the text on the right.
     */
    fun expandRow(@StringRes title: Int, summary: String?, value: (() -> String)?, fill: (LinearLayout) -> Unit): View {
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val row = rowBase(clickable = true)
        val (col, sub) = texts(str(title))
        sub.show(summary)
        row.addView(col, weight)
        if (value != null) {
            val v = text("", 15f, subColor).apply { setPadding(0, 0, dp(8), 0) }
            row.addView(v)
            val refresh: () -> Unit = { v.text = value() }
            refresh()
            refreshers += refresh
        }
        val arrow = chevron()
        row.addView(arrow, LinearLayout.LayoutParams(dp(24), dp(24)))
        val inside = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(12))
            visibility = View.GONE
        }
        var open = false
        row.setOnClickListener {
            open = !open
            if (open) {
                inside.removeAllViews()
                fill(inside)
            }
            slide(inside, open) { inside.removeAllViews() }
            turn(arrow, open)
        }
        box.addView(row)
        box.addView(inside)
        return box
    }

    /** One word in a list with a small action on the right ("Delete", "Restore"). */
    fun wordRow(word: String, note: String?, @StringRes action: Int, danger: Boolean, onAction: () -> Unit): View =
        LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            addView(text(word, 16f, textColor), weight)
            if (note != null) addView(text(note, 13f, subColor).apply { setPadding(0, 0, dp(12), 0) })
            addView(
                text(str(action), 14f, if (danger) dangerColor else accent, bold = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(8), 0, dp(8), 0)
                    contentDescription = str(action) + " " + word
                    ripple(this)
                    setOnClickListener { onAction() }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)),
            )
        }

    /** A text button inside an opened row ("Show more", "Save as a file"). */
    fun linkButton(label: String, onClick: () -> Unit): View =
        text(label, 15f, accent, bold = true).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(44)
            ripple(this)
            setOnClickListener { onClick() }
        }

    /** A one-line field for searching. The keyboard learns and suggests nothing in it. */
    fun searchField(@StringRes hint: Int, onChange: (String) -> Unit): EditText =
        EditText(activity).apply {
            this.hint = str(hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            isSingleLine = true
            textSize = 15f
            setTextColor(this@SettingsRows.textColor)
            setHintTextColor(subColor)
            backgroundTintList = ColorStateList.valueOf(accent)
            doAfterTextChanged { onChange(it?.toString().orEmpty()) }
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
    /** [help] says what to write: under the title while the field is empty, and in the dialog. */
    fun textRow(@StringRes title: Int, get: () -> String, singleLine: Boolean, @StringRes help: Int? = null, set: (String) -> Unit): View {
        val row = rowBase(clickable = true)
        val (col, sub) = texts(str(title))
        row.addView(col, weight)
        val refresh: () -> Unit = {
            val v = get().trim()
            sub.show(if (v.isEmpty()) str(help ?: R.string.pref_key_none) else v.lineSequence().first().take(80))
            sub.maxLines = if (v.isEmpty()) 4 else 1
            sub.ellipsize = android.text.TextUtils.TruncateAt.END
        }
        refresh()
        refreshers += refresh
        row.setOnClickListener {
            val (box, field) = textField(singleLine, password = false)
            field.setText(get())
            MaterialAlertDialogBuilder(activity)
                .setTitle(title)
                .apply { if (help != null) setMessage(help) }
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

    /** Two fields in one dialog. It stays open while [save] answers false, showing [problem]. */
    fun pairDialog(@StringRes title: Int, @StringRes firstHint: Int, @StringRes secondHint: Int, @StringRes problem: Int, save: (String, String) -> Boolean) {
        val (firstBox, first) = textField(singleLine = true, password = false)
        first.hint = str(firstHint)
        first.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val (secondBox, second) = textField(singleLine = false, password = false)
        second.hint = str(secondHint)
        // An address or an email is taken as typed: no capital put in by itself.
        second.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        val both = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(firstBox)
            addView(secondBox)
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setView(both)
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.dialog_save, null)
            .create()
        dialog.setOnShowListener {
            // Set here, so a wrong entry does not close the dialog and lose what was typed.
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                if (save(first.text?.toString().orEmpty().trim(), second.text?.toString().orEmpty())) {
                    dialog.dismiss()
                } else {
                    Toast.makeText(activity, problem, Toast.LENGTH_LONG).show()
                }
            }
        }
        dialog.show()
    }

    /** A secret key: only a masked form is shown; the dialog has Remove (or, without a key, Get a key) / Cancel / Save. */
    fun keyRow(@StringRes title: Int, secret: SecureStore.Secret, secrets: SecureStore, onGetKey: () -> Unit): View {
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
            val hasKey = secrets.has(secret)
            field.hint = str(R.string.pref_key_hint)
            MaterialAlertDialogBuilder(activity)
                .setTitle(title)
                .setView(box)
                .setNeutralButton(if (hasKey) R.string.pref_key_clear else R.string.pref_key_get_short) { _, _ ->
                    if (hasKey) {
                        secrets.set(secret, "")
                        refreshAll()
                    } else {
                        onGetKey()
                    }
                }
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.dialog_save) { _, _ ->
                    val v = field.text?.toString()?.trim().orEmpty()
                    if (v.isNotEmpty()) {
                        secrets.set(secret, v)
                        refreshAll()
                        Toast.makeText(activity, R.string.pref_key_saved, Toast.LENGTH_LONG).show()
                    }
                }
                .show()
                .getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL)?.setTextColor(if (hasKey) dangerColor else accent)
        }
        return row
    }

    /** A field for a dialog, in its frame. */
    fun textField(singleLine: Boolean, password: Boolean): Pair<View, TextInputEditText> {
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

    /**
     * A settings group: a card with a header; tapping it opens the group's rows under it. Each
     * group has its own colour ([colorRes]). While it is open, its icon is filled and its title and
     * outline have that colour, so it is clear where the open group starts and ends.
     */
    inner class Group(@DrawableRes icon: Int, @StringRes title: Int, @StringRes summary: Int, @ColorRes colorRes: Int, private val fill: (LinearLayout) -> Unit) {
        private val color = color(colorRes)
        val card: LinearLayout = card().apply { (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(8) }
        private val cardShape = card.background as GradientDrawable
        private val header = rowBase(clickable = true)
        private val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        private val arrow = chevron()
        private val tileShape = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        private val iconView = ImageView(activity).apply { setImageResource(icon) }
        private val titleView: TextView
        private var animator: ValueAnimator? = null
        /** How far the group is open: 0 closed, 1 open. */
        private var part = 0f
        /** The refreshers of the rows inside, dropped when the group closes. */
        private var own: List<() -> Unit> = emptyList()
        var isOpen = false
            private set

        init {
            val tile = FrameLayout(activity).apply { background = tileShape }
            tile.addView(iconView, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            header.addView(tile, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(16) })
            val (col, sub) = texts(str(title))
            titleView = col.getChildAt(0) as TextView
            sub.show(str(summary))
            header.addView(col, weight)
            header.addView(arrow, LinearLayout.LayoutParams(dp(24), dp(24)))
            describe()
            look(0f)
            card.addView(header)
            card.addView(body)
        }

        fun onTap(action: () -> Unit) = header.setOnClickListener { action() }

        private fun describe() = ViewCompat.setStateDescription(header, str(if (isOpen) R.string.group_open else R.string.group_closed))

        /** The colours for a group that is [f] open (0 to 1). */
        private fun look(f: Float) {
            part = f
            val dim = ColorUtils.blendARGB(cardColor, color, 0.18f)
            cardShape.setColor(ColorUtils.blendARGB(cardColor, color, OPEN_TINT * f))
            tileShape.setColor(ColorUtils.blendARGB(dim, color, f))
            iconView.imageTintList = ColorStateList.valueOf(ColorUtils.blendARGB(color, cardColor, f))
            arrow.imageTintList = ColorStateList.valueOf(ColorUtils.blendARGB(subColor, color, f))
            arrow.rotation = 90f + 180f * f
            titleView.setTextColor(ColorUtils.blendARGB(textColor, color, f))
        }

        private fun slide(to: Float, full: Int, done: () -> Unit) {
            animator = ValueAnimator.ofFloat(part, to).apply {
                duration = EXPAND_MS
                interpolator = EASE
                addUpdateListener {
                    look(it.animatedValue as Float)
                    body.alpha = part
                    body.layoutParams.height = (full * part).toInt()
                    body.requestLayout()
                }
                doOnEnd { if (part == to) done() } // not when another animation took over
                start()
            }
        }

        /** Opens the group; [done] runs when it has its full height. */
        fun open(animate: Boolean, done: () -> Unit) {
            if (isOpen) return
            isOpen = true
            describe()
            animator?.cancel()
            body.removeAllViews() // still closing: the old rows are there
            val before = refreshers.size
            fill(body)
            own = refreshers.drop(before)
            body.visibility = View.VISIBLE
            fun whole() {
                body.alpha = 1f
                body.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
                body.requestLayout()
                body.post(done)
            }
            if (!animate || card.width == 0) {
                look(1f)
                whole()
            } else {
                slide(1f, fullHeight(body, card.width)) { whole() }
            }
        }

        fun close(animate: Boolean) {
            if (!isOpen) return
            isOpen = false
            describe()
            animator?.cancel()
            refreshers.removeAll(own)
            own = emptyList()
            fun gone() {
                body.visibility = View.GONE
                body.removeAllViews()
            }
            if (!animate || body.height == 0) {
                look(0f)
                gone()
            } else {
                slide(0f, (body.height / part.coerceAtLeast(0.01f)).toInt()) { gone() }
            }
        }
    }

    private fun fullHeight(view: View, width: Int): Int {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        return view.measuredHeight
    }

    /** Slides the part under a row open or closed; [closed] runs when it is gone. */
    private fun slide(view: View, open: Boolean, closed: () -> Unit = {}) {
        (view.getTag(R.id.slide_animator) as? ValueAnimator)?.cancel()
        val from = if (view.visibility == View.VISIBLE) view.height else 0
        view.visibility = View.VISIBLE
        val width = (view.parent as View).width
        val to = if (open) fullHeight(view, width) else 0
        var stopped = false
        val animator = ValueAnimator.ofInt(from, to).apply {
            duration = EXPAND_MS
            interpolator = EASE
            addUpdateListener {
                view.layoutParams.height = it.animatedValue as Int
                view.requestLayout()
            }
            doOnCancel { stopped = true }
            doOnEnd {
                if (stopped) return@doOnEnd
                view.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
                if (!open) {
                    view.visibility = View.GONE
                    closed()
                }
                view.requestLayout()
            }
        }
        view.setTag(R.id.slide_animator, animator)
        animator.start()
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

    companion object {
        /** How much of its own colour an open group's card takes. */
        const val OPEN_TINT = 0.06f
        const val EXPAND_MS = 260L
        private val EASE = PathInterpolator(0.3f, 0f, 0.1f, 1f)
    }
}
