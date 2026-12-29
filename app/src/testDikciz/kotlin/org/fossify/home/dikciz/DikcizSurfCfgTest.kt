package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * SURF-CFG (NEXT-QUEUE-V3 §5, amendment §9 P-1..P-6):
 * the three new keys plus the existing catalog switch.
 * Per key: absent means default, the default is never
 * written, a non-default value survives a round trip,
 * an invalid value is refused by the strict codec, and
 * UI and MCP write the same field. Downgrade reaction
 * of the 0.111.0 codec is recorded in SURF-CFG-GATE.md
 * from a probe run against that tree, not asserted here.
 */
class DikcizSurfCfgTest {

    @Test
    fun dockShowReasonsAbsentIsDefaultAndNeverWritten() {
        val defaults = DikcizChromeCodec.parseOptional(
            JSONObject(), "launcher",
        )
        assertTrue(defaults.dockShowReasons)
        val json = with(DikcizChromeCodec) { defaults.toJson() }
        assertFalse(json.has("dockShowReasons"))
        // Result document always reports the effective value.
        val result = with(DikcizChromeCodec) {
            defaults.toResultJson(usageAccessAvailable = false)
        }
        assertTrue(result.getBoolean("dockShowReasons"))
    }

    @Test
    fun dockShowReasonsOffRoundTripsAndInvalidRefused() {
        val off = DikcizChromeConfiguration(dockShowReasons = false)
        val json = with(DikcizChromeCodec) { off.toJson() }
        assertEquals(false, json.getBoolean("dockShowReasons"))
        val parsed = DikcizChromeCodec.parseOptional(
            JSONObject().put("chrome", json), "launcher",
        )
        assertFalse(parsed.dockShowReasons)
        assertChromeRejected(
            """{"chrome":{"dockShowReasons":"no"}}""",
        )
        assertChromeRejected(
            """{"chrome":{"dockShowReasons":0}}""",
        )
    }

    @Test
    fun newInstallBoostAbsentIsDefaultAndNeverWritten() {
        val defaults = DikcizFrecencyCodec.parseOptional(
            JSONObject(), "launcher",
        )
        assertTrue(defaults.newInstallBoostEnabled)
        val json = with(DikcizFrecencyCodec) { defaults.toJson() }
        assertFalse(json.has("newInstallBoostEnabled"))
    }

    @Test
    fun newInstallBoostOffRoundTripsThroughParseAndPatch() {
        val parsed = DikcizFrecencyCodec.parseOptional(
            JSONObject(
                """{"frecency":{"newInstallBoostEnabled":false}}""",
            ),
            "launcher",
        )
        assertFalse(parsed.newInstallBoostEnabled)
        val json = with(DikcizFrecencyCodec) { parsed.toJson() }
        assertEquals(
            false, json.getBoolean("newInstallBoostEnabled"),
        )
        // MCP frecencyUpdate patch shape.
        val patched = DikcizFrecencyCodec.applyPatch(
            DikcizFrecencyConfiguration(),
            JSONObject("""{"newInstallBoostEnabled":false}"""),
            "patch",
        )
        assertFalse(patched.newInstallBoostEnabled)
        val restored = DikcizFrecencyCodec.applyPatch(
            patched,
            JSONObject("""{"newInstallBoostEnabled":true}"""),
            "patch",
        )
        assertTrue(restored.newInstallBoostEnabled)
        assertFalse(
            with(DikcizFrecencyCodec) { restored.toJson() }
                .has("newInstallBoostEnabled"),
        )
        assertFrecencyRejected(
            """{"frecency":{"newInstallBoostEnabled":"off"}}""",
        )
    }

    @Test
    fun rankingAbsentAndNullAreDefaultAndNeverWritten() {
        assertNull(
            DikcizSuggestionsWidgetCodec.parseRanking(
                JSONObject(), "widget w1",
            ),
        )
        assertNull(
            DikcizSuggestionsWidgetCodec.parseRanking(
                JSONObject("""{"ranking":null}"""), "widget w1",
            ),
        )
        val widget = suggestionsWidget(ranking = null)
        val json = JSONObject()
        DikcizSuggestionsWidgetCodec.write(json, widget)
        assertFalse(json.has("ranking"))
    }

