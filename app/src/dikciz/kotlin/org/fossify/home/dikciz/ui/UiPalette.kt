package org.fossify.home.dikciz.ui

import kotlin.math.pow

/**
 * PL-1.1 colour roles (plan section 1.2). A role is a palette
 * plus a fixed lightness (tone, CIE L* 0..100), so readability
 * depends only on the tone table and one table serves every
 * theme and wallpaper colour set. Pure Kotlin: no Android
 * types, contrast is unit-tested over generated palettes.
 *
 * This replaces the four colour sets that claimed to mirror
 * each other (R.color.dikciz_*, DialogPalette, theme files,
 * CSS card colours); surfaces read roles from here only.
 */
internal data class UiPalette(
    val dark: Boolean,
    val background: Int,
    val surface: Int,
    val surfaceRaised: Int,
    val surfaceStrong: Int,
    val onSurface: Int,
    val onSurfaceMuted: Int,
    val outline: Int,
    val divider: Int,
    val accent: Int,
    val onAccent: Int,
    val accentContainer: Int,
    val onAccentContainer: Int,
    val error: Int,
    val onError: Int,
    val errorContainer: Int,
    val onErrorContainer: Int,
    /** Text drawn directly on the wallpaper, and its shadow. */
    val onWallpaper: Int,
    val wallpaperShadow: Int,
) {
    /** CSS variables for bundled widgets (--fr-*), plan 1.2. */
    fun cssVariables(): String {
        // CSS puts alpha last (#RRGGBBAA). Opaque colours stay #RRGGBB.
        fun hex(argb: Int): String {
            val rgb = "#%06X".format(argb and 0xFFFFFF)
            val alpha = argb ushr 24
            return if (alpha == 0xFF) rgb else rgb + "%02X".format(alpha)
        }
        return ":root{" +
            "--fr-background:${hex(background)};" +
            "--fr-surface:${hex(surface)};" +
            "--fr-surface-raised:${hex(surfaceRaised)};" +
            "--fr-surface-strong:${hex(surfaceStrong)};" +
            "--fr-on-surface:${hex(onSurface)};" +
            "--fr-on-surface-muted:${hex(onSurfaceMuted)};" +
            "--fr-outline:${hex(outline)};" +
            "--fr-divider:${hex(divider)};" +
            "--fr-accent:${hex(accent)};" +
            "--fr-on-accent:${hex(onAccent)};" +
            "--fr-accent-container:${hex(accentContainer)};" +
            "--fr-on-accent-container:${hex(onAccentContainer)};" +
            "--fr-error:${hex(error)};" +
            "--fr-on-error:${hex(onError)};" +
            "--fr-error-container:${hex(errorContainer)};" +
            "--fr-on-error-container:${hex(onErrorContainer)};" +
            "}"
    }

    companion object {
        // Default theme, exact values from the plan 1.2 table
        // (neutral hue 285 strength 3, accent hue 82 strength
        // 70). Generated palettes below land on the same tones.
        fun default(dark: Boolean): UiPalette = if (dark) {
            UiPalette(
                dark = true,
                background = 0xFF121317.toInt(),
                surface = 0xFF1F1F23.toInt(),
                surfaceRaised = 0xFF292A2E.toInt(),
                surfaceStrong = 0xFF38393D.toInt(),
                onSurface = 0xFFE7E8EE.toInt(),
                onSurfaceMuted = 0xFFC5C6CC.toInt(),
                outline = 0xFF95969B.toInt(),
                divider = 0xFF46464B.toInt(),
                accent = 0xFFF8BD3C.toInt(),
                onAccent = 0xFF402D01.toInt(),
                accentContainer = 0xFF5C4201.toInt(),
                onAccentContainer = 0xFFFFDEAA.toInt(),
                error = 0xFFFFB4AA.toInt(),
                onError = 0xFF68010B.toInt(),
                errorContainer = 0xFF930016.toInt(),
                onErrorContainer = 0xFFFFDAD5.toInt(),
                onWallpaper = 0xFFFFFFFF.toInt(),
                wallpaperShadow = 0xFF000000.toInt(),
            )
        } else {
            UiPalette(
                dark = false,
                background = 0xFFF8F9FF.toInt(),
                surface = 0xFFEDEDF3.toInt(),
                surfaceRaised = 0xFFFCFCFF.toInt(),
                surfaceStrong = 0xFFE1E2E8.toInt(),
                onSurface = 0xFF1B1B1F.toInt(),
                onSurfaceMuted = 0xFF515257.toInt(),
                outline = 0xFF717277.toInt(),
                divider = 0xFFD0D1D7.toInt(),
                accent = 0xFF7A5900.toInt(),
                onAccent = 0xFFFFFFFF.toInt(),
                accentContainer = 0xFFFFDEAA.toInt(),
                onAccentContainer = 0xFF251A00.toInt(),
                error = 0xFFBE0A21.toInt(),
                onError = 0xFFFFFFFF.toInt(),
                errorContainer = 0xFFFFDAD5.toInt(),
                onErrorContainer = 0xFF3C0700.toInt(),
                onWallpaper = 0xFF1B1B1F.toInt(),
                wallpaperShadow = 0x00000000,
            )
        }

        /**
         * Palette from neutral + accent seeds (a theme supplies
         * seeds, not single colours). Every role takes its
         * tone from the plan table, so a seed pair whose raw
         * colours would fail contrast is moved in lightness
         * until it passes; the theme file is not rewritten.
         */
        fun fromSeeds(
            neutralSeed: Int,
            accentSeed: Int,
            dark: Boolean,
            errorSeed: Int = 0xFFBA1A1A.toInt(),
            backgroundOverride: Int? = null,
            highContrast: Boolean = false,
        ): UiPalette {
            val neutral = UiTonalPalette(neutralSeed)
            val accentPalette = UiTonalPalette(accentSeed)
            val errorPalette = UiTonalPalette(errorSeed)
            fun n(darkTone: Double, lightTone: Double): Int =
                neutral.tone(if (dark) darkTone else lightTone)
            fun a(darkTone: Double, lightTone: Double): Int =
                accentPalette.tone(if (dark) darkTone else lightTone)
            fun e(darkTone: Double, lightTone: Double): Int =
                errorPalette.tone(if (dark) darkTone else lightTone)
            val base = UiPalette(
                dark = dark,
                background = backgroundOverride ?: n(6.0, 98.0),
                surface = n(12.0, 94.0),
                surfaceRaised = n(17.0, 99.0),
                surfaceStrong = n(24.0, 90.0),
                onSurface = n(92.0, 10.0),
                onSurfaceMuted = n(80.0, 35.0),
                outline = n(62.0, 48.0),
                divider = n(30.0, 84.0),
                accent = a(80.0, 40.0),
                onAccent = a(20.0, 100.0),
                accentContainer = a(30.0, 90.0),
                onAccentContainer = a(90.0, 10.0),
                error = e(80.0, 40.0),
                onError = e(20.0, 100.0),
                errorContainer = e(30.0, 90.0),
                onErrorContainer = e(90.0, 10.0),
                onWallpaper = if (dark) 0xFFFFFFFF.toInt() else n(10.0, 10.0),
                wallpaperShadow = if (dark) 0xFF000000.toInt() else 0,
            )
            return if (highContrast) {
                base.copy(
                    onSurface = n(100.0, 0.0),
                    onSurfaceMuted = n(95.0, 10.0),
                    outline = n(80.0, 30.0),
                )
            } else {
                base
            }
        }

        /** Warm Paper: warm neutral, brown-amber accent. */
        fun warmPaper(dark: Boolean): UiPalette = fromSeeds(
            neutralSeed = 0xFF8A7A63.toInt(),
            accentSeed = 0xFF9A6A1F.toInt(),
            dark = dark,
        )

        /** Slate: blue-grey neutral, steel accent. */
        fun slate(dark: Boolean): UiPalette = fromSeeds(
            neutralSeed = 0xFF5B6B7C.toInt(),
            accentSeed = 0xFF4A6FA5.toInt(),
            dark = dark,
        )

        /** OLED replaces only background with black. */
        fun oled(): UiPalette =
            default(dark = true).copy(background = 0xFF000000.toInt())

        fun highContrast(dark: Boolean): UiPalette = fromSeeds(
            neutralSeed = 0xFF6B6B73.toInt(),
            accentSeed = 0xFFF8BD3C.toInt(),
            dark = dark,
            highContrast = true,
        )
    }
}

