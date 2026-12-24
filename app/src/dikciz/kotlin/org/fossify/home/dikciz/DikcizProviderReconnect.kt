package org.fossify.home.dikciz

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import org.fossify.home.R

internal const val NO_APP_WIDGET_INTENT_FLAGS = 0

/**
 * P3b-T4: provider-widget reconnect after a cross-device
 * restore disconnected it (appWidgetID 0). Extracted from
 * DikcizHomeActivity to hold its line ceiling; internal
 * extensions, same behavior as the addition flow.
 */
internal fun DikcizHomeActivity.addProviderReconnectTile(
    container: LinearLayout,
    widget: ProviderHomeWidget,
) {
    // Disconnected by a cross-device restore (P3b):
    // one tap rebinds the same provider in place.
    container.addView(
        android.widget.Button(this).apply {
            text = getString(
                R.string.dikciz_widget_reconnect,
                widget.title,
            )
            isAllCaps = false
            contentDescription = text
            setOnClickListener {
                beginProviderWidgetReconnect(widget)
            }
        },
    )
    return
}

internal fun DikcizHomeActivity.beginProviderWidgetReconnect(
    widget: ProviderHomeWidget,
) {
    val providerInfo = appWidgetManager.installedProviders
        .firstOrNull {
            it.provider.flattenToString() == widget.provider
        }
    if (providerInfo == null) {
        Toast.makeText(
            this,
            R.string.dikciz_unavailable_widget,
            Toast.LENGTH_SHORT,
        ).show()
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
}

internal fun DikcizHomeActivity.discardProviderReconnect() {
    val pending = pendingProviderReconnect ?: return
    pendingProviderReconnect = null
    appWidgetHost.deleteAppWidgetId(pending.second)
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
