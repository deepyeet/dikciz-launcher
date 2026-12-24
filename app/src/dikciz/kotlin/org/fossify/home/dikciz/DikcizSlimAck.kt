package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * Server-side slim acknowledgement (0.59 speed tranche).
 *
 * Mutation/action tools return full state by default (selectPage was
 * measured at 43,680 bytes). When a caller opts in with `"_ack": true`
 * in the tool arguments (stripped before dispatch, never reaching the
 * command), the result is reduced on-phone to a compact ack so the
 * full payload never crosses the network: ok flag, scalar fields,
 * nested key names, and the full result's byte size. Read tools keep
 * working too; the caller asked for scalars only.
 */
internal object DikcizSlimAck {
    const val KEY_ACK = "_ack"

    fun slim(result: JSONObject): JSONObject {
        val fields = JSONObject()
        val nestedKeys = JSONArray()
        val keys = result.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            when (val value = result.opt(key)) {
                is JSONObject, is JSONArray -> nestedKeys.put(key)
                JSONObject.NULL, null -> fields.put(key, JSONObject.NULL)
                is String -> if (value.length <= MAX_SCALAR_CHARS) {
                    fields.put(key, value)
                } else {
                    nestedKeys.put(key)
                }
                is Number, is Boolean -> fields.put(key, value)
                else -> nestedKeys.put(key)
            }
        }
        return JSONObject()
            .put("ok", true)
            .put("ack", true)
            .put("bytes", result.toString().toByteArray(Charsets.UTF_8).size)
            .put("fields", fields)
            .put("nestedKeys", nestedKeys)
    }

    private const val MAX_SCALAR_CHARS = 512
}

/**
 * Server-side field projection (P-2, 0.100.0). A caller may pass
 * `"_fields": ["a", "b.c", "items.0.name"]` in tool arguments
 * (stripped before dispatch); the result is reduced on-phone to
 * those paths before serialization, so the rest never crosses
 * the network. Projection runs after dispatch, i.e. after grant
 * checks and result filtering: it can only remove fields from
 * a result the caller was already authorised to receive, never
 * widen it. Outcome scalars (outcome/ok/state) are always kept
 * when present, so slimming never drops the outcome. Missing
 * paths are reported in `_fieldsMissing`, not silently absent.
 */
internal object DikcizFieldProjection {
    const val KEY_FIELDS = "_fields"

    /**
     * The one _fields schema description shared by every tool
     * definition site (DikcizMcpControlPlane ToolDefinition and
     * DikcizNativeCommands.Definition both embed [schema]).
     * Shortened in T2-1 (PLAN-REMAINDER.md v4 B8): the previous
     * text cost ~130 extra bytes on each of ~194 tools.
     */
    const val FIELDS_DESCRIPTION =
        "Keep only listed dot-paths from result; overrides _ack."
    const val MAXIMUM_FIELDS = 32
    private val PATH_PATTERN =
        Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*")
    // IF-06: truncation/status scalars must survive projection;
    // dropping them would let a caller believe a cut answer was
    // complete or an unacted find-act had acted.
    private val ALWAYS_KEEP = listOf(
        "outcome", "ok", "state",
        "truncated", "omitted", "sourceTruncated",
        "sensitiveOmitted", "status", "acted",
        "checkpoints", "lastActionVerified",
    )

    /** Parse/validate the _fields argument; null when absent. */
    fun parse(raw: Any?): List<String>? {
        if (raw == null || raw == JSONObject.NULL) return null
        val array = raw as? JSONArray
            ?: throw IllegalArgumentException(
                "_fields must be an array of field paths",
            )
        if (array.length() == 0 ||
            array.length() > MAXIMUM_FIELDS
        ) {
            throw IllegalArgumentException(
                "_fields must name 1..$MAXIMUM_FIELDS paths",
            )
        }
        return (0 until array.length()).map { index ->
            val path = array.opt(index) as? String
                ?: throw IllegalArgumentException(
                    "_fields entries must be strings",
                )
            if (path.length > 128 ||
                !PATH_PATTERN.matches(path)
            ) {
                throw IllegalArgumentException(
                    "_fields path is invalid: $path",
                )
            }
            path
        }.distinct()
    }

    fun project(
        result: JSONObject,
        fields: List<String>,
    ): JSONObject {
        val projected = JSONObject()
        val missing = JSONArray()
        for (key in ALWAYS_KEEP) {
            if (result.has(key) &&
                result.opt(key) !is JSONObject &&
                result.opt(key) !is JSONArray
            ) {
                projected.put(key, result.opt(key))
            }
        }
        for (path in fields) {
            val value = lookup(result, path.split('.'))
            if (value === MISSING) {
                missing.put(path)
            } else {
                insert(projected, path.split('.'), value)
            }
        }
        projected.put("_projected", true)
        if (missing.length() > 0) {
            projected.put("_fieldsMissing", missing)
        }
        return projected
    }

    private val MISSING = Any()

    private fun lookup(node: Any?, segments: List<String>): Any? {
        var current: Any? = node
        for (segment in segments) {
            current = when (current) {
                is JSONObject ->
                    if (current.has(segment)) {
                        current.opt(segment)
                    } else {
                        return MISSING
                    }
                is JSONArray -> {
                    val index = segment.toIntOrNull()
                        ?: return MISSING
                    if (index in 0 until current.length()) {
                        current.opt(index)
                    } else {
                        return MISSING
                    }
                }
                else -> return MISSING
            }
        }
        // Deep-copy containers so projection never aliases the
        // full result the caller did not ask to receive.
        return when (current) {
            is JSONObject -> JSONObject(current.toString())
            is JSONArray -> JSONArray(current.toString())
            else -> current
        }
    }

    private fun insert(
        root: JSONObject,
        segments: List<String>,
        value: Any?,
    ) {
        var current = root
        for (segment in segments.dropLast(1)) {
            val next = current.optJSONObject(segment)
                ?: JSONObject().also { current.put(segment, it) }
            current = next
        }
        current.put(segments.last(), value ?: JSONObject.NULL)
    }

    /** Shared schema fragment for every tool definition. */
    fun schema(): JSONObject = JSONObject()
        .put("type", "array")
        .put("maxItems", MAXIMUM_FIELDS)
        .put(
            "items",
            JSONObject().put("type", "string")
                .put("maxLength", 128),
        )
        .put("description", FIELDS_DESCRIPTION)
}
