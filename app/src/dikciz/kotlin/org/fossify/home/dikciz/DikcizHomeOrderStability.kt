package org.fossify.home.dikciz

/**
 * Home-return order stability (0.87.0).
 *
 * Diagnosis: returning to Home rendered the retained surface
 * instantly, then the asynchronous frecency refresh (usage-event
 * scan on the dock executor, roughly a second) landed and
 * rebound the predictive dock, the Frequent/suggestions widget,
 * the categories widget and group previews in place. Icons
 * jumped to new positions while the owner was already aiming
 * at the old ones, causing wrong taps. The Frequent HTML
 * widget had the same shape through the data projection: every
 * fetch recomputed the ranked pool, so a refetch after return
 * swapped the order under the finger.
 *
 * Fix: the displayed order is frozen while Home is visible.
 * A freshly computed order is held as pending and applied only
 * at a boundary the owner is not aiming through:
 * - the next Home return, synchronously before the first frame
 *   (the cached order renders instantly, the pending order
 *   replaces it before anything is tappable),
 * - while Home is not visible (a refresh triggered on stop
 *   computes and applies off-screen, so the next return's
 *   first frame already carries the fresh order), or
 * - after a long idle stretch with no touch.
 *
 * First fill (nothing displayed yet) and owner-initiated
 * changes (pin/hide/dock-mode/widget edits, configuration
 * renders) apply immediately: there is no aimed-at order to
 * protect, or the owner just asked for the change.
 *
 * Adoption hysteresis: score-ordered surfaces (categories,
 * Frequent pool; the frecency dock already had it) merge the
 * candidate order against the displayed order through
 * [DikcizStability], so near peers do not swap on score noise
 * even at an adoption boundary. Prediction-ordered surfaces
 * (predictive dock recency slot, suggestions) deliberately
 * skip score hysteresis — the recency slot is an intentional
 * change a frecency margin would block — and rely on the
 * freeze timing alone.
 */
internal object DikcizHomeOrderStability {
    /**
     * No-touch stretch after which a pending order may apply
     * while Home stays visible. Long enough that the owner is
     * plainly not mid-aim; the normal adoption path is the
     * next return, not this timer.
     */
    const val IDLE_APPLY_MILLISECONDS = 45_000L

    enum class Decision { ApplyNow, HoldPending }

    /**
     * Whether a freshly computed order may replace the
     * displayed one right now. [displayedKeys] empty means
     * first fill. Times are elapsed-realtime milliseconds;
     * [lastTouchMilliseconds] is the last owner touch (or the
     * return moment, since a touch is imminent then).
     */
    fun decide(
        homeVisible: Boolean,
        displayedKeys: List<String>,
        candidateKeys: List<String>,
        nowMilliseconds: Long,
        visibleSinceMilliseconds: Long,
        lastTouchMilliseconds: Long,
        userInitiated: Boolean = false,
    ): Decision {
        if (candidateKeys == displayedKeys) {
            // Rebind is a visual no-op; labels/icons may refresh.
            return Decision.ApplyNow
        }
        if (userInitiated) return Decision.ApplyNow
        if (displayedKeys.isEmpty()) return Decision.ApplyNow
        if (!homeVisible) return Decision.ApplyNow
        if (isIdle(nowMilliseconds, visibleSinceMilliseconds, lastTouchMilliseconds)) {
            return Decision.ApplyNow
        }
        return Decision.HoldPending
    }

    /**
     * A dynamic-dock scan that produced no entries while a
     * row is displayed is transient (usage access briefly
     * unavailable around a launch/return, or entry building
     * dropped every candidate despite scores existing) and
     * must be discarded, never adopted or held as pending:
     * adopting it blanked the dock at the next return, and
     * the categories guard then held the recovery scan
     * because the dock was empty (0.91.0). A genuinely empty
     * result (usage available, no scores, no candidates)
     * still adopts, as do static mode and owner-initiated
     * changes.
     */
    fun isTransientEmptyDock(
        displayedKeys: List<String>,
        candidateKeys: List<String>,
        usageAvailable: Boolean,
        hasScores: Boolean,
        userInitiated: Boolean,
        staticMode: Boolean,
    ): Boolean =
        displayedKeys.isNotEmpty() && candidateKeys.isEmpty() &&
            !userInitiated && !staticMode &&
            (!usageAvailable || hasScores)

