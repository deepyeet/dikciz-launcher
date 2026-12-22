package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unified keyboard-aware app search ranking
 * (SEARCH-RANKING-PLAN.md v1.1, unit U6): QWERTY geometry,
 * the five owner acceptance examples under adversarial
 * frecency, the section 8.2 regression corpus, score
 * breakdown conservation, drawer == categorized == MCP
 * equivalence, MCP label-only privacy, and Kotlin validation
 * of the shared JS parity corpus.
 */
class DikcizKeyboardFuzzySearchTest {

    private data class FakeApp(
        val label: String,
        val packageName: String,
    ) {
        val component: String get() = "$packageName/$packageName.Main"
    }

    private fun app(label: String, packageName: String) =
        FakeApp(label, packageName)

    /** Drawer-path ranking over [apps] with full inputs. */
    private fun drawerRank(
        apps: List<FakeApp>,
        query: String,
        inputs: DikcizAppSearchInputs = DikcizAppSearchInputs.EMPTY,
    ): List<FakeApp> {
        val aliasPackages = inputs.aliasPackagesFor(query)
        return DikcizFrecencyScoring.rankSearchMatchingBy(
            apps, query,
            label = { it.label },
            packageName = { it.packageName },
            component = { it.component },
            score = { inputs.scoresByPackage[it.packageName] ?: 0.0 },
            pinIndex = { inputs.pinIndexByPackage[it.packageName] },
            contextMultiplier = {
                inputs.contextByPackage[it.packageName] ?: 1.0
            },
            aliasMatch = { it.packageName in aliasPackages },
            extraText = {
                inputs.extraTextByPackage[it.packageName].orEmpty()
            },
        )
    }

    // ---- QWERTY geometry (plan section 3) ---------------------

    @Test
    fun keyboardGeometryIsPhysicalNotAlphabetical() {
        // Same-row and staggered neighbours.
        assertEquals(100, DikcizKeyboardDistance.distanceX100('n', 'm'))
        assertEquals(100, DikcizKeyboardDistance.distanceX100('2', '1'))
        assertEquals(100, DikcizKeyboardDistance.distanceX100('s', 'a'))
        assertEquals(112, DikcizKeyboardDistance.distanceX100('w', 's'))
        assertEquals(125, DikcizKeyboardDistance.distanceX100('a', 'z'))
        assertEquals(141, DikcizKeyboardDistance.distanceX100('3', 'r'))
        assertEquals(160, DikcizKeyboardDistance.distanceX100('l', 'm'))
        assertEquals(180, DikcizKeyboardDistance.distanceX100('e', 'a'))
        // Alphabet neighbours can be physically far: a<->b is
        // 4.85 keys, s<->a (alphabet distance 18) is 1.00.
        assertEquals(485, DikcizKeyboardDistance.distanceX100('a', 'b'))
        assertTrue(
            DikcizKeyboardDistance.distanceX100('a', 'b') >
                DikcizKeyboardDistance.WIDE_MAX_DISTANCE_X100,
        )
        // Case-folded; off-layout characters have no distance.
        assertEquals(100, DikcizKeyboardDistance.distanceX100('N', 'M'))
        assertEquals(-1, DikcizKeyboardDistance.distanceX100('-', 'a'))
        assertEquals(-1, DikcizKeyboardDistance.distanceX100('!', '1'))
        assertEquals(0, DikcizKeyboardDistance.distanceX100('a', 'a'))
    }

    @Test
    fun substitutionPenaltyCapsByTermLength() {
        // round(9 + 5d): d=1.00 -> 14, d=1.414 -> 16,
        // d=1.601 -> 17, d=1.803 -> 18.
        assertEquals(
            14,
            DikcizKeyboardDistance.substitutionPenalty('n', 'm', true),
        )
        assertEquals(
            16,
            DikcizKeyboardDistance.substitutionPenalty('3', 'r', true),
        )
        assertEquals(
            17,
            DikcizKeyboardDistance.substitutionPenalty('l', 'm', true),
        )
        // e<->a (1.803) is wide-only: excluded at the tight
        // 1.65 cap used for 3-char terms, admitted at 1.85.
        assertEquals(
            DikcizKeyboardDistance.NO_SUBSTITUTION,
            DikcizKeyboardDistance.substitutionPenalty('e', 'a', true),
        )
        assertEquals(
            18,
            DikcizKeyboardDistance.substitutionPenalty('e', 'a', false),
        )
        // Identical and off-layout pairs never substitute.
        assertEquals(
            DikcizKeyboardDistance.NO_SUBSTITUTION,
            DikcizKeyboardDistance.substitutionPenalty('a', 'a', false),
        )
        assertEquals(
            DikcizKeyboardDistance.NO_SUBSTITUTION,
            DikcizKeyboardDistance.substitutionPenalty('-', 'a', false),
        )
        assertTrue(DikcizKeyboardDistance.isTightNeighbor('l', 'm'))
        assertFalse(DikcizKeyboardDistance.isTightNeighbor('e', 'a'))
        // Neighbor masks include the key itself and neighbours.
        val mask = DikcizKeyboardDistance.neighborMask('s', tight = true)
        assertTrue(mask and DikcizKeyboardDistance.charBit('s') != 0L)
        assertTrue(mask and DikcizKeyboardDistance.charBit('a') != 0L)
        assertTrue(mask and DikcizKeyboardDistance.charBit('z') != 0L)
        assertEquals(0L, DikcizKeyboardDistance.charBit('-'))
    }

    @Test
    fun minimumTermScoreFloor() {
        assertEquals(0, DikcizFuzzySearch.minTermScore(0))
        assertEquals(6, DikcizFuzzySearch.minTermScore(1))
        assertEquals(14, DikcizFuzzySearch.minTermScore(2))
        assertEquals(20, DikcizFuzzySearch.minTermScore(3))
        assertEquals(24, DikcizFuzzySearch.minTermScore(4))
        assertEquals(28, DikcizFuzzySearch.minTermScore(5))
        assertEquals(28, DikcizFuzzySearch.minTermScore(32))
    }

