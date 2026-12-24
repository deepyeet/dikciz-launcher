package org.fossify.home.dikciz

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P3a-T4 consumer screens: coverage, reset, crash report. */
class SettingsConsumerTest {

    private fun source(name: String): String = listOf(
        File("app/src/dikciz/kotlin/org/fossify/home/dikciz/$name"),
        File("src/dikciz/kotlin/org/fossify/home/dikciz/$name"),
    ).first { it.isFile }.readText()

    @Test
    fun everyBooleanConfigFieldHasRowOrException() {
        val chrome = Regex("val (\\w+): Boolean")
            .findAll(
                source("DikcizChrome.kt")
                    .substringAfter(
                        "data class DikcizChromeConfiguration(",
                    )
                    .substringBefore(") {"),
            )
            .map { "chrome.${it.groupValues[1]}" }.toSet()
        val frecency = Regex("val (\\w+): Boolean")
            .findAll(
                source("DikcizFrecency.kt")
                    .substringAfter(
                        "data class DikcizFrecencyConfiguration(",
                    )
                    .substringBefore(") {"),
            )
            .map { "frecency.${it.groupValues[1]}" }.toSet()
        // Migration marker, not a user setting.
        val exceptions = setOf("chrome.bridgeTogglesSeeded")
        val rowKeys = SettingsRegistry.rows
            .mapNotNull { it.configKey }.toSet()
        val missing = (chrome + frecency) - exceptions - rowKeys
        assertTrue("boolean fields without a row: $missing",
            missing.isEmpty())
        // Every switch row wires the same field in the host.
        val host = source("FrecencySettingsHost.kt")
        SettingsRegistry.rows
            .filter { it.kind == RowKind.SWITCH }
            .forEach { row ->
                val occurrences = host.split(row.configKey!!).size - 1
                assertTrue(
                    "${row.configKey} wired $occurrences times",
                    occurrences >= 2,
                )
            }
    }

    /** Reset list derived from the fates file, not the code. */
    private fun fatesClearedByReset(): Set<String> {
        val stream = javaClass.getResourceAsStream(
            "/private-store-fates-v1.json",
        ) ?: error("private-store-fates-v1.json missing")
        val stores = JSONObject(
            stream.bufferedReader().use { it.readText() },
        ).getJSONArray("stores")
        return (0 until stores.length())
            .map { stores.getJSONObject(it) }
            .filter { it.optBoolean("clearedByReset") }
            .map { store ->
                val location = store.getString("location")
                assertTrue(
                    "clearedByReset outside filesDir: $location",
                    location == "filesDir" ||
                        location.startsWith("filesDir/"),
                )
                val dir = location.removePrefix("filesDir")
                    .trim('/')
                listOf(dir, store.getString("name"))
                    .filter { it.isNotEmpty() }
                    .joinToString("/")
            }
            .toSet()
    }

