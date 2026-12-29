package org.fossify.home.dikciz.drawer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiApplyPaintRole
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiRippleColor
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

/**
 * D29-11: one band of the Filter map as a sheet row: name,
 * as many icons as the width holds and "+n". One TalkBack
 * stop that says "Finance, 12 apps"; the drawing inside is
 * decoration. At least 48dp, taller when the name wraps. On
 * a narrow screen or at large text the icons go under the
 * name, in every row alike, so no name breaks mid-word.
 */
internal class DrawerMinimapSheetRow(
    context: Context,
    band: DrawerMinimapBand,
    icons: Map<String, Drawable>,
    current: Boolean,
) : LinearLayout(context) {
    init {
        val palette = UiTheme.current
        val configuration = resources.configuration
        val stacked = configuration.screenWidthDp / configuration.fontScale < SIDE_BY_SIDE_MIN_DP
        orientation = if (stacked) VERTICAL else HORIZONTAL
        gravity = if (stacked) Gravity.CENTER_VERTICAL or Gravity.START else Gravity.CENTER_VERTICAL
        minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
        val horizontal = uiDp(UiSize.SCREEN_MARGIN_DP)
        val vertical = uiDp(UiSize.spacingDp[1])
        setPadding(horizontal, vertical, horizontal, vertical)
        isClickable = true
        isFocusable = true
        isSelected = current
        background = uiSurfaceDrawable(
            fill = if (current) palette.accentContainer else Color.TRANSPARENT,
            cornerDp = UiSize.CORNER_CARD_DP,
            ripple = uiRippleColor(palette.accent),
        )
        contentDescription = resources.getQuantityString(
            R.plurals.dikciz_drawer_map_spoken, band.total, band.title, band.total,
        )
        addView(
            TextView(context).apply {
                text = band.title
                applyUiType(
                    UiTypeRole.Row,
                    color = if (current) palette.onAccentContainer else palette.onSurface,
                )
                maxLines = Int.MAX_VALUE
                ellipsize = null
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            if (stacked) {
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            } else {
                LayoutParams(0, LayoutParams.WRAP_CONTENT, TITLE_WEIGHT)
            },
        )
        addView(
            IconStrip(context, band, icons, current),
            if (stacked) {
                LayoutParams(LayoutParams.MATCH_PARENT, uiDp(DrawerMinimapModel.ICON_DP)).apply {
                    topMargin = uiDp(UiSize.spacingDp[1])
                }
            } else {
                LayoutParams(0, uiDp(DrawerMinimapModel.ICON_DP), STRIP_WEIGHT).apply {
                    marginStart = uiDp(UiSize.spacingDp[2])
                }
            },
        )
    }

    private class IconStrip(
        context: Context,
        private val band: DrawerMinimapBand,
        private val icons: Map<String, Drawable>,
        private val current: Boolean,
    ) : View(context) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            val palette = UiTheme.current
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            val size = uiDp(DrawerMinimapModel.ICON_DP)
            val step = size + uiDp(DrawerMinimapModel.ICON_GAP_DP.toInt())
            uiApplyPaintRole(
                text,
                UiTypeRole.Body,
                if (current) palette.onAccentContainer else palette.onSurfaceMuted,
                maxHeightPx = height.toFloat(),
            )
            val countRoom = text.measureText(
                context.getString(R.string.dikciz_drawer_map_more, band.total),
            )
            var shown = minOf(band.appKeys.size, (width + step - size) / step)
            // Room for "+n" whenever some apps stay undrawn.
            if (shown < band.total) {
                shown = minOf(shown, ((width - countRoom) / step).toInt()).coerceAtLeast(0)
            }
            for (index in 0 until shown) {
                val left = if (rtl) width - size - index * step else index * step
                val icon = icons[band.appKeys[index]]
                if (icon != null) {
                    icon.setBounds(left, 0, left + size, size)
                    icon.draw(canvas)
                } else {
                    fill.color = palette.outline
                    canvas.drawCircle(left + size / 2f, size / 2f, size / 2f, fill)
                }
            }
            val more = band.total - shown
            if (more <= 0) return
            val label = context.getString(R.string.dikciz_drawer_map_more, more)
            val left = if (rtl) {
                width - shown * step - text.measureText(label)
            } else {
                (shown * step).toFloat()
            }
            val metrics = text.fontMetrics
            canvas.drawText(label, left, size / 2f - (metrics.ascent + metrics.descent) / 2f, text)
        }
    }

    private companion object {
        const val TITLE_WEIGHT = 2f
        const val STRIP_WEIGHT = 3f
        const val SIDE_BY_SIDE_MIN_DP = 360f
    }
}
