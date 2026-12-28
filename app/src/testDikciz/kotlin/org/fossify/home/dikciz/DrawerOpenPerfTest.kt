package org.fossify.home.dikciz

import android.content.Context
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale
import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DrawerAdapter
import org.fossify.home.dikciz.drawer.DrawerAlphabet
import org.fossify.home.dikciz.drawer.DrawerBrowsePlanBuilder
import org.fossify.home.dikciz.drawer.DrawerCategory
import org.fossify.home.dikciz.drawer.DrawerCollapseStore
import org.fossify.home.dikciz.drawer.DrawerPlanKey
import org.fossify.home.dikciz.drawer.DrawerPreparedPlan
import org.fossify.home.dikciz.drawer.DrawerWarmCache
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiStageTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * DW-12 proofs: a repeat unchanged opening reads no
 * SharedPreferences, builds no Collator and fires no
 * adapter notify; every one of the 21 plan-key fields
 * invalidates; trim evicts cleanly. Invented apps only.
 */
@RunWith(RobolectricTestRunner::class)
class DrawerOpenPerfTest : UiStageTest() {

    private fun baseKey() = DrawerPlanKey(
        appCatalogueGeneration = 7,
        categories = listOf(
            DrawerCategory("travel", "Travel", setOf("a/.Main")),
        ),
        categoryOrganization = DikcizCategoryOrganization(),
        drawerOrganization = DikcizDrawerOrganization(),
        drawerConfig = DikcizDrawerConfiguration(),
        collapsedSections = setOf("category.travel"),
        workState = null,
        hiddenPackagesHash = 11,
        frecencyEpoch = 3L,
        newAppPackages = setOf("a"),
        hasCategorySuggestions = false,
        activeFilterKey = "all",
        openedCategoryId = null,
        widthPx = 1080,
        fontScale = 1.0f,
        layoutDirection = 0,
        locale = Locale.ENGLISH,
        labelLines = 1,
        iconSize = 56,
        paletteId = 42,
    )

    private fun planFor(key: DrawerPlanKey) = DrawerPreparedPlan(
        key = key,
        items = emptyList(),
        sectionPositions = emptyMap(),
        browseSectionPositions = emptyMap(),
        letters = emptyList(),
        isGrouped = false,
        layout = org.fossify.home.dikciz.drawer.DrawerEffectiveLayout(
            isGrid = true, columns = 4,
        ),
        spanCount = 4,
        appCount = 0,
    )

    @Test
    fun everyPlanKeyFieldInvalidates() {
        val base = baseKey()
        val cache = DrawerWarmCache()
        cache.store(planFor(base))
        assertNotNull(cache.get(base))
        val mutations: List<Pair<String, DrawerPlanKey>> = listOf(
            "appCatalogueGeneration" to
                base.copy(appCatalogueGeneration = 8),
            "categories" to base.copy(categories = emptyList()),
            "categoryOrganization" to base.copy(
                categoryOrganization = DikcizCategoryOrganization(
                    drawerBrowseMode = DrawerBrowseMode.Grouped,
                ),
            ),
            "drawerOrganization" to base.copy(
                drawerOrganization = DikcizDrawerOrganization(
                    withinCategorySort = DrawerAppSortMode.Recent,
                ),
            ),
            "drawerConfig" to base.copy(
                drawerConfig = DikcizDrawerConfiguration(
                    showSuggestions = true,
                ),
            ),
            "collapsedSections" to
                base.copy(collapsedSections = emptySet()),
            "workState" to base.copy(
                workState = DrawerWorkState(
                    paused = false, hasHomeRole = true,
                ),
            ),
            "hiddenPackagesHash" to
                base.copy(hiddenPackagesHash = 12),
            "frecencyEpoch" to base.copy(frecencyEpoch = 4L),
            "newAppPackages" to base.copy(newAppPackages = emptySet()),
            "hasCategorySuggestions" to
                base.copy(hasCategorySuggestions = true),
            "activeFilterKey" to
                base.copy(activeFilterKey = "work"),
            "openedCategoryId" to
                base.copy(openedCategoryId = "category.travel"),
            "widthPx" to base.copy(widthPx = 720),
            "fontScale" to base.copy(fontScale = 1.3f),
            "layoutDirection" to base.copy(layoutDirection = 1),
            "locale" to base.copy(locale = Locale.FRENCH),
            "labelLines" to base.copy(labelLines = 2),
            "iconSize" to base.copy(iconSize = 40),
            "paletteId" to base.copy(paletteId = 43),
            "previewExcludedKeys" to base.copy(
                previewExcludedKeys = setOf("a/.Main"),
            ),
        )
        assertEquals(21, mutations.size)
        for ((field, mutated) in mutations) {
            assertNull(field, cache.get(mutated))
        }
        cache.trimMemory()
        assertNull(cache.get(base))
        assertNull(cache.retainedKey)
    }

    @Test
    fun collapseStoreReadsPreferencesOnce() {
        val appContext = RuntimeEnvironment.getApplication()
        val preferences = appContext.getSharedPreferences(
            DrawerCollapseStore.PREFERENCES, Context.MODE_PRIVATE,
        )
        preferences.edit().clear().commit()
        val store = DrawerCollapseStore(appContext)
        assertEquals(emptySet<String>(), store.load())
        // An external write after the first read is never
        // seen again: repeat opens read RAM only.
        preferences.edit()
            .putString("collapsedSections", "[\"category.travel\"]")
            .commit()
        assertEquals(emptySet<String>(), store.load())
        // Save writes through to RAM and preferences.
        store.save(setOf("work"))
        assertEquals(setOf("work"), store.load())
        assertEquals(
            "[\"work\"]",
            preferences.getString("collapsedSections", null),
        )
        preferences.edit().clear().commit()
    }

