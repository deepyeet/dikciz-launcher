package org.fossify.home.dikciz.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * PL-0.2 layout checker: walks a drawn screen and finds faults
 * (plan section 4, unit 0.2). Eight rules; existing faults go
 * into `ui-audit-baseline-v1.json`, which may only shrink and
 * is empty after PL-10.
 *
 * 1 text higher/wider than its view
 * 2 ellipsis outside UiLabel or a place marked allowed
 * 3 clickable area under 48 dp
 * 4 two texts, or text and icon, overlap
 * 5 text contrast below 4.5:1, measured on drawn pixels
 *   (disabled text and content hidden below a modal are
 *   exempt: neither is being read)
 * 6 clickable without a description
 * 7 view reaches out of the window or under a system bar
 * 8 two neighbours with the same description
 */
object UiAudit {

    data class Finding(val rule: Int, val path: String, val detail: String) {
        /** Stable baseline key: rule + path + detail, no coordinates. */
        fun key(): String = "r$rule|$path|$detail"
    }

    /** Tag value that marks a place where an ellipsis is allowed (rule 2). */
    const val ALLOW_ELLIPSIS_TAG = "ui-audit-allow-ellipsis"

    fun audit(root: View, topInsetPx: Int = 0): List<Finding> {
        val findings = mutableListOf<Finding>()
        val density = root.resources.displayMetrics.density
        val bitmap = render(root)
        walk(root, root.javaClass.simpleName) { view, path ->
            if (view.visibility != View.VISIBLE || view.width == 0 || view.height == 0) {
                return@walk
            }
            checkBounds(view, path, root, topInsetPx, findings)
            if (view is TextView) {
                checkText(view, path, findings)
                checkContrast(view, path, root, bitmap, findings)
            }
            if (view.isClickable || view.isLongClickable) {
                checkTouchTarget(view, path, density, findings)
                checkDescription(view, path, findings)
            }
            if (view is ViewGroup) {
                checkSiblings(view, path, findings)
            }
        }
        return findings.distinctBy { it.key() }.sortedBy { it.key() }
    }

