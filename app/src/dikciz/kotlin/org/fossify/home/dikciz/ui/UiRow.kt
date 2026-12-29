package org.fossify.home.dikciz.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import org.fossify.home.R

/**
 * The five fixed right ends of a row (plan 1.7): arrow opens
 * a screen in Frecency, switch toggles, value opens a
 * choice, outside arrow leaves Frecency, nothing acts at
 * once.
 */
internal enum class UiRowTrailing {
    Arrow,
    Switch,
    Value,
    OutsideArrow,
    Nothing,
}

/**
 * The kit row, replacing 8+ row types. Text wraps, nothing
 * is cut; height follows the text with a 48dp floor. The
 * vertical padding sits on the text, not the row, so a
 * 48dp switch does not make the row taller. The whole row
 * is one TalkBack stop with a composed description (P-6).
 */
internal class UiRow(context: Context) : LinearLayout(context) {
    private val titleView = TextView(context)
    private val subtitleView = TextView(context)
    private val valueView = TextView(context)
    private val switchView = UiSwitchView(context)

    private var descriptionBase: String = ""

    var trailing: UiRowTrailing = UiRowTrailing.Nothing
        private set
    var switchChecked: Boolean
        get() = switchView.checked
        set(value) {
            switchView.checked = value
            if (trailing == UiRowTrailing.Switch) {
                ViewCompat.setStateDescription(this, spokenState(value))
            }
        }

    private fun spokenState(checked: Boolean): String = context.getString(
        if (checked) R.string.dikciz_spoken_on else R.string.dikciz_spoken_off,
    )

