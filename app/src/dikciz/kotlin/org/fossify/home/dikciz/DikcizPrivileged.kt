package org.fossify.home.dikciz

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Privileged bridges (design §8, R4/R8/R9; tranche T7): the Shizuku
 * allowlisted facade, the accessibility second gate and the
 * notification-listener second gate with its per-app policy.
 *
 * All of it is security-policy state (design §2.1 P1): private
 * `filesDir/control/privileged.json`, never in the public config
 * document, backup, sync or undo, so a config writer, restore or
 * rollback can neither enable a gate, enrol a target, widen the
 * notification policy nor raise a cap. Every gate defaults off;
 * enabling (and enrolment, root-server opt-in, cap changes,
 * notification-policy edits, confirmation approval and
 * dormant-holder reaffirmation) is a phone-only owner-UI act.
 *
 * Dormant grants (R4), same shape as the T6 bridges: enabling a
 * gate bumps its private feature epoch and clears
 * reaffirmations. A scoped token created before the epoch and any
 * script/rule holder is suspended for that feature until the
 * owner reaffirms the holder on the phone. Grants issued after
 * enablement are active normally. No enablement silently arms
 * pre-existing holders — in particular the pre-existing
 * `ui.control` / `notifications.*` bundle holders gain nothing
 * when the owner enables Android accessibility/listener access
 * plus the second gate.
 *
 * A corrupt state file fails closed: every gate reports disabled,
 * no enrolment or policy is honoured, until the owner repairs it
 * with a phone-only reset (`privilegedUpdate {reset:true}`).
 */
internal object DikcizPrivileged {
    const val TYPE_GET = "privilegedGet"
    const val TYPE_UPDATE = "privilegedUpdate"
    const val TYPE_SHIZUKU_STATUS = "shizukuStatus"
    const val TYPE_STATE = "privilegedState"
    const val TYPE_APP_STATE = "privilegedAppState"
    const val TYPE_PERMISSION = "privilegedPermission"
    const val TYPE_APPOPS = "privilegedAppops"
    const val TYPE_ROLE = "privilegedRole"
    const val TYPE_SETTING = "privilegedSetting"
    const val TYPE_ACCESSIBILITY_GESTURE = "accessibilityGesture"
    const val TYPE_ACCESSIBILITY_GLOBAL = "accessibilityGlobalAction"
    const val TYPE_NOTIFICATIONS_IMPORTANT = "notificationsImportant"
    const val TYPE_MEDIA_CONTROL = "mediaControl"

    val TYPES = setOf(
        TYPE_GET, TYPE_UPDATE, TYPE_SHIZUKU_STATUS, TYPE_STATE,
        TYPE_APP_STATE, TYPE_PERMISSION, TYPE_APPOPS, TYPE_ROLE,
        TYPE_SETTING, TYPE_ACCESSIBILITY_GESTURE,
        TYPE_ACCESSIBILITY_GLOBAL, TYPE_NOTIFICATIONS_IMPORTANT,
        TYPE_MEDIA_CONTROL,
    )

    /** Owner-only, non-delegable privileged administration. */
    val OWNER_ONLY_TYPES = setOf(TYPE_GET, TYPE_UPDATE)

    val WRITE_TYPES = setOf(
        TYPE_APP_STATE, TYPE_PERMISSION, TYPE_APPOPS, TYPE_ROLE,
        TYPE_SETTING,
    )

    const val FEATURE_SHIZUKU = "shizuku"
    const val FEATURE_ACCESSIBILITY = "accessibility"
    const val FEATURE_NOTIFICATION = "notification"
    val FEATURES = listOf(
        FEATURE_SHIZUKU, FEATURE_ACCESSIBILITY, FEATURE_NOTIFICATION,
    )

    const val ERROR_DISABLED = "privileged_gate_disabled"
    const val ERROR_NOT_ENROLLED = "privileged_not_enrolled"
    const val ERROR_SUSPENDED = "privileged_grant_suspended"
    const val ERROR_CONFLICT = "privileged_revision_conflict"
    const val ERROR_CORRUPT = "privileged_state_corrupt"
    const val ERROR_CONFIRMATION = "privileged_confirmation_required"
    const val ERROR_CAP = "privileged_cap_exceeded"
    const val ERROR_CRITICAL = "privileged_critical_package"
    const val ERROR_SELF = "privileged_self_package"

    const val MAXIMUM_ENROLMENTS = 256
    const val MAXIMUM_REAFFIRMED = 256
    const val MAXIMUM_POLICY_APPS = 256
    const val MAXIMUM_CONFIRMATIONS = 32
    const val MAXIMUM_UNDO_ENTRIES = 100
    const val MAXIMUM_DOCUMENT_BYTES = 512 * 1024
    const val CONFIRMATION_TTL_MILLISECONDS = 10L * 60 * 1000

    // Destructive caps (design §8.1): defaults, and the hard
    // ceilings a phone-only cap change may not exceed.
    const val DEFAULT_CLEAR_DATA_PER_DAY = 5
    const val DEFAULT_DISABLE_PER_DAY = 20
    const val DEFAULT_PERMISSION_GRANT_PER_DAY = 20
    const val DEFAULT_WRITES_PER_HOUR = 60
    const val HARD_CLEAR_DATA_PER_DAY = 20
    const val HARD_DISABLE_PER_DAY = 100
    const val HARD_PERMISSION_GRANT_PER_DAY = 100
    const val HARD_WRITES_PER_HOUR = 600

    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    const val SHIZUKU_PERMISSION = "moe.shizuku.manager.permission.API_V23"

