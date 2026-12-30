package org.fossify.home.dikciz

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.util.AtomicFile
import java.io.File
import java.security.SecureRandom
import java.util.Calendar
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Policy core (design §10.1, R7; tranche T5).
 *
 * Owner-authored declarative rules evaluated in the actor pipeline
 * after classification, grant, token-rule, read-only and safe-mode
 * checks. Policy is restrict-only by construction: evaluation can
 * only turn an already-authorized call into a denial. There is no
 * effect that grants, widens a grant, or skips another check, and
 * the language has no code, regex, arithmetic or string functions —
 * closed vocabularies, bounded counts, O(rules) evaluation.
 *
 * Effects:
 * - `deny`: a matching rule denies (`policy_denied`).
 * - `require`: a matching rule adds conditions that must all hold
 *   (`policy_requirement_unmet`): recent state snapshot, owner
 *   confirmation on the phone, a bound dry run first, a rate limit,
 *   undo journal enabled.
 * - `allow`: allow-with-conditions. If any allow rule targets the
 *   call, at least one must fully match (every predicate known
 *   true) or the call is denied. This only ever narrows.
 *
 * Storage is private security-policy state
 * (`filesDir/control/policy.json`, plus confirmation/rate/key
 * siblings): never in the public config document, never in backup,
 * sync or undo, so a config writer, restore or rollback can neither
 * weaken nor replace it. Authoring is owner-only (owner UI or owner
 * token); explicit `command.policy*` grants and the `commandPolicy`
 * script bucket never delegate it. The emergency disable toggle is
 * phone-only (owner UI actor).
 *
 * Protected recovery commands are always available to the owner:
 * policy evaluation is skipped for them under an owner actor, and
 * validation rejects rules that could match them for owner actors.
 * A rule scoped to non-owner actors may still restrict a protected
 * type for those actors.
 *
 * Fail-closed: unknown predicates/fields/values are rejected at
 * authoring; a stored rule that no longer validates (corrupt or
 * newer build) becomes a matching deny for everything and policy
 * state reports degraded — rules are never skipped. A stored
 * document that cannot be parsed at all, with no last-good copy,
 * denies mutating calls for every actor except the owner UI (and
 * protected recovery) until the owner repairs it.
 */
internal object DikcizPolicy {
    const val TYPE_GET = "policyGet"
    const val TYPE_UPDATE = "policyUpdate"
    const val TYPE_VALIDATE = "policyValidate"
    const val TYPE_SIMULATE = "policySimulate"
    const val TYPE_CONFIRM = "policyConfirm"
    val TYPES = setOf(TYPE_GET, TYPE_UPDATE, TYPE_VALIDATE, TYPE_SIMULATE, TYPE_CONFIRM)

    const val ERROR_DENIED = "policy_denied"
    const val ERROR_REQUIREMENT = "policy_requirement_unmet"
    const val ERROR_CONFLICT = "policy_revision_conflict"

    const val DOCUMENT_VERSION = 1
    const val MAXIMUM_RULES = 64
    const val MAXIMUM_DOCUMENT_BYTES = 128 * 1024
    private const val MAXIMUM_TARGETS_PER_RULE = 64
    private const val MAXIMUM_ACTOR_IDS = 32
    private const val MAXIMUM_PENDING_CONFIRMATIONS = 32
    private const val MAXIMUM_PENDING_PER_ACTOR = 8
    private const val PENDING_CONFIRMATION_MILLISECONDS = 10 * 60 * 1000L
    private const val APPROVED_CONFIRMATION_MILLISECONDS = 120 * 1000L
    private const val DRY_RUN_MILLISECONDS = 10 * 60 * 1000L
    private const val MAXIMUM_DRY_RUN_RECORDS = 64
    private const val MAXIMUM_RATE_EVENTS = 10000
    private const val CLAIM_RECOGNITION_MILLISECONDS = 10 * 60 * 1000L
    private const val NOTIFICATION_CHANNEL = "dikciz-policy"
    const val EXTRA_CONFIRMATION_ID = "eu.psyb0t.dikciz.launcher.POLICY_CONFIRMATION_ID"

    /**
     * EXECUTE is the one committing check per call: rate slots and
     * owner approvals are claimed atomically under [lock], and a
     * re-check carrying the same execution identity recognises its
     * own claim instead of claiming again. PRECHECK is the
     * pre-validation/pre-dispatch check: it creates a pending owner
     * confirmation when that requirement blocks (so the owner has
     * something to approve) but never claims a rate slot or an
     * approval. PROBE is a pure capability probe: no confirmation
     * creation, no claims, no audit.
     */
    enum class Mode { EXECUTE, PRECHECK, PROBE }

    /** A pending owner confirmation created for one tool call. */
    data class PendingConfirmation(
        val id: String,
        val expiresAt: Long,
    )

    /** Outcome of consuming an approved tool confirmation. */
    enum class ConsumeResult {
        CONSUMED,
        NOT_FOUND,
        PENDING,
        EXPIRED,
        ACTOR_MISMATCH,
        COMMAND_MISMATCH,
        DIGEST_MISMATCH,
    }

    /**
     * Semantic IDs of the policy dialog controls (confirmations,
     * emergency toggle). Like agent cards they require a real
     * owner touch: semantic/accessibility/coordinate interaction
     * is refused for every actor.
     */
    fun isPolicySemanticId(semanticId: String): Boolean =
        semanticId.startsWith("policy:")

    /** Recovery surface policy can never take from the owner. */
    val PROTECTED_TYPES = setOf(
        TYPE_GET, TYPE_UPDATE, TYPE_VALIDATE, TYPE_SIMULATE, TYPE_CONFIRM,
        "undoList", "undoPreview", "undoApply",
        "capabilities", "controlStatus", "activityRead",
        "diagnostics", "automationStatus", "remoteAccessInfo",
        "tsnetStatus", "listenerStatus",
    )

    /**
     * Closed family aliases (R7). Each family enumerates command
     * cells and automation-action cells through the registries'
     * policyFamily values, normalised here so `device_control` and
     * `deviceControl` cells are one family. `mutation`/`readOnly`
     * are meta families over the honest cell classification.
     */
    val FAMILIES = setOf(
        "agentCards", "apps", "audit", "automation", "backup", "bridgeRun",
        "appStateMachine", "capabilities", "clipboard", "comms", "config", "contentWrite", "dataSurface",
        "controlKeepalive", "customApps", "dataRead", "deviceControl",
        "inputInjection", "layoutMutation", "navigation", "notificationAct",
        "lifecycle", "playbook", "policy", "privilegedWrite", "searchDocs", "smsSend",
        "t4PrivateState", "t4TriggerValues", "tokens", "uiControl",
        "wrapper", "mutation", "readOnly", "settings",
    )

    /**
     * Policy-only target selector fields beyond the registry's
     * classification discriminators: the applied target of a call
     * (which mode/profile/page/app), so a rule can narrow to one
     * target instead of the whole command type. These never enter
     * cell classification; they only narrow policy matching and
     * are extracted by [selectorsFor] at every check site, so the
     * checked target is the applied target.
     */
    val TARGET_SELECTOR_FIELDS: Map<String, List<String>> = mapOf(
        "contextModeActivate" to listOf("modeId"),
        "profileSwitch" to listOf("profileId"),
        "selectPage" to listOf("pageId"),
        "launchApp" to listOf("component"),
        "dndSet" to listOf("filter"),
        "widgetManage" to listOf("widgetId"),
        "pageManage" to listOf("pageId"),
        // T7: policy can narrow media calls to one target package.
        "mediaControl" to listOf("packageName"),
        // PA4: policy can narrow find-act to one target package.
        "findAct" to listOf("packageName"),
        // T9: policy can narrow playbook/machine calls to one
        // definition id.
        "playbookRun" to listOf("id"),
        "playbookSave" to listOf("id"),
        "playbookDelete" to listOf("id"),
        "playbookActivate" to listOf("id"),
        "appStateMachineAdvance" to listOf("id"),
        "appStateMachineSave" to listOf("id"),
        "appStateMachineDelete" to listOf("id"),
        "appStateMachineActivate" to listOf("id"),
    )

    fun selectorFields(type: String): Set<String> =
        DikcizCommandRegistry.SELECTOR_FIELDS[type].orEmpty().toSet() +
            TARGET_SELECTOR_FIELDS[type].orEmpty()

    /** Registry discriminators plus applied-target selectors. */
    fun selectorsFor(type: String, request: JSONObject?): Map<String, String> {
        val selectors = DikcizCommandRegistry.selectors(type, request)
            .toMutableMap()
        for (field in TARGET_SELECTOR_FIELDS[type].orEmpty()) {
            val value = request?.opt(field)
            selectors[field] = if (value == null || value == JSONObject.NULL) {
                DikcizCommandRegistry.ABSENT
            } else {
                value.toString()
            }
        }
        return selectors
    }

    private fun normalizeFamily(family: String): String = when (family) {
        "device_control" -> "deviceControl"
        "ui_control" -> "uiControl"
        "custom_apps" -> "customApps"
        "search_docs" -> "searchDocs"
        else -> family
    }

    /** Command type <-> automation action twins (R7 warning surface). */
    private val ACTION_TWINS = mapOf(
        "smsSend" to "sendSms",
        "notificationManage" to "notificationControl",
        "mediaControl" to "mediaControl",
        "accessibilityGesture" to "accessibilityGesture",
        "accessibilityGlobalAction" to "accessibilityGlobalAction",
        "accessibilityAction" to "accessibilityAction",
        "profileSwitch" to "switchProfile",
        "launchApp" to "launchApp",
        "selectPage" to "selectPage",
        "appAction" to "appAction",
        "intent" to "explicitIntent",
        "widgetManage" to "patchWidget",
    )

    // Legacy script/rule kinds stay parseable in stored policy
    // documents (runtime removed 0.97.0); they never match an actor.
    private val ACTOR_KINDS = DikcizActorKind.entries.map { it.label }.toSet() +
        setOf("script", "rule")
    private val OWNER_KINDS = setOf("ownerUi", "ownerToken")
    private val ID_PATTERN = Regex("[a-z0-9][a-z0-9-]{0,63}")
    private val PACKAGE_PATTERN = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val TIME_PATTERN = Regex("([01][0-9]|2[0-3]):[0-5][0-9]")

    private val WHEN_KEYS = setOf(
        "timeWindow", "daysOfWeek", "screenOn", "keyguardLocked",
        "phoneInHand", "foregroundPackage", "foregroundPackageIn",
        "activeProfileId", "activeContextModeId", "charging",
        "batteryBelow", "batteryAbove", "safeMode", "grantHeld",
        "mutating",
    )
    private val REQUIRE_KEYS = setOf(
        "snapshotWithinSeconds", "ownerConfirmation", "dryRunFirst",
        "rateLimit", "undoJournalEnabled",
    )
    private val RULE_KEYS = setOf(
        "id", "effect", "enabled", "commands", "families", "actions",
        "actors", "when", "require", "reason",
    )
    private val DOCUMENT_KEYS = setOf("version", "rules", "emergencyDisabled")

    // ---- model -----------------------------------------------------

    internal data class Target(val type: String, val selectors: Map<String, String>)

    internal data class Rule(
        val id: String,
        val effect: String,
        val enabled: Boolean,
        val commands: List<Target>,
        val families: List<String>,
        val actions: List<String>,
        val actorKinds: Set<String>?,
        val actorIds: Set<String>?,
        val whenClause: JSONObject?,
        val requireClause: JSONObject?,
        val reason: String?,
        /** Stored rule failed validation: matches everything, denies. */
        val invalid: Boolean = false,
    )

    internal data class Document(
        val rules: List<Rule>,
        val emergencyDisabled: Boolean,
        val revision: String,
        val raw: JSONObject,
    )

    internal data class State(
        val document: Document?,
        val degraded: Boolean,
        val degradedReason: String?,
        val attached: Boolean,
    )

    private val lock = Any()
    @Volatile private var applicationContext: Context? = null
    @Volatile private var current: Document? = null
    @Volatile private var degradedReason: String? = null
    @Volatile private var storedUnreadable = false
    private var policyKey: ByteArray? = null
    private val rateEvents = mutableListOf<JSONObject>()
    private val confirmations = mutableListOf<JSONObject>()
    private val dryRuns = mutableListOf<JSONObject>()

