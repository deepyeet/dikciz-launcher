package org.fossify.home.dikciz

import java.io.File
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P3b-T2: v3 payload format, share allowlist, manifest and
 * search-document sanitisation. Pure JVM; integration
 * (tree walk, staged restore) is covered by the T3/T5 suites.
 */
class DikcizBackupV3Test {
    @get:Rule
    val temporary = TemporaryFolder()

    private fun configuration(): JSONObject = JSONObject(
        """
        {"version":4,
         "futureNs":{"secret":"MARKER-UNKNOWN-ROOT"},
         "logging":{"level":"MARKER-LOGGING"},
         "launcher":{
          "futureLauncher":{"x":"MARKER-UNKNOWN-LAUNCHER"},
          "searchProviders":{"version":1,"providers":[
            {"id":"contacts","kind":"contacts","enabled":true,
             "title":"MARKER-PROVIDER"}]},
          "profiles":{"version":1,"x":"MARKER-PROFILE"},
          "categories":{"version":1,"x":"MARKER-CATEGORY"},
          "home":{"selectedPageId":"home","pages":[
            {"id":"home","widgets":[
              {"id":"w1","type":"html","html":"<div>lib-a</div>",
               "state":{"note":"SHARE-STATE-MARKER"},
               "itemStates":{"a":{"done":true}}},
              {"id":"p1","type":"provider",
               "provider":"com.example/.Widget","appWidgetId":42}
            ]}]},
          "frecency":{"pins":["com.secret.pin"],
            "demotions":["com.secret.demoted"],
            "aliases":{"com.secret":"SecretName"},
            "savedSearches":["secret query"],
            "tags":{"com.secret":["t"]},
            "weights":{"frequency":1.0}},
          "gestures":{"swipeUp":"drawer"},
          "firstInstallTime":123456789
        }}
        """.trimIndent(),
    )

    private fun fileRow(path: String, text: String): JSONObject =
        DikcizBackupV3.fileRow(path, text.toByteArray(Charsets.UTF_8))

    private fun files(): JSONArray = JSONArray()
        .put(fileRow("config.json", configuration().toString()))
        .put(fileRow("pages/home/page.json", "{}"))
        .put(fileRow("pages/home/widgets/w1.json", "{}"))
        .put(fileRow("pages/home/widgets/w1/state.json", "STATE-MARKER"))
        .put(fileRow("pages/home/widgets/w1/items/a.json", "ITEM-MARKER"))
        // Stray in-root files (review B1): definition shapes
        // only, none of these may travel in a share.
        .put(fileRow("pages/home/notes.txt", "STRAY-NOTES"))
        .put(
            fileRow(
                "pages/home/widgets/w1/private.json",
                "STRAY-PRIVATE",
            ),
        )
        .put(fileRow("widget-library/lib-a/index.html", "<div>lib-a</div>"))
        .put(fileRow("widget-library/lib-a/extra.txt", "STRAY-PKG"))
        .put(fileRow("widget-library/lib-unused/index.html", "UNUSED"))
        .put(fileRow("themes/t.json", "{}"))
        .put(fileRow("themes/x/extra", "STRAY-THEME"))
        .put(fileRow("fonts/ok.ttf", "font"))
        .put(fileRow("fonts/evil.txt", "STRAY-FONT"))
        .put(fileRow("wallpapers/photo.jpg", "WALLPAPER-MARKER"))
        .put(fileRow(".bundled-starter", "starter"))

    private fun paths(rows: JSONArray): List<String> =
        (0 until rows.length()).map {
            rows.getJSONObject(it).getString("path")
        }

