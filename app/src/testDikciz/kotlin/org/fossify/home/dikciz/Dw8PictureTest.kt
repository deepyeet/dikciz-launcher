package org.fossify.home.dikciz

import android.widget.FrameLayout
import android.widget.ScrollView
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.scenes.UiKitScenes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** DW-8 pictures of the grouping switch preview. */
@RunWith(RobolectricTestRunner::class)
class Dw8PictureTest : UiStageTest() {

    @After
    fun restore() {
        UiKitScenes.restorePalette()
        applyFontScale(1.0f)
    }

    private fun picture(name: String, dark: Boolean = false, fontScale: Float = 1.0f) {
        applyFontScale(fontScale)
        UiKitScenes.installPalette(dark = dark)
        val (view, _) = buildTaxonomyPreview(
            context = context,
            axis = DikcizTaxonomyAxis.LifeContext,
            preview = DikcizTaxonomySwitchPreview(
                assignedCount = 12,
                movedCount = 34,
                pinnedKeptCount = 3,
                ungroupedCount = 7,
                cappedOverflowCount = 0,
            ),
            applyEnabled = true,
            onCancel = {},
            onApply = {},
        )
        val stage = FrameLayout(context).apply {
            setBackgroundColor(UiTheme.current.surfaceRaised)
            addView(
                ScrollView(context).apply { addView(view) },
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        capture(name, stage, fontScale = fontScale)
        assertEquals(name, "", UiAudit.audit(stage).map { it.key() }.filterNot { it.startsWith("r7|") }.joinToString("\n"))
    }

    @Test
    fun light() = picture("231-grouping-preview-light")

    @Test
    fun dark() = picture("232-grouping-preview-dark", dark = true)

    @Test
    fun font13() = picture("233-grouping-preview-font-1-3", fontScale = 1.3f)

    @Test
    fun font20() = picture("234-grouping-preview-font-2-0", dark = true, fontScale = 2.0f)
}
