package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1.5-T4 phone UI model (spec v2.1 Decision 7, RNB4): banner
 * dismissal keyed to digest, semantic IDs, placeholder title
 * sentinel, drag/combine exclusion and provider-binding
 * retention. Visual/TalkBack checks are deferred to Gate 0.
 */
class HomeConfigQuarantineUiModelTest {
    private fun placeholder(
        id: String = "w1",
        cell: DikcizGridRectangle = DikcizGridRectangle(0, 0, 2, 1),
        providerAppWidgetId: Int? = null,
    ) = QuarantinedHomeWidget(
        id = id,
        cell = cell,
        originalManifestIndex = 0,
        widgetTypeHint = "provider",
        preservedProviderAppWidgetId = providerAppWidgetId,
        rawRelativePath = "pages/home/widgets/$id.json",
        rawStateRelativeDir = null,
        rawContentSha256 = "hash-$id",
        errorCode = "widget_unreadable",
        plainHeadline = "This widget could not be loaded",
        technicalDetail = "detail",
    )

    private fun configuration(
        widgets: List<HomeWidget>,
        unplaced: List<QuarantinedUnplacedWidget> = emptyList(),
    ): HomeConfiguration {
        val page = HomePage(
            id = "home",
            title = "Home",
            position = PagePosition(0, 0),
            widgets = widgets,
            quarantinedUnplacedWidgets = unplaced,
        )
        return HomeConfiguration(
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
            rootNamespaces = org.json.JSONObject(),
            launcherNamespaces = org.json.JSONObject(),
            homePageID = "home",
            selectedPageID = "home",
            pages = listOf(page),
        )
    }

    @Test
    fun bannerDismissalKeyedToDigest() {
        assertFalse(quarantineBannerVisible("", null))
        assertFalse(quarantineBannerVisible("", ""))
        assertTrue(quarantineBannerVisible("digest-a", null))
        assertFalse(quarantineBannerVisible("digest-a", "digest-a"))
        // A changed quarantine set re-shows the banner.
        assertTrue(quarantineBannerVisible("digest-b", "digest-a"))
    }

    @Test
    fun semanticIdsAndTitleSentinel() {
        assertEquals(
            "quarantine:widget:w1:details",
            QuarantineSemanticIds.widgetDetails("w1"),
        )
        assertEquals(
            "quarantine:widget:w1:remove",
            QuarantineSemanticIds.widgetRemove("w1"),
        )
        assertEquals("quarantine:banner", QuarantineSemanticIds.BANNER)
        assertEquals(
            "quarantine:banner:details",
            QuarantineSemanticIds.BANNER_DETAILS,
        )
        assertEquals(
            "quarantine:banner:dismiss",
            QuarantineSemanticIds.BANNER_DISMISS,
        )
        assertEquals(
            "quarantine:page:custom:remove",
            QuarantineSemanticIds.pageRemove("custom"),
        )
        assertEquals(
            "quarantine:unplaced:w1:remove",
            QuarantineSemanticIds.unplacedRemove("w1"),
        )
        assertEquals(
            "quarantine:namespace:chrome:reset",
            QuarantineSemanticIds.namespaceReset("chrome"),
        )
        val widget = placeholder()
        assertEquals("", widget.title)
        assertEquals(
            "Unavailable widget",
            quarantinedWidgetDisplayTitle(widget, "Unavailable widget"),
        )
    }

    @Test
    fun placeholderExcludedFromSwapCombineAndOccupiesCell() {
        val healthy = SuggestionsHomeWidget(
            id = "s1",
            title = "Suggestions",
            enabled = true,
            cell = DikcizGridRectangle(2, 0, 2, 1),
        )
        val broken = placeholder()
        val page = HomePage(
            id = "home",
            title = "Home",
            position = PagePosition(0, 0),
            widgets = listOf(broken, healthy),
        )
        assertFalse(canSwapWidgetCells(broken, healthy))
        assertFalse(canSwapWidgetCells(healthy, broken))
        assertNull(groupedComponents(broken, healthy))
        assertNull(groupedComponents(healthy, broken))
        assertTrue(
            page.occupiedCells().contains(DikcizGridRectangle(0, 0, 2, 1)),
        )
        assertEquals(
            listOf(DikcizGridRectangle(2, 0, 2, 1)),
            page.occupiedCells(excludedWidgetID = "w1"),
        )
    }

    @Test
    fun providerBindingRetainedUntilNonTwinRemoval() {
        val provider = ProviderHomeWidget(
            id = "p1",
            title = "Provider",
            provider = "com.example/.Widget",
            appWidgetID = 7,
            enabled = true,
            cell = DikcizGridRectangle(2, 0, 2, 1),
        )
        val broken = placeholder(providerAppWidgetId = 9)
        val withQuarantine = configuration(listOf(broken, provider))
        assertEquals(
            setOf(7, 9),
            withQuarantine.retainedProviderAppWidgetIDs(),
        )
        val afterRemoval = configuration(listOf(provider))
        assertEquals(
            setOf(7),
            afterRemoval.retainedProviderAppWidgetIDs(),
        )
    }

    @Test
    fun providerTwinBindingSurvivesTwinRemoval() {
        val provider = ProviderHomeWidget(
            id = "p1",
            title = "Provider",
            provider = "com.example/.Widget",
            appWidgetID = 7,
            enabled = true,
            cell = DikcizGridRectangle(2, 0, 2, 1),
        )
        val twin = QuarantinedUnplacedWidget(
            id = "p1",
            originalManifestIndex = 2,
            isDuplicateTwin = true,
            widgetTypeHint = "provider",
            preservedProviderAppWidgetId = 7,
            rawRelativePath = "pages/home/widgets/p1.json",
            rawStateRelativeDir = null,
            rawContentSha256 = "hash",
            errorCode = "duplicate_widget",
            plainHeadline = "Duplicate widget",
            technicalDetail = "detail",
        )
        val withTwin = configuration(listOf(provider), listOf(twin))
        assertEquals(setOf(7), withTwin.retainedProviderAppWidgetIDs())
        val afterRemoval = configuration(listOf(provider))
        assertEquals(setOf(7), afterRemoval.retainedProviderAppWidgetIDs())
    }
}
