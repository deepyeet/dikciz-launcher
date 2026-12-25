package org.fossify.home.dikciz.ui.scenes

import android.view.View
import java.io.File
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.json.JSONArray
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows

/**
 * PL-1 kit pictures beyond the canonical dark scenes
 * (43-kit-parts / 44-kit-overlays, the latter the sheet with
 * a message): light parts and overlays, the dialog alone, the
 * menu in both modes and on its second page, and parts,
 * dialog, sheet and menu at font scale 1.3 and 2.0 on a
 * 360dp-wide stage. Every kit variant is audited; the kit
 * must introduce no UiAudit findings of its own.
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
            UiKitScenes.sheetAndMessage(context, dark = false)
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

    @Test
    fun kitDialogDark() {
        captureVariant("52-kit-dialog-dark", 412, 915) {
            UiKitScenes.dialog(context, dark = true)
        }
    }

    @Test
    fun kitDialogLight() {
        captureVariant("53-kit-dialog-light", 412, 915) {
            UiKitScenes.dialog(context, dark = false)
        }
    }

    @Test
    fun kitDialogFont13() {
        captureSmallPhone("54-kit-dialog-font13", 1.3f) {
            UiKitScenes.dialog(context, dark = true, size = SMALL_PHONE)
        }
    }

    @Test
    fun kitDialogFont20() {
        captureSmallPhone("55-kit-dialog-font20", 2.0f) {
            UiKitScenes.dialog(context, dark = true, size = SMALL_PHONE)
        }
    }

    @Test
    fun kitSheetFont13() {
        captureSmallPhone("56-kit-sheet-font13", 1.3f) {
            UiKitScenes.sheetAndMessage(
                context,
                dark = true,
                size = SMALL_PHONE,
            )
        }
    }

    @Test
    fun kitSheetFont20() {
        captureSmallPhone("57-kit-sheet-font20", 2.0f) {
            UiKitScenes.sheetAndMessage(
                context,
                dark = true,
                size = SMALL_PHONE,
            )
        }
    }

    @Test
    fun kitMenuFont13() {
        captureSmallPhone("58-kit-menu-font13", 1.3f) {
            UiKitScenes.menu(context, dark = true, size = SMALL_PHONE)
        }
    }

    @Test
    fun kitMenuFont20() {
        captureSmallPhone("59-kit-menu-font20", 2.0f) {
            UiKitScenes.menu(context, dark = true, size = SMALL_PHONE)
        }
    }

    /**
     * Light launcher mode while system night is on. Not a kit
     * part: it may carry only the findings the same list
     * already has in the baseline (17-drawer-grid).
     */
    @Test
    fun appListLightOnNightSystem() {
        // Before the first use of context: the activity takes
        // its resources when it is created.
        RuntimeEnvironment.setQualifiers("+night")
        assertTrue(UiTheme.systemNight(context))
        val known = JSONArray(
            File("src/testDikciz/resources/ui-audit-baseline-v1.json")
                .readText(),
        )
        val allowed = (0 until known.length())
            .map { known.getString(it) }
            .filter { it.startsWith("17-drawer-grid|") }
            .map { it.substringAfter('|') }
            .toSet()
        captureVariant("60-drawer-light-system-night", 412, 915, allowed = allowed) {
            UiScenes.appListLight(context)
        }
    }

    /** PL-4.4 no app match while providers are still answering. */
    @Test
    fun drawerSearchingScene() {
        val release = java.util.concurrent.CountDownLatch(1)
        try {
            captureVariant(
                "61-drawer-searching",
                412,
                915,
                afterLayout = {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                        .idleFor(java.time.Duration.ofMillis(350))
                },
            ) {
                UiScenes.drawerSearching(context, release)
            }
        } finally {
            release.countDown()
        }
    }

    private fun captureSmallPhone(
        name: String,
        fontScale: Float,
        build: () -> View,
    ) = captureVariant(
        name,
        SMALL_PHONE.first,
        SMALL_PHONE.second,
        fontScale,
        build = build,
    )

    private fun captureVariant(
        name: String,
        widthDp: Int,
        heightDp: Int,
        fontScale: Float = 1.0f,
        allowed: Set<String> = emptySet(),
        afterLayout: () -> Unit = {},
        build: () -> View,
    ) {
        try {
            // Font scale first: text sizes are resolved when
            // the kit parts are built.
            applyFontScale(fontScale)
            val view = build()
            layout(view, widthDp, heightDp)
            afterLayout()
            layout(view, widthDp, heightDp)
            val findings = UiAudit.audit(view)
                .filterNot { it.key() in allowed }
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

    private companion object {
        val SMALL_PHONE = 360 to 800
    }
}
