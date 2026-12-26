package org.fossify.home.dikciz

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.drawer.DrawerLayoutMode
import org.fossify.home.dikciz.home.PageDotsChoice
import org.fossify.home.dikciz.home.TaskbarGeometry
import org.fossify.home.dikciz.home.showPageOverview
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiChoice
import org.fossify.home.dikciz.ui.UiField
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiMark
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiNumberStepper
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiState
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiRippleColor
import org.fossify.home.dikciz.ui.uiSectionHeading
import org.fossify.home.dikciz.ui.uiSurfaceDrawable
import org.fossify.home.dikciz.widgets.SearchableAppPickerView

// --- 7.3 Kit choice sheets with live visual samples -------------------------

/**
 * Pure helper computing the narrow display side in dp and how many
 * taskbar icons fit without scrolling (PL-7 Commit B dockCount note).
 */
internal fun Context.taskbarFitCount(): Int {
    val metrics = resources.displayMetrics
    val density = metrics.density.takeIf { it > 0f } ?: 1f
    val widthDp = (metrics.widthPixels / density).toInt()
    val heightDp = (metrics.heightPixels / density).toInt()
    return TaskbarGeometry.fitCount(TaskbarGeometry.narrowSideDp(widthDp, heightDp))
}

internal fun Context.dockCountFitNote(chosenCount: Int, fitCount: Int): String? =
    if (chosenCount > fitCount) {
        getString(R.string.dikciz_settings_dock_count_fit_note, fitCount)
    } else {
        null
    }

/** Resolves a theme to the [UiPalette] shown when previewed or applied. */
internal fun DikcizHomeActivity.resolvePreviewPalette(
    theme: DikcizTheme,
    configuration: HomeConfiguration,
): UiPalette {
    val dark = UiTheme.resolveDark(
        mode = configuration.appearance.mode,
        systemNight = UiTheme.systemNight(this),
        themeBackgroundArgb = theme.backgroundArgb(),
    )
    return when (theme.id) {
        DikcizDynamicThemes.MATERIAL_YOU_ID ->
            UiTheme.wallpaperPalette(this, dark) ?: UiPalette.default(dark)
        else -> theme.uiPalette(dark)
    }
}

/**
 * Builds the theme picker sheet body (reusable by both live UI and golden
 * scene `38-settings-choice-sheet`). Each theme tile shows four swatches
 * (background, card, text, accent) with the current/selected tile marked.
 */
internal fun buildThemeSheetContent(
    context: Context,
    themes: List<DikcizTheme>,
    rejectedThemes: List<DikcizRejectedTheme>,
    selectedId: String?,
    paletteForTheme: (DikcizTheme) -> UiPalette,
    registerTile: (String, View) -> Unit = { _, _ -> },
    onPreview: (DikcizTheme) -> Unit,
    onUse: (DikcizTheme) -> Unit,
    onCancel: () -> Unit,
): View {
    val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }
    var currentSelectedId = selectedId ?: themes.firstOrNull()?.id

    fun render() {
        root.removeAllViews()
        val palette = UiTheme.current
        val hPad = context.uiDp(UiSize.SCREEN_MARGIN_DP)
        val vGap = context.uiDp(UiSize.spacingDp[1])

        if (themes.isEmpty()) {
            root.addView(
                UiState(context).configure(
                    icon = UiIcon.Palette,
                    sentence = context.getString(R.string.dikciz_theme_none_available),
                ),
            )
        } else {
            val tilesWrap = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(hPad, vGap, hPad, vGap)
            }
            themes.forEach { theme ->
                val isSelected = theme.id == currentSelectedId
                val themePal = paletteForTheme(theme)
                val tile = buildThemeTile(
                    context = context,
                    theme = theme,
                    themePalette = themePal,
                    hostPalette = palette,
                    selected = isSelected,
                ) {
                    currentSelectedId = theme.id
                    onPreview(theme)
                    render()
                }
                registerTile(theme.id, tile)
                tilesWrap.addView(
                    tile,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = vGap },
                )
            }
            root.addView(tilesWrap)
        }

        if (rejectedThemes.isNotEmpty()) {
            root.addView(
                uiSectionHeading(
                    context,
                    context.getString(R.string.dikciz_settings_theme_unreadable_heading),
                ),
            )
            rejectedThemes.forEach { rejected ->
                val msg = context.getString(
                    R.string.dikciz_settings_theme_unreadable_item,
                    rejected.fileName,
                    rejected.reason,
                )
                root.addView(
                    TextView(context).apply {
                        text = msg
                        contentDescription = msg
                        applyUiType(UiTypeRole.Body, color = palette.error)
                        maxLines = Int.MAX_VALUE
                        ellipsize = null
                        setPadding(hPad, context.uiDp(UiSize.spacingDp[0]), hPad, vGap)
                    },
                )
            }
        }

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(hPad, context.uiDp(UiSize.spacingDp[2]), hPad, vGap)
        }
        actions.addView(
            UiButton.create(
                context,
                context.getString(R.string.dikciz_dialog_close),
                UiButtonKind.Text,
            ) { onCancel() },
        )
        val chosenTheme = themes.firstOrNull { it.id == currentSelectedId }
        actions.addView(
            UiButton.create(
                context,
                context.getString(R.string.dikciz_settings_theme_use),
                UiButtonKind.Filled,
                enabled = chosenTheme != null,
            ) {
                chosenTheme?.let(onUse)
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = context.uiDp(UiSize.spacingDp[1]) },
        )
        root.addView(actions)
    }

    render()
    return root
}

private fun buildThemeTile(
    context: Context,
    theme: DikcizTheme,
    themePalette: UiPalette,
    hostPalette: UiPalette,
    selected: Boolean,
    onClick: () -> Unit,
): View {
    val pad = context.uiDp(UiSize.spacingDp[2])
    val tile = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isClickable = true
        isFocusable = true
        minimumHeight = context.uiDp(UiSize.TOUCH_TARGET_DP)
        setPadding(pad, pad, pad, pad)
        background = uiSurfaceDrawable(
            fill = hostPalette.surface,
            cornerDp = UiSize.CORNER_CARD_DP,
            stroke = if (selected) hostPalette.accent else hostPalette.divider,
            strokeDp = if (selected) 2 else 1,
            ripple = uiRippleColor(hostPalette.accent),
        )
        contentDescription = if (selected) {
            context.getString(R.string.dikciz_picker_option_selected, theme.title)
        } else {
            context.getString(R.string.dikciz_theme_apply_description, theme.title)
        }
        setOnClickListener { onClick() }
    }

    // 4-swatch sample: background, card, text, accent.
    val swatchRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val swatchSize = context.uiDp(20)
    val swatchGap = context.uiDp(UiSize.spacingDp[0])
    listOf(
        themePalette.background,
        themePalette.surfaceRaised,
        themePalette.onSurface,
        themePalette.accent,
    ).forEachIndexed { idx, color ->
        val dot = View(context).apply {
            background = uiSurfaceDrawable(
                fill = color,
                cornerDp = UiSize.CORNER_SMALL_DP,
                stroke = hostPalette.divider,
                strokeDp = 1,
            )
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        swatchRow.addView(
            dot,
            LinearLayout.LayoutParams(swatchSize, swatchSize).apply {
                if (idx > 0) marginStart = swatchGap
            },
        )
    }
    tile.addView(swatchRow)

    val label = TextView(context).apply {
        text = theme.title
        applyUiType(UiTypeRole.Row, color = hostPalette.onSurface)
        maxLines = Int.MAX_VALUE
        ellipsize = null
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    tile.addView(
        label,
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = context.uiDp(UiSize.spacingDp[2])
            marginEnd = context.uiDp(UiSize.spacingDp[1])
        },
    )

    tile.addView(UiMark(context).configure(selected = selected, square = false))
    return tile
}

