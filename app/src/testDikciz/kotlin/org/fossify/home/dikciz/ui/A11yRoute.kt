package org.fossify.home.dikciz.ui

import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.recyclerview.widget.RecyclerView

/**
 * PL-10.2: what TalkBack would walk on a drawn screen, in view
 * order. A [Stop] is one swipe-right focus stop: a visible view
 * that is actionable and has something to say (its own words or
 * those of its non-actionable children), or a text that no
 * actionable ancestor already reads. Views hidden from
 * accessibility (a surface below a modal) are not walked.
 *
 * This is a model of TalkBack, not TalkBack. It runs against the
 * product's own views and their real node info (delegates and
 * custom actions included); hearing it on a phone stays owed.
 */
internal object A11yRoute {

    data class Stop(
        val view: View,
        val path: String,
        val name: String,
        val role: String,
        val states: List<String>,
        val actions: List<String>,
        val actionable: Boolean,
        val touchable: Boolean,
        val holds: Boolean,
        val heading: Boolean,
        val enabled: Boolean,
        val widthDp: Float,
        val heightDp: Float,
    ) {
        /** One row of the route table of the report. */
        fun line(): String = buildString {
            append(if (heading) "H " else "  ")
            append(role.padEnd(12))
            append(" \"").append(name.replace('\n', ' ').take(90)).append('"')
            if (states.isNotEmpty()) append(" [").append(states.joinToString(", ")).append(']')
            if (actions.isNotEmpty()) append(" {").append(actions.joinToString(" | ")).append('}')
        }
    }

    /**
     * TalkBack lists custom actions, whose IDs are resource IDs
     * (the app's package byte is 0x7f). Smaller numbers are the
     * framework's own actions.
     */
    private const val LAST_FRAMEWORK_ACTION_ID = 0x01FF_FFFF

    fun stops(root: View): List<Stop> {
        val out = mutableListOf<Stop>()
        walk(root, root.javaClass.simpleName, mergedIntoAncestor = false, out)
        return out
    }

    private fun walk(view: View, path: String, mergedIntoAncestor: Boolean, out: MutableList<Stop>) {
        if (!isShownToAccessibility(view)) return
        var merged = mergedIntoAncestor
        if (view.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO &&
            view.width > 0 && view.height > 0
        ) {
            val actionable = isActionable(view)
            val speech = speech(view)
            val container = view is ViewGroup && hasActionableDescendant(view)
            when {
                // A container without words of its own hands the
                // focus to its children; a hold on it has no stop
                // and is reported by [unreachableHolds].
                actionable && (speech.isNotBlank() || !container) -> {
                    out += stopOf(view, path, speech, actionable = true)
                    merged = true
                }

                !actionable && !mergedIntoAncestor && ownWords(view) != null ->
                    out += stopOf(view, path, speech, actionable = false)
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                walk(child, "$path/${child.javaClass.simpleName}[$i]", merged, out)
            }
        }
    }

    private fun isShownToAccessibility(view: View): Boolean =
        view.visibility == View.VISIBLE && view.alpha > 0f &&
            view.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS

    /** A scroller takes focus to scroll; TalkBack does not stop on it. */
    private fun isScroller(view: View): Boolean =
        view is ScrollView || view is HorizontalScrollView || view is RecyclerView

    /** Asked of the node, not the view: a delegate can make a view speak and act, or stay quiet. */
    private fun isActionable(view: View): Boolean {
        if (isScroller(view)) return false
        val node = node(view)
        return node.isClickable || node.isLongClickable || node.isScreenReaderFocusable ||
            (node.isFocusable && view !is ViewGroup)
    }

    private fun node(view: View): AccessibilityNodeInfo =
        AccessibilityNodeInfo.obtain().also(view::onInitializeAccessibilityNodeInfo)

    private fun hasActionableDescendant(view: ViewGroup): Boolean =
        (0 until view.childCount).map(view::getChildAt).any { child ->
            isShownToAccessibility(child) &&
                (isActionable(child) || (child is ViewGroup && hasActionableDescendant(child)))
        }

    private fun ownWords(view: View): String? =
        view.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            ?: (view as? TextView)?.let { text ->
                text.text?.toString()?.takeIf { it.isNotBlank() } ?: text.hint?.toString()
            }?.takeIf { it.isNotBlank() }

    /** What TalkBack reads for [view]: its own words, else its quiet children's. */
    fun speech(view: View): String {
        ownWords(view)?.let { return it }
        val parts = mutableListOf<String>()
        collect(view, parts)
        return parts.joinToString(", ")
    }

