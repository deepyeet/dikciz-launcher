package org.fossify.home.dikciz

import android.content.Context
import android.util.AtomicFile
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Privileged surfaces (design §8, R4/R9; tranche T7): the
 * accessibility second gate, the notification-listener second
 * gate with its per-app policy, and (0.93.0) the Shizuku
 * shell-uid bridge gate. The T7 Shizuku facade was removed in
 * 0.52.0; the revived bridge is pure ADB access with no
 * enrolment or facade, and its gate is stored under a new key
 * (`shizukuGate`) so a legacy T7-era enabled flag can never
 * revive it. Legacy state keys are tolerated on parse and
 * dropped on the next save.
 *
 * All of it is security-policy state (design §2.1 P1): private
 * `filesDir/control/privileged.json`, never in the public config
 * document, backup, sync or undo, so a config writer, restore or
 * rollback can neither enable a gate nor widen the notification
 * policy. Every gate defaults off; enabling (and
 * notification-policy edits and dormant-holder reaffirmation) is
 * a phone-only owner-UI act.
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
 * A corrupt state file fails closed: every gate reports disabled
 * and no policy is honoured, until the owner repairs it with a
 * phone-only reset (`privilegedUpdate {reset:true}`).
 */
internal object DikcizPrivileged {
    const val TYPE_GET = "privilegedGet"
    const val TYPE_UPDATE = "privilegedUpdate"
    const val TYPE_ACCESSIBILITY_GESTURE = "accessibilityGesture"
    const val TYPE_ACCESSIBILITY_GLOBAL = "accessibilityGlobalAction"
    const val TYPE_NOTIFICATIONS_IMPORTANT = "notificationsImportant"

    val TYPES = setOf(
        TYPE_GET, TYPE_UPDATE, TYPE_ACCESSIBILITY_GESTURE,
        TYPE_ACCESSIBILITY_GLOBAL, TYPE_NOTIFICATIONS_IMPORTANT,
    )

    /** Owner-only, non-delegable privileged administration. */
    val OWNER_ONLY_TYPES = setOf(TYPE_GET, TYPE_UPDATE)


    const val FEATURE_ACCESSIBILITY = "accessibility"
    const val FEATURE_NOTIFICATION = "notification"
    const val FEATURE_SHIZUKU = "shizuku"
    val FEATURES = listOf(
        FEATURE_ACCESSIBILITY, FEATURE_NOTIFICATION,
        FEATURE_SHIZUKU,
    )

    const val ERROR_DISABLED = "privileged_gate_disabled"
    const val ERROR_NOT_ENROLLED = "privileged_not_enrolled"
    const val ERROR_SUSPENDED = "privileged_grant_suspended"
    const val ERROR_CONFLICT = "privileged_revision_conflict"
    const val ERROR_CORRUPT = "privileged_state_corrupt"

    const val MAXIMUM_REAFFIRMED = 256
    const val MAXIMUM_POLICY_APPS = 256
    const val MAXIMUM_DOCUMENT_BYTES = 512 * 1024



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

    data class State(
        val accessibility: GateState = GateState(),
        val notification: GateState = GateState(),
        val shizuku: GateState = GateState(),
        val notificationPolicy: NotificationPolicy = NotificationPolicy(),
    ) {
        fun gate(feature: String): GateState = when (feature) {
            FEATURE_ACCESSIBILITY -> accessibility
            FEATURE_NOTIFICATION -> notification
            FEATURE_SHIZUKU -> shizuku
            else -> error("unknown privileged feature: $feature")
        }

        fun withGate(feature: String, value: GateState): State =
            when (feature) {
                FEATURE_ACCESSIBILITY -> copy(accessibility = value)
                FEATURE_NOTIFICATION -> copy(notification = value)
                FEATURE_SHIZUKU -> copy(shizuku = value)
                else -> error("unknown privileged feature: $feature")
            }
    }

    fun attach(context: Context) {
        attachedContext = context.applicationContext
        synchronized(lock) { if (cached == null) loadLocked() }
        // Before any component can dispatch a command
        // (DikcizApplication attaches first): a dock-tile
        // epoch from before 0.118 is repaired to now, so
        // the gate suspends pre-existing holders from
        // this process start (D29-1, V-19).
        repairDockEpochs(System.currentTimeMillis())
    }

