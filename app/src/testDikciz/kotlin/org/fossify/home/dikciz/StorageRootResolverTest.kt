package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * P3b-T1 resolver table: every recorded-mode arm, BK-4
 * grandfathering, scoped-storage blindness (no grant means the
 * shared tree is never trusted), no silent split-brain, owner
 * lock classification boundaries, and the per-mode path
 * contract.
 */
class StorageRootResolverTest {

    private fun facts(
        recorded: RecordedStorageMode = RecordedStorageMode.None,
        samePackage: Boolean = false,
        grant: Boolean = false,
        shared: SharedTreeState = SharedTreeState.NotChecked,
        private: PrivateTreeState = PrivateTreeState.Absent,
        lock: OwnerLockState = OwnerLockState.Absent,
        identity: String? = null,
    ) = StorageFacts(
        recorded, samePackage, grant, shared, private, lock,
        identity,
    )

    private fun resolve(facts: StorageFacts) =
        StorageRootResolver.resolve(facts)

    // -- Recorded Private -------------------------------------------

    @Test
    fun recordedPrivateWithTreeUsesIt() {
        val result = resolve(
            facts(
                recorded = RecordedStorageMode.Private,
                private = PrivateTreeState.Present,
                grant = true,
                shared = SharedTreeState.Present,
            ),
        )
        assertEquals(StorageResolutionKind.UsePrivate, result.kind)
        assertEquals(StorageMode.Private, result.mode)
        assertTrue(result.mayWrite)
        assertFalse(result.maySeedStarter)
    }

    @Test
    fun recordedPrivateWithoutTreeSeeds() {
        for (private in listOf(
            PrivateTreeState.Absent,
            PrivateTreeState.Empty,
        )) {
            val result = resolve(
                facts(
                    recorded = RecordedStorageMode.Private,
                    private = private,
                ),
            )
            assertEquals(
                StorageResolutionKind.SeedPrivateFresh,
                result.kind,
            )
            assertTrue(result.maySeedStarter)
        }
    }

    // -- Recorded Power ---------------------------------------------

    @Test
    fun recordedPowerWithoutGrantBlocksInsteadOfSeeding() {
        val result = resolve(
            facts(
                recorded = RecordedStorageMode.Power,
                grant = false,
                shared = SharedTreeState.NotChecked,
            ),
        )
        assertEquals(
            StorageResolutionKind.GrantRequiredForRecordedPower,
            result.kind,
        )
        assertNull(result.mode)
        assertFalse(result.maySeedStarter)
        assertFalse(result.mayWrite)
    }

    @Test
    fun recordedPowerUncheckedAsksForCheck() {
        val result = resolve(
            facts(
                recorded = RecordedStorageMode.Power,
                grant = true,
                shared = SharedTreeState.NotChecked,
            ),
        )
        assertEquals(
            StorageResolutionKind.CheckSharedTreeRequired,
            result.kind,
        )
    }

    @Test
    fun recordedPowerVanishedTreeNeedsChoice() {
        for (shared in listOf(
            SharedTreeState.Absent,
            SharedTreeState.Empty,
        )) {
            val result = resolve(
                facts(
                    recorded = RecordedStorageMode.Power,
                    grant = true,
                    shared = shared,
                    private = PrivateTreeState.Present,
                ),
            )
            assertEquals(
                StorageResolutionKind
                    .SharedTreeVanishedChoiceRequired,
                result.kind,
            )
            assertFalse(result.maySeedStarter)
        }
    }

    @Test
    fun recordedPowerLockTable() {
        val table = mapOf(
            OwnerLockState.Absent to
                StorageResolutionKind.UsePower,
            OwnerLockState.Mine to StorageResolutionKind.UsePower,
            OwnerLockState.OtherLive to
                StorageResolutionKind.BlockedByLiveOwner,
            OwnerLockState.OtherStale to
                StorageResolutionKind.TakeoverAvailable,
            OwnerLockState.OtherUninstalled to
                StorageResolutionKind.TakeoverAvailable,
            OwnerLockState.Corrupt to
                StorageResolutionKind.CorruptLockChoiceRequired,
        )
        for ((lock, kind) in table) {
            val result = resolve(
                facts(
                    recorded = RecordedStorageMode.Power,
                    grant = true,
                    shared = SharedTreeState.Present,
                    lock = lock,
                ),
            )
            assertEquals("lock=$lock", kind, result.kind)
            assertEquals(
                "lock=$lock",
                kind == StorageResolutionKind.UsePower,
                result.mayWrite,
            )
            assertFalse(result.maySeedStarter)
        }
    }

