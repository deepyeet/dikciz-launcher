package org.fossify.home.dikciz

// Settings dialogs extracted from DikcizHomeActivity (T3-2, PLAN-REMAINDER v4).
// Mechanical move: bodies verbatim, receiver is the Activity; no behavior change.

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.File
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.sqrt
import org.fossify.home.BuildConfig
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.AUTOMATION_NOTIFICATION_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.AUTOMATION_CALENDAR_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.AUTOMATION_CONTACTS_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.BRIDGE_TERMUX_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.BRIDGE_TASKER_PERMISSION_REQUEST_CODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.APPEARANCE_SCOPE_WIDGET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_DEVICE_ACCESS_REQUEST_UNAVAILABLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APP_GROUP_CREATED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APP_GROUP_EDITED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APP_SHORTCUT_RETARGETED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APP_WIDGET_EDITED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APPEARANCE_EDITOR_OPENED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APPEARANCE_RESET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APPEARANCE_SAVE_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APPEARANCE_SAVED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_COMMAND_SHEET_FILTERED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_COMMAND_SHEET_OPENED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_HTML_WIDGET_EDITED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_HTML_WIDGET_PREVIEW_OPENED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_PAGE_MENU_OPENED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_PAGE_RENAMED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_PROVIDER_WIDGET_EDITED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_SETTINGS_OPENED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_SETTINGS_PAGES_SAVED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_THEME_APPLIED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_THEME_APPLY_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_THEME_CATALOGUE_LOADED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_THEME_CATALOGUE_LOAD_FAILED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_THEME_CATALOGUE_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_PAGE_GRID_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_EDIT_ACTIONS_SHOWN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_PICKER_OPENED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_WIDGET_PICKER_PAGE_FULL
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_COMPONENT_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_COMPONENT_PACKAGE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_DEVICE_ACCESS_REQUIREMENT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_DISPLAY_STYLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ENTRY_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ERROR_CLASS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_INSERTION_TARGET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_PAGE_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_PAGE_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_POPUP_PLACEMENT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_SETTING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_REASON
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_RESULT_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_SELECTED_PAGE_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_REJECTED_THEME_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_THEME_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_THEME_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_THEME_STATE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_WIDGET_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_WIDGET_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_WIDGET_PACKAGE_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.ENABLED_WIDGET_ALPHA
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_REJECTED_THEMES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PADDING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_DRAWABLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.POPUP_PLACEMENT_ABOVE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.POPUP_PLACEMENT_BELOW
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_COMBINE_TARGET_SCALE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_FEEDBACK_DURATION_MILLISECONDS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.PAGE_TRANSITION_DURATION_MILLISECONDS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.HTML_WIDGET_PREVIEW_MIME
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.HTML_WIDGET_PREVIEW_CHARSET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EMPTY_QUERY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_APP_ACTION_ROOT_REQUIRED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_LAUNCHER_CONTROL_OPENED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_PAGE_SEARCH_OPENED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_APP_ACTION_ROOT_APP_INFO
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PAGE_SEARCH_QUERY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PAGE_SEARCH_EMPTY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.PAGE_INDICATOR_AUTO_HIDE_DELAY_MILLISECONDS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.APP_GROUP_MEMBER_GAP_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.APP_GROUP_PANEL_MARGIN_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.APP_GROUP_PANEL_MINIMUM_WIDTH_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.COMMAND_SHEET_APP_ICON_GAP_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.REASON_GRID_VALUE_OUT_OF_RANGE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SCROLL_X_ORIGIN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SCROLL_Y_ORIGIN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SETTINGS_TITLE_WEIGHT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_EDIT_MINIMUM_WIDTH_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.WIDGET_EDIT_CORNER_RADIUS_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.PANEL_ROUTE_HEIGHT_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SETTINGS_HEADING_TOP_PADDING_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SETTINGS_HEADING_BOTTOM_PADDING_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SETTINGS_NAV_ROW_VERTICAL_PADDING_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SETTINGS_NAV_SUBTITLE_SCALE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.PANEL_ROUTE_HORIZONTAL_PADDING_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.PANEL_ROUTE_ICON_GAP_DP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.PANEL_ROUTE_TEXT_SIZE_SP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.HTML_WIDGET_SOURCE_MINIMUM_LINES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.HTML_WIDGET_SOURCE_MAXIMUM_LINES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.HTML_WIDGET_STATE_MINIMUM_LINES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_DIALOG_CLOSE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PAGE_RENAME_SAVE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_PAGE_RENAME_TITLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_APPEARANCE_RESET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_APPEARANCE_SAVE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_CSS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_HTML
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_FILE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_AUTO_FIT_HEIGHT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_JAVASCRIPT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_OPEN
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_PACKAGE_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_RECONFIGURE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_RETARGET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_SAVE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_SAVE_TO_LIBRARY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_STATE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_TITLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_SHOW_WHY_LABELS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_RANKING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_SHOW_SEARCH
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_ID_PAGE_CANVAS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_RESET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_RESET_CONFIRM
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_SAFE_MODE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_SAVE_PAGE_GRID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_SAVE_PAGES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_STORAGE_ACCESS_GRANT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_HIDDEN_APPS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_APP_HIDE_TOGGLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_FULL_ACCESS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_REMOTE_AUTH
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_CLOSE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_GRANT_CALENDAR
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_GRANT_CONTACTS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_GRANT_NOTIFICATIONS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_OPEN_APP_SETTINGS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_LISTENER
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_POLICY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_CONTROL_PORTS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_AUTOMATION_TSNET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_POLICY
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_BRIDGES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_PRIVILEGED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_DATA_SURFACE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_LIFECYCLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_POLICY_EMERGENCY_TOGGLE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_POLICY_CONFIRM_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_CLOSE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_KEEPALIVE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_MCP
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_RESET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_SAVE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_LISTEN_ADDRESS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_CONTROL_PORTS_WEBSOCKET
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_CLEAR_PASSWORD
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_CLOSE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_ENABLED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_PASSWORD
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_PASSWORD_CONFIRMATION
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_REMOTE_AUTH_SET_PASSWORD
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.REMOTE_AUTH_PASSWORD_CLEAR_CHARACTER
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_LEVEL_PREFIX
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_RETENTION_DAYS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_SAVE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_LOGGING_CANCEL
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_SETTINGS_THEMES
import org.fossify.home.dikciz.DikcizHomeActivity.AppGroupTile
import org.fossify.home.dikciz.DikcizHomeActivity.AppearanceEditorTarget
import org.fossify.home.dikciz.DikcizHomeActivity.CommandSheetEntry
import org.fossify.home.dikciz.DikcizHomeActivity.ManagePageCommand
import org.fossify.home.dikciz.DikcizHomeActivity.SettingsCommand
import org.fossify.home.dikciz.DikcizHomeActivity.SelectPageCommand
import org.fossify.home.dikciz.DikcizHomeActivity.LaunchableAppCommand
import android.app.Activity
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.HTML_WIDGET_PREVIEW_DOCUMENT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_APP_GROUP_MEMBER_SEPARATOR
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_MAX_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_EDITOR_TOP_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_WIDGET_ACTION_SEPARATOR
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.SEMANTIC_HIDDEN_APP_UNHIDE_PREFIX
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils

internal fun DikcizHomeActivity.policyDialogButton(
    label: String,
    semanticID: String,
    action: () -> Unit,
): Button {
    var armedDownTime = -1L
    return Button(this).apply {
        text = label
        contentDescription = label
        setOnTouchListener { view, event ->
            val pointer = event.actionIndex
            val qualifies = DikcizAgentCards.isRealOwnerTouch(
                action = event.actionMasked,
                toolType = event.getToolType(pointer),
                deviceId = event.deviceId,
                source = event.source,
                downTime = event.downTime,
                eventTime = event.eventTime,
                x = event.getX(pointer),
                y = event.getY(pointer),
                width = view.width,
                height = view.height,
            )
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN ->
                    // B6 arming delay: a press that began
                    // before the dialog had been visible for
                    // the delay never arms the button.
                    armedDownTime = if (
                        qualifies &&
                        DikcizBridges.securityDialogArmed(
                            securityDialogShownAtUptime,
                            event.downTime,
                        )
                    ) {
                        event.downTime
                    } else {
                        -1L
                    }
                MotionEvent.ACTION_UP -> {
                    if (!qualifies || armedDownTime != event.downTime) {
                        armedDownTime = -1L
                    }
                }
                MotionEvent.ACTION_CANCEL -> armedDownTime = -1L
            }
            false
        }
        setOnClickListener {
            val armed = armedDownTime
            armedDownTime = -1L
            if (armed < 0L ||
                SystemClock.uptimeMillis() - armed > 10_000L
            ) {
                // Refused clicks explain themselves: this
                // surface only accepts a real finger touch on
                // the phone, so automation, keyboard and
                // accessibility activation cannot confirm a
                // security change. Arming is unchanged.
                Toast.makeText(
                    this@policyDialogButton,
                    R.string.dikciz_real_touch_required,
                    Toast.LENGTH_LONG,
                ).show()
                announceForAccessibility(
                    getString(R.string.dikciz_real_touch_required),
                )
                return@setOnClickListener
            }
            action()
        }
        registerAutomationView(semanticID, this)
    }
}

