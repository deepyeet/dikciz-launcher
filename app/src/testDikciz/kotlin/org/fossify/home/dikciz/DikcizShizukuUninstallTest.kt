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
 * 0.93.0 regressions: uninstall permission + outcome honesty,
 * and the Shizuku shell-uid bridge state/gate/denylist rules.
 */
class DikcizShizukuUninstallTest {

    private fun dikcizManifest(): String {
        val candidates = listOf(
            File("src/dikciz/AndroidManifest.xml"),
            File("app/src/dikciz/AndroidManifest.xml"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("dikciz manifest not found from ${File(".").absolutePath}")
        return file.readText()
    }

    @Test
    fun uninstallPermissionIsDeclaredNotStripped() {
        val manifest = dikcizManifest()
        assertTrue(
            manifest.contains(
                "<uses-permission " +
                    "android:name=\"android.permission." +
                    "REQUEST_DELETE_PACKAGES\" />",
            ),
        )
        assertFalse(
            "REQUEST_DELETE_PACKAGES must not be stripped; " +
                "without it ACTION_DELETE shows no dialog",
            manifest.contains(
                "REQUEST_DELETE_PACKAGES\" tools:node=\"remove\"",
            ),
        )
    }

    @Test
    fun shizukuManifestSurfaceIsPresent() {
        val manifest = dikcizManifest()
        assertTrue(
            manifest.contains(
                "moe.shizuku.manager.permission.API_V23",
            ),
        )
        assertTrue(manifest.contains("rikka.shizuku.ShizukuProvider"))
        assertTrue(
            manifest.contains(
                "<package android:name=" +
                    "\"moe.shizuku.privileged.api\" />",
            ),
        )
    }

    @Test
    fun uninstallDispatchIsNotASuccessOutcome() {
        assertEquals(
            "uninstall_confirmation_requested",
            DikcizAppActionOutcome.UNINSTALL_REQUESTED,
        )
        assertFalse(
            DikcizAppActionOutcome.UNINSTALL_REQUESTED in
                DikcizAppActionOutcome.SUCCESSFUL_OUTCOMES,
        )
    }

    @Test
    fun uninstallOutcomeComesFromObservation() {
        assertEquals(
            DikcizUninstallObservation.REMOVED,
            DikcizUninstallObservation.classify(false, 0),
        )
        assertEquals(
            DikcizUninstallObservation.PENDING,
            DikcizUninstallObservation.classify(true, 1_000),
        )
        assertEquals(
            DikcizUninstallObservation.NOT_OBSERVED,
            DikcizUninstallObservation.classify(
                true,
                DikcizUninstallObservation.WINDOW_MILLISECONDS,
            ),
        )
    }

    private fun classify(
        gateEnabled: Boolean = true,
        installed: Boolean = true,
        running: Boolean = true,
        serverUid: Int? = DikcizShizukuClient.SHELL_UID,
        serverVersion: Int? = 13,
        permissionGranted: Boolean = true,
    ): String = DikcizShizukuClient.classify(
        gateEnabled = gateEnabled,
        corrupt = false,
        installed = installed,
        running = running,
        serverUid = serverUid,
        serverVersion = serverVersion,
        preV11 = false,
        permissionGranted = permissionGranted,
    )

    @Test
    fun shizukuStatesAreLiveAndHonest() {
        assertEquals(
            DikcizShizukuClient.STATE_READY, classify(),
        )
        assertEquals(
            DikcizShizukuClient.STATE_DISABLED,
            classify(gateEnabled = false),
        )
        assertEquals(
            DikcizShizukuClient.STATE_NOT_INSTALLED,
            classify(installed = false, running = false),
        )
        // Reboot degradation: installed but server dead is
        // not_running, never ready from cache.
        assertEquals(
            DikcizShizukuClient.STATE_NOT_RUNNING,
            classify(running = false, serverUid = null),
        )
        assertEquals(
            DikcizShizukuClient.STATE_PERMISSION_REQUIRED,
            classify(permissionGranted = false),
        )
        // Root-mode server is refused, not silently upgraded.
        assertEquals(
            DikcizShizukuClient.STATE_ROOT_REFUSED,
            classify(serverUid = DikcizShizukuClient.ROOT_UID),
        )
        assertEquals(
            DikcizShizukuClient.STATE_VERSION_UNSUPPORTED,
            classify(serverVersion = 10),
        )
    }

    @Test
    fun shizukuDenylistFloorRefusesDestructiveCommands() {
        for (command in listOf(
            "pm uninstall com.example.app",
            "cmd package uninstall com.example.app",
            "pm clear com.example.app",
            "reboot",
            "rm -rf /",
            "mkfs.ext4 /dev/block/sda",
            "dd if=/dev/zero of=/dev/block/sda",
            "echo hi; pm uninstall com.example.app",
        )) {
            assertNotNull(
                "should refuse: $command",
                DikcizShizukuClient.refusedReason(command),
            )
        }
        for (command in listOf(
            "id",
            "pm list packages",
            "am force-stop com.example.app",
            "settings get global adb_enabled",
            "dumpsys package com.example.app",
        )) {
            assertNull(
                "should allow: $command",
                DikcizShizukuClient.refusedReason(command),
            )
        }
    }

    @Test
    fun legacyShizukuStateCannotEnableTheGate() {
        val legacy = JSONObject(
            """
            {"version":1,
             "shizuku":{"enabled":true,"epoch":123},
             "rootServerAllowed":true}
            """.trimIndent(),
        )
        val state = DikcizPrivileged.parse(legacy)
        assertFalse(state.shizuku.enabled)
        // Round-trip: new gate persists under its own key and
        // legacy keys are dropped.
        val enabled = state.copy(
            shizuku = DikcizPrivileged.GateState(
                enabled = true, epoch = 42,
            ),
        )
        val document = DikcizPrivileged.toDocument(enabled)
        assertTrue(document.has("shizukuGate"))
        assertFalse(document.has("shizuku"))
        assertFalse(document.has("rootServerAllowed"))
        assertTrue(DikcizPrivileged.parse(document).shizuku.enabled)
    }

    @Test
    fun shellBackendCellsPartitionTheRegistry() {
        val shellCells = DikcizCommandRegistry.CELLS
            .filter { it.type == "shell" }
        assertEquals(12, shellCells.size)
        assertTrue(
            shellCells.any {
                it.predicate["backend"] == "shizuku"
            },
        )
        assertEquals(
            DikcizDockToggle.Shizuku,
            DikcizDockToggle.fromPersistedValue("shizuku"),
        )
    }

    @Test
    fun bridgeSwitchesSeedIntoExistingLayoutOnce() {
        val existing = listOf(
            DikcizChromeShortcut.action(
                DikcizChromeAction.AppDrawer,
            ),
            DikcizChromeShortcut.toggle(DikcizDockToggle.Mcp),
        )
        val seeded = DikcizChromeConfiguration
            .seedBridgeToggles(existing)
        assertEquals(existing, seeded.take(existing.size))
        assertEquals(
            listOf(
                DikcizDockToggle.Shizuku,
                DikcizDockToggle.Termux,
            ),
            seeded.drop(existing.size).map { it.toggle },
        )
        // Already placed: untouched. Full row: untouched.
        // Deliberately empty: stays empty.
        assertEquals(
            seeded,
            DikcizChromeConfiguration.seedBridgeToggles(seeded),
        )
        val full = List(
            DikcizChromeConfiguration.MAXIMUM_CHROME_SHORTCUTS,
        ) {
            DikcizChromeShortcut.action(
                DikcizChromeAction.AppDrawer,
            )
        }
        assertEquals(
            full,
            DikcizChromeConfiguration.seedBridgeToggles(full),
        )
        assertTrue(
            DikcizChromeConfiguration
                .seedBridgeToggles(emptyList()).isEmpty(),
        )
        // Codec: pre-marker layout gains switches; once the
        // marker persists, removal sticks.
        val legacy = JSONObject(
            "{\"chrome\":{\"chromeShortcuts\":" +
                "[{\"kind\":\"action\"," +
                "\"action\":\"appDrawer\"}]}}",
        )
        val migrated = DikcizChromeCodec
            .parseOptional(legacy, "launcher")
        assertEquals(
            listOf(
                DikcizDockToggle.Shizuku,
                DikcizDockToggle.Termux,
            ),
            migrated.chromeShortcuts.mapNotNull { it.toggle },
        )
        val removed = migrated.copy(
            chromeShortcuts = migrated.chromeShortcuts
                .filter { it.toggle == null },
        )
        val roundTripped = DikcizChromeCodec.parseOptional(
            JSONObject().put(
                DikcizChromeCodec.CHROME_KEY,
                with(DikcizChromeCodec) { removed.toJson() },
            ),
            "launcher",
        )
        assertTrue(
            roundTripped.chromeShortcuts
                .none { it.toggle != null },
        )
    }

    @Test
    fun termuxTileStateIsLiveAndHonest() {
        val play = DikcizBridges.classifyTermuxApi(
            installed = true,
            versionName = "googleplay.2026.10.09",
            permissionDefined = false,
            servicePresent = false,
        )
        val playTile = DikcizToggleLogic.termuxState(
            bridgeEnabled = true, corrupt = false,
            api = play, permissionGranted = false,
        )
        assertEquals(false, playTile.on)
        assertTrue(playTile.detail.contains("Google Play"))
        val fdroid = DikcizBridges.classifyTermuxApi(
            installed = true,
            versionName = "0.118.0",
            permissionDefined = true,
            servicePresent = true,
        )
        assertEquals(
            false,
            DikcizToggleLogic.termuxState(
                bridgeEnabled = true, corrupt = false,
                api = fdroid, permissionGranted = false,
            ).on,
        )
        val ready = DikcizToggleLogic.termuxState(
            bridgeEnabled = true, corrupt = false,
            api = fdroid, permissionGranted = true,
        )
        assertEquals(true, ready.on)
        assertTrue(
            ready.detail.contains("unverifiable before a run"),
        )
        assertEquals(
            DikcizDockToggle.Termux,
            DikcizDockToggle.fromPersistedValue("termux"),
        )
    }

    @Test
    fun shizukuToggleTileNeverClaimsReadyWhenNotReady() {
        val notRunning = DikcizShizukuClient.Status(
            state = DikcizShizukuClient.STATE_NOT_RUNNING,
            gateEnabled = true,
            installed = true,
            running = false,
            permissionGranted = false,
            serverUid = null,
            serverVersion = null,
        )
        val tile = DikcizToggleLogic.shizukuState(notRunning)
        assertEquals(false, tile.on)
        assertTrue(tile.detail.contains("not running"))
        val ready = notRunning.copy(
            state = DikcizShizukuClient.STATE_READY,
            running = true,
            permissionGranted = true,
            serverUid = DikcizShizukuClient.SHELL_UID,
            serverVersion = 13,
        )
        assertEquals(
            true, DikcizToggleLogic.shizukuState(ready).on,
        )
    }
}
