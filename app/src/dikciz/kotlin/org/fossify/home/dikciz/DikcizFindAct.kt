package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * PA4 find-and-act step sequence. Side effects live behind
 * [FindActPorts]; this object owns the order and the honesty
 * rules: exact match only, in doubt nothing happens, act at most
 * once through the element itself, verified only when the
 * expectation was false before and true after.
 *
 * Refusals from authorization/confirmation propagate as the same
 * errors a single accessibilityAction call would raise (FA-1);
 * steps from phone-locked onward are normal results with a
 * status, not errors.
 */
internal sealed interface FindTreeRead {
    data class Complete(
        val app: String?,
        val window: String?,
        val nodes: List<SnapshotNode>,
        /** nodeIndex -> opaque handle for refresh/act. */
        val handles: Map<Int, String>,
    ) : FindTreeRead

    data class Unreadable(val reason: String) : FindTreeRead
}

internal data class FindExpectObservation(
    val holds: Boolean,
    val verifiable: Boolean,
    val observed: JSONObject,
)

internal data class FindExpectOutcome(
    /** verified | unverified | timeout, as verifiedAction. */
    val state: String,
    val observed: JSONObject,
    val checks: Int,
)

/** Audit facts only: names, never searched/found/entered text. */
internal data class FindActAuditEntry(
    val packageName: String,
    val actionType: String,
    val findFieldNames: List<String>,
    val status: String,
    val acted: Boolean,
    val durationMs: Long,
)

internal interface FindActPorts {
    /**
     * Step 2: command.findAct + inner-action + screen-read
     * permissions, app rules, phone-only switches, safe mode,
     * rate limit, postcondition read authority, and the
     * confirmation PRECHECK. Throws the same refusal a single
     * call would.
     */
    fun authorize(request: FindActRequest)

    fun phoneLocked(): Boolean

    /**
     * Step 4: true when a confirmation actually happened during
     * this call. Production confirmation is the policy PRECHECK
     * inside [authorize] (pending + refusal, caller retries the
     * whole call, so the match is always after approval); this
     * port exists so the sequence can be tested with an in-call
     * confirmation.
     */
    fun confirmIfNeeded(request: FindActRequest): Boolean

    /** Step 5: wait up to [timeoutMs] for the app to be front. */
    fun awaitForeground(packageName: String, timeoutMs: Int): Boolean

    /** Step 6: complete active-window tree or unreadable. */
    fun readTree(): FindTreeRead

    /** Step 12: refresh the node and compare element values. */
    fun refreshed(
        handle: String,
        expected: CompactElement,
        app: String?,
    ): Boolean

    fun evaluateOnce(expect: JSONObject): FindExpectObservation

    /**
     * Step 13: EXECUTE pipeline check for the inner action, then
     * act on the element itself at most once. The act entry
     * point revalidates package + element identity in the same
     * synchronized call as performAction (A1 TOCTOU). False = Android
     * rejected. A refusal before acting throws and means nothing
     * was acted.
     */
    fun act(
        handle: String,
        expected: CompactElement,
        request: FindActRequest,
        executionId: String,
    ): Boolean

    fun waitFor(expect: JSONObject, timeoutMs: Int): FindExpectOutcome

    fun audit(entry: FindActAuditEntry)
}

/**
 * Refusal sources a single accessibilityAction call can raise.
 * Find-act must surface each with the same code (FA-1); the
 * parity test enumerates this list exhaustively.
 */
internal enum class FindActRefusal(val code: String) {
    CAPABILITY("capability_denied"),
    READ_ONLY("read_only_violation"),
    SAFE_MODE("capability_denied"),
    POLICY_DENIED("policy_denied"),
    POLICY_CONFIRMATION("policy_requirement_unmet"),
    POLICY_RATE_LIMIT("policy_requirement_unmet"),
    PRIVILEGED_GATE("privileged_gate_disabled"),
    PHONE_ONLY("capability_denied"),
    TOKEN_RATE("remote_rate_limited"),
    POSTCONDITION_READ("capability_denied"),
    PHONE_LOCKED("phone_locked"),
}