    private const val FILE_NAME = "privileged.json"
    private const val VERSION = 1
    private val lock = Any()

    // Application context only (attach() normalises); no leak.
    @android.annotation.SuppressLint("StaticFieldLeak")
    @Volatile private var attachedContext: Context? = null
    @Volatile private var cached: State? = null
    @Volatile private var corruptReason: String? = null

    data class GateState(
        val enabled: Boolean = false,
        val epoch: Long = 0,
        val reaffirmedHolders: Set<String> = emptySet(),
    )

    /** Dimensional enrolment (R8): package × class × sub-target. */
    data class Enrolment(
        val packageName: String,
        val operationClass: String,
        val subTarget: String? = null,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("packageName", packageName)
            .put("operationClass", operationClass)
            .apply { subTarget?.let { put("subTarget", it) } }
    }

    data class Caps(
        val clearDataPerDay: Int = DEFAULT_CLEAR_DATA_PER_DAY,
        val disablePerDay: Int = DEFAULT_DISABLE_PER_DAY,
        val permissionGrantPerDay: Int = DEFAULT_PERMISSION_GRANT_PER_DAY,
        val writesPerHour: Int = DEFAULT_WRITES_PER_HOUR,
    )

    data class Usage(
        val day: Long = 0,
        val clearData: Int = 0,
        val disable: Int = 0,
        val permissionGrant: Int = 0,
        val hourWindowStart: Long = 0,
        val writes: Int = 0,
    )

    data class Confirmation(
        val id: String,
        val digest: String,
        val summary: String,
        val actorLabel: String,
        val createdAt: Long,
        val expiresAt: Long,
        val status: String,
    )

    data class NotificationPolicy(
        val defaultMode: String = MODE_METADATA,
        val apps: Map<String, String> = emptyMap(),
        val replyAllowedApps: Set<String> = emptySet(),
        val actionAllowedApps: Set<String> = emptySet(),
        val mediaAllowedApps: Set<String> = emptySet(),
        val importantWidgetAddresses: Set<String> = emptySet(),
        val policyEpoch: Long = 0,
    ) {
        fun modeFor(packageName: String): String =
            apps[packageName] ?: defaultMode
    }

    const val MODE_METADATA = "metadata"
    const val MODE_FULL = "full"
    const val MODE_HIDDEN = "hidden"
    val NOTIFICATION_MODES = setOf(MODE_METADATA, MODE_FULL, MODE_HIDDEN)

    /**
     * One privileged undo entry (domain=privileged). Before/after
     * are the verified state projections the CAS compares; the
     * restore write is derived from [operation] + [before].
     */
    data class UndoEntry(
        val undoId: String,
        val at: Long,
        val actorLabel: String,
        val operation: String,
        val summary: String,
        val target: JSONObject,
        val before: JSONObject,
        val after: JSONObject,
    ) {
        fun revisionOf(state: JSONObject): String =
            "sha256:" + DikcizBridges.sha256Hex(
                DikcizBridges.canonical(
                    JSONObject()
                        .put("operation", operation)
                        .put("target", target)
                        .put("state", state),
                ),
            )

        fun metadataJson(): JSONObject = JSONObject()
            .put("undoId", undoId).put("at", at)
            .put("actor", actorLabel)
            .put("domain", "privileged")
            .put("commandType", operation)
            .put("summary", summary)
            .put("beforeRevision", revisionOf(before))
            .put("afterRevision", revisionOf(after))
            .put("state", "committed")
    }

    data class State(
        val shizuku: GateState = GateState(),
        val rootServerAllowed: Boolean = false,
        val enrolments: List<Enrolment> = emptyList(),
        val caps: Caps = Caps(),
        val usage: Usage = Usage(),
        val confirmations: List<Confirmation> = emptyList(),
        val accessibility: GateState = GateState(),
        val notification: GateState = GateState(),
        val notificationPolicy: NotificationPolicy = NotificationPolicy(),
        val undoEntries: List<UndoEntry> = emptyList(),
    ) {
        fun gate(feature: String): GateState = when (feature) {
            FEATURE_SHIZUKU -> shizuku
            FEATURE_ACCESSIBILITY -> accessibility
            else -> notification
        }

        fun withGate(feature: String, value: GateState): State =
            when (feature) {
                FEATURE_SHIZUKU -> copy(shizuku = value)
                FEATURE_ACCESSIBILITY -> copy(accessibility = value)
                else -> copy(notification = value)
            }

        fun enrolled(
            packageName: String,
            operationClass: String,
            subTarget: String? = null,
        ): Boolean = enrolments.any {
            it.packageName == packageName &&
                it.operationClass == operationClass &&
                it.subTarget == subTarget
        }
    }

    fun attach(context: Context) {
        attachedContext = context.applicationContext
        synchronized(lock) { if (cached == null) loadLocked() }
    }

    fun context(): Context? = attachedContext

    private fun file(): File? = attachedContext?.let {
        File(it.filesDir, "control/$FILE_NAME")
    }

    /** Current state; corrupt storage fails closed to all-disabled. */
    fun state(): State {
        synchronized(lock) {
            cached?.let { return it }
            loadLocked()
            return cached ?: State()
        }
    }

    fun isCorrupt(): Boolean = synchronized(lock) {
        if (cached == null) loadLocked()
        corruptReason != null
    }