/**
 * 7.3 Kit theme sheet: tap previews immediately, Back/Close restores the
 * previous palette, "Use" persists the selection; unreadable theme files
 * show their exact reason.
 */
internal fun DikcizHomeActivity.showThemeChoiceSheet(
    onDismiss: () -> Unit = {},
) {
    val configuration = homeConfiguration ?: return
    val host = overlayHostOrNull() ?: return
    val catalog = try {
        dikcizThemeStore.loadCatalog()
    } catch (exception: HomeConfigException) {
        dikcizLogger.error(
            DikcizHomeActivity.EVENT_THEME_CATALOGUE_LOAD_FAILED,
            mapOf(DikcizHomeActivity.FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        val reason = exception.message
            ?: getString(R.string.dikciz_theme_catalogue_unavailable)
        DikcizMessages.show(this, reason, long = true)
        return
    }
    dikcizLogger.info(
        DikcizHomeActivity.EVENT_THEME_CATALOGUE_LOADED,
        mapOf(
            DikcizHomeActivity.FIELD_THEME_COUNT to catalog.themes.size,
            DikcizHomeActivity.FIELD_REJECTED_THEME_COUNT to catalog.rejectedThemeCount,
            DikcizHomeActivity.FIELD_THEME_STATE to configuration.themeState(catalog).persistedValue,
        ),
    )
    if (catalog.rejectedThemeCount > DikcizHomeActivity.NO_REJECTED_THEMES) {
        dikcizLogger.warn(
            DikcizHomeActivity.EVENT_THEME_CATALOGUE_REJECTED,
            mapOf(DikcizHomeActivity.FIELD_REJECTED_THEME_COUNT to catalog.rejectedThemeCount),
        )
    }

    val originalPalette = UiTheme.current
    val originalMode = UiTheme.mode
    val originalReduceMotion = UiTheme.reduceMotion
    val originalHaptics = UiTheme.hapticsEnabled
    var committed = false
    var sheetEntry: UiOverlayHost.Entry? = null

    fun applyPreview(palette: UiPalette) {
        UiTheme.install(
            palette = palette,
            mode = originalMode,
            reduceMotion = originalReduceMotion,
            hapticsEnabled = originalHaptics,
        )
        settingsHostHolder?.applyPalette()
        syncSystemBarAppearance()
    }

    val content = buildThemeSheetContent(
        context = this,
        themes = catalog.themes,
        rejectedThemes = catalog.rejectedThemes,
        selectedId = configuration.selectedThemeID,
        paletteForTheme = { theme -> resolvePreviewPalette(theme, configuration) },
        registerTile = { themeId, view ->
            registerAutomationView(themeSemanticID(themeId), view)
        },
        onPreview = { theme ->
            applyPreview(resolvePreviewPalette(theme, configuration))
        },
        onUse = { theme ->
            val didApply = updateConfiguration { current -> current.applyTheme(theme) }
            if (!didApply) {
                dikcizLogger.warn(
                    DikcizHomeActivity.EVENT_THEME_APPLY_REJECTED,
                    mapOf(DikcizHomeActivity.FIELD_THEME_ID to theme.id),
                )
                return@buildThemeSheetContent
            }
            committed = true
            dikcizLogger.info(
                DikcizHomeActivity.EVENT_THEME_APPLIED,
                mapOf(
                    DikcizHomeActivity.FIELD_THEME_ID to theme.id,
                    DikcizHomeActivity.FIELD_PAGE_COUNT to configuration.pages.size,
                    DikcizHomeActivity.FIELD_WIDGET_COUNT to configuration.themeWidgetCount(),
                ),
            )
            sheetEntry?.let { host.dismiss(it) }
            settingsHostHolder?.refreshIfOpen()
        },
        onCancel = {
            sheetEntry?.let { host.dismiss(it) }
        },
    )

    sheetEntry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_theme_picker_title),
        content = content,
        onDismiss = {
            if (!committed) {
                applyPreview(originalPalette)
            }
            clearThemeAutomationViews()
            publishAutomationUIRendered()
            onDismiss()
        },
    )
    publishAutomationUIRendered()
}

/** Shared kit single-choice sheet with an optional visual sample card. */
internal fun <T> DikcizHomeActivity.showKitChoiceSheet(
    title: CharSequence,
    options: List<Pair<T, CharSequence>>,
    current: T,
    subtitleNote: CharSequence? = null,
    sampleView: View? = null,
    semanticIdFor: ((T) -> String)? = null,
    clearSemanticPrefix: String? = null,
    settingsBack: SettingsBack = SettingsBack.Clear,
    onPick: (T) -> Unit,
) {
    val host = overlayHostOrNull() ?: return
    val palette = UiTheme.current
    var sheetEntry: UiOverlayHost.Entry? = null
    val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)

    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    if (sampleView != null) {
        val sampleWrap = FrameLayout(this).apply {
            setPadding(hPad, uiDp(UiSize.spacingDp[1]), hPad, uiDp(UiSize.spacingDp[2]))
            addView(
                sampleView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        column.addView(sampleWrap)
    }
    if (!subtitleNote.isNullOrBlank()) {
        column.addView(
            TextView(this).apply {
                text = subtitleNote
                contentDescription = subtitleNote
                applyUiType(UiTypeRole.Body, color = palette.onSurfaceMuted)
                maxLines = Int.MAX_VALUE
                ellipsize = null
                setPadding(hPad, 0, hPad, uiDp(UiSize.spacingDp[1]))
            },
        )
    }
    val selectedIndex = options.indexOfFirst { it.first == current }
    val choice = UiChoice(this).configure(
        options = options.map { it.second },
        selected = if (selectedIndex >= 0) setOf(selectedIndex) else emptySet(),
        multiple = false,
        onChosen = { index ->
            onPick(options[index].first)
            sheetEntry?.let { host.dismiss(it) }
            settingsHostHolder?.refreshIfOpen()
        },
    )
    if (semanticIdFor != null) {
        options.forEachIndexed { idx, (value, _) ->
            if (idx < choice.childCount) {
                registerAutomationView(semanticIdFor(value), choice.getChildAt(idx))
            }
        }
    }
    column.addView(choice)

    sheetEntry = UiSheet.show(
        host = host,
        title = title,
        content = column,
        onDismiss = {
            if (clearSemanticPrefix != null) {
                automationViews.keys.removeAll { it.startsWith(clearSemanticPrefix) }
            }
            if (settingsBack is SettingsBack.To) {
                settingsBack.reopen()
            }
            publishAutomationUIRendered()
        },
    )
    publishAutomationUIRendered()
}

internal fun Context.choiceSampleCard(buildBody: LinearLayout.() -> Unit): View {
    val palette = UiTheme.current
    val pad = uiDp(UiSize.spacingDp[2])
    return LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(pad, pad, pad, pad)
        background = uiSurfaceDrawable(
            fill = palette.surface,
            cornerDp = UiSize.CORNER_CARD_DP,
            stroke = palette.divider,
            strokeDp = 1,
        )
        buildBody()
    }
}