    fun attach(context: Context) {
        // Private policy/snapshot storage is protected from file
        // commands from the first attach (Application onCreate in
        // production), before any listener can dispatch.
        DikcizFileCommands.attach(context)
        DikcizBackups.attach(context)
        synchronized(lock) {
            val first = applicationContext == null
            applicationContext = context.applicationContext
            if (!first && current != null) return
            loadLocked(context.applicationContext)
        }
    }

    private fun controlDir(context: Context): File =
        File(context.filesDir, "control").apply { mkdirs() }

    private fun loadLocked(context: Context) {
        val dir = controlDir(context)
        policyKey = loadOrCreateKey(File(dir, "policy-key"))
        rateEvents.clear()
        rateEvents += readRecords(File(dir, "policy-rate.json"), "events")
        confirmations.clear()
        confirmations += readRecords(File(dir, "policy-confirmations.json"), "confirmations")
        dryRuns.clear()
        dryRuns += readRecords(File(dir, "policy-dry-runs.json"), "dryRuns")
        val file = File(dir, "policy.json")
        if (!file.isFile) {
            current = emptyDocument()
            degradedReason = null
            storedUnreadable = false
            return
        }
        val text = runCatching {
            if (file.length() > MAXIMUM_DOCUMENT_BYTES) {
                throw IllegalArgumentException("policy document exceeds size cap")
            }
            AtomicFile(file).openRead().use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrElse { exception ->
            // Keep last good if we have one; otherwise fail closed.
            degradedReason = "stored policy unreadable: ${exception.message}"
            if (current == null) storedUnreadable = true
            return
        }
        val parsed = parseStored(text)
        if (parsed == null) {
            degradedReason = "stored policy is not a valid policy document"
            if (current == null) storedUnreadable = true
            return
        }
        current = parsed.first
        degradedReason = parsed.second
        storedUnreadable = false
    }

    private fun loadOrCreateKey(file: File): ByteArray {
        runCatching {
            if (file.isFile) {
                val bytes = AtomicFile(file).openRead().use { it.readBytes() }
                if (bytes.size == 32) return bytes
            }
        }
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        runCatching { writeAtomic(file, bytes) }
        return bytes
    }

    private fun readRecords(file: File, key: String): List<JSONObject> {
        if (!file.isFile || file.length() > 1024 * 1024) return emptyList()
        return runCatching {
            val document = JSONObject(
                AtomicFile(file).openRead().use { it.readBytes().toString(Charsets.UTF_8) },
            )
            val array = document.optJSONArray(key) ?: return emptyList()
            (0 until array.length()).mapNotNull { array.optJSONObject(it) }
        }.getOrDefault(emptyList())
    }

    // detekt: cleanup-rethrow - any atomic-write failure must failWrite before propagating
    @Suppress("TooGenericExceptionCaught")
    private fun writeAtomic(file: File, bytes: ByteArray) {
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

    private fun persistRecordsLocked(name: String, key: String, records: List<JSONObject>) {
        val context = applicationContext ?: return
        runCatching {
            writeAtomic(
                File(controlDir(context), name),
                JSONObject().put(key, JSONArray(records)).toString()
                    .toByteArray(Charsets.UTF_8),
            )
        }
    }

    fun state(): State = synchronized(lock) {
        State(
            document = current,
            degraded = degradedReason != null || storedUnreadable,
            degradedReason = degradedReason,
            attached = applicationContext != null || testAttached,
        )
    }

    internal fun emptyDocument(): Document {
        val raw = JSONObject().put("version", DOCUMENT_VERSION)
            .put("emergencyDisabled", false).put("rules", JSONArray())
        return Document(emptyList(), false, revisionOf(raw), raw)
    }

    internal fun revisionOf(raw: JSONObject): String {
        val canonical = JSONObject()
            .put("version", raw.optInt("version", DOCUMENT_VERSION))
            .put("emergencyDisabled", raw.optBoolean("emergencyDisabled", false))
            .put("rules", raw.optJSONArray("rules") ?: JSONArray())
        return DikcizCanonicalJson.revisionOf(canonical)
    }

    // ---- validation ------------------------------------------------

    internal data class Validation(
        val errors: List<String>,
        val warnings: List<String>,
        val document: Document?,
    )

    /**
     * Strict authoring validation. Unknown anything is an error:
     * a rule the evaluator cannot interpret exactly must never be
     * stored, because at evaluation it would have to guess.
     */
    internal fun validateDocument(raw: JSONObject): Validation {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val keys = raw.keys().asSequence().toSet()
        (keys - DOCUMENT_KEYS).forEach { errors += "unknown document field: $it" }
        if (raw.opt("version") !is Number ||
            (raw.opt("version") as Number).toInt() != DOCUMENT_VERSION ||
            (raw.opt("version") as Number).toDouble() != DOCUMENT_VERSION.toDouble()
        ) {
            errors += "version must be $DOCUMENT_VERSION"
        }
        if (raw.has("emergencyDisabled") && raw.opt("emergencyDisabled") !is Boolean) {
            errors += "emergencyDisabled must be a boolean"
        }
        val rulesArray = raw.optJSONArray("rules")
        if (rulesArray == null) {
            errors += "rules must be an array"
            return Validation(errors, warnings, null)
        }
        if (rulesArray.length() > MAXIMUM_RULES) {
            errors += "at most $MAXIMUM_RULES rules"
        }
        if (raw.toString().toByteArray(Charsets.UTF_8).size > MAXIMUM_DOCUMENT_BYTES) {
            errors += "document exceeds $MAXIMUM_DOCUMENT_BYTES bytes"
        }
        val rules = mutableListOf<Rule>()
        val ids = mutableSetOf<String>()
        for (index in 0 until rulesArray.length()) {
            val ruleJson = rulesArray.optJSONObject(index)
            if (ruleJson == null) {
                errors += "rules[$index] must be an object"
                continue
            }
            val rule = validateRule(ruleJson, errors, warnings) ?: continue
            if (!ids.add(rule.id)) errors += "duplicate rule id: ${rule.id}"
            rules += rule
        }
        if (errors.isNotEmpty()) return Validation(errors, warnings, null)
        val document = Document(
            rules = rules,
            emergencyDisabled = raw.optBoolean("emergencyDisabled", false),
            revision = revisionOf(raw),
            raw = JSONObject(raw.toString()),
        )
        return Validation(errors, warnings, document)
    }

    private fun validateRule(
        raw: JSONObject,
        errors: MutableList<String>,
        warnings: MutableList<String>,
    ): Rule? {
        val before = errors.size
        val id = raw.optString("id")
        val label = if (id.isNotEmpty()) "rule $id" else "rule"
        (raw.keys().asSequence().toSet() - RULE_KEYS).forEach {
            errors += "$label: unknown field: $it"
        }
        if (!ID_PATTERN.matches(id)) {
            errors += "$label: id must match ${ID_PATTERN.pattern}"
        }
        val effect = raw.optString("effect")
        if (effect !in setOf("deny", "require", "allow")) {
            errors += "$label: effect must be deny, require or allow"
        }
        if (raw.has("enabled") && raw.opt("enabled") !is Boolean) {
            errors += "$label: enabled must be a boolean"
        }
        val reason = raw.optString("reason").takeIf { raw.has("reason") }
        if (reason != null && (reason.length > 200 || reason.any(Char::isISOControl))) {
            errors += "$label: reason must be at most 200 printable characters"
        }

        val commands = mutableListOf<Target>()
        raw.optJSONArray("commands")?.let { array ->
            if (array.length() > MAXIMUM_TARGETS_PER_RULE) {
                errors += "$label: at most $MAXIMUM_TARGETS_PER_RULE command targets"
            }
            for (index in 0 until array.length()) {
                when (val entry = array.opt(index)) {
                    is String -> {
                        if (entry !in DikcizCommandRegistry.TYPES) {
                            errors += "$label: unknown command type: $entry"
                        } else {
                            commands += Target(entry, emptyMap())
                            ACTION_TWINS[entry]?.let { twin ->
                                warnings += "$label: command $entry has automation " +
                                    "action twin $twin which this rule does not cover; " +
                                    "add it under actions or use a family"
                            }
                        }
                    }
                    is JSONObject -> {
                        val type = entry.optString("type")
                        val selectorsJson = entry.optJSONObject("selectors")
                        (entry.keys().asSequence().toSet() - setOf("type", "selectors"))
                            .forEach { errors += "$label: unknown target field: $it" }
                        if (type !in DikcizCommandRegistry.TYPES) {
                            errors += "$label: unknown command type: $type"
                        } else if (selectorsJson == null) {
                            errors += "$label: target $type needs a selectors object"
                        } else {
                            val fields = selectorFields(type)
                            val selectors = mutableMapOf<String, String>()
                            for (field in selectorsJson.keys()) {
                                val value = selectorsJson.opt(field)
                                if (field !in fields) {
                                    errors += "$label: $type has no selector field $field"
                                } else if (value !is String || value.isEmpty() ||
                                    value.length > 128
                                ) {
                                    errors += "$label: selector $field must be a short string"
                                } else {
                                    selectors[field] = value
                                }
                            }
                            if (selectors.isEmpty()) {
                                errors += "$label: target $type selectors must not be empty"
                            } else {
                                commands += Target(type, selectors)
                            }
                        }
                    }
                    else -> errors += "$label: commands entries must be strings or objects"
                }
            }
        }
        if (raw.has("commands") && raw.optJSONArray("commands") == null) {
            errors += "$label: commands must be an array"
        }
        val families = stringList(raw, "families", label, errors)
        families.forEach { family ->
            if (family !in FAMILIES) errors += "$label: unknown family: $family"
        }
        val actions = stringList(raw, "actions", label, errors)
        actions.forEach { action ->
            if (action !in DikcizActionRegistry.ACTIONS) {
                errors += "$label: unknown automation action: $action"
            }
        }
        if (commands.isEmpty() && families.isEmpty() && actions.isEmpty()) {
            errors += "$label: at least one of commands, families or actions is required"
        }

        var actorKinds: Set<String>? = null
        var actorIds: Set<String>? = null
        raw.optJSONObject("actors")?.let { actors ->
            (actors.keys().asSequence().toSet() - setOf("kinds", "ids")).forEach {
                errors += "$label: unknown actors field: $it"
            }
            if (actors.has("kinds")) {
                val kinds = stringList(actors, "kinds", label, errors)
                kinds.forEach { kind ->
                    if (kind !in ACTOR_KINDS) errors += "$label: unknown actor kind: $kind"
                }
                if (kinds.isEmpty()) errors += "$label: actors.kinds must not be empty"
                actorKinds = kinds.toSet()
            }
            if (actors.has("ids")) {
                val ids = stringList(actors, "ids", label, errors)
                if (ids.size > MAXIMUM_ACTOR_IDS ||
                    ids.any { it.isEmpty() || it.length > 128 || it.any(Char::isISOControl) }
                ) {
                    errors += "$label: actors.ids must be at most $MAXIMUM_ACTOR_IDS short ids"
                }
                if (ids.isEmpty()) errors += "$label: actors.ids must not be empty"
                actorIds = ids.toSet()
            }
        }
        if (raw.has("actors") && raw.optJSONObject("actors") == null) {
            errors += "$label: actors must be an object"
        }

        val whenClause = raw.optJSONObject("when")
        if (raw.has("when") && whenClause == null) {
            errors += "$label: when must be an object"
        }
        whenClause?.let { validateWhen(it, label, errors) }
        val requireClause = raw.optJSONObject("require")
        if (raw.has("require") && requireClause == null) {
            errors += "$label: require must be an object"
        }
        requireClause?.let { validateRequire(it, label, errors) }
        when (effect) {
            "deny" -> if (requireClause != null) {
                errors += "$label: deny rules must not carry require"
            }
            "allow" -> {
                if (requireClause != null) {
                    errors += "$label: allow rules must not carry require"
                }
                if (whenClause == null || whenClause.length() == 0) {
                    errors += "$label: allow rules need a non-empty when " +
                        "(allow-with-conditions; an unconditional allow is a no-op)"
                }
            }
            "require" -> if (requireClause == null || requireClause.length() == 0) {
                errors += "$label: require rules need a non-empty require"
            }
        }

        // Protected recovery: a rule that could match a protected
        // type for an owner actor is rejected at authoring. Rules
        // scoped away from owner actors may restrict those types
        // for everyone else.
        val couldMatchOwner = actorKinds == null ||
            actorKinds.any { it in OWNER_KINDS }
        if (couldMatchOwner) {
            commands.forEach { target ->
                // restart safe-mode entry and token self-revoke/rotate
                // are protected; other selector values may be ruled.
                val protectedTarget = target.type in PROTECTED_TYPES ||
                    (target.type == "restart" &&
                        target.selectors["safeMode"] != "false") ||
                    (target.type == "remoteTokens" &&
                        target.selectors["action"] !in setOf(
                            "catalog", "list", "create", "update",
                        ))
                if (protectedTarget) {
                    errors += "$label: ${target.type} is a protected recovery " +
                        "command and cannot be targeted for owner actors"
                }
            }
            families.forEach { family ->
                val protectedInFamily = DikcizCommandRegistry.CELLS
                    .filter { normalizeFamily(it.policyFamily) == family }
                    .map { it.type }.toSet().intersect(PROTECTED_TYPES)
                if (protectedInFamily.isNotEmpty()) {
                    errors += "$label: family $family contains protected recovery " +
                        "commands ${protectedInFamily.sorted()} and cannot target " +
                        "owner actors; use exact command types or scope actors"
                }
            }
        }

        if (errors.size > before) return null
        return Rule(
            id = id,
            effect = effect,
            enabled = raw.optBoolean("enabled", true),
            commands = commands,
            families = families,
            actions = actions,
            actorKinds = actorKinds,
            actorIds = actorIds,
            whenClause = whenClause?.let { JSONObject(it.toString()) },
            requireClause = requireClause?.let { JSONObject(it.toString()) },
            reason = reason,
        )
    }

    private fun stringList(
        raw: JSONObject,
        key: String,
        label: String,
        errors: MutableList<String>,
    ): List<String> {
        if (!raw.has(key)) return emptyList()
        val array = raw.optJSONArray(key)
        if (array == null) {
            errors += "$label: $key must be an array of strings"
            return emptyList()
        }
        if (array.length() > MAXIMUM_TARGETS_PER_RULE) {
            errors += "$label: $key has too many entries"
        }
        val values = (0 until array.length()).map { array.opt(it) }
        if (values.any { it !is String }) {
            errors += "$label: $key must be an array of strings"
            return emptyList()
        }
        val strings = values.filterIsInstance<String>()
        if (strings.distinct().size != strings.size) {
            errors += "$label: $key must not contain duplicates"
        }
        return strings
    }

    private fun validateWhen(
        whenClause: JSONObject,
        label: String,
        errors: MutableList<String>,
    ) {
        (whenClause.keys().asSequence().toSet() - WHEN_KEYS).forEach {
            errors += "$label: unknown when predicate: $it"
        }
        whenClause.optJSONObject("timeWindow")?.let { window ->
            (window.keys().asSequence().toSet() - setOf("from", "to")).forEach {
                errors += "$label: unknown timeWindow field: $it"
            }
            val from = window.optString("from")
            val to = window.optString("to")
            if (!TIME_PATTERN.matches(from) || !TIME_PATTERN.matches(to)) {
                errors += "$label: timeWindow from/to must be HH:MM (24h)"
            } else if (from == to) {
                errors += "$label: timeWindow from and to must differ"
            }
        }
        if (whenClause.has("timeWindow") &&
            whenClause.optJSONObject("timeWindow") == null
        ) {
            errors += "$label: timeWindow must be an object"
        }
        whenClause.optJSONArray("daysOfWeek")?.let { days ->
            val values = (0 until days.length()).map { days.opt(it) }
            if (values.isEmpty() || values.any {
                    it !is Number || it.toInt() !in 1..7 ||
                        it.toDouble() != it.toInt().toDouble()
                } || values.distinct().size != values.size
            ) {
                errors += "$label: daysOfWeek must be unique integers 1 (Mon) to 7 (Sun)"
            }
        }
        if (whenClause.has("daysOfWeek") &&
            whenClause.optJSONArray("daysOfWeek") == null
        ) {
            errors += "$label: daysOfWeek must be an array"
        }
        for (key in listOf(
            "screenOn", "keyguardLocked", "phoneInHand", "charging",
            "safeMode", "mutating",
        )) {
            if (whenClause.has(key) && whenClause.opt(key) !is Boolean) {
                errors += "$label: when.$key must be a boolean"
            }
        }
        for (key in listOf("batteryBelow", "batteryAbove")) {
            if (whenClause.has(key)) {
                val value = whenClause.opt(key)
                if (value !is Number || value.toInt() !in 0..100 ||
                    value.toDouble() != value.toInt().toDouble()
                ) {
                    errors += "$label: when.$key must be an integer 0..100"
                }
            }
        }
        if (whenClause.has("foregroundPackage") &&
            !PACKAGE_PATTERN.matches(whenClause.optString("foregroundPackage"))
        ) {
            errors += "$label: when.foregroundPackage must be a package name"
        }
        whenClause.optJSONArray("foregroundPackageIn")?.let { packages ->
            val values = (0 until packages.length()).map { packages.opt(it) }
            if (values.isEmpty() || values.size > 32 || values.any {
                    it !is String || !PACKAGE_PATTERN.matches(it)
                }
            ) {
                errors += "$label: when.foregroundPackageIn must be 1..32 package names"
            }
        }
        if (whenClause.has("foregroundPackageIn") &&
            whenClause.optJSONArray("foregroundPackageIn") == null
        ) {
            errors += "$label: when.foregroundPackageIn must be an array"
        }
        for (key in listOf("activeProfileId", "activeContextModeId", "grantHeld")) {
            if (whenClause.has(key)) {
                val value = whenClause.opt(key)
                if (value !is String || value.isEmpty() || value.length > 128 ||
                    value.any(Char::isISOControl)
                ) {
                    errors += "$label: when.$key must be a short string"
                }
            }
        }
    }

    private fun validateRequire(
        requireClause: JSONObject,
        label: String,
        errors: MutableList<String>,
    ) {
        (requireClause.keys().asSequence().toSet() - REQUIRE_KEYS).forEach {
            errors += "$label: unknown requirement: $it"
        }
        if (requireClause.has("snapshotWithinSeconds")) {
            val value = requireClause.opt("snapshotWithinSeconds")
            if (value !is Number || value.toInt() !in 1..86400 ||
                value.toDouble() != value.toInt().toDouble()
            ) {
                errors += "$label: snapshotWithinSeconds must be an integer 1..86400"
            }
        }
        for (key in listOf("ownerConfirmation", "dryRunFirst", "undoJournalEnabled")) {
            if (requireClause.has(key) && requireClause.opt(key) != true) {
                errors += "$label: require.$key must be true when present"
            }
        }
        requireClause.optJSONObject("rateLimit")?.let { rate ->
            (rate.keys().asSequence().toSet() -
                setOf("maxCalls", "windowSeconds", "scope")).forEach {
                errors += "$label: unknown rateLimit field: $it"
            }
            val maxCalls = rate.opt("maxCalls")
            if (maxCalls !is Number || maxCalls.toInt() !in 1..10000 ||
                maxCalls.toDouble() != maxCalls.toInt().toDouble()
            ) {
                errors += "$label: rateLimit.maxCalls must be an integer 1..10000"
            }
            val window = rate.opt("windowSeconds")
            if (window !is Number || window.toInt() !in 1..86400 ||
                window.toDouble() != window.toInt().toDouble()
            ) {
                errors += "$label: rateLimit.windowSeconds must be an integer 1..86400"
            }
            if (rate.has("scope") &&
                rate.optString("scope") !in setOf("actor", "global")
            ) {
                errors += "$label: rateLimit.scope must be actor or global"
            }
        }
        if (requireClause.has("rateLimit") &&
            requireClause.optJSONObject("rateLimit") == null
        ) {
            errors += "$label: rateLimit must be an object"
        }
    }

    /**
     * Stored-document parse: valid rules apply; a rule that fails
     * validation becomes a synthetic matching deny (R7) and the
     * document reports degraded. Returns null only when the
     * top-level shape is unusable.
     */
    internal fun parseStored(text: String): Pair<Document, String?>? {
        val raw = runCatching {
            DikcizCanonicalJson.parseStrictObject(text)
        }.getOrNull() ?: return null
        if (raw.opt("version") !is Number ||
            (raw.opt("version") as Number).toInt() != DOCUMENT_VERSION
        ) {
            return null
        }
        val rulesArray = raw.optJSONArray("rules") ?: return null
        if (rulesArray.length() > MAXIMUM_RULES) return null
        val rules = mutableListOf<Rule>()
        var degraded: String? = null
        for (index in 0 until rulesArray.length()) {
            val ruleJson = rulesArray.optJSONObject(index)
            val errors = mutableListOf<String>()
            val rule = ruleJson?.let { validateRule(it, errors, mutableListOf()) }
            if (rule == null) {
                degraded = "stored rule ${ruleJson?.optString("id") ?: index} " +
                    "failed validation and denies everything: " +
                    errors.firstOrNull().orEmpty()
                rules += Rule(
                    id = ruleJson?.optString("id")?.takeIf { ID_PATTERN.matches(it) }
                        ?: "invalid-rule-$index",
                    effect = "deny",
                    enabled = true,
                    commands = emptyList(),
                    families = emptyList(),
                    actions = emptyList(),
                    actorKinds = null,
                    actorIds = null,
                    whenClause = null,
                    requireClause = null,
                    reason = "stored policy rule is invalid; failing closed",
                    invalid = true,
                )
            } else {
                rules += rule
            }
        }
        return Document(
            rules = rules,
            emergencyDisabled = raw.optBoolean("emergencyDisabled", false),
            revision = revisionOf(raw),
            raw = raw,
        ) to degraded
    }

    // ---- evaluation ------------------------------------------------

    internal enum class Tri { TRUE, FALSE, UNKNOWN }

    internal data class Call(
        val actor: DikcizActor,
        val commandType: String?,
        val action: String?,
        val request: JSONObject?,
        val readOnly: Boolean,
        val family: String?,
        val selectors: Map<String, String>,
        /** Runtime safe-mode state; null is unknown and fails closed. */
        val safeMode: Boolean?,
        /**
         * Server-generated identity of this one dispatch across its
         * pre-check, committing check and handler re-checks, minted
         * at the dispatch entry and threaded through the command /
         * audit frame (or a synthetic inner-operation id derived
         * from it). Never derived from the client requestId: a
         * replayed requestId is a distinct dispatch. Null means
         * unthreaded — each evaluation then claims afresh and can
         * never recognise another call's claim.
         */
        val executionId: String? = null,
        /** Automation-action discriminator (appAction launch vs uninstall). */
        val discriminator: String? = null,
    ) {
        val targetLabel: String get() = commandType ?: "action:$action"
        val mutating: Boolean get() = !readOnly
    }

    internal data class Decision(
        val allowed: Boolean,
        val code: String?,
        val message: String?,
        val matchedRules: List<JSONObject>,
        val unmet: List<JSONObject>,
        val context: JSONObject,
        val protectedCall: Boolean,
        val emergencyDisabled: Boolean,
        val degraded: Boolean,
        val confirmationId: String?,
        /** True when this EXECUTE claimed (or recognised its claim). */
        val claimed: Boolean,
        val commitKey: String,
    )

    internal fun isProtected(call: Call): Boolean {
        val type = call.commandType ?: return false
        if (type in PROTECTED_TYPES) return true
        if (type == "restart" &&
            call.request?.optBoolean("safeMode", false) == true
        ) {
            return true
        }
        if (type == "remoteTokens") {
            val action = call.request?.optString("action")
            if (action == "revoke" || action == "rotate" ||
                action == "selfDisable"
            ) {
                return true
            }
        }
        return false
    }

    private fun ruleTargets(rule: Rule, call: Call): Boolean {
        if (rule.invalid) return true
        if (call.commandType != null) {
            if (rule.commands.any { target ->
                    target.type == call.commandType &&
                        target.selectors.all { (field, value) ->
                            call.selectors[field] == value
                        }
                }
            ) {
                return true
            }
        }
        if (call.action != null && call.action in rule.actions) return true
        val family = call.family?.let(::normalizeFamily)
        if (family != null && family in rule.families) return true
        if ("mutation" in rule.families && call.mutating) return true
        if ("readOnly" in rule.families && call.readOnly) return true
        return false
    }

    private fun ruleActorMatches(rule: Rule, actor: DikcizActor): Boolean {
        // Effective actor only: a wrapper (job/playbook) identity
        // must neither evade a rule scoped to its origin nor satisfy
        // an allow rule scoped to the wrapper kind.
        val effective = actor.effective
        if (rule.actorKinds != null &&
            effective.kind.label !in rule.actorKinds
        ) {
            return false
        }
        if (rule.actorIds != null &&
            effective.id !in rule.actorIds &&
            actor.policyKey !in rule.actorIds
        ) {
            return false
        }
        return true
    }

    /**
     * Server-side context, gathered lazily: only fields some
     * target-matching rule references are sampled (presence sampling
     * costs sensor time and is never done speculatively). Overrides
     * exist only for simulate and are labelled hypothetical there;
     * real evaluation passes none, so a caller can never supply its
     * own context.
     */
    internal class ContextSnapshot(
        val nowMilliseconds: Long,
        val overrides: JSONObject?,
        val referenced: Set<String>,
    ) {
        private val values = mutableMapOf<String, Any?>()
        val reported = JSONObject()

        fun get(key: String): Any? {
            if (values.containsKey(key)) return values[key]
            val value = if (overrides?.has(key) == true) {
                overrides.opt(key)
            } else {
                sample(key)
            }
            values[key] = value
            reported.put(key, value ?: JSONObject.NULL)
            return value
        }

        private fun sample(key: String): Any? {
            val context = applicationContext
            return when (key) {
                "minutesOfDay", "dayOfWeek" -> {
                    val calendar = Calendar.getInstance()
                    calendar.timeInMillis = nowMilliseconds
                    if (key == "minutesOfDay") {
                        calendar.get(Calendar.HOUR_OF_DAY) * 60 +
                            calendar.get(Calendar.MINUTE)
                    } else {
                        // Calendar: Sunday=1..Saturday=7 -> Mon=1..Sun=7.
                        (calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
                    }
                }
                "screenOn" -> context?.let {
                    it.getSystemService(PowerManager::class.java)?.isInteractive
                }
                "keyguardLocked" -> context?.let {
                    it.getSystemService(KeyguardManager::class.java)
                        ?.isKeyguardLocked
                }
                // Presence sampling removed in 0.53: the key stays
                // accepted in saved documents but never matches.
                "phoneInHand" -> null
                "foregroundPackage" -> context?.let {
                    // Exact source only (R7): accessibility-derived
                    // foreground, never the coarse usage estimate.
                    runCatching {
                        if (DikcizAccessibilityAutomation.isEnabled(it)) {
                            DikcizAccessibilityAutomation.protectedForegroundPackage()
                        } else {
                            null
                        }
                    }.getOrNull()
                }
                "activeProfileId" -> DikcizRuntimeState.profileId
                // Context modes removed in 0.53: accepted, never matches.
                "activeContextModeId" -> null
                "charging", "batteryPercent" -> context?.let {
                    val intent = it.registerReceiver(
                        null, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                    ) ?: return@let null
                    if (key == "charging") {
                        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                        status == BatteryManager.BATTERY_STATUS_CHARGING ||
                            status == BatteryManager.BATTERY_STATUS_FULL
                    } else {
                        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                        if (level < 0 || scale <= 0) null else level * 100 / scale
                    }
                }
                "safeMode" -> DikcizRuntimeState.safeMode
                else -> null
            }
        }
    }

    private fun referencedContextKeys(rules: List<Rule>): Set<String> {
        val keys = mutableSetOf<String>()
        rules.forEach { rule ->
            val whenClause = rule.whenClause ?: return@forEach
            if (whenClause.has("timeWindow")) keys += "minutesOfDay"
            if (whenClause.has("daysOfWeek")) keys += "dayOfWeek"
            for (key in listOf(
                "screenOn", "keyguardLocked", "phoneInHand", "charging",
                "activeProfileId", "activeContextModeId", "safeMode",
            )) {
                if (whenClause.has(key)) keys += key
            }
            if (whenClause.has("foregroundPackage") ||
                whenClause.has("foregroundPackageIn")
            ) {
                keys += "foregroundPackage"
            }
            if (whenClause.has("batteryBelow") || whenClause.has("batteryAbove")) {
                keys += "batteryPercent"
            }
        }
        return keys
    }

    private fun boolTri(value: Any?, expected: Boolean): Tri = when {
        value !is Boolean -> Tri.UNKNOWN
        value == expected -> Tri.TRUE
        else -> Tri.FALSE
    }

    /**
     * Tri-state predicate evaluation. UNKNOWN never counts as a
     * match for allow gates and never counts as a non-match for
     * deny/require rules: missing context fails closed both ways.
     */
    private fun evaluateWhen(
        rule: Rule,
        call: Call,
        context: ContextSnapshot,
    ): Pair<Tri, JSONObject> {
        val whenClause = rule.whenClause
            ?: return Tri.TRUE to JSONObject()
        val detail = JSONObject()
        var result = Tri.TRUE
        fun fold(key: String, tri: Tri) {
            detail.put(key, tri.name.lowercase())
            result = when {
                result == Tri.FALSE || tri == Tri.FALSE -> Tri.FALSE
                result == Tri.UNKNOWN || tri == Tri.UNKNOWN -> Tri.UNKNOWN
                else -> Tri.TRUE
            }
        }
        for (key in whenClause.keys()) {
            when (key) {
                "timeWindow" -> {
                    val window = whenClause.getJSONObject(key)
                    val from = minutes(window.getString("from"))
                    val to = minutes(window.getString("to"))
                    val now = (context.get("minutesOfDay") as? Number)?.toInt()
                    fold(
                        key,
                        when {
                            now == null -> Tri.UNKNOWN
                            from < to -> if (now in from until to) Tri.TRUE else Tri.FALSE
                            else -> if (now >= from || now < to) Tri.TRUE else Tri.FALSE
                        },
                    )
                }
                "daysOfWeek" -> {
                    val days = whenClause.getJSONArray(key)
                    val wanted = (0 until days.length())
                        .map { days.getInt(it) }.toSet()
                    val today = (context.get("dayOfWeek") as? Number)?.toInt()
                    fold(
                        key,
                        when {
                            today == null -> Tri.UNKNOWN
                            today in wanted -> Tri.TRUE
                            else -> Tri.FALSE
                        },
                    )
                }
                "screenOn", "keyguardLocked", "phoneInHand", "charging" ->
                    fold(key, boolTri(context.get(key), whenClause.getBoolean(key)))
                "safeMode" -> fold(
                    key,
                    boolTri(
                        context.overrides?.opt("safeMode") ?: call.safeMode,
                        whenClause.getBoolean(key),
                    ),
                )
                "mutating" -> fold(
                    key,
                    if (call.mutating == whenClause.getBoolean(key)) {
                        Tri.TRUE
                    } else {
                        Tri.FALSE
                    },
                )
                "foregroundPackage" -> {
                    val actual = context.get("foregroundPackage") as? String
                    fold(
                        key,
                        when {
                            actual == null -> Tri.UNKNOWN
                            actual == whenClause.getString(key) -> Tri.TRUE
                            else -> Tri.FALSE
                        },
                    )
                }
                "foregroundPackageIn" -> {
                    val actual = context.get("foregroundPackage") as? String
                    val wanted = whenClause.getJSONArray(key)
                    val set = (0 until wanted.length())
                        .map { wanted.getString(it) }.toSet()
                    fold(
                        key,
                        when {
                            actual == null -> Tri.UNKNOWN
                            actual in set -> Tri.TRUE
                            else -> Tri.FALSE
                        },
                    )
                }
                "activeProfileId", "activeContextModeId" -> {
                    val actual = context.get(key) as? String
                    fold(
                        key,
                        when {
                            actual == null -> Tri.UNKNOWN
                            actual == whenClause.getString(key) -> Tri.TRUE
                            else -> Tri.FALSE
                        },
                    )
                }
                "batteryBelow", "batteryAbove" -> {
                    val percent = (context.get("batteryPercent") as? Number)?.toInt()
                    val bound = whenClause.getInt(key)
                    fold(
                        key,
                        when {
                            percent == null -> Tri.UNKNOWN
                            key == "batteryBelow" ->
                                if (percent < bound) Tri.TRUE else Tri.FALSE
                            else -> if (percent > bound) Tri.TRUE else Tri.FALSE
                        },
                    )
                }
                "grantHeld" -> fold(
                    key,
                    if (actorHoldsGrant(call.actor, whenClause.getString(key))) {
                        Tri.TRUE
                    } else {
                        Tri.FALSE
                    },
                )
                else -> fold(key, Tri.UNKNOWN)
            }
        }
        return result to detail
    }

    private fun minutes(value: String): Int =
        value.substring(0, 2).toInt() * 60 + value.substring(3, 5).toInt()

    private fun actorHoldsGrant(actor: DikcizActor, grant: String): Boolean {
        val effective = actor.effective
        val access = effective.access ?: return false
        if (access.isOwner) return true
        if (grant in access.permissions) return true
        if (grant.startsWith("command.")) {
            val type = grant.removePrefix("command.").substringBefore('.')
            return runCatching {
                DikcizRemotePolicy.permits(access, type, null)
            }.getOrDefault(false)
        }
        return false
    }

    /** One rate requirement to check/claim. */
    private data class RateSpec(
        val ruleId: String,
        val key: String,
        val maxCalls: Int,
        val windowSeconds: Int,
    )

    /** Requirements collected from matched require rules. */
    private class RequirementPlan {
        val unmet = mutableListOf<JSONObject>()
        val rates = mutableListOf<RateSpec>()
        var confirmationRule: Rule? = null
        var confirmationDigest: String? = null
        var confirmationId: String? = null
    }

    /**
     * Full policy decision for one call.
     *
     * EXECUTE claims rate slots and owner approvals atomically
     * under [lock] (check-and-claim is one critical section, so
     * concurrent calls cannot both spend the last slot or the same
     * approval), keyed by the call's execution identity: a
     * re-check of the same call recognises its claim and passes
     * without claiming again, while a distinct call (distinct
     * execution id) claims afresh. PRECHECK creates a pending
     * confirmation when that requirement blocks but claims
     * nothing. PROBE is pure. A dry-run preview records its
     * binding only on EXECUTE and claims nothing.
     */
    internal fun evaluate(
        call: Call,
        mode: Mode,
        document: Document? = null,
        contextOverrides: JSONObject? = null,
        nowMilliseconds: Long = System.currentTimeMillis(),
    ): Decision {
        val state = state()
        val policy = document ?: state.document
        val emergency = policy?.emergencyDisabled == true
        val protectedCall = isProtected(call)
        val commitKey = commitKey(call, policy)
        fun base(
            allowed: Boolean,
            code: String?,
            message: String?,
            matched: List<JSONObject> = emptyList(),
            unmet: List<JSONObject> = emptyList(),
            context: JSONObject = JSONObject(),
            confirmationId: String? = null,
            claimed: Boolean = false,
        ) = Decision(
            allowed, code, message, matched, unmet, context,
            protectedCall, emergency, state.degraded,
            confirmationId, claimed, commitKey,
        )

        // Protected recovery is always available to the owner, and
        // the phone-only emergency disable suspends enforcement.
        if (protectedCall && call.actor.isOwner) return base(true, null, null)
        if (emergency) return base(true, null, null)
        // Fail closed when unattached: production attaches in
        // Application.onCreate before any component can dispatch,
        // so reaching here unattached means the entry point missed
        // attach and no rule set is known to enforce.
        if (document == null && !state.attached) {
            return base(
                false, ERROR_DENIED,
                "policy is not attached; failing closed until the " +
                    "launcher process attaches policy state",
            )
        }

        if (document == null && storedUnreadable) {
            if (call.mutating && call.actor.effective.kind !=
                DikcizActorKind.OwnerUi
            ) {
                return base(
                    false, ERROR_DENIED,
                    "stored policy is unreadable; mutating calls are denied " +
                        "until the owner repairs policy on the phone",
                )
            }
            return base(true, null, null)
        }
        val rules = policy?.rules.orEmpty().filter { it.enabled }
        val targeting = rules.filter {
            ruleTargets(it, call) && ruleActorMatches(it, call.actor)
        }
        if (targeting.isEmpty()) return base(true, null, null)

        val context = ContextSnapshot(
            nowMilliseconds, contextOverrides, referencedContextKeys(targeting),
        )
        val matched = mutableListOf<JSONObject>()
        val dryRunRequest = call.request?.optBoolean("dryRun", false) == true

        // Deny rules: match unless a predicate is known false.
        targeting.filter { it.effect == "deny" }.forEach { rule ->
            val (tri, detail) = evaluateWhen(rule, call, context)
            if (tri != Tri.FALSE) {
                matched += matchedJson(rule, tri, detail)
                return base(
                    false, ERROR_DENIED,
                    "policy rule ${rule.id} denies ${call.targetLabel}" +
                        (rule.reason?.let { ": $it" } ?: "") +
                        if (tri == Tri.UNKNOWN) {
                            " (context unknown; failing closed)"
                        } else {
                            ""
                        },
                    matched, context = context.reported,
                )
            }
        }

        // Allow-with-conditions gate: at least one allow rule must
        // fully match with every predicate known true.
        val allowRules = targeting.filter { it.effect == "allow" }
        if (allowRules.isNotEmpty()) {
            var anyTrue = false
            allowRules.forEach { rule ->
                val (tri, detail) = evaluateWhen(rule, call, context)
                matched += matchedJson(rule, tri, detail)
                if (tri == Tri.TRUE) anyTrue = true
            }
            if (!anyTrue) {
                return base(
                    false, ERROR_DENIED,
                    "policy allow conditions not met for ${call.targetLabel} " +
                        "(rules ${allowRules.joinToString { it.id }})",
                    matched, context = context.reported,
                )
            }
        }

        // Require rules accumulate. A dry-run request is a preview,
        // not the mutation: deny/allow/context rules above still
        // apply, but requirements are reported, not enforced, and
        // nothing claims. The dry run itself is what satisfies a
        // later dryRunFirst requirement.
        val plan = RequirementPlan()
        targeting.filter { it.effect == "require" }.forEach { rule ->
            val (tri, detail) = evaluateWhen(rule, call, context)
            if (tri == Tri.FALSE) return@forEach
            matched += matchedJson(rule, tri, detail)
            val requireClause = rule.requireClause ?: return@forEach
            if (dryRunRequest) {
                plan.unmet += JSONObject().put("ruleId", rule.id)
                    .put("requirement", "dryRunPreview")
                    .put("detail", "requirements not enforced for dry-run preview")
                return@forEach
            }
            checkRequirements(
                rule, requireClause, call, nowMilliseconds, plan,
            )
        }
        if (dryRunRequest) {
            if (mode == Mode.EXECUTE) recordDryRun(call, nowMilliseconds)
            return base(
                true, null, null, matched, plan.unmet, context.reported,
            )
        }
        // Atomic claim: rate/confirmation check-and-claim under one
        // lock. Non-claim requirements were checked above; if any
        // is unmet, nothing claims.
        var claimed = false
        if (plan.unmet.isEmpty() &&
            (plan.rates.isNotEmpty() || plan.confirmationDigest != null)
        ) {
            claimed = claimRequirements(call, mode, nowMilliseconds, plan)
        }
        if (plan.unmet.isNotEmpty()) {
            val first = plan.unmet.first()
            return base(
                false, ERROR_REQUIREMENT,
                "policy requirement unmet for ${call.targetLabel}: " +
                    "${first.optString("requirement")} (rule " +
                    "${first.optString("ruleId")})" +
                    first.optString("detail").takeIf { it.isNotEmpty() }
                        ?.let { " — $it" }.orEmpty(),
                matched, plan.unmet, context.reported, plan.confirmationId,
            )
        }
        return base(
            true, null, null, matched, emptyList(),
            context.reported, plan.confirmationId, claimed,
        )
    }

    private fun matchedJson(
        rule: Rule,
        tri: Tri,
        detail: JSONObject,
    ): JSONObject = JSONObject()
        .put("ruleId", rule.id)
        .put("effect", rule.effect)
        .put("match", tri.name.lowercase())
        .put("predicates", detail)
        .apply { rule.reason?.let { put("reason", it) } }

    /**
     * Claim identity for one call: execution id + commit key,
     * hashed. A call with no execution identity gets a fresh one
     * per EXECUTE, so it can never recognise (or be recognised by)
     * another call's claim.
     */
    private fun claimKey(call: Call): String {
        // Unthreaded calls get a fresh identity per evaluation in
        // every mode: a constant probe/precheck key could recognise
        // a claim it never made.
        val execution = call.executionId ?: "fresh:" + UUID.randomUUID()
        return hmacHex("claim\n$execution\n${commitKey(call, state().document)}")
    }

    private fun checkRequirements(
        rule: Rule,
        requireClause: JSONObject,
        call: Call,
        nowMilliseconds: Long,
        plan: RequirementPlan,
    ) {
        fun miss(requirement: String, detail: String) {
            plan.unmet += JSONObject().put("ruleId", rule.id)
                .put("requirement", requirement).put("detail", detail)
        }
        if (requireClause.has("snapshotWithinSeconds")) {
            val seconds = requireClause.getInt("snapshotWithinSeconds")
            val ok = applicationContext?.let { context ->
                runCatching {
                    DikcizStateSnapshot.recentForPolicy(
                        context, call.actor, seconds, call.family,
                        nowMilliseconds,
                    )
                }.getOrDefault(false)
            } ?: false
            if (!ok) {
                miss(
                    "snapshotWithinSeconds",
                    "no state snapshot by this actor within ${seconds}s with " +
                        "the relevant sections available",
                )
            }
        }
        if (requireClause.optBoolean("undoJournalEnabled", false)) {
            // The undo journal is always enabled (T1); the
            // requirement exists so a rule can state the dependency
            // explicitly. It never blocks.
        }
        if (requireClause.optBoolean("dryRunFirst", false)) {
            if (!dryRunSatisfied(call, nowMilliseconds)) {
                miss(
                    "dryRunFirst",
                    "run the same call with dryRun=true (or policySimulate " +
                        "with recordDryRun as the same actor) first; the " +
                        "binding covers effective actor, canonical " +
                        "arguments and config revision",
                )
            }
        }
        requireClause.optJSONObject("rateLimit")?.let { rate ->
            plan.rates += RateSpec(
                ruleId = rule.id,
                key = rateKey(
                    rule.id, call, rate.optString("scope", "actor"),
                ),
                maxCalls = rate.getInt("maxCalls"),
                windowSeconds = rate.getInt("windowSeconds"),
            )
        }
        if (requireClause.optBoolean("ownerConfirmation", false)) {
            if (plan.confirmationDigest == null) {
                plan.confirmationRule = rule
                plan.confirmationDigest = confirmationDigest(call)
            }
        }
    }

    /**
     * Check-and-claim rate slots and the owner approval under one
     * lock. Returns true when this call holds the claim (freshly
     * claimed on EXECUTE, or recognised as its own earlier claim
     * on a re-check). PRECHECK/PROBE only verify availability;
     * PRECHECK additionally creates the pending confirmation when
     * approval is the blocker. Unmet requirements are appended to
     * the plan; on any miss nothing is claimed.
     */
    private fun claimRequirements(
        call: Call,
        mode: Mode,
        nowMilliseconds: Long,
        plan: RequirementPlan,
    ): Boolean {
        val claimKey = claimKey(call)
        synchronized(lock) {
            pruneRateLocked(nowMilliseconds)
            pruneConfirmationsLocked(nowMilliseconds)
            // Rate availability, excluding this execution's own
            // already-claimed events so the last slot stays usable
            // across the call's re-checks.
            for (spec in plan.rates) {
                val count = rateEvents.count { event ->
                    event.optString("key") == spec.key &&
                        event.optLong("at") >
                        nowMilliseconds - spec.windowSeconds * 1000L &&
                        !isOwnClaim(event, claimKey, nowMilliseconds)
                }
                if (count >= spec.maxCalls) {
                    plan.unmet += JSONObject().put("ruleId", spec.ruleId)
                        .put("requirement", "rateLimit")
                        .put(
                            "detail",
                            "$count calls in the last ${spec.windowSeconds}s " +
                                "(max ${spec.maxCalls})",
                        )
                }
            }
            var approved: JSONObject? = null
            var ownClaim = false
            val digest = plan.confirmationDigest
            if (digest != null) {
                ownClaim = confirmations.any { record ->
                    record.optString("digest") == digest &&
                        record.optString("status") == "claimed" &&
                        record.optString("claimKey") == claimKey &&
                        record.optLong("claimedUntil") > nowMilliseconds
                }
                if (!ownClaim) {
                    approved = confirmations.firstOrNull { record ->
                        record.optString("digest") == digest &&
                            record.optString("status") == "approved" &&
                            record.optLong("approvedUntil") > nowMilliseconds
                    }
                    if (approved == null) {
                        val rule = plan.confirmationRule
                        plan.confirmationId = if (
                            mode != Mode.PROBE && rule != null
                        ) {
                            requestConfirmationLocked(
                                call, rule, digest, nowMilliseconds,
                            )
                        } else {
                            null
                        }
                        plan.unmet += JSONObject()
                            .put("ruleId", rule?.id ?: "")
                            .put("requirement", "ownerConfirmation")
                            .put(
                                "detail",
                                "owner confirmation required on the phone" +
                                    (plan.confirmationId?.let {
                                        " (confirmationId $it)"
                                    } ?: " (probe: no confirmation created)"),
                            )
                    }
                }
            }
            if (plan.unmet.isNotEmpty()) return false
            if (mode != Mode.EXECUTE) return ownClaim
            // Claim: append rate events not already claimed by this
            // execution, and mark the approval claimed by it. The
            // claimed record stays for re-check recognition until
            // the recognition window closes; it can never approve
            // a distinct call.
            var rateChanged = false
            for (spec in plan.rates) {
                val already = rateEvents.any { event ->
                    event.optString("key") == spec.key &&
                        isOwnClaim(event, claimKey, nowMilliseconds)
                }
                if (!already && rateEvents.size < MAXIMUM_RATE_EVENTS) {
                    rateEvents += JSONObject().put("key", spec.key)
                        .put("at", nowMilliseconds)
                        .put("claimKey", claimKey)
                    rateChanged = true
                }
            }
            if (rateChanged) {
                persistRecordsLocked(
                    "policy-rate.json", "events", rateEvents,
                )
            }
            if (approved != null) {
                approved.put("status", "claimed")
                    .put("claimKey", claimKey)
                    .put(
                        "claimedUntil",
                        nowMilliseconds + CLAIM_RECOGNITION_MILLISECONDS,
                    )
                persistRecordsLocked(
                    "policy-confirmations.json", "confirmations",
                    confirmations,
                )
            }
            return true
        }
    }

    private fun isOwnClaim(
        event: JSONObject,
        claimKey: String,
        nowMilliseconds: Long,
    ): Boolean =
        event.optString("claimKey") == claimKey &&
            nowMilliseconds - event.optLong("at") <=
            CLAIM_RECOGNITION_MILLISECONDS

    private fun rateKey(ruleId: String, call: Call, scope: String): String =
        if (scope == "global") {
            ruleId
        } else {
            "$ruleId|${call.actor.policyKey}"
        }

    private fun pruneRateLocked(nowMilliseconds: Long) {
        rateEvents.removeAll {
            it.optLong("at") <= nowMilliseconds - 24 * 60 * 60 * 1000L
        }
    }

    private fun pruneConfirmationsLocked(nowMilliseconds: Long) {
        confirmations.removeAll {
            val expiry = maxOf(
                it.optLong("expiresAt"), it.optLong("approvedUntil"),
                it.optLong("claimedUntil"),
            )
            expiry <= nowMilliseconds
        }
    }

    private fun hmacHex(text: String): String {
        val key = synchronized(lock) { policyKey } ?: ByteArray(32)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return DikcizCanonicalJson.hex(mac.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    /**
     * Confirmation/dry-run binding: canonicalised request (sorted
     * keys, normalised numbers, duplicate keys already rejected by
     * the transport parsers) with the dryRun flag normalised out,
     * bound to actor identity, target and policy revision. Changing
     * any argument, actor or the policy invalidates the binding.
     */
    private fun bindingText(call: Call, includePolicyRevision: Boolean): String {
        val canonical = call.request?.let { request ->
            val copy = JSONObject(request.toString())
            // Transport/preview shape is not part of the call: a
            // policySimulate dry run (no type/requestId) must bind
            // to the same call executed for real (with them), and
            // the pipeline-injected discriminator is bound
            // separately below so simulate and execution agree.
            copy.remove("dryRun")
            copy.remove("requestId")
            copy.remove("autoRequestPermissions")
            copy.remove("type")
            copy.remove("discriminator")
            DikcizCanonicalJson.canonicalize(copy)
        } ?: "{}"
        val revision = if (includePolicyRevision) {
            state().document?.revision ?: "none"
        } else {
            "any"
        }
        return listOf(
            call.actor.policyKey,
            call.actor.effective.kind.label,
            call.targetLabel,
            call.discriminator ?: "",
            revision,
            canonical,
        ).joinToString("\n")
    }

    private fun confirmationDigest(call: Call): String =
        hmacHex(bindingText(call, includePolicyRevision = true))

    private fun commitKey(call: Call, document: Document?): String =
        hmacHex(
            bindingText(call, includePolicyRevision = false) + "\n" +
                (document?.revision ?: "none"),
        )

    /** Caller holds [lock] (claim path); creation dedupes by digest. */
    private fun requestConfirmationLocked(
        call: Call,
        rule: Rule,
        digest: String,
        nowMilliseconds: Long,
    ): String? {
        pruneConfirmationsLocked(nowMilliseconds)
        confirmations.firstOrNull {
            it.optString("digest") == digest &&
                it.optString("status") == "pending"
        }?.let { return it.optString("id") }
        val live = confirmations.filter {
            it.optString("status") == "pending" ||
                it.optString("status") == "approved"
        }
        if (live.size >= MAXIMUM_PENDING_CONFIRMATIONS ||
            live.count { record ->
                record.optString("actorKey")
                    .ifEmpty { record.optString("actor") } ==
                    call.actor.policyKey
            } >= MAXIMUM_PENDING_PER_ACTOR
        ) {
            return null
        }
        val id = UUID.randomUUID().toString()
        val record = JSONObject()
            .put("id", id)
            .put("digest", digest)
            .put("status", "pending")
            .put("actor", call.actor.effective.label)
            .put("actorKey", call.actor.policyKey)
            .put("actorKind", call.actor.effective.kind.label)
            .put("target", call.targetLabel)
            .put("ruleId", rule.id)
            .put("summary", confirmationSummary(call))
            .put("createdAt", nowMilliseconds)
            .put("expiresAt", nowMilliseconds + PENDING_CONFIRMATION_MILLISECONDS)
        confirmations += record
        persistRecordsLocked(
            "policy-confirmations.json", "confirmations", confirmations,
        )
        applicationContext?.let { notifyConfirmation(it, record) }
        return id
    }

    /**
     * Owner-facing summary from projection-safe scalars only: type,
     * selector-ish fields and counts. Free text, bodies,
     * passphrases and file data never reach the notification.
     */
    private fun confirmationSummary(call: Call): String {
        val parts = mutableListOf(call.targetLabel)
        val request = call.request
        if (request != null) {
            for (key in listOf(
                "action", "operation", "mode", "profileId", "contextModeId",
                "pageId", "widgetId", "packageName", "component", "section",
                "dryRun",
            )) {
                val value = request.opt(key)
                if (value is String && value.length <= 80 &&
                    value.none(Char::isISOControl)
                ) {
                    parts += "$key=$value"
                } else if (value is Boolean) {
                    parts += "$key=$value"
                }
            }
            request.optJSONArray("operations")?.let {
                parts += "operations=${it.length()}"
            }
            request.optJSONArray("actions")?.let {
                parts += "actions=${it.length()}"
            }
        }
        // PA4: the owner confirmation names the action, app and
        // searched-for label (findLabel rides only the synthetic
        // inner check request; audit projection excludes it).
        if (request != null) {
            DikcizFindActRequest.confirmationLabel(
                request.optString("findLabel"),
            )?.let { parts += "find='$it'" }
            val nestedAction = request.optJSONObject("action")
                ?.optString("type").orEmpty()
            if (nestedAction.isNotEmpty() &&
                nestedAction.length <= 32 &&
                nestedAction.none(Char::isISOControl)
            ) {
                parts += "action=$nestedAction"
            }
            val find = request.optJSONObject("find")
            val searched = listOf(
                "text", "contentDescription", "viewId", "textHash",
            ).firstNotNullOfOrNull { key ->
                find?.optString(key)?.ifEmpty { null }
            }
            searched?.let {
                DikcizFindActRequest.confirmationLabel(it)
            }?.let { parts += "find='$it'" }
        }
        parts += "by ${call.actor.effective.label}"
        return parts.joinToString(" ")
    }

    private fun notifyConfirmation(context: Context, record: JSONObject) {
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java)
                ?: return
            manager.createNotificationChannel(
                NotificationChannel(
                    NOTIFICATION_CHANNEL, "Policy confirmations",
                    NotificationManager.IMPORTANCE_HIGH,
                ),
            )
            val intent = Intent(context, DikcizHomeActivity::class.java)
                .putExtra(EXTRA_CONFIRMATION_ID, record.optString("id"))
                // B6: authenticated one-time handoff; the extra
                // alone (forgeable by any app) opens nothing.
                .putExtra(
                    DikcizInternalHandoff.EXTRA_TOKEN,
                    DikcizInternalHandoff.mint(
                        context,
                        "policy:" + record.optString("id"),
                    ),
                )
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            val pending = PendingIntent.getActivity(
                context, record.optString("id").hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = Notification.Builder(context, NOTIFICATION_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("Policy confirmation required")
                .setContentText(record.optString("summary"))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            manager.notify(
                DikcizNotificationIds.POLICY_CONFIRMATION, notification,
            )
        }
    }

    private fun recordDryRun(call: Call, nowMilliseconds: Long) {
        val digest = hmacHex(bindingText(call, includePolicyRevision = false))
        val configRevision = applicationContext?.let { context ->
            runCatching {
                DikcizStateSnapshot.currentConfigStructuralRevision(context)
            }.getOrNull()
        }
        synchronized(lock) {
            dryRuns.removeAll {
                it.optLong("expiresAt") <= nowMilliseconds ||
                    it.optString("digest") == digest
            }
            if (dryRuns.size >= MAXIMUM_DRY_RUN_RECORDS) {
                dryRuns.removeAt(0)
            }
            dryRuns += JSONObject()
                .put("digest", digest)
                .put("actor", call.actor.effective.label)
                .put("actorKey", call.actor.policyKey)
                .put("target", call.targetLabel)
                .put("configRevision", configRevision ?: JSONObject.NULL)
                .put("recordedAt", nowMilliseconds)
                .put("expiresAt", nowMilliseconds + DRY_RUN_MILLISECONDS)
            persistRecordsLocked("policy-dry-runs.json", "dryRuns", dryRuns)
        }
    }

    private fun dryRunSatisfied(call: Call, nowMilliseconds: Long): Boolean {
        val digest = hmacHex(bindingText(call, includePolicyRevision = false))
        val record = synchronized(lock) {
            dryRuns.firstOrNull {
                it.optString("digest") == digest &&
                    it.optLong("expiresAt") > nowMilliseconds
            }
        } ?: return false
        val recordedRevision = record.optString("configRevision")
            .takeIf { it.isNotEmpty() }
        if (recordedRevision == null) return true
        val currentRevision = applicationContext?.let { context ->
            runCatching {
                DikcizStateSnapshot.currentConfigStructuralRevision(context)
            }.getOrNull()
        }
        return currentRevision == recordedRevision
    }

    internal fun actionCellFor(
        action: String,
        request: JSONObject?,
    ): DikcizActionCell? {
        val candidates = DikcizActionRegistry.CELLS.filter { it.action == action }
        if (candidates.size <= 1) return candidates.firstOrNull()
        val discriminator = request?.optString("action")
        return candidates.singleOrNull { it.discriminator == discriminator }
            ?: candidates.singleOrNull { it.discriminator == null }
    }

    // ---- pipeline entry --------------------------------------------

    /**
     * Enforce policy for one already grant-authorized call. Throws
     * [DikcizAutomationRequestException] with `policy_denied` /
     * `policy_requirement_unmet` on denial; commits apply at most
     * once per execution (deduplicated through the audit frame,
     * because the pipeline legitimately re-checks nested calls).
     * PROBE mode never commits, never creates confirmations and
     * never audits.
     */
    fun enforce(call: Call, mode: Mode) {
        val decision = evaluate(call, mode)
        if (!decision.allowed) {
            // PRECHECK is a real call's first check, so its denial
            // is audited like EXECUTE; PROBE is a capability query.
            if (mode != Mode.PROBE) {
                DikcizAudit.recordPolicyDenial(
                    call.actor, call.targetLabel,
                    decision.code ?: ERROR_DENIED,
                    decision.message ?: "policy denied",
                )
            }
            throw DikcizAutomationRequestException(
                decision.code ?: ERROR_DENIED,
                decision.message ?: "policy denied",
            )
        }
    }

    /** Policy-only check for direct configured-action sites (gestures). */
    fun requireCommandTarget(
        actor: DikcizActor,
        type: String,
        request: JSONObject? = null,
        safeMode: Boolean? = DikcizRuntimeState.safeMode,
        executionId: String? = null,
    ) {
        val cell = DikcizCommandRegistry.cellFor(
            type, DikcizCommandRegistry.selectors(type, request),
        )
        enforce(
            Call(
                actor, type, null, request,
                readOnly = cell?.readOnly ?: false,
                family = cell?.policyFamily,
                selectors = selectorsFor(type, request),
                safeMode = safeMode,
                executionId = executionId
                    ?: DikcizAuditContext.executionIdFor(type),
            ),
            Mode.EXECUTE,
        )
    }

    fun requireActionTarget(
        actor: DikcizActor,
        action: String,
        request: JSONObject? = null,
        executionId: String? = null,
    ) {
        val cell = actionCellFor(action, request)
        enforce(
            Call(
                actor, null, action, request,
                readOnly = false,
                family = cell?.policyFamily,
                selectors = emptyMap(),
                safeMode = DikcizRuntimeState.safeMode,
                executionId = executionId,
                discriminator = cell?.discriminator,
            ),
            Mode.EXECUTE,
        )
    }

    // ---- commands ----------------------------------------------------

    private fun objectSchema(description: String) = JSONObject()
        .put("type", "object").put("description", description)
    private fun stringSchema(description: String, maximum: Int = 256) =
        JSONObject().put("type", "string").put("maxLength", maximum)
            .put("description", description)
    private fun booleanSchema(description: String) = JSONObject()
        .put("type", "boolean").put("description", description)

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(
            TYPE_GET, "frecency_policy_get",
            "Read the owner policy document (restrict-only rules), its " +
                "revision, degraded state and pending confirmations. " +
                "Owner only; policy state is private and excluded from " +
                "backup, sync and undo.",
            emptyMap(),
        ),
        DikcizNativeCommands.Definition(
            TYPE_UPDATE, "frecency_policy_update",
            "Replace the owner policy document under compare-and-swap: " +
                "expectedRevision must match the current revision from " +
                "frecency_policy_get. Rules only ever restrict existing " +
                "grants; they cannot grant or widen access. Owner only; " +
                "emergencyDisabled is sensitive admin (owner token allowed).",
            mapOf(
                "document" to objectSchema(
                    "{version:1, emergencyDisabled?, rules:[{id, effect:" +
                        "deny|require|allow, enabled?, commands?, families?, " +
                        "actions?, actors?{kinds,ids}, when?, require?, " +
                        "reason?}]}. Closed vocabularies; at most 64 rules.",
                ),
                "expectedRevision" to stringSchema(
                    "Current policy revision (sha256:...) for CAS.", 80,
                ),
            ),
            required = setOf("document", "expectedRevision"),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            TYPE_VALIDATE, "frecency_policy_validate",
            "Validate a candidate policy document without storing it: " +
                "errors, warnings (including automation-action twins a " +
                "command rule does not cover) and the revision it would " +
                "have. Owner only.",
            mapOf(
                "document" to objectSchema("Candidate policy document."),
            ),
            required = setOf("document"),
        ),
        DikcizNativeCommands.Definition(
            TYPE_SIMULATE, "frecency_policy_simulate",
            "Dry-run/explain a policy decision for a command type or " +
                "automation action, optionally as another actor kind with " +
                "hypothetical context overrides or a hypothetical " +
                "document. Overrides are labelled hypothetical and can " +
                "never authorise a real call. Owner only.",
            mapOf(
                "commandType" to stringSchema("Command type to simulate.", 80),
                "action" to stringSchema("Automation action to simulate.", 80),
                "request" to objectSchema(
                    "Request arguments for selector and binding checks.",
                ),
                "actorKind" to stringSchema(
                    "Actor kind to simulate as (closed enum); default caller.",
                    40,
                ),
                "actorId" to stringSchema("Actor id to simulate as.", 128),
                "contextOverrides" to objectSchema(
                    "Hypothetical context: minutesOfDay, dayOfWeek, " +
                        "screenOn, keyguardLocked, phoneInHand, " +
                        "foregroundPackage, activeProfileId, " +
                        "activeContextModeId, charging, batteryPercent, safeMode.",
                ),
                "document" to objectSchema(
                    "Hypothetical policy document instead of the stored one.",
                ),
                "recordDryRun" to booleanSchema(
                    "Record this simulation as the bound dry run for a " +
                        "later dryRunFirst requirement (same actor/arguments).",
                ),
            ),
        ),
        DikcizNativeCommands.Definition(
            TYPE_CONFIRM, "frecency_policy_confirm",
            "Approve or deny a pending policy owner-confirmation. " +
                "Phone UI only; approvals are single-use, bound to the " +
                "exact actor and canonical arguments, and expire in " +
                "120 seconds.",
            mapOf(
                "confirmationId" to stringSchema("Pending confirmation id.", 64),
                "decision" to JSONObject().put("type", "string")
                    .put("enum", JSONArray(listOf("approve", "deny")))
                    .put("description", "approve or deny."),
            ),
            required = setOf("confirmationId", "decision"),
            readOnly = false,
        ),
    )

    private fun requireOwner(actor: DikcizActor?, type: String) {
        if (actor == null || !actor.isOwner ||
            actor.effective.kind !in setOf(
                DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken,
            )
        ) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "$type is owner-only; policy authoring cannot be delegated " +
                    "by grant or scoped token",
            )
        }
    }

    fun execute(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        attach(context)
        requireOwner(actor, type)
        val owner = requireNotNull(actor)
        return when (type) {
            TYPE_GET -> policyGet()
            TYPE_VALIDATE -> {
                val document = request.optJSONObject("document")
                    ?: throw DikcizAutomationRequestException(
                        "invalid_request", "document must be an object",
                    )
                val validation = validateDocument(document)
                JSONObject()
                    .put("valid", validation.errors.isEmpty())
                    .put("errors", JSONArray(validation.errors))
                    .put("warnings", JSONArray(validation.warnings))
                    .put(
                        "revision",
                        validation.document?.revision ?: JSONObject.NULL,
                    )
            }
            TYPE_UPDATE -> policyUpdate(request, owner)
            TYPE_SIMULATE -> policySimulate(request, owner)
            TYPE_CONFIRM -> policyConfirm(request, owner)
            else -> throw DikcizAutomationRequestException(
                "unknown_command", "unknown policy command: $type",
            )
        }
    }

    private fun pendingConfirmationsJson(nowMilliseconds: Long): JSONArray {
        synchronized(lock) {
            pruneConfirmationsLocked(nowMilliseconds)
            return JSONArray(
                confirmations.map { record ->
                    JSONObject()
                        .put("id", record.optString("id"))
                        .put("status", record.optString("status"))
                        .put("actor", record.optString("actor"))
                        .put("actorKind", record.optString("actorKind"))
                        .put("target", record.optString("target"))
                        .put("ruleId", record.optString("ruleId"))
                        .put("summary", record.optString("summary"))
                        .put("createdAt", record.optLong("createdAt"))
                        .put("expiresAt", record.optLong("expiresAt"))
                },
            )
        }
    }

    /**
     * Count of unexpired pending owner-confirmations, for the
     * Muse status widget. Count only: ids, actors and summaries
     * stay in policyGet (owner-only).
     */
    fun pendingConfirmationCount(
        nowMilliseconds: Long = System.currentTimeMillis(),
    ): Int = synchronized(lock) {
        pruneConfirmationsLocked(nowMilliseconds)
        confirmations.count {
            it.optString("status") == "pending"
        }
    }

    fun policyGet(): JSONObject {
        val state = state()
        val document = state.document ?: emptyDocument()
        // Round-trippable document: storage metadata (updatedAt)
        // is not part of the authoring schema.
        val authoring = JSONObject()
            .put("version", DOCUMENT_VERSION)
            .put("emergencyDisabled", document.emergencyDisabled)
            .put(
                "rules",
                document.raw.optJSONArray("rules") ?: JSONArray(),
            )
        return JSONObject()
            .put("document", authoring)
            .put("revision", document.revision)
            .put("ruleCount", document.rules.size)
            .put("emergencyDisabled", document.emergencyDisabled)
            .put("degraded", state.degraded)
            .put("degradedReason", state.degradedReason ?: JSONObject.NULL)
            .put("storedUnreadable", storedUnreadable)
            .put(
                "pendingConfirmations",
                pendingConfirmationsJson(System.currentTimeMillis()),
            )
            .put("protectedTypes", JSONArray(PROTECTED_TYPES.sorted()))
            .put("families", JSONArray(FAMILIES.sorted()))
    }

    /** Owner-only capabilities block; degraded must surface there. */
    fun capabilitiesJson(): JSONObject {
        val state = state()
        return JSONObject()
            .put("attached", state.attached)
            .put("revision", state.document?.revision ?: JSONObject.NULL)
            .put("ruleCount", state.document?.rules?.size ?: 0)
            .put(
                "emergencyDisabled",
                state.document?.emergencyDisabled ?: false,
            )
            .put("degraded", state.degraded)
            .put("degradedReason", state.degradedReason ?: JSONObject.NULL)
    }

    private fun policyUpdate(request: JSONObject, actor: DikcizActor): JSONObject {
        val documentJson = request.optJSONObject("document")
            ?: throw DikcizAutomationRequestException(
                "invalid_request", "document must be an object",
            )
        return updateDocument(
            documentJson, request.optString("expectedRevision"), actor,
        ) { stored ->
            val context = applicationContext
                ?: throw DikcizAutomationRequestException(
                    "unavailable", "policy store is not attached",
                )
            writeAtomic(
                File(controlDir(context), "policy.json"),
                stored.toString().toByteArray(Charsets.UTF_8),
            )
        }
    }

    internal fun updateDocument(
        documentJson: JSONObject,
        expected: String,
        actor: DikcizActor,
        persist: (JSONObject) -> Unit,
    ): JSONObject {
        val existingBefore = synchronized(lock) { current }
        val emergencyOnly = existingBefore != null &&
            documentJson.optBoolean("emergencyDisabled", false) !=
                existingBefore.emergencyDisabled &&
            DikcizCanonicalJson.canonicalize(
                documentJson.optJSONArray("rules") ?: JSONArray(),
            ) == DikcizCanonicalJson.canonicalize(
                existingBefore.raw.optJSONArray("rules") ?: JSONArray(),
            )
        val validation = if (emergencyOnly) {
            // Recovery path: flipping the emergency toggle must not
            // be blocked by the very rules it suspends (degraded
            // stored rules included). Rules are unchanged.
            Validation(
                emptyList(), emptyList(),
                existingBefore.copy(
                    emergencyDisabled = documentJson.optBoolean(
                        "emergencyDisabled", false,
                    ),
                    revision = revisionOf(documentJson),
                ),
            )
        } else {
            validateDocument(documentJson)
        }
        if (validation.errors.isNotEmpty() || validation.document == null) {
            throw DikcizAutomationRequestException(
                "invalid_request",
                "policy document invalid: " +
                    validation.errors.joinToString("; "),
            )
        }
        val next = validation.document
        synchronized(lock) {
            val existing = current ?: emptyDocument()
            if (expected != existing.revision) {
                throw DikcizAutomationRequestException(
                    ERROR_CONFLICT,
                    "policy revision conflict: expected $expected, current " +
                        "${existing.revision}; re-read with policyGet",
                )
            }
            // emergencyDisabled is sensitive admin (owner token
            // allowed, CAS + audit); policyUpdate has no fieldClass
            // fragmentation. Confirmation approval stays phone-only.
            if (!actor.effective.isOwner) {
                throw DikcizAutomationRequestException(
                    DikcizActorPipeline.ERROR_DENIED,
                    "policy administration is owner-only",
                )
            }
            val stored = JSONObject()
                .put("version", DOCUMENT_VERSION)
                .put("emergencyDisabled", next.emergencyDisabled)
                .put("rules", documentJson.optJSONArray("rules") ?: JSONArray())
                .put("updatedAt", System.currentTimeMillis())
            persist(stored)
            // Re-parse what was stored so degraded state stays
            // truthful after an emergency-only flip over invalid
            // rules; a validated document parses clean.
            val reparsed = parseStored(stored.toString())
            current = reparsed?.first ?: next.copy(raw = stored)
            degradedReason = reparsed?.second
            storedUnreadable = false
            // Confirmations bind the old revision; they die with it.
            confirmations.clear()
            persistRecordsLocked(
                "policy-confirmations.json", "confirmations", confirmations,
            )
        }
        return JSONObject()
            .put("revision", next.revision)
            .put("ruleCount", next.rules.size)
            .put("emergencyDisabled", next.emergencyDisabled)
            .put("warnings", JSONArray(validation.warnings))
    }

    private fun policyConfirm(request: JSONObject, actor: DikcizActor): JSONObject =
        confirm(
            request.optString("confirmationId"),
            request.optString("decision"),
            actor,
        )

    internal fun confirm(
        id: String,
        decision: String,
        actor: DikcizActor,
    ): JSONObject {
        if (actor.kind != DikcizActorKind.OwnerUi) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "policyConfirm is phone-UI only; open " +
                    DikcizSettingsPolicy.phoneOnlyPage(TYPE_CONFIRM),
            )
        }
        if (decision !in setOf("approve", "deny")) {
            throw DikcizAutomationRequestException(
                "invalid_request", "decision must be approve or deny",
            )
        }
        val now = System.currentTimeMillis()
        synchronized(lock) {
            pruneConfirmationsLocked(now)
            val record = confirmations.firstOrNull {
                it.optString("id") == id
            } ?: throw DikcizAutomationRequestException(
                "not_found", "no pending confirmation $id",
            )
            if (decision == "deny") {
                confirmations.remove(record)
            } else {
                record.put("status", "approved")
                    .put("approvedUntil", now + APPROVED_CONFIRMATION_MILLISECONDS)
            }
            persistRecordsLocked(
                "policy-confirmations.json", "confirmations", confirmations,
            )
        }
        return JSONObject().put("confirmationId", id).put("decision", decision)
            .put(
                "approvedUntil",
                if (decision == "approve") {
                    now + APPROVED_CONFIRMATION_MILLISECONDS
                } else {
                    JSONObject.NULL
                },
            )
    }

