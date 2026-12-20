package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drawer search + gesture map contract: fzf-style fuzzy app
 * search with smart case, and the 2x2 gesture model (canvas
 * swipes page; drawer swipe-up only from dock / bottom edge).
 */
class DikcizDrawerSearchGestureTest {
    // ---- fuzzy matching -------------------------------------------

    @Test
    fun geminiVariantsMatchAsSubsequences() {
        for (query in listOf(
            "gem", "gmi", "gmn", "gemini", "emi", "gii", "g",
            // 0.58 typo tolerance: one extra letter still matches.
            "geminii",
        )) {
            assertNotNull(
                "$query should match Gemini",
                DikcizFuzzySearch.score(query, "Gemini"),
            )
        }
        for (query in listOf("xyz", "gemx", "img")) {
            assertNull(
                "$query should not match Gemini",
                DikcizFuzzySearch.score(query, "Gemini"),
            )
        }
    }

    @Test
    fun softSmartCaseAutoCapNeutralAndAcronymBonus() {
        // Soft smart-case (SEARCH-RANKING-PLAN.md section 4.3)
        // replaces hard fzf case rejection: matching always
        // case-folds, a single leading uppercase (mobile
        // auto-capitalization) is neutral, and multi-uppercase
        // acronym intent earns +3 per uppercase hit / -3 per
        // uppercase-to-lowercase alignment.
        assertEquals(85, DikcizFuzzySearch.score("GEM", "GEMINI"))
        assertEquals(73, DikcizFuzzySearch.score("GEM", "Gemini"))
        assertEquals(
            83, DikcizFuzzySearch.score("AGV", "AdGuard VPN"),
        )
        assertEquals(65, DikcizFuzzySearch.score("AGV", "Agave"))
        assertEquals(
            61, DikcizFuzzySearch.score("GM", "Google Maps"),
        )
        assertEquals(56, DikcizFuzzySearch.score("GM", "Gmail"))
        // Auto-cap neutrality: one leading uppercase scores the
        // same against uppercase and lowercase targets.
        assertEquals(76, DikcizFuzzySearch.score("Gem", "Gemini"))
        assertEquals(76, DikcizFuzzySearch.score("Gem", "gemini"))
        assertNotNull(DikcizFuzzySearch.score("gem", "Gemini"))
        assertNotNull(DikcizFuzzySearch.score("gem", "GEMINI"))
        assertNotNull(DikcizFuzzySearch.score("gEm", "Gemini"))
        assertNotNull(DikcizFuzzySearch.score("YT", "YouTube"))
        assertNotNull(DikcizFuzzySearch.score("yt", "YouTube"))
    }

    @Test
    fun consecutiveAndBoundaryMatchesOutrankScattered() {
        val gem = DikcizFuzzySearch.score("gem", "Gemini")!!
        val gmi = DikcizFuzzySearch.score("gmi", "Gemini")!!
        val gmn = DikcizFuzzySearch.score("gmn", "Gemini")!!
        assertTrue("gem $gem > gmi $gmi", gem > gmi)
        assertTrue("gmi $gmi > gmn $gmn", gmi > gmn)
        // Word boundary: the M of Maps beats a mid-word m.
        assertTrue(
            DikcizFuzzySearch.score("gm", "Google Maps")!! >
                DikcizFuzzySearch.score("gm", "Sigma")!!,
        )
        // CamelCase hump: Y + T in YouTube beats Y..t in Yeti.
        assertTrue(
            DikcizFuzzySearch.score("yt", "YouTube")!! >
                DikcizFuzzySearch.score("yt", "Yeti")!!,
        )
        // Start-of-string beats mid-word substring.
        assertTrue(
            DikcizFuzzySearch.score("cam", "Camera")!! >
                DikcizFuzzySearch.score("cam", "Scam Shield")!!,
        )
    }

