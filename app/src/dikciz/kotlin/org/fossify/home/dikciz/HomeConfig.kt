package org.fossify.home.dikciz

import org.json.JSONObject

internal data class HomeConfiguration(
    val version: Int,
    val limits: DikcizLimits,
    val logging: DikcizLoggingConfiguration,
    val rootNamespaces: JSONObject,
    val launcherNamespaces: JSONObject,
    val launcherBackground: DikcizLauncherBackground? = null,
    val homePageID: String,
    val selectedPageID: String,
    val selectedThemeID: String? = null,
    val nativeGrid: DikcizNativeGrid = DikcizNativeGrid.BUNDLED_DEFAULT,
    val styleDefaults: DikcizStyleDefaults = DikcizStyleDefaults(),
    val pages: List<HomePage>,
    val chrome: DikcizChromeConfiguration = DikcizChromeConfiguration(),
    val frecency: DikcizFrecencyConfiguration = DikcizFrecencyConfiguration(),
    // Gestures, search providers and layout profiles are additive
    // launcher namespaces; absent means default behaviour. A legacy
    // contextModes namespace is preserved inertly in
    // launcherNamespaces and never parsed or applied.
    val gestures: DikcizGesturesConfiguration = DikcizGesturesConfiguration(),
    val searchProviders: DikcizSearchProvidersConfiguration =
        DikcizSearchProvidersConfiguration(),
    val profiles: DikcizProfilesConfiguration = DikcizProfilesConfiguration(),
    // App categories (0.78.0): absent namespace means implicit
    // categories derived from enabled app-group widgets; the
    // first category write materialises them. See
    // DikcizCategories.
    val categories: DikcizCategoriesConfiguration =
        DikcizCategoriesConfiguration(),
    // PL-1.1/1.3 appearance (launcher.appearance): absent
    // namespace is the default; keys serialize only when
    // changed so untouched configs stay byte-identical.
    val appearance: DikcizAppearanceConfiguration =
        DikcizAppearanceConfiguration(),
    // PL-2.5 own names (launcher.appNames): absent is the
    // default; keys serialize only when a name exists.
    val appNames: Map<String, String> = emptyMap(),
    // PL-4.2 drawer options (launcher.drawer): absent is the
    // default; keys serialize only when non-default (P-3).
    val drawer: org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration =
        org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration(),
    // NS-3 category organisation (launcher.categoryOrganization):
    // absent is the default and keeps the drawer A–Z.
    val categoryOrganization: DikcizCategoryOrganization =
        DikcizCategoryOrganization(),
    // P1.5 quarantine tiers (spec v2.1 Decision 1). Empty/null on a
    // clean load; the clean expanded document never contains these.
    val quarantinedPages: List<QuarantinedPage> = emptyList(),
    val quarantinedNamespaces: List<QuarantinedNamespace> = emptyList(),
    val quarantinedSelectionState: QuarantinedSelectionState? = null,
) {
    fun requiresBackgroundAutomationService(): Boolean {
        // Only placed HTML widget event subscriptions need the
        // foreground event service; custom events are delivered
        // in-process and need no registered Android sources.
        return pages.any { page ->
            page.widgets.filterIsInstance<HtmlHomeWidget>().any { widget ->
                widget.enabled && widget.eventSubscriptions.any { subscription ->
                    subscription.event != DikcizAutomationEventType.Custom
                }
            }
        }
    }
}

internal data class DikcizLoggingConfiguration(
    val level: DikcizLogLevel,
    val retentionDays: Int,
    val maxTotalBytes: Int,
) {
    companion object {
        const val DEFAULT_MAXIMUM_TOTAL_BYTES = 16 * 1024 * 1024
        const val DEFAULT_RETENTION_DAYS = 7
    }
}

internal enum class DikcizLogLevel(
    val persistedValue: String,
    val priority: Int,
) {
    Debug("debug", 0),
    Info("info", 1),
    Warn("warn", 2),
    Error("error", 3),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizLogLevel? {
            return entries.firstOrNull { it.persistedValue == value }
        }
    }
}

/**
 * Whether the saved public home still is the starter that the installed build packages.
 * `isPristine` stays true only while nothing has saved over the seeded tree.
 */
