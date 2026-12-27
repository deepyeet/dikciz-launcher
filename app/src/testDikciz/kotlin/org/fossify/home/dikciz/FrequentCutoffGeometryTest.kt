package org.fossify.home.dikciz

import android.app.Activity
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import java.io.File
import kotlin.math.ceil
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiLabel
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.uiMeasuredLineHeightPx
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * NS-1: Frequent / predictive cutoff. The widget fit is
 * row-aware (shed chrome, then whole rows, then the name),
 * cell heights are measured from the real font, rows anchor
 * to the top, and the measured fitted capacity is reported
 * for Dynamic Frequent. Real-viewport visible-count floors
 * live in Pl10SmallWidePictureTest (206-211).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class FrequentCutoffGeometryTest {

    private var savedLabelLines: Int = 2

    @Before
    fun setUp() {
        savedLabelLines = LauncherDesignTokens.labelLines
        LauncherDesignTokens.labelLines = 2
    }

    @After
    fun tearDown() {
        LauncherDesignTokens.labelLines = savedLabelLines
        RuntimeEnvironment.setFontScale(1.0f)
    }

    private fun host(): Activity =
        Robolectric.buildActivity(Activity::class.java)
            .create().visible().get()

    private fun entries(count: Int) =
        (0 until count).map { index ->
            DikcizSuggestionStripView.Entry(
                key = "example.invented.app$index",
                label = UiFixtures.labels[index % UiFixtures.labels.size],
                why = "Often",
                icon = UiFixtures.icon(index),
                semanticID = "f:$index",
                onSelected = {},
                onLongPressed = {},
            )
        }

    private fun widget(host: Activity): DikcizSuggestionsWidgetView =
        DikcizSuggestionsWidgetView(host).apply {
            gridLayout = true
            showWhyLabels = true
            showLabels = true
        }

    /** Lay [view] out at 412dp x [heightPx], settling rebinds. */
    private fun layout(
        host: Activity,
        view: DikcizSuggestionsWidgetView,
        heightPx: Int,
    ) {
        val density = host.resources.displayMetrics.density
        val widthPx = (412 * density).toInt()
        if (view.parent == null) {
            val frame = FrameLayout(host)
            frame.addView(
                view,
                FrameLayout.LayoutParams(widthPx, heightPx),
            )
            host.setContentView(frame)
        } else {
            view.layoutParams =
                FrameLayout.LayoutParams(widthPx, heightPx)
        }
        repeat(2) {
            view.measure(
                View.MeasureSpec.makeMeasureSpec(
                    widthPx, View.MeasureSpec.EXACTLY,
                ),
                View.MeasureSpec.makeMeasureSpec(
                    heightPx, View.MeasureSpec.EXACTLY,
                ),
            )
            view.layout(0, 0, widthPx, heightPx)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(heightPx, view.height)
    }

    private fun texts(view: View): List<String> {
        val found = mutableListOf<String>()
        fun walk(node: View) {
            if (node is TextView && node.visibility == View.VISIBLE) {
                found += node.text.toString()
            }
            if (node is ViewGroup) {
                (0 until node.childCount).forEach { walk(node.getChildAt(it)) }
            }
        }
        walk(view)
        return found
    }

    /** NS-1 zero-clipping invariant over every rendered cell. */
    private fun assertNoClipping(view: DikcizSuggestionsWidgetView) {
        view.buttons.forEach { cell ->
            val row = cell.parent as View
            assertTrue("cell top", row.top + cell.top >= view.paddingTop)
            assertTrue(
                "cell bottom ${row.top + cell.bottom} > ${view.height}",
                row.top + cell.bottom <= view.height - view.paddingBottom,
            )
            if (cell is ViewGroup) {
                (0 until cell.childCount).forEach { index ->
                    val child = cell.getChildAt(index)
                    if (child is TextView) {
                        assertTrue(
                            "text bottom inside cell",
                            child.bottom <=
                                cell.height - cell.paddingBottom,
                        )
                    }
                    if (child is UiLabel) {
                        assertTrue(
                            "label box holds its reserved lines",
                            child.height >= child.reserveHeightPx(),
                        )
                    }
                }
            }
        }
    }

    private fun cellHeight(
        host: Activity,
        labelLines: Int,
        showReason: Boolean,
        verticalPadDp: Int,
    ): Int = suggestionCellHeightPx(
        host,
        iconDp = GRID_ICON_DP,
        showLabels = true,
        labelLines = labelLines,
        showReason = showReason,
        verticalPadDp = verticalPadDp,
    )

    @Test
    fun measuredLinesWinAndHeadlessFallbackNeverUndercounts() {
        val tokens = LauncherDesignTokens.metrics(
            LauncherSurface.FrequentWidget,
        )
        val measured = DikcizAppCellGeometry.compute(
            tokens = tokens,
            fontScale = 1.0f,
            density = 2.0f,
            columns = 4,
            widthPx = 824,
            showMetadata = true,
            labelLines = 2,
            measuredLabelLinePx = 41,
            measuredMetadataLinePx = 29,
        )
        assertEquals(82, measured.labelHeightPx)
        assertEquals(29, measured.metadataHeightPx)

        // Headless: ceil(sp * 1.38 * density * fontScale).
        val headless = DikcizAppCellGeometry.compute(
            tokens = tokens,
            fontScale = 1.0f,
            density = 2.0f,
            columns = 4,
            widthPx = 824,
            showMetadata = true,
            labelLines = 1,
        )
        assertEquals(ceil(12f * 1.38f * 2.0f).toInt(), headless.labelHeightPx)
        assertEquals(
            ceil(10f * 1.38f * 2.0f).toInt(),
            headless.metadataHeightPx,
        )
        assertEquals(1.38f, DikcizAppCellGeometry.HEADLESS_LINE_HEIGHT_FACTOR)
    }

    @Test
    fun uiLabelReserveIsExactFontMetrics() {
        val host = host()
        val label = UiLabel(host).apply {
            configure(
                name = "Aurora Notes",
                allowSecondLine = true,
                sizeSp = GRID_LABEL_SP,
            )
        }
        val metrics = label.paint.fontMetrics
        val expected = ceil(metrics.descent - metrics.ascent).toInt()
        assertEquals(expected, label.singleLineHeightPx())
        assertEquals(expected * 2, label.reserveHeightPx())
        // The probe used for cell heights agrees with the view.
        assertEquals(
            expected,
            uiMeasuredLineHeightPx(
                host,
                sizeSp = GRID_LABEL_SP,
                weight = UiTypeRole.Label.weight,
            ),
        )
        // Reason line never undercounts its 13sp spacing.
        val density = host.resources.displayMetrics.density
        val fontScale = host.resources.configuration.fontScale
        assertTrue(
            uiMeasuredLineHeightPx(
                host,
                sizeSp = UiTypeRole.Reason.sizeSp,
                weight = UiTypeRole.Reason.weight,
                lineHeightSp = UiTypeRole.Reason.lineHeightSp,
            ) >= ceil(13f * density * fontScale).toInt(),
        )
    }

    @Test
    fun ladderShedsChromeBeforeDroppingWholeRows() {
        val host = host()
        val view = widget(host)
        view.setEntries(entries(12), columns = 4, emptyText = "Empty")
        val full = cellHeight(host, labelLines = 2, showReason = true, verticalPadDp = 4)
        val shedLabel = cellHeight(host, labelLines = 1, showReason = false, verticalPadDp = 4)
        val shedPad = cellHeight(host, labelLines = 1, showReason = false, verticalPadDp = 2)

        // Full height: 12 cells with reasons, top-anchored.
        layout(host, view, full * 3)
        assertEquals(12, view.buttons.size)
        assertEquals(12, texts(view).count { it == "Often" })
        assertEquals(
            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            view.gravity,
        )
        assertNoClipping(view)

        // One pixel short of three full rows: reasons shed,
        // every row kept (the old one-cell fit clipped here).
        layout(host, view, full * 3 - 1)
        assertEquals(12, view.buttons.size)
        assertEquals(0, texts(view).count { it == "Often" })
        assertNoClipping(view)

        // Padding sheds before any row drops.
        layout(host, view, shedLabel * 3 - 1)
        assertEquals(12, view.buttons.size)
        assertNoClipping(view)

        // Below three shed rows: whole rows drop cleanly.
        layout(host, view, shedPad * 3 - 1)
        assertEquals(8, view.buttons.size)
        assertNoClipping(view)

        // One shed row minus a pixel: name drops, icons stay.
        layout(host, view, shedPad - 1)
        assertEquals(4, view.buttons.size)
        assertTrue(texts(view).isEmpty())
        assertNoClipping(view)

        // Ultra-short: icon scales down, still one whole row.
        val density = host.resources.displayMetrics.density
        layout(host, view, (20 * density).toInt())
        assertEquals(4, view.buttons.size)
        assertNoClipping(view)
    }

    @Test
    fun capacityIsGeometryNotBoundEntryCount() {
        val host = host()
        val view = widget(host)
        val reported = mutableListOf<Int>()
        view.onCapacityChanged = { reported += it }
        val shedPad = cellHeight(host, labelLines = 1, showReason = false, verticalPadDp = 2)

        // Four bound entries in a two-row height still report
        // the eight cells that fit, so Dynamic Frequent is
        // not trapped at the short eligible list.
        view.setEntries(entries(4), columns = 4, emptyText = "Empty")
        layout(host, view, shedPad * 2)
        assertEquals(8, view.measuredFittedCapacity)
        assertEquals(listOf(8), reported)

        view.setEntries(entries(12), columns = 4, emptyText = "Empty")
        layout(host, view, shedPad * 2)
        assertEquals(8, view.buttons.size)
        assertEquals(8, view.measuredFittedCapacity)

        layout(host, view, shedPad * 3)
        assertEquals(12, view.buttons.size)
        assertEquals(12, view.measuredFittedCapacity)
        assertEquals(listOf(8, 12), reported)
    }

    @Test
    fun emptyStateCentresAndRowsAnchorTop() {
        val host = host()
        val view = widget(host)
        view.setEntries(emptyList(), columns = 4, emptyText = "Empty")
        assertEquals(Gravity.CENTER, view.gravity)
        view.setEntries(entries(4), columns = 4, emptyText = "Empty")
        assertEquals(
            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            view.gravity,
        )
    }

    @Test
    fun doubleFontScaleKeepsWholeRows() {
        RuntimeEnvironment.setFontScale(2.0f)
        val host = host()
        assertEquals(2.0f, host.resources.configuration.fontScale)
        val view = widget(host)
        view.setEntries(entries(12), columns = 4, emptyText = "Empty")
        val shedPad = cellHeight(host, labelLines = 1, showReason = false, verticalPadDp = 2)

        layout(host, view, shedPad * 3)
        assertEquals(12, view.buttons.size)
        assertNoClipping(view)

        layout(host, view, shedPad * 2)
        assertEquals(8, view.buttons.size)
        assertNoClipping(view)
    }

    /**
     * NS-1 review blocker 1: in the icon-only regime (not
     * even one shed labelled row fits — the short-landscape
     * shape) the reported capacity is one row of columns,
     * never zero, and matches the cells shown. Below 16dp
     * the icon shrinks under the old floor instead of
     * clipping.
     */
    @Test
    fun iconOnlyCapacityIsColumnsAndBelow16dpDoesNotClip() {
        val host = host()
        val view = widget(host)
        val reported = mutableListOf<Int>()
        view.onCapacityChanged = { reported += it }
        view.setEntries(entries(12), columns = 4, emptyText = "Empty")
        val shedPad = cellHeight(
            host, labelLines = 1, showReason = false,
            verticalPadDp = 2,
        )
        val density = host.resources.displayMetrics.density

        // Shed height minus one pixel: name drops, one
        // icon-only row of 4, capacity 4 (not 0, not 1).
        layout(host, view, shedPad - 1)
        assertEquals(4, view.buttons.size)
        assertEquals(4, view.measuredFittedCapacity)
        assertTrue(texts(view).isEmpty())
        assertNoClipping(view)

        // Ultra-short, then below the old 16dp icon floor.
        for (heightDp in listOf(20, 16, 12, 8)) {
            layout(host, view, (heightDp * density).toInt())
            assertEquals(
                "height ${heightDp}dp buttons",
                4, view.buttons.size,
            )
            assertEquals(
                "height ${heightDp}dp capacity",
                4, view.measuredFittedCapacity,
            )
            assertTrue(texts(view).isEmpty())
            assertNoClipping(view)
            view.buttons.forEach { cell ->
                assertTrue(
                    "cell ${cell.height} > widget ${view.height} " +
                        "at ${heightDp}dp",
                    cell.height <= view.height,
                )
            }
        }
        assertEquals(listOf(4), reported)
    }

    /**
     * NS-1 review blocker 2, adjudicated: a geometry
     * capacity re-commit does not bypass the Frequent
     * hold. The capacity callback refreshes with
     * userInitiated = false, so a changed grid (here the
     * 12 -> 4 icon-only shrink) holds pending while Home
     * is visible and lands at the first-fill / off-screen
     * / idle / next-return boundary; the view truncates
     * to whole rows meanwhile, so nothing clips.
     */
    @Test
    fun geometryCapacityRecommitHoldsWhileVisible() {
        val displayed = mapOf(
            "frequent" to (0 until 12).map { "app$it" },
        )
        val fitted = mapOf(
            "frequent" to (0 until 4).map { "app$it" },
        )
        assertTrue(
            DikcizSurfaceCoordinator.frequentKeysChanged(
                displayed, fitted,
            ),
        )
        assertTrue(
            DikcizSurfaceCoordinator.frequentChangeMustHold(
                homeVisible = true,
                userInitiated = false,
                displayedFrequentEmpty = false,
                frequentChanged = true,
            ),
        )
        // First fill and off-screen still land immediately.
        assertFalse(
            DikcizSurfaceCoordinator.frequentChangeMustHold(
                homeVisible = true,
                userInitiated = false,
                displayedFrequentEmpty = true,
                frequentChanged = true,
            ),
        )
        assertFalse(
            DikcizSurfaceCoordinator.frequentChangeMustHold(
                homeVisible = false,
                userInitiated = false,
                displayedFrequentEmpty = false,
                frequentChanged = true,
            ),
        )
        // The callback itself must stay non-user-initiated:
        // flipping it to true would bypass the hold above
        // for every surface in the refresh, not just the
        // geometry-fitted Frequent grid.
        val activity = listOf(
            File(
                "src/dikciz/kotlin/org/fossify/home/dikciz/" +
                    "DikcizHomeActivity.kt",
            ),
            File(
                "app/src/dikciz/kotlin/org/fossify/home/" +
                    "dikciz/DikcizHomeActivity.kt",
            ),
        ).first { it.isFile }.readText()
        val callback = activity.substringAfter(
            "onCapacityChanged = { capacity ->",
        ).substringBefore("onWidgetLongPressed")
        assertTrue(callback.contains("refreshDock(userInitiated = false)"))
        assertFalse(callback.contains("userInitiated = true"))
    }
}
