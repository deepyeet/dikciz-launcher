package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build

/**
 * PL-3.1 icon pipeline: one source for all app icons.
 *
 * Drawing rules (plan PL-3): always at the exact size,
 * never cropped from a larger one. Layered (adaptive)
 * icons fill the chosen shape. Older icons keep their
 * own outline and proportions, scaled so the visible
 * part has at most the area of a full circle. No white
 * plate. Tinted icons (Android 13+) use the monochrome
 * layer on accentContainer; apps without one keep
 * their normal icon.
 *
 * [IconSource] is the socket for icon packs; the one
 * implementation is "the app itself".
 */
internal interface IconSource {
    /** Raw icon drawable for [target], or null. Off-main. */
    fun load(context: Context, target: AppTargetKey): Drawable?

    /** Raw application icon for a package. Off-main. */
    fun loadPackage(context: Context, packageName: String): Drawable?
}

internal object AppItselfIconSource : IconSource {
    override fun load(
        context: Context,
        target: AppTargetKey,
    ): Drawable? {
        val component = ComponentName.unflattenFromString(
            target.componentName,
        ) ?: return null
        if (target.isWorkProfile) {
            val launcherApps = context.getSystemService(
                LauncherApps::class.java,
            ) ?: return null
            val handle = AppShortcutFetcher.userHandleFor(
                context, target,
            ) ?: return null
            val info = runCatching {
                val activities = launcherApps.getActivityList(
                    target.packageName, handle,
                )
                activities.firstOrNull { it.componentName == component }
                    ?: activities.firstOrNull()
            }.getOrNull() ?: return null
            return runCatching {
                info.getIcon(context.resources.displayMetrics.densityDpi)
            }.getOrNull()
        }
        return runCatching {
            context.packageManager.getActivityIcon(component)
        }.getOrNull() ?: loadPackage(context, target.packageName)
    }

    override fun loadPackage(
        context: Context,
        packageName: String,
    ): Drawable? = runCatching {
        context.packageManager.getApplicationIcon(packageName)
    }.getOrNull()
}

