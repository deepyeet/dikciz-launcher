package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import androidx.annotation.StringRes
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.DRAWER_SOURCE_GESTURE
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.json.JSONObject

/** Execute one resolved gesture action (owner touch, T4). */
internal fun DikcizHomeActivity.performGestureAction(
    gesture: DikcizGesture,
    action: DikcizGestureAction,
) {
    val configuration = homeConfiguration ?: return
    // T5: gesture mappings are config-authored actions, so they
    // pass policy as the gesture actor (policy-only: the grant
    // layer for gestures is the pin/activation checks below).
    // OpenDrawer/OpenSearch are owner-touch navigation with no
    // command type and are not policy-gated, like tile taps.
    val policyType = when (action.kind) {
        DikcizGestureActionKind.SelectPage -> "selectPage"
        DikcizGestureActionKind.SwitchProfile -> "profileSwitch"
        DikcizGestureActionKind.LaunchApp -> "launchApp"
        DikcizGestureActionKind.ToggleDnd -> "dndSet"
        DikcizGestureActionKind.ActivateContextMode ->
            "contextModeActivate"
        else -> null
    }
    // One server execution identity for this gesture dispatch,
    // shared by the policy check and any command it constructs.
    val gestureExecutionId = DikcizActorPipeline.newExecutionId()
    if (policyType != null) {
        try {
            DikcizPolicy.requireCommandTarget(
                DikcizActor(
                    DikcizActorKind.Gesture, gesture.persistedValue,
                ),
                policyType,
                JSONObject().apply {
                    action.pageId?.let { put("pageId", it) }
                    action.profileId?.let { put("profileId", it) }
                    action.modeId?.let { put("modeId", it) }
                    action.component?.let { put("component", it) }
                },
                safeMode = isSafeMode,
                executionId = gestureExecutionId,
            )
        } catch (exception: DikcizAutomationRequestException) {
            DikcizMessages.show(this, DikcizUserErrors.message(resources, exception, resources.getString(R.string.dikciz_blocked_by_policy)))
            buzz(UiHaptic.Refused)
            return
        }
    }
    // One short buzz for a gesture that fired; a system action
    // buzzes by its result, and the Home menu buzzes as it opens.
    if (action.kind.systemAction == null &&
        action.kind != DikcizGestureActionKind.HomeMenu &&
        action.kind != DikcizGestureActionKind.None
    ) {
        buzz(UiHaptic.Done)
    }
    when (action.kind) {
        DikcizGestureActionKind.None -> Unit
        DikcizGestureActionKind.Notifications,
        DikcizGestureActionKind.QuickSettings,
        DikcizGestureActionKind.RecentApps,
        DikcizGestureActionKind.LockScreen,
        -> action.kind.systemAction?.let(::openSystemScreen)
        DikcizGestureActionKind.HomeMenu -> openHomeMenu()
        DikcizGestureActionKind.OpenDrawer ->
            openAppDrawer(DRAWER_SOURCE_GESTURE)
        DikcizGestureActionKind.OpenSearch -> openSearch(DRAWER_SOURCE_GESTURE)
        DikcizGestureActionKind.SelectPage ->
            action.pageId?.let { selectPage(it) }
        DikcizGestureActionKind.SwitchProfile -> {
            val profileId = action.profileId ?: return
            val command = DikcizAutomationCommand(
                DikcizAutomationControlPlane.TYPE_PROFILE_SWITCH,
                JSONObject().put(
                    DikcizAutomationControlPlane.KEY_PROFILE_ID,
                    profileId,
                ),
                actor = DikcizActor(
                    DikcizActorKind.Gesture, gesture.persistedValue,
                ),
                executionId = gestureExecutionId,
            )
            runCatching { profileSwitchAutomation(command) }
                .onFailure {
                    DikcizMessages.show(this, getString(R.string.dikciz_profile_unavailable))
                }
        }
        DikcizGestureActionKind.LaunchApp -> {
            val component = action.component
                ?.let(ComponentName::unflattenFromString) ?: return
            if (component.packageName in
                configuration.frecency.hiddenPackages
            ) {
                DikcizMessages.show(this, R.string.dikciz_unavailable_app)
                return
            }
            launchExplicitComponent(component)
        }
        DikcizGestureActionKind.ToggleDnd -> {
            // Fire-time pin check (B1): only a toggleDnd
            // mapping pinned by a DND-authorized save toggles.
            // A mapping planted via config file, backup or an
            // edit.v5 save that preserved it unpinned is inert.
            val activeProfile = DikcizProfiles
                .activeProfile(configuration)
            val source = if (activeProfile.gestureMappings
                    ?.containsKey(gesture) == true
            ) {
                "profile:${activeProfile.id}"
            } else {
                "base"
            }
            val mapping = DikcizProfiles
                .effectiveGestures(configuration).mapping(gesture)
            if (!DikcizDndPinStore.toggleDndPinned(
                    applicationContext, source, gesture, mapping,
                )
            ) {
                DikcizMessages.show(this, getString(R.string.dikciz_dnd_gesture_unpinned))
                return
            }
            val result = DikcizDnd.toggle(applicationContext)
            val message = when (result.optString("outcome")) {
                "applied", "requested" ->
                    getString(R.string.dikciz_dnd_now, result.optString("filter"))
                "permission_required" ->
                    getString(R.string.dikciz_dnd_grant_first)
                else -> getString(R.string.dikciz_dnd_unavailable)
            }
            DikcizMessages.show(this, message)
        }
        DikcizGestureActionKind.ActivateContextMode -> {
            // Context modes were removed in 0.53; a legacy
            // mapping parses but is inert.
            DikcizMessages.show(this, getString(R.string.dikciz_context_modes_removed))
        }
    }
}

