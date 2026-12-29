package org.fossify.home.dikciz

// Settings screens moved from DikcizSettingsDialogs.kt (P3a-T2).
// Mechanical move: bodies verbatim, receiver is the Activity;
// no behavior change.

import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import org.fossify.home.R
import org.fossify.home.dikciz.home.PageDotsChoice
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_SETTINGS_PAGES_SAVED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_THEME_APPLIED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_THEME_APPLY_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_THEME_CATALOGUE_LOADED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_THEME_CATALOGUE_LOAD_FAILED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_THEME_CATALOGUE_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.EVENT_PAGE_GRID_REJECTED
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_ERROR_CLASS
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_PAGE_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_SETTING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_REASON
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_REJECTED_THEME_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_THEME_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_THEME_ID
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_THEME_STATE
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.FIELD_WIDGET_COUNT
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_REJECTED_THEMES
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.NO_PADDING
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.REASON_GRID_VALUE_OUT_OF_RANGE
import org.fossify.home.dikciz.DikcizHomeActivity.AppearanceEditorTarget
import org.fossify.home.dikciz.ui.uiDp

private val BACKGROUND_DIM_CHOICES = listOf(0, 20, 40, 60)
private const val BACKGROUND_SAMPLE_WIDTH_DP = 80
private const val BACKGROUND_SAMPLE_HEIGHT_DP = 150

internal fun DikcizHomeActivity.showDefaultAppearanceDialog(scope: AppearanceDefaultScope, settingsBack: SettingsBack = SettingsBack.Clear) {
    val configuration = homeConfiguration ?: return
    val target = AppearanceEditorTarget(
        semanticID = "defaults:${scope.semanticID}",
        scope = "default_${scope.semanticID}",
    )
    showAppearanceDialog(
        target = target,
        title = getString(scope.titleResourceID),
        initialStyle = configuration.styleDefaults.styleFor(scope),
        onReset = {
            updateConfiguration { current ->
                current.copy(
                    styleDefaults = current.styleDefaults.withStyle(
                        scope,
                        DikcizStyle(),
                    ),
                )
            }
        },
        onSave = { style ->
            updateConfiguration { current ->
                current.copy(styleDefaults = current.styleDefaults.withStyle(scope, style))
            }
        },
        settingsBack = settingsBack,
    )
}

internal fun DikcizHomeActivity.showThemePicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
    onDismiss: () -> Unit = {},
) {
    if (overlayHostOrNull() != null) {
        showThemeChoiceSheet(onDismiss = onDismiss)
        return
    }
    // Fallback outside overlay host (e.g. standalone walkthrough).
    val configuration = homeConfiguration ?: return
    val catalog = try {
        dikcizThemeStore.loadCatalog()
    } catch (exception: HomeConfigException) {
        dikcizLogger.error(
            EVENT_THEME_CATALOGUE_LOAD_FAILED,
            mapOf(FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        DikcizMessages.show(this, R.string.dikciz_theme_catalogue_unavailable, long = true)
        return
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
    }
    lateinit var dialog: AlertDialog
    catalog.themes.forEach { theme ->
        form.addView(
            org.fossify.home.dikciz.ui.UiButton.create(
                this,
                theme.title,
                org.fossify.home.dikciz.ui.UiButtonKind.Quiet,
            ) {
                val didApply = withSettingsBackPreserved {
                    updateConfiguration { current -> current.applyTheme(theme) }
                }
                if (didApply && !popSettingsBack()) dialog.dismiss()
            }.also { registerAutomationView(themeSemanticID(theme.id), it) },
        )
    }
    dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_theme_picker_title)
        .setView(form)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack) {
        clearThemeAutomationViews()
        publishAutomationUIRendered()
        onDismiss()
    }
}

internal fun DikcizHomeActivity.saveSettingsPages(
    titleInputs: Map<String, EditText>,
): Boolean {
    val blank = titleInputs.values.firstOrNull { it.text.isBlank() }
    if (blank != null) {
        blank.error = getString(R.string.dikciz_page_title_blank)
        blank.requestFocus()
        DikcizMessages.show(this, R.string.dikciz_page_title_blank, long = true)
        return false
    }
    val titles = titleInputs.mapValues { (_, input) -> input.text.toString().trim() }
    val didSave = updateConfiguration { currentConfiguration ->
        currentConfiguration.copy(
            pages = currentConfiguration.pages.map { page ->
                page.copy(title = titles[page.id].orEmpty())
            },
        )
    }
    if (didSave) {
        dikcizLogger.info(
            EVENT_SETTINGS_PAGES_SAVED,
            mapOf(FIELD_PAGE_COUNT to titleInputs.size),
        )
    }
    return didSave
}

