package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import rikka.shizuku.Shizuku

/**
 * Client half of the Shizuku bridge (design §8.1, R8). Owns the
 * state machine, the user-service binding lifecycle and the
 * version handshake. Nothing here queues: binder death or a
 * server-UID change makes the bridge not-ready, in-flight calls
 * fail, and a later call re-derives state from scratch. Shizuku
 * is never auto-started; not-running after a reboot is a normal
 * reported state.
 *
 * A root-mode server (uid 0) is refused by default: the expected
 * server is shell (uid 2000) via ADB/wireless debugging. Root is
 * a separate phone-only opt-in in private privileged state.
 */
internal object DikcizShizukuClient {
    const val STATE_NOT_INSTALLED = "not_installed"
    const val STATE_NOT_RUNNING = "not_running"
    const val STATE_PERMISSION_REQUIRED = "permission_required"
    const val STATE_READY = "ready"
    const val STATE_DISABLED = "disabled_by_owner"
    const val STATE_VERSION_UNSUPPORTED = "version_unsupported"
    const val STATE_ROOT_REFUSED = "root_server_refused"

    const val ERROR_NOT_READY = "shizuku_not_ready"
    private const val PERMISSION_REQUEST_CODE = 0x5A17
    private const val BIND_TIMEOUT_SECONDS = 10L
    private const val MINIMUM_SERVER_VERSION = 11

    private val lock = Any()
    @Volatile private var service: IDikcizPrivilegedService? = null
    @Volatile private var connection: ServiceConnection? = null
    @Volatile private var listenersRegistered = false

    data class Status(
        val state: String,
        val bridgeEnabled: Boolean,
        val installed: Boolean,
        val running: Boolean,
        val permissionGranted: Boolean,
        val serverUid: Int?,
        val serverVersion: Int?,
    ) {
        val serverMode: String?
            get() = when (serverUid) {
                DikcizPrivilegedUserService.SHELL_UID -> "shell"
                DikcizPrivilegedUserService.ROOT_UID -> "root"
                null -> null
                else -> "other"
            }

        /** Owner / privileged.read view; includes server identity. */
        fun toJson(): JSONObject = JSONObject()
            .put("state", state)
            .put("bridgeEnabled", bridgeEnabled)
            .put("installed", installed)
            .put("running", running)
            .put("permissionGranted", permissionGranted)
            .put("serverUid", serverUid ?: JSONObject.NULL)
            .put("serverMode", serverMode ?: JSONObject.NULL)
            .put("serverVersion", serverVersion ?: JSONObject.NULL)
            .put(
                "rootServerAllowed",
                DikcizPrivileged.state().rootServerAllowed,
            )
    }

    private fun ensureListeners() {
        if (listenersRegistered) return
        synchronized(lock) {
            if (listenersRegistered) return
            listenersRegistered = true
            runCatching {
                Shizuku.addBinderDeadListener {
                    synchronized(lock) {
                        service = null
                        connection = null
                    }
                }
            }
        }
    }