    private fun walk(view: View, path: String, visit: (View, String) -> Unit) {
        visit(view, path)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                walk(child, "$path/${child.javaClass.simpleName}[$i]", visit)
            }
        }
    }

    private fun boundsInRoot(view: View, root: View): Rect {
        val rect = Rect(0, 0, view.width, view.height)
        var current: View = view
        while (current !== root) {
            rect.offset(current.left, current.top)
            current = current.parent as? View ?: break
        }
        return rect
    }

    private fun checkBounds(
        view: View,
        path: String,
        root: View,
        topInsetPx: Int,
        findings: MutableList<Finding>,
    ) {
        if (view === root) return
        val rect = boundsInRoot(view, root)
        // Past a side edge inside a sideways scroller, or past the
        // bottom inside a vertical ScrollView, is reachable by
        // scrolling, not cut off. The scroller itself is still checked.
        val sideways = !scrollsSideways(view, root) &&
            (rect.left < 0 || rect.right > root.width)
        val vertical = !scrollsVertically(view, root) &&
            (rect.top < topInsetPx || rect.bottom > root.height)
        if (sideways || vertical) {
            findings += Finding(7, path, "outside window or under system bar")
        }
    }

    private fun scrollsSideways(view: View, root: View): Boolean {
        var parent = view.parent as? View
        while (parent != null && parent !== root) {
            if (parent is android.widget.HorizontalScrollView) return true
            if (parent is androidx.recyclerview.widget.RecyclerView &&
                parent.layoutManager?.canScrollHorizontally() == true
            ) {
                return true
            }
            parent = parent.parent as? View
        }
        return false
    }

    private fun scrollsVertically(view: View, root: View): Boolean {
        var parent = view.parent as? View
        while (parent != null && parent !== root) {
            if (parent is android.widget.ScrollView) return true
            if (parent is androidx.recyclerview.widget.RecyclerView &&
                parent.layoutManager?.canScrollVertically() != false
            ) {
                return true
            }
            parent = parent.parent as? View
        }
        return false
    }

    private fun checkText(view: TextView, path: String, findings: MutableList<Finding>) {
        val layout = view.layout ?: return
        val availableWidth = view.width - view.paddingLeft - view.paddingRight
        val availableHeight = view.height - view.paddingTop - view.paddingBottom
        var widest = 0f
        var ellipsized = false
        for (line in 0 until layout.lineCount) {
            // Trailing space at a wrap draws nothing: getLineMax
            // leaves it out, getLineWidth counts it.
            widest = max(widest, layout.getLineMax(line))
            if (layout.getEllipsisCount(line) > 0) ellipsized = true
        }
        if (widest > availableWidth + 1f || layout.height > availableHeight + 1) {
            findings += Finding(1, path, "text ${view.text.take(24)} exceeds view")
        }
        val text = view.text?.toString().orEmpty()
        val allowed = view.tag == ALLOW_ELLIPSIS_TAG ||
            view.javaClass.simpleName.contains("UiLabel")
        if ((ellipsized || text.contains('…')) && !allowed) {
            findings += Finding(2, path, "ellipsis in ${text.take(24)}")
        }
    }

    private fun checkContrast(
        view: TextView,
        path: String,
        root: View,
        bitmap: Bitmap?,
        findings: MutableList<Finding>,
    ) {
        if (bitmap == null || view.text.isNullOrBlank()) return
        if (!view.isEnabled || isHiddenBelowModal(view, root)) return
        val rect = boundsInRoot(view, root)
        val background = sampleBackground(bitmap, rect) ?: return
        val ratio = contrastRatio(view.currentTextColor, background)
        if (ratio < 4.5) {
            findings += Finding(
                5, path,
                "contrast ${"%.2f".format(ratio)} for ${view.text.take(24)}",
            )
        }
    }

    /**
     * Content below a modal is dimmed on purpose and removed
     * from the accessibility tree by the overlay host; its
     * contrast while dimmed is not a reading fault.
     */
    private fun isHiddenBelowModal(view: View, root: View): Boolean {
        var current: View? = view
        while (current != null) {
            if (current.importantForAccessibility ==
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            ) {
                return true
            }
            if (current === root) break
            current = current.parent as? View
        }
        return false
    }

    /**
     * Dominant colour inside the text view's bounds. Border
     * sampling misread rounded fills, pill badges and field
     * strokes as the background; the fill (or the surface
     * behind a transparent view) is the dominant colour,
     * glyphs are the minority.
     */
    private fun sampleBackground(bitmap: Bitmap, rect: Rect): Int? {
        val left = max(0, rect.left)
        val right = min(bitmap.width - 1, rect.right - 1)
        val top = max(0, rect.top)
        val bottom = min(bitmap.height - 1, rect.bottom - 1)
        if (right <= left || bottom <= top) return null
        val stride = max(1, min(right - left, bottom - top) / 48)
        // Quantized colour bucket -> [count, redSum, greenSum, blueSum]
        val buckets = mutableMapOf<Int, LongArray>()
        var y = top
        while (y <= bottom) {
            var x = left
            while (x <= right) {
                val pixel = bitmap.getPixel(x, y)
                val key = ((Color.red(pixel) shr 4) shl 8) or
                    ((Color.green(pixel) shr 4) shl 4) or
                    (Color.blue(pixel) shr 4)
                val bucket = buckets.getOrPut(key) { LongArray(4) }
                bucket[0] += 1
                bucket[1] += Color.red(pixel)
                bucket[2] += Color.green(pixel)
                bucket[3] += Color.blue(pixel)
                x += stride
            }
            y += stride
        }
        val winner = buckets.values.maxByOrNull { it[0] } ?: return null
        val count = winner[0].coerceAtLeast(1)
        return Color.rgb(
            (winner[1] / count).toInt(),
            (winner[2] / count).toInt(),
            (winner[3] / count).toInt(),
        )
    }

    internal fun contrastRatio(foreground: Int, background: Int): Double {
        fun luminance(color: Int): Double {
            fun channel(value: Int): Double {
                val srgb = value / 255.0
                return if (srgb <= 0.03928) srgb / 12.92
                else ((srgb + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * channel(Color.red(color)) +
                0.7152 * channel(Color.green(color)) +
                0.0722 * channel(Color.blue(color))
        }
        val first = luminance(foreground)
        val second = luminance(background)
        return (max(first, second) + 0.05) / (min(first, second) + 0.05)
    }

    private fun checkTouchTarget(
        view: View,
        path: String,
        density: Float,
        findings: MutableList<Finding>,
    ) {
        val widthDp = view.width / density
        val heightDp = view.height / density
        if (widthDp < 48f || heightDp < 48f) {
            findings += Finding(
                3, path,
                "touch target ${widthDp.toInt()}x${heightDp.toInt()}dp",
            )
        }
    }

    private fun checkDescription(view: View, path: String, findings: MutableList<Finding>) {
        if (!view.contentDescription.isNullOrBlank()) return
        if (view is TextView && !view.text.isNullOrBlank()) return
        if (hasTextDescendant(view)) return
        findings += Finding(6, path, "clickable without description")
    }

    private fun hasTextDescendant(view: View): Boolean {
        if (view is TextView && !view.text.isNullOrBlank()) return true
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                if (hasTextDescendant(view.getChildAt(i))) return true
            }
        }
        return false
    }

    private fun checkSiblings(group: ViewGroup, path: String, findings: MutableList<Finding>) {
        val children = (0 until group.childCount)
            .map { group.getChildAt(it) }
            .filter { it.visibility == View.VISIBLE && it.width > 0 && it.height > 0 }
        val descriptions = mutableMapOf<String, Int>()
        children.forEach { child ->
            val description = child.contentDescription?.toString()
            if (!description.isNullOrBlank()) {
                descriptions[description] = (descriptions[description] ?: 0) + 1
            }
        }
        descriptions.filterValues { it > 1 }.keys.forEach { description ->
            findings += Finding(8, path, "duplicate neighbour description $description")
        }
        for (i in children.indices) {
            for (j in i + 1 until children.size) {
                val first = children[i]
                val second = children[j]
                if (!isTextOrIcon(first) || !isTextOrIcon(second)) continue
                val overlap = Rect(
                    max(first.left, second.left), max(first.top, second.top),
                    min(first.right, second.right), min(first.bottom, second.bottom),
                )
                if (overlap.width() > 2 && overlap.height() > 2) {
                    findings += Finding(
                        4, path,
                        "${first.javaClass.simpleName} overlaps ${second.javaClass.simpleName}",
                    )
                }
            }
        }
    }

    private fun isTextOrIcon(view: View): Boolean =
        (view is TextView && !view.text.isNullOrBlank()) || view is ImageView

    private fun render(root: View): Bitmap? {
        if (root.width == 0 || root.height == 0) return null
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        return bitmap
    }
}
