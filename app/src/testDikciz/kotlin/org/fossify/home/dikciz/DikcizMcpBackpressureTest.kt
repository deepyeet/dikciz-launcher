package org.fossify.home.dikciz

import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic loopback tests for [DikcizMcpControlPlane] accept-thread
 * isolation, bounded worker queue + non-blocking 503 rejector pool, and
 * configured serverVersion propagation (PLAN.md v2 FT-2 / B5).
 */
class DikcizMcpBackpressureTest {

    private data class RawHttpResponse(
        val statusLine: String,
        val headers: Map<String, String>,
        val body: String,
    )

    private val testToken = "Bearer backpressure-test-token"

    private val allowTestTokenAuth = object : DikcizMcpControlPlane.AuthGate {
        private val ownerAccess = DikcizRemoteAccess(
            id = "owner",
            name = "Owner",
            permissions = setOf(DikcizRemotePolicy.OWNER),
        ) { true }

        override fun resolve(authorization: String?): DikcizRemoteAccess? =
            if (authorization == testToken) ownerAccess else null

    }

    private val noopTarget = object : DikcizAutomationTarget {
        override fun snapshot(): JSONObject = JSONObject()
        override fun requiresMainThread(command: DikcizAutomationCommand): Boolean = false
        override fun execute(command: DikcizAutomationCommand): JSONObject = JSONObject()
        override fun responseSent(commandType: String, result: JSONObject) = Unit
    }

    private fun testLogger(): DikcizLogger =
        DikcizLogger("mcp-backpressure-test", Files.createTempDirectory("mcp-bp-log").toFile())

