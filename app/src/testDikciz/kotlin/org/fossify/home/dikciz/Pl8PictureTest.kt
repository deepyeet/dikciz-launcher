package org.fossify.home.dikciz

import android.app.AppOpsManager
import android.os.Looper
import android.os.Process
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import java.io.File
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiPage
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.ui.scenes.UiScenes
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowEnvironment

/**
 * PL-8 pictures: the Power group with Power mode off and the rows that move to About meanwhile, the two
 * confirmation sheets, the screens of a new (private storage) install's introduction, the Home app card, the backup
 * screens and the Access cards. Invented
 * apps only (P-11); zero UiAudit findings permitted.
 */
@RunWith(RobolectricTestRunner::class)
class Pl8PictureTest : UiStageTest() {

    private val opened = mutableListOf<DikcizHomeActivity>()

    @Before
    fun sharedStorage() {
        // Android always has an external directory; Robolectric only once one is added.
        ShadowEnvironment.addExternalDir("shared")
        // A new install does not hold file access.
        Shadows.shadowOf(RuntimeEnvironment.getApplication().getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage",
            Process.myUid(),
            RuntimeEnvironment.getApplication().packageName,
            AppOpsManager.MODE_IGNORED,
        )
    }

    @After
    fun restoreGlobals() {
        opened.forEach { it.activeDialog?.dismiss() }
        opened.clear()
        idle()
        DikcizWalkthroughRestore.picked = null
        DikcizIntroduction.reset()
        context.deleteSharedPreferences("walkthrough")
        UiHomeScenes.reset()
        applyFontScale(1.0f)
    }

    @Test
    fun powerGroupOffLight() = settings("111-settings-power-off-light", SettingsScreenId.POWER_AUTOMATION, UiMode.Light)

    @Test
    fun powerGroupOffDark() = settings("112-settings-power-off-dark", SettingsScreenId.POWER_AUTOMATION, UiMode.Dark)

    @Test
    fun aboutWhilePowerOffLight() = settings("113-settings-about-power-off-light", SettingsScreenId.ABOUT, UiMode.Light)

    @Test
    fun turnOnSheetLight() = sheet("114-power-turn-on-light", UiMode.Light, powerOn = false) {
        confirmPowerMode(true) {}
    }

    @Test
    fun turnOffSheetDark() = sheet("115-power-turn-off-dark", UiMode.Dark, powerOn = true) {
        confirmPowerMode(false) {}
    }

    /** The question behind a shortcut tile that would open an access gate. */
    @Test
    fun shortcutTurnOnLight() = gateQuestion("204-shortcut-turn-on-light", UiMode.Light)

    @Test
    fun shortcutTurnOnDark() = gateQuestion("205-shortcut-turn-on-dark", UiMode.Dark)

    @Test
    fun adoptLight() = walkthrough("116-first-run-adopt-light", UiMode.Light, WalkthroughState.Adopt)

    @Test
    fun adoptDarkFont20() = walkthrough("117-first-run-adopt-font-2-0", UiMode.Dark, WalkthroughState.Adopt, 2.0f)

    @Test
    fun restoreFileDark() = walkthrough("118-first-run-restore-dark", UiMode.Dark, WalkthroughState.Restore)

    @Test
    fun restoreFileLightFont13() =
        walkthrough("119-first-run-restore-font-1-3", UiMode.Light, WalkthroughState.Restore, 1.3f)

    @Test
    fun welcomeLight() = walkthrough("120-first-run-welcome-light", UiMode.Light, WalkthroughState.Welcome)

    @Test
    fun welcomeDark() = walkthrough("121-first-run-welcome-dark", UiMode.Dark, WalkthroughState.Welcome)

    @Test
    fun welcomeLightFont13() =
        walkthrough("122-first-run-welcome-font-1-3", UiMode.Light, WalkthroughState.Welcome, 1.3f)

    @Test
    fun welcomeDarkFont20() =
        walkthrough("123-first-run-welcome-font-2-0", UiMode.Dark, WalkthroughState.Welcome, 2.0f)

    @Test
    fun homeAppLight() = walkthrough("124-first-run-home-app-light", UiMode.Light, WalkthroughState.HomeApp)

    @Test
    fun homeAppDark() = walkthrough("125-first-run-home-app-dark", UiMode.Dark, WalkthroughState.HomeApp)

    @Test
    fun searchLight() = search("126-first-run-search-light", UiMode.Light)

    @Test
    fun searchDark() = search("127-first-run-search-dark", UiMode.Dark)

    @Test
    fun lookLight() = look("128-first-run-look-light", UiMode.Light)

    @Test
    fun lookDark() = look("129-first-run-look-dark", UiMode.Dark)