internal data class DikcizBundledStarterState(
    val packagedDigest: String,
    val seededDigest: String?,
    val isPristine: Boolean,
) {
    val matchesPackagedStarter: Boolean
        get() = seededDigest == packagedDigest
}

internal data class DikcizLimits(
    val maxConfigBytes: Int,
    val maxComponentCharacters: Int,
    val maxHtmlWidgetDocumentBytes: Int,
    val maxHtmlWidgetsPerPage: Int,
    val maxIdentifierCharacters: Int,
    val maxPages: Int,
    val maxTextCharacters: Int,
    val maxTitleCharacters: Int,
    val maxWidgetsPerPage: Int,
)

internal object HtmlWidgetResourceLimits {
    const val HARD_MAXIMUM_DOCUMENT_BYTES = 262_144

    // Per-file source cap for widget-library packages and the
    // floor for inline widget source text. Aligned with the
    // hard document cap: a sanity bound against corrupt or
    // runaway files, not a tight resource limit. The bundled
    // frecency-apps script.js crossed the old 65,536 cap in
    // 0.106.0 (80,469 bytes) and bricked config load; bundled
    // sources are regression-tested against this value.
    const val MAXIMUM_SOURCE_BYTES = 262_144
    const val HARD_MAXIMUM_RENDERERS_PER_PAGE = 32
    const val MINIMUM_DOCUMENT_BYTES = 1_024
    const val MINIMUM_RENDERERS_PER_PAGE = 0
}

internal data class HomePage(
    val id: String,
    val title: String,
    val position: PagePosition,
    val widgets: List<HomeWidget>,
    val locked: Boolean = false,
    val quarantinedUnplacedWidgets: List<QuarantinedUnplacedWidget> = emptyList(),
)




internal data class PagePosition(
    val column: Int,
    val row: Int,
)

internal sealed interface HomeWidget {
    val id: String
    val title: String
    val enabled: Boolean

    /** The logical cells this item owns on its page. Rendered pixels derive from it. */
    val cell: DikcizGridRectangle
    val style: DikcizStyle?
    val locked: Boolean
}

/**
 * The comfortable default extent each item type asks for. The placement engine decides
 * where the item actually lands and may narrow the span on a crowded page.
 */
internal object DikcizWidgetSpans {
    val APP = DikcizGridSpan(columnSpan = 1, rowSpan = 1)
    val APP_GROUP = DikcizGridSpan(columnSpan = 2, rowSpan = 1)

    /**
     * App icons sit four across (0.71.0): on the default
     * 8-column grid an icon spans 2 columns, on a 4-column
     * grid 1, on 12 columns 3. Grids not divisible by four
     * keep single-cell icons. Placing span-1 icons on an
     * 8-column grid chucked them into eighth-width slots
     * that never matched the 4-across layout.
     */
    fun app(grid: DikcizNativeGrid): DikcizGridSpan =
        DikcizGridSpan(
            columnSpan = if (grid.columns % 4 == 0) {
                grid.columns / 4
            } else {
                1
            },
            rowSpan = 1,
        )

    /** A group tile is the same size as an app icon. */
    fun appGroup(grid: DikcizNativeGrid): DikcizGridSpan = app(grid)
    val HTML = DikcizGridSpan(columnSpan = 2, rowSpan = 2)
    val PROVIDER = DikcizGridSpan(columnSpan = 2, rowSpan = 2)
    val SUGGESTIONS = DikcizGridSpan(columnSpan = 8, rowSpan = 1)

    /** Full-page by default on the bundled 8x6 grid. */
    val CATEGORIES = DikcizGridSpan(columnSpan = 8, rowSpan = 6)
}

internal data class HtmlHomeWidget(
    override val id: String,
    override val title: String,
    val html: String,
    val css: String = "",
    val javascript: String = "",
    val state: JSONObject = JSONObject(),
    val heightMode: HtmlWidgetHeightMode = HtmlWidgetHeightMode.Fixed,
    // Native small title label above the widget. Off by
    // default: widgets carry no title chrome unless asked.
    val showTitle: Boolean = false,
    val eventSubscriptions: List<DikcizAutomationSubscription> = emptyList(),
    override val enabled: Boolean,
    override val cell: DikcizGridRectangle,
    override val style: DikcizStyle? = null,
    override val locked: Boolean = false,
    val itemStates: JSONObject = DikcizHtmlWidgetStateStore.initialStates(html),
) : HomeWidget {
    val serializedState: String = state.toString()
    val serializedItemStates: String = itemStates.toString()
}