    @Test
    fun multiTermQueriesRequireEveryTerm() {
        assertNotNull(DikcizFuzzySearch.score("goo maps", "Google Maps"))
        assertNotNull(DikcizFuzzySearch.score("gmaps", "Google Maps"))
        assertNull(DikcizFuzzySearch.score("goo zzz", "Google Maps"))
        assertEquals(0, DikcizFuzzySearch.score("", "Gemini"))
        assertEquals(0, DikcizFuzzySearch.score("  ", "Gemini"))
        assertTrue(DikcizFuzzySearch.matches("", "Gemini"))
    }

    @Test
    fun appScoreExactAndPackageHandicap() {
        // Exact label beats a prefix match.
        assertTrue(
            DikcizFuzzySearch.appScore("cam", "Cam", "com.cam")!! >
                DikcizFuzzySearch.appScore("cam", "Camera", "com.camera")!!,
        )
        // A label substring beats a package-only match.
        assertTrue(
            DikcizFuzzySearch.appScore("cam", "Scam Shield", "com.scam")!! >
                DikcizFuzzySearch.appScore("cam", "Photos", "com.cam.photos")!!,
        )
        // Package fallback still matches when the label does not.
        assertNotNull(
            DikcizFuzzySearch.appScore("gmn", "Assistant", "com.google.gemini"),
        )
        assertNull(
            DikcizFuzzySearch.appScore("zzz", "Assistant", "com.google.gemini"),
        )
    }

    @Test
    fun exactScoresAndPreparedQueryEquivalence() {
        // Exact pins: the per-keystroke path precompiles its
        // regexes and hoists the query split/fold into
        // PreparedQuery; scores must stay bit-identical.
        assertEquals(76, DikcizFuzzySearch.score("gem", "Gemini"))
        assertEquals(
            163,
            DikcizFuzzySearch.score("goo maps", "Google Maps"),
        )
        // Whitespace runs/tabs split into the same terms.
        assertEquals(
            163,
            DikcizFuzzySearch.score("goo  maps", "Google Maps"),
        )
        assertEquals(
            163,
            DikcizFuzzySearch.score("goo\tmaps", "Google Maps"),
        )
        assertEquals(
            108,
            DikcizFuzzySearch.appScore("cam", "Cam", "com.cam"),
        )
        assertEquals(
            0,
            DikcizFuzzySearch.appScore("", "Cam", "com.cam"),
        )
        // PreparedQuery reused across targets (direct,
        // fallback, miss, empty) matches the one-shot calls.
        val prepared = DikcizFuzzySearch.PreparedQuery("cafe")
        assertEquals(88, prepared.score("Café"))
        assertEquals(
            DikcizFuzzySearch.score("cafe", "Cafeteria"),
            prepared.score("Cafeteria"),
        )
        assertNull(prepared.score("Photos"))
        assertEquals(
            DikcizFuzzySearch.appScore("cafe", "Café", "com.cafe"),
            prepared.appScore("Café", "com.cafe"),
        )
        val empty = DikcizFuzzySearch.PreparedQuery("  ")
        assertEquals(0, empty.score("Gemini"))
        assertEquals(
            DikcizFuzzySearch.appScore("  ", "Cam", "com.cam"),
            empty.appScore("Cam", "com.cam"),
        )
    }

