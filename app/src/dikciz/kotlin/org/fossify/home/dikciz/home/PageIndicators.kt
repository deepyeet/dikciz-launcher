package org.fossify.home.dikciz.home

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.abs
import org.fossify.home.dikciz.DikcizHomeActivity
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.COMPACT_PAGE_INDICATOR_THICKNESS_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.ENABLED_WIDGET_ALPHA
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_PAGE_INDICATOR_INTERACTION
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ACTION
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_FROM_PAGE_INDEX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_PAGE_AXIS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_TO_PAGE_INDEX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FULL_WEIGHT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_SIZE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_WEIGHT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.PAGE_INDICATOR_AUTO_HIDE_DELAY_MILLISECONDS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.PAGE_INDICATOR_THICKNESS_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_ID_HORIZONTAL_PAGE_INDICATOR
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_ID_VERTICAL_PAGE_INDICATOR
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.TRANSPARENT_OPACITY
import org.fossify.home.dikciz.DikcizPageIndicatorMode
import org.fossify.home.dikciz.DikcizPageIndicatorView
import org.fossify.home.dikciz.HomeConfiguration
import org.fossify.home.dikciz.HomePage
import org.fossify.home.dikciz.LauncherDesignTokens
import org.fossify.home.dikciz.PageInsertionSide
import org.fossify.home.dikciz.PageNavigationAxis
import org.fossify.home.dikciz.columnIndex
import org.fossify.home.dikciz.pagesByColumn
import org.fossify.home.dikciz.pagesInColumn
import org.fossify.home.dikciz.registerAutomationView
import org.fossify.home.dikciz.rowIndex
import org.fossify.home.dikciz.ui.UiMotion

/** PL-5.1: the page dot rails: what they show, where, and when. */
internal class PageIndicators(private val activity: DikcizHomeActivity) {
    private var horizontalEligible = false
    private var verticalEligible = false
    private val hideRunnable = Runnable { hide() }

    fun configure(
        configuration: HomeConfiguration,
        selectedPage: HomePage,
    ) {
        val mode = configuration.chrome.pageIndicatorMode
        val columns = configuration.pagesByColumn()
        val rows = configuration.pagesInColumn(selectedPage.position.column)
        configure(
            indicator = activity.horizontalPageIndicator,
            axis = PageNavigationAxis.Horizontal,
            mode = mode,
            pageTitles = columns.map { pages -> pages.first().title },
            selectedIndex = configuration.columnIndex(selectedPage),
            homeIndex = columns.indexOfFirst { pages ->
                pages.any { it.id == configuration.homePageID }
            },
            semanticID = SEMANTIC_ID_HORIZONTAL_PAGE_INDICATOR,
        ) { columnIndex ->
            configuration.pagesByColumn().getOrNull(columnIndex)
                ?.minByOrNull { page -> abs(page.position.row - selectedPage.position.row) }
                ?.let { page -> activity.selectPage(page.id) }
        }
        configure(
            indicator = activity.verticalPageIndicator,
            axis = PageNavigationAxis.Vertical,
            mode = mode,
            pageTitles = rows.map(HomePage::title),
            selectedIndex = configuration.rowIndex(selectedPage),
            homeIndex = rows.indexOfFirst { it.id == configuration.homePageID },
            semanticID = SEMANTIC_ID_VERTICAL_PAGE_INDICATOR,
        ) { rowIndex ->
            configuration.pagesInColumn(selectedPage.position.column).getOrNull(rowIndex)
                ?.let { page -> activity.selectPage(page.id) }
        }
        if (mode == DikcizPageIndicatorMode.AutoHide) {
            showTemporarily()
        } else {
            cancelHiding()
        }
        updateBottomRowVisibility()
    }