internal fun DikcizHomeActivity.showPolicySettings(focusConfirmationId: String? = null, settingsBack: SettingsBack = SettingsBack.Clear) {
    DikcizPolicy.attach(applicationContext)
    // Re-render: stale confirmation buttons from the previous
    // dialog must not stay reachable through automationViews.
    deregisterPolicySemanticViews()
    val state = DikcizPolicy.policyGet()
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(TextView(this@showPolicySettings).apply {
            text = DikcizStatusSummary.policy(state)
            contentDescription = text
        })
        val pending = state.optJSONArray("pendingConfirmations")
        if (pending != null) {
            for (index in 0 until pending.length()) {
                val record = pending.optJSONObject(index) ?: continue
                if (record.optString("status") != "pending") continue
                val id = record.optString("id")
                addView(TextView(this@showPolicySettings).apply {
                    text = "Confirmation required: " +
                        record.optString("summary") +
                        if (id == focusConfirmationId) " (opened from notification)" else ""
                    contentDescription = text
                })
                addView(
                    policyDialogButton(
                        "Approve once",
                        SEMANTIC_POLICY_CONFIRM_PREFIX + id + ":approve",
                    ) {
                        runCatching {
                            DikcizPolicy.execute(
                                applicationContext,
                                DikcizPolicy.TYPE_CONFIRM,
                                JSONObject()
                                    .put("confirmationId", id)
                                    .put("decision", "approve"),
                                DikcizActor.ownerUi("policy"),
                            )
                        }.onFailure { exception ->
                            Toast.makeText(
                                this@showPolicySettings,
                                DikcizUserErrors.message(exception, "Policy confirmation failed"),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        showPolicySettings(settingsBack = SettingsBack.Keep)
                    },
                )
                addView(
                    policyDialogButton(
                        "Deny",
                        SEMANTIC_POLICY_CONFIRM_PREFIX + id + ":deny",
                    ) {
                        runCatching {
                            DikcizPolicy.execute(
                                applicationContext,
                                DikcizPolicy.TYPE_CONFIRM,
                                JSONObject()
                                    .put("confirmationId", id)
                                    .put("decision", "deny"),
                                DikcizActor.ownerUi("policy"),
                            )
                        }.onFailure { exception ->
                            Toast.makeText(
                                this@showPolicySettings,
                                DikcizUserErrors.message(exception, "Policy confirmation failed"),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        showPolicySettings(settingsBack = SettingsBack.Keep)
                    },
                )
            }
        }
        addView(
            policyDialogButton(
                if (state.optBoolean("emergencyDisabled")) {
                    "Re-enable policy enforcement"
                } else {
                    "Emergency disable policy"
                },
                SEMANTIC_POLICY_EMERGENCY_TOGGLE,
            ) {
                val document = JSONObject(
                    state.optJSONObject("document")?.toString() ?: "{}",
                )
                document.put(
                    "emergencyDisabled",
                    !state.optBoolean("emergencyDisabled"),
                )
                runCatching {
                    DikcizPolicy.execute(
                        applicationContext,
                        DikcizPolicy.TYPE_UPDATE,
                        JSONObject()
                            .put("document", document)
                            .put(
                                "expectedRevision",
                                state.optString("revision"),
                            ),
                        DikcizActor.ownerUi("policy"),
                    )
                }.onFailure { exception ->
                    Toast.makeText(
                        this@showPolicySettings,
                        DikcizUserErrors.message(exception, "Policy update failed"),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                showPolicySettings(settingsBack = SettingsBack.Keep)
            },
        )
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle("Policy")
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
}

/**
 * Bridges settings (T6, UX rework 0.56.0): phone-only
 * enablement with, per bridge, what changed, where the
 * surface appears, a prerequisite checklist and a Test
 * button; dormant-holder reaffirmation and corrupt-state
 * reset. Buttons reuse the policy dialog's real-touch
 * arming and `policy:` semantic IDs so existing
 * semantic/accessibility gating and redaction apply
 * unchanged. Roots/destinations authoring remains via the
 * owner bridgesUpdate tool. Tasker is a general bridge
 * (0.98.0): the gate is the control, and its Test button
 * asks the owner for a task name rather than inventing one.
 */

internal fun DikcizHomeActivity.runBridgeTest(row: DikcizBridgeUx.Row) {
    val blocked = row.test.blockedReason
    if (blocked != null) {
        showBridgesSettings(
            settingsBack = SettingsBack.Keep,
            testResult = "${row.title} test cannot run yet: " +
                blocked,
        )
        return
    }
    fun execute(type: String, request: JSONObject): JSONObject =
        DikcizBridgeCommands.execute(
            applicationContext, type, request,
            DikcizActor.ownerUi("bridges"),
        )
    when (row.test.action) {
        DikcizBridgeUx.TestAction.MuseOpen -> {
            val result = runCatching {
                execute(
                    DikcizBridges.TYPE_MUSE_OPEN,
                    JSONObject().put("action", "launch"),
                )
            }
            Toast.makeText(
                this,
                DikcizBridgeUx.testResultText(
                    row.test.action,
                    result.getOrNull(),
                    result.exceptionOrNull()?.let {
                        DikcizUserErrors.message(
                            it, "Muse could not be opened",
                        )
                    },
                ),
                Toast.LENGTH_LONG,
            ).show()
        }
        DikcizBridgeUx.TestAction.TermuxEcho -> {
            showBridgesSettings(
                settingsBack = SettingsBack.Keep,
                testResult = "Termux test running: echo…",
            )
            Thread {
                val result = runCatching {
                    execute(
                        DikcizBridges.TYPE_TERMUX_RUN,
                        JSONObject()
                            .put(
                                "path",
                                DikcizBridgeUx.TERMUX_ECHO_PATH,
                            )
                            .put(
                                "args",
                                JSONArray().put(
                                    DikcizBridgeUx
                                        .TERMUX_ECHO_TEXT,
                                ),
                            )
                            .put("background", true)
                            .put("waitForResult", true)
                            .put("timeoutMilliseconds", 15_000),
                    )
                }
                val text = DikcizBridgeUx.testResultText(
                    row.test.action,
                    result.getOrNull(),
                    result.exceptionOrNull()?.let {
                        DikcizUserErrors.message(
                            it, "Termux test failed",
                        )
                    },
                )
                mainHandler.post {
                    if (!isFinishing && !isDestroyed) {
                        showBridgesSettings(
                            settingsBack = SettingsBack.Keep,
                            testResult = text,
                        )
                    }
                }
            }.apply {
                name = "frecency-bridge-test"
                isDaemon = true
            }.start()
        }
        DikcizBridgeUx.TestAction.TaskerRun -> {
            // Owner-named test task only; never invent one.
            val taskField = EditText(this).apply {
                hint = "Tasker task name"
                contentDescription = "Tasker task name"
                setSingleLine(true)
            }
            DikcizDialogs.builder(this)
                .setTitle("Run which task?")
                .setMessage(
                    "Enter a task name exactly as it " +
                        "appears in Tasker. The bridge " +
                        "runs any named task while its " +
                        "gate is on.",
                )
                .setView(taskField)
                .setPositiveButton("Run") { _, _ ->
                    val taskName =
                        taskField.text.toString().trim()
                    if (taskName.isEmpty()) {
                        showBridgesSettings(
                            settingsBack = SettingsBack.Keep,
                            testResult = "Tasker test " +
                                "cannot run yet: no test " +
                                "task name was entered.",
                        )
                    } else {
                        runTaskerTestTask(taskName)
                    }
                }
                .setNegativeButton(
                    R.string.dikciz_dialog_close, null,
                )
                .show()
        }
        DikcizBridgeUx.TestAction.ShareInbox -> {
            val result = runCatching {
                execute(
                    DikcizBridges.TYPE_SHARE_INBOX_LIST,
                    JSONObject(),
                )
            }
            showBridgesSettings(
                settingsBack = SettingsBack.Keep,
                testResult = DikcizBridgeUx.testResultText(
                    row.test.action,
                    result.getOrNull(),
                    result.exceptionOrNull()?.let {
                        DikcizUserErrors.message(
                            it, "Share inbox could not be read",
                        )
                    },
                ),
            )
        }
    }
}

internal fun DikcizHomeActivity.showTaskerProxyPairDialog() {
    val tokenField = EditText(this).apply {
        hint = "Token from TaskerMCP.Setup"
        contentDescription = "TaskerMCP proxy token"
        setSingleLine(true)
        inputType = android.text.InputType
            .TYPE_CLASS_TEXT or android.text.InputType
            .TYPE_TEXT_VARIATION_PASSWORD
    }
    DikcizDialogs.builder(this)
        .setTitle("Pair proxy token")
        .setMessage(
            "Run TaskerMCP.Setup in Tasker first, then " +
                "paste the token it shows. Pairing rotates " +
                "it immediately: the shown/clipboard token " +
                "dies and only the rotated token is stored, " +
                "in Frecency private storage.",
        )
        .setView(tokenField)
        .setPositiveButton("Pair") { _, _ ->
            val entered = tokenField.text.toString()
            taskerProxyAsync("Pairing proxy token...") {
                DikcizTaskerProxy.pair(entered)
            }
        }
        .setNegativeButton(
            R.string.dikciz_dialog_close, null,
        )
        .show()
}

internal fun DikcizHomeActivity.showTaskerWritePrefixDialog(
    input: DikcizBridgeUx.Input,
) {
    val prefixField = EditText(this).apply {
        hint = "MCP_"
        contentDescription = "Tasker write prefix"
        setSingleLine(true)
        setText(input.taskerWritePrefix)
    }
    DikcizDialogs.builder(this)
        .setTitle("Tasker write prefix")
        .setMessage(
            "taskerPut/Delete may only create, replace " +
                "or delete tasks/profiles whose name " +
                "starts with this prefix. It must end " +
                "with a separator (_, . or -), e.g. " +
                "MCP_. Empty disables put/delete " +
                "entirely. Whole-config import ignores " +
                "the prefix and uses snapshot-sha " +
                "confirmation instead.",
        )
        .setView(prefixField)
        .setPositiveButton("Save") { _, _ ->
            val entered = prefixField.text.toString()
            val error =
                DikcizBridges.taskerWritePrefixError(entered)
            if (error != null) {
                showBridgesSettings(
                    settingsBack = SettingsBack.Keep,
                    testResult = error,
                )
            } else {
                bridgesUpdateFromUi(
                    JSONObject().put(
                        "tasker",
                        JSONObject().put(
                            "writePrefix", entered,
                        ),
                    ),
                )
                showBridgesSettings(
                    settingsBack = SettingsBack.Keep,
                    testResult = "Tasker write prefix " +
                        "is now \"" + entered + "\"." +
                        if (entered.isEmpty()) {
                            " Put/delete are disabled."
                        } else {
                            ""
                        },
                )
            }
        }
        .setNegativeButton(
            R.string.dikciz_dialog_close, null,
        )
        .show()
}

internal fun DikcizHomeActivity.showBridgesSettings(
    settingsBack: SettingsBack = SettingsBack.Clear,
    testResult: String? = null,
) {
    DikcizBridges.attach(applicationContext)
    deregisterPolicySemanticViews()
    val state = runCatching {
        DikcizBridgeCommands.execute(
            applicationContext,
            DikcizBridges.TYPE_GET,
            JSONObject(),
            DikcizActor.ownerUi("bridges"),
        )
    }.getOrNull() ?: JSONObject()
    val inbox = runCatching {
        DikcizBridgeCommands.execute(
            applicationContext,
            DikcizBridges.TYPE_SHARE_INBOX_LIST,
            JSONObject(),
            DikcizActor.ownerUi("bridges"),
        )
    }.getOrNull()
    val inboxCount = inbox?.optInt("count") ?: 0
    val input = bridgeUxInput(state, inboxCount)
    val rows = DikcizBridgeUx.rows(input)
        .associateBy { it.bridge }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        fun label(textValue: String) {
            addView(TextView(this@showBridgesSettings).apply {
                text = textValue
                contentDescription = textValue
            })
        }
        label(buildString {
            if (state.optBoolean("corrupt")) {
                append("Bridge state is CORRUPT and fails ")
                append("closed. Reset below to recover.\n")
            }
            append("Bridges are off until turned on here. ")
            append("Turning one on suspends pre-existing ")
            append("scoped grant holders until you ")
            append("reaffirm them below.")
            if (testResult != null) {
                append("\n\n").append(testResult)
            }
        })
        for (bridge in DikcizBridges.BRIDGES) {
            val section = state.optJSONObject(bridge) ?: JSONObject()
            val row = rows.getValue(bridge)
            val enabled = section.optBoolean("enabled")
            val suspended = section.optJSONArray("suspendedHolders")
            label(
                "${row.title}: " +
                    if (enabled) "on" else "off",
            )
            label(row.whatChanged)
            label("Where it appears: ${row.whereAppears}")
            label("Prerequisites:\n${row.checklistText()}")
            if (bridge == DikcizBridges.BRIDGE_SHARE) {
                label(DikcizBridgeUx.shareInboxText(inboxCount))
            }
            if (suspended != null && suspended.length() > 0) {
                label(
                    "Suspended dormant holders (grants from " +
                        "before this bridge was turned on):",
                )
                for (index in 0 until suspended.length()) {
                    val holder = suspended.optString(index)
                    if (!DikcizBridgeCommands.isHolderId(holder)) {
                        continue
                    }
                    addView(
                        policyDialogButton(
                            "Reaffirm $holder",
                            "policy:bridges:$bridge:reaffirm:$holder",
                        ) {
                            bridgesUpdateFromUi(
                                JSONObject().put(
                                    "reaffirmHolders",
                                    JSONArray()
                                        .put("$bridge:$holder"),
                                ),
                            )
                            showBridgesSettings(settingsBack = SettingsBack.Keep)
                        },
                    )
                }
                addView(
                    policyDialogButton(
                        "Reaffirm all ${row.title} holders",
                        "policy:bridges:$bridge:reaffirm",
                    ) {
                        val entries = JSONArray()
                        for (index in 0 until suspended.length()) {
                            val holder = suspended.optString(index)
                            if (DikcizBridgeCommands
                                    .isHolderId(holder)
                            ) {
                                entries.put("$bridge:$holder")
                            }
                        }
                        if (entries.length() > 0) {
                            bridgesUpdateFromUi(
                                JSONObject().put(
                                    "reaffirmHolders", entries,
                                ),
                            )
                        }
                        showBridgesSettings(settingsBack = SettingsBack.Keep)
                    },
                )
            }
            addView(
                policyDialogButton(
                    if (enabled) {
                        "Turn off ${row.title}"
                    } else {
                        "Turn on ${row.title}"
                    },
                    "policy:bridges:$bridge:toggle",
                ) {
                    bridgesUpdateFromUi(
                        JSONObject().put(
                            bridge,
                            JSONObject().put("enabled", !enabled),
                        ),
                    )
                    showBridgesSettings(
                        settingsBack = SettingsBack.Keep,
                        testResult = "${row.title} is now " +
                            if (enabled) {
                                "off. ${row.whatChanged}"
                            } else {
                                "on. Check the prerequisites " +
                                    "above, then run the test."
                            },
                    )
                },
            )
            // Grant routes for the other apps' permissions.
            // Termux: only when the installed build defines
            // RUN_COMMAND (F-Droid/GitHub). The Google Play
            // build has no such permission, so a Grant
            // button / app-settings route is a dead end;
            // the checklist above explains the variant
            // switch instead.
            if (bridge == DikcizBridges.BRIDGE_TERMUX &&
                !input.termuxPermissionGranted &&
                input.termuxRunCommandApiAvailable
            ) {
                addView(policyDialogButton(
                    "Grant Termux permission",
                    "policy:bridges:termux:grant-permission",
                ) {
                    requestBridgePermission(
                        DikcizBridges.TERMUX_PERMISSION,
                        BRIDGE_TERMUX_PERMISSION_REQUEST_CODE,
                    )
                })
                addView(policyDialogButton(
                    "Open Frecency app settings",
                    "policy:bridges:termux:app-settings",
                ) {
                    activeDialog?.dismiss()
                    openAutomationAppSettings()
                })
            }
            if (bridge == DikcizBridges.BRIDGE_TASKER &&
                !input.taskerPermissionGranted
            ) {
                addView(policyDialogButton(
                    "Grant Tasker permission",
                    "policy:bridges:tasker:grant-permission",
                ) {
                    requestBridgePermission(
                        DikcizBridges.TASKER_PERMISSION,
                        BRIDGE_TASKER_PERMISSION_REQUEST_CODE,
                    )
                })
                addView(policyDialogButton(
                    "Open Frecency app settings",
                    "policy:bridges:tasker:app-settings",
                ) {
                    activeDialog?.dismiss()
                    openAutomationAppSettings()
                })
            }
            if (bridge == DikcizBridges.BRIDGE_TASKER) {
                addView(policyDialogButton(
                    "Export TaskerMCP project file",
                    "policy:bridges:tasker:proxy-export",
                ) { exportTaskerProxyProject() })
                addView(policyDialogButton(
                    "Pair proxy token",
                    "policy:bridges:tasker:proxy-pair",
                ) { showTaskerProxyPairDialog() })
                if (input.taskerProxyConfigured) {
                    addView(policyDialogButton(
                        "Test proxy",
                        "policy:bridges:tasker:proxy-test",
                    ) { testTaskerProxy() })
                    addView(policyDialogButton(
                        "Rotate proxy token",
                        "policy:bridges:tasker:proxy-rotate",
                    ) { rotateTaskerProxyToken() })
                    addView(policyDialogButton(
                        "Forget proxy token",
                        "policy:bridges:tasker:proxy-forget",
                    ) { forgetTaskerProxyToken() })
                }
                addView(policyDialogButton(
                    if (input.taskerWriteEnabled) {
                        "Turn off Tasker config writes"
                    } else {
                        "Turn on Tasker config writes"
                    },
                    "policy:bridges:tasker:write-toggle",
                ) {
                    bridgesUpdateFromUi(
                        JSONObject().put(
                            "tasker",
                            JSONObject().put(
                                "writeEnabled",
                                !input.taskerWriteEnabled,
                            ),
                        ),
                    )
                    showBridgesSettings(
                        settingsBack = SettingsBack.Keep,
                        testResult = if (
                            input.taskerWriteEnabled
                        ) {
                            "Tasker config writes are now " +
                                "off. Put/delete/import " +
                                "refuse before any socket."
                        } else {
                            "Tasker config writes are now " +
                                "ON (prefix " +
                                input.taskerWritePrefix +
                                "). Writes report " +
                                "persisted=false until " +
                                "saved in the Tasker editor."
                        },
                    )
                })
                addView(policyDialogButton(
                    "Set Tasker write prefix (" +
                        input.taskerWritePrefix + ")",
                    "policy:bridges:tasker:write-prefix",
                ) { showTaskerWritePrefixDialog(input) })
            }
            addView(
                policyDialogButton(
                    row.test.label,
                    "policy:bridges:$bridge:test",
                ) {
                    runBridgeTest(row)
                },
            )
        }
        if (state.optBoolean("corrupt")) {
            addView(
                policyDialogButton(
                    "Reset bridge state",
                    "policy:bridges:reset",
                ) {
                    bridgesUpdateFromUi(
                        JSONObject().put("reset", true),
                    )
                    showBridgesSettings(settingsBack = SettingsBack.Keep)
                },
            )
        }
    }
    val scroll = android.widget.ScrollView(this).apply {
        addView(form)
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle("Bridges")
        .setView(scroll)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
}

/**
 * Privileged settings (T7): phone-only gate enablement,
 * enrolment, caps, notification policy, confirmation
 * approval, dormant-holder reaffirmation and corrupt-state
 * reset. Buttons reuse the policy dialog's real-touch arming
 * and `policy:` semantic IDs so semantic/accessibility gating
 * and redaction apply unchanged. Every mutation goes through
 * privilegedUpdate as the owner-UI actor; the handler refuses
 * every other actor.
 */

internal fun DikcizHomeActivity.showNotificationPolicyPicker(initialQuery: String = "") {
    DikcizPrivileged.attach(applicationContext)
    val policy = DikcizPrivileged.notificationPolicy()
    val launchable = DikcizAppCatalogue.load(
        packageManager, packageName,
    ).distinctBy { it.component.packageName }
        .map { it.label to it.component.packageName }
    val known = launchable.map { it.second }.toSet()
    val extra = DikcizNotificationPolicyUx
        .configuredPackages(policy)
        .filter { it !in known }
        .map { appLabelForPackage(it) to it }
    val allApps = launchable + extra
    val iconSize = (40 * resources.displayMetrics.density).toInt()
    val listContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    lateinit var dialog: AlertDialog
    fun renderList(query: String) {
        listContainer.removeAllViews()
        val rows = DikcizNotificationPolicyUx.pickerApps(
            allApps, policy, query,
        )
        if (rows.isEmpty()) {
            listContainer.addView(TextView(this).apply {
                text = "No apps match \"$query\"."
                contentDescription = text
            })
            return
        }
        for (row in rows.take(100)) {
            val button = policyDialogButton(
                "${row.label}\n${row.summary}",
                "policy:privileged:notification:app:" +
                    row.packageName,
            ) {
                dialog.dismiss()
                showNotificationPolicyEditor(row.packageName) {
                    showNotificationPolicyPicker(query)
                }
            }
            appIconCache.packageIcon(row.packageName, iconSize)
                ?.let { icon ->
                    icon.setBounds(0, 0, iconSize, iconSize)
                    button.setCompoundDrawables(
                        icon, null, null, null,
                    )
                    button.compoundDrawablePadding =
                        (12 * resources.displayMetrics.density)
                            .toInt()
                }
            button.gravity = Gravity.START or
                Gravity.CENTER_VERTICAL
            listContainer.addView(button)
        }
        if (rows.size > 100) {
            listContainer.addView(TextView(this).apply {
                text = "Showing 100 of ${rows.size} apps — " +
                    "search to narrow the list."
                contentDescription = text
            })
        }
    }
    val search = EditText(this).apply {
        hint = "Search apps"
        contentDescription = "Search apps"
        setSingleLine(true)
        setText(initialQuery)
        setSelection(text.length)
    }
    registerAutomationView(
        "policy:privileged:notification:search", search,
    )
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(
            s: CharSequence?, start: Int, count: Int, after: Int,
        ) = Unit

        override fun onTextChanged(
            s: CharSequence?, start: Int, before: Int, count: Int,
        ) = Unit

        override fun afterTextChanged(s: Editable?) {
            renderList(s?.toString().orEmpty())
        }
    })
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            standardPadding(), NO_PADDING,
            standardPadding(), NO_PADDING,
        )
        addView(TextView(this@showNotificationPolicyPicker).apply {
            text = "Choose an app. Metadata only is the " +
                "default: Muse sees that a notification " +
                "arrived, never its title or text."
            contentDescription = text
        })
        addView(search)
        addView(listContainer)
    }
    renderList(initialQuery)
    dialog = DikcizDialogs.builder(this)
        .setTitle("Notification policy by app")
        .setView(
            android.widget.ScrollView(this).apply {
                addView(form)
            },
        )
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    dialog.show()
}

/**
 * Per-app notification-policy editor: Metadata only /
 * Full text / Hidden plus Allow reply / Allow actions /
 * Allow media toggles, in plain labels. Every tap writes
 * through the phone-only privilegedUpdate owner-UI path
 * and re-renders from authoritative state; buttons keep
 * the policy dialog's real-touch arming.
 */

internal fun DikcizHomeActivity.showNotificationPolicyEditor(
    packageName: String,
    onClose: () -> Unit,
) {
    DikcizPrivileged.attach(applicationContext)
    val policy = DikcizPrivileged.notificationPolicy()
    val app = DikcizNotificationPolicyUx.appPolicy(
        policy, packageName,
    )
    lateinit var dialog: AlertDialog
    fun apply(updated: DikcizNotificationPolicyUx.AppPolicy) {
        privilegedUpdateFromUi(
            DikcizNotificationPolicyUx.patch(policy, updated),
        )
        dialog.dismiss()
        showNotificationPolicyEditor(packageName, onClose)
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            standardPadding(), NO_PADDING,
            standardPadding(), NO_PADDING,
        )
        fun label(textValue: String) {
            addView(TextView(this@showNotificationPolicyEditor).apply {
                text = textValue
                contentDescription = textValue
            })
        }
        label(
            "What Muse can see from " +
                "${appLabelForPackage(packageName)} " +
                "($packageName):",
        )
        for (mode in listOf(
            DikcizPrivileged.MODE_METADATA,
            DikcizPrivileged.MODE_FULL,
            DikcizPrivileged.MODE_HIDDEN,
        )) {
            val selected = app.mode == mode
            addView(policyDialogButton(
                DikcizNotificationPolicyUx.modeLabel(mode) +
                    if (selected) " (selected)" else "",
                "policy:privileged:notification:mode:" +
                    "$packageName:$mode",
            ) {
                if (!selected) apply(app.copy(mode = mode))
            })
            label(
                DikcizNotificationPolicyUx.modeExplanation(mode),
            )
        }
        label(
            "Separate permissions for this app. They only " +
                "matter when Muse can see the notification; " +
                "Hidden overrides all three.",
        )
        addView(policyDialogButton(
            "Allow reply: " +
                if (app.replyAllowed) "On" else "Off",
            "policy:privileged:notification:toggle:" +
                "$packageName:reply",
        ) {
            apply(app.copy(replyAllowed = !app.replyAllowed))
        })
        label(
            "Muse may send an inline reply to this app's " +
                "notifications.",
        )
        addView(policyDialogButton(
            "Allow actions: " +
                if (app.actionsAllowed) "On" else "Off",
            "policy:privileged:notification:toggle:" +
                "$packageName:action",
        ) {
            apply(
                app.copy(actionsAllowed = !app.actionsAllowed),
            )
        })
        label(
            "Muse may dismiss, snooze or tap action " +
                "buttons on this app's notifications.",
        )
        addView(policyDialogButton(
            "Allow media: " +
                if (app.mediaAllowed) "On" else "Off",
            "policy:privileged:notification:toggle:" +
                "$packageName:media",
        ) {
            apply(app.copy(mediaAllowed = !app.mediaAllowed))
        })
        label(
            "Muse may control this app's media playback " +
                "(play/pause/skip).",
        )
        if (!app.isDefault) {
            addView(policyDialogButton(
                "Reset to default (Metadata only, " +
                    "nothing allowed)",
                "policy:privileged:notification:reset:" +
                    packageName,
            ) {
                apply(
                    DikcizNotificationPolicyUx.AppPolicy(
                        packageName = packageName,
                        mode = DikcizPrivileged.MODE_METADATA,
                        replyAllowed = false,
                        actionsAllowed = false,
                        mediaAllowed = false,
                    ),
                )
            })
        }
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(appLabelForPackage(packageName))
        .setView(
            android.widget.ScrollView(this).apply {
                addView(form)
            },
        )
        .setNegativeButton(R.string.dikciz_dialog_close) { _, _ ->
            onClose()
        }
        .create()
    dialog.setOnCancelListener { onClose() }
    dialog.show()
}

internal fun DikcizHomeActivity.showPrivilegedSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    DikcizPrivileged.attach(applicationContext)
    deregisterPolicySemanticViews()
    val state = runCatching {
        DikcizPrivilegedCommands.execute(
            applicationContext,
            DikcizPrivileged.TYPE_GET,
            JSONObject(),
            DikcizActor.ownerUi("privileged"),
        )
    }.getOrNull() ?: JSONObject()
    val accessibility =
        state.optJSONObject("accessibility") ?: JSONObject()
    val notification =
        state.optJSONObject("notification") ?: JSONObject()
    val shizuku =
        state.optJSONObject("shizuku") ?: JSONObject()
    val shizukuLive =
        shizuku.optJSONObject("live") ?: JSONObject()
    val policy = notification.optJSONObject("policy") ?: JSONObject()
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        fun label(textValue: String) {
            addView(TextView(this@showPrivilegedSettings).apply {
                text = textValue
                contentDescription = textValue
            })
        }
        label(buildString {
            if (state.optBoolean("corrupt")) {
                append("Gate state is CORRUPT and fails ")
                append("closed. Reset below to recover.\n")
            }
            append("All gated surfaces are off until enabled ")
            append("here. Enabling suspends pre-existing scoped ")
            append("holders until reaffirmed.\n\n")
            append("Accessibility: Android ")
            append(
                if (accessibility.optBoolean("androidEnabled")) {
                    "enabled"
                } else {
                    "disabled"
                },
            )
            append(", remote gate ")
            append(
                if (accessibility.optBoolean("enabled")) "on" else "off",
            )
            append("\nNotifications: Android listener ")
            append(
                if (notification.optBoolean("androidListenerAccess")) {
                    "granted"
                } else {
                    "not granted"
                },
            )
            append(", remote gate ")
            append(
                if (notification.optBoolean("enabled")) "on" else "off",
            )
            append("\nShizuku shell bridge: gate ")
            append(
                if (shizuku.optBoolean("enabled")) "on" else "off",
            )
            append(", ")
            append(
                shizukuLive.optString(
                    "detail", "state unknown",
                ),
            )
            append("\nNotification policy: Metadata only ")
            append("by default; ")
            append(
                DikcizNotificationPolicyUx.configuredPackages(
                    DikcizPrivileged.notificationPolicy(),
                ).size,
            )
            append(" app(s) have non-default settings ")
        })
        // Gate toggles.
        for ((feature, section) in listOf(
            "accessibility" to accessibility,
            "notification" to notification,
            "shizuku" to shizuku,
        )) {
            val enabled = section.optBoolean("enabled")
            addView(policyDialogButton(
                if (enabled) {
                    "Disable $feature gate"
                } else {
                    "Enable $feature gate"
                },
                "policy:privileged:$feature:toggle",
            ) {
                privilegedUpdateFromUi(
                    JSONObject().put(
                        feature,
                        JSONObject().put("enabled", !enabled),
                    ),
                )
                showPrivilegedSettings(settingsBack = SettingsBack.Keep)
            })
            val suspended = section.optJSONArray("suspendedHolders")
            if (suspended != null && suspended.length() > 0) {
                label("Suspended $feature holders: $suspended")
                for (index in 0 until suspended.length()) {
                    val holder = suspended.optString(index)
                    if (!DikcizPrivilegedCommands.isHolderId(holder)) {
                        continue
                    }
                    addView(policyDialogButton(
                        "Reaffirm $holder",
                        "policy:privileged:$feature:reaffirm:$holder",
                    ) {
                        privilegedUpdateFromUi(
                            JSONObject().put(
                                "reaffirmHolders",
                                JSONArray().put("$feature:$holder"),
                            ),
                        )
                        showPrivilegedSettings(settingsBack = SettingsBack.Keep)
                    })
                }
                addView(policyDialogButton(
                    "Reaffirm all $feature holders",
                    "policy:privileged:$feature:reaffirm",
                ) {
                    val entries = JSONArray()
                    for (index in 0 until suspended.length()) {
                        val holder = suspended.optString(index)
                        if (DikcizPrivilegedCommands.isHolderId(holder)) {
                            entries.put("$feature:$holder")
                        }
                    }
                    if (entries.length() > 0) {
                        privilegedUpdateFromUi(
                            JSONObject().put(
                                "reaffirmHolders", entries,
                            ),
                        )
                    }
                    showPrivilegedSettings(settingsBack = SettingsBack.Keep)
                })
            }
        }
        addView(policyDialogButton(
            "Open Android Accessibility settings",
            "policy:privileged:accessibility:android-settings",
        ) {
            openAutomationSystemSettings(
                Settings.ACTION_ACCESSIBILITY_SETTINGS,
            )
        })
        addView(policyDialogButton(
            getString(R.string.dikciz_p4_restricted_button),
            "policy:privileged:restricted-settings-help",
        ) {
            showRestrictedSettingsHelp()
        })
        addView(policyDialogButton(
            "Request Shizuku permission",
            "policy:privileged:shizuku:request-permission",
        ) {
            val requested = DikcizShizukuClient
                .requestPermission(applicationContext)
            Toast.makeText(
                this@showPrivilegedSettings,
                if (requested) {
                    "Grant Frecency access in the Shizuku prompt"
                } else {
                    DikcizShizukuClient
                        .status(applicationContext).detail
                },
                Toast.LENGTH_LONG,
            ).show()
        })
        addView(policyDialogButton(
            "Open Shizuku manager",
            "policy:privileged:shizuku:manager",
        ) {
            val intent = packageManager
                .getLaunchIntentForPackage(
                    DikcizShizukuClient.PACKAGE,
                )
            if (intent != null) {
                runCatching { startActivity(intent) }
                    .onFailure {
                        Toast.makeText(
                            this@showPrivilegedSettings,
                            "Shizuku manager could not be opened",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
            } else {
                Toast.makeText(
                    this@showPrivilegedSettings,
                    "Shizuku is not installed",
                    Toast.LENGTH_LONG,
                ).show()
            }
        })
        addView(policyDialogButton(
            "Open Android notification listener settings",
            "policy:privileged:notification:android-settings",
        ) {
            openAutomationSystemSettings(
                Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
            )
        })
        // Notification policy authoring (0.56.0): plain
        // summary + app picker with icons/search + per-app
        // editor. No raw JSON, no package/mode typing.
        val livePolicy = DikcizPrivileged.notificationPolicy()
        label("Notification policy by app")
        label(
            "Metadata only is the default for every app: " +
                "Muse sees that a notification arrived, " +
                "never its title or text. Full text and " +
                "Hidden are per-app choices; reply, " +
                "actions and media are separate per-app " +
                "permissions.",
        )
        for (line in DikcizNotificationPolicyUx.summaryLines(
            livePolicy, ::appLabelForPackage,
        )) {
            label(line)
        }
        for (configuredPackage in DikcizNotificationPolicyUx
            .configuredPackages(livePolicy)
            .sortedBy { appLabelForPackage(it).lowercase() }) {
            addView(policyDialogButton(
                "Edit ${appLabelForPackage(configuredPackage)}",
                "policy:privileged:notification:edit:" +
                    configuredPackage,
            ) {
                showNotificationPolicyEditor(
                    configuredPackage,
                ) {
                    showPrivilegedSettings(
                        settingsBack = SettingsBack.Keep,
                    )
                }
            })
        }
        addView(policyDialogButton(
            "Choose an app…",
            "policy:privileged:notification:pick-app",
        ) {
            showNotificationPolicyPicker()
        })
        val proposedAction =
            notification.optJSONArray("proposedActionAllowedApps")
        if ((proposedAction?.length() ?: 0) > 0) {
            val proposedLabels = (0 until proposedAction.length())
                .map { proposedAction.optString(it) }
                .filter { it.isNotEmpty() }
                .map { appLabelForPackage(it) }
            label(
                "Migration proposals (not applied): allow " +
                    "actions for " +
                    proposedLabels.joinToString(", ") + ".",
            )
            addView(policyDialogButton(
                "Accept migration proposals",
                "policy:privileged:notification:accept-proposals",
            ) {
                fun merged(key: String, proposed: JSONArray?) =
                    JSONArray().apply {
                        val current = policy.optJSONArray(key)
                        val seen = mutableSetOf<String>()
                        for (array in listOf(current, proposed)) {
                            if (array == null) continue
                            for (i in 0 until array.length()) {
                                val value = array.optString(i)
                                if (seen.add(value)) put(value)
                            }
                        }
                    }
                privilegedUpdateFromUi(
                    JSONObject().put(
                        "notificationPolicy",
                        JSONObject()
                            .put(
                                "actionAllowedApps",
                                merged(
                                    "actionAllowedApps",
                                    proposedAction,
                                ),
                            )
                    ),
                )
                showPrivilegedSettings(settingsBack = SettingsBack.Keep)
            })
        }
        // Important-widget enrolment: pick from placed
        // widgets instead of typing an address.
        label(
            "Important-notifications widgets: enrolled " +
                "widgets may show important notifications " +
                "with their data consent.",
        )
        val importantWidgets =
            livePolicy.importantWidgetAddresses.sorted()
        if (importantWidgets.isEmpty()) {
            label("No widget is enrolled.")
        }
        for (address in importantWidgets) {
            label("Enrolled: $address")
            addView(policyDialogButton(
                "Remove $address",
                "policy:privileged:notification:" +
                    "remove-widget:$address",
            ) {
                privilegedUpdateFromUi(
                    JSONObject().put(
                        "notificationPolicy",
                        JSONObject().put(
                            "importantWidgetAddresses",
                            JSONArray(
                                importantWidgets - address,
                            ),
                        ),
                    ),
                )
                showPrivilegedSettings(
                    settingsBack = SettingsBack.Keep,
                )
            })
        }
        val widgetCandidates = homeConfiguration?.let {
            DikcizDataSurfaceUiPatch.consentCandidates(it)
        }.orEmpty()
            .filter { it.first !in importantWidgets }
        if (widgetCandidates.isEmpty() &&
            importantWidgets.isEmpty()
        ) {
            label("No placed HTML widgets to enrol.")
        }
        for ((address, title) in widgetCandidates.take(64)) {
            addView(policyDialogButton(
                "Enrol $address" +
                    if (title.isNotEmpty()) " ($title)" else "",
                "policy:privileged:notification:" +
                    "enrol-widget:$address",
            ) {
                privilegedUpdateFromUi(
                    JSONObject().put(
                        "notificationPolicy",
                        JSONObject().put(
                            "importantWidgetAddresses",
                            JSONArray(
                                importantWidgets + address,
                            ),
                        ),
                    ),
                )
                showPrivilegedSettings(
                    settingsBack = SettingsBack.Keep,
                )
            })
        }
        if (state.optBoolean("corrupt")) {
            addView(policyDialogButton(
                "Reset gate state",
                "policy:privileged:reset",
            ) {
                privilegedUpdateFromUi(
                    JSONObject().put("reset", true),
                )
                showPrivilegedSettings(settingsBack = SettingsBack.Keep)
            })
        }
    }
    val scroll = android.widget.ScrollView(this).apply {
        addView(form)
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle("Accessibility, notifications & Shizuku")
        .setView(scroll)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
}

/**
 * Data surface settings (T8): phone-only enrolment for
 * content domains, per-widget projection consent and
 * file-index roots. Buttons reuse the policy
 * dialog's real-touch arming and `policy:` semantic IDs.
 * Every mutation goes through dataSurfaceUpdate as the
 * owner-UI actor; the handler refuses enrolment, consent and
 * root changes from every other actor, including the owner
 * token.
 */

internal fun DikcizHomeActivity.showDataSurfaceSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    DikcizDataSurface.attach(applicationContext)
    deregisterPolicySemanticViews()
    val state = runCatching {
        DikcizDataSurfaceCommands.execute(
            applicationContext,
            DikcizDataSurface.TYPE_GET,
            JSONObject(),
            DikcizActor.ownerUi("dataSurface"),
        )
    }.getOrNull() ?: JSONObject()
    val revision = state.optString("revision")
        .takeIf { it.isNotEmpty() }
    val enrolments = state.optJSONArray("enrolments") ?: JSONArray()
    val consents = state.optJSONArray("widgetConsents") ?: JSONArray()
    val fileIndex = state.optJSONObject("fileIndex") ?: JSONObject()
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        fun label(textValue: String) {
            addView(TextView(this@showDataSurfaceSettings).apply {
                text = textValue
                contentDescription = textValue
            })
        }
        fun field(hint: String, semanticID: String): EditText {
            val edit = EditText(this@showDataSurfaceSettings).apply {
                this.hint = hint
                contentDescription = hint
                setSingleLine(true)
            }
            registerAutomationView(semanticID, edit)
            addView(edit)
            return edit
        }
        label(buildString {
            if (state.optBoolean("corrupt")) {
                append("Data surface state is CORRUPT and fails ")
                append("closed. Reset below to recover.\n")
            }
            append("Content domains are off until enrolled here ")
            append("AND the Android permission is granted. Only ")
            append("READ_CALENDAR and READ_CONTACTS are declared; ")
            append("provider writes stay impossible in this ")
            append("build even if write enrolment is on.\n\n")
            for (index in 0 until enrolments.length()) {
                val row = enrolments.optJSONObject(index) ?: continue
                val uxDomain = DikcizPermissionUx
                    .forDomain(row.optString("domain"))
                if (uxDomain != null) {
                    // Visible granted state, permanent
                    // denial included, in plain words.
                    append(
                        DikcizPermissionUx.statusLine(
                            uxDomain,
                            enrolled = row
                                .optBoolean("readEnrolled"),
                            state = DikcizPermissionUx
                                .grantState(
                                    this@showDataSurfaceSettings,
                                    uxDomain,
                                ),
                        ),
                    )
                } else {
                    append(row.optString("domain"))
                    append(": read ")
                    append(
                        if (row.optBoolean("readEnrolled")) {
                            "enrolled"
                        } else {
                            "off"
                        },
                    )
                    append(", write ")
                    append(
                        if (row.optBoolean("writeEnrolled")) {
                            "enrolled"
                        } else {
                            "off"
                        },
                    )
                    append(", Android read permission ")
                    append(
                        when {
                            !row.optBoolean(
                                "readPermissionDeclared",
                            ) -> "not declared"
                            row.optBoolean(
                                "readPermissionGranted",
                            ) -> "granted"
                            else -> "not granted"
                        },
                    )
                }
                append("\n")
            }
            append("\nWidget consents: ").append(consents.length())
            append("\nFile index: ")
            append(if (fileIndex.optBoolean("enabled")) "on" else "off")
            append(", roots ")
            append(fileIndex.optJSONArray("roots")?.length() ?: 0)
            append(", entries ")
            append(fileIndex.optInt("indexedEntries"))
            append(", stale ")
            append(fileIndex.optBoolean("stale"))
        })
        // Enrolment toggles.
        for (index in 0 until enrolments.length()) {
            val row = enrolments.optJSONObject(index) ?: continue
            val domain = row.optString("domain")
            for (write in listOf(false, true)) {
                val enrolled = row.optBoolean(
                    if (write) "writeEnrolled" else "readEnrolled",
                )
                val verb = if (write) "write" else "read"
                addView(policyDialogButton(
                    (if (enrolled) "Disable " else "Enable ") +
                        "$domain $verb enrolment",
                    "policy:dataSurface:enrol:$domain:$verb",
                ) {
                    val entry = JSONObject()
                        .put("domain", domain)
                        .put("read", row.optBoolean("readEnrolled"))
                        .put("write", row.optBoolean("writeEnrolled"))
                    entry.put(verb, !enrolled)
                    dataSurfaceUpdateFromUi(
                        JSONObject().put(
                            "enrolments", JSONArray().put(entry),
                        ),
                        revision,
                    )
                    showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
                })
            }
        }
        // One-tap grant: enrol read + Android permission
        // together, so a blocked agenda/contacts widget is
        // fixed from here without hunting two switches.
        // Permanently denied permissions deep-link Android
        // app settings instead of requesting into silence;
        // the granted state stays visible in the header
        // above even when no button is needed.
        for (uxDomain in DikcizPermissionUx.DOMAINS) {
            var enrolled = false
            for (index in 0 until enrolments.length()) {
                val row = enrolments.optJSONObject(index)
                    ?: continue
                if (row.optString("domain") == uxDomain.domain) {
                    enrolled = row.optBoolean("readEnrolled")
                }
            }
            val grantState = DikcizPermissionUx.grantState(
                this@showDataSurfaceSettings, uxDomain,
            )
            val buttonLabel = DikcizPermissionUx.actionLabel(
                uxDomain, enrolled, grantState,
            ) ?: continue
            addView(policyDialogButton(
                buttonLabel,
                "policy:dataSurface:grant:${uxDomain.domain}",
            ) {
                when (
                    DikcizPermissionUx.action(
                        enrolled, grantState,
                    )
                ) {
                    DikcizPermissionUx.Action.OpenAppSettings -> {
                        if (!enrolled) {
                            enrolDomainReading(uxDomain)
                        }
                        Toast.makeText(
                            this@showDataSurfaceSettings,
                            DikcizPermissionUx.statusLine(
                                uxDomain,
                                enrolled = true,
                                state = grantState,
                            ),
                            Toast.LENGTH_LONG,
                        ).show()
                        openAutomationAppSettings()
                    }
                    DikcizPermissionUx.Action.Request ->
                        requestDomainPermission(uxDomain)
                    DikcizPermissionUx.Action.EnrolAndRequest ->
                        turnOnDomainReading(uxDomain)
                    DikcizPermissionUx.Action.None -> Unit
                }
            })
        }
        // Per-widget consent authoring. Addresses are the
        // real H/V spelling (1H1V-<widgetId>); the picker
        // lists placed HTML widgets so the owner never has
        // to type one from memory.
        label("Widget consents:")
        val consentLines = DikcizStatusSummary.consentLines(consents)
        if (consentLines.isEmpty()) {
            label("(none)")
        }
        for (index in 0 until consents.length()) {
            val row = consents.optJSONObject(index) ?: continue
            val address = row.optString("widgetAddress")
            val kind = row.optString("kind")
            if (address.isBlank() || kind.isBlank()) continue
            label(
                DikcizStatusSummary.consentLines(
                    JSONArray().put(row),
                ).firstOrNull() ?: "$address — $kind",
            )
            addView(policyDialogButton(
                "Revoke $kind for $address",
                "policy:dataSurface:consent:revoke:$address:$kind",
            ) {
                dataSurfaceUpdateFromUi(
                    DikcizDataSurfaceUiPatch.consentPatch(
                        address,
                        kind,
                        false,
                    ),
                    revision,
                )
                showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
            })
        }
        label("Add a consent: pick a widget, then a data kind.")
        val consentAddress = field(
            "Widget address (1H1V-widgetId)",
            "policy:dataSurface:consent:address",
        )
        val consentKind = field(
            "Data kind",
            "policy:dataSurface:consent:kind",
        )
        consentKind.setText(DikcizDataSurface.PROJECTION_KINDS.first())
        for (kind in DikcizDataSurface.PROJECTION_KINDS) {
            addView(policyDialogButton(
                "Kind: $kind",
                "policy:dataSurface:consent:kind:$kind",
            ) {
                consentKind.setText(kind)
            })
        }
        val candidates = homeConfiguration?.let {
            DikcizDataSurfaceUiPatch.consentCandidates(it)
        }.orEmpty()
        if (candidates.isEmpty()) {
            label("No placed HTML widgets to consent.")
        }
        for ((address, title) in candidates.take(64)) {
            addView(policyDialogButton(
                "Pick $address" +
                    if (title.isNotEmpty()) " ($title)" else "",
                "policy:dataSurface:consent:pick:$address",
            ) {
                consentAddress.setText(address)
            })
        }
        fun consentPatch(enabled: Boolean) {
            dataSurfaceUpdateFromUi(
                DikcizDataSurfaceUiPatch.consentPatch(
                    consentAddress.text.toString(),
                    consentKind.text.toString(),
                    enabled,
                ),
                revision,
            )
            showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
        }
        addView(policyDialogButton(
            "Consent widget", "policy:dataSurface:consent:add",
        ) { consentPatch(true) })
        addView(policyDialogButton(
            "Revoke widget consent",
            "policy:dataSurface:consent:remove",
        ) { consentPatch(false) })
        // File index authoring. Status roots are objects;
        // the patch carries plain path strings (helper).
        label(
            "File index roots (metadata only, never " +
                "contents; removing a root purges its " +
                "indexed entries):\n" +
                DikcizDataSurfaceUiPatch
                    .rootStrings(fileIndex)
                    .joinToString("\n")
                    .ifEmpty { "(none)" },
        )
        val rootField = field(
            "Absolute root path (bounded subtree)",
            "policy:dataSurface:fileIndex:root",
        )
        for (preset in listOf(
            "/storage/emulated/0/Download",
            "/storage/emulated/0/Documents",
            "/storage/emulated/0/DCIM",
        )) {
            addView(policyDialogButton(
                "Root: $preset",
                "policy:dataSurface:fileIndex:root:$preset",
            ) { rootField.setText(preset) })
        }
        fun rootsPatch(add: Boolean) {
            dataSurfaceUpdateFromUi(
                DikcizDataSurfaceUiPatch.rootsPatch(
                    fileIndex,
                    rootField.text.toString(),
                    add,
                ),
                revision,
            )
            showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
        }
        addView(policyDialogButton(
            "Add file root", "policy:dataSurface:fileIndex:addRoot",
        ) { rootsPatch(true) })
        addView(policyDialogButton(
            "Remove file root",
            "policy:dataSurface:fileIndex:removeRoot",
        ) { rootsPatch(false) })
        val indexEnabled = fileIndex.optBoolean("enabled")
        addView(policyDialogButton(
            if (indexEnabled) {
                "Disable file index (deletes stored index)"
            } else {
                "Enable file index"
            },
            "policy:dataSurface:fileIndex:toggle",
        ) {
            dataSurfaceUpdateFromUi(
                DikcizDataSurfaceUiPatch
                    .fileIndexEnabledPatch(!indexEnabled),
                revision,
            )
            showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
        })
        addView(policyDialogButton(
            "Rebuild file index",
            "policy:dataSurface:fileIndex:rebuild",
        ) {
            runCatching {
                DikcizDataSurfaceCommands.execute(
                    applicationContext,
                    DikcizDataSurface.TYPE_FILE_INDEX_REBUILD,
                    JSONObject(),
                    DikcizActor.ownerUi("dataSurface"),
                )
            }.onFailure { exception ->
                Toast.makeText(
                    this@showDataSurfaceSettings,
                    DikcizUserErrors.message(exception, "File index rebuild failed"),
                    Toast.LENGTH_LONG,
                ).show()
            }
            showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
        })
        if (state.optBoolean("corrupt")) {
            addView(policyDialogButton(
                "Reset data surface state",
                "policy:dataSurface:reset",
            ) {
                dataSurfaceUpdateFromUi(
                    JSONObject().put("reset", true),
                )
                showDataSurfaceSettings(settingsBack = SettingsBack.Keep)
            })
        }
    }
    val scroll = android.widget.ScrollView(this).apply {
        addView(form)
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle("Data surface")
        .setView(scroll)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
}

/**
 * Token lifecycle: expiry/rotation policy, dormant-holder
 * reaffirmation, listener heal and expired-token prune.
 * Phone-only; buttons reuse the policy dialog real-touch
 * arming.
 */

internal fun DikcizHomeActivity.showLifecycleSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    deregisterPolicySemanticViews()
    val actor = DikcizActor.ownerUi("lifecycle")
    fun execute(type: String, request: JSONObject): JSONObject =
        DikcizLifecycleCommands.execute(
            applicationContext, type, request, actor,
        )
    val state = runCatching {
        DikcizLifecycleCommands.adminGet(applicationContext)
    }.getOrElse { JSONObject() }
    val policy = state.optJSONObject("tokenPolicy") ?: JSONObject()
    val health = state.optJSONObject("health") ?: JSONObject()
    fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
    fun update(patch: JSONObject) {
        runCatching {
            DikcizLifecycleCommands.adminUpdate(
                applicationContext,
                patch.put(
                    "expectedRevision",
                    state.optString("revision"),
                ),
            )
        }.onSuccess { toast("Token lifecycle saved") }
            .onFailure {
                toast(DikcizUserErrors.message(it, "Token lifecycle update failed"))
            }
        showLifecycleSettings(settingsBack = SettingsBack.Keep)
    }
    fun background(label: String, action: () -> JSONObject) {
        Thread {
            val message = runCatching {
                label + ": " + action().toString().take(300)
            }.getOrElse {
                DikcizUserErrors.message(it, "$label failed")
            }
            mainHandler.post { toast(message) }
        }.start()
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            standardPadding(), NO_PADDING, standardPadding(),
            NO_PADDING,
        )
        fun label(textValue: String) {
            addView(TextView(this@showLifecycleSettings).apply {
                text = textValue
                contentDescription = textValue
            })
        }
        fun field(
            hint: String,
            semanticID: String,
            initial: String = "",
        ): EditText {
            val edit = EditText(this@showLifecycleSettings).apply {
                this.hint = hint
                contentDescription = hint
                setSingleLine(true)
                setText(initial)
            }
            registerAutomationView(semanticID, edit)
            addView(edit)
            return edit
        }
        label(
            "Token expiry/rotation policy, dormant-holder " +
                "reaffirmation and listener health.\n" +
                "Health: degraded=" +
                health.optBoolean("degraded") +
                " restarts=" + health.optInt("restarts") +
                " lastError=" + health.optString("lastError") +
                "\nSuspended holders: " +
                (state.optJSONArray("suspendedHolders")
                    ?: JSONArray()),
        )
        val suspended = state.optJSONArray("suspendedHolders")
        if (suspended != null) {
            for (index in 0 until suspended.length()) {
                val holder = suspended.optString(index)
                if (!DikcizBridgeCommands.isHolderId(holder)) {
                    continue
                }
                addView(policyDialogButton(
                    "Reaffirm $holder",
                    "policy:lifecycle:reaffirm:$holder",
                ) {
                    update(
                        JSONObject().put(
                            "reaffirmHolders",
                            JSONArray().put(holder),
                        ),
                    )
                })
            }
        }
        label("\nToken policy")
        val expiryWarning = field(
            "Expiry warning days",
            "policy:lifecycle:expiry-warning-days",
            policy.optInt("expiryWarningDays", 14).toString(),
        )
        val rotationAge = field(
            "Rotation age days",
            "policy:lifecycle:rotation-age-days",
            policy.optInt("rotationAgeDays", 90).toString(),
        )
        addView(policyDialogButton(
            "Save token policy",
            "policy:lifecycle:token-policy-save",
        ) {
            update(
                JSONObject().put(
                    "tokenPolicy",
                    JSONObject()
                        .put(
                            "expiryWarningDays",
                            expiryWarning.text.toString()
                                .trim().toIntOrNull() ?: 14,
                        )
                        .put(
                            "rotationAgeDays",
                            rotationAge.text.toString()
                                .trim().toIntOrNull() ?: 90,
                        ),
                ),
            )
        })
        addView(policyDialogButton(
            "Heal listeners now",
            "policy:lifecycle:heal",
        ) {
            background("Listener heal") {
                execute(
                    DikcizLifecycle.TYPE_LISTENER_HEAL,
                    JSONObject(),
                )
            }
        })
        addView(policyDialogButton(
            "Prune expired tokens",
            "policy:lifecycle:prune-expired",
        ) {
            background("Prune expired tokens") {
                execute(
                    DikcizLifecycle.TYPE_TOKEN_LIFECYCLE,
                    JSONObject().put("action", "pruneExpired"),
                )
            }
        })
        if (state.optBoolean("corrupt")) {
            addView(policyDialogButton(
                "Reset corrupt token lifecycle state",
                "policy:lifecycle:reset",
            ) {
                update(JSONObject().put("reset", true))
            })
        }
    }
    val scroll = android.widget.ScrollView(this).apply {
        addView(form)
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle("Token lifecycle")
        .setView(scroll)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, policyDialog = true, settingsBack = settingsBack)
}

