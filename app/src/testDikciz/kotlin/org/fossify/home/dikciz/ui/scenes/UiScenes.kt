package org.fossify.home.dikciz.ui.scenes

import android.content.Context
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.dikciz.AppAnchoredPopupModel
import org.fossify.home.dikciz.AppActionMenuBuilder
import org.fossify.home.dikciz.AppActionRequest
import org.fossify.home.dikciz.AppHoldMenuCallbacks
import org.fossify.home.dikciz.AppHoldMenuView
import org.fossify.home.dikciz.AppSurface
import org.fossify.home.dikciz.AppTargetKey
import org.fossify.home.dikciz.HoldMenuBuilder
import org.fossify.home.dikciz.HoldMenuKind
import org.fossify.home.dikciz.HoldMenuView
import org.fossify.home.dikciz.AppQuickAction
import org.fossify.home.dikciz.AppQuickActionItem
import org.fossify.home.dikciz.AppShortcutItem
import org.fossify.home.dikciz.DikcizAppDrawerView
import org.fossify.home.dikciz.DikcizButtonRole
import org.fossify.home.dikciz.DikcizCategoriesWidgetView
import org.fossify.home.dikciz.DikcizCategorySection
import org.fossify.home.dikciz.DikcizCategoryTileEntry
import org.fossify.home.dikciz.DikcizDialogPalette
import org.fossify.home.dikciz.DikcizDockReason
import org.fossify.home.dikciz.DikcizDockView
import org.fossify.home.dikciz.DikcizUiStyle
import org.fossify.home.dikciz.SettingsRegistry
import org.fossify.home.dikciz.SettingsScreenId
import org.fossify.home.dikciz.settingsHost
import org.fossify.home.dikciz.WhyReason
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

/**
 * PL-0.3: the "before" scenes of plan section 5.1, invented
 * apps only (P-11). Where a real surface view exists it is used
 * (drawer, dock, anchored popup, categories widget, dialog
 * builder, settings registry texts). The Home pictures come from
 * the real activity ([UiHomeScenes], E6 A10); the menu, folder,
 * drag, resize and start scenes still compose stand-ins. The
 * old 09, 24 and 26 are gone: 63, 67 and 17 show those.
 */
internal object UiScenes {

    val names: List<String> = listOf(
        "01-home-new", "02-home-packed", "03-home-widgets", "04-home-empty",
        "05-home-locked-hold", "06-home-broken", "07-home-taskbar-reasons",
        "08-home-shortcut-row",
        "10-menu-home-4shortcuts", "11-menu-work", "12-menu-system",
        "13-menu-second-page", "14-menu-folder", "15-menu-free-space",
        "16-menu-corner-small",
        "17-drawer-grid", "18-drawer-list", "19-drawer-results",
        "20-drawer-nothing", "21-drawer-category", "22-drawer-work",
        "23-drawer-half-open",
        "25-category-widget",
        "27-drag-fits", "28-drag-nofit", "29-drag-folder-ring",
        "30-folder-open", "31-widget-resize", "32-widget-picker",
        "33-settings-root", "34-settings-home-grid", "35-settings-appearance",
        "36-settings-search", "37-settings-power", "38-settings-choice-sheet",
        "39-welcome", "40-try-search", "41-restore-preview", "42-backup-list",
        "43-kit-parts", "44-kit-overlays",
    )