internal fun Context.modeSampleView(): View = choiceSampleCard {
    val lightPal = UiPalette.default(dark = false)
    val darkPal = UiPalette.default(dark = true)
    listOf(
        lightPal to R.string.dikciz_settings_appearance_mode_light,
        darkPal to R.string.dikciz_settings_appearance_mode_dark,
    ).forEachIndexed { idx, (pal, labelRes) ->
        val mini = TextView(context).apply {
            text = context.getString(labelRes)
            applyUiType(UiTypeRole.Label, color = pal.onSurface)
            gravity = Gravity.CENTER
            val p = uiDp(UiSize.spacingDp[2])
            setPadding(p, p, p, p)
            background = uiSurfaceDrawable(
                fill = pal.background,
                cornerDp = UiSize.CORNER_SMALL_DP,
                stroke = pal.outline,
                strokeDp = 1,
            )
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(
            mini,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx > 0) marginStart = uiDp(UiSize.spacingDp[1])
            },
        )
    }
}

internal fun Context.iconSizeSampleView(current: IconSize): View = choiceSampleCard {
    val palette = UiTheme.current
    val dp = when (current) {
        IconSize.Small -> UiSize.ICON_SMALL_DP
        IconSize.Standard -> UiSize.ICON_STANDARD_DP
        IconSize.Large -> UiSize.ICON_LARGE_DP
    }
    val size = uiDp(dp)
    val box = FrameLayout(context).apply {
        background = uiSurfaceDrawable(
            fill = palette.accentContainer,
            cornerDp = UiSize.CORNER_CARD_DP,
        )
        addView(
            UiIcon.Apps.imageView(context, tint = palette.onAccentContainer),
            FrameLayout.LayoutParams(
                uiDp(UiSize.LINE_ICON_DP),
                uiDp(UiSize.LINE_ICON_DP),
                Gravity.CENTER,
            ),
        )
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    addView(box, LinearLayout.LayoutParams(size, size))
}

internal fun Context.iconShapeSampleView(current: IconShape): View = choiceSampleCard {
    val palette = UiTheme.current
    val size = uiDp(UiSize.ICON_STANDARD_DP)
    val corner = when (current) {
        IconShape.Circle -> UiSize.CORNER_FULL_DP
        IconShape.RoundedSquare -> UiSize.CORNER_CARD_DP
        IconShape.Square -> UiSize.CORNER_SMALL_DP
        IconShape.System -> UiSize.CORNER_CARD_DP
    }
    val box = FrameLayout(context).apply {
        background = uiSurfaceDrawable(
            fill = palette.accentContainer,
            cornerDp = corner,
        )
        addView(
            UiIcon.Home.imageView(context, tint = palette.onAccentContainer),
            FrameLayout.LayoutParams(
                uiDp(UiSize.LINE_ICON_DP),
                uiDp(UiSize.LINE_ICON_DP),
                Gravity.CENTER,
            ),
        )
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    addView(box, LinearLayout.LayoutParams(size, size))
}

internal fun Context.pageDotsSampleView(current: PageDotsChoice): View = choiceSampleCard {
    val palette = UiTheme.current
    val dotPx = uiDp(8)
    val gap = uiDp(UiSize.spacingDp[1])
    val alpha = when (current) {
        PageDotsChoice.Always -> 1f
        PageDotsChoice.WhileMoving -> 0.55f
        PageDotsChoice.Off -> 0.15f
    }
    repeat(4) { idx ->
        val dot = View(context).apply {
            background = uiSurfaceDrawable(
                fill = if (idx == 1) palette.accent else palette.outline,
                cornerDp = UiSize.CORNER_FULL_DP,
            )
            this.alpha = alpha
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(
            dot,
            LinearLayout.LayoutParams(dotPx, dotPx).apply {
                if (idx > 0) marginStart = gap
            },
        )
    }
}

internal fun Context.taskbarCountSampleView(count: Int, fitCount: Int): View = choiceSampleCard {
    val palette = UiTheme.current
    val shown = minOf(count, fitCount.coerceAtLeast(1), 8)
    val dotPx = uiDp(22)
    val gap = uiDp(UiSize.spacingDp[0])
    repeat(shown) { idx ->
        val pill = View(context).apply {
            background = uiSurfaceDrawable(
                fill = if (idx == 0) palette.accentContainer else palette.surfaceRaised,
                cornerDp = UiSize.CORNER_SMALL_DP,
                stroke = palette.divider,
                strokeDp = 1,
            )
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(
            pill,
            LinearLayout.LayoutParams(dotPx, dotPx).apply {
                if (idx > 0) marginStart = gap
            },
        )
    }
}

/**
 * 7.3 + dockCount note: kit sheet with stepper (label + unit + limits + +/−)
 * and "<n> fit on this screen" whenever chosen count > screen fit capacity.
 */
internal fun DikcizHomeActivity.showDockCountSheet() {
    val configuration = homeConfiguration ?: return
    val host = overlayHostOrNull() ?: return
    var sheetEntry: UiOverlayHost.Entry? = null
    val fitCount = taskbarFitCount()
    val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)

    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    val sampleSlot = FrameLayout(this).apply {
        setPadding(hPad, uiDp(UiSize.spacingDp[1]), hPad, uiDp(UiSize.spacingDp[1]))
    }
    fun updateSample(count: Int) {
        sampleSlot.removeAllViews()
        sampleSlot.addView(
            taskbarCountSampleView(count, fitCount),
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }
    updateSample(configuration.chrome.dockCount)
    column.addView(sampleSlot)

    val stepper = UiNumberStepper(this).configure(
        label = getString(R.string.dikciz_settings_dock_count),
        value = configuration.chrome.dockCount,
        min = DikcizChromeConfiguration.MINIMUM_DOCK_COUNT,
        max = DikcizChromeConfiguration.MAXIMUM_DOCK_COUNT,
        step = 1,
        unit = getString(R.string.dikciz_settings_dock_count_unit),
        noteProvider = { chosen -> dockCountFitNote(chosen, fitCount) },
        onValueChanged = { next ->
            updateSample(next)
            updateConfiguration { current ->
                current.copy(chrome = current.chrome.copy(dockCount = next))
            }
            refreshDock(userInitiated = true)
            settingsHostHolder?.refreshIfOpen()
        },
    )
    column.addView(stepper)

    val footer = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        setPadding(hPad, uiDp(UiSize.spacingDp[1]), hPad, uiDp(UiSize.spacingDp[1]))
        addView(
            UiButton.create(
                this@showDockCountSheet,
                getString(R.string.dikciz_dialog_close),
                UiButtonKind.Filled,
            ) { sheetEntry?.let { host.dismiss(it) } },
        )
    }
    column.addView(footer)

    sheetEntry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_settings_dock_count),
        content = column,
        onDismiss = { publishAutomationUIRendered() },
    )
}

/** 7.4a Taskbar height kit sheet with live height bar + stepper (48..96 dp). */
internal fun DikcizHomeActivity.showDockHeightSheet() {
    val configuration = homeConfiguration ?: return
    val host = overlayHostOrNull() ?: return
    var sheetEntry: UiOverlayHost.Entry? = null
    val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)

    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    val sampleBar = View(this).apply {
        background = uiSurfaceDrawable(
            fill = UiTheme.current.surface,
            cornerDp = UiSize.CORNER_CARD_DP,
            stroke = UiTheme.current.divider,
            strokeDp = 1,
        )
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val sampleWrap = FrameLayout(this).apply {
        setPadding(hPad, uiDp(UiSize.spacingDp[1]), hPad, uiDp(UiSize.spacingDp[1]))
        addView(
            sampleBar,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                uiDp(configuration.chrome.dockHeightDp),
            ),
        )
    }
    column.addView(sampleWrap)

    val stepper = UiNumberStepper(this).configure(
        label = getString(R.string.dikciz_settings_dock_height),
        value = configuration.chrome.dockHeightDp,
        min = DikcizChromeConfiguration.MINIMUM_DOCK_HEIGHT_DP,
        max = DikcizChromeConfiguration.MAXIMUM_DOCK_HEIGHT_DP,
        step = 4,
        unit = getString(R.string.dikciz_settings_unit_dp),
        onValueChanged = { next ->
            sampleBar.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                uiDp(next),
            )
            updateConfiguration { current ->
                current.copy(chrome = current.chrome.copy(dockHeightDp = next))
            }
            refreshDock(userInitiated = true)
            settingsHostHolder?.refreshIfOpen()
        },
    )
    column.addView(stepper)

    val footer = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        setPadding(hPad, uiDp(UiSize.spacingDp[1]), hPad, uiDp(UiSize.spacingDp[1]))
        addView(
            UiButton.create(
                this@showDockHeightSheet,
                getString(R.string.dikciz_dialog_close),
                UiButtonKind.Filled,
            ) { sheetEntry?.let { host.dismiss(it) } },
        )
    }
    column.addView(footer)

    sheetEntry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_settings_dock_height),
        content = column,
        onDismiss = { publishAutomationUIRendered() },
    )
}

