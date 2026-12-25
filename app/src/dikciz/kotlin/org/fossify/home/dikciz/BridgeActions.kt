package org.fossify.home.dikciz

// Bridge, gate and data surface acts behind the settings pages,
// moved out of DikcizHomeActivity (PL-7: settings code lives in
// its own files). Same owner-UI actors and the same commands.

import android.content.Intent
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject

internal fun DikcizHomeActivity.bridgesUpdateFromUi(patch: JSONObject): JSONObject? =
    runCatching {
        DikcizBridgeCommands.execute(
            applicationContext,
            DikcizBridges.TYPE_UPDATE,
            JSONObject().put("patch", patch),
            DikcizActor.ownerUi("bridges"),
        )
    }.onFailure { exception ->
        DikcizMessages.show(
            this,
            DikcizUserErrors.message(resources, exception, getString(R.string.dikciz_bridges_update_failed)),
            long = true,
        )
    }.getOrNull()

internal fun DikcizHomeActivity.privilegedUpdateFromUi(patch: JSONObject): JSONObject? =
    runCatching {
        DikcizPrivilegedCommands.execute(
            applicationContext,
            DikcizPrivileged.TYPE_UPDATE,
            JSONObject().put("patch", patch),
            DikcizActor.ownerUi("privileged"),
        )
    }.onFailure { exception ->
        DikcizMessages.show(
            this,
            DikcizUserErrors.message(resources, exception, getString(R.string.dikciz_gate_update_failed)),
            long = true,
        )
    }.getOrNull()

internal fun DikcizHomeActivity.dataSurfaceUpdateFromUi(
    patch: JSONObject,
    expectedRevision: String? = null,
): JSONObject? =
    runCatching {
        DikcizDataSurfaceCommands.execute(
            applicationContext,
            DikcizDataSurface.TYPE_UPDATE,
            JSONObject().put("patch", patch).apply {
                // CAS against the state this page rendered: a
                // change since then conflicts instead of being
                // clobbered by a stale full-list patch.
                expectedRevision?.takeIf { it.isNotEmpty() }
                    ?.let { put("expectedRevision", it) }
            },
            DikcizActor.ownerUi("dataSurface"),
        )
    }.onFailure { exception ->
        DikcizMessages.show(
            this,
            DikcizUserErrors.message(resources, exception, getString(R.string.dikciz_data_update_failed)),
            long = true,
        )
    }.getOrNull()

/** App label for a package, falling back to the package. */
internal fun DikcizHomeActivity.appLabelForPackage(packageName: String): String =
    runCatching {
        packageManager.getApplicationLabel(
            packageManager.getApplicationInfo(packageName, 0),
        ).toString()
    }.getOrDefault(packageName)

/**
 * Live facts for the bridge UX model: bridge state plus
 * Android installation/permission checks. Installation is
 * "visible to Frecency" (package-visibility rules apply),
 * stated as such in the checklist wording.
 */
