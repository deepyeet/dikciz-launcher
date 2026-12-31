package org.fossify.home.dikciz

import androidx.annotation.StringRes
import org.fossify.home.R

/**
 * Static settings registry (P3a-T1, E6 decision 6): every
 * settings row exists here exactly once, the host draws its
 * screens from this list, and settings search (T3) indexes the
 * same list — a row that is not registered cannot appear, and
 * search cannot miss one.
 *
 * Existing semantic IDs keep their exact values (pinned in
 * `semantic-settings-values-v1.json`); new screens use
 * `settings:screen:<name>`, new rows `settings:item:<name>`.
 * Rows whose view lives inside a dialog or another activity
 * (grant buttons, confirm buttons, prefix families) are
 * registered with [SettingsRow.rendered] = false: the host
 * does not draw them, but ST-5 activation and search still
 * know which screen they belong to.
 */
internal enum class SettingsScreenId(
    @StringRes val title: Int,
    @StringRes val subtitle: Int,
    val semanticID: String,
) {
    ROOT(
        R.string.dikciz_settings_title,
        R.string.dikciz_settings_root_subtitle,
        "settings:screen:root",
    ),
    HOME_GRID(
        R.string.dikciz_settings_screen_home_grid,
        R.string.dikciz_settings_screen_home_grid_subtitle,
        "settings:screen:home-grid",
    ),
    SEARCH_PREDICTIONS(
        R.string.dikciz_settings_screen_search,
        R.string.dikciz_settings_screen_search_subtitle,
        "settings:screen:search-predictions",
    ),
    RANKING(
        R.string.dikciz_settings_screen_ranking,
        R.string.dikciz_settings_screen_ranking_subtitle,
        "settings:screen:ranking",
    ),
    APP_RULES(
        R.string.dikciz_settings_screen_app_rules,
        R.string.dikciz_settings_screen_app_rules_subtitle,
        "settings:screen:app-rules",
    ),
    LEARNED(
        R.string.dikciz_settings_screen_learned,
        R.string.dikciz_settings_screen_learned_subtitle,
        "settings:screen:learned",
    ),
    APPEARANCE(
        R.string.dikciz_settings_screen_appearance,
        R.string.dikciz_settings_screen_appearance_subtitle,
        "settings:screen:appearance",
    ),
    GESTURES_DOCK(
        R.string.dikciz_settings_screen_gestures_dock,
        R.string.dikciz_settings_screen_gestures_dock_subtitle,
        "settings:screen:gestures-dock",
    ),
    APPS(
        R.string.dikciz_settings_screen_apps,
        R.string.dikciz_settings_screen_apps_subtitle,
        "settings:screen:apps",
    ),
    BACKUP(
        R.string.dikciz_settings_screen_backup,
        R.string.dikciz_settings_screen_backup_subtitle,
        "settings:screen:backup",
    ),
    POWER_AUTOMATION(
        R.string.dikciz_settings_screen_power,
        R.string.dikciz_settings_screen_power_subtitle,
        "settings:screen:power-automation",
    ),
    ABOUT(
        R.string.dikciz_settings_screen_about,
        R.string.dikciz_settings_screen_about_subtitle,
        "settings:screen:about",
    ),
}

internal enum class RowKind {
    OPEN_SCREEN,
    OPEN_DIALOG,
    SWITCH,
    CHOICE,
    INFO,
}

internal data class SettingsRow(
    val id: String,
    val screen: SettingsScreenId,
    @StringRes val section: Int?,
    @StringRes val title: Int,
    @StringRes val summary: Int? = null,
    val kind: RowKind,
    /** Deletes, grants access, or asks first. Search never triggers these. */
    val guarded: Boolean = false,
    /** Config field for SWITCH/CHOICE rows, e.g. `chrome.dockShowReasons`. */
    val configKey: String? = null,
    /** False when the view lives in a dialog/activity, not on the host screen. */
    val rendered: Boolean = true,
    /** Screen an OPEN_SCREEN row opens. */
    val target: SettingsScreenId? = null,
)

internal object SettingsRegistry {
    /** The one Power mode switch (PL-8 8.2). */
    const val POWER_MODE_ROW = "settings:item:power-mode"

    /** General rows of the Power group: with Power mode off they are listed under About instead. */
    private val UNDER_ABOUT_WHEN_POWER_OFF = setOf(
        "settings:automation",
        "settings:automation:full-access",
        "settings:automation:close",
        "settings:item:device-access",
        "settings:item:profiles",
        "settings:item:html-widgets",
        "settings:dataSurface",
        "settings:diagnostics",
        "settings:logging",
        "settings:item:limits",
        "settings:safe-mode",
        "settings:reset",
        "settings:reset-confirm",
    )
    private val UNDER_ABOUT_WHEN_POWER_OFF_PREFIXES = listOf("settings:automation:grant-", "settings:device-access:")

    /**
     * Where [row] is listed. Null when it only exists with Power mode on: the Power group then holds the switch and
     * nothing else.
     */
    fun screenOf(row: SettingsRow, powerOn: Boolean): SettingsScreenId? = when {
        powerOn || row.screen != SettingsScreenId.POWER_AUTOMATION || row.id == POWER_MODE_ROW -> row.screen
        row.id in UNDER_ABOUT_WHEN_POWER_OFF ||
            UNDER_ABOUT_WHEN_POWER_OFF_PREFIXES.any { row.id.startsWith(it) } -> SettingsScreenId.ABOUT
        else -> null
    }

    /** The rows listed on [screen]; rows moved there by Power mode follow the screen's own. */
    fun of(screen: SettingsScreenId, powerOn: Boolean): List<SettingsRow> {
        val (own, moved) = rows.filter { screenOf(it, powerOn) == screen }.partition { it.screen == screen }
        return own + moved
    }

    private fun screenRow(
        screen: SettingsScreenId,
        target: SettingsScreenId,
    ) = SettingsRow(
        id = target.semanticID,
        screen = screen,
        section = null,
        title = target.title,
        summary = target.subtitle,
        kind = RowKind.OPEN_SCREEN,
        target = target,
    )