    @Test
    fun legacyAndConflictFlagsRideAlong() {
        val legacy = resolve(
            facts(
                recorded = RecordedStorageMode.Power,
                grant = true,
                shared = SharedTreeState.LegacyOnly,
            ),
        )
        assertEquals(StorageResolutionKind.UsePower, legacy.kind)
        assertTrue(legacy.legacyRoot)
        assertFalse(legacy.sharedTreeConflict)

        val both = resolve(
            facts(
                recorded = RecordedStorageMode.Power,
                grant = true,
                shared = SharedTreeState.BothPresent,
            ),
        )
        assertEquals(StorageResolutionKind.UsePower, both.kind)
        assertFalse(both.legacyRoot)
        assertTrue(both.sharedTreeConflict)
    }

    // -- Unrecorded: grandfathering and blindness -------------------

    @Test
    fun samePackageUpgradeGrandfathersSharedTree() {
        for (shared in listOf(
            SharedTreeState.Present,
            SharedTreeState.BothPresent,
            SharedTreeState.LegacyOnly,
        )) {
            val result = resolve(
                facts(
                    samePackage = true,
                    grant = true,
                    shared = shared,
                ),
            )
            assertEquals(
                "shared=$shared",
                StorageResolutionKind.UsePower,
                result.kind,
            )
            assertTrue(result.mayWrite)
            assertTrue(result.claimOwnerLock)
            assertFalse(result.maySeedStarter)
        }
    }

    @Test
    fun grandfatheringStillRespectsLiveOwner() {
        val result = resolve(
            facts(
                samePackage = true,
                grant = true,
                shared = SharedTreeState.Present,
                lock = OwnerLockState.OtherLive,
            ),
        )
        assertEquals(
            StorageResolutionKind.BlockedByLiveOwner,
            result.kind,
        )
        assertFalse(result.mayWrite)
    }

    @Test
    fun freshInstallGoesToChoiceAndSeedsNothing() {
        val result = resolve(facts())
        assertEquals(
            StorageResolutionKind.CutoverChoiceRequired,
            result.kind,
        )
        assertNull(result.mode)
        assertFalse(result.maySeedStarter)
        assertFalse(result.adoptAvailable)
    }

    @Test
    fun crossPackageWithVerifiedTreeStillChooses() {
        val result = resolve(
            facts(
                samePackage = false,
                grant = true,
                shared = SharedTreeState.Present,
            ),
        )
        assertEquals(
            StorageResolutionKind.CutoverChoiceRequired,
            result.kind,
        )
        assertTrue(result.adoptAvailable)
        assertFalse(result.maySeedStarter)
    }

    @Test
    fun sharedObservationWithoutGrantIsNeverTrusted() {
        // Scoped storage makes a pre-grant stat meaningless:
        // "present" must not grandfather and "absent" must not
        // seed, for either package kind.
        for (samePackage in listOf(true, false)) {
            for (shared in SharedTreeState.entries) {
                val result = resolve(
                    facts(
                        samePackage = samePackage,
                        grant = false,
                        shared = shared,
                    ),
                )
                assertEquals(
                    "same=$samePackage shared=$shared",
                    StorageResolutionKind.CutoverChoiceRequired,
                    result.kind,
                )
                assertFalse(result.maySeedStarter)
                assertFalse(result.adoptAvailable)
            }
        }
    }

    @Test
    fun existingPrivateTreeWinsOverChoice() {
        val result = resolve(
            facts(
                samePackage = true,
                grant = true,
                shared = SharedTreeState.Present,
                private = PrivateTreeState.Present,
            ),
        )
        assertEquals(StorageResolutionKind.UsePrivate, result.kind)
        assertTrue(result.mayWrite)
    }

