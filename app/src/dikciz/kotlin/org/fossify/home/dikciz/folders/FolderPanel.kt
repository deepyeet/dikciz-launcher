package org.fossify.home.dikciz.folders

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizDots
import org.fossify.home.dikciz.dotApp
import org.fossify.home.dikciz.AppGroupHomeWidget
import org.fossify.home.dikciz.AppGroupLimits
import org.fossify.home.dikciz.DikcizAppCategory
import org.fossify.home.dikciz.DikcizLaunchableApp
import org.fossify.home.dikciz.DikcizOpeningOrigin
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiLabel
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.ensureTouchTarget
import org.fossify.home.dikciz.ui.overlay.CappedScrollView
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiIconButtonDrawable
import org.fossify.home.dikciz.ui.uiRippleColor
import org.fossify.home.dikciz.ui.uiRowFeedbackDrawable
import org.fossify.home.dikciz.ui.uiSurfaceDrawable

/**
 * Pure folder naming and membership rules (PL-6.5a): no Android types.
 */
internal object FolderNaming {
    /**
     * Names a new folder after the first common category containing every
     * member component (matched by serialized key or package name), or
     * [fallbackTitle] ("Folder") when no single category covers them all.
     */
    fun defaultName(
        components: List<String>,
        categories: List<DikcizAppCategory>,
        fallbackTitle: String = "Folder",
    ): String {
        if (components.isEmpty()) return fallbackTitle
        val packages = components.map { it.substringBefore('/') }
        val common = categories.firstOrNull { category ->
            category.title.isNotBlank() &&
                components.indices.all { idx ->
                    components[idx] in category.memberKeys ||
                        packages[idx] in category.packages
                }
        }
        return common?.title?.trim()?.takeIf(String::isNotEmpty) ?: fallbackTitle
    }

    /** True when removing one member from a folder of [currentCount] dissolves it. */
    fun willDissolveAfterRemoval(currentCount: Int): Boolean = currentCount <= 2

    /** Reorders [components] in Own-order mode; no-op if out of bounds or unchanged. */
    fun reorder(
        components: List<String>,
        fromIndex: Int,
        toIndex: Int,
    ): List<String> {
        if (fromIndex !in components.indices ||
            toIndex !in components.indices ||
            fromIndex == toIndex
        ) {
            return components
        }
        return components.toMutableList().apply {
            val moved = removeAt(fromIndex)
            add(toIndex, moved)
        }
    }
}

/**
 * Shared kit header for BOTH Home folders (PL-6.5a) and Category expanded
 * folders (E6 check-2 P3): optional kit Back button (48dp), DialogTitle
 * (tappable for inline rename when [onRename] is provided), and optional
 * Own order / By use toggle pill.
 */