internal fun DikcizHomeActivity.bridgeUxInput(
    state: JSONObject,
    shareInboxCount: Int,
): DikcizBridgeUx.Input {
    fun installed(packageName: String): Boolean =
        DikcizBridgeCommands.packageInfo(
            applicationContext, packageName,
        ) != null
    fun granted(permission: String): Boolean =
        checkSelfPermission(permission) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    fun strings(array: JSONArray?): List<String> =
        if (array == null) {
            emptyList()
        } else {
            (0 until array.length()).map { array.optString(it) }
                .filter { it.isNotEmpty() }
        }
    val termux = state.optJSONObject("termux") ?: JSONObject()
    val tasker = state.optJSONObject("tasker") ?: JSONObject()
    val muse = state.optJSONObject("muse") ?: JSONObject()
    val share = state.optJSONObject("share") ?: JSONObject()
    val destinations = share.optJSONArray("destinations")
    val destinationLabels = if (destinations == null) {
        emptyList()
    } else {
        (0 until destinations.length()).mapNotNull { index ->
            destinations.optJSONObject(index)
                ?.optString("label")?.takeIf { it.isNotEmpty() }
        }
    }
    val termuxApi =
        DikcizBridgeCommands.termuxApiInfo(applicationContext)
    return DikcizBridgeUx.Input(
        corrupt = state.optBoolean("corrupt"),
        termuxEnabled = termux.optBoolean("enabled"),
        termuxInstalled = installed(DikcizBridges.TERMUX_PACKAGE),
        termuxPermissionGranted =
            granted(DikcizBridges.TERMUX_PERMISSION),
        termuxRunCommandApiAvailable =
            termuxApi.runCommandApiAvailable,
        termuxVariant = termuxApi.variant,
        termuxApiDetail = termuxApi.detail,
        termuxRoots = strings(termux.optJSONArray("allowedRoots")),
        taskerEnabled = tasker.optBoolean("enabled"),
        taskerInstalled =
            DikcizBridgeCommands.installedTaskerPackage(
                applicationContext,
            ) != null,
        taskerPermissionGranted =
            granted(DikcizBridges.TASKER_PERMISSION),
        taskerLegacyAllowedTasks =
            strings(tasker.optJSONArray("legacyAllowedTasks")),
        taskerLegacyInboundEnabled =
            tasker.optBoolean("legacyInboundEnabled"),
        taskerLastRun = tasker.optJSONObject("lastRun")
            ?.let { last ->
                "\"" + last.optString("taskName") +
                    "\" " + last.optString("outcome")
            } ?: "",
        taskerProxyConfigured = tasker
            .optJSONObject("proxy")
            ?.optBoolean("configured") ?: false,
        taskerProxyState = tasker.optJSONObject("proxy")
            ?.optString("lastProbeState")
            ?.ifEmpty { "unprobed" } ?: "not_configured",
        taskerWriteEnabled =
            tasker.optBoolean("writeEnabled"),
        taskerWritePrefix =
            tasker.optString("writePrefix")
                .ifEmpty {
                    DikcizBridges
                        .DEFAULT_TASKER_WRITE_PREFIX
                },
        museEnabled = muse.optBoolean("enabled"),
        museInstalled = installed(DikcizBridges.MUSE_PACKAGE),
        museLaunchable = packageManager
            .getLaunchIntentForPackage(
                DikcizBridges.MUSE_PACKAGE,
            ) != null,
        museShareHandler = DikcizBridgeCommands.museHandlers(
            applicationContext, Intent.ACTION_SEND,
        ).isNotEmpty(),
        shareEnabled = share.optBoolean("enabled"),
        shareDestinationLabels = destinationLabels,
        shareInboxCount = shareInboxCount,
    )
}

/** Re-render the bridges page with one bridge's result line. */
private fun DikcizHomeActivity.bridgeResult(bridge: String, text: String) {
    showBridgesSettings(
        settingsBack = SettingsBack.Keep,
        testResult = text,
        resultBridge = bridge,
    )
}

internal fun DikcizHomeActivity.runTaskerTestTask(taskName: String) {
    val result = runCatching {
        DikcizBridgeCommands.execute(
            applicationContext,
            DikcizBridges.TYPE_TASKER_RUN,
            JSONObject().put("taskName", taskName),
            DikcizActor.ownerUi("bridges"),
        )
    }
    bridgeResult(
        DikcizBridges.BRIDGE_TASKER,
        DikcizBridgeUx.testResultText(
            resources,
            DikcizBridgeUx.TestAction.TaskerRun,
            result.getOrNull(),
            result.exceptionOrNull()?.let {
                DikcizUserErrors.message(resources, it, getString(R.string.dikciz_bridge_tasker_failed))
            },
        ),
    )
}

// ---- Tasker proxy setup + write gate (phone-only) ----------
// Pairing/rotation/forget are owner-UI acts only; no MCP tool
// can pair, rotate, reveal or forget the proxy token.

internal fun DikcizHomeActivity.exportTaskerProxyProject() {
    val result = runCatching {
        val bytes = assets.open(DikcizTaskerProxy.ASSET_PATH)
            .use { it.readBytes() }
        val target = java.io.File(
            "/storage/emulated/0/Download/TaskerMCP.prj.xml",
        )
        target.parentFile?.mkdirs()
        target.writeBytes(bytes)
        getString(R.string.dikciz_tasker_export_done, bytes.size, target.path)
    }
    bridgeResult(
        DikcizBridges.BRIDGE_TASKER,
        result.getOrElse {
            getString(
                R.string.dikciz_tasker_export_failed,
                DikcizUserErrors.message(resources, it, getString(R.string.dikciz_tasker_export_no_write)),
            )
        },
    )
}