    @Test
    fun rankingScoreThenPinThenFrecency() {
        data class App(val label: String, val pkg: String)
        val apps = listOf(
            App("Gemini", "com.gemini"),
            App("Gem", "com.gem"),
            App("Google Meet", "com.meet"),
            App("Settings", "com.settings"),
        )
        val ranked = DikcizFrecencyScoring.rankSearchBy(
            apps.filter {
                DikcizFuzzySearch.matches("gem", it.label, it.pkg)
            },
            "gem",
            label = { it.label },
            packageName = { it.pkg },
            component = { "${it.pkg}/.Main" },
            // Frecency must not bury the exact/prefix matches.
            score = { if (it.pkg == "com.meet") 100.0 else 0.0 },
        )
        assertEquals(
            listOf("com.gem", "com.gemini", "com.meet"),
            ranked.map { it.pkg },
        )
        // Equal fuzzy scores: pin first, then frecency.
        val tied = listOf(App("Camera", "com.camera"), App("Camcorder", "com.camcorder"))
        val pinFirst = DikcizFrecencyScoring.rankSearchBy(
            tied, "cam",
            label = { it.label },
            packageName = { it.pkg },
            component = { "${it.pkg}/.Main" },
            score = { if (it.pkg == "com.camcorder") 100.0 else 0.0 },
            pinIndex = { if (it.pkg == "com.camera") 0 else null },
        )
        assertEquals("com.camera", pinFirst.first().pkg)
        val frecencyFirst = DikcizFrecencyScoring.rankSearchBy(
            tied, "cam",
            label = { it.label },
            packageName = { it.pkg },
            component = { "${it.pkg}/.Main" },
            score = { if (it.pkg == "com.camcorder") 100.0 else 0.0 },
        )
        assertEquals("com.camcorder", frecencyFirst.first().pkg)
    }

    // ---- gesture map ----------------------------------------------

    private fun resolve(
        gesture: DikcizGesture,
        context: DikcizGestureContext,
        configuration: DikcizGesturesConfiguration =
            DikcizGesturesConfiguration(),
    ) = DikcizGesturePrecedence.resolve(gesture, configuration, context)

    private fun assertDrawer(decision: DikcizGestureDecision) {
        assertTrue(decision is DikcizGestureDecision.Fire)
        assertEquals(
            DikcizGestureActionKind.OpenDrawer,
            (decision as DikcizGestureDecision.Fire).action.kind,
        )
    }

