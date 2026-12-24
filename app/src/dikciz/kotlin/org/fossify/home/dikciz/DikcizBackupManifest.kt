package org.fossify.home.dikciz

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * P3b-T2/T4: the re-enrolment manifest (WINDOW §2.2 class
 * NAME). Authorization state never travels in a backup
 * (BK-3): no tokens, keys, allowlists, hosts, URIs or active
 * flags. What travels is a fixed ID and a count, so the
 * post-restore checklist can say what to set up again.
 * Every string in the manifest is a constant from this file;
 * counts are computed from the private stores without
 * copying any of their text.
 */
internal object DikcizBackupManifest {
    data class Entry(val id: String, val count: Int)

    /** Fixed IDs (WINDOW §2.2C). Nothing else may appear. */
    val FIXED_IDS = listOf(
        "bridges",
        "privileged",
        "dataSurface",
        "policy",
        "searchProviders",
        "lifecycle",
        "gesturePins",
        "ports",
        "tsnet",
        "agentCards",
        "activationPins",
        "accessTokens",
        "taskerConnection",
        "auditRetention",
    )

    private data class Store(val id: String, val relativePath: String)

    private val STORES = listOf(
        Store("bridges", "control/bridges.json"),
        Store("privileged", "control/privileged.json"),
        Store("dataSurface", "control/data-surface.json"),
        Store("policy", "control/policy.json"),
        Store("searchProviders", "control/search-providers.json"),
        Store("lifecycle", "control/lifecycle.json"),
        Store("gesturePins", "control/context-modes.json"),
        Store("ports", "control/ports.json"),
        Store("tsnet", "control/tsnet.json"),
        Store("agentCards", "agent-cards-policy.json"),
        Store("activationPins", "control/activation-pins.json"),
        Store("accessTokens", "control/remote-auth.json"),
        Store("taskerConnection", "control/tasker-proxy.json"),
    )

    private const val MAXIMUM_STORE_BYTES = 4_194_304L
    private const val MAXIMUM_COUNT = 1_000_000

    /**
     * Reads only presence and entry counts from the NAME
     * stores under [filesDir]. A missing or empty store
     * contributes no row. Audit retention is listed only when
     * it differs from the defaults (F8), because restoring a
     * shorter retention could delete the target's log; the
     * values themselves never travel.
     */
    fun collect(filesDir: File): List<Entry> {
        val entries = mutableListOf<Entry>()
        for (store in STORES) {
            val file = File(filesDir, store.relativePath)
            val count = countEntries(file) ?: continue
            if (count > 0) entries += Entry(store.id, count)
        }
        auditRetentionEntry(filesDir)?.let(entries::add)
        return entries.sortedBy { FIXED_IDS.indexOf(it.id) }
    }

    private fun auditRetentionEntry(filesDir: File): Entry? {
        val file = File(filesDir, "control/audit-retention.json")
        if (!file.isFile || file.length() !in 1..MAXIMUM_STORE_BYTES) {
            return null
        }
        val document = runCatching {
            JSONObject(file.readText(Charsets.UTF_8))
        }.getOrNull() ?: return Entry("auditRetention", 1)
        val days = document.optInt(
            "retentionDays",
            DikcizAudit.DEFAULT_RETENTION_DAYS,
        )
        val records = document.optInt(
            "maximumRecords",
            DikcizAudit.DEFAULT_MAXIMUM_RECORDS,
        )
        val nonDefault = days != DikcizAudit.DEFAULT_RETENTION_DAYS ||
            records != DikcizAudit.DEFAULT_MAXIMUM_RECORDS
        return if (nonDefault) Entry("auditRetention", 1) else null
    }

