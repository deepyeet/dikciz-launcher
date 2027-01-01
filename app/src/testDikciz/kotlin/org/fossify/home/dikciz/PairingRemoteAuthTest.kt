package org.fossify.home.dikciz

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.Base64
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * C2 typed-code pairing: the client makes its own secret,
 * the owner types its fingerprint code into the phone and
 * chooses grants and duration, and the first ordinary login
 * claims them. No unauthenticated endpoint exists; every
 * refusal below must create no token.
 */
class PairingRemoteAuthTest {

    @Test
    fun sharedVectorsMatchPython() {
        val file = listOf(
            File("../tests/fixtures/pairing-vectors.json"),
            File("tests/fixtures/pairing-vectors.json"),
        ).first { it.isFile }
        val document = JSONObject(file.readText(Charsets.UTF_8))
        val vectors = document.getJSONArray("vectors")
        for (index in 0 until vectors.length()) {
            val vector = vectors.getJSONObject(index)
            val token = vector.getString("token")
            assertEquals(
                vector.getString("code"),
                FrecencyPairCode.codeForToken(token),
            )
            assertEquals(
                vector.getString("normalized"),
                FrecencyPairCode.normalize(vector.getString("code")),
            )
            assertTrue(
                FrecencyPairCode.hasValidCheck(
                    vector.getString("normalized"),
                ),
            )
            // Case, spaces and hyphens are ignored.
            assertEquals(
                vector.getString("normalized"),
                FrecencyPairCode.normalize(
                    vector.getString("code").lowercase()
                        .replace("-", " "),
                ),
            )
        }
        assertFalse(
            FrecencyPairCode.hasValidCheck(
                document.getString("invalidCheck"),
            ),
        )
    }

    @Test
    fun rightCodeConnectsOnceWithChosenGrantsAndExpiry() {
        withFixture { fixture ->
            val token = clientToken(1)
            val code = FrecencyPairCode.codeForToken(token)!!
            fixture.auth.beginPairingClaim(
                code.lowercase(), "Muse",
                DikcizPairingChoice.LOOK_ONLY.grants,
                DikcizPairingChoice.LOOK_ONLY.defaultDurationMs,
            )
            assertTrue(
                fixture.auth.pairingState()
                    is DikcizPairingState.Waiting,
            )
            val access = fixture.auth.resolve(
                "Bearer $token", "100.64.0.7",
            )
            assertNotNull(access)
            assertEquals(
                DikcizPairingChoice.LOOK_ONLY.grants,
                access!!.permissions,
            )
            val connected = fixture.auth.pairingState()
                as DikcizPairingState.Connected
            assertEquals("Muse", connected.name)
            assertEquals(token.split(".")[1].takeLast(4), connected.idSuffix)
            assertEquals("100.64.0.7", connected.sourceAddress)
            // Expiry runs from connection, not claim creation.
            val item = fixture.tokenItem(token.split(".")[1])
            assertEquals(
                fixture.now +
                    DikcizPairingChoice.LOOK_ONLY.defaultDurationMs,
                item.getLong(DikcizTokenRules.KEY_EXPIRES),
            )
            // Claim cleared: a second, different token cannot
            // reuse the code, and the paired token is now an
            // ordinary stored-token login.
            assertNotNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(1, fixture.tokenCount())
            // Secret and code absent from logs.
            val logged = fixture.log.events.toString()
            assertFalse(logged.contains(token))
            assertFalse(logged.contains(code))
            assertFalse(
                logged.contains(FrecencyPairCode.normalize(code)!!),
            )
            assertTrue(
                fixture.log.events.any {
                    it.first ==
                        DikcizRemoteAccessAuth
                            .EVENT_REMOTE_PAIRING_CONNECTED
                },
            )
        }
    }

