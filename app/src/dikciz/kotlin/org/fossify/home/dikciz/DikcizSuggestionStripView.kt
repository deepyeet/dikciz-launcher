package org.fossify.home.dikciz

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.children
import org.fossify.home.R
import org.fossify.home.dikciz.drawer.DrawerLayoutSpec
import org.fossify.home.dikciz.ui.UiLabel
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiMeasuredLineHeightPx
import org.fossify.home.dikciz.ui.uiRowFeedbackDrawable
import org.fossify.home.dikciz.ui.uiWallpaperShadow

/**
 * Next-app suggestion strip (0.55.0): an additive predictive
 * row above the dock on Home, and the zero-query row at the
 * top of the drawer. It never replaces the page grid, dock or
 * alphabetical drawer list, never auto-launches, and hides
 * itself entirely when the confidence gate is closed (no
 * entries), so cold start costs no layout.
 *
 * Each cell shows icon, label and the why-label ("After
 * Chrome", "Often used", "Rarely used") so the
 * prediction is explainable at a glance; long-press opens the
 * same app action sheet as the dock (pin/demote/dont-learn
 * corrections live there). Identity stays in the owner's
 * accessibility label; semantic IDs are opaque slot indices
 * and snapshot/screenshot/a11y redaction treats the strip
 * exactly like the dock, because its order is usage data.
 */
