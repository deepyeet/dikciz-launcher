package org.fossify.home.dikciz

import android.content.Context
import java.io.File
import java.util.Calendar
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Proactive agent cards (T2 addition): structured, native home cards an
 * agent can post for the owner — briefings, alerts, approvals, status.
 *
 * Cards are data, never HTML and never intents. The only actions a card
 * can carry are the allowlisted kinds in [ACTION_KINDS]; there is no
 * field through which card content can name an arbitrary intent,
 * component, extra, script or shell command. Approval cards record the
 * owner's decision and publish it on the change feed; they execute
 * nothing themselves — the posting agent observes the decision through
 * its consumer and acts through its own granted commands.
 *
 * Storage is private filesDir, outside /sdcard configuration, backup,
 * sync and undo: cards are ephemeral agent state and the posting
 * policy is security policy. Posting is grant-gated
 * (command.agentCardPost or the agentCards.post bundle), rate-limited
 * per actor, deduplicated by actor-scoped key, expiry-mandatory, and
 * subject to owner quiet hours and priority caps. A scoped actor sees
 * and manages only its own cards; the owner sees all.
 */
internal object DikcizAgentCards {
    const val TYPE_POST = "agentCardPost"
    const val TYPE_LIST = "agentCardsList"
    const val TYPE_MANAGE = "agentCardManage"
    const val TYPE_POLICY = "agentCardsPolicy"

    val KINDS = setOf("briefing", "alert", "approval", "status")
    val PRIORITIES = listOf("low", "normal", "high", "urgent")
    val ACTION_KINDS = setOf(
        "approve", "decline", "dismiss", "snooze", "openPage",
        "launchApp", "openUrl",
    )

    private const val FILE_NAME = "agent-cards.json"
    private const val POLICY_FILE_NAME = "agent-cards-policy.json"
    private const val MAXIMUM_TITLE = 120
    private const val MAXIMUM_BODY = 600
    private const val MAXIMUM_ACTIONS = 4
    private const val MAXIMUM_LABEL = 48
    private const val MAXIMUM_CARDS = 100
    private const val DEFAULT_EXPIRY_MINUTES = 24 * 60
    private const val MAXIMUM_EXPIRY_MINUTES = 7 * 24 * 60
    private const val MAXIMUM_SNOOZE_MINUTES = 7 * 24 * 60
    private const val MAXIMUM_VISIBLE = 3

    private val lock = Any()
    private val listeners = mutableListOf<() -> Unit>()

    fun addListener(listener: () -> Unit) = synchronized(lock) {
        if (listener !in listeners) listeners += listener
    }

    fun removeListener(listener: () -> Unit) = synchronized(lock) {
        listeners -= listener
    }

    private fun notifyChanged() {
        val snapshot = synchronized(lock) { listeners.toList() }
        snapshot.forEach { runCatching(it) }
    }

    // --- Policy -------------------------------------------------------

    internal data class Policy(
        val quietHoursEnabled: Boolean = true,
        val quietStartMinute: Int = 23 * 60,
        val quietEndMinute: Int = 7 * 60,
        val urgentDuringQuietHours: Boolean = true,
        val maximumActiveCards: Int = 20,
        val maximumPostsPerHour: Int = 12,
        val maximumPostsPerDay: Int = 60,
        val scopedMaximumPriority: String = "high",
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("quietHoursEnabled", quietHoursEnabled)
            .put("quietStartMinute", quietStartMinute)
            .put("quietEndMinute", quietEndMinute)
            .put("urgentDuringQuietHours", urgentDuringQuietHours)
            .put("maximumActiveCards", maximumActiveCards)
            .put("maximumPostsPerHour", maximumPostsPerHour)
            .put("maximumPostsPerDay", maximumPostsPerDay)
            .put("scopedMaximumPriority", scopedMaximumPriority)

        fun inQuietHours(now: Long = System.currentTimeMillis()): Boolean {
            if (!quietHoursEnabled || quietStartMinute == quietEndMinute) {
                return false
            }
            val calendar = Calendar.getInstance().apply { timeInMillis = now }
            val minute = calendar.get(Calendar.HOUR_OF_DAY) * 60 +
                calendar.get(Calendar.MINUTE)
            return if (quietStartMinute < quietEndMinute) {
                minute in quietStartMinute until quietEndMinute
            } else {
                minute >= quietStartMinute || minute < quietEndMinute
            }
        }
    }

