package org.fossify.home.dikciz.home

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.abs
import org.fossify.home.dikciz.describePageForTalkBack
import org.fossify.home.dikciz.stopMoveAnimationsAtRest
import org.fossify.home.dikciz.DikcizHomeActivity
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PADDING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.PAGE_CACHE_MAXIMUM_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.PAGE_CACHE_NEIGHBOR_OFFSET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.PAGE_CONTENT_EDGE_INSET_DP
import org.fossify.home.dikciz.DikcizPageGridLayout
import org.fossify.home.dikciz.HomeConfiguration
import org.fossify.home.dikciz.HomePage
import org.fossify.home.dikciz.HomeWidget
import org.fossify.home.dikciz.HtmlHomeWidget
import org.fossify.home.dikciz.columnIndex
import org.fossify.home.dikciz.findWidget
import org.fossify.home.dikciz.pagesByColumn
import org.fossify.home.dikciz.pagesInColumn
import org.fossify.home.dikciz.registerSuggestionAutomationViews
import org.fossify.home.dikciz.rowIndex
import org.fossify.home.dikciz.selectedPage
import org.fossify.home.dikciz.showFreeSpaceMenu
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.widgetsInPageOrder
import org.fossify.home.dikciz.withCell

/**
 * PL-5.1: the pages of the home screen. Owns one canvas per
 * page that is built, keeps the neighbours ready, and moves
 * canvases when the selected page changes: by itself here, or
 * under a finger through [slide].
 */
internal class PageHost(private val activity: DikcizHomeActivity) {
    val canvases = mutableMapOf<String, DikcizPageGridLayout>()
    val automationViews = mutableMapOf<String, MutableMap<String, View>>()
    private val models = mutableMapOf<String, HomePage>()

    /** The page whose widgets are being created right now. */
    var pageBeingBuilt: HomePage? = null
        private set
    val slide = PageSlide(activity, this)
    val indicators = PageIndicators(activity)
    val lockedCorner = LockedHoldCorner(activity)
    private val prepareRunnable = Runnable(::prepareNextNeighbor)

    private val canvasHost: FrameLayout
        get() = activity.pageCanvasHost

    fun create(
        configuration: HomeConfiguration,
        page: HomePage,
    ): DikcizPageGridLayout {
        val pageCanvas = DikcizPageGridLayout(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            grid = configuration.nativeGrid
            visibility = View.INVISIBLE
        }
        configureCanvas(pageCanvas)
        val pageViews = mutableMapOf<String, View>()
        activity.pageAutomationViewCapture = pageViews
        pageBeingBuilt = page
        try {
            if (page.widgets.isEmpty()) {
                pageCanvas.addView(activity.buildEmptyPageView(page))
            } else {
                page.widgetsInPageOrder().forEach { widget ->
                    pageCanvas.addView(
                        activity.createWidgetView(
                            widget = widget,
                            isPageLocked = page.locked,
                        ),
                    )
                }
            }
            pageCanvas.setOnLongClickListener {
                if (activity.lastGoodFallbackActive) {
                    return@setOnLongClickListener false
                }
                activity.showFreeSpaceMenu(page, pageCanvas)
                true
            }
            describePageForTalkBack(pageCanvas, page)
        } finally {
            pageBeingBuilt = null
            activity.pageAutomationViewCapture = null
        }
        canvasHost.addView(pageCanvas)
        canvases[page.id] = pageCanvas
        automationViews[page.id] = pageViews
        models[page.id] = page
        return pageCanvas
    }

    fun configureCanvas(pageCanvas: DikcizPageGridLayout) {
        pageCanvas.background = null
        val pageEdgeInsetPixels = activity.densityPixels(PAGE_CONTENT_EDGE_INSET_DP)
        pageCanvas.setPadding(
            pageEdgeInsetPixels,
            pageEdgeInsetPixels,
            pageEdgeInsetPixels,
            pageEdgeInsetPixels,
        )
        val pageLayoutParameters = pageCanvas.layoutParams as ViewGroup.MarginLayoutParams
        pageLayoutParameters.setMargins(NO_PADDING, NO_PADDING, NO_PADDING, NO_PADDING)
        pageCanvas.layoutParams = pageLayoutParameters
    }

    fun clear() {
        slide.abort()
        canvasHost.removeAllViews()
        canvases.clear()
        automationViews.clear()
        models.clear()
        activity.pruneSuggestionsWidgetViews()
        activity.registerSuggestionAutomationViews()
    }

    private fun drop(pageID: String) {
        automationViews.remove(pageID)
        models.remove(pageID)
        canvases.remove(pageID)?.let(canvasHost::removeView)
    }

