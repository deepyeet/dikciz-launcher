package org.fossify.home.dikciz

import android.app.KeyguardManager
import android.content.Context
import android.os.SystemClock
import org.json.JSONObject

/**
 * PA4 production ports. Authorization reuses the single-call
 * pipeline exactly: the synthetic inner accessibilityAction
 * request (byte-identical at PRECHECK and EXECUTE, so a policy
 * confirmation approval binds across the caller's retry) plus
 * the accessibilitySnapshot read check, the privileged second
 * gate and postcondition read authority. command.findAct itself
 * is checked by the outer dispatch (tool) or the sequence
 * pre-check + step dispatch.
 *
 * Audit mapping (FA-6): the outer findAct dispatch trace row is
 * the find-act entry; acting adds a child accessibilityAction
 * trace row under the same execution identity. Not acting leaves
 * only the outer row. The orchestrator audit port is therefore
 * a no-op here -- the trace rows are the audit entries, with
 * app/action/search-field names and never searched, found or
 * entered text (projection-enforced).
 */
internal class DikcizFindActRuntime(
    private val actor: DikcizActor,
    private val access: DikcizRemoteAccess?,
    private val executionId: String,
    private val hostContext: () -> Context?,
    private val observe: (
        expect: JSONObject,
        revisionAtStart: String?,
    ) -> DikcizVerifiedAction.Observation,
    private val revisionAtStart: () -> String?,
) : FindActPorts {
    private var revision: String? = null
    private var revisionCaptured = false

    fun execute(request: FindActRequest): JSONObject =
        DikcizFindAct.execute(request, this, executionId)

    override fun authorize(request: FindActRequest) {
        access?.requireCurrent()
        DikcizPrivileged.requireAccessibility(actor)
        DikcizActorPipeline.requireCommand(
            actor,
            DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_SNAPSHOT,
            JSONObject(),
            recordAudit = false,
            policyMode = DikcizPolicy.Mode.PRECHECK,
            executionId = executionId,
        )
        DikcizActorPipeline.requireCommand(
            actor,
            DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_ACTION,
            DikcizFindActRequest.syntheticInnerRequest(request),
            recordAudit = false,
            policyMode = DikcizPolicy.Mode.PRECHECK,
            executionId = executionId,
        )
        DikcizVerifiedAction.postconditionDenial(actor, request.expect)
            ?.let { denial ->
                throw DikcizAutomationRequestException(
                    DikcizActorPipeline.ERROR_DENIED, denial,
                )
            }
    }

    override fun phoneLocked(): Boolean {
        val context = hostContext() ?: return true
        val keyguard = context
            .getSystemService(KeyguardManager::class.java)
            ?: return true
        return keyguard.isDeviceLocked || keyguard.isKeyguardLocked
    }

    override fun confirmIfNeeded(request: FindActRequest): Boolean =
        // Confirmation is the policy PRECHECK in authorize():
        // pending creation + refusal, caller retries the whole
        // call after approval, match always after confirmation.
        false

    override fun awaitForeground(
        packageName: String,
        timeoutMs: Int,
    ): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (true) {
            if (DikcizAccessibilityAutomation.foregroundPackage() ==
                packageName
            ) {
                return true
            }
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0) return false
            try {
                Thread.sleep(minOf(100L, remaining))
            } catch (exception: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
    }

    override fun readTree(): FindTreeRead {
        access?.requireCurrent()
        return DikcizActorContext.withActor(actor) {
            DikcizAccessibilityAutomation.findTree(actor)
        }
    }

    override fun refreshed(
        handle: String,
        expected: CompactElement,
        app: String?,
    ): Boolean = DikcizActorContext.withActor(actor) {
        DikcizAccessibilityAutomation.refreshFindNode(
            handle, expected, app, actor,
        )
    }

    override fun evaluateOnce(expect: JSONObject): FindExpectObservation {
        if (!revisionCaptured) {
            revision = revisionAtStart()
            revisionCaptured = true
        }
        val observation = observe(expect, revision)
        return FindExpectObservation(
            observation.holds,
            observation.verifiable,
            observation.observed,
        )
    }

    override fun act(
        handle: String,
        expected: CompactElement,
        request: FindActRequest,
        executionId: String,
    ): Boolean {
        val synthetic = DikcizFindActRequest.syntheticInnerRequest(request)
        val traceRequest = JSONObject(synthetic.toString())
            .put("type", DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_ACTION)
            .put("requestId", executionId)
        return DikcizOperations.trace(
            traceRequest,
            access,
            remote = access != null,
            executionId = executionId,
        ) {
            // EXECUTE claim: rate limit + confirmation approval,
            // recognised as this dispatch's own claim on re-check.
            DikcizActorPipeline.requireCommand(
                actor,
                DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_ACTION,
                synthetic,
                executionId = executionId,
            )
            // Inner action counts against the token rate limit
            // exactly like a single call (FA-8).
            access?.let(DikcizOperations::consume)
            access?.requireCurrent()
            DikcizActorContext.withActor(actor) {
                DikcizAccessibilityAutomation.actFindNode(
                    handle,
                    request.packageName,
                    expected,
                    request.action.type,
                    request.action.text,
                    actor,
                )
            }
        }
    }

    override fun waitFor(
        expect: JSONObject,
        timeoutMs: Int,
    ): FindExpectOutcome {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var checks = 0
        var last: DikcizVerifiedAction.Observation? = null
        while (true) {
            access?.requireCurrent()
            checks++
            last = observe(expect, revision)
            if (last.holds) {
                return FindExpectOutcome(
                    if (last.verifiable) "verified" else "unverified",
                    last.observed,
                    checks,
                )
            }
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0) break
            try {
                Thread.sleep(minOf(100L, remaining))
            } catch (exception: InterruptedException) {
                Thread.currentThread().interrupt()
                throw DikcizAutomationRequestException(
                    "timeout",
                    "Find-act expectation polling was interrupted",
                    cause = exception,
                )
            }
        }
        val observation = last
            ?: DikcizVerifiedAction.Observation(false, false, JSONObject())
        return FindExpectOutcome(
            if (observation.verifiable) "timeout" else "unverified",
            observation.observed,
            checks,
        )
    }

    override fun audit(entry: FindActAuditEntry) {
        // Trace rows are the audit entries; see class doc.
    }
}