internal class FolderPanelHeaderView(
    context: Context,
    title: String,
    countBadge: Int? = null,
    private val canRename: Boolean = false,
    private val startRenaming: Boolean = false,
    private val onBack: (() -> Unit)? = null,
    private val onRename: ((String) -> Unit)? = null,
    initialByUse: Boolean? = null,
    private val canToggleOrder: Boolean = false,
    private val onToggleOrder: ((Boolean) -> Unit)? = null,
) : LinearLayout(context) {

    var currentTitle: String = title
        private set

    var byUse: Boolean = initialByUse ?: true
        private set

    val titleView: TextView
    val renameField: EditText
    val renameConfirmButton: View
    val orderToggleButton: TextView?

    private var renaming: Boolean = false

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val palette = UiTheme.current

        if (onBack != null) {
            val backButton = FrameLayout(context).apply {
                isClickable = true
                isFocusable = true
                ensureTouchTarget()
                background = uiIconButtonDrawable()
                contentDescription = context.getString(R.string.dikciz_folder_close)
                addView(
                    UiIcon.ArrowBack.imageView(context, tint = palette.onSurface),
                    FrameLayout.LayoutParams(
                        uiDp(UiSize.LINE_ICON_DP),
                        uiDp(UiSize.LINE_ICON_DP),
                        Gravity.CENTER,
                    ),
                )
                setOnClickListener { onBack.invoke() }
            }
            addView(
                backButton,
                LayoutParams(uiDp(UiSize.TOUCH_TARGET_DP), uiDp(UiSize.TOUCH_TARGET_DP)).apply {
                    marginEnd = uiDp(UiSize.spacingDp[0])
                },
            )
        }

        titleView = TextView(context).apply {
            text = if (countBadge != null) "$title  $countBadge" else title
            applyUiType(UiTypeRole.DialogTitle, color = palette.onSurface)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            gravity = Gravity.CENTER_VERTICAL
            val padH = uiDp(UiSize.spacingDp[1])
            setPadding(padH, uiDp(UiSize.spacingDp[0]), padH, uiDp(UiSize.spacingDp[0]))
            if (canRename && onRename != null) {
                isClickable = true
                isFocusable = true
                background = uiRowFeedbackDrawable()
                contentDescription = context.getString(R.string.frecency_hold_rename) + ": " + title
                setOnClickListener { enterRenameMode() }
            }
        }

        renameField = EditText(context).apply {
            setText(title)
            hint = context.getString(R.string.dikciz_folder_rename_hint)
            applyUiType(UiTypeRole.DialogTitle, color = palette.onSurface)
            setHintTextColor(palette.onSurfaceMuted)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_DONE
            minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            val padH = uiDp(UiSize.spacingDp[2])
            setPadding(padH, uiDp(UiSize.spacingDp[1]), padH, uiDp(UiSize.spacingDp[1]))
            // A2 rule: outline belongs on text fields.
            background = uiSurfaceDrawable(
                fill = palette.surfaceRaised,
                cornerDp = UiSize.CORNER_CARD_DP,
                stroke = palette.outline,
                strokeDp = 1,
            )
            visibility = GONE
            setOnEditorActionListener { _, actionId, event ->
                val isEnter = event?.keyCode == KeyEvent.KEYCODE_ENTER &&
                    event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_DONE || isEnter) {
                    commitRename()
                    true
                } else {
                    false
                }
            }
        }

        renameConfirmButton = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            ensureTouchTarget()
            background = uiIconButtonDrawable()
            contentDescription = context.getString(R.string.dikciz_page_overview_rename_save)
            visibility = GONE
            addView(
                UiIcon.Check.imageView(context, tint = palette.accent),
                FrameLayout.LayoutParams(
                    uiDp(UiSize.LINE_ICON_DP),
                    uiDp(UiSize.LINE_ICON_DP),
                    Gravity.CENTER,
                ),
            )
            setOnClickListener { commitRename() }
        }

        val titleSlot = FrameLayout(context).apply {
            addView(
                titleView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL,
                ),
            )
            addView(
                renameField,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL,
                ),
            )
        }
        addView(
            titleSlot,
            LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        addView(
            renameConfirmButton,
            LayoutParams(uiDp(UiSize.TOUCH_TARGET_DP), uiDp(UiSize.TOUCH_TARGET_DP)),
        )

        orderToggleButton = if (initialByUse != null && onToggleOrder != null) {
            TextView(context).apply {
                gravity = Gravity.CENTER
                minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
                val padH = uiDp(UiSize.spacingDp[2])
                setPadding(padH, uiDp(UiSize.spacingDp[1]), padH, uiDp(UiSize.spacingDp[1]))
                isClickable = canToggleOrder
                isFocusable = canToggleOrder
                isEnabled = canToggleOrder
                alpha = if (canToggleOrder) 1f else 0.55f
                setOnClickListener {
                    if (!canToggleOrder) return@setOnClickListener
                    byUse = !byUse
                    updateOrderToggleStyle(this)
                    UiHaptics.perform(
                        this,
                        if (byUse) UiHaptic.SwitchOn else UiHaptic.SwitchOff,
                    )
                    onToggleOrder.invoke(byUse)
                }
                updateOrderToggleStyle(this)
            }.also { toggle ->
                addView(
                    toggle,
                    LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        marginStart = uiDp(UiSize.spacingDp[1])
                    },
                )
            }
        } else {
            null
        }

        if (startRenaming && canRename && onRename != null) {
            enterRenameMode()
        }
    }

    private fun updateOrderToggleStyle(toggle: TextView) {
        val palette = UiTheme.current
        val labelRes = if (byUse) {
            R.string.dikciz_folder_order_by_use
        } else {
            R.string.dikciz_folder_order_own
        }
        toggle.text = context.getString(labelRes)
        // A2/A5 rule: accentContainer when By use is active; surface + outline when Own order.
        if (byUse) {
            toggle.applyUiType(UiTypeRole.Label, color = palette.onAccentContainer)
            toggle.background = uiSurfaceDrawable(
                fill = palette.accentContainer,
                cornerDp = UiSize.CORNER_CARD_DP,
                ripple = uiRippleColor(palette.accent),
            )
        } else {
            toggle.applyUiType(UiTypeRole.Label, color = palette.onSurface)
            toggle.background = uiSurfaceDrawable(
                fill = palette.surface,
                cornerDp = UiSize.CORNER_CARD_DP,
                stroke = palette.outline,
                ripple = uiRippleColor(palette.accent),
                strokeDp = 1,
            )
        }
        ViewCompat.setStateDescription(toggle, toggle.text)
    }

    fun enterRenameMode() {
        if (renaming) return
        renaming = true
        titleView.visibility = GONE
        renameField.visibility = VISIBLE
        renameConfirmButton.visibility = VISIBLE
        renameField.setText(currentTitle)
        renameField.requestFocus()
        // PL-6.5a: name selected for immediate typing.
        renameField.selectAll()
    }

    fun commitRename() {
        if (!renaming) return
        val edited = renameField.text?.toString()?.trim().orEmpty()
        renaming = false
        renameField.visibility = GONE
        renameConfirmButton.visibility = GONE
        titleView.visibility = VISIBLE
        if (edited.isNotEmpty() && edited != currentTitle) {
            currentTitle = edited
            titleView.text = edited
            onRename?.invoke(edited)
        }
    }

    val isRenaming: Boolean get() = renaming
}

