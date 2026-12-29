package org.fossify.home.dikciz

import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import org.fossify.home.R

/**
 * P4-T3 starter for fresh installs (NEXT-QUEUE-V3
 * section 9.1) and first-day suggestions (section 9.2).
 *
 * Fresh only: [applyFreshStarter] runs on the bundled
 * configuration exactly when no saved configuration
 * exists yet (first seed, or the walkthrough's
 * conditional WriteStarter). An existing configuration —
 * customised or a pristine older starter — is never
 * transformed, reconciled into this shape, or otherwise
 * touched by this unit.
 *
 * Values: dock mode/count stay the defaults (recents, 8)
 * and are not set here; one native Suggestions widget in
 * Shape A grid layout, 4 columns, why-labels shown; no
 * Shizuku/Termux tiles. D29-8: smart features start on
 * (Fresh audience) with an applied, notice-done stamp,
 * so the one-time migration never runs on a new Home.
 */
internal object DikcizStarter {
    const val FREQUENT_WIDGET_ID = "frequent"

    /** The grouping of a new Home unless the owner picked another. */
    val DEFAULT_TAXONOMY = DikcizTaxonomyAxis.Purpose

    fun applyFreshStarter(
        base: HomeConfiguration,
    ): HomeConfiguration {
        val grid = base.nativeGrid
        val rowSpan = minOf(3, grid.rows)
        val frequent = SuggestionsHomeWidget(
            id = FREQUENT_WIDGET_ID,
            title = "Frequent",
            enabled = true,
            cell = DikcizGridRectangle(
                column = 0,
                // PL-5.10: start Home grid filled from the bottom (thumb zone).
                row = (grid.rows - rowSpan).coerceAtLeast(0),
                columnSpan = grid.columns,
                rowSpan = rowSpan,
            ),
            showWhyLabels = true,
            columns = 4,
            layoutMode = DikcizSuggestionsLayoutMode.Grid,
        )
        val starter = base.copy(
            pages = base.pages.map { page ->
                if (page.id == base.homePageID) {
                    page.copy(widgets = listOf(frequent))
                } else {
                    page
                }
            },
            chrome = base.chrome.copy(
                chromeShortcuts =
                    base.chrome.chromeShortcuts.filterNot {
                        it.toggle ==
                            DikcizDockToggle.Shizuku ||
                            it.toggle ==
                            DikcizDockToggle.Termux
                    },
                bridgeTogglesSeeded = true,
            ),
        )
        val smart = DikcizSmartDefaults.apply(
            applyTaxonomy(starter, DEFAULT_TAXONOMY),
            DikcizSmartDefaults.Audience.Fresh,
        ).configuration
        return DikcizSmartDefaultsMigration.withStamp(
            smart,
            DikcizSmartDefaultsStamp(
                version = DikcizSmartDefaults.VERSION,
                state = DikcizSmartDefaultsStamp.State.Applied,
                noticePending = false,
                changes = emptyMap(),
            ),
        )
    }

    /**
     * DW-8: how a new Home groups its app list. Only ever
     * applied to a starter that is about to be written for
     * the first time (or by Reset Home): existing configs
     * have no `drawerOrganization` and keep their A–Z list
     * and custom order.
     *
     * [DikcizTaxonomyAxis.None] is a flat A–Z list with no
     * categories and no auto-categorising. Any other axis
     * groups the list once two categories hold apps.
     */
    fun applyTaxonomy(
        base: HomeConfiguration,
        axis: DikcizTaxonomyAxis,
    ): HomeConfiguration {
        val grouped = axis != DikcizTaxonomyAxis.None
        return base.copy(
            categoryOrganization = base.categoryOrganization.copy(
                drawerBrowseMode = if (grouped) {
                    DrawerBrowseMode.Grouped
                } else {
                    DrawerBrowseMode.Alphabetical
                },
            ),
            drawerOrganization = base.drawerOrganization.copy(
                taxonomyAxis = axis,
                autoCategorizeNewApps = grouped,
                categoryPresentation = DrawerCategoryPresentation.Sections,
                sectionCollapseMode = DrawerSectionCollapseMode.Remember,
                withinCategorySort = DrawerAppSortMode.Smart,
                categoryOrder = DrawerCategoryOrderMode.Smart,
                gestureFilterMode = DrawerGestureFilterMode.Filter,
            ),
        )
    }
}