    @Test
    fun wrongCheckWrongCodeExpiredAndReplacedClaimsRefuse() {
        withFixture { fixture ->
            val token = clientToken(2)
            val code = FrecencyPairCode.codeForToken(token)!!
            val normalized = FrecencyPairCode.normalize(code)!!
            val badCheck = normalized.dropLast(1) +
                if (normalized.last() == '0') '1' else '0'
            try {
                fixture.begin(badCheck)
                fail("wrong check character must say Check the code")
            } catch (exception: DikcizRemoteAccessAuthException) {
                assertEquals(
                    DikcizRemoteAccessAuth.ERROR_PAIRING_CHECK_CODE,
                    exception.code,
                )
                assertEquals("Check the code", exception.message)
            }
            // Valid check, different body: no connection.
            val other = clientToken(3)
            fixture.begin(FrecencyPairCode.codeForToken(other)!!)
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(0, fixture.tokenCount())
            // Replaced by a newer claim: old code dead, new live.
            fixture.begin(code)
            assertNull(fixture.auth.resolve("Bearer $other"))
            assertNotNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(1, fixture.tokenCount())
        }
        withFixture { fixture ->
            val token = clientToken(4)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            fixture.now +=
                DikcizRemoteAccessAuth.PAIRING_CLAIM_MS
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(0, fixture.tokenCount())
            assertEquals(
                DikcizPairingState.Idle, fixture.auth.pairingState(),
            )
        }
    }

    @Test
    fun existingTokenIdNeverConsultsClaim() {
        withFixture { fixture ->
            val created = fixture.auth.tokenCommandFromPhone(
                JSONObject().put("action", "create")
                    .put("name", "existing")
                    .put(
                        "permissions",
                        JSONArray(listOf("ui.read")),
                    ),
            )
            val existingToken = created.getString(
                DikcizRemotePolicy.KEY_TOKEN,
            )
            val id = existingToken.split(".")[1]
            // A different secret carrying the existing id, with
            // its correct code typed on the phone.
            val impostor = "dkt1.$id." + Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(ByteArray(32) { 9 })
            fixture.begin(FrecencyPairCode.codeForToken(impostor)!!)
            assertNull(fixture.auth.resolve("Bearer $impostor"))
            assertEquals(1, fixture.tokenCount())
            assertNotNull(fixture.auth.resolve("Bearer $existingToken"))
        }
    }

    @Test
    fun pausedPowerOffAndPairingOffRefuse() {
        withFixture { fixture ->
            val token = clientToken(5)
            fixture.auth.setEnabledFromPhone(false)
            try {
                fixture.begin(FrecencyPairCode.codeForToken(token)!!)
                fail("paused auth must refuse pairing")
            // detekt: expected refusal in pairing test
            } catch (_: DikcizRemoteAccessAuthException) {
                // expected
            }
            fixture.auth.setEnabledFromPhone(true)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            fixture.auth.setEnabledFromPhone(false)
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(0, fixture.tokenCount())
        }
        withFixture(powerOn = { false }) { fixture ->
            val token = clientToken(6)
            try {
                fixture.begin(FrecencyPairCode.codeForToken(token)!!)
                fail("power mode off must refuse pairing")
            // detekt: expected refusal in pairing test
            } catch (_: DikcizRemoteAccessAuthException) {
                // expected
            }
            assertEquals(0, fixture.tokenCount())
        }
        withFixture(pairingOn = { false }) { fixture ->
            val token = clientToken(7)
            try {
                fixture.begin(FrecencyPairCode.codeForToken(token)!!)
                fail("pairing switch off must refuse pairing")
            // detekt: expected refusal in pairing test
            } catch (_: DikcizRemoteAccessAuthException) {
                // expected
            }
            assertEquals(0, fixture.tokenCount())
        }
        // Switch turned off after the claim was made.
        var pairingOn = true
        withFixture(pairingOn = { pairingOn }) { fixture ->
            val token = clientToken(8)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            pairingOn = false
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(0, fixture.tokenCount())
        }
    }