    @Test
    fun exhaustiveFactsNeverSeedOverExistingData() {
        // Full cross-product: seeding is allowed only for a
        // recorded Private mode with no private tree.
        for (recorded in RecordedStorageMode.entries) {
            for (samePackage in listOf(true, false)) {
                for (grant in listOf(true, false)) {
                    for (shared in SharedTreeState.entries) {
                        for (private in PrivateTreeState.entries) {
                            for (lock in OwnerLockState.entries) {
                                val result = resolve(
                                    facts(
                                        recorded, samePackage, grant,
                                        shared, private, lock,
                                    ),
                                )
                                if (result.maySeedStarter) {
                                    assertEquals(
                                        RecordedStorageMode.Private,
                                        recorded,
                                    )
                                    assertFalse(
                                        private ==
                                            PrivateTreeState.Present,
                                    )
                                }
                                if (result.mayWrite) {
                                    assertTrue(result.mode != null)
                                }
                                if (
                                    lock == OwnerLockState.OtherLive &&
                                    result.mode == StorageMode.Power
                                ) {
                                    fail("live owner must block Power")
                                }
                                // Power writes/claims only with
                                // grant + present tree + free lock.
                                if (result.mode == StorageMode.Power) {
                                    assertTrue(grant)
                                    assertTrue(
                                        shared in setOf(
                                            SharedTreeState.Present,
                                            SharedTreeState
                                                .BothPresent,
                                            SharedTreeState
                                                .LegacyOnly,
                                        ),
                                    )
                                    assertTrue(
                                        lock in setOf(
                                            OwnerLockState.Mine,
                                            OwnerLockState.Absent,
                                        ),
                                    )
                                }
                                if (result.claimOwnerLock) {
                                    assertEquals(
                                        StorageResolutionKind
                                            .UsePower,
                                        result.kind,
                                    )
                                }
                                // Adopt-available means adoptable
                                // now, never behind a lock.
                                if (result.adoptAvailable) {
                                    assertTrue(grant)
                                    assertTrue(
                                        lock in setOf(
                                            OwnerLockState.Mine,
                                            OwnerLockState.Absent,
                                        ),
                                    )
                                }
                                // No grant: no shared-tree fact
                                // may leak into flags.
                                if (!grant) {
                                    assertFalse(
                                        result.sharedTreeAlsoPresent,
                                    )
                                    assertFalse(
                                        result.sharedTreeConflict,
                                    )
                                    assertFalse(result.legacyRoot)
                                    assertFalse(result.adoptAvailable)
                                }
                                // Mode is set exactly for the
                                // active verdicts.
                                assertEquals(
                                    result.kind in setOf(
                                        StorageResolutionKind
                                            .UsePrivate,
                                        StorageResolutionKind
                                            .SeedPrivateFresh,
                                        StorageResolutionKind.UsePower,
                                    ),
                                    result.mode != null,
                                )
                                assertEquals(
                                    private ==
                                        PrivateTreeState.Present &&
                                        result.kind !=
                                        StorageResolutionKind
                                            .UsePrivate,
                                    result.privateTreeAlsoPresent &&
                                        result.kind !=
                                        StorageResolutionKind
                                            .UsePrivate,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // -- Owner lock classification ----------------------------------

    private fun classify(
        lock: OwnerLock?,
        present: Boolean = true,
        now: Long = 1_000_000L,
        installed: Boolean = true,
    ) = OwnerLock.classify(
        lock, present, "io.github.deepyeet.frecency", now, installed,
    )

    @Test
    fun ownerLockClassificationTable() {
        val mine = OwnerLock(
            "io.github.deepyeet.frecency", 42, 1_000_000L,
        )
        val other = OwnerLock(
            "eu.psyb0t.dikciz.launcher", 42, 1_000_000L,
        )
        assertEquals(
            OwnerLockState.Absent,
            classify(null, present = false),
        )
        assertEquals(OwnerLockState.Corrupt, classify(null))
        assertEquals(OwnerLockState.Mine, classify(mine))
        assertEquals(OwnerLockState.OtherLive, classify(other))
        assertEquals(
            OwnerLockState.OtherUninstalled,
            classify(other, installed = false),
        )
        // TTL boundary: age < 120s live, age == 120s stale.
        assertEquals(
            OwnerLockState.OtherLive,
            classify(other, now = 1_000_000L + 119_999L),
        )
        assertEquals(
            OwnerLockState.OtherStale,
            classify(other, now = 1_000_000L + 120_000L),
        )
        // Clock skew (future timestamp) fails closed as live.
        assertEquals(
            OwnerLockState.OtherLive,
            classify(other, now = 999_000L),
        )
        // Corrupt field values.
        for (bad in listOf(
            OwnerLock("", 42, 1_000_000L),
            OwnerLock("  ", 42, 1_000_000L),
            OwnerLock("eu.psyb0t.dikciz.launcher", 0, 1_000_000L),
            OwnerLock("eu.psyb0t.dikciz.launcher", -1, 1_000_000L),
            OwnerLock("eu.psyb0t.dikciz.launcher", 42, 0L),
        )) {
            assertEquals(
                "lock=$bad",
                OwnerLockState.Corrupt,
                classify(bad),
            )
        }
        assertEquals(60_000L, OwnerLock.REFRESH_MILLISECONDS)
        assertEquals(120_000L, OwnerLock.TTL_MILLISECONDS)
        assertEquals(".owner-package", OwnerLock.FILE_NAME)
    }

    @Test
    fun ownerWriteGateTable() {
        assertEquals(
            OwnerWriteGate.Allow,
            ownerWriteGate(OwnerLockState.Mine),
        )
        assertEquals(
            OwnerWriteGate.AllowAndClaim,
            ownerWriteGate(OwnerLockState.Absent),
        )
        assertEquals(
            OwnerWriteGate.ReadOnly,
            ownerWriteGate(OwnerLockState.OtherLive),
        )
        assertEquals(
            OwnerWriteGate.ReadOnly,
            ownerWriteGate(OwnerLockState.Corrupt),
        )
        assertEquals(
            OwnerWriteGate.TakeoverRequired,
            ownerWriteGate(OwnerLockState.OtherStale),
        )
        assertEquals(
            OwnerWriteGate.TakeoverRequired,
            ownerWriteGate(OwnerLockState.OtherUninstalled),
        )
    }

    // -- Mode contract and paths ------------------------------------

    @Test
    fun modeContractTable() {
        assertFalse(
            StorageModeContract.fileToolsMayReachHome(
                StorageMode.Private,
            ),
        )
        assertTrue(
            StorageModeContract.fileToolsMayReachHome(
                StorageMode.Power,
            ),
        )
        assertFalse(
            StorageModeContract.externalWatcherEnabled(
                StorageMode.Private,
            ),
        )
        assertTrue(
            StorageModeContract.externalWatcherEnabled(
                StorageMode.Power,
            ),
        )
        assertFalse(
            StorageModeContract.requiresAllFilesAccess(
                StorageMode.Private,
            ),
        )
        assertTrue(
            StorageModeContract.requiresAllFilesAccess(
                StorageMode.Power,
            ),
        )
    }

    @Test
    fun pathsPerMode() {
        val filesDir = "/data/user/0/eu.psyb0t.dikciz.launcher/files"
        assertEquals(
            "$filesDir/home",
            StoragePaths.privateHome(filesDir),
        )
        assertEquals(
            "/sdcard/Frecency",
            StoragePaths.sharedHome("/sdcard"),
        )
        assertEquals(
            "/sdcard/Dikciz",
            StoragePaths.sharedHome("/sdcard/", legacy = true),
        )
        assertEquals(
            "$filesDir/home",
            StoragePaths.homeRoot(
                StorageMode.Private, filesDir, "/sdcard",
            ),
        )
        assertEquals(
            "/sdcard/Frecency",
            StoragePaths.homeRoot(
                StorageMode.Power, filesDir, "/sdcard",
            ),
        )
        assertEquals(
            "$filesDir/logs",
            StoragePaths.logsDirectory(
                StorageMode.Private, filesDir, "/sdcard",
            ),
        )
        assertEquals(
            "/sdcard/Frecency/logs",
            StoragePaths.logsDirectory(
                StorageMode.Power, filesDir, "/sdcard",
            ),
        )
        assertEquals(
            "$filesDir/home/pages/p1/widgets/w1",
            StoragePaths.webWidgetDirectory(
                "$filesDir/home", "p1", "w1",
            ),
        )
        assertEquals(
            "/sdcard/Frecency/pages/p1/widgets/w1",
            StoragePaths.webWidgetDirectory(
                "/sdcard/Frecency", "p1", "w1",
            ),
        )
    }

    @Test
    fun webWidgetPathRejectsUnsafeSegments() {
        for (bad in listOf("", " ", "..", ".", "a/b", "a\\b")) {
            try {
                StoragePaths.webWidgetDirectory("/root", bad, "w1")
                fail("segment '$bad' must be refused")
            // detekt: expected refusal is the assertion
            } catch (expected: IllegalArgumentException) {
                // expected
            }
            try {
                StoragePaths.webWidgetDirectory("/root", "p1", bad)
                fail("segment '$bad' must be refused")
            // detekt: expected refusal is the assertion
            } catch (expected: IllegalArgumentException) {
                // expected
            }
        }
    }

    // -- Fact combinations: inconsistent / coexisting -----------

    @Test
    fun adoptAvailableNeedsFreeLock() {
        for (lock in OwnerLockState.entries) {
            val result = resolve(
                facts(
                    grant = true,
                    shared = SharedTreeState.Present,
                    lock = lock,
                ),
            )
            assertEquals(
                "lock=$lock",
                lock in setOf(
                    OwnerLockState.Mine,
                    OwnerLockState.Absent,
                ),
                result.adoptAvailable,
            )
        }
        // Takeover verdicts are not adoptable now either.
        val takeover = resolve(
            facts(
                recorded = RecordedStorageMode.Power,
                grant = true,
                shared = SharedTreeState.Present,
                lock = OwnerLockState.OtherStale,
            ),
        )
        assertEquals(
            StorageResolutionKind.TakeoverAvailable,
            takeover.kind,
        )
        assertFalse(takeover.adoptAvailable)
    }

    @Test
    fun vanishedTreeLockIsNotDropped() {
        val table = mapOf(
            OwnerLockState.OtherLive to
                StorageResolutionKind.BlockedByLiveOwner,
            OwnerLockState.OtherStale to
                StorageResolutionKind.TakeoverAvailable,
            OwnerLockState.OtherUninstalled to
                StorageResolutionKind.TakeoverAvailable,
            OwnerLockState.Corrupt to
                StorageResolutionKind.CorruptLockChoiceRequired,
            OwnerLockState.Mine to
                StorageResolutionKind
                    .SharedTreeVanishedChoiceRequired,
            OwnerLockState.Absent to
                StorageResolutionKind
                    .SharedTreeVanishedChoiceRequired,
        )
        for ((lock, kind) in table) {
            val empty = resolve(
                facts(
                    recorded = RecordedStorageMode.Power,
                    grant = true,
                    shared = SharedTreeState.Empty,
                    lock = lock,
                ),
            )
            assertEquals("empty lock=$lock", kind, empty.kind)
            assertFalse(empty.maySeedStarter)
            assertFalse(empty.mayWrite)
        }
        // A lock reported for an absent tree is inconsistent:
        // fail closed as corrupt, whatever it claims.
        for (lock in OwnerLockState.entries) {
            if (lock == OwnerLockState.Absent) continue
            val absent = resolve(
                facts(
                    recorded = RecordedStorageMode.Power,
                    grant = true,
                    shared = SharedTreeState.Absent,
                    lock = lock,
                ),
            )
            assertEquals(
                "absent lock=$lock",
                StorageResolutionKind.CorruptLockChoiceRequired,
                absent.kind,
            )
        }
    }

    @Test
    fun coexistingTreesAreFlaggedInEveryArm() {
        val power = resolve(
            facts(
                recorded = RecordedStorageMode.Power,
                grant = true,
                shared = SharedTreeState.Present,
                private = PrivateTreeState.Present,
            ),
        )
        assertEquals(StorageResolutionKind.UsePower, power.kind)
        assertTrue(power.privateTreeAlsoPresent)
        assertTrue(power.sharedTreeAlsoPresent)

        val private = resolve(
            facts(
                recorded = RecordedStorageMode.Private,
                grant = true,
                shared = SharedTreeState.BothPresent,
                private = PrivateTreeState.Present,
            ),
        )
        assertEquals(
            StorageResolutionKind.UsePrivate, private.kind,
        )
        assertTrue(private.sharedTreeAlsoPresent)
        assertTrue(private.sharedTreeConflict)

        val choice = resolve(
            facts(
                grant = true,
                shared = SharedTreeState.LegacyOnly,
            ),
        )
        assertTrue(choice.sharedTreeAlsoPresent)
        assertTrue(choice.legacyRoot)

        // Pre-grant, the same claimed observation flags nothing.
        val blind = resolve(
            facts(
                grant = false,
                shared = SharedTreeState.BothPresent,
                private = PrivateTreeState.Present,
            ),
        )
        assertFalse(blind.sharedTreeAlsoPresent)
        assertFalse(blind.sharedTreeConflict)
        assertFalse(blind.legacyRoot)
    }

    @Test
    fun recordedModeIgnoresSamePackageFlag() {
        for (recorded in listOf(
            RecordedStorageMode.Private,
            RecordedStorageMode.Power,
        )) {
            for (shared in SharedTreeState.entries) {
                for (lock in OwnerLockState.entries) {
                    val same = resolve(
                        facts(
                            recorded = recorded,
                            samePackage = true,
                            grant = true,
                            shared = shared,
                            lock = lock,
                        ),
                    )
                    val cross = resolve(
                        facts(
                            recorded = recorded,
                            samePackage = false,
                            grant = true,
                            shared = shared,
                            lock = lock,
                        ),
                    )
                    assertEquals(same, cross)
                }
            }
        }
    }

    @Test
    fun lockIdentityAndEmptyTreeLockFlagRideAlong() {
        // Takeover/blocked/corrupt verdicts carry the lock
        // fingerprint so confirmation can bind to it, in the
        // present-tree and empty-tree arms alike.
        for (shared in listOf(
            SharedTreeState.Present,
            SharedTreeState.Empty,
        )) {
            for (lock in listOf(
                OwnerLockState.OtherLive,
                OwnerLockState.OtherStale,
                OwnerLockState.Corrupt,
            )) {
                val result = resolve(
                    facts(
                        recorded = RecordedStorageMode.Power,
                        grant = true,
                        shared = shared,
                        lock = lock,
                        identity = "lock-a",
                    ),
                )
                assertEquals(
                    "shared=$shared lock=$lock",
                    "lock-a", result.ownerLockIdentity,
                )
            }
        }
        // An empty tree carrying a lock is flagged beside a
        // private verdict; an empty tree without one is not,
        // and neither is a claimed lock without the grant.
        val flagged = resolve(
            facts(
                recorded = RecordedStorageMode.Private,
                grant = true,
                shared = SharedTreeState.Empty,
                private = PrivateTreeState.Present,
                lock = OwnerLockState.OtherStale,
            ),
        )
        assertTrue(flagged.sharedTreeAlsoPresent)
        val unflagged = resolve(
            facts(
                recorded = RecordedStorageMode.Private,
                grant = true,
                shared = SharedTreeState.Empty,
                private = PrivateTreeState.Present,
            ),
        )
        assertFalse(unflagged.sharedTreeAlsoPresent)
        val blind = resolve(
            facts(
                recorded = RecordedStorageMode.Private,
                grant = false,
                shared = SharedTreeState.Empty,
                private = PrivateTreeState.Present,
                lock = OwnerLockState.OtherStale,
            ),
        )
        assertFalse(blind.sharedTreeAlsoPresent)
    }
}
