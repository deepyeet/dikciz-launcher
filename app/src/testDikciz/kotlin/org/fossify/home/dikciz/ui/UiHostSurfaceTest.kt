package org.fossify.home.dikciz.ui

import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.WindowCompat
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizAppearanceConfiguration
import org.fossify.home.dikciz.DikcizHomeActivity
import org.fossify.home.dikciz.DikcizLimits
import org.fossify.home.dikciz.DikcizLogLevel
import org.fossify.home.dikciz.DikcizLoggingConfiguration
import org.fossify.home.dikciz.DikcizMessages
import org.fossify.home.dikciz.HomeConfiguration
import org.fossify.home.dikciz.HomePage
import org.fossify.home.dikciz.PagePosition
import org.fossify.home.dikciz.SettingsScreenId
import org.fossify.home.dikciz.openSettingsHost
import org.fossify.home.dikciz.settingsHost
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows

/**
 * PL-1 closeout: what the home activity puts over its own
 * window. The app list and the settings pages are added or
 * raised after the overlay host; messages must still be on
 * top of them, all settings text must follow the launcher
 * mode, and the system-bar icons must be dark on their light
 * page.
 */
@RunWith(RobolectricTestRunner::class)
class UiHostSurfaceTest : UiStageTest() {

    private val light = UiPalette.default(dark = false)
    private val dark = UiPalette.default(dark = true)

    /** The palette is a global: leave it as other tests expect. */
    @After
    fun restoreDefault() = UiTheme.install(
        palette = dark,
        mode = null,
        reduceMotion = false,
        hapticsEnabled = true,
    )

    // --- messages on top -------------------------------------------

    @Test
    fun undoIsReachableOverTheAppList() {
        val activity = activity(UiMode.Dark)
        activity.openAppDrawer("test")

        assertUndoTakesTheTap(activity)
    }

    /** The assistant button: the message first, then the list. */
    @Test
    fun undoRaisedBeforeTheAppListOpensIsReachable() {
        val activity = activity(UiMode.Dark)
        var undone = false
        DikcizMessages.showUndo(activity, MESSAGE) { undone = true }
        activity.openAppDrawer("test")

        tapUndo(activity)

        assertTrue(undone)
    }

    @Test
    fun undoIsReachableOverSettings() {
        val activity = activity(UiMode.Dark)
        activity.openSettingsHost()

        assertUndoTakesTheTap(activity)
    }

    // --- settings search field -------------------------------------

    @Test
    fun searchFieldInLightModeOnNightSystem() {
        RuntimeEnvironment.setQualifiers("+night")
        val activity = activity(UiMode.Light)
        activity.openSettingsHost()

        assertSearchField(activity, light)
    }

    @Test
    fun searchFieldInDarkModeOnDaySystem() {
        RuntimeEnvironment.setQualifiers("+notnight")
        val activity = activity(UiMode.Dark)
        activity.openSettingsHost()

        assertSearchField(activity, dark)
    }

    /** The mode picker lives in settings: the open page repaints. */
    @Test
    fun openSettingsFollowAModeSwitch() {
        val activity = activity(UiMode.Dark)
        activity.openSettingsHost()

        listOf(UiMode.Light to light, UiMode.Dark to dark).forEach { (mode, palette) ->
            render(activity, mode)

            assertEquals(palette.background, settingsBackground(activity))
            assertSearchField(activity, palette)
        }
    }

    @Test
    fun closedSettingsReopenInTheNewMode() {
        val activity = activity(UiMode.Dark)
        activity.openSettingsHost()
        activity.settingsHost().close()

        render(activity, UiMode.Light)
        activity.openSettingsHost()

        assertEquals(light.background, settingsBackground(activity))
        assertSearchField(activity, light)
    }

    // --- settings rows ---------------------------------------------

