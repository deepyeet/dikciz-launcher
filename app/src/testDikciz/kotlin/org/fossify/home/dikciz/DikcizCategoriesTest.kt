package org.fossify.home.dikciz

import android.content.ComponentName
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 0.78.0 first-class app categories: implicit derivation from
 * enabled app-group widgets, materialisation, codec
 * validation, drag-move semantics, and the
 * local membership suggester. Pure logic; rendering and MCP
 * dispatch ride the activity.
 */
class DikcizCategoriesTest {
    private val cell = DikcizGridRectangle(
        column = 0, row = 0, columnSpan = 2, rowSpan = 2,
    )

    private fun group(
        id: String,
        title: String,
        components: List<String>,
        enabled: Boolean = true,
    ) = AppGroupHomeWidget(
        id = id, title = title, components = components,
        enabled = enabled, cell = cell,
    )

    private fun configuration(
        widgets: List<HomeWidget>,
        categories: DikcizCategoriesConfiguration =
            DikcizCategoriesConfiguration(),
    ) = HomeConfiguration(
        version = 1,
        limits = DikcizLimits(
            maxConfigBytes = 1_000_000, maxComponentCharacters = 512,
            maxHtmlWidgetDocumentBytes = 262_144,
            maxHtmlWidgetsPerPage = 8, maxIdentifierCharacters = 64,
            maxPages = 16, maxTextCharacters = 4096,
            maxTitleCharacters = 128, maxWidgetsPerPage = 64,
        ),
        logging = DikcizLoggingConfiguration(
            DikcizLogLevel.Info, 7, 16 * 1024 * 1024,
        ),
        rootNamespaces = JSONObject(),
        launcherNamespaces = JSONObject(),
        homePageID = "home",
        selectedPageID = "home",
        pages = listOf(
            HomePage(
                id = "home", title = "Home",
                position = PagePosition(0, 0), widgets = widgets,
            ),
        ),
        categories = categories,
    )

    private fun app(label: String, packageName: String) =
        DikcizLaunchableApp(
            label = label,
            component = ComponentName(packageName, "$packageName.Main"),
            packageName = packageName,
            componentString = "$packageName/$packageName.Main",
        )

    @Test
    fun implicitCategoriesDeriveFromEnabledGroupsOnly() {
        val config = configuration(
            listOf(
                group("money", "Money", listOf("com.bank/com.bank.Main")),
                group(
                    "old", "Old",
                    listOf("com.old/com.old.Main"), enabled = false,
                ),
                group("fun", "Fun", listOf("com.game/com.game.Main")),
            ),
        )
        val effective = DikcizCategories.effective(config)
        assertEquals(listOf("money", "fun"), effective.map { it.id })
        assertEquals(
            setOf("com.bank", "com.game"),
            DikcizCategories.groupedPackages(effective),
        )
        assertFalse(DikcizCategories.isMaterialized(config))
    }

    @Test
    fun implicitCategoriesDedupeCopyLevelDuplicates() {
        // Legacy groups were never validated copy-level; the
        // same copy under two activities must collapse (work
        // copy stays), or materialising on classify fails.
        val config = configuration(
            listOf(
                group(
                    "money", "Money",
                    listOf(
                        "com.bank/com.bank.OldMain",
                        "com.bank/com.bank.NewMain",
                        "com.bank/com.bank.WorkMain#u10",
                    ),
                ),
            ),
        )
        assertEquals(
            listOf(
                "com.bank/com.bank.NewMain",
                "com.bank/com.bank.WorkMain#u10",
            ),
            DikcizCategories.effective(config)
                .single().components,
        )
    }

    @Test
    fun movedReplacesStaleSameCopyAndUngroupsCopyLevel() {
        val categories = listOf(
            DikcizAppCategory(
                "money", "Money",
                listOf("com.bank/com.bank.OldMain"),
            ),
            DikcizAppCategory("fun", "Fun", emptyList()),
        )
        val moved = DikcizCategories.moved(
            categories, "com.bank/com.bank.NewMain",
            fromCategoryId = "fun", toCategoryId = "money",
        )!!
        assertEquals(
            listOf("com.bank/com.bank.NewMain"),
            moved[0].components,
        )
        val ungrouped = DikcizCategories.moved(
            categories, "com.bank/com.bank.NewMain",
            fromCategoryId = null, toCategoryId = null,
        )!!
        assertTrue(ungrouped[0].components.isEmpty())
    }

    @Test
    fun materialisedListWinsOverGroups() {
        val config = configuration(
            listOf(group("money", "Money", listOf("com.bank/com.bank.Main"))),
            DikcizCategoriesConfiguration(
                categories = listOf(
                    DikcizAppCategory(
                        "finance", "Finance",
                        listOf("com.bank/com.bank.Main"),
                    ),
                ),
                materialized = true,
            ),
        )
        assertEquals(
            listOf("finance"),
            DikcizCategories.effective(config).map { it.id },
        )
        // Empty materialised list stays materialised (no
        // resurrection of the implicit derivation).
        val emptied = DikcizCategories.withCategories(config, emptyList())
        assertTrue(emptied.categories.materialized)
        assertTrue(DikcizCategories.effective(emptied).isEmpty())
    }

