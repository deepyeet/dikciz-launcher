package org.fossify.home.dikciz

import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.dikciz.ui.UiFixtures
import org.fossify.home.dikciz.ui.UiIcon
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.scenes.UiKitScenes
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** PL-5.5, PL-5.6, and PL-5.7 pictures (invented-safe, P-11). */
@RunWith(RobolectricTestRunner::class)
class Pl5TaskbarChromeWidgetsPictureTest : UiStageTest() {

    private fun dockEntries(count: Int, withReasons: Boolean): List<DikcizDockView.Entry> =
        (0 until count).map { i ->
            DikcizDockView.Entry(
                key = "invented.$i",
                label = UiFixtures.labels[i % UiFixtures.labels.size],
                icon = UiFixtures.icon(i),
                semanticID = "dock:$i",
                onSelected = {},
                onLongPressed = {},
                reason = if (withReasons) {
                    DikcizDockReason(
                        reason = when (i % 3) {
                            0 -> WhyReason.FREQUENT
                            1 -> WhyReason.USUAL_TIME
                            else -> WhyReason.PINNED
                        },
                        lastUsedMs = null,
                        anchorLabel = null,
                        usageAccess = true,
                    )
                } else {
                    null
                },
            )
        }

    @Before
    fun resetFontScale() {
        LauncherDesignTokens.fontScale = 1f
    }

    /** The palette is a global: leave it dark for other tests. */
    @After
    fun restoreDefault() = UiKitScenes.restorePalette()

    @Test
    fun taskbarAndShortcutRowPicture() = taskbarAndShortcutRow("66-taskbar-and-shortcuts")

    @Test
    fun taskbarAndShortcutRowLightPicture() {
        UiKitScenes.installPalette(dark = false)
        taskbarAndShortcutRow("66-taskbar-and-shortcuts-light")
    }

    @Test
    fun frequentScene108Picture() =
        frequent("67-frequent-108")

    @Test
    fun frequentLightPicture() {
        UiKitScenes.installPalette(dark = false)
        frequent("67-frequent-108-light")
    }

    private fun taskbarAndShortcutRow(golden: String) {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiTheme.current.background)
            val pad = context.uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(pad, pad, pad, pad)
        }
        fun heading(title: String) {
            root.addView(
                TextView(context).apply {
                    text = title
                    applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = context.uiDp(12); bottomMargin = context.uiDp(4) },
            )
        }

        heading("Taskbar — 7 whole icons at 360dp with reasons")
        root.addView(
            DikcizDockView(context).apply {
                setEntries(dockEntries(7, withReasons = true))
            },
            LinearLayout.LayoutParams(
                context.uiDp(360),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        heading("Taskbar — empty reserved (new user)")
        root.addView(
            DikcizDockView(context).apply {
                reserveEmptyPlace = true
                showNewUserEmptyHint = true
                setEntries(emptyList())
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        heading("Shortcut row — 48dp touch, toggles on/off, overflow More")
        val glyphPx = context.uiDp(24)
        val shortcuts = listOf(
            DikcizLauncherControlView.Entry(
                label = "Apps",
                icon = chromeGlyphDrawable(context, UiIcon.Apps.drawableRes, glyphPx, UiTheme.current.onSurface),
                semanticID = "s0",
                displayLabel = "Apps",
                onSelected = {},
            ),
            DikcizLauncherControlView.Entry(
                label = "Silent mode",
                icon = chromeGlyphDrawable(context, UiIcon.NotificationsOff.drawableRes, glyphPx, UiTheme.current.onSurface),
                semanticID = "s1",
                toggleOn = true,
                displayLabel = "Silent mode",
                onSelected = {},
            ),
            DikcizLauncherControlView.Entry(
                label = "Safe mode",
                icon = chromeGlyphDrawable(context, UiIcon.Lock.drawableRes, glyphPx, UiTheme.current.onSurface),
                semanticID = "s2",
                toggleOn = false,
                displayLabel = "Safe mode",
                onSelected = {},
            ),
            DikcizLauncherControlView.Entry(
                label = "Search",
                icon = chromeGlyphDrawable(context, UiIcon.Search.drawableRes, glyphPx, UiTheme.current.onSurface),
                semanticID = "s3",
                displayLabel = "Search",
                onSelected = {},
            ),
            DikcizLauncherControlView.Entry(
                label = "Settings",
                icon = chromeGlyphDrawable(context, UiIcon.Settings.drawableRes, glyphPx, UiTheme.current.onSurface),
                semanticID = "s4",
                displayLabel = "Settings",
                onSelected = {},
            ),
            DikcizLauncherControlView.Entry(
                label = "Extra",
                icon = chromeGlyphDrawable(context, UiIcon.Star.drawableRes, glyphPx, UiTheme.current.onSurface),
                semanticID = "s5",
                displayLabel = "Extra",
                onSelected = {},
            ),
        )
        root.addView(
            DikcizLauncherControlView(context).apply {
                setEntries(shortcuts)
            },
            LinearLayout.LayoutParams(
                context.uiDp(240),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        capture(golden, root, widthDp = 412, heightDp = 420)
    }

    private fun frequent(golden: String) {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiTheme.current.background)
            val pad = context.uiDp(UiSize.SCREEN_MARGIN_DP)
            setPadding(pad, pad, pad, pad)
        }
        val frequent = DikcizSuggestionsWidgetView(context).apply {
            showWhyLabels = true
            showLabels = true
            gridLayout = true
            setEntries(
                (0 until 8).map { i ->
                    DikcizSuggestionStripView.Entry(
                        key = "f.$i",
                        label = UiFixtures.labels[i % UiFixtures.labels.size],
                        why = if (i % 2 == 0) "Often" else "Recent",
                        icon = UiFixtures.icon(i),
                        semanticID = "f:$i",
                        onSelected = {},
                        onLongPressed = {},
                    )
                },
                columns = 4,
                emptyText = "Empty",
            )
        }
        root.addView(
            frequent,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        capture(golden, root, widthDp = 412, heightDp = 270)
    }
}
