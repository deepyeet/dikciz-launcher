package org.fossify.home.dikciz.widgets

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.FrameLayout
import android.widget.RemoteViews
import org.fossify.home.dikciz.DikcizGridSpan

/**
 * A provider's `previewLayout` (Android 12+) drawn inside a picker card (D30-2a). It is another
 * app's layout: inflated as RemoteViews, laid out at the widget's own proportions, scaled down,
 * and inert to touch, focus and TalkBack, so the card stays the only control.
 */
internal class ProviderPreviewFrame private constructor(
    context: Context,
    private val preview: View,
    private val targetWidth: Int,
    private val targetHeight: Int,
) : FrameLayout(context) {
    init {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        makeInert(preview)
        addView(preview, LayoutParams(targetWidth, targetHeight))
    }

    // Nothing inside is ever a touch target; the card underneath handles tap and hold.
    override fun dispatchTouchEvent(event: MotionEvent): Boolean = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            View.getDefaultSize(targetWidth, widthMeasureSpec),
            View.getDefaultSize(targetHeight, heightMeasureSpec),
        )
        preview.measure(exactly(targetWidth), exactly(targetHeight))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        val scale = minOf(1f, width.toFloat() / targetWidth, height.toFloat() / targetHeight)
        preview.layout(0, 0, targetWidth, targetHeight)
        preview.pivotX = 0f
        preview.pivotY = 0f
        preview.scaleX = scale
        preview.scaleY = scale
        preview.translationX = (width - targetWidth * scale) / 2f
        preview.translationY = (height - targetHeight * scale) / 2f
    }

    companion object {
        private const val CELL_WIDTH_DP = 48
        private const val CELL_HEIGHT_DP = 88
        private const val MAXIMUM_SIDE_DP = 384

        /**
         * Returns null when the layout cannot be inflated or measured (missing resource, a class
         * RemoteViews refuses, an unreadable package), so the card falls back to the picture.
         * [remoteViews] exists so a test can fill a framework layout with something visible.
         */
        // detekt: another app's layout can fail with any runtime exception; none may take the picker down.
        @Suppress("TooGenericExceptionCaught")
        fun create(
            context: Context,
            packageName: String,
            layoutResId: Int,
            span: DikcizGridSpan,
            onFailure: (errorClass: String) -> Unit,
            remoteViews: (String, Int) -> RemoteViews = ::RemoteViews,
        ): ProviderPreviewFrame? {
            val density = context.resources.displayMetrics.density
            fun side(cells: Int, cellDp: Int) =
                ((cells * cellDp).coerceIn(cellDp, MAXIMUM_SIDE_DP) * density).toInt()
            val width = side(span.columnSpan, CELL_WIDTH_DP)
            val height = side(span.rowSpan, CELL_HEIGHT_DP)
            return try {
                // The application context keeps the activity's view factory away from a
                // foreign layout, so RemoteViews' own class filter applies.
                val application = context.applicationContext
                val preview = remoteViews(packageName, layoutResId).apply(application, FrameLayout(application))
                preview.measure(exactly(width), exactly(height))
                ProviderPreviewFrame(context, preview, width, height)
            } catch (exception: RuntimeException) {
                onFailure(exception.javaClass.simpleName)
                null
            }
        }

        private fun exactly(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)

        private fun makeInert(view: View) {
            // AdapterView throws from setOnClickListener, even for null.
            if (view !is AdapterView<*>) view.setOnClickListener(null)
            view.setOnLongClickListener(null)
            view.isClickable = false
            view.isLongClickable = false
            view.isFocusable = false
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) makeInert(view.getChildAt(index))
            }
        }
    }
}
