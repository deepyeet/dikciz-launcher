package org.fossify.home.dikciz

import org.fossify.commons.FossifyApp

/**
 * Process entry point for every component (home, services,
 * receivers, custom apps, alarms): policy and private-state
 * protection attach here, before any component can dispatch a
 * command, so no entry path runs with policy unattached.
 * Evaluation additionally fails closed when unattached.
 */
internal open class DikcizApplication : FossifyApp() {
    override fun onCreate() {
        // PL-8: where the home is and whether Power mode is on are decided before anything here can write private
        // data, so what is found on disk was left by an earlier build and nothing else.
        runCatching { DikcizInstallState.record(this) }
        DikcizPowerMode.attach(this)
        DikcizPairingSwitch.attach(this)
        DikcizWebWidgetContext.attach(this)
        super.onCreate()
        // P1-T4: crash capture + crash-loop guard install FIRST,
        // before any subsystem attach can crash. Both write only
        // to app-private filesDir/logs + crash-loop-state.json, so
        // they need zero storage permission and zero storage-mode
        // resolution. Later installs (logger/config store) refresh
        // the primary log directory to shared storage, keeping the
        // private directory as fallback.
        runCatching {
            val info = packageManager.getPackageInfo(packageName, 0)
            val versionCode = if (android.os.Build.VERSION.SDK_INT >=
                android.os.Build.VERSION_CODES.P
            ) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            DikcizCrashLoopGuard.attach(
                filesDir,
                versionCode,
                info.lastUpdateTime,
            )
        }
        DikcizCrashHandler.install(
            java.io.File(filesDir, "logs"),
            java.io.File(filesDir, "logs"),
        )
        DikcizFileCommands.attach(this)
        DikcizBackups.attach(this)
        DikcizPolicy.attach(this)
        // T6 bridges: private state fails closed when corrupt;
        // share inbox expiry/orphan sweep at startup.
        DikcizBridges.attach(this)
        DikcizTaskerProxy.attach(this)
        // T7 privileged bridges: private gates/policy/enrolment
        // fail closed when corrupt, before any component runs.
        DikcizPrivileged.attach(this)
        // D29-9 phone-only Root gate: separate private file,
        // fails closed when off or damaged before any dispatch.
        DikcizRootGate.attach(this)
        // T8 data surface: enrolment/consent/roots/triggers are
        // private state, fail closed when corrupt, before any
        // component can query a provider or projection.
        DikcizDataSurface.attach(this)
        // T3-1 process-scoped control-plane runtime: lazy state
        // only (auth/ports/supervisor/restart callback). It never
        // starts listeners or tsnet at process entry, so receiver
        // and alarm entries stay silent; the home activity or the
        // keepalive service starts it after their re-checks.
        DikcizControlPlaneRuntime.init(this)
        runCatching { DikcizShareInbox.sweep(this) }
    }
}