    private fun configure(
        indicator: DikcizPageIndicatorView,
        axis: PageNavigationAxis,
        mode: DikcizPageIndicatorMode,
        pageTitles: List<String>,
        selectedIndex: Int,
        homeIndex: Int,
        semanticID: String,
        onPageSelectionRequested: (Int) -> Unit,
    ) {
        indicator.axis = axis.indicatorAxis
        indicator.isCompact = mode != DikcizPageIndicatorMode.Auto
        // Overlay and auto-hide rails both float over the canvas and
        // take no layout space, identically on both axes; auto-hide
        // additionally fades out after each page change.
        indicator.isOverlay = mode == DikcizPageIndicatorMode.Overlay ||
            mode == DikcizPageIndicatorMode.AutoHide
        // Invariant grid margin (P2.1, A-25): in-layout modes
        // (Auto/Compact) reserve the rail strip at any page
        // count, so adding a second page never resizes cells.
        // Below two pages the rail is INVISIBLE (space held,
        // nothing drawn, out of the accessibility tree); page
        // creation stays in the launcher control sheet, and
        // automation long-press on the registered rail view
        // still works because it remains in the hierarchy.
        val railLayout = LauncherDesignTokens.pageRailLayout(
            mode, pageTitles.size,
        )
        val eligible = railLayout.indicatorVisible
        when (axis) {
            PageNavigationAxis.Horizontal -> horizontalEligible = eligible
            PageNavigationAxis.Vertical -> verticalEligible = eligible
        }
        place(indicator, axis, mode)
        indicator.animate().cancel()
        indicator.isAutoHidden = false
        indicator.onAccessibilityFocusRequested = {
            showTemporarily()
        }
        indicator.alpha = ENABLED_WIDGET_ALPHA
        indicator.visibility = when {
            eligible -> View.VISIBLE
            railLayout.reservesLayoutSpace -> View.INVISIBLE
            else -> View.GONE
        }
        // Only an in-layout rail earns the grid's outer-padding
        // credit, and it earns it at any page count (A-25).
        // Overlay rails float over the canvas and hidden rails
        // are gone, so the grid keeps the full area in both.
        val railInLayout = railLayout.reservesLayoutSpace
        (activity.cachedPageCanvases.values + activity.widgetContainer).forEach { canvas ->
            when (axis) {
                PageNavigationAxis.Horizontal -> canvas.isHorizontalRailVisible = railInLayout
                PageNavigationAxis.Vertical -> canvas.isVerticalRailVisible = railInLayout
            }
        }
        if (axis == PageNavigationAxis.Horizontal) {
            // The chrome shortcuts share the bottom row with the horizontal
            // rail. When the rail leaves the row, stretch the shortcuts
            // across it and keep their buttons at the end instead of
            // jumping left.
            val launcherControl = activity.launcherControl
            val parameters = launcherControl.layoutParams as LinearLayout.LayoutParams
            parameters.width = if (railInLayout) {
                LinearLayout.LayoutParams.WRAP_CONTENT
            } else {
                NO_SIZE
            }
            parameters.weight = if (railInLayout) NO_WEIGHT else FULL_WEIGHT
            launcherControl.layoutParams = parameters
            // A5: top-aligned, so the icons stay level under
            // labels of one or two lines.
            launcherControl.gravity = if (railInLayout) {
                Gravity.TOP
            } else {
                Gravity.TOP or Gravity.END
            }
        }
        indicator.setPages(pageTitles)
        indicator.setSelectedPageIndex(selectedIndex)
        indicator.setHomePageIndex(homeIndex)
        indicator.onPageSelectionRequested = onPageSelectionRequested
        indicator.onOverviewRequested = {
            activity.showPageOverview()
        }
        indicator.onPageEdgeLongPressed = { side ->
            activity.createPageAtRailExtremity(axis, side)
        }
        indicator.onInteraction = { interaction ->
            activity.dikcizLogger.debug(
                EVENT_PAGE_INDICATOR_INTERACTION,
                mapOf(
                    FIELD_ACTION to interaction.action.persistedValue,
                    FIELD_PAGE_AXIS to axis.persistedValue,
                    FIELD_FROM_PAGE_INDEX to interaction.fromPageIndex,
                    FIELD_TO_PAGE_INDEX to interaction.toPageIndex,
                ),
            )
            if (mode == DikcizPageIndicatorMode.AutoHide) {
                showTemporarily()
            }
        }
        activity.registerAutomationView(semanticID, indicator)
        PageInsertionSide.entries.forEach { side ->
            activity.registerAutomationView(
                activity.pageIndicatorEdgeSemanticID(axis, side), indicator,
            )
        }
    }

