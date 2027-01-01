package org.fossify.home.dikciz

// UI/automation command handlers extracted from DikcizHomeActivity (T3-2, PLAN-REMAINDER v4).
// Mechanical move: bodies verbatim, receiver is the Activity; no behavior change.

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import java.io.ByteArrayOutputStream
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiState
import org.json.JSONArray
import org.json.JSONObject
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.APP_WIDGET_BIND_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.APP_WIDGET_RECONFIGURATION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_APP_LAUNCHED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_CONFIGURATION_READ_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_CONFIGURATION_REPLACED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_CONFIGURATION_REPLACE_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_INTENT_DISPATCHED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_INTENT_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_LONG_PRESSED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_SERVICE_START_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_SERVICE_STOP_FALLBACK
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_SERVICE_SYNC_REQUESTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_SCROLLED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_SCROLLED_TO
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_TAPPED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_TEXT_SET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_UI_RENDERED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_SHELL_COMPLETED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_SHELL_FAILED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_SHELL_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_SHELL_STARTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_PROVIDER_WIDGET_RECONFIGURATION_REQUESTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_SAFE_MODE_MUTATION_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_THEME_APPLIED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_BIND_APPROVAL_REQUESTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_BIND_FAILED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_PAGE_GRID_SAVED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_INSERTION_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_MOVE_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_MOVED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZE_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_RESIZED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ACTION
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_COMMAND_TYPE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_COMMAND_LENGTH
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_COLUMN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_COLUMN_SPAN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_DURATION_MILLISECONDS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ENTRY_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ERROR_CLASS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_DELTA_Y
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_EXIT_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_INTENT_TYPE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_OUTPUT_TRUNCATED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_PAGE_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_PAGE_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_REASON
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_RESULT_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ROOT_REQUESTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ROW
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ROW_SPAN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_TEXT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_SAFE_MODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_SEMANTIC_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_THEME_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_EVICTED_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_WIDGET_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MINIMUM_PAGE_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MAXIMUM_AUTOMATION_NODE_TEXT_CHARACTERS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MAXIMUM_AUTOMATION_SCREENSHOT_BYTES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MAXIMUM_AUTOMATION_SCREENSHOT_EDGE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MAXIMUM_PROVIDER_AUTOMATION_DEPTH
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MAXIMUM_PROVIDER_AUTOMATION_NODE_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MAXIMUM_PROVIDER_AUTOMATION_RENDER_TOKEN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_APP_WIDGET_INTENT_FLAGS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EMPTY_PROVIDER_AUTOMATION_PATH
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.PROVIDER_AUTOMATION_RENDER_TOKEN_INCREMENT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EMPTY_QUERY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MAXIMUM_APP_CATALOGUE_ENTRIES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_PAGE_MANAGED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_MANAGED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MAXIMUM_APP_LABEL_CHARACTERS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_APPS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_COMPONENT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_ENTRY_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_LABEL
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_PACKAGE_NAME
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_TRUNCATED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_AUTOMATION_SETUP_OPENED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_OPENED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_CHROME_SAVED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_FRECENCY_SAVED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_DOCK_MODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_PAGE_INDICATOR_MODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_DOWNGRADE_WARNING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_APP_ACTION_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_APP_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_APP_ACTIONS_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_CLOSE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_EMPTY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_SEARCH
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LAUNCHER_CONTROL
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LAUNCHER_CONTROL_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PAGE_SEARCH
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_ANDROID_APPS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_ASSISTANT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DOCK
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SUGGESTION_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_SUGGESTIONS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DRAWER_SUGGESTION_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PACKAGE_FLAGS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PAGE_SEARCH_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SCROLL_X_ORIGIN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SCROLL_Y_ORIGIN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SCALE_SCREENSHOT_FILTER
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_BOUNDS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_BOTTOM
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_CHECKED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_CLASS_NAME
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_CLICKABLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_AUTOMATION_SERVICE_SYNCED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_ACTION_TYPE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_CONFIG
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_CONTENT_DESCRIPTION
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_DISPATCHED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_ENABLED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_EXTENT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_EXECUTION_SCOPE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.VALUE_SHIZUKU_SHELL
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_EXIT_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_FOUND
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_HEIGHT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_LAUNCHED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_LEFT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_NODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_NODES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_OUTPUT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_OUTCOME
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_OUTPUT_TRUNCATED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_PAGES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_EVICTED_WIDGETS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_PNG_BASE64
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_RANGE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_RESOURCE_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_ROLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_RIGHT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_SCREEN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_SCROLL
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_SELECTED_PAGE_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_SEMANTIC_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_TEXT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_TOP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_VISIBLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_WIDTH
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_WIDGET_REFERENCES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.KEY_Y
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_APP_UNAVAILABLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_APP_WIDGET_REQUIRED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.AUTOMATION_WIDGET_TYPE_HTML
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.AUTOMATION_WIDGET_TYPE_SUGGESTIONS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_WIDGET_TYPE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_CONFIGURATION_SAVE_FAILED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_GRID_CELL_REQUIRED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_UNSUPPORTED_WIDGET_TYPE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_WIDGET_ID_UNAVAILABLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_WIDGET_INSERTION_FAILED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_CONFIGURATION_UNAVAILABLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_INVALID_AUTOMATION_ACTIONS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_INVALID_APP_COMPONENT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_INTENT_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_INTENT_UNAVAILABLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_PAGE_NOT_FOUND
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_SCREEN_UNAVAILABLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_SCREENSHOT_TOO_LARGE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_SCREENSHOT_ENCODING_FAILED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_SEMANTIC_ID_NOT_FOUND
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_SAFE_MODE_READ_ONLY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_HTML_WIDGET_REQUIRED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_SHELL_FAILED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_UNSUPPORTED_INTENT_TYPE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_UNSUPPORTED_AUTOMATION_COMMAND
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_VIEW_NOT_ACTIONABLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_WIDGET_DISABLED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.MESSAGE_WIDGET_NOT_FOUND
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.PNG_QUALITY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_COMMAND_ENTRY_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_COMMAND_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PAGE_MENU_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PAGE_RENAME_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_WIDGET_LOCKS_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PICKER_WIDGET_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PICKER_RETARGET_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PICKER_HTML_PACKAGE_ENTRY_SEGMENT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PICKER_HTML_PACKAGE_LOAD_SEGMENT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PICKER_HTML_PACKAGE_SEGMENT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_APPEARANCE_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_HIDDEN_REDACTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_LISTEN_ADDRESS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_CLEAR_PASSWORD
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_PASSWORD
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_PASSWORD_CONFIRMATION
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_SET_PASSWORD
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_THEME_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.VALUE_HOME_SCREEN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.VALUE_CONFIGURATION_ERROR_SCREEN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.VALUE_STORAGE_ACCESS_SCREEN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SAFE_MODE_ACTION_SEMANTIC_IDS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.STORAGE_ACCESS_COMMAND_TYPES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SAFE_MODE_READ_ONLY_COMMAND_TYPES
import android.app.Activity
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CHROME_APP_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SUGGESTIONS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PROVIDER_PATH_SEPARATOR
import android.graphics.Color
import java.io.File
import java.util.UUID