internal object AppIconRenderer {
    /**
     * Render [drawable] at exactly [sizePx] in [shape].
     * [themed] uses the monochrome layer when present.
     */
    fun render(
        drawable: Drawable,
        sizePx: Int,
        shape: IconShape,
        themed: Boolean = false,
        accentContainer: Int = 0,
        onAccentContainer: Int = 0,
    ): Bitmap {
        val size = sizePx.coerceIn(1, MAX_SIZE_PX)
        val bitmap = Bitmap.createBitmap(
            size, size, Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        val copy = drawable.constantState?.newDrawable()?.mutate()
            ?: drawable.mutate()
        if (copy is AdaptiveIconDrawable) {
            renderAdaptive(
                canvas, copy, size, shape, themed,
                accentContainer, onAccentContainer,
            )
        } else {
            renderLegacy(canvas, copy, size)
        }
        return bitmap
    }

    private fun renderAdaptive(
        canvas: Canvas,
        icon: AdaptiveIconDrawable,
        size: Int,
        shape: IconShape,
        themed: Boolean,
        accentContainer: Int,
        onAccentContainer: Int,
    ) {
        val monochrome = if (
            themed && Build.VERSION.SDK_INT >= 33
        ) {
            runCatching { icon.monochrome }.getOrNull()
        } else {
            null
        }
        canvas.save()
        canvas.clipPath(shape.path(size.toFloat()))
        if (monochrome != null) {
            canvas.drawColor(accentContainer)
            val layer = monochrome.mutate()
            layer.setTint(onAccentContainer)
            // Monochrome layer is authored on the same
            // 108dp canvas as the foreground.
            val inset = (size * ADAPTIVE_INSET).toInt()
            layer.setBounds(-inset, -inset, size + inset, size + inset)
            layer.draw(canvas)
        } else {
            // Drawing the adaptive drawable at the exact
            // bounds fills the shape: its layers carry
            // the overscan, the clip is the shape.
            icon.setBounds(0, 0, size, size)
            icon.draw(canvas)
        }
        canvas.restore()
    }

    private fun renderLegacy(
        canvas: Canvas,
        icon: Drawable,
        size: Int,
    ) {
        // Measure the visible part once at intrinsic size
        // (bounded), then scale so its visible area is at
        // most a full circle's, proportions kept, centred.
        val probeSize = PROBE_PX
        val probe = Bitmap.createBitmap(
            probeSize, probeSize, Bitmap.Config.ARGB_8888,
        )
        val intrinsicW = icon.intrinsicWidth.takeIf { it > 0 }
            ?: probeSize
        val intrinsicH = icon.intrinsicHeight.takeIf { it > 0 }
            ?: probeSize
        val fit = minOf(
            probeSize.toFloat() / intrinsicW,
            probeSize.toFloat() / intrinsicH,
        )
        val drawnW = (intrinsicW * fit).toInt().coerceAtLeast(1)
        val drawnH = (intrinsicH * fit).toInt().coerceAtLeast(1)
        val left = (probeSize - drawnW) / 2
        val top = (probeSize - drawnH) / 2
        icon.setBounds(left, top, left + drawnW, top + drawnH)
        icon.draw(Canvas(probe))
        val visible = visibleBounds(probe)
        if (visible == null) {
            probe.recycle()
            return
        }
        val visibleArea = visibleCoverage(probe, visible)
        val circleArea = Math.PI / 4.0
        // Scale (relative to probe) so visible area
        // fraction of the final square <= circle area,
        // and the visible box fits inside the square.
        val areaScale = if (visibleArea > 0.0) {
            Math.sqrt(circleArea / visibleArea)
        } else {
            1.0
        }
        val boxScale = minOf(
            probeSize.toDouble() / visible.width(),
            probeSize.toDouble() / visible.height(),
        )
        val scale = minOf(areaScale, boxScale, MAX_UPSCALE)
        val destW = (visible.width() * scale * size / probeSize)
            .toInt().coerceAtLeast(1)
        val destH = (visible.height() * scale * size / probeSize)
            .toInt().coerceAtLeast(1)
        val dest = Rect(
            (size - destW) / 2, (size - destH) / 2,
            (size - destW) / 2 + destW,
            (size - destH) / 2 + destH,
        )
        canvas.drawBitmap(
            probe, visible, dest,
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        probe.recycle()
    }

    /** Bounds of pixels with alpha above the threshold. */
    internal fun visibleBounds(bitmap: Bitmap): Rect? {
        var minX = bitmap.width
        var minY = bitmap.height
        var maxX = -1
        var maxY = -1
        val row = IntArray(bitmap.width)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            for (x in row.indices) {
                if ((row[x] ushr 24) > ALPHA_THRESHOLD) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return null
        return Rect(minX, minY, maxX + 1, maxY + 1)
    }

    /** Alpha-weighted visible area, fraction of the bitmap. */
    internal fun visibleCoverage(
        bitmap: Bitmap,
        bounds: Rect,
    ): Double {
        var sum = 0.0
        val row = IntArray(bitmap.width)
        for (y in bounds.top until bounds.bottom) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            for (x in bounds.left until bounds.right) {
                sum += (row[x] ushr 24) / 255.0
            }
        }
        return sum / (bitmap.width * bitmap.height)
    }

    /** Quiet placeholder in the right shape. */
    fun placeholder(
        sizePx: Int,
        shape: IconShape,
        fillColor: Int,
    ): Bitmap {
        val size = sizePx.coerceIn(1, MAX_SIZE_PX)
        val bitmap = Bitmap.createBitmap(
            size, size, Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
        }
        canvas.drawPath(shape.path(size.toFloat()), paint)
        return bitmap
    }

    /** Draw [source] into [target] in place (async fill). */
    fun blitInto(target: Bitmap, source: Bitmap) {
        val canvas = Canvas(target)
        canvas.drawColor(0, PorterDuff.Mode.CLEAR)
        canvas.drawBitmap(
            source, null,
            Rect(0, 0, target.width, target.height),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
    }

    private const val MAX_SIZE_PX = 512
    private const val PROBE_PX = 192
    private const val ALPHA_THRESHOLD = 8
    private const val ADAPTIVE_INSET = 0.25f
    private const val MAX_UPSCALE = 2.0
}

/**
 * PL-3.2/3.6 marks on top of an icon: the owning app's
 * small icon bottom-right on a pinned shortcut, a dot
 * top-right (PL-9.1). Never two marks on one corner:
 * work (system badge, bottom-right) wins over the
 * shortcut app mark, which then moves to bottom-left.
 */
internal class MarkedIconDrawable(
    private val base: Drawable,
    private val cornerIcon: Drawable? = null,
    private val cornerAtStart: Boolean = false,
    private val workMark: Boolean = false,
    /** Asked at draw time, so a dot comes and goes without a new drawable. */
    private val dot: (() -> Boolean)? = null,
    /** How far the dot sits in from the corner, as a fraction of the size (a round folder face). */
    private val dotInset: Float = 0f,
) : Drawable() {
    override fun draw(canvas: android.graphics.Canvas) {
        base.bounds = bounds
        base.draw(canvas)
        val size = minOf(bounds.width(), bounds.height())
        if (size <= 0) return
        cornerIcon?.let { mark ->
            val markSize = (size * MARK_FRACTION).toInt()
                .coerceAtLeast(1)
            val left = if (cornerAtStart) {
                bounds.left
            } else {
                bounds.right - markSize
            }
            mark.setBounds(
                left, bounds.bottom - markSize,
                left + markSize, bounds.bottom,
            )
            mark.draw(canvas)
        }
        if (workMark) drawWorkMark(canvas, size)
        if (dot?.invoke() == true) drawDot(canvas, size)
    }

    /** Accent dot top-right with a surface ring, so it reads on any icon or wallpaper. */
    private fun drawDot(
        canvas: android.graphics.Canvas,
        size: Int,
    ) {
        val radius = size * DOT_FRACTION
        val ring = size * DOT_RING_FRACTION
        val x = bounds.right - size * dotInset - radius - ring
        val y = bounds.top + size * dotInset + radius + ring
        val palette = org.fossify.home.dikciz.ui.UiTheme.current
        val paint = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG,
        ).apply { color = palette.surface }
        canvas.drawCircle(x, y, radius + ring, paint)
        paint.color = palette.accent
        canvas.drawCircle(x, y, radius, paint)
    }

    /** Briefcase badge bottom-right, system-style. */
    private fun drawWorkMark(
        canvas: android.graphics.Canvas,
        size: Int,
    ) {
        val markSize = size * MARK_FRACTION
        val left = bounds.right - markSize
        val top = bounds.bottom - markSize
        val badge = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG,
        ).apply { color = org.fossify.home.dikciz.ui.WORK_MARK_BADGE }
        canvas.drawCircle(
            left + markSize / 2, top + markSize / 2,
            markSize / 2, badge,
        )
        val glyph = android.graphics.Paint(
            android.graphics.Paint.ANTI_ALIAS_FLAG,
        ).apply {
            color = org.fossify.home.dikciz.ui.WORK_MARK_GLYPH
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = markSize * 0.09f
        }
        val inset = markSize * 0.24f
        canvas.drawRoundRect(
            left + inset, top + markSize * 0.36f,
            left + markSize - inset,
            top + markSize - inset,
            markSize * 0.08f, markSize * 0.08f, glyph,
        )
        canvas.drawLine(
            left + markSize * 0.38f, top + markSize * 0.36f,
            left + markSize * 0.38f, top + markSize * 0.26f,
            glyph,
        )
        canvas.drawLine(
            left + markSize * 0.62f, top + markSize * 0.36f,
            left + markSize * 0.62f, top + markSize * 0.26f,
            glyph,
        )
        canvas.drawLine(
            left + markSize * 0.38f, top + markSize * 0.26f,
            left + markSize * 0.62f, top + markSize * 0.26f,
            glyph,
        )
    }

    override fun setAlpha(alpha: Int) {
        base.alpha = alpha
        cornerIcon?.alpha = alpha
    }

    override fun setColorFilter(
        colorFilter: android.graphics.ColorFilter?,
    ) {
        base.colorFilter = colorFilter
        cornerIcon?.colorFilter = colorFilter
    }

    override fun getColorFilter(): android.graphics.ColorFilter? = base.colorFilter

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = base.opacity

    override fun getIntrinsicWidth(): Int = base.intrinsicWidth
    override fun getIntrinsicHeight(): Int = base.intrinsicHeight

    private companion object {
        const val MARK_FRACTION = 0.42f
        const val DOT_FRACTION = 0.11f
        const val DOT_RING_FRACTION = 0.035f
    }
}