/**
 * One seed colour expanded to tones: CIE L* is set to the
 * tone, hue direction in Lab is kept, chroma is scaled down
 * only as far as the sRGB gamut requires.
 */
internal class UiTonalPalette(seedArgb: Int) {
    private val seedLab = UiColorMath.argbToLab(seedArgb)

    fun tone(tone: Double): Int {
        val clamped = tone.coerceIn(0.0, 100.0)
        if (clamped <= 0.0) return 0xFF000000.toInt()
        if (clamped >= 100.0) return 0xFFFFFFFF.toInt()
        var scale = 1.0
        repeat(24) {
            val argb = UiColorMath.labToArgb(
                clamped,
                seedLab[1] * scale,
                seedLab[2] * scale,
            )
            if (argb != null) return argb
            scale *= 0.85
        }
        return UiColorMath.labToArgb(clamped, 0.0, 0.0)
            ?: 0xFF808080.toInt()
    }
}

/** sRGB / XYZ / Lab conversions and WCAG contrast. */
internal object UiColorMath {
    fun relativeLuminance(argb: Int): Double {
        fun linear(channel: Int): Double {
            val srgb = channel / 255.0
            return if (srgb <= 0.04045) {
                srgb / 12.92
            } else {
                ((srgb + 0.055) / 1.055).pow(2.4)
            }
        }
        return 0.2126 * linear((argb shr 16) and 0xFF) +
            0.7152 * linear((argb shr 8) and 0xFF) +
            0.0722 * linear(argb and 0xFF)
    }

