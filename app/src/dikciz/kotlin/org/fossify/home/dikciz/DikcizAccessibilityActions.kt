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
/**
 * Named TalkBack actions corresponding to every Home drag outcome (PL-6.8, P-6):
 * move on page, resize (honouring constraints), move into folder (plain apps),
 * and move onto page (any page or a new page).
 */
internal enum class TalkBackDragActionKind {
    AppActions,
    Move,
    Resize,
    MoveIntoFolder,
    MoveOntoPage,
}

internal object DikcizAccessibilityActions {

    /** Pure action list for a top-level widget (PL-6.8, P-6). */
    fun widgetDragActionKinds(
        widget: HomeWidget,
        includeAppActions: Boolean = false,
    ): List<TalkBackDragActionKind> {
        if (widget is QuarantinedHomeWidget) return emptyList()
        return buildList {
            if (includeAppActions) add(TalkBackDragActionKind.AppActions)
            add(TalkBackDragActionKind.Move)
            add(TalkBackDragActionKind.Resize)
            if (widget is AppHomeWidget && widget.shortcutId == null) {
                add(TalkBackDragActionKind.MoveIntoFolder)
            }
            add(TalkBackDragActionKind.MoveOntoPage)
        }
    }

    fun installAppActionsAction(
        view: View,
        label: String = LauncherAccessibilityActions.APP_ACTIONS_LABEL,
        action: (() -> Boolean)? = null,
    ) {
        installActions(view, listOf(label to action))
    }

    /**
     * Several labeled actions on one view (P2.3-T5: App
     * actions plus Move/Resize/Add to Home, DR-4). A null
     * action performs the view's long-click, as before.
     * Reinstalling replaces the previous set.
     */
    fun installActions(
        view: View,
        actions: List<Pair<String, (() -> Boolean)?>>,
    ) {
        val existing = view.accessibilityDelegate
        val chained = (existing as? AppActionsDelegate)?.chained
            ?: existing
        view.accessibilityDelegate = AppActionsDelegate(
            chained = chained,
            actions = actions.map { (label, action) ->
                Triple(View.generateViewId(), label, action)
            },
        )
    }

    private class AppActionsDelegate(
        val chained: View.AccessibilityDelegate?,
        private val actions: List<Triple<Int, String, (() -> Boolean)?>>,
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
            for ((actionId, label, action) in actions) {
                if (action != null || host.isLongClickable) {
                    info.addAction(
                        AccessibilityNodeInfo.AccessibilityAction(
                            actionId,
                            label,
                        ),
                    )
                }
            }
        }

        override fun performAccessibilityAction(
            host: View,
            actionIdArg: Int,
            args: Bundle?,
        ): Boolean {
            for ((actionId, _, action) in actions) {
                if (actionIdArg == actionId) {
                    return action?.invoke() ?: host.performLongClick()
                }
            }
            return chained?.performAccessibilityAction(
                host, actionIdArg, args,
            ) ?: super.performAccessibilityAction(
                host, actionIdArg, args,
            )
        }
    }
}