    fun reconcile(configuration: HomeConfiguration) {
        canvases.keys.toList().forEach { pageID ->
            val previous = models[pageID] ?: return@forEach
            val page = configuration.pages.firstOrNull { it.id == pageID }
            if (page == null || page.position != previous.position || page.locked != previous.locked ||
                page.widgets.isEmpty() != previous.widgets.isEmpty()
            ) {
                drop(pageID)
                return@forEach
            }
            val canvas = canvases.getValue(pageID)
            val views = automationViews.getValue(pageID).toMutableMap()
            previous.widgets.forEach widgetLoop@ { oldWidget ->
                val current = page.findWidget(oldWidget.id)
                val frame = views[activity.widgetSemanticID(oldWidget.id)] ?: return@widgetLoop
                if (current != null && canReuseWidgetSurface(oldWidget, current)) {
                    if (oldWidget.cell != current.cell) {
                        (frame.layoutParams as DikcizPageGridLayout.LayoutParams).cell = current.cell
                        // PL-10.7 F1: a settle/slide animator still running
                        // would keep writing its old offset on top of the new
                        // cell (item drawn at cell + drag delta).
                        stopMoveAnimationsAtRest(frame)
                        frame.requestLayout()
                    }
                } else {
                    views.entries.removeAll { (_, view) -> viewBelongsToWidget(view, frame) }
                    canvas.removeView(frame)
                }
            }
            pageBeingBuilt = page
            activity.pageAutomationViewCapture = views
            try {
                page.widgetsInPageOrder().forEach { widget ->
                    if (!views.containsKey(activity.widgetSemanticID(widget.id))) {
                        canvas.addView(activity.createWidgetView(widget, page.locked))
                    }
                }
                canvas.setOnLongClickListener {
                    if (activity.lastGoodFallbackActive) false else {
                        activity.showFreeSpaceMenu(page, canvas)
                        true
                    }
                }
                describePageForTalkBack(canvas, page)
            } finally {
                pageBeingBuilt = null
                activity.pageAutomationViewCapture = null
            }
            automationViews[pageID] = views
            models[pageID] = page
            activity.refreshCachedHtmlWidgets(page, canvas)
        }
        // Reconcile may have removed/resized suggestion widgets:
        // prune dead views and rebind at current capacity now,
        // not on the next async dock refresh.
        activity.bindSuggestionsWidgets()
        activity.bindCategoriesWidgets()
    }

    private fun canReuseWidgetSurface(previous: HomeWidget, current: HomeWidget): Boolean {
        val comparable = if (previous is HtmlHomeWidget && current is HtmlHomeWidget) {
            current.copy(cell = previous.cell, state = previous.state, itemStates = previous.itemStates)
        } else {
            current.withCell(previous.cell)
        }
        return previous == comparable
    }

    private fun viewBelongsToWidget(view: View, frame: View): Boolean {
        var ancestor: View? = view
        while (ancestor != null) {
            if (ancestor === frame) return true
            ancestor = ancestor.parent as? View
        }
        return false
    }

    /**
     * Show [destination] as the selected page. A finger movement
     * that selects its own page keeps the canvases it is
     * moving; any other change ends it. [previousPage] null or
     * [animate] false switches at once.
     */
    fun show(
        previousCanvas: DikcizPageGridLayout,
        previousPage: HomePage?,
        destination: DikcizPageGridLayout,
        selectedPage: HomePage,
        animate: Boolean,
    ) {
        if (slide.keeps(selectedPage.id)) return
        slide.abort()
        val previousTranslationX = previousCanvas.translationX
        val previousTranslationY = previousCanvas.translationY
        val destinationWasVisible = destination.visibility == View.VISIBLE
        val destinationTranslationX = destination.translationX
        val destinationTranslationY = destination.translationY
        val changed = animate &&
            previousCanvas !== destination && previousPage != null &&
            previousCanvas.width > 0
        // Less motion: nothing travels, the new page fades in.
        val fade = changed && UiMotion.reducedMotion(activity)
        val animateTransition = changed && !fade
        canvases.values.forEach { canvas ->
            canvas.animate().cancel()
            canvas.alpha = 1f
            canvas.translationX = 0f
            canvas.translationY = 0f
            canvas.visibility = if (canvas === destination ||
                (animateTransition && canvas === previousCanvas)
            ) {
                View.VISIBLE
            } else {
                View.INVISIBLE
            }
        }
        if (fade) fadeIn(destination)
        if (!animateTransition || previousPage == null) return
        val horizontal = previousPage.position.column != selectedPage.position.column
        val direction = if (horizontal) {
            (selectedPage.position.column - previousPage.position.column).compareTo(0)
        } else {
            (selectedPage.position.row - previousPage.position.row).compareTo(0)
        }
        val offsetX = if (horizontal) direction * canvasHost.width.toFloat() else 0f
        val offsetY = if (horizontal) 0f else direction * canvasHost.height.toFloat()
        previousCanvas.visibility = View.VISIBLE
        previousCanvas.translationX = previousTranslationX
        previousCanvas.translationY = previousTranslationY
        destination.translationX = if (destinationWasVisible) destinationTranslationX else offsetX
        destination.translationY = if (destinationWasVisible) destinationTranslationY else offsetY
        destination.animate()
            .translationX(0f).translationY(0f)
            .setDuration(UiMotion.MOVE_MS)
            .setInterpolator(UiMotion.moveInterpolator)
            .start()
        previousCanvas.animate()
            .translationX(-offsetX).translationY(-offsetY)
            .setDuration(UiMotion.MOVE_MS)
            .setInterpolator(UiMotion.moveInterpolator)
            .withEndAction {
                if (activity.widgetContainer !== previousCanvas) {
                    previousCanvas.visibility = View.INVISIBLE
                }
                previousCanvas.translationX = 0f
                previousCanvas.translationY = 0f
            }
            .start()
    }

