package org.fossify.home.dikciz

import java.io.File
import java.nio.charset.StandardCharsets
import org.json.JSONObject

/**
 * DW-1 (drawer overhaul): pure, reversible migration of the
 * removed Categories widget.
 *
 * A placed `"type": "categories"` widget (and the long-removed
 * `scriptDashboard`) parses to [ParsedWidgetResult.DroppedLegacy]
 * instead of a placed widget. Parsing is 100% pure: no mutable
 * counters, no disk writes, safe under concurrent or nested
 * preview/probe calls. Callers collect the dropped records into
 * an immutable [LegacyWidgetMigration] and decide what the
 * migration means for their surface:
 *
 * - config load archives the raw widget JSON and persists the
 *   pruned tree once (suppressed while quarantined or staged);
 * - backup preview only reports the count, restore archives
 *   before the staged tree is applied;
 * - `configReplace` archives and reports the count.
 *
 * `launcher.categories` itself is never touched by the
 * migration: the subtree is preserved verbatim. An enabled
 * migrated widget turns grouped drawer browsing on when the
 * owner never chose a browse mode, so the categories the
 * widget showed stay one swipe away in the app drawer.
 */

/** One legacy widget dropped by the pure parser, raw JSON intact. */
internal data class DroppedLegacyWidget(
    val type: String,
    val widgetId: String,
    val pageId: String,
    val enabled: Boolean,
    val rawJson: String,
)

/** Immutable result of parsing one widget document. */
internal sealed interface ParsedWidgetResult {
    data class Loaded(val widget: HomeWidget) : ParsedWidgetResult

    data class DroppedLegacy(
        val legacy: DroppedLegacyWidget,
    ) : ParsedWidgetResult
}

/**
 * Immutable migration record for one parse. Only categories
 * widgets are collected: they are the ones with a reversible
 * archive and a user-visible count. `scriptDashboard` copies
 * keep dropping silently, as they have since 0.97.0.
 */
internal data class LegacyWidgetMigration(
    val droppedCategories: List<DroppedLegacyWidget> = emptyList(),
) {
    val isEmpty: Boolean
        get() = droppedCategories.isEmpty()

    val migratedCategoriesWidgets: Int
        get() = droppedCategories.size

    operator fun plus(
        other: LegacyWidgetMigration,
    ): LegacyWidgetMigration = LegacyWidgetMigration(
        droppedCategories + other.droppedCategories,
    )

    companion object {
        val EMPTY = LegacyWidgetMigration()
    }
}

/** A parsed configuration plus the migration its parse produced. */
internal data class ConfigLoadResult(
    val configuration: HomeConfiguration,
    val migration: LegacyWidgetMigration = LegacyWidgetMigration.EMPTY,
)

internal object DikcizCategoriesWidgetMigration {
    const val CATEGORIES_WIDGET_TYPE = "categories"

    /** Answer field reporting how many widgets a surface migrated. */
    const val MIGRATED_COUNT_KEY = "migratedCategoriesWidgets"

    /** Clear refusal for automation still asking to place one. */
    const val REMOVED_MESSAGE =
        "The categories widget was removed; use the app drawer " +
            "(grouped browsing) and frecency_categories_list / " +
            "frecency_category_manage instead"

    /** Clear refusal for the widget's own patch fields. */
    const val REMOVED_FIELD_MESSAGE =
        "topCount and showSearch belonged to the removed " +
            "categories widget; use the app drawer (grouped " +
            "browsing) and frecency_categories_list / " +
            "frecency_category_manage instead"

    // Registered in private-store-fates-v1.json as fate OUT:
    // the archive is a local safety copy, never exported.
    const val MIGRATIONS_DIRECTORY_NAME = "migrations"
    const val REMOVED_DIRECTORY_NAME = "removed-categories-widgets"

    /**
     * Pure migration transform: host pages and the
     * `launcher.categories` subtree are preserved untouched;
     * grouped browsing is enabled only when an enabled widget
     * migrated and no browse mode was ever chosen.
     */
    fun applyMigration(
        configuration: HomeConfiguration,
        migration: LegacyWidgetMigration,
    ): HomeConfiguration {
        if (migration.isEmpty ||
            configuration.categoryOrganization.drawerBrowseMode != null ||
            migration.droppedCategories.none { it.enabled }
        ) {
            return configuration
        }
        return configuration.copy(
            categoryOrganization = configuration.categoryOrganization.copy(
                drawerBrowseMode = DrawerBrowseMode.Grouped,
            ),
        )
    }

    /**
     * Atomically archive each dropped widget's raw JSON to
     * `filesDir/migrations/removed-categories-widgets/`
     * before the pruned tree is persisted, so placement,
     * cell, style, topCount and showSearch are never
     * irreversibly destroyed. Best-effort and fail-safe: a
     * failed archive never blocks loading the home, matching
     * the quarantine archive's disposition. Content-deduped:
     * a widget whose canonical JSON is already archived is
     * not written again, so the explicit load/configReplace
     * archive and the save/prune choke point (review B1)
     * cannot double up. Returns the files actually written.
     */
    fun archiveDroppedWidgets(
        appPrivateFilesDir: File,
        migration: LegacyWidgetMigration,
        nowEpochMilliseconds: Long = System.currentTimeMillis(),
    ): List<File> {
        if (migration.isEmpty) return emptyList()
        val directory = File(
            File(appPrivateFilesDir, MIGRATIONS_DIRECTORY_NAME),
            REMOVED_DIRECTORY_NAME,
        )
        val alreadyArchived = directory.listFiles().orEmpty()
            .filter { it.isFile }
            .mapNotNull { file ->
                runCatching {
                    archiveKey(file.readText(StandardCharsets.UTF_8))
                }.getOrNull()
            }
            .toMutableSet()
        return migration.droppedCategories.mapNotNull { dropped ->
            // detekt: boundary - archive is best-effort; a failed
            // write must never block the migration load
            runCatching {
                if (!alreadyArchived.add(archiveKey(dropped.rawJson))) {
                    return@runCatching null
                }
                if (!directory.isDirectory && !directory.mkdirs()) {
                    return@runCatching null
                }
                val base = "$nowEpochMilliseconds-" +
                    "${safeNamePart(dropped.pageId)}-" +
                    safeNamePart(dropped.widgetId)
                var target = File(directory, "$base.json")
                var suffix = 1
                while (target.exists()) {
                    target = File(directory, "$base-${suffix++}.json")
                }
                DikcizAtomicFiles.write(
                    target,
                    dropped.rawJson.toByteArray(StandardCharsets.UTF_8),
                )
                target
            }.getOrNull()
        }
    }

    /** Canonical dedupe key; damaged JSON keys on its raw text. */
    private fun archiveKey(rawJson: String): String =
        runCatching {
            DikcizCanonicalJson.canonicalize(JSONObject(rawJson))
        }.getOrDefault(rawJson)

    private fun safeNamePart(value: String): String =
        value.replace(Regex("[^A-Za-z0-9_.-]"), "-")
            .take(MAXIMUM_NAME_PART_CHARACTERS)
            .ifEmpty { "unknown" }

    private const val MAXIMUM_NAME_PART_CHARACTERS = 64
}
