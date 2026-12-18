package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.Before

/**
 * T4 launcher depth II: gestures, search providers, layout
 * profiles, context modes, DND mapping, grants (G1) and feed
 * epochs. Pure-logic only.
 */
class DikcizT4Test {
    @Before
    fun installEmptyPolicy() {
        // Policy fails closed unattached; production attaches in
        // Application.onCreate, tests install the empty document.
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
    }

    private fun page(id: String, column: Int = 0, row: Int = 0) =
        HomePage(id, id, PagePosition(column, row), emptyList())

    private fun configuration(
        pages: List<HomePage> = listOf(page("home"), page("work", 1)),
        profiles: DikcizProfilesConfiguration = DikcizProfilesConfiguration(),
        contextModes: DikcizContextModesConfiguration =
            DikcizContextModesConfiguration(),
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
        homePageID = pages.first().id,
        selectedPageID = pages.first().id,
        profiles = profiles,
        contextModes = contextModes,
    )

    private fun access(vararg permissions: String) = DikcizRemoteAccess(
        "aaaaaaaaaaaaaaaa", "test", permissions.toSet(),
    ) { true }

    // ---- gestures ---------------------------------------------------

    @Test
    fun gestureDefaultsPreserveSwipeUpDrawer() {
        val configuration = DikcizGesturesConfiguration()
        assertEquals(
            DikcizGestureActionKind.OpenDrawer,
            configuration.mapping(DikcizGesture.SwipeUp).action.kind,
        )
        for (gesture in DikcizGesture.entries) {
            if (gesture != DikcizGesture.SwipeUp) {
                assertEquals(
                    DikcizGestureActionKind.None,
                    configuration.mapping(gesture).action.kind,
                )
            }
        }
    }

    @Test
    fun gesturePatchRoundTripAndClear() {
        val patched = DikcizGesturesCodec.applyPatch(
            DikcizGesturesConfiguration(),
            JSONObject().put(
                "mappings",
                JSONObject()
                    .put(
                        "doubleTapEmpty",
                        JSONObject().put("kind", "openSearch"),
                    )
                    .put(
                        "swipeLeft",
                        JSONObject()
                            .put("kind", "selectPage")
                            .put("pageId", "work")
                            .put("edgeOnly", false),
                    ),
            ),
            "patch",
        )
        assertEquals(
            DikcizGestureActionKind.OpenSearch,
            patched.mapping(DikcizGesture.DoubleTapEmpty).action.kind,
        )
        assertFalse(patched.mapping(DikcizGesture.SwipeLeft).edgeOnly)
        val cleared = DikcizGesturesCodec.applyPatch(
            patched,
            JSONObject().put(
                "mappings",
                JSONObject().put("doubleTapEmpty", JSONObject.NULL),
            ),
            "patch",
        )
        assertEquals(
            DikcizGestureActionKind.None,
            cleared.mapping(DikcizGesture.DoubleTapEmpty).action.kind,
        )
        try {
            DikcizGesturesCodec.applyPatch(
                DikcizGesturesConfiguration(),
                JSONObject().put(
                    "mappings",
                    JSONObject().put(
                        "swipeUp",
                        JSONObject().put("kind", "launchApp"),
                    ),
                ),
                "patch",
            )
            fail("launchApp without component must fail")
        } catch (expected: HomeConfigException) {
            // expected
        }
    }

