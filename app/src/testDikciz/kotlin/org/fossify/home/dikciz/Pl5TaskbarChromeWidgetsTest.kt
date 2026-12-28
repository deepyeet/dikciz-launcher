package org.fossify.home.dikciz

import android.app.Activity
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import java.io.File
import org.fossify.home.R
import org.fossify.home.dikciz.home.ShortcutRowLayout
import org.fossify.home.dikciz.home.TaskbarGeometry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** PL-5.5, PL-5.6, PL-5.7, and PL-5.9 unit tests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class Pl5TaskbarChromeWidgetsTest {

    @Before
    fun resetFontScale() {
        // LauncherDesignTokens.fontScale is a global the
        // home activity sets from configuration; a prior
        // font-2.0 picture test must not drop reason lines
        // here (D29-6 method renames exposed the leak).
        LauncherDesignTokens.fontScale = 1f
    }

    // --- 5.5 Taskbar ---

    @Test
    fun taskbarWholeIconsAcrossWidths320To448NoHalfIcon() {
        assertEquals(6, TaskbarGeometry.fitCount(320))
        assertEquals(7, TaskbarGeometry.fitCount(360))
        assertEquals(8, TaskbarGeometry.fitCount(412))
        assertEquals(9, TaskbarGeometry.fitCount(448))
        for (widthDp in 320..448 step 4) {
            val fits = TaskbarGeometry.fitCount(widthDp)
            assertTrue("at $widthDp fits=$fits must fit whole 48dp cells",
                fits * TaskbarGeometry.CELL_DP + TaskbarGeometry.BAR_TOTAL_HORIZONTAL_PADDING_DP <= widthDp)
            assertTrue("at $widthDp next icon would overflow",
                (fits + 1) * TaskbarGeometry.CELL_DP + TaskbarGeometry.BAR_TOTAL_HORIZONTAL_PADDING_DP > widthDp)
        }
        // Rotation stability: narrow side drives count.
        assertEquals(
            TaskbarGeometry.narrowSideDp(360, 800),
            TaskbarGeometry.narrowSideDp(800, 360),
        )
        assertEquals(7, TaskbarGeometry.effectiveSlotCount(360, DikcizChromeConfiguration.DEFAULT_DOCK_COUNT))
        assertFalse(TaskbarGeometry.shouldScroll(360, DikcizChromeConfiguration.DEFAULT_DOCK_COUNT))
        assertTrue(TaskbarGeometry.shouldScroll(360, 12))
        assertEquals(12, TaskbarGeometry.effectiveSlotCount(360, 12))
        // Snap scroll stops at whole icons.
        assertEquals(96, TaskbarGeometry.snapScrollX(80, cellWidthPx = 96, maxScrollX = 384))
        assertEquals(0, TaskbarGeometry.snapScrollX(40, cellWidthPx = 96, maxScrollX = 384))
        assertEquals(40, TaskbarGeometry.iconDp(64, showReason = false, fontScale = 1f))
    }

    @Test
    fun taskbarEmptyReservedNewUserHintFingerHoldDiffAndReasonsOff() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val dock = DikcizDockView(activity).apply {
            reserveEmptyPlace = true
            showNewUserEmptyHint = true
        }
        activity.setContentView(dock)
        dock.setEntries(emptyList())
        assertEquals(View.VISIBLE, dock.visibility)
        assertNotNull(findTextView(dock, activity.getString(R.string.dikciz_taskbar_empty_new_user)))

        val reason = DikcizDockReason(WhyReason.FREQUENT, null, null, usageAccess = true)
        fun entry(key: String, label: String, placeholder: Boolean = false) = DikcizDockView.Entry(
            key = key,
            label = label,
            icon = null,
            semanticID = "launcher:dock:$key",
            onSelected = {},
            onLongPressed = {},
            reason = reason,
            placeholder = placeholder,
        )

        val first = listOf(entry("a", "Alpha"), entry("empty", "", placeholder = true), entry("b", "Beta"))
        dock.setEntries(first)
        assertEquals(3, dock.buttons.size)
        assertFalse(dock.buttons[1].isClickable)
        val alphaView = dock.buttons[0]
        assertTrue(alphaView.contentDescription.toString().contains("Alpha"))
        assertTrue(alphaView.contentDescription.toString().length > "Alpha".length)

        // Finger on bar freezes updates until release.
        val down = MotionEvent.obtain(1_000, 1_000, MotionEvent.ACTION_DOWN, 20f, 20f, 0)
        dock.onInterceptTouchEvent(down)
        down.recycle()
        assertTrue(dock.isFingerOnBar)
        val second = listOf(entry("a", "Alpha"), entry("c", "Gamma"))
        dock.setEntries(second)
        assertEquals(3, dock.entries.size)

        val up = MotionEvent.obtain(1_000, 1_040, MotionEvent.ACTION_UP, 20f, 20f, 0)
        dock.onTouchEvent(up)
        up.recycle()
        assertFalse(dock.isFingerOnBar)
        assertEquals(2, dock.entries.size)
        // Incremental diff reuses unchanged Alpha cell view.
        assertSame(alphaView, dock.buttons[0])

        // Reasons off removes reason from both sight and TalkBack speech.
        dock.showReasons = false
        assertEquals("Alpha", dock.buttons[0].contentDescription.toString())
    }

    // --- 5.6 Shortcut row ---

    @Test
    fun shortcutRow48dpTouchToggleStateAndOverflowMore() {
        val entries = List(10) { i ->
            DikcizLauncherControlView.Entry(
                label = "Tool $i",
                icon = null,
                semanticID = "tool:$i",
                toggleOn = when (i) {
                    0 -> true
                    1 -> false
                    else -> null
                },
                displayLabel = "Tool $i",
                onSelected = {},
            )
        }
        val partition = ShortcutRowLayout.partition(entries, availableWidthDp = 240)
        assertTrue(partition.hasMore)
        assertEquals(4, partition.visible.size)
        assertEquals(6, partition.overflow.size)

        val context = RuntimeEnvironment.getApplication()
        val row = DikcizLauncherControlView(context)
        var overflowTapped: List<DikcizLauncherControlView.Entry>? = null
        row.onOverflowClicked = { hidden, _ -> overflowTapped = hidden }
        row.setEntries(entries)
        val density = context.resources.displayMetrics.density
        row.measure(
            View.MeasureSpec.makeMeasureSpec((240 * density).toInt(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec((96 * density).toInt(), View.MeasureSpec.AT_MOST),
        )
        assertEquals(5, row.buttons.size)
        assertEquals(4, row.visibleEntries.size)
        assertEquals(6, row.overflowEntries.size)
        assertEquals("On", ViewCompat.getStateDescription(row.buttons[0]).toString())
        assertEquals("Off", ViewCompat.getStateDescription(row.buttons[1]).toString())
        row.buttons.last().performClick()
        assertEquals(6, overflowTapped?.size)
    }

    // --- 5.7 Frequent / suggestions / categories ---

    @Test
    fun cellCountFollowsSizeAndFontScaleAndLabelsNeverOverlap() {
        val tokens = LauncherDesignTokens.metrics(LauncherSurface.FrequentWidget)
        val capNormal = DikcizAppCellGeometry.fittingCapacity(
            widthPx = 800,
            heightPx = 560,
            columns = 4,
            tokens = tokens,
            fontScale = 1.0f,
            density = 2f,
            showLabels = true,
            showMetadata = true,
            labelLines = 2,
        )
        val capLargeFont = DikcizAppCellGeometry.fittingCapacity(
            widthPx = 800,
            heightPx = 560,
            columns = 4,
            tokens = tokens,
            fontScale = 2.0f,
            density = 2f,
            showLabels = true,
            showMetadata = true,
            labelLines = 2,
        )
        assertTrue("2x font ($capLargeFont) must fit fewer or equal cells than 1x ($capNormal)",
            capLargeFont <= capNormal)
        // 0.108 overlap invariant across font scales.
        for (scale in listOf(1.0f, 1.3f, 1.5f, 2.0f)) {
            val g = DikcizAppCellGeometry.compute(
                tokens = tokens,
                fontScale = scale,
                density = 2f,
                columns = 4,
                widthPx = 800,
                showLabels = true,
                showMetadata = true,
                labelLines = 2,
            )
            for (r in 0..2) {
                for (c in 0..3) {
                    val icon = g.iconRect(r, c)
                    val label = g.labelRect(r, c)
                    assertFalse("icon overlaps label at scale $scale", icon.intersects(label))
                }
            }
        }
        // Reasons off hides reason in both sight and TalkBack speech for strip & widget.
        val context = RuntimeEnvironment.getApplication()
        val strip = DikcizSuggestionStripView(context).apply { showWhyLabels = false }
        strip.setEntries(
            listOf(
                DikcizSuggestionStripView.Entry(
                    key = "a",
                    label = "Notes",
                    why = "Often used",
                    icon = null,
                    semanticID = "s0",
                    onSelected = {},
                    onLongPressed = {},
                ),
            ),
        )
        assertEquals("Notes", strip.buttons.single().contentDescription.toString())
    }

    /** E6 A4: a low Frequent drops the reason first; it cuts no line. */
    @Test
    fun shortFrequentDropsTheReasonBeforeTheName() {
        // Attached, as on Home: a detached view would hold its re-render back.
        val host = Robolectric.buildActivity(Activity::class.java).create().visible().get()
        val view = DikcizSuggestionsWidgetView(host).apply {
            gridLayout = true
            setEntries(
                listOf(
                    DikcizSuggestionStripView.Entry(
                        key = "a",
                        label = "Notes",
                        why = "Often",
                        icon = null,
                        semanticID = "s0",
                        onSelected = {},
                        onLongPressed = {},
                    ),
                ),
                columns = 4,
                emptyText = "Empty",
            )
        }

        val frame = FrameLayout(host)
        frame.addView(view, FrameLayout.LayoutParams(0, 0))
        host.setContentView(frame)

        // The window lays it out, at the size its grid cell would have.
        fun textsAtHeight(heightDp: Int): List<String> {
            val density = view.resources.displayMetrics.density
            view.layoutParams = FrameLayout.LayoutParams(
                (400 * density).toInt(),
                (heightDp * density).toInt(),
            )
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals((heightDp * density).toInt(), view.height)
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

        assertEquals(listOf("Notes", "Often"), textsAtHeight(140))
        assertEquals(listOf("Notes"), textsAtHeight(90))
        assertEquals(listOf("Notes", "Often"), textsAtHeight(140))
    }

    // --- 5.9 Bundled HTML widgets ---

    @Test
    fun bundledWidgetsUseKitVarsFontScaleAndReducedMotionUserUntouched() {
        val library = File("src/dikciz/assets/widget-library")
            .takeIf { it.isDirectory }
            ?: File("app/src/dikciz/assets/widget-library")
        val packages = library.listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith("_") }
        assertTrue(packages.isNotEmpty())
        for (pkg in packages) {
            val css = File(pkg, "style.css").readText()
            assertTrue("${pkg.name} uses --fr-* kit colour vars", css.contains("--fr-"))
            assertTrue("${pkg.name} scales with --fr-font-scale", css.contains("--fr-font-scale"))
            assertTrue("${pkg.name} honors prefers-reduced-motion", css.contains("prefers-reduced-motion"))
        }
        val widget = HtmlHomeWidget(
            id = "w1",
            title = "Widget",
            html = "<div class='card'>Hi</div>",
            css = ".card{color:var(--fr-on-surface)}",
            enabled = true,
            cell = DikcizGridRectangle(0, 0, 4, 2),
        )
        val bundledDoc = DikcizHtmlWidgetDocument.create(
            widget = widget,
            widgetContext = JSONObject(),
            fontScale = 2.0f,
            reducedMotion = true,
            bundledWidget = true,
        )
        assertTrue(bundledDoc.contains("--fr-font-scale:1.5;"))
        assertTrue(bundledDoc.contains("scroll-behavior:auto!important"))

        val userDoc = DikcizHtmlWidgetDocument.create(
            widget = widget,
            widgetContext = JSONObject(),
            fontScale = 2.0f,
            reducedMotion = true,
            bundledWidget = false,
        )
        assertFalse("user widget stays untouched", userDoc.contains("--fr-font-scale:"))
    }

    private fun findTextView(root: View, text: String): TextView? {
        if (root is TextView && root.text.toString() == text) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findTextView(root.getChildAt(i), text)?.let { return it }
            }
        }
        return null
    }
}