    @Test
    fun rankingDynamicRoundTripsAndInvalidRefused() {
        val parsed = DikcizSuggestionsWidgetCodec.parseRanking(
            JSONObject("""{"ranking":"dynamic"}"""), "widget w1",
        )
        assertEquals(DikcizSuggestionsRanking.Dynamic, parsed)
        val json = JSONObject()
        DikcizSuggestionsWidgetCodec.write(
            json, suggestionsWidget(ranking = parsed),
        )
        assertEquals("dynamic", json.getString("ranking"))
        for (invalid in listOf(
            """{"ranking":"static"}""",
            """{"ranking":""}""",
            """{"ranking":true}""",
            """{"ranking":1}""",
        )) {
            try {
                DikcizSuggestionsWidgetCodec.parseRanking(
                    JSONObject(invalid), "widget w1",
                )
                fail("expected rejection: $invalid")
            // detekt: rejection is the assertion
            } catch (expected: HomeConfigException) {
                // Strict boundary held.
            }
        }
    }

    @Test
    fun defaultConfigBytesGainNoNewKeys() {
        // Existing owner config at defaults: load/save
        // must not materialise any SURF-CFG key, so the
        // saved document stays readable by older builds.
        val chrome = with(DikcizChromeCodec) {
            DikcizChromeConfiguration().toJson()
        }
        assertFalse(chrome.has("dockShowReasons"))
        val frecency = with(DikcizFrecencyCodec) {
            DikcizFrecencyConfiguration().toJson()
        }
        assertFalse(frecency.has("newInstallBoostEnabled"))
        assertFalse(frecency.has("catalogAliasesEnabled"))
        val widget = JSONObject()
        DikcizSuggestionsWidgetCodec.write(
            widget, suggestionsWidget(ranking = null),
        )
        assertFalse(widget.has("ranking"))
    }

    @Test
    fun profileSwitchAndOverrideKeepNewKeys() {
        // P-3: no profile override for the new keys. A
        // profile overriding dock mode/count must not
        // shadow dockShowReasons, and a switch keeps
        // chrome, frecency and widget ranking as saved.
        val configuration = configuration(
            chrome = DikcizChromeConfiguration(
                dockShowReasons = false,
            ),
            frecency = DikcizFrecencyConfiguration(
                newInstallBoostEnabled = false,
            ),
            profiles = DikcizProfilesConfiguration(
                activeProfileId = "work",
                profiles = listOf(
                    DikcizLayoutProfile(
                        id = "work", title = "work",
                        pageIds = listOf("home"),
                        homePageId = "home",
                        selectedPageId = "home",
                        dockMode = DikcizDockMode.Static,
                        dockCount = 4,
                    ),
                    DikcizLayoutProfile(
                        id = "home", title = "home",
                        pageIds = listOf("home"),
                        homePageId = "home",
                        selectedPageId = "home",
                    ),
                ),
            ),
        )
        val effective = DikcizProfiles.effectiveChrome(configuration)
        assertEquals(DikcizDockMode.Static, effective.dockMode)
        assertFalse(effective.dockShowReasons)
        val switched = DikcizProfiles.applySwitch(
            configuration, "home",
        ) ?: error("profile switch must resolve")
        assertFalse(switched.chrome.dockShowReasons)
        assertFalse(switched.frecency.newInstallBoostEnabled)
        val widget = switched.pages.single().widgets
            .filterIsInstance<SuggestionsHomeWidget>().single()
        assertEquals(
            DikcizSuggestionsRanking.Dynamic, widget.ranking,
        )
    }

    @Test
    fun themeCopyAndWidgetCopyKeepRanking() {
        val configuration = configuration()
        val themed = configuration.applyTheme(
            DikcizTheme(
                id = "test", title = "Test",
                launcherBackground = DikcizLauncherBackground(),
                widgetStyle = DikcizStyle(),
            ),
        )
        val themedWidget = themed.pages.single().widgets
            .filterIsInstance<SuggestionsHomeWidget>().single()
        assertEquals(
            DikcizSuggestionsRanking.Dynamic,
            themedWidget.ranking,
        )
        assertNull(themedWidget.style)
        // Widget copy (duplicate/rename path is a data
        // class copy) keeps ranking on purpose.
        val copied = suggestionsWidget(
            ranking = DikcizSuggestionsRanking.Dynamic,
        ).copy(id = "w2", title = "Copy")
        assertEquals(
            DikcizSuggestionsRanking.Dynamic, copied.ranking,
        )
    }


