package org.fossify.home.dikciz

import android.content.Context
import android.content.pm.LauncherApps
import android.os.SystemClock
import android.os.UserHandle
import org.fossify.home.R

internal enum class DikcizPinPageState { Free, Locked, Full }

internal data class DikcizPinPage(val page: HomePage, val state: DikcizPinPageState)

/** Where a pinned item can go and what gets written for it (PL-9.2), placed like a tile added on Home. */
internal object DikcizPinPlacement {
    fun cell(
        configuration: HomeConfiguration,
        page: HomePage,
        span: DikcizGridSpan,
        isIconTile: Boolean,
    ): DikcizGridRectangle? {
        if (page.widgets.size >= configuration.limits.maxWidgetsPerPage) return null
        val placement = DikcizGridLayoutEngine.placePreferredSpan(
            grid = configuration.nativeGrid,
            occupied = page.occupiedCells(),
            preferred = span,
            requireLatticeSpan = isIconTile,
        )
        return (placement as? DikcizGridPlacement.Placed)?.rectangle
    }

    /** The pages of the current profile, in order, each with whether the item can go there. */
    fun pages(configuration: HomeConfiguration, span: DikcizGridSpan, isIconTile: Boolean): List<DikcizPinPage> =
        DikcizProfiles.visiblePages(configuration).map { page ->
            val state = when {
                page.locked -> DikcizPinPageState.Locked
                cell(configuration, page, span, isIconTile) == null -> DikcizPinPageState.Full
                else -> DikcizPinPageState.Free
            }
            DikcizPinPage(page, state)
        }

    /**
     * Writes [build]'s widget to the first free place of the page,
     * journaled so it can be undone. Null when the page has no
     * place (any more); the configuration is then untouched.
     */
    fun add(
        store: HomeConfigStore,
        pageID: String,
        span: DikcizGridSpan,
        isIconTile: Boolean,
        title: String,
        build: (id: String, title: String, cell: DikcizGridRectangle) -> HomeWidget,
    ): HomeWidget? = store.withConfigurationLock {
        val configuration = store.loadOrCreate()
        val page = configuration.pages.firstOrNull { it.id == pageID && !it.locked }
            ?: return@withConfigurationLock null
        val cell = cell(configuration, page, span, isIconTile) ?: return@withConfigurationLock null
        val bounded = title.take(configuration.limits.maxTitleCharacters).trim()
        val id = dikcizNewWidgetID(bounded, configuration) ?: return@withConfigurationLock null
        val widget = build(id, bounded, cell)
        store.save(
            configuration.replacePage(pageID) { it.copy(widgets = it.widgets + widget) },
            DikcizUndoContext.fromActor(DikcizActor.ownerUi("pin"), "pinAdd", summary = "pin $bounded"),
            knownBefore = configuration,
        )
        widget
    }

    /** Lets Android drop a shortcut Frecency accepted but holds no tile for. */
    fun unpin(context: Context, packageName: String, shortcutID: String, user: UserHandle) {
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return
        runCatching {
            if (!launcherApps.hasShortcutHostPermission()) return
            val query = LauncherApps.ShortcutQuery()
                .setPackage(packageName)
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
            val kept = launcherApps.getShortcuts(query, user).orEmpty().map { it.id }.filter { it != shortcutID }
            launcherApps.pinShortcuts(packageName, kept, user)
        }
    }
}

/**
 * The Undo for the last pin. The question is answered over another
 * app, so Home offers it when the owner gets there. Memory only.
 */
internal object DikcizPinUndo {
    private const val OFFER_MILLISECONDS = 10 * 60 * 1000L

    data class Added(
        val pageID: String,
        val pageTitle: String,
        val widgetID: String,
        val title: String,
        val shortcutID: String? = null,
        val shortcutPackage: String? = null,
        val user: UserHandle? = null,
        val atMilliseconds: Long = SystemClock.elapsedRealtime(),
    )

    @Volatile
    private var pending: Added? = null

    fun offer(added: Added) {
        pending = added
    }

    fun take(): Added? {
        val added = pending ?: return null
        pending = null
        return added.takeIf { SystemClock.elapsedRealtime() - it.atMilliseconds < OFFER_MILLISECONDS }
    }

    fun resetForTest() {
        pending = null
    }
}

internal fun DikcizHomeActivity.showPendingPinUndo() {
    val added = DikcizPinUndo.take() ?: return
    DikcizMessages.showUndo(this, getString(R.string.dikciz_pin_added, added.title, added.pageTitle)) {
        val removed = updateConfiguration { configuration ->
            configuration.replacePage(added.pageID) { page ->
                page.copy(widgets = page.widgets.filterNot { it.id == added.widgetID })
            }
        }
        if (removed && added.shortcutID != null && added.shortcutPackage != null && added.user != null) {
            DikcizPinPlacement.unpin(this, added.shortcutPackage, added.shortcutID, added.user)
        }
    }
}