    @Test
    fun v3PayloadRoundTripsEverySection() {
        val history = JSONArray().put(
            JSONObject()
                .put("name", "frecency-events.json")
                .put(
                    "sha256",
                    DikcizBackupCodec.digest("""{"events":[]}""".toByteArray()),
                )
                .put(
                    "data",
                    Base64.getEncoder()
                        .encodeToString("""{"events":[]}""".toByteArray()),
                ),
        )
        val payload = DikcizBackupV3.buildPayload(
            DikcizBackupV3.PayloadInput(
            preset = DikcizBackupV3.Preset.FULL,
            includesHistory = true,
            createdAt = 99L,
            archiveUuid = "uuid-1",
            sourcePackage = "eu.psyb0t.dikciz.launcher",
            sourceVersion = "0.113.0",
            configuration = DikcizBackupV3.fullConfiguration(
                configuration(),
            ),
            files = files(),
            history = history,
            documents = listOf(
                DikcizBackupV3.SearchDocument(
                    "notes", "n1", "Title", "Body", "alias",
                    "https://example.com", "{}", true,
                ),
            ),
            manifest = listOf(
                DikcizBackupManifest.Entry("bridges", 2),
            ),
            omitted = DikcizBackupV3.Omitted(1, 2),
            ),
        )
        val parsed = DikcizBackupV3.parsePayload(
            JSONObject(payload.toString()),
        )
        assertEquals(3, parsed.version)
        assertEquals(DikcizBackupV3.Preset.FULL, parsed.preset)
        assertTrue(parsed.includesHistory)
        assertEquals(1, parsed.documents.size)
        assertEquals("https://example.com", parsed.documents[0].uri)
        assertEquals(
            listOf(DikcizBackupManifest.Entry("bridges", 2)),
            parsed.manifest,
        )
        assertEquals(DikcizBackupV3.Omitted(1, 2), parsed.omitted)
        assertEquals("eu.psyb0t.dikciz.launcher", parsed.sourcePackage)
        // First-run timestamp never enters any preset.
        assertFalse(payload.toString().contains("firstInstallTime"))
        assertFalse(payload.toString().contains("123456789"))
    }

    @Test
    fun sharePayloadIsAllowlistOnly() {
        val shareConfig = DikcizBackupV3.shareConfiguration(
            configuration(),
        )
        val shareFiles = DikcizBackupV3.shareFiles(
            files(), shareConfig, includeWallpaper = false,
        )
        val payload = DikcizBackupV3.buildPayload(
            DikcizBackupV3.PayloadInput(
            preset = DikcizBackupV3.Preset.SHARE,
            includesHistory = true,
            createdAt = 1L,
            archiveUuid = "uuid-2",
            sourcePackage = "eu.psyb0t.dikciz.launcher",
            sourceVersion = "0.113.0",
            configuration = shareConfig,
            files = shareFiles,
            history = JSONArray().put(JSONObject().put("x", 1)),
            documents = listOf(
                DikcizBackupV3.SearchDocument(
                    "notes", "n1", "DOC-MARKER", "body",
                ),
            ),
            manifest = listOf(
                DikcizBackupManifest.Entry("bridges", 2),
            ),
            omitted = DikcizBackupV3.Omitted(3, 4),
            ),
        )
        val text = payload.toString()
        for (marker in listOf(
            "SHARE-STATE-MARKER", "STATE-MARKER", "ITEM-MARKER",
            "WALLPAPER-MARKER", "DOC-MARKER", "com.secret.pin",
            "com.secret.demoted", "SecretName", "secret query",
            "UNUSED",
            // B1: unknown namespaces, provider enablement,
            // profiles/categories, logging, stray in-root
            // files — in both the expanded document and the
            // config.json row.
            "MARKER-UNKNOWN-ROOT", "MARKER-UNKNOWN-LAUNCHER",
            "MARKER-PROVIDER", "MARKER-PROFILE",
            "MARKER-CATEGORY", "MARKER-LOGGING",
            "searchProviders", "profiles", "categories",
            "STRAY-NOTES", "STRAY-PRIVATE", "STRAY-PKG",
            "STRAY-THEME", "STRAY-FONT",
        )) {
            assertFalse("share leaked $marker", text.contains(marker))
        }
        // Gesture mappings and structural prefs stay (F2).
        assertTrue(text.contains("swipeUp"))
        assertTrue(text.contains("frequency"))
        val parsed = DikcizBackupV3.parsePayload(
            JSONObject(text),
        )
        assertFalse(parsed.includesHistory)
        assertEquals(0, parsed.history.length())
        assertTrue(parsed.documents.isEmpty())
        assertTrue(parsed.manifest.isEmpty())
        assertEquals(
            listOf(
                "config.json", "pages/home/page.json",
                "pages/home/widgets/w1.json",
                "widget-library/lib-a/index.html", "themes/t.json",
                "fonts/ok.ttf",
            ),
            paths(parsed.files),
        )
        // Wallpaper only when ticked.
        val withWallpaper = DikcizBackupV3.shareFiles(
            files(), shareConfig, includeWallpaper = true,
        )
        assertTrue(
            "wallpapers/photo.jpg" in paths(withWallpaper),
        )
    }


