package org.fossify.home.dikciz

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiSurfaceDrawable
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * PL-6 Commit A drag-feel and edge-turn golden sheets (invented apps only, P-11).
 * Covers: lifted 1.06x + 12dp shadow + pale old-place outline, accent 24% Fits,
 * error outline No-Fit + reason, occupied same-size swap slide-away, 350ms folder ring
 * filling + armed "New folder", HTML widget dragged as still picture + pale old place,
 * 4-dir edge glow while clock runs, offered empty page behind last page, and list edge glow.
 */
@RunWith(RobolectricTestRunner::class)
class Pl6DragStatesPictureTest : UiStageTest() {

    private val grid = DikcizNativeGrid(columns = 8, rows = 4, gapDP = 8, outerPaddingDP = 8)

    private fun inventedTile(index: Int): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        contentDescription = UiFixtures.labels[index % UiFixtures.labels.size]
        addView(
            ImageView(context).apply {
                setImageDrawable(UiFixtures.icon(index))
            },
            LinearLayout.LayoutParams(context.uiDp(44), context.uiDp(44)),
        )
        addView(
            TextView(context).apply {
                text = UiFixtures.labels[index % UiFixtures.labels.size]
                applyUiType(UiTypeRole.Label, color = UiTheme.current.onWallpaper)
                gravity = Gravity.CENTER
                maxLines = 1
            },
        )
    }

    private fun panelHeader(title: String): TextView = TextView(context).apply {
        text = title
        applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
        setPadding(0, context.uiDp(8), 0, context.uiDp(4))
    }

    private fun wallpaperBox(heightDp: Int = 186): FrameLayout = FrameLayout(context).apply {
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFF1D2B3A.toInt(), 0xFF0E151D.toInt()),
        )
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            context.uiDp(heightDp),
        )
    }

    private fun gridCanvas(): DikcizPageGridLayout = DikcizPageGridLayout(context).apply {
        grid = this@Pl6DragStatesPictureTest.grid
        isGridGuideVisible = true
        isVerticalRailVisible = false
        isHorizontalRailVisible = false
        val pad = context.uiDp(6)
        setPadding(pad, pad, pad, pad)
    }

    @Test
    fun dragFeelStatesPicture() {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiTheme.current.background)
            val pad = context.uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(pad, pad, pad, pad)
        }

        // 1. Lifted 1.06x + pale old-place outline + Fits (accent 24% fill)
        root.addView(panelHeader("1. Lift 1.06x + pale origin + Fits (accent 24%)"))
        val p1 = wallpaperBox(182)
        val g1 = gridCanvas().apply {
            originPlaceholderCell = DikcizGridRectangle(0, 0, 2, 2)
            dropPreview = GridDropPreview.Fits(DikcizGridRectangle(4, 0, 2, 2))
            addView(inventedTile(1), DikcizPageGridLayout.LayoutParams(DikcizGridRectangle(2, 0, 2, 2)))
            addView(inventedTile(2), DikcizPageGridLayout.LayoutParams(DikcizGridRectangle(6, 0, 2, 2)))
        }
        p1.addView(g1, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        p1.addView(
            inventedTile(0).apply {
                scaleX = HomeInteractionController.LIFT_SCALE
                scaleY = HomeInteractionController.LIFT_SCALE
                elevation = context.uiDp(UiSize.ELEVATION_DRAGGED_DP).toFloat()
            },
            FrameLayout.LayoutParams(context.uiDp(88), context.uiDp(80)).apply {
                leftMargin = context.uiDp(186)
                topMargin = context.uiDp(16)
            },
        )
        root.addView(p1)

        // 2. No-fit error outline + "Needs 2 × 2 free cells" reason
        root.addView(panelHeader("2. No-fit error outline + release reason"))
        val p2 = wallpaperBox(182)
        val g2 = gridCanvas().apply {
            originPlaceholderCell = DikcizGridRectangle(0, 0, 2, 2)
            dropPreview = GridDropPreview.NoFit(DikcizGridRectangle(4, 0, 2, 2))
            addView(inventedTile(1), DikcizPageGridLayout.LayoutParams(DikcizGridRectangle(4, 0, 4, 2)))
        }
        p2.addView(g2, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        p2.addView(
            TextView(context).apply {
                text = context.getString(R.string.dikciz_drag_rejected_needs_cells, 2, 2)
                applyUiType(UiTypeRole.Body, color = UiTheme.current.onErrorContainer)
                background = uiSurfaceDrawable(
                    fill = UiTheme.current.errorContainer,
                    cornerDp = UiSize.CORNER_CARD_DP,
                )
                setPadding(context.uiDp(14), context.uiDp(8), context.uiDp(14), context.uiDp(8))
            },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply { bottomMargin = context.uiDp(12) },
        )
        root.addView(p2)

        // 3. Same-size occupied swap (partner moved away to origin)
        root.addView(panelHeader("3. Occupied same-size swap — partner slid away"))
        val p3 = wallpaperBox(182)
        val g3 = gridCanvas().apply {
            dropPreview = GridDropPreview.Fits(DikcizGridRectangle(4, 0, 2, 2))
            // Partner (originally at 4,0) translated away to origin (0,0)
            addView(inventedTile(4), DikcizPageGridLayout.LayoutParams(DikcizGridRectangle(0, 0, 2, 2)))
            addView(inventedTile(5), DikcizPageGridLayout.LayoutParams(DikcizGridRectangle(2, 0, 2, 2)))
        }
        p3.addView(g3, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        p3.addView(
            inventedTile(3).apply {
                scaleX = HomeInteractionController.LIFT_SCALE
                scaleY = HomeInteractionController.LIFT_SCALE
                elevation = context.uiDp(UiSize.ELEVATION_DRAGGED_DP).toFloat()
            },
            FrameLayout.LayoutParams(context.uiDp(88), context.uiDp(80)).apply {
                leftMargin = context.uiDp(186)
                topMargin = context.uiDp(16)
            },
        )
        root.addView(p3)

        // 4. App-on-app 350ms ring armed -> "New folder"
        root.addView(panelHeader("4. App-on-app 350ms ring -> New folder"))
        val p4 = wallpaperBox(182)
        val g4 = gridCanvas().apply {
            originPlaceholderCell = DikcizGridRectangle(0, 2, 2, 2)
            dropPreview = GridDropPreview.FolderRing(
                cell = DikcizGridRectangle(2, 1, 2, 2),
                progress = 1f,
                armed = true,
                label = context.getString(R.string.dikciz_drag_new_folder),
            )
            addView(inventedTile(6), DikcizPageGridLayout.LayoutParams(DikcizGridRectangle(2, 1, 2, 2)))
            addView(inventedTile(7), DikcizPageGridLayout.LayoutParams(DikcizGridRectangle(6, 1, 2, 2)))
        }
        p4.addView(g4, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(p4)

        capture("68-drag-feel-states", root, widthDp = 412, heightDp = 915)
    }

    @Test
    fun dragHtmlAndEdgesPicture() {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiTheme.current.background)
            val pad = context.uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(pad, pad, pad, pad)
        }

        // 1. HTML widget dragged as still picture + pale outline at old place
        root.addView(panelHeader("1. HTML widget still picture + pale old place"))
        val p1 = wallpaperBox(182)
        val g1 = gridCanvas().apply {
            originPlaceholderCell = DikcizGridRectangle(0, 0, 4, 2)
            dropPreview = GridDropPreview.Fits(DikcizGridRectangle(4, 1, 4, 2))
        }
        p1.addView(g1, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val htmlStill = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = uiSurfaceDrawable(
                fill = UiTheme.current.surfaceRaised,
                cornerDp = UiSize.CORNER_CARD_DP,
            )
            val pad = context.uiDp(10)
            setPadding(pad, pad, pad, pad)
            scaleX = HomeInteractionController.LIFT_SCALE
            scaleY = HomeInteractionController.LIFT_SCALE
            elevation = context.uiDp(UiSize.ELEVATION_DRAGGED_DP).toFloat()
            addView(TextView(context).apply {
                text = "Invented weather"
                applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
            })
            addView(TextView(context).apply {
                text = "18° Clear"
                applyUiType(UiTypeRole.DialogTitle, color = UiTheme.current.onSurface)
            })
        }
        p1.addView(
            htmlStill,
            FrameLayout.LayoutParams(context.uiDp(172), context.uiDp(78)).apply {
                leftMargin = context.uiDp(188)
                topMargin = context.uiDp(48)
            },
        )
        root.addView(p1)

        // 2. Right-edge glow while 450ms/900ms page-turn clock runs
        root.addView(panelHeader("2. Right-edge glow while turn clock runs"))
        val p2 = wallpaperBox(182)
        val g2 = gridCanvas().apply {
            addView(inventedTile(0), DikcizPageGridLayout.LayoutParams(DikcizGridRectangle(0, 0, 2, 2)))
            addView(inventedTile(1), DikcizPageGridLayout.LayoutParams(DikcizGridRectangle(2, 0, 2, 2)))
        }
        p2.addView(g2, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val edgeGlow = DragEdgeGlowView(context).apply {
            showEdgeImmediate(DragEdgeDirection.Right)
        }
        p2.addView(edgeGlow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        p2.addView(
            inventedTile(2).apply {
                scaleX = HomeInteractionController.LIFT_SCALE
                scaleY = HomeInteractionController.LIFT_SCALE
                elevation = context.uiDp(UiSize.ELEVATION_DRAGGED_DP).toFloat()
            },
            FrameLayout.LayoutParams(context.uiDp(84), context.uiDp(80)).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                marginEnd = context.uiDp(8)
            },
        )
        root.addView(p2)

        // 3. Offered empty page behind last page (created only on drop)
        root.addView(panelHeader("3. Offered empty page behind last page"))
        val p3 = wallpaperBox(182)
        val g3 = gridCanvas().apply {
            dropPreview = GridDropPreview.Fits(DikcizGridRectangle(2, 0, 2, 2))
        }
        p3.addView(g3, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        p3.addView(
            TextView(context).apply {
                text = context.getString(R.string.dikciz_drag_empty_page_hint)
                applyUiType(UiTypeRole.Body, color = UiTheme.current.onWallpaper)
                gravity = Gravity.CENTER
            },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply { bottomMargin = context.uiDp(28) },
        )
        root.addView(p3)

        // 4. List edge glow (bottom edge auto-scroll clock)
        root.addView(panelHeader("4. List edge scroll glow (bottom)"))
        val p4 = wallpaperBox(182)
        val g4 = gridCanvas().apply {
            isGridGuideVisible = false
            addView(inventedTile(4), DikcizPageGridLayout.LayoutParams(DikcizGridRectangle(0, 0, 2, 2)))
            addView(inventedTile(5), DikcizPageGridLayout.LayoutParams(DikcizGridRectangle(2, 0, 2, 2)))
            addView(inventedTile(6), DikcizPageGridLayout.LayoutParams(DikcizGridRectangle(4, 0, 2, 2)))
            addView(inventedTile(7), DikcizPageGridLayout.LayoutParams(DikcizGridRectangle(6, 0, 2, 2)))
        }
        p4.addView(g4, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val listGlow = DragEdgeGlowView(context).apply {
            showEdgeImmediate(DragEdgeDirection.Down)
        }
        p4.addView(listGlow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(p4)

        capture("69-drag-html-and-edges", root, widthDp = 412, heightDp = 915)
    }
}