    /**
     * Create (or dedupe) a pending owner confirmation for one tool
     * call that requires owner approval by construction, not by a
     * policy rule (T3-3 B13: `frecency_tasker_persist`). The record
     * rides the same store, caps, notification and phone-UI
     * `policyConfirm` approval path as rule confirmations: pending
     * for [PENDING_CONFIRMATION_MILLISECONDS] (10 minutes), then
     * approved for [APPROVED_CONFIRMATION_MILLISECONDS] (120
     * seconds) once the owner approves on the phone. Returns null
     * when the pending caps are exhausted. The stored digest is
     * HMAC-bound to actor, command and [bindingDigest] under a
     * tool-confirmation domain separator, so a rule confirmation
     * can never satisfy a tool confirmation or vice versa.
     */
    fun createToolConfirmation(
        actorId: String,
        commandType: String,
        bindingDigest: String,
        summary: String,
        nowMilliseconds: Long = System.currentTimeMillis(),
    ): PendingConfirmation? {
        val digest = toolConfirmationDigest(
            actorId, commandType, bindingDigest,
        )
        synchronized(lock) {
            pruneConfirmationsLocked(nowMilliseconds)
            confirmations.firstOrNull { record ->
                record.optBoolean("toolConfirmation") &&
                    record.optString("digest") == digest &&
                    record.optString("status") == "pending"
            }?.let { existing ->
                return PendingConfirmation(
                    existing.optString("id"),
                    existing.optLong("expiresAt"),
                )
            }
            val live = confirmations.filter { record ->
                record.optString("status") == "pending" ||
                    record.optString("status") == "approved"
            }
            if (live.size >= MAXIMUM_PENDING_CONFIRMATIONS ||
                live.count { record ->
                    record.optString("actorKey")
                        .ifEmpty { record.optString("actor") } ==
                        actorId
                } >= MAXIMUM_PENDING_PER_ACTOR
            ) {
                return null
            }
            val id = UUID.randomUUID().toString()
            val expiresAt =
                nowMilliseconds + PENDING_CONFIRMATION_MILLISECONDS
            val record = JSONObject()
                .put("id", id)
                .put("digest", digest)
                .put("bindingDigest", bindingDigest)
                .put("toolConfirmation", true)
                .put("status", "pending")
                .put("actor", actorId)
                .put("actorKey", actorId)
                .put("actorKind", "")
                .put("target", commandType)
                .put("ruleId", "")
                .put(
                    "summary",
                    summary.take(240)
                        .filterNot(Char::isISOControl),
                )
                .put("createdAt", nowMilliseconds)
                .put("expiresAt", expiresAt)
            confirmations += record
            persistRecordsLocked(
                "policy-confirmations.json", "confirmations",
                confirmations,
            )
            applicationContext?.let { notifyConfirmation(it, record) }
            return PendingConfirmation(id, expiresAt)
        }
    }