    // ---- Five owner acceptance examples (plan section 8.1) ---

    private val acceptanceApps = listOf(
        app("Reddit", "com.reddit.frontpage"),
        app("RedReader", "org.quantumbadger.redreader"),
        app("Muse", "com.muse.app"),
        app("Pushover", "net.superblock.pushover"),
        app("1Password", "com.agilebits.onepassword"),
        app("KeePassDX", "com.kunzisoft.keepass.libre"),
        app("AdGuard VPN", "com.adguard.vpn"),
        app("AdGuard", "com.adguard.android"),
        app("Agave", "com.example.agave"),
        app("Voice", "com.google.android.apps.googlevoice"),
    )

    private fun adversarialInputs(
        targetPackage: String,
        targetFrecency: Double = 0.0,
    ): DikcizAppSearchInputs = DikcizAppSearchInputs(
        scoresByPackage = acceptanceApps.associate {
            it.packageName to
                if (it.packageName == targetPackage) {
                    targetFrecency
                } else {
                    200.0
                }
        },
    )

    @Test
    fun acceptanceExamplesRankFirstUnderAdversarialFrecency() {
        // Every competitor at F=200 (max +8 Tier-2 prior), the
        // intended app at F=0: relevance must still win.
        val cases = listOf(
            Triple("Rddt", "Reddit", "com.reddit.frontpage"),
            Triple("Nuse", "Muse", "com.muse.app"),
            Triple("2pass", "1Password", "com.agilebits.onepassword"),
            Triple("AGV", "AdGuard VPN", "com.adguard.vpn"),
            Triple("sgv", "AdGuard VPN", "com.adguard.vpn"),
        )
        for ((query, label, pkg) in cases) {
            val ranked = drawerRank(
                acceptanceApps, query, adversarialInputs(pkg),
            )
            assertEquals(
                "query=$query ranked=${ranked.map { it.label }}",
                label,
                ranked.first().label,
            )
        }
        // Plan's stated Reddit weighting also holds.
        val reddit = drawerRank(
            acceptanceApps, "Rddt",
            adversarialInputs("com.reddit.frontpage", 10.0),
        )
        assertEquals("Reddit", reddit.first().label)
        // Weak-package noise is eliminated, not just outranked.
        val nuse = drawerRank(
            acceptanceApps, "Nuse",
            adversarialInputs("com.muse.app"),
        )
        assertFalse(nuse.any { it.label == "Pushover" })
        val sgv = drawerRank(
            acceptanceApps, "sgv",
            adversarialInputs("com.adguard.vpn"),
        )
        assertFalse(sgv.any { it.label == "Voice" })
        assertFalse(sgv.any { it.label == "AdGuard" })
    }

    @Test
    fun acceptanceWorkedScores() {
        assertEquals(
            80,
            DikcizFuzzySearch.appScore(
                "Rddt", "Reddit", "com.reddit.frontpage",
            ),
        )
        // Window channel: RedR with 2 adjacent subs scores 63,
        // still below Reddit 80 by more than the prior cap.
        assertEquals(
            63,
            DikcizFuzzySearch.appScore(
                "Rddt", "RedReader", "org.quantumbadger.redreader",
            ),
        )
        assertEquals(
            74,
            DikcizFuzzySearch.appScore(
                "Rddtt", "Reddit", "com.reddit.frontpage",
            ),
        )
        assertEquals(
            72,
            DikcizFuzzySearch.appScore("Nuse", "Muse", "com.muse.app"),
        )
        assertEquals(
            72,
            DikcizFuzzySearch.appScore("Nuse", "muse", "com.muse.app"),
        )
        assertNull(
            DikcizFuzzySearch.appScore(
                "Nuse", "Pushover", "net.superblock.pushover",
            ),
        )
        assertNull(
            DikcizFuzzySearch.appScore(
                "nuse", "Pushover", "net.superblock.pushover",
            ),
        )
        // Alphabet neighbour, keyboard stranger: whole-word
        // fallback only, 60 points below the keyboard match.
        assertEquals(
            DikcizTextMatcher.TYPO_SCORE,
            DikcizFuzzySearch.score("Nuse", "Ouse"),
        )
        assertEquals(
            95,
            DikcizFuzzySearch.appScore(
                "2pass", "1Password", "com.agilebits.onepassword",
            ),
        )
        assertEquals(
            79,
            DikcizFuzzySearch.appScore(
                "2pass", "KeePassDX", "com.kunzisoft.keepass.libre",
            ),
        )
        assertEquals(
            83,
            DikcizFuzzySearch.appScore(
                "AGV", "AdGuard VPN", "com.adguard.vpn",
            ),
        )
        assertEquals(
            74,
            DikcizFuzzySearch.appScore(
                "agv", "AdGuard VPN", "com.adguard.vpn",
            ),
        )
        assertEquals(
            65,
            DikcizFuzzySearch.appScore(
                "AGV", "Agave", "com.example.agave",
            ),
        )
        assertEquals(
            50,
            DikcizFuzzySearch.appScore(
                "sgv", "AdGuard VPN", "com.adguard.vpn",
            ),
        )
        assertNull(
            DikcizFuzzySearch.appScore(
                "sgv", "AdGuard", "com.adguard.android",
            ),
        )
        assertNull(
            DikcizFuzzySearch.appScore(
                "sgv", "Voice", "com.google.android.apps.googlevoice",
            ),
        )
    }

    // ---- Section 8.2 regression corpus ------------------------