    @Test
    fun choicesGrantExactlyListedIdsAndCustomExcludesDanger() {
        assertEquals(
            setOf(
                "launcher.read.v6", "apps.read", "device.read",
            ),
            DikcizPairingChoice.LOOK_ONLY.grants,
        )
        assertEquals(
            setOf(
                "launcher.edit.v7", "apps.read",
                "command.appearanceGet.scope.mode",
                "command.appearanceSet.scope.mode",
                "command.appearanceGet.scope.drawer",
                "command.appearanceSet.scope.drawer",
            ),
            DikcizPairingChoice.ORGANISE_HOME.grants,
        )
        assertEquals(
            setOf(
                "ui.read", "ui.control", "screen.capture",
                "apps.launch.v2", "notifications.read",
            ),
            DikcizPairingChoice.OPERATE_PHONE.grants,
        )
        assertEquals(
            30L * DikcizPairingChoice.DAY_MS,
            DikcizPairingChoice.LOOK_ONLY.defaultDurationMs,
        )
        assertEquals(
            30L * DikcizPairingChoice.DAY_MS,
            DikcizPairingChoice.ORGANISE_HOME.defaultDurationMs,
        )
        assertEquals(
            DikcizPairingChoice.DAY_MS,
            DikcizPairingChoice.OPERATE_PHONE.defaultDurationMs,
        )
        assertEquals(
            DikcizPairingChoice.DAY_MS,
            DikcizPairingChoice.CUSTOM.defaultDurationMs,
        )
        // B1: the Custom ceiling is denied by registry
        // family and semantic set, not by grant-id prefix.
        // Enumerate the whole catalogue: every command.*
        // grant resolves to its command type and selectors,
        // and is refused exactly when a registry cell it
        // covers is in a denied family, a denied type, a
        // denied file bucket or the themeFile scope. Every
        // registry family is classified below, so a new
        // family fails this test until it is classified.
        val deniedFamilies = DikcizPairingChoice.DENIED_FAMILIES
        val allowedFamilies = setOf(
            "agentCards", "apps", "audit", "automation",
            "capabilities", "config", "contentWrite",
            "controlKeepalive", "dataRead", "deviceControl",
            "device_control", "inputInjection", "layoutMutation",
            "lifecycle", "navigation", "notificationAct",
            "search_docs", "settings", "t4PrivateState",
            "ui_control", "wrapper",
        )
        assertEquals(
            allowedFamilies + deniedFamilies,
            DikcizCommandRegistry.CELLS
                .map { it.policyFamily }.toSet(),
        )
        fun cellDenied(cell: DikcizCommandCell): Boolean =
            cell.policyFamily in deniedFamilies ||
                cell.type in DikcizPairingChoice.DENIED_TYPES ||
                cell.bucket in DikcizPairingChoice.DENIED_BUCKETS ||
                cell.predicate["scope"] == "themeFile"
        val entriesById = DikcizRemoteCapabilities.entries
            .associateBy { it.id }
        for (grant in DikcizRemotePolicy.GRANTS) {
            val id = grant.id
            val entry = entriesById[id]
            val expected = when {
                id == DikcizRemotePolicy.OWNER -> false
                id.startsWith("files.") -> false
                entry == null -> true
                else -> {
                    val covered = DikcizCommandRegistry
                        .cells(entry.command)
                        .filter { cell ->
                            cell.predicate.all { (field, value) ->
                                val selected =
                                    entry.selectors[field]
                                selected == null ||
                                    selected == value
                            }
                        }
                    covered.isNotEmpty() &&
                        covered.none(::cellDenied)
                }
            }
            assertEquals(
                "pairing ceiling for $id",
                expected,
                DikcizPairingChoice.grantAllowed(id),
            )
        }
        for (choice in DikcizPairingChoice.entries) {
            if (choice.grants.isNotEmpty()) {
                assertTrue(
                    "$choice grants must pass the ceiling",
                    DikcizPairingChoice.grantsAllowed(choice.grants),
                )
            }
        }
        // The misses a prefix denylist allowed, by name.
        for (id in listOf(
            "command.reset",
            "command.undoApply",
            "command.configReplace",
            "command.configSeed",
            "command.termuxRun",
            "command.taskerRun",
            "command.taskerPut",
            "command.taskerDelete",
            "command.taskerImport",
            "command.taskerPersist",
            "command.tokenLifecycle",
            "command.tokenLifecycle.action.status",
            "command.tokenLifecycle.action.pruneExpired",
            "command.shareSend",
            "command.appearanceSet.scope.themeFile",
            "command.appearanceGet.scope.themeFile",
            // All-operations appearanceSet covers themeFile.
            "command.appearanceSet",
            "command.remoteTokens",
            "command.remoteTokens.action.list",
            "command.shell",
            "command.fileRead",
            "command.backupsList",
            "command.policyUpdate",
            "command.privilegedUpdate",
            "command.bridgesUpdate",
            "command.museOpen",
            "command.intentTyped",
            "files.read",
            "files.read.v2",
            DikcizRemotePolicy.OWNER,
            "no.such.grant",
            "command.noSuchCommand",
        )) {
            assertFalse(
                "$id must not be pairable",
                DikcizPairingChoice.grantAllowed(id),
            )
        }
        // Scoped and read-only neighbours stay pairable.
        for (id in listOf(
            "command.appearanceSet.scope.mode",
            "command.appearanceSet.scope.drawer",
            "command.appearanceGet.scope.mode",
            "command.configGet",
            "command.undoPreview",
            "command.taskerStatus",
            "command.termuxStatus",
            "ui.read",
            "launcher.edit.v7",
        )) {
            assertTrue(
                "$id must stay pairable",
                DikcizPairingChoice.grantAllowed(id),
            )
        }
        withFixture { fixture ->
            val token = clientToken(9)
            for (grants in listOf(
                setOf(DikcizRemotePolicy.OWNER),
                setOf("ui.read", "command.shell"),
                setOf("files.read"),
                setOf("command.configReplace"),
                setOf("command.backupsList"),
                setOf("command.remoteTokens"),
                setOf("command.reset"),
                setOf("command.undoApply"),
                setOf("command.termuxRun"),
                setOf("command.taskerRun"),
                setOf("command.tokenLifecycle"),
                setOf("command.shareSend"),
                setOf("command.appearanceSet.scope.themeFile"),
                emptySet(),
                setOf("no.such.grant"),
            )) {
                try {
                    fixture.auth.beginPairingClaim(
                        FrecencyPairCode.codeForToken(token)!!,
                        "Custom", grants,
                        DikcizPairingChoice.DAY_MS,
                    )
                    fail("grants $grants must be refused")
                // detekt: expected refusal in pairing test
                } catch (_: DikcizRemoteAccessAuthException) {
                    // expected
                }
            }
            assertEquals(0, fixture.tokenCount())
            assertEquals(
                DikcizPairingState.Idle, fixture.auth.pairingState(),
            )
        }
    }

