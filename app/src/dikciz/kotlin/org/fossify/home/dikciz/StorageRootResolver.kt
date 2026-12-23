package org.fossify.home.dikciz

/**
 * Pure storage-root resolution for P3b (NEXT-QUEUE-V3 §8.1,
 * MILESTONE-PLAN §4.6, P3B-D0 §7.1).
 *
 * Two modes exist. [StorageMode.Private] is the fresh-install
 * consumer default: the home tree lives in `filesDir/home/`,
 * needs no permission, and raw file tools may not reach it
 * (BK-5, enforced by P3b-S1 closing the whole private folder).
 * [StorageMode.Power] is the plain-files mode: the tree lives
 * in `/sdcard/Frecency` (legacy `/sdcard/Dikciz` until renamed),
 * needs all-files access, and keeps the full POSIX contract.
 *
 * This file decides, from facts the caller gathered, which root
 * is active and what may happen next. It performs no IO and
 * holds no Android types, so every row of the decision table is
 * JVM-testable. The load-bearing rules:
 *
 * - BK-4 grandfathering: a same-package upgrade that already
 *   holds all-files access and finds an existing shared tree
 *   keeps using it with no choice screen and no seeding.
 * - Scoped-storage blindness: without all-files access the
 *   shared tree cannot be stat'ed reliably, so a fresh or
 *   cross-package install with no recorded mode always goes to
 *   the explicit three-way cutover choice (start fresh /
 *   restore / adopt) before any starter is seeded. A claimed
 *   shared-tree observation made without the grant is ignored,
 *   never trusted as "absent" or "present".
 * - No silent split-brain: a recorded Power mode whose grant
 *   was revoked, or whose shared tree vanished, blocks with a
 *   choice instead of falling back to seeding a private tree
 *   beside the real one. A recorded Private mode is likewise
 *   never silently switched because a shared tree appeared.
 * - Ownership: a live `.owner-package` lock held by another
 *   installed package blocks adoption and writes; a stale lock
 *   (age >= [OwnerLock.TTL_MILLISECONDS]) or an uninstalled
 *   owner only ever leads to an explicit takeover offer, never
 *   an automatic one.
 * - Inconsistent facts fail closed, never silently: a lock
 *   observed where no tree can hold it (tree absent), or in an
 *   empty tree, still routes through blocked / takeover /
 *   corrupt instead of being dropped on the floor; a shared
 *   observation without the grant sets no flag and enables no
 *   arm; `adoptAvailable` means adoption can succeed now
 *   (grant + present tree + free lock), not merely that a
 *   tree exists. Coexisting trees are flagged
 *   ([StorageResolution.privateTreeAlsoPresent] /
 *   [StorageResolution.sharedTreeAlsoPresent]) in every arm so
 *   wiring can warn instead of orphaning one silently.
 */
internal enum class StorageMode {
    /** App-private `filesDir/home/`; fresh-install default. */
    Private,

    /** Shared-storage plain files (`/sdcard/Frecency`). */
    Power,
}

/** The mode the user (or grandfathering) already settled on. */
internal enum class RecordedStorageMode {
    /** No choice recorded yet: fresh or cross-package install. */
    None,

    Private,
    Power,
}

/**
 * What the caller observed at the shared-storage root. Only
 * meaningful when all-files access is held; see the blindness
 * rule above.
 */
internal enum class SharedTreeState {
    /** Not looked at (the only honest value pre-grant). */
    NotChecked,

    /** Neither `Frecency/` nor legacy `Dikciz/` exists. */
    Absent,

    /** `Frecency/` exists but holds no `config.json`. */
    Empty,

    /** `Frecency/config.json` exists. */
    Present,

    /** Only the legacy `Dikciz/` tree exists. */
    LegacyOnly,

    /** `Frecency/config.json` and a legacy `Dikciz/` tree. */
    BothPresent,
}