internal class DikcizSuggestionStripView @JvmOverloads constructor(
    context: Context,
    attributes: AttributeSet? = null,
    defaultStyleAttribute: Int = 0,
) : HorizontalScrollView(context, attributes, defaultStyleAttribute) {
    internal data class Entry(
        /** Stable component identity, for render-unchanged checks. */
        val key: String,
        val label: String,
        val why: String,
        val icon: Drawable?,
        val semanticID: String,
        val onSelected: () -> Unit,
        val onLongPressed: (View) -> Unit,
        /**
         * Dynamic Frequent reason (SURF-F, §6): when set,
         * the why line and TalkBack text come from
         * [DikcizWhyLabels] at the cell's real width tier,
         * under the widget's `showWhyLabels`. Null keeps
         * the shipped [why] text (drawer, legacy ranking).
         */
        val reason: DikcizDockReason? = null,
        /**
         * Empty dynamic cell: renders as a spacer so the
         * apps after it keep their grid places (FQ-I1).
         * Never clickable, never an automation target.
         */
        val placeholder: Boolean = false,
        /** App identity for drag-to-Home (P2.3-T4b). */
        val application: DikcizLaunchableApp? = null,
    )

    /** Called per bound cell; drag source install (T4b). */
    var onCellBound: ((Entry, View) -> Unit)? = null

    /** Cells parallel to the last [setEntries], for semantic registration. */
    var buttons: List<View> = emptyList()
        private set

    var entries: List<Entry> = emptyList()
        private set

    /**
     * Name and reason colours. The strip lives in the app
     * list, a plain background: no shadow there (A6).
     */
    var textColorArgb: Int = UiTheme.current.onSurface
        private set
    var reasonColorArgb: Int = UiTheme.current.onSurfaceMuted
        private set

    /** PL-5.7: reasons off hides reason in both sight and TalkBack speech. */
    var showWhyLabels: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (entries.isNotEmpty()) {
                val current = entries
                entries = emptyList()
                setEntries(current)
            }
        }

    /** A6: the app grid's column count; cells are that wide. */
    var columns: Int = DrawerLayoutSpec.DEFAULT_GRID_COLUMNS
        set(value) {
            if (field == value) return
            field = value.coerceAtLeast(1)
            requestLayout()
        }

    /**
     * Set the colours and repaint cells already built,
     * including their pressed and focus colours.
     */
    fun recolorText(name: Int, reason: Int) {
        textColorArgb = name
        reasonColorArgb = reason
        buttons.filterIsInstance<ViewGroup>().forEach { cell ->
            cell.background = cell.uiRowFeedbackDrawable()
            cell.children.filterIsInstance<TextView>().forEach { text ->
                text.setTextColor(if (text is UiLabel) name else reason)
            }
        }
    }

    private val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.START or Gravity.TOP
        isBaselineAligned = false
    }

    init {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        overScrollMode = OVER_SCROLL_NEVER
        visibility = View.GONE
        contentDescription =
            context.getString(R.string.dikciz_suggestions_title)
        addView(
            row,
            LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    fun setEntries(newEntries: List<Entry>) {
        // Home return refreshes suggestions on every start;
        // identical cells only rebind callbacks (dock rule).
        if (buttons.size == newEntries.size &&
            dikcizDockRenderUnchanged(
                entries.map(::renderIdentity),
                newEntries.map(::renderIdentity),
            )
        ) {
            entries = newEntries
            buttons.zip(newEntries).forEach { (cell, entry) ->
                cell.setOnClickListener { view -> DikcizOpeningOrigin.from(view) { entry.onSelected() } }
                cell.setOnLongClickListener {
                    entry.onLongPressed(cell)
                    true
                }
                onCellBound?.invoke(entry, cell)
            }
            visibility = if (newEntries.isEmpty()) {
                View.GONE
            } else {
                View.VISIBLE
            }
            return
        }
        entries = newEntries
        row.removeAllViews()
        buttons = newEntries.map { entry ->
            val cell = suggestionCell(
                context,
                entry,
                showWhyLabels = showWhyLabels,
                iconSizeDp = listIconDp(),
                padHorizontalDp = LIST_CELL_PADDING_DP,
                ink = DikcizCellInk(
                    name = textColorArgb,
                    reason = reasonColorArgb,
                    onWallpaper = false,
                ),
            )
            row.addView(
                cell,
                LinearLayout.LayoutParams(
                    densityPixels(CELL_WIDTH_DP),
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            cell
        }
        buttons.zip(newEntries).forEach { (cell, entry) ->
            onCellBound?.invoke(entry, cell)
        }
        visibility = if (newEntries.isEmpty()) {
            View.GONE
        } else {
            View.VISIBLE
        }
    }

    private fun renderIdentity(
        entry: Entry,
    ): DikcizDockRenderIdentity = DikcizDockRenderIdentity(
        key = entry.key,
        // Why-label is rendered text: a changed reason with the
        // same app must rebuild, not silently keep the old one.
        label = entry.label + "\u0000" + entry.why,
        semanticID = entry.semanticID,
        iconToken = (entry.icon as? BitmapDrawable)?.bitmap
            ?: entry.icon,
    )

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec) -
            paddingLeft - paddingRight
        if (available > 0 &&
            MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED
        ) {
            val cellWidth = available / columns
            buttons.forEach { cell ->
                val params = cell.layoutParams
                if (params != null && params.width != cellWidth) {
                    params.width = cellWidth
                    cell.layoutParams = params
                }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun densityPixels(valueDP: Int): Int =
        LauncherDesignTokens.dpToPx(
            valueDP, resources.displayMetrics.density,
        )

    /** Reserved height of one cell with its reason line. */
    fun cellHeightPx(): Int = suggestionCellHeightPx(
        context,
        iconDp = listIconDp(),
        showLabels = true,
        labelLines = suggestionLabelLines(),
        showReason = true,
    )

    private fun listIconDp(): Int =
        LauncherDesignTokens.metrics(LauncherSurface.HomeTile).iconDp

    private companion object {
        const val CELL_WIDTH_DP = 84
        /** The grid cell's own side padding. */
        const val LIST_CELL_PADDING_DP = 4
    }
}

/** A1: text colours of one cell, on a surface or on the wallpaper. */
internal data class DikcizCellInk(
    val name: Int,
    val reason: Int,
    val onWallpaper: Boolean,
) {
    companion object {
        fun wallpaper(): DikcizCellInk = DikcizCellInk(
            name = UiTheme.current.onWallpaper,
            reason = UiTheme.current.onWallpaper,
            onWallpaper = true,
        )
    }
}

internal fun suggestionLabelLines(): Int =
    if (LauncherDesignTokens.labelLines >= 2) 2 else 1

/**
 * A4: icon, gap, name lines, gap, reason, padding. Every
 * cell of a row gets at least this, so icons and reasons
 * stay level. NS-1: the name and reason lines are measured
 * from the real font (`ceil(descent - ascent)` at
 * [GRID_LABEL_SP] / [UiTypeRole.Reason]), not estimated by
 * a factor, so the reserved height is the rendered height.
 */
internal fun suggestionCellHeightPx(
    context: Context,
    iconDp: Int?,
    showLabels: Boolean,
    labelLines: Int,
    showReason: Boolean,
    verticalPadDp: Int = CELL_VERTICAL_PADDING_DP,
): Int {
    val metrics = context.resources.displayMetrics
    fun densityPixels(valueDP: Int): Int =
        LauncherDesignTokens.dpToPx(valueDP, metrics.density)
    val geometry = DikcizAppCellGeometry.compute(
        tokens = LauncherDesignTokens.metrics(
            LauncherSurface.FrequentWidget,
        ),
        fontScale = context.resources.configuration.fontScale,
        density = metrics.density,
        columns = 1,
        widthPx = metrics.widthPixels,
        showLabels = showLabels,
        showMetadata = showReason,
        labelLines = labelLines,
        iconDpOverride = iconDp,
        measuredLabelLinePx = if (showLabels) {
            uiMeasuredLineHeightPx(
                context,
                sizeSp = GRID_LABEL_SP,
                weight = UiTypeRole.Label.weight,
            )
        } else {
            null
        },
        measuredMetadataLinePx = if (showReason) {
            uiMeasuredLineHeightPx(
                context,
                sizeSp = UiTypeRole.Reason.sizeSp,
                weight = UiTypeRole.Reason.weight,
                lineHeightSp = UiTypeRole.Reason.lineHeightSp,
            )
        } else {
            null
        },
    )
    val name = if (showLabels) {
        densityPixels(CELL_NAME_GAP_DP) + geometry.labelHeightPx
    } else {
        0
    }
    val reason = if (showReason) {
        densityPixels(CELL_REASON_GAP_DP) + geometry.metadataHeightPx
    } else {
        0
    }
    return geometry.iconPx + name + reason +
        densityPixels(verticalPadDp) * 2
}

private const val CELL_NAME_GAP_DP = 4
private const val CELL_REASON_GAP_DP = 2
private const val CELL_VERTICAL_PADDING_DP = 4
/** NS-1 step-1 shed padding: rows are kept, chrome thins. */
private const val TIGHT_VERTICAL_PADDING_DP = 2
private const val CELL_HORIZONTAL_PADDING_DP = 6

/**
 * Opaque suggestion semantic ID: slot index only, never the
 * package or label (dock rule: order is usage data).
 */
internal fun dikcizSuggestionSemanticID(
    widgetID: String,
    index: Int,
): String = "launcher:suggestion:$widgetID:$index"

internal fun dikcizDrawerSuggestionSemanticID(index: Int): String =
    "launcher:drawerSuggestion:$index"

/**
 * Suggestions as a placeable, resizable home widget
 * (0.68.0), replacing the fixed chrome strip. Fit-to-cell
 * grid: [columns] equal-weight cells per row, count from
 * the widget span, labels ellipsize inside their cell,
 * never scrolls (page swipe owns the gesture). Empty
 * state renders in place instead of vanishing, because a
 * placed widget owns its cells.
 */
internal class DikcizSuggestionsWidgetView(
    context: Context,
) : LinearLayout(context) {
    var buttons: List<View> = emptyList()
        private set

    var entries: List<DikcizSuggestionStripView.Entry> =
        emptyList()
        private set

    /**
     * Long-press on any non-cell part of the widget
     * (background, gaps, empty state) opens the widget
     * edit actions (0.69.0). Cells keep their own
     * long-press for the app sheet, which also carries
     * an Edit widget entry. Set once at placement;
     * [setEntries] rebinds it onto rebuilt children.
     */
    var onWidgetLongPressed: (() -> Unit)? = null

    /** Called per bound cell; drag source install (T4b). */
    var onCellBound: ((DikcizSuggestionStripView.Entry, View) -> Unit)? =
        null

    /**
     * NS-1: measured fitted capacity (whole cells that fit
     * the placed height at the row-aware fit), reported on
     * change so Dynamic Frequent commits exactly that many
     * cells instead of the span-only count. Null until the
     * widget has a real height.
     */
    var onCapacityChanged: ((Int) -> Unit)? = null

    /** Last reported [onCapacityChanged] value. */
    @Volatile
    var measuredFittedCapacity: Int? = null
        private set

    /** Why-label visibility, set by the binder (0.69.0). */
    var showWhyLabels: Boolean = true

    /** Unified options (0.75.0): app-label visibility. */
    var showLabels: Boolean = true

    private var lastColumns: Int = 1
    private var lastEmptyText: String = ""
    private var lastTier: WhyTier? = null
    private var lastVisibleCount: Int? = null
    private var lastFit: CellFit? = null

    /** What one cell can show at the widget's height. */
    private data class CellFit(
        val showLabels: Boolean,
        val labelLines: Int,
        val showReasons: Boolean,
        val verticalPadDp: Int = CELL_VERTICAL_PADDING_DP,
        val iconDpOverride: Int? = null,
    )

    /** NS-1 row-aware fit: the cell shape + whole rows shown. */
    private data class FitResult(
        val fit: CellFit,
        val visibleRows: Int,
    )

    /** Unified options (0.75.0): icon size in dp, null = auto. */
    var iconSizeDp: Int? = null

    /** Shape A grid (P4-T1b): 48dp icons, 12sp labels. */
    var gridLayout: Boolean = false

    /**
     * Name and empty-text colour, set by the binder (A1):
     * the wallpaper pair unless the widget has a card or
     * the user set a colour.
     */
    var textColorArgb: Int = UiTheme.current.onWallpaper

    /** Reason colour: muted on a plain card. */
    var reasonColorArgb: Int = UiTheme.current.onWallpaper

    /** No card behind the cells: draw the wallpaper shadow. */
    var onWallpaper: Boolean = true

    init {
        orientation = VERTICAL
        // NS-1: rows anchor to the top. Centring a too-tall
        // grid clipped the first and last rows symmetrically
        // (the Frequent cutoff); the empty state re-centres
        // in setEntries.
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        contentDescription =
            context.getString(R.string.dikciz_suggestions_title)
        isLongClickable = true
        setOnLongClickListener {
            val action = onWidgetLongPressed
                ?: return@setOnLongClickListener false
            action()
            true
        }
    }

    private fun View.bindWidgetLongPress() {
        isLongClickable = true
        setOnLongClickListener {
            val action = onWidgetLongPressed
                ?: return@setOnLongClickListener false
            action()
            true
        }
    }

    override fun onSizeChanged(
        width: Int,
        height: Int,
        oldWidth: Int,
        oldHeight: Int,
    ) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        // Dynamic reason copy is compact or regular by cell
        // width (§6.2); a resize across the tier boundary
        // re-renders the same entries at the new tier.
        val tier = cellTier(lastColumns)
        val tierChanged = tier != lastTier && entries.any { it.reason != null }
        val result = fitFor(entries.size, lastColumns)
        val visibleCount = minOf(
            entries.size, result.visibleRows * lastColumns.coerceAtLeast(1),
        )
        reportCapacity(lastColumns)
        if (tierChanged ||
            (lastVisibleCount != null && visibleCount != lastVisibleCount) ||
            (lastFit != null && result.fit != lastFit)
        ) {
            post {
                if (entries.isNotEmpty()) {
                    setEntries(entries, lastColumns, lastEmptyText)
                }
            }
        }
    }

    private fun iconDp(): Int? =
        iconSizeDp ?: if (gridLayout) GRID_ICON_DP else null

    private fun cellHeightPx(fit: CellFit): Int = suggestionCellHeightPx(
        context,
        iconDp = fit.iconDpOverride ?: iconDp(),
        showLabels = fit.showLabels,
        labelLines = fit.labelLines,
        showReason = fit.showReasons,
        verticalPadDp = fit.verticalPadDp,
    )

    /**
     * NS-1 row-aware degradation ladder. The old fit compared
     * the widget height to ONE cell, so a 3-row widget kept
     * full cells and the grid overflowed (clipped) instead of
     * shedding chrome. Now, for the rows [entryCount] wants:
     * 1. preserve every row by shedding optional chrome —
     *    reasons, then the second name line, then vertical
     *    padding 4dp -> 2dp;
     * 2. only then drop whole rows cleanly;
     * 3. only if even one row is too tall (short landscape /
     *    split-screen) drop the name, the padding, and scale
     *    the icon down to the available height — below 16dp
     *    when the widget itself is shorter than that, so the
     *    icon-only row never clips.
     * Unmeasured (height 0, wrap-content staging) keeps the
     * full fit and every row, as before.
     */
    private fun fitFor(entryCount: Int, columns: Int): FitResult {
        val safeColumns = columns.coerceAtLeast(1)
        val desiredRows = if (entryCount <= 0) {
            1
        } else {
            (entryCount + safeColumns - 1) / safeColumns
        }
        var fit = CellFit(showLabels, suggestionLabelLines(), showWhyLabels)
        val available = height - paddingTop - paddingBottom
        if (available <= 0) return FitResult(fit, desiredRows)
        fun overflows(rows: Int): Boolean =
            rows.toLong() * cellHeightPx(fit) > available
        // Step 1: shed chrome, keep every desired row.
        if (overflows(desiredRows)) fit = fit.copy(showReasons = false)
        if (overflows(desiredRows)) fit = fit.copy(labelLines = 1)
        if (overflows(desiredRows)) {
            fit = fit.copy(verticalPadDp = TIGHT_VERTICAL_PADDING_DP)
        }
        if (!overflows(desiredRows)) return FitResult(fit, desiredRows)
        // Step 2: drop whole rows at the shed fit.
        val fitting = DikcizAppCellGeometry.fittingRows(
            available, cellHeightPx(fit),
        )
        if (fitting >= 1 && !overflows(1)) {
            return FitResult(fit, minOf(desiredRows, fitting))
        }
        // Step 3: one row still too tall.
        if (overflows(1)) fit = fit.copy(showLabels = false)
        if (overflows(1)) fit = fit.copy(verticalPadDp = 0)
        if (overflows(1)) {
            val density = resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
            val baseIconDp = iconDp() ?: LauncherDesignTokens.metrics(LauncherSurface.FrequentWidget).iconDp
            // No 16dp floor: a widget shorter than 16dp must
            // shrink the icon below it, or the one icon-only
            // row clips. Round-to-nearest dp conversion can
            // still overshoot the available pixels, so step
            // down until the rendered icon height fits.
            var fitIconDp = (available / density).toInt()
                .coerceIn(1, baseIconDp)
            while (fitIconDp > 1 &&
                LauncherDesignTokens.dpToPx(fitIconDp, density) >
                available
            ) {
                fitIconDp -= 1
            }
            fit = fit.copy(iconDpOverride = fitIconDp)
        }
        return FitResult(fit, 1)
    }

    /**
     * NS-1 geometry capacity: whole cells the placed height
     * holds at the step-1 shed fit, independent of how many
     * entries are currently bound (a short eligible list must
     * not trap Dynamic Frequent at that count). The binder
     * caps it by span / owner maxCount.
     *
     * When not even one shed (labelled) row fits, [fitFor]
     * is in its step-3 icon-only regime and renders exactly
     * one row, so the capacity is [columns] — never zero.
     * That terminal row is spelled out here rather than
     * inherited from a fitting-rows floor, so the reported
     * capacity always matches the cells actually shown.
     */
    private fun fittedCapacity(columns: Int): Int? {
        if (height <= 0 || width <= 0) return null
        val available = height - paddingTop - paddingBottom
        if (available <= 0) return null
        val shedFit = CellFit(
            showLabels = showLabels,
            labelLines = 1,
            showReasons = false,
            verticalPadDp = TIGHT_VERTICAL_PADDING_DP,
        )
        val shedRows = available /
            cellHeightPx(shedFit).coerceAtLeast(1)
        return maxOf(1, shedRows) * columns.coerceAtLeast(1)
    }

    private fun reportCapacity(columns: Int) {
        val capacity = fittedCapacity(columns) ?: return
        if (capacity == measuredFittedCapacity) return
        measuredFittedCapacity = capacity
        onCapacityChanged?.invoke(capacity)
    }

    private fun cellTier(columns: Int): WhyTier {
        val density = resources.displayMetrics.density
        val cellWidthDp = if (width > 0 && density > 0f) {
            (width / columns.coerceAtLeast(1) / density).toInt()
        } else {
            DikcizWhyLabelFormatter.REGULAR_MINIMUM_CELL_DP
        }
        return DikcizWhyLabelFormatter.tierForCellWidth(cellWidthDp)
    }

    fun setEntries(
        newEntries: List<DikcizSuggestionStripView.Entry>,
        columns: Int,
        emptyText: String,
    ) {
        entries = newEntries
        lastColumns = columns
        lastEmptyText = emptyText
        lastTier = cellTier(columns)
        removeAllViews()
        if (newEntries.isEmpty()) {
            buttons = emptyList()
            lastVisibleCount = 0
            // Empty state only: centre the one line (NS-1).
            gravity = Gravity.CENTER
            addView(
                TextView(context).apply {
                    bindWidgetLongPress()
                    text = emptyText
                    applyUiType(UiTypeRole.Body, color = textColorArgb)
                    gravity = Gravity.CENTER
                    uiWallpaperShadow(onWallpaper)
                },
                LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT,
                ),
            )
            reportCapacity(columns)
            return
        }
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        val safeColumns = columns.coerceAtLeast(1)
        val result = fitFor(newEntries.size, safeColumns)
        val fit = result.fit
        lastFit = fit
        val visibleEntries = newEntries.take(
            result.visibleRows * safeColumns,
        )
        lastVisibleCount = visibleEntries.size
        val cells = mutableListOf<View>()
        visibleEntries.chunked(safeColumns).forEach { rowEntries ->
            val rowView = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.TOP
                isBaselineAligned = false
                bindWidgetLongPress()
            }
            rowEntries.forEach { entry ->
                val cell = suggestionCell(
                    context, entry, fit.showReasons,
                    showLabels = fit.showLabels,
                    iconSizeDp = fit.iconDpOverride ?: iconDp(),
                    whyTier = lastTier ?: WhyTier.REGULAR,
                    labelLines = fit.labelLines,
                    verticalPadDp = fit.verticalPadDp,
                    scaleDownIcon = fit.iconDpOverride != null,
                    ink = DikcizCellInk(textColorArgb, reasonColorArgb, onWallpaper),
                )
                cells += cell
                rowView.addView(
                    cell,
                    LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f),
                )
            }
            // Short last row keeps cell width: pad with spacers.
            repeat(safeColumns - rowEntries.size) {
                rowView.addView(
                    View(context).apply {
                        bindWidgetLongPress()
                    },
                    LayoutParams(0, 1, 1f),
                )
            }
            addView(
                rowView,
                LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        buttons = cells
        cells.zip(visibleEntries).forEach { (cell, entry) ->
            onCellBound?.invoke(entry, cell)
        }
        reportCapacity(safeColumns)
    }
}

/** Shared suggestion cell: icon, label, why-label. */
internal fun suggestionCell(
    context: Context,
    entry: DikcizSuggestionStripView.Entry,
    showWhyLabels: Boolean = true,
    showLabels: Boolean = true,
    iconSizeDp: Int? = null,
    whyTier: WhyTier = WhyTier.REGULAR,
    labelLines: Int = suggestionLabelLines(),
    padHorizontalDp: Int = CELL_HORIZONTAL_PADDING_DP,
    verticalPadDp: Int = CELL_VERTICAL_PADDING_DP,
    scaleDownIcon: Boolean = false,
    ink: DikcizCellInk = DikcizCellInk.wallpaper(),
): View {
    if (entry.placeholder) {
        return View(context).apply {
            importantForAccessibility =
                View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }
    // Dynamic Frequent (§6): reason copy from the one
    // source, compact/regular by cell width, spoken tier
    // for TalkBack, both only while the line is shown
    // (WL-3). Legacy entries keep their shipped text.
    val nowMs = System.currentTimeMillis()
    val dynamicWhy = entry.reason?.let { reason ->
        DikcizWhyLabelFormatter.format(
            context, reason, whyTier, nowMs,
        )
    }
    val whyText = dynamicWhy ?: entry.why
    val spokenWhy = entry.reason?.let { reason ->
        DikcizWhyLabelFormatter.format(
            context, reason, WhyTier.SPOKEN, nowMs,
        )
    } ?: whyText
    fun densityPixels(valueDP: Int): Int =
        LauncherDesignTokens.dpToPx(
            valueDP, context.resources.displayMetrics.density,
        )
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // A4: top-aligned, so free space falls below.
        gravity = Gravity.CENTER_HORIZONTAL
        background = uiRowFeedbackDrawable()
        contentDescription = if (
            dikcizSuggestionWhyLabelVisible(showWhyLabels, whyText)
        ) {
            context.getString(
                R.string.dikciz_suggestion_entry_description,
                entry.label,
                spokenWhy,
            )
        } else {
            entry.label
        }
        ViewCompat.setStateDescription(
            this,
            context.getString(
                R.string.dikciz_suggestion_entry_state,
            ),
        )
        isClickable = true
        isLongClickable = true
        setOnClickListener { view -> DikcizOpeningOrigin.from(view) { entry.onSelected() } }
        setOnLongClickListener {
            entry.onLongPressed(this)
            true
        }
        DikcizAccessibilityActions.installAppActionsAction(this)
        setPadding(
            densityPixels(padHorizontalDp),
            densityPixels(verticalPadDp),
            densityPixels(padHorizontalDp),
            densityPixels(verticalPadDp),
        )
        val reasonVisible =
            dikcizSuggestionWhyLabelVisible(showWhyLabels, whyText)
        minimumHeight = suggestionCellHeightPx(
            context,
            iconDp = iconSizeDp,
            showLabels = showLabels,
            labelLines = labelLines,
            showReason = reasonVisible,
            verticalPadDp = verticalPadDp,
        )
        val iconSize = densityPixels(
            iconSizeDp ?: LauncherDesignTokens.metrics(
                LauncherSurface.FrequentWidget,
            ).iconDp,
        )
        val iconView = ImageView(context).apply {
            scaleType = if (scaleDownIcon) {
                ImageView.ScaleType.FIT_CENTER
            } else {
                ImageView.ScaleType.CENTER
            }
            contentDescription = null
            importantForAccessibility =
                View.IMPORTANT_FOR_ACCESSIBILITY_NO
            entry.icon?.let { setImageDrawable(it) }
        }
        addView(iconView, LinearLayout.LayoutParams(iconSize, iconSize))
        DikcizDots.bind(this, listOfNotNull(entry.application?.targetKey()?.dotApp), iconView)
        if (showLabels) {
            val label = UiLabel(context).apply {
                configure(
                    name = entry.label,
                    allowSecondLine = labelLines >= 2,
                    sizeSp = GRID_LABEL_SP,
                    color = ink.name,
                    shadow = ink.onWallpaper,
                )
                importantForAccessibility =
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            addView(
                label,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    // NS-1: the label box is exactly its
                    // reserved lines, so reasons stay level
                    // across the row and no line can paint
                    // into the reason or the next row.
                    label.reserveHeightPx(),
                ).apply { topMargin = densityPixels(CELL_NAME_GAP_DP) },
            )
        }
        if (reasonVisible) {
            addView(
                TextView(context).apply {
                    text = whyText
                    applyUiType(UiTypeRole.Reason, color = ink.reason)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize =
                        android.text.TextUtils.TruncateAt.END
                    uiWallpaperShadow(ink.onWallpaper)
                    importantForAccessibility =
                        View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    // NS-1: exact measured reason line.
                    uiMeasuredLineHeightPx(
                        context,
                        sizeSp = UiTypeRole.Reason.sizeSp,
                        weight = UiTypeRole.Reason.weight,
                        lineHeightSp = UiTypeRole.Reason.lineHeightSp,
                    ),
                ).apply { topMargin = densityPixels(CELL_REASON_GAP_DP) },
            )
        }
    }
}

/** Cache entries before per-widget binding. */
internal fun dikcizSuggestionSemanticID(index: Int): String =
    "launcher:suggestion:cache:$index"

/** Shape A grid geometry (P4-T1b, section 9.3). */
internal const val GRID_ICON_DP = 48
internal const val GRID_LABEL_SP = 12f
