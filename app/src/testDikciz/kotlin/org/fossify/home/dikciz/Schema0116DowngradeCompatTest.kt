package org.fossify.home.dikciz

import java.io.File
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
 * DW-5: 0.116.0 rejects unknown keys inside
 * `launcher.categoryOrganization`, so every post-0.116.0
 * drawer setting lives in the sibling
 * `launcher.drawerOrganization` (v1), which 0.115.0 and
 * 0.116.0 both copy verbatim. These tests pin the frozen
 * 0.116.0 key sets, the absent-means-existing behaviour
 * (no silent reshuffle), quarantine isolation, and the
 * share/full backup split for the new namespace.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Schema0116DowngradeCompatTest {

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

    private val drawerOrganization = DikcizDrawerOrganization(
        categoryPresentation = DrawerCategoryPresentation.Items,
        taxonomyAxis = DikcizTaxonomyAxis.Purpose,
        autoCategorizeNewApps = true,
        sectionCollapseMode = DrawerSectionCollapseMode.OneRow,
        withinCategorySort = DrawerAppSortMode.Smart,
        categoryOrder = DrawerCategoryOrderMode.Smart,
        gestureFilterMode = DrawerGestureFilterMode.Jump,
        excludedMemberships = listOf(
            DikcizCategoryMembership(
                "travel", "com.example.maps/.MainActivity",
            ),
            DikcizCategoryMembership(
                "media", "com.example.maps/.MainActivity#u10",
            ),
        ),
    )

    @Test
    fun drawerOrganizationRoundTripsBesideFrozenNamespaces() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        store.save(
            store.loadOrCreate().copy(
                categoryOrganization = DikcizCategoryOrganization(
                    drawerBrowseMode = DrawerBrowseMode.Grouped,
                    pinnedMemberships = listOf(
                        DikcizCategoryMembership(
                            "travel", "com.example.maps/.MainActivity",
                        ),
                    ),
                ),
                drawerOrganization = drawerOrganization,
            ),
            context("write"),
        )

        val launcher = launcher(environment)
        // The frozen 0.116.0 namespace gained no keys
        // (empty dismissedSuggestions is omitted, as before).
        assertKeySubset(
            setOf(
                "version", "drawerBrowseMode", "pinnedMemberships",
                "dismissedSuggestions",
            ),
            launcher.getJSONObject("categoryOrganization"),
        )
        assertKeys(
            setOf(
                "version", "categoryPresentation", "taxonomyAxis",
                "autoCategorizeNewApps", "sectionCollapseMode",
                "withinCategorySort", "categoryOrder",
                "gestureFilterMode", "excludedMemberships",
            ),
            launcher.getJSONObject("drawerOrganization"),
        )

        val loaded = HomeConfigStore(environment)
            .loadOrCreate(ConfigParseMode.STRICT)
        assertEquals(drawerOrganization, loaded.drawerOrganization)
        assertFalse(loaded.launcherNamespaces.has("drawerOrganization"))
    }

    @Test
    fun absentDrawerOrganizationNeverReshufflesExistingInstall() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        // The shape 0.116.0 wrote: no drawerOrganization.
        store.save(
            store.loadOrCreate().copy(
                drawerOrganization = DikcizDrawerOrganization(),
            ),
            context("old"),
        )
        val before = configFile(environment).readText()
        assertFalse(before.contains("drawerOrganization"))

        val reader = HomeConfigStore(environment)
        val loaded = reader.loadOrCreate(ConfigParseMode.STRICT)
        assertTrue(loaded.drawerOrganization.isDefault)
        assertNull(loaded.drawerOrganization.taxonomyAxis)
        assertEquals(
            DrawerAppSortMode.Alphabetical,
            loaded.drawerOrganization.effectiveWithinCategorySort,
        )
        assertEquals(
            DrawerCategoryOrderMode.Custom,
            loaded.drawerOrganization.effectiveCategoryOrder,
        )
        assertFalse(
            loaded.drawerOrganization.effectiveAutoCategorizeNewApps,
        )
        reader.save(loaded, context("resave"))
        assertEquals(before, configFile(environment).readText())
    }

    @Test
    fun aBrokenDrawerOrganizationIsSetAsideNotFatal() {
        val environment = environment()
        HomeConfigStore(environment).loadOrCreate()
        val file = configFile(environment)
        val root = JSONObject(file.readText())
        root.getJSONObject("launcher").put(
            "drawerOrganization",
            JSONObject().put("version", 1)
                .put("withinCategorySort", "sideways"),
        )
        file.writeText(root.toString())

        val store = HomeConfigStore(environment)
        val loaded = store.loadOrCreate()
        assertEquals(
            DikcizDrawerOrganization(), loaded.drawerOrganization,
        )
        assertTrue(
            loaded.quarantinedNamespaces.any {
                it.key == "drawerOrganization"
            },
        )
        // The frozen namespace is unaffected by the quarantine.
        assertEquals(
            DrawerBrowseMode.Grouped,
            loaded.categoryOrganization.drawerBrowseMode,
        )
        store.save(loaded, context("resave"))
        assertEquals(
            "the raw text is kept for repair",
            "sideways",
            launcher(environment).getJSONObject("drawerOrganization")
                .getString("withinCategorySort"),
        )
    }

    @Test
    fun theCodecRejectsWhatItCannotRead() {
        fun rejects(json: String) {
            val launcher = JSONObject()
                .put("drawerOrganization", JSONObject(json))
            val failure = runCatching {
                DikcizDrawerOrganizationCodec.parseOptional(
                    launcher, "launcher",
                )
            }.exceptionOrNull()
            assertTrue("accepted: $json", failure is HomeConfigException)
        }
        rejects("""{"version":2}""")
        rejects("""{"version":1,"extra":true}""")
        rejects("""{"version":1,"taxonomyAxis":"Purpose"}""")
        rejects("""{"version":1,"autoCategorizeNewApps":"yes"}""")
        rejects("""{"version":1,"withinCategorySort":"smartest"}""")
        rejects(
            """{"version":1,"excludedMemberships":[
                {"categoryId":"travel"}]}""",
        )
        rejects(
            """{"version":1,"excludedMemberships":[
                {"categoryId":"travel","component":"nope"}]}""",
        )
        val tooMany = (0..DikcizDrawerOrganization.MAXIMUM_EXCLUDED)
            .joinToString(",") {
                """{"categoryId":"a","component":"com.example.a$it/.M"}"""
            }
        rejects("""{"version":1,"excludedMemberships":[$tooMany]}""")

        // Copy-level duplicates dedupe keep-last instead of
        // quarantining: a stale-activity twin is one decision.
        val launcher = JSONObject().put(
            "drawerOrganization",
            JSONObject(
                """{"version":1,"excludedMemberships":[
                    {"categoryId":"a","component":"com.example.a/.Old"},
                    {"categoryId":"a","component":"com.example.a/.New"},
                    {"categoryId":"a","component":"com.example.a/.New#u10"}
                ]}""",
            ),
        )
        val parsed = DikcizDrawerOrganizationCodec.parseOptional(
            launcher, "launcher",
        )
        assertEquals(
            listOf(
                "com.example.a/.New", "com.example.a/.New#u10",
            ),
            parsed.excludedMemberships.map { it.component },
        )
    }

    @Test
    fun shareKeepsStructureOnlyAndFullBackupRestoresAll() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        store.save(
            store.loadOrCreate().copy(
                drawerOrganization = drawerOrganization,
            ),
            context("seed"),
        )

        val shared = DikcizBackupV3.shareConfiguration(
            JSONObject(configFile(environment).readText()),
        )
        val sharedOrganization = shared.getJSONObject("launcher")
            .getJSONObject("drawerOrganization")
        assertKeys(
            setOf(
                "version", "categoryPresentation", "taxonomyAxis",
                "sectionCollapseMode", "withinCategorySort",
                "categoryOrder", "gestureFilterMode",
            ),
            sharedOrganization,
        )
        assertFalse("apps leak", shared.toString().contains("com.example"))
        assertFalse(shared.toString().contains("autoCategorizeNewApps"))
        assertFalse(shared.toString().contains("excludedMemberships"))

        // A namespace holding only the unshareable fields is
        // omitted from a shared layout entirely.
        val unshareableOnly = JSONObject(
            configFile(environment).readText(),
        )
        val namespace = unshareableOnly.getJSONObject("launcher")
            .getJSONObject("drawerOrganization")
        listOf(
            "categoryPresentation", "taxonomyAxis",
            "sectionCollapseMode", "withinCategorySort",
            "categoryOrder", "gestureFilterMode",
        ).forEach { namespace.remove(it) }
        assertFalse(
            DikcizBackupV3.shareConfiguration(unshareableOnly)
                .getJSONObject("launcher")
                .has("drawerOrganization"),
        )

        val backup = DikcizBackups.execute(
            environment,
            DikcizBackups.TYPE_CREATE,
            JSONObject().put("passphrase", PASSPHRASE),
        )
        store.save(
            store.loadOrCreate().copy(
                drawerOrganization = DikcizDrawerOrganization(),
            ),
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
            drawerOrganization,
            HomeConfigStore(environment)
                .loadOrCreate(ConfigParseMode.STRICT)
                .drawerOrganization,
        )
    }

    private fun assertKeySubset(
        allowed: Set<String>,
        document: JSONObject,
    ) {
        val unknown = document.keys().asSequence()
            .filter { it !in allowed }.toList()
        assertEquals(
            "keys an older build would not take",
            emptyList<String>(), unknown,
        )
    }

    private fun assertKeys(allowed: Set<String>, document: JSONObject) {
        assertKeySubset(allowed, document)
        assertEquals(
            "every allowed key is written",
            allowed,
            document.keys().asSequence().toSet(),
        )
    }

    private fun context(name: String) =
        DikcizUndoContext.system(name, skipJournalReason = "test")

    private fun environment(): HomeStorageEnvironment {
        val assets = listOf(
            File("src/dikciz/assets"), File("app/src/dikciz/assets"),
        ).first { it.isDirectory }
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
        JSONObject(configFile(environment).readText())
            .getJSONObject("launcher")

    private companion object {
        const val PASSPHRASE = "example-passphrase-123"
    }
}
