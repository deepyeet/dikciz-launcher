package org.fossify.home.dikciz.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowInsetsCompat
import org.fossify.home.dikciz.ui.overlay.CappedScrollView
import org.fossify.home.dikciz.ui.overlay.UiDialog
import org.fossify.home.dikciz.ui.overlay.UiDialogAction
import org.fossify.home.dikciz.ui.overlay.UiMenu
import org.fossify.home.dikciz.ui.overlay.UiMenuItem
import org.fossify.home.dikciz.ui.overlay.UiMessage
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * PL-1 closeout CO-2: overlay edges, dialog width and action
 * stacking, message place and padding, sheet insets (look
 * check F3, F4, F5, F11).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class UiOverlayGeometryTest {
    private lateinit var activity: Activity
    private lateinit var root: FrameLayout
    private lateinit var host: UiOverlayHost
    private var widthDp = 412
    private var heightDp = 915

    private fun stage(
        width: Int = 412,
        height: Int = 915,
        fontScale: Float = 1f,
        dark: Boolean = true,
    ) {
        widthDp = width
        heightDp = height
        RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp-xhdpi")
        RuntimeEnvironment.setFontScale(fontScale)
        UiTheme.install(UiPalette.default(dark), null, false, true)
        activity = Robolectric.buildActivity(Activity::class.java)
            .create().start().resume().get()
        root = FrameLayout(activity)
        host = UiOverlayHost(activity)
        root.addView(host)
        activity.setContentView(root)
        layout()
    }

    @After
    fun tearDown() {
        UiTheme.install(UiPalette.default(true), null, false, true)
    }

    private fun dp(value: Int): Int =
        UiSize.dp(value, activity.resources.displayMetrics.density)

    private fun layout() {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(
                dp(widthDp),
                View.MeasureSpec.EXACTLY,
            ),
            View.MeasureSpec.makeMeasureSpec(
                dp(heightDp),
                View.MeasureSpec.EXACTLY,
            ),
        )
        root.layout(0, 0, dp(widthDp), dp(heightDp))
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun insets(navDp: Int = 0, imeDp: Int = 0, statusDp: Int = 0) {
        host.applyWindowInsets(
            WindowInsetsCompat.Builder()
                .setInsets(
                    WindowInsetsCompat.Type.systemBars(),
                    androidx.core.graphics.Insets.toCompatInsets(
                        Insets.of(0, dp(statusDp), 0, dp(navDp)),
                    ),
                )
                .setInsets(
                    WindowInsetsCompat.Type.ime(),
                    androidx.core.graphics.Insets.toCompatInsets(
                        Insets.of(0, 0, 0, dp(imeDp)),
                    ),
                )
                .build(),
        )
        layout()
    }

    private fun topInHost(view: View): Int {
        var top = 0
        var current = view
        while (current !== host) {
            top += current.top
            current = current.parent as View
        }
        return top
    }

    private fun bottomInHost(view: View): Int = topInHost(view) + view.height

    private fun topEdgePixel(card: View): Int {
        val bitmap = Bitmap.createBitmap(
            card.width,
            card.height,
            Bitmap.Config.ARGB_8888,
        )
        card.draw(Canvas(bitmap))
        return bitmap.getPixel(card.width / 2, 0)
    }

    private fun sheet(rows: Int = 3): UiOverlayHost.Entry {
        val entry = UiSheet.show(
            host,
            "Choose a category",
            UiChoice(activity).configure(
                options = (1..rows).map { "Option $it" },
                selected = setOf(0),
                multiple = false,
            ) {},
        )
        layout()
        return entry
    }

    private fun dialog(
        title: String = "Remove Aurora Notes?",
        message: String = "It can be added again.",
        verb: String = "Remove",
        dismiss: String = "Close",
    ): UiOverlayHost.Entry {
        val entry = UiDialog.show(
            host,
            title,
            message = message,
            actions = listOf(
                UiDialogAction(dismiss),
                UiDialogAction(verb, UiButtonKind.Delete),
            ),
        )!!
        layout()
        return entry
    }

    private fun message(action: Boolean = true): UiOverlayHost.Entry {
        val entry = if (action) {
            UiMessage.showUndo(host, "Removed from Home") {}
        } else {
            UiMessage.show(host, "Saved")
        }
        layout()
        return entry
    }

    private fun <T : View> find(view: View, type: Class<T>): List<T> {
        val found = mutableListOf<T>()
        if (type.isInstance(view)) found += type.cast(view)!!
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                found += find(view.getChildAt(index), type)
            }
        }
        return found
    }

    private fun button(card: View, text: String): Button =
        find(card, Button::class.java).single { it.text.toString() == text }

    // --- F3 ------------------------------------------------------

    @Test
    fun menuAndMessageCardsHaveADividerEdgeInBothModes() {
        listOf(true, false).forEach { dark ->
            stage(dark = dark)
            val palette = UiTheme.current
            UiMenu(activity).show(
                host,
                "Aurora Notes",
                listOf(UiMenuItem("Edit name")),
            )
            layout()
            val menu = (host.getChildAt(0) as ViewGroup).getChildAt(0)
            assertEquals(palette.divider, topEdgePixel(menu))
            assertEquals(dp(6).toFloat(), menu.elevation, 0f)
            val message = message()
            assertEquals(palette.divider, topEdgePixel(message.card))
            assertEquals(dp(6).toFloat(), message.card.elevation, 0f)
        }
    }

    @Test
    fun sheetAndDialogHaveNoEdgeStroke() {
        stage(dark = false)
        val palette = UiTheme.current
        assertNotEquals(palette.divider, topEdgePixel(sheet().card))
        assertEquals(palette.surfaceRaised, topEdgePixel(dialog().card))
    }

    // --- F4 ------------------------------------------------------

    @Test
    fun dialogWidthIsHostMinusMarginsUpTo560AndCentred() {
        listOf(360 to 328, 412 to 380, 592 to 560, 900 to 560)
            .forEach { (window, expected) ->
                stage(width = window)
                val card = dialog(message = "Short.").card
                assertEquals(dp(expected), card.width)
                assertEquals((dp(window) - card.width) / 2, card.left)
                val long = "A much longer explanation. ".repeat(20)
                host.dismissAll()
                assertEquals(dp(expected), dialog(message = long).card.width)
            }
    }

    @Test
    fun dialogWidthFollowsAHostResize() {
        stage(width = 412)
        val card = dialog().card
        widthDp = 915
        heightDp = 412
        layout()
        assertEquals(dp(560), card.width)
    }

    @Test
    fun shortActionsShareOneLineEndAligned() {
        stage()
        val card = dialog().card
        val close = button(card, "Close")
        val verb = button(card, "Remove")
        assertEquals(topInHost(close), topInHost(verb))
        assertEquals(dp(8), verb.left - close.right)
        assertEquals((verb.parent as View).width, verb.right)
    }

    @Test
    fun actionsThatDoNotFitStackVerbFirstCloseLast() {
        stage(width = 360, fontScale = 2f)
        val card = dialog(
            verb = "Delete everything",
            dismiss = "Cancel",
        ).card
        val cancel = button(card, "Cancel")
        val verb = button(card, "Delete everything")
        val row = verb.parent as View
        assertEquals(row.width, verb.width)
        assertEquals(row.width, cancel.width)
        assertEquals(dp(8), cancel.top - verb.bottom)
    }

    @Test
    fun closeAndUninstallAt360AndFont20FollowTheFitRule() {
        stage(width = 360, fontScale = 2f)
        val card = dialog(
            title = "Uninstall Aurora Notes?",
            verb = "Uninstall",
        ).card
        val close = button(card, "Close")
        val verb = button(card, "Uninstall")
        val row = verb.parent as View
        assertEquals(dp(280), row.width)
        listOf(close, verb).forEach {
            assertTrue(it.left >= 0 && it.right <= row.width)
            assertEquals(1, it.layout.lineCount)
        }
        // API 34+ scales fonts non-linearly: they need 271.5dp
        // of 280dp here and share one line.
        assertEquals(topInHost(close), topInHost(verb))
        assertEquals(dp(8), verb.left - close.right)
    }

    @Test
    @Config(sdk = [33])
    fun closeAndUninstallAt360AndFont20StackUnderLinearScaling() {
        stage(width = 360, fontScale = 2f)
        val card = dialog(
            title = "Uninstall Aurora Notes?",
            verb = "Uninstall",
        ).card
        val close = button(card, "Close")
        val verb = button(card, "Uninstall")
        assertEquals(dp(280), verb.width)
        assertEquals(dp(280), close.width)
        assertEquals(dp(8), close.top - verb.bottom)
    }

    private fun longDialogAt360x640(): View {
        stage(width = 360, height = 640, fontScale = 2f)
        insets(navDp = 48, statusDp = 24)
        return dialog(
            message = "A much longer explanation. ".repeat(60),
            verb = "Save",
            dismiss = "Cancel",
        ).card
    }

    @Test
    fun dialogStaysBetweenTheSystemBars() {
        val card = longDialogAt360x640()
        assertTrue(topInHost(card) >= dp(24))
        assertTrue(bottomInHost(card) <= dp(640 - 48))
        listOf("Cancel", "Save").forEach {
            val action = button(card, it)
            assertTrue(action.height >= dp(48))
            assertTrue(bottomInHost(action) <= bottomInHost(card))
        }
    }

    @Test
    fun dialogKeepsOneBottomInsetWithTheKeyboard() {
        val card = longDialogAt360x640()
        val container = card.parent as View
        insets(navDp = 48, imeDp = 260, statusDp = 24)
        // The keyboard covers the navigation bar: not added.
        assertEquals(dp(260), container.paddingBottom)
        assertTrue(bottomInHost(card) <= dp(640 - 260))
        assertTrue(topInHost(card) >= dp(24))
        insets(navDp = 48, statusDp = 24)
        assertEquals(dp(48), container.paddingBottom)
    }

    @Test
    fun longMessageNeverPushesActionsOffTheDialog() {
        stage(width = 360, height = 640, fontScale = 2f)
        val card = dialog(
            message = "A much longer explanation. ".repeat(60),
            verb = "Delete everything",
        ).card
        val scroll = find(card, CappedScrollView::class.java).single()
        assertTrue(scroll.getChildAt(0).height > scroll.height)
        listOf("Close", "Delete everything").forEach {
            val action = button(card, it)
            assertTrue(action.height >= dp(48))
            assertTrue(bottomInHost(action) <= bottomInHost(card))
        }
        assertTrue(bottomInHost(card) <= host.height)
    }

    // --- F5 ------------------------------------------------------

    @Test
    fun messageSitsAboveTheSystemBar() {
        stage()
        insets(navDp = 48)
        val card = message().card
        assertEquals(dp(915 - 48 - 16), bottomInHost(card))
    }

    @Test
    fun messageSitsAboveTheSheetWhenOnlyASheetIsUp() {
        stage()
        insets(navDp = 48)
        val message = message()
        val sheet = sheet()
        assertEquals(
            topInHost(sheet.card) - dp(8),
            bottomInHost(message.card),
        )
        // Opening the sheet kept the message, on top and
        // reachable.
        assertEquals(2, host.depth)
        assertEquals(
            host.childCount - 1,
            host.indexOfChild(message.container),
        )
        assertEquals(
            View.IMPORTANT_FOR_ACCESSIBILITY_AUTO,
            message.container.importantForAccessibility,
        )
    }

    @Test
    fun messageFollowsTheSheetHeightAndItsClosing() {
        stage()
        insets(navDp = 24)
        val sheet = sheet(rows = 2)
        val message = message()
        val before = bottomInHost(message.card)
        assertEquals(topInHost(sheet.card) - dp(8), before)
        val choice = find(sheet.card, UiChoice::class.java).single()
        choice.configure(
            options = listOf("A", "B", "C", "D", "E"),
            selected = setOf(0),
            multiple = false,
        ) {}
        layout()
        assertTrue(bottomInHost(message.card) < before)
        assertEquals(
            topInHost(sheet.card) - dp(8),
            bottomInHost(message.card),
        )
        host.dismiss(sheet, animate = false)
        layout()
        assertEquals(dp(915 - 24 - 16), bottomInHost(message.card))
    }

    @Test
    fun dialogAboveSheetPutsTheMessageAboveTheDialog() {
        // PL-2 settle: a message never covers dialog
        // buttons; it sits above the top modal card.
        stage()
        insets(navDp = 48)
        sheet()
        val message = message()
        val dialog = dialog()
        assertEquals(
            topInHost(dialog.card) - dp(8),
            bottomInHost(message.card),
        )
        assertEquals(
            host.childCount - 1,
            host.indexOfChild(message.container),
        )
    }

    @Test
    fun messageSitsAboveTheKeyboard() {
        stage()
        insets(navDp = 48)
        val message = message()
        insets(navDp = 48, imeDp = 300)
        assertEquals(dp(915 - 300 - 16), bottomInHost(message.card))
        insets(navDp = 48)
        assertEquals(dp(915 - 48 - 16), bottomInHost(message.card))
    }

    @Test
    fun resizedWindowIsNotCountedTwiceForTheKeyboard() {
        stage()
        insets(navDp = 48)
        val message = message()
        heightDp = 615
        insets(navDp = 48, imeDp = 300)
        assertEquals(dp(615 - 16), bottomInHost(message.card))
    }

    @Test
    fun messageSurvivesAWindowShrinkingUnderATallSheet() {
        stage()
        insets(navDp = 48)
        val sheet = sheet(rows = 12)
        val message = message()
        heightDp = 615
        insets(navDp = 48, imeDp = 300)
        assertEquals(dp(56), message.card.height)
        assertTrue(topInHost(message.card) >= 0)
        assertTrue(bottomInHost(message.card) <= host.height)
        host.dismiss(sheet, animate = false)
        layout()
        assertEquals(dp(56), message.card.height)
        assertEquals(dp(615 - 16), bottomInHost(message.card))
    }

    @Test
    fun messageStaysOnScreenOverAFullHeightSheet() {
        stage(height = 500)
        insets(navDp = 48, imeDp = 260, statusDp = 24)
        sheet(rows = 12)
        val message = message()
        assertTrue(topInHost(message.card) >= dp(24))
    }

    @Test
    fun sheetBottomPaddingIs16PlusTheSystemBar() {
        stage()
        insets(navDp = 48)
        val card = sheet().card
        assertEquals(dp(16 + 48), card.paddingBottom)
        insets(navDp = 48, imeDp = 300)
        assertEquals(dp(16), card.paddingBottom)
        insets(navDp = 24)
        assertEquals(dp(16 + 24), card.paddingBottom)
    }

    @Test
    fun messagePaddingHeightAndAction() {
        stage()
        val card = message().card as LinearLayout
        assertEquals(
            listOf(dp(16), dp(4), dp(8), dp(4)),
            listOf(
                card.paddingStart,
                card.paddingTop,
                card.paddingEnd,
                card.paddingBottom,
            ),
        )
        assertEquals(dp(56), card.height)
        val undo = button(card, "Undo")
        assertEquals(dp(12), undo.paddingLeft)
        assertEquals(dp(12), undo.paddingRight)
        assertEquals(dp(48), undo.minWidth)
        assertTrue(undo.width >= dp(48))
        assertEquals(UiTheme.current.accent, undo.currentTextColor)
        // No dead space right of the action.
        assertEquals(card.width - dp(8), undo.right)

        val plain = message(action = false).card as LinearLayout
        assertEquals(
            listOf(dp(16), dp(12), dp(16), dp(12)),
            listOf(
                plain.paddingStart,
                plain.paddingTop,
                plain.paddingEnd,
                plain.paddingBottom,
            ),
        )
        assertEquals(dp(48), plain.height)
    }

    // --- F11 -----------------------------------------------------

    @Test
    fun sheetTitleAndRowsShareOne16dpEdge() {
        stage()
        val card = sheet().card as LinearLayout
        assertEquals(0, card.paddingLeft)
        assertEquals(0, card.paddingRight)
        val title = card.getChildAt(1) as TextView
        assertEquals(dp(16), title.paddingLeft)
        assertEquals(dp(16), title.paddingRight)
        assertEquals(dp(8), title.paddingBottom)
        val mark = find(card, UiMark::class.java).first()
        var left = 0
        var current: View = mark
        while (current !== card) {
            left += current.left
            current = current.parent as View
        }
        assertEquals(dp(16), left)
    }

    @Test
    fun sheetHandleUsesOutline() {
        stage(dark = false)
        val handle = (sheet().card as ViewGroup).getChildAt(0)
        val bitmap = Bitmap.createBitmap(
            handle.width,
            handle.height,
            Bitmap.Config.ARGB_8888,
        )
        handle.draw(Canvas(bitmap))
        assertEquals(
            UiTheme.current.outline,
            bitmap.getPixel(handle.width / 2, handle.height / 2),
        )
    }
}
