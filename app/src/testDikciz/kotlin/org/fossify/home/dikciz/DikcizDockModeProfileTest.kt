package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Settings dock-mode picker under a profile override: the picker
 * displays the effective mode and writes through to the active
 * profile, instead of editing shadowed base chrome (a visible
 * no-op). Pure helper tests; the dialog itself is owner-touch UI.
 */
class DikcizDockModeProfileTest {
    private fun configuration(
        baseMode: DikcizDockMode,
        profiles: DikcizProfilesConfiguration =
            DikcizProfilesConfiguration(),
    ) = HomeConfiguration(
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
        selectedPageID = "home",
        chrome = DikcizChromeConfiguration(dockMode = baseMode),
        profiles = profiles,
    )

    private fun profile(
        id: String,
        dockMode: DikcizDockMode?,
    ) = DikcizLayoutProfile(
        id = id,
        title = id,
        pageIds = listOf("home"),
        homePageId = "home",
        selectedPageId = "home",
        dockMode = dockMode,
    )

    @Test
    fun noProfilesWritesBaseChrome() {
        val configuration = configuration(DikcizDockMode.Recents)
        assertNull(DikcizProfiles.activeDockModeOverride(configuration))
        val updated = DikcizProfiles.withEffectiveDockMode(
            configuration, DikcizDockMode.Predictive,
        )
        assertEquals(DikcizDockMode.Predictive, updated.chrome.dockMode)
        assertEquals(
            DikcizDockMode.Predictive,
            DikcizProfiles.effectiveChrome(updated).dockMode,
        )
    }

    @Test
    fun profileWithoutOverrideWritesBaseChrome() {
        val configuration = configuration(
            DikcizDockMode.Recents,
            DikcizProfilesConfiguration(
                activeProfileId = "work",
                profiles = listOf(profile("work", null)),
            ),
        )
        assertNull(DikcizProfiles.activeDockModeOverride(configuration))
        val updated = DikcizProfiles.withEffectiveDockMode(
            configuration, DikcizDockMode.Frecency,
        )
        assertEquals(DikcizDockMode.Frecency, updated.chrome.dockMode)
        assertNull(updated.profiles.profiles.single().dockMode)
        assertEquals(
            DikcizDockMode.Frecency,
            DikcizProfiles.effectiveChrome(updated).dockMode,
        )
    }

    @Test
    fun overrideWritesThroughToActiveProfileOnly() {
        val configuration = configuration(
            DikcizDockMode.Recents,
            DikcizProfilesConfiguration(
                activeProfileId = "work",
                profiles = listOf(
                    profile("work", DikcizDockMode.Static),
                    profile("home-profile", DikcizDockMode.Frecency),
                ),
            ),
        )
        // Displayed/effective mode is the override, not base.
        assertEquals(
            "work",
            DikcizProfiles.activeDockModeOverride(configuration)?.id,
        )
        assertEquals(
            DikcizDockMode.Static,
            DikcizProfiles.effectiveChrome(configuration).dockMode,
        )
        val updated = DikcizProfiles.withEffectiveDockMode(
            configuration, DikcizDockMode.Predictive,
        )
        // Effective mode actually changes (the old picker edited
        // base chrome and the override kept winning).
        assertEquals(
            DikcizDockMode.Predictive,
            DikcizProfiles.effectiveChrome(updated).dockMode,
        )
        // Shadowed base and the other profile are untouched.
        assertEquals(DikcizDockMode.Recents, updated.chrome.dockMode)
        assertEquals(
            DikcizDockMode.Predictive,
            updated.profiles.profile("work")?.dockMode,
        )
        assertEquals(
            DikcizDockMode.Frecency,
            updated.profiles.profile("home-profile")?.dockMode,
        )
    }
}