internal fun DikcizHomeActivity.showPageIndicatorsTemporarily() {
    mainHandler.removeCallbacks(hidePageIndicatorsRunnable)
    listOf(
        horizontalPageIndicator to horizontalIndicatorEligible,
        verticalPageIndicator to verticalIndicatorEligible,
    ).forEach { (indicator, eligible) ->
        if (eligible) {
            indicator.animate().cancel()
            indicator.isAutoHidden = false
            indicator.alpha = ENABLED_WIDGET_ALPHA
            indicator.visibility = View.VISIBLE
        }
    }
    mainHandler.postDelayed(
        hidePageIndicatorsRunnable,
        PAGE_INDICATOR_AUTO_HIDE_DELAY_MILLISECONDS,
    )
}

internal fun DikcizHomeActivity.showCachedPage(
    configuration: HomeConfiguration,
    selectedPage: HomePage,
    animateTransition: Boolean = true,
) {
    activeDialog?.dismiss()
    activeDialog = null
    settingsBackStack.clear()
    pendingHtmlContentFits.clear()
    if (!dragState.dragPageTurnInProgress) {
        // Page changed by something else: any drag ends
        // cancelled, layout unchanged (P2.3-T3a, DR-1).
        dismissWidgetEditActions()
        dragState.session.cancelAll(DragCancelReason.PageChanged)
        clearWidgetResizeState()
        dragState.activeWidgetMove?.let(::cancelWidgetMove)
        dragState.activeWidgetMove = null
        widgetContainer.dropPreviewCell = null
        widgetContainer.isGridGuideVisible = false
        clearPendingWidgetMove()
    }
    // Drag edge page turn (P2.3 review B1): the in-progress
    // drag owns this switch, so none of the teardown above
    // may run — cancelling the move/resize/pending state
    // here ended every cross-page drag at the first turn.
    // The dragged view is lifted/restored and the guide
    // re-asserted on the new canvas below, after the
    // canvas switch.
    val previousCanvas = widgetContainer
    val previousPage = configuration.pages.firstOrNull { page ->
        cachedPageCanvases[page.id] === previousCanvas
    }
    val pageCanvas = cachedPageCanvases[selectedPage.id]
        ?: createCachedPageCanvas(configuration, selectedPage)
    val previousTranslationX = previousCanvas.translationX
    val previousTranslationY = previousCanvas.translationY
    val destinationWasVisible = pageCanvas.visibility == View.VISIBLE
    val destinationTranslationX = pageCanvas.translationX
    val destinationTranslationY = pageCanvas.translationY
    val animateTransition = animateTransition &&
        previousCanvas !== pageCanvas && previousPage != null &&
        previousCanvas.width > 0
    cachedPageCanvases.values.forEach { canvas ->
        canvas.animate().cancel()
        canvas.translationX = 0f
        canvas.translationY = 0f
        canvas.visibility = if (canvas === pageCanvas || (animateTransition && canvas === previousCanvas)) {
            View.VISIBLE
        } else {
            View.INVISIBLE
        }
    }
    widgetContainer = pageCanvas
    if (animateTransition && previousPage != null) {
        val horizontal = previousPage.position.column != selectedPage.position.column
        val direction = if (horizontal) {
            (selectedPage.position.column - previousPage.position.column).compareTo(0)
        } else {
            (selectedPage.position.row - previousPage.position.row).compareTo(0)
        }
        val offsetX = if (horizontal) direction * pageCanvasHost.width.toFloat() else 0f
        val offsetY = if (horizontal) 0f else direction * pageCanvasHost.height.toFloat()
        previousCanvas.visibility = View.VISIBLE
        previousCanvas.translationX = previousTranslationX
        previousCanvas.translationY = previousTranslationY
        pageCanvas.translationX = if (destinationWasVisible) destinationTranslationX else offsetX
        pageCanvas.translationY = if (destinationWasVisible) destinationTranslationY else offsetY
        pageCanvas.animate()
            .translationX(0f).translationY(0f)
            .setDuration(PAGE_TRANSITION_DURATION_MILLISECONDS)
            .setInterpolator(DecelerateInterpolator())
            .start()
        previousCanvas.animate()
            .translationX(-offsetX).translationY(-offsetY)
            .setDuration(PAGE_TRANSITION_DURATION_MILLISECONDS)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (widgetContainer !== previousCanvas) previousCanvas.visibility = View.INVISIBLE
                previousCanvas.translationX = 0f
                previousCanvas.translationY = 0f
            }
            .start()
    }
    providerAutomationViews.clear()
    cachedPageAutomationViews.values.forEach { views ->
        views.keys.forEach(automationViews::remove)
    }
    cachedPageAutomationViews[selectedPage.id]?.let(automationViews::putAll)
    if (dragState.dragPageTurnInProgress) {
        // Re-assert drag visuals on the destination canvas
        // (P2.3 review B1): the dragged view moves to the
        // root overlay (or back home when the turn returns
        // to its source page), and the grid guide/drop
        // preview carry over instead of resetting.
        dragState.activeWidgetMove?.let { activeMove ->
            if (selectedPage.id == dragState.homeMoveSourcePageID) {
                restoreDraggedViewHome(activeMove)
                activeMove.widgetView.translationX =
                    activeMove.initialTranslationX +
                    activeMove.lastRawX - activeMove.initialRawX
                activeMove.widgetView.translationY =
                    activeMove.initialTranslationY +
                    activeMove.lastRawY - activeMove.initialRawY
                registerAutomationView(
                    widgetSemanticID(activeMove.widgetID),
                    activeMove.widgetView,
                )
            } else {
                liftDraggedViewToOverlay(activeMove)
            }
            widgetContainer.isGridGuideVisible = true
            widgetContainer.dropPreviewCell = activeMove.targetCell
        }
        if (dragState.externalDrag != null) {
            widgetContainer.isGridGuideVisible = true
        }
    }
    refreshCachedHtmlWidgets(selectedPage, pageCanvas)
    // Page switch: rebind suggestions at current capacity/
    // enabled state and re-register automation views +
    // masking bounds for the destination page only; the
    // previous page's nodes must not stay tappable.
    bindSuggestionsWidgets()
    bindCategoriesWidgets()
    configurePageIndicators(configuration, selectedPage)
    registerAutomationView(SEMANTIC_ID_PAGE_CANVAS, widgetContainer)
    setEditingControlsEnabled(!isSafeMode && !lastGoodFallbackActive)
    pageScrollView.scrollTo(SCROLL_X_ORIGIN, SCROLL_Y_ORIGIN)
    configureLauncherControl()
    publishAutomationUIRendered()
}

internal fun DikcizHomeActivity.showWidgetEditActions(requestedWidget: HomeWidget, widgetView: View) {
    // P2.3-T3b: hold+release on a widget opens the resize
    // frame with its toolbar (Style/Edit/Lock/Remove),
    // replacing the edit sheet. Blocked states notice
    // instead of staying silent (T5); quarantined widgets
    // get no frame (DR-5).
    val widget = homeConfiguration?.selectedPage()?.findWidget(requestedWidget.id) ?: return
    if (widget is QuarantinedHomeWidget) {
        showQuarantineItemDetails(widget)
        return
    }
    dragBlockedState(widget)?.let { blocked ->
        showDragBlockedNotice(blocked, widget)
        return
    }
    if (selectedPageOrWidgetIsLocked(widget.id)) {
        showDragBlockedNotice(BlockedState.PageLocked, widget)
        return
    }
    dragState.activeWidgetResize?.let { activeResize ->
        if (activeResize.widgetID != widget.id) {
            finishWidgetResize(activeResize)
        }
    }
    clearPendingWidgetMove()
    dismissWidgetEditActions()
    beginWidgetResize(widget, widgetView)
    showResizeFrameOverlay(widget, widgetView)
    val actionsView = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        orientation = LinearLayout.HORIZONTAL
        setPadding(standardPadding(), standardPadding(), standardPadding(), standardPadding())
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = densityPixels(WIDGET_EDIT_CORNER_RADIUS_DP).toFloat()
            setColor(DikcizUiStyle.BACKGROUND)
        }
        addView(createWidgetEditButtons(widget, widgetView))
    }
    val actionsPopup = PopupWindow(
        actionsView,
        LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
        true,
    ).apply {
        isOutsideTouchable = true
    }
    actionsPopup.setOnDismissListener {
        clearDismissedWidgetEdit(actionsPopup, widget.id)
    }
    dragState.activeWidgetEdit = ActiveWidgetEdit(widget.id, widgetView, actionsView, actionsPopup)
    val popupPlacement = showWidgetEditActionsPopup(actionsPopup, actionsView, widgetView)
    dikcizLogger.debug(
        EVENT_WIDGET_EDIT_ACTIONS_SHOWN,
        mapOf(
            FIELD_POPUP_PLACEMENT to popupPlacement,
            FIELD_WIDGET_ID to widget.id,
        ),
    )
    publishAutomationUIRendered()
}

internal fun DikcizHomeActivity.showWidgetEditActionsPopup(
    actionsPopup: PopupWindow,
    actionsView: View,
    widgetView: View,
): String {
    actionsView.measure(
        View.MeasureSpec.makeMeasureSpec(pageScrollView.width, View.MeasureSpec.AT_MOST),
        View.MeasureSpec.makeMeasureSpec(pageScrollView.height, View.MeasureSpec.AT_MOST),
    )
    val pageBounds = Rect()
    val widgetBounds = Rect()
    pageScrollView.getGlobalVisibleRect(pageBounds)
    widgetView.getGlobalVisibleRect(widgetBounds)
    if (widgetBounds.bottom + actionsView.measuredHeight <= pageBounds.bottom) {
        actionsPopup.showAsDropDown(widgetView)
        return POPUP_PLACEMENT_BELOW
    }
    actionsPopup.showAsDropDown(
        widgetView,
        NO_PADDING,
        -widgetView.height - actionsView.measuredHeight,
    )
    return POPUP_PLACEMENT_ABOVE
}

internal fun DikcizHomeActivity.showHtmlWidgetActions(pageID: String, widgetID: String) {
    val page = homeConfiguration?.selectedPage() ?: return
    val widget = page.findWidget(widgetID) as? HtmlHomeWidget ?: return
    if (page.id != pageID || selectedPageOrWidgetIsLocked(widget.id)) return
    val frame = automationViews[widgetSemanticID(widget.id)] ?: return
    showWidgetEditActions(widget, frame)
}