    @Test
    fun learningSwitchesNotInProfileThemeOrStarter() {
        // F4: profile capture/switch and theme copy do
        // not carry or change the AG-W switches; the
        // starter defaults them off.
        val on = DikcizFrecencyConfiguration(
            graphSearchEnabled = true,
            queryPriorEnabled = true,
            graphSurfacesEnabled = true,
        )
        val configuration = configuration(
            frecency = on,
            profiles = DikcizProfilesConfiguration(
                activeProfileId = "work",
                profiles = listOf(
                    DikcizLayoutProfile(
                        id = "work", title = "work",
                        pageIds = listOf("home"),
                        homePageId = "home",
                        selectedPageId = "home",
                    ),
                    DikcizLayoutProfile(
                        id = "home", title = "home",
                        pageIds = listOf("home"),
                        homePageId = "home",
                        selectedPageId = "home",
                    ),
                ),
            ),
        )
        val captured = DikcizProfiles.captureCurrent(
            configuration, "desk", "Desk",
        )
        assertFalse(
            captured.toJson().toString()
                .contains("graphSearchEnabled"),
        )
        assertFalse(
            captured.toJson().toString()
                .contains("queryPriorEnabled"),
        )
        assertFalse(
            captured.toJson().toString()
                .contains("graphSurfacesEnabled"),
        )
        val switched = DikcizProfiles.applySwitch(
            configuration, "home",
        ) ?: error("profile switch must resolve")
        assertEquals(on, switched.frecency)
        val themed = configuration.applyTheme(
            DikcizTheme(
                id = "test", title = "Test",
                launcherBackground =
                    DikcizLauncherBackground(),
                widgetStyle = DikcizStyle(),
            ),
        )
        assertEquals(on, themed.frecency)
        val starter = DikcizStarter.applyFreshStarter(
            configuration(),
        )
        // D29-8 Fresh: learning switches start on and are
        // written explicitly.
        assertTrue(starter.frecency.graphSearchEnabled)
        assertTrue(starter.frecency.queryPriorEnabled)
        assertTrue(starter.frecency.graphSurfacesEnabled)
        val starterJson = with(DikcizFrecencyCodec) {
            starter.frecency.toJson()
        }
        assertTrue(starterJson.getBoolean("graphSearchEnabled"))
        assertTrue(starterJson.getBoolean("queryPriorEnabled"))
        assertTrue(starterJson.getBoolean("graphSurfacesEnabled"))
    }

    @Test
    fun dockReasonIconSizeFollowsShowReasons() {
        val entry = DikcizSurfaceCoordinator.PlanEntry(
            packageName = "com.example.app",
            place = WhyPlace.RECENCY,
            reason = DikcizDockReason(
                reason = WhyReason.RECENT,
                lastUsedMs = 1L,
                anchorLabel = null,
                usageAccess = true,
            ),
            dividerBefore = false,
        )
        // 56dp row: the reason line costs icon edge;
        // reasons off restores the full unlabeled size.
        val withReason = dockEntryIconDp(56, entry, true)
        val withoutReason = dockEntryIconDp(56, entry, false)
        assertTrue(withReason < withoutReason)
        assertEquals(
            DikcizDockView.iconSizeDp(56), withoutReason,
        )
    }

