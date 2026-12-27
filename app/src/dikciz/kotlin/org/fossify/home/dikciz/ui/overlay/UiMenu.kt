package org.fossify.home.dikciz.ui.overlay

import org.fossify.home.R
import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

internal data class UiMenuItem(
    val title: CharSequence,
    val icon: UiIcon? = null,
    val subtitle: CharSequence? = null,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    /** Opens the second page instead of acting. */
    val opensPage: Boolean = false,
    val onClick: () -> Unit = {},
)

/**
 * Kit menu (plan 1.7/1.8): grows out of its anchor, never
 * covers it, width 200..280dp and at most 72% of the
 * window. A second page ("More actions") slides in at the
 * same place; Back returns to the first page.
 */
internal class UiMenu(private val context: Context) {
    private var entry: UiOverlayHost.Entry? = null
    private var page: Int = 0
    private lateinit var pages: List<List<UiMenuItem>>
    private var header: CharSequence? = null
    private lateinit var card: LinearLayout
    private var host: UiOverlayHost? = null

    fun show(
        host: UiOverlayHost,
        header: CharSequence?,
        firstPage: List<UiMenuItem>,
        secondPage: List<UiMenuItem> = emptyList(),
        anchor: Rect? = null,
        onDismiss: () -> Unit = {},
    ) {
        this.host = host
        this.header = header
        pages = listOf(firstPage, secondPage)
            .filter { it.isNotEmpty() }
        page = 0
        card = buildCard()
        renderPage()
        entry = host.showMenu(
            card = card,
            name = header?.toString() ?: "Menu",
            anchor = anchor,
            onDismiss = onDismiss,
            handleBack = {
                if (page > 0) {
                    page = 0
                    renderPage()
                    entry?.let { host.repositionMenu(it) }
                    true
                } else {
                    false
                }
            },
        )
    }

    fun dismiss() {
        entry?.let { current ->
            (card.parent?.parent as? UiOverlayHost)?.dismiss(current)
        }
        entry = null
    }

    private fun buildCard(): LinearLayout {
        val palette = UiTheme.current
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = uiSurfaceDrawable(
                fill = palette.surfaceRaised,
                cornerDp = UiSize.CORNER_MENU_DP,
                stroke = palette.divider,
            )
            clipToOutline = true
            elevation = uiDp(UiSize.ELEVATION_MENU_DP).toFloat()
            val vertical = uiDp(UiSize.spacingDp[1])
            setPadding(0, vertical, 0, vertical)
            isClickable = true
        }
    }

    private fun renderPage() {
        card.removeAllViews()
        val palette = UiTheme.current
        if (page == 0 && header != null) {
            card.addView(TextView(context).apply {
                text = header
                applyUiType(
                    UiTypeRole.DialogTitle,
                    color = palette.onSurface,
                )
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                val horizontal = uiDp(UiSize.SCREEN_MARGIN_DP)
                val vertical = uiDp(UiSize.spacingDp[2])
                setPadding(horizontal, vertical, horizontal, vertical)
                contentDescription = header
            })
        }
        if (page > 0) {
            card.addView(
                UiRow(context).configure(
                    title = context.getString(R.string.dikciz_kit_more_actions),
                    icon = UiIcon.ArrowBack,
                    onClick = {
                        page = 0
                        renderPage()
                        entry?.let { host?.repositionMenu(it) }
                    },
                ),
            )
        }
        // At most 60% of the window height (plan 1.8); the
        // rows scroll instead of running off the screen.
        val scroll = CappedScrollView(
            context,
            maxHeightPx = 0,
            maxHeightProvider = {
                val windowHeight = host?.height?.takeIf { it > 0 }
                    ?: context.resources.displayMetrics.heightPixels
                (windowHeight * UiSize.MENU_MAX_HEIGHT_FRACTION).toInt()
            },
        ).apply {
            isVerticalScrollBarEnabled = false
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        pages[page].forEach { item ->
            column.addView(
                UiRow(context).configure(
                    title = item.title,
                    subtitle = item.subtitle,
                    icon = item.icon,
                    trailing = if (item.opensPage) {
                        UiRowTrailing.Arrow
                    } else {
                        UiRowTrailing.Nothing
                    },
                    destructive = item.destructive,
                    onClick = {
                        if (!item.enabled) return@configure
                        if (item.opensPage && pages.size > 1) {
                            page = 1
                            renderPage()
                            entry?.let { host?.repositionMenu(it) }
                        } else {
                            dismiss()
                            item.onClick()
                        }
                    },
                ).apply {
                    isEnabled = item.enabled
                    alpha = if (item.enabled) 1f else 0.5f
                },
            )
        }
        scroll.addView(column)
        card.addView(scroll)
        card.gravity = Gravity.TOP
    }
}