/** What the caller observed at `filesDir/home/`. */
internal enum class PrivateTreeState {
    Absent,
    Empty,

    /** `filesDir/home/config.json` exists. */
    Present,
}

/** Classification of the shared tree's `.owner-package` lock. */
internal enum class OwnerLockState {
    /** No lock file: nobody has claimed the tree. */
    Absent,

    /** The lock names this package. */
    Mine,

    /** Another installed package refreshed within the TTL. */
    OtherLive,

    /** Another package, but the lock is at/past the TTL. */
    OtherStale,

    /** The lock's package is no longer installed. */
    OtherUninstalled,

    /** The lock file exists but cannot be trusted. */
    Corrupt,
}

/** Facts gathered by the caller; the resolver itself does no IO. */
internal data class StorageFacts(
    val recordedMode: RecordedStorageMode,
    /**
     * True only for an upgrade of the package that historically
     * owned the shared tree (the grandfathering path). A fresh
     * install of a new package ID is false even on a phone that
     * has a shared tree from the old package.
     */
    val samePackageUpgrade: Boolean,
    val hasAllFilesAccess: Boolean,
    val sharedTree: SharedTreeState,
    val privateTree: PrivateTreeState,
    val ownerLock: OwnerLockState,
    /**
     * Opaque fingerprint of the observed lock (package/pid/
     * timestamp, or a hash of a corrupt file). Carried into
     * the resolution so a takeover offer can bind its
     * confirmation to this exact lock; null when no lock or
     * the caller cannot fingerprint it.
     */
    val ownerLockIdentity: String? = null,
)

internal enum class StorageResolutionKind {
    /** Use the existing private tree. */
    UsePrivate,

    /** Recorded Private with no tree yet: seed the starter. */
    SeedPrivateFresh,

    /** Use the shared tree (grandfathered, adopted, recorded). */
    UsePower,

    /** Show the three-way cutover choice; seed nothing yet. */
    CutoverChoiceRequired,

    /** Grant held but the shared tree was not checked yet. */
    CheckSharedTreeRequired,

    /** Recorded Power but all-files access is gone. */
    GrantRequiredForRecordedPower,

    /** Recorded Power but the shared tree is absent/empty. */
    SharedTreeVanishedChoiceRequired,

    /** Another installed package holds a live lock. */
    BlockedByLiveOwner,

    /** Stale/uninstalled owner: offer explicit takeover. */
    TakeoverAvailable,

    /** Lock file unreadable: explicit user decision required. */
    CorruptLockChoiceRequired,
}

internal data class StorageResolution(
    val kind: StorageResolutionKind,
    /** Active mode, or null while a choice/block is pending. */
    val mode: StorageMode?,
    /** True only where seeding a starter cannot destroy data. */
    val maySeedStarter: Boolean = false,
    /** True when writes to the active root are allowed now. */
    val mayWrite: Boolean = false,
    /** The adopt arm of the cutover choice can succeed. */
    val adoptAvailable: Boolean = false,
    /** Active shared root is the legacy `Dikciz/` name. */
    val legacyRoot: Boolean = false,
    /** Both shared trees exist; `Frecency/` wins, flag it. */
    val sharedTreeConflict: Boolean = false,
    /** Caller should write/refresh the `.owner-package` lock. */
    val claimOwnerLock: Boolean = false,
    /** A private tree also exists beside the verdict. */
    val privateTreeAlsoPresent: Boolean = false,
    /**
     * A shared tree also exists beside the verdict. Only set
     * from a grant-backed observation; pre-grant it is false
     * because the tree cannot be seen, not because it is gone.
     */
    val sharedTreeAlsoPresent: Boolean = false,
    /** Fingerprint of the lock behind blocked/takeover. */
    val ownerLockIdentity: String? = null,
)

internal object StorageRootResolver {