    @Test
    fun gesturePrecedencePagingDockCardsWidgetKeyguard() {
        val configuration = DikcizGesturesCodec.applyPatch(
            DikcizGesturesConfiguration(),
            JSONObject().put(
                "mappings",
                JSONObject()
                    .put(
                        "swipeLeft",
                        JSONObject().put("kind", "openSearch"),
                    )
                    .put(
                        "doubleTapEmpty",
                        JSONObject().put("kind", "openSearch"),
                    )
                    .put(
                        "longPressEmpty",
                        JSONObject().put("kind", "toggleDnd"),
                    ),
            ),
            "patch",
        )
        fun resolve(
            gesture: DikcizGesture,
            context: DikcizGestureContext,
        ) = DikcizGesturePrecedence.resolve(gesture, configuration, context)

        // Edge-only horizontal swipe yields to paging.
        assertTrue(
            resolve(
                DikcizGesture.SwipeLeft,
                DikcizGestureContext(hasPageToRight = true),
            ) is DikcizGestureDecision.Paging,
        )
        assertTrue(
            resolve(
                DikcizGesture.SwipeLeft,
                DikcizGestureContext(hasPageToRight = false),
            ) is DikcizGestureDecision.Fire,
        )
        // Dock swipe-up is the drawer handle; cards/chrome own
        // their touches.
        assertTrue(
            resolve(
                DikcizGesture.SwipeUp,
                DikcizGestureContext(startOnDock = true),
            ) is DikcizGestureDecision.Fire,
        )
        for (context in listOf(
            DikcizGestureContext(startOnCards = true),
            DikcizGestureContext(startOnChrome = true),
        )) {
            assertTrue(
                resolve(DikcizGesture.SwipeUp, context)
                    is DikcizGestureDecision.Ignore,
            )
        }
        // Widget owns touches except bottom-zone swipe-up.
        assertTrue(
            resolve(
                DikcizGesture.SwipeUp,
                DikcizGestureContext(startOnWidget = true),
            ) is DikcizGestureDecision.Ignore,
        )
        assertTrue(
            resolve(
                DikcizGesture.SwipeUp,
                DikcizGestureContext(
                    startOnWidget = true, startInBottomZone = true,
                ),
            ) is DikcizGestureDecision.Fire,
        )
        // Empty-space gestures require empty space.
        assertTrue(
            resolve(
                DikcizGesture.DoubleTapEmpty,
                DikcizGestureContext(startOnWidget = true),
            ) is DikcizGestureDecision.Ignore,
        )
        assertTrue(
            resolve(DikcizGesture.DoubleTapEmpty, DikcizGestureContext())
                is DikcizGestureDecision.Fire,
        )
        // Presence safety: keyguard/drawer/dialog/safe/editing refuse.
        for (context in listOf(
            DikcizGestureContext(keyguardLocked = true),
            DikcizGestureContext(drawerOpen = true),
            DikcizGestureContext(dialogOpen = true),
            DikcizGestureContext(safeMode = true),
            DikcizGestureContext(editing = true),
        )) {
            assertTrue(
                resolve(DikcizGesture.SwipeUp, context)
                    is DikcizGestureDecision.Ignore,
            )
            assertTrue(
                resolve(DikcizGesture.LongPressEmpty, context)
                    is DikcizGestureDecision.Ignore,
            )
        }
    }

    // ---- search providers -------------------------------------------

    @Test
    fun searchRankingTiersAndProviderOrder() {
        fun result(
            title: String,
            tier: Int,
            score: Double = 0.0,
            order: Int = 0,
        ) = DikcizSearchResult(
            "apps", DikcizSearchProviderKind.Apps, title, title, "",
            tier, score, order,
        )
        val ranked = DikcizSearchRanking.rank(
            listOf(
                result("substring", 3, score = 100.0),
                result("exact", 0),
                result("prefix-low", 1, score = 1.0),
                result("prefix-high", 1, score = 50.0),
                result("web", 5, score = 1000.0),
            ),
        )
        assertEquals(
            listOf("exact", "prefix-high", "prefix-low", "substring", "web"),
            ranked.map { it.title },
        )
        assertEquals(
            0, DikcizSearchRanking.tier("maps", "Maps"),
        )
        assertEquals(
            1, DikcizSearchRanking.tier("map", "Maps"),
        )
        assertEquals(
            2,
            DikcizSearchRanking.tier(
                "nav", "Maps", aliases = listOf("navigation"),
            ),
        )
        assertNull(DikcizSearchRanking.tier("zzz", "Maps"))
    }

