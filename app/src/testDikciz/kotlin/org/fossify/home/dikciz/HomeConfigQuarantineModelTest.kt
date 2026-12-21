package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** P1.5-T1 model contracts (spec v2.1 Decision 1, RB6, RNB2, RNB3). */
class HomeConfigQuarantineModelTest {
    private fun widget(
        id: String = "broken",
        sha: String = "a".repeat(64),
        index: Int = 1,
    ) = QuarantinedHomeWidget(
        id = id,
        cell = DikcizGridRectangle(column = 0, row = 0, columnSpan = 2, rowSpan = 2),
        originalManifestIndex = index,
        widgetTypeHint = "html",
        preservedProviderAppWidgetId = null,
        rawRelativePath = "pages/home/widgets/$id.json",
        rawStateRelativeDir = "pages/home/widgets/$id",
        rawContentSha256 = sha,
        errorCode = "widget_parse_failed",
        plainHeadline = "A saved widget could not be loaded",
        technicalDetail = "pages/home/widgets/$id.json is not valid JSON",
    )

    private fun configuration(
        widgets: List<HomeWidget> = listOf(widget()),
    ) = HomeConfiguration(
        version = 4,
        limits = DikcizLimits(
            maxConfigBytes = 1_048_576,
            maxComponentCharacters = 512,
            maxHtmlWidgetDocumentBytes = 196_608,
            maxHtmlWidgetsPerPage = 8,
            maxIdentifierCharacters = 80,
            maxPages = 24,
            maxTextCharacters = 65_536,
            maxTitleCharacters = 120,
            maxWidgetsPerPage = 128,
        ),
        logging = DikcizLoggingConfiguration(
            DikcizLogLevel.Info,
            DikcizLoggingConfiguration.DEFAULT_RETENTION_DAYS,
            DikcizLoggingConfiguration.DEFAULT_MAXIMUM_TOTAL_BYTES,
        ),
        rootNamespaces = JSONObject(),
        launcherNamespaces = JSONObject(),
        homePageID = "home",
        selectedPageID = "home",
        pages = listOf(
            HomePage(
                id = "home",
                title = "Home",
                position = PagePosition(column = 0, row = 0),
                widgets = widgets,
            ),
        ),
    )

    @Test
    fun derivedReportStaysInSyncAcrossCopy() {
        val original = configuration()
        assertEquals(1, original.quarantineReport.count)
        val copied = original.copy(
            pages = original.pages.map { it.copy(widgets = emptyList()) },
        )
        assertTrue(copied.quarantineReport.isEmpty)
        assertEquals("", copied.quarantineDigest())
    }

    @Test
    fun digestFlipsWhenRawContentChangesWithSameErrorCode() {
        val first = configuration(listOf(widget(sha = "a".repeat(64))))
        val healed = configuration(listOf(widget(sha = "b".repeat(64))))
        assertTrue(first.quarantineDigest().isNotEmpty())
        assertTrue(first.quarantineDigest() != healed.quarantineDigest())
    }

    @Test
    fun placeholderDefaultsAreSafe() {
        val placeholder = widget()
        assertEquals("", placeholder.title)
        assertTrue(placeholder.enabled)
        assertEquals(false, placeholder.locked)
        assertEquals("quarantined", placeholder.typeReferenceValue())
        assertEquals(placeholder, placeholder.withCell(
            DikcizGridRectangle(column = 3, row = 3, columnSpan = 1, rowSpan = 1),
        ))
    }

    @Test
    fun technicalDetailIsBoundedAndRedacted() {
        val detail = HomeConfigQuarantine.technicalDetail(
            "/sdcard/Frecency/pages/home/widgets/broken.json " + "x".repeat(900),
        )
        assertTrue(detail.length <= 512)
        assertTrue(!detail.contains("/sdcard/"))
    }

    @Test
    fun manifestMergeIsDeterministicAndTwinSafe() {
        // Healthy delete/add/reorder + out-of-range index clamp.
        assertEquals(
            listOf("a", "broken", "c"),
            HomeConfigQuarantine.mergeManifestIds(
                listOf("a", "c"),
                listOf(Triple("broken", 1, false)),
            ),
        )
        assertEquals(
            listOf("a", "broken"),
            HomeConfigQuarantine.mergeManifestIds(
                listOf("a"),
                listOf(Triple("broken", 99, false)),
            ),
        )
        // Duplicate twin inserts a second entry; non-twin duplicate does not.
        assertEquals(
            listOf("a", "a"),
            HomeConfigQuarantine.mergeManifestIds(
                listOf("a"),
                listOf(Triple("a", 1, true)),
            ),
        )
        assertEquals(
            listOf("a"),
            HomeConfigQuarantine.mergeManifestIds(
                listOf("a"),
                listOf(Triple("a", 1, false)),
            ),
        )
        // Stable (index, id) order regardless of input order.
        assertEquals(
            listOf("b", "a", "z"),
            HomeConfigQuarantine.mergeManifestIds(
                listOf("z"),
                listOf(Triple("b", 0, false), Triple("a", 0, false)),
            ),
        )
    }
}
