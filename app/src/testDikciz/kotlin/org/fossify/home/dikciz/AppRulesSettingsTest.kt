package org.fossify.home.dikciz

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.io.File
import java.time.Duration
import java.time.ZoneOffset
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizFrecencyCodec.toJson
import org.fossify.home.dikciz.ui.A11yRoute
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiField
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.ui.scenes.UiScenes
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowToast

/**
 * D29-14: App rules page in Settings — registry, search, parity,
 * coverage, byte-for-byte frecencyUpdate equivalence, caps,
 * hidden-app reveal gating (I-8), don't-learn graph/query pruning,
 * undo per edit, editable Learned lists, TalkBack & UiAudit (I-11).
 */
@RunWith(RobolectricTestRunner::class)
class AppRulesSettingsTest : UiStageTest() {

    private val expectedRowIds = listOf(
        "settings:item:app-rules-apps",
        "settings:item:app-rules-temp-pins",
        "settings:item:app-rules-boosts",
        "settings:item:app-rules-exclusions",
        "settings:item:app-rules-aliases",
        "settings:item:app-rules-tags",
        "settings:item:app-rules-notes",
        "settings:item:app-rules-hidden",
        "settings:item:app-rules-smart-groups",
        "settings:item:app-rules-saved-searches",
    )

    private val appRulesConfigKeys = setOf(
        "frecency.tempPins",
        "frecency.boosts",
        "frecency.exclusions",
        "frecency.aliases",
        "frecency.tags",
        "frecency.notes",
        "frecency.smartGroups",
        "frecency.savedSearches",
    )

    @Before
    fun grantStorage() {
        ShadowEnvironment.addExternalDir("shared")
    }

    @After
    fun restoreGlobals() {
        UiHomeScenes.reset()
        applyFontScale(1.0f)
        org.robolectric.util.ReflectionHelpers.setField(DikcizUndo, "journal", null)
    }