    @Test
    fun windowChannelCorpus() {
        // P5b Add 5 contiguous-window channel: multi-edit
        // fat-finger prefixes the 1-edit sequence budget
        // cannot reach, at exact worked scores.
        val gemini = "com.google.android.apps.bard"
        assertEquals(
            35, DikcizFuzzySearch.appScore("fen", "Gemini", gemini),
        )
        assertEquals(
            63, DikcizFuzzySearch.appScore("feni", "Gemini", gemini),
        )
        assertEquals(
            60, DikcizFuzzySearch.appScore("fenim", "Gemini", gemini),
        )
        assertEquals(
            80,
            DikcizFuzzySearch.appScore("fenimi", "Gemini", gemini),
        )
        // 1-sub relevance gap exceeds the prior cap at each
        // step: gem 76 > fem 52 > fen 35.
        assertEquals(
            76, DikcizFuzzySearch.appScore("gem", "Gemini", gemini),
        )
        assertEquals(
            52, DikcizFuzzySearch.appScore("fem", "Gemini", gemini),
        )
        assertNull(
            DikcizFuzzySearch.appScore(
                "fen", "Firefox", "org.mozilla.firefox",
            ),
        )
        // Tail penalty prefers the better-covered word.
        assertEquals(
            36,
            DikcizFuzzySearch.appScore("vsm", "Cam", "com.example.cam"),
        )
        assertEquals(
            35,
            DikcizFuzzySearch.appScore(
                "vsm", "Camera", "com.google.android.GoogleCamera",
            ),
        )
        assertEquals(
            56,
            DikcizFuzzySearch.appScore(
                "twdd", "Reddit", "com.reddit.frontpage",
            ),
        )
        // Anchor radius gate: exact-initial 3-char windows
        // allow at most one substitution beyond 1.00, so the
        // `lkj` keyboard walk (1.03 + 1.12) cannot match every
        // Link app, while `fen` (exact middle) can.
        assertNull(
            DikcizFuzzySearch.appScore(
                "lkj", "Link Atlas", "com.synth328.link.atlas",
            ),
        )
        // Window never runs on package names and never in
        // strict mode.
        assertEquals(
            21,
            DikcizFuzzySearch.appScore(
                "fen", "Files", "org.fossify.filemanager",
            ),
        )
        assertFalse(DikcizFuzzySearch.matchesStrict("fen", "Gemini"))
        // Transposition + substitution on the swapped pair.
        assertTrue(
            DikcizFuzzySearch.appScore(
                "yseet", "Sheets", "com.google.android.apps.sheets",
            ) != null,
        )
        // C3 hardening: gap-substitution, typo-fallback word
        // length, insertion length, and package gate margin
        // keep the camz/plok traps out entirely.
        assertNull(
            DikcizFuzzySearch.appScore(
                "camz", "Camera", "com.google.android.GoogleCamera",
            ),
        )
        assertNull(
            DikcizFuzzySearch.appScore("camz", "Cam", "com.example.cam"),
        )
        assertNull(
            DikcizFuzzySearch.appScore(
                "camz", "Scam Shield", "com.tmobile.scamshield",
            ),
        )
        assertNull(
            DikcizFuzzySearch.appScore(
                "plok", "Pushover", "net.superblock.pushover",
            ),
        )
        assertNull(
            DikcizFuzzySearch.appScore(
                "plok", "Pocket Casts",
                "au.com.shiftyjelly.pocketcasts",
            ),
        )
        // Explain channel + conservation for a 3-sub window.
        val fenim = DikcizFuzzySearch.explainApp(
            "fenim", "Gemini", gemini,
        )
        assertEquals(DikcizMatchChannel.LABEL_WINDOW, fenim.channel)
        assertEquals(3, fenim.text.editCount)
        assertEquals(60, fenim.text.textScore)
        assertEquals(2, fenim.ranking.tier)
    }

    @Test
    fun fatFingerInsertionLengthGatePin() {
        // R-B3 pin (E6-ADJUDICATION-P5B): the C3 hardening
        // requires term length >= 5 and a QWERTY neighbour of
        // the previous or next query char for a fat-finger
        // insertion. Valid long insertions still match at
        // exact scores (y brushed next to t in reddiyt, u
        // brushed next to i in geminui)...
        assertEquals(
            124,
            DikcizFuzzySearch.appScore(
                "reddiyt", "Reddit", "com.reddit.frontpage",
            ),
        )
        assertEquals(
            124,
            DikcizFuzzySearch.appScore(
                "geminui", "Gemini",
                "com.google.android.apps.bard",
            ),
        )
        // ...while the 4-char camz trap stays rejected.
        assertNull(
            DikcizFuzzySearch.appScore("camz", "Cam", "com.example.cam"),
        )
        assertNull(
            DikcizFuzzySearch.appScore(
                "camz", "Camera", "com.google.android.GoogleCamera",
            ),
        )
    }

    @Test
    fun packageGateMarginContiguousPin() {
        // R-B3 pin (E6-ADJUDICATION-P5B): the package gate
        // margin (+4 when some term has >= 4 chars) kills
        // scattered package-subsequence leaks without
        // breaking legitimate contiguous package queries,
        // which clear the floor by a wide margin.
        assertEquals(
            122,
            DikcizFuzzySearch.appScore(
                "fossify", "Files", "org.fossify.filemanager",
            ),
        )
        assertEquals(
            122,
            DikcizFuzzySearch.appScore(
                "mozilla", "Firefox", "org.mozilla.firefox",
            ),
        )
        assertEquals(
            59,
            DikcizFuzzySearch.appScore(
                "bard", "Gemini", "com.google.android.apps.bard",
            ),
        )
        assertNull(
            DikcizFuzzySearch.appScore(
                "plok", "Pushover", "net.superblock.pushover",
            ),
        )
    }

