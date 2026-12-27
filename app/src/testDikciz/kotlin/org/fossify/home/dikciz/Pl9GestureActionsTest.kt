package org.fossify.home.dikciz

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.TextView
import java.io.File
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.util.ReflectionHelpers

/**
 * PL-9.3 Android's screens as Home gestures: unassigned until the owner chooses, honest without the accessibility
 * service, and the service a gesture uses opens nothing to automation (P-12).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class Pl9GestureActionsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val added = listOf("notifications", "quickSettings", "recentApps", "lockScreen", "homeMenu")

    @Before
    fun fresh() {
        ShadowEnvironment.addExternalDir("shared")
    }

    @After
    fun restore() {
        UiHomeScenes.reset()
    }

    private fun idle(milliseconds: Long = 500) =
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(milliseconds))

    private fun atHome(
        configure: (HomeConfiguration) -> HomeConfiguration = { it },
        block: DikcizHomeActivity.() -> Unit,
    ) {
        var ran = false
        UiHomeScenes.build(
            context,
            UiHomeScene(
                widgets = UiHomeScenes.tiles(4),
                configure = configure,
                after = { activity ->
                    activity.block()
                    ran = true
                },
            ),
        )
        assertTrue(ran)
    }

    private fun find(view: View, text: String): TextView? {
        if (view is TextView && view.text.toString() == text) return view
        if (view !is ViewGroup) return null
        return (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it), text) }
    }

    private fun needsService(title: Int): String =
        context.getString(R.string.dikciz_gesture_needs_accessibility, context.getString(title))

    @Test
    fun noGestureIsGivenANewActionUntilTheOwnerChooses() {
        val store = HomeConfigStore(context)
        store.loadOrCreate()
        val written = store.configurationFile.parentFile!!.walkTopDown()
            .filter { it.isFile && it.extension == "json" }
            .joinToString("\n") { it.readText() }
        added.forEach { assertFalse("$it in a fresh configuration", "\"kind\": \"$it\"" in written) }
        val defaults = DikcizGesturesConfiguration()
        DikcizGesture.entries.forEach {
            assertNull(it.name, defaults.mapping(it).action.kind.systemAction)
            assertFalse(defaults.mapping(it).action.kind == DikcizGestureActionKind.HomeMenu)
        }
    }

    @Test
    fun eachNewActionRoundTripsAndTheMcpToolsNameIt() {
        val tools = DikcizMcpControlPlane.toolCatalogue().getJSONArray("tools")
        val byName = (0 until tools.length()).map { tools.getJSONObject(it) }.associateBy { it.getString("name") }
        for (kind in added) {
            val patched = DikcizGesturesCodec.applyPatch(
                DikcizGesturesConfiguration(),
                JSONObject().put("mappings", JSONObject().put("swipeDown", JSONObject().put("kind", kind))),
                "patch",
            )
            assertEquals(kind, patched.mapping(DikcizGesture.SwipeDown).action.kind.persistedValue)
            for (tool in listOf("frecency_gestures_get", "frecency_gestures_update")) {
                assertTrue("$tool names $kind", kind in byName.getValue(tool).toString())
            }
        }
    }

    @Test
    fun lockAndRecentsWithoutTheServiceSayWhyAndOfferAndroidsSettings() = atHome {
        for ((kind, title) in listOf(
            DikcizGestureActionKind.LockScreen to R.string.dikciz_settings_gesture_action_lock,
            DikcizGestureActionKind.RecentApps to R.string.dikciz_settings_gesture_action_recents,
        )) {
            performGestureAction(DikcizGesture.DoubleTapEmpty, DikcizGestureAction(kind))
            idle()
            assertTrue(kind.name, find(window.decorView, needsService(title)) != null)
        }
        find(window.decorView, getString(R.string.dikciz_gesture_open_settings))!!.performClick()
        idle()
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, Shadows.shadowOf(this).nextStartedActivity?.action)
    }

    @Test
    fun aServiceThatIsOnButNotBoundYetSaysSo() {
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ComponentName(context, DikcizAccessibilityAutomationService::class.java).flattenToString(),
        )
        assertEquals(DikcizSystemActionResult.NotReady, DikcizSystemActions.run(context, DikcizSystemAction.LockScreen))
    }

    @Test
    fun theOwnersGestureUsesTheServiceAndAutomationStillCannot() {
        val controller = Robolectric.buildService(DikcizAccessibilityAutomationService::class.java).create()
        val service = controller.get()
        DikcizAccessibilityAutomation.connect(service)
        try {
            DikcizPrivileged.attach(context)
            assertFalse("the second gate is off", DikcizPrivileged.state().accessibility.enabled)
            assertEquals(DikcizSystemActionResult.Opened, DikcizSystemActions.run(context, DikcizSystemAction.LockScreen))
            assertEquals(DikcizSystemActionResult.Opened, DikcizSystemActions.run(context, DikcizSystemAction.RecentApps))
            assertEquals(
                listOf(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, AccessibilityService.GLOBAL_ACTION_RECENTS),
                Shadows.shadowOf(service).globalActionsPerformed,
            )
            for (actor in listOf(DikcizActorKind.OwnerToken, DikcizActorKind.Gesture, DikcizActorKind.HtmlWidget)) {
                try {
                    DikcizAccessibilityAutomation.performGlobalAction("lockScreen", DikcizActor(actor, "test"))
                    fail("$actor must not use the service with the second gate off")
                    // detekt: the refusal is what this asserts.
                } catch (expected: DikcizAutomationRequestException) {
                }
            }
            assertNull("automation learns no foreground app", DikcizAccessibilityAutomation.foregroundPackage())
            assertEquals(2, Shadows.shadowOf(service).globalActionsPerformed.size)
        } finally {
            DikcizAccessibilityAutomation.disconnect(service)
        }
    }

    /** The second gate being on is not enough: Power mode off or an unreadable store closes it too. */
    @Test
    fun theForegroundAppFailsClosedWithPowerOffOrACorruptStore() {
        val controller = Robolectric.buildService(DikcizAccessibilityAutomationService::class.java).create()
        val service = controller.get()
        val window = View(context).createAccessibilityNodeInfo().apply { packageName = "example.invented.front" }
        Shadows.shadowOf(service).setRootInActiveWindow(window)
        DikcizAccessibilityAutomation.connect(service)
        try {
            DikcizPrivileged.attach(context)
            DikcizPrivileged.resetForTest(
                DikcizPrivileged.State(accessibility = DikcizPrivileged.GateState(enabled = true, epoch = 0)),
            )
            DikcizInstallState.setPowerOn(context, true)
            // Without this the two refusals below would prove nothing.
            assertEquals("example.invented.front", DikcizAccessibilityAutomation.foregroundPackage())

            DikcizInstallState.setPowerOn(context, false)
            assertNull("Power off", DikcizAccessibilityAutomation.foregroundPackage())

            DikcizInstallState.setPowerOn(context, true)
            ReflectionHelpers.setField(DikcizPrivileged, "corruptReason", "invented")
            assertNull("corrupt store", DikcizAccessibilityAutomation.foregroundPackage())
        } finally {
            DikcizInstallState.setPowerOn(context, true)
            DikcizPrivileged.resetForTest()
            DikcizAccessibilityAutomation.disconnect(service)
        }
    }

    /** The ungated call exists for the owner's finger only. */
    @Test
    fun onlyTheGestureCodeReachesTheUngatedAction() {
        val sources = File("src/dikciz/kotlin").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(sources.size > 100)
        fun using(text: String) = sources.filter { text in it.readText() }.map { it.name }.toSet()
        assertEquals(
            setOf("DikcizAccessibilityAutomationService.kt", "DikcizSystemActions.kt"),
            using("performOwnerGlobalAction"),
        )
        assertEquals(setOf("DikcizGestureActions.kt"), using("DikcizSystemActions.run("))
        // performGestureAction has one caller outside its own file: the Home gesture detector's callback.
        assertEquals(setOf("DikcizGestureActions.kt", "DikcizHomeActivity.kt"), using("performGestureAction"))
    }

    @Test
    fun theSettingsSheetOffersEveryActionByIdAndSaysWhatIsMissing() = atHome {
        settingsHost().open(SettingsScreenId.GESTURES_DOCK)
        idle()
        checkNotNull(automationViews["settings:item:gesture-double-tap"]) { automationViews.keys.toString() }
            .performClick()
        idle()
        DikcizGestureActionKind.entries
            .filterNot { it == DikcizGestureActionKind.ActivateContextMode }
            .forEach {
                assertTrue(it.name, gestureChoiceID(it) in automationViews)
            }
        assertFalse(
            "removed ActivateContextMode must not be offered (PL-10 W1)",
            gestureChoiceID(DikcizGestureActionKind.ActivateContextMode) in automationViews,
        )
        val lock = getString(
            R.string.dikciz_settings_gesture_needs_accessibility,
            getString(R.string.dikciz_settings_gesture_action_lock),
        )
        assertTrue(find(window.decorView, lock) != null)
    }

    /** A mapped hold fires its action only; the page's own hold menu does not also open. */
    @Test
    fun aMappedHoldDoesNotAlsoOpenTheHomeMenu() = atHome(
        configure = {
            it.copy(
                gestures = DikcizGesturesConfiguration(
                    mapOf(
                        DikcizGesture.LongPressEmpty to DikcizGestureMapping(
                            DikcizGestureAction(DikcizGestureActionKind.OpenSearch),
                        ),
                    ),
                ),
            )
        },
    ) {
        val area = IntArray(2)
        pageArea.getLocationOnScreen(area)
        val x = area[0] + pageArea.width / 2f
        val y = area[1] + pageArea.height * 2 / 3f
        val start = SystemClock.uptimeMillis()
        fun touch(action: Int) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
            dispatchTouchEvent(event)
            event.recycle()
        }
        touch(MotionEvent.ACTION_DOWN)
        idle(ViewConfiguration.getLongPressTimeout() * 3L)
        assertTrue("the gesture ran", appDrawer.isOpen)
        assertNull(find(window.decorView, getString(R.string.frecency_hold_add_widget)))
        touch(MotionEvent.ACTION_UP)
    }

    @Test
    fun theHomeMenuActionOpensTheSameMenuAsHoldingAnEmptyPlace() = atHome {
        performGestureAction(DikcizGesture.DoubleTapEmpty, DikcizGestureAction(DikcizGestureActionKind.HomeMenu))
        idle()
        assertTrue(find(window.decorView, getString(R.string.frecency_hold_add_widget)) != null)
    }

    /** Hold is Android's hold time; the two taps may be Android's double-tap distance apart, in dp. */
    @Test
    fun holdAndDoubleTapFollowAndroidsOwnMeasures() {
        val fired = mutableListOf<DikcizGesture>()
        var clock = 1_000L
        var claimed = 0
        val detector = DikcizHomeGestureDetector(
            context = context,
            configuration = {
                DikcizGesturesConfiguration(
                    listOf(DikcizGesture.DoubleTapEmpty, DikcizGesture.LongPressEmpty).associateWith {
                        DikcizGestureMapping(DikcizGestureAction(DikcizGestureActionKind.HomeMenu))
                    },
                )
            },
            gestureContext = { _, _ -> DikcizGestureContext() },
            onGesture = { gesture, _ -> fired += gesture },
            onPaging = {},
            onHoldClaimed = { claimed++ },
        )
        fun touch(action: Int, x: Float, down: Long, at: Long) {
            val event = MotionEvent.obtain(down, at, action, x, 500f, 0)
            detector.onTouchEvent(event)
            event.recycle()
        }
        // Further apart than the old 120 pixels, inside Android's 100 dp on a 2x screen.
        val apart = 150f
        assertTrue(apart < ViewConfiguration.get(context).scaledDoubleTapSlop)
        touch(MotionEvent.ACTION_DOWN, 100f, clock, clock)
        touch(MotionEvent.ACTION_UP, 100f, clock, clock + 40)
        clock += 140
        touch(MotionEvent.ACTION_DOWN, 100f + apart, clock, clock)
        touch(MotionEvent.ACTION_UP, 100f + apart, clock, clock + 40)
        assertEquals(listOf(DikcizGesture.DoubleTapEmpty), fired)

        fired.clear()
        clock += 2_000
        touch(MotionEvent.ACTION_DOWN, 100f, clock, clock)
        idle(ViewConfiguration.getLongPressTimeout() - 20L)
        assertTrue(fired.isEmpty())
        idle(40)
        assertEquals(listOf(DikcizGesture.LongPressEmpty), fired)
        assertEquals(1, claimed)
    }

    /**
     * PL-10.7 R3 F1: with the accessibility service on and the second gate off,
     * a tracked app launch finishes launch_unverified right away instead of
     * waiting 5 seconds and answering launch_not_observed, and never leaks the
     * foreground package (P-12).
     */
    @Test
    fun trackedLaunchWithServiceOnAndGateOffFinishesUnverifiedAtOnce() {
        val pkg = "example.invented.front"
        val component = android.content.ComponentName(pkg, "$pkg.MainActivity")
        val controller = Robolectric.buildService(DikcizAccessibilityAutomationService::class.java).create()
        val service = controller.get()
        val window = View(context).createAccessibilityNodeInfo().apply { packageName = pkg }
        Shadows.shadowOf(service).setRootInActiveWindow(window)
        DikcizAccessibilityAutomation.connect(service)
        try {
            DikcizPrivileged.attach(context)
            DikcizInstallState.setPowerOn(context, true)
            DikcizPrivileged.resetForTest(
                DikcizPrivileged.State(accessibility = DikcizPrivileged.GateState(enabled = false, epoch = 0)),
            )
            val logger = DikcizLogger("test", context.cacheDir)
            val offLaunch = DikcizActivityLaunches.start(context, DikcizActivityLaunches.appIntent(component), logger)
            idle(100)
            assertTrue("gate-off launch finishes immediately without 5s timeout", offLaunch.isComplete())
            val offDoc = offLaunch.document()
            assertEquals(DikcizActivityLaunches.UNVERIFIED, offDoc.getString("outcome"))
            assertEquals(false, offDoc.getBoolean("verified"))
            assertTrue("observedPackageName stays null (P-12)", offDoc.isNull("observedPackageName"))
            assertEquals(DikcizPrivileged.ERROR_DISABLED, offDoc.getString("reason"))

            DikcizPrivileged.resetForTest(
                DikcizPrivileged.State(accessibility = DikcizPrivileged.GateState(enabled = true, epoch = 0)),
            )
            val onLaunch = DikcizActivityLaunches.start(context, DikcizActivityLaunches.appIntent(component), logger)
            idle(500)
            assertTrue("gate-on launch completes once stable", onLaunch.isComplete())
            val onDoc = onLaunch.document()
            assertEquals(DikcizActivityLaunches.LAUNCHED, onDoc.getString("outcome"))
            assertEquals(true, onDoc.getBoolean("verified"))
            assertEquals(pkg, onDoc.getString("observedPackageName"))
        } finally {
            DikcizInstallState.setPowerOn(context, true)
            DikcizPrivileged.resetForTest()
            DikcizAccessibilityAutomation.disconnect(service)
        }
    }
}