internal object DikcizFindAct {
    const val FOREGROUND_WAIT_MS = 3_000
    const val ALREADY_TRUE_MESSAGE =
        "This was already true before acting, so it cannot show " +
            "that the action worked. Use a condition that is false now."

    private val lock = Any()

    /** Concurrent find-act calls serialize; never interleave. */
    fun execute(
        request: FindActRequest,
        ports: FindActPorts,
        executionId: String,
    ): JSONObject = synchronized(lock) {
        executeLocked(request, ports, executionId)
    }

    private fun executeLocked(
        request: FindActRequest,
        ports: FindActPorts,
        executionId: String,
    ): JSONObject {
        val started = System.nanoTime()
        var acted = false
        var status = "refused"
        try {
            ports.authorize(request)
            if (ports.phoneLocked()) {
                status = "phone_locked"
                return result(request, status, acted, started)
            }
            val confirmed = ports.confirmIfNeeded(request)
            if (confirmed &&
                !ports.awaitForeground(
                    request.packageName, FOREGROUND_WAIT_MS,
                )
            ) {
                status = "wrong_app"
                return result(request, status, acted, started)
            }
            val first = when (val read = ports.readTree()) {
                is FindTreeRead.Unreadable -> {
                    status = "screen_unreadable"
                    return result(
                        request, status, acted, started,
                        reason = read.reason,
                    )
                }
                is FindTreeRead.Complete -> read
            }
            if (first.app != request.packageName) {
                status = "wrong_app"
                return result(request, status, acted, started)
            }
            val all = DikcizCompactSnapshot.elements(first.nodes, first.app)
            if (request.expectFingerprint != null) {
                // B1: comparable with the compact snapshot the
                // caller took it from (same capped BFS source,
                // order-insensitive fingerprint).
                val print = DikcizCompactSnapshot.compactFingerprint(
                    first.app, first.window, first.nodes,
                )
                if (print != request.expectFingerprint) {
                    status = "changed"
                    return result(
                        request, status, acted, started,
                        compact = compactOf(first),
                    )
                }
            }
            val element = when (
                val match = DikcizFindMatcher.match(
                    all, request.find, first.app,
                )
            ) {
                is FindResult.None -> {
                    status = "not_found"
                    return result(
                        request, status, acted, started,
                        compact = compactOf(first),
                    )
                }
                is FindResult.Several -> {
                    status = "ambiguous"
                    return result(
                        request, status, acted, started,
                        matches = match.count,
                        candidates = match.candidates,
                    )
                }
                is FindResult.One -> match.element
            }
            if (CompactState.DISABLED in element.state) {
                status = "target_unusable"
                return result(
                    request, status, acted, started,
                    reason = "disabled",
                )
            }
            if (request.action.type.requiredCapability !in element.can) {
                status = "target_unusable"
                return result(
                    request, status, acted, started,
                    reason = "unsupported",
                )
            }
            val before = ports.evaluateOnce(request.expect)
            if (before.holds) {
                status = "already_true"
                return result(
                    request, status, acted, started,
                    message = ALREADY_TRUE_MESSAGE,
                    observed = before.observed,
                )
            }
            // Step 12: fresh read between last confirmation and
            // the action. Position/handle change alone is fine;
            // value change, extra match, lock or app change is not.
            val second = when (val read = ports.readTree()) {
                is FindTreeRead.Unreadable -> {
                    status = "changed"
                    return result(
                        request, status, acted, started,
                        reason = read.reason,
                    )
                }
                is FindTreeRead.Complete -> read
            }
            if (ports.phoneLocked()) {
                status = "changed"
                return result(
                    request, status, acted, started,
                    reason = "phone_locked",
                    compact = compactOf(second),
                )
            }
            if (second.app != request.packageName) {
                status = "changed"
                return result(
                    request, status, acted, started,
                    reason = "wrong_app",
                    compact = compactOf(second),
                )
            }
            val secondAll = DikcizCompactSnapshot.elements(
                second.nodes, second.app,
            )
            val secondElement = when (
                val match = DikcizFindMatcher.match(
                    secondAll, request.find, second.app,
                )
            ) {
                is FindResult.One -> match.element
                else -> {
                    status = "changed"
                    return result(
                        request, status, acted, started,
                        compact = compactOf(second),
                    )
                }
            }
            if (!sameValues(element, secondElement)) {
                status = "changed"
                return result(
                    request, status, acted, started,
                    compact = compactOf(second),
                )
            }
            val handle = second.handles[secondElement.nodeIndex]
            if (handle == null ||
                !ports.refreshed(handle, secondElement, second.app)
            ) {
                status = "changed"
                return result(
                    request, status, acted, started,
                    compact = compactOf(second),
                )
            }
            acted = true
            val accepted = try {
                ports.act(handle, secondElement, request, executionId)
            } catch (refusal: DikcizAutomationRequestException) {
                // Refusal before acting: nothing was acted.
                acted = false
                throw refusal
            }
            if (!accepted) {
                status = "action_failed"
                return result(request, status, acted, started)
            }
            val outcome = ports.waitFor(request.expect, request.timeoutMs)
            status = outcome.state
            return result(
                request, status, acted, started,
                observed = outcome.observed,
                checks = outcome.checks,
            )
        } finally {
            ports.audit(
                FindActAuditEntry(
                    packageName = request.packageName,
                    actionType = request.action.type.wire,
                    findFieldNames = request.find.fieldNames,
                    status = status,
                    acted = acted,
                    durationMs = (System.nanoTime() - started) / 1_000_000,
                ),
            )
        }
    }