    fun status(context: Context): Status {
        ensureListeners()
        val privileged = DikcizPrivileged.state()
        val installed = runCatching {
            context.packageManager.getPackageInfo(
                DikcizPrivileged.SHIZUKU_PACKAGE, 0,
            )
            true
        }.getOrDefault(false)
        val running = runCatching { Shizuku.pingBinder() }
            .getOrDefault(false)
        val serverUid = if (running) {
            runCatching { Shizuku.getUid() }.getOrNull()
        } else {
            null
        }
        val serverVersion = if (running) {
            runCatching { Shizuku.getVersion() }.getOrNull()
        } else {
            null
        }
        val permissionGranted = running && runCatching {
            Shizuku.checkSelfPermission() ==
                PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val state = when {
            !privileged.shizuku.enabled -> STATE_DISABLED
            DikcizPrivileged.isCorrupt() -> STATE_DISABLED
            !installed && !running -> STATE_NOT_INSTALLED
            !running -> STATE_NOT_RUNNING
            serverVersion == null ||
                serverVersion < MINIMUM_SERVER_VERSION ||
                runCatching { Shizuku.isPreV11() }.getOrDefault(true) ->
                STATE_VERSION_UNSUPPORTED
            serverUid == DikcizPrivilegedUserService.ROOT_UID &&
                !privileged.rootServerAllowed -> STATE_ROOT_REFUSED
            serverUid != DikcizPrivilegedUserService.SHELL_UID &&
                serverUid != DikcizPrivilegedUserService.ROOT_UID ->
                STATE_VERSION_UNSUPPORTED
            !permissionGranted -> STATE_PERMISSION_REQUIRED
            else -> STATE_READY
        }
        return Status(
            state = state,
            bridgeEnabled = privileged.shizuku.enabled,
            installed = installed,
            running = running,
            permissionGranted = permissionGranted,
            serverUid = serverUid,
            serverVersion = serverVersion,
        )
    }

    /**
     * Ask Shizuku for API permission. Owner-UI only by call-site
     * discipline (Privileged settings dialog); the Shizuku
     * manager shows its own grant prompt.
     */
    fun requestPermission(context: Context): JSONObject {
        val status = status(context)
        if (!status.running) {
            throw DikcizAutomationRequestException(
                ERROR_NOT_READY,
                "Shizuku is not running (${status.state}); start it " +
                    "from the Shizuku app first",
            )
        }
        if (status.permissionGranted) {
            return status.toJson().put("requested", false)
        }
        Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
        return status.toJson().put("requested", true)
    }

    private fun userServiceArgs(context: Context): Shizuku.UserServiceArgs =
        Shizuku.UserServiceArgs(
            ComponentName(
                context.packageName,
                DikcizPrivilegedUserService::class.java.name,
            ),
        ).daemon(false)
            .processNameSuffix("privileged")
            .version(DikcizPrivilegedUserService.SERVICE_VERSION)
            .debuggable(false)

    private fun requireReady(context: Context): Status {
        val status = status(context)
        if (status.state != STATE_READY) {
            throw DikcizAutomationRequestException(
                ERROR_NOT_READY,
                "Shizuku bridge is not ready: ${status.state}",
            )
        }
        return status
    }

    private fun boundService(context: Context): IDikcizPrivilegedService {
        service?.let { existing ->
            if (existing.asBinder().isBinderAlive) return existing
            synchronized(lock) {
                if (service === existing) {
                    service = null
                    connection = null
                }
            }
        }
        val latch = CountDownLatch(1)
        var bound: IDikcizPrivilegedService? = null
        var failure: String? = null
        val newConnection = object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName?,
                binder: IBinder?,
            ) {
                if (binder == null || !binder.pingBinder()) {
                    failure = "user service binder is dead"
                } else {
                    bound = IDikcizPrivilegedService.Stub
                        .asInterface(binder)
                }
                latch.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                synchronized(lock) {
                    if (connection === this) {
                        service = null
                        connection = null
                    }
                }
                latch.countDown()
            }
        }
        synchronized(lock) { connection = newConnection }
        try {
            Shizuku.bindUserService(
                userServiceArgs(context), newConnection,
            )
        } catch (exception: Exception) {
            synchronized(lock) {
                if (connection === newConnection) connection = null
            }
            throw DikcizAutomationRequestException(
                ERROR_NOT_READY,
                "Shizuku user service bind failed: " +
                    exception.javaClass.simpleName,
            )
        }
        if (!latch.await(BIND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            unbind(context)
            throw DikcizAutomationRequestException(
                ERROR_NOT_READY,
                "Shizuku user service did not bind within " +
                    "$BIND_TIMEOUT_SECONDS seconds",
            )
        }
        val candidate = bound ?: throw DikcizAutomationRequestException(
            ERROR_NOT_READY,
            failure ?: "Shizuku user service bind failed",
        )
        val version = runCatching { candidate.version() }.getOrNull()
        if (version != DikcizPrivilegedUserService.SERVICE_VERSION) {
            unbind(context)
            throw DikcizAutomationRequestException(
                STATE_VERSION_UNSUPPORTED,
                "Privileged user service version $version is not " +
                    "supported (expected " +
                    "${DikcizPrivilegedUserService.SERVICE_VERSION})",
            )
        }
        candidate.asBinder().linkToDeath({
            synchronized(lock) {
                if (service === candidate) {
                    service = null
                    connection = null
                }
            }
        }, 0)
        synchronized(lock) { service = candidate }
        return candidate
    }

    /** Kill the user service (bridge disable/revoke). */
    fun unbind(context: Context) {
        val existing = synchronized(lock) {
            val current = connection
            service = null
            connection = null
            current
        } ?: return
        runCatching {
            Shizuku.unbindUserService(
                userServiceArgs(context), existing, true,
            )
        }
    }

    private fun call(
        context: Context,
        block: (IDikcizPrivilegedService) -> String,
    ): JSONObject {
        requireReady(context)
        val bound = boundService(context)
        // Re-check after bind: a server-UID change or disable
        // during binding must not let the call through.
        requireReady(context)
        val raw = try {
            block(bound)
        } catch (exception: Exception) {
            synchronized(lock) {
                if (service === bound) {
                    service = null
                    connection = null
                }
            }
            throw DikcizAutomationRequestException(
                ERROR_NOT_READY,
                "Shizuku user service call failed: " +
                    exception.javaClass.simpleName,
            )
        }
        val document = runCatching { JSONObject(raw) }.getOrElse {
            throw DikcizAutomationRequestException(
                ERROR_NOT_READY,
                "Shizuku user service returned an invalid response",
            )
        }
        if (!document.optBoolean("ok", false)) {
            throw DikcizAutomationRequestException(
                document.optString("error", "privileged_server_error"),
                document.optString(
                    "message", "privileged operation failed",
                ),
            )
        }
        return document
    }

    fun appState(
        context: Context,
        packageName: String,
        action: String,
    ): JSONObject = call(context) { it.appState(packageName, action) }

    fun permission(
        context: Context,
        packageName: String,
        permission: String,
        action: String,
    ): JSONObject = call(context) {
        it.permission(packageName, permission, action)
    }

    fun appops(
        context: Context,
        packageName: String,
        op: String,
        mode: String,
    ): JSONObject = call(context) { it.appops(packageName, op, mode) }

    fun role(
        context: Context,
        role: String,
        packageName: String,
    ): JSONObject = call(context) { it.role(role, packageName) }

    fun setting(
        context: Context,
        settingId: String,
        storedValue: String,
    ): JSONObject = call(context) { it.setting(settingId, storedValue) }

    fun readState(
        context: Context,
        kind: String,
        packageName: String,
        subTarget: String,
    ): JSONObject = call(context) {
        it.readState(kind, packageName, subTarget)
    }
}