    @Test
    fun exactPrefixSubstringPackageOrdering() {
        val apps = listOf(
            app("Photos", "com.cam.photos"),
            app("Scam Shield", "com.example.scamshield"),
            app("Camera", "com.example.camera"),
            app("Cam", "com.cam"),
        )
        assertEquals(
            listOf("Cam", "Camera", "Scam Shield", "Photos"),
            drawerRank(apps, "cam").map { it.label },
        )
        assertEquals(108, DikcizFuzzySearch.appScore("cam", "Cam", "com.cam"))
        assertEquals(
            76,
            DikcizFuzzySearch.appScore(
                "cam", "Camera", "com.example.camera",
            ),
        )
        assertEquals(
            53,
            DikcizFuzzySearch.appScore(
                "cam", "Scam Shield", "com.example.scamshield",
            ),
        )
        assertEquals(
            42,
            DikcizFuzzySearch.appScore(
                "cam", "Photos", "com.cam.photos",
            ),
        )
    }

    @Test
    fun prefixVsAcronymCaseIntent() {
        val apps = listOf(
            app("Google Maps", "com.google.android.apps.maps"),
            app("Gmail", "com.google.android.gm"),
        )
        assertEquals(56, DikcizFuzzySearch.score("gm", "Gmail"))
        assertEquals(55, DikcizFuzzySearch.score("gm", "Google Maps"))
        assertEquals(
            listOf("Gmail", "Google Maps"),
            drawerRank(apps, "gm").map { it.label },
        )
        // Raw score favours the initialism under multi-upper
        // intent, but Gmail is a literal prefix (Tier 1) and
        // intentionally stays first in the drawer.
        assertEquals(61, DikcizFuzzySearch.score("GM", "Google Maps"))
        assertEquals(56, DikcizFuzzySearch.score("GM", "Gmail"))
        assertEquals(
            listOf("Gmail", "Google Maps"),
            drawerRank(apps, "GM").map { it.label },
        )
    }

    @Test
    fun keyboardTypoRowsCorpus() {
        // One worked score per keyboard row / stagger class.
        val cases = listOf(
            Triple("3eddit", "Reddit", 110),
            Triple("Youtibe", "YouTube", 143),
            Triple("Wpotify", "Spotify", 131),
            Triple("calender", "Calendar", 156),
            Triple("Dignal", "Signal", 112),
            Triple("Xoom", "Zoom", 72),
            Triple("Vitwarden", "Bitwarden", 172),
            Triple("mlv", "Live Mail Video", 64),
        )
        for ((query, label, expected) in cases) {
            assertEquals(
                "$query -> $label",
                expected,
                DikcizFuzzySearch.score(query, label),
            )
        }
        // Auto-cap neutrality on a lowercase label.
        assertEquals(76, DikcizFuzzySearch.score("Mpv", "mpv"))
    }

    @Test
    fun nonKeyboardRejectionAndAlphabetDominance() {
        // Direct channel rejects every non-keyboard typo; the
        // whole-word fallback is the only (flat, low) match.
        for ((query, label) in listOf(
            "Qhone" to "Phone",
            "settzngs" to "Settings",
            "calxndar" to "Calendar",
            "calqndar" to "Calendar",
            "gemqini" to "Gemini",
            "Aitwarden" to "Bitwarden",
        )) {
            assertNull(
                "$query -> $label direct",
                DikcizFuzzySearch.directScore(query, label),
            )
            assertEquals(
                "$query -> $label fallback",
                DikcizTextMatcher.TYPO_SCORE,
                DikcizFuzzySearch.score(query, label),
            )
        }
        // Keyboard neighbour beats alphabet neighbour by 160.
        assertEquals(
            172, DikcizFuzzySearch.score("Vitwarden", "Bitwarden"),
        )
        assertEquals(
            DikcizTextMatcher.TYPO_SCORE,
            DikcizFuzzySearch.score("Aitwarden", "Bitwarden"),
        )
    }

    @Test
    fun transpositionDuplicationAndFatFingerCorpus() {
        val cases = listOf(
            Triple("Chorme", "Chrome", 126),
            Triple("Claendar", "Calendar", 166),
            Triple("avg", "AdGuard VPN", 64),
            Triple("Rddt", "Reddit", 80),
            Triple("Rddtt", "Reddit", 74),
            Triple("geminii", "Gemini", 130),
            Triple("12pass", "1Password", 107),
            Triple("21pass", "1Password", 107),
            Triple("Rewddit", "Reddit", 124),
        )
        for ((query, label, expected) in cases) {
            assertEquals(
                "$query -> $label",
                expected,
                DikcizFuzzySearch.score(query, label),
            )
        }
    }

    @Test
    fun initialismCorpus() {
        assertEquals(55, DikcizFuzzySearch.score("md", "McDonald"))
        assertEquals(59, DikcizFuzzySearch.score("ip", "iPhone"))
        assertEquals(55, DikcizFuzzySearch.score("yt", "YouTube"))
        assertEquals(48, DikcizFuzzySearch.score("yt", "Yeti"))
        assertEquals(55, DikcizFuzzySearch.score("ag", "AdGuard"))
        assertEquals(55, DikcizFuzzySearch.score("ag", "AdGuard VPN"))
        assertEquals(87, DikcizFuzzySearch.score("pass", "1Password"))
    }

    @Test
    fun multiTermAndNonMatchFloorCorpus() {
        assertEquals(
            163, DikcizFuzzySearch.score("goo maps", "Google Maps"),
        )
        assertEquals(
            146, DikcizFuzzySearch.score("adg vpn", "AdGuard VPN"),
        )
        assertNull(DikcizFuzzySearch.score("goo zzz", "Google Maps"))
        for (query in listOf(
            "xyz", "qqqq", "9999", "zzzzzz", "asdfjkl", "gemx", "img",
        )) {
            assertNull(
                "$query -> Gemini",
                DikcizFuzzySearch.appScore(
                    query, "Gemini", "com.google.gemini",
                ),
            )
            assertFalse(
                DikcizFuzzySearch.appMatches(
                    query, "Gemini", "com.google.gemini",
                ),
            )
        }
        // 1-2 char terms allow no substitutions.
        assertNull(DikcizFuzzySearch.score("nu", "Muse"))
    }

