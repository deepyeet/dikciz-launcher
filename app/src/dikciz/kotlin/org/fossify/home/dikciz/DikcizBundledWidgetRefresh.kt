package org.fossify.home.dikciz

import android.content.Context
import java.io.InputStream
import java.nio.charset.StandardCharsets

/**
 * Bundled widget source refresh on upgrade (widgets redesign §3).
 *
 * Seeded library packages and placed widget copies used to keep
 * the source of whichever APK first seeded/placed them forever:
 * `installBundledPackages` skipped existing directories and
 * nothing ever updated a placed copy, so an upgrade's widget
 * fixes never reached existing homes (stale old-template widgets
 * with huge headings and raw package names).
 *
 * Identity test, both stores: source hash (html NUL css NUL
 * javascript) is in the shipped-hash set for that package id
 * ([DikcizActivationPins.BUNDLED_SOURCE_HASHES_BY_PACKAGE]).
 * A match means "unedited copy of a shipped bundled version" and
 * the current APK asset source wins. No match means owner- or
 * agent-edited (or corrupt) and the source is never touched.
 *
 * Placed refresh preserves everything except html/css/javascript:
 * id, title, cell, enabled, showTitle, state, itemStates, style,
 * lock and event subscriptions all survive via `copy`.
 *
 * Consent carry-over: consent is keyed by the exact source hash,
 * so a refresh would otherwise re-prompt every data widget on
 * every source-changing upgrade. When a placed widget is
 * refreshed bundled-to-bundled and the projection fields version
 * is unchanged, consents for that widget address whose source
 * hash equals the pre-refresh source are rewritten to the new
 * source hash. The owner consented to this bundled widget
 * reading these fields; the replacement is APK-shipped and the
 * fields are unchanged. A fields-version bump for that consent's
 * kind does not migrate: the owner re-approves the new field
 * set via the Allow card. Other kinds at their own current
 * version still carry over.
 * Owner-edited source never migrates (it never refreshes).
 */
internal object DikcizBundledWidgetRefresh {

    /** Current APK asset source for one bundled package. */
    data class BundledSource(
        val packageId: String,
        val html: String,
        val css: String,
        val javascript: String,
    ) {
        val hash: String
            get() = DikcizActivationPins.bundledSourceHash(html, css, javascript)
    }

    /** One consent whose source hash a refresh should carry over. */
    data class ConsentMigration(
        val widgetAddress: String,
        val packageId: String,
        val oldConsentHash: String,
        val newConsentHash: String,
    )

    data class PlacedRefreshResult(
        val configuration: HomeConfiguration,
        val migrations: List<ConsentMigration>,
    ) {
        val changed: Boolean get() = migrations.isNotEmpty()
    }

    /**
     * Library decision: seed when absent; overwrite when the
     * on-disk source is a shipped version of this package
     * (including current, so a manifest-only change still
     * refreshes `widget.json`); never overwrite owner-edited or
     * unreadable source.
     */
    fun libraryShouldWrite(
        packageId: String,
        existing: BundledSource?,
        current: BundledSource,
    ): Boolean {
        if (existing == null) return true
        if (existing.html == current.html &&
            existing.css == current.css &&
            existing.javascript == current.javascript
        ) {
            // Source current; caller still rewrites the manifest
            // when it differs, which needs the write path.
            return true
        }
        return DikcizActivationPins.isBundledSourceHash(
            packageId,
            existing.hash,
        )
    }

    /**
     * Refresh every placed HTML widget whose source is an older
     * shipped bundled version. Pure: asset sources are supplied
     * by the caller, so the whole rule is unit-testable.
     */
    fun refreshPlaced(
        configuration: HomeConfiguration,
        currentSources: Map<String, BundledSource>,
    ): PlacedRefreshResult {
        val migrations = mutableListOf<ConsentMigration>()
        var changed = false
        val pages = configuration.pages.map { page ->
            page.copy(
                widgets = page.widgets.map { widget ->
                    if (widget !is HtmlHomeWidget) {
                        widget
                    } else {
                        val hash = DikcizActivationPins.bundledSourceHash(
                            widget.html,
                            widget.css,
                            widget.javascript,
                        )
                        val packageId =
                            DikcizActivationPins.bundledPackageIdForHash(hash)
                        val current = packageId?.let(currentSources::get)
                        if (packageId == null || current == null ||
                            hash == current.hash
                        ) {
                            widget
                        } else {
                            changed = true
                            val refreshed = widget.copy(
                                html = current.html,
                                css = current.css,
                                javascript = current.javascript,
                            )
                            migrations += ConsentMigration(
                                widgetAddress =
                                    page.widgetAddress(widget)
                                        .persistedValue,
                                packageId = packageId,
                                oldConsentHash =
                                    DikcizDataSurfaceCommands
                                        .widgetSourceHash(widget),
                                newConsentHash =
                                    DikcizDataSurfaceCommands
                                        .widgetSourceHash(refreshed),
                            )
                            refreshed
                        }
                    }
                },
            )
        }
        return PlacedRefreshResult(
            configuration = if (changed) {
                configuration.copy(pages = pages)
            } else {
                configuration
            },
            migrations = migrations,
        )
    }

    /**
     * Rewrite consents carried over by [migrations]. Only
     * consents at the refreshed widget's address, bound to the
     * exact pre-refresh source, and at their own kind's current
     * fields version move; everything else is untouched. Pure.
     */
    fun migrateConsents(
        state: DikcizDataSurface.State,
        migrations: List<ConsentMigration>,
    ): DikcizDataSurface.State {
        if (migrations.isEmpty()) return state
        val byAddress = migrations.associateBy { it.widgetAddress }
        var changed = false
        val consents = state.widgetConsents.map { consent ->
            val migration = byAddress[consent.widgetAddress]
            if (migration != null &&
                consent.sourceHash == migration.oldConsentHash &&
                consent.fieldsVersion ==
                DikcizDataSurface.fieldsVersion(consent.kind)
            ) {
                changed = true
                consent.copy(sourceHash = migration.newConsentHash)
            } else {
                consent
            }
        }
        return if (changed) state.copy(widgetConsents = consents) else state
    }

    /** Current asset source for every seeded bundled package. */
    fun currentAssetSources(context: Context): Map<String, BundledSource> =
        currentAssetSources { name -> context.assets.open(name) }

    fun currentAssetSources(
        openAsset: (String) -> InputStream,
    ): Map<String, BundledSource> =
        DikcizActivationPins.BUNDLED_PACKAGE_ID_LIST.mapNotNull { packageId ->
            val html = assetText(openAsset, packageId, "index.html")
            val css = assetText(openAsset, packageId, "style.css")
            val javascript = assetText(openAsset, packageId, "script.js")
            if (html == null || css == null || javascript == null) {
                null
            } else {
                packageId to BundledSource(packageId, html, css, javascript)
            }
        }.toMap()

    private fun assetText(
        openAsset: (String) -> InputStream,
        packageId: String,
        name: String,
    ): String? = try {
        openAsset("widget-library/$packageId/$name")
            .bufferedReader(StandardCharsets.UTF_8)
            .use { reader -> reader.readText() }
    } catch (_: Exception) {
        null
    }
}
