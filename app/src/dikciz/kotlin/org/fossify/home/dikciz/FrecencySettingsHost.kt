package org.fossify.home.dikciz

import android.app.AlertDialog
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

    var isOpen: Boolean = false
        private set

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
        rootView?.visibility = View.GONE
        stack.clear()
        searchQuery = ""
        activity.clearSettingsAutomationViews()
        activity.publishAutomationUIRendered()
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
        val host = FrameLayout(activity).apply {
            setBackgroundColor(
                activity.getColor(R.color.dikciz_background),
            )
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
            setTextColor(activity.getColor(R.color.dikciz_foreground))
            textSize = TITLE_TEXT_SP
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            ViewCompat.setAccessibilityHeading(this, true)
        })
        return row
    }

    private fun introText(): TextView = TextView(activity).apply {
        text = activity.getString(R.string.dikciz_settings_power_intro)
        contentDescription = text
        setTextColor(activity.getColor(R.color.dikciz_muted_foreground))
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

        RowKind.INFO -> infoRow(row, configuration)
        else -> activity.createSettingsNavRow(
            title = rowTitle(row, configuration),
            subtitle = rowSubtitle(row, configuration),
        ) { performRow(row) }.also {
            activity.registerAutomationView(row.id, it)
        }
    }

    private fun infoRow(
        row: SettingsRow,
        configuration: HomeConfiguration,
    ): View = TextView(activity).apply {
        val value = if (row.id == "settings:item:version") {
            "${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR})"
        } else {
            ""
        }
        text = listOf(activity.getString(row.title), value)
            .filter { it.isNotEmpty() }
            .joinToString(": ")
        contentDescription = text
        setTextColor(activity.getColor(R.color.dikciz_foreground))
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
        else -> activity.getString(row.title)
    }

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
        else -> row.summary?.let { activity.getString(it) }
    }

    private fun switchChecked(
        row: SettingsRow,
        configuration: HomeConfiguration,
    ): Boolean = when (row.configKey) {
        "chrome.topSearchBar" -> configuration.chrome.topSearchBar
        "chrome.dockShowReasons" ->
            configuration.chrome.dockShowReasons
        "frecency.newInstallBoostEnabled" ->
            configuration.frecency.newInstallBoostEnabled
        "frecency.catalogAliasesEnabled" ->
            configuration.frecency.catalogAliasesEnabled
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
                else -> current
            }
        }
        if (saved) {
            when (row.configKey) {
                "chrome.topSearchBar", "chrome.dockShowReasons" ->
                    activity.refreshDock(userInitiated = true)
                "frecency.newInstallBoostEnabled" -> {
                    activity.pushDrawerSearchInputs()
                    activity.pushCategoriesSearchInputs()
                    activity.refreshDock(userInitiated = true)
                }
                "frecency.catalogAliasesEnabled" -> {
                    activity.pushDrawerSearchInputs()
                    activity.pushCategoriesSearchInputs()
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

    private fun openRowDialog(row: SettingsRow) {
        val back = backToHost()
        when (row.id) {
            "settings:item:pages", "settings:item:grid" -> focusRow(
                if (row.id.endsWith("pages")) {
                    "settings:save-pages"
                } else {
                    "settings:save-page-grid"
                },
            )
            "settings:themes" -> activity.showThemePicker(back)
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
            else -> Unit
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
                activity.getColor(R.color.dikciz_muted_foreground),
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
            }
            gridInputs[setting] = input
            column.addView(input)
            activity.registerAutomationView(
                activity.settingsGridSemanticID(setting), input,
            )
        }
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
        confirmation.show()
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
        activity.registerAutomationView(
            "settings:item:search", field,
        )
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
                    activity.getColor(R.color.dikciz_muted_foreground),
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
                }.also {
                    activity.registerAutomationView(
                        "settings:item:search-result:" +
                            hit.rowId.removePrefix("settings:"),
                        it,
                    )
                },
                activity.panelRouteLayoutParameters(),
            )
        }
    }

    companion object {
        private const val MIN_TOUCH_DP = 48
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

/** APPLICATION_PREFERENCES (Android Settings) opens the host. */
internal fun DikcizHomeActivity.openSettingsFromIntent(
    intent: android.content.Intent?,
) {
    if (intent?.action ==
        android.content.Intent.ACTION_APPLICATION_PREFERENCES
    ) {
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