internal fun DikcizHomeActivity.clearWidgetEditAutomationViews(widgetID: String) {
    listOf(
        resizeSemanticID(widgetID),
        htmlWidgetFitContentSemanticID(widgetID),
        appearanceActionSemanticID(widgetID),
        editSemanticID(widgetID),
        deleteSemanticID(widgetID),
        lockSemanticID(widgetID),
        appInfoSemanticID(widgetID),
    ).forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.deliverAutomationEventToHtmlWidgets(event: DikcizAutomationEvent) {
    if (event.type !in htmlSubscribedEventTypes) {
        // No widget subscribes to this type: skip the main-
        // thread post and the placed-content document entirely.
        // The remote html-widget feed still publishes, but only
        // when a client is connected to receive it, and under
        // the same placed-content gate/hidden check the posted
        // path applies before publishing.
        val widgetActor = DikcizActor(
            DikcizActorKind.HtmlWidget, "placed",
        )
        DikcizPrivileged.attach(applicationContext)
        if (automationControlPlane.hasClients() &&
            DikcizAutomationEventAccess.mayDeliver(
                widgetActor, event,
                DikcizHiddenApps.visibleTo(
                    applicationContext, widgetActor,
                ),
            )
        ) {
            automationControlPlane.publish(
                DikcizAutomationControlPlane.EVENT_HTML_WIDGET_EVENT,
                mapOf(
                    DikcizAutomationControlPlane.EVENT_FIELD_EVENT to
                        DikcizAutomationEventAccess
                            .placedContentEvent(event).toDocument(),
                ),
                feedType = event.name,
            )
        }
        return
    }
    mainHandler.post {
        if (isFinishing || homeConfiguration == null) {
            return@post
        }
        // Privileged-bridge events recheck the second gate
        // for placed content (T7 review B2); widgets hold no
        // hidden authority, so a hidden app's event is
        // withheld whole rather than metadata-stripped.
        val widgetActor = DikcizActor(
            DikcizActorKind.HtmlWidget, "placed",
        )
        DikcizPrivileged.attach(applicationContext)
        if (!DikcizAutomationEventAccess.mayDeliver(
                widgetActor, event,
                DikcizHiddenApps.visibleTo(
                    applicationContext, widgetActor,
                ),
            )
        ) {
            return@post
        }
        val acceptingViews = widgetContainer.collectHtmlWidgetViews()
            .filter { it.acceptsAutomationEvent(event) }
        if (acceptingViews.isEmpty() &&
            !automationControlPlane.hasClients()
        ) {
            return@post
        }
        // Placed content holds no content consent: title/text and
        // notification action tokens never reach HTML widgets, and
        // the published copy is the same filtered document.
        val eventDocument = DikcizAutomationEventAccess.placedContentEvent(event).toDocument()
        acceptingViews.forEach { widgetView ->
            widgetView.deliverAutomationEvent(eventDocument)
        }
        if (automationControlPlane.hasClients()) {
            automationControlPlane.publish(
                DikcizAutomationControlPlane.EVENT_HTML_WIDGET_EVENT,
                mapOf(DikcizAutomationControlPlane.EVENT_FIELD_EVENT to eventDocument),
                feedType = event.name,
            )
        }
    }
}

internal fun DikcizHomeActivity.storageAccessAutomationSnapshot(): JSONObject {
    return JSONObject()
        .put(KEY_SCREEN, VALUE_STORAGE_ACCESS_SCREEN)
        .put(KEY_SELECTED_PAGE_ID, JSONObject.NULL)
        .put(KEY_PAGES, JSONArray())
        .put(KEY_WIDGET_REFERENCES, JSONArray())
        .put(KEY_SCROLL, automationScrollState())
        .put(KEY_NODES, automationNodes())
}

internal fun DikcizHomeActivity.configurationErrorAutomationSnapshot(): JSONObject {
    return JSONObject()
        .put(KEY_SCREEN, VALUE_CONFIGURATION_ERROR_SCREEN)
        .put(KEY_SELECTED_PAGE_ID, JSONObject.NULL)
        .put(KEY_PAGES, JSONArray())
        .put(KEY_WIDGET_REFERENCES, JSONArray())
        .put(KEY_SCROLL, automationScrollState())
        .put(KEY_NODES, automationNodes())
}

internal fun DikcizHomeActivity.refreshProviderAutomationViews() {
    providerAutomationViews.clear()
    if (isConfigurationErrorVisible) return
    val selectedPage = homeConfiguration?.selectedPage() ?: return
    selectedPage.widgets.filterIsInstance<ProviderHomeWidget>().forEach { widget ->
        if (providerAutomationViews.size >= MAXIMUM_PROVIDER_AUTOMATION_NODE_COUNT) {
            return@forEach
        }
        val widgetView = automationViews[widgetSemanticID(widget.id)] ?: return@forEach
        val hostView = providerWidgetHostView(widgetView) ?: return@forEach
        registerProviderAutomationView(providerWidgetHostSemanticID(widget.id), hostView, hostView)
        registerProviderAutomationDescendants(
            widget.id,
            hostView,
            providerAutomationRenderToken(hostView),
            hostView,
            EMPTY_PROVIDER_AUTOMATION_PATH,
            0,
        )
    }
}

internal fun DikcizHomeActivity.registerProviderAutomationDescendants(
    widgetID: String,
    hostView: AppWidgetHostView,
    renderToken: Long,
    parent: ViewGroup,
    parentPath: String,
    depth: Int,
) {
    if (depth >= MAXIMUM_PROVIDER_AUTOMATION_DEPTH ||
        providerAutomationViews.size >= MAXIMUM_PROVIDER_AUTOMATION_NODE_COUNT
    ) {
        return
    }
    for (childIndex in 0 until parent.childCount) {
        if (providerAutomationViews.size >= MAXIMUM_PROVIDER_AUTOMATION_NODE_COUNT) {
            return
        }
        val child = parent.getChildAt(childIndex)
        val path = providerAutomationPath(parentPath, childIndex)
        if (child.isClickable || child.isLongClickable) {
            registerProviderAutomationView(
                providerWidgetDescendantSemanticID(widgetID, renderToken, path),
                child,
                hostView,
            )
        }
        if (child is ViewGroup) {
            registerProviderAutomationDescendants(
                widgetID,
                hostView,
                renderToken,
                child,
                path,
                depth + 1,
            )
        }
    }
}

internal fun DikcizHomeActivity.providerAutomationRenderToken(hostView: AppWidgetHostView): Long {
    return (hostView as? DikcizProviderWidgetHostView)?.automationRenderToken
        ?: throw IllegalStateException("provider automation host view was not created by Frecency")
}

internal fun DikcizHomeActivity.nextProviderAutomationRenderToken(): Long {
    check(providerAutomationRenderTokenSequence < MAXIMUM_PROVIDER_AUTOMATION_RENDER_TOKEN) {
        "provider automation render token limit reached"
    }
    providerAutomationRenderTokenSequence += PROVIDER_AUTOMATION_RENDER_TOKEN_INCREMENT
    return providerAutomationRenderTokenSequence
}

internal fun DikcizHomeActivity.registerProviderAutomationView(
    semanticID: String,
    view: View,
    hostView: AppWidgetHostView,
) {
    providerAutomationViews[semanticID] = ProviderAutomationView(view, hostView)
}

/**
 * Whether the current actor may read usage-ordered app data (see
 * [DikcizActorPipeline.mayReadUsage]). No actor in context fails
 * closed.
 */

internal fun DikcizHomeActivity.describeAutomationView(semanticID: String, view: View): JSONObject {
    val bounds = Rect()
    val isVisible = view.getGlobalVisibleRect(bounds)
    // Dock entries are ordered recents: their labels are usage data.
    // Opaque slot IDs already hide the package; redact the label too
    // unless the actor holds usage authority, so snapshot/find/tap
    // results never hand ordered recents to a snapshot-only holder.
    // The owner's accessibility label on the view itself is untouched.
    val redactDockLabel = (semanticID.startsWith("$SEMANTIC_DOCK:") ||
        semanticID.startsWith(SEMANTIC_SUGGESTION_PREFIX) ||
        semanticID.startsWith(SEMANTIC_DRAWER_SUGGESTION_PREFIX)) &&
        !actorMayReadUsage()
    val redactCard = DikcizAgentCards.isCardSemanticId(semanticID) &&
        !actorMayReadAgentCard(semanticID)
    val redactPolicy = DikcizPolicy.isPolicySemanticId(semanticID) &&
        DikcizActorContext.current()?.effective?.isOwner != true
    // Hidden apps: same treatment as dock labels. The semantic
    // ID itself embeds the component, so it is replaced too.
    val redactHidden = !actorMaySeeHidden() &&
        referencesHiddenApp(semanticID, view)
    val redactLabel = redactDockLabel || redactCard || redactHidden ||
        redactPolicy
    return JSONObject()
        .put(
            KEY_SEMANTIC_ID,
            when {
                redactCard -> "launcher:agentCard:redacted"
                redactPolicy -> "policy:redacted"
                redactHidden -> SEMANTIC_HIDDEN_REDACTED
                else -> semanticID
            },
        )
        .put(KEY_RESOURCE_ID, automationResourceID(view))
        .put(KEY_ROLE, automationRole(view))
        .put(KEY_CLASS_NAME, view.javaClass.name)
        .put(KEY_ENABLED, view.isEnabled)
        .put(
            KEY_CHECKED,
            when {
                view is CompoundButton -> view.isChecked
                view is UiRow && view.trailing == UiRowTrailing.Switch -> view.switchChecked
                else -> JSONObject.NULL
            },
        )
        .put(KEY_CLICKABLE, view.isClickable)
        .put(KEY_VISIBLE, isVisible)
        .put(
            KEY_CONTENT_DESCRIPTION,
            if (redactLabel) {
                JSONObject.NULL
            } else {
                // P-12: the dot's words are for TalkBack, not automation.
                boundedAutomationText(DikcizDots.automationDescription(view))
            },
        )
        .put(
            KEY_TEXT,
            if (redactLabel) {
                JSONObject.NULL
            } else {
                boundedAutomationText(
                    when {
                        view is EditText && isSecretField(view) -> null
                        view is TextView -> view.text?.toString()
                        view is UiState -> view.sentenceText?.toString()
                        else -> null
                    },
                )
            },
        )
        .put(
            KEY_BOUNDS,
            JSONObject()
                .put(KEY_LEFT, bounds.left)
                .put(KEY_TOP, bounds.top)
                .put(KEY_RIGHT, bounds.right)
                .put(KEY_BOTTOM, bounds.bottom),
        )
}

/**
 * PA3 compact semantic snapshot: rendered from the finished,
 * redacted full snapshot for this caller (CS-1), window = page
 * ID. Without compact the handler above is byte-identical to
 * before (CS-2).
 */
internal fun DikcizHomeActivity.compactSemanticSnapshot(
    command: DikcizAutomationCommand,
): JSONObject {
    val (_, since) = DikcizCompactSnapshot.validateArgs(command.request)
    val full = automationSnapshot()
    val window = full.optString(KEY_SELECTED_PAGE_ID)
        .ifEmpty { full.optString(KEY_SCREEN) }
        .ifEmpty { null }
    return DikcizCompactSnapshot.render(
        app = packageName,
        window = window,
        nodes = DikcizCompactSnapshot.semanticNodes(full),
        sourceComplete = true,
        sinceFingerprint = since,
    )
}

/** PA3 compact accessibility snapshot; same gates as full. */
internal fun DikcizHomeActivity.compactAccessibilitySnapshot(
    command: DikcizAutomationCommand,
): JSONObject {
    val (_, since) = DikcizCompactSnapshot.validateArgs(command.request)
    return try {
        DikcizAccessibilityAutomation.compactSnapshot(
            redactDock = !actorMayReadUsage(),
            redactAgentCards = !actorMayReadAgentCardsOnScreen(),
            redactHidden = !actorMaySeeHidden(),
            sinceFingerprint = since,
        )
    } catch (exception: DikcizAccessibilityAutomationException) {
        throw DikcizAutomationRequestException(
            exception.code,
            exception.message.orEmpty(),
            cause = exception,
        )
    }
}

internal fun DikcizHomeActivity.executeAutomationCommand(command: DikcizAutomationCommand): JSONObject {
    if (isSafeMode && command.type != DikcizAutomationControlPlane.TYPE_TAP &&
        DikcizCommandRegistry.cellFor(
            command.type,
            DikcizCommandRegistry.selectors(command.type, command.request),
        )?.safeModeAllowed != true
    ) {
        dikcizLogger.warn(
            EVENT_SAFE_MODE_MUTATION_REJECTED,
            mapOf(FIELD_COMMAND_TYPE to command.type),
        )
        throw automationFailure(MESSAGE_SAFE_MODE_READ_ONLY)
    }
    if (
        (homeConfiguration == null || isConfigurationErrorVisible) &&
        command.type !in STORAGE_ACCESS_COMMAND_TYPES
    ) {
        throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    }
    if (command.type in DikcizFileCommands.FIELDS) return deviceFiles.execute(command)
    if (command.type in DikcizSettingsCommands.TYPES ||
        command.type in DikcizDiagnosticsCommands.TYPES
    ) {
        return settingsDiagnosticsAutomation(command)
    }
    if (command.type in DikcizNativeCommands.FIELDS) return nativeData.execute(command)
    return when (command.type) {
        DikcizDeviceInspection.TYPE_DISPLAY_SCREENSHOT -> {
            try {
                encodeAutomationScreenshot(
                    DikcizAccessibilityAutomation.screenshot(
                        maskDock = !actorMayReadUsage(),
                        maskAgentCards = !actorMayReadAgentCardsOnScreen(),
                        maskHidden = !actorMaySeeHidden(),
                    ),
                )
            } catch (exception: DikcizAccessibilityAutomationException) {
                throw DikcizAutomationRequestException(exception.code, exception.message.orEmpty(), cause = exception)
            }
        }
        DikcizDeviceInspection.TYPE_DEVICE_INFO -> DikcizDeviceInspection.deviceInfo(this, DikcizControlPlaneRuntime.runtimeInstanceId)
        DikcizDeviceInspection.TYPE_PACKAGE_INFO -> DikcizDeviceInspection.packageInfo(
            this,
            DikcizDeviceInspection.validatePackageName(command.request),
        )
        DikcizDeviceInspection.TYPE_LAUNCHER_HANDOFF -> prepareLauncherHandoff(command)
        DikcizDeviceInspection.TYPE_RESTART -> JSONObject()
            .put("state", "scheduled")
            .put(
                DikcizAutomationControlPlane.KEY_SAFE_MODE,
                command.request.optBoolean(DikcizAutomationControlPlane.KEY_SAFE_MODE),
            )
            .put(DikcizDeviceInspection.KEY_INSTANCE_ID, DikcizControlPlaneRuntime.runtimeInstanceId)
        DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_SNAPSHOT ->
            DikcizCompactSnapshot.snapshotAnswer(
                command.request,
                full = { accessibilitySnapshot() },
                compact = { compactAccessibilitySnapshot(command) },
            )
        DikcizAutomationControlPlane.TYPE_ACCESSIBILITY_ACTION -> accessibilityAction(command)
        DikcizAutomationControlPlane.TYPE_SNAPSHOT ->
            DikcizCompactSnapshot.snapshotAnswer(
                command.request,
                full = { automationSnapshot() },
                compact = { compactSemanticSnapshot(command) },
            )
        DikcizAutomationControlPlane.TYPE_UI_DUMP -> automationSnapshot()

        DikcizAutomationControlPlane.TYPE_CONFIG_GET -> automationConfigurationDocument()
        DikcizAutomationControlPlane.TYPE_AUTOMATION_STATUS -> {
            DikcizAutomationStatus.document(applicationContext)
        }
        DikcizAutomationControlPlane.TYPE_AUTOMATION_DISPATCH -> dispatchAutomationActions(command)
        DikcizAutomationControlPlane.TYPE_CONTROL_STATUS -> DikcizControlStatus.document(
            isSafeMode,
            SAFE_MODE_READ_ONLY_COMMAND_TYPES,
            SAFE_MODE_ACTION_SEMANTIC_IDS,
            automationControlPlane.port,
            mcpControlPlane.port,
            automationControlPlane.listenAddress,
            mcpControlPlane.listenAddress,
        )
        DikcizAutomationControlPlane.TYPE_CONFIG_REPLACE -> replaceAutomationConfiguration(command)
        DikcizAutomationControlPlane.TYPE_CONFIG_SEED -> replaceAutomationConfiguration(command)
        DikcizAutomationControlPlane.TYPE_AUTOMATION_SERVICE_SYNC -> syncAutomationServiceThroughAutomation()
        DikcizAutomationControlPlane.TYPE_RESET -> resetAutomationConfiguration(command)
        DikcizAutomationControlPlane.TYPE_FIND -> findAutomationView(command)
        DikcizAutomationControlPlane.TYPE_HOME_GET -> automationHomeMap()
        DikcizAutomationControlPlane.TYPE_HTML_WIDGET_RENDERER_CRASH -> {
            requestHtmlWidgetRendererCrash(command)
        }
        DikcizAutomationControlPlane.TYPE_TAP -> tapAutomationView(command)
        DikcizAutomationControlPlane.TYPE_LONG_PRESS -> longPressAutomationView(command)
        DikcizAutomationControlPlane.TYPE_SELECT_PAGE -> selectAutomationPage(command)
        DikcizAutomationControlPlane.TYPE_SCROLL_BY -> scrollAutomationPage(command)
        DikcizAutomationControlPlane.TYPE_SCROLL_TO -> scrollToAutomationView(command)
        DikcizAutomationControlPlane.TYPE_SET_TEXT -> setAutomationText(command)
        DikcizAutomationControlPlane.TYPE_LAUNCH_APP -> launchAutomationApp(command)
        DikcizAutomationControlPlane.TYPE_APP_CATALOGUE -> appCatalogueDocument(command)
        DikcizAutomationControlPlane.TYPE_APP_ACTION -> runAppActionCommand(command)
        DikcizPermissionRequests.TYPE_REQUEST -> permissionRequests.request(DikcizPermissionRequests.requirement(command.request))
        DikcizAutomationControlPlane.TYPE_OPEN_AUTOMATION_SETUP -> openAutomationSetupCommand()
        DikcizShellStreams.TYPE_START -> {
            DikcizShellRoute.authorizeStreamStart(applicationContext, command)
            JSONObject()
        }
        DikcizAutomationControlPlane.TYPE_SHELL -> runAutomationShell(command)
        DikcizAutomationControlPlane.TYPE_INTENT -> dispatchAutomationIntent(command)
        DikcizAutomationControlPlane.TYPE_SCREENSHOT -> captureAutomationScreenshot()
        DikcizAutomationControlPlane.TYPE_DIAGNOSTICS -> automationDiagnostics()
        DikcizAutomationControlPlane.TYPE_WIDGET_GET -> automationWidget(command)
        DikcizAutomationControlPlane.TYPE_ADD_WIDGET -> addAutomationWidget(command)
        DikcizAutomationControlPlane.TYPE_GRID_SET -> setAutomationGrid(command)
        DikcizAutomationControlPlane.TYPE_CHROME_GET -> chromeGetAutomation()
        DikcizAutomationControlPlane.TYPE_CHROME_SET -> chromeSetAutomation(command)
        DikcizAutomationControlPlane.TYPE_FRECENCY_GET -> frecencyGetAutomation()
        DikcizAutomationControlPlane.TYPE_FRECENCY_UPDATE ->
            frecencyUpdateAutomation(command)
        DikcizAutomationControlPlane.TYPE_FRECENCY_EXPLAIN ->
            frecencyExplainAutomation(command)
        DikcizAutomationControlPlane.TYPE_USAGE_ANALYTICS ->
            usageAnalyticsAutomation(command)
        DikcizAutomationControlPlane.TYPE_GESTURES_GET -> gesturesGetAutomation()
        DikcizAutomationControlPlane.TYPE_GESTURES_UPDATE ->
            gesturesUpdateAutomation(command)
        DikcizAutomationControlPlane.TYPE_SEARCH_PROVIDERS_GET ->
            searchProvidersGetAutomation(command)
        DikcizAutomationControlPlane.TYPE_SEARCH_PROVIDERS_UPDATE ->
            searchProvidersUpdateAutomation(command)
        DikcizAutomationControlPlane.TYPE_SEARCH_PROVIDERS_QUERY ->
            searchProvidersQueryAutomation(command)
        DikcizAutomationControlPlane.TYPE_SEARCH_PROVIDER_EXECUTE ->
            searchProviderExecuteAutomation(command)
        DikcizAutomationControlPlane.TYPE_CATEGORIES_LIST ->
            categoriesListAutomation(command)
        DikcizAutomationControlPlane.TYPE_CATEGORY_SUGGEST ->
            categorySuggestAutomation(command)
        DikcizAutomationControlPlane.TYPE_CATEGORY_MANAGE ->
            categoryManageAutomation(command)
        DikcizAutomationControlPlane.TYPE_PROFILES_LIST ->
            profilesListAutomation()
        DikcizAutomationControlPlane.TYPE_PROFILE_SWITCH ->
            profileSwitchAutomation(command)
        DikcizAutomationControlPlane.TYPE_PROFILES_UPDATE ->
            profilesUpdateAutomation(command)
        DikcizAutomationControlPlane.TYPE_DND_GET -> dndGetAutomation()
        DikcizAutomationControlPlane.TYPE_DND_SET -> dndSetAutomation(command)
        DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_GET -> listenerKeepaliveDocument()
        DikcizAutomationControlPlane.TYPE_LISTENER_KEEPALIVE_SET ->
            listenerKeepaliveSetAutomation(command)
        DikcizAutomationControlPlane.TYPE_WIDGET_MOVE -> moveAutomationWidget(command)
        DikcizAutomationControlPlane.TYPE_WIDGET_RESIZE -> resizeAutomationWidget(command)
        DikcizAutomationControlPlane.TYPE_PAGE_MANAGE -> pageManageAutomation(command)
        DikcizLayoutApply.TYPE -> layoutApplyAutomation(command)
        DikcizAutomationControlPlane.TYPE_WIDGET_MANAGE -> widgetManageAutomation(command)
        DikcizAutomationControlPlane.TYPE_THEME_APPLY -> themeApplyAutomation(command)
        DikcizAutomationControlPlane.TYPE_LAUNCHER_CATALOGUE -> launcherCatalogueAutomation()
        DikcizAutomationControlPlane.TYPE_PROVIDER_CATALOGUE -> providerCatalogueAutomation(command)
        DikcizAutomationControlPlane.TYPE_PROVIDER_MANAGE -> providerManageAutomation(command)
        DikcizAutomationControlPlane.TYPE_CONFIG_VALIDATE -> configValidateAutomation(command)
        else -> throw automationFailure(MESSAGE_UNSUPPORTED_AUTOMATION_COMMAND)
    }
}

internal fun DikcizHomeActivity.dispatchAutomationActions(command: DikcizAutomationCommand): JSONObject {
    val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    val sourceWidgetAddress = command.request.getString(
        DikcizAutomationControlPlane.KEY_SOURCE_WIDGET_ADDRESS,
    )
    val actions = try {
        DikcizAutomationActionDocument.parse(
            command.request.getJSONArray(DikcizAutomationControlPlane.KEY_ACTIONS),
            sourceWidgetAddress,
            configuration.limits,
        )
    } catch (exception: IllegalArgumentException) {
        throw automationFailure(exception.message ?: MESSAGE_INVALID_AUTOMATION_ACTIONS, cause = exception)
    }
    val actor = command.actor ?: command.access?.let(DikcizActor::token)
        ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    if (actor.effective.kind == DikcizActorKind.HtmlWidget && actor.effective.id != sourceWidgetAddress) {
        throw DikcizAutomationRequestException(
            DikcizActorPipeline.ERROR_DENIED,
            "Widget dispatch source does not match the calling widget",
        )
    }
    val results = DikcizAutomationEventBus.dispatchDirectActions(
        applicationContext,
        actor,
        sourceWidgetAddress,
        actions,
    )
    return JSONObject().put(
        DikcizAutomationControlPlane.KEY_ACTIONS,
        JSONArray().apply {
            results.forEach { result ->
                put(
                    JSONObject()
                        .put(KEY_ACTION_TYPE, result.type)
                        .put(KEY_OUTCOME, result.outcome)
                        .apply {
                            permissionRequests.forAction(result.type, result.outcome, command.autoRequestPermissions)?.let { recovery ->
                                put(DikcizPermissionRequests.KEY_RECOVERY, recovery)
                            }
                        },
                )
            }
        },
    )
}

internal fun DikcizHomeActivity.addAutomationWidget(command: DikcizAutomationCommand): JSONObject {
    val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    val pageID = command.request.optString(DikcizAutomationControlPlane.KEY_PAGE_ID, configuration.selectedPageID)
    val page = configuration.pages.firstOrNull { it.id == pageID }
        ?: throw DikcizAutomationRequestException("page_not_found", "Widget target page does not exist")
    if (page.locked) throw DikcizAutomationRequestException("page_locked", "Widget target page is locked")
    val widgetType = command.request.getString(DikcizAutomationControlPlane.KEY_WIDGET_TYPE)
    if (widgetType == DikcizCategoriesWidgetMigration.CATEGORIES_WIDGET_TYPE) {
        throw launcherFailure(
            "validation_failed",
            DikcizCategoriesWidgetMigration.REMOVED_MESSAGE,
        )
    }
    val templatePackage = if (command.request.has(DikcizAutomationControlPlane.KEY_PACKAGE_ID)) {
        try {
            homeConfigStore.loadHtmlWidgetPackage(
                command.request.getString(DikcizAutomationControlPlane.KEY_PACKAGE_ID),
            )
        } catch (exception: HomeConfigException) {
            throw launcherFailure("widget_package_unavailable", exception.message.orEmpty(), cause = exception)
        }
    } else {
        null
    }
    if (command.request.has(DikcizAutomationControlPlane.KEY_TITLE) &&
        command.request.getString(DikcizAutomationControlPlane.KEY_TITLE).length >
        configuration.limits.maxTitleCharacters
    ) {
        throw launcherFailure("validation_failed", "title exceeds the configured limit")
    }
    val placement = DikcizGridLayoutEngine.placePreferredSpan(
        grid = configuration.nativeGrid,
        occupied = page.occupiedCells(),
        preferred = templatePackage?.defaultSpan ?: automationWidgetSpan(widgetType),
        requireLatticeSpan = widgetType ==
            DikcizAutomationControlPlane.WIDGET_TYPE_APP_GROUP,
    )
    if (placement is DikcizGridPlacement.Rejected) {
        dikcizLogger.warn(
            EVENT_WIDGET_INSERTION_REJECTED,
            mapOf(
                FIELD_PAGE_ID to page.id,
                FIELD_REASON to placement.failure.persistedValue,
                FIELD_WIDGET_TYPE to widgetType,
            ),
        )
        throw gridFailure(placement.failure)
    }
    val cell = (placement as DikcizGridPlacement.Placed).rectangle
    val widget = buildAutomationWidget(widgetType, cell, command.request, templatePackage)
    if (!insertAutomationWidget(page.id, widget)) {
        throw automationFailure(MESSAGE_WIDGET_INSERTION_FAILED)
    }
    val savedPage = homeConfiguration?.pages?.first { candidate -> candidate.id == page.id }
        ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    val savedWidget = savedPage.widgets.first { candidate -> candidate.id == widget.id }
    return enrichedWidgetDocument(savedPage, savedWidget).also { document ->
        templatePackage?.let { document.put(DikcizAutomationControlPlane.KEY_PACKAGE_ID, it.id) }
    }
}

internal fun DikcizHomeActivity.layoutApplyAutomation(command: DikcizAutomationCommand): JSONObject {
    DikcizLayoutApply.validate(command.request)
    val operations = command.request.getJSONArray("operations")
    val actor = command.actor
    val dryRun = command.request.optBoolean("dryRun", false)
    // Inner operations are policy-checked as their existing
    // single commands under the originating actor. Before the
    // CAS/apply validation this is a PRECHECK (creates pending
    // confirmations, claims nothing, so a revision conflict or
    // invalid result spends no rate slot or approval); the
    // committing EXECUTE per distinct inner operation runs
    // inside the lock after validation, before save. Identical
    // inner operations share one claim identity.
    val innerChecks = mutableListOf<Triple<String, JSONObject, String>>()
    if (actor != null) {
        for (index in 0 until operations.length()) {
            val (innerType, innerRequest) =
                DikcizLayoutApply.innerCommand(operations.getJSONObject(index))
            // Inner identity derives from this dispatch's
            // server execution identity, never the client
            // requestId: replaying the layoutApply requestId
            // is a new dispatch and claims afresh per inner op.
            val executionId = command.executionId + ":layout:" +
                DikcizCanonicalJson.sha256Hex(
                    (innerType + "\n" +
                        DikcizCanonicalJson.canonicalize(innerRequest))
                        .toByteArray(Charsets.UTF_8),
                )
            innerChecks += Triple(innerType, innerRequest, executionId)
            DikcizActorPipeline.requireCommand(
                actor, innerType, innerRequest,
                recordAudit = false,
                policyMode = if (dryRun) {
                    DikcizPolicy.Mode.PROBE
                } else {
                    DikcizPolicy.Mode.PRECHECK
                },
                executionId = executionId,
            )
        }
    }
    val expectedRevision = command.request.getString("expectedConfigRevision")
    return homeConfigStore.withConfigurationLock {
        // Dry-run writes nothing: loadOrCreate can create the
        // starter configuration and migrate/save, so a dry run
        // uses the already-loaded configuration only and fails
        // if none is loaded. The expected-revision check below
        // still guards against a stale in-memory copy.
        val current = if (dryRun) {
            homeConfiguration
                ?: throw automationFailure(
                    MESSAGE_CONFIGURATION_UNAVAILABLE,
                )
        } else {
            homeConfigStore.loadOrCreate()
        }
        // P1.5 Class B: layoutApply refuses while quarantined.
        DikcizLayoutApply.requireNotQuarantined(current)
        val beforeDocument = homeConfigStore.configurationDocument(current)
        val beforeRevision = DikcizCanonicalJson.structuralRevision(beforeDocument)
        if (beforeRevision != expectedRevision) {
            throw DikcizAutomationRequestException(
                "config_revision_conflict",
                "Configuration is at revision $beforeRevision, not " +
                    "the expected $expectedRevision; re-read and retry",
            )
        }
        var updated = current
        val results = org.json.JSONArray()
        for (index in 0 until operations.length()) {
            val operation = operations.getJSONObject(index)
            try {
                val (next, detail) = applyLayoutOperation(updated, operation)
                updated = next
                results.put(
                    JSONObject().put("index", index)
                        .put("op", operation.optString("op"))
                        .put("detail", detail),
                )
            } catch (exception: DikcizAutomationRequestException) {
                throw DikcizAutomationRequestException(
                    exception.code,
                    "operations[$index] (${operation.optString("op")}): " +
                        exception.message.orEmpty(),
                    exception.permissionRequest,
                    cause = exception,
                )
            }
        }
        // C4: a scoped token without an explicit direct
        // category grant cannot rewrite categories through
        // app-group tiles or pages in a layout batch.
        updated = DikcizCategoryFreeze.freeze(current, updated, actor)
        val afterDocument = homeConfigStore.configurationDocument(updated)
        // Strict whole-result validation before any save.
        homeConfigStore.validateConfigurationDocument(afterDocument)
        val afterRevision = DikcizCanonicalJson.structuralRevision(afterDocument)
        val diff = DikcizConfigDiff.diff(beforeDocument, afterDocument, includeSource = false)
        if (!dryRun && actor != null) {
            // One committing check per distinct inner operation,
            // after CAS and whole-result validation.
            for ((innerType, innerRequest, executionId) in innerChecks) {
                DikcizActorPipeline.requireCommand(
                    actor, innerType, innerRequest,
                    executionId = executionId,
                )
            }
        }
        if (dryRun) {
            return@withConfigurationLock JSONObject()
                .put("state", "dry_run")
                .put("dryRun", true)
                .put("beforeRevision", beforeRevision)
                .put("afterRevision", afterRevision)
                .put("operations", results)
                .put("diff", diff)
        }
        try {
            homeConfigStore.save(
                updated,
                DikcizUndoContext.fromActor(
                    actor ?: DikcizActor.ownerUi("home"),
                    DikcizLayoutApply.TYPE,
                    summary = "layoutApply (${operations.length()} operations)",
                    expectedRevision = expectedRevision,
                ),
                knownBefore = current,
            )
        } catch (exception: DikcizUndoException) {
            if (exception.code == "revision_conflict") {
                throw DikcizAutomationRequestException(
                    "config_revision_conflict",
                    exception.message.orEmpty(),
                    cause = exception,
                )
            }
            throw exception
        }
        cleanupRemovedProviderWidgets(current, updated)
        homeConfiguration = updated
        DikcizRuntimeState.publishSelection(
            updated.selectedPageID, updated.homePageID,
        )
        syncAutomationService(updated)
        renderConfiguration()
        refreshLoadedConfigurationFingerprints(updated)
        val undoId = DikcizUndo.attach(filesDir).entries()
            .firstOrNull {
                it.afterRevision == afterRevision &&
                    it.commandType == DikcizLayoutApply.TYPE
            }?.undoId
        JSONObject()
            .put("state", "applied")
            .put("dryRun", false)
            .put("beforeRevision", beforeRevision)
            .put("afterRevision", afterRevision)
            .put("undoId", undoId ?: JSONObject.NULL)
            .put("operations", results)
            .put("diff", diff)
    }
}

internal fun DikcizHomeActivity.applyLayoutOperation(
    configuration: HomeConfiguration,
    operation: JSONObject,
): Pair<HomeConfiguration, JSONObject> {
    fun page(pageId: String): HomePage =
        configuration.pages.firstOrNull { it.id == pageId }
            ?: throw launcherFailure("page_not_found", "Page does not exist")
    fun widgetTarget(): Pair<HomePage, HomeWidget> {
        val address = operation.getString("widgetAddress")
        val target = configuration.widgetTarget(address)
            ?: throw launcherFailure(
                "widget_not_found", "Widget address does not exist",
            )
        val owner = page(target.pageID)
        val widget = owner.findWidget(target.widgetID)
            ?: throw launcherFailure(
                "widget_not_found", "Widget address does not exist",
            )
        return owner to widget
    }
    return when (val op = operation.optString("op")) {
        "pageCreate" -> {
            val reference = page(
                operation.optString("pageId", configuration.selectedPageID),
            )
            if (reference.locked) {
                throw launcherFailure("page_locked", "Reference page is locked")
            }
            if (configuration.pages.size +
                configuration.quarantinedPages.size >=
                configuration.limits.maxPages
            ) {
                throw launcherFailure("page_limit", "Page limit reached")
            }
            val requestedPageId = operation.optString("newPageId")
            if (requestedPageId.isNotEmpty() &&
                requestedPageId.lowercase() in configuration.quarantinedIds()
            ) {
                throw launcherFailure(
                    "id_already_exists_quarantined",
                    "Page id $requestedPageId is quarantined",
                )
            }
            val title = operation.optString(
                "title", getString(R.string.dikciz_new_page),
            )
            if (title.length > configuration.limits.maxTitleCharacters) {
                throw launcherFailure(
                    "validation_failed", "title exceeds the configured limit",
                )
            }
            val axis = if (operation.optString("axis", "horizontal") ==
                "vertical"
            ) {
                PageNavigationAxis.Vertical
            } else {
                PageNavigationAxis.Horizontal
            }
            val side = if (operation.optString("side", "after") == "before") {
                PageInsertionSide.Before
            } else {
                PageInsertionSide.After
            }
            val insertion = configuration.pageRailInsertion(reference, axis, side)
            val created = HomePage(
                id = operation.optString("newPageId").takeIf {
                    it.isNotEmpty() &&
                        configuration.pages.none { page -> page.id == it }
                } ?: newPageID(),
                title = title,
                position = insertion.position,
                widgets = emptyList(),
            )
            DikcizProfiles.withPageAddedToActiveProfile(
                configuration.copy(
                    selectedPageID = created.id,
                    pages = insertion.pages + created,
                ),
                created.id,
            ) to JSONObject().put("pageId", created.id)
        }
        "pageDelete" -> {
            if (!operation.optBoolean("confirm")) {
                throw launcherFailure(
                    "confirmation_required",
                    "pageDelete requires confirm true",
                )
            }
            val target = page(operation.getString("pageId"))
            if (target.locked) {
                throw launcherFailure("page_locked", "Page is locked")
            }
            if (target.widgets.any { it.locked }) {
                throw launcherFailure(
                    "widget_locked",
                    "Page contains a locked widget; unlock it first",
                )
            }
            if (configuration.pages.size <= MINIMUM_PAGE_COUNT) {
                throw launcherFailure(
                    "last_page", "The last page cannot be deleted",
                )
            }
            val axis = configuration.pages.pageDeletionAxis(target)
            val remaining = configuration.pages
                .filterNot { it.id == target.id }
                .compactPageCoordinatesAfterDeletion(target, axis)
            DikcizProfiles.withPageRemoved(
                configuration.copy(
                    homePageID = if (configuration.homePageID == target.id) {
                        remaining.first().id
                    } else {
                        configuration.homePageID
                    },
                    selectedPageID = if (configuration.selectedPageID == target.id) {
                        remaining.first().id
                    } else {
                        configuration.selectedPageID
                    },
                    pages = remaining,
                ),
                target.id,
            ) to JSONObject().put("deletedPageId", target.id)
                .put("deletedWidgetCount", target.widgets.size)
        }
        "pageRename" -> {
            val target = page(operation.getString("pageId"))
            if (target.locked) {
                throw launcherFailure("page_locked", "Page is locked")
            }
            val title = operation.getString("title")
            if (title.length > configuration.limits.maxTitleCharacters) {
                throw launcherFailure(
                    "validation_failed", "title exceeds the configured limit",
                )
            }
            configuration.replacePage(target.id) { it.copy(title = title) } to
                JSONObject().put("pageId", target.id)
        }
        "pageMove" -> {
            val target = page(operation.getString("pageId"))
            if (target.locked) {
                throw launcherFailure("page_locked", "Page is locked")
            }
            val direction = PageMoveDirection.entries.firstOrNull {
                it.persistedValue == operation.optString("direction")
            } ?: throw launcherFailure(
                "validation_failed", "direction must be left, right, up or down",
            )
            val neighbour = configuration.adjacentPage(target, direction)
                ?: throw launcherFailure(
                    "page_move_unavailable", "No page sits in that direction",
                )
            if (neighbour.locked) {
                throw launcherFailure("page_locked", "Neighbouring page is locked")
            }
            configuration.withExchangedPagePositions(target, neighbour) to
                JSONObject().put("pageId", target.id)
        }
        "pageLock" -> {
            val target = page(operation.getString("pageId"))
            configuration.replacePage(target.id) {
                it.copy(locked = operation.getBoolean("locked"))
            } to JSONObject().put("pageId", target.id)
        }
        "setHomePage" -> {
            val target = page(operation.getString("pageId"))
            configuration.copy(
                homePageID = target.id,
                quarantinedSelectionState =
                    configuration.quarantinedSelectionState?.copy(
                        homeExplicitlyChanged = true,
                    ),
            ) to JSONObject().put("homePageId", target.id)
        }
        "selectPage" -> {
            val target = page(operation.getString("pageId"))
            configuration.copy(
                selectedPageID = target.id,
                quarantinedSelectionState =
                    configuration.quarantinedSelectionState?.copy(
                        selectionExplicitlyChanged = true,
                    ),
            ) to JSONObject().put("selectedPageId", target.id)
        }
        "widgetAdd" -> {
            val target = page(
                operation.optString("pageId", configuration.selectedPageID),
            )
            if (target.locked) {
                throw launcherFailure("page_locked", "Widget target page is locked")
            }
            val widgetType = operation.getString("widgetType")
            if (widgetType ==
                DikcizCategoriesWidgetMigration.CATEGORIES_WIDGET_TYPE
            ) {
                throw launcherFailure(
                    "validation_failed",
                    DikcizCategoriesWidgetMigration.REMOVED_MESSAGE,
                )
            }
            val templatePackage = if (operation.has("packageId")) {
                try {
                    homeConfigStore.loadHtmlWidgetPackage(
                        operation.getString("packageId"),
                    )
                } catch (exception: HomeConfigException) {
                    throw launcherFailure(
                        "widget_package_unavailable",
                        exception.message.orEmpty(),
                        cause = exception,
                    )
                }
            } else {
                null
            }
            val placement = DikcizGridLayoutEngine.placePreferredSpan(
                grid = configuration.nativeGrid,
                occupied = target.occupiedCells(),
                preferred = templatePackage?.defaultSpan
                    ?: automationWidgetSpan(widgetType),
                requireLatticeSpan = widgetType ==
                    DikcizAutomationControlPlane.WIDGET_TYPE_APP_GROUP,
            )
            if (placement is DikcizGridPlacement.Rejected) {
                throw gridFailure(placement.failure)
            }
            val cell = (placement as DikcizGridPlacement.Placed).rectangle
            val built = buildAutomationWidget(
                widgetType, cell, operation, templatePackage,
            )
            // ID generation checks the saved configuration; within
            // one batch earlier adds are not saved yet, so enforce
            // uniqueness against the in-memory result too.
            val widget = if (configuration.pages.any { page ->
                    page.widgets.any { it.id == built.id }
                } || built.id.lowercase() in configuration.quarantinedIds()
            ) {
                val uniqueId = built.id + "-" +
                    java.util.UUID.randomUUID().toString().take(8)
                when (built) {
                    is HtmlHomeWidget -> built.copy(id = uniqueId)
                    is AppHomeWidget -> built.copy(id = uniqueId)
                    is AppGroupHomeWidget -> built.copy(id = uniqueId)
                    is ProviderHomeWidget -> built.copy(id = uniqueId)
                    is SuggestionsHomeWidget -> built.copy(id = uniqueId)
                    is QuarantinedHomeWidget -> throw launcherFailure(
                        "item_quarantined",
                        "Quarantined widget cannot be added",
                    )
                }
            } else {
                built
            }
            configuration.replacePage(target.id) {
                it.copy(widgets = it.widgets + widget)
            }.copy(selectedPageID = target.id) to
                JSONObject().put("widgetId", widget.id)
                    .put("pageId", target.id)
        }
        "widgetDelete" -> {
            if (!operation.optBoolean("confirm")) {
                throw launcherFailure(
                    "confirmation_required",
                    "widgetDelete requires confirm true",
                )
            }
            val (owner, widget) = widgetTarget()
            if (widget is QuarantinedHomeWidget) {
                throw launcherFailure(
                    "item_quarantined",
                    "Quarantined widget must be removed from Home",
                )
            }
            if (owner.locked) {
                throw launcherFailure("page_locked", "Page is locked")
            }
            if (widget.locked) {
                throw launcherFailure("widget_locked", "Widget is locked")
            }
            configuration.replacePage(owner.id) { currentPage ->
                currentPage.copy(
                    widgets = currentPage.widgets.filterNot { it.id == widget.id },
                )
            } to JSONObject().put("deletedWidgetId", widget.id)
        }
        "widgetPatch" -> {
            val (owner, widget) = widgetTarget()
            if (widget is QuarantinedHomeWidget) {
                throw launcherFailure(
                    "item_quarantined",
                    "Quarantined widget cannot be patched",
                )
            }
            val patchFields = listOf(
                "title", "enabled", "locked", "style", "component",
                "displayStyle", "components", "showTitle",
                "showWhyLabels", "maxCount", "autoSort",
                "ranking",
                "layoutMode", "size", "options",
            ).filter(operation::has)
            val isUnlockOnly = patchFields == listOf("locked") &&
                !operation.getBoolean("locked")
            if (owner.locked) {
                throw launcherFailure("page_locked", "Page is locked")
            }
            if (widget.locked && !isUnlockOnly) {
                throw launcherFailure("widget_locked", "Widget is locked")
            }
            val parsedStyle = if (operation.has("style") &&
                !operation.isNull("style")
            ) {
                try {
                    DikcizStyleCodec.parseOptionalStyle(
                        operation, "layoutApply widgetPatch",
                    ) ?: throw launcherFailure(
                        "validation_failed", "style must be an object or null",
                    )
                } catch (exception: HomeConfigException) {
                    throw launcherFailure(
                        "validation_failed", exception.message.orEmpty(),
                        cause = exception,
                    )
                }
            } else {
                null
            }
            var patched = patchWidgetFields(widget, operation, parsedStyle)
            validatedPatchResizeCell(
                configuration, owner, widget, operation,
            )?.let { cell -> patched = patched.withCell(cell) }
            configuration.replacePage(owner.id) { currentPage ->
                currentPage.replaceWidget(widget.id) { patched }
            } to JSONObject().put("widgetId", widget.id)
        }
        "widgetMove", "widgetResize" -> {
            val (owner, widget) = widgetTarget()
            if (widget is QuarantinedHomeWidget) {
                throw launcherFailure(
                    "item_quarantined",
                    "Quarantined widget cannot be moved",
                )
            }
            if (owner.locked) {
                throw launcherFailure("page_locked", "Page is locked")
            }
            if (widget.locked) {
                throw launcherFailure("widget_locked", "Widget is locked")
            }
            val cellJson = operation.getJSONObject("cell")
            val requested = DikcizGridRectangle(
                column = cellJson.getInt("column"),
                row = cellJson.getInt("row"),
                columnSpan = cellJson.getInt("columnSpan"),
                rowSpan = cellJson.getInt("rowSpan"),
            )
            val placement = DikcizGridLayoutEngine.moveCandidate(
                grid = configuration.nativeGrid,
                occupied = owner.occupiedCells(),
                current = widget.cell,
                target = requested,
            )
            if (placement is DikcizGridPlacement.Rejected) {
                throw gridFailure(placement.failure)
            }
            val cell = (placement as DikcizGridPlacement.Placed).rectangle
            configuration.replacePage(owner.id) { currentPage ->
                currentPage.replaceWidget(widget.id) { it.withCell(cell) }
            } to JSONObject().put("widgetId", widget.id)
        }
        "gridSet" -> {
            val grid = DikcizNativeGrid(
                columns = operation.getInt("columns"),
                rows = operation.getInt("rows"),
                gapDP = operation.optInt(
                    "gapDp", configuration.nativeGrid.gapDP,
                ),
                outerPaddingDP = operation.optInt(
                    "outerPaddingDp", configuration.nativeGrid.outerPaddingDP,
                ),
            )
            val resized = reflowNativeGrid(configuration, grid)
            resized to JSONObject()
                .put("evictedWidgets", evictedGridWidgets(configuration, resized))
        }
        "themeApply" -> {
            val themeId = operation.getString("themeId")
            val catalog = try {
                dikcizThemeStore.loadCatalog()
            } catch (exception: HomeConfigException) {
                throw launcherFailure(
                    "theme_catalogue_unavailable", exception.message.orEmpty(),
                    cause = exception,
                )
            }
            val theme = catalog.themes.firstOrNull { it.id == themeId }
                ?: throw launcherFailure(
                    "theme_not_found", "Theme does not exist in the catalogue",
                )
            val lockedStyles = configuration.pages.flatMap { page ->
                page.widgets
                    .filter { widget -> page.locked || widget.locked }
                    .mapNotNull { widget ->
                        widget.style?.let { style -> widget.id to style }
                    }
            }.toMap()
            val themed = configuration.applyTheme(theme)
            themed.copy(
                pages = themed.pages.map { page ->
                    page.copy(
                        widgets = page.widgets.map { widget ->
                            lockedStyles[widget.id]?.let { style ->
                                widget.withStyle(style)
                            } ?: widget
                        },
                    )
                },
            ) to JSONObject().put("themeId", theme.id)
                .put("preservedStyleOverrides", lockedStyles.size)
        }
        else -> throw launcherFailure(
            "validation_failed", "unknown layout operation $op",
        )
    }
}

internal fun DikcizHomeActivity.pageManageAutomation(command: DikcizAutomationCommand): JSONObject {
    val request = command.request
    val action = request.getString(DikcizAutomationControlPlane.KEY_ACTION)
    val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    return when (action) {
        DikcizAutomationControlPlane.ACTION_CREATE -> createAutomationPage(request, configuration)
        DikcizAutomationControlPlane.ACTION_DELETE -> deleteAutomationPage(request)
        DikcizAutomationControlPlane.ACTION_RENAME -> {
            val pageID = request.getString(DikcizAutomationControlPlane.KEY_PAGE_ID)
            val title = request.getString(DikcizAutomationControlPlane.KEY_TITLE)
            mutateAutomationPage(pageID, action) { current, page ->
                if (page.locked) throw launcherFailure("page_locked", "Page is locked")
                if (title.length > current.limits.maxTitleCharacters) {
                    throw launcherFailure("validation_failed", "title exceeds the configured limit")
                }
                current.replacePage(pageID) { it.copy(title = title) }
            }
        }
        DikcizAutomationControlPlane.ACTION_MOVE -> {
            val pageID = request.getString(DikcizAutomationControlPlane.KEY_PAGE_ID)
            val direction = PageMoveDirection.entries.first {
                it.persistedValue == request.getString(DikcizAutomationControlPlane.KEY_DIRECTION)
            }
            mutateAutomationPage(pageID, action) { current, page ->
                if (page.locked) throw launcherFailure("page_locked", "Page is locked")
                val neighbour = current.adjacentPage(page, direction)
                    ?: throw launcherFailure("page_move_unavailable", "No page sits in that direction")
                if (neighbour.locked) throw launcherFailure("page_locked", "Neighbouring page is locked")
                current.withExchangedPagePositions(page, neighbour)
            }
        }
        DikcizAutomationControlPlane.ACTION_LOCK -> {
            val pageID = request.getString(DikcizAutomationControlPlane.KEY_PAGE_ID)
            val locked = request.getBoolean(DikcizAutomationControlPlane.KEY_LOCKED)
            mutateAutomationPage(pageID, action) { current, _ ->
                current.replacePage(pageID) { it.copy(locked = locked) }
            }
        }
        DikcizAutomationControlPlane.ACTION_SET_HOME -> {
            val pageID = request.getString(DikcizAutomationControlPlane.KEY_PAGE_ID)
            mutateAutomationPage(pageID, action) { current, _ ->
                current.copy(
                    homePageID = pageID,
                    quarantinedSelectionState =
                        current.quarantinedSelectionState?.copy(
                            homeExplicitlyChanged = true,
                        ),
                )
            }
        }
        else -> throw automationFailure("unsupported pageManage action")
    }
}

internal fun DikcizHomeActivity.mutateAutomationPage(
    pageID: String,
    action: String,
    transform: (HomeConfiguration, HomePage) -> HomeConfiguration,
): JSONObject {
    if (!updateConfiguration { current ->
            val page = current.pages.firstOrNull { it.id == pageID }
                ?: throw launcherFailure("page_not_found", "Page does not exist")
            transform(current, page)
        }
    ) {
        throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
    }
    val saved = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    val page = saved.pages.first { it.id == pageID }
    dikcizLogger.info(EVENT_PAGE_MANAGED, mapOf(FIELD_PAGE_ID to pageID, FIELD_ACTION to action))
    return pageManageDocument(saved, page, action)
}

internal fun DikcizHomeActivity.createAutomationPage(request: JSONObject, configuration: HomeConfiguration): JSONObject {
    val referenceID = request.optString(
        DikcizAutomationControlPlane.KEY_PAGE_ID,
        configuration.selectedPageID,
    )
    val axis = if (request.optString(DikcizAutomationControlPlane.KEY_AXIS, "horizontal") == "vertical") {
        PageNavigationAxis.Vertical
    } else {
        PageNavigationAxis.Horizontal
    }
    val side = if (request.optString(DikcizAutomationControlPlane.KEY_SIDE, "after") == "before") {
        PageInsertionSide.Before
    } else {
        PageInsertionSide.After
    }
    val title = if (request.has(DikcizAutomationControlPlane.KEY_TITLE)) {
        request.getString(DikcizAutomationControlPlane.KEY_TITLE)
    } else {
        getString(R.string.dikciz_new_page)
    }
    var createdPage: HomePage? = null
    if (!updateConfiguration { current ->
            val reference = current.pages.firstOrNull { it.id == referenceID }
                ?: throw launcherFailure("page_not_found", "Reference page does not exist")
            if (reference.locked) throw launcherFailure("page_locked", "Reference page is locked")
            if (title.length > current.limits.maxTitleCharacters) {
                throw launcherFailure("validation_failed", "title exceeds the configured limit")
            }
            if (current.pages.size + current.quarantinedPages.size >=
                current.limits.maxPages
            ) {
                throw launcherFailure("page_limit", "Page limit reached")
            }
            val insertion = current.pageRailInsertion(reference, axis, side)
            if (insertion.position.column >= current.limits.maxPages ||
                insertion.position.row >= current.limits.maxPages ||
                insertion.pages.any { page ->
                    page.position.column >= current.limits.maxPages ||
                        page.position.row >= current.limits.maxPages
                }
            ) {
                throw launcherFailure("page_limit", "Page limit reached")
            }
            val page = HomePage(
                id = newPageID(),
                title = title,
                position = insertion.position,
                widgets = emptyList(),
            )
            createdPage = page
            DikcizProfiles.withPageAddedToActiveProfile(
                current.copy(
                    selectedPageID = page.id,
                    pages = insertion.pages + page,
                ),
                page.id,
            )
        }
    ) {
        throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
    }
    val saved = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    val page = createdPage ?: throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
    dikcizLogger.info(EVENT_PAGE_MANAGED, mapOf(FIELD_PAGE_ID to page.id, FIELD_ACTION to "create"))
    return pageManageDocument(saved, page, DikcizAutomationControlPlane.ACTION_CREATE)
}

internal fun DikcizHomeActivity.deleteAutomationPage(request: JSONObject): JSONObject {
    if (!request.optBoolean(DikcizAutomationControlPlane.KEY_CONFIRM)) {
        throw launcherFailure("confirmation_required", "pageManage delete requires confirm true")
    }
    val pageID = request.getString(DikcizAutomationControlPlane.KEY_PAGE_ID)
    var deletedWidgetCount = 0
    if (!updateConfiguration(
            discardQuarantined = request.optBoolean(
                "discardQuarantined",
                false,
            ),
        ) { current ->
            val page = current.pages.firstOrNull { it.id == pageID }
                ?: throw launcherFailure("page_not_found", "Page does not exist")
            if (page.locked) throw launcherFailure("page_locked", "Page is locked")
            if (page.widgets.any { it.locked }) {
                throw launcherFailure("widget_locked", "Page contains a locked widget; unlock it first")
            }
            if (current.pages.size <= MINIMUM_PAGE_COUNT) {
                throw launcherFailure("last_page", "The last page cannot be deleted")
            }
            deletedWidgetCount = page.widgets.size
            val deletionAxis = current.pages.pageDeletionAxis(page)
            val remainingPages = current.pages
                .filterNot { candidate -> candidate.id == page.id }
                .compactPageCoordinatesAfterDeletion(page, deletionAxis)
            DikcizProfiles.withPageRemoved(
                current.copy(
                    homePageID = if (current.homePageID == page.id) {
                        remainingPages.first().id
                    } else {
                        current.homePageID
                    },
                    selectedPageID = if (current.selectedPageID == page.id) {
                        remainingPages.first().id
                    } else {
                        current.selectedPageID
                    },
                    pages = remainingPages,
                ),
                page.id,
            )
        }
    ) {
        throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
    }
    val saved = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    dikcizLogger.info(EVENT_PAGE_MANAGED, mapOf(FIELD_PAGE_ID to pageID, FIELD_ACTION to "delete"))
    return JSONObject()
        .put(DikcizAutomationControlPlane.KEY_ACTION, DikcizAutomationControlPlane.ACTION_DELETE)
        .put("deletedPageId", pageID)
        .put("deletedWidgetCount", deletedWidgetCount)
        .put("homePageId", saved.homePageID)
        .put("selectedPageId", saved.selectedPageID)
        .put("pageCount", saved.pages.size)
}

internal fun DikcizHomeActivity.widgetManageAutomation(command: DikcizAutomationCommand): JSONObject {
    val request = command.request
    val action = request.getString(DikcizAutomationControlPlane.KEY_ACTION)
    val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    val address = request.getString(DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS)
    val target = configuration.widgetTarget(address)
        ?: throw launcherFailure("widget_not_found", "Widget address does not exist")
    return when (action) {
        DikcizAutomationControlPlane.ACTION_DELETE -> {
            if (!request.optBoolean(DikcizAutomationControlPlane.KEY_CONFIRM)) {
                throw launcherFailure("confirmation_required", "widgetManage delete requires confirm true")
            }
            var deletedTitle: String? = ""
            var deletedType = ""
            if (!updateConfiguration { current ->
                    val page = current.pages.firstOrNull { it.id == target.pageID }
                        ?: throw launcherFailure("widget_not_found", "Widget address does not exist")
                    val widget = page.findWidget(target.widgetID)
                        ?: throw launcherFailure("widget_not_found", "Widget address does not exist")
                    if (widget is QuarantinedHomeWidget) {
                        throw launcherFailure(
                            "item_quarantined",
                            "Quarantined widget must be removed from Home",
                        )
                    }
                    if (page.locked) throw launcherFailure("page_locked", "Page is locked")
                    if (widget.locked) throw launcherFailure("widget_locked", "Widget is locked")
                    // Mutation echo redaction: deleting by
                    // address must not return a hidden placed
                    // widget's (custom) title without hidden
                    // authority, matching widgetGet.
                    deletedTitle = DikcizWebWidgetContext.mutationTitleEcho(
                        widget,
                        current.frecency.hiddenPackages,
                        DikcizActorPipeline.maySeeHidden(command.actor),
                    )
                    deletedType = widget.typeReferenceValue()
                    current.replacePage(page.id) { currentPage ->
                        currentPage.copy(
                            widgets = currentPage.widgets.filterNot { it.id == widget.id },
                        )
                    }
                }
            ) {
                throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
            }
            dikcizLogger.info(EVENT_WIDGET_MANAGED, mapOf(FIELD_WIDGET_ID to target.widgetID, FIELD_ACTION to action))
            JSONObject()
                .put(DikcizAutomationControlPlane.KEY_ACTION, action)
                .put("deletedWidgetAddress", address)
                .put("deletedWidgetId", target.widgetID)
                .put(DikcizAutomationControlPlane.KEY_PAGE_ID, target.pageID)
                .put(
                    DikcizAutomationControlPlane.KEY_TITLE,
                    deletedTitle ?: JSONObject.NULL,
                )
                .put("type", deletedType)
        }
        DikcizAutomationControlPlane.ACTION_PATCH -> patchAutomationWidget(request, target, action)
        DikcizAutomationControlPlane.ACTION_SAVE_TO_LIBRARY -> {
            val page = configuration.pages.first { it.id == target.pageID }
            val widget = page.widgets.first { it.id == target.widgetID }
            if (widget is QuarantinedHomeWidget) {
                throw launcherFailure(
                    "item_quarantined",
                    "Quarantined widget cannot be saved to the library",
                )
            }
            val htmlWidget = widget as? HtmlHomeWidget
                ?: throw launcherFailure("validation_failed", "saveToLibrary requires an HTML widget")
            val packageID = request.getString(DikcizAutomationControlPlane.KEY_PACKAGE_ID)
            val existingIDs = try {
                homeConfigStore.htmlWidgetPackages().map { it.id }.toSet()
            } catch (exception: HomeConfigException) {
                throw launcherFailure("widget_library_unavailable", exception.message.orEmpty(), cause = exception)
            }
            if (packageID in existingIDs && !request.optBoolean(DikcizAutomationControlPlane.KEY_CONFIRM)) {
                throw launcherFailure(
                    "confirmation_required",
                    "Widget package $packageID already exists; pass confirm true to replace it",
                )
            }
            val savedPackage = try {
                homeConfigStore.saveHtmlWidgetPackage(htmlWidget, packageID)
            } catch (exception: HomeConfigException) {
                throw launcherFailure("widget_library_unavailable", exception.message.orEmpty(), cause = exception)
            }
            dikcizLogger.info(EVENT_WIDGET_MANAGED, mapOf(FIELD_WIDGET_ID to target.widgetID, FIELD_ACTION to action))
            JSONObject()
                .put(DikcizAutomationControlPlane.KEY_ACTION, action)
                .put(DikcizAutomationControlPlane.KEY_PACKAGE_ID, savedPackage.id)
                .put(DikcizAutomationControlPlane.KEY_TITLE, savedPackage.title)
                .put("replaced", packageID in existingIDs)
                .put(
                    "defaultSpan",
                    JSONObject()
                        .put(DikcizAutomationControlPlane.KEY_COLUMN_SPAN, savedPackage.defaultSpan.columnSpan)
                        .put(DikcizAutomationControlPlane.KEY_ROW_SPAN, savedPackage.defaultSpan.rowSpan),
                )
                .put("heightMode", savedPackage.defaultHeightMode.persistedValue)
        }
        else -> throw automationFailure("unsupported widgetManage action")
    }
}

internal fun DikcizHomeActivity.patchAutomationWidget(
    request: JSONObject,
    target: DikcizWidgetTarget,
    action: String,
): JSONObject {
    val patchFields = listOf(
        DikcizAutomationControlPlane.KEY_TITLE,
        DikcizAutomationControlPlane.KEY_ENABLED,
        DikcizAutomationControlPlane.KEY_LOCKED,
        DikcizAutomationControlPlane.KEY_STYLE,
        DikcizAutomationControlPlane.KEY_COMPONENT,
        DikcizAutomationControlPlane.KEY_DISPLAY_STYLE,
        DikcizAutomationControlPlane.KEY_COMPONENTS,
        DikcizAutomationControlPlane.KEY_SHOW_TITLE,
        DikcizAutomationControlPlane.KEY_SHOW_WHY_LABELS,
        DikcizAutomationControlPlane.KEY_MAX_COUNT,
        DikcizAutomationControlPlane.KEY_AUTO_SORT,
        DikcizAutomationControlPlane.KEY_RANKING,
        DikcizAutomationControlPlane.KEY_SIZE,
        DikcizAutomationControlPlane.KEY_OPTIONS,
    ).filter(request::has)
    val isUnlockOnly = patchFields == listOf(DikcizAutomationControlPlane.KEY_LOCKED) &&
        !request.getBoolean(DikcizAutomationControlPlane.KEY_LOCKED)
    val parsedStyle: DikcizStyle? = if (request.has(DikcizAutomationControlPlane.KEY_STYLE) &&
        !request.isNull(DikcizAutomationControlPlane.KEY_STYLE)
    ) {
        try {
            DikcizStyleCodec.parseOptionalStyle(request, "widgetManage patch")
                ?: throw launcherFailure("validation_failed", "style must be an object or null")
        } catch (exception: HomeConfigException) {
            throw launcherFailure("validation_failed", exception.message.orEmpty(), cause = exception)
        }
    } else {
        null
    }
    if (!updateConfiguration { current ->
            val page = current.pages.firstOrNull { it.id == target.pageID }
                ?: throw launcherFailure("widget_not_found", "Widget address does not exist")
            val widget = page.findWidget(target.widgetID)
                ?: throw launcherFailure("widget_not_found", "Widget address does not exist")
            if (widget is QuarantinedHomeWidget) {
                throw launcherFailure(
                    "item_quarantined",
                    "Quarantined widget cannot be patched",
                )
            }
            if (page.locked) throw launcherFailure("page_locked", "Page is locked")
            if (widget.locked && !isUnlockOnly) {
                throw launcherFailure("widget_locked", "Widget is locked")
            }
            if (request.has(DikcizAutomationControlPlane.KEY_TITLE) &&
                request.getString(DikcizAutomationControlPlane.KEY_TITLE).length >
                current.limits.maxTitleCharacters
            ) {
                throw launcherFailure("validation_failed", "title exceeds the configured limit")
            }
            var patched = patchWidgetFields(widget, request, parsedStyle)
            validatedPatchResizeCell(current, page, widget, request)
                ?.let { cell -> patched = patched.withCell(cell) }
            current.replacePage(page.id) { currentPage ->
                currentPage.replaceWidget(widget.id) { patched }
            }
        }
    ) {
        throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
    }
    val saved = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    val savedPage = saved.pages.first { it.id == target.pageID }
    val savedWidget = savedPage.widgets.first { it.id == target.widgetID }
    dikcizLogger.info(EVENT_WIDGET_MANAGED, mapOf(FIELD_WIDGET_ID to target.widgetID, FIELD_ACTION to action))
    return enrichedWidgetDocument(savedPage, savedWidget)
        .put(DikcizAutomationControlPlane.KEY_ACTION, action)
}

internal fun DikcizHomeActivity.patchWidgetFields(
    widget: HomeWidget,
    request: JSONObject,
    parsedStyle: DikcizStyle?,
): HomeWidget {
    if (widget is QuarantinedHomeWidget) {
        throw launcherFailure(
            "item_quarantined",
            "Quarantined widget cannot be patched",
        )
    }
    val title = if (request.has(DikcizAutomationControlPlane.KEY_TITLE)) {
        request.getString(DikcizAutomationControlPlane.KEY_TITLE)
    } else {
        widget.title
    }
    val enabled = if (request.has(DikcizAutomationControlPlane.KEY_ENABLED)) {
        request.getBoolean(DikcizAutomationControlPlane.KEY_ENABLED)
    } else {
        widget.enabled
    }
    val locked = if (request.has(DikcizAutomationControlPlane.KEY_LOCKED)) {
        request.getBoolean(DikcizAutomationControlPlane.KEY_LOCKED)
    } else {
        widget.locked
    }
    val style = if (request.has(DikcizAutomationControlPlane.KEY_STYLE)) parsedStyle else widget.style
    fun rejectField(field: String, type: String): Nothing {
        throw launcherFailure("validation_failed", "$field is not valid for $type widgets")
    }
    fun suggestionsMaxCountPatch(
        widget: SuggestionsHomeWidget,
    ): Int? {
        if (!request.has(
                DikcizAutomationControlPlane.KEY_MAX_COUNT,
            )
        ) {
            return widget.maxCount
        }
        val effectiveLayout =
            if (request.has(
                    DikcizAutomationControlPlane.KEY_LAYOUT_MODE,
                )
            ) {
                try {
                    DikcizSuggestionsWidgetCodec.parseLayoutMode(
                        request, "widgetManage patch",
                    )
                } catch (exception: HomeConfigException) {
                    throw launcherFailure(
                        "validation_failed",
                        exception.message.orEmpty(),
                        cause = exception,
                    )
                }
            } else {
                widget.layoutMode
            }
        return try {
            DikcizSuggestionsWidgetCodec.parseMaxCount(
                request, "widgetManage patch", effectiveLayout,
            )
        } catch (exception: HomeConfigException) {
            throw launcherFailure(
                "validation_failed",
                exception.message.orEmpty(),
                cause = exception,
            )
        }
    }
    fun rejectSuggestionsFields(type: String) {
        if (request.has(
                DikcizAutomationControlPlane.KEY_SHOW_WHY_LABELS,
            )
        ) {
            rejectField("showWhyLabels", type)
        }
        if (request.has(DikcizAutomationControlPlane.KEY_MAX_COUNT)) {
            rejectField("maxCount", type)
        }
        if (request.has(DikcizAutomationControlPlane.KEY_RANKING)) {
            rejectField("ranking", type)
        }
        if (request.has(
                DikcizAutomationControlPlane.KEY_LAYOUT_MODE,
            )
        ) {
            rejectField("layoutMode", type)
        }
    }
    if (request.has(DikcizAutomationControlPlane.KEY_AUTO_SORT) &&
        widget !is AppGroupHomeWidget
    ) {
        rejectField("autoSort", "non-appGroup")
    }
    // DW-1: the categories widget's own fields fail closed
    // for every widget type, placed legacy copies included.
    if (request.has(DikcizAutomationControlPlane.KEY_TOP_COUNT) ||
        request.has(DikcizAutomationControlPlane.KEY_SHOW_SEARCH)
    ) {
        throw launcherFailure(
            "validation_failed",
            DikcizCategoriesWidgetMigration.REMOVED_FIELD_MESSAGE,
        )
    }
    val patched = when (widget) {
        is HtmlHomeWidget -> {
            if (request.has(DikcizAutomationControlPlane.KEY_COMPONENT)) rejectField("component", "html")
            rejectSuggestionsFields("html")
            if (request.has(DikcizAutomationControlPlane.KEY_DISPLAY_STYLE)) rejectField("displayStyle", "html")
            if (request.has(DikcizAutomationControlPlane.KEY_COMPONENTS)) rejectField("components", "html")
            widget.copy(
                title = title,
                enabled = enabled,
                locked = locked,
                style = style,
                showTitle = if (
                    request.has(DikcizAutomationControlPlane.KEY_SHOW_TITLE)
                ) {
                    request.getBoolean(
                        DikcizAutomationControlPlane.KEY_SHOW_TITLE,
                    )
                } else {
                    widget.showTitle
                },
            )
        }
        is AppHomeWidget -> {
            if (request.has(DikcizAutomationControlPlane.KEY_SHOW_TITLE)) rejectField("showTitle", "app")
            rejectSuggestionsFields("app")
            if (request.has(DikcizAutomationControlPlane.KEY_COMPONENTS)) rejectField("components", "app")
            widget.copy(
                title = title,
                component = if (request.has(DikcizAutomationControlPlane.KEY_COMPONENT)) {
                    request.getString(DikcizAutomationControlPlane.KEY_COMPONENT)
                } else {
                    widget.component
                },
                displayStyle = if (request.has(DikcizAutomationControlPlane.KEY_DISPLAY_STYLE)) {
                    AppWidgetDisplayStyle.fromPersistedValue(
                        request.getString(DikcizAutomationControlPlane.KEY_DISPLAY_STYLE),
                    ) ?: throw launcherFailure("validation_failed", "unknown displayStyle")
                } else {
                    widget.displayStyle
                },
                enabled = enabled,
                locked = locked,
                style = style,
            )
        }
        is AppGroupHomeWidget -> {
            if (request.has(DikcizAutomationControlPlane.KEY_SHOW_TITLE)) rejectField("showTitle", "appGroup")
            rejectSuggestionsFields("appGroup")
            if (request.has(DikcizAutomationControlPlane.KEY_COMPONENT)) rejectField("component", "appGroup")
            if (request.has(DikcizAutomationControlPlane.KEY_DISPLAY_STYLE)) rejectField("displayStyle", "appGroup")
            widget.copy(
                title = title,
                autoSort = if (request.has(DikcizAutomationControlPlane.KEY_AUTO_SORT)) {
                    if (request.isNull(DikcizAutomationControlPlane.KEY_AUTO_SORT)) {
                        null
                    } else {
                        request.getBoolean(DikcizAutomationControlPlane.KEY_AUTO_SORT)
                    }
                } else {
                    widget.autoSort
                },
                components = if (request.has(DikcizAutomationControlPlane.KEY_COMPONENTS)) {
                    val components = request.getJSONArray(DikcizAutomationControlPlane.KEY_COMPONENTS)
                    (0 until components.length()).map(components::getString)
                } else {
                    widget.components
                },
                enabled = enabled,
                locked = locked,
                style = style,
            )
        }
        is ProviderHomeWidget -> {
            if (request.has(DikcizAutomationControlPlane.KEY_SHOW_TITLE)) rejectField("showTitle", "provider")
            rejectSuggestionsFields("provider")
            if (request.has(DikcizAutomationControlPlane.KEY_COMPONENT)) rejectField("component", "provider")
            if (request.has(DikcizAutomationControlPlane.KEY_DISPLAY_STYLE)) rejectField("displayStyle", "provider")
            if (request.has(DikcizAutomationControlPlane.KEY_COMPONENTS)) rejectField("components", "provider")
            widget.copy(title = title, enabled = enabled, locked = locked, style = style)
        }
        is SuggestionsHomeWidget -> {
            if (request.has(DikcizAutomationControlPlane.KEY_SHOW_TITLE)) rejectField("showTitle", "suggestions")
            if (request.has(DikcizAutomationControlPlane.KEY_COMPONENT)) rejectField("component", "suggestions")
            if (request.has(DikcizAutomationControlPlane.KEY_DISPLAY_STYLE)) rejectField("displayStyle", "suggestions")
            if (request.has(DikcizAutomationControlPlane.KEY_COMPONENTS)) rejectField("components", "suggestions")
            widget.copy(
                title = title,
                enabled = enabled,
                locked = locked,
                style = style,
                showWhyLabels = if (
                    request.has(
                        DikcizAutomationControlPlane
                            .KEY_SHOW_WHY_LABELS,
                    )
                ) {
                    request.getBoolean(
                        DikcizAutomationControlPlane
                            .KEY_SHOW_WHY_LABELS,
                    )
                } else {
                    widget.showWhyLabels
                },
                maxCount = suggestionsMaxCountPatch(widget),
                ranking = if (
                    request.has(
                        DikcizAutomationControlPlane.KEY_RANKING,
                    )
                ) {
                    try {
                        DikcizSuggestionsWidgetCodec.parseRanking(
                            request, "widgetManage patch",
                        )
                    } catch (exception: HomeConfigException) {
                        throw launcherFailure(
                            "validation_failed",
                            exception.message.orEmpty(),
                            cause = exception,
                        )
                    }
                } else {
                    widget.ranking
                },
                layoutMode = if (
                    request.has(
                        DikcizAutomationControlPlane
                            .KEY_LAYOUT_MODE,
                    )
                ) {
                    try {
                        DikcizSuggestionsWidgetCodec
                            .parseLayoutMode(
                                request, "widgetManage patch",
                            )
                    } catch (exception: HomeConfigException) {
                        throw launcherFailure(
                            "validation_failed",
                            exception.message.orEmpty(),
                            cause = exception,
                        )
                    }
                } else {
                    widget.layoutMode
                },
            )
        }
        is QuarantinedHomeWidget -> throw launcherFailure(
            "item_quarantined",
            "Quarantined widget cannot be patched",
        )
    }
    // Unified options (0.75.0) apply on top of the
    // type-specific fields; provider widgets and
    // app columns reject inside applyOptions.
    val optionsPatch = try {
        DikcizWidgetOptionsCodec.parseOptionsPatch(
            request, "widgetManage patch",
        )
    } catch (exception: HomeConfigException) {
        throw launcherFailure(
            "validation_failed", exception.message.orEmpty(),
            cause = exception,
        )
    } ?: return patched
    return try {
        DikcizWidgetOptionsCodec.applyOptions(patched, optionsPatch)
    } catch (exception: HomeConfigException) {
        throw launcherFailure(
            "validation_failed", exception.message.orEmpty(),
            cause = exception,
        )
    }
}

/**
 * The cell a patch `size` asks for, validated against the
 * grid and collisions exactly like `widgetResize`
 * (anchored at the widget's current column/row; either
 * span may be omitted). Null when the patch has no size.
 */

internal fun DikcizHomeActivity.themeApplyAutomation(command: DikcizAutomationCommand): JSONObject {
    val themeID = command.request.getString(DikcizAutomationControlPlane.KEY_THEME_ID)
    val catalog = try {
        dikcizThemeStore.loadCatalog()
    } catch (exception: HomeConfigException) {
        throw launcherFailure("theme_catalogue_unavailable", exception.message.orEmpty(), cause = exception)
    }
    val theme = catalog.themes.firstOrNull { it.id == themeID }
        ?: throw launcherFailure("theme_not_found", "Theme does not exist in the catalogue")
    var preservedStyleOverrides = 0
    if (!updateConfiguration { current ->
            val lockedStyles = current.pages.flatMap { page ->
                page.widgets
                    .filter { widget -> page.locked || widget.locked }
                    .mapNotNull { widget -> widget.style?.let { style -> widget.id to style } }
            }.toMap()
            preservedStyleOverrides = lockedStyles.size
            val themed = current.applyTheme(theme)
            themed.copy(
                pages = themed.pages.map { page ->
                    page.copy(
                        widgets = page.widgets.map { widget ->
                            lockedStyles[widget.id]?.let { style -> widget.withStyle(style) } ?: widget
                        },
                    )
                },
            )
        }
    ) {
        throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
    }
    val saved = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    dikcizLogger.info(EVENT_THEME_APPLIED, mapOf(FIELD_THEME_ID to theme.id))
    return JSONObject()
        .put(DikcizAutomationControlPlane.KEY_THEME_ID, theme.id)
        .put(DikcizAutomationControlPlane.KEY_TITLE, theme.title)
        .put("selectedThemeId", saved.selectedThemeID ?: JSONObject.NULL)
        .put("themeState", saved.themeState(catalog).persistedValue)
        .put("preservedStyleOverrides", preservedStyleOverrides)
}

/** Read-only discovery for launcher structure: templates, themes, fonts, wallpapers. */
internal fun DikcizHomeActivity.launcherCatalogueAutomation(): JSONObject {
    val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    val packages = try {
        homeConfigStore.htmlWidgetPackages()
    } catch (exception: HomeConfigException) {
        throw launcherFailure("widget_library_unavailable", exception.message.orEmpty(), cause = exception)
    }
    val catalog = try {
        dikcizThemeStore.loadCatalog()
    } catch (exception: HomeConfigException) {
        throw launcherFailure("theme_catalogue_unavailable", exception.message.orEmpty(), cause = exception)
    }
    val widgetPackages = JSONArray()
    packages.forEach { widgetPackage ->
        widgetPackages.put(
            JSONObject()
                .put(DikcizAutomationControlPlane.KEY_PACKAGE_ID, widgetPackage.id)
                .put(DikcizAutomationControlPlane.KEY_TITLE, widgetPackage.title)
                .put("description", widgetPackage.description)
                .put(
                    "defaultSpan",
                    JSONObject()
                        .put(DikcizAutomationControlPlane.KEY_COLUMN_SPAN, widgetPackage.defaultSpan.columnSpan)
                        .put(DikcizAutomationControlPlane.KEY_ROW_SPAN, widgetPackage.defaultSpan.rowSpan),
                )
                .put("heightMode", widgetPackage.defaultHeightMode.persistedValue),
        )
    }
    val themes = JSONArray()
    catalog.themes.forEach { theme ->
        themes.put(
            JSONObject()
                .put(DikcizAutomationControlPlane.KEY_THEME_ID, theme.id)
                .put(DikcizAutomationControlPlane.KEY_TITLE, theme.title)
                .put("selected", theme.id == configuration.selectedThemeID),
        )
    }
    return JSONObject()
        .put("widgetPackages", widgetPackages)
        .put("widgetTypes", JSONArray(listOf("html", "appGroup", "suggestions")))
        .put("themes", themes)
        .put("selectedThemeId", configuration.selectedThemeID ?: JSONObject.NULL)
        .put("themeState", configuration.themeState(catalog).persistedValue)
        .put("rejectedThemeCount", catalog.rejectedThemeCount)
        .put(
            "fonts",
            JSONObject()
                .put("bundled", JSONArray(DikcizBundledFont.entries.map { it.persistedValue }))
                .put("system", JSONArray(DikcizSystemFont.entries.map { it.persistedValue }))
                .put("local", JSONArray(localCatalogueFiles(homeConfigStore.fontDirectory) {
                    DikcizStyleCodec.isSupportedLocalFontFileName(it)
                })),
        )
        .put(
            "wallpapers",
            JSONArray(localCatalogueFiles(homeConfigStore.wallpaperDirectory) {
                DikcizLauncherBackgroundCodec.isSupportedWallpaperFileName(it)
            }),
        )
        .put(
            "limits",
            JSONObject()
                .put("maxPages", configuration.limits.maxPages)
                .put("maxWidgetsPerPage", configuration.limits.maxWidgetsPerPage)
                .put("maxTitleCharacters", configuration.limits.maxTitleCharacters),
        )
}

/** Installed Android app-widget providers, paged like the app catalogue. */
internal fun DikcizHomeActivity.providerCatalogueAutomation(command: DikcizAutomationCommand): JSONObject {
    val request = command.request
    val query = request.optString(DikcizAutomationControlPlane.KEY_QUERY, EMPTY_QUERY)
    val offset = request.optInt(DikcizAutomationControlPlane.KEY_OFFSET, 0)
    val limit = request.optInt(
        DikcizAutomationControlPlane.KEY_LIMIT,
        DikcizAutomationControlPlane.MAXIMUM_CATALOGUE_LIMIT,
    )
    val hidden = if (DikcizActorPipeline.maySeeHidden(command.actor)) {
        emptySet()
    } else {
        hiddenPackages()
    }
    val providers = appWidgetManager.installedProviders
        .filter { providerInfo -> providerInfo.provider.packageName != packageName }
        // Hidden apps' widget providers name the package too.
        .filter { providerInfo -> providerInfo.provider.packageName !in hidden }
        .map { providerInfo ->
            val label = widgetPickerCatalogue.providerWidgetTitle(providerInfo)
            providerInfo to label
        }
        .filter { (providerInfo, label) ->
            DikcizAppCatalogue.matchesQuery(query, label, providerInfo.provider.packageName)
        }
        .sortedWith(
            compareBy<Pair<AppWidgetProviderInfo, String>, String>(
                String.CASE_INSENSITIVE_ORDER,
            ) { it.second }
                .thenBy { it.first.provider.flattenToString() },
        )
    val page = providers.drop(offset).take(limit)
    val entries = JSONArray()
    page.forEach { (providerInfo, label) ->
        entries.put(
            JSONObject()
                .put(DikcizAutomationControlPlane.KEY_PROVIDER, providerInfo.provider.flattenToString())
                .put(KEY_PACKAGE_NAME, providerInfo.provider.packageName)
                .put(KEY_LABEL, label.take(MAXIMUM_APP_LABEL_CHARACTERS))
                // loadDescription, target cells and widget features are
                // API 31; older devices report null/0/false.
                .put("description", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    providerInfo.loadDescription(this)?.toString()
                        ?.take(MAXIMUM_APP_LABEL_CHARACTERS) ?: JSONObject.NULL
                } else {
                    JSONObject.NULL
                })
                .put("minWidthDp", providerInfo.minWidth)
                .put("minHeightDp", providerInfo.minHeight)
                .put("targetCellWidth", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    providerInfo.targetCellWidth
                } else {
                    0
                })
                .put("targetCellHeight", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    providerInfo.targetCellHeight
                } else {
                    0
                })
                .put("configurable", providerInfo.configure != null)
                .put("reconfigurable", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    providerInfo.widgetFeatures and
                    AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0),
        )
    }
    val nextOffset = offset + page.size
    return JSONObject()
        .put("providers", entries)
        .put(KEY_ENTRY_COUNT, providers.size)
        .put(DikcizAutomationControlPlane.KEY_OFFSET, offset)
        .put(DikcizAutomationControlPlane.KEY_LIMIT, limit)
        .put("hasMore", nextOffset < providers.size)
        .put("nextOffset", if (nextOffset < providers.size) nextOffset else JSONObject.NULL)
        .put(KEY_TRUNCATED, nextOffset < providers.size)
}