    @Test
    fun noPasswordFlowPairsAndPasswordLoginStaysImpossible() {
        withFixture(configurePassword = false) { fixture ->
            assertFalse(fixture.auth.status().configured)
            val token = clientToken(10)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            val status = fixture.auth.status()
            assertTrue(status.configured)
            assertTrue(status.enabled)
            assertTrue(status.valid)
            assertNotNull(fixture.auth.resolve("Bearer $token"))
            // The discarded random password is unknown to
            // everyone; guesses and empty bearer refuse.
            assertNull(
                fixture.auth.resolve("Bearer correct-horse-99"),
            )
            assertNull(fixture.auth.resolve("Bearer "))
            assertNull(fixture.auth.resolve(null))
        }
    }

    @Test
    fun tokenLimitCancelAndDisconnect() {
        withFixture { fixture ->
            repeat(32) { index ->
                fixture.auth.tokenCommandFromPhone(
                    JSONObject().put("action", "create")
                        .put("name", "token-$index")
                        .put(
                            "permissions",
                            JSONArray(listOf("ui.read")),
                        ),
                )
            }
            val token = clientToken(11)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(32, fixture.tokenCount())
        }
        withFixture { fixture ->
            val token = clientToken(12)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            fixture.auth.cancelPairingClaim()
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(0, fixture.tokenCount())
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            assertNotNull(fixture.auth.resolve("Bearer $token"))
            assertTrue(fixture.auth.disconnectPairing())
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(0, fixture.tokenCount())
            assertEquals(
                DikcizPairingState.Idle, fixture.auth.pairingState(),
            )
        }
    }

