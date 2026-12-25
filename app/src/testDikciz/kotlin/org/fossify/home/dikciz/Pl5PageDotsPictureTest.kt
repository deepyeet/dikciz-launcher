package org.fossify.home.dikciz

import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.dikciz.ui.UiStageTest
import org.fossify.home.dikciz.ui.UiTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * PL-5.3 picture: the real dot rail with the home page's
 * diamond, and more pages than dots at either end and in the
 * middle.
 */
@RunWith(RobolectricTestRunner::class)
class Pl5PageDotsPictureTest : UiStageTest() {

    @Test
    fun pageDots() {
        val density = context.resources.displayMetrics.density
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(UiTheme.current.background)
        }
        fun rail(label: String, pages: Int, selected: Int, home: Int, compact: Boolean) {
            column.addView(
                TextView(context).apply {
                    text = label
                    setTextColor(UiTheme.current.onSurfaceMuted)
                    gravity = Gravity.CENTER
                },
            )
            column.addView(
                DikcizPageIndicatorView(context).apply {
                    isCompact = compact
                    setPages(List(pages) { "Page ${it + 1}" })
                    setSelectedPageIndex(selected)
                    setHomePageIndex(home)
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (48 * density).toInt(),
                ),
            )
        }
        rail("5 pages, on home", pages = 5, selected = 1, home = 1, compact = false)
        rail("5 pages, away from home", pages = 5, selected = 3, home = 1, compact = false)
        rail("24 pages, first", pages = 24, selected = 0, home = 2, compact = false)
        rail("24 pages, middle", pages = 24, selected = 12, home = 10, compact = false)
        rail("24 pages, last, thin", pages = 24, selected = 23, home = 20, compact = true)
        rail("5 pages, thin", pages = 5, selected = 2, home = 0, compact = true)
        capture("62-page-dots", column, widthDp = 360, heightDp = 420)
    }
}
