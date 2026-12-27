package org.fossify.home.dikciz

import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.drawer.DrawerLetterBar
import org.fossify.home.dikciz.home.PageOverviewCallbacks
import org.fossify.home.dikciz.home.PageOverviewView
import org.fossify.home.dikciz.ui.A11yRoute
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiState
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowEnvironment

/**
 * PL-10.7 repair round 2 tests for R4 S2-1..S2-5:
 * - S2-1: RTL pixel-positioned FrameLayouts honor physical Gravity.LEFT
 * - S2-2: UiRowTrailing.Switch exposes Switch role, checkable/checked, and stateDescription
 * - S2-3: Read-only UiRow and UiState do not double-announce
 * - S2-4: Agent Card non-touch click still refuses and explains refusal
 * - S2-5: DrawerLetterBar and UiSheet drag handle are not dead TalkBack/keyboard stops
 */
@RunWith(RobolectricTestRunner::class)
class Pl10Repair2Test : UiStageTest() {

    @Before
    fun setupExternalDir() {
        ShadowEnvironment.addExternalDir("shared")
    }

    @After
    fun tearDown() {
        UiHomeScenes.reset()
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

    private fun collectAll(view: View): List<View> = buildList {
        add(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                addAll(collectAll(view.getChildAt(index)))
            }
        }
    }

    @Test
    fun s21RtlPageOverviewSeparatesAddSlotsAndHomeCard() {
        val config = HomeConfiguration(
            version = 1,
            limits = DikcizLimits(
                maxConfigBytes = 1_048_576,
                maxComponentCharacters = 512,
                maxHtmlWidgetDocumentBytes = 196_608,
                maxHtmlWidgetsPerPage = 8,
                maxIdentifierCharacters = 80,
                maxPages = 16,
                maxTextCharacters = 65_536,
                maxTitleCharacters = 120,
                maxWidgetsPerPage = 128,
            ),
            logging = DikcizLoggingConfiguration(
                DikcizLogLevel.Info,
                DikcizLoggingConfiguration.DEFAULT_RETENTION_DAYS,
                DikcizLoggingConfiguration.DEFAULT_MAXIMUM_TOTAL_BYTES,
            ),
            rootNamespaces = JSONObject(),
            launcherNamespaces = JSONObject(),
            homePageID = "home",
            selectedPageID = "home",
            pages = listOf(
                HomePage(
                    id = "home",
                    title = "Home",
                    position = PagePosition(0, 0),
                    locked = false,
                    widgets = emptyList(),
                ),
            ),
        )
        val callbacks = object : PageOverviewCallbacks {
            override fun onGoToPage(page: HomePage) = Unit
            override fun onAddPageAt(column: Int, row: Int) = Unit
            override fun onAddCapReached(maxPages: Int) = Unit
            override fun onSwapPages(sourcePage: HomePage, targetPage: HomePage) = Unit
            override fun onMovePageToSlot(sourcePage: HomePage, column: Int, row: Int) = Unit
            override fun onMovePageDirection(page: HomePage, direction: PageMoveDirection) = Unit
            override fun onRenamePage(page: HomePage) = Unit
            override fun onSetHomePage(page: HomePage) = Unit
            override fun onToggleLock(page: HomePage) = Unit
            override fun onDeletePage(page: HomePage) = Unit
            override fun onMoreActions(page: HomePage) = Unit
        }
        val overview = PageOverviewView(
            context = context,
            configuration = config,
            callbacks = callbacks,
        ).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        attach(overview, 412, 700)
        val canvas = collectAll(overview)
            .filterIsInstance<FrameLayout>()
            .first { it.childCount >= 5 }
        val sameRowChildren = (0 until canvas.childCount)
            .map(canvas::getChildAt)
            .filter { child ->
                val lp = child.layoutParams as FrameLayout.LayoutParams
                assertEquals(
                    "RTL map item uses Gravity.LEFT",
                    Gravity.LEFT,
                    lp.gravity and Gravity.HORIZONTAL_GRAVITY_MASK,
                )
                true
            }
            .groupBy { it.top }
            .values
            .first { it.size == 3 }
            .sortedBy { it.left }
        assertTrue(
            "left '+' slot does not overlap Home card (${sameRowChildren[0].right} <= ${sameRowChildren[1].left})",
            sameRowChildren[0].right <= sameRowChildren[1].left,
        )
        assertTrue(
            "Home card does not overlap right '+' slot (${sameRowChildren[1].right} <= ${sameRowChildren[2].left})",
            sameRowChildren[1].right <= sameRowChildren[2].left,
        )
    }

