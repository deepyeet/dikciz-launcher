package org.fossify.home.dikciz

import android.content.ActivityNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * A plain-language failure for the owner: what happened, plus the
 * next action when one exists. Raw exception messages never reach
 * a toast or status line directly — they carry paths, JSON and
 * class names that read as plumbing, not as an explanation.
 */
internal data class DikcizUserError(
    val message: String,
    val action: String? = null,
) {
    /** One-line rendering for toasts and status labels. */
    fun render(): String = if (action == null) message else "$message $action"
}

/**
 * Maps a failure to [DikcizUserError]. Authored, user-facing
 * exception types ([HomeConfigException],
 * [DikcizAutomationRequestException]) keep their message — those
 * strings are written for the owner at the throw site. Everything
 * else is classified by type, with [fallback] naming the operation
 * that failed ("Policy update failed").
 */
/**
 * Two-layer error (P1-T3/T4): a plain headline and next step for
 * the user surface, with the raw technical detail kept separate
 * behind an expandable "Technical details" affordance. Raw
 * exception text (paths, JSON, class names) only ever appears in
 * [technicalDetail], never in [headline]/[nextStep].
 */
internal data class UserErrorMessage(
    val headline: String,
    val nextStep: String,
    val technicalDetail: String,
)

internal object DikcizUserErrors {
    fun twoLayer(error: Throwable?, fallback: String): UserErrorMessage {
        val technical = when {
            error == null -> fallback
            error.message.isNullOrBlank() -> error::class.java.name
            else -> error::class.java.simpleName + ": " + error.message
        }
        return when (error) {
            is HomeConfigException -> UserErrorMessage(
                headline = "Frecency could not load your home configuration.",
                nextStep = "Fix the configuration file, restore a backup, " +
                    "or start in Safe Mode. Frecency reloads automatically " +
                    "when the file changes.",
                technicalDetail = technical,
            )
            is SecurityException -> UserErrorMessage(
                headline = "$fallback: Android denied the permission this needs.",
                nextStep = "Grant it in Android Settings, then try again.",
                technicalDetail = technical,
            )
            is IOException -> UserErrorMessage(
                headline = "$fallback: storage or network I/O failed.",
                nextStep = "Check free space and the connection, then try again.",
                technicalDetail = technical,
            )
            else -> UserErrorMessage(
                headline = if (fallback.endsWith(".")) fallback else "$fallback.",
                nextStep = "Try again; if it persists, copy diagnostics " +
                    "and share them with the report.",
                technicalDetail = technical,
            )
        }
    }

    fun map(error: Throwable?, fallback: String): DikcizUserError {
        if (error == null) return DikcizUserError(fallback)
        return when (error) {
            is HomeConfigException, is DikcizAutomationRequestException,
            is DikcizUndoException ->
                DikcizUserError(
                    error.message?.takeIf { it.isNotBlank() } ?: fallback,
                )
            is ActivityNotFoundException -> DikcizUserError(
                "$fallback: that screen is not available on this device.",
            )
            is SecurityException -> DikcizUserError(
                "$fallback: Android denied the permission this needs.",
                "Grant it in Android Settings, then try again.",
            )
            is UnknownHostException -> DikcizUserError(
                "$fallback: the network name could not be resolved.",
                "Check the connection, then try again.",
            )
            is SocketTimeoutException -> DikcizUserError(
                "$fallback: the operation timed out.",
                "Try again; if it keeps timing out, check Diagnostics.",
            )
            is IOException -> DikcizUserError(
                "$fallback: storage or network I/O failed.",
                "Check free space and the connection, then try again.",
            )
            is IllegalArgumentException, is IllegalStateException ->
                DikcizUserError(
                    "$fallback: the current state does not allow this.",
                    "Reopen this screen and try again; if it persists, "
                    + "copy a bundle from Diagnostics.",
                )
            else -> DikcizUserError(
                "$fallback.",
                "Try again; if it persists, copy a bundle from Diagnostics.",
            )
        }
    }

    /** Convenience for toast/status sites: mapped one-liner. */
    fun message(error: Throwable?, fallback: String): String =
        map(error, fallback).render()
}