internal fun DikcizHomeActivity.saveSettingsGrid(gridInputs: Map<DikcizGridSetting, EditText>) {
    val configuration = homeConfiguration ?: return
    var candidate = configuration.nativeGrid
    gridInputs.forEach { (setting, input) ->
        val value = input.text.toString().trim().toIntOrNull()
        if (value == null || value < setting.minimum || value > setting.maximum) {
            dikcizLogger.warn(
                EVENT_PAGE_GRID_REJECTED,
                mapOf(
                    FIELD_REASON to REASON_GRID_VALUE_OUT_OF_RANGE,
                    FIELD_SETTING to setting.persistedValue,
                ),
            )
            val message = getString(
                R.string.dikciz_settings_grid_value_invalid,
                getString(setting.labelResourceID),
                setting.minimum,
                setting.maximum,
            )
            input.error = message
            input.requestFocus()
            DikcizMessages.show(this, message, long = true)
            return
        }
        input.error = null
        candidate = setting.write(candidate, value)
    }
    applyNativeGrid(candidate)
}

/**
 * PL-1.1 light/dark/system choice (appearance.mode). The
 * current mode is always marked (UiChoice); choosing writes
 * the key, which serializes only because it changed.
 */
internal fun DikcizHomeActivity.showAppearanceModePicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val configuration = homeConfiguration ?: return
    val modes = listOf(
        org.fossify.home.dikciz.ui.UiMode.Light to
            getString(R.string.dikciz_settings_appearance_mode_light),
        org.fossify.home.dikciz.ui.UiMode.Dark to
            getString(R.string.dikciz_settings_appearance_mode_dark),
        org.fossify.home.dikciz.ui.UiMode.System to
            getString(R.string.dikciz_settings_appearance_mode_system),
    )
    val marked = org.fossify.home.dikciz.ui.UiTheme.markedMode(
        mode = configuration.appearance.mode,
        dark = org.fossify.home.dikciz.ui.UiTheme.current.dark,
    )
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_appearance_mode),
        options = modes,
        current = marked,
        sampleView = modeSampleView(),
        settingsBack = settingsBack,
    ) { mode ->
        updateConfiguration { current ->
            current.copy(appearance = current.appearance.copy(mode = mode))
        }
    }
}

/** PL-3.3 icon size picker (40/48/56 dp, plan 1.4). */
internal fun DikcizHomeActivity.showIconSizePicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val current = homeConfiguration?.appearance?.iconSize ?: IconSize.Standard
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_icon_size),
        options = listOf(
            IconSize.Small to getString(R.string.dikciz_settings_icon_size_small),
            IconSize.Standard to getString(R.string.dikciz_settings_icon_size_standard),
            IconSize.Large to getString(R.string.dikciz_settings_icon_size_large),
        ),
        current = current,
        sampleView = iconSizeSampleView(current),
        settingsBack = settingsBack,
    ) { size ->
        updateConfiguration {
            it.copy(appearance = it.appearance.copy(iconSize = size))
        }
    }
}

/** PL-3.3 icon shape picker. */
internal fun DikcizHomeActivity.showIconShapePicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val current = homeConfiguration?.appearance?.iconShape ?: IconShape.System
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_icon_shape),
        options = listOf(
            IconShape.System to getString(R.string.dikciz_settings_icon_shape_system),
            IconShape.Circle to getString(R.string.dikciz_settings_icon_shape_circle),
            IconShape.RoundedSquare to getString(R.string.dikciz_settings_icon_shape_rounded),
            IconShape.Square to getString(R.string.dikciz_settings_icon_shape_square),
        ),
        current = current,
        sampleView = iconShapeSampleView(current),
        settingsBack = settingsBack,
    ) { shape ->
        updateConfiguration {
            it.copy(appearance = it.appearance.copy(iconShape = shape))
        }
    }
}

/** PL-3.4 app name lines; one line restores PL-2. */
internal fun DikcizHomeActivity.showLabelLinesPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_label_lines),
        options = listOf(
            1 to getString(R.string.dikciz_settings_label_lines_one),
            2 to getString(R.string.dikciz_settings_label_lines_two),
        ),
        current = homeConfiguration?.appearance?.labelLines ?: 2,
        settingsBack = settingsBack,
    ) { lines ->
        updateConfiguration {
            it.copy(appearance = it.appearance.copy(labelLines = lines))
        }
    }
}