    private fun dialogRow(
        id: String,
        screen: SettingsScreenId,
        @StringRes section: Int?,
        @StringRes title: Int,
        @StringRes summary: Int? = null,
        guarded: Boolean = false,
        rendered: Boolean = true,
    ) = SettingsRow(
        id = id,
        screen = screen,
        section = section,
        title = title,
        summary = summary,
        kind = RowKind.OPEN_DIALOG,
        guarded = guarded,
        rendered = rendered,
    )

    private fun switchRow(
        id: String,
        screen: SettingsScreenId,
        @StringRes section: Int?,
        @StringRes title: Int,
        @StringRes summary: Int?,
        configKey: String,
        guarded: Boolean = false,
    ) = SettingsRow(
        id = id,
        screen = screen,
        section = section,
        title = title,
        summary = summary,
        kind = RowKind.SWITCH,
        guarded = guarded,
        configKey = configKey,
    )

    private fun familyRow(
        id: String,
        screen: SettingsScreenId,
        @StringRes title: Int,
    ) = SettingsRow(
        id = id,
        screen = screen,
        section = null,
        title = title,
        kind = RowKind.INFO,
        rendered = false,
    )

    val rows: List<SettingsRow> = listOf(
        // Root: the eight entries.
        screenRow(SettingsScreenId.ROOT, SettingsScreenId.HOME_GRID),
        screenRow(
            SettingsScreenId.ROOT,
            SettingsScreenId.SEARCH_PREDICTIONS,
        ),
        screenRow(SettingsScreenId.ROOT, SettingsScreenId.APPEARANCE),
        screenRow(SettingsScreenId.ROOT, SettingsScreenId.GESTURES_DOCK),
        screenRow(SettingsScreenId.ROOT, SettingsScreenId.APPS),
        screenRow(SettingsScreenId.ROOT, SettingsScreenId.BACKUP),
        screenRow(
            SettingsScreenId.ROOT,
            SettingsScreenId.POWER_AUTOMATION,
        ),
        screenRow(SettingsScreenId.ROOT, SettingsScreenId.ABOUT),

        // Home and grid. Page/grid inputs are a custom section
        // under these rows; the save buttons keep their IDs.
        // No heading repeats its only row (7.2).
        dialogRow(
            "settings:item:pages", SettingsScreenId.HOME_GRID,
            null,
            R.string.dikciz_settings_row_pages,
            R.string.dikciz_settings_row_pages_subtitle,
        ),
        dialogRow(
            "settings:item:grid", SettingsScreenId.HOME_GRID,
            null,
            R.string.dikciz_settings_row_grid,
            R.string.dikciz_settings_row_grid_subtitle,
        ),
        SettingsRow(
            id = "settings:item:page-dots",
            screen = SettingsScreenId.HOME_GRID,
            section = null,
            title = R.string.dikciz_settings_page_dots,
            summary = R.string.dikciz_settings_page_dots_subtitle,
            kind = RowKind.CHOICE,
            configKey = "chrome.pageIndicatorMode",
        ),
        dialogRow(
            "settings:item:lock-layout", SettingsScreenId.HOME_GRID,
            null,
            R.string.dikciz_settings_lock_layout,
            R.string.dikciz_settings_lock_layout_subtitle,
        ),
        SettingsRow(
            id = "settings:home-return",
            screen = SettingsScreenId.HOME_GRID,
            section = R.string.dikciz_settings_section_behaviour,
            title = R.string.dikciz_settings_home_return_title,
            summary = R.string.dikciz_settings_home_return_subtitle,
            kind = RowKind.CHOICE,
            configKey = "chrome.rememberLastPage",
        ),
        switchRow(
            "settings:item:unlock-page",
            SettingsScreenId.HOME_GRID,
            R.string.dikciz_settings_section_behaviour,
            R.string.dikciz_settings_unlock_page,
            R.string.dikciz_settings_unlock_page_subtitle,
            "frecency.unlockPageAutoSelect",
        ),
        switchRow(
            "settings:item:group-auto-sort",
            SettingsScreenId.HOME_GRID,
            R.string.dikciz_settings_section_behaviour,
            R.string.dikciz_settings_group_auto_sort,
            R.string.dikciz_settings_group_auto_sort_subtitle,
            "chrome.groupAutoSort",
        ),
        switchRow(
            "settings:item:calendar-chip",
            SettingsScreenId.HOME_GRID,
            R.string.dikciz_settings_section_behaviour,
            R.string.dikciz_settings_calendar_chip,
            R.string.dikciz_settings_calendar_chip_subtitle,
            "frecency.calendarChip",
        ),
        SettingsRow(
            id = "settings:item:undo",
            screen = SettingsScreenId.HOME_GRID,
            section = R.string.dikciz_settings_section_behaviour,
            title = R.string.dikciz_settings_undo,
            summary = R.string.dikciz_settings_undo_subtitle,
            kind = RowKind.CHOICE,
            guarded = true,
        ),
        switchRow(
            NOTIFICATION_DOTS_ROW,
            SettingsScreenId.HOME_GRID,
            R.string.dikciz_settings_section_behaviour,
            R.string.dikciz_dots_title,
            R.string.dikciz_dots_summary_off,
            "chrome.notificationDots",
            guarded = true,
        ),
        dialogRow(
            "settings:save-pages", SettingsScreenId.HOME_GRID,
            R.string.dikciz_settings_section_pages,
            R.string.dikciz_settings_save_pages,
            rendered = false,
        ),
        dialogRow(
            "settings:save-page-grid", SettingsScreenId.HOME_GRID,
            R.string.dikciz_settings_section_grid,
            R.string.dikciz_settings_save_page_grid,
            rendered = false,
        ),
        familyRow(
            "settings:page:", SettingsScreenId.HOME_GRID,
            R.string.dikciz_settings_row_pages,
        ),
        familyRow(
            "title", SettingsScreenId.HOME_GRID,
            R.string.dikciz_settings_page_name,
        ),
        familyRow(
            "settings:grid:", SettingsScreenId.HOME_GRID,
            R.string.dikciz_settings_row_grid,
        ),

        // Search and predictions (grouped cleanly: Search, Ranking, Learning).
        SettingsRow(
            id = "settings:item:drawer-layout",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_search,
            title = R.string.dikciz_settings_drawer_layout,
            summary = R.string.dikciz_settings_drawer_layout_subtitle,
            kind = RowKind.CHOICE,
            configKey = "drawer.layout",
        ),
        SettingsRow(
            id = "settings:item:drawer-browse-mode",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_search,
            title = R.string.dikciz_settings_drawer_browse_mode,
            summary = R.string.dikciz_settings_drawer_browse_mode_subtitle,
            kind = RowKind.CHOICE,
            configKey = "categoryOrganization.drawerBrowseMode",
        ),
        SettingsRow(
            id = "settings:item:drawer-category-presentation",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_search,
            title = R.string.dikciz_settings_drawer_presentation,
            summary = R.string.dikciz_settings_drawer_presentation_subtitle,
            kind = RowKind.CHOICE,
            configKey = "drawerOrganization.categoryPresentation",
        ),
        SettingsRow(
            id = "settings:item:drawer-section-collapse",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_search,
            title = R.string.dikciz_settings_drawer_collapse,
            summary = R.string.dikciz_settings_drawer_collapse_subtitle,
            kind = RowKind.CHOICE,
            configKey = "drawerOrganization.sectionCollapseMode",
        ),
        SettingsRow(
            id = "settings:item:drawer-app-sort",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_search,
            title = R.string.dikciz_settings_drawer_app_sort,
            summary = R.string.dikciz_settings_drawer_app_sort_subtitle,
            kind = RowKind.CHOICE,
            configKey = "drawerOrganization.withinCategorySort",
        ),
        SettingsRow(
            id = "settings:item:drawer-category-order",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_search,
            title = R.string.dikciz_settings_drawer_category_order,
            summary = R.string.dikciz_settings_drawer_category_order_subtitle,
            kind = RowKind.CHOICE,
            configKey = "drawerOrganization.categoryOrder",
        ),
        SettingsRow(
            id = "settings:item:drawer-gesture-filter",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_search,
            title = R.string.dikciz_settings_drawer_gesture_filter,
            summary = R.string.dikciz_settings_drawer_gesture_filter_subtitle,
            kind = RowKind.CHOICE,
            configKey = "drawerOrganization.gestureFilterMode",
        ),
        SettingsRow(
            id = "settings:item:drawer-back-behavior",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_search,
            title = R.string.dikciz_settings_drawer_back_behavior,
            summary = R.string
                .dikciz_settings_drawer_back_behavior_subtitle,
            kind = RowKind.CHOICE,
            configKey = "drawerNavigation.backBehavior",
        ),
        switchRow(
            "settings:item:drawer-open-keyboard",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_search,
            R.string.dikciz_settings_drawer_open_keyboard,
            R.string.dikciz_settings_drawer_open_keyboard_subtitle,
            "drawer.openKeyboard",
        ),
        switchRow(
            "settings:item:drawer-show-suggestions",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_search,
            R.string.dikciz_settings_drawer_show_suggestions,
            R.string.dikciz_settings_drawer_show_suggestions_subtitle,
            "drawer.showSuggestions",
        ),
        switchRow(
            "settings:item:drawer-search-hidden",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_search,
            R.string.dikciz_settings_drawer_search_hidden,
            R.string.dikciz_settings_drawer_search_hidden_subtitle,
            "drawer.searchHidden",
        ),
        SettingsRow(
            id = "settings:item:search-providers",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_search,
            title = R.string.dikciz_settings_search_providers,
            summary = R.string.dikciz_settings_search_providers_subtitle,
            kind = RowKind.CHOICE,
            configKey = "searchProviders.providers",
        ),
        SettingsRow(
            id = "settings:item:usage-access",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_search,
            title = R.string.dikciz_settings_usage_access,
            summary = R.string.dikciz_settings_usage_access_subtitle,
            kind = RowKind.CHOICE,
            guarded = true,
        ),
        switchRow(
            "settings:new-install-boost",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_ranking,
            R.string.dikciz_settings_new_install_boost,
            R.string.dikciz_settings_new_install_boost_subtitle,
            "frecency.newInstallBoostEnabled",
        ),
        switchRow(
            "settings:catalog-aliases",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_ranking,
            R.string.dikciz_settings_catalog_aliases,
            R.string.dikciz_settings_catalog_aliases_subtitle,
            "frecency.catalogAliasesEnabled",
        ),
        switchRow(
            "settings:item:suggestions",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_ranking,
            R.string.dikciz_settings_suggestions,
            R.string.dikciz_settings_suggestions_subtitle,
            "frecency.suggestionsEnabled",
        ),
        switchRow(
            "settings:item:provider-ranking",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_ranking,
            R.string.dikciz_settings_provider_ranking,
            R.string.dikciz_settings_provider_ranking_subtitle,
            "frecency.providerConditionalRanking",
        ),
        switchRow(
            "settings:item:negative-signals",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_ranking,
            R.string.dikciz_settings_negative_signals,
            R.string.dikciz_settings_negative_signals_subtitle,
            "frecency.negativeSignals",
        ),
        switchRow(
            "settings:item:cold-start",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_ranking,
            R.string.dikciz_settings_cold_start,
            R.string.dikciz_settings_cold_start_subtitle,
            "frecency.coldStartGrace",
        ),
        switchRow(
            "settings:item:seasonal",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_ranking,
            R.string.dikciz_settings_seasonal,
            R.string.dikciz_settings_seasonal_subtitle,
            "frecency.seasonalReactivation",
        ),
        switchRow(
            "settings:item:charging-context",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_ranking,
            R.string.dikciz_settings_charging_context,
            R.string.dikciz_settings_charging_context_subtitle,
            "frecency.chargingContext",
        ),
        switchRow(
            "settings:item:bluetooth-context",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_ranking,
            R.string.dikciz_settings_bluetooth_context,
            R.string.dikciz_settings_bluetooth_context_subtitle,
            "frecency.bluetoothContext",
        ),
        screenRow(
            SettingsScreenId.SEARCH_PREDICTIONS,
            SettingsScreenId.RANKING,
        ),
        screenRow(
            SettingsScreenId.SEARCH_PREDICTIONS,
            SettingsScreenId.APP_RULES,
        ),
        // AG-W learning switches (F2, IF-08/IF-09):
        // exactly one row per key, guarded, configKey so
        // automation needs config-write authority.
        switchRow(
            "settings:item:graph-search",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_learning,
            R.string.dikciz_settings_graph_search,
            R.string.dikciz_settings_graph_search_subtitle,
            "frecency.graphSearchEnabled",
            guarded = true,
        ),
        switchRow(
            "settings:item:query-memory",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_learning,
            R.string.dikciz_settings_query_prior,
            R.string.dikciz_settings_query_prior_subtitle,
            "frecency.queryPriorEnabled",
            guarded = true,
        ),
        switchRow(
            "settings:item:graph-surfaces",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_learning,
            R.string.dikciz_settings_graph_surfaces,
            R.string.dikciz_settings_graph_surfaces_subtitle,
            "frecency.graphSurfacesEnabled",
            guarded = true,
        ),
        SettingsRow(
            id = "settings:item:smart-turn-on-all",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_learning,
            title = R.string.dikciz_smart_turn_on_all,
            summary = R.string.dikciz_smart_turn_on_all_subtitle,
            kind = RowKind.CHOICE,
            guarded = true,
        ),
        SettingsRow(
            id = "settings:item:dynamic-frequent",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_learning,
            title = R.string.dikciz_settings_dynamic_frequent,
            summary = R.string.dikciz_settings_dynamic_frequent_subtitle,
            kind = RowKind.INFO,
        ),
        screenRow(
            SettingsScreenId.SEARCH_PREDICTIONS,
            SettingsScreenId.LEARNED,
        ),

        // Ranking (D29-13): preset, weights, decay/stability, freeze, reset.
        SettingsRow(
            id = "settings:item:ranking-preset",
            screen = SettingsScreenId.RANKING,
            section = null,
            title = R.string.dikciz_settings_ranking_preset,
            summary = R.string.dikciz_settings_ranking_preset_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.preset",
        ),
        SettingsRow(
            id = "settings:item:ranking-weight-launch",
            screen = SettingsScreenId.RANKING,
            section = R.string.dikciz_settings_section_ranking_weights,
            title = R.string.dikciz_settings_ranking_weight_launch,
            summary = R.string.dikciz_settings_ranking_weight_launch_subtitle,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:ranking-weight-foreground",
            screen = SettingsScreenId.RANKING,
            section = R.string.dikciz_settings_section_ranking_weights,
            title = R.string.dikciz_settings_ranking_weight_foreground,
            summary = R.string.dikciz_settings_ranking_weight_foreground_subtitle,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:ranking-weight-recency",
            screen = SettingsScreenId.RANKING,
            section = R.string.dikciz_settings_section_ranking_weights,
            title = R.string.dikciz_settings_ranking_weight_recency,
            summary = R.string.dikciz_settings_ranking_weight_recency_subtitle,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:ranking-weight-search",
            screen = SettingsScreenId.RANKING,
            section = R.string.dikciz_settings_section_ranking_weights,
            title = R.string.dikciz_settings_ranking_weight_search,
            summary = R.string.dikciz_settings_ranking_weight_search_subtitle,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:ranking-weight-notification",
            screen = SettingsScreenId.RANKING,
            section = R.string.dikciz_settings_section_ranking_weights,
            title = R.string
                .dikciz_settings_ranking_weight_notification,
            summary = R.string
                .dikciz_settings_ranking_weight_notification_subtitle,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:ranking-weight-burst",
            screen = SettingsScreenId.RANKING,
            section = R.string.dikciz_settings_section_ranking_weights,
            title = R.string.dikciz_settings_ranking_weight_burst,
            summary = R.string
                .dikciz_settings_ranking_weight_burst_subtitle,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:ranking-half-life",
            screen = SettingsScreenId.RANKING,
            section = R.string.dikciz_settings_section_ranking_decay,
            title = R.string.dikciz_settings_ranking_half_life,
            summary = R.string.dikciz_settings_ranking_half_life_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.halfLifeDays",
        ),
        SettingsRow(
            id = "settings:item:ranking-window",
            screen = SettingsScreenId.RANKING,
            section = R.string.dikciz_settings_section_ranking_decay,
            title = R.string.dikciz_settings_ranking_window,
            summary = R.string.dikciz_settings_ranking_window_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.windowDays",
        ),
        SettingsRow(
            id = "settings:item:ranking-hysteresis",
            screen = SettingsScreenId.RANKING,
            section = R.string.dikciz_settings_section_ranking_decay,
            title = R.string.dikciz_settings_ranking_hysteresis,
            summary = R.string.dikciz_settings_ranking_hysteresis_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.hysteresisMargin",
        ),
        SettingsRow(
            id = "settings:item:ranking-churn",
            screen = SettingsScreenId.RANKING,
            section = R.string.dikciz_settings_section_ranking_decay,
            title = R.string.dikciz_settings_ranking_churn,
            summary = R.string.dikciz_settings_ranking_churn_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.churnBudgetPerDay",
        ),
        SettingsRow(
            id = "settings:item:ranking-freeze-start",
            screen = SettingsScreenId.RANKING,
            section = R.string.dikciz_settings_section_ranking_freeze,
            title = R.string.dikciz_settings_ranking_freeze_start,
            summary = R.string.dikciz_settings_ranking_freeze_start_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.freezeStartedAtEpochMilliseconds",
        ),
        SettingsRow(
            id = "settings:item:ranking-freeze-end",
            screen = SettingsScreenId.RANKING,
            section = R.string.dikciz_settings_section_ranking_freeze,
            title = R.string.dikciz_settings_ranking_freeze_end,
            summary = R.string.dikciz_settings_ranking_freeze_end_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.freezeUntilEpochMilliseconds",
        ),
        SettingsRow(
            id = "settings:item:ranking-freeze-label",
            screen = SettingsScreenId.RANKING,
            section = R.string.dikciz_settings_section_ranking_freeze,
            title = R.string.dikciz_settings_ranking_freeze_label,
            summary = R.string.dikciz_settings_ranking_freeze_label_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.freezeLabel",
        ),
        SettingsRow(
            id = "settings:item:ranking-reset",
            screen = SettingsScreenId.RANKING,
            section = null,
            title = R.string.dikciz_settings_ranking_reset,
            summary = R.string.dikciz_settings_ranking_reset_subtitle,
            kind = RowKind.CHOICE,
            guarded = true,
        ),

        // App rules (D29-14): per-app rules, hidden-app reveal link, smart groups, saved searches.
        SettingsRow(
            id = "settings:item:app-rules-apps",
            screen = SettingsScreenId.APP_RULES,
            section = R.string.dikciz_settings_section_app_rules_per_app,
            title = R.string.dikciz_settings_app_rules_apps,
            summary = R.string.dikciz_settings_app_rules_apps_subtitle,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:app-rules-temp-pins",
            screen = SettingsScreenId.APP_RULES,
            section = R.string.dikciz_settings_section_app_rules_per_app,
            title = R.string.dikciz_settings_app_rules_temp_pins,
            summary = R.string.dikciz_settings_app_rules_temp_pins_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.tempPins",
        ),
        SettingsRow(
            id = "settings:item:app-rules-boosts",
            screen = SettingsScreenId.APP_RULES,
            section = R.string.dikciz_settings_section_app_rules_per_app,
            title = R.string.dikciz_settings_app_rules_boosts,
            summary = R.string.dikciz_settings_app_rules_boosts_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.boosts",
        ),
        SettingsRow(
            id = "settings:item:app-rules-exclusions",
            screen = SettingsScreenId.APP_RULES,
            section = R.string.dikciz_settings_section_app_rules_per_app,
            title = R.string.dikciz_settings_app_rules_exclusions,
            summary = R.string.dikciz_settings_app_rules_exclusions_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.exclusions",
        ),
        SettingsRow(
            id = "settings:item:app-rules-aliases",
            screen = SettingsScreenId.APP_RULES,
            section = R.string.dikciz_settings_section_app_rules_per_app,
            title = R.string.dikciz_settings_app_rules_aliases,
            summary = R.string.dikciz_settings_app_rules_aliases_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.aliases",
        ),
        SettingsRow(
            id = "settings:item:app-rules-tags",
            screen = SettingsScreenId.APP_RULES,
            section = R.string.dikciz_settings_section_app_rules_per_app,
            title = R.string.dikciz_settings_app_rules_tags,
            summary = R.string.dikciz_settings_app_rules_tags_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.tags",
        ),
        SettingsRow(
            id = "settings:item:app-rules-notes",
            screen = SettingsScreenId.APP_RULES,
            section = R.string.dikciz_settings_section_app_rules_per_app,
            title = R.string.dikciz_settings_app_rules_notes,
            summary = R.string.dikciz_settings_app_rules_notes_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.notes",
        ),
        dialogRow(
            "settings:item:app-rules-hidden",
            SettingsScreenId.APP_RULES,
            R.string.dikciz_settings_section_app_rules_per_app,
            R.string.dikciz_settings_app_rules_hidden,
            R.string.dikciz_settings_app_rules_hidden_subtitle,
        ),
        SettingsRow(
            id = "settings:item:app-rules-smart-groups",
            screen = SettingsScreenId.APP_RULES,
            section = R.string.dikciz_settings_section_app_rules_lists,
            title = R.string.dikciz_settings_app_rules_smart_groups,
            summary = R.string.dikciz_settings_app_rules_smart_groups_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.smartGroups",
        ),
        SettingsRow(
            id = "settings:item:app-rules-saved-searches",
            screen = SettingsScreenId.APP_RULES,
            section = R.string.dikciz_settings_section_app_rules_lists,
            title = R.string.dikciz_settings_app_rules_saved_searches,
            summary = R.string.dikciz_settings_app_rules_saved_searches_subtitle,
            kind = RowKind.CHOICE,
            configKey = "frecency.savedSearches",
        ),

        // What Frecency learned. Lists and reset are drawn by
        // renderLearnedSection with icons, one empty state and
        // reset at the bottom (no duplicate headings).
        SettingsRow(
            id = "settings:item:learned-pinned",
            screen = SettingsScreenId.LEARNED,
            section = null,
            title = R.string.dikciz_settings_learned_pinned,
            kind = RowKind.INFO,
        ),
        SettingsRow(
            id = "settings:item:learned-demoted",
            screen = SettingsScreenId.LEARNED,
            section = null,
            title = R.string.dikciz_settings_learned_demoted,
            kind = RowKind.INFO,
        ),
        SettingsRow(
            id = "settings:item:learned-not-learned",
            screen = SettingsScreenId.LEARNED,
            section = null,
            title = R.string.dikciz_settings_learned_not_learned,
            kind = RowKind.INFO,
        ),
        SettingsRow(
            id = "settings:item:reset-learned",
            screen = SettingsScreenId.LEARNED,
            section = null,
            title = R.string.dikciz_settings_reset_learned,
            summary = R.string.dikciz_settings_reset_learned_subtitle,
            kind = RowKind.CHOICE,
            guarded = true,
        ),

        // Appearance (no section heading repeating screen title).
        dialogRow(
            "settings:themes", SettingsScreenId.APPEARANCE,
            null,
            R.string.dikciz_settings_themes,
            R.string.dikciz_settings_themes_subtitle,
        ),
        dialogRow(
            "settings:item:appearance-mode",
            SettingsScreenId.APPEARANCE,
            null,
            R.string.dikciz_settings_appearance_mode,
            R.string.dikciz_settings_appearance_mode_subtitle,
        ),
        dialogRow(
            "settings:item:icon-size",
            SettingsScreenId.APPEARANCE,
            null,
            R.string.dikciz_settings_icon_size,
            R.string.dikciz_settings_icon_size_subtitle,
        ),
        dialogRow(
            "settings:item:icon-shape",
            SettingsScreenId.APPEARANCE,
            null,
            R.string.dikciz_settings_icon_shape,
            R.string.dikciz_settings_icon_shape_subtitle,
        ),
        switchRow(
            "settings:item:themed-icons",
            SettingsScreenId.APPEARANCE,
            null,
            R.string.dikciz_settings_themed_icons,
            R.string.dikciz_settings_themed_icons_subtitle,
            "appearance.themedIcons",
        ),
        dialogRow(
            "settings:item:label-lines",
            SettingsScreenId.APPEARANCE,
            null,
            R.string.dikciz_settings_label_lines,
            R.string.dikciz_settings_label_lines_subtitle,
        ),
        dialogRow(
            "settings:item:wallpaper",
            SettingsScreenId.APPEARANCE,
            null,
            R.string.dikciz_settings_wallpaper,
            R.string.dikciz_settings_wallpaper_subtitle,
        ),
        dialogRow(
            "settings:item:background-fit",
            SettingsScreenId.APPEARANCE,
            null,
            R.string.dikciz_settings_background_fit,
            R.string.dikciz_settings_background_fit_subtitle,
        ),
        dialogRow(
            "settings:item:background-dim",
            SettingsScreenId.APPEARANCE,
            null,
            R.string.dikciz_settings_background_dim,
            R.string.dikciz_settings_background_dim_subtitle,
        ),
        dialogRow(
            "settings:appearance:widget", SettingsScreenId.APPEARANCE,
            null,
            R.string.dikciz_appearance_widget_default_title,
            R.string.dikciz_settings_widget_style_subtitle,
        ),
        switchRow(
            "settings:item:reduce-motion",
            SettingsScreenId.APPEARANCE,
            null,
            R.string.dikciz_settings_reduce_motion,
            R.string.dikciz_settings_reduce_motion_subtitle,
            "appearance.reduceMotion",
        ),
        switchRow(
            "settings:item:haptics",
            SettingsScreenId.APPEARANCE,
            null,
            R.string.dikciz_settings_haptics,
            R.string.dikciz_settings_haptics_subtitle,
            "appearance.haptics",
        ),
        familyRow(
            "settings:appearance:", SettingsScreenId.APPEARANCE,
            R.string.dikciz_settings_screen_appearance,
        ),

        // Gestures and dock (grouped cleanly: Gestures then Dock and taskbar).
        SettingsRow(
            id = "settings:item:gesture-swipe-up",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_swipe_up,
            summary = R.string.dikciz_settings_gesture_row_subtitle,
            kind = RowKind.CHOICE,
            configKey = "gestures.swipeUp",
        ),
        SettingsRow(
            id = "settings:item:gesture-swipe-down",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_swipe_down,
            summary = R.string.dikciz_settings_gesture_row_subtitle,
            kind = RowKind.CHOICE,
            configKey = "gestures.swipeDown",
        ),
        SettingsRow(
            id = "settings:item:gesture-swipe-left",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_swipe_left,
            summary = R.string.dikciz_settings_gesture_row_subtitle,
            kind = RowKind.CHOICE,
            configKey = "gestures.swipeLeft",
        ),
        SettingsRow(
            id = "settings:item:gesture-swipe-right",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_swipe_right,
            summary = R.string.dikciz_settings_gesture_row_subtitle,
            kind = RowKind.CHOICE,
            configKey = "gestures.swipeRight",
        ),
        SettingsRow(
            id = "settings:item:gesture-double-tap",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_double_tap,
            summary = R.string.dikciz_settings_gesture_row_subtitle,
            kind = RowKind.CHOICE,
            configKey = "gestures.doubleTapEmpty",
        ),
        SettingsRow(
            id = "settings:item:gesture-long-press",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_long_press,
            summary = R.string.dikciz_settings_gesture_row_subtitle,
            kind = RowKind.CHOICE,
            configKey = "gestures.longPressEmpty",
        ),
        SettingsRow(
            id = "settings:item:gesture-two-finger-up",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_two_finger_up,
            summary = R.string.dikciz_settings_gesture_row_subtitle,
            kind = RowKind.CHOICE,
            configKey = "gestures.twoFingerSwipeUp",
        ),
        SettingsRow(
            id = "settings:item:gesture-two-finger-down",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_two_finger_down,
            summary = R.string.dikciz_settings_gesture_row_subtitle,
            kind = RowKind.CHOICE,
            configKey = "gestures.twoFingerSwipeDown",
        ),
        dialogRow(
            "settings:dock-mode", SettingsScreenId.GESTURES_DOCK,
            R.string.dikciz_settings_section_dock,
            R.string.dikciz_settings_dock_mode_title,
            R.string.dikciz_settings_dock_mode_subtitle,
        ),
        SettingsRow(
            id = "settings:item:dock-count",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_dock,
            title = R.string.dikciz_settings_dock_count,
            summary = R.string.dikciz_settings_dock_count_subtitle,
            kind = RowKind.CHOICE,
            configKey = "chrome.dockCount",
        ),
        SettingsRow(
            id = "settings:item:dock-height",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_dock,
            title = R.string.dikciz_settings_dock_height,
            summary = R.string.dikciz_settings_dock_height_subtitle,
            kind = RowKind.CHOICE,
            configKey = "chrome.dockHeightDp",
        ),
        SettingsRow(
            id = "settings:item:shortcut-row",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_dock,
            title = R.string.dikciz_settings_shortcut_row,
            summary = R.string.dikciz_settings_shortcut_row_subtitle,
            kind = RowKind.CHOICE,
            configKey = "chrome.chromeShortcuts",
        ),
        switchRow(
            "settings:dock-show-reasons",
            SettingsScreenId.GESTURES_DOCK,
            R.string.dikciz_settings_section_dock,
            R.string.dikciz_settings_dock_show_reasons,
            R.string.dikciz_settings_dock_show_reasons_subtitle,
            "chrome.dockShowReasons",
        ),
        switchRow(
            "settings:item:dock-labels",
            SettingsScreenId.GESTURES_DOCK,
            R.string.dikciz_settings_section_dock,
            R.string.dikciz_settings_dock_labels,
            R.string.dikciz_settings_dock_labels_subtitle,
            "chrome.dockShowLabels",
        ),
        switchRow(
            "settings:item:dock-variable-slot",
            SettingsScreenId.GESTURES_DOCK,
            R.string.dikciz_settings_section_dock,
            R.string.dikciz_settings_dock_variable_slot,
            R.string.dikciz_settings_dock_variable_slot_subtitle,
            "frecency.dockVariableSlotEnabled",
        ),

        // Apps.
        dialogRow(
            "settings:hidden-apps", SettingsScreenId.APPS,
            null,
            R.string.dikciz_hidden_apps,
            R.string.dikciz_settings_hidden_apps_subtitle,
        ),
        dialogRow(
            "settings:archived-apps", SettingsScreenId.APPS,
            null,
            R.string.dikciz_settings_row_archived,
            R.string.dikciz_settings_archived_apps_subtitle,
        ),
        SettingsRow(
            id = "settings:item:categories",
            screen = SettingsScreenId.APPS,
            section = null,
            title = R.string.dikciz_settings_categories,
            summary = R.string.dikciz_settings_categories_subtitle,
            kind = RowKind.CHOICE,
            configKey = "categories.categories",
        ),
        SettingsRow(
            id = "settings:item:category-taxonomy",
            screen = SettingsScreenId.APPS,
            section = null,
            title = R.string.dikciz_settings_taxonomy,
            summary = R.string.dikciz_settings_taxonomy_subtitle,
            kind = RowKind.CHOICE,
            configKey = "drawerOrganization.taxonomyAxis",
        ),
        switchRow(
            "settings:item:auto-categorize-new",
            SettingsScreenId.APPS,
            null,
            R.string.dikciz_settings_auto_categorize,
            R.string.dikciz_settings_auto_categorize_subtitle,
            "drawerOrganization.autoCategorizeNewApps",
        ),
        switchRow(
            "settings:item:known-apps-auto-file",
            SettingsScreenId.APPS,
            null,
            R.string.dikciz_settings_known_apps_auto_file,
            R.string.dikciz_settings_known_apps_auto_file_subtitle,
            "knownApps.autoFile",
        ),
        switchRow(
            "settings:item:student-suggestions",
            SettingsScreenId.APPS,
            null,
            R.string.dikciz_settings_student_suggestions,
            R.string
                .dikciz_settings_student_suggestions_subtitle,
            "embeddingStudent.suggestions",
        ),
        SettingsRow(
            id = "settings:item:app-names",
            screen = SettingsScreenId.APPS,
            section = null,
            title = R.string.dikciz_settings_app_names,
            summary = R.string.dikciz_settings_app_names_subtitle,
            kind = RowKind.CHOICE,
            configKey = "appNames",
        ),

        // Backup (no heading repeating its only row).
        dialogRow(
            "settings:backups", SettingsScreenId.BACKUP,
            null,
            R.string.dikciz_settings_backup,
            R.string.dikciz_settings_backup_subtitle,
            guarded = true,
        ),

        // Power and automation. The Power mode switch comes first and is all there is while it is off.
        SettingsRow(
            id = POWER_MODE_ROW,
            screen = SettingsScreenId.POWER_AUTOMATION,
            section = null,
            title = R.string.dikciz_power_mode_title,
            kind = RowKind.SWITCH,
            guarded = true,
        ),
        // Device access and automation access
        // share ONE list (PL-7): settings:automation is the single
        // rendered entrance, while settings:item:device-access and
        // settings:automation:full-access remain registered for ST-5
        // and open the same Access list.
        dialogRow(
            "settings:automation", SettingsScreenId.POWER_AUTOMATION,
            null,
            R.string.dikciz_settings_access_title,
            R.string.dikciz_settings_access_subtitle,
            guarded = true,
        ),
        dialogRow(
            "settings:automation:full-access",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_full_access_setup,
            R.string.dikciz_settings_full_access_subtitle,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:item:device-access",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_settings_row_device_access,
            R.string.dikciz_settings_row_device_access_subtitle,
            guarded = true,
            rendered = false,
        ),
        SettingsRow(
            id = "settings:item:profiles",
            screen = SettingsScreenId.POWER_AUTOMATION,
            section = R.string.dikciz_settings_section_automation,
            title = R.string.dikciz_settings_profiles,
            summary = R.string.dikciz_settings_profiles_subtitle,
            kind = RowKind.CHOICE,
            configKey = "profiles.activeProfileId",
        ),
        dialogRow(
            "settings:automation:remote-auth",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_remote_auth,
            R.string.dikciz_settings_row_remote_auth_subtitle,
            guarded = true,
        ),
        dialogRow(
            "settings:automation:control-ports",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_control_ports,
            R.string.dikciz_settings_row_control_ports_subtitle,
            guarded = true,
        ),
        dialogRow(
            "settings:automation:tsnet",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_tsnet,
            R.string.dikciz_settings_row_tsnet_subtitle,
            guarded = true,
        ),
        dialogRow(
            "settings:policy", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_policy,
            R.string.dikciz_settings_row_policy_subtitle,
            guarded = true,
        ),
        dialogRow(
            "settings:bridges", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_bridges,
            R.string.dikciz_settings_row_bridges_subtitle,
            guarded = true,
        ),
        dialogRow(
            "settings:privileged", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_privileged,
            R.string.dikciz_settings_row_privileged_subtitle,
            guarded = true,
        ),
        dialogRow(
            SEMANTIC_SETTINGS_ROOT_ACCESS, SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_root_access_title,
            R.string.dikciz_settings_row_root_access_subtitle,
            guarded = true,
        ),
        dialogRow(
            SEMANTIC_SETTINGS_TERMUX, SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_termux_title,
            R.string.dikciz_settings_row_termux_subtitle,
            guarded = true,
        ),
        dialogRow(
            "settings:dataSurface", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_data_surface,
            R.string.dikciz_settings_row_data_surface_subtitle,
            guarded = true,
        ),
        dialogRow(
            "settings:item:html-widgets",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_html_widgets,
            R.string.dikciz_settings_row_html_widgets_subtitle,
        ),
        dialogRow(
            "settings:diagnostics", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_diagnostics,
            R.string.dikciz_diagnostics_button,
            R.string.dikciz_settings_diagnostics_subtitle,
        ),
        dialogRow(
            "settings:lifecycle", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_diagnostics,
            R.string.dikciz_settings_row_lifecycle,
            R.string.dikciz_settings_row_lifecycle_subtitle,
        ),
        dialogRow(
            "settings:logging", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_diagnostics,
            R.string.dikciz_settings_logging,
            R.string.dikciz_settings_row_logging_subtitle,
        ),
        SettingsRow(
            id = "settings:item:limits",
            screen = SettingsScreenId.POWER_AUTOMATION,
            section = R.string.dikciz_settings_section_diagnostics,
            title = R.string.dikciz_settings_limits,
            summary = R.string.dikciz_settings_limits_subtitle,
            kind = RowKind.CHOICE,
            guarded = true,
            configKey = "limits",
        ),
        dialogRow(
            "settings:safe-mode", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_reset,
            R.string.dikciz_settings_safe_mode,
            R.string.dikciz_settings_row_safe_mode_subtitle,
            guarded = true,
        ),
        dialogRow(
            "settings:reset", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_reset,
            R.string.dikciz_settings_reset,
            R.string.dikciz_settings_row_reset_subtitle,
            guarded = true,
        ),
        // Dialog-internal rows: registered for ST-5/search,
        // drawn by their dialogs, not by the host.
        dialogRow(
            "settings:reset-confirm", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_reset,
            R.string.dikciz_settings_reset,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:close",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_settings_row_automation_access,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:stop-all",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_stop_all,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:grant-bluetooth",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_grant_bluetooth,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:grant-calendar",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_grant_calendar,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:grant-contacts",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_grant_contacts,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:grant-health-background",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_grant_health_background,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:grant-health-steps",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_grant_health_steps,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:grant-heart-rate-background",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_grant_heart_rate_background,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:grant-heart-rate-sensor",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_grant_heart_rate_sensor,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:grant-location",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_grant_location,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:grant-notifications",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_grant_notifications,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:grant-phone-state",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_grant_phone_state,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:grant-sms",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_grant_sms,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:grant-step-sensor",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_grant_step_sensor,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:open-app-settings",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_open_app_settings,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:open-device-administration",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_settings_row_device_access,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:open-notification-listener",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_open_listener,
            guarded = true,
            rendered = false,
        ),
        dialogRow(
            "settings:automation:open-notification-policy",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_open_notification_policy_access,
            guarded = true,
            rendered = false,
        ),
        familyRow(
            "settings:", SettingsScreenId.ROOT,
            R.string.dikciz_settings_title,
        ),
        familyRow(
            "settings:automation:", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_row_automation_access,
        ),
        familyRow(
            "settings:device-access:", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_row_device_access,
        ),
        dialogRow(
            "settings:device-access:close",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_settings_row_device_access,
            rendered = false,
        ),
        dialogRow(
            "settings:device-access:next",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_settings_row_device_access,
            guarded = true,
            rendered = false,
        ),
        // Automation-only: puts the "next" requirement off,
        // grants nothing, never drawn (DikcizDeviceAccessActivity).
        dialogRow(
            "settings:device-access:skip",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_settings_row_device_access,
            rendered = false,
        ),

        // About (no section heading repeating screen title).
        SettingsRow(
            id = "settings:item:version",
            screen = SettingsScreenId.ABOUT,
            section = null,
            title = R.string.dikciz_settings_row_version,
            kind = RowKind.INFO,
        ),
        SettingsRow(
            id = "settings:item:introduction",
            screen = SettingsScreenId.ABOUT,
            section = null,
            title = R.string.dikciz_settings_introduction,
            summary = R.string.dikciz_settings_introduction_subtitle,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:privacy",
            screen = SettingsScreenId.ABOUT,
            section = null,
            title = R.string.dikciz_settings_privacy,
            summary = R.string.dikciz_settings_privacy_subtitle,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:licenses",
            screen = SettingsScreenId.ABOUT,
            section = null,
            title = R.string.dikciz_settings_licenses,
            summary = R.string.dikciz_settings_licenses_subtitle,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:crash-report",
            screen = SettingsScreenId.ABOUT,
            section = null,
            title = R.string.dikciz_settings_crash_report,
            summary = R.string.dikciz_settings_crash_report_subtitle,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:signing-cert",
            screen = SettingsScreenId.ABOUT,
            section = null,
            title = R.string.dikciz_settings_signing_cert,
            summary = R.string.dikciz_settings_signing_cert_subtitle,
            kind = RowKind.CHOICE,
        ),
    )

