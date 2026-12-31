package org.fossify.home.dikciz

import androidx.annotation.StringRes
import org.fossify.home.R
import org.json.JSONArray

/**
 * Smart features on by default (D29-8, plan 3.1-3.2).
 *
 * The data-class and codec defaults do not change: a
 * changed default would silently switch features on
 * for every old config, backup and undo entry, because
 * config omits values equal to the default. Instead
 * this pure function writes explicit values for one
 * audience, passed explicitly by the caller and never
 * inferred from the config:
 *
 * - Fresh: the starter and Reset Home.
 * - Existing: the one-time migration. Ambiguous
 *   off/never-set values flip once and are listed in
 *   the notice; a stored false on a default-on switch
 *   can only be the owner's choice and is left.
 * - TurnOnAll: the Settings row, after confirmation.
 *
 * Undo is a targeted [revert], not journal undo, so it
 * never rolls back unrelated edits made since.
 */
internal object DikcizSmartDefaults {
    const val VERSION = 1

    enum class Audience { Fresh, Existing, TurnOnAll }

    /**
     * [previous] is a Boolean, a short enum name, null,
     * or (frequent.ranking) a JSON array of the widget
     * ids this apply changed, so revert touches exactly
     * those widgets and no owner-set Dynamic ranking.
     */
    data class Change(
        val id: String,
        @StringRes val label: Int,
        val previous: Any?,
    )

    data class Result(
        val configuration: HomeConfiguration,
        val changes: List<Change>,
    )

    /**
     * Every classified row, including Leave/Never rows.
     * SmartDefaultsCoverageTest reflects over the
     * configuration classes and fails if a switch has
     * no row here, so a future switch is classified on
     * purpose.
     */
    val classifiedIds: Set<String> = setOf(
        "drawer.openKeyboard",
        "drawer.showSuggestions",
        "drawer.searchHidden",
        "frecency.graphSearchEnabled",
        "frecency.graphSurfacesEnabled",
        "frecency.queryPriorEnabled",
        "frecency.chargingContext",
        "frecency.bluetoothContext",
        "frecency.calendarChip",
        "frecency.catalogAliasesEnabled",
        "frecency.newInstallBoostEnabled",
        "frecency.suggestionsEnabled",
        "frecency.dockVariableSlotEnabled",
        "frecency.negativeSignals",
        "frecency.coldStartGrace",
        "frecency.seasonalReactivation",
        "frecency.providerConditionalRanking",
        "frecency.unlockPageAutoSelect",
        "frequent.ranking",
        "drawerOrganization.categoryPresentation",
        "drawerOrganization.taxonomyAxis",
        "drawerOrganization.autoCategorizeNewApps",
        "knownApps.autoFile",
        "embeddingStudent.suggestions",
        "drawerOrganization.sectionCollapseMode",
        "drawerOrganization.withinCategorySort",
        "drawerOrganization.categoryOrder",
        "drawerOrganization.gestureFilterMode",
        "categoryOrganization.drawerBrowseMode",
        // D30-1 owner preference: classified Leave, never flipped.
        "drawerNavigation.backBehavior",
    )

