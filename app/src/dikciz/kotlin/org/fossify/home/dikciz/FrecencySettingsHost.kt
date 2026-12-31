package org.fossify.home.dikciz

import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.fossify.home.BuildConfig
import org.fossify.home.R
import org.fossify.home.dikciz.drawer.DrawerMatchHighlight
import org.fossify.home.dikciz.home.GridPreviewModel
import org.fossify.home.dikciz.home.GridPreviewView
import org.fossify.home.dikciz.home.showPageOverview
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiField
import org.fossify.home.dikciz.ui.UiFocusReturn
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiState
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.ensureTouchTarget
import org.fossify.home.dikciz.ui.overlay.UiDialog
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiEdgeInsets
import org.fossify.home.dikciz.ui.uiIconButtonDrawable
import org.fossify.home.dikciz.ui.uiRippleColor
import org.fossify.home.dikciz.ui.uiSearchFieldDrawable
import org.fossify.home.dikciz.ui.uiSectionHeading
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

/**
 * Settings host (P3a-T1, PL-7.1): one full-screen view inside the
 * home activity — no new activity, no fragments — drawing its
 * screens from [SettingsRegistry] using kit components ([UiRow],
 * [UiTypeRole.Title], [uiSectionHeading], pill search bar).
 * ST-5: [activate] navigates to a row's screen itself, then does
 * what a tap on the row does, with the same checks the tap path
 * already applied.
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
    private var shellColumn: LinearLayout? = null
    private var headerSlot: FrameLayout? = null
    private var searchSlot: FrameLayout? = null
    private var searchBox: LinearLayout? = null
    private var searchIcon: ImageView? = null
    private var searchClearButton: FrameLayout? = null
    private var searchClearIcon: ImageView? = null
    private var scrollView: ScrollView? = null
    private var content: LinearLayout? = null
    private var titleInputs = linkedMapOf<String, EditText>()
    private var gridInputs = linkedMapOf<DikcizGridSetting, EditText>()
    private var pendingRestore: List<String>? = null
    private var searchQuery: String = ""
    private var suppressSearchWatcher: Boolean = false
    private var showAllSearchResults: Boolean = false
    private var searchField: EditText? = null
    private var pendingCrashReport: String? = null
    private var lastInsets: WindowInsetsCompat? = null
    private var activeHighlightView: View? = null
    private var activeHighlightClear: Runnable? = null
    /** Focus before the page opened, and the row each page was left by. */
    private var openedFrom: View? = null
    private val returnRows = mutableMapOf<SettingsScreenId, String>()

    internal var lastHighlightedRowId: String? = null
        private set

    internal var defaultHomeCheck: () -> Boolean = ::isDefaultHomeApp

    internal val hostView: FrameLayout?
        get() = rootView

    internal val searchInputView: EditText?
        get() = searchField

    internal val searchClearView: View?
        get() = searchClearButton

    internal val scrollContainer: ScrollView?
        get() = scrollView

    internal val headerContainer: FrameLayout?
        get() = headerSlot

    var isOpen: Boolean = false
        private set

    /** Palette the page was last painted with. */
    private var paintedPalette: UiPalette? = null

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
            openedFrom = activity.overlayHostOrNull()?.returnTarget()
                ?: UiFocusReturn.current(activity.window.decorView)
            isOpen = true
            activity.syncSystemBarAppearance()
            activity.refreshSystemBackCallback()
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
        // Home lies under the page: not for TalkBack or a keyboard (PL-10.2).
        activity.overlayHostOrNull()?.cover(COVER_NAME, activity.launcherContent)
        focusRowId?.let { focusRow(it) }
        activity.publishAutomationUIRendered()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        activity.overlayHostOrNull()?.cover(COVER_NAME, null)
        returnRows.clear()
        openedFrom?.let(UiFocusReturn::to)
        openedFrom = null
        clearActiveHighlight()
        activity.syncSystemBarAppearance()
        activity.refreshSystemBackCallback()
        rootView?.visibility = View.GONE
        stack.clear()
        setSearchQuerySilently("")
        showAllSearchResults = false
        activity.clearSettingsAutomationViews()
        activity.publishAutomationUIRendered()
    }

    /** Re-render the current screen body if the host is open. */
    internal fun refreshIfOpen() {
        if (isOpen) renderBody()
    }

    /** The page outlives a light/dark switch: paint it again. */
    fun applyPalette() {
        val page = rootView ?: return
        val palette = UiTheme.current
        if (palette == paintedPalette) return
        paintedPalette = palette
        page.setBackgroundColor(palette.background)
        paintSearchChrome(palette)
        if (isOpen) render()
    }

    /** Forward system-bar / cutout / IME insets to keep content clear of bars. */
    fun applyWindowInsets(insets: WindowInsetsCompat) {
        lastInsets = insets
        val shell = shellColumn ?: return
        val scroll = scrollView ?: return
        val bars = insets.uiEdgeInsets()
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        val bottomInset = maxOf(bars.bottom, ime.bottom)
        shell.setPadding(bars.left, bars.top, bars.right, 0)
        val extraBottom = activity.uiDp(UiSize.spacingDp[4])
        scroll.setPadding(0, 0, 0, bottomInset + extraBottom)
    }

    /** Home pressed: closes dialog and host, as dialogs did. */
    fun closeFromHome() {
        if (!isOpen) return
        activity.activeDialog?.dismiss()
        close()
    }

    /** Predictive Back: shrink/fade the settings column with the finger. */
    fun setBackProgress(progress: Float) {
        if (!isOpen) return
        val target = shellColumn ?: return
        val clamped = progress.coerceIn(0f, 1f)
        if (!UiMotion.reducedMotion(activity)) {
            val scale = 1f - SETTINGS_BACK_SHRINK * clamped
            target.scaleX = scale
            target.scaleY = scale
        }
        target.alpha = 1f - SETTINGS_BACK_FADE * clamped
    }

    /** Predictive Back cancelled: restore the settings column cleanly. */
    fun cancelBackProgress() {
        val target = shellColumn ?: return
        val reduced = UiMotion.reducedMotion(activity)
        target.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(UiMotion.durationMs(UiMotion.QUICK_MS, reduced))
            .setInterpolator(UiMotion.inInterpolator)
            .start()
    }

    private fun resetBackProgress() {
        val target = shellColumn ?: return
        target.animate().cancel()
        target.scaleX = 1f
        target.scaleY = 1f
        target.alpha = 1f
    }

    /**
     * Back, in order: open dialog (handled by the dialog's own
     * cancel path before this is reached), active search query,
     * dirty page/grid input, one screen up, close the host.
     */
    fun back(): Boolean {
        if (!isOpen) return false
        resetBackProgress()
        if (activity.activeDialog?.isShowing == true) {
            activity.activeDialog?.cancel()
            return true
        }
        if (searchQuery.isNotEmpty()) {
            setSearchQuerySilently("")
            showAllSearchResults = false
            renderBody()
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
            returnRows.remove(stack.current)?.let(::focusRow)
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
        if (DikcizHomeActivity.isForceStopRealTouchSemanticId(rowId)) {
            return RowResult.NotFound
        }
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
        if (!showOwningScreen(row)) return RowResult.Navigated
        return when {
            row.kind == RowKind.INFO -> RowResult.Navigated
            !row.rendered && rowId == "settings:item:device-access" -> {
                openRowDialog(
                    SettingsRegistry.byId("settings:automation")
                        ?: return RowResult.NotFound,
                )
                RowResult.Activated
            }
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
        if (!showOwningScreen(row)) return true
        if (!row.rendered &&
            (rowId.startsWith("settings:automation:") ||
                rowId == "settings:item:device-access")
        ) {
            SettingsRegistry.byId("settings:automation")
                ?.let { openRowDialog(it) }
        }
        return true
    }

    /**
     * Opens the screen that lists [row] now. A row that needs Power mode opens the Power group, says so and returns
     * false: nothing further can be done with it.
     */
    private fun showOwningScreen(row: SettingsRow): Boolean {
        val screen = SettingsRegistry.screenOf(row, DikcizPowerMode.isOn(activity))
        navigateTo(screen ?: SettingsScreenId.POWER_AUTOMATION)
        if (screen == null) {
            DikcizMessages.show(
                activity,
                activity.getString(R.string.dikciz_power_search_needs, activity.getString(row.title)),
                long = true,
            )
        }
        return screen != null
    }

    private fun navigateTo(screen: SettingsScreenId) {
        if (stack.current == screen) {
            render()
            return
        }
        stack.clear()
        if (screen == SettingsScreenId.LEARNED ||
            screen == SettingsScreenId.RANKING ||
            screen == SettingsScreenId.APP_RULES
        ) {
            stack.open(SettingsScreenId.SEARCH_PREDICTIONS)
        }
        stack.open(screen)
        render()
    }

    private fun clearActiveHighlight() {
        val view = activeHighlightView
        val clear = activeHighlightClear
        if (view != null && clear != null) {
            view.removeCallbacks(clear)
            restoreRowBackground(view)
        }
        activeHighlightView = null
        activeHighlightClear = null
    }

    private fun restoreRowBackground(view: View) {
        val palette = UiTheme.current
        view.background = view.uiSurfaceDrawable(
            fill = Color.TRANSPARENT,
            cornerDp = UiSize.CORNER_CARD_DP,
            ripple = uiRippleColor(palette.accent),
        )
    }

    private fun focusRow(rowId: String) {
        val view = activity.automationViews[rowId] ?: return
        view.post {
            UiFocusReturn.to(view)
            view.requestRectangleOnScreen(
                android.graphics.Rect(0, 0, view.width, view.height),
                true,
            )
        }
    }

    private fun highlightRow(rowId: String) {
        val view = activity.automationViews[rowId] ?: return
        clearActiveHighlight()
        lastHighlightedRowId = rowId
        val palette = UiTheme.current
        view.background = view.uiSurfaceDrawable(
            fill = palette.accentContainer,
            cornerDp = UiSize.CORNER_CARD_DP,
            ripple = uiRippleColor(palette.accent),
        )
        val clear = Runnable {
            restoreRowBackground(view)
            if (activeHighlightView === view) {
                activeHighlightView = null
                activeHighlightClear = null
            }
        }
        activeHighlightView = view
        activeHighlightClear = clear
        view.postDelayed(clear, HIGHLIGHT_DURATION_MS)
    }

    private fun ensureView() {
        if (rootView != null) return
        val palette = UiTheme.current
        paintedPalette = palette
        val host = FrameLayout(activity).apply {
            setBackgroundColor(palette.background)
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            // Takes taps from Home below; its texts stay TalkBack's (PL-10.2).
            DikcizAccessibilityActions.quiet(this)
        }
        // Constrained column up to 640dp centered on wide screens (plan 1.4).
        val maxColPx = activity.uiDp(UiSize.SETTINGS_COLUMN_MAX_WIDTH_DP)
        val shell = object : LinearLayout(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val availW = MeasureSpec.getSize(widthMeasureSpec)
                val mode = MeasureSpec.getMode(widthMeasureSpec)
                val constrained = if (mode != MeasureSpec.UNSPECIFIED && availW > maxColPx) {
                    MeasureSpec.makeMeasureSpec(maxColPx, MeasureSpec.EXACTLY)
                } else {
                    widthMeasureSpec
                }
                super.onMeasure(constrained, heightMeasureSpec)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
        }

        val header = FrameLayout(activity)
        val searchContainer = FrameLayout(activity).apply {
            val hPad = activity.uiDp(UiSize.SCREEN_MARGIN_DP)
            val vPad = activity.uiDp(UiSize.spacingDp[1])
            setPadding(hPad, vPad, hPad, vPad)
        }
        searchContainer.addView(
            buildPersistentSearchBar(palette),
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scroller = ScrollView(activity).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(0, 0, 0, activity.uiDp(UiSize.spacingDp[4]))
            addView(
                column,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        shell.addView(
            header,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        shell.addView(
            searchContainer,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        shell.addView(
            scroller,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ),
        )

        host.addView(
            shell,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER_HORIZONTAL,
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
        shellColumn = shell
        headerSlot = header
        searchSlot = searchContainer
        scrollView = scroller
        content = column
        val initialInsets = lastInsets ?: ViewCompat.getRootWindowInsets(parent)
        if (initialInsets != null) {
            applyWindowInsets(initialInsets)
        }
    }

    /**
     * Persistent kit pill search bar (PL-7.1): constructed ONCE and
     * never rebuilt while typing, so field identity, focus, IME
     * session and cursor stay untouched.
     *
     * B5 / §10.2.6: NOT semantic-registered (on-device only).
     */
    private fun buildPersistentSearchBar(palette: UiPalette): View {
        val leadingIcon = UiIcon.Search.imageView(
            activity,
            tint = palette.onSurfaceMuted,
            sizeDp = SEARCH_ICON_DP,
        )
        searchIcon = leadingIcon

        val field = EditText(activity).apply {
            hint = activity.getString(R.string.dikciz_settings_search_label)
            contentDescription = hint
            applyUiType(UiTypeRole.Row, color = palette.onSurface)
            setHintTextColor(palette.onSurfaceMuted)
            background = null
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            gravity = Gravity.CENTER_VERTICAL
            // Beside its icon when mirrored, not at the far edge.
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            setPadding(0, 0, 0, 0)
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
                    if (suppressSearchWatcher) return
                    val query = s?.toString().orEmpty()
                    if (query != searchQuery) {
                        searchQuery = query
                        showAllSearchResults = false
                        updateClearButtonVisibility()
                        renderBody()
                    }
                }
            })
        }
        searchField = field

        val clearGlyph = UiIcon.Close.imageView(
            activity,
            tint = palette.onSurfaceMuted,
            sizeDp = SEARCH_ICON_DP,
        )
        searchClearIcon = clearGlyph
        val clearBtn = FrameLayout(activity).apply {
            isClickable = true
            isFocusable = true
            ensureTouchTarget()
            background = uiIconButtonDrawable()
            contentDescription = activity.getString(
                R.string.dikciz_settings_search_clear,
            )
            visibility = View.GONE
            addView(
                clearGlyph,
                FrameLayout.LayoutParams(
                    uiDp(SEARCH_ICON_DP),
                    uiDp(SEARCH_ICON_DP),
                    Gravity.CENTER,
                ),
            )
            setOnClickListener {
                field.setText("")
                field.requestFocus()
            }
        }
        searchClearButton = clearBtn

        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            background = uiSearchFieldDrawable(fill = palette.surface)
            val startPad = uiDp(SEARCH_START_PADDING_DP)
            val endPad = uiDp(UiSize.spacingDp[0])
            setPaddingRelative(startPad, 0, endPad, 0)
            addView(
                leadingIcon,
                LinearLayout.LayoutParams(
                    uiDp(SEARCH_ICON_DP),
                    uiDp(SEARCH_ICON_DP),
                ).apply { marginEnd = uiDp(UiSize.spacingDp[2]) },
            )
            addView(
                field,
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ),
            )
            val touchPx = uiDp(UiSize.TOUCH_TARGET_DP)
            addView(
                clearBtn,
                LinearLayout.LayoutParams(touchPx, touchPx),
            )
        }
        searchBox = box
        return box
    }

    private fun paintSearchChrome(palette: UiPalette) {
        searchBox?.background = searchBox?.uiSearchFieldDrawable(fill = palette.surface)
        searchIcon?.imageTintList =
            android.content.res.ColorStateList.valueOf(palette.onSurfaceMuted)
        searchClearIcon?.imageTintList =
            android.content.res.ColorStateList.valueOf(palette.onSurfaceMuted)
        searchClearButton?.background = searchClearButton?.uiIconButtonDrawable()
        searchField?.apply {
            applyUiType(UiTypeRole.Row, color = palette.onSurface)
            setHintTextColor(palette.onSurfaceMuted)
        }
    }

    /** The typing is over: the keyboard would cover the row it opens. */
    private fun dismissSearchKeyboard() {
        val field = searchField ?: return
        activity.getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(field.windowToken, 0)
        field.clearFocus()
    }

    private fun setSearchQuerySilently(value: String) {
        searchQuery = value
        val field = searchField
        if (field != null && field.text?.toString() != value) {
            suppressSearchWatcher = true
            field.setText(value)
            field.setSelection(value.length)
            suppressSearchWatcher = false
        }
        updateClearButtonVisibility()
    }

    private fun updateClearButtonVisibility() {
        searchClearButton?.visibility =
            if (searchQuery.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun render() {
        val headerHost = headerSlot ?: return
        val searchHost = searchSlot ?: return
        val screen = stack.current
        headerHost.removeAllViews()
        headerHost.addView(
            header(screen),
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        searchHost.visibility =
            if (screen == SettingsScreenId.ROOT) View.VISIBLE else View.GONE
        updateClearButtonVisibility()
        scrollView?.scrollTo(0, 0)
        renderBody()
    }

    /**
     * Rebuilds ONLY the scrollable body below the persistent header and
     * search bar. Never touches [searchField].
     */
    private fun renderBody() {
        val column = content ?: return
        val configuration = activity.homeConfiguration ?: return
        clearActiveHighlight()
        column.removeAllViews()
        titleInputs = linkedMapOf()
        gridInputs = linkedMapOf()
        activity.clearSettingsAutomationViews()
        // Keep subscreen back button registered after clear.
        headerSlot?.findViewWithTag<View>(TAG_BACK_BUTTON)?.let { backBtn ->
            activity.registerAutomationView("settings:item:back", backBtn)
        }
        val screen = stack.current
        if (screen == SettingsScreenId.ROOT && searchQuery.isNotBlank()) {
            renderSearchResults(column)
            activity.publishAutomationUIRendered()
            return
        }
        if (screen == SettingsScreenId.ROOT && !defaultHomeCheck()) {
            column.addView(defaultHomeCard())
        }
        val powerOn = DikcizPowerMode.isOn(activity)
        if (screen == SettingsScreenId.POWER_AUTOMATION && powerOn) {
            column.addView(introText())
        }
        if (screen == SettingsScreenId.BACKUP) {
            backupAgeLine()?.let(column::addView)
        }
        if (screen == SettingsScreenId.LEARNED) {
            renderLearnedSection(column, configuration)
            activity.publishAutomationUIRendered()
            return
        }
        var lastSection: Int? = null
        SettingsRegistry.of(screen, powerOn)
            .filter { it.rendered }
            .forEach { row ->
                // A row moved out of the Power group does not bring its "Automation" heading along.
                val moved = row.screen != screen && row.section == R.string.dikciz_settings_section_automation
                if (!moved && row.section != null && row.section != lastSection) {
                    lastSection = row.section
                    column.addView(
                        uiSectionHeading(
                            activity,
                            activity.getString(row.section),
                        ).apply {
                            ViewCompat.setAccessibilityHeading(this, true)
                        },
                    )
                }
                column.addView(rowView(row, configuration))
            }
        if (screen == SettingsScreenId.HOME_GRID) {
            renderHomeGridSection(column, configuration)
        }
        if (screen == SettingsScreenId.POWER_AUTOMATION && !powerOn) {
            column.addView(bodyText(activity.getString(R.string.dikciz_power_mode_off_explanation)))
        }
        activity.publishAutomationUIRendered()
    }

    private fun header(screen: SettingsScreenId): View {
        val palette = UiTheme.current
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val vPad = activity.uiDp(UiSize.spacingDp[2])
        if (screen != SettingsScreenId.ROOT) {
            // N5: 4dp start padding + 48dp back target + 4dp gap = 56dp title start,
            // placing the 24dp back arrow at 16..40dp aligned with row icons.
            val alignPad = activity.uiDp(UiSize.spacingDp[0])
            row.setPaddingRelative(
                alignPad,
                vPad,
                activity.uiDp(UiSize.SCREEN_MARGIN_DP),
                vPad,
            )
            val backButton = FrameLayout(activity).apply {
                tag = TAG_BACK_BUTTON
                isClickable = true
                isFocusable = true
                ensureTouchTarget()
                background = uiIconButtonDrawable()
                contentDescription = activity.getString(
                    R.string.dikciz_settings_back,
                )
                addView(
                    UiIcon.ArrowBack.imageView(
                        activity,
                        tint = palette.onSurface,
                    ),
                    FrameLayout.LayoutParams(
                        uiDp(UiSize.LINE_ICON_DP),
                        uiDp(UiSize.LINE_ICON_DP),
                        Gravity.CENTER,
                    ),
                )
                setOnClickListener { back() }
                activity.registerAutomationView(
                    "settings:item:back", this,
                )
            }
            val touchPx = activity.uiDp(UiSize.TOUCH_TARGET_DP)
            row.addView(backButton, LinearLayout.LayoutParams(touchPx, touchPx))
            row.addView(
                TextView(activity).apply {
                    text = activity.getString(screen.title)
                    contentDescription = text
                    applyUiType(UiTypeRole.Title, color = palette.onSurface)
                    maxLines = Int.MAX_VALUE
                    ellipsize = null
                    ViewCompat.setAccessibilityHeading(this, true)
                },
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ).apply { marginStart = alignPad },
            )
        } else {
            val hPad = activity.uiDp(UiSize.SCREEN_MARGIN_DP)
            row.setPaddingRelative(
                hPad,
                vPad,
                activity.uiDp(UiSize.spacingDp[0]),
                vPad,
            )
            row.addView(
                TextView(activity).apply {
                    text = activity.getString(screen.title)
                    contentDescription = text
                    applyUiType(UiTypeRole.Title, color = palette.onSurface)
                    maxLines = Int.MAX_VALUE
                    ellipsize = null
                    ViewCompat.setAccessibilityHeading(this, true)
                },
                LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f,
                ),
            )
            val touchPx = activity.uiDp(UiSize.TOUCH_TARGET_DP)
            val closeButton = FrameLayout(activity).apply {
                isClickable = true
                isFocusable = true
                ensureTouchTarget()
                background = uiIconButtonDrawable()
                contentDescription = activity.getString(
                    R.string.dikciz_settings_close,
                )
                addView(
                    UiIcon.Close.imageView(
                        activity,
                        tint = palette.onSurface,
                    ),
                    FrameLayout.LayoutParams(
                        uiDp(UiSize.LINE_ICON_DP),
                        uiDp(UiSize.LINE_ICON_DP),
                        Gravity.CENTER,
                    ),
                )
                setOnClickListener { close() }
            }
            row.addView(closeButton, LinearLayout.LayoutParams(touchPx, touchPx))
        }
        return row
    }

    private fun defaultHomeCard(): View {
        val palette = UiTheme.current
        val margin = activity.uiDp(UiSize.SCREEN_MARGIN_DP)
        val wrapper = FrameLayout(activity).apply {
            setPadding(
                margin,
                activity.uiDp(UiSize.spacingDp[1]),
                margin,
                activity.uiDp(UiSize.spacingDp[2]),
            )
        }
        val card = UiRow(activity).configure(
            title = activity.getString(R.string.dikciz_settings_make_home_title),
            subtitle = activity.getString(R.string.dikciz_settings_make_home_subtitle),
            icon = UiIcon.Home,
            trailing = UiRowTrailing.OutsideArrow,
            onClick = {
                runCatching {
                    activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
                }
            },
        ).apply {
            background = uiSurfaceDrawable(
                fill = palette.accentContainer,
                cornerDp = UiSize.CORNER_CARD_DP,
                ripple = uiRippleColor(palette.accent),
            )
        }
        wrapper.addView(
            card,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        return wrapper
    }

    private fun isDefaultHomeApp(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = activity.getSystemService(RoleManager::class.java)
                ?: return false
            return roles.isRoleHeld(RoleManager.ROLE_HOME)
        }
        val home = activity.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY,
        )
        return home?.activityInfo?.packageName == activity.packageName
    }

    private fun introText(): TextView = bodyText(activity.getString(R.string.dikciz_settings_power_intro))

    /** PL-8 8.5: said here once a backup is a month old. No notification. */
    private fun backupAgeLine(): TextView? {
        val days = DikcizBackupIndex.daysSinceLastBackup(
            activity.filesDir,
            runCatching { DikcizBackups.archiveDirectory(activity.applicationContext) }.getOrNull(),
            System.currentTimeMillis(),
        )?.takeIf { it >= DikcizBackupIndex.REMINDER_AFTER_DAYS } ?: return null
        val count = days.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return bodyText(activity.resources.getQuantityString(R.plurals.dikciz_backups_last, count, count))
    }

    private fun bodyText(sentence: CharSequence): TextView = TextView(activity).apply {
        text = sentence
        contentDescription = text
        applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
        maxLines = Int.MAX_VALUE
        ellipsize = null
        val hPad = uiDp(UiSize.SCREEN_MARGIN_DP)
        val vPad = uiDp(UiSize.spacingDp[1])
        setPadding(hPad, vPad, hPad, vPad)
    }

    private fun rowView(
        row: SettingsRow,
        configuration: HomeConfiguration,
    ): View = when (row.kind) {
        RowKind.SWITCH -> if (row.id == SettingsRegistry.POWER_MODE_ROW) {
            powerModeRow(row)
        } else if (row.id == NOTIFICATION_DOTS_ROW) {
            activity.notificationDotsRow(row, switchChecked(row, configuration), { setSwitch(row, it) }, ::render)
        } else {
            lateinit var switchRow: UiRow
            switchRow = UiRow(activity).configure(
                title = activity.getString(row.title),
                subtitle = row.summary?.let { activity.getString(it) },
                trailing = UiRowTrailing.Switch,
                switchChecked = switchChecked(row, configuration),
                onSwitchChanged = { enabled ->
                    if (!setSwitch(row, enabled)) {
                        switchRow.switchChecked = !enabled
                        DikcizMessages.show(
                            activity,
                            R.string.dikciz_settings_switch_failed,
                        )
                    }
                },
            )
            activity.registerAutomationView(row.id, switchRow)
            switchRow
        }

        RowKind.INFO -> infoRow(row)

        else -> {
            val trailing = rowTrailing(row)
            UiRow(activity).configure(
                title = rowTitle(row, configuration),
                subtitle = rowSubtitle(row, configuration),
                icon = groupIconFor(row),
                trailing = trailing,
                value = if (trailing == UiRowTrailing.Value) {
                    rowValue(row, configuration)
                } else {
                    null
                },
                destructive = row.id in DESTRUCTIVE_ROW_IDS,
                onClick = { performRow(row) },
            ).also {
                activity.registerAutomationView(row.id, it)
            }
        }
    }

    /** The switch only shows the recorded value; changing it goes through a sheet that says what happens. */
    private fun powerModeRow(row: SettingsRow): View {
        val on = DikcizPowerMode.isOn(activity)
        lateinit var switchRow: UiRow
        switchRow = UiRow(activity).configure(
            title = activity.getString(row.title),
            subtitle = activity.getString(
                if (on) R.string.dikciz_power_mode_on_subtitle else R.string.dikciz_power_mode_off_subtitle,
            ),
            trailing = UiRowTrailing.Switch,
            switchChecked = on,
            onSwitchChanged = { enabled ->
                switchRow.switchChecked = !enabled
                activity.confirmPowerMode(enabled) { render() }
            },
        )
        activity.registerAutomationView(row.id, switchRow)
        return switchRow
    }

    private fun groupIconFor(row: SettingsRow): UiIcon? =
        if (row.screen == SettingsScreenId.ROOT) {
            when (row.target) {
                SettingsScreenId.HOME_GRID -> UiIcon.Home
                SettingsScreenId.SEARCH_PREDICTIONS -> UiIcon.Search
                SettingsScreenId.APPEARANCE -> UiIcon.Palette
                SettingsScreenId.GESTURES_DOCK -> UiIcon.ViewList
                SettingsScreenId.APPS -> UiIcon.Apps
                SettingsScreenId.BACKUP -> UiIcon.SettingsBackupRestore
                SettingsScreenId.POWER_AUTOMATION -> UiIcon.Tune
                SettingsScreenId.ABOUT -> UiIcon.Info
                else -> null
            }
        } else {
            null
        }

    /**
     * Five fixed right ends (§1.7):
     * - Arrow: opens a screen inside Frecency
     * - Switch: toggles (handled above)
     * - Value: opens a choice
     * - OutsideArrow: leaves Frecency (Android settings / wallpaper)
     * - Nothing: acts at once (copy, undo, restart, reset, info)
     */
    private fun rowTrailing(row: SettingsRow): UiRowTrailing = when {
        row.kind == RowKind.OPEN_SCREEN -> UiRowTrailing.Arrow
        row.id in OUTSIDE_ARROW_ROW_IDS -> UiRowTrailing.OutsideArrow
        row.id in IMMEDIATE_ACTION_ROW_IDS -> UiRowTrailing.Nothing
        row.id in VALUE_CHOICE_ROW_IDS || gestureFor(row.id) != null ->
            UiRowTrailing.Value
        else -> UiRowTrailing.Arrow
    }

    private fun infoRow(row: SettingsRow): View {
        val subtitle = when (row.id) {
            "settings:item:version" ->
                "${BuildConfig.VERSION_NAME} (${BuildConfig.FLAVOR})"
            else -> row.summary?.let { activity.getString(it) }
        }
        return UiRow(activity).configure(
            title = activity.getString(row.title),
            subtitle = subtitle,
            trailing = UiRowTrailing.Nothing,
            readOnly = true,
        ).apply {
            activity.registerAutomationView(row.id, this)
        }
    }

    private fun rowTitle(
        row: SettingsRow,
        configuration: HomeConfiguration,
    ): String = when (row.id) {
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

    private fun rowValue(
        row: SettingsRow,
        configuration: HomeConfiguration,
    ): String? = when (row.id) {
        "settings:item:background-fit" -> configuration.launcherBackground
            ?.takeIf { it.wallpaper != null }
            ?.let { activity.backgroundFitLabel(it.fit) }
        "settings:item:background-dim" -> configuration.launcherBackground
            ?.takeIf { it.wallpaper != null }
            ?.let { activity.backgroundDimLabel(it.dim) }
        "settings:item:grid" -> activity.getString(
            R.string.dikciz_settings_row_grid_value,
            configuration.nativeGrid.columns,
            configuration.nativeGrid.rows,
        )
        "settings:item:lock-layout" -> activity.getString(
            if (configuration.selectedPage()?.locked == true) {
                R.string.dikciz_settings_lock_layout_locked
            } else {
                R.string.dikciz_settings_lock_layout_unlocked
            },
        )
        "settings:themes" -> activity.themeSelectionDescription(configuration)
        "settings:item:appearance-mode" -> activity.getString(
            when (
                UiTheme.markedMode(
                    mode = configuration.appearance.mode,
                    dark = UiTheme.current.dark,
                )
            ) {
                org.fossify.home.dikciz.ui.UiMode.Light ->
                    R.string.dikciz_settings_appearance_mode_light
                org.fossify.home.dikciz.ui.UiMode.Dark ->
                    R.string.dikciz_settings_appearance_mode_dark
                org.fossify.home.dikciz.ui.UiMode.System ->
                    R.string.dikciz_settings_appearance_mode_system
            },
        )
        "settings:item:icon-size" -> activity.getString(
            when (configuration.appearance.iconSize) {
                IconSize.Small -> R.string.dikciz_settings_icon_size_small
                IconSize.Standard -> R.string.dikciz_settings_icon_size_standard
                IconSize.Large -> R.string.dikciz_settings_icon_size_large
            },
        )
        "settings:item:icon-shape" -> activity.getString(
            when (configuration.appearance.iconShape) {
                IconShape.System -> R.string.dikciz_settings_icon_shape_system
                IconShape.Circle -> R.string.dikciz_settings_icon_shape_circle
                IconShape.RoundedSquare -> R.string.dikciz_settings_icon_shape_rounded
                IconShape.Square -> R.string.dikciz_settings_icon_shape_square
            },
        )
        "settings:item:label-lines" -> activity.getString(
            if (configuration.appearance.labelLines == 1) {
                R.string.dikciz_settings_label_lines_one
            } else {
                R.string.dikciz_settings_label_lines_two
            },
        )
        "settings:dock-mode" -> activity.getString(
            activity.dockModeLabelResourceID(
                DikcizProfiles.effectiveChrome(configuration).dockMode,
            ),
        )
        "settings:home-return" -> activity.homeReturnModeLabel(
            DikcizHomeReturnPageMode.fromRememberLastPage(
                configuration.chrome.rememberLastPage,
            ),
            configuration,
        )
        "settings:item:dock-count" -> configuration.chrome.dockCount.toString()
        "settings:item:dock-height" -> activity.getString(
            R.string.dikciz_settings_dock_height_value,
            configuration.chrome.dockHeightDp,
        )
        "settings:item:shortcut-row" -> activity.getString(
            R.string.dikciz_settings_shortcut_row_count,
            configuration.chrome.chromeShortcuts.size,
        )
        "settings:item:search-providers" -> activity.getString(
            R.string.dikciz_settings_search_providers_count,
            configuration.searchProviders.providers.count { it.enabled },
        )
        "settings:item:categories" -> activity.getString(
            R.string.dikciz_settings_categories_count,
            DikcizCategories.effective(configuration).size,
        )
        "settings:item:category-taxonomy" ->
            configuration.drawerOrganization.taxonomyAxis
                ?.let { DikcizTaxonomyChoices.title(activity, it) }
                ?: activity.getString(R.string.dikciz_settings_taxonomy_not_chosen)
        "settings:item:app-names" -> activity.getString(
            R.string.dikciz_settings_app_names_count,
            configuration.appNames.size,
        )
        "settings:item:profiles" ->
            DikcizProfiles.activeProfile(configuration).title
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
        "settings:item:drawer-browse-mode" -> activity.getString(
            when (configuration.categoryOrganization.effectiveDrawerBrowseMode) {
                DrawerBrowseMode.Alphabetical ->
                    R.string.dikciz_settings_drawer_browse_mode_alphabetical
                DrawerBrowseMode.Grouped ->
                    R.string.dikciz_settings_drawer_browse_mode_grouped
            },
        )
        "settings:item:drawer-category-presentation" ->
            activity.getString(
                when (
                    configuration.drawerOrganization
                        .effectiveCategoryPresentation
                ) {
                    DrawerCategoryPresentation.Sections ->
                        R.string
                            .dikciz_settings_drawer_presentation_sections
                    DrawerCategoryPresentation.Items ->
                        R.string.dikciz_settings_drawer_presentation_items
                },
            )
        "settings:item:drawer-section-collapse" -> activity.getString(
            when (
                configuration.drawerOrganization
                    .effectiveSectionCollapseMode
            ) {
                DrawerSectionCollapseMode.Remember ->
                    R.string.dikciz_settings_drawer_collapse_remember
                DrawerSectionCollapseMode.OneRow ->
                    R.string.dikciz_settings_drawer_collapse_one_row
                DrawerSectionCollapseMode.Collapsed ->
                    R.string.dikciz_settings_drawer_collapse_collapsed
            },
        )
        "settings:item:drawer-app-sort" -> activity.getString(
            when (
                configuration.drawerOrganization
                    .effectiveWithinCategorySort
            ) {
                DrawerAppSortMode.Smart ->
                    R.string.dikciz_drawer_sort_smart
                DrawerAppSortMode.Alphabetical ->
                    R.string.dikciz_drawer_sort_alphabetical
                DrawerAppSortMode.Recent ->
                    R.string.dikciz_drawer_sort_recent
                DrawerAppSortMode.Installed ->
                    R.string.dikciz_drawer_sort_installed
            },
        )
        "settings:item:drawer-category-order" -> activity.getString(
            when (
                configuration.drawerOrganization.effectiveCategoryOrder
            ) {
                DrawerCategoryOrderMode.Smart ->
                    R.string.dikciz_drawer_sort_smart
                DrawerCategoryOrderMode.Custom ->
                    R.string.dikciz_drawer_order_custom
                DrawerCategoryOrderMode.Alphabetical ->
                    R.string.dikciz_drawer_sort_alphabetical
                DrawerCategoryOrderMode.Count ->
                    R.string.dikciz_drawer_order_count
            },
        )
        "settings:item:drawer-gesture-filter" -> activity.getString(
            when (
                configuration.drawerOrganization
                    .effectiveGestureFilterMode
            ) {
                DrawerGestureFilterMode.Filter ->
                    R.string.dikciz_settings_drawer_gesture_filter_filter
                DrawerGestureFilterMode.Jump ->
                    R.string.dikciz_settings_drawer_gesture_filter_jump
            },
        )
        "settings:item:drawer-back-behavior" -> activity.getString(
            when (
                configuration.drawerNavigation.effectiveBackBehavior
            ) {
                org.fossify.home.dikciz.drawer.DrawerBackMode.OnePress ->
                    R.string
                        .dikciz_settings_drawer_back_behavior_one_press
                org.fossify.home.dikciz.drawer.DrawerBackMode.Layered ->
                    R.string
                        .dikciz_settings_drawer_back_behavior_layered
            },
        )
        "settings:item:ranking-preset" ->
            DikcizRankingSettings.presetLabel(activity, configuration.frecency.preset)
        "settings:item:ranking-weight-launch" ->
            DikcizRankingSettings.formatNumber(configuration.frecency.weights.frequency)
        "settings:item:ranking-weight-foreground" ->
            DikcizRankingSettings.formatNumber(configuration.frecency.weights.foreground)
        "settings:item:ranking-weight-recency" ->
            DikcizRankingSettings.formatNumber(configuration.frecency.weights.recency)
        "settings:item:ranking-weight-search" ->
            DikcizRankingSettings.formatNumber(configuration.frecency.weights.search)
        "settings:item:ranking-weight-notification" ->
            DikcizRankingSettings.formatNumber(configuration.frecency.weights.notification)
        "settings:item:ranking-weight-burst" ->
            DikcizRankingSettings.formatNumber(configuration.frecency.weights.burst)
        "settings:item:ranking-half-life" -> activity.getString(
            R.string.dikciz_settings_ranking_days_value,
            DikcizRankingSettings.formatNumber(configuration.frecency.halfLifeDays),
        )
        "settings:item:ranking-window" -> activity.getString(
            R.string.dikciz_settings_ranking_days_value,
            configuration.frecency.windowDays.toString(),
        )
        "settings:item:ranking-hysteresis" -> {
            val explicit = configuration.frecency.hysteresisMargin
            if (explicit != null) {
                DikcizRankingSettings.formatNumber(explicit)
            } else {
                activity.getString(
                    R.string.dikciz_settings_ranking_preset_value,
                    DikcizRankingSettings.formatNumber(
                        configuration.frecency.preset.hysteresisMargin,
                    ),
                )
            }
        }
        "settings:item:ranking-churn" -> {
            val explicit = configuration.frecency.churnBudgetPerDay
            if (explicit != null) {
                explicit.toString()
            } else {
                activity.getString(
                    R.string.dikciz_settings_ranking_preset_value,
                    configuration.frecency.preset.churnBudgetPerDay.toString(),
                )
            }
        }
        "settings:item:ranking-freeze-start" ->
            configuration.frecency.freezeStartedAtEpochMilliseconds
                ?.let(DikcizRankingSettings::formatTimestamp)
                ?: activity.getString(R.string.dikciz_settings_ranking_off)
        "settings:item:ranking-freeze-end" ->
            configuration.frecency.freezeUntilEpochMilliseconds
                ?.let(DikcizRankingSettings::formatTimestamp)
                ?: activity.getString(R.string.dikciz_settings_ranking_off)
        "settings:item:ranking-freeze-label" ->
            configuration.frecency.freezeLabel
                ?: activity.getString(R.string.dikciz_settings_ranking_none)
        "settings:item:app-rules-apps" ->
            DikcizAppRulesSettings.visibleCount(configuration.frecency, AppRuleSection.All)
                .toString()
        "settings:item:app-rules-temp-pins" ->
            DikcizAppRulesSettings.visibleCount(configuration.frecency, AppRuleSection.TempPins)
                .toString()
        "settings:item:app-rules-boosts" ->
            DikcizAppRulesSettings.visibleCount(configuration.frecency, AppRuleSection.Boosts)
                .toString()
        "settings:item:app-rules-exclusions" ->
            DikcizAppRulesSettings.visibleCount(configuration.frecency, AppRuleSection.Exclusions)
                .toString()
        "settings:item:app-rules-aliases" ->
            DikcizAppRulesSettings.visibleCount(configuration.frecency, AppRuleSection.Aliases)
                .toString()
        "settings:item:app-rules-tags" ->
            DikcizAppRulesSettings.visibleCount(configuration.frecency, AppRuleSection.Tags)
                .toString()
        "settings:item:app-rules-notes" ->
            DikcizAppRulesSettings.visibleCount(configuration.frecency, AppRuleSection.Notes)
                .toString()
        "settings:item:app-rules-smart-groups" ->
            configuration.frecency.smartGroups.size.toString()
        "settings:item:app-rules-saved-searches" ->
            configuration.frecency.savedSearches.size.toString()
        else -> gestureFor(row.id)?.let { gesture ->
            gestureTargetLabel(
                configuration.gestures.mapping(gesture).action,
                configuration,
            )
        }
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

    private fun gestureActionLabel(kind: DikcizGestureActionKind): String {
        val label = activity.getString(gestureActionName(kind))
        val screen = kind.systemAction ?: return label
        return if (DikcizSystemActions.lacksAccessibility(activity, screen)) {
            activity.getString(R.string.dikciz_settings_gesture_needs_accessibility, label)
        } else {
            label
        }
    }

    private fun gestureActionName(kind: DikcizGestureActionKind): Int =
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
            DikcizGestureActionKind.Notifications ->
                R.string.dikciz_settings_gesture_action_notifications
            DikcizGestureActionKind.QuickSettings ->
                R.string.dikciz_settings_gesture_action_quick_settings
            DikcizGestureActionKind.RecentApps ->
                R.string.dikciz_settings_gesture_action_recents
            DikcizGestureActionKind.LockScreen ->
                R.string.dikciz_settings_gesture_action_lock
            DikcizGestureActionKind.HomeMenu ->
                R.string.dikciz_settings_gesture_action_home_menu
        }

    private fun gestureTargetLabel(
        action: DikcizGestureAction,
        configuration: HomeConfiguration,
    ): String {
        val base = gestureActionLabel(action.kind)
        return when (action.kind) {
            DikcizGestureActionKind.SelectPage -> {
                val pageTitle = action.pageId?.let { id ->
                    configuration.pages.firstOrNull { it.id == id }?.title
                }
                if (pageTitle.isNullOrBlank()) base else "$base: $pageTitle"
            }
            DikcizGestureActionKind.LaunchApp -> {
                val pkg = action.component?.substringBefore('/')
                if (pkg.isNullOrBlank()) base else "$base: ${appLabel(pkg)}"
            }
            DikcizGestureActionKind.SwitchProfile -> {
                val profileTitle = action.profileId?.let { id ->
                    configuration.profiles.profiles
                        .firstOrNull { it.id == id }?.title ?: id
                }
                if (profileTitle.isNullOrBlank()) base else "$base: $profileTitle"
            }
            DikcizGestureActionKind.ActivateContextMode -> {
                val modeId = action.modeId
                if (modeId.isNullOrBlank()) base else "$base: $modeId"
            }
            else -> base
        }
    }

    private fun rowSubtitle(
        row: SettingsRow,
        configuration: HomeConfiguration,
    ): String? = when (row.id) {
        SettingsScreenId.POWER_AUTOMATION.semanticID -> activity.getString(
            if (DikcizPowerMode.isOn(activity)) {
                R.string.dikciz_settings_screen_power_subtitle
            } else {
                R.string.dikciz_power_mode_off_subtitle
            },
        )
        "settings:item:wallpaper" -> activity.getString(
            if (configuration.launcherBackground == null) {
                R.string.dikciz_settings_wallpaper_subtitle
            } else {
                R.string.dikciz_settings_wallpaper_hidden
            },
        )
        "settings:item:background-fit", "settings:item:background-dim" -> activity.getString(
            if (configuration.ownPicture == null) {
                R.string.dikciz_settings_background_no_picture
            } else if (row.id == "settings:item:background-fit") {
                R.string.dikciz_settings_background_fit_subtitle
            } else {
                R.string.dikciz_settings_background_dim_subtitle
            },
        )
        "settings:dock-mode" ->
            DikcizProfiles.activeDockModeOverride(configuration)
                ?.let { override ->
                    activity.getString(
                        R.string.dikciz_settings_dock_mode_profile_override,
                        override.title,
                    )
                } ?: row.summary?.let { activity.getString(it) }
        "settings:item:dock-count" -> {
            val base = activity.getString(
                R.string.dikciz_settings_dock_count_subtitle,
                configuration.chrome.dockCount,
            )
            val fitCount = activity.taskbarFitCount()
            val note = activity.dockCountFitNote(
                configuration.chrome.dockCount,
                fitCount,
            )
            if (note != null) "$base · $note" else base
        }
        "settings:item:usage-access" -> activity.getString(
            if (activity.usageAccessGranted()) {
                R.string.dikciz_settings_usage_access_granted
            } else {
                R.string.dikciz_settings_usage_access_off
            },
        )
        else -> row.summary?.let { activity.getString(it) }
    }

    private fun switchChecked(
        row: SettingsRow,
        configuration: HomeConfiguration,
    ): Boolean = when (row.configKey) {
        "chrome.notificationDots" -> configuration.chrome.notificationDots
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
        "drawerOrganization.autoCategorizeNewApps" ->
            configuration.drawerOrganization.effectiveAutoCategorizeNewApps
        "knownApps.autoFile" ->
            configuration.knownApps.effectiveAutoFile
        "embeddingStudent.suggestions" ->
            configuration.embeddingStudent.effectiveSuggestions
        else -> false
    }

    private fun setSwitch(row: SettingsRow, enabled: Boolean): Boolean {
        val saved = activity.updateConfiguration { current ->
            when (row.configKey) {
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
                "chrome.notificationDots" -> current.copy(
                    chrome = current.chrome.copy(
                        notificationDots = enabled,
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
                "drawerOrganization.autoCategorizeNewApps" -> current.copy(
                    drawerOrganization = current.drawerOrganization.copy(
                        autoCategorizeNewApps = enabled,
                    ),
                )
                "knownApps.autoFile" -> current.copy(
                    knownApps = current.knownApps.copy(
                        autoFile = enabled,
                    ),
                )
                "embeddingStudent.suggestions" -> current.copy(
                    embeddingStudent = current.embeddingStudent
                        .copy(suggestions = enabled),
                )
                else -> current
            }
        }
        if (saved) {
            when (row.configKey) {
                "chrome.dockShowReasons",
                "chrome.dockShowLabels",
                "frecency.dockVariableSlotEnabled",
                -> activity.refreshDock(userInitiated = true)
                "frecency.newInstallBoostEnabled" -> {
                    activity.pushDrawerSearchInputs()
                    activity.refreshDock(userInitiated = true)
                }
                "frecency.catalogAliasesEnabled" -> {
                    activity.pushDrawerSearchInputs()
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
                returnRows[stack.current] = row.id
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
            "settings:item:lock-layout" -> {
                val page = activity.homeConfiguration?.selectedPage()
                if (page != null) activity.showLockLayoutSheet(page)
            }
            "settings:themes" -> activity.showThemePicker(back)
            "settings:item:appearance-mode" ->
                activity.showAppearanceModePicker(back)
            "settings:item:icon-size" ->
                activity.showIconSizePicker(back)
            "settings:item:icon-shape" ->
                activity.showIconShapePicker(back)
            "settings:item:label-lines" ->
                activity.showLabelLinesPicker(back)
            "settings:item:wallpaper" -> activity.openWallpaperChooser()
            "settings:item:background-fit" -> activity.showBackgroundFitPicker(back)
            "settings:item:background-dim" -> activity.showBackgroundDimPicker(back)
            "settings:item:page-dots" ->
                activity.showPageDotsPicker(back)
            "settings:item:drawer-layout" ->
                activity.showDrawerLayoutPicker(back)
            "settings:item:drawer-browse-mode" ->
                activity.showDrawerBrowseModePicker(back)
            "settings:item:drawer-category-presentation" ->
                activity.showDrawerPresentationPicker(back)
            "settings:item:drawer-section-collapse" ->
                activity.showDrawerCollapsePicker(back)
            "settings:item:drawer-app-sort" ->
                activity.showDrawerAppSortPicker(back)
            "settings:item:drawer-category-order" ->
                activity.showDrawerCategoryOrderPicker(back)
            "settings:item:drawer-gesture-filter" ->
                activity.showDrawerGestureFilterPicker(back)
            "settings:item:drawer-back-behavior" ->
                activity.showDrawerBackBehaviorPicker(back)
            "settings:item:ranking-preset" ->
                activity.showRankingPresetPicker(back)
            "settings:item:ranking-weight-launch" ->
                activity.showRankingWeightSheet(RankingWeightField.Launch)
            "settings:item:ranking-weight-foreground" ->
                activity.showRankingWeightSheet(RankingWeightField.Foreground)
            "settings:item:ranking-weight-recency" ->
                activity.showRankingWeightSheet(RankingWeightField.Recency)
            "settings:item:ranking-weight-search" ->
                activity.showRankingWeightSheet(RankingWeightField.Search)
            "settings:item:ranking-weight-notification" ->
                activity.showRankingWeightSheet(RankingWeightField.Notification)
            "settings:item:ranking-weight-burst" ->
                activity.showRankingWeightSheet(RankingWeightField.Burst)
            "settings:item:ranking-half-life" ->
                activity.showRankingHalfLifeSheet()
            "settings:item:ranking-window" ->
                activity.showRankingWindowSheet()
            "settings:item:ranking-hysteresis" ->
                activity.showRankingHysteresisSheet()
            "settings:item:ranking-churn" ->
                activity.showRankingChurnSheet()
            "settings:item:ranking-freeze-start" ->
                activity.showRankingFreezeWindowSheet(focusEnd = false)
            "settings:item:ranking-freeze-end" ->
                activity.showRankingFreezeWindowSheet(focusEnd = true)
            "settings:item:ranking-freeze-label" ->
                activity.showRankingFreezeLabelSheet()
            "settings:item:ranking-reset" ->
                activity.confirmResetRanking(back)
            "settings:item:app-rules-apps" ->
                activity.showAppRulesListSheet(AppRuleSection.All)
            "settings:item:app-rules-temp-pins" ->
                activity.showAppRulesListSheet(AppRuleSection.TempPins)
            "settings:item:app-rules-boosts" ->
                activity.showAppRulesListSheet(AppRuleSection.Boosts)
            "settings:item:app-rules-exclusions" ->
                activity.showAppRulesListSheet(AppRuleSection.Exclusions)
            "settings:item:app-rules-aliases" ->
                activity.showAppRulesListSheet(AppRuleSection.Aliases)
            "settings:item:app-rules-tags" ->
                activity.showAppRulesListSheet(AppRuleSection.Tags)
            "settings:item:app-rules-notes" ->
                activity.showAppRulesListSheet(AppRuleSection.Notes)
            "settings:item:app-rules-hidden" ->
                activity.showHiddenAppsDialog(back)
            "settings:item:app-rules-smart-groups" ->
                activity.showSmartGroupsSheet()
            "settings:item:app-rules-saved-searches" ->
                activity.showSavedSearchesSheet()
            "settings:item:search-providers" ->
                activity.showSearchProvidersSheet()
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
            "settings:item:categories" ->
                activity.showCategoriesSheet()
            "settings:item:category-taxonomy" ->
                activity.showTaxonomyPicker(back)
            "settings:item:app-names" ->
                activity.showOwnNamesSheet()
            "settings:backups" -> activity.showBackupPage(back)
            "settings:automation",
            "settings:item:device-access",
            -> activity.showAutomationSettings(back)
            "settings:automation:full-access" ->
                activity.showFullDeviceAccessSetup()
            "settings:item:profiles" ->
                activity.showProfilesSheet()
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
            SEMANTIC_SETTINGS_ROOT_ACCESS ->
                activity.showRootAccessSettings(back)
            SEMANTIC_SETTINGS_TERMUX ->
                activity.showTermuxSettings(back)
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
            "settings:item:limits" -> activity.showLimitsSheet()
            "settings:reset" -> activity.showResetConfirmation(back)
            "settings:safe-mode" -> confirmSafeMode()
            "settings:item:smart-turn-on-all" ->
                activity.confirmTurnOnAllSmartFeatures(
                    settingsBack = back,
                    onDone = { render() },
                )
            "settings:item:usage-access" -> activity.startActivity(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
            )
            "settings:item:dock-count" -> activity.showDockCountSheet()
            "settings:item:dock-height" -> activity.showDockHeightSheet()
            "settings:item:shortcut-row" ->
                activity.showShortcutRowKitSheet(focusedIndex = null)
            "settings:item:undo" -> confirmUndo()
            "settings:item:reset-learned" -> confirmResetLearned()
            "settings:item:signing-cert" -> copySigningCert()
            "settings:item:introduction" -> activity.showIntroductionAgain()
            "settings:item:privacy" -> showTextDialog(
                R.string.dikciz_settings_privacy,
                activity.getString(R.string.dikciz_settings_privacy_body),
            )
            "settings:item:licenses" -> showLicenses()
            "settings:item:crash-report" -> showCrashReport()
            else -> gestureFor(row.id)?.let { gesture ->
                activity.showGestureChoiceSheet(
                    gesture = gesture,
                    title = activity.getString(row.title),
                    labelForKind = ::gestureActionLabel,
                )
            } ?: Unit
        }
    }

    private fun confirmSafeMode() {
        val overlay = activity.overlayHostOrNull()
        if (overlay != null) {
            UiDialog.confirm(
                host = overlay,
                title = activity.getString(
                    R.string.dikciz_settings_safe_mode_confirm_title,
                ),
                message = activity.getString(
                    R.string.dikciz_settings_safe_mode_confirm_message,
                ),
                confirmLabel = activity.getString(
                    R.string.dikciz_settings_safe_mode_confirm_button,
                ),
                destructive = true,
                onConfirm = { activity.restartInMode(true) },
            )
            return
        }
        val dialog = DikcizDialogs.confirm(
            context = activity,
            title = activity.getString(
                R.string.dikciz_settings_safe_mode_confirm_title,
            ),
            message = activity.getString(
                R.string.dikciz_settings_safe_mode_confirm_message,
            ),
            confirmLabel = activity.getString(
                R.string.dikciz_settings_safe_mode_confirm_button,
            ),
            role = DikcizButtonRole.Destructive,
            onConfirm = { activity.restartInMode(true) },
        )
        showHostDialog(dialog, DikcizButtonRole.Destructive)
    }

    private fun renderHomeGridSection(
        column: LinearLayout,
        configuration: HomeConfiguration,
    ) {
        val hPad = activity.uiDp(UiSize.SCREEN_MARGIN_DP)
        val vGap = activity.uiDp(UiSize.spacingDp[2])
        column.addView(
            uiSectionHeading(
                activity,
                activity.getString(R.string.dikciz_settings_pages),
            ).apply { ViewCompat.setAccessibilityHeading(this, true) },
        )
        val pagesWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(hPad, 0, hPad, 0)
        }
        configuration.pages.forEach { page ->
            val label = activity.getString(
                R.string.dikciz_settings_page_name_for,
                page.title,
                page.position.column + 1,
                page.position.row + 1,
            )
            val field = UiField(activity).configure(
                label = label,
                value = page.title,
                hint = activity.getString(R.string.dikciz_settings_page_name),
            )
            field.input.setSelectAllOnFocus(true)
            titleInputs[page.id] = field.input
            pagesWrap.addView(
                field,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = vGap },
            )
            activity.registerAutomationView(
                activity.settingsPageTitleSemanticID(page.id),
                field.input,
            )
        }
        val savePagesButton = UiButton.create(
            activity,
            activity.getString(R.string.dikciz_settings_save_pages),
            UiButtonKind.Quiet,
        ) {
            if (activity.saveSettingsPages(titleInputs)) render()
        }
        activity.registerAutomationView("settings:save-pages", savePagesButton)
        pagesWrap.addView(
            savePagesButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        column.addView(pagesWrap)

        column.addView(
            uiSectionHeading(
                activity,
                activity.getString(R.string.dikciz_settings_page_grid),
            ).apply { ViewCompat.setAccessibilityHeading(this, true) },
        )
        val gridWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(hPad, 0, hPad, 0)
        }
        gridWrap.addView(
            TextView(activity).apply {
                text = activity.getString(R.string.dikciz_settings_page_grid_hint)
                contentDescription = text
                applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
                maxLines = Int.MAX_VALUE
                ellipsize = null
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = vGap },
        )
        DikcizGridSetting.entries.forEach { setting ->
            val field = UiField(activity).configure(
                label = activity.getString(setting.labelResourceID),
                value = setting.read(configuration.nativeGrid).toString(),
                inputType = InputType.TYPE_CLASS_NUMBER,
            )
            field.input.setSelectAllOnFocus(true)
            gridInputs[setting] = field.input
            gridWrap.addView(
                field,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = vGap },
            )
            activity.registerAutomationView(
                activity.settingsGridSemanticID(setting),
                field.input,
            )
        }
        val visualPreview = GridPreviewView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = vGap
                bottomMargin = vGap
            }
        }
        gridWrap.addView(visualPreview)
        val preview = TextView(activity).apply {
            applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
            maxLines = Int.MAX_VALUE
            ellipsize = null
        }
        gridWrap.addView(preview)
        val droppedNames = TextView(activity).apply {
            applyUiType(UiTypeRole.Body, color = UiTheme.current.error)
            maxLines = Int.MAX_VALUE
            ellipsize = null
            visibility = View.GONE
        }
        gridWrap.addView(droppedNames)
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
                droppedNames.setTextColor(UiTheme.current.error)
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
                droppedNames.setTextColor(UiTheme.current.onSurfaceMuted)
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
        val saveGridButton = UiButton.create(
            activity,
            activity.getString(R.string.dikciz_settings_save_page_grid),
            UiButtonKind.Filled,
        ) {
            activity.saveSettingsGrid(gridInputs)
        }
        activity.registerAutomationView("settings:save-page-grid", saveGridButton)
        gridWrap.addView(
            saveGridButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = vGap },
        )
        column.addView(gridWrap)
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

    /**
     * Learned apps screen (PL-7.2): icons on every app row, ONE empty
     * state when all three lists are empty (no repeated "Nothing here"
     * blocks or duplicate headings), and "Reset learned history" at
     * the bottom.
     */
    private fun renderLearnedSection(
        column: LinearLayout,
        configuration: HomeConfiguration,
    ) {
        val frecency = configuration.frecency
        val pinned = DikcizAppRulesSettings.visibleLearnedPackages(frecency.pins, frecency)
        val demoted = DikcizAppRulesSettings.visibleLearnedPackages(frecency.demotions.keys, frecency)
        val notLearned = DikcizAppRulesSettings.visibleLearnedPackages(frecency.dontLearn, frecency)
        if (pinned.isEmpty() && demoted.isEmpty() && notLearned.isEmpty()) {
            val emptyState = UiState(activity).configure(
                icon = UiIcon.History,
                sentence = activity.getString(
                    R.string.dikciz_settings_learned_empty_all,
                ),
            )
            column.addView(emptyState)
            activity.registerAutomationView("settings:item:learned-pinned", emptyState)
            activity.registerAutomationView("settings:item:learned-demoted", emptyState)
            activity.registerAutomationView("settings:item:learned-not-learned", emptyState)
        } else {
            if (pinned.isNotEmpty()) {
                learnedList(
                    column = column,
                    semanticId = "settings:item:learned-pinned",
                    titleRes = R.string.dikciz_settings_learned_pinned,
                    packages = pinned,
                )
            }
            if (demoted.isNotEmpty()) {
                learnedList(
                    column = column,
                    semanticId = "settings:item:learned-demoted",
                    titleRes = R.string.dikciz_settings_learned_demoted,
                    packages = demoted,
                )
            }
            if (notLearned.isNotEmpty()) {
                learnedList(
                    column = column,
                    semanticId = "settings:item:learned-not-learned",
                    titleRes = R.string.dikciz_settings_learned_not_learned,
                    packages = notLearned,
                )
            }
        }
        // Reset learned history always sits at the bottom.
        SettingsRegistry.byId("settings:item:reset-learned")?.let { resetRow ->
            column.addView(
                UiRow(activity).configure(
                    title = activity.getString(resetRow.title),
                    subtitle = resetRow.summary?.let { activity.getString(it) },
                    icon = UiIcon.Delete,
                    trailing = UiRowTrailing.Nothing,
                    destructive = true,
                    onClick = { confirmResetLearned() },
                ).also {
                    activity.registerAutomationView(resetRow.id, it)
                },
            )
        }
    }

    private fun learnedList(
        column: LinearLayout,
        semanticId: String,
        titleRes: Int,
        packages: List<String>,
    ) {
        val heading = uiSectionHeading(
            activity,
            activity.getString(titleRes),
        ).apply {
            ViewCompat.setAccessibilityHeading(this, true)
        }
        activity.registerAutomationView(semanticId, heading)
        column.addView(heading)
        val iconPx = activity.uiDp(UiSize.ICON_LIST_DP)
        packages.forEach { pkg ->
            val label = appLabel(pkg)
            val iconDrawable = activity.appIconCache.packageIcon(pkg, iconPx)
            column.addView(
                UiRow(activity).configure(
                    title = label,
                    subtitle = activity.getString(
                        R.string.dikciz_settings_learned_edit_rules,
                    ),
                    icon = null,
                    iconDrawable = iconDrawable,
                    iconSizeDp = UiSize.ICON_LIST_DP,
                    trailing = UiRowTrailing.Arrow,
                    onClick = {
                        activity.showAppRuleEditorSheet(
                            packageName = pkg,
                            isHiddenReveal = false,
                            onSaved = { renderBody() },
                        )
                    },
                ),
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
                            val epochLatch = CountDownLatch(1)
                            var failed: List<String> = emptyList()
                            activity.mainHandler.post {
                                failed = LearnedReset.clearAll(dir, generation)
                                epochLatch.countDown()
                            }
                            val finished = try {
                                epochLatch.await(5, TimeUnit.SECONDS)
                            } catch (_: InterruptedException) {
                                Thread.currentThread().interrupt()
                                false
                            }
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
                                R.string.dikciz_settings_reset_learned_graph_pending,
                            )
                        }
                        if (result.failedPaths.isNotEmpty()) {
                            parts += activity.getString(
                                R.string.dikciz_settings_reset_learned_failed,
                                result.failedPaths.joinToString(),
                            )
                        }
                        val message = if (parts.isEmpty()) {
                            activity.getString(
                                R.string.dikciz_settings_reset_learned_done,
                            )
                        } else {
                            parts.joinToString(". ")
                        }
                        if (!activity.isFinishing && !activity.isDestroyed) {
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
            confirmLabel = activity.getString(R.string.dikciz_settings_undo),
            role = DikcizButtonRole.Destructive,
            onConfirm = {
                runCatching {
                    val store = activity.homeConfigStore
                    val current = store.configurationDocument(
                        activity.homeConfiguration ?: error("no configuration"),
                    )
                    val revision = DikcizCanonicalJson.structuralRevision(current)
                    val restore = DikcizUndoJournal.restoreDocument(
                        entry, journal.preimage(entry),
                    )
                    store.replaceConfigurationDocument(
                        restore,
                        DikcizUndoContext(
                            actorLabel = "owner:settings",
                            actorKind = "ownerUi",
                            commandType = DikcizUndoCommands.TYPE_UNDO_APPLY,
                            summary = "Undo ${entry.commandType}",
                            expectedRevision = revision,
                            owner = true,
                        ),
                    )
                }.onFailure { error ->
                    DikcizMessages.show(activity, error.message ?: activity.getString(R.string.dikciz_undo_failed), long = true)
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
                activity.getString(R.string.dikciz_settings_signing_cert),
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
            .setTitle(activity.getString(R.string.dikciz_settings_licenses))
            .setItems(names.toTypedArray()) { _, which ->
                val text = runCatching {
                    activity.assets.open("licenses/${names[which]}")
                        .bufferedReader().readText()
                }.getOrDefault("")
                showTextDialog(R.string.dikciz_settings_licenses, text)
            }
            .create()
            .also { showHostDialog(it) }
    }

    private fun showCrashReport() {
        val report = latestCrashReport()
        DikcizDialogs.builder(activity)
            .setTitle(activity.getString(R.string.dikciz_settings_crash_report))
            .setMessage(report)
            .setPositiveButton(R.string.dikciz_settings_crash_share) { _, _ ->
                activity.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, report)
                        },
                        activity.getString(R.string.dikciz_settings_crash_report),
                    ),
                )
            }
            .setNeutralButton(R.string.dikciz_settings_crash_save) { _, _ ->
                pendingCrashReport = report
                activity.startActivityForResult(
                    Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TITLE, "frecency-crash.txt")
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
            runCatching { activity.homeConfigStore.logDirectory }.getOrNull(),
            File(activity.filesDir, "logs"),
        )
        val latest = dirs.flatMap { dir ->
            dir.listFiles()
                ?.filter {
                    it.name.startsWith("crash-") && it.name.endsWith(".log")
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
                runCatching { latest.readText() }.getOrDefault(""),
                BuildConfig.FLAVOR,
            )
        }
    }

    private fun indexedRows(): List<IndexedSettingsRow> {
        val powerOn = DikcizPowerMode.isOn(activity)
        return SettingsRegistry.rows
            .filter { it.rendered }
            .map { row ->
                val listed = SettingsRegistry.screenOf(row, powerOn)
                val screen = listed ?: SettingsScreenId.POWER_AUTOMATION
                IndexedSettingsRow(
                    rowId = row.id,
                    screen = screen,
                    title = activity.getString(row.title),
                    section = row.section?.takeIf { screen == row.screen }?.let { activity.getString(it) },
                    screenTitle = activity.getString(screen.title),
                    keywords = SettingsKeywords.forRow(row.id),
                    guarded = row.guarded,
                    unavailableReason = if (listed == null) {
                        activity.getString(R.string.dikciz_power_mode_off_subtitle_search)
                    } else {
                        null
                    },
                )
            }
    }

    private fun highlightMatches(title: String, query: String): CharSequence {
        val indices = DrawerMatchHighlight.matchedIndices(title, query)
        if (indices.isEmpty()) return title
        val accent = UiTheme.current.accent
        return SpannableString(title).apply {
            indices.forEach { idx ->
                if (idx in 0 until length) {
                    setSpan(
                        ForegroundColorSpan(accent),
                        idx,
                        idx + 1,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                    setSpan(
                        StyleSpan(Typeface.BOLD),
                        idx,
                        idx + 1,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                }
            }
        }
    }

    private fun renderSearchResults(column: LinearLayout) {
        val indexed = indexedRows()
        val allHits = SettingsSearch.search(
            searchQuery,
            indexed,
            limit = Int.MAX_VALUE,
        )
        if (allHits.isEmpty()) {
            column.addView(
                UiState(activity).configure(
                    icon = UiIcon.Search,
                    sentence = activity.getString(
                        R.string.dikciz_settings_search_no_results_query,
                        searchQuery.trim(),
                    ),
                    buttonLabel = activity.getString(
                        R.string.dikciz_settings_search_clear,
                    ),
                    onButton = {
                        setSearchQuerySilently("")
                        showAllSearchResults = false
                        renderBody()
                        searchField?.requestFocus()
                    },
                ),
            )
            return
        }
        val byId = indexed.associateBy { it.rowId }
        val visibleHits = if (showAllSearchResults) {
            allHits
        } else {
            allHits.take(SEARCH_PAGE_LIMIT)
        }
        visibleHits.forEach { hit ->
            val row = byId[hit.rowId] ?: return@forEach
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
                UiRow(activity).configure(
                    title = highlightMatches(row.title, searchQuery),
                    subtitle = listOfNotNull(
                        path,
                        row.unavailableReason,
                    ).joinToString(" — "),
                    trailing = UiRowTrailing.Arrow,
                    onClick = {
                        // A tap opens the screen and highlights the row.
                        // It never switches, deletes or confirms.
                        dismissSearchKeyboard()
                        setSearchQuerySilently("")
                        showAllSearchResults = false
                        val target = SettingsRegistry.byId(hit.rowId)
                        if (target?.kind == RowKind.OPEN_SCREEN) {
                            navigateTo(target.target ?: hit.screen)
                        } else {
                            navigateTo(hit.screen)
                            focusRow(hit.rowId)
                            highlightRow(hit.rowId)
                        }
                    },
                ),
            )
        }
        if (!showAllSearchResults && allHits.size > SEARCH_PAGE_LIMIT) {
            val hPad = activity.uiDp(UiSize.SCREEN_MARGIN_DP)
            val vPad = activity.uiDp(UiSize.spacingDp[2])
            val button = UiButton.create(
                activity,
                activity.getString(
                    R.string.dikciz_settings_search_show_all,
                    allHits.size,
                ),
                UiButtonKind.Quiet,
            ) {
                showAllSearchResults = true
                renderBody()
            }
            column.addView(
                button,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    marginStart = hPad
                    topMargin = vPad
                    bottomMargin = vPad
                },
            )
        }
    }

    fun takePendingCrashReport(): String? =
        pendingCrashReport.also { pendingCrashReport = null }

    companion object {
        const val CRASH_SAVE_REQUEST_CODE = 0x50_3A
        private const val SEARCH_ICON_DP = 20
        private const val SEARCH_START_PADDING_DP = 14
        private const val SEARCH_PAGE_LIMIT = 20
        internal const val HIGHLIGHT_DURATION_MS = 1_000L
        private const val SETTINGS_BACK_SHRINK = 0.06f
        private const val SETTINGS_BACK_FADE = 0.2f
        private const val TAG_BACK_BUTTON = "settings_back_button"
        private const val COVER_NAME = "settings"

        private val OUTSIDE_ARROW_ROW_IDS = setOf(
            "settings:item:usage-access",
            "settings:item:wallpaper",
        )

        private val IMMEDIATE_ACTION_ROW_IDS = setOf(
            "settings:item:undo",
            "settings:item:signing-cert",
            "settings:item:reset-learned",
            "settings:item:ranking-reset",
            "settings:safe-mode",
            "settings:reset",
        )

        private val DESTRUCTIVE_ROW_IDS = setOf(
            "settings:reset",
            "settings:item:reset-learned",
            "settings:item:ranking-reset",
        )

        private val VALUE_CHOICE_ROW_IDS = setOf(
            "settings:item:grid",
            "settings:item:page-dots",
            "settings:item:lock-layout",
            "settings:home-return",
            "settings:item:drawer-layout",
            "settings:item:drawer-browse-mode",
            "settings:item:drawer-category-presentation",
            "settings:item:drawer-section-collapse",
            "settings:item:drawer-app-sort",
            "settings:item:drawer-category-order",
            "settings:item:drawer-gesture-filter",
            "settings:item:drawer-back-behavior",
            "settings:item:ranking-preset",
            "settings:item:ranking-weight-launch",
            "settings:item:ranking-weight-foreground",
            "settings:item:ranking-weight-recency",
            "settings:item:ranking-weight-search",
            "settings:item:ranking-weight-notification",
            "settings:item:ranking-weight-burst",
            "settings:item:ranking-half-life",
            "settings:item:ranking-window",
            "settings:item:ranking-hysteresis",
            "settings:item:ranking-churn",
            "settings:item:ranking-freeze-start",
            "settings:item:ranking-freeze-end",
            "settings:item:ranking-freeze-label",
            "settings:item:search-providers",
            "settings:themes",
            "settings:item:appearance-mode",
            "settings:item:icon-size",
            "settings:item:icon-shape",
            "settings:item:label-lines",
            "settings:item:background-fit",
            "settings:item:background-dim",
            "settings:dock-mode",
            "settings:item:dock-count",
            "settings:item:dock-height",
            "settings:item:shortcut-row",
            "settings:item:categories",
            "settings:item:category-taxonomy",
            "settings:item:app-names",
            "settings:item:profiles",
            "settings:item:app-rules-apps",
            "settings:item:app-rules-temp-pins",
            "settings:item:app-rules-boosts",
            "settings:item:app-rules-exclusions",
            "settings:item:app-rules-aliases",
            "settings:item:app-rules-tags",
            "settings:item:app-rules-notes",
            "settings:item:app-rules-smart-groups",
            "settings:item:app-rules-saved-searches",
        )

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

/** True while settings or a modal overlay owns touches/gestures (owed PL-1). */
internal fun DikcizHomeActivity.isSettingsOrModalOpen(): Boolean =
    settingsHostHolder?.isOpen == true ||
        (overlayHostOrNull()?.hasModal == true)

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
    intent: Intent?,
) {
    // A place picked on the after-restore checklist of the introduction opens once Home has taken over.
    val task = DikcizBackupScreens.openAfterIntroduction
    if (task != null && homeConfiguration != null) {
        DikcizBackupScreens.openAfterIntroduction = null
        mainHandler.post {
            if (!isFinishing && !isDestroyed) openBackupTask(task)
        }
    }
    if (intent?.action == Intent.ACTION_APPLICATION_PREFERENCES) {
        intent.action = null
        DikcizOwnShortcuts.used(this, DikcizOwnShortcuts.SETTINGS)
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
    data: Intent?,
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