    fun policy(context: Context): Policy = synchronized(lock) {
        val file = File(context.filesDir, POLICY_FILE_NAME)
        if (!file.isFile) return Policy()
        runCatching {
            val json = JSONObject(file.readText())
            Policy(
                quietHoursEnabled = json.optBoolean("quietHoursEnabled", true),
                quietStartMinute = json.optInt("quietStartMinute", 23 * 60)
                    .coerceIn(0, 1439),
                quietEndMinute = json.optInt("quietEndMinute", 7 * 60)
                    .coerceIn(0, 1439),
                urgentDuringQuietHours =
                    json.optBoolean("urgentDuringQuietHours", true),
                maximumActiveCards = json.optInt("maximumActiveCards", 20)
                    .coerceIn(1, MAXIMUM_CARDS),
                maximumPostsPerHour = json.optInt("maximumPostsPerHour", 12)
                    .coerceIn(1, 240),
                maximumPostsPerDay = json.optInt("maximumPostsPerDay", 60)
                    .coerceIn(1, 1440),
                scopedMaximumPriority =
                    json.optString("scopedMaximumPriority", "high")
                        .takeIf { it in PRIORITIES } ?: "high",
            )
        }.getOrDefault(Policy())
    }

    private fun savePolicy(context: Context, policy: Policy) {
        writeAtomically(File(context.filesDir, POLICY_FILE_NAME), policy.toJson())
        notifyChanged()
    }

    // --- Store ----------------------------------------------------------

