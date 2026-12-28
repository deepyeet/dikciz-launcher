package org.fossify.home.dikciz

import android.app.role.RoleManager
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiPage
import org.fossify.home.dikciz.ui.UiChoice
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** PL-8 8.3 (the introduction), 8.4 (the Home app) and 8.7 (the introduction again). Invented apps only (P-11). */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [Pl8QuietFileObserver::class])
class Pl8IntroductionTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var device: Pl8Device
    private val context get() = device.application
    private var clock = 1_000_000L
    private val originalNow = DikcizHomeReminder.now

    @Before
    fun setUp() {
        device = Pl8Device()
        device.wipeToFreshInstall()
        DikcizHomeReminder.now = { clock }
        val roles = Shadows.shadowOf(context.getSystemService(RoleManager::class.java))
        roles.addAvailableRole(RoleManager.ROLE_HOME)
    }

    @After
    fun tearDown() {
        DikcizHomeReminder.now = originalNow
        DikcizIntroduction.reset()
        device.close()
    }

    // --- the order and its one write ------------------------------

    @Test
    fun theStepsWriteTheHomeOnceAtTheEnd() {
        UiHomeScenes.registerInventedApps()
        val activity = device.relaunch()
        assertStep(activity, "Welcome to Frecency", "Step 1 of 5")
        assertNull("Welcome asks for nothing", Shadows.shadowOf(activity).lastRequestedPermission)
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)

        click(activity, R.string.dikciz_p4_walkthrough_start_fresh)
        assertStep(activity, "Make Frecency your Home app", "Step 2 of 5")
        click(activity, R.string.dikciz_intro_home_later)
        assertStep(activity, "Search forgives typos", "Step 3 of 5")
        click(activity, R.string.dikciz_intro_next)
        assertStep(activity, "Choose a look", "Step 4 of 5")
        assertFalse("nothing about usage data", texts(activity).contains("usage", ignoreCase = true))
        // The starter's own theme is dark, so Dark is what is marked until something else is chosen.
        clickTile(activity, R.string.dikciz_settings_appearance_mode_light)
        assertFalse("no Home before the introduction ends", device.privateConfig.exists())

        click(activity, R.string.dikciz_intro_next)
        assertStep(activity, "Group your apps", "Step 5 of 5")
        assertFalse("no Home before the introduction ends", device.privateConfig.exists())

        click(activity, R.string.dikciz_p4_walkthrough_done)

        assertEquals("done", progress())
        val written = HomeConfigStore(context).loadOrCreate()
        assertEquals(UiMode.Light, written.appearance.mode)
        assertEquals(DikcizTaxonomyAxis.Purpose, written.drawerOrganization.taxonomyAxis)
        assertEquals(DrawerBrowseMode.Grouped, written.categoryOrganization.drawerBrowseMode)
        assertNull("choices are dropped once written", DikcizWalkthroughStore.lookMode(context))
    }

    @Test
    fun aThemeFromMoreThemesGoesIntoThatOneWrite() {
        val activity = openStep(WalkthroughState.Style)

        click(activity, R.string.dikciz_intro_more_themes)
        views(activity).single {
            it.isClickable && it.contentDescription?.toString()?.contains("Slate") == true
        }.performClick()
        device.idle()
        click(activity, R.string.dikciz_settings_theme_use)
        assertStep(activity, "Choose a look", "Step 3 of 4")
        assertFalse(device.privateConfig.exists())
        click(activity, R.string.dikciz_intro_next)
        click(activity, R.string.dikciz_p4_walkthrough_done)

        assertEquals("slate", HomeConfigStore(context).loadOrCreate().selectedThemeID)
    }

    @Test
    fun noCategoriesWritesAFlatAlphabeticalHome() {
        val activity = openStep(WalkthroughState.Taxonomy)

        clickOption(activity, R.string.dikciz_taxonomy_none)
        assertFalse("held, not written", device.privateConfig.exists())
        click(activity, R.string.dikciz_p4_walkthrough_done)

        val written = HomeConfigStore(context).loadOrCreate()
        assertEquals(DikcizTaxonomyAxis.None, written.drawerOrganization.taxonomyAxis)
        assertEquals(false, written.drawerOrganization.autoCategorizeNewApps)
        assertEquals(DrawerBrowseMode.Alphabetical, written.categoryOrganization.drawerBrowseMode)
        assertTrue(DikcizCategories.effective(written).isEmpty())
        assertNull(DikcizWalkthroughStore.taxonomy(context))
    }

    @Test
    fun aChosenGroupingSurvivesAKillAndGoesIntoTheOneWrite() {
        val activity = openStep(WalkthroughState.Taxonomy)
        clickOption(activity, R.string.dikciz_taxonomy_life_context)

        val again = device.relaunch()
        assertStep(again, "Group your apps", "Step 4 of 4")
        assertTrue(chosenOption(again).startsWith("Life context\n"))
        click(again, R.string.dikciz_p4_walkthrough_done)

        assertEquals(
            DikcizTaxonomyAxis.LifeContext,
            HomeConfigStore(context).loadOrCreate().drawerOrganization.taxonomyAxis,
        )
    }

    @Test
    fun skipTakesThePurposeGroupingWhateverWasTapped() {
        val activity = openStep(WalkthroughState.Taxonomy)
        clickOption(activity, R.string.dikciz_taxonomy_none)

        click(activity, R.string.dikciz_p4_walkthrough_skip)

        val written = HomeConfigStore(context).loadOrCreate()
        assertEquals(DikcizTaxonomyAxis.Purpose, written.drawerOrganization.taxonomyAxis)
        assertEquals(true, written.drawerOrganization.autoCategorizeNewApps)
        assertEquals(DrawerBrowseMode.Grouped, written.categoryOrganization.drawerBrowseMode)
    }

    @Test
    fun aMisspelledNameFindsItsAppWhileTyping() {
        UiHomeScenes.registerInventedApps()
        val activity = openStep(WalkthroughState.Demo)
        val demo = checkNotNull(DikcizTrySearch.pick(activity.launchableApps()))
        assertFalse(
            "it really is misspelled: ${demo.typed} in ${demo.app.label}",
            demo.app.label.contains(demo.typed, ignoreCase = true),
        )
        assertTrue(texts(activity), "“${demo.typed}”" in texts(activity))
        val field = views(activity).filterIsInstance<EditText>().single()
        assertTrue(rows(activity).isEmpty())

        field.setText(demo.typed)
        device.idle()

        assertTrue(rows(activity).first().contentDescription.startsWith(demo.app.label))
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi")
    fun theKeyboardPushesNextUpOnTheSearchStep() {
        UiHomeScenes.registerInventedApps()
        val activity = openStep(WalkthroughState.Demo)
        val demo = checkNotNull(DikcizTrySearch.pick(activity.launchableApps()))
        val page = page(activity)
        val root = checkNotNull(page.window).findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val field = views(activity).filterIsInstance<EditText>().single()
        val next = views(activity).filterIsInstance<TextView>()
            .single { it.text.toString() == activity.getString(R.string.dikciz_intro_next) }
        // As tall as the keyboard the emulator shows on this screen.
        ViewCompat.dispatchApplyWindowInsets(
            root,
            WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, KEYBOARD))
                .build(),
        )
        fun layOut() {
            root.measure(
                View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 320, 640)
        }
        layOut()
        field.requestFocus()
        field.setText(demo.typed)
        layOut()
        device.idle()

        // Where the view is drawn under the page's top left corner, scrolling included.
        fun bounds(view: View): Rect {
            val origin = IntArray(2).also(root::getLocationInWindow)
            val at = IntArray(2).also(view::getLocationInWindow)
            val left = at[0] - origin[0]
            val top = at[1] - origin[1]
            return Rect(left, top, left + view.width, top + view.height)
        }
        val verb = bounds(next)
        assertTrue("$verb", verb.height() >= 48)
        assertTrue("Next $verb is under the keyboard", verb.bottom <= 640 - KEYBOARD)
        assertFalse("Next scrolls away with the page", generateSequence(next.parent) { it.parent }.any { it === page.scrollView })
        val viewport = bounds(page.scrollView)
        listOf(field, rows(activity).first()).forEach { view ->
            val shown = bounds(view)
            assertTrue("$shown outside $viewport", shown.top >= viewport.top && shown.bottom <= viewport.bottom)
        }
    }

    @Test
    fun fewerThanFiveAppsLeavesTheSearchStepOut() {
        val activity = device.relaunch()
        assertTrue(activity.launchableApps().size < DikcizWalkthroughMachine.MINIMUM_APPS_FOR_DEMO)
        assertStep(activity, "Welcome to Frecency", "Step 1 of 4")

        click(activity, R.string.dikciz_p4_walkthrough_start_fresh)
        click(activity, R.string.dikciz_intro_home_later)

        assertStep(activity, "Choose a look", "Step 3 of 4")
        systemBack(activity)
        assertStep(activity, "Make Frecency your Home app", "Step 2 of 4")
    }

    @Test
    fun backWalksEveryStepAndStaysOnWelcome() {
        UiHomeScenes.registerInventedApps()
        val activity = openStep(WalkthroughState.Style)

        backArrow(activity)
        assertEquals("demo", progress())
        systemBack(activity)
        assertEquals("home-app", progress())
        backArrow(activity)
        assertEquals("welcome", progress())
        systemBack(activity)

        assertEquals("welcome", progress())
        assertTrue(activity.activeDialog!!.isShowing)
        assertFalse(device.privateConfig.exists())
        // A kill here still resumes on Welcome: going back left no Home behind.
        assertTrue(device.relaunch().maybeShowWalkthrough())
        assertEquals("welcome", progress())
    }

    @Test
    fun backFromTheAdoptAndRestoreScreensReturnsToWelcome() {
        val activity = device.relaunch()

        click(activity, R.string.dikciz_p4_walkthrough_adopt)
        systemBack(activity)
        assertEquals("welcome", progress())
        click(activity, R.string.dikciz_p4_walkthrough_restore)
        backArrow(activity)

        assertEquals("welcome", progress())
        assertFalse(device.privateConfig.exists())
    }

    @Test
    fun skipOnEveryScreenEndsItWithAHome() {
        for (state in listOf(
            WalkthroughState.Welcome,
            WalkthroughState.Restore,
            WalkthroughState.Adopt,
            WalkthroughState.HomeApp,
            WalkthroughState.Demo,
            WalkthroughState.Style,
        )) {
            UiHomeScenes.registerInventedApps()
            device.wipeToFreshInstall()
            val activity = openStep(state)

            click(activity, R.string.dikciz_p4_walkthrough_skip)

            assertEquals("$state", "done", progress())
            assertTrue("$state", device.privateConfig.isFile)
        }
    }

    @Test
    fun theGreyedSwitchStepsOpenOnTheAdoptScreenNotOverIt() {
        val activity = openStep(WalkthroughState.Adopt)

        click(activity, R.string.dikciz_adopt_greyed)

        assertTrue(context.getString(R.string.dikciz_p4_restricted_body) in texts(activity))
        assertEquals(
            "one page, nothing over it",
            1,
            org.robolectric.shadows.ShadowDialog.getShownDialogs().count { it.isShowing },
        )
        click(activity, R.string.dikciz_p4_restricted_open_app_info)
        assertEquals(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Shadows.shadowOf(activity).nextStartedActivity.action,
        )
    }

    @Test
    fun safeModeNeitherStartsNorCompletesIt() {
        device.record()
        val safe = device.relaunch(Intent().putExtra(DikcizHomeActivity.EXTRA_SAFE_MODE, true))

        assertFalse(safe.maybeShowWalkthrough())
        assertNull(progress())
        assertFalse(device.privateConfig.exists())

        assertTrue(device.relaunch().maybeShowWalkthrough())
        assertEquals("welcome", progress())
    }

    @Test
    fun aRestoreOnANewInstallCompletesTheIntroduction() {
        device.newInstall()
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Checklist)
        HomeConfigStore(context).writeFreshStarterIfAbsent()
        val activity = device.relaunch()
        assertTrue(activity.maybeShowWalkthrough())

        click(activity, R.string.dikciz_p4_walkthrough_checklist_done)

        assertEquals("done", progress())
        assertFalse(device.relaunch().maybeShowWalkthrough())
    }

    // --- 8.4 the Home app -----------------------------------------

    @Test
    fun theButtonAsksAndroidsOwnQuestionAndARefusalSaysSo() {
        val activity = openStep(WalkthroughState.HomeApp)

        click(activity, R.string.dikciz_intro_home_choose)
        val asked = Shadows.shadowOf(activity).nextStartedActivityForResult
        assertEquals("android.app.role.action.REQUEST_ROLE", asked.intent.action)
        activity.onIntroductionResult(asked.requestCode, 0, null)
        device.idle()

        assertTrue(context.getString(R.string.dikciz_intro_home_refused) in texts(activity))
        click(activity, R.string.dikciz_intro_home_settings)
        assertEquals(Settings.ACTION_HOME_SETTINGS, Shadows.shadowOf(activity).nextStartedActivity.action)
        assertEquals("home-app", progress())
    }

    @Test
    fun acceptingTheQuestionMovesOn() {
        val activity = openStep(WalkthroughState.HomeApp)
        click(activity, R.string.dikciz_intro_home_choose)
        holdHomeRole(true)

        activity.onIntroductionResult(DikcizHomeRole.REQUEST_CODE, android.app.Activity.RESULT_OK, null)
        device.idle()

        assertEquals("style", progress())
        systemBack(activity)
        assertTrue(context.getString(R.string.dikciz_intro_home_held) in texts(activity))
    }

    @Test
    fun theCardComesOnceAfterThreeDaysAndNeverAgain() {
        finishIntroduction()
        clock += DikcizHomeReminder.DELAY_MILLISECONDS - 1
        assertNull(DikcizHomeReminder.take(context))
        clock += 1
        val home = device.relaunch()
        device.idle()
        assertTrue("the card is over Home", home.overlayHost.hasModal)

        clock += DikcizHomeReminder.DELAY_MILLISECONDS * 10
        assertFalse(device.relaunch().overlayHost.hasModal)
        assertNull(DikcizHomeReminder.take(context))
    }

    @Test
    fun losingTheHomeRoleBringsTheCardBackOnce() {
        holdHomeRole(true)
        finishIntroduction()
        clock += DikcizHomeReminder.DELAY_MILLISECONDS * 2
        assertNull("it is the Home app", DikcizHomeReminder.take(context))

        holdHomeRole(false)
        assertEquals(DikcizHomeNotice.Lost, DikcizHomeReminder.take(context))
        assertNull(DikcizHomeReminder.take(context))
        holdHomeRole(true)
        assertNull(DikcizHomeReminder.take(context))
        holdHomeRole(false)
        assertEquals(DikcizHomeNotice.Lost, DikcizHomeReminder.take(context))
    }

    @Test
    fun anExistingInstallSeesNoIntroductionAndNoCard() {
        val shared = device.seedSharedHome()
        context.getSharedPreferences("frecency_migrations", 0).edit().putBoolean("ran", true).commit()
        device.fileAccess(true)

        val activity = device.relaunch()
        clock += DikcizHomeReminder.DELAY_MILLISECONDS * 2

        assertFalse(activity.maybeShowWalkthrough())
        assertNull(DikcizHomeReminder.take(context))
        assertArrayEquals(shared, device.sharedConfig.readBytes())
    }

    @Test
    fun noBackupCarriesIntroductionStateOrTheReminderTime() {
        clock = 987_654_321_123L
        finishIntroduction()
        val created = DikcizBackups.execute(
            context, DikcizBackups.TYPE_CREATE, JSONObject().put("passphrase", PASSPHRASE),
        ).getString("path")

        val payload = DikcizBackupCodec.decrypt(File(created).readBytes(), PASSPHRASE.toCharArray())
            .toString(Charsets.UTF_8)

        for (private in listOf("walkthrough", "homeSince", "homeHeld", "lookMode", "987654321123")) {
            assertFalse("$private in the backup", private in payload)
            assertFalse("$private in the configuration", private in device.privateConfig.readText())
        }
    }

    // --- 8.7 the introduction again -------------------------------

    @Test
    fun replayingItFromAboutLeavesTheConfigurationByteForByte() {
        UiHomeScenes.registerInventedApps()
        finishIntroduction()
        val before = device.privateConfig.readBytes()
        val activity = device.relaunch()
        activity.settingsHost().open(SettingsScreenId.ABOUT)
        device.idle()

        activity.automationViews.getValue("settings:item:introduction").performClick()
        device.idle()
        // A replay has no grouping step: regrouping an existing Home goes through Settings.
        assertStep(activity, "Welcome to Frecency", "Step 1 of 4")
        val welcome = texts(activity)
        assertFalse(context.getString(R.string.dikciz_p4_walkthrough_restore) in welcome)
        assertFalse(context.getString(R.string.dikciz_p4_walkthrough_adopt) in welcome)
        click(activity, R.string.dikciz_p4_walkthrough_start_fresh)
        click(activity, R.string.dikciz_intro_home_later)
        click(activity, R.string.dikciz_intro_next)
        // Tapping the look that is already marked changes nothing.
        clickTile(activity, R.string.dikciz_settings_appearance_mode_dark, chosen = true)
        click(activity, R.string.dikciz_intro_more_themes)
        systemBack(activity)
        systemBack(activity)
        systemBack(activity)
        click(activity, R.string.dikciz_intro_home_later)
        click(activity, R.string.dikciz_intro_next)
        click(activity, R.string.dikciz_p4_walkthrough_done)

        assertNull(activity.activeDialog)
        assertTrue("back in Settings", activity.settingsHostHolder!!.isOpen)
        assertArrayEquals(before, device.privateConfig.readBytes())
        assertEquals("done", progress())
    }

    @Test
    fun aLookChosenDuringAReplayIsTheOwnersChange() {
        finishIntroduction()
        val activity = device.relaunch()
        activity.showIntroductionAgain()
        device.idle()
        click(activity, R.string.dikciz_p4_walkthrough_start_fresh)
        click(activity, R.string.dikciz_intro_home_later)

        clickTile(activity, R.string.dikciz_settings_appearance_mode_light)

        assertEquals(UiMode.Light, activity.homeConfiguration!!.appearance.mode)
        assertStep(activity, "Choose a look", "Step 3 of 3")
        click(activity, R.string.dikciz_p4_walkthrough_skip)
        assertNull(activity.activeDialog)
    }

    // --- helpers ---------------------------------------------------

    private fun progress() = DikcizWalkthroughStore.progress(context)

    private fun openStep(state: WalkthroughState): DikcizHomeActivity {
        device.newInstall()
        DikcizWalkthroughStore.persistProgress(context, state)
        val activity = device.relaunch()
        assertEquals(state.persistedValue, progress())
        return activity
    }

    /** Skips a new install's introduction, which writes its Home. */
    private fun finishIntroduction() {
        val activity = device.relaunch()
        click(activity, R.string.dikciz_p4_walkthrough_skip)
        assertEquals("done", progress())
    }

    private fun holdHomeRole(held: Boolean) {
        val roles = Shadows.shadowOf(context.getSystemService(RoleManager::class.java))
        if (held) {
            roles.addHeldRole(RoleManager.ROLE_HOME)
        } else if (DikcizHomeRole.isHeld(context)) {
            roles.removeHeldRole(RoleManager.ROLE_HOME)
        }
    }

    private fun page(activity: DikcizHomeActivity) = activity.activeDialog as UiPage

    private fun backArrow(activity: DikcizHomeActivity) {
        page(activity).backButton.performClick()
        device.idle()
    }

    private fun systemBack(activity: DikcizHomeActivity) {
        val dialog = page(activity)
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        @Suppress("DEPRECATION")
        if (activity.activeDialog === dialog && dialog.isShowing) dialog.onBackPressed()
        device.idle()
    }

    private fun views(activity: DikcizHomeActivity): List<View> {
        fun walk(view: View): List<View> = listOf(view) +
            ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { walk(group.getChildAt(it)) } }
                ?: emptyList())
        return walk(activity.activeDialog!!.window!!.decorView)
    }

    private fun texts(activity: DikcizHomeActivity) =
        views(activity).filterIsInstance<TextView>().joinToString("\n") { it.text }

    private fun optionRows(activity: DikcizHomeActivity) =
        views(activity).filterIsInstance<UiChoice>().single().let { choice ->
            (0 until choice.childCount).map { choice.getChildAt(it) }
        }

    private fun clickOption(activity: DikcizHomeActivity, title: Int) {
        val name = context.getString(title)
        optionRows(activity).single { row ->
            row.contentDescription.toString().startsWith("$name\n")
        }.performClick()
        device.idle()
    }

    private fun chosenOption(activity: DikcizHomeActivity): String =
        optionRows(activity).map { it.contentDescription.toString() }.single { it.endsWith(", selected") }

    private fun rows(activity: DikcizHomeActivity) = views(activity).filterIsInstance<UiRow>()

    private fun assertStep(activity: DikcizHomeActivity, title: String, step: String) {
        assertTrue(texts(activity), title in texts(activity))
        assertNotNull(step, views(activity).firstOrNull { it.contentDescription?.toString() == step })
    }

    private fun click(activity: DikcizHomeActivity, label: Int) {
        val wanted = context.getString(label)
        views(activity).filterIsInstance<TextView>().single { it.text.toString() == wanted }.performClick()
        device.idle()
    }

    private fun clickTile(activity: DikcizHomeActivity, label: Int, chosen: Boolean = false) {
        val name = context.getString(label)
        val wanted = if (chosen) context.getString(R.string.dikciz_picker_option_selected, name) else name
        views(activity).single { it.isClickable && it.contentDescription?.toString() == wanted }.performClick()
        device.idle()
    }

    private companion object {
        const val KEYBOARD = 260
        const val PASSPHRASE = "correct horse battery"
    }
}
