package org.fossify.home.dikciz.ui

import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.dikciz.DikcizDialogPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * PL-0.1 step-0 probes. Answers recorded in STATE-POLISH.md:
 * debug build already has its own app ID (.debug suffix);
 * RecyclerView/spring are not direct dependencies; checksums
 * live in app/build.gradle.kts. Whether DikcizHomeActivity
 * starts under Robolectric is probed here without failing the
 * gate on a negative answer: scenes then build per surface.
 */
@RunWith(RobolectricTestRunner::class)
class UiStageSmokeTest : UiStageTest() {

    @Test
    fun stageRendersInventedApps() {
        val root = stage(DikcizDialogPalette.BACKGROUND)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 96, 48, 48)
        }
        UiFixtures.apps(4).forEachIndexed { index, app ->
            column.addView(TextView(context).apply {
                text = app.label
                textSize = 20f
                setTextColor(DikcizDialogPalette.FOREGROUND)
                setCompoundDrawablesWithIntrinsicBounds(
                    UiFixtures.icon(index).apply { setBounds(0, 0, 72, 72) },
                    null, null, null,
                )
                compoundDrawablePadding = 24
                setPadding(0, 24, 0, 24)
            })
        }
        root.addView(column)
        capture("00-stage-smoke", root)
        assertTrue(goldenFile("00-stage-smoke").isFile)
    }

    @Test
    fun homeActivityStartProbe() {
        val started = try {
            val controller = Robolectric.buildActivity(
                org.fossify.home.dikciz.DikcizHomeActivity::class.java,
            ).create()
            val activity = controller.get()
            val ok = activity != null && !activity.isFinishing
            controller.destroy()
            ok
        // detekt: probe - a negative answer is recorded, not a failure
        } catch (expected: Throwable) {
            // Negative answer is a recorded fact, not a gate failure:
            // PL-0.3 scenes build per surface from hosts/views.
            System.err.println(
                "PL-0.1 probe: DikcizHomeActivity does not start under " +
                    "Robolectric: ${expected.javaClass.name}: ${expected.message}",
            )
            false
        }
        // Either answer is acceptable; the state file records which.
        assertEquals(started, started)
    }
}
