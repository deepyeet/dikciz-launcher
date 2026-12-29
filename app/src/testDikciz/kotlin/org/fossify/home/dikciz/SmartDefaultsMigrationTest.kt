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
 * D29-8 stamp, resolver, carry and restore rules.
 * Home-card deferrals and the notice layout hold are
 * exercised on the emulator; the pure decisions they
 * rest on are fixed here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmartDefaultsMigrationTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private fun stamp(
        state: DikcizSmartDefaultsStamp.State =
            DikcizSmartDefaultsStamp.State.Applied,
        pending: Boolean = true,
        changes: Map<String, Any?> = mapOf(
            "drawer.openKeyboard" to false,
        ),
    ) = DikcizSmartDefaultsStamp(1, state, pending, changes)

    private fun base(): HomeConfiguration {
        val store = HomeConfigStore(environment())
        return store.loadOrCreate()
    }

    @Test
    fun resolverTable() {
        val decide = DikcizSmartDefaultsMigration::decide
        assertEquals(
            DikcizSmartDefaultsMigration.Decision.ShowNotice,
            decide(stamp(), false),
        )
        assertEquals(
            DikcizSmartDefaultsMigration.Decision.ShowNotice,
            decide(stamp(), true),
        )
        assertEquals(
            DikcizSmartDefaultsMigration.Decision.ShowOffer,
            decide(
                stamp(
                    DikcizSmartDefaultsStamp.State.Offer,
                ),
                false,
            ),
        )
        assertEquals(
            DikcizSmartDefaultsMigration.Decision.Nothing,
            decide(
                stamp(pending = false),
                false,
            ),
        )
        assertEquals(
            DikcizSmartDefaultsMigration.Decision.Nothing,
            decide(
                stamp(
                    DikcizSmartDefaultsStamp.State.Declined,
                    pending = false,
                    changes = emptyMap(),
                ),
                true,
            ),
        )
        assertEquals(
            DikcizSmartDefaultsMigration.Decision.Migrate,
            decide(null, false),
        )
        assertEquals(
            DikcizSmartDefaultsMigration.Decision.WriteOffer,
            decide(null, true),
        )
    }

    @Test
    fun stampRoundTripsAndMalformedCountsAsAbsent() {
        val config = DikcizSmartDefaultsMigration.withStamp(
            base(), stamp(),
        )
        assertEquals(
            stamp(),
            DikcizSmartDefaultsMigration.stampOf(config),
        )
        assertFalse(
            DikcizSmartDefaultsMigration.stampMalformed(config),
        )
        val malformed = config.copy(
            launcherNamespaces = JSONObject(
                """{"smartDefaults":{"version":1,""" +
                    """"state":"bogus","notice":"pending",""" +
                    """"changes":{}}}""",
            ),
        )
        assertNull(
            DikcizSmartDefaultsMigration.stampOf(malformed),
        )
        assertTrue(
            DikcizSmartDefaultsMigration.stampMalformed(
                malformed,
            ),
        )
        // Malformed = absent with mirror set: offer, no change.
        assertEquals(
            DikcizSmartDefaultsMigration.Decision.WriteOffer,
            DikcizSmartDefaultsMigration.decide(
                null,
                true,
            ),
        )
    }

    @Test
    fun carryStampIgnoresForgedAndMissing() {
        val before = DikcizSmartDefaultsMigration.withStamp(
            base(), stamp(),
        )
        val forged = DikcizSmartDefaultsMigration.withStamp(
            base(),
            stamp(
                DikcizSmartDefaultsStamp.State.Declined,
                pending = false,
                changes = emptyMap(),
            ),
        )
        assertEquals(
            stamp(),
            DikcizSmartDefaultsMigration.stampOf(
                DikcizSmartDefaultsMigration.carryStamp(
                    before, forged,
                ),
            ),
        )
        val missing = base().copy(
            launcherNamespaces = JSONObject(),
        )
        assertEquals(
            stamp(),
            DikcizSmartDefaultsMigration.stampOf(
                DikcizSmartDefaultsMigration.carryStamp(
                    before, missing,
                ),
            ),
        )
        // No stamp before: an incoming one is dropped.
        assertNull(
            DikcizSmartDefaultsMigration.stampOf(
                DikcizSmartDefaultsMigration.carryStamp(
                    missing, forged,
                ),
            ),
        )
    }

    @Test
    fun futureOrUnknownStampIsMalformedNotTrusted() {
        fun withRaw(raw: String) = base().copy(
            launcherNamespaces = JSONObject(
                "{\"smartDefaults\":$raw}",
            ),
        )
        val future = withRaw(
            "{\"version\":2,\"state\":\"applied\"," +
                "\"notice\":\"done\",\"changes\":{}}",
        )
        assertNull(
            DikcizSmartDefaultsMigration.stampOf(future),
        )
        assertTrue(
            DikcizSmartDefaultsMigration.stampMalformed(future),
        )
        val unknownId = withRaw(
            "{\"version\":1,\"state\":\"applied\"," +
                "\"notice\":\"pending\",\"changes\":" +
                "{\"root.enabled\":false}}",
        )
        assertNull(
            DikcizSmartDefaultsMigration.stampOf(unknownId),
        )
        // Carry preserves a malformed current stamp raw,
        // so a whole-document write cannot turn the
        // resolver's offer into an automatic migration.
        val forged = DikcizSmartDefaultsMigration.withStamp(
            base(), stamp(pending = false),
        )
        val carried = DikcizSmartDefaultsMigration.carryStamp(
            future, forged,
        )
        assertTrue(
            DikcizSmartDefaultsMigration.stampMalformed(
                carried,
            ),
        )
        // No readable current config: incoming stamp is
        // stripped, never adopted.
        assertNull(
            DikcizSmartDefaultsMigration.stampOf(
                DikcizSmartDefaultsMigration.withoutStamp(
                    forged,
                ),
            ),
        )
    }

    @Test
    fun recordingHeldUntilNoticeShown() {
        val held = DikcizSmartDefaultsMigration::recordingHeld
        assertTrue(held(stamp(), false))
        assertFalse(held(stamp(), true))
        assertFalse(
            held(
                stamp(pending = false),
                false,
            ),
        )
        assertFalse(
            held(
                stamp(DikcizSmartDefaultsStamp.State.Offer),
                false,
            ),
        )
        assertFalse(held(null, false))
    }

    @Test
    fun restoreKeepsStampedStateAndOffersUnstamped() {
        val stamped = DikcizSmartDefaultsMigration.withStamp(
            base(), stamp(),
        )
        val restoredStamp =
            DikcizSmartDefaultsMigration.stampOf(
                DikcizSmartDefaultsMigration.restored(stamped),
            )
        assertEquals(
            DikcizSmartDefaultsStamp.State.Applied,
            restoredStamp?.state,
        )
        assertFalse(restoredStamp!!.noticePending)
        assertTrue(restoredStamp.changes.isEmpty())

        val unstamped = base().copy(
            launcherNamespaces = JSONObject(),
        )
        val offered = DikcizSmartDefaultsMigration.restored(
            unstamped,
        )
        val offerStamp =
            DikcizSmartDefaultsMigration.stampOf(offered)
        assertEquals(
            DikcizSmartDefaultsStamp.State.Offer,
            offerStamp?.state,
        )
        assertTrue(offerStamp!!.noticePending)
        // Offer changes nothing else.
        assertEquals(
            unstamped.frecency, offered.frecency,
        )
        assertEquals(unstamped.drawer, offered.drawer)
    }

    @Test
    fun sharePresetOmitsStampAndMergeCarriesLive() {
        val document = JSONObject(
            """{"version":1,"launcher":{""" +
                """"smartDefaults":{"version":1,""" +
                """"state":"applied","notice":"done",""" +
                """"changes":{}},"home":{}}}""",
        )
        val shared = DikcizBackupV3.shareConfiguration(document)
        assertFalse(
            shared.getJSONObject("launcher")
                .has("smartDefaults"),
        )
        val merged = DikcizBackupV3.mergeLiveLearning(
            document, shared,
        )
        assertTrue(
            merged.getJSONObject("launcher")
                .has("smartDefaults"),
        )
    }

    @Test
    fun touchesHardPrivilegeIgnoresStamp() {
        val from = JSONObject(
            """{"version":1,"launcher":{""" +
                """"smartDefaults":{"version":1,""" +
                """"state":"applied","notice":"pending",""" +
                """"changes":{}},"frecency":{}}}""",
        )
        val to = JSONObject(
            """{"version":1,"launcher":{""" +
                """"frecency":{}}}""",
        )
        assertFalse(
            DikcizConfigDiff.touchesHardPrivilege(from, to),
        )
        val scripted = JSONObject(
            """{"version":1,"scripts":{"x":1},""" +
                """"launcher":{"frecency":{}}}""",
        )
        assertTrue(
            DikcizConfigDiff.touchesHardPrivilege(from, scripted),
        )
    }

    @Test
    fun stampSurvivesStoreSaveAndReplace() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        val fresh = store.loadOrCreate()
        // Fresh starter: applied, notice done.
        val freshStamp =
            DikcizSmartDefaultsMigration.stampOf(fresh)
        assertEquals(
            DikcizSmartDefaultsStamp.State.Applied,
            freshStamp?.state,
        )
        assertFalse(freshStamp!!.noticePending)
        assertTrue(fresh.drawer.openKeyboard)
        assertTrue(fresh.frecency.graphSearchEnabled)

        // configReplace with a forged stamp: current wins.
        val document = store.configurationDocument(fresh)
        document.getJSONObject("launcher").put(
            "smartDefaults",
            JSONObject(
                """{"version":1,"state":"declined",""" +
                    """"notice":"done","changes":{}}""",
            ),
        )
        val replaced = store.replaceConfigurationDocument(
            document,
            DikcizUndoContext.system(
                "testReplace", skipJournalReason = "test",
            ),
        )
        assertEquals(
            freshStamp,
            DikcizSmartDefaultsMigration.stampOf(replaced),
        )

        // Turning a feature off afterwards sticks.
        val off = replaced.copy(
            drawer = replaced.drawer.copy(
                openKeyboard = false,
            ),
        )
        store.save(
            off,
            DikcizUndoContext.system(
                "testSave", skipJournalReason = "test",
            ),
        )
        val reloaded = HomeConfigStore(environment)
            .loadOrCreate(ConfigParseMode.STRICT)
        assertFalse(reloaded.drawer.openKeyboard)
        assertEquals(
            freshStamp,
            DikcizSmartDefaultsMigration.stampOf(reloaded),
        )
    }

    @Test
    fun migratedDocumentKeepsStampAndDynamicRanking() {
        val environment = environment()
        val store = HomeConfigStore(environment)
        val old = store.loadOrCreate().copy(
            launcherNamespaces = JSONObject(),
            drawer = org.fossify.home.dikciz.drawer
                .DikcizDrawerConfiguration(),
            frecency = DikcizFrecencyConfiguration(
                catalogAliasesEnabled = false,
            ),
        )
        val result = DikcizSmartDefaults.apply(
            old, DikcizSmartDefaults.Audience.Existing,
        )
        val migrated = DikcizSmartDefaultsMigration.withStamp(
            result.configuration,
            DikcizSmartDefaultsMigration.appliedStamp(
                result.changes,
            ),
        )
        store.save(
            migrated,
            DikcizUndoContext.system(
                "testMigrate", skipJournalReason = "test",
            ),
        )
        val document = store.configurationDocument(migrated)
        val launcher = document.getJSONObject("launcher")
        assertTrue(launcher.has("smartDefaults"))
        assertTrue(
            launcher.getJSONObject("frecency")
                .getBoolean("graphSearchEnabled"),
        )
        val reloaded = HomeConfigStore(environment)
            .loadOrCreate(ConfigParseMode.STRICT)
        assertTrue(reloaded.quarantinedNamespaces.isEmpty())
        assertEquals(
            DikcizSmartDefaultsMigration.stampOf(migrated),
            DikcizSmartDefaultsMigration.stampOf(reloaded),
        )
        val frequent = reloaded.pages.flatMap { it.widgets }
            .filterIsInstance<SuggestionsHomeWidget>()
            .first()
        assertEquals(
            DikcizSuggestionsRanking.Dynamic, frequent.ranking,
        )
    }


    @Test
    fun turnOnAllUndoRestoresExactPriorStamp() {
        // D30-6: Offer, Declined, no stamp and a pending
        // Applied notice all come back exactly; the applied
        // fields revert to their previous values.
        val priors = listOf(
            stamp(
                DikcizSmartDefaultsStamp.State.Offer,
                pending = true,
                changes = emptyMap(),
            ),
            stamp(
                DikcizSmartDefaultsStamp.State.Declined,
                pending = false,
                changes = emptyMap(),
            ),
            null,
            stamp(pending = true),
        )
        for (prior in priors) {
            val start = base().copy(
                drawer = base().drawer.copy(openKeyboard = false),
                launcherNamespaces = JSONObject(),
            )
            val withPrior = if (prior == null) {
                start
            } else {
                DikcizSmartDefaultsMigration.withStamp(start, prior)
            }
            val result = DikcizSmartDefaults.apply(
                withPrior, DikcizSmartDefaults.Audience.TurnOnAll,
            )
            assertTrue(result.configuration.drawer.openKeyboard)
            // Mirror confirmTurnOnAllSmartFeatures: a pending
            // Applied notice stamp is kept, anything else is
            // replaced by Applied/done.
            val appliedStamp = if (prior != null &&
                prior.noticePending &&
                prior.state ==
                DikcizSmartDefaultsStamp.State.Applied
            ) {
                prior
            } else {
                stamp(pending = false, changes = emptyMap())
            }
            val confirmed = DikcizSmartDefaultsMigration.withStamp(
                result.configuration, appliedStamp,
            )
            val undone = DikcizSmartDefaultsMigration.undoTurnOnAll(
                confirmed, appliedStamp, prior, result.changes,
            )
            assertTrue("undo refused for prior $prior", undone != null)
            assertEquals(
                prior,
                DikcizSmartDefaultsMigration.stampOf(undone!!),
            )
            assertFalse(undone.drawer.openKeyboard)
            if (prior == null) {
                assertFalse(
                    undone.launcherNamespaces.has("smartDefaults"),
                )
            }
        }
    }

    @Test
    fun turnOnAllUndoRefusesWhenStampChangedSinceApply() {
        val start = base().copy(
            drawer = base().drawer.copy(openKeyboard = false),
            launcherNamespaces = JSONObject(),
        )
        val offer = stamp(
            DikcizSmartDefaultsStamp.State.Offer,
            pending = true,
            changes = emptyMap(),
        )
        val result = DikcizSmartDefaults.apply(
            DikcizSmartDefaultsMigration.withStamp(start, offer),
            DikcizSmartDefaults.Audience.TurnOnAll,
        )
        val appliedStamp = stamp(pending = false, changes = emptyMap())
        val confirmed = DikcizSmartDefaultsMigration.withStamp(
            result.configuration, appliedStamp,
        )
        // Something else moved the stamp on after the
        // confirmation: this Undo no longer owns the state.
        val moved = DikcizSmartDefaultsMigration.withStamp(
            confirmed,
            stamp(
                DikcizSmartDefaultsStamp.State.Declined,
                pending = false,
                changes = emptyMap(),
            ),
        )
        assertNull(
            DikcizSmartDefaultsMigration.undoTurnOnAll(
                moved, appliedStamp, offer, result.changes,
            ),
        )
    }

    @Test
    fun turnOnAllUndoKeepsOwnerEditsAfterApply() {
        val start = base().copy(
            drawer = base().drawer.copy(openKeyboard = false),
            launcherNamespaces = JSONObject(),
        )
        val result = DikcizSmartDefaults.apply(
            start, DikcizSmartDefaults.Audience.TurnOnAll,
        )
        val appliedStamp = stamp(pending = false, changes = emptyMap())
        val confirmed = DikcizSmartDefaultsMigration.withStamp(
            result.configuration, appliedStamp,
        )
        // Owner edits after confirming: an unrelated field,
        // and one applied field changed back by hand. Undo
        // must keep both and still revert the rest.
        val edited = confirmed.copy(
            frecency = confirmed.frecency.copy(
                halfLifeDays = 42.0,
                graphSearchEnabled = false,
            ),
        )
        val undone = DikcizSmartDefaultsMigration.undoTurnOnAll(
            edited, appliedStamp, null, result.changes,
        )!!
        assertEquals(42.0, undone.frecency.halfLifeDays, 0.0)
        assertFalse(undone.frecency.graphSearchEnabled)
        assertFalse(undone.drawer.openKeyboard)
    }

    @Test
    fun journalRollbackAcrossMigrationKeepsStamp() {
        // Path C (D30-6): a whole-document rollback to the
        // pre-edit document (what frecency_undo_apply saves
        // through replaceConfigurationDocument) keeps the
        // current stamp, so the migration never re-runs.
        val environment = environment()
        val store = HomeConfigStore(environment)
        val migrated = DikcizSmartDefaultsMigration.withStamp(
            store.loadOrCreate().copy(
                drawer = store.loadOrCreate().drawer.copy(
                    openKeyboard = true,
                ),
            ),
            stamp(pending = false, changes = emptyMap()),
        )
        store.save(
            migrated,
            DikcizUndoContext.system(
                "testMigrate", skipJournalReason = "test",
            ),
        )
        val preEdit = store.configurationDocument(migrated)
        val edited = migrated.copy(
            drawer = migrated.drawer.copy(openKeyboard = false),
        )
        store.save(
            edited,
            DikcizUndoContext.system(
                "testEdit", skipJournalReason = "test",
            ),
        )
        val rolledBack = store.replaceConfigurationDocument(
            preEdit,
            DikcizUndoContext.system(
                "testUndo", skipJournalReason = "test",
            ),
        )
        assertTrue(rolledBack.drawer.openKeyboard)
        assertEquals(
            stamp(pending = false, changes = emptyMap()),
            DikcizSmartDefaultsMigration.stampOf(rolledBack),
        )
        assertEquals(
            DikcizSmartDefaultsMigration.Decision.Nothing,
            DikcizSmartDefaultsMigration.decide(
                DikcizSmartDefaultsMigration.stampOf(rolledBack),
                false,
            ),
        )
    }

    private fun environment(): HomeStorageEnvironment {
        val assets = listOf(
            File("src/dikciz/assets"),
            File("app/src/dikciz/assets"),
        ).first { it.isDirectory }
        return HomeStorageEnvironment(
            sharedStorageRoot = temporary.newFolder(),
            appPrivateFilesDir = temporary.newFolder(),
            hasSharedStorageAccess = { true },
            openAsset = { name ->
                File(assets, name).inputStream()
            },
        )
    }
}