    @Test
    fun searchProviderDefaultsAndPrivacyClasses() {
        val providers = DikcizSearchProvidersConfiguration().providers
        val byKind = providers.associateBy { it.kind }
        assertTrue(byKind.getValue(DikcizSearchProviderKind.Apps).enabled)
        assertFalse(byKind.getValue(DikcizSearchProviderKind.Contacts).enabled)
        assertFalse(byKind.getValue(DikcizSearchProviderKind.Files).enabled)
        assertEquals(
            "localOnlySensitive",
            DikcizSearchProviderKind.Contacts.privacyClass,
        )
        assertEquals(
            "queryLeavesDeviceOnExecute",
            DikcizSearchProviderKind.Web.privacyClass,
        )
        assertEquals(
            "onExecuteOnly",
            DikcizSearchProviderKind.Web.dataLeavesDevice,
        )
        assertEquals(
            "never", DikcizSearchProviderKind.Apps.dataLeavesDevice,
        )
    }

    @Test
    fun customActionValidationRejectsDangerousIntents() {
        fun action(data: String?) = DikcizCustomSearchAction(
            id = "call-home", title = "Call home",
            intentAction = "android.intent.action.DIAL", data = data,
        )
        DikcizSearchProviders.validateCustomAction(
            action("tel:+12025550123"), "action",
        )
        for (bad in listOf(
            "content://com.example/data",
            "file:///sdcard/secret",
            "javascript:alert(1)",
        )) {
            try {
                DikcizSearchProviders.validateCustomAction(action(bad), "a")
                fail("data $bad must be rejected")
            } catch (expected: HomeConfigException) {
                // expected
            }
        }
        // Public projection never carries the intent payload.
        val public = action("tel:+12025550123").toPublicJson()
        assertFalse(public.has("intentAction"))
        assertFalse(public.has("data"))
    }

    @Test
    fun searchPatchKeepsPrivateStateOutOfConfig() {
        val result = DikcizSearchProvidersCodec.applyPatch(
            DikcizSearchProvidersConfiguration(),
            DikcizSearchProviderPrivateState(),
            JSONObject()
                .put(
                    "customActions",
                    JSONArray().put(
                        JSONObject()
                            .put("id", "call-home")
                            .put("title", "Call home")
                            .put(
                                "intentAction",
                                "android.intent.action.DIAL",
                            )
                            .put("data", "tel:+12025550123"),
                    ),
                )
                .put("fileRoots", JSONArray(listOf("/sdcard/Documents"))),
            "patch",
        )
        val configJson = with(DikcizSearchProvidersCodec) {
            result.configuration.toJson()
        }.toString()
        assertFalse(configJson.contains("tel:"))
        assertFalse(configJson.contains("/sdcard/Documents"))
        assertEquals(
            listOf("/sdcard/Documents"), result.privateState?.fileRoots,
        )
    }

    // ---- profiles -----------------------------------------------------

    @Test
    fun implicitProfileAndMaterialization() {
        val base = configuration()
        assertFalse(base.profiles.materialized)
        assertEquals("default", DikcizProfiles.activeProfile(base).id)
        assertEquals(
            listOf("home", "work"),
            DikcizProfiles.visiblePages(base).map { it.id },
        )
        val patched = DikcizProfilesCodec.applyPatch(
            base,
            JSONObject().put(
                "saveCurrentAs",
                JSONObject().put("id", "desk").put("title", "Desk"),
            ),
            "patch",
        )
        assertTrue(patched.materialized)
        assertEquals(
            setOf("default", "desk"), patched.profiles.map { it.id }.toSet(),
        )
    }

