package org.fossify.home.dikciz

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * T10 lifecycle: self-healing guard, update awareness parsing,
 * NAS backup target/retention rules, config sync CAS/conflict
 * decisions, token lifecycle classification and dormant grants.
 * Pure logic; transport and Keystore paths share these units.
 */
class DikcizT10Test {
    @Before
    fun installEmptyPolicy() {
        DikcizPolicy.installForTest(DikcizPolicy.emptyDocument())
        DikcizLifecycle.resetForTest()
        DikcizLifecycleHealth.resetForTest()
    }

    @Test
    fun versionCompareOrdersReleases() {
        assertTrue(
            DikcizLifecycle.compareVersions("0.50.0", "0.49.2") > 0,
        )
        assertTrue(
            DikcizLifecycle.compareVersions("v1.0.0", "0.99.9") > 0,
        )
        assertEquals(
            0,
            DikcizLifecycle.compareVersions("0.50.0", "v0.50.0"),
        )
        assertTrue(
            DikcizLifecycle.compareVersions("0.49.2", "0.50.0") < 0,
        )
    }

    @Test
    fun githubReleaseParsingExtractsApkDigest() {
        val release = DikcizLifecycle.parseGithubRelease(
            JSONObject(
                """
                {"tag_name":"v0.51.0","html_url":"https://example.invalid/r",
                 "assets":[
                   {"name":"notes.txt","browser_download_url":"https://example.invalid/n"},
                   {"name":"frecency.apk",
                    "browser_download_url":"https://example.invalid/a.apk",
                    "digest":"sha256:${"a".repeat(64)}"}]}
                """.trimIndent(),
            ),
        )
        assertEquals("0.51.0", release.latestVersion)
        assertEquals("a".repeat(64), release.apkSha256)
        assertTrue(release.apkUrl.endsWith("a.apk"))
    }