    /**
     * Identity of a single-node rebuild against the matched
     * element (refresh step 12 / act step 13). A descendant-derived
     * label cannot be rebuilt from one node, so when the node
     * carries no text of its own the label is not compared and
     * every other value must still match exactly. When the node
     * does carry its own text, the rebuilt label is that text
     * (null for a field, whose content is never a label) and it
     * must equal the matched label -- a same-role element with
     * different own text at the handle is a different element.
     * Only the presence of own text is passed in, never the text.
     */
    fun sameRebuiltValues(
        expected: CompactElement,
        rebuilt: CompactElement,
        nodeHasOwnText: Boolean,
    ): Boolean = sameValues(
        expected,
        rebuilt.copy(
            label = if (nodeHasOwnText) {
                rebuilt.label
            } else {
                expected.label
            },
        ),
    )

    /** Element values excluding position and focused state. */
    fun sameValues(a: CompactElement, b: CompactElement): Boolean =
        a.role == b.role &&
            a.semanticId == b.semanticId &&
            a.viewId == b.viewId &&
            a.label == b.label &&
            a.contentDescription == b.contentDescription &&
            a.hint == b.hint &&
            a.can == b.can &&
            a.state.filter { it != CompactState.FOCUSED }.toSet() ==
            b.state.filter { it != CompactState.FOCUSED }.toSet() &&
            a.hasText == b.hasText

    private fun compactOf(read: FindTreeRead.Complete): JSONObject {
        val (source, complete) =
            DikcizCompactSnapshot.compactSource(read.nodes)
        return DikcizCompactSnapshot.render(
            read.app, read.window, source, sourceComplete = complete,
        )
    }

    private fun result(
        request: FindActRequest,
        status: String,
        acted: Boolean,
        startedNanos: Long,
        reason: String? = null,
        message: String? = null,
        matches: Int? = null,
        candidates: List<CompactElement>? = null,
        compact: JSONObject? = null,
        observed: JSONObject? = null,
        checks: Int? = null,
    ): JSONObject {
        val out = JSONObject()
            .put("status", status)
            .put("acted", acted)
            .put("packageName", request.packageName)
            .put("action", request.action.type.wire)
            .put(
                "findFields",
                JSONArray(request.find.fieldNames),
            )
            .put(
                "elapsedMilliseconds",
                (System.nanoTime() - startedNanos) / 1_000_000,
            )
        reason?.let { out.put("reason", it) }
        message?.let { out.put("message", it) }
        matches?.let { out.put("matches", it) }
        candidates?.let { list ->
            out.put(
                "candidates",
                JSONArray().apply {
                    list.forEach { element ->
                        put(
                            DikcizCompactSnapshot.elementJson(
                                element, includeId = false,
                            ),
                        )
                    }
                },
            )
        }
        compact?.let { out.put("compact", it) }
        observed?.let { out.put("observed", it) }
        checks?.let { out.put("checks", it) }
        return out
    }
}
