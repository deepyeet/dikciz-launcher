package org.fossify.home.dikciz

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.ScrollView

/**
 * App-group panel scroller that does not steal member taps.
 *
 * Stock ScrollView intercepts after the ~8dp touch slop, which is
 * inside normal tap drift: a member tap with slight finger roll was
 * cancelled before release and launched nothing. Only a deliberate
 * vertical drag (see [DikcizTapGesture.panelShouldIntercept])
 * intercepts here; member long-press drags already request
 * disallow-intercept once armed.
 */
internal class DikcizGroupPanelScrollView(context: Context) : ScrollView(context) {
    private val interceptSlop = DikcizTapGesture.panelInterceptSlopPixels(
        ViewConfiguration.get(context).scaledTouchSlop,
        resources.displayMetrics.density,
    )
    private var downX = 0f
    private var downY = 0f

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (
                    DikcizTapGesture.panelShouldIntercept(
                        deltaX = event.x - downX,
                        deltaY = event.y - downY,
                        interceptSlopPixels = interceptSlop,
                    )
                ) {
                    return true
                }
                return false
            }
        }
        return super.onInterceptTouchEvent(event)
    }
}
