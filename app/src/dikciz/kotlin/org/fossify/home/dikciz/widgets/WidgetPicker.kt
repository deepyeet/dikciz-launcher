package org.fossify.home.dikciz.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.abs
import org.fossify.home.R
import org.fossify.home.dikciz.AppGroupHomeWidget
import org.fossify.home.dikciz.AppTargetKey
import org.fossify.home.dikciz.BlockedState
import org.fossify.home.dikciz.DikcizAccessibilityActions
import org.fossify.home.dikciz.DikcizAppCategory
import org.fossify.home.dikciz.DikcizDropPlanner
import org.fossify.home.dikciz.DikcizEdgeHoverTracker
import org.fossify.home.dikciz.DikcizGridRectangle
import org.fossify.home.dikciz.DikcizGridSpan
import org.fossify.home.dikciz.DikcizHomeActivity
import org.fossify.home.dikciz.DikcizLaunchableApp
import org.fossify.home.dikciz.DikcizMessages
import org.fossify.home.dikciz.DikcizNativeGrid
import org.fossify.home.dikciz.DikcizWidgetSpans
import org.fossify.home.dikciz.DragOwner
import org.fossify.home.dikciz.DraggedDropItem
import org.fossify.home.dikciz.DropPage
import org.fossify.home.dikciz.DropPlan
import org.fossify.home.dikciz.DropPlanDetails
import org.fossify.home.dikciz.DropRejection
import org.fossify.home.dikciz.DropRequest
import org.fossify.home.dikciz.GridDropPreview
import org.fossify.home.dikciz.HomePage
import org.fossify.home.dikciz.HtmlWidgetPickerEntry
import org.fossify.home.dikciz.NativeWidgetPickerEntry
import org.fossify.home.dikciz.NativeWidgetType
import org.fossify.home.dikciz.NewFolderWidgetPickerEntry
import org.fossify.home.dikciz.PendingDragPage
import org.fossify.home.dikciz.ProviderWidgetPickerEntry
import org.fossify.home.dikciz.VIRTUAL_EMPTY_PAGE_INDEX
import org.fossify.home.dikciz.WidgetInsertionTarget
import org.fossify.home.dikciz.WidgetPickerApplication
import org.fossify.home.dikciz.WidgetPickerCategory
import org.fossify.home.dikciz.WidgetPickerEntry
import org.fossify.home.dikciz.WidgetSpanEstimator
import org.fossify.home.dikciz.animateDragLift
import org.fossify.home.dikciz.beginDragSession
import org.fossify.home.dikciz.clearDragEdgeHover
import org.fossify.home.dikciz.clearPrimaryWidgetPickerAutomationViews
import org.fossify.home.dikciz.clearWholeWidgetHold
import org.fossify.home.dikciz.defaultNewFolderTitle
import org.fossify.home.dikciz.discardPendingEmptyPage
import org.fossify.home.dikciz.dragBlockedState
import org.fossify.home.dikciz.dragDropPage
import org.fossify.home.dikciz.dragPointerCell
import org.fossify.home.dikciz.dragTuning
import org.fossify.home.dikciz.endDragSession
import org.fossify.home.dikciz.findWidget
import org.fossify.home.dikciz.layoutMutationBlocked
import org.fossify.home.dikciz.overlayHostOrNull
import org.fossify.home.dikciz.publishAutomationUIRendered
import org.fossify.home.dikciz.registerWidgetPickerAutomationView
import org.fossify.home.dikciz.selectedPage
import org.fossify.home.dikciz.showAppGroupContents
import org.fossify.home.dikciz.showDragBlockedNotice
import org.fossify.home.dikciz.showDropRejection
import org.fossify.home.dikciz.showHtmlWidgetPackagePreview
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.ensureTouchTarget
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiEdgeInsets
import org.fossify.home.dikciz.ui.uiIconButtonDrawable
import org.fossify.home.dikciz.ui.uiRippleColor
import org.fossify.home.dikciz.ui.uiSearchFieldDrawable
import org.fossify.home.dikciz.ui.uiSectionHeading
import org.fossify.home.dikciz.ui.uiSurfaceDrawable
import org.fossify.home.dikciz.updateDragEdgeHover

/**
 * Pure filtering and section assembly for the PL-6.6 widget picker and
 * E6 Check-2 P4 searchable app picker. No Android UI dependencies.
 */
internal object WidgetPickerFilter {
    fun matchesNewFolder(query: String, label: String, description: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return true
        return label.contains(trimmed, ignoreCase = true) ||
            description.contains(trimmed, ignoreCase = true) ||
            "folder".contains(trimmed, ignoreCase = true)
    }

    fun filterApps(
        apps: List<DikcizLaunchableApp>,
        query: String,
    ): List<DikcizLaunchableApp> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return apps
        return apps.filter { app ->
            app.label.contains(trimmed, ignoreCase = true) ||
                app.component.packageName.contains(trimmed, ignoreCase = true)
        }
    }
}

/** Callbacks from [WidgetPickerView] to its host. */
internal data class WidgetPickerCallbacks(
    val onClose: () -> Unit,
    val onSelectEntry: (WidgetPickerEntry) -> Unit,
    val onBeginDragEntry: (entry: WidgetPickerEntry, rawX: Float, rawY: Float, sourceView: View) -> Boolean,
    val onDeleteEmptyPage: (() -> Unit)? = null,
    val onRegisterSearch: (View) -> Unit = {},
    val onRegisterPageFull: (View) -> Unit = {},
    val onRegisterCategory: (categoryId: String, View) -> Unit = { _, _ -> },
    val onRegisterApplication: (packageName: String, View) -> Unit = { _, _ -> },
    val onRegisterEntry: (WidgetPickerEntry, View) -> Unit = { _, _ -> },
    val onClearViews: () -> Unit = {},
    val onPreviewLayoutFailed: (packageName: String, errorClass: String) -> Unit = { _, _ -> },
)