    /**
     * Entry count without leaking text: arrays contribute
     * their length, objects their key count, `true` values
     * one each, recursively one level into nested containers.
     * An unparseable non-empty store counts as one item to
     * set up again (fail towards reminding, never towards
     * copying).
     */
    private fun countEntries(file: File): Int? {
        if (!file.isFile || file.length() == 0L) return null
        if (file.length() > MAXIMUM_STORE_BYTES) return 1
        val text = runCatching { file.readText(Charsets.UTF_8) }
            .getOrNull() ?: return 1
        val parsed = runCatching {
            when {
                text.trimStart().startsWith("[") -> JSONArray(text)
                else -> JSONObject(text)
            }
        }.getOrNull() ?: return 1
        val count = countValue(parsed, depth = 0)
        return count.coerceIn(1, MAXIMUM_COUNT)
    }

    private fun countValue(value: Any?, depth: Int): Int = when (value) {
        is JSONArray -> if (depth >= 2) {
            value.length()
        } else {
            (0 until value.length()).sumOf {
                countValue(value.opt(it), depth + 1)
            }.coerceAtLeast(value.length())
        }
        is JSONObject -> if (depth >= 2) {
            value.length()
        } else {
            value.keys().asSequence().sumOf { key ->
                countValue(value.opt(key), depth + 1)
            }
        }
        is Boolean -> if (value) 1 else 0
        else -> 0
    }

    fun toJson(entries: List<Entry>): JSONArray = JSONArray().apply {
        entries.forEach { entry ->
            put(JSONObject().put("id", entry.id).put("count", entry.count))
        }
    }

    /**
     * Strict reader: every row is exactly `{id, count}` with
     * a fixed ID and a bounded positive count, no duplicates.
     * Anything else refuses the archive, because a manifest
     * carrying free text is exactly the leak BK-3 forbids.
     */
    fun parse(array: JSONArray): List<Entry> {
        if (array.length() > FIXED_IDS.size) {
            DikcizNativeCommands.invalid("Invalid re-enrolment manifest")
        }
        val seen = mutableSetOf<String>()
        return (0 until array.length()).map { index ->
            val row = array.optJSONObject(index)
                ?: DikcizNativeCommands.invalid(
                    "Invalid re-enrolment manifest",
                )
            val id = row.optString("id")
            val count = row.opt("count")
            if (row.keys().asSequence().toSet() != setOf("id", "count") ||
                id !in FIXED_IDS || !seen.add(id) ||
                count !is Int || count !in 1..MAXIMUM_COUNT
            ) {
                DikcizNativeCommands.invalid(
                    "Invalid re-enrolment manifest",
                )
            }
            Entry(id, count)
        }
    }

    /** Checklist labels (T4). Constants only, no user text. */
    fun checklist(entries: List<Entry>): JSONArray = JSONArray().apply {
        entries.forEach { entry ->
            put(
                JSONObject()
                    .put("id", entry.id)
                    .put("count", entry.count)
                    .put("label", label(entry)),
            )
        }
    }

    fun label(entry: Entry): String = when (entry.id) {
        "bridges" -> "${entry.count} bridge(s): review and re-enable"
        "privileged" -> "Privileged access: review and re-enable"
        "dataSurface" ->
            "${entry.count} widget data consent(s): grant again"
        "policy" -> "${entry.count} policy rule(s): review and re-enable"
        "searchProviders" ->
            "${entry.count} custom search provider(s): set up again"
        "lifecycle" -> "Lifecycle/token policy: review and re-enable"
        "gesturePins" -> "Gesture PINs: set them again"
        "ports" -> "Control listener: stays loopback until you change it"
        "tsnet" -> "Tailnet node: enrol this device again"
        "agentCards" -> "Agent-card posting policy: review and re-enable"
        "activationPins" ->
            "${entry.count} widget activation(s): review each widget"
        "accessTokens" -> "${entry.count} access token(s): create new ones"
        "taskerConnection" -> "Tasker connection: set it up again"
        "auditRetention" -> "Audit retention differed: set it again"
        else -> "Set up again: ${entry.id}"
    }
}
