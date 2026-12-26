package org.fossify.home.dikciz

import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import android.os.Process
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.ui.scenes.UiHomeWallpaper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

private const val CUTOUT_PX = 100
private const val BAR_PX = 96

/**
 * PL-9.4 to 9.7 pictures: Home's own picture fitted and dimmed, the two pickers and settings rows at large type, a
 * paused app, and a sheet in landscape beside a camera cut-out. Invented apps only (P-11).
 */
@RunWith(RobolectricTestRunner::class)
class Pl9BackgroundPictureTest : UiStageTest() {

    @Before
    fun fresh() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizAppState.forgetAll()
    }

    @After
    fun restore() {
        DikcizAppState.forgetAll()
        UiHomeScenes.reset()
        applyFontScale(1.0f)
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

    /** An invented wide, pale picture in Home's wallpaper folder, shown as [fit] and [dim] say. */
    private fun DikcizHomeActivity.wideOwnPicture(fit: DikcizBackgroundFit, dim: Int) {
        val bitmap = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply {
            shader = LinearGradient(0f, 0f, 900f, 600f, 0xFFF6E7C1.toInt(), 0xFFBFD9F2.toInt(), Shader.TileMode.CLAMP)
        }
        Canvas(bitmap).drawPaint(paint)
        paint.shader = null
        paint.color = Color.WHITE
        Canvas(bitmap).drawCircle(450f, 300f, 160f, paint)
        File(homeConfigStore.wallpaperDirectory, "invented-wide.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        homeConfiguration = checkNotNull(homeConfiguration).copy(
            launcherBackground = DikcizLauncherBackground(
                color = "#1D2B3A",
                wallpaper = "invented-wide.png",
                fit = fit,
                dim = dim,
            ),
        )
        renderConfiguration()
        idle()
    }

    private fun home(
        mode: UiMode,
        after: (DikcizHomeActivity) -> Unit,
    ): View = UiHomeScenes.build(
        context,
        UiHomeScene(
            mode = mode,
            wallpaper = UiHomeWallpaper.Pale,
            widgets = UiHomeScenes.tiles(8, firstRow = 1),
            after = after,
        ),
    )

    // --- Home's own picture -------------------------------------------

    @Test
    fun wholePictureWithColourAroundIt() {
        val root = home(UiMode.Light) { it.wideOwnPicture(DikcizBackgroundFit.Fit, dim = 0) }
        capture("165-background-fit-home-light", root)
    }

    @Test
    fun aDimmedPalePictureTurnsNamesWhite() {
        val root = home(UiMode.Light) { it.wideOwnPicture(DikcizBackgroundFit.Crop, dim = 60) }
        capture("166-background-dim-60-home-light", root)
    }

    @Test
    fun fitPickerLight() {
        val root = home(UiMode.Light) { activity ->
            activity.wideOwnPicture(DikcizBackgroundFit.Fit, dim = 20)
            activity.showBackgroundFitPicker()
            idle()
        }
        capture("167-background-fit-picker-light", root)
        audit(root)
    }

    @Test
    fun dimPickerDark() {
        val root = home(UiMode.Dark) { activity ->
            activity.wideOwnPicture(DikcizBackgroundFit.Crop, dim = 40)
            activity.showBackgroundDimPicker()
            idle()
        }
        capture("168-background-dim-picker-dark", root)
        audit(root)
    }

    // --- settings rows at large type ----------------------------------

    @Test
    fun rowsWithoutAPictureFont13() =
        rows("169-background-rows-no-picture-font-1-3", UiMode.Light, ownPicture = false, fontScale = 1.3f)

    @Test
    fun rowsWithAPictureFont20() =
        rows("170-background-rows-font-2-0", UiMode.Dark, ownPicture = true, fontScale = 2.0f)

    @Test
    @Config(qualifiers = "w320dp-h690dp-xhdpi")
    fun rowsOnANarrowPhone() =
        rows("171-background-rows-320dp", UiMode.Light, ownPicture = true, fontScale = 1.0f, widthDp = 320)

    private fun rows(
        name: String,
        mode: UiMode,
        ownPicture: Boolean,
        fontScale: Float,
        widthDp: Int = 412,
    ) {
        applyFontScale(fontScale)
        var hostView: View? = null
        var row: View? = null
        UiHomeScenes.build(
            context,
            UiHomeScene(
                mode = mode,
                configure = { if (ownPicture) it else it.copy(launcherBackground = null) },
                after = { activity ->
                    val host = activity.settingsHost()
                    host.open(SettingsScreenId.APPEARANCE)
                    idle()
                    hostView = host.hostView
                    row = activity.automationViews["settings:item:background-fit"]
                },
            ),
        )
        val view = checkNotNull(hostView)
        (view.parent as? ViewGroup)?.removeView(view)
        val density = context.resources.displayMetrics.density
        view.measure(
            View.MeasureSpec.makeMeasureSpec((widthDp * density).toInt(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec((915 * density).toInt(), View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        // Wallpaper, fit and dim together in the middle of the screen.
        val target = checkNotNull(row)
        var scroller = target.parent
        while (scroller != null && scroller !is ScrollView) scroller = scroller.parent
        (scroller as? ScrollView)?.let { scroll ->
            val bounds = android.graphics.Rect(0, 0, target.width, target.height)
            scroll.offsetDescendantRectToMyCoords(target, bounds)
            scroll.scrollTo(0, (bounds.centerY() - scroll.height / 2).coerceAtLeast(0))
        }
        capture(name, view, widthDp = widthDp, fontScale = fontScale)
        audit(view)
    }

    // --- paused app ----------------------------------------------------

    @Test
    fun aPausedAppIsGreyOnHome() {
        val own = "example.invented.app1"
        val launcherApps = RuntimeEnvironment.getApplication()
            .getSystemService(android.content.pm.LauncherApps::class.java)
        val root = home(UiMode.Dark) { activity ->
            Shadows.shadowOf(launcherApps).addApplicationInfo(
                Process.myUserHandle(),
                own,
                ApplicationInfo().apply {
                    packageName = own
                    flags = ApplicationInfo.FLAG_SUSPENDED
                },
            )
            activity.refreshPausedApps(arrayOf(own))
            idle()
        }
        capture("172-paused-app-home-dark", root)
    }

    // --- landscape edges ------------------------------------------------

    @Test
    fun aSheetInLandscapeStaysBesideTheCutout() {
        var overlay: View? = null
        val root = home(UiMode.Light) { activity ->
            activity.wideOwnPicture(DikcizBackgroundFit.Crop, dim = 20)
            activity.overlayHost.applyWindowInsets(
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(CUTOUT_PX, 0, 0, 0))
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, BAR_PX, 0))
                    .build(),
            )
            activity.showBackgroundDimPicker()
            idle()
            overlay = activity.overlayHost
        }
        // The sheet alone: Home under it is laid out by Android, which this picture does not have.
        val host = checkNotNull(overlay)
        (host.parent as? ViewGroup)?.removeView(host)
        val frame = FrameLayout(context).apply {
            setBackgroundColor(Color.DKGRAY)
            addView(host, FrameLayout.LayoutParams(-1, -1))
        }
        (root as ViewGroup).removeAllViews()
        capture("173-sheet-landscape-cutout-light", frame, widthDp = 915, heightDp = 412)
    }

    private fun audit(view: View) = assertEquals(
        "",
        UiAudit.audit(view)
            .map { it.key() }
            // Scrolling content extends past the viewport bottom.
            .filterNot { it.startsWith("r7|") && "ScrollView" in it }
            .joinToString("\n"),
    )
}