    @Test
    fun diacriticsBothDirectionsAndPinyinCorpus() {
        assertEquals(88, DikcizFuzzySearch.score("cafe", "Café"))
        assertEquals(72, DikcizFuzzySearch.score("csfe", "Café"))
        assertEquals(88, DikcizFuzzySearch.score("café", "Cafe"))
        assertEquals(72, DikcizFuzzySearch.score("csfé", "Cafe"))
        assertEquals(108, DikcizFuzzySearch.score("crepe", "Crêpe"))
        assertEquals(48, DikcizFuzzySearch.score("wx", "微信"))
        assertEquals(128, DikcizFuzzySearch.score("weixin", "微信"))
        assertEquals(112, DikcizFuzzySearch.score("wrixin", "微信"))
    }

    @Test
    fun packageFallbackPreserved() {
        assertEquals(
            23,
            DikcizFuzzySearch.appScore(
                "gmn", "Assistant", "com.google.gemini",
            ),
        )
        assertEquals(
            122,
            DikcizFuzzySearch.appScore(
                "fossify", "Gallery", "org.fossify.gallery",
            ),
        )
    }

    @Test
    fun aliasAndExtraTextRanking() {
        val apps = listOf(
            app("Google Chat", "com.google.chat"),
            app("Signal", "org.thoughtcrime.securesms"),
            app("Vault", "com.vault"),
        )
        // Owner alias: Tier 1 at the 48 floor beats a stronger
        // Tier-2 substring match.
        val aliasInputs = DikcizAppSearchInputs(
            aliasesByToken = mapOf("chat" to setOf("org.thoughtcrime.securesms")),
        )
        assertEquals(
            "Signal",
            drawerRank(apps, "chat", aliasInputs).first().label,
        )
        // Strong owner tag: Tier 2 at raw - 16.
        val tagInputs = DikcizAppSearchInputs(
            extraTextByPackage = mapOf("com.vault" to "security"),
        )
        assertEquals(
            listOf("Vault"),
            drawerRank(apps, "security", tagInputs).map { it.label },
        )
        // Weak tag (whole-word fallback 12 - 16) is gated out
        // by the minimum score floor.
        val weakInputs = DikcizAppSearchInputs(
            extraTextByPackage = mapOf("com.vault" to "Calendar"),
        )
        assertTrue(
            drawerRank(apps, "calxndar", weakInputs).isEmpty(),
        )
        // Alias monotonicity: an alias on an already-matching
        // app never lowers its score.
        val explain = DikcizFuzzySearch.explainApp(
            "chat", "Google Chat", "com.google.chat",
            aliasMatch = true,
        )
        assertTrue(explain.text.textScore >= 48)
        assertEquals(1, explain.ranking.tier)
    }

    // ---- Breakdown conservation (plan section 5.3) ------------

    private fun assertConservation(
        breakdown: DikcizSearchScoreBreakdown,
    ) {
        val text = breakdown.text
        assertEquals(
            text.baseMatchScore - text.editPenalty +
                text.caseAdjustment + text.exactBonus -
                text.sourcePenalty,
            text.textScore,
        )
        assertEquals(
            text.textScore + breakdown.ranking.priorBonus,
            breakdown.effectiveSearchScore,
        )
    }

    @Test
    fun breakdownConservationAcrossChannels() {
        val cases = listOf(
            // query, label, package, extraText, alias, channel
            BreakdownCase(
                "cam", "Cam", "com.cam", "", false,
                DikcizMatchChannel.LABEL_EXACT,
            ),
            BreakdownCase(
                "Nuse", "Muse", "com.muse.app", "", false,
                DikcizMatchChannel.LABEL_SEQUENCE,
            ),
            BreakdownCase(
                "AGV", "AdGuard VPN", "com.adguard.vpn", "", false,
                DikcizMatchChannel.LABEL_INITIALISM,
            ),
            BreakdownCase(
                "fen", "Gemini", "com.google.android.apps.bard",
                "", false, DikcizMatchChannel.LABEL_WINDOW,
            ),
            BreakdownCase(
                "cafe", "Café", "com.cafe", "", false,
                DikcizMatchChannel.LABEL_TRANSLITERATED,
            ),
            BreakdownCase(
                "calxndar", "Calendar", "com.example.calendar", "",
                false, DikcizMatchChannel.LABEL_WHOLE_WORD_FALLBACK,
            ),
            BreakdownCase(
                "fossify", "Gallery", "org.fossify.gallery", "", false,
                DikcizMatchChannel.PACKAGE_SEQUENCE,
            ),
            BreakdownCase(
                "security", "Vault", "com.vault", "security", false,
                DikcizMatchChannel.EXTRA_TEXT,
            ),
            BreakdownCase(
                "chat", "Signal", "org.thoughtcrime.securesms", "", true,
                DikcizMatchChannel.OWNER_ALIAS,
            ),
        )
        for (case in cases) {
            val breakdown = DikcizFuzzySearch.explainApp(
                case.query, case.label, case.packageName,
                extraText = case.extraText,
                aliasMatch = case.aliasMatch,
            )
            assertTrue("${case.query} matched", breakdown.matched)
            assertEquals(
                "${case.query} channel",
                case.channel,
                breakdown.channel,
            )
            assertConservation(breakdown)
            // Explain text score equals the hot-path app score
            // (alias floor applied on the alias case).
            val hot = DikcizFuzzySearch.appScore(
                case.query, case.label, case.packageName,
            )
            if (case.channel == DikcizMatchChannel.OWNER_ALIAS) {
                assertEquals(48, breakdown.text.textScore)
            } else if (case.channel == DikcizMatchChannel.EXTRA_TEXT) {
                assertEquals(
                    DikcizFuzzySearch.PreparedQuery(case.query)
                        .extraTextScore(case.extraText),
                    breakdown.text.textScore,
                )
            } else {
                assertEquals(
                    "${case.query} hot score",
                    hot,
                    breakdown.text.textScore,
                )
            }
        }
        // Transliterated extraText stacks both handicaps:
        // sourcePenalty reports 16 + 8 = 24, not just the
        // extraText layer.
        val foldedExtra = DikcizFuzzySearch.explainApp(
            "cafe", "Vault", "com.vault", extraText = "Café",
        )
        assertTrue(foldedExtra.matched)
        assertEquals(
            DikcizMatchChannel.EXTRA_TEXT,
            foldedExtra.channel,
        )
        assertEquals(24, foldedExtra.text.sourcePenalty)
        assertConservation(foldedExtra)
        // No match: NONE channel, zero components, conserved.
        val none = DikcizFuzzySearch.explainApp(
            "sgv", "Voice", "com.google.android.apps.googlevoice",
        )
        assertFalse(none.matched)
        assertEquals(DikcizMatchChannel.NONE, none.channel)
        assertEquals(0, none.text.textScore)
        assertConservation(none)
        // Empty query: matched at 0, Tier 2, no prior.
        val empty = DikcizFuzzySearch.explainApp(
            "", "Cam", "com.cam",
        )
        assertTrue(empty.matched)
        assertEquals(0, empty.effectiveSearchScore)
        assertEquals(2, empty.ranking.tier)
        assertConservation(empty)
    }

