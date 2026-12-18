package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 0.57.0 tranche C: app archive + unused detection, Muse
 * deep-link template/status, pinned-shortcut tile codec shape,
 * and the Lutron explicit-component availability decision.
 */
class DikcizTrancheCTest {
    private val day = DikcizFrecencyScoring.DAY_MILLISECONDS
    private val now = 500L * day

    // ---- archive state -------------------------------------------

    @Test
    fun archivedJoinsHiddenGateButStaysDistinct() {
        val configuration = DikcizFrecencyConfiguration(
            hidden = listOf("com.hidden"),
            archived = listOf(
                DikcizArchivedApp("com.archived", now),
            ),
        )
        assertEquals(
            setOf("com.hidden", "com.archived"),
            configuration.hiddenPackages,
        )
        assertEquals(
            setOf("com.hidden"),
            configuration.explicitHiddenPackages,
        )
        assertEquals(
            setOf("com.archived"),
            configuration.archivedPackages,
        )
    }

    @Test
    fun archiveTransitionIsIdempotentAndDropsPins() {
        val base = DikcizFrecencyConfiguration(
            pins = listOf("com.a/.Main", "com.b/.Main"),
            tempPins = listOf(
                DikcizTempPin("com.a/.Main", now + day, "project"),
            ),
        )
        val archived = DikcizAppArchive.archive(
            base, "com.a", now,
        )
        assertEquals(listOf("com.b/.Main"), archived.pins)
        assertTrue(archived.tempPins.isEmpty())
        assertEquals(1, archived.archived.size)
        val again = DikcizAppArchive.archive(
            archived, "com.a", now + day,
            androidArchiveRequested = true,
        )
        assertEquals(1, again.archived.size)
        // First timestamp kept; Android request flag accumulates.
        assertEquals(now, again.archived[0].archivedAtEpochMilliseconds)
        assertTrue(again.archived[0].androidArchiveRequested)
        val restored = DikcizAppArchive.unarchive(again, "com.a")
        assertTrue(restored.archived.isEmpty())
        // Unarchive of a non-archived app is a no-op.
        assertEquals(
            restored,
            DikcizAppArchive.unarchive(restored, "com.a"),
        )
    }

    @Test
    fun archiveRefusesProtectedAndUninstalled() {
        val protected = DikcizAppArchive.protectedPackages(
            "eu.psyb0t.dikciz.launcher",
            setOf("com.dialer"),
        )
        assertTrue(DikcizBridges.MUSE_PACKAGE in protected)
        assertTrue(
            DikcizAppArchive.archiveRefusal(
                DikcizBridges.MUSE_PACKAGE, protected, true,
            )!!.startsWith("protected_package"),
        )
        assertTrue(
            DikcizAppArchive.archiveRefusal(
                "com.dialer", protected, true,
            )!!.startsWith("protected_package"),
        )
        assertTrue(
            DikcizAppArchive.archiveRefusal(
                "com.gone", protected, false,
            )!!.startsWith("package_not_installed"),
        )
        assertNull(
            DikcizAppArchive.archiveRefusal(
                "com.fine", protected, true,
            ),
        )
    }

