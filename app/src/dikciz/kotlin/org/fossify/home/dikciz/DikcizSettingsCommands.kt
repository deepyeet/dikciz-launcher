package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * Settings tranche command definitions and strict request parsers.
 * Handlers live in DikcizHomeActivity (they need config, ports and
 * tsnet state); everything here is pure and unit-testable.
 *
 * Authority split (design blockers 3/4/7):
 *  - logging/limits/appearance gets: launcher.read.v5.
 *  - loggingSet, appearanceSet(widgetDefault|background):
 *    launcher.edit.v6, hard caps enforced here and by whole-config
 *    validation.
 *  - limitsSet, controlPortsSet, tsnetSet, scriptAuthorityManage:
 *    sensitive, owner-only, explicit grants inert for scoped tokens.
 *  - scriptManage: sensitive explicit grant (delegable, never in a
 *    bundle, never connector-allowlisted).
 *  - appearance themeFile: get is explicit-grant only (scope guard);
 *    write is omitted this tranche (no undo pre-image for theme
 *    files), so appearanceSet scope=themeFile always fails closed.
 *  - controlPortsSet has no listen-address field by construction:
 *    the address is phone-only.
 *  - tsnetSet has no auth-key field by construction: enrolment is
 *    phone-only; unenrolled enable is phone-only in the pipeline.
 */
internal object DikcizSettingsCommands {
    const val TYPE_LOGGING_GET = "loggingGet"
    const val TYPE_LOGGING_SET = "loggingSet"
    const val TYPE_LIMITS_GET = "limitsGet"
    const val TYPE_LIMITS_SET = "limitsSet"
    const val TYPE_APPEARANCE_GET = "appearanceGet"
    const val TYPE_APPEARANCE_SET = "appearanceSet"
    const val TYPE_SCRIPT_MANAGE = "scriptManage"
    const val TYPE_SCRIPT_AUTHORITY = "scriptAuthorityManage"
    const val TYPE_PORTS_GET = "controlPortsGet"
    const val TYPE_PORTS_SET = "controlPortsSet"
    const val TYPE_TSNET_SET = "tsnetSet"

    val TYPES = setOf(
        TYPE_LOGGING_GET, TYPE_LOGGING_SET, TYPE_LIMITS_GET,
        TYPE_LIMITS_SET, TYPE_APPEARANCE_GET, TYPE_APPEARANCE_SET,
        TYPE_SCRIPT_MANAGE, TYPE_SCRIPT_AUTHORITY, TYPE_PORTS_GET,
        TYPE_PORTS_SET, TYPE_TSNET_SET,
    )

    val APPEARANCE_SCOPES = listOf("widgetDefault", "background", "themeFile")
    val SCRIPT_ACTIONS = listOf("create", "update", "delete", "enable", "setSource")
    val AUTHORITY_ACTIONS = listOf(
        "policyUpsert", "policyDelete",
        "subscriptionUpsert", "subscriptionDelete",
    )

    private fun text(maximum: Int, description: String? = null): JSONObject =
        JSONObject().put("type", "string").put("maxLength", maximum)
            .apply { description?.let { put("description", it) } }

    private fun enumeration(vararg values: String): JSONObject =
        text(64).put("enum", JSONArray(values.toList()))

    private fun obj(description: String): JSONObject =
        JSONObject().put("type", "object").put("description", description)

    private fun bool(): JSONObject = JSONObject().put("type", "boolean")

