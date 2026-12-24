package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2.3-T1 resize geometry: eight disjoint 48dp handle
 * targets on a 1x1 widget in all four corners and the
 * middle at 360, 412 and 480dp widths, toolbar placement,
 * and cell resize/fill math.
 */
class DikcizResizeGeometryTest {

    private val tuning = GestureTuning(holdTimeoutMs = 500)

    private fun assertFrameAndTargets(
        widget: DpRect,
        screen: DpRect,
        label: String,
    ) {
        val frame = DikcizResizeGeometry.frameRect(
            widget,
            screen,
            tuning,
        )
        assertTrue(
            "$label frame on screen: $frame in $screen",
            screen.containsRect(frame),
        )
        assertTrue(
            "$label frame at least 144 wide: $frame",
            frame.width >= 144f,
        )
        assertTrue(
            "$label frame at least 144 tall: $frame",
            frame.height >= 144f,
        )
        val targets = DikcizResizeGeometry.handleTargets(
            frame,
            tuning,
        )
        assertEquals("$label eight handles", 8, targets.size)
        for ((handle, target) in targets) {
            assertEquals(
                "$label $handle width",
                48f,
                target.width,
                0.001f,
            )
            assertEquals(
                "$label $handle height",
                48f,
                target.height,
                0.001f,
            )
            assertTrue(
                "$label $handle on screen: $target",
                screen.containsRect(target),
            )
            assertEquals(
                "$label $handle centre resolves to itself",
                handle,
                DikcizResizeGeometry.handleAt(
                    frame,
                    target.centerX,
                    target.centerY,
                    tuning,
                ),
            )
        }
        val rects = targets.values.toList()
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                assertFalse(
                    "$label targets $i/$j disjoint: " +
                        "${rects[i]} vs ${rects[j]}",
                    rects[i].overlapsInterior(rects[j]),
                )
            }
        }
        // The middle stays free for dragging.
        assertNull(
            "$label centre is not a handle",
            DikcizResizeGeometry.handleAt(
                frame,
                frame.centerX,
                frame.centerY,
                tuning,
            ),
        )
    }

    @Test
    fun oneByOneWidgetCornersAndMiddleAtPhoneWidths() {
        for (width in listOf(360f, 412f, 480f)) {
            val screen = DpRect(0f, 0f, width, 720f)
            val size = 80f
            val positions = mapOf(
                "top-left" to DpRect(0f, 0f, size, size),
                "top-right" to DpRect(
                    width - size,
                    0f,
                    width,
                    size,
                ),
                "bottom-left" to DpRect(
                    0f,
                    720f - size,
                    size,
                    720f,
                ),
                "bottom-right" to DpRect(
                    width - size,
                    720f - size,
                    width,
                    720f,
                ),
                "middle" to DpRect(
                    width / 2f - size / 2f,
                    320f,
                    width / 2f + size / 2f,
                    320f + size,
                ),
            )
            for ((name, widget) in positions) {
                assertFrameAndTargets(
                    widget,
                    screen,
                    "${width.toInt()}dp $name",
                )
            }
        }
    }

    @Test
    fun largeWidgetFrameIsTheWidgetRect() {
        val screen = DpRect(0f, 0f, 412f, 720f)
        val widget = DpRect(56f, 200f, 356f, 400f)
        assertEquals(
            widget,
            DikcizResizeGeometry.frameRect(widget, screen, tuning),
        )
        assertFrameAndTargets(widget, screen, "large")
    }

    @Test
    fun frameMovesNotShrinksAtEdges() {
        val screen = DpRect(0f, 0f, 360f, 720f)
        // 100dp widget flush with the right edge: frame is
        // 144 wide, shifted left to stay on screen.
        val widget = DpRect(260f, 100f, 360f, 200f)
        val frame = DikcizResizeGeometry.frameRect(
            widget,
            screen,
            tuning,
        )
        assertEquals(144f, frame.width, 0.001f)
        assertEquals(360f, frame.right, 0.001f)
        assertEquals(216f, frame.left, 0.001f)
    }

    @Test
    fun tinyScreenStaysOnScreenAndDisjoint() {
        // Below 144dp both promises cannot hold; on-screen
        // and disjoint win over full-size targets.
        val screen = DpRect(0f, 0f, 120f, 200f)
        val widget = DpRect(20f, 20f, 100f, 100f)
        val frame = DikcizResizeGeometry.frameRect(
            widget,
            screen,
            tuning,
        )
        assertTrue(screen.containsRect(frame))
        val rects = DikcizResizeGeometry
            .handleTargets(frame, tuning).values.toList()
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                assertFalse(rects[i].overlapsInterior(rects[j]))
            }
        }
    }

    @Test
    fun toolbarAboveBelowOrMiddleNeverCoversHandle() {
        val screen = DpRect(0f, 0f, 412f, 720f)
        fun assertToolbarClear(frame: DpRect, label: String) {
            val toolbar = DikcizResizeGeometry.toolbarRect(
                frame,
                screen,
                toolbarWidthDp = 240f,
                toolbarHeightDp = 48f,
                tuning = tuning,
            )
            assertTrue(
                "$label toolbar on screen: $toolbar",
                screen.containsRect(toolbar),
            )
            val targets = DikcizResizeGeometry.handleTargets(
                frame,
                tuning,
            )
            for ((handle, target) in targets) {
                assertFalse(
                    "$label toolbar covers $handle",
                    toolbar.overlapsInterior(target),
                )
            }
        }
        // Room above: toolbar sits above the frame.
        val middle = DpRect(106f, 300f, 306f, 500f)
        val above = DikcizResizeGeometry.toolbarRect(
            middle,
            screen,
            240f,
            48f,
            tuning,
        )
        assertEquals(middle.top, above.bottom, 0.001f)
        assertToolbarClear(middle, "middle")
        // Flush with the top: below instead.
        val top = DpRect(106f, 0f, 306f, 200f)
        val below = DikcizResizeGeometry.toolbarRect(
            top,
            screen,
            240f,
            48f,
            tuning,
        )
        assertEquals(top.bottom, below.top, 0.001f)
        assertToolbarClear(top, "top")
        // Frame fills the height: free middle band.
        val full = DpRect(56f, 0f, 356f, 720f)
        assertToolbarClear(full, "full-height")
    }

    @Test
    fun resizedCellMovesOnlyGrabbedEdges() {
        val grid = DikcizNativeGrid(
            columns = 8,
            rows = 6,
            gapDP = 8,
            outerPaddingDP = 12,
        )
        val initial = DikcizGridRectangle(2, 2, 2, 2)
        assertEquals(
            DikcizGridRectangle(2, 2, 3, 2),
            DikcizResizeGeometry.resizedCell(
                initial,
                WidgetResizeHandle.Right,
                deltaColumns = 1,
                deltaRows = 5,
                grid = grid,
            ),
        )
        assertEquals(
            DikcizGridRectangle(1, 1, 3, 3),
            DikcizResizeGeometry.resizedCell(
                initial,
                WidgetResizeHandle.TopLeft,
                deltaColumns = -1,
                deltaRows = -1,
                grid = grid,
            ),
        )
        // Span never below one cell; fixed edge stays fixed.
        assertEquals(
            DikcizGridRectangle(3, 2, 1, 2),
            DikcizResizeGeometry.resizedCell(
                initial,
                WidgetResizeHandle.Left,
                deltaColumns = 5,
                deltaRows = 0,
                grid = grid,
            ),
        )
        assertEquals(
            DikcizGridRectangle(2, 2, 1, 2),
            DikcizResizeGeometry.resizedCell(
                initial,
                WidgetResizeHandle.Right,
                deltaColumns = -5,
                deltaRows = 0,
                grid = grid,
            ),
        )
        // Clamped inside the grid.
        assertEquals(
            DikcizGridRectangle(2, 2, 6, 4),
            DikcizResizeGeometry.resizedCell(
                initial,
                WidgetResizeHandle.BottomRight,
                deltaColumns = 99,
                deltaRows = 99,
                grid = grid,
            ),
        )
        assertEquals(
            DikcizGridRectangle(0, 0, 4, 4),
            DikcizResizeGeometry.resizedCell(
                initial,
                WidgetResizeHandle.TopLeft,
                deltaColumns = -99,
                deltaRows = -99,
                grid = grid,
            ),
        )
    }

    @Test
    fun filledCellSpansWholeExtent() {
        val grid = DikcizNativeGrid(
            columns = 8,
            rows = 6,
            gapDP = 8,
            outerPaddingDP = 12,
        )
        val current = DikcizGridRectangle(2, 3, 2, 2)
        assertEquals(
            DikcizGridRectangle(0, 3, 8, 2),
            DikcizResizeGeometry.filledCell(
                current,
                DikcizResizeFillAxis.Width,
                grid,
            ),
        )
        assertEquals(
            DikcizGridRectangle(2, 0, 2, 6),
            DikcizResizeGeometry.filledCell(
                current,
                DikcizResizeFillAxis.Height,
                grid,
            ),
        )
    }
}
