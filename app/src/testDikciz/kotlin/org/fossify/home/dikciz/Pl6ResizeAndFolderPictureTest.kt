package org.fossify.home.dikciz

import android.appwidget.AppWidgetProviderInfo
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.dikciz.folders.FolderPanelView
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
 * PL-6 Commit B golden sheets (invented apps only, P-11):
 * - 78-resize-frame-and-steps: normal "3 × 2" frame + outside fill buttons,
 *   horizontal-only provider widget handles, and rejected error frame state.
 * - 79-folder-panel-and-category: kit FolderPanelView (A2 surface + corner 24 +
 *   1dp divider, 48dp icons, two-line labels, Own order / By use, inline rename
 *   selected) and expanded Category panel sharing FolderPanelHeaderView (P3).
 */
@RunWith(RobolectricTestRunner::class)
class Pl6ResizeAndFolderPictureTest : UiStageTest() {

    private val grid = DikcizNativeGrid(columns = 8, rows = 6, gapDP = 8, outerPaddingDP = 12)
    private val tuning = GestureTuning(holdTimeoutMs = 500L)

    private fun sectionHeader(title: String): TextView = TextView(context).apply {
        text = title
        applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
        setPadding(0, context.uiDp(8), 0, context.uiDp(4))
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

    private fun widgetCard(title: String, detail: String): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        val pad = context.uiDp(12)
        setPadding(pad, pad, pad, pad)
        background = uiSurfaceDrawable(
            fill = UiTheme.current.surface,
            cornerDp = UiSize.CORNER_CARD_DP,
            stroke = UiTheme.current.divider,
            strokeDp = 1,
        )
        addView(
            TextView(context).apply {
                text = title
                applyUiType(UiTypeRole.Title, color = UiTheme.current.onSurface)
            },
        )
        addView(
            TextView(context).apply {
                text = detail
                applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
            },
        )
    }