    @Test
    fun groupingLight() = walkthrough("227-first-run-grouping-light", UiMode.Light, WalkthroughState.Taxonomy)

    @Test
    fun groupingDark() = walkthrough("228-first-run-grouping-dark", UiMode.Dark, WalkthroughState.Taxonomy)

    @Test
    fun groupingLightFont13() =
        walkthrough("229-first-run-grouping-font-1-3", UiMode.Light, WalkthroughState.Taxonomy, 1.3f)

    @Test
    fun groupingDarkFont20() =
        walkthrough("230-first-run-grouping-font-2-0", UiMode.Dark, WalkthroughState.Taxonomy, 2.0f)

    @Test
    fun checklistDark() = walkthrough("130-first-run-checklist-dark", UiMode.Dark, WalkthroughState.Checklist)

    @Test
    fun moreThemesDark() = dialog("133-first-run-more-themes-dark", UiMode.Dark, 1.0f) {
        renderWalkthrough(WalkthroughState.Style)
        idle()
        textViews(checkNotNull(activeDialog?.window).decorView)
            .single { it.text.toString() == getString(R.string.dikciz_intro_more_themes) }
            .performClick()
    }

    @Test
    fun backupListLight() = backups("134-backup-list-light", UiMode.Light) { showBackupPage() }

    @Test
    fun backupListDark() = backups("135-backup-list-dark", UiMode.Dark) { showBackupPage() }

    @Test
    fun backupCreateLight() = backups("136-backup-create-light", UiMode.Light) { showBackupCreatePage() }

    @Test
    fun backupCreateDark() = backups("137-backup-create-dark", UiMode.Dark) { showBackupCreatePage() }

    @Test
    fun backupCreateLightFont13() =
        backups("138-backup-create-font-1-3", UiMode.Light, 1.3f) { showBackupCreatePage() }

    @Test
    fun backupCreateDarkFont20() =
        backups("139-backup-create-font-2-0", UiMode.Dark, 2.0f) { showBackupCreatePage() }

    @Test
    fun restoreContentsLight() = backups("140-backup-contents-light", UiMode.Light) { showContents() }

    @Test
    fun restoreContentsDark() = backups("141-backup-contents-dark", UiMode.Dark) { showContents() }

    @Test
    fun restoreChecklistLight() = backups("142-backup-checklist-light", UiMode.Light) {
        showBackupChecklistPage(
            JSONObject().put("reconnectWidgets", 1).put("checklist", reEnrolments()),
        )
    }

    @Test
    fun accessCardsLight() = accessCards("143-access-cards-light", UiMode.Light)

    @Test
    fun accessCardsDark() = accessCards("144-access-cards-dark", UiMode.Dark)

    @Test
    fun accessCardsDarkFont20() = accessCards("145-access-cards-font-2-0", UiMode.Dark, 2.0f)

    private fun reEnrolments() = DikcizBackupManifest.checklist(
        listOf(DikcizBackupManifest.Entry("bridges", 2), DikcizBackupManifest.Entry("dataSurface", 1)),
    )

    private fun DikcizHomeActivity.showContents() = showBackupContentsPage(
        JSONObject()
            .put("version", 3)
            .put("madeAt", NOON)
            .put("preset", "full")
            .put("pages", 3)
            .put("widgets", 5)
            .put("appVersion", "0.115.0")
            .put("apps", JSONArray(listOf("com.example.tidewater", "com.example.lantern")))
            .put("reconnectWidgets", 1)
            .put("checklist", reEnrolments())
            .put("includesHistory", true)
            .put("historyFiles", 4)
            .put("targetHasHistory", true),
    )

    /** A private install with two kept backups: one made here, one that was never opened. */
    private fun backups(name: String, mode: UiMode, fontScale: Float = 1.0f, show: DikcizHomeActivity.() -> Unit) {
        DikcizInstallState.preferences(context).edit()
            .putString("storagePlace", DikcizStoragePlace.Private.key)
            .commit()
        val directory = DikcizBackups.archiveDirectory(context).apply {
            deleteRecursively()
            mkdirs()
        }
        fun kept(file: String, bytes: Int, date: Long) = File(directory, file).apply {
            writeBytes(ByteArray(bytes))
            setLastModified(date)
        }
        val made = kept("b.dikciz-backup", 412_000, NOON)
        kept("a.dikciz-backup", 98_000, NOON - 40 * DAY)
        DikcizBackupIndex.recordMade(
            context.filesDir, made, DikcizBackupIndex.Details(NOON, "full", "0.115.0", 3, 12, true),
        )
        applyFontScale(fontScale)
        dialog(name, mode, fontScale, show)
    }

