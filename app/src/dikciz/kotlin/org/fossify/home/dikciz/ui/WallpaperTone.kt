package org.fossify.home.dikciz.ui

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.util.DisplayMetrics
import kotlin.math.pow
import org.fossify.home.dikciz.DikcizBackgroundFit
import org.fossify.home.dikciz.DikcizLauncherBackground

/**
 * PL-3.5 text on wallpaper (plan 1.8): white with a
 * double shadow on dark wallpaper, dark text with no
 * shadow on bright wallpaper (Android's own judgement),
 * and a soft dark gradient behind the lowest part and
 * the labels when the picture is mixed. White on pure
 * white would need about 55% darkening, so a bright
 * picture turns the text dark instead.
 */
internal enum class WallpaperTone {
    Dark,
    Bright,
    Mixed,
    ;

    val textColor: Int
        get() = if (this == Bright) {
            0xFF1B1B1F.toInt()
        } else {
            0xFFFFFFFF.toInt()
        }

    val shadowColor: Int
        get() = if (this == Bright) 0 else 0xFF000000.toInt()

    /** Light system-bar symbols on dark/mixed, dark on bright. */
    val lightBarSymbols: Boolean get() = this != Bright

    val needsGradient: Boolean get() = this == Mixed
}

/** Gradient stops for mixed wallpaper (PL-3.5). */
internal val WALLPAPER_GRADIENT_STOPS = intArrayOf(
    0x00000000, 0x00000000, 0x66000000.toInt(), 0x99000000.toInt(),
)

/** Work-mark badge colours (PL-3.2). */
internal const val WORK_MARK_BADGE = 0xFF3F51B5.toInt()
internal const val WORK_MARK_GLYPH = 0xFFFFFFFF.toInt()

/** The background colour as Android draws it. */
internal val DikcizLauncherBackground.colorValue: Int
    get() = Color.parseColor(color)

internal object WallpaperToneJudge {
    /**
     * Android's judgement for the system wallpaper:
     * WallpaperColors hints (dark text supported) first,
     * primary colour luminance second. Null when Android
     * has no judgement (live wallpaper without colours).
     */
    fun systemTone(context: Context): WallpaperTone? {
        if (Build.VERSION.SDK_INT < 27) return null
        val manager = WallpaperManager.getInstance(context)
        val colors = runCatching {
            manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        }.getOrNull() ?: return null
        if (Build.VERSION.SDK_INT >= 31) {
            val hints = colors.colorHints
            val darkText =
                hints and android.app.WallpaperColors
                    .HINT_SUPPORTS_DARK_TEXT != 0
            val darkTheme =
                hints and android.app.WallpaperColors
                    .HINT_SUPPORTS_DARK_THEME != 0
            if (darkText && !darkTheme) return WallpaperTone.Bright
            if (darkTheme && !darkText) return WallpaperTone.Dark
            if (darkText && darkTheme) return WallpaperTone.Mixed
        }
        val primary = colors.primaryColor?.toArgb() ?: return null
        return toneForLuminance(relativeLuminance(primary))
    }

    /**
     * Judge a config wallpaper picture itself: the lower
     * and middle parts carry the labels and taskbar.
     * Bright and dark areas together mean Mixed.
     */
    fun bitmapTone(bitmap: Bitmap): WallpaperTone =
        areaTone(bitmap.width, bitmap.height) { x, y -> bitmap.getPixel(x, y) }