/**
 * Provider-widget add and reconfigure through the same pending flow the
 * native picker uses. Binding or configuration may need the phone
 * owner's approval, so add reports a pending state instead of claiming
 * the widget exists; verify afterwards with homeGet or widgetGet.
 */

internal fun DikcizHomeActivity.providerManageAutomation(command: DikcizAutomationCommand): JSONObject {
    val request = command.request
    val action = request.getString(DikcizAutomationControlPlane.KEY_ACTION)
    val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    return when (action) {
        DikcizAutomationControlPlane.ACTION_ADD -> {
            if (pendingProviderWidget != null) {
                throw launcherFailure(
                    "provider_add_pending",
                    "Another provider widget is waiting for binding or configuration on the phone",
                )
            }
            val providerComponent = ComponentName.unflattenFromString(
                request.getString(DikcizAutomationControlPlane.KEY_PROVIDER),
            ) ?: throw launcherFailure("validation_failed", "provider must be an Android component")
            val providerInfo = appWidgetManager.installedProviders.firstOrNull { candidate ->
                candidate.provider == providerComponent
            } ?: throw launcherFailure("provider_not_found", "Provider widget is not installed")
            val pageID = request.optString(
                DikcizAutomationControlPlane.KEY_PAGE_ID,
                configuration.selectedPageID,
            )
            val page = configuration.pages.firstOrNull { it.id == pageID }
                ?: throw launcherFailure("page_not_found", "Widget target page does not exist")
            if (page.locked) throw launcherFailure("page_locked", "Widget target page is locked")
            val placement = DikcizGridLayoutEngine.placePreferredSpan(
                grid = configuration.nativeGrid,
                occupied = page.occupiedCells(),
                preferred = DikcizWidgetSpans.PROVIDER,
            )
            if (placement is DikcizGridPlacement.Rejected) throw gridFailure(placement.failure)
            val title = if (request.has(DikcizAutomationControlPlane.KEY_TITLE)) {
                request.getString(DikcizAutomationControlPlane.KEY_TITLE)
            } else {
                widgetPickerCatalogue.providerWidgetTitle(providerInfo)
            }
            if (title.length > configuration.limits.maxTitleCharacters) {
                throw launcherFailure("validation_failed", "title exceeds the configured limit")
            }
            val widgetID = newWidgetID(title)
                ?: throw automationFailure(MESSAGE_WIDGET_ID_UNAVAILABLE)
            val appWidgetID = appWidgetHost.allocateAppWidgetId()
            val widget = ProviderHomeWidget(
                id = widgetID,
                title = title,
                provider = providerInfo.provider.flattenToString(),
                appWidgetID = appWidgetID,
                enabled = true,
                cell = (placement as DikcizGridPlacement.Placed).rectangle,
            )
            pendingProviderWidget = PendingProviderWidget(
                WidgetInsertionTarget(page.id, page.widgets.size),
                providerInfo,
                widget,
            )
            val bindState = if (appWidgetManager.bindAppWidgetIdIfAllowed(appWidgetID, providerInfo.provider)) {
                continueProviderWidgetAddition()
                if (pendingProviderWidget == null) "added" else "configuration_pending"
            } else {
                val bindIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetID)
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, providerInfo.provider)
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, providerInfo.profile)
                }
                try {
                    startActivityForResult(bindIntent, APP_WIDGET_BIND_REQUEST_CODE)
                    dikcizLogger.info(EVENT_WIDGET_BIND_APPROVAL_REQUESTED)
                    "bind_approval_pending"
                } catch (exception: ActivityNotFoundException) {
                    discardPendingProviderWidget(EVENT_WIDGET_BIND_FAILED, exception)
                    throw launcherFailure("provider_bind_unavailable", "Android bind approval is unavailable", cause = exception)
                } catch (exception: SecurityException) {
                    discardPendingProviderWidget(EVENT_WIDGET_BIND_FAILED, exception)
                    throw launcherFailure("provider_bind_unavailable", "Android bind approval is unavailable", cause = exception)
                }
            }
            dikcizLogger.info(EVENT_WIDGET_MANAGED, mapOf(FIELD_WIDGET_ID to widget.id, FIELD_ACTION to action))
            JSONObject()
                .put(DikcizAutomationControlPlane.KEY_ACTION, action)
                .put("state", bindState)
                // Mutation echo redaction: a hidden provider's
                // component (and its default title) does not
                // ride the result without hidden authority.
                .put(
                    DikcizAutomationControlPlane.KEY_PROVIDER,
                    DikcizWebWidgetContext.providerComponentEcho(
                        widget.provider, hiddenPackages(),
                        DikcizActorPipeline.maySeeHidden(command.actor),
                    ) ?: JSONObject.NULL,
                )
                .put(DikcizAutomationControlPlane.KEY_PAGE_ID, page.id)
                .put("widgetId", widget.id)
                .put("appWidgetId", widget.appWidgetID)
                .put(
                    DikcizAutomationControlPlane.KEY_TITLE,
                    DikcizWebWidgetContext.mutationTitleEcho(
                        widget, hiddenPackages(),
                        DikcizActorPipeline.maySeeHidden(command.actor),
                    ) ?: JSONObject.NULL,
                )
                .put("configurable", providerInfo.configure != null)
        }
        DikcizAutomationControlPlane.ACTION_RECONFIGURE -> {
            val address = request.getString(DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS)
            val target = configuration.widgetTarget(address)
                ?: throw launcherFailure("widget_not_found", "Widget address does not exist")
            val page = configuration.pages.first { it.id == target.pageID }
            val widget = page.widgets.first { it.id == target.widgetID } as? ProviderHomeWidget
                ?: throw launcherFailure("validation_failed", "reconfigure requires a provider widget")
            if (page.locked) throw launcherFailure("page_locked", "Page is locked")
            if (widget.locked) throw launcherFailure("widget_locked", "Widget is locked")
            val providerInfo = providerInfoFor(widget)
            if (providerInfo?.configure == null) {
                throw launcherFailure(
                    "provider_configuration_unavailable",
                    "Provider widget has no configuration activity",
                )
            }
            if (pendingProviderReconfiguration != null) {
                throw launcherFailure(
                    "provider_reconfigure_pending",
                    "Another provider reconfiguration is open on the phone",
                )
            }
            pendingProviderReconfiguration = widget
            try {
                appWidgetHost.startAppWidgetConfigureActivityForResult(
                    this,
                    widget.appWidgetID,
                    NO_APP_WIDGET_INTENT_FLAGS,
                    APP_WIDGET_RECONFIGURATION_REQUEST_CODE,
                    null,
                )
            } catch (exception: ActivityNotFoundException) {
                providerReconfigurationFailed(widget, exception)
                throw launcherFailure("provider_configuration_unavailable", "Configuration activity is unavailable", cause = exception)
            } catch (exception: SecurityException) {
                providerReconfigurationFailed(widget, exception)
                throw launcherFailure("provider_configuration_unavailable", "Configuration activity is unavailable", cause = exception)
            }
            dikcizLogger.info(EVENT_PROVIDER_WIDGET_RECONFIGURATION_REQUESTED, mapOf(FIELD_WIDGET_ID to widget.id))
            JSONObject()
                .put(DikcizAutomationControlPlane.KEY_ACTION, action)
                .put("state", "configuration_pending")
                .put(DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS, address)
                // Addressed by widgetAddress only: echoing the
                // component would name a hidden package.
                .put(
                    DikcizAutomationControlPlane.KEY_PROVIDER,
                    DikcizWebWidgetContext.providerComponentEcho(
                        widget.provider, hiddenPackages(),
                        DikcizActorPipeline.maySeeHidden(command.actor),
                    ) ?: JSONObject.NULL,
                )
        }
        else -> throw automationFailure("unsupported providerManage action")
    }
}

