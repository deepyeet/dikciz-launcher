package org.fossify.home.dikciz

import android.content.Context

/**
 * The one Power mode switch (PL-8 8.2). Off means no listening ports, no bridges and no automation running; the
 * settings, tokens and widgets stay. The value lives with the install state in private preferences, never in the
 * configuration or a backup. Every path that starts a listener, a service or an automated action asks here.
 *
 * Unattached (pure JVM tests) and unrecorded both mean on: that is what every earlier build did.
 */
internal object DikcizPowerMode {
    const val ERROR_OFF = "power_mode_off"
    const val OFF_MESSAGE = "Power mode is off. The owner turns it on in Frecency Settings, Power and automation."

    @Volatile
    private var application: Context? = null

    /** Bridge commands that only read or edit settings, or handle items already received, stay available. */
    val ALWAYS_ALLOWED_BRIDGE_TYPES = setOf(
        DikcizBridges.TYPE_GET,
        DikcizBridges.TYPE_UPDATE,
        DikcizBridges.TYPE_SHARE_INBOX_LIST,
        DikcizBridges.TYPE_SHARE_INBOX_MANAGE,
    )

    /** Command types that run code, act on the phone or talk to another app. */
    private val BLOCKED_TYPES: Set<String> by lazy {
        DikcizBridges.TYPES - ALWAYS_ALLOWED_BRIDGE_TYPES + setOf(
            DikcizTaskerPersist.TYPE,
            DikcizAutomationControlPlane.TYPE_SHELL,
            DikcizShellStreams.TYPE_START,
            DikcizShellSessions.TYPE_START,
            DikcizCommandJobs.TYPE_START,
            DikcizPrivileged.TYPE_ACCESSIBILITY_GESTURE,
            DikcizPrivileged.TYPE_ACCESSIBILITY_GLOBAL,
            DikcizPrivileged.TYPE_NOTIFICATIONS_IMPORTANT,
        )
    }

    fun attach(context: Context) {
        application = context.applicationContext ?: context
    }

    fun isOn(context: Context): Boolean = DikcizInstallState.powerOn(context)

    fun isOn(): Boolean = application?.let(::isOn) ?: true

    fun blocks(type: String): Boolean = type in BLOCKED_TYPES

    /** Refuses a command that needs Power mode, saying so. */
    fun requireAllows(type: String) {
        if (blocks(type) && !isOn()) refuse()
    }

    fun refuse(): Nothing = throw DikcizAutomationRequestException(ERROR_OFF, OFF_MESSAGE)

    /**
     * Records off first, then stops what runs. A process killed in between starts nothing afterwards, because every
     * start path reads the recorded value.
     */
    fun turnOff(context: Context) {
        DikcizInstallState.setPowerOn(context, false)
        stopRunning(context)
    }

    fun stopRunning(context: Context) {
        // R2: stop tracked shell/stream/session/job groups BEFORE shutting
        // down control-plane executors so worker interrupts cannot bypass
        // group cleanup.
        DikcizPrivilegedShell.stopAll()
        DikcizShellStreams.stopAll()
        DikcizShellSessions.stopAll()
        DikcizCommandJobs.cancelAll()
        DikcizControlPlaneRuntime.stopForPowerOff()
        DikcizAskMuse.cancel(context)
        DikcizAccessibilityDemandCoordinator.syncAsync(context)
    }

    /** The caller, a visible Home, then starts the listeners and syncs automation. */
    fun turnOn(context: Context) {
        DikcizInstallState.setPowerOn(context, true)
        DikcizAccessibilityDemandCoordinator.syncAsync(context)
    }
}