/**
 * 7.3 Gesture picker kit sheet: ALL 8 gesture action kinds settable here,
 * including page, app, profile, DND, and mode — zero dead "set up in
 * automation" entries. Sub-pickers swap in-place inside the same sheet (P-10).
 */
internal fun DikcizHomeActivity.showGestureChoiceSheet(
    gesture: DikcizGesture,
    title: CharSequence,
    labelForKind: (DikcizGestureActionKind) -> String,
) {
    val configuration = homeConfiguration ?: return
    val host = overlayHostOrNull() ?: return
    var sheetEntry: UiOverlayHost.Entry? = null
    val currentMapping = configuration.gestures.mapping(gesture)
    var edgeOnly = currentMapping.edgeOnly

    val container = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    fun persistMapping(action: DikcizGestureAction) {
        updateConfiguration { config ->
            val mappings = config.gestures.mappings.toMutableMap()
            if (action.kind == DikcizGestureActionKind.None &&
                gesture != DikcizGesture.SwipeUp &&
                edgeOnly
            ) {
                mappings.remove(gesture)
            } else {
                mappings[gesture] = DikcizGestureMapping(action, edgeOnly = edgeOnly)
            }
            val updated = DikcizGesturesConfiguration(mappings)
            DikcizGesturesCodec.validate(updated, "settings.gestures")
            config.copy(gestures = updated)
        }
        sheetEntry?.let { host.dismiss(it) }
        settingsHostHolder?.refreshIfOpen()
    }

    lateinit var renderMain: () -> Unit

    fun showSubHeader(subtitle: CharSequence) {
        container.addView(
            UiRow(this).configure(
                title = subtitle,
                icon = UiIcon.ArrowBack,
                trailing = UiRowTrailing.Nothing,
                onClick = { renderMain() },
            ),
        )
    }

    fun renderPagePicker() {
        container.removeAllViews()
        showSubHeader(getString(R.string.dikciz_settings_gesture_pick_page))
        val pages = homeConfiguration?.pages.orEmpty()
        pages.forEach { page ->
            val pos = getString(
                R.string.dikciz_page_search_entry,
                page.title,
                page.position.column + 1,
                page.position.row + 1,
            )
            container.addView(
                UiRow(this).configure(
                    title = page.title,
                    subtitle = pos,
                    icon = UiIcon.Home,
                    trailing = UiRowTrailing.Nothing,
                    onClick = {
                        persistMapping(
                            DikcizGestureAction(
                                kind = DikcizGestureActionKind.SelectPage,
                                pageId = page.id,
                            ),
                        )
                    },
                ),
            )
        }
    }

    fun renderAppPicker() {
        container.removeAllViews()
        showSubHeader(getString(R.string.dikciz_settings_gesture_pick_app))
        val apps = launchableApps()
        val iconPx = uiDp(UiSize.LINE_ICON_DP)
        val picker = SearchableAppPickerView(
            context = this,
            apps = apps,
            iconForApp = { app -> appIconCache.icon(app.targetKey(), iconPx) },
            onSelectApp = { app ->
                persistMapping(
                    DikcizGestureAction(
                        kind = DikcizGestureActionKind.LaunchApp,
                        component = app.serializedTargetKey,
                    ),
                )
            },
        )
        container.addView(picker)
    }

    fun renderProfilePicker() {
        container.removeAllViews()
        showSubHeader(getString(R.string.dikciz_settings_gesture_pick_profile))
        val profiles = homeConfiguration?.let { DikcizProfiles.effectiveProfiles(it) }.orEmpty()
        if (profiles.isEmpty()) {
            container.addView(
                UiState(this).configure(
                    icon = UiIcon.Work,
                    sentence = getString(R.string.dikciz_settings_gesture_no_profiles),
                ),
            )
            return
        }
        profiles.forEach { profile ->
            container.addView(
                UiRow(this).configure(
                    title = profile.title,
                    subtitle = profile.id,
                    icon = UiIcon.Work,
                    trailing = UiRowTrailing.Nothing,
                    onClick = {
                        persistMapping(
                            DikcizGestureAction(
                                kind = DikcizGestureActionKind.SwitchProfile,
                                profileId = profile.id,
                            ),
                        )
                    },
                ),
            )
        }
    }

    fun renderModePicker() {
        container.removeAllViews()
        showSubHeader(getString(R.string.dikciz_settings_gesture_pick_mode))
        val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(hPad, uiDp(UiSize.spacingDp[1]), hPad, uiDp(UiSize.spacingDp[2]))
        }
        val field = UiField(this).configure(
            label = getString(R.string.dikciz_settings_gesture_mode_label),
            value = currentMapping.action.modeId.orEmpty(),
        )
        wrap.addView(field)
        val saveBtn = UiButton.create(
            this,
            getString(R.string.dikciz_settings_save),
            UiButtonKind.Filled,
        ) {
            val modeId = field.input.text.toString().trim()
            if (!DikcizStrictJson.ID_PATTERN.matches(modeId)) {
                field.setError(getString(R.string.dikciz_settings_gesture_mode_invalid))
                return@create
            }
            persistMapping(
                DikcizGestureAction(
                    kind = DikcizGestureActionKind.ActivateContextMode,
                    modeId = modeId,
                ),
            )
        }
        wrap.addView(
            saveBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.END
                topMargin = uiDp(UiSize.spacingDp[2])
            },
        )
        container.addView(wrap)
    }

    renderMain = {
        container.removeAllViews()
        val kinds = DikcizGestureActionKind.entries
        val currentIdx = kinds.indexOf(currentMapping.action.kind)
        val choice = UiChoice(this).configure(
            options = kinds.map(labelForKind),
            selected = if (currentIdx >= 0) setOf(currentIdx) else emptySet(),
            multiple = false,
            onChosen = { idx ->
                when (val kind = kinds[idx]) {
                    DikcizGestureActionKind.None,
                    DikcizGestureActionKind.OpenDrawer,
                    DikcizGestureActionKind.OpenSearch,
                    DikcizGestureActionKind.ToggleDnd,
                    DikcizGestureActionKind.Notifications,
                    DikcizGestureActionKind.QuickSettings,
                    DikcizGestureActionKind.HomeMenu,
                    -> persistMapping(DikcizGestureAction(kind))
                    DikcizGestureActionKind.RecentApps,
                    DikcizGestureActionKind.LockScreen,
                    -> {
                        persistMapping(DikcizGestureAction(kind))
                        // Assigned, but say now what it still needs.
                        val screen = kind.systemAction
                        if (screen != null &&
                            DikcizSystemActions.lacksAccessibility(this, screen)
                        ) {
                            offerAccessibilitySettings(
                                getString(R.string.dikciz_gesture_needs_accessibility, getString(screen.title)),
                            )
                        }
                    }
                    DikcizGestureActionKind.SelectPage -> renderPagePicker()
                    DikcizGestureActionKind.LaunchApp -> renderAppPicker()
                    DikcizGestureActionKind.SwitchProfile -> renderProfilePicker()
                    DikcizGestureActionKind.ActivateContextMode -> renderModePicker()
                }
            },
        )
        container.addView(choice)
        kinds.forEachIndexed { index, kind ->
            registerAutomationView(gestureChoiceID(kind), choice.getChildAt(index))
        }
        if (gesture in SWIPE_GESTURES) {
            container.addView(
                UiRow(this).configure(
                    title = getString(R.string.dikciz_settings_gesture_edge_only),
                    subtitle = getString(R.string.dikciz_settings_gesture_edge_only_subtitle),
                    trailing = UiRowTrailing.Switch,
                    switchChecked = edgeOnly,
                    onSwitchChanged = { enabled ->
                        edgeOnly = enabled
                        if (gesture in configuration.gestures.mappings ||
                            currentMapping.action.kind != DikcizGestureActionKind.None
                        ) {
                            updateConfiguration { config ->
                                val mappings = config.gestures.mappings.toMutableMap()
                                mappings[gesture] = currentMapping.copy(edgeOnly = enabled)
                                config.copy(gestures = DikcizGesturesConfiguration(mappings))
                            }
                        }
                    },
                ),
            )
        }
    }

    renderMain()
    sheetEntry = UiSheet.show(
        host = host,
        title = title,
        content = container,
        onDismiss = {
            DikcizGestureActionKind.entries.forEach { automationViews.remove(gestureChoiceID(it)) }
            publishAutomationUIRendered()
        },
    )
}

