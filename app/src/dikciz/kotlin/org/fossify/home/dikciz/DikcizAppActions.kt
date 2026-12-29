package org.fossify.home.dikciz

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import java.io.IOException
import org.fossify.home.R

internal enum class DikcizAppActionType(
    val persistedValue: String,
    val semanticAction: String,
    val labelResourceID: Int,
    val isDestructive: Boolean,
) {
    Launch("launch", "launch", R.string.dikciz_app_action_launch, false),
    AddShortcut("addShortcut", "add-shortcut", R.string.dikciz_app_action_add_shortcut, false),
    AppInfo("appInfo", "app-info", R.string.dikciz_app_action_app_info, false),
    Uninstall("uninstall", "uninstall", R.string.dikciz_app_action_uninstall, true),
    ForceStop("forceStop", "force-stop", R.string.dikciz_app_action_force_stop, true),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizAppActionType? {
            return entries.firstOrNull { it.persistedValue == value }
        }

        val PERSISTED_VALUES: List<String> = entries.map(DikcizAppActionType::persistedValue)
    }
}

internal data class DikcizAppActionResult(
    val action: DikcizAppActionType,
    val component: ComponentName,
    val outcome: String,
    val exitCode: Int? = null,
    /** Privileged backend that ran it: shizuku, root, or null. */
    val backend: String? = null,
) {
    val isSuccessful: Boolean
        get() = outcome in DikcizAppActionOutcome.SUCCESSFUL_OUTCOMES
}

internal object DikcizAppActionOutcome {
    const val APP_INFO_OPENED = "app_info_opened"
    const val APP_INFO_REQUESTED = "app_info_requested"
    const val ANDROID_REJECTED = "android_rejected"
    const val FORCE_STOP_FAILED = "force_stop_failed"
    const val FORCE_STOPPED = "force_stopped"
    const val LAUNCHED = "launched"
    const val LAUNCH_REQUESTED = DikcizActivityLaunches.REQUESTED
    const val ROOT_UNAVAILABLE = "root_unavailable"
    const val SHORTCUT_ADDED = "shortcut_added"
    const val SHORTCUT_REJECTED = "shortcut_rejected"
    const val TARGET_UNAVAILABLE = "target_unavailable"
    const val UNINSTALL_NOT_PERMITTED = "uninstall_not_permitted"
    /**
     * Dispatch only: Android was asked to show its uninstall
     * confirmation. Deliberately NOT a successful outcome —
     * removal is reported from observation (package gone),
     * never from the intent dispatch not throwing. The 0.92
     * bug was exactly that confusion, compounded by the
     * stripped REQUEST_DELETE_PACKAGES permission making the
     * dialog never appear.
     */
    const val UNINSTALL_REQUESTED = "uninstall_confirmation_requested"

    val SUCCESSFUL_OUTCOMES = setOf(
        APP_INFO_OPENED,
        APP_INFO_REQUESTED,
        FORCE_STOPPED,
        LAUNCHED,
        LAUNCH_REQUESTED,
        SHORTCUT_ADDED,
    )
}

/**
 * R2-1/R3-1: AppInfo/Uninstall start a Settings/installer
 * activity that bypasses recordLaunchEvent, so the start
 * ends the graph session — the owner's starts either side
 * of it never link across it. Hooked once, centrally, in
 * the runner's startAndroidActivity (its only callers are
 * AppInfo/Uninstall), so every runner caller (typed
 * action, TYPE_APP_ACTION command, app menu/drag/settings
 * UI) is covered.
 *
 * Notify on accepted start, before the observation wait,
 * like launchComponent: keying on the reported outcome
 * after awaitOutcome missed the accepted-start
 * pass-through outcomes (launch_unverified,
 * launch_not_observed, device_locked — the common
 * off-main AppInfo results) and left a window of up to
 * the observation timeout in which an owner start could
 * still link across. A rejected start throws out of
 * [start] and notifies nothing; not-permitted uninstall
 * never reaches the start.
 */