    private fun load(context: Context): MutableList<JSONObject> {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.isFile) return mutableListOf()
        return runCatching {
            val array = JSONObject(file.readText()).optJSONArray("cards")
                ?: JSONArray()
            (0 until array.length()).map { array.getJSONObject(it) }
                .toMutableList()
        }.getOrDefault(mutableListOf())
    }

    private fun save(context: Context, cards: List<JSONObject>) {
        val array = JSONArray()
        cards.takeLast(MAXIMUM_CARDS).forEach(array::put)
        writeAtomically(
            File(context.filesDir, FILE_NAME),
            JSONObject().put("cards", array),
        )
        notifyChanged()
    }

    private fun writeAtomically(file: File, json: JSONObject) {
        val temporary = File(file.parentFile, "${file.name}.tmp")
        temporary.writeText(json.toString())
        if (!temporary.renameTo(file)) {
            file.writeText(json.toString())
            temporary.delete()
        }
    }

    /** Drops expired and long-resolved cards; returns live ones. */
    private fun prune(
        cards: MutableList<JSONObject>,
        now: Long,
    ): MutableList<JSONObject> {
        val live = cards.filter { card ->
            val state = card.optString("state")
            when (state) {
                "active", "snoozed" -> card.optLong("expiresAt") > now
                // Resolved cards stay briefly so list can report the
                // outcome to a reconnecting agent, then age out.
                else -> now - card.optLong("resolvedAt", card.optLong("updatedAt")) <
                    24L * 60 * 60 * 1000
            }
        }.toMutableList()
        return live
    }

    private fun isVisible(
        card: JSONObject,
        policy: Policy,
        now: Long,
    ): Boolean {
        if (card.optString("state") == "snoozed" &&
            card.optLong("snoozeUntil") > now
        ) {
            return false
        }
        if (card.optString("state") !in setOf("active", "snoozed")) return false
        if (card.optLong("expiresAt") <= now) return false
        if (policy.inQuietHours(now)) {
            val urgent = card.optString("priority") == "urgent"
            if (!urgent || !policy.urgentDuringQuietHours) return false
        }
        return true
    }

    /** Cards for the home surface: visible, priority-ordered, bounded. */
    fun visibleCards(context: Context): Pair<List<JSONObject>, Int> {
        val now = System.currentTimeMillis()
        val policy = policy(context)
        return synchronized(lock) {
            val cards = prune(load(context), now)
            val visible = cards.filter { isVisible(it, policy, now) }
                .sortedWith(
                    compareByDescending<JSONObject> {
                        PRIORITIES.indexOf(it.optString("priority"))
                    }.thenByDescending { it.optLong("createdAt") },
                )
            visible.take(MAXIMUM_VISIBLE) to
                (visible.size - MAXIMUM_VISIBLE).coerceAtLeast(0)
        }
    }

    // --- Validation -----------------------------------------------------

    private fun cleanText(value: String, maximum: Int, field: String): String {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || trimmed.length > maximum) {
            DikcizNativeCommands.invalid(
                "$field must be 1..$maximum characters",
            )
        }
        if (trimmed.any { it.isISOControl() && it != '\n' }) {
            DikcizNativeCommands.invalid("$field contains control characters")
        }
        return trimmed
    }

    internal fun validateActions(raw: JSONArray?, kind: String): JSONArray {
        val actions = JSONArray()
        if (raw == null) {
            if (kind == "approval") {
                DikcizNativeCommands.invalid(
                    "approval cards require approve/decline actions",
                )
            }
            return actions
        }
        if (raw.length() > MAXIMUM_ACTIONS) {
            DikcizNativeCommands.invalid("at most $MAXIMUM_ACTIONS actions")
        }
        val ids = mutableSetOf<String>()
        for (index in 0 until raw.length()) {
            val action = raw.getJSONObject(index)
            val unknown = action.keys().asSequence().toSet() -
                setOf("actionId", "kind", "label", "pageId", "component", "url", "snoozeMinutes")
            if (unknown.isNotEmpty()) {
                DikcizNativeCommands.invalid(
                    "action has unsupported fields: ${unknown.sorted()}",
                )
            }
            val actionId = action.optString("actionId")
            if (!Regex("[A-Za-z][A-Za-z0-9_-]{0,31}").matches(actionId) ||
                !ids.add(actionId)
            ) {
                DikcizNativeCommands.invalid("actionId invalid or duplicated")
            }
            val actionKind = action.optString("kind")
            if (actionKind !in ACTION_KINDS) {
                DikcizNativeCommands.invalid(
                    "action kind must be one of ${ACTION_KINDS.sorted()}",
                )
            }
            val clean = JSONObject()
                .put("actionId", actionId)
                .put("kind", actionKind)
                .put(
                    "label",
                    cleanText(
                        action.optString("label", actionKind),
                        MAXIMUM_LABEL, "action label",
                    ),
                )
            when (actionKind) {
                "openPage" -> {
                    val pageId = action.optString("pageId")
                    if (!Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,63}").matches(pageId)) {
                        DikcizNativeCommands.invalid("openPage requires a pageId")
                    }
                    clean.put("pageId", pageId)
                }
                "launchApp" -> {
                    val component = action.optString("component")
                    if (!Regex(
                            """[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+""" +
                                """/\.?[A-Za-z][A-Za-z0-9_$.]*""",
                        ).matches(component)
                    ) {
                        DikcizNativeCommands.invalid(
                            "launchApp requires a flattened component",
                        )
                    }
                    clean.put("component", component)
                }
                "openUrl" -> {
                    val url = action.optString("url")
                    if (!Regex("""https://[A-Za-z0-9.-]+(?::[0-9]+)?(?:/[^\s]*)?""")
                            .matches(url) || url.length > 512
                    ) {
                        DikcizNativeCommands.invalid(
                            "openUrl requires an https URL",
                        )
                    }
                    clean.put("url", url)
                }
                "snooze" -> clean.put(
                    "snoozeMinutes",
                    action.optInt("snoozeMinutes", 60)
                        .coerceIn(1, MAXIMUM_SNOOZE_MINUTES),
                )
            }
            actions.put(clean)
        }
        if (kind == "approval") {
            val kinds = (0 until actions.length())
                .map { actions.getJSONObject(it).optString("kind") }.toSet()
            if ("approve" !in kinds || "decline" !in kinds) {
                DikcizNativeCommands.invalid(
                    "approval cards require both approve and decline actions",
                )
            }
        }
        return actions
    }

    fun validatePost(request: JSONObject) {
        val kind = request.optString("kind", "status")
        if (kind !in KINDS) {
            DikcizNativeCommands.invalid("kind must be one of ${KINDS.sorted()}")
        }
        if (request.optString("priority", "normal") !in PRIORITIES) {
            DikcizNativeCommands.invalid(
                "priority must be one of $PRIORITIES",
            )
        }
        cleanText(request.optString("title"), MAXIMUM_TITLE, "title")
        if (request.has("body")) {
            cleanText(request.optString("body"), MAXIMUM_BODY, "body")
        }
        if (request.has("dedupeKey") &&
            !Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{0,63}")
                .matches(request.getString("dedupeKey"))
        ) {
            DikcizNativeCommands.invalid("dedupeKey is invalid")
        }
        validateActions(request.optJSONArray("actions"), kind)
    }

    // --- Commands ---------------------------------------------------------

    fun execute(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject = when (type) {
        TYPE_POST -> post(context, request, actor)
        TYPE_LIST -> list(context, request, actor)
        TYPE_MANAGE -> manage(context, request, actor)
        TYPE_POLICY -> policyCommand(context, request, actor)
        else -> DikcizNativeCommands.failure(
            "unsupported", "Unknown agent card command",
        )
    }

    private fun actorLabel(actor: DikcizActor?): String =
        actor?.effective?.label ?: "system:unknown"

    private fun post(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        validatePost(request)
        val effective = actor?.effective
        val owner = effective?.isOwner == true
        val label = actorLabel(actor)
        val policy = policy(context)
        val priority = request.optString("priority", "normal")
        if (!owner &&
            PRIORITIES.indexOf(priority) >
            PRIORITIES.indexOf(policy.scopedMaximumPriority)
        ) {
            DikcizNativeCommands.failure(
                "forbidden",
                "Scoped actors may post at most ${policy.scopedMaximumPriority} " +
                    "priority cards under owner policy",
            )
        }
        val now = System.currentTimeMillis()
        val expiryMinutes = request.optInt(
            "expiresInMinutes", DEFAULT_EXPIRY_MINUTES,
        ).coerceIn(1, MAXIMUM_EXPIRY_MINUTES)
        val dedupeKey = request.optString("dedupeKey").takeIf { it.isNotEmpty() }
        return synchronized(lock) {
            val cards = prune(load(context), now)
            // Anti-spam: per-actor post rate over rolling windows,
            // counted from card creation stamps (dedupe updates count
            // as posts too, so a hot loop cannot hide behind one key).
            val mine = cards.filter { it.optString("actor") == label }
            // Each card stores its post stamps (updates included).
            val stamps = mine.flatMap { card ->
                val array = card.optJSONArray("postStamps") ?: JSONArray()
                (0 until array.length()).map { array.optLong(it) }
            }
            if (stamps.count { now - it < 60L * 60 * 1000 } >=
                policy.maximumPostsPerHour ||
                stamps.count { now - it < 24L * 60 * 60 * 1000 } >=
                policy.maximumPostsPerDay
            ) {
                DikcizNativeCommands.failure(
                    "rate_limited",
                    "Agent card posting rate limit reached for this actor",
                )
            }
            val existing = dedupeKey?.let { key ->
                cards.firstOrNull {
                    it.optString("actor") == label &&
                        it.optString("dedupeKey") == key &&
                        it.optString("state") in setOf("active", "snoozed")
                }
            }
            val active = cards.count {
                it.optString("state") in setOf("active", "snoozed")
            }
            if (existing == null && active >= policy.maximumActiveCards) {
                DikcizNativeCommands.failure(
                    "rate_limited",
                    "Maximum active agent cards reached",
                )
            }
            val card = existing ?: JSONObject()
                .put("cardId", "card-" + UUID.randomUUID().toString().take(12))
                .put("createdAt", now)
                .put("postStamps", JSONArray())
            card.put("actor", label)
                .put("kind", request.optString("kind", "status"))
                .put("priority", priority)
                .put("title", cleanText(request.getString("title"), MAXIMUM_TITLE, "title"))
                .put(
                    "body",
                    if (request.has("body")) {
                        cleanText(request.getString("body"), MAXIMUM_BODY, "body")
                    } else {
                        ""
                    },
                )
                .put("state", "active")
                .put("updatedAt", now)
                .put("lastPostedAt", now)
                .put("expiresAt", now + expiryMinutes * 60_000L)
                .put(
                    "actions",
                    validateActions(
                        request.optJSONArray("actions"),
                        request.optString("kind", "status"),
                    ),
                )
            dedupeKey?.let { card.put("dedupeKey", it) }
            card.remove("snoozeUntil")
            card.remove("resolution")
            card.remove("resolvedAt")
            val cardStamps = card.optJSONArray("postStamps") ?: JSONArray()
            cardStamps.put(now)
            while (cardStamps.length() > 64) cardStamps.remove(0)
            card.put("postStamps", cardStamps)
            if (existing == null) cards += card
            save(context, cards)
            DikcizChangeFeed.agentCardPosted(
                context, card.optString("cardId"),
                card.optString("kind"), priority, label,
                card.optLong("expiresAt"), existing != null,
            )
            publicCard(card, policy, now)
                .put("deduplicated", existing != null)
        }
    }

    private fun publicCard(
        card: JSONObject,
        policy: Policy,
        now: Long,
    ): JSONObject = JSONObject()
        .put("cardId", card.optString("cardId"))
        .put("actor", card.optString("actor"))
        .put("kind", card.optString("kind"))
        .put("priority", card.optString("priority"))
        .put("title", card.optString("title"))
        .put("body", card.optString("body"))
        .put("state", card.optString("state"))
        .put("createdAt", card.optLong("createdAt"))
        .put("updatedAt", card.optLong("updatedAt"))
        .put("expiresAt", card.optLong("expiresAt"))
        .put(
            "snoozeUntil",
            if (card.has("snoozeUntil")) card.optLong("snoozeUntil")
            else JSONObject.NULL,
        )
        .put("dedupeKey", card.optString("dedupeKey").ifEmpty { JSONObject.NULL })
        .put("actions", card.optJSONArray("actions") ?: JSONArray())
        .put(
            "resolution",
            card.optJSONObject("resolution") ?: JSONObject.NULL,
        )
        .put("visibleNow", isVisible(card, policy, now))
        .put("quietHoursActive", policy.inQuietHours(now))

    private fun list(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val now = System.currentTimeMillis()
        val policy = policy(context)
        val owner = actor?.effective?.isOwner == true
        val label = actorLabel(actor)
        val includeResolved = request.optBoolean("includeResolved", false)
        return synchronized(lock) {
            val cards = prune(load(context), now)
            save(context, cards)
            val mine = cards.filter { owner || it.optString("actor") == label }
                .filter {
                    includeResolved ||
                        it.optString("state") in setOf("active", "snoozed")
                }
                .sortedWith(
                    compareByDescending<JSONObject> {
                        PRIORITIES.indexOf(it.optString("priority"))
                    }.thenByDescending { it.optLong("createdAt") },
                )
            val page = DikcizNativeCommands.page(
                mine.map { publicCard(it, policy, now) }, request,
            )
            page.put("entryCount", mine.size)
                .put("quietHoursActive", policy.inQuietHours(now))
        }
    }

    private fun manage(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        // An agent may dismiss or snooze its own cards; it may never
        // act on (approve) a card — that is the owner's tap, recorded
        // through the home surface only.
        val action = request.getString("action")
        val cardId = request.getString("cardId")
        val now = System.currentTimeMillis()
        val policy = policy(context)
        val owner = actor?.effective?.isOwner == true
        val label = actorLabel(actor)
        return synchronized(lock) {
            val cards = prune(load(context), now)
            val card = cards.firstOrNull { it.optString("cardId") == cardId }
            if (card == null || (!owner && card.optString("actor") != label)) {
                DikcizNativeCommands.failure(
                    DikcizNativeCommands.ERROR_NOT_FOUND, "Card not found",
                )
            }
            when (action) {
                "dismiss" -> {
                    card.put("state", "dismissed")
                    card.put("resolvedAt", now)
                    card.put(
                        "resolution",
                        JSONObject().put("actionId", "dismiss")
                            .put("kind", "dismiss").put("by", label)
                            .put("at", now),
                    )
                }
                "snooze" -> {
                    val minutes = request.optInt("snoozeMinutes", 60)
                        .coerceIn(1, MAXIMUM_SNOOZE_MINUTES)
                    card.put("state", "snoozed")
                    card.put("snoozeUntil", now + minutes * 60_000L)
                }
                else -> DikcizNativeCommands.invalid(
                    "action must be dismiss or snooze",
                )
            }
            card.put("updatedAt", now)
            save(context, cards)
            DikcizChangeFeed.agentCardAction(
                context, cardId, action, action,
                card.optString("state"), label,
            )
            publicCard(card, policy, now)
        }
    }

    /**
     * Owner tap on the home surface. Revalidates the action against
     * the stored allowlist at tap time; approve/decline/dismiss/snooze
     * resolve here, openPage/launchApp/openUrl are returned for the
     * activity to perform through its existing gated paths.
     */
    fun ownerAct(
        context: Context,
        cardId: String,
        actionId: String,
    ): JSONObject? {
        val now = System.currentTimeMillis()
        return synchronized(lock) {
            val cards = prune(load(context), now)
            val card = cards.firstOrNull { it.optString("cardId") == cardId }
                ?: return null
            if (card.optString("state") !in setOf("active", "snoozed")) {
                return null
            }
            val actions = card.optJSONArray("actions") ?: JSONArray()
            val action = (0 until actions.length())
                .map { actions.getJSONObject(it) }
                .firstOrNull { it.optString("actionId") == actionId }
            // Built-in dismiss/snooze affordances exist even when the
            // card declares no actions.
            val kind = action?.optString("kind") ?: when (actionId) {
                "dismiss", "snooze" -> actionId
                else -> return null
            }
            when (kind) {
                "snooze" -> {
                    val minutes = action?.optInt("snoozeMinutes", 60) ?: 60
                    card.put("state", "snoozed")
                    card.put("snoozeUntil", now + minutes * 60_000L)
                }
                "openPage", "launchApp", "openUrl" -> {
                    // Navigation actions resolve the card: the owner
                    // acted on it.
                    card.put("state", "acted")
                    card.put("resolvedAt", now)
                }
                else -> {
                    card.put("state", if (kind == "dismiss") "dismissed" else "acted")
                    card.put("resolvedAt", now)
                }
            }
            card.put(
                "resolution",
                JSONObject().put("actionId", actionId).put("kind", kind)
                    .put("by", "ownerUi:home").put("at", now),
            )
            card.put("updatedAt", now)
            save(context, cards)
            DikcizChangeFeed.agentCardAction(
                context, cardId, actionId, kind,
                card.optString("state"), "ownerUi:home",
            )
            action ?: JSONObject().put("actionId", actionId).put("kind", kind)
        }
    }

    private fun policyCommand(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val action = request.getString("action")
        if (action == "get") {
            return policy(context).toJson()
                .put("quietHoursActive", policy(context).inQuietHours())
        }
        if (action != "set") {
            DikcizNativeCommands.invalid("action must be get or set")
        }
        // Posting policy is security policy: owner-only in the handler,
        // whatever grant a scoped actor presents.
        if (actor?.effective?.isOwner != true) {
            DikcizNativeCommands.failure(
                "forbidden",
                "Agent card policy is owner-only",
            )
        }
        val current = policy(context)
        val updated = Policy(
            quietHoursEnabled = request.optBoolean(
                "quietHoursEnabled", current.quietHoursEnabled,
            ),
            quietStartMinute = request.optInt(
                "quietStartMinute", current.quietStartMinute,
            ).coerceIn(0, 1439),
            quietEndMinute = request.optInt(
                "quietEndMinute", current.quietEndMinute,
            ).coerceIn(0, 1439),
            urgentDuringQuietHours = request.optBoolean(
                "urgentDuringQuietHours", current.urgentDuringQuietHours,
            ),
            maximumActiveCards = request.optInt(
                "maximumActiveCards", current.maximumActiveCards,
            ).coerceIn(1, MAXIMUM_CARDS),
            maximumPostsPerHour = request.optInt(
                "maximumPostsPerHour", current.maximumPostsPerHour,
            ).coerceIn(1, 240),
            maximumPostsPerDay = request.optInt(
                "maximumPostsPerDay", current.maximumPostsPerDay,
            ).coerceIn(1, 1440),
            scopedMaximumPriority = request.optString(
                "scopedMaximumPriority", current.scopedMaximumPriority,
            ).also {
                if (it !in PRIORITIES) {
                    DikcizNativeCommands.invalid(
                        "scopedMaximumPriority must be one of $PRIORITIES",
                    )
                }
            },
        )
        savePolicy(context, updated)
        return updated.toJson()
            .put("quietHoursActive", updated.inQuietHours())
    }

    // --- Definitions ------------------------------------------------------

    private fun text(maximum: Int) =
        JSONObject().put("type", "string").put("maxLength", maximum)

    private fun integer(minimum: Int, maximum: Int, default: Int? = null) =
        JSONObject().put("type", "integer").put("minimum", minimum)
            .put("maximum", maximum).apply { default?.let { put("default", it) } }

    private fun bool() = JSONObject().put("type", "boolean")

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(
            TYPE_POST, "dikciz_agent_card_post",
            "Post a structured proactive agent card to the home surface: " +
                "kind briefing/alert/approval/status, priority " +
                "low/normal/high/urgent, plain-text title/body, mandatory " +
                "expiry, optional dedupeKey (re-posting updates your card), " +
                "and at most 4 allowlisted actions (approve, decline, " +
                "dismiss, snooze, openPage, launchApp, openUrl https). " +
                "Cards are data, never HTML or arbitrary intents. Approval " +
                "cards require approve+decline and only record the owner " +
                "decision on the change feed. Subject to owner quiet hours, " +
                "scoped priority cap and per-actor anti-spam rate limits. " +
                "Explicit command.agentCardPost grant or agentCards.post.",
            mapOf(
                "kind" to text(16).put(
                    "description", "briefing, alert, approval or status.",
                ),
                "priority" to text(8).put(
                    "description", "low, normal (default), high or urgent.",
                ),
                "title" to text(MAXIMUM_TITLE),
                "body" to text(MAXIMUM_BODY),
                "dedupeKey" to text(64),
                "expiresInMinutes" to integer(1, MAXIMUM_EXPIRY_MINUTES, DEFAULT_EXPIRY_MINUTES),
                "actions" to JSONObject().put("type", "array")
                    .put("maxItems", MAXIMUM_ACTIONS)
                    .put(
                        "items",
                        JSONObject().put("type", "object")
                            .put("additionalProperties", false)
                            .put(
                                "properties",
                                JSONObject()
                                    .put("actionId", text(32))
                                    .put("kind", text(16))
                                    .put("label", text(MAXIMUM_LABEL))
                                    .put("pageId", text(64))
                                    .put("component", text(255))
                                    .put("url", text(512))
                                    .put("snoozeMinutes", integer(1, MAXIMUM_SNOOZE_MINUTES)),
                            )
                            .put(
                                "required",
                                JSONArray(listOf("actionId", "kind")),
                            ),
                    ),
            ),
            required = setOf("title"),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            TYPE_LIST, "dikciz_agent_cards_list",
            "List agent cards visible to this actor (scoped actors see only " +
                "their own; owner sees all), priority-ordered, with state, " +
                "expiry, visibility under quiet hours and resolution. " +
                "includeResolved reports recently resolved cards.",
            mapOf(
                "includeResolved" to bool(),
                "limit" to integer(1, 200, 50),
                "offset" to integer(0, 1_000_000, 0),
            ),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            TYPE_MANAGE, "dikciz_agent_card_manage",
            "Dismiss or snooze one of your own agent cards. Acting on a card " +
                "(approve/decline) is the owner tap only and cannot be done " +
                "through this tool.",
            mapOf(
                "action" to JSONObject().put("type", "string")
                    .put("enum", JSONArray(listOf("dismiss", "snooze"))),
                "cardId" to text(64),
                "snoozeMinutes" to integer(1, MAXIMUM_SNOOZE_MINUTES, 60),
            ),
            required = setOf("action", "cardId"),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            TYPE_POLICY, "dikciz_agent_cards_policy",
            "Get or set the owner agent-card posting policy: quiet hours " +
                "(device-local minutes), urgent during quiet hours, maximum " +
                "active cards, per-actor hourly/daily post caps and the " +
                "maximum priority scoped actors may post. Set is owner-only " +
                "in the handler whatever grant is presented; policy is " +
                "private state outside configuration, backup and sync.",
            mapOf(
                "action" to JSONObject().put("type", "string")
                    .put("enum", JSONArray(listOf("get", "set"))),
                "quietHoursEnabled" to bool(),
                "quietStartMinute" to integer(0, 1439),
                "quietEndMinute" to integer(0, 1439),
                "urgentDuringQuietHours" to bool(),
                "maximumActiveCards" to integer(1, MAXIMUM_CARDS),
                "maximumPostsPerHour" to integer(1, 240),
                "maximumPostsPerDay" to integer(1, 1440),
                "scopedMaximumPriority" to text(8),
            ),
            required = setOf("action"),
            readOnly = false,
        ),
    )
}