    /**
     * One-time repair of dock-tile epochs (V-19): an
     * enabled accessibility/notification gate whose epoch
     * is a small counter instead of milliseconds gets
     * [now] as its epoch. Reaffirmations are kept: they
     * were owner decisions about named holders. Idempotent
     * because the repaired epoch is no longer a dock
     * epoch. A gate that first had a proper epoch and was
     * later toggled from the dock differs by milliseconds
     * and cannot be recognised; the changelog advises
     * turning such a gate off and on once.
     */
    // A repair that cannot persist must not crash
    // attach() (Application.onCreate calls it); the
    // stored dock epoch stays, effectiveEpoch keeps
    // suspending every non-reaffirmed holder, and the
    // next attach retries.
    // detekt: fail-closed, see above
    @Suppress("TooGenericExceptionCaught")
    fun repairDockEpochs(now: Long) {
        if (isCorrupt()) return
        fun repaired(feature: String, gate: GateState) =
            if (gate.enabled &&
                DikcizDormancy.isDockEpoch(gate.epoch) &&
                feature in setOf(
                    FEATURE_ACCESSIBILITY, FEATURE_NOTIFICATION,
                )
            ) {
                gate.copy(epoch = now)
            } else {
                gate
            }
        try {
            // Computed inside update's lock from the live
            // state: a captured snapshot could clobber a
            // concurrent disable or reaffirmation.
            update { current ->
                current.copy(
                    accessibility = repaired(
                        FEATURE_ACCESSIBILITY,
                        current.accessibility,
                    ),
                    notification = repaired(
                        FEATURE_NOTIFICATION, current.notification,
                    ),
                )
            }
            // detekt: fail-closed via effectiveEpoch, see above
        } catch (_: Exception) {
            // Fail closed via effectiveEpoch; see above.
        }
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

    // detekt: parse fallback, fail-closed - any read/parse failure is empty privileged state with corrupt class recorded
    @Suppress("TooGenericExceptionCaught")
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
                "notification", "shizukuGate", "notificationPolicy",
                "undoEntries",
            ),
            "privileged",
        )
        if (document.optInt("version", -1) != VERSION) {
            throw IllegalStateException("unsupported privileged version")
        }
        // Legacy Shizuku-era keys (shizuku, rootServerAllowed,
        // enrolments, caps, usage, confirmations, undoEntries)
        // are tolerated above and ignored here — in particular a
        // legacy enabled flag never enables the 0.93.0 bridge;
        // toDocument no longer writes them, so the next save
        // cleans the file.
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
        return State(
            accessibility = parseGate(
                document.optJSONObject("accessibility"),
            ),
            notification = parseGate(
                document.optJSONObject("notification"),
            ),
            shizuku = parseGate(
                document.optJSONObject("shizukuGate"),
            ),
            notificationPolicy = policy,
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
            .put("accessibility", gate(state.accessibility))
            .put("notification", gate(state.notification))
            .put("shizukuGate", gate(state.shizuku))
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
    }

    /** Authoring revision over the whole document. */
    fun revision(state: State = state()): String =
        DikcizBridges.sha256Hex(
            DikcizBridges.canonical(toDocument(state)),
        )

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

    // detekt: cleanup-rethrow - any atomic-write failure must failWrite before propagating
    @Suppress("TooGenericExceptionCaught")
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
     * Dormant-holder suspension for one lineage member
     * (R4), following token ancestry (D29-1, V-9): a
     * post-epoch child of a pre-epoch parent suspends
     * until reaffirmed. [ancestors] is the explicit
     * unit-test seam; null fetches through the attached
     * context, and unreadable lineage fails closed.
     * Owner members never suspend.
     */
    internal fun memberSuspended(
        member: DikcizActor,
        feature: String,
        gate: GateState,
        ancestors: List<Pair<String, Long>>? = null,
    ): Boolean {
        val epoch = DikcizDormancy.effectiveEpoch(
            feature, gate.enabled, gate.epoch,
        )
        if (ancestors != null) {
            if (member.isOwner ||
                member.kind != DikcizActorKind.ScopedToken
            ) {
                return false
            }
            return DikcizDormancy.tokenSuspended(
                member.access?.id ?: member.id,
                member.access?.createdAt ?: 0,
                ancestors, epoch, gate.reaffirmedHolders,
            )
        }
        return DikcizDormancy.memberSuspended(
            member, epoch, gate.reaffirmedHolders,
            attachedContext,
        )
    }

    private fun requireNotSuspended(actor: DikcizActor?, feature: String) {
        val gate = state().gate(feature)
        for (member in actor?.lineage.orEmpty()) {
            if (memberSuspended(member, feature, gate)) {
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
                    "reset it from " +
                    DikcizSettingsPolicy.phoneOnlyPage(TYPE_UPDATE),
            )
        }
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
                    "Accessibility, notifications and Shizuku (Android accessibility " +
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
                    "Accessibility, notifications and Shizuku (Android listener access " +
                    "alone is not sufficient)",
            )
        }
        requireNotSuspended(actor, FEATURE_NOTIFICATION)
    }

    /**
     * Shizuku bridge gate (0.93.0): remote/script actors need
     * the phone-only toggle beyond Shizuku's own grant. A
     * direct owner-UI touch is local recovery (force-stop from
     * the action sheet) and stays available; the live server
     * checks (running, permission, shell uid) still apply in
     * [DikcizShizukuClient] for every actor.
     */
    fun requireShizuku(actor: DikcizActor?) {
        if (actor?.kind == DikcizActorKind.OwnerUi &&
            actor.lineage.all { it.isOwner }
        ) {
            return
        }
        requireNotCorrupt()
        if (!state().shizuku.enabled) {
            throw DikcizAutomationRequestException(
                ERROR_DISABLED,
                "The Shizuku shell bridge is disabled; the owner " +
                    "enables it on the phone (dock Shizuku tile or " +
                    "Accessibility, notifications and Shizuku). Shizuku's own grant " +
                    "alone is not sufficient",
            )
        }
        requireNotSuspended(actor, FEATURE_SHIZUKU)
    }

    fun notificationPolicy(): NotificationPolicy =
        state().notificationPolicy

    /**
     * Non-throwing gate probes for surfaces that collapse or omit
     * instead of failing the whole call (snapshot sections, event
     * delivery, retained replay): exactly [requireAccessibility] /
     * [requireNotification], dormant-holder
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


    /**
     * Source-side gate state for producers with no actor (the
     * accessibility/notification/media event sources): a disabled
     * or corrupt gate dispatches nothing at all. Per-holder
     * dormant suspension is rechecked at delivery/read time with
     * the receiving actor.
     */
    fun gateEnabled(feature: String): Boolean =
        DikcizPowerMode.isOn() && !isCorrupt() && state().gate(feature).enabled

    // ---- notification policy ------------------------------------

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

    internal fun resetForTest(state: State = State()) {
        synchronized(lock) {
            cached = state
            corruptReason = null
        }
    }

    internal fun installCorruptForTest(reason: String = "test") {
        synchronized(lock) {
            cached = State()
            corruptReason = reason
        }
    }
}