    @Test
    fun lineageFailureFailsClosed() {
        // Lineage intent write fails: no token at all.
        withFixture { fixture ->
            // First write is ensureLineage stamping; let it
            // succeed by arming after setup instead.
            val token = clientToken(13)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            fixture.lineage.failNextWrites = 1
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(0, fixture.tokenCount())
        }
        // Commit write fails after the token record: the
        // uncommitted token must not resolve.
        withFixture { fixture ->
            val token = clientToken(14)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            fixture.lineage.failAfterWrites = 2
            assertNull(fixture.auth.resolve("Bearer $token"))
            // The original record is restored, so the
            // uncommitted token is gone, not merely disabled.
            assertEquals(0, fixture.tokenCount())
            fixture.lineage.failAfterWrites = -1
            assertNull(fixture.auth.resolve("Bearer $token"))
        }
        // Record write fails after lineage intent: no token,
        // claim retained for a retry inside ten minutes.
        withFixture { fixture ->
            val token = clientToken(15)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            fixture.record.failNextWrites = 1
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(0, fixture.tokenCount())
            assertNotNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(1, fixture.tokenCount())
        }
    }

    @Test
    fun simultaneousFirstLoginsCreateExactlyOneToken() {
        withFixture { fixture ->
            val token = clientToken(16)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            val pool = Executors.newFixedThreadPool(8)
            try {
                val results = (1..16).map {
                    pool.submit(
                        Callable {
                            fixture.auth.resolve("Bearer $token")
                        },
                    )
                }.map { it.get() }
                assertTrue(results.all { it != null })
                assertEquals(1, fixture.tokenCount())
            } finally {
                pool.shutdownNow()
            }
        }
    }

    @Test
    fun replaceRevokesOwnerOnlyAfterConnection() {
        withFixture { fixture ->
            val owner = fixture.auth.tokenCommandFromPhone(
                JSONObject().put("action", "create")
                    .put("name", "Owner client")
                    .put(
                        "permissions",
                        JSONArray(
                            listOf(DikcizRemotePolicy.OWNER),
                        ),
                    ),
            )
            val ownerToken = owner.getString(
                DikcizRemotePolicy.KEY_TOKEN,
            )
            val ownerId = ownerToken.split(".")[1]
            val token = clientToken(17)
            fixture.auth.beginPairingClaim(
                FrecencyPairCode.codeForToken(token)!!,
                "Limited",
                DikcizPairingChoice.LOOK_ONLY.grants,
                DikcizPairingChoice.DAY_MS,
                replaceTokenId = ownerId,
            )
            // Old token works until the new client connects.
            assertNotNull(fixture.auth.resolve("Bearer $ownerToken"))
            assertNotNull(fixture.auth.resolve("Bearer $token"))
            assertNull(fixture.auth.resolve("Bearer $ownerToken"))
            assertEquals(1, fixture.tokenCount())
        }
        withFixture { fixture ->
            val owner = fixture.auth.tokenCommandFromPhone(
                JSONObject().put("action", "create")
                    .put("name", "Owner client")
                    .put(
                        "permissions",
                        JSONArray(
                            listOf(DikcizRemotePolicy.OWNER),
                        ),
                    ),
            )
            val ownerToken = owner.getString(
                DikcizRemotePolicy.KEY_TOKEN,
            )
            val token = clientToken(18)
            fixture.auth.beginPairingClaim(
                FrecencyPairCode.codeForToken(token)!!,
                "Limited",
                DikcizPairingChoice.LOOK_ONLY.grants,
                DikcizPairingChoice.DAY_MS,
                replaceTokenId = ownerToken.split(".")[1],
            )
            fixture.auth.cancelPairingClaim()
            assertNotNull(fixture.auth.resolve("Bearer $ownerToken"))
            assertEquals(1, fixture.tokenCount())
        }
    }