internal fun DikcizHomeActivity.showAppGroupContents(widget: AppGroupHomeWidget) {
    val configuration = homeConfiguration ?: return
    val page = configuration.selectedPage() ?: return
    val semanticID = appGroupSemanticID(widget.id)
    val tile = cachedPageAutomationViews[page.id]?.get(semanticID) as? AppGroupTile ?: return
    // Hidden members leave the group dialog like the preview;
    // showing them here leaked them to snapshot/screenshot
    // actors and contradicted the preview count.
    val hidden = hiddenPackages()
    val visibleMembers = tile.applications.filter {
        it.component.packageName !in hidden
    }
    // Group internal order (0.71.0): auto-sort pins,
    // frecency + prediction, hysteresis-stable; same
    // order as the tile preview.
    val applications = orderedGroupMembers(widget, visibleMembers)
    val visibleArea = Rect().also(pageCanvasHost::getWindowVisibleDisplayFrame)
    val margin = densityPixels(APP_GROUP_PANEL_MARGIN_DP)
    visibleArea.inset(margin, margin)
    if (visibleArea.isEmpty) return
    val memberSpace = densityPixels(
        appGroupMemberSizeDp(widget) + 2 * APP_GROUP_MEMBER_GAP_DP,
    )
    val maxColumns = ((visibleArea.width() - 2 * standardPadding()) / memberSpace).coerceAtLeast(1)
    // Unified options.columns overrides the square-ish
    // auto layout, still bounded by the visible width.
    val columns = (widget.columns
        ?: ceil(sqrt(applications.size.toDouble())).toInt())
        .coerceIn(1, maxColumns)
    val desiredWidth = (columns * memberSpace + 2 * standardPadding())
        .coerceAtLeast(densityPixels(APP_GROUP_PANEL_MINIMUM_WIDTH_DP))
        .coerceAtMost(visibleArea.width())
    lateinit var dialog: AlertDialog
    val drag = if (page.locked || widget.locked || isSafeMode) {
        null
    } else {
        DikcizAppGroupMemberDrag(
            host = findViewById(R.id.dikciz_home_root),
            dialog = { dialog },
            showGrid = { visible -> widgetContainer.isGridGuideVisible = visible },
            canDrop = { x, y -> appGroupDropCell(page.id, x, y) != null },
            onDragSessionBegin = {
                beginDragSession(DragOwner.GROUP_MEMBER, widget.id)
            },
            onDragSessionEnd = { endDragSession() },
        )
    }
    val contents = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(standardPadding(), standardPadding(), standardPadding(), standardPadding())
        if (applications.isEmpty()) {
            addView(createPanelSubtitle(getString(R.string.dikciz_app_group_unavailable)))
            return@apply
        }
        applications.chunked(columns).forEach { row ->
            addView(LinearLayout(this@showAppGroupContents).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                row.forEach { application ->
                    addView(
                        createAppGroupMember(page.id, widget, application, drag) { dialog.dismiss() },
                    )
                }
            })
        }
    }
    dialog = panelDialogBuilder()
        .setTitle(widget.title)
        .setView(DikcizGroupPanelScrollView(this).apply { addView(contents) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .setPositiveButton(R.string.dikciz_widget_edit) { _, _ -> showEditAppGroupDialog(widget) }
        .create()
    dialog.window?.setWindowAnimations(0)
    dialog.setCanceledOnTouchOutside(true)
    showActiveDialog(
        dialog,
        onShown = {
            positionAppGroupPanel(dialog, tile, visibleArea, desiredWidth)
            registerAutomationView(semanticID, contents)
        },
        onDismiss = {
            drag?.clearPreview()
            automationViews.keys.removeAll { it.startsWith("$semanticID$SEMANTIC_APP_GROUP_MEMBER_SEPARATOR") }
            if (automationViews[semanticID] === contents) registerAutomationView(semanticID, tile)
        },
    )
}

internal fun DikcizHomeActivity.showAppGroupMemberMenu(
    pageID: String,
    widget: AppGroupHomeWidget,
    application: DikcizLaunchableApp,
) {
    // P2.2: unified popup (Move to page chip + Remove toggle).
    showAppMenu(
        application,
        AppSurface.GROUP_MEMBER,
        pageId = pageID,
        widgetId = widget.id,
        isWidgetLocked = widget.locked,
        onRemove = {
            val storedComponent = widget.components.firstOrNull {
                ComponentName.unflattenFromString(it) == application.component
            }
            storedComponent?.let {
                confirmAppGroupMemberRemoval(widget, application.label, it)
            }
        },
        onMoveToPage = {
            moveAppGroupMemberToPage(pageID, widget.id, application, cell = null)
        },
    )
}

internal fun DikcizHomeActivity.computeActiveDialogReferencesHidden(): Boolean {
    val dialog = activeDialog?.takeIf { it.isShowing } ?: return false
    val hidden = hiddenPackages()
    if (hidden.isEmpty()) return false
    if (activeDialogHiddenPackage in hidden) return true
    val decor = dialog.window?.decorView ?: return false
    val needles = hidden.toList() +
        launchableApps()
            .filter { it.component.packageName in hidden }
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
    collect(decor)
    return dikcizTextReferencesHidden(texts, needles)
}

/** Refresh the cached whole-dialog flag; returns it. */
internal fun DikcizHomeActivity.refreshActiveDialogReferencesHidden(): Boolean {
    activeDialogReferencesHidden = computeActiveDialogReferencesHidden()
    return activeDialogReferencesHidden
}

/**
 * Whether a semantic node names a hidden app, by ID or by the
 * view's own text. Semantic IDs embed components for drawer,
 * group members, chrome app shortcuts and command entries, so
 * a package substring check covers them; text matching covers
 * dialogs and the hidden-apps settings list. Label collisions
 * over-redact, which is the safe direction. Every node inside
 * a hidden-referencing dialog counts, whatever its own label:
 * app-action buttons are generic ("Uninstall", "Confirm")
 * with generic semantic IDs.
 */

internal fun DikcizHomeActivity.requireSettingsOwner(
    command: DikcizAutomationCommand,
    what: String,
) {
    if (command.actor?.effective?.isOwner != true) {
        throw DikcizAutomationRequestException(
            DikcizActorPipeline.ERROR_DENIED,
            "$what is owner-only",
        )
    }
}

internal fun DikcizHomeActivity.clearSettingsAutomationViews() {
    automationViews.keys
        .filter { semanticID -> semanticID.startsWith(SEMANTIC_SETTINGS_PREFIX) }
        .forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.clearAutomationSettingsAccessViews() {
    automationViews.keys
        .filter { semanticID -> semanticID.startsWith(SEMANTIC_SETTINGS_AUTOMATION_ACCESS_PREFIX) }
        .forEach(automationViews::remove)
}

internal fun DikcizHomeActivity.showPageMenu(page: HomePage) {
    dikcizLogger.debug(
        EVENT_PAGE_MENU_OPENED,
        mapOf(
            FIELD_SELECTED_PAGE_ID to page.id,
            FIELD_WIDGET_COUNT to page.widgets.size,
        ),
    )
    val actions = pageMenuActions(page)
    lateinit var dialog: AlertDialog
    val actionButtons = mutableMapOf<PageMenuAction, Button>()
    val actionList = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        PageMenuSection.entries.forEach { section ->
            val sectionActions = actions.filter { action -> action.section == section }
            if (sectionActions.isEmpty()) {
                return@forEach
            }
            addView(createSettingsSectionHeading(getString(section.labelResourceID)))
            var moveRow: LinearLayout? = null
            sectionActions.forEachIndexed { index, action ->
                val button = Button(this@showPageMenu).apply {
                    text = getString(action.labelResourceID)
                    contentDescription = text
                    isAllCaps = false
                    isEnabled = pageMenuActionEnabled(page, action)
                    setOnClickListener {
                        if (!pageMenuActionEnabled(page, action)) {
                            return@setOnClickListener
                        }
                        dialog.dismiss()
                        performPageMenuAction(page, action)
                    }
                }
                actionButtons[action] = button
                if (action.moveDirection != null) {
                    if (index % 2 == 0) {
                        moveRow = LinearLayout(this@showPageMenu).also { addView(it) }
                    }
                    moveRow?.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                } else {
                    addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                }
            }
        }
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(getString(R.string.dikciz_page_menu_title, page.title, page.pageAddress()))
        .setView(ScrollView(this).apply { addView(actionList) })
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    showActiveDialog(
        dialog,
        onShown = {
            actionButtons.forEach { (action, button) ->
                registerAutomationView(pageMenuActionSemanticID(page.id, action), button)
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
                registerAutomationView(pageMenuCloseSemanticID(page.id), closeButton)
            }
        },
        onDismiss = this@showPageMenu::clearPageMenuAutomationViews,
    )
}

internal fun DikcizHomeActivity.showWidgetAppearanceDialog(widget: HomeWidget) {
    val target = AppearanceEditorTarget(
        semanticID = "widget:${widget.id}",
        scope = APPEARANCE_SCOPE_WIDGET,
        widgetID = widget.id,
    )
    showAppearanceDialog(
        target = target,
        title = getString(R.string.dikciz_appearance_widget_title, widget.title),
        initialStyle = widget.style ?: DikcizStyle(),
        onReset = {
            updateSelectedPage { page ->
                page.replaceWidget(widget.id) { current -> current.withStyle(null) }
            }
        },
        onSave = { style ->
            updateSelectedPage { page ->
                page.replaceWidget(widget.id) { current -> current.withStyle(style) }
            }
        },
    )
}

internal fun DikcizHomeActivity.showDefaultAppearanceDialog(scope: AppearanceDefaultScope, settingsBack: SettingsBack = SettingsBack.Clear) {
    val configuration = homeConfiguration ?: return
    val target = AppearanceEditorTarget(
        semanticID = "defaults:${scope.semanticID}",
        scope = "default_${scope.semanticID}",
    )
    showAppearanceDialog(
        target = target,
        title = getString(scope.titleResourceID),
        initialStyle = configuration.styleDefaults.styleFor(scope),
        onReset = {
            updateConfiguration { current ->
                current.copy(
                    styleDefaults = current.styleDefaults.withStyle(
                        scope,
                        DikcizStyle(),
                    ),
                )
            }
        },
        onSave = { style ->
            updateConfiguration { current ->
                current.copy(styleDefaults = current.styleDefaults.withStyle(scope, style))
            }
        },
        settingsBack = settingsBack,
    )
}

internal fun DikcizHomeActivity.showAppearanceDialog(
    target: AppearanceEditorTarget,
    title: String,
    initialStyle: DikcizStyle,
    onReset: () -> Boolean,
    onSave: (DikcizStyle) -> Boolean,
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val editor = DikcizStyleEditor(
        context = this,
        fontDirectory = File(
            homeConfigStore.configurationFile.parentFile,
            DikcizStyleCodec.FONT_DIRECTORY_NAME,
        ),
        typefaceForPreview = dikcizStyleRenderer::typefaceForPreview,
        style = initialStyle,
        standardPaddingPixels = standardPadding(),
    )
    val dialog = DikcizDialogs.builder(this)
        .setTitle(title)
        .setView(editor.view)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setNeutralButton(R.string.dikciz_appearance_reset, null)
        .setPositiveButton(R.string.dikciz_dialog_save, null)
        .create()
    dialog.setOnShowListener {
        editor.registerControls { control, view ->
            registerAutomationView(appearanceControlSemanticID(target, control), view)
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).apply {
            registerAutomationView(
                appearanceDialogActionSemanticID(target, SEMANTIC_APPEARANCE_RESET),
                this,
            )
            setOnClickListener {
                val saved = withSettingsBackPreserved { onReset() }
                if (!saved) {
                    return@setOnClickListener
                }
                dikcizLogger.info(EVENT_APPEARANCE_RESET, target.logFields())
                if (settingsBack is SettingsBack.To) {
                    popSettingsBack()
                } else {
                    dialog.dismiss()
                }
            }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            registerAutomationView(
                appearanceDialogActionSemanticID(target, SEMANTIC_APPEARANCE_SAVE),
                this,
            )
            setOnClickListener {
                val style = try {
                    editor.readStyle()
                } catch (exception: DikcizStyleEditorInputException) {
                    dikcizLogger.warn(
                        EVENT_APPEARANCE_SAVE_REJECTED,
                        target.logFields() + (FIELD_ERROR_CLASS to exception::class.java.simpleName),
                    )
                    return@setOnClickListener
                }
                val saved = withSettingsBackPreserved { onSave(style) }
                if (!saved) {
                    return@setOnClickListener
                }
                dikcizLogger.info(EVENT_APPEARANCE_SAVED, target.logFields())
                if (settingsBack is SettingsBack.To) {
                    popSettingsBack()
                } else {
                    dialog.dismiss()
                }
            }
        }
        publishAutomationUIRendered()
    }
    dikcizLogger.info(EVENT_APPEARANCE_EDITOR_OPENED, target.logFields())
    showActiveDialog(dialog, settingsBack = settingsBack) {
        clearAppearanceAutomationViews()
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.showWidgetLocksDialog(page: HomePage) {
    val widgetLockInputs = linkedMapOf<String, SwitchCompat>()
    val list = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
    }
    page.widgets.forEach { widget ->
        val input = SwitchCompat(this).apply {
            isChecked = widget.locked
            text = widgetReferenceLabel(page, widget)
            contentDescription = this@showWidgetLocksDialog.getString(
                R.string.dikciz_widget_lock_input_description,
                widget.title,
            )
        }
        widgetLockInputs[widget.id] = input
        list.addView(input)
    }
    val scroll = ScrollView(this).apply { addView(list) }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_widget_locks_title)
        .setView(scroll)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.dikciz_dialog_save, null)
        .create()
    showActiveDialog(
        dialog,
        onShown = {
            widgetLockInputs.forEach { (widgetID, input) ->
                registerAutomationView(widgetLocksInputSemanticID(page.id, widgetID), input)
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
                registerAutomationView(widgetLocksSaveSemanticID(page.id), this)
                setOnClickListener {
                    saveWidgetLocks(
                        page.id,
                        widgetLockInputs.mapValues { (_, input) -> input.isChecked },
                    )
                    dialog.dismiss()
                }
            }
        },
        onDismiss = this@showWidgetLocksDialog::clearWidgetLocksAutomationViews,
    )
}

internal fun DikcizHomeActivity.showCommandSheet(page: HomePage) {
    val searchInput = EditText(this).apply {
        hint = getString(R.string.dikciz_command_sheet_search)
        contentDescription = getString(R.string.dikciz_command_sheet_search)
    }
    registerAutomationView(commandSheetSearchSemanticID(), searchInput)
    val entryContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(searchInput)
        addView(ScrollView(this@showCommandSheet).apply {
            addView(entryContainer)
        })
    }
    val entries = commandSheetEntries(page)
    lateinit var dialog: AlertDialog
    fun selectEntry(entry: CommandSheetEntry) {
        dialog.dismiss()
        when (entry) {
            is ManagePageCommand -> showPageMenu(entry.page)
            SettingsCommand -> showSettingsDialog()
            is SelectPageCommand -> selectPage(entry.page.id)
            is LaunchableAppCommand -> {
                // P2.2: tap launches directly; long-press (below)
                // opens the anchored app popup.
                if (entry.application.userSerialNumber !=
                    AppTargetKey.PERSONAL_USER_SERIAL
                ) {
                    // N4: result-checked + frecency recording.
                    launchWorkAppFromUI(
                        entry.application.targetKey(),
                        entry.application.label,
                        DikcizLaunchSource.Home,
                    )
                } else {
                    launchExplicitComponent(entry.application.component)
                }
            }
        }
    }
    fun renderEntries(query: String) {
        val matchingEntries = entries.filter { it.matches(query) }
        clearCommandSheetEntryAutomationViews()
        entryContainer.removeAllViews()
        if (matchingEntries.isEmpty()) {
            entryContainer.addView(TextView(this).apply {
                text = getString(R.string.dikciz_command_sheet_no_results)
                setTextColor(getColor(R.color.dikciz_muted_foreground))
            })
        } else {
            matchingEntries.forEach { entry ->
                val label = entry.label(this@showCommandSheet)
                entryContainer.addView(Button(this).apply {
                    text = label
                    contentDescription = label
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    isAllCaps = false
                    entry.icon?.let { icon ->
                        setCompoundDrawablesRelative(
                            boundedCommandSheetIcon(icon),
                            null,
                            null,
                            null,
                        )
                        compoundDrawablePadding = densityPixels(COMMAND_SHEET_APP_ICON_GAP_DP)
                    }
                    setOnClickListener { selectEntry(entry) }
                    if (entry is LaunchableAppCommand) {
                        setOnLongClickListener {
                            // Capture row bounds, then dismiss:
                            // anchoring the popup to a view in
                            // the dismissed dialog would use a
                            // dead window token. No anchorView
                            // falls back to the decor view.
                            val location = IntArray(2)
                            getLocationOnScreen(location)
                            val bounds = AppAnchorBounds(
                                left = location[0].toFloat(),
                                top = location[1].toFloat(),
                                right = (location[0] + width).toFloat(),
                                bottom = (location[1] + height).toFloat(),
                            )
                            dialog.dismiss()
                            showAppMenu(
                                entry.application,
                                AppSurface.DRAWER_ROW,
                                anchorBounds = bounds,
                                pageId = page.id,
                            )
                            true
                        }
                    }
                    registerAutomationView(commandSheetEntrySemanticID(entry), this)
                })
            }
        }
        dikcizLogger.debug(
            EVENT_COMMAND_SHEET_FILTERED,
            mapOf(FIELD_RESULT_COUNT to matchingEntries.size),
        )
        publishAutomationUIRendered()
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_command_sheet_title)
        .setView(form)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    searchInput.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(value: CharSequence?, start: Int, count: Int, after: Int) = Unit

        override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) {
            renderEntries(value?.toString().orEmpty())
        }

        override fun afterTextChanged(value: Editable?) = Unit
    })
    renderEntries(EMPTY_QUERY)
    dikcizLogger.info(
        EVENT_COMMAND_SHEET_OPENED,
        mapOf(FIELD_ENTRY_COUNT to entries.size),
    )
    showActiveDialog(dialog) {
        clearCommandSheetAutomationViews()
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.showDockEditSheet(index: Int) {
    val configuration = homeConfiguration ?: return
    val shortcuts = configuration.chrome.chromeShortcuts
    val options = mutableListOf<String>()
    val actions = mutableListOf<() -> Unit>()
    DikcizDockToggle.entries.forEach { toggle ->
        options += "Add toggle: ${toggle.label}"
        actions += {
            saveChromeShortcuts(
                (shortcuts + DikcizChromeShortcut.toggle(toggle))
                    .take(DikcizChromeConfiguration.MAXIMUM_CHROME_SHORTCUTS),
            )
        }
    }
    DikcizChromeAction.entries.forEach { action ->
        options += "Add action: ${action.persistedValue}"
        actions += {
            saveChromeShortcuts(
                (shortcuts + DikcizChromeShortcut.action(action))
                    .take(DikcizChromeConfiguration.MAXIMUM_CHROME_SHORTCUTS),
            )
        }
    }
    if (index > 0) {
        options += "Move slot left"
        actions += {
            saveChromeShortcuts(shortcuts.toMutableList().apply {
                val item = removeAt(index); add(index - 1, item)
            })
        }
    }
    if (index < shortcuts.lastIndex) {
        options += "Move slot right"
        actions += {
            saveChromeShortcuts(shortcuts.toMutableList().apply {
                val item = removeAt(index); add(index + 1, item)
            })
        }
    }
    options += "Remove this slot"
    actions += {
        saveChromeShortcuts(shortcuts.filterIndexed { i, _ -> i != index })
    }
    AlertDialog.Builder(this)
        .setTitle("Edit dock")
        .setItems(options.toTypedArray()) { _, which -> actions[which]() }
        .setNegativeButton("Cancel", null)
        .show()
}

/** Long-press menu: accessible alternative to dragging. */
internal fun DikcizHomeActivity.showCategoryEntryMenu(entry: DikcizCategoryTileEntry) {
    val configuration = homeConfiguration ?: return
    val categories = DikcizCategories.effective(configuration)
    val labels = mutableListOf<String>()
    val actions = mutableListOf<() -> Unit>()
    for (category in categories) {
        if (category.id == entry.sourceCategoryId) continue
        val alreadyMember =
            entry.packageName in category.packages
        if (alreadyMember && entry.sourceCategoryId == null) {
            continue
        }
        labels += getString(
            if (entry.sourceCategoryId != null) {
                R.string.dikciz_categories_move_to
            } else {
                R.string.dikciz_categories_add_to
            },
            category.title,
        )
        actions += { moveCategoryEntry(entry, category.id) }
    }
    if (entry.sourceCategoryId != null) {
        val source = categories.firstOrNull {
            it.id == entry.sourceCategoryId
        }
        labels += getString(
            R.string.dikciz_categories_remove_from,
            source?.title ?: entry.sourceCategoryId,
        )
        actions += { moveCategoryEntry(entry, null) }
    }
    if (!entry.ungrouped &&
        categories.any { entry.packageName in it.packages }
    ) {
        labels += getString(R.string.dikciz_categories_ungroup)
        actions += {
            moveCategoryEntry(
                entry.copy(sourceCategoryId = null),
                null,
            )
        }
    }
    if (labels.isEmpty()) return
    showActiveDialog(
        panelDialogBuilder()
            .setTitle(entry.label)
            .setItems(labels.toTypedArray()) { _, which ->
                actions[which]()
            }
            .setNegativeButton(R.string.dikciz_dialog_cancel, null)
            .create(),
    )
}

internal fun DikcizHomeActivity.panelDialogBuilder(): AlertDialog.Builder {
    return DikcizDialogs.builder(this)
}

internal fun DikcizHomeActivity.createSettingsSectionHeading(title: String): TextView {
    return TextView(this).apply {
        text = title
        contentDescription = title
        setTextColor(getColor(R.color.dikciz_muted_foreground))
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        textSize = PANEL_ROUTE_TEXT_SIZE_SP
        setPadding(
            NO_PADDING,
            densityPixels(SETTINGS_HEADING_TOP_PADDING_DP),
            NO_PADDING,
            densityPixels(SETTINGS_HEADING_BOTTOM_PADDING_DP),
        )
        ViewCompat.setAccessibilityHeading(this, true)
    }
}

/**
 * One settings navigation row: title, optional status/subtitle
 * line, and a chevron, on the panel-route surface. It stays a
 * plain [Button] so its semantic class and label are unchanged;
 * the caller registers its automation ID and click action.
 * [contentDescription] defaults to title plus subtitle.
 */

internal fun DikcizHomeActivity.createSettingsNavRow(
    title: String,
    subtitle: String? = null,
    contentDescription: String? = null,
    onSelected: () -> Unit,
): Button {
    return Button(this).apply {
        background = getDrawable(R.drawable.dikciz_panel_route)
        setTag(R.id.dikciz_preserve_background, true)
        compoundDrawablePadding = densityPixels(PANEL_ROUTE_ICON_GAP_DP)
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        isAllCaps = false
        minHeight = densityPixels(PANEL_ROUTE_HEIGHT_DP)
        minimumHeight = densityPixels(PANEL_ROUTE_HEIGHT_DP)
        setCompoundDrawablesRelativeWithIntrinsicBounds(
            NO_DRAWABLE,
            NO_DRAWABLE,
            R.drawable.dikciz_icon_chevron,
            NO_DRAWABLE,
        )
        setPadding(
            densityPixels(PANEL_ROUTE_HORIZONTAL_PADDING_DP),
            densityPixels(SETTINGS_NAV_ROW_VERTICAL_PADDING_DP),
            densityPixels(PANEL_ROUTE_HORIZONTAL_PADDING_DP),
            densityPixels(SETTINGS_NAV_ROW_VERTICAL_PADDING_DP),
        )
        setTextColor(getColor(R.color.dikciz_foreground))
        text = if (subtitle.isNullOrBlank()) {
            title
        } else {
            SpannableString("$title\n$subtitle").apply {
                setSpan(
                    RelativeSizeSpan(SETTINGS_NAV_SUBTITLE_SCALE),
                    title.length + 1,
                    length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
                setSpan(
                    ForegroundColorSpan(
                        getColor(R.color.dikciz_muted_foreground),
                    ),
                    title.length + 1,
                    length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }
        textSize = PANEL_ROUTE_TEXT_SIZE_SP
        this.contentDescription = contentDescription
            ?: listOfNotNull(title, subtitle).joinToString(". ")
        setOnClickListener { onSelected() }
    }
}

/**
 * One settings switch row (SURF-CFG): title switch plus
 * a muted subtitle that carries the downgrade note.
 * [onChanged] writes the same config field the MCP
 * command writes and returns whether the save landed;
 * a failed save reverts the switch and says so, never
 * leaving the UI claiming a value the config lacks.
 */
internal fun DikcizHomeActivity.createSettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    semanticID: String,
    onChanged: (Boolean) -> Boolean,
): LinearLayout {
    var reverting = false
    lateinit var switch: SwitchCompat
    switch = SwitchCompat(this).apply {
        text = title
        contentDescription = "$title. $subtitle"
        isChecked = checked
        setOnCheckedChangeListener { _, isChecked ->
            if (reverting) return@setOnCheckedChangeListener
            if (!onChanged(isChecked)) {
                reverting = true
                switch.isChecked = !isChecked
                reverting = false
                Toast.makeText(
                    this@createSettingsSwitchRow,
                    R.string.dikciz_settings_switch_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    registerAutomationView(semanticID, switch)
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(switch)
        addView(TextView(this@createSettingsSwitchRow).apply {
            text = subtitle
            contentDescription = subtitle
            setTextColor(getColor(R.color.dikciz_muted_foreground))
        })
    }
}

internal fun DikcizHomeActivity.showLauncherControlSheet() {
    val page = homeConfiguration?.selectedPage() ?: return
    lateinit var dialog: AlertDialog
    val actionButtons = mutableMapOf<DikcizLauncherControlAction, Button>()
    val actionList = createPanelColumn().apply {
        // The sheet is where the selected page gets named. The home screen itself
        // carries page position through the indicator rails, not through a label.
        addView(
            createPanelSubtitle(
                getString(R.string.dikciz_page_menu_title, page.title, page.pageAddress()),
            ),
        )
        // Version is a label, not a button: it was a disabled
        // neutral button, which read as a tappable action.
        addView(
            TextView(this@showLauncherControlSheet).apply {
                text = "v" + BuildConfig.VERSION_NAME
                contentDescription = "Frecency version " + BuildConfig.VERSION_NAME
                setTextColor(getColor(R.color.dikciz_muted_foreground))
                registerAutomationView("launcher:controls:version", this)
            },
        )
        DikcizLauncherControlAction.entries.forEach { action ->
            val button = createPanelRouteButton(
                label = getString(action.labelResourceID),
                iconResourceID = action.iconResourceID,
                isDestructive = false,
            ) {
                dialog.dismiss()
                performLauncherControlAction(page, action)
            }
            actionButtons[action] = button
            addView(button, panelRouteLayoutParameters())
        }
    }
    dialog = panelDialogBuilder()
        .setTitle(R.string.dikciz_launcher_control_title)
        .setView(ScrollView(this).apply { addView(actionList) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    dikcizLogger.info(EVENT_LAUNCHER_CONTROL_OPENED, mapOf(FIELD_SELECTED_PAGE_ID to page.id))
    showActiveDialog(
        dialog,
        onShown = {
            actionButtons.forEach { (action, button) ->
                registerAutomationView(launcherControlActionSemanticID(action), button)
            }
            publishAutomationUIRendered()
        },
        onDismiss = {
            clearLauncherControlAutomationViews()
            publishAutomationUIRendered()
        },
    )
}

/**
 * Opens the page jump list. Pages are addressed by their `1H1V` coordinate everywhere
 * else in the product, so the name a page carries needs one place where it is the way
 * in. Matching accepts either half of the printed entry, the name or the address.
 */

internal fun DikcizHomeActivity.showPageSearchSheet() {
    val configuration = homeConfiguration ?: return
    val emptyNotice = createPanelSubtitle(getString(R.string.dikciz_page_search_empty))
    val queryInput = EditText(this).apply {
        hint = getString(R.string.dikciz_page_search_query)
        contentDescription = getString(R.string.dikciz_page_search_query)
    }
    val resultContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(queryInput)
        addView(ScrollView(this@showPageSearchSheet).apply { addView(resultContainer) })
    }
    lateinit var dialog: AlertDialog
    fun renderResults(query: String) {
        clearPageSearchAutomationViews()
        registerAutomationView(SEMANTIC_PAGE_SEARCH_QUERY, queryInput)
        resultContainer.removeAllViews()
        val matchingPages = homeConfiguration?.pages.orEmpty().filter { page ->
            pageMatchesSearch(page, query)
        }
        if (matchingPages.isEmpty()) {
            resultContainer.addView(emptyNotice)
            registerAutomationView(SEMANTIC_PAGE_SEARCH_EMPTY, emptyNotice)
            return
        }
        matchingPages.forEach { page ->
            val button = createPanelRouteButton(
                label = getString(
                    R.string.dikciz_page_search_entry,
                    page.title,
                    page.pageAddress(),
                ),
                iconResourceID = R.drawable.dikciz_icon_route_page,
                isDestructive = false,
            ) {
                dialog.dismiss()
                selectPage(page.id)
            }
            resultContainer.addView(button, panelRouteLayoutParameters())
            registerAutomationView(pageSearchEntrySemanticID(page.id), button)
        }
    }
    dialog = panelDialogBuilder()
        .setTitle(R.string.dikciz_page_search_title)
        .setView(form)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    queryInput.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(value: CharSequence?, start: Int, count: Int, after: Int) = Unit

        override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) {
            renderResults(value?.toString().orEmpty())
            publishAutomationUIRendered()
        }

        override fun afterTextChanged(value: Editable?) = Unit
    })
    dikcizLogger.info(
        EVENT_PAGE_SEARCH_OPENED,
        mapOf(FIELD_PAGE_COUNT to configuration.pages.size),
    )
    showActiveDialog(
        dialog,
        onShown = { renderResults(EMPTY_QUERY) },
        onDismiss = {
            clearPageSearchAutomationViews()
            publishAutomationUIRendered()
        },
    )
}

/**
 * Retired 13-row dialog (P2.2): delegator kept so MCP command
 * handlers and existing callers route through the unified
 * anchored popup with zero command breakage.
 */
internal fun DikcizHomeActivity.showAppDrawerActions(
    application: DikcizLaunchableApp,
    onEditWidget: (() -> Unit)? = null,
) {
    showAppMenu(
        application,
        if (onEditWidget != null) {
            AppSurface.SUGGESTIONS_OR_FREQUENT
        } else {
            AppSurface.DRAWER_ROW
        },
        onEdit = onEditWidget,
    )
}

internal fun DikcizHomeActivity.showShortcutTilePicker(
    application: DikcizLaunchableApp,
) {
    val packageName = application.component.packageName
    val launcherApps = getSystemService(
        android.content.pm.LauncherApps::class.java,
    )
    val shortcuts = if (launcherApps == null ||
        !launcherApps.hasShortcutHostPermission()
    ) {
        emptyList()
    } else {
        val query = android.content.pm.LauncherApps
            .ShortcutQuery()
            .setPackage(packageName)
            .setQueryFlags(
                android.content.pm.LauncherApps.ShortcutQuery
                    .FLAG_MATCH_DYNAMIC or
                    android.content.pm.LauncherApps
                        .ShortcutQuery.FLAG_MATCH_MANIFEST or
                    android.content.pm.LauncherApps
                        .ShortcutQuery.FLAG_MATCH_PINNED,
            )
        val handle = AppShortcutFetcher.userHandleFor(
            this, application.targetKey(),
        )
        if (handle == null) {
            emptyList()
        } else {
            runCatching {
                launcherApps.getShortcuts(query, handle).orEmpty()
            }.getOrDefault(emptyList())
        }
            .filter { it.isEnabled }
            .sortedBy { it.rank }
    }
    val column = createPanelColumn().apply {
        if (shortcuts.isEmpty()) {
            addView(
                createPanelSubtitle(
                    getString(R.string.dikciz_no_app_shortcuts),
                ),
            )
        }
        shortcuts.forEach { shortcut ->
            val label = shortcut.shortLabel?.toString()
                ?.take(80)?.ifBlank { null }
                ?: shortcut.longLabel?.toString()?.take(80)
                ?: shortcut.id
            addView(
                createPanelRouteButton(
                    label = label,
                    iconResourceID = NO_DRAWABLE,
                    isDestructive = false,
                ) {
                    addShortcutTile(application, shortcut.id, label)
                },
                panelRouteLayoutParameters(),
            )
        }
    }
    val dialog = panelDialogBuilder()
        .setTitle(
            getString(
                R.string.dikciz_shortcut_tile_title,
                application.label,
            ),
        )
        .setView(ScrollView(this).apply { addView(column) })
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    showActiveDialog(
        dialog,
        hiddenPackage = packageName,
    ) { publishAutomationUIRendered() }
}

/** Archived apps + unused surfacing (Settings, 0.57.0). */
internal fun DikcizHomeActivity.showArchivedAppsDialog(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val configuration = homeConfiguration ?: return
    val archived = configuration.frecency.archived
    val launchable = launchableApps()
        .associateBy { it.component.packageName }
    val column = createPanelColumn().apply {
        if (archived.isEmpty()) {
            addView(
                createPanelSubtitle(
                    getString(R.string.dikciz_no_archived_apps),
                ),
            )
        }
        archived.forEachIndexed { index, entry ->
            val label = launchable[entry.packageName]?.label
                ?: entry.packageName
            addView(
                createPanelRouteButton(
                    label = getString(
                        R.string.dikciz_unarchive_named, label,
                    ),
                    iconResourceID = NO_DRAWABLE,
                    isDestructive = false,
                ) {
                    withSettingsBackPreserved {
                        val application =
                            launchable[entry.packageName]
                        if (application != null) {
                            setAppArchived(application, false)
                        } else {
                            updateConfiguration { current ->
                                current.copy(
                                    frecency =
                                        DikcizAppArchive
                                            .unarchive(
                                                current.frecency,
                                                entry.packageName,
                                            ),
                                )
                            }
                            configureLauncherControl()
                            refreshDock(userInitiated = true)
                                                }
                    }
                    showArchivedAppsDialog(
                        settingsBack = SettingsBack.Keep,
                    )
                }.also { button ->
                    registerAutomationView(
                        "settings:archivedApp:$index", button,
                    )
                },
                panelRouteLayoutParameters(),
            )
        }
        addView(
            createPanelSubtitle(
                getString(R.string.dikciz_unused_apps_hint),
            ),
        )
        val unusedView = createPanelSubtitle(
            getString(R.string.dikciz_why_loading),
        )
        addView(unusedView)
        val panelColumn = this
        dockExecutor.execute {
            val result = runCatching {
                JSONObject(
                    DikcizAppArchive.execute(
                        this@showArchivedAppsDialog,
                        JSONObject()
                            .put("action", "unused")
                            .put("limit", 20),
                        DikcizActor.ownerUi("archivedSettings"),
                    ).toString(),
                )
            }.getOrNull()
            mainHandler.post {
                if (isFinishing || isDestroyed) {
                    return@post
                }
                val items = result?.optJSONArray("items")
                unusedView.text = if (items == null ||
                    items.length() == 0
                ) {
                    getString(R.string.dikciz_no_unused_apps)
                } else {
                    getString(R.string.dikciz_unused_apps)
                }
                if (items != null) {
                    for (index in 0 until items.length()) {
                        val item = items.optJSONObject(index)
                            ?: continue
                        val packageName =
                            item.optString("packageName")
                        val label = item.optString(
                            "label", packageName,
                        )
                        val idleDays = if (
                            item.isNull("daysSinceUsed")
                        ) {
                            item.optLong("daysSinceInstalled")
                        } else {
                            item.optLong("daysSinceUsed")
                        }
                        val application =
                            launchable[packageName]
                                ?: continue
                        panelColumn.addView(
                            createPanelRouteButton(
                                label = getString(
                                    R.string
                                        .dikciz_unused_named,
                                    label, idleDays,
                                ),
                                iconResourceID = NO_DRAWABLE,
                                isDestructive = false,
                            ) {
                                setAppArchived(
                                    application, true,
                                )
                                showArchivedAppsDialog(
                                    settingsBack =
                                        SettingsBack.Keep,
                                )
                            },
                            panelRouteLayoutParameters(),
                        )
                    }
                }
            }
        }
    }
    val dialog = panelDialogBuilder()
        .setTitle(getString(R.string.dikciz_archived_apps))
        .setView(ScrollView(this).apply { addView(column) })
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack) {
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.showHiddenAppsDialog(settingsBack: SettingsBack = SettingsBack.Clear) {
    val configuration = homeConfiguration ?: return
    val hidden = configuration.frecency.hidden
    val launchable = launchableApps().associateBy { it.component.packageName }
    val column = createPanelColumn().apply {
        if (hidden.isEmpty()) {
            addView(createPanelSubtitle(
                getString(R.string.dikciz_no_hidden_apps),
            ))
        }
        hidden.forEachIndexed { index, packageName ->
            val label = launchable[packageName]?.label ?: packageName
            addView(
                createPanelRouteButton(
                    label = getString(R.string.dikciz_unhide_named, label),
                    iconResourceID = NO_DRAWABLE,
                    isDestructive = false,
                ) {
                    val application = launchable[packageName]
                    withSettingsBackPreserved {
                    if (application != null) {
                        setAppHidden(application, false)
                    } else {
                        updateConfiguration { current ->
                            current.copy(
                                frecency = current.frecency.copy(
                                    hidden = current.frecency.hidden -
                                        packageName,
                                ),
                            )
                        }
                        configureLauncherControl()
                        refreshDock(userInitiated = true)
                    }
                    }
                    showHiddenAppsDialog(settingsBack = SettingsBack.Keep)
                }.also { button ->
                    // Index-based ID: the package name must not
                    // ride the semantic ID into a scoped snapshot.
                    registerAutomationView(
                        "$SEMANTIC_HIDDEN_APP_UNHIDE_PREFIX$index", button,
                    )
                },
                panelRouteLayoutParameters(),
            )
        }
    }
    val dialog = panelDialogBuilder()
        .setTitle(getString(R.string.dikciz_hidden_apps))
        .setView(ScrollView(this).apply { addView(column) })
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack) { publishAutomationUIRendered() }
}

internal fun DikcizHomeActivity.showForceStopRootRequirement(application: DikcizLaunchableApp) {
    dikcizLogger.warn(
        EVENT_APP_ACTION_ROOT_REQUIRED,
        mapOf(FIELD_COMPONENT_PACKAGE to application.component.packageName),
    )
    val dialog = panelDialogBuilder()
        .setTitle(getString(R.string.dikciz_app_action_title, application.label))
        .setMessage(R.string.dikciz_app_action_force_stop_root_required)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .setPositiveButton(R.string.dikciz_app_action_force_stop_open_app_info) { _, _ ->
            runAppActionFromUI(application, DikcizAppActionType.AppInfo)
        }
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let { appInfoButton ->
            registerAutomationView(SEMANTIC_APP_ACTION_ROOT_APP_INFO, appInfoButton)
        }
        publishAutomationUIRendered()
    }
    showActiveDialog(
        dialog,
        hiddenPackage = application.component.packageName,
    ) {
        clearAppActionAutomationViews()
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.showRenamePageDialog(page: HomePage) {
    val titleInput = EditText(this).apply {
        hint = getString(R.string.dikciz_dialog_title_hint)
        contentDescription = getString(
            R.string.dikciz_settings_page_name_for,
            page.title,
            page.pageAddress(),
        )
        setText(page.title)
        setSelectAllOnFocus(true)
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_dialog_rename)
        .setView(titleInput)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.dikciz_dialog_save, null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val title = titleInput.text.toString().trim()
            if (title.isBlank()) {
                titleInput.error = getString(R.string.dikciz_page_title_blank)
                titleInput.requestFocus()
                return@setOnClickListener
            }
            if (updateConfiguration { configuration ->
                    configuration.replacePage(page.id) { currentPage ->
                        currentPage.copy(title = title)
                    }
                }
            ) {
                dikcizLogger.info(EVENT_PAGE_RENAMED)
            }
            dialog.dismiss()
        }
    }
    showActiveDialog(
        dialog,
        onShown = {
            clearPageRenameAutomationViews()
            registerAutomationView(
                pageRenameControlSemanticID(page.id, SEMANTIC_PAGE_RENAME_TITLE),
                titleInput,
            )
            registerAutomationView(
                pageRenameControlSemanticID(page.id, SEMANTIC_PAGE_RENAME_SAVE),
                dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            )
        },
        onDismiss = this@showRenamePageDialog::clearPageRenameAutomationViews,
    )
}

internal fun DikcizHomeActivity.showDockModePicker(settingsBack: SettingsBack = SettingsBack.Clear) {
    val configuration = homeConfiguration ?: return
    val effectiveMode =
        DikcizProfiles.effectiveChrome(configuration).dockMode
    val override =
        DikcizProfiles.activeDockModeOverride(configuration)
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
    }
    if (override != null) {
        form.addView(TextView(this).apply {
            text = getString(
                R.string.dikciz_settings_dock_mode_profile_override,
                override.title,
            )
            setPadding(
                NO_PADDING, standardPadding(),
                NO_PADDING, standardPadding(),
            )
        })
    }
    // Recents is the taskbar (SURF-T): stable recency slots,
    // two smart picks, a reason under each icon by default.
    // The reasons switch is in Settings > Dock
    // (dockShowReasons, SURF-CFG); other modes unchanged.
    form.addView(TextView(this).apply {
        text = getString(
            R.string.dikciz_dock_recents_taskbar_description,
        )
        setPadding(
            NO_PADDING, standardPadding(),
            NO_PADDING, standardPadding(),
        )
    })
    lateinit var dialog: AlertDialog
    DikcizDockMode.entries.forEach { mode ->
        form.addView(Button(this).apply {
            val label = getString(dockModeLabelResourceID(mode))
            text = if (mode == effectiveMode) {
                "$label ✓"
            } else {
                label
            }
            // TalkBack: the checkmark is visual only, so
            // announce the current selection explicitly.
            isSelected = mode == effectiveMode
            contentDescription = if (mode == effectiveMode) {
                getString(
                    R.string.dikciz_picker_option_selected,
                    label,
                )
            } else {
                label
            }
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            isAllCaps = false
            setOnClickListener {
                val saved = withSettingsBackPreserved {
                    updateConfiguration { current ->
                        DikcizProfiles.withEffectiveDockMode(
                            current, mode,
                        )
                    }
                }
                if (!saved) {
                    Toast.makeText(
                        this@showDockModePicker,
                        R.string.dikciz_settings_dock_mode_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@setOnClickListener
                }
                refreshDock(userInitiated = true)
                if (!popSettingsBack()) dialog.dismiss()
            }
            registerAutomationView(
                "dock-mode:${mode.persistedValue}", this,
            )
        })
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_settings_dock_mode_title)
        .setView(form)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack) {
        automationViews.keys.removeAll { key ->
            key.startsWith("dock-mode:")
        }
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.homeReturnModeLabel(
    mode: DikcizHomeReturnPageMode,
    configuration: HomeConfiguration,
): String = when (mode) {
    DikcizHomeReturnPageMode.OriginalPage ->
        getString(R.string.dikciz_home_return_original)
    DikcizHomeReturnPageMode.ChosenPage -> getString(
        R.string.dikciz_home_return_chosen,
        configuration.pages.firstOrNull { page ->
            page.id == configuration.homePageID
        }?.title ?: configuration.homePageID,
    )
}

/**
 * Home-return page picker: Original page (default, the
 * page the owner left) vs Chosen home page. Persists
 * through the existing chrome.rememberLastPage field —
 * the same field MCP chromeGet/chromeSet expose — so UI
 * and MCP can never disagree, and the default value is
 * omitted from JSON for downgrade safety.
 */
internal fun DikcizHomeActivity.showHomeReturnPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val configuration = homeConfiguration ?: return
    val currentMode = DikcizHomeReturnPageMode
        .fromRememberLastPage(
            configuration.chrome.rememberLastPage,
        )
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
    }
    form.addView(TextView(this).apply {
        text = getString(
            R.string.dikciz_settings_home_return_hint,
        )
        setPadding(
            NO_PADDING, standardPadding(),
            NO_PADDING, standardPadding(),
        )
    })
    lateinit var dialog: AlertDialog
    DikcizHomeReturnPageMode.entries.forEach { mode ->
        form.addView(Button(this).apply {
            val label = homeReturnModeLabel(mode, configuration)
            text = if (mode == currentMode) {
                "$label \u2713"
            } else {
                label
            }
            // TalkBack: the checkmark is visual only, so
            // announce the current selection explicitly.
            isSelected = mode == currentMode
            contentDescription = if (mode == currentMode) {
                getString(
                    R.string.dikciz_picker_option_selected,
                    label,
                )
            } else {
                label
            }
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            isAllCaps = false
            setOnClickListener {
                val saved = withSettingsBackPreserved {
                    updateConfiguration { current ->
                        current.copy(
                            chrome = current.chrome.copy(
                                rememberLastPage =
                                    mode.rememberLastPage,
                            ),
                        )
                    }
                }
                if (!saved) {
                    Toast.makeText(
                        this@showHomeReturnPicker,
                        R.string
                            .dikciz_settings_home_return_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@setOnClickListener
                }
                if (!popSettingsBack()) dialog.dismiss()
            }
            registerAutomationView(
                "home-return:" + when (mode) {
                    DikcizHomeReturnPageMode.OriginalPage ->
                        "original"
                    DikcizHomeReturnPageMode.ChosenPage ->
                        "chosen"
                },
                this,
            )
        })
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_settings_home_return_title)
        .setView(form)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack) {
        automationViews.keys.removeAll { key ->
            key.startsWith("home-return:")
        }
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.showSettingsDialog(settingsBack: SettingsBack = SettingsBack.Clear) {
    val configuration = homeConfiguration ?: return
    if (isSafeMode) {
        showResetConfirmation(settingsBack)
        return
    }
    val titleInputs = linkedMapOf<String, EditText>()
    val gridInputs = linkedMapOf<DikcizGridSetting, EditText>()
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        // Diagnostics is top-level: it is the first stop when
        // something is wrong, not buried under Logging.
        addView(
            createSettingsNavRow(
                title = getString(R.string.dikciz_diagnostics_button),
                subtitle = getString(
                    R.string.dikciz_settings_diagnostics_subtitle,
                ),
                contentDescription = getString(
                    R.string.dikciz_diagnostics_button,
                ),
            ) {
                showDiagnosticsPicker(
                    SettingsBack.To(settingsReopen(this@showSettingsDialog::showSettingsDialog)),
                )
            }.also { registerAutomationView("settings:diagnostics", it) },
            panelRouteLayoutParameters(),
        )
        addView(createSettingsSectionHeading(getString(R.string.dikciz_settings_appearance)))
        AppearanceDefaultScope.entries.forEach { scope ->
            addView(
                createSettingsNavRow(
                    title = getString(scope.titleResourceID),
                    contentDescription = getString(scope.titleResourceID),
                ) {
                    showDefaultAppearanceDialog(
                        scope,
                        SettingsBack.To(settingsReopen(this@showSettingsDialog::showSettingsDialog)),
                    )
                }.also {
                    registerAutomationView(settingsAppearanceSemanticID(scope), it)
                },
                panelRouteLayoutParameters(),
            )
        }
        addView(createSettingsSectionHeading(getString(R.string.dikciz_settings_dock)))
        // Effective mode, not base chrome: under a profile
        // override the base value is shadowed and showing it
        // made the picker look like a no-op.
        val dockModeOverride =
            DikcizProfiles.activeDockModeOverride(configuration)
        val effectiveDockMode =
            DikcizProfiles.effectiveChrome(configuration).dockMode
        addView(
            createSettingsNavRow(
                title = getString(
                    R.string.dikciz_settings_dock_mode,
                    getString(dockModeLabelResourceID(effectiveDockMode)),
                ),
                subtitle = dockModeOverride?.let { override ->
                    getString(
                        R.string
                            .dikciz_settings_dock_mode_profile_override,
                        override.title,
                    )
                } ?: if (effectiveDockMode ==
                    DikcizDockMode.Recents
                ) {
                    getString(
                        R.string
                            .dikciz_dock_recents_taskbar_description,
                    )
                } else {
                    null
                },
                contentDescription = getString(
                    R.string.dikciz_settings_dock_mode,
                    getString(dockModeLabelResourceID(effectiveDockMode)),
                ),
            ) {
                showDockModePicker(
                    SettingsBack.To(settingsReopen(this@showSettingsDialog::showSettingsDialog)),
                )
            }.also { registerAutomationView("settings:dock-mode", it) },
            panelRouteLayoutParameters(),
        )
        // Home-return page (UI+MCP parity: MCP chromeSet
        // rememberLastPage is the same setting; default
        // Original page preserves shipped behaviour).
        val homeReturnMode = DikcizHomeReturnPageMode
            .fromRememberLastPage(
                configuration.chrome.rememberLastPage,
            )
        val homeReturnLabel = homeReturnModeLabel(
            homeReturnMode, configuration,
        )
        addView(
            createSettingsNavRow(
                title = getString(
                    R.string.dikciz_settings_home_return,
                    homeReturnLabel,
                ),
                contentDescription = getString(
                    R.string.dikciz_settings_home_return,
                    homeReturnLabel,
                ),
            ) {
                showHomeReturnPicker(
                    SettingsBack.To(settingsReopen(this@showSettingsDialog::showSettingsDialog)),
                )
            }.also {
                registerAutomationView("settings:home-return", it)
            },
            panelRouteLayoutParameters(),
        )
        // Taskbar reasons (SURF-CFG): same chrome field
        // MCP chromeSet dockShowReasons writes.
        addView(
            createSettingsSwitchRow(
                title = getString(
                    R.string.dikciz_settings_dock_show_reasons,
                ),
                subtitle = getString(
                    R.string
                        .dikciz_settings_dock_show_reasons_subtitle,
                ),
                checked = configuration.chrome.dockShowReasons,
                semanticID = "settings:dock-show-reasons",
            ) { enabled ->
                val saved = updateConfiguration { current ->
                    current.copy(
                        chrome = current.chrome.copy(
                            dockShowReasons = enabled,
                        ),
                    )
                }
                if (saved) refreshDock(userInitiated = true)
                saved
            },
            panelRouteLayoutParameters(),
        )
        // Top search bar (P4-T2): same chrome field MCP
        // chromeSet topSearchBar writes.
        addView(
            createSettingsSwitchRow(
                title = getString(
                    R.string.dikciz_p4_top_search_bar,
                ),
                subtitle = getString(
                    R.string.dikciz_p4_top_search_bar_subtitle,
                ),
                checked = configuration.chrome.topSearchBar,
                semanticID = "settings:top-search-bar",
            ) { enabled ->
                val saved = updateConfiguration { current ->
                    current.copy(
                        chrome = current.chrome.copy(
                            topSearchBar = enabled,
                        ),
                    )
                }
                if (saved) refreshDock(userInitiated = true)
                saved
            },
            panelRouteLayoutParameters(),
        )
        addView(
            createSettingsSectionHeading(
                getString(R.string.dikciz_settings_search),
            ),
        )
        // New-install boost (SURF-CFG): same frecency
        // field MCP frecencyUpdate newInstallBoostEnabled
        // writes.
        addView(
            createSettingsSwitchRow(
                title = getString(
                    R.string.dikciz_settings_new_install_boost,
                ),
                subtitle = getString(
                    R.string
                        .dikciz_settings_new_install_boost_subtitle,
                ),
                checked =
                    configuration.frecency.newInstallBoostEnabled,
                semanticID = "settings:new-install-boost",
            ) { enabled ->
                val saved = updateConfiguration { current ->
                    current.copy(
                        frecency = current.frecency.copy(
                            newInstallBoostEnabled = enabled,
                        ),
                    )
                }
                if (saved) {
                    pushDrawerSearchInputs()
                    pushCategoriesSearchInputs()
                    refreshDock(userInitiated = true)
                }
                saved
            },
            panelRouteLayoutParameters(),
        )
        // Everyday words: existing catalogAliasesEnabled
        // field, settings row added by SURF-CFG; default
        // and MCP field unchanged.
        addView(
            createSettingsSwitchRow(
                title = getString(
                    R.string.dikciz_settings_catalog_aliases,
                ),
                subtitle = getString(
                    R.string
                        .dikciz_settings_catalog_aliases_subtitle,
                ),
                checked =
                    configuration.frecency.catalogAliasesEnabled,
                semanticID = "settings:catalog-aliases",
            ) { enabled ->
                val saved = updateConfiguration { current ->
                    current.copy(
                        frecency = current.frecency.copy(
                            catalogAliasesEnabled = enabled,
                        ),
                    )
                }
                if (saved) {
                    pushDrawerSearchInputs()
                    pushCategoriesSearchInputs()
                }
                saved
            },
            panelRouteLayoutParameters(),
        )
        // AG-W switches: same frecency fields MCP
        // frecencyUpdate writes, default off. Turning
        // both graph switches off deletes the graph;
        // turning query memory off deletes it and its key
        // (syncGraphWiring applies both).
        addView(
            createSettingsSwitchRow(
                title = getString(
                    R.string.dikciz_settings_graph_search,
                ),
                subtitle = getString(
                    R.string
                        .dikciz_settings_graph_search_subtitle,
                ),
                checked =
                    configuration.frecency.graphSearchEnabled,
                semanticID = "settings:graph-search",
            ) { enabled ->
                val saved = updateConfiguration { current ->
                    current.copy(
                        frecency = current.frecency.copy(
                            graphSearchEnabled = enabled,
                        ),
                    )
                }
                if (saved) syncGraphWiring()
                saved
            },
            panelRouteLayoutParameters(),
        )
        addView(
            createSettingsSwitchRow(
                title = getString(
                    R.string.dikciz_settings_query_prior,
                ),
                subtitle = getString(
                    R.string
                        .dikciz_settings_query_prior_subtitle,
                ),
                checked =
                    configuration.frecency.queryPriorEnabled,
                semanticID = "settings:query-prior",
            ) { enabled ->
                val saved = updateConfiguration { current ->
                    current.copy(
                        frecency = current.frecency.copy(
                            queryPriorEnabled = enabled,
                        ),
                    )
                }
                if (saved) syncGraphWiring()
                saved
            },
            panelRouteLayoutParameters(),
        )
        addView(
            createSettingsSwitchRow(
                title = getString(
                    R.string.dikciz_settings_graph_surfaces,
                ),
                subtitle = getString(
                    R.string
                        .dikciz_settings_graph_surfaces_subtitle,
                ),
                checked =
                    configuration.frecency.graphSurfacesEnabled,
                semanticID = "settings:graph-surfaces",
            ) { enabled ->
                val saved = updateConfiguration { current ->
                    current.copy(
                        frecency = current.frecency.copy(
                            graphSurfacesEnabled = enabled,
                        ),
                    )
                }
                if (saved) {
                    syncGraphWiring()
                    refreshDock(userInitiated = true)
                }
                saved
            },
            panelRouteLayoutParameters(),
        )
        addView(createSettingsSectionHeading(getString(R.string.dikciz_settings_themes)))
        addView(
            createSettingsNavRow(
                title = getString(
                    R.string.dikciz_settings_themes_button,
                    themeSelectionDescription(configuration),
                ),
                contentDescription = getString(
                    R.string.dikciz_settings_themes_button,
                    themeSelectionDescription(configuration),
                ),
            ) {
                showThemePicker(
                    SettingsBack.To(settingsReopen(this@showSettingsDialog::showSettingsDialog)),
                )
            }.also { registerAutomationView(SEMANTIC_SETTINGS_THEMES, it) },
            panelRouteLayoutParameters(),
        )
        addView(
            createSettingsNavRow(
                title = getString(R.string.dikciz_settings_backup),
                subtitle = getString(
                    R.string.dikciz_settings_backup_subtitle,
                ),
                contentDescription = "Encrypted backup and restore",
            ) {
                var firstBackupDialog = true
                DikcizBackupSettings(this@showSettingsDialog) { backupDialog, views ->
                    backupDialog.setOnShowListener {
                        views().forEach { (id, view) -> registerAutomationView(id, view) }
                        registerDialogCloseAutomationView(backupDialog)
                        publishAutomationUIRendered()
                    }
                    showActiveDialog(
                        backupDialog,
                        settingsBack = if (firstBackupDialog) {
                            SettingsBack.To(settingsReopen(this@showSettingsDialog::showSettingsDialog))
                        } else {
                            SettingsBack.Keep
                        },
                    ) { publishAutomationUIRendered() }
                    firstBackupDialog = false
                }.show()
            }.also { registerAutomationView("settings:backups", it) },
            panelRouteLayoutParameters(),
        )
        addView(createSettingsSectionHeading(getString(R.string.dikciz_settings_automation)))
        addView(
            createSettingsNavRow(
                title = getString(R.string.dikciz_settings_automation_button),
                contentDescription = getString(R.string.dikciz_settings_automation_button),
            ) { showAutomationSettings(SettingsBack.To(settingsReopen(this@showSettingsDialog::showSettingsDialog))) }
                .also { registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION, it) },
            panelRouteLayoutParameters(),
        )
        addView(createSettingsSectionHeading(getString(R.string.dikciz_hidden_apps)))
        addView(
            createSettingsNavRow(
                title = getString(
                    R.string.dikciz_hidden_apps_button,
                    configuration.frecency.hidden.size,
                ),
                contentDescription = getString(
                    R.string.dikciz_hidden_apps_button,
                    configuration.frecency.hidden.size,
                ),
            ) {
                showHiddenAppsDialog(
                    SettingsBack.To(settingsReopen(this@showSettingsDialog::showSettingsDialog)),
                )
            }.also {
                registerAutomationView(SEMANTIC_SETTINGS_HIDDEN_APPS, it)
            },
            panelRouteLayoutParameters(),
        )
        addView(
            createSettingsNavRow(
                title = getString(
                    R.string.dikciz_archived_apps_button,
                    configuration.frecency.archived.size,
                ),
                contentDescription = getString(
                    R.string.dikciz_archived_apps_button,
                    configuration.frecency.archived.size,
                ),
            ) {
                showArchivedAppsDialog(
                    SettingsBack.To(settingsReopen(this@showSettingsDialog::showSettingsDialog)),
                )
            }.also {
                registerAutomationView(
                    "settings:archived-apps", it,
                )
            },
            panelRouteLayoutParameters(),
        )
        addView(createSettingsSectionHeading(getString(R.string.dikciz_settings_page_grid)))
        addView(
            TextView(this@showSettingsDialog).apply {
                text = getString(R.string.dikciz_settings_page_grid_hint)
                contentDescription = text
                setTextColor(getColor(R.color.dikciz_muted_foreground))
            },
        )
        DikcizGridSetting.entries.forEach { setting ->
            val input = EditText(this@showSettingsDialog).apply {
                contentDescription = getString(setting.labelResourceID)
                hint = getString(setting.labelResourceID)
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(setting.read(configuration.nativeGrid).toString())
                setSelectAllOnFocus(true)
            }
            gridInputs[setting] = input
            addView(
                LinearLayout(this@showSettingsDialog).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    orientation = LinearLayout.HORIZONTAL
                    addView(
                        TextView(this@showSettingsDialog).apply {
                            text = getString(setting.labelResourceID)
                            setTextColor(getColor(R.color.dikciz_foreground))
                        },
                        LinearLayout.LayoutParams(
                            NO_PADDING,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            SETTINGS_TITLE_WEIGHT,
                        ),
                    )
                    addView(
                        input,
                        LinearLayout.LayoutParams(
                            NO_PADDING,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            SETTINGS_TITLE_WEIGHT,
                        ),
                    )
                },
            )
            registerAutomationView(settingsGridSemanticID(setting), input)
        }
        addView(
            Button(this@showSettingsDialog).apply {
                text = getString(R.string.dikciz_settings_save_page_grid)
                contentDescription = text
                setOnClickListener { saveSettingsGrid(gridInputs) }
                registerAutomationView(SEMANTIC_SETTINGS_SAVE_PAGE_GRID, this)
            },
        )
        addView(createSettingsSectionHeading(getString(R.string.dikciz_settings_pages)))
    }
    configuration.pages.forEach { page ->
        val input = EditText(this).apply {
            contentDescription = getString(
                R.string.dikciz_settings_page_name_for,
                page.title,
                page.pageAddress(),
            )
            hint = getString(R.string.dikciz_settings_page_name)
            setText(page.title)
            setSelectAllOnFocus(true)
        }
        titleInputs[page.id] = input
        form.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            addView(
                input,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, SETTINGS_TITLE_WEIGHT),
            )
        })
        registerAutomationView(settingsPageTitleSemanticID(page.id), input)
    }
    lateinit var dialog: AlertDialog
    form.addView(Button(this).apply {
        text = getString(R.string.dikciz_settings_save_pages)
        setOnClickListener {
            if (saveSettingsPages(titleInputs)) {
                dialog.dismiss()
            }
        }
        registerAutomationView(SEMANTIC_SETTINGS_SAVE_PAGES, this)
    })
    form.addView(Button(this).apply {
        DikcizDialogs.markRole(this, DikcizButtonRole.Destructive)
        text = getString(R.string.dikciz_settings_reset)
        setOnClickListener {
            showResetConfirmation(SettingsBack.To(settingsReopen(this@showSettingsDialog::showSettingsDialog)))
        }
        registerAutomationView(SEMANTIC_SETTINGS_RESET, this)
    })
    form.addView(Button(this).apply {
        DikcizDialogs.markRole(this, DikcizButtonRole.Destructive)
        text = getString(R.string.dikciz_settings_safe_mode)
        setOnClickListener { restartInMode(true) }
        registerAutomationView(SEMANTIC_SETTINGS_SAFE_MODE, this)
    })
    dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_settings_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    dikcizLogger.info(
        EVENT_SETTINGS_OPENED,
        mapOf(FIELD_PAGE_COUNT to configuration.pages.size),
    )
    // Dirty-input guard: edited page names / grid values that
    // were never saved must not vanish on Close or Back.
    fun hasUnsavedInput(): Boolean {
        val current = homeConfiguration ?: return false
        val titlesDirty = titleInputs.any { (pageID, input) ->
            val saved = current.pages
                .firstOrNull { it.id == pageID }?.title.orEmpty()
            input.text.toString().trim() != saved
        }
        val gridDirty = gridInputs.any { (setting, input) ->
            input.text.toString().trim() !=
                setting.read(current.nativeGrid).toString()
        }
        return titlesDirty || gridDirty
    }
    fun confirmDiscard(onDiscard: () -> Unit) {
        val confirmation = DikcizDialogs.confirm(
            context = this,
            title = getString(R.string.dikciz_settings_discard_title),
            message = getString(R.string.dikciz_settings_discard_message),
            confirmLabel = getString(
                R.string.dikciz_settings_discard_confirm,
            ),
            role = DikcizButtonRole.Destructive,
            onConfirm = onDiscard,
        )
        confirmation.setOnShowListener {
            confirmation.getButton(AlertDialog.BUTTON_NEGATIVE)?.text =
                getString(R.string.dikciz_settings_keep_editing)
            DikcizDialogs.style(
                confirmation,
                positiveRole = DikcizButtonRole.Destructive,
            )
        }
        confirmation.show()
    }
    showActiveDialog(
        dialog,
        settingsBack = settingsBack,
        onShown = {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                ?.setOnClickListener {
                    if (hasUnsavedInput()) {
                        confirmDiscard { dialog.dismiss() }
                    } else {
                        dialog.dismiss()
                    }
                }
            dialog.setOnKeyListener { _, keyCode, event ->
                if (keyCode == android.view.KeyEvent.KEYCODE_BACK &&
                    event.action == android.view.KeyEvent.ACTION_UP &&
                    hasUnsavedInput()
                ) {
                    confirmDiscard {
                        if (!popSettingsBack()) dialog.dismiss()
                    }
                    true
                } else {
                    false
                }
            }
        },
    ) {
        if (activeDialog !== dialog) {
            return@showActiveDialog
        }
        clearSettingsAutomationViews()
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.showAutomationSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val configuration = homeConfiguration ?: return
    // Grant buttons follow enabled HTML widget subscriptions:
    // the event types a placed widget actually needs Android
    // access for (script policies were removed in 0.97.0).
    val subscribedEvents = configuration.pages
        .flatMap { it.widgets }
        .filterIsInstance<HtmlHomeWidget>()
        .filter { it.enabled }
        .flatMap { it.eventSubscriptions }
        .map { it.event }
        .toSet()
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(TextView(this@showAutomationSettings).apply {
            text = getString(R.string.dikciz_automation_message)
            contentDescription = text
        })
        addView(Button(this@showAutomationSettings).apply {
            text = getString(R.string.dikciz_automation_full_access_setup)
            contentDescription = text
            setOnClickListener { showFullDeviceAccessSetup() }
            registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_FULL_ACCESS, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = getString(R.string.dikciz_remote_auth_open)
            contentDescription = text
            setOnClickListener { showRemoteAccessAuthSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_REMOTE_AUTH, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = getString(R.string.dikciz_control_ports_open)
            contentDescription = text
            setOnClickListener { showControlPortsSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_CONTROL_PORTS, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = getString(R.string.dikciz_tsnet_open)
            contentDescription = text
            setOnClickListener { showTsnetSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_TSNET, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = "Policy"
            contentDescription = text
            setOnClickListener { showPolicySettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(SEMANTIC_SETTINGS_POLICY, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = "Bridges"
            contentDescription = text
            setOnClickListener { showBridgesSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(SEMANTIC_SETTINGS_BRIDGES, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = "Accessibility, notifications & Shizuku"
            contentDescription = text
            setOnClickListener { showPrivilegedSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(SEMANTIC_SETTINGS_PRIVILEGED, this)
        })
        addView(Button(this@showAutomationSettings).apply {
            text = "Token lifecycle"
            contentDescription = text
            setOnClickListener { showLifecycleSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(
                SEMANTIC_SETTINGS_LIFECYCLE, this,
            )
        })
        addView(Button(this@showAutomationSettings).apply {
            text = "Data surface"
            contentDescription = text
            setOnClickListener { showDataSurfaceSettings(settingsBack = SettingsBack.To(settingsReopen(this@showAutomationSettings::showAutomationSettings))) }
            registerAutomationView(
                SEMANTIC_SETTINGS_DATA_SURFACE, this,
            )
        })
        if (DikcizAutomationEventType.CalendarEvent in subscribedEvents) {
            addView(Button(this@showAutomationSettings).apply {
                text = getString(R.string.dikciz_automation_grant_calendar)
                setOnClickListener {
                    requestPermissions(
                        arrayOf(Manifest.permission.READ_CALENDAR),
                        AUTOMATION_CALENDAR_PERMISSION_REQUEST_CODE,
                    )
                }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_GRANT_CALENDAR, this)
            })
        }
        if (DikcizAutomationEventType.ContactsChanged in subscribedEvents) {
            addView(Button(this@showAutomationSettings).apply {
                text = getString(R.string.dikciz_automation_grant_contacts)
                setOnClickListener {
                    requestPermissions(
                        arrayOf(Manifest.permission.READ_CONTACTS),
                        AUTOMATION_CONTACTS_PERMISSION_REQUEST_CODE,
                    )
                }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_GRANT_CONTACTS, this)
            })
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            addView(Button(this@showAutomationSettings).apply {
                text = getString(R.string.dikciz_automation_grant_notifications)
                setOnClickListener {
                    requestPermissions(
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                        AUTOMATION_NOTIFICATION_PERMISSION_REQUEST_CODE,
                    )
                }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_GRANT_NOTIFICATIONS, this)
            })
        }
        if (
            DikcizAutomationEventType.NotificationPosted in subscribedEvents ||
            DikcizAutomationEventType.NotificationRemoved in subscribedEvents
        ) {
            addView(Button(this@showAutomationSettings).apply {
                text = getString(R.string.dikciz_automation_open_listener)
                setOnClickListener { openAutomationSystemSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_LISTENER, this)
            })
        }
        if (DikcizAutomationEventType.InterruptionFilter in subscribedEvents) {
            addView(Button(this@showAutomationSettings).apply {
                text = getString(R.string.dikciz_automation_open_notification_policy_access)
                setOnClickListener {
                    openAutomationSystemSettings(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                }
                registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_OPEN_NOTIFICATION_POLICY, this)
            })
        }
        addView(Button(this@showAutomationSettings).apply {
            text = getString(R.string.dikciz_automation_open_app_settings)
            setOnClickListener { openAutomationAppSettings() }
            registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_OPEN_APP_SETTINGS, this)
        })
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_automation_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
            registerAutomationView(SEMANTIC_SETTINGS_AUTOMATION_CLOSE, closeButton)
        }
        publishAutomationUIRendered()
    }
    showActiveDialog(dialog, settingsBack = settingsBack) {
        clearAutomationSettingsAccessViews()
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.showRemoteAccessAuthSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val initialStatus = remoteAccessAuth.status()
    val summary = TextView(this).apply {
        text = remoteAccessAuthSummary(initialStatus)
        contentDescription = text
    }
    val passwordInput = EditText(this).apply {
        hint = getString(R.string.dikciz_remote_auth_password)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    val confirmationInput = EditText(this).apply {
        hint = getString(R.string.dikciz_remote_auth_password_confirmation)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    val authEnabled = SwitchCompat(this).apply {
        text = getString(R.string.dikciz_remote_auth_enabled)
        contentDescription = text
        isEnabled = initialStatus.configured && initialStatus.valid
        isChecked = initialStatus.enabled
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(TextView(this@showRemoteAccessAuthSettings).apply {
            text = getString(R.string.dikciz_remote_auth_message)
            contentDescription = text
        })
        addView(summary)
        addView(passwordInput)
        addView(confirmationInput)
        addView(authEnabled)
    }
    lateinit var dialog: AlertDialog
    lateinit var clearButton: Button
    val saveButton = Button(this).apply {
        text = getString(R.string.dikciz_remote_auth_set_password)
        contentDescription = text
        setOnClickListener {
            val password = passwordInput.text.toString().toCharArray()
            val confirmation = confirmationInput.text.toString().toCharArray()
            try {
                if (!remoteAccessAuthPasswordsMatch(password, confirmation)) {
                    confirmationInput.error = getString(R.string.dikciz_remote_auth_password_mismatch)
                    return@setOnClickListener
                }
                remoteAccessAuth.setPasswordFromPhone(password)
                tsnetSupervisor.resetNonTransientBlock()
                // Setting a password resumes auth (enabled
                // is forced true, tokens kept); restart so
                // listeners/tsnet match instead of staying
                // in the paused shape.
                restartControlPlanes()
                passwordInput.text.clear()
                confirmationInput.text.clear()
                val updatedStatus = remoteAccessAuth.status()
                summary.text = remoteAccessAuthSummary(updatedStatus)
                summary.contentDescription = summary.text
                authEnabled.isEnabled = updatedStatus.configured && updatedStatus.valid
                authEnabled.isChecked = updatedStatus.enabled
                clearButton.isEnabled = updatedStatus.configured
                Toast.makeText(
                    this@showRemoteAccessAuthSettings,
                    R.string.dikciz_remote_auth_password_saved,
                    Toast.LENGTH_SHORT,
                ).show()
            } catch (_: DikcizRemoteAccessAuthException) {
                passwordInput.error = getString(R.string.dikciz_remote_auth_password_invalid)
            } finally {
                password.fill(REMOTE_AUTH_PASSWORD_CLEAR_CHARACTER)
                confirmation.fill(REMOTE_AUTH_PASSWORD_CLEAR_CHARACTER)
            }
        }
    }
    clearButton = Button(this).apply {
        text = getString(R.string.dikciz_remote_auth_clear_password)
        contentDescription = text
        isEnabled = initialStatus.configured
        setOnClickListener {
            try {
                remoteAccessAuth.clearPasswordFromPhone()
                // Auth gone: tear the tsnet node down with it
                // instead of leaving it proxying to 401s.
                restartControlPlanes()
                val updatedStatus = remoteAccessAuth.status()
                summary.text = remoteAccessAuthSummary(updatedStatus)
                summary.contentDescription = summary.text
                authEnabled.isEnabled = updatedStatus.configured && updatedStatus.valid
                authEnabled.isChecked = updatedStatus.enabled
                clearButton.isEnabled = updatedStatus.configured
                Toast.makeText(
                    this@showRemoteAccessAuthSettings,
                    R.string.dikciz_remote_auth_password_cleared,
                    Toast.LENGTH_SHORT,
                ).show()
            } catch (exception: DikcizRemoteAccessAuthException) {
                Toast.makeText(
                    this@showRemoteAccessAuthSettings,
                    exception.message ?: getString(R.string.dikciz_remote_auth_record_error),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    form.addView(saveButton)
    form.addView(clearButton)
    val tokensButton = Button(this).apply {
        text = "Manage access tokens"
        contentDescription = text
        setOnClickListener {
            var firstTokenDialog = true
            DikcizRemoteTokensSettings(this@showRemoteAccessAuthSettings, remoteAccessAuth) { tokenDialog, views ->
                showActiveDialog(tokenDialog, settingsBack = if (firstTokenDialog) {
                    SettingsBack.To(settingsReopen(this@showRemoteAccessAuthSettings::showRemoteAccessAuthSettings))
                } else {
                    SettingsBack.Keep
                }, onShown = {
                    clearRemoteAuthAutomationViews()
                    automationViews.keys.filter { it.startsWith("remote-tokens:") }.toList().forEach(automationViews::remove)
                    views().forEach { (id, view) -> registerAutomationView(id, view) }
                }, onDismiss = {
                    if (activeDialog === tokenDialog) {
                        automationViews.keys.filter { it.startsWith("remote-tokens:") }.toList().forEach(automationViews::remove)
                    }
                })
                firstTokenDialog = false
            }.show()
        }
    }
    form.addView(tokensButton)
    authEnabled.setOnCheckedChangeListener { _, enabled ->
        if (!authEnabled.isPressed) {
            return@setOnCheckedChangeListener
        }
        try {
            remoteAccessAuth.setEnabledFromPhone(enabled)
            if (enabled) tsnetSupervisor.resetNonTransientBlock()
            // Pause/resume restarts listeners+tsnet, same
            // as the MCP tile; tokens are kept either way.
            restartControlPlanes()
            val updatedStatus = remoteAccessAuth.status()
            summary.text = remoteAccessAuthSummary(updatedStatus)
            summary.contentDescription = summary.text
        } catch (exception: DikcizRemoteAccessAuthException) {
            authEnabled.isChecked = !enabled
            Toast.makeText(
                this@showRemoteAccessAuthSettings,
                exception.message ?: getString(R.string.dikciz_remote_auth_record_error),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_remote_auth_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(
        dialog,
        settingsBack = settingsBack,
        onShown = {
            clearRemoteAuthAutomationViews()
            registerAutomationView("remote-auth:tokens", tokensButton)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_PASSWORD, passwordInput)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_PASSWORD_CONFIRMATION, confirmationInput)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_ENABLED, authEnabled)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_SET_PASSWORD, saveButton)
            registerAutomationView(SEMANTIC_REMOTE_AUTH_CLEAR_PASSWORD, clearButton)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
                registerAutomationView(SEMANTIC_REMOTE_AUTH_CLOSE, closeButton)
            }
        },
        onDismiss = {
            if (activeDialog === dialog) {
                clearRemoteAuthAutomationViews()
            }
        },
    )
}

/**
 * Embedded tailnet node enrollment, phone-only like the bridges
 * dialog: shown as a policy dialog, so accessibility actions and
 * coordinate gestures inside it are refused for every actor and
 * non-owners get its nodes/pixels redacted; Enable/Disable reuse
 * the policy buttons' real-touch arming with `policy:` semantic
 * IDs, so semantic tap/set-text is refused too. The auth-key field
 * is a password field cleared on dismiss, and the key is passed
 * straight to the Go node without being persisted or logged. No
 * remote tool can enable this.
 */

internal fun DikcizHomeActivity.showTsnetSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val config = DikcizTsnetNode.config(this)
    val status = TextView(this).apply {
        text = DikcizStatusSummary.tsnet(
            JSONObject(DikcizTsnetNode.statusJson(this@showTsnetSettings)),
        )
        contentDescription = text
    }
    val hostnameInput = EditText(this).apply {
        hint = getString(R.string.dikciz_tsnet_hostname)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setText(config.hostname)
    }
    val tagsInput = EditText(this).apply {
        hint = getString(R.string.dikciz_tsnet_tags)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setText(config.tags)
    }
    val authKeyInput = EditText(this).apply {
        hint = getString(R.string.dikciz_tsnet_auth_key)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(TextView(this@showTsnetSettings).apply {
            text = getString(R.string.dikciz_tsnet_message)
            contentDescription = text
        })
        addView(status)
        addView(hostnameInput)
        addView(tagsInput)
        addView(authKeyInput)
    }
    val enableButton = policyDialogButton(
        getString(R.string.dikciz_tsnet_enable),
        "policy:tsnet:enable",
    ) {
        val hostname = hostnameInput.text.toString().trim()
        val tags = tagsInput.text.toString().trim()
        if (!DikcizTsnetNode.isValidHostname(hostname)) {
            hostnameInput.error = getString(R.string.dikciz_tsnet_invalid_hostname)
            return@policyDialogButton
        }
        if (!DikcizTsnetNode.isValidTags(tags)) {
            tagsInput.error = getString(R.string.dikciz_tsnet_invalid_tags)
            return@policyDialogButton
        }
        val authStatus = remoteAccessAuth.status()
        if (!(authStatus.enabled && authStatus.valid)) {
            Toast.makeText(
                this@showTsnetSettings,
                R.string.dikciz_tsnet_requires_auth,
                Toast.LENGTH_LONG,
            ).show()
            return@policyDialogButton
        }
        DikcizTsnetNode.saveConfig(
            this@showTsnetSettings,
            DikcizTsnetNode.Config(enabled = true, hostname = hostname, tags = tags),
        )
        val authKey = authKeyInput.text.toString().trim()
        authKeyInput.text.clear()
        status.text = getString(R.string.dikciz_tsnet_starting)
        // Explicit phone enable/enroll: clear any latched
        // non-transient block, then the managed path
        // (applied ports, owner token, supervisor wiring).
        tsnetSupervisor.resetNonTransientBlock()
        startTsnetManaged(
            authKey = authKey,
            allowEnrollmentAttempt = true,
        ) { error ->
            runOnUiThread {
                status.text = error ?: DikcizStatusSummary.tsnet(
                    JSONObject(
                        DikcizTsnetNode.statusJson(this@showTsnetSettings),
                    ),
                )
                status.contentDescription = status.text
            }
        }
    }
    val disableButton = policyDialogButton(
        getString(R.string.dikciz_tsnet_disable),
        "policy:tsnet:disable",
    ) {
        val current = DikcizTsnetNode.config(this@showTsnetSettings)
        DikcizTsnetNode.saveConfig(
            this@showTsnetSettings,
            current.copy(enabled = false),
        )
        // Explicit phone disable: global stop, unguarded
        // (predecessor-owner reason as in tsnetSet).
        DikcizTsnetNode.stopAsync()
        status.text = getString(R.string.dikciz_tsnet_disabled)
        status.contentDescription = status.text
    }
    form.addView(enableButton)
    form.addView(disableButton)
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_tsnet_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(
        dialog,
        settingsBack = settingsBack,
        policyDialog = true,
        onDismiss = { authKeyInput.text.clear() },
    )
}

internal fun DikcizHomeActivity.showControlPortsSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val initialStatus = controlPorts.status()
    val summary = TextView(this).apply {
        text = controlPortsSummary(initialStatus)
        contentDescription = text
    }
    val listenAddressInput = EditText(this).apply {
        hint = getString(R.string.dikciz_control_listen_address)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setText(initialStatus.listenAddress)
    }
    val websocketPortInput = EditText(this).apply {
        hint = getString(R.string.dikciz_control_ports_websocket)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(initialStatus.websocketPort.toString())
    }
    val mcpPortInput = EditText(this).apply {
        hint = getString(R.string.dikciz_control_ports_mcp)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(initialStatus.mcpPort.toString())
    }
    val keepaliveSwitch = SwitchCompat(this).apply {
        text = getString(R.string.dikciz_control_keepalive_toggle)
        contentDescription = text
        isChecked = initialStatus.keepaliveEnabled &&
            !DikcizControlPlaneService.stopOptOutLatched
        setOnCheckedChangeListener { _, isChecked ->
            try {
                controlPorts.setKeepaliveEnabled(isChecked)
            } catch (_: DikcizControlPortsException) {
                Toast.makeText(
                    this@showControlPortsSettings,
                    R.string.dikciz_control_ports_record_error,
                    Toast.LENGTH_SHORT,
                ).show()
                this.isChecked = controlPorts.status().keepaliveEnabled
                return@setOnCheckedChangeListener
            }
            applyKeepalivePreference(isChecked)
        }
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(TextView(this@showControlPortsSettings).apply {
            text = getString(R.string.dikciz_control_ports_message)
            contentDescription = text
        })
        addView(summary)
        addView(listenAddressInput)
        addView(websocketPortInput)
        addView(mcpPortInput)
        addView(keepaliveSwitch)
        addView(TextView(this@showControlPortsSettings).apply {
            text = getString(R.string.dikciz_control_keepalive_message)
            contentDescription = text
        })
    }
    val saveButton = Button(this).apply {
        text = getString(R.string.dikciz_control_ports_save)
        contentDescription = text
        setOnClickListener {
            val websocketPort = websocketPortInput.text.toString().toIntOrNull()
            val mcpPort = mcpPortInput.text.toString().toIntOrNull()
            if (websocketPort == null || mcpPort == null) {
                websocketPortInput.error = getString(R.string.dikciz_control_ports_invalid)
                return@setOnClickListener
            }
            try {
                controlPorts.setFromPhone(
                    websocketPort,
                    mcpPort,
                    listenAddressInput.text.toString(),
                )
            } catch (exception: DikcizControlPortsException) {
                if (exception.code == DikcizControlPorts.ERROR_ADDRESS_INVALID) {
                    listenAddressInput.error = getString(R.string.dikciz_control_listen_address_invalid)
                    return@setOnClickListener
                }
                websocketPortInput.error = getString(
                    if (exception.code == DikcizControlPorts.ERROR_PORTS_EQUAL) {
                        R.string.dikciz_control_ports_equal
                    } else {
                        R.string.dikciz_control_ports_invalid
                    },
                )
                return@setOnClickListener
            }
            applyControlPortsChange(summary)
        }
    }
    val resetButton = Button(this).apply {
        text = getString(R.string.dikciz_control_ports_reset)
        contentDescription = text
        setOnClickListener {
            try {
                controlPorts.resetFromPhone()
            } catch (_: DikcizControlPortsException) {
                Toast.makeText(
                    this@showControlPortsSettings,
                    R.string.dikciz_control_ports_record_error,
                    Toast.LENGTH_SHORT,
                ).show()
                return@setOnClickListener
            }
            val defaults = controlPorts.status()
            keepaliveSwitch.isChecked = defaults.keepaliveEnabled
            listenAddressInput.setText(defaults.listenAddress)
            websocketPortInput.setText(defaults.websocketPort.toString())
            mcpPortInput.setText(defaults.mcpPort.toString())
            applyControlPortsChange(summary)
        }
    }
    form.addView(saveButton)
    form.addView(resetButton)
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_control_ports_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(
        dialog,
        settingsBack = settingsBack,
        onShown = {
            clearControlPortsAutomationViews()
            registerAutomationView(SEMANTIC_CONTROL_PORTS_LISTEN_ADDRESS, listenAddressInput)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_WEBSOCKET, websocketPortInput)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_MCP, mcpPortInput)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_KEEPALIVE, keepaliveSwitch)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_SAVE, saveButton)
            registerAutomationView(SEMANTIC_CONTROL_PORTS_RESET, resetButton)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
                registerAutomationView(SEMANTIC_CONTROL_PORTS_CLOSE, closeButton)
            }
        },
        onDismiss = {
            if (activeDialog === dialog) {
                clearControlPortsAutomationViews()
            }
        },
    )
}

internal fun DikcizHomeActivity.showFullDeviceAccessSetup() {
    activeDialog?.dismiss()
    startTrackedActivity(DikcizDeviceAccessActivity.intent(this))
}

internal fun DikcizHomeActivity.showPendingPermissionRequest() {
    if (!isActivityResumed || isFinishing || isDestroyed) return
    val requirement = permissionRequests.peekPending() ?: return
    if (visiblePermissionRequirement == requirement && automationViews.containsKey(DikcizPermissionRequests.SEMANTIC_ALLOW)) return
    if (DikcizDeviceAccess.state(this, requirement) != DikcizDeviceAccessState.NeedsSetup) {
        permissionRequests.clearPending(requirement)
        return
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_permission_title)
        .setMessage(getString(R.string.dikciz_permission_message, getString(requirement.titleResourceID)))
        .setPositiveButton(R.string.dikciz_permission_allow) { _, _ ->
            if (DikcizDeviceAccess.state(this, requirement) == DikcizDeviceAccessState.NeedsSetup) {
                requestFullDeviceAccess(requirement)
            }
        }
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    dialog.setOnShowListener {
        dialog.findViewById<TextView>(android.R.id.message)?.let {
            registerAutomationView(DikcizPermissionRequests.SEMANTIC_MESSAGE, it)
        }
        registerAutomationView(DikcizPermissionRequests.SEMANTIC_ALLOW, dialog.getButton(AlertDialog.BUTTON_POSITIVE))
        registerAutomationView(DikcizPermissionRequests.SEMANTIC_DISMISS, dialog.getButton(AlertDialog.BUTTON_NEGATIVE))
        publishAutomationUIRendered()
    }
    visiblePermissionRequirement = requirement
    showActiveDialog(dialog, onDismiss = {
        if (!isDestroyed && !isChangingConfigurations && visiblePermissionRequirement == requirement) {
            permissionRequests.clearPending(requirement)
            visiblePermissionRequirement = null
        }
        automationViews.remove(DikcizPermissionRequests.SEMANTIC_MESSAGE)
        automationViews.remove(DikcizPermissionRequests.SEMANTIC_ALLOW)
        automationViews.remove(DikcizPermissionRequests.SEMANTIC_DISMISS)
    })
    dikcizLogger.info("remote_permission_review_opened", mapOf("requirement_id" to requirement.persistedValue))
}

internal fun DikcizHomeActivity.showFullDeviceAccessRequestUnavailable(
    requirement: DikcizDeviceAccessRequirement,
    exception: ActivityNotFoundException? = null,
) {
    dikcizLogger.warn(
        EVENT_DEVICE_ACCESS_REQUEST_UNAVAILABLE,
        buildMap {
            put(FIELD_DEVICE_ACCESS_REQUIREMENT, requirement.persistedValue)
            exception?.let { value -> put(FIELD_ERROR_CLASS, value::class.java.simpleName) }
        },
    )
    Toast.makeText(this, R.string.dikciz_device_access_request_unavailable, Toast.LENGTH_LONG).show()
    showFullDeviceAccessSetup()
}

/**
 * Settings -> Diagnostics section picker (0.96.0): the one
 * entry for every developer/diagnostic surface — health
 * overview (tsnet/MCP status, logs, shareable bundle),
 * automation debugger, command activity, resources and
 * logging configuration. These used to be scattered
 * across the Control panel top, an Activity & resources row
 * and a Logging section. MCP diagnostic tools are unchanged.
 */

internal fun DikcizHomeActivity.showDiagnosticsPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val backToPicker = SettingsBack.To(
        settingsReopen(this@showDiagnosticsPicker::showDiagnosticsPicker),
    )
    fun section(
        id: String,
        title: String,
        subtitle: String,
        onSelected: () -> Unit,
    ) = createSettingsNavRow(
        title = title,
        subtitle = subtitle,
        contentDescription = title,
        onSelected = onSelected,
    ).also { registerAutomationView("diagnostics:section:$id", it) }
    val form = createPanelColumn().apply {
        addView(section(
            "overview",
            getString(R.string.dikciz_diagnostics_overview),
            getString(R.string.dikciz_diagnostics_overview_subtitle),
        ) { showDiagnosticsSettings(backToPicker) },
            panelRouteLayoutParameters())
        addView(section(
            "debugger",
            getString(R.string.dikciz_diagnostics_debugger),
            getString(R.string.dikciz_diagnostics_debugger_subtitle),
        ) {
            startActivity(
                Intent(
                    this@showDiagnosticsPicker,
                    DikcizOperationsActivity::class.java,
                ).putExtra("section", "history"),
            )
        }, panelRouteLayoutParameters())
        addView(section(
            "activity",
            getString(R.string.dikciz_diagnostics_activity),
            getString(R.string.dikciz_diagnostics_activity_subtitle),
        ) {
            startActivity(
                Intent(
                    this@showDiagnosticsPicker,
                    DikcizOperationsActivity::class.java,
                ).putExtra("section", "activity"),
            )
        }, panelRouteLayoutParameters())
        addView(section(
            "resources",
            getString(R.string.dikciz_diagnostics_resources),
            getString(R.string.dikciz_diagnostics_resources_subtitle),
        ) {
            startActivity(
                Intent(
                    this@showDiagnosticsPicker,
                    DikcizOperationsActivity::class.java,
                ).putExtra("section", "resources"),
            )
        }, panelRouteLayoutParameters())
        addView(section(
            "logging",
            getString(R.string.dikciz_settings_logging_button),
            getString(R.string.dikciz_diagnostics_logging_subtitle),
        ) { showLoggingSettings(backToPicker) },
            panelRouteLayoutParameters())
    }
    val dialog = panelDialogBuilder()
        .setTitle(R.string.dikciz_diagnostics_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack) {
        automationViews.keys
            .filter { it.startsWith("diagnostics:section:") }
            .toList()
            .forEach(automationViews::remove)
        publishAutomationUIRendered()
    }
}