    @Test
    fun codecRoundTripAndAbsentNamespace() {
        val absent = DikcizCategoriesCodec.parseOptional(
            JSONObject(), "launcher",
        )
        assertFalse(absent.materialized)
        val materialised = DikcizCategoriesConfiguration(
            categories = listOf(
                DikcizAppCategory(
                    "money", "Money",
                    listOf("com.bank/.Main", "com.card/com.card.Main"),
                ),
                DikcizAppCategory("empty", "Empty"),
            ),
            materialized = true,
        )
        val json = with(DikcizCategoriesCodec) { materialised.toJson() }
        val parsed = DikcizCategoriesCodec.parseOptional(
            JSONObject().put("categories", json), "launcher",
        )
        assertEquals(materialised, parsed)
    }

    @Test
    fun codecRejectsDuplicatesAndBadComponents() {
        fun expectFailure(categories: List<DikcizAppCategory>) {
            try {
                DikcizCategoriesCodec.validate(
                    DikcizCategoriesConfiguration(categories, true),
                    "launcher.categories",
                )
                fail("expected HomeConfigException for $categories")
            } catch (expected: HomeConfigException) {
                // expected
            }
        }
        expectFailure(
            listOf(
                DikcizAppCategory("money", "Money"),
                DikcizAppCategory("MONEY", "Money again"),
            ),
        )
        expectFailure(
            listOf(
                DikcizAppCategory(
                    "money", "Money",
                    listOf("com.bank/.Main", "com.bank/com.bank.Other"),
                ),
            ),
        )
        expectFailure(
            listOf(
                DikcizAppCategory("money", "Money", listOf("not a component")),
            ),
        )
        expectFailure(
            (1..DikcizCategoriesConfiguration.MAXIMUM_CATEGORIES + 1).map {
                DikcizAppCategory("cat-$it", "Cat $it")
            },
        )
    }

    @Test
    fun slugIdsDedupe() {
        val existing = listOf(DikcizAppCategory("money-apps", "Money Apps"))
        assertEquals(
            "money-apps-2",
            DikcizCategories.newCategoryId("Money Apps!", existing),
        )
        assertEquals(
            "category",
            DikcizCategories.newCategoryId("!!!", emptyList()),
        )
    }

    @Test
    fun movedSemantics() {
        val categories = listOf(
            DikcizAppCategory(
                "a", "A",
                listOf("com.x/com.x.Main", "com.y/com.y.Main"),
            ),
            DikcizAppCategory("b", "B", listOf("com.x/com.x.Main")),
        )
        // A -> B: leaves A, already in B, other membership kept.
        val toB = DikcizCategories.moved(
            categories, "com.x/com.x.Main", "a", "b",
        )!!
        assertEquals(
            listOf("com.y/com.y.Main"), toB[0].components,
        )
        assertEquals(listOf("com.x/com.x.Main"), toB[1].components)
        // A -> Ungrouped removes only the A membership.
        val ungrouped = DikcizCategories.moved(
            categories, "com.x/com.x.Main", "a", null,
        )!!
        assertEquals(listOf("com.x/com.x.Main"), ungrouped[1].components)
        // Top row -> Ungrouped removes every membership.
        val ungroupAll = DikcizCategories.moved(
            categories, "com.x/com.x.Main", null, null,
        )!!
        assertTrue(ungroupAll.all { "com.x" !in it.packages })
        // Top/Ungrouped -> category adds, keeping others.
        val added = DikcizCategories.moved(
            categories, "com.y/com.y.Main", null, "b",
        )!!
        assertEquals(
            setOf("com.x", "com.y"), added[1].packages,
        )
        assertEquals(setOf("com.x", "com.y"), added[0].packages)
        // Same section and no-change drops return null.
        assertNull(
            DikcizCategories.moved(categories, "com.x/com.x.Main", "a", "a"),
        )
        assertNull(
            DikcizCategories.moved(categories, "com.z/com.z.Main", null, null),
        )
    }

    @Test
    fun frecencyOrderPinsThenScoreThenLabel() {
        val apps = listOf(
            app("Beta", "com.beta"),
            app("alpha", "com.alpha"),
            app("Pinned", "com.pinned"),
            app("Unused", "com.unused"),
        )
        val ordered = DikcizCategories.frecencyOrder(
            apps,
            packageName = { it.packageName },
            label = { it.label },
            scores = mapOf("com.beta" to 5.0, "com.alpha" to 5.0),
            pinIndexByPackage = mapOf("com.pinned" to 0),
        )
        assertEquals(
            listOf("Pinned", "alpha", "Beta", "Unused"),
            ordered.map { it.label },
        )
    }

