package com.cybermusa.nexboard.toolbar

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.emoji.EmojiData
import com.cybermusa.nexboard.keyboard.BanglaFont
import com.cybermusa.nexboard.keyboard.KeyFonts
import com.cybermusa.nexboard.keyboard.KeyboardTheme
import com.cybermusa.nexboard.panel.PanelUi
import kotlin.math.abs

/** The toolbar buttons, left to right. */
enum class ToolbarButton { TOGGLE, EMOJI, CLIPBOARD, TEXT_EDIT, NUMPAD, AI, SETTINGS, MIC }

/**
 * The strip above the keys: toggle | emoji | clipboard | text-edit | 123 | AI ✨ | ⋯ | mic.
 *
 * The toggle hides the middle buttons (only the toggle and mic stay). Phase 5 shows the 3-slot
 * suggestion strip in [buttonArea] while typing, with the toggle and mic still visible. The strip
 * also gives the key preview and the long-press popup room above the number row.
 *
 * Material theme: menu | emoji | clipboard | text-edit | 123 | AI ✨ | settings | mic in a circle,
 * with icons sized like Google's keyboard. The first button opens the menu with all the tools (see
 * `panel.MenuPanelView`), or brings the buttons back while the suggestions show.
 *
 * Long-press any middle button and drag left or right to reorder the toolbar buttons in place.
 */
