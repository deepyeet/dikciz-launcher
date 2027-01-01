package org.fossify.home.dikciz

import java.io.File
import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DrawerLayoutMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * NS-3: 0.115.0 rejects unknown keys inside `launcher.drawer`,
 * `launcher.categories` and `launcher.frecency`, and copies an
 * unknown sibling under `launcher` verbatim. So everything new
 * lives in `launcher.categoryOrganization` (and, since DW-5,
 * its sibling `launcher.drawerOrganization`), and these key
 * sets (frozen from 783c9c0c) must never grow.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Schema0115DowngradeCompatTest {

    @get:Rule
    val temporary = TemporaryFolder()

    // C1: a context-free backup states its source package
    // explicitly; production fails rather than guessing one.
    @org.junit.Before
    fun stateSourcePackage() {
        DikcizBackupRestore.sourcePackageOverride =
            FrecencyPackages.CURRENT
    }

    @org.junit.After
    fun clearSourcePackage() {
        DikcizBackupRestore.sourcePackageOverride = null
    }

    private val membership = DikcizCategoryMembership("travel", "com.example.maps/.MainActivity")

    private val organization = DikcizCategoryOrganization(
        drawerBrowseMode = DrawerBrowseMode.Grouped,
        pinnedMemberships = listOf(
            membership,
            DikcizCategoryMembership("media", "com.example.maps/.MainActivity#u10"),
        ),
        dismissedSuggestions = listOf(
            DikcizCategoryMembership("travel", "com.example.radio/.MainActivity"),
        ),
    )

    private val categories = DikcizCategoriesConfiguration(
        categories = listOf(
            DikcizAppCategory("travel", "Travel", listOf("com.example.maps/.MainActivity")),
            DikcizAppCategory("media", "Media", listOf("com.example.radio/.MainActivity")),
        ),
        materialized = true,
    )

    @Test
    fun strictNamespacesKeepTheirFrozenKeys() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        val starter = store.loadOrCreate()
        store.save(
            starter.copy(
                categories = categories,
                categoryOrganization = organization,
                drawerOrganization = DikcizDrawerOrganization(
                    taxonomyAxis = DikcizTaxonomyAxis.Purpose,
                    excludedMemberships = listOf(membership),
                ),
                drawer = DikcizDrawerConfiguration(
                    layout = DrawerLayoutMode.List,
                    // DW-3 defaults are OFF; true is the written opt-in.
                    openKeyboard = true,
                    showSuggestions = true,
                    searchHidden = true,
                ),
            ),
            context("write"),
        )

        val launcher = launcher(environment)
        assertKeys(FROZEN_DRAWER_KEYS, launcher.getJSONObject("drawer"))
        assertKeys(FROZEN_CATEGORIES_KEYS, launcher.getJSONObject("categories"))
        val stored = launcher.getJSONObject("categories").getJSONArray("categories")
        for (index in 0 until stored.length()) {
            assertKeys(FROZEN_CATEGORY_KEYS, stored.getJSONObject(index))
        }
        assertKeys(FROZEN_FRECENCY_KEYS, launcher.getJSONObject("frecency"))
        assertKeys(
            FROZEN_LAUNCHER_KEYS +
                setOf(
                    "categoryOrganization", "drawerOrganization",
                    // D29-8 sibling, kept verbatim by 0.115.
                    "smartDefaults",
                ),
            launcher,
        )
        assertEquals(128, DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS)

        val loaded = HomeConfigStore(environment).loadOrCreate(ConfigParseMode.STRICT)
        assertEquals(organization, loaded.categoryOrganization)
        assertEquals(categories, loaded.categories)
        // Nothing of ours is left in the pass-through bag to be written twice.
        assertFalse(loaded.launcherNamespaces.has("categoryOrganization"))
        assertFalse(loaded.launcherNamespaces.has("drawerOrganization"))
        assertEquals(
            DikcizTaxonomyAxis.Purpose,
            loaded.drawerOrganization.taxonomyAxis,
        )
    }

    @Test
    fun anUntouchedOldConfigStaysByteIdenticalAndAlphabetical() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        // The shape 0.115.0 wrote: no organisation at all.
        store.save(
            store.loadOrCreate().copy(categoryOrganization = DikcizCategoryOrganization()),
            context("old"),
        )
        val before = configFile(environment).readText()
        assertFalse(before.contains("categoryOrganization"))

        val reader = HomeConfigStore(environment)
        val loaded = reader.loadOrCreate(ConfigParseMode.STRICT)
        assertNull(loaded.categoryOrganization.drawerBrowseMode)
        assertEquals(
            DrawerBrowseMode.Alphabetical,
            loaded.categoryOrganization.effectiveDrawerBrowseMode,
        )
        reader.save(loaded, context("resave"))
        assertEquals(before, configFile(environment).readText())
    }

    @Test
    fun aFreshInstallStartsGrouped() {
        val environment = environment()
        val fresh = HomeConfigStore(environment).loadOrCreate()
        assertEquals(DrawerBrowseMode.Grouped, fresh.categoryOrganization.drawerBrowseMode)
        assertEquals(
            "{\"version\":1,\"drawerBrowseMode\":\"grouped\"}",
            launcher(environment).getJSONObject("categoryOrganization").toString(),
        )
    }

    @Test
    fun aBrokenOrganisationIsSetAsideNotFatal() {
        val environment = environment()
        HomeConfigStore(environment).loadOrCreate()
        val file = configFile(environment)
        val root = JSONObject(file.readText())
        val broken = JSONObject().put("version", 1).put("drawerBrowseMode", "sideways")
        root.getJSONObject("launcher").put("categoryOrganization", broken)
        file.writeText(root.toString())

        val store = HomeConfigStore(environment)
        val loaded = store.loadOrCreate()
        assertEquals(DikcizCategoryOrganization(), loaded.categoryOrganization)
        assertTrue(loaded.quarantinedNamespaces.any { it.key == "categoryOrganization" })
        store.save(loaded, context("resave"))
        assertEquals(
            "the raw text is kept for repair",
            "sideways",
            launcher(environment).getJSONObject("categoryOrganization")
                .getString("drawerBrowseMode"),
        )
    }

    @Test
    fun theCodecRejectsWhatItCannotRead() {
        fun rejects(json: String) {
            val launcher = JSONObject().put("categoryOrganization", JSONObject(json))
            val failure = runCatching {
                DikcizCategoryOrganizationCodec.parseOptional(launcher, "launcher")
            }.exceptionOrNull()
            assertTrue("accepted: $json", failure is HomeConfigException)
        }
        rejects("""{"version":2}""")
        rejects("""{"version":1,"extra":true}""")
        rejects("""{"version":1,"drawerBrowseMode":"Grouped"}""")
        rejects("""{"version":1,"pinnedMemberships":[{"categoryId":"travel"}]}""")
        rejects("""{"version":1,"pinnedMemberships":[{"categoryId":"travel","component":"nope"}]}""")
        rejects(
            """{"version":1,"dismissedSuggestions":[
                {"categoryId":"a","component":"com.example.a/.M"},
                {"categoryId":"a","component":"com.example.a/.M"}]}""",
        )
        val tooMany = (0..DikcizCategoryOrganization.MAXIMUM_MEMBERSHIPS).joinToString(",") {
            """{"categoryId":"a","component":"com.example.a$it/.M"}"""
        }
        rejects("""{"version":1,"pinnedMemberships":[$tooMany]}""")
    }

    @Test
    fun fullBackupRestoresEverythingAndShareKeepsOnlyTheMode() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        store.save(
            store.loadOrCreate().copy(
                categories = categories,
                categoryOrganization = organization,
            ),
            context("seed"),
        )

        val shared = DikcizBackupV3.shareConfiguration(
            JSONObject(configFile(environment).readText()),
        )
        assertEquals(
            "{\"version\":1,\"drawerBrowseMode\":\"grouped\"}",
            shared.getJSONObject("launcher").getJSONObject("categoryOrganization").toString(),
        )
        assertFalse("apps leak", shared.toString().contains("com.example"))

        val pinsOnly = JSONObject(configFile(environment).readText())
        pinsOnly.getJSONObject("launcher").getJSONObject("categoryOrganization")
            .remove("drawerBrowseMode")
        assertFalse(
            DikcizBackupV3.shareConfiguration(pinsOnly)
                .getJSONObject("launcher").has("categoryOrganization"),
        )

        val backup = DikcizBackups.execute(
            environment,
            DikcizBackups.TYPE_CREATE,
            JSONObject().put("passphrase", PASSPHRASE),
        )
        store.save(
            store.loadOrCreate().copy(categoryOrganization = DikcizCategoryOrganization()),
            context("diverge"),
        )
        val preview = DikcizBackups.execute(
            environment,
            DikcizBackups.TYPE_PREVIEW,
            JSONObject()
                .put("path", backup.getString("path"))
                .put("passphrase", PASSPHRASE),
        )
        val restored = DikcizBackups.execute(
            environment,
            DikcizBackups.TYPE_RESTORE,
            JSONObject()
                .put("previewId", preview.getString("previewId"))
                .put("sha256", preview.getString("sha256"))
                .put("confirm", true),
        )
        assertEquals("restored", restored.getString("state"))
        assertEquals(
            organization,
            HomeConfigStore(environment).loadOrCreate(ConfigParseMode.STRICT).categoryOrganization,
        )
    }

    private fun assertKeys(allowed: Set<String>, document: JSONObject) {
        val unknown = document.keys().asSequence().filter { it !in allowed }.toList()
        assertEquals("keys 0.115.0 would not take", emptyList<String>(), unknown)
    }

    private fun context(name: String) =
        DikcizUndoContext.system(name, skipJournalReason = "test")

    private fun environment(): HomeStorageEnvironment {
        val assets = listOf(File("src/dikciz/assets"), File("app/src/dikciz/assets"))
            .first { it.isDirectory }
        return HomeStorageEnvironment(
            sharedStorageRoot = temporary.newFolder(),
            appPrivateFilesDir = temporary.newFolder(),
            hasSharedStorageAccess = { true },
            openAsset = { name -> File(assets, name).inputStream() },
        )
    }

    private fun configFile(environment: HomeStorageEnvironment): File =
        environment.sharedStorageRoot.walkTopDown()
            .first { it.isFile && it.name == "config.json" }

    private fun launcher(environment: HomeStorageEnvironment): JSONObject =
        JSONObject(configFile(environment).readText()).getJSONObject("launcher")

    private companion object {
        const val PASSPHRASE = "example-passphrase-123"

        val FROZEN_DRAWER_KEYS =
            setOf("layout", "openKeyboard", "showSuggestions", "searchHidden")
        val FROZEN_CATEGORIES_KEYS = setOf("version", "categories")
        val FROZEN_CATEGORY_KEYS = setOf("id", "title", "components")
        val FROZEN_FRECENCY_KEYS = setOf(
            "version", "weights", "halfLifeDays", "windowDays", "pins", "boosts",
            "exclusions", "hidden", "archived", "preset", "tempPins", "demotions",
            "dontLearn", "aliases", "hysteresisMargin", "churnBudgetPerDay",
            "suggestionsEnabled", "dockVariableSlotEnabled", "chargingContext",
            "bluetoothContext", "calendarChip", "unlockPageAutoSelect",
            "unlockPageRules", "negativeSignals", "coldStartGrace",
            "seasonalReactivation", "freezeStartedAtEpochMilliseconds",
            "freezeUntilEpochMilliseconds", "freezeLabel", "tags", "notes",
            "smartGroups", "savedSearches", "providerConditionalRanking",
            "catalogAliasesEnabled", "newInstallBoostEnabled", "graphSearchEnabled",
            "queryPriorEnabled", "graphSurfacesEnabled",
        )
        val FROZEN_LAUNCHER_KEYS = setOf(
            "home", "chrome", "frecency", "gestures", "searchProviders", "profiles",
            "categories", "appearance", "appNames", "drawer",
        )
    }
}