    fun corruptReason(): String? = synchronized(lock) {
        if (cached == null) loadLocked()
        corruptReason
    }

    private fun loadLocked() {
        val file = file() ?: run {
            cached = State()
            return
        }
        if (!file.isFile) {
            cached = State()
            corruptReason = null
            return
        }
        try {
            if (file.length() > MAXIMUM_DOCUMENT_BYTES) {
                throw IllegalStateException("privileged document too large")
            }
            cached = parse(JSONObject(file.readText(Charsets.UTF_8)))
            corruptReason = null
        } catch (exception: Exception) {
            cached = State()
            corruptReason = exception.javaClass.simpleName
        }
    }

    internal fun parse(document: JSONObject): State {
        DikcizBridges.requireKeys(
            document,
            setOf(
                "version", "shizuku", "rootServerAllowed", "enrolments",
                "caps", "usage", "confirmations", "accessibility",
                "notification", "notificationPolicy", "undoEntries",
            ),
            "privileged",
        )
        if (document.optInt("version", -1) != VERSION) {
            throw IllegalStateException("unsupported privileged version")
        }
        val enrolments = DikcizBridges.objectList(
            document, "enrolments", MAXIMUM_ENROLMENTS,
        ).map { entry ->
            DikcizBridges.requireKeys(
                entry,
                setOf("packageName", "operationClass", "subTarget"),
                "enrolment",
            )
            val enrolment = Enrolment(
                packageName = DikcizBridges.boundedString(
                    entry, "packageName", 255,
                ),
                operationClass = DikcizBridges.boundedString(
                    entry, "operationClass", 32,
                ),
                subTarget = entry.optString("subTarget")
                    .ifEmpty { null },
            )
            validateEnrolment(enrolment)?.let {
                throw IllegalStateException(it)
            }
            enrolment
        }
        if (enrolments.distinct().size != enrolments.size) {
            throw IllegalStateException("duplicate enrolment")
        }
        val capsDocument = document.optJSONObject("caps") ?: JSONObject()
        DikcizBridges.requireKeys(
            capsDocument,
            setOf(
                "clearDataPerDay", "disablePerDay",
                "permissionGrantPerDay", "writesPerHour",
            ),
            "caps",
        )
        val caps = Caps(
            clearDataPerDay = capsDocument.optInt(
                "clearDataPerDay", DEFAULT_CLEAR_DATA_PER_DAY,
            ),
            disablePerDay = capsDocument.optInt(
                "disablePerDay", DEFAULT_DISABLE_PER_DAY,
            ),
            permissionGrantPerDay = capsDocument.optInt(
                "permissionGrantPerDay", DEFAULT_PERMISSION_GRANT_PER_DAY,
            ),
            writesPerHour = capsDocument.optInt(
                "writesPerHour", DEFAULT_WRITES_PER_HOUR,
            ),
        )
        validateCaps(caps)?.let { throw IllegalStateException(it) }
        val usageDocument = document.optJSONObject("usage") ?: JSONObject()
        DikcizBridges.requireKeys(
            usageDocument,
            setOf(
                "day", "clearData", "disable", "permissionGrant",
                "hourWindowStart", "writes",
            ),
            "usage",
        )
        val confirmations = DikcizBridges.objectList(
            document, "confirmations", MAXIMUM_CONFIRMATIONS,
        ).map { entry ->
            DikcizBridges.requireKeys(
                entry,
                setOf(
                    "id", "digest", "summary", "actorLabel",
                    "createdAt", "expiresAt", "status",
                ),
                "confirmation",
            )
            Confirmation(
                id = DikcizBridges.boundedString(entry, "id", 64),
                digest = DikcizBridges.boundedString(entry, "digest", 128),
                summary = DikcizBridges.boundedString(entry, "summary", 200),
                actorLabel = DikcizBridges.boundedString(
                    entry, "actorLabel", 160,
                ),
                createdAt = entry.optLong("createdAt", 0),
                expiresAt = entry.optLong("expiresAt", 0),
                status = DikcizBridges.boundedString(entry, "status", 16),
            )
        }
        if (confirmations.any {
                it.status !in setOf("pending", "approved", "claimed")
            }
        ) {
            throw IllegalStateException("confirmation status invalid")
        }
        val policyDocument =
            document.optJSONObject("notificationPolicy") ?: JSONObject()
        DikcizBridges.requireKeys(
            policyDocument,
            setOf(
                "defaultMode", "apps", "replyAllowedApps",
                "actionAllowedApps", "mediaAllowedApps",
                "importantWidgetAddresses", "policyEpoch",
            ),
            "notificationPolicy",
        )
        val apps = DikcizBridges.stringMap(
            policyDocument.optJSONObject("apps"), MAXIMUM_POLICY_APPS, 16,
        )
        val policy = NotificationPolicy(
            defaultMode = policyDocument.optString(
                "defaultMode", MODE_METADATA,
            ),
            apps = apps,
            replyAllowedApps = DikcizBridges.stringList(
                policyDocument, "replyAllowedApps",
                MAXIMUM_POLICY_APPS, 255,
            ).toSet(),
            actionAllowedApps = DikcizBridges.stringList(
                policyDocument, "actionAllowedApps",
                MAXIMUM_POLICY_APPS, 255,
            ).toSet(),
            mediaAllowedApps = DikcizBridges.stringList(
                policyDocument, "mediaAllowedApps",
                MAXIMUM_POLICY_APPS, 255,
            ).toSet(),
            importantWidgetAddresses = DikcizBridges.stringList(
                policyDocument, "importantWidgetAddresses", 64, 160,
            ).toSet(),
            policyEpoch = policyDocument.optLong("policyEpoch", 0),
        )
        validateNotificationPolicy(policy)?.let {
            throw IllegalStateException(it)
        }
        val undoEntries = DikcizBridges.objectList(
            document, "undoEntries", MAXIMUM_UNDO_ENTRIES,
        ).map { entry ->
            DikcizBridges.requireKeys(
                entry,
                setOf(
                    "undoId", "at", "actorLabel", "operation",
                    "summary", "target", "before", "after",
                ),
                "privilegedUndo",
            )
            UndoEntry(
                undoId = DikcizBridges.boundedString(entry, "undoId", 36),
                at = entry.optLong("at", 0),
                actorLabel = DikcizBridges.boundedString(
                    entry, "actorLabel", 160,
                ),
                operation = DikcizBridges.boundedString(
                    entry, "operation", 64,
                ),
                summary = DikcizBridges.boundedString(entry, "summary", 200),
                target = entry.optJSONObject("target")
                    ?: throw IllegalStateException("undo target missing"),
                before = entry.optJSONObject("before")
                    ?: throw IllegalStateException("undo before missing"),
                after = entry.optJSONObject("after")
                    ?: throw IllegalStateException("undo after missing"),
            )
        }
        return State(
            shizuku = parseGate(document.optJSONObject("shizuku")),
            rootServerAllowed = document.optBoolean(
                "rootServerAllowed", false,
            ),
            enrolments = enrolments,
            caps = caps,
            usage = Usage(
                day = usageDocument.optLong("day", 0),
                clearData = usageDocument.optInt("clearData", 0),
                disable = usageDocument.optInt("disable", 0),
                permissionGrant = usageDocument.optInt(
                    "permissionGrant", 0,
                ),
                hourWindowStart = usageDocument.optLong(
                    "hourWindowStart", 0,
                ),
                writes = usageDocument.optInt("writes", 0),
            ),
            confirmations = confirmations,
            accessibility = parseGate(
                document.optJSONObject("accessibility"),
            ),
            notification = parseGate(
                document.optJSONObject("notification"),
            ),
            notificationPolicy = policy,
            undoEntries = undoEntries,
        )
    }