    /** Idle = visible and untouched for the whole idle window. */
    fun isIdle(
        nowMilliseconds: Long,
        visibleSinceMilliseconds: Long,
        lastTouchMilliseconds: Long,
    ): Boolean =
        nowMilliseconds - visibleSinceMilliseconds >= IDLE_APPLY_MILLISECONDS &&
            nowMilliseconds - lastTouchMilliseconds >= IDLE_APPLY_MILLISECONDS

    /** Earliest moment a held order could apply by idleness. */
    fun idleDeadlineMilliseconds(
        visibleSinceMilliseconds: Long,
        lastTouchMilliseconds: Long,
    ): Long =
        maxOf(visibleSinceMilliseconds, lastTouchMilliseconds) +
            IDLE_APPLY_MILLISECONDS

    /**
     * Merge a candidate score order against the displayed
     * order with hysteresis: a challenger passes an incumbent
     * (or displaces one from the window) only by beating its
     * score by [margin]; pins always take their ranked place.
     * No churn budget here — the freeze already bounds how
     * often adoption can happen.
     */
    // protectedSlots = candidateOrder.size below makes the
    // whole list the protected window; DikcizStability keeps
    // that affordable with precomputed rank/membership lookups
    // instead of linear scans inside its swap passes.
    fun hysteresisOrder(
        previousOrder: List<String>,
        candidateOrder: List<String>,
        scores: Map<String, Double>,
        margin: Double,
        pinned: Set<String> = emptySet(),
    ): List<String> {
        if (previousOrder.isEmpty() || candidateOrder.isEmpty()) {
            return candidateOrder
        }
        return DikcizStability.stabilize(
            previousOrder = previousOrder,
            ranked = candidateOrder,
            scores = scores,
            pinned = pinned,
            margin = margin,
            churnBudget = Int.MAX_VALUE,
            protectedSlots = candidateOrder.size,
        ).order
    }

    /**
     * Reorder [items] to follow [order] (keys not in [order]
     * keep their relative order at the end; keys in [order]
     * with no item are skipped).
     */
    fun <T> reorderByKeys(
        items: List<T>,
        order: List<String>,
        keyOf: (T) -> String,
    ): List<T> {
        if (items.size < 2 || order.isEmpty()) return items
        val rank = order.withIndex().associate { (index, key) -> key to index }
        return items.sortedBy { rank[keyOf(it)] ?: Int.MAX_VALUE }
    }

    /**
     * Freeze a section's displayed order against a candidate:
     * survivors keep their displayed relative order, newcomers
     * (membership edits) append in candidate order. Used for
     * category sections rebound while Home is visible, where
     * the score cache may have moved since the section was
     * first shown.
     */
    fun frozenOrder(
        displayedOrder: List<String>,
        candidateOrder: List<String>,
    ): List<String> {
        if (displayedOrder.isEmpty()) return candidateOrder
        val candidateSet = candidateOrder.toSet()
        val survivors = displayedOrder.filter { it in candidateSet }
        val survivorSet = survivors.toSet()
        return survivors + candidateOrder.filter { it !in survivorSet }
    }
}

/**
 * Process-scope displayed-order state (0.87.0). Returning
 * Home can recreate the activity in the same process; the
 * new instance seeds and renders synchronously, and without
 * the adopted scores/category order it would bind categories
 * in label order, then jump when the first scan adopted.
 * Holding the last adopted scores, pins and per-section
 * displayed order here lets the recreated surface render
 * the same order the owner last saw. Dock/suggestion entry
 * objects hold view callbacks and stay instance-scoped:
 * their views start empty on recreate, so first fill
 * applies immediately and nothing shown moves.
 */
internal object DikcizDisplayedOrderState {
    @Volatile
    var scores: Map<String, Double> = emptyMap()
        private set

    @Volatile
    var pins: Map<String, Int> = emptyMap()
        private set

    /** Displayed category-section order by widget:section. */
    val categoryOrder = mutableMapOf<String, List<String>>()