    @Test
    fun initializeAndDiscoverExposeConfiguredServerVersion() {
        val plane = DikcizMcpControlPlane.createForTest(
            target = noopTarget,
            logger = testLogger(),
            authGate = allowTestTokenAuth,
            executeHttpCommand = { command, _, _, _, _ ->
                JSONObject()
                    .put(DikcizAutomationControlPlane.KEY_TYPE, DikcizAutomationControlPlane.TYPE_RESULT)
                    .put(
                        DikcizAutomationControlPlane.KEY_REQUEST_ID,
                        command.optString(DikcizAutomationControlPlane.KEY_REQUEST_ID),
                    )
                    .put(DikcizAutomationControlPlane.KEY_RESULT, JSONObject().put("ok", true))
                    .toString()
            },
            serverVersion = "0.103.0",
        )
        try {
            assertTrue(plane.start(InetSocketAddress(InetAddress.getLoopbackAddress(), 0)))
            // B5d: acceptThread assigned synchronously before start(), so isListening() never races.
            assertTrue(plane.isListening())
            assertTrue(plane.port > 0)

            val initBody = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 1)
                .put("method", "initialize")
                .put(
                    "params",
                    JSONObject()
                        .put("protocolVersion", DikcizMcpControlPlane.PROTOCOL_VERSION)
                        .put("capabilities", JSONObject())
                        .put("clientInfo", JSONObject().put("name", "test-client").put("version", "1.0")),
                )
                .toString()
            val initResp = sendPost(
                port = plane.port,
                path = DikcizMcpControlPlane.MCP_PATH,
                body = initBody,
                extraHeaders = mapOf("Accept" to "application/json, text/event-stream"),
            )
            assertEquals("HTTP/1.1 200 OK", initResp.statusLine)
            assertNotNull(initResp.headers["mcp-session-id"])
            val initJson = JSONObject(initResp.body)
            val initResult = initJson.getJSONObject("result")
            assertEquals("0.103.0", initResult.getJSONObject("serverInfo").getString("version"))
            assertEquals(
                "0.103.0",
                initResult.getJSONObject("_meta")
                    .getJSONObject("io.modelcontextprotocol/serverInfo")
                    .getString("version"),
            )

            val discoverBody = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 2)
                .put("method", "server/discover")
                .put(
                    "params",
                    JSONObject().put(
                        "_meta",
                        JSONObject()
                            .put("io.modelcontextprotocol/protocolVersion", DikcizMcpControlPlane.PROTOCOL_VERSION)
                            .put("io.modelcontextprotocol/clientCapabilities", JSONObject()),
                    ),
                )
                .toString()
            val discoverResp = sendPost(
                port = plane.port,
                path = DikcizMcpControlPlane.MCP_PATH,
                body = discoverBody,
                extraHeaders = mapOf(
                    "Accept" to "application/json, text/event-stream",
                    "MCP-Protocol-Version" to DikcizMcpControlPlane.PROTOCOL_VERSION,
                    "Mcp-Method" to "server/discover",
                ),
            )
            assertEquals("HTTP/1.1 200 OK", discoverResp.statusLine)
            val discoverResult = JSONObject(discoverResp.body).getJSONObject("result")
            assertEquals(
                "0.103.0",
                discoverResult.getJSONObject("_meta")
                    .getJSONObject("io.modelcontextprotocol/serverInfo")
                    .getString("version"),
            )
        } finally {
            plane.stop()
            assertFalse(plane.isListening())
        }
    }

    @Test
    fun defaultServerVersionFallsBackToLegacyConstant() {
        val plane = DikcizMcpControlPlane.createForTest(
            target = noopTarget,
            logger = testLogger(),
            authGate = allowTestTokenAuth,
            executeHttpCommand = { _, _, _, _, _ -> JSONObject().toString() },
        )
        try {
            assertTrue(plane.start(InetSocketAddress(InetAddress.getLoopbackAddress(), 0)))
            val initBody = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 1)
                .put("method", "initialize")
                .put(
                    "params",
                    JSONObject()
                        .put("protocolVersion", DikcizMcpControlPlane.PROTOCOL_VERSION)
                        .put("capabilities", JSONObject())
                        .put("clientInfo", JSONObject().put("name", "test-client").put("version", "1.0")),
                )
                .toString()
            val initResp = sendPost(
                port = plane.port,
                path = DikcizMcpControlPlane.MCP_PATH,
                body = initBody,
                extraHeaders = mapOf("Accept" to "application/json, text/event-stream"),
            )
            assertEquals("HTTP/1.1 200 OK", initResp.statusLine)
            val version = JSONObject(initResp.body)
                .getJSONObject("result")
                .getJSONObject("serverInfo")
                .getString("version")
            assertEquals(DikcizMcpControlPlane.SERVER_VERSION, version)
        } finally {
            plane.stop()
        }
    }

    @Test
    fun saturatedWorkerPoolReturns503BusyWithinTwoSecondsAndRecoversCleanly() {
        val workersEntered = CountDownLatch(DikcizMcpControlPlane.MAXIMUM_CONNECTION_COUNT)
        val releaseWorkers = CountDownLatch(1)
        val plane = DikcizMcpControlPlane.createForTest(
            target = noopTarget,
            logger = testLogger(),
            authGate = allowTestTokenAuth,
            executeHttpCommand = { command, _, _, _, _ ->
                workersEntered.countDown()
                releaseWorkers.await(10, TimeUnit.SECONDS)
                JSONObject()
                    .put(DikcizAutomationControlPlane.KEY_TYPE, DikcizAutomationControlPlane.TYPE_RESULT)
                    .put(
                        DikcizAutomationControlPlane.KEY_REQUEST_ID,
                        command.optString(DikcizAutomationControlPlane.KEY_REQUEST_ID),
                    )
                    .put(DikcizAutomationControlPlane.KEY_RESULT, JSONObject().put("ok", true))
                    .toString()
            },
            serverVersion = "0.103.0",
        )
        val clientPool = Executors.newCachedThreadPool()
        val queuedSockets = mutableListOf<Socket>()
        try {
            assertTrue(plane.start(InetSocketAddress(InetAddress.getLoopbackAddress(), 0)))
            assertTrue(plane.isListening())

            // 1. Occupy every worker thread deterministically behind releaseWorkers.
            val activeFutures = (0 until DikcizMcpControlPlane.MAXIMUM_CONNECTION_COUNT).map {
                clientPool.submit<RawHttpResponse> {
                    sendPost(
                        port = plane.port,
                        path = DikcizMcpControlPlane.HTTP_COMMAND_PATH,
                        body = automationRequestBody(),
                        timeoutMs = 10_000,
                    )
                }
            }
            assertTrue(
                "all ${DikcizMcpControlPlane.MAXIMUM_CONNECTION_COUNT} workers should enter executor",
                workersEntered.await(5, TimeUnit.SECONDS),
            )

            // 2. Fill the bounded worker queue deterministically.
            repeat(DikcizMcpControlPlane.WORKER_QUEUE_CAPACITY) {
                val socket = Socket(InetAddress.getLoopbackAddress(), plane.port)
                socket.soTimeout = 10_000
                socket.getOutputStream().write(
                    buildPostBytes(DikcizMcpControlPlane.HTTP_COMMAND_PATH, automationRequestBody()),
                )
                socket.getOutputStream().flush()
                queuedSockets += socket
            }
            val queueDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (plane.queuedWorkerCountForTest() < DikcizMcpControlPlane.WORKER_QUEUE_CAPACITY &&
                System.nanoTime() < queueDeadline
            ) {
                Thread.sleep(10)
            }
            assertEquals(
                DikcizMcpControlPlane.WORKER_QUEUE_CAPACITY,
                plane.queuedWorkerCountForTest(),
            )

            // 3. Overflow request while saturated must receive 503 mcp_server_busy in < 2s.
            val startNanos = System.nanoTime()
            val overflow = sendPost(
                port = plane.port,
                path = DikcizMcpControlPlane.HTTP_COMMAND_PATH,
                body = automationRequestBody(),
                timeoutMs = 2_000,
            )
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)
            assertTrue("503 overflow response took ${elapsedMs}ms (expected < 2000ms)", elapsedMs < 2_000L)
            assertEquals("HTTP/1.1 503 Service Unavailable", overflow.statusLine)
            assertEquals("close", overflow.headers["connection"])
            assertEquals("1", overflow.headers["retry-after"])
            assertEquals("no-store", overflow.headers["cache-control"])
            assertEquals("application/json; charset=utf-8", overflow.headers["content-type"])
            val overflowJson = JSONObject(overflow.body)
            assertEquals("mcp_server_busy", overflowJson.getString("error"))
            assertEquals("MCP worker pool saturated", overflowJson.getString("message"))

            // 4. Silent overflow peer does not stall acceptThread from rejecting another overflow peer.
            val silentFuture = clientPool.submit<RawHttpResponse> {
                Socket(InetAddress.getLoopbackAddress(), plane.port).use { silent ->
                    silent.soTimeout = 2_000
                    readRawResponse(silent)
                }
            }
            val secondStartNanos = System.nanoTime()
            val secondOverflow = sendPost(
                port = plane.port,
                path = DikcizMcpControlPlane.HTTP_COMMAND_PATH,
                body = automationRequestBody(),
                timeoutMs = 2_000,
            )
            val secondElapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - secondStartNanos)
            assertTrue("second 503 took ${secondElapsedMs}ms (expected < 2000ms)", secondElapsedMs < 2_000L)
            assertEquals("HTTP/1.1 503 Service Unavailable", secondOverflow.statusLine)
            assertEquals("mcp_server_busy", JSONObject(secondOverflow.body).getString("error"))
            assertEquals("HTTP/1.1 503 Service Unavailable", silentFuture.get(3, TimeUnit.SECONDS).statusLine)

            // 5. Release workers and confirm in-flight requests finish cleanly.
            releaseWorkers.countDown()
            activeFutures.forEach { future ->
                val resp = future.get(5, TimeUnit.SECONDS)
                assertEquals("HTTP/1.1 200 OK", resp.statusLine)
                assertEquals("result", JSONObject(resp.body).getString("type"))
            }
        } finally {
            releaseWorkers.countDown()
            queuedSockets.forEach { runCatching { it.close() } }
            clientPool.shutdownNow()
            plane.stop()
            assertFalse(plane.isListening())
        }
    }

    @Test
    fun stopClosesQueuedSocketsIsIdempotentAndAllowsRestart() {
        val workersEntered = CountDownLatch(DikcizMcpControlPlane.MAXIMUM_CONNECTION_COUNT)
        val releaseWorkers = CountDownLatch(1)
        val plane = DikcizMcpControlPlane.createForTest(
            target = noopTarget,
            logger = testLogger(),
            authGate = allowTestTokenAuth,
            executeHttpCommand = { _, _, _, _, _ ->
                workersEntered.countDown()
                releaseWorkers.await(10, TimeUnit.SECONDS)
                JSONObject().toString()
            },
        )
        val clientPool = Executors.newCachedThreadPool()
        var queuedSocket: Socket? = null
        try {
            assertTrue(plane.start(InetSocketAddress(InetAddress.getLoopbackAddress(), 0)))
            val boundPort = plane.port
            repeat(DikcizMcpControlPlane.MAXIMUM_CONNECTION_COUNT) {
                clientPool.execute {
                    runCatching {
                        sendPost(
                            port = boundPort,
                            path = DikcizMcpControlPlane.HTTP_COMMAND_PATH,
                            body = automationRequestBody(),
                            timeoutMs = 10_000,
                        )
                    }
                }
            }
            assertTrue(workersEntered.await(5, TimeUnit.SECONDS))

            // One more connection sits in the bounded worker queue,
            // its handler task never runs before stop().
            val queued = Socket(InetAddress.getLoopbackAddress(), boundPort)
            queuedSocket = queued
            queued.soTimeout = 2_000
            queued.getOutputStream().write(
                buildPostBytes(DikcizMcpControlPlane.HTTP_COMMAND_PATH, automationRequestBody()),
            )
            queued.getOutputStream().flush()
            val queueDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (plane.queuedWorkerCountForTest() < 1 && System.nanoTime() < queueDeadline) {
                Thread.sleep(10)
            }
            assertEquals(1, plane.queuedWorkerCountForTest())

            plane.stop()
            assertFalse(plane.isListening())
            // shutdownNow discards the queued task; stop() must still
            // close its socket instead of leaking the FD. EOF or a
            // reset both prove closure; a read timeout would not.
            try {
                assertEquals(-1, queued.getInputStream().read())
            } catch (reset: java.net.SocketException) {
                assertTrue(reset.message.orEmpty().isNotEmpty())
            }

            // Idempotent, and the same endpoint can bind again.
            plane.stop()
            assertTrue(plane.start(InetSocketAddress(InetAddress.getLoopbackAddress(), boundPort)))
            assertTrue(plane.isListening())
            plane.stop()
            assertFalse(plane.isListening())
        } finally {
            releaseWorkers.countDown()
            runCatching { queuedSocket?.close() }
            clientPool.shutdownNow()
            plane.stop()
        }
    }

    @Test
    fun failedBindCleansUpAndLaterStartSucceeds() {
        val first = DikcizMcpControlPlane.createForTest(
            target = noopTarget,
            logger = testLogger(),
            authGate = allowTestTokenAuth,
            executeHttpCommand = { _, _, _, _, _ -> JSONObject().toString() },
        )
        val second = DikcizMcpControlPlane.createForTest(
            target = noopTarget,
            logger = testLogger(),
            authGate = allowTestTokenAuth,
            executeHttpCommand = { _, _, _, _, _ -> JSONObject().toString() },
        )
        try {
            assertTrue(first.start(InetSocketAddress(InetAddress.getLoopbackAddress(), 0)))
            val boundPort = first.port
            assertFalse(second.start(InetSocketAddress(InetAddress.getLoopbackAddress(), boundPort)))
            assertFalse(second.isListening())
            assertTrue(first.isListening())
            second.stop()
            first.stop()
            assertTrue(second.start(InetSocketAddress(InetAddress.getLoopbackAddress(), boundPort)))
            assertTrue(second.isListening())
        } finally {
            first.stop()
            second.stop()
        }
    }


    @Test
    fun eachRequestResolvesCredentialOnceAndThreadsVerifiedAccess() {
        // OD-10 B1: gate + session check + tools/call dispatch
        // used to resolve the same credential 3-4 times per
        // request (owner bcrypt each time). Now the gate
        // resolves once and the verified access instance is
        // threaded into executeHttpCommand.
        val resolveCount = java.util.concurrent.atomic.AtomicInteger()
        val ownerAccess = DikcizRemoteAccess(
            id = "owner",
            name = "Owner",
            permissions = setOf(DikcizRemotePolicy.OWNER),
        ) { true }
        val countingGate = object : DikcizMcpControlPlane.AuthGate {
            override fun resolve(authorization: String?): DikcizRemoteAccess? {
                resolveCount.incrementAndGet()
                return if (authorization == testToken) ownerAccess else null
            }
        }
        val threadedAccess = java.util.concurrent.atomic.AtomicReference<DikcizRemoteAccess?>()
        val plane = DikcizMcpControlPlane.createForTest(
            target = noopTarget,
            logger = testLogger(),
            authGate = countingGate,
            executeHttpCommand = { command, _, _, _, verifiedAccess ->
                threadedAccess.set(verifiedAccess)
                JSONObject()
                    .put(DikcizAutomationControlPlane.KEY_TYPE, DikcizAutomationControlPlane.TYPE_RESULT)
                    .put(
                        DikcizAutomationControlPlane.KEY_REQUEST_ID,
                        command.optString(DikcizAutomationControlPlane.KEY_REQUEST_ID),
                    )
                    .put(DikcizAutomationControlPlane.KEY_RESULT, JSONObject().put("ok", true))
                    .toString()
            },
        )
        try {
            assertTrue(plane.start(InetSocketAddress(InetAddress.getLoopbackAddress(), 0)))
            val accept = mapOf("Accept" to "application/json, text/event-stream")
            val initBody = JSONObject()
                .put("jsonrpc", "2.0").put("id", 1).put("method", "initialize")
                .put(
                    "params",
                    JSONObject()
                        .put("protocolVersion", DikcizMcpControlPlane.PROTOCOL_VERSION)
                        .put("capabilities", JSONObject())
                        .put("clientInfo", JSONObject().put("name", "test-client").put("version", "1.0")),
                ).toString()
            val initResp = sendPost(plane.port, DikcizMcpControlPlane.MCP_PATH, initBody, accept)
            assertEquals("HTTP/1.1 200 OK", initResp.statusLine)
            assertEquals(1, resolveCount.get())
            val sessionHeaders = accept + mapOf(
                "Mcp-Session-Id" to initResp.headers.getValue("mcp-session-id"),
                "MCP-Protocol-Version" to DikcizMcpControlPlane.PROTOCOL_VERSION,
            )
            val initializedBody = JSONObject()
                .put("jsonrpc", "2.0").put("method", "notifications/initialized")
                .toString()
            val initializedResp = sendPost(
                plane.port, DikcizMcpControlPlane.MCP_PATH, initializedBody, sessionHeaders,
            )
            assertEquals("HTTP/1.1 202 Accepted", initializedResp.statusLine)
            assertEquals(2, resolveCount.get())

            // Modern (non-legacy) session: id-bearing requests must
            // carry params._meta protocolVersion + clientCapabilities
            // or validateProtocolVersion rejects with 400.
            val callBody = JSONObject()
                .put("jsonrpc", "2.0").put("id", 2).put("method", "tools/call")
                .put(
                    "params",
                    JSONObject().put("name", "frecency_home_get").put("arguments", JSONObject())
                        .put(
                            "_meta",
                            JSONObject()
                                .put("io.modelcontextprotocol/protocolVersion", DikcizMcpControlPlane.PROTOCOL_VERSION)
                                .put("io.modelcontextprotocol/clientCapabilities", JSONObject()),
                        ),
                ).toString()
            val callResp = sendPost(plane.port, DikcizMcpControlPlane.MCP_PATH, callBody, sessionHeaders)
            assertEquals("HTTP/1.1 200 OK", callResp.statusLine)
            assertEquals(3, resolveCount.get())
            assertSame(ownerAccess, threadedAccess.get())

            // The plain HTTP command path resolves once too and
            // threads the same verified access.
            threadedAccess.set(null)
            val commandResp = sendPost(
                plane.port, DikcizMcpControlPlane.HTTP_COMMAND_PATH, automationRequestBody(),
            )
            assertEquals("HTTP/1.1 200 OK", commandResp.statusLine)
            assertEquals(4, resolveCount.get())
            assertSame(ownerAccess, threadedAccess.get())
        } finally {
            plane.stop()
        }
    }

    private fun automationRequestBody(): String = JSONObject()
        .put(DikcizAutomationControlPlane.KEY_TYPE, DikcizAutomationControlPlane.TYPE_HOME_GET)
        .put(DikcizAutomationControlPlane.KEY_REQUEST_ID, UUID.randomUUID().toString())
        .toString()

    private fun buildPostBytes(
        path: String,
        body: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): ByteArray {
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("POST ").append(path).append(" HTTP/1.1\r\n")
            append("Host: 127.0.0.1\r\n")
            append("Authorization: ").append(testToken).append("\r\n")
            append("Content-Type: application/json\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            extraHeaders.forEach { (k, v) -> append(k).append(": ").append(v).append("\r\n") }
            append("\r\n")
        }
        return headers.toByteArray(StandardCharsets.US_ASCII) + bodyBytes
    }

    private fun sendPost(
        port: Int,
        path: String,
        body: String,
        extraHeaders: Map<String, String> = emptyMap(),
        timeoutMs: Int = 5_000,
    ): RawHttpResponse {
        Socket(InetAddress.getLoopbackAddress(), port).use { socket ->
            socket.soTimeout = timeoutMs
            val out = socket.getOutputStream()
            out.write(buildPostBytes(path, body, extraHeaders))
            out.flush()
            return readRawResponse(socket)
        }
    }

    private fun readRawResponse(socket: Socket): RawHttpResponse {
        val input = socket.getInputStream()
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(1024)
        while (true) {
            val read = input.read(chunk)
            if (read < 0) break
            buffer.write(chunk, 0, read)
        }
        val raw = buffer.toString(StandardCharsets.UTF_8.name())
        val split = raw.indexOf("\r\n\r\n")
        assertTrue("expected HTTP header separator in: $raw", split > 0)
        val headerBlock = raw.substring(0, split).split("\r\n")
        val statusLine = headerBlock.first()
        val headers = headerBlock.drop(1).associate { line ->
            val colon = line.indexOf(':')
            line.substring(0, colon).trim().lowercase() to line.substring(colon + 1).trim()
        }
        val body = raw.substring(split + 4)
        return RawHttpResponse(statusLine, headers, body)
    }
}