/**
 * Diagnostics overview page (Settings -> Diagnostics -> Overview).
 * Reuses the diagnostics bundle assembly in-process, so the page
 * shows exactly the redacted projection remote callers get: no
 * auth URL, no tokens, no absolute paths. Copy/share use the
 * redacted bundle JSON only. Back returns to Settings via the
 * settings ancestor stack; Close exits settings.
 */

internal fun DikcizHomeActivity.showDiagnosticsSettings(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val summary = TextView(this).apply {
        text = getString(R.string.dikciz_diagnostics_loading)
        contentDescription = text
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setTextIsSelectable(true)
    }
    var copyButton: Button? = null
    var shareButton: Button? = null
    val form = createPanelColumn().apply {
        addView(summary)
    }
    lateinit var dialog: AlertDialog
    var bundleJson: String? = null
    var generation = 0
    fun refresh() {
        val currentGeneration = ++generation
        // Clear first: copy/share during refresh (or after a
        // failure) must never emit the previous bundle.
        bundleJson = null
        copyButton?.isEnabled = false
        shareButton?.isEnabled = false
        summary.text = getString(R.string.dikciz_diagnostics_loading)
        summary.contentDescription = summary.text
        Thread {
            val bundle = runCatching { diagnosticsBundleForUi() }
            mainHandler.post {
                if (currentGeneration != generation ||
                    activeDialog !== dialog || !dialog.isShowing
                ) {
                    return@post
                }
                bundle.onSuccess { document ->
                    bundleJson = document.toString(2)
                    summary.text = diagnosticsSummaryText(document)
                }.onFailure { error ->
                    bundleJson = null
                    summary.text = getString(
                        R.string.dikciz_diagnostics_failed,
                        error.javaClass.simpleName,
                    )
                }
                summary.contentDescription = summary.text
                copyButton?.isEnabled = bundleJson != null
                shareButton?.isEnabled = bundleJson != null
                publishAutomationUIRendered()
            }
        }.start()
    }
    form.addView(Button(this).apply {
        text = getString(R.string.dikciz_diagnostics_refresh)
        contentDescription = text
        setOnClickListener { refresh() }
        registerAutomationView("diagnostics:refresh", this)
    })
    copyButton = Button(this).apply {
        isEnabled = false
        text = getString(R.string.dikciz_diagnostics_copy)
        contentDescription = text
        setOnClickListener {
            val json = bundleJson ?: return@setOnClickListener
            val clipboard = getSystemService(
                android.content.ClipboardManager::class.java,
            )
            val clip = android.content.ClipData.newPlainText(
                "Frecency diagnostics", json,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                clip.description.extras =
                    android.os.PersistableBundle().apply {
                        putBoolean(
                            android.content.ClipDescription
                                .EXTRA_IS_SENSITIVE,
                            true,
                        )
                    }
            }
            clipboard?.setPrimaryClip(clip)
            Toast.makeText(
                this@showDiagnosticsSettings,
                R.string.dikciz_diagnostics_copied,
                Toast.LENGTH_SHORT,
            ).show()
        }
        registerAutomationView("diagnostics:copy", this)
    }
    form.addView(copyButton!!)
    shareButton = Button(this).apply {
        isEnabled = false
        text = getString(R.string.dikciz_diagnostics_share)
        contentDescription = text
        setOnClickListener {
            val json = bundleJson ?: return@setOnClickListener
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Frecency diagnostics")
                putExtra(Intent.EXTRA_TEXT, json)
            }
            startActivity(
                Intent.createChooser(
                    send,
                    getString(R.string.dikciz_diagnostics_share),
                ),
            )
        }
        registerAutomationView("diagnostics:share", this)
    }
    form.addView(shareButton!!)
    registerAutomationView("diagnostics:summary", summary)
    dialog = panelDialogBuilder()
        .setTitle(R.string.dikciz_diagnostics_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack) {
        generation++
        automationViews.keys
            .filter { it.startsWith("diagnostics:") }
            .toList()
            .forEach(automationViews::remove)
        publishAutomationUIRendered()
    }
    refresh()
}

