package org.fossify.home.dikciz

import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.TextView
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.widgets.WidgetPickerCallbacks
import org.fossify.home.dikciz.widgets.WidgetPickerView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowEnvironment

/**
 * D30-2a golden sheets (invented apps only):
 * - 270: provider widgets on a dark and a light ground, built by the home's own `createWidgetView`:
 *   unstyled (no frame, square corners kept), styled, disabled.
 * - 271: picker cards with a `previewLayout`, a preview picture, and a broken layout.
 */
@RunWith(RobolectricTestRunner::class)
class ProviderWidgetPictureTest : UiStageTest() {

    private fun nowPlaying(packageName: String, layoutResId: Int) =
        RemoteViews(packageName, layoutResId).apply {
            setTextViewText(android.R.id.text1, "▶  Now playing")
            setTextColor(android.R.id.text1, Color.WHITE)
            setInt(android.R.id.text1, "setBackgroundColor", PLAYER_COLOR)
        }

    @Test
    fun providerWidgetStates() {
        ShadowEnvironment.addExternalDir("shared")
        DikcizControlPlaneRuntime.forgetProcessForTest()
        val controller = Robolectric.buildActivity(DikcizHomeActivity::class.java).create().visible()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val home = controller.get()
        try {
            home.homeConfiguration = home.homeConfigStore.loadFreshStarterConfiguration()
            val styled = DikcizStyle(
                background = DikcizBackgroundStyle(color = "#C0392B"),
                border = DikcizBorderStyle(color = "#F4D03F", radiusDP = 24, widths = DikcizBoxEdges(all = 3)),
                margin = DikcizBoxEdges(all = 4),
                padding = DikcizBoxEdges(all = 14),
            )
            val cases = listOf(
                Triple("Unstyled: 6dp inset, no frame, no clip", null, true),
                Triple("Styled: background, border, margin, padding, radius", styled, true),
                Triple("Disabled: dimmed once (0.55)", styled, false),
            )
            var widgetId = 300
            val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            for (ground in listOf(0xFF14202C.toInt(), 0xFFE4ECF5.toInt())) {
                val panel = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundColor(ground)
                    setPadding(context.uiDp(16), context.uiDp(8), context.uiDp(16), context.uiDp(8))
                }
                for ((title, style, enabled) in cases) {
                    val id = widgetId++
                    val info = ProviderWidgetRenderingTest.providerInfo(home, "Player$id")
                    Shadows.shadowOf(home.appWidgetManager).addBoundWidget(id, info)
                    val frame = home.createWidgetView(
                        ProviderHomeWidget(
                            id = "p$id",
                            title = "Player",
                            provider = info.provider.flattenToString(),
                            appWidgetID = id,
                            enabled = enabled,
                            cell = DikcizGridRectangle(0, 0, 4, 2),
                            style = style,
                        ),
                        isPageLocked = true,
                    )
                    val host = home.providerWidgetHostView(frame)!!
                    host.updateAppWidget(nowPlaying(context.packageName, android.R.layout.simple_list_item_1))
                    // The shadow adds the inflated view unsized; a real host view fills itself.
                    host.getChildAt(0).layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    panel.addView(
                        TextView(context).apply {
                            text = title
                            setTextColor(if (ground == 0xFF14202C.toInt()) Color.WHITE else Color.BLACK)
                        },
                    )
                    val margins = frame.layoutParams as ViewGroup.MarginLayoutParams
                    panel.addView(
                        frame,
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.uiDp(96)).apply {
                            setMargins(margins.leftMargin, margins.topMargin, margins.rightMargin, margins.bottomMargin)
                        },
                    )
                }
                root.addView(panel)
            }
            capture("270-provider-widget-states", root, widthDp = 412, heightDp = 756)
        } finally {
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            DikcizControlPlaneRuntime.forgetProcessForTest()
        }
    }

    @Test
    fun widgetPickerPreview() {
        fun entry(name: String, label: String, previewLayoutResId: Int, hasPicture: Boolean) =
            ProviderWidgetPickerEntry(
                providerInfo = ProviderWidgetRenderingTest.providerInfo(context, name),
                label = label,
                preview = if (hasPicture) UiFixtures.icon(2) else null,
                askedSpan = DikcizGridSpan(4, 1),
                previewLayoutResId = previewLayoutResId,
            )
        val picker = WidgetPickerView(
            context = context,
            categories = listOf(
                WidgetPickerCategory(
                    automationID = "apps",
                    label = "App widgets",
                    icon = UiFixtures.icon(0),
                    entries = emptyList(),
                    applications = listOf(
                        WidgetPickerApplication(
                            packageName = context.packageName,
                            label = "Aurora Player",
                            icon = UiFixtures.icon(0),
                            providers = listOf(
                                entry("Layout", "Preview layout", android.R.layout.simple_list_item_1, true),
                                entry("Picture", "Preview picture", 0, true),
                                entry("Broken", "Broken layout, app icon", 0x7f7f7f7f, false),
                            ),
                        ),
                    ),
                ),
            ),
            grid = DikcizNativeGrid.BUNDLED_DEFAULT,
            isPageFull = false,
            callbacks = WidgetPickerCallbacks(
                onClose = {},
                onSelectEntry = {},
                onBeginDragEntry = { _, _, _, _ -> false },
            ),
            previewRemoteViews = ::nowPlaying,
        )
        picker.listContainer.getChildAt(0).visibility = View.GONE
        capture("271-widget-picker-preview", picker, widthDp = 412, heightDp = 520)
    }

    private companion object {
        const val PLAYER_COLOR = 0xFF2E7D6B.toInt()
    }
}