    private fun parseGate(document: JSONObject?): GateState {
        if (document == null) return GateState()
        DikcizBridges.requireKeys(
            document,
            setOf("enabled", "epoch", "reaffirmedHolders"),
            "gate",
        )
        return GateState(
            enabled = document.optBoolean("enabled", false),
            epoch = document.optLong("epoch", 0),
            reaffirmedHolders = DikcizBridges.stringList(
                document, "reaffirmedHolders", MAXIMUM_REAFFIRMED, 160,
            ).toSet(),
        )
    }

    internal fun toDocument(state: State): JSONObject {
        fun gate(value: GateState) = JSONObject()
            .put("enabled", value.enabled)
            .put("epoch", value.epoch)
            .put("reaffirmedHolders", JSONArray(value.reaffirmedHolders.sorted()))
        val policy = state.notificationPolicy
        return JSONObject()
            .put("version", VERSION)
            .put("shizuku", gate(state.shizuku))
            .put("rootServerAllowed", state.rootServerAllowed)
            .put(
                "enrolments",
                JSONArray(state.enrolments.map(Enrolment::toJson)),
            )
            .put(
                "caps",
                JSONObject()
                    .put("clearDataPerDay", state.caps.clearDataPerDay)
                    .put("disablePerDay", state.caps.disablePerDay)
                    .put(
                        "permissionGrantPerDay",
                        state.caps.permissionGrantPerDay,
                    )
                    .put("writesPerHour", state.caps.writesPerHour),
            )
            .put(
                "usage",
                JSONObject()
                    .put("day", state.usage.day)
                    .put("clearData", state.usage.clearData)
                    .put("disable", state.usage.disable)
                    .put("permissionGrant", state.usage.permissionGrant)
                    .put("hourWindowStart", state.usage.hourWindowStart)
                    .put("writes", state.usage.writes),
            )
            .put(
                "confirmations",
                JSONArray(state.confirmations.map { entry ->
                    JSONObject()
                        .put("id", entry.id)
                        .put("digest", entry.digest)
                        .put("summary", entry.summary)
                        .put("actorLabel", entry.actorLabel)
                        .put("createdAt", entry.createdAt)
                        .put("expiresAt", entry.expiresAt)
                        .put("status", entry.status)
                }),
            )
            .put("accessibility", gate(state.accessibility))
            .put("notification", gate(state.notification))
            .put(
                "notificationPolicy",
                JSONObject()
                    .put("defaultMode", policy.defaultMode)
                    .put("apps", JSONObject(policy.apps))
                    .put(
                        "replyAllowedApps",
                        JSONArray(policy.replyAllowedApps.sorted()),
                    )
                    .put(
                        "actionAllowedApps",
                        JSONArray(policy.actionAllowedApps.sorted()),
                    )
                    .put(
                        "mediaAllowedApps",
                        JSONArray(policy.mediaAllowedApps.sorted()),
                    )
                    .put(
                        "importantWidgetAddresses",
                        JSONArray(policy.importantWidgetAddresses.sorted()),
                    )
                    .put("policyEpoch", policy.policyEpoch),
            )
            .put(
                "undoEntries",
                JSONArray(state.undoEntries.map { entry ->
                    JSONObject()
                        .put("undoId", entry.undoId)
                        .put("at", entry.at)
                        .put("actorLabel", entry.actorLabel)
                        .put("operation", entry.operation)
                        .put("summary", entry.summary)
                        .put("target", entry.target)
                        .put("before", entry.before)
                        .put("after", entry.after)
                }),
            )
    }

