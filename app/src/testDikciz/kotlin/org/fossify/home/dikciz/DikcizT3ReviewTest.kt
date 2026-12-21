package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.Before

/**
 * T3 review blockers (0.43.1): one hidden-authority predicate,
 * hide-leak surfaces, explain privacy, analytics correctness, G1
 * usage grant, and model-surface ordering. Pure-logic only;
 * activity/view wiring is covered by the helpers these tests pin.
 */
class DikcizT3ReviewTest {
    @Before
    fun installEmptyPolicy() {
        // Policy fails closed unattached; production attaches in
        // Application.onCreate, tests install the empty document.
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

    private val now = 200L * DikcizFrecencyScoring.DAY_MILLISECONDS

    private fun access(vararg permissions: String) = DikcizRemoteAccess(
        "0123456789abcdef", "test", permissions.toSet(),
    ) { true }

    private fun tokenActor(vararg permissions: String) =
        DikcizActor.token(access(*permissions))

    // ---- 1. One predicate, handler gate per bundle ----------------

    @Test
    fun hiddenAuthorityPredicatePerBundle() {
        // Authorized: every bundle/grant the docs name, including
        // the apps.read.v3 path that remote policy allowed but the
        // old handler probe rejected.
        for (bundle in listOf(
            "apps.read.v3", "launcher.read.v3", "launcher.edit.v4",
            "command.frecencyGet", "command.appCatalogue",
            "command.configGet",
        )) {
            val actor = tokenActor(bundle)
            assertTrue(bundle, DikcizActorPipeline.maySeeHidden(actor))
            // Handler gate (requireHiddenAuthority) agrees.
            DikcizActorPipeline.requireHiddenAuthority(actor)
            // Remote policy delegates to the same predicate.
            assertTrue(
                bundle,
                DikcizRemotePolicy.maySeeHiddenRemote(access(bundle)),
            )
            // And includeHidden permits agree for catalogue holders.
            if (bundle != "command.configGet") {
                assertTrue(
                    bundle,
                    DikcizRemotePolicy.permits(
                        access(bundle), "appCatalogue",
                        JSONObject().put("includeHidden", true),
                    ) || bundle == "command.frecencyGet",
                )
            }
        }
        // apps.read.v3 includeHidden through every handler variant.
        for (type in listOf("appCatalogue", "frecencyExplain", "usageAnalytics")) {
            assertTrue(
                type,
                DikcizRemotePolicy.permits(
                    access("apps.read.v3"), type,
                    JSONObject().put("includeHidden", true),
                ),
            )
        }
        // Denied: pre-T3 bundles and narrow grants.
        for (bundle in listOf(
            "apps.read", "apps.read.v2", "launcher.read",
            "launcher.read.v2", "launcher.edit", "launcher.edit.v2",
            "launcher.edit.v3", "ui.read", "ui.control",
            "screen.capture", "notifications.read",
            "command.appCatalogue.sort.frecency",
            "command.appCatalogue.sort.label",
            "command.frecencyExplain", "command.usageAnalytics",
        )) {
            val actor = tokenActor(bundle)
            assertFalse(bundle, DikcizActorPipeline.maySeeHidden(actor))
            assertFalse(
                bundle,
                DikcizRemotePolicy.maySeeHiddenRemote(access(bundle)),
            )
            try {
                DikcizActorPipeline.requireHiddenAuthority(actor)
                fail("expected denial: $bundle")
            } catch (expected: DikcizAutomationRequestException) {
                assertEquals(
                    DikcizActorPipeline.ERROR_DENIED, expected.code,
                )
            }
        }
        // Narrow explicit grants do not pass.
        assertFalse(DikcizActorPipeline.maySeeHidden(
            tokenActor("command.appCatalogue.sort.foreground")))
        assertFalse(DikcizActorPipeline.maySeeHidden(
            tokenActor("command.frecencyExplain")))
        assertFalse(DikcizActorPipeline.maySeeHidden(null))
        assertFalse(DikcizActorPipeline.maySeeHidden(
            DikcizActor.htmlWidget("1H1V-x")))
        assertTrue(DikcizActorPipeline.maySeeHidden(
            DikcizActor.ownerUi("home")))
    }

    // ---- 5. G1 usage grant -----------------------------------------

    @Test
    fun usageGrantGainsNoExplainAnalyticsOrFrecencySort() {
        val usage = tokenActor("apps.read.v2")
        // Pre-existing capability stays.
        assertTrue(DikcizActorPipeline.allowsCommand(
            usage, "appCatalogue", JSONObject().put("sort", "foreground")))
        // New T3 reads do not ride the old bundle.
        assertFalse(DikcizActorPipeline.allowsCommand(
            usage, "frecencyExplain", JSONObject()))
        assertFalse(DikcizActorPipeline.allowsCommand(
            usage, "usageAnalytics", JSONObject()))
        assertFalse(DikcizActorPipeline.allowsCommand(
            usage, "appCatalogue", JSONObject().put("sort", "frecency")))

        val reader = tokenActor(
            "command.frecencyExplain", "command.usageAnalytics",
            "command.appCatalogue.sort.frecency",
        )
        assertTrue(DikcizActorPipeline.allowsCommand(
            reader, "frecencyExplain", JSONObject()))
        assertTrue(DikcizActorPipeline.allowsCommand(
            reader, "usageAnalytics", JSONObject()))
        assertTrue(DikcizActorPipeline.allowsCommand(
            reader, "appCatalogue", JSONObject().put("sort", "frecency")))
        // Explicit reads alone: no includeHidden, no config, no dock
        // usage identity (foreground cell still denied).
        assertFalse(DikcizActorPipeline.allowsCommand(
            reader, "frecencyExplain",
            JSONObject().put("includeHidden", true)))
        assertFalse(DikcizActorPipeline.allowsCommand(
            reader, "frecencyGet", JSONObject()))
        assertFalse(DikcizActorPipeline.mayReadUsage(reader))

        // Plus hidden authority: includeHidden variants open.
        val both = tokenActor(
            "command.frecencyExplain", "command.usageAnalytics",
            "command.appCatalogue.sort.frecency", "command.frecencyGet",
        )
        assertTrue(DikcizActorPipeline.allowsCommand(
            both, "frecencyExplain",
            JSONObject().put("includeHidden", true)))
        assertTrue(DikcizActorPipeline.maySeeHidden(both))
    }

    // ---- 2. Hide leaks (pure projections) --------------------------

    @Test
    fun widgetDocumentRedactsCustomTitleAndMemberCount() {
        val hidden = setOf("com.hidden")
        val page = HomePage(
            id = "p1", title = "Home",
            position = PagePosition(0, 0),
            widgets = emptyList(),
        )
        val appWidget = AppHomeWidget(
            id = "w1", title = "Notes",
            component = "com.hidden/.Main",
            displayStyle = AppWidgetDisplayStyle.IconWithLabel,
            enabled = true,
            cell = DikcizGridRectangle(0, 0, 1, 1),
        )
        val redacted = DikcizWebWidgetContext.widgetDocument(
            page, appWidget, hiddenPackages = hidden,
        )
        assertTrue(redacted.isNull("title"))
        val visible = DikcizWebWidgetContext.widgetDocument(
            page, appWidget, hiddenPackages = emptySet(),
        )
        assertEquals("Notes", visible.getString("title"))
        assertTrue(DikcizWebWidgetContext.widgetNamesHidden(appWidget, hidden))

        val provider = ProviderHomeWidget(
            id = "w2", title = "Custom",
            provider = "com.hidden/.Widget",
            appWidgetID = 7, enabled = true,
            cell = DikcizGridRectangle(1, 0, 1, 1),
        )
        assertTrue(
            DikcizWebWidgetContext.widgetDocument(
                page, provider, hiddenPackages = hidden,
            ).isNull("title"),
        )

        val group = AppGroupHomeWidget(
            id = "w3", title = "Group",
            components = listOf("com.a/.Main", "com.hidden/.Main", "com.b/.Main"),
            enabled = true,
            cell = DikcizGridRectangle(2, 0, 1, 1),
        )
        val groupDoc = DikcizWebWidgetContext.widgetDocument(
            page, group, hiddenPackages = hidden,
        )
        // Count adjusts: hidden membership does not leak via count.
        assertEquals(2, groupDoc.getInt("memberCount"))
        assertEquals(
            listOf("com.a/.Main", "com.b/.Main"),
            DikcizWebWidgetContext.visibleGroupComponents(group, hidden),
        )

        // homeGet pageMap redacts the same way.
        val configuration = HomeConfiguration(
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
            pages = listOf(page.copy(widgets = listOf(appWidget, group))),
            homePageID = "p1", selectedPageID = "p1",
        )
        val map = DikcizWebWidgetContext.pageMap(
            configuration, hiddenPackages = hidden,
        )
        val widgets = map.getJSONObject("p1").getJSONObject("widgets")
        assertTrue(widgets.getJSONObject("w1").isNull("title"))
        assertEquals(2, widgets.getJSONObject("w3").getInt("memberCount"))
        // Self-widget context (placed content) redacts from config.
        val html = HtmlHomeWidget(
            id = "h1", title = "Html", html = "", css = "",
            javascript = "", heightMode = HtmlWidgetHeightMode.Fixed,
            enabled = true, cell = DikcizGridRectangle(0, 1, 1, 1),
        )
        val withHtml = configuration.copy(
            pages = listOf(
                page.copy(widgets = listOf(appWidget, html)),
            ),
            frecency = DikcizFrecencyConfiguration(hidden = listOf("com.hidden")),
        )
        val self = DikcizWebWidgetContext.selfWidget(
            withHtml, withHtml.pages.first(), html,
        )
        val selfWidgets = self.getJSONObject("pages")
            .getJSONObject("p1").getJSONObject("widgets")
        assertTrue(selfWidgets.getJSONObject("w1").isNull("title"))
    }

    @Test
    fun dialogTextReferencesHiddenIncludingCustomTitle() {
        assertTrue(dikcizTextReferencesHidden(
            listOf("Actions for Bank", "com.hidden"),
            listOf("com.hidden", "Bank"),
        ))
        assertTrue(dikcizTextReferencesHidden(
            listOf("Notes"), listOf("Notes"),
        ))
        assertFalse(dikcizTextReferencesHidden(
            listOf("Camera"), listOf("com.hidden", "Bank"),
        ))
        assertFalse(dikcizTextReferencesHidden(
            listOf("Camera"), listOf(""),
        ))
    }

    @Test
    fun accessibilityDescendantAndGestureHiddenGates() {
        // Descendant propagation.
        assertTrue(dikcizAccessibilityNodeHiddenRedacted(
            ownTextReferencesHidden = false, parentHiddenRedacted = true))
        assertTrue(dikcizAccessibilityNodeHiddenRedacted(
            ownTextReferencesHidden = true, parentHiddenRedacted = false))
        assertFalse(dikcizAccessibilityNodeHiddenRedacted(
            ownTextReferencesHidden = false, parentHiddenRedacted = false))

        // Gesture gate: press inside hidden bounds denied without
        // authority, allowed with it or off the launcher.
        fun tapAt(x: Int, y: Int) = DikcizAccessibilityGesture.fromFields(
            snapshotID = "s",
            kind = DikcizAccessibilityGestureKind.Tap,
            durationMilliseconds = 50L,
            humanize = false,
            targetWidth = null,
            targetHeight = null,
        ) { field -> mapOf("x" to x, "y" to y).getValue(field) }
        val gesture = tapAt(100, 100)
        val bounds = listOf(intArrayOf(50, 50, 150, 150))
        assertTrue(dikcizHiddenGestureDenied(
            gesture, allowHidden = false, foregroundIsFrecency = true,
            hiddenBounds = bounds, pixelsPerMillimetre = 10f,
        ))
        assertFalse(dikcizHiddenGestureDenied(
            gesture, allowHidden = true, foregroundIsFrecency = true,
            hiddenBounds = bounds, pixelsPerMillimetre = 10f,
        ))
        assertFalse(dikcizHiddenGestureDenied(
            gesture, allowHidden = false, foregroundIsFrecency = false,
            hiddenBounds = bounds, pixelsPerMillimetre = 10f,
        ))
        val outside = tapAt(900, 900)
        assertFalse(dikcizHiddenGestureDenied(
            outside, allowHidden = false, foregroundIsFrecency = true,
            hiddenBounds = bounds, pixelsPerMillimetre = 10f,
        ))
    }

    @Test
    fun hiddenLoadFailsClosedToLastKnown() {
        DikcizHiddenApps.resetForTest()
        try {
            assertEquals(
                emptySet<String>(),
                DikcizHiddenApps.loadWith { null },
            )
            assertEquals(
                setOf("com.hidden"),
                DikcizHiddenApps.loadWith { setOf("com.hidden") },
            )
            // Storage failure after a successful load: last-known,
            // never an empty un-hide.
            assertEquals(
                setOf("com.hidden"),
                DikcizHiddenApps.loadWith { null },
            )
            assertEquals(
                setOf("com.hidden"),
                DikcizHiddenApps.loadWith { throw java.io.IOException("io") },
            )
            // A successful empty load (owner unhid everything)
            // replaces the cache.
            assertEquals(
                emptySet<String>(),
                DikcizHiddenApps.loadWith { emptySet() },
            )
            DikcizHiddenApps.remember(setOf("com.other"))
            assertEquals(
                setOf("com.other"),
                DikcizHiddenApps.loadWith { null },
            )
        } finally {
            DikcizHiddenApps.resetForTest()
        }
    }

    @Test
    fun hiddenLoadFingerprintCacheSkipsReparse() {
        DikcizHiddenApps.resetForTest()
        try {
            var reads = 0
            var fingerprint: DikcizHiddenApps.ConfigFingerprint? =
                DikcizHiddenApps.ConfigFingerprint(100, 1_000)
            var stored: Set<String>? = setOf("com.hidden")
            fun load() = DikcizHiddenApps.loadWithFingerprint(
                fingerprint = { fingerprint },
                reader = { reads += 1; stored },
            )
            assertEquals(setOf("com.hidden"), load())
            assertEquals(1, reads)
            // Unchanged fingerprint: cached, reader not run,
            // even though the stored list would now differ.
            stored = setOf("com.other")
            assertEquals(setOf("com.hidden"), load())
            assertEquals(1, reads)
            // Remembering the same list (per-publish path)
            // keeps the fingerprint cache valid.
            DikcizHiddenApps.remember(setOf("com.hidden"))
            assertEquals(setOf("com.hidden"), load())
            assertEquals(1, reads)
            // Changed fingerprint re-parses.
            fingerprint =
                DikcizHiddenApps.ConfigFingerprint(101, 2_000)
            assertEquals(setOf("com.other"), load())
            assertEquals(2, reads)
            // Remembering a different list invalidates the
            // fingerprint: next load re-parses even though
            // the fingerprint itself did not move.
            DikcizHiddenApps.remember(setOf("com.third"))
            stored = setOf("com.third")
            assertEquals(setOf("com.third"), load())
            assertEquals(3, reads)
            assertEquals(setOf("com.third"), load())
            assertEquals(3, reads)
            // Failure under a changed fingerprint fails
            // closed to last-known and does not pin the new
            // fingerprint: the next load retries the parse.
            fingerprint =
                DikcizHiddenApps.ConfigFingerprint(102, 3_000)
            stored = null
            assertEquals(setOf("com.third"), load())
            assertEquals(4, reads)
            stored = setOf("com.fourth")
            assertEquals(setOf("com.fourth"), load())
            assertEquals(5, reads)
            // Unknown fingerprint (manifest absent) always
            // parses, and a successful parse under it does
            // not establish a cache entry.
            fingerprint = null
            assertEquals(setOf("com.fourth"), load())
            assertEquals(6, reads)
            fingerprint =
                DikcizHiddenApps.ConfigFingerprint(102, 3_000)
            assertEquals(setOf("com.fourth"), load())
            assertEquals(7, reads)
            assertEquals(setOf("com.fourth"), load())
            assertEquals(7, reads)
        } finally {
            DikcizHiddenApps.resetForTest()
        }
    }

    @Test
    fun stateSnapshotCountsNullOnRefilter() {
        // Notification section rechecks the second gate on
        // read (T7 review B2); this test is about count nulling
        // under an open gate.
        DikcizPrivileged.resetForTest(
            DikcizPrivileged.State(
                notification = DikcizPrivileged.GateState(
                    enabled = true, epoch = 0,
                ),
            ),
        )
        val sections = JSONObject()
            .put("apps", JSONObject()
                .put("available", true)
                .put("launchableCount", 10)
                .put("recentlyInstalled", JSONArray()
                    .put(JSONObject().put("package", "com.hidden")
                        .put("firstInstallTime", 1))
                    .put(JSONObject().put("package", "com.a")
                        .put("firstInstallTime", 2))))
            .put("notifications", JSONObject()
                .put("available", true)
                .put("count", 5)
                .put("byPackage", JSONObject()
                    .put("com.hidden", 3).put("com.a", 2)))
        val actor = tokenActor("apps.read", "notifications.read")
        val filtered = DikcizStateSnapshot.filterSections(
            sections, actor, setOf("com.hidden"),
        )
        val apps = filtered.getJSONObject("apps")
        assertEquals(1, apps.getJSONArray("recentlyInstalled").length())
        // Stored counts null on re-filter (0.43.2): truncated
        // per-package detail cannot subtract a hidden package
        // exactly, so adjusting by listed removals leaked.
        assertTrue(apps.isNull("launchableCount"))
        val notifications = filtered.getJSONObject("notifications")
        assertTrue(notifications.isNull("count"))
        assertFalse(notifications.getJSONObject("byPackage").has("com.hidden"))
    }

    // ---- 3. Explain privacy ----------------------------------------

    @Test
    fun explainCoarsensNonOwnerDaysScoresAndFirstInstall() {
        val breakdown = DikcizFrecencyScoring.breakdown(
            "A", "com.a", "com.a/.Main",
            DikcizAppSignals(
                packageName = "com.a",
                launchesByDay = mapOf(199L to 7),
                foregroundMilliseconds = 90_500,
                lastUsedMilliseconds = now - 36L * 60 * 60 * 1000,
            ),
            DikcizFrecencyConfiguration(), now,
        )
        val exact = breakdown.toJson(1, coarsen = false)
        val coarse = breakdown.toJson(1, coarsen = true)
        assertEquals(1.5, exact.getJSONObject("components")
            .getDouble("daysSinceLastUsed"), 1e-9)
        assertEquals(1.0, coarse.getJSONObject("components")
            .getDouble("daysSinceLastUsed"), 0.0)
        val coarseScore = coarse.getDouble("score")
        assertEquals(
            DikcizFrecencyScoring.coarsenScore(breakdown.score),
            coarseScore, 0.0,
        )
        assertEquals(
            1.0,
            coarse.getJSONObject("components").getDouble("foregroundMinutes"),
            0.0,
        )
        // firstInstall day-coarsening shares the analytics helper.
        val install = now + 12L * 60 * 60 * 1000
        assertEquals(
            now, DikcizUsageAnalytics.coarsenToDay(install),
        )
    }

    // ---- 4. Analytics correctness ----------------------------------

    @Test
    fun analyticsLookbackDedupeTotalsAndBoundary() {
        assertEquals(28, DikcizUsageAnalytics.lookbackDays(28, null))
        assertEquals(28, DikcizUsageAnalytics.lookbackDays(28, 7))
        assertEquals(90, DikcizUsageAnalytics.lookbackDays(28, 90))

        // App used 40 days ago: unusedSince=30 with a 28-day window
        // must see it via lookback, not call it never-used... it IS
        // unused for 30+ days, and unusedSince=50 must exclude it.
        val lastUsed = now - 40L * DikcizFrecencyScoring.DAY_MILLISECONDS
        assertTrue(DikcizUsageAnalytics.isUnused(lastUsed, 30, now))
        assertFalse(DikcizUsageAnalytics.isUnused(lastUsed, 50, now))
        assertTrue(DikcizUsageAnalytics.isUnused(0L, 50, now))

        // Per-package dedupe + totals pre-filter.
        data class Row(val pkg: String, val launches: Int, val fg: Long)
        val rows = DikcizUsageAnalytics.dedupeByPackage(
            listOf(
                Row("com.a", 10, 600_000),
                Row("com.a", 10, 600_000),
                Row("com.b", 5, 300_000),
            ),
        ) { it.pkg }
        assertEquals(2, rows.size)
        val totals = DikcizUsageAnalytics.totals(
            rows, launches = { it.launches },
            foregroundMilliseconds = { it.fg },
        )
        assertEquals(15, totals.launches)
        assertEquals(900_000L, totals.foregroundMilliseconds)
        assertEquals(2, totals.appCount)

        // Boundary day: window starts mid-day; events before the
        // boundary belong to the previous window even on the same
        // epoch day, events after belong to this one.
        val day = DikcizFrecencyScoring.DAY_MILLISECONDS
        val boundary = 200L * day + day / 2
        val events = listOf(
            "com.a" to (200L * day + 1000),          // before boundary
            "com.a" to (boundary + 1000),            // after boundary
            "com.a" to (201L * day + 1000),          // next day
        )
        val current = DikcizUsageAnalytics.launchesByDay(
            events, boundary, boundary + 7L * day,
        )
        assertEquals(mapOf(200L to 1, 201L to 1), current["com.a"])
        val previous = DikcizUsageAnalytics.launchesByDay(
            events, boundary - 7L * day, boundary,
        )
        assertEquals(mapOf(200L to 1), previous["com.a"])
    }

    // ---- 6. Model surfaces ------------------------------------------

    private fun breakdown(
        label: String,
        pkg: String,
        launchesToday: Int = 0,
        configuration: DikcizFrecencyConfiguration =
            DikcizFrecencyConfiguration(),
    ): DikcizFrecencyBreakdown {
        val today = now / DikcizFrecencyScoring.DAY_MILLISECONDS
        return DikcizFrecencyScoring.breakdown(
            label, pkg, "$pkg/.Main",
            if (launchesToday > 0) {
                DikcizAppSignals(pkg, mapOf(today to launchesToday),
                    lastUsedMilliseconds = now)
            } else {
                null
            },
            configuration, now,
        )
    }

    @Test
    fun catalogueAndExplainPinsExcludedAndDockFloor() {
        val configuration = DikcizFrecencyConfiguration(
            pins = listOf("com.pin"),
            exclusions = listOf("com.excluded"),
            hidden = listOf("com.hidden"),
        )
        val all = listOf(
            breakdown("Popular", "com.popular", 50, configuration),
            breakdown("Pin", "com.pin", 0, configuration),
            breakdown("Excluded", "com.excluded", 50, configuration),
            breakdown("Hidden", "com.hidden", 50, configuration),
            breakdown("Never", "com.never", 0, configuration),
        )
        // Catalogue frequent order: rank() pins first; handler
        // removes excluded.
        val catalogue = DikcizFrecencyScoring.rank(all)
            .filter { !it.excluded && !it.hidden }
        assertEquals("com.pin", catalogue.first().packageName)
        assertFalse(catalogue.any { it.excluded })

        // Explain: eligible first, excluded last but flagged.
        val explain = DikcizFrecencyScoring.rankExplain(
            all.filter { !it.hidden },
        )
        assertEquals("com.pin", explain.first().packageName)
        assertEquals("com.excluded", explain.last().packageName)
        assertTrue(explain.last().excluded)

        // Dock: pin without usage renders; never-used does not;
        // without usage access only pins render.
        assertEquals(
            listOf("com.pin", "com.popular"),
            DikcizFrecencyScoring.dockPackages(all, usageAvailable = true),
        )
        assertEquals(
            listOf("com.pin"),
            DikcizFrecencyScoring.dockPackages(all, usageAvailable = false),
        )
    }

    @Test
    fun searchPinsWithinTierAndNoUsageFallback() {
        data class App(val label: String, val pkg: String)
        val apps = listOf(App("Camera", "com.camera"), App("Camcorder", "com.camcorder"))
        // Pin beats score within the prefix tier; with no scores at
        // all (no usage) the pin still ranks first.
        for (scores in listOf(
            mapOf("com.camera" to 1.0, "com.camcorder" to 100.0),
            emptyMap(),
        )) {
            val ranked = DikcizFrecencyScoring.rankSearchBy(
                apps, "cam",
                label = { it.label }, packageName = { it.pkg },
                component = { "${it.pkg}/.Main" },
                score = { scores[it.pkg] ?: 0.0 },
                pinIndex = { if (it.pkg == "com.camera") 0 else null },
            )
            assertEquals("com.camera", ranked.first().pkg)
        }
    }
}