internal fun DikcizHomeActivity.testTaskerProxy() {
    taskerProxyAsync(getString(R.string.dikciz_tasker_testing)) {
        val probe = DikcizTaskerProxy.probe(force = true)
        if (probe.state != "up") {
            getString(R.string.dikciz_tasker_proxy_state, probe.state, probe.detail)
        } else {
            val list = DikcizBridgeCommands.execute(
                applicationContext,
                DikcizBridges.TYPE_TASKER_LIST,
                JSONObject(),
                DikcizActor.ownerUi("bridges"),
            )
            val counts = list.optJSONObject("counts")
            getString(
                R.string.dikciz_tasker_proxy_up,
                probe.projectVersion ?: getString(R.string.dikciz_test_state_unknown),
                counts?.optInt("tasks") ?: 0,
                counts?.optInt("profiles") ?: 0,
                counts?.optInt("projects") ?: 0,
                list.optString("sharedBackupFile"),
            )
        }
    }
}

internal fun DikcizHomeActivity.rotateTaskerProxyToken() {
    taskerProxyAsync(getString(R.string.dikciz_tasker_rotating)) {
        DikcizTaskerProxy.rotate()
        getString(R.string.dikciz_tasker_rotated)
    }
}

/** The stored copy only; the caller re-renders the page. */
internal fun DikcizHomeActivity.forgetTaskerProxyToken() {
    DikcizTaskerProxy.forget()
    DikcizMessages.show(this, getString(R.string.dikciz_tasker_forgot), long = true)
}

internal fun DikcizHomeActivity.taskerProxyAsync(
    running: String,
    work: () -> String,
) {
    DikcizTaskerProxy.attach(applicationContext)
    bridgeResult(DikcizBridges.BRIDGE_TASKER, running)
    Thread {
        val text = runCatching { work() }.getOrElse {
            DikcizUserErrors.message(resources, it, getString(R.string.dikciz_tasker_proxy_failed))
        }
        mainHandler.post {
            if (!isFinishing && !isDestroyed) {
                bridgeResult(DikcizBridges.BRIDGE_TASKER, text)
            }
        }
    }.apply {
        name = "frecency-tasker-proxy"
        isDaemon = true
    }.start()
}

/**
 * Ask Android for a bridge permission (Termux RUN_COMMAND /
 * Tasker run-tasks). These permissions belong to the other
 * app and Android may not list them anywhere in Settings;
 * the runtime prompt is the grant route, and the page text
 * states plainly when Frecency cannot grant it.
 */
internal fun DikcizHomeActivity.requestBridgePermission(
    permission: String,
    requestCode: Int,
) {
    // Never request a permission the installed Termux build does
    // not define (Google Play build): Android shows no dialog and
    // there is no toggle to find.
    if (permission == DikcizBridges.TERMUX_PERMISSION) {
        val api = DikcizBridgeCommands
            .termuxApiInfo(applicationContext)
        if (!api.runCommandApiAvailable) {
            DikcizMessages.show(this, api.detail, long = true)
            showBridgesSettings(settingsBack = SettingsBack.Keep)
            return
        }
    }
    if (checkSelfPermission(permission) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
    ) {
        showBridgesSettings(settingsBack = SettingsBack.Keep)
        return
    }
    // Android silently swallows requestPermissions after a
    // permanent denial: no dialog, immediate denied result. That
    // was the Termux RUN_COMMAND dead end (2026-12-19): tapping
    // Grant appeared to do nothing. Detect it and deep-link to
    // app settings with the reason stated.
    if (DikcizPermissionUx.grantState(this, permission) ==
        DikcizPermissionUx.GrantState.PermanentlyDenied
    ) {
        activeDialog?.dismiss()
        DikcizMessages.show(
            this,
            getString(R.string.dikciz_permission_never_asks, permission),
            long = true,
        )
        openAutomationAppSettings()
        return
    }
    DikcizPermissionUx.markRequested(this, permission)
    activeDialog?.dismiss()
    requestPermissions(arrayOf(permission), requestCode)
}
