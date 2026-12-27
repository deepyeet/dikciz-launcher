package org.fossify.home.dikciz

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.BadParcelableException
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowToast
import org.robolectric.util.ReflectionHelpers

/**
 * PL-9.2 pinning: Android's question as a sheet. Nothing is accepted, written or reserved until Add; a locked
 * layout says so; an accepted pin lands like a tile added on Home and can be undone.
 */
@RunWith(RobolectricTestRunner::class)
class Pl9PinTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val widgetHost = FakeWidgetHost()
    private lateinit var store: HomeConfigStore

    private class FakeRequest(
        override val shortcut: ShortcutInfo? = null,
        override val widget: AppWidgetProviderInfo? = null,
    ) : DikcizPinRequest {
        var valid = true
        var answer = true
        var validFailure: RuntimeException? = null
        var acceptFailure: RuntimeException? = null
        val accepted = mutableListOf<Bundle?>()

        override fun isValid(): Boolean {
            validFailure?.let { throw it }
            return valid
        }

        override fun accept(options: Bundle?): Boolean {
            accepted += options
            acceptFailure?.let { throw it }
            return answer
        }
    }

    private class FakeWidgetHost : DikcizPinWidgetHost {
        var allowed = true
        var allocateFailure: RuntimeException? = null
        var bindFailure: RuntimeException? = null
        var deleteFailure: RuntimeException? = null
        val allocated = mutableListOf<Int>()
        val deleted = mutableListOf<Int>()

        override fun allocate(): Int {
            allocateFailure?.let { throw it }
            return (FIRST_WIDGET_ID + allocated.size).also { allocated += it }
        }

        override fun bind(appWidgetID: Int, provider: AppWidgetProviderInfo): Boolean {
            bindFailure?.let { throw it }
            return allowed
        }

        override fun delete(appWidgetID: Int) {
            deleted += appWidgetID
            deleteFailure?.let { throw it }
        }
    }

    @Before
    fun fresh() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizPinUndo.resetForTest()
        DikcizPinRequests.resetForTest()
        DikcizPinRequests.widgetHost = { widgetHost }
        store = HomeConfigStore(context)
        store.loadOrCreate()
    }

    @After
    fun restore() {
        DikcizPinRequests.resetForTest()
        DikcizPinUndo.resetForTest()
        UiHomeScenes.reset()
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

    /** Every configuration file and its bytes. */
    private fun files(): Map<String, String> {
        val root = store.configurationFile.parentFile!!
        return root.walkTopDown().filter { it.isFile }.associate { it.relativeTo(root).path to it.readText() }
    }

    private fun shortcutRequest(): FakeRequest = FakeRequest(
        shortcut = ShortcutInfo.Builder(context, "orbit-inbox")
            .setShortLabel("Orbit inbox")
            .setActivity(ComponentName(context.packageName, "example.invented.Main"))
            .setIntent(Intent(Intent.ACTION_VIEW))
            .build(),
    )

    private fun widgetRequest(): FakeRequest {
        val receiver = ActivityInfo().apply {
            packageName = "example.invented.app1"
            name = "example.invented.app1.Widget"
            nonLocalizedLabel = "Invented forecast"
            applicationInfo = ApplicationInfo().apply { packageName = "example.invented.app1" }
        }
        val widget = AppWidgetProviderInfo().apply {
            provider = ComponentName(receiver.packageName, receiver.name)
            minWidth = 120
            minHeight = 80
        }
        ReflectionHelpers.setField(widget, "providerInfo", receiver)
        return FakeRequest(widget = widget)
    }

    private fun ask(request: DikcizPinRequest?): ActivityController<DikcizPinRequestActivity> {
        DikcizPinRequests.reader = { _, _ -> request }
        val controller = Robolectric.buildActivity(
            DikcizPinRequestActivity::class.java,
            Intent(LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT),
        ).create().start().resume().visible()
        idle()
        return controller
    }

    private fun Activity.press(id: Int) {
        val view = checkNotNull(findViewById<View>(id)) { "no view ${resources.getResourceEntryName(id)}" }
        view.performClick()
        idle()
    }

    private fun texts(view: View): List<String> = when (view) {
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        is TextView -> listOf(view.text.toString())
        else -> emptyList()
    }

    private fun Activity.shows(text: String): Boolean = text in texts(window.decorView)

    private fun widgets(): List<HomeWidget> = store.loadOrCreate().pages.flatMap { it.widgets }

    private fun lockEveryPage(configuration: HomeConfiguration) {
        store.save(
            configuration.copy(pages = configuration.pages.map { it.copy(locked = true) }),
            DikcizUndoContext.fromActor(DikcizActor.ownerUi("test"), "test", summary = "lock"),
        )
    }

    @Test
    fun cancelWritesNothingAndAcceptsNothing() {
        val before = files()
        for (request in listOf(shortcutRequest(), widgetRequest())) {
            val activity = ask(request).get()
            activity.press(R.id.dikciz_pin_cancel)
            assertTrue(activity.isFinishing)
            assertTrue(request.accepted.isEmpty())
        }
        assertEquals(before, files())
        assertTrue("no widget ID before Add", widgetHost.allocated.isEmpty())
        assertNull(DikcizPinUndo.take())
    }

    @Test
    fun backLeavesNothingBehind() {
        val before = files()
        val request = widgetRequest()
        val activity = ask(request).get()
        @Suppress("DEPRECATION")
        activity.onBackPressed()
        idle()
        assertTrue(activity.isFinishing)
        assertTrue(request.accepted.isEmpty())
        assertTrue(widgetHost.allocated.isEmpty())
        assertEquals(before, files())
    }

    @Test
    fun aDeclinedWidgetQuestionGivesTheIdBack() {
        val before = files()
        val request = widgetRequest()
        widgetHost.allowed = false
        val activity = ask(request).get()
        activity.press(R.id.dikciz_pin_add)
        val asked = checkNotNull(Shadows.shadowOf(activity).nextStartedActivityForResult)
        assertEquals(AppWidgetManager.ACTION_APPWIDGET_BIND, asked.intent.action)
        Shadows.shadowOf(activity).receiveResult(asked.intent, Activity.RESULT_CANCELED, null)
        idle()
        assertEquals(widgetHost.allocated, widgetHost.deleted)
        assertEquals(1, widgetHost.deleted.size)
        assertTrue(request.accepted.isEmpty())
        assertEquals(before, files())
        assertEquals(context.getString(R.string.dikciz_pin_widget_not_allowed), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun closedWhileAndroidAsksGivesTheIdBack() {
        widgetHost.allowed = false
        val controller = ask(widgetRequest())
        controller.get().press(R.id.dikciz_pin_add)
        controller.get().finish()
        controller.pause().stop().destroy()
        assertEquals(widgetHost.allocated, widgetHost.deleted)
        assertEquals(1, widgetHost.deleted.size)
    }

    @Test
    fun anAcceptedShortcutLandsAsATile() {
        val request = shortcutRequest()
        val activity = ask(request).get()
        activity.press(R.id.dikciz_pin_add)
        assertEquals(1, request.accepted.size)
        val tile = widgets().filterIsInstance<AppHomeWidget>().single { it.shortcutId == "orbit-inbox" }
        assertEquals("Orbit inbox", tile.title)
        assertTrue(activity.isFinishing)
        val added = checkNotNull(DikcizPinUndo.take())
        assertEquals(tile.id, added.widgetID)
        assertEquals("orbit-inbox", added.shortcutID)
    }

    @Test
    fun anAcceptedWidgetLandsWithTheIdAndroidWasTold() {
        val request = widgetRequest()
        val activity = ask(request).get()
        activity.press(R.id.dikciz_pin_add)
        val id = widgetHost.allocated.single()
        assertEquals(id, request.accepted.single()!!.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID))
        val tile = widgets().filterIsInstance<ProviderHomeWidget>().single()
        assertEquals(id, tile.appWidgetID)
        assertTrue(widgetHost.deleted.isEmpty())
        assertTrue(activity.isFinishing)
    }

    @Test
    fun aRequestAndroidTookBackAddsNothing() {
        val before = files()
        val shortcut = shortcutRequest().apply { answer = false }
        ask(shortcut).get().press(R.id.dikciz_pin_add)
        val widget = widgetRequest().apply { answer = false }
        ask(widget).get().press(R.id.dikciz_pin_add)
        assertEquals(before, files())
        assertEquals(widgetHost.allocated, widgetHost.deleted)
        assertNull(DikcizPinUndo.take())
    }

    private fun assertLoggedByClassAlone(name: String) {
        val lines = ShadowLog.getLogs().filter { it.tag == "FrecencyPin" }
        assertTrue(lines.toString(), lines.any { name in it.msg })
        assertTrue(lines.toString(), lines.none { PRIVATE_DETAIL in it.msg || it.throwable != null })
    }

    /** The activity is exported: a parcel Android cannot read must not take the launcher down. */
    @Test
    fun aRequestThatCannotBeReadSaysSo() {
        val before = files()
        DikcizPinRequests.reader = { _, _ -> throw BadParcelableException(PRIVATE_DETAIL) }
        val activity = Robolectric.buildActivity(
            DikcizPinRequestActivity::class.java,
            Intent(LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT),
        ).create().start().resume().visible().get()
        idle()
        assertTrue(activity.shows(context.getString(R.string.dikciz_pin_expired)))
        assertNull(activity.findViewById<View>(R.id.dikciz_pin_add))
        assertEquals(before, files())
        assertLoggedByClassAlone("BadParcelableException")
    }

    @Test
    fun aRequestThatCannotSayItIsValidAddsNothing() {
        val before = files()
        val atOpen = shortcutRequest().apply { validFailure = IllegalStateException(PRIVATE_DETAIL) }
        val closed = ask(atOpen).get()
        assertTrue(closed.shows(context.getString(R.string.dikciz_pin_expired)))
        assertNull(closed.findViewById<View>(R.id.dikciz_pin_add))

        val atAdd = widgetRequest()
        val activity = ask(atAdd).get()
        atAdd.validFailure = SecurityException(PRIVATE_DETAIL)
        activity.press(R.id.dikciz_pin_add)
        assertTrue(activity.isFinishing)
        assertTrue(atAdd.accepted.isEmpty())
        assertEquals(widgetHost.allocated, widgetHost.deleted)
        assertEquals(before, files())
        assertLoggedByClassAlone("SecurityException")
    }

    @Test
    fun anAcceptAndroidRefusesByThrowingAddsNothingAndGivesTheIdBack() {
        val before = files()
        val shortcut = shortcutRequest().apply { acceptFailure = IllegalStateException(PRIVATE_DETAIL) }
        val first = ask(shortcut).get()
        first.press(R.id.dikciz_pin_add)
        assertTrue(first.isFinishing)
        assertEquals(context.getString(R.string.dikciz_pin_expired), ShadowToast.getTextOfLatestToast())

        val widget = widgetRequest().apply { acceptFailure = SecurityException(PRIVATE_DETAIL) }
        val second = ask(widget).get()
        second.press(R.id.dikciz_pin_add)
        assertTrue(second.isFinishing)
        assertEquals(1, widget.accepted.size)
        assertEquals(1, widgetHost.allocated.size)
        assertEquals(widgetHost.allocated, widgetHost.deleted)
        assertEquals(before, files())
        assertNull(DikcizPinUndo.take())
        assertLoggedByClassAlone("SecurityException")
    }

    /** The same after Android's own widget question, on the result path. */
    @Test
    fun anAcceptThatThrowsAfterAndroidsWidgetQuestionGivesTheIdBack() {
        val before = files()
        widgetHost.allowed = false
        val request = widgetRequest().apply { acceptFailure = IllegalStateException(PRIVATE_DETAIL) }
        val activity = ask(request).get()
        activity.press(R.id.dikciz_pin_add)
        val asked = checkNotNull(Shadows.shadowOf(activity).nextStartedActivityForResult)
        Shadows.shadowOf(activity).receiveResult(asked.intent, Activity.RESULT_OK, null)
        idle()
        assertTrue(activity.isFinishing)
        assertEquals(1, widgetHost.allocated.size)
        assertEquals(widgetHost.allocated, widgetHost.deleted)
        assertEquals(before, files())
    }

    /** Adds a widget that Android will not take, and checks that the sheet said so and nothing is left. */
    private fun assertWidgetRefusedAndNothingLeft(request: FakeRequest) {
        val before = files()
        val activity = ask(request).get()
        activity.press(R.id.dikciz_pin_add)
        assertTrue(activity.isFinishing)
        assertEquals(context.getString(R.string.dikciz_pin_widget_not_allowed), ShadowToast.getTextOfLatestToast())
        assertTrue(request.accepted.isEmpty())
        assertEquals(widgetHost.allocated, widgetHost.deleted)
        assertEquals(before, files())
        assertNull(DikcizPinUndo.take())
    }

    @Test
    fun anIdAndroidWillNotReserveAddsNothing() {
        widgetHost.allocateFailure = IllegalStateException(PRIVATE_DETAIL)
        assertWidgetRefusedAndNothingLeft(widgetRequest())
        assertTrue(widgetHost.allocated.isEmpty())
        assertLoggedByClassAlone("IllegalStateException")
    }

    @Test
    fun aBindThatThrowsGivesTheIdBack() {
        widgetHost.bindFailure = SecurityException(PRIVATE_DETAIL)
        assertWidgetRefusedAndNothingLeft(widgetRequest())
        assertEquals(1, widgetHost.deleted.size)
        assertLoggedByClassAlone("SecurityException")
    }

    @Test
    fun noScreenForAndroidsWidgetQuestionGivesTheIdBack() {
        widgetHost.allowed = false
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true)
        assertWidgetRefusedAndNothingLeft(widgetRequest())
        assertEquals(1, widgetHost.deleted.size)
        assertLoggedByClassAlone("ActivityNotFoundException")
    }

    @Test
    fun anIdAndroidWillNotTakeBackDoesNotCrash() {
        widgetHost.bindFailure = SecurityException(PRIVATE_DETAIL)
        widgetHost.deleteFailure = IllegalStateException(PRIVATE_DETAIL)
        assertWidgetRefusedAndNothingLeft(widgetRequest())
        // Asked once; not again when the activity goes.
        assertEquals(1, widgetHost.deleted.size)
        assertLoggedByClassAlone("IllegalStateException")
    }

    @Test
    fun aLockedLayoutSaysSoAndOffersNoAdd() {
        val configuration = store.loadOrCreate()
        lockEveryPage(configuration)
        val before = files()
        val request = shortcutRequest()
        val activity = ask(request).get()
        assertTrue(activity.shows(context.getString(R.string.dikciz_pin_layout_locked)))
        assertNull(activity.findViewById<View>(R.id.dikciz_pin_add))
        activity.press(R.id.dikciz_pin_cancel)
        assertTrue(activity.isFinishing)
        assertTrue(request.accepted.isEmpty())
        assertEquals(before, files())
    }

    @Test
    fun aPageLockedWhileAskingSaysSoAndAddsNothing() {
        val request = shortcutRequest()
        val activity = ask(request).get()
        val configuration = store.loadOrCreate()
        lockEveryPage(configuration)
        val before = files()
        activity.press(R.id.dikciz_pin_add)
        assertEquals(context.getString(R.string.dikciz_pin_page_changed), ShadowToast.getTextOfLatestToast())
        assertTrue(request.accepted.isEmpty())
        assertEquals(before, files())
    }

    @Test
    fun homeInSafeModeSaysSo() {
        val before = files()
        DikcizControlPlaneRuntime.publishSafeMode(true)
        try {
            val activity = ask(shortcutRequest()).get()
            assertTrue(activity.shows(context.getString(R.string.dikciz_pin_safe_mode)))
            assertNull(activity.findViewById<View>(R.id.dikciz_pin_add))
            assertEquals(before, files())
        } finally {
            DikcizControlPlaneRuntime.publishSafeMode(false)
        }
    }

    @Test
    fun anExpiredRequestSaysSo() {
        val before = files()
        val activity = ask(null).get()
        assertTrue(activity.shows(context.getString(R.string.dikciz_pin_expired)))
        assertNull(activity.findViewById<View>(R.id.dikciz_pin_add))
        assertEquals(before, files())
    }

    @Test
    fun homeOffersUndoForThePinAndTakesItAway() {
        var ran = false
        UiHomeScenes.build(
            context,
            UiHomeScene(
                widgets = UiHomeScenes.tiles(4),
                after = { activity ->
                    assertTrue(activity.updateConfiguration { it })
                    val own = activity.homeConfigStore
                    val pageID = own.loadOrCreate().pages.first().id
                    val added = checkNotNull(
                        DikcizPinPlacement.add(own, pageID, DikcizGridSpan(2, 1), true, "Orbit inbox") { id, title, cell ->
                            AppHomeWidget(
                                id = id,
                                title = title,
                                component = UiHomeScenes.component(1),
                                enabled = true,
                                cell = cell,
                            )
                        },
                    )
                    DikcizPinUndo.offer(DikcizPinUndo.Added(pageID, "Home", added.id, "Orbit inbox"))
                    activity.homeConfiguration = own.loadOrCreate()
                    activity.showPendingPinUndo()
                    idle()
                    val undo = find(activity.window.decorView, "Undo")
                    assertNotNull("Undo is offered", undo)
                    undo!!.performClick()
                    idle()
                    assertTrue(own.loadOrCreate().pages.flatMap { it.widgets }.none { it.id == added.id })
                    ran = true
                },
            ),
        )
        assertTrue(ran)
    }

    @Test
    fun androidCanReachTheQuestion() {
        for (action in listOf(LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT, LauncherApps.ACTION_CONFIRM_PIN_APPWIDGET)) {
            val found = context.packageManager.queryIntentActivities(
                Intent(action).setPackage(context.packageName),
                0,
            )
            assertEquals(listOf(DikcizPinRequestActivity::class.java.name), found.map { it.activityInfo.name })
        }
    }

    private fun find(view: View, text: String): View? {
        if (view is TextView && view.text.toString().equals(text, ignoreCase = true)) return view
        if (view !is ViewGroup) return null
        return (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it), text) }
    }

    private companion object {
        const val FIRST_WIDGET_ID = 901
        const val PRIVATE_DETAIL = "invented-intent-detail"
    }
}