    @Test
    fun extendChangesOnlyExpiry() {
        withFixture { fixture ->
            val token = clientToken(19)
            fixture.auth.beginPairingClaim(
                FrecencyPairCode.codeForToken(token)!!,
                "Muse",
                DikcizPairingChoice.LOOK_ONLY.grants,
                DikcizPairingChoice.DAY_MS,
            )
            assertNotNull(fixture.auth.resolve("Bearer $token"))
            val id = token.split(".")[1]
            val before = fixture.tokenItem(id)
            fixture.auth.extendTokenFromPhone(id)
            val after = fixture.tokenItem(id)
            assertEquals(
                before.getLong(DikcizTokenRules.KEY_EXPIRES) +
                    DikcizRemoteAccessAuth.EXTEND_MS,
                after.getLong(DikcizTokenRules.KEY_EXPIRES),
            )
            assertEquals(
                before.getString("name"), after.getString("name"),
            )
            assertEquals(
                before.getJSONArray("permissions").toString(),
                after.getJSONArray("permissions").toString(),
            )
            assertEquals(
                before.getBoolean("enabled"),
                after.getBoolean("enabled"),
            )
            assertEquals(
                before.getInt(DikcizTokenRules.KEY_RATE),
                after.getInt(DikcizTokenRules.KEY_RATE),
            )
            assertNotNull(fixture.auth.resolve("Bearer $token"))
        }
    }

    @Test
    fun cancelSwitchAndExpiryDuringConsumeAbortTheLogin() {
        // B2: cancel, switch-off and claim expiry do not
        // take the record lock, so each can land while the
        // lineage intent write is in flight. The consume
        // re-checks claim identity, gates and expiry under
        // the pairing lock before writing the token record,
        // so every one of these aborts with no token.
        withFixture { fixture ->
            val token = clientToken(20)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            fixture.lineage.onWrite = {
                fixture.lineage.onWrite = null
                fixture.auth.cancelPairingClaim()
            }
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(0, fixture.tokenCount())
            assertEquals(
                DikcizPairingState.Idle, fixture.auth.pairingState(),
            )
        }
        var pairingOn = true
        withFixture(pairingOn = { pairingOn }) { fixture ->
            val token = clientToken(21)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            fixture.lineage.onWrite = {
                fixture.lineage.onWrite = null
                pairingOn = false
            }
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(0, fixture.tokenCount())
        }
        var powerOn = true
        withFixture(powerOn = { powerOn }) { fixture ->
            val token = clientToken(22)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            fixture.lineage.onWrite = {
                fixture.lineage.onWrite = null
                powerOn = false
            }
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(0, fixture.tokenCount())
        }
        withFixture { fixture ->
            val token = clientToken(23)
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            fixture.lineage.onWrite = {
                fixture.lineage.onWrite = null
                fixture.now +=
                    DikcizRemoteAccessAuth.PAIRING_CLAIM_MS
            }
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(0, fixture.tokenCount())
            assertEquals(
                DikcizPairingState.Idle, fixture.auth.pairingState(),
            )
        }
    }

    @Test
    fun replaceRestoresOwnerWhenCommitFails() {
        // B3: the old full-owner token is revoked only once
        // the new login has succeeded. A lineage commit
        // failure restores the original record exactly.
        withFixture { fixture ->
            val owner = fixture.auth.tokenCommandFromPhone(
                JSONObject().put("action", "create")
                    .put("name", "Owner client")
                    .put(
                        "permissions",
                        JSONArray(
                            listOf(DikcizRemotePolicy.OWNER),
                        ),
                    ),
            )
            val ownerToken = owner.getString(
                DikcizRemotePolicy.KEY_TOKEN,
            )
            val token = clientToken(24)
            fixture.auth.beginPairingClaim(
                FrecencyPairCode.codeForToken(token)!!,
                "Limited",
                DikcizPairingChoice.LOOK_ONLY.grants,
                DikcizPairingChoice.DAY_MS,
                replaceTokenId = ownerToken.split(".")[1],
            )
            // Intent write lands, commit write fails.
            fixture.lineage.failAfterWrites = 1
            assertNull(fixture.auth.resolve("Bearer $token"))
            fixture.lineage.failAfterWrites = -1
            assertNotNull(fixture.auth.resolve("Bearer $ownerToken"))
            assertNull(fixture.auth.resolve("Bearer $token"))
            assertEquals(1, fixture.tokenCount())
            assertEquals(
                DikcizPairingState.Idle, fixture.auth.pairingState(),
            )
        }
    }

