package org.fossify.home.dikciz.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import java.io.File
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizAppDrawerView
import org.fossify.home.dikciz.DikcizCategoriesWidgetView
import org.fossify.home.dikciz.DikcizHomeActivity
import org.fossify.home.dikciz.DikcizLimits
import org.fossify.home.dikciz.DikcizLogLevel
import org.fossify.home.dikciz.DikcizLoggingConfiguration
import org.fossify.home.dikciz.DikcizSearchProviderKind
import org.fossify.home.dikciz.DikcizSearchResult
import org.fossify.home.dikciz.DikcizSuggestionStripView
import org.fossify.home.dikciz.HomeConfiguration
import org.fossify.home.dikciz.HomePage
import org.fossify.home.dikciz.PagePosition
import org.fossify.home.dikciz.chromeGlyphDrawable
import org.fossify.home.dikciz.createSettingsNavRow
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows

/**
 * PL-1 closeout CO-4 (F14): icons take their colour from the
 * palette, not from resources that follow system night. Every
 * case runs with the launcher mode opposite to system night,
 * both ways round.
 */
@RunWith(RobolectricTestRunner::class)
class UiTintTest : UiStageTest() {

    private val light = UiPalette.default(dark = false)
    private val dark = UiPalette.default(dark = true)

    /** The palette is a global: leave it as other tests expect. */
    @After
    fun restoreDefault() = install(dark)

    private fun install(palette: UiPalette) {
        UiTheme.install(
            palette = palette,
            mode = null,
            reduceMotion = false,
            hapticsEnabled = true,
        )
    }

    /** Run [check] with [palette] against the opposite system night. */
    private fun mismatched(palette: UiPalette, check: (UiPalette) -> Unit) {
        val launcherDark = palette === dark
        RuntimeEnvironment.setQualifiers(
            if (launcherDark) "+notnight" else "+night",
        )
        assertEquals(!launcherDark, UiTheme.systemNight(context))
        // The mismatch is real: the resource disagrees.
        assertNotEquals(
            palette.onSurface,
            context.getColor(R.color.dikciz_foreground),
        )
        install(palette)
        check(palette)
    }

    // --- audit -----------------------------------------------------

    /**
     * Every drawable with a resource tint follows system night,
     * so each of its uses must tint in code. A new one belongs
     * here only once its callers do.
     */
    @Test
    fun resourceTintedDrawablesAreTheAuditedSet() {
        val tinted = File("src/dikciz/res/drawable").listFiles().orEmpty()
            .filter { it.readText().contains("android:tint=\"@color/") }
            .map { it.name.removeSuffix(".xml").removePrefix("dikciz_icon_") }
            .sorted()

        assertEquals(
            listOf(
                "assistant", "chevron", "clear", "close", "overflow",
                "route_add", "route_app_drawer", "route_page",
                "route_settings", "search", "toggle_accessibility",
                "toggle_connectivity", "toggle_dnd", "toggle_flashlight",
                "toggle_hub", "toggle_lan", "toggle_notifications",
                "toggle_shield", "toggle_shizuku", "toggle_tasker",
                "toggle_termux",
            ),
            tinted,
        )
    }

    // --- app list --------------------------------------------------

    @Test
    fun appListIconsLightModeOnNightSystem() =
        mismatched(light, ::checkAppListIcons)

    @Test
    fun appListIconsDarkModeOnDaySystem() =
        mismatched(dark, ::checkAppListIcons)

    private fun checkAppListIcons(palette: UiPalette) {
        val drawer = openDrawer()

        assertEquals(palette.onSurface, tint(drawer.closeButton))
        assertEquals(palette.onSurface, tint(clearButton(drawer)))
        assertEquals(palette.onSurface, tint(overflow(drawer)))
        assertEquals(palette.onSurfaceMuted, tint(searchIcon(drawer)))
    }

    /**
     * The layout inflates the list under the start-up palette;
     * [DikcizAppDrawerView.applyPalette] repaints all of it.
     */
    @Test
    fun appListBuiltDarkRepaintsLight() =
        repaints(built = dark, installed = light)