/** Home's own picture, if one is set. Android's wallpaper is not one: Frecency cannot redraw that. */
internal val HomeConfiguration.ownPicture: String?
    get() = launcherBackground?.wallpaper

internal fun Context.backgroundFitLabel(fit: DikcizBackgroundFit): String = getString(
    when (fit) {
        DikcizBackgroundFit.Crop -> R.string.dikciz_settings_background_fit_crop
        DikcizBackgroundFit.Fit -> R.string.dikciz_settings_background_fit_fit
        DikcizBackgroundFit.Stretch -> R.string.dikciz_settings_background_fit_stretch
    },
)

internal fun Context.backgroundDimLabel(dim: Int): String =
    if (dim == 0) {
        getString(R.string.dikciz_settings_background_dim_none)
    } else {
        getString(R.string.dikciz_settings_background_dim_percent, dim)
    }

/** PL-9.4 how Home's own picture meets the screen. */
internal fun DikcizHomeActivity.showBackgroundFitPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val background = ownPictureBackground() ?: return
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_background_fit),
        options = DikcizBackgroundFit.entries.map { it to backgroundFitLabel(it) },
        current = background.fit,
        sampleView = backgroundSampleView(background),
        semanticIdFor = { "settings:background-fit:${it.persistedValue}" },
        clearSemanticPrefix = "settings:background-fit:",
        settingsBack = settingsBack,
    ) { fit ->
        updateOwnPicture { it.copy(fit = fit) }
    }
}

/** PL-9.4 darkening of Home's own picture, so names stay readable. */
internal fun DikcizHomeActivity.showBackgroundDimPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val background = ownPictureBackground() ?: return
    // A value written by a file or a remote command stays selectable.
    val choices = (BACKGROUND_DIM_CHOICES + background.dim).distinct().sorted()
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_background_dim),
        options = choices.map { it to backgroundDimLabel(it) },
        current = background.dim,
        sampleView = backgroundSampleView(background),
        semanticIdFor = { "settings:background-dim:$it" },
        clearSemanticPrefix = "settings:background-dim:",
        settingsBack = settingsBack,
    ) { dim ->
        updateOwnPicture { it.copy(dim = dim) }
    }
}

/** The background with Home's own picture; says why there is nothing to change when there is none (P-7). */
private fun DikcizHomeActivity.ownPictureBackground(): DikcizLauncherBackground? {
    val background = homeConfiguration?.launcherBackground?.takeIf { it.wallpaper != null }
    if (background == null) {
        DikcizMessages.show(this, R.string.dikciz_settings_background_no_picture_message, long = true)
    }
    return background
}

private fun DikcizHomeActivity.updateOwnPicture(change: (DikcizLauncherBackground) -> DikcizLauncherBackground) {
    updateConfiguration { current ->
        current.copy(launcherBackground = current.launcherBackground?.let(change))
    }
}

/** The picture as it is now, in a small screen of this phone's shape. */
private fun DikcizHomeActivity.backgroundSampleView(background: DikcizLauncherBackground): View? {
    val name = background.wallpaper ?: return null
    val bitmap = loadLauncherWallpaper(File(homeConfigStore.wallpaperDirectory, name)) ?: return null
    val metrics = resources.displayMetrics
    val width = uiDp(BACKGROUND_SAMPLE_WIDTH_DP)
    val height = (width.toFloat() * metrics.heightPixels / metrics.widthPixels).toInt()
        .coerceAtMost(uiDp(BACKGROUND_SAMPLE_HEIGHT_DP))
    return choiceSampleCard {
        val picture = ImageView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            showBackgroundPicture(bitmap, background)
        }
        addView(picture, LinearLayout.LayoutParams(width, height))
    }
}

/** PL-5.3 page dots: always, only while moving, or off. */
internal fun DikcizHomeActivity.showPageDotsPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val current = PageDotsChoice.of(
        homeConfiguration?.chrome?.pageIndicatorMode
            ?: DikcizChromeConfiguration().pageIndicatorMode,
    )
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_page_dots),
        options = listOf(
            PageDotsChoice.Always to getString(R.string.dikciz_settings_page_dots_always),
            PageDotsChoice.WhileMoving to getString(R.string.dikciz_settings_page_dots_moving),
            PageDotsChoice.Off to getString(R.string.dikciz_settings_page_dots_off),
        ),
        current = current,
        sampleView = pageDotsSampleView(current),
        settingsBack = settingsBack,
    ) { choice ->
        updateConfiguration {
            it.copy(
                chrome = it.chrome.copy(
                    pageIndicatorMode = choice.modeFrom(it.chrome.pageIndicatorMode),
                ),
            )
        }
    }
}

