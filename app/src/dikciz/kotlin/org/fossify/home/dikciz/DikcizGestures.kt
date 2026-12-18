package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * Shared strict-JSON helpers for the T4 config namespaces
 * (`launcher.gestures`, `launcher.searchProviders`,
 * `launcher.profiles`, `launcher.contextModes`). Unknown keys,
 * wrong types and out-of-range values reject the whole document or
 * patch, mirroring [DikcizFrecencyCodec] / [DikcizChromeCodec]:
 * public config is untrusted input and a silently dropped field is
 * a silently changed launcher.
 */
internal object DikcizStrictJson {
    val ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,79}")
    val PACKAGE_PATTERN =
        Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    val COMPONENT_PATTERN = Regex(
        "[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+/" +
            "[A-Za-z0-9_.$]+",
    )

    fun requireOnlyKeys(document: JSONObject, keys: Set<String>, context: String) {
        val unknown = document.keys().asSequence().filter { it !in keys }.toList()
        if (unknown.isNotEmpty()) {
            throw HomeConfigException(
                "$context has unknown field(s): ${unknown.sorted().joinToString()}",
            )
        }
    }

    fun requireVersion(document: JSONObject, context: String, version: Int = 1) {
        if (!document.has("version")) return
        val value = document.opt("version")
        if (value !is Number || value.toDouble() != version.toDouble()) {
            throw HomeConfigException("$context.version must be $version")
        }
    }

    fun optionalBoolean(
        document: JSONObject,
        key: String,
        context: String,
        fallback: Boolean,
    ): Boolean {
        if (!document.has(key)) return fallback
        return document.opt(key) as? Boolean
            ?: throw HomeConfigException("$context.$key must be boolean")
    }

    fun optionalInt(
        document: JSONObject,
        key: String,
        context: String,
        fallback: Int,
        range: IntRange,
    ): Int {
        if (!document.has(key)) return fallback
        val value = document.opt(key) as? Number
            ?: throw HomeConfigException("$context.$key must be an integer")
        if (value.toDouble() != value.toLong().toDouble() ||
            value.toLong() !in range.first.toLong()..range.last.toLong()
        ) {
            throw HomeConfigException(
                "$context.$key must be ${range.first} to ${range.last}",
            )
        }
        return value.toInt()
    }

    fun optionalDouble(
        document: JSONObject,
        key: String,
        context: String,
        fallback: Double,
        range: ClosedFloatingPointRange<Double>,
    ): Double {
        if (!document.has(key)) return fallback
        val value = document.opt(key) as? Number
            ?: throw HomeConfigException("$context.$key must be a number")
        val double = value.toDouble()
        if (!double.isFinite() || double !in range) {
            throw HomeConfigException(
                "$context.$key must be ${range.start} to ${range.endInclusive}",
            )
        }
        return double
    }

    fun optionalString(
        document: JSONObject,
        key: String,
        context: String,
        maximum: Int,
        pattern: Regex? = null,
    ): String? {
        if (!document.has(key) || document.isNull(key)) return null
        val value = document.opt(key) as? String
            ?: throw HomeConfigException("$context.$key must be a string")
        validateText(value, "$context.$key", maximum, pattern)
        return value
    }

    fun requireString(
        document: JSONObject,
        key: String,
        context: String,
        maximum: Int,
        pattern: Regex? = null,
    ): String = optionalString(document, key, context, maximum, pattern)
        ?: throw HomeConfigException("$context.$key is required")

    fun validateText(
        value: String,
        context: String,
        maximum: Int,
        pattern: Regex? = null,
    ) {
        if (value.isBlank() || value.length > maximum ||
            value.any(Char::isISOControl) ||
            (pattern != null && !pattern.matches(value))
        ) {
            throw HomeConfigException("$context is invalid")
        }
    }

    fun stringList(
        document: JSONObject,
        key: String,
        context: String,
        maximumEntries: Int,
        maximumCharacters: Int,
        pattern: Regex? = null,
    ): List<String> {
        if (!document.has(key)) return emptyList()
        val array = document.opt(key) as? JSONArray
            ?: throw HomeConfigException("$context.$key must be an array")
        if (array.length() > maximumEntries) {
            throw HomeConfigException(
                "$context.$key must contain at most $maximumEntries entries",
            )
        }
        val values = List(array.length()) { index ->
            val value = array.opt(index) as? String
                ?: throw HomeConfigException("$context.$key[$index] must be a string")
            validateText(value, "$context.$key[$index]", maximumCharacters, pattern)
            value
        }
        if (values.distinct().size != values.size) {
            throw HomeConfigException("$context.$key must not contain duplicates")
        }
        return values
    }

    fun objectList(
        document: JSONObject,
        key: String,
        context: String,
        maximumEntries: Int,
    ): List<JSONObject> {
        if (!document.has(key)) return emptyList()
        val array = document.opt(key) as? JSONArray
            ?: throw HomeConfigException("$context.$key must be an array")
        if (array.length() > maximumEntries) {
            throw HomeConfigException(
                "$context.$key must contain at most $maximumEntries entries",
            )
        }
        return List(array.length()) { index ->
            array.opt(index) as? JSONObject
                ?: throw HomeConfigException("$context.$key[$index] must be an object")
        }
    }
}

