package org.fossify.home.dikciz

import android.content.res.Resources
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject

/**
 * Human summaries of status documents for settings surfaces.
 * The raw JSON stays available through diagnostics/automation;
 * the owner-facing label reads as sentences, not a document dump.
 * Pure JSONObject-in/String-out so the wording is unit-testable.
 */
internal object DikcizStatusSummary {
    private fun yesNo(resources: Resources, value: Boolean): String =
        resources.getString(if (value) R.string.dikciz_yes else R.string.dikciz_no)

    /** Tsnet node status (see DikcizTsnetNode.statusJson). */
    fun tsnet(resources: Resources, status: JSONObject): String {
        if (!status.optBoolean("compiledIn", true)) {
            return resources.getString(R.string.dikciz_tsnet_not_built)
        }
        return buildString {
            fun line(id: Int, value: String) {
                appendLine(resources.getString(id, value))
            }
            line(R.string.dikciz_tsnet_status_enabled, yesNo(resources, status.optBoolean("enabled")))
            line(R.string.dikciz_tsnet_status_enrolled, yesNo(resources, status.optBoolean("enrolled")))
            line(R.string.dikciz_tsnet_status_running, yesNo(resources, status.optBoolean("running")))
            status.optString("hostname").takeIf { it.isNotBlank() }?.let {
                line(R.string.dikciz_tsnet_status_hostname, it)
            }
            status.optString("fqdn").takeIf { it.isNotBlank() }?.let {
                line(R.string.dikciz_tsnet_status_address, it)
            }
            if (status.has("certReady")) {
                line(
                    R.string.dikciz_tsnet_status_certificate,
                    yesNo(resources, status.optBoolean("certReady")),
                )
            }
            status.optString("lastError").takeIf { it.isNotBlank() }?.let {
                line(R.string.dikciz_tsnet_status_error, it)
            }
        }.trimEnd()
    }

    /**
     * One line per widget consent: address, kind, and whether the
     * consent still matches the widget's current source. The
     * source hash itself is never shown.
     */
    fun consentLines(resources: Resources, consents: JSONArray): List<String> =
        (0 until consents.length()).mapNotNull { index ->
            val row = consents.optJSONObject(index) ?: return@mapNotNull null
            val address = row.optString("widgetAddress")
            val kind = row.optString("kind")
            if (address.isBlank() && kind.isBlank()) return@mapNotNull null
            val widget = address.ifBlank {
                resources.getString(R.string.dikciz_consent_unknown_widget)
            }
            val line = if (kind.isBlank()) {
                widget
            } else {
                resources.getString(R.string.dikciz_consent_line, widget, kind)
            }
            if (!row.has("current")) return@mapNotNull line
            resources.getString(
                if (row.optBoolean("current")) {
                    R.string.dikciz_consent_current
                } else {
                    R.string.dikciz_consent_stale
                },
                line,
            )
        }

    /** One line per sensor trigger definition/status row. */
    fun triggerLines(triggers: JSONArray): List<String> =
        (0 until triggers.length()).mapNotNull { index ->
            val row = triggers.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optString("id")
            if (id.isBlank()) return@mapNotNull null
            buildString {
                append(id)
                row.optString("kind").takeIf { it.isNotBlank() }?.let {
                    append(" — ").append(it)
                }
                append(
                    if (row.optBoolean("enabled")) " (enabled)" else " (disabled)",
                )
                if (row.has("enterThreshold") || row.has("exitThreshold")) {
                    append(": ")
                    append(row.optString("mode").ifBlank { "above" })
                    append(" enter ").append(row.optDouble("enterThreshold"))
                    append(", exit ").append(row.optDouble("exitThreshold"))
                }
            }
        }
}
