package org.fossify.home.dikciz

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The native-widget scroll probe behind gesture
 * arbitration: both directions, so a list scrolled down
 * (Google Calendar) keeps a swipe-down as well as the
 * swipe-up that took it there, and only its edge pages.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DikcizScrollProbeTest {
    private val context: Context
        get() = RuntimeEnvironment.getApplication()

    private class FakeList(
        context: Context,
        private val up: Boolean,
        private val down: Boolean,
    ) : View(context) {
        override fun canScrollVertically(direction: Int): Boolean =
            if (direction < 0) up else down
    }

    private fun widgetWithList(up: Boolean, down: Boolean): FrameLayout {
        val widget = FrameLayout(context)
        val list = FakeList(context, up, down)
        widget.addView(list)
        widget.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
        )
        widget.layout(0, 0, 400, 400)
        list.layout(0, 0, 400, 400)
        return widget
    }

    @Test
    fun midListScrollsBothWays() {
        val widget = widgetWithList(up = true, down = true)
        assertEquals(
            DikcizScrollDirections(canScrollUp = true, canScrollDown = true),
            widget.scrollDirectionsAt(200f, 200f),
        )
    }

    @Test
    fun listAtTopOnlyScrollsDown() {
        val widget = widgetWithList(up = false, down = true)
        assertEquals(
            DikcizScrollDirections(canScrollUp = false, canScrollDown = true),
            widget.scrollDirectionsAt(200f, 200f),
        )
    }

    @Test
    fun listAtBottomOnlyScrollsUp() {
        // Scrolled to the end: a swipe-down must still be the
        // list's, which the old one-direction probe missed.
        val widget = widgetWithList(up = true, down = false)
        assertEquals(
            DikcizScrollDirections(canScrollUp = true, canScrollDown = false),
            widget.scrollDirectionsAt(200f, 200f),
        )
    }

    @Test
    fun fingerOutsideTheWidgetScrollsNothing() {
        val widget = widgetWithList(up = true, down = true)
        assertEquals(
            DikcizScrollDirections(),
            widget.scrollDirectionsAt(500f, 200f),
        )
    }
}
