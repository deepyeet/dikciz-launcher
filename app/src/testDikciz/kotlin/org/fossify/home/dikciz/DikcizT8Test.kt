package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * T8 data surface: private-state parsing, enrolment second gate,
 * per-widget consent identity, registry verdicts, G1 grant
 * non-widening, file-root validation, metadata search ranking and
 * sensor-trigger hysteresis. Pure-logic only; provider queries,
 * sensor registration and widget rendering need a device.
 */
class DikcizT8Test {
    @Before
    fun installDefaults() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = false
        DikcizDataSurface.resetForTest()
    }

    @After
    fun tearDown() {
        DikcizPolicy.resetForTest()
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizRuntimeState.safeMode = null
        DikcizDataSurface.resetForTest()
    }

    private fun scoped(permissions: Set<String>): DikcizActor =
        DikcizActor.token(
            DikcizRemoteAccess(
                "aaaaaaaaaaaaaaaa", "scoped", permissions,
                createdAt = 0,
            ) { true },
        )

    private fun assertParseFails(block: () -> Unit) {
        try {
            block()
            fail("expected parse failure")
        } catch (exception: IllegalStateException) {
            // Corrupt private state fails closed at load.
        }
    }

    private fun assertCode(code: String, block: () -> Unit) {
        try {
            block()
            fail("expected $code")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(code, exception.code)
        }
    }

    @Test
    fun parseRejectsUnknownKeysDuplicatesAndBadShapes() {
        val good = DikcizDataSurface.toDocument(
            DikcizDataSurface.State(),
        )
        assertParseFails {
            DikcizDataSurface.parse(
                JSONObject(good.toString()).put("surprise", true),
            )
        }
        // Duplicate consent for one address+kind is ambiguous.
        val duplicate = DikcizDataSurface.State(
            widgetConsents = listOf(
                DikcizDataSurface.WidgetConsent(
                    "1H1V-widget0", "agenda", "a".repeat(64),
                ),
                DikcizDataSurface.WidgetConsent(
                    "1H1V-widget0", "agenda", "b".repeat(64),
                ),
            ),
        )
        assertParseFails {
            DikcizDataSurface.parse(
                DikcizDataSurface.toDocument(duplicate),
            )
        }
        // Unknown domain / kind / trigger kind.
        assertParseFails {
            DikcizDataSurface.parse(
                JSONObject(good.toString()).put(
                    "enrolments",
                    JSONObject().put(
                        "location",
                        JSONObject().put("read", true)
                            .put("write", false),
                    ),
                ),
            )
        }
        assertParseFails {
            DikcizDataSurface.parse(
                DikcizDataSurface.toDocument(
                    DikcizDataSurface.State(
                        widgetConsents = listOf(
                            DikcizDataSurface.WidgetConsent(
                                "1H1V-widget0", "sms",
                                "a".repeat(64),
                            ),
                        ),
                    ),
                ),
            )
        }
    }

    // ---- enrolment second gate -----------------------------------

    @Test
    fun enrolmentGateIsSeparateForReadAndWrite() {
        assertCode(DikcizDataSurface.ERROR_NOT_ENROLLED) {
            DikcizDataSurface.requireEnrolled("calendar", write = false)
        }
        DikcizDataSurface.resetForTest(
            DikcizDataSurface.State(
                enrolments = mapOf(
                    "calendar" to
                        DikcizDataSurface.Enrolment(read = true),
                ),
            ),
        )
        DikcizDataSurface.requireEnrolled("calendar", write = false)
        // Read enrolment never implies write enrolment.
        assertCode(DikcizDataSurface.ERROR_NOT_ENROLLED) {
            DikcizDataSurface.requireEnrolled("calendar", write = true)
        }
        assertFalse(DikcizDataSurface.enrolled("contacts", false))
    }

    @Test
    fun consentIsKeyedByAddressAndKind() {
        val state = DikcizDataSurface.State(
            widgetConsents = listOf(
                DikcizDataSurface.WidgetConsent(
                    "1H1V-widget0", "agenda", "a".repeat(64),
                ),
            ),
        )
        assertNotNull(state.consent("1H1V-widget0", "agenda"))
        // A copied/moved widget has a new address: no consent.
        assertNull(state.consent("1H1V-widget1", "agenda"))
        // Consent for one kind never covers another.
        assertNull(state.consent("1H1V-widget0", "contacts"))
    }

    // ---- file roots + search -------------------------------------

    @Test
    fun rootValidationRefusesWholeStorageAndConfigTree() {
        for (root in listOf(
            "/", "/sdcard", "/storage", "/storage/emulated",
            "/storage/emulated/0", "/sdcard/Dikciz",
            "/sdcard/Dikciz/scripts",
            "/storage/emulated/0/Dikciz/config",
            "relative/path", "",
        )) {
            assertNotNull(root, DikcizDataSurface.validateRootPath(root))
        }
        for (root in listOf(
            "/sdcard/Documents", "/storage/emulated/0/Download",
            "/sdcard/DCIM/Camera",
        )) {
            assertNull(root, DikcizDataSurface.validateRootPath(root))
        }
        assertEquals(
            "/sdcard/Documents",
            DikcizDataSurface.normalizePath(
                "/sdcard/./Download/../Documents/",
            ),
        )
    }

    @Test
    fun metadataSearchRanksExactThenPrefixThenPath() {
        fun entry(
            id: String, name: String, relative: String, modified: Long,
        ) = DikcizDataSurface.IndexEntry(
            id, DikcizDataSurface.rootId("/sdcard/docs"),
            name, relative, "/sdcard/$relative",
            10, modified, "pdf",
        )
        val config = DikcizDataSurface.FileIndexConfig(
            enabled = true,
            roots = listOf("/sdcard/docs"),
        )
        DikcizDataSurface.resetForTest(
            DikcizDataSurface.State(fileIndex = config),
        )
        DikcizDataSurface.installIndexForTest(
            DikcizDataSurface.FileIndex(
                configRevision = DikcizDataSurface
                    .fileIndexConfigRevision(config),
                entries = listOf(
                    entry("1", "report.pdf", "docs/report.pdf", 100),
                    entry("2", "report-final.pdf", "docs/report-final.pdf", 300),
                    entry("3", "annual-report.pdf", "docs/annual-report.pdf", 200),
                    entry("4", "notes.txt", "report/notes.txt", 400),
                ),
            ),
        )
        val (results, total) =
            DikcizDataSurface.searchIndex("report.pdf", 10, 0)
        assertEquals(2, total)
        assertEquals("1", results[0].id)
        val (all, allTotal) =
            DikcizDataSurface.searchIndex("report", 10, 0)
        assertEquals(4, allTotal)
        assertEquals(
            listOf("2", "1", "3", "4"), all.map { it.id },
        )
        // Token-AND: every token must match name or path.
        val (none, noneTotal) =
            DikcizDataSurface.searchIndex("report missing", 10, 0)
        assertEquals(0, noneTotal)
        assertTrue(none.isEmpty())
        assertNotNull(DikcizDataSurface.indexEntry("2"))
        assertNull(DikcizDataSurface.indexEntry("nope"))
    }
}
