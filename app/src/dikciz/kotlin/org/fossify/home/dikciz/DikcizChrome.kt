package org.fossify.home.dikciz

import android.content.Context
import java.io.File
import kotlin.math.exp
import kotlin.math.ln
import org.json.JSONArray
import org.json.JSONObject

/**
 * Convenience configuration for the native chrome around the page grid: the
 * dynamic dock row, the page-indicator rails and the bottom mini-shortcut
 * row. It lives in the public configuration under `launcher.chrome`, a
 * sibling of the strict `launcher.home` object, so older builds preserve it
 * verbatim as an unknown launcher namespace and simply render their fixed
 * chrome. Nothing here is security policy: a shortcut only launches an app
 * or a built-in launcher action when the owner taps it, exactly like an
 * app widget already could.
 */
internal enum class DikcizDockMode(val persistedValue: String) {
    /** No native dock row; any dock is ordinary page widgets, as before. */
    Static("static"),

    /** Most recently foregrounded apps first, from usage-access events. */
    Recents("recents"),

    /** Frequency-plus-recency score over the same usage window. */
    Frecency("frecency"),

    /**
     * Next-app suggestions first (the 0.55.0 suggestion engine,
     * confidence-gated), remaining slots filled from the frecency
     * ranking (0.72.0). The whole row is the prediction surface:
     * there is no separate variable slot and no stability state,
     * so the row may reorder on any refresh. The chrome
     * shortcuts/toggles row below stays separate and static.
     */
    Predictive("predictive"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizDockMode? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal enum class DikcizPageIndicatorMode(val persistedValue: String) {
    /** Full-thickness rails, collapsed when an axis has fewer than two pages. */
    Auto("auto"),

    /** Thin rails with smaller dots; still collapsed below two pages. */
    Compact("compact"),

    /** Thin rails drawn over the page canvas, taking no layout space. */
    Overlay("overlay"),

    /** Thin rails that fade out shortly after each page change. */
    AutoHide("autoHide"),

    /** No rails at all; page creation stays in the launcher control sheet. */
    Hidden("hidden"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizPageIndicatorMode? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal enum class DikcizChromeAction(val persistedValue: String) {
    AppDrawer("appDrawer"),
    PageSearch("pageSearch"),
    Assistant("assistant"),
    LauncherControl("launcherControl"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizChromeAction? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal enum class DikcizChromeShortcutKind(val persistedValue: String) {
    App("app"),
    Action("action"),
    /** Quick-toggle tile with live state (0.61.0). */
    Toggle("toggle"),
    /** Jump to a launcher page by ID (0.61.0). */
    Page("page"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizChromeShortcutKind? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

internal data class DikcizChromeShortcut(
    val kind: DikcizChromeShortcutKind,
    val component: String? = null,
    val action: DikcizChromeAction? = null,
    val toggle: DikcizDockToggle? = null,
    val pageId: String? = null,
    val label: String? = null,
) {
    companion object {
        fun app(component: String, label: String? = null): DikcizChromeShortcut =
            DikcizChromeShortcut(DikcizChromeShortcutKind.App, component = component, label = label)

        fun action(action: DikcizChromeAction, label: String? = null): DikcizChromeShortcut =
            DikcizChromeShortcut(DikcizChromeShortcutKind.Action, action = action, label = label)

        fun toggle(toggle: DikcizDockToggle, label: String? = null): DikcizChromeShortcut =
            DikcizChromeShortcut(DikcizChromeShortcutKind.Toggle, toggle = toggle, label = label)

        fun page(pageId: String, label: String? = null): DikcizChromeShortcut =
            DikcizChromeShortcut(DikcizChromeShortcutKind.Page, pageId = pageId, label = label)
    }
}

internal data class DikcizChromeConfiguration(
    val dockMode: DikcizDockMode = DikcizDockMode.Recents,
    val dockCount: Int = DEFAULT_DOCK_COUNT,
    /**
     * Dock row height in dp; button width and icon size derive
     * from it in the dock view. The default is deliberately
     * larger than a minimum touch target: the recents row is a
     * primary surface and its swipe-up opens the drawer.
     */
    val dockHeightDp: Int = DEFAULT_DOCK_HEIGHT_DP,
    /**
     * Text labels under bottom chrome shortcut icons; off by
     * default. Scopes to the chrome row only — the frequent/
     * recents dock row never labels (owner decision 2026-12-18).
     */
    val dockShowLabels: Boolean = false,
    /**
     * Reason line under each taskbar icon (SURF-CFG,
     * default on). Off hides the line and its spoken
     * reason; the taskbar order and mis-tap cooldown are
     * unchanged. Persisted only when off, so the default
     * config stays readable by older builds; off is a
     * non-default value older strict codecs refuse.
     */
    val dockShowReasons: Boolean = true,
    /**
     * Dot on apps that have notifications (PL-9.1, default
     * off). Needs Android notification access, which the owner
     * grants on the phone. Persisted only when on; on is a
     * non-default value older strict codecs refuse.
     */
    val notificationDots: Boolean = false,
    /**
     * Returning Home keeps the last selected page instead of
     * reselecting the home page (0.71.0, default on). The
     * selected page already persists in the manifest, so this
     * also survives process death; off restores the old
     * Home-intent reselects-home behaviour.
     */
    val rememberLastPage: Boolean = true,
    /**
     * Global default for in-group member auto-sort by
     * frecency + prediction (0.71.0, default on). A group's
     * own autoSort field overrides this per group.
     */
    val groupAutoSort: Boolean = true,
    val pageIndicatorMode: DikcizPageIndicatorMode = DikcizPageIndicatorMode.AutoHide,
    val chromeShortcuts: List<DikcizChromeShortcut> = DEFAULT_SHORTCUTS,
    /**
     * One-time 0.93.0 seeding of the Shizuku + Termux bridge
     * switches into an existing chrome layout. True once the
     * migration has run (or on a fresh default layout, which
     * already includes both); removing a switch afterwards
     * sticks. Persisted always: the seeded toggle values
     * already break strict downgrade parsing, so the marker
     * adds no new downgrade class.
     */
    val bridgeTogglesSeeded: Boolean = true,
) {
    companion object {
        const val DEFAULT_DOCK_COUNT = 8
        const val MINIMUM_DOCK_COUNT = 1
        // The row scrolls horizontally past the screen width,
        // so the cap is a density choice, not a fit limit.
        const val MAXIMUM_DOCK_COUNT = 16
        const val DEFAULT_DOCK_HEIGHT_DP = 64
        const val MINIMUM_DOCK_HEIGHT_DP = 48
        const val MAXIMUM_DOCK_HEIGHT_DP = 96
        const val MAXIMUM_CHROME_SHORTCUTS = 8

        /**
         * Default chrome row: Apps, Assistant and Control plus
         * the Shizuku and Termux bridge switches (0.93.0, owner
         * direction: both switches live in the bottom chrome).
         * Page search left the defaults in 0.95.0 (owner
         * direction: page search only, useless to him; the
         * action itself stays available in the chrome editor
         * and over MCP, and a persisted layout that has it is
         * untouched).
         */
        val DEFAULT_SHORTCUTS: List<DikcizChromeShortcut> = listOf(
            DikcizChromeShortcut.action(DikcizChromeAction.AppDrawer),
            DikcizChromeShortcut.action(DikcizChromeAction.Assistant),
            DikcizChromeShortcut.action(DikcizChromeAction.LauncherControl),
            DikcizChromeShortcut.toggle(DikcizDockToggle.Shizuku),
            DikcizChromeShortcut.toggle(DikcizDockToggle.Termux),
        )

        /** Bridge switches seeded into existing layouts once. */
        val BRIDGE_TOGGLES: List<DikcizDockToggle> = listOf(
            DikcizDockToggle.Shizuku,
            DikcizDockToggle.Termux,
        )

        /**
         * Append any missing bridge switches to an existing
         * layout without touching what is there: order and
         * entries are preserved, switches already placed stay
         * where the owner put them, a full row (8) is left
         * alone, and a deliberately empty row stays empty.
         */
        fun seedBridgeToggles(
            shortcuts: List<DikcizChromeShortcut>,
        ): List<DikcizChromeShortcut> {
            if (shortcuts.isEmpty()) return shortcuts
            val present = shortcuts.mapNotNull { it.toggle }.toSet()
            val missing = BRIDGE_TOGGLES.filter { it !in present }
            if (missing.isEmpty()) return shortcuts
            if (shortcuts.size + missing.size >
                MAXIMUM_CHROME_SHORTCUTS
            ) {
                return shortcuts
            }
            return shortcuts + missing.map {
                DikcizChromeShortcut.toggle(it)
            }
        }
    }
}

/**
 * The shortcuts actually rendered. Empty shortcuts plus hidden page
 * indicators would leave no touch path to the drawer, page creation or
 * settings (a lockout the owner could only escape over the control
 * plane), so that one combination is guarded at render time with a
 * single launcher-control pill. The persisted configuration is not
 * rewritten: adding any shortcut or unhiding the indicators restores
 * exactly what was configured, and a configuration file written before
 * this guard still loads instead of failing the whole document.
 */
internal fun DikcizChromeConfiguration.effectiveShortcuts(): List<DikcizChromeShortcut> =
    if (chromeShortcuts.isEmpty() &&
        pageIndicatorMode == DikcizPageIndicatorMode.Hidden
    ) {
        listOf(DikcizChromeShortcut.action(DikcizChromeAction.LauncherControl))
    } else {
        chromeShortcuts
    }

/**
 * Visible label under a chrome-row slot. Toggle tiles always carry
 * one (abstract toggles are unreadable as glyphs alone); every
 * other kind — action, page and app alike — labels exactly when
 * `dockShowLabels` is on. App slots were missing this in 0.65.0,
 * so they stayed bare even with labels enabled.
 */
internal fun dikcizChromeDisplayLabel(
    kind: DikcizChromeShortcutKind,
    label: String,
    dockShowLabels: Boolean,
): String? =
    if (kind == DikcizChromeShortcutKind.Toggle || dockShowLabels) {
        label
    } else {
        null
    }

/**
 * Whether the rendered chrome entries are stale. The entry cache
 * must key on everything an entry bakes in at render time, not
 * only the shortcut list: flipping `dockShowLabels` alone (the
 * 0.65.0 partial chromeSet) left action/page labels null from the
 * first render, so only the always-labeled toggles showed text.
 */
internal fun dikcizChromeEntriesStale(
    renderedShortcuts: List<DikcizChromeShortcut>?,
    shortcuts: List<DikcizChromeShortcut>,
    renderedShowLabels: Boolean?,
    dockShowLabels: Boolean,
    renderedButtonCount: Int,
): Boolean =
    shortcuts != renderedShortcuts ||
        renderedShowLabels != dockShowLabels ||
        renderedButtonCount != shortcuts.size

/**
 * Opaque dock semantic ID: slot index only, never the package or label.
 * The dock order is usage data (most recently foregrounded first), so a
 * semantic ID or snapshot label naming the app would hand ordered
 * recents to every snapshot holder (ui.read, commandUiControl scripts)
 * without a usage grant. Identity stays in the first-party view's
 * accessibility label for the owner; snapshot projection redacts it for
 * actors without usage authority.
 */
internal fun dikcizDockSemanticID(index: Int): String = "launcher:dock:$index"

/**
 * Whether a dock refresh must compute suggestion entries. A placed
 * suggestions widget always needs them; predictive dock mode needs
 * them even with no widget placed, because the dock row itself is
 * the suggestion surface (0.72.0). The caller still gates on
 * `suggestionsEnabled`: with suggestions off, predictive mode is a
 * plain frecency fill.
 */
internal fun dikcizDockNeedsSuggestionEntries(
    dockMode: DikcizDockMode,
    hasSuggestionsWidget: Boolean,
): Boolean =
    hasSuggestionsWidget || dockMode == DikcizDockMode.Predictive

/**
 * Strict JSON boundary for `launcher.chrome`, mirroring
 * [DikcizLauncherBackgroundCodec]: unknown keys, unknown enum values and
 * out-of-range numbers reject the whole configuration document instead of
 * being silently dropped, so a typo cannot quietly reset the owner's chrome.
 */
internal object DikcizChromeCodec {
    const val CHROME_KEY = "chrome"
    const val DOCK_MODE_KEY = "dockMode"
    const val DOCK_COUNT_KEY = "dockCount"
    const val DOCK_HEIGHT_DP_KEY = "dockHeightDp"
    const val DOCK_SHOW_LABELS_KEY = "dockShowLabels"
    const val DOCK_SHOW_REASONS_KEY = "dockShowReasons"
    const val NOTIFICATION_DOTS_KEY = "notificationDots"
    // D29-6: retired top search bar. The key stays in
    // the allowed set so configs written by older builds
    // load; its value is ignored and never written.
    const val TOP_SEARCH_BAR_KEY = "topSearchBar"
    const val REMEMBER_LAST_PAGE_KEY = "rememberLastPage"
    const val GROUP_AUTO_SORT_KEY = "groupAutoSort"
    const val PAGE_INDICATOR_MODE_KEY = "pageIndicatorMode"
    const val CHROME_SHORTCUTS_KEY = "chromeShortcuts"
    const val BRIDGE_TOGGLES_SEEDED_KEY = "bridgeTogglesSeeded"

    private const val KIND_KEY = "kind"
    private const val COMPONENT_KEY = "component"
    private const val ACTION_KEY = "action"
    private const val TOGGLE_KEY = "toggle"
    private const val PAGE_ID_KEY = "pageId"
    private const val LABEL_KEY = "label"
    private const val MAXIMUM_LABEL_CHARACTERS = 64
    private const val MAXIMUM_COMPONENT_CHARACTERS = 512
    private const val MAXIMUM_ENUM_CHARACTERS = 32

    private val CHROME_KEYS = setOf(
        DOCK_MODE_KEY,
        DOCK_COUNT_KEY,
        DOCK_HEIGHT_DP_KEY,
        DOCK_SHOW_LABELS_KEY,
        DOCK_SHOW_REASONS_KEY,
        NOTIFICATION_DOTS_KEY,
        TOP_SEARCH_BAR_KEY,
        REMEMBER_LAST_PAGE_KEY,
        GROUP_AUTO_SORT_KEY,
        PAGE_INDICATOR_MODE_KEY,
        CHROME_SHORTCUTS_KEY,
        BRIDGE_TOGGLES_SEEDED_KEY,
    )
    private val SHORTCUT_KEYS = setOf(KIND_KEY, COMPONENT_KEY, ACTION_KEY, TOGGLE_KEY, PAGE_ID_KEY, LABEL_KEY)

    fun parseOptional(launcher: JSONObject, context: String): DikcizChromeConfiguration {
        if (!launcher.has(CHROME_KEY)) {
            return DikcizChromeConfiguration()
        }
        val chromeContext = "$context.$CHROME_KEY"
        val document = launcher.opt(CHROME_KEY) as? JSONObject
            ?: throw HomeConfigException("$chromeContext must be an object")
        document.requireOnlyChromeKeys(CHROME_KEYS, chromeContext)
        val defaults = DikcizChromeConfiguration()
        val configuration = DikcizChromeConfiguration(
            dockMode = document.optionalEnum(DOCK_MODE_KEY, chromeContext, defaults.dockMode) {
                DikcizDockMode.fromPersistedValue(it)
            },
            dockCount = document.optionalInt(
                DOCK_COUNT_KEY, chromeContext, defaults.dockCount,
            ),
            dockHeightDp = document.optionalInt(
                DOCK_HEIGHT_DP_KEY, chromeContext, defaults.dockHeightDp,
            ),
            dockShowLabels = document.optionalBoolean(
                DOCK_SHOW_LABELS_KEY, chromeContext,
                defaults.dockShowLabels,
            ),
            dockShowReasons = document.optionalBoolean(
                DOCK_SHOW_REASONS_KEY, chromeContext,
                defaults.dockShowReasons,
            ),
            notificationDots = document.optionalBoolean(
                NOTIFICATION_DOTS_KEY, chromeContext,
                defaults.notificationDots,
            ),
            rememberLastPage = document.optionalBoolean(
                REMEMBER_LAST_PAGE_KEY, chromeContext,
                defaults.rememberLastPage,
            ),
            groupAutoSort = document.optionalBoolean(
                GROUP_AUTO_SORT_KEY, chromeContext,
                defaults.groupAutoSort,
            ),
            pageIndicatorMode = document.optionalEnum(
                PAGE_INDICATOR_MODE_KEY,
                chromeContext,
                defaults.pageIndicatorMode,
            ) { DikcizPageIndicatorMode.fromPersistedValue(it) },
            chromeShortcuts = if (document.has(CHROME_SHORTCUTS_KEY)) {
                val parsed = parseShortcuts(
                    document.opt(CHROME_SHORTCUTS_KEY) as? JSONArray
                        ?: throw HomeConfigException(
                            "$chromeContext.$CHROME_SHORTCUTS_KEY must be an array",
                        ),
                    "$chromeContext.$CHROME_SHORTCUTS_KEY",
                )
                // 0.93.0 one-time migration: a layout written
                // before the marker existed gains the Shizuku +
                // Termux switches appended, layout otherwise
                // untouched. Once the marker persists, removal
                // sticks.
                if (document.has(BRIDGE_TOGGLES_SEEDED_KEY)) {
                    parsed
                } else {
                    DikcizChromeConfiguration
                        .seedBridgeToggles(parsed)
                }
            } else {
                defaults.chromeShortcuts
            },
            bridgeTogglesSeeded = true,
        )
        validate(configuration, chromeContext)
        return configuration
    }

    fun parseShortcuts(array: JSONArray, context: String): List<DikcizChromeShortcut> {
        if (array.length() > DikcizChromeConfiguration.MAXIMUM_CHROME_SHORTCUTS) {
            throw HomeConfigException(
                "$context must contain at most " +
                    "${DikcizChromeConfiguration.MAXIMUM_CHROME_SHORTCUTS} shortcuts",
            )
        }
        return List(array.length()) { index ->
            parseShortcut(array.opt(index), "$context[$index]")
        }
    }

    fun validate(configuration: DikcizChromeConfiguration, context: String) {
        if (configuration.dockCount !in
            DikcizChromeConfiguration.MINIMUM_DOCK_COUNT..
            DikcizChromeConfiguration.MAXIMUM_DOCK_COUNT
        ) {
            throw HomeConfigException(
                "$context.$DOCK_COUNT_KEY must be between " +
                    "${DikcizChromeConfiguration.MINIMUM_DOCK_COUNT} and " +
                    "${DikcizChromeConfiguration.MAXIMUM_DOCK_COUNT}",
            )
        }
        if (configuration.dockHeightDp !in
            DikcizChromeConfiguration.MINIMUM_DOCK_HEIGHT_DP..
            DikcizChromeConfiguration.MAXIMUM_DOCK_HEIGHT_DP
        ) {
            throw HomeConfigException(
                "$context.$DOCK_HEIGHT_DP_KEY must be between " +
                    "${DikcizChromeConfiguration.MINIMUM_DOCK_HEIGHT_DP} and " +
                    "${DikcizChromeConfiguration.MAXIMUM_DOCK_HEIGHT_DP}",
            )
        }
        if (configuration.chromeShortcuts.size >
            DikcizChromeConfiguration.MAXIMUM_CHROME_SHORTCUTS
        ) {
            throw HomeConfigException(
                "$context.$CHROME_SHORTCUTS_KEY must contain at most " +
                    "${DikcizChromeConfiguration.MAXIMUM_CHROME_SHORTCUTS} shortcuts",
            )
        }
        configuration.chromeShortcuts.forEachIndexed { index, shortcut ->
            validateShortcut(shortcut, "$context.$CHROME_SHORTCUTS_KEY[$index]")
        }
    }

    fun DikcizChromeConfiguration.toJson(): JSONObject = JSONObject()
        .put(DOCK_MODE_KEY, dockMode.persistedValue)
        .put(DOCK_COUNT_KEY, dockCount)
        // Only a non-default height is persisted: older builds'
        // strict chrome codec rejects unknown keys, so writing
        // the default would break downgrade for everyone.
        .apply {
            if (dockHeightDp !=
                DikcizChromeConfiguration.DEFAULT_DOCK_HEIGHT_DP
            ) {
                put(DOCK_HEIGHT_DP_KEY, dockHeightDp)
            }
            // Same downgrade rule as the height: only the
            // non-default value is persisted.
            if (dockShowLabels) {
                put(DOCK_SHOW_LABELS_KEY, true)
            }
            if (!dockShowReasons) {
                put(DOCK_SHOW_REASONS_KEY, false)
            }
            if (notificationDots) {
                put(NOTIFICATION_DOTS_KEY, true)
            }
            // Default-on fields persist only when off, same
            // downgrade rule: older strict codecs reject the
            // unknown keys, so only owners who opted out break
            // downgrade, and only until they opt back in.
            if (!rememberLastPage) {
                put(REMEMBER_LAST_PAGE_KEY, false)
            }
            if (!groupAutoSort) {
                put(GROUP_AUTO_SORT_KEY, false)
            }
        }
        .put(PAGE_INDICATOR_MODE_KEY, pageIndicatorMode.persistedValue)
        .put(BRIDGE_TOGGLES_SEEDED_KEY, bridgeTogglesSeeded)
        .put(CHROME_SHORTCUTS_KEY, JSONArray().apply {
            chromeShortcuts.forEach { shortcut -> put(shortcut.toJson()) }
        })

    /** Flat result document shared by the chromeGet and chromeSet commands. */
    fun DikcizChromeConfiguration.toResultJson(usageAccessAvailable: Boolean): JSONObject =
        toJson()
            .put(DOCK_HEIGHT_DP_KEY, dockHeightDp)
            .put(DOCK_SHOW_LABELS_KEY, dockShowLabels)
            .put(DOCK_SHOW_REASONS_KEY, dockShowReasons)
            .put(NOTIFICATION_DOTS_KEY, notificationDots)
            .put(REMEMBER_LAST_PAGE_KEY, rememberLastPage)
            .put(GROUP_AUTO_SORT_KEY, groupAutoSort)
            .put("usageAccessAvailable", usageAccessAvailable)

    private fun DikcizChromeShortcut.toJson(): JSONObject = JSONObject()
        .put(KIND_KEY, kind.persistedValue)
        .apply {
            component?.let { put(COMPONENT_KEY, it) }
            action?.let { put(ACTION_KEY, it.persistedValue) }
            toggle?.let { put(TOGGLE_KEY, it.persistedValue) }
            pageId?.let { put(PAGE_ID_KEY, it) }
            label?.let { put(LABEL_KEY, it) }
        }

    private fun parseShortcut(value: Any?, context: String): DikcizChromeShortcut {
        val document = value as? JSONObject
            ?: throw HomeConfigException("$context must be an object")
        document.requireOnlyChromeKeys(SHORTCUT_KEYS, context)
        val kindValue = document.requireBoundedString(KIND_KEY, context)
        val kind = DikcizChromeShortcutKind.fromPersistedValue(kindValue)
            ?: throw HomeConfigException("$context.$KIND_KEY has an unknown kind")
        val allowedField = when (kind) {
            DikcizChromeShortcutKind.App -> COMPONENT_KEY
            DikcizChromeShortcutKind.Action -> ACTION_KEY
            DikcizChromeShortcutKind.Toggle -> TOGGLE_KEY
            DikcizChromeShortcutKind.Page -> PAGE_ID_KEY
        }
        listOf(COMPONENT_KEY, ACTION_KEY, TOGGLE_KEY, PAGE_ID_KEY)
            .filter { it != allowedField && document.has(it) }
            .forEach {
                throw HomeConfigException("$context.$it is not valid for ${kind.persistedValue} shortcuts")
            }
        val shortcut = when (kind) {
            DikcizChromeShortcutKind.App -> {
                DikcizChromeShortcut.app(
                    component = document.requireBoundedString(
                        COMPONENT_KEY,
                        context,
                        MAXIMUM_COMPONENT_CHARACTERS,
                    ),
                    label = document.optionalLabel(context),
                )
            }
            DikcizChromeShortcutKind.Action -> {
                val actionValue = document.requireBoundedString(ACTION_KEY, context)
                val action = DikcizChromeAction.fromPersistedValue(actionValue)
                    ?: throw HomeConfigException("$context.$ACTION_KEY has an unknown action")
                DikcizChromeShortcut.action(action, document.optionalLabel(context))
            }
            DikcizChromeShortcutKind.Toggle -> {
                val toggleValue = document.requireBoundedString(TOGGLE_KEY, context)
                val toggle = DikcizDockToggle.fromPersistedValue(toggleValue)
                    ?: throw HomeConfigException("$context.$TOGGLE_KEY has an unknown toggle")
                DikcizChromeShortcut.toggle(toggle, document.optionalLabel(context))
            }
            DikcizChromeShortcutKind.Page -> DikcizChromeShortcut.page(
                pageId = document.requireBoundedString(
                    PAGE_ID_KEY, context, MAXIMUM_COMPONENT_CHARACTERS,
                ),
                label = document.optionalLabel(context),
            )
        }
        validateShortcut(shortcut, context)
        return shortcut
    }

    private fun validateShortcut(shortcut: DikcizChromeShortcut, context: String) {
        when (shortcut.kind) {
            DikcizChromeShortcutKind.App -> {
                val component = shortcut.component
                    ?: throw HomeConfigException("$context.$COMPONENT_KEY is required")
                if (shortcut.action != null || shortcut.toggle != null ||
                    shortcut.pageId != null
                ) {
                    throw HomeConfigException(
                        "$context has fields that are not valid for app shortcuts",
                    )
                }
                if (component.length > MAXIMUM_COMPONENT_CHARACTERS ||
                    !isValidComponentString(component)
                ) {
                    throw HomeConfigException("$context.$COMPONENT_KEY must be an Android component")
                }
            }
            DikcizChromeShortcutKind.Action -> {
                if (shortcut.action == null) {
                    throw HomeConfigException("$context.$ACTION_KEY is required")
                }
                if (shortcut.component != null || shortcut.toggle != null ||
                    shortcut.pageId != null
                ) {
                    throw HomeConfigException(
                        "$context has fields that are not valid for action shortcuts",
                    )
                }
            }
            DikcizChromeShortcutKind.Toggle -> {
                if (shortcut.toggle == null) {
                    throw HomeConfigException("$context.$TOGGLE_KEY is required")
                }
                if (shortcut.component != null || shortcut.action != null ||
                    shortcut.pageId != null
                ) {
                    throw HomeConfigException(
                        "$context has fields that are not valid for toggle shortcuts",
                    )
                }
            }
            DikcizChromeShortcutKind.Page -> {
                val pageId = shortcut.pageId
                    ?: throw HomeConfigException("$context.$PAGE_ID_KEY is required")
                if (pageId.isBlank() ||
                    pageId.length > MAXIMUM_COMPONENT_CHARACTERS ||
                    pageId.any { it.isISOControl() }
                ) {
                    throw HomeConfigException("$context.$PAGE_ID_KEY must be a bounded page ID")
                }
                if (shortcut.component != null || shortcut.action != null ||
                    shortcut.toggle != null
                ) {
                    throw HomeConfigException(
                        "$context has fields that are not valid for page shortcuts",
                    )
                }
            }
        }
        shortcut.label?.let { label ->
            if (label.isBlank() || label.length > MAXIMUM_LABEL_CHARACTERS ||
                label.any { it.isISOControl() }
            ) {
                throw HomeConfigException(
                    "$context.$LABEL_KEY must contain 1 to $MAXIMUM_LABEL_CHARACTERS " +
                        "printable characters",
                )
            }
        }
    }

    /**
     * Flattened component shape (`package/class` or `package/.Class`)
     * without depending on Android classes, so the codec stays unit
     * testable on the JVM. Anything accepted here also unflattens.
     */
    private fun isValidComponentString(component: String): Boolean {
        val separator = component.indexOf('/')
        if (separator <= 0 || separator == component.lastIndex) {
            return false
        }
        val packageName = component.substring(0, separator)
        val className = component.substring(separator + 1)
        if (className.contains('/')) {
            return false
        }
        val packageValid = packageName.all { it.isLetterOrDigit() || it == '_' || it == '.' } &&
            !packageName.startsWith('.') && !packageName.endsWith('.') &&
            !packageName.contains("..")
        val classValid = className.all {
            it.isLetterOrDigit() || it == '_' || it == '.' || it == '$'
        } && className.any { it.isLetter() || it == '_' }
        return packageValid && classValid
    }

    private fun <T> JSONObject.optionalEnum(
        key: String,
        context: String,
        defaultValue: T,
        parse: (String) -> T?,
    ): T {
        if (!has(key)) {
            return defaultValue
        }
        val value = requireBoundedString(key, context)
        return parse(value)
            ?: throw HomeConfigException("$context.$key has an unknown value")
    }

    private fun JSONObject.optionalInt(
        key: String,
        context: String,
        defaultValue: Int,
    ): Int {
        if (!has(key)) {
            return defaultValue
        }
        val value = opt(key)
        if (value !is Number || value.toDouble() != value.toInt().toDouble()) {
            throw HomeConfigException("$context.$key must be an integer")
        }
        return value.toInt()
    }

    private fun JSONObject.optionalBoolean(
        key: String,
        context: String,
        defaultValue: Boolean,
    ): Boolean {
        if (!has(key)) {
            return defaultValue
        }
        val value = opt(key)
        if (value !is Boolean) {
            throw HomeConfigException("$context.$key must be a boolean")
        }
        return value
    }

    private fun JSONObject.optionalLabel(context: String): String? {
        if (!has(LABEL_KEY)) {
            return null
        }
        return requireBoundedString(LABEL_KEY, context, MAXIMUM_LABEL_CHARACTERS)
    }

    private fun JSONObject.requireBoundedString(
        key: String,
        context: String,
        maximumLength: Int = MAXIMUM_ENUM_CHARACTERS,
    ): String {
        val value = opt(key)
        if (value !is String || value.isBlank() || value.length > maximumLength ||
            value.any { it.isISOControl() }
        ) {
            throw HomeConfigException("$context.$key must be a bounded string")
        }
        return value
    }

    private fun JSONObject.requireOnlyChromeKeys(allowed: Set<String>, context: String) {
        val iterator = keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            if (key !in allowed) {
                throw HomeConfigException("$context has an unknown key: $key")
            }
        }
    }
}

/**
 * The packages actually shown in the predictive dock row,
 * published by each dock refresh (0.73.0). The frecency
 * data projection excludes these so a Frequent apps widget
 * does not duplicate the dock row above it; the widget
 * itself never learns usage data, only that its ranked
 * list already omits the dock. Empty in every other dock
 * mode and until the first predictive refresh lands.
 */
internal object DikcizDockRowState {
    private const val FILE_NAME = "frecency-dock-row.json"
    private const val MAXIMUM_KEYS = 16

    @Volatile
    var predictivePackages: Set<String> = emptySet()
        private set

    /**
     * Last adopted dynamic row (mode + component keys), kept
     * process-wide and persisted privately so a recreated
     * activity — Back finishing Home, a fresh launch, process
     * death — seeds the row synchronously instead of showing
     * an empty band until the usage scan lands (0.91.0).
     */
    @Volatile
    var displayedMode: DikcizDockMode? = null
        private set

    @Volatile
    var displayedKeys: List<String> = emptyList()
        private set

    // Every mutation and the persist/restore file access
    // run under the learned-epoch lock (P3a re-review B1):
    // publish/persist/restore carry the epoch captured at
    // scan/queue/load start and drop when a reset has
    // bumped it, so a pre-reset refresh or queued persist
    // cannot republish or rewrite the cleared row, and
    // clear/publish cannot tear mode against keys while
    // persist encodes them.
    fun publish(
        mode: DikcizDockMode,
        packages: Collection<String>,
        capturedEpoch: Long,
    ): Boolean = DikcizLearnedEpoch.withLock {
        if (!DikcizLearnedEpoch.isCurrent(capturedEpoch)) {
            return@withLock false
        }
        predictivePackages = if (mode == DikcizDockMode.Predictive) {
            packages.filter { it.isNotBlank() }.toSet()
        } else {
            emptySet()
        }
        true
    }

    fun publishDisplayed(
        mode: DikcizDockMode,
        keys: List<String>,
        capturedEpoch: Long,
    ): Boolean = DikcizLearnedEpoch.withLock {
        if (!DikcizLearnedEpoch.isCurrent(capturedEpoch)) {
            return@withLock false
        }
        if (mode == DikcizDockMode.Static || keys.isEmpty()) {
            clearDisplayedLocked()
            return@withLock true
        }
        displayedMode = mode
        displayedKeys = keys.filter { it.isNotBlank() }
            .distinct().take(MAXIMUM_KEYS)
        true
    }

    private fun clearDisplayedLocked() {
        displayedMode = null
        displayedKeys = emptyList()
    }

    fun clearDisplayed() {
        DikcizLearnedEpoch.withLock { clearDisplayedLocked() }
    }

    /**
     * Clear without a reset (static mode / Safe Mode).
     * Returns the epoch captured with the clear, for a
     * queued persist of the cleared row.
     */
    fun clear(): Long = DikcizLearnedEpoch.withLock {
        predictivePackages = emptySet()
        clearDisplayedLocked()
        DikcizLearnedEpoch.current()
    }

    /**
     * Reset learned history: clear under the epoch lock.
     * The caller ([LearnedReset.clearAll]) holds the lock
     * and already bumped the epoch; stale publishes and
     * queued persists drop on their epoch check.
     */
    fun clearForReset() {
        clear()
    }

    /**
     * Drop a removed package from the seeded row/predictive
     * set. Returns the epoch captured with the prune, for
     * a queued persist of the pruned row.
     */
    fun invalidatePackage(packageName: String): Long =
        DikcizLearnedEpoch.withLock {
            predictivePackages = predictivePackages - packageName
            displayedKeys = displayedKeys.withoutPackage(
                packageName,
            ) { dikcizComponentKeyPackage(it) }
            if (displayedKeys.isEmpty()) {
                displayedMode = null
            }
            DikcizLearnedEpoch.current()
        }

    fun encodeDisplayed(): String =
        DikcizLearnedEpoch.withLock { encodeDisplayedLocked() }

    private fun encodeDisplayedLocked(): String = JSONObject()
        .put("mode", displayedMode?.persistedValue ?: JSONObject.NULL)
        .put("keys", JSONArray(displayedKeys))
        .toString()

    fun decodeDisplayed(text: String): Pair<DikcizDockMode, List<String>>? =
        runCatching {
            val document = JSONObject(text)
            val mode = DikcizDockMode.fromPersistedValue(
                document.optString("mode"),
            ) ?: return@runCatching null
            if (mode == DikcizDockMode.Static) return@runCatching null
            val array = document.optJSONArray("keys")
                ?: return@runCatching null
            val keys = List(array.length()) { array.optString(it) }
                .filter { it.contains('/') && it.isNotBlank() }
                .distinct().take(MAXIMUM_KEYS)
            if (keys.isEmpty()) null else mode to keys
        }.getOrNull()

    /** Load the persisted row into process state if not held. */
    fun restore(context: Context) {
        restoreFrom(
            context.filesDir, DikcizLearnedEpoch.current(),
        )
    }

    internal fun restoreFrom(
        filesDir: File,
        capturedEpoch: Long,
    ): Boolean {
        if (displayedKeys.isNotEmpty()) return false
        return DikcizLearnedEpoch.withLock {
            if (displayedKeys.isNotEmpty() ||
                !DikcizLearnedEpoch.isCurrent(capturedEpoch)
            ) {
                return@withLock false
            }
            val decoded = runCatching {
                val file = File(filesDir, FILE_NAME)
                if (!file.isFile) null else decodeDisplayed(file.readText())
            }.getOrNull() ?: return@withLock false
            displayedMode = decoded.first
            displayedKeys = decoded.second
            if (decoded.first == DikcizDockMode.Predictive) {
                predictivePackages = decoded.second
                    .map { it.substringBefore('/') }.toSet()
            }
            true
        }
    }

    fun persist(context: Context, capturedEpoch: Long) {
        persistTo(context.filesDir, capturedEpoch)
    }

    internal fun persistTo(
        filesDir: File,
        capturedEpoch: Long,
    ): Boolean = DikcizLearnedEpoch.withLock {
        if (!DikcizLearnedEpoch.isCurrent(capturedEpoch)) {
            return@withLock false
        }
        runCatching {
            val file = File(filesDir, FILE_NAME)
            if (displayedKeys.isEmpty()) {
                file.delete()
                return@runCatching
            }
            val temporary = File(filesDir, "$FILE_NAME.tmp")
            temporary.writeText(encodeDisplayedLocked())
            if (!temporary.renameTo(file)) {
                file.writeText(encodeDisplayedLocked())
                temporary.delete()
            }
        }
        true
    }
}

/** One package's usage summary over the dock window, before ranking. */
internal data class DikcizDockUsageSample(
    val packageName: String,
    val lastResumedMilliseconds: Long,
    val resumeCount: Int,
    val foregroundMilliseconds: Long,
)

/**
 * Pure dock ranking so the ordering rules are unit-testable without Android
 * usage access. The native dock is first-party UI: usage samples never reach
 * HTML widgets or custom apps, which T1a denies `DATA_READ.usage`.
 */
internal object DikcizDockRanking {
    private const val RECENCY_HALF_LIFE_HOURS = 72.0
    private const val MILLISECONDS_PER_HOUR = 3_600_000.0
    private const val MILLISECONDS_PER_MINUTE = 60_000.0
    private const val FOREGROUND_WEIGHT = 0.5

    // Second-recency-slot bar (0.73.0): the runner-up recent
    // app earns a reserved slot only on an extremely strong
    // alternation signal — resumed within this window, hot
    // on the heels of the most-recent app, with real use
    // behind it. Anything weaker and the slot stays
    // predictive/frecency; the dock is not a recents list.
    private const val SECOND_RECENT_MAX_AGE_MILLISECONDS =
        30L * 60 * 1000
    private const val SECOND_RECENT_MAX_GAP_MILLISECONDS =
        10L * 60 * 1000
    private const val SECOND_RECENT_MIN_RESUMES = 3
    private const val SECOND_RECENT_MIN_FOREGROUND_MILLISECONDS =
        5L * 60 * 1000

    fun rank(
        samples: List<DikcizDockUsageSample>,
        mode: DikcizDockMode,
        count: Int,
        nowMilliseconds: Long,
        excludedPackages: Set<String>,
    ): List<DikcizDockUsageSample> {
        if (mode == DikcizDockMode.Static || count <= 0) {
            return emptyList()
        }
        val eligible = samples.filter { sample ->
            sample.packageName !in excludedPackages &&
                sample.lastResumedMilliseconds > 0 &&
                sample.lastResumedMilliseconds <= nowMilliseconds
        }
        val ordered = when (mode) {
            DikcizDockMode.Recents -> eligible.sortedWith(
                compareByDescending<DikcizDockUsageSample> { it.lastResumedMilliseconds }
                    .thenBy { it.packageName },
            )
            // Predictive fill is the frecency ranking; the
            // suggestion-first merge lives in predictiveOrder,
            // which needs the suggestion engine's output that a
            // usage-sample ranking cannot produce on its own.
            DikcizDockMode.Frecency, DikcizDockMode.Predictive ->
                eligible.sortedWith(
                    compareByDescending<DikcizDockUsageSample> {
                        frecencyScore(it, nowMilliseconds)
                    }.thenByDescending { it.lastResumedMilliseconds }
                        .thenBy { it.packageName },
                )
            DikcizDockMode.Static -> emptyList()
        }
        return ordered.take(count)
    }

    /**
     * Predictive dock order (0.72.0, recency slots 0.73.0):
     * exactly one slot is reserved for the most-recent app
     * (the previous app, for home -> back), first in the
     * row. A second recency slot is reserved only when the
     * runner-up's alternation signal is extremely strong
     * (see the SECOND_RECENT_* bar); otherwise every
     * remaining slot is prediction: suggestion packages in
     * suggestion-engine order, then the frecency ranking
     * fills. This is not a recents list — recency beyond
     * the reserved slot(s) earns nothing here. Duplicates
     * keep their first position; [excludedPackages]
     * (hidden/excluded/dont-learn/self) never appears from
     * any source, so a dont-learn app cannot sneak back in
     * through the fill or the recency slot. [count] is a
     * candidate count: callers pass dockCount plus overscan
     * and truncate after dropping unlaunchable entries,
     * exactly like the recents path; the reserved slot is
     * first, so truncation can never drop it.
     */
    fun predictiveOrder(
        suggestionPackages: List<String>,
        frecencyPackages: List<String>,
        count: Int,
        excludedPackages: Set<String>,
        recentSamples: List<DikcizDockUsageSample> = emptyList(),
        nowMilliseconds: Long = 0,
    ): List<String> {
        if (count <= 0) {
            return emptyList()
        }
        val reserved = reservedRecentPackages(
            recentSamples, nowMilliseconds, excludedPackages,
        )
        val seen = mutableSetOf<String>()
        val ordered = mutableListOf<String>()
        for (packageName in reserved + suggestionPackages +
            frecencyPackages) {
            if (packageName.isBlank() ||
                packageName in excludedPackages ||
                !seen.add(packageName)
            ) {
                continue
            }
            ordered += packageName
            if (ordered.size >= count) {
                break
            }
        }
        return ordered
    }

    /**
     * The reserved recency slot(s): the most-recent eligible
     * app always, the runner-up only past the extremely
     * strong alternation bar. Eligible means not excluded
     * and resumed at a real past instant.
     */
    fun reservedRecentPackages(
        recentSamples: List<DikcizDockUsageSample>,
        nowMilliseconds: Long,
        excludedPackages: Set<String>,
    ): List<String> {
        if (nowMilliseconds <= 0) {
            return emptyList()
        }
        val recents = recentSamples.filter { sample ->
            sample.packageName.isNotBlank() &&
                sample.packageName !in excludedPackages &&
                sample.lastResumedMilliseconds > 0 &&
                sample.lastResumedMilliseconds <= nowMilliseconds
        }.sortedWith(
            compareByDescending<DikcizDockUsageSample> {
                it.lastResumedMilliseconds
            }.thenBy { it.packageName },
        ).distinctBy { it.packageName }
        val mostRecent = recents.firstOrNull() ?: return emptyList()
        val runnerUp = recents.getOrNull(1)
            ?: return listOf(mostRecent.packageName)
        val extremelyStrong =
            nowMilliseconds - runnerUp.lastResumedMilliseconds <=
                SECOND_RECENT_MAX_AGE_MILLISECONDS &&
                mostRecent.lastResumedMilliseconds -
                    runnerUp.lastResumedMilliseconds <=
                    SECOND_RECENT_MAX_GAP_MILLISECONDS &&
                (runnerUp.resumeCount >= SECOND_RECENT_MIN_RESUMES ||
                    runnerUp.foregroundMilliseconds >=
                        SECOND_RECENT_MIN_FOREGROUND_MILLISECONDS)
        return if (extremelyStrong) {
            listOf(mostRecent.packageName, runnerUp.packageName)
        } else {
            listOf(mostRecent.packageName)
        }
    }

    /**
     * Simple frecency: log-scaled frequency (resumes plus foreground
     * minutes) decayed with a 72-hour half-life from the last resume. A
     * daily app therefore outranks a one-off opened an hour ago, and an app
     * untouched for a week needs roughly four times the frequency to tie.
     * Weight tuning is a later tranche; this only needs to be sane.
     */
    fun frecencyScore(sample: DikcizDockUsageSample, nowMilliseconds: Long): Double {
        val frequency = ln(1.0 + sample.resumeCount.coerceAtLeast(0)) +
            FOREGROUND_WEIGHT *
            ln(1.0 + sample.foregroundMilliseconds.coerceAtLeast(0) / MILLISECONDS_PER_MINUTE)
        val ageHours = (nowMilliseconds - sample.lastResumedMilliseconds)
            .coerceAtLeast(0) / MILLISECONDS_PER_HOUR
        return frequency * exp(-ageHours / RECENCY_HALF_LIFE_HOURS * ln(2.0))
    }
}

/**
 * B1 chrome colours: dock reason from the effective
 * style (theme merged with style defaults). Extracted
 * from the activity for its line ceiling; moved here
 * when the top search bar was retired (D29-6).
 */
internal fun DikcizHomeActivity.refreshChromeColours(
    configuration: HomeConfiguration,
) {
    val chromeStyle = (activeTheme?.widgetStyle
        ?: DikcizStyle())
        .mergedWith(configuration.styleDefaults.widget)
    dockView.textColorArgb = DikcizRenderedText.dockArgb(
        chromeStyle.text?.color,
        configuration.launcherBackground
            ?.takeIf { it.wallpaper == null }?.color,
    )
}
