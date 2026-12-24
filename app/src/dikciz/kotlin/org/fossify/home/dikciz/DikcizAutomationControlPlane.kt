package org.fossify.home.dikciz

import android.content.ComponentName
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONException
import org.json.JSONObject

internal interface DikcizAutomationTarget {
    fun snapshot(): JSONObject

    /** Host context for verified-action postcondition reads. */
    fun hostContext(): android.content.Context? = null

    fun requiresMainThread(command: DikcizAutomationCommand): Boolean

    fun execute(command: DikcizAutomationCommand): JSONObject

    fun completeResult(result: JSONObject): JSONObject = result

    fun responseSent(commandType: String, result: JSONObject)
}

internal data class DikcizAutomationCommand(
    val type: String,
    val request: JSONObject,
    val autoRequestPermissions: Boolean = false,
    val readOnly: Boolean = false,
    val access: DikcizRemoteAccess? = null,
    /** Originating actor (T1a); wrappers propagate it unchanged (N1). */
    val actor: DikcizActor? = null,
    /**
     * Server-generated identity of this dispatch, minted at the
     * dispatch entry (construction here, or explicitly by the
     * control plane so its pre-checks share it) and threaded to
     * dispatch/handler re-checks. Never the client requestId,
     * which a client may replay. copy() preserves it; a new
     * dispatch constructs a new command and gets a fresh one.
     */
    val executionId: String = DikcizActorPipeline.newExecutionId(),
)

internal class DikcizAutomationRequestException(
    val code: String,
    message: String,
    val permissionRequest: JSONObject? = null,
    cause: Throwable? = null,
) : IllegalArgumentException(message, cause)

/**
 * Restart request shape: safeMode is optional, so it is allowed but not
 * required. Kept as a pure object so the shape is unit-testable without
 * initialising the control plane companion (which builds JSON schemas).
 */
internal object DikcizRestartCommandKeys {
    val REQUIRED: Set<String> = setOf(
        DikcizAutomationControlPlane.KEY_REQUEST_ID,
        DikcizAutomationControlPlane.KEY_TYPE,
    )
    val ALLOWED: Set<String> = REQUIRED + DikcizAutomationControlPlane.KEY_SAFE_MODE
}

/**
 * Client slots reserved at accept time (OD-10 B2). The cap used to
 * be checked against the established-client set, which only grows
 * after the handshake (10 s timeout plus bcrypt), so a connection
 * flood spawned unbounded pre-auth threads/FDs. Reserving here
 * counts in-flight handshakes against
 * [DikcizAutomationControlPlane.MAXIMUM_CLIENT_COUNT]; the slot is
 * released when the handler finishes (handshake failure, dispatch
 * rejection, or disconnect). One instance per listener generation,
 * so a handler outliving stop() releases into its own generation
 * and cannot eat a restarted listener's slots. Pure and
 * unit-testable without the control plane companion.
 */
internal class DikcizAutomationClientSlots(private val capacity: Int) {
    private val reserved = AtomicInteger()

    fun tryReserve(): Boolean {
        while (true) {
            val current = reserved.get()
            if (current >= capacity) {
                return false
            }
            if (reserved.compareAndSet(current, current + 1)) {
                return true
            }
        }
    }

    fun release() {
        // Floor at zero: a double release must never drive the
        // count negative and silently widen the cap.
        reserved.updateAndGet { current -> maxOf(0, current - 1) }
    }

    fun reservedCount(): Int = reserved.get()
}

/**
 * Bounded worker pool for the automation plane (OD-10 B2),
 * mirroring the MCP plane's bounded pool + queue + AbortPolicy.
 * Legitimate concurrent tasks are capped by construction: one
 * reader and one writer per client slot, plus the shell-stream
 * cap. The queue only absorbs transient overlap (a disconnecting
 * writer lingers up to its poll timeout while its replacement
 * starts); overflow rejects, and the accept path closes that
 * socket instead of queueing pre-auth work without bound. No
 * rejector pool: unlike MCP's 503 write, rejecting here is a
 * plain close, which never blocks the accept thread. Pure
 * factory so the bound is unit-testable off-device.
 */
internal object DikcizAutomationWorkerPool {
    const val MAXIMUM_THREAD_COUNT =
        DikcizAutomationControlPlane.MAXIMUM_CLIENT_COUNT * 2 +
            DikcizShellStreams.MAXIMUM_STREAM_COUNT
    const val QUEUE_CAPACITY =
        DikcizAutomationControlPlane.MAXIMUM_CLIENT_COUNT * 2

    fun create(logger: DikcizLogger): ThreadPoolExecutor =
        ThreadPoolExecutor(
            MAXIMUM_THREAD_COUNT,
            MAXIMUM_THREAD_COUNT,
            0L,
            TimeUnit.MILLISECONDS,
            ArrayBlockingQueue(QUEUE_CAPACITY),
            DikcizWorkerGuard.threadFactory(
                DikcizAutomationControlPlane.THREAD_NAME_PREFIX,
                logger,
                DikcizAutomationControlPlane.EVENT_WORKER_FAILED,
            ),
            ThreadPoolExecutor.AbortPolicy(),
        )
}

/**
 * waitFor poll schedule (OD-10 B2). The target API exposes only a
 * full snapshot (no semantic-ID registry or existence check), and
 * the result contract returns that snapshot, so each poll still
 * builds one on the main thread; polling it every 50 ms for a
 * full timeout was ~100 snapshot builds. The interval now doubles
 * from the original 50 ms to a 500 ms cap (~14 polls over the 5 s
 * maximum timeout), trading worst-case detection latency of
 * 500 ms for the main-thread savings. First poll stays immediate
 * and the final sleep is clamped to the deadline, so timeout and
 * result semantics are unchanged.
 */
internal object DikcizWaitPollSchedule {
    const val INITIAL_INTERVAL_MILLISECONDS =
        DikcizAutomationControlPlane.WAIT_POLL_INTERVAL_MILLISECONDS
    const val MAXIMUM_INTERVAL_MILLISECONDS =
        DikcizAutomationControlPlane.WAIT_POLL_MAXIMUM_INTERVAL_MILLISECONDS

    fun nextIntervalMilliseconds(currentMilliseconds: Long): Long =
        minOf(currentMilliseconds * 2, MAXIMUM_INTERVAL_MILLISECONDS)
}