    fun of(screen: SettingsScreenId): List<SettingsRow> =
        rows.filter { it.screen == screen }

    fun byId(id: String): SettingsRow? =
        rows.firstOrNull { it.id == id }

    /**
     * Resolve a concrete semantic ID to its row: exact match,
     * else the longest registered prefix family that prefixes
     * it (`settings:grid:columns`, `settings:page:<id>:title`,
     * `settings:appearance:widget`).
     */
    fun resolve(id: String): SettingsRow? {
        byId(id)?.let { return it }
        if (id.startsWith("settings:page:") &&
            id.endsWith(":title")
        ) {
            return byId("settings:page:")
        }
        return rows
            .filter {
                it.id.endsWith(":") && it.id != "settings:" &&
                    id.startsWith(it.id)
            }
            .maxByOrNull { it.id.length }
    }
}

/**
 * Modal gate (P3a review B3): while a dialog is showing
 * over the settings host, host rows are covered — neither
 * listed in the snapshot nor tappable/activatable/
 * revealable. Dialog-internal views (same `settings:` IDs
 * re-registered by the dialog, e.g. `settings:policy`
 * inside the automation dialog) stay reachable. Pure so
 * the rule is unit-testable without Android views.
 */
internal object SettingsModalGate {
    fun isHostRowCovered(
        hostOpen: Boolean,
        dialogShowing: Boolean,
        semanticID: String,
        viewInDialog: Boolean,
    ): Boolean = hostOpen && dialogShowing &&
        semanticID.startsWith("settings:") && !viewInDialog

    /** ST-5 activate/reveal never replace an open dialog. */
    fun mayActivateOrReveal(dialogShowing: Boolean): Boolean =
        !dialogShowing
}

/**
 * IF-09 (P3a review B4): a new row (`settings:item:`)
 * carrying a configKey writes configuration from a tap —
 * switches, gesture choosers, dock count — so automation
 * activation needs config-write authority (owner or the
 * configReplace class), not UI_CONTROL alone. Existing
 * rows keep today's tap authority; real owner touch on
 * device never goes through the automation tap path.
 */
internal fun SettingsRow.requiresConfigAuthority(): Boolean =
    id.startsWith("settings:item:") && configKey != null
