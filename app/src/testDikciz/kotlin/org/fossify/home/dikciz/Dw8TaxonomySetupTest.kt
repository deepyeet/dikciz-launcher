package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
import org.robolectric.annotation.Config

/**
 * DW-8: the grouping of a new Home, the one-time filing of its apps, and the Settings switch with its preview, Apply,
 * Undo and Cancel. Packages are ones the bundled popular table knows.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [Pl8QuietFileObserver::class])
class Dw8TaxonomySetupTest {
    private lateinit var device: Pl8Device
    private val context get() = device.application

    @Before
    fun setUp() {
        device = Pl8Device()
        device.newInstall()
        register(WHATSAPP, "WhatsApp")
        register(SPOTIFY, "Spotify")
        register(MAPS, "Maps")
    }

    @After
    fun tearDown() = device.close()

    // --- the starter ----------------------------------------------

    @Test
    fun theFreshStarterGroupsByPurposeWithSmartSorting() {
        HomeConfigStore(context).writeFreshStarterIfAbsent()

        val written = HomeConfigStore(context).loadOrCreate()

        assertEquals(
            DikcizDrawerOrganization(
                taxonomyAxis = DikcizTaxonomyAxis.Purpose,
                autoCategorizeNewApps = true,
                categoryPresentation = DrawerCategoryPresentation.Sections,
                sectionCollapseMode = DrawerSectionCollapseMode.Remember,
                withinCategorySort = DrawerAppSortMode.Smart,
                categoryOrder = DrawerCategoryOrderMode.Smart,
                gestureFilterMode = DrawerGestureFilterMode.Filter,
            ),
            written.drawerOrganization,
        )
        assertEquals(DrawerBrowseMode.Grouped, written.categoryOrganization.drawerBrowseMode)
        assertTrue(DikcizWalkthroughStore.freshOrganizeRequested(context))
    }

    @Test
    fun noCategoriesIsFlatAndNeverAutoFiles() {
        val flat = DikcizStarter.applyTaxonomy(
            HomeConfigStore(context).loadFreshStarterConfiguration(),
            DikcizTaxonomyAxis.None,
        )

        assertEquals(DrawerBrowseMode.Alphabetical, flat.categoryOrganization.drawerBrowseMode)
        assertEquals(false, flat.drawerOrganization.autoCategorizeNewApps)
        assertFalse(awaitsFreshOrganize(flat))
    }

    // --- the one-time filing -------------------------------------

    @Test
    fun theFirstLoadFilesTheSureAppsOnceOnly() {
        finishIntroduction()
        val activity = device.relaunch()
        settle(activity)

        assertEquals(listOf(WHATSAPP), packagesIn(activity, "Communication"))
        assertEquals(listOf(SPOTIFY), packagesIn(activity, "Media"))
        assertEquals(listOf(MAPS), packagesIn(activity, "Travel & Transit"))
        assertFalse(DikcizWalkthroughStore.freshOrganizeRequested(context))
        assertEquals(
            packagesIn(activity, "Media"),
            HomeConfigStore(context).loadOrCreate().let { saved ->
                DikcizCategories.effective(saved).single { it.title == "Media" }.packages.toList()
            },
        )

        // Emptied by the owner: the next start leaves it empty.
        activity.updateConfiguration { DikcizCategories.withCategories(it, emptyList()) }
        val again = device.relaunch()
        settle(again)
        assertTrue(DikcizCategories.effective(again.homeConfiguration!!).isEmpty())
    }

    @Test
    fun anExistingHomeIsNeverFiled() {
        val store = HomeConfigStore(context)
        store.writeFreshStarterIfAbsent {
            // As an older build left it: no grouping namespace at all.
            it.copy(drawerOrganization = DikcizDrawerOrganization())
        }
        DikcizWalkthroughStore.clearFreshOrganize(context)
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Done)
        val before = device.privateConfig.readBytes()

        val activity = device.relaunch()
        settle(activity)

        assertArrayEquals(before, device.privateConfig.readBytes())
        assertTrue(DikcizCategories.effective(activity.homeConfiguration!!).isEmpty())
    }

    @Test
    fun aRequestLeftOverAHomeWithCategoriesChangesNothing() {
        HomeConfigStore(context).writeFreshStarterIfAbsent {
            DikcizCategories.withCategories(it, listOf(DikcizAppCategory("mine", "Mine", emptyList())))
        }
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Done)
        val before = device.privateConfig.readBytes()

        val activity = device.relaunch()
        settle(activity)

        assertArrayEquals(before, device.privateConfig.readBytes())
        assertFalse(DikcizWalkthroughStore.freshOrganizeRequested(context))
    }

    @Test
    fun resetHomeGroupsByPurposeAndFilesOnce() {
        HomeConfigStore(context).writeFreshStarterIfAbsent {
            it.copy(drawerOrganization = DikcizDrawerOrganization())
        }
        DikcizWalkthroughStore.clearFreshOrganize(context)
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Done)
        val activity = device.relaunch()
        settle(activity)

        activity.resetDikcizHome()
        settle(activity)

        val reset = activity.homeConfiguration!!
        assertEquals(DikcizTaxonomyAxis.Purpose, reset.drawerOrganization.taxonomyAxis)
        assertEquals(listOf(SPOTIFY), packagesIn(activity, "Media"))
        assertFalse(DikcizWalkthroughStore.freshOrganizeRequested(context))
    }

    // --- Settings → Apps -----------------------------------------

    @Test
    fun theAutoCategorizeSwitchPersists() {
        val activity = settingsOnApps()
        assertTrue(activity.homeConfiguration!!.drawerOrganization.effectiveAutoCategorizeNewApps)

        activity.automationViews.getValue("settings:item:auto-categorize-new").performClick()
        device.idle()

        assertEquals(false, HomeConfigStore(context).loadOrCreate().drawerOrganization.autoCategorizeNewApps)
    }

    @Test
    fun theKnownAppsSwitchPersists() {
        val activity = settingsOnApps()
        assertTrue(
            activity.homeConfiguration!!.knownApps
                .effectiveAutoFile,
        )

        activity.automationViews
            .getValue("settings:item:known-apps-auto-file")
            .performClick()
        device.idle()

        assertEquals(
            false,
            HomeConfigStore(context).loadOrCreate()
                .knownApps.autoFile,
        )
    }

    @Test
    fun theStudentSwitchPersists() {
        val activity = settingsOnApps()
        assertTrue(
            activity.homeConfiguration!!.embeddingStudent
                .effectiveSuggestions,
        )

        activity.automationViews
            .getValue("settings:item:student-suggestions")
            .performClick()
        device.idle()

        assertEquals(
            false,
            HomeConfigStore(context).loadOrCreate()
                .embeddingStudent.suggestions,
        )
    }

    @Test
    fun cancelOnThePreviewChangesNothing() {
        val activity = settingsOnApps()
        val before = device.privateConfig.readBytes()

        openPreview(activity, DikcizTaxonomyAxis.LifeContext)
        activity.automationViews.getValue(SEMANTIC_TAXONOMY_CANCEL).performClick()
        device.idle()

        assertArrayEquals(before, device.privateConfig.readBytes())
    }

    @Test
    fun thePreviewCountsAreWhatApplySavesAndUndoRestores() {
        // A pinned app stays; the other two move to the new grouping.
        val activity = settingsOnApps {
            updateConfiguration { current ->
                val media = DikcizCategories.effective(current).single { it.title == "Media" }
                current.copy(
                    categoryOrganization = current.categoryOrganization.withPin(media.id, media.components.single()),
                )
            }
        }
        val before = activity.homeConfiguration!!

        openPreview(activity, DikcizTaxonomyAxis.LifeContext)
        val shown = texts(activity)
        for (line in listOf(
            "+0 assigned",
            "~2 moved",
            "1 pinned, kept in place",
            "0 ungrouped",
            "0 left out, category full",
        )) {
            assertTrue("$line missing from $shown", line in shown)
        }
        assertEquals("nothing saved by looking", before, activity.homeConfiguration)

        activity.automationViews.getValue(SEMANTIC_TAXONOMY_APPLY).performClick()
        device.idle()

        val applied = HomeConfigStore(context).loadOrCreate()
        assertEquals(DikcizTaxonomyAxis.LifeContext, applied.drawerOrganization.taxonomyAxis)
        assertEquals(listOf(SPOTIFY), packagesIn(activity, "Media"))
        assertEquals(listOf(WHATSAPP), packagesIn(activity, "People"))
        assertEquals(listOf(MAPS), packagesIn(activity, "Out & About"))

        views(activity).filterIsInstance<TextView>()
            .single { it.text.toString() == "Undo" }
            .performClick()
        device.idle()

        val restored = HomeConfigStore(context).loadOrCreate()
        assertEquals(before.drawerOrganization, restored.drawerOrganization)
        assertEquals(before.categoryOrganization, restored.categoryOrganization)
        assertEquals(before.categories, restored.categories)
    }

    @Test
    fun pickingTheCurrentGroupingDoesNothing() {
        val activity = settingsOnApps()

        openChooser(activity)
        activity.automationViews.getValue("${SEMANTIC_TAXONOMY_OPTION_PREFIX}purpose").performClick()
        device.idle()

        assertNull(activity.automationViews[SEMANTIC_TAXONOMY_APPLY])
    }

    // --- helpers ---------------------------------------------------

    private fun finishIntroduction() {
        HomeConfigStore(context).writeFreshStarterIfAbsent()
        DikcizWalkthroughStore.persistProgress(context, WalkthroughState.Done)
    }

    private fun settingsOnApps(prepare: DikcizHomeActivity.() -> Unit = {}): DikcizHomeActivity {
        finishIntroduction()
        val activity = device.relaunch()
        settle(activity)
        activity.prepare()
        activity.settingsHost().open(SettingsScreenId.APPS)
        device.idle()
        return activity
    }

    private fun openChooser(activity: DikcizHomeActivity) {
        activity.automationViews.getValue("settings:item:category-taxonomy").performClick()
        device.idle()
    }

    private fun openPreview(activity: DikcizHomeActivity, axis: DikcizTaxonomyAxis) {
        openChooser(activity)
        activity.automationViews.getValue(SEMANTIC_TAXONOMY_OPTION_PREFIX + axis.persistedValue).performClick()
        device.idle()
        settle(activity)
    }

    /** Lets the worker finish and its result reach the main thread. */
    private fun settle(activity: DikcizHomeActivity) {
        repeat(SETTLE_ROUNDS) {
            device.idle()
            activity.dockExecutor.submit {}.get()
        }
        device.idle()
    }

    private fun packagesIn(activity: DikcizHomeActivity, title: String): List<String> =
        DikcizCategories.effective(activity.homeConfiguration!!)
            .filter { it.title == title }
            .flatMap { it.packages }

    private fun views(activity: DikcizHomeActivity): List<View> {
        fun walk(view: View): List<View> = listOf(view) +
            ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { walk(group.getChildAt(it)) } }
                ?: emptyList())
        return walk(activity.window.decorView)
    }

    private fun texts(activity: DikcizHomeActivity) =
        views(activity).filterIsInstance<TextView>().joinToString("\n") { it.text }

    private fun register(packageName: String, label: String) {
        val packages = Shadows.shadowOf(RuntimeEnvironment.getApplication().packageManager)
        val main = ComponentName(packageName, "$packageName.Main")
        packages.addOrUpdateActivity(
            ActivityInfo().apply {
                this.packageName = packageName
                name = main.className
                nonLocalizedLabel = label
                exported = true
                applicationInfo = ApplicationInfo().also {
                    it.packageName = packageName
                    it.nonLocalizedLabel = label
                }
            },
        )
        packages.addIntentFilterForActivity(
            main,
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
        )
    }

    private companion object {
        const val WHATSAPP = "com.whatsapp"
        const val SPOTIFY = "com.spotify.music"
        const val MAPS = "com.google.android.apps.maps"
        const val SETTLE_ROUNDS = 3
    }
}
