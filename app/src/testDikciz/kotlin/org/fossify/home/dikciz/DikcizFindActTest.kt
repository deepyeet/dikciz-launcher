package org.fossify.home.dikciz

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * PA4 step sequence over fake ports: every status row, acted
 * flag, act call count and audit count. Changing-screen fakes
 * mutate between reads (steps 4-12).
 */
class DikcizFindActTest {
    private fun node(
        index: Int,
        text: String? = null,
        contentDescription: String? = null,
        viewId: String? = null,
        className: String? = null,
        clickable: Boolean = true,
        editable: Boolean = false,
        enabled: Boolean = true,
        focused: Boolean = false,
    ) = SnapshotNode(
        index = index, parent = null, semanticId = null,
        viewId = viewId, className = className, text = text,
        contentDescription = contentDescription, hint = null,
        showingHint = false, clickable = clickable,
        longClickable = false, editable = editable,
        scrollable = false, checkable = false, enabled = enabled,
        checked = false, selected = false, focused = focused,
        sensitive = false, visible = true,
    )

    private fun sendTree(): List<SnapshotNode> = listOf(
        node(
            0, contentDescription = "Send",
            viewId = "$APP:id/send",
            className = "android.widget.ImageButton",
        ),
        node(
            1, className = "android.widget.EditText",
            viewId = "$APP:id/entry", editable = true,
        ),
    )

    private fun request(
        action: FindAction = FindAction(FindActionType.TAP, null),
        expectFingerprint: String? = null,
    ) = FindActRequest(
        packageName = APP,
        find = FindQuery(
            viewId = null, text = null, textHash = null,
            contentDescription = "Send", role = CompactRole.BUTTON,
        ),
        action = action,
        expect = JSONObject()
            .put("kind", "foregroundPackage")
            .put("packageName", "com.example.other"),
        expectFingerprint = expectFingerprint,
        timeoutMs = 3_000,
    )

    private class FakePorts(
        var trees: MutableList<FindTreeRead> = mutableListOf(),
        var locked: Boolean = false,
        var lockAfterFirstRead: Boolean = false,
        var confirm: Boolean = false,
        var foregroundReturns: Boolean = true,
        var expectHoldsBefore: Boolean = false,
        var actResult: Boolean = true,
        var waitState: String = "verified",
        var refreshOk: Boolean = true,
        var authorizeError: DikcizAutomationRequestException? = null,
        var confirmError: DikcizAutomationRequestException? = null,
        var actError: DikcizAutomationRequestException? = null,
    ) : FindActPorts {
        var actCalls = 0
        var auditEntries = mutableListOf<FindActAuditEntry>()
        var reads = 0
        var lastHandle: String? = null
        var lastExpected: CompactElement? = null

        override fun authorize(request: FindActRequest) {
            authorizeError?.let { throw it }
        }

        override fun phoneLocked(): Boolean =
            locked || (lockAfterFirstRead && reads > 0)

        override fun confirmIfNeeded(request: FindActRequest): Boolean {
            confirmError?.let { throw it }
            return confirm
        }

        override fun awaitForeground(
            packageName: String,
            timeoutMs: Int,
        ): Boolean = foregroundReturns

        override fun readTree(): FindTreeRead {
            reads++
            return if (trees.size > 1) trees.removeAt(0) else trees.first()
        }

        override fun refreshed(
            handle: String,
            expected: CompactElement,
            app: String?,
        ): Boolean = refreshOk

        override fun evaluateOnce(
            expect: JSONObject,
        ): FindExpectObservation = FindExpectObservation(
            holds = expectHoldsBefore,
            verifiable = true,
            observed = JSONObject().put("package", APP),
        )

        override fun act(
            handle: String,
            expected: CompactElement,
            request: FindActRequest,
            executionId: String,
        ): Boolean {
            actCalls++
            lastHandle = handle
            lastExpected = expected
            actError?.let { throw it }
            return actResult
        }

        override fun waitFor(
            expect: JSONObject,
            timeoutMs: Int,
        ): FindExpectOutcome = FindExpectOutcome(
            waitState, JSONObject().put("package", "com.example.other"), 2,
        )

        override fun audit(entry: FindActAuditEntry) {
            auditEntries += entry
        }
    }

    private fun complete(
        nodes: List<SnapshotNode>,
        app: String? = APP,
    ): FindTreeRead.Complete = FindTreeRead.Complete(
        app = app,
        window = "Chats",
        nodes = nodes,
        handles = nodes.associate { it.index to "node.${it.index}" },
    )