    @Test
    fun profileSwitchDiffAndVisiblePages() {
        val profiles = DikcizProfilesConfiguration(
            activeProfileId = "all",
            profiles = listOf(
                DikcizLayoutProfile(
                    "all", "All", listOf("home", "work"), "home", "home",
                ),
                DikcizLayoutProfile(
                    "focus", "Focus", listOf("work"), "work", "work",
                    themeId = "dark",
                ),
            ),
        )
        val base = configuration(profiles = profiles)
        val diff = DikcizProfiles.switchDiff(base, "focus")
        assertEquals("all", diff?.getString("fromProfileId"))
        assertEquals("work", diff?.getString("toSelectedPageId"))
        val switched = DikcizProfiles.applySwitch(base, "focus")
        assertEquals("work", switched?.selectedPageID)
        assertEquals("dark", switched?.selectedThemeID)
        assertEquals(
            listOf("work"),
            DikcizProfiles.visiblePages(switched!!).map { it.id },
        )
        assertNull(DikcizProfiles.applySwitch(base, "missing"))
    }

    @Test
    fun profileDeleteActiveRejectedAndUnassignedReported() {
        val profiles = DikcizProfilesConfiguration(
            activeProfileId = "all",
            profiles = listOf(
                DikcizLayoutProfile(
                    "all", "All", listOf("home"), "home", "home",
                ),
                DikcizLayoutProfile(
                    "focus", "Focus", listOf("work"), "work", "work",
                ),
            ),
        )
        val base = configuration(
            pages = listOf(page("home"), page("work", 1), page("extra", 2)),
            profiles = profiles,
        )
        assertEquals(listOf("extra"), DikcizProfiles.unassignedPageIds(base))
        try {
            DikcizProfilesCodec.applyPatch(
                base,
                JSONObject().put("delete", JSONArray(listOf("all"))),
                "patch",
            )
            fail("deleting active profile must fail")
        } catch (expected: HomeConfigException) {
            // expected
        }
        val ok = DikcizProfilesCodec.applyPatch(
            base,
            JSONObject()
                .put("delete", JSONArray(listOf("all")))
                .put("activeProfileId", "focus"),
            "patch",
        )
        assertEquals("focus", ok.activeProfileId)
    }

    @Test
    fun pageAddRemoveRepairsProfiles() {
        val profiles = DikcizProfilesConfiguration(
            activeProfileId = "all",
            profiles = listOf(
                DikcizLayoutProfile(
                    "all", "All", listOf("home", "work"), "home", "work",
                ),
            ),
        )
        val base = configuration(profiles = profiles)
        val added = DikcizProfiles.withPageAddedToActiveProfile(
            base.copy(pages = base.pages + page("new", 2)), "new",
        )
        assertTrue(
            "new" in DikcizProfiles.activeProfile(added).pageIds,
        )
        val removed = DikcizProfiles.withPageRemoved(
            base.copy(pages = listOf(page("home"))), "work",
        )
        val profile = DikcizProfiles.activeProfile(removed)
        assertEquals(listOf("home"), profile.pageIds)
        assertEquals("home", profile.selectedPageId)
        assertEquals("home", profile.homePageId)
    }

    // ---- context modes ------------------------------------------------

    private fun snapshot(
        now: Long = 1_000_000L,
        minute: Int = 12 * 60,
        day: Int = 1,
        battery: Int? = 80,
        charging: Boolean? = false,
        wifi: Boolean? = true,
        ssid: String? = null,
    ) = DikcizContextSnapshot(
        nowMilliseconds = now, minuteOfDay = minute, dayOfWeek = day,
        batteryPercent = battery, charging = charging,
        wifiConnected = wifi, wifiSsid = ssid,
    )

