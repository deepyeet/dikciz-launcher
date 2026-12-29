package org.fossify.home.dikciz

import android.app.Activity
import android.graphics.Insets
import android.graphics.Rect
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowInsetsCompat
import java.time.Duration
import org.fossify.home.dikciz.drawer.DrawerSlide
import org.fossify.home.dikciz.folders.FolderPanelView
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiHaptic
import org.fossify.home.dikciz.ui.UiHaptics
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiMotion
import org.fossify.home.dikciz.ui.UiPage
import org.fossify.home.dikciz.ui.UiPalette
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.overlay.UiDialog
import org.fossify.home.dikciz.ui.overlay.UiDialogAction
import org.fossify.home.dikciz.ui.overlay.UiMenuPlacement
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.widgets.WidgetPickerCallbacks
import org.fossify.home.dikciz.widgets.WidgetPickerView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment

/**
 * PL-10 Commit A (units 10.1 Motion/Vibration/Back + 10.5 Small/Landscape/Split/Wide):
 * - 10.1: §1.5 token adherence (leaving faster than arriving, reduced motion & animator scale,
 *   predictive Back across overlays/settings/UiPage/pin sheet, resize Back), §1.6 haptics toggle.
 * - 10.5: landscape 320dp Suggested row fit (no icon clipping behind taskbar), FolderPanel height
 *   fit in 320dp landscape, WidgetPicker 640dp column cap + system insets, AlertDialog 560dp cap,
 *   UiOverlayHost split-screen resize refit & landscape free-space menu height.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class Pl10MotionBackSmallWideTest {
    private val controllers = mutableListOf<ActivityController<*>>()

    @Before
    fun setUp() {
        ShadowEnvironment.addExternalDir("shared")
        UiTheme.install(UiPalette.default(dark = true), UiMode.Dark, reduceMotion = false, hapticsEnabled = true)
        Settings.Global.putFloat(
            RuntimeEnvironment.getApplication().contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        controllers.clear()
        UiHomeScenes.reset()
        UiTheme.install(UiPalette.default(dark = true), UiMode.Dark, reduceMotion = false, hapticsEnabled = true)
        Settings.Global.putFloat(
            RuntimeEnvironment.getApplication().contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    }

    private fun hostActivity(widthDp: Int = 412, heightDp: Int = 915): Pair<Activity, UiOverlayHost> {
        RuntimeEnvironment.setQualifiers("w${widthDp}dp-h${heightDp}dp-xhdpi")
        val controller = Robolectric.buildActivity(Activity::class.java).create().start().resume()
        controllers += controller
        val activity = controller.get()
        val root = FrameLayout(activity)
        val host = UiOverlayHost(activity)
        root.addView(host, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        activity.setContentView(root)
        layout(root, activity, widthDp, heightDp)
        return activity to host
    }

    private fun dp(activity: Activity, value: Int): Int =
        UiSize.dp(value, activity.resources.displayMetrics.density)

    private fun layout(view: View, activity: Activity, widthDp: Int, heightDp: Int) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(dp(activity, widthDp), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dp(activity, heightDp), View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, dp(activity, widthDp), dp(activity, heightDp))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    // --- 10.1 Motion, Haptics, Back -----------------------------------

    @Test
    fun reducedMotionHonorsSwitchAndAnimatorDurationScale() {
        val context = RuntimeEnvironment.getApplication()
        assertFalse(UiMotion.reducedMotion(context))

        UiTheme.install(UiPalette.default(true), UiMode.Dark, reduceMotion = true, hapticsEnabled = true)
        assertTrue(UiMotion.reducedMotion(context))

        UiTheme.install(UiPalette.default(true), UiMode.Dark, reduceMotion = false, hapticsEnabled = true)
        assertFalse(UiMotion.reducedMotion(context))

        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertTrue(UiMotion.reducedMotion(context))
    }

    @Test
    fun drawerSlideClosingUsesOutTokenFasterThanOpening() {
        val (activity, _) = hostActivity()
        val view = FrameLayout(activity)
        layout(view, activity, 412, 915)
        val slide = DrawerSlide(view)
        slide.dragTo(0f)
        var opened = false
        slide.play(open = true) { opened = true }
        val openAnimator = DrawerSlide::class.java.getDeclaredField("animator").apply { isAccessible = true }
            .get(slide) as android.animation.ValueAnimator
        assertEquals(UiMotion.IN_MS, openAnimator.duration)
        assertEquals(UiMotion.inInterpolator, openAnimator.interpolator)

        var closed = false
        slide.play(open = false) { closed = true }
        val closeAnimator = DrawerSlide::class.java.getDeclaredField("animator").apply { isAccessible = true }
            .get(slide) as android.animation.ValueAnimator
        assertEquals(UiMotion.OUT_MS, closeAnimator.duration)
        assertEquals(UiMotion.outInterpolator, closeAnimator.interpolator)
        assertTrue(closeAnimator.duration < openAnimator.duration)
        slide.stop()
        assertFalse(opened && closed)
    }

    @Test
    fun drawerPeekOnlyWhenBackWillCloseIt() {
        // D30-1 one-press (default): a query at the top still
        // closes, so the peek leans out. Layered: a query
        // layer means Back clears text, no peek.
        val (activity, _) = hostActivity()
        val view = DikcizAppDrawerView(activity)
        layout(view, activity, 412, 915)
        view.open(UiFixtures.apps(12))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(view.willCloseOnBack())
        view.searchInput.setText("aur")
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(view.willCloseOnBack())
        view.applyDrawerNavigation(
            org.fossify.home.dikciz.drawer.DikcizDrawerNavigation(
                backBehavior =
                    org.fossify.home.dikciz.drawer
                        .DrawerBackMode.Layered,
            ),
        )
        assertFalse(view.willCloseOnBack())
        view.setBackProgress(1f)
        assertEquals(1f, view.openProgress, 0.001f)
        view.clearSearch()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(view.willCloseOnBack())
    }

    @Test
    fun predictiveBackNeverShrinksSheetBehindNonCancellableDialog() {
        val (activity, host) = hostActivity()
        val sheet = UiSheet.show(host, "Sheet", TextView(activity).apply { text = "Body" })
        val dialog = UiDialog.show(
            host,
            "Locked",
            message = "Must confirm",
            actions = listOf(UiDialogAction("OK")),
            cancellable = false,
        )!!
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        host.setBackProgress(1f)
        assertEquals(1f, sheet.card.scaleX, 0.001f)
        assertEquals(1f, sheet.card.alpha, 0.001f)
        assertEquals(1f, dialog.card.scaleX, 0.001f)
        assertEquals(1f, dialog.card.alpha, 0.001f)
    }

    @Test
    fun predictiveBackUnderReducedMotionFadesWithoutScaling() {
        UiTheme.install(UiPalette.default(true), UiMode.Dark, reduceMotion = true, hapticsEnabled = true)
        val (activity, host) = hostActivity()
        val entry = host.showMenu(TextView(activity).apply { text = "Menu" }, "Menu")
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        entry.card.alpha = 1f

        host.setBackProgress(1f)
        assertEquals(1f, entry.card.scaleX, 0.001f)
        assertEquals(1f, entry.card.scaleY, 0.001f)
        assertTrue(entry.card.alpha < 1f)
    }

    @Test
    fun uiPageSupportsPredictiveBackAndOnBackHandler() {
        val (activity, _) = hostActivity()
        var backCalls = 0
        val page = UiPage(
            context = activity,
            title = "Test page",
            content = TextView(activity).apply { text = "Content" },
            backLabel = "Back",
            closeLabel = "Close",
        )
        page.onBack = { backCalls += 1 }
        page.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        page.setBackProgress(1f)
        page.cancelBackProgress()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))

        @Suppress("DEPRECATION")
        page.onBackPressed()
        assertEquals(1, backCalls)
        page.dismiss()
    }

    @Test
    fun hapticsSettingSilencesKitHaptics() {
        val (activity, _) = hostActivity()
        val fired = mutableListOf<Int>()
        val probe = object : View(activity) {
            override fun performHapticFeedback(feedbackConstant: Int): Boolean {
                fired += feedbackConstant
                return true
            }
        }
        UiTheme.install(UiPalette.default(true), UiMode.Dark, reduceMotion = false, hapticsEnabled = false)
        UiHaptic.entries.forEach { UiHaptics.perform(probe, it) }
        assertTrue(fired.isEmpty())

        UiTheme.install(UiPalette.default(true), UiMode.Dark, reduceMotion = false, hapticsEnabled = true)
        UiHaptics.perform(probe, UiHaptic.Refused)
        assertEquals(1, fired.size)
        assertEquals(UiHaptics.constantFor(UiHaptic.Refused, android.os.Build.VERSION.SDK_INT), fired.single())
    }

    @Test
    fun backClosesActiveWidgetResizeAndSettingsPredictiveBackWorks() {
        var verified = false
        UiHomeScenes.build(
            RuntimeEnvironment.getApplication(),
            UiHomeScene(
                mode = UiMode.Dark,
                widgets = UiHomeScenes.tiles(4, firstRow = 1),
                after = { home ->
                    val widget = home.homeConfiguration!!.pages.first().widgets.first()
                    val widgetView = checkNotNull(home.automationViews[home.widgetSemanticID(widget.id)])
                    home.beginWidgetResize(widget, widgetView)
                    assertTrue(home.dragState.activeWidgetResize != null)

                    @Suppress("DEPRECATION")
                    home.onBackPressed()
                    assertNull(home.dragState.activeWidgetResize)

                    val settings = home.settingsHost()
                    settings.open(SettingsScreenId.ROOT)
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    settings.setBackProgress(0.8f)
                    settings.cancelBackProgress()
                    assertTrue(settings.isOpen)
                    @Suppress("DEPRECATION")
                    home.onBackPressed()
                    assertFalse(settings.isOpen)
                    verified = true
                },
            ),
        )
        assertTrue(verified)
    }

    // --- 10.5 Small, Landscape, Split-Screen, 600dp+ Width Caps -------

    @Test
    fun landscapeShortSuggestionsWidgetFitsWithoutClippingIcons() {
        val (activity, _) = hostActivity(widthDp = 640, heightDp = 320)
        val widget = DikcizSuggestionsWidgetView(activity).apply {
            gridLayout = true
            showLabels = true
            showWhyLabels = true
        }
        val entries = (0 until 4).map { idx ->
            DikcizSuggestionStripView.Entry(
                key = "app$idx",
                label = UiFixtures.labels[idx],
                why = "Often used",
                icon = UiFixtures.icon(idx),
                semanticID = "launcher:suggestion:test:$idx",
                onSelected = {},
                onLongPressed = {},
            )
        }
        // Short 24dp widget box (like 640x320dp landscape starter cell after padding).
        layout(widget, activity, widthDp = 600, heightDp = 24)
        widget.setEntries(entries, columns = 4, emptyText = "Empty")
        layout(widget, activity, widthDp = 600, heightDp = 24)

        val images = findViews(widget, ImageView::class.java)
        assertEquals(4, images.size)
        images.forEach { image ->
            assertEquals(ImageView.ScaleType.FIT_CENTER, image.scaleType)
            assertTrue("Icon height ${image.height} must fit inside 24dp (${dp(activity, 24)}px)", image.height <= dp(activity, 24))
        }
        // No labels remain when height is 24dp.
        assertTrue(findViews(widget, TextView::class.java).isEmpty())

        // Portrait height (160dp) keeps full 48dp icons and labels.
        layout(widget, activity, widthDp = 380, heightDp = 160)
        widget.setEntries(entries, columns = 4, emptyText = "Empty")
        layout(widget, activity, widthDp = 380, heightDp = 160)
        val portraitImages = findViews(widget, ImageView::class.java)
        assertEquals(4, portraitImages.size)
        assertEquals(dp(activity, 48), portraitImages.first().height)
        assertTrue(findViews(widget, TextView::class.java).isNotEmpty())
    }

    @Test
    fun folderPanelFitsInside320dpLandscapeWindowAndCapsAt560dpWide() {
        val (activity, host) = hostActivity(widthDp = 640, heightDp = 320)
        val panel = FolderPanelView(
            context = activity,
            title = "Travel",
            initialByUse = false,
            canEdit = true,
            onRename = {},
            onToggleOrder = {},
            onClose = {},
        )
        val entries = (0 until 16).map { idx ->
            val app = UiFixtures.app(idx % UiFixtures.labels.size)
            FolderPanelView.MemberEntry(app, "${app.component.flattenToShortString()}#$idx", UiFixtures.icon(idx), true)
        }
        panel.bindMembers(entries, onTap = {})
        val entry = host.showDialog(panel, "Travel")!!
        layout(host.parent as View, activity, 640, 320)

        assertTrue("FolderPanel height ${entry.card.height} exceeded 320dp (${dp(activity, 320)}px)", entry.card.height <= dp(activity, 320))
        assertTrue("FolderPanel width ${entry.card.width} exceeded 560dp (${dp(activity, 560)}px)", entry.card.width <= dp(activity, 560))
    }

    @Test
    fun widgetPickerCapsColumnAt640dpAndAppliesSystemInsets() {
        val (activity, _) = hostActivity(widthDp = 840, heightDp = 600)
        val picker = WidgetPickerView(
            context = activity,
            categories = emptyList(),
            grid = DikcizNativeGrid.BUNDLED_DEFAULT,
            isPageFull = false,
            callbacks = WidgetPickerCallbacks(
                onClose = {},
                onSelectEntry = {},
                onBeginDragEntry = { _, _, _, _ -> false },
            ),
        )
        val insets = WindowInsetsCompat.Builder()
            .setInsets(
                WindowInsetsCompat.Type.systemBars(),
                androidx.core.graphics.Insets.toCompatInsets(Insets.of(dp(activity, 20), dp(activity, 32), dp(activity, 16), dp(activity, 24))),
            )
            .build()
        androidx.core.view.ViewCompat.dispatchApplyWindowInsets(picker, insets)
        layout(picker, activity, 840, 600)

        val column = picker.getChildAt(0)
        assertEquals(dp(activity, UiSize.SETTINGS_COLUMN_MAX_WIDTH_DP), column.width)
        assertEquals(dp(activity, 32), column.paddingTop)
        assertEquals(dp(activity, 20), column.paddingLeft)
        assertEquals(dp(activity, 16), column.paddingRight)
        assertEquals(dp(activity, 24), column.paddingBottom)
    }

    @Test
    fun alertDialogCapsWidthAt560dpOnWideScreen() {
        val (activity, _) = hostActivity(widthDp = 840, heightDp = 600)
        val dialog = DikcizDialogs.confirm(
            context = activity,
            title = "Confirm action",
            message = "This tests the 560dp dialog width cap.",
            confirmLabel = "Confirm",
            onConfirm = {},
        )
        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val layoutWidth = dialog.window?.attributes?.width ?: 0
        assertEquals(dp(activity, UiSize.DIALOG_MAX_WIDTH_DP), layoutWidth)
        dialog.dismiss()
    }

    @Test
    fun overlayHostRefitsSheetAndMenuOnSplitScreenResizeAndRespectsTopInset() {
        val (activity, host) = hostActivity(widthDp = 840, heightDp = 600)
        val root = host.parent as View
        val sheet = UiSheet.show(host, "Choose", TextView(activity).apply { text = "Body" })
        layout(root, activity, 840, 600)
        assertEquals(dp(activity, 640), sheet.card.width)

        // Split-screen shrink to 320dp wide.
        layout(root, activity, 320, 480)
        assertEquals(dp(activity, 320), sheet.card.width)

        // Expand back to 840dp wide -> re-capped at 640dp.
        layout(root, activity, 840, 600)
        assertEquals(dp(activity, 640), sheet.card.width)

        host.dismissAll()
        host.applyWindowInsets(
            WindowInsetsCompat.Builder()
                .setInsets(
                    WindowInsetsCompat.Type.systemBars(),
                    androidx.core.graphics.Insets.toCompatInsets(Insets.of(0, dp(activity, 28), 0, 0)),
                )
                .build(),
        )
        val menuCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(activity).apply { text = "Row"; minimumHeight = dp(activity, 200) })
        }
        val menu = host.showMenu(menuCard, "Menu", anchor = Rect(0, 0, dp(activity, 840), dp(activity, 600)))
        layout(root, activity, 840, 320)
        val params = menu.card.layoutParams as FrameLayout.LayoutParams
        assertTrue("Menu top ${params.topMargin} must stay below 28dp status bar", params.topMargin >= dp(activity, 28))

        // Free-space menu in 320dp landscape uses full available height minus margins (not 60% cap).
        val placement = UiMenuPlacement.place(
            hostWidth = 640,
            hostHeight = 296,
            anchor = Rect(0, 0, 640, 296),
            menuWidth = 260,
            menuHeight = 248,
            margin = 8,
        )
        assertEquals(248, placement.height)
    }

    private fun <T : View> findViews(root: View, type: Class<T>): List<T> {
        val out = mutableListOf<T>()
        if (type.isInstance(root)) out += type.cast(root)!!
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) out += findViews(root.getChildAt(i), type)
        }
        return out
    }
}