    @Test
    fun frecencyOrderFullTiesKeepInputOrderAndKeysComputedOnce() {
        // No final tiebreak: equal pin, score and lowercased
        // label keep input order (stable sort), including
        // labels that differ only by case.
        val apps = listOf(
            app("beta", "com.one"),
            app("Beta", "com.two"),
            app("BETA", "com.three"),
            app("alpha", "com.four"),
        )
        var labelCalls = 0
        var packageCalls = 0
        val ordered = DikcizCategories.frecencyOrder(
            apps,
            packageName = { packageCalls += 1; it.packageName },
            label = { labelCalls += 1; it.label },
            scores = mapOf(
                "com.one" to 5.0, "com.two" to 5.0,
                "com.three" to 5.0, "com.four" to 5.0,
            ),
            pinIndexByPackage = emptyMap(),
        )
        assertEquals(
            listOf("alpha", "beta", "Beta", "BETA"),
            ordered.map { it.label },
        )
        // Decorated sort: keys precomputed once per item,
        // not once per comparison.
        assertEquals(apps.size, labelCalls)
        assertEquals(apps.size, packageCalls)
    }

    private fun suggest(
        apps: List<DikcizLaunchableApp>,
        categories: List<DikcizAppCategory> = emptyList(),
        drawerOrganization: DikcizDrawerOrganization =
            DikcizDrawerOrganization(),
        members: (DikcizAppCategory) -> List<DikcizLaunchableApp> =
            { emptyList() },
    ) = DikcizCategorySuggester.suggest(
        apps,
        categories,
        DikcizShippedCategoryModel.evidence(apps),
        drawerOrganization = drawerOrganization,
        memberApps = members,
    )

    @Test
    fun suggesterIntoCoveringCategory() {
        // A legacy title covers the purpose bucket, so no
        // second finance category is proposed.
        val categories = listOf(
            DikcizAppCategory(
                "money", "Money", listOf("com.bank/com.bank.Main"),
            ),
        )
        val suggestion = suggest(
            listOf(app("PayPal", "com.paypal.android.p2pmobile")),
            categories,
        ) { listOf(app("Bank", "com.bank")) }.single()
        assertEquals("money", suggestion.categoryId)
        assertNull(suggestion.suggestedNewCategory)
        assertEquals(
            DikcizCategoryTierV2.EXACT_POPULAR_APP,
            suggestion.tier,
        )
        assertTrue(suggestion.reasons.isNotEmpty())
    }

    @Test
    fun suggesterNewCategoryAndNone() {
        val suggestions = suggest(
            listOf(
                app("Booking.com", "com.booking"),
                app("Zqxjk", "com.zqxjk"),
            ),
        )
        val flight = suggestions.first { it.packageName == "com.booking" }
        assertEquals("Travel & Transit", flight.suggestedNewCategory)
        assertNull(flight.categoryId)
        val none = suggestions.first { it.packageName == "com.zqxjk" }
        assertEquals("none", none.confidence)
        assertEquals(DikcizCategoryTierV2.NONE, none.tier)
        assertNull(none.categoryId)
        assertNull(none.suggestedNewCategory)
    }

    @Test
    fun suggesterFollowsTaxonomyAxis() {
        val apps = listOf(
            app("Termux", "com.termux"),
            app("Fastmail", "com.fastmail.app"),
            app("WeChat", "com.tencent.mm"),
            app("AdGuard VPN", "com.adguard.vpn"),
        )
        fun titles(axis: DikcizTaxonomyAxis?) = suggest(
            apps,
            drawerOrganization =
                DikcizDrawerOrganization(taxonomyAxis = axis),
        ).associate { it.label to it.suggestedNewCategory }
        // No axis chosen reads as purpose.
        val purpose = titles(null)
        assertEquals(purpose, titles(DikcizTaxonomyAxis.Purpose))
        assertEquals("Utilities & Control", purpose["Termux"])
        assertEquals("Communication", purpose["Fastmail"])
        assertEquals("Communication", purpose["WeChat"])
        assertEquals("Security & Privacy", purpose["AdGuard VPN"])
        val context = titles(DikcizTaxonomyAxis.LifeContext)
        assertEquals("Home & Device", context["Termux"])
        assertEquals("People", context["WeChat"])
        assertEquals("Work & Focus", context["AdGuard VPN"])
        assertTrue(
            titles(DikcizTaxonomyAxis.None).values.all { it == null },
        )
    }

    @Test
    fun suggesterMemberCentroidForUnknownWords() {
        val categories = listOf(
            DikcizAppCategory(
                "gadgets",
                "Gadgets",
                listOf("com.flumox.gizmo/com.flumox.gizmo.Main"),
            ),
        )
        val suggestion = suggest(
            listOf(app("Flumox Quibble", "org.quibble.flumox")),
            categories,
        ) { listOf(app("Flumox Gizmo", "com.flumox.gizmo")) }.single()
        assertEquals("gadgets", suggestion.categoryId)
        assertEquals(
            DikcizCategoryTierV2.MEMBER_CENTROID,
            suggestion.tier,
        )
    }

}