    @Test
    fun settingsTextInLightModeOnNightSystem() {
        RuntimeEnvironment.setQualifiers("+night")
        assertEverySettingsScreen(activity(UiMode.Light), light)
    }

    @Test
    fun settingsTextInDarkModeOnDaySystem() {
        RuntimeEnvironment.setQualifiers("+notnight")
        assertEverySettingsScreen(activity(UiMode.Dark), dark)
    }

    /**
     * Everything written straight on a settings page takes a
     * palette colour: the activity theme behind it is always
     * dark. Plain buttons are left out: they carry their own
     * dark fill. Panel-route rows are buttons without one.
     */
    private fun assertEverySettingsScreen(
        activity: DikcizHomeActivity,
        palette: UiPalette,
    ) {
        var switches = 0
        var inputs = 0
        val wrong = mutableListOf<String>()
        SettingsScreenId.entries.forEach { screen ->
            activity.openSettingsHost(screen)
            idle()
            descendants(settingsPage(activity))
                .filterIsInstance<TextView>()
                .filterNot { it.isPlainButton() }
                .forEach { view ->
                    if (view is CompoundButton) switches++
                    if (view is EditText) {
                        inputs++
                        if (view.currentHintTextColor != palette.onSurfaceMuted) {
                            wrong += "$screen hint of ${view.hint}"
                        }
                    }
                    if (view.currentTextColor != palette.onSurface &&
                        view.currentTextColor != palette.onSurfaceMuted
                    ) {
                        wrong += "$screen ${view.javaClass.simpleName} " +
                            "${view.text.ifEmpty { view.hint }}"
                    }
                }
            activity.settingsHost().close()
        }
        // The walk reached the widgets it is about.
        assertTrue("no switches seen", switches > 0)
        assertTrue("no inputs seen", inputs > 1)
        assertEquals("", wrong.joinToString("\n"))
    }

    private fun TextView.isPlainButton(): Boolean =
        this is Button && this !is CompoundButton &&
            getTag(R.id.dikciz_preserve_background) != true

    // --- system bars -----------------------------------------------

    @Test
    fun lightBarsFollowTheAppList() {
        val activity = activity(UiMode.Light)
        assertBars(activity, light = false)

        activity.openAppDrawer("test")
        assertBars(activity, light = true)

        activity.closeAppDrawer()
        assertBars(activity, light = false)
    }

    @Test
    fun lightBarsFollowSettings() {
        val activity = activity(UiMode.Light)

        activity.openSettingsHost()
        assertBars(activity, light = true)

        activity.settingsHost().close()
        assertBars(activity, light = false)
    }

    @Test
    fun darkModeKeepsLightIconsOff() {
        val activity = activity(UiMode.Dark)

        activity.openAppDrawer("test")
        assertBars(activity, light = false)
        activity.closeAppDrawer()

        activity.openSettingsHost()
        assertBars(activity, light = false)
    }

    @Test
    fun barsFollowAModeSwitchWhileASurfaceIsOpen() {
        val activity = activity(UiMode.Dark)
        activity.openSettingsHost()

        render(activity, UiMode.Light)
        assertBars(activity, light = true)

        render(activity, UiMode.Dark)
        assertBars(activity, light = false)
    }

    // --- helpers ---------------------------------------------------

    private fun activity(mode: UiMode): DikcizHomeActivity {
        val activity = Robolectric.buildActivity(DikcizHomeActivity::class.java)
            .create().visible().get()
        render(activity, mode)
        layout(activity)
        return activity
    }

