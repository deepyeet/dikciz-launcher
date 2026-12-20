package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DikcizConnectivityCheckTest {
    private fun raw(
        vararg entries: Pair<String, String?>,
    ): Map<String, String?> =
        DikcizConnectivityCheck.KEYS.associateWith { null } +
            entries.toMap()

    private fun chinaRaw(): Map<String, String?> = raw(
        DikcizConnectivityCheck.KEY_HTTPS_URL to
            "https://www.google.cn/generate_204",
        DikcizConnectivityCheck.KEY_HTTP_URL to
            "http://www.google.cn/generate_204",
        DikcizConnectivityCheck.KEY_FALLBACK_URL to
            "http://connectivitycheck.platform.hicloud.com" +
            "/generate_204",
        DikcizConnectivityCheck.KEY_MODE to "1",
        DikcizConnectivityCheck.KEY_USE_HTTPS to "1",
    )

    @Test
    fun allAbsentIsRestOfWorld() {
        val classification =
            DikcizConnectivityCheck.classify(raw())
        assertEquals(
            DikcizConnectivityCheck.Profile.RestOfWorld,
            classification.profile,
        )
        assertTrue(classification.mismatchedKeys.isEmpty())
        // Stock-valued mode/use_https left explicit is still
        // rest-of-world.
        val explicitStock = DikcizConnectivityCheck.classify(
            raw(
                DikcizConnectivityCheck.KEY_MODE to "1",
                DikcizConnectivityCheck.KEY_USE_HTTPS to "1",
            ),
        )
        assertEquals(
            DikcizConnectivityCheck.Profile.RestOfWorld,
            explicitStock.profile,
        )
    }

    @Test
    fun chinaProfileClassifies() {
        val classification =
            DikcizConnectivityCheck.classify(chinaRaw())
        assertEquals(
            DikcizConnectivityCheck.Profile.China,
            classification.profile,
        )
        assertTrue(classification.mismatchedKeys.isEmpty())
    }

    @Test
    fun otherKeysPresentAreCustomNamingTheKey() {
        val onRow = DikcizConnectivityCheck.classify(
            raw(
                DikcizConnectivityCheck.KEY_OTHER_HTTPS_URLS to
                    "https://example.com/generate_204",
            ),
        )
        assertEquals(
            DikcizConnectivityCheck.Profile.Custom,
            onRow.profile,
        )
        assertEquals(
            listOf(
                DikcizConnectivityCheck.KEY_OTHER_HTTPS_URLS,
            ),
            onRow.mismatchedKeys,
        )
        val onChina = DikcizConnectivityCheck.classify(
            chinaRaw() + (
                DikcizConnectivityCheck
                    .KEY_FALLBACK_PROBE_SPECS to "spec"
                ),
        )
        assertEquals(
            DikcizConnectivityCheck.Profile.Custom,
            onChina.profile,
        )
        assertEquals(
            listOf(
                DikcizConnectivityCheck
                    .KEY_FALLBACK_PROBE_SPECS,
            ),
            onChina.mismatchedKeys,
        )
    }

    @Test
    fun nonNumericModeAndExplicitStockUrlsAreCustom() {
        val nonNumeric = DikcizConnectivityCheck.classify(
            raw(DikcizConnectivityCheck.KEY_MODE to "abc"),
        )
        assertEquals(
            DikcizConnectivityCheck.Profile.Custom,
            nonNumeric.profile,
        )
        assertEquals(
            listOf(DikcizConnectivityCheck.KEY_MODE),
            nonNumeric.mismatchedKeys,
        )
        // The pre-adjudication explicit rest-of-world profile
        // is not delete-to-stock, so it reads Custom and a
        // tap resets it.
        val explicit = DikcizConnectivityCheck.classify(
            raw(
                DikcizConnectivityCheck.KEY_HTTPS_URL to
                    "https://www.google.com/generate_204",
                DikcizConnectivityCheck.KEY_HTTP_URL to
                    "http://connectivitycheck.gstatic.com" +
                    "/generate_204",
                DikcizConnectivityCheck.KEY_FALLBACK_URL to
                    "https://connectivitycheck.gstatic.com" +
                    "/generate_204",
                DikcizConnectivityCheck.KEY_MODE to "1",
                DikcizConnectivityCheck.KEY_USE_HTTPS to "1",
            ),
        )
        assertEquals(
            DikcizConnectivityCheck.Profile.Custom,
            explicit.profile,
        )
        assertTrue(
            explicit.mismatchedKeys.contains(
                DikcizConnectivityCheck.KEY_HTTPS_URL,
            ),
        )
    }

    @Test
    fun failedReadIsUnknown() {
        assertEquals(
            DikcizConnectivityCheck.Profile.Unknown,
            DikcizConnectivityCheck.classify(null).profile,
        )
    }

    /** Apply one fixed command to a fake settings store. */
    private fun apply(
        store: MutableMap<String, String?>,
        command: String,
    ) {
        val match = Regex(
            """settings (put|delete) global (\S+)(?: '([^']*)')?""",
        ).matchEntire(command)
            ?: error("unparseable command: $command")
        val (verb, key, value) = match.destructured
        store[key] = if (verb == "put") value else null
    }

    @Test
    fun partialWritePrefixesClassifyHonestly() {
        // China write starting from stock: every proper
        // prefix is Custom, the full sequence is China.
        val chinaCommands = DikcizConnectivityCheck.commandsFor(
            DikcizConnectivityCheck.Profile.China,
        )
        val store = raw().toMutableMap()
        chinaCommands.forEachIndexed { index, command ->
            apply(store, command)
            val profile =
                DikcizConnectivityCheck.classify(store).profile
            if (index < 4) {
                // https/http/fallback/mode written, use_https
                // not yet: not yet the China profile.
                assertEquals(
                    "prefix ${index + 1}",
                    DikcizConnectivityCheck.Profile.Custom,
                    profile,
                )
            } else {
                assertEquals(
                    "prefix ${index + 1}",
                    DikcizConnectivityCheck.Profile.China,
                    profile,
                )
            }
        }
        // Rest-of-world write starting from China: Custom
        // until the URL/server/auxiliary keys are gone, then
        // rest-of-world even before mode/use_https delete
        // (explicit 1 is stock-valued).
        val rowCommands = DikcizConnectivityCheck.commandsFor(
            DikcizConnectivityCheck.Profile.RestOfWorld,
        )
        val rowStore = chinaRaw().toMutableMap()
        rowCommands.forEachIndexed { index, command ->
            apply(rowStore, command)
            val profile = DikcizConnectivityCheck
                .classify(rowStore).profile
            if (index < 2) {
                assertEquals(
                    "row prefix ${index + 1}",
                    DikcizConnectivityCheck.Profile.Custom,
                    profile,
                )
            } else {
                assertEquals(
                    "row prefix ${index + 1}",
                    DikcizConnectivityCheck.Profile.RestOfWorld,
                    profile,
                )
            }
        }
    }

    @Test
    fun exactCommandStrings() {
        assertEquals(
            listOf(
                "settings put global captive_portal_https_url " +
                    "'https://www.google.cn/generate_204'",
                "settings put global captive_portal_http_url " +
                    "'http://www.google.cn/generate_204'",
                "settings put global " +
                    "captive_portal_fallback_url " +
                    "'http://connectivitycheck.platform" +
                    ".hicloud.com/generate_204'",
                "settings put global captive_portal_mode '1'",
                "settings put global captive_portal_use_https '1'",
                "settings delete global captive_portal_server",
                "settings delete global " +
                    "captive_portal_other_https_urls",
                "settings delete global " +
                    "captive_portal_other_http_urls",
                "settings delete global " +
                    "captive_portal_other_fallback_urls",
                "settings delete global " +
                    "captive_portal_fallback_probe_specs",
            ),
            DikcizConnectivityCheck.commandsFor(
                DikcizConnectivityCheck.Profile.China,
            ),
        )
        assertEquals(
            listOf(
                "settings delete global captive_portal_https_url",
                "settings delete global captive_portal_http_url",
                "settings delete global " +
                    "captive_portal_fallback_url",
                "settings delete global captive_portal_server",
                "settings delete global " +
                    "captive_portal_other_https_urls",
                "settings delete global " +
                    "captive_portal_other_http_urls",
                "settings delete global " +
                    "captive_portal_other_fallback_urls",
                "settings delete global " +
                    "captive_portal_fallback_probe_specs",
                "settings delete global captive_portal_mode",
                "settings delete global captive_portal_use_https",
            ),
            DikcizConnectivityCheck.commandsFor(
                DikcizConnectivityCheck.Profile.RestOfWorld,
            ),
        )
        assertTrue(
            DikcizConnectivityCheck.commandsFor(
                DikcizConnectivityCheck.Profile.Custom,
            ).isEmpty(),
        )
    }

    @Test
    fun flipTargets() {
        assertEquals(
            DikcizConnectivityCheck.Profile.RestOfWorld,
            DikcizConnectivityCheck.flipTarget(
                DikcizConnectivityCheck.Profile.China,
            ),
        )
        assertEquals(
            DikcizConnectivityCheck.Profile.China,
            DikcizConnectivityCheck.flipTarget(
                DikcizConnectivityCheck.Profile.RestOfWorld,
            ),
        )
        assertEquals(
            DikcizConnectivityCheck.Profile.RestOfWorld,
            DikcizConnectivityCheck.flipTarget(
                DikcizConnectivityCheck.Profile.Custom,
            ),
        )
        assertEquals(
            DikcizConnectivityCheck.Profile.RestOfWorld,
            DikcizConnectivityCheck.flipTarget(
                DikcizConnectivityCheck.Profile.Unknown,
            ),
        )
    }

    @Test
    fun writeSequenceSucceedsAndVerifiesByReadBack() {
        val store = raw().toMutableMap()
        val seen = mutableListOf<Pair<String, Long>>()
        val outcome = DikcizConnectivityCheck.writeProfile(
            target = DikcizConnectivityCheck.Profile.China,
            runner = DikcizConnectivityCheck.ShellRunner {
                command, timeout ->
                seen += command to timeout
                apply(store, command)
                0
            },
            readBack = {
                DikcizConnectivityCheck.classify(store)
            },
        )
        assertTrue(
            outcome is
                DikcizConnectivityCheck.WriteSuccess,
        )
        assertEquals(
            DikcizConnectivityCheck.commandsFor(
                DikcizConnectivityCheck.Profile.China,
            ),
            seen.map { it.first },
        )
        assertTrue(
            seen.all {
                it.second ==
                    DikcizConnectivityCheck
                        .COMMAND_TIMEOUT_MILLISECONDS
            },
        )
        assertTrue(
            outcome.message.contains(
                "applies on next network reconnect",
            ),
        )
        assertTrue(
            outcome.message.contains(
                "toggle Wi-Fi/airplane to apply now",
            ),
        )
    }

    @Test
    fun writeStopsAtFirstFailureWithHonestReadBack() {
        val store = raw().toMutableMap()
        var calls = 0
        val outcome = DikcizConnectivityCheck.writeProfile(
            target = DikcizConnectivityCheck.Profile.China,
            runner = DikcizConnectivityCheck.ShellRunner {
                command, _ ->
                calls += 1
                if (calls == 3) {
                    1
                } else {
                    apply(store, command)
                    0
                }
            },
            readBack = {
                DikcizConnectivityCheck.classify(store)
            },
        )
        assertEquals(3, calls)
        val failure = outcome as
            DikcizConnectivityCheck.WriteFailure
        assertEquals(1, failure.exitCode)
        assertTrue(
            failure.stage.contains(
                "captive_portal_fallback_url",
            ),
        )
        // Partial write (https+http only) reads back Custom.
        assertEquals(
            DikcizConnectivityCheck.Profile.Custom,
            failure.readBack.profile,
        )
        assertTrue(failure.message.contains("custom"))
    }

    @Test
    fun writeRunnerExceptionRetainsCause() {
        val boom = IllegalStateException("shizuku_not_ready")
        val outcome = DikcizConnectivityCheck.writeProfile(
            target =
                DikcizConnectivityCheck.Profile.RestOfWorld,
            runner = DikcizConnectivityCheck.ShellRunner {
                _, _ -> throw boom
            },
            readBack = {
                DikcizConnectivityCheck.classify(chinaRaw())
            },
        )
        val failure = outcome as
            DikcizConnectivityCheck.WriteFailure
        assertSame(boom, failure.cause)
        assertNull(failure.exitCode)
        assertEquals(
            DikcizConnectivityCheck.Profile.China,
            failure.readBack.profile,
        )
    }

    @Test
    fun writeUnverifiedWhenReadBackDisagrees() {
        val outcome = DikcizConnectivityCheck.writeProfile(
            target = DikcizConnectivityCheck.Profile.China,
            runner = DikcizConnectivityCheck.ShellRunner {
                _, _ -> 0
            },
            readBack = {
                DikcizConnectivityCheck.classify(raw())
            },
        )
        assertTrue(
            outcome is
                DikcizConnectivityCheck.WriteUnverified,
        )
        assertTrue(
            outcome.message.contains("rest-of-world"),
        )
    }

    @Test
    fun writeBudgetExhaustionStopsBeforeNextCommand() {
        var now = 0L
        var calls = 0
        val outcome = DikcizConnectivityCheck.writeProfile(
            target = DikcizConnectivityCheck.Profile.China,
            runner = DikcizConnectivityCheck.ShellRunner {
                _, _ ->
                calls += 1
                now += 20_000L
                0
            },
            readBack = {
                DikcizConnectivityCheck.classify(raw())
            },
            budgetMilliseconds = 30_000L,
            clock = { now },
        )
        // First command leaves 10s, second leaves -10s, so
        // the third never runs.
        assertEquals(2, calls)
        val failure = outcome as
            DikcizConnectivityCheck.WriteFailure
        assertTrue(
            failure.message.contains(
                "total time budget exceeded",
            ),
        )
    }

    @Test
    fun tileStateAvailabilityAndOn() {
        val china = DikcizToggleLogic.connectivityState(
            classification =
                DikcizConnectivityCheck.classify(chinaRaw()),
            shizukuReady = true,
            shizukuDetail = "ready",
        )
        assertEquals(true, china.on)
        assertEquals(
            DikcizToggleAvailability.Available,
            china.availability,
        )
        assertTrue(china.detail.contains("China profile"))

        val rowReadOnly = DikcizToggleLogic.connectivityState(
            classification =
                DikcizConnectivityCheck.classify(raw()),
            shizukuReady = false,
            shizukuDetail = "Shizuku is not running",
        )
        assertEquals(false, rowReadOnly.on)
        assertEquals(
            DikcizToggleAvailability.ReadOnly,
            rowReadOnly.availability,
        )
        assertTrue(
            rowReadOnly.detail.contains(
                "Rest-of-world profile",
            ),
        )
        assertTrue(
            rowReadOnly.detail.contains("not running"),
        )

        val custom = DikcizToggleLogic.connectivityState(
            classification = DikcizConnectivityCheck.classify(
                raw(
                    DikcizConnectivityCheck
                        .KEY_OTHER_HTTP_URLS to "x",
                ),
            ),
            shizukuReady = true,
            shizukuDetail = "ready",
        )
        assertNull(custom.on)
        assertTrue(
            custom.detail.contains(
                "captive_portal_other_http_urls",
            ),
        )
        assertTrue(
            custom.detail.contains(
                "tap resets to rest-of-world",
            ),
        )
    }

    @Test
    fun tileIsPickerOnlyAndRoundTrips() {
        val toggle = DikcizDockToggle.Connectivity
        assertEquals("connectivityCheck", toggle.persistedValue)
        assertEquals("Connectivity check", toggle.label)
        assertEquals("NetCheck", toggle.shortLabel)
        assertFalse(toggle.requiresConfirm)
        assertFalse(
            DikcizChromeConfiguration.DEFAULT_SHORTCUTS
                .any { it.toggle == toggle },
        )
        assertFalse(
            DikcizChromeConfiguration.BRIDGE_TOGGLES
                .contains(toggle),
        )
        val configuration = DikcizChromeConfiguration(
            chromeShortcuts = listOf(
                DikcizChromeShortcut.toggle(toggle),
            ),
        )
        val launcher = JSONObject().put(
            DikcizChromeCodec.CHROME_KEY,
            with(DikcizChromeCodec) { configuration.toJson() },
        )
        assertEquals(
            configuration,
            DikcizChromeCodec.parseOptional(launcher, "launcher"),
        )
    }

    @Test
    fun detailTextNamesAbsentKeys() {
        val text = DikcizConnectivityCheck.detailText(
            chinaRaw(),
            DikcizConnectivityCheck.classify(chinaRaw()),
        )
        assertTrue(text.contains("China profile"))
        assertTrue(
            text.contains(
                "captive_portal_https_url = " +
                    "https://www.google.cn/generate_204",
            ),
        )
        assertTrue(
            text.contains("captive_portal_server = (absent)"),
        )
    }
}
