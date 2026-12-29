package com.cybermusa.nexboard.panel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.clipboard.Clip
import com.cybermusa.nexboard.clipboard.ClipEditActivity
import com.cybermusa.nexboard.clipboard.ClipboardHistory
import com.cybermusa.nexboard.keyboard.KeyFonts
import com.cybermusa.nexboard.keyboard.KeyboardTheme
import kotlin.math.abs

/**
 * Premium Gboard-style Clipboard panel:
 * - Matching circular 38dp header buttons: Back arrow, outlined On/Off toggle, outlined Edit/Manage.
 * - Separate "Recent" and "Pinned" sections in a crisp 2-column staggered grid (8dp rounded matte cards).
 * - Smart URL / Phone / Email icons shown only when an entire copied clip is a single entity
 *   (multi-part copied text is always kept intact as a single card).
 * - Tap to paste; swipe left/right to delete with a floating "Undo" pill bar.
 * - Long-press to open Gboard's top-aligned 2-pane preview + divider-separated Paste/Pin/Edit/Delete menu.
 */
@SuppressLint("ViewConstructor")
class ClipboardPanelView(
    context: Context,
    private val theme: KeyboardTheme,
    private val history: ClipboardHistory,
    private val keepMs: () -> Long,
    private val actions: PanelActions,
) : FrameLayout(context) {

    private enum class ClipKind { TEXT, URL, PHONE, EMAIL }

    // Gboard-matched surface palette (adapts cleanly for both dark and light themes)
    private val themed = theme.light || theme.seeThrough
    private val panelBgColor = if (themed) theme.background else 0xFF1B1C1E.toInt()
    private val circleBtnColor = if (themed) theme.chip else 0xFF2E3033.toInt()
    private val cardSurfaceColor = if (themed) theme.key else 0xFF2D2E32.toInt()
    private val cardBorderColor = if (themed) theme.line else 0xFF3A3C42.toInt()
    private val menuSurfaceColor = if (themed) theme.popup else 0xFF323438.toInt()
    private val menuDividerColor = if (themed) theme.line else 0xFF1F2024.toInt()
    private val primaryTextColor = if (themed) theme.label else 0xFFE8EAED.toInt()
    private val mutedTextColor = if (themed) theme.hint else 0xFF9AA0A6.toInt()

    private val uiHandler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()

    // Header views
    private val headerTitle: TextView
    private val toggleCircleBtn: FrameLayout
    private val togglePillOutline: GradientDrawable
    private val toggleDot: View
    private val editHeaderBtn: ImageView
    private val bulkPinBtn: ImageView
    private val bulkDeleteBtn: ImageView

    // Body sections
    private val scrollView: ScrollView
    private val recentLabel: TextView
    private val recentGrid: LinearLayout
    private val recentLeft: LinearLayout
    private val recentRight: LinearLayout
    private val pinnedLabel: TextView
    private val pinnedGrid: LinearLayout
    private val pinnedLeft: LinearLayout
    private val pinnedRight: LinearLayout
    private val emptyText: TextView

    // Floating Undo bar
    private val undoBar: LinearLayout
    private val undoMessage: TextView
    private var lastDeleted: List<Clip> = emptyList()
    private val hideUndoRunnable = Runnable { hideUndoBar() }

    // Long-press 2-pane overlay
    private val overlayLayer: FrameLayout

    // Mode state
    private var bulkSelecting = false
    private val selectedIds = LinkedHashSet<Long>()
    private val listener = { refresh() }

    init {
        setBackgroundColor(if (theme.seeThrough) 0 else panelBgColor)

        val mainColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // ---- Header bar (Gboard circular buttons + clean 20sp title) ----
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }

        val backBtn = circleIconButton(R.drawable.ic_back, primaryTextColor, circleBtnColor, R.string.ai_back) {
            actions.keyFeedback(it)
            if (bulkSelecting) {
                exitBulkSelect()
            } else {
                actions.closePanel()
            }
        }
        header.addView(backBtn, LinearLayout.LayoutParams(dp(38), dp(38)))

        headerTitle = TextView(context).apply {
            setText(R.string.clip_title)
            setTextColor(primaryTextColor)
            textSize = 20f
            typeface = KeyFonts.regular(context)
            setPadding(dp(14), 0, dp(8), 0)
        }
        header.addView(headerTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // Gboard-style circular button containing a sleek outlined toggle icon
        togglePillOutline = GradientDrawable().apply {
            cornerRadius = dp(7).toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(dp(1.6f), primaryTextColor)
        }
        toggleDot = View(context).apply {
            val dotBg = GradientDrawable().apply {
                this.shape = GradientDrawable.OVAL
                setColor(primaryTextColor)
            }
            background = dotBg
        }
        val togglePillBox = FrameLayout(context).apply {
            background = togglePillOutline
            setPadding(dp(2.5f), dp(2.5f), dp(2.5f), dp(2.5f))
            addView(toggleDot, LayoutParams(dp(7.5f), dp(7.5f), Gravity.CENTER_VERTICAL or Gravity.END))
        }
        toggleCircleBtn = FrameLayout(context).apply {
            background = PanelUi.pane(context, theme) { PanelUi.rounded(circleBtnColor, dp(19).toFloat()) }
            addView(togglePillBox, LayoutParams(dp(22), dp(13), Gravity.CENTER))
            setOnClickListener {
                actions.keyFeedback(it)
                history.enabled = !history.enabled
            }
        }
        header.addView(
            toggleCircleBtn,
            LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(10) },
        )

        editHeaderBtn = circleIconButton(R.drawable.ic_clip_edit_outline, primaryTextColor, circleBtnColor, R.string.clip_manage) {
            actions.keyFeedback(it)
            enterBulkSelect()
        }
        header.addView(editHeaderBtn, LinearLayout.LayoutParams(dp(38), dp(38)))

        bulkPinBtn = circleIconButton(R.drawable.ic_pin, primaryTextColor, circleBtnColor, R.string.clip_pin) {
            actions.keyFeedback(it)
            if (selectedIds.isNotEmpty()) {
                val clips = history.items(keepMs())
                val anyUnpinned = clips.any { it.id in selectedIds && !it.pinned }
                history.setPinnedMany(selectedIds.toSet(), anyUnpinned)
                exitBulkSelect()
            }
        }.apply { visibility = GONE }
        header.addView(
            bulkPinBtn,
            LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(10) },
        )

        bulkDeleteBtn = circleIconButton(R.drawable.ic_clip_delete_outline, primaryTextColor, circleBtnColor, R.string.clip_delete_short) {
            actions.keyFeedback(it)
            if (selectedIds.isNotEmpty()) {
                val removed = history.deleteAndReturn(selectedIds.toSet())
                exitBulkSelect()
                if (removed.isNotEmpty()) showUndoBar(removed)
            }
        }.apply { visibility = GONE }
        header.addView(bulkDeleteBtn, LinearLayout.LayoutParams(dp(38), dp(38)))

        mainColumn.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // ---- Scrollable body with Recent + Pinned sections ----
        val bodyFrame = FrameLayout(context)
        val bodyList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(52))
        }

        recentLabel = sectionLabel(R.string.clip_recent)
        recentLeft = column()
        recentRight = column()
        recentGrid = twoColumnRow(recentLeft, recentRight)
        bodyList.addView(recentLabel)
        bodyList.addView(recentGrid)

        pinnedLabel = sectionLabel(R.string.clip_pinned).apply { setPadding(dp(6), dp(12), dp(6), dp(4)) }
        pinnedLeft = column()
        pinnedRight = column()
        pinnedGrid = twoColumnRow(pinnedLeft, pinnedRight)
        bodyList.addView(pinnedLabel)
        bodyList.addView(pinnedGrid)

        scrollView = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(bodyList)
        }
        bodyFrame.addView(scrollView, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        emptyText = TextView(context).apply {
            setText(R.string.clip_empty)
            setTextColor(mutedTextColor)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        bodyFrame.addView(emptyText, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        mainColumn.addView(bodyFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(mainColumn, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // ---- Floating Undo snackbar pill (matching Gboard) ----
        val snackFill = if (theme.light) 0xFF202124.toInt() else 0xFFF2F2F7.toInt()
        val snackText = if (theme.light) 0xFFFFFFFF.toInt() else 0xFF1F1F1F.toInt()
        val snackAction = if (theme.light) 0xFF8AB4F8.toInt() else 0xFF1A73E8.toInt()
        val undoBg = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            setColor(snackFill)
        }
        undoMessage = TextView(context).apply {
            setTextColor(snackText)
            textSize = 14f
            setPadding(0, 0, dp(18), 0)
        }
        val undoBtn = TextView(context).apply {
            setText(R.string.clip_undo)
            setTextColor(snackAction)
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(6), dp(4), dp(4), dp(4))
            setOnClickListener {
                actions.keyFeedback(it)
                val toRestore = lastDeleted
                hideUndoBar()
                if (toRestore.isNotEmpty()) {
                    history.restoreAll(toRestore)
                }
            }
        }
        undoBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = undoBg
            elevation = dp(6).toFloat()
            setPadding(dp(18), dp(10), dp(16), dp(10))
            visibility = GONE
            addView(undoMessage)
            addView(undoBtn)
        }
        addView(
            undoBar,
            LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(12)
            },
        )

        // ---- Long-press 2-pane overlay ----
        overlayLayer = FrameLayout(context).apply {
            setBackgroundColor(0xD9121315.toInt())
            visibility = GONE
            isClickable = true
            isFocusable = true
            setOnClickListener { hideOverlay() }
        }
        addView(overlayLayer, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        hideUndoBar(animate = false)
        history.addListener(listener)
        refresh()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        history.removeListener(listener)
        hideUndoBar(animate = false)
        hideOverlay()
    }

    fun refresh() {
        val enabled = history.enabled
        updateToggleVisual(enabled)
        updateHeaderMode()

        val allClips = history.items(keepMs())
        val validIds = allClips.map { it.id }.toSet()
        selectedIds.retainAll(validIds)
        if (bulkSelecting) updateHeaderMode()

        val recentClips = allClips.filter { !it.pinned }.sortedByDescending { it.time }
        val pinnedClips = allClips.filter { it.pinned }.sortedByDescending { it.time }

        recentLeft.removeAllViews()
        recentRight.removeAllViews()
        pinnedLeft.removeAllViews()
        pinnedRight.removeAllViews()

        if (!enabled && allClips.isEmpty()) {
            recentLabel.visibility = GONE
            recentGrid.visibility = GONE
            pinnedLabel.visibility = GONE
            pinnedGrid.visibility = GONE
            emptyText.setText(R.string.clip_off_notice)
            emptyText.visibility = VISIBLE
            return
        }

        if (allClips.isEmpty()) {
            recentLabel.visibility = GONE
            recentGrid.visibility = GONE
            pinnedLabel.visibility = GONE
            pinnedGrid.visibility = GONE
            emptyText.setText(R.string.clip_empty)
            emptyText.visibility = VISIBLE
            return
        }

        emptyText.visibility = GONE

        if (recentClips.isNotEmpty()) {
            recentLabel.visibility = VISIBLE
            recentGrid.visibility = VISIBLE
            populateBalanced(recentClips, recentLeft, recentRight)
        } else {
            recentLabel.visibility = GONE
            recentGrid.visibility = GONE
        }

        if (pinnedClips.isNotEmpty()) {
            pinnedLabel.visibility = VISIBLE
            pinnedGrid.visibility = VISIBLE
            populateBalanced(pinnedClips, pinnedLeft, pinnedRight)
        } else {
            pinnedLabel.visibility = GONE
            pinnedGrid.visibility = GONE
        }
    }

    /** Balances 2-column heights by estimated line count, matching Gboard's staggered masonry look. */
    private fun populateBalanced(clips: List<Clip>, left: LinearLayout, right: LinearLayout) {
        var leftScore = 0
        var rightScore = 0
        for (clip in clips) {
            val weight = estimatedHeightScore(clip)
            if (leftScore <= rightScore) {
                left.addView(buildCard(clip, isRightColumn = false))
                leftScore += weight
            } else {
                right.addView(buildCard(clip, isRightColumn = true))
                rightScore += weight
            }
        }
    }

    private fun estimatedHeightScore(clip: Clip): Int {
        val kindBonus = if (classifyClip(clip.text, clip.sensitive) != ClipKind.TEXT) 2 else 0
        val lines = ((clip.text.length / 18) + clip.text.count { it == '\n' } + 1).coerceIn(1, 5)
        return lines + kindBonus
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildCard(clip: Clip, isRightColumn: Boolean): View {
        val isSelected = bulkSelecting && clip.id in selectedIds
        val strokePx = if (isSelected) dp(1.8f) else dp(0.75f).coerceAtLeast(1)
        val strokeCol = if (isSelected) theme.accent else cardBorderColor
        val fillCol = if (isSelected) theme.popupSelected else cardSurfaceColor
        val cardBg = PanelUi.rounded(fillCol, dp(8).toFloat(), strokePx, strokeCol)

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(13))
            background = if (isSelected) PanelUi.pressable(cardBg, theme) else PanelUi.pane(context, theme) { cardBg }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }
        }

        val kind = classifyClip(clip.text, clip.sensitive)
        val hasTypeIcon = kind != ClipKind.TEXT

        if (hasTypeIcon || bulkSelecting) {
            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(8))
            }
            if (hasTypeIcon) {
                val iconRes = when (kind) {
                    ClipKind.URL -> R.drawable.ic_clip_link
                    ClipKind.PHONE -> R.drawable.ic_clip_phone
                    ClipKind.EMAIL -> R.drawable.ic_clip_email
                    ClipKind.TEXT -> 0
                }
                val typeIcon = ImageView(context).apply {
                    setImageDrawable(PanelUi.icon(context, iconRes, primaryTextColor))
                    alpha = 0.85f
                }
                topRow.addView(typeIcon, LinearLayout.LayoutParams(dp(17), dp(17)))
            }
            topRow.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            if (bulkSelecting) {
                val checkSize = dp(20)
                val checkBadge = FrameLayout(context).apply {
                    val badgeFill = if (isSelected) theme.accent else Color.TRANSPARENT
                    val badgeStroke = if (isSelected) theme.accent else mutedTextColor
                    background = GradientDrawable().apply {
                        this.shape = GradientDrawable.OVAL
                        setColor(badgeFill)
                        setStroke(dp(1.5f), badgeStroke)
                    }
                    if (isSelected) {
                        val checkIcon = ImageView(context).apply {
                            setImageDrawable(PanelUi.icon(context, R.drawable.ic_clip_check, panelBgColor))
                        }
                        addView(checkIcon, LayoutParams(dp(13), dp(13), Gravity.CENTER))
                    }
                }
                topRow.addView(checkBadge, LinearLayout.LayoutParams(checkSize, checkSize))
            }
            card.addView(topRow)
        }

        val body = TextView(context).apply {
            text = if (clip.sensitive) "••••••••" else clip.text
            setTextColor(primaryTextColor)
            textSize = 15f
            typeface = KeyFonts.regular(context)
            maxLines = 5
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        card.addView(body)

        // Combined Tap + Long-Press + Horizontal Swipe-to-Delete handler
        var downX = 0f
        var downY = 0f
        var dragging = false
        var longPressed = false
        val longPressTask = Runnable {
            if (!dragging && !bulkSelecting) {
                longPressed = true
                card.isPressed = false
                actions.keyFeedback(card)
                showOverlay(clip, isRightColumn)
            }
        }

        card.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    dragging = false
                    longPressed = false
                    v.isPressed = true
                    if (!bulkSelecting) {
                        uiHandler.postDelayed(longPressTask, longPressTimeout)
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging) {
                        if (abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                            uiHandler.removeCallbacks(longPressTask)
                            v.isPressed = false
                            return@setOnTouchListener false
                        }
                        if (!bulkSelecting && abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.15f) {
                            uiHandler.removeCallbacks(longPressTask)
                            v.isPressed = false
                            dragging = true
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                    }
                    if (dragging) {
                        v.translationX = dx
                        val ratio = abs(dx) / (v.width.coerceAtLeast(1) * 0.85f)
                        v.alpha = (1f - ratio).coerceIn(0.15f, 1f)
                        return@setOnTouchListener true
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    uiHandler.removeCallbacks(longPressTask)
                    v.isPressed = false
                    if (longPressed) {
                        return@setOnTouchListener true
                    }
                    if (dragging) {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        val swipedFarEnough = event.actionMasked == MotionEvent.ACTION_UP && abs(v.translationX) > v.width * 0.35f
                        if (swipedFarEnough) {
                            val targetX = if (v.translationX > 0f) v.width.toFloat() else -v.width.toFloat()
                            v.animate()
                                .translationX(targetX)
                                .alpha(0f)
                                .setDuration(150L)
                                .withEndAction {
                                    val removed = history.deleteAndReturn(setOf(clip.id))
                                    if (removed.isNotEmpty()) showUndoBar(removed)
                                }
                                .start()
                        } else {
                            v.animate()
                                .translationX(0f)
                                .alpha(1f)
                                .setDuration(150L)
                                .start()
                        }
                        return@setOnTouchListener true
                    }
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        actions.keyFeedback(v)
                        if (bulkSelecting) {
                            if (clip.id in selectedIds) selectedIds.remove(clip.id) else selectedIds.add(clip.id)
                            refresh()
                        } else {
                            hideUndoBar(animate = false)
                            actions.insertText(clip.text)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        return card
    }

    // ---- Long-Press 2-Pane Overlay (Top-aligned, divider-separated Gboard menu) ----

    private fun showOverlay(clip: Clip, isRightColumn: Boolean) {
        hideUndoBar(animate = false)
        overlayLayer.removeAllViews()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(dp(10), dp(14), dp(10), dp(14))
            isClickable = false
        }

        // Preview card
        val previewCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = PanelUi.rounded(cardSurfaceColor, dp(10).toFloat(), dp(0.75f).coerceAtLeast(1), cardBorderColor)
            setPadding(dp(16), dp(14), dp(16), dp(16))
            elevation = dp(4).toFloat()
            isClickable = true
        }
        val kind = classifyClip(clip.text, clip.sensitive)
        if (kind != ClipKind.TEXT) {
            val badgeRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(10))
            }
            val iconRes = when (kind) {
                ClipKind.URL -> R.drawable.ic_clip_link
                ClipKind.PHONE -> R.drawable.ic_clip_phone
                ClipKind.EMAIL -> R.drawable.ic_clip_email
                ClipKind.TEXT -> 0
            }
            val labelRes = when (kind) {
                ClipKind.URL -> R.string.clip_type_url
                ClipKind.PHONE -> R.string.clip_type_phone
                ClipKind.EMAIL -> R.string.clip_type_email
                ClipKind.TEXT -> 0
            }
            badgeRow.addView(
                ImageView(context).apply { setImageDrawable(PanelUi.icon(context, iconRes, mutedTextColor)) },
                LinearLayout.LayoutParams(dp(15), dp(15)).apply { marginEnd = dp(8) },
            )
            badgeRow.addView(
                TextView(context).apply {
                    setText(labelRes)
                    setTextColor(mutedTextColor)
                    textSize = 13f
                    typeface = KeyFonts.regular(context)
                },
            )
            previewCard.addView(badgeRow)
        }
        previewCard.addView(
            TextView(context).apply {
                text = if (clip.sensitive) "••••••••" else clip.text
                setTextColor(primaryTextColor)
                textSize = 15f
                typeface = KeyFonts.regular(context)
                maxLines = 7
                ellipsize = TextUtils.TruncateAt.END
                setLineSpacing(dp(4).toFloat(), 1f)
            },
        )

        // Divider-separated 4-action menu card (exact Gboard layout)
        val menuCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = PanelUi.rounded(menuSurfaceColor, dp(10).toFloat())
            clipToOutline = true
            elevation = dp(6).toFloat()
            isClickable = true
        }
        val menuItems = mutableListOf<View>()
        menuItems += overlayActionRow(R.drawable.ic_clip_paste, R.string.clip_paste) {
            hideOverlay()
            actions.insertText(clip.text)
        }
        menuItems += overlayActionRow(R.drawable.ic_pin, if (clip.pinned) R.string.clip_unpin else R.string.clip_pin) {
            hideOverlay()
            history.setPinned(clip.id, !clip.pinned)
        }
        if (!clip.sensitive) {
            menuItems += overlayActionRow(R.drawable.ic_clip_edit_outline, R.string.clip_edit) {
                hideOverlay()
                ClipEditActivity.launch(context, clip.id)
            }
        }
        menuItems += overlayActionRow(R.drawable.ic_clip_delete_outline, R.string.clip_delete_short) {
            hideOverlay()
            val removed = history.deleteAndReturn(setOf(clip.id))
            if (removed.isNotEmpty()) showUndoBar(removed)
        }
        menuItems.forEachIndexed { idx, rowView ->
            if (idx > 0) {
                menuCard.addView(
                    View(context).apply { setBackgroundColor(menuDividerColor) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)),
                )
            }
            menuCard.addView(rowView)
        }

        // Smart positioning: right-column card puts Menu on LEFT & Preview on RIGHT (like Gboard)
        val menuParams = LinearLayout.LayoutParams(dp(152), ViewGroup.LayoutParams.WRAP_CONTENT)
        val previewParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        if (isRightColumn) {
            menuParams.marginEnd = dp(10)
            container.addView(menuCard, menuParams)
            container.addView(previewCard, previewParams)
        } else {
            previewParams.marginEnd = dp(10)
            container.addView(previewCard, previewParams)
            container.addView(menuCard, menuParams)
        }

        overlayLayer.addView(container, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        overlayLayer.alpha = 0f
        overlayLayer.visibility = VISIBLE
        overlayLayer.animate().alpha(1f).setDuration(140L).start()
    }

    private fun hideOverlay() {
        if (overlayLayer.visibility == GONE) return
        overlayLayer.animate().cancel()
        overlayLayer.visibility = GONE
        overlayLayer.removeAllViews()
    }

    private fun overlayActionRow(iconRes: Int, labelRes: Int, onClick: () -> Unit): View {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(50)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = PanelUi.pressable(PanelUi.rounded(Color.TRANSPARENT, 0f), theme)
            addView(
                ImageView(context).apply { setImageDrawable(PanelUi.icon(context, iconRes, primaryTextColor)) },
                LinearLayout.LayoutParams(dp(21), dp(21)).apply { marginEnd = dp(14) },
            )
            addView(
                TextView(context).apply {
                    setText(labelRes)
                    setTextColor(primaryTextColor)
                    textSize = 15f
                    typeface = KeyFonts.regular(context)
                },
            )
            setOnClickListener {
                actions.keyFeedback(it)
                onClick()
            }
        }
    }

    // ---- Floating Undo Snackbar ----

    private fun showUndoBar(removed: List<Clip>) {
        lastDeleted = removed
        uiHandler.removeCallbacks(hideUndoRunnable)
        undoMessage.text = if (removed.size == 1) {
            context.getString(R.string.clip_deleted_one)
        } else {
            context.getString(R.string.clip_deleted_many, removed.size)
        }
        undoBar.animate().cancel()
        undoBar.alpha = 0f
        undoBar.translationY = dp(12).toFloat()
        undoBar.visibility = VISIBLE
        undoBar.animate().alpha(1f).translationY(0f).setDuration(160L).start()
        uiHandler.postDelayed(hideUndoRunnable, UNDO_TIMEOUT_MS)
    }

    private fun hideUndoBar(animate: Boolean = true) {
        uiHandler.removeCallbacks(hideUndoRunnable)
        lastDeleted = emptyList()
        if (undoBar.visibility != GONE) {
            undoBar.animate().cancel()
            if (animate) {
                undoBar.animate()
                    .alpha(0f)
                    .translationY(dp(12).toFloat())
                    .setDuration(140L)
                    .withEndAction { undoBar.visibility = GONE }
                    .start()
            } else {
                undoBar.visibility = GONE
            }
        }
    }

    // ---- Bulk Selection & Header State ----

    private fun enterBulkSelect() {
        hideUndoBar(animate = false)
        bulkSelecting = true
        selectedIds.clear()
        refresh()
    }

    private fun exitBulkSelect() {
        bulkSelecting = false
        selectedIds.clear()
        refresh()
    }

    private fun updateHeaderMode() {
        if (bulkSelecting) {
            headerTitle.text = if (selectedIds.isEmpty()) {
                context.getString(R.string.clip_select_items)
            } else {
                context.getString(R.string.clip_selected_count, selectedIds.size)
            }
            toggleCircleBtn.visibility = GONE
            editHeaderBtn.visibility = GONE
            bulkPinBtn.visibility = VISIBLE
            bulkDeleteBtn.visibility = VISIBLE
            val activeAlpha = if (selectedIds.isNotEmpty()) 1f else 0.4f
            bulkPinBtn.alpha = activeAlpha
            bulkDeleteBtn.alpha = activeAlpha
        } else {
            headerTitle.setText(R.string.clip_title)
            toggleCircleBtn.visibility = VISIBLE
            editHeaderBtn.visibility = VISIBLE
            bulkPinBtn.visibility = GONE
            bulkDeleteBtn.visibility = GONE
        }
    }

    private fun updateToggleVisual(on: Boolean) {
        val lp = toggleDot.layoutParams as LayoutParams
        lp.gravity = Gravity.CENTER_VERTICAL or (if (on) Gravity.END else Gravity.START)
        toggleDot.layoutParams = lp
        val tintCol = if (on) primaryTextColor else mutedTextColor
        togglePillOutline.setStroke(dp(1.6f), tintCol)
        (toggleDot.background as? GradientDrawable)?.setColor(tintCol)
    }

    // ---- Smart Type Detection (strictly whole-clip only, never splits) ----

    private fun classifyClip(text: String, sensitive: Boolean): ClipKind {
        if (sensitive) return ClipKind.TEXT
        val t = text.trim()
        if (t.isEmpty() || t.contains('\n')) return ClipKind.TEXT
        if (!t.contains(' ')) {
            if (URL_REGEX.matches(t)) return ClipKind.URL
            if (EMAIL_REGEX.matches(t)) return ClipKind.EMAIL
        }
        if (t.length in 6..24 && PHONE_REGEX.matches(t) && t.count { it.isDigit() } >= 6) {
            return ClipKind.PHONE
        }
        return ClipKind.TEXT
    }

    // ---- Small UI builders ----

    private fun sectionLabel(res: Int) = TextView(context).apply {
        setText(res)
        setTextColor(mutedTextColor)
        textSize = 13f
        typeface = KeyFonts.regular(context)
        setPadding(dp(6), dp(4), dp(6), dp(4))
    }

    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private fun twoColumnRow(left: LinearLayout, right: LinearLayout) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun circleIconButton(res: Int, tint: Int, fill: Int, descRes: Int, onClick: (View) -> Unit) = ImageView(context).apply {
        setImageDrawable(PanelUi.icon(context, res, tint))
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = context.getString(descRes)
        background = PanelUi.pane(context, theme) { PanelUi.rounded(fill, dp(19).toFloat()) }
        setOnClickListener(onClick)
    }

    private fun dp(v: Int) = PanelUi.dp(context, v.toFloat())
    private fun dp(v: Float) = PanelUi.dp(context, v)

    companion object {
        private const val UNDO_TIMEOUT_MS = 3000L
        private val URL_REGEX = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")
        private val PHONE_REGEX = Regex("^[+]?[0-9][0-9\\s\\-()]{5,22}$")
    }
}