internal fun gestureChoiceID(kind: DikcizGestureActionKind): String =
    "settings:gesture-action:${kind.persistedValue}"

private val SWIPE_GESTURES = setOf(
    DikcizGesture.SwipeUp,
    DikcizGesture.SwipeDown,
    DikcizGesture.SwipeLeft,
    DikcizGesture.SwipeRight,
)

// --- Chrome Change/Add kit sheet (PL-2 S3) & 7.4a Shortcut row editor -------

internal fun Context.chromeActionLabel(action: DikcizChromeAction): String =
    getString(
        when (action) {
            DikcizChromeAction.AppDrawer -> R.string.dikciz_settings_shortcut_action_drawer
            DikcizChromeAction.PageSearch -> R.string.dikciz_settings_shortcut_action_page_search
            DikcizChromeAction.Assistant -> R.string.dikciz_settings_shortcut_action_assistant
            DikcizChromeAction.LauncherControl -> R.string.dikciz_settings_shortcut_action_controls
        },
    )

internal fun chromeActionIcon(action: DikcizChromeAction): UiIcon = when (action) {
    DikcizChromeAction.AppDrawer -> UiIcon.Apps
    DikcizChromeAction.PageSearch -> UiIcon.Search
    DikcizChromeAction.Assistant -> UiIcon.Help
    DikcizChromeAction.LauncherControl -> UiIcon.Tune
}

internal fun Context.chromeShortcutLabel(shortcut: DikcizChromeShortcut): String {
    if (!shortcut.label.isNullOrBlank()) return shortcut.label
    return when (shortcut.kind) {
        DikcizChromeShortcutKind.Toggle -> shortcut.toggle?.label ?: shortcut.kind.persistedValue
        DikcizChromeShortcutKind.Action -> shortcut.action?.let(::chromeActionLabel)
            ?: shortcut.kind.persistedValue
        DikcizChromeShortcutKind.App -> shortcut.component?.substringBefore('/') ?: shortcut.kind.persistedValue
        DikcizChromeShortcutKind.Page -> shortcut.pageId ?: shortcut.kind.persistedValue
    }
}

/** 7.6: removing a button is one tap, so it always offers Undo. */
internal fun DikcizHomeActivity.removeChromeShortcutWithUndo(index: Int) {
    val before = homeConfiguration?.chrome?.chromeShortcuts.orEmpty()
    val removed = before.getOrNull(index) ?: return
    val label = chromeShortcutLabel(removed)
    saveChromeShortcuts(before.filterIndexed { i, _ -> i != index })
    DikcizMessages.showUndo(
        this,
        getString(R.string.frecency_app_menu_removed, label),
    ) {
        saveChromeShortcuts(before)
        settingsHostHolder?.refreshIfOpen()
    }
}

/**
 * Rebuilt Chrome Change/Add kit sheet (PL-2 S3) and 7.4a Shortcut row editor.
 * When [focusedIndex] >= 0, includes move/remove actions for that button;
 * when null (opened from Settings), lists all current buttons with move/remove.
 */
