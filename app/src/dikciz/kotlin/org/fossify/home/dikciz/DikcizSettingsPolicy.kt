package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * Server-derived field classification for private-admin updates and
 * the phone-only predicate (settings tranche, design-review
 * blockers 1/2/7).
 *
 * The class is derived from the patch keys actually present, never
 * trusted from the client: a client may declare `fieldClass` as a
 * claim, and a claim that disagrees with the derived class is
 * denied. Absent `fieldClass` is accepted for admin patches only
 * (compatibility with pre-tranche owner clients); enrolment/phone
 * patches without a declaration still require the phone UI actor.
 * Unknown keys at any audited nesting level classify as
 * [FieldClass.Unknown] and are denied for every actor in the
 * pipeline (handlers validate again; this is the classification
 * layer, not a replacement for handler checks).
 *
 * Phone-only (enrolment) rows, exhaustive: bridge enablement /
 * Tasker inbound enablement / Tasker secret rotation, privileged
 * gates (Shizuku/root/accessibility/notification) and target
 * enrolments, data-surface domain enrolments / widget consents /
 * file-index enablement+roots, confirmation approvals, dormant
 * reaffirmation and corrupt-state resets in every domain, policy
 * confirmation, unenrolled tsnet enable. Owner password, listen
 * address and tsnet enrolment/auth-key have no command at all
 * (schema absence), so there is nothing to classify.
 *
 * Admin (sensitive, owner-only, non-delegable) rows: everything
 * else in these patches, including policy emergencyDisabled,
 * privileged caps/notification policy, bridge allowlists and
 * plugin-mapping revocation, lifecycle destinations/passphrase/
 * schedule/heartbeat, data-surface limits/sensor triggers.
 * `policyUpdate` deliberately has no fieldClass fragmentation: the
 * whole document is one admin class.
 */
internal object DikcizSettingsPolicy {
    enum class FieldClass(val label: String) {
        Admin("admin"),
        Enrolment("enrolment"),
        Unknown("unknown"),
    }

    /** Types whose patch is classified here. */
    val CLASSIFIED_TYPES = setOf(
        DikcizBridges.TYPE_UPDATE,
        DikcizPrivileged.TYPE_UPDATE,
        DikcizDataSurface.TYPE_UPDATE,
        DikcizLifecycle.TYPE_UPDATE,
    )

    /**
     * Sensitive settings rows that are owner-only/non-delegable in
     * the pipeline (explicit `command.*` grants are inert for scoped
     * tokens), in addition to the existing per-domain owner-only
     * sets. Declared here so the set is explicit and testable.
     */
    val OWNER_ONLY_SETTINGS_TYPES = setOf(
        "limitsSet",
        "controlPortsSet",
        "tsnetSet",
        "scriptAuthorityManage",
    )

    /**
     * Current-state facts the classifier needs for flip detection.
     * Supplied by the pipeline from live state; handlers re-check
     * inside their update locks against the state actually mutated,
     * so a stale snapshot here can never authorise a flip.
     */
    data class StateSnapshot(
        val bridgeEnabled: Map<String, Boolean> = emptyMap(),
        val taskerInboundEnabled: Boolean = false,
        val tsnetEnrolled: Boolean = false,
    )

    fun liveSnapshot(): StateSnapshot = StateSnapshot(
        bridgeEnabled = runCatching {
            val state = DikcizBridges.state()
            DikcizBridges.BRIDGES.associateWith { state.bridge(it).enabled }
        }.getOrDefault(emptyMap()),
        taskerInboundEnabled = runCatching {
            DikcizBridges.state().taskerInboundEnabled
        }.getOrDefault(false),
        tsnetEnrolled = DikcizTsnetNode.enrolledSnapshot(),
    )

    fun classify(
        type: String,
        request: JSONObject?,
        snapshot: StateSnapshot = StateSnapshot(),
    ): FieldClass {
        if (request == null) return FieldClass.Unknown
        return when (type) {
            DikcizBridges.TYPE_UPDATE -> classifyBridges(request, snapshot)
            DikcizPrivileged.TYPE_UPDATE -> classifyPrivileged(request)
            DikcizDataSurface.TYPE_UPDATE -> classifyDataSurface(request)
            DikcizLifecycle.TYPE_UPDATE -> classifyLifecycle(request)
            else -> FieldClass.Unknown
        }
    }

