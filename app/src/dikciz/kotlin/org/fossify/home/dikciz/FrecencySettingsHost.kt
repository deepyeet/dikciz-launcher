package org.fossify.home.dikciz

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import org.fossify.home.BuildConfig
import org.fossify.home.R
import org.fossify.home.dikciz.home.GridPreviewModel
import org.fossify.home.dikciz.home.GridPreviewView
import org.fossify.home.dikciz.home.showPageOverview

/**
 * Settings host (P3a-T1): one full-screen view inside the home
 * activity — no new activity, no fragments — drawing its
 * screens from [SettingsRegistry]. Rows open the same dialogs
 * as before, with Back returning to the host screen they came
 * from. ST-5: [activate] navigates to a row's screen itself,
 * then does what a tap on the row does, with the same checks
 * the tap path already applied.
 */
internal enum class RowResult {
    /** The row's action ran. */
    Activated,

    /** Navigated so the target view now exists; caller acts on it. */
    Navigated,

    NotFound,
    RefusedSafeMode,
}

internal class FrecencySettingsHost(
    private val activity: DikcizHomeActivity,
) {
    private val stack = SettingsBackStack()
    private var rootView: FrameLayout? = null
    private var content: LinearLayout? = null
    private var titleInputs = linkedMapOf<String, EditText>()
    private var gridInputs = linkedMapOf<DikcizGridSetting, EditText>()
    private var pendingRestore: List<String>? = null
    private var searchQuery: String = ""
    private var searchField: EditText? = null
    private var pendingCrashReport: String? = null

    var isOpen: Boolean = false
        private set

    /** Palette the page was last painted with. */
    private var paintedPalette: org.fossify.home.dikciz.ui.UiPalette? = null

    val currentScreen: SettingsScreenId get() = stack.current

    fun open(
        screen: SettingsScreenId = SettingsScreenId.ROOT,
        focusRowId: String? = null,
    ) {
        if (activity.isSafeMode) {
            activity.showResetConfirmation()
            return
        }
        if (activity.homeConfiguration == null) return
        ensureView()
        if (!isOpen) {
            isOpen = true
            activity.syncSystemBarAppearance()
            rootView?.visibility = View.VISIBLE
            pendingRestore?.let { saved ->
                stack.restore(saved)
                pendingRestore = null
            }
            activity.dikcizLogger.info(
                DikcizHomeActivity.EVENT_SETTINGS_OPENED,
                mapOf(
                    DikcizHomeActivity.FIELD_PAGE_COUNT to
                        (activity.homeConfiguration?.pages?.size ?: 0),
                ),
            )
        }
        if (screen == SettingsScreenId.ROOT) {
            stack.clear()
        } else if (stack.current != screen) {
            stack.open(screen)
        }
        render()
        focusRowId?.let { focusRow(it) }
        activity.publishAutomationUIRendered()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        activity.syncSystemBarAppearance()
        rootView?.visibility = View.GONE
        stack.clear()
        searchQuery = ""
        activity.clearSettingsAutomationViews()
        activity.publishAutomationUIRendered()
    }

    /** The page outlives a light/dark switch: paint it again. */
    fun applyPalette() {
        val page = rootView ?: return
        val palette = org.fossify.home.dikciz.ui.UiTheme.current
        if (palette == paintedPalette) return
        paintedPalette = palette
        page.setBackgroundColor(palette.background)
        if (isOpen) render()
    }

    /** Home pressed: closes dialog and host, as dialogs did. */
    fun closeFromHome() {
        if (!isOpen) return
        activity.activeDialog?.dismiss()
        close()
    }

    /**
     * Back, in order: open dialog (handled by the dialog's own
     * cancel path before this is reached), dirty page/grid
     * input, one screen up, close the host.
     */
    fun back(): Boolean {
        if (!isOpen) return false
        if (activity.activeDialog?.isShowing == true) {
            activity.activeDialog?.cancel()
            return true
        }
        if (searchQuery.isNotEmpty()) {
            searchQuery = ""
            render()
            return true
        }
        if (hasUnsavedInput()) {
            confirmDiscard {
                if (stack.back() == null) close() else render()
            }
            return true
        }
        if (stack.back() == null) {
            close()
        } else {
            render()
        }
        return true
    }

    fun saveState(): List<String> =
        if (isOpen) stack.save() else pendingRestore ?: emptyList()

    fun restoreState(saved: List<String>) {
        if (saved.isNotEmpty()) pendingRestore = saved
    }

    /**
     * ST-5 activation: go to the row's screen, then do what a
     * tap on the row does. Dialog-internal rows (grant buttons)
     * open their parent dialog and report [RowResult.Navigated]
     * so the caller taps the now-existing view; confirm/close
     * rows inside a dialog are never auto-opened, exactly as
     * today they are unreachable until that dialog is open.
     */
    fun activate(rowId: String): RowResult {
        val row = SettingsRegistry.resolve(rowId)
            ?: return RowResult.NotFound
        if (!isOpen) return RowResult.NotFound
        // B3: never navigate/replace under a modal dialog.
        if (!SettingsModalGate.mayActivateOrReveal(
                activity.activeDialog?.isShowing == true,
            )
        ) {
            return RowResult.NotFound
        }
        if (activity.isSafeMode) return RowResult.RefusedSafeMode
        if (rowId in NEVER_AUTO_OPEN) return RowResult.NotFound
        navigateTo(row.screen)
        return when {
            row.kind == RowKind.INFO -> RowResult.Navigated
            !row.rendered && rowId.startsWith("settings:automation:") -> {
                openRowDialog(
                    SettingsRegistry.byId("settings:automation")
                        ?: return RowResult.NotFound,
                )
                RowResult.Navigated
            }
            !row.rendered -> RowResult.Navigated
            else -> {
                performRow(row)
                RowResult.Activated
            }
        }
    }

    /**
     * Reveal without acting (find / scroll-to / set-text):
     * navigate so the view exists, never trigger the row.
     */
    fun reveal(rowId: String): Boolean {
        val row = SettingsRegistry.resolve(rowId) ?: return false
        if (!isOpen || rowId in NEVER_AUTO_OPEN) return false
        if (!SettingsModalGate.mayActivateOrReveal(
                activity.activeDialog?.isShowing == true,
            )
        ) {
            return false
        }
        navigateTo(row.screen)
        if (!row.rendered &&
            rowId.startsWith("settings:automation:")
        ) {
            SettingsRegistry.byId("settings:automation")
                ?.let { openRowDialog(it) }
        }
        return true
    }

    private fun navigateTo(screen: SettingsScreenId) {
        if (stack.current == screen) {
            render()
            return
        }
        stack.clear()
        if (screen == SettingsScreenId.LEARNED) {
            stack.open(SettingsScreenId.SEARCH_PREDICTIONS)
        }
        stack.open(screen)
        render()
    }

    private fun focusRow(rowId: String) {
        activity.automationViews[rowId]?.let { view ->
            view.post {
                view.requestFocus()
                view.requestRectangleOnScreen(
                    android.graphics.Rect(0, 0, view.width, view.height),
                    true,
                )
            }
        }
    }

    private fun ensureView() {
        if (rootView != null) return
        val palette = org.fossify.home.dikciz.ui.UiTheme.current
        paintedPalette = palette
        val host = FrameLayout(activity).apply {
            setBackgroundColor(palette.background)
            visibility = View.GONE
            isClickable = true
            isFocusable = true
        }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        host.addView(
            ScrollView(activity).apply {
                isFillViewport = true
                addView(column)
            },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        val parent = activity.findViewById<FrameLayout>(
            R.id.dikciz_home_root,
        )
        parent.addView(
            host,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        rootView = host
        content = column
    }

    private fun render() {
        val column = content ?: return
        val configuration = activity.homeConfiguration ?: return
        column.removeAllViews()
        titleInputs = linkedMapOf()
        gridInputs = linkedMapOf()
        activity.clearSettingsAutomationViews()
        val screen = stack.current
        column.setPadding(
            activity.standardPadding(),
            activity.standardPadding(),
            activity.standardPadding(),
            activity.standardPadding(),
        )
        column.addView(header(screen))
        if (screen == SettingsScreenId.ROOT) {
            column.addView(searchFieldView())
            if (searchQuery.isNotBlank()) {
                renderSearchResults(column)
                activity.publishAutomationUIRendered()
                return
            }
        }
        if (screen == SettingsScreenId.POWER_AUTOMATION) {
            column.addView(introText())
        }
        var lastSection: Int? = null
        SettingsRegistry.of(screen)
            .filter { it.rendered }
            .forEach { row ->
                if (row.section != null && row.section != lastSection) {
                    lastSection = row.section
                    column.addView(
                        activity.createSettingsSectionHeading(
                            activity.getString(row.section),
                        ),
                    )
                }
                column.addView(
                    rowView(row, configuration),
                    activity.panelRouteLayoutParameters(),
                )
            }
        if (screen == SettingsScreenId.HOME_GRID) {
            renderHomeGridSection(column, configuration)
        }
        if (screen == SettingsScreenId.LEARNED) {
            renderLearnedSection(column, configuration)
        }
        activity.publishAutomationUIRendered()
    }

    private fun header(screen: SettingsScreenId): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (screen != SettingsScreenId.ROOT) {
            row.addView(Button(activity).apply {
                text = activity.getString(R.string.dikciz_settings_back)
                contentDescription = text
                minHeight = activity.densityPixels(MIN_TOUCH_DP)
                setOnClickListener { back() }
                activity.registerAutomationView(
                    "settings:item:back", this,
                )
            })
        }
        row.addView(TextView(activity).apply {
            text = activity.getString(screen.title)
            contentDescription = text
            setTextColor(org.fossify.home.dikciz.ui.UiTheme.current.onSurface)
            textSize = TITLE_TEXT_SP
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            ViewCompat.setAccessibilityHeading(this, true)
        })
        return row
    }

    private fun introText(): TextView = TextView(activity).apply {
        text = activity.getString(R.string.dikciz_settings_power_intro)
        contentDescription = text
        setTextColor(org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted)
    }

    private fun rowView(
        row: SettingsRow,
        configuration: HomeConfiguration,
    ): View = when (row.kind) {
        RowKind.SWITCH -> activity.createSettingsSwitchRow(
            title = activity.getString(row.title),
            subtitle = row.summary?.let { activity.getString(it) }
                .orEmpty(),
            checked = switchChecked(row, configuration),
            semanticID = row.id,
        ) { enabled -> setSwitch(row, enabled) }

        RowKind.INFO -> infoRow(row)
        else -> activity.createSettingsNavRow(
            title = rowTitle(row, configuration),
            subtitle = rowSubtitle(row, configuration),
        ) { performRow(row) }.also {
            activity.registerAutomationView(row.id, it)
        }
    }

    private fun infoRow(row: SettingsRow): View = TextView(activity).apply {
        val value = when (row.id) {
            "settings:item:version" ->
                "${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR})"
            "settings:item:dynamic-frequent" -> ""
            else -> ""
        }
        text = listOf(
            activity.getString(row.title),
            value,
            row.summary?.let { activity.getString(it) }.orEmpty(),
        ).filter { it.isNotEmpty() }.joinToString(": ")
        contentDescription = text
        setTextColor(org.fossify.home.dikciz.ui.UiTheme.current.onSurface)
        minHeight = activity.densityPixels(MIN_TOUCH_DP)
        gravity = Gravity.CENTER_VERTICAL
        activity.registerAutomationView(row.id, this)
    }

    private fun rowTitle(
        row: SettingsRow,
        configuration: HomeConfiguration,
    ): String = when (row.id) {
        "settings:themes" -> activity.getString(
            R.string.dikciz_settings_themes_button,
            activity.themeSelectionDescription(configuration),
        )
        "settings:dock-mode" -> activity.getString(
            R.string.dikciz_settings_dock_mode,
            activity.getString(
                activity.dockModeLabelResourceID(
                    DikcizProfiles.effectiveChrome(configuration)
                        .dockMode,
                ),
            ),
        )
        "settings:home-return" -> activity.getString(
            R.string.dikciz_settings_home_return,
            activity.homeReturnModeLabel(
                DikcizHomeReturnPageMode.fromRememberLastPage(
                    configuration.chrome.rememberLastPage,
                ),
                configuration,
            ),
        )
        "settings:hidden-apps" -> activity.getString(
            R.string.dikciz_hidden_apps_button,
            configuration.frecency.hidden.size,
        )
        "settings:archived-apps" -> activity.getString(
            R.string.dikciz_archived_apps_button,
            configuration.frecency.archived.size,
        )
        "settings:item:dock-count" -> activity.getString(
            R.string.dikciz_settings_dock_count,
        )
        else -> activity.getString(row.title)
    }

    private fun gestureFor(rowId: String): DikcizGesture? =
        when (rowId) {
            "settings:item:gesture-swipe-up" -> DikcizGesture.SwipeUp
            "settings:item:gesture-swipe-down" ->
                DikcizGesture.SwipeDown
            "settings:item:gesture-swipe-left" ->
                DikcizGesture.SwipeLeft
            "settings:item:gesture-swipe-right" ->
                DikcizGesture.SwipeRight
            "settings:item:gesture-double-tap" ->
                DikcizGesture.DoubleTapEmpty
            "settings:item:gesture-long-press" ->
                DikcizGesture.LongPressEmpty
            "settings:item:gesture-two-finger-up" ->
                DikcizGesture.TwoFingerSwipeUp
            "settings:item:gesture-two-finger-down" ->
                DikcizGesture.TwoFingerSwipeDown
            else -> null
        }

    private fun gestureActionLabel(
        kind: DikcizGestureActionKind,
    ): String = activity.getString(
        when (kind) {
            DikcizGestureActionKind.None ->
                R.string.dikciz_settings_gesture_none
            DikcizGestureActionKind.OpenDrawer ->
                R.string.dikciz_settings_gesture_open_drawer
            DikcizGestureActionKind.OpenSearch ->
                R.string.dikciz_settings_gesture_open_search
            DikcizGestureActionKind.SelectPage ->
                R.string.dikciz_settings_gesture_action_page
            DikcizGestureActionKind.SwitchProfile ->
                R.string.dikciz_settings_gesture_action_profile
            DikcizGestureActionKind.LaunchApp ->
                R.string.dikciz_settings_gesture_action_app
            DikcizGestureActionKind.ToggleDnd ->
                R.string.dikciz_settings_gesture_action_dnd
            DikcizGestureActionKind.ActivateContextMode ->
                R.string.dikciz_settings_gesture_action_mode
        },
    )

    private fun rowSubtitle(
        row: SettingsRow,
        configuration: HomeConfiguration,
    ): String? = when (row.id) {
        "settings:dock-mode" ->
            DikcizProfiles.activeDockModeOverride(configuration)
                ?.let { override ->
                    activity.getString(
                        R.string
                            .dikciz_settings_dock_mode_profile_override,
                        override.title,
                    )
                }
        "settings:item:dock-count" -> activity.getString(
            R.string.dikciz_settings_dock_count_subtitle,
            configuration.chrome.dockCount,
        )
        "settings:item:page-dots" -> activity.getString(
            when (
                org.fossify.home.dikciz.home.PageDotsChoice.of(
                    configuration.chrome.pageIndicatorMode,
                )
            ) {
                org.fossify.home.dikciz.home.PageDotsChoice.Always ->
                    R.string.dikciz_settings_page_dots_always
                org.fossify.home.dikciz.home.PageDotsChoice.WhileMoving ->
                    R.string.dikciz_settings_page_dots_moving
                org.fossify.home.dikciz.home.PageDotsChoice.Off ->
                    R.string.dikciz_settings_page_dots_off
            },
        )
        "settings:item:drawer-layout" -> activity.getString(
            when (configuration.drawer.layout) {
                org.fossify.home.dikciz.drawer.DrawerLayoutMode.Grid ->
                    R.string.dikciz_settings_drawer_layout_grid
                org.fossify.home.dikciz.drawer.DrawerLayoutMode.List ->
                    R.string.dikciz_settings_drawer_layout_list
            },
        )
        "settings:item:usage-access" -> activity.getString(
            if (activity.usageAccessGranted()) {
                R.string.dikciz_settings_usage_access_granted
            } else {
                R.string.dikciz_settings_usage_access_off
            },
        )
        else -> gestureFor(row.id)?.let { gesture ->
            gestureActionLabel(
                configuration.gestures.mapping(gesture).action.kind,
            )
        } ?: row.summary?.let { activity.getString(it) }
    }

    private fun switchChecked(
        row: SettingsRow,
        configuration: HomeConfiguration,
    ): Boolean = when (row.configKey) {
        "chrome.topSearchBar" -> configuration.chrome.topSearchBar
        "chrome.dockShowReasons" ->
            configuration.chrome.dockShowReasons
        "chrome.dockShowLabels" ->
            configuration.chrome.dockShowLabels
        "chrome.groupAutoSort" -> configuration.chrome.groupAutoSort
        "frecency.newInstallBoostEnabled" ->
            configuration.frecency.newInstallBoostEnabled
        "frecency.catalogAliasesEnabled" ->
            configuration.frecency.catalogAliasesEnabled
        "frecency.suggestionsEnabled" ->
            configuration.frecency.suggestionsEnabled
        "frecency.providerConditionalRanking" ->
            configuration.frecency.providerConditionalRanking
        "frecency.negativeSignals" ->
            configuration.frecency.negativeSignals
        "frecency.coldStartGrace" ->
            configuration.frecency.coldStartGrace
        "frecency.seasonalReactivation" ->
            configuration.frecency.seasonalReactivation
        "frecency.chargingContext" ->
            configuration.frecency.chargingContext
        "frecency.bluetoothContext" ->
            configuration.frecency.bluetoothContext
        "frecency.calendarChip" ->
            configuration.frecency.calendarChip
        "frecency.unlockPageAutoSelect" ->
            configuration.frecency.unlockPageAutoSelect
        "frecency.dockVariableSlotEnabled" ->
            configuration.frecency.dockVariableSlotEnabled
        "frecency.graphSearchEnabled" ->
            configuration.frecency.graphSearchEnabled
        "frecency.queryPriorEnabled" ->
            configuration.frecency.queryPriorEnabled
        "frecency.graphSurfacesEnabled" ->
            configuration.frecency.graphSurfacesEnabled
        "appearance.reduceMotion" ->
            configuration.appearance.reduceMotion
        "appearance.haptics" -> configuration.appearance.haptics
        "appearance.themedIcons" ->
            configuration.appearance.themedIcons
        "drawer.openKeyboard" -> configuration.drawer.openKeyboard
        "drawer.showSuggestions" -> configuration.drawer.showSuggestions
        "drawer.searchHidden" -> configuration.drawer.searchHidden
        else -> false
    }

    private fun setSwitch(row: SettingsRow, enabled: Boolean): Boolean {
        val saved = activity.updateConfiguration { current ->
            when (row.configKey) {
                "chrome.topSearchBar" -> current.copy(
                    chrome = current.chrome.copy(
                        topSearchBar = enabled,
                    ),
                )
                "chrome.dockShowReasons" -> current.copy(
                    chrome = current.chrome.copy(
                        dockShowReasons = enabled,
                    ),
                )
                "chrome.dockShowLabels" -> current.copy(
                    chrome = current.chrome.copy(
                        dockShowLabels = enabled,
                    ),
                )
                "chrome.groupAutoSort" -> current.copy(
                    chrome = current.chrome.copy(
                        groupAutoSort = enabled,
                    ),
                )
                "frecency.newInstallBoostEnabled" -> current.copy(
                    frecency = current.frecency.copy(
                        newInstallBoostEnabled = enabled,
                    ),
                )
                "frecency.catalogAliasesEnabled" -> current.copy(
                    frecency = current.frecency.copy(
                        catalogAliasesEnabled = enabled,
                    ),
                )
                "frecency.suggestionsEnabled" -> current.copy(
                    frecency = current.frecency.copy(
                        suggestionsEnabled = enabled,
                    ),
                )
                "frecency.providerConditionalRanking" -> current.copy(
                    frecency = current.frecency.copy(
                        providerConditionalRanking = enabled,
                    ),
                )
                "frecency.negativeSignals" -> current.copy(
                    frecency = current.frecency.copy(
                        negativeSignals = enabled,
                    ),
                )
                "frecency.coldStartGrace" -> current.copy(
                    frecency = current.frecency.copy(
                        coldStartGrace = enabled,
                    ),
                )
                "frecency.seasonalReactivation" -> current.copy(
                    frecency = current.frecency.copy(
                        seasonalReactivation = enabled,
                    ),
                )
                "frecency.chargingContext" -> current.copy(
                    frecency = current.frecency.copy(
                        chargingContext = enabled,
                    ),
                )
                "frecency.bluetoothContext" -> current.copy(
                    frecency = current.frecency.copy(
                        bluetoothContext = enabled,
                    ),
                )
                "frecency.calendarChip" -> current.copy(
                    frecency = current.frecency.copy(
                        calendarChip = enabled,
                    ),
                )
                "frecency.unlockPageAutoSelect" -> current.copy(
                    frecency = current.frecency.copy(
                        unlockPageAutoSelect = enabled,
                    ),
                )
                "frecency.dockVariableSlotEnabled" -> current.copy(
                    frecency = current.frecency.copy(
                        dockVariableSlotEnabled = enabled,
                    ),
                )
                "frecency.graphSearchEnabled" -> current.copy(
                    frecency = current.frecency.copy(
                        graphSearchEnabled = enabled,
                    ),
                )
                "frecency.queryPriorEnabled" -> current.copy(
                    frecency = current.frecency.copy(
                        queryPriorEnabled = enabled,
                    ),
                )
                "frecency.graphSurfacesEnabled" -> current.copy(
                    frecency = current.frecency.copy(
                        graphSurfacesEnabled = enabled,
                    ),
                )
                "appearance.reduceMotion" -> current.copy(
                    appearance = current.appearance.copy(
                        reduceMotion = enabled,
                    ),
                )
                "appearance.haptics" -> current.copy(
                    appearance = current.appearance.copy(
                        haptics = enabled,
                    ),
                )
                "appearance.themedIcons" -> current.copy(
                    appearance = current.appearance.copy(
                        themedIcons = enabled,
                    ),
                )
                "drawer.openKeyboard" -> current.copy(
                    drawer = current.drawer.copy(
                        openKeyboard = enabled,
                    ),
                )
                "drawer.showSuggestions" -> current.copy(
                    drawer = current.drawer.copy(
                        showSuggestions = enabled,
                    ),
                )
                "drawer.searchHidden" -> current.copy(
                    drawer = current.drawer.copy(
                        searchHidden = enabled,
                    ),
                )
                else -> current
            }
        }
        if (saved) {
            when (row.configKey) {
                "chrome.topSearchBar", "chrome.dockShowReasons",
                "chrome.dockShowLabels",
                "frecency.dockVariableSlotEnabled",
                -> activity.refreshDock(userInitiated = true)
                "frecency.newInstallBoostEnabled" -> {
                    activity.pushDrawerSearchInputs()
                    activity.pushCategoriesSearchInputs()
                    activity.refreshDock(userInitiated = true)
                }
                "frecency.catalogAliasesEnabled" -> {
                    activity.pushDrawerSearchInputs()
                    activity.pushCategoriesSearchInputs()
                }
                // AG-W: same apply path as MCP/undo —
                // syncGraphWiring reconciles files/RAM
                // (both graph switches off deletes the
                // graph; query off deletes memory + key).
                "frecency.graphSearchEnabled",
                "frecency.queryPriorEnabled",
                -> activity.syncGraphWiring()
                "frecency.graphSurfacesEnabled" -> {
                    activity.syncGraphWiring()
                    activity.refreshDock(userInitiated = true)
                }
            }
        }
        return saved
    }

    /** What a tap on the row does. Also the ST-5 action. */
    fun performRow(row: SettingsRow) {
        when (row.kind) {
            RowKind.OPEN_SCREEN -> row.target?.let { target ->
                stack.open(target)
                render()
            }
            RowKind.SWITCH -> activity.automationViews[row.id]
                ?.performClick()
            RowKind.INFO -> Unit
            RowKind.OPEN_DIALOG, RowKind.CHOICE -> openRowDialog(row)
        }
    }

    private fun backToHost(): SettingsBack =
        SettingsBack.To { render() }

    /**
     * Host-owned dialogs go through showActiveDialog (P3a
     * review B2): bare show() left them untracked, so
     * Home closed the host and left a destructive confirm
     * floating over the home screen, and Back/modal gating
     * never saw them. Back returns to the host screen.
     */
    private fun showHostDialog(
        dialog: AlertDialog,
        positiveRole: DikcizButtonRole? = null,
    ) {
        activity.showActiveDialog(
            dialog,
            settingsBack = backToHost(),
            positiveRole = positiveRole,
        )
    }

    private fun openRowDialog(row: SettingsRow) {
        val back = backToHost()
        when (row.id) {
            "settings:item:pages" -> activity.showPageOverview(
                onDismiss = { render() },
            )
            "settings:item:grid" -> focusRow("settings:save-page-grid")
            "settings:themes" -> activity.showThemePicker(back)
            "settings:item:appearance-mode" ->
                activity.showAppearanceModePicker(back)
            "settings:item:icon-size" ->
                activity.showIconSizePicker(back)
            "settings:item:icon-shape" ->
                activity.showIconShapePicker(back)
            "settings:item:label-lines" ->
                activity.showLabelLinesPicker(back)
            "settings:item:page-dots" ->
                activity.showPageDotsPicker(back)
            "settings:item:drawer-layout" ->
                activity.showDrawerLayoutPicker(back)
            "settings:appearance:widget" ->
                activity.showDefaultAppearanceDialog(
                    AppearanceDefaultScope.Widget, back,
                )
            "settings:dock-mode" -> activity.showDockModePicker(back)
            "settings:home-return" ->
                activity.showHomeReturnPicker(back)
            "settings:hidden-apps" ->
                activity.showHiddenAppsDialog(back)
            "settings:archived-apps" ->
                activity.showArchivedAppsDialog(back)
            "settings:backups" -> openBackup(back)
            "settings:automation" ->
                activity.showAutomationSettings(back)
            "settings:automation:full-access",
            "settings:item:device-access",
            -> activity.showFullDeviceAccessSetup()
            "settings:automation:remote-auth" ->
                activity.showRemoteAccessAuthSettings(back)
            "settings:automation:control-ports" ->
                activity.showControlPortsSettings(back)
            "settings:automation:tsnet" ->
                activity.showTsnetSettings(back)
            "settings:policy" -> activity.showPolicySettings(
                settingsBack = back,
            )
            "settings:bridges" -> activity.showBridgesSettings(back)
            "settings:privileged" ->
                activity.showPrivilegedSettings(back)
            "settings:dataSurface" ->
                activity.showDataSurfaceSettings(back)
            "settings:item:html-widgets" -> {
                val page = activity.homeConfiguration?.selectedPage()
                if (page != null) activity.showHtmlWidgetManager(page)
            }
            "settings:diagnostics" ->
                activity.showDiagnosticsPicker(back)
            "settings:lifecycle" ->
                activity.showLifecycleSettings(back)
            "settings:logging" -> activity.showLoggingSettings(back)
            "settings:reset" -> activity.showResetConfirmation(back)
            "settings:safe-mode" -> activity.restartInMode(true)
            "settings:item:usage-access" -> activity.startActivity(
                Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS),
            )
            "settings:item:dock-count" -> showDockCountChooser()
            "settings:item:undo" -> confirmUndo()
            "settings:item:reset-learned" -> confirmResetLearned()
            "settings:item:signing-cert" -> copySigningCert()
            "settings:item:privacy" -> showTextDialog(
                R.string.dikciz_settings_privacy,
                activity.getString(R.string.dikciz_settings_privacy_body),
            )
            "settings:item:licenses" -> showLicenses()
            "settings:item:crash-report" -> showCrashReport()
            else -> gestureFor(row.id)?.let { showGestureChooser(it) }
                ?: Unit
        }
    }

    private fun openBackup(back: SettingsBack) {
        var first = true
        DikcizBackupSettings(activity) { dialog, views ->
            dialog.setOnShowListener {
                views().forEach { (id, view) ->
                    activity.registerAutomationView(id, view)
                }
                activity.registerDialogCloseAutomationView(dialog)
                activity.publishAutomationUIRendered()
            }
            activity.showActiveDialog(
                dialog,
                settingsBack = if (first) back else SettingsBack.Keep,
            ) { activity.publishAutomationUIRendered() }
            first = false
        }.show()
    }

    private fun renderHomeGridSection(
        column: LinearLayout,
        configuration: HomeConfiguration,
    ) {
        column.addView(
            activity.createSettingsSectionHeading(
                activity.getString(R.string.dikciz_settings_pages),
            ),
        )
        configuration.pages.forEach { page ->
            val input = EditText(activity).apply {
                contentDescription = activity.getString(
                    R.string.dikciz_settings_page_name_for,
                    page.title,
                    page.pageAddress(),
                )
                hint = activity.getString(
                    R.string.dikciz_settings_page_name,
                )
                setText(page.title)
                setSelectAllOnFocus(true)
                minHeight = activity.densityPixels(MIN_TOUCH_DP)
                paintFromPalette()
            }
            titleInputs[page.id] = input
            column.addView(input)
            activity.registerAutomationView(
                activity.settingsPageTitleSemanticID(page.id), input,
            )
        }
        column.addView(Button(activity).apply {
            text = activity.getString(R.string.dikciz_settings_save_pages)
            contentDescription = text
            minHeight = activity.densityPixels(MIN_TOUCH_DP)
            setOnClickListener {
                if (activity.saveSettingsPages(titleInputs)) render()
            }
            activity.registerAutomationView(
                "settings:save-pages", this,
            )
        })
        column.addView(
            activity.createSettingsSectionHeading(
                activity.getString(R.string.dikciz_settings_page_grid),
            ),
        )
        column.addView(TextView(activity).apply {
            text = activity.getString(
                R.string.dikciz_settings_page_grid_hint,
            )
            contentDescription = text
            setTextColor(
                org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted,
            )
        })
        DikcizGridSetting.entries.forEach { setting ->
            val input = EditText(activity).apply {
                contentDescription =
                    activity.getString(setting.labelResourceID)
                hint = activity.getString(setting.labelResourceID)
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(setting.read(configuration.nativeGrid).toString())
                setSelectAllOnFocus(true)
                minHeight = activity.densityPixels(MIN_TOUCH_DP)
                paintFromPalette()
            }
            gridInputs[setting] = input
            column.addView(input)
            activity.registerAutomationView(
                activity.settingsGridSemanticID(setting), input,
            )
        }
        val visualPreview = GridPreviewView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = activity.densityPixels(8)
                bottomMargin = activity.densityPixels(8)
            }
        }
        column.addView(visualPreview)
        val preview = TextView(activity).apply {
            setTextColor(
                org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted,
            )
        }
        column.addView(preview)
        val droppedNames = TextView(activity).apply {
            setTextColor(
                org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted,
            )
            visibility = View.GONE
        }
        column.addView(droppedNames)
        fun updatePreview() {
            val candidate = parseCandidateGrid(configuration)
            if (candidate == null) {
                visualPreview.visibility = View.GONE
                droppedNames.visibility = View.GONE
                preview.text = gridPreviewText(configuration)
                preview.contentDescription = preview.text
                return
            }
            val resized = activity.reflowNativeGrid(configuration, candidate)
            val model = GridPreviewModel.compute(configuration, candidate, resized)
            visualPreview.visibility = View.VISIBLE
            visualPreview.bind(model)
            val summary = gridPreviewText(configuration)
            preview.text = summary
            preview.contentDescription = summary
            if (model.allDropped.isNotEmpty()) {
                val names = model.allDropped.joinToString(", ") { it.widgetTitle }
                val dropText = activity.getString(
                    R.string.dikciz_settings_grid_dropping_named,
                    names,
                )
                droppedNames.setTextColor(
                    org.fossify.home.dikciz.ui.UiTheme.current.error,
                )
                droppedNames.text = dropText
                droppedNames.contentDescription = dropText
                droppedNames.visibility = View.VISIBLE
                visualPreview.contentDescription = activity.getString(
                    R.string.dikciz_settings_grid_preview_description,
                    candidate.columns,
                    candidate.rows,
                    dropText,
                )
            } else {
                droppedNames.setTextColor(
                    org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted,
                )
                droppedNames.visibility = View.GONE
                visualPreview.contentDescription = activity.getString(
                    R.string.dikciz_settings_grid_preview_description,
                    candidate.columns,
                    candidate.rows,
                    summary,
                )
            }
        }
        gridInputs.values.forEach { input ->
            input.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?, start: Int, count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence?, start: Int, before: Int,
                    count: Int,
                ) = Unit

                override fun afterTextChanged(s: Editable?) {
                    updatePreview()
                }
            })
        }
        updatePreview()
        column.addView(Button(activity).apply {
            text = activity.getString(
                R.string.dikciz_settings_save_page_grid,
            )
            contentDescription = text
            minHeight = activity.densityPixels(MIN_TOUCH_DP)
            setOnClickListener { activity.saveSettingsGrid(gridInputs) }
            activity.registerAutomationView(
                "settings:save-page-grid", this,
            )
        })
    }

    private fun hasUnsavedInput(): Boolean {
        if (stack.current != SettingsScreenId.HOME_GRID) return false
        val current = activity.homeConfiguration ?: return false
        val titlesDirty = titleInputs.any { (pageID, input) ->
            val saved = current.pages
                .firstOrNull { it.id == pageID }?.title.orEmpty()
            input.text.toString().trim() != saved
        }
        val gridDirty = gridInputs.any { (setting, input) ->
            input.text.toString().trim() !=
                setting.read(current.nativeGrid).toString()
        }
        return titlesDirty || gridDirty
    }

    private fun confirmDiscard(onDiscard: () -> Unit) {
        val confirmation = DikcizDialogs.confirm(
            context = activity,
            title = activity.getString(
                R.string.dikciz_settings_discard_title,
            ),
            message = activity.getString(
                R.string.dikciz_settings_discard_message,
            ),
            confirmLabel = activity.getString(
                R.string.dikciz_settings_discard_confirm,
            ),
            role = DikcizButtonRole.Destructive,
            onConfirm = onDiscard,
        )
        confirmation.setOnShowListener {
            confirmation.getButton(AlertDialog.BUTTON_NEGATIVE)?.text =
                activity.getString(R.string.dikciz_settings_keep_editing)
            DikcizDialogs.style(
                confirmation,
                positiveRole = DikcizButtonRole.Destructive,
            )
        }
        showHostDialog(
            confirmation, DikcizButtonRole.Destructive,
        )
    }

    private fun parseCandidateGrid(
        configuration: HomeConfiguration,
    ): DikcizNativeGrid? {
        var candidate = configuration.nativeGrid
        for ((setting, input) in gridInputs) {
            val value = input.text.toString().trim().toIntOrNull()
            if (value == null || value < setting.minimum ||
                value > setting.maximum
            ) {
                return null
            }
            candidate = setting.write(candidate, value)
        }
        return candidate
    }

    /**
     * Grid preview (P3a-T4): calculated only. Apply still goes
     * through saveSettingsGrid and its existing checks.
     */
    private fun gridPreviewText(
        configuration: HomeConfiguration,
    ): String {
        var candidate = configuration.nativeGrid
        for ((setting, input) in gridInputs) {
            val value = input.text.toString().trim().toIntOrNull()
            if (value == null || value < setting.minimum ||
                value > setting.maximum
            ) {
                return activity.getString(
                    R.string.dikciz_settings_grid_value_invalid,
                    activity.getString(setting.labelResourceID),
                    setting.minimum,
                    setting.maximum,
                )
            }
            candidate = setting.write(candidate, value)
        }
        if (candidate == configuration.nativeGrid) {
            return activity.getString(
                R.string.dikciz_settings_grid_preview_same,
            )
        }
        val resized = activity.reflowNativeGrid(
            configuration, candidate,
        )
        val before = configuration.pages.flatMap { page ->
            page.widgets.map { page.id to it }
        }.associate { (pageId, widget) ->
            widget.id to (pageId to widget.cell)
        }
        var moved = 0
        resized.pages.forEach { page ->
            page.widgets.forEach { widget ->
                val was = before[widget.id]
                if (was == null || was.first != page.id ||
                    was.second != widget.cell
                ) {
                    moved += 1
                }
            }
        }
        val evicted = activity.evictedGridWidgets(
            configuration, resized,
        ).length()
        return if (moved == 0 && evicted == 0) {
            activity.getString(
                R.string.dikciz_settings_grid_preview_same,
            )
        } else {
            activity.getString(
                R.string.dikciz_settings_grid_preview, moved, evicted,
            )
        }
    }

    private fun renderLearnedSection(
        column: LinearLayout,
        configuration: HomeConfiguration,
    ) {
        val frecency = configuration.frecency
        learnedList(
            column,
            R.string.dikciz_settings_learned_pinned,
            frecency.pins.map { it.substringBefore('/') },
        ) { pkg ->
            activity.updateConfiguration { current ->
                current.copy(
                    frecency = current.frecency.copy(
                        pins = current.frecency.pins.filterNot {
                            it.substringBefore('/') == pkg
                        },
                    ),
                )
            }
        }
        learnedList(
            column,
            R.string.dikciz_settings_learned_demoted,
            frecency.demotions.keys.toList(),
        ) { pkg ->
            activity.updateConfiguration { current ->
                current.copy(
                    frecency = current.frecency.copy(
                        demotions = current.frecency.demotions - pkg,
                    ),
                )
            }
        }
        learnedList(
            column,
            R.string.dikciz_settings_learned_not_learned,
            frecency.dontLearn,
        ) { pkg ->
            activity.updateConfiguration { current ->
                current.copy(
                    frecency = current.frecency.copy(
                        dontLearn = current.frecency.dontLearn - pkg,
                    ),
                )
            }
        }
    }

    private fun learnedList(
        column: LinearLayout,
        titleRes: Int,
        packages: List<String>,
        onRemove: (String) -> Unit,
    ) {
        column.addView(
            activity.createSettingsSectionHeading(
                activity.getString(titleRes),
            ),
        )
        if (packages.isEmpty()) {
            column.addView(TextView(activity).apply {
                text = activity.getString(
                    R.string.dikciz_settings_learned_empty,
                )
                contentDescription = text
                setTextColor(
                    org.fossify.home.dikciz.ui.UiTheme.current
                        .onSurfaceMuted,
                )
            })
            return
        }
        packages.distinct().forEach { pkg ->
            val label = appLabel(pkg)
            column.addView(
                activity.createSettingsNavRow(
                    title = label,
                    subtitle = activity.getString(
                        R.string.dikciz_settings_learned_remove,
                    ),
                ) {
                    onRemove(pkg)
                    render()
                },
                activity.panelRouteLayoutParameters(),
            )
        }
    }

    private fun appLabel(packageName: String): String =
        runCatching {
            val info = activity.packageManager
                .getApplicationInfo(packageName, 0)
            activity.packageManager
                .getApplicationLabel(info).toString()
        }.getOrDefault(packageName)

    private fun confirmResetLearned() {
        val dialog = DikcizDialogs.confirm(
            context = activity,
            title = activity.getString(
                R.string.dikciz_settings_reset_learned,
            ),
            message = activity.getString(
                R.string.dikciz_settings_reset_learned_confirm,
            ),
            confirmLabel = activity.getString(
                R.string.dikciz_settings_reset_learned,
            ),
            role = DikcizButtonRole.Destructive,
            onConfirm = {
                // F3 order: AG-W clearAll first, off the
                // main thread and outside the epoch lock,
                // waiting at most 2 s; then epoch/holders/
                // files. A timeout stays marked in the
                // wiring and is deleted when its task runs.
                Thread({
                    val result = LearnedReset.reset(
                        activity.filesDir,
                        epochClear = { dir, generation ->
                            // F3b: epoch bump + deletes on
                            // the main thread, as E6
                            // required; graph wait already
                            // happened off-main above. The
                            // claim-time generation travels
                            // with it: if a restore started
                            // (and even finished) while this
                            // sat in the main queue, the
                            // clear refuses instead of
                            // deleting restored stores.
                            val epochLatch = CountDownLatch(1)
                            var failed: List<String> =
                                emptyList()
                            activity.mainHandler.post {
                                failed = LearnedReset
                                    .clearAll(dir, generation)
                                epochLatch.countDown()
                            }
                            val finished = try {
                                epochLatch.await(
                                    5, TimeUnit.SECONDS,
                                )
                            } catch (_: InterruptedException) {
                                Thread.currentThread()
                                    .interrupt()
                                false
                            }
                            // Timeout is not success: the
                            // queued clear may still run
                            // later (generation-guarded),
                            // but this reset reports
                            // incomplete, never complete.
                            if (finished) {
                                failed
                            } else {
                                listOf("epoch clear timed out")
                            }
                        },
                        graphClear = { generation ->
                        val latch = CountDownLatch(1)
                        var graphResult: ClearResult? = null
                        activity.graphWiring.clearAll(
                            System.currentTimeMillis(),
                            generation,
                        ) {
                            graphResult = it
                            latch.countDown()
                        }
                        val finished = try {
                            latch.await(2, TimeUnit.SECONDS)
                        // detekt: interrupt means not finished;
                        // reset reports incomplete, never success
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            false
                        }
                        if (finished) graphResult else null
                        },
                    )
                    activity.mainHandler.post {
                        val parts = mutableListOf<String>()
                        if (!result.graphCleared) {
                            parts += activity.getString(
                                R.string
                                    .dikciz_settings_reset_learned_graph_pending,
                            )
                        }
                        if (result.failedPaths.isNotEmpty()) {
                            parts += activity.getString(
                                R.string
                                    .dikciz_settings_reset_learned_failed,
                                result.failedPaths
                                    .joinToString(),
                            )
                        }
                        val message = if (parts.isEmpty()) {
                            activity.getString(
                                R.string
                                    .dikciz_settings_reset_learned_done,
                            )
                        } else {
                            parts.joinToString(". ")
                        }
                        if (!activity.isFinishing &&
                            !activity.isDestroyed
                        ) {
                            DikcizMessages.show(activity, message, long = true)
                            render()
                        }
                    }
                }, "dikciz-reset-learned").apply {
                    isDaemon = true
                }.start()
            },
        )
        showHostDialog(dialog, DikcizButtonRole.Destructive)
    }

    private fun showGestureChooser(gesture: DikcizGesture) {
        val configuration = activity.homeConfiguration ?: return
        val current = configuration.gestures.mapping(gesture)
        val selectable = listOf(
            DikcizGestureActionKind.None,
            DikcizGestureActionKind.OpenDrawer,
            DikcizGestureActionKind.OpenSearch,
        )
        val needsSetup = DikcizGestureActionKind.entries
            .filter { it !in selectable }
        val labels = (selectable.map { gestureActionLabel(it) } +
            needsSetup.map {
                activity.getString(
                    R.string.dikciz_settings_gesture_needs_setup,
                    gestureActionLabel(it),
                )
            }).toTypedArray()
        DikcizDialogs.builder(activity)
            .setTitle(
                activity.getString(
                    when (gesture) {
                        DikcizGesture.SwipeUp ->
                            R.string.dikciz_settings_gesture_swipe_up
                        DikcizGesture.SwipeDown ->
                            R.string.dikciz_settings_gesture_swipe_down
                        DikcizGesture.SwipeLeft ->
                            R.string.dikciz_settings_gesture_swipe_left
                        DikcizGesture.SwipeRight ->
                            R.string.dikciz_settings_gesture_swipe_right
                        DikcizGesture.DoubleTapEmpty ->
                            R.string.dikciz_settings_gesture_double_tap
                        DikcizGesture.LongPressEmpty ->
                            R.string.dikciz_settings_gesture_long_press
                        DikcizGesture.TwoFingerSwipeUp ->
                            R.string
                                .dikciz_settings_gesture_two_finger_up
                        DikcizGesture.TwoFingerSwipeDown ->
                            R.string
                                .dikciz_settings_gesture_two_finger_down
                    },
                ),
            )
            .setItems(labels) { _, which ->
                if (which < selectable.size) {
                    val kind = selectable[which]
                    activity.updateConfiguration { config ->
                        val mappings = config.gestures.mappings
                            .toMutableMap()
                        if (kind == DikcizGestureActionKind.None &&
                            gesture != DikcizGesture.SwipeUp
                        ) {
                            mappings.remove(gesture)
                        } else {
                            mappings[gesture] = DikcizGestureMapping(
                                DikcizGestureAction(kind),
                                edgeOnly = current.edgeOnly,
                            )
                        }
                        val updated = DikcizGesturesConfiguration(
                            mappings,
                        )
                        DikcizGesturesCodec.validate(
                            updated, "settings.gestures",
                        )
                        config.copy(gestures = updated)
                    }
                    render()
                }
                // Parameterised actions (page/profile/app/DND/
                // mode) need their target or authoring switch;
                // they are set up in automation, not bypassed here.
            }
            .create()
            .also { showHostDialog(it) }
    }

    private fun showDockCountChooser() {
        val configuration = activity.homeConfiguration ?: return
        val counts = (DikcizChromeConfiguration.MINIMUM_DOCK_COUNT..
            DikcizChromeConfiguration.MAXIMUM_DOCK_COUNT).toList()
        DikcizDialogs.builder(activity)
            .setTitle(
                activity.getString(R.string.dikciz_settings_dock_count),
            )
            .setSingleChoiceItems(
                counts.map { it.toString() }.toTypedArray(),
                counts.indexOf(configuration.chrome.dockCount),
            ) { dialog, which ->
                activity.updateConfiguration { current ->
                    current.copy(
                        chrome = current.chrome.copy(
                            dockCount = counts[which],
                        ),
                    )
                }
                activity.refreshDock(userInitiated = true)
                dialog.dismiss()
                render()
            }
            .create()
            .also { showHostDialog(it) }
    }

    private fun confirmUndo() {
        val journal = DikcizUndo.attach(activity.filesDir)
        val entry = journal.entries()
            .filter {
                it.state in setOf(
                    DikcizUndoJournal.STATE_COMMITTED,
                    DikcizUndoJournal.STATE_RECOVERED,
                ) && !journal.isBarrierInvalidated(it)
            }
            .maxByOrNull { it.at }
        if (entry == null) {
            DikcizMessages.show(activity, R.string.dikciz_settings_undo_none, long = true)
            return
        }
        val dialog = DikcizDialogs.confirm(
            context = activity,
            title = activity.getString(R.string.dikciz_settings_undo),
            message = entry.summary,
            confirmLabel = activity.getString(
                R.string.dikciz_settings_undo,
            ),
            role = DikcizButtonRole.Destructive,
            onConfirm = {
                runCatching {
                    val store = activity.homeConfigStore
                    val current = store.configurationDocument(
                        activity.homeConfiguration
                            ?: error("no configuration"),
                    )
                    val revision = DikcizCanonicalJson
                        .structuralRevision(current)
                    val restore = DikcizUndoJournal.restoreDocument(
                        entry, journal.preimage(entry),
                    )
                    store.replaceConfigurationDocument(
                        restore,
                        DikcizUndoContext(
                            actorLabel = "owner:settings",
                            actorKind = "ownerUi",
                            commandType =
                                DikcizUndoCommands.TYPE_UNDO_APPLY,
                            summary = "Undo ${entry.commandType}",
                            expectedRevision = revision,
                            owner = true,
                        ),
                    )
                }.onFailure { error ->
                    DikcizMessages.show(activity, error.message ?: "Undo failed", long = true)
                }
                render()
            },
        )
        showHostDialog(dialog, DikcizButtonRole.Destructive)
    }

    private fun signingCertSha256(): String? = runCatching {
        val certBytes = if (Build.VERSION.SDK_INT >= 28) {
            val info = activity.packageManager.getPackageInfo(
                activity.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )
            info.signingInfo?.apkContentsSigners
                ?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            val info = activity.packageManager.getPackageInfo(
                activity.packageName,
                PackageManager.GET_SIGNATURES,
            )
            @Suppress("DEPRECATION")
            info.signatures?.firstOrNull()?.toByteArray()
        } ?: return null
        MessageDigest.getInstance("SHA-256")
            .digest(certBytes)
            .joinToString(":") { "%02X".format(it) }
    }.getOrNull()

    private fun copySigningCert() {
        val digest = signingCertSha256() ?: return
        val clipboard = activity.getSystemService(
            Context.CLIPBOARD_SERVICE,
        ) as ClipboardManager
        clipboard.setPrimaryClip(
            ClipData.newPlainText(
                activity.getString(
                    R.string.dikciz_settings_signing_cert,
                ),
                digest,
            ),
        )
        DikcizMessages.show(activity, R.string.dikciz_settings_signing_cert_copied)
    }

    private fun showTextDialog(titleRes: Int, body: String) {
        DikcizDialogs.builder(activity)
            .setTitle(activity.getString(titleRes))
            .setMessage(body)
            .setPositiveButton(android.R.string.ok, null)
            .create()
            .also { showHostDialog(it) }
    }

    private fun showLicenses() {
        val names = runCatching {
            activity.assets.list("licenses")?.toList().orEmpty()
        }.getOrDefault(emptyList())
        if (names.isEmpty()) {
            showTextDialog(R.string.dikciz_settings_licenses, "")
            return
        }
        DikcizDialogs.builder(activity)
            .setTitle(
                activity.getString(R.string.dikciz_settings_licenses),
            )
            .setItems(names.toTypedArray()) { _, which ->
                val text = runCatching {
                    activity.assets.open("licenses/${names[which]}")
                        .bufferedReader().readText()
                }.getOrDefault("")
                showTextDialog(
                    R.string.dikciz_settings_licenses, text,
                )
            }
            .create()
            .also { showHostDialog(it) }
    }

    private fun showCrashReport() {
        val report = latestCrashReport()
        DikcizDialogs.builder(activity)
            .setTitle(
                activity.getString(
                    R.string.dikciz_settings_crash_report,
                ),
            )
            .setMessage(report)
            .setPositiveButton(
                R.string.dikciz_settings_crash_share,
            ) { _, _ ->
                activity.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, report)
                        },
                        activity.getString(
                            R.string.dikciz_settings_crash_report,
                        ),
                    ),
                )
            }
            .setNeutralButton(
                R.string.dikciz_settings_crash_save,
            ) { _, _ ->
                pendingCrashReport = report
                activity.startActivityForResult(
                    Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "text/plain"
                        putExtra(
                            Intent.EXTRA_TITLE, "frecency-crash.txt",
                        )
                    },
                    CRASH_SAVE_REQUEST_CODE,
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
            .also { showHostDialog(it) }
    }

    private fun latestCrashReport(): String {
        val dirs = listOfNotNull(
            runCatching { activity.homeConfigStore.logDirectory }
                .getOrNull(),
            File(activity.filesDir, "logs"),
        )
        val latest = dirs.flatMap { dir ->
            dir.listFiles()
                ?.filter {
                    it.name.startsWith("crash-") &&
                        it.name.endsWith(".log")
                }
                .orEmpty()
        }.maxByOrNull { it.lastModified() }
        return if (latest == null) {
            CrashReport.build(
                BuildConfig.VERSION_NAME,
                BuildConfig.FLAVOR,
                Build.VERSION.RELEASE,
                java.time.LocalDate.now().toString(),
                null,
            )
        } else {
            CrashReport.fromCrashFile(
                runCatching { latest.readText() }
                    .getOrDefault(""),
                BuildConfig.FLAVOR,
            )
        }
    }

    /**
     * Text, hint and underline from the launcher palette: the
     * activity theme behind the field is always dark.
     */
    private fun EditText.paintFromPalette() {
        val palette = org.fossify.home.dikciz.ui.UiTheme.current
        setTextColor(palette.onSurface)
        setHintTextColor(palette.onSurfaceMuted)
        backgroundTintList =
            android.content.res.ColorStateList.valueOf(palette.outline)
    }

    private fun searchFieldView(): EditText {
        val field = EditText(activity).apply {
            hint = activity.getString(
                R.string.dikciz_settings_search_label,
            )
            contentDescription = hint
            setText(searchQuery)
            setSelection(searchQuery.length)
            minHeight = activity.densityPixels(MIN_TOUCH_DP)
            paintFromPalette()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?, start: Int, count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence?, start: Int, before: Int,
                    count: Int,
                ) = Unit

                override fun afterTextChanged(s: Editable?) {
                    val query = s?.toString().orEmpty()
                    if (query != searchQuery) {
                        searchQuery = query
                        render()
                        searchField?.requestFocus()
                        searchField?.setSelection(
                            searchField?.text?.length ?: 0,
                        )
                    }
                }
            })
        }
        searchField = field
        // B5 / §10.2.6: the search field and its results are
        // NOT semantic-registered. Registering them exposed
        // the owner's typed query in snapshot node text and
        // let setText + snapshot perform settings search
        // over MCP. Search is on-device only.
        return field
    }

    private fun indexedRows(): List<IndexedSettingsRow> =
        SettingsRegistry.rows
            .filter { it.rendered }
            .map { row ->
                IndexedSettingsRow(
                    rowId = row.id,
                    screen = row.screen,
                    title = activity.getString(row.title),
                    section = row.section?.let {
                        activity.getString(it)
                    },
                    screenTitle = activity.getString(row.screen.title),
                    keywords = SettingsKeywords.forRow(row.id),
                    guarded = row.guarded,
                )
            }

    private fun renderSearchResults(column: LinearLayout) {
        val hits = SettingsSearch.search(searchQuery, indexedRows())
        if (hits.isEmpty()) {
            column.addView(TextView(activity).apply {
                text = activity.getString(
                    R.string.dikciz_settings_search_no_results,
                )
                contentDescription = text
                setTextColor(
                    org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted,
                )
            })
            return
        }
        val indexed = indexedRows().associateBy { it.rowId }
        hits.forEach { hit ->
            val row = indexed[hit.rowId] ?: return@forEach
            val path = if (row.screen == SettingsScreenId.ROOT) {
                row.title
            } else {
                activity.getString(
                    R.string.dikciz_settings_search_path,
                    row.screenTitle,
                    row.section ?: row.title,
                )
            }
            column.addView(
                activity.createSettingsNavRow(
                    title = row.title,
                    subtitle = listOfNotNull(
                        path, row.unavailableReason,
                    ).joinToString(" — "),
                ) {
                    // A tap opens the screen and marks the row.
                    // It never switches, deletes or confirms.
                    searchQuery = ""
                    val target = SettingsRegistry.byId(hit.rowId)
                    if (target?.kind == RowKind.OPEN_SCREEN) {
                        navigateTo(target.target ?: hit.screen)
                    } else {
                        navigateTo(hit.screen)
                        focusRow(hit.rowId)
                    }
                },
                activity.panelRouteLayoutParameters(),
            )
        }
    }

    fun takePendingCrashReport(): String? =
        pendingCrashReport.also { pendingCrashReport = null }

    companion object {
        private const val MIN_TOUCH_DP = 48
        const val CRASH_SAVE_REQUEST_CODE = 0x50_3A
        private const val TITLE_TEXT_SP = 22f

        /**
         * Confirm/close rows inside a dialog: unreachable until
         * that dialog is open, today and with the host.
         */
        private val NEVER_AUTO_OPEN = setOf(
            "settings:reset-confirm",
            "settings:automation:close",
            "settings:device-access:close",
            "settings:device-access:next",
        )
    }
}

