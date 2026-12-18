package org.fossify.home.dikciz

/**
 * Process-lifetime home state that must survive activity recreation.
 *
 * Evidence (0.50.9 diagnostics, Pixel 7): returning Home recreated
 * the activity in the same process (activityCreateCount=2, no
 * process death). The new instance had no configuration, so
 * onStart ran the full synchronous load+render (~408 ms) behind
 * the transparent starting window, and the instance-scoped
 * last-stopped timestamp was gone, so no home_return_first_frame
 * was logged. The user saw a navy flash (HTML widget cards),
 * then bare background, then the populated page.
 *
 * This cache holds the last successfully applied configuration
 * (plus the watched-tree fingerprints recorded for it) and the
 * home-return stop/trim record at process scope. A recreated
 * activity seeds and renders from it synchronously before the
 * first frame, then the existing asynchronous fingerprint reload
 * validates it against disk and applies any change. The cache is
 * never a source of truth: safe mode never seeds from or stores
 * into it, an observed external change drops the fingerprints so
 * the validating reload cannot skip, and a fatal configuration
 * error or a safe-mode save/replace/reset invalidates it whole.
 */
internal class DikcizHomeProcessCache {
    /** Stop/trim record consumed by the next home-return log. */
    internal data class StopRecord(
        val stoppedElapsedMilliseconds: Long,
        val trimCountSinceStop: Int,
        val maxTrimLevelSinceStop: Int,
    )

    private val lock = Any()
    private var configuration: HomeConfiguration? = null
    private var configurationFingerprints: Map<String, String>? = null
    private var stoppedElapsedMilliseconds = 0L
    private var trimCountSinceStop = 0
    private var maxTrimLevelSinceStop = 0

    /**
     * Records the live configuration after a load, save, or
     * replace applied it. Fingerprints recorded for a different
     * configuration instance are dropped: they describe the tree
     * the previous configuration was loaded from, and reusing
     * them could let the validating reload skip a real change.
     * The fingerprint refresh after an own save re-records them.
     */
    fun storeConfiguration(value: HomeConfiguration) {
        synchronized(lock) {
            if (configuration !== value) {
                configurationFingerprints = null
            }
            configuration = value
        }
    }

    /**
     * Records watched-tree fingerprints for [value]. Ignored when
     * [value] is no longer the cached configuration, so a late
     * fingerprint scan cannot pin fingerprints onto a newer save.
     */
    fun storeFingerprints(
        value: HomeConfiguration,
        fingerprints: Map<String, String>?,
    ) {
        synchronized(lock) {
            if (configuration === value) {
                configurationFingerprints = fingerprints
            }
        }
    }

    /** Drops fingerprints only; the seed stays, validation reloads. */
    fun invalidateFingerprints() {
        synchronized(lock) {
            configurationFingerprints = null
        }
    }

    /** Drops the cached configuration whole (error/safe-mode paths). */
    fun invalidateConfiguration() {
        synchronized(lock) {
            configuration = null
            configurationFingerprints = null
        }
    }

    /**
     * The configuration a recreated activity may seed from, or
     * null. Safe mode never seeds: it renders the bundled page
     * only, and a cached normal configuration must not leak in.
     */
    fun seedConfiguration(safeMode: Boolean): HomeConfiguration? {
        if (safeMode) return null
        return synchronized(lock) { configuration }
    }

    fun seedFingerprints(
        value: HomeConfiguration,
    ): Map<String, String>? = synchronized(lock) {
        if (configuration === value) configurationFingerprints else null
    }

    fun recordStopped(elapsedMilliseconds: Long) {
        synchronized(lock) {
            stoppedElapsedMilliseconds = elapsedMilliseconds
            trimCountSinceStop = 0
            maxTrimLevelSinceStop = 0
        }
    }

    fun recordTrim(level: Int) {
        synchronized(lock) {
            trimCountSinceStop += 1
            if (level > maxTrimLevelSinceStop) {
                maxTrimLevelSinceStop = level
            }
        }
    }

    /**
     * Consumes the stop record for the home-return log, or null
     * when the surface was never stopped in this process (cold
     * start). Process scope is what lets the log fire on the
     * recreate path, where the instance that stopped is gone.
     */
    fun consumeStopRecord(): StopRecord? = synchronized(lock) {
        if (stoppedElapsedMilliseconds <= 0L) {
            null
        } else {
            val record = StopRecord(
                stoppedElapsedMilliseconds = stoppedElapsedMilliseconds,
                trimCountSinceStop = trimCountSinceStop,
                maxTrimLevelSinceStop = maxTrimLevelSinceStop,
            )
            stoppedElapsedMilliseconds = 0L
            trimCountSinceStop = 0
            maxTrimLevelSinceStop = 0
            record
        }
    }

    companion object {
        /** The one process-lifetime cache shared by home instances. */
        val process = DikcizHomeProcessCache()
    }
}

/**
 * Whether a starting home instance should seed from the process
 * cache: only when it has nothing rendered of its own (a fresh
 * or recreated instance), never in safe mode, and only when a
 * previous instance actually applied a configuration.
 */
internal fun dikcizShouldSeedFromProcessCache(
    hasLiveConfiguration: Boolean,
    safeMode: Boolean,
    hasCachedConfiguration: Boolean,
): Boolean = !hasLiveConfiguration && !safeMode && hasCachedConfiguration

/**
 * Whether an HTML widget WebView may become visible: its first
 * page must have finished and the view must be laid out at its
 * final grid size. Before that, Chromium can paint the document
 * at a provisional viewport where a card styled min-height:100vh
 * covers far more than its cell (the navy flash). Once revealed,
 * later reloads stay visible; the size is already final.
 */
internal fun dikcizHtmlWidgetShouldReveal(
    alreadyRevealed: Boolean,
    pageFinished: Boolean,
    widthPixels: Int,
    heightPixels: Int,
): Boolean = alreadyRevealed ||
    (pageFinished && widthPixels > 0 && heightPixels > 0)

/**
 * Whether a configuration change that no longer recreates the
 * activity needs a surface re-render. Visual changes (uiMode,
 * density, font scale, locale, layout direction, color mode,
 * screen size/layout) re-resolve colors, dimensions, and text
 * from the in-memory configuration; keyboard-only changes do
 * not. An active widget edit/move/resize defers the re-render
 * rather than tearing the gesture surface down mid-interaction.
 */
internal fun dikcizConfigurationChangeNeedsRender(
    changeMask: Int,
    visualChangeMask: Int,
    hasActiveWidgetInteraction: Boolean,
): Boolean = changeMask and visualChangeMask != 0 &&
    !hasActiveWidgetInteraction