    private data class BreakdownCase(
        val query: String,
        val label: String,
        val packageName: String,
        val extraText: String,
        val aliasMatch: Boolean,
        val channel: DikcizMatchChannel,
    )

    @Test
    fun breakdownWorkedComponents() {
        // Plan section 8.1 component pins.
        val nuse = DikcizFuzzySearch.explainApp(
            "Nuse", "Muse", "com.muse.app",
        )
        assertEquals(96, nuse.text.baseMatchScore)
        assertEquals(1, nuse.text.editCount)
        assertEquals(24, nuse.text.editPenalty)
        assertEquals(0, nuse.text.caseAdjustment)
        assertEquals(72, nuse.text.textScore)
        assertEquals(2, nuse.ranking.tier)

        val pass = DikcizFuzzySearch.explainApp(
            "2pass", "1Password", "com.agilebits.onepassword",
        )
        assertEquals(119, pass.text.baseMatchScore)
        assertEquals(24, pass.text.editPenalty)
        assertEquals(95, pass.text.textScore)

        val agv = DikcizFuzzySearch.explainApp(
            "AGV", "AdGuard VPN", "com.adguard.vpn",
        )
        assertEquals(74, agv.text.baseMatchScore)
        assertEquals(0, agv.text.editCount)
        assertEquals(9, agv.text.caseAdjustment)
        assertEquals(83, agv.text.textScore)

        val sgv = DikcizFuzzySearch.explainApp(
            "sgv", "AdGuard VPN", "com.adguard.vpn",
        )
        assertEquals(74, sgv.text.baseMatchScore)
        assertEquals(1, sgv.text.editCount)
        assertEquals(24, sgv.text.editPenalty)
        assertEquals(50, sgv.text.textScore)

        val rddt = DikcizFuzzySearch.explainApp(
            "Rddt", "Reddit", "com.reddit.frontpage",
        )
        assertEquals(80, rddt.text.baseMatchScore)
        assertEquals(0, rddt.text.editPenalty)
        assertEquals(80, rddt.text.textScore)
    }

    // ---- Drawer == categorized == MCP equivalence -------------

