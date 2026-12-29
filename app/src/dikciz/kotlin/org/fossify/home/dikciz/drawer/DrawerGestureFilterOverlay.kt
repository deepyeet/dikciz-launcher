package org.fossify.home.dikciz.drawer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizCategoryPreview
import org.fossify.home.dikciz.DikcizLaunchableApp
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.uiApplyPaintRole
import org.fossify.home.dikciz.ui.uiDp

/**
 * DW-11 hold-and-swipe overlay. D29-11: the drawer drawn
 * small, one full-width band of icons per sector with the
 * current one highlighted and named above the thumb. Where
 * bands do not fit, the compressed start-edge
 * listbox clear of the thumb (left in LTR, right in RTL),
 * first sector nearest the bottom handle so the selection
 * follows the thumb upward. Each row names the sector,
 * its count and up to four 18dp preview icons; the status
 * line at the top says what releasing will keep; a tick
 * beside the thumb shows scrub displacement without
 * hiding under the thumb pad. Drawn, not child views: the
 * rows are scrub targets, not touch targets, and the
 * drawer announces selection changes for TalkBack. The
 * plain-tap sheet is the accessible picker.
 */
internal class DrawerGestureFilterOverlay(context: Context) : View(context) {
    var iconProvider: ((DikcizLaunchableApp, Int) -> Drawable?)? = null

    private var sectors: List<FilterSector> = emptyList()
    private var selectedIndex: Int = -1
    private var statusText: String = ""
    private var thumbX: Float = 0f
    private var thumbY: Float = 0f
    private var listBottomPx: Int = 0
    private var previewIcons: Map<String, Drawable> = emptyMap()
    private var map: DrawerMinimap? = null
    private var mapIcons: Map<String, Drawable> = emptyMap()

    /** The map layout of this show; null draws the listbox. */
    internal var mapLayout: DrawerMinimapLayout? = null
        private set

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        visibility = GONE
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun show(
        newSectors: List<FilterSector>,
        selected: Int,
        status: String,
        thumbCenterX: Float,
        thumbCenterY: Float,
        bottomPx: Int,
        minimap: DrawerMinimap? = null,
        cachedIcons: Map<String, Drawable> = emptyMap(),
    ) {
        sectors = newSectors
        selectedIndex = selected
        statusText = status
        thumbX = thumbCenterX
        thumbY = thumbCenterY
        listBottomPx = bottomPx
        map = minimap?.takeIf { it.bands.size == newSectors.size }
        mapLayout = map?.let(::layoutFor)
        mapIcons = if (mapLayout == null) emptyMap() else cachedIcons
        // The listbox previews are the only icons it may ask for.
        val iconPx = uiDp(PREVIEW_ICON_DP)
        previewIcons = if (mapLayout != null) {
            emptyMap()
        } else {
            sectors.flatMap { it.previewApps }
                .distinctBy { it.serializedTargetKey }
                .mapNotNull { app ->
                    iconProvider?.invoke(app, iconPx)
                        ?.let { app.serializedTargetKey to it }
                }.toMap()
        }
        visibility = VISIBLE
        arrive()
        invalidate()
    }

    /** D29-11: sized from the drawer; this view has no size before its first layout. */
    private fun layoutFor(map: DrawerMinimap): DrawerMinimapLayout? {
        val host = parent as? View ?: return null
        val density = resources.displayMetrics.density
        return DrawerMinimapModel.layout(
            map = map,
            widthDp = (host.width - host.paddingLeft - host.paddingRight) / density,
            heightDp = listBottomPx / density + DrawerMinimapModel.BOTTOM_RESERVE_DP,
            fontScale = resources.configuration.fontScale,
        )
    }

    /** D29-11: the map zooms out into place; nothing moves under reduced motion. */
    private fun arrive() {
        settle()
        if (mapLayout == null || UiMotion.reducedMotion(context)) return
        scaleX = ARRIVE_SCALE
        scaleY = ARRIVE_SCALE
        alpha = 0f
        // Without the layer every frame of the fade redraws the whole map offscreen.
        animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(ARRIVE_MS).withLayer()
    }

    private fun settle() {
        animate().cancel()
        scaleX = 1f
        scaleY = 1f
        alpha = 1f
    }

    fun update(selected: Int, status: String, thumbCenterY: Float) {
        selectedIndex = selected
        statusText = status
        thumbY = thumbCenterY
        invalidate()
    }