    @Test
    fun replaceAtTokenLimitIsNetZero() {
        withFixture { fixture ->
            var ownerToken = ""
            repeat(32) { index ->
                val created = fixture.auth.tokenCommandFromPhone(
                    JSONObject().put("action", "create")
                        .put("name", "token-$index")
                        .put(
                            "permissions",
                            JSONArray(
                                listOf(
                                    if (index == 0) {
                                        DikcizRemotePolicy.OWNER
                                    } else {
                                        "ui.read"
                                    },
                                ),
                            ),
                        ),
                )
                if (index == 0) {
                    ownerToken = created.getString(
                        DikcizRemotePolicy.KEY_TOKEN,
                    )
                }
            }
            assertEquals(32, fixture.tokenCount())
            val token = clientToken(25)
            fixture.auth.beginPairingClaim(
                FrecencyPairCode.codeForToken(token)!!,
                "Limited",
                DikcizPairingChoice.LOOK_ONLY.grants,
                DikcizPairingChoice.DAY_MS,
                replaceTokenId = ownerToken.split(".")[1],
            )
            assertNotNull(fixture.auth.resolve("Bearer $token"))
            assertNull(fixture.auth.resolve("Bearer $ownerToken"))
            assertEquals(32, fixture.tokenCount())
        }
    }

    @Test
    fun failedBeginLeavesNoOrphanRecord() {
        // Validate first: a replace claim against a missing
        // record fails without creating an enabled record
        // with a discarded-password verifier.
        withFixture(configurePassword = false) { fixture ->
            val token = clientToken(26)
            try {
                fixture.auth.beginPairingClaim(
                    FrecencyPairCode.codeForToken(token)!!,
                    "Limited",
                    DikcizPairingChoice.LOOK_ONLY.grants,
                    DikcizPairingChoice.DAY_MS,
                    replaceTokenId = "0123456789abcdef",
                )
                fail("replace with no record must be refused")
            // detekt: expected refusal in pairing test
            } catch (_: DikcizRemoteAccessAuthException) {
                // expected
            }
            assertFalse(fixture.auth.status().configured)
            assertEquals(
                DikcizPairingState.Idle, fixture.auth.pairingState(),
            )
            // A plain begin still creates the record and pairs.
            fixture.begin(FrecencyPairCode.codeForToken(token)!!)
            assertTrue(fixture.auth.status().configured)
            assertNotNull(fixture.auth.resolve("Bearer $token"))
        }
    }

    @Test
    fun connectButtonIsArmedAndFieldsHaveNoSemanticId() {
        val source = listOf(
            File(
                "src/dikciz/kotlin/org/fossify/home/dikciz/" +
                    "DikcizPairingScreens.kt",
            ),
            File(
                "app/src/dikciz/kotlin/org/fossify/home/dikciz/" +
                    "DikcizPairingScreens.kt",
            ),
        ).first { it.isFile }.readText(Charsets.UTF_8)
        // Connect and Disconnect go through the real-touch
        // armed path; code/name fields register no semantic ID
        // an agent could setText or read.
        assertTrue(source.contains("body.armed("))
        assertTrue(source.contains("\"policy:pairing:connect\""))
        assertTrue(source.contains("\"policy:pairing:disconnect\""))
        assertFalse(source.contains("remote-auth:pairing-code"))
        assertFalse(source.contains("semanticID = \"policy:pairing:code\""))
    }