    fun publishScores(
        scores: Map<String, Double>,
        pins: Map<String, Int>,
    ) {
        this.scores = scores
        this.pins = pins
    }
}

/**
 * One Frequent-pool item as served by the frecency data
 * projection. Cached whole so a frozen serve is byte-stable:
 * order, labels, category and dock flag all hold until the
 * next adoption boundary.
 */
internal data class DikcizFrequentPoolItem(
    val label: String,
    val component: String,
    val packageName: String,
    val category: String?,
    val dock: Boolean,
)

internal data class DikcizFrequentPool(
    val items: List<DikcizFrequentPoolItem>,
    val usageAvailable: Boolean,
)

/**
 * Process-wide frozen Frequent pool (0.87.0). The projection
 * serves [cached] while Home is visible and not idle, adopts
 * a freshly computed pool (merged through hysteresis against
 * the cached order) at return/idle/off-screen boundaries.
 * Blocked or uninstalled packages are filtered at serve time
 * even from cache: hiding or uninstalling an app must never
 * be undone by the freeze.
 */
internal object DikcizFrequentOrderCache {
    private val lock = Any()
    private var cached: DikcizFrequentPool? = null

    fun cachedPool(): DikcizFrequentPool? = synchronized(lock) { cached }

    /** Store an adopted pool; returns it for serving. */
    fun adopt(pool: DikcizFrequentPool): DikcizFrequentPool =
        synchronized(lock) {
            cached = pool
            pool
        }

    fun clear() {
        synchronized(lock) { cached = null }
    }

    /**
     * Drop [packageName] from the frozen pool now. Serve
     * time already filters uninstalled packages, but the
     * cached order itself must not keep ranking a removed
     * app for hysteresis after a reinstall.
     */
    fun invalidatePackage(packageName: String) {
        synchronized(lock) {
            cached = cached?.copy(
                items = cached?.items.orEmpty()
                    .withoutPackage(packageName) {
                        it.packageName
                    },
            )
        }
    }

    /**
     * The pool to serve from cache under the freeze, or null
     * when the caller should compute and adopt a fresh pool
     * (no cache yet, Home not visible, or idle).
     */
    fun frozenPool(
        homeVisible: Boolean,
        nowMilliseconds: Long,
        visibleSinceMilliseconds: Long,
        lastTouchMilliseconds: Long,
        blockedPackages: Set<String>,
        installedPackages: Set<String>,
    ): DikcizFrequentPool? {
        val pool = cachedPool() ?: return null
        if (pool.items.isEmpty()) return null
        val decision = DikcizHomeOrderStability.decide(
            homeVisible = homeVisible,
            displayedKeys = pool.items.map { it.packageName },
            // A fresh order is unknown without computing it;
            // any difference is assumed, so the freeze decision
            // rests on visibility/idle alone.
            candidateKeys = emptyList(),
            nowMilliseconds = nowMilliseconds,
            visibleSinceMilliseconds = visibleSinceMilliseconds,
            lastTouchMilliseconds = lastTouchMilliseconds,
        )
        if (decision != DikcizHomeOrderStability.Decision.HoldPending) {
            return null
        }
        return pool.copy(
            items = pool.items.filter { item ->
                item.packageName !in blockedPackages &&
                    item.packageName in installedPackages
            },
        )
    }

    /**
     * Merge a freshly computed pool against the cached order
     * with score hysteresis, adopt it, and return the adopted
     * pool. First adoption (no cache) takes the fresh order.
     */
    fun adoptFresh(
        fresh: DikcizFrequentPool,
        scores: Map<String, Double>,
        margin: Double,
        pinnedPackages: Set<String>,
    ): DikcizFrequentPool {
        val previous = cachedPool()
        if (previous == null || previous.items.isEmpty()) {
            return adopt(fresh)
        }
        val order = DikcizHomeOrderStability.hysteresisOrder(
            previousOrder = previous.items.map { it.packageName },
            candidateOrder = fresh.items.map { it.packageName },
            scores = scores,
            margin = margin,
            pinned = pinnedPackages,
        )
        return adopt(
            fresh.copy(
                items = DikcizHomeOrderStability.reorderByKeys(
                    fresh.items, order,
                ) { it.packageName },
            ),
        )
    }
}
