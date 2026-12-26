package org.fossify.home.dikciz.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Build

/** Light, Dark or System (plan 1.2, appearance.mode). */
internal enum class UiMode(val persistedValue: String) {
    Light("light"),
    Dark("dark"),
    System("system"),
    ;

    companion object {
        fun fromPersistedValue(value: String): UiMode? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

/**
 * The palette every surface draws with right now. The host
 * (activity) resolves it from appearance.mode, the selected
 * theme's seeds and the system night setting, and installs it
 * here; kit parts read [current] and never a colour literal.
 * Main thread only, like the views that read it.
 */
internal object UiTheme {
    @Volatile
    var current: UiPalette = UiPalette.default(dark = true)
        private set

    @Volatile
    var mode: UiMode? = null
        private set

    @Volatile
    var reduceMotion: Boolean = false
        private set

    @Volatile
    var hapticsEnabled: Boolean = true
        private set

    /** False until a surface resolved the owner's palette in this process. */
    @Volatile
    var installed: Boolean = false
        private set

    fun install(
        palette: UiPalette,
        mode: UiMode?,
        reduceMotion: Boolean,
        hapticsEnabled: Boolean,
    ) {
        current = palette
        this.mode = mode
        this.reduceMotion = reduceMotion
        this.hapticsEnabled = hapticsEnabled
        installed = true
    }

    /**
     * The choice to mark as current. Existing installs have no
     * appearance.mode: mark the lightness on screen. Display
     * only; nothing is written until the owner chooses.
     */
    fun markedMode(mode: UiMode?, dark: Boolean): UiMode =
        mode ?: if (dark) UiMode.Dark else UiMode.Light

    fun systemNight(context: Context): Boolean =
        context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES

    /**
     * Which mode applies: an explicit appearance.mode wins;
     * an existing install with a theme keeps that theme's
     * lightness; a new install (no mode, no theme) is System.
     */
    fun resolveDark(
        mode: UiMode?,
        systemNight: Boolean,
        themeBackgroundArgb: Int?,
    ): Boolean = when (mode) {
        UiMode.Light -> false
        UiMode.Dark -> true
        UiMode.System -> systemNight
        null -> themeBackgroundArgb?.let {
            UiColorMath.lightness(it) < 50.0
        } ?: systemNight
    }

    /**
     * Wallpaper colours (Android 12+): the same tone table on
     * the system palettes. The platform accent/neutral seeds
     * are re-toned by [UiPalette.fromSeeds], which also covers
     * the Android 12/13 missing surface steps by mixing from
     * the seed. Null before API 31.
     */
    fun wallpaperPalette(context: Context, dark: Boolean): UiPalette? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val neutralSeed = context.getColor(
            if (dark) {
                android.R.color.system_neutral1_800
            } else {
                android.R.color.system_neutral1_200
            },
        )
        val accentSeed = context.getColor(
            if (dark) {
                android.R.color.system_accent1_200
            } else {
                android.R.color.system_accent1_600
            },
        )
        return UiPalette.fromSeeds(neutralSeed, accentSeed, dark)
    }
}