    @Test
    fun uiAndMcpWriteTheSameFields() {
        // Source pins, matching this suite's drift guards:
        // each settings row and its MCP command must name
        // the same config field, so the two surfaces
        // cannot drift apart.
        val dialogs = source("FrecencySettingsHost.kt") +
            source("DikcizSettingsDialogs.kt")
        val handlers = source("DikcizHomeCommandHandlers.kt")
        val mcp = source("DikcizMcpControlPlane.kt")
        assertTrue(dialogs.contains("dockShowReasons = enabled"))
        assertTrue(handlers.contains("KEY_DOCK_SHOW_REASONS"))
        assertTrue(mcp.contains("KEY_DOCK_SHOW_REASONS"))
        assertTrue(
            dialogs.contains("newInstallBoostEnabled = enabled"),
        )
        assertTrue(mcp.contains("newInstallBoostEnabled"))
        assertTrue(
            dialogs.contains("catalogAliasesEnabled = enabled"),
        )
        // frecency_get reports the effective catalog
        // switch explicitly, even at its default (the
        // stored JSON omits it), and its description
        // names it alongside newInstallBoostEnabled.
        assertTrue(
            handlers.contains(
                "\"catalogAliasesEnabled\",\n" +
                    "            configuration" +
                    ".catalogAliasesEnabled,",
            ),
        )
        assertTrue(
            mcp.contains(
                "catalogAliasesEnabled/" +
                    "newInstallBoostEnabled (default on, " +
                    "always reported)",
            ),
        )
        // The catalog key predates SURF-CFG: its
        // subtitle may only claim refusal by builds
        // from before everyday words existed, unlike
        // the new keys' blanket older-builds note.
        val strings = resource("strings_surfaces.xml")
        assertTrue(
            strings.contains(
                "only builds from before everyday " +
                    "words existed will not accept",
            ),
        )
        assertTrue(
            dialogs.contains("DikcizSuggestionsRanking.Dynamic"),
        )
        assertTrue(handlers.contains("KEY_RANKING"))
        assertTrue(mcp.contains("rankingArgument()"))
        // Home-return wording: original page / chosen page.
        assertTrue(mcp.contains("Original page"))
        assertTrue(mcp.contains("Chosen page"))
    }

    private fun suggestionsWidget(
        ranking: DikcizSuggestionsRanking?,
    ) = SuggestionsHomeWidget(
        id = "w1",
        title = "Suggested",
        enabled = true,
        cell = DikcizGridRectangle(0, 0, 8, 2),
        ranking = ranking,
    )

    private fun configuration(
        chrome: DikcizChromeConfiguration =
            DikcizChromeConfiguration(),
        frecency: DikcizFrecencyConfiguration =
            DikcizFrecencyConfiguration(),
        profiles: DikcizProfilesConfiguration =
            DikcizProfilesConfiguration(),
    ) = HomeConfiguration(
        version = 1,
        limits = DikcizLimits(
            maxConfigBytes = 1_000_000,
            maxComponentCharacters = 512,
            maxHtmlWidgetDocumentBytes = 262_144,
            maxHtmlWidgetsPerPage = 8,
            maxIdentifierCharacters = 64,
            maxPages = 16,
            maxTextCharacters = 4096,
            maxTitleCharacters = 128,
            maxWidgetsPerPage = 64,
        ),
        logging = DikcizLoggingConfiguration(
            DikcizLogLevel.Info, 7, 16 * 1024 * 1024,
        ),
        rootNamespaces = JSONObject(),
        launcherNamespaces = JSONObject(),
        pages = listOf(
            HomePage(
                "home", "home", PagePosition(0, 0),
                listOf(
                    suggestionsWidget(
                        DikcizSuggestionsRanking.Dynamic,
                    ),
                ),
            ),
        ),
        homePageID = "home",
        selectedPageID = "home",
        chrome = chrome,
        frecency = frecency,
        profiles = profiles,
    )

    private fun source(name: String): String {
        val direct = File(
            "src/dikciz/kotlin/org/fossify/home/dikciz/$name",
        )
        val fromRoot = File(
            "app/src/dikciz/kotlin/org/fossify/home/dikciz/$name",
        )
        return (direct.takeIf { it.exists() } ?: fromRoot)
            .readText()
    }

    private fun resource(name: String): String {
        val direct = File("src/dikciz/res/values/$name")
        val fromRoot = File("app/src/dikciz/res/values/$name")
        return (direct.takeIf { it.exists() } ?: fromRoot)
            .readText()
    }

    private fun assertChromeRejected(launcherJson: String) {
        try {
            DikcizChromeCodec.parseOptional(
                JSONObject(launcherJson), "launcher",
            )
            fail("expected rejection: $launcherJson")
        // detekt: rejection is the assertion
        } catch (expected: HomeConfigException) {
            // Strict boundary held.
        }
    }

    private fun assertFrecencyRejected(launcherJson: String) {
        try {
            DikcizFrecencyCodec.parseOptional(
                JSONObject(launcherJson), "launcher",
            )
            fail("expected rejection: $launcherJson")
        // detekt: rejection is the assertion
        } catch (expected: HomeConfigException) {
            // Strict boundary held.
        }
    }
}
