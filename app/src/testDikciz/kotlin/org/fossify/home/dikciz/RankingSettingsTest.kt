package org.fossify.home.dikciz

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import java.io.File
import java.time.Duration
import java.time.ZoneOffset
import org.fossify.home.R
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

/**
 * D29-13: Ranking page in Settings — registry, search, parity,
 * coverage, codec-backed bounds validation, save, undo, reset,
 * and UI audit (I-11).
 */
@RunWith(RobolectricTestRunner::class)
class RankingSettingsTest : UiStageTest() {

    private val expectedRowIds = listOf(
        "settings:item:ranking-preset",
        "settings:item:ranking-weight-launch",
        "settings:item:ranking-weight-foreground",
        "settings:item:ranking-weight-recency",
        "settings:item:ranking-weight-search",
        "settings:item:ranking-weight-notification",
        "settings:item:ranking-weight-burst",
        "settings:item:ranking-half-life",
        "settings:item:ranking-window",
        "settings:item:ranking-hysteresis",
        "settings:item:ranking-churn",
        "settings:item:ranking-freeze-start",
        "settings:item:ranking-freeze-end",
        "settings:item:ranking-freeze-label",
        "settings:item:ranking-reset",
    )

    private val rankingConfigKeys = setOf(
        "frecency.preset",
        "frecency.weights",
        "frecency.halfLifeDays",
        "frecency.windowDays",
        "frecency.hysteresisMargin",
        "frecency.churnBudgetPerDay",
        "frecency.freezeStartedAtEpochMilliseconds",
        "frecency.freezeUntilEpochMilliseconds",
        "frecency.freezeLabel",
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

    private fun launchRankingActivity(
        configure: (HomeConfiguration) -> HomeConfiguration = { it },
    ): DikcizHomeActivity {
        var captured: DikcizHomeActivity? = null
        UiHomeScenes.build(
            context,
            UiHomeScene(
                configure = configure,
                after = { activity ->
                    captured = activity
                    activity.homeConfiguration?.let { seeded ->
                        activity.homeConfigStore.save(
                            seeded,
                            DikcizUndoContext(
                                actorLabel = "test:seed",
                                actorKind = "ownerUi",
                                commandType = "seed",
                                summary = "Seed test config",
                                owner = true,
                            ),
                        )
                    }
                    activity.openSettingsHost(SettingsScreenId.RANKING)
                    idle()
                },
            ),
        )
        return checkNotNull(captured)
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
    fun rankingWeightFieldsCoverAllCodecWeightKeys() {
        // D30-5: 6/6 parity, no future drift.
        assertEquals(
            DikcizFrecencyCodec.WEIGHT_KEYS,
            RankingWeightField.entries.map { it.patchKey }.toSet(),
        )
        assertEquals(6, RankingWeightField.entries.size)
        val weights = DikcizFrecencyWeights(
            frequency = 1.1, recency = 1.2, foreground = 1.3,
            search = 1.4, notification = 1.5, burst = 1.6,
        )
        assertEquals(1.5, RankingWeightField.Notification.read(weights), 0.0)
        assertEquals(1.6, RankingWeightField.Burst.read(weights), 0.0)
        // Every field validates through the codec patch path.
        for (field in RankingWeightField.entries) {
            val patched = DikcizFrecencyCodec.applyPatch(
                DikcizFrecencyConfiguration(),
                DikcizRankingSettings.weightPatch(field, 0.25),
                "patch",
            )
            assertEquals(
                field.patchKey, 0.25, field.read(patched.weights), 0.0,
            )
        }
    }

    @Test
    fun rankingScreenAndAllRowsRegistered() {
        val screenRow = SettingsRegistry.byId("settings:screen:ranking")
        assertNotNull("settings:screen:ranking must be registered", screenRow)
        assertEquals(SettingsScreenId.SEARCH_PREDICTIONS, screenRow!!.screen)
        assertEquals(RowKind.OPEN_SCREEN, screenRow.kind)
        assertEquals(SettingsScreenId.RANKING, screenRow.target)
        expectedRowIds.forEach { id ->
            val row = SettingsRegistry.byId(id)
            assertNotNull("missing ranking row $id", row)
            assertEquals(SettingsScreenId.RANKING, row!!.screen)
            assertTrue("$id must be rendered", row.rendered)
        }
        assertTrue(SettingsRegistry.byId("settings:item:ranking-reset")!!.guarded)
    }

    @Test
    fun settingsSearchFindsEveryRankingRow() {
        val resDirs = listOf(
            File("app/src/dikciz/res/values"),
            File("src/dikciz/res/values"),
        )
        val dir = resDirs.firstOrNull { it.isDirectory }
            ?: error("dikciz res/values not found")
        val byName = mutableMapOf<String, String>()
        dir.listFiles { file -> file.name.startsWith("strings") }
            ?.forEach { file ->
                Regex("<string name=\"([^\"]+)\">([^<]*)</string>")
                    .findAll(file.readText())
                    .forEach { match ->
                        byName[match.groupValues[1]] = match.groupValues[2]
                            .replace(Regex("%\\d+\\$[sd]"), "")
                            .trim()
                    }
            }
        val idByName = R.string::class.java.fields
            .associate { it.name to it.getInt(null) }
        val texts = byName.entries.mapNotNull { (name, text) ->
            idByName[name]?.let { it to text }
        }.toMap()

        val indexed = SettingsRegistry.rows
            .filter { it.rendered }
            .map { row ->
                IndexedSettingsRow(
                    rowId = row.id,
                    screen = row.screen,
                    title = texts[row.title] ?: error("no text for ${row.id}"),
                    section = row.section?.let { texts[it] },
                    screenTitle = texts[row.screen.title].orEmpty(),
                    keywords = SettingsKeywords.forRow(row.id),
                    guarded = row.guarded,
                )
            }

        val queries = mapOf(
            "ranking" to "settings:screen:ranking",
            "preset" to "settings:item:ranking-preset",
            "launch weight" to "settings:item:ranking-weight-launch",
            "foreground weight" to "settings:item:ranking-weight-foreground",
            "recency weight" to "settings:item:ranking-weight-recency",
            "search selection weight" to "settings:item:ranking-weight-search",
            "notification weight" to "settings:item:ranking-weight-notification",
            "burst weight" to "settings:item:ranking-weight-burst",
            "half-life" to "settings:item:ranking-half-life",
            "history window" to "settings:item:ranking-window",
            "hysteresis" to "settings:item:ranking-hysteresis",
            "churn" to "settings:item:ranking-churn",
            "freeze start" to "settings:item:ranking-freeze-start",
            "freeze end" to "settings:item:ranking-freeze-end",
            "freeze label" to "settings:item:ranking-freeze-label",
            "reset ranking" to "settings:item:ranking-reset",
        )
        queries.forEach { (query, expectedId) ->
            val hits = SettingsSearch.search(query, indexed).map { it.rowId }
            assertTrue(
                "query '$query' did not find $expectedId in $hits",
                expectedId in hits,
            )
        }
    }

    @Test
    fun parityTableHasNoPendingD2913Entries() {
        val stream = javaClass.getResourceAsStream("/settings-mcp-parity-v1.json")
            ?: error("settings-mcp-parity-v1.json missing")
        val table = JSONObject(stream.bufferedReader().use { it.readText() })
        val keys = table.getJSONObject("keys")
        val pending = keys.keys().asSequence()
            .filter { keys.getJSONObject(it).optString("pending") == "D29-13" }
            .toList()
        assertEquals("pending D29-13 keys must be cleared", emptyList<String>(), pending)
        val rows = table.getJSONObject("rows")
        assertTrue("settings:screen:ranking missing from parity rows", rows.has("settings:screen:ranking"))
        expectedRowIds.forEach { id ->
            assertTrue("$id missing from parity rows", rows.has(id))
        }
    }

    @Test
    fun configKeyCoverageHasNoRankingAllowlistEntries() {
        val stream = javaClass.getResourceAsStream("/config-key-coverage-v1.json")
            ?: error("config-key-coverage-v1.json missing")
        val allowlist = JSONObject(stream.bufferedReader().use { it.readText() })
        rankingConfigKeys.forEach { key ->
            assertFalse("$key must not remain in config-key-coverage-v1.json", allowlist.has(key))
        }
    }

    @Test
    fun codecBoundsEnforcedIdenticallyToFrecencyUpdate() {
        val base = DikcizFrecencyConfiguration()

        // Weights: 0..10 (MAXIMUM_WEIGHT).
        RankingWeightField.entries.forEach { field ->
            assertTrue(
                "${field.name} 0.0",
                DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.weightPatch(field, 0.0)).isSuccess,
            )
            assertTrue(
                "${field.name} 10.0",
                DikcizRankingSettings.validatePatch(
                    base,
                    DikcizRankingSettings.weightPatch(field, DikcizFrecencyConfiguration.MAXIMUM_WEIGHT),
                ).isSuccess,
            )
            assertTrue(
                "${field.name} negative must fail",
                DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.weightPatch(field, -0.01)).isFailure,
            )
            assertTrue(
                "${field.name} above max must fail",
                DikcizRankingSettings.validatePatch(
                    base,
                    DikcizRankingSettings.weightPatch(field, DikcizFrecencyConfiguration.MAXIMUM_WEIGHT + 0.01),
                ).isFailure,
            )
        }

        // Half-life: 0.25..90.0.
        assertTrue(
            DikcizRankingSettings.validatePatch(
                base,
                DikcizRankingSettings.halfLifePatch(DikcizFrecencyConfiguration.MINIMUM_HALF_LIFE_DAYS),
            ).isSuccess,
        )
        assertTrue(
            DikcizRankingSettings.validatePatch(
                base,
                DikcizRankingSettings.halfLifePatch(DikcizFrecencyConfiguration.MAXIMUM_HALF_LIFE_DAYS),
            ).isSuccess,
        )
        assertTrue(
            DikcizRankingSettings.validatePatch(
                base,
                DikcizRankingSettings.halfLifePatch(DikcizFrecencyConfiguration.MINIMUM_HALF_LIFE_DAYS - 0.01),
            ).isFailure,
        )
        assertTrue(
            DikcizRankingSettings.validatePatch(
                base,
                DikcizRankingSettings.halfLifePatch(DikcizFrecencyConfiguration.MAXIMUM_HALF_LIFE_DAYS + 0.01),
            ).isFailure,
        )

        // Window: 1..90.
        assertTrue(
            DikcizRankingSettings.validatePatch(
                base,
                DikcizRankingSettings.windowPatch(DikcizFrecencyConfiguration.MINIMUM_WINDOW_DAYS),
            ).isSuccess,
        )
        assertTrue(
            DikcizRankingSettings.validatePatch(
                base,
                DikcizRankingSettings.windowPatch(DikcizFrecencyConfiguration.MAXIMUM_WINDOW_DAYS),
            ).isSuccess,
        )
        assertTrue(
            DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.windowPatch(0)).isFailure,
        )
        assertTrue(
            DikcizRankingSettings.validatePatch(
                base,
                DikcizRankingSettings.windowPatch(DikcizFrecencyConfiguration.MAXIMUM_WINDOW_DAYS + 1),
            ).isFailure,
        )