    @Test
    fun contextTimeWindowOvernightAndDays() {
        val mode = DikcizContextMode(
            id = "night", title = "Night",
            triggers = listOf(
                DikcizContextTrigger(
                    DikcizContextTriggerKind.TimeWindow,
                    startMinute = 22 * 60, endMinute = 7 * 60,
                ),
            ),
            cooldownMinutes = 0,
        )
        val config = DikcizContextModesConfiguration(modes = listOf(mode))
        val state = DikcizContextModeRuntimeState()
        assertEquals(
            "night",
            DikcizContextEvaluator.evaluate(
                config, snapshot(minute = 23 * 60), state,
            ).activateModeId,
        )
        assertEquals(
            "night",
            DikcizContextEvaluator.evaluate(
                config, snapshot(minute = 6 * 60), state,
            ).activateModeId,
        )
        assertNull(
            DikcizContextEvaluator.evaluate(
                config, snapshot(minute = 12 * 60), state,
            ).activateModeId,
        )
    }

    @Test
    fun contextBatteryHysteresisCooldownDwellManualOverride() {
        val mode = DikcizContextMode(
            id = "saver", title = "Saver",
            triggers = listOf(
                DikcizContextTrigger(
                    DikcizContextTriggerKind.BatteryBelow, percent = 20,
                ),
            ),
            cooldownMinutes = 5, dwellMinutes = 10,
        )
        val inactive = DikcizContextModesConfiguration(modes = listOf(mode))
        val active = inactive.copy(activeModeId = "saver")
        val now = 10_000_000L
        // Below threshold activates (no prior switch).
        assertEquals(
            "saver",
            DikcizContextEvaluator.evaluate(
                inactive, snapshot(now = now, battery = 15),
                DikcizContextModeRuntimeState(),
            ).activateModeId,
        )
        // Cooldown blocks a switch right after the last one.
        assertEquals(
            "cooldown",
            DikcizContextEvaluator.evaluate(
                inactive, snapshot(now = now, battery = 15),
                DikcizContextModeRuntimeState(
                    lastAutoSwitchMilliseconds = now - 60_000,
                ),
            ).reason,
        )
        // Hysteresis: 23% is above 20 but inside the 5-point band,
        // so an auto-active mode stays.
        val autoState = DikcizContextModeRuntimeState(
            autoActivatedModeId = "saver",
            lastAutoSwitchMilliseconds = now - 3_600_000,
        )
        assertEquals(
            "already_active",
            DikcizContextEvaluator.evaluate(
                active, snapshot(now = now, battery = 23), autoState,
            ).reason,
        )
        // 30% clears; dwell starts, then deactivates after dwell.
        val dwellStart = DikcizContextEvaluator.evaluate(
            active, snapshot(now = now, battery = 30), autoState,
        )
        assertEquals("dwell_started", dwellStart.reason)
        assertEquals(now, dwellStart.triggerFalseSinceMilliseconds)
        val afterDwell = DikcizContextEvaluator.evaluate(
            active, snapshot(now = now + 11 * 60_000, battery = 30),
            autoState.copy(triggerFalseSinceMilliseconds = now),
        )
        assertTrue(afterDwell.deactivate)
        // Manual override blocks trigger switching.
        assertEquals(
            "manual_override",
            DikcizContextEvaluator.evaluate(
                inactive, snapshot(now = now, battery = 15),
                DikcizContextModeRuntimeState(
                    manualOverrideUntilMilliseconds = now + 60_000,
                ),
            ).reason,
        )
        // Manually activated mode does not auto-deactivate.
        assertEquals(
            "no_match",
            DikcizContextEvaluator.evaluate(
                active, snapshot(now = now, battery = 90),
                DikcizContextModeRuntimeState(),
            ).reason,
        )
    }

    @Test
    fun contextUnavailableTriggersReported() {
        val mode = DikcizContextMode(
            id = "home", title = "Home",
            triggers = listOf(
                DikcizContextTrigger(
                    DikcizContextTriggerKind.WifiSsid, ssid = "HomeNet",
                ),
                DikcizContextTrigger(
                    DikcizContextTriggerKind.LocationRadius,
                    latitude = 47.0, longitude = -122.0,
                    radiusMeters = 200,
                ),
            ),
            cooldownMinutes = 0,
        )
        val decision = DikcizContextEvaluator.evaluate(
            DikcizContextModesConfiguration(modes = listOf(mode)),
            snapshot(ssid = null),
            DikcizContextModeRuntimeState(),
        )
        assertNull(decision.activateModeId)
        assertTrue(
            decision.unavailableTriggers.any { it.contains("wifiSsid") },
        )
        assertTrue(
            decision.unavailableTriggers.any {
                it.contains("locationRadius")
            },
        )
    }