    /**
     * Consume one approved tool confirmation exactly once. The
     * record must be a tool confirmation (never a rule record),
     * approved on the phone, inside the 120-second approved TTL,
     * and bound to the exact [actorId], [commandType] and
     * [bindingDigest]. Consumption removes the record, so replay
     * of the same id is refused as [ConsumeResult.NOT_FOUND]. A
     * mismatch never consumes the record: the rightful caller can
     * still present it inside the approved window.
     */
    fun consumeToolConfirmation(
        confirmId: String,
        actorId: String,
        commandType: String,
        bindingDigest: String,
        nowMilliseconds: Long = System.currentTimeMillis(),
    ): ConsumeResult {
        synchronized(lock) {
            pruneConfirmationsLocked(nowMilliseconds)
            val record = confirmations.firstOrNull { candidate ->
                candidate.optBoolean("toolConfirmation") &&
                    candidate.optString("id") == confirmId
            } ?: return ConsumeResult.NOT_FOUND
            if (record.optString("actorKey") != actorId) {
                return ConsumeResult.ACTOR_MISMATCH
            }
            if (record.optString("target") != commandType) {
                return ConsumeResult.COMMAND_MISMATCH
            }
            if (record.optString("bindingDigest") != bindingDigest ||
                record.optString("digest") != toolConfirmationDigest(
                    actorId, commandType, bindingDigest,
                )
            ) {
                return ConsumeResult.DIGEST_MISMATCH
            }
            when (record.optString("status")) {
                "pending" -> {
                    return if (
                        record.optLong("expiresAt") > nowMilliseconds
                    ) {
                        ConsumeResult.PENDING
                    } else {
                        ConsumeResult.EXPIRED
                    }
                }
                "approved" -> {
                    if (record.optLong("approvedUntil") <=
                        nowMilliseconds
                    ) {
                        return ConsumeResult.EXPIRED
                    }
                }
                else -> return ConsumeResult.NOT_FOUND
            }
            confirmations.remove(record)
            persistRecordsLocked(
                "policy-confirmations.json", "confirmations",
                confirmations,
            )
            return ConsumeResult.CONSUMED
        }
    }