    fun hide() {
        settle()
        visibility = GONE
        sectors = emptyList()
        previewIcons = emptyMap()
        map = null
        mapLayout = null
        mapIcons = emptyMap()
        selectedIndex = -1
    }

    fun applyPalette() = invalidate()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (sectors.isEmpty() || width == 0 || height == 0) return
        val palette = UiTheme.current
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        // Scrim over the list behind, so the listbox reads
        // as the layer the thumb is driving.
        fillPaint.color = palette.background
        fillPaint.alpha = SCRIM_ALPHA
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)
        fillPaint.alpha = 255
        drawStatus(canvas, rtl)
        val bands = map?.bands
        val layout = mapLayout
        if (bands != null && layout != null) {
            drawMap(canvas, bands, layout, rtl)
            drawThumbTick(canvas, rtl)
            drawThumbLabel(canvas)
        } else {
            drawListbox(canvas, rtl)
            drawThumbTick(canvas, rtl)
        }
    }

    private fun drawMap(
        canvas: Canvas,
        bands: List<DrawerMinimapBand>,
        layout: DrawerMinimapLayout,
        rtl: Boolean,
    ) {
        val palette = UiTheme.current
        val margin = uiDp(DrawerMinimapModel.PANEL_MARGIN_DP.toInt()).toFloat()
        val pad = uiDp(DrawerMinimapModel.PANEL_PADDING_DP.toInt()).toFloat()
        val bandHeight = layout.bandHeightDp * resources.displayMetrics.density
        val bottom = listBottomPx.toFloat()
        val top = bottom - bandHeight * bands.size - pad * 2
        rect.set(margin, top, width - margin, bottom)
        fillPaint.color = palette.surfaceRaised
        val corner = uiDp(UiSize.CORNER_CARD_DP).toFloat()
        canvas.drawRoundRect(rect, corner, corner, fillPaint)
        bands.forEachIndexed { index, band ->
            // First sector nearest the handle, at the bottom.
            val bandBottom = bottom - pad - index * bandHeight
            rect.set(margin + pad, bandBottom - bandHeight, width - margin - pad, bandBottom)
            drawBand(canvas, band, layout, index, rtl)
        }
    }

    /** Draws one band inside [rect]; the others fade while one is current. */
    private fun drawBand(
        canvas: Canvas,
        band: DrawerMinimapBand,
        layout: DrawerMinimapLayout,
        index: Int,
        rtl: Boolean,
    ) {
        val palette = UiTheme.current
        val density = resources.displayMetrics.density
        val selected = index == selectedIndex
        val bounds = RectF(rect)
        val corner = uiDp(UiSize.CORNER_SMALL_DP).toFloat()
        if (selected) {
            fillPaint.color = palette.accentContainer
            canvas.drawRoundRect(bounds, corner, corner, fillPaint)
        }
        val padH = DrawerMinimapModel.BAND_PADDING_DP * density
        val widthDp = (width / density)
        val fontScale = resources.configuration.fontScale
        val nameWidth = DrawerMinimapModel.nameColumnDp(widthDp, fontScale) * density
        drawBandName(canvas, band.title, bounds, padH, nameWidth, selected, rtl)

        val iconPx = (layout.iconDp * density).toInt()
        val gap = DrawerMinimapModel.ICON_GAP_DP * density
        val shown = minOf(band.appKeys.size, layout.iconsPerRow * layout.iconRows)
        val rows = if (shown > layout.iconsPerRow) 2 else 1
        val blockTop = bounds.centerY() - (rows * iconPx + (rows - 1) * gap) / 2f
        val iconsStart = padH + nameWidth
        for (position in 0 until shown) {
            val fromStart = iconsStart + (position % layout.iconsPerRow) * (iconPx + gap)
            val left = (if (rtl) bounds.right - fromStart - iconPx else bounds.left + fromStart).toInt()
            val top = (blockTop + (position / layout.iconsPerRow) * (iconPx + gap)).toInt()
            val icon = mapIcons[band.appKeys[position]]
            if (icon != null) {
                icon.setBounds(left, top, left + iconPx, top + iconPx)
                icon.draw(canvas)
            } else {
                fillPaint.color = palette.outline
                canvas.drawCircle(left + iconPx / 2f, top + iconPx / 2f, iconPx / 2f, fillPaint)
            }
        }
        val more = band.total - shown
        if (more > 0) drawBandCount(canvas, more, bounds, padH, selected, rtl)
        if (selectedIndex >= 0 && !selected) {
            // 60% of the band shows through the panel colour, whatever the icon drawables support.
            fillPaint.color = palette.surfaceRaised
            fillPaint.alpha = DIM_VEIL_ALPHA
            canvas.drawRect(bounds, fillPaint)
            fillPaint.alpha = 255
        }
    }

    private fun drawBandName(
        canvas: Canvas,
        title: String,
        bounds: RectF,
        padH: Float,
        nameWidth: Float,
        selected: Boolean,
        rtl: Boolean,
    ) {
        val palette = UiTheme.current
        uiApplyPaintRole(
            textPaint,
            if (selected) UiTypeRole.Section else UiTypeRole.Body,
            if (selected) palette.onAccentContainer else palette.onSurface,
            maxHeightPx = bounds.height() * TEXT_HEIGHT_FRACTION,
        )
        val room = (nameWidth - uiDp(ROW_GAP_DP)).coerceAtLeast(1f)
        val label = TextUtils.ellipsize(title, textPaint, room, TextUtils.TruncateAt.END).toString()
        val left = if (rtl) {
            bounds.right - padH - textPaint.measureText(label)
        } else {
            bounds.left + padH
        }
        canvas.drawText(label, left, centredBaseline(bounds.centerY()), textPaint)
    }

    private fun drawBandCount(
        canvas: Canvas,
        more: Int,
        bounds: RectF,
        padH: Float,
        selected: Boolean,
        rtl: Boolean,
    ) {
        val palette = UiTheme.current
        uiApplyPaintRole(
            textPaint,
            UiTypeRole.Body,
            if (selected) palette.onAccentContainer else palette.onSurfaceMuted,
            maxHeightPx = bounds.height() * TEXT_HEIGHT_FRACTION,
        )
        val label = context.getString(R.string.dikciz_drawer_map_more, more)
        val left = if (rtl) {
            bounds.left + padH
        } else {
            bounds.right - padH - textPaint.measureText(label)
        }
        canvas.drawText(label, left, centredBaseline(bounds.centerY()), textPaint)
    }

    private fun centredBaseline(centre: Float): Float {
        val metrics = textPaint.fontMetrics
        return centre - (metrics.ascent + metrics.descent) / 2f
    }

    /** The current band's name, above the thumb that hides it. */
    private fun drawThumbLabel(canvas: Canvas) {
        val sector = sectors.getOrNull(selectedIndex) ?: return
        val palette = UiTheme.current
        uiApplyPaintRole(textPaint, UiTypeRole.Section, palette.onAccent)
        val padH = uiDp(STATUS_PADDING_H_DP).toFloat()
        val padV = uiDp(STATUS_PADDING_V_DP).toFloat()
        val margin = uiDp(UiSize.SCREEN_MARGIN_DP).toFloat()
        val label = TextUtils.ellipsize(
            sector.title, textPaint, width - margin * 2 - padH * 2, TextUtils.TruncateAt.END,
        ).toString()
        val boxWidth = textPaint.measureText(label) + padH * 2
        val metrics = textPaint.fontMetrics
        val boxHeight = metrics.descent - metrics.ascent + padV * 2
        val left = (thumbX - boxWidth / 2f)
            .coerceIn(margin, (width - margin - boxWidth).coerceAtLeast(margin))
        val top = (thumbY - uiDp(THUMB_LABEL_LIFT_DP) - boxHeight).coerceAtLeast(margin)
        rect.set(left, top, left + boxWidth, top + boxHeight)
        fillPaint.color = palette.accent
        canvas.drawRoundRect(rect, boxHeight / 2f, boxHeight / 2f, fillPaint)
        canvas.drawText(label, left + padH, top + padV - metrics.ascent, textPaint)
    }

    private fun drawStatus(canvas: Canvas, rtl: Boolean) {
        if (statusText.isEmpty()) return
        val palette = UiTheme.current
        uiApplyPaintRole(textPaint, UiTypeRole.Body, palette.onSurface)
        val padH = uiDp(STATUS_PADDING_H_DP).toFloat()
        val padV = uiDp(STATUS_PADDING_V_DP).toFloat()
        val maxTextWidth = width - uiDp(UiSize.SCREEN_MARGIN_DP) * 2 - padH * 2
        val label = TextUtils.ellipsize(
            statusText, textPaint, maxTextWidth, TextUtils.TruncateAt.END,
        ).toString()
        val textWidth = textPaint.measureText(label)
        val metrics = textPaint.fontMetrics
        val textHeight = metrics.descent - metrics.ascent
        val boxWidth = textWidth + padH * 2
        val boxHeight = textHeight + padV * 2
        // End side: the start side carries the active
        // filter pill, which the status must not cover.
        val left = if (rtl) {
            uiDp(UiSize.SCREEN_MARGIN_DP).toFloat()
        } else {
            width - uiDp(UiSize.SCREEN_MARGIN_DP) - boxWidth
        }
        val top = uiDp(STATUS_TOP_DP).toFloat()
        rect.set(left, top, left + boxWidth, top + boxHeight)
        fillPaint.color = palette.surfaceRaised
        canvas.drawRoundRect(
            rect, uiDp(UiSize.CORNER_CARD_DP).toFloat(),
            uiDp(UiSize.CORNER_CARD_DP).toFloat(), fillPaint,
        )
        val baseline = top + padV - metrics.ascent
        canvas.drawText(label, left + padH, baseline, textPaint)
    }

    private fun drawListbox(canvas: Canvas, rtl: Boolean) {
        val palette = UiTheme.current
        val margin = uiDp(LIST_MARGIN_DP).toFloat()
        val boxWidth = minOf(
            uiDp(LIST_MAX_WIDTH_DP).toFloat(),
            width * LIST_MAX_WIDTH_FRACTION,
        )
        val bottom = listBottomPx.takeIf { it > 0 } ?: height - uiDp(96)
        val topReserve = uiDp(LIST_TOP_RESERVE_DP).toFloat()
        val available = (bottom - topReserve).coerceAtLeast(uiDp(48).toFloat())
        val rowHeight = (available / sectors.size)
            .coerceIn(uiDp(ROW_MIN_DP).toFloat(), uiDp(ROW_MAX_DP).toFloat())
        val boxHeight = rowHeight * sectors.size + uiDp(LIST_PADDING_DP) * 2
        val boxBottom = bottom.toFloat()
        val boxTop = boxBottom - boxHeight
        val boxLeft = if (rtl) width - margin - boxWidth else margin
        rect.set(boxLeft, boxTop, boxLeft + boxWidth, boxBottom)
        fillPaint.color = palette.surfaceRaised
        val corner = uiDp(UiSize.CORNER_CARD_DP).toFloat()
        canvas.drawRoundRect(rect, corner, corner, fillPaint)
        val pad = uiDp(LIST_PADDING_DP).toFloat()
        sectors.forEachIndexed { index, sector ->
            // First sector nearest the handle, at the bottom.
            val rowBottom = boxBottom - pad - index * rowHeight
            val rowTop = rowBottom - rowHeight
            drawRow(
                canvas, sector, index == selectedIndex, rtl,
                boxLeft + pad, rowTop, boxWidth - pad * 2, rowHeight,
            )
        }
    }

    private fun drawRow(
        canvas: Canvas,
        sector: FilterSector,
        selected: Boolean,
        rtl: Boolean,
        left: Float,
        top: Float,
        rowWidth: Float,
        rowHeight: Float,
    ) {
        val palette = UiTheme.current
        if (selected) {
            rect.set(left, top, left + rowWidth, top + rowHeight)
            fillPaint.color = palette.accentContainer
            val corner = uiDp(UiSize.CORNER_SMALL_DP).toFloat()
            canvas.drawRoundRect(rect, corner, corner, fillPaint)
        }
        val textColor = if (selected) {
            palette.onAccentContainer
        } else {
            palette.onSurface
        }
        val mutedColor = if (selected) {
            palette.onAccentContainer
        } else {
            palette.onSurfaceMuted
        }
        val padH = uiDp(ROW_PADDING_H_DP).toFloat()
        val iconPx = uiDp(PREVIEW_ICON_DP)
        val iconGap = uiDp(DikcizCategoryPreview.GAP_DP)
        val iconsWidth = if (sector.previewApps.isEmpty()) {
            0
        } else {
            sector.previewApps.size * iconPx +
                (sector.previewApps.size - 1) * iconGap
        }
        uiApplyPaintRole(
            textPaint, UiTypeRole.Body, mutedColor,
            maxHeightPx = rowHeight * TEXT_HEIGHT_FRACTION,
        )
        val count = sector.memberCount.toString()
        val countWidth = textPaint.measureText(count)
        val metrics = textPaint.fontMetrics
        val baseline = top + rowHeight / 2f -
            (metrics.ascent + metrics.descent) / 2f
        // Title at the start, count and previews toward the
        // end of the row, mirrored in RTL.
        val titleMaxWidth = rowWidth - padH * 2 - iconsWidth -
            countWidth - uiDp(ROW_GAP_DP) * 2
        uiApplyPaintRole(
            textPaint,
            if (selected) UiTypeRole.Section else UiTypeRole.Body,
            textColor,
            maxHeightPx = rowHeight * TEXT_HEIGHT_FRACTION,
        )
        val title = TextUtils.ellipsize(
            sector.title, textPaint, titleMaxWidth.coerceAtLeast(1f),
            TextUtils.TruncateAt.END,
        ).toString()
        val titleWidth = textPaint.measureText(title)
        val titleLeft = if (rtl) {
            left + rowWidth - padH - titleWidth
        } else {
            left + padH
        }
        canvas.drawText(title, titleLeft, baseline, textPaint)
        uiApplyPaintRole(
            textPaint, UiTypeRole.Body, mutedColor,
            maxHeightPx = rowHeight * TEXT_HEIGHT_FRACTION,
        )
        val countLeft = if (rtl) {
            left + padH + iconsWidth + uiDp(ROW_GAP_DP)
        } else {
            left + rowWidth - padH - iconsWidth -
                uiDp(ROW_GAP_DP) - countWidth
        }
        canvas.drawText(count, countLeft, baseline, textPaint)
        val iconsTop = (top + (rowHeight - iconPx) / 2f).toInt()
        sector.previewApps.forEachIndexed { index, app ->
            val icon = previewIcons[app.serializedTargetKey]
                ?: return@forEachIndexed
            val iconLeft = if (rtl) {
                (left + padH + index * (iconPx + iconGap)).toInt()
            } else {
                (left + rowWidth - padH - iconsWidth +
                    index * (iconPx + iconGap)).toInt()
            }
            icon.setBounds(
                iconLeft, iconsTop, iconLeft + iconPx, iconsTop + iconPx,
            )
            icon.draw(canvas)
        }
    }

    private fun drawThumbTick(canvas: Canvas, rtl: Boolean) {
        val palette = UiTheme.current
        val tickLength = uiDp(THUMB_TICK_DP).toFloat()
        val tickHeight = uiDp(THUMB_TICK_HEIGHT_DP).toFloat()
        // Toward the start edge in LTR, mirrored in RTL, so
        // the tick stays visible beside the thumb pad.
        val left = if (rtl) thumbX else thumbX - tickLength
        rect.set(
            left, thumbY - tickHeight / 2f,
            left + tickLength, thumbY + tickHeight / 2f,
        )
        fillPaint.color = if (selectedIndex >= 0) {
            palette.accent
        } else {
            palette.outline
        }
        canvas.drawRoundRect(
            rect, tickHeight / 2f, tickHeight / 2f, fillPaint,
        )
    }

    private companion object {
        const val SCRIM_ALPHA = 150
        const val STATUS_TOP_DP = 64
        const val STATUS_PADDING_H_DP = 12
        const val STATUS_PADDING_V_DP = 8
        const val LIST_MARGIN_DP = 8
        const val LIST_MAX_WIDTH_DP = 288
        const val LIST_MAX_WIDTH_FRACTION = 0.74f
        const val LIST_TOP_RESERVE_DP = 112
        const val LIST_PADDING_DP = 6
        const val ROW_MIN_DP = 30
        const val ROW_MAX_DP = 48
        const val ROW_PADDING_H_DP = 10
        const val ROW_GAP_DP = 8
        const val PREVIEW_ICON_DP = 18
        const val TEXT_HEIGHT_FRACTION = 0.62f
        const val THUMB_TICK_DP = 18
        const val THUMB_TICK_HEIGHT_DP = 4
        const val THUMB_LABEL_LIFT_DP = 40
        const val DIM_VEIL_ALPHA = 102
        const val ARRIVE_SCALE = 1.12f
        const val ARRIVE_MS = 120L
    }
}