    /**
     * Whether this (type, request) is a phone-only act. Covers the
     * classified enrolment patches plus the unclassified phone-only
     * commands. The pipeline applies this before the owner branch
     * and requires the direct actor to be the phone UI, so nested
     * wrappers (job/playbook/rule wrapping an owner origin) never
     * satisfy it.
     */
    fun isPhoneOnly(
        type: String,
        request: JSONObject?,
        snapshot: StateSnapshot = StateSnapshot(),
        tsnetEnrolled: Boolean = snapshot.tsnetEnrolled,
    ): Boolean {
        if (type == DikcizPolicy.TYPE_CONFIRM) return true
        if (type == "tsnetSet") {
            // Enrolled: enabled/hostname/tags are sensitive-admin.
            // Unenrolled enable is the enrolment act: phone-only.
            return !tsnetEnrolled && request?.opt("enabled") == true
        }
        if (type in CLASSIFIED_TYPES) {
            return classify(type, request, snapshot) == FieldClass.Enrolment
        }
        return false
    }

    /**
     * Validate a client `fieldClass` claim against the derived
     * class. Returns a denial reason, or null when acceptable.
     * Absent claim: admin patches pass (compat); enrolment patches
     * pass only for the phone UI (checked by the caller/pipeline),
     * so this returns null and the phone predicate decides.
     */
    fun fieldClassClaimError(type: String, request: JSONObject?, derived: FieldClass): String? {
        if (type !in CLASSIFIED_TYPES) return null
        if (request == null || !request.has("fieldClass")) return null
        val claim = request.opt("fieldClass") as? String
            ?: return "fieldClass must be admin or enrolment"
        if (claim != FieldClass.Admin.label && claim != FieldClass.Enrolment.label) {
            return "fieldClass must be admin or enrolment"
        }
        if (derived == FieldClass.Unknown) return "patch has unknown fields"
        if (claim != derived.label) {
            return "fieldClass $claim does not match the patch, which is ${derived.label}"
        }
        return null
    }

    // ---- bridges ----------------------------------------------------

    private val BRIDGE_SECTION_KEYS = mapOf(
        "termux" to setOf("enabled", "allowedRoots"),
        "tasker" to setOf(
            "enabled", "inboundEnabled", "allowedTasks",
            "rotateSecret", "revokePluginMappings",
        ),
        "muse" to setOf("enabled"),
        "share" to setOf("enabled", "destinations", "autoForwardTextDestinationId"),
    )

    private fun classifyBridges(request: JSONObject, snapshot: StateSnapshot): FieldClass {
        val patch = request.optJSONObject("patch") ?: return FieldClass.Unknown
        if (patch.length() == 0) return FieldClass.Unknown
        var result = FieldClass.Admin
        for (key in patch.keys().asSequence()) {
            when (key) {
                "reset" -> {
                    if (patch.opt("reset") !is Boolean) return FieldClass.Unknown
                    if (patch.optBoolean("reset")) result = enrolment(result)
                }
                "reaffirmHolders" -> {
                    val holders = patch.optJSONArray(key) ?: return FieldClass.Unknown
                    if (holders.length() > 0) result = enrolment(result)
                }
                in BRIDGE_SECTION_KEYS -> {
                    val section = patch.optJSONObject(key) ?: return FieldClass.Unknown
                    val allowed = BRIDGE_SECTION_KEYS.getValue(key)
                    if (section.keys().asSequence().any { it !in allowed }) {
                        return FieldClass.Unknown
                    }
                    if (section.has("enabled")) {
                        val enabled = section.opt("enabled") as? Boolean
                            ?: return FieldClass.Unknown
                        val current = snapshot.bridgeEnabled[key]
                        // Unknown current state: presence of the
                        // enablement key is treated as a flip
                        // (fail closed); the handler re-checks the
                        // real flip inside the lock.
                        if (current == null || current != enabled) {
                            result = enrolment(result)
                        }
                    }
                    if (key == "tasker") {
                        if (section.has("inboundEnabled")) {
                            val inbound = section.opt("inboundEnabled") as? Boolean
                                ?: return FieldClass.Unknown
                            if (inbound != snapshot.taskerInboundEnabled) {
                                result = enrolment(result)
                            }
                        }
                        if (section.has("rotateSecret")) {
                            if (section.opt("rotateSecret") !is Boolean) {
                                return FieldClass.Unknown
                            }
                            if (section.optBoolean("rotateSecret")) {
                                result = enrolment(result)
                            }
                        }
                        // revokePluginMappings is admin (narrowing).
                    }
                }
                else -> return FieldClass.Unknown
            }
        }
        return result
    }

