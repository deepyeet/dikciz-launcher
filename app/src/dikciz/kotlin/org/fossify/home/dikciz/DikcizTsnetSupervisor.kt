package org.fossify.home.dikciz

/**
 * Pure supervisor state machine for embedded tsnet recovery and
 * loopback listener self-healing (PLAN.md v2 FT-2 / B1).
 *
 * Keeps zero Android dependencies so every backoff, non-transient
 * error block, network-change reset, and split-brain transition is
 * deterministically unit-tested with an injected elapsed-time clock.
 */
internal class DikcizTsnetSupervisor(
    private val scheduleDelaysMs: List<Long> = DEFAULT_BACKOFF_MS,
) {
    init {
        require(scheduleDelaysMs.isNotEmpty()) { "scheduleDelaysMs must not be empty" }
    }

    enum class Action { NONE, START_TSNET, HEAL_LOOPBACK_LISTENERS }

    data class Snapshot(
        val consecutiveFailures: Int,
        val nextRetryAtElapsedMs: Long?,
        val lastFailureError: String?,
        val retryBlocked: Boolean,
        val splitBrainDetected: Boolean,
    )

    private var consecutiveFailures: Int = 0
    private var nextRetryAtElapsedMs: Long? = null
    private var lastFailureError: String? = null
    private var retryBlocked: Boolean = false
    private var splitBrainDetected: Boolean = false

    @Synchronized
    fun onStartSucceeded() {
        consecutiveFailures = 0
        nextRetryAtElapsedMs = null
        lastFailureError = null
        retryBlocked = false
        // The split-brain observation predates this (re)start;
        // leaving it set would show snapshot readers a stale
        // split-brain until the next watchdog tick. The next
        // tick recomputes it from live listener state, so a
        // still-dead listener re-raises it then.
        splitBrainDetected = false
    }

    /**
     * Records a failed tsnet start attempt. Non-transient configuration
     * or build errors latch [retryBlocked] and return null so watchdog
     * polls never spin in an infinite retry loop until explicit reset
     * ([resetNonTransientBlock] or [onStartSucceeded]). Transient errors
     * advance exponential backoff starting at index 0 (5_000 ms).
     */
    @Synchronized
    fun onStartFailed(error: String, nowElapsedMs: Long): Long? {
        lastFailureError = error
        if (error in NON_TRANSIENT_ERRORS) {
            retryBlocked = true
            nextRetryAtElapsedMs = null
            return null
        }
        retryBlocked = false
        consecutiveFailures += 1
        val index = (consecutiveFailures - 1).coerceAtMost(scheduleDelaysMs.lastIndex)
        val delay = scheduleDelaysMs[index]
        nextRetryAtElapsedMs = nowElapsedMs + delay
        return delay
    }

    /**
     * Clears any non-transient retry block and resets backoff state.
     * Invoked on explicit phone enable/enroll, remote-auth resume, or
     * manual listener heal.
     */
    @Synchronized
    fun resetNonTransientBlock() {
        retryBlocked = false
        lastFailureError = null
        nextRetryAtElapsedMs = null
        consecutiveFailures = 0
    }

    /**
     * Arms an immediate retry after a transient failure when network
     * connectivity changes. No-op (returns false) when blocked on a
     * non-transient error or when no prior failure exists.
     */
    @Synchronized
    fun onNetworkChanged(nowElapsedMs: Long): Boolean {
        if (retryBlocked || lastFailureError == null) {
            return false
        }
        consecutiveFailures = 0
        nextRetryAtElapsedMs = nowElapsedMs
        return true
    }

    /**
     * Evaluates one watchdog tick from freshly-read runtime signals.
     *
     * Always recomputes [splitBrainDetected] so it clears automatically
     * once listeners recover or tsnet stops. Dead loopback listeners
     * trigger [Action.HEAL_LOOPBACK_LISTENERS] from RUNNING, IDLE, and
     * FAILED alike unless [listenersDegraded] is active.
     */
    @Synchronized
    fun evaluateWatchdog(
        nowElapsedMs: Long,
        tsnetEnabled: Boolean,
        tsnetEnrolled: Boolean,
        remoteAuthValid: Boolean,
        tsnetState: DikcizTsnetNode.RuntimeState,
        mcpListening: Boolean,
        wsListening: Boolean,
        listenersDegraded: Boolean = false,
    ): Action {
        splitBrainDetected =
            tsnetState == DikcizTsnetNode.RuntimeState.RUNNING && (!mcpListening || !wsListening)
        if (!mcpListening || !wsListening) {
            return if (listenersDegraded) Action.NONE else Action.HEAL_LOOPBACK_LISTENERS
        }
        val nextRetry = nextRetryAtElapsedMs
        val eligibleState =
            tsnetState == DikcizTsnetNode.RuntimeState.IDLE ||
                tsnetState == DikcizTsnetNode.RuntimeState.FAILED
        val due = nextRetry == null || nowElapsedMs >= nextRetry
        val shouldStartTsnet = !retryBlocked &&
            tsnetEnabled &&
            tsnetEnrolled &&
            remoteAuthValid &&
            eligibleState &&
            due
        return if (shouldStartTsnet) Action.START_TSNET else Action.NONE
    }

    @Synchronized
    fun snapshot(): Snapshot = Snapshot(
        consecutiveFailures = consecutiveFailures,
        nextRetryAtElapsedMs = nextRetryAtElapsedMs,
        lastFailureError = lastFailureError,
        retryBlocked = retryBlocked,
        splitBrainDetected = splitBrainDetected,
    )

    companion object {
        private const val BACKOFF_STEP_1_MS = 5_000L
        private const val BACKOFF_STEP_2_MS = 15_000L
        private const val BACKOFF_STEP_3_MS = 45_000L
        private const val BACKOFF_STEP_4_MS = 120_000L
        private const val BACKOFF_STEP_5_MS = 300_000L

        val DEFAULT_BACKOFF_MS = listOf(
            BACKOFF_STEP_1_MS,
            BACKOFF_STEP_2_MS,
            BACKOFF_STEP_3_MS,
            BACKOFF_STEP_4_MS,
            BACKOFF_STEP_5_MS,
        )

        val NON_TRANSIENT_ERRORS = setOf(
            "disabled",
            "remote_auth_required",
            "unsupported_abi",
            "not_compiled_in",
            "not_enrolled",
        )
    }
}
