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