    fun fadeIn(canvas: View) {
        canvas.alpha = 0f
        canvas.animate()
            .alpha(1f)
            .setDuration(UiMotion.REDUCED_FADE_MS)
            .setInterpolator(UiMotion.inInterpolator)
            .start()
    }

    /** Build neighbours once the pages have arrived, never while they move. */
    fun schedulePreparation() {
        cancelPreparation()
        if (slide.active) return
        activity.mainHandler.postDelayed(
            prepareRunnable,
            UiMotion.durationMs(UiMotion.MOVE_MS, UiMotion.reducedMotion(activity)),
        )
    }

    fun cancelPreparation() {
        activity.mainHandler.removeCallbacks(prepareRunnable)
    }

    private fun prepareNextNeighbor() {
        if (!activity.isActivityStarted || activity.isFinishing || activity.isDestroyed) return
        val configuration = activity.homeConfiguration ?: return
        val selectedPage = configuration.selectedPage() ?: return
        val dragState = activity.dragState
        if (dragState.activeWidgetMove != null || dragState.pendingWidgetMove != null ||
            dragState.activeWidgetResize != null || dragState.activeWidgetEdit != null ||
            dragState.isWidgetDropPending
        ) {
            schedulePreparation()
            return
        }
        val neighbors = neighbors(configuration, selectedPage)
        val page = neighbors.firstOrNull { !canvases.containsKey(it.id) } ?: return
        trim((neighbors.map(HomePage::id) + selectedPage.id).toSet())
        create(configuration, page)
        schedulePreparation()
    }

    private fun trim(protectedPageIDs: Set<String>) {
        while (canvases.size >= PAGE_CACHE_MAXIMUM_COUNT) {
            val pageID = canvases.keys.firstOrNull { it !in protectedPageIDs } ?: return
            drop(pageID)
        }
        activity.pruneSuggestionsWidgetViews()
        activity.registerSuggestionAutomationViews()
    }

    /** Low memory: keep only the page on screen. */
    fun releaseNeighbors(selectedPageID: String?) {
        slide.abort()
        canvases.keys.toList()
            .filter { pageID ->
                pageID != selectedPageID && canvases[pageID] !== activity.widgetContainer
            }
            .forEach(::drop)
    }

    private fun neighbors(
        configuration: HomeConfiguration,
        selectedPage: HomePage,
    ): List<HomePage> {
        val columns = configuration.pagesByColumn()
        val selectedColumnIndex = configuration.columnIndex(selectedPage)
        val rows = configuration.pagesInColumn(selectedPage.position.column)
        val selectedRowIndex = configuration.rowIndex(selectedPage)
        return listOfNotNull(
            columns.getOrNull(selectedColumnIndex - PAGE_CACHE_NEIGHBOR_OFFSET)
                ?.minByOrNull { page -> abs(page.position.row - selectedPage.position.row) },
            columns.getOrNull(selectedColumnIndex + PAGE_CACHE_NEIGHBOR_OFFSET)
                ?.minByOrNull { page -> abs(page.position.row - selectedPage.position.row) },
            rows.getOrNull(selectedRowIndex - PAGE_CACHE_NEIGHBOR_OFFSET),
            rows.getOrNull(selectedRowIndex + PAGE_CACHE_NEIGHBOR_OFFSET),
        )
            .filter { page -> page.id != selectedPage.id }
            .distinctBy(HomePage::id)
    }
}
