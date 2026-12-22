package org.fossify.home.dikciz

import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Labeled TalkBack/Switch-Access custom actions (P2.1).
 * Android already exposes long-click unlabeled; this adds a
 * discoverable labeled entry. With no explicit [action] it
 * performs the view's existing long-click at invocation
 * time, so rebound or recycled cells always call their
 * current listener. Surfaces whose touch long-press arms a
 * drag (categories, group members) pass an explicit menu
 * action instead, so accessibility never arms a drag.
 *
 * Any delegate already on the view is chained, never
 * replaced: ViewCompat installs one for state descriptions
 * below API 30 (dock/suggestion cells set one before this
 * runs), and overwriting it silently dropped that state.
 * Reinstalling unwraps the previous app-actions delegate
 * instead of stacking duplicate custom actions.
 */
internal object DikcizAccessibilityActions {

    fun installAppActionsAction(
        view: View,
        label: String = LauncherAccessibilityActions.APP_ACTIONS_LABEL,
        action: (() -> Boolean)? = null,
    ) {
        val existing = view.accessibilityDelegate
        val chained = (existing as? AppActionsDelegate)?.chained
            ?: existing
        view.accessibilityDelegate = AppActionsDelegate(
            chained = chained,
            actionId = View.generateViewId(),
            label = label,
            action = action,
        )
    }

    private class AppActionsDelegate(
        val chained: View.AccessibilityDelegate?,
        private val actionId: Int,
        private val label: String,
        private val action: (() -> Boolean)?,
    ) : View.AccessibilityDelegate() {

        override fun onInitializeAccessibilityNodeInfo(
            host: View,
            info: AccessibilityNodeInfo,
        ) {
            if (chained != null) {
                chained.onInitializeAccessibilityNodeInfo(host, info)
            } else {
                super.onInitializeAccessibilityNodeInfo(host, info)
            }
            if (action != null || host.isLongClickable) {
                info.addAction(
                    AccessibilityNodeInfo.AccessibilityAction(
                        actionId,
                        label,
                    ),
                )
            }
        }

        override fun performAccessibilityAction(
            host: View,
            actionIdArg: Int,
            args: Bundle?,
        ): Boolean {
            if (actionIdArg == actionId) {
                return action?.invoke() ?: host.performLongClick()
            }
            return chained?.performAccessibilityAction(
                host, actionIdArg, args,
            ) ?: super.performAccessibilityAction(
                host, actionIdArg, args,
            )
        }
    }
}