    private fun collect(view: View, parts: MutableList<String>) {
        if (view !is ViewGroup) return
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i)
            if (!isShownToAccessibility(child) || isActionable(child)) continue
            val own = ownWords(child)
                ?.takeIf { child.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO }
            if (own != null) parts += own else collect(child, parts)
        }
    }

    private fun stopOf(view: View, path: String, name: String, actionable: Boolean): Stop {
        val node = node(view)
        val states = mutableListOf<String>()
        if (node.isCheckable) states += if (node.isChecked) "checked" else "unchecked"
        if (view.isSelected) states += "selected"
        if (!view.isEnabled) states += "disabled"
        val stateDescription = AccessibilityNodeInfoCompat.wrap(node).stateDescription
            ?: view.stateDescription
        stateDescription?.takeIf { it.isNotBlank() }?.let { states += it.toString() }
        val actions = node.actionList
            .filter { it.id > LAST_FRAMEWORK_ACTION_ID && !it.label.isNullOrBlank() }
            .map { it.label.toString() }
        val density = view.resources.displayMetrics.density
        val className = node.className?.toString()?.substringAfterLast('.').orEmpty()
        return Stop(
            view = view,
            path = path,
            name = name,
            role = className.ifBlank { view.javaClass.simpleName },
            states = states,
            actions = actions,
            actionable = actionable,
            touchable = node.isClickable || node.isLongClickable,
            holds = node.isLongClickable,
            heading = view.isAccessibilityHeading,
            enabled = view.isEnabled,
            widthDp = view.width / density,
            heightDp = view.height / density,
        )
    }

    /**
     * Holds on containers that are not a focus stop: a finger can
     * hold their empty space, TalkBack cannot.
     */
    fun unreachableHolds(root: View): List<View> {
        val out = mutableListOf<View>()
        fun visit(view: View) {
            if (!isShownToAccessibility(view)) return
            if (node(view).isLongClickable && view is ViewGroup && view.width > 0 &&
                hasActionableDescendant(view) && speech(view).isBlank()
            ) {
                out += view
            }
            if (view is ViewGroup) (0 until view.childCount).forEach { visit(view.getChildAt(it)) }
        }
        visit(root)
        return out
    }

    /**
     * Words TalkBack never says: a text inside a container that is
     * itself a stop (it takes taps, if only to swallow them) with a
     * name of its own, so the text is neither a stop nor read as
     * part of one. Containers without buttons inside are rows whose
     * name sums them up on purpose, and are left out.
     */
    fun unheardWords(root: View): List<Pair<View, String>> {
        val out = mutableListOf<Pair<View, String>>()
        fun visit(view: View, owner: String?) {
            if (!isShownToAccessibility(view)) return
            var next = owner
            val own = ownWords(view)
            if (view.width > 0 && view.height > 0) {
                if (isActionable(view)) {
                    // A container with no description of its own reads its words.
                    next = view.contentDescription
                        ?.takeIf { view is ViewGroup && hasActionableDescendant(view) }
                        ?.let { described ->
                            listOfNotNull(described, AccessibilityNodeInfoCompat.wrap(node(view)).stateDescription)
                                .joinToString(", ")
                        }
                } else if (owner != null && own != null && !saidBy(owner, own) &&
                    view.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO
                ) {
                    out += view to own
                }
            }
            if (view is ViewGroup) (0 until view.childCount).forEach { visit(view.getChildAt(it), next) }
        }
        visit(root, null)
        return out
    }

    /** Every sentence of [words] is one of [owner]'s. */
    private fun saidBy(owner: String, words: String): Boolean =
        words.split(SENTENCES).all { it in owner.split(SENTENCES) }

    private val SENTENCES = Regex("[,.] ")

    /** Human-readable route, one stop per line, in focus order. */
    fun describe(stops: List<Stop>): String = stops.joinToString("\n") { it.line() }

    /**
     * The rules over one surface's route (§5.2): every actionable
     * stop has a name and is 48 dp, every hold has a named action.
     */
    fun gaps(surface: String, stops: List<Stop>): List<String> = stops.flatMap { stop ->
        val where = "$surface|${stop.name.take(40)}|${stop.path}"
        buildList {
            if (stop.actionable && stop.name.isBlank()) add("noName|$where")
            // Holding text in a field selects it: Android's own action.
            if (stop.holds && stop.actions.isEmpty() && stop.view !is EditText) {
                add("holdWithoutNamedAction|$where")
            }
            if (stop.touchable && stop.enabled &&
                (stop.widthDp < MIN_TOUCH_DP || stop.heightDp < MIN_TOUCH_DP)
            ) {
                add("touch<48|$where|${stop.widthDp.toInt()}x${stop.heightDp.toInt()}")
            }
        }
    }

    private const val MIN_TOUCH_DP = 47.5f
}