    fun apply(
        base: HomeConfiguration,
        audience: Audience,
    ): Result {
        val changes = mutableListOf<Change>()
        var config = base
        fun bool(
            id: String,
            @StringRes label: Int,
            current: Boolean,
            audiences: Set<Audience>,
            set: (HomeConfiguration, Boolean) -> HomeConfiguration,
        ) {
            if (audience in audiences && !current) {
                changes += Change(id, label, false)
                config = set(config, true)
            }
        }
        val all = Audience.entries.toSet()
        val freshAndTurnOn = setOf(
            Audience.Fresh, Audience.TurnOnAll,
        )
        // Keyboard first: first line of the notice.
        bool(
            "drawer.openKeyboard",
            R.string.dikciz_smart_notice_keyboard,
            config.drawer.openKeyboard, all,
        ) { c, v -> c.copy(drawer = c.drawer.copy(openKeyboard = v)) }
        bool(
            "frecency.graphSearchEnabled",
            R.string.dikciz_smart_change_graph_search,
            config.frecency.graphSearchEnabled, all,
        ) { c, v ->
            c.copy(frecency = c.frecency.copy(graphSearchEnabled = v))
        }
        bool(
            "frecency.graphSurfacesEnabled",
            R.string.dikciz_smart_change_graph_surfaces,
            config.frecency.graphSurfacesEnabled, all,
        ) { c, v ->
            c.copy(frecency = c.frecency.copy(graphSurfacesEnabled = v))
        }
        bool(
            "frecency.queryPriorEnabled",
            R.string.dikciz_smart_change_query_prior,
            config.frecency.queryPriorEnabled, all,
        ) { c, v ->
            c.copy(frecency = c.frecency.copy(queryPriorEnabled = v))
        }
        bool(
            "frecency.chargingContext",
            R.string.dikciz_smart_change_charging,
            config.frecency.chargingContext, all,
        ) { c, v ->
            c.copy(frecency = c.frecency.copy(chargingContext = v))
        }
        // Turning this on prompts for nothing: without
        // the Bluetooth permission the signal is absent.
        bool(
            "frecency.bluetoothContext",
            R.string.dikciz_smart_change_bluetooth,
            config.frecency.bluetoothContext, all,
        ) { c, v ->
            c.copy(frecency = c.frecency.copy(bluetoothContext = v))
        }
        bool(
            "frecency.calendarChip",
            R.string.dikciz_smart_change_calendar,
            config.frecency.calendarChip, all,
        ) { c, v ->
            c.copy(frecency = c.frecency.copy(calendarChip = v))
        }
        bool(
            "frecency.catalogAliasesEnabled",
            R.string.dikciz_smart_change_aliases,
            config.frecency.catalogAliasesEnabled, all,
        ) { c, v ->
            c.copy(
                frecency = c.frecency.copy(
                    catalogAliasesEnabled = v,
                ),
            )
        }
        // Default-on switches: a stored false is the
        // owner's choice for Existing; Fresh/TurnOnAll set.
        bool(
            "frecency.newInstallBoostEnabled",
            R.string.dikciz_smart_change_new_install,
            config.frecency.newInstallBoostEnabled, freshAndTurnOn,
        ) { c, v ->
            c.copy(
                frecency = c.frecency.copy(
                    newInstallBoostEnabled = v,
                ),
            )
        }
        bool(
            "frecency.suggestionsEnabled",
            R.string.dikciz_smart_change_suggestions,
            config.frecency.suggestionsEnabled, freshAndTurnOn,
        ) { c, v ->
            c.copy(frecency = c.frecency.copy(suggestionsEnabled = v))
        }
        bool(
            "frecency.dockVariableSlotEnabled",
            R.string.dikciz_smart_change_dock_slot,
            config.frecency.dockVariableSlotEnabled, freshAndTurnOn,
        ) { c, v ->
            c.copy(
                frecency = c.frecency.copy(
                    dockVariableSlotEnabled = v,
                ),
            )
        }
        bool(
            "frecency.negativeSignals",
            R.string.dikciz_smart_change_negative,
            config.frecency.negativeSignals, freshAndTurnOn,
        ) { c, v ->
            c.copy(frecency = c.frecency.copy(negativeSignals = v))
        }
        bool(
            "frecency.coldStartGrace",
            R.string.dikciz_smart_change_cold_start,
            config.frecency.coldStartGrace, freshAndTurnOn,
        ) { c, v ->
            c.copy(frecency = c.frecency.copy(coldStartGrace = v))
        }
        bool(
            "frecency.seasonalReactivation",
            R.string.dikciz_smart_change_seasonal,
            config.frecency.seasonalReactivation, freshAndTurnOn,
        ) { c, v ->
            c.copy(
                frecency = c.frecency.copy(
                    seasonalReactivation = v,
                ),
            )
        }
        bool(
            "frecency.providerConditionalRanking",
            R.string.dikciz_smart_change_provider_ranking,
            config.frecency.providerConditionalRanking,
            freshAndTurnOn,
        ) { c, v ->
            c.copy(
                frecency = c.frecency.copy(
                    providerConditionalRanking = v,
                ),
            )
        }
        // Native Frequent ranking: dynamic if unset,
        // every audience; a set value is kept.
        val frequent = config.pages.flatMap { it.widgets }
            .filterIsInstance<SuggestionsHomeWidget>()
        if (frequent.any { it.ranking == null }) {
            changes += Change(
                "frequent.ranking",
                R.string.dikciz_smart_change_frequent_ranking,
                JSONArray(
                    frequent.filter { it.ranking == null }
                        .map { it.id },
                ).toString(),
            )
            config = config.copy(
                pages = config.pages.map { page ->
                    page.copy(
                        widgets = page.widgets.map { widget ->
                            if (widget is SuggestionsHomeWidget &&
                                widget.ranking == null
                            ) {
                                widget.copy(
                                    ranking =
                                        DikcizSuggestionsRanking
                                            .Dynamic,
                                )
                            } else {
                                widget
                            }
                        },
                    )
                },
            )
        }
        val org = config.drawerOrganization
        val categoryCount = config.categories.categories.size
        when (audience) {
            Audience.Existing -> {
                if (org.withinCategorySort == null) {
                    changes += Change(
                        "drawerOrganization.withinCategorySort",
                        R.string.dikciz_smart_change_within_sort,
                        null,
                    )
                    config = config.copy(
                        drawerOrganization = config
                            .drawerOrganization.copy(
                                withinCategorySort =
                                    DrawerAppSortMode.Smart,
                            ),
                    )
                }
                if (org.autoCategorizeNewApps == null &&
                    categoryCount >= 2
                ) {
                    changes += Change(
                        "drawerOrganization.autoCategorizeNewApps",
                        R.string
                            .dikciz_smart_change_auto_categorize,
                        null,
                    )
                    config = config.copy(
                        drawerOrganization = config
                            .drawerOrganization.copy(
                                autoCategorizeNewApps = true,
                            ),
                    )
                }
                // Category order and grouped browsing are
                // offered in the notice, not done here.
            }
            Audience.Fresh, Audience.TurnOnAll -> {
                if (org.withinCategorySort !=
                    DrawerAppSortMode.Smart
                ) {
                    changes += Change(
                        "drawerOrganization.withinCategorySort",
                        R.string.dikciz_smart_change_within_sort,
                        org.withinCategorySort?.persistedValue,
                    )
                    config = config.copy(
                        drawerOrganization = config
                            .drawerOrganization.copy(
                                withinCategorySort =
                                    DrawerAppSortMode.Smart,
                            ),
                    )
                }
                if (org.autoCategorizeNewApps != true) {
                    changes += Change(
                        "drawerOrganization.autoCategorizeNewApps",
                        R.string
                            .dikciz_smart_change_auto_categorize,
                        org.autoCategorizeNewApps,
                    )
                    config = config.copy(
                        drawerOrganization = config
                            .drawerOrganization.copy(
                                autoCategorizeNewApps = true,
                            ),
                    )
                }
                if (audience == Audience.TurnOnAll &&
                    config.knownApps.autoFile == false
                ) {
                    changes += Change(
                        "knownApps.autoFile",
                        R.string
                            .dikciz_smart_change_known_apps,
                        false,
                    )
                    config = config.copy(
                        knownApps = config.knownApps.copy(
                            autoFile = true,
                        ),
                    )
                }
                if (audience == Audience.TurnOnAll &&
                    config.embeddingStudent.suggestions == false
                ) {
                    changes += Change(
                        "embeddingStudent.suggestions",
                        R.string
                            .dikciz_smart_change_student,
                        false,
                    )
                    config = config.copy(
                        embeddingStudent = config
                            .embeddingStudent.copy(
                                suggestions = true,
                            ),
                    )
                }
                if (org.categoryOrder !=
                    DrawerCategoryOrderMode.Smart
                ) {
                    changes += Change(
                        "drawerOrganization.categoryOrder",
                        R.string.dikciz_smart_change_category_order,
                        org.categoryOrder?.persistedValue,
                    )
                    config = config.copy(
                        drawerOrganization = config
                            .drawerOrganization.copy(
                                categoryOrder =
                                    DrawerCategoryOrderMode.Smart,
                            ),
                    )
                }
                val browse = config.categoryOrganization
                    .drawerBrowseMode
                if (browse != DrawerBrowseMode.Grouped &&
                    (audience == Audience.Fresh ||
                        categoryCount >= 2)
                ) {
                    changes += Change(
                        "categoryOrganization.drawerBrowseMode",
                        R.string.dikciz_smart_change_grouped,
                        browse?.persistedValue,
                    )
                    config = config.copy(
                        categoryOrganization = config
                            .categoryOrganization.copy(
                                drawerBrowseMode =
                                    DrawerBrowseMode.Grouped,
                            ),
                    )
                }
            }
        }
        // Never rows, by design: taxonomyAxis (would
        // refile the owner's apps), unlockPageAutoSelect,
        // showSuggestions, searchHidden, notification
        // dots, providers, bridges and privileged gates.
        return Result(config, changes)
    }

