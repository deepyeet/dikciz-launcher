package org.fossify.home.dikciz

import org.fossify.commons.FossifyApp

/**
 * Process entry point for every component (home, services,
 * receivers, custom apps, alarms): policy and private-state
 * protection attach here, before any component can dispatch a
 * command, so no entry path runs with policy unattached.
 * Evaluation additionally fails closed when unattached.
 */
internal class DikcizApplication : FossifyApp() {
    override fun onCreate() {
        super.onCreate()
        DikcizFileCommands.attach(this)
        DikcizBackups.attach(this)
        DikcizPolicy.attach(this)
        // T6 bridges: private state fails closed when corrupt;
        // share inbox expiry/orphan sweep at startup.
        DikcizBridges.attach(this)
        // T7 privileged bridges: private gates/policy/enrolment
        // fail closed when corrupt, before any component runs.
        DikcizPrivileged.attach(this)
        runCatching { DikcizShareInbox.sweep(this) }
    }
}