    // ---- privileged ---------------------------------------------------

    private val PRIVILEGED_GATE_KEYS = setOf("shizuku", "accessibility", "notification")
    private val PRIVILEGED_CAPS_KEYS = setOf(
        "clearDataPerDay", "disablePerDay", "permissionGrantPerDay", "writesPerHour",
    )
    private val PRIVILEGED_NOTIFICATION_POLICY_KEYS = setOf(
        "defaultMode", "apps", "replyAllowedApps", "actionAllowedApps",
        "mediaAllowedApps", "importantWidgetAddresses",
    )

    private fun classifyPrivileged(request: JSONObject): FieldClass {
        val patch = request.optJSONObject("patch") ?: return FieldClass.Unknown
        if (patch.length() == 0) return FieldClass.Unknown
        var result = FieldClass.Admin
        for (key in patch.keys().asSequence()) {
            when (key) {
                "reset" -> {
                    if (patch.opt("reset") !is Boolean) return FieldClass.Unknown
                    if (patch.optBoolean("reset")) result = enrolment(result)
                }
                in PRIVILEGED_GATE_KEYS -> {
                    val section = patch.optJSONObject(key) ?: return FieldClass.Unknown
                    if (section.keys().asSequence().any { it != "enabled" }) {
                        return FieldClass.Unknown
                    }
                    if (section.has("enabled")) {
                        if (section.opt("enabled") !is Boolean) {
                            return FieldClass.Unknown
                        }
                        // Gate key presence is enrolment-class
                        // regardless of flip direction: the second
                        // gate is the phone act either way.
                        result = enrolment(result)
                    }
                }
                "rootServerAllowed" -> {
                    if (patch.opt(key) !is Boolean) return FieldClass.Unknown
                    result = enrolment(result)
                }
                "enrolments" -> {
                    val enrolments = patch.optJSONArray(key) ?: return FieldClass.Unknown
                    if (!arrayObjectsHaveOnlyKeys(
                            enrolments,
                            setOf("packageName", "operationClass", "subTarget"),
                        )
                    ) {
                        return FieldClass.Unknown
                    }
                    result = enrolment(result)
                }
                "caps" -> {
                    val section = patch.optJSONObject(key) ?: return FieldClass.Unknown
                    if (section.keys().asSequence().any { it !in PRIVILEGED_CAPS_KEYS }) {
                        return FieldClass.Unknown
                    }
                }
                "notificationPolicy" -> {
                    val section = patch.optJSONObject(key) ?: return FieldClass.Unknown
                    if (section.keys().asSequence()
                            .any { it !in PRIVILEGED_NOTIFICATION_POLICY_KEYS }
                    ) {
                        return FieldClass.Unknown
                    }
                }
                "reaffirmHolders" -> {
                    val holders = patch.optJSONArray(key) ?: return FieldClass.Unknown
                    if (holders.length() > 0) result = enrolment(result)
                }
                "confirmations" -> {
                    val section = patch.optJSONObject(key) ?: return FieldClass.Unknown
                    if (section.keys().asSequence().any { it !in setOf("approve", "deny") }) {
                        return FieldClass.Unknown
                    }
                    result = enrolment(result)
                }
                else -> return FieldClass.Unknown
            }
        }
        return result
    }

    // ---- data surface -------------------------------------------------

