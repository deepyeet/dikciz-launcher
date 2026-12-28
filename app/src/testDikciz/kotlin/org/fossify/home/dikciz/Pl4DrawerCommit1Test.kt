package org.fossify.home.dikciz

import android.content.ComponentName
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import java.util.Locale
import kotlin.random.Random
import org.fossify.home.dikciz.drawer.DikcizDrawerCodec
import org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration
import org.fossify.home.dikciz.drawer.DrawerAlphabet
import org.fossify.home.dikciz.drawer.DrawerHost
import org.fossify.home.dikciz.drawer.DrawerItem
import org.fossify.home.dikciz.drawer.DrawerLayoutMode
import org.fossify.home.dikciz.drawer.DrawerLayoutSpec
import org.fossify.home.dikciz.drawer.DrawerMatchHighlight
import org.fossify.home.dikciz.drawer.DrawerQuerySession
import org.fossify.home.dikciz.drawer.DrawerSearchInputs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows

/**
 * PL-4 Commit 1 tests (units 4.1, 4.2, 4.4 + launcher.drawer config):
 * - 2000-trial order-rule property test (no visible row ever changes place)
 * - Grid column calculation vs width and fontScale (4 cols / >=76dp / 5 wide / 1.5 -> 3 / 1.8 -> list)
 * - Locale collation + # sectioning (digits, symbols, diacritics, Swedish collation)
 * - Cap-8 apps + "Show all <n>" expanding in place
 * - Exact provider name second, never first + Apps -> Shortcuts -> "Search in ..." order
 * - Hidden apps only when supplied and only on exact full-name match, marked Hidden
 * - Config byte-identical when default + strict rejection of bad values + Settings/MCP wiring
 * - Matched letters, meaningful subtitles & TalkBack descriptions (never package name)
 * - Enter launches marked/first row, IME_ACTION_GO, Suggested row freeze, new-app <= 3d window
 */
@RunWith(RobolectricTestRunner::class)
class Pl4DrawerCommit1Test {

