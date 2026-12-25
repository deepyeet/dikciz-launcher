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
 * menu/sheet/dialog/message on the overlay host, in light
 * and dark. Invented apps only (P-11).
 */
internal object UiKitScenes {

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
        val buttonRow = LinearLayout(context).apply {
            orientation = if (largeFont) {
                LinearLayout.VERTICAL
            } else {
                LinearLayout.HORIZONTAL
            }
        }
        buttonRow.addView(
            weighted(
                UiButton.create(
                    context,
                    "Uninstall",
                    UiButtonKind.Filled,
                ),
            ),
        )
        buttonRow.addView(
            weighted(
                UiButton.create(context, "Keep", UiButtonKind.Quiet),
            ),
        )
        buttonRow.addView(
            weighted(
                UiButton.create(context, "Close", UiButtonKind.Text),
            ),
        )
        if (largeFont) {
            for (index in 0 until buttonRow.childCount) {
                buttonRow.getChildAt(index).layoutParams =
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
            }
        }
        column.addView(buttonRow)
        val buttonRow2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        buttonRow2.addView(
            weighted(
                UiButton.create(
                    context,
                    "Delete",
                    UiButtonKind.Delete,
                ),
            ),
        )
        buttonRow2.addView(
            weighted(
                UiButton.create(
                    context,
                    "Disabled",
                    UiButtonKind.Filled,
                    enabled = false,
                ),
            ),
        )
        column.addView(buttonRow2)
        val chipRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        chipRow.addView(
            weighted(UiChip(context).configure("Travel", selected = true)),
        )
        chipRow.addView(weighted(UiChip(context).configure("Work")))
        chipRow.addView(
            UiBadge(context).configure(3).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { gravity = Gravity.CENTER_VERTICAL }
            },
        )
        column.addView(chipRow)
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

    fun overlays(context: Context, dark: Boolean): View {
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
            text = if (dark) {
                "Kit overlays, dark"
            } else {
                "Kit overlays, light"
            }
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
        val host = UiOverlayHost(context)
        root.addView(
            host,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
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
        UiDialog.confirm(
            host = host,
            title = "Uninstall Aurora Notes?",
            message = "The app and its data are removed.",
            confirmLabel = "Uninstall",
            destructive = true,
        ) {}
        UiMessage.showUndo(host, "Removed from Home") {}
        settleAnimations(root)
        return root
    }

    fun menu(
        context: Context,
        dark: Boolean,
        secondPage: Boolean = false,
    ): View {
        installPalette(dark)
        val palette = UiTheme.current
        val root = FrameLayout(context).apply {
            setBackgroundColor(palette.background)
        }
        val host = UiOverlayHost(context)
        root.addView(
            host,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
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
