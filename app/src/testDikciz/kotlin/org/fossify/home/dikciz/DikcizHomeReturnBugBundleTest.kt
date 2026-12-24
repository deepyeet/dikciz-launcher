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
            DikcizLearnedEpoch.current(),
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

    // ---- Async scan landing / serial-scoped prune ----

    @Test
    fun scanLandingDropsResultAcrossPackageEvent() {
        // Scan captured generation 7; a package event
        // bumped to 8 and pruned displayed state. The
        // in-flight result still contains the removed
        // package and must not land over the prune.
        assertEquals(
            DikcizScanLanding.Apply,
            dikcizScanLanding(
                capturedGeneration = 7,
                currentGeneration = 7,
            ),
        )
        assertEquals(
            DikcizScanLanding.DropStale,
            dikcizScanLanding(
                capturedGeneration = 7,
                currentGeneration = 8,
            ),
        )
    }

    @Test
    fun withoutPackageCopyKeepsOtherProfileCopy() {
        // Personal uninstall: work copy stays listed.
        // Work uninstall: personal copy stays listed.
        val rows = listOf(
            "com.gigsky.app" to 0L,
            "com.gigsky.app" to 10L,
            "com.example" to 0L,
        )
        assertEquals(
            listOf(
                "com.gigsky.app" to 10L,
                "com.example" to 0L,
            ),
            rows.withoutPackageCopy(
                "com.gigsky.app", 0L,
                packageOf = { it.first },
                serialOf = { it.second },
            ),
        )
        assertEquals(
            listOf(
                "com.gigsky.app" to 0L,
                "com.example" to 0L,
            ),
            rows.withoutPackageCopy(
                "com.gigsky.app", 10L,
                packageOf = { it.first },
                serialOf = { it.second },
            ),
        )
    }

    private fun app(
        label: String,
        pkg: String,
        cls: String = ".Main",
        serial: Long = AppTargetKey.PERSONAL_USER_SERIAL,
        targetCls: String? = null,
    ) = DikcizLaunchableApp(
        label = label,
        component = ComponentName(pkg, pkg + cls),
        packageName = pkg,
        // Production form: ComponentName.flattenToString()
        // does NOT shorten a class under the package
        // prefix (that is flattenToShortString), so
        // component/target strings are the full
        // "pkg/pkg.Main", never "pkg/.Main".
        componentString = "$pkg/$pkg$cls",
        userSerialNumber = serial,
        targetComponentString =
            "$pkg/$pkg${targetCls ?: cls}",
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
    fun catalogueUnionDedupesAliasAgainstTarget() {
        // LauncherApps reports the target activity,
        // PackageManager the alias pointing at it: one row.
        val targetInLauncher = dikcizMergeCatalogues(
            launcherApps = listOf(
                app("GigSky", "com.gigsky.app"),
            ),
            personal = listOf(
                app(
                    "GigSky", "com.gigsky.app",
                    cls = ".Alias", targetCls = ".Main",
                ),
            ),
        )
        assertEquals(1, targetInLauncher.size)
        assertEquals(
            "com.gigsky.app/com.gigsky.app.Main",
            targetInLauncher.single().componentString,
        )
        // Vice versa: LauncherApps reports the alias,
        // PackageManager both alias and target: the
        // target row is the duplicate.
        val aliasInLauncher = dikcizMergeCatalogues(
            launcherApps = listOf(
                app(
                    "GigSky", "com.gigsky.app",
                    cls = ".Alias",
                ),
            ),
            personal = listOf(
                app(
                    "GigSky", "com.gigsky.app",
                    cls = ".Alias", targetCls = ".Main",
                ),
                app("GigSky", "com.gigsky.app"),
            ),
        )
        assertEquals(1, aliasInLauncher.size)
        assertEquals(
            "com.gigsky.app/com.gigsky.app.Alias",
            aliasInLauncher.single().componentString,
        )
        // Alias+target only PackageManager sees (the
        // union missed neither): kept as before.
        val personalOnly = dikcizMergeCatalogues(
            launcherApps = emptyList(),
            personal = listOf(
                app(
                    "GigSky", "com.gigsky.app",
                    cls = ".Alias", targetCls = ".Main",
                ),
                app("GigSky", "com.gigsky.app"),
            ),
        )
        assertEquals(2, personalOnly.size)
        // A work copy never dedupes the personal alias.
        val workCopy = dikcizMergeCatalogues(
            launcherApps = listOf(
                app(
                    "GigSky", "com.gigsky.app",
                    serial = 10L,
                ),
            ),
            personal = listOf(
                app(
                    "GigSky", "com.gigsky.app",
                    cls = ".Alias", targetCls = ".Main",
                ),
            ),
        )
        assertEquals(2, workCopy.size)
    }

    @Test
    fun aliasTargetComponentStringNormalizesRelative() {
        // Full flattened form, matching production
        // componentStrings: flattenToString does not
        // shorten (flattenToShortString does).
        assertEquals(
            "com.gigsky.app/com.gigsky.app.Main",
            dikcizAliasTargetComponentString(
                "com.gigsky.app", ".Main",
            ),
        )
        assertEquals(
            "com.gigsky.app/com.gigsky.app.Main",
            dikcizAliasTargetComponentString(
                "com.gigsky.app", "Main",
            ),
        )
        assertEquals(
            "com.gigsky.app/com.gigsky.app.Main",
            dikcizAliasTargetComponentString(
                "com.gigsky.app",
                "com.gigsky.app.Main",
            ),
        )
        // Target class outside the package prefix (or
        // merely sharing it without a dot boundary)
        // likewise stays in full form.
        assertEquals(
            "com.gigsky.app/org.other.Main",
            dikcizAliasTargetComponentString(
                "com.gigsky.app", "org.other.Main",
            ),
        )
        assertEquals(
            "com.gigsky.app/com.gigsky.appMain",
            dikcizAliasTargetComponentString(
                "com.gigsky.app", "com.gigsky.appMain",
            ),
        )
        assertNull(
            dikcizAliasTargetComponentString(
                "com.gigsky.app", null,
            ),
        )
        assertNull(
            dikcizAliasTargetComponentString(
                "com.gigsky.app", " ",
            ),
        )
    }

    @Test
    fun catalogueUnionDedupesAcrossFlattenedForms() {
        // D1 hardening: production componentStrings are
        // full-form flattenToString() ("pkg/pkg.Main");
        // flattenToShortString() would give "pkg/.Main".
        // Per ComponentName.unflattenFromString()
        // semantics both denote the same component, so
        // the merge must dedupe across the two forms in
        // both directions — a producer switching forms
        // cannot silently inert alias dedupe again.
        assertEquals(
            "com.gigsky.app/com.gigsky.app.Main",
            dikcizCanonicalComponentString(
                "com.gigsky.app/.Main",
            ),
        )
        assertEquals(
            dikcizCanonicalComponentString(
                "com.gigsky.app/com.gigsky.app.Main",
            ),
            dikcizCanonicalComponentString(
                "com.gigsky.app/.Main",
            ),
        )
        assertEquals(
            "com.gigsky.app/org.other.Main",
            dikcizCanonicalComponentString(
                "com.gigsky.app/org.other.Main",
            ),
        )
        fun shortForm(
            entry: DikcizLaunchableApp,
            cls: String,
            targetCls: String = cls,
        ) = entry.copy(
            componentString = "com.gigsky.app/$cls",
            targetComponentString =
                "com.gigsky.app/$targetCls",
        )
        // LauncherApps target in short form, PM alias in
        // full form (the fixture): one row.
        val targetShort = dikcizMergeCatalogues(
            launcherApps = listOf(
                shortForm(
                    app("GigSky", "com.gigsky.app"), ".Main",
                ),
            ),
            personal = listOf(
                app(
                    "GigSky", "com.gigsky.app",
                    cls = ".Alias", targetCls = ".Main",
                ),
            ),
        )
        assertEquals(1, targetShort.size)
        // LauncherApps alias in short form, PM alias and
        // target in full form: target row dropped.
        val aliasShort = dikcizMergeCatalogues(
            launcherApps = listOf(
                shortForm(
                    app(
                        "GigSky", "com.gigsky.app",
                        cls = ".Alias",
                    ),
                    ".Alias",
                ),
            ),
            personal = listOf(
                app(
                    "GigSky", "com.gigsky.app",
                    cls = ".Alias", targetCls = ".Main",
                ),
                app("GigSky", "com.gigsky.app"),
            ),
        )
        assertEquals(1, aliasShort.size)
        assertEquals(
            "com.gigsky.app/.Alias",
            aliasShort.single().componentString,
        )
        // Identical component, short vs full: one row.
        val identicalMixed = dikcizMergeCatalogues(
            launcherApps = listOf(
                shortForm(
                    app("GigSky", "com.gigsky.app"), ".Main",
                ),
            ),
            personal = listOf(
                app("GigSky", "com.gigsky.app"),
            ),
        )
        assertEquals(1, identicalMixed.size)
        // Different classes across forms stay distinct.
        val distinctMixed = dikcizMergeCatalogues(
            launcherApps = listOf(
                shortForm(
                    app("GigSky", "com.gigsky.app"), ".Main",
                ),
            ),
            personal = listOf(
                app(
                    "GigSky", "com.gigsky.app",
                    cls = ".Other",
                ),
            ),
        )
        assertEquals(2, distinctMixed.size)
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