    /**
     * Parents a rail for [mode]: overlay rails float over the page canvas
     * (horizontal along its bottom edge, vertical along its end edge) and
     * take no layout space; every other mode restores the rail to its
     * original in-layout slot at the mode's thickness.
     */
    private fun place(
        indicator: DikcizPageIndicatorView,
        axis: PageNavigationAxis,
        mode: DikcizPageIndicatorMode,
    ) {
        val thickness = activity.densityPixels(
            if (mode == DikcizPageIndicatorMode.Auto) {
                PAGE_INDICATOR_THICKNESS_DP
            } else {
                COMPACT_PAGE_INDICATOR_THICKNESS_DP
            },
        )
        if (mode == DikcizPageIndicatorMode.Overlay ||
            mode == DikcizPageIndicatorMode.AutoHide
        ) {
            if (indicator.parent !== activity.pageArea) {
                (indicator.parent as? ViewGroup)?.removeView(indicator)
                activity.pageArea.addView(indicator)
            }
            indicator.layoutParams = when (axis) {
                PageNavigationAxis.Horizontal -> FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    thickness,
                    Gravity.BOTTOM,
                )
                PageNavigationAxis.Vertical -> FrameLayout.LayoutParams(
                    thickness,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.END,
                )
            }
            return
        }
        val homeParent: ViewGroup = when (axis) {
            PageNavigationAxis.Horizontal -> activity.bottomChromeRow
            PageNavigationAxis.Vertical -> activity.pageAreaRow
        }
        if (indicator.parent !== homeParent) {
            (indicator.parent as? ViewGroup)?.removeView(indicator)
            // Horizontal rail sits before the chrome shortcuts; vertical
            // rail sits after the page area.
            val index = when (axis) {
                PageNavigationAxis.Horizontal -> 0
                PageNavigationAxis.Vertical -> homeParent.childCount
            }
            homeParent.addView(indicator, index)
        }
        indicator.layoutParams = when (axis) {
            PageNavigationAxis.Horizontal -> LinearLayout.LayoutParams(
                NO_SIZE,
                thickness,
                FULL_WEIGHT,
            )
            PageNavigationAxis.Vertical -> LinearLayout.LayoutParams(
                thickness,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
    }

    fun showTemporarily() {
        cancelHiding()
        listOf(
            activity.horizontalPageIndicator to horizontalEligible,
            activity.verticalPageIndicator to verticalEligible,
        ).forEach { (indicator, eligible) ->
            if (eligible) {
                indicator.animate().cancel()
                indicator.isAutoHidden = false
                indicator.alpha = ENABLED_WIDGET_ALPHA
                indicator.visibility = View.VISIBLE
            }
        }
        hideLater()
    }

    fun cancelHiding() {
        activity.mainHandler.removeCallbacks(hideRunnable)
    }

    private fun hideLater() {
        activity.mainHandler.postDelayed(
            hideRunnable,
            PAGE_INDICATOR_AUTO_HIDE_DELAY_MILLISECONDS,
        )
    }

    private fun hide() {
        if (activity.homeConfiguration?.chrome?.pageIndicatorMode !=
            DikcizPageIndicatorMode.AutoHide
        ) {
            return
        }
        // "Only while moving": never fade while pages move.
        if (activity.pageHost.slide.active) {
            hideLater()
            return
        }
        // Fade to alpha 0 but stay VISIBLE: INVISIBLE would drop
        // the rail from the accessibility tree and take TalkBack
        // page navigation with it. While auto-hidden the rail
        // passes touches through, and accessibility focus on it
        // restores visibility (see DikcizPageIndicatorView).
        listOf(
            activity.horizontalPageIndicator,
            activity.verticalPageIndicator,
        ).forEach { indicator ->
            if (indicator.visibility == View.VISIBLE && !indicator.isAutoHidden) {
                // Never fade out from under TalkBack focus or a
                // holding finger; re-check after another delay.
                if (indicator.isAccessibilityFocused || indicator.isHeld) {
                    hideLater()
                    return@forEach
                }
                indicator.isAutoHidden = true
                val reduced = UiMotion.reducedMotion(activity)
                indicator.animate()
                    .alpha(TRANSPARENT_OPACITY)
                    .setDuration(UiMotion.durationMs(UiMotion.OUT_MS, reduced))
                    .setInterpolator(UiMotion.outInterpolator)
                    .start()
            }
        }
    }

    fun updateBottomRowVisibility() {
        val railInRow =
            activity.horizontalPageIndicator.parent === activity.bottomChromeRow &&
                activity.horizontalPageIndicator.visibility != View.GONE
        activity.bottomChromeRow.visibility =
            if (railInRow || activity.launcherControl.visibility != View.GONE) {
                View.VISIBLE
            } else {
                View.GONE
            }
    }
}
