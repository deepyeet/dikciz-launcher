package org.fossify.home.dikciz.ui.scenes

import android.view.View
import java.io.File
import org.fossify.home.dikciz.ui.UiAudit
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.uiRecordMode
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

/**
 * PL-0.3: 41 catalogue scenes (plan section 5.1). Every scene is
 * captured as a golden and audited; findings must be a subset
 * of the shrink-only baseline. Record mode
 * (-Pdikciz.ui.record=true) re-records goldens and baseline.
 */
@RunWith(RobolectricTestRunner::class)
class UiScenesTest : UiStageTest() {

    @Test
    fun fortyOneScenesExist() {
        assertEquals(41, UiScenes.names.size)
        assertEquals(41, UiScenes.names.distinct().size)
    }

    @Test
    fun captureAndAuditAllScenes() {
        val findings = sortedSetOf<String>()
        UiScenes.names.forEach { name ->
            val view = UiScenes.build(context, name)
            val small = name == "16-menu-corner-small"
            val widthDp = if (small) 360 else 412
            // The kit sheet is a tall catalogue, not a phone
            // screen: every part/state must be in the picture.
            val heightDp = when {
                small -> 640
                name == "43-kit-parts" -> 1560
                else -> 915
            }
            layout(view, widthDp, heightDp)
            UiAudit.audit(view).forEach { finding ->
                findings += "$name|${finding.key()}"
            }
            capture(name, view, widthDp, heightDp)
            // A real Home leaves its theme and icons behind.
            UiHomeScenes.reset()
        }
        val baselineFile = File("src/testDikciz/resources/ui-audit-baseline-v1.json")
        if (uiRecordMode()) {
            val array = JSONArray()
            findings.forEach { array.put(it) }
            baselineFile.writeText(array.toString(2) + "\n")
            System.err.println("PL-0.3 recorded ${findings.size} audit findings")
        } else {
            val baseline = JSONArray(baselineFile.readText())
            val allowed = (0 until baseline.length())
                .map { baseline.getString(it) }
                .toSet()
            val newFindings = findings - allowed
            assertTrue(
                "new UiAudit findings not in baseline:\n" +
                    newFindings.joinToString("\n"),
                newFindings.isEmpty(),
            )
        }
    }

    private fun layout(view: View, widthDp: Int, heightDp: Int) {
        val density = context.resources.displayMetrics.density
        val widthPx = (widthDp * density).toInt()
        val heightPx = (heightDp * density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, widthPx, heightPx)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }
}
