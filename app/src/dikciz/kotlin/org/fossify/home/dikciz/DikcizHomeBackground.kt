package org.fossify.home.dikciz

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.widget.ImageView
import org.fossify.home.R
import org.fossify.home.dikciz.ui.colorValue

/** PL-9.4: draws Home's own picture as [background] says: how it meets the screen, and how much it is darkened. */
internal fun ImageView.showBackgroundPicture(bitmap: Bitmap, background: DikcizLauncherBackground) {
    setImageBitmap(bitmap)
    scaleType = when (background.fit) {
        DikcizBackgroundFit.Crop -> ImageView.ScaleType.CENTER_CROP
        DikcizBackgroundFit.Fit -> ImageView.ScaleType.FIT_CENTER
        DikcizBackgroundFit.Stretch -> ImageView.ScaleType.FIT_XY
    }
    // Beside a fitted picture is the background colour, never Android's wallpaper.
    setBackgroundColor(
        if (background.fit == DikcizBackgroundFit.Fit) background.colorValue else Color.TRANSPARENT,
    )
    foreground = background.dim.takeIf { it > 0 }?.let { percent ->
        ColorDrawable(Color.argb(percent * OPAQUE / PERCENT, 0, 0, 0))
    }
}

/**
 * Android's own choice of wallpaper apps; Frecency needs no right for it. A phone where nothing can answer says so
 * instead of doing nothing (P-7). Returns whether the chooser started.
 */
internal fun Context.openWallpaperChooser(): Boolean {
    val chooser = Intent.createChooser(
        Intent(Intent.ACTION_SET_WALLPAPER),
        getString(R.string.dikciz_settings_wallpaper),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val started = runCatching { startActivity(chooser) }.isSuccess
    if (!started) DikcizMessages.show(this, R.string.dikciz_wallpaper_chooser_failed, long = true)
    return started
}

private const val OPAQUE = 255
private const val PERCENT = 100