    private fun run(
        ports: FakePorts,
        request: FindActRequest = request(),
    ): JSONObject = DikcizFindAct.execute(request, ports, "exec:test")

    @Test
    fun verifiedHappyPathActsOnce() {
        val ports = FakePorts(trees = mutableListOf(complete(sendTree())))
        val result = run(ports)
        assertEquals("verified", result.getString("status"))
        assertTrue(result.getBoolean("acted"))
        assertEquals(1, ports.actCalls)
        // A1: act receives the matched element for act-time
        // package+identity revalidation in the service call.
        assertEquals("Send", ports.lastExpected?.contentDescription)
        assertEquals(1, ports.auditEntries.size)
        assertTrue(ports.auditEntries.single().acted)
        assertEquals(
            listOf("contentDescription", "role"),
            ports.auditEntries.single().findFieldNames,
        )
    }

    @Test
    fun notFoundAmbiguousLockedWrongAppUnreadable() {
        val notFound = FakePorts(
            trees = mutableListOf(
                complete(listOf(node(0, text = "Other"))),
            ),
        )
        val notFoundResult = run(notFound)
        assertEquals("not_found", notFoundResult.getString("status"))
        assertFalse(notFoundResult.getBoolean("acted"))
        assertTrue(notFoundResult.has("compact"))
        assertEquals(0, notFound.actCalls)

        val ambiguous = FakePorts(
            trees = mutableListOf(
                complete(
                    listOf(
                        node(0, contentDescription = "Send", className = "android.widget.Button"),
                        node(1, contentDescription = "Send", className = "android.widget.Button"),
                    ),
                ),
            ),
        )
        val ambiguousResult = run(ambiguous)
        assertEquals("ambiguous", ambiguousResult.getString("status"))
        assertEquals(2, ambiguousResult.getInt("matches"))
        assertEquals(
            2,
            ambiguousResult.getJSONArray("candidates").length(),
        )
        assertFalse(
            ambiguousResult.getJSONArray("candidates")
                .getJSONObject(0).has("id"),
        )
        assertEquals(0, ambiguous.actCalls)

        val locked = FakePorts(
            trees = mutableListOf(complete(sendTree())),
            locked = true,
        )
        assertEquals("phone_locked", run(locked).getString("status"))
        assertEquals(0, locked.actCalls)
        assertEquals(0, locked.reads)

        val wrongApp = FakePorts(
            trees = mutableListOf(
                complete(sendTree(), app = "com.example.other"),
            ),
        )
        assertEquals("wrong_app", run(wrongApp).getString("status"))
        assertEquals(0, wrongApp.actCalls)

        val unreadable = FakePorts(
            trees = mutableListOf(
                FindTreeRead.Unreadable("too_many_nodes"),
            ),
        )
        val unreadableResult = run(unreadable)
        assertEquals(
            "screen_unreadable",
            unreadableResult.getString("status"),
        )
        assertEquals("too_many_nodes", unreadableResult.getString("reason"))
    }

    @Test
    fun fingerprintMismatchIsChanged() {
        val ports = FakePorts(trees = mutableListOf(complete(sendTree())))
        val result = run(ports, request(expectFingerprint = "0".repeat(32)))
        assertEquals("changed", result.getString("status"))
        assertTrue(result.has("compact"))
        assertEquals(0, ports.actCalls)
    }

    @Test
    fun disabledAndUnsupportedAreTargetUnusable() {
        val disabled = FakePorts(
            trees = mutableListOf(
                complete(
                    listOf(
                        node(
                            0, contentDescription = "Send",
                            className = "android.widget.Button",
                            enabled = false,
                        ),
                    ),
                ),
            ),
        )
        val disabledResult = run(disabled)
        assertEquals("target_unusable", disabledResult.getString("status"))
        assertEquals("disabled", disabledResult.getString("reason"))

        val unsupported = FakePorts(
            trees = mutableListOf(complete(sendTree())),
        )
        val unsupportedResult = run(
            unsupported,
            request(FindAction(FindActionType.LONG_PRESS, null)),
        )
        assertEquals(
            "target_unusable",
            unsupportedResult.getString("status"),
        )
        assertEquals("unsupported", unsupportedResult.getString("reason"))
        assertEquals(0, unsupported.actCalls)
    }

    @Test
    fun alreadyTrueActsNot() {
        val ports = FakePorts(
            trees = mutableListOf(complete(sendTree())),
            expectHoldsBefore = true,
        )
        val result = run(ports)
        assertEquals("already_true", result.getString("status"))
        assertEquals(
            DikcizFindAct.ALREADY_TRUE_MESSAGE,
            result.getString("message"),
        )
        assertEquals(0, ports.actCalls)
    }

