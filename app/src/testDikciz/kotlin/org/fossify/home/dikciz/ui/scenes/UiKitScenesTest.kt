package org.fossify.home.dikciz.ui.scenes

import android.view.View
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiStageTest
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

/**
 * PL-1 kit pictures beyond the canonical dark scenes
 * (43-kit-parts / 44-kit-overlays): light parts and
 * overlays, the menu in both modes and on its second page,
 * and the parts sheet at font scale 1.3 and 2.0 on a
 * 360dp-wide stage. Every variant is audited; the kit must
 * introduce no UiAudit findings of its own.
 */
@RunWith(RobolectricTestRunner::class)
class UiKitScenesTest : UiStageTest() {

    @Test
    fun kitPartsLight() {
        captureVariant("45-kit-parts-light", 412, 1560) {
            UiKitScenes.parts(context, dark = false)
        }
    }

    @Test
    fun kitOverlaysLight() {
        captureVariant("46-kit-overlays-light", 412, 915) {
            UiKitScenes.overlays(context, dark = false)
        }
    }

    @Test
    fun kitMenuDark() {
        captureVariant("47-kit-menu-dark", 412, 915) {
            UiKitScenes.menu(context, dark = true)
        }
    }

    @Test
    fun kitMenuLight() {
        captureVariant("48-kit-menu-light", 412, 915) {
            UiKitScenes.menu(context, dark = false)
        }
    }

    @Test
    fun kitMenuSecondPageDark() {
        captureVariant("49-kit-menu-second-dark", 412, 915) {
            UiKitScenes.menu(context, dark = true, secondPage = true)
        }
    }

    @Test
    fun kitPartsFont13() {
        captureVariant(
            "50-kit-parts-font13",
            360,
            2000,
            fontScale = 1.3f,
        ) {
            UiKitScenes.parts(context, dark = true)
        }
    }

    @Test
    fun kitPartsFont20() {
        captureVariant(
            "51-kit-parts-font20",
            360,
            2800,
            fontScale = 2.0f,
        ) {
            UiKitScenes.parts(context, dark = true)
        }
    }

    private fun captureVariant(
        name: String,
        widthDp: Int,
        heightDp: Int,
        fontScale: Float = 1.0f,
        build: () -> View,
    ) {
        try {
            // Font scale first: text sizes are resolved when
            // the kit parts are built.
            applyFontScale(fontScale)
            val view = build()
            layout(view, widthDp, heightDp)
            val findings = UiAudit.audit(view)
            assertTrue(
                "$name UiAudit findings:\n" +
                    findings.joinToString("\n") { it.key() },
                findings.isEmpty(),
            )
            capture(name, view, widthDp, heightDp, fontScale)
        } finally {
            applyFontScale(1.0f)
            UiKitScenes.restorePalette()
        }
    }

    private fun layout(view: View, widthDp: Int, heightDp: Int) {
        val density = context.resources.displayMetrics.density
        val widthPx = (widthDp * density).toInt()
        val heightPx = (heightDp * density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(
                widthPx,
                View.MeasureSpec.EXACTLY,
            ),
            View.MeasureSpec.makeMeasureSpec(
                heightPx,
                View.MeasureSpec.EXACTLY,
            ),
        )
        view.layout(0, 0, widthPx, heightPx)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }
}
