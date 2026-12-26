package org.fossify.home.dikciz

import android.app.AppOpsManager
import android.os.Looper
import android.os.Process
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiPage
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.ui.scenes.UiScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowEnvironment

/**
 * PL-8 pictures: the Power group with Power mode off and the rows that move to About meanwhile, the two
 * confirmation sheets, the screens of a new (private storage) install's introduction and the Home app card. Invented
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
    fun checklistDark() = walkthrough("130-first-run-checklist-dark", UiMode.Dark, WalkthroughState.Checklist)

    @Test
    fun moreThemesDark() = dialog("133-first-run-more-themes-dark", UiMode.Dark, 1.0f) {
        renderWalkthrough(WalkthroughState.Style)
        idle()
        textViews(checkNotNull(activeDialog?.window).decorView)
            .single { it.text.toString() == getString(R.string.dikciz_intro_more_themes) }
            .performClick()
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
}
