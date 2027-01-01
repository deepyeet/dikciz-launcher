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
 *  - limitsSet, controlPortsSet, tsnetSet:
 *    sensitive, owner-only, explicit grants inert for scoped tokens.
 *  - appearance themeFile/mode/drawer: explicit-grant only (scope
 *    guard, O1=B); launcher bundles reach widgetDefault/background
 *    only, as their descriptions promise.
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
    const val TYPE_PORTS_GET = "controlPortsGet"
    const val TYPE_PORTS_SET = "controlPortsSet"
    const val TYPE_TSNET_SET = "tsnetSet"

    val TYPES = setOf(
        TYPE_LOGGING_GET, TYPE_LOGGING_SET, TYPE_LIMITS_GET,
        TYPE_LIMITS_SET, TYPE_APPEARANCE_GET, TYPE_APPEARANCE_SET,
        TYPE_PORTS_GET,
        TYPE_PORTS_SET, TYPE_TSNET_SET,
    )

    val APPEARANCE_SCOPES = listOf(
        "widgetDefault", "background", "themeFile", "mode", "drawer",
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
            TYPE_LOGGING_GET, "frecency_logging_get",
            "Read launcher logging configuration (level, retention, " +
                "size cap) with the " +
                "config revision. launcher.read.v5. Works in safe mode.",
            emptyMap(), readOnly = true, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_LOGGING_SET, "frecency_logging_set",
            "Update launcher logging configuration. launcher.edit.v6. " +
                "fields: level debug|info|warn|error, retentionDays " +
                "1..90, maxTotalBytes 65536..134217728. " +
                "Hard caps are enforced server-side. " +
                "Optional expectedConfigRevision CAS; undo-journalled.",
            mapOf(
                "fields" to obj("Partial logging fields; unknown keys rejected."),
                "expectedConfigRevision" to text(128),
            ),
            setOf("fields"), readOnly = false, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_LIMITS_GET, "frecency_limits_get",
            "Read launcher resource limits with the config revision. " +
                "launcher.read.v5. Works in safe mode.",
            emptyMap(), readOnly = true, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_LIMITS_SET, "frecency_limits_set",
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
            TYPE_APPEARANCE_GET, "frecency_appearance_get",
            "Read appearance by scope: widgetDefault (default widget " +
                "style), background (launcher background), mode " +
                "(light/dark/system, reduceMotion, haptics, iconSize small|standard|large, iconShape system|circle|roundedSquare|square, themedIcons, labelLines 1|2), drawer " +
                "(layout grid|list, openKeyboard, showSuggestions, searchHidden, backBehavior one_press|layered, and organization with " +
                "browseMode, categoryPresentation, sectionCollapseMode, withinCategorySort, categoryOrder, " +
                "gestureFilterMode as enum values only; null in document means never chosen and " +
                "effective shows what applies), themeFile " +
                "(one theme document by themeId; explicit " +
                "command.appearanceGet grant only, never bundle " +
                "authority). launcher.read.v5 for the widgetDefault/background " +
                "scopes; mode, drawer and themeFile are explicit " +
                "command.appearanceGet grant only, never bundle authority.",
            mapOf(
                "scope" to enumeration(*APPEARANCE_SCOPES.toTypedArray()),
                "themeId" to text(128),
            ),
            setOf("scope"), readOnly = true, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_APPEARANCE_SET, "frecency_appearance_set",
            "Write appearance by scope: widgetDefault or background " +
                "(launcher.edit.v6), mode or drawer (explicit " +
                "command.appearanceSet grant only, never bundle authority). " +
                "document is the style/background " +
                "object ({color #RRGGBB, wallpaper file name, fit crop|fit|stretch, dim 0-80} for " +
                "scope=background; fit and dim act on the wallpaper file), or {mode light|dark|system, reduceMotion, " +
                "haptics, iconSize, iconShape, themedIcons, labelLines} for scope=mode, " +
                "or {layout grid|list, openKeyboard, showSuggestions, searchHidden, backBehavior, organization} " +
                "for scope=drawer. organization takes only browseMode, categoryPresentation, " +
                "sectionCollapseMode, withinCategorySort, categoryOrder and gestureFilterMode (values " +
                "as appearanceGet returns them): a missing key is unchanged, null means never chosen, " +
                "any other key or value refuses the whole request, and it files no app. " +
                "backBehavior is one_press (default: Back/swipe closes from the drawer top in one " +
                "press, layered inside a category/filter) or layered (step through keyboard, query, " +
                "scopes, category, filter): absent preserves it, null clears it to the unset default. " +
                "clear=true resets the scope to factory defaults (drawer also resets backBehavior); " +
                "it leaves organization values and cannot be combined with document for scope=drawer. " +
                "scope=themeFile is " +
                "refused: theme-file write has no undo pre-image this " +
                "tranche. Optional expectedConfigRevision CAS; " +
                "undo-journalled.",
            mapOf(
                "scope" to enumeration(*APPEARANCE_SCOPES.toTypedArray()),
                "document" to obj("Style or background document."),
                "clear" to bool(),
                "expectedConfigRevision" to text(128),
                // P1.5: overwriting a quarantined background /
                // styleDefaults namespace needs owner discard.
                "discardQuarantined" to bool(),
            ),
            setOf("scope"), readOnly = false, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_PORTS_GET, "frecency_control_ports_get",
            "Read configured control listener ports, listen address, " +
                "keepalive and record validity. Non-sensitive: " +
                "launcher.read.v5. Never returns a file path. Works " +
                "in safe mode.",
            emptyMap(), readOnly = true, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            TYPE_PORTS_SET, "frecency_control_ports_set",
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
            TYPE_TSNET_SET, "frecency_tsnet_set",
            "Set embedded tsnet node enabled/hostname/tags. Sensitive " +
                "and owner-only when enrolled; enabling an unenrolled " +
                "node is phone-only. There is deliberately no auth-key " +
                "field: enrolment happens on the phone. Status is " +
                "frecency_tsnet_status (diagnostics.read).",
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

    val LOGGING_KEYS = setOf("level", "retentionDays", "maxTotalBytes")

    fun loggingToJson(logging: DikcizLoggingConfiguration): JSONObject = JSONObject()
        .put("level", logging.level.persistedValue)
        .put("retentionDays", logging.retentionDays)
        .put("maxTotalBytes", logging.maxTotalBytes)

    fun mergeLogging(
        current: DikcizLoggingConfiguration,
        fields: JSONObject,
    ): DikcizLoggingConfiguration {
        requireOnlyKeys(fields, LOGGING_KEYS, "logging fields")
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
        return DikcizLoggingConfiguration(
            level = level,
            retentionDays = intIn("retentionDays", current.retentionDays, 1..90),
            maxTotalBytes = intIn(
                "maxTotalBytes", current.maxTotalBytes, 65_536..134_217_728,
            ),
        )
    }





}