/** Dry-run configuration validation; never saves or renders anything. */
internal fun DikcizHomeActivity.configValidateAutomation(command: DikcizAutomationCommand): JSONObject {
    val document = command.request.getJSONObject(DikcizAutomationControlPlane.KEY_CONFIG)
    val configuration = try {
        homeConfigStore.validateConfigurationDocument(document)
    } catch (exception: HomeConfigException) {
        throw launcherFailure("configuration_invalid", exception.message.orEmpty(), cause = exception)
    }
    return JSONObject()
        .put("valid", true)
        .put("pageCount", configuration.pages.size)
        .put("widgetCount", configuration.pages.sumOf { page -> page.widgets.size })
        .put("homePageId", configuration.homePageID)
        .put("selectedPageId", configuration.selectedPageID)
        .put("selectedThemeId", configuration.selectedThemeID ?: JSONObject.NULL)
}

/**
 * Replaces the page grid for every page at once.
 *
 * Reflows every page before saving dimensions and rectangles together.
 * Items that cannot fit are evicted in page order.
 */

internal fun DikcizHomeActivity.setAutomationGrid(command: DikcizAutomationCommand): JSONObject {
    val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    val grid = DikcizNativeGrid(
        columns = command.request.getInt(DikcizAutomationControlPlane.KEY_COLUMNS),
        rows = command.request.getInt(DikcizAutomationControlPlane.KEY_ROWS),
        gapDP = command.request.getInt(DikcizAutomationControlPlane.KEY_GAP_DP),
        outerPaddingDP = command.request.getInt(
            DikcizAutomationControlPlane.KEY_OUTER_PADDING_DP,
        ),
    )
    val resized = reflowNativeGrid(configuration, grid)
    if (grid != configuration.nativeGrid && !updateConfiguration { resized }) {
        throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
    }
    dikcizLogger.info(
        EVENT_PAGE_GRID_SAVED,
        mapOf(
            FIELD_COLUMN_SPAN to grid.columns,
            FIELD_ROW_SPAN to grid.rows,
            FIELD_EVICTED_COUNT to evictedGridWidgets(configuration, resized).length(),
        ),
    )
    return automationGrid(grid).put(
        KEY_EVICTED_WIDGETS,
        evictedGridWidgets(configuration, resized),
    )
}

internal fun DikcizHomeActivity.chromeGetAutomation(): JSONObject {
    val configuration = homeConfiguration
        ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    val usageAccessAvailable = DikcizDeviceAccess.state(
        applicationContext,
        DikcizDeviceAccessRequirement.UsageAccess,
    ) == DikcizDeviceAccessState.Granted
    return with(DikcizChromeCodec) {
        configuration.chrome.toResultJson(usageAccessAvailable)
    }
}

internal fun DikcizHomeActivity.chromeSetAutomation(command: DikcizAutomationCommand): JSONObject {
    val request = command.request
    var savedChrome: DikcizChromeConfiguration? = null
    val updated = updateConfiguration(
        discardQuarantined = request.optBoolean(
            "discardQuarantined",
            false,
        ),
    ) { configuration ->
        val current = configuration.chrome
        val merged = try {
            current.copy(
                dockMode = if (request.has(DikcizAutomationControlPlane.KEY_DOCK_MODE)) {
                    checkNotNull(
                        DikcizDockMode.fromPersistedValue(
                            request.getString(DikcizAutomationControlPlane.KEY_DOCK_MODE),
                        ),
                    )
                } else {
                    current.dockMode
                },
                dockCount = if (request.has(DikcizAutomationControlPlane.KEY_DOCK_COUNT)) {
                    request.getInt(DikcizAutomationControlPlane.KEY_DOCK_COUNT)
                } else {
                    current.dockCount
                },
                dockHeightDp = if (request.has(DikcizAutomationControlPlane.KEY_DOCK_HEIGHT_DP)) {
                    request.getInt(DikcizAutomationControlPlane.KEY_DOCK_HEIGHT_DP)
                } else {
                    current.dockHeightDp
                },
                dockShowLabels = if (request.has(DikcizAutomationControlPlane.KEY_DOCK_SHOW_LABELS)) {
                    request.getBoolean(DikcizAutomationControlPlane.KEY_DOCK_SHOW_LABELS)
                } else {
                    current.dockShowLabels
                },
                dockShowReasons = if (request.has(DikcizAutomationControlPlane.KEY_DOCK_SHOW_REASONS)) {
                    request.getBoolean(DikcizAutomationControlPlane.KEY_DOCK_SHOW_REASONS)
                } else {
                    current.dockShowReasons
                },
                notificationDots = if (request.has(DikcizAutomationControlPlane.KEY_NOTIFICATION_DOTS)) {
                    request.getBoolean(DikcizAutomationControlPlane.KEY_NOTIFICATION_DOTS)
                } else {
                    current.notificationDots
                },
                rememberLastPage = if (request.has(DikcizAutomationControlPlane.KEY_REMEMBER_LAST_PAGE)) {
                    request.getBoolean(DikcizAutomationControlPlane.KEY_REMEMBER_LAST_PAGE)
                } else {
                    current.rememberLastPage
                },
                groupAutoSort = if (request.has(DikcizAutomationControlPlane.KEY_GROUP_AUTO_SORT)) {
                    request.getBoolean(DikcizAutomationControlPlane.KEY_GROUP_AUTO_SORT)
                } else {
                    current.groupAutoSort
                },
                pageIndicatorMode = if (
                    request.has(DikcizAutomationControlPlane.KEY_PAGE_INDICATOR_MODE)
                ) {
                    checkNotNull(
                        DikcizPageIndicatorMode.fromPersistedValue(
                            request.getString(
                                DikcizAutomationControlPlane.KEY_PAGE_INDICATOR_MODE,
                            ),
                        ),
                    )
                } else {
                    current.pageIndicatorMode
                },
                chromeShortcuts = if (
                    request.has(DikcizAutomationControlPlane.KEY_CHROME_SHORTCUTS)
                ) {
                    DikcizChromeCodec.parseShortcuts(
                        request.getJSONArray(
                            DikcizAutomationControlPlane.KEY_CHROME_SHORTCUTS,
                        ),
                        DikcizAutomationControlPlane.KEY_CHROME_SHORTCUTS,
                    )
                } else {
                    current.chromeShortcuts
                },
            )
        } catch (exception: HomeConfigException) {
            throw automationFailure(exception.message ?: MESSAGE_CONFIGURATION_SAVE_FAILED, cause = exception)
        }
        savedChrome = merged
        configuration.copy(chrome = merged)
    }
    if (!updated) {
        throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
    }
    val chrome = checkNotNull(savedChrome)
    dikcizLogger.info(
        EVENT_CHROME_SAVED,
        mapOf(
            FIELD_DOCK_MODE to chrome.dockMode.persistedValue,
            FIELD_PAGE_INDICATOR_MODE to chrome.pageIndicatorMode.persistedValue,
            FIELD_ENTRY_COUNT to chrome.chromeShortcuts.size,
        ),
    )
    val guardNote = if (chrome.effectiveShortcuts() != chrome.chromeShortcuts) {
        " Empty chromeShortcuts with hidden page indicators would " +
            "leave no touch path to settings, so one launcher-control " +
            "pill is rendered anyway; the saved configuration is unchanged."
    } else {
        ""
    }
    return chromeGetAutomation().put(
        KEY_DOWNGRADE_WARNING,
        "launcher.chrome (dockMode ${chrome.dockMode.persistedValue}, " +
            "pageIndicatorMode ${chrome.pageIndicatorMode.persistedValue}) is preserved " +
            "but ignored by builds before 0.40.0, which render their fixed chrome." +
            guardNote,
    )
}


// ---- T3 frecency / usage analytics / hide list (design §5) ----

internal fun DikcizHomeActivity.frecencyGetAutomation(): JSONObject {
    val configuration = frecencyConfiguration()
    return with(DikcizFrecencyCodec) { configuration.toJson() }
        // Effective 0.54 posture (stored JSON omits defaults
        // for downgrade compatibility; readers see truth).
        .put("preset", configuration.preset.persistedValue)
        .put("burstCap", configuration.burstCap())
        .put(
            "hysteresisMargin",
            configuration.effectiveHysteresisMargin(),
        )
        .put(
            "churnBudgetPerDay",
            configuration.effectiveChurnBudgetPerDay(),
        )
        .put(
            "tempPins",
            org.json.JSONArray().apply {
                configuration.tempPins.forEach { tempPin ->
                    put(JSONObject()
                        .put("pin", tempPin.pin)
                        .put(
                            "expiresAtEpochMilliseconds",
                            tempPin.expiresAtEpochMilliseconds,
                        )
                        .apply {
                            tempPin.tray?.let { put("tray", it) }
                        })
                }
            },
        )
        .put("demotions", JSONObject(configuration.demotions))
        .put(
            "dontLearn",
            org.json.JSONArray(configuration.dontLearn),
        )
        .put("aliases", JSONObject(configuration.aliases))
        .put("suggestionsEnabled", configuration.suggestionsEnabled)
        .put(
            "dockVariableSlotEnabled",
            configuration.dockVariableSlotEnabled,
        )
        .put("chargingContext", configuration.chargingContext)
        .put("bluetoothContext", configuration.bluetoothContext)
        .put("calendarChip", configuration.calendarChip)
        .put(
            "unlockPageAutoSelect",
            configuration.unlockPageAutoSelect,
        )
        .put("negativeSignals", configuration.negativeSignals)
        .put("coldStartGrace", configuration.coldStartGrace)
        .put(
            "seasonalReactivation",
            configuration.seasonalReactivation,
        )
        .put(
            "providerConditionalRanking",
            configuration.providerConditionalRanking,
        )
        // Explicit read-back: stored JSON omits both at
        // their default, readers always see the truth.
        .put(
            "catalogAliasesEnabled",
            configuration.catalogAliasesEnabled,
        )
        .put(
            "newInstallBoostEnabled",
            configuration.newInstallBoostEnabled,
        )
        // AG-W switches, always reported; stored JSON
        // omits them while off.
        .put(
            "graphSearchEnabled",
            configuration.graphSearchEnabled,
        )
        .put(
            "queryPriorEnabled",
            configuration.queryPriorEnabled,
        )
        .put(
            "graphSurfacesEnabled",
            configuration.graphSurfacesEnabled,
        )
        .put(
            "frozen",
            DikcizFreeze.isFrozen(
                configuration, System.currentTimeMillis(),
            ),
        )
        .put(
            "freezeUntilEpochMilliseconds",
            configuration.freezeUntilEpochMilliseconds
                ?: JSONObject.NULL,
        )
        .put("tags", JSONObject().apply {
            configuration.tags.forEach { (pkg, tags) ->
                put(pkg, JSONArray(tags))
            }
        })
        .put("notes", JSONObject(configuration.notes))
        .put("smartGroups", JSONArray().apply {
            configuration.smartGroups.forEach { group ->
                put(JSONObject().put("name", group.name)
                    .put("query", group.query))
            }
        })
        .put("savedSearches", JSONArray().apply {
            configuration.savedSearches.forEach { saved ->
                put(JSONObject().put("name", saved.name)
                    .put("query", saved.query))
            }
        })
        .put("usageAvailable", usageAccessGranted())
        .put("signals", JSONObject()
            .put("launch", usageAccessGranted())
            .put("foreground", usageAccessGranted())
            .put("recency", usageAccessGranted())
            .put("search", true)
            .put("notification", notificationSignalAvailable()))
}

internal fun DikcizHomeActivity.frecencyUpdateAutomation(command: DikcizAutomationCommand): JSONObject {
    val patch = command.request.getJSONObject(
        DikcizAutomationControlPlane.KEY_PATCH,
    )
    // Simulate/propose (tranche D): {"simulate": true, ...}
    // applies the patch to a copy and returns the diff plus
    // ranked movement, saving nothing. Applying the proposal
    // is the same patch without simulate.
    if (patch.optBoolean("simulate")) {
        val simulatePatch = JSONObject(patch.toString())
            .apply { remove("simulate") }
        val current = frecencyConfiguration()
        val proposed = try {
            DikcizFrecencyCodec.applyPatch(
                current, simulatePatch,
                DikcizAutomationControlPlane.KEY_PATCH,
            )
        } catch (exception: HomeConfigException) {
            throw automationFailure(
                exception.message
                    ?: MESSAGE_CONFIGURATION_SAVE_FAILED,
                cause = exception,
            )
        }
        val applications = launchableApps()
        val before = frecencyBreakdowns(current, applications)
            .first.map { it.packageName }
        val after = frecencyBreakdowns(proposed, applications)
            .first.map { it.packageName }
        return JSONObject()
            .put("simulated", true)
            .put(
                "proposal",
                DikcizFrecencySimulate.diff(current, proposed),
            )
            .put(
                "rankMovement",
                DikcizFrecencySimulate.rankMovement(before, after),
            )
    }
    var saved: DikcizFrecencyConfiguration? = null
    val updated = updateConfiguration(
        discardQuarantined = command.request.optBoolean(
            "discardQuarantined",
            false,
        ),
    ) { configuration ->
        val merged = try {
            DikcizFrecencyCodec.applyPatch(
                configuration.frecency, patch,
                DikcizAutomationControlPlane.KEY_PATCH,
            )
        } catch (exception: HomeConfigException) {
            throw automationFailure(
                exception.message ?: MESSAGE_CONFIGURATION_SAVE_FAILED,
                cause = exception,
            )
        }
        saved = merged
        configuration.copy(frecency = merged)
    }
    if (!updated) throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
    val frecency = checkNotNull(saved)
    val installedPackages = launchableApps()
        .map { it.component.packageName }.toSet()
    val referenced = frecency.pins.map { it.substringBefore('/') } +
        frecency.tempPins.map { it.pin.substringBefore('/') } +
        frecency.boosts.keys + frecency.demotions.keys +
        frecency.exclusions + frecency.hidden +
        frecency.archived.map { it.packageName } +
        frecency.dontLearn + frecency.aliases.values
    val unknown = referenced.distinct()
        .filter { it !in installedPackages }.sorted()
    dikcizLogger.info(
        EVENT_FRECENCY_SAVED,
        mapOf(
            FIELD_ENTRY_COUNT to frecency.hidden.size,
            FIELD_RESULT_COUNT to unknown.size,
        ),
    )
    return frecencyGetAutomation()
        .put("unknownPackages", JSONArray(unknown))
        .put(
            KEY_DOWNGRADE_WARNING,
            "launcher.frecency is preserved but ignored by builds " +
                "before 0.43.0; hidden apps reappear in their drawer. " +
                "0.54 fields (preset/tempPins/demotions/dontLearn/" +
                "aliases/hysteresis/churn/burst weight), 0.55 " +
                "fields (suggestionsEnabled/" +
                "dockVariableSlotEnabled), the 0.57 archived " +
                "list and 0.58 fields (context/chip/unlock/" +
                "freeze/tags/notes/smartGroups/savedSearches) " +
                "are omitted when default/empty; once set, " +
                "older builds reject the frecency document " +
                "and archived apps reappear there.",
        )
}

/**
 * Merged per-package signals: usage aggregates plus the private
 * search/notification counters. Aggregates only.
 */