@SuppressLint("ViewConstructor")
class ToolbarView(
    context: Context,
    private val theme: KeyboardTheme,
    private val onButton: (ToolbarButton, View) -> Unit,
    /** A suggestion was tapped. */
    private val onSuggestion: (String, View) -> Unit,
    /** The ••• under the middle suggestion was tapped. */
    private val onMoreSuggestions: (View) -> Unit,
    /** "Remove" was tapped after a long-press on a suggestion (spec D9). */
    private val onRemoveSuggestion: (String) -> Unit,
    /** Initial order of the movable middle buttons. */
    initialOrder: List<ToolbarButton> = DEFAULT_ORDER,
    /** Called when the user finishes dragging a toolbar button to a new slot. */
    private val onOrderChanged: (List<ToolbarButton>) -> Unit = {},
) : FrameLayout(context) {

    /** The middle buttons; hidden by the toggle, and where phase 5 shows suggestions. */
    val buttonArea: LinearLayout
    private val buttons = mutableMapOf<ToolbarButton, View>()
    private val numpadLabel: TextView
    private var collapsed = false
    private var activeButton: ToolbarButton? = null
    private val middleOrder = normalizeOrder(initialOrder).toMutableList()
    private val dragHandler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    /** The 3-slot suggestion strip, shown in place of [buttonArea] while typing. */
    private val strip: LinearLayout
    private val quickPillContainer: FrameLayout
    private val quickPillIcon: ImageView
    private val quickPillLabel: TextView
    private var quickPillAction: ((View) -> Unit)? = null
    private val slots = mutableListOf<TextView>()
    private val more: TextView
    private var suggestions: List<String> = emptyList()
    /** The word a long-press asked to remove, while Remove / Cancel show (spec D9). */
    private var removing: String? = null
    private val endRemoveRunnable = Runnable { endRemove() }
    /** The T button: a fixed T inside two arrows that turn on every tap (like Ridmik's). */
    private val toggleRing: ImageView
    private val material = theme.material

    init {
        setBackgroundColor(theme.surface)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        clipChildren = false
        clipToPadding = false
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        if (material) row.setPadding(0, 0, 0, dp(3)) // the icons a little up, away from the keys

        buttonArea = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }

        toggleRing = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_toolbar_toggle_ring)?.mutate()?.apply { setTint(theme.label) })
        }
        val toggle = FrameLayout(context).apply {
            setBackgroundResource(ripple())
            isClickable = true
            contentDescription = context.getString(if (material) R.string.toolbar_menu else R.string.toolbar_toggle)
            setOnClickListener { onButton(ToolbarButton.TOGGLE, it) }
            if (!material) addView(toggleRing, LayoutParams(dp(26), dp(26), Gravity.CENTER))
            addView(ImageView(context).apply {
                val res = if (material) R.drawable.ic_m_menu else R.drawable.ic_toolbar_toggle_t
                setImageDrawable(ContextCompat.getDrawable(context, res)?.mutate()?.apply { setTint(theme.label) })
            }, if (material) LayoutParams(dp(24), dp(24), Gravity.CENTER) else LayoutParams(dp(26), dp(26), Gravity.CENTER))
        }
        row.addView(toggle, end())
        val middle = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }
        middle.addView(buttonArea, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        strip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = GONE
        }
        // Slot order: second best | best | third best (the best one sits in the middle).
        val divWidth = PanelUi.dp(context, if (material) 1.25f else 1f).coerceAtLeast(1)
        val divHeight = dp(if (material) 22 else 20)
        val divColor = if (material) ColorUtils.blendARGB(theme.background, theme.label, 0.28f) else theme.line
        for (i in 0 until 3) {
            if (i > 0) {
                val divider = View(context).apply {
                    background = PanelUi.rounded(divColor, divWidth / 2f)
                }
                strip.addView(divider, LinearLayout.LayoutParams(divWidth, divHeight))
            }
            val slot = TextView(context).apply {
                gravity = Gravity.CENTER
                textSize = if (material) 17f else 15f
                includeFontPadding = false
                if (material) {
                    typeface = KeyFonts.regular(context)
                    letterSpacing = 0f
                }
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(theme.label)
                setBackgroundResource(ripple())
                setPadding(dp(4), 0, dp(4), 0)
                val index = i
                setOnClickListener { v -> onSlotTap(index, v) }
                setOnLongClickListener { v ->
                    val word = v.tag as? String
                    if (removing == null && word != null && !EmojiData.isEmoji(word)) {
                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        askRemove(word)
                        true
                    } else {
                        false
                    }
                }
            }
            slots += slot
            if (i == 1) {
                val cell = FrameLayout(context)
                cell.addView(slot, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                strip.addView(cell, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.25f))
            } else {
                strip.addView(slot, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            }
        }
        more = TextView(context).apply {
            text = "•••"
            textSize = 9f
            gravity = Gravity.CENTER
            setTextColor(theme.hint)
            contentDescription = context.getString(R.string.suggest_more)
            setOnClickListener { onMoreSuggestions(it) }
        }
        ((slots[1].parent) as FrameLayout).addView(more, LayoutParams(dp(36), dp(14), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        middle.addView(strip, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        quickPillIcon = ImageView(context)
        quickPillLabel = TextView(context).apply {
            setTextColor(theme.label)
            textSize = 14f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = dp(185)
            includeFontPadding = false
            if (material) typeface = KeyFonts.regular(context)
        }
        val pillBg = PanelUi.rounded(if (theme.light || theme.seeThrough) theme.chip else 0xFF2E3033.toInt(), dp(18).toFloat())
        val pillBody = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = PanelUi.pressable(pillBg, theme)
            setPadding(dp(14), dp(6), dp(16), dp(6))
            addView(quickPillIcon, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) })
            addView(quickPillLabel)
            setOnClickListener { v -> quickPillAction?.invoke(v) }
        }
        quickPillContainer = FrameLayout(context).apply {
            visibility = GONE
            addView(pillBody, LayoutParams(LayoutParams.WRAP_CONTENT, dp(34), Gravity.CENTER))
        }
        middle.addView(quickPillContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        row.addView(middle, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 5f))
        val mic = icon(ToolbarButton.MIC, if (material) R.drawable.ic_m_mic else R.drawable.ic_tb_mic, R.string.toolbar_mic)
        if (material) {
            val circle = FrameLayout(context)
            mic.background = PanelUi.pressable(PanelUi.rounded(theme.key, dp(17).toFloat()), theme)
            mic.setPadding(0, 0, 0, 0)
            circle.addView(mic, LayoutParams(dp(34), dp(34), Gravity.CENTER))
            row.addView(circle, end())
        } else {
            row.addView(mic, end())
        }

        numpadLabel = TextView(context)
        addButtons()
        setActive(null)
    }

    /** Equal 1/7 slot width for Menu and Mic (matches Gboard's 7-slot toolbar spacing). */
    private fun end() = LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)

    /** Updates the middle button list/order when customized from Menu or synced from settings. */
    fun setOrder(order: List<ToolbarButton>) {
        val normalized = normalizeOrder(order)
        if (normalized == middleOrder) return
        middleOrder.clear()
        middleOrder.addAll(normalized)
        buttonArea.removeAllViews()
        middleOrder.forEach { button ->
            val v = buttons[button] ?: createMiddleButton(button).also { enableDragReorder(button, it) }
            addToArea(v)
        }
        setActive(activeButton)
    }

    private fun addButtons() {
        middleOrder.forEach { button ->
            val v = createMiddleButton(button)
            enableDragReorder(button, v)
            addToArea(v)
        }
    }

    private fun createMiddleButton(button: ToolbarButton): View = when (button) {
        ToolbarButton.EMOJI -> makeTool(ToolbarButton.EMOJI, R.drawable.ic_tb_emoji, R.drawable.ic_m_emoji, 20, R.string.toolbar_emoji)
        ToolbarButton.CLIPBOARD -> makeTool(ToolbarButton.CLIPBOARD, R.drawable.ic_tb_clipboard, R.drawable.ic_m_clipboard, 20, R.string.toolbar_clipboard)
        ToolbarButton.TEXT_EDIT -> makeTool(ToolbarButton.TEXT_EDIT, R.drawable.ic_tb_text_edit, R.drawable.ic_tb_text_edit, 23, R.string.toolbar_text_edit)
        ToolbarButton.NUMPAD -> {
            numpadLabel.apply {
                text = "123"
                textSize = 8.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                includeFontPadding = false
                setPadding(0, 0, 0, 0)
                contentDescription = context.getString(R.string.toolbar_numpad)
            }
            FrameLayout(context).apply {
                setBackgroundResource(ripple())
                isClickable = true
                setOnClickListener { onButton(ToolbarButton.NUMPAD, it) }
                val side = dp(if (material) 19 else 17)
                addView(numpadLabel, LayoutParams(side, side, Gravity.CENTER))
            }.also { buttons[ToolbarButton.NUMPAD] = it }
        }
        ToolbarButton.AI -> makeTool(ToolbarButton.AI, R.drawable.ic_tb_ai, R.drawable.ic_m_ai, 22, R.string.toolbar_ai)
        ToolbarButton.SETTINGS -> makeTool(ToolbarButton.SETTINGS, R.drawable.ic_tb_more, R.drawable.ic_m_settings, 21, R.string.toolbar_settings)
        else -> View(context)
    }

    /** A middle button: the Default theme's icon, or in Material the other one, [size] dp large. */
    private fun makeTool(button: ToolbarButton, plain: Int, google: Int, size: Int, description: Int): View {
        val view = icon(button, if (material) google else plain, description)
        if (material) {
            val pad = (dp(theme.shape.toolbarHeight - 3) - dp(size)) / 2
            view.setPadding(0, pad, 0, pad)
            view.scaleType = ImageView.ScaleType.FIT_CENTER
        }
        return view
    }

    /**
     * Long-press and slide left/right on any middle toolbar button to move it to another slot.
     * Short taps continue to fire the button's normal click action.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun enableDragReorder(button: ToolbarButton, view: View) {
        var downRawX = 0f
        var lastRawX = 0f
        var dragging = false
        var moved = false
        /** The finger left the spot it pressed, so lifting it is not a tap. */
        var slid = false
        var startIndex = -1

        val startDrag = Runnable {
            dragging = true
            moved = false
            startIndex = middleOrder.indexOf(button)
            view.parent?.requestDisallowInterceptTouchEvent(true)
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            view.elevation = dp(6).toFloat()
            view.background = PanelUi.rounded(theme.popup, dp(12).toFloat())
            view.animate().scaleX(1.16f).scaleY(1.16f).setDuration(110L).start()
        }

        view.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    lastRawX = ev.rawX
                    dragging = false
                    moved = false
                    slid = false
                    dragHandler.removeCallbacks(startDrag)
                    dragHandler.postDelayed(startDrag, DRAG_HOLD_MS)
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) {
                        if (abs(ev.rawX - downRawX) > touchSlop) {
                            dragHandler.removeCallbacks(startDrag)
                        }
                        return@setOnTouchListener false
                    }
                    if (abs(ev.rawX - downRawX) > touchSlop) slid = true
                    val dx = ev.rawX - lastRawX
                    lastRawX = ev.rawX
                    val currentIndex = middleOrder.indexOf(button)
                    if (currentIndex < 0) return@setOnTouchListener true
                    val slotWidth = v.width.coerceAtLeast(1)
                    val maxLeft = -(currentIndex * slotWidth).toFloat()
                    val maxRight = ((middleOrder.lastIndex - currentIndex) * slotWidth).toFloat()
                    v.translationX = (v.translationX + dx).coerceIn(maxLeft, maxRight)

                    // Swap with neighbor once dragged past half a slot width.
                    val half = slotWidth * 0.52f
                    if (v.translationX > half && currentIndex < middleOrder.lastIndex) {
                        swapMiddle(currentIndex, currentIndex + 1, v, -slotWidth.toFloat())
                        moved = true
                    } else if (v.translationX < -half && currentIndex > 0) {
                        swapMiddle(currentIndex, currentIndex - 1, v, slotWidth.toFloat())
                        moved = true
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragHandler.removeCallbacks(startDrag)
                    if (!dragging) return@setOnTouchListener false
                    dragging = false
                    v.isPressed = false
                    v.animate()
                        .translationX(0f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(130L)
                        .setInterpolator(DecelerateInterpolator())
                        .withEndAction {
                            v.elevation = 0f
                            v.setBackgroundResource(ripple())
                        }
                        .start()
                    if (moved && middleOrder.indexOf(button) != startIndex) {
                        onOrderChanged(middleOrder.toList())
                    }
                    // Held a little long but never slid: still a normal press of the button.
                    if (ev.actionMasked == MotionEvent.ACTION_UP && !moved && !slid) v.performClick()
                    true
                }
                else -> dragging
            }
        }
    }

    /** Swaps two adjacent middle buttons and animates the displaced neighbor smoothly. */
    private fun swapMiddle(from: Int, to: Int, draggedView: View, offsetX: Float) {
        val movedButton = middleOrder.removeAt(from)
        middleOrder.add(to, movedButton)

        val neighbor = buttonArea.getChildAt(to)
        // Move the neighbour, not the dragged button: removing a view cancels its touch,
        // which used to end the drag after one slot.
        buttonArea.removeViewAt(to)
        buttonArea.addView(neighbor, from)

        // Keep the dragged view visually under the finger after its layout slot shifts.
        draggedView.translationX += offsetX
        draggedView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

        // Slide the displaced neighbor into its new slot.
        if (neighbor != null && neighbor !== draggedView) {
            neighbor.animate().cancel()
            neighbor.translationX = -offsetX
            neighbor.animate().translationX(0f).setDuration(140L).setInterpolator(DecelerateInterpolator()).start()
        }
        onOrderChanged(middleOrder.toList())
    }

    /**
     * Highlights the button of the open page (emoji, clipboard, text-edit or numpad). Like Ridmik,
     * the icons are filled and soft grey; the mic is a darker grey and the AI icon keeps its green.
     */
    fun setActive(active: ToolbarButton?) {
        activeButton = active
        buttons.forEach { (b, v) ->
            val color = when {
                b == active -> theme.accent
                b == ToolbarButton.MIC -> theme.toolbarMic
                else -> theme.label
            }
            when {
                b == ToolbarButton.AI && !material -> Unit
                b == ToolbarButton.NUMPAD -> {
                    // A filled square with the digits cut out in the background colour.
                    numpadLabel.setTextColor(theme.background)
                    numpadLabel.background = GradientDrawable().apply {
                        cornerRadius = dp(4).toFloat()
                        setColor(color)
                    }
                }
                v is ImageButton -> v.drawable?.setTint(color)
            }
        }
    }

    /** A dot on the settings button: a new version of NexBoard is waiting there. */
    fun showUpdateDot(show: Boolean) {
        val button = buttons[ToolbarButton.SETTINGS] ?: return
        if (show == (button.foreground != null)) return
        button.foreground = if (!show) null else {
            val dot = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(context, R.color.settings_ok))
            }
            LayerDrawable(arrayOf(dot)).apply {
                setLayerSize(0, dp(7), dp(7))
                setLayerGravity(0, Gravity.CENTER)
                setLayerInset(0, dp(20), 0, 0, dp(16))
            }
        }
        button.contentDescription = context.getString(if (show) R.string.toolbar_settings_update else R.string.toolbar_settings)
    }

    /** The toggle: hide or show the middle buttons. */
    fun toggleCollapsed() {
        collapsed = !collapsed
        spinToggle()
        updateMiddle()
    }

    /** T pressed while suggestions show: back to the buttons. */
    fun showButtons() {
        collapsed = false
        suggestions = emptyList()
        spinToggle()
        updateMiddle()
    }

    /** The arrows turn half a circle; the T stays upright. */
    private fun spinToggle() {
        toggleRing.animate().cancel()
        val from = toggleRing.rotation % 360f
        toggleRing.rotation = from
        toggleRing.animate().rotation(from + 180f).setDuration(320L)
            .setInterpolator(DecelerateInterpolator(1.5f)).start()
    }

    private fun onSlotTap(index: Int, v: View) {
        val word = removing
        if (word == null) {
            (v.tag as? String)?.let { onSuggestion(it, v) }
            return
        }
        // While asking: slot 1 is Remove, slot 2 Cancel.
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (index == 1) {
            removing = null
            removeCallbacks(endRemoveRunnable)
            onRemoveSuggestion(word)
        } else if (index == 2) {
            endRemove()
        }
    }

    /** Long-press on a suggestion: for up to 4 s the slots show the word, Remove and Cancel. */
    private fun askRemove(word: String) {
        removing = word
        val labels = listOf(word, context.getString(R.string.suggest_remove), context.getString(R.string.suggest_cancel))
        slots.forEachIndexed { i, slot ->
            slot.textScaleX = 1f
            slot.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (material) 17f else 15f)
            slot.text = labels[i]
            slot.isClickable = i > 0
            val face = if (i == 0 && BanglaFont.isBangla(word)) BanglaFont.typeface(context) else null
            slot.setTypeface(face, if (i == 1) Typeface.BOLD else Typeface.NORMAL)
            slot.setTextColor(if (i == 0) theme.hint else theme.label)
        }
        more.visibility = GONE
        removeCallbacks(endRemoveRunnable)
        postDelayed(endRemoveRunnable, REMOVE_ASK_MS)
    }

    /** Cancel, the timeout or any key: the suggestions come back. */
    fun endRemove() {
        if (removing == null) return
        removing = null
        removeCallbacks(endRemoveRunnable)
        showSuggestions(suggestions)
    }

    /** Shows the strip with [list] (best first), or the buttons when it is empty. */
    fun showSuggestions(list: List<String>) {
        if (removing != null) {
            removing = null
            removeCallbacks(endRemoveRunnable)
        }
        suggestions = list
        val order = listOf(1, 0, 2) // best in the middle
        slots.forEachIndexed { i, slot ->
            val word = list.getOrNull(order[i])
            val isEmoji = word != null && EmojiData.isEmoji(word)
            slot.text = word ?: ""
            slot.tag = word
            slot.isClickable = word != null
            slot.setTextColor(theme.label)
            slot.setTextSize(
                TypedValue.COMPLEX_UNIT_SP,
                if (isEmoji) (if (material) 21f else 19f) else (if (material) 17f else 15f),
            )
            val face = if (word != null && BanglaFont.isBangla(word)) BanglaFont.typeface(context) else null
            val latin = if (material) KeyFonts.regular(context) else null
            slot.setTypeface(if (isEmoji) null else (face ?: latin), if (i == 1 && !material && !isEmoji) Typeface.BOLD else Typeface.NORMAL)
            fitSlotScale(slot, word, isEmoji)
        }
        more.visibility = if (list.size > 3) VISIBLE else GONE
        updateMiddle()
    }

    /** Keep full text height like Gboard: gently condense wide words horizontally instead of shrinking font size. */
    private fun fitSlotScale(slot: TextView, word: String?, isEmoji: Boolean) {
        slot.textScaleX = 1f
        if (word.isNullOrEmpty() || isEmoji) return
        val apply = {
            if (slot.tag == word) {
                val avail = slot.width - slot.paddingLeft - slot.paddingRight
                if (avail > 0) {
                    slot.textScaleX = 1f
                    val w = slot.paint.measureText(word)
                    slot.textScaleX = if (w > avail) (avail / w).coerceAtLeast(0.82f) else 1f
                }
            }
        }
        if (slot.width > 0) apply() else slot.post(apply)
    }

    val showingSuggestions: Boolean get() = suggestions.isNotEmpty()
    val showingQuickPill: Boolean get() = quickPillAction != null

    /** Shows a Gboard-style centered quick-action pill (Paste, Undo, or Redo) in the top bar. */
    fun showQuickPill(iconRes: Int, label: CharSequence, onClick: (View) -> Unit) {
        quickPillIcon.setImageDrawable(PanelUi.icon(context, iconRes, theme.label))
        quickPillLabel.text = label
        quickPillAction = onClick
        updateMiddle()
    }

    /** Hides the quick-action pill and restores suggestions or toolbar buttons. */
    fun clearQuickPill() {
        if (quickPillAction == null) return
        quickPillAction = null
        updateMiddle()
    }

    /**
     * Shows the centered quick-action pill when active, otherwise the 3-slot suggestion strip
     * or the toolbar buttons.
     */
    private fun updateMiddle() {
        val pillOn = quickPillAction != null
        quickPillContainer.visibility = if (pillOn) VISIBLE else GONE
        val stripOn = !pillOn && (suggestions.isNotEmpty() || collapsed)
        strip.visibility = if (stripOn) VISIBLE else GONE
        buttonArea.visibility = if (pillOn || stripOn) INVISIBLE else VISIBLE
    }

    private fun addToArea(v: View) {
        buttonArea.addView(v, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    private fun icon(button: ToolbarButton, res: Int, description: Int): ImageButton =
        ImageButton(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, res)?.mutate())
            setBackgroundResource(ripple())
            contentDescription = context.getString(description)
            setOnClickListener { onButton(button, it) }
            buttons[button] = this
        }

    private fun ripple(): Int {
        val outValue = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true)
        return outValue.resourceId
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val REMOVE_ASK_MS = 4_000L
        private const val DRAG_HOLD_MS = 280L

        const val MAX_MIDDLE_BUTTONS = 5

        /** All customizable tools that can be placed in the 5 middle slots of the 7-slot toolbar. */
        val ALL_MIDDLE_BUTTONS = listOf(
            ToolbarButton.TEXT_EDIT,
            ToolbarButton.CLIPBOARD,
            ToolbarButton.NUMPAD,
            ToolbarButton.AI,
            ToolbarButton.SETTINGS,
            ToolbarButton.EMOJI,
        )

        /** Default 5 middle buttons (Menu + 5 middle + Mic = 7 total; Emoji temporarily in Menu). */
        val DEFAULT_ORDER = listOf(
            ToolbarButton.TEXT_EDIT,
            ToolbarButton.CLIPBOARD,
            ToolbarButton.NUMPAD,
            ToolbarButton.AI,
            ToolbarButton.SETTINGS,
        )

        fun parseOrder(saved: String?): List<ToolbarButton> {
            if (saved == null) return DEFAULT_ORDER
            if (saved.isBlank()) return emptyList()
            val parsed = saved
                .split(',')
                .mapNotNull { name -> ALL_MIDDLE_BUTTONS.firstOrNull { it.name == name.trim() } }
            return normalizeOrder(parsed)
        }

        fun serializeOrder(order: List<ToolbarButton>): String =
            normalizeOrder(order).joinToString(",") { it.name }

        private fun normalizeOrder(order: List<ToolbarButton>): List<ToolbarButton> {
            val clean = order.filter { it in ALL_MIDDLE_BUTTONS }.distinct().toMutableList()
            // Migrate legacy 6-button saved layouts cleanly to Gboard's 5 middle slots (dropping EMOJI first).
            if (clean.size > MAX_MIDDLE_BUTTONS && ToolbarButton.EMOJI in clean) {
                clean.remove(ToolbarButton.EMOJI)
            }
            return if (clean.size > MAX_MIDDLE_BUTTONS) clean.take(MAX_MIDDLE_BUTTONS) else clean
        }
    }
}