    @Test
    fun appListBuiltLightRepaintsDark() =
        repaints(built = light, installed = dark)

    private fun repaints(built: UiPalette, installed: UiPalette) {
        install(built)
        val drawer = openDrawer()
        val strip = drawer.suggestionStrip
        drawer.suggestionEntries = listOf(
            DikcizSuggestionStripView.Entry(
                key = "one",
                label = "Aurora Notes",
                why = "often",
                semanticID = "invented",
                icon = UiFixtures.icon(0),
                onSelected = {},
                onLongPressed = {},
            ),
        )
        val padding = padding(drawer.closeButton)

        install(installed)
        drawer.applyPalette()
        layout(drawer)

        assertEquals(installed.background, (drawer.background as ColorDrawable).color)
        assertEquals(installed.onSurface, tint(drawer.closeButton))
        assertEquals(installed.onSurface, tint(clearButton(drawer)))
        assertEquals(installed.onSurface, tint(overflow(drawer)))
        assertEquals(installed.onSurfaceMuted, tint(searchIcon(drawer)))
        assertEquals(installed.onSurface, drawer.searchInput.currentTextColor)
        assertEquals(installed.onSurfaceMuted, drawer.searchInput.currentHintTextColor)
        assertEquals(installed.onSurface, drawer.emptyStateView.currentTextColor)
        assertEquals(padding, padding(drawer.closeButton))
        val searchField = drawer.searchInput.parent as View
        assertEquals(installed.surface, fill(searchField.background))
        assertTrue(searchField.paddingLeft > 0)
        val expected = setOf(installed.onSurface, installed.onSurfaceMuted)
        texts(drawer).forEach { text ->
            assertTrue(
                "${text.text}: ${Integer.toHexString(text.currentTextColor)}",
                text.currentTextColor in expected,
            )
        }
        assertTrue(texts(strip).all { it.currentTextColor == installed.onSurface })
        assertEquals(2, texts(strip).size)
    }

    @Test
    fun providerRowGlyphIsMutedSearch() {
        listOf(light, dark).forEach { palette ->
            mismatched(palette) {
                // Attached: results are delivered by View.post.
                val attached = Robolectric
                    .buildActivity(android.app.Activity::class.java)
                    .setup()
                    .get()
                val drawer = DikcizAppDrawerView(attached)
                drawer.providerResultsProvider = {
                    listOf(
                        DikcizSearchResult(
                            providerId = "invented",
                            kind = DikcizSearchProviderKind.entries.first(),
                            actionId = "invented",
                            title = "Invented result",
                            subtitle = "Invented",
                            tier = 0,
                            providerOrder = 0,
                        ),
                    )
                }
                attached.setContentView(drawer)
                drawer.open(emptyList())
                drawer.searchInput.setText("zzzz")
                val list = list(drawer)
                repeat(PROVIDER_WAIT_STEPS) {
                    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    if (list.adapter.count == 0) Thread.sleep(10)
                }
                layout(drawer)
                val row = list.getChildAt(0) as ViewGroup
                val icon = row.getChildAt(0) as ImageView

                assertEquals(it.onSurfaceMuted, inked(icon.drawable))
            }
        }
    }

    // --- other callers ---------------------------------------------

    @Test
    fun categoryClearIsOnSurface() {
        listOf(light, dark).forEach { palette ->
            mismatched(palette) {
                val widget = DikcizCategoriesWidgetView(context)
                val label = context.getString(R.string.dikciz_app_drawer_search_clear)
                val clear = descendants(widget)
                    .first { view -> view.contentDescription == label }

                assertEquals(it.onSurface, tint(clear as ImageView))
            }
        }
    }

    @Test
    fun settingsChevronIsMuted() {
        listOf(light, dark).forEach { palette ->
            mismatched(palette) {
                val activity =
                    Robolectric.buildActivity(DikcizHomeActivity::class.java).get()
                val row = activity.createSettingsNavRow("Invented") {}

                assertEquals(
                    it.onSurfaceMuted,
                    row.compoundDrawableTintList?.defaultColor,
                )
            }
        }
    }

