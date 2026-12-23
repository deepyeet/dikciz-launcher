package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home-return bug bundle: drawer/Frequent reset decisions,
 * home-return page mode, uninstall invalidation plan, and
 * the GigSky "not installed" false-negative classes
 * (no-DEFAULT / exported=false launcher activity, empty
 * label, catalogue source disagreement, stored-component
 * rot after an app update).
 */
class DikcizHomeReturnBugBundleTest {

    // ---- Home-return page mode --------------------------

    @Test
    fun defaultModeIsOriginalPage() {
        // Shipped behaviour preserved: rememberLastPage
        // defaults on, which is Original page.
        assertTrue(DikcizChromeConfiguration().rememberLastPage)
        assertEquals(
            DikcizHomeReturnPageMode.OriginalPage,
            DikcizHomeReturnPageMode.fromRememberLastPage(true),
        )
        assertEquals(
            DikcizHomeReturnPageMode.ChosenPage,
            DikcizHomeReturnPageMode.fromRememberLastPage(false),
        )
        assertTrue(
            DikcizHomeReturnPageMode.OriginalPage
                .rememberLastPage,
        )
        assertFalse(
            DikcizHomeReturnPageMode.ChosenPage
                .rememberLastPage,
        )
    }

    @Test
    fun originalPageKeepsSelectionChosenPageReselects() {
        val pages = listOf("home", "tools")
        assertNull(
            dikcizHomeReturnTargetPageID(
                DikcizHomeReturnPageMode.OriginalPage,
                selectedPageID = "tools",
                homePageID = "home",
                pageIDs = pages,
            ),
        )
        assertEquals(
            "home",
            dikcizHomeReturnTargetPageID(
                DikcizHomeReturnPageMode.ChosenPage,
                selectedPageID = "tools",
                homePageID = "home",
                pageIDs = pages,
            ),
        )
        // Already on the chosen page: no-op.
        assertNull(
            dikcizHomeReturnTargetPageID(
                DikcizHomeReturnPageMode.ChosenPage,
                selectedPageID = "home",
                homePageID = "home",
                pageIDs = pages,
            ),
        )
        // Stale chosen page (deleted): keep current page,
        // never select a page that does not exist.
        assertNull(
            dikcizHomeReturnTargetPageID(
                DikcizHomeReturnPageMode.ChosenPage,
                selectedPageID = "tools",
                homePageID = "deleted",
                pageIDs = pages,
            ),
        )
    }

    @Test
    fun defaultModeIsOmittedFromPersistedChrome() {
        // Downgrade safety: the default (Original page)
        // writes no rememberLastPage key, so an older
        // strict chrome codec still loads the document.
        val defaultJson = with(DikcizChromeCodec) {
            DikcizChromeConfiguration().toJson()
        }
        assertFalse(defaultJson.has("rememberLastPage"))
        val chosenJson = with(DikcizChromeCodec) {
            DikcizChromeConfiguration(
                rememberLastPage = false,
            ).toJson()
        }
        assertEquals(
            false, chosenJson.getBoolean("rememberLastPage"),
        )
    }

    // ---- Uninstall invalidation plan --------------------

    @Test
    fun removedPackagePrunesAndAdoptsImmediately() {
        val plan = dikcizPackageEventPlan(
            Intent.ACTION_PACKAGE_REMOVED, replacing = false,
        )
        assertEquals(
            DikcizPackageEventPlan(
                adoptRefreshImmediately = true,
                pruneDisplayedPackage = true,
            ),
            plan,
        )
    }

    @Test
    fun addedChangedReplacedAdoptImmediately() {
        for (action in listOf(
            Intent.ACTION_PACKAGE_ADDED,
            Intent.ACTION_PACKAGE_CHANGED,
            Intent.ACTION_PACKAGE_REPLACED,
        )) {
            val plan = dikcizPackageEventPlan(action, false)
            assertTrue(action, plan!!.adoptRefreshImmediately)
            assertFalse(action, plan.pruneDisplayedPackage)
        }
    }

    @Test
    fun midUpdatePairIsIgnored() {
        // REMOVED+ADDED with EXTRA_REPLACING during an
        // update must not blank surfaces; REPLACED is the
        // boundary.
        assertNull(
            dikcizPackageEventPlan(
                Intent.ACTION_PACKAGE_REMOVED, replacing = true,
            ),
        )
        assertNull(
            dikcizPackageEventPlan(
                Intent.ACTION_PACKAGE_ADDED, replacing = true,
            ),
        )
        assertTrue(
            dikcizPackageEventPlan(
                Intent.ACTION_PACKAGE_REPLACED,
                replacing = true,
            )!!.adoptRefreshImmediately,
        )
        assertNull(dikcizPackageEventPlan(null, false))
        assertNull(
            dikcizPackageEventPlan(
                Intent.ACTION_PACKAGE_DATA_CLEARED, false,
            ),
        )
    }

    @Test
    fun withoutPackageDropsOnlyThatPackage() {
        val keys = listOf(
            "com.gigsky.app/.Main",
            "com.example/.Main",
            "com.gigsky.app/.Other",
        )
        assertEquals(
            listOf("com.example/.Main"),
            keys.withoutPackage("com.gigsky.app") {
                dikcizComponentKeyPackage(it)
            },
        )
        assertEquals(
            keys,
            keys.withoutPackage("com.absent") {
                dikcizComponentKeyPackage(it)
            },
        )
    }