    /** Authoring revision: usage/confirmation/undo churn excluded. */
    fun revision(state: State = state()): String {
        val document = toDocument(state)
        document.remove("usage")
        document.remove("confirmations")
        document.remove("undoEntries")
        return DikcizBridges.sha256Hex(DikcizBridges.canonical(document))
    }

    fun update(
        force: Boolean = false,
        transform: (State) -> State,
    ): State = synchronized(lock) {
        val current = cached ?: run {
            loadLocked()
            cached ?: State()
        }
        if (corruptReason != null && !force) return@synchronized current
        val next = transform(current)
        if (!force && next == current) return@synchronized current
        saveLocked(next)
        cached = next
        corruptReason = null
        next
    }

    private fun saveLocked(state: State) {
        val file = file() ?: return
        file.parentFile?.mkdirs()
        val bytes = toDocument(state).toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAXIMUM_DOCUMENT_BYTES) {
            "privileged document too large"
        }
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(bytes)
            stream.flush()
            atomic.finishWrite(stream)
        } catch (exception: Exception) {
            atomic.failWrite(stream)
            throw exception
        }
    }

    // ---- gates -----------------------------------------------------

    /**
     * Dormant-holder suspension for one lineage member (R4), pure
     * for unit tests. Owner members never suspend; scoped tokens
     * created before the epoch and every script/rule holder do,
     * until reaffirmed.
     */
    internal fun memberSuspended(
        member: DikcizActor,
        gate: GateState,
    ): Boolean {
        if (member.isOwner) return false
        val holder = DikcizBridges.holderId(member) ?: return false
        if (holder in gate.reaffirmedHolders) return false
        if (member.kind in setOf(
                DikcizActorKind.Script, DikcizActorKind.Rule,
            ) && "rule:" + member.id in gate.reaffirmedHolders
        ) {
            return false
        }
        return when (member.kind) {
            DikcizActorKind.ScopedToken ->
                (member.access?.createdAt ?: 0) < gate.epoch
            DikcizActorKind.Script, DikcizActorKind.Rule -> true
            else -> false
        }
    }

    private fun requireNotSuspended(actor: DikcizActor?, feature: String) {
        val gate = state().gate(feature)
        for (member in actor?.lineage.orEmpty()) {
            if (memberSuspended(member, gate)) {
                throw DikcizAutomationRequestException(
                    ERROR_SUSPENDED,
                    "This grant predates the $feature enablement and " +
                        "is suspended until the owner reaffirms the " +
                        "holder on the phone (privilegedUpdate " +
                        "reaffirmHolders)",
                )
            }
        }
    }

    private fun requireNotCorrupt() {
        if (isCorrupt()) {
            throw DikcizAutomationRequestException(
                ERROR_CORRUPT,
                "Privileged state is corrupt and fails closed; " +
                    "reset it from the phone Privileged settings",
            )
        }
    }

    /**
     * Shizuku gate: bridge enabled for every actor (owner
     * included — a disabled bridge runs nothing), plus dormant
     * suspension for pre-existing holders.
     */
    fun requireShizuku(actor: DikcizActor?) {
        requireNotCorrupt()
        if (!state().shizuku.enabled) {
            throw DikcizAutomationRequestException(
                ERROR_DISABLED,
                "The Shizuku bridge is disabled; the owner enables " +
                    "it on the phone in Privileged settings",
            )
        }
        requireNotSuspended(actor, FEATURE_SHIZUKU)
    }

    /**
     * Accessibility second gate: remote/script actors need the
     * phone-only toggle beyond Android's own enable. A direct
     * owner-UI touch is local, not remote, and stays available
     * for recovery; wrappers around a suspended holder do not
     * launder it (lineage check runs first for non-ownerUi).
     */
    fun requireAccessibility(actor: DikcizActor?) {
        if (actor?.kind == DikcizActorKind.OwnerUi &&
            actor.lineage.all { it.isOwner }
        ) {
            return
        }
        requireNotCorrupt()
        if (!state().accessibility.enabled) {
            throw DikcizAutomationRequestException(
                ERROR_DISABLED,
                "Remote accessibility actions are disabled; the " +
                    "owner enables the second gate on the phone in " +
                    "Privileged settings (Android accessibility " +
                    "enable alone is not sufficient)",
            )
        }
        requireNotSuspended(actor, FEATURE_ACCESSIBILITY)
    }

    /** Notification second gate, same shape as accessibility. */
    fun requireNotification(actor: DikcizActor?) {
        if (actor?.kind == DikcizActorKind.OwnerUi &&
            actor.lineage.all { it.isOwner }
        ) {
            return
        }
        requireNotCorrupt()
        if (!state().notification.enabled) {
            throw DikcizAutomationRequestException(
                ERROR_DISABLED,
                "Remote notification access is disabled; the owner " +
                    "enables the second gate on the phone in " +
                    "Privileged settings (Android listener access " +
                    "alone is not sufficient)",
            )
        }
        requireNotSuspended(actor, FEATURE_NOTIFICATION)
    }

    fun notificationPolicy(): NotificationPolicy =
        state().notificationPolicy

    /**
     * Non-throwing gate probes for surfaces that collapse or omit
     * instead of failing the whole call (snapshot sections, event
     * delivery, retained replay): exactly [requireAccessibility] /
     * [requireNotification] / [requireShizuku], dormant-holder
     * suspension and corrupt-state failure included, so no surface
     * re-derives a weaker enabled-only check.
     */
    fun accessibilityAllowed(actor: DikcizActor?): Boolean = try {
        requireAccessibility(actor)
        true
    } catch (_: DikcizAutomationRequestException) {
        false
    }

    fun notificationAllowed(actor: DikcizActor?): Boolean = try {
        requireNotification(actor)
        true
    } catch (_: DikcizAutomationRequestException) {
        false
    }

    fun shizukuAllowed(actor: DikcizActor?): Boolean = try {
        requireShizuku(actor)
        true
    } catch (_: DikcizAutomationRequestException) {
        false
    }

    /**
     * Source-side gate state for producers with no actor (the
     * accessibility/notification/media event sources): a disabled
     * or corrupt gate dispatches nothing at all. Per-holder
     * dormant suspension is rechecked at delivery/read time with
     * the receiving actor.
     */
    fun gateEnabled(feature: String): Boolean =
        !isCorrupt() && state().gate(feature).enabled

    // ---- enrolment / caps / confirmation ---------------------------

    val OPERATION_CLASSES = setOf(
        "read", "appState", "permission", "appops", "role",
    )

    internal fun validateEnrolment(enrolment: Enrolment): String? {
        if (!DikcizBridges.isPackageName(enrolment.packageName)) {
            return "enrolment packageName is invalid"
        }
        if (enrolment.operationClass !in OPERATION_CLASSES) {
            return "enrolment operationClass must be one of " +
                OPERATION_CLASSES.sorted()
        }
        val sub = enrolment.subTarget
        return when (enrolment.operationClass) {
            "permission" -> when {
                sub == null || !isPermissionName(sub) ->
                    "permission enrolment requires a permission subTarget"
                else -> null
            }
            "appops" -> when {
                sub == null || sub !in DikcizPrivilegedAllowlist.APPOPS ->
                    "appops enrolment requires an allowlisted op subTarget"
                else -> null
            }
            "role" -> when {
                sub == null || sub !in DikcizPrivilegedAllowlist.ROLES ->
                    "role enrolment requires a role subTarget"
                else -> null
            }
            else -> if (sub != null) {
                "${enrolment.operationClass} enrolment takes no subTarget"
            } else {
                null
            }
        }
    }

    internal fun isPermissionName(value: String): Boolean =
        Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
            .matches(value) && value.length <= 255

    internal fun validateCaps(caps: Caps): String? = when {
        caps.clearDataPerDay !in 0..HARD_CLEAR_DATA_PER_DAY ->
            "clearDataPerDay must be 0..$HARD_CLEAR_DATA_PER_DAY"
        caps.disablePerDay !in 0..HARD_DISABLE_PER_DAY ->
            "disablePerDay must be 0..$HARD_DISABLE_PER_DAY"
        caps.permissionGrantPerDay !in
            0..HARD_PERMISSION_GRANT_PER_DAY ->
            "permissionGrantPerDay must be " +
                "0..$HARD_PERMISSION_GRANT_PER_DAY"
        caps.writesPerHour !in 0..HARD_WRITES_PER_HOUR ->
            "writesPerHour must be 0..$HARD_WRITES_PER_HOUR"
        else -> null
    }

    internal fun validateNotificationPolicy(
        policy: NotificationPolicy,
    ): String? {
        if (policy.defaultMode != MODE_METADATA) {
            // Metadata is the floor for every non-opted-in app;
            // full/hidden are per-app owner decisions only.
            return "defaultMode must be metadata; full and hidden " +
                "are per-app opt-ins"
        }
        for ((packageName, mode) in policy.apps) {
            if (!DikcizBridges.isPackageName(packageName)) {
                return "notification policy package is invalid: $packageName"
            }
            if (mode !in NOTIFICATION_MODES) {
                return "notification policy mode is invalid for $packageName"
            }
        }
        for (packages in listOf(
            policy.replyAllowedApps, policy.actionAllowedApps,
            policy.mediaAllowedApps,
        )) {
            if (packages.any { !DikcizBridges.isPackageName(it) }) {
                return "notification policy allowlist package is invalid"
            }
        }
        if (policy.importantWidgetAddresses.any {
                it.isBlank() || it.length > 160 ||
                    it.any { character -> character.isISOControl() }
            }
        ) {
            return "important widget address is invalid"
        }
        return null
    }

    fun requireEnrolled(
        packageName: String,
        operationClass: String,
        subTarget: String? = null,
    ) {
        if (!state().enrolled(packageName, operationClass, subTarget)) {
            throw DikcizAutomationRequestException(
                ERROR_NOT_ENROLLED,
                "$packageName is not enrolled for $operationClass" +
                    (subTarget?.let { " ($it)" } ?: "") +
                    "; enrolment is a phone-only owner act in " +
                    "Privileged settings",
            )
        }
    }

    /**
     * Atomically spend one write against the hourly bridge cap
     * and, for destructive classes, the daily cap. Spending is
     * recorded before the privileged call: a failed call still
     * spent its slot, so retries cannot multiply past the cap.
     */
    fun spendWrite(
        destructive: String?,
        now: Long = System.currentTimeMillis(),
    ) {
        var failure: String? = null
        update { current ->
            val day = now / 86_400_000L
            var usage = current.usage
            if (usage.day != day) {
                usage = usage.copy(
                    day = day, clearData = 0, disable = 0,
                    permissionGrant = 0,
                )
            }
            if (now - usage.hourWindowStart >= 3_600_000L ||
                usage.hourWindowStart > now
            ) {
                usage = usage.copy(hourWindowStart = now, writes = 0)
            }
            val caps = current.caps
            failure = when {
                usage.writes >= caps.writesPerHour ->
                    "privileged writes cap reached " +
                        "(${caps.writesPerHour}/hour)"
                destructive == "clearData" &&
                    usage.clearData >= caps.clearDataPerDay ->
                    "clearData cap reached (${caps.clearDataPerDay}/day)"
                destructive == "disable" &&
                    usage.disable >= caps.disablePerDay ->
                    "disable cap reached (${caps.disablePerDay}/day)"
                destructive == "permissionGrant" &&
                    usage.permissionGrant >= caps.permissionGrantPerDay ->
                    "permission grant cap reached " +
                        "(${caps.permissionGrantPerDay}/day)"
                else -> null
            }
            if (failure != null) {
                current.copy(usage = usage)
            } else {
                current.copy(
                    usage = usage.copy(
                        writes = usage.writes + 1,
                        clearData = usage.clearData +
                            if (destructive == "clearData") 1 else 0,
                        disable = usage.disable +
                            if (destructive == "disable") 1 else 0,
                        permissionGrant = usage.permissionGrant +
                            if (destructive == "permissionGrant") 1 else 0,
                    ),
                )
            }
        }
        failure?.let {
            throw DikcizAutomationRequestException(ERROR_CAP, it)
        }
    }

    /**
     * Per-call phone confirmation for destructive operations,
     * bound to the operation+target digest and the requesting
     * actor. First call creates (or reuses) a pending record and
     * throws [ERROR_CONFIRMATION] naming its id; the owner
     * approves on the phone; the retry with the same digest and
     * actor claims the approval exactly once. Approvals expire
     * after [CONFIRMATION_TTL_MILLISECONDS] and never transfer
     * between actors or digests.
     */
    fun requireConfirmation(
        actor: DikcizActor?,
        digest: String,
        summary: String,
        now: Long = System.currentTimeMillis(),
    ) {
        val actorLabel = actor?.effective?.label ?: "unknown"
        var pendingId: String? = null
        var claimed = false
        update { current ->
            val live = current.confirmations.filter {
                it.expiresAt > now && it.status != "claimed"
            }
            val approved = live.firstOrNull {
                it.status == "approved" && it.digest == digest &&
                    it.actorLabel == actorLabel
            }
            if (approved != null) {
                claimed = true
                return@update current.copy(
                    confirmations = live.map {
                        if (it.id == approved.id) {
                            it.copy(status = "claimed")
                        } else {
                            it
                        }
                    },
                )
            }
            val existing = live.firstOrNull {
                it.status == "pending" && it.digest == digest &&
                    it.actorLabel == actorLabel
            }
            if (existing != null) {
                pendingId = existing.id
                return@update current.copy(confirmations = live)
            }
            if (live.size >= MAXIMUM_CONFIRMATIONS) {
                pendingId = "full"
                return@update current.copy(confirmations = live)
            }
            val created = Confirmation(
                id = "confirm-" + UUID.randomUUID().toString()
                    .replace("-", "").take(16),
                digest = digest,
                summary = summary.take(200),
                actorLabel = actorLabel,
                createdAt = now,
                expiresAt = now + CONFIRMATION_TTL_MILLISECONDS,
                status = "pending",
            )
            pendingId = created.id
            current.copy(confirmations = live + created)
        }
        if (claimed) return
        throw DikcizAutomationRequestException(
            ERROR_CONFIRMATION,
            "Destructive privileged operation requires per-call " +
                "phone confirmation: $summary. Approve " +
                "confirmation $pendingId in Privileged settings, " +
                "then retry the identical call within " +
                "${CONFIRMATION_TTL_MILLISECONDS / 60_000} minutes",
        )
    }

    fun recordUndo(entry: UndoEntry) {
        update { current ->
            current.copy(
                undoEntries = (current.undoEntries + entry)
                    .takeLast(MAXIMUM_UNDO_ENTRIES),
            )
        }
    }

    fun undoEntry(undoId: String): UndoEntry? =
        state().undoEntries.firstOrNull { it.undoId == undoId }

    internal fun resetForTest(state: State = State()) {
        synchronized(lock) {
            cached = state
            corruptReason = null
        }
    }
}