internal fun DikcizHomeActivity.frecencyExplainAutomation(command: DikcizAutomationCommand): JSONObject {
    val includeHidden = command.request.optBoolean(
        DikcizAutomationControlPlane.KEY_INCLUDE_HIDDEN,
    )
    if (includeHidden) requireHiddenAuthority(command)
    val configuration = frecencyConfiguration()
    val query = command.request.optString(
        DikcizAutomationControlPlane.KEY_QUERY, EMPTY_QUERY,
    )
    val offset = command.request.optInt(DikcizAutomationControlPlane.KEY_OFFSET, 0)
    val limit = command.request.optInt(
        DikcizAutomationControlPlane.KEY_LIMIT, MAXIMUM_APP_CATALOGUE_ENTRIES,
    )
    // App-match semantics (appScore != null, one prepared
    // query for the whole pass), same as the catalogue:
    // keyboard-typo/initialism queries match, weak package
    // subsequences do not, empty query matches everything.
    // Filtering only; explain ordering/coarsening below is
    // unchanged and no alias/extra-text input is consulted.
    val preparedQuery = DikcizFuzzySearch.PreparedQuery(query)
    val applications = launchableApps().filter { application ->
        (includeHidden ||
            application.component.packageName !in configuration.hiddenPackages) &&
            preparedQuery.appScore(
                application.label, application.component.packageName,
            ) != null
    }
    val (ranked, detailed) = frecencyBreakdowns(
        configuration, applications, explainOrder = true,
    )
    val page = ranked.drop(offset).take(limit)
    val entries = JSONArray()
    // Non-owner privacy: coarsened daysSince/scores (see
    // DikcizFrecencyBreakdown.toJson).
    val coarsen = command.actor?.effective?.isOwner != true
    val explainNow = System.currentTimeMillis()
    page.forEachIndexed { index, breakdown ->
        entries.put(
            breakdown.toJson(offset + index + 1, coarsen)
                .put(
                    "why",
                    org.json.JSONArray(
                        breakdown.whyLabels(explainNow),
                    ),
                ),
        )
    }
    // Shadow evaluation (item 1): walk-forward replay of
    // the on-device event log against the shipped model,
    // plus NS-5 per-trial paired candidates (graph
    // single-transition and graph+category-semantic vs
    // shipped) on the identical trials. Aggregates only,
    // same authority as this breakdown, zero new stores,
    // and no live ranking or default changes. The log is
    // replayed raw (NS-5 review B1): hidden/dont-learn
    // launches stay in sequence as tail-clear markers
    // only, never ranked, counted or evaluated, so no
    // transition bridges over them. The semantic arm is
    // labelled flip-gate ineligible in its own output
    // (B2): current category labels replayed over
    // historical trials leak label information.
    val shadowBlocked = configuration.hiddenPackages +
        configuration.dontLearnPackages
    val shadowEval = runCatching {
        val shadowEvents = DikcizLaunchEventLog
            .read(applicationContext)
        val graphRanker = DikcizShadowEval.GraphRanker(
            blockedPackages = shadowBlocked,
        )
        val semanticRanker = DikcizShadowEval.GraphRanker(
            semanticProvider =
                DikcizCategorySemanticLinks.fromCategories(
                    categories = homeConfiguration
                        ?.let { DikcizCategories.effective(it) }
                        ?: emptyList(),
                    blockedPackages = shadowBlocked,
                ),
            blockedPackages = shadowBlocked,
        )
        val baseline: (List<DikcizLaunchEvent>, Long) ->
            List<String> = { prior, now ->
            DikcizShadowEval.defaultRank(
                prior, now,
                blockedPackages = shadowBlocked,
            )
        }
        // D29-16 cold-start prior arm: totals per slice
        // only, domains from the audited popular table
        // only (never model guesses), broken/absent
        // asset fails closed to learned-only. Shadow
        // only; no live ranking, label or category use.
        val priorProvider = DikcizDomainPriorProvider.parse(
            runCatching {
                applicationContext.assets
                    .open(DikcizDomainPriorProvider.ASSET_PATH)
                    .bufferedReader().use { it.readText() }
            }.getOrNull(),
        ) { packageName ->
            categoryModel().popular[packageName]
        }
        val coldCatalogue = launchableApps()
            .filter {
                it.component.packageName !in shadowBlocked
            }
            .distinctBy { it.component.packageName }
            .map {
                DikcizShadowEval.ColdApp(
                    it.component.packageName, it.label)
            }
        DikcizShadowEval.replay(
            shadowEvents,
            rankAt = baseline,
            blockedPackages = shadowBlocked,
        ).toJson().put(
            "coldStartPrior",
            DikcizShadowEval.coldStartJson(
                DikcizShadowEval.coldStart(
                    events = shadowEvents,
                    catalogue = coldCatalogue,
                    priorProvider = priorProvider,
                    blockedPackages = shadowBlocked,
                ),
            ),
        ).put(
            "pairedCandidates",
            JSONObject()
                .put(
                    "graphSingleTransition",
                    DikcizShadowEval.comparePaired(
                        events = shadowEvents,
                        baselineRankAt = baseline,
                        candidateRankAt = graphRanker::rank,
                        blockedPackages = shadowBlocked,
                    ).toJson(),
                )
                .put(
                    "graphPlusCategorySemantic",
                    DikcizShadowEval.comparePaired(
                        events = shadowEvents,
                        baselineRankAt = baseline,
                        candidateRankAt = semanticRanker::rank,
                        blockedPackages = shadowBlocked,
                    ).toJson(
                        flipGateEligible = false,
                        flipGateExclusion =
                            DikcizShadowEval
                                .SEMANTIC_FLIP_GATE_EXCLUSION,
                    ),
                ),
        )
    }.getOrElse { JSONObject().put("evaluated", 0) }
    // Predictive aggregates (0.55.0): the suggestions the
    // strip would show now, group order by aggregate
    // frecency, and the dock variable-slot incumbent.
    // Same authority/coarsening as the breakdown; hidden,
    // excluded and dont-learn never appear as suggestions.
    val explainScores = ranked.associate {
        it.packageName to it.score
    }
    val explainBlocked = configuration.hiddenPackages +
        configuration.excludedPackages +
        configuration.dontLearnPackages + packageName
    val explainRawEvents = runCatching {
        DikcizLaunchEventLog.read(applicationContext)
    }.getOrElse { emptyList() }
    val explainEvents = explainRawEvents
        .filter { it.packageName !in explainBlocked }
    val explainSuggestions = if (
        configuration.suggestionsEnabled
    ) {
        DikcizSuggestions.rank(
            events = explainEvents,
            scores = explainScores,
            labels = ranked.associate {
                it.packageName to it.label
            },
            // NS-5 anchor hygiene, as on the phone strip.
            previousPackage = dikcizFreshAnchorPackage(
                explainRawEvents,
                explainNow,
                explainBlocked,
            ),
            blocked = explainBlocked,
            nowMilliseconds = explainNow,
            explorationCandidates = explainScores.entries
                .filter { (packageName, score) ->
                    packageName !in explainBlocked &&
                        score > 0.0 && score < 1.0
                }
                .map { it.key },
        )
    } else {
        emptyList()
    }
    val suggestionsJson = JSONArray()
    explainSuggestions.forEach { suggestion ->
        suggestionsJson.put(JSONObject()
            .put("packageName", suggestion.packageName)
            .put(
                "kind",
                suggestion.kind.name.lowercase(),
            )
            .put("why", suggestion.why)
            .put(
                "confidence",
                if (coarsen) {
                    DikcizFrecencyScoring.coarsenScore(
                        suggestion.confidence,
                    )
                } else {
                    suggestion.confidence
                },
            ))
    }
    val groupRanks = DikcizGroupOrdering.rankGroups(
        homeConfiguration?.pages.orEmpty().flatMap { page ->
            page.widgets.filterIsInstance<AppGroupHomeWidget>()
                .map { widget ->
                    widget.title to widget.components
                        .map { it.substringBefore('/') }
                        .filter {
                            it !in configuration.hiddenPackages
                        }
                }
        },
        explainScores,
    )
    val groupsJson = JSONArray()
    groupRanks.forEach { group ->
        groupsJson.put(JSONObject()
            .put("title", group.title)
            .put("memberCount", group.memberCount)
            .put(
                "aggregateScore",
                if (coarsen) {
                    DikcizFrecencyScoring.coarsenScore(
                        group.aggregateScore,
                    )
                } else {
                    group.aggregateScore
                },
            )
            .put(
                "topPackage",
                group.topPackage ?: JSONObject.NULL,
            ))
    }
    val dockVariable = runCatching {
        DikcizDockStabilityState.read(applicationContext)
            .variablePackage
    }.getOrNull()?.takeIf { it !in explainBlocked }
    return JSONObject()
        .put(KEY_APPS, entries)
        .put("suggestions", suggestionsJson)
        .put("groups", groupsJson)
        .put(
            "dockVariableSlot",
            dockVariable ?: JSONObject.NULL,
        )
        .put(KEY_ENTRY_COUNT, ranked.size)
        .put(DikcizAutomationControlPlane.KEY_OFFSET, offset)
        .put(DikcizAutomationControlPlane.KEY_LIMIT, limit)
        .put("hasMore", offset + page.size < ranked.size)
        .put(
            "nextOffset",
            if (offset + page.size < ranked.size) offset + page.size
            else JSONObject.NULL,
        )
        .put("usageAvailable", detailed.available)
        .put("usageReason", detailed.reason ?: JSONObject.NULL)
        .put("usageTruncated", detailed.truncated)
        .put("windowDays", configuration.windowDays)
        .put("halfLifeDays", configuration.halfLifeDays)
        .put("notificationSignalAvailable", notificationSignalAvailable())
        .put("preset", configuration.preset.persistedValue)
        .put("burstCap", configuration.burstCap())
        .put("shadowEval", shadowEval)
}

internal fun DikcizHomeActivity.usageAnalyticsAutomation(command: DikcizAutomationCommand): JSONObject {
    val includeHidden = command.request.optBoolean(
        DikcizAutomationControlPlane.KEY_INCLUDE_HIDDEN,
    )
    if (includeHidden) requireHiddenAuthority(command)
    val configuration = frecencyConfiguration()
    val windowDays = if (command.request.has(
            DikcizAutomationControlPlane.KEY_WINDOW_DAYS,
        )
    ) {
        command.request.getInt(DikcizAutomationControlPlane.KEY_WINDOW_DAYS)
    } else {
        configuration.windowDays
    }
    val compareWindowDays = if (command.request.has(
            DikcizAutomationControlPlane.KEY_COMPARE_WINDOW_DAYS,
        )
    ) {
        command.request.getInt(
            DikcizAutomationControlPlane.KEY_COMPARE_WINDOW_DAYS,
        )
    } else {
        windowDays
    }
    val unusedSinceDays = if (command.request.has(
            DikcizAutomationControlPlane.KEY_UNUSED_SINCE_DAYS,
        )
    ) {
        command.request.getInt(
            DikcizAutomationControlPlane.KEY_UNUSED_SINCE_DAYS,
        )
    } else {
        null
    }
    val offset = command.request.optInt(DikcizAutomationControlPlane.KEY_OFFSET, 0)
    val limit = command.request.optInt(
        DikcizAutomationControlPlane.KEY_LIMIT, MAXIMUM_APP_CATALOGUE_ENTRIES,
    )
    val detailed = DikcizAppUsage.detailed(
        applicationContext, windowDays,
        includePrevious = true, previousWindowDays = compareWindowDays,
        // Unused lookback: max(window, unusedSinceDays).
        lookbackDays = DikcizUsageAnalytics.lookbackDays(
            windowDays, unusedSinceDays,
        ),
    )
    val now = System.currentTimeMillis()
    val actor = command.actor
    val owner = actor?.effective?.isOwner == true
    data class Row(
        val application: DikcizLaunchableApp,
        val current: DikcizAppSignals?,
        val previous: DikcizAppSignals?,
    )
    // One row per package: components share one aggregate, so
    // per-component rows double-counted totals.
    val visibleRows = DikcizUsageAnalytics.dedupeByPackage(
        launchableApps().filter { application ->
            includeHidden ||
                application.component.packageName !in configuration.hiddenPackages
        },
    ) { it.component.packageName }
        .map { application ->
            Row(
                application,
                detailed.current[application.component.packageName],
                detailed.previous[application.component.packageName],
            )
        }
    // Totals cover caller-visible packages BEFORE the
    // unusedSince filter (documented in the tool description):
    // a hidden app's usage must not leak through an aggregate,
    // and a filtered page must not shrink the universe totals.
    val totals = DikcizUsageAnalytics.totals(
        visibleRows,
        launches = { it.current?.launches ?: 0 },
        foregroundMilliseconds = {
            it.current?.foregroundMilliseconds ?: 0L
        },
    )
    val rows = visibleRows
        .filter { row ->
            if (unusedSinceDays == null) {
                true
            } else {
                DikcizUsageAnalytics.isUnused(
                    detailed.lastUsedByPackage[
                        row.application.component.packageName
                    ] ?: row.current?.lastUsedMilliseconds ?: 0L,
                    unusedSinceDays,
                    now,
                )
            }
        }
        .sortedWith(
            compareByDescending<Row> { it.current?.foregroundMilliseconds ?: 0L }
                .thenByDescending { it.current?.launches ?: 0 }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.application.label }
                .thenBy { it.application.component.flattenToString() },
        )
    val page = rows.drop(offset).take(limit)
    val entries = JSONArray()
    page.forEach { row ->
        val current = row.current
        val previous = row.previous
        val lastUsed = maxOf(
            current?.lastUsedMilliseconds ?: 0L,
            detailed.lastUsedByPackage[
                row.application.component.packageName
            ] ?: 0L,
        )
        // Non-owner privacy: day-coarsened last-used AND
        // first-install; exact timestamps are owner-only.
        val reportedLastUsed = when {
            lastUsed <= 0L -> JSONObject.NULL
            owner -> lastUsed
            else -> DikcizUsageAnalytics.coarsenToDay(lastUsed)
        }
        val firstInstallRaw = runCatching {
            packageManager.getPackageInfo(
                row.application.component.packageName, NO_PACKAGE_FLAGS,
            ).firstInstallTime
        }.getOrNull()
        val firstInstall = when {
            firstInstallRaw == null -> null
            owner -> firstInstallRaw
            else -> DikcizUsageAnalytics.coarsenToDay(firstInstallRaw)
        }
        entries.put(JSONObject()
            .put(KEY_PACKAGE_NAME, row.application.component.packageName)
            .put(KEY_LABEL, row.application.label.take(MAXIMUM_APP_LABEL_CHARACTERS))
            .put(KEY_COMPONENT, row.application.component.flattenToString())
            .put("launches", current?.launches ?: 0)
            .put(
                "foregroundMinutes",
                (current?.foregroundMilliseconds ?: 0L) / 60_000.0,
            )
            .put("lastUsedAt", reportedLastUsed)
            .put("activeDays", current?.activeDays ?: 0)
            .put("firstInstallTime", firstInstall ?: JSONObject.NULL)
            .put("hidden",
                row.application.component.packageName in
                    configuration.hiddenPackages)
            .put("trend", JSONObject()
                .put(
                    "launchesDelta",
                    (current?.launches ?: 0) - (previous?.launches ?: 0),
                )
                .put(
                    "foregroundDeltaMinutes",
                    ((current?.foregroundMilliseconds ?: 0L) -
                        (previous?.foregroundMilliseconds ?: 0L)) / 60_000.0,
                )))
    }
    return JSONObject()
        .put(KEY_APPS, entries)
        .put(KEY_ENTRY_COUNT, rows.size)
        .put(DikcizAutomationControlPlane.KEY_OFFSET, offset)
        .put(DikcizAutomationControlPlane.KEY_LIMIT, limit)
        .put("hasMore", offset + page.size < rows.size)
        .put(
            "nextOffset",
            if (offset + page.size < rows.size) offset + page.size
            else JSONObject.NULL,
        )
        .put("usageAvailable", detailed.available)
        .put("usageReason", detailed.reason ?: JSONObject.NULL)
        .put("usageTruncated", detailed.truncated)
        .put("windowDays", windowDays)
        .put("compareWindowDays", compareWindowDays)
        .put("totals", JSONObject()
            .put("launches", totals.launches)
            .put(
                "foregroundMinutes",
                totals.foregroundMilliseconds / 60_000.0,
            )
            .put("appCount", totals.appCount))
}

// ---- T4 gestures / search providers / profiles / context modes / DND ----

internal fun DikcizHomeActivity.settingsDiagnosticsAutomation(
    command: DikcizAutomationCommand,
): JSONObject = when (command.type) {
    DikcizSettingsCommands.TYPE_LOGGING_GET -> {
        val configuration = t4Configuration()
        JSONObject()
            .put(
                "logging",
                DikcizSettingsCommands.loggingToJson(configuration.logging),
            )
            .put("configRevision", t4Revision(configuration))
    }
    DikcizSettingsCommands.TYPE_LOGGING_SET -> {
        val fields = command.request.optJSONObject("fields")
            ?: throw automationFailure("fields is required")
        val (_, updated) = t4Mutate(command, "loggingSet") { configuration ->
            configuration.copy(
                logging = DikcizSettingsCommands.mergeLogging(
                    configuration.logging, fields,
                ),
            )
        }
        dikcizLogger.configure(updated.logging)
        JSONObject()
            .put(
                "logging",
                DikcizSettingsCommands.loggingToJson(updated.logging),
            )
            .put("configRevision", t4Revision(updated))
    }
    DikcizSettingsCommands.TYPE_LIMITS_GET -> {
        val configuration = t4Configuration()
        JSONObject()
            .put(
                "limits",
                DikcizSettingsCommands.limitsToJson(configuration.limits),
            )
            .put("configRevision", t4Revision(configuration))
    }
    DikcizSettingsCommands.TYPE_LIMITS_SET -> {
        requireSettingsOwner(command, "limitsSet")
        val fields = command.request.optJSONObject("fields")
            ?: throw automationFailure("fields is required")
        val (_, updated) = t4Mutate(command, "limitsSet") { configuration ->
            configuration.copy(
                limits = DikcizSettingsCommands.mergeLimits(
                    configuration.limits, fields,
                ),
            )
        }
        JSONObject()
            .put(
                "limits",
                DikcizSettingsCommands.limitsToJson(updated.limits),
            )
            .put("configRevision", t4Revision(updated))
    }
    DikcizSettingsCommands.TYPE_APPEARANCE_GET ->
        appearanceGetAutomation(command)
    DikcizSettingsCommands.TYPE_APPEARANCE_SET ->
        appearanceSetAutomation(command)
    DikcizSettingsCommands.TYPE_PORTS_GET -> controlPortsDocument()
    DikcizSettingsCommands.TYPE_PORTS_SET -> {
        requireSettingsOwner(command, "controlPortsSet")
        val websocketPort = command.request.optInt("websocketPort", 0)
        val mcpPort = command.request.optInt("mcpPort", 0)
        try {
            controlPorts.setPortsOnly(websocketPort, mcpPort)
        } catch (exception: DikcizControlPortsException) {
            throw automationFailure(exception.message.orEmpty(), cause = exception)
        }
        // Restart is delayed (CONTROL_PORTS_RESTART_DELAY) so
        // this response reaches the caller before its connection
        // closes; the caller must reconnect on the new ports.
        scheduleControlConfigurationRefresh()
        controlPortsDocument()
            .put("restartScheduled", true)
            .put(
                "warning",
                "listeners restarting; reconnect on the new ports",
            )
    }
    DikcizSettingsCommands.TYPE_TSNET_SET -> tsnetSetAutomation(command)
    DikcizDiagnosticsCommands.TYPE_LOGS_TAIL -> {
        val tail = DikcizDiagnosticsCommands.logTail(
            homeConfigStore.logDirectory,
            DikcizDiagnosticsCommands.parseLogTailRequest(command.request),
        )
        homeConfiguration?.logging?.let { logging ->
            tail.put(
                "logging",
                DikcizSettingsCommands.loggingToJson(logging),
            )
        }
        tail
    }
    DikcizDiagnosticsCommands.TYPE_CRASH_LOGS ->
        DikcizDiagnosticsCommands.crashLogs(
            homeConfigStore.logDirectory,
            java.io.File(filesDir, "logs"),
            command.request.optString("name").takeIf { it.isNotBlank() },
            command.request.optInt("maxBytes", 32_768),
        )
    DikcizDiagnosticsCommands.TYPE_TSNET_STATUS ->
        tsnetStatusDocument(
            includeLogs = command.request
                .optBoolean("includeLogs", false),
            maxLogLines = command.request
                .optInt("maxLogLines", 50).coerceIn(1, 200),
        )
    DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS ->
        listenerStatusDocument()
    DikcizDiagnosticsCommands.TYPE_BUNDLE ->
        diagnosticsBundleAutomation(command)
    else -> throw automationFailure("unknown settings command")
}

internal fun DikcizHomeActivity.appearanceGetAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val configuration = t4Configuration()
    return when (val scope = command.request.optString("scope")) {
        "widgetDefault" -> JSONObject()
            .put("scope", scope)
            .put(
                "document",
                with(DikcizStyleCodec) {
                    configuration.styleDefaults.widget.toJson()
                },
            )
            .put(
                "selectedThemeId",
                configuration.selectedThemeID ?: JSONObject.NULL,
            )
            .put("configRevision", t4Revision(configuration))
        "background" -> JSONObject()
            .put("scope", scope)
            .put(
                "document",
                configuration.launcherBackground?.let { background ->
                    with(DikcizLauncherBackgroundCodec) {
                        background.toJson()
                    }
                } ?: JSONObject.NULL,
            )
            .put(
                "selectedThemeId",
                configuration.selectedThemeID ?: JSONObject.NULL,
            )
            .put("configRevision", t4Revision(configuration))
        "mode" -> JSONObject()
            .put("scope", scope)
            .put(
                "document",
                with(DikcizAppearanceCodec) {
                    configuration.appearance.toJson()
                },
            )
            .put(
                "effectiveMode",
                configuration.appearance.mode?.persistedValue
                    ?: JSONObject.NULL,
            )
            .put("configRevision", t4Revision(configuration))
        "drawer" -> JSONObject()
            .put("scope", scope)
            .put(
                "document",
                with(org.fossify.home.dikciz.drawer.DikcizDrawerCodec) {
                    configuration.drawer.toJson()
                }.apply {
                    configuration.drawerNavigation.backBehavior?.let {
                        put("backBehavior", it.persistedValue)
                    }
                }.put(
                    DikcizDrawerLayoutKeys.ORGANIZATION_KEY,
                    DikcizDrawerLayoutKeys.storedJson(configuration),
                ),
            )
            .put(
                "effective",
                with(org.fossify.home.dikciz.drawer.DikcizDrawerCodec) {
                    configuration.drawer.effectiveJson()
                }.put(
                    "backBehavior",
                    configuration.drawerNavigation
                        .effectiveBackBehavior.persistedValue,
                ).put(
                    DikcizDrawerLayoutKeys.ORGANIZATION_KEY,
                    DikcizDrawerLayoutKeys.effectiveJson(configuration),
                ),
            )
            .put("configRevision", t4Revision(configuration))
        "themeFile" -> {
            val themeId = command.request.optString("themeId")
            if (themeId.isBlank()) {
                throw automationFailure("themeId is required")
            }
            val theme = dikcizThemeStore.loadCatalog().themes
                .firstOrNull { it.id == themeId }
                ?: throw automationFailure("theme not found")
            JSONObject()
                .put("scope", scope)
                .put("themeId", theme.id)
                .put(
                    "document",
                    JSONObject()
                        .put("version", 1)
                        .put("title", theme.title)
                        .put(
                            "background",
                            with(DikcizLauncherBackgroundCodec) {
                                theme.launcherBackground.toJson()
                            },
                        )
                        .put(
                            "widgetStyle",
                            with(DikcizStyleCodec) {
                                theme.widgetStyle.toJson()
                            },
                        ),
                )
                .put("configRevision", t4Revision(configuration))
        }
        else -> throw automationFailure("scope is invalid")
    }
}

internal fun DikcizHomeActivity.appearanceSetAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val scope = command.request.optString("scope")
    if (scope == "themeFile") {
        // No undo pre-image exists for theme files; the write is
        // omitted rather than shipped unjournalled.
        throw automationFailure(
            "themeFile write is not available: no undo pre-image",
        )
    }
    val clear = command.request.optBoolean("clear")
    val requested = command.request.optJSONObject("document")
    if (!clear && requested == null) {
        throw automationFailure("document or clear=true is required")
    }
    // D30-1: clear resets drawer + drawerNavigation and
    // cannot be combined with any document (drawer scope).
    if (clear && scope == "drawer" && requested != null) {
        throw automationFailure(
            "clear=true cannot be combined with document",
        )
    }
    // D29-12: `organization` is split off and validated before
    // anything changes; the drawer codec never sees it.
    val organization = requested?.takeIf {
        scope == "drawer" && it.has(DikcizDrawerLayoutKeys.ORGANIZATION_KEY)
    }
    // D30-1: `backBehavior` is split off likewise. Absent
    // preserves, null clears to the unset default, a string
    // must be one_press|layered; anything else refuses the
    // whole request before anything changes.
    val backBehaviorPresent = scope == "drawer" &&
        requested?.has("backBehavior") == true
    val backBehaviorEdit:
        org.fossify.home.dikciz.drawer.DrawerBackMode? =
        if (!backBehaviorPresent) {
            null
        } else if (requested!!.isNull("backBehavior")) {
            null
        } else {
            val raw = requested.opt("backBehavior") as? String
                ?: throw automationFailure(
                    "document.backBehavior must be one_press, " +
                        "layered or null",
                )
            org.fossify.home.dikciz.drawer.DrawerBackMode
                .fromPersistedValue(raw)
                ?: throw automationFailure(
                    "document.backBehavior must be one_press, " +
                        "layered or null",
                )
        }
    val organizationEdit = organization?.let {
        try {
            DikcizDrawerLayoutKeys.parsePatch(it.get(DikcizDrawerLayoutKeys.ORGANIZATION_KEY))
        } catch (exception: HomeConfigException) {
            throw automationFailure(exception.message.orEmpty(), cause = exception)
        }
    }
    val document = if (organization == null &&
        !backBehaviorPresent
    ) {
        requested
    } else {
        JSONObject(requested.toString()).apply {
            remove(DikcizDrawerLayoutKeys.ORGANIZATION_KEY)
            remove("backBehavior")
        }
    }
    val (_, updated) = t4Mutate(command, "appearanceSet:$scope") {
        configuration ->
        when (scope) {
            "widgetDefault" -> configuration.copy(
                styleDefaults = DikcizStyleDefaults(
                    widget = if (clear) {
                        DikcizStyle()
                    } else {
                        try {
                            DikcizStyleCodec.parseOptionalStyle(
                                JSONObject().put("style", document),
                                "appearance",
                            ) ?: DikcizStyle()
                        } catch (exception: HomeConfigException) {
                            throw automationFailure(
                                exception.message.orEmpty(),
                                cause = exception,
                            )
                        }
                    },
                ),
            )
            "background" -> configuration.copy(
                launcherBackground = if (clear) {
                    null
                } else {
                    try {
                        DikcizLauncherBackgroundCodec.parseRequired(
                            JSONObject().put("background", document),
                            "appearance",
                        )
                    } catch (exception: HomeConfigException) {
                        throw automationFailure(
                            exception.message.orEmpty(),
                            cause = exception,
                        )
                    }
                },
            )
            "mode" -> configuration.copy(
                appearance = if (clear) {
                    DikcizAppearanceConfiguration()
                } else {
                    try {
                        val parsed = DikcizAppearanceCodec
                            .parseOptional(
                                JSONObject().put(
                                    "appearance",
                                    document,
                                ),
                                "launcher",
                            )
                        // Partial update: absent keys keep
                        // their current values.
                        configuration.appearance.copy(
                            mode = parsed.mode
                                ?: configuration.appearance.mode,
                            reduceMotion =
                                if (document!!.has("reduceMotion")) {
                                    parsed.reduceMotion
                                } else {
                                    configuration.appearance
                                        .reduceMotion
                                },
                            haptics = if (document.has("haptics")) {
                                parsed.haptics
                            } else {
                                configuration.appearance.haptics
                            },
                            iconSize =
                                if (document.has("iconSize")) {
                                    parsed.iconSize
                                } else {
                                    configuration.appearance.iconSize
                                },
                            iconShape =
                                if (document.has("iconShape")) {
                                    parsed.iconShape
                                } else {
                                    configuration.appearance.iconShape
                                },
                            themedIcons =
                                if (document.has("themedIcons")) {
                                    parsed.themedIcons
                                } else {
                                    configuration.appearance
                                        .themedIcons
                                },
                            labelLines =
                                if (document.has("labelLines")) {
                                    parsed.labelLines
                                } else {
                                    configuration.appearance
                                        .labelLines
                                },
                        )
                    } catch (exception: HomeConfigException) {
                        throw automationFailure(
                            exception.message.orEmpty(),
                            cause = exception,
                        )
                    }
                },
            )
            "drawer" -> (organizationEdit?.invoke(configuration) ?: configuration).copy(
                drawerNavigation = when {
                    clear ->
                        org.fossify.home.dikciz.drawer
                            .DikcizDrawerNavigation()
                    backBehaviorPresent -> configuration
                        .drawerNavigation.copy(
                            backBehavior = backBehaviorEdit,
                        )
                    else -> configuration.drawerNavigation
                },
                drawer = if (clear) {
                    org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration()
                } else {
                    try {
                        val parsed = org.fossify.home.dikciz.drawer.DikcizDrawerCodec
                            .parseOptional(
                                JSONObject().put(
                                    org.fossify.home.dikciz.drawer.DikcizDrawerCodec.DRAWER_KEY,
                                    document,
                                ),
                                "launcher",
                            )
                        configuration.drawer.copy(
                            layout = if (document!!.has("layout")) {
                                parsed.layout
                            } else {
                                configuration.drawer.layout
                            },
                            openKeyboard = if (document.has("openKeyboard")) {
                                parsed.openKeyboard
                            } else {
                                configuration.drawer.openKeyboard
                            },
                            showSuggestions = if (document.has("showSuggestions")) {
                                parsed.showSuggestions
                            } else {
                                configuration.drawer.showSuggestions
                            },
                            searchHidden = if (document.has("searchHidden")) {
                                parsed.searchHidden
                            } else {
                                configuration.drawer.searchHidden
                            },
                        )
                    } catch (exception: HomeConfigException) {
                        throw automationFailure(
                            exception.message.orEmpty(),
                            cause = exception,
                        )
                    }
                },
            )
            else -> throw automationFailure("scope is invalid")
        }
    }
    return JSONObject()
        .put("scope", scope)
        .put("configRevision", t4Revision(updated))
}

