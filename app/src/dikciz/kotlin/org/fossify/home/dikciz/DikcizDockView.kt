package org.fossify.home.dikciz

import android.content.Context
import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import org.fossify.home.R
import org.fossify.home.dikciz.home.TaskbarGeometry
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiRowFeedbackDrawable
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

/**
 * The native dynamic dock row (PL-5.5 taskbar):
 * - Quiet rounded kit bar surface, 40dp icons in 48dp whole cells (7@360dp, 8@412dp).
 * - Whole icons only: narrow-side count keeps rotation stable; only a user-set larger
 *   dockCount scrolls, with edge fade and whole-icon scroll snapping.
 * - Reason band grows with font size (short form in bar, full in hold menu); reasons off
 *   removes reason from both sight and TalkBack speech.
 * - Empty state reserves place when [reserveEmptyPlace] is true. Its hint asks for
 *   usage access while that is off, and otherwise says apps will appear.
 * - Incremental diffing slides/fades changed slots without rebuilding unchanged cells;
 *   no icon moves while a finger is on the bar; placeholder slots stay empty.
 */
internal class DikcizDockView @JvmOverloads constructor(
    context: Context,
    attributes: AttributeSet? = null,
    defaultStyleAttribute: Int = 0,
) : HorizontalScrollView(context, attributes, defaultStyleAttribute) {
    internal data class Entry(
        /** Stable component identity, for render-unchanged checks. */
        val key: String,
        val label: String,
        val icon: Drawable?,
        val semanticID: String,
        val onSelected: () -> Unit,
        val onLongPressed: (View) -> Unit,
        val isVariable: Boolean = false,
        val reason: DikcizDockReason? = null,
        val dividerBefore: Boolean = false,
        val application: DikcizLaunchableApp? = null,
        /** Ranker-empty slot: renders empty spacer so later icons keep stable places. */
        val placeholder: Boolean = false,
    )

    var onCellBound: ((Entry, View) -> Unit)? = null

    var buttons: List<View> = emptyList()
        private set

    var entries: List<Entry> = emptyList()
        private set

    /** True while a finger is touching the taskbar; defers entry updates until release. */
    var isFingerOnBar: Boolean = false
        private set

    /** Configured dockCount (default 8); scrolling activates only when user explicitly set larger. */
    var configuredDockCount: Int = DikcizChromeConfiguration.DEFAULT_DOCK_COUNT

    /** When true (dynamic dock modes), an empty bar keeps its reserved height instead of collapsing. */
    var reserveEmptyPlace: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (entries.isEmpty()) renderEmptyOrHide()
        }

    /** When true and empty+reserved, the bar says why it is empty. */
    var showNewUserEmptyHint: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (entries.isEmpty()) renderEmptyOrHide()
        }

    /** A9: usage access is off, so the hint offers to open it. */
    var emptyHintNeedsUsageAccess: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (entries.isEmpty()) renderEmptyOrHide()
        }

    private val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
    }

    var dockHeightDp: Int = DikcizChromeConfiguration.DEFAULT_DOCK_HEIGHT_DP
        set(value) {
            if (field == value) return
            field = value
            relayoutCells()
        }

    var showReasons: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (entries.isNotEmpty()) {
                forceRebuild = true
                setEntries(entries)
            }
        }

    var textColorArgb: Int = DikcizRenderedText.WHITE_ARGB
        set(value) {
            if (field == value) return
            field = value
            applyBarSurface()
            if (entries.isNotEmpty()) {
                forceRebuild = true
                setEntries(entries)
            } else if (reserveEmptyPlace) {
                renderEmptyOrHide()
            }
        }

    private var renderedHeightDp: Int = dockHeightDp
    private var renderedReasonTexts: List<String> = emptyList()
    private var forceRebuild: Boolean = false
    private var deferredEntries: List<Entry>? = null
    private val cellByKey = mutableMapOf<String, View>()
    private val renderedIdentityByKey = mutableMapOf<String, DikcizDockRenderIdentity>()
    private var currentCellWidthPx: Int = 0
    private val snapRunnable = Runnable { snapToWholeIcon() }
    private var touchDownX = 0f
    private var touchDownY = 0f

    init {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        overScrollMode = OVER_SCROLL_NEVER
        visibility = View.GONE
        applyBarSurface()
        addView(
            row,
            LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun applyBarSurface() {
        val palette = UiTheme.current
        background = uiSurfaceDrawable(
            fill = palette.surfaceRaised,
            cornerDp = UiSize.CORNER_DIALOG_DP,
            stroke = palette.divider,
        )
        val sidePad = uiDp(TaskbarGeometry.BAR_SIDE_PADDING_DP)
        val vertPad = uiDp(UiSize.spacingDp[0])
        setPadding(sidePad, vertPad, sidePad, vertPad)
        clipToPadding = false
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        trackFinger(ev)
        return super.onInterceptTouchEvent(ev)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        trackFinger(ev)
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            touchDownX = ev.x
            touchDownY = ev.y
        }
        val handled = super.onTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP) {
            val slop = ViewConfiguration.get(context)
                .scaledTouchSlop
            if (kotlin.math.abs(ev.x - touchDownX) <= slop &&
                kotlin.math.abs(ev.y - touchDownY) <= slop
            ) {
                // A tap on the bar itself (cells handle their
                // own clicks): report it as a click for
                // accessibility services.
                performClick()
            }
        }
        if (ev.actionMasked == MotionEvent.ACTION_UP ||
            ev.actionMasked == MotionEvent.ACTION_CANCEL
        ) {
            removeCallbacks(snapRunnable)
            postDelayed(snapRunnable, SCROLL_SNAP_DELAY_MS)
        }
        return handled
    }

    private fun trackFinger(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isFingerOnBar = true
                removeCallbacks(snapRunnable)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isFingerOnBar = false
                val queued = deferredEntries
                if (queued != null) {
                    deferredEntries = null
                    setEntries(queued)
                }
            }
        }
    }

    private fun snapToWholeIcon() {
        if (isFingerOnBar || currentCellWidthPx <= 0) return
        val maxScroll = (row.width - (width - paddingLeft - paddingRight)).coerceAtLeast(0)
        if (maxScroll <= 0) return
        val target = TaskbarGeometry.snapScrollX(scrollX, currentCellWidthPx, maxScroll)
        if (target != scrollX) {
            smoothScrollTo(target, 0)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val measuredWidthPx = MeasureSpec.getSize(widthMeasureSpec)
        if (mode != MeasureSpec.UNSPECIFIED && measuredWidthPx > 0 && entries.isNotEmpty()) {
            val density = resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
            val viewDp = (measuredWidthPx / density).toInt()
            val effectiveNarrowDp = minOf(viewDp, narrowWidthDp())
            val cellDp = TaskbarGeometry.cellWidthDp(
                viewportWidthDp = viewDp,
                narrowWidthDp = effectiveNarrowDp,
                configuredDockCount = configuredDockCount,
                slotCount = entries.size,
            )
            val cellPx = densityPixels(cellDp)
            if (cellPx != currentCellWidthPx) {
                currentCellWidthPx = cellPx
                buttons.forEach { cell ->
                    val lp = cell.layoutParams as? LinearLayout.LayoutParams
                    if (lp != null && lp.width != cellPx) {
                        lp.width = cellPx
                        cell.layoutParams = lp
                    }
                }
            }
            val fits = TaskbarGeometry.fitCount(effectiveNarrowDp)
            val scrollable = entries.size > fits
            isHorizontalFadingEdgeEnabled = scrollable
            if (scrollable) setFadingEdgeLength(uiDp(EDGE_FADE_DP))
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun relayoutCells() {
        val cellPx = resolvedCellWidthPx(entries.size)
        currentCellWidthPx = cellPx
        val minH = densityPixels(dockHeightDp)
        buttons.forEach { cell ->
            cell.minimumHeight = minH
            cell.layoutParams = LinearLayout.LayoutParams(
                cellPx,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        requestLayout()
    }

    private fun narrowWidthDp(): Int {
        val dm = resources.displayMetrics
        val density = dm.density.takeIf { it > 0f } ?: 1f
        val wDp = (dm.widthPixels / density).toInt()
        val hDp = (dm.heightPixels / density).toInt()
        return TaskbarGeometry.narrowSideDp(wDp, hDp)
    }

    private fun viewportWidthDp(): Int {
        val dm = resources.displayMetrics
        val density = dm.density.takeIf { it > 0f } ?: 1f
        val px = if (width > 0) width else dm.widthPixels
        return (px / density).toInt()
    }

    private fun resolvedCellWidthPx(slotCount: Int): Int {
        val cellDp = TaskbarGeometry.cellWidthDp(
            viewportWidthDp = viewportWidthDp(),
            narrowWidthDp = narrowWidthDp(),
            configuredDockCount = configuredDockCount,
            slotCount = slotCount,
        )
        return densityPixels(cellDp)
    }

    fun setEntries(newEntries: List<Entry>) {
        // Never move icons while the user's finger is on the bar (PL-5.5).
        if (isFingerOnBar) {
            deferredEntries = newEntries
            return
        }
        if (newEntries.isEmpty()) {
            entries = emptyList()
            buttons = emptyList()
            cellByKey.clear()
            renderedIdentityByKey.clear()
            renderedReasonTexts = emptyList()
            renderEmptyOrHide()
            return
        }
        val narrowDp = narrowWidthDp()
        val fits = TaskbarGeometry.fitCount(narrowDp)
        val scrollable = newEntries.size > fits
        isHorizontalFadingEdgeEnabled = scrollable
        if (scrollable) {
            setFadingEdgeLength(uiDp(EDGE_FADE_DP))
        }

        val cellWidthPx = resolvedCellWidthPx(newEntries.size)
        currentCellWidthPx = cellWidthPx

        if (!forceRebuild && buttons.size == newEntries.size &&
            renderedHeightDp == dockHeightDp &&
            dikcizDockRenderUnchanged(
                entries.map(::renderIdentity),
                newEntries.map(::renderIdentity),
            )
        ) {
            entries = newEntries
            buttons.zip(newEntries).forEach { (cell, entry) ->
                if (!entry.placeholder) {
                    cell.setOnClickListener { view -> DikcizOpeningOrigin.from(view) { entry.onSelected() } }
                    cell.setOnLongClickListener {
                        entry.onLongPressed(cell)
                        true
                    }
                    onCellBound?.invoke(entry, cell)
                }
            }
            visibility = View.VISIBLE
            return
        }

        // Snapshot previous X positions by key for smooth slide/fade diffing.
        val previousLeftByKey = mutableMapOf<String, Int>()
        cellByKey.forEach { (key, view) ->
            if (view.parent === row && view.width > 0) {
                previousLeftByKey[key] = view.left
            }
        }
        val previousKeys = cellByKey.keys.toSet()

        val nextCellByKey = mutableMapOf<String, View>()
        val nextIdentityByKey = mutableMapOf<String, DikcizDockRenderIdentity>()
        val reduced = UiMotion.reducedMotion(context)
        val hasPreviousEntries = entries.isNotEmpty()

        entries = newEntries
        renderedHeightDp = dockHeightDp
        forceRebuild = false
        renderedReasonTexts = newEntries.map {
            (reasonText(it) ?: "") + "\u0000" + entryContentDescription(it)
        }
        applyBarSurface()
        row.removeAllViews()

        val newButtons = mutableListOf<View>()
        newEntries.forEachIndexed { index, entry ->
            if (entry.dividerBefore && index > 0) {
                row.addView(
                    View(context).apply {
                        setBackgroundColor(dividerColorArgb())
                        importantForAccessibility =
                            View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LinearLayout.LayoutParams(
                        densityPixels(1),
                        densityPixels(dockHeightDp - DIVIDER_INSET_DP),
                    ),
                )
            }
            val identity = renderIdentity(entry)
            val reusable = if (!entry.placeholder &&
                renderedIdentityByKey[entry.key] == identity
            ) {
                cellByKey[entry.key]
            } else {
                null
            }
            val cell = reusable?.also { existing ->
                existing.setOnClickListener { view -> DikcizOpeningOrigin.from(view) { entry.onSelected() } }
                existing.setOnLongClickListener {
                    entry.onLongPressed(existing)
                    true
                }
            } ?: buildCell(entry)

            cell.minimumHeight = densityPixels(dockHeightDp)
            row.addView(
                cell,
                LinearLayout.LayoutParams(
                    cellWidthPx,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            if (!entry.placeholder) {
                nextCellByKey[entry.key] = cell
                nextIdentityByKey[entry.key] = identity
                if (hasPreviousEntries) {
                    val oldLeft = previousLeftByKey[entry.key]
                    if (entry.key !in previousKeys) {
                        cell.alpha = 0f
                        cell.animate()
                            .alpha(1f)
                            .setDuration(UiMotion.durationMs(UiMotion.QUICK_MS, reduced))
                            .setInterpolator(UiMotion.inInterpolator)
                            .start()
                    } else if (!reduced && oldLeft != null) {
                        val expectedLeft = index * cellWidthPx
                        val delta = (oldLeft - expectedLeft).toFloat()
                        if (kotlin.math.abs(delta) > 1f) {
                            cell.translationX = delta
                            cell.animate()
                                .translationX(0f)
                                .setDuration(UiMotion.MOVE_MS)
                                .setInterpolator(UiMotion.moveInterpolator)
                                .start()
                        }
                    }
                }
            }
            newButtons.add(cell)
        }

        cellByKey.clear()
        cellByKey.putAll(nextCellByKey)
        renderedIdentityByKey.clear()
        renderedIdentityByKey.putAll(nextIdentityByKey)
        buttons = newButtons
        buttons.zip(newEntries).forEach { (cell, entry) ->
            if (!entry.placeholder) onCellBound?.invoke(entry, cell)
        }
        visibility = View.VISIBLE
    }

    private fun renderEmptyOrHide() {
        row.removeAllViews()
        if (!reserveEmptyPlace) {
            visibility = View.GONE
            return
        }
        applyBarSurface()
        visibility = View.VISIBLE
        if (showNewUserEmptyHint) {
            val hint = TextView(context).apply {
                text = context.getString(
                    if (emptyHintNeedsUsageAccess) {
                        R.string.dikciz_taskbar_empty_usage_access
                    } else {
                        R.string.dikciz_taskbar_empty_new_user
                    },
                )
                applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                minimumHeight = densityPixels(dockHeightDp)
                val pad = uiDp(UiSize.spacingDp[2])
                setPadding(pad, 0, pad, 0)
            }
            if (emptyHintNeedsUsageAccess) offerUsageAccess(hint)
            row.addView(
                hint,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        } else {
            row.addView(
                View(context).apply {
                    minimumHeight = densityPixels(dockHeightDp)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    densityPixels(dockHeightDp),
                ),
            )
        }
    }

    /** Tap, or the named TalkBack action: Android's usage-access screen. */
    private fun offerUsageAccess(hint: View) {
        val open = {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
                )
            }.onFailure { exception ->
                DikcizMessages.show(
                    context,
                    DikcizUserErrors.message(resources, exception, resources.getString(R.string.dikciz_open_settings_failed)),
                    long = true,
                )
            }
            Unit
        }
        hint.background = hint.uiRowFeedbackDrawable()
        hint.isFocusable = true
        hint.setOnClickListener { open() }
        ViewCompat.addAccessibilityAction(
            hint,
            context.getString(R.string.dikciz_taskbar_empty_usage_action),
        ) { _, _ ->
            open()
            true
        }
    }

    private fun buildCell(entry: Entry): View {
        if (entry.placeholder) {
            return View(context).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        }
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = uiRowFeedbackDrawable()
            contentDescription = entryContentDescription(entry)
            ViewCompat.setStateDescription(
                this,
                context.getString(R.string.dikciz_dock_entry_state),
            )
            isClickable = true
            isLongClickable = true
            setOnClickListener { view -> DikcizOpeningOrigin.from(view) { entry.onSelected() } }
            setOnLongClickListener {
                entry.onLongPressed(this)
                true
            }
            DikcizAccessibilityActions.installAppActionsAction(this)
        }
        val reason = reasonText(entry)
        val iconDp = TaskbarGeometry.iconDp(
            dockHeightDp = dockHeightDp,
            showReason = reason != null || entry.isVariable,
            fontScale = resources.configuration.fontScale,
        )
        val iconSize = densityPixels(iconDp)
        val iconButton = ImageButton(context)
        cell.addView(
            iconButton.apply {
                background = null
                backgroundTintList = null
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(NO_SIZE, NO_SIZE, NO_SIZE, NO_SIZE)
                contentDescription = entry.label
                isClickable = false
                isLongClickable = false
                // The cell is the one TalkBack stop (PL-10.2).
                isFocusable = false
                entry.icon?.let { icon -> setImageDrawable(icon) }
            },
            LinearLayout.LayoutParams(iconSize, iconSize),
        )
        DikcizDots.bind(cell, listOfNotNull(entry.application?.targetKey()?.dotApp), iconButton)
        val palette = UiTheme.current
        if (entry.isVariable) {
            cell.addView(
                TextView(context).apply {
                    text = context.getString(R.string.dikciz_suggestion_entry_state)
                    applyUiType(UiTypeRole.Reason, color = palette.onSurfaceMuted)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        reason?.let { text ->
            cell.addView(
                TextView(context).apply {
                    this.text = text
                    applyUiType(UiTypeRole.Reason, color = palette.onSurfaceMuted)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    minHeight = densityPixels(DikcizWhyLabelFormatter.REASON_LINE_DP)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        return cell
    }

    private fun reasonText(entry: Entry): String? {
        if (entry.placeholder || !showReasons) return null
        val reason = entry.reason ?: return null
        if (!DikcizWhyLabelFormatter.reasonShown(dockHeightDp)) {
            return null
        }
        return DikcizWhyLabelFormatter.format(
            context,
            reason,
            WhyTier.COMPACT,
            System.currentTimeMillis(),
        )
    }

    private fun entryContentDescription(entry: Entry): String = when {
        entry.placeholder -> ""
        entry.isVariable -> context.getString(
            R.string.dikciz_dock_variable_entry_description,
            entry.label,
        )
        else -> DikcizWhyLabelFormatter.contentDescription(
            context,
            entry.label,
            if (showReasons) entry.reason else null,
            dockHeightDp,
            System.currentTimeMillis(),
        )
    }

    fun refreshReasonAges() {
        if (entries.none { it.reason != null }) return
        val currentTexts = entries.map {
            (reasonText(it) ?: "") + "\u0000" + entryContentDescription(it)
        }
        if (currentTexts == renderedReasonTexts) return
        forceRebuild = true
        setEntries(entries)
    }

    private fun renderIdentity(entry: Entry): DikcizDockRenderIdentity =
        dikcizDockRenderIdentity(
            entry = entry,
            reasonText = reasonText(entry),
            contentDescription = entryContentDescription(entry),
            iconToken = (entry.icon as? BitmapDrawable)?.bitmap ?: entry.icon,
        )

    private fun dividerColorArgb(): Int = UiTheme.current.divider

    private fun densityPixels(valueDP: Int): Int =
        LauncherDesignTokens.dpToPx(valueDP, resources.displayMetrics.density)

    internal companion object {
        private const val NO_SIZE = 0
        private const val MINIMUM_BUTTON_WIDTH_DP = 52
        private const val EDGE_FADE_DP = 20
        private const val DIVIDER_INSET_DP = 16
        private const val SCROLL_SNAP_DELAY_MS = 90L

        /** Frequent-apps grid icon edge; preserved for existing contract tests. */
        val GRID_ICON_DP: Int
            get() = LauncherDesignTokens
                .metrics(LauncherSurface.FrequentDock).iconDp

        fun buttonWidthDp(dockHeightDp: Int): Int =
            maxOf(MINIMUM_BUTTON_WIDTH_DP, dockHeightDp * 7 / 8)

        fun iconSizeDp(dockHeightDp: Int): Int =
            minOf(GRID_ICON_DP, dockHeightDp - 12).coerceAtLeast(24)

        fun iconSizeDpForEntry(
            dockHeightDp: Int,
            entry: Entry,
            showReasons: Boolean = true,
        ): Int = if (entry.reason == null || !showReasons) {
            iconSizeDp(dockHeightDp)
        } else {
            DikcizWhyLabelFormatter
                .iconSizeDpWithReason(dockHeightDp)
                ?: iconSizeDp(dockHeightDp)
        }
    }
}

/**
 * Render identity for one dock entry, spoken description
 * included. Icon drawables are fresh wrappers around the
 * cached bitmap; the bitmap instance is the identity.
 */
internal fun dikcizDockRenderIdentity(
    entry: DikcizDockView.Entry,
    reasonText: String?,
    contentDescription: String,
    iconToken: Any?,
): DikcizDockRenderIdentity = DikcizDockRenderIdentity(
    key = entry.key,
    label = entry.label +
        "\u0000" + entry.isVariable +
        "\u0000" + entry.dividerBefore +
        "\u0000" + entry.placeholder +
        "\u0000" + (reasonText ?: "") +
        "\u0000" + contentDescription,
    semanticID = entry.semanticID,
    iconToken = iconToken,
)