/** The activity's settings host, created on first use. */
internal fun DikcizHomeActivity.settingsHost(): FrecencySettingsHost =
    settingsHostHolder ?: FrecencySettingsHost(this).also {
        settingsHostHolder = it
    }

/** Settings entry point: host root (safe mode: reset, as before). */
internal fun DikcizHomeActivity.openSettingsHost(
    screen: SettingsScreenId = SettingsScreenId.ROOT,
    focusRowId: String? = null,
) {
    settingsHost().open(screen, focusRowId)
}

/** Policy confirmation from its notification: host + dialog. */
internal fun DikcizHomeActivity.openPolicyConfirmation(
    confirmationId: String,
) {
    val host = settingsHost()
    host.open(SettingsScreenId.POWER_AUTOMATION, "settings:policy")
    showPolicySettings(
        focusConfirmationId = confirmationId,
        settingsBack = SettingsBack.To {
            host.open(SettingsScreenId.POWER_AUTOMATION)
        },
    )
}

/**
 * APPLICATION_PREFERENCES (Android Settings) opens the host.
 * The action is consumed (B2): openSettingsFromIntent runs
 * on every onStart and onNewIntent, and an unconsumed
 * preferences intent reopened settings at root after
 * recents / lock-unlock returns and reset the screen after
 * a usage-access return entered that way.
 */