internal fun DikcizHomeActivity.tsnetSetAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    requireSettingsOwner(command, "tsnetSet")
    val current = DikcizTsnetNode.config(this)
    val enabled = if (command.request.has("enabled")) {
        command.request.optBoolean("enabled")
    } else {
        current.enabled
    }
    val hostname = command.request.optString("hostname")
        .takeIf { it.isNotBlank() } ?: current.hostname
    val tags = command.request.optString("tags")
        .takeIf { it.isNotBlank() } ?: current.tags
    if (!DikcizTsnetNode.isValidHostname(hostname)) {
        throw automationFailure("hostname is invalid")
    }
    if (!DikcizTsnetNode.isValidTags(tags)) {
        throw automationFailure("tags are invalid")
    }
    val enrolled = DikcizTsnetNode.isEnrolled(this)
    if (enabled && !enrolled &&
        command.actor?.kind != DikcizActorKind.OwnerUi
    ) {
        throw DikcizAutomationRequestException(
            DikcizActorPipeline.ERROR_DENIED,
            "enabling an unenrolled tsnet node is phone-only; open " +
                DikcizSettingsPolicy.phoneOnlyPage(DikcizSettingsCommands.TYPE_TSNET_SET),
        )
    }
    DikcizTsnetNode.saveConfig(
        this,
        DikcizTsnetNode.Config(
            enabled = enabled, hostname = hostname, tags = tags,
        ),
    )
    val identityChanged = hostname != current.hostname ||
        tags != current.tags
    if (!enabled) {
        // Explicit owner disable is a global stop, not
        // identity-guarded: the node may still be owned by
        // a predecessor instance's token, and disabling must
        // stop it regardless (contrast onDestroy, B4).
        DikcizTsnetNode.stopAsync()
    } else if (identityChanged) {
        // Hostname/tags are node identity: restart the node so
        // the new values take effect instead of silently
        // keeping the old registration. Unguarded stop for
        // the same predecessor-owner reason as disable.
        DikcizTsnetNode.stopAsync()
        startTsnetNode()
    } else {
        startTsnetNode()
    }
    return tsnetStatusDocument(includeLogs = false)
        .put("restartScheduled", enabled && identityChanged)
}

internal fun DikcizHomeActivity.diagnosticsBundleAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val actor = command.actor
    // Null actor denies every component (fail closed); the
    // in-settings page passes an explicit owner-UI actor.
    fun allowed(type: String): Boolean =
        actor != null && DikcizActorPipeline.allowsCommand(
            actor, type, JSONObject(),
        )
    val bundle = JSONObject()
        .put("generatedAt", System.currentTimeMillis())
        .put("safeMode", DikcizRuntimeState.safeMode ?: isSafeMode)
        .put(
            "application",
            DikcizDeviceInspection.application(
                this, DikcizControlPlaneRuntime.runtimeInstanceId,
            ),
        )
        .put("truncated", false)
    val omitted = JSONArray()
    fun component(
        name: String,
        type: String,
        include: Boolean,
        build: () -> JSONObject,
    ) {
        if (!include) {
            omitted.put(
                JSONObject().put("component", name)
                    .put("reason", "not requested"),
            )
            return
        }
        if (!allowed(type)) {
            omitted.put(
                JSONObject().put("component", name)
                    .put("reason", "denied for caller"),
            )
            return
        }
        bundle.put(name, build())
    }
    component(
        "listener",
        DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS,
        include = true,
    ) { listenerStatusDocument() }
    component(
        "tsnet",
        DikcizDiagnosticsCommands.TYPE_TSNET_STATUS,
        include = true,
    ) {
        tsnetStatusDocument(
            includeLogs = command.request
                .optBoolean("includeTsnetLogs", false),
        )
    }
    component(
        "logs",
        DikcizDiagnosticsCommands.TYPE_LOGS_TAIL,
        include = command.request.optBoolean("includeLogs", true),
    ) {
        DikcizDiagnosticsCommands.logTail(
            homeConfigStore.logDirectory,
            DikcizDiagnosticsCommands.LogTailRequest(
                maxLines = 100, maxBytes = 65_536,
            ),
        )
    }
    component(
        "crash",
        DikcizDiagnosticsCommands.TYPE_CRASH_LOGS,
        include = command.request.optBoolean("includeCrash", true),
    ) {
        val list = DikcizDiagnosticsCommands.crashLogs(
            homeConfigStore.logDirectory,
            java.io.File(filesDir, "logs"),
            name = null,
            maxBytes = 16_384,
        )
        val newest = list.optJSONArray("crashes")
            ?.optJSONObject(0)?.optString("name")
        if (newest.isNullOrBlank()) {
            list
        } else {
            DikcizDiagnosticsCommands.crashLogs(
                homeConfigStore.logDirectory,
                java.io.File(filesDir, "logs"),
                name = newest,
                maxBytes = 16_384,
            )
        }
    }
    component(
        "accessibilityDemand",
        DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS,
        include = true,
    ) { DikcizAccessibilityDemandCoordinator.diagnostics() }
    component(
        "iconCache",
        DikcizDiagnosticsCommands.TYPE_LISTENER_STATUS,
        include = true,
    ) { appIconCache.stats() }
    bundle.put("omitted", omitted)
    return DikcizDiagnosticsCommands.enforceBundleCap(bundle)
}

internal fun DikcizHomeActivity.gesturesGetAutomation(): JSONObject {
    val configuration = t4Configuration()
    val effective = DikcizProfiles.effectiveGestures(configuration)
    return with(DikcizGesturesCodec) { effective.toResultJson() }
        .put(
            "base",
            with(DikcizGesturesCodec) {
                configuration.gestures.toResultJson()
            },
        )
        .put(
            "overrideSource",
            if (DikcizProfiles.activeProfile(configuration)
                    .gestureMappings != null
            ) {
                "profile"
            } else {
                "base"
            },
        )
        .put("configRevision", t4Revision(configuration))
}

/**
 * toggleDnd authoring gate (B1): introducing/changing a
 * toggleDnd mapping in any source (base/profile) needs
 * DND authoring authority; preserving an identical mapping
 * does not. Authorized saves pin the mapping (see
 * DikcizToggleDndPins); unauthorized saves never pin.
 */

internal fun DikcizHomeActivity.gesturesUpdateAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val patch = command.request.getJSONObject(
        DikcizAutomationControlPlane.KEY_PATCH,
    )
    val (_, updated) = t4Mutate(command, "gesturesUpdate") { configuration ->
        val gestures = DikcizGesturesCodec.applyPatch(
            configuration.gestures, patch,
            DikcizAutomationControlPlane.KEY_PATCH,
        )
        requireToggleDndAuthoring(
            command, configuration.gestures.mappings, gestures.mappings,
        )
        configuration.copy(gestures = gestures)
    }
    syncToggleDndPinsIfAuthorized(
        command, "base", updated.gestures.mappings,
    )
    return gesturesGetAutomation()
        .put("state", "applied")
        .put(
            KEY_DOWNGRADE_WARNING,
            "launcher.gestures is preserved but ignored by builds " +
                "before 0.44.0, which keep the fixed swipe-up drawer.",
        )
        .put("configRevision", t4Revision(updated))
}

internal fun DikcizHomeActivity.searchProvidersGetAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val configuration = t4Configuration()
    return DikcizSearchProvidersCodec.resultJson(
        applicationContext,
        configuration.searchProviders,
        DikcizSearchProviderStore.read(applicationContext),
        includePrivateDetails =
            DikcizActorPipeline.maySeeSearchPrivateState(command.actor),
    ).put("configRevision", t4Revision(configuration))
}

internal fun DikcizHomeActivity.searchProvidersUpdateAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val patch = command.request.getJSONObject(
        DikcizAutomationControlPlane.KEY_PATCH,
    )
    // Private state (custom actions/file roots/web template)
    // needs search execute authority on top of update (B1);
    // edit.v5 edits provider enable/order only.
    if (patch.has("customActions") || patch.has("fileRoots") ||
        patch.has("webSearchUrlTemplate")
    ) {
        DikcizActorPipeline.requireWriteSearchPrivateState(command.actor)
    }
    var privateState: DikcizSearchProviderPrivateState? = null
    val (_, updated) = t4Mutate(
        command, "searchProvidersUpdate",
    ) { configuration ->
        val result = DikcizSearchProvidersCodec.applyPatch(
            configuration.searchProviders,
            DikcizSearchProviderStore.read(applicationContext),
            patch,
            DikcizAutomationControlPlane.KEY_PATCH,
        )
        privateState = result.privateState
        configuration.copy(searchProviders = result.configuration)
    }
    // Private state is written only after the config revision
    // committed; a failed private write is reported, not hidden.
    val privateWritten = privateState?.let {
        DikcizSearchProviderStore.write(applicationContext, it)
    }
    return searchProvidersGetAutomation(command)
        .put("state", "applied")
        .put(
            "privateStateWritten",
            privateWritten ?: JSONObject.NULL,
        )
        .put(
            KEY_DOWNGRADE_WARNING,
            if (updated.searchProviders.providers.any {
                    it.kind == DikcizSearchProviderKind.Muse
                }
            ) {
                "launcher.searchProviders with the muse provider " +
                    "kind is rejected by builds before 0.46.0 " +
                    "(unknown provider kind); remove the muse " +
                    "provider before downgrading."
            } else {
                "launcher.searchProviders is preserved but " +
                    "ignored by builds before 0.44.0."
            },
        )
        .put("configRevision", t4Revision(updated))
}

internal fun DikcizHomeActivity.searchProvidersQueryAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val configuration = t4Configuration()
    val query = command.request.getString(
        DikcizAutomationControlPlane.KEY_QUERY,
    )
    val limit = command.request.optInt(
        DikcizAutomationControlPlane.KEY_LIMIT, 30,
    )
    val outcome = DikcizSearchProviders.query(
        applicationContext,
        configuration.searchProviders,
        DikcizSearchProviderStore.read(applicationContext),
        query,
        searchAppCandidates(configuration),
        limit,
        includeKinds =
            DikcizActorPipeline.searchProviderKinds(command.actor),
        groupMembersByPackage = groupMembersByPackage(),
        hiddenPackages = configuration.frecency.hiddenPackages,
        conditionalRanking =
            configuration.frecency.providerConditionalRanking,
        tagsByPackage = configuration.frecency.tags,
        notesByPackage = configuration.frecency.notes,
        smartGroups = configuration.frecency.smartGroups,
        savedSearches = configuration.frecency.savedSearches,
    )
    return JSONObject()
        .put("query", query)
        .put(
            "results",
            JSONArray(outcome.results.map(DikcizSearchResult::toJson)),
        )
        .put("providers", outcome.providerStatus)
}

internal fun DikcizHomeActivity.searchProviderExecuteAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val configuration = t4Configuration()
    val providerId = command.request.getString(
        DikcizAutomationControlPlane.KEY_PROVIDER_ID,
    )
    val actionId = command.request.getString(
        DikcizAutomationControlPlane.KEY_ACTION_ID,
    )
    val provider = configuration.searchProviders.provider(providerId)
        ?: throw launcherFailure(
            "provider_not_found", "Search provider does not exist",
        )
    // Kind authority re-checked at execute time (N1): a caller
    // without contacts/files authority cannot execute those
    // kinds even with a guessed action id.
    val kinds = DikcizActorPipeline.searchProviderKinds(command.actor)
    if (kinds != null && provider.kind !in kinds) {
        throw DikcizAutomationRequestException(
            DikcizActorPipeline.ERROR_DENIED,
            "search provider kind ${provider.kind.persistedValue} " +
                "requires its data grant",
        )
    }
    val hidden = configuration.frecency.hiddenPackages
    return DikcizSearchProviders.execute(
        applicationContext,
        provider,
        DikcizSearchProviderStore.read(applicationContext),
        actionId,
        command.request.optString(
            DikcizAutomationControlPlane.KEY_QUERY,
        ).takeIf { it.isNotBlank() },
        actor = command.actor,
    ) { component ->
        // Hidden apps stay hidden on this surface too.
        component.packageName !in hidden &&
            launchExplicitComponent(component)
    }
}

/**
 * Category document with hidden members redacted for
 * actors without hidden authority, matching app-group
 * widget documents. Ungrouped/suggestions exclude hidden
 * apps on the same terms.
 */

internal fun DikcizHomeActivity.categoriesListAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val configuration = t4Configuration()
    val limit = command.request.optInt(
        DikcizAutomationControlPlane.KEY_LIMIT, 512,
    )
    return categoriesDocument(configuration, limit)
        .put("configRevision", t4Revision(configuration))
}

internal fun DikcizHomeActivity.categorySuggestAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val configuration = t4Configuration()
    val categories = DikcizCategories.effective(configuration)
    // Per copy, not per package: a grouped personal copy
    // must not hide its ungrouped work copy (NS-4).
    val grouped = DikcizCategories.groupedCopyKeys(categories)
    val blocked = if (actorMaySeeHidden()) {
        emptySet()
    } else {
        configuration.frecency.hiddenPackages +
            configuration.frecency.dontLearnPackages
    }
    val apps = launchableApps()
    val ungrouped = apps
        .filter { app ->
            dikcizCopyKey(app.serializedTargetKey) !in grouped &&
                app.component.packageName != packageName &&
                app.component.packageName !in blocked
        }
        .distinctBy { it.serializedTargetKey }
    val suggestions = DikcizCategorySuggester.suggest(
        ungrouped,
        categories,
        categoryEvidence(configuration, apps),
        organization = configuration.categoryOrganization,
        drawerOrganization = configuration.drawerOrganization,
    ) { category -> resolveAppGroupMembers(category.components) }
    val limit = command.request.optInt(
        DikcizAutomationControlPlane.KEY_LIMIT, 512,
    )
    return JSONObject()
        .put(
            "suggestions",
            JSONArray(suggestions.take(limit).map { suggestion ->
                JSONObject()
                    .put("label", suggestion.label)
                    .put("component", suggestion.component)
                    .put("packageName", suggestion.packageName)
                    .put(
                        "categoryId",
                        suggestion.categoryId ?: JSONObject.NULL,
                    )
                    .put(
                        "categoryTitle",
                        suggestion.categoryTitle ?: JSONObject.NULL,
                    )
                    .put(
                        "suggestedNewCategory",
                        suggestion.suggestedNewCategory
                            ?: JSONObject.NULL,
                    )
                    .put("score", suggestion.score)
                    .put("confidence", suggestion.confidence)
                    .put("evidenceTier", suggestion.tier.name)
                    .put("reasons", JSONArray(suggestion.reasons))
            }),
        )
        .put("suggestionCount", suggestions.size)
        .put("ungroupedCount", ungrouped.size)
        .put(
            "materialized",
            DikcizCategories.isMaterialized(configuration),
        )
        .put("configRevision", t4Revision(configuration))
}

/**
 * C4 propose: store waiting rows, change no category.
 * The reply counts accepted and skipped apps; skipped
 * hidden, archived and don't-learn apps are counted
 * without being named, and no other client's proposal
 * (or reason) is ever returned.
 */
internal fun DikcizHomeActivity.categoryProposeAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val request = command.request
    val configuration = t4Configuration()
    val expectedRevision = request.optString(
        DikcizAutomationControlPlane.KEY_EXPECTED_CONFIG_REVISION,
    ).takeIf { it.isNotBlank() }
    val revision = t4Revision(configuration)
    if (expectedRevision != null && expectedRevision != revision) {
        throw DikcizAutomationRequestException(
            "config_revision_conflict",
            "Configuration is at revision $revision, not " +
                "the expected $expectedRevision; re-read and retry",
        )
    }
    val categories = DikcizCategories.effective(configuration)
    val categoryId = request.optString(
        DikcizAutomationControlPlane.KEY_CATEGORY_ID,
    ).takeIf { request.has(DikcizAutomationControlPlane.KEY_CATEGORY_ID) }
    val existing = categoryId?.let { id ->
        categories.firstOrNull { it.id == id }
            ?: throw launcherFailure(
                "category_not_found",
                "Category $id does not exist",
            )
    }
    val title = existing?.title ?: request.getString(
        DikcizAutomationControlPlane.KEY_TITLE,
    ).trim()
    if (title.isEmpty() || title.length >
        DikcizCategoriesConfiguration.MAXIMUM_TITLE_CHARACTERS
    ) {
        throw launcherFailure(
            "validation_failed",
            "title must be 1 to " +
                "${DikcizCategoriesConfiguration.MAXIMUM_TITLE_CHARACTERS} characters",
        )
    }
    val proposals = request.getJSONArray(
        DikcizAutomationControlPlane.KEY_PROPOSALS,
    )
    val now = System.currentTimeMillis()
    val access = command.access
        ?: command.actor?.effective?.access
    val rows = mutableListOf<DikcizCategoryProposal>()
    var skipped = 0
    val seen = mutableSetOf<String>()
    for (index in 0 until proposals.length()) {
        val entry = proposals.getJSONObject(index)
        val component = entry.getString(
            DikcizAutomationControlPlane.KEY_COMPONENT,
        )
        if (!seen.add(dikcizCopyKey(component))) {
            skipped += 1
            continue
        }
        if (DikcizCategoryProposals.skipReason(
                configuration, categoryId, title, component,
                packageName,
            ) != null
        ) {
            skipped += 1
            continue
        }
        rows += DikcizCategoryProposal(
            id = DikcizCategoryProposals.newId(),
            tokenId = access?.id,
            clientName = access?.name ?: "Owner",
            categoryId = categoryId,
            categoryTitle = title,
            component = component,
            reason = DikcizCategoryProposals.sanitizeReason(
                entry.optString(
                    DikcizAutomationControlPlane.KEY_REASON,
                ),
            ),
            createdAt = now,
            expiresAt = now +
                DikcizCategoryProposals.EXPIRY_MILLISECONDS,
        )
    }
    if (rows.isNotEmpty()) {
        val stored = DikcizCategoryProposals.add(
            DikcizCategoryProposals.file(filesDir),
            rows, now, remoteAccessAuth.liveTokenIds(now),
        ) ?: throw launcherFailure(
            "validation_failed",
            "at most ${DikcizCategoryProposals.MAXIMUM_ROWS} " +
                "category proposals may wait for review; " +
                "this proposal was not stored",
        )
        check(stored.size >= rows.size)
    }
    return JSONObject()
        .put(
            DikcizAutomationControlPlane.KEY_ACTION,
            DikcizAutomationControlPlane.ACTION_PROPOSE,
        )
        .put(
            DikcizAutomationControlPlane.KEY_CATEGORY_ID,
            categoryId ?: JSONObject.NULL,
        )
        .put(DikcizAutomationControlPlane.KEY_TITLE, title)
        .put("proposed", rows.size)
        .put("skipped", skipped)
        .put("changed", false)
        .put("configRevision", revision)
}

internal fun DikcizHomeActivity.categoryManageAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val request = command.request
    val action = request.getString(
        DikcizAutomationControlPlane.KEY_ACTION,
    )
    if (action == DikcizAutomationControlPlane.ACTION_PROPOSE) {
        return categoryProposeAutomation(command)
    }
    var resultCategoryId: String? = null
    var changed = false
    val (_, updated) = t4Mutate(
        command, "categoryManage $action",
    ) { configuration ->
        var deletedCategoryId: String? = null
        // DW-5 pin parity: manual MCP edits pin exactly like
        // UI edits. Assign/create record positive pins and
        // clear negative pins; unassign removes the positive
        // pin and records a negative pin so auto-organisation
        // never re-adds what the owner removed by hand.
        val assignedPairs = mutableListOf<Pair<String, String>>()
        val unassignedPairs = mutableListOf<Pair<String, String>>()
        val categories =
            DikcizCategories.effective(configuration).toMutableList()
        fun find(id: String): Int {
            val index = categories.indexOfFirst { it.id == id }
            if (index < 0) {
                throw launcherFailure(
                    "category_not_found",
                    "Category $id does not exist",
                )
            }
            return index
        }
        fun components(): List<String> {
            val values = mutableListOf<String>()
            if (request.has(
                    DikcizAutomationControlPlane.KEY_COMPONENT,
                )
            ) {
                values += request.getString(
                    DikcizAutomationControlPlane.KEY_COMPONENT,
                )
            }
            if (request.has(
                    DikcizAutomationControlPlane.KEY_COMPONENTS,
                )
            ) {
                val array = request.getJSONArray(
                    DikcizAutomationControlPlane.KEY_COMPONENTS,
                )
                for (index in 0 until array.length()) {
                    values += array.getString(index)
                }
            }
            // Dedupe by copy (package + profile serial),
            // never by package alone: personal and work
            // copies are distinct members (NS-4).
            return values.distinctBy { dikcizCopyKey(it) }
        }
        when (action) {
            DikcizAutomationControlPlane.ACTION_CREATE -> {
                val title = request.getString(
                    DikcizAutomationControlPlane.KEY_TITLE,
                ).trim()
                if (title.isEmpty() || title.length >
                    DikcizCategoriesConfiguration
                        .MAXIMUM_TITLE_CHARACTERS
                ) {
                    throw launcherFailure(
                        "validation_failed",
                        "title must be 1 to " +
                            "${DikcizCategoriesConfiguration.MAXIMUM_TITLE_CHARACTERS} characters",
                    )
                }
                if (categories.size >=
                    DikcizCategoriesConfiguration.MAXIMUM_CATEGORIES
                ) {
                    throw launcherFailure(
                        "validation_failed",
                        "at most " +
                            "${DikcizCategoriesConfiguration.MAXIMUM_CATEGORIES} categories",
                    )
                }
                val id = if (request.has(
                        DikcizAutomationControlPlane.KEY_CATEGORY_ID,
                    )
                ) {
                    request.getString(
                        DikcizAutomationControlPlane.KEY_CATEGORY_ID,
                    )
                } else {
                    DikcizCategories.newCategoryId(title, categories)
                }
                if (categories.any {
                        it.id.equals(id, ignoreCase = true)
                    }
                ) {
                    throw launcherFailure(
                        "category_exists",
                        "Category $id already exists",
                    )
                }
                val createdComponents = components()
                categories += DikcizAppCategory(
                    id = id,
                    title = title,
                    components = createdComponents,
                )
                createdComponents.forEach { component ->
                    assignedPairs += id to component
                }
                resultCategoryId = id
                changed = true
            }
            DikcizAutomationControlPlane.ACTION_RENAME -> {
                val id = request.getString(
                    DikcizAutomationControlPlane.KEY_CATEGORY_ID,
                )
                val title = request.getString(
                    DikcizAutomationControlPlane.KEY_TITLE,
                ).trim()
                if (title.isEmpty() || title.length >
                    DikcizCategoriesConfiguration
                        .MAXIMUM_TITLE_CHARACTERS
                ) {
                    throw launcherFailure(
                        "validation_failed",
                        "title must be 1 to " +
                            "${DikcizCategoriesConfiguration.MAXIMUM_TITLE_CHARACTERS} characters",
                    )
                }
                val index = find(id)
                changed = categories[index].title != title
                categories[index] =
                    categories[index].copy(title = title)
                resultCategoryId = id
            }
            DikcizAutomationControlPlane.ACTION_DELETE -> {
                val id = request.getString(
                    DikcizAutomationControlPlane.KEY_CATEGORY_ID,
                )
                if (!request.optBoolean(
                        DikcizAutomationControlPlane.KEY_CONFIRM,
                    )
                ) {
                    throw launcherFailure(
                        "confirmation_required",
                        "categoryManage delete requires confirm true",
                    )
                }
                categories.removeAt(find(id))
                deletedCategoryId = id
                resultCategoryId = id
                changed = true
            }
            DikcizAutomationControlPlane.ACTION_ASSIGN,
            DikcizAutomationControlPlane.ACTION_UNASSIGN,
            -> {
                val id = request.getString(
                    DikcizAutomationControlPlane.KEY_CATEGORY_ID,
                )
                val index = find(id)
                val category = categories[index]
                val copies = category.components
                    .mapTo(mutableSetOf()) { dikcizCopyKey(it) }
                var members = category.components
                for (component in components()) {
                    val copyKey = dikcizCopyKey(component)
                    if (action ==
                        DikcizAutomationControlPlane.ACTION_ASSIGN
                    ) {
                        assignedPairs += id to component
                        if (copyKey !in copies) {
                            if (members.size >=
                                DikcizCategoriesConfiguration
                                    .MAXIMUM_COMPONENTS
                            ) {
                                throw launcherFailure(
                                    "validation_failed",
                                    "category holds at most " +
                                        "${DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS} apps",
                                )
                            }
                            members = members + component
                            copies += copyKey
                            changed = true
                        }
                    } else {
                        // Recorded even when the copy was not a
                        // member: unassign is also how a caller
                        // pre-emptively excludes a pair.
                        unassignedPairs += id to component
                        if (copyKey in copies) {
                            members = members.filterNot {
                                dikcizCopyKey(it) == copyKey
                            }
                            copies -= copyKey
                            changed = true
                        }
                    }
                }
                categories[index] =
                    category.copy(components = members)
                resultCategoryId = id
            }
            else -> throw launcherFailure(
                "validation_failed",
                "action must be create, rename, delete, " +
                    "assign, or unassign",
            )
        }
        var next = DikcizCategories.withCategories(
            configuration, categories,
        )
        if (assignedPairs.isNotEmpty() ||
            unassignedPairs.isNotEmpty()
        ) {
            val afterAssign = DikcizCategoryPinParity.assigned(
                next.categoryOrganization,
                next.drawerOrganization,
                assignedPairs,
            )
            val (organization, drawerOrganization) =
                DikcizCategoryPinParity.unassigned(
                    afterAssign.first,
                    afterAssign.second,
                    unassignedPairs,
                )
            if (organization != next.categoryOrganization ||
                drawerOrganization != next.drawerOrganization
            ) {
                changed = true
            }
            next = next.copy(
                categoryOrganization = organization,
                drawerOrganization = drawerOrganization,
            )
        }
        // A deleted category leaves no orphan pins behind,
        // positive or negative.
        deletedCategoryId?.let { deletedId ->
            val (organization, drawerOrganization) =
                DikcizCategoryPinParity.categoryDeleted(
                    next.categoryOrganization,
                    next.drawerOrganization,
                    deletedId,
                )
            next.copy(
                categoryOrganization = organization,
                drawerOrganization = drawerOrganization,
            )
        } ?: next
    }
    return categoriesDocument(updated, 512)
        .put(DikcizAutomationControlPlane.KEY_ACTION, action)
        .put(
            DikcizAutomationControlPlane.KEY_CATEGORY_ID,
            resultCategoryId ?: JSONObject.NULL,
        )
        .put("changed", changed)
        .put(
            KEY_DOWNGRADE_WARNING,
            "launcher.categories is preserved but ignored by " +
                "builds before 0.78.0; a placed categories " +
                "widget does not load there.",
        )
        .put("configRevision", t4Revision(updated))
}

internal fun DikcizHomeActivity.profilesListAutomation(): JSONObject =
    DikcizProfilesCodec.resultJson(t4Configuration())
        .put("configRevision", t4Revision(t4Configuration()))

internal fun DikcizHomeActivity.profileSwitchAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val profileId = command.request.getString(
        DikcizAutomationControlPlane.KEY_PROFILE_ID,
    )
    val dryRun = command.request.optBoolean(
        DikcizAutomationControlPlane.KEY_DRY_RUN, false,
    )
    if (dryRun) {
        val configuration = t4Configuration()
        val diff = DikcizProfiles.switchDiff(configuration, profileId)
            ?: throw launcherFailure(
                "profile_not_found", "Layout profile does not exist",
            )
        return JSONObject()
            .put("state", "dry_run")
            .put("dryRun", true)
            .put("diff", diff)
            .put("configRevision", t4Revision(configuration))
    }
    var diff: JSONObject? = null
    val (before, updated) = t4Mutate(
        command, "profileSwitch $profileId",
    ) { configuration ->
        diff = DikcizProfiles.switchDiff(configuration, profileId)
        DikcizProfiles.applySwitch(configuration, profileId)
            ?: throw launcherFailure(
                "profile_not_found", "Layout profile does not exist",
            )
    }
    if (DikcizProfiles.activeProfile(before).id != profileId) {
        DikcizChangeFeed.profileChanged(
            applicationContext, t4ActorLabel(command), profileId,
        )
    }
    return profilesListAutomation()
        .put("state", "applied")
        .put("dryRun", false)
        .put("diff", diff ?: JSONObject.NULL)
        .put("configRevision", t4Revision(updated))
}