internal fun DikcizHomeActivity.showShortcutRowKitSheet(focusedIndex: Int? = null) {
    val host = overlayHostOrNull() ?: return
    var sheetEntry: UiOverlayHost.Entry? = null
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    fun render() {
        column.removeAllViews()
        val shortcuts = homeConfiguration?.chrome?.chromeShortcuts.orEmpty()

        if (focusedIndex != null && focusedIndex in shortcuts.indices) {
            column.addView(
                uiSectionHeading(
                    this,
                    getString(R.string.dikciz_settings_shortcut_row_section_this),
                ),
            )
            if (focusedIndex > 0) {
                column.addView(
                    UiRow(this).configure(
                        title = getString(R.string.dikciz_settings_shortcut_row_move_left),
                        icon = UiIcon.ChevronLeft,
                        trailing = UiRowTrailing.Nothing,
                        onClick = {
                            saveChromeShortcuts(
                                shortcuts.toMutableList().apply {
                                    val item = removeAt(focusedIndex)
                                    add(focusedIndex - 1, item)
                                },
                            )
                            sheetEntry?.let { host.dismiss(it) }
                            settingsHostHolder?.refreshIfOpen()
                        },
                    ),
                )
            }
            if (focusedIndex < shortcuts.lastIndex) {
                column.addView(
                    UiRow(this).configure(
                        title = getString(R.string.dikciz_settings_shortcut_row_move_right),
                        icon = UiIcon.ChevronRight,
                        trailing = UiRowTrailing.Nothing,
                        onClick = {
                            saveChromeShortcuts(
                                shortcuts.toMutableList().apply {
                                    val item = removeAt(focusedIndex)
                                    add(focusedIndex + 1, item)
                                },
                            )
                            sheetEntry?.let { host.dismiss(it) }
                            settingsHostHolder?.refreshIfOpen()
                        },
                    ),
                )
            }
            column.addView(
                UiRow(this).configure(
                    title = getString(R.string.dikciz_settings_shortcut_row_remove),
                    icon = UiIcon.Delete,
                    trailing = UiRowTrailing.Nothing,
                    destructive = true,
                    onClick = {
                        removeChromeShortcutWithUndo(focusedIndex)
                        sheetEntry?.let { host.dismiss(it) }
                        settingsHostHolder?.refreshIfOpen()
                    },
                ),
            )
        } else {
            column.addView(
                uiSectionHeading(
                    this,
                    getString(R.string.dikciz_settings_shortcut_row_section_current),
                ),
            )
            shortcuts.forEachIndexed { idx, item ->
                val icon = when (item.kind) {
                    DikcizChromeShortcutKind.Action ->
                        item.action?.let(::chromeActionIcon) ?: UiIcon.Apps
                    DikcizChromeShortcutKind.Toggle -> UiIcon.Tune
                    DikcizChromeShortcutKind.Page -> UiIcon.Home
                    DikcizChromeShortcutKind.App -> UiIcon.Apps
                }
                column.addView(
                    UiRow(this).configure(
                        title = chromeShortcutLabel(item),
                        subtitle = getString(R.string.dikciz_settings_shortcut_row_remove),
                        icon = icon,
                        trailing = UiRowTrailing.Nothing,
                        onClick = {
                            removeChromeShortcutWithUndo(idx)
                            settingsHostHolder?.refreshIfOpen()
                            render()
                        },
                    ),
                )
            }
        }

        val isFull = shortcuts.size >= DikcizChromeConfiguration.MAXIMUM_CHROME_SHORTCUTS
        if (isFull) {
            val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)
            column.addView(
                TextView(this).apply {
                    text = getString(
                        R.string.dikciz_settings_shortcut_row_full,
                        DikcizChromeConfiguration.MAXIMUM_CHROME_SHORTCUTS,
                    )
                    contentDescription = text
                    applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
                    setPadding(hPad, uiDp(UiSize.spacingDp[2]), hPad, uiDp(UiSize.spacingDp[1]))
                },
            )
            return
        }

        column.addView(
            uiSectionHeading(
                this,
                getString(R.string.dikciz_settings_shortcut_row_section_toggles),
            ),
        )
        DikcizDockToggle.entries.forEach { toggle ->
            column.addView(
                UiRow(this).configure(
                    title = toggle.label,
                    icon = UiIcon.Tune,
                    trailing = UiRowTrailing.Nothing,
                    onClick = {
                        saveChromeShortcuts(
                            (shortcuts + DikcizChromeShortcut.toggle(toggle))
                                .take(DikcizChromeConfiguration.MAXIMUM_CHROME_SHORTCUTS),
                        )
                        settingsHostHolder?.refreshIfOpen()
                        if (focusedIndex != null) {
                            sheetEntry?.let { host.dismiss(it) }
                        } else {
                            render()
                        }
                    },
                ),
            )
        }

        column.addView(
            uiSectionHeading(
                this,
                getString(R.string.dikciz_settings_shortcut_row_section_actions),
            ),
        )
        DikcizChromeAction.entries.forEach { action ->
            column.addView(
                UiRow(this).configure(
                    title = chromeActionLabel(action),
                    icon = chromeActionIcon(action),
                    trailing = UiRowTrailing.Nothing,
                    onClick = {
                        saveChromeShortcuts(
                            (shortcuts + DikcizChromeShortcut.action(action))
                                .take(DikcizChromeConfiguration.MAXIMUM_CHROME_SHORTCUTS),
                        )
                        settingsHostHolder?.refreshIfOpen()
                        if (focusedIndex != null) {
                            sheetEntry?.let { host.dismiss(it) }
                        } else {
                            render()
                        }
                    },
                ),
            )
        }
    }

    render()
    sheetEntry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_settings_shortcut_row_edit_title),
        content = column,
        onDismiss = { publishAutomationUIRendered() },
    )
}

// --- 7.4a Lock layout (page lock + widget locks) ----------------------------

internal fun DikcizHomeActivity.showLockLayoutSheet(page: HomePage) {
    val host = overlayHostOrNull() ?: return
    var sheetEntry: UiOverlayHost.Entry? = null
    val currentPage = homeConfiguration?.pages?.firstOrNull { it.id == page.id } ?: page
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    column.addView(
        UiRow(this).configure(
            title = getString(R.string.dikciz_settings_lock_page_switch),
            subtitle = getString(
                R.string.dikciz_settings_lock_page_switch_subtitle,
                currentPage.title,
            ),
            icon = if (currentPage.locked) UiIcon.Lock else UiIcon.LockOpen,
            trailing = UiRowTrailing.Switch,
            switchChecked = currentPage.locked,
            onSwitchChanged = { locked ->
                setPageLocked(currentPage.id, locked)
                settingsHostHolder?.refreshIfOpen()
            },
        ),
    )
    column.addView(
        uiSectionHeading(
            this,
            getString(R.string.dikciz_settings_lock_widgets_section),
        ),
    )
    if (currentPage.widgets.isEmpty()) {
        column.addView(
            UiState(this).configure(
                icon = UiIcon.Widgets,
                sentence = getString(R.string.dikciz_settings_lock_widgets_empty),
            ),
        )
    } else {
        currentPage.widgets.forEach { widget ->
            val row = UiRow(this).configure(
                title = widget.title,
                subtitle = widgetReferenceLabel(currentPage, widget),
                trailing = UiRowTrailing.Switch,
                switchChecked = widget.locked,
                onSwitchChanged = { locked ->
                    setWidgetLocked(widget.id, locked)
                    settingsHostHolder?.refreshIfOpen()
                },
            )
            registerAutomationView(widgetLocksInputSemanticID(currentPage.id, widget.id), row)
            column.addView(row)
        }
    }
    column.addView(
        UiRow(this).configure(
            title = getString(R.string.dikciz_settings_lock_all_pages),
            subtitle = getString(R.string.dikciz_settings_lock_all_pages_subtitle),
            icon = UiIcon.ViewList,
            trailing = UiRowTrailing.Arrow,
            onClick = {
                sheetEntry?.let { host.dismiss(it) }
                showPageOverview(onDismiss = { settingsHostHolder?.refreshIfOpen() })
            },
        ),
    )
    sheetEntry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_settings_lock_layout),
        content = column,
        onDismiss = {
            clearWidgetLocksAutomationViews()
            publishAutomationUIRendered()
        },
    )
    publishAutomationUIRendered()
}

// --- 7.4b Search providers, Categories, Own names, Profiles, Limits ---------

internal fun DikcizHomeActivity.showSearchProvidersSheet() {
    val configuration = homeConfiguration ?: return
    val host = overlayHostOrNull() ?: return
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    configuration.searchProviders.providers
        .filter { it.kind != DikcizSearchProviderKind.Apps }
        .forEach { provider ->
            val title = provider.title ?: provider.id.replaceFirstChar { it.uppercase() }
            column.addView(
                UiRow(this).configure(
                    title = title,
                    subtitle = provider.kind.persistedValue,
                    trailing = UiRowTrailing.Switch,
                    switchChecked = provider.enabled,
                    onSwitchChanged = { enabled ->
                        updateConfiguration { current ->
                            val next = current.searchProviders.providers.map { item ->
                                if (item.id == provider.id) {
                                    item.copy(enabled = enabled)
                                } else {
                                    item
                                }
                            }
                            current.copy(
                                searchProviders = current.searchProviders.copy(
                                    providers = next,
                                ),
                            )
                        }
                        settingsHostHolder?.refreshIfOpen()
                    },
                ),
            )
        }
    UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_settings_search_providers),
        content = column,
        onDismiss = { publishAutomationUIRendered() },
    )
}

