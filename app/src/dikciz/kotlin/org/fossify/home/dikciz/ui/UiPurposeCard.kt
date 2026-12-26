package org.fossify.home.dikciz.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat

/**
 * PL-8 8.6: one Android right as one card: what it is for, why, whether it is on, and at most one button. Height
 * follows the text.
 */
internal class UiPurposeCard(context: Context) : LinearLayout(context) {
    val stateView = TextView(context)

    init {
        orientation = VERTICAL
    }

    fun configure(title: CharSequence, why: CharSequence, state: CharSequence, action: View?): UiPurposeCard {
        removeAllViews()
        val palette = UiTheme.current
        background = uiSurfaceDrawable(
            fill = palette.surface,
            cornerDp = UiSize.CORNER_CARD_DP,
            stroke = palette.divider,
        )
        val padding = uiDp(UiSize.spacingDp[3])
        setPadding(padding, padding, padding, padding)
        fun line(value: CharSequence, role: UiTypeRole, color: Int, view: TextView = TextView(context)): TextView =
            view.apply {
                text = value
                applyUiType(role, color = color)
                maxLines = Int.MAX_VALUE
                ellipsize = null
                addView(this, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            }
        ViewCompat.setAccessibilityHeading(line(title, UiTypeRole.Row, palette.onSurface), true)
        line(why, UiTypeRole.Body, palette.onSurfaceMuted)
        line(state, UiTypeRole.Body, palette.onSurface, stateView)
        (stateView.layoutParams as LayoutParams).topMargin = uiDp(UiSize.spacingDp[1])
        action?.let {
            addView(
                it,
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = uiDp(UiSize.spacingDp[2]) },
            )
        }
        return this
    }
}