    @Test
    fun learningSwitchesDoNotTravelInShareButDoInFull() {
        // F4 / IF-13: all three on.
        val source = configuration()
        val frecency = source.getJSONObject("launcher")
            .getJSONObject("frecency")
        frecency.put("graphSearchEnabled", true)
        frecency.put("queryPriorEnabled", true)
        frecency.put("graphSurfacesEnabled", true)
        val keys = listOf(
            "graphSearchEnabled", "queryPriorEnabled",
            "graphSurfacesEnabled",
        )
        val share = DikcizBackupV3.shareConfiguration(source)
        keys.forEach { key ->
            assertFalse(key, share.toString().contains(key))
        }
        val full = DikcizBackupV3.fullConfiguration(source)
        val fullFrecency = full.getJSONObject("launcher")
            .getJSONObject("frecency")
        keys.forEach { key ->
            assertTrue(key, fullFrecency.getBoolean(key))
        }
        // Shared layout from a switches-on phone changes
        // nothing here: recipient's own values survive,
        // in both directions.
        val liveOn = configuration()
        val liveFrecency = liveOn.getJSONObject("launcher")
            .getJSONObject("frecency")
        keys.forEach { liveFrecency.put(it, true) }
        val mergedOn = DikcizBackupV3.mergeLiveLearning(
            liveOn, share,
        ).getJSONObject("launcher")
            .getJSONObject("frecency")
        keys.forEach { key ->
            assertTrue(key, mergedOn.getBoolean(key))
        }
        val mergedOff = DikcizBackupV3.mergeLiveLearning(
            configuration(), share,
        ).getJSONObject("launcher")
            .getJSONObject("frecency")
        keys.forEach { key ->
            assertFalse(key, mergedOff.has(key))
        }
        // Even a hostile share staged config carrying
        // the keys cannot switch learning on here when
        // live values are off/absent is covered by the
        // allowlist above; merge only takes live values.
    }

    @Test
    fun shareRestoreMergesLiveLearningBack() {
        val live = configuration()
        val staged = DikcizBackupV3.shareConfiguration(
            configuration(),
        )
        val merged = DikcizBackupV3.mergeLiveLearning(live, staged)
        val frecency = merged.getJSONObject("launcher")
            .getJSONObject("frecency")
        assertEquals(
            "com.secret.pin",
            frecency.getJSONArray("pins").getString(0),
        )
        assertTrue(merged.toString().contains("SHARE-STATE-MARKER"))
    }

    @Test
    fun v1AndV2PayloadsStillParseAndNewerIsRefused() {
        for (version in listOf(1, 2)) {
            val legacy = JSONObject()
                .put("version", version)
                .put("createdAt", 5L)
                .put("configuration", configuration())
                .put("files", files())
                .put("chat", JSONObject())
                .put("includesApiKeys", false)
            val parsed = DikcizBackupV3.parsePayload(legacy)
            assertEquals(version, parsed.version)
            assertTrue(parsed.legacySectionsIgnored)
            assertFalse(parsed.includesHistory)
        }
        val newer = JSONObject().put("version", 4)
        try {
            DikcizBackupV3.parsePayload(newer)
            fail("version 4 must be refused")
        } catch (exception: DikcizAutomationRequestException) {
            assertTrue(
                exception.message.orEmpty()
                    .contains("newer Frecency Launcher"),
            )
        }
        // Unknown v3 field refuses.
        val unknown = DikcizBackupV3.buildPayload(
            DikcizBackupV3.PayloadInput(
                DikcizBackupV3.Preset.FULL, false, 1L, "u",
                "pkg", "1", configuration(), files(),
                JSONArray(), emptyList(), emptyList(),
                DikcizBackupV3.Omitted(0, 0),
            ),
        ).put("surprise", true)
        try {
            DikcizBackupV3.parsePayload(unknown)
            fail("unknown v3 field must be refused")
            // detekt: expected refusal asserted by reaching catch
        } catch (expected: DikcizAutomationRequestException) {
            // expected
        }
    }