internal fun DikcizHomeActivity.showLoggingSettings(settingsBack: SettingsBack = SettingsBack.Clear) {
    val configuration = homeConfiguration ?: return
    var selectedLevel = configuration.logging.level
    val levelButtons = linkedMapOf<DikcizLogLevel, RadioButton>()
    val levels = RadioGroup(this).apply {
        orientation = RadioGroup.VERTICAL
        DikcizLogLevel.entries.forEach { level ->
            val button = RadioButton(this@showLoggingSettings).apply {
                id = View.generateViewId()
                text = level.persistedValue.uppercase(Locale.ROOT)
                contentDescription = text
                isChecked = level == selectedLevel
                setOnCheckedChangeListener { _, checked ->
                    if (checked) {
                        selectedLevel = level
                        publishAutomationUIRendered()
                    }
                }
            }
            levelButtons[level] = button
            addView(button)
        }
    }
    val retention = EditText(this).apply {
        hint = getString(R.string.dikciz_logging_retention_days)
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(configuration.logging.retentionDays.toString())
        setSelectAllOnFocus(true)
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(TextView(this@showLoggingSettings).apply {
            text = getString(R.string.dikciz_logging_description)
        })
        addView(levels)
        addView(retention)
    }
    val dialog = panelDialogBuilder()
        .setTitle(R.string.dikciz_settings_logging)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.dikciz_dialog_save, null)
        .create()
    showActiveDialog(
        dialog,
        settingsBack = settingsBack,
        onShown = {
            levelButtons.forEach { (level, button) ->
                registerAutomationView(SEMANTIC_LOGGING_LEVEL_PREFIX + level.persistedValue, button)
            }
            registerAutomationView(SEMANTIC_LOGGING_RETENTION_DAYS, retention)
            registerAutomationView(SEMANTIC_LOGGING_CANCEL, dialog.getButton(AlertDialog.BUTTON_NEGATIVE))
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            registerAutomationView(SEMANTIC_LOGGING_SAVE, save)
            save.setOnClickListener {
                val days = retention.text.toString().toIntOrNull()
                if (days == null) {
                    retention.error = getString(R.string.dikciz_logging_retention_invalid)
                    return@setOnClickListener
                }
                if (!updateConfiguration(shouldRender = false) { current ->
                        current.copy(logging = current.logging.copy(level = selectedLevel, retentionDays = days))
                    }
                ) return@setOnClickListener
                homeConfiguration?.logging?.let(dikcizLogger::configure)
                if (!popSettingsBack()) activeDialog?.dismiss()
            }
            publishAutomationUIRendered()
        },
        onDismiss = {
            automationViews.keys.removeAll { it.startsWith(SEMANTIC_LOGGING_PREFIX) }
            publishAutomationUIRendered()
        },
    )
}