    fun build(context: Context, name: String): View = when (name) {
        "01-home-new" -> UiHomeScenes.build(context, UiHomeScenes.fresh())
        "02-home-packed" -> UiHomeScenes.build(context, UiHomeScenes.packed())
        "03-home-widgets" -> home(context, tiles = 8, dock = true, widgets = true)
        "04-home-empty" -> UiHomeScenes.build(context, UiHomeScenes.empty())
        "05-home-locked-hold" ->
            UiHomeScenes.build(context, UiHomeScenes.lockedHold())
        "06-home-broken" -> UiHomeScenes.build(context, UiHomeScenes.broken())
        "07-home-taskbar-reasons" -> home(context, tiles = 8, dock = true, reasons = true)
        "08-home-shortcut-row" ->
            UiHomeScenes.build(context, UiHomeScenes.shortcutRow())
        "10-menu-home-4shortcuts" -> menu(context, shortcuts = 4)
        "11-menu-work" -> menu(context, shortcuts = 2, work = true)
        "12-menu-system" -> menu(context, shortcuts = 0, system = true)
        "13-menu-second-page" -> secondPage(context)
        "14-menu-folder" -> holdMenu(
            context, HoldMenuKind.Folder, "Travel folder",
        )
        "15-menu-free-space" -> holdMenu(
            context, HoldMenuKind.FreeSpace, "Home",
        )
        "16-menu-corner-small" ->
            menu(context, shortcuts = 4, small = true)
        "17-drawer-grid" -> drawer(context, layout = org.fossify.home.dikciz.drawer.DrawerLayoutMode.Grid, withSuggestions = true)
        "18-drawer-list" -> drawer(context, layout = org.fossify.home.dikciz.drawer.DrawerLayoutMode.List, withSuggestions = true)
        "19-drawer-results" -> drawer(context, query = "aur", withProviders = true)
        "20-drawer-nothing" -> drawer(context, query = "zzzz", withProviders = true)
        "21-drawer-category" -> drawer(context, query = "g:travel")
        "22-drawer-work" -> drawer(context, work = true, layout = org.fossify.home.dikciz.drawer.DrawerLayoutMode.List)
        "23-drawer-half-open" -> drawer(context, halfOpen = true)
        "25-category-widget" -> categoryWidget(context)
        "27-drag-fits" -> drag(context, fits = true)
        "28-drag-nofit" -> drag(context, fits = false)
        "29-drag-folder-ring" -> drag(context, fits = true, ring = true)
        "30-folder-open" -> folderOpen(context)
        "31-widget-resize" -> widgetResize(context)
        "32-widget-picker" -> widgetPicker(context)
        "33-settings-root" -> settings(context, SettingsScreenId.ROOT)
        "34-settings-home-grid" -> settings(context, SettingsScreenId.HOME_GRID)
        "35-settings-appearance" -> settings(context, SettingsScreenId.APPEARANCE)
        "36-settings-search" -> settingsSearch(context)
        "37-settings-power" -> settings(context, SettingsScreenId.POWER_AUTOMATION)
        "38-settings-choice-sheet" -> choiceSheet(context)
        "39-welcome" -> welcome(context)
        "40-try-search" -> drawer(context, query = "cob")
        "41-restore-preview" -> restorePreview(context)
        "42-backup-list" -> backupList(context)
        "43-kit-parts" -> UiKitScenes.parts(context, dark = true)
        "44-kit-overlays" ->
            UiKitScenes.sheetAndMessage(context, dark = true)
        else -> error("unknown scene $name")
    }

    /** The list layout under the suggested strip (A10, font 1.8). */
    fun appList(context: Context): View = drawer(
        context,
        layout = org.fossify.home.dikciz.drawer.DrawerLayoutMode.List,
        withSuggestions = true,
    )

    /**
     * The app list as the host builds it in light mode on a
     * phone whose system night is on: inflated under the
     * start-up dark palette, then repainted (F14).
     */
    fun appListLight(context: Context): View {
        UiKitScenes.installPalette(dark = true)
        val list = drawer(
            context,
            layout = org.fossify.home.dikciz.drawer.DrawerLayoutMode.Grid,
            withSuggestions = true,
        ) as DikcizAppDrawerView
        UiKitScenes.installPalette(dark = false)
        list.applyPalette()
        return list
    }

    /**
     * No app matches and the other sources have not answered:
     * [release] lets the held provider thread finish.
     */
    fun drawerSearching(context: Context, release: CountDownLatch): View {
        val list = DikcizAppDrawerView(context)
        list.providerResultsProvider = {
            release.await(10, TimeUnit.SECONDS)
            emptyList()
        }
        list.open(UiFixtures.apps(8), initialQuery = "zzzz")
        return list
    }

    /** The chips the host passes in from the categories widget. */
    private fun drawerCategories(
        apps: List<org.fossify.home.dikciz.DikcizLaunchableApp>,
    ) = listOf("Travel" to 0, "Media" to 6).map { (title, from) ->
        org.fossify.home.dikciz.drawer.DrawerCategory(
            id = title.lowercase(),
            title = title,
            memberKeys = apps.drop(from).take(6)
                .mapTo(mutableSetOf()) { it.serializedTargetKey },
        )
    }

