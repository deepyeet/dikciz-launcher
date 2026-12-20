package org.fossify.home.dikciz

import android.content.Context
import android.view.InputDevice
import android.view.MotionEvent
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
 *
 * Card actions require a real owner touch on the home surface: the
 * semantic tap, verifiedAction, accessibility action/gesture and
 * owner-token paths are all refused for card controls, so a posting
 * agent cannot approve its own card. Rate stamps live in their own
 * store, separate from cards, so expiry/prune cannot reset an
 * actor's budget. A corrupt card/policy/stamp store fails closed
 * (no cards shown, no posts accepted) instead of resetting to an
 * empty store or default policy.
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
        // T6: opens Muse (optionally sharing bounded text).
        // Posting one requires museOpen authority, so existing
        // agentCards.post holders do not gain it (G1).
        "openMuse",
    )

    private const val FILE_NAME = "agent-cards.json"
    private const val POLICY_FILE_NAME = "agent-cards-policy.json"
    private const val STAMPS_FILE_NAME = "agent-cards-post-stamps.json"
    const val SEMANTIC_PREFIX = "launcher:agentCard:"
    const val ERROR_STORE_CORRUPT = "agent_card_store_corrupt"
    private const val MAXIMUM_STAMP_ACTORS = 256
    // Above every policy cap (240/hour, 1440/day), so retaining this
    // many stamps per actor can never undercount below a cap.
    private const val MAXIMUM_STAMPS_PER_ACTOR = 4096
    private const val STAMP_RETENTION_MILLISECONDS = 24L * 60 * 60 * 1000
    private const val MAXIMUM_TITLE = 120
    private const val MAXIMUM_BODY = 600
    private const val MAXIMUM_ACTIONS = 4
    private const val MAXIMUM_LABEL = 48
    private const val MAXIMUM_OPEN_MUSE_TEXT = 2000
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

    /** Semantic IDs of card containers/buttons on the home surface. */
    fun isCardSemanticId(semanticId: String): Boolean =
        semanticId.startsWith(SEMANTIC_PREFIX)

    /**
     * Whether a motion event is a real owner touch on a card
     * control: a finger/stylus press from a physical touchscreen
     * device, landing inside the control. Semantic tap
     * (performClick), accessibility clicks and injected gestures
     * produce no such event, or one from a virtual device, so card
     * buttons arm only on a qualifying down and fire only when the
     * matching up arrives. Pure for unit tests.
     */
    // detekt: pure MotionEvent-field predicate for unit tests; parameters mirror the event fields in order, production callers pass them named
    @Suppress("LongParameterList")
    internal fun isRealOwnerTouch(
        action: Int,
        toolType: Int,
        deviceId: Int,
        source: Int,
        downTime: Long,
        eventTime: Long,
        x: Float,
        y: Float,
        width: Int,
        height: Int,
    ): Boolean {
        if (action != MotionEvent.ACTION_DOWN &&
            action != MotionEvent.ACTION_UP
        ) {
            return false
        }
        if (toolType != MotionEvent.TOOL_TYPE_FINGER &&
            toolType != MotionEvent.TOOL_TYPE_STYLUS
        ) {
            return false
        }
        // Injected/virtual devices report a negative id; a physical
        // touchscreen has a real one.
        if (deviceId < 0) return false
        if (source and InputDevice.SOURCE_TOUCHSCREEN == 0 &&
            source and InputDevice.SOURCE_STYLUS == 0
        ) {
            return false
        }
        if (eventTime < downTime ||
            eventTime - downTime > MAXIMUM_TOUCH_MILLISECONDS
        ) {
            return false
        }
        return x >= 0f && x <= width.toFloat() &&
            y >= 0f && y <= height.toFloat()
    }

    private const val MAXIMUM_TOUCH_MILLISECONDS = 10_000L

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

    /** Restrictive stand-in when the policy file is corrupt. */
    private fun restrictivePolicy(): Policy = Policy(
        quietHoursEnabled = true,
        quietStartMinute = 0,
        quietEndMinute = 1439,
        urgentDuringQuietHours = false,
        maximumActiveCards = 1,
        maximumPostsPerHour = 1,
        maximumPostsPerDay = 1,
        scopedMaximumPriority = "low",
    )

    internal fun policyFileCorrupt(context: Context): Boolean {
        val file = File(context.filesDir, POLICY_FILE_NAME)
        if (!file.isFile) return false
        return runCatching {
            val json = JSONObject(file.readText())
            val numeric = listOf(
                "quietStartMinute", "quietEndMinute", "maximumActiveCards",
                "maximumPostsPerHour", "maximumPostsPerDay",
            )
            numeric.any { json.has(it) && json.opt(it) !is Number } ||
                listOf("quietHoursEnabled", "urgentDuringQuietHours")
                    .any { json.has(it) && json.opt(it) !is Boolean } ||
                (json.has("scopedMaximumPriority") &&
                    json.optString("scopedMaximumPriority") !in PRIORITIES)
        }.getOrDefault(true)
    }

    fun policy(context: Context): Policy = synchronized(lock) {
        val file = File(context.filesDir, POLICY_FILE_NAME)
        if (!file.isFile) return Policy()
        // Fail closed: a corrupt policy must not silently loosen to
        // defaults (quiet hours off, caps raised). The owner repairs
        // it by setting a new policy, which overwrites the file.
        if (policyFileCorrupt(context)) return restrictivePolicy()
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
        }.getOrDefault(restrictivePolicy())
    }

    private fun savePolicy(context: Context, policy: Policy) {
        writeAtomically(File(context.filesDir, POLICY_FILE_NAME), policy.toJson())
        notifyChanged()
    }

    // --- Store ----------------------------------------------------------

    /**
     * Strict load: a corrupt card store fails closed with
     * [ERROR_STORE_CORRUPT] for commands and hides every card on
     * the home surface, instead of resetting to empty (which would
     * also wipe dedupe/rate history). The owner repairs it by
     * deleting the file or the store being rewritten after repair.
     */
    private fun load(context: Context): MutableList<JSONObject> {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.isFile) return mutableListOf()
        return runCatching {
            val array = JSONObject(file.readText()).getJSONArray("cards")
            (0 until array.length()).map { index ->
                val card = array.getJSONObject(index)
                require(card.optString("cardId").isNotEmpty())
                require(card.optString("actor").isNotEmpty())
                card
            }.toMutableList()
        }.getOrElse {
            DikcizNativeCommands.failure(
                ERROR_STORE_CORRUPT,
                "Agent card store is corrupt; failing closed",
            )
        }
    }

    private fun save(context: Context, cards: List<JSONObject>) {
        // Legacy per-card rate stamps migrate to the stamp store on
        // first use; never write them back into cards.
        cards.forEach { it.remove("postStamps") }
        val kept = cards.toMutableList()
        while (kept.size > MAXIMUM_CARDS) {
            val resolvedIndex = kept.indexOfFirst {
                it.optString("state") !in setOf("active", "snoozed")
            }
            kept.removeAt(if (resolvedIndex >= 0) resolvedIndex else 0)
        }
        val array = JSONArray()
        kept.forEach(array::put)
        writeAtomically(
            File(context.filesDir, FILE_NAME),
            JSONObject().put("cards", array),
        )
        notifyChanged()
    }

    // --- Rate stamps ------------------------------------------------------
    // Separate from cards: expiring, pruning, dismissing or resolving
    // a card must not hand its actor a fresh posting budget.

    internal fun pruneStamps(
        stamps: MutableMap<String, MutableList<Long>>,
        now: Long,
    ): MutableMap<String, MutableList<Long>> {
        val cutoff = now - STAMP_RETENTION_MILLISECONDS
        val iterator = stamps.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            entry.value.removeAll { it <= cutoff }
            if (entry.value.isEmpty()) iterator.remove()
        }
        return stamps
    }

    internal fun stampCounts(
        stamps: List<Long>,
        now: Long,
    ): Pair<Int, Int> {
        val hour = stamps.count { it > now - 60L * 60 * 1000 }
        val day = stamps.count { it > now - STAMP_RETENTION_MILLISECONDS }
        return hour to day
    }

    private fun loadStamps(
        context: Context,
        legacyCards: List<JSONObject>,
    ): MutableMap<String, MutableList<Long>> {
        val file = File(context.filesDir, STAMPS_FILE_NAME)
        if (!file.isFile) {
            // One-time migration from legacy per-card stamps.
            val seeded = mutableMapOf<String, MutableList<Long>>()
            for (card in legacyCards) {
                val actor = card.optString("actor")
                val legacy = card.optJSONArray("postStamps") ?: continue
                if (actor.isEmpty()) continue
                val list = seeded.getOrPut(actor) { mutableListOf() }
                for (index in 0 until legacy.length()) {
                    list += legacy.optLong(index)
                }
            }
            return seeded
        }
        return runCatching {
            val json = JSONObject(file.readText()).getJSONObject("stamps")
            val stamps = mutableMapOf<String, MutableList<Long>>()
            for (actor in json.keys()) {
                val array = json.getJSONArray(actor)
                stamps[actor] = (0 until array.length())
                    .map { array.getLong(it) }.toMutableList()
            }
            stamps
        }.getOrElse {
            DikcizNativeCommands.failure(
                ERROR_STORE_CORRUPT,
                "Agent card rate-stamp store is corrupt; failing closed",
            )
        }
    }

    private fun saveStamps(
        context: Context,
        stamps: Map<String, List<Long>>,
    ) {
        val json = JSONObject()
        for ((actor, list) in stamps) {
            if (list.isEmpty()) continue
            val array = JSONArray()
            list.takeLast(MAXIMUM_STAMPS_PER_ACTOR).forEach(array::put)
            json.put(actor, array)
        }
        writeAtomically(
            File(context.filesDir, STAMPS_FILE_NAME),
            JSONObject().put("stamps", json),
        )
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

    internal fun sortedVisible(
        cards: List<JSONObject>,
        policy: Policy,
        now: Long,
    ): List<JSONObject> = cards.filter { isVisible(it, policy, now) }
        .sortedWith(
            compareByDescending<JSONObject> {
                PRIORITIES.indexOf(it.optString("priority"))
            }.thenByDescending { it.optLong("createdAt") },
        )

    /** Cards for the home surface: visible, priority-ordered, bounded. */
    fun visibleCards(context: Context): Pair<List<JSONObject>, Int> {
        val now = System.currentTimeMillis()
        val policy = policy(context)
        return synchronized(lock) {
            // Corrupt store: show nothing rather than reset.
            val cards = runCatching { prune(load(context), now) }
                .getOrDefault(mutableListOf())
            val visible = sortedVisible(cards, policy, now)
            visible.take(MAXIMUM_VISIBLE) to
                (visible.size - MAXIMUM_VISIBLE).coerceAtLeast(0)
        }
    }

    /**
     * Next instant the visible set can change on its own (card
     * expiry, snooze end, quiet-hours boundary), so the home
     * surface can schedule a re-render timer instead of leaving
     * expired cards up or snoozed cards down until the next
     * unrelated render. Null when nothing is pending.
     */
    internal fun nextTransitionAt(
        cards: List<JSONObject>,
        policy: Policy,
        now: Long,
    ): Long? {
        var next: Long? = null
        fun consider(candidate: Long) {
            if (candidate > now && (next == null || candidate < next!!)) {
                next = candidate
            }
        }
        for (card in cards) {
            val state = card.optString("state")
            if (state !in setOf("active", "snoozed")) continue
            consider(card.optLong("expiresAt"))
            if (state == "snoozed") consider(card.optLong("snoozeUntil"))
        }
        if (policy.quietHoursEnabled &&
            policy.quietStartMinute != policy.quietEndMinute
        ) {
            for (minute in listOf(
                policy.quietStartMinute, policy.quietEndMinute,
            )) {
                val calendar = Calendar.getInstance().apply {
                    timeInMillis = now
                    set(Calendar.HOUR_OF_DAY, minute / 60)
                    set(Calendar.MINUTE, minute % 60)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                if (calendar.timeInMillis <= now) {
                    calendar.add(Calendar.DAY_OF_YEAR, 1)
                }
                consider(calendar.timeInMillis)
            }
        }
        return next
    }

    fun nextTransitionAt(context: Context): Long? {
        val now = System.currentTimeMillis()
        val policy = policy(context)
        return synchronized(lock) {
            runCatching {
                nextTransitionAt(prune(load(context), now), policy, now)
            }.getOrNull()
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
        // Bidi controls/marks can make rendered text read differently
        // from the stored text (Trojan-Source style spoofing of an
        // approval title); card text is plain and has no use for them.
        if (trimmed.any {
                it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' ||
                    it == '\u200E' || it == '\u200F' || it == '\u061C'
            }
        ) {
            DikcizNativeCommands.invalid(
                "$field contains bidirectional control characters",
            )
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
                setOf(
                    "actionId", "kind", "label", "pageId", "component",
                    "url", "snoozeMinutes", "text",
                )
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
                "openMuse" -> {
                    if (action.has("text")) {
                        clean.put(
                            "text",
                            cleanText(
                                action.optString("text"),
                                MAXIMUM_OPEN_MUSE_TEXT, "openMuse text",
                            ),
                        )
                    }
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

    /**
     * Global active-cap fairness: one scoped actor must not fill the
     * whole cap and starve the owner or other actors. A scoped actor
     * holds at most half the cap, and scoped actors together leave a
     * quarter (at least one slot) reserved for the owner. Dedupe
     * updates take no new slot. Returns a denial message or null.
     */
    internal fun activeCapDenial(
        owner: Boolean,
        label: String,
        cards: List<JSONObject>,
        policy: Policy,
        existing: Boolean,
    ): String? {
        if (existing) return null
        val live = cards.filter {
            it.optString("state") in setOf("active", "snoozed")
        }
        if (live.size >= policy.maximumActiveCards) {
            return "Maximum active agent cards reached"
        }
        if (owner) return null
        val perActorCap = maxOf(1, (policy.maximumActiveCards + 1) / 2)
        if (live.count { it.optString("actor") == label } >= perActorCap) {
            return "Maximum active agent cards for this actor reached"
        }
        val reserve = maxOf(1, policy.maximumActiveCards / 4)
        // The last reserve slots are owner-only, whoever holds the
        // rest: scoped posting stops before the cap is full.
        if (live.size >= policy.maximumActiveCards - reserve) {
            return "Active agent card capacity is reserved for the owner"
        }
        return null
    }

    private fun actionSignature(actions: JSONArray?): List<String> {
        if (actions == null) return emptyList()
        return (0 until actions.length()).map { index ->
            val action = actions.getJSONObject(index)
            listOf(
                "actionId", "kind", "label", "pageId", "component", "url",
                "snoozeMinutes",
            ).joinToString("|") { key -> action.optString(key) }
        }
    }

    /**
     * Dedupe bait-switch guard: re-posting under a dedupeKey may
     * refresh a card, but must not change what the owner is being
     * asked to approve after they have seen it. Kind and the action
     * set are immutable on update; for approval cards the title and
     * body are too. Returns a denial message or null.
     */
    internal fun dedupeDenial(
        existing: JSONObject,
        kind: String,
        title: String,
        body: String,
        actions: JSONArray,
    ): String? {
        if (existing.optString("kind") != kind) {
            return "dedupeKey already holds a " +
                "${existing.optString("kind")} card; kind cannot change"
        }
        if (actionSignature(existing.optJSONArray("actions")) !=
            actionSignature(actions)
        ) {
            return "dedupe update cannot change card actions"
        }
        if (kind == "approval" &&
            (existing.optString("title") != title ||
                existing.optString("body") != body)
        ) {
            return "dedupe update cannot change an approval card's " +
                "title or body"
        }
        return null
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
        if (policyFileCorrupt(context)) {
            DikcizNativeCommands.failure(
                ERROR_STORE_CORRUPT,
                "Agent card policy is corrupt; owner must set a new policy",
            )
        }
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
        val kind = request.optString("kind", "status")
        val title = cleanText(request.getString("title"), MAXIMUM_TITLE, "title")
        val body = if (request.has("body")) {
            cleanText(request.getString("body"), MAXIMUM_BODY, "body")
        } else {
            ""
        }
        val actions = validateActions(request.optJSONArray("actions"), kind)
        val hasOpenMuse = (0 until actions.length()).any {
            actions.getJSONObject(it).optString("kind") == "openMuse"
        }
        if (hasOpenMuse && !DikcizActorPipeline.mayOpenMuse(actor)) {
            DikcizNativeCommands.failure(
                "forbidden",
                "openMuse card actions require museOpen authority " +
                    "(explicit command.museOpen); " +
                    "agentCards.post does not include it",
            )
        }
        return synchronized(lock) {
            val cards = prune(load(context), now)
            // Anti-spam: per-actor post rate over rolling windows,
            // counted from the separate stamp store (dedupe updates
            // count too, so a hot loop cannot hide behind one key;
            // expiry/prune of cards cannot reset the budget).
            val stamps = pruneStamps(loadStamps(context, cards), now)
            val mine = stamps[label].orEmpty()
            val (hourCount, dayCount) = stampCounts(mine, now)
            if (hourCount >= policy.maximumPostsPerHour ||
                dayCount >= policy.maximumPostsPerDay
            ) {
                DikcizNativeCommands.failure(
                    "rate_limited",
                    "Agent card posting rate limit reached for this actor",
                )
            }
            if (label !in stamps && stamps.size >= MAXIMUM_STAMP_ACTORS) {
                DikcizNativeCommands.failure(
                    "rate_limited",
                    "Too many distinct agent card actors",
                )
            }
            val existing = dedupeKey?.let { key ->
                cards.firstOrNull {
                    it.optString("actor") == label &&
                        it.optString("dedupeKey") == key &&
                        it.optString("state") in setOf("active", "snoozed")
                }
            }
            if (existing != null) {
                dedupeDenial(existing, kind, title, body, actions)?.let {
                    DikcizNativeCommands.failure("dedupe_conflict", it)
                }
            }
            activeCapDenial(
                owner, label, cards, policy, existing != null,
            )?.let {
                DikcizNativeCommands.failure("rate_limited", it)
            }
            // Record the stamp before the card: a crash between the
            // two counts the post without showing the card (fail
            // closed), never the reverse.
            stamps.getOrPut(label) { mutableListOf() } += now
            saveStamps(context, stamps)
            val card = existing ?: JSONObject()
                .put("cardId", "card-" + UUID.randomUUID().toString().take(12))
                .put("createdAt", now)
            card.put("actor", label)
                .put("kind", kind)
                .put("priority", priority)
                .put("title", title)
                .put("body", body)
                .put("state", "active")
                .put("updatedAt", now)
                .put("lastPostedAt", now)
                .put("expiresAt", now + expiryMinutes * 60_000L)
                .put("actions", actions)
            dedupeKey?.let { card.put("dedupeKey", it) }
            card.remove("snoozeUntil")
            card.remove("resolution")
            card.remove("resolvedAt")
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
            val loaded = load(context)
            val cards = prune(loaded, now)
            if (cards.size != loaded.size) save(context, cards)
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
            if (card.optString("state") !in setOf("active", "snoozed")) {
                DikcizNativeCommands.failure(
                    DikcizNativeCommands.ERROR_NOT_FOUND,
                    "Card is already resolved",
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
        val policy = policy(context)
        return synchronized(lock) {
            // Corrupt store fails closed: no card can be acted on.
            val cards = runCatching { prune(load(context), now) }
                .getOrNull() ?: return null
            val card = cards.firstOrNull { it.optString("cardId") == cardId }
                ?: return null
            // Only a card the owner can currently see may be acted
            // on: snoozed, quiet-hours-hidden, expired and
            // overflow-hidden cards reject, so a stale view or a
            // replayed tap cannot approve what is not on screen.
            val visible = sortedVisible(cards, policy, now)
                .take(MAXIMUM_VISIBLE)
            if (visible.none { it.optString("cardId") == cardId }) {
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
                "openPage", "launchApp", "openUrl", "openMuse" -> {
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
            // Copy with the author label attached (B5 lineage):
            // the stored action object is never mutated.
            JSONObject(
                (action ?: JSONObject()
                    .put("actionId", actionId).put("kind", kind))
                    .toString(),
            ).put("cardActor", card.optString("actor"))
        }
    }

    private fun policyCommand(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val action = request.getString("action")
        if (action == "get") {
            val current = policy(context)
            return current.toJson()
                .put("quietHoursActive", current.inQuietHours())
                .put("policyCorrupt", policyFileCorrupt(context))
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
            .put("policyCorrupt", false)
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
            TYPE_POST, "frecency_agent_card_post",
            "Post a structured proactive agent card to the home surface: " +
                "kind briefing/alert/approval/status, priority " +
                "low/normal/high/urgent, plain-text title/body, mandatory " +
                "expiry, optional dedupeKey (re-posting updates your card; " +
                "kind/actions and, for approvals, title/body cannot " +
                "change on update), " +
                "and at most 4 allowlisted actions (approve, decline, " +
                "dismiss, snooze, openPage, launchApp, openUrl https, openMuse with museOpen authority). " +
                "Cards are data, never HTML or arbitrary intents. Approval " +
                "cards require approve+decline and only record the owner " +
                "decision on the change feed; card actions require a real " +
                "owner touch and cannot be tapped by automation. " +
                "Subject to owner quiet hours, " +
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
            TYPE_LIST, "frecency_agent_cards_list",
            "List agent cards visible to this actor (scoped actors see only " +
                "their own; owner sees all), priority-ordered, with state, " +
                "expiry, visibility under quiet hours and resolution. " +
                "includeResolved reports recently resolved cards.",
            mapOf(
                "includeResolved" to bool(),
                "limit" to integer(
                    1, DikcizNativeCommands.MAXIMUM_LIMIT,
                    DikcizNativeCommands.DEFAULT_LIMIT,
                ),
                "offset" to integer(0, DikcizNativeCommands.MAXIMUM_OFFSET, 0),
            ),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            TYPE_MANAGE, "frecency_agent_card_manage",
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
            TYPE_POLICY, "frecency_agent_cards_policy",
            "Get or set the owner agent-card posting policy: quiet hours " +
                "(device-local minutes), urgent during quiet hours, maximum " +
                "active cards, per-actor hourly/daily post caps and the " +
                "maximum priority scoped actors may post. A corrupt policy " +
                "fails closed and is reported as policyCorrupt; set " +
                "repairs it. Set is owner-only " +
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