internal class DikcizAutomationControlPlane(
    private val mainHandler: Handler,
    private val target: DikcizAutomationTarget,
    private val logger: DikcizLogger,
    private val remoteAccessAuth: DikcizRemoteAccessAuth,
) {
    /** The port of the running listener, or the port the next start would bind. */
    @Volatile
    var port: Int = CONTROL_PORT
        private set

    @Volatile
    var listenAddress: String = DikcizControlPorts.DEFAULT_LISTEN_ADDRESS
        private set

    private val shellStreams = DikcizShellStreams(logger)
    private val clients = ConcurrentHashMap.newKeySet<ClientConnection>()
    private val revision = AtomicLong()
    private val isRunning = AtomicBoolean()

    /**
     * Invoked when the accept loop gives up after repeated failures, so the
     * owner can rebind both listeners instead of leaving a bound socket
     * nobody accepts on.
     */
    @Volatile
    var onAcceptFailure: (() -> Unit)? = null

    /**
     * Invoked after a client connects or disconnects (and on
     * stop), so accessibility demand can re-resolve: a deliverable
     * remote client arms the transitions tier, the last one
     * leaving disarms it.
     */
    @Volatile
    var onClientsChanged: (() -> Unit)? = null

    fun hasClients(): Boolean = clients.isNotEmpty()

    /**
     * Connected clients that could actually receive an
     * `accessibilityWindow` event, mirroring [publish]: access
     * still current, live-feed epoch allows the type, and the
     * token actor passes the privileged gate/dormant check.
     * Hidden-app filtering is per event package and does not
     * remove demand, since other packages remain deliverable.
     */
    fun accessibilityDemandCount(): Int = clients.count { client ->
        val access = client.access ?: return@count false
        access.isCurrent() &&
            DikcizChangeFeed.liveDeliveryAllowed(
                access.permissions,
                access.isOwner,
                DikcizAutomationEventType.AccessibilityWindow.persistedValue,
            ) &&
            DikcizPrivileged.accessibilityAllowed(
                DikcizActor.token(access),
            )
    }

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

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var workerPool: ThreadPoolExecutor? = null

    /**
     * Every accepted socket from accept() until its handler task
     * finishes, mirroring the MCP plane. shutdownNow() discards
     * queued tasks without running them, and pre-handshake clients
     * are not in [clients] yet, so without this registry stop()
     * would leak queued and in-flight handshake FDs.
     */
    private val connectionSockets = ConcurrentHashMap.newKeySet<Socket>()

    @Synchronized
    // detekt: boundary - any listener bind/pool failure is logged by class, partial state torn down, returns false; escaping would kill Home startup
    @Suppress("TooGenericExceptionCaught")
    fun start(endpoint: InetSocketAddress): Boolean {
        if (!isRunning.compareAndSet(false, true)) {
            return true
        }
        try {
            listenAddress = endpoint.address.hostAddress ?: DikcizControlPorts.DEFAULT_LISTEN_ADDRESS
            port = endpoint.port
            val boundSocket = ServerSocket().apply { reuseAddress = true }
            // Publish before bind so the failure path below closes
            // it: a bind failure (port in use) must not leak the
            // socket FD on every heal/retry attempt.
            serverSocket = boundSocket
            boundSocket.bind(endpoint)
            port = boundSocket.localPort
            val pool = DikcizAutomationWorkerPool.create(logger)
            workerPool = pool
            // Fresh slots per listener generation: the accept loop
            // captures this instance and hands it to each handler,
            // so a handler outliving stop() releases into its own
            // generation, never a restarted listener's cap.
            val slots = DikcizAutomationClientSlots(MAXIMUM_CLIENT_COUNT)
            val generation = ++listenerGeneration
            // Dedicated accept thread isolated from workerPool and
            // assigned synchronously before start() returns, so
            // isListening() never races startup (mirrors MCP B5d)
            // and a saturated pool cannot starve accepting.
            val thread = Thread(
                {
                    DikcizWorkerGuard.runGuarded(logger, EVENT_WORKER_FAILED) {
                        acceptClients(generation, boundSocket, pool, slots)
                    }
                },
                "${THREAD_NAME_PREFIX}accept",
            ).apply {
                isDaemon = true
                setUncaughtExceptionHandler { _, throwable ->
                    runCatching {
                        logger.error(
                            EVENT_WORKER_FAILED,
                            mapOf(FIELD_ERROR_CLASS to throwable::class.java.simpleName),
                        )
                    }
                }
            }
            acceptThread = thread
            thread.start()
            logger.info(
                EVENT_CONTROL_PLANE_STARTED,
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
            closeConnectionSockets()
            logger.error(
                EVENT_CONTROL_PLANE_START_FAILED,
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
        clients.forEach { client -> runCatching { client.close() } }
        clients.clear()
        onClientsChanged?.invoke()
        workerPool?.shutdownNow()
        workerPool = null
        // After shutdownNow: queued handler tasks are discarded
        // without running, and in-flight handlers block on socket
        // reads that interrupt() cannot wake. Closing every
        // tracked socket releases queued FDs and unblocks
        // in-flight handshakes/readers. A socket accepted after
        // this sweep sees the generation change (or a shut-down
        // pool) and is closed by the accept loop instead.
        closeConnectionSockets()
        logger.info(EVENT_CONTROL_PLANE_STOPPED)
    }

    private fun closeConnectionSockets() {
        connectionSockets.forEach { DikcizWorkerGuard.closeQuietly(it) }
        connectionSockets.clear()
    }

    fun publish(
        event: String,
        fields: Map<String, Any> = emptyMap(),
        // Automation feed type for epoch filtering; null keeps the
        // legacy events.read gate for control-plane events.
        feedType: String? = null,
    ) {
        if (clients.isEmpty()) {
            return
        }
        val message = JSONObject()
            .put(KEY_TYPE, TYPE_EVENT)
            .put(KEY_EVENT, event)
            .put(KEY_REVISION, revision.incrementAndGet())
            .put(KEY_FIELDS, JSONObject(fields))
            .toString()
        clients.forEach { client ->
            // A dead client must never throw into the publisher
            // (often the main thread): sendText only enqueues, and
            // the writer thread owns the socket write/flush.
            runCatching {
                val access = client.access ?: return@runCatching
                if (!access.isCurrent()) return@runCatching
                if (!DikcizChangeFeed.liveDeliveryAllowed(
                        access.permissions, access.isOwner, feedType,
                    )
                ) {
                    return@runCatching
                }
                // Privileged-bridge events recheck the second
                // gate, dormant-holder suspension and hidden-app
                // filtering for this subscriber (T7 review B2):
                // events.read alone never arms a suspended or
                // gate-closed holder, owner tokens included.
                val eventType = feedType?.let {
                    DikcizAutomationEventType.fromPersistedValue(it)
                }
                if (eventType != null &&
                    DikcizAutomationEventAccess.gateFeature(
                        eventType,
                    ) != null
                ) {
                    val actor = DikcizActor.token(access)
                    val eventDocument =
                        fields[EVENT_FIELD_EVENT] as? JSONObject
                    val packageName = eventDocument
                        ?.optJSONObject("payload")
                        ?.optString("packageName")
                        ?.takeIf { it.isNotEmpty() }
                    val synthetic = DikcizAutomationEvent(
                        type = eventType,
                        source = "live",
                        timestampMilliseconds =
                            System.currentTimeMillis(),
                        coalescingKey = "live",
                        payload = JSONObject().apply {
                            packageName?.let {
                                put("packageName", it)
                            }
                        },
                    )
                    val context = target.hostContext()
                    if (context != null) {
                        DikcizPrivileged.attach(context)
                    }
                    val hidden = context?.let {
                        DikcizHiddenApps.visibleTo(it, actor)
                    } ?: emptySet()
                    if (!DikcizAutomationEventAccess.mayDeliver(
                            actor, synthetic, hidden,
                        )
                    ) {
                        return@runCatching
                    }
                }
                if (!client.sendText(message)) {
                    logger.warn(EVENT_CLIENT_BACKPRESSURE, mapOf(FIELD_CLIENT_ID to client.id))
                }
            }
        }
    }


    // detekt: boundary - accept failures are logged, back off and escalate to rebind; dispatch rejection is logged and closes that socket only
    @Suppress("TooGenericExceptionCaught")
    private fun acceptClients(
        generation: Int,
        listenerSocket: ServerSocket,
        pool: ThreadPoolExecutor,
        slots: DikcizAutomationClientSlots,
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
                // bound, connects queue unanswered, and the backend reads
                // as a sustained 502. Back off and keep accepting; only a
                // persistent failure escalates to a full rebind.
                consecutiveFailures += 1
                logger.warn(
                    EVENT_ACCEPT_FAILED,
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
            if (!isRunning.get() || generation != listenerGeneration) {
                // Accepted while stop() was sweeping: this socket
                // missed closeConnectionSockets, so close it here
                // instead of dispatching into a dead generation.
                DikcizWorkerGuard.closeQuietly(socket)
                return
            }
            // Reserve the slot at accept time (OD-10 B2): the cap
            // covers in-flight handshakes, not just established
            // clients, so a pre-auth flood is rejected here with a
            // plain close instead of spawning threads/FDs. The
            // handler releases the slot on every exit path.
            if (!slots.tryReserve()) {
                DikcizWorkerGuard.closeQuietly(socket)
                logger.warn(EVENT_CLIENT_REJECTED, mapOf(FIELD_REASON to REASON_CLIENT_LIMIT))
                continue
            }
            connectionSockets.add(socket)
            try {
                pool.execute {
                    try {
                        DikcizWorkerGuard.runGuarded(logger, EVENT_WORKER_FAILED) {
                            handleClient(socket, pool, slots)
                        }
                    } finally {
                        connectionSockets.remove(socket)
                    }
                }
            } catch (ignored: RejectedExecutionException) {
                // Bounded pool + queue saturated (or shut down):
                // reject and close, mirroring the MCP plane. The
                // close never blocks, so no rejector pool is
                // needed and the accept loop keeps draining.
                slots.release()
                connectionSockets.remove(socket)
                DikcizWorkerGuard.closeQuietly(socket)
                if (isRunning.get() && generation == listenerGeneration) {
                    logger.warn(
                        EVENT_CLIENT_REJECTED,
                        mapOf(FIELD_REASON to REASON_SERVER_BUSY),
                    )
                }
            } catch (exception: RuntimeException) {
                slots.release()
                connectionSockets.remove(socket)
                logger.warn(
                    EVENT_CLIENT_REJECTED,
                    mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
                )
                DikcizWorkerGuard.closeQuietly(socket)
            }
        }
    }

    private fun acceptBackoffMilliseconds(failures: Int): Long =
        minOf(
            ACCEPT_BACKOFF_BASE_MILLISECONDS shl failures.coerceAtMost(ACCEPT_BACKOFF_MAX_SHIFT),
            ACCEPT_BACKOFF_MAX_MILLISECONDS,
        )

    private fun handleClient(
        socket: Socket,
        pool: ThreadPoolExecutor,
        slots: DikcizAutomationClientSlots,
    ) {
        // The slot reserved at accept time is released on every
        // exit: constructor failure, handshake rejection, writer
        // rejection, disconnect, and stop()-forced close alike.
        try {
            handleReservedClient(socket, pool)
        } finally {
            slots.release()
        }
    }

    // detekt: boundary - any handshake/frame failure ends this client only and is logged by class; typed rejections handled in their own clause
    @Suppress("TooGenericExceptionCaught")
    private fun handleReservedClient(socket: Socket, pool: ThreadPoolExecutor) {
        // ClientConnection grabs the socket streams in its
        // constructor; that, the handshake writes and every frame
        // read can throw IOException on a vanished client. All of
        // it stays inside this try (and the runGuarded wrapper at
        // dispatch) so nothing escapes the worker thread.
        val client = try {
            ClientConnection(socket, remoteAccessAuth)
        } catch (exception: Exception) {
            DikcizWorkerGuard.closeQuietly(socket)
            if (isRunning.get()) {
                logger.warn(
                    EVENT_CLIENT_DISCONNECTED,
                    mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
                )
            }
            return
        }
        try {
            client.performHandshake()
            clients.add(client)
            onClientsChanged?.invoke()
            if (!client.startWriter(pool)) {
                // Bounded pool saturated: without a writer the
                // client can neither receive events nor responses,
                // so end it here; finally removes and closes it.
                logger.warn(
                    EVENT_CLIENT_REJECTED,
                    mapOf(
                        FIELD_REASON to REASON_SERVER_BUSY,
                        FIELD_CLIENT_ID to client.id,
                    ),
                )
                return
            }
            logger.info(EVENT_CLIENT_CONNECTED, mapOf(FIELD_CLIENT_ID to client.id))
            receiveClientMessages(client)
        } catch (exception: DikcizAutomationRequestException) {
            logger.warn(
                EVENT_CLIENT_REJECTED,
                mapOf(
                    FIELD_REASON to exception.code,
                    FIELD_CLIENT_ID to client.id,
                    FIELD_ERROR_MESSAGE to exception.message.orEmpty(),
                ),
            )
        } catch (exception: Exception) {
            if (isRunning.get()) {
                logger.warn(
                    EVENT_CLIENT_DISCONNECTED,
                    mapOf(
                        FIELD_CLIENT_ID to client.id,
                        FIELD_ERROR_CLASS to exception::class.java.simpleName,
                    ),
                )
            }
        } finally {
            runCatching { shellStreams.closeOwner(client.id) }
            clients.remove(client)
            onClientsChanged?.invoke()
            runCatching { client.close() }
        }
    }

    private fun receiveClientMessages(client: ClientConnection) {
        while (isRunning.get() && client.isOpen()) {
            when (val frame = client.readFrame()) {
                null -> return
                is ClientConnection.IncomingFrame.Close -> return
                is ClientConnection.IncomingFrame.Ping -> {
                    client.sendControl(ClientConnection.OPCODE_PONG, frame.payload)
                }

                is ClientConnection.IncomingFrame.Text -> handleTextMessage(client, frame.value)
            }
        }
    }

    // detekt: boundary - any command failure is logged by class and answered internal_error; the client loop must survive it
    @Suppress("TooGenericExceptionCaught")
    private fun handleTextMessage(client: ClientConnection, message: String) {
        val request = try {
            JSONObject(message)
        } catch (ignored: JSONException) {
            client.sendText(errorResponse(null, ERROR_VALIDATION_FAILED, MESSAGE_INVALID_JSON))
            return
        }
        val requestID = request.opt(KEY_REQUEST_ID) as? String
        if (requestID == null || !isValidRequestID(requestID)) {
            client.sendText(errorResponse(null, ERROR_VALIDATION_FAILED, MESSAGE_INVALID_REQUEST_ID))
            return
        }
        // Resolve once per message and thread the verified
        // access into dispatch; this used to re-resolve (owner
        // bcrypt included) at the gate, in handleCommand and
        // again in handleVerifiedCommand. Hello and shell
        // streams keep using the handshake access below, whose
        // requireCurrent checks are unchanged.
        val messageAccess = remoteAccessAuth.resolve(client.authorization)
        if (messageAccess == null) {
            DikcizAudit.noteUnauthenticated("websocket")
            logger.warn(
                EVENT_COMMAND_REJECTED,
                mapOf(FIELD_CLIENT_ID to client.id, FIELD_REASON to ERROR_REMOTE_AUTH_REQUIRED),
            )
            client.sendText(errorResponse(requestID, ERROR_REMOTE_AUTH_REQUIRED, MESSAGE_REMOTE_AUTH_REQUIRED))
            return
        }
        val isEstablishedCommand = client.hasCompletedHello
        try {
            if (client.hasCompletedHello && request.optString(KEY_TYPE) in setOf(DikcizShellStreams.TYPE_START, DikcizShellStreams.TYPE_STOP)) {
                handleShellStream(client, request, requestID)
                return
            }
            logger.debug(
                EVENT_COMMAND_RECEIVED,
                mapOf(FIELD_CLIENT_ID to client.id, FIELD_REQUEST_TYPE to request.optString(KEY_TYPE)),
            )
            val response = if (!client.hasCompletedHello) {
                handleHello(client, request, requestID)
            } else {
                handleCommand(
                    request, requestID, client.authorization,
                    remote = true, verifiedAccess = messageAccess,
                    transport = "websocket",
                )
            }
            val afterWrite: (() -> Unit)? = if (isEstablishedCommand &&
                request.optString(KEY_TYPE) in DikcizDeviceInspection.RESPONSE_COMMAND_TYPES
            ) {
                { target.responseSent(request.getString(KEY_TYPE), JSONObject(response).getJSONObject(KEY_RESULT)) }
            } else {
                null
            }
            client.sendText(response, afterWrite)
            if (isEstablishedCommand) {
                publishCommandCompletion(requestID, request, OUTCOME_SUCCEEDED)
            }
            logger.debug(
                EVENT_COMMAND_COMPLETED,
                mapOf(FIELD_CLIENT_ID to client.id, FIELD_REQUEST_TYPE to request.optString(KEY_TYPE)),
            )
        } catch (exception: DikcizAutomationRequestException) {
            logger.warn(
                EVENT_COMMAND_REJECTED,
                mapOf(
                    FIELD_CLIENT_ID to client.id,
                    FIELD_REASON to exception.code,
                    FIELD_REQUEST_TYPE to request.optString(KEY_TYPE),
                ),
            )
            client.sendText(errorResponse(requestID, exception.code, exception.message.orEmpty(), exception.permissionRequest))
            if (isEstablishedCommand) {
                publishCommandCompletion(requestID, request, OUTCOME_REJECTED, exception.code)
            }
        } catch (exception: Exception) {
            logger.error(
                EVENT_COMMAND_FAILED,
                mapOf(
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                    FIELD_REQUEST_TYPE to request.optString(KEY_TYPE),
                ),
            )
            client.sendText(errorResponse(requestID, ERROR_INTERNAL, MESSAGE_INTERNAL_ERROR))
            if (isEstablishedCommand) {
                publishCommandCompletion(requestID, request, OUTCOME_FAILED, ERROR_INTERNAL)
            }
        }
    }

    private fun handleShellStream(client: ClientConnection, rawRequest: JSONObject, requestID: String) {
        // Dispatch entry: mint the server execution identity here
        // and thread it through the audit frame, the pipeline
        // check and the command to handler re-checks.
        val executionId = DikcizActorPipeline.newExecutionId()
        DikcizOperations.trace(
            rawRequest, client.access, remote = true,
            transport = "websocket", executionId = executionId,
        ) {
            handleTrackedShellStream(client, rawRequest, requestID, executionId)
        }
    }

    private fun handleTrackedShellStream(client: ClientConnection, rawRequest: JSONObject, requestID: String, executionId: String) {
        val request = DikcizPermissionRequests.operation(rawRequest)
        client.access?.let {
            DikcizActorPipeline.requireCommand(
                DikcizActor.token(it), request.getString(KEY_TYPE),
                request, executionId = executionId,
            )
        }
        val stop = request.getString(KEY_TYPE) == DikcizShellStreams.TYPE_STOP
        DikcizShellStreams.validate(request, stop, envelope = true)
        client.access?.let(DikcizOperations::consume)
        if (stop) {
            client.sendText(streamResult(requestID, shellStreams.stop(client.id, request)))
            return
        }
        dispatchCommand(
            DikcizPermissionRequests.command(DikcizShellStreams.TYPE_START, rawRequest)
                .copy(
                    access = client.access,
                    actor = client.access?.let(DikcizActor::token),
                    executionId = executionId,
                ),
        )
        val stream = shellStreams.open(client.id, request)
        val isAuthorized = { client.access?.isCurrent() == true }
        val accepted = client.sendText(streamResult(requestID, stream.description())) {
            // The bounded pool can reject (OD-10 B2): cancel the
            // stream instead of letting the rejection escape into
            // the writer thread and close the whole client.
            val pool = workerPool
            if (pool == null) {
                stream.cancel(DikcizShellStreams.STATE_CANCELLED)
            } else {
                try {
                    pool.execute {
                        DikcizWorkerGuard.runGuarded(logger, EVENT_WORKER_FAILED) {
                            val completed = stream.consume(
                                isAllowed = { client.isOpen() && isAuthorized() },
                                abortConnection = { client.close() },
                            ) { event ->
                                client.sendText(streamEvent(requestID, event))
                            }
                            client.sendText(streamEvent(requestID, completed))
                        }
                    }
                } catch (ignored: RejectedExecutionException) {
                    stream.cancel(DikcizShellStreams.STATE_CANCELLED)
                }
            }
        }
        if (!accepted) stream.cancel(DikcizShellStreams.STATE_CANCELLED)
    }

    private fun streamResult(requestID: String, result: JSONObject): String = JSONObject()
        .put(KEY_TYPE, TYPE_RESULT)
        .put(KEY_REQUEST_ID, requestID)
        .put(KEY_REVISION, revision.get())
        .put(KEY_RESULT, result)
        .toString()

    private fun streamEvent(requestID: String, event: JSONObject): String = JSONObject()
        .put(KEY_TYPE, DikcizShellStreams.TYPE_EVENT)
        .put(KEY_REQUEST_ID, requestID)
        .put(KEY_RESULT, event)
        .toString()

    private fun publishCommandCompletion(
        requestID: String,
        request: JSONObject,
        outcome: String,
        code: String? = null,
    ) {
        val fields = mutableMapOf<String, Any>(
            KEY_REQUEST_ID to requestID,
            EVENT_FIELD_COMMAND_TYPE to publicCommandType(request),
            EVENT_FIELD_OUTCOME to outcome,
        )
        if (code != null) {
            fields[KEY_CODE] = code
        }
        publish(EVENT_COMMAND_COMPLETED, fields)
    }

    private fun publicCommandType(request: JSONObject): String {
        val commandType = request.opt(KEY_TYPE) as? String
        if (commandType == null || !COMMAND_KEYS.containsKey(commandType)) {
            return VALUE_UNKNOWN_COMMAND_TYPE
        }
        return commandType
    }

    private fun handleHello(
        client: ClientConnection,
        request: JSONObject,
        requestID: String,
    ): String {
        requireExactKeys(request, HELLO_KEYS)
        if (request.requireString(KEY_TYPE) != TYPE_HELLO) {
            throw DikcizAutomationRequestException(ERROR_HELLO_REQUIRED, MESSAGE_HELLO_REQUIRED)
        }
        if (request.requireInt(KEY_PROTOCOL_VERSION) != PROTOCOL_VERSION) {
            throw DikcizAutomationRequestException(ERROR_PROTOCOL_MISMATCH, MESSAGE_PROTOCOL_MISMATCH)
        }
        client.access?.requireCurrent()
        client.hasCompletedHello = true
        logger.info(EVENT_HELLO_COMPLETED, mapOf(FIELD_CLIENT_ID to client.id))
        return JSONObject()
            .put(KEY_TYPE, TYPE_HELLO)
            .put(KEY_REQUEST_ID, requestID)
            .put(KEY_PROTOCOL_VERSION, PROTOCOL_VERSION)
            .put(KEY_REVISION, revision.get())
            .put(KEY_SNAPSHOT, if (client.access?.let { DikcizRemotePolicy.permits(it, TYPE_SNAPSHOT, null) } == true) {
                // Carry the caller's actor into the snapshot so usage-
                // ordered dock labels redact for snapshot-only holders.
                callOnMain {
                    DikcizActorContext.withActor(client.access?.let(DikcizActor::token)) {
                        target.snapshot()
                    }
                }
            } else JSONObject().put(KEY_NODES, org.json.JSONArray()).put("restricted", true).put("requiredPermission", "ui.read"))
            .toString()
    }

    // detekt: boundary - any command failure is logged by class and converted to an internal_error response
    @Suppress("TooGenericExceptionCaught")
    internal fun executeLocalCommand(request: JSONObject, authorization: String? = null, readOnly: Boolean = false, remote: Boolean = false, verifiedAccess: DikcizRemoteAccess? = null, actor: DikcizActor? = null, transport: String = if (remote) "remote" else "local", executionId: String? = null): String {
        val requestID = request.opt(KEY_REQUEST_ID) as? String
        if (requestID == null || !isValidRequestID(requestID)) {
            return errorResponse(null, ERROR_VALIDATION_FAILED, MESSAGE_INVALID_REQUEST_ID)
        }
        val fields = mapOf(
            KEY_REQUEST_ID to requestID,
            FIELD_REQUEST_TYPE to publicCommandType(request),
        )
        logger.debug(EVENT_COMMAND_RECEIVED, fields)
        return try {
            val response = handleCommand(request, requestID, authorization, readOnly, remote, verifiedAccess, actor, transport, executionId)
            publishCommandCompletion(requestID, request, OUTCOME_SUCCEEDED)
            logger.info(EVENT_COMMAND_COMPLETED, fields)
            response
        } catch (exception: DikcizAutomationRequestException) {
            logger.warn(EVENT_COMMAND_REJECTED, fields + (FIELD_REASON to exception.code))
            publishCommandCompletion(requestID, request, OUTCOME_REJECTED, exception.code)
            errorResponse(requestID, exception.code, exception.message.orEmpty(), exception.permissionRequest)
        } catch (exception: Exception) {
            logger.error(EVENT_COMMAND_FAILED, fields + (FIELD_ERROR_CLASS to exception.javaClass.simpleName))
            publishCommandCompletion(requestID, request, OUTCOME_FAILED, ERROR_INTERNAL)
            errorResponse(requestID, ERROR_INTERNAL, MESSAGE_INTERNAL_ERROR)
        }
    }

    private fun handleCommand(
        rawRequest: JSONObject,
        requestID: String,
        authorization: String? = null,
        readOnly: Boolean = false,
        remote: Boolean = false,
        verifiedAccess: DikcizRemoteAccess? = null,
        actor: DikcizActor? = null,
        transport: String = if (remote) "remote" else "local",
        executionId: String? = null,
    ): String {
        // Resolve-once (OD-10 B1): transports thread the access
        // they already verified; only a remote caller without
        // one resolves here, and that access is passed on so
        // handleVerifiedCommand never resolves a second time.
        // Revocation/rotation/pausing after the transport gate
        // is still caught per call by requireCurrent inside the
        // pipeline requireCommand checks (precheck, execute,
        // dispatch, handler) and by executeRemoteCommand's
        // under-lock currency + capability re-check.
        val access = verifiedAccess ?: if (remote) remoteAccessAuth.resolve(authorization) else null
        // Dispatch entry: mint the server-generated execution
        // identity for this dispatch (unless an outer in-process
        // dispatch already entered under one and is continuing
        // here) and thread it through the audit frame and command
        // to every re-check. The client requestId is correlation
        // only — replaying it is a new dispatch with a fresh
        // identity, so it claims a new rate slot / approval.
        val dispatchExecutionId = executionId
            ?: DikcizActorPipeline.newExecutionId()
        return DikcizOperations.trace(
            rawRequest, access, remote, transport,
            executionId = dispatchExecutionId,
        ) {
            // Explicit actor propagation: remote callers get their token
            // actor here, not whatever a previous thread-local held.
            DikcizActorContext.withActor(actor ?: access?.let(DikcizActor::token)) {
                handleVerifiedCommand(rawRequest, requestID, authorization, readOnly, remote, access, actor, dispatchExecutionId)
            }
        }
    }

    private fun handleVerifiedCommand(
        rawRequest: JSONObject,
        requestID: String,
        authorization: String? = null,
        readOnly: Boolean = false,
        remote: Boolean = false,
        verifiedAccess: DikcizRemoteAccess? = null,
        actor: DikcizActor? = null,
        executionId: String = DikcizActorPipeline.newExecutionId(),
    ): String {
        val request = DikcizPermissionRequests.operation(rawRequest)
        val commandType = request.requireString(KEY_TYPE)
        val access = verifiedAccess ?: if (!remote) null else (remoteAccessAuth.resolve(authorization)
            ?: throw DikcizAutomationRequestException(ERROR_REMOTE_AUTH_REQUIRED, MESSAGE_REMOTE_AUTH_REQUIRED))
        // T1a: one pipeline for every entry point. A local path that cannot
        // name its actor does not execute; access == null no longer means
        // unrestricted local authority.
        val effectiveActor = actor ?: access?.let(DikcizActor::token)
            ?: throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Local command has no actor",
            )
        // Pre-validation PRECHECK: creates a pending owner
        // confirmation when that requirement blocks (the owner
        // needs something to approve), but claims no rate slot or
        // approval on a request that may still fail exact-key
        // validation. The post-validation EXECUTE below is the one
        // committing check; dispatch/handler re-checks carry this
        // dispatch's server execution identity and recognise its
        // claim.
        DikcizActorPipeline.requireCommand(
            effectiveActor, commandType, request,
            recordAudit = false, policyMode = DikcizPolicy.Mode.PRECHECK,
            executionId = executionId,
        )
        if (readOnly) DikcizMcpControlPlane.requireReadOnlyCommand(commandType, rawRequest)
        if (commandType in setOf(DikcizShellStreams.TYPE_START, DikcizShellStreams.TYPE_STOP)) {
            throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, "shell streaming requires a network stream connection")
        }
        val expectedKeys = COMMAND_KEYS[commandType]
            ?: throw DikcizAutomationRequestException(ERROR_UNKNOWN_COMMAND, MESSAGE_UNKNOWN_COMMAND)
        val requiredKeys = COMMAND_REQUIRED_KEYS[commandType]
        if (requiredKeys != null) {
            requireAllowedKeys(request, expectedKeys, requiredKeys)
        } else {
            requireExactKeys(request, expectedKeys)
        }
        validateCommand(request, commandType)
        DikcizActorPipeline.requireCommand(
            effectiveActor, commandType, request,
            executionId = executionId,
        )
        access?.let(DikcizOperations::consume)
        val result = if (commandType in REMOTE_AUTH_COMMAND_TYPES) {
            try {
                if (commandType == DikcizRemotePolicy.TYPE_INFO && verifiedAccess != null) verifiedAccess.toJson()
                else remoteAccessAuth.executeRemoteCommand(
                    commandType, authorization, request,
                    verifiedAccess = if (remote) access else null,
                )
            } catch (exception: DikcizRemoteAccessAuthException) {
                throw DikcizAutomationRequestException(exception.code, exception.message.orEmpty(), cause = exception)
            }
        } else {
            dispatchCommand(DikcizPermissionRequests.command(commandType, rawRequest).copy(readOnly = readOnly, access = access, actor = effectiveActor, executionId = executionId))
        }
        return JSONObject()
            .put(KEY_TYPE, TYPE_RESULT)
            .put(KEY_REQUEST_ID, requestID)
            .put(KEY_REVISION, revision.get())
            .put(KEY_RESULT, DikcizRemotePolicy.filterResult(commandType, result, access))
            .toString()
    }

    private fun dispatchCommand(command: DikcizAutomationCommand): JSONObject {
        val actor = command.actor ?: command.access?.let(DikcizActor::token)
            ?: throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Command has no actor",
            )
        DikcizActorPipeline.requireCommand(
            actor, command.type, command.request,
            executionId = command.executionId,
        )
        if (command.readOnly) DikcizMcpControlPlane.requireReadOnlyCommand(command.type, command.request)
        if (command.type == TYPE_WAIT_FOR) {
            return waitForAutomationView(command)
        }
        if (command.type == DikcizVerifiedAction.TYPE) {
            return verifiedAction(command, actor)
        }
        if (command.type == DikcizSequence.TYPE) {
            return sequence(command, actor)
        }
        if (command.type == DikcizFindActRequest.TYPE) {
            return findAct(command, actor)
        }
        if (command.type == TYPE_BATCH) {
            return batch(command, actor)
        }
        if (command.type == TYPE_TASKER_PERSIST) {
            // Interactive owner-visible UI work runs on the
            // dispatch (background) thread, never the main thread:
            // the sequence sleeps and polls foreground state.
            // Routed here because the native-data router keys off
            // DikcizBridges.TYPES, which does not carry this type.
            val context = target.hostContext()
                ?: throw DikcizAutomationRequestException(
                    ERROR_VALIDATION_FAILED,
                    "taskerPersist requires the launcher host",
                )
            val result = DikcizActorContext.withActor(actor) {
                command.access?.requireCurrent()
                DikcizBridgeCommands.execute(
                    context, command.type, command.request, actor,
                )
            }
            return target.completeResult(result)
        }
        val result = if (target.requiresMainThread(command)) {
            // Main-thread hop propagates the originating actor unchanged.
            callOnMain {
                DikcizActorContext.withActor(actor) {
                    command.access?.requireCurrent(); target.execute(command)
                }
            }
        } else {
            DikcizActorContext.withActor(actor) { target.execute(command) }
        }
        return target.completeResult(result)
    }


    /**
     * Verified action (design §4.1): N1 inner dispatch through the
     * full pipeline under the originating actor, then postcondition
     * polling. No presence/in-hand gate applies (removed in
     * 0.53); inner input commands run under grant/policy checks.
     */

    /**
     * Sequence (0.59): execute allowlisted steps locally with
     * per-step delays, one round trip total. All steps are
     * pre-checked under the originating actor before the first
     * executes; each step then dispatches through the full pipeline
     * with its own execution identity, exactly like verifiedAction's
     * inner dispatch. Per-step results are slim acks.
     */
    private fun sequence(
        command: DikcizAutomationCommand,
        actor: DikcizActor,
    ): JSONObject {
        val steps = DikcizSequence.parse(command.request)
        val continueOnError = command.request.optBoolean("continueOnError")
        val executionIds = steps.map { step ->
            val id = DikcizActorPipeline.newExecutionId()
            // Verify steps dispatch nothing; they only observe state
            // the sequence grant already covers.
            if (step.type == DikcizSequence.FIND_ACT_TYPE) {
                // PA5: all three find-act permissions pre-checked
                // before any step executes.
                precheckFindActStep(step.request, actor, command.access, id)
            } else if (step.type != DikcizSequence.VERIFY_TYPE &&
                step.type != DikcizSequence.WAIT_FOR_TYPE) {
                DikcizActorPipeline.requireCommand(
                    actor, step.type, step.request,
                    recordAudit = false,
                    policyMode = DikcizPolicy.Mode.PRECHECK,
                    executionId = id,
                )
            }
            id
        }
        val startedAt = SystemClock.elapsedRealtime()
        val results = org.json.JSONArray()
        val outcomes = mutableListOf<DikcizSequence.StepOutcome>()
        val failureSnapshot = DikcizSequence.failureSnapshot(command.request)
        var completed = 0
        var failedIndex = -1
        for ((index, step) in steps.withIndex()) {
            if (step.delayMilliseconds > 0) {
                try {
                    Thread.sleep(step.delayMilliseconds.toLong())
                } catch (exception: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw DikcizAutomationRequestException(
                        ERROR_TIMEOUT, "Sequence was interrupted",
                        cause = exception,
                    )
                }
            }
            command.access?.requireCurrent()
            val stepStarted = SystemClock.elapsedRealtime()
            if (step.type == DikcizSequence.VERIFY_TYPE ||
                step.type == DikcizSequence.WAIT_FOR_TYPE) {
                val outcome = sequenceVerify(step.request, actor)
                val holds = outcome.getBoolean("holds")
                val entry = JSONObject()
                    .put("index", index)
                    .put("type", step.type)
                    .put("ok", holds)
                    .put("elapsedMilliseconds",
                        SystemClock.elapsedRealtime() - stepStarted)
                    .put("expected", outcome.getJSONObject("expected"))
                    .put("actual", outcome.getJSONObject("actual"))
                    .put("checks", outcome.getInt("checks"))
                if (!holds) {
                    entry.put("error", "verify_mismatch")
                    entry.put("capture", sequenceFailureCapture(
                        actor,
                        step.request.optBoolean("captureScreenshot"),
                        failureSnapshot,
                    ))
                    if (failedIndex < 0) failedIndex = index
                } else {
                    completed++
                }
                outcomes += DikcizSequence.StepOutcome(step.type, holds)
                results.put(entry)
                if (!holds && !continueOnError) break
                continue
            }
            val innerRaw = JSONObject(step.request.toString())
                .put(KEY_REQUEST_ID, UUID.randomUUID().toString())
                .put(KEY_TYPE, step.type)
            try {
                val envelope = JSONObject(
                    handleVerifiedCommand(
                        innerRaw,
                        innerRaw.getString(KEY_REQUEST_ID),
                        authorization = null,
                        readOnly = false,
                        remote = command.access != null,
                        verifiedAccess = command.access,
                        actor = actor,
                        executionId = executionIds[index],
                    ),
                )
                val result = envelope.optJSONObject(KEY_RESULT) ?: JSONObject()
                // Closed loop: dispatch ok is not visual effect.
                // Every action ack carries the foreground package
                // observed right after the step (local read, cheap).
                val ack = DikcizSlimAck.slim(result)
                    .put("foregroundPackage",
                        sequenceForegroundPackage() ?: JSONObject.NULL)
                val findActVerified = step.type ==
                    DikcizSequence.FIND_ACT_TYPE &&
                    result.optString("status") == "verified"
                val stepOk = step.type != DikcizSequence.FIND_ACT_TYPE ||
                    findActVerified
                val entry = JSONObject()
                    .put("index", index)
                    .put("type", step.type)
                    .put("ok", stepOk)
                    .put("elapsedMilliseconds",
                        SystemClock.elapsedRealtime() - stepStarted)
                    .put("ack", ack)
                if (step.type == DikcizSequence.FIND_ACT_TYPE) {
                    // Full find-act result in the step entry.
                    entry.put("findAct", result)
                    if (!stepOk) {
                        entry.put(
                            "error",
                            "find_act_" + result.optString("status"),
                        )
                        entry.put("capture", sequenceFailureCapture(
                            actor, false, failureSnapshot,
                        ))
                        if (failedIndex < 0) failedIndex = index
                    }
                }
                outcomes += DikcizSequence.StepOutcome(
                    step.type, stepOk, findActVerified,
                )
                results.put(entry)
                if (stepOk) {
                    completed++
                } else {
                    // PA5: anything but verified stops the
                    // sequence, continueOnError notwithstanding.
                    break
                }
            } catch (exception: DikcizAutomationRequestException) {
                results.put(
                    JSONObject()
                        .put("index", index)
                        .put("type", step.type)
                        .put("ok", false)
                        .put("error", exception.code)
                        .put("message", exception.message.orEmpty())
                        .put("foregroundPackage",
                            sequenceForegroundPackage() ?: JSONObject.NULL)
                        .put("capture",
                            sequenceFailureCapture(
                                actor, false, failureSnapshot,
                            ))
                        .put("elapsedMilliseconds",
                            SystemClock.elapsedRealtime() - stepStarted),
                )
                outcomes += DikcizSequence.StepOutcome(step.type, false)
                if (failedIndex < 0) failedIndex = index
                if (!continueOnError ||
                    step.type == DikcizSequence.FIND_ACT_TYPE
                ) {
                    break
                }
            }
        }
        val result = JSONObject()
            .put("ok", failedIndex < 0)
            .put("steps", steps.size)
            .put("completed", completed)
            .put("failedIndex", failedIndex)
            .put("elapsedMilliseconds", SystemClock.elapsedRealtime() - startedAt)
            .put("checkpoints", DikcizSequence.checkpoints(outcomes))
            .put("results", results)
        DikcizSequence.lastActionVerified(outcomes)?.let { verified ->
            result.put("lastActionVerified", verified)
        }
        // Failure capture also at top level: callers read
        // result.capture, not only results[failedIndex].capture.
        if (failedIndex >= 0) {
            val failed = results.optJSONObject(failedIndex)
            failed?.optJSONObject("capture")?.let {
                result.put("capture", it)
            }
        }
        return result
    }

    /**
     * Parallel read-only batch (T2-1, v4 B1): mirrors sequence --
     * PRECHECK every inner with recordAudit=false under its own
     * execution ID before any executes, re-check access currency
     * before each inner, then dispatch through
     * handleVerifiedCommand with the same ID/actor/access and
     * readOnly=true so claims are recognised (never
     * double-claimed) and filterResult runs per inner. Rate
     * accounting: the outer batch claimed 1 slot at dispatch
     * entry; each executed inner claims its own.
     */
    private fun batch(
        command: DikcizAutomationCommand,
        actor: DikcizActor,
    ): JSONObject {
        // Inner field validation runs inside parse (exact keys +
        // validateCommand), so an invalid inner denies the whole
        // batch before precheck/dispatch (review N-1).
        val calls = DikcizBatch.parse(command.request) { type, envelope ->
            validateCommand(envelope, type)
        }
        return DikcizBatch.execute(
            calls = calls,
            timeoutMilliseconds =
                DikcizBatch.timeoutMilliseconds(command.request),
            outerExecutionId = command.executionId,
            precheck = { call, executionId ->
                DikcizActorPipeline.requireCommand(
                    actor, call.type, call.request,
                    recordAudit = false,
                    policyMode = DikcizPolicy.Mode.PRECHECK,
                    executionId = executionId,
                )
            },
            beforeEach = { command.access?.requireCurrent() },
            dispatch = { call, executionId ->
                val innerRaw = JSONObject(call.request.toString())
                    .put(KEY_REQUEST_ID, UUID.randomUUID().toString())
                    .put(KEY_TYPE, call.type)
                val envelope = JSONObject(
                    handleVerifiedCommand(
                        innerRaw,
                        innerRaw.getString(KEY_REQUEST_ID),
                        authorization = null,
                        readOnly = true,
                        remote = command.access != null,
                        verifiedAccess = command.access,
                        actor = actor,
                        executionId = executionId,
                    ),
                )
                envelope.optJSONObject(KEY_RESULT) ?: JSONObject()
            },
        )
    }

    /** Foreground package, or null when accessibility is unavailable. */
    private fun sequenceForegroundPackage(): String? =
        runCatching { DikcizAccessibilityAutomation.foregroundPackage() }
            .getOrNull()

    private fun sequenceObservation(
        actor: DikcizActor,
        request: JSONObject? = null,
    ): DikcizSequence.Observation {
        // Perf (0.64): full tree snapshot is the expensive read.
        // Only fetch semantic/tree/windows when a predicate needs
        // them; package-only verify is a cheap root read per poll.
        fun needs(vararg keys: String) =
            request == null || keys.any { request.has(it) }
        val semantic = if (needs("expectScreen", "expectPageId")) {
            runCatching {
                callOnMain {
                    DikcizActorContext.withActor(actor) { target.snapshot() }
                }
            }.getOrNull()
        } else null
        val snapshot = if (needs(
                "expectText", "expectTextAbsent",
                "expectContentDescription", "expectViewId",
                "expectWindowClass", "expectNodeCountAtLeast",
                "expectShadeOpen",
            )) {
            runCatching {
                DikcizActorContext.withActor(actor) {
                    DikcizAccessibilityAutomation.snapshot(actor = actor)
                }
            }.getOrNull()
        } else null
        val windows = if (needs(
                "expectShadeOpen", "expectKeyboardVisible",
                "expectWindowClass",
            )) {
            runCatching {
                DikcizActorContext.withActor(actor) {
                    DikcizAccessibilityAutomation.windowsSummary(actor = actor)
                }
            }.getOrNull()
        } else null
        return DikcizSequence.Observation(
            foregroundPackage = sequenceForegroundPackage()
                ?: snapshot?.optString("packageName")?.ifEmpty { null },
            screen = semantic?.optString("screen")?.ifEmpty { null },
            pageId = semantic?.optString("selectedPageId")
                ?.ifEmpty { null },
            snapshot = snapshot,
            windows = windows,
        )
    }

    /** Poll observation until verify expectations hold or timeout. */
    private fun sequenceVerify(
        request: JSONObject,
        actor: DikcizActor,
    ): JSONObject {
        val timeout = if (request.has("timeoutMs")) {
            request.optInt("timeoutMs")
        } else {
            DikcizSequence.DEFAULT_VERIFY_TIMEOUT_MILLISECONDS
        }
        val deadline = SystemClock.elapsedRealtime() + timeout
        var checks = 0
        while (true) {
            checks++
            val outcome = DikcizSequence.evaluateVerify(
                request, sequenceObservation(actor, request),
            )
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (outcome.getBoolean("holds") || remaining <= 0) {
                return outcome.put("checks", checks)
            }
            try {
                Thread.sleep(minOf(100L, remaining))
            } catch (ignored: InterruptedException) {
                Thread.currentThread().interrupt()
                return outcome.put("checks", checks)
            }
        }
    }

    /**
     * Failure-only capture: compact accessibility tree summary.
     * Screenshot is launcher-activity-only in this build (the
     * screenshot command captures Frecency's own window), so a
     * captureScreenshot request is reported unavailable rather
     * than silently returning the wrong window.
     */
    private fun sequenceFailureCapture(
        actor: DikcizActor,
        captureScreenshot: Boolean,
        failureSnapshot: String = "full",
    ): JSONObject {
        if (failureSnapshot == "compact") {
            // PA3 compact answer: capped, no field content.
            return runCatching {
                DikcizActorContext.withActor(actor) {
                    DikcizAccessibilityAutomation.compactSnapshot(
                        actor = actor,
                    )
                }
            }.getOrElse {
                JSONObject().put("unavailable", it.message.orEmpty())
            }
        }
        val capture = runCatching {
            DikcizActorContext.withActor(actor) {
                DikcizSequence.captureSummary(
                    DikcizAccessibilityAutomation.snapshot(actor = actor),
                    DikcizAccessibilityAutomation.windowsSummary(
                        actor = actor,
                    ),
                )
            }
        }.getOrElse {
            JSONObject().put("unavailable", it.message.orEmpty())
        }
        if (captureScreenshot) {
            capture.put(
                "screenshotUnavailable",
                "screenshot capture is launcher-window-only; " +
                    "tree summary returned instead",
            )
        }
        return capture
    }

    private fun verifiedAction(
        command: DikcizAutomationCommand,
        actor: DikcizActor,
    ): JSONObject {
        DikcizVerifiedAction.validate(command.request)
        val action = command.request.getJSONObject("action")
        val innerType = action.getString("type")
        val innerRequest = action.optJSONObject("request") ?: JSONObject()
        val postcondition = command.request.getJSONObject("postcondition")
        if (innerType == TYPE_INTENT && !actor.effective.isOwner) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Verified intent actions are owner-only",
            )
        }
        DikcizVerifiedAction.postconditionDenial(actor, postcondition)?.let {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED, it,
            )
        }
        // N1 pre-check: inner cell under originating actor, before
        // acting. PRECHECK creates the pending confirmation when
        // required; the inner dispatch below is the committing
        // EXECUTE (binding ignores the added requestId/type). The
        // inner dispatch is its own dispatch: it mints a fresh
        // server execution identity here, threaded through its
        // pre-check, committing check and handler re-checks —
        // distinct from the outer verifiedAction dispatch, so it
        // claims its own rate slot / approval.
        val innerExecutionId = DikcizActorPipeline.newExecutionId()
        DikcizActorPipeline.requireCommand(
            actor, innerType, innerRequest,
            recordAudit = false, policyMode = DikcizPolicy.Mode.PRECHECK,
            executionId = innerExecutionId,
        )
        val context = target.hostContext()
        val revisionAtStart = context?.let {
            DikcizStateSnapshot.sectionsFor(it, actor, listOf("launcher"))
                .optJSONObject("launcher")?.optString("configRevision")
                ?.takeIf { revision -> revision.isNotEmpty() }
        }
        val startedAt = SystemClock.elapsedRealtime()
        val innerRaw = JSONObject(innerRequest.toString())
            .put(KEY_REQUEST_ID, UUID.randomUUID().toString())
            .put(KEY_TYPE, innerType)
        val actionResult: JSONObject = try {
            val envelope = JSONObject(
                handleVerifiedCommand(
                    innerRaw,
                    innerRaw.getString(KEY_REQUEST_ID),
                    authorization = null,
                    readOnly = false,
                    remote = command.access != null,
                    verifiedAccess = command.access,
                    actor = actor,
                    executionId = innerExecutionId,
                ),
            )
            envelope.optJSONObject(KEY_RESULT) ?: JSONObject()
        } catch (exception: DikcizAutomationRequestException) {
            return JSONObject()
                .put("state", "action_failed")
                .put("innerType", innerType)
                .put("error", exception.code)
                .put("message", exception.message.orEmpty())
                .put("checks", 0)
                .put(
                    "elapsedMilliseconds",
                    SystemClock.elapsedRealtime() - startedAt,
                )
        }
        val timeout = command.request.optInt(
            KEY_TIMEOUT_MILLISECONDS,
            DikcizVerifiedAction.DEFAULT_TIMEOUT_MILLISECONDS,
        )
        val poll = command.request.optInt(
            "pollIntervalMilliseconds",
            DikcizVerifiedAction.DEFAULT_POLL_INTERVAL_MILLISECONDS,
        )
        val deadline = SystemClock.elapsedRealtime() + timeout
        var checks = 0
        var last: DikcizVerifiedAction.Observation? = null
        while (true) {
            command.access?.requireCurrent()
            checks++
            last = observePostcondition(
                postcondition, actor, revisionAtStart,
            )
            if (last.holds && last.verifiable) {
                return verifiedResult(
                    "verified", innerType, actionResult, last, checks,
                    startedAt,
                )
            }
            if (last.holds && !last.verifiable) {
                // Observed through a source that cannot prove it
                // (coarse foreground, unavailable service): report
                // unverified immediately rather than polling to a
                // timeout that implies failure.
                return verifiedResult(
                    "unverified", innerType, actionResult, last, checks,
                    startedAt,
                )
            }
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0) break
            try {
                Thread.sleep(minOf(poll.toLong(), remaining))
            } catch (exception: InterruptedException) {
                Thread.currentThread().interrupt()
                throw DikcizAutomationRequestException(
                    ERROR_TIMEOUT, "Verified action polling was interrupted",
                    cause = exception,
                )
            }
        }
        val observation = last ?: DikcizVerifiedAction.Observation(
            false, false, JSONObject(),
        )
        return verifiedResult(
            if (observation.verifiable) "timeout" else "unverified",
            innerType, actionResult, observation, checks, startedAt,
        )
    }

    private fun verifiedResult(
        state: String,
        innerType: String,
        actionResult: JSONObject,
        observation: DikcizVerifiedAction.Observation,
        checks: Int,
        startedAt: Long,
    ): JSONObject = JSONObject()
        .put("state", state)
        .put("innerType", innerType)
        .put("actionResult", actionResult)
        .put("observed", observation.observed)
        .put("verifiable", observation.verifiable)
        .put("checks", checks)
        .put(
            "elapsedMilliseconds",
            SystemClock.elapsedRealtime() - startedAt,
        )

    /**
     * One postcondition observation, shared by verifiedAction
     * polling and PA4 find-act expect checks (identical sources
     * and honesty rules).
     */
    private fun observePostcondition(
        postcondition: JSONObject,
        actor: DikcizActor,
        revisionAtStart: String?,
    ): DikcizVerifiedAction.Observation {
        val context = target.hostContext()
        val sections = context?.let {
            DikcizStateSnapshot.sectionsFor(
                it, actor,
                listOf("device", "launcher", "foreground", "notifications"),
            )
        } ?: JSONObject()
        val semantic = runCatching {
            callOnMain {
                DikcizActorContext.withActor(actor) { target.snapshot() }
            }
        }.getOrNull()
        val packageName = postcondition.optString("packageName")
        val installed = if (packageName.isNotEmpty() && context != null) {
            runCatching {
                context.packageManager.getPackageInfo(packageName, 0)
                true
            }.getOrDefault(false)
        } else {
            null
        }
        val accessibilityTexts = if (
            postcondition.optString("kind") == "accessibilityNodePresent" &&
            context != null &&
            DikcizAccessibilityAutomation.isEnabled(context)
        ) {
            runCatching {
                listOf(
                    DikcizAccessibilityAutomation.snapshot(
                        redactDock =
                            !DikcizActorPipeline.mayReadUsage(actor),
                        redactAgentCards =
                            !DikcizActorPipeline
                                .mayReadAgentCardsOnScreen(actor),
                        redactHidden =
                            !DikcizActorPipeline.maySeeHidden(actor),
                    ).toString(),
                )
            }.getOrNull()
        } else {
            null
        }
        return DikcizVerifiedAction.evaluate(
            postcondition, sections, semantic, installed,
            accessibilityTexts, revisionAtStart,
        )
    }

    /**
     * PA4 find-and-act: parse (step 1), then the step sequence
     * over runtime ports. The outer dispatch already ran the
     * command.findAct pipeline check; authorize() adds the
     * inner-action and screen-read checks.
     */
    internal fun findAct(
        command: DikcizAutomationCommand,
        actor: DikcizActor,
    ): JSONObject {
        val request = DikcizFindActRequest.parse(
            command.request,
            target.hostContext()?.packageName,
        )
        return DikcizFindActRuntime(
            actor = actor,
            access = command.access,
            executionId = command.executionId,
            hostContext = { target.hostContext() },
            observe = { expect, revisionAtStart ->
                observePostcondition(expect, actor, revisionAtStart)
            },
            revisionAtStart = {
                target.hostContext()?.let { context ->
                    DikcizStateSnapshot.sectionsFor(
                        context, actor, listOf("launcher"),
                    ).optJSONObject("launcher")
                        ?.optString("configRevision")
                        ?.takeIf { it.isNotEmpty() }
                }
            },
        ).execute(request)
    }

    /**
     * PA5 sequence pre-check for a findAct step: all three
     * permissions plus postcondition read authority, before any
     * step executes. Throws the same refusal as the tool.
     */
    internal fun precheckFindActStep(
        rawRequest: JSONObject,
        actor: DikcizActor,
        access: DikcizRemoteAccess?,
        executionId: String,
    ) {
        val request = DikcizFindActRequest.parse(
            rawRequest,
            target.hostContext()?.packageName,
        )
        DikcizActorPipeline.requireCommand(
            actor, DikcizFindActRequest.TYPE, rawRequest,
            recordAudit = false,
            policyMode = DikcizPolicy.Mode.PRECHECK,
            executionId = executionId,
        )
        DikcizFindActRuntime(
            actor = actor,
            access = access,
            executionId = executionId,
            hostContext = { target.hostContext() },
            observe = { expect, revisionAtStart ->
                observePostcondition(expect, actor, revisionAtStart)
            },
            revisionAtStart = { null },
        ).authorize(request)
    }

    private fun waitForAutomationView(command: DikcizAutomationCommand): JSONObject {
        val semanticID = command.request.getString(KEY_SEMANTIC_ID)
        val timeoutMilliseconds = command.request.getInt(KEY_TIMEOUT_MILLISECONDS)
        val deadlineMilliseconds = SystemClock.elapsedRealtime() + timeoutMilliseconds
        // No cheap existence check exists on the target API (only
        // the full snapshot, which the result also returns), so
        // polls back off per DikcizWaitPollSchedule instead of
        // rebuilding the snapshot on the main thread every 50 ms.
        var pollIntervalMilliseconds =
            DikcizWaitPollSchedule.INITIAL_INTERVAL_MILLISECONDS
        var snapshot: JSONObject
        while (true) {
            command.access?.requireCurrent()
            snapshot = callOnMain {
                DikcizActorContext.withActor(
                    command.actor ?: command.access?.let(DikcizActor::token),
                ) { target.snapshot() }
            }
            val node = snapshot.optJSONArray(KEY_NODES)
                ?.let { nodes ->
                    (0 until nodes.length())
                        .asSequence()
                        .mapNotNull(nodes::optJSONObject)
                        .firstOrNull { candidate -> candidate.optString(KEY_SEMANTIC_ID) == semanticID }
                }
            if (node != null) {
                return JSONObject()
                    .put(KEY_FOUND, true)
                    .put(KEY_NODE, node)
                    .put(KEY_SNAPSHOT, snapshot)
            }
            val remainingMilliseconds = deadlineMilliseconds - SystemClock.elapsedRealtime()
            if (remainingMilliseconds <= 0) {
                return JSONObject()
                    .put(KEY_FOUND, false)
                    .put(KEY_SEMANTIC_ID, semanticID)
                    .put(KEY_SNAPSHOT, snapshot)
            }
            try {
                // Clamp to the deadline so the final poll still
                // lands exactly at timeout, as before.
                Thread.sleep(minOf(pollIntervalMilliseconds, remainingMilliseconds))
            } catch (exception: InterruptedException) {
                Thread.currentThread().interrupt()
                throw DikcizAutomationRequestException(ERROR_TIMEOUT, MESSAGE_WAIT_INTERRUPTED, cause = exception)
            }
            pollIntervalMilliseconds =
                DikcizWaitPollSchedule.nextIntervalMilliseconds(pollIntervalMilliseconds)
        }
    }

    private fun validateAddWidget(request: JSONObject) {
        val widgetType = request.requireBoundedString(KEY_WIDGET_TYPE, MAXIMUM_SEMANTIC_ID_CHARACTERS)
        if (widgetType !in SUPPORTED_ADD_WIDGET_TYPES) {
            throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                "widgetType must be html, appGroup, suggestions, or categories",
            )
        }
        if (request.has(KEY_PAGE_ID)) request.requireBoundedString(KEY_PAGE_ID, MAXIMUM_SEMANTIC_ID_CHARACTERS)
        if (request.has(KEY_TITLE)) {
            validateWidgetTitle(request)
        }
        if (request.has(KEY_PACKAGE_ID)) {
            if (widgetType != WIDGET_TYPE_HTML) {
                throw DikcizAutomationRequestException(
                    ERROR_VALIDATION_FAILED,
                    "packageId is only valid for html template widgets",
                )
            }
            request.requireBoundedString(KEY_PACKAGE_ID, MAXIMUM_PACKAGE_ID_CHARACTERS)
        }
        if (widgetType != WIDGET_TYPE_APP_GROUP) {
            if (request.has(KEY_COMPONENTS)) {
                throw DikcizAutomationRequestException(
                    ERROR_VALIDATION_FAILED,
                    "components is only valid for appGroup",
                )
            }
            return
        }
        validateComponents(request)
    }

    private fun validateWidgetTitle(request: JSONObject) {
        val title = request.requireBoundedString(KEY_TITLE, HomeConfigStore.HARD_MAXIMUM_TITLE_CHARACTERS)
        if (title.isBlank() || title.any(Char::isISOControl)) {
            throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, "invalid widget title")
        }
    }

    private fun validateComponents(request: JSONObject) {
        val components = request.requireArray(KEY_COMPONENTS)
        if (components.length() !in AppGroupLimits.MINIMUM_COMPONENTS..AppGroupLimits.MAXIMUM_COMPONENTS) {
            throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                "components must contain ${AppGroupLimits.MINIMUM_COMPONENTS} to ${AppGroupLimits.MAXIMUM_COMPONENTS} Android components",
            )
        }
        val memberNames = mutableSetOf<ComponentName>()
        for (index in 0 until components.length()) {
            val name = parseComponent(components.opt(index))
                ?: throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, "components[$index] must be an Android component")
            if (!memberNames.add(name)) {
                throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, "components[$index] is a duplicate")
            }
        }
    }

    private fun parseComponent(value: Any?): ComponentName? {
        return (value as? String)
            ?.takeIf { it.length <= MAXIMUM_COMPONENT_CHARACTERS && it.none(Char::isISOControl) }
            ?.let(ComponentName::unflattenFromString)
            ?.takeIf { it.packageName.isNotBlank() && it.className.isNotBlank() }
    }

    private fun JSONObject.requireOnlyFields(allowed: Set<String>, context: String) {
        val unexpected = keys().asSequence()
            .filter { it !in allowed && it !in setOf(KEY_REQUEST_ID, KEY_TYPE) }
            .toList()
        if (unexpected.isNotEmpty()) {
            throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                "$context does not accept field ${unexpected.first()}",
            )
        }
    }

    private fun JSONObject.requireBooleanField(key: String) {
        if (opt(key) !is Boolean) {
            throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, "field $key must be a boolean")
        }
    }

    /**
     * Category management (0.78.0): create (title, optional id
     * and initial components), rename (categoryId, title),
     * delete (categoryId, confirm), assign/unassign
     * (categoryId, component or components). Optional
     * expectedConfigRevision CAS on every mutation.
     */
    private fun validateCategoryManage(request: JSONObject) {
        val action = request.requireBoundedString(
            KEY_ACTION, MAXIMUM_ACTION_CHARACTERS,
        )
        fun categoryId() {
            request.requireBoundedString(
                KEY_CATEGORY_ID, MAXIMUM_ID_CHARACTERS,
            )
        }
        fun components() {
            if (request.has(KEY_COMPONENT) &&
                parseComponent(request.opt(KEY_COMPONENT)) == null
            ) {
                throw DikcizAutomationRequestException(
                    ERROR_VALIDATION_FAILED,
                    "component must be an Android component",
                )
            }
            if (request.has(KEY_COMPONENTS)) {
                val values = request.requireArray(KEY_COMPONENTS)
                if (values.length() !in
                    1..DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS
                ) {
                    throw DikcizAutomationRequestException(
                        ERROR_VALIDATION_FAILED,
                        "components must contain 1 to " +
                            "${DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS} " +
                            "Android components",
                    )
                }
                for (index in 0 until values.length()) {
                    if (parseComponent(values.opt(index)) == null) {
                        throw DikcizAutomationRequestException(
                            ERROR_VALIDATION_FAILED,
                            "components[$index] must be an Android component",
                        )
                    }
                }
            }
        }
        when (action) {
            ACTION_CREATE -> {
                request.requireOnlyFields(
                    setOf(
                        KEY_ACTION, KEY_CATEGORY_ID, KEY_TITLE,
                        KEY_COMPONENTS, KEY_EXPECTED_CONFIG_REVISION,
                    ),
                    "categoryManage create",
                )
                if (request.has(KEY_CATEGORY_ID)) categoryId()
                validateWidgetTitle(request)
                components()
            }
            ACTION_RENAME -> {
                request.requireOnlyFields(
                    setOf(
                        KEY_ACTION, KEY_CATEGORY_ID, KEY_TITLE,
                        KEY_EXPECTED_CONFIG_REVISION,
                    ),
                    "categoryManage rename",
                )
                categoryId()
                validateWidgetTitle(request)
            }
            ACTION_DELETE -> {
                request.requireOnlyFields(
                    setOf(
                        KEY_ACTION, KEY_CATEGORY_ID, KEY_CONFIRM,
                        KEY_EXPECTED_CONFIG_REVISION,
                    ),
                    "categoryManage delete",
                )
                categoryId()
                if (request.has(KEY_CONFIRM)) {
                    request.requireBooleanField(KEY_CONFIRM)
                }
            }
            ACTION_ASSIGN, ACTION_UNASSIGN -> {
                request.requireOnlyFields(
                    setOf(
                        KEY_ACTION, KEY_CATEGORY_ID, KEY_COMPONENT,
                        KEY_COMPONENTS, KEY_EXPECTED_CONFIG_REVISION,
                    ),
                    "categoryManage $action",
                )
                categoryId()
                if (!request.has(KEY_COMPONENT) &&
                    !request.has(KEY_COMPONENTS)
                ) {
                    throw DikcizAutomationRequestException(
                        ERROR_VALIDATION_FAILED,
                        "categoryManage $action requires component " +
                            "or components",
                    )
                }
                components()
            }
            else -> throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                "action must be create, rename, delete, assign, " +
                    "or unassign",
            )
        }
        validateExpectedRevision(request)
    }

    private fun validatePageManage(request: JSONObject) {
        val action = request.requireBoundedString(KEY_ACTION, MAXIMUM_ACTION_CHARACTERS)
        when (action) {
            ACTION_CREATE -> {
                request.requireOnlyFields(setOf(KEY_ACTION, KEY_PAGE_ID, KEY_TITLE, KEY_AXIS, KEY_SIDE), "pageManage create")
                if (request.has(KEY_PAGE_ID)) request.requireBoundedString(KEY_PAGE_ID, MAXIMUM_SEMANTIC_ID_CHARACTERS)
                if (request.has(KEY_TITLE)) validateWidgetTitle(request)
                if (request.has(KEY_AXIS) && request.requireBoundedString(KEY_AXIS, MAXIMUM_ACTION_CHARACTERS) !in PAGE_AXES) {
                    throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, "axis must be horizontal or vertical")
                }
                if (request.has(KEY_SIDE) && request.requireBoundedString(KEY_SIDE, MAXIMUM_ACTION_CHARACTERS) !in PAGE_SIDES) {
                    throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, "side must be before or after")
                }
            }
            ACTION_DELETE -> {
                request.requireOnlyFields(setOf(KEY_ACTION, KEY_PAGE_ID, KEY_CONFIRM, KEY_DISCARD_QUARANTINED), "pageManage delete")
                request.requireBoundedString(KEY_PAGE_ID, MAXIMUM_SEMANTIC_ID_CHARACTERS)
                if (request.has(KEY_CONFIRM)) request.requireBooleanField(KEY_CONFIRM)
            }
            ACTION_RENAME -> {
                request.requireOnlyFields(setOf(KEY_ACTION, KEY_PAGE_ID, KEY_TITLE), "pageManage rename")
                request.requireBoundedString(KEY_PAGE_ID, MAXIMUM_SEMANTIC_ID_CHARACTERS)
                validateWidgetTitle(request)
            }
            ACTION_MOVE -> {
                request.requireOnlyFields(setOf(KEY_ACTION, KEY_PAGE_ID, KEY_DIRECTION), "pageManage move")
                request.requireBoundedString(KEY_PAGE_ID, MAXIMUM_SEMANTIC_ID_CHARACTERS)
                if (request.requireBoundedString(KEY_DIRECTION, MAXIMUM_ACTION_CHARACTERS) !in PAGE_DIRECTIONS) {
                    throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, "direction must be left, right, up, or down")
                }
            }
            ACTION_LOCK -> {
                request.requireOnlyFields(setOf(KEY_ACTION, KEY_PAGE_ID, KEY_LOCKED), "pageManage lock")
                request.requireBoundedString(KEY_PAGE_ID, MAXIMUM_SEMANTIC_ID_CHARACTERS)
                request.requireBooleanField(KEY_LOCKED)
            }
            ACTION_SET_HOME -> {
                request.requireOnlyFields(setOf(KEY_ACTION, KEY_PAGE_ID), "pageManage setHome")
                request.requireBoundedString(KEY_PAGE_ID, MAXIMUM_SEMANTIC_ID_CHARACTERS)
            }
            else -> throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                "action must be create, delete, rename, move, lock, or setHome",
            )
        }
    }

    private fun validateWidgetManage(request: JSONObject) {
        val action = request.requireBoundedString(KEY_ACTION, MAXIMUM_ACTION_CHARACTERS)
        when (action) {
            ACTION_DELETE -> {
                request.requireOnlyFields(setOf(KEY_ACTION, KEY_WIDGET_ADDRESS, KEY_CONFIRM), "widgetManage delete")
                request.requireBoundedString(KEY_WIDGET_ADDRESS, MAXIMUM_SEMANTIC_ID_CHARACTERS)
                if (request.has(KEY_CONFIRM)) request.requireBooleanField(KEY_CONFIRM)
            }
            ACTION_PATCH -> {
                request.requireOnlyFields(
                    setOf(
                        KEY_ACTION, KEY_WIDGET_ADDRESS, KEY_TITLE, KEY_ENABLED, KEY_LOCKED, KEY_STYLE,
                        KEY_COMPONENT, KEY_DISPLAY_STYLE, KEY_COMPONENTS, KEY_SHOW_TITLE,
                        KEY_SHOW_WHY_LABELS, KEY_MAX_COUNT, KEY_AUTO_SORT,
                        KEY_TOP_COUNT, KEY_SHOW_SEARCH, KEY_RANKING,
                        KEY_LAYOUT_MODE, KEY_SIZE, KEY_OPTIONS,
                    ),
                    "widgetManage patch",
                )
                request.requireBoundedString(KEY_WIDGET_ADDRESS, MAXIMUM_SEMANTIC_ID_CHARACTERS)
                val patchFields = listOf(
                    KEY_TITLE, KEY_ENABLED, KEY_LOCKED, KEY_STYLE,
                    KEY_COMPONENT, KEY_DISPLAY_STYLE, KEY_COMPONENTS, KEY_SHOW_TITLE,
                    KEY_SHOW_WHY_LABELS, KEY_MAX_COUNT, KEY_AUTO_SORT,
                    KEY_TOP_COUNT, KEY_SHOW_SEARCH, KEY_RANKING,
                    KEY_LAYOUT_MODE, KEY_SIZE, KEY_OPTIONS,
                ).filter(request::has)
                if (patchFields.isEmpty()) {
                    throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, "patch requires at least one field to change")
                }
                if (request.has(KEY_TITLE)) validateWidgetTitle(request)
                if (request.has(KEY_ENABLED)) request.requireBooleanField(KEY_ENABLED)
                if (request.has(KEY_LOCKED)) request.requireBooleanField(KEY_LOCKED)
                if (request.has(KEY_SHOW_TITLE)) request.requireBooleanField(KEY_SHOW_TITLE)
                if (request.has(KEY_SHOW_WHY_LABELS)) {
                    request.requireBooleanField(KEY_SHOW_WHY_LABELS)
                }
                if (request.has(KEY_AUTO_SORT) &&
                    !request.isNull(KEY_AUTO_SORT)
                ) {
                    request.requireBooleanField(KEY_AUTO_SORT)
                }
                if (request.has(KEY_SHOW_SEARCH)) {
                    request.requireBooleanField(KEY_SHOW_SEARCH)
                }
                if (request.has(KEY_RANKING) &&
                    !request.isNull(KEY_RANKING) &&
                    request.opt(KEY_RANKING) !=
                    DikcizSuggestionsRanking.Dynamic.persistedValue
                ) {
                    throw DikcizAutomationRequestException(
                        ERROR_VALIDATION_FAILED,
                        "ranking must be \"dynamic\" or null",
                    )
                }
                if (request.has(KEY_LAYOUT_MODE) &&
                    !request.isNull(KEY_LAYOUT_MODE) &&
                    request.opt(KEY_LAYOUT_MODE) !=
                    DikcizSuggestionsLayoutMode.Grid
                        .persistedValue
                ) {
                    throw DikcizAutomationRequestException(
                        ERROR_VALIDATION_FAILED,
                        "layoutMode must be \"grid\" or null",
                    )
                }
                if (request.has(KEY_TOP_COUNT) &&
                    !request.isNull(KEY_TOP_COUNT)
                ) {
                    val topCount = request.opt(KEY_TOP_COUNT)
                    if (topCount !is Number ||
                        topCount.toLong().toDouble() !=
                        topCount.toDouble() ||
                        topCount.toLong() !in
                        DikcizCategoriesWidgetCodec
                            .MINIMUM_TOP_COUNT.toLong()..
                        DikcizCategoriesWidgetCodec
                            .MAXIMUM_TOP_COUNT.toLong()
                    ) {
                        throw DikcizAutomationRequestException(
                            ERROR_VALIDATION_FAILED,
                            "topCount must be null (one row) or " +
                                "${DikcizCategoriesWidgetCodec.MINIMUM_TOP_COUNT} through " +
                                "${DikcizCategoriesWidgetCodec.MAXIMUM_TOP_COUNT}",
                        )
                    }
                }
                if (request.has(KEY_MAX_COUNT) &&
                    !request.isNull(KEY_MAX_COUNT)
                ) {
                    val maxCount = request.opt(KEY_MAX_COUNT)
                    if (maxCount !is Number ||
                        maxCount.toLong().toDouble() !=
                        maxCount.toDouble() ||
                        maxCount.toLong() !in
                        DikcizSuggestionsWidgetCodec
                            .MINIMUM_MAX_COUNT.toLong()..
                        DikcizSuggestions
                            .MAXIMUM_GRID_WIDGET_SUGGESTIONS
                            .toLong()
                    ) {
                        throw DikcizAutomationRequestException(
                            ERROR_VALIDATION_FAILED,
                            "maxCount must be null (Auto) or " +
                                "${DikcizSuggestionsWidgetCodec.MINIMUM_MAX_COUNT} through " +
                                "${DikcizSuggestions.MAXIMUM_GRID_WIDGET_SUGGESTIONS} (above 8 needs layoutMode grid)",
                        )
                    }
                }
                if (request.has(KEY_STYLE) && !request.isNull(KEY_STYLE)) request.requireObject(KEY_STYLE)
                if (request.has(KEY_COMPONENT) && parseComponent(request.opt(KEY_COMPONENT)) == null) {
                    throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, "component must be an Android component")
                }
                if (request.has(KEY_DISPLAY_STYLE) &&
                    request.requireBoundedString(KEY_DISPLAY_STYLE, MAXIMUM_ACTION_CHARACTERS) !in APP_DISPLAY_STYLES
                ) {
                    throw DikcizAutomationRequestException(
                        ERROR_VALIDATION_FAILED,
                        "displayStyle must be iconLabel, button, or buttonIconLabel",
                    )
                }
                if (request.has(KEY_COMPONENTS)) validateComponents(request)
                // Unified size/options shape (0.75.0): parse
                // here so a malformed object fails validation
                // before any actor/policy work; per-type
                // applicability is checked at patch time.
                try {
                    DikcizWidgetOptionsCodec.parseSizePatch(
                        request, "widgetManage patch",
                    )
                    DikcizWidgetOptionsCodec.parseOptionsPatch(
                        request, "widgetManage patch",
                    )
                } catch (exception: HomeConfigException) {
                    throw DikcizAutomationRequestException(
                        ERROR_VALIDATION_FAILED,
                        exception.message.orEmpty(),
                        cause = exception,
                    )
                }
            }
            ACTION_SAVE_TO_LIBRARY -> {
                request.requireOnlyFields(
                    setOf(KEY_ACTION, KEY_WIDGET_ADDRESS, KEY_PACKAGE_ID, KEY_CONFIRM),
                    "widgetManage saveToLibrary",
                )
                request.requireBoundedString(KEY_WIDGET_ADDRESS, MAXIMUM_SEMANTIC_ID_CHARACTERS)
                request.requireBoundedString(KEY_PACKAGE_ID, MAXIMUM_PACKAGE_ID_CHARACTERS)
                if (request.has(KEY_CONFIRM)) request.requireBooleanField(KEY_CONFIRM)
            }
            else -> throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                "action must be delete, patch, or saveToLibrary",
            )
        }
    }

    private fun validateProviderManage(request: JSONObject) {
        val action = request.requireBoundedString(KEY_ACTION, MAXIMUM_ACTION_CHARACTERS)
        when (action) {
            ACTION_ADD -> {
                request.requireOnlyFields(setOf(KEY_ACTION, KEY_PROVIDER, KEY_PAGE_ID, KEY_TITLE), "providerManage add")
                if (parseComponent(request.opt(KEY_PROVIDER)) == null) {
                    throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, "provider must be an Android component")
                }
                if (request.has(KEY_PAGE_ID)) request.requireBoundedString(KEY_PAGE_ID, MAXIMUM_SEMANTIC_ID_CHARACTERS)
                if (request.has(KEY_TITLE)) validateWidgetTitle(request)
            }
            ACTION_RECONFIGURE -> {
                request.requireOnlyFields(setOf(KEY_ACTION, KEY_WIDGET_ADDRESS), "providerManage reconfigure")
                request.requireBoundedString(KEY_WIDGET_ADDRESS, MAXIMUM_SEMANTIC_ID_CHARACTERS)
            }
            else -> throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                "action must be add or reconfigure",
            )
        }
    }

    private fun validateCataloguePaging(request: JSONObject, allowSort: Boolean) {
        if (request.has(KEY_QUERY)) {
            request.requireBoundedString(KEY_QUERY, MAXIMUM_APP_QUERY_CHARACTERS)
        }
        if (request.has(KEY_OFFSET)) request.requireBoundedInt(KEY_OFFSET, 0, MAXIMUM_CATALOGUE_OFFSET)
        if (request.has(KEY_LIMIT)) request.requireBoundedInt(KEY_LIMIT, 1, MAXIMUM_CATALOGUE_LIMIT)
        if (allowSort && request.has(KEY_SORT) &&
            request.requireBoundedString(KEY_SORT, MAXIMUM_ACTION_CHARACTERS) !in APP_CATALOGUE_SORTS
        ) {
            throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, "sort must be label, foreground or frecency")
        }
    }

    private fun validateRevisionFields(request: JSONObject) {
        if (request.has(KEY_EXPECTED_REVISION) &&
            !DikcizCanonicalJson.isRevision(request.optString(KEY_EXPECTED_REVISION))
        ) {
            throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                "expectedCurrentRevision must be a sha256: revision",
            )
        }
        if (request.has(KEY_ALLOW_WITHOUT_UNDO) &&
            request.opt(KEY_ALLOW_WITHOUT_UNDO) !is Boolean
        ) {
            throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED, "allowWithoutUndo must be boolean",
            )
        }
        validateDiscardQuarantined(request)
    }

    /** P1.5 RB5/RB8 explicit discard signal; owner authority is
     * enforced at the store choke point, never by this flag alone. */
    private fun validateDiscardQuarantined(request: JSONObject) {
        if (request.has(KEY_DISCARD_QUARANTINED) &&
            request.opt(KEY_DISCARD_QUARANTINED) !is Boolean
        ) {
            throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                "discardQuarantined must be boolean",
            )
        }
    }

    private fun validateCommand(request: JSONObject, commandType: String) {
        if (commandType == TYPE_TASKER_PERSIST) {
            // Schema fields plus the persist-specific shape
            // (confirmId/dryRun/timeoutMs); the native-fields path
            // below would not reach DikcizBridgeCommands.validate
            // for this type.
            DikcizNativeCommands.validate(commandType, request, true)
            DikcizTaskerPersist.validate(request)
            return
        }
        if (commandType in DikcizNativeCommands.FIELDS) {
            DikcizNativeCommands.validate(commandType, request, true)
            return
        }
        if (commandType in DikcizFileCommands.FIELDS) {
            DikcizFileCommands.validate(commandType, request, true)
            return
        }
        when (commandType) {
            DikcizDeviceInspection.TYPE_PACKAGE_INFO,
            DikcizDeviceInspection.TYPE_LAUNCHER_HANDOFF,
            -> DikcizDeviceInspection.validatePackageName(request)
            TYPE_FIND,
            TYPE_TAP,
            TYPE_LONG_PRESS,
            TYPE_LAUNCH_APP,
            -> request.requireBoundedString(KEY_SEMANTIC_ID, MAXIMUM_SEMANTIC_ID_CHARACTERS)

            TYPE_SELECT_PAGE -> request.requireBoundedString(KEY_PAGE_ID, MAXIMUM_SEMANTIC_ID_CHARACTERS)
            DikcizVerifiedAction.TYPE -> DikcizVerifiedAction.validate(request)
            DikcizSequence.TYPE -> DikcizSequence.validate(request)
            DikcizFindActRequest.TYPE -> DikcizFindActRequest.parse(
                request,
                target.hostContext()?.packageName,
            )
            TYPE_BATCH -> DikcizBatch.validate(request)
            DikcizLayoutApply.TYPE -> DikcizLayoutApply.validate(request)
            TYPE_ADD_WIDGET -> validateAddWidget(request)
            TYPE_PAGE_MANAGE -> {
                validatePageManage(request)
                validateDiscardQuarantined(request)
            }
            TYPE_WIDGET_MANAGE -> validateWidgetManage(request)
            TYPE_PROVIDER_MANAGE -> validateProviderManage(request)
            TYPE_THEME_APPLY -> request.requireBoundedString(KEY_THEME_ID, MAXIMUM_SEMANTIC_ID_CHARACTERS)
            TYPE_LAUNCHER_CATALOGUE -> Unit
            TYPE_PROVIDER_CATALOGUE -> validateCataloguePaging(request, allowSort = false)
            TYPE_CONFIG_VALIDATE -> request.requireObject(KEY_CONFIG)
            DikcizDeviceInspection.TYPE_RESTART -> {
                if (request.has(KEY_SAFE_MODE)) request.requireBooleanField(KEY_SAFE_MODE)
            }

            TYPE_GRID_SET -> {
                request.requireBoundedInt(
                    KEY_COLUMNS,
                    DikcizNativeGrid.MINIMUM_COLUMNS,
                    DikcizNativeGrid.MAXIMUM_COLUMNS,
                )
                request.requireBoundedInt(
                    KEY_ROWS,
                    DikcizNativeGrid.MINIMUM_ROWS,
                    DikcizNativeGrid.MAXIMUM_ROWS,
                )
                request.requireBoundedInt(
                    KEY_GAP_DP,
                    DikcizNativeGrid.MINIMUM_GAP_DP,
                    DikcizNativeGrid.MAXIMUM_GAP_DP,
                )
                request.requireBoundedInt(
                    KEY_OUTER_PADDING_DP,
                    DikcizNativeGrid.MINIMUM_OUTER_PADDING_DP,
                    DikcizNativeGrid.MAXIMUM_OUTER_PADDING_DP,
                )
            }

            TYPE_WIDGET_MOVE, TYPE_WIDGET_RESIZE -> {
                request.requireBoundedString(KEY_WIDGET_ADDRESS, MAXIMUM_SEMANTIC_ID_CHARACTERS)
                request.requireGridCell()
            }
            TYPE_SCROLL_BY -> request.requireBoundedInt(
                KEY_DELTA_Y,
                MINIMUM_SCROLL_DELTA,
                MAXIMUM_SCROLL_DELTA,
            )

            TYPE_SET_TEXT -> {
                request.requireBoundedString(KEY_SEMANTIC_ID, MAXIMUM_SEMANTIC_ID_CHARACTERS)
                request.requireBoundedString(KEY_TEXT, MAXIMUM_TEXT_CHARACTERS, allowBlank = true)
            }

            TYPE_CONFIG_REPLACE,
            TYPE_CONFIG_SEED,
            -> {
                request.requireObject(KEY_CONFIG)
                validateRevisionFields(request)
            }

            TYPE_RESET -> validateRevisionFields(request)

            TYPE_WAIT_FOR -> {
                request.requireBoundedString(KEY_SEMANTIC_ID, MAXIMUM_SEMANTIC_ID_CHARACTERS)
                request.requireBoundedInt(
                    KEY_TIMEOUT_MILLISECONDS,
                    MINIMUM_WAIT_TIMEOUT_MILLISECONDS,
                    MAXIMUM_WAIT_TIMEOUT_MILLISECONDS,
                )
            }

            TYPE_SHELL -> {
                DikcizPrivilegedShell.validateOptions(request)
                request.requireBoundedString(KEY_COMMAND, MAXIMUM_SHELL_COMMAND_CHARACTERS)
                if (request.has(KEY_ROOT) && request.opt(KEY_ROOT) !is Boolean) {
                    throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_INVALID_ROOT_REQUEST)
                }
                if (request.has(KEY_BACKEND)) {
                    val backend = request.opt(KEY_BACKEND)
                    if (backend !is String || backend !in SHELL_BACKENDS) {
                        throw DikcizAutomationRequestException(
                            ERROR_VALIDATION_FAILED, MESSAGE_INVALID_SHELL_BACKEND,
                        )
                    }
                    val root = request.opt(KEY_ROOT) as? Boolean
                    if (root != null && root != (backend == BACKEND_ROOT)) {
                        throw DikcizAutomationRequestException(
                            ERROR_VALIDATION_FAILED, MESSAGE_INVALID_SHELL_BACKEND,
                        )
                    }
                }
            }
            TYPE_AUTOMATION_DISPATCH -> {
                request.requireBoundedString(KEY_SOURCE_WIDGET_ADDRESS, MAXIMUM_SEMANTIC_ID_CHARACTERS)
                request.requireArray(KEY_ACTIONS)
            }
            TYPE_ACCESSIBILITY_ACTION -> {
                request.requireBoundedString(KEY_SNAPSHOT_ID, MAXIMUM_ACCESSIBILITY_SNAPSHOT_ID_CHARACTERS)
                request.requireBoundedString(KEY_NODE_ID, MAXIMUM_ACCESSIBILITY_NODE_ID_CHARACTERS)
                request.requireBoundedString(KEY_ACTION, MAXIMUM_ACCESSIBILITY_ACTION_CHARACTERS)
                if (request.has(KEY_TEXT)) {
                    request.requireBoundedString(KEY_TEXT, MAXIMUM_TEXT_CHARACTERS)
                }
            }
            DikcizPermissionRequests.TYPE_REQUEST -> DikcizPermissionRequests.requirement(request)
            TYPE_APP_CATALOGUE -> {
                validateCataloguePaging(request, allowSort = true)
                if (request.has(KEY_WINDOW_DAYS)) {
                    request.requireBoundedInt(KEY_WINDOW_DAYS, MINIMUM_USAGE_WINDOW_DAYS, MAXIMUM_USAGE_WINDOW_DAYS)
                }
                if (request.has(KEY_INCLUDE_HIDDEN)) {
                    request.requireBooleanField(KEY_INCLUDE_HIDDEN)
                }
            }
            TYPE_APP_ACTION -> {
                val appAction = request.requireBoundedString(KEY_ACTION, MAXIMUM_APP_ACTION_CHARACTERS)
                if (appAction !in SUPPORTED_APP_ACTIONS) {
                    throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_INVALID_APP_ACTION)
                }
                request.requireBoundedString(KEY_COMPONENT, MAXIMUM_COMPONENT_CHARACTERS)
            }
            TYPE_HOME_GET -> Unit
            // PA3: compact args validate after the pipeline
            // PRECHECK authorization in handleVerifiedCommand.
            TYPE_SNAPSHOT, TYPE_ACCESSIBILITY_SNAPSHOT ->
                DikcizCompactSnapshot.validateArgs(request)
            TYPE_CHROME_GET -> Unit
            TYPE_CHROME_SET -> {
                validateChromeSet(request)
                validateDiscardQuarantined(request)
            }
            TYPE_FRECENCY_GET -> Unit
            TYPE_GESTURES_GET -> Unit
            TYPE_GESTURES_UPDATE -> {
                validatePatch(request) { patch ->
                    DikcizGesturesCodec.applyPatch(
                        DikcizGesturesConfiguration(), patch, KEY_PATCH,
                    )
                }
                validateExpectedRevision(request)
                validateDiscardQuarantined(request)
            }
            TYPE_SEARCH_PROVIDERS_GET -> Unit
            TYPE_SEARCH_PROVIDERS_UPDATE -> {
                validatePatch(request) { patch ->
                    DikcizSearchProvidersCodec.applyPatch(
                        DikcizSearchProvidersConfiguration(),
                        DikcizSearchProviderPrivateState(), patch, KEY_PATCH,
                    )
                }
                validateExpectedRevision(request)
                validateDiscardQuarantined(request)
            }
            TYPE_SEARCH_PROVIDERS_QUERY -> {
                request.requireBoundedString(KEY_QUERY, MAXIMUM_SEARCH_QUERY_CHARACTERS)
                if (request.has(KEY_LIMIT)) {
                    request.requireBoundedInt(KEY_LIMIT, 1, MAXIMUM_SEARCH_RESULTS)
                }
            }
            TYPE_SEARCH_PROVIDER_EXECUTE -> {
                request.requireBoundedString(KEY_PROVIDER_ID, MAXIMUM_ID_CHARACTERS)
                request.requireBoundedString(KEY_ACTION_ID, MAXIMUM_ACTION_ID_CHARACTERS)
                if (request.has(KEY_QUERY)) {
                    request.requireBoundedString(
                        KEY_QUERY, MAXIMUM_SEARCH_QUERY_CHARACTERS, allowBlank = true,
                    )
                }
            }
            TYPE_CATEGORIES_LIST -> {
                if (request.has(KEY_LIMIT)) {
                    request.requireBoundedInt(
                        KEY_LIMIT, 1, MAXIMUM_CATALOGUE_LIMIT,
                    )
                }
            }
            TYPE_CATEGORY_SUGGEST -> {
                if (request.has(KEY_LIMIT)) {
                    request.requireBoundedInt(
                        KEY_LIMIT, 1, MAXIMUM_CATALOGUE_LIMIT,
                    )
                }
            }
            TYPE_CATEGORY_MANAGE -> {
                validateCategoryManage(request)
                validateDiscardQuarantined(request)
            }
            TYPE_PROFILES_LIST -> Unit
            TYPE_PROFILE_SWITCH -> {
                request.requireBoundedString(KEY_PROFILE_ID, MAXIMUM_ID_CHARACTERS)
                validateDryRunAndRevision(request)
            }
            TYPE_PROFILES_UPDATE -> {
                validatePatch(request) { patch ->
                    // Shape only here; page references re-validate
                    // against the live configuration in the handler.
                    DikcizStrictJson.requireOnlyKeys(
                        patch,
                        setOf("upsert", "delete", "activeProfileId", "saveCurrentAs"),
                        KEY_PATCH,
                    )
                    DikcizStrictJson.objectList(
                        patch, "upsert", KEY_PATCH,
                        DikcizProfilesConfiguration.MAXIMUM_PROFILES,
                    ).forEachIndexed { index, profile ->
                        DikcizProfilesCodec.parseProfile(
                            profile, "$KEY_PATCH.upsert[$index]",
                        )
                    }
                }
                validateExpectedRevision(request)
                validateDiscardQuarantined(request)
            }
            TYPE_DND_GET -> Unit
            TYPE_DND_SET -> {
                val filter = request.requireBoundedString(KEY_FILTER, 32)
                if (DikcizDndFilter.fromPersistedValue(filter) == null) {
                    throw DikcizAutomationRequestException(
                        ERROR_VALIDATION_FAILED,
                        "field filter must be all, priority, none or alarms",
                    )
                }
            }
            TYPE_FRECENCY_UPDATE -> {
                validateFrecencyUpdate(request)
                validateDiscardQuarantined(request)
            }
            TYPE_FRECENCY_EXPLAIN -> validateFrecencyExplain(request)
            TYPE_USAGE_ANALYTICS -> validateUsageAnalytics(request)
            TYPE_LISTENER_KEEPALIVE_GET -> Unit
            TYPE_LISTENER_KEEPALIVE_SET -> request.requireBooleanField(KEY_ENABLED)
            TYPE_WIDGET_GET -> request.requireBoundedString(
                KEY_WIDGET_ADDRESS,
                MAXIMUM_SEMANTIC_ID_CHARACTERS,
            )
            TYPE_HTML_WIDGET_RENDERER_CRASH -> request.requireBoundedString(
                KEY_WIDGET_ADDRESS,
                MAXIMUM_SEMANTIC_ID_CHARACTERS,
            )
            TYPE_INTENT -> {
                if (request.has(KEY_INTENT_DATA)) {
                    val data = request.requireBoundedString(KEY_INTENT_DATA, MAXIMUM_INTENT_ACTION_CHARACTERS)
                    if (data.any { character -> character.isISOControl() } || android.net.Uri.parse(data).scheme.isNullOrBlank()) {
                        throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, "intent data must be an absolute URI without control characters")
                    }
                }
                request.requireBoundedString(KEY_ACTION, MAXIMUM_INTENT_ACTION_CHARACTERS)
                val intentType = request.requireBoundedString(KEY_INTENT_TYPE, MAXIMUM_INTENT_TYPE_CHARACTERS)
                if (intentType !in SUPPORTED_INTENT_TYPES) {
                    throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_INVALID_INTENT_TYPE)
                }
            }
        }
    }

    /**
     * Chrome settings are convenience configuration, but the boundary is
     * still strict: at least one field, known enum values only, bounded
     * dock count, and shortcuts parsed by the same codec that guards the
     * configuration file.
     */
    private fun validateChromeSet(request: JSONObject) {
        val fields = listOf(
            KEY_DOCK_MODE, KEY_DOCK_COUNT, KEY_DOCK_HEIGHT_DP,
            KEY_DOCK_SHOW_LABELS, KEY_DOCK_SHOW_REASONS,
            KEY_TOP_SEARCH_BAR, KEY_REMEMBER_LAST_PAGE,
            KEY_GROUP_AUTO_SORT, KEY_PAGE_INDICATOR_MODE,
            KEY_CHROME_SHORTCUTS,
        )
        if (fields.none { request.has(it) }) {
            throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                "chromeSet requires at least one of dockMode, dockCount, " +
                    "dockHeightDp, dockShowLabels, dockShowReasons, " +
                    "topSearchBar, rememberLastPage, groupAutoSort, " +
                    "pageIndicatorMode, chromeShortcuts",
            )
        }
        if (request.has(KEY_DOCK_MODE)) {
            val value = request.requireBoundedString(KEY_DOCK_MODE, MAXIMUM_CHROME_VALUE_CHARACTERS)
            if (DikcizDockMode.fromPersistedValue(value) == null) {
                throw DikcizAutomationRequestException(
                    ERROR_VALIDATION_FAILED,
                    "field dockMode must be static, recents, frecency or predictive",
                )
            }
        }
        if (request.has(KEY_DOCK_COUNT)) {
            request.requireBoundedInt(
                KEY_DOCK_COUNT,
                DikcizChromeConfiguration.MINIMUM_DOCK_COUNT,
                DikcizChromeConfiguration.MAXIMUM_DOCK_COUNT,
            )
        }
        if (request.has(KEY_DOCK_HEIGHT_DP)) {
            request.requireBoundedInt(
                KEY_DOCK_HEIGHT_DP,
                DikcizChromeConfiguration.MINIMUM_DOCK_HEIGHT_DP,
                DikcizChromeConfiguration.MAXIMUM_DOCK_HEIGHT_DP,
            )
        }
        if (request.has(KEY_DOCK_SHOW_LABELS) &&
            request.opt(KEY_DOCK_SHOW_LABELS) !is Boolean
        ) {
            throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                "field dockShowLabels must be a boolean",
            )
        }
        for (booleanKey in listOf(
            KEY_DOCK_SHOW_REASONS, KEY_TOP_SEARCH_BAR,
            KEY_REMEMBER_LAST_PAGE, KEY_GROUP_AUTO_SORT,
        )) {
            if (request.has(booleanKey) && request.opt(booleanKey) !is Boolean) {
                throw DikcizAutomationRequestException(
                    ERROR_VALIDATION_FAILED,
                    "field $booleanKey must be a boolean",
                )
            }
        }
        if (request.has(KEY_PAGE_INDICATOR_MODE)) {
            val value = request.requireBoundedString(
                KEY_PAGE_INDICATOR_MODE,
                MAXIMUM_CHROME_VALUE_CHARACTERS,
            )
            if (DikcizPageIndicatorMode.fromPersistedValue(value) == null) {
                throw DikcizAutomationRequestException(
                    ERROR_VALIDATION_FAILED,
                    "field pageIndicatorMode must be auto, compact, overlay, autoHide or hidden",
                )
            }
        }
        if (request.has(KEY_CHROME_SHORTCUTS)) {
            val shortcuts = request.requireArray(KEY_CHROME_SHORTCUTS)
            try {
                DikcizChromeCodec.parseShortcuts(shortcuts, KEY_CHROME_SHORTCUTS)
            } catch (exception: HomeConfigException) {
                throw DikcizAutomationRequestException(
                    ERROR_VALIDATION_FAILED,
                    exception.message ?: "chromeShortcuts is invalid",
                    cause = exception,
                )
            }
        }
    }

    private fun validateFrecencyUpdate(request: JSONObject) {
        val patch = request.requireObject(KEY_PATCH)
        // Shape/bounds are the codec's contract; validate against
        // defaults here so a malformed patch fails before dispatch.
        // The handler re-validates against the live configuration.
        try {
            DikcizFrecencyCodec.applyPatch(
                DikcizFrecencyConfiguration(), patch, KEY_PATCH,
            )
        } catch (exception: HomeConfigException) {
            throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                exception.message ?: "patch is invalid",
                cause = exception,
            )
        }
    }

    private fun validatePatch(request: JSONObject, validate: (JSONObject) -> Unit) {
        val patch = request.requireObject(KEY_PATCH)
        try {
            validate(patch)
        } catch (exception: HomeConfigException) {
            throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                exception.message ?: "patch is invalid",
                cause = exception,
            )
        }
    }

    private fun validateExpectedRevision(request: JSONObject) {
        if (request.has(KEY_EXPECTED_CONFIG_REVISION) &&
            !DikcizCanonicalJson.isRevision(
                request.optString(KEY_EXPECTED_CONFIG_REVISION),
            )
        ) {
            throw DikcizAutomationRequestException(
                ERROR_VALIDATION_FAILED,
                "expectedConfigRevision must be a sha256: revision",
            )
        }
    }

    private fun validateDryRunAndRevision(request: JSONObject) {
        if (request.has(KEY_DRY_RUN)) request.requireBooleanField(KEY_DRY_RUN)
        validateExpectedRevision(request)
    }

    private fun validateFrecencyExplain(request: JSONObject) {
        validateCataloguePaging(request, allowSort = false)
        if (request.has(KEY_INCLUDE_HIDDEN)) {
            request.requireBooleanField(KEY_INCLUDE_HIDDEN)
        }
    }

    private fun validateUsageAnalytics(request: JSONObject) {
        if (request.has(KEY_OFFSET)) request.requireBoundedInt(KEY_OFFSET, 0, MAXIMUM_CATALOGUE_OFFSET)
        if (request.has(KEY_LIMIT)) request.requireBoundedInt(KEY_LIMIT, 1, MAXIMUM_CATALOGUE_LIMIT)
        if (request.has(KEY_WINDOW_DAYS)) {
            request.requireBoundedInt(KEY_WINDOW_DAYS, MINIMUM_USAGE_WINDOW_DAYS, MAXIMUM_USAGE_WINDOW_DAYS)
        }
        if (request.has(KEY_COMPARE_WINDOW_DAYS)) {
            request.requireBoundedInt(
                KEY_COMPARE_WINDOW_DAYS, MINIMUM_USAGE_WINDOW_DAYS, MAXIMUM_USAGE_WINDOW_DAYS,
            )
        }
        if (request.has(KEY_UNUSED_SINCE_DAYS)) {
            request.requireBoundedInt(
                KEY_UNUSED_SINCE_DAYS, 1,
                DikcizUsageAnalytics.MAXIMUM_UNUSED_SINCE_DAYS,
            )
        }
        if (request.has(KEY_INCLUDE_HIDDEN)) {
            request.requireBooleanField(KEY_INCLUDE_HIDDEN)
        }
    }

    private fun errorResponse(requestID: String?, code: String, message: String, permissionRequest: JSONObject? = null): String {
        return JSONObject()
            .put(KEY_TYPE, TYPE_ERROR)
            .put(KEY_REQUEST_ID, requestID ?: JSONObject.NULL)
            .put(KEY_CODE, code)
            .put(DikcizPermissionRequests.KEY_RECOVERY, permissionRequest)
            .put(KEY_MESSAGE, message)
            .put(KEY_REVISION, revision.get())
            .toString()
    }

    // detekt: boundary-rethrow - any main-thread failure is captured and rethrown unchanged on the caller thread; Throwable is deliberate
    @Suppress("TooGenericExceptionCaught")
    private fun <T> callOnMain(action: () -> T): T {
        if (Looper.myLooper() == mainHandler.looper) {
            return action()
        }
        val completion = CountDownLatch(1)
        var result: T? = null
        var failure: Throwable? = null
        mainHandler.post {
            try {
                result = action()
            } catch (exception: Throwable) {
                failure = exception
            } finally {
                completion.countDown()
            }
        }
        if (!completion.await(UI_THREAD_TIMEOUT_MILLISECONDS, TimeUnit.MILLISECONDS)) {
            throw DikcizAutomationRequestException(ERROR_TIMEOUT, MESSAGE_UI_THREAD_TIMEOUT)
        }
        failure?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun isValidRequestID(value: String): Boolean {
        return try {
            UUID.fromString(value).toString() == value.lowercase()
        } catch (ignored: IllegalArgumentException) {
            false
        }
    }

    private fun requireExactKeys(value: JSONObject, expectedKeys: Set<String>) {
        val iterator = value.keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            if (key !in expectedKeys) {
                throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_UNEXPECTED_FIELD)
            }
        }
        if (expectedKeys.any { key -> !value.has(key) }) {
            throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_MISSING_FIELD)
        }
    }

    private fun requireAllowedKeys(
        value: JSONObject,
        allowedKeys: Set<String>,
        requiredKeys: Set<String>,
    ) {
        val iterator = value.keys()
        while (iterator.hasNext()) {
            if (iterator.next() !in allowedKeys) {
                throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_UNEXPECTED_FIELD)
            }
        }
        if (requiredKeys.any { key -> !value.has(key) }) {
            throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_MISSING_FIELD)
        }
    }

    private class ClientConnection(
        private val socket: Socket,
        private val remoteAccessAuth: DikcizRemoteAccessAuth,
    ) {
        val id = UUID.randomUUID().toString()
        var access: DikcizRemoteAccess? = null
            private set
        var hasCompletedHello = false
        var authorization: String? = null
            private set
        private val input = BufferedInputStream(socket.getInputStream())
        private val output = BufferedOutputStream(socket.getOutputStream())
        private val isClosed = AtomicBoolean()
        private val outgoingFrames = ArrayBlockingQueue<OutgoingFrame>(MAXIMUM_OUTGOING_FRAME_COUNT)

        fun isOpen(): Boolean = !isClosed.get() && !socket.isClosed

        fun performHandshake() {
            socket.soTimeout = HANDSHAKE_TIMEOUT_MILLISECONDS
            val request = readHttpRequest()
            val parsedHeaders = parseHeaders(request)
            val headers = parsedHeaders.values
            validateHandshake(request, headers)
            val origin = headers[HEADER_ORIGIN]
            if (origin != null && !LOCAL_ORIGIN_PATTERN.matches(origin)) {
                writeForbiddenResponse()
                throw DikcizAutomationRequestException(ERROR_ORIGIN_FORBIDDEN, MESSAGE_ORIGIN_FORBIDDEN)
            }
            val resolvedAccess = if (parsedHeaders.hasDuplicateAuthorization) {
                null
            } else {
                remoteAccessAuth.resolve(headers[HEADER_AUTHORIZATION])
            }
            if (resolvedAccess == null) {
                DikcizAudit.noteUnauthenticated("websocket")
                writeUnauthorizedResponse()
                throw DikcizAutomationRequestException(ERROR_REMOTE_AUTH_REQUIRED, MESSAGE_REMOTE_AUTH_REQUIRED)
            }
            authorization = headers[HEADER_AUTHORIZATION]
            access = resolvedAccess
            val key = headers[HEADER_WEBSOCKET_KEY]
                ?: throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_MISSING_FIELD)
            val accept = createAcceptKey(key)
            val response = buildString {
                append(HTTP_SWITCHING_PROTOCOLS)
                append(HTTP_LINE_SEPARATOR)
                append(HEADER_CONNECTION_RESPONSE)
                append(HTTP_LINE_SEPARATOR)
                append(HEADER_UPGRADE_RESPONSE)
                append(HTTP_LINE_SEPARATOR)
                append(HEADER_WEBSOCKET_ACCEPT)
                append(COLON_SPACE)
                append(accept)
                append(HTTP_LINE_SEPARATOR)
                append(HTTP_LINE_SEPARATOR)
            }
            output.write(response.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
            socket.soTimeout = 0
        }

        // detekt: cleanup - any write failure (broken pipe) ends this client's writer only; other clients are unaffected
        @Suppress("TooGenericExceptionCaught")
        fun startWriter(workerPool: ExecutorService): Boolean {
            // The bounded pool can reject (OD-10 B2); report it so
            // the handler ends this client instead of leaving a
            // reader with no writer.
            return try {
                workerPool.execute writer@{
                    while (isOpen()) {
                        val frame = try {
                            outgoingFrames.poll(OUTGOING_FRAME_WAIT_SECONDS, TimeUnit.SECONDS)
                        } catch (ignored: InterruptedException) {
                            Thread.currentThread().interrupt()
                            return@writer
                        } ?: continue
                        try {
                            writeFrame(frame.opcode, frame.payload)
                            frame.afterWrite?.invoke()
                        } catch (ignored: Exception) {
                            // Broken pipe: this client only, writer ends.
                            runCatching { close() }
                            return@writer
                        }
                    }
                }
                true
            } catch (ignored: RejectedExecutionException) {
                false
            }
        }

        fun sendText(value: String, afterWrite: (() -> Unit)? = null): Boolean {
            return enqueue(OutgoingFrame(OPCODE_TEXT, value.toByteArray(StandardCharsets.UTF_8), afterWrite))
        }

        fun sendControl(opcode: Int, payload: ByteArray): Boolean {
            if (payload.size > MAXIMUM_CONTROL_PAYLOAD_BYTES) {
                return false
            }
            return enqueue(OutgoingFrame(opcode, payload))
        }

        fun readFrame(): IncomingFrame? {
            val firstByte = input.read()
            if (firstByte < 0) {
                return null
            }
            val secondByte = input.read()
            if (secondByte < 0) {
                throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_INVALID_FRAME)
            }
            val isFinal = firstByte and FRAME_FINAL_BIT != 0
            val opcode = firstByte and FRAME_OPCODE_MASK
            val isMasked = secondByte and FRAME_MASK_BIT != 0
            if (!isFinal || !isMasked || opcode !in SUPPORTED_INCOMING_OPCODES) {
                throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_INVALID_FRAME)
            }
            val payloadLength = readPayloadLength(secondByte and FRAME_LENGTH_MASK)
            val maskingKey = readExact(MASKING_KEY_BYTES)
            val payload = readExact(payloadLength)
            payload.indices.forEach { index ->
                payload[index] = (payload[index].toInt() xor maskingKey[index % MASKING_KEY_BYTES].toInt()).toByte()
            }
            return when (opcode) {
                OPCODE_CLOSE -> IncomingFrame.Close
                OPCODE_PING -> IncomingFrame.Ping(payload)
                OPCODE_TEXT -> IncomingFrame.Text(String(payload, StandardCharsets.UTF_8))
                else -> throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_INVALID_FRAME)
            }
        }

        fun close() {
            if (!isClosed.compareAndSet(false, true)) {
                return
            }
            DikcizWorkerGuard.closeQuietly(socket)
            outgoingFrames.clear()
            authorization = null
        }

        private fun enqueue(frame: OutgoingFrame): Boolean {
            if (!isOpen()) {
                return false
            }
            if (frame.payload.size > MAXIMUM_OUTGOING_PAYLOAD_BYTES || !outgoingFrames.offer(frame)) {
                close()
                return false
            }
            return true
        }

        private fun readHttpRequest(): String {
            val bytes = ByteArrayOutputStream()
            var matchingLineEndingBytes = 0
            repeat(MAXIMUM_HANDSHAKE_BYTES) {
                val value = input.read()
                if (value < 0) {
                    throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_INVALID_HANDSHAKE)
                }
                bytes.write(value)
                matchingLineEndingBytes = when {
                    matchingLineEndingBytes == 0 && value == CARRIAGE_RETURN -> 1
                    matchingLineEndingBytes == 1 && value == LINE_FEED -> 2
                    matchingLineEndingBytes == 2 && value == CARRIAGE_RETURN -> 3
                    matchingLineEndingBytes == 3 && value == LINE_FEED -> 4
                    value == CARRIAGE_RETURN -> 1
                    else -> 0
                }
                if (matchingLineEndingBytes == HTTP_HEADER_ENDING_BYTES) {
                    return String(bytes.toByteArray(), StandardCharsets.US_ASCII)
                }
            }
            throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_INVALID_HANDSHAKE)
        }

        private fun parseHeaders(request: String): ParsedHeaders {
            val lines = request.removeSuffix(HTTP_HEADER_ENDING).split(HTTP_LINE_SEPARATOR)
            if (lines.firstOrNull() != HTTP_REQUEST_LINE) {
                throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_INVALID_HANDSHAKE)
            }
            val headers = mutableMapOf<String, String>()
            var hasDuplicateAuthorization = false
            lines.drop(FIRST_HEADER_LINE_INDEX).forEach { line ->
                val separator = line.indexOf(COLON)
                if (separator <= 0) {
                    throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_INVALID_HANDSHAKE)
                }
                val name = line.substring(0, separator).lowercase()
                val value = line.substring(separator + 1).trim()
                if (headers.put(name, value) != null) {
                    if (name == HEADER_AUTHORIZATION) {
                        hasDuplicateAuthorization = true
                    } else {
                        throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_INVALID_HANDSHAKE)
                    }
                }
            }
            return ParsedHeaders(headers, hasDuplicateAuthorization)
        }

        private fun writeUnauthorizedResponse() {
            val response = buildString {
                append(HTTP_UNAUTHORIZED)
                append(HTTP_LINE_SEPARATOR)
                append(HEADER_WWW_AUTHENTICATE_RESPONSE)
                append(HTTP_LINE_SEPARATOR)
                append(HEADER_CONNECTION_CLOSE_RESPONSE)
                append(HTTP_LINE_SEPARATOR)
                append(HTTP_LINE_SEPARATOR)
            }
            output.write(response.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
        }

        private fun writeForbiddenResponse() {
            val response = buildString {
                append(HTTP_FORBIDDEN)
                append(HTTP_LINE_SEPARATOR)
                append(HEADER_CONNECTION_CLOSE_RESPONSE)
                append(HTTP_LINE_SEPARATOR)
                append(HTTP_LINE_SEPARATOR)
            }
            output.write(response.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
        }

        private fun validateHandshake(request: String, headers: Map<String, String>) {
            if (!request.startsWith("$HTTP_REQUEST_LINE$HTTP_LINE_SEPARATOR")) {
                throw DikcizAutomationRequestException(
                    ERROR_VALIDATION_FAILED,
                    MESSAGE_INVALID_HANDSHAKE_REQUEST_LINE,
                )
            }
            val key = headers[HEADER_WEBSOCKET_KEY]
            val version = headers[HEADER_WEBSOCKET_VERSION]
            val connection = headers[HEADER_CONNECTION]
            val upgrade = headers[HEADER_UPGRADE]
            if (key == null || !isValidWebSocketKey(key)) {
                throw DikcizAutomationRequestException(
                    ERROR_VALIDATION_FAILED,
                    MESSAGE_INVALID_HANDSHAKE_KEY,
                )
            }
            if (version != WEBSOCKET_VERSION) {
                throw DikcizAutomationRequestException(
                    ERROR_VALIDATION_FAILED,
                    MESSAGE_INVALID_HANDSHAKE_VERSION,
                )
            }
            if (!connection.orEmpty().contains(CONNECTION_UPGRADE_VALUE, ignoreCase = true)) {
                throw DikcizAutomationRequestException(
                    ERROR_VALIDATION_FAILED,
                    MESSAGE_INVALID_HANDSHAKE_CONNECTION,
                )
            }
            if (!upgrade.equals(WEBSOCKET_UPGRADE_VALUE, ignoreCase = true)) {
                throw DikcizAutomationRequestException(
                    ERROR_VALIDATION_FAILED,
                    MESSAGE_INVALID_HANDSHAKE_UPGRADE,
                )
            }
        }

        private fun isValidWebSocketKey(value: String): Boolean {
            return try {
                Base64.getDecoder().decode(value).size == WEBSOCKET_KEY_BYTES
            } catch (ignored: IllegalArgumentException) {
                false
            }
        }

        private fun createAcceptKey(value: String): String {
            val digest = MessageDigest.getInstance(SHA_1_ALGORITHM)
                .digest("$value$WEBSOCKET_GUID".toByteArray(StandardCharsets.US_ASCII))
            return Base64.getEncoder().encodeToString(digest)
        }

        private fun readPayloadLength(initialLength: Int): Int {
            return when (initialLength) {
                in 0..MAXIMUM_SHORT_PAYLOAD_LENGTH -> initialLength
                EXTENDED_SHORT_PAYLOAD_MARKER -> {
                    val bytes = readExact(EXTENDED_SHORT_PAYLOAD_BYTES)
                    ((bytes[0].toInt() and BYTE_MASK) shl BYTE_BITS) or (bytes[1].toInt() and BYTE_MASK)
                }
                EXTENDED_LONG_PAYLOAD_MARKER -> {
                    val bytes = readExact(EXTENDED_LONG_PAYLOAD_BYTES)
                    var length = 0L
                    bytes.forEach { byte ->
                        length = (length shl BYTE_BITS) or (byte.toLong() and BYTE_MASK.toLong())
                    }
                    if (length > MAXIMUM_INCOMING_PAYLOAD_BYTES) {
                        throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_FRAME_TOO_LARGE)
                    }
                    length.toInt()
                }
                else -> throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_INVALID_FRAME)
            }.also { length ->
                if (length > MAXIMUM_INCOMING_PAYLOAD_BYTES) {
                    throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_FRAME_TOO_LARGE)
                }
            }
        }

        private fun readExact(length: Int): ByteArray {
            val bytes = ByteArray(length)
            var offset = 0
            while (offset < length) {
                val read = input.read(bytes, offset, length - offset)
                if (read < 0) {
                    throw DikcizAutomationRequestException(ERROR_VALIDATION_FAILED, MESSAGE_INVALID_FRAME)
                }
                offset += read
            }
            return bytes
        }

        private fun writeFrame(opcode: Int, payload: ByteArray) {
            output.write(FRAME_FINAL_BIT or opcode)
            when {
                payload.size <= MAXIMUM_SHORT_PAYLOAD_LENGTH -> output.write(payload.size)
                payload.size <= MAXIMUM_EXTENDED_SHORT_PAYLOAD_LENGTH -> {
                    output.write(EXTENDED_SHORT_PAYLOAD_MARKER)
                    output.write(payload.size shr BYTE_BITS)
                    output.write(payload.size and BYTE_MASK)
                }
                else -> {
                    output.write(EXTENDED_LONG_PAYLOAD_MARKER)
                    for (shift in LONG_PAYLOAD_SHIFTS) {
                        output.write(payload.size.toLong().shr(shift).toInt() and BYTE_MASK)
                    }
                }
            }
            output.write(payload)
            output.flush()
        }

        private data class OutgoingFrame(
            val opcode: Int,
            val payload: ByteArray,
            val afterWrite: (() -> Unit)? = null,
        )

        private data class ParsedHeaders(
            val values: Map<String, String>,
            val hasDuplicateAuthorization: Boolean,
        )

        sealed interface IncomingFrame {
            data object Close : IncomingFrame

            data class Ping(
                val payload: ByteArray,
            ) : IncomingFrame

            data class Text(
                val value: String,
            ) : IncomingFrame
        }

        companion object {
            const val BYTE_BITS = 8
            const val BYTE_MASK = 0xFF
            const val CARRIAGE_RETURN = 13
            const val COLON = ':'
            const val COLON_SPACE = ": "
            const val CONNECTION_UPGRADE_VALUE = "upgrade"
            const val ERROR_VALIDATION_FAILED = "validation_failed"
            const val EXTENDED_LONG_PAYLOAD_BYTES = 8
            const val EXTENDED_LONG_PAYLOAD_MARKER = 127
            const val EXTENDED_SHORT_PAYLOAD_BYTES = 2
            const val EXTENDED_SHORT_PAYLOAD_MARKER = 126
            const val FIRST_HEADER_LINE_INDEX = 1
            const val FRAME_FINAL_BIT = 0x80
            const val FRAME_LENGTH_MASK = 0x7F
            const val FRAME_MASK_BIT = 0x80
            const val FRAME_OPCODE_MASK = 0x0F
            const val HANDSHAKE_TIMEOUT_MILLISECONDS = 10_000
            const val HEADER_CONNECTION = "connection"
            const val HEADER_CONNECTION_CLOSE_RESPONSE = "Connection: close"
            const val HEADER_CONNECTION_RESPONSE = "Connection: Upgrade"
            const val HEADER_AUTHORIZATION = "authorization"
            const val HEADER_ORIGIN = "origin"
            const val HEADER_UPGRADE = "upgrade"
            const val HEADER_UPGRADE_RESPONSE = "Upgrade: websocket"
            const val HEADER_WEBSOCKET_ACCEPT = "Sec-WebSocket-Accept"
            const val HEADER_WEBSOCKET_KEY = "sec-websocket-key"
            const val HEADER_WEBSOCKET_VERSION = "sec-websocket-version"
            const val HEADER_WWW_AUTHENTICATE_RESPONSE = "WWW-Authenticate: Bearer realm=\"Frecency\""
            const val HTTP_HEADER_ENDING = "\r\n\r\n"
            const val HTTP_HEADER_ENDING_BYTES = 4
            const val HTTP_LINE_SEPARATOR = "\r\n"
            const val HTTP_REQUEST_LINE = "GET ${DikcizAutomationControlPlane.CONTROL_PATH} HTTP/1.1"
            const val HTTP_SWITCHING_PROTOCOLS = "HTTP/1.1 101 Switching Protocols"
            const val HTTP_FORBIDDEN = "HTTP/1.1 403 Forbidden"
            const val HTTP_UNAUTHORIZED = "HTTP/1.1 401 Unauthorized"
            const val LINE_FEED = 10
            const val LONG_PAYLOAD_SHIFT_BASE = 56
            const val MASKING_KEY_BYTES = 4
            const val MAXIMUM_CONTROL_PAYLOAD_BYTES = 125
            const val MAXIMUM_EXTENDED_SHORT_PAYLOAD_LENGTH = 65_535
            const val MAXIMUM_HANDSHAKE_BYTES = 8_192
            const val MAXIMUM_INCOMING_PAYLOAD_BYTES = HomeConfigStore.MAXIMUM_CONFIGURATION_DOCUMENT_BYTES
            const val MAXIMUM_OUTGOING_FRAME_COUNT = 64
            const val MAXIMUM_OUTGOING_PAYLOAD_BYTES = HomeConfigStore.MAXIMUM_CONFIGURATION_DOCUMENT_BYTES
            const val MAXIMUM_SHORT_PAYLOAD_LENGTH = 125
            const val MESSAGE_FRAME_TOO_LARGE = "frame exceeds its size limit"
            const val MESSAGE_INVALID_FRAME = "invalid WebSocket frame"
            const val MESSAGE_INVALID_HANDSHAKE = "invalid WebSocket handshake"
            const val MESSAGE_INVALID_HANDSHAKE_CONNECTION = "WebSocket Connection header is invalid"
            const val MESSAGE_INVALID_HANDSHAKE_KEY = "WebSocket key is invalid"
            const val MESSAGE_INVALID_HANDSHAKE_REQUEST_LINE = "WebSocket request line is invalid"
            const val MESSAGE_INVALID_HANDSHAKE_UPGRADE = "WebSocket Upgrade header is invalid"
            const val MESSAGE_INVALID_HANDSHAKE_VERSION = "WebSocket version is invalid"
            const val OPCODE_CLOSE = 0x8
            const val OPCODE_PING = 0x9
            const val OPCODE_PONG = 0xA
            const val OPCODE_TEXT = 0x1
            const val OUTGOING_FRAME_WAIT_SECONDS = 1L
            const val SHA_1_ALGORITHM = "SHA-1"
            const val WEBSOCKET_UPGRADE_VALUE = "websocket"
            const val WEBSOCKET_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
            const val WEBSOCKET_KEY_BYTES = 16
            const val WEBSOCKET_VERSION = "13"
            val LONG_PAYLOAD_SHIFTS = IntArray(EXTENDED_LONG_PAYLOAD_BYTES) { index ->
                LONG_PAYLOAD_SHIFT_BASE - index * BYTE_BITS
            }
            val SUPPORTED_INCOMING_OPCODES = setOf(OPCODE_CLOSE, OPCODE_PING, OPCODE_TEXT)
        }
    }

    companion object {
        const val CONTROL_PATH = "/v1/automation"
        const val CONTROL_PORT = DikcizControlPorts.DEFAULT_WEBSOCKET_PORT
        const val ERROR_GRID_BOUNDS = "grid_bounds"
        const val ERROR_GRID_COLLISION = "grid_collision"
        const val ERROR_HELLO_REQUIRED = "hello_required"
        const val ERROR_PAGE_FULL = "page_full"
        const val ERROR_INTERNAL = "internal_error"
        const val ERROR_ORIGIN_FORBIDDEN = "origin_forbidden"
        const val ERROR_PROTOCOL_MISMATCH = "protocol_mismatch"
        const val ERROR_REMOTE_AUTH_REQUIRED = "remote_auth_required"
        const val ERROR_ROOT_UNAVAILABLE = "root_unavailable"
        const val ERROR_TIMEOUT = "timeout"
        const val ERROR_UNKNOWN_COMMAND = "unknown_command"
        const val ERROR_VALIDATION_FAILED = "validation_failed"
        const val EVENT_ACCEPT_FAILED = "automation_accept_failed"
        const val EVENT_AUTOMATION_EVENT = "automation_event"
        const val EVENT_CLIENT_BACKPRESSURE = "automation_client_backpressure"
        const val EVENT_CLIENT_CONNECTED = "automation_client_connected"
        const val EVENT_CLIENT_DISCONNECTED = "automation_client_disconnected"
        const val EVENT_WORKER_FAILED = "automation_worker_failed"
        const val EVENT_CLIENT_REJECTED = "automation_client_rejected"
        const val EVENT_COMMAND_COMPLETED = "automation_command_completed"
        const val EVENT_COMMAND_FAILED = "automation_command_failed"
        const val EVENT_COMMAND_RECEIVED = "automation_command_received"
        const val EVENT_COMMAND_REJECTED = "automation_command_rejected"
        const val EVENT_CONTROL_PLANE_STARTED = "automation_control_plane_started"
        const val EVENT_CONTROL_PLANE_START_FAILED = "automation_control_plane_start_failed"
        const val EVENT_CONTROL_PLANE_STOPPED = "automation_control_plane_stopped"
        const val EVENT_HELLO_COMPLETED = "automation_hello_completed"
        const val EVENT_HTML_WIDGET_EVENT = "html_widget_event"
        const val EVENT_FIELD_COMMAND_TYPE = "commandType"
        const val EVENT_FIELD_EVENT = "event"
        const val EVENT_FIELD_OUTCOME = "outcome"
        const val EVENT_FIELD_REASON = "reason"
        const val EVENT_FIELD_SCREEN = "screen"
        const val EVENT_FIELD_SELECTED_PAGE_ID = "selectedPageId"
        const val EVENT_UI_RENDERED = "automation_ui_rendered"
        const val FIELD_BIND_ADDRESS = "bind_address"
        const val FIELD_CLIENT_ID = "client_id"
        const val FIELD_ERROR_CLASS = "error_class"
        const val FIELD_ERROR_MESSAGE = "error_message"
        const val FIELD_PORT = "port"
        const val FIELD_REASON = "reason"
        const val FIELD_REQUEST_TYPE = "request_type"
        const val KEY_ACTION = "action"
        const val KEY_ACTIONS = "actions"
        const val KEY_CODE = "code"
        const val KEY_COMMAND = "command"
        const val KEY_CONFIG = "config"
        const val KEY_EXPECTED_REVISION = "expectedCurrentRevision"
        const val KEY_ALLOW_WITHOUT_UNDO = "allowWithoutUndo"
        const val KEY_DISCARD_QUARANTINED = "discardQuarantined"
        const val KEY_DELTA_Y = "deltaY"
        const val KEY_EVENT = "event"
        const val KEY_FIELDS = "fields"
        const val KEY_INTENT_TYPE = "intentType"
        const val KEY_MESSAGE = "message"
        const val KEY_NODE_ID = "nodeId"
        const val KEY_COMPONENT = "component"
        const val KEY_COMPONENTS = "components"
        const val KEY_AUTO_SORT = "autoSort"
        const val KEY_PAGE_ID = "pageId"
        const val KEY_QUERY = "query"
        const val KEY_PROTOCOL_VERSION = "protocolVersion"
        const val KEY_REQUEST_ID = "requestId"
        const val KEY_RESULT = "result"
        const val KEY_REVISION = "revision"
        const val KEY_ROOT = "root"
        const val KEY_BACKEND = "backend"
        const val BACKEND_APP = "app"
        const val BACKEND_ROOT = "root"
        const val BACKEND_SHIZUKU = "shizuku"
        val SHELL_BACKENDS = setOf(BACKEND_APP, BACKEND_ROOT, BACKEND_SHIZUKU)
        const val KEY_SEMANTIC_ID = "semanticId"
        const val KEY_SOURCE_WIDGET_ADDRESS = "sourceWidgetAddress"
        const val KEY_SNAPSHOT_ID = "snapshotId"
        const val KEY_SNAPSHOT = "snapshot"
        const val KEY_COMPACT = "compact"
        const val KEY_SINCE_FINGERPRINT = "sinceFingerprint"
        const val KEY_TEXT = "text"
        const val KEY_TIMEOUT_MILLISECONDS = "timeoutMilliseconds"
        const val KEY_TYPE = "type"
        const val KEY_CELL = "cell"
        const val KEY_COLUMN = "column"
        const val KEY_COLUMN_SPAN = "columnSpan"
        const val KEY_COLUMNS = "columns"
        const val KEY_GAP_DP = "gapDp"
        const val KEY_GRID = "grid"
        const val KEY_OUTER_PADDING_DP = "outerPaddingDp"
        const val KEY_ROWS = "rows"
        const val KEY_ROW = "row"
        const val KEY_ROW_SPAN = "rowSpan"
        const val KEY_WIDGET_ADDRESS = "widgetAddress"
        const val KEY_WIDGET_TYPE = "widgetType"
        const val KEY_TITLE = "title"
        const val KEY_CONFIRM = "confirm"
        const val KEY_LOCKED = "locked"
        const val KEY_ENABLED = "enabled"
        const val KEY_AXIS = "axis"
        const val KEY_SIDE = "side"
        const val KEY_DIRECTION = "direction"
        const val KEY_PACKAGE_ID = "packageId"
        const val KEY_THEME_ID = "themeId"
        const val KEY_DOCK_MODE = DikcizChromeCodec.DOCK_MODE_KEY
        const val KEY_DOCK_COUNT = DikcizChromeCodec.DOCK_COUNT_KEY
        const val KEY_DOCK_HEIGHT_DP = DikcizChromeCodec.DOCK_HEIGHT_DP_KEY
        const val KEY_DOCK_SHOW_LABELS = DikcizChromeCodec.DOCK_SHOW_LABELS_KEY
        const val KEY_DOCK_SHOW_REASONS =
            DikcizChromeCodec.DOCK_SHOW_REASONS_KEY
        const val KEY_TOP_SEARCH_BAR =
            DikcizChromeCodec.TOP_SEARCH_BAR_KEY
        const val KEY_REMEMBER_LAST_PAGE = DikcizChromeCodec.REMEMBER_LAST_PAGE_KEY
        const val KEY_GROUP_AUTO_SORT = DikcizChromeCodec.GROUP_AUTO_SORT_KEY
        const val KEY_PAGE_INDICATOR_MODE = DikcizChromeCodec.PAGE_INDICATOR_MODE_KEY
        const val KEY_CHROME_SHORTCUTS = DikcizChromeCodec.CHROME_SHORTCUTS_KEY
        const val KEY_PROVIDER = "provider"
        const val KEY_STYLE = "style"
        const val KEY_DISPLAY_STYLE = "displayStyle"
        const val KEY_SHOW_TITLE = "showTitle"
        const val KEY_SHOW_WHY_LABELS = "showWhyLabels"
        const val KEY_MAX_COUNT = "maxCount"
        const val KEY_RANKING =
            DikcizSuggestionsWidgetCodec.RANKING_KEY
        const val KEY_LAYOUT_MODE =
            DikcizSuggestionsWidgetCodec.LAYOUT_MODE_KEY
        const val KEY_SIZE = DikcizWidgetOptionsCodec.SIZE_KEY
        const val KEY_OPTIONS = DikcizWidgetOptionsCodec.OPTIONS_KEY
        const val KEY_OFFSET = "offset"
        const val KEY_LIMIT = "limit"
        const val KEY_SORT = "sort"
        const val KEY_WINDOW_DAYS = "windowDays"
        const val KEY_INCLUDE_HIDDEN = "includeHidden"
        const val KEY_PATCH = "patch"
        const val KEY_PROFILE_ID = "profileId"
        const val KEY_CATEGORY_ID = "categoryId"
        const val KEY_TOP_COUNT = "topCount"
        const val KEY_SHOW_SEARCH = "showSearch"
        const val KEY_PROVIDER_ID = "providerId"
        const val KEY_ACTION_ID = "actionId"
        const val KEY_FILTER = "filter"
        const val KEY_DRY_RUN = "dryRun"
        const val KEY_EXPECTED_CONFIG_REVISION = "expectedConfigRevision"
        const val MAXIMUM_ID_CHARACTERS = 80
        const val MAXIMUM_ACTION_ID_CHARACTERS = 512
        const val MAXIMUM_SEARCH_QUERY_CHARACTERS = 128
        const val MAXIMUM_SEARCH_RESULTS = 100
        const val KEY_COMPARE_WINDOW_DAYS = "compareWindowDays"
        const val KEY_UNUSED_SINCE_DAYS = "unusedSinceDays"
        const val KEY_SAFE_MODE = "safeMode"
        const val ACTION_CREATE = "create"
        const val ACTION_DELETE = "delete"
        const val ACTION_RENAME = "rename"
        const val ACTION_MOVE = "move"
        const val ACTION_LOCK = "lock"
        const val ACTION_SET_HOME = "setHome"
        const val ACTION_PATCH = "patch"
        const val ACTION_SAVE_TO_LIBRARY = "saveToLibrary"
        const val ACTION_ADD = "add"
        const val ACTION_RECONFIGURE = "reconfigure"
        const val ACTION_ASSIGN = "assign"
        const val ACTION_UNASSIGN = "unassign"
        const val WIDGET_TYPE_HTML = "html"
        const val WIDGET_TYPE_SUGGESTIONS = "suggestions"
        const val WIDGET_TYPE_CATEGORIES = "categories"
        const val MAXIMUM_ACTION_CHARACTERS = 32
        const val MAXIMUM_PACKAGE_ID_CHARACTERS = 80
        const val MAXIMUM_CATALOGUE_OFFSET = 100_000
        const val MAXIMUM_CATALOGUE_LIMIT = 512
        const val MINIMUM_USAGE_WINDOW_DAYS = 1
        const val MAXIMUM_USAGE_WINDOW_DAYS = 90
        val SUPPORTED_ADD_WIDGET_TYPES = setOf(
            WIDGET_TYPE_HTML, WIDGET_TYPE_APP_GROUP,
            WIDGET_TYPE_SUGGESTIONS, WIDGET_TYPE_CATEGORIES,
        )
        val PAGE_AXES = setOf("horizontal", "vertical")
        val PAGE_SIDES = setOf("before", "after")
        val PAGE_DIRECTIONS = setOf("left", "right", "up", "down")
        val APP_DISPLAY_STYLES = setOf("iconLabel", "button", "buttonIconLabel")
        val APP_CATALOGUE_SORTS = setOf("label", "foreground", "frecency")
        const val WIDGET_TYPE_APP_GROUP = "appGroup"
        const val KEY_NODES = "nodes"
        const val KEY_FOUND = "found"
        const val KEY_NODE = "node"
        const val MAXIMUM_CLIENT_COUNT = 4
        const val MAXIMUM_ACCESSIBILITY_ACTION_CHARACTERS = 32
        const val MAXIMUM_ACCESSIBILITY_NODE_ID_CHARACTERS = 128
        const val MAXIMUM_ACCESSIBILITY_SNAPSHOT_ID_CHARACTERS = 36
        const val MAXIMUM_INTENT_ACTION_CHARACTERS = 2_048
        const val MAXIMUM_INTENT_TYPE_CHARACTERS = 32
        const val MAXIMUM_APP_ACTION_CHARACTERS = 32
        const val MAXIMUM_APP_QUERY_CHARACTERS = 256
        const val MAXIMUM_COMPONENT_CHARACTERS = 512
        const val MAXIMUM_SEMANTIC_ID_CHARACTERS = 256
        const val MAXIMUM_SHELL_COMMAND_CHARACTERS = 8_192
        const val MAXIMUM_TEXT_CHARACTERS = 8_192
        const val MAXIMUM_SCROLL_DELTA = 10_000
        const val MAXIMUM_WAIT_TIMEOUT_MILLISECONDS = 5_000
        const val MESSAGE_HELLO_REQUIRED = "send hello before any command"
        const val MESSAGE_INTERNAL_ERROR = "command could not complete"
        const val MESSAGE_INVALID_JSON = "message must be a JSON object"
        const val MESSAGE_INVALID_APP_ACTION = "field action must name a supported app action"
        const val MESSAGE_INVALID_INTENT_TYPE = "intentType is not supported"
        const val MESSAGE_INVALID_REQUEST_ID = "requestId must be a UUID"
        const val MESSAGE_INVALID_ROOT_REQUEST = "root must be a boolean"
        const val MESSAGE_INVALID_SHELL_BACKEND =
            "backend must be app, root or shizuku, and must not contradict root"
        const val MESSAGE_MISSING_FIELD = "required field is missing"
        const val MESSAGE_PROTOCOL_MISMATCH = "unsupported protocol version"
        const val MESSAGE_ORIGIN_FORBIDDEN = "browser origins other than device loopback are not allowed"
        const val MESSAGE_REMOTE_AUTH_REQUIRED = "a valid remote bearer credential is required"
        const val MESSAGE_UI_THREAD_TIMEOUT = "launcher UI did not respond in time"
        const val MESSAGE_UNEXPECTED_FIELD = "request contains an unsupported field"
        const val MESSAGE_UNKNOWN_COMMAND = "unknown command"
        const val MESSAGE_WAIT_INTERRUPTED = "wait was interrupted"
        const val MINIMUM_SCROLL_DELTA = -10_000
        const val MINIMUM_WAIT_TIMEOUT_MILLISECONDS = 1
        const val PROTOCOL_VERSION = 1
        const val REASON_CLIENT_LIMIT = "client_limit"
        const val REASON_SERVER_BUSY = "server_busy"
        const val THREAD_NAME_PREFIX = "dikciz-automation-"
        const val TYPE_DIAGNOSTICS = "diagnostics"
        const val TYPE_CONFIG_GET = "configGet"
        const val TYPE_CONFIG_REPLACE = "configReplace"
        const val TYPE_CONFIG_SEED = "configSeed"
        const val TYPE_AUTOMATION_SERVICE_SYNC = "automationServiceSync"
        const val TYPE_AUTOMATION_DISPATCH = "automationDispatch"
        const val TYPE_AUTOMATION_STATUS = "automationStatus"
        const val TYPE_ACCESSIBILITY_ACTION = "accessibilityAction"
        const val TYPE_ADD_WIDGET = "addWidget"
        const val TYPE_GRID_SET = "gridSet"
        const val TYPE_CHROME_GET = "chromeGet"
        const val TYPE_CHROME_SET = "chromeSet"
        const val TYPE_GESTURES_GET = "gesturesGet"
        const val TYPE_GESTURES_UPDATE = "gesturesUpdate"
        const val TYPE_SEARCH_PROVIDERS_GET = "searchProvidersGet"
        const val TYPE_SEARCH_PROVIDERS_UPDATE = "searchProvidersUpdate"
        const val TYPE_SEARCH_PROVIDERS_QUERY = "searchProvidersQuery"
        const val TYPE_SEARCH_PROVIDER_EXECUTE = "searchProviderExecute"
        const val TYPE_CATEGORIES_LIST = "categoriesList"
        const val TYPE_CATEGORY_SUGGEST = "categorySuggest"
        const val TYPE_CATEGORY_MANAGE = "categoryManage"
        const val TYPE_PROFILES_LIST = "profilesList"
        const val TYPE_PROFILE_SWITCH = "profileSwitch"
        const val TYPE_PROFILES_UPDATE = "profilesUpdate"
        const val TYPE_DND_GET = "dndGet"
        const val TYPE_DND_SET = "dndSet"
        const val TYPE_FRECENCY_GET = "frecencyGet"
        const val TYPE_FRECENCY_UPDATE = "frecencyUpdate"
        const val TYPE_FRECENCY_EXPLAIN = "frecencyExplain"
        const val TYPE_USAGE_ANALYTICS = "usageAnalytics"
        const val TYPE_LISTENER_KEEPALIVE_GET = "listenerKeepaliveGet"
        const val TYPE_LISTENER_KEEPALIVE_SET = "listenerKeepaliveSet"
        const val MAXIMUM_CHROME_VALUE_CHARACTERS = 32
        const val MAXIMUM_ACCEPT_FAILURES = 8
        const val ACCEPT_BACKOFF_BASE_MILLISECONDS = 125L
        const val ACCEPT_BACKOFF_MAX_MILLISECONDS = 5_000L
        const val ACCEPT_BACKOFF_MAX_SHIFT = 5
        const val TYPE_APP_ACTION = "appAction"
        const val TYPE_APP_CATALOGUE = "appCatalogue"
        const val TYPE_OPEN_AUTOMATION_SETUP = "openAutomationSetup"
        const val TYPE_ACCESSIBILITY_SNAPSHOT = "accessibilitySnapshot"
        const val TYPE_CONTROL_STATUS = "controlStatus"
        const val TYPE_ERROR = "error"
        const val TYPE_EVENT = "event"
        const val TYPE_FIND = "find"
        const val TYPE_HTML_WIDGET_RENDERER_CRASH = "htmlWidgetRendererCrash"
        const val TYPE_HOME_GET = "homeGet"
        const val TYPE_HELLO = "hello"
        const val KEY_INTENT_DATA = "data"
        const val TYPE_INTENT = "intent"
        const val TYPE_LAUNCH_APP = "launchApp"
        const val TYPE_LONG_PRESS = "longPress"
        const val TYPE_RESULT = "result"
        const val TYPE_RESET = "reset"
        const val TYPE_REMOTE_AUTH_DISABLE = "remoteAuthDisable"
        const val TYPE_REMOTE_AUTH_ENABLE = "remoteAuthEnable"
        const val TYPE_REMOTE_AUTH_STATUS = "remoteAuthStatus"
        const val TYPE_SCREENSHOT = "screenshot"
        const val TYPE_SCROLL_BY = "scrollBy"
        const val TYPE_SCROLL_TO = "scrollTo"
        const val TYPE_SELECT_PAGE = "selectPage"
        const val TYPE_SET_TEXT = "setText"
        const val TYPE_SHELL = "shell"
        const val TYPE_SNAPSHOT = "snapshot"
        const val TYPE_TAP = "tap"
        const val TYPE_UI_DUMP = "uiDump"
        const val TYPE_BATCH = DikcizBatch.TYPE
        const val TYPE_TASKER_PERSIST = DikcizTaskerPersist.TYPE
        const val TYPE_WAIT_FOR = "waitFor"
        const val TYPE_WIDGET_GET = "widgetGet"
        const val TYPE_WIDGET_MOVE = "widgetMove"
        const val TYPE_PAGE_MANAGE = "pageManage"
        const val TYPE_WIDGET_MANAGE = "widgetManage"
        const val TYPE_THEME_APPLY = "themeApply"
        const val TYPE_LAUNCHER_CATALOGUE = "launcherCatalogue"
        const val TYPE_PROVIDER_CATALOGUE = "providerCatalogue"
        const val TYPE_PROVIDER_MANAGE = "providerManage"
        const val TYPE_CONFIG_VALIDATE = "configValidate"
        const val TYPE_WIDGET_RESIZE = "widgetResize"
        const val UI_THREAD_TIMEOUT_MILLISECONDS = 5_000L
        const val OUTCOME_FAILED = "failed"
        const val OUTCOME_REJECTED = "rejected"
        const val OUTCOME_SUCCEEDED = "succeeded"
        const val VALUE_UNKNOWN_COMMAND_TYPE = "unknown"
        const val WAIT_POLL_INTERVAL_MILLISECONDS = 50L
        const val WAIT_POLL_MAXIMUM_INTERVAL_MILLISECONDS = 500L
        // Browsers always send Origin and page scripts cannot change it. Native clients
        // send none. Only device-loopback pages may reach the WebSocket and MCP planes.
        val LOCAL_ORIGIN_PATTERN = Regex("^https?://(127\\.0\\.0\\.1|localhost)(:[0-9]{1,5})?$")
        val HELLO_KEYS = setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_PROTOCOL_VERSION)
        val ACCESSIBILITY_ACTION_REQUIRED_KEYS = setOf(
            KEY_REQUEST_ID,
            KEY_TYPE,
            KEY_SNAPSHOT_ID,
            KEY_NODE_ID,
            KEY_ACTION,
        )
        val APP_CATALOGUE_REQUIRED_KEYS = setOf(KEY_REQUEST_ID, KEY_TYPE)
        val COMMAND_REQUIRED_KEYS = mapOf(
            TYPE_INTENT to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_INTENT_TYPE, KEY_ACTION),
            TYPE_ACCESSIBILITY_ACTION to ACCESSIBILITY_ACTION_REQUIRED_KEYS,
            TYPE_APP_CATALOGUE to APP_CATALOGUE_REQUIRED_KEYS,
            TYPE_SNAPSHOT to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_ACCESSIBILITY_SNAPSHOT to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_ADD_WIDGET to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_WIDGET_TYPE),
            TYPE_PAGE_MANAGE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_ACTION),
            TYPE_WIDGET_MANAGE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_ACTION),
            TYPE_PROVIDER_MANAGE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_ACTION),
            TYPE_THEME_APPLY to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_THEME_ID),
            TYPE_LAUNCHER_CATALOGUE to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_PROVIDER_CATALOGUE to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_CONFIG_VALIDATE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_CONFIG),
            TYPE_LISTENER_KEEPALIVE_SET to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_ENABLED),
            // chromeSet is a partial update (0.65.0): only the
            // envelope is required; validateChromeSet enforces
            // at-least-one chrome field. Exact-keys here forced
            // callers to resend the whole configuration.
            TYPE_CHROME_SET to setOf(KEY_REQUEST_ID, KEY_TYPE),
            DikcizDeviceInspection.TYPE_RESTART to DikcizRestartCommandKeys.REQUIRED,
            DikcizShellStreams.TYPE_START to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_COMMAND),
            DikcizShellStreams.TYPE_STOP to setOf(KEY_REQUEST_ID, KEY_TYPE, DikcizShellStreams.KEY_STREAM_ID),
            TYPE_SHELL to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_COMMAND),
            DikcizVerifiedAction.TYPE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, "action", "postcondition",
            ),
            DikcizLayoutApply.TYPE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, "operations",
                "expectedConfigRevision",
            ),
            DikcizSequence.TYPE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, "steps",
            ),
            DikcizFindActRequest.TYPE to setOf(
                KEY_REQUEST_ID, KEY_TYPE,
                "packageName", "find", "action", "expect",
            ),
            TYPE_BATCH to setOf(
                KEY_REQUEST_ID, KEY_TYPE, DikcizBatch.KEY_CALLS,
            ),
            TYPE_FRECENCY_UPDATE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_PATCH),
            TYPE_GESTURES_UPDATE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_PATCH),
            TYPE_SEARCH_PROVIDERS_UPDATE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_PATCH),
            TYPE_SEARCH_PROVIDERS_QUERY to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_QUERY),
            TYPE_SEARCH_PROVIDER_EXECUTE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_PROVIDER_ID, KEY_ACTION_ID,
            ),
            TYPE_PROFILE_SWITCH to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_PROFILE_ID),
            TYPE_PROFILES_UPDATE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_PATCH),
            TYPE_CATEGORY_MANAGE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_ACTION),
            TYPE_DND_SET to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_FILTER),
        ) + (DikcizFileCommands.REQUIRED_FIELDS + DikcizNativeCommands.REQUIRED_FIELDS).mapValues { (_, fields) -> fields + setOf(KEY_REQUEST_ID, KEY_TYPE) }
        val COMMAND_KEYS = mapOf(
            DikcizPermissionRequests.TYPE_REQUEST to setOf(KEY_REQUEST_ID, KEY_TYPE, DikcizPermissionRequests.KEY_REQUIREMENT),
            DikcizDeviceInspection.TYPE_DEVICE_INFO to setOf(KEY_REQUEST_ID, KEY_TYPE),
            DikcizDeviceInspection.TYPE_DISPLAY_SCREENSHOT to setOf(KEY_REQUEST_ID, KEY_TYPE),
            DikcizDeviceInspection.TYPE_PACKAGE_INFO to setOf(KEY_REQUEST_ID, KEY_TYPE, DikcizDeviceInspection.KEY_PACKAGE_NAME),
            DikcizDeviceInspection.TYPE_RESTART to DikcizRestartCommandKeys.ALLOWED,
            DikcizDeviceInspection.TYPE_LAUNCHER_HANDOFF to setOf(KEY_REQUEST_ID, KEY_TYPE, DikcizDeviceInspection.KEY_PACKAGE_NAME),
            TYPE_ACCESSIBILITY_SNAPSHOT to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_COMPACT, KEY_SINCE_FINGERPRINT),
            TYPE_APP_CATALOGUE to APP_CATALOGUE_REQUIRED_KEYS + setOf(KEY_QUERY, KEY_OFFSET, KEY_LIMIT, KEY_SORT, KEY_WINDOW_DAYS, KEY_INCLUDE_HIDDEN),
            TYPE_APP_ACTION to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_ACTION, KEY_COMPONENT),
            TYPE_ACCESSIBILITY_ACTION to ACCESSIBILITY_ACTION_REQUIRED_KEYS + KEY_TEXT,
            TYPE_SNAPSHOT to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_COMPACT, KEY_SINCE_FINGERPRINT),
            TYPE_CONFIG_GET to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_CONFIG_REPLACE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_CONFIG, KEY_EXPECTED_REVISION, KEY_ALLOW_WITHOUT_UNDO, KEY_DISCARD_QUARANTINED),
            TYPE_CONFIG_SEED to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_CONFIG, KEY_EXPECTED_REVISION, KEY_ALLOW_WITHOUT_UNDO, KEY_DISCARD_QUARANTINED),
            TYPE_AUTOMATION_SERVICE_SYNC to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_AUTOMATION_STATUS to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_AUTOMATION_DISPATCH to setOf(
                KEY_REQUEST_ID,
                KEY_TYPE,
                KEY_SOURCE_WIDGET_ADDRESS,
                KEY_ACTIONS,
            ),
            TYPE_CONTROL_STATUS to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_OPEN_AUTOMATION_SETUP to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_REMOTE_AUTH_STATUS to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_REMOTE_AUTH_ENABLE to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_REMOTE_AUTH_DISABLE to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_RESET to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_EXPECTED_REVISION, KEY_ALLOW_WITHOUT_UNDO, KEY_DISCARD_QUARANTINED),
            TYPE_FIND to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_SEMANTIC_ID),
            TYPE_TAP to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_SEMANTIC_ID),
            TYPE_LONG_PRESS to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_SEMANTIC_ID),
            TYPE_SELECT_PAGE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_PAGE_ID),
            TYPE_SCROLL_BY to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_DELTA_Y),
            TYPE_SCROLL_TO to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_SEMANTIC_ID),
            TYPE_SET_TEXT to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_SEMANTIC_ID, KEY_TEXT),
            TYPE_LAUNCH_APP to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_SEMANTIC_ID),
            DikcizShellStreams.TYPE_START to DikcizShellStreams.START_FIELDS + setOf(KEY_REQUEST_ID, KEY_TYPE),
            DikcizShellStreams.TYPE_STOP to DikcizShellStreams.STOP_FIELDS + setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_SHELL to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_COMMAND, KEY_ROOT, KEY_BACKEND,
                KEY_TIMEOUT_MILLISECONDS,
                DikcizPrivilegedShell.KEY_MAX_OUTPUT_BYTES,
            ),
            TYPE_INTENT to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_INTENT_TYPE, KEY_ACTION, KEY_INTENT_DATA),
            TYPE_SCREENSHOT to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_UI_DUMP to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_DIAGNOSTICS to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_HOME_GET to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_WIDGET_GET to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_WIDGET_ADDRESS),
            TYPE_ADD_WIDGET to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_WIDGET_TYPE, KEY_PAGE_ID, KEY_TITLE, KEY_COMPONENTS, KEY_PACKAGE_ID,
            ),
            TYPE_PAGE_MANAGE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_ACTION, KEY_PAGE_ID, KEY_TITLE,
                KEY_AXIS, KEY_SIDE, KEY_DIRECTION, KEY_LOCKED, KEY_CONFIRM,
                KEY_DISCARD_QUARANTINED,
            ),
            TYPE_WIDGET_MANAGE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_ACTION, KEY_WIDGET_ADDRESS, KEY_CONFIRM, KEY_TITLE,
                KEY_ENABLED, KEY_LOCKED, KEY_STYLE, KEY_COMPONENT, KEY_DISPLAY_STYLE,
                KEY_COMPONENTS, KEY_PACKAGE_ID, KEY_SHOW_TITLE,
                KEY_SHOW_WHY_LABELS, KEY_MAX_COUNT, KEY_AUTO_SORT,
                KEY_TOP_COUNT, KEY_SHOW_SEARCH, KEY_RANKING,
                KEY_LAYOUT_MODE, KEY_SIZE, KEY_OPTIONS,
            ),
            TYPE_THEME_APPLY to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_THEME_ID),
            TYPE_LAUNCHER_CATALOGUE to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_PROVIDER_CATALOGUE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_QUERY, KEY_OFFSET, KEY_LIMIT),
            TYPE_PROVIDER_MANAGE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_ACTION, KEY_PROVIDER, KEY_PAGE_ID, KEY_TITLE, KEY_WIDGET_ADDRESS,
            ),
            TYPE_CONFIG_VALIDATE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_CONFIG),
            TYPE_GRID_SET to setOf(
                KEY_REQUEST_ID,
                KEY_TYPE,
                KEY_COLUMNS,
                KEY_ROWS,
                KEY_GAP_DP,
                KEY_OUTER_PADDING_DP,
            ),
            TYPE_CHROME_GET to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_CHROME_SET to setOf(
                KEY_REQUEST_ID,
                KEY_TYPE,
                KEY_DOCK_MODE,
                KEY_DOCK_COUNT,
                KEY_DOCK_HEIGHT_DP,
                KEY_DOCK_SHOW_LABELS,
                KEY_DOCK_SHOW_REASONS,
                KEY_TOP_SEARCH_BAR,
                KEY_REMEMBER_LAST_PAGE,
                KEY_GROUP_AUTO_SORT,
                KEY_PAGE_INDICATOR_MODE,
                KEY_CHROME_SHORTCUTS,
                KEY_DISCARD_QUARANTINED,
            ),
            TYPE_GESTURES_GET to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_GESTURES_UPDATE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_PATCH, KEY_EXPECTED_CONFIG_REVISION,
                KEY_DISCARD_QUARANTINED,
            ),
            TYPE_SEARCH_PROVIDERS_GET to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_SEARCH_PROVIDERS_UPDATE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_PATCH, KEY_EXPECTED_CONFIG_REVISION,
                KEY_DISCARD_QUARANTINED,
            ),
            TYPE_SEARCH_PROVIDERS_QUERY to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_QUERY, KEY_LIMIT,
            ),
            TYPE_SEARCH_PROVIDER_EXECUTE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_PROVIDER_ID, KEY_ACTION_ID, KEY_QUERY,
            ),
            TYPE_CATEGORIES_LIST to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_LIMIT),
            TYPE_CATEGORY_SUGGEST to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_LIMIT),
            TYPE_CATEGORY_MANAGE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_ACTION, KEY_CATEGORY_ID,
                KEY_TITLE, KEY_COMPONENT, KEY_COMPONENTS, KEY_CONFIRM,
                KEY_EXPECTED_CONFIG_REVISION, KEY_DISCARD_QUARANTINED,
            ),
            TYPE_PROFILES_LIST to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_PROFILE_SWITCH to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_PROFILE_ID, KEY_DRY_RUN,
                KEY_EXPECTED_CONFIG_REVISION,
            ),
            TYPE_PROFILES_UPDATE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_PATCH, KEY_EXPECTED_CONFIG_REVISION,
                KEY_DISCARD_QUARANTINED,
            ),
            TYPE_DND_GET to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_DND_SET to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_FILTER),
            TYPE_FRECENCY_GET to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_FRECENCY_UPDATE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_PATCH, KEY_DISCARD_QUARANTINED),
            TYPE_FRECENCY_EXPLAIN to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_QUERY, KEY_OFFSET, KEY_LIMIT,
                KEY_INCLUDE_HIDDEN,
            ),
            TYPE_USAGE_ANALYTICS to setOf(
                KEY_REQUEST_ID, KEY_TYPE, KEY_OFFSET, KEY_LIMIT,
                KEY_WINDOW_DAYS, KEY_COMPARE_WINDOW_DAYS,
                KEY_UNUSED_SINCE_DAYS, KEY_INCLUDE_HIDDEN,
            ),
            TYPE_LISTENER_KEEPALIVE_GET to setOf(KEY_REQUEST_ID, KEY_TYPE),
            TYPE_LISTENER_KEEPALIVE_SET to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_ENABLED),
            TYPE_WIDGET_MOVE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_WIDGET_ADDRESS, KEY_CELL),
            TYPE_WIDGET_RESIZE to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_WIDGET_ADDRESS, KEY_CELL),
            TYPE_HTML_WIDGET_RENDERER_CRASH to setOf(
                KEY_REQUEST_ID,
                KEY_TYPE,
                KEY_WIDGET_ADDRESS,
            ),
            TYPE_WAIT_FOR to setOf(KEY_REQUEST_ID, KEY_TYPE, KEY_SEMANTIC_ID, KEY_TIMEOUT_MILLISECONDS),
            DikcizVerifiedAction.TYPE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, "action", "postcondition",
                KEY_TIMEOUT_MILLISECONDS, "pollIntervalMilliseconds",
            ),
            DikcizLayoutApply.TYPE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, "operations",
                "expectedConfigRevision", "dryRun",
            ),
            DikcizSequence.TYPE to setOf(
                KEY_REQUEST_ID, KEY_TYPE, "steps", "continueOnError",
                DikcizSequence.KEY_FAILURE_SNAPSHOT,
            ),
            DikcizFindActRequest.TYPE to setOf(
                KEY_REQUEST_ID, KEY_TYPE,
                "packageName", "find", "action", "expect",
                "expectFingerprint", "timeoutMs",
            ),
            TYPE_BATCH to setOf(
                KEY_REQUEST_ID, KEY_TYPE,
                DikcizBatch.KEY_CALLS,
                DikcizBatch.KEY_TIMEOUT_MILLISECONDS,
            ),
        ) + (DikcizFileCommands.FIELDS + DikcizNativeCommands.FIELDS).mapValues { (_, fields) -> fields + setOf(KEY_REQUEST_ID, KEY_TYPE) }
        val REMOTE_AUTH_COMMAND_TYPES = setOf(
            DikcizRemotePolicy.TYPE_INFO,
            DikcizRemotePolicy.TYPE_TOKENS,
            TYPE_REMOTE_AUTH_STATUS,
            TYPE_REMOTE_AUTH_ENABLE,
            TYPE_REMOTE_AUTH_DISABLE,
        )
        val SUPPORTED_APP_ACTIONS = DikcizAppActionType.PERSISTED_VALUES.toSet()
        val SUPPORTED_INTENT_TYPES = setOf(INTENT_TYPE_ACTIVITY, INTENT_TYPE_BROADCAST)
        const val INTENT_TYPE_ACTIVITY = "activity"
        const val INTENT_TYPE_BROADCAST = "broadcast"
    }
}

