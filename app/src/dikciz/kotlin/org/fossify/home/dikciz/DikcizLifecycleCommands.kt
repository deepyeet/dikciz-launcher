package org.fossify.home.dikciz

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Token lifecycle + listener health commands (0.53: lifecycle
 * administration, update check, NAS backup, config sync,
 * heartbeat and package watch removed). Token policy,
 * dormant-holder reaffirmation and state reset are phone-only
 * internal operations below, not MCP tools.
 */
internal object DikcizLifecycleCommands {

    private fun text(maximum: Int) =
        JSONObject().put("type", "string").put("maxLength", maximum)

    val DEFINITIONS: List<DikcizNativeCommands.Definition> = listOf(
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_STATUS, "frecency_lifecycle_status",
            "Lifecycle health: listener state, watchdog last check/" +
                "restarts/degraded, config/journal state and token " +
                "expiry counts. Needs lifecycle.read or explicit grant.",
            emptyMap(),
        ),
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_TOKEN_LIFECYCLE,
            "frecency_token_lifecycle",
            "Token lifecycle completion. action=status lists visible " +
                "tokens (owner: all; scoped: self and descendants) with " +
                "expiry state, days to expiry, credential age, rotation " +
                "due, last used, lineage and dormant suspension. " +
                "action=pruneExpired revokes expired tokens the caller " +
                "may administer (optional ids subset) and reports " +
                "orphaned descendants, which become effectively " +
                "disabled rather than silently deleted. Rotation itself " +
                "stays remoteTokens rotate (secret shown once); expiry " +
                "is enforced at authentication. Explicit per-action grants only.",
            mapOf(
                "action" to text(16).put(
                    "enum",
                    JSONArray(listOf("status", "pruneExpired")),
                ),
                "ids" to JSONObject().put("type", "array")
                    .put("maxItems", 512).put("uniqueItems", true)
                    .put(
                        "items",
                        text(16).put("pattern", "^[a-f0-9]{16}$"),
                    ),
            ),
            setOf("action"),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_LISTENER_HEAL, "frecency_listener_heal",
            "Manually rebind both control listeners to the configured " +
                "address/ports (never widening the bind, auth interlock " +
                "unchanged) and return listener health. The watchdog " +
                "already heals automatically with bounded backoff and a " +
                "crash-loop degraded state; this is the explicit retry. " +
                "Explicit grant only.",
            emptyMap(),
            readOnly = false,
        ),
    )

    fun validate(type: String, request: JSONObject) {
        if (type == DikcizLifecycle.TYPE_TOKEN_LIFECYCLE) {
            val action = request.optString("action")
            if (action !in setOf("status", "pruneExpired")) {
                DikcizNativeCommands.invalid(
                    "Unknown token lifecycle action",
                )
            }
            if (action == "status" && request.has("ids")) {
                DikcizNativeCommands.invalid(
                    "status does not accept ids",
                )
            }
        }
    }

    fun execute(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizLifecycle.attach(context)
        val effective = actor?.effective
        return when (type) {
            DikcizLifecycle.TYPE_STATUS -> {
                DikcizLifecycle.requireNotDormant(actor)
                lifecycleStatus(context, effective)
            }
            DikcizLifecycle.TYPE_TOKEN_LIFECYCLE -> {
                DikcizLifecycle.requireNotDormant(actor)
                tokenLifecycle(context, request, effective)
            }
            DikcizLifecycle.TYPE_LISTENER_HEAL -> {
                DikcizLifecycle.requireNotDormant(actor)
                listenerHeal(effective)
            }
            else -> DikcizNativeCommands.failure(
                "unknown_command", "Unknown lifecycle command",
            )
        }
    }

    // ---- status ----

    private fun lifecycleStatus(
        context: Context,
        actor: DikcizActor?,
    ): JSONObject {
        val owner = actor?.isOwner == true
        val state = DikcizLifecycle.state()
        // Token counts only for token/owner-UI callers: a script
        // actor has no access object and must not read as owner.
        val tokens = if (
            actor?.access != null ||
            actor?.kind == DikcizActorKind.OwnerUi
        ) {
            runCatching {
                auth(context).tokenLifecycleSnapshot(actor?.access)
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val now = System.currentTimeMillis()
        val tokenCounts = JSONObject()
            .put("visible", tokens.size)
            .put(
                "expired",
                tokens.count {
                    it.optLong("expiresAt") in 1..now
                },
            )
            .put(
                "expiringSoon",
                tokens.count { token ->
                    val expires = token.optLong("expiresAt")
                    expires > now && expires - now <=
                        state.tokenPolicy.expiryWarningDays *
                        86_400_000L
                },
            )
            .put(
                "lineageMissing",
                tokens.count { it.optBoolean("lineageMissing") },
            )
        val result = JSONObject()
            .put("corrupt", DikcizLifecycle.isCorrupt())
            .put("health", DikcizLifecycleHealth.document(owner))
            .put("epoch", state.epoch)
        if (owner) {
            result.put("deviceId", state.deviceId)
                .put(
                    "suspendedHolders",
                    JSONArray(
                        DikcizLifecycle.suspendedHolders(context),
                    ),
                )
        }
        return result
    }

    /**
     * Cumulative reaffirmation merge, pure for tests: the union
     * of the persisted set and one patch's holders, or null when
     * the union would exceed the persisted cap parse() enforces
     * on reload. Re-reaffirming an existing holder never counts
     * twice.
     */
    internal fun cumulativeReaffirmed(
        existing: Set<String>,
        holders: List<String>,
    ): Set<String>? {
        val merged = existing + holders
        return merged.takeIf {
            it.size <= DikcizLifecycle.MAXIMUM_REAFFIRMED
        }
    }

    // ---- token lifecycle ----

    private fun tokenLifecycle(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        // Credential administration is token/owner-UI only: the
        // script bucket exists for classification completeness but
        // a script must never enumerate or prune tokens (it has no
        // access object and would otherwise read as phone/owner).
        if (actor?.kind !in setOf(
                DikcizActorKind.OwnerUi,
                DikcizActorKind.OwnerToken,
                DikcizActorKind.ScopedToken,
            )
        ) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Token lifecycle is available to owner and token " +
                    "callers only",
            )
        }
        val state = DikcizLifecycle.state()
        val auth = auth(context)
        val caller = actor?.access
        if (request.getString("action") == "pruneExpired") {
            val ids = request.optJSONArray("ids")?.let { array ->
                (0 until array.length())
                    .map { array.getString(it) }.toSet()
            }
            val result = try {
                auth.pruneExpiredTokens(caller, ids)
            } catch (exception: DikcizRemoteAccessAuthException) {
                throw DikcizAutomationRequestException(
                    exception.code, exception.message.orEmpty(),
                )
            }
            return result.put("action", "pruneExpired")
        }
        val now = System.currentTimeMillis()
        val suspended = DikcizLifecycle.suspendedHolders(context).toSet()
        val items = JSONArray()
        val counts = mutableMapOf<String, Int>()
        for (token in auth.tokenLifecycleSnapshot(caller)) {
            val id = token.getString("id")
            val view = DikcizLifecycle.tokenLifecycleView(
                createdAt = token.optLong("createdAt"),
                lastRotatedAt = state.tokenRotations[id] ?: 0,
                expiresAt = token.optLong("expiresAt"),
                enabled = token.optBoolean("enabled"),
                effectiveEnabled = token.optBoolean("effectiveEnabled"),
                lineageMissing = token.optBoolean("lineageMissing"),
                now = now,
                policy = state.tokenPolicy,
            )
            counts[view.state] = (counts[view.state] ?: 0) + 1
            items.put(
                JSONObject()
                    .put("id", id)
                    .put("name", token.optString("name"))
                    .put(
                        "permissions",
                        token.optJSONArray("permissions") ?: JSONArray(),
                    )
                    .put("enabled", token.optBoolean("enabled"))
                    .put(
                        "effectiveEnabled",
                        token.optBoolean("effectiveEnabled"),
                    )
                    .put(
                        "disabledReason",
                        token.opt("disabledReason") ?: JSONObject.NULL,
                    )
                    .put("createdAt", token.optLong("createdAt"))
                    .put(
                        "lastRotatedAt",
                        state.tokenRotations[id] ?: JSONObject.NULL,
                    )
                    .put("expiresAt", token.optLong("expiresAt"))
                    .put(
                        "expiresInDays",
                        view.expiresInDays ?: JSONObject.NULL,
                    )
                    .put("credentialAgeDays", view.credentialAgeDays)
                    .put("rotationDue", view.rotationDue)
                    .put(
                        "lastUsedAt",
                        token.opt("lastUsedAt") ?: JSONObject.NULL,
                    )
                    .put(
                        "parentId",
                        token.opt("parentId") ?: JSONObject.NULL,
                    )
                    .put(
                        "lineageMissing",
                        token.optBoolean("lineageMissing"),
                    )
                    .put("state", view.state)
                    .put(
                        "dormantSuspended",
                        "token:$id" in suspended,
                    ),
            )
        }
        return JSONObject()
            .put("action", "status")
            .put("items", items)
            .put("total", items.length())
            .put(
                "counts",
                JSONObject(counts.mapValues { it.value }),
            )
            .put(
                "tokenPolicy",
                JSONObject()
                    .put(
                        "expiryWarningDays",
                        state.tokenPolicy.expiryWarningDays,
                    )
                    .put(
                        "rotationAgeDays",
                        state.tokenPolicy.rotationAgeDays,
                    ),
            )
            .put(
                "note",
                "Expiry is enforced at authentication; rotate with " +
                    "remoteTokens action=rotate (new secret shown " +
                    "once, old secret invalid immediately); revoke " +
                    "with remoteTokens action=revoke or pruneExpired " +
                    "here. Dormant-suspended holders need phone " +
                    "reaffirmation in token settings.",
            )
    }

    private fun auth(context: Context): DikcizRemoteAccessAuth {
        val store = HomeConfigStore(context)
        return DikcizRemoteAccessAuth(
            context.filesDir,
            checkNotNull(store.configurationFile.parentFile),
            DikcizLogger("lifecycle", store.logDirectory),
        )
    }

    private fun listenerHeal(actor: DikcizActor?): JSONObject {
        val callback = DikcizLifecycle.healCallback
            ?: throw DikcizAutomationRequestException(
                "listener_heal_unavailable",
                "Listener host is not running in this process",
            )
        val health = callback()
        return JSONObject()
            .put("state", "heal_requested")
            .put("health", health)
            .put(
                "note",
                "Rebind uses only the configured address/ports; " +
                    "verify listening state in lifecycleStatus.",
            )
    }

    // ---- patch helpers ----

    private fun invalid(message: String): Nothing =
        DikcizNativeCommands.invalid(message)





    // ---- phone-only administration (not MCP tools) ----

    /** Owner-UI read: token policy, epoch, suspended holders. */
    fun adminGet(context: Context): JSONObject {
        DikcizLifecycle.attach(context)
        val state = DikcizLifecycle.state()
        return JSONObject()
            .put("revision", DikcizLifecycle.revision(state))
            .put("corrupt", DikcizLifecycle.isCorrupt())
            .put(
                "corruptReason",
                DikcizLifecycle.corruptReason() ?: JSONObject.NULL,
            )
            .put("deviceId", state.deviceId)
            .put(
                "tokenPolicy",
                JSONObject()
                    .put(
                        "expiryWarningDays",
                        state.tokenPolicy.expiryWarningDays,
                    )
                    .put(
                        "rotationAgeDays",
                        state.tokenPolicy.rotationAgeDays,
                    ),
            )
            .put("epoch", state.epoch)
            .put(
                "reaffirmedHolders",
                JSONArray(state.reaffirmedHolders.sorted()),
            )
            .put(
                "suspendedHolders",
                JSONArray(DikcizLifecycle.suspendedHolders(context)),
            )
            .put("health", DikcizLifecycleHealth.document(owner = true))
    }

    /**
     * Owner-UI update: tokenPolicy, reaffirmHolders (cumulative)
     * and reset only. Legacy lifecycle-admin fields in the
     * request are ignored.
     */
    fun adminUpdate(context: Context, request: JSONObject): JSONObject {
        DikcizLifecycle.attach(context)
        if (request.optBoolean("reset")) {
            DikcizLifecycle.reset()
            return adminGet(context)
        }
        DikcizLifecycle.requireNotCorrupt()
        DikcizLifecycle.update(
            request.optString("expectedRevision")
                .takeIf { it.isNotEmpty() },
        ) { current ->
            var next = current
            request.optJSONObject("tokenPolicy")?.let { policy ->
                next = next.copy(
                    tokenPolicy = DikcizLifecycle.TokenPolicy(
                        expiryWarningDays = policy.optInt(
                            "expiryWarningDays",
                            current.tokenPolicy.expiryWarningDays,
                        ).also {
                            if (it !in 0..365) {
                                invalid("tokenPolicy.expiryWarningDays out of range")
                            }
                        },
                        rotationAgeDays = policy.optInt(
                            "rotationAgeDays",
                            current.tokenPolicy.rotationAgeDays,
                        ).also {
                            if (it !in 0..3650) {
                                invalid("tokenPolicy.rotationAgeDays out of range")
                            }
                        },
                    ),
                )
            }
            request.optJSONArray("reaffirmHolders")?.let { array ->
                val holders = (0 until array.length()).map { index ->
                    array.optString(index).takeIf {
                        it.isNotBlank() && it.length <= 160
                    } ?: invalid("reaffirmHolders entry is invalid")
                }
                val merged = cumulativeReaffirmed(
                    next.reaffirmedHolders, holders,
                ) ?: invalid("too many reaffirmed holders")
                next = next.copy(reaffirmedHolders = merged)
            }
            next
        }
        return adminGet(context)
    }
}
