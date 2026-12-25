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
        dialogRow(
            "settings:item:pages", SettingsScreenId.HOME_GRID,
            R.string.dikciz_settings_section_pages,
            R.string.dikciz_settings_row_pages,
            R.string.dikciz_settings_row_pages_subtitle,
        ),
        dialogRow(
            "settings:item:grid", SettingsScreenId.HOME_GRID,
            R.string.dikciz_settings_section_grid,
            R.string.dikciz_settings_row_grid,
            R.string.dikciz_settings_row_grid_subtitle,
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

        // Search and predictions.
        switchRow(
            "settings:top-search-bar",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_search,
            R.string.dikciz_p4_top_search_bar,
            R.string.dikciz_p4_top_search_bar_subtitle,
            "chrome.topSearchBar",
        ),
        SettingsRow(
            id = "settings:item:drawer-layout",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_search,
            title = R.string.dikciz_settings_drawer_layout,
            summary = R.string.dikciz_settings_drawer_layout_subtitle,
            kind = RowKind.CHOICE,
            configKey = "drawer.layout",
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

        SettingsRow(
            id = "settings:item:page-dots",
            screen = SettingsScreenId.HOME_GRID,
            section = R.string.dikciz_settings_section_behaviour,
            title = R.string.dikciz_settings_page_dots,
            summary = R.string.dikciz_settings_page_dots_subtitle,
            kind = RowKind.CHOICE,
            configKey = "chrome.pageIndicatorMode",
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
        switchRow(
            "settings:item:unlock-page",
            SettingsScreenId.HOME_GRID,
            R.string.dikciz_settings_section_behaviour,
            R.string.dikciz_settings_unlock_page,
            R.string.dikciz_settings_unlock_page_subtitle,
            "frecency.unlockPageAutoSelect",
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
        SettingsRow(
            id = "settings:item:usage-access",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_search,
            title = R.string.dikciz_settings_usage_access,
            summary = R.string.dikciz_settings_usage_access_subtitle,
            kind = RowKind.CHOICE,
            guarded = true,
        ),
        // AG-W learning switches (F2, IF-08/IF-09):
        // exactly one row per key, guarded, configKey so
        // automation needs config-write authority.
        switchRow(
            "settings:item:graph-search",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_ranking,
            R.string.dikciz_settings_graph_search,
            R.string.dikciz_settings_graph_search_subtitle,
            "frecency.graphSearchEnabled",
            guarded = true,
        ),
        switchRow(
            "settings:item:query-memory",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_ranking,
            R.string.dikciz_settings_query_prior,
            R.string.dikciz_settings_query_prior_subtitle,
            "frecency.queryPriorEnabled",
            guarded = true,
        ),
        switchRow(
            "settings:item:graph-surfaces",
            SettingsScreenId.SEARCH_PREDICTIONS,
            R.string.dikciz_settings_section_ranking,
            R.string.dikciz_settings_graph_surfaces,
            R.string.dikciz_settings_graph_surfaces_subtitle,
            "frecency.graphSurfacesEnabled",
            guarded = true,
        ),
        SettingsRow(
            id = "settings:item:dynamic-frequent",
            screen = SettingsScreenId.SEARCH_PREDICTIONS,
            section = R.string.dikciz_settings_section_ranking,
            title = R.string.dikciz_settings_dynamic_frequent,
            summary = R.string.dikciz_settings_dynamic_frequent_subtitle,
            kind = RowKind.INFO,
        ),
        screenRow(
            SettingsScreenId.SEARCH_PREDICTIONS,
            SettingsScreenId.LEARNED,
        ),

        // What Frecency learned. Lists are a custom section;
        // these rows are their headings and the reset.
        SettingsRow(
            id = "settings:item:learned-pinned",
            screen = SettingsScreenId.LEARNED,
            section = R.string.dikciz_settings_section_learned,
            title = R.string.dikciz_settings_learned_pinned,
            kind = RowKind.INFO,
        ),
        SettingsRow(
            id = "settings:item:learned-demoted",
            screen = SettingsScreenId.LEARNED,
            section = R.string.dikciz_settings_section_learned,
            title = R.string.dikciz_settings_learned_demoted,
            kind = RowKind.INFO,
        ),
        SettingsRow(
            id = "settings:item:learned-not-learned",
            screen = SettingsScreenId.LEARNED,
            section = R.string.dikciz_settings_section_learned,
            title = R.string.dikciz_settings_learned_not_learned,
            kind = RowKind.INFO,
        ),
        SettingsRow(
            id = "settings:item:reset-learned",
            screen = SettingsScreenId.LEARNED,
            section = R.string.dikciz_settings_section_learned,
            title = R.string.dikciz_settings_reset_learned,
            summary = R.string.dikciz_settings_reset_learned_subtitle,
            kind = RowKind.CHOICE,
            guarded = true,
        ),

        // Appearance.
        dialogRow(
            "settings:themes", SettingsScreenId.APPEARANCE,
            R.string.dikciz_settings_section_appearance,
            R.string.dikciz_settings_themes,
        ),
        dialogRow(
            "settings:item:appearance-mode",
            SettingsScreenId.APPEARANCE,
            R.string.dikciz_settings_section_appearance,
            R.string.dikciz_settings_appearance_mode,
        ),
        dialogRow(
            "settings:item:icon-size",
            SettingsScreenId.APPEARANCE,
            R.string.dikciz_settings_section_appearance,
            R.string.dikciz_settings_icon_size,
        ),
        dialogRow(
            "settings:item:icon-shape",
            SettingsScreenId.APPEARANCE,
            R.string.dikciz_settings_section_appearance,
            R.string.dikciz_settings_icon_shape,
        ),
        switchRow(
            "settings:item:themed-icons",
            SettingsScreenId.APPEARANCE,
            R.string.dikciz_settings_section_appearance,
            R.string.dikciz_settings_themed_icons,
            R.string.dikciz_settings_themed_icons_subtitle,
            "appearance.themedIcons",
        ),
        dialogRow(
            "settings:item:label-lines",
            SettingsScreenId.APPEARANCE,
            R.string.dikciz_settings_section_appearance,
            R.string.dikciz_settings_label_lines,
        ),
        switchRow(
            "settings:item:reduce-motion",
            SettingsScreenId.APPEARANCE,
            R.string.dikciz_settings_section_appearance,
            R.string.dikciz_settings_reduce_motion,
            R.string.dikciz_settings_reduce_motion_subtitle,
            "appearance.reduceMotion",
        ),
        switchRow(
            "settings:item:haptics",
            SettingsScreenId.APPEARANCE,
            R.string.dikciz_settings_section_appearance,
            R.string.dikciz_settings_haptics,
            R.string.dikciz_settings_haptics_subtitle,
            "appearance.haptics",
        ),
        dialogRow(
            "settings:appearance:widget", SettingsScreenId.APPEARANCE,
            R.string.dikciz_settings_section_appearance,
            R.string.dikciz_appearance_widget_default_title,
        ),
        familyRow(
            "settings:appearance:", SettingsScreenId.APPEARANCE,
            R.string.dikciz_settings_screen_appearance,
        ),

        // Gestures and dock.
        dialogRow(
            "settings:dock-mode", SettingsScreenId.GESTURES_DOCK,
            R.string.dikciz_settings_section_dock,
            R.string.dikciz_settings_dock_mode_title,
        ),
        SettingsRow(
            id = "settings:home-return",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_dock,
            title = R.string.dikciz_settings_home_return_title,
            kind = RowKind.CHOICE,
            configKey = "chrome.rememberLastPage",
        ),
        switchRow(
            "settings:dock-show-reasons",
            SettingsScreenId.GESTURES_DOCK,
            R.string.dikciz_settings_section_dock,
            R.string.dikciz_settings_dock_show_reasons,
            R.string.dikciz_settings_dock_show_reasons_subtitle,
            "chrome.dockShowReasons",
        ),

        SettingsRow(
            id = "settings:item:gesture-swipe-up",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_swipe_up,
            kind = RowKind.CHOICE,
            configKey = "gestures.swipeUp",
        ),
        SettingsRow(
            id = "settings:item:gesture-swipe-down",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_swipe_down,
            kind = RowKind.CHOICE,
            configKey = "gestures.swipeDown",
        ),
        SettingsRow(
            id = "settings:item:gesture-swipe-left",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_swipe_left,
            kind = RowKind.CHOICE,
            configKey = "gestures.swipeLeft",
        ),
        SettingsRow(
            id = "settings:item:gesture-swipe-right",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_swipe_right,
            kind = RowKind.CHOICE,
            configKey = "gestures.swipeRight",
        ),
        SettingsRow(
            id = "settings:item:gesture-double-tap",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_double_tap,
            kind = RowKind.CHOICE,
            configKey = "gestures.doubleTapEmpty",
        ),
        SettingsRow(
            id = "settings:item:gesture-long-press",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_long_press,
            kind = RowKind.CHOICE,
            configKey = "gestures.longPressEmpty",
        ),
        SettingsRow(
            id = "settings:item:gesture-two-finger-up",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_two_finger_up,
            kind = RowKind.CHOICE,
            configKey = "gestures.twoFingerSwipeUp",
        ),
        SettingsRow(
            id = "settings:item:gesture-two-finger-down",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_gestures,
            title = R.string.dikciz_settings_gesture_two_finger_down,
            kind = RowKind.CHOICE,
            configKey = "gestures.twoFingerSwipeDown",
        ),
        SettingsRow(
            id = "settings:item:dock-count",
            screen = SettingsScreenId.GESTURES_DOCK,
            section = R.string.dikciz_settings_section_dock,
            title = R.string.dikciz_settings_dock_count,
            kind = RowKind.CHOICE,
            configKey = "chrome.dockCount",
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
            R.string.dikciz_settings_section_apps,
            R.string.dikciz_hidden_apps,
        ),
        dialogRow(
            "settings:archived-apps", SettingsScreenId.APPS,
            R.string.dikciz_settings_section_apps,
            R.string.dikciz_settings_row_archived,
        ),

        // Backup.
        dialogRow(
            "settings:backups", SettingsScreenId.BACKUP,
            R.string.dikciz_settings_section_backup,
            R.string.dikciz_settings_backup,
            R.string.dikciz_settings_backup_subtitle,
            guarded = true,
        ),

        SettingsRow(
            id = "settings:item:undo",
            screen = SettingsScreenId.BACKUP,
            section = R.string.dikciz_settings_section_backup,
            title = R.string.dikciz_settings_undo,
            summary = R.string.dikciz_settings_undo_subtitle,
            kind = RowKind.CHOICE,
            guarded = true,
        ),

        // Power and automation. The automation-access dialog
        // keeps its grant buttons; rows below open the same
        // dialogs its buttons open today.
        dialogRow(
            "settings:automation", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_settings_row_automation_access,
            R.string.dikciz_settings_row_automation_access_subtitle,
            guarded = true,
        ),
        dialogRow(
            "settings:automation:full-access",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_automation_full_access_setup,
            R.string.dikciz_settings_full_access_subtitle,
            guarded = true,
        ),
        dialogRow(
            "settings:item:device-access",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_access,
            R.string.dikciz_settings_row_device_access,
            R.string.dikciz_settings_row_device_access_subtitle,
            guarded = true,
        ),
        dialogRow(
            "settings:automation:remote-auth",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_remote_auth,
            guarded = true,
        ),
        dialogRow(
            "settings:automation:control-ports",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_control_ports,
            guarded = true,
        ),
        dialogRow(
            "settings:automation:tsnet",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_tsnet,
            guarded = true,
        ),
        dialogRow(
            "settings:policy", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_policy,
            guarded = true,
        ),
        dialogRow(
            "settings:bridges", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_bridges,
            guarded = true,
        ),
        dialogRow(
            "settings:privileged", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_privileged,
            guarded = true,
        ),
        dialogRow(
            "settings:dataSurface", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_data_surface,
            guarded = true,
        ),
        dialogRow(
            "settings:item:html-widgets",
            SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_automation,
            R.string.dikciz_settings_row_html_widgets,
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
        ),
        dialogRow(
            "settings:logging", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_diagnostics,
            R.string.dikciz_settings_logging,
        ),
        dialogRow(
            "settings:reset", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_reset,
            R.string.dikciz_settings_reset,
            guarded = true,
        ),
        dialogRow(
            "settings:safe-mode", SettingsScreenId.POWER_AUTOMATION,
            R.string.dikciz_settings_section_reset,
            R.string.dikciz_settings_safe_mode,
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

        // About.
        SettingsRow(
            id = "settings:item:version",
            screen = SettingsScreenId.ABOUT,
            section = R.string.dikciz_settings_section_about,
            title = R.string.dikciz_settings_row_version,
            kind = RowKind.INFO,
        ),
        SettingsRow(
            id = "settings:item:signing-cert",
            screen = SettingsScreenId.ABOUT,
            section = R.string.dikciz_settings_section_about,
            title = R.string.dikciz_settings_signing_cert,
            summary = R.string.dikciz_settings_signing_cert_subtitle,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:privacy",
            screen = SettingsScreenId.ABOUT,
            section = R.string.dikciz_settings_section_about,
            title = R.string.dikciz_settings_privacy,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:licenses",
            screen = SettingsScreenId.ABOUT,
            section = R.string.dikciz_settings_section_about,
            title = R.string.dikciz_settings_licenses,
            kind = RowKind.CHOICE,
        ),
        SettingsRow(
            id = "settings:item:crash-report",
            screen = SettingsScreenId.ABOUT,
            section = R.string.dikciz_settings_section_about,
            title = R.string.dikciz_settings_crash_report,
            summary = R.string.dikciz_settings_crash_report_subtitle,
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