/**
 * PL-6.6 full-screen searchable widget picker built strictly from kit parts:
 * - Top bar: kit ArrowBack (48dp) + Title ("Add widget")
 * - Pill search field (`uiSearchFieldDrawable`, A3)
 * - First entry: "New folder"
 * - Android widgets grouped by app (picture, name, size in cells, description)
 * - Work widgets in their own section, marked "Work"
 * - "Frecency widgets" section (HTML packages, Empty HTML, Frequent, Categories)
 * - Tap = place in next fitting space at asked size; hold+drag = free placement.
 */
internal class WidgetPickerView(
    context: Context,
    private val categories: List<WidgetPickerCategory>,
    private val grid: DikcizNativeGrid,
    private val isPageFull: Boolean,
    initialQuery: String = "",
    private val callbacks: WidgetPickerCallbacks,
    /** A test fills a framework layout here; the launcher loads the provider's own. */
    private val previewRemoteViews: (String, Int) -> RemoteViews = ::RemoteViews,
) : LinearLayout(context) {

    val searchInput: EditText
    val listContainer: LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
    }
    val pageFullNotice: TextView

    /** One inflation per provider: typing in the search field re-renders every card. */
    private val previewLayouts = mutableMapOf<String, ProviderPreviewFrame?>()

    private val newFolderEntry = NewFolderWidgetPickerEntry(
        label = context.getString(R.string.dikciz_widget_picker_new_folder),
        description = context.getString(R.string.dikciz_widget_picker_new_folder_description),
    )

    /**
     * PL-10.7 F6: Escape clears the filter, then closes, as in the app list. Taken before
     * the search field sees it: on a device the field would only give up its focus.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_ESCAPE) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            if (searchInput.text.isNullOrEmpty()) callbacks.onClose() else searchInput.text.clear()
        }
        return true
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val palette = UiTheme.current
        setBackgroundColor(palette.background)
        isClickable = true
        // Takes taps from Home below; its texts stay TalkBack's (PL-10.2).
        DikcizAccessibilityActions.quiet(this)
        val pad = uiDp(UiSize.SCREEN_MARGIN_DP)

        // PL-10.5: cap column at 640dp centered on 600dp+ wide screens (plan 1.4).
        val maxColumnPx = uiDp(UiSize.SETTINGS_COLUMN_MAX_WIDTH_DP)
        val column = object : LinearLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val availW = MeasureSpec.getSize(widthMeasureSpec)
                val constrained =
                    if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && availW > maxColumnPx) {
                        MeasureSpec.makeMeasureSpec(maxColumnPx, MeasureSpec.EXACTLY)
                    } else {
                        widthMeasureSpec
                    }
                super.onMeasure(constrained, heightMeasureSpec)
            }
        }.apply { orientation = VERTICAL }

        // Header bar
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad / 2, uiDp(UiSize.spacingDp[2]), pad, uiDp(UiSize.spacingDp[1]))
            val back = FrameLayout(context).apply {
                isClickable = true
                isFocusable = true
                ensureTouchTarget()
                background = uiIconButtonDrawable()
                contentDescription = context.getString(R.string.dikciz_widget_picker_close)
                addView(
                    UiIcon.ArrowBack.imageView(context, tint = palette.onSurface),
                    FrameLayout.LayoutParams(
                        uiDp(UiSize.LINE_ICON_DP),
                        uiDp(UiSize.LINE_ICON_DP),
                        Gravity.CENTER,
                    ),
                )
                setOnClickListener { callbacks.onClose() }
            }
            addView(
                back,
                LayoutParams(uiDp(UiSize.TOUCH_TARGET_DP), uiDp(UiSize.TOUCH_TARGET_DP)),
            )
            addView(
                TextView(context).apply {
                    text = context.getString(R.string.dikciz_widget_picker_title)
                    applyUiType(UiTypeRole.Title, color = palette.onSurface)
                },
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = uiDp(UiSize.spacingDp[1])
                },
            )
        }
        column.addView(header, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Pill search bar (A3 shape)
        searchInput = EditText(context).apply {
            hint = context.getString(R.string.dikciz_widget_picker_search)
            contentDescription = context.getString(R.string.dikciz_widget_picker_search)
            applyUiType(UiTypeRole.Row, color = palette.onSurface)
            setHintTextColor(palette.onSurfaceMuted)
            isSingleLine = true
            background = null
            minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            if (initialQuery.isNotEmpty()) {
                setText(initialQuery)
                setSelection(initialQuery.length)
            }
        }
        val searchBox = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            background = uiSearchFieldDrawable(fill = palette.surface)
            val sidePad = uiDp(14)
            setPadding(sidePad, 0, sidePad, 0)
            visibility = if (isPageFull) GONE else VISIBLE
            addView(
                UiIcon.Search.imageView(
                    context,
                    tint = palette.onSurfaceMuted,
                    sizeDp = 20,
                    description = null,
                ),
                LayoutParams(uiDp(20), uiDp(20)).apply { marginEnd = uiDp(10) },
            )
            addView(
                searchInput,
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
        }
        column.addView(
            searchBox,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = pad
                marginEnd = pad
                bottomMargin = uiDp(UiSize.spacingDp[1])
            },
        )

        pageFullNotice = TextView(context).apply {
            text = context.getString(R.string.dikciz_grid_page_full)
            contentDescription = text
            applyUiType(UiTypeRole.Body, color = palette.error)
            setPadding(pad, uiDp(UiSize.spacingDp[2]), pad, uiDp(UiSize.spacingDp[2]))
            visibility = if (isPageFull) VISIBLE else GONE
        }
        column.addView(pageFullNotice, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            listContainer.setPadding(pad, uiDp(UiSize.spacingDp[1]), pad, uiDp(UiSize.spacingDp[4]))
            addView(
                listContainer,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        column.addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(column, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.uiEdgeInsets()
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            column.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                render(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        render(initialQuery)
    }

    fun render(query: String) {
        callbacks.onClearViews()
        callbacks.onRegisterSearch(searchInput)
        listContainer.removeAllViews()
        if (isPageFull) {
            pageFullNotice.visibility = VISIBLE
            callbacks.onRegisterPageFull(pageFullNotice)
            return
        }
        pageFullNotice.visibility = GONE
        val trimmed = query.trim()
        var renderedAny = false

        // 1. "New folder" is always the first entry (when matching query).
        if (WidgetPickerFilter.matchesNewFolder(trimmed, newFolderEntry.label, newFolderEntry.description)) {
            renderedAny = true
            val appSpan = DikcizWidgetSpans.app(grid)
            listContainer.addView(
                createWidgetCard(
                    entry = newFolderEntry,
                    preview = null,
                    fallbackIcon = androidx.appcompat.content.res.AppCompatResources
                        .getDrawable(context, UiIcon.Folder.drawableRes)?.mutate()?.apply {
                        setTint(UiTheme.current.accent)
                    },
                    sizeText = WidgetSpanEstimator.sizeText(appSpan),
                    isWork = false,
                ),
                cardLayoutParams(),
            )
        }

        // 2. Categories in order: Android widgets (by app) -> Work widgets -> Frecency widgets.
        for (category in categories) {
            val matchingApps = category.applications.mapNotNull { app ->
                val appMatches = trimmed.isEmpty() ||
                    category.label.contains(trimmed, ignoreCase = true) ||
                    app.label.contains(trimmed, ignoreCase = true)
                val matchedProviders = if (appMatches) {
                    app.providers
                } else {
                    app.providers.filter { provider ->
                        provider.label.contains(trimmed, ignoreCase = true) ||
                            provider.description.contains(trimmed, ignoreCase = true)
                    }
                }
                if (matchedProviders.isEmpty()) null else app.copy(providers = matchedProviders)
            }
            val matchingEntries = category.entries.filter { entry ->
                trimmed.isEmpty() ||
                    category.label.contains(trimmed, ignoreCase = true) ||
                    entry.label.contains(trimmed, ignoreCase = true) ||
                    entry.description.contains(trimmed, ignoreCase = true)
            }
            if (matchingApps.isEmpty() && matchingEntries.isEmpty()) continue
            renderedAny = true

            val heading = uiSectionHeading(context, category.label).apply {
                setPadding(0, uiDp(UiSize.spacingDp[2]), 0, uiDp(UiSize.spacingDp[1]))
            }
            callbacks.onRegisterCategory(category.automationID, heading)
            listContainer.addView(heading, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            if (matchingApps.isNotEmpty()) {
                for (app in matchingApps) {
                    addApplicationGroup(app)
                }
            }
            if (matchingEntries.isNotEmpty()) {
                for (entry in matchingEntries) {
                    val span = entry.askedSpan ?: DikcizWidgetSpans.HTML.boundedBy(grid)
                    listContainer.addView(
                        createWidgetCard(
                            entry = entry,
                            preview = null,
                            fallbackIcon = category.icon,
                            sizeText = WidgetSpanEstimator.sizeText(span),
                            isWork = category.isWorkSection,
                        ),
                        cardLayoutParams(),
                    )
                }
            }
        }

        if (!renderedAny && trimmed.isNotEmpty()) {
            listContainer.addView(
                TextView(context).apply {
                    text = context.getString(R.string.dikciz_widget_picker_empty_search, trimmed)
                    applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
                    gravity = Gravity.CENTER
                    setPadding(0, uiDp(UiSize.spacingDp[4]), 0, uiDp(UiSize.spacingDp[4]))
                },
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }

        callbacks.onDeleteEmptyPage?.let { deleteAction ->
            listContainer.addView(
                UiButton.create(
                    context = context,
                    label = context.getString(R.string.dikciz_delete_empty_page),
                    kind = UiButtonKind.Quiet,
                    onClick = deleteAction,
                ),
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = uiDp(UiSize.spacingDp[3])
                },
            )
        }
    }

    private fun addApplicationGroup(app: WidgetPickerApplication) {
        val palette = UiTheme.current
        val appHeader = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, uiDp(UiSize.spacingDp[2]), 0, uiDp(UiSize.spacingDp[1]))
            contentDescription = context.getString(
                R.string.dikciz_widget_picker_application_description,
                app.label,
            )
            addView(
                ImageView(context).apply {
                    setImageDrawable(app.icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                },
                LayoutParams(uiDp(APP_HEADER_ICON_DP), uiDp(APP_HEADER_ICON_DP)).apply {
                    marginEnd = uiDp(UiSize.spacingDp[2])
                },
            )
            addView(
                TextView(context).apply {
                    text = app.label
                    applyUiType(UiTypeRole.Row, color = palette.onSurface)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (app.isWorkProfile) {
                addView(workBadgeView())
            }
        }
        callbacks.onRegisterApplication(app.packageName, appHeader)
        listContainer.addView(appHeader, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        for (provider in app.providers) {
            val span = provider.askedSpan ?: DikcizWidgetSpans.PROVIDER.boundedBy(grid)
            listContainer.addView(
                createWidgetCard(
                    entry = provider,
                    preview = provider.preview,
                    previewLayout = previewLayoutFor(provider, span),
                    fallbackIcon = app.icon,
                    sizeText = WidgetSpanEstimator.sizeText(span),
                    isWork = provider.isWorkProfile || app.isWorkProfile,
                ),
                cardLayoutParams(),
            )
        }
    }

    private fun previewLayoutFor(provider: ProviderWidgetPickerEntry, span: DikcizGridSpan): View? {
        if (provider.previewLayoutResId == 0) return null
        if (provider.automationID !in previewLayouts) {
            val packageName = provider.providerInfo.provider.packageName
            previewLayouts[provider.automationID] = ProviderPreviewFrame.create(
                context = context,
                packageName = packageName,
                layoutResId = provider.previewLayoutResId,
                span = span,
                onFailure = { errorClass -> callbacks.onPreviewLayoutFailed(packageName, errorClass) },
                remoteViews = previewRemoteViews,
            )
        }
        return previewLayouts[provider.automationID]?.also { frame ->
            (frame.parent as? ViewGroup)?.removeView(frame)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createWidgetCard(
        entry: WidgetPickerEntry,
        preview: Drawable?,
        fallbackIcon: Drawable?,
        sizeText: String,
        isWork: Boolean,
        previewLayout: View? = null,
    ): LinearLayout {
        val palette = UiTheme.current
        val card = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            val padH = uiDp(UiSize.spacingDp[2])
            val padV = uiDp(UiSize.spacingDp[2])
            setPadding(padH, padV, padH, padV)
            // A2 frame rule: surface fill + 24dp corner + 1dp divider stroke.
            background = uiSurfaceDrawable(
                fill = palette.surface,
                cornerDp = UiSize.CORNER_CARD_DP,
                stroke = palette.divider,
                ripple = uiRippleColor(palette.accent),
                strokeDp = 1,
            )
            contentDescription = buildString {
                append(entry.label)
                append(", ")
                append(sizeText)
                if (isWork) {
                    append(", ")
                    append(context.getString(R.string.dikciz_widget_picker_work_badge))
                }
                if (entry.description.isNotBlank()) {
                    append(". ")
                    append(entry.description)
                }
            }
        }

        // Preview picture (or icon)
        val previewBox = FrameLayout(context).apply {
            background = uiSurfaceDrawable(
                fill = palette.surfaceRaised,
                cornerDp = UiSize.CORNER_CARD_DP,
                stroke = palette.divider,
                strokeDp = 1,
            )
            val pad = uiDp(6)
            setPadding(pad, pad, pad, pad)
            addView(
                previewLayout ?: ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setImageDrawable(preview ?: fallbackIcon)
                },
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER,
                ),
            )
        }
        card.addView(
            previewBox,
            LayoutParams(uiDp(PREVIEW_WIDTH_DP), uiDp(PREVIEW_HEIGHT_DP)).apply {
                marginEnd = uiDp(UiSize.spacingDp[2])
            },
        )

        // Text column: name + size pill (+ work pill) + description
        val textCol = LinearLayout(context).apply {
            orientation = VERTICAL
            val topLine = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    TextView(context).apply {
                        text = entry.label
                        applyUiType(UiTypeRole.Row, color = palette.onSurface)
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(
                    TextView(context).apply {
                        text = sizeText
                        applyUiType(UiTypeRole.Label, color = palette.onSurfaceMuted)
                        val pH = uiDp(8)
                        val pV = uiDp(2)
                        setPadding(pH, pV, pH, pV)
                        background = uiSurfaceDrawable(
                            fill = palette.surfaceRaised,
                            cornerDp = UiSize.CORNER_CARD_DP,
                            stroke = palette.divider,
                            strokeDp = 1,
                        )
                    },
                    LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { marginStart = uiDp(UiSize.spacingDp[1]) },
                )
                if (isWork) {
                    addView(workBadgeView())
                }
            }
            addView(topLine, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            if (entry.description.isNotBlank()) {
                addView(
                    TextView(context).apply {
                        text = entry.description
                        applyUiType(UiTypeRole.Body, color = palette.onSurfaceMuted)
                    },
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = uiDp(2)
                    },
                )
            }
        }
        card.addView(textCol, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // Tap = place in next fitting space at asked size; hold+drag = free placement.
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        val holdTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong()
        var downX = 0f
        var downY = 0f
        var held = false
        var dragging = false
        var cancelled = false
        var holdRunnable: Runnable? = null

        fun clearHold() {
            holdRunnable?.let(card::removeCallbacks)
            holdRunnable = null
        }

        card.setOnClickListener {
            callbacks.onSelectEntry(entry)
        }
        card.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    held = false
                    dragging = false
                    cancelled = false
                    clearHold()
                    val r = Runnable {
                        held = true
                        card.parent?.requestDisallowInterceptTouchEvent(true)
                        UiHaptics.perform(card, UiHaptic.DragBegins)
                        if (callbacks.onBeginDragEntry(entry, downX, downY, card)) {
                            dragging = true
                        }
                    }
                    holdRunnable = r
                    card.postDelayed(r, holdTimeoutMs)
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging || cancelled) return@setOnTouchListener false
                    if (abs(event.rawX - downX) > touchSlop || abs(event.rawY - downY) > touchSlop) {
                        if (!held) {
                            clearHold()
                            cancelled = true
                            return@setOnTouchListener false
                        }
                    }
                    false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    clearHold()
                    card.parent?.requestDisallowInterceptTouchEvent(false)
                    if (dragging) {
                        dragging = false
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }

        callbacks.onRegisterEntry(entry, card)
        return card
    }

    private fun workBadgeView(): TextView = TextView(context).apply {
        val palette = UiTheme.current
        text = context.getString(R.string.dikciz_widget_picker_work_badge)
        applyUiType(UiTypeRole.Label, color = palette.onAccentContainer)
        val pH = uiDp(8)
        val pV = uiDp(2)
        setPadding(pH, pV, pH, pV)
        background = uiSurfaceDrawable(
            fill = palette.accentContainer,
            cornerDp = UiSize.CORNER_CARD_DP,
        )
        layoutParams = LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { marginStart = uiDp(UiSize.spacingDp[1]) }
    }

    private fun cardLayoutParams() = LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply {
        bottomMargin = uiDp(UiSize.spacingDp[1])
    }

    private companion object {
        const val APP_HEADER_ICON_DP = 24
        const val PREVIEW_WIDTH_DP = 72
        const val PREVIEW_HEIGHT_DP = 56
    }
}

/**
 * E6 Check-2 P4 reusable searchable app picker list (NO 60-app cap!).
 * Used by Category "Add apps" so every eligible app is reachable via search.
 */