    @Test
    fun dndFilterMapping() {
        assertEquals(
            DikcizDndFilter.Priority,
            DikcizDndFilter.fromPersistedValue("priority"),
        )
        assertNull(DikcizDndFilter.fromPersistedValue("bogus"))
        for (filter in DikcizDndFilter.entries) {
            assertEquals(
                filter,
                DikcizDndFilter.fromAndroidValue(filter.androidValue),
            )
        }
    }

    // ---- grants / registry / feed epochs (G1) -------------------------

    @Test
    fun t4CommandsDeniedToWidgetsAndCustomApps() {
        val t4Types = listOf(
            "gesturesGet", "gesturesUpdate", "searchProvidersGet",
            "searchProvidersUpdate", "searchProvidersQuery",
            "searchProviderExecute", "profilesList", "profileSwitch",
            "profilesUpdate", "contextModesGet", "contextModesUpdate",
            "contextModeActivate", "dndGet", "dndSet",
        )
        for (type in t4Types) {
            val cells = DikcizCommandRegistry.CELLS.filter { it.type == type }
            assertTrue("$type has cells", cells.isNotEmpty())
            for (cell in cells) {
                assertFalse("$type widget", cell.widgetAllowed)
                assertFalse("$type customApp", cell.customAppAllowed)
            }
        }
        // Reads safe-mode allowed; mutations/execute/query not.
        fun safe(type: String) = DikcizCommandRegistry.CELLS
            .filter { it.type == type }.all { it.safeModeAllowed }
        for (type in listOf(
            "gesturesGet", "searchProvidersGet", "profilesList",
            "contextModesGet", "dndGet",
        )) {
            assertTrue("$type safe", safe(type))
        }
        for (type in listOf(
            "gesturesUpdate", "searchProvidersQuery",
            "searchProviderExecute", "profilesUpdate", "dndSet",
        )) {
            assertFalse("$type not safe", safe(type))
        }
        // dryRun selector cells are read-only.
        val dryRun = DikcizCommandRegistry.CELLS.single {
            it.type == "profileSwitch" &&
                it.predicate["dryRun"] == "true"
        }
        assertTrue(dryRun.readOnly)
    }

    @Test
    fun existingBundlesGainNoT4Tools() {
        val t4Tools = listOf(
            "gesturesGet", "gesturesUpdate", "searchProvidersGet",
            "searchProvidersUpdate", "searchProvidersQuery",
            "searchProviderExecute", "profilesList", "profileSwitch",
            "profilesUpdate", "contextModesGet", "contextModesUpdate",
            "contextModeActivate", "dndGet", "dndSet",
        )
        for (bundle in listOf(
            "launcher.read", "launcher.read.v2", "launcher.read.v3",
            "launcher.edit", "launcher.edit.v2", "launcher.edit.v3",
            "launcher.edit.v4", "device.read", "device.control",
            "apps.read.v3",
        )) {
            val holder = access(bundle)
            for (type in t4Tools) {
                assertFalse(
                    "$bundle must not permit $type",
                    DikcizRemotePolicy.permits(holder, type, JSONObject()),
                )
            }
        }
        // New bundles permit their reads/edits but never query,
        // execute or DND set.
        val reader = access("launcher.read.v4")
        assertTrue(DikcizRemotePolicy.permits(reader, "gesturesGet", null))
        assertFalse(
            DikcizRemotePolicy.permits(reader, "gesturesUpdate", null),
        )
        val editor = access("launcher.edit.v5")
        assertTrue(
            DikcizRemotePolicy.permits(editor, "profileSwitch", null),
        )
        for (type in listOf(
            "searchProvidersQuery", "searchProviderExecute", "dndSet",
            "dndGet",
        )) {
            assertFalse(
                "edit.v5 must not permit $type",
                DikcizRemotePolicy.permits(editor, type, JSONObject()),
            )
        }
        val deviceReader = access("device.read.v2")
        assertTrue(DikcizRemotePolicy.permits(deviceReader, "dndGet", null))
        assertFalse(
            DikcizRemotePolicy.permits(deviceReader, "dndSet", null),
        )
    }