    @Test
    fun frequentAndDockCachesDropRemovedPackage() {
        DikcizFrequentOrderCache.adopt(
            DikcizFrequentPool(
                items = listOf(
                    DikcizFrequentPoolItem(
                        "GigSky", "com.gigsky.app/.Main",
                        "com.gigsky.app", null, false,
                    ),
                    DikcizFrequentPoolItem(
                        "Maps", "com.google.maps/.Main",
                        "com.google.maps", null, false,
                    ),
                ),
                usageAvailable = true,
            ),
        )
        DikcizFrequentOrderCache
            .invalidatePackage("com.gigsky.app")
        assertEquals(
            listOf("com.google.maps"),
            DikcizFrequentOrderCache.cachedPool()!!.items
                .map { it.packageName },
        )
        DikcizFrequentOrderCache.clear()

        DikcizDockRowState.publishDisplayed(
            DikcizDockMode.Recents,
            listOf(
                "com.gigsky.app/.Main",
                "com.google.maps/.Main",
            ),
        )
        DikcizDockRowState
            .invalidatePackage("com.gigsky.app")
        assertEquals(
            listOf("com.google.maps/.Main"),
            DikcizDockRowState.displayedKeys,
        )
        DikcizDockRowState.clear()
    }

    // ---- GigSky false-negative classes ------------------

    @Test
    fun exportedFalseLauncherActivityIsAvailable() {
        // GigSky class: MAIN/LAUNCHER activity declared
        // exported=false. LauncherApps can start it, so
        // availability must not require exported.
        assertTrue(
            DikcizActivityAvailability.decide(
                exists = true,
                activityEnabled = true,
                applicationEnabled = true,
                exported = false,
                samePackage = false,
                launcherActivity = true,
            ),
        )
        // Non-launcher, non-exported stays unavailable.
        assertFalse(
            DikcizActivityAvailability.decide(
                exists = true,
                activityEnabled = true,
                applicationEnabled = true,
                exported = false,
                samePackage = false,
                launcherActivity = false,
            ),
        )
        // Disabled launcher activity stays unavailable.
        assertFalse(
            DikcizActivityAvailability.decide(
                exists = true,
                activityEnabled = false,
                applicationEnabled = true,
                exported = false,
                samePackage = false,
                launcherActivity = true,
            ),
        )
    }

    @Test
    fun emptyLabelFallsBackInsteadOfDroppingApp() {
        assertEquals(
            "GigSky",
            dikcizCatalogueLabel("GigSky", "Other", "pkg"),
        )
        assertEquals(
            "GigSky",
            dikcizCatalogueLabel("", "GigSky", "pkg"),
        )
        assertEquals(
            "GigSky",
            dikcizCatalogueLabel(null, "  GigSky  ", "pkg"),
        )
        assertEquals(
            "com.gigsky.app",
            dikcizCatalogueLabel("", null, "com.gigsky.app"),
        )
        assertEquals(
            "com.gigsky.app",
            dikcizCatalogueLabel(" ", " ", "com.gigsky.app"),
        )
    }

    private fun app(
        label: String,
        pkg: String,
        cls: String = ".Main",
        serial: Long = AppTargetKey.PERSONAL_USER_SERIAL,
    ) = DikcizLaunchableApp(
        label = label,
        component = ComponentName(pkg, pkg + cls),
        packageName = pkg,
        componentString = "$pkg/$pkg$cls",
        userSerialNumber = serial,
    )

    @Test
    fun catalogueUnionKeepsAppsEitherSourceSees() {
        val launcherApps = listOf(
            app("Maps", "com.google.maps"),
            // Work copy of an app also installed personally.
            app(
                "GigSky", "com.gigsky.app", serial = 10L,
            ),
        )
        val personal = listOf(
            app("Maps", "com.google.maps"),
            // Personal GigSky only PackageManager sees
            // (LauncherApps missed it): must survive.
            app("GigSky", "com.gigsky.app"),
        )
        val merged = dikcizMergeCatalogues(
            launcherApps, personal,
        )
        assertEquals(3, merged.size)
        assertEquals(
            setOf(0L, 10L),
            merged.filter { it.packageName == "com.gigsky.app" }
                .map { it.userSerialNumber }.toSet(),
        )
        // No duplicate personal Maps.
        assertEquals(
            1,
            merged.count {
                it.packageName == "com.google.maps"
            },
        )
    }

    @Test
    fun storedComponentRotSubstitutesSamePackageOnly() {
        // Stored component still available: keep it.
        assertEquals(
            "com.gigsky.app/.OldMain",
            dikcizResolveStoredComponentKey(
                "com.gigsky.app/.OldMain",
                storedAvailable = true,
                packageLaunchKey = "com.gigsky.app/.NewMain",
            ),
        )
        // Update renamed the launcher activity: substitute.
        assertEquals(
            "com.gigsky.app/.NewMain",
            dikcizResolveStoredComponentKey(
                "com.gigsky.app/.OldMain",
                storedAvailable = false,
                packageLaunchKey = "com.gigsky.app/.NewMain",
            ),
        )
        // Package genuinely gone: unavailable.
        assertNull(
            dikcizResolveStoredComponentKey(
                "com.gigsky.app/.OldMain",
                storedAvailable = false,
                packageLaunchKey = null,
            ),
        )
        // Never retarget to a different package.
        assertNull(
            dikcizResolveStoredComponentKey(
                "com.gigsky.app/.OldMain",
                storedAvailable = false,
                packageLaunchKey = "com.other/.Main",
            ),
        )
    }
}