    @Test
    fun documentUriSchemesAndPayloadOmission() {
        val cases = mapOf(
            "https://example.com" to true,
            "HTTP://example.com" to true,
            "  https://example.com  " to true,
            "mailto:a@example.com" to true,
            "tel:+123" to true,
            "geo:1,2" to true,
            "intent://evil" to false,
            "android-app://com.example" to false,
            "content://com.example/x" to false,
            "file:///sdcard/x" to false,
            "javascript:alert(1)" to false,
            "data:text/html,x" to false,
            "frecency://tools/x" to false,
            "example.com/no-scheme" to false,
            "https://exa mple.com" to false,
        )
        for ((uri, allowed) in cases) {
            assertEquals(uri, allowed, DikcizBackupV3.uriAllowed(
                uri.trim(),
            ))
        }
        val documents = listOf(
            DikcizBackupV3.SearchDocument(
                "notes", "b", "B", "body", "",
                "intent://evil", "{\"tool\":\"x\"}", true,
            ),
            DikcizBackupV3.SearchDocument(
                "notes", "a", "A", "body", "",
                "https://example.com", "{}", true,
            ),
        )
        val (kept, omitted) = DikcizBackupV3.sanitizeDocuments(
            documents,
        )
        // Sorted by collection then ID; link and payload gone.
        assertEquals(listOf("a", "b"), kept.map { it.id })
        assertEquals("", kept[1].uri)
        assertEquals("{}", kept[1].payload)
        assertEquals(DikcizBackupV3.Omitted(1, 1), omitted)
    }

    @Test
    fun builtInCollectionsNeverExportedOrRestored() {
        // Review B2: docs/tools/files/tools@scoped are
        // derived, not owner data — dropped on export,
        // refused on parse, with the normal index shape
        // rules applied to everything else.
        val documents = DikcizBackupV3.BUILT_IN_COLLECTIONS
            .map { collection ->
                DikcizBackupV3.SearchDocument(
                    collection, "x1", "MARKER-$collection", "body",
                )
            } + DikcizBackupV3.SearchDocument(
            "notes", "n1", "OwnerDoc", "body",
        )
        val (kept, _) = DikcizBackupV3.sanitizeDocuments(
            documents,
        )
        assertEquals(listOf("notes"), kept.map { it.collection })

        fun payloadWith(
            document: DikcizBackupV3.SearchDocument,
        ): JSONObject = DikcizBackupV3.buildPayload(
            DikcizBackupV3.PayloadInput(
                DikcizBackupV3.Preset.FULL, false, 1L, "u",
                "pkg", "1", configuration(), files(),
                JSONArray(), listOf(document), emptyList(),
                DikcizBackupV3.Omitted(0, 0),
            ),
        )
        for (bad in listOf(
            DikcizBackupV3.SearchDocument(
                "tools", "x", "Spoofed", "body",
            ),
            DikcizBackupV3.SearchDocument(
                "tools@scoped", "x", "Spoofed", "body",
            ),
            DikcizBackupV3.SearchDocument(
                "docs", "x", "Spoofed", "body",
            ),
            DikcizBackupV3.SearchDocument(
                "files", "x", "Spoofed", "body",
            ),
            DikcizBackupV3.SearchDocument(
                "Bad Collection", "x", "Spoofed", "body",
            ),
            DikcizBackupV3.SearchDocument(
                "notes", "bad id!", "Spoofed", "body",
            ),
            DikcizBackupV3.SearchDocument(
                "notes", "", "Spoofed", "body",
            ),
        )) {
            try {
                DikcizBackupV3.parsePayload(payloadWith(bad))
                fail(
                    "document must refuse: " +
                        "${bad.collection}/${bad.id}",
                )
                // detekt: expected refusal asserted by reaching catch
            } catch (expected: DikcizAutomationRequestException) {
                // expected
            }
        }
    }

