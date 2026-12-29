package org.fossify.home.dikciz

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import org.json.JSONArray
import org.json.JSONObject

/**
 * Shared strict-JSON helpers for the T4 config namespaces
 * (`launcher.gestures`, `launcher.searchProviders`,
 * `launcher.profiles`). Unknown keys,
 * wrong types and out-of-range values reject the whole document or
 * patch, mirroring [DikcizFrecencyCodec] / [DikcizChromeCodec]:
 * public config is untrusted input and a silently dropped field is
 * a silently changed launcher.
 */
internal object DikcizStrictJson {
    val ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,79}")
    val PACKAGE_PATTERN =
        Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    // Optional `#u<serial>` suffix: a work copy's
    // serialized key (PL-2.6 membership).
    val COMPONENT_PATTERN = Regex(
        "[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+/" +
            "[A-Za-z0-9_.$]+(#u[0-9]+)?",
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
 * it verbatim and keep the hardcoded swipe-up drawer. The legacy
 * `runScript` kind (script runtime removed 0.97.0) loads inert as
 * `none` and is rejected in new patches. Every action is something the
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

    // PL-9.3: Android's own screens and the Home menu. Assigned to
    // nothing until the owner chooses, so written only then.
    Notifications("notifications"),
    QuickSettings("quickSettings"),
    RecentApps("recentApps"),
    LockScreen("lockScreen"),
    HomeMenu("homeMenu"),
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
    val modeId: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("kind", kind.persistedValue)
        .apply {
            pageId?.let { put("pageId", it) }
            profileId?.let { put("profileId", it) }
            component?.let { put("component", it) }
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
     * When true (default) canvas paging wins: the gesture fires
     * only where paging cannot (no neighbour page that way, or
     * the dock/bottom-zone drawer handle for swipeUp), so mapping
     * a swipe never breaks page navigation. Setting it false is
     * an explicit owner choice to take that swipe over from
     * paging on the canvas.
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
    /** Bottom chrome row specifically (not the page-indicator rails). */
    val startOnBottomChrome: Boolean = false,
    val startOnWidget: Boolean = false,
    /**
     * The widget under the finger draws web content: it keeps a
     * swipe that pages nowhere.
     */
    val startOnHtmlWidget: Boolean = false,
    /**
     * Touch started on a bundled widget that declared a vertical
     * scroll region (agenda list). Vertical drags scroll the
     * widget while it can scroll that way; horizontal drags and
     * edge-strip drags still page.
     */
    val startOnScrollableWidget: Boolean = false,
    val widgetCanScrollUp: Boolean = false,
    val widgetCanScrollDown: Boolean = false,
    /**
     * The HTML widget under the finger has not said yet whether
     * it can scroll: the app list must not take the drag.
     */
    val widgetScrollUnknown: Boolean = false,
    /** Within the widget's left/right edge strip: always pages. */
    val startInWidgetEdgeStrip: Boolean = false,
    /**
     * Touch started inside a bundled widget's declared gesture
     * region (the frequent-apps Aa letter pad), or while that
     * widget gesture is active. The widget owns the whole touch:
     * no paging, no mapped gesture, no drawer swipe-up — the
     * swipe is letter input, not navigation. Wins over the
     * edge strip and the bottom zone, which would otherwise
     * steal a pad swipe starting near a widget edge.
     */
    val startOnWidgetGestureRegion: Boolean = false,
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

/**
 * Private toggleDnd gesture pins. Stored in the legacy
 * `filesDir/control/context-modes.json` document (only its
 * `dndPins` section is read or written now; other legacy keys
 * are preserved verbatim), excluded from backup/undo. A
 * corrupt store fails closed: no pins.
 */
internal object DikcizDndPinStore {
    private const val FILE_NAME = "context-modes.json"
    private const val VERSION = 1

    private fun storeFile(context: Context) =
        File(context.filesDir, "control/$FILE_NAME")

    @Synchronized
    private fun readDocument(context: Context): JSONObject {
        val file = storeFile(context)
        if (!file.exists() && !File(file.path + ".bak").exists()) {
            return JSONObject().put("version", VERSION)
        }
        return try {
            val document = JSONObject(
                AtomicFile(file).openRead().use {
                    it.readBytes().toString(StandardCharsets.UTF_8)
                },
            )
            if (document.optInt("version") != VERSION) {
                JSONObject().put("version", VERSION)
            } else {
                document
            }
        } catch (_: Exception) {
            JSONObject().put("version", VERSION)
        }
    }

    private fun pins(document: JSONObject): Map<String, String> {
        val pins = document.optJSONObject("dndPins") ?: return emptyMap()
        return pins.keys().asSequence()
            .associateWith { pins.optString(it) }
            .filterValues { it.isNotEmpty() }
    }

    @Synchronized
    private fun writePins(context: Context, pins: Map<String, String>) {
        val document = readDocument(context)
            .put("dndPins", JSONObject(pins as Map<*, *>))
        val file = storeFile(context)
        val parent = file.parentFile ?: return
        if (!parent.exists() && !parent.mkdirs()) return
        val atomicFile = AtomicFile(file)
        var output: FileOutputStream? = null
        try {
            output = atomicFile.startWrite()
            output.write(document.toString(2).toByteArray(StandardCharsets.UTF_8))
            output.fd.sync()
            atomicFile.finishWrite(output)
        } catch (_: Exception) {
            output?.let(atomicFile::failWrite)
        }
    }

    /** Revoke pins by key (deleted profile / removed mapping). */
    fun revokePins(context: Context, keys: Collection<String>) {
        if (keys.isEmpty()) return
        val current = pins(readDocument(context))
        val updated = current - keys.toSet()
        if (updated != current) writePins(context, updated)
    }

    /**
     * Replace one source's toggleDnd pins with exactly [mappings].
     * Callers gate on DND authoring authority.
     */
    fun syncToggleDndPins(
        context: Context,
        source: String,
        mappings: Map<DikcizGesture, DikcizGestureMapping>?,
    ) {
        val kept = pins(readDocument(context)) -
            DikcizToggleDndPins.pinKeysFor(source)
        writePins(
            context,
            kept + DikcizToggleDndPins.pinsFor(source, mappings),
        )
    }

    fun toggleDndPinned(
        context: Context,
        source: String,
        gesture: DikcizGesture,
        mapping: DikcizGestureMapping,
    ): Boolean = DikcizToggleDndPins.isPinned(
        pins(readDocument(context)), source, gesture, mapping,
    )
}

/**
 * Bundled-widget gesture-region declaration (`gestureRegion` host
 * command, the gesture analogue of `scrollRegion`): the widget
 * reports the CSS-pixel rect of a hold-and-swipe control inside
 * its own viewport (declared ahead of any touch, on layout), plus
 * whether that gesture is currently active. Honoured only for
 * bundled-shipped source, like the scroll declaration, so an
 * owner-authored widget cannot carve itself out of paging or
 * long-press editing. The rect is size-capped: a carve-out is a
 * control, not the whole card, so paging and long-press edit
 * stay reachable everywhere else on the widget.
 */
internal data class DikcizWidgetGestureRegion(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val active: Boolean = false,
) {
    /** CSS-pixel point inside the declared rect. */
    fun contains(x: Float, y: Float): Boolean =
        x >= left && x < right && y >= top && y < bottom

    /**
     * Native long-press (widget edit actions) is suppressed for a
     * press starting in the region — holding the control is how
     * the widget gesture starts — and anywhere on the widget
     * while the gesture is active, so dwelling over the pad it
     * opens cannot pop the edit sheet mid-query.
     */
    fun suppressesLongPress(x: Float, y: Float): Boolean =
        active || contains(x, y)

    companion object {
        private const val MAXIMUM_COORDINATE = 10_000.0
        private const val MAXIMUM_EXTENT = 512.0

        /** Validated declaration, or null when malformed/oversized. */
        fun validated(
            left: Double,
            top: Double,
            right: Double,
            bottom: Double,
            active: Boolean,
        ): DikcizWidgetGestureRegion? {
            val values = listOf(left, top, right, bottom)
            if (values.any { !it.isFinite() } ||
                left < 0.0 || top < 0.0 ||
                right <= left || bottom <= top ||
                right > MAXIMUM_COORDINATE ||
                bottom > MAXIMUM_COORDINATE ||
                right - left > MAXIMUM_EXTENT ||
                bottom - top > MAXIMUM_EXTENT
            ) {
                return null
            }
            return DikcizWidgetGestureRegion(
                left.toFloat(), top.toFloat(),
                right.toFloat(), bottom.toFloat(), active,
            )
        }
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
     * The gesture map, highest precedence first.
     *
     * Every gesture: keyguard / drawer / dialog / safe-mode /
     * widget editing refuse it (presence safety), and a touch
     * starting in a bundled widget's declared gesture region
     * (frequent-apps letter pad) is the widget's outright.
     *
     * Swipe-up (PL-4.3 table, first match):
     * 1. Dock/taskbar or the lowest 140dp: the app list, unless
     *    the owner set swipe-up: another action runs and `none`
     *    does nothing there too.
     * 2. Scrollable content that can still scroll up scrolls
     *    (edge-strip starts excluded). Agent cards and chrome
     *    above the bottom band keep their own touches.
     * 3. A swipe-up the owner assigned to something other than
     *    the app list: that action (an `edgeOnly: false` app
     *    list mapping counts, as the explicit takeover).
     * 4. A page below: the next page.
     * 5. Otherwise the app list, unless the owner mapped
     *    swipe-up to `none`.
     *
     * Every other gesture:
     * 1. Dock/recents row, agent cards and chrome own their
     *    touches.
     * 2. Scrollable widget: a vertical swipe the widget can
     *    still scroll is the widget's, before paging; at the
     *    scroll edge the same swipe pages. Horizontal swipes
     *    and edge-strip starts always page.
     * 3. Canvas paging: horizontal changes column, vertical
     *    changes row, whenever a neighbour page exists that
     *    way. Paging wins over mappings with `edgeOnly` (the
     *    default); an explicit `edgeOnly: false` mapping takes
     *    that swipe over from paging.
     * 4. No neighbour that way: the mapping fires on empty
     *    space. Widgets still own their touches.
     */
    fun resolve(
        gesture: DikcizGesture,
        configuration: DikcizGesturesConfiguration,
        context: DikcizGestureContext,
    ): DikcizGestureDecision {
        val mapping = configuration.mapping(gesture)
        val mapped = mapping.action.kind != DikcizGestureActionKind.None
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
        }
        if (gesture == DikcizGesture.SwipeUp) {
            return resolveSwipeUp(configuration, context)
        }
        when {
            context.startOnDock ->
                return DikcizGestureDecision.Ignore("dock")
            context.startOnCards ->
                return DikcizGestureDecision.Ignore("agent_cards")
            context.startOnChrome ->
                return DikcizGestureDecision.Ignore("chrome")
            context.startOnWidgetGestureRegion ->
                return DikcizGestureDecision.Ignore("widget_gesture_region")
        }
        // Scrollable widget: vertical drags belong to the widget
        // while it can scroll that way (nested-scroll handoff:
        // at the edge, paging below takes the same swipe).
        if (gesture == DikcizGesture.SwipeDown &&
            context.startOnScrollableWidget &&
            !context.startInWidgetEdgeStrip &&
            context.widgetCanScrollUp
        ) {
            return DikcizGestureDecision.Ignore("widget_scroll")
        }
        // Canvas paging: a swipe toward an existing neighbour page
        // changes pages, including swipes starting on tiles/widgets
        // (the page canvas covers the screen, so empty-space-only
        // paging would never fire).
        val pagingDirection = when (gesture) {
            DikcizGesture.SwipeDown ->
                PageMoveDirection.Up.takeIf { context.hasPageAbove }
            DikcizGesture.SwipeLeft ->
                PageMoveDirection.Right.takeIf { context.hasPageToRight }
            DikcizGesture.SwipeRight ->
                PageMoveDirection.Left.takeIf { context.hasPageToLeft }
            else -> null
        }
        val explicitlyMapped = configuration.mappings.containsKey(gesture) &&
            mapped
        if (pagingDirection != null &&
            (!explicitlyMapped || mapping.edgeOnly)
        ) {
            return DikcizGestureDecision.Paging(pagingDirection)
        }
        if (!mapped) {
            return DikcizGestureDecision.Ignore("unmapped")
        }
        if (context.startOnWidget) {
            return DikcizGestureDecision.Ignore("widget")
        }
        return DikcizGestureDecision.Fire(mapping.action)
    }

    private fun resolveSwipeUp(
        configuration: DikcizGesturesConfiguration,
        context: DikcizGestureContext,
    ): DikcizGestureDecision {
        // The widget's hold-and-swipe control owns the touch
        // from its start, bottom band included.
        if (context.startOnWidgetGestureRegion) {
            return DikcizGestureDecision.Ignore("widget_gesture_region")
        }
        val appList =
            DikcizGestureDecision.Fire(DikcizGestureAction.OPEN_DRAWER)
        val assigned = configuration.mappings[DikcizGesture.SwipeUp]
        val kind = assigned?.action?.kind
        if (context.startOnDock || context.startInBottomZone) {
            // The owner's setting wins; unset means the app list.
            return when {
                assigned == null -> appList
                kind == DikcizGestureActionKind.None ->
                    DikcizGestureDecision.Ignore("unmapped")
                else -> DikcizGestureDecision.Fire(assigned.action)
            }
        }
        if (context.startOnCards) {
            return DikcizGestureDecision.Ignore("agent_cards")
        }
        if (context.startOnChrome) {
            return DikcizGestureDecision.Ignore("chrome")
        }
        if (context.startOnScrollableWidget &&
            !context.startInWidgetEdgeStrip &&
            context.widgetCanScrollDown
        ) {
            return DikcizGestureDecision.Ignore("widget_scroll")
        }
        val assignedAction = assigned != null &&
            kind != DikcizGestureActionKind.None &&
            (kind != DikcizGestureActionKind.OpenDrawer || !assigned.edgeOnly)
        if (assigned != null && assignedAction) {
            return DikcizGestureDecision.Fire(assigned.action)
        }
        if (context.hasPageBelow) {
            return DikcizGestureDecision.Paging(PageMoveDirection.Down)
        }
        if (kind == DikcizGestureActionKind.None) {
            return DikcizGestureDecision.Ignore("unmapped")
        }
        if (context.widgetScrollUnknown) {
            return DikcizGestureDecision.Ignore("widget_scroll_unknown")
        }
        return appList
    }
}

internal object DikcizGesturesCodec {
    const val GESTURES_KEY = "gestures"
    private const val VERSION = 1
    private val KEYS = setOf("version", "mappings")
    val PATCH_KEYS = setOf("mappings")
    // "scriptId" stays parseable so legacy runScript mappings load
    // inert; new writes never emit it.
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
        DikcizStrictJson.requireOnlyKeys(patch, PATCH_KEYS, context)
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
                merged[gesture] = parseMapping(mapping, "$context.mappings.$key", legacyInert = false)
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

    fun parseMapping(
        document: JSONObject,
        context: String,
        legacyInert: Boolean = true,
    ): DikcizGestureMapping {
        DikcizStrictJson.requireOnlyKeys(document, ACTION_KEYS, context)
        val kindValue = DikcizStrictJson.requireString(
            document, "kind", context, 32,
        )
        if (kindValue == "runScript") {
            if (!legacyInert) {
                throw HomeConfigException(
                    "$context.kind runScript was removed with the " +
                        "script runtime (0.97.0)",
                )
            }
            return DikcizGestureMapping(
                action = DikcizGestureAction.NONE,
                edgeOnly = DikcizStrictJson.optionalBoolean(
                    document, "edgeOnly", context, true,
                ),
            )
        }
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
                    "bundled widget gesture region owns its touches (no paging)",
                    "doubleTapEmpty/longPressEmpty require empty space",
                    "edgeOnly horizontal swipes yield to page navigation",
                ),
            ),
        )
}