    /** Dock glyphs: the code tint replaces the resource tint. */
    @Test
    fun dockGlyphTintBeatsTheResourceTint() {
        listOf(light, dark).forEach { palette ->
            mismatched(palette) {
                val glyph = chromeGlyphDrawable(
                    context,
                    R.drawable.dikciz_icon_toggle_hub,
                    GLYPH_PIXELS,
                    it.onSurface,
                )

                assertEquals(it.onSurface, inked(checkNotNull(glyph)))
            }
        }
    }

    /** The host repaints the inflated list when it installs a palette. */
    @Test
    fun hostRepaintsTheInflatedAppList() {
        install(dark)
        RuntimeEnvironment.setQualifiers("+notnight")
        val activity = Robolectric.buildActivity(DikcizHomeActivity::class.java)
            .create().get()
        val drawer = activity.findViewById<DikcizAppDrawerView>(R.id.dikciz_app_drawer)
        assertEquals(dark.background, (drawer.background as ColorDrawable).color)

        DikcizHomeActivity::class.java
            .getDeclaredMethod("installUiTheme", HomeConfiguration::class.java)
            .apply { isAccessible = true }
            .invoke(activity, configuration())

        assertEquals(light.background, UiTheme.current.background)
        assertEquals(light.background, (drawer.background as ColorDrawable).color)
        assertEquals(light.onSurface, tint(drawer.closeButton))
    }

    // --- helpers ---------------------------------------------------

    private fun openDrawer(): DikcizAppDrawerView {
        val drawer = DikcizAppDrawerView(context)
        drawer.iconProvider = { _, _ -> UiFixtures.icon(0) }
        host(drawer)
        drawer.open(UiFixtures.apps(3))
        layout(drawer)
        return drawer
    }

    private fun host(view: View) {
        (context as android.app.Activity).setContentView(view)
    }

    private fun layout(view: View) {
        val density = context.resources.displayMetrics.density
        val width = (WIDTH_DP * density).toInt()
        val height = (HEIGHT_DP * density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                yieldAll(descendants(view.getChildAt(index)))
            }
        }
    }

    private fun texts(view: View): List<TextView> =
        descendants(view).filterIsInstance<TextView>().toList()

    private fun list(drawer: DikcizAppDrawerView): ListView =
        descendants(drawer).filterIsInstance<ListView>().first()

    private fun clearButton(drawer: DikcizAppDrawerView): ImageButton {
        val field = drawer.searchInput.parent as ViewGroup
        return field.getChildAt(field.childCount - 1) as ImageButton
    }

    private fun searchIcon(drawer: DikcizAppDrawerView): ImageView =
        (drawer.searchInput.parent as ViewGroup).getChildAt(0) as ImageView

    private fun overflow(drawer: DikcizAppDrawerView): ImageButton {
        val row = list(drawer).getChildAt(0) as ViewGroup
        return row.getChildAt(row.childCount - 1) as ImageButton
    }

    private fun tint(view: ImageView): Int? = view.imageTintList?.defaultColor

    private fun padding(view: View): List<Int> =
        listOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)

    private fun fill(drawable: Drawable): Int? =
        (drawable as GradientDrawable).color?.defaultColor

    /** The one opaque colour [drawable] paints. */
    private fun inked(drawable: Drawable): Int {
        val bitmap = Bitmap.createBitmap(GLYPH_PIXELS, GLYPH_PIXELS, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, GLYPH_PIXELS, GLYPH_PIXELS)
        drawable.draw(Canvas(bitmap))
        val pixels = IntArray(GLYPH_PIXELS * GLYPH_PIXELS)
        bitmap.getPixels(pixels, 0, GLYPH_PIXELS, 0, 0, GLYPH_PIXELS, GLYPH_PIXELS)
        return pixels.filter { it ushr 24 == 0xFF }
            .groupBy { it }
            .maxBy { it.value.size }
            .key
    }

    private fun configuration() = HomeConfiguration(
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
    )

    private companion object {
        const val WIDTH_DP = 412
        const val HEIGHT_DP = 915
        const val GLYPH_PIXELS = 48
        const val PROVIDER_WAIT_STEPS = 200
    }
}
