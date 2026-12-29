package org.fossify.home.dikciz

import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import org.fossify.home.R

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

    /**
     * Custom action IDs must be resource IDs. A generated view ID
     * is a small number like the framework's own actions (click is
     * 16, accessibility focus is 64), so it is not offered as a
     * custom action and can run instead of the tap or the focus.
     */
    private val ACTION_IDS = intArrayOf(
        R.id.dikciz_a11y_action_0,
        R.id.dikciz_a11y_action_1,
        R.id.dikciz_a11y_action_2,
        R.id.dikciz_a11y_action_3,
        R.id.dikciz_a11y_action_4,
        R.id.dikciz_a11y_action_5,
        R.id.dikciz_a11y_action_6,
        R.id.dikciz_a11y_action_7,
    )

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
        standsFor: StandsFor? = null,
    ) {
        require(actions.size <= ACTION_IDS.size) { "too many actions: ${actions.size}" }
        // ViewCompat, not view.accessibilityDelegate: the
        // platform getter/setter need API 29, minSdk is 26.
        val existing = ViewCompat.getAccessibilityDelegate(view)
        val chained = (existing as? AppActionsDelegate)?.chained
            ?: existing
        ViewCompat.setAccessibilityDelegate(
            view,
            AppActionsDelegate(
                chained = chained,
                actions = actions.mapIndexed { index, (label, action) ->
                    Triple(ACTION_IDS[index], label, action)
                },
                standsFor = standsFor,
            ),
        )
    }

    /** A named action for what a finger does by holding [view]. */
    fun installHoldAction(view: View, label: CharSequence) {
        ViewCompat.addAccessibilityAction(view, label) { host, _ -> host.performLongClick() }
    }

    /**
     * [view] stays in the tree with its words and bounds, but
     * TalkBack does not stop on it: a view around it speaks and
     * acts for it. Touch and performClick are unchanged.
     */
    fun quiet(view: View) {
        val existing = ViewCompat.getAccessibilityDelegate(view)
        if (existing !is QuietDelegate) {
            ViewCompat.setAccessibilityDelegate(
                view, QuietDelegate(existing),
            )
        }
    }

    private class QuietDelegate(
        private val chained: AccessibilityDelegateCompat?,
    ) : AccessibilityDelegateCompat() {

        override fun onInitializeAccessibilityNodeInfo(
            host: View,
            info: AccessibilityNodeInfoCompat,
        ) {
            if (chained != null) {
                chained.onInitializeAccessibilityNodeInfo(host, info)
            } else {
                super.onInitializeAccessibilityNodeInfo(host, info)
            }
            info.isClickable = false
            info.isLongClickable = false
            info.isFocusable = false
            info.isScreenReaderFocusable = false
            info.removeAction(
                AccessibilityNodeInfoCompat
                    .AccessibilityActionCompat.ACTION_CLICK,
            )
            info.removeAction(
                AccessibilityNodeInfoCompat
                    .AccessibilityActionCompat.ACTION_LONG_CLICK,
            )
        }

        override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean =
            chained?.performAccessibilityAction(host, action, args)
                ?: super.performAccessibilityAction(host, action, args)
    }

    /**
     * What a focus stop says and does for the view inside it: a tap
     * on [clickTarget] (looked up each time, as a tile is rebuilt in
     * place) and [state], read with the name.
     */
    class StandsFor(
        val clickTarget: () -> View?,
        val state: () -> CharSequence?,
    )

    private class AppActionsDelegate(
        val chained: AccessibilityDelegateCompat?,
        private val actions: List<Triple<Int, String, (() -> Boolean)?>>,
        private val standsFor: StandsFor?,
    ) : AccessibilityDelegateCompat() {

        override fun onInitializeAccessibilityNodeInfo(
            host: View,
            info: AccessibilityNodeInfoCompat,
        ) {
            if (chained != null) {
                chained.onInitializeAccessibilityNodeInfo(host, info)
            } else {
                super.onInitializeAccessibilityNodeInfo(host, info)
            }
            for ((actionId, label, action) in actions) {
                if (action != null || host.isLongClickable) {
                    info.addAction(
                        AccessibilityNodeInfoCompat
                            .AccessibilityActionCompat(
                                actionId,
                                label,
                            ),
                    )
                }
            }
            standsFor?.let { inner ->
                if (inner.clickTarget()?.hasOnClickListeners() == true) {
                    info.isClickable = true
                    info.addAction(
                        AccessibilityNodeInfoCompat
                            .AccessibilityActionCompat.ACTION_CLICK,
                    )
                }
                inner.state()?.let { info.stateDescription = it }
            }
        }

        override fun performAccessibilityAction(
            host: View,
            actionIdArg: Int,
            args: Bundle?,
        ): Boolean {
            if (actionIdArg == AccessibilityNodeInfo.ACTION_CLICK) {
                standsFor?.clickTarget()?.takeIf { it.isEnabled }?.let { return it.performClick() }
            }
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