internal fun DikcizHomeActivity.profilesUpdateAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val patch = command.request.getJSONObject(
        DikcizAutomationControlPlane.KEY_PATCH,
    )
    val (before, updated) = t4Mutate(
        command, "profilesUpdate",
    ) { configuration ->
        val profiles = DikcizProfilesCodec.applyPatch(
            configuration, patch,
            DikcizAutomationControlPlane.KEY_PATCH,
        )
        val beforeById = configuration.profiles.profiles
            .associateBy { it.id }
        for (profile in profiles.profiles) {
            requireToggleDndAuthoring(
                command,
                beforeById[profile.id]?.gestureMappings,
                profile.gestureMappings,
            )
        }
        var next = configuration.copy(profiles = profiles)
        if (patch.has("activeProfileId")) {
            // Policy check on the applied profile target, not
            // only on profilesUpdate as a whole.
            val appliedProfileId = profiles.activeProfileId
                ?: DikcizProfiles.activeProfile(next).id
            if (appliedProfileId !=
                DikcizProfiles.activeProfile(configuration).id
            ) {
                DikcizPolicy.requireCommandTarget(
                    command.actor ?: DikcizActor.ownerUi("home"),
                    "profileSwitch",
                    JSONObject().put("profileId", appliedProfileId),
                    safeMode = isSafeMode,
                    executionId = "${command.executionId}" +
                        ":profileSwitch:$appliedProfileId",
                )
            }
            next = DikcizProfiles.applySwitch(
                next, profiles.activeProfileId
                    ?: DikcizProfiles.activeProfile(next).id,
            ) ?: next
        }
        // An upsert removing the selected/home page repairs
        // the selection into the active profile.
        DikcizProfiles.repairSelection(next)
    }
    for (profile in updated.profiles.profiles) {
        syncToggleDndPinsIfAuthorized(
            command, "profile:${profile.id}", profile.gestureMappings,
        )
    }
    val deletedProfileIds = before.profiles.profiles
        .map { it.id }.toSet() -
        updated.profiles.profiles.map { it.id }.toSet()
    if (deletedProfileIds.isNotEmpty()) {
        DikcizDndPinStore.revokePins(
            applicationContext,
            deletedProfileIds.flatMap { id ->
                DikcizToggleDndPins.pinKeysFor("profile:$id")
            }.toSet(),
        )
    }
    val activeId = DikcizProfiles.activeProfile(updated).id
    if (DikcizProfiles.activeProfile(before).id != activeId) {
        DikcizChangeFeed.profileChanged(
            applicationContext, t4ActorLabel(command), activeId,
        )
    }
    return profilesListAutomation()
        .put("state", "applied")
        .put(
            KEY_DOWNGRADE_WARNING,
            "launcher.profiles is preserved but ignored by builds " +
                "before 0.44.0, which page through every page.",
        )
        .put("configRevision", t4Revision(updated))
}

internal fun DikcizHomeActivity.dndGetAutomation(): JSONObject =
    DikcizDnd.document(applicationContext)

internal fun DikcizHomeActivity.dndSetAutomation(
    command: DikcizAutomationCommand,
): JSONObject {
    val filter = checkNotNull(
        DikcizDndFilter.fromPersistedValue(
            command.request.getString(
                DikcizAutomationControlPlane.KEY_FILTER,
            ),
        ),
    )
    return DikcizDnd.setFilter(applicationContext, filter)
}

internal fun DikcizHomeActivity.listenerKeepaliveSetAutomation(
    command: DikcizAutomationCommand,
): JSONObject =
    DikcizControlPlaneRuntime.listenerKeepaliveSet(command)

internal fun DikcizHomeActivity.moveAutomationWidget(command: DikcizAutomationCommand): JSONObject {
    return relocateAutomationWidget(command, isResize = false)
}

internal fun DikcizHomeActivity.resizeAutomationWidget(command: DikcizAutomationCommand): JSONObject {
    return relocateAutomationWidget(command, isResize = true)
}

/**
 * Moves or resizes one item to an explicit rectangle. A rejected request writes nothing
 * and reports the same typed failure the native gesture would.
 */

internal fun DikcizHomeActivity.relocateAutomationWidget(
    command: DikcizAutomationCommand,
    isResize: Boolean,
): JSONObject {
    val configuration = homeConfiguration ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    val address = command.request.getString(DikcizAutomationControlPlane.KEY_WIDGET_ADDRESS)
    val target = configuration.widgetTarget(address) ?: throw automationFailure(MESSAGE_WIDGET_NOT_FOUND)
    val page = configuration.pages.first { candidate -> candidate.id == target.pageID }
    val widget = page.widgets.first { candidate -> candidate.id == target.widgetID }
    if (widget is QuarantinedHomeWidget) {
        throw launcherFailure(
            "item_quarantined",
            "Quarantined widget cannot be moved or resized",
        )
    }
    val requested = requestedAutomationCell(command)
        ?: throw automationFailure(MESSAGE_GRID_CELL_REQUIRED)
    val placement = DikcizGridLayoutEngine.moveCandidate(
        grid = configuration.nativeGrid,
        occupied = page.occupiedCells(),
        current = widget.cell,
        target = requested,
    )
    if (placement is DikcizGridPlacement.Rejected) {
        dikcizLogger.warn(
            if (isResize) EVENT_WIDGET_RESIZE_REJECTED else EVENT_WIDGET_MOVE_REJECTED,
            mapOf(
                FIELD_PAGE_ID to page.id,
                FIELD_REASON to placement.failure.persistedValue,
                FIELD_WIDGET_ID to widget.id,
            ),
        )
        throw gridFailure(placement.failure)
    }
    val cell = (placement as DikcizGridPlacement.Placed).rectangle
    if (!updateConfiguration { current ->
        current.replacePage(page.id) { currentPage ->
            currentPage.replaceWidget(widget.id) { currentWidget -> currentWidget.withCell(cell) }
        }
    }) {
        throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
    }
    dikcizLogger.info(
        if (isResize) EVENT_WIDGET_RESIZED else EVENT_WIDGET_MOVED,
        mapOf(
            FIELD_COLUMN to cell.column,
            FIELD_COLUMN_SPAN to cell.columnSpan,
            FIELD_ROW to cell.row,
            FIELD_ROW_SPAN to cell.rowSpan,
            FIELD_WIDGET_ID to widget.id,
        ),
    )
    val savedPage = homeConfiguration?.pages?.first { candidate -> candidate.id == page.id }
        ?: throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    val savedWidget = savedPage.widgets.first { candidate -> candidate.id == widget.id }
    return DikcizWebWidgetContext.widgetDocument(
        savedPage, savedWidget, hiddenPackages = hiddenRedactionSet(),
    )
}

internal fun DikcizHomeActivity.requestedAutomationCell(command: DikcizAutomationCommand): DikcizGridRectangle? {
    val cell = command.request.optJSONObject(DikcizAutomationControlPlane.KEY_CELL) ?: return null
    return DikcizGridRectangle(
        column = cell.getInt(DikcizAutomationControlPlane.KEY_COLUMN),
        row = cell.getInt(DikcizAutomationControlPlane.KEY_ROW),
        columnSpan = cell.getInt(DikcizAutomationControlPlane.KEY_COLUMN_SPAN),
        rowSpan = cell.getInt(DikcizAutomationControlPlane.KEY_ROW_SPAN),
    )
}

internal fun DikcizHomeActivity.buildAutomationWidget(
    widgetType: String,
    cell: DikcizGridRectangle,
    request: JSONObject,
    templatePackage: DikcizHtmlWidgetPackage? = null,
): HomeWidget {
    val title = if (request.has(DikcizAutomationControlPlane.KEY_TITLE)) {
        request.getString(DikcizAutomationControlPlane.KEY_TITLE)
    } else {
        templatePackage?.title ?: automationWidgetTitle(widgetType)
    }
    val widgetID = newWidgetID(title) ?: throw automationFailure(MESSAGE_WIDGET_ID_UNAVAILABLE)
    return when (widgetType) {
        AUTOMATION_WIDGET_TYPE_HTML -> HtmlHomeWidget(
            id = widgetID,
            title = title,
            html = templatePackage?.html
                ?: getString(R.string.dikciz_html_widget_blank_document),
            css = templatePackage?.css ?: "",
            javascript = templatePackage?.javascript ?: "",
            heightMode = templatePackage?.defaultHeightMode ?: HtmlWidgetHeightMode.Fixed,
            enabled = true,
            cell = cell,
        )

        DikcizAutomationControlPlane.WIDGET_TYPE_APP_GROUP -> {
            val components = request.getJSONArray(DikcizAutomationControlPlane.KEY_COMPONENTS)
            AppGroupHomeWidget(
                id = widgetID,
                title = title,
                components = (0 until components.length()).map(components::getString),
                enabled = true,
                cell = cell,
            )
        }

        AUTOMATION_WIDGET_TYPE_SUGGESTIONS -> SuggestionsHomeWidget(
            id = widgetID,
            title = title,
            enabled = true,
            cell = cell,
        )

        DikcizCategoriesWidgetMigration.CATEGORIES_WIDGET_TYPE ->
            throw launcherFailure(
                "validation_failed",
                DikcizCategoriesWidgetMigration.REMOVED_MESSAGE,
            )

        else -> throw automationFailure(MESSAGE_UNSUPPORTED_WIDGET_TYPE)
    }
}

/** Inserts an already-placed widget without re-running placement. */
internal fun DikcizHomeActivity.insertAutomationWidget(pageID: String, widget: HomeWidget): Boolean {
    return updateConfiguration { current ->
        val page = current.pages.firstOrNull { it.id == pageID }
            ?: throw DikcizAutomationRequestException("page_not_found", "Widget target page disappeared")
        if (page.locked) throw DikcizAutomationRequestException("page_locked", "Widget target page is locked")
        current.replacePage(pageID) { it.copy(widgets = it.widgets + widget) }.copy(selectedPageID = pageID)
    }
}

internal fun DikcizHomeActivity.findAutomationView(command: DikcizAutomationCommand): JSONObject {
    val semanticID = command.request.getString(DikcizAutomationControlPlane.KEY_SEMANTIC_ID)
    refreshActiveDialogReferencesHidden()
    if (!actorMaySeeHidden() &&
        referencesHiddenApp(semanticID, automationViews[semanticID])
    ) {
        return JSONObject().put(KEY_FOUND, false)
            .put(KEY_SEMANTIC_ID, SEMANTIC_HIDDEN_REDACTED)
    }
    if (DikcizPolicy.isPolicySemanticId(semanticID) &&
        DikcizActorContext.current()?.effective?.isOwner != true
    ) {
        return JSONObject().put(KEY_FOUND, false)
            .put(KEY_SEMANTIC_ID, "policy:redacted")
    }
    var view = automationViewForSemanticID(semanticID, refreshProviderViews = true)
    if (view == null && settingsHostHolder?.reveal(semanticID) == true) {
        // ST-5: the host navigated to the row's screen.
        view = automationViewForSemanticID(semanticID, refreshProviderViews = true)
    }
    if (view == null) {
        return JSONObject().put(KEY_FOUND, false).put(KEY_SEMANTIC_ID, semanticID)
    }
    return JSONObject().put(KEY_FOUND, true).put(KEY_NODE, describeAutomationView(semanticID, view))
}

private val PHONE_ONLY_SEMANTIC_IDS = setOf(
    SEMANTIC_REMOTE_AUTH_PASSWORD,
    SEMANTIC_REMOTE_AUTH_PASSWORD_CONFIRMATION,
    SEMANTIC_REMOTE_AUTH_SET_PASSWORD,
    SEMANTIC_REMOTE_AUTH_CLEAR_PASSWORD,
    "$SEMANTIC_REMOTE_AUTH_CLEAR_PASSWORD:confirm",
    SEMANTIC_CONTROL_PORTS_LISTEN_ADDRESS,
)
private const val SEMANTIC_REMOTE_TOKENS_PREFIX = "remote-tokens:"

/**
 * A tap runs the page's own handler, which acts as the owner.
 * What a direct command refuses must not be reachable that
 * way: the owner password and listen address change only by
 * hand, and tokens and ports need an owner credential.
 */
private fun requirePhoneOnlySemantic(semanticID: String) {
    if (semanticID in PHONE_ONLY_SEMANTIC_IDS) {
        throw DikcizAutomationRequestException(
            DikcizActorPipeline.ERROR_DENIED,
            "The remote password and listen address change only on the phone, in " +
                "${DikcizSettingsPolicy.phoneOnlyPage(DikcizSettingsCommands.TYPE_PORTS_SET)}, " +
                "Remote access and Control ports",
        )
    }
    val ownerOnly = semanticID.startsWith(SEMANTIC_REMOTE_TOKENS_PREFIX) ||
        semanticID.startsWith(SEMANTIC_CONTROL_PORTS_PREFIX)
    if (ownerOnly && DikcizActorContext.current()?.effective?.isOwner != true) {
        throw DikcizAutomationRequestException(
            DikcizActorPipeline.ERROR_DENIED,
            "Access tokens and listener settings need an owner credential",
        )
    }
}

internal fun DikcizHomeActivity.tapAutomationView(command: DikcizAutomationCommand): JSONObject {
    val semanticID = command.request.getString(DikcizAutomationControlPlane.KEY_SEMANTIC_ID)
    requireHiddenTapAuthority(semanticID)
    requireRealOwnerTouchSemantic(semanticID)
    requirePhoneOnlySemantic(semanticID)
    if (isSafeMode && semanticID !in SAFE_MODE_ACTION_SEMANTIC_IDS) {
        dikcizLogger.warn(
            EVENT_SAFE_MODE_MUTATION_REJECTED,
            mapOf(
                FIELD_COMMAND_TYPE to command.type,
                FIELD_SEMANTIC_ID to loggableSemanticID(semanticID),
            ),
        )
        throw automationFailure(MESSAGE_SAFE_MODE_READ_ONLY)
    }
    // IF-09 / B4: new config rows need config-write
    // authority for automation activation (direct tap and
    // ST-5 activate alike); UI_CONTROL alone cannot flip
    // frecency/chrome switches or open gesture/dock-count
    // choosers. Existing rows are unchanged.
    val settingsRow = SettingsRegistry.resolve(semanticID)
    if (settingsRow?.requiresConfigAuthority() == true &&
        !DikcizUndoCommands.hasConfigWriteAuthority(
            command.actor ?: DikcizActorContext.current(),
        )
    ) {
        throw DikcizAutomationRequestException(
            DikcizActorPipeline.ERROR_DENIED,
            "Settings row $semanticID requires " +
                "configuration-change authority",
        )
    }
    if (automationViewForSemanticID(semanticID) == null) {
        // ST-5: settings open, row on another screen — the host
        // navigates and does what a tap on the row does, under
        // the same gates checked above.
        when (settingsHostHolder?.activate(semanticID)) {
            RowResult.Activated -> {
                dikcizLogger.debug(
                    EVENT_AUTOMATION_TAPPED,
                    mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
                )
                val node = automationViewForSemanticID(semanticID)
                    ?.let { describeAutomationView(semanticID, it) }
                    ?: JSONObject().put(KEY_SEMANTIC_ID, semanticID)
                return JSONObject().put(KEY_NODE, node)
            }
            RowResult.RefusedSafeMode ->
                throw automationFailure(MESSAGE_SAFE_MODE_READ_ONLY)
            else -> Unit
        }
    }
    val view = requireAutomationView(semanticID)
    val wasHandled = tapAutomationWidget(semanticID) || tapAutomationControl(view)
    if (!wasHandled) {
        throw automationFailure(MESSAGE_VIEW_NOT_ACTIONABLE)
    }
    dikcizLogger.debug(
        EVENT_AUTOMATION_TAPPED,
        mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
    )
    return JSONObject().put(KEY_NODE, describeAutomationView(semanticID, view))
}

internal fun DikcizHomeActivity.tapAutomationControl(view: View): Boolean {
    return when (view) {
        is EditText -> focusAutomationEditor(view)

        is RadioButton -> {
            if (!view.isEnabled) {
                false
            } else {
                (view.parent as? RadioGroup)?.check(view.id) ?: run { view.isChecked = true }
                true
            }
        }

        is CompoundButton -> {
            if (!view.isEnabled) {
                false
            } else {
                view.isChecked = !view.isChecked
                true
            }
        }

        else -> view.performClick()
    }
}

internal fun DikcizHomeActivity.focusAutomationEditor(view: EditText): Boolean {
    if (!view.isEnabled) return false
    if (view.performClick()) return true
    if (!view.requestFocus()) return false
    getSystemService(InputMethodManager::class.java)?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    return true
}

internal fun DikcizHomeActivity.tapAutomationWidget(semanticID: String): Boolean {
    val widget = currentWidgetForSemanticID(semanticID) ?: return false
    if (!widget.enabled) {
        throw automationFailure(MESSAGE_WIDGET_DISABLED)
    }
    return when (widget) {
        is HtmlHomeWidget -> false
        is AppHomeWidget -> {
            if (semanticID != appSemanticID(widget.id)) {
                false
            } else {
                launchExplicitComponent(ComponentName.unflattenFromString(widget.component)
                    ?: throw automationFailure(MESSAGE_INVALID_APP_COMPONENT))
            }
        }

        is AppGroupHomeWidget -> {
            if (semanticID != appGroupSemanticID(widget.id)) {
                false
            } else {
                showAppGroupContents(widget)
                true
            }
        }

        is ProviderHomeWidget,
        is SuggestionsHomeWidget,
        is QuarantinedHomeWidget,
        -> false
    }
}

internal fun DikcizHomeActivity.longPressAutomationView(command: DikcizAutomationCommand): JSONObject {
    val semanticID = command.request.getString(DikcizAutomationControlPlane.KEY_SEMANTIC_ID)
    requireHiddenTapAuthority(semanticID)
    // Dock long-press opens a dialog naming the app and package:
    // usage authority required, matching snapshot redaction. Tap
    // stays allowed; launching reveals the foreground app as the
    // accepted consequence of tap authority.
    if ((semanticID.startsWith("$SEMANTIC_DOCK:") ||
            semanticID.startsWith(SEMANTIC_SUGGESTION_PREFIX) ||
            semanticID.startsWith(
                SEMANTIC_DRAWER_SUGGESTION_PREFIX,
            )) && !actorMayReadUsage()
    ) {
        throw DikcizAutomationRequestException(
            DikcizActorPipeline.ERROR_DENIED,
            "Dock long-press requires usage authority",
        )
    }
    requireRealOwnerTouchSemantic(semanticID)
    requirePhoneOnlySemantic(semanticID)
    if (automationViewForSemanticID(semanticID) == null) {
        settingsHostHolder?.reveal(semanticID)
    }
    val view = requireAutomationView(semanticID)
    val pageInsertionTarget = pageInsertionTargetForSemanticID(semanticID)
    if (pageInsertionTarget != null) {
        createPageAtRailExtremity(pageInsertionTarget.axis, pageInsertionTarget.side)
        dikcizLogger.debug(
            EVENT_AUTOMATION_LONG_PRESSED,
            mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
        )
        return JSONObject().put(KEY_NODE, describeAutomationView(semanticID, view))
    }
    if (!view.performLongClick()) {
        throw automationFailure(MESSAGE_VIEW_NOT_ACTIONABLE)
    }
    dikcizLogger.debug(
        EVENT_AUTOMATION_LONG_PRESSED,
        mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
    )
    return JSONObject().put(KEY_NODE, describeAutomationView(semanticID, view))
}

internal fun DikcizHomeActivity.selectAutomationPage(command: DikcizAutomationCommand): JSONObject {
    val pageID = command.request.getString(DikcizAutomationControlPlane.KEY_PAGE_ID)
    if (!selectPage(pageID)) {
        throw automationFailure(MESSAGE_PAGE_NOT_FOUND)
    }
    return automationSnapshot()
}

internal fun DikcizHomeActivity.scrollAutomationPage(command: DikcizAutomationCommand): JSONObject {
    val deltaY = command.request.getInt(DikcizAutomationControlPlane.KEY_DELTA_Y)
    DikcizOperationsActivity.current()?.let { it.scrollBy(deltaY); return it.scrollState() }
    val setup = DikcizDeviceAccessActivity.current()
    if (setup == null) pageScrollView.scrollBy(SCROLL_X_ORIGIN, deltaY) else setup.scrollBy(deltaY)
    dikcizLogger.debug(EVENT_AUTOMATION_SCROLLED, mapOf(FIELD_DELTA_Y to deltaY))
    return automationScrollState()
}

internal fun DikcizHomeActivity.scrollToAutomationView(command: DikcizAutomationCommand): JSONObject {
    val semanticID = command.request.getString(DikcizAutomationControlPlane.KEY_SEMANTIC_ID)
    requireRealOwnerTouchSemantic(semanticID)
    if (automationViewForSemanticID(semanticID) == null) {
        settingsHostHolder?.reveal(semanticID)
    }
    val view = requireAutomationView(semanticID)
    DikcizOperationsActivity.current()?.let { it.scrollTo(view); return it.scrollState() }
    val setup = DikcizDeviceAccessActivity.current()
    val nestedScrollState = if (setup == null) scrollToNestedAutomationView(view) else null
    if (setup != null) {
        setup.scrollTo(view)
    } else if (nestedScrollState == null) {
        pageScrollTargetY(view)?.let { scrollY ->
            pageScrollView.scrollTo(SCROLL_X_ORIGIN, scrollY)
        }
    }
    dikcizLogger.debug(
        EVENT_AUTOMATION_SCROLLED_TO,
        mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
    )
    return nestedScrollState ?: automationScrollState()
}

internal fun DikcizHomeActivity.scrollToNestedAutomationView(view: View): JSONObject? {
    val scroll = generateSequence(view.parent as? View) { it.parent as? View }
        .filterIsInstance<ScrollView>().firstOrNull() ?: return null
    if (scroll === pageScrollView) return null
    view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true)
    val contentHeight = (scroll.getChildAt(0)?.height ?: 0) + scroll.paddingTop + scroll.paddingBottom
    return JSONObject().put(KEY_Y, scroll.scrollY)
        .put(KEY_RANGE, contentHeight.coerceAtLeast(scroll.height)).put(KEY_EXTENT, scroll.height)
}

internal fun DikcizHomeActivity.setAutomationText(command: DikcizAutomationCommand): JSONObject {
    val semanticID = command.request.getString(DikcizAutomationControlPlane.KEY_SEMANTIC_ID)
    requireHiddenTapAuthority(semanticID)
    requireRealOwnerTouchSemantic(semanticID)
    requirePhoneOnlySemantic(semanticID)
    val text = command.request.getString(DikcizAutomationControlPlane.KEY_TEXT)
    if (automationViewForSemanticID(semanticID) == null) {
        settingsHostHolder?.reveal(semanticID)
    }
    val input = automationViewForSemanticID(semanticID) as? EditText
    if (input != null) {
        if (semanticID == SEMANTIC_DRAWER_SEARCH) {
            // A-2: an agent-typed query must not teach
            // query memory when the owner later picks.
            DikcizAutomationUiSuppression.armTypedQuery()
        }
        input.setText(text)
        dikcizLogger.debug(
            EVENT_AUTOMATION_TEXT_SET,
            mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
        )
        return JSONObject()
            .put(KEY_SEMANTIC_ID, semanticID)
            .put(KEY_TEXT, boundedAutomationText(text))
    }
    val widget = currentWidgetForSemanticID(semanticID) as? HtmlHomeWidget
        ?: throw automationFailure(MESSAGE_HTML_WIDGET_REQUIRED)
    if (!updateSelectedPage { page ->
            page.replaceWidget(widget.id) { currentWidget ->
                val currentHtmlWidget = currentWidget as HtmlHomeWidget
                currentHtmlWidget.copy(
                    state = JSONObject(currentHtmlWidget.state.toString()).put(FIELD_TEXT, text),
                )
            }
        }
    ) {
        throw automationFailure(MESSAGE_CONFIGURATION_SAVE_FAILED)
    }
    dikcizLogger.debug(
        EVENT_AUTOMATION_TEXT_SET,
        mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
    )
    return JSONObject()
        .put(KEY_SEMANTIC_ID, semanticID)
        .put(KEY_TEXT, boundedAutomationText(text))
}

