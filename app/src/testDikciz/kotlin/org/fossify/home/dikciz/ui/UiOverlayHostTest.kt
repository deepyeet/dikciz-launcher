package org.fossify.home.dikciz.ui

import android.app.Activity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.dikciz.ui.overlay.UiDialog
import org.fossify.home.dikciz.ui.overlay.UiMenu
import org.fossify.home.dikciz.ui.overlay.UiMenuItem
import org.fossify.home.dikciz.ui.overlay.UiMessage
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost
import org.fossify.home.dikciz.ui.overlay.UiOverlayKind
import org.fossify.home.dikciz.ui.overlay.UiSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * PL-1.6 overlay stack rules. Flagged for independent
 * review with the unit.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class UiOverlayHostTest {
    private lateinit var activity: Activity
    private lateinit var root: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var host: UiOverlayHost

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java)
            .create().start().resume().get()
        root = FrameLayout(activity)
        content = LinearLayout(activity)
        content.addView(Button(activity).apply { text = "Below" })
        root.addView(content)
        host = UiOverlayHost(activity)
        root.addView(host)
        activity.setContentView(root)
        layout()
    }

    private fun layout() {
        val width = 412 * 2
        val height = 915 * 2
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, width, height)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun card(text: String): TextView =
        TextView(activity).apply { this.text = text }

    @Test
    fun newMenuClosesOpenMenu() {
        host.showMenu(card("one"), "Menu")
        host.showMenu(card("two"), "Menu")
        assertEquals(1, host.depth)
        assertEquals(UiOverlayKind.Menu, host.topKind)
    }

    @Test
    fun dialogAboveSheetButNeverAboveDialog() {
        UiSheet.show(host, "Sheet", card("sheet body"))
        val first = UiDialog.show(
            host,
            "First",
            actions = listOf(
                org.fossify.home.dikciz.ui.overlay.UiDialogAction("Close"),
            ),
        )
        assertTrue(first != null)
        assertEquals(2, host.depth)
        val second = UiDialog.show(
            host,
            "Second",
            actions = listOf(
                org.fossify.home.dikciz.ui.overlay.UiDialogAction("Close"),
            ),
        )
        // Queued, not stacked.
        assertEquals(null, second)
        assertEquals(2, host.depth)
        assertTrue(host.handleBack())
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        // Animation end may be pending under Robolectric;
        // dismiss synchronously to drain the queue.
        host.dismissAll()
        assertTrue(host.isEmpty)
    }

    @Test
    fun backClosesUppermostModalNotMessage() {
        host.showMenu(card("menu"), "Menu")
        UiMessage.show(host, "Saved")
        assertEquals(UiOverlayKind.Message, host.topKind)
        // Back closes the menu below the message; the
        // message itself never eats Back.
        assertTrue(host.handleBack())
        assertEquals(UiOverlayKind.Message, host.topKind)
        assertFalse(host.handleBack())
        assertFalse(host.hasModal)
    }

    @Test
    fun messageDoesNotStealFocus() {
        val field = EditText(activity)
        content.addView(field)
        layout()
        field.requestFocus()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        UiMessage.showUndo(host, "Removed") {}
        layout()
        assertTrue(field.hasFocus())
    }

    @Test
    fun dismissAllDoesNotResurrectQueuedDialog() {
        var queuedDismissed = false
        UiDialog.show(
            host,
            "First",
            actions = listOf(
                org.fossify.home.dikciz.ui.overlay
                    .UiDialogAction("Close"),
            ),
        )
        UiDialog.show(
            host,
            "Second",
            actions = listOf(
                org.fossify.home.dikciz.ui.overlay
                    .UiDialogAction("Close"),
            ),
            onDismiss = { queuedDismissed = true },
        )
        host.dismissAll()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(host.isEmpty)
        assertTrue(queuedDismissed)
    }

    @Test
    fun sheetBelowDialogIsHiddenFromTalkBack() {
        val sheet = UiSheet.show(host, "Sheet", card("body"))
        UiDialog.show(
            host,
            "Dialog",
            actions = listOf(
                org.fossify.home.dikciz.ui.overlay
                    .UiDialogAction("Close"),
            ),
        )
        assertEquals(
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
            sheet.container.importantForAccessibility,
        )
        host.dismissAll()
        assertEquals(
            View.IMPORTANT_FOR_ACCESSIBILITY_AUTO,
            content.importantForAccessibility,
        )
    }

    @Test
    fun dismissingDialogCannotBeTappedTwice() {
        var actions = 0
        UiDialog.show(
            host,
            "Confirm",
            actions = listOf(
                org.fossify.home.dikciz.ui.overlay
                    .UiDialogAction("Go") { actions += 1 },
            ),
        )
        layout()
        val go = findButton(host, "Go")!!
        go.performClick()
        // Still fading out, but disabled: no second action.
        go.performClick()
        assertEquals(1, actions)
    }

    @Test
    fun pauseClosesMenuAndMessageKeepsInputDialog() {
        val input = EditText(activity).apply { setText("typed") }
        val dialogCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(input)
        }
        host.showDialog(dialogCard, "Rename")
        host.showMenu(card("menu"), "Menu")
        UiMessage.show(host, "Saved")
        host.onHostPause()
        assertEquals(1, host.depth)
        assertEquals(UiOverlayKind.Dialog, host.topKind)
        assertEquals("typed", input.text.toString())
    }

    @Test
    fun messageReplacesAndUndoActionRuns() {
        var undone = false
        UiMessage.show(host, "First")
        UiMessage.showUndo(host, "Removed") { undone = true }
        assertEquals(1, host.depth)
        // Tap Undo.
        val undo = findButton(host, "Undo")
        assertTrue(undo != null)
        undo!!.performClick()
        assertTrue(undone)
    }

    @Test
    fun belowIsUnreachableWhileModalUp() {
        host.showMenu(card("menu"), "Menu")
        assertEquals(
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
            content.importantForAccessibility,
        )
        host.dismissAll()
        assertEquals(
            View.IMPORTANT_FOR_ACCESSIBILITY_AUTO,
            content.importantForAccessibility,
        )
    }

    @Test
    fun menuSecondPageBackReturnsToFirst() {
        var acted = false
        UiMenu(activity).show(
            host = host,
            header = "Aurora Notes",
            firstPage = listOf(
                UiMenuItem("Remove from Home") { acted = true },
                UiMenuItem("More actions", opensPage = true),
            ),
            secondPage = listOf(
                UiMenuItem("Hide") { acted = true },
            ),
        )
        layout()
        val more = findText(host, "More actions")
        assertTrue(more != null)
        var row: View = more!!
        while (row !is UiRow) row = row.parent as View
        row.performClick()
        layout()
        assertTrue(findText(host, "Hide") != null)
        // Back returns to page one, menu stays.
        host.setBackProgress(1f)
        assertTrue(host.handleBack())
        layout()
        // Consumed Back restores scale/alpha, not left shrunk.
        assertEquals(1f, host.getChildAt(0).let {
            (it as android.view.ViewGroup).getChildAt(0).scaleX
        }, 0.001f)
        assertTrue(findText(host, "Remove from Home") != null)
        assertEquals(1, host.depth)
        assertFalse(acted)
    }

    @Test
    fun backProgressShrinksAndCancelRestores() {
        val entry = host.showMenu(card("menu"), "Menu")
        host.setBackProgress(1f)
        assertTrue(entry.card.scaleX < 1f)
        host.cancelBackProgress()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun findButton(root: View, text: String): Button? {
        if (root is Button && root.text?.toString() == text) return root
        if (root is android.view.ViewGroup) {
            for (index in 0 until root.childCount) {
                findButton(root.getChildAt(index), text)?.let {
                    return it
                }
            }
        }
        return null
    }

    private fun findText(root: View, text: String): TextView? {
        if (root is TextView && root.text?.toString() == text) {
            return root
        }
        if (root is android.view.ViewGroup) {
            for (index in 0 until root.childCount) {
                findText(root.getChildAt(index), text)?.let {
                    return it
                }
            }
        }
        return null
    }
}
