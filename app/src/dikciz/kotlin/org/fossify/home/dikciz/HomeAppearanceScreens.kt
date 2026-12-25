package org.fossify.home.dikciz

// Settings screens moved from DikcizSettingsDialogs.kt (P3a-T2).
// Mechanical move: bodies verbatim, receiver is the Activity;
// no behavior change.

import android.app.AlertDialog
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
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
    val themeState = configuration.themeState(catalog)
    dikcizLogger.info(
        EVENT_THEME_CATALOGUE_LOADED,
        mapOf(
            FIELD_THEME_COUNT to catalog.themes.size,
            FIELD_REJECTED_THEME_COUNT to catalog.rejectedThemeCount,
            FIELD_THEME_STATE to themeState.persistedValue,
        ),
    )
    if (catalog.rejectedThemeCount > NO_REJECTED_THEMES) {
        dikcizLogger.warn(
            EVENT_THEME_CATALOGUE_REJECTED,
            mapOf(FIELD_REJECTED_THEME_COUNT to catalog.rejectedThemeCount),
        )
    }
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(standardPadding(), NO_PADDING, standardPadding(), NO_PADDING)
        addView(createSettingsSectionHeading(getString(R.string.dikciz_theme_current_title)))
        addView(TextView(this@showThemePicker).apply {
            text = themeSelectionDescription(configuration, catalog)
            contentDescription = text
        })
        addView(createSettingsSectionHeading(getString(R.string.dikciz_theme_available_title)))
    }
    if (catalog.themes.isEmpty()) {
        form.addView(TextView(this).apply {
            text = getString(R.string.dikciz_theme_none_available)
            contentDescription = text
        })
    }
    lateinit var dialog: AlertDialog
    catalog.themes.forEach { theme ->
        form.addView(Button(this).apply {
            text = theme.title
            contentDescription = getString(R.string.dikciz_theme_apply_description, theme.title)
            setOnClickListener {
                val didApply = withSettingsBackPreserved {
                    updateConfiguration { current -> current.applyTheme(theme) }
                }
                if (!didApply) {
                    dikcizLogger.warn(
                        EVENT_THEME_APPLY_REJECTED,
                        mapOf(FIELD_THEME_ID to theme.id),
                    )
                    return@setOnClickListener
                }
                dikcizLogger.info(
                    EVENT_THEME_APPLIED,
                    mapOf(
                        FIELD_THEME_ID to theme.id,
                        FIELD_PAGE_COUNT to configuration.pages.size,
                        FIELD_WIDGET_COUNT to configuration.themeWidgetCount(),
                    ),
                )
                if (!popSettingsBack()) dialog.dismiss()
            }
            registerAutomationView(themeSemanticID(theme.id), this)
        })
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
            R.string.dikciz_settings_appearance_mode_light,
        org.fossify.home.dikciz.ui.UiMode.Dark to
            R.string.dikciz_settings_appearance_mode_dark,
        org.fossify.home.dikciz.ui.UiMode.System to
            R.string.dikciz_settings_appearance_mode_system,
    )
    val marked = org.fossify.home.dikciz.ui.UiTheme.markedMode(
        mode = configuration.appearance.mode,
        dark = org.fossify.home.dikciz.ui.UiTheme.current.dark,
    )
    val choice = org.fossify.home.dikciz.ui.UiChoice(this).configure(
        options = modes.map { getString(it.second) },
        selected = setOf(modes.indexOfFirst { it.first == marked }),
        multiple = false,
        onChosen = { index ->
            val mode = modes[index].first
            withSettingsBackPreserved {
                updateConfiguration { current ->
                    current.copy(
                        appearance = current.appearance.copy(
                            mode = mode,
                        ),
                    )
                }
            }
            if (!popSettingsBack()) activeDialog?.dismiss()
        },
    )
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_settings_appearance_mode)
        .setView(choice)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack)
}

