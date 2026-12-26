package org.fossify.home.dikciz

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.os.Process
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.ui.WallpaperTone
import org.fossify.home.dikciz.ui.WallpaperToneJudge
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

/**
 * PL-9.4 to 9.7: how Home's own picture meets the screen, the window that grows from the icon, apps that cannot run
 * now, and the edges content stays out of. Invented apps only (P-11).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class Pl9BackgroundOpeningTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val own = "example.invented.app0"

    @Before
    fun fresh() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizAppState.forgetAll()
    }

    @After
    fun restore() {
        DikcizAppState.forgetAll()
        UiHomeScenes.reset()
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

    private fun atHome(
        configure: (HomeConfiguration) -> HomeConfiguration = { it },
        block: DikcizHomeActivity.() -> Unit,
    ) {
        var ran = false
        UiHomeScenes.build(
            context,
            UiHomeScene(
                widgets = UiHomeScenes.tiles(4),
                configure = configure,
                after = { activity ->
                    activity.block()
                    ran = true
                },
            ),
        )
        assertTrue(ran)
    }

    private fun parse(background: String): DikcizLauncherBackground =
        DikcizLauncherBackgroundCodec.parseRequired(JSONObject("""{"background": $background}"""), "test")

    private fun written(background: DikcizLauncherBackground): Set<String> =
        with(DikcizLauncherBackgroundCodec) { background.toJson() }.keys().asSequence().toSet()

    // --- 9.4 configuration --------------------------------------------

    @Test
    fun fitAndDimAreWrittenOnlyWhenChanged() {
        val untouched = parse("""{"color": "#101318", "wallpaper": "own.png"}""")
        assertEquals(DikcizBackgroundFit.Crop, untouched.fit)
        assertEquals(0, untouched.dim)
        assertEquals(setOf("color", "wallpaper"), written(untouched))
        val defaultsSpelledOut = parse("""{"color": "#101318", "wallpaper": "own.png", "fit": "crop", "dim": 0}""")
        assertEquals(untouched, defaultsSpelledOut)
        assertEquals(setOf("color", "wallpaper"), written(defaultsSpelledOut))
        val changed = parse("""{"color": "#101318", "wallpaper": "own.png", "fit": "stretch", "dim": 80}""")
        assertEquals(DikcizBackgroundFit.Stretch, changed.fit)
        assertEquals(80, changed.dim)
        assertEquals(setOf("color", "wallpaper", "fit", "dim"), written(changed))
        assertEquals(changed, parse(with(DikcizLauncherBackgroundCodec) { changed.toJson() }.toString()))
    }

    @Test
    fun aFitOrDimThatMeansNothingIsRefusedWithItsName() {
        val bad = listOf(
            """"fit": "cover"""" to "fit",
            """"fit": 1""" to "fit",
            """"dim": 81""" to "dim",
            """"dim": -1""" to "dim",
            """"dim": 20.5""" to "dim",
            """"dim": "20"""" to "dim",
            """"position": "top"""" to "position",
        )
        for ((pair, name) in bad) {
            try {
                parse("""{"color": "#101318", $pair}""")
                fail("$pair was accepted")
            } catch (refused: HomeConfigException) {
                assertTrue(refused.message, name in refused.message.orEmpty())
            }
        }
    }

    @Test
    fun theAppearanceToolNamesBothKeys() {
        val tools = DikcizMcpControlPlane.toolCatalogue().getJSONArray("tools")
        val set = (0 until tools.length()).map { tools.getJSONObject(it) }
            .first { it.getString("name") == "frecency_appearance_set" }
            .getString("description")
        assertTrue(set, "fit crop|fit|stretch" in set)
        assertTrue(set, "dim 0-80" in set)
    }

    // --- 9.4 drawing and tone -----------------------------------------

    private fun white(width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

    @Test
    fun theToneIsJudgedOnWhatTheScreenShows() {
        val screen = context.resources.displayMetrics
        val plain = DikcizLauncherBackground(color = "#000000", wallpaper = "own.png")
        val picture = white(100, 200)
        assertEquals(WallpaperTone.Bright, WallpaperToneJudge.pictureTone(picture, plain, screen))
        assertEquals(WallpaperTone.Dark, WallpaperToneJudge.pictureTone(picture, plain.copy(dim = 80), screen))
        // A wide picture shown whole on a tall screen is mostly the black around it.
        val fitted = plain.copy(fit = DikcizBackgroundFit.Fit)
        assertEquals(WallpaperTone.Dark, WallpaperToneJudge.pictureTone(white(400, 40), fitted, screen))
        assertEquals(WallpaperTone.Bright, WallpaperToneJudge.pictureTone(white(400, 40), plain, screen))
    }

    @Test
    fun thePictureIsDrawnAsChosen() {
        val view = ImageView(context)
        val picture = white(10, 20)
        view.showBackgroundPicture(picture, DikcizLauncherBackground(wallpaper = "own.png"))
        assertEquals(ImageView.ScaleType.CENTER_CROP, view.scaleType)
        assertNull(view.foreground)
        assertEquals(Color.TRANSPARENT, (view.background as ColorDrawable).color)
        view.showBackgroundPicture(
            picture,
            DikcizLauncherBackground(color = "#203040", wallpaper = "own.png", fit = DikcizBackgroundFit.Fit, dim = 40),
        )
        assertEquals(ImageView.ScaleType.FIT_CENTER, view.scaleType)
        assertEquals(Color.parseColor("#203040"), (view.background as ColorDrawable).color)
        assertEquals(102, Color.alpha((view.foreground as ColorDrawable).color))
        view.showBackgroundPicture(picture, DikcizLauncherBackground(fit = DikcizBackgroundFit.Stretch))
        assertEquals(ImageView.ScaleType.FIT_XY, view.scaleType)
        assertNull(view.foreground)
    }

    // --- 9.4 settings -------------------------------------------------

    private fun texts(view: View): List<String> = when (view) {
        is TextView -> listOf(view.text.toString())
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun bothRowsAreSettingsOfAppearance() {
        for (id in listOf("settings:item:background-fit", "settings:item:background-dim")) {
            val row = SettingsRegistry.rows.first { it.id == id }
            assertEquals(SettingsScreenId.APPEARANCE, row.screen)
        }
    }

    @Test
    fun withoutAPictureOfItsOwnThePickerSaysSoAndChangesNothing() = atHome(
        configure = { it.copy(launcherBackground = null) },
    ) {
        showBackgroundFitPicker()
        idle()
        val message = getString(R.string.dikciz_settings_background_no_picture_message)
        assertTrue(message in texts(overlayHost))
        assertNull(homeConfiguration?.launcherBackground)
        assertNull(automationViews["settings:background-fit:fit"])
    }

    @Test
    fun choosingFitAndDimSavesOnlyThose() = atHome {
        val wallpaper = homeConfiguration?.launcherBackground?.wallpaper
        assertNotNull(wallpaper)
        // The scene hands Home its configuration directly; the pickers read the stored one.
        homeConfigStore.save(
            checkNotNull(homeConfiguration),
            DikcizUndoContext.fromActor(DikcizActor.ownerUi("test"), "test"),
        )
        showBackgroundFitPicker()
        idle()
        checkNotNull(automationViews["settings:background-fit:fit"]).performClick()
        idle()
        showBackgroundDimPicker()
        idle()
        checkNotNull(automationViews["settings:background-dim:40"]).performClick()
        idle()
        val saved = checkNotNull(homeConfigStore.loadOrCreate().launcherBackground)
        assertEquals(wallpaper, saved.wallpaper)
        assertEquals(DikcizBackgroundFit.Fit, saved.fit)
        assertEquals(40, saved.dim)
        val picture = findViewById<ImageView>(R.id.dikciz_launcher_wallpaper)
        assertEquals(ImageView.ScaleType.FIT_CENTER, picture.scaleType)
        assertNotNull(picture.foreground)
    }

    @Test
    fun wallpaperOpensAndroidsChoiceOfApps() = atHome {
        val shadow = Shadows.shadowOf(this)
        while (shadow.nextStartedActivity != null) Unit
        assertTrue(openWallpaperChooser())
        val chooser = checkNotNull(shadow.nextStartedActivity)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val inner = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertEquals(Intent.ACTION_SET_WALLPAPER, inner?.action)
    }

    // --- 9.5 opening --------------------------------------------------

    private fun DikcizHomeActivity.tapTile(): Pair<Intent, android.os.Bundle?> {
        val shadow = Shadows.shadowOf(this)
        while (shadow.nextStartedActivityForResult != null) Unit
        checkNotNull(automationViews[appSemanticID("tile0")]).performClick()
        val started = checkNotNull(shadow.nextStartedActivityForResult)
        assertEquals(own, started.intent.component?.packageName)
        return started.intent to started.options
    }

    @Test
    fun aTappedTileStartsTheAppFromItsIcon() = atHome {
        val (intent, options) = tapTile()
        val tile = checkNotNull(automationViews[appSemanticID("tile0")]) as ViewGroup
        val icon = tile.getChildAt(0)
        val position = IntArray(2)
        icon.getLocationOnScreen(position)
        assertEquals(
            Rect(position[0], position[1], position[0] + icon.width, position[1] + icon.height),
            intent.sourceBounds,
        )
        assertEquals(ANIM_CLIP_REVEAL, checkNotNull(options).getInt("android:activity.animType"))
        // Nothing lingers for the next start: a gesture or a remote command gets Android's own transition.
        assertNull(DikcizOpeningOrigin.bounds)
        assertNull(DikcizOpeningOrigin.options)
        launchExplicitComponent(checkNotNull(intent.component))
        val later = checkNotNull(Shadows.shadowOf(this).nextStartedActivityForResult)
        assertNull(later.intent.sourceBounds)
        assertNull(later.options)
    }

    /** A finger on the cell, as the taskbar, Frequent and app list take it: they never call performClick. */
    private fun DikcizHomeActivity.fingerTap(view: View) {
        val time = android.os.SystemClock.uptimeMillis()
        for (action in intArrayOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val event = android.view.MotionEvent.obtain(time, time, action, 5f, 5f, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    @Test
    fun aFingerOnACellThatCanBeDraggedAlsoStartsFromTheIcon() = atHome {
        val application = DikcizLaunchableApp("Invented", android.content.ComponentName(own, "$own.Main"))
        val cell = checkNotNull(automationViews[appSemanticID("tile0")])
        var seen: Rect? = null
        val plain = View(this).also { (window.decorView as ViewGroup).addView(it, 80, 80) }
        val row = View(this).also { (window.decorView as ViewGroup).addView(it, 80, 80) }
        idle()
        assertTrue(cell.isAttachedToWindow)
        plain.layout(0, 0, 80, 80)
        row.layout(0, 0, 80, 80)
        installExternalDragSource(
            view = plain,
            application = application,
            surface = InteractionSurface.DockCell,
            onTap = { seen = DikcizOpeningOrigin.bounds },
            onHold = {},
        )
        fingerTap(plain)
        assertNotNull("taskbar and Frequent cells", seen)
        seen = null
        installDynamicExternalDragSource(
            view = row,
            surface = InteractionSurface.DrawerCell,
            appProvider = { application },
            onTap = { seen = DikcizOpeningOrigin.bounds },
            onHold = { _, _ -> },
        )
        fingerTap(row)
        assertNotNull("app list rows", seen)
        assertNull(DikcizOpeningOrigin.bounds)
    }

    @Test
    fun reduceMotionTurnsTheGrowingWindowOff() = atHome(
        configure = { it.copy(appearance = it.appearance.copy(reduceMotion = true)) },
    ) {
        val (intent, options) = tapTile()
        assertNull(options)
        assertNotNull(intent.sourceBounds)
    }

    // --- 9.5 paused and turned off ------------------------------------

    @Test
    fun aPausedAppsIconLosesItsColour() {
        var paused = true
        val cache = DikcizAppIconCache(
            context,
            executor = { it.run() },
            mainPoster = { it.run() },
            isPaused = { _, name, _ -> paused && name == own },
        )
        val target = AppTargetKey("$own/$own.Main", own)
        assertNotNull((cache.icon(target, 48) as BitmapDrawable).colorFilter)
        assertNotNull((cache.packageIcon(own, 48) as BitmapDrawable).colorFilter)
        assertNull((cache.icon(AppTargetKey("other/other.Main", "other"), 48) as BitmapDrawable).colorFilter)
        paused = false
        assertNull((cache.icon(target, 48) as BitmapDrawable).colorFilter)
    }

    @Test
    fun anIconThatFillsInLaterAsksForAFrame() {
        var frames = 0
        val source = object : IconSource {
            override fun load(context: Context, target: AppTargetKey) = ColorDrawable(Color.RED)
            override fun loadPackage(context: Context, packageName: String) = ColorDrawable(Color.RED)
        }
        val cache = DikcizAppIconCache(context, source, executor = { it.run() }, mainPoster = { it.run() })
        cache.onIconLanded = { frames++ }
        cache.icon(AppTargetKey("$own/$own.Main", own), 48)
        cache.packageIcon("other", 48)
        cache.packageIcon("other", 48)
        assertEquals(2, frames)
    }

    private fun suspend(packageName: String) {
        val launcherApps = context.getSystemService(android.content.pm.LauncherApps::class.java)
        Shadows.shadowOf(launcherApps).addApplicationInfo(
            Process.myUserHandle(),
            packageName,
            ApplicationInfo().apply {
                this.packageName = packageName
                flags = ApplicationInfo.FLAG_SUSPENDED
            },
        )
    }

    @Test
    fun aPausedAppIsGreyAndSaidToBePausedAndStillStarts() = atHome {
        suspend(own)
        refreshPausedApps(arrayOf(own))
        idle()
        val tile = checkNotNull(automationViews[appSemanticID("tile0")]) as ViewGroup
        assertTrue(tile.contentDescription.toString(), tile.contentDescription.contains(", paused"))
        assertNotNull((tile.getChildAt(0) as ImageView).drawable.colorFilter)
        // Android shows who paused it and why, so the start is left to happen.
        tapTile()
    }

    @Test
    fun aTurnedOffAppKeepsItsTileAndSaysWhy() = atHome {
        val packages = Shadows.shadowOf(context.packageManager)
        packages.getInternalMutablePackageInfo(own).applicationInfo!!.enabled = false
        packages.getInternalMutablePackageInfo(own).activities?.forEach { it.applicationInfo.enabled = false }
        refreshHomeAppTiles(own)
        idle()
        val tile = checkNotNull(automationViews[appSemanticID("tile0")])
        assertTrue(tile.contentDescription.toString(), tile.contentDescription.contains("turned off"))
        val shadow = Shadows.shadowOf(this)
        while (shadow.nextStartedActivity != null) Unit
        tile.performClick()
        idle()
        assertNull(shadow.nextStartedActivity)
        val said = texts(overlayHost)
        val name = applicationLabel(own) ?: own
        assertTrue(said.toString(), getString(R.string.dikciz_app_turned_off, name) in said)
        assertTrue(said.toString(), said.none { it == getString(R.string.dikciz_unavailable_app) })
    }

    // --- 9.7 edges ----------------------------------------------------

    @Test
    fun sheetsDialogsAndMenusStayOutOfTheSideEdges() {
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).create().visible().get()
        val host = UiOverlayHost(activity)
        activity.setContentView(host)
        fun layout() {
            idle()
            host.measure(
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY),
            )
            host.layout(0, 0, WIDTH, HEIGHT)
        }
        layout()
        host.applyWindowInsets(
            WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(CUTOUT, 0, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, BAR, 0))
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS, 0, 0))
                .build(),
        )
        fun card() = View(activity).apply {
            layoutParams = FrameLayout.LayoutParams(WIDTH, 100)
            minimumHeight = 100
        }
        fun left(view: View) = Rect().also { host.offsetDescendantRectToMyCoords(view, it) }.left

        val sheet = card()
        host.showSheet(sheet, "sheet")
        layout()
        assertTrue("sheet ${left(sheet)}", left(sheet) >= CUTOUT)
        assertTrue("sheet ${left(sheet) + sheet.width}", left(sheet) + sheet.width <= WIDTH - BAR)
        host.dismissAll()

        // A sheet taller than a short screen stops under the status bar; a full-screen panel keeps the window.
        val tall = card().apply { minimumHeight = HEIGHT * 2 }
        host.showSheet(tall, "tall")
        layout()
        assertEquals(STATUS, Rect().also { host.offsetDescendantRectToMyCoords(tall, it) }.top)
        host.dismissAll()
        val panel = View(activity)
        host.showFullScreenPanel(panel, "panel")
        layout()
        assertEquals(0, Rect().also { host.offsetDescendantRectToMyCoords(panel, it) }.top)
        host.dismissAll()

        val dialog = View(activity).apply { minimumHeight = 100 }
        host.showDialog(dialog, "dialog")
        layout()
        assertTrue("dialog ${left(dialog)}", left(dialog) >= CUTOUT)
        assertTrue("dialog ${left(dialog) + dialog.width}", left(dialog) + dialog.width <= WIDTH - BAR)
        host.dismissAll()

        for (anchor in listOf(Rect(0, 300, 40, 340), Rect(WIDTH - 40, 300, WIDTH, 340))) {
            val menu = View(activity).apply { minimumHeight = 100 }
            host.showMenu(menu, "menu", anchor)
            layout()
            layout()
            assertTrue("menu ${left(menu)} $anchor", left(menu) >= CUTOUT)
            assertTrue("menu ${left(menu) + menu.width} $anchor", left(menu) + menu.width <= WIDTH - BAR)
            host.dismissAll()
        }
        assertFalse(host.hasModal)
    }

    private companion object {
        const val ANIM_CLIP_REVEAL = 11
        const val WIDTH = 1600
        const val HEIGHT = 700
        const val CUTOUT = 120
        const val BAR = 90
        const val STATUS = 48
    }
}