    private fun toolConfirmationDigest(
        actorId: String,
        commandType: String,
        bindingDigest: String,
    ): String = hmacHex(
        listOf(
            "tool-confirmation", actorId, commandType, bindingDigest,
        ).joinToString("\n"),
    )

    private val OVERRIDE_KEYS = setOf(
        "minutesOfDay", "dayOfWeek", "screenOn", "keyguardLocked",
        "phoneInHand", "foregroundPackage", "activeProfileId",
        "activeContextModeId", "charging", "batteryPercent", "safeMode",
    )

    internal fun policySimulate(request: JSONObject, caller: DikcizActor): JSONObject {
        val commandType = request.optString("commandType").takeIf { it.isNotEmpty() }
        val action = request.optString("action").takeIf { it.isNotEmpty() }
        if ((commandType == null) == (action == null)) {
            throw DikcizAutomationRequestException(
                "invalid_request",
                "exactly one of commandType or action is required",
            )
        }
        if (commandType != null && commandType !in DikcizCommandRegistry.TYPES) {
            throw DikcizAutomationRequestException(
                "invalid_request", "unknown command type: $commandType",
            )
        }
        if (action != null && action !in DikcizActionRegistry.ACTIONS) {
            throw DikcizAutomationRequestException(
                "invalid_request", "unknown automation action: $action",
            )
        }
        val overrides = request.optJSONObject("contextOverrides")
        overrides?.let {
            val unknown = it.keys().asSequence().toSet() - OVERRIDE_KEYS
            if (unknown.isNotEmpty()) {
                throw DikcizAutomationRequestException(
                    "invalid_request",
                    "unknown contextOverrides: ${unknown.sorted()}",
                )
            }
        }
        val hypothetical = request.optJSONObject("document")?.let { documentJson ->
            val validation = validateDocument(documentJson)
            if (validation.document == null) {
                throw DikcizAutomationRequestException(
                    "invalid_request",
                    "hypothetical document invalid: " +
                        validation.errors.joinToString("; "),
                )
            }
            validation.document
        }
        val actor = simulatedActor(request, caller)
        val innerRequest = request.optJSONObject("request")
        val cell = commandType?.let {
            DikcizCommandRegistry.cellFor(
                it, DikcizCommandRegistry.selectors(it, innerRequest),
            )
        }
        val actionCell = action?.let { actionCellFor(it, innerRequest) }
        val call = Call(
            actor = actor,
            commandType = commandType,
            action = action,
            request = innerRequest,
            readOnly = cell?.readOnly ?: false,
            family = cell?.policyFamily ?: actionCell?.policyFamily,
            selectors = commandType?.let {
                selectorsFor(it, innerRequest)
            } ?: emptyMap(),
            safeMode = if (overrides?.has("safeMode") == true) {
                overrides.optBoolean("safeMode")
            } else {
                DikcizRuntimeState.safeMode
            },
            discriminator = actionCell?.discriminator,
        )
        // Grant verdict mirrored without recursing into policy:
        // probe the pipeline with policy temporarily not consulted
        // is not possible, so report the classification/grant layer
        // via the same probe the pipeline exposes for visibility.
        // allowsCommand includes policy; to separate the layers we
        // evaluate policy here and report grantAllowed as the probe
        // result when policy allows, else recompute grant-only.
        val decision = evaluate(
            call, Mode.PROBE, document = hypothetical,
            contextOverrides = overrides,
        )
        val grantAllowed = grantOnlyAllowed(call)
        var recordedDryRun = false
        if (request.optBoolean("recordDryRun", false)) {
            if (hypothetical != null || overrides != null) {
                throw DikcizAutomationRequestException(
                    "invalid_request",
                    "recordDryRun cannot combine with a hypothetical " +
                        "document or context overrides",
                )
            }
            // A recorded dry run pre-satisfies dryRunFirst for its
            // bound effective actor, so it may only be recorded by
            // that actor itself: simulating another actor explains,
            // it never pre-satisfies their requirement.
            if (actor.policyKey != caller.policyKey) {
                throw DikcizAutomationRequestException(
                    "invalid_request",
                    "recordDryRun must be recorded by the actor that " +
                        "will execute the call; simulating another " +
                        "actor cannot pre-satisfy dryRunFirst",
                )
            }
            // Recording is exactly how a dryRunFirst requirement
            // gets satisfied, so that unmet requirement alone does
            // not block recording; any deny or other unmet
            // requirement does. The unmet set must be non-empty:
            // a deny (or allow-gate failure) carries no unmet
            // requirements, and an empty set must not vacuously
            // satisfy "only dryRunFirst".
            val onlyDryRunFirst = decision.unmet.isNotEmpty() &&
                decision.unmet.all {
                    it.optString("requirement") == "dryRunFirst"
                }
            if (!grantAllowed ||
                decision.code == ERROR_DENIED ||
                (!decision.allowed && !onlyDryRunFirst)
            ) {
                throw DikcizAutomationRequestException(
                    decision.code ?: ERROR_DENIED,
                    "cannot record dry run: " +
                        (decision.message ?: "grant layer denies the call"),
                )
            }
            recordDryRun(call, System.currentTimeMillis())
            recordedDryRun = true
        }
        return JSONObject()
            .put("target", call.targetLabel)
            .put("actor", actor.label)
            .put("actorKind", actor.effective.kind.label)
            .put("grantAllowed", grantAllowed)
            .put("policyAllowed", decision.allowed)
            .put("allowed", grantAllowed && decision.allowed)
            .put("code", decision.code ?: JSONObject.NULL)
            .put("message", decision.message ?: JSONObject.NULL)
            .put("matchedRules", JSONArray(decision.matchedRules))
            .put("unmetRequirements", JSONArray(decision.unmet))
            .put("context", decision.context)
            .put("contextHypothetical", overrides != null)
            .put("documentHypothetical", hypothetical != null)
            .put("protected", decision.protectedCall)
            .put("emergencyDisabled", decision.emergencyDisabled)
            .put("degraded", decision.degraded)
            .put("recordedDryRun", recordedDryRun)
            .put(
                "note",
                "simulation only; it never authorises a real call",
            )
    }