internal object DikcizAppActionSession {
    // notify first so the trailing lambda at call
    // sites binds to start, not to the defaulted notify.
    fun <T> notifyOnAcceptedStart(
        notify: () -> Unit =
            DikcizGraphSessionHooks::notifyUnknownStart,
        start: () -> T,
    ): T {
        val accepted = start()
        notify()
        return accepted
    }
}

/**
 * Observed uninstall result. Android gives no result for
 * ACTION_DELETE without an activity-result round trip, so the
 * honest signal is the package disappearing. Still-present
 * after the window means cancelled OR the dialog never
 * appeared — indistinguishable from here, and reported as
 * such rather than guessed.
 */
internal object DikcizUninstallObservation {
    const val REMOVED = "uninstall_observed_removed"
    const val NOT_OBSERVED = "uninstall_not_observed"
    const val PENDING = "uninstall_observation_pending"
    const val WINDOW_MILLISECONDS = 120_000L
    const val POLL_MILLISECONDS = 500L

    fun classify(packagePresent: Boolean, elapsedMilliseconds: Long): String =
        when {
            !packagePresent -> REMOVED
            elapsedMilliseconds >= WINDOW_MILLISECONDS -> NOT_OBSERVED
            else -> PENDING
        }
}

/**
 * Accepts only Android identifier shapes. Force stop interpolates a package name into a
 * privileged shell command, so an unvalidated value would be a command-injection path.
 */
internal object DikcizAppIdentifiers {
    fun parseComponent(value: String, maximumCharacters: Int): ComponentName? {
        if (value.length > maximumCharacters) {
            return null
        }
        val component = ComponentName.unflattenFromString(value) ?: return null
        if (!isValidPackageName(component.packageName)) {
            return null
        }
        if (!CLASS_NAME_PATTERN.matches(component.className)) {
            return null
        }
        return component
    }

    fun isValidPackageName(value: String): Boolean = PACKAGE_NAME_PATTERN.matches(value)

    private val PACKAGE_NAME_PATTERN = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*$")
    private val CLASS_NAME_PATTERN = Regex("^[A-Za-z][A-Za-z0-9_$]*(\\.[A-Za-z0-9_$]+)*$")
}

/**
 * Runs one launcher app action and reports a finite outcome. Force stop is the only
 * privileged path: it prefers the Shizuku shell bridge when ready, else root, and
 * never falls back to the app shell when neither is available.
 */
