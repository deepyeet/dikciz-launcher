package org.fossify.home.dikciz

import java.io.File
import java.util.concurrent.Executor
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
            // Power mode is not a configuration field: it lives in private preferences (PL-8 8.2).
            .filter { it.kind == RowKind.SWITCH && it.id != SettingsRegistry.POWER_MODE_ROW }
            .forEach { row ->
                val occurrences = host.split(row.configKey!!).size - 1
                assertTrue(
                    "${row.configKey} wired $occurrences times",
                    occurrences >= 2,
                )
            }
    }

    /**
     * Reset list derived from the fates file, not the
     * code. Files are paths relative to filesDir; the
     * Keystore entry is "keystore:<alias>".
     */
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
                if (location == "keystore") {
                    "keystore:" + store.getString("name")
                } else {
                    assertTrue(
                        "clearedByReset outside filesDir: " +
                            location,
                        location == "filesDir" ||
                            location.startsWith("filesDir/"),
                    )
                    val dir = location
                        .removePrefix("filesDir").trim('/')
                    listOf(dir, store.getString("name"))
                        .filter { it.isNotEmpty() }
                        .joinToString("/")
                }
            }
            .toSet()
    }

    @Test
    fun resetLearnedClearsEveryStoreAndNamesFailures() {
        // F3: fates is the source of truth; one deleter
        // per file. LearnedReset deletes its paths, AG-W
        // alone deletes graph/query/key/Keystore, and the
        // old guessed names are gone everywhere.
        val derived = fatesClearedByReset()
        assertTrue(
            "surface + dock-row must be clearedByReset",
            "frecency/surface-state-v1.json" in derived &&
                "frecency-dock-row.json" in derived,
        )
        assertEquals(
            LearnedReset.storePaths.toSet(),
            derived - LearnedReset.agwStorePaths.toSet() -
                setOf(
                    "keystore:" +
                        LearnedReset.AGW_KEYSTORE_ALIAS,
                ),
        )
        assertEquals(
            LearnedReset.agwStorePaths.toSet() + setOf(
                "keystore:" + LearnedReset.AGW_KEYSTORE_ALIAS,
            ),
            derived - LearnedReset.storePaths.toSet(),
        )
        assertTrue(
            LearnedReset.storePaths.none {
                it in LearnedReset.agwStorePaths ||
                    it.contains("query")
            },
        )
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
                DikcizLearnedEpoch.current(),
            )
            DikcizDockRowState.publishDisplayed(
                DikcizDockMode.Predictive,
                listOf("com.example.app/.Main"),
                DikcizLearnedEpoch.current(),
            )
            // AG-W files: LearnedReset must not delete
            // them itself (one deleter per file, F3).
            LearnedReset.agwStorePaths.forEach { path ->
                File(dir, path).writeText("{}")
            }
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
            LearnedReset.agwStorePaths.forEach { path ->
                assertTrue(path, File(dir, path).exists())
            }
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
    fun resetOrderGraphFirstAndTimeoutNamed() {
        val dir = createTempDir("learned-reset-order")
        try {
            (LearnedReset.storePaths +
                LearnedReset.agwStorePaths).forEach { path ->
                val file = File(dir, path)
                file.parentFile?.mkdirs()
                file.writeText("{}")
            }
            val epochBefore = DikcizLearnedEpoch.current()
            var graphSawEpoch = -1L
            val result = LearnedReset.reset(dir) {
                graphSawEpoch = DikcizLearnedEpoch.current()
                LearnedReset.agwStorePaths.forEach {
                    File(dir, it).delete()
                }
                ClearResult(true, true, true)
            }
            assertEquals(epochBefore, graphSawEpoch)
            assertTrue(result.complete)
            assertTrue(
                DikcizLearnedEpoch.current() > epochBefore,
            )
            (LearnedReset.storePaths +
                LearnedReset.agwStorePaths).forEach {
                assertFalse(it, File(dir, it).exists())
            }
            // Timeout: graph part named incomplete, the
            // rest still deleted, AG-W files remain for
            // the marked later deletion.
            (LearnedReset.storePaths +
                LearnedReset.agwStorePaths).forEach { path ->
                val file = File(dir, path)
                file.parentFile?.mkdirs()
                file.writeText("{}")
            }
            val timedOut = LearnedReset.reset(dir) { null }
            assertFalse(timedOut.graphCleared)
            assertFalse(timedOut.complete)
            assertTrue(timedOut.failedPaths.isEmpty())
            LearnedReset.storePaths.forEach {
                assertFalse(it, File(dir, it).exists())
            }
            LearnedReset.agwStorePaths.forEach {
                assertTrue(it, File(dir, it).exists())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun restoreAnnouncementsDropPlannedWrites() {
        val dir = createTempDir("learned-restore-epoch")
        try {
            LearnedReset.clearAll(dir)
            val plannedEpoch = DikcizLearnedEpoch.current()
            DikcizSurfaceStateHolder.adoptInMemory(
                DikcizSurfaceStateStore.State(savedAtMs = 1L),
            )
            DikcizDockRowState.publishDisplayed(
                DikcizDockMode.Predictive,
                listOf("com.example.old/.Main"),
                plannedEpoch,
            )
            val stability = File(
                dir, "frecency-dock-stability.json",
            )
            val dockRow = File(dir, "frecency-dock-row.json")
            stability.writeText("restored-stability")
            dockRow.writeText("restored-dock-row")
            LearnedReset.onStoresReplacing()
            assertNull(DikcizSurfaceStateHolder.adoptedState())
            assertTrue(
                DikcizDockRowState.displayedKeys.isEmpty(),
            )
            assertFalse(
                DikcizDockStabilityState.writeTo(
                    dir,
                    DikcizDockStabilityState.State(
                        order = listOf("com.example.old"),
                    ),
                    plannedEpoch,
                ),
            )
            assertFalse(
                DikcizDockRowState.persistTo(
                    dir, plannedEpoch,
                ),
            )
            LearnedReset.onStoresReplaced()
            assertFalse(
                DikcizDockStabilityState.writeTo(
                    dir,
                    DikcizDockStabilityState.State(
                        order = listOf("com.example.old"),
                    ),
                    plannedEpoch,
                ),
            )
            assertEquals(
                "restored-stability", stability.readText(),
            )
            assertEquals("restored-dock-row", dockRow.readText())
        } finally {
            LearnedReset.clearAll(dir)
            dir.deleteRecursively()
        }
    }

/**
     * B1 re-review write path: a debounced surface write
     * already handed to the executor when reset deletes
     * the file must drop on its epoch check, not recreate
     * the pre-reset file (cancel only drops unstarted
     * work). A stale adopt/load after the reset is
     * rejected; a fresh adopt still writes.
     */
    @Test
    fun resetEpochDropsQueuedSurfaceWriteAndStaleAdopt() {
        val dir = createTempDir("learned-reset-epoch")
        try {
            LearnedReset.clearAll(dir)
            val scheduled = mutableListOf<() -> Unit>()
            val schedule: (Long, () -> Unit) -> () -> Unit =
                { _, action ->
                    scheduled += action
                    val cancel: () -> Unit = {}
                    cancel
                }
            val queued = mutableListOf<Runnable>()
            val executor = Executor { queued += it }
            val written =
                mutableListOf<DikcizSurfaceStateStore.State>()
            val surfaceFile = File(
                dir, DikcizSurfaceStateStore.RELATIVE_PATH,
            )
            val sink: (DikcizSurfaceStateStore.State) -> Unit =
                { state ->
                    written += state
                    surfaceFile.parentFile?.mkdirs()
                    surfaceFile.writeText(
                        DikcizSurfaceStateStore.encode(state),
                    )
                }
            val preReset = DikcizSurfaceStateStore.State(
                savedAtMs = 1_800_000_000_000L,
            )
            val epochBefore = DikcizLearnedEpoch.current()
            assertTrue(
                DikcizSurfaceStateHolder.adoptWith(
                    preReset, epochBefore, schedule, executor, sink,
                ),
            )
            assertEquals(
                preReset, DikcizSurfaceStateHolder.adoptedState(),
            )
            // Debounce elapses: the write is queued on the
            // executor but has not run when reset lands.
            assertEquals(1, scheduled.size)
            scheduled[0]()
            assertEquals(1, queued.size)
            surfaceFile.parentFile?.mkdirs()
            surfaceFile.writeText("{}")
            assertEquals(
                emptyList<String>(), LearnedReset.clearAll(dir),
            )
            assertFalse(surfaceFile.exists())
            assertNull(DikcizSurfaceStateHolder.adoptedState())
            // The queued pre-reset write now runs: dropped.
            queued.forEach { it.run() }
            queued.clear()
            assertTrue(written.isEmpty())
            assertFalse(surfaceFile.exists())
            // A pre-reset plan adopting after the reset, and
            // a load that started before it, are rejected.
            assertFalse(
                DikcizSurfaceStateHolder.adoptWith(
                    preReset, epochBefore, schedule, executor, sink,
                ),
            )
            assertEquals(1, scheduled.size)
            assertEquals(
                DikcizSurfaceStateStore.State(),
                DikcizSurfaceStateHolder.adoptLoaded(
                    preReset, epochBefore,
                ),
            )
            assertNull(DikcizSurfaceStateHolder.adoptedState())
            // A fresh adopt after the reset writes normally.
            val fresh = DikcizSurfaceStateStore.State(
                savedAtMs = 1_800_000_060_000L,
            )
            assertTrue(
                DikcizSurfaceStateHolder.adoptWith(
                    fresh, DikcizLearnedEpoch.current(),
                    schedule, executor, sink,
                ),
            )
            assertEquals(2, scheduled.size)
            scheduled[1]()
            queued.forEach { it.run() }
            assertEquals(listOf(fresh), written)
            assertTrue(surfaceFile.exists())
        } finally {
            LearnedReset.clearAll(dir)
            dir.deleteRecursively()
        }
    }

    /**
     * B1 re-review, dock row + stability: stale publish,
     * queued persist, stability write and restore after a
     * reset must not republish or recreate the cleared
     * files; fresh ones still work.
     */
    @Test
    fun resetEpochDropsDockRowAndStabilityWriteBack() {
        val dir = createTempDir("learned-reset-dock-epoch")
        try {
            LearnedReset.clearAll(dir)
            val epochBefore = DikcizLearnedEpoch.current()
            assertTrue(
                DikcizDockRowState.publish(
                    DikcizDockMode.Predictive,
                    listOf("com.example.app"), epochBefore,
                ),
            )
            assertTrue(
                DikcizDockRowState.publishDisplayed(
                    DikcizDockMode.Predictive,
                    listOf("com.example.app/.Main"), epochBefore,
                ),
            )
            assertTrue(
                DikcizDockRowState.persistTo(dir, epochBefore),
            )
            assertTrue(
                DikcizDockStabilityState.writeTo(
                    dir,
                    DikcizDockStabilityState.State(
                        order = listOf("com.example.app"),
                    ),
                    epochBefore,
                ),
            )
            val dockFile = File(dir, "frecency-dock-row.json")
            val stabilityFile =
                File(dir, "frecency-dock-stability.json")
            assertTrue(dockFile.exists())
            assertTrue(stabilityFile.exists())
            assertEquals(
                emptyList<String>(), LearnedReset.clearAll(dir),
            )
            assertFalse(dockFile.exists())
            assertFalse(stabilityFile.exists())
            // Stale publish/persist/write after the reset.
            assertFalse(
                DikcizDockRowState.publish(
                    DikcizDockMode.Predictive,
                    listOf("com.example.app"), epochBefore,
                ),
            )
            assertFalse(
                DikcizDockRowState.publishDisplayed(
                    DikcizDockMode.Predictive,
                    listOf("com.example.app/.Main"), epochBefore,
                ),
            )
            assertTrue(
                DikcizDockRowState.predictivePackages.isEmpty(),
            )
            assertTrue(DikcizDockRowState.displayedKeys.isEmpty())
            assertFalse(
                DikcizDockRowState.persistTo(dir, epochBefore),
            )
            assertFalse(
                DikcizDockStabilityState.writeTo(
                    dir,
                    DikcizDockStabilityState.State(
                        order = listOf("com.example.app"),
                    ),
                    epochBefore,
                ),
            )
            assertFalse(dockFile.exists())
            assertFalse(stabilityFile.exists())
            // A restore that started before the reset does
            // not reload a not-yet-deleted pre-reset file;
            // a current-epoch restore still loads it.
            dockFile.writeText(
                "{\"mode\":\"predictive\"," +
                    "\"keys\":[\"com.example.app/.Main\"]}",
            )
            assertFalse(
                DikcizDockRowState.restoreFrom(dir, epochBefore),
            )
            assertTrue(DikcizDockRowState.displayedKeys.isEmpty())
            assertTrue(
                DikcizDockRowState.restoreFrom(
                    dir, DikcizLearnedEpoch.current(),
                ),
            )
            assertEquals(
                listOf("com.example.app/.Main"),
                DikcizDockRowState.displayedKeys,
            )
            // Fresh publish + persist after the reset works.
            DikcizDockRowState.clear()
            assertTrue(
                DikcizDockRowState.publishDisplayed(
                    DikcizDockMode.Recents,
                    listOf("com.example.fresh/.Main"),
                    DikcizLearnedEpoch.current(),
                ),
            )
            assertTrue(
                DikcizDockRowState.persistTo(
                    dir, DikcizLearnedEpoch.current(),
                ),
            )
            assertTrue(
                dockFile.readText().contains("com.example.fresh"),
            )
        } finally {
            LearnedReset.clearAll(dir)
            dir.deleteRecursively()
        }
    }

    /** Result-epoch wiring the unit tests cannot reach. */
    @Test
    fun dockResultEpochGateIsWired() {
        val activity = source("DikcizHomeActivity.kt")
        assertTrue(
            activity.contains(
                "val learnedEpoch = DikcizLearnedEpoch.current()",
            ),
        )
        assertTrue(
            activity.contains(
                "isCurrent(result.learnedEpoch)) return",
            ),
        )
        val coordinator = source("DikcizSurfaceCoordinator.kt")
        assertTrue(
            coordinator.contains("result.learnedEpoch"),
        )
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
