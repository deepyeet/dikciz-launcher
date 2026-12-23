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
    ) = StorageFacts(recorded, samePackage, grant, shared, private, lock)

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
}
