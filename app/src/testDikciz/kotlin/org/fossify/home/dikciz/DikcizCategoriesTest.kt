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
 * validation, drag-move semantics, widget codec, and the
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

    @Test
    fun widgetCodecDefaultsAndRoundTrip() {
        val widget = CategoriesHomeWidget(
            id = "categories", title = "Categories",
            enabled = true, cell = cell,
        )
        val json = JSONObject()
        DikcizCategoriesWidgetCodec.write(json, widget)
        assertFalse(json.has("topCount"))
        assertFalse(json.has("showSearch"))
        assertNull(DikcizCategoriesWidgetCodec.parseTopCount(json, "w"))
        assertTrue(DikcizCategoriesWidgetCodec.parseShowSearch(json, "w"))

        val custom = widget.copy(topCount = 0, showSearch = false)
        val customJson = JSONObject()
        DikcizCategoriesWidgetCodec.write(customJson, custom)
        assertEquals(
            0, DikcizCategoriesWidgetCodec.parseTopCount(customJson, "w"),
        )
        assertFalse(
            DikcizCategoriesWidgetCodec.parseShowSearch(customJson, "w"),
        )
        try {
            DikcizCategoriesWidgetCodec.parseTopCount(
                JSONObject().put("topCount", 17), "w",
            )
            fail("expected HomeConfigException")
        } catch (expected: HomeConfigException) {
            // expected
        }
    }

    @Test
    fun suggesterLexiconIntoCoveringCategory() {
        val categories = listOf(
            DikcizAppCategory(
                "money", "Money", listOf("com.bank/com.bank.Main"),
            ),
        )
        val suggestions = DikcizCategorySuggester.suggest(
            listOf(app("Wallet Pay", "com.wallet.pay")),
            categories,
        ) { listOf(app("Bank", "com.bank")) }
        assertEquals(1, suggestions.size)
        assertEquals("money", suggestions[0].categoryId)
        assertTrue(suggestions[0].reasons.isNotEmpty())
    }

    @Test
    fun suggesterNewCategoryAndNone() {
        val suggestions = DikcizCategorySuggester.suggest(
            listOf(
                app("Flight Booker", "com.flight.booker"),
                app("Zqxjk", "com.zqxjk"),
            ),
            emptyList(),
        ) { emptyList() }
        val flight = suggestions.first { it.packageName == "com.flight.booker" }
        assertEquals("Travel", flight.suggestedNewCategory)
        assertNull(flight.categoryId)
        val none = suggestions.first { it.packageName == "com.zqxjk" }
        assertEquals("none", none.confidence)
        assertNull(none.categoryId)
        assertNull(none.suggestedNewCategory)
    }

    @Test
    fun suggesterAiDevSystemLexicon() {
        // 0.80.0: the owner's actual category titles (AI,
        // Dev, System, Productivity) are lexicon canonicals,
        // so ungrouped apps land in them instead of one
        // giant Other/Ungrouped bucket.
        val suggestions = DikcizCategorySuggester.suggest(
            listOf(
                app("Gemini", "com.google.android.apps.bard"),
                app("Termux", "com.termux"),
                app("Settings", "com.android.settings"),
                app("Fastmail", "com.fastmail.app"),
                app("WeChat", "com.tencent.mm"),
                app("Lutron", "com.lutron.mmw"),
            ),
            emptyList(),
        ) { emptyList() }
        val byLabel = suggestions.associateBy { it.label }
        assertEquals("AI", byLabel["Gemini"]?.suggestedNewCategory)
        assertEquals("Dev", byLabel["Termux"]?.suggestedNewCategory)
        assertEquals("System", byLabel["Settings"]?.suggestedNewCategory)
        assertEquals(
            "Productivity",
            byLabel["Fastmail"]?.suggestedNewCategory,
        )
        assertEquals("Social", byLabel["WeChat"]?.suggestedNewCategory)
        assertEquals("Home", byLabel["Lutron"]?.suggestedNewCategory)
    }

    @Test
    fun suggesterSecurityAndChromePlacement() {
        // 0.83.0 audit: 1Password is Security (not Finance,
        // not System) and Chrome is Productivity (not
        // System). "1password" must tokenize to "password"
        // or it matches no keyword at all.
        val suggestions = DikcizCategorySuggester.suggest(
            listOf(
                app("1Password", "com.onepassword.android"),
                app("Chrome", "com.android.chrome"),
                app("AdGuard VPN", "com.adguard.vpn"),
            ),
            emptyList(),
        ) { emptyList() }
        val byLabel = suggestions.associateBy { it.label }
        assertEquals(
            "Security",
            byLabel["1Password"]?.suggestedNewCategory,
        )
        assertEquals(
            "Productivity",
            byLabel["Chrome"]?.suggestedNewCategory,
        )
        assertEquals(
            "Security",
            byLabel["AdGuard VPN"]?.suggestedNewCategory,
        )
    }

    @Test
    fun suggesterMemberTokenOverlap() {
        val categories = listOf(
            DikcizAppCategory(
                "reading", "Reading", listOf("com.reader/com.reader.Main"),
            ),
        )
        val suggestions = DikcizCategorySuggester.suggest(
            listOf(app("Reading Reader", "com.other.readerplus")),
            categories,
        ) { listOf(app("Reader", "com.reader")) }
        assertEquals("reading", suggestions[0].categoryId)
    }
}