/** PL-4.2 app list layout picker (grid default, list one switch away). */
internal fun DikcizHomeActivity.showDrawerLayoutPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_drawer_layout),
        options = listOf(
            org.fossify.home.dikciz.drawer.DrawerLayoutMode.Grid to
                getString(R.string.dikciz_settings_drawer_layout_grid),
            org.fossify.home.dikciz.drawer.DrawerLayoutMode.List to
                getString(R.string.dikciz_settings_drawer_layout_list),
        ),
        current = homeConfiguration?.drawer?.layout
            ?: org.fossify.home.dikciz.drawer.DrawerLayoutMode.Grid,
        settingsBack = settingsBack,
    ) { layout ->
        updateConfiguration {
            it.copy(drawer = it.drawer.copy(layout = layout))
        }
    }
}

/** NS-3 app list grouping: A–Z, or one section per category. */
internal fun DikcizHomeActivity.showDrawerBrowseModePicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_drawer_browse_mode),
        options = listOf(
            DrawerBrowseMode.Alphabetical to
                getString(R.string.dikciz_settings_drawer_browse_mode_alphabetical),
            DrawerBrowseMode.Grouped to
                getString(R.string.dikciz_settings_drawer_browse_mode_grouped),
        ),
        current = homeConfiguration?.categoryOrganization?.effectiveDrawerBrowseMode
            ?: DrawerBrowseMode.Alphabetical,
        subtitleNote = getString(R.string.dikciz_settings_drawer_browse_mode_note),
        settingsBack = settingsBack,
    ) { mode ->
        updateConfiguration {
            it.copy(
                categoryOrganization = it.categoryOrganization.copy(drawerBrowseMode = mode),
            )
        }
    }
}

/**
 * DW-10 drawer organisation pickers: each saves one
 * `launcher.drawerOrganization` field; the drawer picks
 * the change up on its next opening (an explicit overflow
 * choice inside the drawer applies at once instead).
 */
internal fun DikcizHomeActivity.showDrawerPresentationPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_drawer_presentation),
        options = listOf(
            DrawerCategoryPresentation.Sections to getString(
                R.string.dikciz_settings_drawer_presentation_sections,
            ),
            DrawerCategoryPresentation.Items to getString(
                R.string.dikciz_settings_drawer_presentation_items,
            ),
        ),
        current = homeConfiguration?.drawerOrganization
            ?.effectiveCategoryPresentation
            ?: DrawerCategoryPresentation.Sections,
        settingsBack = settingsBack,
    ) { choice ->
        updateConfiguration {
            it.copy(
                drawerOrganization = it.drawerOrganization.copy(
                    categoryPresentation = choice,
                ),
            )
        }
    }
}

internal fun DikcizHomeActivity.showDrawerCollapsePicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_drawer_collapse),
        options = listOf(
            DrawerSectionCollapseMode.Remember to getString(
                R.string.dikciz_settings_drawer_collapse_remember,
            ),
            DrawerSectionCollapseMode.OneRow to getString(
                R.string.dikciz_settings_drawer_collapse_one_row,
            ),
            DrawerSectionCollapseMode.Collapsed to getString(
                R.string.dikciz_settings_drawer_collapse_collapsed,
            ),
        ),
        current = homeConfiguration?.drawerOrganization
            ?.effectiveSectionCollapseMode
            ?: DrawerSectionCollapseMode.Remember,
        settingsBack = settingsBack,
    ) { choice ->
        updateConfiguration {
            it.copy(
                drawerOrganization = it.drawerOrganization.copy(
                    sectionCollapseMode = choice,
                ),
            )
        }
    }
}