    @Test
    fun canvasSwipesPageInBothAxes() {
        // Horizontal = column, vertical = row, neighbour exists.
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Right),
            resolve(
                DikcizGesture.SwipeLeft,
                DikcizGestureContext(hasPageToRight = true),
            ),
        )
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Left),
            resolve(
                DikcizGesture.SwipeRight,
                DikcizGestureContext(hasPageToLeft = true),
            ),
        )
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Down),
            resolve(
                DikcizGesture.SwipeUp,
                DikcizGestureContext(hasPageBelow = true),
            ),
        )
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Up),
            resolve(
                DikcizGesture.SwipeDown,
                DikcizGestureContext(hasPageAbove = true),
            ),
        )
        // Widgets/tiles cover the canvas; paging still wins there.
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Down),
            resolve(
                DikcizGesture.SwipeUp,
                DikcizGestureContext(
                    startOnWidget = true, hasPageBelow = true,
                ),
            ),
        )
    }

    @Test
    fun canvasSwipeUpNeverOpensDrawer() {
        // No page below: falls through to nothing, not the drawer.
        assertTrue(
            resolve(DikcizGesture.SwipeUp, DikcizGestureContext())
                is DikcizGestureDecision.Ignore,
        )
        assertTrue(
            resolve(
                DikcizGesture.SwipeUp,
                DikcizGestureContext(startOnWidget = true),
            ) is DikcizGestureDecision.Ignore,
        )
        // Other canvas directions with no neighbour and no mapping.
        for (gesture in listOf(
            DikcizGesture.SwipeDown,
            DikcizGesture.SwipeLeft,
            DikcizGesture.SwipeRight,
        )) {
            assertTrue(
                resolve(gesture, DikcizGestureContext())
                    is DikcizGestureDecision.Ignore,
            )
        }
    }

    @Test
    fun dockSwipeUpOpensDrawerOtherDockGesturesIgnored() {
        // Even with a page below: dock swipe-up is the drawer,
        // never row paging.
        assertDrawer(
            resolve(
                DikcizGesture.SwipeUp,
                DikcizGestureContext(
                    startOnDock = true, hasPageBelow = true,
                ),
            ),
        )
        assertDrawer(
            resolve(
                DikcizGesture.SwipeUp,
                DikcizGestureContext(startOnDock = true),
            ),
        )
        for (gesture in listOf(
            DikcizGesture.SwipeDown,
            DikcizGesture.SwipeLeft,
            DikcizGesture.SwipeRight,
            DikcizGesture.DoubleTapEmpty,
            DikcizGesture.LongPressEmpty,
            DikcizGesture.TwoFingerSwipeUp,
        )) {
            assertTrue(
                "$gesture on dock",
                resolve(
                    gesture,
                    DikcizGestureContext(
                        startOnDock = true,
                        hasPageAbove = true,
                        hasPageToLeft = true,
                        hasPageToRight = true,
                    ),
                ) is DikcizGestureDecision.Ignore,
            )
        }
        // An explicit swipeUp remap is honoured from the dock;
        // mapping it to none disables the dock drawer swipe.
        val remapped = DikcizGesturesConfiguration(
            mapOf(
                DikcizGesture.SwipeUp to DikcizGestureMapping(
                    DikcizGestureAction(DikcizGestureActionKind.OpenSearch),
                ),
            ),
        )
        val decision = resolve(
            DikcizGesture.SwipeUp,
            DikcizGestureContext(startOnDock = true),
            remapped,
        )
        assertTrue(decision is DikcizGestureDecision.Fire)
        assertEquals(
            DikcizGestureActionKind.OpenSearch,
            (decision as DikcizGestureDecision.Fire).action.kind,
        )
        val disabled = DikcizGesturesConfiguration(
            mapOf(
                DikcizGesture.SwipeUp to
                    DikcizGestureMapping(DikcizGestureAction.NONE),
            ),
        )
        assertTrue(
            resolve(
                DikcizGesture.SwipeUp,
                DikcizGestureContext(startOnDock = true),
                disabled,
            ) is DikcizGestureDecision.Ignore,
        )
    }

    @Test
    fun bottomEdgeSwipeUpOpensDrawer() {
        // Empty canvas, widget, and bottom chrome starts; a page
        // below does not turn the bottom band into row paging.
        for (context in listOf(
            DikcizGestureContext(
                startInBottomZone = true, hasPageBelow = true,
            ),
            DikcizGestureContext(
                startOnWidget = true,
                startInBottomZone = true,
                hasPageBelow = true,
            ),
            DikcizGestureContext(
                startOnChrome = true,
                startOnBottomChrome = true,
                startInBottomZone = true,
                hasPageBelow = true,
            ),
        )) {
            assertDrawer(resolve(DikcizGesture.SwipeUp, context))
        }
        // Page-indicator rails are chrome but not the bottom
        // chrome row: their swipe-up is not the drawer handle.
        assertTrue(
            resolve(
                DikcizGesture.SwipeUp,
                DikcizGestureContext(
                    startOnChrome = true, startInBottomZone = true,
                ),
            ) is DikcizGestureDecision.Ignore,
        )
        // Bottom zone does not hijack other directions.
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Right),
            resolve(
                DikcizGesture.SwipeLeft,
                DikcizGestureContext(
                    startInBottomZone = true, hasPageToRight = true,
                ),
            ),
        )
        assertTrue(
            resolve(
                DikcizGesture.SwipeDown,
                DikcizGestureContext(startInBottomZone = true),
            ) is DikcizGestureDecision.Ignore,
        )
    }

    @Test
    fun chromeAndCardsOwnTheirTouches() {
        for (context in listOf(
            DikcizGestureContext(startOnChrome = true),
            DikcizGestureContext(
                startOnChrome = true, startOnBottomChrome = true,
            ),
            DikcizGestureContext(startOnCards = true),
        )) {
            for (gesture in listOf(
                DikcizGesture.SwipeUp,
                DikcizGesture.SwipeDown,
                DikcizGesture.SwipeLeft,
                DikcizGesture.SwipeRight,
            )) {
                assertTrue(
                    "$gesture on $context",
                    resolve(
                        gesture,
                        context.copy(
                            hasPageAbove = true,
                            hasPageBelow = true,
                            hasPageToLeft = true,
                            hasPageToRight = true,
                        ),
                    ) is DikcizGestureDecision.Ignore,
                )
            }
        }
    }

    @Test
    fun explicitMappingsAndEdgeOnlyTakeover() {
        val searchOnDown = DikcizGesturesConfiguration(
            mapOf(
                DikcizGesture.SwipeDown to DikcizGestureMapping(
                    DikcizGestureAction(DikcizGestureActionKind.OpenSearch),
                ),
            ),
        )
        // edgeOnly default: paging wins with a neighbour, the
        // mapping fires at the edge page.
        assertEquals(
            DikcizGestureDecision.Paging(PageMoveDirection.Up),
            resolve(
                DikcizGesture.SwipeDown,
                DikcizGestureContext(hasPageAbove = true),
                searchOnDown,
            ),
        )
        assertTrue(
            resolve(
                DikcizGesture.SwipeDown,
                DikcizGestureContext(),
                searchOnDown,
            ) is DikcizGestureDecision.Fire,
        )
        // edgeOnly=false is the deliberate canvas takeover,
        // including a canvas drawer swipe.
        val takeover = DikcizGesturesConfiguration(
            mapOf(
                DikcizGesture.SwipeUp to DikcizGestureMapping(
                    DikcizGestureAction.OPEN_DRAWER,
                    edgeOnly = false,
                ),
            ),
        )
        assertDrawer(
            resolve(
                DikcizGesture.SwipeUp,
                DikcizGestureContext(hasPageBelow = true),
                takeover,
            ),
        )
        assertDrawer(
            resolve(
                DikcizGesture.SwipeUp,
                DikcizGestureContext(),
                takeover,
            ),
        )
    }

    @Test
    fun presenceSafetyRefusesDockDrawerSwipe() {
        for (context in listOf(
            DikcizGestureContext(startOnDock = true, keyguardLocked = true),
            DikcizGestureContext(startOnDock = true, drawerOpen = true),
            DikcizGestureContext(startOnDock = true, dialogOpen = true),
            DikcizGestureContext(startOnDock = true, safeMode = true),
            DikcizGestureContext(startOnDock = true, editing = true),
        )) {
            assertTrue(
                resolve(DikcizGesture.SwipeUp, context)
                    is DikcizGestureDecision.Ignore,
            )
        }
    }

    // ---- dock size --------------------------------------------------

    @Test
    fun dockHeightDefaultsAndDerivedSizes() {
        assertEquals(64, DikcizChromeConfiguration.DEFAULT_DOCK_HEIGHT_DP)
        assertEquals(56, DikcizDockView.buttonWidthDp(64))
        assertEquals(48, DikcizDockView.iconSizeDp(64))
        // Width never drops below the 48dp touch target.
        assertEquals(52, DikcizDockView.buttonWidthDp(48))
        assertEquals(84, DikcizDockView.buttonWidthDp(96))
        val parsed = DikcizChromeCodec.parseOptional(
            JSONObject(
                """{"chrome":{"dockHeightDp":80}}""",
            ),
            "launcher",
        )
        assertEquals(80, parsed.dockHeightDp)
        assertEquals(
            DikcizChromeConfiguration.DEFAULT_DOCK_HEIGHT_DP,
            DikcizChromeCodec.parseOptional(JSONObject(), "launcher")
                .dockHeightDp,
        )
        for (invalid in listOf(47, 97)) {
            try {
                DikcizChromeCodec.parseOptional(
                    JSONObject(
                        """{"chrome":{"dockHeightDp":$invalid}}""",
                    ),
                    "launcher",
                )
                throw AssertionError("dockHeightDp $invalid accepted")
            } catch (expected: HomeConfigException) {
                // expected
            }
        }
    }
}
