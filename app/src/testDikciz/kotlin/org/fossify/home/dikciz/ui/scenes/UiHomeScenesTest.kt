package org.fossify.home.dikciz.ui.scenes

import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiStageTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * E6 A10: the real Home in both modes, on pale and dark
 * wallpapers, and the app list at large text. Every picture is
 * audited and none may have a finding.
 */
@RunWith(RobolectricTestRunner::class)
class UiHomeScenesTest : UiStageTest() {

    @After
    fun restoreGlobals() {
        UiHomeScenes.reset()
        applyFontScale(1.0f)
    }

    @Test
    fun menuOverHomeInLight() =
        home("70-home-menu-light", UiHomeScenes.tileMenu(UiMode.Light))

    @Test
    fun searchBarInLight() =
        home("71-home-search-bar-light", UiHomeScenes.fresh(UiMode.Light))

    @Test
    fun paleWallpaperInLight() = home(
        "72-home-pale-wallpaper-light",
        UiHomeScenes.onWallpaper(UiMode.Light, UiHomeWallpaper.Pale),
    )

    @Test
    fun paleWallpaperInDark() = home(
        "73-home-pale-wallpaper-dark",
        UiHomeScenes.onWallpaper(UiMode.Dark, UiHomeWallpaper.Pale),
    )

    @Test
    fun darkWallpaperInLight() = home(
        "74-home-dark-wallpaper-light",
        UiHomeScenes.onWallpaper(UiMode.Light, UiHomeWallpaper.Dark),
    )

    @Test
    fun darkWallpaperInDark() = home(
        "75-home-dark-wallpaper-dark",
        UiHomeScenes.onWallpaper(UiMode.Dark, UiHomeWallpaper.Dark),
    )

    @Test
    fun frequentOneRowHigh() =
        home("76-home-frequent-one-row", UiHomeScenes.frequentOneRow())

    @Test
    fun appListAtLargeText() {
        applyFontScale(LARGE_TEXT)
        picture("77-drawer-list-font-1-8", UiScenes.appList(context), LARGE_TEXT)
    }

    private fun home(name: String, scene: UiHomeScene) =
        picture(name, UiHomeScenes.build(context, scene))

    private fun picture(
        name: String,
        view: android.view.View,
        fontScale: Float = 1.0f,
    ) {
        capture(name, view, fontScale = fontScale)
        assertEquals(
            "",
            UiAudit.audit(view)
                .map { it.key() }
                // A scrolling list cuts its last row (as 17, 18, 23).
                .filterNot { it.startsWith("r7|") && "RecyclerView" in it }
                .joinToString("\n"),
        )
    }

    private companion object {
        const val LARGE_TEXT = 1.8f
    }
}