internal fun DikcizHomeActivity.showCategoriesSheet() {
    val host = overlayHostOrNull() ?: return
    var sheetEntry: UiOverlayHost.Entry? = null
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)

    lateinit var renderList: () -> Unit

    fun renderNewCategory() {
        column.removeAllViews()
        column.addView(
            UiRow(this).configure(
                title = getString(R.string.dikciz_settings_categories_new),
                icon = UiIcon.ArrowBack,
                trailing = UiRowTrailing.Nothing,
                onClick = { renderList() },
            ),
        )
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(hPad, uiDp(UiSize.spacingDp[1]), hPad, uiDp(UiSize.spacingDp[2]))
        }
        val field = UiField(this).configure(
            label = getString(R.string.dikciz_drawer_new_category_hint),
        )
        wrap.addView(field)
        val createBtn = UiButton.create(
            this,
            getString(R.string.dikciz_settings_save),
            UiButtonKind.Filled,
        ) {
            val title = field.input.text.toString().trim()
            if (title.isEmpty()) return@create
            updateConfiguration { current ->
                val existing = DikcizCategories.effective(current)
                val created = DikcizAppCategory(
                    id = DikcizCategories.newCategoryId(title, existing),
                    title = title.take(DikcizCategoriesConfiguration.MAXIMUM_TITLE_CHARACTERS),
                )
                DikcizCategories.withCategories(current, existing + created)
            }
            settingsHostHolder?.refreshIfOpen()
            renderList()
        }
        wrap.addView(
            createBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.END
                topMargin = uiDp(UiSize.spacingDp[2])
            },
        )
        column.addView(wrap)
    }

    renderList = {
        column.removeAllViews()
        val configuration = homeConfiguration
        val categories = configuration?.let { DikcizCategories.effective(it) }.orEmpty()
        if (categories.isEmpty()) {
            column.addView(
                UiState(this).configure(
                    icon = UiIcon.Category,
                    sentence = getString(R.string.dikciz_settings_categories_empty),
                ),
            )
        } else {
            categories.forEach { category ->
                column.addView(
                    UiRow(this).configure(
                        title = category.title,
                        subtitle = getString(
                            R.string.dikciz_settings_categories_members_count,
                            category.components.size,
                        ),
                        icon = UiIcon.Category,
                        trailing = UiRowTrailing.Arrow,
                        onClick = {
                            sheetEntry?.let { host.dismiss(it) }
                            showCategoryAddApps(category)
                        },
                    ),
                )
            }
        }
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(hPad, uiDp(UiSize.spacingDp[2]), hPad, uiDp(UiSize.spacingDp[1]))
            addView(
                UiButton.create(
                    this@showCategoriesSheet,
                    getString(R.string.dikciz_settings_categories_new),
                    UiButtonKind.Filled,
                ) { renderNewCategory() },
            )
        }
        column.addView(footer)
    }

    renderList()
    sheetEntry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_settings_categories),
        content = column,
        onDismiss = { publishAutomationUIRendered() },
    )
}

internal fun DikcizHomeActivity.showOwnNamesSheet() {
    val host = overlayHostOrNull() ?: return
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    fun render() {
        column.removeAllViews()
        val appNames = homeConfiguration?.appNames.orEmpty()
        if (appNames.isEmpty()) {
            column.addView(
                UiState(this).configure(
                    icon = UiIcon.Edit,
                    sentence = getString(R.string.dikciz_settings_app_names_empty),
                ),
            )
            return
        }
        val iconPx = uiDp(UiSize.ICON_LIST_DP)
        appNames.entries.sortedBy { it.value.lowercase() }.forEach { (key, customName) ->
            val pkg = key.substringBefore('/')
            val drawable = appIconCache.packageIcon(pkg, iconPx)
            column.addView(
                UiRow(this).configure(
                    title = customName,
                    subtitle = getString(R.string.dikciz_settings_app_names_reset),
                    iconDrawable = drawable,
                    iconSizeDp = UiSize.ICON_LIST_DP,
                    trailing = UiRowTrailing.Nothing,
                    onClick = {
                        updateConfiguration { current ->
                            current.copy(appNames = current.appNames - key)
                        }
                        settingsHostHolder?.refreshIfOpen()
                        DikcizMessages.showUndo(
                            this,
                            getString(R.string.frecency_app_menu_removed, customName),
                        ) {
                            updateConfiguration { current ->
                                current.copy(appNames = current.appNames + (key to customName))
                            }
                            settingsHostHolder?.refreshIfOpen()
                        }
                        render()
                    },
                ),
            )
        }
    }
    render()
    UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_settings_app_names),
        content = column,
        onDismiss = { publishAutomationUIRendered() },
    )
}

internal fun DikcizHomeActivity.showProfilesSheet() {
    val host = overlayHostOrNull() ?: return
    var sheetEntry: UiOverlayHost.Entry? = null
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)

    lateinit var renderList: () -> Unit

    fun renderNewProfile() {
        column.removeAllViews()
        column.addView(
            UiRow(this).configure(
                title = getString(R.string.dikciz_settings_profiles_new),
                icon = UiIcon.ArrowBack,
                trailing = UiRowTrailing.Nothing,
                onClick = { renderList() },
            ),
        )
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(hPad, uiDp(UiSize.spacingDp[1]), hPad, uiDp(UiSize.spacingDp[2]))
        }
        val field = UiField(this).configure(
            label = getString(R.string.dikciz_settings_profiles_name_label),
        )
        wrap.addView(field)
        wrap.addView(
            UiButton.create(
                this,
                getString(R.string.dikciz_settings_save),
                UiButtonKind.Filled,
            ) {
                val title = field.input.text.toString().trim()
                if (title.isEmpty()) return@create
                updateConfiguration { current ->
                    val existing = DikcizProfiles.effectiveProfiles(current)
                    val baseId = title.lowercase()
                        .replace(Regex("[^a-z0-9]+"), "-")
                        .trim('-')
                        .ifEmpty { "profile" }
                    var candidateId = baseId
                    var suffix = 2
                    while (existing.any { it.id == candidateId }) {
                        candidateId = "$baseId-$suffix"
                        suffix += 1
                    }
                    val created = DikcizLayoutProfile(
                        id = candidateId,
                        title = title.take(80),
                        pageIds = current.pages.map(HomePage::id),
                        homePageId = current.homePageID,
                        selectedPageId = current.selectedPageID,
                    )
                    current.copy(
                        profiles = DikcizProfilesConfiguration(
                            activeProfileId = current.profiles.activeProfileId
                                ?: existing.firstOrNull()?.id
                                ?: created.id,
                            profiles = existing + created,
                        ),
                    )
                }
                settingsHostHolder?.refreshIfOpen()
                renderList()
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = Gravity.END
                topMargin = uiDp(UiSize.spacingDp[2])
            },
        )
        column.addView(wrap)
    }

    renderList = {
        column.removeAllViews()
        val configuration = homeConfiguration
        if (configuration != null) {
            val active = DikcizProfiles.activeProfile(configuration)
            val profiles = DikcizProfiles.effectiveProfiles(configuration)
            val selectedIdx = profiles.indexOfFirst { it.id == active.id }
            val choice = UiChoice(this).configure(
                options = profiles.map { profile ->
                    if (profile.id == active.id) {
                        "${profile.title} (${getString(R.string.dikciz_settings_profiles_active)})"
                    } else {
                        profile.title
                    }
                },
                selected = if (selectedIdx >= 0) setOf(selectedIdx) else emptySet(),
                multiple = false,
                onChosen = { idx ->
                    val chosen = profiles[idx]
                    updateConfiguration { current ->
                        val materialized = if (current.profiles.materialized) {
                            current
                        } else {
                            current.copy(
                                profiles = DikcizProfilesConfiguration(
                                    activeProfileId = active.id,
                                    profiles = DikcizProfiles.effectiveProfiles(current),
                                ),
                            )
                        }
                        DikcizProfiles.applySwitch(materialized, chosen.id)
                            ?: materialized
                    }
                    settingsHostHolder?.refreshIfOpen()
                    sheetEntry?.let { host.dismiss(it) }
                },
            )
            column.addView(choice)
        }
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(hPad, uiDp(UiSize.spacingDp[2]), hPad, uiDp(UiSize.spacingDp[1]))
            addView(
                UiButton.create(
                    this@showProfilesSheet,
                    getString(R.string.dikciz_settings_profiles_new),
                    UiButtonKind.Filled,
                ) { renderNewProfile() },
            )
        }
        column.addView(footer)
    }

    renderList()
    sheetEntry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_settings_profiles),
        content = column,
        onDismiss = { publishAutomationUIRendered() },
    )
}

