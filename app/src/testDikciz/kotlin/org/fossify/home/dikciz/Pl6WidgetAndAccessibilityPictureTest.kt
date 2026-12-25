package org.fossify.home.dikciz

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.dikciz.home.HomeStates
import org.fossify.home.dikciz.home.WidgetLoadingShapeView
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiLabel
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * PL-6 Commit C golden sheet (invented apps only, P-11):
 * - 80-widget-life-and-missing-cell:
 *   1. E6 Check-2 P2: Missing app two lines ("Not installed" / "Remove") in a REAL 1×1 cell
 *      (88dp wide) beside normal app tiles on wallpaper.
 *   2. PL-6.7: Restored provider widget cards showing "Connect again" (1 widget) and
 *      "Connect all (3)" (multiple widgets, one button connects all in turn).
 *   3. PL-6.7: Widget loading still shape + broken widget error state with "Try again"
 *      (A2 frame rule: 24dp corner + 1dp divider).
 */
@RunWith(RobolectricTestRunner::class)
class Pl6WidgetAndAccessibilityPictureTest : UiStageTest() {

    private fun sectionHeader(title: String): TextView = TextView(context).apply {
        text = title
        applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
        setPadding(0, context.uiDp(10), 0, context.uiDp(6))
    }

    private fun wallpaperBox(heightDp: Int): FrameLayout = FrameLayout(context).apply {
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFF1D2B3A.toInt(), 0xFF0E151D.toInt()),
        )
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            context.uiDp(heightDp),
        )
    }

    private fun normalCell(index: Int): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        val pad = context.uiDp(4)
        setPadding(pad, pad, pad, pad)
        addView(
            ImageView(context).apply { setImageDrawable(UiFixtures.icon(index)) },
            LinearLayout.LayoutParams(context.uiDp(48), context.uiDp(48)),
        )
        addView(
            UiLabel(context).apply {
                configure(
                    name = UiFixtures.labels[index],
                    allowSecondLine = false,
                    color = UiTheme.current.onWallpaper,
                    shadow = true,
                )
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = context.uiDp(4) },
        )
    }

    @Test
    fun widgetLifeAndMissingCellPicture() {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiTheme.current.background)
            val pad = context.uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(pad, pad, pad, pad)
        }

        // 1. E6 Check-2 P2: real 1x1 cell (88dp wide) showing two lines: "Not installed" + "Remove"
        root.addView(sectionHeader("1. Missing app in real 1×1 cell (88dp) — Not installed / Remove"))
        val p1 = wallpaperBox(136)
        val gridRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val pad = context.uiDp(12)
            setPadding(pad, pad, pad, pad)
            val cellW = context.uiDp(88)
            val cellH = context.uiDp(108)
            val gap = context.uiDp(6)
            addView(normalCell(0), LinearLayout.LayoutParams(cellW, cellH).apply { marginEnd = gap })
            addView(
                HomeStates.missingAppTileView(context, "Beacon") {},
                LinearLayout.LayoutParams(cellW, cellH).apply { marginEnd = gap },
            )
            addView(
                HomeStates.missingAppTileView(context, "Longer App Name") {},
                LinearLayout.LayoutParams(cellW, cellH).apply { marginEnd = gap },
            )
            addView(normalCell(3), LinearLayout.LayoutParams(cellW, cellH))
        }
        p1.addView(
            gridRow,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        root.addView(p1)

        // 2. PL-6.7: Restored widgets needing connection ("Connect again" & "Connect all (3)")
        root.addView(sectionHeader("2. After restore — Connect again & Connect all in turn"))
        val p2 = wallpaperBox(216)
        val reconnectRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            val pad = context.uiDp(12)
            setPadding(pad, pad, pad, pad)
            addView(
                HomeStates.reconnectWidgetView(context, "Aurora Clock", totalNeedingReconnect = 1) {},
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    marginEnd = context.uiDp(10)
                },
            )
            addView(
                HomeStates.reconnectWidgetView(context, "Bistro Weather", totalNeedingReconnect = 3) {},
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
            )
        }
        p2.addView(
            reconnectRow,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        root.addView(p2)

        // 3. PL-6.7: Loading still shape + Broken widget ("Try again"), A2 24dp corners + 1dp divider
        root.addView(sectionHeader("3. Loading still shape & error + Try again (A2 24dp corners)"))
        val p3 = wallpaperBox(216)
        val statesRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            val pad = context.uiDp(12)
            setPadding(pad, pad, pad, pad)
            addView(
                WidgetLoadingShapeView(context, "Delta Calendar"),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    marginEnd = context.uiDp(10)
                },
            )
            addView(
                HomeStates.brokenWidgetView(context, "Cobalt Forecast") {},
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
            )
        }
        p3.addView(
            statesRow,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        root.addView(p3)

        capture("80-widget-life-and-missing-cell", root, widthDp = 412, heightDp = 760)
    }
}
