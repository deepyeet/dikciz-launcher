package org.fossify.home.dikciz

import android.content.ComponentName
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.Switch
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.A11yRoute
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiState
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.widgets.beginWidgetPickerDrag
import org.fossify.home.dikciz.widgets.cancelWidgetPickerDrag
import org.fossify.home.dikciz.widgets.updateWidgetPickerDrag
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowEnvironment

/**
 * PL-10.7 repair round 3 tests for delta findings N1 and N2:
 * - N1: semantic + compact snapshots expose checked on UiRowTrailing.Switch (on & off)
 *   without re-adding ", on/off" to TalkBack contentDescription; empty-state UiState
 *   learned-* IDs return their empty sentence while keeping single-stop TalkBack.
 * - N2: RTL dragged previews (external drag, HTML widget still picture, cross-page overlay
 *   lift, widget picker ghost) use Gravity.TOP or Gravity.LEFT and draw at physical x on screen.
 */
@RunWith(RobolectricTestRunner::class)
class Pl10Repair3Test : UiStageTest() {

    @Before
    fun setupExternalDir() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizOperationsActivity.current()?.finish()
        DikcizDeviceAccessActivity.current()?.finish()
    }

    @After
    fun tearDown() {
        UiHomeScenes.reset()
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))

    private fun DikcizHomeActivity.layOutRoot(width: Int = 824, height: Int = 1830): FrameLayout {
        val root = findViewById<FrameLayout>(R.id.dikciz_home_root)
        repeat(2) {
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, width, height)
            idle()
        }
        return root
    }

    private fun findSnapshotNode(snapshot: JSONObject, semanticId: String): JSONObject {
        val nodes = snapshot.getJSONArray("nodes")
        for (i in 0 until nodes.length()) {
            val node = nodes.getJSONObject(i)
            if (node.optString("semanticId") == semanticId) return node
        }
        error("Semantic ID not found in snapshot: $semanticId")
    }

    private fun findCompactElement(compact: JSONObject, semanticId: String): JSONObject {
        val elements = compact.getJSONArray("elements")
        for (i in 0 until elements.length()) {
            val element = elements.getJSONObject(i)
            if (element.optString("semanticId") == semanticId) return element
        }
        error("Semantic ID not found in compact snapshot: $semanticId")
    }

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).map { getString(it) }

    @Test
    fun n1KitSwitchReportsCheckedInSemanticAndCompactSnapshotsWithoutChangingTalkBack() {
        var reduceOffNode: JSONObject? = null
        var hapticsOnNode: JSONObject? = null
        var appearanceValueNode: JSONObject? = null
        var reduceAfterToggleNode: JSONObject? = null
        var compactBefore: JSONObject? = null
        var compactAfter: JSONObject? = null
        var talkBackClassName: String? = null
        var talkBackCheckable = false
        var talkBackChecked = false
        var talkBackStateDescription: String? = null
        var spokenOn = ""
        var spokenOff = ""

        UiHomeScenes.build(
            context,
            UiHomeScene(
                after = { activity ->
                    spokenOn = activity.getString(R.string.dikciz_spoken_on)
                    spokenOff = activity.getString(R.string.dikciz_spoken_off)
                    activity.openSettingsHost(SettingsScreenId.APPEARANCE)
                    activity.layOutRoot()

                    val before = activity.automationSnapshot()
                    reduceOffNode = findSnapshotNode(before, "settings:item:reduce-motion")
                    hapticsOnNode = findSnapshotNode(before, "settings:item:haptics")
                    appearanceValueNode = findSnapshotNode(before, "settings:item:appearance-mode")
                    compactBefore = DikcizCompactSnapshot.render(
                        app = activity.packageName,
                        window = "settings",
                        nodes = DikcizCompactSnapshot.semanticNodes(before),
                        sourceComplete = true,
                    )

                    val reduceRow = checkNotNull(
                        activity.automationViews["settings:item:reduce-motion"] as? UiRow,
                    )
                    assertTrue(reduceRow.performClick())
                    idle()
                    val directToggled = activity.describeAutomationView("settings:item:reduce-motion", reduceRow)
                    assertFalse(directToggled.isNull("checked"))
                    assertTrue(directToggled.getBoolean("checked"))

                    activity.openSettingsHost(SettingsScreenId.APPEARANCE)
                    activity.layOutRoot()
                    val after = activity.automationSnapshot()
                    reduceAfterToggleNode = findSnapshotNode(after, "settings:item:reduce-motion")
                    compactAfter = DikcizCompactSnapshot.render(
                        app = activity.packageName,
                        window = "settings",
                        nodes = DikcizCompactSnapshot.semanticNodes(after),
                        sourceComplete = true,
                    )

                    val toggledRow = checkNotNull(
                        activity.automationViews["settings:item:reduce-motion"] as? UiRow,
                    )
                    val info = AccessibilityNodeInfo.obtain()
                    toggledRow.onInitializeAccessibilityNodeInfo(info)
                    talkBackClassName = info.className?.toString()
                    talkBackCheckable = info.isCheckable
                    talkBackChecked = info.isChecked
                    talkBackStateDescription =
                        AccessibilityNodeInfoCompat.wrap(info).stateDescription?.toString()
                },
            ),
        )

        val offNode = checkNotNull(reduceOffNode)
        assertFalse("off switch must not have null checked", offNode.isNull("checked"))
        assertFalse("off switch checked=false", offNode.getBoolean("checked"))
        assertFalse(
            "TalkBack description must not re-add ', off' suffix",
            offNode.optString("contentDescription").endsWith(", $spokenOff"),
        )

        val onNode = checkNotNull(hapticsOnNode)
        assertFalse("on switch must not have null checked", onNode.isNull("checked"))
        assertTrue("on switch checked=true", onNode.getBoolean("checked"))
        assertFalse(
            "TalkBack description must not re-add ', on' suffix",
            onNode.optString("contentDescription").endsWith(", $spokenOn"),
        )

        val valueNode = checkNotNull(appearanceValueNode)
        assertTrue("non-switch UiRow keeps checked=null", valueNode.isNull("checked"))

        val toggledNode = checkNotNull(reduceAfterToggleNode)
        assertFalse(toggledNode.isNull("checked"))
        assertTrue("toggled switch reports checked=true", toggledNode.getBoolean("checked"))
        assertFalse(toggledNode.optString("contentDescription").endsWith(", $spokenOn"))

        val compactOff = findCompactElement(checkNotNull(compactBefore), "settings:item:reduce-motion")
        assertTrue("unchecked" in compactOff.getJSONArray("state").toStringList())
        val compactOn = findCompactElement(checkNotNull(compactBefore), "settings:item:haptics")
        assertTrue("checked" in compactOn.getJSONArray("state").toStringList())
        val compactToggled = findCompactElement(checkNotNull(compactAfter), "settings:item:reduce-motion")
        assertTrue("checked" in compactToggled.getJSONArray("state").toStringList())

        assertEquals(Switch::class.java.name, talkBackClassName)
        assertTrue(talkBackCheckable)
        assertTrue(talkBackChecked)
        assertEquals(spokenOn, talkBackStateDescription)
    }

    @Test
    fun n1EmptyLearnedIdsReturnSentenceInSemanticAndCompactSnapshotsWithoutDoubleAnnounce() {
        val learnedIds = listOf(
            "settings:item:learned-pinned",
            "settings:item:learned-demoted",
            "settings:item:learned-not-learned",
        )
        var expectedSentence = ""
        val snapshotNodes = mutableMapOf<String, JSONObject>()
        val compactElements = mutableMapOf<String, JSONObject>()
        var emptyStateView: UiState? = null
        var stopsCount = -1

        UiHomeScenes.build(
            context,
            UiHomeScene(
                after = { activity ->
                    expectedSentence = activity.getString(R.string.dikciz_settings_learned_empty_all)
                    activity.openSettingsHost(SettingsScreenId.LEARNED)
                    activity.layOutRoot()

                    val snapshot = activity.automationSnapshot()
                    val compact = DikcizCompactSnapshot.render(
                        app = activity.packageName,
                        window = "settings",
                        nodes = DikcizCompactSnapshot.semanticNodes(snapshot),
                        sourceComplete = true,
                    )
                    learnedIds.forEach { id ->
                        snapshotNodes[id] = findSnapshotNode(snapshot, id)
                        compactElements[id] = findCompactElement(compact, id)
                    }
                    emptyStateView = activity.automationViews[learnedIds.first()] as? UiState
                    stopsCount = A11yRoute.stops(checkNotNull(emptyStateView)).size
                },
            ),
        )

        assertTrue(expectedSentence.isNotBlank())
        learnedIds.forEach { id ->
            val node = checkNotNull(snapshotNodes[id])
            assertEquals("$id full snapshot text", expectedSentence, node.optString("text"))
            val element = checkNotNull(compactElements[id])
            assertEquals("$id compact snapshot text", expectedSentence, element.optString("text"))
        }
        assertNull(
            "UiState container keeps null contentDescription so TalkBack does not double-announce",
            checkNotNull(emptyStateView).contentDescription,
        )
        assertEquals("empty UiState remains a single TalkBack stop", 1, stopsCount)
    }

    @Test
    fun n2RtlExternalDragPreviewDrawsAtFingerOnScreen() {
        RuntimeEnvironment.setQualifiers("+ar-ldrtl")
        var previewGravity = 0
        var previewLeft = -1
        var previewX = -1f
        var previewWidth = 0
        var rootWidth = 0
        val fingerX = 200f
        val fingerY = 420f

        UiHomeScenes.build(
            context,
            UiHomeScene(
                after = { activity ->
                    val root = activity.layOutRoot(width = 824, height = 1830)
                    assertEquals(View.LAYOUT_DIRECTION_RTL, root.layoutDirection)
                    rootWidth = root.width
                    val app = DikcizLaunchableApp(
                        label = "Aurora Notes",
                        component = ComponentName(
                            "example.invented.app0",
                            "example.invented.app0.MainActivity",
                        ),
                    )
                    assertTrue(
                        activity.beginExternalDrag(
                            application = app,
                            surface = InteractionSurface.DrawerCell,
                            rawX = fingerX,
                            rawY = fingerY,
                        ),
                    )
                    activity.layOutRoot(width = 824, height = 1830)
                    activity.updateExternalDrag(fingerX, fingerY)
                    val preview = checkNotNull(activity.dragState.externalDrag?.preview)
                    val lp = preview.layoutParams as FrameLayout.LayoutParams
                    previewGravity = lp.gravity
                    previewLeft = preview.left
                    previewX = preview.x
                    previewWidth = preview.width
                    activity.cancelExternalDrag()
                },
            ),
        )

        assertEquals(Gravity.TOP, previewGravity and Gravity.VERTICAL_GRAVITY_MASK)
        assertEquals(Gravity.LEFT, previewGravity and Gravity.HORIZONTAL_GRAVITY_MASK)
        assertEquals("RTL external drag preview anchors at physical left=0", 0, previewLeft)
        assertEquals(
            "RTL external drag preview centers on fingerX",
            fingerX - previewWidth / 2f,
            previewX,
            1f,
        )
        assertTrue(
            "preview stays inside root (x=$previewX, width=$previewWidth, rootWidth=$rootWidth)",
            previewX >= 0f && previewX + previewWidth <= rootWidth,
        )
    }

    @Test
    fun n2RtlHtmlStillPictureAndOverlayLiftAndWidgetPickerGhostUsePhysicalLeftGravity() {
        RuntimeEnvironment.setQualifiers("+ar-ldrtl")
        var htmlGhostGravity = 0
        var htmlGhostLeft = -1
        var htmlGhostX = -1f
        var htmlOriginRelX = -1f
        var liftedGravity = 0
        var liftedLeft = -1
        var liftedX = -1f
        var pickerGravity = 0
        var pickerLeft = -1
        var pickerX = -1f
        var pickerWidth = 0
        var rootWidth = 0
        val fingerX = 200f
        val fingerY = 420f

        val htmlWidget = HtmlHomeWidget(
            id = "html-rtl-test",
            title = "Note Card",
            cell = DikcizGridRectangle(0, 0, 2, 2),
            html = "<html><body><p>Hello</p></body></html>",
            enabled = true,
        )
        val appWidget = AppHomeWidget(
            id = "app-rtl-test",
            title = "Aurora Notes",
            cell = DikcizGridRectangle(2, 0, 1, 1),
            component = UiHomeScenes.component(0),
            enabled = true,
        )

        UiHomeScenes.build(
            context,
            UiHomeScene(
                configure = { cfg ->
                    val home = cfg.selectedPage() ?: cfg.pages.first()
                    val updated = home.copy(widgets = listOf(htmlWidget, appWidget))
                    cfg.copy(pages = listOf(updated), homePageID = updated.id, selectedPageID = updated.id)
                },
                after = { activity ->
                    val root = activity.layOutRoot(width = 824, height = 1830)
                    assertEquals(View.LAYOUT_DIRECTION_RTL, root.layoutDirection)
                    rootWidth = root.width
                    val rootLoc = IntArray(2)
                    root.getLocationOnScreen(rootLoc)

                    // 1. HTML widget still-picture ghost (startWidgetMove)
                    val htmlView = checkNotNull(activity.automationViews[activity.widgetSemanticID(htmlWidget.id)])
                    val htmlLoc = IntArray(2)
                    htmlView.getLocationOnScreen(htmlLoc)
                    htmlOriginRelX = (htmlLoc[0] - rootLoc[0]).toFloat()
                    assertTrue(
                        activity.startWidgetMove(
                            htmlWidget,
                            htmlView,
                            htmlLoc[0] + htmlView.width / 2f,
                            htmlLoc[1] + htmlView.height / 2f,
                        ),
                    )
                    activity.layOutRoot(width = 824, height = 1830)
                    val ghost = checkNotNull(activity.dragState.activeWidgetMove?.stillPictureGhost)
                    htmlGhostGravity = (ghost.layoutParams as FrameLayout.LayoutParams).gravity
                    htmlGhostLeft = ghost.left
                    htmlGhostX = ghost.x
                    activity.cancelWidgetMove(checkNotNull(activity.dragState.activeWidgetMove))
                    activity.layOutRoot(width = 824, height = 1830)

                    // 2. Cross-page overlay lift (liftDraggedViewToOverlay)
                    val appView = checkNotNull(activity.automationViews[activity.widgetSemanticID(appWidget.id)])
                    val appLoc = IntArray(2)
                    appView.getLocationOnScreen(appLoc)
                    assertTrue(
                        activity.startWidgetMove(
                            appWidget,
                            appView,
                            appLoc[0] + appView.width / 2f,
                            appLoc[1] + appView.height / 2f,
                        ),
                    )
                    val activeMove = checkNotNull(activity.dragState.activeWidgetMove)
                    activity.liftDraggedViewToOverlay(activeMove)
                    activity.layOutRoot(width = 824, height = 1830)
                    activity.updateWidgetMove(activeMove, fingerX, fingerY)
                    liftedGravity = (activeMove.widgetView.layoutParams as FrameLayout.LayoutParams).gravity
                    liftedLeft = activeMove.widgetView.left
                    liftedX = activeMove.widgetView.x
                    activity.cancelWidgetMove(activeMove)
                    activity.layOutRoot(width = 824, height = 1830)

                    // 3. Widget picker drag ghost (beginWidgetPickerDrag)
                    val entry = NativeWidgetPickerEntry(
                        type = NativeWidgetType.Suggestions,
                        label = "Frequent apps",
                    )
                    assertTrue(activity.beginWidgetPickerDrag(entry, fingerX, fingerY))
                    activity.layOutRoot(width = 824, height = 1830)
                    activity.updateWidgetPickerDrag(fingerX, fingerY)
                    val pickerGhost = checkNotNull(activity.dragState.widgetPickerDrag?.preview)
                    pickerGravity = (pickerGhost.layoutParams as FrameLayout.LayoutParams).gravity
                    pickerLeft = pickerGhost.left
                    pickerX = pickerGhost.x
                    pickerWidth = pickerGhost.width
                    activity.cancelWidgetPickerDrag()
                },
            ),
        )

        assertEquals(Gravity.TOP, htmlGhostGravity and Gravity.VERTICAL_GRAVITY_MASK)
        assertEquals(Gravity.LEFT, htmlGhostGravity and Gravity.HORIZONTAL_GRAVITY_MASK)
        assertEquals("HTML still-picture ghost anchors at physical left=0", 0, htmlGhostLeft)
        assertEquals("HTML still-picture ghost starts over widget", htmlOriginRelX, htmlGhostX, 1f)

        assertEquals(Gravity.TOP, liftedGravity and Gravity.VERTICAL_GRAVITY_MASK)
        assertEquals(Gravity.LEFT, liftedGravity and Gravity.HORIZONTAL_GRAVITY_MASK)
        assertEquals("cross-page lifted view anchors at physical left=0", 0, liftedLeft)
        assertTrue(
            "cross-page lifted view stays on screen (x=$liftedX, rootWidth=$rootWidth)",
            liftedX >= 0f && liftedX < rootWidth,
        )

        assertEquals(Gravity.TOP, pickerGravity and Gravity.VERTICAL_GRAVITY_MASK)
        assertEquals(Gravity.LEFT, pickerGravity and Gravity.HORIZONTAL_GRAVITY_MASK)
        assertEquals("widget picker ghost anchors at physical left=0", 0, pickerLeft)
        assertEquals(
            "widget picker ghost centers on fingerX",
            fingerX - pickerWidth / 2f,
            pickerX,
            1f,
        )
        assertNotNull(pickerWidth)
        assertTrue(
            "widget picker ghost stays inside root (x=$pickerX, width=$pickerWidth, rootWidth=$rootWidth)",
            pickerX >= 0f && pickerX + pickerWidth <= rootWidth,
        )
    }
}
