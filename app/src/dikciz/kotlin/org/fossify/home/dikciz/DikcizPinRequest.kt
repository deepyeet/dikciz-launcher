package org.fossify.home.dikciz

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Bundle

/** What another app asked to pin (PL-9.2). Exactly one of the two is present. */
internal interface DikcizPinRequest {
    val shortcut: ShortcutInfo?
    val widget: AppWidgetProviderInfo?

    /** False once Android or the asking app withdrew the request. */
    fun isValid(): Boolean

    /** Tells Android the owner said yes; false means nothing was pinned. */
    fun accept(options: Bundle?): Boolean
}

/** The widget IDs a pin needs. Nothing is taken before the owner taps Add. */
internal interface DikcizPinWidgetHost {
    fun allocate(): Int

    /** False when Android wants to ask the owner first. */
    fun bind(appWidgetID: Int, provider: AppWidgetProviderInfo): Boolean

    fun delete(appWidgetID: Int)
}

/** Android's side of a pin request; tests put their own here. */
internal object DikcizPinRequests {
    @Volatile
    var reader: (Context, Intent) -> DikcizPinRequest? = ::fromAndroid

    @Volatile
    var widgetHost: (Context) -> DikcizPinWidgetHost = ::androidWidgetHost

    fun resetForTest() {
        reader = ::fromAndroid
        widgetHost = ::androidWidgetHost
    }

    private fun fromAndroid(context: Context, intent: Intent): DikcizPinRequest? {
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return null
        val item = launcherApps.getPinItemRequest(intent) ?: return null
        val shortcut = if (item.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
            item.shortcutInfo
        } else {
            null
        }
        val widget = if (item.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET) {
            item.getAppWidgetProviderInfo(context)
        } else {
            null
        }
        if (shortcut == null && widget == null) return null
        return object : DikcizPinRequest {
            override val shortcut = shortcut
            override val widget = widget
            override fun isValid(): Boolean = item.isValid
            override fun accept(options: Bundle?): Boolean = item.accept(options)
        }
    }

    private fun androidWidgetHost(context: Context): DikcizPinWidgetHost {
        val manager = AppWidgetManager.getInstance(context)
        // The same host ID as Home, which draws the widget.
        val host = AppWidgetHost(context.applicationContext, DikcizHomeActivity.APP_WIDGET_HOST_ID)
        return object : DikcizPinWidgetHost {
            override fun allocate(): Int = host.allocateAppWidgetId()

            override fun bind(appWidgetID: Int, provider: AppWidgetProviderInfo): Boolean =
                manager.bindAppWidgetIdIfAllowed(appWidgetID, provider.profile, provider.provider, null)

            override fun delete(appWidgetID: Int) = host.deleteAppWidgetId(appWidgetID)
        }
    }
}
