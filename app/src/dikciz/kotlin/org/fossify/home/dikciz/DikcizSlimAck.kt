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