    /**
     * Grant-layer verdict without policy, for explain output. This
     * mirrors the pipeline's classification/grant rules coarsely:
     * owner always, scoped via remote policy, widget/custom via
     * cell flags. It is diagnostic only;
     * enforcement always runs the real pipeline.
     */
    private fun grantOnlyAllowed(call: Call): Boolean {
        val actor = call.actor.effective
        if (actor.isOwner) return true
        if (call.commandType != null) {
            val cell = DikcizCommandRegistry.cellFor(
                call.commandType,
                DikcizCommandRegistry.selectors(call.commandType, call.request),
            ) ?: return false
            return when (actor.kind) {
                DikcizActorKind.ScopedToken -> actor.access?.let {
                    DikcizRemotePolicy.permits(it, call.commandType, call.request)
                } ?: false
                DikcizActorKind.HtmlWidget, DikcizActorKind.Gesture ->
                    cell.widgetAllowed
                else -> false
            }
        }
        val cell = actionCellFor(call.action!!, call.request)
            ?: return false
        return when (actor.kind) {
            DikcizActorKind.ScopedToken -> cell.remoteCommandType?.let { type ->
                actor.access?.let {
                    DikcizRemotePolicy.permits(it, type, call.request)
                }
            } ?: false
            DikcizActorKind.HtmlWidget, DikcizActorKind.Gesture ->
                cell.widgetAllowed
            else -> false
        }
    }