internal fun DikcizHomeActivity.showThemePicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
    onDismiss: () -> Unit = {},
) {
    val configuration = homeConfiguration ?: return
    val catalog = try {
        dikcizThemeStore.loadCatalog()
    } catch (exception: HomeConfigException) {
        dikcizLogger.error(
            EVENT_THEME_CATALOGUE_LOAD_FAILED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        Toast.makeText(this, R.string.dikciz_theme_catalogue_unavailable, Toast.LENGTH_LONG).show()
        return
    }
    val themeState = configuration.themeState(catalog)
    dikcizLogger.info(
        EVENT_THEME_CATALOGUE_LOADED,
        mapOf(
            FIELD_THEME_COUNT to catalog.themes.size,
            FIELD_REJECTED_THEME_COUNT to catalog.rejectedThemeCount,
            FIELD_THEME_STATE to themeState.persistedValue,
        ),
    )
    if (catalog.rejectedThemeCount > NO_REJECTED_THEMES) {
        dikcizLogger.warn(
            EVENT_THEME_CATALOGUE_REJECTED,
            mapOf(FIELD_REJECTED_THEME_COUNT to catalog.rejectedThemeCount),
        )
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(createSettingsSectionHeading(getString(R.string.dikciz_theme_current_title)))
        addView(TextView(this@showThemePicker).apply {
            text = themeSelectionDescription(configuration, catalog)
            contentDescription = text
        })
        addView(createSettingsSectionHeading(getString(R.string.dikciz_theme_available_title)))
    }
    if (catalog.themes.isEmpty()) {
        form.addView(TextView(this).apply {
            text = getString(R.string.dikciz_theme_none_available)
            contentDescription = text
        })
    }
    lateinit var dialog: AlertDialog
    catalog.themes.forEach { theme ->
        form.addView(Button(this).apply {
            text = theme.title
            contentDescription = getString(R.string.dikciz_theme_apply_description, theme.title)
            setOnClickListener {
                val didApply = withSettingsBackPreserved {
                    updateConfiguration { current -> current.applyTheme(theme) }
                }
                if (!didApply) {
                    dikcizLogger.warn(
                        EVENT_THEME_APPLY_REJECTED,
                        mapOf(FIELD_THEME_ID to theme.id),
                    )
                    return@setOnClickListener
                }
                dikcizLogger.info(
                    EVENT_THEME_APPLIED,
                    mapOf(
                        FIELD_THEME_ID to theme.id,
                        FIELD_PAGE_COUNT to configuration.pages.size,
                        FIELD_WIDGET_COUNT to configuration.themeWidgetCount(),
                    ),
                )
                if (!popSettingsBack()) dialog.dismiss()
            }
            registerAutomationView(themeSemanticID(theme.id), this)
        })
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_theme_picker_title)
        .setView(form)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack) {
        clearThemeAutomationViews()
        publishAutomationUIRendered()
        onDismiss()
    }
}

internal fun DikcizHomeActivity.saveSettingsPages(
    titleInputs: Map<String, EditText>,
): Boolean {
    val blank = titleInputs.values.firstOrNull { it.text.isBlank() }
    if (blank != null) {
        blank.error = getString(R.string.dikciz_page_title_blank)
        blank.requestFocus()
        Toast.makeText(
            this,
            R.string.dikciz_page_title_blank,
            Toast.LENGTH_LONG,
        ).show()
        return false
    }
    val titles = titleInputs.mapValues { (_, input) -> input.text.toString().trim() }
    val didSave = updateConfiguration { currentConfiguration ->
        currentConfiguration.copy(
            pages = currentConfiguration.pages.map { page ->
                page.copy(title = titles[page.id].orEmpty())
            },
        )
    }
    if (didSave) {
        dikcizLogger.info(
            EVENT_SETTINGS_PAGES_SAVED,
            mapOf(FIELD_PAGE_COUNT to titleInputs.size),
        )
    }
    return didSave
}

internal fun DikcizHomeActivity.saveSettingsGrid(gridInputs: Map<DikcizGridSetting, EditText>) {
    val configuration = homeConfiguration ?: return
    var candidate = configuration.nativeGrid
    gridInputs.forEach { (setting, input) ->
        val value = input.text.toString().trim().toIntOrNull()
        if (value == null || value < setting.minimum || value > setting.maximum) {
            dikcizLogger.warn(
                EVENT_PAGE_GRID_REJECTED,
                mapOf(
                    FIELD_REASON to REASON_GRID_VALUE_OUT_OF_RANGE,
                    FIELD_SETTING to setting.persistedValue,
                ),
            )
            val message = getString(
                R.string.dikciz_settings_grid_value_invalid,
                getString(setting.labelResourceID),
                setting.minimum,
                setting.maximum,
            )
            input.error = message
            input.requestFocus()
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            return
        }
        input.error = null
        candidate = setting.write(candidate, value)
    }
    applyNativeGrid(candidate)
}

/**
 * Applies a page grid for every page at once.
 *
 * Reflows widgets and evicts overflow before saving the complete configuration.
 */

internal fun DikcizHomeActivity.showResetConfirmation(settingsBack: SettingsBack = SettingsBack.Clear) {
    // P1.5 RB5: reset confirm shows exact quarantined count.
    val quarantinedCount =
        homeConfiguration?.quarantineReport?.items?.size ?: 0
    val message = getString(R.string.dikciz_reset_message) +
        if (quarantinedCount > 0) {
            "\n\n" + getString(
                R.string.frecency_quarantine_discard_confirm,
                quarantinedCount,
            )
        } else {
            ""
        }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_reset_title)
        .setMessage(message)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.dikciz_reset_confirm) { _, _ -> resetDikcizHome() }
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let { resetButton ->
            registerAutomationView(SEMANTIC_SETTINGS_RESET_CONFIRM, resetButton)
            publishAutomationUIRendered()
        }
    }
    showActiveDialog(
        dialog,
        settingsBack = settingsBack,
        positiveRole = DikcizButtonRole.Destructive,
    ) {
        automationViews.remove(SEMANTIC_SETTINGS_RESET_CONFIRM)
        publishAutomationUIRendered()
    }
}

internal fun DikcizHomeActivity.showEditSuggestionsWidgetDialog(
    widget: SuggestionsHomeWidget,
) {
    val titleInput = EditText(this).apply {
        hint = getString(R.string.dikciz_dialog_title_hint)
        contentDescription = getString(
            R.string.dikciz_dialog_suggestions_title_input,
        )
        setText(widget.title)
        setSelectAllOnFocus(true)
    }
    val whyLabelsInput = SwitchCompat(this).apply {
        text = getString(
            R.string.dikciz_dialog_suggestions_show_why_labels,
        )
        contentDescription = text
        isChecked = widget.showWhyLabels
    }
    // Dynamic Frequent for this widget only (SURF-CFG):
    // same ranking field MCP widgetManage patch writes.
    val dynamicRankingInput = SwitchCompat(this).apply {
        text = getString(
            R.string.dikciz_dialog_suggestions_dynamic_ranking,
        )
        contentDescription = text
        isChecked =
            widget.ranking == DikcizSuggestionsRanking.Dynamic
    }
    // Shape A grid (P4-T1b): same layoutMode field MCP
    // widgetManage patch writes.
    val gridLayoutInput = SwitchCompat(this).apply {
        text = getString(R.string.dikciz_p4_grid_layout)
        contentDescription = text
        isChecked = widget.layoutMode ==
            DikcizSuggestionsLayoutMode.Grid
    }
    // Auto (null) derives the count from the span; an
    // explicit cap only ever lowers it.
    val countOptions: List<Int?> = listOf(null) +
        (DikcizSuggestionsWidgetCodec.MINIMUM_MAX_COUNT..
            dikcizSuggestionMaxCountCap(widget.layoutMode))
            .toList()
    val countButtons = countOptions.associateWith { count ->
        RadioButton(this).apply {
            id = View.generateViewId()
            text = if (count == null) {
                getString(
                    R.string.dikciz_dialog_suggestions_count_auto,
                    dikcizSuggestionWidgetCapacity(
                        widget.cell.columnSpan,
                        widget.cell.rowSpan,
                        widget.columns,
                        widget.layoutMode,
                    ),
                )
            } else {
                count.toString()
            }
            contentDescription = getString(
                R.string.dikciz_dialog_suggestions_count_option,
                text,
            )
            isChecked = widget.maxCount == count
        }
    }
    val optionsControls = createWidgetOptionsControls(
        DikcizWidgetOptionsCodec.optionsOf(widget),
        includeColumns = true,
    )
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            standardPadding(), NO_PADDING,
            standardPadding(), NO_PADDING,
        )
        addView(titleInput)
        addView(whyLabelsInput)
        addView(dynamicRankingInput)
        addView(gridLayoutInput)
        addView(TextView(this@showEditSuggestionsWidgetDialog).apply {
            text = getString(R.string.dikciz_p4_grid_layout_hint)
            contentDescription = text
            setTextColor(getColor(R.color.dikciz_muted_foreground))
        })
        addView(TextView(this@showEditSuggestionsWidgetDialog).apply {
            text = getString(
                R.string
                    .dikciz_dialog_suggestions_dynamic_ranking_hint,
            )
            contentDescription = text
            setTextColor(getColor(R.color.dikciz_muted_foreground))
        })
        addView(optionsControls.view)
        addView(
            createSettingsSectionHeading(
                getString(
                    R.string.dikciz_dialog_suggestions_max_count,
                ),
            ),
        )
        addView(RadioGroup(this@showEditSuggestionsWidgetDialog).apply {
            orientation = RadioGroup.VERTICAL
            contentDescription = getString(
                R.string.dikciz_dialog_suggestions_max_count,
            )
            countButtons.values.forEach(::addView)
        })
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_dialog_edit_suggestions)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.dikciz_dialog_save, null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener {
                val maxCount = countButtons.entries
                    .firstOrNull { (_, button) -> button.isChecked }
                    ?.key
                if (!updateSelectedPage { page ->
                        page.replaceWidget(widget.id) { current ->
                            (current as SuggestionsHomeWidget).copy(
                                title = titleInput.text.toString(),
                                showWhyLabels =
                                    whyLabelsInput.isChecked,
                                maxCount = maxCount?.coerceAtMost(
                                    dikcizSuggestionMaxCountCap(
                                        if (gridLayoutInput.isChecked) {
                                            DikcizSuggestionsLayoutMode.Grid
                                        } else {
                                            null
                                        },
                                    ),
                                ),
                                columns = optionsControls.columns(),
                                iconSizeDp =
                                    optionsControls.iconSizeDp(),
                                showLabels =
                                    optionsControls.showLabels(),
                                ranking = if (
                                    dynamicRankingInput.isChecked
                                ) {
                                    DikcizSuggestionsRanking.Dynamic
                                } else {
                                    null
                                },
                                layoutMode = if (
                                    gridLayoutInput.isChecked
                                ) {
                                    DikcizSuggestionsLayoutMode.Grid
                                } else {
                                    null
                                },
                            )
                        }
                    }
                ) {
                    return@setOnClickListener
                }
                dialog.dismiss()
            }
    }
    showActiveDialog(
        dialog,
        onShown = {
            clearWidgetEditorAutomationViews()
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(
                    widget.id, SEMANTIC_EDITOR_TITLE,
                ),
                titleInput,
            )
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(
                    widget.id, SEMANTIC_EDITOR_SHOW_WHY_LABELS,
                ),
                whyLabelsInput,
            )
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(
                    widget.id, SEMANTIC_EDITOR_RANKING,
                ),
                dynamicRankingInput,
            )
            registerWidgetOptionsControls(widget.id, optionsControls)
            countButtons.forEach { (count, button) ->
                registerWidgetEditorAutomationView(
                    widgetEditorSemanticID(
                        widget.id,
                        "$SEMANTIC_EDITOR_MAX_COUNT" +
                            "$SEMANTIC_WIDGET_ACTION_SEPARATOR" +
                            (count?.toString() ?: "auto"),
                    ),
                    button,
                )
            }
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(
                    widget.id, SEMANTIC_EDITOR_SAVE,
                ),
                dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            )
        },
        onDismiss = this@showEditSuggestionsWidgetDialog::clearWidgetEditorAutomationViews,
    )
}

internal fun DikcizHomeActivity.showEditCategoriesWidgetDialog(
    widget: CategoriesHomeWidget,
) {
    val titleInput = EditText(this).apply {
        hint = getString(R.string.dikciz_dialog_title_hint)
        contentDescription = getString(
            R.string.dikciz_dialog_categories_title_input,
        )
        setText(widget.title)
        setSelectAllOnFocus(true)
    }
    val showSearchInput = SwitchCompat(this).apply {
        text = getString(
            R.string.dikciz_dialog_categories_show_search,
        )
        contentDescription = text
        isChecked = widget.showSearch
    }
    // Auto (null) = one row of the effective column count.
    val countOptions: List<Int?> = listOf(null, 0, 4, 8, 12, 16)
    val countButtons = countOptions.associateWith { count ->
        RadioButton(this).apply {
            id = View.generateViewId()
            text = if (count == null) {
                getString(
                    R.string.dikciz_dialog_categories_top_auto,
                )
            } else {
                count.toString()
            }
            contentDescription = getString(
                R.string.dikciz_dialog_categories_top_option,
                text,
            )
            isChecked = widget.topCount == count
        }
    }
    val optionsControls = createWidgetOptionsControls(
        DikcizWidgetOptionsCodec.optionsOf(widget),
        includeColumns = true,
    )
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(
            standardPadding(), NO_PADDING,
            standardPadding(), NO_PADDING,
        )
        addView(titleInput)
        addView(showSearchInput)
        addView(optionsControls.view)
        addView(
            createSettingsSectionHeading(
                getString(
                    R.string.dikciz_dialog_categories_top_count,
                ),
            ),
        )
        addView(RadioGroup(this@showEditCategoriesWidgetDialog).apply {
            orientation = RadioGroup.VERTICAL
            contentDescription = getString(
                R.string.dikciz_dialog_categories_top_count,
            )
            countButtons.values.forEach(::addView)
        })
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_dialog_edit_categories)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.dikciz_dialog_save, null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener {
                val topCount = countButtons.entries
                    .firstOrNull { (_, button) -> button.isChecked }
                    ?.key
                if (!updateSelectedPage { page ->
                        page.replaceWidget(widget.id) { current ->
                            (current as CategoriesHomeWidget).copy(
                                title = titleInput.text.toString(),
                                showSearch =
                                    showSearchInput.isChecked,
                                topCount = topCount,
                                columns = optionsControls.columns(),
                                iconSizeDp =
                                    optionsControls.iconSizeDp(),
                                showLabels =
                                    optionsControls.showLabels(),
                            )
                        }
                    }
                ) {
                    return@setOnClickListener
                }
                dialog.dismiss()
            }
    }
    showActiveDialog(
        dialog,
        onShown = {
            clearWidgetEditorAutomationViews()
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(
                    widget.id, SEMANTIC_EDITOR_TITLE,
                ),
                titleInput,
            )
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(
                    widget.id, SEMANTIC_EDITOR_SHOW_SEARCH,
                ),
                showSearchInput,
            )
            registerWidgetOptionsControls(widget.id, optionsControls)
            countButtons.forEach { (count, button) ->
                registerWidgetEditorAutomationView(
                    widgetEditorSemanticID(
                        widget.id,
                        "$SEMANTIC_EDITOR_TOP_COUNT" +
                            "$SEMANTIC_WIDGET_ACTION_SEPARATOR" +
                            (count?.toString() ?: "auto"),
                    ),
                    button,
                )
            }
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(
                    widget.id, SEMANTIC_EDITOR_SAVE,
                ),
                dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            )
        },
        onDismiss = this@showEditCategoriesWidgetDialog::clearWidgetEditorAutomationViews,
    )
}

internal fun DikcizHomeActivity.showEditAppWidgetDialog(widget: AppHomeWidget) {
    val titleInput = EditText(this).apply {
        hint = getString(R.string.dikciz_dialog_title_hint)
        contentDescription = getString(R.string.dikciz_dialog_app_widget_title_input)
        setText(widget.title)
        setSelectAllOnFocus(true)
    }
    val displayStyleButtons = AppWidgetDisplayStyle.entries.associateWith { displayStyle ->
        RadioButton(this).apply {
            id = View.generateViewId()
            text = appWidgetDisplayStyleLabel(displayStyle)
            contentDescription = getString(
                R.string.dikciz_dialog_app_widget_display_style_option,
                appWidgetDisplayStyleLabel(displayStyle),
            )
            isChecked = widget.displayStyle == displayStyle
        }
    }
    val optionsControls = createWidgetOptionsControls(
        DikcizWidgetOptionsCodec.optionsOf(widget),
        includeColumns = false,
    )
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(titleInput)
        addView(createSettingsSectionHeading(getString(R.string.dikciz_dialog_app_widget_display_style)))
        addView(RadioGroup(this@showEditAppWidgetDialog).apply {
            orientation = RadioGroup.VERTICAL
            contentDescription = getString(R.string.dikciz_dialog_app_widget_display_style)
            displayStyleButtons.values.forEach(::addView)
        })
        addView(optionsControls.view)
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_dialog_edit_app)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setNeutralButton(R.string.dikciz_dialog_retarget_app, null)
        .setPositiveButton(R.string.dikciz_dialog_save, null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            dialog.dismiss()
            showAppShortcutRetargetPicker(widget)
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val displayStyle = displayStyleButtons.entries
                .firstOrNull { (_, button) -> button.isChecked }
                ?.key
                ?: widget.displayStyle
            if (!updateSelectedPage { page ->
                    page.replaceWidget(widget.id) { currentWidget ->
                        (currentWidget as AppHomeWidget).copy(
                            title = titleInput.text.toString(),
                            displayStyle = displayStyle,
                            iconSizeDp = optionsControls.iconSizeDp(),
                            showLabels = optionsControls.showLabels(),
                        )
                    }
                }
            ) {
                return@setOnClickListener
            }
            dikcizLogger.info(
                EVENT_APP_WIDGET_EDITED,
                mapOf(
                    FIELD_DISPLAY_STYLE to displayStyle.persistedValue,
                    FIELD_WIDGET_ID to widget.id,
                ),
            )
            dialog.dismiss()
        }
    }
    showActiveDialog(
        dialog,
        onShown = {
            clearWidgetEditorAutomationViews()
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_TITLE),
                titleInput,
            )
            displayStyleButtons.forEach { (displayStyle, button) ->
                registerWidgetEditorAutomationView(
                    widgetEditorDisplayStyleSemanticID(widget.id, displayStyle),
                    button,
                )
            }
            registerWidgetOptionsControls(widget.id, optionsControls)
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_RETARGET),
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL),
            )
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_SAVE),
                dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            )
        },
        onDismiss = this@showEditAppWidgetDialog::clearWidgetEditorAutomationViews,
    )
}

internal fun DikcizHomeActivity.showEditAppGroupDialog(widget: AppGroupHomeWidget) {
    showAppGroupDialog(null, widget)
}

internal fun DikcizHomeActivity.showAppGroupDialog(
    target: WidgetInsertionTarget?,
    existingWidget: AppGroupHomeWidget?,
) {
    val configuration = homeConfiguration ?: return
    val titleInput = EditText(this).apply {
        hint = getString(R.string.dikciz_dialog_title_hint)
        contentDescription = getString(R.string.dikciz_dialog_app_group_title_input)
        setText(existingWidget?.title ?: getString(R.string.dikciz_app_group_widget_title))
        setSelectAllOnFocus(true)
    }
    val hidden = configuration.frecency.hiddenPackages
    val selectableApplications = launchableApps()
        .filter { it.component.packageName !in hidden }
        .mapNotNull { application ->
        val component = application.component.flattenToShortString()
        if (component.length > configuration.limits.maxComponentCharacters) {
            null
        } else {
            application to component
        }
    }
    val selection = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    val checkboxes = selectableApplications.map { (application, component) ->
        CheckBox(this).apply {
            text = application.label
            contentDescription = getString(
                R.string.dikciz_dialog_app_group_member_input,
                application.label,
            )
            isChecked = component in existingWidget?.components.orEmpty()
            selection.addView(this)
        } to component
    }
    val visibleComponents = checkboxes.map { (_, component) -> component }.toSet()
    val autoSortCheckbox = CheckBox(this).apply {
        text = "Auto-sort members by use"
        contentDescription = "Auto-sort group members by frecency and prediction"
        isChecked = existingWidget?.autoSort
            ?: configuration.chrome.groupAutoSort
    }
    val optionsControls = createWidgetOptionsControls(
        existingWidget?.let {
            DikcizWidgetOptionsCodec.optionsOf(it)
        } ?: DikcizWidgetOptions(),
        includeColumns = true,
    )
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(titleInput)
        addView(autoSortCheckbox)
        addView(optionsControls.view)
        addView(TextView(this@showAppGroupDialog).apply {
            text = getString(R.string.dikciz_dialog_app_group_members)
        })
        addView(ScrollView(this@showAppGroupDialog).apply { addView(selection) })
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(
            if (existingWidget == null) {
                R.string.dikciz_dialog_add_app_group
            } else {
                R.string.dikciz_dialog_edit_app_group
            },
        )
        .setView(form)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.dikciz_dialog_save, null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val components = buildList {
                existingWidget?.components
                    ?.filterNot(visibleComponents::contains)
                    ?.let(::addAll)
                checkboxes.forEach { (checkbox, component) ->
                    if (checkbox.isChecked) {
                        add(component)
                    }
                }
            }
            if (components.isEmpty() || components.size > AppGroupLimits.MAXIMUM_COMPONENTS) {
                Toast.makeText(this, R.string.dikciz_app_group_rejected, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            if (existingWidget == null) {
                val insertionTarget = target ?: return@setOnClickListener
                val widgetID = newWidgetIDOrShowError(titleInput.text.toString())
                    ?: return@setOnClickListener
                val appGroup = AppGroupHomeWidget(
                    id = widgetID,
                    title = titleInput.text.toString(),
                    components = components,
                    autoSort = autoSortCheckbox.isChecked,
                    columns = optionsControls.columns(),
                    iconSizeDp = optionsControls.iconSizeDp(),
                    showLabels = optionsControls.showLabels(),
                    enabled = true,
                    cell = requestedCell(DikcizWidgetSpans.appGroup(nativeGrid())),
                )
                if (insertWidget(insertionTarget, appGroup)) {
                    dikcizLogger.info(
                        EVENT_APP_GROUP_CREATED,
                        mapOf(FIELD_COMPONENT_COUNT to components.size),
                    )
                    dialog.dismiss()
                }
                return@setOnClickListener
            }
            if (updateSelectedPage { page ->
                    page.replaceWidget(existingWidget.id) { currentWidget ->
                        (currentWidget as AppGroupHomeWidget).copy(
                            title = titleInput.text.toString(),
                            components = components,
                            autoSort = autoSortCheckbox.isChecked,
                            columns = optionsControls.columns(),
                            iconSizeDp = optionsControls.iconSizeDp(),
                            showLabels = optionsControls.showLabels(),
                        )
                    }
                }
            ) {
                dikcizLogger.info(
                    EVENT_APP_GROUP_EDITED,
                    mapOf(
                        FIELD_COMPONENT_COUNT to components.size,
                        FIELD_WIDGET_ID to existingWidget.id,
                    ),
                )
                dialog.dismiss()
            }
        }
    }
    showActiveDialog(
        dialog,
        onShown = {
            clearWidgetEditorAutomationViews()
            existingWidget?.let { widget ->
                registerWidgetEditorAutomationView(
                    widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_TITLE),
                    titleInput,
                )
                registerWidgetOptionsControls(widget.id, optionsControls)
                registerWidgetEditorAutomationView(
                    widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_SAVE),
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE),
                )
            }
        },
        onDismiss = this@showAppGroupDialog::clearWidgetEditorAutomationViews,
    )
}

internal fun DikcizHomeActivity.showAppShortcutRetargetPicker(widget: AppHomeWidget) {
    val pickerID = appRetargetPickerSemanticID(widget.id)
    val queryInput = EditText(this).apply {
        hint = getString(R.string.dikciz_widget_picker_search)
        contentDescription = getString(R.string.dikciz_widget_picker_search)
    }
    val categoryContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(queryInput)
        addView(ScrollView(this@showAppShortcutRetargetPicker).apply {
            addView(categoryContainer)
        })
    }
    lateinit var dialog: AlertDialog
    fun retarget(application: DikcizLaunchableApp) {
        val component = appShortcutComponent(application) ?: return
        if (!updateSelectedPage { page ->
                page.replaceWidget(widget.id) { currentWidget ->
                    (currentWidget as AppHomeWidget).copy(component = component)
                }
            }
        ) {
            return
        }
        dikcizLogger.info(
            EVENT_APP_SHORTCUT_RETARGETED,
            mapOf(
                FIELD_COMPONENT_PACKAGE to application.component.packageName,
                FIELD_WIDGET_ID to widget.id,
            ),
        )
        dialog.dismiss()
    }
    fun renderCategories(query: String) {
        clearPrimaryWidgetPickerAutomationViews()
        registerWidgetPickerAutomationView(pickerSearchSemanticID(pickerID), queryInput)
        categoryContainer.removeAllViews()
        widgetPickerCatalogue.appShortcutPickerCategories().forEach { category ->
            val matchingEntries = category.entries.filter { entry ->
                widgetPickerCatalogue.categoryMatchesQuery(category, entry, query)
            }
            if (matchingEntries.isEmpty()) {
                return@forEach
            }
            addWidgetPickerCategory(
                categoryContainer,
                pickerID,
                category,
                matchingEntries,
                query.isNotBlank(),
                R.string.dikciz_dialog_retarget_app_entry,
            ) { entry ->
                val application = (entry as? AppWidgetPickerEntry)?.application ?: return@addWidgetPickerCategory
                retarget(application)
            }
        }
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_dialog_retarget_app)
        .setView(form)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    queryInput.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(value: CharSequence?, start: Int, count: Int, after: Int) = Unit

        override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) {
            renderCategories(value?.toString().orEmpty())
        }

        override fun afterTextChanged(value: Editable?) = Unit
    })
    showActiveDialog(
        dialog,
        onShown = { renderCategories(EMPTY_QUERY) },
        onDismiss = this@showAppShortcutRetargetPicker::clearPrimaryWidgetPickerAutomationViews,
    )
}