    @Test
    fun changingScreenBetweenReadsStops() {
        // Extra match appears.
        val extra = FakePorts(
            trees = mutableListOf(
                complete(sendTree()),
                complete(
                    sendTree() + node(
                        2, contentDescription = "Send",
                        className = "android.widget.Button",
                    ),
                ),
            ),
        )
        assertEquals("changed", run(extra).getString("status"))
        assertEquals(0, extra.actCalls)

        // Element gone.
        val gone = FakePorts(
            trees = mutableListOf(
                complete(sendTree()),
                complete(listOf(node(0, text = "Other"))),
            ),
        )
        assertEquals("changed", run(gone).getString("status"))
        assertEquals(0, gone.actCalls)

        // Other app.
        val otherApp = FakePorts(
            trees = mutableListOf(
                complete(sendTree()),
                complete(sendTree(), app = "com.example.other"),
            ),
        )
        assertEquals("changed", run(otherApp).getString("status"))

        // Locked between reads.
        val locked = FakePorts(
            trees = mutableListOf(complete(sendTree())),
            lockAfterFirstRead = true,
        )
        val lockedResult = run(locked)
        assertEquals("changed", lockedResult.getString("status"))
        assertEquals("phone_locked", lockedResult.getString("reason"))
        assertEquals(0, locked.actCalls)

        // Refresh comparison fails.
        val stale = FakePorts(
            trees = mutableListOf(complete(sendTree())),
            refreshOk = false,
        )
        assertEquals("changed", run(stale).getString("status"))
        assertEquals(0, stale.actCalls)
    }

    @Test
    fun positionChangeAloneDoesNotStop() {
        val moved = listOf(
            node(
                7, contentDescription = "Send",
                viewId = "$APP:id/send",
                className = "android.widget.ImageButton",
                focused = true,
            ),
        )
        val ports = FakePorts(
            trees = mutableListOf(complete(sendTree()), complete(moved)),
        )
        val result = run(ports)
        assertEquals("verified", result.getString("status"))
        assertEquals("node.7", ports.lastHandle)
    }

    @Test
    fun confirmationThenScreenChangeActsNot() {
        val ports = FakePorts(
            trees = mutableListOf(
                complete(listOf(node(0, text = "Other"))),
            ),
            confirm = true,
            foregroundReturns = true,
        )
        assertEquals("not_found", run(ports).getString("status"))
        assertEquals(0, ports.actCalls)

        val neverReturns = FakePorts(
            trees = mutableListOf(complete(sendTree())),
            confirm = true,
            foregroundReturns = false,
        )
        assertEquals("wrong_app", run(neverReturns).getString("status"))
        assertEquals(0, neverReturns.reads)
    }

    @Test
    fun confirmationRefusedPropagatesWithAudit() {
        val ports = FakePorts(
            trees = mutableListOf(complete(sendTree())),
            confirmError = DikcizAutomationRequestException(
                "policy_requirement_unmet", "confirmation required",
            ),
        )
        try {
            run(ports)
            fail("expected refusal")
        // detekt: expected refusal is the assertion
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("policy_requirement_unmet", expected.code)
        }
        assertEquals(0, ports.actCalls)
        assertEquals(1, ports.auditEntries.size)
        assertFalse(ports.auditEntries.single().acted)
    }

    @Test
    fun actionFailedAndWaitStatesKeepActedTrue() {
        val failed = FakePorts(
            trees = mutableListOf(complete(sendTree())),
            actResult = false,
        )
        val failedResult = run(failed)
        assertEquals("action_failed", failedResult.getString("status"))
        assertTrue(failedResult.getBoolean("acted"))
        assertEquals(1, failed.actCalls)

        for (state in listOf("unverified", "timeout")) {
            val ports = FakePorts(
                trees = mutableListOf(complete(sendTree())),
                waitState = state,
            )
            val result = run(ports)
            assertEquals(state, result.getString("status"))
            assertTrue(result.getBoolean("acted"))
        }
    }

    @Test
    fun actRefusalMeansNotActed() {
        val ports = FakePorts(
            trees = mutableListOf(complete(sendTree())),
            actError = DikcizAutomationRequestException(
                "policy_requirement_unmet", "rate limited",
            ),
        )
        try {
            run(ports)
            fail("expected refusal")
        // detekt: expected refusal is the assertion
        } catch (expected: DikcizAutomationRequestException) {
            assertEquals("policy_requirement_unmet", expected.code)
        }
        assertFalse(ports.auditEntries.single().acted)
    }