    @Test
    fun s21RtlMenuPlacementHonorsPhysicalLeftMargin() {
        val host = UiOverlayHost(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        attach(host, 412, 800)
        val menu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { text = "Action" })
        }
        val anchor = Rect(16, 120, 88, 192)
        host.showMenu(menu, anchor = anchor, name = "Menu")
        attach(host, 412, 800)
        val params = menu.layoutParams as FrameLayout.LayoutParams
        assertEquals(Gravity.LEFT, params.gravity and Gravity.HORIZONTAL_GRAVITY_MASK)
        assertTrue(
            "RTL menu stays near left anchor (left=${menu.left}, hostWidth=${host.width})",
            menu.left < host.width / 3,
        )
    }

    @Test
    fun s21RtlResizeFrameOverlayUsesPhysicalLeftGravity() {
        val overlay = ResizeFrameOverlayView(
            context = context,
            widgetTitle = "Frequent",
            constraints = WidgetResizeConstraints(
                minColumnSpan = 1,
                minRowSpan = 1,
                maxColumnSpan = 4,
                maxRowSpan = 4,
            ),
            tuning = GestureTuning(holdTimeoutMs = 500L),
            onFillWidth = {},
            onFillHeight = {},
        ).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            attachActionBar(LinearLayout(context).apply {
                addView(TextView(context).apply { text = "Done" })
            })
        }
        overlay.updateLayout(
            widgetRectDp = DpRect(20f, 100f, 220f, 260f),
            screenRectDp = DpRect(0f, 0f, 412f, 800f),
            cell = DikcizGridRectangle(0, 1, 2, 2),
        )
        attach(overlay, 412, 800)
        val positioned = (0 until overlay.childCount)
            .map(overlay::getChildAt)
            .filter { it.visibility == View.VISIBLE }
        assertTrue(positioned.isNotEmpty())
        positioned.forEach { child ->
            val lp = child.layoutParams as FrameLayout.LayoutParams
            assertEquals(
                "RTL resize overlay child ${child.javaClass.simpleName} uses Gravity.LEFT",
                Gravity.LEFT,
                lp.gravity and Gravity.HORIZONTAL_GRAVITY_MASK,
            )
            assertEquals(lp.leftMargin, child.left)
        }
    }

    @Test
    fun s22SwitchRowExposesSwitchRoleCheckableAndStateWithoutDuplicateWords() {
        var toggledTo: Boolean? = null
        val row = UiRow(context).configure(
            title = "Reduce motion",
            subtitle = "Fade instead of moving or growing",
            trailing = UiRowTrailing.Switch,
            switchChecked = false,
            onSwitchChanged = { toggledTo = it },
        )
        attach(row, 412, 120)

        fun nodeOf(view: View): AccessibilityNodeInfo =
            AccessibilityNodeInfo.obtain().also(view::onInitializeAccessibilityNodeInfo)

        val offNode = nodeOf(row)
        assertEquals(Switch::class.java.name, offNode.className?.toString())
        assertTrue(offNode.isCheckable)
        assertFalse(offNode.isChecked)
        assertEquals(
            context.getString(R.string.dikciz_spoken_off),
            AccessibilityNodeInfoCompat.wrap(offNode).stateDescription?.toString(),
        )
        assertEquals(
            "Reduce motion, Fade instead of moving or growing",
            row.contentDescription?.toString(),
        )
        val offStops = A11yRoute.stops(row)
        assertEquals(1, offStops.size)
        assertEquals("Switch", offStops.single().role)
        assertTrue("unchecked" in offStops.single().states)
        assertTrue(context.getString(R.string.dikciz_spoken_off) in offStops.single().states)

        assertTrue(row.performClick())
        assertEquals(true, toggledTo)
        val onNode = nodeOf(row)
        assertTrue(onNode.isCheckable)
        assertTrue(onNode.isChecked)
        assertEquals(
            context.getString(R.string.dikciz_spoken_on),
            AccessibilityNodeInfoCompat.wrap(onNode).stateDescription?.toString(),
        )
        assertEquals(
            "Reduce motion, Fade instead of moving or growing",
            row.contentDescription?.toString(),
        )
    }

    @Test
    fun s23ReadOnlyUiRowAndUiStateDoNotDoubleAnnounce() {
        val readOnlyRow = UiRow(context).configure(
            title = "Version",
            subtitle = "0.115.0 (dikciz)",
            trailing = UiRowTrailing.Nothing,
            readOnly = true,
        )
        attach(readOnlyRow, 412, 120)
        assertFalse(readOnlyRow.isClickable)
        assertFalse(readOnlyRow.isFocusable)
        assertTrue(ViewCompat.isScreenReaderFocusable(readOnlyRow))
        val rowStops = A11yRoute.stops(readOnlyRow)
        assertEquals(1, rowStops.size)
        assertEquals("Version, 0.115.0 (dikciz)", rowStops.single().name)
        assertFalse(rowStops.single().touchable)

        val postHocReadOnly = UiRow(context).configure(
            title = "Status",
            subtitle = "Ready",
            trailing = UiRowTrailing.Nothing,
        ).apply { isClickable = false }
        attach(postHocReadOnly, 412, 120)
        assertEquals(1, A11yRoute.stops(postHocReadOnly).size)

        val emptyState = UiState(context).configure(icon = null, sentence = "No app matches 'zzzz'")
        attach(emptyState, 412, 200)
        val stateStops = A11yRoute.stops(emptyState)
        assertEquals(1, stateStops.size)
        assertEquals("TextView", stateStops.single().role)
        assertEquals("No app matches 'zzzz'", stateStops.single().name)
    }

    @Test
    fun s24AgentCardNonTouchClickRefusesActionAndShowsMessage() {
        var cardId = ""
        var expectedMessage = ""
        var cardsAfterCount = -1
        var overlayTexts: List<String> = emptyList()
        UiHomeScenes.build(
            context,
            UiHomeScene(
                after = { activity ->
                    val post = DikcizAgentCards.execute(
                        activity,
                        DikcizAgentCards.TYPE_POST,
                        JSONObject()
                            .put("kind", "approval")
                            // Urgent shows during default quiet
                            // hours (23:00-07:00); a normal card
                            // made this test fail by wall clock.
                            .put("priority", "urgent")
                            .put("title", "Approve test action")
                            .put("body", "Invented card body")
                            .put(
                                "actions",
                                JSONArray()
                                    .put(
                                        JSONObject()
                                            .put("actionId", "approve")
                                            .put("kind", "approve")
                                            .put("label", "Approve"),
                                    )
                                    .put(
                                        JSONObject()
                                            .put("actionId", "decline")
                                            .put("kind", "decline")
                                            .put("label", "Decline"),
                                    ),
                            ),
                        DikcizActor.ownerUi("test"),
                    )
                    cardId = post.getString("cardId")
                    assertTrue(cardId.isNotBlank())
                    idle()
                    val button = checkNotNull(
                        activity.automationViews["launcher:agentCard:$cardId:action:approve"],
                    )
                    assertTrue(button.performClick())
                    idle()
                    cardsAfterCount = DikcizAgentCards.visibleCards(activity).first.size
                    expectedMessage = activity.getString(R.string.dikciz_real_touch_required)
                    overlayTexts = collectAll(activity.findViewById(R.id.dikciz_home_root))
                        .filterIsInstance<TextView>()
                        .filter { it.visibility == View.VISIBLE }
                        .map { it.text.toString() }
                },
            ),
        )
        assertEquals("non-touch click must not execute card action", 1, cardsAfterCount)
        assertTrue(
            "expected refusal message in overlay, saw: $overlayTexts",
            expectedMessage in overlayTexts,
        )
    }

    @Test
    fun s25DrawerLetterBarAndSheetHandleAreExcludedFromTalkBackAndKeyboard() {
        val selected = mutableListOf<String>()
        val bar = DrawerLetterBar(context).apply {
            setLetters(listOf("A", "B", "C", "D"))
            onLetterSelected = { letter, _ -> selected += letter }
        }
        attach(bar, 48, 400)
        assertFalse(bar.isClickable)
        assertFalse(bar.isFocusable)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, bar.importantForAccessibility)
        assertTrue(A11yRoute.stops(bar).isEmpty())

        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 24f, 10f, 0)
        val up = MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_UP, 24f, 10f, 0)
        try {
            assertTrue(bar.onTouchEvent(down))
            assertTrue(bar.onTouchEvent(up))
        } finally {
            down.recycle()
            up.recycle()
        }
        assertEquals(listOf("A"), selected)

        val host = UiOverlayHost(context)
        attach(host, 412, 800)
        UiSheet.show(
            host = host,
            title = "Choose a page",
            content = TextView(context).apply { text = "Body" },
        )
        attach(host, 412, 800)
        val stops = A11yRoute.stops(host)
        assertNotNull(stops.firstOrNull { it.name == "Choose a page" })
        assertTrue(stops.none { it.name.contains("Drag down to close", ignoreCase = true) })
    }
}