    @Test
    fun drawerCategorizedAndMcpRankingAgree() {
        val inputs = DikcizAppSearchInputs(
            scoresByPackage = mapOf(
                "net.superblock.pushover" to 200.0,
                "com.reddit.frontpage" to 10.0,
                "com.google.android.apps.maps" to 50.0,
            ),
            pinIndexByPackage = mapOf("com.google.android.gm" to 0),
            aliasesByToken = mapOf("chat" to setOf("org.thoughtcrime.securesms")),
            extraTextByPackage = mapOf("com.vault" to "security"),
        )
        val apps = acceptanceApps + listOf(
            app("Gmail", "com.google.android.gm"),
            app("Google Maps", "com.google.android.apps.maps"),
            app("Signal", "org.thoughtcrime.securesms"),
            app("Vault", "com.vault"),
            app("Gemini", "com.google.gemini"),
            app("Camera", "com.example.camera"),
        )
        // Categorized path: first-wins dedup over sections
        // (with a duplicate and a top-row-only entry), then
        // the identical ranking call the widget makes.
        fun entry(fake: FakeApp, categoryId: String?) =
            DikcizCategoryTileEntry(
                label = fake.label,
                component = fake.component,
                packageName = fake.packageName,
                icon = null,
                sourceCategoryId = categoryId,
            )
        val sections = listOf(
            DikcizCategorySection(
                categoryId = null,
                title = "Top",
                entries = listOf(
                    entry(app("Voice", "com.google.android.apps.googlevoice"), null),
                ),
                isTopRow = true,
            ),
            DikcizCategorySection(
                categoryId = "all",
                title = "All",
                entries = apps.map { entry(it, "all") } +
                    entry(apps.first(), "all"),
            ),
        )
        fun categorizedRank(query: String): List<String> {
            val seen = mutableSetOf<String>()
            val candidates = sections
                .filter { !it.isTopRow }
                .flatMap { it.entries }
                .filter { seen.add(it.component) }
            val aliasPackages = inputs.aliasPackagesFor(query)
            return DikcizFrecencyScoring.rankSearchMatchingBy(
                candidates, query,
                label = { it.label },
                packageName = { it.packageName },
                component = { it.component },
                score = {
                    inputs.scoresByPackage[it.packageName] ?: 0.0
                },
                pinIndex = {
                    inputs.pinIndexByPackage[it.packageName]
                },
                contextMultiplier = {
                    inputs.contextByPackage[it.packageName] ?: 1.0
                },
                aliasMatch = { it.packageName in aliasPackages },
                extraText = {
                    inputs.extraTextByPackage[it.packageName].orEmpty()
                },
            ).map { it.component }
        }
        // MCP catalogue path (label-only actor): appScore
        // filter, then rankSearch with empty score/pin maps.
        fun mcpRank(query: String): List<String> {
            val prepared = DikcizFuzzySearch.PreparedQuery(query)
            val matching = apps.filter {
                prepared.appScore(it.label, it.packageName) != null
            }
            return DikcizFrecencyScoring.rankSearchBy(
                matching, query,
                label = { it.label },
                packageName = { it.packageName },
                component = { it.component },
                score = { 0.0 },
            ).map { it.component }
        }
        for (query in listOf(
            "Rddt", "Nuse", "2pass", "AGV", "sgv", "gm", "cam",
            "goo maps", "chat", "security",
        )) {
            val drawer = drawerRank(apps, query, inputs)
                .map { it.component }
            assertEquals(
                "drawer == categorized, query=$query",
                drawer,
                categorizedRank(query),
            )
            // MCP has no alias/extraText input for any actor,
            // so its matched set is the appScore set; with
            // empty usage maps its order equals the drawer
            // order under empty inputs.
            val drawerEmpty = drawerRank(apps, query)
                .map { it.component }
            if (query != "chat" && query != "security") {
                assertEquals(
                    "drawer(empty) == mcp, query=$query",
                    drawerEmpty,
                    mcpRank(query),
                )
            }
        }
    }

    @Test
    fun mcpLabelOnlyPrivacyZeroLeakage() {
        // A label-only MCP actor passes empty maps: ordering
        // must be a pure function of label/package/query, so
        // no frecency, pin, context, alias, or note signal can
        // leak through rank position or matched set.
        val apps = acceptanceApps + listOf(
            app("Signal", "org.thoughtcrime.securesms"),
            app("Vault", "com.vault"),
        )
        fun mcpRank(query: String): List<String> {
            val prepared = DikcizFuzzySearch.PreparedQuery(query)
            val matching = apps.filter {
                prepared.appScore(it.label, it.packageName) != null
            }
            return DikcizFrecencyScoring.rankSearchBy(
                matching, query,
                label = { it.label },
                packageName = { it.packageName },
                component = { it.component },
                score = { 0.0 },
            ).map { it.component }
        }
        for (query in listOf("Rddt", "Nuse", "AGV", "sgv", "2pass")) {
            // Identical to empty-input drawer ranking, and the
            // matched set is exactly the appScore set.
            assertEquals(
                drawerRank(apps, query).map { it.component },
                mcpRank(query),
            )
            val prepared = DikcizFuzzySearch.PreparedQuery(query)
            assertEquals(
                apps.filter {
                    prepared.appScore(it.label, it.packageName) != null
                }.map { it.component }.toSet(),
                mcpRank(query).toSet(),
            )
        }
        // Alias-only and note-only matches never appear for a
        // label-only actor, even though the owner drawer (with
        // inputs) surfaces them.
        assertFalse(
            mcpRank("chat").any { it.contains("thoughtcrime") },
        )
        assertFalse(
            mcpRank("security").any { it.contains("vault") },
        )
        val ownerInputs = DikcizAppSearchInputs(
            aliasesByToken = mapOf("chat" to setOf("org.thoughtcrime.securesms")),
            extraTextByPackage = mapOf("com.vault" to "security"),
        )
        assertTrue(
            drawerRank(apps, "chat", ownerInputs)
                .any { it.packageName == "org.thoughtcrime.securesms" },
        )
        assertTrue(
            drawerRank(apps, "security", ownerInputs)
                .any { it.packageName == "com.vault" },
        )
        // Empty inputs really are empty (the privacy shape).
        assertTrue(DikcizAppSearchInputs.EMPTY.scoresByPackage.isEmpty())
        assertTrue(DikcizAppSearchInputs.EMPTY.pinIndexByPackage.isEmpty())
        assertTrue(DikcizAppSearchInputs.EMPTY.contextByPackage.isEmpty())
        assertTrue(DikcizAppSearchInputs.EMPTY.extraTextByPackage.isEmpty())
        assertTrue(DikcizAppSearchInputs.EMPTY.aliasesByToken.isEmpty())
    }

    // ---- Parity corpus Kotlin validation ----------------------

    private fun parityCorpus(): JSONObject {
        val stream = javaClass.getResourceAsStream(
            "/search-ranking-parity-corpus.json",
        )
        if (stream != null) {
            return JSONObject(
                stream.readBytes().toString(Charsets.UTF_8),
            )
        }
        val candidates = listOf(
            "src/testDikcizDebug/resources/" +
                "search-ranking-parity-corpus.json",
            "app/src/testDikcizDebug/resources/" +
                "search-ranking-parity-corpus.json",
        )
        for (path in candidates) {
            val file = File(path)
            if (file.isFile) return JSONObject(file.readText())
        }
        throw AssertionError(
            "search-ranking-parity-corpus.json not found",
        )
    }

