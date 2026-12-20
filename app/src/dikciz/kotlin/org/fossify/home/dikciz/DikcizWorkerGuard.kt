package org.fossify.home.dikciz

import java.io.Closeable
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ThreadFactory

/**
 * Last line of defence for control-plane worker threads.
 *
 * A client that disconnects or times out mid-response makes the next
 * socket write/flush throw [java.net.SocketException] ("Broken
 * pipe"). If that escapes a pool worker, Android's default uncaught
 * handler kills the whole launcher process — and the restart makes
 * the next client time out too, so the crash self-reinforces. Every
 * MCP/automation/WS worker task therefore runs inside [runGuarded],
 * and pool threads carry an uncaught-exception handler as a backstop
 * so no worker exception can take the process down. Errors are
 * logged by class only (messages may carry request data).
 */
internal object DikcizWorkerGuard {
    /**
     * Run [block] swallowing every [Exception]: a broken pipe is a
     * normal client disconnect, anything else is a failed connection,
     * neither is a reason to kill the launcher. [Error]s still
     * propagate to the thread handler installed by [threadFactory].
     */
    // detekt: worker guard - disconnect-class failures warn, everything else logs worker_failed; guard must not let either escape
    @Suppress("TooGenericExceptionCaught")
    fun runGuarded(
        logger: DikcizLogger,
        event: String,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (exception: IOException) {
            // Client went away mid-request/mid-response. The caller
            // has already closed (or is closing) the socket/session.
            logger.warn(
                event,
                mapOf(
                    FIELD_OUTCOME to OUTCOME_CLIENT_DISCONNECTED,
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                ),
            )
        } catch (exception: Exception) {
            logger.error(
                event,
                mapOf(
                    FIELD_OUTCOME to OUTCOME_WORKER_FAILED,
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                ),
            )
        }
    }

    /**
     * Daemon thread factory whose threads never invoke the process
     * default uncaught handler: an escaping throwable is logged by
     * class and the pool replaces the thread. This is the backstop;
     * [runGuarded] is the primary guard.
     */
    fun threadFactory(
        namePrefix: String,
        logger: DikcizLogger,
        event: String,
    ): ThreadFactory = ThreadFactory { runnable ->
        Thread(runnable, namePrefix + UUID.randomUUID()).apply {
            isDaemon = true
            setUncaughtExceptionHandler { _, throwable ->
                runCatching {
                    logger.error(
                        event,
                        mapOf(
                            FIELD_OUTCOME to OUTCOME_WORKER_FAILED,
                            FIELD_ERROR_CLASS to throwable::class.java.simpleName,
                        ),
                    )
                }
            }
        }
    }

    /** Close without ever throwing into a finally/cleanup path. */
    fun closeQuietly(closeable: Closeable?) {
        try {
            closeable?.close()
        } catch (_: IOException) {
            // Already gone; cleanup must not mask the real outcome.
        } catch (_: RuntimeException) {
            // Same: a failing close never escapes a worker.
        }
    }

    private const val FIELD_OUTCOME = "outcome"
    private const val FIELD_ERROR_CLASS = "error_class"
    private const val OUTCOME_CLIENT_DISCONNECTED = "client_disconnected"
    private const val OUTCOME_WORKER_FAILED = "worker_failed"
}
