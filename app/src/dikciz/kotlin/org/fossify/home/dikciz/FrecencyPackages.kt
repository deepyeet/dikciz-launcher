package org.fossify.home.dikciz

import android.content.Context

/**
 * C1: the one list of Frecency's own package names.
 *
 * Both the current packages and the future packages (the move
 * release, io.github.deepyeet.frecency) are listed, because the
 * last release of the old app and the first release of the new
 * app are installed side by side during the trial week: each
 * must recognise the other as itself for self-protection
 * (refused automation targets, own content authorities, backup
 * contents), not as an unrelated third-party app.
 *
 * New code never writes a package name out; it asks here.
 * Intent action and extra names that merely begin with the
 * current package name keep their old prefix: they are wire
 * names other apps already send, not package identity, and the
 * source check in FrecencyPackagesTest allows exactly that
 * shape (prefix followed by an uppercase suffix).
 */
internal object FrecencyPackages {
    const val CURRENT = "eu.psyb0t.dikciz.launcher"
    const val CURRENT_DEBUG = "eu.psyb0t.dikciz.launcher.debug"
    const val FUTURE = "io.github.deepyeet.frecency"
    const val FUTURE_DEBUG = "io.github.deepyeet.frecency.debug"

    /** Every package that is Frecency itself, current first. */
    val ALL: List<String> = listOf(
        CURRENT,
        CURRENT_DEBUG,
        FUTURE,
        FUTURE_DEBUG,
    )

    val ALL_SET: Set<String> = ALL.toSet()

    /** Exact match against the whole list; never a prefix. */
    fun isOwn(packageName: String?): Boolean =
        packageName != null && packageName in ALL_SET

    /**
     * The running package, for labelling what this install
     * produced (a backup's source). With no context this fails
     * instead of guessing a name: a guessed source package is
     * exactly the silent mislabelling the move must not have.
     * Tests state their source through the existing override.
     */
    fun running(context: Context?): String =
        context?.packageName
            ?: error("no context: the running package is unknown")
}