    private fun integer(minimum: Int, maximum: Int): JSONObject =
        JSONObject().put("type", "integer").put("minimum", minimum)
            .put("maximum", maximum)

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(
            TYPE_LOGGING_GET, "dikciz_logging_get",
            "Read launcher logging configuration (level, retention, " +
                "size cap, script-error notification policy) with the " +
                "config revision. launcher.read.v5. Works in safe mode.",
            emptyMap(), readOnly = true, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_LOGGING_SET, "dikciz_logging_set",
            "Update launcher logging configuration. launcher.edit.v6. " +
                "fields: level debug|info|warn|error, retentionDays " +
                "1..90, maxTotalBytes 65536..134217728, " +
                "notifyOnScriptError, " +
                "scriptErrorNotificationMinimumIntervalMilliseconds " +
                "10000..3600000. Hard caps are enforced server-side. " +
                "Optional expectedConfigRevision CAS; undo-journalled.",
            mapOf(
                "fields" to obj("Partial logging fields; unknown keys rejected."),
                "expectedConfigRevision" to text(128),
            ),
            setOf("fields"), readOnly = false, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_LIMITS_GET, "dikciz_limits_get",
            "Read launcher resource limits with the config revision. " +
                "launcher.read.v5. Works in safe mode.",
            emptyMap(), readOnly = true, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_LIMITS_SET, "dikciz_limits_set",
            "Update launcher resource limits. Sensitive and owner-only: " +
                "explicit grants are inert for scoped tokens. fields: " +
                "maxConfigBytes, maxComponentCharacters, " +
                "maxHtmlWidgetDocumentBytes, maxHtmlWidgetsPerPage, " +
                "maxIdentifierCharacters, maxPages, maxTextCharacters, " +
                "maxTitleCharacters, maxWidgetsPerPage. Whole-config " +
                "validation applies, so existing content must still fit. " +
                "Optional expectedConfigRevision CAS; undo-journalled.",
            mapOf(
                "fields" to obj("Partial limits fields; unknown keys rejected."),
                "expectedConfigRevision" to text(128),
            ),
            setOf("fields"), readOnly = false, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_APPEARANCE_GET, "dikciz_appearance_get",
            "Read appearance by scope: widgetDefault (default widget " +
                "style), background (launcher background), themeFile " +
                "(one theme document by themeId; explicit " +
                "command.appearanceGet grant only, never bundle " +
                "authority). launcher.read.v5 for the first two scopes.",
            mapOf(
                "scope" to enumeration(*APPEARANCE_SCOPES.toTypedArray()),
                "themeId" to text(128),
            ),
            setOf("scope"), readOnly = true, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_APPEARANCE_SET, "dikciz_appearance_set",
            "Write appearance by scope: widgetDefault or background " +
                "(launcher.edit.v6). document is the style/background " +
                "object; clear=true resets background to none or the " +
                "widget default style to factory. scope=themeFile is " +
                "refused: theme-file write has no undo pre-image this " +
                "tranche. Optional expectedConfigRevision CAS; " +
                "undo-journalled.",
            mapOf(
                "scope" to enumeration(*APPEARANCE_SCOPES.toTypedArray()),
                "document" to obj("Style or background document."),
                "clear" to bool(),
                "expectedConfigRevision" to text(128),
            ),
            setOf("scope"), readOnly = false, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_SCRIPT_MANAGE, "dikciz_script_manage",
            "Manage script records: create, update, delete, enable, " +
                "setSource. Sensitive explicit command.scriptManage " +
                "grant only; no bundle. Source is syntax-checked " +
                "before save. Automation policy/subscription authority " +
                "is separate and owner-only (dikciz_script_authority). " +
                "record: {title, enabled, language lua|javascript, " +
                "apiVersion}. Optional expectedConfigRevision CAS; " +
                "undo-journalled.",
            mapOf(
                "action" to enumeration(*SCRIPT_ACTIONS.toTypedArray()),
                "id" to text(128),
                "record" to obj("Script record fields."),
                "source" to text(1_000_000),
                "enabled" to bool(),
                "expectedConfigRevision" to text(128),
            ),
            setOf("action", "id"), readOnly = false, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_SCRIPT_AUTHORITY, "dikciz_script_authority",
            "Manage automation policy and subscription authority: " +
                "policyUpsert, policyDelete, subscriptionUpsert, " +
                "subscriptionDelete. Owner-only and non-delegable: " +
                "explicit grants are inert for scoped tokens. policy: " +
                "{id,title,enabled,capabilities,actions," +
                "mediaSessionPackages,notificationActionPackages}. " +
                "subscription: {scriptId,policyId,enabled," +
                "subscriptions:[{event,minimumIntervalMilliseconds,...}]}. " +
                "Optional expectedConfigRevision CAS; undo-journalled.",
            mapOf(
                "action" to enumeration(*AUTHORITY_ACTIONS.toTypedArray()),
                "id" to text(128),
                "policy" to obj("Automation policy document."),
                "subscription" to obj("Automation script subscription document."),
                "expectedConfigRevision" to text(128),
            ),
            setOf("action", "id"), readOnly = false, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_PORTS_GET, "dikciz_control_ports_get",
            "Read configured control listener ports, listen address, " +
                "keepalive and record validity. Non-sensitive: " +
                "launcher.read.v5. Never returns a file path. Works " +
                "in safe mode.",
            emptyMap(), readOnly = true, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_PORTS_SET, "dikciz_control_ports_set",
            "Set control listener ports (1024..65535, distinct). " +
                "Sensitive and owner-only. There is deliberately no " +
                "listen-address field: the address is phone-only and " +
                "is preserved, as is keepalive. Listeners restart and " +
                "existing connections close; reconnect on the new ports.",
            mapOf(
                "websocketPort" to integer(1024, 65535),
                "mcpPort" to integer(1024, 65535),
            ),
            setOf("websocketPort", "mcpPort"),
            readOnly = false, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_TSNET_SET, "dikciz_tsnet_set",
            "Set embedded tsnet node enabled/hostname/tags. Sensitive " +
                "and owner-only when enrolled; enabling an unenrolled " +
                "node is phone-only. There is deliberately no auth-key " +
                "field: enrolment happens on the phone. Status is " +
                "dikciz_tsnet_status (diagnostics.read).",
            mapOf(
                "enabled" to bool(),
                "hostname" to text(63),
                "tags" to text(256, "Comma-separated tag:<name> list."),
            ),
            readOnly = false, mainThread = true,
        ),
    )

    // ---- strict parsers (pure) ------------------------------------

    private fun invalid(message: String): Nothing =
        DikcizNativeCommands.invalid(message)

    fun requireOnlyKeys(document: JSONObject, allowed: Set<String>, what: String) {
        val keys = document.keys().asSequence().toSet()
        val unknown = keys - allowed
        if (unknown.isNotEmpty()) {
            invalid("$what has unknown fields: ${unknown.sorted().joinToString(",")}")
        }
    }

    val LIMIT_CAPS: Map<String, IntRange> = mapOf(
        "maxConfigBytes" to 1024..8_388_608,
        "maxComponentCharacters" to 1..8192,
        "maxHtmlWidgetDocumentBytes" to 1024..262_144,
        "maxHtmlWidgetsPerPage" to 0..32,
        "maxIdentifierCharacters" to 1..256,
        "maxPages" to 1..256,
        "maxTextCharacters" to 0..1_000_000,
        "maxTitleCharacters" to 1..8192,
        "maxWidgetsPerPage" to 0..1024,
    )

    fun limitsToJson(limits: DikcizLimits): JSONObject = JSONObject()
        .put("maxConfigBytes", limits.maxConfigBytes)
        .put("maxComponentCharacters", limits.maxComponentCharacters)
        .put("maxHtmlWidgetDocumentBytes", limits.maxHtmlWidgetDocumentBytes)
        .put("maxHtmlWidgetsPerPage", limits.maxHtmlWidgetsPerPage)
        .put("maxIdentifierCharacters", limits.maxIdentifierCharacters)
        .put("maxPages", limits.maxPages)
        .put("maxTextCharacters", limits.maxTextCharacters)
        .put("maxTitleCharacters", limits.maxTitleCharacters)
        .put("maxWidgetsPerPage", limits.maxWidgetsPerPage)

    fun mergeLimits(current: DikcizLimits, fields: JSONObject): DikcizLimits {
        requireOnlyKeys(fields, LIMIT_CAPS.keys, "limits fields")
        if (fields.length() == 0) invalid("limits fields must not be empty")
        fun value(name: String, fallback: Int): Int {
            if (!fields.has(name)) return fallback
            val raw = fields.opt(name)
            val number = (raw as? Number)?.toInt()
                ?: invalid("limits.$name must be an integer")
            if (raw is Double && raw % 1.0 != 0.0) {
                invalid("limits.$name must be an integer")
            }
            val range = LIMIT_CAPS.getValue(name)
            if (number !in range) {
                invalid("limits.$name must be in ${range.first}..${range.last}")
            }
            return number
        }
        return DikcizLimits(
            maxConfigBytes = value("maxConfigBytes", current.maxConfigBytes),
            maxComponentCharacters = value(
                "maxComponentCharacters", current.maxComponentCharacters,
            ),
            maxHtmlWidgetDocumentBytes = value(
                "maxHtmlWidgetDocumentBytes", current.maxHtmlWidgetDocumentBytes,
            ),
            maxHtmlWidgetsPerPage = value(
                "maxHtmlWidgetsPerPage", current.maxHtmlWidgetsPerPage,
            ),
            maxIdentifierCharacters = value(
                "maxIdentifierCharacters", current.maxIdentifierCharacters,
            ),
            maxPages = value("maxPages", current.maxPages),
            maxTextCharacters = value("maxTextCharacters", current.maxTextCharacters),
            maxTitleCharacters = value(
                "maxTitleCharacters", current.maxTitleCharacters,
            ),
            maxWidgetsPerPage = value("maxWidgetsPerPage", current.maxWidgetsPerPage),
        )
    }

    val LOGGING_LEVELS = listOf("debug", "info", "warn", "error")

    fun loggingToJson(logging: DikcizLoggingConfiguration): JSONObject = JSONObject()
        .put("level", logging.level.persistedValue)
        .put("retentionDays", logging.retentionDays)
        .put("maxTotalBytes", logging.maxTotalBytes)
        .put("notifyOnScriptError", logging.notifyOnScriptError)
        .put(
            "scriptErrorNotificationMinimumIntervalMilliseconds",
            logging.scriptErrorNotificationMinimumIntervalMilliseconds,
        )

    fun mergeLogging(
        current: DikcizLoggingConfiguration,
        fields: JSONObject,
    ): DikcizLoggingConfiguration {
        requireOnlyKeys(
            fields,
            setOf(
                "level", "retentionDays", "maxTotalBytes",
                "notifyOnScriptError",
                "scriptErrorNotificationMinimumIntervalMilliseconds",
            ),
            "logging fields",
        )
        if (fields.length() == 0) invalid("logging fields must not be empty")
        fun intIn(name: String, fallback: Int, range: IntRange): Int {
            if (!fields.has(name)) return fallback
            val raw = fields.opt(name)
            val number = (raw as? Number)?.toInt()
                ?: invalid("logging.$name must be an integer")
            if (number !in range) {
                invalid("logging.$name must be in ${range.first}..${range.last}")
            }
            return number
        }
        val level = if (fields.has("level")) {
            DikcizLogLevel.entries.firstOrNull {
                it.persistedValue == fields.optString("level")
            } ?: invalid("logging.level is invalid")
        } else {
            current.level
        }
        val notify = if (fields.has("notifyOnScriptError")) {
            fields.opt("notifyOnScriptError") as? Boolean
                ?: invalid("logging.notifyOnScriptError must be boolean")
        } else {
            current.notifyOnScriptError
        }
        return DikcizLoggingConfiguration(
            level = level,
            retentionDays = intIn("retentionDays", current.retentionDays, 1..90),
            maxTotalBytes = intIn(
                "maxTotalBytes", current.maxTotalBytes, 65_536..134_217_728,
            ),
            notifyOnScriptError = notify,
            scriptErrorNotificationMinimumIntervalMilliseconds = intIn(
                "scriptErrorNotificationMinimumIntervalMilliseconds",
                current.scriptErrorNotificationMinimumIntervalMilliseconds,
                10_000..3_600_000,
            ),
        )
    }

    fun parsePolicy(document: JSONObject): DikcizAutomationPolicy {
        requireOnlyKeys(
            document,
            setOf(
                "id", "title", "enabled", "capabilities", "actions",
                "mediaSessionPackages", "notificationActionPackages",
            ),
            "policy",
        )
        fun strings(name: String, maximum: Int): List<String> {
            val array = document.optJSONArray(name) ?: return emptyList()
            if (array.length() > maximum) invalid("policy.$name has too many values")
            return List(array.length()) { index ->
                array.optString(index).takeIf { it.isNotBlank() && it.length <= 256 }
                    ?: invalid("policy.$name entry is invalid")
            }.also {
                if (it.distinct().size != it.size) {
                    invalid("policy.$name has duplicates")
                }
            }
        }
        val capabilities = strings(
            "capabilities", DikcizAutomationCapability.entries.size,
        ).map { value ->
            DikcizAutomationCapability.fromPersistedValue(value)
                ?: invalid("policy capability is unknown: $value")
        }.toSet()
        val actions = strings(
            "actions", DikcizAutomationActionCapability.entries.size,
        ).map { value ->
            DikcizAutomationActionCapability.fromPersistedValue(value)
                ?: invalid("policy action is unknown: $value")
        }.toSet()
        return DikcizAutomationPolicy(
            id = document.optString("id").takeIf { it.isNotBlank() }
                ?: invalid("policy.id is required"),
            title = document.optString("title").takeIf { it.isNotBlank() }
                ?: invalid("policy.title is required"),
            enabled = document.opt("enabled") as? Boolean
                ?: invalid("policy.enabled must be boolean"),
            capabilities = capabilities,
            actions = actions,
            mediaSessionPackages = strings("mediaSessionPackages", 64),
            notificationActionPackages = strings("notificationActionPackages", 64),
        )
    }

    fun policyToJson(policy: DikcizAutomationPolicy): JSONObject = JSONObject()
        .put("id", policy.id)
        .put("title", policy.title)
        .put("enabled", policy.enabled)
        .put(
            "capabilities",
            JSONArray(policy.capabilities.map { it.persistedValue }.sorted()),
        )
        .put(
            "actions",
            JSONArray(policy.actions.map { it.persistedValue }.sorted()),
        )
        .put("mediaSessionPackages", JSONArray(policy.mediaSessionPackages))
        .put(
            "notificationActionPackages",
            JSONArray(policy.notificationActionPackages),
        )

    fun parseSubscription(document: JSONObject): DikcizAutomationScript {
        requireOnlyKeys(
            document,
            setOf("scriptId", "policyId", "enabled", "subscriptions"),
            "subscription",
        )
        val subscriptions = document.optJSONArray("subscriptions")
            ?: invalid("subscription.subscriptions is required")
        if (subscriptions.length() > 64) {
            invalid("subscription has too many subscriptions")
        }
        return DikcizAutomationScript(
            scriptID = document.optString("scriptId").takeIf { it.isNotBlank() }
                ?: invalid("subscription.scriptId is required"),
            policyID = document.optString("policyId").takeIf { it.isNotBlank() }
                ?: invalid("subscription.policyId is required"),
            enabled = document.opt("enabled") as? Boolean
                ?: invalid("subscription.enabled must be boolean"),
            subscriptions = List(subscriptions.length()) { index ->
                parseSubscriptionEntry(
                    subscriptions.optJSONObject(index)
                        ?: invalid("subscription entry must be an object"),
                )
            },
        )
    }

    private fun parseSubscriptionEntry(
        entry: JSONObject,
    ): DikcizAutomationSubscription {
        requireOnlyKeys(
            entry,
            setOf(
                "event", "minimumIntervalMilliseconds", "coalescingKey",
                "packages", "sensorTypes", "samplingPeriodMicroseconds",
                "alarmIntervalMilliseconds", "locationPrecision",
                "healthRefreshIntervalMilliseconds",
            ),
            "subscription entry",
        )
        val eventName = entry.optString("event").takeIf { it.isNotBlank() }
            ?: invalid("subscription event is required")
        val known = DikcizAutomationEventType.fromPersistedValue(eventName)
        val custom = if (known == null) {
            if (!DikcizAutomationEventNames.isValidCustomName(eventName)) {
                invalid("subscription custom event is invalid")
            }
            eventName
        } else {
            null
        }
        fun longOrNull(name: String): Long? =
            if (entry.has(name) && !entry.isNull(name)) {
                (entry.opt(name) as? Number)?.toLong()
                    ?: invalid("subscription.$name must be an integer")
            } else {
                null
            }
        val packages = entry.optJSONArray("packages")?.let { array ->
            if (array.length() > 64) invalid("subscription.packages too many")
            List(array.length()) { array.optString(it) }
        } ?: emptyList()
        val sensorTypes = entry.optJSONArray("sensorTypes")?.let { array ->
            if (array.length() > 64) invalid("subscription.sensorTypes too many")
            List(array.length()) {
                (array.opt(it) as? Number)?.toInt()
                    ?: invalid("subscription.sensorTypes entry is invalid")
            }
        } ?: emptyList()
        return DikcizAutomationSubscription(
            event = known ?: DikcizAutomationEventType.Custom,
            minimumIntervalMilliseconds = longOrNull(
                "minimumIntervalMilliseconds",
            ) ?: invalid("subscription.minimumIntervalMilliseconds is required"),
            coalescingKey = entry.optString("coalescingKey")
                .takeIf { it.isNotBlank() },
            packageNames = packages,
            sensorTypes = sensorTypes,
            samplingPeriodMicroseconds = longOrNull(
                "samplingPeriodMicroseconds",
            )?.toInt(),
            alarmIntervalMilliseconds = longOrNull("alarmIntervalMilliseconds"),
            locationPrecision = entry.optString("locationPrecision")
                .takeIf { it.isNotBlank() }?.let { value ->
                    DikcizLocationPrecision.entries.firstOrNull {
                        it.persistedValue == value
                    } ?: invalid("subscription.locationPrecision is invalid")
                },
            healthRefreshIntervalMilliseconds = longOrNull(
                "healthRefreshIntervalMilliseconds",
            ),
            customEventName = custom,
        )
    }

    fun subscriptionToJson(script: DikcizAutomationScript): JSONObject =
        JSONObject()
            .put("scriptId", script.scriptID)
            .put("policyId", script.policyID)
            .put("enabled", script.enabled)
            .put(
                "subscriptions",
                JSONArray().apply {
                    script.subscriptions.forEach { subscription ->
                        put(
                            JSONObject()
                                .put(
                                    "event",
                                    subscription.customEventName
                                        ?: subscription.event.persistedValue,
                                )
                                .put(
                                    "minimumIntervalMilliseconds",
                                    subscription.minimumIntervalMilliseconds,
                                )
                                .apply {
                                    subscription.coalescingKey?.let {
                                        put("coalescingKey", it)
                                    }
                                    if (subscription.packageNames.isNotEmpty()) {
                                        put(
                                            "packages",
                                            JSONArray(subscription.packageNames),
                                        )
                                    }
                                    if (subscription.sensorTypes.isNotEmpty()) {
                                        put(
                                            "sensorTypes",
                                            JSONArray(subscription.sensorTypes),
                                        )
                                    }
                                    subscription.samplingPeriodMicroseconds?.let {
                                        put("samplingPeriodMicroseconds", it)
                                    }
                                    subscription.alarmIntervalMilliseconds?.let {
                                        put("alarmIntervalMilliseconds", it)
                                    }
                                    subscription.locationPrecision?.let {
                                        put("locationPrecision", it.persistedValue)
                                    }
                                    subscription.healthRefreshIntervalMilliseconds
                                        ?.let {
                                            put(
                                                "healthRefreshIntervalMilliseconds",
                                                it,
                                            )
                                        }
                                },
                        )
                    }
                },
            )
}