    fun resolve(facts: StorageFacts): StorageResolution =
        when (facts.recordedMode) {
            RecordedStorageMode.Private -> resolveRecordedPrivate(facts)
            RecordedStorageMode.Power -> resolveRecordedPower(facts)
            RecordedStorageMode.None -> resolveUnrecorded(facts)
        }

    private fun sharedPresent(facts: StorageFacts): Boolean =
        facts.hasAllFilesAccess && facts.sharedTree in setOf(
            SharedTreeState.Present,
            SharedTreeState.BothPresent,
            SharedTreeState.LegacyOnly,
        )

    private fun privatePresent(facts: StorageFacts): Boolean =
        facts.privateTree == PrivateTreeState.Present

    /**
     * A shared tree beside the verdict: a present tree, or an
     * empty tree carrying a lock (someone's ownership claim
     * exists even though no config does). Grant-backed only.
     */
    private fun sharedAlsoPresent(facts: StorageFacts): Boolean =
        sharedPresent(facts) || (facts.hasAllFilesAccess &&
            facts.sharedTree == SharedTreeState.Empty &&
            facts.ownerLock != OwnerLockState.Absent)

    private fun resolveRecordedPrivate(
        facts: StorageFacts,
    ): StorageResolution =
        if (facts.privateTree == PrivateTreeState.Present) {
            StorageResolution(
                kind = StorageResolutionKind.UsePrivate,
                mode = StorageMode.Private,
                mayWrite = true,
                sharedTreeAlsoPresent = sharedAlsoPresent(facts),
                sharedTreeConflict = facts.hasAllFilesAccess &&
                    facts.sharedTree ==
                    SharedTreeState.BothPresent,
                legacyRoot = facts.hasAllFilesAccess &&
                    facts.sharedTree == SharedTreeState.LegacyOnly,
            )
        } else {
            // The choice is recorded and no private data exists,
            // so seeding cannot destroy anything. A shared tree
            // appearing beside it changes nothing (no silent
            // switch away from the recorded mode).
            StorageResolution(
                kind = StorageResolutionKind.SeedPrivateFresh,
                mode = StorageMode.Private,
                maySeedStarter = true,
                mayWrite = true,
                sharedTreeAlsoPresent = sharedAlsoPresent(facts),
                sharedTreeConflict = facts.hasAllFilesAccess &&
                    facts.sharedTree ==
                    SharedTreeState.BothPresent,
                legacyRoot = facts.hasAllFilesAccess &&
                    facts.sharedTree == SharedTreeState.LegacyOnly,
            )
        }

    private fun resolveRecordedPower(
        facts: StorageFacts,
    ): StorageResolution {
        if (!facts.hasAllFilesAccess) {
            // Never fall back to a private seed: that would
            // split the home into two trees.
            return StorageResolution(
                kind = StorageResolutionKind
                    .GrantRequiredForRecordedPower,
                mode = null,
                privateTreeAlsoPresent = privatePresent(facts),
            )
        }
        return when (facts.sharedTree) {
            SharedTreeState.NotChecked -> StorageResolution(
                kind = StorageResolutionKind.CheckSharedTreeRequired,
                mode = null,
                privateTreeAlsoPresent = privatePresent(facts),
            )
            SharedTreeState.Absent, SharedTreeState.Empty ->
                resolveVanishedPowerTree(facts)
            SharedTreeState.Present, SharedTreeState.BothPresent,
            SharedTreeState.LegacyOnly,
            -> resolvePowerTree(facts)
        }
    }