    @Test
    fun scriptBucketsAreDedicated() {
        val legacy = DikcizActor.script(
            "legacy",
            setOf("commandLauncher", "commandDeviceControl"),
        )
        for (type in listOf(
            "gesturesGet", "profilesList", "contextModesGet", "dndGet",
            "dndSet", "searchProvidersQuery",
        )) {
            assertFalse(
                "legacy script must not run $type",
                DikcizActorPipeline.allowsCommand(legacy, type, JSONObject()),
            )
        }
        val granted = DikcizActor.script(
            "t4", setOf("commandProfiles", "commandDnd"),
        )
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                granted, "profilesList", JSONObject(),
            ),
        )
        assertTrue(
            DikcizActorPipeline.allowsCommand(
                granted, "dndSet",
                JSONObject().put("filter", "priority"),
            ),
        )
        assertFalse(
            DikcizActorPipeline.allowsCommand(
                granted, "gesturesGet", JSONObject(),
            ),
        )
    }

    @Test
    fun feedEpochsDoNotWiden() {
        val profile = "profileChanged"
        val mode = "contextModeChanged"
        val config = "configChanged"
        // Legacy epoch: no T2/T4 journal-always types.
        assertFalse(
            DikcizEventJournal.matchesName(
                DikcizEventJournal.FeedAccess.Legacy, profile, emptySet()
            ),
        )
        assertFalse(
            DikcizEventJournal.matchesName(
                DikcizEventJournal.FeedAccess.Legacy, config, emptySet()
            ),
        )
        // T2 epoch: config yes, T4 no.
        assertTrue(
            DikcizEventJournal.matchesName(
                DikcizEventJournal.FeedAccess.ChangeFeedOnly, config, emptySet()
            ),
        )
        assertFalse(
            DikcizEventJournal.matchesName(
                DikcizEventJournal.FeedAccess.ChangeFeedOnly, profile, emptySet()
            ),
        )
        assertFalse(
            DikcizEventJournal.matchesName(
                DikcizEventJournal.FeedAccess.FullV2, mode, emptySet()
            ),
        )
        // T4 epoch: T2 + T4 yes.
        assertTrue(
            DikcizEventJournal.matchesName(
                DikcizEventJournal.FeedAccess.ChangeFeedV3Only, profile, emptySet()
            ),
        )
        assertTrue(
            DikcizEventJournal.matchesName(
                DikcizEventJournal.FeedAccess.ChangeFeedV3Only, config, emptySet()
            ),
        )
    }

    @Test
    fun rulePolicyGrantsComputedFromCommands() {
        val rule = JSONObject().put(
            "commands",
            JSONArray()
                .put(
                    JSONObject().put("type", "profileSwitch")
                        .put("profileId", "focus"),
                )
                .put(
                    JSONObject().put("type", "speechSpeak")
                        .put("text", "hi"),
                )
                .put(
                    JSONObject().put("type", "selectPage")
                        .put("pageId", "home"),
                ),
        )
        assertEquals(
            setOf(
                DikcizAutomationActionCapability.CommandProfiles,
                DikcizAutomationActionCapability.CommandDeviceControl,
            ),
            DikcizAutomationRules.policyGrants(rule),
        )
    }
}
