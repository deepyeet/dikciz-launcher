package org.fossify.home.dikciz

import android.app.AlertDialog
import android.app.Notification
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.os.Looper
import android.os.Process
import android.os.UserManager
import android.widget.TextView
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * PL-9.1 notification dots: what counts, work apart from personal, off forgets, the setting asks first and writes
 * nothing until then, and a configuration that never turned dots on reads and writes exactly as before.
 */
@RunWith(RobolectricTestRunner::class)
class Pl9NotificationDotsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val personal = DikcizDotApp("example.invented.app0", 0)
    private val work = DikcizDotApp("example.invented.app0", 10)

    @Before
    fun fresh() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizDots.resetForTest()
    }

    @After
    fun restore() {
        DikcizDots.resetForTest()
        UiHomeScenes.reset()
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))

    private fun notice(
        packageName: String,
        flags: Int = 0,
        canShowBadge: Boolean = true,
        serial: Long = 0,
    ) = DikcizDotNotice(DikcizDotApp(packageName, serial), flags, canShowBadge)

    @Test
    fun ongoingGroupHeadersAndDotlessChannelsDoNotCount() {
        val dotted = dikcizDottedApps(
            listOf(
                notice("plain"),
                notice("auto.cancel", Notification.FLAG_AUTO_CANCEL),
                notice("group.child", Notification.FLAG_GROUP_SUMMARY.inv() and Notification.FLAG_LOCAL_ONLY),
                notice("ongoing", Notification.FLAG_ONGOING_EVENT),
                notice("service", Notification.FLAG_FOREGROUND_SERVICE),
                notice("summary", Notification.FLAG_GROUP_SUMMARY),
                notice("no.badge", canShowBadge = false),
            ),
        )
        assertEquals(setOf("plain", "auto.cancel", "group.child"), dotted.map { it.packageName }.toSet())
    }

    @Test
    fun oneCountingNotificationIsEnoughBesideAnOngoingOne() {
        val dotted = dikcizDottedApps(listOf(notice("player", Notification.FLAG_ONGOING_EVENT), notice("player")))
        assertEquals(setOf(DikcizDotApp("player", 0)), dotted)
    }

    @Test
    fun workAndPersonalCopiesAreApart() {
        DikcizDotStore.replace(dikcizDottedApps(listOf(notice(work.packageName, serial = 10))))
        assertTrue(DikcizDotStore.has(work))
        assertFalse(DikcizDotStore.has(personal))
        assertEquals(work, AppTargetKey.parse("${work.packageName}/.Main")!!.copy(userSerialNumber = 10).dotApp)
    }

    @Test
    fun theListenersProfileSerialIsTheDrawersTargetSerial() {
        // The listener keys a notification's profile the same way app targets are keyed.
        assertEquals(0L, AppShortcutFetcher.canonicalSerialFor(context, Process.myUserHandle()))
        val users = context.getSystemService(UserManager::class.java)
        Shadows.shadowOf(users).addProfile(0, 10, "Work", 0)
        val profile = android.os.UserHandle.getUserHandleForUid(10 * 100_000 + 10_001)
        assertEquals(
            users.getSerialNumberForUser(profile),
            AppShortcutFetcher.canonicalSerialFor(context, profile),
        )
        assertTrue(users.getSerialNumberForUser(profile) != 0L)
    }

    @Test
    fun offForgetsEveryDotAndStopsReading() {
        var reads = 0
        DikcizDots.connect {
            reads++
            setOf(personal)
        }
        DikcizDots.changed()
        idle()
        assertEquals("nothing is read while dots are off", 0, reads)
        assertTrue(DikcizDotStore.isEmpty())

        DikcizDots.setEnabled(true)
        assertEquals(1, reads)
        assertTrue(DikcizDotStore.has(personal))
        repeat(5) { DikcizDots.changed() }
        idle()
        assertEquals("a burst is one read", 2, reads)

        DikcizDots.changed()
        DikcizDots.setEnabled(false)
        idle()
        DikcizDots.changed()
        idle()
        assertEquals(2, reads)
        assertTrue(DikcizDotStore.isEmpty())
    }

    @Test
    fun aDisconnectedListenerLeavesNoDot() {
        DikcizDots.connect { setOf(personal) }
        DikcizDots.setEnabled(true)
        DikcizDots.disconnect()
        assertTrue(DikcizDotStore.isEmpty())
    }

    @Test
    fun aDescriptionGainsAndLosesTheWordsOnce() {
        val tile = TextView(context).apply { contentDescription = "Aurora Notes" }
        var dotted = setOf(personal)
        DikcizDots.connect { dotted }
        DikcizDots.setEnabled(true)
        DikcizDots.bind(tile, listOf(personal))
        DikcizDots.bind(tile, listOf(personal))
        assertEquals("Aurora Notes, has notifications", tile.contentDescription.toString())
        dotted = emptySet()
        DikcizDots.changed()
        idle()
        assertEquals("Aurora Notes", tile.contentDescription.toString())
        // A reused view that was renamed keeps its new name.
        dotted = setOf(personal)
        tile.contentDescription = "Bistro Map"
        DikcizDots.changed()
        idle()
        assertEquals("Bistro Map, has notifications", tile.contentDescription.toString())
    }

    private fun setSuspended(packageName: String, suspended: Boolean) {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        Shadows.shadowOf(launcherApps).addApplicationInfo(
            Process.myUserHandle(),
            packageName,
            ApplicationInfo().apply {
                this.packageName = packageName
                flags = if (suspended) ApplicationInfo.FLAG_SUSPENDED else 0
            },
        )
        DikcizAppState.forget(packageName)
    }

    /** A view that is already dotted can be paused and resumed under it, without being built again. */
    @Test
    fun aDottedViewThatIsPausedKeepsTheDotWordsLastAndAutomationWithoutThem() {
        val tile = TextView(context).apply { contentDescription = "Aurora Notes" }
        var dotted = setOf(personal)
        DikcizDots.connect { dotted }
        DikcizDots.setEnabled(true)
        DikcizDots.bind(tile, listOf(personal))

        fun refresh(next: Set<DikcizDotApp>) {
            dotted = next
            DikcizDots.changed()
            idle()
        }
        fun assertWords(heard: String, automation: String) {
            assertEquals(heard, tile.contentDescription.toString())
            assertEquals(automation, DikcizDots.automationDescription(tile))
            assertEquals(automation, DikcizDots.withoutSpokenDot(tile.contentDescription))
        }
        try {
            setSuspended(personal.packageName, true)
            // Any change to the set redraws every host, this one included.
            refresh(setOf(personal, work))
            assertWords("Aurora Notes, paused, has notifications", "Aurora Notes, paused")
            refresh(setOf(personal))
            assertWords("Aurora Notes, paused, has notifications", "Aurora Notes, paused")
            refresh(emptySet())
            assertWords("Aurora Notes, paused", "Aurora Notes, paused")
            refresh(setOf(personal))
            assertWords("Aurora Notes, paused, has notifications", "Aurora Notes, paused")
            setSuspended(personal.packageName, false)
            refresh(setOf(personal, work))
            assertWords("Aurora Notes, has notifications", "Aurora Notes")
            refresh(emptySet())
            assertWords("Aurora Notes", "Aurora Notes")
        } finally {
            setSuspended(personal.packageName, false)
        }
    }

    @Test
    fun aConfigurationThatNeverTurnedDotsOnIsUnchanged() {
        with(DikcizChromeCodec) {
            val parsed = DikcizChromeConfiguration()
            assertFalse(parsed.notificationDots)
            val written = parsed.toJson()
            assertFalse(written.has("notificationDots"))
            val on = parsed.copy(notificationDots = true).toJson()
            assertTrue(on.getBoolean("notificationDots"))
            on.remove("notificationDots")
            assertEquals("nothing else moved", written.toString(), on.toString())
            assertFalse(parsed.toResultJson(usageAccessAvailable = true).getBoolean("notificationDots"))
        }
    }

    @Test
    fun theChromeToolsNameTheSwitch() {
        val tools = DikcizMcpControlPlane.toolCatalogue().getJSONArray("tools")
        val byName = (0 until tools.length()).map { tools.getJSONObject(it) }.associateBy { it.getString("name") }
        val field = byName.getValue("frecency_chrome_set").getJSONObject("inputSchema")
            .getJSONObject("properties").getJSONObject("notificationDots")
        assertEquals("boolean", field.getString("type"))
        assertTrue("notificationDots" in byName.getValue("frecency_chrome_get").getString("description"))
    }

    /** [block] runs while Home is still on screen. */
    private fun atHome(block: DikcizHomeActivity.() -> Unit) {
        var ran = false
        UiHomeScenes.build(
            context,
            UiHomeScene(
                after = { activity ->
                    activity.block()
                    activity.activeDialog?.dismiss()
                    ran = true
                },
            ),
        )
        assertTrue(ran)
    }

    private fun DikcizHomeActivity.openDotsRow() {
        settingsHost().open(SettingsScreenId.HOME_GRID)
        idle()
        checkNotNull(automationViews[NOTIFICATION_DOTS_ROW]) { "no dots row" }.performClick()
        idle()
    }

    private fun DikcizHomeActivity.fileText(): String =
        homeConfigStore.configurationFile.takeIf { it.isFile }?.readText().orEmpty()

    @Test
    fun turningDotsOnAsksFirstAndCancelWritesNothing() = atHome {
        assertTrue(updateConfiguration { it })
        val before = fileText()
        openDotsRow()
        val dialog = activeDialog as AlertDialog
        val message = dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()
        assertEquals(context.getString(R.string.dikciz_dots_on_body), message)
        assertFalse(homeConfiguration!!.chrome.notificationDots)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        assertFalse(homeConfiguration!!.chrome.notificationDots)
        assertEquals(before, fileText())
        assertNull(Shadows.shadowOf(this).nextStartedActivity)
    }

    @Test
    fun confirmingTurnsDotsOnAndOpensAndroidsNotificationAccess() = atHome {
        openDotsRow()
        checkNotNull(automationViews["settings:notification-dots:turn-on"]).performClick()
        idle()
        assertTrue(homeConfiguration!!.chrome.notificationDots)
        assertTrue(fileText().contains("notificationDots"))
        assertTrue(DikcizDots.enabled)
        assertEquals(
            DikcizDeviceAccess.settingsIntent(this, DikcizDeviceAccessRequirement.NotificationListener)!!.action,
            checkNotNull(Shadows.shadowOf(this).nextStartedActivity).action,
        )

        // Off again: no question, forgotten at once.
        checkNotNull(automationViews[NOTIFICATION_DOTS_ROW]).performClick()
        idle()
        assertFalse(homeConfiguration!!.chrome.notificationDots)
        assertFalse(fileText().contains("notificationDots"))
        assertFalse(DikcizDots.enabled)
    }

    /** The Frequent widget's own entries name their app, or a dot could never reach them. */
    @Test
    fun frequentEntriesNameTheirApp() = atHome {
        val pkg = "example.invented.app4"
        val plan = DikcizDynamicFrequent.Plan(
            widgets = mapOf(
                "frequent" to DikcizDynamicFrequent.WidgetPlan(
                    cells = listOf(DikcizDynamicFrequent.Cell(pkg, null, null)),
                    countedChanges = 0,
                    changedCells = emptySet(),
                ),
            ),
            frequentState = emptyMap(),
        )
        val planned = frequentEntriesFor(plan).getValue("frequent").single()
        assertEquals(DikcizDotApp(pkg, 0), planned.application?.targetKey()?.dotApp)
        val widget = SuggestionsHomeWidget(
            id = "frequent",
            title = "Frequent",
            enabled = true,
            cell = DikcizGridRectangle(0, 0, 8, 3),
        )
        // The first day picks role handlers: make an invented app the alarm clock.
        Shadows.shadowOf(context.packageManager).addIntentFilterForActivity(
            android.content.ComponentName("example.invented.app5", "example.invented.app5.Main"),
            android.content.IntentFilter(android.provider.AlarmClock.ACTION_SHOW_ALARMS).apply {
                addCategory(android.content.Intent.CATEGORY_DEFAULT)
            },
        )
        val firstDay = firstDaySuggestionEntries(widget, capacity = 8, blocked = emptySet())
        assertTrue(firstDay.isNotEmpty())
        assertTrue(firstDay.all { it.application != null })
    }
}
