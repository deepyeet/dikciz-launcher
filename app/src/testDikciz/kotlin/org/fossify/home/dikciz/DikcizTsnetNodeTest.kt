package org.fossify.home.dikciz

import java.util.concurrent.atomic.AtomicInteger
import org.fossify.home.dikciz.DikcizTsnetNode.RuntimeState
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DikcizTsnetNodeTest {
    @Before
    fun setUp() {
        DikcizTsnetNode.resetForTest()
    }

    @After
    fun tearDown() {
        DikcizTsnetNode.resetForTest()
    }
    @Test
    fun defaultsAreDisabledWithTaggedIdentity() {
        val config = DikcizTsnetNode.Config()
        assertFalse(config.enabled)
        assertEquals("frecency", config.hostname)
        assertEquals("tag:frecency", config.tags)
    }

    @Test
    fun hostnameMustBeADnsLabel() {
        assertTrue(DikcizTsnetNode.isValidHostname("frecency"))
        assertTrue(DikcizTsnetNode.isValidHostname("frecency-2"))
        assertFalse(DikcizTsnetNode.isValidHostname(""))
        assertFalse(DikcizTsnetNode.isValidHostname("-frecency"))
        assertFalse(DikcizTsnetNode.isValidHostname("frecency-"))
        assertFalse(DikcizTsnetNode.isValidHostname("Frecency"))
        assertFalse(DikcizTsnetNode.isValidHostname("frecency.example"))
        assertFalse(DikcizTsnetNode.isValidHostname("a".repeat(64)))
    }

    @Test
    fun tagsMustBeAclTags() {
        assertTrue(DikcizTsnetNode.isValidTags("tag:frecency"))
        assertTrue(DikcizTsnetNode.isValidTags("tag:frecency, tag:phone"))
        assertFalse(DikcizTsnetNode.isValidTags(""))
        assertFalse(DikcizTsnetNode.isValidTags("frecency"))
        assertFalse(DikcizTsnetNode.isValidTags("tag:"))
        assertFalse(DikcizTsnetNode.isValidTags("tag:Frecency"))
        assertFalse(DikcizTsnetNode.isValidTags("tag:frecency,"))
    }

    @Test
    fun configParseIsStrictAndFailsClosed() {
        val valid = DikcizTsnetNode.parseConfig(
            JSONObject("""{"enabled":true,"hostname":"frecency-2","tags":"tag:frecency"}"""),
        )
        assertTrue(valid.enabled)
        assertEquals("frecency-2", valid.hostname)

        // Missing fields default, still disabled.
        assertFalse(DikcizTsnetNode.parseConfig(JSONObject("{}")).enabled)

        // No coercion, no unknown keys, no per-field fallback while
        // enabled: any malformed record is disabled with defaults.
        for (raw in listOf(
            """{"enabled":"true"}""",
            """{"enabled":true,"authKey":"tskey-auth-x"}""",
            """{"enabled":true,"hostname":"Frecency"}""",
            """{"enabled":true,"hostname":42}""",
            """{"enabled":true,"tags":"frecency"}""",
            """{"enabled":true,"tags":""}""",
        )) {
            val parsed = DikcizTsnetNode.parseConfig(JSONObject(raw))
            assertFalse(raw, parsed.enabled)
            assertEquals(raw, "frecency", parsed.hostname)
            assertEquals(raw, "tag:frecency", parsed.tags)
        }
    }

    @Test
    fun stopAsyncWithStaleOwnerTokenDoesNotStopActiveOwner() {
        val oldOwner = Any()
        val newOwner = Any()
        val bridgeStops = AtomicInteger(0)
        DikcizTsnetNode.stopBridgeHookForTest = { bridgeStops.incrementAndGet() }
        DikcizTsnetNode.setStateForTest(
            state = RuntimeState.RUNNING,
            ownerToken = newOwner,
            bridgeLoaded = true,
        )

        // Dying old Activity calls stopAsync(oldOwner) after recreation.
        DikcizTsnetNode.stopAsync(ownerToken = oldOwner)
        DikcizTsnetNode.drainExecutorForTest()

        assertEquals(RuntimeState.RUNNING, DikcizTsnetNode.runtimeStateSnapshot())
        assertSame(newOwner, DikcizTsnetNode.ownerTokenSnapshot())
        assertEquals(0, bridgeStops.get())

        // Matching owner token DOES stop the node and queues Go stop().
        DikcizTsnetNode.stopAsync(ownerToken = newOwner)
        DikcizTsnetNode.drainExecutorForTest()

        assertEquals(RuntimeState.IDLE, DikcizTsnetNode.runtimeStateSnapshot())
        assertNull(DikcizTsnetNode.ownerTokenSnapshot())
        assertEquals(1, bridgeStops.get())
    }

    @Test
    fun stopAsyncWithNullOwnerStopsUnconditionally() {
        val activeOwner = Any()
        val bridgeStops = AtomicInteger(0)
        DikcizTsnetNode.stopBridgeHookForTest = { bridgeStops.incrementAndGet() }
        DikcizTsnetNode.setStateForTest(
            state = RuntimeState.STARTING,
            ownerToken = activeOwner,
            bridgeLoaded = true,
        )

        DikcizTsnetNode.stopAsync(ownerToken = null)
        DikcizTsnetNode.drainExecutorForTest()

        assertEquals(RuntimeState.IDLE, DikcizTsnetNode.runtimeStateSnapshot())
        assertNull(DikcizTsnetNode.ownerTokenSnapshot())
        assertEquals(1, bridgeStops.get())
    }

    @Test
    fun disabledAndPreDispatchRejectionsKeepBridgeUnloaded() {
        val bridgeStops = AtomicInteger(0)
        DikcizTsnetNode.stopBridgeHookForTest = { bridgeStops.incrementAndGet() }

        var callbackError: String? = "unset"
        val disabled = DikcizTsnetNode.evaluatePreDispatchForTest(
            config = DikcizTsnetNode.Config(enabled = false),
            remoteAuthValid = true,
            supportedAbi = true,
            compiledIn = true,
            enrolled = true,
        ) { callbackError = it }
        assertEquals("disabled", disabled)
        assertEquals("disabled", callbackError)
        assertEquals(RuntimeState.IDLE, DikcizTsnetNode.runtimeStateSnapshot())
        assertFalse(DikcizTsnetNode.bridgeLoadedSnapshot())

        // Calling stopAsync while bridgeLoaded is false must never touch the bridge.
        DikcizTsnetNode.stopAsync()
        DikcizTsnetNode.drainExecutorForTest()
        assertEquals(0, bridgeStops.get())

        val authMissing = DikcizTsnetNode.evaluatePreDispatchForTest(
            config = DikcizTsnetNode.Config(enabled = true),
            remoteAuthValid = false,
            supportedAbi = true,
            compiledIn = true,
            enrolled = true,
        ) { callbackError = it }
        assertEquals("remote_auth_required", authMissing)
        assertEquals("remote_auth_required", callbackError)
        assertEquals(RuntimeState.FAILED, DikcizTsnetNode.runtimeStateSnapshot())
        assertFalse(DikcizTsnetNode.bridgeLoadedSnapshot())
        assertEquals("remote_auth_required", DikcizTsnetNode.lastStartError().first)
    }

    @Test
    fun preDispatchRejectionDoesNotClobberStartingOrRunningNode() {
        val owner = Any()
        for (activeState in listOf(RuntimeState.STARTING, RuntimeState.RUNNING)) {
            DikcizTsnetNode.setStateForTest(
                state = activeState,
                ownerToken = owner,
                bridgeLoaded = true,
            )
            var callbackError: String? = "unset"
            val rejected = DikcizTsnetNode.evaluatePreDispatchForTest(
                config = DikcizTsnetNode.Config(enabled = false),
                remoteAuthValid = true,
                supportedAbi = true,
                compiledIn = true,
                enrolled = true,
            ) { callbackError = it }
            // Caller still gets the rejection, but the live node's
            // state/owner survive so the supervisor sees the truth.
            assertEquals("disabled", rejected)
            assertEquals("disabled", callbackError)
            assertEquals(activeState, DikcizTsnetNode.runtimeStateSnapshot())
            assertSame(owner, DikcizTsnetNode.ownerTokenSnapshot())
        }
    }

    @Test
    fun logsJsonFallsBackWithoutBridgeAndClampsLines() {
        // Bridge never loaded: empty-ring stub, bridge untouched.
        var invoked = false
        val stub = JSONObject(
            DikcizTsnetNode.logsJson(
                maxLines = 50,
                bridgeReady = false,
                invokeBridge = { invoked = true; "{}" },
            ),
        )
        assertFalse(invoked)
        assertEquals(0, stub.getJSONArray("lines").length())
        assertFalse(stub.getBoolean("truncated"))
        assertEquals(0, stub.getInt("totalBytes"))
        // N-3: the stub must not masquerade as an empty ring.
        assertFalse(stub.getBoolean("available"))

        // Older AAR without Logs(): same stub, no throw.
        val oldAar = JSONObject(
            DikcizTsnetNode.logsJson(
                maxLines = 50,
                bridgeReady = true,
                invokeBridge = { throw NoSuchMethodException("logs") },
            ),
        )
        assertEquals(0, oldAar.getJSONArray("lines").length())
        assertFalse(oldAar.getBoolean("available"))

        // A real Logs() result is marked available, even when
        // the ring is genuinely empty.
        val real = JSONObject(
            DikcizTsnetNode.logsJson(
                maxLines = 50,
                bridgeReady = true,
                invokeBridge = {
                    "{\"lines\":[],\"truncated\":false,\"totalBytes\":0}"
                },
            ),
        )
        assertTrue(real.getBoolean("available"))

        // maxLines clamps to 1..200 before crossing the bridge.
        var seen = -1
        DikcizTsnetNode.logsJson(
            maxLines = 10_000,
            bridgeReady = true,
            invokeBridge = { seen = it; "{}" },
        )
        assertEquals(200, seen)
        DikcizTsnetNode.logsJson(
            maxLines = 0,
            bridgeReady = true,
            invokeBridge = { seen = it; "{}" },
        )
        assertEquals(1, seen)
    }
}