    @Test
    fun archivedCodecRoundTripsAndOmitsWhenEmpty() {
        val defaults = DikcizFrecencyConfiguration()
        val defaultsJson = with(DikcizFrecencyCodec) {
            defaults.toJson()
        }
        assertFalse(defaultsJson.has("archived"))
        val configured = defaults.copy(
            archived = listOf(
                DikcizArchivedApp("com.a", now, true),
                DikcizArchivedApp("com.b", now - day),
            ),
        )
        val json = with(DikcizFrecencyCodec) { configured.toJson() }
        val parsed = DikcizFrecencyCodec.parse(json, "test")
        assertEquals(configured.archived, parsed.archived)
        val patched = DikcizFrecencyCodec.applyPatch(
            configured,
            JSONObject().put("archived", JSONArray()),
            "test",
        )
        assertTrue(patched.archived.isEmpty())
        // Duplicate packages and bad timestamps reject.
        try {
            DikcizFrecencyCodec.parse(
                JSONObject().put(
                    "archived",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("packageName", "com.a")
                                .put(
                                    "archivedAtEpochMilliseconds",
                                    now,
                                ),
                        )
                        .put(
                            JSONObject()
                                .put("packageName", "com.a")
                                .put(
                                    "archivedAtEpochMilliseconds",
                                    now,
                                ),
                        ),
                ),
                "test",
            )
            fail("duplicate archived package must reject")
        } catch (expected: HomeConfigException) {
            // expected
        }
    }

    @Test
    fun breakdownFlagsArchived() {
        val configuration = DikcizFrecencyConfiguration(
            archived = listOf(DikcizArchivedApp("com.a", now)),
        )
        val breakdown = DikcizFrecencyScoring.breakdown(
            "A", "com.a", "com.a/.Main", null, configuration, now,
        )
        assertTrue(breakdown.archived)
        assertTrue(breakdown.hidden)
        assertTrue(
            breakdown.whyLabels(now)
                .contains("Archived in Frecency"),
        )
        val json = breakdown.toJson(rank = 1)
        assertTrue(
            json.getJSONObject("components").getBoolean("archived"),
        )
    }

    // ---- unused detection -----------------------------------------

    private fun input(
        packageName: String,
        installedDaysAgo: Long,
        usedDaysAgo: Long?,
        launches: Int = 0,
        system: Boolean = false,
    ) = DikcizAppArchive.UnusedCandidateInput(
        packageName = packageName,
        label = packageName,
        installedAtMilliseconds = now - installedDaysAgo * day,
        lastUsedMilliseconds =
            usedDaysAgo?.let { now - it * day } ?: 0L,
        launchesInWindow = launches,
        systemApp = system,
    )

    @Test
    fun unusedCandidatesRespectGraceExclusionsAndThreshold() {
        val candidates = DikcizAppArchive.unusedCandidates(
            inputs = listOf(
                input("com.old", 200, 90),
                input("com.never", 120, null),
                input("com.recent", 200, 10),
                input("com.new", 5, null),
                input("com.pinned", 200, 90),
                input("com.system", 200, 90, system = true),
                input("com.borderline", 200, 60),
            ),
            excluded = setOf("com.pinned"),
            unusedDays = 60,
            usageAvailable = true,
            nowMilliseconds = now,
        )
        assertEquals(
            listOf("com.never", "com.old", "com.borderline"),
            candidates.map { it.packageName },
        )
        assertTrue(
            candidates[0].reasons
                .contains("never_used_in_lookback"),
        )
        assertEquals(90L, candidates[1].daysSinceUsed)
    }

    @Test
    fun unusedWithoutUsageAccessIsInstallAgeOnly() {
        val candidates = DikcizAppArchive.unusedCandidates(
            inputs = listOf(
                input("com.old", 200, 1),
                input("com.young", 30, null),
            ),
            excluded = emptySet(),
            unusedDays = 60,
            usageAvailable = false,
            nowMilliseconds = now,
        )
        assertEquals(
            listOf("com.old"),
            candidates.map { it.packageName },
        )
        assertNull(candidates[0].daysSinceUsed)
        assertTrue(
            candidates[0].reasons
                .contains("install_age_only_no_usage_access"),
        )
    }

    @Test
    fun appArchiveValidateShapes() {
        DikcizAppArchive.validate(
            JSONObject().put("action", "unused")
                .put("unusedDays", 90),
        )
        DikcizAppArchive.validate(
            JSONObject().put("action", "archive")
                .put("packageName", "com.a")
                .put("requestAndroidArchive", true),
        )
        for (bad in listOf(
            JSONObject().put("action", "archive"),
            JSONObject().put("action", "list")
                .put("packageName", "com.a"),
            JSONObject().put("action", "unarchive")
                .put("packageName", "com.a")
                .put("requestAndroidArchive", true),
            JSONObject().put("action", "archive")
                .put("packageName", "com.a")
                .put("unusedDays", 30),
        )) {
            try {
                DikcizAppArchive.validate(bad)
                fail("invalid appArchive request must reject: $bad")
            } catch (expected: DikcizAutomationRequestException) {
                // expected
            }
        }
    }

    // ---- Muse deep link -------------------------------------------

    @Test
    fun deepLinkTemplateValidation() {
        assertNull(
            DikcizMuseIntegration.templateError(
                "https://example.com/chat/{chatId}",
            ),
        )
        assertNull(
            DikcizMuseIntegration.templateError(
                "muse://chat/{chatId}?q={text}",
            ),
        )
        for (bad in listOf(
            "https://example.com/chat/",
            "http://example.com/chat/{chatId}",
            "file:///chat/{chatId}",
            "intent://chat/{chatId}",
            "https://user@example.com/chat/{chatId}",
            "https://example.com/chat/{other}",
            "not a uri {chatId}",
            "",
        )) {
            assertTrue(
                "template must reject: $bad",
                DikcizMuseIntegration.templateError(bad) != null,
            )
        }
    }

    @Test
    fun deepLinkExpansionEncodesValues() {
        assertEquals(
            "https://example.com/chat/a%2Fb%3Fc%23d",
            DikcizMuseIntegration.expand(
                "https://example.com/chat/{chatId}",
                "a/b?c#d", null,
            ),
        )
        assertEquals(
            "muse://ask?q=hello%20world%26more",
            DikcizMuseIntegration.expand(
                "muse://ask?q={text}", null, "hello world&more",
            ),
        )
        assertNull(
            DikcizMuseIntegration.expand(
                "muse://chat/{chatId}", null, "text",
            ),
        )
        assertTrue(
            DikcizMuseIntegration.chatIdError("a b") != null,
        )
        assertNull(DikcizMuseIntegration.chatIdError("chat-123"))
    }

    @Test
    fun museStatusStatePrecedence() {
        fun status(
            installed: Boolean = true,
            bridge: Boolean = true,
            notifications: Int? = 0,
            approvals: Int = 0,
        ) = DikcizMuseIntegration.Status(
            bridgeEnabled = bridge,
            installed = installed,
            launchable = installed,
            deepLinkConfigured = false,
            museNotificationsPending = notifications,
            approvalsPending = approvals,
        ).state
        assertEquals("ready", status())
        assertEquals("attention", status(notifications = 2))
        assertEquals("attention", status(approvals = 1))
        // Unknown notifications are not zero, but also not
        // attention by themselves.
        assertEquals("ready", status(notifications = null))
        assertEquals(
            "bridge_disabled",
            status(bridge = false, notifications = 5),
        )
        assertEquals(
            "not_installed",
            status(installed = false, bridge = false),
        )
    }

    // ---- Lutron availability decision ------------------------------

    @Test
    fun explicitComponentAvailabilityIgnoresDefaultCategory() {
        // Lutron shape: exists, enabled, exported, MAIN/LAUNCHER
        // without CATEGORY_DEFAULT. The decision has no category
        // input at all, so it cannot regress to resolveActivity
        // semantics.
        assertTrue(
            DikcizActivityAvailability.decide(
                exists = true,
                activityEnabled = true,
                applicationEnabled = true,
                exported = true,
                samePackage = false,
            ),
        )
        assertFalse(
            DikcizActivityAvailability.decide(
                exists = false,
                activityEnabled = true,
                applicationEnabled = true,
                exported = true,
                samePackage = false,
            ),
        )
        assertFalse(
            DikcizActivityAvailability.decide(
                exists = true,
                activityEnabled = false,
                applicationEnabled = true,
                exported = true,
                samePackage = false,
            ),
        )
        assertFalse(
            DikcizActivityAvailability.decide(
                exists = true,
                activityEnabled = true,
                applicationEnabled = false,
                exported = true,
                samePackage = false,
            ),
        )
        // Non-exported other-app activity cannot be launched.
        assertFalse(
            DikcizActivityAvailability.decide(
                exists = true,
                activityEnabled = true,
                applicationEnabled = true,
                exported = false,
                samePackage = false,
            ),
        )
        // Own non-exported activity can.
        assertTrue(
            DikcizActivityAvailability.decide(
                exists = true,
                activityEnabled = true,
                applicationEnabled = true,
                exported = false,
                samePackage = true,
            ),
        )
    }

    // ---- registry / projection wiring ------------------------------

    @Test
    fun trancheCRegistryCellsExist() {
        val cells = DikcizCommandRegistry.CELLS
            .map { it.id }.toSet()
        for (id in listOf(
            "appArchive[action=list]",
            "appArchive[action=unused]",
            "appArchive[action=archive]",
            "appArchive[action=unarchive]",
            "museOpen[action=deepLink]",
            "museOpen[action=dictate]",
            "museOpen[action=askNotification]",
            "dataProjection[kind=muse]",
        )) {
            assertTrue("missing registry cell $id", id in cells)
        }
        assertTrue(
            "muse" in DikcizDataSurface.PROJECTION_KINDS,
        )
        assertTrue(
            DikcizAppArchive.TYPE in
                DikcizNativeCommands.DEFINITIONS,
        )
        assertEquals(
            "frecency_app_archive",
            DikcizNativeCommands.DEFINITIONS
                .getValue(DikcizAppArchive.TYPE).tool,
        )
        // Muse projection is widget-allowed only through the
        // per-widget consent gate in the handler.
        val museCell = DikcizCommandRegistry.CELLS.first {
            it.id == "dataProjection[kind=muse]"
        }
        assertTrue(museCell.widgetAllowed)
        assertEquals(
            "commandDataRead.projectionMuse", museCell.scriptGrant,
        )
        // Archive mutations are never widget-allowed.
        for (action in listOf("archive", "unarchive", "list")) {
            val cell = DikcizCommandRegistry.CELLS.first {
                it.id == "appArchive[action=$action]"
            }
            assertFalse(cell.widgetAllowed)
        }
    }
}