    /**
     * PL-9.4: the tone of a config picture as the screen shows it. Dim darkens every point; with fit, the points
     * outside the picture are the background colour.
     */
    fun pictureTone(bitmap: Bitmap, background: DikcizLauncherBackground, screen: DisplayMetrics): WallpaperTone {
        val dimmed = { argb: Int -> dim(argb, background.dim) }
        if (background.fit != DikcizBackgroundFit.Fit || bitmap.width == 0 || bitmap.height == 0) {
            return areaTone(bitmap.width, bitmap.height) { x, y -> dimmed(bitmap.getPixel(x, y)) }
        }
        val bars = background.colorValue
        val scale = minOf(
            screen.widthPixels.toFloat() / bitmap.width,
            screen.heightPixels.toFloat() / bitmap.height,
        )
        val left = (screen.widthPixels - bitmap.width * scale) / 2
        val top = (screen.heightPixels - bitmap.height * scale) / 2
        return areaTone(screen.widthPixels, screen.heightPixels) { x, y ->
            val pictureX = ((x - left) / scale).toInt()
            val pictureY = ((y - top) / scale).toInt()
            val inside = x >= left && y >= top && pictureX < bitmap.width && pictureY < bitmap.height
            dimmed(if (inside) bitmap.getPixel(pictureX, pictureY) else bars)
        }
    }

    private fun dim(argb: Int, percent: Int): Int {
        if (percent == 0) return argb
        val keep = (100 - percent) / 100f
        return Color.rgb(
            (Color.red(argb) * keep).toInt(),
            (Color.green(argb) * keep).toInt(),
            (Color.blue(argb) * keep).toInt(),
        )
    }

    private fun areaTone(width: Int, height: Int, colorAt: (Int, Int) -> Int): WallpaperTone {
        if (width == 0 || height == 0) return WallpaperTone.Dark
        var bright = 0
        var dark = 0
        var total = 0
        val stepX = (width / SAMPLES).coerceAtLeast(1)
        val stepY = (height / SAMPLES).coerceAtLeast(1)
        var y = height / 3
        while (y < height) {
            var x = 0
            while (x < width) {
                val luminance = relativeLuminance(colorAt(x, y))
                when {
                    luminance >= BRIGHT_LUMINANCE -> bright++
                    luminance <= DARK_LUMINANCE -> dark++
                }
                total++
                x += stepX
            }
            y += stepY
        }
        if (total == 0) return WallpaperTone.Dark
        val brightShare = bright.toFloat() / total
        val darkShare = dark.toFloat() / total
        return when {
            brightShare >= DOMINANT_SHARE -> WallpaperTone.Bright
            darkShare >= DOMINANT_SHARE -> WallpaperTone.Dark
            else -> WallpaperTone.Mixed
        }
    }

    fun toneForColor(argb: Int): WallpaperTone =
        toneForLuminance(relativeLuminance(argb))

    private fun toneForLuminance(luminance: Double): WallpaperTone =
        when {
            luminance >= BRIGHT_LUMINANCE -> WallpaperTone.Bright
            luminance <= DARK_LUMINANCE -> WallpaperTone.Dark
            else -> WallpaperTone.Mixed
        }

    /** WCAG relative luminance. */
    fun relativeLuminance(argb: Int): Double {
        fun channel(value: Int): Double {
            val srgb = value / 255.0
            return if (srgb <= 0.03928) {
                srgb / 12.92
            } else {
                ((srgb + 0.055) / 1.055).pow(2.4)
            }
        }
        return 0.2126 * channel(Color.red(argb)) +
            0.7152 * channel(Color.green(argb)) +
            0.0722 * channel(Color.blue(argb))
    }

    /** Contrast ratio between two colours (WCAG). */
    fun contrastRatio(first: Int, second: Int): Double {
        val a = relativeLuminance(first)
        val b = relativeLuminance(second)
        val lighter = maxOf(a, b)
        val darker = minOf(a, b)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private const val SAMPLES = 24
    // WCAG 4.5:1 boundaries: #1B1B1F (L≈0.01116) needs L>=0.2252,
    // white (L=1.0) needs L<=0.1833; mid luminance gets Mixed gradient.
    private const val BRIGHT_LUMINANCE = 0.226
    private const val DARK_LUMINANCE = 0.183
    private const val DOMINANT_SHARE = 0.82f
}