    /**
     * Put back [Change.previous] for each id that still
     * holds the value [apply] wrote. A value the owner
     * changed since is left alone; unrelated edits are
     * kept. One journaled edit at the call site.
     */
    fun revert(
        base: HomeConfiguration,
        changes: List<Change>,
    ): HomeConfiguration {
        var config = base
        for (change in changes) {
            config = revertOne(config, change)
        }
        return config
    }

    private fun revertOne(
        config: HomeConfiguration,
        change: Change,
    ): HomeConfiguration {
        val previous = change.previous
        fun bool(
            current: Boolean,
            set: (HomeConfiguration, Boolean) -> HomeConfiguration,
        ): HomeConfiguration =
            if (current && previous is Boolean) {
                set(config, previous)
            } else {
                config
            }
        return when (change.id) {
            "drawer.openKeyboard" -> bool(
                config.drawer.openKeyboard,
            ) { c, v ->
                c.copy(drawer = c.drawer.copy(openKeyboard = v))
            }
            "frecency.graphSearchEnabled" -> bool(
                config.frecency.graphSearchEnabled,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(
                        graphSearchEnabled = v,
                    ),
                )
            }
            "frecency.graphSurfacesEnabled" -> bool(
                config.frecency.graphSurfacesEnabled,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(
                        graphSurfacesEnabled = v,
                    ),
                )
            }
            "frecency.queryPriorEnabled" -> bool(
                config.frecency.queryPriorEnabled,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(
                        queryPriorEnabled = v,
                    ),
                )
            }
            "frecency.chargingContext" -> bool(
                config.frecency.chargingContext,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(chargingContext = v),
                )
            }
            "frecency.bluetoothContext" -> bool(
                config.frecency.bluetoothContext,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(bluetoothContext = v),
                )
            }
            "frecency.calendarChip" -> bool(
                config.frecency.calendarChip,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(calendarChip = v),
                )
            }
            "frecency.catalogAliasesEnabled" -> bool(
                config.frecency.catalogAliasesEnabled,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(
                        catalogAliasesEnabled = v,
                    ),
                )
            }
            "frecency.newInstallBoostEnabled" -> bool(
                config.frecency.newInstallBoostEnabled,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(
                        newInstallBoostEnabled = v,
                    ),
                )
            }
            "frecency.suggestionsEnabled" -> bool(
                config.frecency.suggestionsEnabled,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(
                        suggestionsEnabled = v,
                    ),
                )
            }
            "frecency.dockVariableSlotEnabled" -> bool(
                config.frecency.dockVariableSlotEnabled,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(
                        dockVariableSlotEnabled = v,
                    ),
                )
            }
            "frecency.negativeSignals" -> bool(
                config.frecency.negativeSignals,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(negativeSignals = v),
                )
            }
            "frecency.coldStartGrace" -> bool(
                config.frecency.coldStartGrace,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(coldStartGrace = v),
                )
            }
            "frecency.seasonalReactivation" -> bool(
                config.frecency.seasonalReactivation,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(
                        seasonalReactivation = v,
                    ),
                )
            }
            "frecency.providerConditionalRanking" -> bool(
                config.frecency.providerConditionalRanking,
            ) { c, v ->
                c.copy(
                    frecency = c.frecency.copy(
                        providerConditionalRanking = v,
                    ),
                )
            }
            "frequent.ranking" -> {
                // Only the widgets apply changed (ids in
                // previous). A null previous is the
                // pre-review stamp shape: it recorded no
                // ids, so it keeps the old all-Dynamic
                // revert. Anything unparseable is a no-op,
                // never a guess at owner values.
                val ids: Set<String>? = when (previous) {
                    null -> null
                    is String -> runCatching {
                        val array = JSONArray(previous)
                        (0 until array.length())
                            .map { array.getString(it) }
                            .toSet()
                    }.getOrNull()
                    else -> null
                }
                if (previous != null && ids == null) {
                    config
                } else {
                    config.copy(
                        pages = config.pages.map { page ->
                            page.copy(
                                widgets = page.widgets.map {
                                    widget ->
                                    if (widget is
                                        SuggestionsHomeWidget &&
                                        widget.ranking ==
                                        DikcizSuggestionsRanking
                                            .Dynamic &&
                                        (ids == null ||
                                            widget.id in ids)
                                    ) {
                                        widget.copy(ranking = null)
                                    } else {
                                        widget
                                    }
                                },
                            )
                        },
                    )
                }
            }
            "drawerOrganization.withinCategorySort" -> {
                // An invalid previous is a forged stamp:
                // no-op, never unset the owner's value.
                if (config.drawerOrganization
                        .withinCategorySort ==
                    DrawerAppSortMode.Smart &&
                    (previous == null ||
                        (previous is String &&
                            DrawerAppSortMode
                                .fromPersistedValue(previous) !=
                            null))
                ) {
                    config.copy(
                        drawerOrganization = config
                            .drawerOrganization.copy(
                                withinCategorySort =
                                    (previous as? String)?.let {
                                        DrawerAppSortMode
                                            .fromPersistedValue(it)
                                    },
                            ),
                    )
                } else {
                    config
                }
            }
            "drawerOrganization.autoCategorizeNewApps" -> {
                if (config.drawerOrganization
                        .autoCategorizeNewApps == true &&
                    (previous == null || previous is Boolean)
                ) {
                    config.copy(
                        drawerOrganization = config
                            .drawerOrganization.copy(
                                autoCategorizeNewApps =
                                    previous as? Boolean,
                            ),
                    )
                } else {
                    config
                }
            }
            "knownApps.autoFile" -> {
                if (config.knownApps.autoFile == true &&
                    previous == false
                ) {
                    config.copy(
                        knownApps = config.knownApps.copy(
                            autoFile = false,
                        ),
                    )
                } else {
                    config
                }
            }
            "embeddingStudent.suggestions" -> {
                if (config.embeddingStudent.suggestions == true &&
                    previous == false
                ) {
                    config.copy(
                        embeddingStudent = config
                            .embeddingStudent.copy(
                                suggestions = false,
                            ),
                    )
                } else {
                    config
                }
            }
            "drawerOrganization.categoryOrder" -> {
                if (config.drawerOrganization.categoryOrder ==
                    DrawerCategoryOrderMode.Smart &&
                    (previous == null ||
                        (previous is String &&
                            DrawerCategoryOrderMode
                                .fromPersistedValue(previous) !=
                            null))
                ) {
                    config.copy(
                        drawerOrganization = config
                            .drawerOrganization.copy(
                                categoryOrder =
                                    (previous as? String)?.let {
                                        DrawerCategoryOrderMode
                                            .fromPersistedValue(it)
                                    },
                            ),
                    )
                } else {
                    config
                }
            }
            "categoryOrganization.drawerBrowseMode" -> {
                if (config.categoryOrganization
                        .drawerBrowseMode ==
                    DrawerBrowseMode.Grouped &&
                    (previous == null ||
                        (previous is String &&
                            DrawerBrowseMode
                                .fromPersistedValue(previous) !=
                            null))
                ) {
                    config.copy(
                        categoryOrganization = config
                            .categoryOrganization.copy(
                                drawerBrowseMode =
                                    (previous as? String)?.let {
                                        DrawerBrowseMode
                                            .fromPersistedValue(it)
                                    },
                            ),
                    )
                } else {
                    config
                }
            }
            else -> config
        }
    }

    /** Label resource for a change id, for notice rebuild. */
    @StringRes
    fun labelFor(id: String): Int = when (id) {
        "drawer.openKeyboard" ->
            R.string.dikciz_smart_notice_keyboard
        "frecency.graphSearchEnabled" ->
            R.string.dikciz_smart_change_graph_search
        "frecency.graphSurfacesEnabled" ->
            R.string.dikciz_smart_change_graph_surfaces
        "frecency.queryPriorEnabled" ->
            R.string.dikciz_smart_change_query_prior
        "frecency.chargingContext" ->
            R.string.dikciz_smart_change_charging
        "frecency.bluetoothContext" ->
            R.string.dikciz_smart_change_bluetooth
        "frecency.calendarChip" ->
            R.string.dikciz_smart_change_calendar
        "frecency.catalogAliasesEnabled" ->
            R.string.dikciz_smart_change_aliases
        "frecency.newInstallBoostEnabled" ->
            R.string.dikciz_smart_change_new_install
        "frecency.suggestionsEnabled" ->
            R.string.dikciz_smart_change_suggestions
        "frecency.dockVariableSlotEnabled" ->
            R.string.dikciz_smart_change_dock_slot
        "frecency.negativeSignals" ->
            R.string.dikciz_smart_change_negative
        "frecency.coldStartGrace" ->
            R.string.dikciz_smart_change_cold_start
        "frecency.seasonalReactivation" ->
            R.string.dikciz_smart_change_seasonal
        "frecency.providerConditionalRanking" ->
            R.string.dikciz_smart_change_provider_ranking
        "frequent.ranking" ->
            R.string.dikciz_smart_change_frequent_ranking
        "drawerOrganization.withinCategorySort" ->
            R.string.dikciz_smart_change_within_sort
        "drawerOrganization.autoCategorizeNewApps" ->
            R.string.dikciz_smart_change_auto_categorize
        "knownApps.autoFile" ->
            R.string.dikciz_smart_change_known_apps
        "embeddingStudent.suggestions" ->
            R.string.dikciz_smart_change_student
        "drawerOrganization.categoryOrder" ->
            R.string.dikciz_smart_change_category_order
        "categoryOrganization.drawerBrowseMode" ->
            R.string.dikciz_smart_change_grouped
        else -> R.string.dikciz_smart_notice_title
    }
}
