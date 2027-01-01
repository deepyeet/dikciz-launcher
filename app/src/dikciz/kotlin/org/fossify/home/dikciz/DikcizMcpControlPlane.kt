package org.fossify.home.dikciz

import android.os.Handler
import android.os.Looper
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPOutputStream
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal class DikcizMcpControlPlane private constructor(
    private val mainThread: MainThreadDispatcher,
    private val target: DikcizAutomationTarget,
    private val logger: DikcizLogger,
    private val authGate: AuthGate,
    private val executeHttpCommand: (JSONObject, String?, Boolean, Boolean, DikcizRemoteAccess?) -> String,
    private val resourceProvider: ResourceProvider,
    private val serverVersion: String = SERVER_VERSION,
) {
    internal interface MainThreadDispatcher {
        fun isOnMainThread(): Boolean
        fun post(block: () -> Unit)
    }

    internal interface AuthGate {
        // One resolve per HTTP request, at the transport gate;
        // the verified access is threaded through dispatch and
        // its currency re-checked (requireCurrent) where the
        // old code re-resolved the same credential.
        fun resolve(authorization: String?): DikcizRemoteAccess?

        // Source address is display-only: it lets the pairing
        // screen say where a newly connected client came from.
        fun resolve(
            authorization: String?,
            sourceAddress: String?,
        ): DikcizRemoteAccess? = resolve(authorization)
    }

    internal interface ResourceProvider {
        fun list(params: JSONObject, access: DikcizRemoteAccess): JSONObject
        fun read(
            params: JSONObject,
            access: DikcizRemoteAccess,
            serverVersion: String,
        ): JSONObject
        fun templates(
            params: JSONObject,
            access: DikcizRemoteAccess,
        ): JSONObject
    }

    constructor(
        mainHandler: Handler,
        target: DikcizAutomationTarget,
        logger: DikcizLogger,
        remoteAccessAuth: DikcizRemoteAccessAuth,
        executeHttpCommand: (JSONObject, String?, Boolean, Boolean, DikcizRemoteAccess?) -> String,
        resources: DikcizMcpResources,
        serverVersion: String = SERVER_VERSION,
    ) : this(
        mainThread = object : MainThreadDispatcher {
            override fun isOnMainThread(): Boolean = Looper.myLooper() == mainHandler.looper
            override fun post(block: () -> Unit) {
                mainHandler.post(block)
            }
        },
        target = target,
        logger = logger,
        authGate = object : AuthGate {
            override fun resolve(authorization: String?): DikcizRemoteAccess? =
                remoteAccessAuth.resolve(authorization)

            override fun resolve(
                authorization: String?,
                sourceAddress: String?,
            ): DikcizRemoteAccess? =
                remoteAccessAuth.resolve(authorization, sourceAddress)
        },
        executeHttpCommand = executeHttpCommand,
        resourceProvider = object : ResourceProvider {
            override fun list(
                params: JSONObject,
                access: DikcizRemoteAccess,
            ): JSONObject = resources.list(params, access)
            override fun read(
                params: JSONObject,
                access: DikcizRemoteAccess,
                serverVersion: String,
            ): JSONObject = resources.read(params, access, serverVersion)
            override fun templates(
                params: JSONObject,
                access: DikcizRemoteAccess,
            ): JSONObject = resources.templates(params, access)
        },
        serverVersion = serverVersion,
    )
    /** The port of the running listener, or the port the next start would bind. */
    @Volatile
    var port: Int = CONTROL_PORT
        private set

    @Volatile
    var listenAddress: String = DikcizControlPorts.DEFAULT_LISTEN_ADDRESS
        private set

    private val shellStreams = DikcizShellStreams(
        logger,
        rootAllowed = DikcizRootGate::isGateOn,
    )
    private val streamingSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val isRunning = AtomicBoolean()

    /**
     * Invoked when the accept loop gives up after repeated failures, so the
     * owner can rebind both listeners instead of leaving a bound socket
     * nobody accepts on.
     */
    @Volatile
    var onAcceptFailure: (() -> Unit)? = null

    @Volatile
    private var acceptThread: Thread? = null

    /**
     * Bumped on every start/stop. An accept loop captures its generation,
     * socket and pool, so a loop from before a stop/start cannot accept
     * on the new socket, dispatch into the new pool, or overwrite the
     * new loop's thread record.
     */
    @Volatile
    private var listenerGeneration = 0

    /** True only while the socket is bound and the accept loop is alive. */
    fun isListening(): Boolean =
        isRunning.get() &&
            serverSocket?.isBound == true &&
            serverSocket?.isClosed == false &&
            acceptThread?.isAlive == true
    private val sessions = ConcurrentHashMap<String, McpSession>()

    /**
     * Per-connection gzip acceptance (P-2). One request per
     * socket (Connection: close), handled on one worker thread,
     * so a ThreadLocal set at parse time and cleared in finally
     * cannot leak across connections. SSE streams never gzip:
     * they write their own headers, bypassing writeResponse.
     */
    private val gzipAccepted = ThreadLocal.withInitial { false }

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var workerPool: ThreadPoolExecutor? = null

    @Volatile
    private var rejectorPool: ThreadPoolExecutor? = null

    /**
     * Every accepted socket from accept() until its worker/rejector
     * task finishes. shutdownNow() discards queued tasks without
     * running them, so without this registry stop() would leak the
     * FDs of queued (and in-flight) connections forever.
     */
    private val connectionSockets = ConcurrentHashMap.newKeySet<Socket>()

    internal fun queuedWorkerCountForTest(): Int = workerPool?.queue?.size ?: 0

    @Synchronized
    // detekt: boundary - any bind/pool/thread failure is logged by class, partial state torn down, returns false; escaping would kill Home startup
    @Suppress("TooGenericExceptionCaught")
    fun start(endpoint: InetSocketAddress): Boolean {
        if (!isRunning.compareAndSet(false, true)) {
            return true
        }
        try {
            listenAddress = endpoint.address.hostAddress ?: DikcizControlPorts.DEFAULT_LISTEN_ADDRESS
            port = endpoint.port
            val boundSocket = ServerSocket().apply { reuseAddress = true }
            // Publish before bind so the failure path below closes it:
            // a bind failure (port in use) must not leak the socket FD
            // on every heal/retry attempt.
            serverSocket = boundSocket
            boundSocket.bind(endpoint)
            port = boundSocket.localPort
            val pool = ThreadPoolExecutor(
                MAXIMUM_CONNECTION_COUNT,
                MAXIMUM_CONNECTION_COUNT,
                0L,
                TimeUnit.MILLISECONDS,
                ArrayBlockingQueue(WORKER_QUEUE_CAPACITY),
                DikcizWorkerGuard.threadFactory(
                    THREAD_NAME_PREFIX, logger, EVENT_MCP_WORKER_FAILED,
                ),
                ThreadPoolExecutor.AbortPolicy(),
            )
            val rejector = ThreadPoolExecutor(
                REJECTOR_CORE_POOL_SIZE,
                REJECTOR_MAX_POOL_SIZE,
                REJECTOR_KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                ArrayBlockingQueue(WORKER_QUEUE_CAPACITY),
                DikcizWorkerGuard.threadFactory(
                    "${THREAD_NAME_PREFIX}reject-", logger, EVENT_MCP_WORKER_FAILED,
                ),
                ThreadPoolExecutor.AbortPolicy(),
            )
            workerPool = pool
            rejectorPool = rejector
            val generation = ++listenerGeneration
            // Dedicated accept thread isolated from workerPool and assigned
            // synchronously before start() so isListening() never races startup (B5d).
            val thread = Thread(
                {
                    DikcizWorkerGuard.runGuarded(logger, EVENT_MCP_WORKER_FAILED) {
                        acceptConnections(generation, boundSocket, pool, rejector)
                    }
                },
                "${THREAD_NAME_PREFIX}accept",
            ).apply {
                isDaemon = true
                setUncaughtExceptionHandler { _, throwable ->
                    runCatching {
                        logger.error(
                            EVENT_MCP_WORKER_FAILED,
                            mapOf(FIELD_ERROR_CLASS to throwable::class.java.simpleName),
                        )
                    }
                }
            }
            acceptThread = thread
            thread.start()
            logger.info(
                EVENT_MCP_CONTROL_PLANE_STARTED,
                mapOf(FIELD_BIND_ADDRESS to listenAddress, FIELD_PORT to port),
            )
            return true
        } catch (exception: Exception) {
            isRunning.set(false)
            listenerGeneration += 1
            acceptThread?.interrupt()
            acceptThread = null
            DikcizWorkerGuard.closeQuietly(serverSocket)
            serverSocket = null
            workerPool?.shutdownNow()
            workerPool = null
            rejectorPool?.shutdownNow()
            rejectorPool = null
            closeConnectionSockets()
            logger.error(
                EVENT_MCP_CONTROL_PLANE_START_FAILED,
                mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName, FIELD_PORT to port),
            )
            return false
        }
    }

    @Synchronized
    fun stop() {
        if (!isRunning.compareAndSet(true, false)) {
            return
        }
        listenerGeneration += 1
        val accepting = acceptThread
        acceptThread = null
        DikcizWorkerGuard.closeQuietly(serverSocket)
        serverSocket = null
        accepting?.interrupt()
        shellStreams.close()
        streamingSockets.forEach { DikcizWorkerGuard.closeQuietly(it) }
        sessions.clear()
        publishSessionStats()
        workerPool?.shutdownNow()
        workerPool = null
        rejectorPool?.shutdownNow()
        rejectorPool = null
        // After shutdownNow: queued worker/rejector tasks are discarded
        // without running, and in-flight workers block on socket reads
        // that interrupt() cannot wake. Closing every tracked socket
        // releases queued FDs and unblocks in-flight handlers. A socket
        // accepted after this sweep can only reach a shut-down pool,
        // whose rejection path closes it.
        closeConnectionSockets()
        logger.info(EVENT_MCP_CONTROL_PLANE_STOPPED)
    }

    private fun closeConnectionSockets() {
        connectionSockets.forEach { DikcizWorkerGuard.closeQuietly(it) }
        connectionSockets.clear()
    }

    // detekt: boundary - accept failures are logged, back off and escalate to rebind; dispatch rejection is logged and closes that socket only
    @Suppress("TooGenericExceptionCaught")
    private fun acceptConnections(
        generation: Int,
        listenerSocket: ServerSocket,
        pool: ThreadPoolExecutor,
        rejector: ThreadPoolExecutor,
    ) {
        var consecutiveFailures = 0
        while (isRunning.get() && generation == listenerGeneration) {
            val socket = try {
                listenerSocket.accept()
            } catch (exception: Exception) {
                if (!isRunning.get() || generation != listenerGeneration ||
                    listenerSocket.isClosed
                ) {
                    return
                }
                // A transient accept failure (file-descriptor pressure is
                // the usual cause) must not end the loop: the socket stays
                // bound, connects queue unanswered, and the MCP backend
                // reads as a sustained 502. Back off and keep accepting;
                // only a persistent failure escalates to a full rebind.
                consecutiveFailures += 1
                logger.warn(
                    EVENT_MCP_ACCEPT_FAILED,
                    mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
                )
                if (consecutiveFailures >= MAXIMUM_ACCEPT_FAILURES) {
                    runCatching { onAcceptFailure?.invoke() }
                    return
                }
                try {
                    Thread.sleep(acceptBackoffMilliseconds(consecutiveFailures))
                } catch (ignored: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
                continue
            }
            consecutiveFailures = 0
            connectionSockets.add(socket)
            try {
                pool.execute {
                    try {
                        DikcizWorkerGuard.runGuarded(logger, EVENT_MCP_WORKER_FAILED) {
                            handleConnection(socket)
                        }
                    } finally {
                        connectionSockets.remove(socket)
                    }
                }
            } catch (ignored: RejectedExecutionException) {
                if (!isRunning.get() || generation != listenerGeneration) {
                    connectionSockets.remove(socket)
                    DikcizWorkerGuard.closeQuietly(socket)
                } else {
                    logger.warn(
                        EVENT_MCP_REQUEST_REJECTED,
                        mapOf(
                            FIELD_REASON to REASON_SERVER_BUSY,
                            FIELD_STATUS_CODE to HTTP_STATUS_SERVICE_UNAVAILABLE,
                        ),
                    )
                    try {
                        rejector.execute {
                            try {
                                DikcizWorkerGuard.runGuarded(logger, EVENT_MCP_WORKER_FAILED) {
                                    rejectSaturated(socket)
                                }
                            } finally {
                                connectionSockets.remove(socket)
                            }
                        }
                    } catch (exception: RuntimeException) {
                        logger.warn(
                            EVENT_MCP_REQUEST_REJECTED,
                            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
                        )
                        connectionSockets.remove(socket)
                        DikcizWorkerGuard.closeQuietly(socket)
                    }
                }
            } catch (exception: RuntimeException) {
                logger.warn(
                    EVENT_MCP_REQUEST_REJECTED,
                    mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
                )
                connectionSockets.remove(socket)
                DikcizWorkerGuard.closeQuietly(socket)
            }
        }
    }

    /**
     * Runs on [rejectorPool] (never [acceptThread]) when [workerPool]
     * is saturated (B5a/B5b): best-effort drains incoming headers so
     * peers sending a request body do not receive a TCP RST before
     * reading the 503 JSON contract, writes 503 + Retry-After: 1 +
     * Connection: close, half-closes output, and closes the socket.
     */
    private fun rejectSaturated(socket: Socket) {
        try {
            drainRequestHeadersBestEffort(socket)
            socket.soTimeout = REJECT_SOCKET_TIMEOUT_MILLISECONDS
            val output = BufferedOutputStream(socket.getOutputStream())
            output.write(BUSY_RESPONSE_BYTES)
            output.flush()
            runCatching { socket.shutdownOutput() }
        } catch (ignored: IOException) {
            // Peer already closed or timed out before reading 503.
        } finally {
            DikcizWorkerGuard.closeQuietly(socket)
        }
    }

    private fun drainRequestHeadersBestEffort(socket: Socket) {
        runCatching {
            val input = socket.getInputStream()
            val deadlineNanos = System.nanoTime() +
                TimeUnit.MILLISECONDS.toNanos(REJECT_DRAIN_TIMEOUT_MILLISECONDS.toLong())
            var drained = ZERO_BYTES
            var matchCount = ZERO_BYTES
            while (drained < REJECT_DRAIN_MAXIMUM_BYTES) {
                val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime())
                if (remainingMs <= 0L) break
                socket.soTimeout = remainingMs.toInt().coerceAtLeast(ONE_BYTE)
                val value = input.read()
                if (value < ZERO_BYTES) break
                drained += ONE_BYTE
                matchCount = when {
                    matchCount == ZERO_BYTES && value == CARRIAGE_RETURN -> ONE_BYTE
                    matchCount == ONE_BYTE && value == LINE_FEED -> TWO_BYTES
                    matchCount == TWO_BYTES && value == CARRIAGE_RETURN -> THREE_BYTES
                    matchCount == THREE_BYTES && value == LINE_FEED -> FOUR_BYTES
                    value == CARRIAGE_RETURN -> ONE_BYTE
                    else -> ZERO_BYTES
                }
                if (matchCount == HTTP_HEADER_ENDING_BYTES) break
            }
            // Drain any already-buffered body bytes without blocking so
            // closing the socket after 503 does not emit a TCP RST.
            val scratch = ByteArray(REJECT_DRAIN_CHUNK_BYTES)
            while (drained < REJECT_DRAIN_MAXIMUM_BYTES && input.available() > ZERO_BYTES) {
                val limit = minOf(scratch.size, REJECT_DRAIN_MAXIMUM_BYTES - drained, input.available())
                val count = input.read(scratch, ZERO_BYTES, limit)
                if (count <= ZERO_BYTES) break
                drained += count
            }
        }
    }

    private fun acceptBackoffMilliseconds(failures: Int): Long =
        minOf(
            ACCEPT_BACKOFF_BASE_MILLISECONDS shl failures.coerceAtMost(ACCEPT_BACKOFF_MAX_SHIFT),
            ACCEPT_BACKOFF_MAX_MILLISECONDS,
        )

    // detekt: boundary - any request failure is logged by class and answered 500; the connection closes in finally, never escapes the worker
    @Suppress("TooGenericExceptionCaught")
    private fun handleConnection(socket: Socket) {
        // Every write/flush below can throw IOException when the
        // client disconnects or times out mid-response (broken
        // pipe). That must close this connection/session and end
        // this worker task — never escape the pool thread, where
        // Android's uncaught handler would kill the launcher and
        // the restart would make the next client time out too.
        var request: HttpRequest? = null
        try {
            socket.soTimeout = SOCKET_TIMEOUT_MILLISECONDS
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())
            try {
                val parsed = readRequest(input)
                request = parsed
                gzipAccepted.set(
                    acceptsGzip(
                        parsed.headers[HEADER_ACCEPT_ENCODING],
                    ),
                )
                validateOrigin(parsed.headers)
                val access = validateRemoteAuthorization(
                    parsed.headers, socket.inetAddress?.hostAddress,
                )
                handleRequest(parsed, output, socket, access)
            } catch (exception: McpHttpException) {
                logger.warn(
                    EVENT_MCP_REQUEST_REJECTED,
                    mapOf(FIELD_REASON to exception.reason, FIELD_STATUS_CODE to exception.statusCode),
                )
                writeErrorQuietly(
                    output,
                    exception.statusCode,
                    exception.message.orEmpty(),
                    exception.responseHeaders,
                )
            } catch (exception: IOException) {
                onClientDisconnected(request, exception)
            } catch (exception: Exception) {
                logger.error(
                    EVENT_MCP_REQUEST_FAILED,
                    mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
                )
                if (socket !in streamingSockets) {
                    writeErrorQuietly(output, HTTP_STATUS_INTERNAL_SERVER_ERROR, MESSAGE_INTERNAL_ERROR)
                }
            }
        } catch (exception: IOException) {
            onClientDisconnected(request, exception)
        } finally {
            gzipAccepted.remove()
            streamingSockets.remove(socket)
            DikcizWorkerGuard.closeQuietly(socket)
        }
    }

    /** Broken pipe / reset: drop the session, keep serving. */
    private fun onClientDisconnected(request: HttpRequest?, exception: IOException) {
        logger.warn(
            EVENT_MCP_CLIENT_DISCONNECTED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        val sessionID = request?.headers?.get(HEADER_MCP_SESSION_ID) ?: return
        if (sessions.remove(sessionID) != null) {
            shellStreams.closeOwner(MCP_STREAM_OWNER_PREFIX + sessionID)
        }
    }

    /** Error responses are best-effort: the client may already be gone. */
    private fun writeErrorQuietly(
        output: BufferedOutputStream,
        statusCode: Int,
        message: String,
        headers: Map<String, String> = emptyMap(),
    ) {
        try {
            writeError(output, statusCode, message, headers)
        } catch (ignored: IOException) {
            // Client disconnected before the error could be sent.
        }
    }

    private fun handleRequest(request: HttpRequest, output: BufferedOutputStream, connection: Socket, access: DikcizRemoteAccess) {
        if (request.path == HTTP_COMMAND_PATH) {
            if (request.method != HTTP_METHOD_POST) {
                writeResponse(output, HTTP_STATUS_METHOD_NOT_ALLOWED, null, mapOf(HEADER_ALLOW to HTTP_METHOD_POST))
                return
            }
            if (request.headers[HEADER_CONTENT_TYPE]?.substringBefore(';')?.trim() != MIME_TYPE_JSON) {
                throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_INVALID_JSON, MESSAGE_INVALID_JSON)
            }
            val command = try {
                JSONObject(String(request.body, StandardCharsets.UTF_8))
            } catch (exception: JSONException) {
                throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_INVALID_JSON, MESSAGE_INVALID_JSON, cause = exception)
            }
            if (command.optString(DikcizAutomationControlPlane.KEY_TYPE) in setOf(DikcizShellStreams.TYPE_START, DikcizShellStreams.TYPE_STOP)) {
                handleHttpStream(command, request, output, connection, access)
                return
            }
            val response = executeHttpCommand(command, request.headers[HEADER_AUTHORIZATION], false, true, access)
            val document = JSONObject(response)
            writeJson(output, document)
            if (document.optString(DikcizAutomationControlPlane.KEY_TYPE) == DikcizAutomationControlPlane.TYPE_RESULT) {
                target.responseSent(
                    command.getString(DikcizAutomationControlPlane.KEY_TYPE),
                    document.getJSONObject(DikcizAutomationControlPlane.KEY_RESULT),
                )
            }
            return
        }
        if (request.path != MCP_PATH) {
            throw McpHttpException(HTTP_STATUS_NOT_FOUND, REASON_UNKNOWN_PATH, MESSAGE_UNKNOWN_PATH)
        }
        when (request.method) {
            HTTP_METHOD_GET -> writeMethodNotAllowed(output)
            HTTP_METHOD_DELETE -> deleteSession(request, output, access)
            HTTP_METHOD_POST -> postMessage(request, output, connection, access)
            else -> writeMethodNotAllowed(output)
        }
    }

    private fun deleteSession(request: HttpRequest, output: BufferedOutputStream, access: DikcizRemoteAccess) {
        val sessionID = request.headers[HEADER_MCP_SESSION_ID]
            ?: throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_SESSION_REQUIRED, MESSAGE_SESSION_REQUIRED)
        requireSession(request.headers, access)
        if (sessions.remove(sessionID) == null) {
            throw McpHttpException(HTTP_STATUS_NOT_FOUND, REASON_UNKNOWN_SESSION, MESSAGE_UNKNOWN_SESSION)
        }
        shellStreams.closeOwner(MCP_STREAM_OWNER_PREFIX + sessionID)
        publishSessionStats()
        logger.info(EVENT_MCP_SESSION_DELETED)
        writeResponse(output, HTTP_STATUS_NO_CONTENT, null)
    }

    private fun postMessage(request: HttpRequest, output: BufferedOutputStream, connection: Socket, access: DikcizRemoteAccess) {
        validatePostHeaders(request.headers)
        val message = parseMessage(request.body)
        val method = message.requireMcpString(KEY_METHOD)
        if (method == METHOD_INITIALIZE) {
            initialize(message, request.headers, output, access)
            return
        }
        val stateless = !request.headers.containsKey(HEADER_MCP_SESSION_ID)
        val session = if (stateless) {
            if (!validateModernRequest(message, request.headers, output)) return
            McpSession(PROTOCOL_VERSION).apply { isInitialized.set(true) }
        } else {
            requireSession(request.headers, access).also { validateProtocolVersion(message, request.headers, it) }
        }
        session.touch()
        when (method) {
            METHOD_DISCOVER -> writeJson(
                output,
                jsonRpcSuccess(
                    message.requireID(),
                    discovery(
                        requireCurrentAccess(access),
                    ),
                ),
            )
            "ping" -> {
                requireInitialized(session)
                writeJson(output, jsonRpcSuccess(message.requireID(), JSONObject()))
            }
            METHOD_INITIALIZED -> {
                if (message.has(KEY_ID)) {
                    throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_INVALID_NOTIFICATION, MESSAGE_INVALID_NOTIFICATION)
                }
                session.isInitialized.set(true)
                logger.info(EVENT_MCP_SESSION_INITIALIZED)
                writeResponse(output, HTTP_STATUS_ACCEPTED, null)
            }

            METHOD_TOOLS_LIST -> {
                requireInitialized(session)
                writeJson(
                    output,
                    toolsListResponse(
                        message,
                        requireCurrentAccess(access),
                    ),
                )
            }

            DikcizMcpResources.METHOD_LIST,
            DikcizMcpResources.METHOD_READ,
            DikcizMcpResources.METHOD_TEMPLATES,
            -> {
                requireInitialized(session)
                writeJson(
                    output,
                    resourceResponse(
                        message, method,
                        requireCurrentAccess(access),
                    ),
                )
            }

            METHOD_TOOLS_CALL -> {
                requireInitialized(session)
                val toolName = normalizeToolName(message.requireObject(KEY_PARAMS).requireMcpString(KEY_NAME))
                if (toolName in setOf(TOOL_SHELL_STREAM, TOOL_SHELL_STREAM_STOP)) {
                    handleStreamingTool(message, request, session, output, connection, access)
                    return
                }
                val result = callTool(message, request.headers[HEADER_AUTHORIZATION], access)
                writeJson(output, jsonRpcSuccess(message.requireID(), result))
                if (!result.optBoolean(KEY_IS_ERROR)) {
                    val toolName = normalizeToolName(message.getJSONObject(KEY_PARAMS).getString(KEY_NAME))
                    target.responseSent(TOOL_COMMANDS.getValue(toolName), result.getJSONObject(KEY_STRUCTURED_CONTENT))
                }
            }
            else -> writeJson(
                output,
                jsonRpcError(
                    message.opt(KEY_ID) ?: JSONObject.NULL,
                    JSON_RPC_METHOD_NOT_FOUND,
                    MESSAGE_METHOD_NOT_FOUND,
                ),
                statusCode = if (stateless) HTTP_STATUS_NOT_FOUND else HTTP_STATUS_OK,
            )
        }
    }

    private fun handleHttpStream(rawCommand: JSONObject, request: HttpRequest, output: BufferedOutputStream, connection: Socket, access: DikcizRemoteAccess) {
        val requestID = rawCommand.optString(DikcizAutomationControlPlane.KEY_REQUEST_ID)
        try {
            val command = DikcizPermissionRequests.operation(rawCommand)
            val streamAccess = requireCurrentAccess(access)
            if (requestID.length != 36 || runCatching { UUID.fromString(requestID).toString() }.getOrNull() != requestID) {
                throw DikcizAutomationRequestException(DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED, DikcizAutomationControlPlane.MESSAGE_INVALID_REQUEST_ID)
            }
            val stop = command.getString(DikcizAutomationControlPlane.KEY_TYPE) == DikcizShellStreams.TYPE_STOP
            DikcizShellStreams.validate(command, stop, envelope = true)
            val canonical = if (stop) command else DikcizShellRoute.canonicalize(DikcizShellStreams.TYPE_START, command)
            streamAccess
                .requireCommand(command.getString(DikcizAutomationControlPlane.KEY_TYPE), canonical)
            val owner = HTTP_STREAM_OWNER_PREFIX + (request.headers[HEADER_AUTHORIZATION] ?: HTTP_ANONYMOUS_OWNER)
            if (stop) {
                // Stop is its own dispatch through the pipeline,
                // like the websocket path, under a fresh server
                // execution identity.
                DikcizActorPipeline.requireCommand(
                    DikcizActor.token(streamAccess),
                    DikcizShellStreams.TYPE_STOP, command,
                    executionId = DikcizActorPipeline.newExecutionId(),
                )
                writeJson(output, streamEnvelope(requestID, shellStreams.stop(owner, command), false))
                return
            }
            dispatchCommand(DikcizPermissionRequests.command(DikcizShellStreams.TYPE_START, rawCommand), streamAccess)
            val stream = shellStreams.open(
                owner,
                command,
                actor = DikcizActor.token(streamAccess),
                commandType = DikcizShellStreams.TYPE_START,
            )
            val isAuthorized = { streamAccess.isCurrent() }
            streamingSockets.add(connection)
            try {
                writeStreamHeaders(output)
                writeStreamMessage(output, streamEnvelope(requestID, stream.description(), false))
                val completed = stream.consume(
                    isAllowed = { isRunning.get() && isAuthorized() },
                    abortConnection = { DikcizWorkerGuard.closeQuietly(connection) },
                ) { event -> writeStreamMessage(output, streamEnvelope(requestID, event, true)) }
                writeStreamMessage(output, streamEnvelope(requestID, completed, true))
            } finally {
                stream.cancel(DikcizShellStreams.STATE_CANCELLED)
            }
        } catch (exception: DikcizAutomationRequestException) {
            writeJson(output, JSONObject()
                .put(DikcizAutomationControlPlane.KEY_TYPE, DikcizAutomationControlPlane.TYPE_ERROR)
                .put(DikcizAutomationControlPlane.KEY_REQUEST_ID, requestID)
                .put(DikcizAutomationControlPlane.KEY_CODE, exception.code)
                .put(DikcizAutomationControlPlane.KEY_MESSAGE, exception.message)
                .put(DikcizPermissionRequests.KEY_RECOVERY, exception.permissionRequest))
        }
    }

    private fun handleStreamingTool(message: JSONObject, request: HttpRequest, session: McpSession, output: BufferedOutputStream, connection: Socket, access: DikcizRemoteAccess) {
        val requestID = message.requireID()
        val params = message.requireObject(KEY_PARAMS)
        val stop = normalizeToolName(params.getString(KEY_NAME)) == TOOL_SHELL_STREAM_STOP
        val rawArguments = params.optJSONObject(KEY_ARGUMENTS) ?: JSONObject()
        rawArguments.remove(DikcizSlimAck.KEY_ACK)
        // Streams return events, not a result document:
        // _fields is stripped and not applied there.
        rawArguments.remove(DikcizFieldProjection.KEY_FIELDS)
        val sessionID = request.headers[HEADER_MCP_SESSION_ID]
        val owner = if (sessionID != null) MCP_STREAM_OWNER_PREFIX + sessionID
            else HTTP_STREAM_OWNER_PREFIX + (request.headers[HEADER_AUTHORIZATION] ?: HTTP_ANONYMOUS_OWNER)
        try {
            val arguments = DikcizPermissionRequests.operation(rawArguments)
            val streamAccess = requireCurrentAccess(access)
            DikcizShellStreams.validate(arguments, stop)
            val canonical = if (stop) arguments else DikcizShellRoute.canonicalize(DikcizShellStreams.TYPE_START, arguments)
            streamAccess
                .requireCommand(if (stop) DikcizShellStreams.TYPE_STOP else DikcizShellStreams.TYPE_START, canonical)
            if (stop) {
                DikcizActorPipeline.requireCommand(
                    DikcizActor.token(streamAccess),
                    DikcizShellStreams.TYPE_STOP, arguments,
                    executionId = DikcizActorPipeline.newExecutionId(),
                )
                writeJson(output, jsonRpcSuccess(requestID, toolSuccess(shellStreams.stop(owner, arguments))))
                return
            }
            val level = params.optJSONObject(KEY_META)?.optString(KEY_META_LOG_LEVEL)
            if (level !in STREAM_LOG_LEVELS) {
                throw DikcizAutomationRequestException(DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED, MESSAGE_STREAM_LOG_OPT_IN)
            }
            dispatchCommand(DikcizPermissionRequests.command(DikcizShellStreams.TYPE_START, rawArguments), streamAccess)
            val stream = shellStreams.open(
                owner,
                arguments,
                actor = DikcizActor.token(streamAccess),
                commandType = DikcizShellStreams.TYPE_START,
            )
            val isAuthorized = { streamAccess.isCurrent() }
            streamingSockets.add(connection)
            try {
                writeStreamHeaders(output)
                writeStreamMessage(output, streamNotification(stream.description()))
                val completed = stream.consume(
                    isAllowed = {
                        session.touch()
                        isRunning.get() && (sessionID == null || sessions[sessionID] === session) && isAuthorized()
                    },
                    abortConnection = { DikcizWorkerGuard.closeQuietly(connection) },
                ) { event ->
                    if (event.getString(DikcizShellStreams.KEY_EVENT) == DikcizShellStreams.EVENT_HEARTBEAT) {
                        writeStreamHeartbeat(output)
                    } else {
                        writeStreamMessage(output, streamNotification(event))
                    }
                }
                val result = toolSuccess(completed)
                val state = completed.getString(DikcizShellStreams.KEY_STATE)
                val isError = state !in STREAM_SUCCESS_STATES
                result.put(KEY_IS_ERROR, isError)
                if (isError) {
                    result.getJSONArray(KEY_CONTENT).getJSONObject(0)
                        .put(KEY_TEXT, MESSAGE_STREAM_FAILED + completed.optString(DikcizAutomationControlPlane.KEY_CODE, state))
                }
                writeStreamMessage(output, jsonRpcSuccess(requestID, result))
            } finally {
                stream.cancel(DikcizShellStreams.STATE_CANCELLED)
            }
        } catch (exception: DikcizAutomationRequestException) {
            writeJson(output, jsonRpcSuccess(requestID, toolFailure(exception.message.orEmpty(), exception.code, exception.permissionRequest)))
        }
    }

    private fun streamEnvelope(requestID: String, event: JSONObject, isEvent: Boolean): JSONObject = JSONObject()
        .put(DikcizAutomationControlPlane.KEY_TYPE, if (isEvent) DikcizShellStreams.TYPE_EVENT else DikcizAutomationControlPlane.TYPE_RESULT)
        .put(DikcizAutomationControlPlane.KEY_REQUEST_ID, requestID)
        .put(DikcizAutomationControlPlane.KEY_RESULT, event)

    private fun streamNotification(event: JSONObject): JSONObject = JSONObject()
        .put(KEY_JSON_RPC, JSON_RPC_VERSION)
        .put(KEY_METHOD, METHOD_LOG_MESSAGE)
        .put(KEY_PARAMS, JSONObject().put(KEY_LEVEL, STREAM_LOG_LEVEL).put(KEY_LOGGER, STREAM_LOGGER).put(KEY_DATA, event))

    private fun writeStreamHeaders(output: BufferedOutputStream) {
        val headers = "HTTP/1.1 200 OK\r\nContent-Type: text/event-stream; charset=utf-8\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        output.write(headers.toByteArray(StandardCharsets.US_ASCII))
        output.flush()
    }

    private fun writeStreamMessage(output: BufferedOutputStream, document: JSONObject) {
        synchronized(output) {
            output.write(("event: message\ndata: " + document.toString() + "\n\n").toByteArray(StandardCharsets.UTF_8))
            output.flush()
        }
    }

    private fun writeStreamHeartbeat(output: BufferedOutputStream) {
        synchronized(output) {
            output.write(STREAM_HEARTBEAT.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
        }
    }

    private fun initialize(message: JSONObject, headers: Map<String, String>, output: BufferedOutputStream, access: DikcizRemoteAccess) {
        if (headers.containsKey(HEADER_MCP_SESSION_ID)) {
            throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_UNEXPECTED_SESSION, MESSAGE_UNEXPECTED_SESSION)
        }
        val requestID = message.requireID()
        val params = message.requireObject(KEY_PARAMS)
        val protocolVersion = params.requireMcpString(KEY_PROTOCOL_VERSION)
        params.requireObject(KEY_CAPABILITIES)
        val clientInfo = params.requireObject(KEY_CLIENT_INFO)
        clientInfo.requireMcpString(KEY_NAME)
        clientInfo.requireMcpString(KEY_VERSION)
        val negotiatedVersion = if (protocolVersion == PROTOCOL_VERSION || protocolVersion in LEGACY_PROTOCOL_VERSIONS) protocolVersion
            else LEGACY_PROTOCOL_VERSIONS.first()
        cleanExpiredSessions()
        if (sessions.size >= MAXIMUM_SESSION_COUNT) {
            // Reap before refusing (P-3): evict the oldest
            // session idle past the eviction floor instead of
            // 429ing a live client behind leaked sessions.
            // Recently-active sessions are never evicted; if
            // none is eligible the 429 stands.
            val candidate = evictionCandidate(
                sessions.entries.map { entry ->
                    SessionSnapshot(
                        entry.key,
                        entry.value.isInitialized.get(),
                        entry.value.lastTouched.get(),
                    )
                },
                System.currentTimeMillis(),
            )
            val evicted = candidate?.let { id ->
                sessions.remove(id)?.also {
                    shellStreams.closeOwner(
                        MCP_STREAM_OWNER_PREFIX + id,
                    )
                    evictedSessionCount.incrementAndGet()
                    logger.info(EVENT_MCP_SESSION_EVICTED)
                }
            }
            if (evicted == null) {
                throw McpHttpException(HTTP_STATUS_TOO_MANY_REQUESTS, REASON_SESSION_LIMIT, MESSAGE_SESSION_LIMIT)
            }
        }
        val sessionID = UUID.randomUUID().toString()
        sessions[sessionID] = McpSession(negotiatedVersion, access.id)
        publishSessionStats()
        logger.info(EVENT_MCP_SESSION_CREATED)
        val result = JSONObject()
            .put(KEY_PROTOCOL_VERSION, negotiatedVersion)
            .put(KEY_CAPABILITIES, JSONObject()
                .put(KEY_TOOLS, JSONObject().put(KEY_LIST_CHANGED, false))
                .put(DikcizMcpResources.KEY_RESOURCES, JSONObject()))
            .put(KEY_INSTRUCTIONS, DikcizMcpResources.INSTRUCTIONS)
            .put(KEY_SERVER_INFO, JSONObject().put(KEY_NAME, SERVER_NAME).put(KEY_VERSION, serverVersion))
            .put(KEY_RESULT_TYPE, RESULT_TYPE_COMPLETE)
        try {
            writeJson(
                output,
                jsonRpcSuccess(requestID, result),
                mapOf(HEADER_MCP_SESSION_ID_RESPONSE to sessionID),
            )
        } catch (exception: IOException) {
            // Client never learned the session ID; do not leak it
            // until expiry.
            sessions.remove(sessionID)
            throw exception
        }
    }

    private fun resourceResponse(
        message: JSONObject,
        method: String,
        access: DikcizRemoteAccess,
    ): JSONObject {
        val requestID = message.requireID()
        val params = message.requireObject(KEY_PARAMS)
        return try {
            val result = when (method) {
                DikcizMcpResources.METHOD_LIST ->
                    resourceProvider.list(params, access)
                DikcizMcpResources.METHOD_READ ->
                    resourceProvider.read(params, access, serverVersion)
                else -> resourceProvider.templates(params, access)
            }
            logger.debug(EVENT_MCP_RESOURCE_COMPLETED, mapOf(FIELD_RESOURCE_METHOD to method))
            jsonRpcSuccess(requestID, result)
        } catch (exception: DikcizMcpResourceException) {
            logger.warn(EVENT_MCP_RESOURCE_REJECTED, mapOf(FIELD_RESOURCE_METHOD to method))
            jsonRpcError(requestID, DikcizMcpResources.JSON_RPC_INVALID_PARAMS, exception.message.orEmpty()).apply {
                exception.uri?.let { uri ->
                    getJSONObject(KEY_ERROR).put(KEY_DATA, JSONObject().put(DikcizMcpResources.KEY_URI, uri))
                }
            }
        } catch (ignored: DikcizAutomationRequestException) {
            // Revoked between the gate check and the resource read:
            // fail closed as unauthorized, never a 500.
            jsonRpcError(
                requestID, DikcizMcpResources.JSON_RPC_INVALID_PARAMS,
                DikcizMcpResources.MESSAGE_UNAUTHORIZED,
            )
        } catch (exception: IOException) {
            resourceFailure(requestID, method, exception)
        } catch (exception: IllegalStateException) {
            resourceFailure(requestID, method, exception)
        }
    }

    private fun resourceFailure(requestID: Any, method: String, exception: Exception): JSONObject {
        logger.error(EVENT_MCP_RESOURCE_FAILED, mapOf(FIELD_RESOURCE_METHOD to method, FIELD_ERROR_CLASS to exception.javaClass.simpleName))
        return jsonRpcError(requestID, JSON_RPC_INTERNAL_ERROR, MESSAGE_RESOURCE_FAILED)
    }

    private fun toolsListResult(readOnly: Boolean = false, access: DikcizRemoteAccess? = null): JSONObject =
        DikcizRemotePolicy.filterCatalogue(toolCatalogue(readOnly), access)

    /**
     * Standard MCP tools/list cursor pagination (T2-1, v4 B6):
     * omitting cursor returns the full actor-filtered list
     * (backwards compatible); cursor "tools1:<offset>" pages at
     * TOOLS_PAGE_SIZE with nextCursor until exhausted. Strict
     * validation: non-string/oversized/non-canonical/negative/
     * out-of-range cursors and any other param (including the
     * nonstandard pageSize) are JSON-RPC -32602.
     */
    private fun toolsListResponse(
        message: JSONObject,
        access: DikcizRemoteAccess,
    ): JSONObject {
        val requestID = message.requireID()
        // Non-object params are invalid (-32602), not "no cursor"
        // (review N-3); omitted params remain the full list.
        if (message.has(KEY_PARAMS) &&
            message.optJSONObject(KEY_PARAMS) == null
        ) {
            return jsonRpcError(
                requestID, DikcizMcpResources.JSON_RPC_INVALID_PARAMS,
                "tools/list parameters must be an object",
            )
        }
        val params = message.optJSONObject(KEY_PARAMS) ?: JSONObject()
        val unknown = params.keys().asSequence()
            .filter { it != KEY_META && it != KEY_CURSOR }.toList()
        if (unknown.isNotEmpty()) {
            return jsonRpcError(
                requestID, DikcizMcpResources.JSON_RPC_INVALID_PARAMS,
                "tools/list parameters contain an unsupported field",
            )
        }
        val document = toolsListResult(access = access)
        if (!params.has(KEY_CURSOR)) {
            return jsonRpcSuccess(requestID, document)
        }
        return try {
            jsonRpcSuccess(
                requestID,
                paginateTools(document, params.opt(KEY_CURSOR)),
            )
        } catch (exception: IllegalArgumentException) {
            jsonRpcError(
                requestID, DikcizMcpResources.JSON_RPC_INVALID_PARAMS,
                exception.message.orEmpty(),
            )
        }
    }

    // detekt: boundary - any tool failure is logged by class and converted to an internal-error tool failure; typed rejections handled above
    @Suppress("TooGenericExceptionCaught")
    private fun callTool(message: JSONObject, authorization: String?, access: DikcizRemoteAccess, readOnly: Boolean = false, remote: Boolean = true): JSONObject {
        val params = message.requireObject(KEY_PARAMS)
        val toolName = normalizeToolName(params.requireMcpString(KEY_NAME))
        val commandType = TOOL_COMMANDS[toolName]
            ?: throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_UNKNOWN_TOOL, MESSAGE_UNKNOWN_TOOL)
        val rawArguments = params.optJSONObject(KEY_ARGUMENTS) ?: JSONObject()
        val slimAck = rawArguments.optBoolean(DikcizSlimAck.KEY_ACK)
        rawArguments.remove(DikcizSlimAck.KEY_ACK)
        val projectionFields = try {
            DikcizFieldProjection.parse(
                rawArguments.opt(
                    DikcizFieldProjection.KEY_FIELDS,
                ),
            )
        } catch (exception: IllegalArgumentException) {
            return toolFailure(
                exception.message ?: "invalid _fields",
                DikcizAutomationControlPlane
                    .ERROR_VALIDATION_FAILED,
            )
        }
        rawArguments.remove(DikcizFieldProjection.KEY_FIELDS)
        try {
            if (rawArguments.has(DikcizAutomationControlPlane.KEY_TYPE) ||
                rawArguments.has(DikcizAutomationControlPlane.KEY_REQUEST_ID)
            ) {
                throw DikcizAutomationRequestException(
                    DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                    DikcizAutomationControlPlane.MESSAGE_UNEXPECTED_FIELD,
                )
            }
            logger.debug(EVENT_MCP_TOOL_RECEIVED, mapOf(FIELD_TOOL_NAME to toolName))
            val command = JSONObject(rawArguments.toString())
                .put(DikcizAutomationControlPlane.KEY_TYPE, commandType)
                .put(DikcizAutomationControlPlane.KEY_REQUEST_ID, UUID.randomUUID().toString())
            val response = JSONObject(executeHttpCommand(command, authorization, readOnly, remote, access))
            if (response.optString(DikcizAutomationControlPlane.KEY_TYPE) == DikcizAutomationControlPlane.TYPE_ERROR) {
                return toolFailure(
                    response.getString(DikcizAutomationControlPlane.KEY_MESSAGE),
                    response.getString(DikcizAutomationControlPlane.KEY_CODE),
                    response.optJSONObject(DikcizPermissionRequests.KEY_RECOVERY),
                )
            }
            val result = response.getJSONObject(DikcizAutomationControlPlane.KEY_RESULT)
            logger.debug(EVENT_MCP_TOOL_COMPLETED, mapOf(FIELD_TOOL_NAME to toolName))
            // Projection after dispatch (grant + result
            // filtering already applied): it can only remove
            // fields, never widen what the caller may see.
            // _fields takes precedence over _ack.
            return toolSuccess(
                when {
                    projectionFields != null ->
                        DikcizFieldProjection.project(
                            result, projectionFields,
                        )
                    slimAck -> DikcizSlimAck.slim(result)
                    else -> result
                },
            )
        } catch (exception: DikcizAutomationRequestException) {
            logger.warn(
                EVENT_MCP_TOOL_REJECTED,
                mapOf(FIELD_TOOL_NAME to toolName, FIELD_REASON to exception.code),
            )
            return toolFailure(exception.message.orEmpty(), exception.code, exception.permissionRequest)
        } catch (exception: Exception) {
            logger.error(
                EVENT_MCP_TOOL_FAILED,
                mapOf(FIELD_TOOL_NAME to toolName, FIELD_ERROR_CLASS to exception::class.java.simpleName),
            )
            return toolFailure(MESSAGE_INTERNAL_ERROR)
        }
    }

    private fun toolSuccess(result: JSONObject): JSONObject {
        val content = JSONArray()
        val structuredContent = JSONObject(result.toString())
        val pngBase64 = structuredContent.optString(KEY_PNG_BASE_64)
        if (pngBase64.isNotBlank()) {
            content.put(
                JSONObject()
                    .put(KEY_TYPE, CONTENT_TYPE_IMAGE)
                    .put(KEY_DATA, pngBase64)
                    .put(KEY_MIME_TYPE, MIME_TYPE_PNG),
            )
        }
        val resultMessage = if (result.has(DikcizPermissionRequests.KEY_REQUIREMENT)) {
            result.optString(DikcizPermissionRequests.KEY_INSTRUCTIONS, MESSAGE_TOOL_COMPLETED)
        } else MESSAGE_TOOL_COMPLETED
        content.put(JSONObject().put(KEY_TYPE, CONTENT_TYPE_TEXT).put(KEY_TEXT, resultMessage))
        return JSONObject()
            .put(KEY_RESULT_TYPE, RESULT_TYPE_COMPLETE)
            .put(KEY_CONTENT, content)
            .put(KEY_STRUCTURED_CONTENT, structuredContent)
            .put(KEY_IS_ERROR, false)
    }

    /**
     * A failed tool result. The typed [code] is carried in structured content so an MCP
     * client sees the same finite failure value the WebSocket plane returns.
     */
    private fun toolFailure(
        message: String,
        code: String? = null,
        permissionRequest: JSONObject? = null,
    ): JSONObject {
        val instructions = permissionRequest?.optString(DikcizPermissionRequests.KEY_INSTRUCTIONS)
        val text = if (instructions == null) message else "$message $instructions"
        return JSONObject()
            .put(KEY_RESULT_TYPE, RESULT_TYPE_COMPLETE)
            .put(KEY_CONTENT, JSONArray().put(JSONObject().put(KEY_TYPE, CONTENT_TYPE_TEXT).put(KEY_TEXT, text)))
            .put(
                KEY_STRUCTURED_CONTENT,
                JSONObject()
                    .put(DikcizPermissionRequests.KEY_RECOVERY, permissionRequest)
                    .put(DikcizAutomationControlPlane.KEY_CODE, code ?: JSONObject.NULL)
                    .put(DikcizAutomationControlPlane.KEY_MESSAGE, message),
            )
            .put(KEY_IS_ERROR, true)
    }

    // Stream-start dispatch only: both callers pass
    // DikcizShellStreams.TYPE_START. Ordinary tool commands
    // (including waitFor and the remote-auth types) route
    // through executeHttpCommand into the automation plane,
    // which owns those branches; do not re-add copies here.
    private fun dispatchCommand(
        command: DikcizAutomationCommand,
        access: DikcizRemoteAccess,
    ): JSONObject {
        val canonical = if (command.type in DikcizShellRoute.SHELL_TYPES) {
            DikcizShellRoute.canonicalize(command.type, command.request)
        } else {
            command.request
        }
        access.requireCommand(command.type, canonical)
        val actor = DikcizActor.token(access)
        // Full pipeline (grant + safe mode + policy), not only the
        // remote-grant check above, under the command's
        // server-generated execution identity minted at dispatch
        // entry; handler re-checks carry the same identity.
        DikcizActorPipeline.requireCommand(
            actor, command.type, command.request,
            executionId = command.executionId,
        )
        DikcizPowerMode.requireAllows(command.type)
        val effective = command.copy(access = access, actor = actor)
        val result = if (target.requiresMainThread(effective)) {
            callOnMain { DikcizActorContext.withActor(actor) { target.execute(effective) } }
        } else {
            DikcizActorContext.withActor(actor) { target.execute(effective) }
        }
        return target.completeResult(result)
    }

    private fun validatePostHeaders(headers: Map<String, String>) {
        if (!headers[HEADER_CONTENT_TYPE].orEmpty().startsWith(MIME_TYPE_JSON)) {
            throw McpHttpException(HTTP_STATUS_UNSUPPORTED_MEDIA_TYPE, REASON_CONTENT_TYPE, MESSAGE_CONTENT_TYPE)
        }
        val accepts = headers[HEADER_ACCEPT].orEmpty()
        if (!accepts.contains(MIME_TYPE_JSON) || !accepts.contains(MIME_TYPE_EVENT_STREAM)) {
            throw McpHttpException(HTTP_STATUS_NOT_ACCEPTABLE, REASON_ACCEPT, MESSAGE_ACCEPT)
        }
    }

    private fun validateOrigin(headers: Map<String, String>) {
        val origin = headers[HEADER_ORIGIN] ?: return
        if (DikcizAutomationControlPlane.LOCAL_ORIGIN_PATTERN.matches(origin)) {
            return
        }
        throw McpHttpException(HTTP_STATUS_FORBIDDEN, REASON_ORIGIN, MESSAGE_ORIGIN)
    }

    /**
     * The gate already resolved this request's credential once;
     * where the old code resolved it again before use, re-check
     * currency instead. Revocation/rotation/pausing between the
     * gate and here still fails closed with the same 401.
     */
    private fun requireCurrentAccess(access: DikcizRemoteAccess): DikcizRemoteAccess {
        if (!access.isCurrent()) {
            DikcizAudit.noteUnauthenticated("mcp")
            throw McpHttpException(HTTP_STATUS_UNAUTHORIZED, REASON_AUTHORIZATION, MESSAGE_REMOTE_AUTH_REQUIRED, REMOTE_AUTH_CHALLENGE_HEADER)
        }
        return access
    }

    private fun validateRemoteAuthorization(
        headers: Map<String, String>,
        sourceAddress: String? = null,
    ): DikcizRemoteAccess =
        authGate.resolve(headers[HEADER_AUTHORIZATION], sourceAddress)
            ?: run {
                DikcizAudit.noteUnauthenticated("mcp")
                throw McpHttpException(
                    HTTP_STATUS_UNAUTHORIZED,
                    REASON_AUTHORIZATION,
                    MESSAGE_REMOTE_AUTH_REQUIRED,
                    REMOTE_AUTH_CHALLENGE_HEADER,
                )
            }

    private fun requireSession(headers: Map<String, String>, access: DikcizRemoteAccess): McpSession {
        cleanExpiredSessions()
        val sessionID = headers[HEADER_MCP_SESSION_ID]
            ?: throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_SESSION_REQUIRED, MESSAGE_SESSION_REQUIRED)
        val session = sessions[sessionID]
            ?: throw McpHttpException(HTTP_STATUS_NOT_FOUND, REASON_UNKNOWN_SESSION, MESSAGE_UNKNOWN_SESSION)
        // Identity binding plus currency: a credential revoked
        // or rotated since the gate (or since initialize) gets
        // the same unknown-session answer a fresh resolve
        // returning null produced before.
        if (session.identity != access.id || !access.isCurrent()) {
            throw McpHttpException(HTTP_STATUS_NOT_FOUND, REASON_UNKNOWN_SESSION, MESSAGE_UNKNOWN_SESSION)
        }
        return session
    }

    private fun requireInitialized(session: McpSession) {
        if (!session.isInitialized.get()) {
            throw McpHttpException(
                HTTP_STATUS_BAD_REQUEST,
                REASON_INITIALIZATION_REQUIRED,
                MESSAGE_INITIALIZATION_REQUIRED,
            )
        }
    }

    private fun validateProtocolVersion(
        message: JSONObject,
        headers: Map<String, String>,
        session: McpSession,
    ) {
        val headerVersion = headers[HEADER_MCP_PROTOCOL_VERSION]
        if (headerVersion != session.protocolVersion) {
            throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_PROTOCOL_MISMATCH, MESSAGE_PROTOCOL_MISMATCH)
        }
        if (!message.has(KEY_ID) || session.protocolVersion in LEGACY_PROTOCOL_VERSIONS) {
            return
        }
        val params = message.optJSONObject(KEY_PARAMS) ?: JSONObject()
        val meta = params.optJSONObject(KEY_META)
            ?: throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_PROTOCOL_MISMATCH, MESSAGE_PROTOCOL_MISMATCH)
        if (meta.optString(KEY_META_PROTOCOL_VERSION) != session.protocolVersion) {
            throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_PROTOCOL_MISMATCH, MESSAGE_PROTOCOL_MISMATCH)
        }
        meta.requireObject(KEY_META_CLIENT_CAPABILITIES)
    }

    private fun discovery(access: DikcizRemoteAccess): JSONObject {
        val document = JSONObject()
            .put("supportedVersions", JSONArray(listOf(PROTOCOL_VERSION) + LEGACY_PROTOCOL_VERSIONS))
            .put(KEY_CAPABILITIES, JSONObject().put(KEY_TOOLS, JSONObject()).put(DikcizMcpResources.KEY_RESOURCES, JSONObject()))
            .put(KEY_INSTRUCTIONS, DikcizMcpResources.INSTRUCTIONS)
        // Named grants ride server/discover for the owner only
        // (v4 B5) -- never every tools/list, never scoped tokens.
        if (access.isOwner) {
            access.requireCurrent()
            document
                .put("namedGrants", DikcizRemotePolicy.namedGrants())
                .put("baseTools", DikcizRemotePolicy.baseTools())
        }
        return document
    }

    private fun validateModernRequest(message: JSONObject, headers: Map<String, String>, output: BufferedOutputStream): Boolean {
        val id = message.opt(KEY_ID) ?: JSONObject.NULL
        val params = message.optJSONObject(KEY_PARAMS) ?: JSONObject()
        val meta = params.optJSONObject(KEY_META) ?: JSONObject()
        val requested = meta.opt(KEY_META_PROTOCOL_VERSION)
        fun reject(code: Int, text: String, data: JSONObject? = null): Boolean {
            val response = jsonRpcError(id, code, text)
            data?.let { response.getJSONObject(KEY_ERROR).put(KEY_DATA, it) }
            writeJson(output, response, statusCode = HTTP_STATUS_BAD_REQUEST)
            return false
        }
        if (requested !is String || requested != headers[HEADER_MCP_PROTOCOL_VERSION]) {
            return reject(JSON_RPC_HEADER_MISMATCH, "Protocol header and request metadata must agree")
        }
        if (requested != PROTOCOL_VERSION) {
            return reject(JSON_RPC_UNSUPPORTED_VERSION, "Unsupported protocol version", JSONObject()
                .put("requested", requested).put("supported", JSONArray(listOf(PROTOCOL_VERSION) + LEGACY_PROTOCOL_VERSIONS)))
        }
        if (headers[HEADER_MCP_METHOD] != message.optString(KEY_METHOD)) {
            return reject(JSON_RPC_HEADER_MISMATCH, "Mcp-Method header must match the request method")
        }
        if (meta.opt(KEY_META_CLIENT_CAPABILITIES) !is JSONObject) {
            return reject(JSON_RPC_INVALID_REQUEST, "Request metadata must include clientCapabilities")
        }
        val nameKey = when (message.optString(KEY_METHOD)) {
            METHOD_TOOLS_CALL, "prompts/get" -> KEY_NAME
            DikcizMcpResources.METHOD_READ -> DikcizMcpResources.KEY_URI
            else -> null
        }
        if (nameKey != null) {
            val bodyName = params.opt(nameKey)
            val headerName = headers[HEADER_MCP_NAME]
            if (bodyName !is String || headerName == null) return reject(JSON_RPC_HEADER_MISMATCH, "Mcp-Name header is required")
            val decoded = if (headerName.startsWith(HEADER_BASE64_PREFIX) && headerName.endsWith(HEADER_BASE64_SUFFIX)) {
                try {
                    val bytes = Base64.getDecoder().decode(headerName.removePrefix(HEADER_BASE64_PREFIX).removeSuffix(HEADER_BASE64_SUFFIX))
                    StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                } catch (ignored: IllegalArgumentException) { return reject(JSON_RPC_HEADER_MISMATCH, "Invalid encoded Mcp-Name header") }
                  catch (ignored: java.nio.charset.CharacterCodingException) { return reject(JSON_RPC_HEADER_MISMATCH, "Invalid UTF-8 Mcp-Name header") }
            } else headerName
            if (decoded != bodyName) return reject(JSON_RPC_HEADER_MISMATCH, "Mcp-Name header must match the request body")
        }
        return true
    }

    private fun cleanExpiredSessions(
        now: Long = System.currentTimeMillis(),
    ) {
        sessions.entries.forEach { entry ->
            if (sessionExpired(
                    entry.value.isInitialized.get(),
                    entry.value.lastTouched.get(),
                    now,
                )
            ) {
                if (sessions.remove(entry.key, entry.value)) {
                    shellStreams.closeOwner(
                        MCP_STREAM_OWNER_PREFIX + entry.key,
                    )
                    expiredSessionCount.incrementAndGet()
                }
            }
        }
        publishSessionStats(now)
    }

    /**
     * Session hygiene snapshot for controlStatus: counts and
     * ages only, never session ids or identities.
     */
    private fun publishSessionStats(
        now: Long = System.currentTimeMillis(),
    ) {
        val values = sessions.values.toList()
        lastSessionStats = JSONObject()
            .put("active", values.size)
            .put(
                "initialized",
                values.count { it.isInitialized.get() },
            )
            .put(
                "uninitialized",
                values.count { !it.isInitialized.get() },
            )
            .put("cap", MAXIMUM_SESSION_COUNT)
            .put(
                "oldestIdleMs",
                values.maxOfOrNull {
                    now - it.lastTouched.get()
                } ?: 0,
            )
            .put("evictions", evictedSessionCount.get())
            .put("expired", expiredSessionCount.get())
            .put(
                "initializedTtlMs",
                SESSION_TIMEOUT_MILLISECONDS,
            )
            .put(
                "uninitializedTtlMs",
                UNINITIALIZED_SESSION_TIMEOUT_MILLISECONDS,
            )
            .put("gzipResponses", true)
    }

    private fun readRequest(input: BufferedInputStream): HttpRequest {
        val headerBytes = readHeaders(input)
        val lines = String(headerBytes, StandardCharsets.US_ASCII)
            .removeSuffix(HTTP_HEADER_ENDING)
            .split(HTTP_LINE_SEPARATOR)
        val requestLine = lines.firstOrNull()?.split(SPACE, limit = HTTP_REQUEST_LINE_PARTS)
            ?: throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_REQUEST_LINE, MESSAGE_REQUEST_LINE)
        if (requestLine.size != HTTP_REQUEST_LINE_PARTS || requestLine[HTTP_VERSION_INDEX] != HTTP_VERSION) {
            throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_REQUEST_LINE, MESSAGE_REQUEST_LINE)
        }
        val headers = parseHeaders(lines.drop(FIRST_HEADER_LINE_INDEX))
        val contentLength = headers[HEADER_CONTENT_LENGTH]?.toIntOrNull() ?: ZERO_BYTES
        if (contentLength !in ZERO_BYTES..MAXIMUM_BODY_BYTES) {
            throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_BODY_SIZE, MESSAGE_BODY_SIZE)
        }
        val body = if (contentLength == ZERO_BYTES) ByteArray(ZERO_BYTES) else readExact(input, contentLength)
        return HttpRequest(requestLine[HTTP_METHOD_INDEX], requestLine[HTTP_PATH_INDEX], headers, body)
    }

    private fun readHeaders(input: BufferedInputStream): ByteArray {
        val bytes = ByteArrayOutputStream()
        var matchCount = ZERO_BYTES
        repeat(MAXIMUM_HEADER_BYTES) {
            val value = input.read()
            if (value < ZERO_BYTES) {
                throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_HEADERS, MESSAGE_HEADERS)
            }
            bytes.write(value)
            matchCount = when {
                matchCount == ZERO_BYTES && value == CARRIAGE_RETURN -> ONE_BYTE
                matchCount == ONE_BYTE && value == LINE_FEED -> TWO_BYTES
                matchCount == TWO_BYTES && value == CARRIAGE_RETURN -> THREE_BYTES
                matchCount == THREE_BYTES && value == LINE_FEED -> FOUR_BYTES
                value == CARRIAGE_RETURN -> ONE_BYTE
                else -> ZERO_BYTES
            }
            if (matchCount == HTTP_HEADER_ENDING_BYTES) {
                return bytes.toByteArray()
            }
        }
        throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_HEADERS, MESSAGE_HEADERS)
    }

    private fun parseHeaders(lines: List<String>): Map<String, String> {
        val headers = mutableMapOf<String, String>()
        lines.forEach { line ->
            val separator = line.indexOf(COLON)
            if (separator <= ZERO_BYTES) {
                throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_HEADERS, MESSAGE_HEADERS)
            }
            val key = line.substring(ZERO_BYTES, separator).lowercase()
            val value = line.substring(separator + ONE_BYTE).trim()
            if (headers.put(key, value) != null) {
                if (key == HEADER_AUTHORIZATION) {
                    throw McpHttpException(
                        HTTP_STATUS_UNAUTHORIZED,
                        REASON_AUTHORIZATION,
                        MESSAGE_REMOTE_AUTH_REQUIRED,
                        REMOTE_AUTH_CHALLENGE_HEADER,
                    )
                }
                throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_HEADERS, MESSAGE_HEADERS)
            }
        }
        return headers
    }

    private fun readExact(input: BufferedInputStream, length: Int): ByteArray {
        val bytes = ByteArray(length)
        var offset = ZERO_BYTES
        while (offset < length) {
            val read = input.read(bytes, offset, length - offset)
            if (read < ZERO_BYTES) {
                throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_BODY_SIZE, MESSAGE_BODY_SIZE)
            }
            offset += read
        }
        return bytes
    }

    private fun parseMessage(body: ByteArray): JSONObject {
        if (body.isEmpty()) {
            throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_INVALID_JSON, MESSAGE_INVALID_JSON)
        }
        val message = try {
            JSONObject(String(body, StandardCharsets.UTF_8))
        } catch (exception: JSONException) {
            throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_INVALID_JSON, MESSAGE_INVALID_JSON, cause = exception)
        }
        if (message.optString(KEY_JSON_RPC) != JSON_RPC_VERSION) {
            throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_INVALID_JSON_RPC, MESSAGE_INVALID_JSON_RPC)
        }
        return message
    }

    private fun writeMethodNotAllowed(output: BufferedOutputStream) {
        writeResponse(output, HTTP_STATUS_METHOD_NOT_ALLOWED, null, mapOf(HEADER_ALLOW to ALLOWED_METHODS))
    }

    private fun writeError(
        output: BufferedOutputStream,
        statusCode: Int,
        message: String,
        headers: Map<String, String> = emptyMap(),
    ) {
        writeJson(output, jsonRpcError(JSONObject.NULL, JSON_RPC_INVALID_REQUEST, message), headers, statusCode)
    }

    private fun writeJson(
        output: BufferedOutputStream,
        body: JSONObject,
        headers: Map<String, String> = emptyMap(),
        statusCode: Int = HTTP_STATUS_OK,
    ) {
        writeResponse(output, statusCode, body.toString().toByteArray(StandardCharsets.UTF_8), headers)
    }

    private fun writeResponse(
        output: BufferedOutputStream,
        statusCode: Int,
        body: ByteArray?,
        headers: Map<String, String> = emptyMap(),
    ) {
        val responseHeaders = linkedMapOf(
            HEADER_CONNECTION_RESPONSE to HEADER_CONNECTION_CLOSE,
            HEADER_CACHE_CONTROL to CACHE_CONTROL_NO_STORE,
        )
        // Gzip only when the client asked (Accept-Encoding)
        // and the body is large enough to matter; JSON state
        // and tools/list compress roughly an order of
        // magnitude on slow links. Content-Length is the
        // compressed length; no chunked encoding is introduced.
        val payload = if (body != null &&
            body.size >= GZIP_MINIMUM_BYTES &&
            gzipAccepted.get()
        ) {
            responseHeaders[HEADER_CONTENT_ENCODING_RESPONSE] =
                CONTENT_ENCODING_GZIP
            responseHeaders[HEADER_VARY_RESPONSE] =
                HEADER_ACCEPT_ENCODING_CANONICAL
            gzipBytes(body)
        } else {
            body
        }
        if (payload != null) {
            responseHeaders[HEADER_CONTENT_TYPE_RESPONSE] = "$MIME_TYPE_JSON; charset=utf-8"
            responseHeaders[HEADER_CONTENT_LENGTH_RESPONSE] = payload.size.toString()
        } else {
            responseHeaders[HEADER_CONTENT_LENGTH_RESPONSE] = ZERO_BYTES.toString()
        }
        responseHeaders.putAll(headers)
        val status = HTTP_STATUS_LINES[statusCode] ?: HTTP_STATUS_LINES.getValue(HTTP_STATUS_INTERNAL_SERVER_ERROR)
        val encodedHeaders = buildString {
            append(HTTP_VERSION).append(SPACE).append(status).append(HTTP_LINE_SEPARATOR)
            responseHeaders.forEach { (key, value) -> append(key).append(COLON_SPACE).append(value).append(HTTP_LINE_SEPARATOR) }
            append(HTTP_LINE_SEPARATOR)
        }
        output.write(encodedHeaders.toByteArray(StandardCharsets.US_ASCII))
        payload?.let { output.write(it) }
        output.flush()
    }

    private fun JSONObject.requireObject(key: String): JSONObject {
        return optJSONObject(key) ?: throw McpHttpException(
            HTTP_STATUS_BAD_REQUEST,
            REASON_INVALID_JSON,
            MESSAGE_INVALID_JSON,
        )
    }

    private fun JSONObject.requireMcpString(key: String): String {
        val value = opt(key)
        if (value is String && value.isNotBlank()) {
            return value
        }
        throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_INVALID_JSON, MESSAGE_INVALID_JSON)
    }

    private fun JSONObject.requireID(): Any {
        val value = opt(KEY_ID)
        if (value is String || value is Number) {
            return value
        }
        throw McpHttpException(HTTP_STATUS_BAD_REQUEST, REASON_INVALID_JSON, MESSAGE_INVALID_JSON)
    }

    private fun jsonRpcSuccess(id: Any, result: JSONObject): JSONObject {
        result.put(KEY_RESULT_TYPE, RESULT_TYPE_COMPLETE)
        result.put(KEY_META, (result.optJSONObject(KEY_META) ?: JSONObject()).put(KEY_META_SERVER_INFO,
            JSONObject().put(KEY_NAME, SERVER_NAME).put(KEY_VERSION, serverVersion)))
        if (listOf("tools", "resources", "contents", "resourceTemplates", "supportedVersions").any(result::has)) {
            result.put("ttlMs", 0).put("cacheScope", "private")
        }
        return JSONObject().put(KEY_JSON_RPC, JSON_RPC_VERSION).put(KEY_ID, id).put(KEY_RESULT, result)
    }

    private fun jsonRpcError(id: Any, code: Int, message: String): JSONObject {
        return JSONObject()
            .put(KEY_JSON_RPC, JSON_RPC_VERSION)
            .put(KEY_ID, id)
            .put(KEY_ERROR, JSONObject().put(KEY_CODE, code).put(KEY_MESSAGE, message))
    }

    // detekt: boundary-rethrow - any main-thread failure is captured and rethrown unchanged on the caller thread; Throwable is deliberate
    @Suppress("TooGenericExceptionCaught")
    private fun <T> callOnMain(action: () -> T): T {
        if (mainThread.isOnMainThread()) {
            return action()
        }
        val completion = CountDownLatch(ONE_BYTE)
        var result: T? = null
        var failure: Throwable? = null
        mainThread.post {
            try {
                result = action()
            } catch (exception: Throwable) {
                failure = exception
            } finally {
                completion.countDown()
            }
        }
        if (!completion.await(DikcizAutomationControlPlane.UI_THREAD_TIMEOUT_MILLISECONDS, TimeUnit.MILLISECONDS)) {
            throw DikcizAutomationRequestException(
                DikcizAutomationControlPlane.ERROR_TIMEOUT,
                DikcizAutomationControlPlane.MESSAGE_UI_THREAD_TIMEOUT,
            )
        }
        failure?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private data class HttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    )

    private class McpSession(
        val protocolVersion: String,
        val identity: String? = null,
        val createdAt: Long = System.currentTimeMillis(),
    ) {
        val isInitialized = AtomicBoolean()
        val lastTouched = AtomicLong(createdAt)

        fun touch() {
            lastTouched.set(System.currentTimeMillis())
        }
    }

    private data class ToolDefinition(
        val name: String,
        val title: String,
        val description: String,
        val arguments: List<ToolArgument>,
        val readOnly: Boolean,
        val isDestructive: Boolean = false,
    ) {
        fun toJson(): JSONObject {
            val properties = JSONObject()
            val required = JSONArray()
            arguments.forEach { argument ->
                properties.put(argument.name, argument.toJson())
                if (argument.isRequired) {
                    required.put(argument.name)
                }
            }
            properties.put(
                DikcizSlimAck.KEY_ACK,
                JSONObject()
                    .put(KEY_TYPE, "boolean")
                    .put(KEY_DESCRIPTION, "Slim ack instead of full result; stripped before dispatch.")
                    .put(KEY_SCHEMA_DEFAULT, false),
            )
            properties.put(
                DikcizFieldProjection.KEY_FIELDS,
                DikcizFieldProjection.schema(),
            )
            properties.put(
                DikcizPermissionRequests.KEY_AUTO_REQUEST,
                JSONObject()
                    .put(KEY_TYPE, "boolean")
                    .put(KEY_DESCRIPTION, "Owner permission recovery; never grants or retries.")
                    .put(KEY_SCHEMA_DEFAULT, false),
            )
            val schema = JSONObject()
                .put(KEY_TYPE, SCHEMA_TYPE_OBJECT)
                .put(KEY_PROPERTIES, properties)
                .put(KEY_ADDITIONAL_PROPERTIES, false)
            if (required.length() > ZERO_BYTES) {
                schema.put(KEY_REQUIRED, required)
            }
            return JSONObject()
                .put(KEY_NAME, name)
                .put(KEY_TITLE, title)
                .put(KEY_DESCRIPTION, description)
                .put(KEY_INPUT_SCHEMA, schema)
                .put(
                    KEY_ANNOTATIONS,
                    JSONObject()
                        .put(KEY_READ_ONLY_HINT, readOnly)
                        .put(KEY_DESTRUCTIVE_HINT, isDestructive)
                        .put(KEY_OPEN_WORLD_HINT, false),
                )
        }
    }

    private data class ToolArgument(
        val name: String,
        val description: String,
        val type: String,
        val isRequired: Boolean,
        val minimum: Int? = null,
        val maximum: Int? = null,
        val defaultValue: Int? = null,
        val maximumLength: Int? = null,
        val items: JSONObject? = null,
        val itemCount: IntRange? = null,
        val properties: JSONObject? = null,
    ) {
        fun toJson(): JSONObject {
            val value = JSONObject().put(KEY_TYPE, type).put(KEY_DESCRIPTION, description)
            minimum?.let { value.put(KEY_MINIMUM, it) }
            maximum?.let { value.put(KEY_MAXIMUM, it) }
            defaultValue?.let { value.put(KEY_SCHEMA_DEFAULT, it) }
            maximumLength?.let { value.put(KEY_SCHEMA_MAX_LENGTH, it) }
            items?.let { value.put("items", it) }
            properties?.let {
                value.put(KEY_PROPERTIES, it)
                    .put(KEY_ADDITIONAL_PROPERTIES, false)
            }
            itemCount?.let { value.put("minItems", it.first).put("maxItems", it.last) }
            return value
        }
    }

    private class McpHttpException(
        val statusCode: Int,
        val reason: String,
        message: String,
        val responseHeaders: Map<String, String> = emptyMap(),
        cause: Throwable? = null,
    ) : IllegalArgumentException(message, cause)

    companion object {
        // ---- P-2 gzip / P-3 session hygiene (pure, tested) ----

        const val GZIP_MINIMUM_BYTES = 1_024
        const val UNINITIALIZED_SESSION_TIMEOUT_MILLISECONDS =
            60_000L
        const val SESSION_EVICTION_IDLE_MILLISECONDS =
            2 * 60_000L
        const val EVENT_MCP_SESSION_EVICTED =
            "mcp_session_evicted"

        private val evictedSessionCount = AtomicLong(0)
        private val expiredSessionCount = AtomicLong(0)

        @Volatile
        private var lastSessionStats: JSONObject? = null

        /** Counts/ages only; safe for controlStatus. */
        internal fun sessionStatsJson(): JSONObject =
            lastSessionStats ?: JSONObject()
                .put("active", 0)
                .put("cap", MAXIMUM_SESSION_COUNT)
                .put("evictions", evictedSessionCount.get())
                .put("expired", expiredSessionCount.get())
                .put("gzipResponses", true)

        /**
         * Accept-Encoding parsing: gzip token present with a
         * non-zero q value. `gzip;q=0` is a refusal, and a
         * bare `*` does not opt in (explicit gzip only, so
         * generic clients are never surprised).
         */
        internal fun acceptsGzip(header: String?): Boolean {
            if (header.isNullOrBlank()) return false
            return header.split(',').any { part ->
                val pieces = part.split(';')
                    .map { it.trim() }
                if (!pieces.firstOrNull()
                        .equals("gzip", ignoreCase = true)
                ) {
                    false
                } else {
                    val q = pieces.drop(1).firstOrNull {
                        it.startsWith("q=", ignoreCase = true)
                    }?.substringAfter('=')?.toDoubleOrNull()
                    q == null || q > 0.0
                }
            }
        }

        internal fun gzipBytes(body: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            GZIPOutputStream(out).use { it.write(body) }
            return out.toByteArray()
        }

        /**
         * Never-initialized sessions (initialize without the
         * initialized notification: the classic leak) expire
         * in 60s; initialized sessions keep the 10-minute TTL.
         */
        internal fun sessionExpired(
            initialized: Boolean,
            lastTouched: Long,
            now: Long,
        ): Boolean {
            val ttl = if (initialized) {
                SESSION_TIMEOUT_MILLISECONDS
            } else {
                UNINITIALIZED_SESSION_TIMEOUT_MILLISECONDS
            }
            return now - lastTouched > ttl
        }

        internal data class SessionSnapshot(
            val id: String,
            val initialized: Boolean,
            val lastTouched: Long,
        )

        /**
         * Oldest session eligible for eviction at the cap:
         * idle past the eviction floor (initialized) or past
         * the uninitialized TTL. Null when every session is
         * recently active.
         */
        internal fun evictionCandidate(
            sessions: List<SessionSnapshot>,
            now: Long,
        ): String? = sessions
            .filter { session ->
                val idle = now - session.lastTouched
                if (session.initialized) {
                    idle > SESSION_EVICTION_IDLE_MILLISECONDS
                } else {
                    idle >
                        UNINITIALIZED_SESSION_TIMEOUT_MILLISECONDS
                }
            }
            .minByOrNull { it.lastTouched }?.id

        const val TOOLS_PAGE_SIZE = 40
        private const val TOOLS_CURSOR_PREFIX = "tools1:"
        private const val MAXIMUM_TOOLS_CURSOR_CHARACTERS = 64

        /**
         * One tools/list page from an actor-filtered catalogue
         * document. Throws IllegalArgumentException (mapped to
         * JSON-RPC -32602 by the caller) on any non-canonical,
         * negative or out-of-range cursor.
         */
        internal fun paginateTools(
            document: JSONObject,
            cursor: Any?,
        ): JSONObject {
            val tools = document.getJSONArray(KEY_TOOLS)
            if (cursor !is String ||
                cursor.length > MAXIMUM_TOOLS_CURSOR_CHARACTERS ||
                !cursor.startsWith(TOOLS_CURSOR_PREFIX)
            ) {
                throw IllegalArgumentException("Invalid tools cursor")
            }
            val offset = cursor.removePrefix(TOOLS_CURSOR_PREFIX)
                .toIntOrNull()
            if (offset == null ||
                cursor != TOOLS_CURSOR_PREFIX + offset ||
                offset !in 0..tools.length()
            ) {
                throw IllegalArgumentException("Invalid tools cursor")
            }
            val page = JSONArray()
            val end = minOf(offset + TOOLS_PAGE_SIZE, tools.length())
            for (index in offset until end) {
                page.put(tools.getJSONObject(index))
            }
            val result = JSONObject(document.toString())
                .put(KEY_TOOLS, page)
            if (end < tools.length()) {
                result.put(KEY_NEXT_CURSOR, TOOLS_CURSOR_PREFIX + end)
            } else {
                result.remove(KEY_NEXT_CURSOR)
            }
            return result
        }

        internal fun toolCatalogue(readOnly: Boolean = false, includePermissions: Boolean = true): JSONObject {
            val tools = JSONArray()
            TOOL_DEFINITIONS.filter { !readOnly || it.readOnly }.forEach { definition -> tools.put(definition.toJson()) }
            DikcizNativeCommands.DEFINITIONS.values.filter { !readOnly || it.readOnly }.forEach { definition -> tools.put(definition.toolDocument()) }
            for (index in 0 until tools.length()) {
                val tool = JSONObject(tools.getJSONObject(index).toString())
                DikcizCommandChoices.apply(tool)
                tools.put(index, tool)
            }
            if (includePermissions) {
                for (index in 0 until tools.length()) {
                    val tool = tools.getJSONObject(index)
                    val command = requireNotNull(TOOL_COMMANDS[tool.getString(KEY_NAME)])
                    val meta = JSONObject().put("command", command)
                        .put("operationGrants", DikcizRemoteCapabilities.forCommand(command))
                    // dikciz key kept as a read alias for pre-0.53 clients.
                    tool.put("_meta", JSONObject().put("frecency", meta).put("dikciz", meta))
                }
            }
            if (readOnly) {
                for (index in 0 until tools.length()) {
                    tools.getJSONObject(index).getJSONObject(KEY_INPUT_SCHEMA).getJSONObject(KEY_PROPERTIES)
                        .remove(DikcizPermissionRequests.KEY_AUTO_REQUEST)
                }
            }
            return JSONObject().put(KEY_RESULT_TYPE, RESULT_TYPE_COMPLETE).put(KEY_TOOLS, tools)
        }


        private const val KEY_SCHEMA_DEFAULT = "default"
        private const val KEY_SCHEMA_MAX_LENGTH = "maxLength"
        const val HTTP_COMMAND_PATH = "/v1/automation"
        const val ALLOWED_METHODS = "POST, DELETE"
        const val CACHE_CONTROL_NO_STORE = "no-store"
        const val CARRIAGE_RETURN = 13
        const val COLON = ':'
        const val COLON_SPACE = ": "
        const val CONTENT_TYPE_IMAGE = "image"
        const val CONTENT_TYPE_TEXT = "text"
        const val CONTROL_PORT = DikcizControlPorts.DEFAULT_MCP_PORT
        const val EVENT_MCP_ACCEPT_FAILED = "mcp_accept_failed"
        const val MAXIMUM_ACCEPT_FAILURES = 8
        const val ACCEPT_BACKOFF_BASE_MILLISECONDS = 125L
        const val ACCEPT_BACKOFF_MAX_MILLISECONDS = 5_000L
        const val ACCEPT_BACKOFF_MAX_SHIFT = 5
        const val EVENT_MCP_CONTROL_PLANE_STARTED = "mcp_control_plane_started"
        const val EVENT_MCP_CONTROL_PLANE_START_FAILED = "mcp_control_plane_start_failed"
        const val EVENT_MCP_CONTROL_PLANE_STOPPED = "mcp_control_plane_stopped"
        const val EVENT_MCP_CLIENT_DISCONNECTED = "mcp_client_disconnected"
        const val EVENT_MCP_REQUEST_FAILED = "mcp_request_failed"
        const val EVENT_MCP_WORKER_FAILED = "mcp_worker_failed"
        const val EVENT_MCP_REQUEST_REJECTED = "mcp_request_rejected"
        const val EVENT_MCP_SESSION_CREATED = "mcp_session_created"
        const val EVENT_MCP_SESSION_DELETED = "mcp_session_deleted"
        const val EVENT_MCP_SESSION_INITIALIZED = "mcp_session_initialized"
        const val EVENT_MCP_TOOL_COMPLETED = "mcp_tool_completed"
        const val EVENT_MCP_TOOL_FAILED = "mcp_tool_failed"
        const val EVENT_MCP_TOOL_RECEIVED = "mcp_tool_received"
        const val EVENT_MCP_TOOL_REJECTED = "mcp_tool_rejected"
        const val FIELD_BIND_ADDRESS = "bind_address"
        const val FIELD_ERROR_CLASS = "error_class"
        const val FIELD_PORT = "port"
        const val FIELD_REASON = "reason"
        const val FIELD_STATUS_CODE = "status_code"
        const val FIELD_TOOL_NAME = "tool_name"
        const val FIRST_HEADER_LINE_INDEX = 1
        const val FOUR_BYTES = 4
        const val HEADER_ACCEPT = "accept"
        const val HEADER_ACCEPT_ENCODING = "accept-encoding"
        const val HEADER_ACCEPT_ENCODING_CANONICAL =
            "Accept-Encoding"
        const val HEADER_CONTENT_ENCODING_RESPONSE =
            "Content-Encoding"
        const val HEADER_VARY_RESPONSE = "Vary"
        const val CONTENT_ENCODING_GZIP = "gzip"
        const val HEADER_ALLOW = "Allow"
        const val HEADER_AUTHORIZATION = "authorization"
        const val HEADER_CACHE_CONTROL = "Cache-Control"
        const val HEADER_CONNECTION = "connection"
        const val HEADER_CONNECTION_CLOSE = "close"
        const val HEADER_CONNECTION_RESPONSE = "Connection"
        const val HEADER_CONTENT_LENGTH = "content-length"
        const val HEADER_CONTENT_LENGTH_RESPONSE = "Content-Length"
        const val HEADER_CONTENT_TYPE = "content-type"
        const val HEADER_CONTENT_TYPE_RESPONSE = "Content-Type"
        const val HEADER_MCP_PROTOCOL_VERSION = "mcp-protocol-version"
        const val HEADER_MCP_SESSION_ID = "mcp-session-id"
        const val HEADER_MCP_SESSION_ID_RESPONSE = "MCP-Session-Id"
        const val HEADER_ORIGIN = "origin"
        const val HEADER_RETRY_AFTER_RESPONSE = "Retry-After"
        const val HEADER_WWW_AUTHENTICATE = "WWW-Authenticate"
        const val HTTP_HEADER_ENDING = "\r\n\r\n"
        const val HTTP_HEADER_ENDING_BYTES = 4
        const val HTTP_LINE_SEPARATOR = "\r\n"
        const val HTTP_METHOD_DELETE = "DELETE"
        const val HTTP_METHOD_GET = "GET"
        const val HTTP_METHOD_INDEX = 0
        const val HTTP_METHOD_POST = "POST"
        const val HTTP_PATH_INDEX = 1
        const val HTTP_REQUEST_LINE_PARTS = 3
        const val HTTP_STATUS_ACCEPTED = 202
        const val HTTP_STATUS_BAD_REQUEST = 400
        const val HTTP_STATUS_FORBIDDEN = 403
        const val HTTP_STATUS_INTERNAL_SERVER_ERROR = 500
        const val HTTP_STATUS_METHOD_NOT_ALLOWED = 405
        const val HTTP_STATUS_NOT_ACCEPTABLE = 406
        const val HTTP_STATUS_NOT_FOUND = 404
        const val HTTP_STATUS_NO_CONTENT = 204
        const val HTTP_STATUS_OK = 200
        const val HTTP_STATUS_SERVICE_UNAVAILABLE = 503
        const val HTTP_STATUS_UNAUTHORIZED = 401
        const val HTTP_STATUS_TOO_MANY_REQUESTS = 429
        const val HTTP_STATUS_UNSUPPORTED_MEDIA_TYPE = 415
        val HTTP_STATUS_LINES = mapOf(
            HTTP_STATUS_OK to "200 OK",
            HTTP_STATUS_ACCEPTED to "202 Accepted",
            HTTP_STATUS_NO_CONTENT to "204 No Content",
            HTTP_STATUS_BAD_REQUEST to "400 Bad Request",
            HTTP_STATUS_UNAUTHORIZED to "401 Unauthorized",
            HTTP_STATUS_FORBIDDEN to "403 Forbidden",
            HTTP_STATUS_NOT_FOUND to "404 Not Found",
            HTTP_STATUS_METHOD_NOT_ALLOWED to "405 Method Not Allowed",
            HTTP_STATUS_NOT_ACCEPTABLE to "406 Not Acceptable",
            HTTP_STATUS_UNSUPPORTED_MEDIA_TYPE to "415 Unsupported Media Type",
            HTTP_STATUS_TOO_MANY_REQUESTS to "429 Too Many Requests",
            HTTP_STATUS_INTERNAL_SERVER_ERROR to "500 Internal Server Error",
            HTTP_STATUS_SERVICE_UNAVAILABLE to "503 Service Unavailable",
        )
        const val HTTP_VERSION = "HTTP/1.1"
        const val HTTP_VERSION_INDEX = 2
        private const val JSON_RPC_INTERNAL_ERROR = -32603
        private const val KEY_INSTRUCTIONS = "instructions"
        private const val EVENT_MCP_RESOURCE_COMPLETED = "mcp_resource_completed"
        private const val EVENT_MCP_RESOURCE_REJECTED = "mcp_resource_rejected"
        private const val EVENT_MCP_RESOURCE_FAILED = "mcp_resource_failed"
        private const val FIELD_RESOURCE_METHOD = "resource_method"
        private const val MESSAGE_RESOURCE_FAILED = "Packaged documentation could not be loaded"
        const val JSON_RPC_INVALID_REQUEST = -32600
        const val JSON_RPC_METHOD_NOT_FOUND = -32601
        const val JSON_RPC_VERSION = "2.0"
        const val KEY_ACCEPT = "accept"
        const val KEY_ADDITIONAL_PROPERTIES = "additionalProperties"
        const val KEY_ANNOTATIONS = "annotations"
        const val KEY_ARGUMENTS = "arguments"
        const val KEY_CAPABILITIES = "capabilities"
        const val KEY_CLIENT_INFO = "clientInfo"
        const val KEY_CODE = "code"
        const val KEY_CONTENT = "content"
        const val KEY_DATA = "data"
        const val KEY_DESCRIPTION = "description"
        const val KEY_DESTRUCTIVE_HINT = "destructiveHint"
        const val KEY_ERROR = "error"
        const val KEY_ID = "id"
        const val KEY_INPUT_SCHEMA = "inputSchema"
        const val KEY_IS_ERROR = "isError"
        const val KEY_JSON_RPC = "jsonrpc"
        const val KEY_LIST_CHANGED = "listChanged"
        const val KEY_MESSAGE = "message"
        const val KEY_MAXIMUM = "maximum"
        const val KEY_META = "_meta"
        const val KEY_META_CLIENT_CAPABILITIES = "io.modelcontextprotocol/clientCapabilities"
        const val KEY_META_PROTOCOL_VERSION = "io.modelcontextprotocol/protocolVersion"
        const val KEY_METHOD = "method"
        const val KEY_MIME_TYPE = "mimeType"
        const val KEY_MINIMUM = "minimum"
        const val KEY_NAME = "name"
        const val KEY_OPEN_WORLD_HINT = "openWorldHint"
        const val KEY_PARAMS = "params"
        const val KEY_PNG_BASE_64 = "pngBase64"
        const val KEY_PROPERTIES = "properties"
        const val KEY_PROTOCOL_VERSION = "protocolVersion"
        const val KEY_READ_ONLY_HINT = "readOnlyHint"
        const val KEY_REQUIRED = "required"
        const val KEY_RESULT = "result"
        const val KEY_RESULT_TYPE = "resultType"
        const val KEY_SERVER_INFO = "serverInfo"
        const val KEY_STRUCTURED_CONTENT = "structuredContent"
        const val KEY_TEXT = "text"
        const val KEY_TITLE = "title"
        const val KEY_CURSOR = "cursor"
        const val KEY_NEXT_CURSOR = "nextCursor"
        const val KEY_TOOLS = "tools"
        const val KEY_TYPE = "type"
        const val KEY_VERSION = "version"
        const val LINE_FEED = 10
        const val MAXIMUM_BODY_BYTES = HomeConfigStore.MAXIMUM_CONFIGURATION_DOCUMENT_BYTES
        private const val MAXIMUM_COMMAND_CONNECTION_COUNT = 4
        // Full stream capacity must leave workers available for stop and other commands.
        const val MAXIMUM_CONNECTION_COUNT = MAXIMUM_COMMAND_CONNECTION_COUNT + DikcizShellStreams.MAXIMUM_STREAM_COUNT
        const val WORKER_QUEUE_CAPACITY = MAXIMUM_CONNECTION_COUNT * 2
        private const val REJECTOR_CORE_POOL_SIZE = 1
        private const val REJECTOR_MAX_POOL_SIZE = 2
        private const val REJECTOR_KEEP_ALIVE_SECONDS = 10L
        private const val REJECT_SOCKET_TIMEOUT_MILLISECONDS = 500
        private const val REJECT_DRAIN_TIMEOUT_MILLISECONDS = 100
        private const val REJECT_DRAIN_MAXIMUM_BYTES = 4_096
        private const val REJECT_DRAIN_CHUNK_BYTES = 512
        const val REASON_SERVER_BUSY = "mcp_server_busy"
        const val RETRY_AFTER_BUSY_SECONDS = "1"
        private const val BUSY_RESPONSE_BODY =
            """{"error":"mcp_server_busy","message":"MCP worker pool saturated"}"""
        private val BUSY_RESPONSE_BYTES: ByteArray by lazy {
            val bodyBytes = BUSY_RESPONSE_BODY.toByteArray(StandardCharsets.UTF_8)
            val headers = buildString {
                append(HTTP_VERSION).append(SPACE)
                    .append(HTTP_STATUS_LINES.getValue(HTTP_STATUS_SERVICE_UNAVAILABLE))
                    .append(HTTP_LINE_SEPARATOR)
                append(HEADER_CONTENT_TYPE_RESPONSE).append(COLON_SPACE)
                    .append("$MIME_TYPE_JSON; charset=utf-8").append(HTTP_LINE_SEPARATOR)
                append(HEADER_CONTENT_LENGTH_RESPONSE).append(COLON_SPACE)
                    .append(bodyBytes.size).append(HTTP_LINE_SEPARATOR)
                append(HEADER_CONNECTION_RESPONSE).append(COLON_SPACE)
                    .append(HEADER_CONNECTION_CLOSE).append(HTTP_LINE_SEPARATOR)
                append(HEADER_RETRY_AFTER_RESPONSE).append(COLON_SPACE)
                    .append(RETRY_AFTER_BUSY_SECONDS).append(HTTP_LINE_SEPARATOR)
                append(HEADER_CACHE_CONTROL).append(COLON_SPACE)
                    .append(CACHE_CONTROL_NO_STORE).append(HTTP_LINE_SEPARATOR)
                append(HTTP_LINE_SEPARATOR)
            }
            headers.toByteArray(StandardCharsets.US_ASCII) + bodyBytes
        }

        internal fun createForTest(
            target: DikcizAutomationTarget,
            logger: DikcizLogger,
            authGate: AuthGate,
            executeHttpCommand: (JSONObject, String?, Boolean, Boolean, DikcizRemoteAccess?) -> String,
            serverVersion: String = SERVER_VERSION,
            resourceProvider: ResourceProvider = object : ResourceProvider {
                override fun list(
                    params: JSONObject,
                    access: DikcizRemoteAccess,
                ): JSONObject = JSONObject()
                    .put(KEY_RESULT_TYPE, RESULT_TYPE_COMPLETE)
                    .put(DikcizMcpResources.KEY_RESOURCES, JSONArray())
                override fun read(
                    params: JSONObject,
                    access: DikcizRemoteAccess,
                    serverVersion: String,
                ): JSONObject =
                    throw DikcizMcpResourceException("Resource not found")
                override fun templates(
                    params: JSONObject,
                    access: DikcizRemoteAccess,
                ): JSONObject = JSONObject()
                    .put(KEY_RESULT_TYPE, RESULT_TYPE_COMPLETE)
                    .put("resourceTemplates", JSONArray())
            },
            mainThread: MainThreadDispatcher = object : MainThreadDispatcher {
                override fun isOnMainThread(): Boolean = true
                override fun post(block: () -> Unit) = block()
            },
        ): DikcizMcpControlPlane = DikcizMcpControlPlane(
            mainThread = mainThread,
            target = target,
            logger = logger,
            authGate = authGate,
            executeHttpCommand = executeHttpCommand,
            resourceProvider = resourceProvider,
            serverVersion = serverVersion,
        )
        const val MAXIMUM_HEADER_BYTES = 8_192
        const val MAXIMUM_SESSION_COUNT = 8
        const val MCP_PATH = "/mcp"
        const val MESSAGE_ACCEPT = "Accept must include application/json and text/event-stream"
        const val MESSAGE_BODY_SIZE = "request body exceeds its size limit"
        const val MESSAGE_CONTENT_TYPE = "Content-Type must be application/json"
        const val MESSAGE_HEADERS = "invalid HTTP headers"
        const val MESSAGE_INITIALIZATION_REQUIRED = "send notifications/initialized before calling tools or resources"
        const val MESSAGE_INTERNAL_ERROR = "request could not complete"
        const val MESSAGE_INVALID_JSON = "request body must be a JSON object"
        const val MESSAGE_INVALID_JSON_RPC = "request must use JSON-RPC 2.0"
        const val MESSAGE_INVALID_NOTIFICATION = "notification must not include an ID"
        const val MESSAGE_METHOD_NOT_FOUND = "method is not supported"
        const val MESSAGE_ORIGIN = "Origin is not allowed"
        const val MESSAGE_REMOTE_AUTH_REQUIRED = "a valid remote bearer credential is required"
        const val MESSAGE_PROTOCOL_MISMATCH = "unsupported MCP protocol version"
        const val MESSAGE_REQUEST_LINE = "invalid HTTP request line"
        const val MESSAGE_SESSION_LIMIT = "too many active MCP sessions"
        const val MESSAGE_SESSION_REQUIRED = "MCP-Session-Id is required"
        const val MESSAGE_TOOL_COMPLETED = "tool completed"
        const val MESSAGE_UNEXPECTED_SESSION = "initialization must not include MCP-Session-Id"
        const val MESSAGE_UNKNOWN_PATH = "unknown MCP endpoint"
        const val MESSAGE_UNKNOWN_SESSION = "MCP session was not found"
        const val MESSAGE_UNKNOWN_TOOL = "tool was not found"
        const val MIME_TYPE_EVENT_STREAM = "text/event-stream"
        const val MIME_TYPE_JSON = "application/json"
        const val MIME_TYPE_PNG = "image/png"
        const val METHOD_INITIALIZE = "initialize"
        const val METHOD_INITIALIZED = "notifications/initialized"
        const val METHOD_TOOLS_CALL = "tools/call"
        const val METHOD_TOOLS_LIST = "tools/list"
        const val ONE_BYTE = 1
        const val TOOL_SHELL_STREAM = "frecency_shell_stream"
        const val TOOL_SHELL_STREAM_STOP = "frecency_shell_stream_stop"
        private const val KEY_META_LOG_LEVEL = "io.modelcontextprotocol/logLevel"
        private const val KEY_LEVEL = "level"
        private const val KEY_LOGGER = "logger"
        private const val METHOD_LOG_MESSAGE = "notifications/message"
        private const val STREAM_LOG_LEVEL = "info"
        private const val STREAM_LOGGER = "dikciz.shell"
        private const val STREAM_HEARTBEAT = ": keepalive\n\n"
        private const val MESSAGE_STREAM_FAILED = "Shell stream stopped: "
        private const val MESSAGE_STREAM_LOG_OPT_IN = "shell streaming requires params._meta io.modelcontextprotocol/logLevel set to info or debug"
        private const val MCP_STREAM_OWNER_PREFIX = "mcp:"
        private const val HTTP_STREAM_OWNER_PREFIX = "http:"
        private const val HTTP_ANONYMOUS_OWNER = "anonymous"
        private val STREAM_LOG_LEVELS = setOf("info", "debug")
        private val STREAM_SUCCESS_STATES = setOf(DikcizShellStreams.STATE_EXITED, DikcizShellStreams.STATE_CANCELLED)
        private const val METHOD_DISCOVER = "server/discover"
        private const val HEADER_MCP_METHOD = "mcp-method"
        private const val HEADER_MCP_NAME = "mcp-name"
        private const val HEADER_BASE64_PREFIX = "=?base64?"
        private const val HEADER_BASE64_SUFFIX = "?="
        private const val KEY_META_SERVER_INFO = "io.modelcontextprotocol/serverInfo"
        private const val JSON_RPC_HEADER_MISMATCH = -32020
        private const val JSON_RPC_UNSUPPORTED_VERSION = -32022
        private val LEGACY_PROTOCOL_VERSIONS = listOf("2025-11-25", "2025-06-18", "2025-03-26")
        const val PROTOCOL_VERSION = "2026-07-28"
        const val REASON_ACCEPT = "accept"
        const val REASON_BODY_SIZE = "body_size"
        const val REASON_CONTENT_TYPE = "content_type"
        const val REASON_HEADERS = "headers"
        const val REASON_INITIALIZATION_REQUIRED = "initialization_required"
        const val REASON_INVALID_JSON = "invalid_json"
        const val REASON_INVALID_JSON_RPC = "invalid_json_rpc"
        const val REASON_INVALID_NOTIFICATION = "invalid_notification"
        const val REASON_ORIGIN = "origin"
        const val REASON_AUTHORIZATION = "authorization"
        const val REASON_PROTOCOL_MISMATCH = "protocol_mismatch"
        const val REASON_REQUEST_LINE = "request_line"
        const val REASON_SESSION_LIMIT = "session_limit"
        const val REASON_SESSION_REQUIRED = "session_required"
        const val REASON_UNEXPECTED_SESSION = "unexpected_session"
        const val REASON_UNKNOWN_PATH = "unknown_path"
        const val REASON_UNKNOWN_SESSION = "unknown_session"
        const val REASON_UNKNOWN_TOOL = "unknown_tool"
        const val RESULT_TYPE_COMPLETE = "complete"
        const val SCHEMA_TYPE_INTEGER = "integer"
        const val SCHEMA_TYPE_ARRAY = "array"
        const val SCHEMA_TYPE_BOOLEAN = "boolean"
        const val SCHEMA_TYPE_OBJECT = "object"
        const val SCHEMA_TYPE_STRING = "string"
        const val SERVER_NAME = "frecency"
        const val SERVER_VERSION = "1.0.0"
        const val SESSION_TIMEOUT_MILLISECONDS = 10 * 60 * 1_000L
        const val SOCKET_TIMEOUT_MILLISECONDS = 10_000
        const val SPACE = " "
        const val THREE_BYTES = 3
        const val THREAD_NAME_PREFIX = "dikciz-mcp-"
        const val TWO_BYTES = 2
        const val ZERO_BYTES = 0
        val ACCESSIBILITY_ACTION_REQUIRED_ARGUMENT_KEYS = setOf(
            DikcizAutomationControlPlane.KEY_SNAPSHOT_ID,
            DikcizAutomationControlPlane.KEY_NODE_ID,
            DikcizAutomationControlPlane.KEY_ACTION,
        )
        val APP_ACTION_REQUIRED_ARGUMENT_KEYS = setOf(
            DikcizAutomationControlPlane.KEY_ACTION,
            DikcizAutomationControlPlane.KEY_COMPONENT,
        )
        val COMMAND_ARGUMENT_KEYS = mapOf(
            DikcizPermissionRequests.TYPE_REQUEST to setOf(DikcizPermissionRequests.KEY_REQUIREMENT),
            DikcizDeviceInspection.TYPE_DEVICE_INFO to emptySet(),
            DikcizDeviceInspection.TYPE_DISPLAY_SCREENSHOT to emptySet(),
            DikcizDeviceInspection.TYPE_PACKAGE_INFO to setOf(DikcizDeviceInspection.KEY_PACKAGE_NAME),
            DikcizDeviceInspection.TYPE_RESTART to setOf(
                DikcizAutomationControlPlane.KEY_SAFE_MODE,
            ),
            DikcizDeviceInspection.TYPE_LAUNCHER_HANDOFF to setOf(DikcizDeviceInspection.KEY_PACKAGE_NAME),
            DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_SNAPSHOT to setOf(
                DikcizAutomationControlPlane.KEY_COMPACT,
                DikcizAutomationControlPlane.KEY_SINCE_FINGERPRINT,
            ),
            DikcizAutomationControlPlane.TYPE_APP_CATALOGUE to setOf(
                DikcizAutomationControlPlane.KEY_QUERY,
                DikcizAutomationControlPlane.KEY_OFFSET,
                DikcizAutomationControlPlane.KEY_LIMIT,
                DikcizAutomationControlPlane.KEY_SORT,
                DikcizAutomationControlPlane.KEY_WINDOW_DAYS,
            ),
            DikcizAutomationControlPlane.TYPE_APP_ACTION to APP_ACTION_REQUIRED_ARGUMENT_KEYS,
            DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_ACTION to setOf(
                DikcizAutomationControlPlane.KEY_SNAPSHOT_ID,
                DikcizAutomationControlPlane.KEY_NODE_ID,
                DikcizAutomationControlPlane.KEY_ACTION,
                DikcizAutomationControlPlane.KEY_TEXT,
            ),
            DikcizAutomationControlPlane.TYPE_SNAPSHOT to setOf(
                DikcizAutomationControlPlane.KEY_COMPACT,
                DikcizAutomationControlPlane.KEY_SINCE_FINGERPRINT,
            ),
            DikcizAutomationControlPlane.TYPE_CONFIG_GET to emptySet(),
            DikcizAutomationControlPlane.TYPE_CONFIG_REPLACE to setOf(
                DikcizAutomationControlPlane.KEY_CONFIG,
            ),
            DikcizAutomationControlPlane.TYPE_CONFIG_SEED to setOf(
                DikcizAutomationControlPlane.KEY_CONFIG,
            ),
            DikcizAutomationControlPlane.TYPE_AUTOMATION_SERVICE_SYNC to emptySet(),
            DikcizAutomationControlPlane.TYPE_AUTOMATION_STATUS to emptySet(),
            DikcizAutomationControlPlane.TYPE_AUTOMATION_DISPATCH to setOf(
                DikcizAutomationControlPlane.KEY_ACTIONS,
                DikcizAutomationControlPlane.KEY_SOURCE_WIDGET_ADDRESS,
            ),
            DikcizAutomationControlPlane.TYPE_CONTROL_STATUS to emptySet(),
            DikcizAutomationControlPlane.TYPE_OPEN_AUTOMATION_SETUP to emptySet(),
            DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_STATUS to emptySet(),
            DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_ENABLE to setOf(
                DikcizRemoteAccessAuth.KEY_DURATION_MINUTES,
            ),
            DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_DISABLE to emptySet(),
            DikcizAutomationControlPlane.TYPE_RESET to emptySet(),
            DikcizAutomationControlPlane.TYPE_WAIT_FOR to setOf(
                DikcizAutomationControlPlane.KEY_SEMANTIC_ID,
                DikcizAutomationControlPlane.KEY_TIMEOUT_MILLISECONDS,
            ),
            DikcizAutomationControlPlane.TYPE_FIND to setOf(DikcizAutomationControlPlane.KEY_SEMANTIC_ID),
            DikcizAutomationControlPlane.TYPE_HOME_GET to emptySet(),
            DikcizAutomationControlPlane.TYPE_TAP to setOf(DikcizAutomationControlPlane.KEY_SEMANTIC_ID),
            DikcizAutomationControlPlane.TYPE_LONG_PRESS to setOf(DikcizAutomationControlPlane.KEY_SEMANTIC_ID),
            DikcizAutomationControlPlane.TYPE_SELECT_PAGE to setOf(DikcizAutomationControlPlane.KEY_PAGE_ID),
            DikcizAutomationControlPlane.TYPE_SCROLL_BY to setOf(DikcizAutomationControlPlane.KEY_DELTA_Y),
            DikcizAutomationControlPlane.TYPE_SCROLL_TO to setOf(DikcizAutomationControlPlane.KEY_SEMANTIC_ID),
            DikcizAutomationControlPlane.TYPE_SET_TEXT to setOf(
                DikcizAutomationControlPlane.KEY_SEMANTIC_ID,
                DikcizAutomationControlPlane.KEY_TEXT,
            ),
            DikcizAutomationControlPlane.TYPE_LAUNCH_APP to setOf(DikcizAutomationControlPlane.KEY_SEMANTIC_ID),
            DikcizAutomationControlPlane.TYPE_SHELL to setOf(
                DikcizAutomationControlPlane.KEY_COMMAND,
                DikcizAutomationControlPlane.KEY_ROOT,
                DikcizAutomationControlPlane.KEY_BACKEND,
                DikcizAutomationControlPlane.KEY_TIMEOUT_MILLISECONDS,
                DikcizPrivilegedShell.KEY_MAX_OUTPUT_BYTES,
            ),
            DikcizAutomationControlPlane.TYPE_INTENT to setOf(
                DikcizAutomationControlPlane.KEY_INTENT_TYPE,
                DikcizAutomationControlPlane.KEY_ACTION,
                DikcizAutomationControlPlane.KEY_INTENT_DATA,
            ),
            DikcizAutomationControlPlane.TYPE_SCREENSHOT to emptySet(),
            DikcizAutomationControlPlane.TYPE_UI_DUMP to emptySet(),
            DikcizAutomationControlPlane.TYPE_DIAGNOSTICS to emptySet(),
            DikcizAutomationControlPlane.TYPE_WIDGET_GET to setOf(
                DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS,
            ),
            DikcizAutomationControlPlane.TYPE_ADD_WIDGET to setOf(
                DikcizAutomationControlPlane.KEY_WIDGET_TYPE,
                DikcizAutomationControlPlane.KEY_PAGE_ID,
                DikcizAutomationControlPlane.KEY_TITLE,
                DikcizAutomationControlPlane.KEY_COMPONENTS,
                DikcizAutomationControlPlane.KEY_PACKAGE_ID,
            ),
            DikcizAutomationControlPlane.TYPE_PAGE_MANAGE to setOf(
                DikcizAutomationControlPlane.KEY_ACTION,
                DikcizAutomationControlPlane.KEY_PAGE_ID,
                DikcizAutomationControlPlane.KEY_TITLE,
                DikcizAutomationControlPlane.KEY_AXIS,
                DikcizAutomationControlPlane.KEY_SIDE,
                DikcizAutomationControlPlane.KEY_DIRECTION,
                DikcizAutomationControlPlane.KEY_LOCKED,
                DikcizAutomationControlPlane.KEY_CONFIRM,
            ),
            DikcizAutomationControlPlane.TYPE_WIDGET_MANAGE to setOf(
                DikcizAutomationControlPlane.KEY_ACTION,
                DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS,
                DikcizAutomationControlPlane.KEY_CONFIRM,
                DikcizAutomationControlPlane.KEY_TITLE,
                DikcizAutomationControlPlane.KEY_ENABLED,
                DikcizAutomationControlPlane.KEY_LOCKED,
                DikcizAutomationControlPlane.KEY_STYLE,
                DikcizAutomationControlPlane.KEY_COMPONENT,
                DikcizAutomationControlPlane.KEY_DISPLAY_STYLE,
                DikcizAutomationControlPlane.KEY_COMPONENTS,
                DikcizAutomationControlPlane.KEY_PACKAGE_ID,
                DikcizAutomationControlPlane.KEY_SHOW_TITLE,
                DikcizAutomationControlPlane.KEY_SHOW_WHY_LABELS,
                DikcizAutomationControlPlane.KEY_MAX_COUNT,
                DikcizAutomationControlPlane.KEY_AUTO_SORT,
                DikcizAutomationControlPlane.KEY_TOP_COUNT,
                DikcizAutomationControlPlane.KEY_SHOW_SEARCH,
                DikcizAutomationControlPlane.KEY_SIZE,
                DikcizAutomationControlPlane.KEY_OPTIONS,
            ),
            DikcizAutomationControlPlane.TYPE_CATEGORIES_LIST to setOf(
                DikcizAutomationControlPlane.KEY_LIMIT,
            ),
            DikcizAutomationControlPlane.TYPE_CATEGORY_SUGGEST to setOf(
                DikcizAutomationControlPlane.KEY_LIMIT,
            ),
            DikcizAutomationControlPlane.TYPE_CATEGORY_MANAGE to setOf(
                DikcizAutomationControlPlane.KEY_ACTION,
                DikcizAutomationControlPlane.KEY_CATEGORY_ID,
                DikcizAutomationControlPlane.KEY_TITLE,
                DikcizAutomationControlPlane.KEY_COMPONENT,
                DikcizAutomationControlPlane.KEY_COMPONENTS,
                DikcizAutomationControlPlane.KEY_CONFIRM,
                DikcizAutomationControlPlane.KEY_EXPECTED_CONFIG_REVISION,
            ),
            DikcizAutomationControlPlane.TYPE_THEME_APPLY to setOf(
                DikcizAutomationControlPlane.KEY_THEME_ID,
            ),
            DikcizAutomationControlPlane.TYPE_LAUNCHER_CATALOGUE to emptySet(),
            DikcizAutomationControlPlane.TYPE_PROVIDER_CATALOGUE to setOf(
                DikcizAutomationControlPlane.KEY_QUERY,
                DikcizAutomationControlPlane.KEY_OFFSET,
                DikcizAutomationControlPlane.KEY_LIMIT,
            ),
            DikcizAutomationControlPlane.TYPE_PROVIDER_MANAGE to setOf(
                DikcizAutomationControlPlane.KEY_ACTION,
                DikcizAutomationControlPlane.KEY_PROVIDER,
                DikcizAutomationControlPlane.KEY_PAGE_ID,
                DikcizAutomationControlPlane.KEY_TITLE,
                DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS,
            ),
            DikcizAutomationControlPlane.TYPE_CONFIG_VALIDATE to setOf(
                DikcizAutomationControlPlane.KEY_CONFIG,
            ),
            DikcizAutomationControlPlane.TYPE_GRID_SET to setOf(
                DikcizAutomationControlPlane.KEY_COLUMNS,
                DikcizAutomationControlPlane.KEY_ROWS,
                DikcizAutomationControlPlane.KEY_GAP_DP,
                DikcizAutomationControlPlane.KEY_OUTER_PADDING_DP,
            ),
            DikcizAutomationControlPlane.TYPE_CHROME_GET to emptySet(),
            DikcizAutomationControlPlane.TYPE_CHROME_SET to setOf(
                DikcizAutomationControlPlane.KEY_DOCK_MODE,
                DikcizAutomationControlPlane.KEY_DOCK_COUNT,
                DikcizAutomationControlPlane.KEY_PAGE_INDICATOR_MODE,
                DikcizAutomationControlPlane.KEY_CHROME_SHORTCUTS,
            ),
            DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_GET to emptySet(),
            DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_SET to setOf(
                DikcizAutomationControlPlane.KEY_ENABLED,
            ),
            DikcizAutomationControlPlane.TYPE_WIDGET_MOVE to setOf(
                DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS,
                DikcizAutomationControlPlane.KEY_CELL,
            ),
            DikcizAutomationControlPlane.TYPE_WIDGET_RESIZE to setOf(
                DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS,
                DikcizAutomationControlPlane.KEY_CELL,
            ),
            DikcizAutomationControlPlane.TYPE_HTML_WIDGET_RENDERER_CRASH to setOf(
                DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS,
            ),
            DikcizVerifiedAction.TYPE to setOf(
                "action", "postcondition",
                DikcizAutomationControlPlane.KEY_TIMEOUT_MILLISECONDS,
                "pollIntervalMilliseconds",
            ),
            DikcizLayoutApply.TYPE to setOf(
                "operations", "expectedConfigRevision", "dryRun",
            ),
            DikcizSequence.TYPE to setOf(
                "steps", "continueOnError",
                DikcizSequence.KEY_FAILURE_SNAPSHOT,
            ),
            DikcizFindActRequest.TYPE to setOf(
                "packageName", "find", "action", "expect",
                "expectFingerprint", "timeoutMs",
            ),
            DikcizBatch.TYPE to setOf(
                DikcizBatch.KEY_CALLS,
                DikcizBatch.KEY_TIMEOUT_MILLISECONDS,
            ),
        ) + DikcizFileCommands.FIELDS + DikcizNativeCommands.FIELDS
        val TOOL_COMMANDS = mapOf(
            DikcizPermissionRequests.TOOL_REQUEST to DikcizPermissionRequests.TYPE_REQUEST,
            "frecency_device_info" to DikcizDeviceInspection.TYPE_DEVICE_INFO,
            "frecency_display_screenshot" to DikcizDeviceInspection.TYPE_DISPLAY_SCREENSHOT,
            "frecency_package_info" to DikcizDeviceInspection.TYPE_PACKAGE_INFO,
            "frecency_restart" to DikcizDeviceInspection.TYPE_RESTART,
            "frecency_launcher_handoff" to DikcizDeviceInspection.TYPE_LAUNCHER_HANDOFF,
            "frecency_accessibility_snapshot" to DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_SNAPSHOT,
            "frecency_accessibility_action" to DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_ACTION,
            "frecency_snapshot" to DikcizAutomationControlPlane.TYPE_SNAPSHOT,
            "frecency_config_get" to DikcizAutomationControlPlane.TYPE_CONFIG_GET,
            "frecency_config_replace" to DikcizAutomationControlPlane.TYPE_CONFIG_REPLACE,
            "frecency_config_seed" to DikcizAutomationControlPlane.TYPE_CONFIG_SEED,
            "frecency_automation_service_sync" to DikcizAutomationControlPlane.TYPE_AUTOMATION_SERVICE_SYNC,
            "frecency_automation_status" to DikcizAutomationControlPlane.TYPE_AUTOMATION_STATUS,
            "frecency_automation_dispatch" to DikcizAutomationControlPlane.TYPE_AUTOMATION_DISPATCH,
            TOOL_CONTROL_STATUS to DikcizAutomationControlPlane.TYPE_CONTROL_STATUS,
            TOOL_REMOTE_AUTH_STATUS to DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_STATUS,
            TOOL_REMOTE_AUTH_ENABLE to DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_ENABLE,
            TOOL_REMOTE_AUTH_DISABLE to DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_DISABLE,
            "frecency_config_reset" to DikcizAutomationControlPlane.TYPE_RESET,
            "frecency_wait_for" to DikcizAutomationControlPlane.TYPE_WAIT_FOR,
            "frecency_find" to DikcizAutomationControlPlane.TYPE_FIND,
            "frecency_home_get" to DikcizAutomationControlPlane.TYPE_HOME_GET,
            "frecency_tap" to DikcizAutomationControlPlane.TYPE_TAP,
            "frecency_long_press" to DikcizAutomationControlPlane.TYPE_LONG_PRESS,
            "frecency_select_page" to DikcizAutomationControlPlane.TYPE_SELECT_PAGE,
            "frecency_scroll_by" to DikcizAutomationControlPlane.TYPE_SCROLL_BY,
            "frecency_scroll_to" to DikcizAutomationControlPlane.TYPE_SCROLL_TO,
            "frecency_set_text" to DikcizAutomationControlPlane.TYPE_SET_TEXT,
            "frecency_launch_app" to DikcizAutomationControlPlane.TYPE_LAUNCH_APP,
            TOOL_APP_CATALOGUE to DikcizAutomationControlPlane.TYPE_APP_CATALOGUE,
            TOOL_APP_ACTION to DikcizAutomationControlPlane.TYPE_APP_ACTION,
            TOOL_OPEN_AUTOMATION_SETUP to DikcizAutomationControlPlane.TYPE_OPEN_AUTOMATION_SETUP,
            TOOL_SHELL_STREAM to DikcizShellStreams.TYPE_START,
            TOOL_SHELL_STREAM_STOP to DikcizShellStreams.TYPE_STOP,
            "frecency_shell" to DikcizAutomationControlPlane.TYPE_SHELL,
            "frecency_intent" to DikcizAutomationControlPlane.TYPE_INTENT,
            "frecency_screenshot" to DikcizAutomationControlPlane.TYPE_SCREENSHOT,
            "frecency_ui_dump" to DikcizAutomationControlPlane.TYPE_UI_DUMP,
            "frecency_diagnostics" to DikcizAutomationControlPlane.TYPE_DIAGNOSTICS,
            "frecency_widget_get" to DikcizAutomationControlPlane.TYPE_WIDGET_GET,
            TOOL_ADD_WIDGET to DikcizAutomationControlPlane.TYPE_ADD_WIDGET,
            TOOL_GRID_SET to DikcizAutomationControlPlane.TYPE_GRID_SET,
            "frecency_chrome_get" to DikcizAutomationControlPlane.TYPE_CHROME_GET,
            "frecency_chrome_set" to DikcizAutomationControlPlane.TYPE_CHROME_SET,
            "frecency_frecency_get" to DikcizAutomationControlPlane.TYPE_FRECENCY_GET,
            "frecency_frecency_update" to DikcizAutomationControlPlane.TYPE_FRECENCY_UPDATE,
            "frecency_frecency_explain" to DikcizAutomationControlPlane.TYPE_FRECENCY_EXPLAIN,
            "frecency_usage_analytics" to DikcizAutomationControlPlane.TYPE_USAGE_ANALYTICS,
            "frecency_gestures_get" to DikcizAutomationControlPlane.TYPE_GESTURES_GET,
            "frecency_gestures_update" to DikcizAutomationControlPlane.TYPE_GESTURES_UPDATE,
            "frecency_search_providers_get" to DikcizAutomationControlPlane.TYPE_SEARCH_PROVIDERS_GET,
            "frecency_search_providers_update" to DikcizAutomationControlPlane.TYPE_SEARCH_PROVIDERS_UPDATE,
            "frecency_search_providers_query" to DikcizAutomationControlPlane.TYPE_SEARCH_PROVIDERS_QUERY,
            "frecency_search_provider_execute" to DikcizAutomationControlPlane.TYPE_SEARCH_PROVIDER_EXECUTE,
            "frecency_categories_list" to DikcizAutomationControlPlane.TYPE_CATEGORIES_LIST,
            "frecency_category_suggest" to DikcizAutomationControlPlane.TYPE_CATEGORY_SUGGEST,
            "frecency_category_manage" to DikcizAutomationControlPlane.TYPE_CATEGORY_MANAGE,
            "frecency_profiles_list" to DikcizAutomationControlPlane.TYPE_PROFILES_LIST,
            "frecency_profile_switch" to DikcizAutomationControlPlane.TYPE_PROFILE_SWITCH,
            "frecency_profiles_update" to DikcizAutomationControlPlane.TYPE_PROFILES_UPDATE,
            "frecency_dnd_get" to DikcizAutomationControlPlane.TYPE_DND_GET,
            "frecency_dnd_set" to DikcizAutomationControlPlane.TYPE_DND_SET,
            "frecency_listener_keepalive_get" to DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_GET,
            "frecency_listener_keepalive_set" to DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_SET,
            TOOL_WIDGET_MOVE to DikcizAutomationControlPlane.TYPE_WIDGET_MOVE,
            TOOL_WIDGET_RESIZE to DikcizAutomationControlPlane.TYPE_WIDGET_RESIZE,
            TOOL_HTML_WIDGET_RENDERER_CRASH to DikcizAutomationControlPlane.TYPE_HTML_WIDGET_RENDERER_CRASH,
            "frecency_page_manage" to DikcizAutomationControlPlane.TYPE_PAGE_MANAGE,
            "frecency_widget_manage" to DikcizAutomationControlPlane.TYPE_WIDGET_MANAGE,
            "frecency_theme_apply" to DikcizAutomationControlPlane.TYPE_THEME_APPLY,
            "frecency_launcher_catalogue" to DikcizAutomationControlPlane.TYPE_LAUNCHER_CATALOGUE,
            "frecency_provider_catalogue" to DikcizAutomationControlPlane.TYPE_PROVIDER_CATALOGUE,
            "frecency_provider_manage" to DikcizAutomationControlPlane.TYPE_PROVIDER_MANAGE,
            "frecency_config_validate" to DikcizAutomationControlPlane.TYPE_CONFIG_VALIDATE,
            "frecency_verified_action" to DikcizVerifiedAction.TYPE,
            "frecency_layout_apply" to DikcizLayoutApply.TYPE,
            "frecency_sequence" to DikcizSequence.TYPE,
            "frecency_find_act" to DikcizFindActRequest.TYPE,
            DikcizBatch.TOOL to DikcizBatch.TYPE,
        ) + DikcizFileCommands.TOOLS + DikcizNativeCommands.TOOLS
        private val FILE_FIELD_DESCRIPTIONS = mapOf(
            DikcizFileCommands.KEY_PATH to "Absolute filesystem path, using Android permissions granted to Frecency.",
            DikcizFileCommands.KEY_OFFSET to "Nonnegative byte offset, or directory entry offset. Defaults to zero.",
            DikcizFileCommands.KEY_LIMIT to "Maximum directory entries (1 to 500) or file bytes (1 to 262144).",
            DikcizFileCommands.KEY_DATA_BASE64 to "Strict base64 file bytes, at most 262144 decoded bytes per chunk.",
            DikcizFileCommands.KEY_OVERWRITE to "Allow replacing an existing file at offset zero. Defaults to false.",
            DikcizFileCommands.KEY_PARENTS to "Create missing parent directories. Defaults to false.",
            DikcizFileCommands.KEY_HASH to "Also return whole-file SHA-256 (sha256) per regular file, capped at 32 MiB per file; fileList hashes at most 64 files and 64 MiB total per call. Skipped files report sha256 null with hashSkippedReason. Defaults to false.",
        )
        private val FILE_TOOL_DESCRIPTIONS = mapOf(
            DikcizFileCommands.TYPE_FILE_LIST to "List one directory page in filesystem enumeration order. Follow hasMore with offset plus the returned item count; directory changes can alter enumeration order. hash=true adds whole-file sha256 per regular file within the hash caps.",
            DikcizFileCommands.TYPE_FILE_READ to "Read a bounded binary file chunk as base64. Follow nextOffset until eof is true. hash=true adds the whole-file sha256 regardless of offset/limit, capped at 32 MiB.",
            DikcizFileCommands.TYPE_FILE_WRITE to "Create or explicitly overwrite a file at offset zero, or append a chunk only when offset equals its current size. Writing bytes does not directly execute them; changing watched app or configuration files can trigger reload and effects.",
            DikcizFileCommands.TYPE_FILE_MKDIR to "Create a directory wherever Frecency can write. Optionally create missing parents.",
        )

        private val TOOL_DEFINITIONS = listOf(
            ToolDefinition(DikcizPermissionRequests.TOOL_REQUEST, "Request Android access", "Ask the phone owner to grant one deviceAccess requirement from automationStatus. Posts a targeted notification and consent prompt. Never grants automatically or retries the blocked operation. Read state and notificationPosted before telling the user to check the phone.", listOf(ToolArgument(DikcizPermissionRequests.KEY_REQUIREMENT, "Exact requirement ID from automationStatus.deviceAccess.requirements.", SCHEMA_TYPE_STRING, true, maximumLength = 64)), false),
            ToolDefinition("frecency_launcher_handoff", "Switch Frecency builds", "Acknowledge, release listener ownership and launch an installed Frecency release/debug package. Same-package requests do nothing. Verify the target after reconnecting; failed startup retries the original listener configuration.", listOf(packageNameArgument()), false),
            ToolDefinition("frecency_display_screenshot", "Capture the Android display", "Capture the visible Android display, including other apps, through owner-enabled Accessibility on Android 11+. Secure windows and system rate limits still apply.", emptyList(), true),
            ToolDefinition("frecency_device_info", "Inspect Android and Frecency", "Read the running package, version, process and launcher instance, plus Android device information.", emptyList(), true),
            ToolDefinition("frecency_package_info", "Inspect an installed package", "Read installed version and launch component through Android PackageManager without shell privileges.", listOf(packageNameArgument()), true),
            ToolDefinition("frecency_restart", "Restart Frecency", "Acknowledge, then recreate the launcher and listeners without killing the process or changing saved configuration. Reconnect and verify a new instanceId through frecency_device_info. safeMode true restarts into safe mode (bundled home page only, mutations blocked except recovery) and needs the explicit launcher.safeMode grant; a plain restart, including leaving safe mode with safeMode false, needs the explicit command.restart grant. Neither is part of launcher.edit.", listOf(safeModeArgument()), false),
            ToolDefinition(
                "frecency_accessibility_snapshot", "Read current Android app",
                "Read a bounded snapshot of the active Android accessibility tree. The owner must first enable Frecency cross-app automation in Android Accessibility settings. compact:true returns a capped usable-elements answer (field text never appears; a field shows hint, hasText and its accessibility description; password/redacted nodes omitted and announced; cuts announced) with a fingerprint; pass it back as sinceFingerprint with compact:true for a one-line unchanged answer. The fingerprint is a change hint, not a lock, and field-content changes that keep hasText do not change it.",
                listOf(compactArgument(), sinceFingerprintArgument()),
                true,
            ),
            ToolDefinition("frecency_accessibility_action", "Act on current Android app", "Run one supported action on a node from an unexpired accessibility snapshot.", listOf(accessibilitySnapshotIDArgument(), accessibilityNodeIDArgument(), accessibilityActionArgument(), optionalAccessibilityTextArgument()), false),
            ToolDefinition(
                "frecency_snapshot", "Frecency UI snapshot",
                "Read the current semantic launcher UI tree. compact:true returns a capped usable-elements answer (field text never appears; a field shows hint, hasText and its accessibility description; password/redacted nodes omitted and announced; cuts announced) with a fingerprint; pass it back as sinceFingerprint with compact:true for a one-line unchanged answer. The fingerprint is a change hint, not a lock, and field-content changes that keep hasText do not change it.",
                listOf(compactArgument(), sinceFingerprintArgument()),
                true,
            ),
            ToolDefinition("frecency_config_get", "Read Frecency configuration", "Read the clean validated Frecency configuration document (including launcher.appNames: own app names by serialized target key, at most 512 entries of at most 40 characters, absent when empty; launcher.drawer: {layout grid|list, openKeyboard, showSuggestions, searchHidden}, keys omitted at defaults) with its structural configRevision and configFullRevision. Broken saved items are set aside (quarantined), never in the document: the result carries quarantineDigest (empty when clean) and quarantined[{kind,id,pageId?,path,errorCode,headline}] with no raw content or technical detail.", emptyList(), true),
            ToolDefinition("frecency_config_replace", "Replace Frecency configuration", "Validate, journal, atomically save, and reload a complete Frecency configuration document. launcher.appNames maps a serialized target key (pkg/cls, or pkg/cls#u<serial> for a work copy) to an own name of at most 40 characters, at most 512 entries; omit it for original names. launcher.drawer holds optional app list settings {layout grid|list default grid, openKeyboard default false, showSuggestions default false, searchHidden default false}; omit default keys. The previous configuration is kept in the undo journal. Optional expectedCurrentRevision is a CAS guard against concurrent edits; allowWithoutUndo (owner only) proceeds when the undo pre-image exceeds the journal cap. Over a quarantined disk this discards broken items: owner + discardQuarantined=true required, raw archived first. A legacy categories widget in the document is dropped and archived to private storage, launcher.categories is preserved, grouped drawer browsing is enabled when an enabled widget migrated and no browse mode was chosen, and the count is reported as migratedCategoriesWidgets.", listOf(configArgument(), expectedRevisionArgument(), allowWithoutUndoArgument(), discardQuarantinedArgument()), false),
            ToolDefinition("frecency_config_seed", "Seed Frecency configuration", "Validate, journal, atomically save, and reload a complete Frecency configuration document before launcher use. Optional expectedCurrentRevision CAS and owner allowWithoutUndo as in configReplace. Over a quarantined disk this discards broken items: owner + discardQuarantined=true required, raw archived first. A legacy categories widget in the document is dropped and archived to private storage, launcher.categories is preserved, grouped drawer browsing is enabled when an enabled widget migrated and no browse mode was chosen, and the count is reported as migratedCategoriesWidgets.", listOf(configArgument(), expectedRevisionArgument(), allowWithoutUndoArgument(), discardQuarantinedArgument()), false),
            ToolDefinition("frecency_config_validate", "Validate Frecency configuration", "Dry-run the strict configuration parse and validation used by configReplace, without saving, rendering or activating anything. Returns valid with page/widget counts, or a configuration_invalid error. Works in safe mode and while storage access blocks the saved configuration.", listOf(configArgument()), true),
            ToolDefinition("frecency_automation_service_sync", "Sync Frecency automation service", "Ask the private Android service to reload its public configuration and re-register widget event subscriptions.", emptyList(), false),
            ToolDefinition("frecency_automation_status", "Read Frecency automation status", "Read automation event types, widget subscription fields, Android access state and inactive widget units.", emptyList(), true),
            ToolDefinition("frecency_automation_dispatch", "Dispatch Frecency actions", "Run the typed action array used by HTML widgets. Action fields: frecency://docs/guides/actions-state; Accessibility actions and humanized gestures: frecency://docs/guides/actions-ui.", listOf(sourceWidgetAddressArgument(), actionsArgument()), false),
            ToolDefinition(TOOL_CONTROL_STATUS, "Read Frecency control status", "Read the complete local command contract, limits, transports, and safe-mode state.", emptyList(), true),
            ToolDefinition(TOOL_REMOTE_AUTH_STATUS, "Read remote auth status", "Read remote WebSocket and MCP bearer-auth state without exposing its verifier. enabled/state are effective values; enabledUntil is the timed-window deadline in epoch milliseconds (0 means no deadline).", emptyList(), true),
            ToolDefinition(TOOL_REMOTE_AUTH_ENABLE, "Resume remote bearer authentication", "Resume remote access: require the existing phone-configured bearer authentication and access tokens (kept intact while paused) on both remote control planes. Optional durationMinutes (1 to 10080) makes the window timed: remote access auto-pauses at the deadline, tokens kept. Without it the window is indefinite. Owner credential only; while paused, resume is phone-only.", listOf(ToolArgument(DikcizRemoteAccessAuth.KEY_DURATION_MINUTES, "Timed window length in minutes, 1 to 10080. Omit for indefinite.", SCHEMA_TYPE_INTEGER, false, minimum = 1, maximum = DikcizRemoteAccessAuth.MAXIMUM_DURATION_MINUTES.toInt())), false),
            ToolDefinition(TOOL_REMOTE_AUTH_DISABLE, "Pause remote bearer auth", "Pause remote access: every remote caller is refused (fail closed, never headerless) while the verifier and all access tokens are retained intact for resume. Pausing never requires revoking tokens; only clearing authentication on the phone does.", emptyList(), false),
            ToolDefinition("frecency_config_reset", "Reset Frecency configuration", "Restore the bundled Frecency configuration while retaining permitted unknown root namespaces. The previous configuration is kept in the undo journal. Optional expectedCurrentRevision CAS and owner allowWithoutUndo as in configReplace. While quarantined, owner + discardQuarantined=true required, raw archived first.", listOf(expectedRevisionArgument(), allowWithoutUndoArgument(), discardQuarantinedArgument()), false),
            ToolDefinition(
                "frecency_verified_action", "Run a verified Frecency action",
                "Execute one allowlisted inner command (launcher mutations, appAction launch/appInfo, selectPage, tap/longPress/setText/scroll, accessibilityAction, notificationManage; intent owner-only) through the full grant pipeline under your actor, then poll a postcondition (foregroundPackage, launcherPage, semanticNodePresent/Absent, accessibilityNodePresent, notificationAbsent, configRevision, deviceState, packageInstalled/Absent) until it holds or timeoutMilliseconds expires. Result state is verified, unverified (observed only through a coarse/unavailable source, never claimed as proof), timeout with last observed state, or action_failed. There is no presence/in-hand gate (removed in 0.53): input injection runs when grants, policy and the phone-only gates allow it, including while the phone is in hand. Needs explicit command.verifiedAction plus the inner command and postcondition read grants; no bundle includes it.",
                listOf(
                    ToolArgument("action", "Inner action object: {type, request} with the inner command type and its fields.", SCHEMA_TYPE_OBJECT, true),
                    ToolArgument("postcondition", "Postcondition object: {kind, packageName?, pageId?, semanticId?, text?, revision?, changedFromActionStart?, field?, value?}.", SCHEMA_TYPE_OBJECT, true),
                    ToolArgument(DikcizAutomationControlPlane.KEY_TIMEOUT_MILLISECONDS, "Postcondition timeout, ${DikcizVerifiedAction.MINIMUM_TIMEOUT_MILLISECONDS} to ${DikcizVerifiedAction.MAXIMUM_TIMEOUT_MILLISECONDS} ms. Defaults to ${DikcizVerifiedAction.DEFAULT_TIMEOUT_MILLISECONDS}.", SCHEMA_TYPE_INTEGER, false, minimum = DikcizVerifiedAction.MINIMUM_TIMEOUT_MILLISECONDS, maximum = DikcizVerifiedAction.MAXIMUM_TIMEOUT_MILLISECONDS, defaultValue = DikcizVerifiedAction.DEFAULT_TIMEOUT_MILLISECONDS),
                    ToolArgument("pollIntervalMilliseconds", "Postcondition poll interval, ${DikcizVerifiedAction.MINIMUM_POLL_INTERVAL_MILLISECONDS} to ${DikcizVerifiedAction.MAXIMUM_POLL_INTERVAL_MILLISECONDS} ms. Defaults to ${DikcizVerifiedAction.DEFAULT_POLL_INTERVAL_MILLISECONDS}.", SCHEMA_TYPE_INTEGER, false, minimum = DikcizVerifiedAction.MINIMUM_POLL_INTERVAL_MILLISECONDS, maximum = DikcizVerifiedAction.MAXIMUM_POLL_INTERVAL_MILLISECONDS, defaultValue = DikcizVerifiedAction.DEFAULT_POLL_INTERVAL_MILLISECONDS),
                ),
                false,
            ),
            ToolDefinition(
                "frecency_layout_apply", "Apply an atomic Frecency layout batch",
                "Apply 1 to 64 layout operations (pageCreate/pageDelete/pageRename/pageMove/pageLock/setHomePage, widgetAdd html/appGroup/suggestions, widgetDelete/widgetPatch/widgetMove/widgetResize, gridSet, themeApply, selectPage) as one atomic save: in-memory transform, strict whole-result validation, mandatory expectedConfigRevision CAS (mismatch returns config_revision_conflict and saves nothing), one undo entry. dryRun returns the redacted diff against the CAS base and writes nothing. Any invalid operation saves nothing and names its index. Provider-widget add is excluded (owner bind approval is not atomic). Each operation is re-checked against its own command grant; needs explicit command.layoutApply or launcher.edit.v3. Refused with configuration_quarantined while any saved item is quarantined (broken and set aside); fix or remove them on Home first.",
                listOf(
                    ToolArgument("operations", "Layout operation objects, each {op, ...fields of the equivalent single command}.", SCHEMA_TYPE_ARRAY, true, items = JSONObject().put(KEY_TYPE, SCHEMA_TYPE_OBJECT), itemCount = 1..64),
                    ToolArgument("expectedConfigRevision", "Mandatory CAS: structural configRevision the batch was planned against.", SCHEMA_TYPE_STRING, true, maximumLength = 128),
                    ToolArgument("dryRun", "Preview only: return diff, write nothing. Defaults to false.", SCHEMA_TYPE_BOOLEAN, false),
                ),
                false,
            ),
            ToolDefinition(
                "frecency_sequence", "Run a Frecency step sequence on-phone",
                "Execute 1 to 64 allowlisted steps locally on the phone in one round trip, each step {type, request, delayMs?} with delayMs 0..10000 before that step (total delay capped at 60000). Inner types: selectPage, tap, longPress, setText, scrollBy, scrollTo, launchApp, appAction launch/appInfo, pageManage, widgetManage, addWidget, gridSet, widgetMove, widgetResize, themeApply, layoutApply, accessibilityAction, accessibilityGlobalAction, accessibilityGesture, notificationManage, plus findAct steps {type:findAct, request:{packageName, find, action, expect, expectFingerprint?, timeoutMs?}} with frecency_find_act semantics: anything but verified stops the sequence (continueOnError notwithstanding) with the full find-act result in that step entry, and all three find-act permissions are pre-checked before step one. failureSnapshot compact makes failure captures the capped compact answer instead of the full tree summary (default full). The result reports checkpoints (executed verify/waitFor/findAct steps) and lastActionVerified when an action ran. No resume token; no return-to-caller step server-side. Every step is grant/policy pre-checked under your actor before the first executes, then dispatched through the full pipeline with its own execution identity. Stops at the first failure unless continueOnError is true. Closed loop (0.60): each action ack includes foregroundPackage observed after the step; verify/waitFor steps {type:verify|waitFor, request:{expectPackage?, expectScreen?, expectPageId?, expectText?, expectTextAbsent?, expectContentDescription?, expectViewId?, expectWindowClass?, expectNodeCountAtLeast?, expectShadeOpen?, expectKeyboardVisible?, timeoutMs? 0..30000 default 3000, captureScreenshot?}} poll actual state (tree predicates on visible nodes, shade/keyboard from window list; unavailable evidence never passes) and fail the sequence at that index with expected vs actual plus a capped accessibility-tree capture (failure only, never on success; screenshot is launcher-window-only so captureScreenshot reports unavailable with the tree summary). Returns one compact result with a slim ack per step. Needs explicit command.sequence plus each inner command grant; no bundle includes it.",
                listOf(
                    ToolArgument("steps", "Step objects: {type, request, delayMs?}.", SCHEMA_TYPE_ARRAY, true, items = JSONObject().put(KEY_TYPE, SCHEMA_TYPE_OBJECT), itemCount = 1..64),
                    ToolArgument("continueOnError", "Continue past a failed step. Defaults to false. A findAct step that is not verified stops the sequence regardless.", SCHEMA_TYPE_BOOLEAN, false),
                    ToolArgument(DikcizSequence.KEY_FAILURE_SNAPSHOT, "Failure capture shape: full (default) tree summary or compact capped answer with no field text.", SCHEMA_TYPE_STRING, false, maximumLength = 16),
                ),
                false,
            ),
            ToolDefinition(
                "frecency_find_act", "Find one element and act on it",
                "Find exactly one element in another app and act on it in one call, or act on nothing. packageName is required and must be in front; the launcher and permission/installer packages are refused. find needs at least one of viewId, text, textHash, contentDescription (role only narrows); matching is exact after whitespace/Unicode normalization, never fuzzy, partial or first-of-many. Zero matches answer not_found with a compact snapshot, several answer ambiguous with candidates. action is tap, longPress, setText, scrollForward or scrollBackward on the element itself; password and hidden elements never match. expect is a required verifiedAction postcondition that must be false before acting (already_true otherwise); verified means false before and true after, unverified/timeout keep acted=true. Optional expectFingerprint from a compact accessibility snapshot answers changed when the screen moved on (comparable with that snapshot's fingerprint, including source-truncated screens); timeoutMs 500..10000 bounds only the after-check. Needs explicit command.findAct plus the inner accessibility-action and screen-read grants; no bundle includes it.",
                listOf(
                    ToolArgument("packageName", "Target app package; must be the foreground app.", SCHEMA_TYPE_STRING, true, maximumLength = 255),
                    ToolArgument("find", "Exact-match object: {viewId?, text?, textHash?, contentDescription?, role?}; at least one match field, role only narrows.", SCHEMA_TYPE_OBJECT, true),
                    ToolArgument("action", "Action object: {type: tap|longPress|setText|scrollForward|scrollBackward, text? for setText}.", SCHEMA_TYPE_OBJECT, true),
                    ToolArgument("expect", "Postcondition object, same as frecency_verified_action: {kind, packageName?, pageId?, semanticId?, text?, revision?, changedFromActionStart?, field?, value?}. Must be false before acting.", SCHEMA_TYPE_OBJECT, true),
                    ToolArgument("expectFingerprint", "Compact-snapshot fingerprint the screen must still match, or the answer is changed and nothing acts.", SCHEMA_TYPE_STRING, false, maximumLength = DikcizCompactSnapshot.FINGERPRINT_HEX_CHARS),
                    ToolArgument("timeoutMs", "After-check timeout, ${DikcizFindActRequest.MIN_TIMEOUT_MS} to ${DikcizFindActRequest.MAX_TIMEOUT_MS} ms. Defaults to ${DikcizFindActRequest.DEFAULT_TIMEOUT_MS}.", SCHEMA_TYPE_INTEGER, false, minimum = DikcizFindActRequest.MIN_TIMEOUT_MS, maximum = DikcizFindActRequest.MAX_TIMEOUT_MS, defaultValue = DikcizFindActRequest.DEFAULT_TIMEOUT_MS),
                ),
                false,
            ),
            ToolDefinition(
                DikcizBatch.TOOL, "Run parallel read-only Frecency calls",
                "Execute 1 to 16 read-only calls in parallel on the phone in one round trip. Each call is {type, request?, id?}: type is a frecency_*/dikciz_* tool name or ordinary command type, request its arguments (inner _ack/_fields are stripped and applied per call; autoRequestPermissions is rejected), id an optional unique 1..64 character label echoed in results. Only selector-cell read-only operations are allowed; wrappers, jobs, shell, remote-auth/token administration, screenshots, diagnosticsBundle, policySimulate, long-poll eventJournalRead and file hash=true are rejected, and any invalid or ungranted call denies the whole batch before anything executes. Every call is grant/policy pre-checked under your actor, then dispatched through the full pipeline with its own execution identity and result filtering. timeoutMs bounds the whole batch (1000..30000, default 15000). Results are per-call {index, type, id?, ok, result|error, elapsedMilliseconds} in call order; the response is capped at 2 MiB with explicit per-call truncation markers. Needs explicit command.batch plus each inner command grant; no bundle includes it.",
                listOf(
                    ToolArgument(DikcizBatch.KEY_CALLS, "Call objects: {type, request?, id?}.", SCHEMA_TYPE_ARRAY, true, items = JSONObject().put(KEY_TYPE, SCHEMA_TYPE_OBJECT), itemCount = 1..DikcizBatch.MAXIMUM_CALLS),
                    ToolArgument(DikcizBatch.KEY_TIMEOUT_MILLISECONDS, "Whole-batch deadline, 1000 to 30000 ms. Defaults to 15000.", SCHEMA_TYPE_INTEGER, false, minimum = DikcizBatch.MINIMUM_TIMEOUT_MILLISECONDS, maximum = DikcizBatch.MAXIMUM_TIMEOUT_MILLISECONDS, defaultValue = DikcizBatch.DEFAULT_TIMEOUT_MILLISECONDS),
                ),
                true,
            ),
            ToolDefinition("frecency_wait_for", "Wait for Frecency node", "Wait up to a bounded interval for one semantic ID to appear in the launcher snapshot.", listOf(semanticIDArgument(), timeoutArgument()), true),
            ToolDefinition("frecency_find", "Find Frecency node", "Find one node by its stable semantic ID.", listOf(semanticIDArgument()), true),
            ToolDefinition("frecency_home_get", "Read Frecency page map", "Read pages keyed by home alias, stable page ID, and H/V address, with each page's widget map. Quarantined items appear redacted (type quarantined, title Unavailable widget, no path/detail) plus quarantineDigest and a quarantined summary.", emptyList(), true),
            ToolDefinition("frecency_tap", "Tap Frecency node", "Tap one actionable semantic ID.", listOf(semanticIDArgument()), false),
            ToolDefinition("frecency_long_press", "Long press Frecency node", "Long press one semantic ID.", listOf(semanticIDArgument()), false),
            ToolDefinition("frecency_select_page", "Select Frecency page", "Select one page by its stable ID.", listOf(pageIDArgument()), false),
            ToolDefinition("frecency_scroll_by", "Scroll Frecency page", "Scroll the selected page by an exact pixel delta.", listOf(scrollDeltaArgument()), false),
            ToolDefinition("frecency_scroll_to", "Scroll Frecency node into view", "Scroll the selected page to a semantic ID.", listOf(semanticIDArgument()), false),
            ToolDefinition("frecency_set_text", "Set Frecency text input", "Set an editable text input or text widget by semantic ID.", listOf(semanticIDArgument(), textArgument()), false),
            ToolDefinition("frecency_launch_app", "Launch Frecency app widget", "Launch an explicit app widget by semantic ID.", listOf(semanticIDArgument()), false),
            ToolDefinition(TOOL_OPEN_AUTOMATION_SETUP, "Open Frecency automation setup", "Open the native Frecency Automation access sheet so the phone owner can grant the Android access a denied action needs.", emptyList(), false),
            ToolDefinition(TOOL_APP_CATALOGUE, "List launchable Android apps", "List the launcher app catalogue with stable semantic IDs, human labels, package names, and components, plus the supported app actions. Optional query filters on label and package name; with usage authority, query matches rank by text-match quality then frecency. offset/limit page the result (follow nextOffset while hasMore); entryCount is the full match count. sort is label (default), foreground (descending foregroundMilliseconds over windowDays, default 7; falls back to label order with null values when usage access is missing) or frecency (pins first in config order, then model score with frecencyScore per entry, excluded packages removed; needs explicit command.appCatalogue.sort.frecency, command.appCatalogue, or apps.read.v3; non-owner scores are rounded to two decimals). Hidden apps are excluded unless includeHidden is true, which needs frecency/hidden authority (apps.read.v3, launcher.read.v3, launcher.edit.v4, command.frecencyGet, command.appCatalogue or command.configGet); entries then carry hidden flags. Hide is presentation, not access control.", listOf(optionalAppQueryArgument(), catalogueOffsetArgument(), catalogueLimitArgument(), appCatalogueSortArgument(), usageWindowDaysArgument(), includeHiddenArgument()), true),
            ToolDefinition(TOOL_APP_ACTION, "Run a Frecency app action", "Run one app action on a launchable component: launch, addShortcut, appInfo, uninstall, or forceStop. Force stop prefers the Shizuku shell bridge when ready, else root, and reports root_unavailable when neither is available. Uninstall asks Android to show its confirmation dialog; outcome uninstall_confirmation_requested means dispatched, not removed — removal is observed and logged separately.", listOf(appActionArgument(), appComponentArgument()), false, isDestructive = true),
            ToolDefinition(TOOL_SHELL_STREAM, "Stream shell output", "Stream command output through SSE log notifications. Opt in with params._meta io.modelcontextprotocol/logLevel=info. timeoutMilliseconds=0 runs until cancellation. Runs in the app sandbox by default (root=false); pass root=true for su (requires the phone-only Root gate on in Frecency Settings, Root access).", listOf(shellCommandArgument(), rootArgument(), streamTimeoutArgument(), streamChunkArgument()), false),
            ToolDefinition(TOOL_SHELL_STREAM_STOP, "Stop shell stream", "Stop a stream owned by the same MCP session.", listOf(ToolArgument(DikcizShellStreams.KEY_STREAM_ID, "Stream UUID from the started notification.", SCHEMA_TYPE_STRING, true, maximumLength = 36)), false),
            ToolDefinition("frecency_shell", "Run Frecency shell command", "Run a shell command. backend selects the identity: app (launcher user, default), root (su, behind the phone-only Root gate in Frecency Settings, Root access), or shizuku (ADB shell uid 2000 via the owner-gated Shizuku bridge; refused when the bridge is disabled, not running, ungranted, or root-mode). Without backend, root=true means su and root absent/false means the app user. Root and Shizuku runs are capped at 120s and 256KiB output and refuse plainly destructive package/device commands.", listOf(shellCommandArgument(), rootArgument(), shellBackendArgument(), shellTimeoutArgument(), shellOutputArgument()), false),
            ToolDefinition("frecency_intent", "Dispatch Frecency device intent", "Dispatch an Android activity or broadcast intent using the launcher app's permissions.", listOf(intentTypeArgument(), actionArgument(), intentDataArgument()), false),
            ToolDefinition("frecency_screenshot", "Capture Frecency screenshot", "Capture a bounded PNG of the launcher.", emptyList(), true),
            ToolDefinition("frecency_ui_dump", "Dump Frecency UI", "Read the current semantic launcher UI tree.", emptyList(), true),
            ToolDefinition("frecency_diagnostics", "Read Frecency diagnostics", "Read local control-plane diagnostics.", emptyList(), true),
            ToolDefinition("frecency_widget_get", "Read Frecency widget", "Read one widget by its stable H/V widget address. Suggestions widgets also report showWhyLabels, maxCount, ranking (\"dynamic\" or null for today's ranking) and layoutMode (\"grid\" or null). A quarantined placeholder returns only id, type quarantined, cell, redacted title and headline; mutating it fails with item_quarantined.", listOf(widgetAddressArgument()), true),
            ToolDefinition(TOOL_GRID_SET, "Set Frecency page grid", "Replace the page grid used by every page. Reflow widget rectangles to fit, relocate collisions and remove overflow items in saved order. Return the saved grid and evictedWidgets with pageId/id records. Evicting app shortcuts leaves their apps installed.", listOf(gridColumnsArgument(), gridRowsArgument(), gridGapArgument(), gridOuterPaddingArgument()), false),
            ToolDefinition(
                TOOL_ADD_WIDGET,
                "Add Frecency widget",
                "Place one new item in the first fitting free cells of pageId, or the selected page when omitted. " +
                    "For appGroup, pass components from frecency_app_catalogue and an optional title. " +
                    "The categories widget was removed: use the app drawer grouped browsing and " +
                    "frecency_categories_list / frecency_category_manage. " +
                    "For html, packageId optionally instantiates a widget-library template from frecency_launcher_catalogue " +
                    "(source, height mode and default span come from the template; title overrides its title). " +
                    "Returns the saved address and cell. Rejects locked or full pages without writing.",
                listOf(widgetTypeArgument(), pageIDArgument().copy(isRequired = false), groupTitleArgument(), groupComponentsArgument(), packageIDArgument()),
                false,
            ),
            ToolDefinition(
                "frecency_chrome_get", "Read Frecency chrome settings",
                "Read the native chrome configuration: dockMode (static, recents, frecency or predictive), dockCount, dockHeightDp, dockShowLabels, dockShowReasons, notificationDots, rememberLastPage, groupAutoSort, " +
                    "pageIndicatorMode (auto, compact, overlay, autoHide or hidden), the ordered chromeShortcuts " +
                    "mini-shortcut row, and usageAccessAvailable for the recents/frecency/predictive dock. " +
                    "Returns configuration only, never the dock app list or usage data.",
                emptyList(), true,
            ),
            ToolDefinition(
                "frecency_chrome_set", "Set Frecency chrome settings",
                "Partially update the native chrome configuration; at least one field is required and omitted fields keep their values. " +
                    "dockMode static hides the native dock row (page dock widgets only), recents shows most recently foregrounded apps, " +
                    "frecency ranks by frequency plus recency, predictive puts next-app suggestions first and fills remaining slots from the frecency ranking (computed even with no suggestions widget placed; hidden/excluded/dont-learn never appear); the dynamic modes need Android usage access for their ranking and exclude Frecency itself. " +
                    "dockCount is 1 to 16 (the row scrolls horizontally past the screen width). dockHeightDp is the dock row height, 48 to 96, default 64; icons match the frequent-apps grid (48dp at the default height) with no pill background. dockShowLabels shows text labels under bottom chrome shortcut icons only (default false; toggle tiles always label; the frequent/recents dock row never labels). dockShowReasons (default true) shows the short reason line under each taskbar (recents) icon and speaks it with the app name; false hides both, leaving order and the changed-slot tap cooldown unchanged, and is written to the saved config, which older builds then refuse. notificationDots (default false) puts a dot on apps that have notifications once the owner has given Android notification access; it grants automation nothing, Frecency's own snapshots and screenshot leave the dots out while a display screenshot shows the screen as it is; true is written to the saved config, which older builds then refuse. rememberLastPage chooses the home-return page: true (default, Original page) returns Home to the page you left, across app launches and process death; false (Chosen page) reselects the page marked as home. groupAutoSort (default true) is the global default for in-group member order: pins first, then frecency plus next-app prediction, hysteresis-stable; a group widget autoSort field overrides it per group. pageIndicatorMode auto is the full rail, compact shrinks it in layout, overlay floats it over the page, " +
                    "autoHide (default) floats it over the page taking no layout space and fades it after page changes, hidden removes it. Both axes use the same mode; a rail appears only when its axis has at least two pages. chromeShortcuts replaces the whole bottom mini-shortcut row " +
                    "(0 to 8 entries; empty hides the row unless page indicators are also hidden, in which case one launcher-control pill stays as a touch path to settings): each entry is {kind:app, component, label?} with a component from " +
                    "frecency_app_catalogue, {kind:action, action:appDrawer|pageSearch|assistant|launcherControl, label?}, " +
                    "{kind:toggle, toggle:mcp|tsnet|accessibilityGate|notificationGate|doNotDisturb|flashlight|safeMode|shizuku|termux|tasker|connectivityCheck, label?} quick-toggle tile with live state, or {kind:page, pageId, label?}. " +
                    "Saved under launcher.chrome; builds before 0.40.0 preserve but ignore it. Blocked in safe mode.",
                listOf(
                    ToolArgument(DikcizAutomationControlPlane.KEY_DOCK_MODE, "Dock row mode: static, recents, frecency or predictive.", SCHEMA_TYPE_STRING, false, maximumLength = 32),
                    ToolArgument(DikcizAutomationControlPlane.KEY_DOCK_COUNT, "Dock entries to show, 1 to 16.", SCHEMA_TYPE_INTEGER, false, minimum = DikcizChromeConfiguration.MINIMUM_DOCK_COUNT, maximum = DikcizChromeConfiguration.MAXIMUM_DOCK_COUNT),
                    ToolArgument(DikcizAutomationControlPlane.KEY_DOCK_HEIGHT_DP, "Dock row height in dp, 48 to 96, default 64.", SCHEMA_TYPE_INTEGER, false, minimum = DikcizChromeConfiguration.MINIMUM_DOCK_HEIGHT_DP, maximum = DikcizChromeConfiguration.MAXIMUM_DOCK_HEIGHT_DP),
                    ToolArgument(DikcizAutomationControlPlane.KEY_DOCK_SHOW_LABELS, "Show text labels under dock icons.", SCHEMA_TYPE_BOOLEAN, false),
                    ToolArgument(DikcizAutomationControlPlane.KEY_DOCK_SHOW_REASONS, "Show the reason line under taskbar icons (default true); false is saved and older builds refuse that config.", SCHEMA_TYPE_BOOLEAN, false),
                    ToolArgument(DikcizAutomationControlPlane.KEY_NOTIFICATION_DOTS, "Show a dot on apps that have notifications (default false); true is saved and older builds refuse that config. Dots appear only once the owner gives Android notification access on the phone, and tell automation nothing.", SCHEMA_TYPE_BOOLEAN, false),
                    ToolArgument(DikcizAutomationControlPlane.KEY_REMEMBER_LAST_PAGE, "Home-return page: true (default) is the Original page you left, false is the Chosen home page.", SCHEMA_TYPE_BOOLEAN, false),
                    ToolArgument(DikcizAutomationControlPlane.KEY_GROUP_AUTO_SORT, "Global default: auto-sort group members by frecency and prediction (default true).", SCHEMA_TYPE_BOOLEAN, false),
                    ToolArgument(DikcizAutomationControlPlane.KEY_PAGE_INDICATOR_MODE, "Page indicator mode: auto, compact, overlay, autoHide or hidden.", SCHEMA_TYPE_STRING, false, maximumLength = 32),
                    ToolArgument(
                        DikcizAutomationControlPlane.KEY_CHROME_SHORTCUTS,
                        "Ordered mini-shortcuts replacing the bottom chrome row. Each item is an object: " +
                            "{kind:app, component, label?}, {kind:action, action, label?}, {kind:toggle, toggle, label?} or {kind:page, pageId, label?}.",
                        SCHEMA_TYPE_ARRAY, false,
                        items = JSONObject()
                            .put(KEY_TYPE, SCHEMA_TYPE_OBJECT)
                            .put(KEY_ADDITIONAL_PROPERTIES, false)
                            .put(
                                KEY_PROPERTIES,
                                JSONObject()
                                    .put("kind", JSONObject().put(KEY_TYPE, SCHEMA_TYPE_STRING).put(KEY_DESCRIPTION, "app, action, toggle or page."))
                                    .put("component", JSONObject().put(KEY_TYPE, SCHEMA_TYPE_STRING).put(KEY_DESCRIPTION, "Launchable component for kind app, from frecency_app_catalogue."))
                                    .put("action", JSONObject().put(KEY_TYPE, SCHEMA_TYPE_STRING).put(KEY_DESCRIPTION, "Built-in action for kind action: appDrawer, pageSearch, assistant or launcherControl."))
                                    .put("toggle", JSONObject().put(KEY_TYPE, SCHEMA_TYPE_STRING).put(KEY_DESCRIPTION, "Quick toggle for kind toggle: mcp, tsnet, accessibilityGate, notificationGate, doNotDisturb, flashlight, safeMode, shizuku, termux, tasker or connectivityCheck."))
                                    .put("pageId", JSONObject().put(KEY_TYPE, SCHEMA_TYPE_STRING).put(KEY_DESCRIPTION, "Launcher page ID for kind page."))
                                    .put("label", JSONObject().put(KEY_TYPE, SCHEMA_TYPE_STRING).put(KEY_DESCRIPTION, "Optional accessible label override.")),
                            )
                            .put(KEY_REQUIRED, org.json.JSONArray().put("kind")),
                        itemCount = 0..DikcizChromeConfiguration.MAXIMUM_CHROME_SHORTCUTS,
                    ),
                    discardQuarantinedArgument(),
                ),
                false,
            ),
            ToolDefinition(
                "frecency_frecency_get", "Read Frecency frecency configuration",
                "Read the effective frecency configuration with defaults merged: weights (frequency, recency, foreground, search, notification, burst), halfLifeDays, windowDays, pins (components, always first), tempPins (project tray with expiry), boosts, demotions, dontLearn, aliases, preset (stable/balanced/reactive/project) with effective burstCap/hysteresisMargin/churnBudgetPerDay, suggestionsEnabled, dockVariableSlotEnabled, chargingContext/bluetoothContext/calendarChip/unlockPageAutoSelect (opt-in, default off), negativeSignals/coldStartGrace/seasonalReactivation/providerConditionalRanking/catalogAliasesEnabled/newInstallBoostEnabled (default on, always reported), graphSearchEnabled/queryPriorEnabled/graphSurfacesEnabled (app-graph and query-memory learning, default off, always reported), freeze window + frozen flag, tags, notes, smartGroups, savedSearches, exclusions (never on the frequent surface), archived (launcher-archived apps; see frecency_app_archive) and hidden (packages hidden from drawer, search, dock, group previews and catalogue), plus usageAvailable and signal availability. Pins/hidden are sensitive: needs explicit command.frecencyGet, launcher.read.v3 or launcher.edit.v4; launcher.read/v2 do not include it.",
                emptyList(), true,
            ),
            ToolDefinition(
                "frecency_frecency_update", "Update Frecency frecency configuration",
                "Validated partial update of the frecency configuration; patch fields replace, absent fields keep, weights merge per-key. Bounds: weights 0..10, halfLifeDays 0.25..90, windowDays 1..90, pins at most 64, tempPins at most 32 {pin,expiresAtEpochMilliseconds,tray?}, boosts at most 256 at 0..10, demotions at most 256 at 0..1, dontLearn at most 512, aliases at most 256 lowercase-token->package, hysteresisMargin 0..2, churnBudgetPerDay 0..32, suggestionsEnabled/dockVariableSlotEnabled booleans, exclusions/hidden/archived at most 512 (archived entries {packageName,archivedAtEpochMilliseconds,androidArchiveRequested?}). 0.54/0.58 fields omitted when default/empty for downgrade compatibility. Tranche D fields: chargingContext, bluetoothContext, calendarChip, unlockPageAutoSelect, unlockPageRules[{pageId,hourStart,hourEnd,charging?,priority?}], negativeSignals, coldStartGrace, seasonalReactivation, freezeStartedAtEpochMilliseconds+freezeUntilEpochMilliseconds+freezeLabel (travel/project freeze: no learning, no decay), tags{package:[tag]}, notes{package:note}, smartGroups[{name,query}], savedSearches[{name,query}], providerConditionalRanking, catalogAliasesEnabled (everyday-word catalog aliases in search, default on), newInstallBoostEnabled (new-install search boost and dynamic Frequent new-install cell, default on; false is saved and older builds refuse that config), graphSearchEnabled (learn which apps follow each other for search, default off; true is saved and older builds refuse that config; the graph is included in backups with usage history, turning both graph switches off deletes it, and turning graphSearchEnabled back on rebuilds it from launch history), queryPriorEnabled (remember search picks per typed prefix on this phone only, never in a backup, default off; turning it off deletes it and its key), graphSurfacesEnabled (use the app graph in the taskbar and Frequent instead of today's follow signal, default off; included in backups with usage history, turning both graph switches off deletes it, and on its own this switch starts empty and learns as you go). Simulate/propose: include simulate:true in the patch to get the diff, proposalId and rank movement without saving; apply by resending without simulate. Unknown packages are allowed and flagged in unknownPackages (apps get installed later). Journaled for undo. Hide is presentation, not access control: hidden apps stay launchable by explicit component. Needs explicit command.frecencyUpdate or launcher.edit.v4. Blocked in safe mode.",
                listOf(
                    ToolArgument(
                        DikcizAutomationControlPlane.KEY_PATCH,
                        "Patch object: {simulate?, weights?, halfLifeDays?, windowDays?, pins?, tempPins?, boosts?, demotions?, dontLearn?, aliases?, preset?, hysteresisMargin?, churnBudgetPerDay?, suggestionsEnabled?, dockVariableSlotEnabled?, chargingContext?, bluetoothContext?, calendarChip?, unlockPageAutoSelect?, unlockPageRules?, negativeSignals?, coldStartGrace?, seasonalReactivation?, freezeStartedAtEpochMilliseconds?, freezeUntilEpochMilliseconds?, freezeLabel?, tags?, notes?, smartGroups?, savedSearches?, providerConditionalRanking?, catalogAliasesEnabled?, newInstallBoostEnabled?, graphSearchEnabled?, queryPriorEnabled?, graphSurfacesEnabled?, exclusions?, hidden?, archived?}. At least one field.",
                        SCHEMA_TYPE_OBJECT, true,
                    ),
                    discardQuarantinedArgument(),
                ),
                false,
            ),
            ToolDefinition(
                "frecency_frecency_explain", "Explain Frecency frecency ranking",
                "Ranked launchable apps with the per-app score breakdown: score, rank, and components (launches, decayedLaunches, daysSinceLastUsed, foregroundMinutes, searchSelections, notifications, freqScore, recencyScore, fgScore, searchScore, notificationScore, burstScore, burstCapped, activeDays, boost, demotion, adjustment (negative-signal/cold-start/seasonal multiplier), pinned, tempPinned, dontLearn, excluded, hidden, archived) plus why-labels per app, suggestions (next-app strip prediction: package/kind/why/confidence), groups (aggregate frecency order), dockVariableSlot, and a shadowEval aggregate (walk-forward replay of the on-device launch log: Hit@4/8/16, MRR, regret, search-fallback, churn, plus pairedCandidates graphSingleTransition/graphPlusCategorySemantic per-trial paired Hit@4/Hit@8/MRR/top-8-churn meanDelta with 95% CI vs the shipped ranker on identical trials (hidden/dont-learn launches enter only as tail-clear markers, never as ranked candidates, counted events or trial targets; graphSingleTransition is the flip-gate arm, requiring at least 200 evaluated trials with ci95Low above 0 and top-8 churn within budget, while graphPlusCategorySemantic is labelled flipGateEligible false and excluded from the flip gate because current category labels applied to historical trials leak label information, so it is exploratory only; aggregates only, shadow-only, no live ranking change), plus coldStartPrior totals (hand-written domain prior measured in shadow only over the first 600 log events: Hit@1/Hit@3/coverage by earlier-event slice 0/1-4/5-19/20+ for noGraph, learnedOnly and learnedPlusPrior arms on search1/search2/surface candidate lists; totals only, no app names, no live ranking, label or category use)). Scoring is day-saturated with a capped two-timescale burst term. Launch counts derive from activity-resumed usage events over the configured window; without usage access scores fall back to pins/boosts/label with usageAvailable false. Eligible apps rank first (pins, then score); excluded apps follow, flagged. Optional query filters label/package. Non-owner daysSinceLastUsed/foregroundMinutes are whole units and scores are rounded to two decimals. Hidden apps are excluded unless includeHidden is true with frecency/hidden authority. Needs explicit command.frecencyExplain or apps.read.v3.",
                listOf(optionalAppQueryArgument(), catalogueOffsetArgument(), catalogueLimitArgument(), includeHiddenArgument()),
                true,
            ),
            ToolDefinition(
                "frecency_usage_analytics", "Read aggregate app usage analytics",
                "Aggregate per-package usage over windowDays (default: configured frecency window): launches (derived from activity-resumed events), foregroundMinutes, lastUsedAt, activeDays, firstInstallTime, and trend versus the previous equal window (compareWindowDays defaults to windowDays). One row per package. Totals cover caller-visible packages before the unusedSinceDays filter (entryCount is the filtered count). Aggregates only: no raw usage events, and non-owner callers get day-coarsened lastUsedAt and firstInstallTime. unusedSinceDays keeps only apps not used for at least that many days (never-used included), with last-used known over max(windowDays, unusedSinceDays). Hidden apps are excluded unless includeHidden is true with frecency/hidden authority. Needs explicit command.usageAnalytics or apps.read.v3.",
                listOf(
                    catalogueOffsetArgument(), catalogueLimitArgument(),
                    ToolArgument(DikcizAutomationControlPlane.KEY_WINDOW_DAYS, "Analytics window in days, 1 to 90. Defaults to the configured frecency window.", SCHEMA_TYPE_INTEGER, false, minimum = 1, maximum = 90),
                    ToolArgument(DikcizAutomationControlPlane.KEY_COMPARE_WINDOW_DAYS, "Previous comparison window in days, 1 to 90. Defaults to windowDays.", SCHEMA_TYPE_INTEGER, false, minimum = 1, maximum = 90),
                    ToolArgument(DikcizAutomationControlPlane.KEY_UNUSED_SINCE_DAYS, "Keep only apps unused for at least this many days, 1 to 365 (the last-used lookback bound).", SCHEMA_TYPE_INTEGER, false, minimum = 1, maximum = DikcizUsageAnalytics.MAXIMUM_UNUSED_SINCE_DAYS),
                    includeHiddenArgument(),
                ),
                true,
            ),
            ToolDefinition(
                "frecency_gestures_get", "Read home gesture mappings",
                "Read effective home gesture mappings (base, active profile override) for swipeUp, swipeDown, swipeLeft, swipeRight, doubleTapEmpty, longPressEmpty, twoFingerSwipeUp and twoFingerSwipeDown. Actions: none, openDrawer, openSearch, selectPage, switchProfile, launchApp, toggleDnd (fires only when the mapping was pinned by a DND-authorized save; config-file/backup mappings are inert), notifications, quickSettings (Android's shade, opened with the status-bar right), recentApps, lockScreen (both run by Frecency's accessibility service when the owner has turned it on in Android; otherwise the gesture says so and does nothing else), homeMenu (the menu that holding an empty place opens), activateContextMode. These five are assigned to nothing until chosen and fire on the owner's touch only. Canvas swipes page (horizontal changes column, vertical changes row) whenever a neighbour page exists. Swipe-up, first match: from the dock or the bottom 140 dp it opens the app drawer unless swipeUp is mapped to another action (which runs) or none; content that can still scroll up scrolls; a swipeUp mapping other than openDrawer runs (openDrawer only when edgeOnly=false); a page below pages; otherwise the drawer opens, unless swipeUp is mapped to none. Other swipes yield to paging unless mapped with edgeOnly=false. Gestures never fire over dialogs, the drawer, keyguard, editing or safe mode, and outside the swipe-up drawer cases not over the dock, agent cards, chrome or widgets. Needs explicit command.gesturesGet, launcher.read.v4 or launcher.edit.v5.",
                emptyList(), true,
            ),
            ToolDefinition(
                "frecency_gestures_update", "Update home gesture mappings",
                "Validated partial update: patch {mappings?{<gesture>:{kind,pageId?,profileId?,component?,modeId?,edgeOnly?} or null to clear}}. Optional expectedConfigRevision CAS. kind also takes notifications, quickSettings, recentApps, lockScreen or homeMenu. Journaled for undo. Blocked in safe mode. Needs explicit command.gesturesUpdate or launcher.edit.v5; introducing or changing a toggleDnd mapping additionally needs the owner or explicit command.dndSet (launcher.edit.v5 alone is denied).",
                listOf(
                    ToolArgument(DikcizAutomationControlPlane.KEY_PATCH, "Patch object with a mappings object keyed by gesture name.", SCHEMA_TYPE_OBJECT, true),
                    ToolArgument(DikcizAutomationControlPlane.KEY_EXPECTED_CONFIG_REVISION, "Optional sha256: config revision CAS; mismatch fails with config_revision_conflict.", SCHEMA_TYPE_STRING, false, maximumLength = 80),
                    discardQuarantinedArgument(),
                ),
                false,
            ),
            ToolDefinition(
                "frecency_search_providers_get", "Read search provider registry",
                "Read the ordered search provider registry (apps, contacts, files, web, settings, actions) with enabled state, privacy class (localOnly, localOnlySensitive, queryLeavesDeviceOnExecute), availability and reason, plus custom action titles/aliases. File roots and the web template are private state: bundle holders see counts/redaction only; owner and explicit command.searchProvidersGet holders see values. Custom action intent payloads are never returned. Contacts/files are disabled by default; contacts is unavailable in the hardened build (no contacts permission declared). Needs explicit command.searchProvidersGet, launcher.read.v4 or launcher.edit.v5.",
                emptyList(), true,
            ),
            ToolDefinition(
                "frecency_search_providers_update", "Update search provider registry",
                "Validated partial update: patch {providers?[{id,kind,enabled,title}], customActions?[{id,title,aliases,intentAction,data}] or null, fileRoots?[absolute paths], webSearchUrlTemplate? (https URL containing {query}, plain host, no userinfo)}. Custom actions, file roots and the web template are private security-policy state, never written to the public config document; writing them needs the owner or explicit command.searchProvidersUpdate plus command.searchProviderExecute (launcher.edit.v5 edits provider enable/order only). Custom actions are a closed allowlist: VIEW with https/http/geo/market data, DIAL with tel data, SENDTO with mailto/sms/smsto data; data is required and shape-checked, no component or extras, no direct-call/settings/share actions. File roots are canonicalized and app-private/system roots are rejected. Optional expectedConfigRevision CAS. Journaled for undo (config part). Blocked in safe mode. Needs explicit command.searchProvidersUpdate or launcher.edit.v5.",
                listOf(
                    ToolArgument(DikcizAutomationControlPlane.KEY_PATCH, "Patch object: providers, customActions, fileRoots, webSearchUrlTemplate.", SCHEMA_TYPE_OBJECT, true),
                    ToolArgument(DikcizAutomationControlPlane.KEY_EXPECTED_CONFIG_REVISION, "Optional sha256: config revision CAS.", SCHEMA_TYPE_STRING, false, maximumLength = 80),
                    discardQuarantinedArgument(),
                ),
                false,
            ),
            ToolDefinition(
                "frecency_search_providers_query", "Query search providers",
                "Run one query across enabled providers and return ranked results (exact title, prefix, alias, substring, subtitle, web last; frecency score and provider order break ties within a tier). Search grammar: scope prefixes a:/g:/s:/>/c:/f:/e:/? narrow kinds (e: calendar events; calendar provider is opt-in via searchProvidersUpdate and needs calendar enrolment + READ_CALENDAR + calendar.read authority; contacts rows include call/message actions resolved at execute; files include MediaStore rows only under explicit file roots; matching is transliteration/pinyin/typo tolerant; provider order is query-class conditional when enabled, tier still dominates; saved searches and smart groups appear as Actions rows) (n: notifications parses but reports unavailable, deferred for privacy), -exclude, exact-phrase quotes, in:group and tag:name filter; app shortcuts appear as Actions results (shortcut:<package>/<id>) and settings match by fuzzy index plus synonyms. Results carry providerId, providerKind, actionId, title, subtitle, tier and score only; custom intent payloads are never returned and custom-action subtitles name the destination scheme class only (the owner drawer names the exact destination, so a spoofed title cannot present as an app or Settings result). Contacts/files providers are skipped with grant_required unless the caller also holds contacts/files authority. The web provider matches locally; the query leaves the device only on execute. Explicit command.searchProvidersQuery grant only; no bundle includes it.",
                listOf(
                    ToolArgument(DikcizAutomationControlPlane.KEY_QUERY, "Search query, at most 128 characters.", SCHEMA_TYPE_STRING, true, maximumLength = 128),
                    ToolArgument(DikcizAutomationControlPlane.KEY_LIMIT, "Maximum results, 1 to 100. Defaults to 30.", SCHEMA_TYPE_INTEGER, false, minimum = 1, maximum = 100),
                ),
                true,
            ),
            ToolDefinition(
                "frecency_search_provider_execute", "Execute a search provider result",
                "Execute one result by providerId and actionId from frecency_search_providers_query; pass the same query for the web provider. Revalidated at fire time (provider still enabled, custom action still defined, app still installed and not hidden). File results are informational and return unsupported. Outcomes are honest: launched, requested, unsupported, unavailable or permission_required, never a claimed success that did not happen. Explicit command.searchProviderExecute grant only.",
                listOf(
                    ToolArgument(DikcizAutomationControlPlane.KEY_PROVIDER_ID, "Provider id from the query result.", SCHEMA_TYPE_STRING, true, maximumLength = 80),
                    ToolArgument(DikcizAutomationControlPlane.KEY_ACTION_ID, "Action id from the query result.", SCHEMA_TYPE_STRING, true, maximumLength = 512),
                    ToolArgument(DikcizAutomationControlPlane.KEY_QUERY, "Original query; required for the web provider.", SCHEMA_TYPE_STRING, false, maximumLength = 128),
                ),
                false,
            ),
            ToolDefinition(
                "frecency_profiles_list", "List layout profiles",
                "List layout profiles (named views over the shared page set): id, title, pageIds, homePageId, selectedPageId, optional themeId/dock/gesture overrides, active profile, unassigned pages, and whether profiles are materialized (absent namespace means one implicit all-pages default profile). Pages outside the active profile are hidden from paging but remain editable; explicit selectPage to a hidden page still renders it. Needs explicit command.profilesList, launcher.read.v4 or launcher.edit.v5.",
                emptyList(), true,
            ),
            ToolDefinition(
                "frecency_profile_switch", "Switch layout profile",
                "Switch the active profile in one journaled config revision: active profile, its selected/home page and its theme apply together. dryRun returns the diff and writes nothing. Optional expectedConfigRevision CAS. Emits profileChanged. Blocked in safe mode unless dryRun. Needs explicit command.profileSwitch or launcher.edit.v5.",
                listOf(
                    ToolArgument(DikcizAutomationControlPlane.KEY_PROFILE_ID, "Profile id to activate.", SCHEMA_TYPE_STRING, true, maximumLength = 80),
                    ToolArgument(DikcizAutomationControlPlane.KEY_DRY_RUN, "Preview only: return diff, write nothing.", SCHEMA_TYPE_BOOLEAN, false),
                    ToolArgument(DikcizAutomationControlPlane.KEY_EXPECTED_CONFIG_REVISION, "Optional sha256: config revision CAS.", SCHEMA_TYPE_STRING, false, maximumLength = 80),
                ),
                false,
            ),
            ToolDefinition(
                "frecency_profiles_update", "Update layout profiles",
                "Validated partial update: patch {upsert?[profile], delete?[profileId], activeProfileId?, saveCurrentAs?{id,title}}. First update materializes the implicit default profile. Deleting the active profile requires setting another active profile in the same patch; deleting every profile is rejected. Profile pageIds must exist; unassigned pages stay listed, never silently dropped. An upsert removing the selected/home page repairs the top-level selection into the active profile. Introducing a toggleDnd gesture override additionally needs the owner or explicit command.dndSet. Optional expectedConfigRevision CAS. Journaled for undo. Blocked in safe mode. Needs explicit command.profilesUpdate or launcher.edit.v5.",
                listOf(
                    ToolArgument(DikcizAutomationControlPlane.KEY_PATCH, "Patch object: upsert, delete, activeProfileId, saveCurrentAs.", SCHEMA_TYPE_OBJECT, true),
                    ToolArgument(DikcizAutomationControlPlane.KEY_EXPECTED_CONFIG_REVISION, "Optional sha256: config revision CAS.", SCHEMA_TYPE_STRING, false, maximumLength = 80),
                    discardQuarantinedArgument(),
                ),
                false,
            ),
            ToolDefinition(
                "frecency_categories_list", "List app categories",
                "List app categories (first-class named membership lists, independent of placed widgets): id, title, member components and counts, whether categories are materialized (absent namespace means implicit categories derived from enabled app-group widgets, id = group widget id; the first categoryManage write materializes them), plus ungrouped launchable apps (label, component, packageName; hidden apps excluded without hidden authority) up to limit. An app may belong to several categories. The app drawer grouped browsing and the Frequent widget category sections render from this list. Needs explicit command.categoriesList, launcher.read.v6 or launcher.edit.v7.",
                listOf(
                    ToolArgument(DikcizAutomationControlPlane.KEY_LIMIT, "Maximum ungrouped apps to return, 1 to 512. Defaults to 512.", SCHEMA_TYPE_INTEGER, false, minimum = 1, maximum = 512),
                ),
                true,
            ),
            ToolDefinition(
                "frecency_category_suggest", "Suggest category membership",
                "Suggest a category for each ungrouped launchable app (hidden, archived and don't-learn apps excluded without hidden authority) with an on-device classifier: a bundled popular-app table, Android manifest roles and categories, a bundled known-apps table of labelled packages the popular table lacks, a bundled keyword model over package, label, description and owner notes and tags, same-developer and app-graph links (the graph only while graph search or graph surfaces are on), and similarity to existing categories. No network. New category names follow the chosen taxonomy axis (purpose when none is chosen); with axis none only existing categories are suggested. Each suggestion carries component, label, packageName, categoryId/categoryTitle when an existing category fits, suggestedNewCategory when only a new category fits, score, confidence (high/medium/low/none), evidenceTier (EXACT_POPULAR_APP, MANIFEST_AND_MODEL, EXPLICIT_MANIFEST_ROLE, KNOWN_APP, MODEL_FEATURE_HIT, DEVELOPER_OR_GRAPH_LINK, MEMBER_CENTROID or NONE) and reasons. score and confidence are ordinal encodings of evidenceTier only (100/85/80/75/60/45/40/0 and high/medium/low/none): not probabilities, not calibrated, and their gaps carry no meaning; judge a suggestion by its tier and reasons. Suggest-only: nothing is applied without the owner. Pinned, dismissed or hand-removed memberships are suppressed. Suggestions are advisory: a launcher.edit.v7 token proposes them with frecency_category_manage action=propose for the owner to apply in Review suggestions; direct assign/create needs the owner or an explicit command.categoryManage.action.* grant. Needs explicit command.categorySuggest, launcher.read.v6 or launcher.edit.v7.",
                listOf(
                    ToolArgument(DikcizAutomationControlPlane.KEY_LIMIT, "Maximum suggestions to return, 1 to 512. Defaults to 512.", SCHEMA_TYPE_INTEGER, false, minimum = 1, maximum = 512),
                ),
                true,
            ),
            ToolDefinition(
                "frecency_category_manage", "Manage app categories",
                "Propose category memberships, or (owner/explicit grant only) create, rename, delete and assign apps to categories. action propose: exactly one of categoryId (existing category) or title (new category), plus proposals [{component, reason}] for up to 200 apps, reason at most 200 characters per app; proposing changes nothing by itself, the rows wait up to 14 days in Review suggestions for the owner to apply (Undo works), hidden/archived/dismissed/pinned apps are skipped and counted without being named, and the reply counts proposed and skipped. action create: title, optional categoryId (slug derived from title when omitted) and optional initial components. rename: categoryId and title. delete: categoryId and confirm true; members become ungrouped, placed app-group tiles are untouched. assign/unassign: categoryId plus component or components (idempotent; an app may be in several categories). Membership is per app copy (a work copy pkg/cls#u<serial> is distinct from the personal copy). The first write materializes implicit app-group-derived categories. Optional expectedConfigRevision CAS. Direct writes are journaled for undo and return the full category list with ungrouped apps; propose returns counts only. Blocked in safe mode. launcher.edit.v7 may only propose; direct create, rename, delete, assign and unassign need the owner or an explicit command.categoryManage.action.* grant.",
                listOf(
                    manageActionArgument("create, rename, delete, assign, unassign, or propose"),
                    ToolArgument(DikcizAutomationControlPlane.KEY_CATEGORY_ID, "Category id from frecency_categories_list. Required except create, where it optionally names the new category.", SCHEMA_TYPE_STRING, false, maximumLength = 80),
                    ToolArgument(DikcizAutomationControlPlane.KEY_TITLE, "Category title for create/rename, at most 120 characters.", SCHEMA_TYPE_STRING, false, maximumLength = 120),
                    appComponentArgument().copy(isRequired = false),
                    ToolArgument(
                        DikcizAutomationControlPlane.KEY_COMPONENTS,
                        "Components for create (initial members) or assign/unassign, from frecency_app_catalogue.",
                        SCHEMA_TYPE_ARRAY, false,
                        items = JSONObject().put(KEY_TYPE, SCHEMA_TYPE_STRING)
                            .put(KEY_SCHEMA_MAX_LENGTH, DikcizAutomationControlPlane.MAXIMUM_COMPONENT_CHARACTERS),
                        itemCount = 1..DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS,
                    ),
                    ToolArgument(
                        DikcizAutomationControlPlane.KEY_PROPOSALS,
                        "For action propose: up to 200 {component, reason} objects; reason is plain text of at most 200 characters shown to the owner in Review suggestions.",
                        SCHEMA_TYPE_ARRAY, false,
                        items = JSONObject().put(KEY_TYPE, SCHEMA_TYPE_OBJECT),
                        itemCount = 1..DikcizCategoryProposals.MAXIMUM_PER_PROPOSE,
                    ),
                    confirmArgument(),
                    ToolArgument(DikcizAutomationControlPlane.KEY_EXPECTED_CONFIG_REVISION, "Optional sha256: config revision CAS; mismatch fails with config_revision_conflict.", SCHEMA_TYPE_STRING, false, maximumLength = 80),
                    discardQuarantinedArgument(),
                ),
                false, isDestructive = true,
            ),
            ToolDefinition(
                "frecency_dnd_get", "Read Do Not Disturb state",
                "Read the Do Not Disturb interruption filter (all, priority, none, alarms), whether notification-policy access is granted, whether DND can be set, and the Settings recovery action when access is ungranted. ACCESS_NOTIFICATION_POLICY is special access: owner-granted and revocable in Android Settings, default ungranted, and it grants no notification content access. Needs explicit command.dndGet or device.read.v2.",
                emptyList(), true,
            ),
            ToolDefinition(
                "frecency_dnd_set", "Set Do Not Disturb filter",
                "Set the Do Not Disturb interruption filter (all, priority, none, alarms). Requires owner-granted notification-policy access; without it the result is permission_required with the Settings recovery action and nothing changes. Outcomes: applied (verified by re-read), requested, permission_required, unavailable. Explicit command.dndSet grant only; no bundle includes it. Blocked in safe mode.",
                listOf(
                    ToolArgument(DikcizAutomationControlPlane.KEY_FILTER, "Interruption filter: all, priority, none or alarms.", SCHEMA_TYPE_STRING, true, maximumLength = 32),
                ),
                false,
            ),
            ToolDefinition(
                "frecency_listener_keepalive_get", "Read listener keepalive state",
                "Read whether the foreground-service keepalive that holds Frecency at foreground " +
                    "importance for the MCP and WebSocket listeners is enabled, whether it is " +
                    "running, and whether the listeners themselves are up. The keepalive only " +
                    "protects the process; the listeners live in the home activity.",
                emptyList(), true,
            ),
            ToolDefinition(
                "frecency_listener_keepalive_set", "Set listener keepalive",
                "Enable or disable the foreground-service keepalive (ongoing notification) that " +
                    "keeps the MCP and WebSocket listeners reachable while other apps are " +
                    "foreground. Disabling stops the service immediately and persists; Android " +
                    "may then kill the listeners until Home is reopened. Enabling starts it " +
                    "while the listeners are up. Also available in control settings and from " +
                    "the notification Stop action.",
                listOf(
                    ToolArgument(DikcizAutomationControlPlane.KEY_ENABLED, "True to keep the listeners reachable in the background, false to opt out.", SCHEMA_TYPE_BOOLEAN, true),
                ),
                false,
            ),
            ToolDefinition(TOOL_WIDGET_MOVE, "Move Frecency widget", "Move one widget to an explicit grid rectangle. Rejects with grid_collision or grid_bounds and writes nothing.", listOf(widgetAddressArgument(), cellArgument()), false),
            ToolDefinition(TOOL_WIDGET_RESIZE, "Resize Frecency widget", "Resize one widget to an explicit grid rectangle. Rejects with grid_collision or grid_bounds and writes nothing.", listOf(widgetAddressArgument(), cellArgument()), false),
            ToolDefinition(TOOL_HTML_WIDGET_RENDERER_CRASH, "Test HTML renderer recovery", "Crash one rendered HTML widget through Android's documented WebView test URL, then report the normal renderer-loss recovery through local logs.", listOf(widgetAddressArgument()), false),
            ToolDefinition(
                "frecency_page_manage", "Manage Frecency pages",
                "Page structure management. action create: optional pageId reference page (default selected), title, axis horizontal|vertical (default horizontal) and side before|after (default after); the new empty page is selected. " +
                    "delete: pageId and confirm true; refuses the last page, a locked page, or a page containing a locked widget; widgets on the page are deleted with it. " +
                    "rename: pageId and title. move: pageId and direction left|right|up|down, swapping with the neighbouring page. " +
                    "lock: pageId and locked. setHome: pageId. Locked pages refuse rename, move and delete. Blocked in safe mode. " +
                    "Returns the page record with address, position, lock, home/selected state and counts. Page moves change widget addresses; rediscover them with frecency_home_get.",
                listOf(
                    manageActionArgument("create, delete, rename, move, lock, or setHome"),
                    pageIDArgument().copy(isRequired = false),
                    groupTitleArgument(),
                    pageAxisArgument(), pageSideArgument(), pageDirectionArgument(),
                    lockedArgument(), confirmArgument(),
                    discardQuarantinedArgument(),
                ),
                false, isDestructive = true,
            ),
            ToolDefinition(
                "frecency_widget_manage", "Manage Frecency widget",
                "Widget structure management by widgetAddress from frecency_home_get or frecency_widget_get. " +
                    "action delete: confirm true; provider widgets release their appWidgetId; the echoed title is null for a hidden placed app/provider widget without hidden authority. " +
                    "action patch: at least one of title, enabled, locked, style (object, or null to clear the override), " +
                    "size {columnSpan?, rowSpan?} (every type: resize anchored at the current cell, " +
                    "either span may be omitted, validated against the grid and collisions like " +
                    "frecency_widget_resize), " +
                    "options {columns?, iconSizeDp?, showLabels?} (unified icon-grid density: " +
                    "columns 2 to 8 or null for auto, iconSizeDp 24 to 96 or null for auto, " +
                    "showLabels boolean or null for the default; html stores it in state.options, " +
                    "suggestions/appGroup render it natively, app takes iconSizeDp/showLabels only, " +
                    "provider widgets reject options as they have no icon grid; size and " +
                    "options are reported by frecency_widget_get and frecency_home_get for every widget), " +
                    "component (app widgets only: retarget), displayStyle (app only: iconLabel, button, buttonIconLabel), " +
                    "components (appGroup only: 1 to 32 unique components in configured order), autoSort (appGroup only: true frecency+prediction member order, false configured order, null global chrome groupAutoSort default; reported by frecency_widget_get), " +
                    "showTitle (HTML widgets only: native title label above the widget, default false; reported by frecency_widget_get), " +
                    "showWhyLabels, maxCount, ranking and layoutMode (suggestions widgets only: why-label visibility, default true; a 1 to 8 cap, 1 to 12 with layoutMode \"grid\", or null for span-derived Auto; ranking \"dynamic\" for dynamic Frequent ranking of this widget or null for today's ranking, written to the saved config only as \"dynamic\", which older builds refuse; layoutMode \"grid\" for the 4x3 grid or null, written only as \"grid\", which older builds refuse; all reported by frecency_widget_get), " +
                                        "Title patch also renames provider widgets. " +
                    "Fields invalid for the widget type are rejected. " +
                    "action saveToLibrary: HTML widgets only, packageId names the template; replacing an existing package needs confirm true. " +
                    "A locked page or widget refuses delete and patch, except a patch whose only field is locked false. Blocked in safe mode.",
                listOf(
                    manageActionArgument("delete, patch, or saveToLibrary"),
                    widgetAddressArgument(),
                    confirmArgument(), groupTitleArgument(), enabledArgument(), lockedArgument(),
                    styleArgument(), appComponentArgument().copy(isRequired = false),
                    displayStyleArgument(), groupComponentsArgument(), packageIDArgument(),
                    showTitleArgument(), showWhyLabelsArgument(),
                    maxCountArgument(), rankingArgument(),
                    layoutModeArgument(),
                    autoSortArgument(),
                    widgetSizeArgument(), widgetOptionsArgument(),
                ),
                false, isDestructive = true,
            ),
            ToolDefinition(
                "frecency_theme_apply", "Apply Frecency theme",
                "Apply a themeId from frecency_launcher_catalogue. Like the native theme picker this clears the launcher background, widget style defaults and per-widget style overrides, except overrides on locked pages and locked widgets are preserved and counted in preservedStyleOverrides. Blocked in safe mode.",
                listOf(themeIDArgument()), false,
            ),
            ToolDefinition(
                "frecency_launcher_catalogue", "Read Frecency launcher catalogue",
                "Read widget-library template packages (packageId, title, description, defaultSpan, heightMode), addable widget types, themes with the selected theme and its clean/modified/missing state, bundled/system/local font IDs and files, wallpaper files, and page/widget/title limits. Template source is not included; instantiate with frecency_add_widget packageId.",
                emptyList(), true,
            ),
            ToolDefinition(
                "frecency_provider_catalogue", "List Android provider widgets",
                "List installed Android app-widget providers with provider component, package, label, description, minimum and target-cell sizes, and configurable/reconfigurable flags. Optional query filters on label and package; offset/limit page the result (follow nextOffset while hasMore).",
                listOf(optionalAppQueryArgument(), catalogueOffsetArgument(), catalogueLimitArgument()), true,
            ),
            ToolDefinition(
                "frecency_provider_manage", "Manage Android provider widget",
                "action add: provider component from frecency_provider_catalogue, optional pageId (default selected) and title. " +
                    "Binding or provider configuration may need the phone owner's approval, so the result state is added, bind_approval_pending or configuration_pending; verify with frecency_home_get before claiming the widget exists. Only one provider add may be pending. " +
                    "action reconfigure: widgetAddress of a provider widget with a configuration activity; opens it on the phone and reports configuration_pending. Locked pages/widgets refuse. The echoed provider component (and default title on add) is null for a hidden provider without hidden authority. Blocked in safe mode.",
                listOf(
                    manageActionArgument("add or reconfigure"),
                    providerArgument(), pageIDArgument().copy(isRequired = false),
                    groupTitleArgument(), widgetAddressArgument().copy(isRequired = false),
                ),
                false,
            ),
        ) + fileToolDefinitions()

        private fun fileToolDefinitions(): List<ToolDefinition> {
            return DikcizFileCommands.TOOLS.map { (tool, command) ->
                val arguments = DikcizFileCommands.FIELDS.getValue(command).sorted().map { field ->
                    val fieldType = when (field) {
                        DikcizFileCommands.KEY_OFFSET, DikcizFileCommands.KEY_LIMIT,
                        DikcizFileCommands.KEY_OVERWRITE, DikcizFileCommands.KEY_PARENTS,
                        DikcizFileCommands.KEY_HASH -> SCHEMA_TYPE_BOOLEAN
                        else -> SCHEMA_TYPE_STRING
                    }
                    ToolArgument(
                        field,
                        FILE_FIELD_DESCRIPTIONS.getValue(field),
                        fieldType,
                        field in DikcizFileCommands.REQUIRED_FIELDS.getValue(command),
                    )
                }
                ToolDefinition(
                    tool,
                    command,
                    FILE_TOOL_DESCRIPTIONS.getValue(command),
                    arguments,
                    command in DikcizFileCommands.READ_ONLY_TYPES,
                )
            }
        }

        const val TOOL_ADD_WIDGET = "frecency_add_widget"
        const val TOOL_GRID_SET = "frecency_grid_set"
        const val TOOL_APP_ACTION = "frecency_app_action"
        const val TOOL_OPEN_AUTOMATION_SETUP = "frecency_open_automation_setup"
        const val TOOL_APP_CATALOGUE = "frecency_app_catalogue"
        const val TOOL_CONTROL_STATUS = "frecency_control_status"
        const val TOOL_HTML_WIDGET_RENDERER_CRASH = "frecency_html_widget_renderer_crash"
        const val TOOL_REMOTE_AUTH_DISABLE = "frecency_remote_auth_disable"
        const val TOOL_WIDGET_MOVE = "frecency_widget_move"
        const val TOOL_WIDGET_RESIZE = "frecency_widget_resize"
        const val TOOL_REMOTE_AUTH_ENABLE = "frecency_remote_auth_enable"
        const val TOOL_REMOTE_AUTH_STATUS = "frecency_remote_auth_status"

        val REMOTE_AUTH_CHALLENGE_HEADER = mapOf(
            HEADER_WWW_AUTHENTICATE to "Bearer realm=\"Frecency\"",
        )

        const val ERROR_READ_ONLY_VIOLATION = "read_only_violation"

        internal fun requireReadOnlyCommand(commandType: String, request: JSONObject) {
            // Selector-cell verdict first (T2-1): mixed types such
            // as fileManage stat/search or profileSwitch dryRun=true
            // are read-only operations even though their tool
            // definition is not readOnly overall; their write
            // variants stay blocked. Tool-definition verdict kept
            // for types with no registry cell distinction.
            val cell = DikcizCommandRegistry.cellFor(
                commandType,
                DikcizCommandRegistry.selectors(commandType, request),
            )
            val allowed = cell?.readOnly == true ||
                TOOL_DEFINITIONS.any { it.readOnly && TOOL_COMMANDS[it.name] == commandType } ||
                commandType in DikcizNativeCommands.READ_ONLY_TYPES
            if (!allowed || request.optBoolean(DikcizPermissionRequests.KEY_AUTO_REQUEST)) {
                throw DikcizAutomationRequestException(
                    ERROR_READ_ONLY_VIOLATION,
                    "Read-only mode blocks this operation.",
                )
            }
        }

        // Tools are listed as frecency_*; the pre-0.53 dikciz_* names
        // remain accepted in calls so existing clients keep working.
        fun normalizeToolName(name: String): String =
            if (name.startsWith("dikciz_")) "frecency_" + name.removePrefix("dikciz_") else name

        fun toolNameForCommand(commandType: String): String? {
            return TOOL_COMMANDS.entries.firstOrNull { it.value == commandType }?.key
        }

        private fun safeModeArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_SAFE_MODE,
            "Restart into safe mode. Defaults to false. Entering safe mode needs the launcher.safeMode grant; leaving it needs command.restart.",
            SCHEMA_TYPE_BOOLEAN,
            false,
        )

        private fun manageActionArgument(actions: String): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_ACTION,
            "One of $actions.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_ACTION_CHARACTERS,
        )

        private fun confirmArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_CONFIRM,
            "Must be true for destructive actions (page/widget delete, replacing a library package).",
            SCHEMA_TYPE_BOOLEAN,
            false,
        )

        private fun lockedArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_LOCKED,
            "New lock state. Required for pageManage lock; optional patch field for widgetManage.",
            SCHEMA_TYPE_BOOLEAN,
            false,
        )

        private fun enabledArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_ENABLED,
            "New enabled state for widgetManage patch.",
            SCHEMA_TYPE_BOOLEAN,
            false,
        )

        private fun pageAxisArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_AXIS,
            "pageManage create axis: horizontal or vertical. Defaults to horizontal.",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_ACTION_CHARACTERS,
        )

        private fun pageSideArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_SIDE,
            "pageManage create side: before or after the rail extremity. Defaults to after.",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_ACTION_CHARACTERS,
        )

        private fun pageDirectionArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_DIRECTION,
            "pageManage move direction: left, right, up, or down.",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_ACTION_CHARACTERS,
        )

        private fun styleArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_STYLE,
            "Widget style override object in configuration style shape, or null to clear it. See frecency_widget_get style output.",
            SCHEMA_TYPE_OBJECT,
            false,
        )

        private fun displayStyleArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_DISPLAY_STYLE,
            "App widget display style: iconLabel, button, or buttonIconLabel.",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_ACTION_CHARACTERS,
        )

        private fun showTitleArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_SHOW_TITLE,
            "HTML widget native title label visibility for widgetManage patch (default false).",
            SCHEMA_TYPE_BOOLEAN,
            false,
        )

        private fun showWhyLabelsArgument(): ToolArgument =
            ToolArgument(
                DikcizAutomationControlPlane.KEY_SHOW_WHY_LABELS,
                "Suggestions widget why-label visibility for widgetManage patch (default true).",
                SCHEMA_TYPE_BOOLEAN,
                false,
            )

        private fun autoSortArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_AUTO_SORT,
            "App-group member auto-sort for widgetManage patch: true forces frecency+prediction order, false keeps configured order, null follows the global chrome groupAutoSort default.",
            SCHEMA_TYPE_BOOLEAN,
            false,
        )

        private fun maxCountArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_MAX_COUNT,
            "Suggestions widget maximum shown count for widgetManage patch: 1 to 8 (1 to 12 with layoutMode grid), or null for Auto (span-derived capacity).",
            SCHEMA_TYPE_INTEGER,
            false,
            minimum = DikcizSuggestionsWidgetCodec.MINIMUM_MAX_COUNT,
            maximum = DikcizSuggestions
                .MAXIMUM_GRID_WIDGET_SUGGESTIONS,
        )

        private fun layoutModeArgument(): ToolArgument =
            ToolArgument(
                DikcizAutomationControlPlane.KEY_LAYOUT_MODE,
                "Suggestions widget layout for widgetManage patch: \"grid\" is the Shape A 4 x 3 grid (up to 12 cells, 48dp icons, one-line labels), null restores the shipped layout (the default, never written). Older builds refuse a saved grid configuration.",
                SCHEMA_TYPE_STRING,
                false,
                maximumLength = 32,
            )

        private fun rankingArgument(): ToolArgument =
            ToolArgument(
                DikcizAutomationControlPlane.KEY_RANKING,
                "Suggestions widget ranking for widgetManage patch: \"dynamic\" enables dynamic Frequent ranking for this widget, null restores today's ranking (the default, never written).",
                SCHEMA_TYPE_STRING,
                false,
                maximumLength = 32,
            )

        private fun widgetSizeArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_SIZE,
            "Unified widget size for widgetManage patch, every type: {columnSpan?, rowSpan?} " +
                "grid spans, either may be omitted to keep it. Resizes anchored at the current " +
                "cell; grid_bounds/grid_collision reject and write nothing, like frecency_widget_resize.",
            SCHEMA_TYPE_OBJECT,
            false,
            properties = JSONObject()
                .put(
                    DikcizAutomationControlPlane.KEY_COLUMN_SPAN,
                    JSONObject().put(KEY_TYPE, SCHEMA_TYPE_INTEGER)
                        .put(KEY_DESCRIPTION, "New column span, 1 to ${DikcizNativeGrid.MAXIMUM_COLUMNS}.")
                        .put(KEY_MINIMUM, DikcizGridRectangle.MINIMUM_SPAN)
                        .put(KEY_MAXIMUM, DikcizNativeGrid.MAXIMUM_COLUMNS),
                )
                .put(
                    DikcizAutomationControlPlane.KEY_ROW_SPAN,
                    JSONObject().put(KEY_TYPE, SCHEMA_TYPE_INTEGER)
                        .put(KEY_DESCRIPTION, "New row span, 1 to ${DikcizNativeGrid.MAXIMUM_ROWS}.")
                        .put(KEY_MINIMUM, DikcizGridRectangle.MINIMUM_SPAN)
                        .put(KEY_MAXIMUM, DikcizNativeGrid.MAXIMUM_ROWS),
                ),
        )

        private fun widgetOptionsArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_OPTIONS,
            "Unified icon-grid options for widgetManage patch: {columns?, iconSizeDp?, " +
                "showLabels?}; omitted fields keep their value, null resets to auto/default. " +
                "HTML stores options in state.options (selfWidget.state.options); suggestions " +
                "and appGroup render columns/iconSizeDp/showLabels natively; app accepts " +
                "iconSizeDp/showLabels only; provider widgets reject options (no " +
                "icon grid). Reported by frecency_widget_get/home_get with a supported flag.",
            SCHEMA_TYPE_OBJECT,
            false,
            properties = JSONObject()
                .put(
                    DikcizWidgetOptionsCodec.COLUMNS_KEY,
                    JSONObject().put(KEY_TYPE, SCHEMA_TYPE_INTEGER)
                        .put(
                            KEY_DESCRIPTION,
                            "Icon-grid columns " +
                                "${DikcizWidgetOptionsCodec.MINIMUM_COLUMNS} to " +
                                "${DikcizWidgetOptionsCodec.MAXIMUM_COLUMNS}, or null for auto.",
                        )
                        .put(KEY_MINIMUM, DikcizWidgetOptionsCodec.MINIMUM_COLUMNS)
                        .put(KEY_MAXIMUM, DikcizWidgetOptionsCodec.MAXIMUM_COLUMNS),
                )
                .put(
                    DikcizWidgetOptionsCodec.ICON_SIZE_DP_KEY,
                    JSONObject().put(KEY_TYPE, SCHEMA_TYPE_INTEGER)
                        .put(
                            KEY_DESCRIPTION,
                            "Icon size in dp " +
                                "${DikcizWidgetOptionsCodec.MINIMUM_ICON_SIZE_DP} to " +
                                "${DikcizWidgetOptionsCodec.MAXIMUM_ICON_SIZE_DP}, or null for auto.",
                        )
                        .put(KEY_MINIMUM, DikcizWidgetOptionsCodec.MINIMUM_ICON_SIZE_DP)
                        .put(KEY_MAXIMUM, DikcizWidgetOptionsCodec.MAXIMUM_ICON_SIZE_DP),
                )
                .put(
                    DikcizWidgetOptionsCodec.SHOW_LABELS_KEY,
                    JSONObject().put(KEY_TYPE, SCHEMA_TYPE_BOOLEAN)
                        .put(
                            KEY_DESCRIPTION,
                            "Show app labels under icons, or null for the default (true). " +
                                "Why-labels stay separate (showWhyLabels).",
                        ),
                ),
        )

        private fun packageIDArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_PACKAGE_ID,
            "Widget-library template package ID from frecency_launcher_catalogue. For addWidget it instantiates the template; for widgetManage saveToLibrary it names the saved package.",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_PACKAGE_ID_CHARACTERS,
        )

        private fun themeIDArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_THEME_ID,
            "Theme ID from frecency_launcher_catalogue.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_SEMANTIC_ID_CHARACTERS,
        )

        private fun providerArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_PROVIDER,
            "Provider component from frecency_provider_catalogue, such as com.example/com.example.WidgetProvider.",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_COMPONENT_CHARACTERS,
        )

        private fun catalogueOffsetArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_OFFSET,
            "Entries to skip. Defaults to 0; follow nextOffset while hasMore.",
            SCHEMA_TYPE_INTEGER,
            false,
            minimum = 0,
            maximum = DikcizAutomationControlPlane.MAXIMUM_CATALOGUE_OFFSET,
            defaultValue = 0,
        )

        private fun catalogueLimitArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_LIMIT,
            "Maximum entries to return. Defaults to 512.",
            SCHEMA_TYPE_INTEGER,
            false,
            minimum = 1,
            maximum = DikcizAutomationControlPlane.MAXIMUM_CATALOGUE_LIMIT,
            defaultValue = DikcizAutomationControlPlane.MAXIMUM_CATALOGUE_LIMIT,
        )

        private fun appCatalogueSortArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_SORT,
            "Sort order: label (default), foreground (descending foregroundMilliseconds) or frecency (model score; T3 grant required).",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_ACTION_CHARACTERS,
        )

        private fun includeHiddenArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_INCLUDE_HIDDEN,
            "Include hidden apps (flagged hidden). Defaults to false. Requires frecency/hidden authority; plain apps.read/launcher.read holders are denied.",
            SCHEMA_TYPE_BOOLEAN,
            false,
        )

        private fun usageWindowDaysArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_WINDOW_DAYS,
            "Foreground-usage window in days. Defaults to 7.",
            SCHEMA_TYPE_INTEGER,
            false,
            minimum = DikcizAutomationControlPlane.MINIMUM_USAGE_WINDOW_DAYS,
            maximum = DikcizAutomationControlPlane.MAXIMUM_USAGE_WINDOW_DAYS,
            defaultValue = DikcizAppUsage.WINDOW_DAYS,
        )

        private fun optionalAppQueryArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_QUERY,
            "Case-insensitive filter matched against the app label and its package name.",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_APP_QUERY_CHARACTERS,
        )

        private fun appActionArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_ACTION,
            "One of launch, addShortcut, appInfo, uninstall, forceStop.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_APP_ACTION_CHARACTERS,
        )

        private fun appComponentArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_COMPONENT,
            "Flattened Android component from frecency_app_catalogue, such as com.example/com.example.MainActivity.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_COMPONENT_CHARACTERS,
        )

        private fun streamTimeoutArgument(): ToolArgument = ToolArgument(
            DikcizShellStreams.KEY_TIMEOUT,
            "Deadline in milliseconds. Zero, the default, keeps streaming until stopped or disconnected.",
            SCHEMA_TYPE_INTEGER,
            false,
            minimum = 0,
            maximum = Int.MAX_VALUE,
            defaultValue = 0,
        )

        private fun streamChunkArgument(): ToolArgument = ToolArgument(
            DikcizShellStreams.KEY_CHUNK_BYTES,
            "Maximum bytes per output chunk. Output is base64 encoded without a total output limit.",
            SCHEMA_TYPE_INTEGER,
            false,
            minimum = 1,
            maximum = DikcizShellStreams.MAXIMUM_CHUNK_BYTES,
            defaultValue = DikcizShellStreams.DEFAULT_CHUNK_BYTES,
        )

        private fun compactArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_COMPACT,
            "Capped usable-elements answer instead of the full snapshot. Defaults to false.",
            SCHEMA_TYPE_BOOLEAN,
            false,
        )

        private fun sinceFingerprintArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_SINCE_FINGERPRINT,
            "Fingerprint from a previous compact answer; requires compact:true. Unchanged screens answer in one line.",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = DikcizCompactSnapshot.FINGERPRINT_HEX_CHARS,
        )

        private fun semanticIDArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_SEMANTIC_ID,
            "Stable Frecency semantic ID from frecency_snapshot.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_SEMANTIC_ID_CHARACTERS,
        )

        private fun accessibilitySnapshotIDArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_SNAPSHOT_ID,
            "Opaque snapshot ID returned by frecency_accessibility_snapshot.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_ACCESSIBILITY_SNAPSHOT_ID_CHARACTERS,
        )

        private fun accessibilityNodeIDArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_NODE_ID,
            "Node ID from the same accessibility snapshot.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_ACCESSIBILITY_NODE_ID_CHARACTERS,
        )

        private fun accessibilityActionArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_ACTION,
            "Node action from the snapshot. Copy and paste use the Android clipboard and require a focused node.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_ACCESSIBILITY_ACTION_CHARACTERS,
        )

        private fun optionalAccessibilityTextArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_TEXT,
            "Required only for setText. Omit for every other action.",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_TEXT_CHARACTERS,
        )

        private fun pageIDArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_PAGE_ID,
            "Stable Frecency page ID from frecency_snapshot.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_SEMANTIC_ID_CHARACTERS,
        )


        private fun sourceWidgetAddressArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_SOURCE_WIDGET_ADDRESS,
            "Stable source HTML widget address in 1H2V-widget-id form.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_SEMANTIC_ID_CHARACTERS,
        )

        private fun actionsArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_ACTIONS,
            "Non-empty typed action array for HTML widgets.",
            SCHEMA_TYPE_ARRAY,
            true,
        )

        private fun widgetAddressArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS,
            "Stable Frecency widget address in 1H2V-widget-id form.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_SEMANTIC_ID_CHARACTERS,
        )

        private fun gridColumnsArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_COLUMNS,
            "Grid columns for every page.",
            SCHEMA_TYPE_INTEGER,
            true,
            minimum = DikcizNativeGrid.MINIMUM_COLUMNS,
            maximum = DikcizNativeGrid.MAXIMUM_COLUMNS,
        )

        private fun gridRowsArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_ROWS,
            "Grid rows for every page.",
            SCHEMA_TYPE_INTEGER,
            true,
            minimum = DikcizNativeGrid.MINIMUM_ROWS,
            maximum = DikcizNativeGrid.MAXIMUM_ROWS,
        )

        private fun gridGapArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_GAP_DP,
            "Gap between cells in density pixels.",
            SCHEMA_TYPE_INTEGER,
            true,
            minimum = DikcizNativeGrid.MINIMUM_GAP_DP,
            maximum = DikcizNativeGrid.MAXIMUM_GAP_DP,
        )

        private fun gridOuterPaddingArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_OUTER_PADDING_DP,
            "Padding between the page edge and the grid in density pixels.",
            SCHEMA_TYPE_INTEGER,
            true,
            minimum = DikcizNativeGrid.MINIMUM_OUTER_PADDING_DP,
            maximum = DikcizNativeGrid.MAXIMUM_OUTER_PADDING_DP,
        )

        private fun widgetTypeArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_WIDGET_TYPE,
            "Item type to create: html, appGroup, or suggestions (next-app suggestions widget, span-aware). The categories widget was removed; placed legacy copies migrate on load to grouped drawer browsing.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_SEMANTIC_ID_CHARACTERS,
        )

        private fun groupTitleArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_TITLE,
            "Optional appGroup label. Omit it to use the default label.",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = HomeConfigStore.HARD_MAXIMUM_TITLE_CHARACTERS,
        )

        private fun groupComponentsArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_COMPONENTS,
            "Required for appGroup. Unique Android component strings from frecency_app_catalogue, in display order.",
            SCHEMA_TYPE_ARRAY,
            false,
            items = JSONObject().put(KEY_TYPE, SCHEMA_TYPE_STRING)
                .put(KEY_SCHEMA_MAX_LENGTH, DikcizAutomationControlPlane.MAXIMUM_COMPONENT_CHARACTERS),
            itemCount = AppGroupLimits.MINIMUM_COMPONENTS..AppGroupLimits.MAXIMUM_COMPONENTS,
        )

        private fun cellArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_CELL,
            "Grid rectangle with column, row, columnSpan, and rowSpan.",
            SCHEMA_TYPE_OBJECT,
            true,
        )

        private fun scrollDeltaArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_DELTA_Y,
            "Vertical pixel delta. Positive moves down.",
            SCHEMA_TYPE_INTEGER,
            true,
            DikcizAutomationControlPlane.MINIMUM_SCROLL_DELTA,
            DikcizAutomationControlPlane.MAXIMUM_SCROLL_DELTA,
        )

        private fun textArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_TEXT,
            "New editable input or text widget value.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_TEXT_CHARACTERS,
        )

        private fun expectedRevisionArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_EXPECTED_REVISION,
            "Optional CAS guard: structural configRevision the caller last read. Mismatch fails with revision_conflict.",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = 80,
        )

        private fun discardQuarantinedArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_DISCARD_QUARANTINED,
            "Owner only: explicitly discard quarantined (broken, set-aside) saved items this write would delete or overwrite; raw files are archived first. Without it such writes fail with configuration_quarantined or namespace_quarantined; scoped tokens fail with owner_required_to_discard_quarantine.",
            SCHEMA_TYPE_BOOLEAN,
            false,
        )

        private fun allowWithoutUndoArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_ALLOW_WITHOUT_UNDO,
            "Owner only: proceed even when the undo pre-image exceeds the journal cap.",
            SCHEMA_TYPE_BOOLEAN,
            false,
        )

        private fun configArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_CONFIG,
            "Complete Frecency configuration document.",
            SCHEMA_TYPE_OBJECT,
            true,
        )

        private fun timeoutArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_TIMEOUT_MILLISECONDS,
            "Maximum time to wait for the semantic ID, in milliseconds.",
            SCHEMA_TYPE_INTEGER,
            true,
            DikcizAutomationControlPlane.MINIMUM_WAIT_TIMEOUT_MILLISECONDS,
            DikcizAutomationControlPlane.MAXIMUM_WAIT_TIMEOUT_MILLISECONDS,
        )

        private fun packageNameArgument(): ToolArgument = ToolArgument(
            DikcizDeviceInspection.KEY_PACKAGE_NAME,
            "Installed Android package name.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizDeviceInspection.MAXIMUM_PACKAGE_NAME_CHARACTERS,
        )

        private fun shellCommandArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_COMMAND,
            "Command run by Frecency. Runs in the app sandbox by default; pass root=true or backend=root (with the phone-only Root gate on) for su.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_SHELL_COMMAND_CHARACTERS,
        )

        private fun shellTimeoutArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_TIMEOUT_MILLISECONDS,
            "Command timeout in milliseconds. Defaults to 30000.",
            SCHEMA_TYPE_INTEGER,
            false,
            1,
            DikcizPrivilegedShell.MAXIMUM_SHELL_TIMEOUT_MILLISECONDS,
            defaultValue = DikcizPrivilegedShell.DEFAULT_SHELL_TIMEOUT_MILLISECONDS.toInt(),
        )

        private fun shellOutputArgument(): ToolArgument = ToolArgument(
            DikcizPrivilegedShell.KEY_MAX_OUTPUT_BYTES,
            "Maximum combined stdout and stderr bytes. Defaults to 65536; maximum 1048576.",
            SCHEMA_TYPE_INTEGER,
            false,
            1,
            DikcizPrivilegedShell.MAXIMUM_SHELL_OUTPUT_BYTES,
            defaultValue = DikcizPrivilegedShell.DEFAULT_SHELL_OUTPUT_BYTES,
        )

        private fun rootArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_ROOT,
            "Legacy spelling: true runs through su, false/absent runs as the launcher app user. Prefer backend; a root value contradicting backend is rejected.",
            SCHEMA_TYPE_BOOLEAN,
            false,
        )

        private fun shellBackendArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_BACKEND,
            "Shell identity: app, root or shizuku (ADB shell uid 2000, owner-gated bridge).",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = 16,
        )

        private fun intentTypeArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_INTENT_TYPE,
            "Intent dispatch mode: activity or broadcast.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_INTENT_TYPE_CHARACTERS,
        )

        private fun intentDataArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_INTENT_DATA,
            "Optional absolute Android intent data URI, such as an HTTPS browser destination.",
            SCHEMA_TYPE_STRING,
            false,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_INTENT_ACTION_CHARACTERS,
        )

        private fun actionArgument(): ToolArgument = ToolArgument(
            DikcizAutomationControlPlane.KEY_ACTION,
            "Android intent action.",
            SCHEMA_TYPE_STRING,
            true,
            maximumLength = DikcizAutomationControlPlane.MAXIMUM_INTENT_ACTION_CHARACTERS,
        )
    }
}
