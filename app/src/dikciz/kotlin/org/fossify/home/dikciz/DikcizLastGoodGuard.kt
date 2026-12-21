package org.fossify.home.dikciz

/**
 * P1 read-only enforcement for the last-good fallback (review B1).
 *
 * While the rendered home is the last-good snapshot because the
 * live tree failed to load, the live tree must stay byte-untouched
 * until the owner explicitly chooses "Keep this working version"
 * (or fixes the files / enters Safe Mode, whose creation clears
 * this guard). The banner string promises exactly that,
 * so enforcement lives below every mutation surface, not in view
 * enabled state:
 *
 * - [HomeConfigStore] refuses structural saves, selected-page
 *   writes and widget-library writes while active (the central
 *   choke point every UI edit, settings dialog and MCP config
 *   write funnels through), except load-time system migrations
 *   over a live tree that just parsed cleanly and staged
 *   (override-root) trees, which are not the live home.
 * - The automation gate refuses non-read-only commands while
 *   active (file writes, shell, backup restore and friends never
 *   reach a store), with a small benign-navigation allowlist.
 * - Backup restore refuses while active; Keep first, then restore.
 *
 * The one explicit recovery write is Keep itself, wrapped in
 * [withExplicitRecovery] so its undo-journaled replace proceeds.
 * Process-scoped: the activity publishes on every transition; a
 * clean live reload clears it, and Safe Mode creation clears it
 * so the repair surface is never trapped by a stale guard.
 */
internal object DikcizLastGoodGuard {
    const val MESSAGE_READ_ONLY =
        "last-good home is read-only; keep the working version, " +
            "fix the configuration files, or restart in safe mode " +
            "before making changes"

    @Volatile
    var isActive: Boolean = false
        private set

    private val explicitRecoveryDepth = ThreadLocal.withInitial { 0 }

    fun setActive(active: Boolean) {
        isActive = active
    }

    /** True while this thread is inside the explicit Keep write. */
    val inExplicitRecovery: Boolean
        get() = explicitRecoveryDepth.get() > 0

    fun <T> withExplicitRecovery(block: () -> T): T {
        explicitRecoveryDepth.set(explicitRecoveryDepth.get() + 1)
        try {
            return block()
        } finally {
            explicitRecoveryDepth.set(explicitRecoveryDepth.get() - 1)
        }
    }

    /**
     * Refuse a live-tree mutation while the fallback is active.
     * [operation] names the refused write for the error surface.
     */
    fun requireWritable(operation: String) {
        if (isActive && !inExplicitRecovery) {
            throw HomeConfigException(
                "$operation refused: $MESSAGE_READ_ONLY",
            )
        }
    }
}