/**
 * Gesture/action mapping (design §6.1, T4). Configuration is
 * convenience state under `launcher.gestures`; older builds preserve
 * it verbatim and keep the hardcoded swipe-up drawer. The one
 * security-relevant mapping kind is `runScript`: it may only target
 * an activation-pinned, enabled script, re-validated at fire time
 * (design §2.1 P1), so a config writer cannot plant a script run
 * behind an owner gesture. Every other action is something the
 * owner could already do with a tap or a semantic command, and each
 * stays reachable without the gesture (drawer/search buttons, page
 * indicators, profile/mode/DND commands, app tiles).
 */
internal enum class DikcizGesture(val persistedValue: String) {
    SwipeUp("swipeUp"),
    SwipeDown("swipeDown"),
    SwipeLeft("swipeLeft"),
    SwipeRight("swipeRight"),
    DoubleTapEmpty("doubleTapEmpty"),
    LongPressEmpty("longPressEmpty"),
    TwoFingerSwipeUp("twoFingerSwipeUp"),
    TwoFingerSwipeDown("twoFingerSwipeDown"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizGesture? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal enum class DikcizGestureActionKind(val persistedValue: String) {
    None("none"),
    OpenDrawer("openDrawer"),
    OpenSearch("openSearch"),
    SelectPage("selectPage"),
    SwitchProfile("switchProfile"),
    LaunchApp("launchApp"),
    ToggleDnd("toggleDnd"),
    RunScript("runScript"),
    ActivateContextMode("activateContextMode"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizGestureActionKind? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal data class DikcizGestureAction(
    val kind: DikcizGestureActionKind = DikcizGestureActionKind.None,
    val pageId: String? = null,
    val profileId: String? = null,
    val component: String? = null,
    val scriptId: String? = null,
    val modeId: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("kind", kind.persistedValue)
        .apply {
            pageId?.let { put("pageId", it) }
            profileId?.let { put("profileId", it) }
            component?.let { put("component", it) }
            scriptId?.let { put("scriptId", it) }
            modeId?.let { put("modeId", it) }
        }

    companion object {
        val NONE = DikcizGestureAction()
        val OPEN_DRAWER =
            DikcizGestureAction(DikcizGestureActionKind.OpenDrawer)
    }
}

internal data class DikcizGestureMapping(
    val action: DikcizGestureAction = DikcizGestureAction.NONE,
    /**
     * Horizontal swipes only: when true (default) page navigation
     * wins and the gesture fires only at the edge page in the swipe
     * direction, so mapping swipeLeft/Right never breaks paging.
     * Setting it false is an explicit owner choice to take the
     * gesture over from paging on empty space.
     */
    val edgeOnly: Boolean = true,
) {
    fun toJson(): JSONObject = action.toJson().put("edgeOnly", edgeOnly)
}

internal data class DikcizGesturesConfiguration(
    val mappings: Map<DikcizGesture, DikcizGestureMapping> = emptyMap(),
) {
    fun mapping(gesture: DikcizGesture): DikcizGestureMapping =
        mappings[gesture] ?: defaultMapping(gesture)

    /** Effective mappings for every gesture, defaults merged. */
    fun effective(): Map<DikcizGesture, DikcizGestureMapping> =
        DikcizGesture.entries.associateWith(::mapping)

    companion object {
        fun defaultMapping(gesture: DikcizGesture): DikcizGestureMapping =
            if (gesture == DikcizGesture.SwipeUp) {
                DikcizGestureMapping(DikcizGestureAction.OPEN_DRAWER)
            } else {
                DikcizGestureMapping()
            }
    }
}

/**
 * Where a touch started and what else is on screen. Built by the
 * home activity from real view bounds; the resolver is pure so the
 * precedence contract is unit-tested without a device.
 */
internal data class DikcizGestureContext(
    val drawerOpen: Boolean = false,
    val dialogOpen: Boolean = false,
    val safeMode: Boolean = false,
    val editing: Boolean = false,
    val keyguardLocked: Boolean = false,
    val startOnDock: Boolean = false,
    val startOnCards: Boolean = false,
    val startOnChrome: Boolean = false,
    val startOnWidget: Boolean = false,
    val startInBottomZone: Boolean = false,
    /** A visible page exists in the direction paging would move. */
    val hasPageToLeft: Boolean = false,
    val hasPageToRight: Boolean = false,
    val hasPageAbove: Boolean = false,
    val hasPageBelow: Boolean = false,
)

/**
 * toggleDnd gesture pins (T4 review B1). A toggleDnd mapping lives
 * in public config, so — like a mode's DND portion and a script's
 * activation — it only fires when the exact mapping document was
 * pinned in private storage by a DND-authorized save (owner,
 * explicit command.dndSet, or commandDnd script). A config-file,
 * configReplace or backup edit that plants/changes the mapping
 * leaves it unpinned and inert until a DND-authorized re-save.
 * Pin keys name the mapping source: base, profile:<id> or
 * mode:<id>, plus the gesture.
 */
internal object DikcizToggleDndPins {
    fun pinKey(source: String, gesture: DikcizGesture): String =
        "gesture:$source:${gesture.persistedValue}"

    fun pinHash(mapping: DikcizGestureMapping): String =
        DikcizCanonicalJson.revisionOf(mapping.toJson())

    /** Pins for every toggleDnd mapping in [mappings] under [source]. */
    fun pinsFor(
        source: String,
        mappings: Map<DikcizGesture, DikcizGestureMapping>?,
    ): Map<String, String> = mappings.orEmpty()
        .filterValues { it.action.kind == DikcizGestureActionKind.ToggleDnd }
        .mapKeys { (gesture, _) -> pinKey(source, gesture) }
        .mapValues { (_, mapping) -> pinHash(mapping) }

    /** Every pin key [source] could own (for revocation). */
    fun pinKeysFor(source: String): Set<String> =
        DikcizGesture.entries.map { pinKey(source, it) }.toSet()

    fun isPinned(
        pins: Map<String, String>,
        source: String,
        gesture: DikcizGesture,
        mapping: DikcizGestureMapping,
    ): Boolean = mapping.action.kind != DikcizGestureActionKind.ToggleDnd ||
        pins[pinKey(source, gesture)] == pinHash(mapping)

    /**
     * Whether [after] introduces or changes a toggleDnd mapping
     * relative to [before] (authoring gate: preserving an existing
     * identical mapping while editing something else is not new
     * DND authoring).
     */
    fun introducesToggleDnd(
        before: Map<DikcizGesture, DikcizGestureMapping>?,
        after: Map<DikcizGesture, DikcizGestureMapping>?,
    ): Boolean = after.orEmpty().any { (gesture, mapping) ->
        mapping.action.kind == DikcizGestureActionKind.ToggleDnd &&
            before?.get(gesture) != mapping
    }
}

internal sealed interface DikcizGestureDecision {
    data class Fire(val action: DikcizGestureAction) : DikcizGestureDecision
    /** Relative page navigation: move selection one page this way. */
    data class Paging(val direction: PageMoveDirection) : DikcizGestureDecision
    data class Ignore(val reason: String) : DikcizGestureDecision
}

internal object DikcizGesturePrecedence {
    /**
     * Precedence, highest first: keyguard / drawer / dialog /
     * safe-mode / widget editing (no gesture at all); dock, agent
     * cards and chrome own their touches; widgets own theirs except
     * the legacy bottom-zone swipe-up (the starter pages can be one
     * edge-to-edge HTML widget, which is why swipe-up watches raw
     * touches); empty-space gestures require empty space; page
     * navigation wins over edgeOnly horizontal swipes.
     */
    fun resolve(
        gesture: DikcizGesture,
        configuration: DikcizGesturesConfiguration,
        context: DikcizGestureContext,
    ): DikcizGestureDecision {
        val mapping = configuration.mapping(gesture)
        when {
            context.keyguardLocked ->
                return DikcizGestureDecision.Ignore("keyguard_locked")
            context.drawerOpen ->
                return DikcizGestureDecision.Ignore("drawer_open")
            context.dialogOpen ->
                return DikcizGestureDecision.Ignore("dialog_open")
            context.safeMode ->
                return DikcizGestureDecision.Ignore("safe_mode")
            context.editing ->
                return DikcizGestureDecision.Ignore("editing")
            context.startOnDock ->
                return DikcizGestureDecision.Ignore("dock")
            context.startOnCards ->
                return DikcizGestureDecision.Ignore("agent_cards")
            context.startOnChrome ->
                return DikcizGestureDecision.Ignore("chrome")
        }
        // Relative paging: a swipe toward an existing neighbour page
        // changes pages, including swipes starting on tiles/widgets
        // (the page canvas covers the screen, so empty-space-only
        // paging would never fire). An explicit owner mapping wins,
        // except edgeOnly horizontal mappings yield to paging; the
        // default swipe-up drawer yields except in the bottom zone,
        // where the legacy drawer swipe lives.
        val pagingDirection = when (gesture) {
            DikcizGesture.SwipeUp ->
                PageMoveDirection.Down.takeIf {
                    context.hasPageBelow && !context.startInBottomZone
                }
            DikcizGesture.SwipeDown ->
                PageMoveDirection.Up.takeIf { context.hasPageAbove }
            DikcizGesture.SwipeLeft ->
                PageMoveDirection.Right.takeIf { context.hasPageToRight }
            DikcizGesture.SwipeRight ->
                PageMoveDirection.Left.takeIf { context.hasPageToLeft }
            else -> null
        }
        val explicitlyMapped = configuration.mappings.containsKey(gesture) &&
            mapping.action.kind != DikcizGestureActionKind.None
        if (pagingDirection != null &&
            (!explicitlyMapped ||
                (mapping.edgeOnly &&
                    (gesture == DikcizGesture.SwipeLeft ||
                        gesture == DikcizGesture.SwipeRight)))
        ) {
            return DikcizGestureDecision.Paging(pagingDirection)
        }
        if (mapping.action.kind == DikcizGestureActionKind.None) {
            return DikcizGestureDecision.Ignore("unmapped")
        }
        if (context.startOnWidget) {
            val legacyBottomSwipeUp = gesture == DikcizGesture.SwipeUp &&
                context.startInBottomZone
            if (!legacyBottomSwipeUp) {
                return DikcizGestureDecision.Ignore("widget")
            }
        }
        return DikcizGestureDecision.Fire(mapping.action)
    }
}

internal object DikcizGesturesCodec {
    const val GESTURES_KEY = "gestures"
    private const val VERSION = 1
    private val KEYS = setOf("version", "mappings")
    private val ACTION_KEYS = setOf(
        "kind", "pageId", "profileId", "component", "scriptId", "modeId",
        "edgeOnly",
    )

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): DikcizGesturesConfiguration {
        if (!launcher.has(GESTURES_KEY)) return DikcizGesturesConfiguration()
        val gesturesContext = "$context.$GESTURES_KEY"
        val document = launcher.opt(GESTURES_KEY) as? JSONObject
            ?: throw HomeConfigException("$gesturesContext must be an object")
        return parse(document, gesturesContext)
    }

    fun parse(
        document: JSONObject,
        context: String,
    ): DikcizGesturesConfiguration {
        DikcizStrictJson.requireOnlyKeys(document, KEYS, context)
        DikcizStrictJson.requireVersion(document, context, VERSION)
        val mappings = if (document.has("mappings")) {
            parseMappings(
                document.opt("mappings") as? JSONObject
                    ?: throw HomeConfigException("$context.mappings must be an object"),
                "$context.mappings",
            )
        } else {
            emptyMap()
        }
        val configuration = DikcizGesturesConfiguration(mappings)
        validate(configuration, context)
        return configuration
    }

    /**
     * Partial update for `gesturesUpdate`: `patch.mappings` merges
     * per gesture; a null mapping resets that gesture to its
     * default (swipeUp drawer, everything else none).
     */
    fun applyPatch(
        current: DikcizGesturesConfiguration,
        patch: JSONObject,
        context: String,
    ): DikcizGesturesConfiguration {
        DikcizStrictJson.requireOnlyKeys(patch, setOf("mappings"), context)
        val patchMappings = patch.opt("mappings") as? JSONObject
            ?: throw HomeConfigException("$context.mappings must be an object")
        if (patchMappings.length() == 0) {
            throw HomeConfigException("$context.mappings must change at least one gesture")
        }
        val merged = current.mappings.toMutableMap()
        for (key in patchMappings.keys()) {
            val gesture = DikcizGesture.fromPersistedValue(key)
                ?: throw HomeConfigException("$context.mappings.$key is not a gesture")
            if (patchMappings.isNull(key)) {
                merged.remove(gesture)
            } else {
                val mapping = patchMappings.opt(key) as? JSONObject
                    ?: throw HomeConfigException(
                        "$context.mappings.$key must be an object or null",
                    )
                merged[gesture] = parseMapping(mapping, "$context.mappings.$key")
            }
        }
        val updated = DikcizGesturesConfiguration(merged)
        validate(updated, context)
        return updated
    }

    fun parseMappings(
        document: JSONObject,
        context: String,
    ): Map<DikcizGesture, DikcizGestureMapping> {
        val mappings = mutableMapOf<DikcizGesture, DikcizGestureMapping>()
        for (key in document.keys()) {
            val gesture = DikcizGesture.fromPersistedValue(key)
                ?: throw HomeConfigException("$context.$key is not a gesture")
            val mapping = document.opt(key) as? JSONObject
                ?: throw HomeConfigException("$context.$key must be an object")
            mappings[gesture] = parseMapping(mapping, "$context.$key")
        }
        return mappings
    }

    fun parseMapping(document: JSONObject, context: String): DikcizGestureMapping {
        DikcizStrictJson.requireOnlyKeys(document, ACTION_KEYS, context)
        val kindValue = DikcizStrictJson.requireString(
            document, "kind", context, 32,
        )
        val kind = DikcizGestureActionKind.fromPersistedValue(kindValue)
            ?: throw HomeConfigException("$context.kind is not a gesture action")
        val action = DikcizGestureAction(
            kind = kind,
            pageId = DikcizStrictJson.optionalString(
                document, "pageId", context, 80, DikcizStrictJson.ID_PATTERN,
            ),
            profileId = DikcizStrictJson.optionalString(
                document, "profileId", context, 80, DikcizStrictJson.ID_PATTERN,
            ),
            component = DikcizStrictJson.optionalString(
                document, "component", context, 512,
                DikcizStrictJson.COMPONENT_PATTERN,
            ),
            scriptId = DikcizStrictJson.optionalString(
                document, "scriptId", context, 80, DikcizStrictJson.ID_PATTERN,
            ),
            modeId = DikcizStrictJson.optionalString(
                document, "modeId", context, 80, DikcizStrictJson.ID_PATTERN,
            ),
        )
        validateAction(action, context)
        return DikcizGestureMapping(
            action = action,
            edgeOnly = DikcizStrictJson.optionalBoolean(
                document, "edgeOnly", context, true,
            ),
        )
    }

    fun validateAction(action: DikcizGestureAction, context: String) {
        val required = when (action.kind) {
            DikcizGestureActionKind.SelectPage -> "pageId" to action.pageId
            DikcizGestureActionKind.SwitchProfile -> "profileId" to action.profileId
            DikcizGestureActionKind.LaunchApp -> "component" to action.component
            DikcizGestureActionKind.RunScript -> "scriptId" to action.scriptId
            DikcizGestureActionKind.ActivateContextMode -> "modeId" to action.modeId
            else -> null
        }
        if (required != null && required.second == null) {
            throw HomeConfigException(
                "$context.${required.first} is required for ${action.kind.persistedValue}",
            )
        }
        val present = listOfNotNull(
            action.pageId?.let { "pageId" },
            action.profileId?.let { "profileId" },
            action.component?.let { "component" },
            action.scriptId?.let { "scriptId" },
            action.modeId?.let { "modeId" },
        )
        val allowed = required?.first?.let(::setOf).orEmpty()
        if (present.any { it !in allowed }) {
            throw HomeConfigException(
                "$context carries a target field ${action.kind.persistedValue} does not use",
            )
        }
    }

    fun validate(configuration: DikcizGesturesConfiguration, context: String) {
        for ((gesture, mapping) in configuration.mappings) {
            validateAction(mapping.action, "$context.mappings.${gesture.persistedValue}")
        }
    }

    fun DikcizGesturesConfiguration.toJson(): JSONObject = JSONObject()
        .put("version", VERSION)
        .put("mappings", JSONObject().apply {
            for (gesture in DikcizGesture.entries) {
                mappings[gesture]?.let {
                    put(gesture.persistedValue, it.toJson())
                }
            }
        })

    /** Effective view for `gesturesGet`: defaults merged, annotated. */
    fun DikcizGesturesConfiguration.toResultJson(): JSONObject = JSONObject()
        .put("version", VERSION)
        .put("mappings", JSONObject().apply {
            for (gesture in DikcizGesture.entries) {
                put(
                    gesture.persistedValue,
                    mapping(gesture).toJson()
                        .put("configured", gesture in mappings),
                )
            }
        })
        .put(
            "precedence",
            JSONArray(
                listOf(
                    "keyguard/drawer/dialog/safeMode/editing: no gesture",
                    "dock/agentCards/chrome own their touches",
                    "widgets own theirs except bottom-zone swipeUp",
                    "doubleTapEmpty/longPressEmpty require empty space",
                    "edgeOnly horizontal swipes yield to page navigation",
                ),
            ),
        )
}