    private fun app(
        label: String,
        pkg: String = "example.invented.${label.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")}",
        serial: Long = AppTargetKey.PERSONAL_USER_SERIAL,
        originalLabel: String? = null,
    ): DikcizLaunchableApp = DikcizLaunchableApp(
        label = label,
        component = ComponentName(pkg, "$pkg.Main"),
        packageName = pkg,
        componentString = "$pkg/$pkg.Main",
        userSerialNumber = serial,
        originalLabel = originalLabel,
    )

    // ---- 1. Order-rule property test (2000 random arrival orders) ----

    @Test
    fun orderRule2000RandomArrivalOrdersNeverMoveVisibleRows() {
        val apps = (0 until 18).map { idx ->
            app("Nova App ${('A' + idx)}", "example.invented.nova$idx")
        }
        val rng = Random(42_042)
        val allEvents = listOf("scores", "catalog", "decay", "prior", "shortcuts", "web")
        repeat(2000) { trial ->
            val session = DrawerQuerySession()
            var inputs = DrawerSearchInputs()
            val query = "nova"
            session.onQuery(query, apps, emptyList(), inputs)
            var previousVisible = session.buildSearchItems(inputs)
            assertTrue("trial $trial must display apps", previousVisible.isNotEmpty())

            val order = allEvents.shuffled(rng)
            for (event in order) {
                when (event) {
                    "scores" -> {
                        val randomScores = apps.associate { it.packageName to rng.nextDouble(0.0, 500.0) }
                        inputs = inputs.copy(frecencyScores = randomScores)
                        // Re-applying the SAME query must be a no-op on frozen rows.
                        assertFalse(session.onQuery(query, apps, emptyList(), inputs))
                    }
                    "catalog" -> {
                        inputs = inputs.copy(
                            catalogAliasesByPackage = mapOf(
                                apps.last().packageName to listOf(
                                    DikcizCatalogAliasEntry("nova", 1.0, "en"),
                                ),
                            ),
                        )
                        assertFalse(session.onQuery(query, apps, emptyList(), inputs))
                    }
                    "decay" -> {
                        inputs = inputs.copy(
                            newInstallDecayByPackage = mapOf(apps.last().packageName to 1.0),
                        )
                        assertFalse(session.onQuery(query, apps, emptyList(), inputs))
                    }
                    "prior" -> {
                        inputs = inputs.copy(
                            searchPriorSnapshot = SearchPriorSnapshot(
                                graphByKey = mapOf(apps.last().serializedTargetKey to 10.0),
                                query = null,
                            ),
                        )
                        assertFalse(session.onQuery(query, apps, emptyList(), inputs))
                    }
                    "shortcuts" -> {
                        session.onLateProviders(
                            query,
                            listOf(
                                DikcizSearchResult(
                                    providerId = "actions",
                                    kind = DikcizSearchProviderKind.Actions,
                                    actionId = "shortcut:example.invented.nova0/sc1",
                                    title = "New Nova item",
                                    subtitle = "App shortcut · Nova App A",
                                    tier = 1,
                                    providerOrder = 1,
                                ),
                            ),
                        )
                    }
                    "web" -> {
                        session.onLateProviders(
                            query,
                            listOf(
                                DikcizSearchResult(
                                    providerId = "web",
                                    kind = DikcizSearchProviderKind.Web,
                                    actionId = "web",
                                    title = "Search the web for \"nova\"",
                                    subtitle = "Query leaves the device only when opened",
                                    tier = 5,
                                    providerOrder = 3,
                                ),
                            ),
                        )
                    }
                }
                val current = session.buildSearchItems(inputs)
                // Every previously visible row MUST stay at its exact index.
                for (i in previousVisible.indices) {
                    assertEquals(
                        "trial $trial after $event moved row $i",
                        previousVisible[i].stableId,
                        current[i].stableId,
                    )
                }
                previousVisible = current
            }
            // Typing the NEXT letter starts a fresh query that uses newly arrived scores.
            assertTrue(session.onQuery("nova ", apps, emptyList(), inputs))
        }
    }

    // ---- 2. Grid columns vs width and fontScale ----

    @Test
    fun gridColumnsRespectWidthAndFontScale() {
        // Standard phones (360dp / 412dp minus 48dp inset -> 312dp / 364dp): 4 cols.
        assertEquals(
            DrawerLayoutSpec.resolve(DrawerLayoutMode.Grid, 312, 1.0f),
            org.fossify.home.dikciz.drawer.DrawerEffectiveLayout(isGrid = true, columns = 4),
        )
        assertEquals(
            DrawerLayoutSpec.resolve(DrawerLayoutMode.Grid, 364, 1.0f),
            org.fossify.home.dikciz.drawer.DrawerEffectiveLayout(isGrid = true, columns = 4),
        )
        // Wide phone / landscape (>= 5 * 76 = 380dp): 5 cols.
        assertEquals(
            DrawerLayoutSpec.resolve(DrawerLayoutMode.Grid, 380, 1.0f),
            org.fossify.home.dikciz.drawer.DrawerEffectiveLayout(isGrid = true, columns = 5),
        )
        assertEquals(
            DrawerLayoutSpec.resolve(DrawerLayoutMode.Grid, 456, 1.0f),
            org.fossify.home.dikciz.drawer.DrawerEffectiveLayout(isGrid = true, columns = 6),
        )
        // Narrow split-screen: cell stays >= 76dp.
        assertEquals(3, DrawerLayoutSpec.gridColumns(240, 1.0f))
        // fontScale >= 1.5 -> 3 cols.
        assertEquals(
            org.fossify.home.dikciz.drawer.DrawerEffectiveLayout(isGrid = true, columns = 3),
            DrawerLayoutSpec.resolve(DrawerLayoutMode.Grid, 380, 1.5f),
        )
        assertEquals(
            org.fossify.home.dikciz.drawer.DrawerEffectiveLayout(isGrid = true, columns = 3),
            DrawerLayoutSpec.resolve(DrawerLayoutMode.Grid, 364, 1.79f),
        )
        // fontScale >= 1.8 -> forces List.
        assertEquals(
            org.fossify.home.dikciz.drawer.DrawerEffectiveLayout(isGrid = false, columns = 1),
            DrawerLayoutSpec.resolve(DrawerLayoutMode.Grid, 456, 1.8f),
        )
        assertEquals(
            org.fossify.home.dikciz.drawer.DrawerEffectiveLayout(isGrid = false, columns = 1),
            DrawerLayoutSpec.resolve(DrawerLayoutMode.Grid, 456, 2.0f),
        )
        // Explicit List or active search always List.
        assertEquals(
            org.fossify.home.dikciz.drawer.DrawerEffectiveLayout(isGrid = false, columns = 1),
            DrawerLayoutSpec.resolve(DrawerLayoutMode.List, 456, 1.0f),
        )
        assertEquals(
            org.fossify.home.dikciz.drawer.DrawerEffectiveLayout(isGrid = false, columns = 1),
            DrawerLayoutSpec.resolve(DrawerLayoutMode.Grid, 456, 1.0f, isSearching = true),
        )
    }

    // ---- 3. Locale collation + # sectioning ----

    @Test
    fun letterSectioningHandlesSymbolsDiacriticsAndLocaleCollation() {
        val sample = listOf(
            app("Zebra"),
            app("Éclair"),
            app("1Password"),
            app("!Urgent"),
            app("Alpha"),
            app("Ember"),
            app("7-Zip"),
        )
        val enSections = DrawerAlphabet.buildSections(sample, Locale.US)
        assertEquals(listOf("#", "A", "E", "Z"), enSections.map { it.letter })
        assertEquals(
            listOf("!Urgent", "1Password", "7-Zip"),
            enSections.first().apps.map { it.label },
        )
        // Éclair folds under E in English collation.
        val eLabels = enSections.first { it.letter == "E" }.apps.map { it.label }
        assertTrue("Éclair" in eLabels && "Ember" in eLabels)

        // Swedish collation: Å, Ä, Ö sort after Z with their own sections.
        val swedish = listOf(app("Zebra"), app("Åker"), app("Äpple"), app("Öga"), app("Alpha"))
        val svSections = DrawerAlphabet.buildSections(swedish, Locale.forLanguageTag("sv-SE"))
        assertEquals(listOf("A", "Z", "Å", "Ä", "Ö"), svSections.map { it.letter })
    }

    // ---- 4. Cap-8 and Show all <n> expanding in place ----

    @Test
    fun capEightAppsAndShowAllExpandsInPlace() {
        val apps = (1..14).map { i -> app("Atlas $i", "example.invented.atlas$i") }
        val session = DrawerQuerySession()
        val inputs = DrawerSearchInputs()
        session.onQuery("atlas", apps, emptyList(), inputs)

        val before = session.buildSearchItems(inputs)
        val beforeApps = before.filterIsInstance<DrawerItem.AppEntry>()
        val showAll = before.filterIsInstance<DrawerItem.ShowAllRow>().single()
        assertEquals(8, beforeApps.size)
        assertEquals(14, showAll.totalCount)
        assertEquals(8, before.indexOf(showAll))

        assertTrue(session.expandAll())
        val after = session.buildSearchItems(inputs)
        val afterApps = after.filterIsInstance<DrawerItem.AppEntry>()
        assertEquals(14, afterApps.size)
        assertTrue(after.none { it is DrawerItem.ShowAllRow })
        // First 8 rows stayed at their exact indices.
        for (i in 0 until 8) {
            assertEquals(before[i].stableId, after[i].stableId)
        }
    }

    // ---- 5. Exact provider second (never first) + Apps -> Shortcuts -> Search-in ----

    @Test
    fun exactProviderNameIsSecondNeverFirstAndProvidersOrderAfterShortcuts() {
        val apps = listOf(
            app("YouTube", "example.invented.yt"),
            app("YouTube Music", "example.invented.ytm"),
        )
        val webYoutube = DikcizSearchResult(
            providerId = "youtube",
            kind = DikcizSearchProviderKind.Web,
            actionId = "web",
            title = "Search in YouTube",
            subtitle = "Query leaves device on open",
            tier = 5,
            providerOrder = 3,
        )
        val shortcut = DikcizSearchResult(
            providerId = "actions",
            kind = DikcizSearchProviderKind.Actions,
            actionId = "shortcut:example.invented.yt/subs",
            title = "Subscriptions",
            subtitle = "App shortcut · YouTube",
            tier = 2,
            providerOrder = 1,
        )
        val webGeneral = DikcizSearchResult(
            providerId = "web",
            kind = DikcizSearchProviderKind.Web,
            actionId = "web",
            title = "Search the web for \"youtube\"",
            subtitle = "Query leaves device on open",
            tier = 5,
            providerOrder = 4,
        )
        val session = DrawerQuerySession()
        val inputs = DrawerSearchInputs(providerNamesById = mapOf("youtube" to "YouTube"))
        session.onQuery(
            query = "youtube",
            applications = apps,
            hiddenApplications = emptyList(),
            inputs = inputs,
            initialProviders = listOf(webGeneral, webYoutube, shortcut),
        )
        val items = session.buildSearchItems(inputs)
        // 0: YouTube app (NEVER the provider!), 1: exact provider YouTube,
        // 2: YouTube Music app, 3: shortcut, 4: trailing Search-in provider.
        assertEquals("YouTube", (items[0] as DrawerItem.AppEntry).app.label)
        assertEquals("youtube", (items[1] as DrawerItem.ProviderEntry).result.providerId)
        assertEquals("YouTube Music", (items[2] as DrawerItem.AppEntry).app.label)
        assertEquals("actions", (items[3] as DrawerItem.ProviderEntry).result.providerId)
        assertEquals("web", (items[4] as DrawerItem.ProviderEntry).result.providerId)
    }

    // ---- 6. Hidden apps: only when supplied, full-name match only, marked Hidden ----

    @Test
    fun hiddenAppsRequireFullNameMatchAndAreMarkedHidden() {
        val visible = listOf(app("Aurora Notes"))
        val hidden = listOf(app("Secret Vault", "example.invented.secret"))
        val inputs = DrawerSearchInputs()

        // Browse never shows hidden apps (host excludes them).
        val (browse, _) = DrawerQuerySession.buildBrowseItems(
            visible, isGrid = true, locale = Locale.US, inputs = inputs,
        )
        assertTrue(browse.filterIsInstance<DrawerItem.AppEntry>().none { it.app.label == "Secret Vault" })

        // Partial prefix must NOT find hidden app even when searchHidden supplies it.
        val partialSession = DrawerQuerySession()
        partialSession.onQuery("secret", visible, hidden, inputs)
        assertTrue(partialSession.visibleApps.isEmpty())

        // Exact full name (case-insensitive) DOES find hidden app, marked Hidden.
        val exactSession = DrawerQuerySession()
        exactSession.onQuery("secret vault", visible, hidden, inputs)
        val items = exactSession.buildSearchItems(inputs)
        val hit = items.filterIsInstance<DrawerItem.AppEntry>().single()
        assertEquals("Secret Vault", hit.app.label)
        assertTrue(hit.isHidden)
        assertTrue(hit.subtitle.orEmpty().contains("Hidden"))
        assertTrue(hit.contentDescription.contains("Hidden"))
        assertFalse(hit.subtitle.orEmpty().contains("example.invented.secret"))
        assertFalse(hit.contentDescription.contains("example.invented.secret"))
    }

    // ---- 7. Config byte-identical, strict validation, MCP scope, Settings rows ----

    @Test
    fun drawerConfigByteIdenticalAndRejectsBadValues() {
        val defaults = DikcizDrawerConfiguration()
        // DW-3: keyboard and Suggested strip default OFF.
        assertFalse(defaults.openKeyboard)
        assertFalse(defaults.showSuggestions)
        assertTrue(defaults.isDefault)
        val defaultJson = with(DikcizDrawerCodec) { defaults.toJson() }
        assertEquals(0, defaultJson.length())
        assertEquals(defaults, DikcizDrawerCodec.parseOptional(JSONObject(), "launcher"))

        val custom = DikcizDrawerConfiguration(
            layout = DrawerLayoutMode.List,
            openKeyboard = true,
            showSuggestions = true,
            searchHidden = true,
        )
        val customJson = with(DikcizDrawerCodec) { custom.toJson() }
        assertEquals("list", customJson.getString("layout"))
        assertEquals(true, customJson.getBoolean("openKeyboard"))
        assertEquals(true, customJson.getBoolean("showSuggestions"))
        assertEquals(true, customJson.getBoolean("searchHidden"))
        assertEquals(
            custom,
            DikcizDrawerCodec.parseOptional(JSONObject().put("drawer", customJson), "launcher"),
        )

        // An explicitly saved false (the old opt-out) parses OFF and
        // is the default now, so it serializes away.
        val explicitOff = DikcizDrawerCodec.parseOptional(
            JSONObject().put(
                "drawer",
                JSONObject().put("openKeyboard", false)
                    .put("showSuggestions", false),
            ),
            "launcher",
        )
        assertEquals(defaults, explicitOff)
        assertEquals(0, with(DikcizDrawerCodec) { explicitOff.toJson() }.length())

        // Only changed keys serialize.
        val listOnly = DikcizDrawerConfiguration(layout = DrawerLayoutMode.List)
        val listOnlyJson = with(DikcizDrawerCodec) { listOnly.toJson() }
        assertEquals(1, listOnlyJson.length())
        assertEquals("list", listOnlyJson.getString("layout"))

        // Bad values rejected strictly.
        for (bad in listOf<Any>(
            "grid",
            JSONObject().put("layout", "cards"),
            JSONObject().put("layout", 1),
            JSONObject().put("openKeyboard", "yes"),
            JSONObject().put("showSuggestions", 1),
            JSONObject().put("searchHidden", "true"),
            JSONObject().put("unknownKey", true),
        )) {
            try {
                DikcizDrawerCodec.parseOptional(JSONObject().put("drawer", bad), "launcher")
                fail("accepted bad drawer config: $bad")
                // detekt: test asserts strict HomeConfigException on invalid drawer config
            } catch (expected: HomeConfigException) {
                // expected
            }
        }

        // MCP scope + registry cells + Settings rows exist.
        assertTrue("drawer" in DikcizSettingsCommands.APPEARANCE_SCOPES)
        assertTrue(
            DikcizCommandRegistry.CELLS.any {
                it.type == "appearanceGet" && it.predicate["scope"] == "drawer"
            },
        )
        assertTrue(
            DikcizCommandRegistry.CELLS.any {
                it.type == "appearanceSet" && it.predicate["scope"] == "drawer"
            },
        )
        for (id in listOf(
            "settings:item:drawer-layout",
            "settings:item:drawer-open-keyboard",
            "settings:item:drawer-show-suggestions",
            "settings:item:drawer-search-hidden",
        )) {
            val row = SettingsRegistry.byId(id)
            assertNotNull("missing settings row $id", row)
            assertEquals(SettingsScreenId.SEARCH_PREDICTIONS, row?.screen)
        }
    }

    // ---- 8. Matched letters, meaningful subtitles, never package name ----

    @Test
    fun matchedLettersAndMeaningfulSubtitlesNeverShowPackageName() {
        assertEquals(setOf(0, 1, 2), DrawerMatchHighlight.matchedIndices("Aurora Notes", "aur"))
        assertEquals(setOf(0, 2, 8), DrawerMatchHighlight.matchedIndices("AdGuard VPN", "agv"))

        val plainPersonal = app("Aurora Notes", "example.invented.app0")
        assertNull(
            DrawerQuerySession.buildMeaningfulSubtitle(
                plainPersonal, isWork = false, isHidden = false, isNew = false,
                category = null, matchedAlias = null, isSearch = false,
            ),
        )
        val workCopy = app("Aurora Notes", "example.invented.app0", serial = 10L)
        val workSub = DrawerQuerySession.buildMeaningfulSubtitle(
            workCopy, isWork = true, isHidden = false, isNew = false,
            category = "Travel", matchedAlias = null, isSearch = false,
        )
        assertEquals("Work · Category: Travel", workSub)
        assertFalse(workSub!!.contains("example.invented"))

        val ownNamed = app("My Notes", "example.invented.app0", originalLabel = "Aurora Notes")
        val ownSub = DrawerQuerySession.buildMeaningfulSubtitle(
            ownNamed, isWork = false, isHidden = false, isNew = false,
            category = null, matchedAlias = null, isSearch = true,
        )
        assertEquals("Your name for Aurora Notes", ownSub)

        val personalDesc = DrawerQuerySession.buildContentDescription(
            "Aurora Notes", isWork = false, isHidden = false, isNew = false, extraQualifier = null,
        )
        val workDesc = DrawerQuerySession.buildContentDescription(
            "Aurora Notes", isWork = true, isHidden = false, isNew = false, extraQualifier = null,
        )
        assertEquals("Aurora Notes", personalDesc)
        assertEquals("Aurora Notes, Work", workDesc)
    }

    // ---- 9. View-level Enter/IME Go, Suggested freeze, New badge window ----

    @Test
    fun drawerImeActionGoLaunchesFirstAndSuggestionsStayFrozenWhileOpen() {
        val context = RuntimeEnvironment.getApplication()
        val drawer = DikcizAppDrawerView(context)
        assertEquals(EditorInfo.IME_ACTION_GO, drawer.searchInput.imeOptions)

        var launched: DikcizLaunchableApp? = null
        drawer.onLaunchRequested = { launched = it }
        val apps = listOf(app("Aurora Notes"), app("Bistro Map"))
        val initialSuggestion = DikcizSuggestionStripView.Entry(
            key = "example.invented.auroranotes/.Main",
            label = "Aurora Notes",
            why = "Often",
            icon = null,
            semanticID = "launcher:drawerSuggestion:0",
            onSelected = {},
            onLongPressed = {},
        )
        val laterSuggestion = initialSuggestion.copy(
            key = "example.invented.bistromap/.Main",
            label = "Bistro Map",
        )
        drawer.primeSuggestionsBeforeOpen(listOf(initialSuggestion))
        drawer.open(apps)
        layoutView(drawer)
        // Late suggestion arrival while open must NOT replace the visible suggestion.
        drawer.onAsyncSuggestionsArrived(listOf(laterSuggestion))
        assertEquals("Aurora Notes", drawer.suggestionStrip.entries.single().label)

        // Closing and reopening applies the stashed suggestion before visible.
        drawer.close()
        drawer.onAsyncSuggestionsArrived(listOf(laterSuggestion))
        drawer.open(apps)
        assertEquals("Bistro Map", drawer.suggestionStrip.entries.single().label)

        // Typing filters and IME Go launches the first result.
        drawer.searchInput.setText("bis")
        layoutView(drawer)
        drawer.searchInput.onEditorAction(EditorInfo.IME_ACTION_GO)
        assertEquals("Bistro Map", launched?.label)

        // New-app badge window: <= 3 days after launcher install.
        val dayMs = 24L * 60L * 60L * 1000L
        assertTrue(DrawerHost.isWithinNewBadgeWindow(1000L, 500L, 1000L + 3 * dayMs))
        assertFalse(DrawerHost.isWithinNewBadgeWindow(1000L, 500L, 1000L + 3 * dayMs + 1L))
        assertFalse(DrawerHost.isWithinNewBadgeWindow(400L, 500L, 1000L))
    }

    // ---- 10. Hardware Enter launches once; late suggestions never push the list ----

    @Test
    fun hardwareEnterDownAndUpLaunchExactlyOnce() {
        val drawer = DikcizAppDrawerView(RuntimeEnvironment.getApplication())
        var launches = 0
        drawer.onLaunchRequested = { launches++ }
        drawer.open(listOf(app("Aurora Notes"), app("Bistro Map")))
        drawer.searchInput.setText("bis")
        layoutView(drawer)
        drawer.searchInput.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        drawer.searchInput.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        assertEquals(1, launches)
    }

    @Test
    fun suggestionArrivingWithoutReservedRowWaitsForNextOpening() {
        val drawer = DikcizAppDrawerView(RuntimeEnvironment.getApplication())
        drawer.open(listOf(app("Aurora Notes")))
        layoutView(drawer)
        drawer.onAsyncSuggestionsArrived(listOf(suggestion("Aurora Notes")))
        assertTrue(drawer.suggestionStrip.entries.isEmpty())
    }

    @Test
    fun cachedSuggestionsDropAppsBlockedOrRemovedSinceTheyWereCached() {
        val kept = app("Aurora Notes")
        val hidden = app("Bistro Map")
        val removed = app("Cobalt Mail")
        val cached = listOf(kept, hidden, removed).map { suggestion(it.label, it) }
        val installed = setOf(kept.packageName, hidden.packageName)
        val frecency = DikcizFrecencyConfiguration(hidden = listOf(hidden.packageName))

        assertEquals(
            listOf("Aurora Notes"),
            DrawerHost.primeableSuggestions(cached, frecency, installed).map { it.label },
        )
        assertTrue(
            DrawerHost.primeableSuggestions(
                cached,
                frecency.copy(suggestionsEnabled = false),
                installed,
            ).isEmpty(),
        )
    }

    private fun suggestion(
        label: String,
        application: DikcizLaunchableApp? = null,
    ) = DikcizSuggestionStripView.Entry(
        key = label,
        label = label,
        why = "Often",
        icon = null,
        semanticID = "launcher:drawerSuggestion:$label",
        onSelected = {},
        onLongPressed = {},
        application = application,
    )

    private fun layoutView(view: View) {
        val density = view.resources.displayMetrics.density
        val w = (412 * density).toInt()
        val h = (915 * density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, w, h)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }
}