    private fun clientToken(seed: Int): String {
        val id = "%016x".format(seed.toLong() * 2654435761L and
            0xFFFFFFFFFFFFL)
        val secret = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(32) { (seed * 31 + it).toByte() })
        return "dkt1.$id.$secret"
    }

    private class FileRecordStorage :
        DikcizRemoteAccessAuth.RecordStorage {
        var failNextWrites = 0
        override fun read(file: File): ByteArray? =
            if (file.isFile) Files.readAllBytes(file.toPath()) else null

        override fun write(file: File, bytes: ByteArray) {
            if (failNextWrites > 0) {
                failNextWrites -= 1
                throw java.io.IOException("injected record failure")
            }
            val parent = file.parentFile
            if (!parent.exists()) parent.mkdirs()
            val temporary = File(parent, file.name + ".tmp")
            Files.write(temporary.toPath(), bytes)
            Files.move(
                temporary.toPath(), file.toPath(),
                ATOMIC_MOVE, REPLACE_EXISTING,
            )
        }

        override fun delete(file: File): Boolean =
            Files.deleteIfExists(file.toPath())
    }

    private class MemoryLineageStorage :
        DikcizRemoteAccessAuth.LineageStorage {
        private var state: DikcizTokenLineageStore.State? = null
        var failNextWrites = 0
        /** Fail the write after this many successful writes. */
        var failAfterWrites = -1
        /** Runs inside a write, before it lands (B2 races). */
        var onWrite: (() -> Unit)? = null
        override fun read(): DikcizTokenLineageStore.State? = state
        override fun write(state: DikcizTokenLineageStore.State) {
            if (failNextWrites > 0) {
                failNextWrites -= 1
                throw java.io.IOException("injected lineage failure")
            }
            if (failAfterWrites == 0) {
                throw java.io.IOException("injected lineage failure")
            }
            if (failAfterWrites > 0) failAfterWrites -= 1
            onWrite?.invoke()
            this.state = state
        }
    }

    private class CapturingLog : DikcizRemoteAccessAuth.LogSink {
        val events = mutableListOf<Pair<String, Map<String, Any>>>()
        override fun info(event: String, fields: Map<String, Any>) {
            events.add(event to fields)
        }

        override fun warn(event: String, fields: Map<String, Any>) {
            events.add(event to fields)
        }
    }

    private class Fixture(
        root: File,
        configurePassword: Boolean,
        powerOn: () -> Boolean,
        pairingOn: () -> Boolean,
    ) {
        // Near real now: token rules isActive() reads the
        // wall clock, so fixture expiry must agree with it.
        var now: Long = System.currentTimeMillis()
        val log = CapturingLog()
        val record = FileRecordStorage()
        val lineage = MemoryLineageStorage()
        val auth = DikcizRemoteAccessAuth(
            File(root, "private"),
            File(root, "legacy"),
            DikcizLogger("test-auth", File(root, "logs")),
            recordStorage = record,
            lineageStorage = lineage,
            logSink = log,
            clock = { now },
            powerModeOn = powerOn,
            pairingEnabled = pairingOn,
        )

        init {
            if (configurePassword) {
                auth.setPasswordFromPhone(OWNER_PASSWORD.toCharArray())
            }
        }

        fun begin(code: String) {
            auth.beginPairingClaim(
                code, "Muse",
                DikcizPairingChoice.LOOK_ONLY.grants,
                DikcizPairingChoice.LOOK_ONLY.defaultDurationMs,
            )
        }

        fun tokenCount(): Int = auth.tokenCommandFromPhone(
            JSONObject().put("action", "list"),
        ).getJSONArray("tokens").length()

        fun tokenItem(id: String): JSONObject {
            val rows = auth.tokenCommandFromPhone(
                JSONObject().put("action", "list"),
            ).getJSONArray("tokens")
            for (index in 0 until rows.length()) {
                val item = rows.getJSONObject(index)
                if (item.getString("id") == id) return item
            }
            throw AssertionError("token $id not listed")
        }
    }

    private fun withFixture(
        configurePassword: Boolean = true,
        powerOn: () -> Boolean = { true },
        pairingOn: () -> Boolean = { true },
        block: (Fixture) -> Unit,
    ) {
        val root = Files.createTempDirectory("dikciz-pairing-test")
            .toFile()
        try {
            block(
                Fixture(root, configurePassword, powerOn, pairingOn),
            )
        } finally {
            DikcizRemoteAccessAuth.restartCallback = null
            root.deleteRecursively()
        }
    }

    private companion object {
        const val OWNER_PASSWORD = "owner-passphrase-123"
    }
}