internal fun DikcizHomeActivity.openSettingsFromIntent(
    intent: android.content.Intent?,
) {
    if (intent?.action ==
        android.content.Intent.ACTION_APPLICATION_PREFERENCES
    ) {
        intent.action = null
        mainHandler.post {
            if (!isFinishing && !isDestroyed) openSettingsHost()
        }
    }
}

internal fun DikcizHomeActivity.restoreSettingsHostState(
    savedInstanceState: android.os.Bundle?,
) {
    val saved = savedInstanceState
        ?.getStringArrayList(SETTINGS_HOST_STATE_KEY)
    if (!saved.isNullOrEmpty()) {
        settingsHost().restoreState(saved)
    }
    openSettingsFromIntent(intent)
}

internal fun DikcizHomeActivity.saveSettingsHostState(
    outState: android.os.Bundle,
) {
    val saved = settingsHostHolder?.saveState().orEmpty()
    if (saved.isNotEmpty()) {
        outState.putStringArrayList(
            SETTINGS_HOST_STATE_KEY, ArrayList(saved),
        )
    }
}

private const val SETTINGS_HOST_STATE_KEY = "settingsHostScreens"

/** Crash-report save result: write only what was shown. */
internal fun DikcizHomeActivity.handleCrashSaveResult(
    resultCode: Int,
    data: android.content.Intent?,
) {
    if (resultCode != android.app.Activity.RESULT_OK) return
    val uri = data?.data ?: return
    val report = settingsHostHolder?.takePendingCrashReport()
        ?: return
    runCatching {
        contentResolver.openOutputStream(uri)?.use { out ->
            out.write(report.toByteArray(Charsets.UTF_8))
        }
    }
}