    // --- helpers -------------------------------------------------

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private fun wallpaper(context: Context): FrameLayout =
        FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF1D2B3A.toInt(), 0xFF0E151D.toInt()),
            )
        }

    private fun panel(context: Context): FrameLayout =
        FrameLayout(context).apply { setBackgroundColor(DikcizDialogPalette.BACKGROUND) }

    /** Page of the settings host and first start (33 to 39). */
    private fun page(context: Context): FrameLayout =
        FrameLayout(context).apply {
            setBackgroundColor(UiTheme.current.background)
        }

    private fun column(context: Context, paddingDp: Int = 16): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(context, paddingDp)
            setPadding(pad, pad, pad, pad)
        }

    private fun text(
        context: Context,
        value: String,
        sizeSp: Float = 16f,
        color: Int = DikcizDialogPalette.FOREGROUND,
        bold: Boolean = false,
    ): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun tile(context: Context, index: Int): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            contentDescription = UiFixtures.labels[index % UiFixtures.labels.size]
            isClickable = true
            addView(ImageView(context).apply {
                setImageDrawable(UiFixtures.icon(index))
            }, LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)))
            addView(text(
                context,
                UiFixtures.labels[index % UiFixtures.labels.size],
                12f, 0xFFFFFFFF.toInt(),
            ).apply { gravity = Gravity.CENTER; maxLines = 1 })
        }

    private fun tileGrid(context: Context, count: Int): LinearLayout {
        val grid = column(context, 12)
        var index = 0
        while (index < count) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            repeat(4) {
                if (index < count) {
                    row.addView(
                        tile(context, index),
                        LinearLayout.LayoutParams(0, dp(context, 84), 1f),
                    )
                    index++
                } else {
                    row.addView(View(context), LinearLayout.LayoutParams(0, dp(context, 84), 1f))
                }
            }
            grid.addView(row)
        }
        return grid
    }

    private fun dock(context: Context, reasons: Boolean = false): DikcizDockView {
        val dock = DikcizDockView(context)
        dock.setEntries((0 until 7).map { index ->
            DikcizDockView.Entry(
                key = "invented$index",
                label = UiFixtures.labels[index],
                icon = UiFixtures.icon(index),
                semanticID = "dock:invented$index",
                onSelected = {},
                onLongPressed = {},
                reason = if (reasons) {
                    DikcizDockReason(
                        reason = WhyReason.AFTER_APP,
                        lastUsedMs = UiStageTest.FIXED_NOW_MS - 600_000,
                        anchorLabel = UiFixtures.labels[(index + 1) % UiFixtures.labels.size],
                        usageAccess = true,
                    )
                } else {
                    null
                },
            )
        })
        return dock
    }

    /** Stand-in Home behind the menu, drag and folder scenes. */
    private fun home(
        context: Context,
        tiles: Int,
        dock: Boolean,
        widgets: Boolean = false,
        reasons: Boolean = false,
    ): View {
        val root = wallpaper(context)
        val column = column(context, 8)
        if (widgets) {
            column.addView(card(context, "Invented clock widget", "09:41"))
            column.addView(card(context, "Invented weather widget", "Clear, 18 degrees"))
        }
        column.addView(tileGrid(context, tiles))
        root.addView(column)
        if (dock) {
            root.addView(dock(context, reasons), FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(context, 76),
                Gravity.BOTTOM,
            ))
        }
        return root
    }

    private fun card(context: Context, title: String, body: String): LinearLayout =
        column(context, 16).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(context, 16).toFloat()
                setColor(DikcizDialogPalette.SURFACE)
            }
            addView(text(context, title, 14f, DikcizDialogPalette.MUTED))
            addView(text(context, body, 24f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(context, 12) }
        }

    private fun menu(
        context: Context,
        shortcuts: Int,
        work: Boolean = false,
        system: Boolean = false,
        secondPage: Boolean = false,
        small: Boolean = false,
    ): View {
        val root = home(context, tiles = 8, dock = true)
        val request = AppActionRequest(
            target = AppTargetKey(
                "example.invented.app0/example.invented.app0.Main",
                "example.invented.app0",
                if (work) 10L else 0L,
            ),
            label = if (system) {
                "Invented Settings"
            } else {
                UiFixtures.labels[0]
            },
            surface = AppSurface.HOME_TILE,
            isSystemApp = system,
            canUninstall = !system,
            shortcuts = (0 until shortcuts).map { index ->
                AppShortcutItem(
                    id = "shortcut$index",
                    shortLabel = "Invented action ${index + 1}",
                    longLabel = null,
                    packageName = "example.invented.app0",
                    userSerialNumber = if (work) 10L else 0L,
                    rank = index,
                    isManifest = true,
                    isPinned = index == 0,
                )
            },
            frecencyWhyText = "Used often in the morning",
        )
        val view = AppHoldMenuView(
            context = context,
            model = AppActionMenuBuilder.buildPopup(request),
            moreModel = AppActionMenuBuilder.buildMore(request),
            icon = UiFixtures.icon(0),
            windowHeightDp = if (small) 640 else 915,
            callbacks = AppHoldMenuCallbacks(
                register = { _, _ -> },
                onShortcut = {},
                onShortcutPin = {},
                onQuickAction = {},
                onMoreAction = {},
            ),
        )
        if (secondPage) {
            // Drive the real More row, then Back is tested
            // by the model tests; picture shows page two.
            val more = findRow(view, "More actions")
            more?.performClick()
        }
        (root as FrameLayout).addView(view, FrameLayout.LayoutParams(
            dp(context, 280), FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        ))
        return root
    }

    private fun findRow(root: View, text: String): View? {
        if (root is TextView && root.text?.toString() == text) {
            var ancestor = root.parent as? View
            while (ancestor != null && !ancestor.isClickable) {
                ancestor = ancestor.parent as? View
            }
            return ancestor
        }
        if (root is android.view.ViewGroup) {
            for (index in 0 until root.childCount) {
                findRow(root.getChildAt(index), text)?.let {
                    return it
                }
            }
        }
        return null
    }

    private fun holdMenu(
        context: Context,
        kind: HoldMenuKind,
        title: String,
    ): View {
        val root = home(context, tiles = 8, dock = true)
        val view = HoldMenuView(
            context = context,
            model = HoldMenuBuilder.build(kind, title),
            register = { _, _ -> },
            onAction = {},
        )
        (root as FrameLayout).addView(view, FrameLayout.LayoutParams(
            dp(context, 280), FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        ))
        return root
    }

    private fun secondPage(context: Context): View =
        menu(context, shortcuts = 4, secondPage = true)

    private fun drawer(
        context: Context,
        query: String = "",
        work: Boolean = false,
        halfOpen: Boolean = false,
        layout: org.fossify.home.dikciz.drawer.DrawerLayoutMode =
            org.fossify.home.dikciz.drawer.DrawerLayoutMode.Grid,
        withSuggestions: Boolean = false,
        withProviders: Boolean = false,
    ): View {
        val drawer = DikcizAppDrawerView(context)
        drawer.iconProvider = { app, _ ->
            val pkgIndex = app.packageName.removePrefix("example.invented.app").toIntOrNull()
            val letterIndex = (app.label.firstOrNull()?.uppercaseChar()?.minus('A') ?: 0)
                .coerceIn(0, UiFixtures.labels.lastIndex)
            UiFixtures.icon(
                if (pkgIndex != null && pkgIndex < UiFixtures.labels.size &&
                    UiFixtures.labels[pkgIndex].startsWith(app.label.take(1))
                ) {
                    pkgIndex
                } else {
                    letterIndex
                },
            )
        }
        drawer.applyDrawerConfiguration(
            org.fossify.home.dikciz.drawer.DikcizDrawerConfiguration(layout = layout),
        )
        val apps = when {
            work -> UiFixtures.apps(8) + (0 until 4).map { UiFixtures.app(it, work = true) }
            layout == org.fossify.home.dikciz.drawer.DrawerLayoutMode.Grid &&
                query.isEmpty() && !halfOpen -> drawerGridApps()
            else -> UiFixtures.apps(24)
        }
        drawer.groupMembersByPackage = UiFixtures.apps(6).associate {
            it.packageName to setOf("Travel")
        }
        if (withSuggestions) {
            drawer.primeSuggestionsBeforeOpen(
                (0 until 4).map { index ->
                    org.fossify.home.dikciz.DikcizSuggestionStripView.Entry(
                        key = "example.invented.app$index/.Main",
                        label = UiFixtures.labels[index],
                        why = "Often",
                        icon = UiFixtures.icon(index),
                        semanticID = "launcher:drawerSuggestion:$index",
                        onSelected = {},
                        onLongPressed = {},
                    )
                },
            )
        }
        if (withProviders) {
            drawer.syncExactProviderLookup = { q ->
                listOf(
                    org.fossify.home.dikciz.DikcizSearchResult(
                        providerId = "web",
                        kind = org.fossify.home.dikciz.DikcizSearchProviderKind.Web,
                        actionId = "web",
                        title = "Search the web for \"${q.trim()}\"",
                        subtitle = "Query leaves the device only when opened",
                        tier = 5,
                        providerOrder = 3,
                    ),
                )
            }
        }
        drawer.setChipSources(drawerCategories(apps), hasContacts = false)
        if (work) {
            drawer.workState = org.fossify.home.dikciz.DrawerWorkState(
                paused = false,
                hasHomeRole = true,
            )
        }
        drawer.open(apps)
        if (work) {
            drawer.selectChip(org.fossify.home.dikciz.drawer.DrawerChip.Work)
        }
        if (query.isNotEmpty()) {
            drawer.searchInput.setText(query)
        }
        if (halfOpen) {
            val root = home(context, tiles = 8, dock = true)
            (root as FrameLayout).addView(drawer, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(context, 460),
                Gravity.BOTTOM,
            ))
            return root
        }
        return drawer
    }

    private fun drawerGridApps(): List<org.fossify.home.dikciz.DikcizLaunchableApp> {
        val labels = listOf(
            "Aurora Notes", "Amber Clock", "Atlas Maps", "Apex Tasks", "Acorn Radio",
            "Bistro Map", "Beacon Chat", "Birch Wallet", "Breeze Weather",
            "Cobalt Mail", "Cedar Docs", "Cinder Music", "Clover News",
            "Delta Photos", "Drift Podcasts", "Dune Files",
            "Ember Music", "Fable Reader", "Glacier Files", "Harbor Bank",
        )
        return labels.mapIndexed { index, label ->
            val pkg = "example.invented.grid$index"
            org.fossify.home.dikciz.DikcizLaunchableApp(
                label = label,
                component = android.content.ComponentName(pkg, "$pkg.Main"),
                packageName = pkg,
                componentString = "$pkg/$pkg.Main",
                userSerialNumber = 0L,
            )
        }
    }

    private fun categoryWidget(context: Context): View {
        val root = wallpaper(context)
        val widget = DikcizCategoriesWidgetView(context)
        widget.setSections(
            listOf(
                DikcizCategorySection(
                    categoryId = "travel", title = "Travel",
                    entries = (0 until 8).map { index ->
                        DikcizCategoryTileEntry(
                            label = UiFixtures.labels[index],
                            component = "example.invented.app$index/.Main",
                            packageName = "example.invented.app$index",
                            icon = UiFixtures.icon(index),
                            sourceCategoryId = "travel",
                        )
                    },
                ),
            ),
            columns = 4, iconSizeDp = 48, showLabels = true,
            showSearch = true,
        )
        root.addView(widget, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, dp(context, 420),
        ).apply { topMargin = dp(context, 48) })
        return root
    }

    private fun drag(context: Context, fits: Boolean, ring: Boolean = false): View {
        val root = wallpaper(context)
        val gridLayout = org.fossify.home.dikciz.DikcizPageGridLayout(context).apply {
            grid = org.fossify.home.dikciz.DikcizNativeGrid(
                columns = 8,
                rows = 6,
                gapDP = 8,
                outerPaddingDP = 12,
            )
            isGridGuideVisible = true
            isVerticalRailVisible = false
            isHorizontalRailVisible = false
            val pad = dp(context, 12)
            setPadding(pad, pad, pad, pad)
            originPlaceholderCell = org.fossify.home.dikciz.DikcizGridRectangle(6, 0, 2, 1)
            dropPreview = when {
                ring -> org.fossify.home.dikciz.GridDropPreview.FolderRing(
                    cell = org.fossify.home.dikciz.DikcizGridRectangle(2, 2, 2, 1),
                    progress = 1f,
                    armed = true,
                    label = context.getString(org.fossify.home.R.string.dikciz_drag_new_folder),
                )
                fits -> org.fossify.home.dikciz.GridDropPreview.Fits(
                    org.fossify.home.dikciz.DikcizGridRectangle(4, 2, 2, 1),
                )
                else -> org.fossify.home.dikciz.GridDropPreview.NoFit(
                    org.fossify.home.dikciz.DikcizGridRectangle(2, 2, 4, 1),
                )
            }
        }
        val placedCells = listOf(
            org.fossify.home.dikciz.DikcizGridRectangle(0, 0, 2, 1),
            org.fossify.home.dikciz.DikcizGridRectangle(2, 0, 2, 1),
            org.fossify.home.dikciz.DikcizGridRectangle(4, 0, 2, 1),
            org.fossify.home.dikciz.DikcizGridRectangle(0, 1, 2, 1),
            org.fossify.home.dikciz.DikcizGridRectangle(2, 2, 2, 1),
            org.fossify.home.dikciz.DikcizGridRectangle(4, 1, 2, 1),
            org.fossify.home.dikciz.DikcizGridRectangle(6, 1, 2, 1),
        )
        placedCells.forEachIndexed { idx, cell ->
            gridLayout.addView(
                tile(context, idx),
                org.fossify.home.dikciz.DikcizPageGridLayout.LayoutParams(cell),
            )
        }
        root.addView(
            gridLayout,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ).apply {
                bottomMargin = dp(context, 84)
            },
        )
        val ghost = tile(context, 3).apply {
            scaleX = org.fossify.home.dikciz.HomeInteractionController.LIFT_SCALE
            scaleY = org.fossify.home.dikciz.HomeInteractionController.LIFT_SCALE
            elevation = dp(context, org.fossify.home.dikciz.ui.UiSize.ELEVATION_DRAGGED_DP).toFloat()
        }
        root.addView(
            ghost,
            FrameLayout.LayoutParams(dp(context, 88), dp(context, 84)).apply {
                leftMargin = dp(context, when {
                    ring -> 176
                    !fits -> 228
                    else -> 206
                })
                topMargin = dp(context, when {
                    ring -> 352
                    !fits -> 304
                    else -> 296
                })
            },
        )
        if (!fits) {
            val reason = TextView(context).apply {
                text = context.getString(
                    org.fossify.home.R.string.dikciz_drag_rejected_needs_cells,
                    4,
                    1,
                )
                applyUiType(
                    UiTypeRole.Body,
                    color = UiTheme.current.onErrorContainer,
                )
                background = uiSurfaceDrawable(
                    fill = UiTheme.current.errorContainer,
                    cornerDp = org.fossify.home.dikciz.ui.UiSize.CORNER_CARD_DP,
                )
                val padH = dp(context, 16)
                val padV = dp(context, 10)
                setPadding(padH, padV, padH, padV)
            }
            root.addView(
                reason,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                ).apply { bottomMargin = dp(context, 100) },
            )
        }
        root.addView(
            dock(context, reasons = false),
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(context, 76),
                Gravity.BOTTOM,
            ),
        )
        return root
    }

    private fun folderOpen(context: Context): View {
        val root = home(context, tiles = 8, dock = true) as FrameLayout
        val scrim = View(context).apply {
            setBackgroundColor(0x88000000.toInt())
        }
        root.addView(
            scrim,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        val panel = org.fossify.home.dikciz.folders.FolderPanelView(
            context = context,
            title = "Travel",
            initialByUse = false,
            canEdit = true,
            startRenaming = false,
            onRename = {},
            onToggleOrder = {},
            onClose = {},
        )
        val entries = (0 until 8).map { idx ->
            val app = UiFixtures.app(idx)
            org.fossify.home.dikciz.folders.FolderPanelView.MemberEntry(
                app = app,
                component = app.component.flattenToShortString(),
                icon = UiFixtures.icon(idx),
                showLabel = true,
            )
        }
        panel.bindMembers(entries, onTap = {})
        root.addView(
            panel,
            FrameLayout.LayoutParams(
                dp(context, 360),
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )
        return root
    }

    private fun widgetResize(context: Context): View {
        val root = home(context, tiles = 4, dock = true, widgets = true) as FrameLayout
        val overlay = org.fossify.home.dikciz.ResizeFrameOverlayView(
            context = context,
            widgetTitle = "Invented clock",
            constraints = org.fossify.home.dikciz.WidgetResizeConstraints(),
            tuning = org.fossify.home.dikciz.GestureTuning(holdTimeoutMs = 500L),
            onFillWidth = {},
            onFillHeight = {},
        )
        overlay.updateLayout(
            widgetRectDp = org.fossify.home.dikciz.DpRect(12f, 12f, 400f, 192f),
            screenRectDp = org.fossify.home.dikciz.DpRect(0f, 0f, 412f, 915f),
            cell = org.fossify.home.dikciz.DikcizGridRectangle(0, 0, 8, 2),
        )
        root.addView(
            overlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        return root
    }

    private fun widgetPicker(context: Context): View {
        val grid = org.fossify.home.dikciz.DikcizNativeGrid.BUNDLED_DEFAULT
        fun fakeProvider(pkg: String, cls: String): android.appwidget.AppWidgetProviderInfo =
            android.appwidget.AppWidgetProviderInfo().apply {
                provider = android.content.ComponentName(pkg, cls)
            }
        val personalCategory = org.fossify.home.dikciz.WidgetPickerCategory(
            automationID = "apps",
            label = context.getString(org.fossify.home.R.string.dikciz_widget_picker_apps_category),
            icon = UiFixtures.icon(0),
            entries = emptyList(),
            applications = listOf(
                org.fossify.home.dikciz.WidgetPickerApplication(
                    packageName = "example.invented.clock",
                    label = "Aurora Clock",
                    icon = UiFixtures.icon(0),
                    providers = listOf(
                        org.fossify.home.dikciz.ProviderWidgetPickerEntry(
                            providerInfo = fakeProvider("example.invented.clock", ".AnalogWidget"),
                            label = "World clock",
                            preview = UiFixtures.icon(0),
                            description = "Local and home time zones",
                            askedSpan = org.fossify.home.dikciz.DikcizGridSpan(4, 2),
                        ),
                    ),
                ),
            ),
        )
        val workCategory = org.fossify.home.dikciz.WidgetPickerCategory(
            automationID = "work",
            label = context.getString(org.fossify.home.R.string.dikciz_widget_picker_work_section),
            icon = UiFixtures.icon(2),
            entries = emptyList(),
            applications = listOf(
                org.fossify.home.dikciz.WidgetPickerApplication(
                    packageName = "example.invented.mail",
                    label = "Cobalt Mail",
                    icon = UiFixtures.icon(2),
                    isWorkProfile = true,
                    userSerialNumber = 10L,
                    providers = listOf(
                        org.fossify.home.dikciz.ProviderWidgetPickerEntry(
                            providerInfo = fakeProvider("example.invented.mail", ".InboxWidget"),
                            label = "Work inbox",
                            preview = UiFixtures.icon(2),
                            description = "Unread messages for your work profile",
                            askedSpan = org.fossify.home.dikciz.DikcizGridSpan(8, 2),
                            isWorkProfile = true,
                            userSerialNumber = 10L,
                        ),
                    ),
                ),
            ),
            isWorkSection = true,
        )
        val frecencyCategory = org.fossify.home.dikciz.WidgetPickerCategory(
            automationID = "dikciz",
            label = context.getString(org.fossify.home.R.string.dikciz_widget_picker_frecency_section),
            icon = UiFixtures.icon(3),
            entries = listOf(
                org.fossify.home.dikciz.NativeWidgetPickerEntry(
                    type = org.fossify.home.dikciz.NativeWidgetType.Suggestions,
                    label = context.getString(org.fossify.home.R.string.dikciz_suggestions_title),
                    description = context.getString(org.fossify.home.R.string.dikciz_suggestions_widget_description),
                    askedSpan = org.fossify.home.dikciz.DikcizGridSpan(8, 2),
                ),
                org.fossify.home.dikciz.NativeWidgetPickerEntry(
                    type = org.fossify.home.dikciz.NativeWidgetType.Categories,
                    label = context.getString(org.fossify.home.R.string.dikciz_categories_title),
                    description = context.getString(org.fossify.home.R.string.dikciz_categories_widget_description),
                    askedSpan = org.fossify.home.dikciz.DikcizGridSpan(8, 6),
                ),
            ),
        )
        return org.fossify.home.dikciz.widgets.WidgetPickerView(
            context = context,
            categories = listOf(personalCategory, workCategory, frecencyCategory),
            grid = grid,
            isPageFull = false,
            callbacks = org.fossify.home.dikciz.widgets.WidgetPickerCallbacks(
                onClose = {},
                onSelectEntry = {},
                onBeginDragEntry = { _, _, _, _ -> false },
            ),
        )
    }

    /** Real FrecencySettingsHost view for golden pictures (PL-7.1/7.2). */
    fun settings(
        context: Context,
        screen: SettingsScreenId,
        mode: org.fossify.home.dikciz.ui.UiMode = org.fossify.home.dikciz.ui.UiMode.Dark,
        searchQuery: String? = null,
        isDefaultHome: Boolean = true,
        learnedApps: Boolean = false,
    ): View {
        var capturedHostView: View? = null
        UiHomeScenes.build(
            context,
            UiHomeScene(
                mode = mode,
                configure = { cfg ->
                    if (learnedApps) {
                        cfg.copy(
                            frecency = cfg.frecency.copy(
                                pins = listOf(UiHomeScenes.component(0), UiHomeScenes.component(1)),
                                demotions = mapOf("example.invented.app2" to 0.5),
                                dontLearn = listOf("example.invented.app3"),
                            ),
                        )
                    } else {
                        cfg
                    }
                },
                after = { activity ->
                    val host = activity.settingsHost()
                    host.defaultHomeCheck = { isDefaultHome }
                    host.open(screen)
                    if (!searchQuery.isNullOrEmpty()) {
                        host.searchInputView?.setText(searchQuery)
                    }
                    capturedHostView = host.hostView
                },
            ),
        )
        val view = checkNotNull(capturedHostView) { "settings host view not created" }
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        return FrameLayout(context).apply {
            val w = dp(context, 412)
            val h = dp(context, 915)
            minimumWidth = w
            minimumHeight = h
            addView(view, FrameLayout.LayoutParams(w, h))
        }
    }

    private fun settingsSearch(context: Context): View =
        settings(context, SettingsScreenId.ROOT, searchQuery = "dock")

    private fun choiceSheet(context: Context): View {
        val root = settings(context, SettingsScreenId.APPEARANCE) as FrameLayout
        val palette = UiTheme.current
        val scrim = View(context).apply {
            setBackgroundColor(0x88000000.toInt())
        }
        root.addView(
            scrim,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        val themes = listOf(
            org.fossify.home.dikciz.DikcizTheme(
                id = "amber",
                title = "Amber",
                launcherBackground = org.fossify.home.dikciz.DikcizLauncherBackground(
                    color = "#141311",
                ),
                widgetStyle = org.fossify.home.dikciz.DikcizStyle(
                    background = org.fossify.home.dikciz.DikcizBackgroundStyle(color = "#221F1B"),
                    border = org.fossify.home.dikciz.DikcizBorderStyle(color = "#E5A03D"),
                ),
            ),
            org.fossify.home.dikciz.DikcizTheme(
                id = "paper",
                title = "Warm Paper",
                launcherBackground = org.fossify.home.dikciz.DikcizLauncherBackground(
                    color = "#F6F3EC",
                ),
                widgetStyle = org.fossify.home.dikciz.DikcizStyle(
                    background = org.fossify.home.dikciz.DikcizBackgroundStyle(color = "#EDE8DD"),
                    border = org.fossify.home.dikciz.DikcizBorderStyle(color = "#28587B"),
                ),
            ),
            org.fossify.home.dikciz.DikcizTheme(
                id = "slate",
                title = "Slate",
                launcherBackground = org.fossify.home.dikciz.DikcizLauncherBackground(
                    color = "#101622",
                ),
                widgetStyle = org.fossify.home.dikciz.DikcizStyle(
                    background = org.fossify.home.dikciz.DikcizBackgroundStyle(color = "#192233"),
                    border = org.fossify.home.dikciz.DikcizBorderStyle(color = "#68A8FF"),
                ),
            ),
        )
        val palettesById = mapOf(
            "amber" to org.fossify.home.dikciz.ui.UiPalette.fromSeeds(
                dark = true,
                neutralSeed = 0xFF141311.toInt(),
                accentSeed = 0xFFE5A03D.toInt(),
            ),
            "paper" to org.fossify.home.dikciz.ui.UiPalette.fromSeeds(
                dark = false,
                neutralSeed = 0xFFF6F3EC.toInt(),
                accentSeed = 0xFF28587B.toInt(),
            ),
            "slate" to org.fossify.home.dikciz.ui.UiPalette.fromSeeds(
                dark = true,
                neutralSeed = 0xFF101622.toInt(),
                accentSeed = 0xFF68A8FF.toInt(),
            ),
        )
        val sheetCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val r = dp(context, 24).toFloat()
            background = GradientDrawable().apply {
                setColor(palette.surfaceRaised)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            val handle = View(context).apply {
                background = GradientDrawable().apply {
                    setColor(palette.divider)
                    cornerRadius = dp(context, 2).toFloat()
                }
            }
            addView(
                handle,
                LinearLayout.LayoutParams(dp(context, 36), dp(context, 4)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = dp(context, 10)
                    bottomMargin = dp(context, 8)
                },
            )
            addView(
                TextView(context).apply {
                    text = context.getString(org.fossify.home.R.string.dikciz_settings_themes)
                    applyUiType(UiTypeRole.Title, color = palette.onSurface)
                    setPadding(dp(context, 20), dp(context, 4), dp(context, 20), dp(context, 12))
                },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            val body = org.fossify.home.dikciz.buildThemeSheetContent(
                context = context,
                themes = themes,
                rejectedThemes = emptyList(),
                selectedId = "amber",
                paletteForTheme = { theme -> palettesById[theme.id] ?: palette },
                onPreview = {},
                onUse = {},
                onCancel = {},
            )
            addView(
                body,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        root.addView(
            sheetCard,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ),
        )
        return root
    }

    private fun welcome(context: Context): View {
        val root = page(context)
        val column = column(context, 24).apply { gravity = Gravity.CENTER_HORIZONTAL }
        column.addView(text(context, "Frecency", 32f, bold = true))
        column.addView(text(
            context,
            "Search finds your apps by how you use them.",
            16f, DikcizDialogPalette.MUTED,
        ))
        column.addView(Button(context).apply {
            text = "Get started"
            DikcizUiStyle.button(this, DikcizButtonRole.Primary)
        })
        root.addView(column)
        return root
    }

    private fun restorePreview(context: Context): View {
        val root = panel(context)
        val column = column(context)
        column.addView(text(context, "Restore backup", 22f, bold = true))
        column.addView(card(context, "Backup from 2026-12-20", "Layout, settings and learned history"))
        column.addView(text(
            context,
            "Your current Home screen is replaced. A rollback copy is kept.",
            14f, DikcizDialogPalette.MUTED,
        ))
        column.addView(Button(context).apply {
            text = "Restore"
            DikcizUiStyle.button(this, DikcizButtonRole.Primary)
        })
        column.addView(Button(context).apply {
            text = "Cancel"
            DikcizUiStyle.button(this, DikcizButtonRole.Neutral)
        })
        root.addView(column)
        return root
    }

    private fun backupList(context: Context): View {
        val root = panel(context)
        val column = column(context)
        column.addView(text(context, "Backups", 22f, bold = true))
        listOf("2026-12-20 09:41", "2026-12-13 09:41", "2026-12-06 09:41").forEach { date ->
            column.addView(card(context, date, "Invented backup"))
        }
        root.addView(column)
        return root
    }


}