private fun JSONObject.requireString(key: String, allowBlank: Boolean = false): String {
    val value = opt(key)
    if (value !is String || (!allowBlank && value.isBlank())) {
        throw DikcizAutomationRequestException("validation_failed", "field $key must be a string")
    }
    return value
}

private fun JSONObject.requireBoundedString(
    key: String,
    maximumLength: Int,
    allowBlank: Boolean = false,
): String {
    val value = requireString(key, allowBlank)
    if (value.length > maximumLength) {
        throw DikcizAutomationRequestException("validation_failed", "field $key exceeds its limit")
    }
    return value
}

/**
 * Reads a placement rectangle. `cell` may be JSON null, which means "choose the first free
 * rectangle", so an absent anchor is a supported request and not a validation failure.
 */
internal fun JSONObject.requireGridCell(): JSONObject? {
    if (isNull(DikcizAutomationControlPlane.KEY_CELL)) {
        return null
    }
    val cell = requireObject(DikcizAutomationControlPlane.KEY_CELL)
    cell.requireBoundedInt(
        DikcizAutomationControlPlane.KEY_COLUMN,
        MINIMUM_GRID_INDEX,
        DikcizNativeGrid.MAXIMUM_COLUMNS,
    )
    cell.requireBoundedInt(
        DikcizAutomationControlPlane.KEY_ROW,
        MINIMUM_GRID_INDEX,
        DikcizNativeGrid.MAXIMUM_ROWS,
    )
    cell.requireBoundedInt(
        DikcizAutomationControlPlane.KEY_COLUMN_SPAN,
        DikcizGridRectangle.MINIMUM_SPAN,
        DikcizNativeGrid.MAXIMUM_COLUMNS,
    )
    cell.requireBoundedInt(
        DikcizAutomationControlPlane.KEY_ROW_SPAN,
        DikcizGridRectangle.MINIMUM_SPAN,
        DikcizNativeGrid.MAXIMUM_ROWS,
    )
    return cell
}

private const val MINIMUM_GRID_INDEX = 0

private fun JSONObject.requireObject(key: String): JSONObject {
    val value = opt(key)
    if (value !is JSONObject) {
        throw DikcizAutomationRequestException("validation_failed", "field $key must be an object")
    }
    return value
}

private fun JSONObject.requireArray(key: String): org.json.JSONArray {
    val value = opt(key)
    if (value !is org.json.JSONArray) {
        throw DikcizAutomationRequestException("validation_failed", "field $key must be an array")
    }
    return value
}

private fun JSONObject.requireInt(key: String): Int {
    val value = opt(key)
    if (value !is Number || value.toDouble() != value.toInt().toDouble()) {
        throw DikcizAutomationRequestException("validation_failed", "field $key must be an integer")
    }
    return value.toInt()
}

private fun JSONObject.requireBoundedInt(key: String, minimum: Int, maximum: Int): Int {
    val value = requireInt(key)
    if (value !in minimum..maximum) {
        throw DikcizAutomationRequestException("validation_failed", "field $key is out of range")
    }
    return value
}