/** PL-3.3 icon size picker (40/48/56 dp, plan 1.4). */
internal fun DikcizHomeActivity.showIconSizePicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    showAppearanceChoice(
        titleResource = R.string.dikciz_settings_icon_size,
        options = listOf(
            IconSize.Small to
                R.string.dikciz_settings_icon_size_small,
            IconSize.Standard to
                R.string.dikciz_settings_icon_size_standard,
            IconSize.Large to
                R.string.dikciz_settings_icon_size_large,
        ),
        current = homeConfiguration?.appearance?.iconSize
            ?: IconSize.Standard,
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
    showAppearanceChoice(
        titleResource = R.string.dikciz_settings_icon_shape,
        options = listOf(
            IconShape.System to
                R.string.dikciz_settings_icon_shape_system,
            IconShape.Circle to
                R.string.dikciz_settings_icon_shape_circle,
            IconShape.RoundedSquare to
                R.string.dikciz_settings_icon_shape_rounded,
            IconShape.Square to
                R.string.dikciz_settings_icon_shape_square,
        ),
        current = homeConfiguration?.appearance?.iconShape
            ?: IconShape.System,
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
    showAppearanceChoice(
        titleResource = R.string.dikciz_settings_label_lines,
        options = listOf(
            1 to R.string.dikciz_settings_label_lines_one,
            2 to R.string.dikciz_settings_label_lines_two,
        ),
        current = homeConfiguration?.appearance?.labelLines ?: 2,
        settingsBack = settingsBack,
    ) { lines ->
        updateConfiguration {
            it.copy(appearance = it.appearance.copy(labelLines = lines))
        }
    }
}

/** PL-5.3 page dots: always, only while moving, or off. */
internal fun DikcizHomeActivity.showPageDotsPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    val current = homeConfiguration?.chrome?.pageIndicatorMode
        ?: DikcizChromeConfiguration().pageIndicatorMode
    showAppearanceChoice(
        titleResource = R.string.dikciz_settings_page_dots,
        options = listOf(
            PageDotsChoice.Always to
                R.string.dikciz_settings_page_dots_always,
            PageDotsChoice.WhileMoving to
                R.string.dikciz_settings_page_dots_moving,
            PageDotsChoice.Off to
                R.string.dikciz_settings_page_dots_off,
        ),
        current = PageDotsChoice.of(current),
        settingsBack = settingsBack,
    ) { choice ->
        updateConfiguration {
            it.copy(
                chrome = it.chrome.copy(
                    pageIndicatorMode =
                        choice.modeFrom(it.chrome.pageIndicatorMode),
                ),
            )
        }
    }
}

/** PL-4.2 app list layout picker (grid default, list one switch away). */
internal fun DikcizHomeActivity.showDrawerLayoutPicker(
    settingsBack: SettingsBack = SettingsBack.Clear,
) {
    showAppearanceChoice(
        titleResource = R.string.dikciz_settings_drawer_layout,
        options = listOf(
            org.fossify.home.dikciz.drawer.DrawerLayoutMode.Grid to
                R.string.dikciz_settings_drawer_layout_grid,
            org.fossify.home.dikciz.drawer.DrawerLayoutMode.List to
                R.string.dikciz_settings_drawer_layout_list,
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

private fun <T> DikcizHomeActivity.showAppearanceChoice(
    titleResource: Int,
    options: List<Pair<T, Int>>,
    current: T,
    settingsBack: SettingsBack,
    onPick: (T) -> Unit,
) {
    val choice = org.fossify.home.dikciz.ui.UiChoice(this).configure(
        options = options.map { getString(it.second) },
        selected = setOf(options.indexOfFirst { it.first == current }),
        multiple = false,
        onChosen = { index ->
            withSettingsBackPreserved { onPick(options[index].first) }
            if (!popSettingsBack()) activeDialog?.dismiss()
        },
    )
    val dialog = DikcizDialogs.builder(this)
        .setTitle(titleResource)
        .setView(choice)
        .setNegativeButton(R.string.dikciz_dialog_close, null)
        .create()
    showActiveDialog(dialog, settingsBack = settingsBack)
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

