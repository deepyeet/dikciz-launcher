package org.fossify.home.dikciz

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.LinearLayout
import org.fossify.home.R
import org.fossify.home.dikciz.home.HomeStates

internal const val NO_APP_WIDGET_INTENT_FLAGS = 0

/**
 * Pure queue for PL-6.7 restore widget reconnection: collects every
 * [ProviderHomeWidget] with `appWidgetID == 0` across all pages (tapped
 * widget first, then the rest in page order) so one button connects all
 * restored widgets in turn. No Android types.
 */
internal class ProviderReconnectQueue {
    private val remaining = ArrayDeque<ProviderHomeWidget>()
    var connectedCount: Int = 0
        private set
    var initialTotal: Int = 0
        private set

    fun enqueueAll(
        configuration: HomeConfiguration,
        firstWidgetId: String? = null,
    ): List<ProviderHomeWidget> {
        remaining.clear()
        connectedCount = 0
        val all = disconnectedWidgets(configuration)
        val ordered = if (firstWidgetId != null) {
            val first = all.filter { it.id == firstWidgetId }
            val rest = all.filterNot { it.id == firstWidgetId }
            first + rest
        } else {
            all
        }
        remaining.addAll(ordered)
        initialTotal = remaining.size
        return ordered
    }

    fun next(): ProviderHomeWidget? = remaining.removeFirstOrNull()

    fun markConnected() {
        connectedCount += 1
    }

    fun hasMore(): Boolean = remaining.isNotEmpty()

    fun clear() {
        remaining.clear()
        connectedCount = 0
        initialTotal = 0
    }

    companion object {
        fun disconnectedWidgets(configuration: HomeConfiguration): List<ProviderHomeWidget> =
            configuration.pages.flatMap { page ->
                page.widgets.filterIsInstance<ProviderHomeWidget>()
                    .filter { it.appWidgetID == 0 }
            }
    }
}

/**
 * PL-6.7: provider-widget reconnect after a cross-device restore disconnected it
 * (`appWidgetID == 0`). Uses [HomeStates.reconnectWidgetView] ("Connect again" /
 * "Connect all (N)") so one button connects all restored widgets in turn.
 */
internal fun DikcizHomeActivity.addProviderReconnectTile(
    container: LinearLayout,
    widget: ProviderHomeWidget,
) {
    val totalNeeding = homeConfiguration
        ?.let { ProviderReconnectQueue.disconnectedWidgets(it).size }
        ?.coerceAtLeast(1) ?: 1
    container.addView(
        HomeStates.reconnectWidgetView(
            context = this,
            widgetTitle = widget.title,
            totalNeedingReconnect = totalNeeding,
        ) {
            beginProviderWidgetReconnectAll(firstWidget = widget)
        },
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.MATCH_PARENT,
        ),
    )
}

/** Starts connecting all restored provider widgets in turn, beginning with [firstWidget]. */
internal fun DikcizHomeActivity.beginProviderWidgetReconnectAll(
    firstWidget: ProviderHomeWidget,
) {
    val config = homeConfiguration
    if (config == null) {
        beginProviderWidgetReconnect(firstWidget)
        return
    }
    val ordered = dragState.providerReconnectQueue.enqueueAll(config, firstWidget.id)
    if (ordered.isEmpty()) {
        beginProviderWidgetReconnect(firstWidget)
        return
    }
    advanceProviderReconnectQueue()
}

internal fun DikcizHomeActivity.advanceProviderReconnectQueue() {
    val next = dragState.providerReconnectQueue.next()
    if (next == null) {
        val count = dragState.providerReconnectQueue.connectedCount
        val total = dragState.providerReconnectQueue.initialTotal
        dragState.providerReconnectQueue.clear()
        if (total > 1 && count > 0) {
            DikcizMessages.show(
                this,
                getString(R.string.dikciz_widget_reconnected_all, count),
            )
        }
        return
    }
    beginProviderWidgetReconnect(next)
}

