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
 */
internal object DikcizAccessibilityActions {

    fun installAppActionsAction(
        view: View,
        label: String = LauncherAccessibilityActions.APP_ACTIONS_LABEL,
        action: (() -> Boolean)? = null,
    ) {
        val actionId = View.generateViewId()
        view.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(
                host: View,
                info: AccessibilityNodeInfo,
            ) {
                super.onInitializeAccessibilityNodeInfo(host, info)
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
                return super.performAccessibilityAction(
                    host, actionIdArg, args,
                )
            }
        }
    }
}