    @Test
    fun auditNeverCarriesSearchedOrEnteredText() {
        val marker = "ENTERED-MARKER"
        val ports = FakePorts(trees = mutableListOf(complete(sendTree())))
        run(
            ports,
            request(FindAction(FindActionType.SET_TEXT, marker)),
        )
        val entry = ports.auditEntries.single()
        assertFalse(entry.toString().contains(marker))
        assertFalse(entry.toString().contains("Send"))
    }

    @Test
    fun concurrentCallsSerialize() {
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)
        val ports = object : FindActPorts by FakePorts(
            trees = mutableListOf(complete(sendTree())),
        ) {
            override fun readTree(): FindTreeRead {
                val now = inFlight.incrementAndGet()
                maxInFlight.updateAndGet { maxOf(it, now) }
                Thread.sleep(30)
                inFlight.decrementAndGet()
                return complete(sendTree())
            }
        }
        val pool = Executors.newFixedThreadPool(4)
        val done = CountDownLatch(4)
        repeat(4) {
            pool.execute {
                DikcizFindAct.execute(request(), ports, "exec:$it")
                done.countDown()
            }
        }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        pool.shutdownNow()
        assertEquals(1, maxInFlight.get())
    }

    /**
     * R1 pin: the refresh/act rebuilt-element identity must
     * compare the label when the node carries its own text. The
     * pre-fix helper substituted the same label on both sides,
     * so a same-role button with different own text at the
     * handle ("Send" matched, "Delete" now there) passed.
     */
    @Test
    fun rebuiltIdentityComparesOwnTextLabel() {
        fun element(
            label: String?,
            role: CompactRole = CompactRole.BUTTON,
            viewId: String? = null,
            contentDescription: String? = null,
            hint: String? = null,
            hasText: Boolean? = null,
        ) = CompactElement(
            nodeIndex = 0,
            role = role,
            semanticId = null,
            viewId = viewId,
            label = label,
            contentDescription = contentDescription,
            hint = hint,
            can = setOf(CompactAction.TAP),
            state = emptySet(),
            hasText = hasText,
        )
        val send = element(label = "Send")
        // Own text present: changed label is a different element.
        assertFalse(
            DikcizFindAct.sameRebuiltValues(
                send, element(label = "Delete"), true,
            ),
        )
        assertTrue(
            DikcizFindAct.sameRebuiltValues(
                send, element(label = "Send"), true,
            ),
        )
        // Own text appeared where the match had only a
        // description (label null): also a different element.
        assertFalse(
            DikcizFindAct.sameRebuiltValues(
                element(label = null, contentDescription = "Send"),
                element(label = "Delete", contentDescription = "Send"),
                true,
            ),
        )
        // No own text: label may be descendant-derived and a
        // single-node rebuild cannot see it, so it is not
        // compared -- but every other value still is.
        assertTrue(
            DikcizFindAct.sameRebuiltValues(
                send, element(label = null), false,
            ),
        )
        assertFalse(
            DikcizFindAct.sameRebuiltValues(
                element(label = "Send", viewId = "send"),
                element(label = null, viewId = "delete"),
                false,
            ),
        )
        // Field: labels are null on both sides even though the
        // node carries content; identity rests on the other
        // values, hasText included.
        val field = element(
            label = null,
            role = CompactRole.FIELD,
            viewId = "entry",
            hint = "Message",
            hasText = true,
        )
        assertTrue(
            DikcizFindAct.sameRebuiltValues(field, field, true),
        )
        assertFalse(
            DikcizFindAct.sameRebuiltValues(
                field, field.copy(hasText = false), true,
            ),
        )
    }

    @Test
    fun actFindNodeArmsAutomationSuppression() {
        // IF-22: find-and-act arms the same origin
        // suppression as the existing accessibility tap,
        // before performAction (source pin; the service
        // itself needs Android to run).
        val source = listOf(
            File(
                "app/src/dikciz/kotlin/org/fossify/home/" +
                    "dikciz/DikcizAccessibility" +
                    "AutomationService.kt",
            ),
            File(
                "src/dikciz/kotlin/org/fossify/home/" +
                    "dikciz/DikcizAccessibility" +
                    "AutomationService.kt",
            ),
        ).first { it.isFile }.readText()
        val act = source
            .substringAfter("fun actFindNode(")
            .substringBefore("fun screenshot(")
        assertTrue(act.contains("armClick("))
        assertTrue(act.contains("armTypedQuery()"))
        assertTrue(
            act.indexOf("armClick(") <
                act.indexOf("node.performAction("),
        )
    }

    private companion object {
        const val APP = "com.example.messenger"
    }
}