    @Test
    fun manifestCollectsCountsOnlyAndParsesStrictly() {
        val filesDir = temporary.newFolder("files")
        val control = File(filesDir, "control").apply { mkdirs() }
        File(control, "bridges.json").writeText(
            """{"bridges":[{"id":"BRIDGE-MARKER","token":"SECRET"}]}""",
        )
        File(control, "remote-auth.json").writeText(
            """{"grants":[{"id":"TOKEN-MARKER"},{"id":"x"}]}""",
        )
        File(control, "tasker-proxy.json").writeText(
            """{"token":"TASKER-MARKER"}""",
        )
        File(control, "audit-retention.json").writeText(
            """{"retentionDays":7,"maximumRecords":10000}""",
        )
        File(filesDir, "agent-cards-policy.json").writeText(
            """{"enabled":true,"allowlist":["CARD-MARKER"]}""",
        )
        val entries = DikcizBackupManifest.collect(filesDir)
        val json = DikcizBackupManifest.toJson(entries).toString()
        for (marker in listOf(
            "BRIDGE-MARKER", "SECRET", "TOKEN-MARKER",
            "TASKER-MARKER", "CARD-MARKER",
        )) {
            assertFalse("manifest leaked $marker", json.contains(marker))
        }
        // Default audit retention is not listed (F8).
        assertFalse(entries.any { it.id == "auditRetention" })
        assertTrue(entries.any { it.id == "bridges" })
        assertTrue(entries.any { it.id == "accessTokens" })
        assertTrue(entries.any { it.id == "taskerConnection" })
        // Round trip through the strict parser.
        assertEquals(
            entries,
            DikcizBackupManifest.parse(
                DikcizBackupManifest.toJson(entries),
            ),
        )
        // Non-default retention is listed, values are not.
        File(control, "audit-retention.json").writeText(
            """{"retentionDays":30,"maximumRecords":10000}""",
        )
        assertTrue(
            DikcizBackupManifest.collect(filesDir)
                .any { it.id == "auditRetention" },
        )
        // Free text / unknown IDs refuse.
        for (bad in listOf(
            """[{"id":"bridges","count":1,"host":"evil"}]""",
            """[{"id":"evil","count":1}]""",
            """[{"id":"bridges","count":0}]""",
            """[{"id":"bridges","count":1},{"id":"bridges","count":2}]""",
        )) {
            try {
                DikcizBackupManifest.parse(JSONArray(bad))
                fail("manifest must refuse $bad")
                // detekt: expected refusal asserted by reaching catch
            } catch (expected: DikcizAutomationRequestException) {
                // expected
            }
        }
    }