    private fun render(activity: DikcizHomeActivity, mode: UiMode) {
        activity.homeConfiguration = configuration(mode)
        activity.renderConfiguration()
        idle()
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idle()

    private fun root(activity: DikcizHomeActivity): FrameLayout =
        activity.findViewById(R.id.dikciz_home_root)

    private fun layout(activity: DikcizHomeActivity) {
        val density = activity.resources.displayMetrics.density
        val width = (WIDTH_DP * density).toInt()
        val height = (HEIGHT_DP * density).toInt()
        root(activity).measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        root(activity).layout(0, 0, width, height)
        idle()
    }

    private fun assertUndoTakesTheTap(activity: DikcizHomeActivity) {
        var undone = false
        DikcizMessages.showUndo(activity, MESSAGE) { undone = true }

        tapUndo(activity)

        assertTrue("Undo did not get the tap", undone)
    }

    /** Touch the window where Undo is drawn, as a finger would. */
    private fun tapUndo(activity: DikcizHomeActivity) {
        layout(activity)
        val root = root(activity)
        val undo = descendants(root)
            .filterIsInstance<TextView>()
            .single { it.text.toString() == UNDO }
        val bounds = Rect(0, 0, undo.width, undo.height)
        root.offsetDescendantRectToMyCoords(undo, bounds)
        assertTrue("Undo has no size", !bounds.isEmpty)
        val start = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(
                start,
                start,
                action,
                bounds.exactCenterX(),
                bounds.exactCenterY(),
                0,
            )
            root.dispatchTouchEvent(event)
            event.recycle()
        }
        idle()
    }

    private fun searchField(activity: DikcizHomeActivity): EditText {
        val hint = activity.getString(R.string.dikciz_settings_search_label)
        return descendants(root(activity))
            .filterIsInstance<EditText>()
            .single { it.hint?.toString() == hint }
    }

    private fun assertSearchField(activity: DikcizHomeActivity, palette: UiPalette) {
        val field = searchField(activity)
        assertEquals(palette.onSurface, field.currentTextColor)
        assertEquals(palette.onSurfaceMuted, field.currentHintTextColor)
        assertEquals(palette.outline, field.backgroundTintList?.defaultColor)
    }

    /** The settings page is the last child added before any drawer. */
    private fun settingsPage(activity: DikcizHomeActivity): View {
        val root = root(activity)
        return (0 until root.childCount)
            .map { root.getChildAt(it) }
            .single { child ->
                child.visibility == View.VISIBLE && child is FrameLayout &&
                    child.childCount == 1 && child.getChildAt(0) is ScrollView &&
                    child.isClickable
            }
    }

    private fun settingsBackground(activity: DikcizHomeActivity): Int =
        (settingsPage(activity).background as ColorDrawable).color

    private fun assertBars(activity: DikcizHomeActivity, light: Boolean) {
        val bars = WindowCompat.getInsetsController(
            activity.window,
            activity.window.decorView,
        )
        assertEquals("status bar", light, bars.isAppearanceLightStatusBars)
        assertEquals("navigation bar", light, bars.isAppearanceLightNavigationBars)
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                yieldAll(descendants(view.getChildAt(index)))
            }
        }
    }

    private fun configuration(mode: UiMode) = HomeConfiguration(
        version = 1,
        limits = DikcizLimits(
            maxConfigBytes = 1_000_000,
            maxComponentCharacters = 512,
            maxHtmlWidgetDocumentBytes = 262_144,
            maxHtmlWidgetsPerPage = 8,
            maxIdentifierCharacters = 64,
            maxPages = 16,
            maxTextCharacters = 4096,
            maxTitleCharacters = 128,
            maxWidgetsPerPage = 64,
        ),
        logging = DikcizLoggingConfiguration(DikcizLogLevel.Info, 7, 16 * 1024 * 1024),
        rootNamespaces = JSONObject(),
        launcherNamespaces = JSONObject(),
        pages = listOf(HomePage("home", "Home", PagePosition(0, 0), emptyList())),
        homePageID = "home",
        selectedPageID = "home",
        appearance = DikcizAppearanceConfiguration(mode = mode),
    )

    private companion object {
        const val MESSAGE = "Removed"
        const val UNDO = "Undo"
        const val WIDTH_DP = 412
        const val HEIGHT_DP = 915
    }
}