    @Test
    fun manifestParsingRejectsMissingVersionAndBadDigest() {
        val release = DikcizLifecycle.parseManifest(
            JSONObject(
                """{"version":"0.51.0","versionCode":510,
                    "apkSha256":"not-a-digest"}""",
            ),
        )
        assertEquals(510L, release.latestVersionCode)
        assertEquals("", release.apkSha256)
        try {
            DikcizLifecycle.parseManifest(JSONObject("{}"))
            fail("manifest without version must fail")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun httpsUrlValidationRefusesCredentialsAndPlainHttp() {
        DikcizLifecycle.validateHttpsUrl(
            "https://nas.local:8443/dav/frecency",
        )
        for (bad in listOf(
            "http://nas.local/dav",
            "https://user:pass@nas.local/dav",
            "https://nas.local/dav#fragment",
            "https:///dav",
            "https://nas.local/dav path",
        )) {
            try {
                DikcizLifecycle.validateHttpsUrl(bad)
                fail("must refuse $bad")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun folderTargetMustStayUnderSharedStorageOutsideConfig() {
        val root = "/storage/emulated/0"
        val config = "/storage/emulated/0/Dikciz"
        assertEquals(
            "/storage/emulated/0/Backups/frecency",
            DikcizLifecycle.validateFolderPath(
                "/storage/emulated/0/Backups/frecency/",
                root, config,
            ),
        )
        for (bad in listOf(
            "/data/data/evil",
            "/storage/emulated/0/Dikciz/backups",
            "/storage/emulated/0/Dikciz",
            "/storage/emulated/0/../etc",
            "relative/path",
        )) {
            try {
                DikcizLifecycle.validateFolderPath(bad, root, config)
                fail("must refuse $bad")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun retentionKeepsNewestAndNeverTouchesOtherFiles() {
        val names = listOf(
            "frecency-backup-a1b2c3d4-20261201000000-aaaaaaaa.dikciz-backup",
            "frecency-backup-a1b2c3d4-20261202000000-bbbbbbbb.dikciz-backup",
            "frecency-backup-a1b2c3d4-20261203000000-cccccccc.dikciz-backup",
            "frecency-sync-a1b2c3d4-20261203000000-dddddddd.dikciz-backup",
            "important.txt",
            "frecency-sync-manifest.json",
        )
        assertEquals(
            listOf(
                "frecency-backup-a1b2c3d4-20261201000000-aaaaaaaa.dikciz-backup",
            ),
            DikcizLifecycle.retentionDeletions(
                names, DikcizLifecycle.BACKUP_PREFIX, retention = 2,
            ),
        )
        // The just-written bundle is never pruned by its own run.
        assertTrue(
            DikcizLifecycle.retentionDeletions(
                names,
                DikcizLifecycle.BACKUP_PREFIX,
                retention = 1,
                keep = setOf(
                    "frecency-backup-a1b2c3d4-20261201000000-aaaaaaaa.dikciz-backup",
                ),
            ).none { it.contains("20261201") },
        )
    }

    @Test
    fun syncRelationshipCoversConflictStates() {
        assertEquals(
            "no_remote",
            DikcizLifecycle.syncRelationship("a", "", ""),
        )
        assertEquals(
            "in_sync",
            DikcizLifecycle.syncRelationship("a", "x", "a"),
        )
        assertEquals(
            "behind",
            DikcizLifecycle.syncRelationship("a", "a", "b"),
        )
        assertEquals(
            "ahead",
            DikcizLifecycle.syncRelationship("b", "a", "a"),
        )
        assertEquals(
            "diverged",
            DikcizLifecycle.syncRelationship("b", "a", "c"),
        )
        assertEquals(
            "unknown_base",
            DikcizLifecycle.syncRelationship("b", "", "c"),
        )
    }

    @Test
    fun tokenLifecycleClassification() {
        val now = 1_800_000_000_000L
        val day = 86_400_000L
        val policy = DikcizLifecycle.TokenPolicy(
            expiryWarningDays = 14, rotationAgeDays = 90,
        )
        fun view(
            createdAt: Long = now - day,
            rotatedAt: Long = 0,
            expiresAt: Long = 0,
            enabled: Boolean = true,
            effective: Boolean = true,
            lineageMissing: Boolean = false,
        ) = DikcizLifecycle.tokenLifecycleView(
            createdAt, rotatedAt, expiresAt, enabled, effective,
            lineageMissing, now, policy,
        )
        assertEquals("active", view().state)
        assertEquals(
            "expired",
            view(expiresAt = now - day).state,
        )
        assertEquals(
            "expiring_soon",
            view(expiresAt = now + 3 * day).state,
        )
        assertEquals(3L, view(expiresAt = now + 3 * day).expiresInDays)
        assertEquals(
            "rotation_due",
            view(createdAt = now - 100 * day).state,
        )
        // A recent rotation resets credential age.
        assertEquals(
            "active",
            view(
                createdAt = now - 100 * day,
                rotatedAt = now - day,
            ).state,
        )
        assertEquals("disabled", view(enabled = false).state)
        assertEquals(
            "effectively_disabled",
            view(effective = false).state,
        )
        assertEquals(
            "lineage_missing",
            view(lineageMissing = true).state,
        )
    }

    @Test
    fun crashLoopGuardDegradesAfterBoundedHeals() {
        val now = 1_000_000L
        assertFalse(
            DikcizLifecycle.degradedAfterHeals(
                listOf(now - 1000, now - 2000), now,
            ),
        )
        assertTrue(
            DikcizLifecycle.degradedAfterHeals(
                (1..5).map { now - it * 1000L }, now,
            ),
        )
        // Old heals outside the window do not degrade.
        assertFalse(
            DikcizLifecycle.degradedAfterHeals(
                (1..5).map { now - 700_000L - it }, now,
            ),
        )
    }

    @Test
    fun secretWrapRoundTripAndTamperRefusal() {
        val key = DikcizLifecycle.softwareKeyForTest()
        val wrapped = DikcizLifecycle.wrapWithKey(
            key, "correct horse battery staple",
        )
        assertFalse(wrapped.contains("correct"))
        assertEquals(
            "correct horse battery staple",
            DikcizLifecycle.unwrapWithKey(key, wrapped),
        )
        try {
            DikcizLifecycle.unwrapWithKey(
                key,
                wrapped.dropLast(4) + "AAAA",
            )
            fail("tampered wrapped secret must fail")
        } catch (_: Exception) {
            // expected: GCM tag mismatch
        }
    }

    @Test
    fun stateDocumentRoundTripAndStrictParse() {
        val state = DikcizLifecycle.State(
            deviceId = "123e4567-e89b-12d3-a456-426614174000",
            updateSource = DikcizLifecycle.UpdateSource(
                kind = "github",
                url = "https://api.github.com/repos/x/y/releases/latest",
                checkIntervalHours = 24,
            ),
            backupTarget = DikcizLifecycle.BackupTarget(
                kind = "folder",
                folderPath = "/storage/emulated/0/Backups",
            ),
            watchPackages = listOf("com.example.app"),
            watchBaselines = mapOf("com.example.app" to 42L),
            epoch = 123,
            reaffirmedHolders = setOf("token:0123456789abcdef"),
        )
        val parsed = DikcizLifecycle.parse(
            DikcizLifecycle.toDocument(state),
        )
        assertEquals(state, parsed)
        val tampered = DikcizLifecycle.toDocument(state)
            .put("surprise", true)
        try {
            DikcizLifecycle.parse(tampered)
            fail("unknown fields must fail closed")
        } catch (_: Exception) {
            // expected
        }
        val badUrl = DikcizLifecycle.toDocument(
            state.copy(
                updateSource = DikcizLifecycle.UpdateSource(
                    kind = "manifest",
                    url = "http://example.invalid/m.json",
                ),
            ),
        )
        try {
            DikcizLifecycle.parse(badUrl)
            fail("plain-http source must fail closed")
        } catch (_: Exception) {
            // expected
        }
    }

    @Test
    fun materialChangeBumpsEpochAndClearsReaffirmations() {
        val state = DikcizLifecycle.State(
            epoch = 100,
            reaffirmedHolders = setOf("script:a"),
        )
        val changed = DikcizLifecycle.materialChange(state, now = 200)
        assertEquals(200L, changed.epoch)
        assertTrue(changed.reaffirmedHolders.isEmpty())
    }

    @Test
    fun dormantGateSuspendsPreEpochHoldersOnly() {
        DikcizLifecycle.resetForTest(
            DikcizLifecycle.State(epoch = 1_000),
        )
        val oldToken = DikcizActor.token(
            DikcizRemoteAccess(
                "0123456789abcdef", "old",
                setOf("command.nasBackupRun"),
                createdAt = 500,
            ) { true },
        )
        try {
            DikcizLifecycle.requireNotDormant(oldToken)
            fail("pre-epoch holder must suspend")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(
                DikcizLifecycle.ERROR_SUSPENDED, exception.code,
            )
        }
        val newToken = DikcizActor.token(
            DikcizRemoteAccess(
                "0123456789abcdef", "new",
                setOf("command.nasBackupRun"),
                createdAt = 1_500,
            ) { true },
        )
        DikcizLifecycle.requireNotDormant(newToken)
        // Scripts always suspend until reaffirmed (no creation time).
        try {
            DikcizLifecycle.requireNotDormant(
                DikcizActor.script(
                    "backup-script",
                    setOf("commandLifecycle.run"),
                ),
            )
            fail("script holder must suspend")
        } catch (exception: DikcizAutomationRequestException) {
            assertEquals(
                DikcizLifecycle.ERROR_SUSPENDED, exception.code,
            )
        }
        DikcizLifecycle.resetForTest(
            DikcizLifecycle.State(
                epoch = 1_000,
                reaffirmedHolders = setOf(
                    "token:0123456789abcdef", "script:backup-script",
                ),
            ),
        )
        DikcizLifecycle.requireNotDormant(oldToken)
        DikcizLifecycle.requireNotDormant(
            DikcizActor.script(
                "backup-script", setOf("commandLifecycle.run"),
            ),
        )
        // Owner is never suspended.
        DikcizLifecycle.requireNotDormant(
            DikcizActor.ownerUi("lifecycle"),
        )
    }

    @Test
    fun registryCellsAndGrantsAreClassified() {
        for (type in DikcizLifecycle.TYPES) {
            assertTrue(
                "no cells for $type",
                DikcizCommandRegistry.cells(type).isNotEmpty(),
            )
            for (cell in DikcizCommandRegistry.cells(type)) {
                assertFalse(cell.widgetAllowed)
                assertFalse(cell.customAppAllowed)
            }
        }
        assertEquals(
            3,
            DikcizCommandRegistry.cells("nasBackupRun").size,
        )
        assertEquals(
            2,
            DikcizCommandRegistry.cells("tokenLifecycle").size,
        )
        // Administration is owner-only: explicit grants inert.
        val scoped = DikcizRemoteAccess(
            "0123456789abcdef", "scoped",
            setOf(
                "command.lifecycleGet", "command.lifecycleUpdate",
                "lifecycle.read",
            ),
        ) { true }
        assertFalse(
            DikcizRemotePolicy.permits(
                scoped, "lifecycleGet", JSONObject(),
            ),
        )
        assertFalse(
            DikcizRemotePolicy.permits(
                scoped, "lifecycleUpdate", JSONObject(),
            ),
        )
        assertTrue(
            DikcizRemotePolicy.permits(
                scoped, "lifecycleStatus", JSONObject(),
            ),
        )
        // The read bundle does not reach egress/backup/sync/token.
        for (type in listOf(
            "updateCheck", "nasBackupRun", "configSyncPublish",
            "configSyncApply", "tokenLifecycle", "listenerHeal",
        )) {
            assertFalse(
                "lifecycle.read must not permit $type",
                DikcizRemotePolicy.permits(
                    scoped, type,
                    JSONObject().put("action", "status"),
                ),
            )
        }
    }

    @Test
    fun heartbeatPayloadCarriesHealthOnly() {
        val payload = DikcizLifecycle.heartbeatPayload(
            instanceId = "instance-1",
            version = "0.50.0",
            health = DikcizLifecycleHealth.document(owner = false),
            auditChainHead = JSONObject().put("head", "abc"),
            now = 123,
        )
        val text = payload.toString()
        assertTrue(text.contains("frecency-heartbeat"))
        assertFalse(text.contains("listenAddress"))
        assertFalse(text.contains("passphrase"))
        assertFalse(text.contains("backupTarget"))
    }

    @Test
    fun updateValidationRejectsUnknownAndShortPassphrase() {
        DikcizLifecycleCommands.validate(
            "lifecycleUpdate",
            JSONObject().put(
                "watchPackages",
                org.json.JSONArray(listOf("com.example.app")),
            ),
        )
        try {
            DikcizLifecycleCommands.validate(
                "lifecycleUpdate",
                JSONObject().put("backupPassphrase", "short"),
            )
            fail("short passphrase must fail")
        } catch (_: DikcizAutomationRequestException) {
            // expected
        }
        try {
            DikcizLifecycleCommands.validate(
                "tokenLifecycle",
                JSONObject().put("action", "status")
                    .put("ids", org.json.JSONArray()),
            )
            fail("status with ids must fail")
        } catch (_: DikcizAutomationRequestException) {
            // expected
        }
    }
}