    private fun syncReadOnlyAccessibility(readOnly: Boolean) {
        ViewCompat.setScreenReaderFocusable(this, readOnly)
        val childImportance = if (readOnly) {
            IMPORTANT_FOR_ACCESSIBILITY_NO
        } else {
            IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
        titleView.importantForAccessibility = childImportance
        subtitleView.importantForAccessibility = childImportance
        valueView.importantForAccessibility = childImportance
    }

    override fun setClickable(clickable: Boolean) {
        super.setClickable(clickable)
        if (!clickable && !isLongClickable) {
            isFocusable = false
            syncReadOnlyAccessibility(true)
        } else if (clickable) {
            syncReadOnlyAccessibility(false)
        }
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (trailing == UiRowTrailing.Switch) {
            info.className = Switch::class.java.name
            info.isCheckable = true
            info.isChecked = switchView.checked
            AccessibilityNodeInfoCompat.wrap(info).stateDescription =
                spokenState(switchView.checked)
        }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = uiDp(UiSize.TOUCH_TARGET_DP)
        val horizontal = uiDp(UiSize.SCREEN_MARGIN_DP)
        setPadding(horizontal, 0, horizontal, 0)
        isClickable = true
        isFocusable = true
    }

    fun configure(
        title: CharSequence,
        subtitle: CharSequence? = null,
        icon: UiIcon? = null,
        iconDrawable: android.graphics.drawable.Drawable? = null,
        iconSizeDp: Int = UiSize.LINE_ICON_DP,
        trailing: UiRowTrailing = UiRowTrailing.Nothing,
        value: CharSequence? = null,
        switchChecked: Boolean = false,
        destructive: Boolean = false,
        onClick: (() -> Unit)? = null,
        onSwitchChanged: ((Boolean) -> Unit)? = null,
        opens: Boolean = true,
        readOnly: Boolean = false,
    ): UiRow {
        // A switch row flips itself and reports through
        // onSwitchChanged; an onClick as well flips the
        // caller's state back (D29-3, the Review
        // suggestions sheet could not be unticked).
        require(
            trailing != UiRowTrailing.Switch || onClick == null,
        ) { "Switch rows report through onSwitchChanged" }
        // Reconfiguring a recycled row: the reusable views
        // sit inside last time's text column, which
        // removeAllViews does not reach.
        listOf(titleView, subtitleView, valueView, switchView)
            .forEach { child ->
                (child.parent as? android.view.ViewGroup)
                    ?.removeView(child)
            }
        removeAllViews()
        this.trailing = trailing
        val palette = UiTheme.current
        background = uiSurfaceDrawable(
            fill = Color.TRANSPARENT,
            cornerDp = UiSize.CORNER_CARD_DP,
            ripple = uiRippleColor(palette.accent),
        )
        if (iconDrawable != null) {
            val iconView = android.widget.ImageView(context).apply {
                setImageDrawable(iconDrawable)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            iconView.layoutParams = LayoutParams(
                uiDp(iconSizeDp),
                uiDp(iconSizeDp),
            ).apply { marginEnd = uiDp(UiSize.spacingDp[3]) }
            addView(iconView)
        } else if (icon != null) {
            val iconView = icon.imageView(
                context,
                tint = if (destructive) {
                    palette.error
                } else {
                    palette.onSurface
                },
            )
            iconView.layoutParams = LayoutParams(
                uiDp(UiSize.LINE_ICON_DP),
                uiDp(UiSize.LINE_ICON_DP),
            ).apply { marginEnd = uiDp(UiSize.spacingDp[3]) }
            addView(iconView)
        }
        val textPadding = uiDp(UiSize.spacingDp[2])
        val texts = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            setPadding(0, textPadding, 0, textPadding)
        }
        titleView.apply {
            text = title
            applyUiType(
                UiTypeRole.Row,
                color = if (destructive) {
                    palette.error
                } else {
                    palette.onSurface
                },
            )
            // Wraps, never cut.
            maxLines = Int.MAX_VALUE
            ellipsize = null
        }
        texts.addView(titleView)
        if (subtitle != null) {
            subtitleView.apply {
                text = subtitle
                applyUiType(
                    UiTypeRole.Body,
                    color = palette.onSurfaceMuted,
                )
                maxLines = Int.MAX_VALUE
                ellipsize = null
                layoutParams = LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = uiDp(UiSize.spacingDp[0]) }
            }
            texts.addView(subtitleView)
        }
        addView(texts)
        // A7: text never touches the right end.
        fun addRightEnd(view: View, width: Int, height: Int) = addView(
            view,
            LayoutParams(width, height).apply {
                marginStart = uiDp(UiSize.spacingDp[2])
            },
        )
        val arrowSize = uiDp(UiSize.LINE_ICON_DP)
        when (trailing) {
            UiRowTrailing.Arrow -> addRightEnd(
                UiIcon.ChevronRight.imageView(
                    context,
                    tint = palette.onSurfaceMuted,
                ),
                arrowSize,
                arrowSize,
            )
            UiRowTrailing.OutsideArrow -> addRightEnd(
                UiIcon.OpenInNew.imageView(
                    context,
                    tint = palette.onSurfaceMuted,
                ),
                arrowSize,
                arrowSize,
            )
            UiRowTrailing.Value -> {
                valueView.apply {
                    text = value
                    applyUiType(
                        UiTypeRole.Body,
                        color = palette.onSurfaceMuted,
                    )
                    maxLines = Int.MAX_VALUE
                    ellipsize = null
                    gravity = Gravity.END
                    setPadding(0, textPadding, 0, textPadding)
                    layoutParams = LayoutParams(
                        LayoutParams.WRAP_CONTENT,
                        LayoutParams.WRAP_CONTENT,
                    ).apply { marginStart = uiDp(UiSize.spacingDp[2]) }
                }
                addView(valueView)
                // A state row that opens nothing has no arrow.
                if (opens) {
                    addView(
                        UiIcon.ChevronRight.imageView(
                            context,
                            tint = palette.onSurfaceMuted,
                        ),
                    )
                }
            }
            UiRowTrailing.Switch -> {
                switchView.apply {
                    // The row owns the click and the TalkBack
                    // stop; the switch is the drawing.
                    isClickable = false
                    isFocusable = false
                    importantForAccessibility =
                        IMPORTANT_FOR_ACCESSIBILITY_NO
                    configure(palette, switchChecked)
                }
                addRightEnd(switchView, uiDp(52), uiDp(UiSize.TOUCH_TARGET_DP))
            }
            UiRowTrailing.Nothing -> Unit
        }
        descriptionBase = listOfNotNull(
            title,
            subtitle,
            value,
        ).joinToString(", ")
        contentDescription = descriptionBase
        ViewCompat.setStateDescription(
            this,
            if (trailing == UiRowTrailing.Switch) spokenState(switchChecked) else null,
        )
        if (readOnly) {
            setOnClickListener(null)
            isClickable = false
            isFocusable = false
            syncReadOnlyAccessibility(true)
        } else {
            isClickable = true
            isFocusable = true
            syncReadOnlyAccessibility(false)
            setOnClickListener {
                if (trailing == UiRowTrailing.Switch) {
                    val next = !switchView.checked
                    this.switchChecked = next
                    UiHaptics.perform(
                        this,
                        if (next) UiHaptic.SwitchOn else UiHaptic.SwitchOff,
                    )
                    onSwitchChanged?.invoke(next)
                }
                onClick?.invoke()
            }
        }
        return this
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // A long value wraps instead of squeezing the title.
        val inner = MeasureSpec.getSize(widthMeasureSpec) -
            paddingLeft - paddingRight
        val limit = if (MeasureSpec.getMode(widthMeasureSpec) ==
            MeasureSpec.UNSPECIFIED
        ) {
            Int.MAX_VALUE
        } else {
            (inner * VALUE_MAX_FRACTION).toInt().coerceAtLeast(0)
        }
        if (valueView.maxWidth != limit) valueView.maxWidth = limit
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private companion object {
        const val VALUE_MAX_FRACTION = 0.4f
    }
}


/**
 * Switch drawing for a row. The platform Switch tints its
 * track at partial alpha, which washed the accent out in
 * the kit pictures; this draws the role colours directly.
 * The row owns the click and the TalkBack stop.
 */
internal class UiSwitchView(context: Context) : View(context) {
    var checked: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private var trackOn: Int = Color.GRAY
    private var trackOff: Int = Color.LTGRAY
    private var thumbOn: Int = Color.WHITE
    private var thumbOff: Int = Color.DKGRAY
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = RectF()
    private val frame = RectF()