/**
 * PL-6.5a kit folder panel:
 * - A2 frame rule: surface fill, 24dp corner (CORNER_MENU_DP), 1dp divider stroke
 * - Header: DialogTitle (tap to rename, name selected for typing when newly created)
 *   + Own order / By use toggle pill
 * - Body: 48dp icons + two-line UiLabel in 4-column grid up to 32 apps, scrollable
 *   via CappedScrollView so height follows text (P-9).
 */
internal class FolderPanelView(
    context: Context,
    title: String,
    initialByUse: Boolean,
    canEdit: Boolean,
    startRenaming: Boolean = false,
    onRename: (String) -> Unit,
    onToggleOrder: (Boolean) -> Unit,
    onClose: () -> Unit,
) : LinearLayout(context) {

    data class MemberEntry(
        val app: DikcizLaunchableApp,
        val component: String,
        val icon: Drawable,
        val showLabel: Boolean,
    )

    val header: FolderPanelHeaderView
    val gridContainer: LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
    }
    val memberViews: MutableList<Pair<MemberEntry, View>> = mutableListOf()

    private val scrollView: CappedScrollView

    init {
        orientation = VERTICAL
        val palette = UiTheme.current
        // A2 frame rule: card on wallpaper = 1dp divider stroke, corner 24dp.
        background = uiSurfaceDrawable(
            fill = palette.surface,
            cornerDp = UiSize.CORNER_MENU_DP,
            stroke = palette.divider,
            strokeDp = 1,
        )
        elevation = uiDp(UiSize.ELEVATION_MENU_DP).toFloat()
        val pad = uiDp(UiSize.SCREEN_MARGIN_DP)
        setPadding(pad, uiDp(UiSize.spacingDp[2]), pad, pad)
        isClickable = true

        header = FolderPanelHeaderView(
            context = context,
            title = title,
            canRename = canEdit,
            startRenaming = startRenaming,
            onBack = onClose,
            onRename = onRename,
            initialByUse = initialByUse,
            canToggleOrder = canEdit,
            onToggleOrder = onToggleOrder,
        )
        addView(
            header,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        addView(
            View(context).apply {
                setBackgroundColor(palette.divider)
            },
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, uiDp(1)).apply {
                topMargin = uiDp(UiSize.spacingDp[1])
                bottomMargin = uiDp(UiSize.spacingDp[2])
            },
        )

        scrollView = CappedScrollView(
            context,
            maxHeightPx = 0,
            maxHeightProvider = {
                val hostHeight = (parent as? View)?.let { p ->
                    val available = p.height - p.paddingTop - p.paddingBottom
                    if (available > 0) available else null
                } ?: context.resources.displayMetrics.heightPixels
                val proportional = (hostHeight * UiSize.SHEET_MAX_HEIGHT_FRACTION * 0.68f).toInt()
                val headerReserve = uiDp(FOLDER_HEADER_CHROME_DP)
                minOf(
                    proportional.coerceAtLeast(uiDp(UiSize.TOUCH_TARGET_DP * 2)),
                    (hostHeight - headerReserve).coerceAtLeast(uiDp(UiSize.TOUCH_TARGET_DP * 2)),
                )
            },
        ).apply {
            isVerticalScrollBarEnabled = false
            addView(
                gridContainer,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        addView(
            scrollView,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
    }

    /** Populates up to 32 apps in a 4-column grid of 48dp icons + two-line UiLabel. */
    fun bindMembers(
        members: List<MemberEntry>,
        columns: Int = DEFAULT_COLUMNS,
        onTap: (MemberEntry) -> Unit,
        onBindMemberView: (index: Int, entry: MemberEntry, view: View) -> Unit = { _, _, _ -> },
    ) {
        gridContainer.removeAllViews()
        memberViews.clear()
        val capped = members.take(AppGroupLimits.MAXIMUM_COMPONENTS)
        if (capped.isEmpty()) {
            gridContainer.addView(
                TextView(context).apply {
                    text = context.getString(R.string.dikciz_app_group_unavailable)
                    applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
                    gravity = Gravity.CENTER
                    setPadding(0, uiDp(UiSize.spacingDp[3]), 0, uiDp(UiSize.spacingDp[3]))
                },
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            return
        }
        val cols = columns.coerceIn(1, MAX_COLUMNS)
        val iconPx = uiDp(UiSize.ICON_STANDARD_DP) // PL-6.5a: 48dp icons
        val gapPx = uiDp(UiSize.spacingDp[0])
        val cellPadV = uiDp(UiSize.spacingDp[1])
        val palette = UiTheme.current
        var idx = 0
        capped.chunked(cols).forEach { rowItems ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.TOP
            }
            for (slot in 0 until cols) {
                val entry = rowItems.getOrNull(slot)
                if (entry == null) {
                    row.addView(View(context), LayoutParams(0, 1, 1f))
                } else {
                    val itemIndex = idx++
                    val cell = LinearLayout(context).apply {
                        orientation = VERTICAL
                        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                        isClickable = true
                        isFocusable = true
                        setPadding(gapPx, cellPadV, gapPx, cellPadV)
                        background = uiRowFeedbackDrawable()
                        contentDescription = entry.app.label
                        val iconView = ImageView(context).apply {
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            setImageDrawable(entry.icon)
                        }
                        addView(iconView, LayoutParams(iconPx, iconPx))
                        DikcizDots.bind(this, listOf(entry.app.targetKey().dotApp), iconView)
                        if (entry.showLabel) {
                            addView(
                                UiLabel(context).apply {
                                    // PL-6.5a + A4: two-line names, top-aligned, onSurface inside panel.
                                    configure(
                                        name = entry.app.label,
                                        allowSecondLine = true,
                                        color = palette.onSurface,
                                        shadow = false,
                                    )
                                },
                                LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                ).apply {
                                    topMargin = uiDp(UiSize.spacingDp[0])
                                },
                            )
                        }
                        setOnClickListener { view -> DikcizOpeningOrigin.from(view) { onTap(entry) } }
                    }
                    onBindMemberView(itemIndex, entry, cell)
                    memberViews += entry to cell
                    row.addView(
                        cell,
                        LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                }
            }
            gridContainer.addView(
                row,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
    }

    /** Returns the member index whose cell contains screen point ([rawX], [rawY]), or -1. */
    fun memberIndexAt(rawX: Float, rawY: Float): Int {
        val loc = IntArray(2)
        for (i in memberViews.indices) {
            val view = memberViews[i].second
            view.getLocationOnScreen(loc)
            if (rawX >= loc[0] && rawX <= loc[0] + view.width &&
                rawY >= loc[1] && rawY <= loc[1] + view.height
            ) {
                return i
            }
        }
        return -1
    }

    companion object {
        const val DEFAULT_COLUMNS = 4
        const val MAX_COLUMNS = 5
        private const val FOLDER_HEADER_CHROME_DP = 120
    }
}
