package org.fossify.home.dikciz

import android.os.Looper
import android.view.View
import java.time.Duration
import org.fossify.home.R
import org.fossify.home.dikciz.home.showPageOverview
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.scenes.UiHomeScene
import org.fossify.home.dikciz.ui.scenes.UiHomeScenes
import org.fossify.home.dikciz.ui.scenes.UiHomeWallpaper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowEnvironment

/**
 * PL-10.2: the main screens mirrored for right-to-left, at
 * large font sizes and in the High contrast theme. Each picture
 * also passes the layout checker (cut text, overlaps, contrast
 * of the drawn pixels, 48 dp).
 */
@RunWith(RobolectricTestRunner::class)
class Pl10AppearancePictureTest : UiStageTest() {

    private val findings = mutableListOf<String>()

    @Before
    fun fresh() {
        ShadowEnvironment.addExternalDir("shared")
    }

    @After
    fun restore() {
        UiHomeScenes.reset()
        applyFontScale(1.0f)
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

    private fun check(name: String, view: View, widthDp: Int = WIDTH_DP, heightDp: Int = HEIGHT_DP, scale: Float = 1f) {
        capture(name, view, widthDp, heightDp, scale)
        findings += UiAudit.audit(view)
            .map { it.key() }
            // A scrolling list cuts its last row.
            .filterNot { it.startsWith("r7|") && "RecyclerView" in it }
            .map { "$name|$it" }
        UiHomeScenes.reset()
    }

    private fun home(
        mode: UiMode = UiMode.Dark,
        theme: String? = null,
        show: DikcizHomeActivity.() -> Unit = {},
    ): View = UiHomeScenes.build(
        context,
        UiHomeScene(
            mode = mode,
            wallpaper = if (mode == UiMode.Light) UiHomeWallpaper.Pale else UiHomeWallpaper.Night,
            widgets = UiHomeScenes.tiles(ROW) + UiHomeScenes.folder(0, 1) + UiHomeScenes.frequent(3, 3),
            configure = { if (theme == null) it else it.copy(selectedThemeID = theme) },
            after = { activity ->
                idle()
                activity.show()
                idle()
            },
        ),
    )

    private fun DikcizHomeActivity.widget(id: String): HomeWidget =
        checkNotNull(checkNotNull(homeConfiguration).selectedPage()?.findWidget(id))

    private fun DikcizHomeActivity.tileMenu() =
        showHomeTileAppMenu(widget("tile0") as AppHomeWidget, findViewById(R.id.dikciz_home_root))

    private fun DikcizHomeActivity.folder() =
        showAppGroupContents(widget("travel") as AppGroupHomeWidget)

    private fun assertNoFindings() = assertEquals("", findings.joinToString("\n"))

    @Test
    fun rightToLeft() {
        RuntimeEnvironment.setQualifiers("+ar-ldrtl")
        val plain = home()
        assertEquals(View.LAYOUT_DIRECTION_RTL, plain.layoutDirection)
        check("184-rtl-home", plain)
        check("185-rtl-drawer", home { openAppDrawer("test") })
        check("186-rtl-drawer-results", home { openAppDrawer("test", initialQuery = "a") })
        check("187-rtl-menu", home { tileMenu() })
        check("188-rtl-folder", home { folder() })
        check("189-rtl-page-overview", home { showPageOverview() })
        check("190-rtl-settings-root", home { openSettingsHost() })
        check("191-rtl-settings-home-grid", home { openSettingsHost(SettingsScreenId.HOME_GRID) })
        assertNoFindings()
    }

    @Test
    fun highContrast() {
        val dark = home(theme = HIGH_CONTRAST)
        assertTrue(org.fossify.home.dikciz.ui.UiTheme.current.outline != 0)
        check("192-hc-home-dark", dark)
        check("193-hc-home-light", home(UiMode.Light, HIGH_CONTRAST))
        check("194-hc-menu-dark", home(theme = HIGH_CONTRAST) { tileMenu() })
        check("195-hc-drawer-light", home(UiMode.Light, HIGH_CONTRAST) { openAppDrawer("test") })
        check(
            "196-hc-settings-light",
            UiHomeScenes.build(
                context,
                UiHomeScene(
                    mode = UiMode.Light,
                    configure = { it.copy(selectedThemeID = HIGH_CONTRAST) },
                    after = { activity ->
                        activity.openSettingsHost(SettingsScreenId.GESTURES_DOCK)
                        idle()
                    },
                ),
            ),
        )
        assertNoFindings()
    }

    @Test
    fun largeFontOnASmallPhone() {
        applyFontScale(1.3f)
        check("197-font13-home-360-dark", home(), SMALL_WIDTH_DP, SMALL_HEIGHT_DP, 1.3f)
        check("198-font13-drawer-360-dark", home { openAppDrawer("test") }, SMALL_WIDTH_DP, SMALL_HEIGHT_DP, 1.3f)
        check("199-font13-menu-360-dark", home { tileMenu() }, SMALL_WIDTH_DP, SMALL_HEIGHT_DP, 1.3f)
        assertNoFindings()
    }

    @Test
    fun doubleFontInLight() {
        applyFontScale(2.0f)
        check("200-font20-home-light", home(UiMode.Light), scale = 2.0f)
        check("201-font20-drawer-results-light", home(UiMode.Light) { openAppDrawer("test", "a") }, scale = 2.0f)
        check("202-font20-menu-light", home(UiMode.Light) { tileMenu() }, scale = 2.0f)
        check("203-font20-folder-light", home(UiMode.Light) { folder() }, scale = 2.0f)
        assertNoFindings()
    }

    private companion object {
        const val HIGH_CONTRAST = "high-contrast"
        const val WIDTH_DP = 412
        const val HEIGHT_DP = 915
        const val SMALL_WIDTH_DP = 360
        const val SMALL_HEIGHT_DP = 640
        const val ROW = 4
    }
}