    fun contrastRatio(first: Int, second: Int): Double {
        val firstLuminance = relativeLuminance(first)
        val secondLuminance = relativeLuminance(second)
        val lighter = maxOf(firstLuminance, secondLuminance)
        val darker = minOf(firstLuminance, secondLuminance)
        return (lighter + 0.05) / (darker + 0.05)
    }

    /** CIE L* lightness 0..100 of a colour. */
    fun lightness(argb: Int): Double = argbToLab(argb)[0]

    fun argbToLab(argb: Int): DoubleArray {
        fun linear(channel: Int): Double {
            val srgb = channel / 255.0
            return if (srgb <= 0.04045) {
                srgb / 12.92
            } else {
                ((srgb + 0.055) / 1.055).pow(2.4)
            }
        }
        val red = linear((argb shr 16) and 0xFF)
        val green = linear((argb shr 8) and 0xFF)
        val blue = linear(argb and 0xFF)
        // sRGB D65 matrix.
        val x = (red * 0.4124 + green * 0.3576 + blue * 0.1805) / 0.95047
        val y = red * 0.2126 + green * 0.7152 + blue * 0.0722
        val z = (red * 0.0193 + green * 0.1192 + blue * 0.9505) / 1.08883
        fun pivot(value: Double): Double =
            if (value > 0.008856) value.pow(1.0 / 3.0) else 7.787 * value + 16.0 / 116.0
        val fx = pivot(x)
        val fy = pivot(y)
        val fz = pivot(z)
        return doubleArrayOf(
            116.0 * fy - 16.0,
            500.0 * (fx - fy),
            200.0 * (fy - fz),
        )
    }

    /** Lab to ARGB, or null when outside the sRGB gamut. */
    fun labToArgb(lightness: Double, a: Double, b: Double): Int? {
        val fy = (lightness + 16.0) / 116.0
        val fx = fy + a / 500.0
        val fz = fy - b / 200.0
        fun inverse(value: Double): Double {
            val cubed = value * value * value
            return if (cubed > 0.008856) cubed else (value - 16.0 / 116.0) / 7.787
        }
        val x = inverse(fx) * 0.95047
        val y = if (lightness > 903.3 * 0.008856) {
            val ratio = (lightness + 16.0) / 116.0
            ratio * ratio * ratio
        } else {
            lightness / 903.3
        }
        val z = inverse(fz) * 1.08883
        val red = x * 3.2406 + y * -1.5372 + z * -0.4986
        val green = x * -0.9689 + y * 1.8758 + z * 0.0415
        val blue = x * 0.0557 + y * -0.2040 + z * 1.0570
        fun encode(linear: Double): Int? {
            if (linear < -0.001 || linear > 1.001) return null
            val clamped = linear.coerceIn(0.0, 1.0)
            val srgb = if (clamped <= 0.0031308) {
                clamped * 12.92
            } else {
                1.055 * clamped.pow(1.0 / 2.4) - 0.055
            }
            return (srgb * 255.0).toInt().coerceIn(0, 255)
        }
        val redByte = encode(red) ?: return null
        val greenByte = encode(green) ?: return null
        val blueByte = encode(blue) ?: return null
        return (0xFF shl 24) or (redByte shl 16) or
            (greenByte shl 8) or blueByte
    }
}