    fun configure(palette: UiPalette, checked: Boolean) {
        trackOn = palette.accent
        trackOff = palette.surfaceStrong
        thumbOn = palette.onAccent
        thumbOff = palette.outline
        this.checked = checked
        invalidate()
    }

    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        setMeasuredDimension(
            resolveSize(uiDp(52), widthMeasureSpec),
            resolveSize(
                uiDp(UiSize.TOUCH_TARGET_DP),
                heightMeasureSpec,
            ),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val trackHeight = uiDp(32).toFloat()
        val top = (height - trackHeight) / 2f
        track.set(0f, top, width.toFloat(), top + trackHeight)
        paint.color = if (checked) trackOn else trackOff
        canvas.drawRoundRect(
            track,
            trackHeight / 2f,
            trackHeight / 2f,
            paint,
        )
        if (!checked) drawOffFrame(canvas, track)
        val thumbRadius = uiDp(13).toFloat()
        val inset = uiDp(3).toFloat()
        val centerX = if (checked) {
            width - inset - thumbRadius
        } else {
            inset + thumbRadius
        }
        paint.color = if (checked) thumbOn else thumbOff
        canvas.drawCircle(centerX, height / 2f, thumbRadius, paint)
    }

    /** Off has a 2dp frame inside the track edge (thumbOff). */
    private fun drawOffFrame(canvas: Canvas, track: RectF) {
        val stroke = uiDp(2).toFloat()
        frame.set(track)
        frame.inset(stroke / 2f, stroke / 2f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.color = thumbOff
        canvas.drawRoundRect(
            frame,
            frame.height() / 2f,
            frame.height() / 2f,
            paint,
        )
        paint.style = Paint.Style.FILL
    }
}