    /**
     * Recorded Power, tree absent/empty. A lock can outlive
     * the config in an empty tree, and a lock reported for an
     * absent tree is an inconsistent observation: neither may
     * be silently dropped, because the choice arms that follow
     * (adopt / start fresh) would otherwise walk over another
     * package's ownership. Mine/absent locks keep the plain
     * vanished-tree choice.
     */
    private fun resolveVanishedPowerTree(
        facts: StorageFacts,
    ): StorageResolution {
        val privateAlso = privatePresent(facts)
        if (facts.sharedTree == SharedTreeState.Absent &&
            facts.ownerLock != OwnerLockState.Absent
        ) {
            return StorageResolution(
                kind = StorageResolutionKind
                    .CorruptLockChoiceRequired,
                mode = null,
                privateTreeAlsoPresent = privateAlso,
                ownerLockIdentity = facts.ownerLockIdentity,
            )
        }
        return when (facts.ownerLock) {
            OwnerLockState.OtherLive -> StorageResolution(
                kind = StorageResolutionKind.BlockedByLiveOwner,
                mode = null,
                privateTreeAlsoPresent = privateAlso,
                ownerLockIdentity = facts.ownerLockIdentity,
            )
            OwnerLockState.OtherStale,
            OwnerLockState.OtherUninstalled,
            -> StorageResolution(
                kind = StorageResolutionKind.TakeoverAvailable,
                mode = null,
                privateTreeAlsoPresent = privateAlso,
                ownerLockIdentity = facts.ownerLockIdentity,
            )
            OwnerLockState.Corrupt -> StorageResolution(
                kind = StorageResolutionKind
                    .CorruptLockChoiceRequired,
                mode = null,
                privateTreeAlsoPresent = privateAlso,
                ownerLockIdentity = facts.ownerLockIdentity,
            )
            OwnerLockState.Mine, OwnerLockState.Absent ->
                StorageResolution(
                    kind = StorageResolutionKind
                        .SharedTreeVanishedChoiceRequired,
                    mode = null,
                    privateTreeAlsoPresent = privateAlso,
                )
        }
    }

    private fun resolveUnrecorded(
        facts: StorageFacts,
    ): StorageResolution {
        if (facts.privateTree == PrivateTreeState.Present) {
            // Private data already exists (e.g. the recorded
            // mode was lost): keep using it rather than offering
            // a choice that could orphan it.
            return StorageResolution(
                kind = StorageResolutionKind.UsePrivate,
                mode = StorageMode.Private,
                mayWrite = true,
                sharedTreeAlsoPresent = sharedAlsoPresent(facts),
                sharedTreeConflict = facts.hasAllFilesAccess &&
                    facts.sharedTree ==
                    SharedTreeState.BothPresent,
            )
        }
        val sharedUsable = sharedPresent(facts)
        if (facts.samePackageUpgrade && sharedUsable) {
            // BK-4: existing users notice nothing.
            return resolvePowerTree(facts)
        }
        // Fresh install, cross-package install, or a same-package
        // upgrade without the grant: the shared tree either
        // cannot be seen or must not be adopted silently. The
        // three-way choice runs before any seeding. Adopt is
        // only known-available when the grant already let the
        // caller verify a tree AND its lock is free: a live,
        // stale or corrupt lock means adoption cannot succeed
        // now, whatever the tree looks like. Otherwise the
        // adopt arm first requests the grant and then checks.
        return StorageResolution(
            kind = StorageResolutionKind.CutoverChoiceRequired,
            mode = null,
            adoptAvailable = sharedUsable &&
                facts.ownerLock in setOf(
                    OwnerLockState.Mine,
                    OwnerLockState.Absent,
                ),
            sharedTreeConflict =
                facts.sharedTree == SharedTreeState.BothPresent &&
                    facts.hasAllFilesAccess,
            legacyRoot = facts.hasAllFilesAccess &&
                facts.sharedTree == SharedTreeState.LegacyOnly,
            sharedTreeAlsoPresent = sharedAlsoPresent(facts),
        )
    }

