package org.fossify.home.dikciz

import android.content.Context
import org.json.JSONObject

/**
 * Single authoritative shell-route classifier (D29-9, V-22).
 *
 * Resolves the 12 combinations of `(backend, root)` before grant or
 * policy evaluation, and again in both shell implementations, streams
 * and sessions:
 *
 *   backend   | root absent | root=true | root=false
 *   ----------+-------------+-----------+-----------
 *   absent    | App         | Root      | App
 *   app       | App         | refused   | App
 *   root      | Root        | Root      | refused
 *   shizuku   | Shizuku     | refused   | Shizuku
 *
 * A Root route is canonicalised to `root=true` (plus `backend=root`
 * for `shell`) before grants and policy rules are evaluated, so
 * `backend=root` with `root` omitted can never bypass checks keyed on
 * `root=true`.
 */
internal enum class DikcizShellRoute(val persistedValue: String) {
    App(DikcizAutomationControlPlane.BACKEND_APP),
    Root(DikcizAutomationControlPlane.BACKEND_ROOT),
    Shizuku(DikcizAutomationControlPlane.BACKEND_SHIZUKU),
    ;

    companion object {
        val SHELL_TYPES = setOf(
            DikcizAutomationControlPlane.TYPE_SHELL,
            DikcizShellStreams.TYPE_START,
            DikcizShellSessions.TYPE_START,
        )

        /** Throws the existing validation error on contradictions or invalid types. */
        fun of(type: String, request: JSONObject): DikcizShellRoute {
            val root: Boolean? = if (request.has(DikcizAutomationControlPlane.KEY_ROOT)) {
                val rawRoot = request.opt(DikcizAutomationControlPlane.KEY_ROOT)
                rawRoot as? Boolean ?: throw DikcizAutomationRequestException(
                    DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                    DikcizAutomationControlPlane.MESSAGE_INVALID_ROOT_REQUEST,
                )
            } else {
                null
            }
            if (request.has(DikcizAutomationControlPlane.KEY_BACKEND)) {
                if (type != DikcizAutomationControlPlane.TYPE_SHELL) {
                    throw DikcizAutomationRequestException(
                        DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                        DikcizAutomationControlPlane.MESSAGE_INVALID_SHELL_BACKEND,
                    )
                }
                val backend = request.opt(DikcizAutomationControlPlane.KEY_BACKEND)
                if (backend !is String || backend !in DikcizAutomationControlPlane.SHELL_BACKENDS) {
                    throw DikcizAutomationRequestException(
                        DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                        DikcizAutomationControlPlane.MESSAGE_INVALID_SHELL_BACKEND,
                    )
                }
                val isRootBackend = backend == DikcizAutomationControlPlane.BACKEND_ROOT
                if (root != null && root != isRootBackend) {
                    throw DikcizAutomationRequestException(
                        DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                        DikcizAutomationControlPlane.MESSAGE_INVALID_SHELL_BACKEND,
                    )
                }
                return when (backend) {
                    DikcizAutomationControlPlane.BACKEND_ROOT -> Root
                    DikcizAutomationControlPlane.BACKEND_SHIZUKU -> Shizuku
                    else -> App
                }
            }
            return if (root == true) Root else App
        }

        /**
         * Returns a canonical request for permission and policy checks:
         * a Root route always carries `root=true` (and `backend=root`
         * for `shell`). Contradictions throw immediately.
         */
        fun canonicalize(type: String, request: JSONObject): JSONObject {
            val route = of(type, request)
            if (route != Root) return request
            val alreadyCanonical = request.opt(DikcizAutomationControlPlane.KEY_ROOT) == true &&
                (type != DikcizAutomationControlPlane.TYPE_SHELL ||
                    request.opt(DikcizAutomationControlPlane.KEY_BACKEND) ==
                    DikcizAutomationControlPlane.BACKEND_ROOT)
            if (alreadyCanonical) return request
            return JSONObject(request.toString()).apply {
                put(DikcizAutomationControlPlane.KEY_ROOT, true)
                if (type == DikcizAutomationControlPlane.TYPE_SHELL) {
                    put(
                        DikcizAutomationControlPlane.KEY_BACKEND,
                        DikcizAutomationControlPlane.BACKEND_ROOT,
                    )
                }
            }
        }

        /** Shared gate enforcement for `shellStream` dispatch across headless and activity targets. */
        fun authorizeStreamStart(
            context: Context,
            command: DikcizAutomationCommand,
        ) {
            val route = of(DikcizShellStreams.TYPE_START, command.request)
            DikcizRootGate.attach(context)
            when (route) {
                Root -> {
                    DikcizRootGate.requireRoot(command.actor)
                    DikcizRootGate.requireCommandAllowed(
                        command.request.optString(DikcizShellStreams.KEY_COMMAND),
                    )
                }
                App -> DikcizRootGate.requireAppShell(
                    command.actor,
                    DikcizRootGate.holdsRootGrant(
                        command.actor,
                        DikcizShellStreams.TYPE_START,
                    ),
                )
                Shizuku -> throw DikcizAutomationRequestException(
                    DikcizAutomationControlPlane.ERROR_VALIDATION_FAILED,
                    DikcizAutomationControlPlane.MESSAGE_INVALID_SHELL_BACKEND,
                )
            }
        }

        internal data class ShellExecution(
            val route: DikcizShellRoute,
            val executionScope: String,
            val result: DikcizShellResult,
        )

        /**
         * Single authoritative `shell` execution path shared by both the
         * headless runtime (`DikcizControlPlaneRuntime.runShell`) and the
         * activity handler (`DikcizHomeCommandHandlers.runAutomationShell`),
         * guaranteeing identical routing, gating, caps and error codes.
         */
        fun executeShell(
            context: Context,
            privilegedShell: DikcizPrivilegedShell,
            command: DikcizAutomationCommand,
        ): ShellExecution {
            val shellCommand = command.request.getString(
                DikcizAutomationControlPlane.KEY_COMMAND,
            )
            val route = of(
                DikcizAutomationControlPlane.TYPE_SHELL,
                command.request,
            )
            DikcizPrivilegedShell.validateOptions(command.request)
            val timeoutMilliseconds = command.request.optLong(
                DikcizAutomationControlPlane.KEY_TIMEOUT_MILLISECONDS,
                DikcizPrivilegedShell.DEFAULT_SHELL_TIMEOUT_MILLISECONDS,
            )
            val maxOutputBytes = command.request.optInt(
                DikcizPrivilegedShell.KEY_MAX_OUTPUT_BYTES,
                DikcizPrivilegedShell.DEFAULT_SHELL_OUTPUT_BYTES,
            )
            return when (route) {
                Shizuku -> {
                    DikcizPrivileged.attach(context)
                    DikcizPrivileged.requireShizuku(command.actor)
                    ShellExecution(
                        route = route,
                        executionScope = "shizuku_shell",
                        result = DikcizShizukuClient.runShell(
                            context,
                            shellCommand,
                            timeoutMilliseconds,
                            maxOutputBytes,
                        ),
                    )
                }
                Root -> {
                    DikcizRootGate.attach(context)
                    DikcizRootGate.requireRoot(command.actor)
                    DikcizRootGate.requireCommandAllowed(shellCommand)
                    val rootTimeout = timeoutMilliseconds.coerceIn(
                        1L,
                        DikcizRootGate.MAXIMUM_TIMEOUT_MILLISECONDS,
                    )
                    val rootOutputCap = maxOutputBytes.coerceIn(
                        1,
                        DikcizRootGate.MAXIMUM_OUTPUT_BYTES,
                    )
                    if (!privilegedShell.isRootAvailable()) {
                        throw privilegedShell.rootUnavailable()
                    }
                    ShellExecution(
                        route = route,
                        executionScope = DikcizPrivilegedShell.VALUE_ROOT,
                        result = privilegedShell.run(
                            shellCommand,
                            true,
                            rootTimeout,
                            rootOutputCap,
                            executionContext = DikcizShellExecutionContext(
                                actor = command.actor,
                                commandType = DikcizAutomationControlPlane.TYPE_SHELL,
                                gateCheck = { DikcizRootGate.requireRoot(command.actor) },
                                wrapProcessGroup = true,
                            ),
                        ),
                    )
                }
                App -> {
                    DikcizRootGate.attach(context)
                    val appGateCheck: () -> Unit = {
                        DikcizRootGate.requireAppShell(
                            command.actor,
                            DikcizRootGate.holdsRootGrant(
                                command.actor,
                                DikcizAutomationControlPlane.TYPE_SHELL,
                            ),
                        )
                    }
                    appGateCheck()
                    val isOwnerCaller = command.actor != null &&
                        command.actor.effective.isOwner &&
                        command.actor.lineage.all {
                            it.isOwner || it.kind == DikcizActorKind.Job
                        }
                    ShellExecution(
                        route = route,
                        executionScope = DikcizPrivilegedShell.VALUE_APP_SANDBOX,
                        result = privilegedShell.run(
                            shellCommand,
                            false,
                            timeoutMilliseconds,
                            maxOutputBytes,
                            executionContext = DikcizShellExecutionContext(
                                actor = command.actor,
                                commandType = DikcizAutomationControlPlane.TYPE_SHELL,
                                gateCheck = appGateCheck,
                                // R1: wrap scoped App one-shots in setsid so nested
                                // children and pipelines die when Root turns on/off.
                                wrapProcessGroup = !isOwnerCaller,
                            ),
                        ),
                    )
                }
            }
        }
    }
}
