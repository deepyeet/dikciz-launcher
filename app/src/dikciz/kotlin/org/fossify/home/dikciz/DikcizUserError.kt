package org.fossify.home.dikciz

import android.content.ActivityNotFoundException
import android.content.res.Resources
import org.fossify.home.R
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
    fun twoLayer(resources: Resources, error: Throwable?, fallback: String): UserErrorMessage {
        val technical = when {
            error == null -> fallback
            error.message.isNullOrBlank() -> error::class.java.name
            else -> error::class.java.simpleName + ": " + error.message
        }
        fun layer(headline: String, next: Int) = UserErrorMessage(
            headline = headline,
            nextStep = resources.getString(next),
            technicalDetail = technical,
        )
        return when (error) {
            is HomeConfigException -> layer(
                resources.getString(R.string.dikciz_error_config_headline),
                R.string.dikciz_error_config_next,
            )
            is SecurityException -> layer(
                resources.getString(R.string.dikciz_error_denied, fallback),
                R.string.dikciz_error_denied_next,
            )
            is IOException -> layer(
                resources.getString(R.string.dikciz_error_io, fallback),
                R.string.dikciz_error_io_next,
            )
            else -> layer(
                sentence(resources, fallback),
                R.string.dikciz_error_diagnostics_next,
            )
        }
    }

    fun map(resources: Resources, error: Throwable?, fallback: String): DikcizUserError {
        if (error == null) return DikcizUserError(fallback)
        fun named(headline: Int, next: Int? = null) = DikcizUserError(
            resources.getString(headline, fallback),
            next?.let(resources::getString),
        )
        return when (error) {
            is HomeConfigException, is DikcizAutomationRequestException,
            is DikcizUndoException ->
                DikcizUserError(
                    error.message?.takeIf { it.isNotBlank() } ?: fallback,
                )
            is ActivityNotFoundException -> named(R.string.dikciz_error_no_screen)
            is SecurityException ->
                named(R.string.dikciz_error_denied, R.string.dikciz_error_denied_next)
            is UnknownHostException -> named(
                R.string.dikciz_error_unknown_host,
                R.string.dikciz_error_unknown_host_next,
            )
            is SocketTimeoutException ->
                named(R.string.dikciz_error_timeout, R.string.dikciz_error_timeout_next)
            is IOException -> named(R.string.dikciz_error_io, R.string.dikciz_error_io_next)
            is IllegalArgumentException, is IllegalStateException ->
                named(R.string.dikciz_error_state, R.string.dikciz_error_state_next)
            else -> DikcizUserError(
                sentence(resources, fallback),
                resources.getString(R.string.dikciz_error_bundle_next),
            )
        }
    }

    private fun sentence(resources: Resources, fallback: String): String =
        if (fallback.endsWith(".")) {
            fallback
        } else {
            resources.getString(R.string.dikciz_error_sentence, fallback)
        }

    /** Convenience for toast/status sites: mapped one-liner. */
    fun message(resources: Resources, error: Throwable?, fallback: String): String =
        map(resources, error, fallback).render()
}