internal fun DikcizHomeActivity.loadAutomationConfiguration(): HomeConfiguration {
    return try {
        homeConfigStore.loadOrCreate()
    } catch (exception: HomeConfigException) {
        // Log even when a fallback is served: otherwise a corrupt
        // config silently pins automation to stale state forever.
        dikcizLogger.warn(
            EVENT_AUTOMATION_CONFIGURATION_READ_REJECTED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        val fallbackConfiguration = DikcizAutomationEventBus.lastAcceptedConfiguration(applicationContext)
            ?: homeConfiguration
        if (fallbackConfiguration != null) {
            fallbackConfiguration
        } else {
            throw automationFailure(exception.message.orEmpty(), cause = exception)
        }
    }
}

internal fun DikcizHomeActivity.replaceAutomationConfiguration(command: DikcizAutomationCommand): JSONObject {
    val document = command.request.getJSONObject(DikcizAutomationControlPlane.KEY_CONFIG)
    // toggleDnd authoring gate (B1): a whole-document replace
    // introducing/changing a toggleDnd mapping (base or
    // profile) needs DND authoring authority. Even an
    // authorized replace never pins: the mapping stays inert
    // until re-saved through gestures/profiles update.
    val incoming = try {
        homeConfigStore.validateConfigurationDocument(document)
    } catch (exception: HomeConfigException) {
        throw automationFailure(exception.message.orEmpty(), cause = exception)
    }
    val current = runCatching { homeConfigStore.loadOrCreate() }
        .getOrNull()
    requireToggleDndAuthoring(
        command, current?.gestures?.mappings, incoming.gestures.mappings,
    )
    val currentProfiles = current?.profiles?.profiles
        ?.associateBy { it.id }.orEmpty()
    for (profile in incoming.profiles.profiles) {
        requireToggleDndAuthoring(
            command,
            currentProfiles[profile.id]?.gestureMappings,
            profile.gestureMappings,
        )
    }
    // DW-1: a legacy document carrying categories widgets
    // migrates through the same pure engine as config load:
    // dropped, archived, grouped when the rule fires, and
    // counted in the answer instead of bricking automation.
    val replaceResult = try {
        homeConfigStore.replaceConfigurationDocumentWithMigration(
            document,
            DikcizUndoContext.fromActor(
                command.actor ?: DikcizActorContext.current(),
                command.type,
                expectedRevision = command.request.optString("expectedCurrentRevision")
                    .takeIf { it.isNotEmpty() },
                allowWithoutUndo = command.request.optBoolean("allowWithoutUndo", false),
                discardQuarantined = command.request.optBoolean(
                    "discardQuarantined",
                    false,
                ),
            ),
            discardQuarantined = command.request.optBoolean(
                "discardQuarantined",
                false,
            ),
        )
    } catch (exception: DikcizUndoException) {
        throw DikcizAutomationRequestException(exception.code, exception.message.orEmpty(), cause = exception)
    } catch (exception: HomeConfigException) {
        dikcizLogger.warn(
            EVENT_AUTOMATION_CONFIGURATION_REPLACE_REJECTED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        throw automationFailure(exception.message.orEmpty(), cause = exception)
    }
    val configuration = replaceResult.configuration
    val migratedCategoriesWidgets =
        replaceResult.migration.migratedCategoriesWidgets
    if (isSafeMode) {
        // Recovery path: the document was strictly validated and
        // atomically saved, but nothing from it is rendered, synced or
        // executed while safe mode is active. It takes effect on the
        // next normal restart (restart with safeMode false, or the
        // on-screen safe-mode exit). This is the one configuration
        // mutation safe mode allows besides reset.
        // Saved pending restart: the cached seed is the
        // pre-replace configuration and must not render when
        // normal mode recreates.
        DikcizHomeProcessCache.process.invalidateConfiguration()
        dikcizLogger.info(
            EVENT_AUTOMATION_CONFIGURATION_REPLACED,
            mapOf(FIELD_PAGE_COUNT to configuration.pages.size, FIELD_SAFE_MODE to true),
        )
        val savedDocument = homeConfigStore.configurationDocument(configuration)
        return JSONObject()
            .put("state", "saved_pending_restart")
            .put(DikcizAutomationControlPlane.KEY_SAFE_MODE, true)
            .put(KEY_CONFIG, savedDocument)
            .put("configRevision", DikcizCanonicalJson.structuralRevision(savedDocument))
            .put("configFullRevision", DikcizCanonicalJson.fullRevision(savedDocument))
            .put(
                DikcizCategoriesWidgetMigration.MIGRATED_COUNT_KEY,
                migratedCategoriesWidgets,
            )
            .put("inactiveUnitDetails", inactiveUnitDetails(configuration))
    }
    dikcizLogger.configure(configuration.logging)
    homeConfiguration?.let { previousConfiguration ->
        cleanupRemovedProviderWidgets(previousConfiguration, configuration)
    }
    homeConfiguration = configuration
    syncAutomationService(configuration)
    renderConfiguration()
    dikcizLogger.info(
        EVENT_AUTOMATION_CONFIGURATION_REPLACED,
        mapOf(FIELD_PAGE_COUNT to configuration.pages.size),
    )
    // Saving never pins: replaced content that differs from its pin
    // is reported inactive for explicit owner activation.
    val savedDocument = homeConfigStore.configurationDocument(configuration)
    return JSONObject()
        .put(KEY_CONFIG, savedDocument)
        .put("configRevision", DikcizCanonicalJson.structuralRevision(savedDocument))
        .put("configFullRevision", DikcizCanonicalJson.fullRevision(savedDocument))
        .put(DikcizAutomationControlPlane.KEY_SNAPSHOT, automationSnapshot())
        .put(
            DikcizCategoriesWidgetMigration.MIGRATED_COUNT_KEY,
            migratedCategoriesWidgets,
        )
        .put("inactiveUnitDetails", inactiveUnitDetails(configuration))
}

internal fun DikcizHomeActivity.resetAutomationConfiguration(command: DikcizAutomationCommand): JSONObject {
    val configuration = try {
        resetToBundledConfiguration(
            DikcizUndoContext.fromActor(
                command.actor ?: DikcizActorContext.current(),
                command.type,
                expectedRevision = command.request.optString("expectedCurrentRevision")
                    .takeIf { it.isNotEmpty() },
                allowWithoutUndo = command.request.optBoolean("allowWithoutUndo", false),
                discardQuarantined = command.request.optBoolean(
                    "discardQuarantined",
                    false,
                ),
            ),
        )
    } catch (exception: DikcizUndoException) {
        throw DikcizAutomationRequestException(exception.code, exception.message.orEmpty(), cause = exception)
    } catch (exception: HomeConfigException) {
        throw automationFailure(exception.message.orEmpty(), cause = exception)
    }
    val savedDocument = homeConfigStore.configurationDocument(configuration)
    return JSONObject()
        .put(KEY_CONFIG, savedDocument)
        .put("configRevision", DikcizCanonicalJson.structuralRevision(savedDocument))
        .put("configFullRevision", DikcizCanonicalJson.fullRevision(savedDocument))
        .put(DikcizAutomationControlPlane.KEY_SNAPSHOT, automationSnapshot())
}

// detekt: boundary - any shell backend failure is logged by class and converts to automationFailure
@Suppress("TooGenericExceptionCaught")
internal fun DikcizHomeActivity.runAutomationShell(command: DikcizAutomationCommand): JSONObject {
    val shellCommand = command.request.getString(DikcizAutomationControlPlane.KEY_COMMAND)
    val route = DikcizShellRoute.of(
        DikcizAutomationControlPlane.TYPE_SHELL,
        command.request,
    )
    val useRoot = route == DikcizShellRoute.Root
    val backend = route.persistedValue
    val startedAtMilliseconds = SystemClock.elapsedRealtime()
    dikcizLogger.debug(
        EVENT_AUTOMATION_SHELL_STARTED,
        mapOf(
            FIELD_COMMAND_LENGTH to shellCommand.length,
            FIELD_ROOT_REQUESTED to useRoot,
        ),
    )
    val execution = try {
        DikcizShellRoute.executeShell(
            applicationContext,
            privilegedShell,
            command,
        )
    } catch (exception: DikcizAutomationRequestException) {
        dikcizLogger.warn(
            EVENT_AUTOMATION_SHELL_REJECTED,
            mapOf(FIELD_REASON to exception.code),
        )
        throw exception
    } catch (exception: InterruptedException) {
        // waitFor/join in the shell backends clear the flag when
        // they throw; restore it before converting to an error.
        Thread.currentThread().interrupt()
        dikcizLogger.error(
            EVENT_AUTOMATION_SHELL_FAILED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        throw automationFailure(MESSAGE_SHELL_FAILED, cause = exception)
    } catch (exception: Exception) {
        dikcizLogger.error(
            EVENT_AUTOMATION_SHELL_FAILED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        throw automationFailure(MESSAGE_SHELL_FAILED, cause = exception)
    }
    val executionScope = execution.executionScope
    val result = execution.result
    val durationMilliseconds = SystemClock.elapsedRealtime() - startedAtMilliseconds
    dikcizLogger.info(
        EVENT_AUTOMATION_SHELL_COMPLETED,
        mapOf(
            FIELD_DURATION_MILLISECONDS to durationMilliseconds,
            FIELD_EXIT_CODE to result.exitCode,
            FIELD_OUTPUT_TRUNCATED to result.isOutputTruncated,
            FIELD_ROOT_REQUESTED to useRoot,
        ),
    )
    return JSONObject()
        .put(KEY_EXECUTION_SCOPE, executionScope)
        .put(
            DikcizAutomationControlPlane.KEY_BACKEND, backend,
        )
        .put(KEY_EXIT_CODE, result.exitCode)
        .put(KEY_OUTPUT, result.output)
        .put(KEY_OUTPUT_TRUNCATED, result.isOutputTruncated)
}

internal fun DikcizHomeActivity.dispatchAutomationIntent(command: DikcizAutomationCommand): JSONObject {
    val intentType = command.request.getString(DikcizAutomationControlPlane.KEY_INTENT_TYPE)
    val action = command.request.getString(DikcizAutomationControlPlane.KEY_ACTION)
    val intent = Intent(action)
    if (command.request.has(DikcizAutomationControlPlane.KEY_INTENT_DATA)) {
        intent.data = Uri.parse(command.request.getString(DikcizAutomationControlPlane.KEY_INTENT_DATA))
    }
    try {
        when (intentType) {
            DikcizAutomationControlPlane.INTENT_TYPE_ACTIVITY -> {
                startTrackedActivity(intent)
                // A-2: automation start outside
                // recordLaunchEvent still ends the session.
                DikcizGraphSessionHooks.notifyUnknownStart()
            }
            DikcizAutomationControlPlane.INTENT_TYPE_BROADCAST -> sendBroadcast(intent)
            else -> throw automationFailure(MESSAGE_UNSUPPORTED_INTENT_TYPE)
        }
    } catch (exception: ActivityNotFoundException) {
        dikcizLogger.warn(
            EVENT_AUTOMATION_INTENT_REJECTED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        throw automationFailure(MESSAGE_INTENT_UNAVAILABLE, cause = exception)
    } catch (exception: SecurityException) {
        dikcizLogger.warn(
            EVENT_AUTOMATION_INTENT_REJECTED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        throw automationFailure(MESSAGE_INTENT_REJECTED, cause = exception)
    }
    dikcizLogger.info(EVENT_AUTOMATION_INTENT_DISPATCHED, mapOf(FIELD_INTENT_TYPE to intentType))
    return JSONObject()
        .put(DikcizAutomationControlPlane.KEY_ACTION, action)
        .put(KEY_DISPATCHED, true)
        .put(DikcizAutomationControlPlane.KEY_INTENT_TYPE, intentType)
}

internal fun DikcizHomeActivity.launchAutomationApp(command: DikcizAutomationCommand): JSONObject {
    val semanticID = command.request.getString(DikcizAutomationControlPlane.KEY_SEMANTIC_ID)
    val widget = currentWidgetForSemanticID(semanticID) as? AppHomeWidget
        ?: throw automationFailure(MESSAGE_APP_WIDGET_REQUIRED)
    val component = ComponentName.unflattenFromString(widget.component)
        ?: throw automationFailure(MESSAGE_INVALID_APP_COMPONENT)
    if (!launchExplicitComponent(component)) {
        throw automationFailure(MESSAGE_APP_UNAVAILABLE)
    }
    dikcizLogger.info(
        EVENT_AUTOMATION_APP_LAUNCHED,
        mapOf(FIELD_SEMANTIC_ID to loggableSemanticID(semanticID)),
    )
    return JSONObject().put(KEY_LAUNCHED, false).put(KEY_OUTCOME, DikcizActivityLaunches.REQUESTED).put(KEY_SEMANTIC_ID, semanticID)
}

internal fun DikcizHomeActivity.openAutomationSetupCommand(): JSONObject {
    openSettingsHost(
        SettingsScreenId.POWER_AUTOMATION, "settings:automation",
    )
    dikcizLogger.info(EVENT_AUTOMATION_SETUP_OPENED)
    return JSONObject().put(KEY_OPENED, true)
}

/** A screenshot for automation is drawn without notification dots (P-12). */
internal fun DikcizHomeActivity.captureAutomationScreenshot(): JSONObject =
    DikcizDots.withheld { drawAutomationScreenshot() }

private fun DikcizHomeActivity.drawAutomationScreenshot(): JSONObject {
    val operations = DikcizOperationsActivity.current()
    val setup = DikcizDeviceAccessActivity.current()
    val root = operations?.window?.decorView ?: setup?.window?.decorView ?: window.decorView
    val dialog = operations?.foregroundDialog() ?: if (operations == null && setup == null) activeDialog else null
    if (root.width <= SCROLL_X_ORIGIN || root.height <= SCROLL_Y_ORIGIN) {
        throw automationFailure(MESSAGE_SCREEN_UNAVAILABLE)
    }
    val source = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(source)
    root.draw(canvas)
    // Dock pixels are ordered-recents identity: mask the row for
    // a screenshot holder without usage authority, before any
    // dialog overlay draws (an owner-opened dialog stays visible
    // screen content). Only the home window contains the dock.
    if (root === window.decorView) {
        val rootLocation = IntArray(2)
        root.getLocationOnScreen(rootLocation)
        val maskViews = listOfNotNull(
            dockView.takeIf {
                !actorMayReadUsage() && it.entries.isNotEmpty() &&
                    it.visibility == View.VISIBLE
            },
            // Card pixels are every actor's content together:
            // mask for every non-owner, card grant or not.
            agentCardsContainer.takeIf {
                agentCardsContainerInitialized() &&
                    !actorMayReadAgentCardsOnScreen() &&
                    it.visibility == View.VISIBLE && it.width > 0
            },
        )
        val hiddenMaskViews = if (actorMaySeeHidden()) {
            emptyList()
        } else {
            automationViews.entries
                .filter { (id, view) ->
                    view.visibility == View.VISIBLE && view.width > 0 &&
                        referencesHiddenApp(id, view)
                }
                .map { it.value }
                .distinct()
        }
        for (maskView in maskViews + hiddenMaskViews) {
            val location = IntArray(2)
            maskView.getLocationOnScreen(location)
            val rect = dikcizDockMaskRect(
                location[0] - rootLocation[0],
                location[1] - rootLocation[1],
                location[0] - rootLocation[0] + maskView.width,
                location[1] - rootLocation[1] + maskView.height,
                source.width,
                source.height,
            )
            if (rect != null) {
                canvas.drawRect(
                    rect[0].toFloat(), rect[1].toFloat(),
                    rect[2].toFloat(), rect[3].toFloat(),
                    android.graphics.Paint().apply {
                        color = android.graphics.Color.BLACK
                    },
                )
            }
        }
    }
    dialog?.takeIf { it.isShowing }?.window?.let { dialogWindow ->
        val overlay = dialogWindow.decorView
        val rootLocation = IntArray(2)
        val overlayLocation = IntArray(2)
        root.getLocationOnScreen(rootLocation)
        overlay.getLocationOnScreen(overlayLocation)
        val alpha = (dialogWindow.attributes.dimAmount * 255).toInt().coerceIn(0, 255)
        canvas.drawColor(android.graphics.Color.argb(alpha, 0, 0, 0))
        canvas.save()
        canvas.translate((overlayLocation[0] - rootLocation[0]).toFloat(), (overlayLocation[1] - rootLocation[1]).toFloat())
        overlay.draw(canvas)
        canvas.restore()
        // The dialog overlay draws AFTER home masking, so a
        // dialog naming a hidden app (app actions, hidden-apps
        // list, group contents, editor) would re-leak it in
        // pixels. Mask the whole dialog when the published
        // active-dialog flag says it references a hidden app
        // (tagged package, refreshed live) or its rendered
        // text references a hidden package/label/custom title,
        // and mask any registered hidden views inside it.
        if (!actorMaySeeHidden() && hiddenPackages().isNotEmpty()) {
            val needles = hiddenPackages().toList() +
                launchableApps()
                    .filter { it.component.packageName in hiddenPackages() }
                    .map { it.label } + hiddenPlacedWidgetTitles()
            val texts = mutableListOf<String>()
            fun collect(view: View) {
                view.contentDescription?.toString()?.let(texts::add)
                (view as? TextView)?.text?.toString()?.let(texts::add)
                if (view is ViewGroup) {
                    for (index in 0 until view.childCount) {
                        collect(view.getChildAt(index))
                    }
                }
            }
            collect(overlay)
            val paint = android.graphics.Paint().apply {
                color = android.graphics.Color.BLACK
            }
            val wholeDialogHidden =
                (dialog === activeDialog &&
                    refreshActiveDialogReferencesHidden()) ||
                    dikcizTextReferencesHidden(texts, needles)
            if (wholeDialogHidden) {
                val rect = dikcizDockMaskRect(
                    overlayLocation[0] - rootLocation[0],
                    overlayLocation[1] - rootLocation[1],
                    overlayLocation[0] - rootLocation[0] + overlay.width,
                    overlayLocation[1] - rootLocation[1] + overlay.height,
                    source.width,
                    source.height,
                )
                if (rect != null) {
                    canvas.drawRect(
                        rect[0].toFloat(), rect[1].toFloat(),
                        rect[2].toFloat(), rect[3].toFloat(), paint,
                    )
                }
            } else {
                automationViews.entries
                    .filter { (id, view) ->
                        view.visibility == View.VISIBLE && view.width > 0 &&
                            referencesHiddenApp(id, view)
                    }
                    .map { it.value }
                    .distinct()
                    .forEach { maskView ->
                        val location = IntArray(2)
                        maskView.getLocationOnScreen(location)
                        val rect = dikcizDockMaskRect(
                            location[0] - rootLocation[0],
                            location[1] - rootLocation[1],
                            location[0] - rootLocation[0] + maskView.width,
                            location[1] - rootLocation[1] + maskView.height,
                            source.width,
                            source.height,
                        )
                        if (rect != null) {
                            canvas.drawRect(
                                rect[0].toFloat(), rect[1].toFloat(),
                                rect[2].toFloat(), rect[3].toFloat(), paint,
                            )
                        }
                    }
            }
        }
    }
    return encodeAutomationScreenshot(source)
}

internal fun DikcizHomeActivity.encodeAutomationScreenshot(source: Bitmap): JSONObject {
    val screenshot = scaleAutomationScreenshot(source)
    if (screenshot !== source) {
        source.recycle()
    }
    val screenshotWidth = screenshot.width
    val screenshotHeight = screenshot.height
    val output = ByteArrayOutputStream()
    val didCompress = screenshot.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, output)
    screenshot.recycle()
    if (!didCompress) {
        throw automationFailure(MESSAGE_SCREENSHOT_ENCODING_FAILED)
    }
    val bytes = output.toByteArray()
    if (bytes.size > MAXIMUM_AUTOMATION_SCREENSHOT_BYTES) {
        throw automationFailure(MESSAGE_SCREENSHOT_TOO_LARGE)
    }
    return JSONObject()
        .put(KEY_PNG_BASE64, Base64.encodeToString(bytes, Base64.NO_WRAP))
        .put(KEY_WIDTH, screenshotWidth)
        .put(KEY_HEIGHT, screenshotHeight)
}

internal fun DikcizHomeActivity.scaleAutomationScreenshot(source: Bitmap): Bitmap {
    val longestEdge = maxOf(source.width, source.height)
    if (longestEdge <= MAXIMUM_AUTOMATION_SCREENSHOT_EDGE) {
        return source
    }
    val scale = MAXIMUM_AUTOMATION_SCREENSHOT_EDGE.toFloat() / longestEdge
    return Bitmap.createScaledBitmap(
        source,
        (source.width * scale).toInt(),
        (source.height * scale).toInt(),
        SCALE_SCREENSHOT_FILTER,
    )
}

internal fun DikcizHomeActivity.requireAutomationView(semanticID: String): View {
    return automationViewForSemanticID(semanticID) ?: throw automationFailure(MESSAGE_SEMANTIC_ID_NOT_FOUND)
}

internal fun DikcizHomeActivity.registerAutomationView(semanticID: String, view: View) {
    pageAutomationViewCapture?.let { capture ->
        capture[semanticID] = view
        return
    }
    automationViews[semanticID] = view
}

internal fun DikcizHomeActivity.clearCommandSheetAutomationViews() {
    automationViews.keys
        .filter { semanticID -> semanticID.startsWith(SEMANTIC_COMMAND_PREFIX) }
        .forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.clearCommandSheetEntryAutomationViews() {
    automationViews.keys
        .filter { semanticID -> semanticID.startsWith(SEMANTIC_COMMAND_ENTRY_PREFIX) }
        .forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.clearPageMenuAutomationViews() {
    automationViews.keys
        .filter { semanticID -> semanticID.startsWith(SEMANTIC_PAGE_MENU_PREFIX) }
        .forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.clearPageRenameAutomationViews() {
    automationViews.keys
        .filter { semanticID -> semanticID.startsWith(SEMANTIC_PAGE_RENAME_PREFIX) }
        .forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.clearWidgetLocksAutomationViews() {
    automationViews.keys
        .filter { semanticID -> semanticID.startsWith(SEMANTIC_WIDGET_LOCKS_PREFIX) }
        .forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.clearWidgetEditorAutomationViews() {
    widgetEditorAutomationSemanticIDs.forEach(automationViews::remove)
    widgetEditorAutomationSemanticIDs.clear()
}

internal fun DikcizHomeActivity.clearPrimaryWidgetPickerAutomationViews() {
    clearHtmlWidgetPackageEntryAutomationViews()
    automationViews.keys
        .filter { semanticID ->
            (
                semanticID.startsWith(SEMANTIC_PICKER_WIDGET_PREFIX) &&
                    !semanticID.contains(SEMANTIC_PICKER_HTML_PACKAGE_SEGMENT)
            ) ||
                semanticID.startsWith(SEMANTIC_PICKER_RETARGET_PREFIX)
        }
        .forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.clearHtmlWidgetPackageEntryAutomationViews() {
    clearWidgetPickerAutomationViews(SEMANTIC_PICKER_HTML_PACKAGE_ENTRY_SEGMENT)
}

internal fun DikcizHomeActivity.clearHtmlWidgetPackagePreviewAutomationViews() {
    clearWidgetPickerAutomationViews(SEMANTIC_PICKER_HTML_PACKAGE_LOAD_SEGMENT)
}

internal fun DikcizHomeActivity.clearWidgetPickerAutomationViews(semanticIDSegment: String) {
    automationViews.keys
        .filter { semanticID -> semanticID.contains(semanticIDSegment) }
        .forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.registerWidgetEditorAutomationView(semanticID: String, view: View) {
    widgetEditorAutomationSemanticIDs.add(semanticID)
    registerAutomationView(semanticID, view)
}

internal fun DikcizHomeActivity.registerWidgetPickerAutomationView(semanticID: String, view: View) {
    registerAutomationView(semanticID, view)
}

internal fun DikcizHomeActivity.clearRemoteAuthAutomationViews() {
    automationViews.keys
        .filter { semanticID -> semanticID.startsWith(SEMANTIC_REMOTE_AUTH_PREFIX) }
        .forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.clearThemeAutomationViews() {
    automationViews.keys
        .filter { semanticID -> semanticID.startsWith(SEMANTIC_THEME_PREFIX) }
        .forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.publishAutomationUIRendered() {
    publishHiddenAppProtection()
    val selectedPage = homeConfiguration?.selectedPage() ?: return
    automationControlPlane.publish(
        EVENT_AUTOMATION_UI_RENDERED,
        mapOf(
            DikcizAutomationControlPlane.EVENT_FIELD_SCREEN to (
                DikcizDeviceAccessActivity.current()?.let { DikcizDeviceAccessActivity.SCREEN } ?: VALUE_HOME_SCREEN
            ),
            DikcizAutomationControlPlane.EVENT_FIELD_SELECTED_PAGE_ID to selectedPage.id,
        ),
    )
}

internal fun DikcizHomeActivity.providerAutomationPath(parentPath: String, childIndex: Int): String {
    return if (parentPath.isEmpty()) {
        childIndex.toString()
    } else {
        "$parentPath$SEMANTIC_PROVIDER_PATH_SEPARATOR$childIndex"
    }
}

internal fun DikcizHomeActivity.boundedAutomationText(value: String?): String? {
    return value?.take(MAXIMUM_AUTOMATION_NODE_TEXT_CHARACTERS)
}

internal fun DikcizHomeActivity.clearAppearanceAutomationViews() {
    automationViews.keys
        .filter { semanticID -> semanticID.startsWith(SEMANTIC_APPEARANCE_PREFIX) }
        .forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.registerAppDrawerAutomationViews() {
    if (appDrawerInitialized()) drawerHost.registerAutomationViews()
}

internal fun DikcizHomeActivity.registerChromeAutomationViews() {
    registeredChromeSemanticIDs.forEach(automationViews::remove)
    registeredChromeSemanticIDs.clear()
    val configuration = homeConfiguration ?: return
    visibleChromeShortcuts(configuration).forEachIndexed { index, shortcut ->
        val button = launcherControl.buttons.getOrNull(index) ?: return@forEachIndexed
        val semanticID = when (shortcut.kind) {
            DikcizChromeShortcutKind.Action -> when (shortcut.action) {
                DikcizChromeAction.AppDrawer -> SEMANTIC_ANDROID_APPS
                DikcizChromeAction.PageSearch -> SEMANTIC_PAGE_SEARCH
                DikcizChromeAction.Assistant -> SEMANTIC_ASSISTANT
                DikcizChromeAction.LauncherControl -> SEMANTIC_LAUNCHER_CONTROL
                null -> return@forEachIndexed
            }
            DikcizChromeShortcutKind.App -> {
                val component = shortcut.component
                    ?.let(ComponentName::unflattenFromString)
                    ?: return@forEachIndexed
                "$SEMANTIC_CHROME_APP_PREFIX$index:${component.flattenToShortString()}"
            }
            DikcizChromeShortcutKind.Toggle ->
                "launcher:chrome:toggle:${shortcut.toggle?.persistedValue}"
            DikcizChromeShortcutKind.Page -> "launcher:chrome:page:$index"
        }
        // A repeated built-in action keeps the first button's semantic
        // ID; later duplicates stay reachable by touch and accessibility.
        if (semanticID !in registeredChromeSemanticIDs) {
            registerAutomationView(semanticID, button)
            registeredChromeSemanticIDs += semanticID
        }
    }
}

/**
 * Publishes the dock row's screen bounds for screenshot masking
 * and dock long-press gesture gating in the accessibility layer. Hidden or
 * empty rows publish null; the layout listener republishes after
 * every layout pass, so bounds track rotation and entry changes.
 */

internal fun DikcizHomeActivity.registerDockAutomationViews() {
    registeredDockSemanticIDs.forEach(automationViews::remove)
    registeredDockSemanticIDs.clear()
    publishDockBounds()
    if (dockView.entries.isEmpty()) {
        return
    }
    registerAutomationView(SEMANTIC_DOCK, dockView)
    registeredDockSemanticIDs += SEMANTIC_DOCK
    dockView.entries.forEachIndexed { index, entry ->
        val button = dockView.buttons.getOrNull(index) ?: return@forEachIndexed
        registerAutomationView(entry.semanticID, button)
        registeredDockSemanticIDs += entry.semanticID
    }
}

/**
 * Suggestion strip bounds for screenshot masking + gesture
 * gating, mirroring [publishDockBounds]. Both strips (home
 * and drawer zero-query) publish; hidden/empty publish
 * nothing. The drawer strip's layout listener is the drawer
 * open/close + query path, which calls this directly.
 */

internal fun DikcizHomeActivity.registerSuggestionAutomationViews() {
    registeredSuggestionSemanticIDs.forEach(automationViews::remove)
    registeredSuggestionSemanticIDs.clear()
    publishSuggestionBounds()
    suggestionsWidgetViews.forEach { (widgetID, view) ->
        if (!view.isShown || view.entries.isEmpty()) {
            return@forEach
        }
        val containerID = "$SEMANTIC_SUGGESTIONS:$widgetID"
        registerAutomationView(containerID, view)
        registeredSuggestionSemanticIDs += containerID
        view.entries.forEachIndexed { index, entry ->
            // Dynamic Frequent spacer cells (SURF-F) are
            // not automation targets.
            if (entry.placeholder) return@forEachIndexed
            val button = view.buttons.getOrNull(index)
                ?: return@forEachIndexed
            registerAutomationView(entry.semanticID, button)
            registeredSuggestionSemanticIDs += entry.semanticID
        }
    }
}

/**
 * Drop suggestions views whose canvas/widget is gone: a view
 * no longer under [pageCanvasHost] (canvas cleared, trimmed,
 * reconciled away, widget deleted) or whose widget id left
 * the configuration. Cached neighbor canvases keep theirs.
 */

internal fun DikcizHomeActivity.clearPageSearchAutomationViews() {
    automationViews.keys.removeAll { key -> key.startsWith(SEMANTIC_PAGE_SEARCH_PREFIX) }
}

internal fun DikcizHomeActivity.clearLauncherControlAutomationViews() {
    automationViews.keys.removeAll { key -> key.startsWith(SEMANTIC_LAUNCHER_CONTROL_PREFIX) }
}

internal fun DikcizHomeActivity.clearAppActionAutomationViews() {
    automationViews.keys.removeAll { key -> key.startsWith(SEMANTIC_APP_ACTION_PREFIX) }
}

internal fun DikcizHomeActivity.clearControlPortsAutomationViews() {
    automationViews.keys
        .filter { semanticID -> semanticID.startsWith(SEMANTIC_CONTROL_PORTS_PREFIX) }
        .forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.openAutomationSystemSettings(action: String) {
    try {
        startTrackedActivity(Intent(action))
    } catch (exception: ActivityNotFoundException) {
        DikcizMessages.show(this, DikcizUserErrors.message(resources, exception, resources.getString(R.string.dikciz_open_system_settings_failed)), long = true)
    }
}

internal fun DikcizHomeActivity.openAutomationAppSettings() {
    startTrackedActivity(
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName"),
        ),
    )
}

// detekt: boundary - config-reload path: a sync failure is logged and must never fail Home or the reload
@Suppress("TooGenericExceptionCaught")
internal fun DikcizHomeActivity.syncAutomationService(configuration: HomeConfiguration) {
    // Accessibility demand follows the configuration (HTML
    // subscriptions) and safe mode, and must re-resolve
    // even when safe mode stops the automation service below:
    // entering safe mode disarms local-content demand instead
    // of leaving the previous tier armed. Async: demand
    // gathering does disk work and this runs on the main thread.
    DikcizAccessibilityDemandCoordinator.setSafeMode(isSafeMode)
    updateHtmlSubscribedEventTypes(configuration)
    DikcizAccessibilityDemandCoordinator.syncAsync(applicationContext)
    // Configuration reload path: automation sync failures disable
    // automation, never the reload or Home.
    try {
        if (isSafeMode || !DikcizPowerMode.isOn(this)) {
                    requestAutomationServiceStop()
            return
        }
        if (!configuration.requiresBackgroundAutomationService()) {
            requestAutomationServiceStop()
            return
        }
        requestAutomationServiceStart()
    } catch (exception: RuntimeException) {
        dikcizLogger.warn(
            EVENT_AUTOMATION_SERVICE_START_REJECTED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
    }
}

// detekt: best-effort cleanup - any startService rejection is logged and falls back to direct stopService
@Suppress("TooGenericExceptionCaught")
internal fun DikcizHomeActivity.requestAutomationServiceStop() {
    val stopIntent = Intent(this, DikcizAutomationService::class.java)
        .setAction(DIKCIZ_AUTOMATION_SERVICE_ACTION_STOP)
    try {
        startService(stopIntent)
    } catch (exception: RuntimeException) {
        // A hidden launcher cannot queue a stop through startService, so a direct
        // stop is the only option left.
        dikcizLogger.debug(
            EVENT_AUTOMATION_SERVICE_STOP_FALLBACK,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        runCatching { stopService(Intent(this, DikcizAutomationService::class.java)) }
    }
}

// A visible launcher may start the service with startService, which has no
// deadline; the service then promotes itself with startForeground. Only a hidden
// launcher needs startForegroundService, whose deadline a busy startup main thread
// can miss, killing the launcher with ForegroundServiceDidNotStartInTimeException.
// detekt: boundary - any service-start rejection (incl. ForegroundServiceStartNotAllowed) is logged and returns false
@Suppress("TooGenericExceptionCaught")
internal fun DikcizHomeActivity.requestAutomationServiceStart(): Boolean {
    if (!DikcizPowerMode.isOn(this)) return false
    val serviceIntent = Intent(this, DikcizAutomationService::class.java)
    try {
        if (isActivityStarted || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            startService(serviceIntent)
            return true
        }
        startForegroundService(serviceIntent)
        return true
    } catch (exception: RuntimeException) {
        // Includes ForegroundServiceStartNotAllowedException.
        dikcizLogger.warn(
            EVENT_AUTOMATION_SERVICE_START_REJECTED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        return false
    }
}

internal fun DikcizHomeActivity.syncAutomationServiceThroughAutomation(): JSONObject {
    if (homeConfiguration == null) {
        throw automationFailure(MESSAGE_CONFIGURATION_UNAVAILABLE)
    }
    val startRequested = requestAutomationServiceStart()
    dikcizLogger.info(EVENT_AUTOMATION_SERVICE_SYNC_REQUESTED)
    return JSONObject().put(KEY_AUTOMATION_SERVICE_SYNCED, startRequested)
}

/** A passphrase stays out of automation snapshots also while its owner has chosen to show it. */
internal fun isSecretField(field: EditText): Boolean {
    val variation = field.inputType and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION)
    return field.transformationMethod is android.text.method.PasswordTransformationMethod ||
        variation == (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
}
