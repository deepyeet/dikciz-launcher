package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * Human summaries of status documents for settings surfaces.
 * The raw JSON stays available through diagnostics/automation;
 * the owner-facing label reads as sentences, not a document dump.
 * Pure JSONObject-in/String-out so the wording is unit-testable.
 */
internal object DikcizStatusSummary {
    private fun yesNo(value: Boolean): String = if (value) "yes" else "no"

    /** Tsnet node status (see DikcizTsnetNode.statusJson). */
    fun tsnet(status: JSONObject): String {
        if (!status.optBoolean("compiledIn", true)) {
            return "Tailnet node is not included in this build."
        }
        return buildString {
            appendLine("Enabled: ${yesNo(status.optBoolean("enabled"))}")
            appendLine("Enrolled: ${yesNo(status.optBoolean("enrolled"))}")
            appendLine("Running: ${yesNo(status.optBoolean("running"))}")
            status.optString("hostname").takeIf { it.isNotBlank() }?.let {
                appendLine("Hostname: $it")
            }
            status.optString("fqdn").takeIf { it.isNotBlank() }?.let {
                appendLine("Address: $it")
            }
            if (status.has("certReady")) {
                appendLine(
                    "Certificate ready: ${yesNo(status.optBoolean("certReady"))}",
                )
            }
            status.optString("lastError").takeIf { it.isNotBlank() }?.let {
                appendLine("Last error: $it")
            }
        }.trimEnd()
    }

    /** Policy status header (see DikcizPolicy.policyGet). */
    fun policy(state: JSONObject): String = buildString {
        append("Rules: ").append(state.optInt("ruleCount"))
        state.optString("revision").takeIf { it.isNotBlank() }?.let {
            append("\nRevision: ").append(it)
        }
        if (state.optBoolean("emergencyDisabled")) {
            append("\nEmergency disable is ON: policy is not enforced.")
        }
        if (state.optBoolean("degraded")) {
            append("\nPolicy is degraded")
            state.optString("degradedReason")
                .takeIf { it.isNotBlank() }
                ?.let { append(": ").append(it) }
            append("\nMutating calls may be denied until repaired.")
        }
    }

    /**
     * One line per widget consent: address, kind, and whether the
     * consent still matches the widget's current source. The
     * source hash itself is never shown.
     */
    fun consentLines(consents: JSONArray): List<String> =
        (0 until consents.length()).mapNotNull { index ->
            val row = consents.optJSONObject(index) ?: return@mapNotNull null
            val address = row.optString("widgetAddress")
            val kind = row.optString("kind")
            if (address.isBlank() && kind.isBlank()) return@mapNotNull null
            buildString {
                append(address.ifBlank { "(unknown widget)" })
                if (kind.isNotBlank()) append(" — ").append(kind)
                if (row.has("current")) {
                    append(
                        if (row.optBoolean("current")) {
                            " (current)"
                        } else {
                            " (stale: widget changed, re-consent needed)"
                        },
                    )
                }
            }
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
