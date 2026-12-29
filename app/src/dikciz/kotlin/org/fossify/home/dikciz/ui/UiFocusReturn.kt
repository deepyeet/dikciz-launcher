package org.fossify.home.dikciz.ui

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo

/**
 * PL-10.2: focus goes back where it was after a menu, dialog,
 * sheet or the app list. TalkBack's focus and the keyboard's are
 * two things: with TalkBack on, the input focus is usually
 * nowhere, so asking only for that returns to nothing.
 */
internal object UiFocusReturn {

    /** Where the reader or the keyboard is in [root], if anywhere. */
    fun current(root: View): View? = accessibilityFocusIn(root) ?: root.findFocus()

    /** Put both focuses back on [view], if it is still on screen. */
    // Intentional: restoring TalkBack focus to where it was
    // before a layer opened is the point of this helper;
    // requestFocus alone returns to nothing with TalkBack on.
    @SuppressLint("AccessibilityFocus")
    fun to(view: View) {
        if (!view.isAttachedToWindow || !view.isShown) return
        view.requestFocus()
        // Posted: TalkBack first notices that the layer is gone.
        view.post {
            if (view.isShown && view.hasWindowFocus()) {
                view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
            }
        }
    }

    fun isInside(view: View, ancestor: View): Boolean =
        generateSequence(view) { it.parent as? View }.any { it === ancestor }

    private fun accessibilityFocusIn(view: View): View? {
        if (view.isAccessibilityFocused) return view
        if (view !is ViewGroup) return null
        return (0 until view.childCount).firstNotNullOfOrNull { accessibilityFocusIn(view.getChildAt(it)) }
    }
}