internal enum class HtmlWidgetHeightMode(
    val persistedValue: String,
) {
    Fixed("fixed"),
    Content("content"),
    ;

    companion object {
        fun fromPersistedValue(value: String): HtmlWidgetHeightMode? {
            return entries.firstOrNull { it.persistedValue == value }
        }
    }
}

internal data class AppHomeWidget(
    override val id: String,
    override val title: String,
    val component: String,
    /**
     * Pinned-shortcut home tile (0.57.0): when set, this tile
     * launches the app shortcut [shortcutId] of [component]'s
     * package via LauncherApps instead of the app itself.
     * Omitted from JSON when null, so plain app tiles stay
     * byte-compatible with older builds; a shortcut tile is
     * the explicit downgrade break (older builds reject the
     * unknown key). The shortcut is also Android-pinned
     * (LauncherApps.pinShortcuts) at placement time so Android
     * keeps it available; if it later disappears, tap falls
     * back to launching the app and says so.
     */
    val shortcutId: String? = null,
    val displayStyle: AppWidgetDisplayStyle = AppWidgetDisplayStyle.IconWithLabel,
    /** Unified options (0.75.0): icon cap in dp, null = auto. */
    val iconSizeDp: Int? = null,
    /** Unified options (0.75.0): false renders icon only. */
    val showLabels: Boolean = true,
    override val enabled: Boolean,
    override val cell: DikcizGridRectangle,
    override val style: DikcizStyle? = null,
    override val locked: Boolean = false,
) : HomeWidget

internal data class AppGroupHomeWidget(
    override val id: String,
    override val title: String,
    val components: List<String>,
    /**
     * Per-group member auto-sort override (0.71.0): null
     * follows the global chrome groupAutoSort default, true
     * forces frecency+prediction order, false keeps the
     * configured member order. Omitted from JSON when null.
     */
    val autoSort: Boolean? = null,
    /** Unified options (0.75.0): opened-group columns, null = auto. */
    val columns: Int? = null,
    /** Unified options (0.75.0): member icon size in dp, null = auto. */
    val iconSizeDp: Int? = null,
    /** Unified options (0.75.0): false hides member/preview labels. */
    val showLabels: Boolean = true,
    override val enabled: Boolean,
    override val cell: DikcizGridRectangle,
    override val style: DikcizStyle? = null,
    override val locked: Boolean = false,
) : HomeWidget

internal object AppGroupLimits {
    const val MINIMUM_COMPONENTS = 1
    const val MAXIMUM_COMPONENTS = 32
    const val PREVIEW_COMPONENTS = 4
}

internal enum class AppWidgetDisplayStyle(
    val persistedValue: String,
) {
    IconWithLabel("iconLabel"),
    TextButton("button"),
    IconAndLabelButton("buttonIconLabel"),
    ;

    companion object {
        fun fromPersistedValue(value: String): AppWidgetDisplayStyle? {
            return entries.firstOrNull { it.persistedValue == value }
        }
    }
}

internal data class ProviderHomeWidget(
    override val id: String,
    override val title: String,
    val provider: String,
    val appWidgetID: Int,
    override val enabled: Boolean,
    override val cell: DikcizGridRectangle,
    override val style: DikcizStyle? = null,
    override val locked: Boolean = false,
) : HomeWidget

/**
 * Suggestions widget ranking (SURF-CFG): absent in the
 * saved config is today's transition/frecency ranking;
 * the only written value is [Dynamic], the dynamic
 * Frequent ranking for that one widget. Older strict
 * codecs refuse a config carrying it.
 */