    /** Shared tree verified present under the grant: lock decides. */
    private fun resolvePowerTree(
        facts: StorageFacts,
    ): StorageResolution {
        val legacy = facts.sharedTree == SharedTreeState.LegacyOnly
        val conflict = facts.sharedTree == SharedTreeState.BothPresent
        return when (facts.ownerLock) {
            OwnerLockState.Mine, OwnerLockState.Absent ->
                StorageResolution(
                    kind = StorageResolutionKind.UsePower,
                    mode = StorageMode.Power,
                    mayWrite = true,
                    adoptAvailable = true,
                    legacyRoot = legacy,
                    sharedTreeConflict = conflict,
                    claimOwnerLock = true,
                    privateTreeAlsoPresent = privatePresent(facts),
                    sharedTreeAlsoPresent = true,
                )
            OwnerLockState.OtherLive -> StorageResolution(
                kind = StorageResolutionKind.BlockedByLiveOwner,
                mode = null,
                legacyRoot = legacy,
                sharedTreeConflict = conflict,
                privateTreeAlsoPresent = privatePresent(facts),
                sharedTreeAlsoPresent = true,
                ownerLockIdentity = facts.ownerLockIdentity,
            )
            OwnerLockState.OtherStale,
            OwnerLockState.OtherUninstalled,
            -> StorageResolution(
                kind = StorageResolutionKind.TakeoverAvailable,
                mode = null,
                // Not adoptable now: takeover confirmation
                // (and a claim-time recheck) comes first.
                adoptAvailable = false,
                legacyRoot = legacy,
                sharedTreeConflict = conflict,
                privateTreeAlsoPresent = privatePresent(facts),
                sharedTreeAlsoPresent = true,
                ownerLockIdentity = facts.ownerLockIdentity,
            )
            OwnerLockState.Corrupt -> StorageResolution(
                kind = StorageResolutionKind
                    .CorruptLockChoiceRequired,
                mode = null,
                legacyRoot = legacy,
                sharedTreeConflict = conflict,
                privateTreeAlsoPresent = privatePresent(facts),
                sharedTreeAlsoPresent = true,
                ownerLockIdentity = facts.ownerLockIdentity,
            )
        }
    }
}

/**
 * The `.owner-package` lock record (`{packageName, pid,
 * updatedAtEpochMs}` in the shared tree root). The active Power
 * instance refreshes it every [REFRESH_MILLISECONDS]; another
 * package treats it as live for [TTL_MILLISECONDS]. The longer
 * TTL than refresh absorbs a backgrounded launcher missing a
 * refresh, and every write re-checks ownership (NEXT-QUEUE-V3
 * §8.1 addition) so a missed refresh degrades to read-only,
 * never to two writers.
 */
internal data class OwnerLock(
    val packageName: String,
    val pid: Int,
    val updatedAtEpochMs: Long,
) {
    companion object {
        const val FILE_NAME = ".owner-package"
        const val REFRESH_MILLISECONDS = 60_000L
        const val TTL_MILLISECONDS = 120_000L

        /**
         * Classify a parsed lock. A null [lock] with
         * [lockFilePresent] false is [OwnerLockState.Absent];
         * present-but-unparseable (null lock, blank package,
         * non-positive pid or timestamp) is
         * [OwnerLockState.Corrupt]. A timestamp in the future
         * (clock skew) counts as live: fail closed.
         */
        fun classify(
            lock: OwnerLock?,
            lockFilePresent: Boolean,
            myPackageName: String,
            nowEpochMs: Long,
            ownerPackageInstalled: Boolean,
        ): OwnerLockState {
            if (!lockFilePresent) return OwnerLockState.Absent
            if (lock == null || lock.packageName.isBlank() ||
                lock.pid <= 0 || lock.updatedAtEpochMs <= 0L
            ) {
                return OwnerLockState.Corrupt
            }
            if (lock.packageName == myPackageName) {
                return OwnerLockState.Mine
            }
            if (!ownerPackageInstalled) {
                return OwnerLockState.OtherUninstalled
            }
            val age = nowEpochMs - lock.updatedAtEpochMs
            return if (age < TTL_MILLISECONDS) {
                OwnerLockState.OtherLive
            } else {
                OwnerLockState.OtherStale
            }
        }
    }
}

internal enum class OwnerWriteGate {
    /** Lock is mine: write, then refresh the lock. */
    Allow,