    private fun simulatedActor(request: JSONObject, caller: DikcizActor): DikcizActor {
        val kindLabel = request.optString("actorKind").takeIf { it.isNotEmpty() }
            ?: return caller
        val kind = DikcizActorKind.entries.firstOrNull { it.label == kindLabel }
            ?: throw DikcizAutomationRequestException(
                "invalid_request", "unknown actorKind: $kindLabel",
            )
        val id = request.optString("actorId").takeIf { it.isNotEmpty() }
            ?: "simulated"
        return DikcizActor(kind, id)
    }

    // ---- test hooks --------------------------------------------------

    /** Install an in-memory document for unit tests (no storage). */
    internal fun installForTest(document: Document?) {
        synchronized(lock) {
            current = document
            degradedReason = null
            storedUnreadable = false
            if (applicationContext == null) {
                // Mark attached without a context so evaluation runs;
                // storage-backed commits become no-ops.
                testAttached = true
            }
            rateEvents.clear()
            confirmations.clear()
            dryRuns.clear()
            if (policyKey == null) policyKey = ByteArray(32) { 7 }
        }
    }

    @Volatile private var testAttached = false

    internal fun resetForTest() {
        synchronized(lock) {
            current = null
            degradedReason = null
            storedUnreadable = false
            testAttached = false
            rateEvents.clear()
            confirmations.clear()
            dryRuns.clear()
        }
    }
}