    @Test
    fun resizeFrameAndStepsPicture() {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiTheme.current.background)
            val pad = context.uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(pad, pad, pad, pad)
        }

        // 1. Standard 3 x 2 resize frame + live badge + two outside fill buttons
        root.addView(sectionHeader("1. Moving resize frame (3 × 2) + outside Fill buttons"))
        val box1 = wallpaperBox(248)
        val w1 = DpRect(64f, 44f, 300f, 168f)
        box1.addView(
            widgetCard("Invented weather", "18° Clear · Tomorrow 20°"),
            FrameLayout.LayoutParams(
                context.uiDp((w1.right - w1.left).toInt()),
                context.uiDp((w1.bottom - w1.top).toInt()),
            ).apply {
                leftMargin = context.uiDp(w1.left.toInt())
                topMargin = context.uiDp(w1.top.toInt())
            },
        )
        val overlay1 = ResizeFrameOverlayView(
            context = context,
            widgetTitle = "Invented weather",
            constraints = WidgetResizeConstraints(),
            tuning = tuning,
            onFillWidth = {},
            onFillHeight = {},
        ).apply {
            updateLayout(w1, DpRect(0f, 0f, 380f, 248f), DikcizGridRectangle(1, 1, 3, 2))
        }
        box1.addView(
            overlay1,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        root.addView(box1)

        // 2. Horizontal-only widget: only Left & Right handles + Fill width only
        root.addView(sectionHeader("2. Horizontal-only widget — Left/Right handles + Fill width"))
        val box2 = wallpaperBox(224)
        val w2 = DpRect(56f, 40f, 324f, 136f)
        box2.addView(
            widgetCard("Invented search bar", "Horizontal resize only"),
            FrameLayout.LayoutParams(
                context.uiDp((w2.right - w2.left).toInt()),
                context.uiDp((w2.bottom - w2.top).toInt()),
            ).apply {
                leftMargin = context.uiDp(w2.left.toInt())
                topMargin = context.uiDp(w2.top.toInt())
            },
        )
        val hConstraints = DikcizResizeGeometry.constraintsForProviderWidget(
            grid = grid,
            resizeMode = AppWidgetProviderInfo.RESIZE_HORIZONTAL,
            minResizeWidthDp = 120,
            minResizeHeightDp = 0,
            maxResizeWidthDp = 360,
            maxResizeHeightDp = 0,
            cellWidthDp = 50f,
            cellHeightDp = 80f,
        )
        val overlay2 = ResizeFrameOverlayView(
            context = context,
            widgetTitle = "Invented search bar",
            constraints = hConstraints,
            tuning = tuning,
            onFillWidth = {},
            onFillHeight = {},
        ).apply {
            updateLayout(w2, DpRect(0f, 0f, 380f, 224f), DikcizGridRectangle(1, 0, 6, 1))
        }
        box2.addView(
            overlay2,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        root.addView(box2)

        // 3. Blocked / collision step — error outline + error badge
        root.addView(sectionHeader("3. Blocked resize step — error frame + badge"))
        val box3 = wallpaperBox(248)
        val w3 = DpRect(64f, 44f, 300f, 168f)
        box3.addView(
            widgetCard("Invented calendar", "Blocked by neighbour"),
            FrameLayout.LayoutParams(
                context.uiDp((w3.right - w3.left).toInt()),
                context.uiDp((w3.bottom - w3.top).toInt()),
            ).apply {
                leftMargin = context.uiDp(w3.left.toInt())
                topMargin = context.uiDp(w3.top.toInt())
            },
        )
        val overlay3 = ResizeFrameOverlayView(
            context = context,
            widgetTitle = "Invented calendar",
            constraints = WidgetResizeConstraints(),
            tuning = tuning,
            onFillWidth = {},
            onFillHeight = {},
        ).apply {
            isRejected = true
            updateLayout(w3, DpRect(0f, 0f, 380f, 248f), DikcizGridRectangle(1, 1, 4, 2))
        }
        box3.addView(
            overlay3,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        root.addView(box3)

        capture("78-resize-frame-and-steps", root, widthDp = 412, heightDp = 915)
    }

    @Test
    fun folderPanelAndCategoryPicture() {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiTheme.current.background)
            val pad = context.uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(pad, pad, pad, pad)
        }

        // 1. Folder panel in Own-order mode (A2 surface + corner 24 + 1dp divider, 48dp icons, 2-line labels)
        root.addView(sectionHeader("1. Folder panel (A2 frame, Own order, 48dp icons, 2-line names)"))
        val folderPanel = FolderPanelView(
            context = context,
            title = "Travel",
            initialByUse = false,
            canEdit = true,
            startRenaming = false,
            onRename = {},
            onToggleOrder = {},
            onClose = {},
        )
        val entries = (0 until 8).map { idx ->
            val app = UiFixtures.app(idx)
            FolderPanelView.MemberEntry(
                app = app,
                component = app.component.flattenToShortString(),
                icon = UiFixtures.icon(idx),
                showLabel = true,
            )
        }
        folderPanel.bindMembers(entries, onTap = {})
        root.addView(
            folderPanel,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        // 2. Newly created folder with inline rename selected + By use active
        root.addView(sectionHeader("2. New folder — inline rename selected + By use"))
        val renamePanel = FolderPanelView(
            context = context,
            title = "Folder",
            initialByUse = true,
            canEdit = true,
            startRenaming = true,
            onRename = {},
            onToggleOrder = {},
            onClose = {},
        )
        renamePanel.bindMembers(entries.take(4), onTap = {})
        root.addView(
            renamePanel,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        // 3. Category expanded overlay using the SAME kit panel header (E6 check-2 P3)
        root.addView(sectionHeader("3. Category expanded panel — shared kit header (P3)"))
        val categories = DikcizCategoriesWidgetView(context)
        val catEntries = (0 until 4).map { idx ->
            DikcizCategoryTileEntry(
                label = UiFixtures.labels[idx],
                component = "example.invented.app$idx/.Main",
                packageName = "example.invented.app$idx",
                icon = UiFixtures.icon(idx),
                sourceCategoryId = "reading",
            )
        }
        categories.setSections(
            sections = listOf(
                DikcizCategorySection(
                    categoryId = "reading",
                    title = "Reading",
                    entries = catEntries,
                ),
            ),
            columns = 4,
            iconSizeDp = 48,
            showLabels = true,
            showSearch = false,
        )
        categories.bubbleViews.first { it.first == "reading" }.second.performClick()
        root.addView(
            categories,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                context.uiDp(308),
            ),
        )

        capture("79-folder-panel-and-category", root, widthDp = 412, heightDp = 1000)
    }
}