    /** No lock: write, and claim the lock first. */
    AllowAndClaim,

    /** Someone else may be writing: go read-only. */
    ReadOnly,

    /** Explicit takeover confirmation required before writing. */
    TakeoverRequired,
}

/** Per-write ownership check for Power mode (§8.1 addition). */
internal fun ownerWriteGate(lock: OwnerLockState): OwnerWriteGate =
    when (lock) {
        OwnerLockState.Mine -> OwnerWriteGate.Allow
        OwnerLockState.Absent -> OwnerWriteGate.AllowAndClaim
        OwnerLockState.OtherLive, OwnerLockState.Corrupt ->
            OwnerWriteGate.ReadOnly
        OwnerLockState.OtherStale, OwnerLockState.OtherUninstalled ->
            OwnerWriteGate.TakeoverRequired
    }

/** Per-mode contract facts (MILESTONE-PLAN §4.6). */
internal object StorageModeContract {
    /** Raw MCP file tools may reach the home tree only in Power. */
    fun fileToolsMayReachHome(mode: StorageMode): Boolean =
        mode == StorageMode.Power

    /** External-editor watching only exists for plain files. */
    fun externalWatcherEnabled(mode: StorageMode): Boolean =
        mode == StorageMode.Power

    fun requiresAllFilesAccess(mode: StorageMode): Boolean =
        mode == StorageMode.Power
}

/**
 * Pure path construction for both modes. Callers pass the
 * platform roots (`filesDir`, external storage root) as strings;
 * nothing here touches the filesystem. This is the seam that
 * replaces hardcoded `/sdcard/Frecency/...` construction (e.g.
 * the web-widget context path) once wiring lands.
 */
internal object StoragePaths {
    const val PRIVATE_HOME_DIRECTORY = "home"
    const val SHARED_HOME_DIRECTORY = "Frecency"
    const val LEGACY_SHARED_HOME_DIRECTORY = "Dikciz"
    const val LOGS_DIRECTORY = "logs"

    fun privateHome(filesDirPath: String): String =
        join(filesDirPath, PRIVATE_HOME_DIRECTORY)

    fun sharedHome(
        externalRootPath: String,
        legacy: Boolean = false,
    ): String = join(
        externalRootPath,
        if (legacy) {
            LEGACY_SHARED_HOME_DIRECTORY
        } else {
            SHARED_HOME_DIRECTORY
        },
    )

    fun homeRoot(
        mode: StorageMode,
        filesDirPath: String,
        externalRootPath: String,
        legacy: Boolean = false,
    ): String = when (mode) {
        StorageMode.Private -> privateHome(filesDirPath)
        StorageMode.Power -> sharedHome(externalRootPath, legacy)
    }

    /** Private mode logs beside the tree, Power logs inside it. */
    fun logsDirectory(
        mode: StorageMode,
        filesDirPath: String,
        externalRootPath: String,
        legacy: Boolean = false,
    ): String = when (mode) {
        StorageMode.Private -> join(filesDirPath, LOGS_DIRECTORY)
        StorageMode.Power -> join(
            sharedHome(externalRootPath, legacy),
            LOGS_DIRECTORY,
        )
    }

    /** `pages/<page>/widgets/<widget>` under the active root. */
    fun webWidgetDirectory(
        homeRootPath: String,
        pageId: String,
        widgetId: String,
    ): String {
        requireSafeSegment(pageId)
        requireSafeSegment(widgetId)
        return listOf(homeRootPath, "pages", pageId, "widgets", widgetId)
            .joinToString("/")
    }

    private fun requireSafeSegment(segment: String) {
        require(
            segment.isNotBlank() && '/' !in segment &&
                '\\' !in segment && segment != "." && segment != "..",
        ) { "unsafe path segment" }
    }

    private fun join(parent: String, child: String): String =
        parent.trimEnd('/') + "/" + child.trimStart('/')
}