internal enum class DikcizSuggestionsRanking(
    val persistedValue: String,
) {
    Dynamic("dynamic"),
    ;

    companion object {
        fun fromPersistedValue(
            value: String,
        ): DikcizSuggestionsRanking? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

/**
 * Suggestions widget layout (P4-T1b): absent in the saved
 * config is the shipped layout; the only written value is
 * [Grid], the Shape A 4 x 3 grid. Older strict codecs
 * refuse a config carrying it.
 */
internal enum class DikcizSuggestionsLayoutMode(
    val persistedValue: String,
) {
    Grid("grid"),
    ;

    companion object {
        fun fromPersistedValue(
            value: String,
        ): DikcizSuggestionsLayoutMode? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

/**
 * Next-app suggestions as a placeable, resizable widget
 * (0.68.0): replaces the fixed chrome strip above the dock.
 * Span-aware: capacity derives from the cell span, entries
 * refresh with the dock scan, empty state renders in place.
 */
internal data class SuggestionsHomeWidget(
    override val id: String,
    override val title: String,
    override val enabled: Boolean,
    override val cell: DikcizGridRectangle,
    override val style: DikcizStyle? = null,
    override val locked: Boolean = false,
    /** Why-labels ("After Chrome") under each cell (0.69.0). */
    val showWhyLabels: Boolean = true,
    /**
     * Owner cap on shown suggestions, 1..8; null means Auto
     * (the span-derived capacity). Effective count is the
     * smaller of the two, so shrinking never overflows.
     */
    val maxCount: Int? = null,
    /** Unified options (0.75.0): grid columns, null = span-derived. */
    val columns: Int? = null,
    /** Unified options (0.75.0): cell icon size in dp, null = auto. */
    val iconSizeDp: Int? = null,
    /** Unified options (0.75.0): app labels; why-labels are separate. */
    val showLabels: Boolean = true,
    /**
     * Dynamic Frequent ranking for this widget
     * (SURF-CFG); null is today's ranking and is never
     * written to the saved config.
     */
    val ranking: DikcizSuggestionsRanking? = null,
    /**
     * Shape A grid layout (P4-T1b); null is the shipped
     * strip-shaped widget and is never written. Grid
     * allows 4 x 3 = 12 cells (T1a evidence), 48dp icons
     * and one-line 12sp labels.
     */
    val layoutMode: DikcizSuggestionsLayoutMode? = null,
) : HomeWidget

/**
 * Every app category on one surface (0.78.0): a top-frecency
 * row, then each category from the category configuration
 * with members in frecency order, then Ungrouped. Renders
 * from configuration only — no manual tiles — and dragging a
 * tile between sections edits category membership. Span-aware
 * like suggestions: place it full-page on its own page.
 */
internal data class CategoriesHomeWidget(
    override val id: String,
    override val title: String,
    override val enabled: Boolean,
    override val cell: DikcizGridRectangle,
    override val style: DikcizStyle? = null,
    override val locked: Boolean = false,
    /** Top-row size; null = one row of the column count, 0 hides it. */
    val topCount: Int? = null,
    /** Search/filter field above the sections (default on). */
    val showSearch: Boolean = true,
    /** Unified options (0.75.0): grid columns, null = four across. */
    val columns: Int? = null,
    /** Unified options (0.75.0): tile icon size in dp, null = auto. */
    val iconSizeDp: Int? = null,
    /** Unified options (0.75.0): tile labels. */
    val showLabels: Boolean = true,
) : HomeWidget


internal data class DikcizStyleDefaults(
    val widget: DikcizStyle = DikcizStyle(),
)

internal enum class DikcizBackgroundFit(val persistedValue: String) {
    /** Fills the screen and cuts the overhang. */
    Crop("crop"),

    /** Shows the whole picture; [DikcizLauncherBackground.color] fills the rest. */
    Fit("fit"),

    /** Fills the screen by changing the picture's proportions. */
    Stretch("stretch"),
}

internal data class DikcizLauncherBackground(
    val color: String = DEFAULT_LAUNCHER_BACKGROUND_COLOR,
    val wallpaper: String? = null,
    /** PL-9.4: how [wallpaper] meets the screen. */
    val fit: DikcizBackgroundFit = DikcizBackgroundFit.Crop,
    /** PL-9.4: percent of black laid over [wallpaper]. */
    val dim: Int = 0,
) {
    companion object {
        const val MAXIMUM_DIM_PERCENT = 80
        const val DEFAULT_LAUNCHER_BACKGROUND_COLOR = "#101318"
    }
}

internal data class DikcizStyle(
    val background: DikcizBackgroundStyle? = null,
    val border: DikcizBorderStyle? = null,
    val margin: DikcizBoxEdges? = null,
    val padding: DikcizBoxEdges? = null,
    val text: DikcizTextStyle? = null,
) {
    fun mergedWith(override: DikcizStyle?): DikcizStyle {
        if (override == null) {
            return this
        }
        return DikcizStyle(
            background = background.mergedWith(override.background),
            border = border.mergedWith(override.border),
            margin = margin.mergedWith(override.margin),
            padding = padding.mergedWith(override.padding),
            text = text.mergedWith(override.text),
        )
    }
}

internal data class DikcizBackgroundStyle(
    val color: String? = null,
    val opacity: Double? = null,
)

internal data class DikcizBorderStyle(
    val color: String? = null,
    val radiusDP: Int? = null,
    val widths: DikcizBoxEdges? = null,
)

internal data class DikcizBoxEdges(
    val all: Int? = null,
    val bottom: Int? = null,
    val left: Int? = null,
    val right: Int? = null,
    val top: Int? = null,
) {
    fun resolveBottom(defaultValue: Int): Int = bottom ?: all ?: defaultValue

    fun resolveLeft(defaultValue: Int): Int = left ?: all ?: defaultValue

    fun resolveRight(defaultValue: Int): Int = right ?: all ?: defaultValue

    fun resolveTop(defaultValue: Int): Int = top ?: all ?: defaultValue
}

internal data class DikcizTextStyle(
    val color: String? = null,
    val font: DikcizFontSelection? = null,
    val sizeSP: Int? = null,
)

internal data class DikcizFontSelection(
    val id: String,
    val source: DikcizFontSource,
)

internal enum class DikcizBundledFont(
    val persistedValue: String,
    val assetFileName: String,
) {
    Inter("inter", "inter.ttf"),
    JetBrainsMono("jetbrains-mono", "jetbrains-mono.ttf"),
    SpaceGrotesk("space-grotesk", "space-grotesk.ttf"),
    ComicNeue("comic-neue", "comic-neue.ttf"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizBundledFont? {
            return entries.firstOrNull { it.persistedValue == value }
        }
    }
}

internal enum class DikcizSystemFont(
    val persistedValue: String,
) {
    Default("default"),
    SansSerif("sans-serif"),
    Serif("serif"),
    Monospace("monospace"),
    Cursive("cursive"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizSystemFont? {
            return entries.firstOrNull { it.persistedValue == value }
        }
    }
}

internal enum class DikcizFontSource(
    val persistedValue: String,
) {
    Bundled("bundled"),
    Local("local"),
    System("system"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizFontSource? {
            return entries.firstOrNull { it.persistedValue == value }
        }
    }
}

private fun DikcizBackgroundStyle?.mergedWith(
    override: DikcizBackgroundStyle?,
): DikcizBackgroundStyle? {
    if (this == null) {
        return override
    }
    if (override == null) {
        return this
    }
    return DikcizBackgroundStyle(
        color = override.color ?: color,
        opacity = override.opacity ?: opacity,
    )
}

private fun DikcizBorderStyle?.mergedWith(
    override: DikcizBorderStyle?,
): DikcizBorderStyle? {
    if (this == null) {
        return override
    }
    if (override == null) {
        return this
    }
    return DikcizBorderStyle(
        color = override.color ?: color,
        radiusDP = override.radiusDP ?: radiusDP,
        widths = widths.mergedWith(override.widths),
    )
}

private fun DikcizBoxEdges?.mergedWith(override: DikcizBoxEdges?): DikcizBoxEdges? {
    if (this == null) {
        return override
    }
    if (override == null) {
        return this
    }
    return DikcizBoxEdges(
        all = override.all ?: all,
        bottom = override.bottom ?: bottom,
        left = override.left ?: left,
        right = override.right ?: right,
        top = override.top ?: top,
    )
}

private fun DikcizTextStyle?.mergedWith(override: DikcizTextStyle?): DikcizTextStyle? {
    if (this == null) {
        return override
    }
    if (override == null) {
        return this
    }
    return DikcizTextStyle(
        color = override.color ?: color,
        font = override.font ?: font,
        sizeSP = override.sizeSP ?: sizeSP,
    )
}
