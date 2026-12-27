package org.fossify.home.dikciz

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import java.io.File
import java.time.Duration
import org.json.JSONArray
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
import org.robolectric.android.controller.ServiceController
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowNotificationListenerService

private const val PHONE_APP = "example.invented.app0"
private const val SECRET_TITLE = "invented-private-title"
private const val SECRET_TEXT = "invented-private-text"

/**
 * PL-9 P-12: the Android notification access given for dots opens nothing for automation. Dots on, listener
 * granted and connected, automation's own notification permission off: every automation way to notification data
 * refuses or says nothing. The same calls with the permission on do answer, so the refusals are the gate's.
 */
@RunWith(RobolectricTestRunner::class)
class Pl9DotsPrivacyTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val logger by lazy { DikcizLogger("pl9-dots", File(context.filesDir, "logs")) }
    private val events = mutableListOf<DikcizAutomationEvent>()
    private lateinit var service: ServiceController<DikcizNotificationListenerService>

    /** The strongest remote credential there is: what refuses is the gate, not a missing grant. */
    private val owner = DikcizActor.token(DikcizRemoteAccess("owner", "owner", setOf("owner")) { true })

    @Before
    fun dotsOnAndListenerGranted() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = false
        DikcizPrivileged.resetForTest()
        DikcizNotificationActionRegistry.clear()
        DikcizDots.resetForTest()
        DikcizInstallState.setPowerOn(context, true)
        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            ComponentName(context, DikcizNotificationListenerService::class.java).flattenToString(),
        )
        DikcizDots.setEnabled(true)
        service = Robolectric.buildService(DikcizNotificationListenerService::class.java).create()
        ranking(badge = mapOf())
        service.get().onListenerConnected()
        DikcizAutomationEventBus.setRemoteEventListener(context) { synchronized(events) { events.add(it) } }
    }

    @After
    fun restore() {
        DikcizAutomationEventBus.setRemoteEventListener(context, null)
        service.destroy()
        DikcizDots.resetForTest()
        DikcizPrivileged.resetForTest()
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizNotificationActionRegistry.clear()
    }

    private fun allowAutomation() = DikcizPrivileged.resetForTest(
        DikcizPrivileged.State(
            notification = DikcizPrivileged.GateState(enabled = true, epoch = 0),
            notificationPolicy = DikcizPrivileged.NotificationPolicy(actionAllowedApps = setOf(PHONE_APP)),
        ),
    )

    private fun shadow(): ShadowNotificationListenerService = Shadow.extract(service.get())

    /** Robolectric answers with an empty ranking; a real phone ranks every active notification. */
    private fun ranking(badge: Map<String, Boolean>) {
        val rankings = badge.map { (key, shows) ->
            NotificationListenerService.Ranking().also { ranking ->
                fun set(name: String, value: Any) = NotificationListenerService.Ranking::class.java
                    .getDeclaredField(name).apply { isAccessible = true }.set(ranking, value)
                set("mKey", key)
                set("mShowBadge", shows)
            }
        }.toTypedArray()
        val constructor = NotificationListenerService.RankingMap::class.java
            .getConstructor(Array<NotificationListenerService.Ranking>::class.java)
        ShadowNotificationListenerService::class.java.getDeclaredField("emptyRankingMap")
            .apply { isAccessible = true }
            .set(shadow(), constructor.newInstance(rankings as Any))
    }

    private fun notification(): Notification {
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("c", "c", NotificationManager.IMPORTANCE_DEFAULT))
        return Notification.Builder(context, "c")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(SECRET_TITLE)
            .setContentText(SECRET_TEXT)
            .build()
    }

    /** An invented app posts; the listener hears it, and Android ranks it as dot-worthy. */
    @Suppress("DEPRECATION")
    private fun post(packageName: String = PHONE_APP): StatusBarNotification {
        val posted = StatusBarNotification(
            packageName, packageName, 7, null, 10_001, 0, 0, notification(), Process.myUserHandle(), 1L,
        )
        shadow().addActiveNotification(posted)
        ranking(mapOf(posted.key to true))
        service.get().onNotificationPosted(posted)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        return posted
    }

    /** Everything already on the automation event thread has been delivered once a marker comes through. */
    private fun delivered(): List<DikcizAutomationEvent> {
        val marker = "pl9marker${System.nanoTime()}"
        assertTrue(DikcizAutomationEventBus.enqueueCustomEvent(context, marker, "test", JSONObject(), null, 0))
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            synchronized(events) {
                if (events.any { it.customEventName == marker }) return events.filter { it.customEventName == null }
            }
            Thread.sleep(10)
        }
        fail("automation event thread did not deliver the marker")
        return emptyList()
    }

    private fun run(type: String, request: JSONObject): JSONObject =
        DikcizNativeData(context, logger).execute(DikcizAutomationCommand(type, request, actor = owner))

    private fun refusal(type: String, request: JSONObject): String = try {
        fail("$type answered: ${run(type, request)}")
        ""
    } catch (exception: DikcizAutomationRequestException) {
        exception.code
    }

    private fun projection(kind: String) = run(DikcizDataSurface.TYPE_PROJECTION, JSONObject().put("kind", kind))

    private fun snapshotSection(): JSONObject = run(
        DikcizStateSnapshot.TYPE_SNAPSHOT,
        JSONObject().put("sections", JSONArray().put("notifications")),
    ).getJSONObject("sections").getJSONObject("notifications")

    private val dismiss get() = JSONObject().put("action", "dismiss")
    private fun replay(type: DikcizAutomationEventType) =
        DikcizEventReplayAccess(context, logger, owner).require(type)

    private val notificationEvents = listOf(
        DikcizAutomationEventType.NotificationPosted,
        DikcizAutomationEventType.NotificationRemoved,
    )

    @Test
    fun dotsShowWhileEveryAutomationRouteRefuses() {
        val posted = post()
        // The dot itself works: this is the state the owner switched on.
        assertTrue(DikcizDotStore.has(DikcizDotApp(PHONE_APP, 0)))

        val disabled = DikcizPrivileged.ERROR_DISABLED
        // 1-3: the three notification commands, every action of the managing one.
        assertEquals(disabled, refusal("notificationsList", JSONObject()))
        assertEquals(disabled, refusal(DikcizPrivileged.TYPE_NOTIFICATIONS_IMPORTANT, JSONObject()))
        assertEquals(disabled, refusal("notificationManage", dismiss.put("notificationKey", posted.key)))
        assertEquals(
            disabled,
            refusal(
                "notificationManage",
                JSONObject().put("action", "snooze").put("notificationKey", posted.key)
                    .put("durationMilliseconds", 60_000),
            ),
        )
        assertEquals(
            disabled,
            refusal(
                "notificationManage",
                JSONObject().put("action", "reply").put("actionToken", "invented").put("text", "hi"),
            ),
        )
        // 4: the automation action.
        val action = DikcizAutomationEventBus.dispatchDirectActions(
            context, owner, "widget:invented",
            listOf(DikcizAutomationAction.NotificationControl("invented")),
        ).single()
        assertEquals(disabled, action.outcome)
        // 5-6: the data projections.
        val projected = projection("notifications")
        assertEquals("unavailable", projected.getString("state"))
        assertEquals(0, projected.getJSONArray("items").length())
        assertTrue(projection("muse").isNull("museNotificationsPending"))
        // 7: the state snapshot section.
        val section = snapshotSection()
        assertFalse(section.getBoolean("available"))
        assertEquals(disabled, section.getString("reason"))
        assertFalse(section.has("count"))
        // 8: events, live and delivery-time check, and retained replay.
        service.get().onNotificationRemoved(posted)
        assertEquals(emptyList<DikcizAutomationEvent>(), delivered())
        notificationEvents.forEach { type ->
            val event = DikcizAutomationEvent(
                type = type,
                source = "notification:$PHONE_APP",
                timestampMilliseconds = 1,
                coalescingKey = "k",
                payload = JSONObject().put("packageName", PHONE_APP),
            )
            assertFalse("$type delivered", DikcizAutomationEventAccess.mayDeliver(owner, event, emptySet()))
            try {
                replay(type)
                fail("$type replayed")
            } catch (exception: DikcizAutomationRequestException) {
                assertEquals(disabled, exception.code)
            }
        }
        // 9: the ranking signal frecencyExplain reads back records nothing.
        assertTrue(DikcizFrecencySignals.read(context, 30).getValue("notifications").isEmpty())
    }

    @Test
    fun theSameRoutesAnswerOnceAutomationIsAllowed() {
        allowAutomation()
        val posted = post()
        assertEquals(1, run("notificationsList", JSONObject()).getJSONArray("items").length())
        assertEquals(1, run(DikcizPrivileged.TYPE_NOTIFICATIONS_IMPORTANT, JSONObject()).getInt("count"))
        assertEquals("available", projection("notifications").getString("state"))
        assertEquals(1, snapshotSection().getInt("count"))
        assertEquals(listOf(DikcizAutomationEventType.NotificationPosted), delivered().map { it.type })
        notificationEvents.forEach(::replay)
        assertEquals(setOf(PHONE_APP), DikcizFrecencySignals.read(context, 30).getValue("notifications").keys)
        assertEquals("submitted", run("notificationManage", dismiss.put("notificationKey", posted.key)).getString("state"))
    }

    /** A new notification command or event type must be added above before this passes again. */
    @Test
    fun theEnumerationIsComplete() {
        assertEquals(
            setOf("notificationsList", "notificationManage", DikcizPrivileged.TYPE_NOTIFICATIONS_IMPORTANT),
            DikcizPrivilegedCommands.FEATURE_COMMANDS.getValue(DikcizPrivileged.FEATURE_NOTIFICATION),
        )
        assertEquals(
            notificationEvents,
            DikcizAutomationEventType.entries.filter {
                DikcizAutomationEventAccess.gateFeature(it) == DikcizPrivileged.FEATURE_NOTIFICATION
            },
        )
        val readers = sources().filter { file ->
            "currentNotifications()" in file.readText()
        }.map { it.name }.toSortedSet()
        assertEquals(
            sortedSetOf(
                "DikcizDataSurfaceCommands.kt",
                "DikcizNativeData.kt",
                "DikcizNotificationAccess.kt",
                "DikcizNotificationActionRegistry.kt",
                "DikcizNotificationControl.kt",
                "DikcizNotificationListenerService.kt",
                "DikcizStateSnapshot.kt",
            ),
            readers,
        )
    }

    /** DotStore stays in memory: only the drawing side and the listener touch it, and neither can write. */
    @Test
    fun theDotStoreNeverReachesAFileLogOrBackup() {
        val users = sources().filter { "DikcizDotStore" in it.readText() }.map { it.name }.toSortedSet()
        assertEquals(sortedSetOf("DikcizDotStore.kt", "DikcizDots.kt"), users)
        val writers = Regex("java\\.io|SharedPreferences|DikcizLogger|logger|android\\.util\\.Log|JSONObject|Backup\\w*\\(")
        sources().filter { it.name in users }.forEach { file ->
            assertEquals(file.name, emptyList<String>(), writers.findAll(file.readText()).map { it.value }.toList())
        }
        val marked = "example.invented.dotmarker"
        post(marked)
        assertTrue(DikcizDotStore.has(DikcizDotApp(marked, 0)))
        val roots = listOfNotNull(
            context.filesDir.parentFile,
            context.getExternalFilesDir(null),
            android.os.Environment.getExternalStorageDirectory(),
        )
        val leaked = roots.flatMap { it.walkTopDown().filter(File::isFile).toList() }
            .filter { marked in it.readBytes().toString(Charsets.ISO_8859_1) }
        assertEquals(emptyList<File>(), leaked)
        assertFalse(org.robolectric.shadows.ShadowLog.getLogs().any { marked in it.msg.orEmpty() })
    }

    /** The screen words and picture automation gets carry no trace of a dot. */
    @Test
    fun automationReadsNoDotInDescriptions() {
        val tile = TextView(context).apply { contentDescription = "Aurora Notes" }
        post()
        DikcizDots.bind(tile, listOf(DikcizDotApp(PHONE_APP, 0)))
        assertEquals("Aurora Notes, has notifications", tile.contentDescription.toString())
        assertEquals("Aurora Notes", DikcizDots.automationDescription(tile))
        assertEquals("Aurora Notes", DikcizDots.withoutSpokenDot(tile.contentDescription))
        assertNull(DikcizDots.withoutSpokenDot(null))
    }

    /**
     * The accessibility tree carries what TalkBack hears. Every way automation reads that tree, run against a
     * dotted tile's own node, is told the name alone.
     */
    @Test
    fun theAccessibilitySnapshotsReadNoDot() {
        val tile = TextView(context).apply { contentDescription = "Aurora Notes" }
        post()
        DikcizDots.bind(tile, listOf(DikcizDotApp(PHONE_APP, 0)))
        // The node Android builds for that view. Robolectric fills none in by itself.
        val node = AccessibilityNodeInfo(tile).apply {
            contentDescription = tile.contentDescription
            // The compact view keeps only what can be seen and pressed.
            isVisibleToUser = true
            isClickable = true
        }
        // What TalkBack is told: without this the assertions below would prove nothing.
        assertEquals("Aurora Notes, has notifications", node.contentDescription.toString())
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(accessibility = DikcizPrivileged.GateState(enabled = true, epoch = 0)),
        )
        val reader = Robolectric.buildService(DikcizAccessibilityAutomationService::class.java).create()
        Shadows.shadowOf(reader.get()).setRootInActiveWindow(node)
        DikcizAccessibilityAutomation.connect(reader.get())
        try {
            val full = DikcizAccessibilityAutomation.snapshot(actor = owner)
            val nodes = full.getJSONArray("nodes")
            assertEquals(
                listOf("Aurora Notes"),
                (0 until nodes.length()).map { nodes.getJSONObject(it).getString("contentDescription") },
            )
            assertFalse(full.toString(), "has notifications" in full.toString())
            val compact = DikcizAccessibilityAutomation.compactSnapshot(actor = owner).toString()
            assertTrue(compact, "Aurora Notes" in compact)
            assertFalse(compact, "has notifications" in compact)
        } finally {
            DikcizAccessibilityAutomation.disconnect(reader.get())
        }
    }

    private fun sources(): List<File> = File("src/dikciz/kotlin/org/fossify/home/dikciz")
        .walkTopDown().filter { it.extension == "kt" }.toList()
        .also { check(it.size > 100) { "sources not found from ${File("").absolutePath}" } }
}