    private fun flatDrawer(): DikcizAppDrawerView {
        val view = DikcizAppDrawerView(context)
        view.iconProvider = { app, _ ->
            UiFixtures.icon(
                app.packageName
                    .removePrefix("example.invented.app").toInt(),
            )
        }
        view.applyDrawerConfiguration(
            DikcizDrawerConfiguration(
                openKeyboard = false, showSuggestions = false,
            ),
        )
        attach(view, 412, 915)
        return view
    }

    private class NotifyCounter :
        RecyclerView.AdapterDataObserver() {
        var changed = 0
        override fun onChanged() {
            changed += 1
        }
    }

    @Test
    fun repeatUnchangedOpenReplansAndNotifiesNothing() {
        val apps = UiFixtures.apps(20)
        val view = flatDrawer()
        view.open(apps)
        attach(view, 412, 915)
        val adapter = view.recyclerView.adapter as DrawerAdapter
        val retainedItems = adapter.items
        assertTrue(retainedItems.isNotEmpty())
        val counter = NotifyCounter()
        adapter.registerAdapterDataObserver(counter)
        val sectionsBefore = DrawerAlphabet.sectionsBuildCount
        view.close()
        view.open(apps)
        attach(view, 412, 915)
        assertEquals(0, counter.changed)
        assertEquals(
            sectionsBefore, DrawerAlphabet.sectionsBuildCount,
        )
        assertSame(retainedItems, adapter.items)
        adapter.unregisterAdapterDataObserver(counter)
    }

    @Test
    fun prewarmedPlanOpensWithoutCollatorBuild() {
        val apps = UiFixtures.apps(20)
        val view = flatDrawer()
        view.open(apps)
        attach(view, 412, 915)
        view.close()
        view.evictWarmPlan()
        val adapter = view.recyclerView.adapter as DrawerAdapter
        assertTrue(adapter.items.isEmpty())
        // Host prewarm: snapshot on main, build off-main.
        val inputs = view.snapshotNextOpenPlanInputs(apps)
        assertNotNull(inputs)
        val sectionsBefore = DrawerAlphabet.sectionsBuildCount
        val plan = DrawerBrowsePlanBuilder.build(inputs!!)
        assertTrue(
            DrawerAlphabet.sectionsBuildCount > sectionsBefore,
        )
        view.warmCache.store(plan)
        val afterBuild = DrawerAlphabet.sectionsBuildCount
        view.open(apps)
        attach(view, 412, 915)
        assertEquals(afterBuild, DrawerAlphabet.sectionsBuildCount)
        assertSame(plan.items, adapter.items)
    }

    @Test
    fun trimEvictsRetainedItemsAndNextOpenRebuilds() {
        val apps = UiFixtures.apps(20)
        val view = flatDrawer()
        view.open(apps)
        attach(view, 412, 915)
        view.close()
        view.evictWarmPlan()
        val adapter = view.recyclerView.adapter as DrawerAdapter
        assertTrue(adapter.items.isEmpty())
        assertNull(view.warmCache.retainedKey)
        val counter = NotifyCounter()
        adapter.registerAdapterDataObserver(counter)
        val sectionsBefore = DrawerAlphabet.sectionsBuildCount
        view.open(apps)
        attach(view, 412, 915)
        assertTrue(counter.changed > 0)
        assertTrue(
            DrawerAlphabet.sectionsBuildCount > sectionsBefore,
        )
        assertTrue(adapter.items.isNotEmpty())
        adapter.unregisterAdapterDataObserver(counter)
    }

    @Test
    fun staleSourceListOrSortInputsNeverHitTheWarmPlan() {
        // B1: a plan prewarmed from the previous opening's
        // list (hide/install/uninstall/rename since) must
        // not paint under a fresh key.
        val apps = UiFixtures.apps(20)
        val view = flatDrawer()
        view.open(apps)
        attach(view, 412, 915)
        view.close()
        view.evictWarmPlan()
        val inputs = view.snapshotNextOpenPlanInputs(apps)!!
        val plan = DrawerBrowsePlanBuilder.build(inputs)
        view.warmCache.store(plan)
        val changed = apps.drop(1)
        assertNull(
            view.warmCache.get(
                inputs.key, changed, inputs.sortInputs,
            ),
        )
        assertNull(
            view.warmCache.get(
                inputs.key, apps,
                inputs.sortInputs.copy(
                    frecencyScores = mapOf("x" to 1.0),
                ),
            ),
        )
        assertNotNull(
            view.warmCache.get(
                inputs.key, apps, inputs.sortInputs,
            ),
        )
        // Reopening with the changed list rebuilds and the
        // dropped app is gone.
        view.open(changed)
        attach(view, 412, 915)
        val adapter = view.recyclerView.adapter as DrawerAdapter
        val labels = adapter.items.filterIsInstance<
            org.fossify.home.dikciz.drawer.DrawerItem.AppEntry
            >().map { it.app.label }
        assertTrue(apps.first().label !in labels)
    }
}