    private fun idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
    }

    private fun launchAppRulesActivity(
        screen: SettingsScreenId = SettingsScreenId.APP_RULES,
        configure: (HomeConfiguration) -> HomeConfiguration = { it },
    ): DikcizHomeActivity {
        var captured: DikcizHomeActivity? = null
        val root = UiHomeScenes.build(
            context,
            UiHomeScene(
                configure = configure,
                after = { activity ->
                    captured = activity
                    activity.homeConfiguration?.let { seeded ->
                        activity.homeConfigStore.save(
                            seeded,
                            DikcizUndoContext.system("testSeed", skipJournalReason = "test"),
                        )
                    }
                    activity.openSettingsHost(screen)
                    idle()
                },
            ),
        )
        val activity = checkNotNull(captured)
        activity.findViewById<ViewGroup>(android.R.id.content)?.let { content ->
            if (root.parent == null) {
                content.addView(root)
            }
        }
        return activity
    }

    private fun <T : View> findViews(root: View, clazz: Class<T>): List<T> {
        val out = mutableListOf<T>()
        fun walk(view: View) {
            if (clazz.isInstance(view)) out += clazz.cast(view)!!
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) walk(view.getChildAt(i))
            }
        }
        walk(root)
        return out
    }

    private fun clickButton(root: View, label: String) {
        val target = findViews(root, TextView::class.java)
            .firstOrNull { it.text?.toString() == label && it.isClickable }
            ?: error("clickable button '$label' not found")
        target.performClick()
        idle()
    }

    private fun fieldByLabel(root: View, label: String): UiField =
        findViews(root, UiField::class.java)
            .firstOrNull { field ->
                findViews(field, TextView::class.java)
                    .any { it.text?.toString() == label }
            }
            ?: error("UiField '$label' not found")

    private fun rowByTitle(root: View, titleFragment: String): UiRow =
        findViews(root, UiRow::class.java)
            .firstOrNull { row ->
                row.contentDescription?.toString()?.contains(titleFragment) == true ||
                    findViews(row, TextView::class.java)
                        .any { it.text?.toString()?.contains(titleFragment) == true }
            }
            ?: error("UiRow containing '$titleFragment' not found")

    private fun undoLatestEdit(activity: DikcizHomeActivity) {
        val journal = DikcizUndo.attach(activity.filesDir)
        val entry = journal.entries()
            .filter {
                it.state in setOf(
                    DikcizUndoJournal.STATE_COMMITTED,
                    DikcizUndoJournal.STATE_RECOVERED,
                ) && !journal.isBarrierInvalidated(it)
            }
            .maxByOrNull { it.at }
            ?: error("no undo entry recorded")
        val store = activity.homeConfigStore
        val current = store.configurationDocument(checkNotNull(activity.homeConfiguration))
        val revision = DikcizCanonicalJson.structuralRevision(current)
        val restore = DikcizUndoJournal.restoreDocument(entry, journal.preimage(entry))
        store.replaceConfigurationDocument(
            restore,
            DikcizUndoContext(
                actorLabel = "owner:settings",
                actorKind = "ownerUi",
                commandType = DikcizUndoCommands.TYPE_UNDO_APPLY,
                summary = "Undo ${entry.commandType}",
                expectedRevision = revision,
                owner = true,
            ),
        )
        activity.homeConfiguration = store.loadOrCreate()
        activity.settingsHost().refreshIfOpen()
        idle()
    }

    @Test
    fun appRulesScreenAndAllRowsRegistered() {
        val screenRow = SettingsRegistry.byId("settings:screen:app-rules")
        assertNotNull("settings:screen:app-rules must be registered", screenRow)
        assertEquals(SettingsScreenId.SEARCH_PREDICTIONS, screenRow!!.screen)
        assertEquals(RowKind.OPEN_SCREEN, screenRow.kind)
        assertEquals(SettingsScreenId.APP_RULES, screenRow.target)
        expectedRowIds.forEach { id ->
            val row = SettingsRegistry.byId(id)
            assertNotNull("missing registry row $id", row)
            assertEquals(SettingsScreenId.APP_RULES, row!!.screen)
            assertTrue("row $id must be rendered", row.rendered)
        }
    }

    @Test
    fun settingsSearchFindsEveryAppRulesRow() {
        val indexed = SettingsRegistry.rows
            .filter { it.rendered }
            .map { row ->
                IndexedSettingsRow(
                    rowId = row.id,
                    screen = row.screen,
                    title = context.getString(row.title),
                    section = row.section?.let { context.getString(it) },
                    screenTitle = context.getString(row.screen.title),
                    keywords = SettingsKeywords.forRow(row.id),
                    guarded = row.guarded,
                )
            }
        val queries = mapOf(
            "app rules" to "settings:screen:app-rules",
            "temporary pin" to "settings:item:app-rules-temp-pins",
            "boost" to "settings:item:app-rules-boosts",
            "exclude" to "settings:item:app-rules-exclusions",
            "alias" to "settings:item:app-rules-aliases",
            "tags" to "settings:item:app-rules-tags",
            "notes" to "settings:item:app-rules-notes",
            "smart groups" to "settings:item:app-rules-smart-groups",
            "saved searches" to "settings:item:app-rules-saved-searches",
        )
        queries.forEach { (query, expectedId) ->
            val hits = SettingsSearch.search(query, indexed).map { it.rowId }
            assertTrue(
                "query '$query' should find $expectedId, got $hits",
                expectedId in hits,
            )
        }
    }

    @Test
    fun parityTableHasNoPendingD2914Entries() {
        val stream = javaClass.getResourceAsStream("/settings-mcp-parity-v1.json")
            ?: error("settings-mcp-parity-v1.json missing")
        val json = JSONObject(stream.bufferedReader().use { it.readText() })
        val keys = json.getJSONObject("keys")
        val stillPending = keys.keys().asSequence()
            .filter { keys.getJSONObject(it).optString("pending") == "D29-14" }
            .toList()
        assertEquals("D29-14 pending keys must be cleared", emptyList<String>(), stillPending)
        val anyPending = keys.keys().asSequence()
            .filter { keys.getJSONObject(it).optString("pending").isNotEmpty() }
            .toList()
        assertEquals("No pending parity keys should remain", emptyList<String>(), anyPending)
        DikcizFrecencyCodec.PATCH_KEYS.forEach { field ->
            val keyName = "frecency.$field"
            assertTrue("frecencyUpdate field $field unclassified", keys.has(keyName))
            val entry = keys.getJSONObject(keyName)
            val expectedKind = if (field == "unlockPageRules") "mcpOnly" else "command"
            assertEquals("frecency.$field kind", expectedKind, entry.getString("kind"))
            assertEquals("frecency.$field command", "frecencyUpdate", entry.getString("command"))
        }
    }

    @Test
    fun configKeyCoverageHasNoAppRulesAllowlistEntries() {
        val stream = javaClass.getResourceAsStream("/config-key-coverage-v1.json")
            ?: error("config-key-coverage-v1.json missing")
        val json = JSONObject(stream.bufferedReader().use { it.readText() })
        val remaining = appRulesConfigKeys.filter { json.has(it) }
        assertEquals(
            "App rules keys must be row-backed, not in config-key-coverage allowlist",
            emptyList<String>(),
            remaining,
        )
    }

    @Test
    fun everyEditMatchesFrecencyUpdateByteForByte() {
        val pkg = "example.invented.app0"
        val pinKey = UiHomeScenes.component(0)
        val expiry = DikcizRankingSettings.parseTimestamp("2027-01-15 09:30", ZoneOffset.UTC)!!
        val base = DikcizFrecencyConfiguration()
        val before = DikcizAppRulesSettings.snapshotFor(base, pkg, preferredPinKey = pinKey)

        val cases: List<Pair<String, JSONObject>> = listOf(
            "pin" to DikcizAppRulesSettings.buildAppRulesPatch(
                base, before, before.copy(pinned = true),
            ),
            "tempPin" to DikcizAppRulesSettings.buildAppRulesPatch(
                base, before, before.copy(tempPinExpiresAt = expiry, tempPinTray = "project"),
            ),
            "demote" to DikcizAppRulesSettings.buildAppRulesPatch(
                base, before, before.copy(demotion = 0.4),
            ),
            "boost" to DikcizAppRulesSettings.buildAppRulesPatch(
                base, before, before.copy(boost = 3.5),
            ),
            "exclude" to DikcizAppRulesSettings.buildAppRulesPatch(
                base, before, before.copy(excluded = true),
            ),
            "dontLearn" to DikcizAppRulesSettings.buildAppRulesPatch(
                base, before, before.copy(dontLearn = true),
            ),
            "aliases" to DikcizAppRulesSettings.buildAppRulesPatch(
                base, before, before.copy(aliases = listOf("mail", "inbox")),
            ),
            "tags" to DikcizAppRulesSettings.buildAppRulesPatch(
                base, before, before.copy(tags = listOf("work", "daily")),
            ),
            "note" to DikcizAppRulesSettings.buildAppRulesPatch(
                base, before, before.copy(note = "Important owner note"),
            ),
            "smartGroups" to DikcizAppRulesSettings.smartGroupsPatch(
                listOf(DikcizSmartGroup("Work", "tag:work")),
            ),
            "savedSearches" to DikcizAppRulesSettings.savedSearchesPatch(
                listOf(DikcizSavedSearch("Daily", "tag:daily")),
            ),
        )

        cases.forEach { (name, patch) ->
            // Path A: Settings applyAppRulesPatch on a live activity
            val activityA = launchAppRulesActivity()
            val settingsResult = activityA.applyAppRulesPatch(patch)
            assertTrue("$name settings patch failed: ${settingsResult.exceptionOrNull()}", settingsResult.isSuccess)
            val settingsJson = checkNotNull(activityA.homeConfiguration).frecency.toJson().toString()
            UiHomeScenes.reset()

            // Path B: MCP frecencyUpdateAutomation with the exact same patch
            val activityB = launchAppRulesActivity()
            val command = DikcizAutomationCommand(
                type = DikcizAutomationControlPlane.TYPE_FRECENCY_UPDATE,
                request = JSONObject().put(DikcizAutomationControlPlane.KEY_PATCH, JSONObject(patch.toString())),
                actor = DikcizActor.ownerUi("test"),
            )
            activityB.frecencyUpdateAutomation(command)
            val mcpJson = checkNotNull(activityB.homeConfiguration).frecency.toJson().toString()
            UiHomeScenes.reset()

            assertEquals(
                "$name: Settings edit and frecencyUpdate must match byte-for-byte",
                mcpJson,
                settingsJson,
            )
        }
    }

    @Test
    fun capsAndBoundsEnforcedByCodec() {
        // Pins cap: 64 max
        val fullPins = DikcizFrecencyConfiguration(
            pins = (1..DikcizFrecencyConfiguration.MAXIMUM_PINS).map { "example.pkg$it" },
        )
        val snapPin = DikcizAppRulesSettings.snapshotFor(fullPins, "example.extra")
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                fullPins,
                DikcizAppRulesSettings.buildAppRulesPatch(fullPins, snapPin, snapPin.copy(pinned = true)),
            ).isFailure,
        )

        // Temp pins cap: 32 max
        val fullTempPins = DikcizFrecencyConfiguration(
            tempPins = (1..DikcizFrecencyConfiguration.MAXIMUM_TEMP_PINS).map {
                DikcizTempPin("example.pkg$it", 1_900_000_000_000L)
            },
        )
        val snapTemp = DikcizAppRulesSettings.snapshotFor(fullTempPins, "example.extra")
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                fullTempPins,
                DikcizAppRulesSettings.buildAppRulesPatch(
                    fullTempPins,
                    snapTemp,
                    snapTemp.copy(tempPinExpiresAt = 1_900_000_000_000L),
                ),
            ).isFailure,
        )

        // Boost bounds & cap (256 max, 0..10)
        val empty = DikcizFrecencyConfiguration()
        val snapEmpty = DikcizAppRulesSettings.snapshotFor(empty, "example.app0")
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                empty,
                DikcizAppRulesSettings.buildAppRulesPatch(empty, snapEmpty, snapEmpty.copy(boost = 10.1)),
            ).isFailure,
        )
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                empty,
                DikcizAppRulesSettings.buildAppRulesPatch(empty, snapEmpty, snapEmpty.copy(boost = -0.1)),
            ).isFailure,
        )
        val fullBoosts = DikcizFrecencyConfiguration(
            boosts = (1..DikcizFrecencyConfiguration.MAXIMUM_BOOSTS).associate { "example.pkg$it" to 2.0 },
        )
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                fullBoosts,
                DikcizAppRulesSettings.buildAppRulesPatch(
                    fullBoosts,
                    DikcizAppRulesSettings.snapshotFor(fullBoosts, "example.extra"),
                    DikcizAppRulesSettings.snapshotFor(fullBoosts, "example.extra").copy(boost = 2.0),
                ),
            ).isFailure,
        )

        // Demotion bounds (0..1)
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                empty,
                DikcizAppRulesSettings.buildAppRulesPatch(empty, snapEmpty, snapEmpty.copy(demotion = 1.5)),
            ).isFailure,
        )

        // Alias invalid syntax (uppercase / punctuation) & cap (256)
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                empty,
                DikcizAppRulesSettings.buildAppRulesPatch(empty, snapEmpty, snapEmpty.copy(aliases = listOf("BAD!"))),
            ).isFailure,
        )
        val fullAliases = DikcizFrecencyConfiguration(
            aliases = (1..DikcizFrecencyConfiguration.MAXIMUM_ALIASES).associate { "alias$it" to "example.pkg$it" },
        )
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                fullAliases,
                DikcizAppRulesSettings.buildAppRulesPatch(
                    fullAliases,
                    DikcizAppRulesSettings.snapshotFor(fullAliases, "example.extra"),
                    DikcizAppRulesSettings.snapshotFor(fullAliases, "example.extra").copy(aliases = listOf("extra")),
                ),
            ).isFailure,
        )

        // Tags cap (16 per package, max 32 chars, no duplicates)
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                empty,
                DikcizAppRulesSettings.buildAppRulesPatch(
                    empty,
                    snapEmpty,
                    snapEmpty.copy(tags = (1..17).map { "tag$it" }),
                ),
            ).isFailure,
        )
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                empty,
                DikcizAppRulesSettings.buildAppRulesPatch(
                    empty,
                    snapEmpty,
                    snapEmpty.copy(tags = listOf("dup", "dup")),
                ),
            ).isFailure,
        )

        // Note length cap (512 chars)
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                empty,
                DikcizAppRulesSettings.buildAppRulesPatch(
                    empty,
                    snapEmpty,
                    snapEmpty.copy(note = "x".repeat(513)),
                ),
            ).isFailure,
        )

        // Smart groups cap (64) & duplicate case-insensitive name
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                empty,
                DikcizAppRulesSettings.smartGroupsPatch(
                    (1..65).map { DikcizSmartGroup("Group$it", "tag:g$it") },
                ),
            ).isFailure,
        )
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                empty,
                DikcizAppRulesSettings.smartGroupsPatch(
                    listOf(DikcizSmartGroup("Work", "a"), DikcizSmartGroup("work", "b")),
                ),
            ).isFailure,
        )

        // Saved searches cap (64) & blank query
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                empty,
                DikcizAppRulesSettings.savedSearchesPatch(
                    (1..65).map { DikcizSavedSearch("Search$it", "q$it") },
                ),
            ).isFailure,
        )
        assertTrue(
            DikcizAppRulesSettings.validatePatch(
                empty,
                DikcizAppRulesSettings.savedSearchesPatch(
                    listOf(DikcizSavedSearch("Empty", "")),
                ),
            ).isFailure,
        )
    }

    @Test
    fun hiddenAndArchivedAppsNeverListedOrCountedBeforeReveal() {
        val visiblePkg = "example.invented.app0"
        val hiddenPkg = "example.invented.app1"
        val archivedPkg = "example.invented.app2"
        val hiddenComp = UiHomeScenes.component(1)
        val archivedComp = UiHomeScenes.component(2)
        val expiry = 1_900_000_000_000L

        val activity = launchAppRulesActivity { cfg ->
            cfg.copy(
                frecency = cfg.frecency.copy(
                    hidden = listOf(hiddenPkg),
                    archived = listOf(DikcizArchivedApp(archivedPkg, 1_700_000_000_000L)),
                    pins = listOf(hiddenComp, archivedComp),
                    tempPins = listOf(
                        DikcizTempPin(hiddenComp, expiry, "secret-tray"),
                        DikcizTempPin(archivedComp, expiry, "archived-tray"),
                    ),
                    demotions = mapOf(hiddenPkg to 0.5, archivedPkg to 0.4),
                    boosts = mapOf(visiblePkg to 2.0, hiddenPkg to 4.0, archivedPkg to 3.0),
                    exclusions = listOf(hiddenPkg, archivedPkg),
                    dontLearn = listOf(hiddenPkg, archivedPkg),
                    aliases = mapOf("secword" to hiddenPkg, "archword" to archivedPkg),
                    tags = mapOf(hiddenPkg to listOf("sectag"), archivedPkg to listOf("archtag")),
                    notes = mapOf(hiddenPkg to "secret note text", archivedPkg to "archived note text"),
                ),
            )
        }
        val frecency = checkNotNull(activity.homeConfiguration).frecency
        val hiddenLabel = activity.launchableApps()
            .firstOrNull { it.component.packageName == hiddenPkg }?.label ?: hiddenPkg
        val archivedLabel = activity.launchableApps()
            .firstOrNull { it.component.packageName == archivedPkg }?.label ?: archivedPkg

        // Pure counts exclude both hidden and archived.
        assertEquals(1, DikcizAppRulesSettings.visibleCount(frecency, AppRuleSection.All))
        assertEquals(0, DikcizAppRulesSettings.visibleCount(frecency, AppRuleSection.TempPins))
        assertEquals(1, DikcizAppRulesSettings.visibleCount(frecency, AppRuleSection.Boosts))
        assertEquals(0, DikcizAppRulesSettings.visibleCount(frecency, AppRuleSection.Exclusions))
        assertEquals(0, DikcizAppRulesSettings.visibleCount(frecency, AppRuleSection.Aliases))
        assertEquals(0, DikcizAppRulesSettings.visibleCount(frecency, AppRuleSection.Tags))
        assertEquals(0, DikcizAppRulesSettings.visibleCount(frecency, AppRuleSection.Notes))

        // Screen text contains no hidden/archived names, aliases, tags, notes, or hidden count.
        val screenRoot = checkNotNull(activity.settingsHost().hostView)
        val hiddenRow = checkNotNull(activity.automationViews["settings:item:app-rules-hidden"])
        assertFalse(
            "Hidden apps row on App rules must not reveal hidden count",
            hiddenRow.contentDescription?.toString()?.contains("(1)") == true,
        )
        val screenTexts = findViews(screenRoot, TextView::class.java).map { it.text?.toString().orEmpty() }
        listOf(hiddenPkg, archivedPkg, hiddenLabel, archivedLabel, "secword", "sectag", "secret note text")
            .forEach { secret ->
                assertFalse("Leaked '$secret' on App rules screen", screenTexts.any { secret in it })
            }

        // Opening every list sheet + app picker never shows hidden/archived data.
        AppRuleSection.entries.forEach { section ->
            activity.showAppRulesListSheet(section)
            idle()
            val overlay = checkNotNull(activity.overlayHostOrNull())
            val texts = findViews(overlay, TextView::class.java).map { it.text?.toString().orEmpty() }
            listOf(hiddenPkg, archivedPkg, hiddenLabel, archivedLabel, "secword", "sectag", "secret note text")
                .forEach { secret ->
                    assertFalse("Leaked '$secret' in $section list sheet", texts.any { secret in it })
                }
            overlay.handleBack()
            idle()
        }

        activity.showVisibleAppPickerSheet {}
        idle()
        val pickerTexts = findViews(checkNotNull(activity.overlayHostOrNull()), TextView::class.java)
            .map { it.text?.toString().orEmpty() }
        assertFalse("Hidden app in picker", pickerTexts.any { it == hiddenPkg || it == hiddenLabel })
        assertFalse("Archived app in picker", pickerTexts.any { it == archivedPkg || it == archivedLabel })
        activity.overlayHostOrNull()?.handleBack()
        idle()

        // Existing Hidden apps reveal DOES allow opening and editing rules for the hidden app,
        // tagged with activeDialogReferencesHidden = true and index-based semantic ID.
        hiddenRow.performClick()
        idle()
        val hiddenDialog = checkNotNull(activity.activeDialog)
        assertTrue(hiddenDialog.isShowing)
        val rulesLinkId = "${DikcizHomeActivity.SEMANTIC_HIDDEN_APP_UNHIDE_PREFIX}rules:0"
        val rulesLink = checkNotNull(activity.automationViews[rulesLinkId])
        assertTrue(activity.referencesHiddenApp(rulesLinkId, rulesLink))
        rulesLink.performClick()
        idle()

        val editorDialog = checkNotNull(activity.activeDialog)
        assertTrue(editorDialog.isShowing)
        assertTrue(
            "Hidden app rule editor dialog must be marked activeDialogReferencesHidden",
            activity.activeDialogReferencesHidden,
        )
        val editorRoot = checkNotNull(editorDialog.window?.decorView)
        fieldByLabel(editorRoot, context.getString(R.string.dikciz_settings_app_rules_field_note))
            .input.setText("Updated hidden note")
        clickButton(editorRoot, context.getString(R.string.dikciz_settings_save))
        assertEquals(
            "Updated hidden note",
            checkNotNull(activity.homeConfiguration).frecency.notes[hiddenPkg],
        )
    }

    @Test
    fun settingDontLearnPrunesGraphAndQueryMemoryThroughExistingPath() {
        val targetPkg = "example.invented.app0"
        val keptPkg = "example.invented.app1"
        val targetKey = UiHomeScenes.component(0)
        val keptKey = UiHomeScenes.component(1)
        val priorShown = DikcizSmartDefaultsUiState.noticeShownInProcess
        DikcizSmartDefaultsUiState.noticeShownInProcess = true
        try {
            val activity = launchAppRulesActivity { cfg ->
                DikcizSmartDefaultsMigration.withStamp(
                    cfg.copy(
                        frecency = cfg.frecency.copy(
                            graphSearchEnabled = true,
                            queryPriorEnabled = true,
                        ),
                    ),
                    DikcizSmartDefaultsStamp(
                        version = DikcizSmartDefaults.VERSION,
                        state = DikcizSmartDefaultsStamp.State.Applied,
                        noticePending = false,
                        changes = emptyMap(),
                    ),
                )
            }
            val nowMs = System.currentTimeMillis()

            // Sync initial flags, then record real transitions through graphWiring + seed query-prior file.
            activity.syncGraphWiring()
            activity.graphWiring.onLaunch(targetKey, DikcizLaunchSource.Drawer, LaunchOrigin.OWNER, nowMs - 20_000L)
            activity.graphWiring.onLaunch(keptKey, DikcizLaunchSource.Drawer, LaunchOrigin.OWNER, nowMs - 10_000L)
            activity.graphWiring.onLaunch(targetKey, DikcizLaunchSource.Drawer, LaunchOrigin.OWNER, nowMs - 5_000L)
            activity.graphWiring.flush(nowMs)
            activity.graphExecutor.submit {}.get(5, java.util.concurrent.TimeUnit.SECONDS)
            val graphFile = File(activity.filesDir, FileGraphStoreFiles.GRAPH_FILE)
            assertTrue(
                "Precondition: graph file must contain $targetPkg before setting don't-learn",
                targetPkg in graphFile.readText(),
            )

            val queryStore = DikcizQueryPriorStore(ByteArray(32) { 7 })
            queryStore.recordPick("au", targetKey, nowMs - 5_000L)
            queryStore.recordPick("br", keptKey, nowMs - 5_000L)
            val queryFile = File(activity.filesDir, FileGraphStoreFiles.QUERY_FILE)
            queryFile.writeText(queryStore.serialize(nowMs))
            assertTrue(
                "Precondition: query-prior file must contain $targetPkg before setting don't-learn",
                targetPkg in queryFile.readText(),
            )

            // Open editor for targetPkg and enable Don't learn, then Save.
            activity.showAppRuleEditorSheet(targetPkg, isHiddenReveal = false)
            idle()
            val overlay = checkNotNull(activity.overlayHostOrNull())
            val dontLearnRow = rowByTitle(
                overlay,
                context.getString(R.string.dikciz_settings_app_rules_field_dont_learn),
            )
            dontLearnRow.performClick()
            idle()
            clickButton(overlay, context.getString(R.string.dikciz_settings_save))
            activity.graphExecutor.submit {}.get(5, java.util.concurrent.TimeUnit.SECONDS)
            idle()

            assertTrue(targetPkg in checkNotNull(activity.homeConfiguration).frecency.dontLearn)
            val graphTextAfter = graphFile.readText()
            assertFalse(
                "Graph file must prune $targetPkg after setting don't-learn: $graphTextAfter",
                targetPkg in graphTextAfter,
            )
            val queryTextAfter = queryFile.readText()
            assertFalse(
                "Query-prior file must prune $targetPkg after setting don't-learn: $queryTextAfter",
                targetPkg in queryTextAfter,
            )
            assertTrue(
                "Unrelated app $keptPkg should remain in query-prior file",
                keptPkg in queryTextAfter,
            )
        } finally {
            DikcizSmartDefaultsUiState.noticeShownInProcess = priorShown
        }
    }

    @Test
    fun perAppEditorSavesAllRulesAndUndoRestores() {
        val pkg = "example.invented.app0"
        val activity = launchAppRulesActivity()
        activity.showAppRuleEditorSheet(pkg, isHiddenReveal = false)
        idle()

        val overlay = checkNotNull(activity.overlayHostOrNull())
        rowByTitle(overlay, context.getString(R.string.dikciz_settings_app_rules_field_pin)).performClick()
        rowByTitle(overlay, context.getString(R.string.dikciz_settings_app_rules_field_exclude)).performClick()
        rowByTitle(overlay, context.getString(R.string.dikciz_settings_app_rules_field_dont_learn)).performClick()
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_field_temp_pin_expiry))
            .input.setText("2027-06-01 08:00")
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_field_temp_pin_tray))
            .input.setText("trip")
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_field_demote))
            .input.setText("0.5")
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_field_boost))
            .input.setText("2.5")
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_field_aliases))
            .input.setText("mail, inbox")
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_field_tags))
            .input.setText("work, urgent")
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_field_note))
            .input.setText("Primary work app")
        idle()

        clickButton(overlay, context.getString(R.string.dikciz_settings_save))

        val saved = checkNotNull(activity.homeConfiguration).frecency
        assertTrue(saved.pins.any { frecencyEntryPackage(it) == pkg })
        assertEquals(1, saved.tempPins.size)
        assertEquals("trip", saved.tempPins.single().tray)
        assertEquals(0.5, saved.demotions[pkg])
        assertEquals(2.5, saved.boosts[pkg])
        assertTrue(pkg in saved.exclusions)
        assertTrue(pkg in saved.dontLearn)
        assertEquals(pkg, saved.aliases["mail"])
        assertEquals(pkg, saved.aliases["inbox"])
        assertEquals(listOf("work", "urgent"), saved.tags[pkg])
        assertEquals("Primary work app", saved.notes[pkg])

        // Journal undo restores all 9 fields cleanly in one step.
        undoLatestEdit(activity)
        val undone = checkNotNull(activity.homeConfiguration).frecency
        assertTrue(undone.pins.isEmpty())
        assertTrue(undone.tempPins.isEmpty())
        assertTrue(undone.demotions.isEmpty())
        assertTrue(undone.boosts.isEmpty())
        assertTrue(undone.exclusions.isEmpty())
        assertTrue(undone.dontLearn.isEmpty())
        assertTrue(undone.aliases.isEmpty())
        assertTrue(undone.tags.isEmpty())
        assertTrue(undone.notes.isEmpty())

        // Inline reversePatch undo also works cleanly.
        val snap = DikcizAppRulesSettings.snapshotFor(undone, pkg)
        val boostPatch = DikcizAppRulesSettings.buildAppRulesPatch(undone, snap, snap.copy(boost = 4.0))
        assertTrue(activity.applyAppRulesPatch(boostPatch, undoMessage = "Saved").isSuccess)
        assertEquals(4.0, checkNotNull(activity.homeConfiguration).frecency.boosts[pkg])
        val reverse = DikcizAppRulesSettings.reversePatch(undone, boostPatch)
        assertTrue(activity.applyAppRulesPatch(reverse, undoMessage = null).isSuccess)
        assertNull(checkNotNull(activity.homeConfiguration).frecency.boosts[pkg])
    }

    @Test
    fun smartGroupsAndSavedSearchesAddRenameEditDeleteAndUndo() {
        val activity = launchAppRulesActivity()
        val overlay = checkNotNull(activity.overlayHostOrNull())

        // Smart group: add -> rename + edit query -> delete -> undo.
        activity.automationViews["settings:item:app-rules-smart-groups"]!!.performClick()
        idle()
        clickButton(overlay, context.getString(R.string.dikciz_settings_app_rules_smart_group_add))
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_query_name))
            .input.setText("Work")
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_query_text))
            .input.setText("tag:work")
        clickButton(overlay, context.getString(R.string.dikciz_settings_save))
        assertEquals(
            listOf(DikcizSmartGroup("Work", "tag:work")),
            checkNotNull(activity.homeConfiguration).frecency.smartGroups,
        )

        rowByTitle(overlay, "Work").performClick()
        idle()
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_query_name))
            .input.setText("Office")
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_query_text))
            .input.setText("tag:office")
        clickButton(overlay, context.getString(R.string.dikciz_settings_save))
        assertEquals(
            listOf(DikcizSmartGroup("Office", "tag:office")),
            checkNotNull(activity.homeConfiguration).frecency.smartGroups,
        )

        rowByTitle(overlay, "Office").performClick()
        idle()
        clickButton(overlay, context.getString(R.string.dikciz_settings_app_rules_delete))
        assertTrue(checkNotNull(activity.homeConfiguration).frecency.smartGroups.isEmpty())

        undoLatestEdit(activity)
        assertEquals(
            listOf(DikcizSmartGroup("Office", "tag:office")),
            checkNotNull(activity.homeConfiguration).frecency.smartGroups,
        )
        overlay.handleBack()
        idle()

        // Saved search: add -> rename + edit -> delete -> undo.
        activity.automationViews["settings:item:app-rules-saved-searches"]!!.performClick()
        idle()
        clickButton(overlay, context.getString(R.string.dikciz_settings_app_rules_saved_search_add))
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_query_name))
            .input.setText("Inbox")
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_query_text))
            .input.setText("mail")
        clickButton(overlay, context.getString(R.string.dikciz_settings_save))
        assertEquals(
            listOf(DikcizSavedSearch("Inbox", "mail")),
            checkNotNull(activity.homeConfiguration).frecency.savedSearches,
        )

        rowByTitle(overlay, "Inbox").performClick()
        idle()
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_query_name))
            .input.setText("Messages")
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_query_text))
            .input.setText("chat")
        clickButton(overlay, context.getString(R.string.dikciz_settings_save))
        assertEquals(
            listOf(DikcizSavedSearch("Messages", "chat")),
            checkNotNull(activity.homeConfiguration).frecency.savedSearches,
        )

        rowByTitle(overlay, "Messages").performClick()
        idle()
        clickButton(overlay, context.getString(R.string.dikciz_settings_app_rules_delete))
        assertTrue(checkNotNull(activity.homeConfiguration).frecency.savedSearches.isEmpty())

        undoLatestEdit(activity)
        assertEquals(
            listOf(DikcizSavedSearch("Messages", "chat")),
            checkNotNull(activity.homeConfiguration).frecency.savedSearches,
        )
    }

    @Test
    fun learnedScreenExcludesHiddenAppsAndOpensEditorOnTap() {
        val visibleComp = UiHomeScenes.component(0)
        val hiddenPkg = "example.invented.app1"
        val hiddenComp = UiHomeScenes.component(1)
        val activity = launchAppRulesActivity(screen = SettingsScreenId.LEARNED) { cfg ->
            cfg.copy(
                frecency = cfg.frecency.copy(
                    pins = listOf(visibleComp, hiddenComp),
                    hidden = listOf(hiddenPkg),
                ),
            )
        }
        val root = checkNotNull(activity.settingsHost().hostView)
        val allTexts = findViews(root, TextView::class.java).map { it.text?.toString().orEmpty() }
        val hiddenLabel = activity.launchableApps()
            .firstOrNull { it.component.packageName == hiddenPkg }?.label ?: hiddenPkg
        assertFalse(
            "Hidden app $hiddenLabel must not appear on Learned screen before reveal: $allTexts",
            allTexts.any { hiddenLabel in it || hiddenPkg in it },
        )
        val visibleLabel = activity.launchableApps()
            .firstOrNull { it.component.packageName == "example.invented.app0" }?.label
            ?: "example.invented.app0"
        val visibleRow = rowByTitle(root, visibleLabel)
        visibleRow.performClick()
        idle()
        assertTrue(
            "Tapping a Learned app row should open the rule editor sheet instead of deleting immediately",
            activity.overlayHostOrNull()?.hasModal == true,
        )
        assertTrue(
            "Visible app must remain pinned until user edits and saves",
            visibleComp in checkNotNull(activity.homeConfiguration).frecency.pins,
        )

        // Toggle pin off inside the editor and save.
        val overlay = checkNotNull(activity.overlayHostOrNull())
        rowByTitle(overlay, context.getString(R.string.dikciz_settings_app_rules_field_pin)).performClick()
        idle()
        clickButton(overlay, context.getString(R.string.dikciz_settings_save))
        assertFalse(visibleComp in checkNotNull(activity.homeConfiguration).frecency.pins)
    }

    @Test
    fun talkBackNamesAndUiAuditPassAcrossFontScalesAndRtl() {
        listOf(1.0f, 1.3f, 2.0f).forEach { scale ->
            applyFontScale(scale)
            val view = UiScenes.settings(
                context = context,
                screen = SettingsScreenId.APP_RULES,
                mode = if (scale == 1.3f) UiMode.Light else UiMode.Dark,
                appRulesSample = true,
            )
            attach(view, 412, 915)
            idle()
            val findings = UiAudit.audit(view)
                .map { it.key() }
                .filterNot { it.startsWith("r7|") && "ScrollView" in it }
            assertEquals("UiAudit findings at fontScale=$scale", emptyList<String>(), findings)

            val stops = A11yRoute.stops(view)
            assertTrue("Expected TalkBack stops at fontScale=$scale", stops.isNotEmpty())
            assertEquals(
                "A11y gaps at fontScale=$scale",
                emptyList<String>(),
                A11yRoute.gaps("app-rules-$scale", stops),
            )
            UiHomeScenes.reset()
        }

        // RTL check at 1.0x
        applyFontScale(1.0f)
        val rtlView = UiScenes.settings(
            context = context,
            screen = SettingsScreenId.APP_RULES,
            mode = UiMode.Dark,
            appRulesSample = true,
        )
        rtlView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        attach(rtlView, 412, 915)
        idle()
        val rtlFindings = UiAudit.audit(rtlView)
            .map { it.key() }
            .filterNot { it.startsWith("r7|") && "ScrollView" in it }
        assertEquals("RTL UiAudit findings", emptyList<String>(), rtlFindings)
        UiHomeScenes.reset()

        // Per-app rule editor sheet TalkBack names & gaps
        val activity = launchAppRulesActivity()
        activity.showAppRuleEditorSheet("example.invented.app0", isHiddenReveal = false)
        idle()
        val overlay = checkNotNull(activity.overlayHostOrNull())
        attach(overlay, 412, 915)
        idle()
        val editorStops = A11yRoute.stops(overlay)
        assertTrue("Editor sheet must expose TalkBack stops", editorStops.size >= 10)
        assertEquals(
            "Editor sheet TalkBack gaps",
            emptyList<String>(),
            A11yRoute.gaps("app-rules-editor", editorStops),
        )
    }

    @Test
    fun hiddenAppSaveDoesNotLeakLabelAndSupportsInlineUndo() {
        val hiddenPkg = "example.invented.app1"
        val activity = launchAppRulesActivity { cfg ->
            cfg.copy(
                frecency = cfg.frecency.copy(
                    hidden = listOf(hiddenPkg),
                    notes = mapOf(hiddenPkg to "initial hidden note"),
                ),
            )
        }
        val hiddenLabel = activity.launchableApps()
            .firstOrNull { it.component.packageName == hiddenPkg }?.label ?: hiddenPkg
        ShadowToast.reset()

        val hiddenRow = checkNotNull(activity.automationViews["settings:item:app-rules-hidden"])
        hiddenRow.performClick()
        idle()

        val rulesLinkId = "${DikcizHomeActivity.SEMANTIC_HIDDEN_APP_UNHIDE_PREFIX}rules:0"
        checkNotNull(activity.automationViews[rulesLinkId]).performClick()
        idle()
        val editorDialog = checkNotNull(activity.activeDialog)
        assertTrue(editorDialog.isShowing)
        assertTrue(activity.activeDialogReferencesHidden)

        // Update the hidden app's note and Save.
        val editorRoot = checkNotNull(editorDialog.window?.decorView)
        fieldByLabel(editorRoot, context.getString(R.string.dikciz_settings_app_rules_field_note))
            .input.setText("Updated hidden note")
        clickButton(editorRoot, context.getString(R.string.dikciz_settings_save))

        assertEquals(
            "Updated hidden note",
            checkNotNull(activity.homeConfiguration).frecency.notes[hiddenPkg],
        )
        assertNull("Protected dialog should close so inline Undo is visible", activity.activeDialog)
        assertFalse(activity.activeDialogReferencesHidden)

        assertEquals(
            "Hidden-app save must not fall back to an unprotected Toast: ${ShadowToast.getTextOfLatestToast()}",
            0,
            ShadowToast.shownToastCount(),
        )
        val overlay = checkNotNull(activity.overlayHostOrNull())
        val overlayTexts = findViews(overlay, TextView::class.java)
            .map { it.text?.toString().orEmpty() }
        assertFalse(
            "Hidden-app save message must not leak app label '$hiddenLabel': $overlayTexts",
            overlayTexts.any { hiddenLabel in it || hiddenPkg in it },
        )
        assertTrue(
            "Expected generic 'Saved rules' message in overlayHost: $overlayTexts",
            overlayTexts.any { it == "Saved rules" },
        )

        // Inline Undo button in overlayHost restores the hidden app's previous note.
        clickButton(overlay, "Undo")
        assertEquals(
            "initial hidden note",
            checkNotNull(activity.homeConfiguration).frecency.notes[hiddenPkg],
        )
    }

    @Test
    fun hiddenAppEditorCancelReturnsToHiddenAppsDialog() {
        val hiddenPkg = "example.invented.app1"
        val activity = launchAppRulesActivity { cfg ->
            cfg.copy(frecency = cfg.frecency.copy(hidden = listOf(hiddenPkg)))
        }
        checkNotNull(activity.automationViews["settings:item:app-rules-hidden"]).performClick()
        idle()
        val rulesLinkId = "${DikcizHomeActivity.SEMANTIC_HIDDEN_APP_UNHIDE_PREFIX}rules:0"
        checkNotNull(activity.automationViews[rulesLinkId]).performClick()
        idle()

        val editorRoot = checkNotNull(checkNotNull(activity.activeDialog).window?.decorView)
        clickButton(editorRoot, context.getString(R.string.dikciz_dialog_cancel))
        assertTrue(
            "Cancel on hidden-app rule editor should return to Hidden apps dialog",
            activity.activeDialog?.isShowing == true,
        )
        assertNotNull(
            "Hidden apps dialog should expose its rule link after Cancel",
            activity.automationViews[rulesLinkId],
        )
    }

    @Test
    fun unchangedTempPinPreservesExactMillisOnNoOpAndUnrelatedEdit() {
        val pkg = "example.invented.app0"
        val comp = UiHomeScenes.component(0)
        // Non-zero seconds and milliseconds, as written by Project tray.
        val exactExpiry = 1_900_000_045_678L
        assertTrue(exactExpiry % 60_000L != 0L)

        val activity = launchAppRulesActivity { cfg ->
            cfg.copy(
                frecency = cfg.frecency.copy(
                    tempPins = listOf(DikcizTempPin(comp, exactExpiry, "trip")),
                ),
            )
        }
        val initialFrecency = checkNotNull(activity.homeConfiguration).frecency
        val journalBefore = DikcizUndo.attach(activity.filesDir).entries().size

        // 1. No-op Save must neither truncate tempPin nor write a spurious config/undo entry.
        activity.showAppRuleEditorSheet(pkg, isHiddenReveal = false)
        idle()
        val overlay = checkNotNull(activity.overlayHostOrNull())
        clickButton(overlay, context.getString(R.string.dikciz_settings_save))
        assertEquals(
            exactExpiry,
            checkNotNull(activity.homeConfiguration).frecency.tempPins.single().expiresAtEpochMilliseconds,
        )
        assertEquals(
            "No-op Save must not record a spurious undo entry",
            journalBefore,
            DikcizUndo.attach(activity.filesDir).entries().size,
        )

        // 2. Editing an unrelated field (note) must preserve exactExpiry and match single-field frecencyUpdate.
        activity.showAppRuleEditorSheet(pkg, isHiddenReveal = false)
        idle()
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_field_note))
            .input.setText("Only note changed")
        clickButton(overlay, context.getString(R.string.dikciz_settings_save))

        val afterUi = checkNotNull(activity.homeConfiguration).frecency
        assertEquals("Only note changed", afterUi.notes[pkg])
        assertEquals(exactExpiry, afterUi.tempPins.single().expiresAtEpochMilliseconds)

        val expectedMcp = DikcizFrecencyCodec.applyPatch(
            initialFrecency,
            JSONObject().put("notes", JSONObject().put(pkg, "Only note changed")),
            "patch",
        )
        assertEquals(expectedMcp.toJson().toString(), afterUi.toJson().toString())
    }

    @Test
    fun inlineUndoRefreshesOpenListSheetsForNamedQueriesAndAppRules() {
        val pkg = "example.invented.app0"
        val activity = launchAppRulesActivity { cfg ->
            cfg.copy(
                frecency = cfg.frecency.copy(
                    boosts = mapOf(pkg to 2.0),
                    smartGroups = listOf(DikcizSmartGroup("Work", "tag:work")),
                    savedSearches = listOf(DikcizSavedSearch("Inbox", "mail")),
                ),
            )
        }
        val appLabel = activity.launchableApps()
            .firstOrNull { it.component.packageName == pkg }?.label ?: pkg
        val overlay = checkNotNull(activity.overlayHostOrNull())

        // 1. Smart groups: delete -> inline Undo must restore row in still-open list sheet.
        checkNotNull(activity.automationViews["settings:item:app-rules-smart-groups"]).performClick()
        idle()
        rowByTitle(overlay, "Work").performClick()
        idle()
        clickButton(overlay, context.getString(R.string.dikciz_settings_app_rules_delete))
        assertTrue(checkNotNull(activity.homeConfiguration).frecency.smartGroups.isEmpty())
        assertFalse(
            "Deleted smart group should disappear from open list sheet",
            findViews(overlay, TextView::class.java).any { it.text?.toString() == "Work" },
        )
        clickButton(overlay, "Undo")
        assertEquals(
            listOf(DikcizSmartGroup("Work", "tag:work")),
            checkNotNull(activity.homeConfiguration).frecency.smartGroups,
        )
        assertTrue(
            "Undone smart-group delete must refresh the open list sheet",
            findViews(overlay, TextView::class.java).any { it.text?.toString() == "Work" },
        )

        // 2. Smart groups: add -> inline Undo must remove stale row from open list sheet.
        clickButton(overlay, context.getString(R.string.dikciz_settings_app_rules_smart_group_add))
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_query_name))
            .input.setText("Trip")
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_query_text))
            .input.setText("tag:trip")
        clickButton(overlay, context.getString(R.string.dikciz_settings_save))
        assertTrue(findViews(overlay, TextView::class.java).any { it.text?.toString() == "Trip" })
        clickButton(overlay, "Undo")
        assertEquals(1, checkNotNull(activity.homeConfiguration).frecency.smartGroups.size)
        assertFalse(
            "Undone smart-group add must remove the stale row from the open list sheet",
            findViews(overlay, TextView::class.java).any { it.text?.toString() == "Trip" },
        )
        overlay.handleBack()
        idle()

        // 3. Saved searches: delete -> inline Undo refreshes open list sheet.
        checkNotNull(activity.automationViews["settings:item:app-rules-saved-searches"]).performClick()
        idle()
        rowByTitle(overlay, "Inbox").performClick()
        idle()
        clickButton(overlay, context.getString(R.string.dikciz_settings_app_rules_delete))
        assertTrue(checkNotNull(activity.homeConfiguration).frecency.savedSearches.isEmpty())
        clickButton(overlay, "Undo")
        assertEquals(
            listOf(DikcizSavedSearch("Inbox", "mail")),
            checkNotNull(activity.homeConfiguration).frecency.savedSearches,
        )
        assertTrue(
            "Undone saved-search delete must refresh the open list sheet",
            findViews(overlay, TextView::class.java).any { it.text?.toString() == "Inbox" },
        )
        overlay.handleBack()
        idle()

        // 4. App rules list sheet: clear boost -> inline Undo restores app row in open list sheet.
        checkNotNull(activity.automationViews["settings:item:app-rules-boosts"]).performClick()
        idle()
        rowByTitle(overlay, appLabel).performClick()
        idle()
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_field_boost))
            .input.setText("")
        clickButton(overlay, context.getString(R.string.dikciz_settings_save))
        assertTrue(checkNotNull(activity.homeConfiguration).frecency.boosts.isEmpty())
        assertFalse(
            "Cleared boost should remove app from open Boosts list sheet",
            findViews(overlay, TextView::class.java).any { it.text?.toString() == appLabel },
        )
        clickButton(overlay, "Undo")
        assertEquals(2.0, checkNotNull(activity.homeConfiguration).frecency.boosts[pkg])
        assertTrue(
            "Undone app-rule edit must refresh the open App rules list sheet",
            findViews(overlay, TextView::class.java).any { it.text?.toString() == appLabel },
        )
    }

    @Test
    fun staleEditorRefusesInsteadOfClobberingInterveningEdit() {
        val pkg = "example.invented.app0"
        val activity = launchAppRulesActivity()
        activity.showAppRuleEditorSheet(pkg, isHiddenReveal = false)
        idle()
        val overlay = checkNotNull(activity.overlayHostOrNull())
        // Another writer (MCP frecencyUpdate) changes this app while
        // the editor is open; the editor still holds the old snapshot.
        assertTrue(
            activity.updateConfiguration { current ->
                current.copy(
                    frecency = current.frecency.copy(
                        aliases = mapOf("intervening" to pkg),
                    ),
                )
            },
        )
        fieldByLabel(overlay, context.getString(R.string.dikciz_settings_app_rules_field_aliases))
            .input.setText("mine")
        clickButton(overlay, context.getString(R.string.dikciz_settings_save))
        val saved = checkNotNull(activity.homeConfiguration).frecency
        assertEquals(
            "intervening alias must survive a stale editor save",
            pkg,
            saved.aliases["intervening"],
        )
        assertNull("stale editor alias must not be written", saved.aliases["mine"])
    }
}
