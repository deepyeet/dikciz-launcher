package org.fossify.home.dikciz

import org.json.JSONObject

internal data class DikcizTokenRules(
    val expiresAt: Long = 0,
    val requestsPerMinute: Int = 0,
) {
    fun isActive(): Boolean = expiresAt == 0L || System.currentTimeMillis() < expiresAt

    fun write(document: JSONObject): JSONObject = document
        .put(KEY_EXPIRES, expiresAt)
        .put(KEY_RATE, requestsPerMinute)

    // detekt: legacy per-request rule hook kept for caller predicate shape (ActorPipeline/RemotePolicy/HomeActivity); SMS-address rules removed, expiry enforced by isActive at auth and rate by DikcizOperations, so no per-request rule remains to check
    @Suppress("FunctionOnlyReturningConstant", "UnusedParameter")
    fun permits(type: String, request: JSONObject?): Boolean = true

    companion object {
        const val KEY_EXPIRES = "expiresAt"
        const val KEY_RATE = "requestsPerMinute"
        // Legacy key from the removed SMS surface: accepted and
        // ignored in stored documents and update requests so old
        // tokens keep loading; never written back.
        const val KEY_SMS = "smsAddresses"
        const val MAXIMUM_RATE = 10000
        val KEYS = setOf(KEY_EXPIRES, KEY_RATE, KEY_SMS)
        // Lazy: building the schema constructs JSONObjects, which must not
        // happen at companion class-init (JVM unit tests run against the
        // android stub, where JSONObject construction throws).
        val FIELDS: Map<String, JSONObject> by lazy {
            mapOf(
                KEY_EXPIRES to JSONObject().put("type", "integer").put("minimum", 0).put("maximum", Long.MAX_VALUE)
                    .put("description", "Expiry in epoch milliseconds. Zero means no expiry."),
                KEY_RATE to JSONObject().put("type", "integer").put("minimum", 0).put("maximum", MAXIMUM_RATE)
                    .put("description", "Accepted commands per rolling minute across all entrypoints. Zero means unlimited."),
            )
        }

        fun parse(document: JSONObject, previous: DikcizTokenRules = DikcizTokenRules()): DikcizTokenRules {
            val expires = if (document.has(KEY_EXPIRES)) {
                DikcizNativeCommands.strictInteger(document.opt(KEY_EXPIRES), 0, Long.MAX_VALUE)
            } else previous.expiresAt
            val rate = if (document.has(KEY_RATE)) {
                DikcizNativeCommands.strictInteger(document.opt(KEY_RATE), 0, MAXIMUM_RATE.toLong()).toInt()
            } else previous.requestsPerMinute
            return DikcizTokenRules(expires, rate)
        }
    }
}
