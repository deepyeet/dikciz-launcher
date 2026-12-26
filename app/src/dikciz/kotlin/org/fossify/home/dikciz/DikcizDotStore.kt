package org.fossify.home.dikciz

import android.app.Notification

/** One copy of an app: the package in one profile (personal is serial 0, as in [AppTargetKey]). */
internal data class DikcizDotApp(val packageName: String, val userSerialNumber: Long)

internal val AppTargetKey.dotApp: DikcizDotApp
    get() = DikcizDotApp(packageName, userSerialNumber)

/**
 * PL-9.1: which app copies have a notification right now.
 *
 * Memory only, and only "this app: yes": no count, no key, no title, no text. Nothing here writes a file, a log line
 * or a backup, and no automation command reads it. A dead process forgets everything.
 */
internal object DikcizDotStore {
    @Volatile
    private var apps: Set<DikcizDotApp> = emptySet()

    fun has(app: DikcizDotApp): Boolean = app in apps

    fun isEmpty(): Boolean = apps.isEmpty()

    /** True when the answer changed for any app. */
    fun replace(next: Set<DikcizDotApp>): Boolean {
        if (next == apps) return false
        apps = next.toSet()
        return true
    }
}

/** A notification reduced to what decides a dot. Nothing of its content comes along. */
internal data class DikcizDotNotice(val app: DikcizDotApp, val flags: Int, val canShowBadge: Boolean)

/** Ongoing work and group headers are not news; a channel without dots gets none. */
private const val NO_DOT_FLAGS = Notification.FLAG_ONGOING_EVENT or
    Notification.FLAG_FOREGROUND_SERVICE or
    Notification.FLAG_GROUP_SUMMARY

internal fun dikcizDottedApps(notices: List<DikcizDotNotice>): Set<DikcizDotApp> =
    notices.filter { it.canShowBadge && it.flags and NO_DOT_FLAGS == 0 }.mapTo(HashSet()) { it.app }
