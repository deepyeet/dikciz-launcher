package org.fossify.home.dikciz

import android.content.ComponentCallbacks2

/**
 * Home-return rendering decisions, kept pure so the flash fixes are
 * unit-testable without a device.
 *
 * Returning home after long other-app use flashed an empty
 * wallpaper page even though the process, activity and rendered
 * page canvases all survived (no process-death exits, fingerprint
 * reload skip intact). The retained surface was being disturbed on
 * the return path itself: window enter animation, a dock rebuild
 * for identical entries, an asynchronous animated page reselection,
 * and service starts competing with the first frame. The helpers
 * here pin the two decisions that are easy to regress silently:
 * when a dock refresh is a visual no-op, and which memory-trim
 * levels may drop retained neighbor pages.
 */

/** What one rendered dock slot looks like, independent of callbacks. */
internal data class DikcizDockRenderIdentity(
    val key: String,
    val label: String,
    val semanticID: String,
    /** Identity token for the icon bitmap; compared by reference. */
    val iconToken: Any?,
)

/**
 * True when [new] would render pixel-identically to [old]: same
 * components in the same order, same labels, same icon bitmaps.
 * Callbacks are deliberately excluded; the dock rebinds them onto
 * the retained buttons instead of rebuilding the row.
 */
internal fun dikcizDockRenderUnchanged(
    old: List<DikcizDockRenderIdentity>,
    new: List<DikcizDockRenderIdentity>,
): Boolean {
    if (old.size != new.size) return false
    return old.indices.all { index ->
        val previous = old[index]
        val current = new[index]
        previous.key == current.key &&
            previous.label == current.label &&
            previous.semanticID == current.semanticID &&
            previous.iconToken === current.iconToken
    }
}

internal enum class DikcizTrimAction {
    /** Record only; retained surfaces stay. */
    LogOnly,

    /**
     * Drop retained neighbor page canvases and halve the icon
     * cache. The visible page, its WebViews and the bitmaps its
     * drawables reference are never touched, so the surface the
     * user returns to does not repaint from empty.
     */
    TrimRetainedNeighbors,
}

/**
 * Trim policy. UI_HIDDEN fires on every backgrounding, so it must
 * not drop the neighbor cache or every home return would pay a
 * rebuild. RUNNING_CRITICAL (foreground, system about to kill)
 * and BACKGROUND and beyond (process in the LRU list during long
 * other-app use, exactly the reported flash window) free the
 * retained neighbors to protect the process and visible page.
 */
internal fun dikcizTrimAction(level: Int): DikcizTrimAction = when {
    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ->
        DikcizTrimAction.TrimRetainedNeighbors
    level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ->
        DikcizTrimAction.TrimRetainedNeighbors
    else -> DikcizTrimAction.LogOnly
}

/**
 * Which page a Home return lands on (owner backlog
 * 2026-12-22: "return to chosen page or original page").
 * This is the existing `chrome.rememberLastPage` setting
 * presented by outcome, not a second schema key: a second
 * key would need a precedence rule against the first and
 * could brick nothing but confuse everything. Default is
 * [OriginalPage], preserving the shipped behaviour
 * (rememberLastPage default on since 0.71.0); the default
 * value is omitted from persisted JSON, so downgrade to a
 * build with the strict chrome codec is unaffected for
 * owners who never opt into [ChosenPage].
 */
internal enum class DikcizHomeReturnPageMode(
    val rememberLastPage: Boolean,
) {
    /** Stay on the page the owner left (default). */
    OriginalPage(rememberLastPage = true),

    /** Reselect the chosen home page on every return. */
    ChosenPage(rememberLastPage = false),
    ;

    companion object {
        fun fromRememberLastPage(
            rememberLastPage: Boolean,
        ): DikcizHomeReturnPageMode =
            if (rememberLastPage) OriginalPage else ChosenPage
    }
}

/**
 * Page a Home return must select, or null to keep the
 * current selection. [ChosenPage] with a stale home page
 * id (page deleted since it was chosen) keeps the current
 * page instead of selecting a page that does not exist;
 * configuration repair owns fixing the stored id.
 */
internal fun dikcizHomeReturnTargetPageID(
    mode: DikcizHomeReturnPageMode,
    selectedPageID: String,
    homePageID: String,
    pageIDs: Collection<String>,
): String? = when (mode) {
    DikcizHomeReturnPageMode.OriginalPage -> null
    DikcizHomeReturnPageMode.ChosenPage ->
        homePageID.takeIf {
            it != selectedPageID && it in pageIDs
        }
}

/**
 * Synchronous invalidation plan for a package event.
 * A removed package must leave every displayed surface
 * immediately: the order-stability hold that protects a
 * visible order from mid-aim swaps must never keep an
 * uninstalled app on screen, and the async usage scan
 * that refills the row lands later. Added/changed
 * packages are the same explicit boundary (install or
 * update finished), so their refresh also adopts now
 * instead of holding for idle/return.
 */
internal data class DikcizPackageEventPlan(
    /** Adopt the refresh now; never hold it pending. */
    val adoptRefreshImmediately: Boolean,
    /** Prune the package from displayed state synchronously. */
    val pruneDisplayedPackage: Boolean,
)

internal fun dikcizPackageEventPlan(
    action: String?,
    replacing: Boolean,
): DikcizPackageEventPlan? {
    // Mid-update REMOVED/ADDED pair: the REPLACED event
    // that follows is the boundary; acting on the pair
    // would blank surfaces for a still-installed app.
    if (replacing &&
        action != android.content.Intent.ACTION_PACKAGE_REPLACED
    ) {
        return null
    }
    return when (action) {
        android.content.Intent.ACTION_PACKAGE_REMOVED ->
            DikcizPackageEventPlan(
                adoptRefreshImmediately = true,
                pruneDisplayedPackage = true,
            )
        android.content.Intent.ACTION_PACKAGE_ADDED,
        android.content.Intent.ACTION_PACKAGE_CHANGED,
        android.content.Intent.ACTION_PACKAGE_REPLACED,
        -> DikcizPackageEventPlan(
            adoptRefreshImmediately = true,
            pruneDisplayedPackage = false,
        )
        else -> null
    }
}

/** Drop every entry whose package is [packageName]. */
internal fun <T> List<T>.withoutPackage(
    packageName: String,
    packageOf: (T) -> String,
): List<T> = filter { packageOf(it) != packageName }

/**
 * Drop only the [userSerialNumber] copy of [packageName]:
 * uninstalling the personal copy must not hide the still
 * installed work copy (or vice versa) from a surface that
 * lists both profiles.
 */
internal fun <T> List<T>.withoutPackageCopy(
    packageName: String,
    userSerialNumber: Long,
    packageOf: (T) -> String,
    serialOf: (T) -> Long,
): List<T> = filter {
    packageOf(it) != packageName ||
        serialOf(it) != userSerialNumber
}

/**
 * Whether an async scan result may land. Scans capture the
 * catalogue generation at start; a package event bumps it
 * and prunes displayed state synchronously, so a result
 * computed across the event still contains the removed
 * package and must be dropped (the event already queued a
 * fresh scan), never applied or held pending over the
 * pruned state.
 */
internal enum class DikcizScanLanding { Apply, DropStale }

internal fun dikcizScanLanding(
    capturedGeneration: Int,
    currentGeneration: Int,
): DikcizScanLanding =
    if (capturedGeneration == currentGeneration) {
        DikcizScanLanding.Apply
    } else {
        DikcizScanLanding.DropStale
    }

/** Package part of a flattened component key. */
internal fun dikcizComponentKeyPackage(key: String): String =
    key.substringBefore('/')