/** 7.4b Limits kit sheet: every limit uses a UiNumberStepper (label + unit + limits + +/−). */
internal fun DikcizHomeActivity.showLimitsSheet() {
    val configuration = homeConfiguration ?: return
    val host = overlayHostOrNull() ?: return
    var sheetEntry: UiOverlayHost.Entry? = null
    var draft = configuration.limits
    val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)

    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }
    column.addView(
        UiNumberStepper(this).configure(
            label = getString(R.string.dikciz_settings_limit_max_pages),
            value = draft.maxPages,
            min = maxOf(1, configuration.pages.size),
            max = LIMIT_HARD_MAX_PAGES,
            step = 1,
            onValueChanged = { draft = draft.copy(maxPages = it) },
        ),
    )
    column.addView(
        UiNumberStepper(this).configure(
            label = getString(R.string.dikciz_settings_limit_max_widgets),
            value = draft.maxWidgetsPerPage,
            min = maxOf(1, configuration.pages.maxOfOrNull { it.widgets.size } ?: 1),
            max = LIMIT_HARD_MAX_WIDGETS,
            step = 4,
            onValueChanged = { draft = draft.copy(maxWidgetsPerPage = it) },
        ),
    )
    column.addView(
        UiNumberStepper(this).configure(
            label = getString(R.string.dikciz_settings_limit_max_html_widgets),
            value = draft.maxHtmlWidgetsPerPage,
            min = HtmlWidgetResourceLimits.MINIMUM_RENDERERS_PER_PAGE,
            max = HtmlWidgetResourceLimits.HARD_MAXIMUM_RENDERERS_PER_PAGE,
            step = 1,
            onValueChanged = { draft = draft.copy(maxHtmlWidgetsPerPage = it) },
        ),
    )
    column.addView(
        UiNumberStepper(this).configure(
            label = getString(R.string.dikciz_settings_limit_max_config_kb),
            value = (draft.maxConfigBytes / BYTES_PER_KB).coerceAtLeast(LIMIT_MIN_CONFIG_KB),
            min = LIMIT_MIN_CONFIG_KB,
            max = LIMIT_MAX_CONFIG_KB,
            step = 64,
            unit = getString(R.string.dikciz_settings_unit_kb),
            onValueChanged = { draft = draft.copy(maxConfigBytes = it * BYTES_PER_KB) },
        ),
    )
    column.addView(
        UiNumberStepper(this).configure(
            label = getString(R.string.dikciz_settings_limit_max_html_kb),
            value = (draft.maxHtmlWidgetDocumentBytes / BYTES_PER_KB)
                .coerceAtLeast(LIMIT_MIN_HTML_KB),
            min = LIMIT_MIN_HTML_KB,
            max = LIMIT_MAX_HTML_KB,
            step = 16,
            unit = getString(R.string.dikciz_settings_unit_kb),
            onValueChanged = { draft = draft.copy(maxHtmlWidgetDocumentBytes = it * BYTES_PER_KB) },
        ),
    )
    column.addView(
        UiNumberStepper(this).configure(
            label = getString(R.string.dikciz_settings_limit_max_title),
            value = draft.maxTitleCharacters,
            min = LIMIT_MIN_TITLE_CHARS,
            max = LIMIT_MAX_TITLE_CHARS,
            step = 16,
            unit = getString(R.string.dikciz_settings_unit_chars),
            onValueChanged = { draft = draft.copy(maxTitleCharacters = it) },
        ),
    )
    column.addView(
        UiNumberStepper(this).configure(
            label = getString(R.string.dikciz_settings_limit_max_text),
            value = draft.maxTextCharacters,
            min = LIMIT_MIN_TEXT_CHARS,
            max = LIMIT_MAX_TEXT_CHARS,
            step = 256,
            unit = getString(R.string.dikciz_settings_unit_chars),
            onValueChanged = { draft = draft.copy(maxTextCharacters = it) },
        ),
    )
    column.addView(
        UiNumberStepper(this).configure(
            label = getString(R.string.dikciz_settings_limit_max_component),
            value = draft.maxComponentCharacters,
            min = LIMIT_MIN_COMPONENT_CHARS,
            max = LIMIT_MAX_COMPONENT_CHARS,
            step = 64,
            unit = getString(R.string.dikciz_settings_unit_chars),
            onValueChanged = { draft = draft.copy(maxComponentCharacters = it) },
        ),
    )
    column.addView(
        UiNumberStepper(this).configure(
            label = getString(R.string.dikciz_settings_limit_max_identifier),
            value = draft.maxIdentifierCharacters,
            min = LIMIT_MIN_IDENTIFIER_CHARS,
            max = LIMIT_MAX_IDENTIFIER_CHARS,
            step = 16,
            unit = getString(R.string.dikciz_settings_unit_chars),
            onValueChanged = { draft = draft.copy(maxIdentifierCharacters = it) },
        ),
    )

    val footer = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        setPadding(hPad, uiDp(UiSize.spacingDp[2]), hPad, uiDp(UiSize.spacingDp[1]))
        addView(
            UiButton.create(
                this@showLimitsSheet,
                getString(R.string.dikciz_dialog_cancel),
                UiButtonKind.Text,
            ) { sheetEntry?.let { host.dismiss(it) } },
        )
        addView(
            UiButton.create(
                this@showLimitsSheet,
                getString(R.string.dikciz_settings_save),
                UiButtonKind.Filled,
            ) {
                updateConfiguration { current -> current.copy(limits = draft) }
                settingsHostHolder?.refreshIfOpen()
                sheetEntry?.let { host.dismiss(it) }
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = uiDp(UiSize.spacingDp[1]) },
        )
    }
    column.addView(footer)

    sheetEntry = UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_settings_limits),
        content = column,
        onDismiss = { publishAutomationUIRendered() },
    )
}

private const val BYTES_PER_KB = 1024
private const val LIMIT_HARD_MAX_PAGES = 256
private const val LIMIT_HARD_MAX_WIDGETS = 256
private const val LIMIT_MIN_CONFIG_KB = 16
private const val LIMIT_MAX_CONFIG_KB = 1024
private const val LIMIT_MIN_HTML_KB = 16
private const val LIMIT_MAX_HTML_KB = 256
private const val LIMIT_MIN_TITLE_CHARS = 32
private const val LIMIT_MAX_TITLE_CHARS = 512
private const val LIMIT_MIN_TEXT_CHARS = 256
private const val LIMIT_MAX_TEXT_CHARS = 16384
private const val LIMIT_MIN_COMPONENT_CHARS = 64
private const val LIMIT_MAX_COMPONENT_CHARS = 1024
private const val LIMIT_MIN_IDENTIFIER_CHARS = 32
private const val LIMIT_MAX_IDENTIFIER_CHARS = 256
