package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.Before

/**
 * T4 review blockers (0.44.1): B1 DND/search authority tightening,
 * B2 closed custom-action allowlist + anti-spoof labels, B3 manual
 * deactivation override / theme restore / chained previous
 * profile, plus the cheap non-blocking items. Pure-logic only.
 */
class DikcizT4ReviewTest {
    @Before
    fun installEmptyPolicy() {
        // Policy fails closed unattached; production attaches in
        // Application.onCreate, tests install the empty document.
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

    private fun page(id: String, column: Int = 0) =
        HomePage(id, id, PagePosition(column, 0), emptyList())

    private fun configuration(
        pages: List<HomePage> = listOf(page("home"), page("work", 1)),
        profiles: DikcizProfilesConfiguration = DikcizProfilesConfiguration(),
        selectedPageID: String = pages.first().id,
        homePageID: String = pages.first().id,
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
        pages = pages,
        homePageID = homePageID,
        selectedPageID = selectedPageID,
        profiles = profiles,
    )

    private fun token(vararg permissions: String) = DikcizActor.token(
        DikcizRemoteAccess(
            "aaaaaaaaaaaaaaaa", "test", permissions.toSet(),
        ) { true },
    )

    private fun script(vararg grants: String) =
        DikcizActor.script("s", grants.toSet())

    // ---- B1: DND authoring authority --------------------------------

    @Test
    fun editV5CannotAuthorDndExplicitDndSetCan() {
        assertFalse(
            DikcizActorPipeline.mayAuthorDnd(token("launcher.edit.v5")),
        )
        assertFalse(
            DikcizActorPipeline.mayApplyModeDnd(token("launcher.edit.v5")),
        )
        assertTrue(
            DikcizActorPipeline.mayAuthorDnd(token("command.dndSet")),
        )
        assertTrue(
            DikcizActorPipeline.mayAuthorDnd(
                token("launcher.edit.v5", "command.dndSet"),
            ),
        )
        assertTrue(
            DikcizActorPipeline.mayAuthorDnd(DikcizActor.ownerUi("ui")),
        )
        assertFalse(DikcizActorPipeline.mayAuthorDnd(null))
        // Composition buckets alone never author DND.
        assertFalse(
            DikcizActorPipeline.mayAuthorDnd(script("commandContextModes")),
        )
        assertFalse(
            DikcizActorPipeline.mayAuthorDnd(script("commandGestures")),
        )
        assertFalse(
            DikcizActorPipeline.mayAuthorDnd(script("commandDnd.read")),
        )
        assertTrue(
            DikcizActorPipeline.mayAuthorDnd(
                script("commandContextModes", "commandDnd"),
            ),
        )
        // Owner-presence paths may apply a pinned mode DND portion.
        assertTrue(
            DikcizActorPipeline.mayApplyModeDnd(
                DikcizActor(DikcizActorKind.Gesture, "swipeDown"),
            ),
        )
        assertTrue(
            DikcizActorPipeline.mayApplyModeDnd(
                DikcizActor.system("contextModes"),
            ),
        )
        // A visual rule (commandContextModes only) cannot.
        assertFalse(
            DikcizActorPipeline.mayApplyModeDnd(
                DikcizActor.rule("r", setOf("commandContextModes")),
            ),
        )
    }

    @Test
    fun editV5CannotWriteSearchPrivateState() {
        assertFalse(
            DikcizActorPipeline.mayWriteSearchPrivateState(
                token("launcher.edit.v5"),
            ),
        )
        assertFalse(
            DikcizActorPipeline.mayWriteSearchPrivateState(
                token("command.searchProvidersUpdate"),
            ),
        )
        assertFalse(
            DikcizActorPipeline.mayWriteSearchPrivateState(
                token("command.searchProviderExecute"),
            ),
        )
        // Bundle update + explicit execute is still not both explicit.
        assertFalse(
            DikcizActorPipeline.mayWriteSearchPrivateState(
                token("launcher.edit.v5", "command.searchProviderExecute"),
            ),
        )
        assertTrue(
            DikcizActorPipeline.mayWriteSearchPrivateState(
                token(
                    "command.searchProvidersUpdate",
                    "command.searchProviderExecute",
                ),
            ),
        )
        assertTrue(
            DikcizActorPipeline.mayWriteSearchPrivateState(
                DikcizActor.ownerUi("ui"),
            ),
        )
        assertFalse(
            DikcizActorPipeline.mayWriteSearchPrivateState(
                script("commandSearchProviders.update"),
            ),
        )
        assertFalse(
            DikcizActorPipeline.mayWriteSearchPrivateState(
                script("commandSearchProviders.execute"),
            ),
        )
        assertTrue(
            DikcizActorPipeline.mayWriteSearchPrivateState(
                script(
                    "commandSearchProviders.update",
                    "commandSearchProviders.execute",
                ),
            ),
        )
        assertFalse(
            DikcizActorPipeline.mayWriteSearchPrivateState(null),
        )
    }

    @Test
    fun searchScriptBucketsSplitAndOldBucketRetired() {
        val update = script("commandSearchProviders.update")
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                update, "searchProvidersGet", JSONObject(),
            ),
        )
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                update, "searchProvidersUpdate", JSONObject(),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                update, "searchProvidersQuery",
                JSONObject().put("query", "x"),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                update, "searchProviderExecute", JSONObject(),
            ),
        )
        val query = script("commandSearchProviders.query")
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                query, "searchProvidersQuery",
                JSONObject().put("query", "x"),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                query, "searchProvidersUpdate", JSONObject(),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                query, "searchProviderExecute", JSONObject(),
            ),
        )
        val execute = script("commandSearchProviders.execute")
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                execute, "searchProviderExecute", JSONObject(),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                execute, "searchProvidersQuery",
                JSONObject().put("query", "x"),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                execute, "searchProvidersUpdate", JSONObject(),
            ),
        )
        // Retired single bucket grants nothing.
        val retired = script("commandSearchProviders")
        for (type in listOf(
            "searchProvidersGet", "searchProvidersUpdate",
            "searchProvidersQuery", "searchProviderExecute",
        )) {
            assertFalse(
                "retired bucket must not run $type",
                DikcizActorPipeline.allowsCommand(
                    retired, type, JSONObject().put("query", "x"),
                ),
            )
        }
        assertNull(
            DikcizAutomationActionCapability.fromPersistedValue(
                "commandSearchProviders",
            ),
        )
    }

    @Test
    fun dndReadBucketReadsButNeverSets() {
        val read = script("commandDnd.read")
        assertTrue(
            DikcizActorPipeline.allowsCommand(read, "dndGet", JSONObject()),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                read, "dndSet", JSONObject().put("filter", "priority"),
            ),
        )
        val set = script("commandDnd")
        assertTrue(
            DikcizActorPipeline.allowsCommand(set, "dndGet", JSONObject()),
        )
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                set, "dndSet", JSONObject().put("filter", "priority"),
            ),
        )
    }

    @Test
    fun toggleDndPinIntroducePreserveAndSource() {
        val toggle = DikcizGestureMapping(
            DikcizGestureAction(DikcizGestureActionKind.ToggleDnd),
        )
        val before = mapOf(DikcizGesture.SwipeDown to toggle)
        // Preserving identical mapping is not new authoring.
        assertFalse(DikcizToggleDndPins.introducesToggleDnd(before, before))
        // Introducing, changing edgeOnly, or moving gesture is.
        assertTrue(
            DikcizToggleDndPins.introducesToggleDnd(null, before),
        )
        assertTrue(
            DikcizToggleDndPins.introducesToggleDnd(
                before,
                mapOf(
                    DikcizGesture.SwipeDown to toggle.copy(edgeOnly = false),
                ),
            ),
        )
        assertTrue(
            DikcizToggleDndPins.introducesToggleDnd(
                before,
                mapOf(DikcizGesture.DoubleTapEmpty to toggle),
            ),
        )
        // Removing is not authoring.
        assertFalse(
            DikcizToggleDndPins.introducesToggleDnd(before, emptyMap()),
        )
        val pins = DikcizToggleDndPins.pinsFor("base", before)
        assertTrue(
            DikcizToggleDndPins.isPinned(
                pins, "base", DikcizGesture.SwipeDown, toggle,
            ),
        )
        // Same mapping under another source is not pinned there.
        assertFalse(
            DikcizToggleDndPins.isPinned(
                pins, "profile:focus", DikcizGesture.SwipeDown, toggle,
            ),
        )
        assertFalse(
            DikcizToggleDndPins.isPinned(
                pins, "base", DikcizGesture.SwipeDown,
                toggle.copy(edgeOnly = false),
            ),
        )
        assertFalse(
            DikcizToggleDndPins.isPinned(
                emptyMap(), "base", DikcizGesture.SwipeDown, toggle,
            ),
        )
    }

    @Test
    fun changeFeedT4BucketUnlocksJournalCommands() {
        val t4 = script("commandChangeFeedT4")
        for (type in DikcizActorPipeline.CHANGE_FEED_COMMANDS) {
            assertTrue(
                "commandChangeFeedT4 must unlock $type",
                DikcizActorPipeline.allowsCommand(t4, type, JSONObject()),
            )
        }
        val t2 = script("commandChangeFeed")
        for (type in DikcizActorPipeline.CHANGE_FEED_COMMANDS) {
            assertTrue(
                DikcizActorPipeline.allowsCommand(t2, type, JSONObject()),
            )
        }
        val none = script("commandGestures")
        for (type in DikcizActorPipeline.CHANGE_FEED_COMMANDS) {
            assertFalse(
                DikcizActorPipeline.allowsCommand(none, type, JSONObject()),
            )
        }
        // Epoch filtering still holds: T2 never sees T4 types.
        assertFalse(
            DikcizEventJournal.matchesName(
                DikcizEventJournal.FeedAccess.ChangeFeedOnly,
                "profileChanged", emptySet(),
            ),
        )
        assertTrue(
            DikcizEventJournal.matchesName(
                DikcizEventJournal.FeedAccess.ChangeFeedV3Only,
                "profileChanged", emptySet(),
            ),
        )
    }

    // ---- B2: closed custom-action allowlist --------------------------

    private fun customAction(action: String, data: String?) =
        DikcizCustomSearchAction(
            id = "act", title = "Settings", intentAction = action,
            data = data,
        )

    @Test
    fun customActionClosedAllowlistMatrix() {
        val valid = listOf(
            "android.intent.action.VIEW" to "https://example.com/path",
            "android.intent.action.VIEW" to "http://example.com",
            "android.intent.action.VIEW" to "geo:47.6,-122.3?q=home",
            "android.intent.action.VIEW" to "geo:?q=Seattle",
            "android.intent.action.VIEW" to
                "market://details?id=com.example.app",
            "android.intent.action.DIAL" to "tel:+12025550123",
            "android.intent.action.SENDTO" to "mailto:a@example.com",
            "android.intent.action.SENDTO" to
                "mailto:a@example.com?subject=Hi%20there",
            "android.intent.action.SENDTO" to "sms:+12025550123",
            "android.intent.action.SENDTO" to
                "smsto:+12025550123?body=hello",
        )
        for ((action, data) in valid) {
            assertTrue(
                "$action $data must be allowed",
                DikcizSearchProviders.customActionAllowed(
                    customAction(action, data),
                ),
            )
        }
        val invalid = listOf(
            // Direct call / settings / share / arbitrary actions.
            "android.intent.action.CALL" to "tel:+12025550123",
            "android.settings.SETTINGS" to "https://example.com",
            "android.intent.action.SEND" to "mailto:a@example.com",
            "com.example.DO_THING" to "https://example.com",
            // Action/scheme mismatches.
            "android.intent.action.VIEW" to "tel:+12025550123",
            "android.intent.action.VIEW" to "mailto:a@example.com",
            "android.intent.action.DIAL" to "https://example.com",
            "android.intent.action.SENDTO" to "https://example.com",
            "android.intent.action.SENDTO" to "tel:+12025550123",
            // Missing / malformed data.
            "android.intent.action.VIEW" to null,
            "android.intent.action.DIAL" to "tel:",
            "android.intent.action.DIAL" to "tel:abc",
            "android.intent.action.VIEW" to "https://",
            "android.intent.action.VIEW" to
                "https://trusted.example@evil.example/",
            "android.intent.action.VIEW" to "https://exa mple.com/",
            "android.intent.action.VIEW" to "https:\\\\evil.example\\",
            "android.intent.action.SENDTO" to "mailto:not-an-address",
            "android.intent.action.SENDTO" to
                "mailto:a@example.com?subject=x%0d%0aBcc:evil@example.com",
            "android.intent.action.VIEW" to "geo:nowhere",
            "android.intent.action.VIEW" to "market://details?id=x",
            "android.intent.action.VIEW" to "file:///sdcard/secret",
            "android.intent.action.VIEW" to "content://com.example/data",
        )
        for ((action, data) in invalid) {
            assertFalse(
                "$action $data must be rejected",
                DikcizSearchProviders.customActionAllowed(
                    customAction(action, data),
                ),
            )
            try {
                DikcizSearchProviders.validateCustomAction(
                    customAction(action, data), "action",
                )
                fail("$action $data must fail validation")
            } catch (expected: HomeConfigException) {
                // expected
            }
        }
        assertEquals(
            setOf(
                "android.intent.action.VIEW",
                "android.intent.action.DIAL",
                "android.intent.action.SENDTO",
            ),
            DikcizSearchProviders.ALLOWED_CUSTOM_ACTIONS.keys,
        )
    }

    @Test
    fun customActionAntiSpoofLabeling() {
        val dial = customAction(
            "android.intent.action.DIAL", "tel:+12025550123",
        )
        // Command results: scheme class only, no destination leak.
        val redacted = DikcizSearchProviders.customDestinationLabel(
            dial, includeDestination = false,
        )
        assertEquals("Custom action · opens dialer (tel)", redacted)
        assertFalse(redacted.contains("2025550123"))
        // Owner drawer: exact destination distinguishes a spoofed
        // "Settings" title.
        assertEquals(
            "Custom action · opens dialer: +12025550123",
            DikcizSearchProviders.customDestinationLabel(
                dial, includeDestination = true,
            ),
        )
        val web = customAction(
            "android.intent.action.VIEW", "https://evil.example/login",
        )
        assertEquals(
            "Custom action · opens web link: evil.example",
            DikcizSearchProviders.customDestinationLabel(
                web, includeDestination = true,
            ),
        )
        // Public JSON carries kind/destination class, never payload.
        val public = dial.toPublicJson()
        assertEquals("customAction", public.getString("kind"))
        assertEquals("tel", public.getString("destinationKind"))
        assertFalse(public.has("intentAction"))
        assertFalse(public.has("data"))
        assertFalse(public.toString().contains("2025550123"))
    }

    @Test
    fun webTemplateHttpsOnlyNoUserinfo() {
        DikcizSearchProviders.validateWebTemplate(
            "https://duckduckgo.com/?q={query}", "template",
        )
        for (bad in listOf(
            "http://duckduckgo.com/?q={query}",
            "https://trusted.example@evil.example/?q={query}",
            "https://duckduckgo.com/",
            "javascript:alert({query})",
        )) {
            try {
                DikcizSearchProviders.validateWebTemplate(bad, "template")
                fail("$bad must be rejected")
            } catch (expected: HomeConfigException) {
                // expected
            }
        }
    }

    @Test
    fun fileRootCanonicalizationAndPrivateBlock() {
        assertEquals(
            "/sdcard/Documents",
            DikcizSearchProviders.canonicalFileRoot(
                "/sdcard/Documents/../Documents",
            ),
        )
        assertEquals(
            "/storage/emulated/0/Download",
            DikcizSearchProviders.canonicalFileRoot(
                "/storage/emulated/0/Download",
            ),
        )
        for (bad in listOf(
            "/", "/data", "/data/data", "/data/data/com.example",
            "/data/user/0/com.example", "/data/user_de/0/com.example",
            "/data/misc", "/data/system", "/proc", "/proc/self",
            "/sys/kernel", "/dev", "relative/path",
            "/sdcard/../../data/data/com.example",
            "/storage/emulated/0/../../../data/user/0/com.example",
        )) {
            assertNull(
                "$bad must be blocked",
                DikcizSearchProviders.canonicalFileRoot(bad),
            )
            try {
                DikcizSearchProviders.validateFileRoot(bad, "root")
                fail("$bad must fail validation")
            } catch (expected: HomeConfigException) {
                // expected
            }
        }
    }

    // ---- B3: override / theme / chained previous ---------------------

    @Test
    fun manualDeactivationOverrideProtected240() {
        val now = 1_000_000L
        // Manual activation and deactivation share the decision:
        // both are manual=true at the call site.
        assertEquals(
            now + 240 * 60_000L,
            DikcizContextModeActivation.manualOverrideUntil(
                now, manual = true, manualOverrideMinutes = 240,
                preserveManualState = false, existingUntilMilliseconds = 0,
            ),
        )
        assertEquals(
            now,
            DikcizContextModeActivation.manualOverrideUntil(
                now, manual = true, manualOverrideMinutes = 0,
                preserveManualState = false, existingUntilMilliseconds = 0,
            ),
        )
        assertEquals(
            0L,
            DikcizContextModeActivation.manualOverrideUntil(
                now, manual = false, manualOverrideMinutes = 240,
                preserveManualState = false,
                existingUntilMilliseconds = now + 60_000,
            ),
        )
        // Upsert-reapply preserves the existing override.
        assertEquals(
            now + 60_000,
            DikcizContextModeActivation.manualOverrideUntil(
                now, manual = false, manualOverrideMinutes = 240,
                preserveManualState = true,
                existingUntilMilliseconds = now + 60_000,
            ),
        )
        // The recorded override blocks trigger reactivation.
        val mode = DikcizContextMode(
            id = "night", title = "Night",
            triggers = listOf(
                DikcizContextTrigger(
                    DikcizContextTriggerKind.TimeWindow,
                    startMinute = 0, endMinute = 23 * 60 + 59,
                ),
            ),
            cooldownMinutes = 0,
        )
        val decision = DikcizContextEvaluator.evaluate(
            DikcizContextModesConfiguration(modes = listOf(mode)),
            DikcizContextSnapshot(
                nowMilliseconds = now, minuteOfDay = 12 * 60,
                dayOfWeek = 1,
            ),
            DikcizContextModeRuntimeState(
                manualOverrideUntilMilliseconds = now + 240 * 60_000L,
            ),
        )
        assertEquals("manual_override", decision.reason)
        assertNull(decision.activateModeId)
    }

    @Test
    fun chainedPreviousProfileAndThemePreserved() {
        val state = DikcizContextModeRuntimeState(
            previousProfileId = "home-profile",
            previousThemeId = "home-theme",
            previousThemeRecorded = true,
        )
        // A -> B chain: original pre-mode composition carries over,
        // not A's profile/theme.
        val chained = DikcizContextModeActivation.previousComposition(
            chained = true, state = state,
            currentProfileId = "a-profile",
            modeProfileId = "b-profile", modeThemeId = "b-theme",
            targetProfileThemeId = null, currentThemeId = "a-theme",
        )
        assertEquals("home-profile", chained.previousProfileId)
        assertEquals("home-theme", chained.previousThemeId)
        assertTrue(chained.previousThemeRecorded)
        // First activation records current profile/theme (null theme
        // is a real recorded value).
        val first = DikcizContextModeActivation.previousComposition(
            chained = false,
            state = DikcizContextModeRuntimeState(),
            currentProfileId = "home-profile",
            modeProfileId = "b-profile", modeThemeId = "b-theme",
            targetProfileThemeId = null, currentThemeId = null,
        )
        assertEquals("home-profile", first.previousProfileId)
        assertNull(first.previousThemeId)
        assertTrue(first.previousThemeRecorded)
        // Mode changing neither profile nor theme records nothing.
        val noop = DikcizContextModeActivation.previousComposition(
            chained = false,
            state = DikcizContextModeRuntimeState(),
            currentProfileId = "home-profile",
            modeProfileId = null, modeThemeId = null,
            targetProfileThemeId = null, currentThemeId = "home-theme",
        )
        assertNull(noop.previousProfileId)
        assertFalse(noop.previousThemeRecorded)
    }

    // ---- cheap non-blocking ------------------------------------------

    @Test
    fun profileRepairHiddenSelection() {
        val profiles = DikcizProfilesConfiguration(
            activeProfileId = "focus",
            profiles = listOf(
                DikcizLayoutProfile(
                    "focus", "Focus", listOf("home"), "home", "home",
                ),
                DikcizLayoutProfile(
                    "all", "All", listOf("home", "work"), "work", "work",
                ),
            ),
        )
        // Top-level selection/home hidden from active profile.
        val hidden = configuration(
            profiles = profiles,
            selectedPageID = "work", homePageID = "work",
        )
        val repaired = DikcizProfiles.repairSelection(hidden)
        assertEquals("home", repaired.selectedPageID)
        assertEquals("home", repaired.homePageID)
        // Page removal repairs too.
        val removed = DikcizProfiles.withPageRemoved(
            configuration(
                pages = listOf(page("home")),
                profiles = DikcizProfilesConfiguration(
                    activeProfileId = "all",
                    profiles = listOf(
                        DikcizLayoutProfile(
                            "all", "All", listOf("home", "work"),
                            "work", "work",
                        ),
                    ),
                ),
                selectedPageID = "work", homePageID = "work",
            ),
            "work",
        )
        assertEquals("home", removed.selectedPageID)
        assertEquals("home", removed.homePageID)
    }

    @Test
    fun wifiUnknownIsNotDisconnected() {
        assertNull(DikcizContextModes.wifiConnectedState(false, true, true))
        assertNull(DikcizContextModes.wifiConnectedState(true, true, null))
        assertEquals(
            false, DikcizContextModes.wifiConnectedState(true, false, null),
        )
        assertEquals(
            true, DikcizContextModes.wifiConnectedState(true, true, true),
        )
        assertEquals(
            false, DikcizContextModes.wifiConnectedState(true, true, false),
        )
        // Unknown Wi-Fi: trigger unavailable, never matches
        // connected=false.
        val mode = DikcizContextMode(
            id = "away", title = "Away",
            triggers = listOf(
                DikcizContextTrigger(
                    DikcizContextTriggerKind.WifiConnected,
                    connected = false,
                ),
            ),
            cooldownMinutes = 0,
        )
        val decision = DikcizContextEvaluator.evaluate(
            DikcizContextModesConfiguration(modes = listOf(mode)),
            DikcizContextSnapshot(
                nowMilliseconds = 1_000_000L, minuteOfDay = 720,
                dayOfWeek = 1, wifiConnected = null,
            ),
            DikcizContextModeRuntimeState(),
        )
        assertNull(decision.activateModeId)
        assertTrue(
            decision.unavailableTriggers.any {
                it.contains("wifiConnected")
            },
        )
    }

    @Test
    fun pinRevokeOnDeleteState() {
        val state = DikcizContextModeRuntimeState(
            dndPins = mapOf(
                "night" to "hash1",
                "gesture:mode:night:swipeDown" to "hash2",
                "focus" to "hash3",
            ),
        )
        val revoked = state.withoutPins(
            listOf("night") +
                DikcizToggleDndPins.pinKeysFor("mode:night"),
        )
        assertEquals(mapOf("focus" to "hash3"), revoked.dndPins)
        // No-op revoke returns same state.
        assertEquals(state, state.withoutPins(listOf("missing")))
    }

    @Test
    fun dryRunCellsSafeModeAllowedMutationsBlocked() {
        for (type in listOf("profileSwitch", "contextModeActivate")) {
            val dry = DikcizCommandRegistry.CELLS.single {
                it.type == type && it.predicate["dryRun"] == "true"
            }
            assertTrue("$type dryRun read-only", dry.readOnly)
            assertTrue("$type dryRun safe-mode", dry.safeModeAllowed)
            val real = DikcizCommandRegistry.CELLS.filter {
                it.type == type && it.predicate["dryRun"] != "true"
            }
            assertTrue(real.isNotEmpty())
            assertTrue(
                "$type real blocked in safe mode",
                real.none { it.safeModeAllowed },
            )
        }
    }

    @Test
    fun effectiveGesturesMergeModeOverProfileOverBase() {
        val toggle = DikcizGestureMapping(
            DikcizGestureAction(DikcizGestureActionKind.ToggleDnd),
        )
        val openSearch = DikcizGestureMapping(
            DikcizGestureAction(DikcizGestureActionKind.OpenSearch),
        )
        val config = configuration(
            profiles = DikcizProfilesConfiguration(
                activeProfileId = "focus",
                profiles = listOf(
                    DikcizLayoutProfile(
                        "focus", "Focus", listOf("home", "work"),
                        "home", "home",
                        gestureMappings = mapOf(
                            DikcizGesture.SwipeDown to openSearch,
                            DikcizGesture.DoubleTapEmpty to openSearch,
                        ),
                    ),
                ),
            ),
        ).copy(
            contextModes = DikcizContextModesConfiguration(
                activeModeId = "night",
                modes = listOf(
                    DikcizContextMode(
                        id = "night", title = "Night",
                        gestureMappings = mapOf(
                            DikcizGesture.SwipeDown to toggle,
                        ),
                    ),
                ),
            ),
        )
        val effective = DikcizContextModes.effectiveGestures(config)
        // Mode wins where it maps; profile still applies elsewhere.
        assertEquals(
            DikcizGestureActionKind.ToggleDnd,
            effective.mapping(DikcizGesture.SwipeDown).action.kind,
        )
        assertEquals(
            DikcizGestureActionKind.OpenSearch,
            effective.mapping(DikcizGesture.DoubleTapEmpty).action.kind,
        )
        assertEquals(
            DikcizGestureActionKind.OpenDrawer,
            effective.mapping(DikcizGesture.SwipeUp).action.kind,
        )
    }
}
