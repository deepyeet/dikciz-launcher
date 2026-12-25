package org.fossify.home.dikciz.ui.scenes

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.fossify.home.dikciz.ui.UiBadge
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiChip
import org.fossify.home.dikciz.ui.UiChoice
import org.fossify.home.dikciz.ui.UiField
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiLabel
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiState
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.overlay.UiDialog
import org.fossify.home.dikciz.ui.overlay.UiMenu
import org.fossify.home.dikciz.ui.overlay.UiMenuItem
import org.fossify.home.dikciz.ui.overlay.UiMessage
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiSectionHeading

/**
 * PL-1 kit sheet scenes: every part in every state, and
 * menu, sheet with message, and dialog on the overlay host,
 * in light and dark. Invented apps only (P-11).
 */
internal object UiKitScenes {

    private const val PART_GAP_DP = 8

    /** Default stage of the overlay scenes, width to height, dp. */
    val PHONE = 412 to 915

    fun installPalette(dark: Boolean) {
        UiTheme.install(
            palette = UiPalette.default(dark),
            mode = null,
            reduceMotion = false,
            hapticsEnabled = true,
        )
    }

    fun restorePalette() = installPalette(dark = true)

    fun parts(context: Context, dark: Boolean): View {
        installPalette(dark)
        val palette = UiTheme.current
        val root = FrameLayout(context).apply {
            setBackgroundColor(palette.background)
        }
        val scroll = ScrollView(context)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = uiDp(16)
            setPadding(pad, pad, pad, pad)
        }
        column.addView(TextView(context).apply {
            text = if (dark) "Kit parts, dark" else "Kit parts, light"
            applyUiType(UiTypeRole.Title, color = palette.onSurface)
        })
        column.addView(uiSectionHeading(context, "Rows"))
        column.addView(
            UiRow(context).configure(
                title = "Appearance",
                subtitle = "Theme, icons and labels",
                icon = UiIcon.Palette,
                trailing = UiRowTrailing.Arrow,
            ),
        )
        column.addView(
            UiRow(context).configure(
                title = "Reduce motion",
                subtitle = "Fade instead of moving",
                icon = UiIcon.Accessibility,
                trailing = UiRowTrailing.Switch,
                switchChecked = true,
            ),
        )
        column.addView(
            UiRow(context).configure(
                title = "Haptics",
                icon = UiIcon.Tune,
                trailing = UiRowTrailing.Switch,
                switchChecked = false,
            ),
        )
        column.addView(
            UiRow(context).configure(
                title = "Light or dark",
                icon = UiIcon.DarkMode,
                trailing = UiRowTrailing.Value,
                value = "System",
            ),
        )
        column.addView(
            UiRow(context).configure(
                title = "App info",
                icon = UiIcon.Info,
                trailing = UiRowTrailing.OutsideArrow,
            ),
        )
        column.addView(
            UiRow(context).configure(
                title = "Uninstall",
                icon = UiIcon.Delete,
                destructive = true,
            ),
        )
        column.addView(uiSectionHeading(context, "Buttons and chips"))
        val largeFont =
            context.resources.configuration.fontScale > 1.15f
        column.addView(
            gapped(
                context,
                stacked = largeFont,
                UiButton.create(
                    context,
                    "Add to Home",
                    UiButtonKind.Filled,
                ),
                UiButton.create(context, "Keep", UiButtonKind.Quiet),
                UiButton.create(context, "Close", UiButtonKind.Text),
            ),
        )
        column.addView(
            below(
                gapped(
                    context,
                    stacked = largeFont,
                    UiButton.create(
                        context,
                        "Delete",
                        UiButtonKind.Delete,
                    ),
                ),
            ),
        )
        column.addView(
            below(
                gapped(
                    context,
                    stacked = largeFont,
                    UiButton.create(
                        context,
                        "Disabled",
                        UiButtonKind.Filled,
                        enabled = false,
                    ),
                    UiButton.create(
                        context,
                        "Disabled quiet",
                        UiButtonKind.Quiet,
                        enabled = false,
                    ),
                ),
            ),
        )
        val chipRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        chipRow.addView(
            weighted(UiChip(context).configure("Travel", selected = true)),
        )
        chipRow.addView(
            weighted(UiChip(context).configure("Work")).apply {
                (layoutParams as LinearLayout.LayoutParams)
                    .marginStart = uiDp(PART_GAP_DP)
            },
        )
        chipRow.addView(
            UiBadge(context).configure(3).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    marginStart = uiDp(PART_GAP_DP)
                }
            },
        )
        column.addView(below(chipRow))
        column.addView(uiSectionHeading(context, "Field and choice"))
        column.addView(
            UiField(context).configure(
                label = "Name",
                value = "Aurora Notes",
                hint = "App name",
            ),
        )
        column.addView(
            spaced(
                UiField(context).configure(
                    label = "Name",
                    value = "",
                    error = "A name is needed",
                ),
            ),
        )
        column.addView(
            spaced(
                UiChoice(context).configure(
                    options = listOf("Light", "Dark", "System"),
                    selected = setOf(2),
                    multiple = false,
                ) {},
            ),
        )
        column.addView(
            UiChoice(context).configure(
                options = listOf("Work", "Travel"),
                selected = setOf(0),
                multiple = true,
            ) {},
        )
        column.addView(uiSectionHeading(context, "Labels and icons"))
        val labelRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        listOf(
            "Aurora Notes",
            "Northwind Railways",
            "A Very Long Invented Application Name",
        ).forEach { name ->
            labelRow.addView(
                UiLabel(context).apply {
                    configure(name, color = palette.onSurface)
                    layoutParams = LinearLayout.LayoutParams(
                        uiDp(72),
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { marginEnd = uiDp(8) }
                },
            )
        }
        column.addView(labelRow)
        val iconRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        listOf(
            UiIcon.Search, UiIcon.Settings, UiIcon.Home, UiIcon.Apps,
            UiIcon.Star, UiIcon.Lock, UiIcon.Notifications,
            UiIcon.Widgets, UiIcon.Folder, UiIcon.Share,
        ).forEach { icon ->
            iconRow.addView(
                icon.imageView(context, tint = palette.onSurface),
            )
        }
        column.addView(iconRow)
        column.addView(
            UiState(context).configure(
                icon = UiIcon.Search,
                sentence = "Nothing found for this search.",
                buttonLabel = "Clear search",
            ),
        )
        scroll.addView(column)
        root.addView(scroll)
        return root
    }

    /**
     * The sheet with a message above it. [size] is the stage
     * in dp: the host is laid out first, so menu width and
     * the sheet and dialog height caps follow this stage.
     */
    fun sheetAndMessage(
        context: Context,
        dark: Boolean,
        size: Pair<Int, Int> = PHONE,
    ): View {
        val (root, host) = overlayStage(
            context,
            dark,
            "Kit sheet and message",
            size,
        )
        UiSheet.show(
            host,
            "Choose a category",
            UiChoice(context).configure(
                options = listOf("Travel", "Work", "Music"),
                selected = setOf(0),
                multiple = false,
            ) {},
        )
        UiMessage.showUndo(host, "Removed from Home") {}
        settleAnimations(root)
        return root
    }

    fun dialog(
        context: Context,
        dark: Boolean,
        size: Pair<Int, Int> = PHONE,
    ): View {
        val (root, host) = overlayStage(context, dark, "Kit dialog", size)
        UiDialog.confirm(
            host = host,
            title = "Uninstall Aurora Notes?",
            message = "The app and its data are removed.",
            confirmLabel = "Uninstall",
            destructive = true,
        ) {}
        settleAnimations(root)
        return root
    }

    private fun overlayStage(
        context: Context,
        dark: Boolean,
        heading: String,
        size: Pair<Int, Int>,
    ): Pair<FrameLayout, UiOverlayHost> {
        installPalette(dark)
        val palette = UiTheme.current
        val root = FrameLayout(context).apply {
            setBackgroundColor(palette.background)
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = uiDp(16)
            setPadding(pad, pad, pad, pad)
        }
        content.addView(TextView(context).apply {
            text = "$heading, ${if (dark) "dark" else "light"}"
            applyUiType(UiTypeRole.Title, color = palette.onSurface)
        })
        content.addView(
            UiRow(context).configure(
                title = "Aurora Notes",
                subtitle = "Invented app",
                icon = UiIcon.Apps,
                trailing = UiRowTrailing.Arrow,
            ),
        )
        root.addView(content)
        val host = addHost(context, root, size)
        return root to host
    }

    private fun addHost(
        context: Context,
        root: FrameLayout,
        size: Pair<Int, Int>,
    ): UiOverlayHost {
        val host = UiOverlayHost(context)
        root.addView(
            host,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        val width = context.uiDp(size.first)
        val height = context.uiDp(size.second)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(
                width,
                View.MeasureSpec.EXACTLY,
            ),
            View.MeasureSpec.makeMeasureSpec(
                height,
                View.MeasureSpec.EXACTLY,
            ),
        )
        root.layout(0, 0, width, height)
        return host
    }

    fun menu(
        context: Context,
        dark: Boolean,
        secondPage: Boolean = false,
        size: Pair<Int, Int> = PHONE,
    ): View {
        installPalette(dark)
        val palette = UiTheme.current
        val root = FrameLayout(context).apply {
            setBackgroundColor(palette.background)
        }
        val host = addHost(context, root, size)
        UiMenu(context).show(
            host = host,
            header = "Aurora Notes",
            firstPage = listOf(
                UiMenuItem("Remove from Home", UiIcon.Remove),
                UiMenuItem("Edit name", UiIcon.Edit),
                UiMenuItem(
                    "Uninstall",
                    UiIcon.Delete,
                    destructive = true,
                ),
                UiMenuItem(
                    "More actions",
                    UiIcon.MoreHoriz,
                    opensPage = true,
                ),
            ),
            secondPage = listOf(
                UiMenuItem("Hide", UiIcon.VisibilityOff),
                UiMenuItem("Add to category", UiIcon.Category),
            ),
        )
        if (secondPage) {
            findRow(root, "More actions")?.performClick()
        }
        settleAnimations(root)
        return root
    }

    /**
     * Parts side by side at their own width, or full width one
     * under another at large font, [PART_GAP_DP] apart either
     * way. No baseline alignment: it pushes a wrapped label
     * out of the row.
     */
    private fun gapped(
        context: Context,
        stacked: Boolean,
        vararg parts: View,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = if (stacked) {
            LinearLayout.VERTICAL
        } else {
            LinearLayout.HORIZONTAL
        }
        isBaselineAligned = false
        parts.forEachIndexed { index, part ->
            val view = weighted(part)
            val params =
                view.layoutParams as LinearLayout.LayoutParams
            params.weight = 0f
            params.width = if (stacked) {
                LinearLayout.LayoutParams.MATCH_PARENT
            } else {
                LinearLayout.LayoutParams.WRAP_CONTENT
            }
            if (index > 0) {
                if (stacked) {
                    params.topMargin = uiDp(PART_GAP_DP)
                } else {
                    params.marginStart = uiDp(PART_GAP_DP)
                }
            }
            addView(view)
        }
    }

    private fun below(view: View): View = view.apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = uiDp(PART_GAP_DP) }
    }

    private fun spaced(view: View): View = view.apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = uiDp(12) }
    }

    private fun weighted(view: View): View = view.apply {
        if (this is TextView) {
            maxLines = Int.MAX_VALUE
            ellipsize = null
        }
        layoutParams = LinearLayout.LayoutParams(
            0,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            1f,
        )
    }

    private fun findRow(view: View, description: String): UiRow? {
        if (view is UiRow &&
            view.contentDescription?.toString() == description
        ) {
            return view
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findRow(view.getChildAt(index), description)?.let {
                    return it
                }
            }
        }
        return null
    }

    /** Pictures show the settled state, not mid-animation. */
    private fun settleAnimations(view: View) {
        view.alpha = 1f
        view.scaleX = 1f
        view.scaleY = 1f
        view.translationY = 0f
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                settleAnimations(view.getChildAt(index))
            }
        }
    }
}