    @Test
    fun resetLearnedClearsEveryStoreAndNamesFailures() {
        // B1: the fates file is the source of truth (IF-11);
        // LearnedReset may only add the AG-W candidate names
        // whose fates rows are still name-TBD.
        val derived = fatesClearedByReset()
        assertTrue(
            "surface + dock-row must be clearedByReset",
            "frecency/surface-state-v1.json" in derived &&
                "frecency-dock-row.json" in derived,
        )
        assertEquals(
            setOf("query-memory", "query-memory-salt"),
            LearnedReset.storePaths.toSet() - derived,
        )
        assertTrue(derived.all { it in LearnedReset.storePaths })
        val dir = createTempDir("learned-reset")
        try {
            LearnedReset.storePaths.forEach { path ->
                val file = File(dir, path)
                file.parentFile?.mkdirs()
                file.writeText("{}")
            }
            // In-memory holders hold pre-reset state (B1).
            DikcizSurfaceStateHolder.adoptInMemory(
                DikcizSurfaceStateStore.State(savedAtMs = 1L),
            )
            DikcizDockRowState.publish(
                DikcizDockMode.Predictive,
                listOf("com.example.app"),
            )
            DikcizDockRowState.publishDisplayed(
                DikcizDockMode.Predictive,
                listOf("com.example.app/.Main"),
            )
            // Pins/layout are config files, not learned stores.
            val config = File(dir, "config.json")
            config.writeText("{}")
            assertEquals(emptyList<String>(),
                LearnedReset.clearAll(dir))
            LearnedReset.storePaths.forEach { path ->
                assertFalse(path, File(dir, path).exists())
            }
            assertNull(DikcizSurfaceStateHolder.adoptedState())
            assertTrue(DikcizDockRowState.predictivePackages.isEmpty())
            assertTrue(DikcizDockRowState.displayedKeys.isEmpty())
            assertNull(DikcizDockRowState.displayedMode)
            assertTrue(config.exists())
            // A store that cannot be deleted is named.
            val stuck = File(dir, "frecency-events.json")
            stuck.mkdirs()
            File(stuck, "child").writeText("x")
            assertEquals(
                listOf("frecency-events.json"),
                LearnedReset.clearAll(dir),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun crashReportCarriesNoMessageDeviceOrPaths() {
        val cause = IllegalStateException(
            "token=SECRET_MARKER at /home/user/secret.txt",
        )
        val mid = RuntimeException("package com.example.secret", cause)
        val top = IllegalArgumentException(
            "address 192.168.1.1 SECRET_MARKER", mid,
        )
        val report = CrashReport.build(
            "1.2.3", "dikciz", "15", "2026-12-24", top,
        )
        assertTrue(report.contains("1.2.3"))
        assertTrue(report.contains("dikciz"))
        assertTrue(report.contains("2026-12-24"))
        assertTrue(report.contains("IllegalArgumentException"))
        assertTrue(report.contains("Caused by:"))
        listOf(
            "SECRET_MARKER", "/home/user", "com.example.secret",
            "192.168.1.1", "token=",
        ).forEach { marker ->
            assertFalse("marker $marker leaked",
                report.contains(marker))
        }
        val none = CrashReport.build(
            "1.2.3", "dikciz", "15", "2026-12-24", null,
        )
        assertTrue(none.contains("No crash recorded."))
    }

    @Test
    fun crashReportFromFileDropsHeaderAndMessages() {
        val text = """
            time=2026-12-24T13:00:00Z
            thread=main
            appVersion=1.2.3
            device=SECRET_DEVICE
            android=15 sdk=35
            messages=redacted
            ---
            java.lang.IllegalStateException: SECRET_MARKER
            	at org.example.Foo.bar(Foo.kt:42)
            Caused by: java.io.IOException: /secret/path
            	at org.example.Baz.qux(Baz.kt:7)
        """.trimIndent()
        val report = CrashReport.fromCrashFile(text, "dikciz")
        assertTrue(report.contains("App version: 1.2.3"))
        assertTrue(report.contains("Android version: 15"))
        assertTrue(report.contains("Date: 2026-12-24"))
        assertTrue(report.contains("org.example.Foo.bar:42"))
        assertTrue(report.contains("Caused by: java.io.IOException"))
        listOf("SECRET_DEVICE", "SECRET_MARKER", "/secret/path",
            "13:00", "sdk=").forEach { marker ->
            assertFalse("marker $marker leaked",
                report.contains(marker))
        }
    }

    @Test
    fun gridPreviewIsCalculatedAndApplyUsesExistingSave() {
        val host = source("FrecencySettingsHost.kt")
        assertTrue(host.contains("reflowNativeGrid"))
        assertTrue(host.contains("evictedGridWidgets"))
        assertTrue(host.contains("saveSettingsGrid(gridInputs)"))
        // Preview never writes configuration.
        val preview = host.substringAfter("gridPreviewText")
            .substringBefore("renderLearnedSection")
        assertFalse(preview.contains("updateConfiguration"))
        assertFalse(preview.contains("applyNativeGrid"))
    }
}
