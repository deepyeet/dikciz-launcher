package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Navy-flash fix: a recreated home instance seeds from the
 * process cache, HTML widgets reveal only at final size, visual
 * configuration changes re-render in place, and the home-return
 * stop record survives the instance that stopped.
 */
class DikcizHomeProcessCacheTest {
    private fun configuration(selectedPageID: String = "home") =
        HomeConfiguration(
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
            pages = listOf(
                HomePage("home", "home", PagePosition(0, 0), emptyList()),
            ),
            homePageID = "home",
            selectedPageID = selectedPageID,
        )

    @Test
    fun seedReturnsLastAppliedConfigurationExceptInSafeMode() {
        val cache = DikcizHomeProcessCache()
        assertNull(cache.seedConfiguration(safeMode = false))
        val applied = configuration()
        cache.storeConfiguration(applied)
        assertSame(applied, cache.seedConfiguration(safeMode = false))
        // Safe mode renders the bundled page only; the normal
        // configuration must never seed into it.
        assertNull(cache.seedConfiguration(safeMode = true))
    }

    @Test
    fun fingerprintsBelongToTheirConfigurationInstance() {
        val cache = DikcizHomeProcessCache()
        val first = configuration()
        val fingerprints = mapOf("/config" to "config.json:10:20")
        cache.storeConfiguration(first)
        cache.storeFingerprints(first, fingerprints)
        assertEquals(fingerprints, cache.seedFingerprints(first))

        // A newer applied configuration drops the old fingerprints
        // so the validating reload cannot skip a real change.
        val second = configuration()
        cache.storeConfiguration(second)
        assertNull(cache.seedFingerprints(second))
        // A late scan for the superseded instance is ignored.
        cache.storeFingerprints(first, fingerprints)
        assertNull(cache.seedFingerprints(second))
        cache.storeFingerprints(second, fingerprints)
        assertEquals(fingerprints, cache.seedFingerprints(second))

        // Observed external change: seed stays, fingerprints go.
        cache.invalidateFingerprints()
        assertSame(second, cache.seedConfiguration(safeMode = false))
        assertNull(cache.seedFingerprints(second))
    }

    @Test
    fun invalidationDropsSeedWhole() {
        val cache = DikcizHomeProcessCache()
        val applied = configuration()
        cache.storeConfiguration(applied)
        cache.storeFingerprints(applied, mapOf("/config" to "x"))
        cache.invalidateConfiguration()
        assertNull(cache.seedConfiguration(safeMode = false))
        assertNull(cache.seedFingerprints(applied))
    }

    @Test
    fun stopRecordSurvivesRecreateAndConsumesOnce() {
        val cache = DikcizHomeProcessCache()
        assertNull(cache.consumeStopRecord())
        cache.recordStopped(1_000L)
        cache.recordTrim(20)
        cache.recordTrim(40)
        cache.recordTrim(10)
        val record = cache.consumeStopRecord()
        assertEquals(1_000L, record?.stoppedElapsedMilliseconds)
        assertEquals(3, record?.trimCountSinceStop)
        assertEquals(40, record?.maxTrimLevelSinceStop)
        assertNull(cache.consumeStopRecord())

        // Trims before a stop do not leak into the next record.
        cache.recordTrim(80)
        cache.recordStopped(2_000L)
        val next = cache.consumeStopRecord()
        assertEquals(0, next?.trimCountSinceStop)
        assertEquals(0, next?.maxTrimLevelSinceStop)
    }

    @Test
    fun seedDecisionNeedsFreshInstanceAndCache() {
        assertTrue(
            dikcizShouldSeedFromProcessCache(
                hasLiveConfiguration = false,
                safeMode = false,
                hasCachedConfiguration = true,
            ),
        )
        assertFalse(
            dikcizShouldSeedFromProcessCache(
                hasLiveConfiguration = true,
                safeMode = false,
                hasCachedConfiguration = true,
            ),
        )
        assertFalse(
            dikcizShouldSeedFromProcessCache(
                hasLiveConfiguration = false,
                safeMode = true,
                hasCachedConfiguration = true,
            ),
        )
        assertFalse(
            dikcizShouldSeedFromProcessCache(
                hasLiveConfiguration = false,
                safeMode = false,
                hasCachedConfiguration = false,
            ),
        )
    }

    @Test
    fun htmlWidgetRevealsOnlyAfterFinishAtFinalSize() {
        // Provisional viewport: page not finished, or no layout yet.
        assertFalse(
            dikcizHtmlWidgetShouldReveal(
                alreadyRevealed = false,
                pageFinished = false,
                widthPixels = 400,
                heightPixels = 300,
            ),
        )
        assertFalse(
            dikcizHtmlWidgetShouldReveal(
                alreadyRevealed = false,
                pageFinished = true,
                widthPixels = 0,
                heightPixels = 300,
            ),
        )
        assertFalse(
            dikcizHtmlWidgetShouldReveal(
                alreadyRevealed = false,
                pageFinished = true,
                widthPixels = 400,
                heightPixels = 0,
            ),
        )
        assertTrue(
            dikcizHtmlWidgetShouldReveal(
                alreadyRevealed = false,
                pageFinished = true,
                widthPixels = 400,
                heightPixels = 300,
            ),
        )
        // Reloads after the first reveal stay visible.
        assertTrue(
            dikcizHtmlWidgetShouldReveal(
                alreadyRevealed = true,
                pageFinished = false,
                widthPixels = 0,
                heightPixels = 0,
            ),
        )
    }

    @Test
    fun visualConfigurationChangeRendersUnlessInteracting() {
        val visualMask = 0x10 or 0x20
        assertTrue(
            dikcizConfigurationChangeNeedsRender(
                changeMask = 0x10,
                visualChangeMask = visualMask,
                hasActiveWidgetInteraction = false,
            ),
        )
        // Keyboard/orientation-only masks are outside the visual set.
        assertFalse(
            dikcizConfigurationChangeNeedsRender(
                changeMask = 0x01,
                visualChangeMask = visualMask,
                hasActiveWidgetInteraction = false,
            ),
        )
        assertFalse(
            dikcizConfigurationChangeNeedsRender(
                changeMask = 0x10,
                visualChangeMask = visualMask,
                hasActiveWidgetInteraction = true,
            ),
        )
        assertFalse(
            dikcizConfigurationChangeNeedsRender(
                changeMask = 0,
                visualChangeMask = visualMask,
                hasActiveWidgetInteraction = false,
            ),
        )
    }
}