/**
 * The closed allowlists of the privileged facade. Shared by the
 * app process (validation, enrolment, grants) and the Shizuku
 * user-service process (server-side re-validation): the same
 * constants decide both sides, so the two cannot drift.
 */
internal object DikcizPrivilegedAllowlist {
    /** Never enrolable for destructive classes; hard floor. */
    val CRITICAL_PACKAGES = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "moe.shizuku.privileged.api",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.providers.telephony",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.shell",
        "com.android.bluetooth",
        "com.android.nfc",
    )

    val OWN_PACKAGES = DikcizBridges.OWN_PACKAGES.toSet()

    val APP_STATE_ACTIONS = setOf(
        "disable", "enable", "forceStop", "clearData",
    )
    val PERMISSION_ACTIONS = setOf("grant", "revoke")

    /** Allowlisted app-ops: facade name -> Android op string. */
    val APPOPS = mapOf(
        "runInBackground" to "android:run_in_background",
        "runAnyInBackground" to "android:run_any_in_background",
        "wakeLock" to "android:wake_lock",
        "postNotification" to "android:post_notification",
        "pictureInPicture" to "android:picture_in_picture",
        "startForeground" to "android:start_foreground",
    )
    val APPOP_MODES = mapOf(
        "allow" to 0, // AppOpsManager.MODE_ALLOWED
        "ignore" to 1, // MODE_IGNORED
        "deny" to 2, // MODE_ERRORED
        "default" to 3, // MODE_DEFAULT
    )

    /** Allowlisted roles: facade name -> RoleManager role name. */
    val ROLES = mapOf(
        "home" to "android.app.role.HOME",
        "sms" to "android.app.role.SMS",
        "browser" to "android.app.role.BROWSER",
        "dialer" to "android.app.role.DIALER",
        "assistant" to "android.app.role.ASSISTANT",
    )

    data class SettingSpec(
        val namespace: String,
        val key: String,
        val kind: String,
        val minimum: Double = 0.0,
        val maximum: Double = 0.0,
        val values: Set<String> = emptySet(),
    )

    /**
     * Enumerated settings (R8): one `settingId` enum, each with a
     * typed/range-checked value. Enabled-accessibility-services,
     * enabled-notification-listeners, package-verifier and
     * location-mode settings are permanently out of scope:
     * Shizuku must not be a path to enabling Frecency's own
     * accessibility/listener or weakening install verification.
     * Brightness is excluded (dikciz_system_setting covers it).
     */
    val SETTINGS = mapOf(
        "headsUpNotificationsEnabled" to SettingSpec(
            "global", "heads_up_notifications_enabled", "boolean",
        ),
        "windowAnimationScale" to SettingSpec(
            "global", "window_animation_scale", "scale", 0.0, 5.0,
        ),
        "transitionAnimationScale" to SettingSpec(
            "global", "transition_animation_scale", "scale", 0.0, 5.0,
        ),
        "animatorDurationScale" to SettingSpec(
            "global", "animator_duration_scale", "scale", 0.0, 5.0,
        ),
        "stayOnWhilePluggedIn" to SettingSpec(
            "global", "stay_on_while_plugged_in", "bitmask", 0.0, 7.0,
        ),
        "wifiScanAlwaysEnabled" to SettingSpec(
            "global", "wifi_scan_always_enabled", "boolean",
        ),
        "immersiveModeConfirmations" to SettingSpec(
            "secure", "immersive_mode_confirmations", "enum",
            values = setOf("confirmed", "prompt"),
        ),
    )

    /** Discrete animation-scale steps the facade accepts. */
    val SCALE_STEPS = setOf(0.0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0)

    /** Returns a validation error, or null when the value is sound. */
    internal fun validateSettingValue(
        settingId: String,
        value: Any?,
    ): String? {
        val spec = SETTINGS[settingId]
            ?: return "settingId must be one of ${SETTINGS.keys.sorted()}"
        return when (spec.kind) {
            "boolean" -> if (value is Boolean) {
                null
            } else {
                "$settingId requires a boolean value"
            }
            "scale" -> {
                val number = (value as? Number)?.toDouble()
                when {
                    number == null -> "$settingId requires a number value"
                    number !in SCALE_STEPS ->
                        "$settingId must be one of ${SCALE_STEPS.sorted()}"
                    else -> null
                }
            }
            "bitmask" -> {
                val number = (value as? Number)?.toDouble()
                when {
                    number == null ||
                        number != number.toInt().toDouble() ->
                        "$settingId requires an integer value"
                    number.toInt() !in 0..7 ->
                        "$settingId must be a bitmask 0..7"
                    else -> null
                }
            }
            "enum" -> if (value is String && value in spec.values) {
                null
            } else {
                "$settingId must be one of ${spec.values.sorted()}"
            }
            else -> "unknown setting kind"
        }
    }

    /** Canonical stored string for one validated setting value. */
    internal fun settingStoredValue(
        settingId: String,
        value: Any?,
    ): String {
        val spec = SETTINGS.getValue(settingId)
        return when (spec.kind) {
            "boolean" -> if (value == true) "1" else "0"
            "scale" -> {
                val number = (value as Number).toDouble()
                if (number == number.toInt().toDouble()) {
                    number.toInt().toString() + ".0"
                } else {
                    number.toString()
                }
            }
            "bitmask" -> (value as Number).toInt().toString()
            else -> value.toString()
        }
    }

    /** Inverse of [settingStoredValue] for read-back/undo compare. */
    internal fun settingValueFromStored(
        settingId: String,
        stored: String?,
    ): Any? {
        val spec = SETTINGS[settingId] ?: return null
        if (stored == null) return null
        return when (spec.kind) {
            "boolean" -> stored == "1"
            "scale" -> stored.toDoubleOrNull()
            "bitmask" -> stored.toIntOrNull()
            else -> stored
        }
    }

    internal fun isOwnPackage(packageName: String): Boolean =
        packageName in OWN_PACKAGES

    internal fun isCriticalPackage(packageName: String): Boolean =
        packageName in CRITICAL_PACKAGES || isOwnPackage(packageName)
}