    private fun accessCards(name: String, mode: UiMode, fontScale: Float = 1.0f) {
        DikcizInstallState.preferences(context).edit()
            .putString("storagePlace", DikcizStoragePlace.Private.key)
            .commit()
        // The home scene installs the palette the Access screen paints with.
        UiHomeScenes.build(context, UiHomeScene(mode = mode))
        idle()
        applyFontScale(fontScale)
        val activity = Robolectric.buildActivity(DikcizDeviceAccessActivity::class.java).setup().get()
        idle()
        val root = activity.findViewById<View>(R.id.dikciz_device_access_root)
        (root.parent as ViewGroup).removeView(root)
        capture(name, root, fontScale = fontScale)
        audit(root)
    }

    private fun textViews(view: View): List<TextView> = listOfNotNull(view as? TextView) +
        ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { textViews(group.getChildAt(it)) } }
            ?: emptyList())

    @Test
    fun homeAppCardLight() = card("131-home-app-card-light", UiMode.Light)

    @Test
    fun homeAppCardDark() = card("132-home-app-card-dark", UiMode.Dark)

    /** The reminder over Home, three days after an introduction that ended without the Home role. */
    private fun card(name: String, mode: UiMode) {
        val root = UiHomeScenes.build(
            context,
            UiHomeScene(
                mode = mode,
                after = { activity ->
                    DikcizWalkthroughStore.preferences(activity).edit().putLong("homeSince", 0).commit()
                    activity.showHomeAppNoticeIfDue()
                    idle()
                },
            ),
        )
        idle()
        capture(name, root)
    }

    private fun search(name: String, mode: UiMode) = dialog(name, mode, 1.0f) {
        DikcizIntroduction.searchDraft = checkNotNull(DikcizTrySearch.pick(launchableApps())).typed
        renderWalkthrough(WalkthroughState.Demo)
    }

    /** The tile matching the picture's own mode is the marked one. */
    private fun look(name: String, mode: UiMode) = dialog(name, mode, 1.0f) {
        DikcizWalkthroughStore.persistLookMode(this, mode)
        renderWalkthrough(WalkthroughState.Style)
    }

    private fun settings(name: String, screen: SettingsScreenId, mode: UiMode) {
        DikcizInstallState.setPowerOn(context, false)
        val view = UiScenes.settings(context = context, screen = screen, mode = mode)
        capture(name, view)
        audit(view)
    }

    private fun sheet(name: String, mode: UiMode, powerOn: Boolean, show: DikcizHomeActivity.() -> Unit) {
        DikcizInstallState.setPowerOn(context, powerOn)
        dialog(name, mode, 1.0f, show)
    }

    private fun gateQuestion(name: String, mode: UiMode) = sheet(name, mode, powerOn = true) {
        askedBeforeGateOpens(
            DikcizDockToggleController(this, { remoteAccessAuth.status() }, {}, { false }, {}),
            DikcizDockToggle.Shizuku,
        ) {}
    }

    private fun walkthrough(name: String, mode: UiMode, state: WalkthroughState, fontScale: Float = 1.0f) {
        DikcizInstallState.preferences(context).edit()
            .putString("storagePlace", DikcizStoragePlace.Private.key)
            .commit()
        applyFontScale(fontScale)
        dialog(name, mode, fontScale) { renderWalkthrough(state) }
    }

    private fun dialog(name: String, mode: UiMode, fontScale: Float, show: DikcizHomeActivity.() -> Unit) {
        var shown: DikcizHomeActivity? = null
        UiHomeScenes.build(
            context,
            UiHomeScene(
                mode = mode,
                after = { activity ->
                    shown = activity
                    opened.add(activity)
                    activity.show()
                },
            ),
        )
        idle()
        val activity = checkNotNull(shown)
        val content = checkNotNull(activity.activeDialog?.window).findViewById<ViewGroup>(android.R.id.content)
        val panel = content.getChildAt(0)
        content.removeView(panel)
        val frame = FrameLayout(context).apply {
            setBackgroundColor(UiTheme.current.surface)
            // A sheet's dialog is as tall as its content; an introduction page fills the screen.
            val fullScreen = activity.activeDialog is UiPage
            addView(
                panel,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    if (fullScreen) FrameLayout.LayoutParams.MATCH_PARENT else FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL,
                ),
            )
        }
        capture(name, frame, fontScale = fontScale)
        audit(frame)
    }

    private fun audit(view: View) = assertEquals(
        "",
        UiAudit.audit(view)
            .map { it.key() }
            // Scrolling content extends past the viewport bottom.
            .filterNot { it.startsWith("r7|") && "ScrollView" in it }
            .joinToString("\n"),
    )

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idle()

    private companion object {
        const val DAY = 86_400_000L
        const val NOON = UiStageTest.FIXED_NOW_MS + DAY / 2
    }
}