    private fun classifyDataSurface(request: JSONObject): FieldClass {
        val patch = request.optJSONObject("patch") ?: return FieldClass.Unknown
        if (patch.length() == 0) return FieldClass.Unknown
        var result = FieldClass.Admin
        for (key in patch.keys().asSequence()) {
            when (key) {
                "reset" -> {
                    if (patch.opt("reset") !is Boolean) return FieldClass.Unknown
                    if (patch.optBoolean("reset")) result = enrolment(result)
                }
                "enrolments" -> {
                    val enrolments = patch.optJSONArray(key) ?: return FieldClass.Unknown
                    if (!arrayObjectsHaveOnlyKeys(
                            enrolments, setOf("domain", "read", "write"),
                        )
                    ) {
                        return FieldClass.Unknown
                    }
                    result = enrolment(result)
                }
                "widgetConsents" -> {
                    val consents = patch.optJSONArray(key) ?: return FieldClass.Unknown
                    if (!arrayObjectsHaveOnlyKeys(
                            consents, setOf("widgetAddress", "kind", "enabled"),
                        )
                    ) {
                        return FieldClass.Unknown
                    }
                    result = enrolment(result)
                }
                "fileIndex" -> {
                    val section = patch.optJSONObject(key) ?: return FieldClass.Unknown
                    if (section.keys().asSequence().any {
                            it !in setOf("enabled", "roots", "maximumFiles", "extensions")
                        }
                    ) {
                        return FieldClass.Unknown
                    }
                    if (section.has("enabled") || section.has("roots")) {
                        result = enrolment(result)
                    }
                }
                "sensorTriggers" -> {
                    val triggers = patch.optJSONArray(key) ?: return FieldClass.Unknown
                    if (!arrayObjectsHaveOnlyKeys(
                            triggers,
                            setOf(
                                "id", "kind", "enabled", "mode", "enterThreshold",
                                "exitThreshold", "minimumIntervalMilliseconds",
                            ),
                        )
                    ) {
                        return FieldClass.Unknown
                    }
                }
                else -> return FieldClass.Unknown
            }
        }
        return result
    }

    // ---- lifecycle ------------------------------------------------------

    private val LIFECYCLE_SECTION_KEYS = mapOf(
        "updateSource" to setOf("kind", "url", "checkIntervalHours"),
        "backupTarget" to setOf("kind", "folderPath", "baseUrl", "username", "password"),
        "backupSchedule" to setOf("enabled", "intervalHours", "retention"),
        "heartbeat" to setOf("enabled", "url", "token", "intervalMinutes"),
        "tokenPolicy" to setOf(
            "expiryWarningDays", "rotationAgeDays",
        ),
    )

    private fun classifyLifecycle(request: JSONObject): FieldClass {
        val allowed = LIFECYCLE_SECTION_KEYS.keys + setOf(
            "expectedRevision", "backupPassphrase", "watchPackages",
            "reaffirmHolders", "reset", "fieldClass", "type", "requestId",
            "autoRequestPermissions",
        )
        if (request.keys().asSequence().any { it !in allowed }) {
            return FieldClass.Unknown
        }
        var result = FieldClass.Admin
        var anyField = false
        for ((section, keys) in LIFECYCLE_SECTION_KEYS) {
            if (!request.has(section)) continue
            anyField = true
            val patch = request.optJSONObject(section) ?: return FieldClass.Unknown
            if (patch.keys().asSequence().any { it !in keys }) {
                return FieldClass.Unknown
            }
        }
        if (request.has("backupPassphrase")) {
            anyField = true
            if (request.opt("backupPassphrase") !is String) return FieldClass.Unknown
        }
        if (request.has("watchPackages")) {
            anyField = true
            if (request.optJSONArray("watchPackages") == null) {
                return FieldClass.Unknown
            }
        }
        if (request.has("reaffirmHolders")) {
            anyField = true
            val holders = request.optJSONArray("reaffirmHolders")
                ?: return FieldClass.Unknown
            if (holders.length() > 0) result = enrolment(result)
        }
        if (request.has("reset")) {
            anyField = true
            if (request.opt("reset") !is Boolean) return FieldClass.Unknown
            if (request.optBoolean("reset")) result = enrolment(result)
        }
        if (!anyField) return FieldClass.Unknown
        return result
    }

    private fun enrolment(current: FieldClass): FieldClass =
        if (current == FieldClass.Unknown) current else FieldClass.Enrolment

    private fun arrayObjectsHaveOnlyKeys(array: JSONArray, allowed: Set<String>): Boolean {
        for (index in 0 until array.length()) {
            val entry = array.optJSONObject(index) ?: return false
            if (entry.keys().asSequence().any { it !in allowed }) return false
        }
        return true
    }
}