internal class DikcizAppActionRunner(
    private val context: Context,
    private val packageManager: PackageManager,
    private val logger: DikcizLogger,
    private val privilegedShell: DikcizPrivilegedShell,
    private val launchComponent: (ComponentName) -> Boolean,
    private val addShortcut: (DikcizLaunchableApp) -> Boolean,
) {
    fun run(
        action: DikcizAppActionType,
        application: DikcizLaunchableApp,
        actor: DikcizActor? = null,
    ): DikcizAppActionResult {
        val component = application.component
        logger.debug(
            EVENT_APP_ACTION_REQUESTED,
            mapOf(
                FIELD_ACTION to action.persistedValue,
                FIELD_COMPONENT_PACKAGE to component.packageName,
            ),
        )
        val outcome = when (action) {
            DikcizAppActionType.Launch -> runLaunch(component)
            DikcizAppActionType.AddShortcut -> runAddShortcut(application)
            DikcizAppActionType.AppInfo -> runAppInfo(component.packageName)
            DikcizAppActionType.Uninstall -> runUninstall(component.packageName)
            DikcizAppActionType.ForceStop -> return runForceStop(
                component = component,
                backend = resolveForceStopBackendForCommand(),
                actor = actor,
            )
        }
        // R3-1: the session-end hook is inside
        // startAndroidActivity, on accepted start before
        // awaitOutcome (see DikcizAppActionSession) — not
        // keyed on the outcome reported here. ForceStop
        // starts no activity; Launch/AddShortcut start
        // nothing through that path.
        return report(DikcizAppActionResult(action, component, outcome))
    }

    /**
     * Never probes `su` while the Root gate is off (D29-9, I-10);
     * while Root is on, uses the per-process cached probe result.
     */
    fun isRootAvailable(): Boolean {
        DikcizRootGate.attach(context)
        return DikcizRootGate.isRootAvailableCached(privilegedShell)
    }

    fun isShizukuReady(): Boolean =
        DikcizShizukuClient.status(context).ready

    /** Backend force-stop would use right now for menu/descriptor display, or null. Never starts su while Root is off. */
    fun forceStopBackend(): String? = when {
        isShizukuReady() -> BACKEND_SHIZUKU
        isRootAvailable() -> BACKEND_ROOT
        else -> null
    }

    /**
     * Single-backend resolution for force-stop execution (V-20):
     * Shizuku when ready, else Root. No fall-through; the chosen
     * backend's gate is then enforced unconditionally.
     */
    fun resolveForceStopBackendForCommand(): String =
        if (isShizukuReady()) BACKEND_SHIZUKU else BACKEND_ROOT

    fun isForceStopAvailable(): Boolean = forceStopBackend() != null

    private fun runLaunch(component: ComponentName): String {
        if (!launchComponent(component)) {
            return DikcizAppActionOutcome.TARGET_UNAVAILABLE
        }
        return DikcizAppActionOutcome.LAUNCH_REQUESTED
    }

    private fun runAddShortcut(application: DikcizLaunchableApp): String {
        if (!addShortcut(application)) {
            return DikcizAppActionOutcome.SHORTCUT_REJECTED
        }
        return DikcizAppActionOutcome.SHORTCUT_ADDED
    }

    private fun runAppInfo(packageName: String): String {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(packageUri(packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return when (val outcome = startAndroidActivity(intent)) {
            DikcizActivityLaunches.LAUNCHED -> DikcizAppActionOutcome.APP_INFO_OPENED
            DikcizActivityLaunches.REQUESTED -> DikcizAppActionOutcome.APP_INFO_REQUESTED
            else -> outcome
        }
    }

    private fun runUninstall(packageName: String): String {
        if (!isUninstallable(packageName)) {
            return DikcizAppActionOutcome.UNINSTALL_NOT_PERMITTED
        }
        val intent = Intent(Intent.ACTION_DELETE)
            .setData(packageUri(packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (startAndroidActivity(intent) == DikcizAppActionOutcome.ANDROID_REJECTED) {
            return DikcizAppActionOutcome.ANDROID_REJECTED
        }
        watchUninstallOutcome(packageName)
        return DikcizAppActionOutcome.UNINSTALL_REQUESTED
    }

    /**
     * Poll for the package actually disappearing and report
     * the observed result (log + toast). Dispatch is not
     * proof: if the package is still there after the window,
     * say so plainly instead of the old success toast.
     */
    private fun watchUninstallOutcome(packageName: String) {
        val label = runCatching {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(
                    packageName, NO_PACKAGE_FLAGS,
                ),
            ).toString()
        }.getOrDefault(packageName)
        val thread = Thread({
            val startedAt = System.currentTimeMillis()
            while (true) {
                val present = try {
                    packageManager.getApplicationInfo(
                        packageName, NO_PACKAGE_FLAGS,
                    )
                    true
                    // detekt: NameNotFoundException is the normal signal that uninstall completed.
                } catch (_: PackageManager.NameNotFoundException) {
                    false
                }
                val elapsed = System.currentTimeMillis() - startedAt
                when (
                    DikcizUninstallObservation.classify(present, elapsed)
                ) {
                    DikcizUninstallObservation.REMOVED -> {
                        logger.info(
                            EVENT_UNINSTALL_OBSERVED,
                            mapOf(
                                FIELD_COMPONENT_PACKAGE to packageName,
                                FIELD_OUTCOME to
                                    DikcizUninstallObservation.REMOVED,
                            ),
                        )
                        toastOnMain("$label uninstalled.")
                        return@Thread
                    }
                    DikcizUninstallObservation.NOT_OBSERVED -> {
                        logger.warn(
                            EVENT_UNINSTALL_OBSERVED,
                            mapOf(
                                FIELD_COMPONENT_PACKAGE to packageName,
                                FIELD_OUTCOME to
                                    DikcizUninstallObservation
                                        .NOT_OBSERVED,
                            ),
                        )
                        toastOnMain(
                            "$label is still installed; the " +
                                "uninstall was cancelled or " +
                                "Android never showed its " +
                                "confirmation.",
                        )
                        return@Thread
                    }
                    else -> Thread.sleep(
                        DikcizUninstallObservation.POLL_MILLISECONDS,
                    )
                }
            }
        }, "dikciz-uninstall-watch")
        thread.isDaemon = true
        thread.start()
    }

    private fun toastOnMain(message: String) {
        Handler(Looper.getMainLooper()).post {
            DikcizMessages.show(context, message, long = true)
        }
    }

    fun runForceStop(
        component: ComponentName,
        backend: String,
        actor: DikcizActor? = null,
    ): DikcizAppActionResult {
        val action = DikcizAppActionType.ForceStop
        val packageName = component.packageName
        if (!DikcizAppIdentifiers.isValidPackageName(packageName)) {
            return report(
                DikcizAppActionResult(action, component, DikcizAppActionOutcome.TARGET_UNAVAILABLE),
            )
        }
        // D29-9 (V-20): enforce the resolved backend's gate BEFORE
        // touching the backend, with zero fall-through.
        when (backend) {
            BACKEND_SHIZUKU -> {
                DikcizPrivileged.attach(context)
                DikcizPrivileged.requireShizuku(actor)
            }
            BACKEND_ROOT -> {
                DikcizRootGate.attach(context)
                DikcizRootGate.requireRoot(actor)
            }
            else -> return report(
                DikcizAppActionResult(action, component, DikcizAppActionOutcome.ROOT_UNAVAILABLE),
            )
        }
        val shellResult = try {
            if (backend == BACKEND_SHIZUKU) {
                DikcizShizukuClient.runShell(
                    context,
                    FORCE_STOP_COMMAND_PREFIX + packageName,
                    DikcizPrivilegedShell
                        .DEFAULT_SHELL_TIMEOUT_MILLISECONDS,
                    DikcizPrivilegedShell.DEFAULT_SHELL_OUTPUT_BYTES,
                )
            } else {
                privilegedShell.run(
                    FORCE_STOP_COMMAND_PREFIX + packageName,
                    useRoot = true,
                    executionContext = DikcizShellExecutionContext(
                        actor = actor,
                        commandType = DikcizAutomationControlPlane.TYPE_APP_ACTION,
                        gateCheck = { DikcizRootGate.requireRoot(actor) },
                        wrapProcessGroup = true,
                    ),
                )
            }
        } catch (ignored: IOException) {
            logger.warn(
                EVENT_APP_ACTION_REJECTED,
                mapOf(
                    FIELD_ACTION to action.persistedValue,
                    FIELD_COMPONENT_PACKAGE to packageName,
                    FIELD_REASON to REASON_ROOT_SHELL_UNREACHABLE,
                ),
            )
            return report(
                DikcizAppActionResult(
                    action, component,
                    DikcizAppActionOutcome.ROOT_UNAVAILABLE,
                    backend = backend,
                ),
            )
        } catch (exception: DikcizAutomationRequestException) {
            if (exception.code in GATE_REFUSAL_CODES) throw exception
            logger.warn(
                EVENT_APP_ACTION_REJECTED,
                mapOf(
                    FIELD_ACTION to action.persistedValue,
                    FIELD_COMPONENT_PACKAGE to packageName,
                    FIELD_REASON to exception.code,
                ),
            )
            return report(
                DikcizAppActionResult(
                    action, component,
                    DikcizAppActionOutcome.FORCE_STOP_FAILED,
                    backend = backend,
                ),
            )
        }
        val outcome = if (shellResult.exitCode == DikcizPrivilegedShell.SHELL_EXIT_CODE_SUCCESS) {
            DikcizAppActionOutcome.FORCE_STOPPED
        } else {
            DikcizAppActionOutcome.FORCE_STOP_FAILED
        }
        return report(
            DikcizAppActionResult(
                action, component, outcome,
                exitCode = shellResult.exitCode, backend = backend,
            ),
        )
    }

    private fun isUninstallable(packageName: String): Boolean {
        val applicationInfo = try {
            packageManager.getApplicationInfo(packageName, NO_PACKAGE_FLAGS)
        } catch (_: PackageManager.NameNotFoundException) {
            return false
        }
        val isSystemApp = (applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != NO_PACKAGE_FLAGS
        val isUpdatedSystemApp =
            (applicationInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != NO_PACKAGE_FLAGS
        return !isSystemApp || isUpdatedSystemApp
    }

    /**
     * AppInfo/Uninstall only. R3-1: notify on accepted
     * start — after DikcizActivityLaunches.start returns
     * without throwing, before awaitOutcome's observation
     * wait — so every accepted outcome ends the session,
     * including the pass-through launch_unverified /
     * launch_not_observed / device_locked. Rejected
     * starts throw and notify nothing.
     */
    private fun startAndroidActivity(intent: Intent): String {
        return try {
            val launch = DikcizAppActionSession
                .notifyOnAcceptedStart {
                    DikcizActivityLaunches.start(
                        context, intent, logger,
                    )
                }
            launch.awaitOutcome()
        } catch (exception: ActivityNotFoundException) {
            logger.warn(
                EVENT_APP_ACTION_REJECTED,
                mapOf(
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                    FIELD_REASON to REASON_ANDROID_ACTIVITY_UNAVAILABLE,
                ),
            )
            DikcizAppActionOutcome.ANDROID_REJECTED
        } catch (exception: SecurityException) {
            logger.warn(
                EVENT_APP_ACTION_REJECTED,
                mapOf(
                    FIELD_ERROR_CLASS to exception::class.java.simpleName,
                    FIELD_REASON to REASON_ANDROID_DENIED,
                ),
            )
            DikcizAppActionOutcome.ANDROID_REJECTED
        }
    }

    private fun packageUri(packageName: String): Uri {
        return Uri.fromParts(PACKAGE_URI_SCHEME, packageName, null)
    }

    private fun report(result: DikcizAppActionResult): DikcizAppActionResult {
        val fields = mutableMapOf<String, Any>(
            FIELD_ACTION to result.action.persistedValue,
            FIELD_COMPONENT_PACKAGE to result.component.packageName,
            FIELD_OUTCOME to result.outcome,
        )
        result.exitCode?.let { exitCode -> fields[FIELD_EXIT_CODE] = exitCode }
        result.backend?.let { backend -> fields[FIELD_BACKEND] = backend }
        if (result.isSuccessful) {
            logger.info(EVENT_APP_ACTION_COMPLETED, fields)
        } else {
            logger.warn(EVENT_APP_ACTION_COMPLETED, fields)
        }
        return result
    }

    companion object {
        const val BACKEND_SHIZUKU = "shizuku"
        const val BACKEND_ROOT = "root"
        private val GATE_REFUSAL_CODES = setOf(
            DikcizRootGate.ERROR_DISABLED,
            DikcizRootGate.ERROR_SUSPENDED,
            DikcizRootGate.ERROR_CORRUPT,
            DikcizPrivileged.ERROR_DISABLED,
            DikcizPrivileged.ERROR_SUSPENDED,
            DikcizPrivileged.ERROR_CORRUPT,
        )
        private const val EVENT_APP_ACTION_COMPLETED = "app_action_completed"
        const val EVENT_UNINSTALL_OBSERVED = "uninstall_observed"
        const val EVENT_APP_ACTION_REJECTED = "app_action_rejected"
        const val EVENT_APP_ACTION_REQUESTED = "app_action_requested"
        const val FIELD_ACTION = "action"
        const val FIELD_BACKEND = "backend"
        const val FIELD_COMPONENT_PACKAGE = "component_package"
        const val FIELD_ERROR_CLASS = "error_class"
        const val FIELD_EXIT_CODE = "exit_code"
        const val FIELD_OUTCOME = "outcome"
        const val FIELD_REASON = "reason"
        const val FORCE_STOP_COMMAND_PREFIX = "am force-stop "
        const val NO_PACKAGE_FLAGS = 0
        const val PACKAGE_URI_SCHEME = "package"
        const val REASON_ANDROID_ACTIVITY_UNAVAILABLE = "android_activity_unavailable"
        const val REASON_ANDROID_DENIED = "android_denied"
        const val REASON_ROOT_SHELL_UNREACHABLE = "root_shell_unreachable"
    }
}