internal fun DikcizHomeActivity.showDrawerAppSortPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_drawer_app_sort),
        options = listOf(
            DrawerAppSortMode.Smart to
                getString(R.string.dikciz_drawer_sort_smart),
            DrawerAppSortMode.Alphabetical to
                getString(R.string.dikciz_drawer_sort_alphabetical),
            DrawerAppSortMode.Recent to
                getString(R.string.dikciz_drawer_sort_recent),
            DrawerAppSortMode.Installed to
                getString(R.string.dikciz_drawer_sort_installed),
        ),
        current = homeConfiguration?.drawerOrganization
            ?.effectiveWithinCategorySort
            ?: DrawerAppSortMode.Alphabetical,
        settingsBack = settingsBack,
    ) { choice ->
        updateConfiguration {
            it.copy(
                drawerOrganization = it.drawerOrganization.copy(
                    withinCategorySort = choice,
                ),
            )
        }
    }
}

internal fun DikcizHomeActivity.showDrawerCategoryOrderPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_drawer_category_order),
        options = listOf(
            DrawerCategoryOrderMode.Smart to
                getString(R.string.dikciz_drawer_sort_smart),
            DrawerCategoryOrderMode.Custom to
                getString(R.string.dikciz_drawer_order_custom),
            DrawerCategoryOrderMode.Alphabetical to
                getString(R.string.dikciz_drawer_sort_alphabetical),
            DrawerCategoryOrderMode.Count to
                getString(R.string.dikciz_drawer_order_count),
        ),
        current = homeConfiguration?.drawerOrganization
            ?.effectiveCategoryOrder
            ?: DrawerCategoryOrderMode.Custom,
        settingsBack = settingsBack,
    ) { choice ->
        updateConfiguration {
            it.copy(
                drawerOrganization = it.drawerOrganization.copy(
                    categoryOrder = choice,
                ),
            )
        }
    }
}

internal fun DikcizHomeActivity.showDrawerGestureFilterPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    showKitChoiceSheet(
        title = getString(R.string.dikciz_settings_drawer_gesture_filter),
        options = listOf(
            DrawerGestureFilterMode.Filter to getString(
                R.string.dikciz_settings_drawer_gesture_filter_filter,
            ),
            DrawerGestureFilterMode.Jump to getString(
                R.string.dikciz_settings_drawer_gesture_filter_jump,
            ),
        ),
        current = homeConfiguration?.drawerOrganization
            ?.effectiveGestureFilterMode
            ?: DrawerGestureFilterMode.Filter,
        settingsBack = settingsBack,
    ) { choice ->
        updateConfiguration {
            it.copy(
                drawerOrganization = it.drawerOrganization.copy(
                    gestureFilterMode = choice,
                ),
            )
        }
    }
}

/**
 * D30-1: Back/swipe choice. The explicit choice is written
 * even when it is the one-press default, so a later default
 * change never silently flips an owner who chose it.
 */
internal fun DikcizHomeActivity.showDrawerBackBehaviorPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    showKitChoiceSheet(
        title = getString(
            R.string.dikciz_settings_drawer_back_behavior,
        ),
        options = listOf(
            org.fossify.home.dikciz.drawer.DrawerBackMode.OnePress to
                getString(
                    R.string
                        .dikciz_settings_drawer_back_behavior_one_press,
                ),
            org.fossify.home.dikciz.drawer.DrawerBackMode.Layered to
                getString(
                    R.string
                        .dikciz_settings_drawer_back_behavior_layered,
                ),
        ),
        current = homeConfiguration?.drawerNavigation
            ?.effectiveBackBehavior
            ?: org.fossify.home.dikciz.drawer.DrawerBackMode.OnePress,
        subtitleNote = getString(
            R.string
                .dikciz_settings_drawer_back_behavior_one_press_detail,
        ) + "\n" + getString(
            R.string
                .dikciz_settings_drawer_back_behavior_layered_detail,
        ),
        settingsBack = settingsBack,
    ) { choice ->
        updateConfiguration {
            it.copy(
                drawerNavigation = it.drawerNavigation.copy(
                    backBehavior = choice,
                ),
            )
        }
    }
}

/**
 * PL-3.5: mixed pictures get a soft dark gradient
 * behind the lowest part and the labels; the tone
 * itself is installed into the palette by
 * installUiTheme.
 */
internal fun DikcizHomeActivity.applyWallpaperTone() {
    val gradient = wallpaperGradient ?: return
    if (wallpaperTone.needsGradient) {
        gradient.background =
            android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable
                    .Orientation.TOP_BOTTOM,
                org.fossify.home.dikciz.ui.WALLPAPER_GRADIENT_STOPS,
            )
        gradient.visibility = View.VISIBLE
    } else {
        gradient.visibility = View.GONE
    }
    syncSystemBarAppearance()
}