        // Hysteresis: null or 0..2.
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.hysteresisPatch(null)).isSuccess)
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.hysteresisPatch(0.0)).isSuccess)
        assertTrue(
            DikcizRankingSettings.validatePatch(
                base,
                DikcizRankingSettings.hysteresisPatch(DikcizFrecencyConfiguration.MAXIMUM_HYSTERESIS_MARGIN),
            ).isSuccess,
        )
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.hysteresisPatch(-0.01)).isFailure)
        assertTrue(
            DikcizRankingSettings.validatePatch(
                base,
                DikcizRankingSettings.hysteresisPatch(DikcizFrecencyConfiguration.MAXIMUM_HYSTERESIS_MARGIN + 0.01),
            ).isFailure,
        )

        // Churn: null or 0..32.
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.churnPatch(null)).isSuccess)
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.churnPatch(0)).isSuccess)
        assertTrue(
            DikcizRankingSettings.validatePatch(
                base,
                DikcizRankingSettings.churnPatch(DikcizFrecencyConfiguration.MAXIMUM_CHURN_BUDGET),
            ).isSuccess,
        )
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.churnPatch(-1)).isFailure)
        assertTrue(
            DikcizRankingSettings.validatePatch(
                base,
                DikcizRankingSettings.churnPatch(DikcizFrecencyConfiguration.MAXIMUM_CHURN_BUDGET + 1),
            ).isFailure,
        )

        // Freeze start/until: both null or start < until.
        val start = 1_767_000_000_000L
        val end = start + 86_400_000L
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.freezeWindowPatch(null, null)).isSuccess)
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.freezeWindowPatch(start, end)).isSuccess)
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.freezeWindowPatch(start, null)).isFailure)
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.freezeWindowPatch(null, end)).isFailure)
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.freezeWindowPatch(start, start)).isFailure)
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.freezeWindowPatch(end, start)).isFailure)

        // Freeze label: null or 1..64 non-blank characters.
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.freezeLabelPatch(null)).isSuccess)
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.freezeLabelPatch("a")).isSuccess)
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.freezeLabelPatch("x".repeat(64))).isSuccess)
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.freezeLabelPatch("   ")).isFailure)
        assertTrue(DikcizRankingSettings.validatePatch(base, DikcizRankingSettings.freezeLabelPatch("x".repeat(65))).isFailure)
    }

    @Test
    fun timestampFormatAndParseRoundTrip() {
        val zone = ZoneOffset.UTC
        val parsed = DikcizRankingSettings.parseTimestamp("2026-12-29 09:30", zone)
        assertNotNull(parsed)
        assertEquals("2026-12-29 09:30", DikcizRankingSettings.formatTimestamp(parsed!!, zone))
        assertEquals(parsed, DikcizRankingSettings.parseTimestamp(parsed.toString(), zone))
        assertNull(DikcizRankingSettings.parseTimestamp("not-a-date", zone))
    }

    @Test
    fun saveValidateRejectAndUndoThroughRankingPageUi() {
        val activity = launchRankingActivity()
        val overlay = checkNotNull(activity.overlayHostOrNull())

        // 1. Preset picker -> Stable.
        checkNotNull(activity.automationViews["settings:item:ranking-preset"]).performClick()
        idle()
        val stableOption = findViews(overlay, TextView::class.java)
            .first { it.text?.toString()?.startsWith("Stable") == true }
        (stableOption.parent as View).performClick()
        idle()
        assertEquals(DikcizFrecencyPreset.Stable, activity.homeConfiguration!!.frecency.preset)
        // Preset-derived hysteresis & churn values reflect Stable (0.3 / 2).
        val hysteresisDesc = activity.automationViews["settings:item:ranking-hysteresis"]!!
            .contentDescription.toString()
        assertTrue("expected Stable preset margin in $hysteresisDesc", hysteresisDesc.contains("0.3"))

        // 2. Weight sheet: invalid out-of-bounds value stays open with error & leaves config unchanged.
        checkNotNull(activity.automationViews["settings:item:ranking-weight-launch"]).performClick()
        idle()
        val weightField = findViews(overlay, UiField::class.java).single()
        weightField.input.setText("11.5")
        clickButton(overlay, activity.getString(R.string.dikciz_settings_save))
        assertTrue("sheet must stay open on out-of-bounds input", overlay.hasModal)
        assertEquals(1.0, activity.homeConfiguration!!.frecency.weights.frequency, 1e-6)
        assertTrue(
            "expected codec bound error",
            findViews(weightField, TextView::class.java)
                .any { it.visibility == View.VISIBLE && it.text.toString().contains("0 to 10") },
        )

        // Valid weight saves and leaves other weights untouched.
        weightField.input.setText("2.75")
        clickButton(overlay, activity.getString(R.string.dikciz_settings_save))
        assertFalse("sheet should dismiss on valid save", overlay.hasModal)
        assertEquals(2.75, activity.homeConfiguration!!.frecency.weights.frequency, 1e-6)
        assertEquals(0.5, activity.homeConfiguration!!.frecency.weights.foreground, 1e-6)
        assertEquals(1.0, activity.homeConfiguration!!.frecency.weights.recency, 1e-6)
        assertEquals(0.5, activity.homeConfiguration!!.frecency.weights.search, 1e-6)

        // 3. Undo restores the previous launch weight (1.0) while keeping Stable preset.
        undoLatestEdit(activity)
        assertEquals(1.0, activity.homeConfiguration!!.frecency.weights.frequency, 1e-6)
        assertEquals(DikcizFrecencyPreset.Stable, activity.homeConfiguration!!.frecency.preset)

        // 4. Half-life, window, hysteresis, churn, freeze start/end/label all save through UI.
        checkNotNull(activity.automationViews["settings:item:ranking-half-life"]).performClick()
        idle()
        findViews(overlay, UiField::class.java).single().input.setText("14.5")
        clickButton(overlay, activity.getString(R.string.dikciz_settings_save))
        assertEquals(14.5, activity.homeConfiguration!!.frecency.halfLifeDays, 1e-6)

        checkNotNull(activity.automationViews["settings:item:ranking-window"]).performClick()
        idle()
        findViews(overlay, UiField::class.java).single().input.setText("60")
        clickButton(overlay, activity.getString(R.string.dikciz_settings_save))
        assertEquals(60, activity.homeConfiguration!!.frecency.windowDays)

        checkNotNull(activity.automationViews["settings:item:ranking-hysteresis"]).performClick()
        idle()
        findViews(overlay, UiField::class.java).single().input.setText("0.45")
        clickButton(overlay, activity.getString(R.string.dikciz_settings_save))
        assertEquals(0.45, activity.homeConfiguration!!.frecency.hysteresisMargin!!, 1e-6)

        checkNotNull(activity.automationViews["settings:item:ranking-churn"]).performClick()
        idle()
        findViews(overlay, UiField::class.java).single().input.setText("9")
        clickButton(overlay, activity.getString(R.string.dikciz_settings_save))
        assertEquals(9, activity.homeConfiguration!!.frecency.churnBudgetPerDay)

        // Freeze window rejects start >= end, then accepts start < end.
        checkNotNull(activity.automationViews["settings:item:ranking-freeze-start"]).performClick()
        idle()
        val freezeFields = findViews(overlay, UiField::class.java)
        assertEquals(2, freezeFields.size)
        freezeFields[0].input.setText("2026-12-30 10:00")
        freezeFields[1].input.setText("2026-12-29 10:00")
        clickButton(overlay, activity.getString(R.string.dikciz_settings_save))
        assertTrue("sheet must stay open when end <= start", overlay.hasModal)
        assertNull(activity.homeConfiguration!!.frecency.freezeStartedAtEpochMilliseconds)

        freezeFields[1].input.setText("2027-01-05 18:00")
        clickButton(overlay, activity.getString(R.string.dikciz_settings_save))
        assertFalse(overlay.hasModal)
        assertNotNull(activity.homeConfiguration!!.frecency.freezeStartedAtEpochMilliseconds)
        assertNotNull(activity.homeConfiguration!!.frecency.freezeUntilEpochMilliseconds)
        assertTrue(
            activity.homeConfiguration!!.frecency.freezeUntilEpochMilliseconds!! >
                activity.homeConfiguration!!.frecency.freezeStartedAtEpochMilliseconds!!,
        )

        // Freeze label.
        checkNotNull(activity.automationViews["settings:item:ranking-freeze-label"]).performClick()
        idle()
        findViews(overlay, UiField::class.java).single().input.setText("Winter trip")
        clickButton(overlay, activity.getString(R.string.dikciz_settings_save))
        assertEquals("Winter trip", activity.homeConfiguration!!.frecency.freezeLabel)

        // Use preset clears explicit hysteresis & churn; Clear freeze clears start & end.
        checkNotNull(activity.automationViews["settings:item:ranking-hysteresis"]).performClick()
        idle()
        clickButton(overlay, activity.getString(R.string.dikciz_settings_ranking_use_preset))
        assertNull(activity.homeConfiguration!!.frecency.hysteresisMargin)

        checkNotNull(activity.automationViews["settings:item:ranking-churn"]).performClick()
        idle()
        clickButton(overlay, activity.getString(R.string.dikciz_settings_ranking_use_preset))
        assertNull(activity.homeConfiguration!!.frecency.churnBudgetPerDay)

        checkNotNull(activity.automationViews["settings:item:ranking-freeze-end"]).performClick()
        idle()
        clickButton(overlay, activity.getString(R.string.dikciz_settings_ranking_freeze_clear))
        assertNull(activity.homeConfiguration!!.frecency.freezeStartedAtEpochMilliseconds)
        assertNull(activity.homeConfiguration!!.frecency.freezeUntilEpochMilliseconds)
    }

    @Test
    fun resetRankingRestoresDefaultsPreservesAppListsAndIsUndoable() {
        val start = 1_767_000_000_000L
        val end = start + 86_400_000L
        val activity = launchRankingActivity { cfg ->
            cfg.copy(
                frecency = cfg.frecency.copy(
                    preset = DikcizFrecencyPreset.Reactive,
                    weights = DikcizFrecencyWeights(
                        frequency = 3.0,
                        foreground = 2.0,
                        recency = 4.0,
                        search = 1.5,
                    ),
                    halfLifeDays = 21.0,
                    windowDays = 45,
                    hysteresisMargin = 0.5,
                    churnBudgetPerDay = 12,
                    freezeStartedAtEpochMilliseconds = start,
                    freezeUntilEpochMilliseconds = end,
                    freezeLabel = "Conference",
                    pins = listOf(UiHomeScenes.component(0)),
                    hidden = listOf("example.invented.hidden"),
                    exclusions = listOf("example.invented.excluded"),
                    graphSearchEnabled = true,
                ),
            )
        }
        val overlay = checkNotNull(activity.overlayHostOrNull())

        checkNotNull(activity.automationViews["settings:item:ranking-reset"]).performClick()
        idle()
        assertTrue("reset confirmation dialog must show", overlay.hasModal)
        clickButton(overlay, activity.getString(R.string.dikciz_settings_ranking_reset_confirm_button))

        val reset = activity.homeConfiguration!!.frecency
        val defaults = DikcizFrecencyConfiguration()
        assertEquals(defaults.preset, reset.preset)
        assertEquals(defaults.weights, reset.weights)
        assertEquals(defaults.halfLifeDays, reset.halfLifeDays, 1e-6)
        assertEquals(defaults.windowDays, reset.windowDays)
        assertNull(reset.hysteresisMargin)
        assertNull(reset.churnBudgetPerDay)
        assertNull(reset.freezeStartedAtEpochMilliseconds)
        assertNull(reset.freezeUntilEpochMilliseconds)
        assertNull(reset.freezeLabel)
        // Non-ranking fields stay untouched.
        assertEquals(listOf(UiHomeScenes.component(0)), reset.pins)
        assertEquals(listOf("example.invented.hidden"), reset.hidden)
        assertEquals(listOf("example.invented.excluded"), reset.exclusions)
        assertTrue(reset.graphSearchEnabled)

        // One undo restores all customized ranking settings.
        undoLatestEdit(activity)
        val undone = activity.homeConfiguration!!.frecency
        assertEquals(DikcizFrecencyPreset.Reactive, undone.preset)
        assertEquals(3.0, undone.weights.frequency, 1e-6)
        assertEquals(21.0, undone.halfLifeDays, 1e-6)
        assertEquals(45, undone.windowDays)
        assertEquals(0.5, undone.hysteresisMargin!!, 1e-6)
        assertEquals(12, undone.churnBudgetPerDay)
        assertEquals(start, undone.freezeStartedAtEpochMilliseconds)
        assertEquals(end, undone.freezeUntilEpochMilliseconds)
        assertEquals("Conference", undone.freezeLabel)
    }

    @Test
    fun rankingScreenPassesUiAuditAcrossFontScalesAndRtl() {
        listOf(1.0f, 1.3f, 2.0f).forEach { scale ->
            applyFontScale(scale)
            val view = UiScenes.settings(
                context = context,
                screen = SettingsScreenId.RANKING,
                mode = if (scale == 1.3f) UiMode.Light else UiMode.Dark,
            )
            attach(view, 412, 915)
            val findings = UiAudit.audit(view)
                .map { it.key() }
                .filterNot { it.startsWith("r7|") && "ScrollView" in it }
            assertEquals("UiAudit findings at fontScale=$scale", "", findings.joinToString("\n"))
            UiHomeScenes.reset()
        }

        // RTL layout check.
        applyFontScale(1.0f)
        val rtlView = UiScenes.settings(
            context = context,
            screen = SettingsScreenId.RANKING,
            mode = UiMode.Light,
        )
        rtlView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        attach(rtlView, 412, 915)
        val rtlFindings = UiAudit.audit(rtlView)
            .map { it.key() }
            .filterNot { it.startsWith("r7|") && "ScrollView" in it }
        assertEquals("UiAudit RTL findings", "", rtlFindings.joinToString("\n"))
        // Every ranking row is present and has a non-empty TalkBack label.
        val rows = findViews(rtlView, UiRow::class.java)
        assertEquals(expectedRowIds.size, rows.size)
        rows.forEach { row ->
            assertFalse(
                "row missing TalkBack contentDescription",
                row.contentDescription.isNullOrBlank(),
            )
        }
    }

    @Test
    fun freezeWindowPreservesUntouchedExactMillisAndSameMinuteBounds() {
        // Both bounds fall in the same minute with non-zero seconds/milliseconds.
        val exactStart = 1_767_000_010_123L
        val exactEnd = 1_767_000_045_678L
        assertTrue(exactStart % 60_000L != 0L)
        assertTrue(exactEnd % 60_000L != 0L)

        val activity = launchRankingActivity { cfg ->
            cfg.copy(
                frecency = cfg.frecency.copy(
                    freezeStartedAtEpochMilliseconds = exactStart,
                    freezeUntilEpochMilliseconds = exactEnd,
                ),
            )
        }
        val overlay = checkNotNull(activity.overlayHostOrNull())

        // 1. No-op Save on same-minute freeze bounds must succeed and preserve both exact timestamps.
        checkNotNull(activity.automationViews["settings:item:ranking-freeze-start"]).performClick()
        idle()
        clickButton(overlay, activity.getString(R.string.dikciz_settings_save))
        assertFalse("Unchanged same-minute freeze bounds must not be rejected", overlay.hasModal)
        assertEquals(exactStart, activity.homeConfiguration!!.frecency.freezeStartedAtEpochMilliseconds)
        assertEquals(exactEnd, activity.homeConfiguration!!.frecency.freezeUntilEpochMilliseconds)

        // 2. Editing only the end timestamp must preserve the untouched start timestamp verbatim.
        checkNotNull(activity.automationViews["settings:item:ranking-freeze-end"]).performClick()
        idle()
        val freezeFields = findViews(overlay, UiField::class.java)
        assertEquals(2, freezeFields.size)
        freezeFields[1].input.setText("2027-01-05 18:00")
        clickButton(overlay, activity.getString(R.string.dikciz_settings_save))
        assertFalse("Valid end edit should dismiss freeze sheet", overlay.hasModal)
        assertEquals(
            "Untouched freeze start must keep exact milliseconds",
            exactStart,
            activity.homeConfiguration!!.frecency.freezeStartedAtEpochMilliseconds,
        )
        assertEquals(
            DikcizRankingSettings.parseTimestamp("2027-01-05 18:00"),
            activity.homeConfiguration!!.frecency.freezeUntilEpochMilliseconds,
        )
    }
}