/**
 * First-day picks (section 9.2): everyday apps that are
 * really installed, in a fixed priority order, labelled
 * "Suggested" by the caller. Pure selection over the
 * caller's resolved candidates; the result is computed
 * for display only and is never saved as pins, never
 * written to config or backup, and never fed to learning.
 */
internal object DikcizFirstDay {
    data class Candidate(
        val component: String,
        val packageName: String,
        val label: String,
    )

    fun picks(
        candidates: List<Candidate>,
        blocked: Set<String>,
        limit: Int,
    ): List<Candidate> {
        if (limit <= 0) return emptyList()
        val seen = mutableSetOf<String>()
        return candidates.filter { candidate ->
            candidate.packageName !in blocked &&
                seen.add(candidate.packageName)
        }.take(limit)
    }

    /** Well-known fallbacks when an intent has no handler. */
    val FALLBACK_PACKAGES = listOf(
        "com.google.android.dialer",
        "com.google.android.apps.messaging",
        "com.android.chrome",
        "com.google.android.GoogleCamera",
        "com.google.android.apps.maps",
        "com.google.android.deskclock",
        "com.google.android.apps.photos",
        "com.google.android.gm",
        "com.android.settings",
        "com.google.android.calendar",
        "com.google.android.apps.docs",
        "com.android.vending",
    )
}

/**
 * Resolve first-day entries for an empty grid widget.
 * Everyday roles first (phone, messages, browser,
 * camera, maps, clock, photos, mail, settings), then
 * well-known installed fallbacks. Only really-installed
 * launchable apps appear.
 */
internal fun DikcizHomeActivity.firstDaySuggestionEntries(
    widget: SuggestionsHomeWidget,
    capacity: Int,
    blocked: Set<String>,
): List<DikcizSuggestionStripView.Entry> {
    val applications = launchableApps()
    val byPackage = applications.associateBy {
        it.component.packageName
    }
    fun handler(intent: Intent): DikcizLaunchableApp? {
        val preferred = packageManager.resolveActivity(
            intent,
            android.content.pm.PackageManager
                .MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName
        return preferred?.let { byPackage[it] }
            ?: packageManager.queryIntentActivities(
                intent,
                android.content.pm.PackageManager
                    .MATCH_DEFAULT_ONLY,
            ).firstNotNullOfOrNull { resolved ->
                byPackage[resolved.activityInfo.packageName]
            }
    }
    val roleApps = listOfNotNull(
        handler(Intent(Intent.ACTION_DIAL)),
        handler(
            Intent(
                Intent.ACTION_SENDTO,
                Uri.parse("smsto:"),
            ),
        ),
        handler(
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://example.com"),
            ),
        ),
        handler(
            Intent(
                MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA,
            ),
        ),
        handler(
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("geo:0,0"),
            ),
        ),
        handler(Intent(AlarmClock.ACTION_SHOW_ALARMS)),
        handler(
            Intent(
                Intent.ACTION_VIEW,
            ).setType("image/*"),
        ),
        handler(
            Intent(
                Intent.ACTION_SENDTO,
                Uri.parse("mailto:"),
            ),
        ),
        handler(Intent(Settings.ACTION_SETTINGS)),
    )
    val candidates = (roleApps + DikcizFirstDay
        .FALLBACK_PACKAGES.mapNotNull { byPackage[it] })
        .map { application ->
            DikcizFirstDay.Candidate(
                component =
                    application.component.flattenToString(),
                packageName =
                    application.component.packageName,
                label = application.label,
            )
        }
    val suggested = getString(R.string.dikciz_p4_suggested)
    return DikcizFirstDay.picks(candidates, blocked, capacity)
        .mapIndexed { index, candidate ->
            val application = byPackage.getValue(
                candidate.packageName,
            )
            DikcizSuggestionStripView.Entry(
                key = candidate.component,
                label = candidate.label,
                why = suggested,
                // N8: grid cells render 48dp icons; fetch
                // at that size, not the 40dp strip size.
                icon = appIconCache.icon(
                    application.component,
                    densityPixels(GRID_ICON_DP),
                ),
                semanticID = dikcizSuggestionSemanticID(
                    widget.id, index,
                ),
                application = application,
                onSelected = {
                    launchExplicitComponent(
                        application.component,
                        DikcizLaunchSource.Suggestion,
                        rankShown = index,
                    )
                },
                onLongPressed = { cellView ->
                    showAppMenu(
                        application,
                        AppSurface.SUGGESTIONS_OR_FREQUENT,
                        anchorView = cellView,
                    )
                },
            )
        }
}