internal fun DikcizHomeActivity.beginProviderWidgetReconnect(
    widget: ProviderHomeWidget,
) {
    val providerInfo = appWidgetManager.installedProviders
        .firstOrNull {
            it.provider.flattenToString() == widget.provider
        }
    if (providerInfo == null) {
        DikcizMessages.show(this, R.string.dikciz_unavailable_widget)
        if (dragState.providerReconnectQueue.hasMore()) {
            advanceProviderReconnectQueue()
        }
        return
    }
    val appWidgetID = appWidgetHost.allocateAppWidgetId()
    pendingProviderReconnect = widget to appWidgetID
    if (appWidgetManager.bindAppWidgetIdIfAllowed(
            appWidgetID, providerInfo.provider,
        )
    ) {
        continueProviderWidgetReconnect(providerInfo)
        return
    }
    val bindIntent = Intent(
        AppWidgetManager.ACTION_APPWIDGET_BIND,
    ).apply {
        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetID)
        putExtra(
            AppWidgetManager.EXTRA_APPWIDGET_PROVIDER,
            providerInfo.provider,
        )
        putExtra(
            AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE,
            providerInfo.profile,
        )
    }
    try {
        startActivityForResult(
            bindIntent, DikcizHomeActivity.APP_WIDGET_BIND_REQUEST_CODE,
        )
        // detekt: bind UI unavailable; allocated ID is released
    } catch (ignored: ActivityNotFoundException) {
        discardProviderReconnect()
        // detekt: bind denied; allocated ID is released
    } catch (ignored: SecurityException) {
        discardProviderReconnect()
    }
}

internal fun DikcizHomeActivity.continueProviderWidgetReconnect(
    providerInfo: AppWidgetProviderInfo,
) {
    val pending = pendingProviderReconnect ?: return
    if (providerInfo.configure == null) {
        persistProviderReconnect()
        return
    }
    try {
        appWidgetHost.startAppWidgetConfigureActivityForResult(
            this,
            pending.second,
            NO_APP_WIDGET_INTENT_FLAGS,
            DikcizHomeActivity.APP_WIDGET_CONFIGURATION_REQUEST_CODE,
            null,
        )
        // detekt: bind UI unavailable; allocated ID is released
    } catch (ignored: ActivityNotFoundException) {
        discardProviderReconnect()
        // detekt: bind denied; allocated ID is released
    } catch (ignored: SecurityException) {
        discardProviderReconnect()
    }
}

internal fun DikcizHomeActivity.persistProviderReconnect() {
    val pending = pendingProviderReconnect ?: return
    pendingProviderReconnect = null
    val configuration = homeConfiguration ?: return
    var updated = configuration
    for (page in configuration.pages) {
        if (page.widgets.any { it.id == pending.first.id }) {
            updated = updated.replacePage(page.id) { current ->
                current.copy(
                    widgets = current.widgets.map { widget ->
                        if (widget is ProviderHomeWidget &&
                            widget.id == pending.first.id
                        ) {
                            widget.copy(
                                appWidgetID = pending.second,
                            )
                        } else {
                            widget
                        }
                    },
                )
            }
        }
    }
    homeConfigStore.save(
        updated,
        DikcizUndoContext.fromActor(
            DikcizActor.ownerUi("widgetReconnect"),
            "widgetReconnect",
        ),
        knownBefore = configuration,
    )
    homeConfiguration = updated
    renderConfiguration()
    dragState.providerReconnectQueue.markConnected()
    if (dragState.providerReconnectQueue.hasMore()) {
        advanceProviderReconnectQueue()
    } else if (dragState.providerReconnectQueue.initialTotal > 1) {
        advanceProviderReconnectQueue()
    } else {
        DikcizMessages.show(
            this,
            getString(R.string.dikciz_widget_reconnected_one, pending.first.title),
        )
    }
}

internal fun DikcizHomeActivity.discardProviderReconnect() {
    val pending = pendingProviderReconnect ?: return
    pendingProviderReconnect = null
    appWidgetHost.deleteAppWidgetId(pending.second)
    if (dragState.providerReconnectQueue.hasMore()) {
        advanceProviderReconnectQueue()
    } else {
        dragState.providerReconnectQueue.clear()
    }
}

internal fun DikcizHomeActivity.handleReconnectBindResult(
    resultCode: Int,
): Boolean {
    val pending = pendingProviderReconnect ?: return false
    if (resultCode == Activity.RESULT_OK) {
        val providerInfo = appWidgetManager.installedProviders
            .firstOrNull {
                it.provider.flattenToString() ==
                    pending.first.provider
            }
        if (providerInfo == null) {
            discardProviderReconnect()
        } else {
            continueProviderWidgetReconnect(providerInfo)
        }
    } else {
        discardProviderReconnect()
    }
    return true
}

internal fun DikcizHomeActivity.handleReconnectConfigurationResult(
    resultCode: Int,
): Boolean {
    if (pendingProviderReconnect == null) return false
    if (resultCode == Activity.RESULT_OK) {
        persistProviderReconnect()
    } else {
        discardProviderReconnect()
    }
    return true
}
