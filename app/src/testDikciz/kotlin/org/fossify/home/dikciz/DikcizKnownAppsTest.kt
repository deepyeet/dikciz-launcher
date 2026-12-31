package org.fossify.home.dikciz

import android.content.ComponentName
import java.io.File
import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Release A known-apps tier: the shipped table, its place
 * below the manifest tiers, the encryption veto, fail-soft
 * loading, and automatic filing behind its default-on
 * switch.
 */
class DikcizKnownAppsTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private var storeCount = 0

    private val model = DikcizShippedCategoryModel.model
    private val classifier = DikcizCategoryClassifierV2(model)

    private fun store(): HomeConfigStore {
        storeCount += 1
        val assets = listOf(
            File("src/dikciz/assets"),
            File("app/src/dikciz/assets"),
        ).first { it.isDirectory }
        return HomeConfigStore(
            HomeStorageEnvironment(
                sharedStorageRoot =
                    temporary.newFolder("shared$storeCount"),
                appPrivateFilesDir =
                    temporary.newFolder("files$storeCount"),
                hasSharedStorageAccess = { true },
                openAsset = { name ->
                    File(assets, name).inputStream()
                },
            ),
        )
    }

    private fun assetText(name: String): String = listOf(
        File("src/dikciz/assets/$name"),
        File("app/src/dikciz/assets/$name"),
    ).first { it.isFile }.readText()

    private fun withKnown(
        known: Map<String, DikcizAppDomain>,
    ) = DikcizCategoryClassifierV2(
        DikcizCategoryModel(
            popular = model.popular,
            bias = model.bias,
            features = model.features,
            marginThreshold = model.marginThreshold,
            manifestRoles = model.manifestRoles,
            androidCategories = model.androidCategories,
            iconWeights = model.iconWeights,
            iconCap = model.iconCap,
            megaVendors = model.megaVendors,
            known = known,
        ),
    )

    private fun bucket(domain: DikcizAppDomain?): String? =
        domain?.let {
            DikcizTaxonomy.project(it, DikcizTaxonomyAxis.Purpose)
        }

    @Test
    fun shippedTableShape() {
        assertEquals(2609, model.known.size)
        assertEquals(
            353,
            model.known.values.count { bucket(it) == "Finance" },
        )
        assertTrue(
            model.known.keys.intersect(model.popular.keys)
                .isEmpty(),
        )
        val verdict = classifier.appVerdict(
            DikcizAppClassifierSignals("ai.granola", "Granola"),
        )
        assertEquals(DikcizCategoryTierV2.KNOWN_APP, verdict.tier)
        assertEquals(75, verdict.tier.score)
        assertEquals("high", verdict.tier.confidence)
        assertTrue(verdict.tier.autoAssignEligible)
        assertEquals("Productivity", bucket(verdict.domain))
    }

    @Test
    fun popularAndManifestBeatKnown() {
        val contradicting = withKnown(
            mapOf(
                "com.chase.sig.android" to DikcizAppDomain.News,
                "zzqxv.qqzvj" to DikcizAppDomain.News,
            ),
        )
        val popular = contradicting.appVerdict(
            DikcizAppClassifierSignals(
                "com.chase.sig.android", "Chase",
            ),
        )
        assertEquals(
            DikcizCategoryTierV2.EXACT_POPULAR_APP, popular.tier,
        )
        assertEquals(DikcizAppDomain.Banking, popular.domain)
        val role = contradicting.appVerdict(
            DikcizAppClassifierSignals(
                "zzqxv.qqzvj",
                label = "",
                manifestFlags = DikcizManifestFlags(
                    capabilities = setOf(DikcizAppCapability.DIAL),
                ),
            ),
        )
        assertEquals(
            DikcizCategoryTierV2.EXPLICIT_MANIFEST_ROLE, role.tier,
        )
        assertEquals(DikcizAppDomain.DialerContacts, role.domain)
    }

    @Test
    fun everyAutoFiledAnswerIsUnchanged() {
        // A known table contradicting every popular package
        // changes no popular verdict: known sits below it.
        // (The eval rows are all popular packages.)
        val contradicting = withKnown(
            model.popular.keys.associateWith {
                DikcizAppDomain.News
            },
        )
        for (packageName in model.popular.keys) {
            val signals =
                DikcizAppClassifierSignals(packageName, "x")
            assertEquals(
                packageName,
                classifier.appVerdict(signals),
                contradicting.appVerdict(signals),
            )
        }
    }

    @Test
    fun encryptionNameIsNeverFinanceFromKnown() {
        val known = withKnown(
            mapOf(
                "org.example.bank" to DikcizAppDomain.Banking,
                "org.example.mail" to DikcizAppDomain.Email,
            ),
        )
        val vetoed = known.appVerdict(
            DikcizAppClassifierSignals(
                "org.example.bank", "PGP Bank",
            ),
        )
        assertEquals(DikcizAppDomain.PasswordAuth, vetoed.domain)
        assertFalse(vetoed.tier.autoAssignEligible)
        assertTrue(bucket(vetoed.domain) != "Finance")
        // A non-Finance known answer still beats the name
        // rule: the table knows this mail app.
        val mail = known.appVerdict(
            DikcizAppClassifierSignals(
                "org.example.mail", "Encrypted Mail",
            ),
        )
        assertEquals(DikcizCategoryTierV2.KNOWN_APP, mail.tier)
        assertEquals(DikcizAppDomain.Email, mail.domain)
        // No shipped known Finance row matches the lexicon
        // by package (the check script gates this too).
        for ((packageName, domain) in model.known) {
            if (bucket(domain) == "Finance") {
                assertFalse(
                    packageName,
                    DikcizClassifierLexicon.matchesEncryption(
                        "", packageName,
                    ),
                )
            }
        }
    }

    private fun configuration(
        autoCategorize: Boolean? = null,
        knownAppsAutoFile: Boolean? = null,
        categories: List<DikcizAppCategory> = emptyList(),
        pins: List<DikcizCategoryMembership> = emptyList(),
        dismissed: List<DikcizCategoryMembership> = emptyList(),
        excluded: List<DikcizCategoryMembership> = emptyList(),
        hidden: Set<String> = emptySet(),
    ): HomeConfiguration {
        val base = store().loadOrCreate()
        return DikcizCategories.withCategories(base, categories)
            .copy(
                categoryOrganization = DikcizCategoryOrganization(
                    pinnedMemberships = pins,
                    dismissedSuggestions = dismissed,
                ),
                drawerOrganization = DikcizDrawerOrganization(
                    taxonomyAxis = DikcizTaxonomyAxis.Purpose,
                    autoCategorizeNewApps = autoCategorize,
                    excludedMemberships = excluded,
                ),
                knownApps = DikcizKnownAppsSettings(
                    autoFile = knownAppsAutoFile,
                ),
                frecency = base.frecency.copy(
                    hidden = hidden.toList(),
                ),
            )
    }

    private fun knownApp() = DikcizOrganizeApp(
        component = "ai.granola/ai.granola.Main",
        packageName = "ai.granola",
        label = "Granola",
        verdict = classifier.appVerdict(
            DikcizAppClassifierSignals("ai.granola", "Granola"),
        ),
    )

    @Test
    fun knownAppFilesAutomaticallyUnlessSwitchOff() {
        val app = knownApp()
        fun members(configuration: HomeConfiguration) =
            DikcizCategories.effective(configuration)
                .associate { it.title to it.components }
        val filed = mapOf(
            "Productivity" to listOf(app.component),
        )
        // Default on (absent): all three paths file it.
        assertEquals(
            filed,
            members(
                DikcizCategoryAutoOrganizer.organizeFresh(
                    configuration(), listOf(app),
                ),
            ),
        )
        assertEquals(
            filed,
            members(
                DikcizCategoryAutoOrganizer.classifyNewApp(
                    configuration(autoCategorize = true),
                    listOf(app),
                )!!,
            ),
        )
        val plan = DikcizCategoryAutoOrganizer.planSwitch(
            configuration(), DikcizTaxonomyAxis.Purpose,
            listOf(app),
        )
        assertEquals(1, plan.preview.assignedCount)
        assertEquals(0, plan.preview.ungroupedCount)
        // Switch off: suggest-only on every path.
        val off = configuration(knownAppsAutoFile = false)
        assertSame(
            off,
            DikcizCategoryAutoOrganizer.organizeFresh(
                off, listOf(app),
            ),
        )
        assertNull(
            DikcizCategoryAutoOrganizer.classifyNewApp(
                configuration(
                    autoCategorize = true,
                    knownAppsAutoFile = false,
                ),
                listOf(app),
            ),
        )
        val offPlan = DikcizCategoryAutoOrganizer.planSwitch(
            off, DikcizTaxonomyAxis.Purpose, listOf(app),
        )
        assertEquals(0, offPlan.preview.assignedCount)
        assertEquals(1, offPlan.preview.ungroupedCount)
        // The new-app path still needs its own switch.
        assertNull(
            DikcizCategoryAutoOrganizer.classifyNewApp(
                configuration(autoCategorize = false), listOf(app),
            ),
        )
    }

    @Test
    fun autoFilingRespectsOwnerDecisions() {
        val app = knownApp()
        val member = DikcizCategoryMembership(
            "productivity", app.component,
        )
        val custom = DikcizAppCategory(
            "custom", "Custom", listOf(app.component),
        )
        // Pinned elsewhere: never moved.
        val pinned = configuration(
            categories = listOf(custom), pins = listOf(member),
        )
        assertSame(
            pinned,
            DikcizCategoryAutoOrganizer.organizeFresh(
                pinned, listOf(app),
            ),
        )
        // Dismissed, hand-removed and hidden: never filed.
        for (before in listOf(
            configuration(dismissed = listOf(member)),
            configuration(excluded = listOf(member)),
            configuration(hidden = setOf(app.packageName)),
        )) {
            assertSame(
                before,
                DikcizCategoryAutoOrganizer.organizeFresh(
                    before, listOf(app),
                ),
            )
            assertNull(
                DikcizCategoryAutoOrganizer.classifyNewApp(
                    before.copy(
                        drawerOrganization = before
                            .drawerOrganization.copy(
                                autoCategorizeNewApps = true,
                            ),
                    ),
                    listOf(app),
                ),
            )
        }
    }

    @Test
    fun switchDefaultsOnAndRoundTrips() {
        assertTrue(DikcizKnownAppsSettings().effectiveAutoFile)
        assertFalse(
            DikcizKnownAppsSettings(autoFile = false)
                .effectiveAutoFile,
        )
        val store = store()
        val off = configuration(knownAppsAutoFile = false)
        val document = store.configurationDocument(off)
        val launcher = document.getJSONObject("launcher")
        // The switch lives in its own sibling namespace,
        // never in the frozen drawerOrganization shape
        // older builds quarantine on unknown keys.
        assertEquals(
            false,
            launcher.getJSONObject("knownApps")
                .getBoolean("autoFile"),
        )
        assertFalse(
            launcher.optJSONObject("drawerOrganization")
                ?.has("knownAppsAutoFile") ?: false,
        )
        store.save(
            off,
            DikcizUndoContext.system(
                "testSeed", skipJournalReason = "test",
            ),
        )
        assertEquals(
            false,
            store.loadOrCreate().knownApps.autoFile,
        )
        // Absent writes nothing: untouched configs keep
        // their bytes and load under 0.119.1 rules.
        val absent = store.configurationDocument(configuration())
            .toString()
        assertFalse(absent.contains("knownApps"))
    }

    @Test
    fun knownNeverDisplacesHigherTierAtCaps() {
        // Member cap: one slot left in Finance; a popular
        // app with no usage beats a known app used daily.
        val filler = (1 until
            DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS)
            .map { "com.filler$it/com.filler$it.Main" }
        val finance = DikcizAppCategory(
            "finance", "Finance", filler,
        )
        val popular = DikcizOrganizeApp(
            component = "com.chase.sig.android/com.chase.Main",
            packageName = "com.chase.sig.android",
            label = "Chase",
            verdict = classifier.appVerdict(
                DikcizAppClassifierSignals(
                    "com.chase.sig.android", "Chase",
                ),
            ),
            frecency = 0.0,
        )
        assertEquals(
            DikcizCategoryTierV2.EXACT_POPULAR_APP,
            popular.verdict.tier,
        )
        val known = DikcizOrganizeApp(
            component = "app.phantom/app.phantom.Main",
            packageName = "app.phantom",
            label = "Phantom",
            verdict = classifier.appVerdict(
                DikcizAppClassifierSignals(
                    "app.phantom", "Phantom",
                ),
            ),
            frecency = 1000.0,
        )
        assertEquals(
            DikcizCategoryTierV2.KNOWN_APP, known.verdict.tier,
        )
        assertEquals("Finance", bucket(known.verdict.domain))
        val placed = DikcizCategoryAutoOrganizer.planSwitch(
            configuration(categories = listOf(finance)),
            DikcizTaxonomyAxis.Purpose,
            listOf(known, popular),
        ).configuration
        val members = DikcizCategories.effective(placed)
            .single { it.title == "Finance" }.components
        assertTrue(popular.component in members)
        assertFalse(known.component in members)

        // Category cap: one slot left; a bucket only a
        // known app wants opens after a stronger bucket.
        val full = (1 until
            DikcizCategoriesConfiguration.MAXIMUM_CATEGORIES)
            .map {
                DikcizAppCategory(
                    "cat$it", "Cat $it",
                    listOf("com.x$it/com.x$it.Main"),
                )
            }
        val knownOnly = knownApp()
        val stronger = DikcizOrganizeApp(
            component = "com.spotify.music/com.spotify.Main",
            packageName = "com.spotify.music",
            label = "Spotify",
            verdict = classifier.appVerdict(
                DikcizAppClassifierSignals(
                    "com.spotify.music", "Spotify",
                ),
            ),
        )
        assertTrue(
            stronger.verdict.tier !=
                DikcizCategoryTierV2.KNOWN_APP,
        )
        val switched = DikcizCategoryAutoOrganizer.planSwitch(
            configuration(categories = full),
            DikcizTaxonomyAxis.Purpose,
            listOf(knownOnly, stronger),
        ).configuration
        val names = DikcizCategories.effective(switched)
            .map { it.title }
        assertTrue(bucket(stronger.verdict.domain) in names)
        assertFalse(bucket(knownOnly.verdict.domain) in names)
    }

    @Test
    fun shareRestoreKeepsKnownAppsSwitchOff() {
        val live = JSONObject(
            """{"launcher":{"knownApps":
                {"version":1,"autoFile":false}}}""",
        )
        val staged = JSONObject(
            """{"launcher":{"home":{}}}""",
        )
        val merged = DikcizBackupV3.mergeLiveLearning(
            live, staged,
        )
        assertEquals(
            false,
            merged.getJSONObject("launcher")
                .getJSONObject("knownApps")
                .getBoolean("autoFile"),
        )
        // A shared layout never carries the switch.
        val shared = DikcizBackupV3.shareConfiguration(live)
        assertFalse(
            shared.getJSONObject("launcher").has("knownApps"),
        )
    }

    private fun launchable(packageName: String, label: String) =
        DikcizLaunchableApp(
            label = label,
            component = ComponentName(
                packageName, "$packageName.Main",
            ),
            packageName = packageName,
            componentString = "$packageName/$packageName.Main",
            userSerialNumber = 0,
        )

    @Test
    fun pinnedDismissedAndExcludedStaySuppressed() {
        val app = launchable("ai.granola", "Granola")
        val component = app.serializedTargetKey
        fun suggest(
            organization: DikcizCategoryOrganization =
                DikcizCategoryOrganization(),
            drawerOrganization: DikcizDrawerOrganization =
                DikcizDrawerOrganization(),
        ) = DikcizCategorySuggester.suggest(
            listOf(app),
            emptyList(),
            DikcizShippedCategoryModel.evidence(),
            organization = organization,
            drawerOrganization = drawerOrganization,
        ) { emptyList() }.single()
        val plain = suggest()
        assertEquals(DikcizCategoryTierV2.KNOWN_APP, plain.tier)
        assertEquals("Productivity", plain.suggestedNewCategory)
        val member =
            DikcizCategoryMembership("productivity", component)
        for (suppressed in listOf(
            suggest(
                organization = DikcizCategoryOrganization(
                    pinnedMemberships = listOf(member),
                ),
            ),
            suggest(
                organization = DikcizCategoryOrganization(
                    dismissedSuggestions = listOf(member),
                ),
            ),
            suggest(
                drawerOrganization = DikcizDrawerOrganization(
                    excludedMemberships = listOf(member),
                ),
            ),
        )) {
            assertNull(suppressed.categoryId)
            assertNull(suppressed.suggestedNewCategory)
            assertEquals(DikcizCategoryTierV2.NONE, suppressed.tier)
        }
    }

    @Test
    fun missingOrMalformedKnownTableKeepsRest() {
        val popular = assetText(
            DikcizCategoryModelAssets.POPULAR_ASSET,
        )
        val keyword = assetText(
            DikcizCategoryModelAssets.MODEL_ASSET,
        )
        for (knownText in listOf<String?>(null, "{broken", "")) {
            val logs = mutableListOf<String>()
            val parsed = DikcizCategoryModelAssets.parse(
                popular, keyword, knownText,
            ) { logs += it }
            assertTrue(parsed.known.isEmpty())
            assertEquals(model.popular, parsed.popular)
            assertTrue(parsed.features.isNotEmpty())
            if (knownText != null) {
                assertEquals(1, logs.size)
            }
        }
        // Through load(): a missing known asset is logged
        // and the rest still loads and caches.
        DikcizCategoryModelAssets.resetForTest()
        try {
            val logs = mutableListOf<String>()
            val loaded = DikcizCategoryModelAssets.load(
                log = { logs += it },
            ) { name ->
                if (name == DikcizCategoryModelAssets.KNOWN_ASSET) {
                    throw IOException("missing")
                }
                assetText(name).byteInputStream()
            }
            assertTrue(loaded.known.isEmpty())
            assertEquals(model.popular, loaded.popular)
            assertEquals(listOf("known:IOException"), logs)
        } finally {
            DikcizCategoryModelAssets.resetForTest()
        }
    }

    @Test
    fun unknownDomainNameIsRejected() {
        val logs = mutableListOf<String>()
        val parsed = DikcizCategoryModelAssets.parse(
            assetText(DikcizCategoryModelAssets.POPULAR_ASSET),
            assetText(DikcizCategoryModelAssets.MODEL_ASSET),
            """{"apps":{"a.b":0},"domains":["nope"],"version":1}""",
        ) { logs += it }
        assertTrue(parsed.known.isEmpty())
        assertEquals(
            listOf("known:IllegalArgumentException"), logs,
        )
        val outOfRange = DikcizCategoryModelAssets.parse(
            assetText(DikcizCategoryModelAssets.POPULAR_ASSET),
            assetText(DikcizCategoryModelAssets.MODEL_ASSET),
            """{"apps":{"a.b":9},"domains":["news"],"version":1}""",
        )
        assertTrue(outOfRange.known.isEmpty())
    }

    @Test
    fun loadingChangesNoConfigurationByte() {
        val store = store()
        val configuration = store.loadOrCreate()
        val before = store.configurationDocument(configuration)
            .toString()
        DikcizCategoryModelAssets.resetForTest()
        try {
            val loaded = DikcizCategoryModelAssets.load { name ->
                assetText(name).byteInputStream()
            }
            assertEquals(2609, loaded.known.size)
            DikcizCategoryClassifierV2(loaded).appVerdict(
                DikcizAppClassifierSignals("ai.granola", "Granola"),
            )
        } finally {
            DikcizCategoryModelAssets.resetForTest()
        }
        assertEquals(
            before,
            store.configurationDocument(configuration).toString(),
        )
    }

    @Test
    fun configurationWrittenAfterAcceptLoadsUnder0191Rules() {
        // Accepting a known suggestion writes only a category
        // and a pin: no tier, no new key, nothing 0.119.1
        // would reject or quarantine.
        val app = launchable("ai.granola", "Granola")
        val suggestion = DikcizCategorySuggester.suggest(
            listOf(app),
            emptyList(),
            DikcizShippedCategoryModel.evidence(),
        ) { emptyList() }.single()
        val applied = applyCategorySuggestionsTo(
            categories = emptyList(),
            organization = DikcizCategoryOrganization(),
            selected = listOf(suggestion),
            unselected = emptyList(),
        )
        assertEquals(1, applied.applied)
        val store = store()
        val configuration = DikcizCategories.withCategories(
            store.loadOrCreate(), applied.categories,
        ).copy(categoryOrganization = applied.organization)
        val document = store.configurationDocument(configuration)
            .toString()
        assertFalse(document.contains("KNOWN_APP"))
        assertFalse(document.contains("knownApps"))
        store.save(
            configuration,
            DikcizUndoContext.system(
                "testSeed", skipJournalReason = "test",
            ),
        )
        val loaded = store.loadOrCreate()
        assertEquals(
            applied.categories.map { it.id },
            DikcizCategories.effective(loaded).map { it.id },
        )
        assertEquals(
            applied.organization.pinnedMemberships,
            loaded.categoryOrganization.pinnedMemberships,
        )
        assertTrue(loaded.quarantinedNamespaces.isEmpty())
    }
}