    /**
     * JS-port score semantics from the corpus header: direct
     * label channel (+32 exact bonus) vs handicapped package
     * channel, with no transliteration / whole-word fallback
     * (the widget projection withholds those inputs).
     */
    private fun parityScore(
        query: String,
        label: String,
        packageName: String,
    ): Int? {
        val prepared = DikcizFuzzySearch.PreparedQuery(query)
        val labelScore = prepared.directScore(label)?.let { value ->
            if (label.equals(query.trim(), ignoreCase = true)) {
                value + DikcizFuzzySearch.BONUS_EXACT
            } else {
                value
            }
        }
        val packageScore = prepared.packageScore(packageName)
        return when {
            labelScore == null -> packageScore
            packageScore == null -> labelScore
            else -> maxOf(labelScore, packageScore)
        }
    }

    private fun parityTier(query: String, label: String): Int {
        val normalized = query.trim()
        return when {
            normalized.isEmpty() -> 2
            label.equals(normalized, ignoreCase = true) -> 0
            label.startsWith(normalized, ignoreCase = true) -> 1
            else -> 2
        }
    }

    @Test
    fun parityCorpusMatchesKotlinScorer() {
        val corpus = parityCorpus()
        val cases = corpus.getJSONArray("cases")
        assertTrue("corpus cases present", cases.length() >= 80)
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val query = case.getString("query")
            val label = case.getString("label")
            val packageName = case.getString("packageName")
            val expectedScore = if (case.isNull("expectedScore")) {
                null
            } else {
                case.getInt("expectedScore")
            }
            val actual = parityScore(query, label, packageName)
            assertEquals(
                "${case.getString("id")} $query -> $label",
                expectedScore,
                actual,
            )
            val expectedTier = if (case.isNull("expectedTier")) {
                null
            } else {
                case.getInt("expectedTier")
            }
            assertEquals(
                "${case.getString("id")} tier",
                expectedTier,
                if (actual == null) null else parityTier(query, label),
            )
            // appMatches invariant on the full Kotlin scorer:
            // a parity match is always a Kotlin match (the
            // converse differs only by the withheld fallback).
            if (actual != null) {
                assertTrue(
                    DikcizFuzzySearch.appMatches(
                        query, label, packageName,
                    ),
                )
            }
        }
        val rankingCases = corpus.getJSONArray("rankingCases")
        assertTrue(rankingCases.length() >= 10)
        for (index in 0 until rankingCases.length()) {
            val ranking = rankingCases.getJSONObject(index)
            val query = ranking.getString("query")
            val items = ranking.getJSONArray("items")
            data class Row(
                val label: String,
                val score: Int,
                val tier: Int,
                val orderClass: Int,
                val frecencyIndex: Int,
            )
            val rows = mutableListOf<Row>()
            for (itemIndex in 0 until items.length()) {
                val item = items.getJSONObject(itemIndex)
                val label = item.getString("label")
                val score = parityScore(
                    query, label, item.getString("packageName"),
                )
                val expectedScore = if (item.isNull("expectedScore")) {
                    null
                } else {
                    item.getInt("expectedScore")
                }
                assertEquals(
                    "${ranking.getString("id")} $label score",
                    expectedScore,
                    score,
                )
                if (score != null) {
                    // AN-F1 N5: order class from the production
                    // winning channel (strong literal 2 vs weak
                    // literal 4), mirroring JS rankEntries and
                    // Kotlin decoratedSort.
                    val prepared =
                        DikcizFuzzySearch.PreparedQuery(query)
                    val breakdown = prepared.explainApp(
                        label,
                        item.getString("packageName"),
                        "",
                        false,
                    )
                    val tier = parityTier(query, label)
                    val orderClass = when {
                        tier <= 1 -> tier
                        prepared.isStrongLiteral(
                            breakdown.channel,
                            breakdown.text.textScore,
                        ) -> 2
                        else -> 4
                    }
                    if (item.has("expectedOrderClass")) {
                        assertEquals(
                            "${ranking.getString("id")} $label " +
                                "orderClass",
                            item.getInt("expectedOrderClass"),
                            orderClass,
                        )
                    }
                    rows += Row(
                        label = label,
                        score = score,
                        tier = tier,
                        orderClass = orderClass,
                        frecencyIndex = item.getInt("frecencyIndex"),
                    )
                }
            }
            val order = rows.sortedWith(
                compareBy<Row> { it.orderClass }
                    .thenByDescending { it.score }
                    .thenBy { it.frecencyIndex }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label },
            ).map { it.label }
            val expectedOrder = ranking.getJSONArray("expectedOrder")
            assertEquals(
                ranking.getString("id"),
                (0 until expectedOrder.length()).map {
                    expectedOrder.getString(it)
                },
                order,
            )
        }
    }

    @Test
    fun preparedQueryReuseMatchesOneShot() {
        // One PreparedQuery across many targets (the per-
        // keystroke path) must equal fresh one-shot calls,
        // including after a long target grows the DP scratch.
        val targets = listOf(
            "Gemini", "Google Maps", "Café", "微信", "1Password",
            "AdGuard VPN", "A".repeat(200), "Muse", "Calendar",
        )
        for (query in listOf(
            "gem", "goo maps", "cafe", "wx", "2pass", "AGV",
            "Nuse", "calender", "xyz", "",
        )) {
            val prepared = DikcizFuzzySearch.PreparedQuery(query)
            for (target in targets) {
                assertEquals(
                    "$query score $target",
                    DikcizFuzzySearch.score(query, target),
                    prepared.score(target),
                )
                assertEquals(
                    "$query direct $target",
                    DikcizFuzzySearch.directScore(query, target),
                    prepared.directScore(target),
                )
                assertEquals(
                    "$query app $target",
                    DikcizFuzzySearch.appScore(
                        query, target, "com.example.app",
                    ),
                    prepared.appScore(target, "com.example.app"),
                )
            }
        }
        assertNotNull(DikcizFuzzySearch.score("gem", "Gemini"))
    }
}