internal fun DikcizHomeActivity.showEditProviderWidgetDialog(widget: ProviderHomeWidget) {
    val titleInput = EditText(this).apply {
        hint = getString(R.string.dikciz_dialog_title_hint)
        contentDescription = getString(R.string.dikciz_dialog_provider_widget_title_input)
        setText(widget.title)
        setSelectAllOnFocus(true)
    }
    val providerInfo = providerInfoFor(widget)
    val dialogBuilder = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_dialog_edit_provider)
        .setView(titleInput)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.dikciz_dialog_save, null)
    if (providerInfo?.configure != null) {
        dialogBuilder.setNeutralButton(R.string.dikciz_dialog_reconfigure_provider, null)
    }
    val dialog = dialogBuilder.create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            dialog.dismiss()
            requestProviderReconfiguration(widget, providerInfo)
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (!updateSelectedPage { page ->
                    page.replaceWidget(widget.id) { currentWidget ->
                        (currentWidget as ProviderHomeWidget).copy(
                            title = titleInput.text.toString(),
                        )
                    }
                }
            ) {
                return@setOnClickListener
            }
            dikcizLogger.info(EVENT_PROVIDER_WIDGET_EDITED, mapOf(FIELD_WIDGET_ID to widget.id))
            dialog.dismiss()
        }
    }
    showActiveDialog(
        dialog,
        onShown = {
            clearWidgetEditorAutomationViews()
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_TITLE),
                titleInput,
            )
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.let { reconfigureButton ->
                registerWidgetEditorAutomationView(
                    widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_RECONFIGURE),
                    reconfigureButton,
                )
            }
            registerWidgetEditorAutomationView(
                widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_SAVE),
                dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            )
        },
        onDismiss = this@showEditProviderWidgetDialog::clearWidgetEditorAutomationViews,
    )
}

internal fun DikcizHomeActivity.showWidgetPicker(page: HomePage, insertionIndex: Int) {
    showWidgetPicker(
        target = WidgetInsertionTarget(page.id, insertionIndex),
        deletablePage = page,
    )
}

internal fun DikcizHomeActivity.showWidgetPicker(
    target: WidgetInsertionTarget,
    deletablePage: HomePage? = null,
) {
    val targetPage = homeConfiguration?.pages?.firstOrNull { it.id == target.pageID } ?: return
    if (targetPage.locked) {
        return
    }
    val packages = loadHtmlWidgetPickerPackages()
    val pickerID = widgetPickerSemanticID(target.pageID)
    val isTargetPageFull = isPageFull(targetPage)
    val pageFullNotice = TextView(this).apply {
        contentDescription = text
        setTextColor(getColor(R.color.dikciz_muted_foreground))
    }
    val queryInput = EditText(this).apply {
        hint = getString(R.string.dikciz_widget_picker_search)
        contentDescription = getString(R.string.dikciz_widget_picker_search)
        visibility = if (isTargetPageFull) View.GONE else View.VISIBLE
    }
    val categoryContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(pageFullNotice)
        addView(queryInput)
        addView(ScrollView(this@showWidgetPicker).apply {
            addView(categoryContainer)
        })
    }
    lateinit var dialog: AlertDialog
    fun selectEntry(entry: WidgetPickerEntry) {
        dialog.dismiss()
        when (entry) {
            is NativeWidgetPickerEntry -> when (entry.type) {
                NativeWidgetType.Html -> addEmptyHtmlWidget(target)
                NativeWidgetType.Suggestions -> addSuggestionsWidget(target)
                NativeWidgetType.Categories -> addCategoriesWidget(target)
            }
            is HtmlWidgetPickerEntry -> showHtmlWidgetPackagePreview(target, entry.packageValue)
            is AppWidgetPickerEntry -> addAppShortcut(target, entry.application)
            is ProviderWidgetPickerEntry -> beginProviderWidgetAddition(target, entry.providerInfo)
        }
    }
    fun renderCategories(query: String) {
        clearPrimaryWidgetPickerAutomationViews()
        registerWidgetPickerAutomationView(pickerSearchSemanticID(pickerID), queryInput)
        categoryContainer.removeAllViews()
        val currentPage = homeConfiguration?.pages?.firstOrNull { it.id == target.pageID }
        if (currentPage == null || isPageFull(currentPage)) {
            // Naming the reason here is the point: the user must not walk a package
            // chain only to be refused at the end.
            pageFullNotice.text = getString(R.string.dikciz_grid_page_full)
            pageFullNotice.contentDescription = pageFullNotice.text
            pageFullNotice.visibility = View.VISIBLE
            registerWidgetPickerAutomationView(
                pickerPageFullSemanticID(pickerID),
                pageFullNotice,
            )
            dikcizLogger.info(
                EVENT_WIDGET_PICKER_PAGE_FULL,
                mapOf(FIELD_PAGE_ID to target.pageID),
            )
            return
        }
        pageFullNotice.visibility = View.GONE
        widgetPickerCatalogue.widgetPickerCategories(packages).forEach { category ->
            val matchingEntries = category.entries.filter { entry ->
                widgetPickerCatalogue.categoryMatchesQuery(category, entry, query)
            }
            val matchingApplications = category.applications.filter { application ->
                widgetPickerCatalogue.applicationMatchesQuery(category, application, query)
            }
            if (matchingEntries.isEmpty() && matchingApplications.isEmpty()) {
                return@forEach
            }
            if (matchingApplications.isNotEmpty()) {
                addWidgetPickerApplicationCategory(
                    categoryContainer,
                    pickerID,
                    category,
                    matchingApplications,
                    query.isNotBlank(),
                    onEntrySelected = ::selectEntry,
                )
                return@forEach
            }
            addWidgetPickerCategory(
                categoryContainer,
                pickerID,
                category,
                matchingEntries,
                query.isNotBlank(),
                onEntrySelected = ::selectEntry,
            )
        }
        if (deletablePage?.widgets?.isEmpty() == true) {
            categoryContainer.addView(Button(this).apply {
                DikcizUiStyle.button(this)
                text = getString(R.string.dikciz_delete_empty_page)
                setOnClickListener {
                    dialog.dismiss()
                    deletePage(deletablePage)
                }
            })
        }
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_widget_picker_title)
        .setView(form)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    queryInput.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(value: CharSequence?, start: Int, count: Int, after: Int) = Unit

        override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) {
            renderCategories(value?.toString().orEmpty())
        }

        override fun afterTextChanged(value: Editable?) = Unit
    })
    dikcizLogger.info(
        EVENT_WIDGET_PICKER_OPENED,
        mapOf(FIELD_INSERTION_TARGET to target::class.simpleName.orEmpty()),
    )
    showActiveDialog(
        dialog,
        onShown = { renderCategories(EMPTY_QUERY) },
        onDismiss = this@showWidgetPicker::clearPrimaryWidgetPickerAutomationViews,
    )
}

/**
 * Pop to the parent settings page. Reopen is posted so it never
 * runs inside cancel/dismiss/render reentrancy. Returns false at
 * the root (Back then exits settings as before).
 */

internal fun DikcizHomeActivity.popSettingsBack(): Boolean {
    val reopen = settingsBackStack.pop() ?: return false
    suppressSettingsBackClear = true
    activeDialog?.dismiss()
    suppressSettingsBackClear = false
    mainHandler.post { reopen() }
    return true
}

/** Run a config mutation (which renders and clears the stack)
 *  without losing the settings ancestor chain. */

internal fun <T> DikcizHomeActivity.withSettingsBackPreserved(block: () -> T): T {
    val snapshot = settingsBackStack.snapshot()
    val result = block()
    settingsBackStack.restore(snapshot)
    return result
}

internal fun DikcizHomeActivity.showActiveDialog(
    dialog: AlertDialog,
    hiddenPackage: String? = null,
    policyDialog: Boolean = false,
    settingsBack: SettingsBack = SettingsBack.Clear,
    positiveRole: DikcizButtonRole? = null,
    neutralRole: DikcizButtonRole = DikcizButtonRole.Neutral,
    onShown: () -> Unit = {},
    onDismiss: () -> Unit = {},
) {
    // Self-refresh preservation: a settings page that re-shows
    // itself (policy/data/tsnet after an action) replaces the
    // dialog wholesale, which used to reset scroll and focus
    // to the top. Capture both from the outgoing dialog and
    // restore them when the incoming dialog re-registers the
    // same focused semantic ID. Only a self-refresh qualifies
    // (SettingsBack.Keep with an outgoing dialog still up):
    // navigating to another page (To/Clear, or a Keep
    // sub-dialog with a different title) must not inherit the
    // previous page's scroll or steal focus, and the restored
    // view must be a descendant of the incoming dialog.
    val outgoing = activeDialog
        .takeIf { settingsBack == SettingsBack.Keep }
    val outgoingTitle = outgoing?.let(::dialogTitleText)
    val outgoingFocusedID = outgoing?.window?.decorView?.findFocus()
        ?.let { focused ->
            automationViews.entries
                .firstOrNull { it.value === focused }?.key
        }
    val outgoingScrollY = outgoing?.window?.decorView
        ?.let { findFirstScrollView(it)?.scrollY }
    suppressSettingsBackClear = true
    activeDialog?.dismiss()
    suppressSettingsBackClear = false
    settingsBackStack.apply(settingsBack)
    activeDialog = dialog
    activeDialogHiddenPackage = hiddenPackage
    activeDialogReferencesHidden = false
    activeDialogIsPolicy = policyDialog
    if (policyDialog) {
        securityDialogShownAtUptime = SystemClock.uptimeMillis()
    }
    if (!policyDialog) {
        // A non-policy dialog replaces the policy dialog: its
        // semantic views are stale from this moment.
        deregisterPolicySemanticViews()
    }
    dialog.setOnCancelListener { popSettingsBack() }
    dialog.setOnDismissListener {
        if (activeDialog === dialog && !suppressSettingsBackClear) {
            // Close/Cancel button or programmatic dismiss exits
            // settings entirely; replacement and Back-pop are
            // suppressed above and keep the stack.
            settingsBackStack.clear()
        }
        if (activeDialog === dialog) {
            automationViews.remove(SEMANTIC_DIALOG_CLOSE)
            deregisterPolicySemanticViews()
        }
        onDismiss()
        if (activeDialog === dialog) {
            activeDialog = null
            activeDialogHiddenPackage = null
            activeDialogReferencesHidden = false
            activeDialogIsPolicy = false
        }
        publishAutomationUIRendered()
    }
    dialog.show()
    DikcizDialogs.style(dialog, positiveRole, neutralRole)
    registerDialogCloseAutomationView(dialog)
    // Dialog bounds settle after the first layout pass, which
    // can follow the publish below; republish on layout (and
    // once posted) so the published whole-dialog rectangle is
    // the drawn one, never a pre-layout empty/stale rect.
    dialog.window?.decorView?.let { decor ->
        decor.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (activeDialog === dialog) publishHiddenAppProtection()
        }
        decor.post {
            if (activeDialog === dialog) publishHiddenAppProtection()
        }
    }
    onShown()
    if (outgoingFocusedID != null && outgoingScrollY != null &&
        outgoingTitle != null
    ) {
        val restored = automationViews[outgoingFocusedID]
        if (restored != null) {
            dialog.window?.decorView?.post {
                if (activeDialog !== dialog) return@post
                val decor = dialog.window?.decorView ?: return@post
                // Same dialog (same title on a Keep refresh)
                // and the restored view inside it; otherwise
                // this is a different page and scroll/focus
                // start fresh.
                if (dialogTitleText(dialog) != outgoingTitle) {
                    return@post
                }
                if (!isDescendantOf(restored, decor)) return@post
                findFirstScrollView(decor)
                    ?.scrollTo(NO_PADDING, outgoingScrollY)
                restored.requestFocus()
            }
        }
    }
    publishAutomationUIRendered()
}

internal fun DikcizHomeActivity.registerDialogCloseAutomationView(dialog: AlertDialog) {
    dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.let { closeButton ->
        registerAutomationView(SEMANTIC_DIALOG_CLOSE, closeButton)
    }
}

@SuppressLint("SetJavaScriptEnabled")
internal fun DikcizHomeActivity.showHtmlWidgetPackagePreview(
    target: WidgetInsertionTarget,
    packageValue: DikcizHtmlWidgetPackage,
) {
    val pickerID = htmlWidgetPackagePickerSemanticID(target.pageID)
    val preview = WebView(this).apply {
        setBackgroundColor(Color.TRANSPARENT)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = false
        android.webkit.CookieManager.getInstance().setAcceptCookie(false)
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.blockNetworkLoads = true
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                return true
            }
        }
        loadDataWithBaseURL(
            "${DikcizWidgetOrigin.origin(DikcizWidgetOriginKind.Preview, packageValue.id)}" +
            "/${packageValue.id}/$HTML_WIDGET_PREVIEW_DOCUMENT",
            htmlWidgetPreviewDocument(packageValue),
            HTML_WIDGET_PREVIEW_MIME,
            HTML_WIDGET_PREVIEW_CHARSET,
            null,
        )
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(getString(R.string.dikciz_html_widget_preview_title, packageValue.title))
        .setView(preview)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.dikciz_html_widget_load, null)
        .create()
    dialog.setOnShowListener {
        val loadButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        loadButton.setOnClickListener {
            if (addHtmlWidget(target, packageValue)) {
                dialog.dismiss()
            }
        }
        registerWidgetPickerAutomationView(
            htmlWidgetPackageLoadSemanticID(pickerID, packageValue.id),
            loadButton,
        )
    }
    dikcizLogger.info(
        EVENT_HTML_WIDGET_PREVIEW_OPENED,
        mapOf(FIELD_PAGE_ID to target.pageID, FIELD_WIDGET_PACKAGE_ID to packageValue.id),
    )
    showActiveDialog(
        dialog,
        onDismiss = {
            preview.destroy()
            clearHtmlWidgetPackagePreviewAutomationViews()
        },
    )
}

internal fun DikcizHomeActivity.showHtmlWidgetManager(page: HomePage) {
    val widgets = page.widgets.filterIsInstance<HtmlHomeWidget>()
    val widgetButtons = mutableMapOf<HtmlHomeWidget, Button>()
    val content = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
    }
    if (widgets.isEmpty()) {
        content.addView(TextView(this).apply {
            text = getString(R.string.dikciz_html_widget_manager_empty)
            contentDescription = text
        })
    } else {
        widgets.forEach { widget ->
            content.addView(Button(this).apply {
                text = getString(
                    R.string.dikciz_widget_reference_label,
                    widget.title,
                    page.widgetAddress(widget).persistedValue,
                    widget.id,
                )
                contentDescription = text
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                isAllCaps = false
                setOnClickListener { showEditHtmlWidgetDialog(page.id, widget) }
                widgetButtons[widget] = this
            })
        }
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_html_widget_manager_title)
        .setView(ScrollView(this).apply { addView(content) })
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(
        dialog,
        onShown = {
            clearWidgetEditorAutomationViews()
            widgetButtons.forEach { (widget, button) ->
                registerWidgetEditorAutomationView(
                    widgetEditorSemanticID(widget.id, SEMANTIC_EDITOR_OPEN),
                    button,
                )
            }
        },
        onDismiss = this@showHtmlWidgetManager::clearWidgetEditorAutomationViews,
    )
}

internal fun DikcizHomeActivity.showEditHtmlWidgetDialog(pageID: String, widget: HtmlHomeWidget) {
    val currentWidget = homeConfiguration
        ?.pages
        ?.firstOrNull { page -> page.id == pageID }
        ?.findWidget(widget.id) as? HtmlHomeWidget ?: return
    val titleInput = EditText(this).apply {
        hint = getString(R.string.dikciz_dialog_title_hint)
        contentDescription = getString(R.string.dikciz_dialog_title_hint)
        setText(currentWidget.title)
        setSelectAllOnFocus(true)
        styleHtmlWidgetEditorInput(this, isSourceCode = false)
    }
    val htmlInput = EditText(this).apply {
        hint = getString(R.string.dikciz_html_widget_html_input)
        contentDescription = getString(R.string.dikciz_html_widget_html_input)
        minLines = HTML_WIDGET_SOURCE_MINIMUM_LINES
        maxLines = HTML_WIDGET_SOURCE_MAXIMUM_LINES
        setText(currentWidget.html)
        setSelectAllOnFocus(true)
        styleHtmlWidgetEditorInput(this, isSourceCode = true)
    }
    val cssInput = EditText(this).apply {
        hint = getString(R.string.dikciz_html_widget_css_input)
        contentDescription = getString(R.string.dikciz_html_widget_css_input)
        minLines = HTML_WIDGET_SOURCE_MINIMUM_LINES
        maxLines = HTML_WIDGET_SOURCE_MAXIMUM_LINES
        setText(currentWidget.css)
        setSelectAllOnFocus(true)
        styleHtmlWidgetEditorInput(this, isSourceCode = true)
    }
    val javascriptInput = EditText(this).apply {
        hint = getString(R.string.dikciz_html_widget_javascript_input)
        contentDescription = getString(R.string.dikciz_html_widget_javascript_input)
        minLines = HTML_WIDGET_SOURCE_MINIMUM_LINES
        maxLines = HTML_WIDGET_SOURCE_MAXIMUM_LINES
        setText(currentWidget.javascript)
        setSelectAllOnFocus(true)
        styleHtmlWidgetEditorInput(this, isSourceCode = true)
    }
    val stateInput = EditText(this).apply {
        hint = getString(R.string.dikciz_html_widget_state_input)
        contentDescription = getString(R.string.dikciz_html_widget_state_input)
        minLines = HTML_WIDGET_STATE_MINIMUM_LINES
        maxLines = HTML_WIDGET_SOURCE_MAXIMUM_LINES
        setText(currentWidget.serializedState)
        setSelectAllOnFocus(true)
        styleHtmlWidgetEditorInput(this, isSourceCode = true)
    }
    val autoFitHeightInput = CheckBox(this).apply {
        text = getString(R.string.dikciz_html_widget_auto_fit_height)
        contentDescription = text
        isChecked = currentWidget.heightMode == HtmlWidgetHeightMode.Content
    }
    val packageIDInput = EditText(this).apply {
        hint = getString(R.string.dikciz_html_widget_package_id_input)
        contentDescription = getString(R.string.dikciz_html_widget_package_id_input)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setText(currentWidget.id)
        setSelectAllOnFocus(true)
        styleHtmlWidgetEditorInput(this, isSourceCode = false)
    }
    val saveToLibraryButton = Button(this).apply {
        text = getString(R.string.dikciz_html_widget_save_to_library)
        contentDescription = text
        isAllCaps = false
    }
    val optionsControls = createWidgetOptionsControls(
        DikcizWidgetOptionsCodec.optionsOf(currentWidget),
        includeColumns = true,
    )
    val sourceFields = listOf(htmlInput, cssInput, javascriptInput, stateInput)
    val sourcePicker = editorFilePicker(sourceFields, R.string.dikciz_widget_editor_file)
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(createWidgetTitle(getString(R.string.dikciz_dialog_title_hint)))
        addView(titleInput)
        addView(sourcePicker)
        sourceFields.forEach { addView(it) }
        addView(autoFitHeightInput)
        addView(optionsControls.view)
        addView(createWidgetTitle(getString(R.string.dikciz_html_widget_package_id_input)))
        addView(packageIDInput)
        addView(saveToLibraryButton)
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_html_widget_edit_title)
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(R.string.dikciz_dialog_save, null)
        .create()
    fun editedWidget(): HtmlHomeWidget? {
        val state = try {
            JSONObject(stateInput.text.toString())
        } catch (_: JSONException) {
            stateInput.error = getString(R.string.dikciz_html_widget_state_invalid)
            revealEditorFile(sourcePicker, sourceFields, stateInput)
            return null
        }
        return currentWidget.copy(
            title = titleInput.text.toString(),
            html = htmlInput.text.toString(),
            itemStates = DikcizHtmlWidgetStateStore.initialStates(htmlInput.text.toString(), currentWidget.itemStates),
            css = cssInput.text.toString(),
            javascript = javascriptInput.text.toString(),
            state = DikcizWidgetOptionsCodec.mergedHtmlState(
                state, optionsControls.optionsPatch(),
            ),
            heightMode = if (autoFitHeightInput.isChecked) {
                HtmlWidgetHeightMode.Content
            } else {
                HtmlWidgetHeightMode.Fixed
            },
        )
    }
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val edited = editedWidget() ?: return@setOnClickListener
            if (!updateConfiguration { configuration ->
                    configuration.replacePage(pageID) { page ->
                        page.replaceWidget(currentWidget.id) { current ->
                            if (current is HtmlHomeWidget) edited else current
                        }
                    }
                }
            ) {
                return@setOnClickListener
            }
            dikcizLogger.info(EVENT_HTML_WIDGET_EDITED, mapOf(FIELD_WIDGET_ID to currentWidget.id))
            dialog.dismiss()
        }
        saveToLibraryButton.setOnClickListener {
            val edited = editedWidget() ?: return@setOnClickListener
            saveHtmlWidgetToLibrary(edited, packageIDInput.text.toString())
        }
        clearWidgetEditorAutomationViews()
        registerWidgetEditorAutomationView(widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_FILE), sourcePicker)
        registerWidgetEditorAutomationView(
            widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_TITLE),
            titleInput,
        )
        registerWidgetEditorAutomationView(
            widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_HTML),
            htmlInput,
        )
        registerWidgetEditorAutomationView(
            widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_CSS),
            cssInput,
        )
        registerWidgetEditorAutomationView(
            widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_JAVASCRIPT),
            javascriptInput,
        )
        registerWidgetEditorAutomationView(
            widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_STATE),
            stateInput,
        )
        registerWidgetEditorAutomationView(
            widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_AUTO_FIT_HEIGHT),
            autoFitHeightInput,
        )
        registerWidgetOptionsControls(currentWidget.id, optionsControls)
        registerWidgetEditorAutomationView(
            widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_PACKAGE_ID),
            packageIDInput,
        )
        registerWidgetEditorAutomationView(
            widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_SAVE_TO_LIBRARY),
            saveToLibraryButton,
        )
        registerWidgetEditorAutomationView(
            widgetEditorSemanticID(currentWidget.id, SEMANTIC_EDITOR_SAVE),
            dialog.getButton(AlertDialog.BUTTON_POSITIVE),
        )
    }
    showActiveDialog(dialog, onDismiss = this@showEditHtmlWidgetDialog::clearWidgetEditorAutomationViews)
}

internal fun DikcizHomeActivity.showGridFailureMessage(failure: DikcizGridFailure) {
    Toast.makeText(this, gridFailureMessageResourceID(failure), Toast.LENGTH_LONG).show()
}

internal fun DikcizHomeActivity.showStorageAccessRequirement() {
    renderedHomeConfiguration = null
    stopConfigurationObserver()
    setEditingControlsEnabled(false)
    isConfigurationErrorVisible = false
    automationViews.clear()
    providerAutomationViews.clear()
    val bundledTheme = try {
        dikcizThemeStore.loadDefaultBundledTheme()
    } catch (exception: HomeConfigException) {
        dikcizLogger.warn(
            EVENT_THEME_CATALOGUE_LOAD_FAILED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        null
    }
    val messageStyle = bundledTheme?.widgetStyle ?: DikcizStyle()
    applyLauncherBackground(DikcizLauncherBackground())
    widgetContainer.removeAllViews()
    widgetContainer.addView(createThemedMessagePanel(messageStyle).apply {
        layoutParams = wholeGridLayoutParams()
        addView(createWidgetTitle(getString(R.string.dikciz_storage_access_title), messageStyle))
        addView(TextView(this@showStorageAccessRequirement).apply {
            text = getString(R.string.dikciz_storage_access_body)
            setTextColor(getColor(R.color.dikciz_foreground))
            dikcizStyleRenderer.applyTextStyle(this, messageStyle)
        })
        val grantButton = Button(this@showStorageAccessRequirement).apply {
            text = getString(R.string.dikciz_storage_access_grant)
            dikcizStyleRenderer.applyTextStyle(this, messageStyle)
            setOnClickListener { openStorageAccessSettings() }
        }
        addView(grantButton)
        registerAutomationView(SEMANTIC_STORAGE_ACCESS_GRANT, grantButton)
    })
}

internal fun DikcizHomeActivity.showConfigurationError(exception: HomeConfigException) {
    renderedHomeConfiguration = null
    setEditingControlsEnabled(false)
    isConfigurationErrorVisible = true
    automationViews.clear()
    providerAutomationViews.clear()
    startConfigurationErrorObserver()
    // Two-layer error (P1-T3/T4): plain headline + next step on
    // the surface; raw exception text only behind Technical
    // details. The panel is actionable on-device (no MCP needed)
    // and notes that file-watch reload is automatic.
    val message = DikcizUserErrors.twoLayer(
        exception,
        "Frecency could not load its config",
    )
    widgetContainer.removeAllViews()
    widgetContainer.addView(createMessagePanel().apply {
        layoutParams = wholeGridLayoutParams()
        addView(createWidgetTitle(getString(R.string.dikciz_error_title)))
        addView(TextView(this@showConfigurationError).apply {
            text = message.headline + "\n\n" + message.nextStep + "\n\n" +
                getString(R.string.dikciz_error_auto_reload)
            setTextColor(getColor(R.color.dikciz_foreground))
        })
        val details = TextView(this@showConfigurationError).apply {
            text = homeConfigStore.configurationFile.absolutePath +
                "\n\n" + message.technicalDetail
            setTextColor(getColor(R.color.dikciz_foreground))
            visibility = View.GONE
            setTextIsSelectable(true)
        }
        fun actionButton(
            labelRes: Int,
            semanticID: String,
            action: () -> Unit,
        ): Button = Button(this@showConfigurationError).apply {
            text = getString(labelRes)
            isAllCaps = false
            setOnClickListener { action() }
            registerAutomationView(semanticID, this)
        }
        addView(actionButton(R.string.dikciz_error_retry, "configError:retry") {
            retryConfigurationLoad()
        })
        addView(
            actionButton(
                R.string.dikciz_error_restore_backup,
                "configError:restoreBackup",
            ) {
                DikcizBackupSettings(this@showConfigurationError) { backupDialog, views ->
                    backupDialog.setOnShowListener {
                        views().forEach { (id, view) ->
                            registerAutomationView(id, view)
                        }
                        registerDialogCloseAutomationView(backupDialog)
                        publishAutomationUIRendered()
                    }
                    showActiveDialog(
                        backupDialog,
                        onShown = { publishAutomationUIRendered() },
                    )
                }.show()
            },
        )
        addView(actionButton(R.string.dikciz_error_safe_mode, "configError:safeMode") {
            restartInMode(true)
        })
        addView(
            actionButton(
                R.string.dikciz_error_copy_diagnostics,
                "configError:copyDiagnostics",
            ) {
                copyConfigurationErrorDiagnostics(message)
            },
        )
        addView(actionButton(R.string.dikciz_error_details, "configError:details") {
            details.visibility =
                if (details.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        })
        addView(details)
    })
}

internal fun DikcizHomeActivity.copyConfigurationErrorDiagnostics(
    message: UserErrorMessage,
) {
    val bundle = runCatching { diagnosticsBundleForUi().toString(2) }
        .getOrElse {
            JSONObject()
                .put("configPath", homeConfigStore.configurationFile.absolutePath)
                .put("headline", message.headline)
                .put("technicalDetail", message.technicalDetail)
                .put(
                    "libraryQuarantine",
                    JSONArray().apply {
                        LibraryQuarantineReport.snapshot().forEach { entry ->
                            put(
                                JSONObject()
                                    .put("packageId", entry.packageID)
                                    .put("reason", entry.reason),
                            )
                        }
                    },
                )
                .toString(2)
        }
    val clipboard = getSystemService(android.content.ClipboardManager::class.java)
    val clip = android.content.ClipData.newPlainText(
        "Frecency diagnostics",
        bundle,
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = android.os.PersistableBundle().apply {
            putBoolean(
                android.content.ClipDescription.EXTRA_IS_SENSITIVE,
                true,
            )
        }
    }
    clipboard?.setPrimaryClip(clip)
    Toast.makeText(
        this,
        R.string.dikciz_diagnostics_copied,
        Toast.LENGTH_SHORT,
    ).show()
}