private fun DikcizHomeActivity.buzz(haptic: UiHaptic) = UiHaptics.perform(window.decorView, haptic)

/** A mapped hold fired while the finger still rests on the page: end the page's own touch now. */
internal fun DikcizHomeActivity.cancelHeldTouch() {
    val now = SystemClock.uptimeMillis()
    val held = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
    cancelPendingTouchDelivery(held)
    held.recycle()
}

/** The same menu that holding an empty place on Home opens. */
private fun DikcizHomeActivity.openHomeMenu() {
    val page = homeConfiguration?.selectedPage() ?: return
    if (lastGoodFallbackActive) {
        DikcizMessages.show(this, R.string.dikciz_last_good_read_only, long = true)
        return
    }
    showFreeSpaceMenu(page, findViewById(R.id.dikciz_home_root))
}

private fun DikcizHomeActivity.openSystemScreen(screen: DikcizSystemAction) {
    val result = DikcizSystemActions.run(this, screen)
    if (result == DikcizSystemActionResult.Opened) {
        buzz(UiHaptic.Done)
        return
    }
    buzz(UiHaptic.Refused)
    val name = getString(screen.title)
    when (result) {
        DikcizSystemActionResult.NeedsAccessibility -> offerAccessibilitySettings(
            getString(R.string.dikciz_gesture_needs_accessibility, name),
        )
        DikcizSystemActionResult.NotReady ->
            DikcizMessages.show(this, getString(R.string.dikciz_gesture_service_not_ready, name), long = true)
        DikcizSystemActionResult.NeedsNewerAndroid ->
            DikcizMessages.show(this, getString(R.string.dikciz_gesture_needs_android_9, name), long = true)
        else -> DikcizMessages.show(this, getString(R.string.dikciz_gesture_android_refused, name), long = true)
    }
}

/** Says why nothing happened (P-7) and offers Android's screen for the service. */
internal fun DikcizHomeActivity.offerAccessibilitySettings(text: CharSequence) {
    DikcizMessages.showAction(this, text, getString(R.string.dikciz_gesture_open_settings)) {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            // detekt: a phone without Android's accessibility screen is said so, not crashed on.
        } catch (ignored: android.content.ActivityNotFoundException) {
            DikcizMessages.show(this, R.string.dikciz_device_access_request_unavailable, long = true)
        }
    }
}