internal class SearchableAppPickerView(
    context: Context,
    private val apps: List<DikcizLaunchableApp>,
    private val iconForApp: (DikcizLaunchableApp) -> Drawable?,
    private val onSelectApp: (DikcizLaunchableApp) -> Unit,
) : LinearLayout(context) {

    val searchInput: EditText
    val rowsContainer: LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
    }

    init {
        orientation = VERTICAL
        val palette = UiTheme.current
        searchInput = EditText(context).apply {
            hint = context.getString(R.string.dikciz_category_add_apps_search)
            contentDescription = context.getString(R.string.dikciz_category_add_apps_search)
            applyUiType(UiTypeRole.Row, color = palette.onSurface)
            setHintTextColor(palette.onSurfaceMuted)
            isSingleLine = true
            background = null
            minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
        }
        val searchBox = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            background = uiSearchFieldDrawable(fill = palette.surfaceRaised)
            val sidePad = uiDp(14)
            setPadding(sidePad, 0, sidePad, 0)
            addView(
                UiIcon.Search.imageView(
                    context,
                    tint = palette.onSurfaceMuted,
                    sizeDp = 20,
                    description = null,
                ),
                LayoutParams(uiDp(20), uiDp(20)).apply { marginEnd = uiDp(10) },
            )
            addView(searchInput, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        addView(
            searchBox,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = uiDp(UiSize.spacingDp[1])
            },
        )
        addView(
            rowsContainer,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                render(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        render("")
    }

    fun render(query: String) {
        rowsContainer.removeAllViews()
        val filtered = WidgetPickerFilter.filterApps(apps, query)
        if (filtered.isEmpty()) {
            rowsContainer.addView(
                TextView(context).apply {
                    text = if (apps.isEmpty()) {
                        context.getString(R.string.dikciz_category_add_apps_empty)
                    } else {
                        context.getString(R.string.dikciz_widget_picker_empty_search, query.trim())
                    }
                    applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
                    gravity = Gravity.CENTER
                    setPadding(0, uiDp(UiSize.spacingDp[3]), 0, uiDp(UiSize.spacingDp[3]))
                },
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            return
        }
        val workLabel = context.getString(R.string.dikciz_widget_picker_work_badge)
        for (app in filtered) {
            val subtitle = if (app.userSerialNumber != AppTargetKey.PERSONAL_USER_SERIAL) {
                workLabel
            } else {
                null
            }
            val row = UiRow(context).configure(
                title = app.label,
                subtitle = subtitle,
                icon = UiIcon.Add,
                onClick = { onSelectApp(app) },
            )
            iconForApp(app)?.let { drawable ->
                val iconView = row.getChildAt(0) as? ImageView
                iconView?.imageTintList = null
                iconView?.setImageDrawable(drawable)
            }
            rowsContainer.addView(row)
        }
    }
}

/** Active hold+drag session from the PL-6.6 widget picker onto Home. */
internal class WidgetPickerDrag(
    val entry: WidgetPickerEntry,
    val span: DikcizGridSpan,
    val edgeTracker: DikcizEdgeHoverTracker,
    var preview: View? = null,
    var lastRawX: Float = 0f,
    var lastRawY: Float = 0f,
    var originRawX: Float = 0f,
    var originRawY: Float = 0f,
    var lastPlanDetails: DropPlanDetails? = null,
)

/**
 * Shows the PL-6.6 full-screen searchable widget picker inside [UiOverlayHost]
 * (P-10 single floating layer, zero AlertDialog).
 */
internal fun DikcizHomeActivity.showWidgetPickerHost(
    target: WidgetInsertionTarget,
    deletablePage: HomePage? = null,
    initialQuery: String = "",
) {
    val targetPage = homeConfiguration?.pages?.firstOrNull { it.id == target.pageID } ?: return
    if (targetPage.locked) {
        layoutMutationBlocked(target.pageID)
        return
    }
    val host = overlayHostOrNull() ?: return
    val grid = nativeGrid()
    val density = resources.displayMetrics.density
    val cellW = if (widgetContainer.width > 0 && grid.columns > 0) {
        (widgetContainer.width / grid.columns) / density
    } else {
        48f
    }
    val cellH = if (widgetContainer.height > 0 && grid.rows > 0) {
        (widgetContainer.height / grid.rows) / density
    } else {
        88f
    }
    val packages = loadHtmlWidgetPickerPackages()
    val categories = widgetPickerCatalogue.widgetPickerCategories(
        htmlPackages = packages,
        grid = grid,
        cellWidthDp = cellW,
        cellHeightDp = cellH,
    )
    val pickerID = widgetPickerSemanticID(target.pageID)
    val pageFull = isPageFull(targetPage)
    var entry: UiOverlayHost.Entry? = null
    fun dismissPicker(animate: Boolean = true) {
        entry?.let { host.dismiss(it, animate = animate) }
        entry = null
    }

    val pickerView = WidgetPickerView(
        context = this,
        categories = categories,
        grid = grid,
        isPageFull = pageFull,
        initialQuery = initialQuery,
        callbacks = WidgetPickerCallbacks(
            onClose = { dismissPicker() },
            onSelectEntry = { picked ->
                dismissPicker(animate = false)
                placeWidgetPickerEntry(target, picked)
            },
            onBeginDragEntry = { picked, rawX, rawY, _ ->
                val started = beginWidgetPickerDrag(picked, rawX, rawY)
                if (started) {
                    dismissPicker(animate = false)
                }
                started
            },
            onDeleteEmptyPage = if (deletablePage?.widgets?.isEmpty() == true) {
                {
                    dismissPicker(animate = false)
                    deletePage(deletablePage)
                }
            } else {
                null
            },
            onRegisterSearch = { view ->
                registerWidgetPickerAutomationView(pickerSearchSemanticID(pickerID), view)
            },
            onRegisterPageFull = { view ->
                registerWidgetPickerAutomationView(pickerPageFullSemanticID(pickerID), view)
            },
            onRegisterCategory = { categoryId, view ->
                registerWidgetPickerAutomationView(pickerCategorySemanticID(pickerID, categoryId), view)
            },
            onRegisterApplication = { pkg, view ->
                registerWidgetPickerAutomationView(pickerApplicationSemanticID(pickerID, pkg), view)
            },
            onRegisterEntry = { picked, view ->
                registerWidgetPickerAutomationView(pickerEntrySemanticID(pickerID, picked), view)
            },
            onClearViews = { clearPrimaryWidgetPickerAutomationViews() },
            onPreviewLayoutFailed = { packageName, errorClass ->
                dikcizLogger.warn(
                    "widget_picker_preview_unavailable",
                    mapOf("component_package" to packageName, "error_class" to errorClass),
                )
            },
        ),
    )

    // Full-screen card inside the single UiOverlayHost layer.
    pickerView.layoutParams = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
    )
    entry = host.showFullScreenPanel(
        panel = pickerView,
        name = getString(R.string.dikciz_widget_picker_title),
        onDismiss = { clearPrimaryWidgetPickerAutomationViews() },
    ).also { it.closesOnHome = true }
    dikcizLogger.info(
        DikcizHomeActivity.EVENT_WIDGET_PICKER_OPENED,
        mapOf(DikcizHomeActivity.FIELD_INSERTION_TARGET to target::class.simpleName.orEmpty()),
    )
    publishAutomationUIRendered()
}

/** Places a chosen widget picker entry (next free cell at asked size, or [target.exactCell]). */
internal fun DikcizHomeActivity.placeWidgetPickerEntry(
    target: WidgetInsertionTarget,
    entry: WidgetPickerEntry,
) {
    when (entry) {
        is NewFolderWidgetPickerEntry -> addNewFolderWidget(target)
        is NativeWidgetPickerEntry -> when (entry.type) {
            NativeWidgetType.Html -> addEmptyHtmlWidget(target)
            NativeWidgetType.Suggestions -> addSuggestionsWidget(target)
        }
        is HtmlWidgetPickerEntry -> {
            if (target.exactCell != null) {
                addHtmlWidget(target, entry.packageValue)
            } else {
                showHtmlWidgetPackagePreview(target, entry.packageValue)
            }
        }
        is ProviderWidgetPickerEntry -> beginProviderWidgetAddition(target, entry.providerInfo)
        is org.fossify.home.dikciz.AppWidgetPickerEntry -> addAppShortcut(target, entry.application)
    }
}

/**
 * Opens a searchable app sheet to choose the first app for a new folder
 * (`AppGroupLimits.MINIMUM_COMPONENTS == 1`), inserts the folder at [target]
 * (preserving [target.exactCell] when dragged), names it after its category or
 * "Folder", and opens [FolderPanelView] with the name selected for typing.
 */
internal fun DikcizHomeActivity.addNewFolderWidget(target: WidgetInsertionTarget): Boolean {
    val host = overlayHostOrNull() ?: return false
    val apps = launchableApps()
    if (apps.isEmpty()) {
        DikcizMessages.show(this, R.string.dikciz_app_group_unavailable)
        return false
    }
    lateinit var sheetEntry: UiOverlayHost.Entry
    val iconPx = densityPixels(UiSize.LINE_ICON_DP)
    val picker = SearchableAppPickerView(
        context = this,
        apps = apps,
        iconForApp = { app -> appIconCache.icon(app.targetKey(), iconPx) },
        onSelectApp = { firstApp ->
            host.dismiss(sheetEntry, animate = false)
            createFolderWithFirstApp(target, firstApp)
        },
    )
    sheetEntry = org.fossify.home.dikciz.ui.overlay.UiSheet.show(
        host = host,
        title = getString(R.string.dikciz_widget_picker_new_folder),
        content = picker,
    )
    return true
}

internal fun DikcizHomeActivity.createFolderWithFirstApp(
    target: WidgetInsertionTarget,
    firstApp: DikcizLaunchableApp,
): Boolean {
    val component = firstApp.targetKey().serializedKey()
    val title = defaultNewFolderTitle(listOf(component))
    val widgetID = newWidgetIDOrShowError(title) ?: return false
    val span = DikcizWidgetSpans.app(nativeGrid())
    val cell = target.exactCell ?: DikcizGridRectangle(0, 0, span.columnSpan, span.rowSpan)
    val folder = AppGroupHomeWidget(
        id = widgetID,
        title = title,
        components = listOf(component),
        enabled = true,
        cell = cell,
    )
    val inserted = insertWidget(target, folder)
    if (inserted) {
        val created = homeConfiguration?.pages?.firstOrNull { it.id == target.pageID }
            ?.findWidget(widgetID) as? AppGroupHomeWidget
        if (created != null) {
            showAppGroupContents(created, startRenaming = true)
        }
    }
    return inserted
}

/** Starts free-placement drag of a widget picker item through the ONE drag controller (PL-6.6). */
@SuppressLint("RtlHardcoded")
internal fun DikcizHomeActivity.beginWidgetPickerDrag(
    entry: WidgetPickerEntry,
    rawX: Float,
    rawY: Float,
): Boolean {
    if (dragState.widgetPickerDrag != null || dragState.externalDrag != null) return false
    dragBlockedState()?.let { blocked ->
        if (blocked != BlockedState.PageLocked) {
            if (blocked != BlockedState.DropSaving) {
                showDragBlockedNotice(blocked)
            }
            return false
        }
    }
    val grid = nativeGrid()
    val span = (entry.askedSpan ?: when (entry) {
        is NewFolderWidgetPickerEntry -> DikcizWidgetSpans.app(grid)
        is ProviderWidgetPickerEntry -> DikcizWidgetSpans.PROVIDER.boundedBy(grid)
        is HtmlWidgetPickerEntry -> entry.packageValue.defaultSpan.boundedBy(grid)
        is NativeWidgetPickerEntry -> when (entry.type) {
            NativeWidgetType.Html -> DikcizWidgetSpans.HTML.boundedBy(grid)
            NativeWidgetType.Suggestions -> DikcizWidgetSpans.SUGGESTIONS.boundedBy(grid)
        }
        is org.fossify.home.dikciz.AppWidgetPickerEntry -> DikcizWidgetSpans.app(grid)
    }).boundedBy(grid)

    val began = beginDragSession(DragOwner.EXTERNAL_APP, entry.automationID) {
        cancelWidgetPickerDrag()
    }
    if (!began) return false
    clearWholeWidgetHold()
    val drag = WidgetPickerDrag(
        entry = entry,
        span = span,
        edgeTracker = DikcizEdgeHoverTracker(dragTuning()),
        lastRawX = rawX,
        lastRawY = rawY,
        originRawX = rawX,
        originRawY = rawY,
    )
    dragState.widgetPickerDrag = drag

    val root = findViewById<FrameLayout>(R.id.dikciz_home_root)
    if (root != null) {
        val palette = UiTheme.current
        val ghost = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pad = uiDp(12)
            setPadding(pad, uiDp(8), pad, uiDp(8))
            background = uiSurfaceDrawable(
                fill = palette.surfaceRaised,
                cornerDp = UiSize.CORNER_CARD_DP,
                stroke = palette.accent,
                strokeDp = 2,
            )
            addView(
                TextView(this@beginWidgetPickerDrag).apply {
                    text = "${entry.label}  ${WidgetSpanEstimator.sizeText(span)}"
                    applyUiType(UiTypeRole.Row, color = palette.onSurface)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
        }
        root.addView(
            ghost,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.LEFT,
            ),
        )
        drag.preview = ghost
        animateDragLift(ghost, lifted = true)
    }
    widgetContainer.isGridGuideVisible = true
    updateWidgetPickerDrag(rawX, rawY)
    return true
}

internal fun DikcizHomeActivity.updateWidgetPickerDrag(rawX: Float, rawY: Float) {
    val drag = dragState.widgetPickerDrag ?: return
    drag.lastRawX = rawX
    drag.lastRawY = rawY
    val root = findViewById<FrameLayout>(R.id.dikciz_home_root)
    if (root != null) {
        val loc = IntArray(2)
        root.getLocationOnScreen(loc)
        drag.preview?.let { preview ->
            val w = preview.width.takeIf { it > 0 } ?: uiDp(160)
            val h = preview.height.takeIf { it > 0 } ?: uiDp(48)
            preview.translationX = rawX - loc[0] - w / 2f
            preview.translationY = rawY - loc[1] - h / 2f
        }
    }
    updateDragEdgeHover(
        tracker = drag.edgeTracker,
        rawX = rawX,
        rawY = rawY,
        suppressTopEdge = false,
    )
    val details = widgetPickerDropPlanDetailed(drag, committing = false)
    drag.lastPlanDetails = details
    widgetContainer.dropPreview = when (val plan = details.plan) {
        is DropPlan.MoveToCell -> GridDropPreview.Fits(plan.cell)
        is DropPlan.Rejected -> details.candidateCell?.let(GridDropPreview::NoFit)
        else -> null
    }
}

internal fun DikcizHomeActivity.widgetPickerDropPlanDetailed(
    drag: WidgetPickerDrag,
    committing: Boolean,
): DropPlanDetails {
    val configuration = homeConfiguration
        ?: return DropPlanDetails(DropPlan.Rejected(DropRejection.OutOfBounds), requiredSpan = drag.span)
    val pendingEmpty = dragState.pendingEmptyPage
    val page = configuration.selectedPage()
        ?: return DropPlanDetails(DropPlan.Rejected(DropRejection.OutOfBounds), requiredSpan = drag.span)
    val dropPage = if (pendingEmpty != null) {
        DropPage(
            index = VIRTUAL_EMPTY_PAGE_INDEX,
            grid = nativeGrid(),
            items = emptyList(),
            locked = false,
        )
    } else {
        dragDropPage(page, configuration.pages.indexOf(page), source = null)
    }
    val (col, row) = dragPointerCell(drag.lastRawX, drag.lastRawY)
    return DikcizDropPlanner.planDetailed(
        DropRequest(
            dragged = DraggedDropItem(id = null, span = drag.span),
            page = dropPage,
            pointerColumn = col,
            pointerRow = row,
            grabColumnOffset = drag.span.columnSpan / 2,
            grabRowOffset = drag.span.rowSpan / 2,
            blocked = dragBlockedState()?.takeIf { it != BlockedState.PageLocked },
            committing = committing,
        ),
        dragTuning(),
    )
}

internal fun DikcizHomeActivity.finishWidgetPickerDrag() {
    val drag = dragState.widgetPickerDrag ?: return
    val pendingEmpty = dragState.pendingEmptyPage
    val details = widgetPickerDropPlanDetailed(drag, committing = true)
    val plan = details.plan
    val rejected = plan !is DropPlan.MoveToCell
    clearWidgetPickerDrag(
        animateReturn = rejected,
        restorePendingCanvas = rejected || pendingEmpty == null,
    )
    endDragSession()
    when (plan) {
        is DropPlan.MoveToCell -> {
            if (pendingEmpty != null && plan.pageIndex == VIRTUAL_EMPTY_PAGE_INDEX) {
                placeWidgetPickerEntryOnNewPage(drag.entry, pendingEmpty, plan.cell)
            } else {
                val page = homeConfiguration?.pages?.getOrNull(plan.pageIndex)
                if (page == null) {
                    showDropRejection(details)
                } else {
                    UiHaptics.perform(window.decorView, UiHaptic.Done)
                    placeWidgetPickerEntry(
                        WidgetInsertionTarget(page.id, page.widgets.size, exactCell = plan.cell),
                        drag.entry,
                    )
                }
            }
        }
        else -> showDropRejection(details)
    }
}

private fun DikcizHomeActivity.placeWidgetPickerEntryOnNewPage(
    entry: WidgetPickerEntry,
    pending: PendingDragPage,
    cell: DikcizGridRectangle,
) {
    val pageTitle = getString(R.string.dikciz_new_page)
    val created = updateConfiguration { current ->
        org.fossify.home.dikciz.home.PageOverviewModel.createPageAt(
            configuration = current,
            column = pending.position.column,
            row = pending.position.row,
            id = pending.id,
            title = pageTitle,
        )?.copy(selectedPageID = pending.id) ?: current
    }
    if (!created) {
        renderConfiguration()
        return
    }
    UiHaptics.perform(window.decorView, UiHaptic.Done)
    placeWidgetPickerEntry(
        WidgetInsertionTarget(pending.id, 0, exactCell = cell),
        entry,
    )
}

internal fun DikcizHomeActivity.cancelWidgetPickerDrag() {
    if (dragState.widgetPickerDrag == null) return
    clearWidgetPickerDrag(animateReturn = true, restorePendingCanvas = true)
    endDragSession()
}

internal fun DikcizHomeActivity.clearWidgetPickerDrag(
    animateReturn: Boolean = false,
    restorePendingCanvas: Boolean = true,
) {
    val drag = dragState.widgetPickerDrag ?: return
    dragState.widgetPickerDrag = null
    clearDragEdgeHover()
    discardPendingEmptyPage(restoreRealCanvas = restorePendingCanvas)
    val preview = drag.preview
    drag.preview = null
    if (preview != null) {
        val reduced = UiMotion.reducedMotion(this)
        if (animateReturn && !reduced && preview.isAttachedToWindow) {
            preview.animate()
                .alpha(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(UiMotion.OUT_MS)
                .setInterpolator(UiMotion.outInterpolator)
                .withEndAction { (preview.parent as? ViewGroup)?.removeView(preview) }
                .start()
        } else {
            preview.animate().cancel()
            (preview.parent as? ViewGroup)?.removeView(preview)
        }
    }
    widgetContainer.isGridGuideVisible = false
    widgetContainer.dropPreview = null
}