    @Test
    fun historyRowsMustBeJsonAndEmptyHistoryIsNotEffective() {
        // Review A4: garbage/empty history rows refuse at
        // parse; includesHistory with zero rows is inert.
        fun payloadWithHistory(
            history: JSONArray,
            includesHistory: Boolean,
        ): JSONObject = DikcizBackupV3.buildPayload(
            DikcizBackupV3.PayloadInput(
                DikcizBackupV3.Preset.FULL, includesHistory,
                1L, "u", "pkg", "1", configuration(), files(),
                history, emptyList(), emptyList(),
                DikcizBackupV3.Omitted(0, 0),
            ),
        )

        fun historyRow(data: ByteArray): JSONObject = JSONObject()
            .put("name", "frecency-events.json")
            .put("sha256", DikcizBackupCodec.digest(data))
            .put(
                "data",
                Base64.getEncoder().encodeToString(data),
            )

        for (bad in listOf(
            "not json {".toByteArray(),
            ByteArray(0),
            "[1,2]".toByteArray(),
        )) {
            try {
                DikcizBackupV3.parsePayload(
                    payloadWithHistory(
                        JSONArray().put(historyRow(bad)), true,
                    ),
                )
                fail("history row must refuse: ${bad.size} bytes")
                // detekt: expected refusal asserted by reaching catch
            } catch (expected: DikcizAutomationRequestException) {
                // expected
            }
        }
        // Flag set, zero rows: build and parse both inert.
        val empty = payloadWithHistory(JSONArray(), true)
        assertFalse(empty.getBoolean("includesHistory"))
        val parsedEmpty = DikcizBackupV3.parsePayload(
            JSONObject(empty.toString())
                .put("includesHistory", true),
        )
        assertFalse(parsedEmpty.includesHistory)
        // Real row: effective.
        val real = payloadWithHistory(
            JSONArray().put(
                historyRow("""{"events":[]}""".toByteArray()),
            ),
            true,
        )
        assertTrue(real.getBoolean("includesHistory"))
        assertTrue(
            DikcizBackupV3.parsePayload(real).includesHistory,
        )
    }

    @Test
    fun providerWidgetKeepDecisionTable() {
        val pre = listOf(Triple("p1", "com.example/.Widget", 42))
        assertTrue(
            DikcizBackupV3.providerWidgetKeepsId(
                "p1", "com.example/.Widget", 42, pre,
            ) { _, _ -> true },
        )
        // Cross-device: no pre-restore widget.
        assertFalse(
            DikcizBackupV3.providerWidgetKeepsId(
                "p1", "com.example/.Widget", 42, emptyList(),
            ) { _, _ -> true },
        )
        // Host no longer owns the ID.
        assertFalse(
            DikcizBackupV3.providerWidgetKeepsId(
                "p1", "com.example/.Widget", 42, pre,
            ) { _, _ -> false },
        )
        // Different provider or ID never keeps.
        assertFalse(
            DikcizBackupV3.providerWidgetKeepsId(
                "p1", "com.other/.Widget", 42, pre,
            ) { _, _ -> true },
        )
        assertFalse(
            DikcizBackupV3.providerWidgetKeepsId(
                "p1", "com.example/.Widget", 43, pre,
            ) { _, _ -> true },
        )
        val config = configuration()
        val invalidated = DikcizBackupV3.invalidateProviderWidgets(
            config, emptyList(),
        ) { _, _ -> true }
        assertEquals(1, invalidated)
        assertTrue(config.toString().contains("\"appWidgetId\":0"))
    }

    @Test
    fun envelopeRoundTripWrongPasswordAndBitFlip() {
        val plain = "payload".toByteArray(Charsets.UTF_8)
        val password = "correct horse battery".toCharArray()
        val sealed = DikcizBackupCodec.encrypt(plain, password)
        assertEquals(
            "payload",
            DikcizBackupCodec.decrypt(sealed, password)
                .toString(Charsets.UTF_8),
        )
        try {
            DikcizBackupCodec.decrypt(
                sealed, "wrong horse battery!".toCharArray(),
            )
            fail("wrong passphrase must fail")
            // detekt: expected refusal asserted by reaching catch
        } catch (expected: DikcizAutomationRequestException) {
            // expected
        }
        val flipped = sealed.copyOf()
        flipped[flipped.lastIndex] =
            (flipped[flipped.lastIndex].toInt() xor 1).toByte()
        try {
            DikcizBackupCodec.decrypt(flipped, password)
            fail("bit flip must fail")
            // detekt: expected refusal asserted by reaching catch
        } catch (expected: DikcizAutomationRequestException) {
            // expected
        }
        try {
            DikcizBackupCodec.decrypt(
                sealed.copyOf(sealed.size / 2), password,
            )
            fail("truncated archive must fail")
            // detekt: expected refusal asserted by reaching catch
        } catch (expected: DikcizAutomationRequestException) {
            // expected
        }
    }
}
