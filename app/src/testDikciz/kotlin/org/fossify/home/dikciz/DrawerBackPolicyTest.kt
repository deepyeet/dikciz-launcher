package org.fossify.home.dikciz

import android.app.Activity
import android.os.Looper
import android.view.KeyEvent
import android.widget.FrameLayout
import java.time.Duration
import org.fossify.home.dikciz.drawer.DikcizDrawerNavigation
import org.fossify.home.dikciz.drawer.DrawerBackAction
import org.fossify.home.dikciz.drawer.DrawerBackMode
import org.fossify.home.dikciz.drawer.DrawerBackPolicy
import org.fossify.home.dikciz.drawer.DrawerBackState
import org.fossify.home.dikciz.drawer.DrawerChip
import org.fossify.home.dikciz.ui.UiFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowSystemClock

/**
 * DW-4: complete hierarchical Back. Pure truth table first,
 * then every layer the drawer can raise today on the real
 * view, Escape parity, the IME request-lag window, the
 * empty-query focus trap, isClosing re-entry, predictive-Back
 * gating, and zero browse re-renders during close().
 */
@RunWith(RobolectricTestRunner::class)
class DrawerBackPolicyTest {

    private fun laidOut(view: DikcizAppDrawerView): DikcizAppDrawerView {
        val activity = Robolectric.buildActivity(Activity::class.java)
            .setup().get()
        val host = FrameLayout(activity)
        host.addView(view, FrameLayout.LayoutParams(1080, 2000))
        activity.setContentView(host)
        host.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(
                1080,
                android.view.View.MeasureSpec.EXACTLY,
            ),
            android.view.View.MeasureSpec.makeMeasureSpec(
                2000,
                android.view.View.MeasureSpec.EXACTLY,
            ),
        )
        host.layout(0, 0, 1080, 2000)
        idle()
        return view
    }

    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idle()

    // Ladder tests pin Layered explicitly; one-press tests
    // pass OnePress (the product default).
    private fun drawer(
        mode: DrawerBackMode = DrawerBackMode.Layered,
    ): DikcizAppDrawerView =
        laidOut(
            DikcizAppDrawerView(
                RuntimeEnvironment.getApplication(),
            ).apply {
                applyDrawerNavigation(
                    DikcizDrawerNavigation(backBehavior = mode),
                )
            },
        )

    // ---- pure policy ------------------------------------------------

    @Test
    fun truthTableResolvesExactlyOneLayerInOrder() {
        val all = DrawerBackState(
            isClosing = true,
            gestureFilterOpen = true,
            imeVisible = true,
            hasQuery = true,
            scopesExpanded = true,
            hasOpenedCategoryItem = true,
            hasActiveFilter = true,
        )
        fun layered(state: DrawerBackState) =
            DrawerBackPolicy.resolve(state, DrawerBackMode.Layered)
        assertEquals(DrawerBackAction.Ignore, layered(all))
        assertEquals(
            DrawerBackAction.DismissGestureFilter,
            layered(all.copy(isClosing = false)),
        )
        assertEquals(
            DrawerBackAction.HideKeyboard,
            layered(all.copy(isClosing = false, gestureFilterOpen = false)),
        )
        assertEquals(
            DrawerBackAction.ClearQuery,
            layered(
                all.copy(
                    isClosing = false,
                    gestureFilterOpen = false,
                    imeVisible = false,
                ),
            ),
        )
        assertEquals(
            DrawerBackAction.CollapseScopes,
            layered(
                all.copy(
                    isClosing = false,
                    gestureFilterOpen = false,
                    imeVisible = false,
                    hasQuery = false,
                ),
            ),
        )
        assertEquals(
            DrawerBackAction.CloseCategoryItem,
            layered(
                all.copy(
                    isClosing = false,
                    gestureFilterOpen = false,
                    imeVisible = false,
                    hasQuery = false,
                    scopesExpanded = false,
                ),
            ),
        )
        assertEquals(
            DrawerBackAction.ClearFilter,
            layered(
                all.copy(
                    isClosing = false,
                    gestureFilterOpen = false,
                    imeVisible = false,
                    hasQuery = false,
                    scopesExpanded = false,
                    hasOpenedCategoryItem = false,
                ),
            ),
        )
        assertEquals(
            DrawerBackAction.CloseDrawer,
            layered(DrawerBackState()),
        )
    }

    @Test
    fun willCloseOnlyWhenNoLayerIsRaised() {
        assertTrue(
            DrawerBackPolicy.willCloseDrawer(
                DrawerBackState(), DrawerBackMode.Layered,
            ),
        )
        for (state in listOf(
            DrawerBackState(isClosing = true),
            DrawerBackState(gestureFilterOpen = true),
            DrawerBackState(imeVisible = true),
            DrawerBackState(hasQuery = true),
            DrawerBackState(scopesExpanded = true),
            DrawerBackState(hasOpenedCategoryItem = true),
            DrawerBackState(hasActiveFilter = true),
        )) {
            assertFalse(
                "$state",
                DrawerBackPolicy.willCloseDrawer(
                    state, DrawerBackMode.Layered,
                ),
            )
        }
    }

    @Test
    fun onePressClosesAtTopAndLayersInSubViews() {
        fun one(state: DrawerBackState) =
            DrawerBackPolicy.resolve(state, DrawerBackMode.OnePress)
        // Top: one press closes even with IME/query/scopes up.
        for (state in listOf(
            DrawerBackState(),
            DrawerBackState(imeVisible = true),
            DrawerBackState(hasQuery = true),
            DrawerBackState(scopesExpanded = true),
            DrawerBackState(
                imeVisible = true,
                hasQuery = true,
                scopesExpanded = true,
            ),
        )) {
            assertEquals("$state", DrawerBackAction.CloseDrawer, one(state))
            assertTrue(
                DrawerBackPolicy.willCloseDrawer(
                    state, DrawerBackMode.OnePress,
                ),
            )
        }
        // Scrub and closing win in both modes.
        assertEquals(
            DrawerBackAction.DismissGestureFilter,
            one(DrawerBackState(gestureFilterOpen = true, imeVisible = true)),
        )
        assertEquals(
            DrawerBackAction.Ignore,
            one(DrawerBackState(isClosing = true, imeVisible = true)),
        )
        // Inside category/filter: layered ladder.
        assertEquals(
            DrawerBackAction.HideKeyboard,
            one(
                DrawerBackState(
                    imeVisible = true, hasOpenedCategoryItem = true,
                ),
            ),
        )
        assertEquals(
            DrawerBackAction.HideKeyboard,
            one(
                DrawerBackState(
                    imeVisible = true, hasActiveFilter = true,
                ),
            ),
        )
        assertEquals(
            DrawerBackAction.ClearQuery,
            one(
                DrawerBackState(
                    hasQuery = true, hasOpenedCategoryItem = true,
                ),
            ),
        )
        assertEquals(
            DrawerBackAction.CollapseScopes,
            one(
                DrawerBackState(
                    scopesExpanded = true, hasActiveFilter = true,
                ),
            ),
        )
        assertEquals(
            DrawerBackAction.CloseCategoryItem,
            one(DrawerBackState(hasOpenedCategoryItem = true)),
        )
        assertEquals(
            DrawerBackAction.ClearFilter,
            one(DrawerBackState(hasActiveFilter = true)),
        )
        assertFalse(
            DrawerBackPolicy.willCloseDrawer(
                DrawerBackState(
                    imeVisible = true, hasOpenedCategoryItem = true,
                ),
                DrawerBackMode.OnePress,
            ),
        )
    }

    @Test
    fun preImeBackConsumedOnlyOnePressTopBeforeApi33() {
        val top = DrawerBackState(imeVisible = true, hasQuery = true)
        assertTrue(
            DrawerBackPolicy.consumePreImeBack(
                32, top, DrawerBackMode.OnePress,
            ),
        )
        assertFalse(
            DrawerBackPolicy.consumePreImeBack(
                33, top, DrawerBackMode.OnePress,
            ),
        )
        assertFalse(
            DrawerBackPolicy.consumePreImeBack(
                32, top, DrawerBackMode.Layered,
            ),
        )
        for (state in listOf(
            DrawerBackState(gestureFilterOpen = true),
            DrawerBackState(hasOpenedCategoryItem = true),
            DrawerBackState(hasActiveFilter = true),
        )) {
            assertFalse(
                "$state",
                DrawerBackPolicy.consumePreImeBack(
                    32, state, DrawerBackMode.OnePress,
                ),
            )
        }
    }

    // ---- view layers --------------------------------------------------

    @Test
    fun backClearsQueryBeforeClosing() {
        val view = drawer()
        view.open(UiFixtures.apps(12))
        view.searchInput.setText("aur")
        idle()
        assertFalse(view.willCloseOnBack())
        assertEquals(DrawerBackAction.ClearQuery, view.handleBackStep())
        assertTrue(view.isOpen)
        assertEquals("", view.currentQuery)
        assertTrue(view.willCloseOnBack())
        assertEquals(DrawerBackAction.CloseDrawer, view.handleBackStep())
    }

    @Test
    fun backHidesImeBeforeClearingQueryAndClearsFocus() {
        val view = drawer()
        view.open(UiFixtures.apps(12), focusSearch = true)
        idle()
        view.searchInput.setText("aur")
        view.keyboardVisible = { true }
        assertEquals(DrawerBackAction.HideKeyboard, view.handleBackStep())
        assertFalse(view.searchInput.isFocused)
        assertEquals("aur", view.currentQuery)
        view.keyboardVisible = { false }
        assertEquals(DrawerBackAction.ClearQuery, view.handleBackStep())
    }

    @Test
    fun hideKeyboardButtonShowsWhileImeIsUpAndHidesIt() {
        val view = drawer()
        view.open(UiFixtures.apps(12), focusSearch = true)
        idle()
        // D29-4: the button is in the search field while the
        // keyboard is up, and tapping it puts only the
        // keyboard away.
        assertEquals(
            android.view.View.VISIBLE,
            view.hideKeyboardButton.visibility,
        )
        assertTrue(view.hideKeyboardButton.performClick())
        assertFalse(view.searchInput.isFocused)
        assertTrue(view.isOpen)
    }

    @Test
    fun imeRequestLagWindowCountsAsVisibleThenExpires() {
        val view = drawer()
        // Insets have not landed yet; the request itself counts.
        view.keyboardVisible = { false }
        view.open(
            UiFixtures.apps(12),
            entrance = DrawerEntrance.Tap,
            focusSearch = true,
        )
        idle()
        assertTrue(view.searchInput.isFocused)
        assertTrue("within 350ms of the request", view.isImeActive())
        assertEquals(DrawerBackAction.HideKeyboard, view.handleBackStep())

        // Empty query, field focused, lag expired: no focus trap.
        view.focusSearchField()
        idle()
        ShadowSystemClock.advanceBy(Duration.ofMillis(400))
        assertTrue(view.searchInput.isFocused)
        assertFalse(view.isImeActive())
        assertTrue(view.willCloseOnBack())
        assertEquals(DrawerBackAction.CloseDrawer, view.handleBackStep())
    }

    @Test
    fun backCollapsesScopesThenClearsFilter() {
        val view = drawer()
        view.open(UiFixtures.apps(12))
        idle()
        view.toggleScopes()
        idle()
        assertEquals(DrawerBackAction.CollapseScopes, view.handleBackStep())
        assertTrue(view.willCloseOnBack())

        view.selectFilter(DrawerChip.Work)
        idle()
        assertFalse(view.willCloseOnBack())
        assertEquals(DrawerBackAction.ClearFilter, view.handleBackStep())
        assertEquals(DrawerChip.All, view.activeFilter)
        assertTrue(view.willCloseOnBack())
    }

    @Test
    fun escapeWalksTheSameHierarchyAsBack() {
        val view = drawer()
        var closeRequests = 0
        view.onCloseRequested = { closeRequests++ }
        view.open(UiFixtures.apps(12))
        view.searchInput.setText("aur")
        idle()
        assertTrue(view.handleEscape())
        assertEquals("", view.currentQuery)
        assertEquals(0, closeRequests)
        assertTrue(view.handleEscape())
        assertEquals(1, closeRequests)

        // Hardware key dispatch reaches the same path.
        view.searchInput.setText("bis")
        idle()
        assertTrue(
            view.dispatchKeyEvent(
                KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE),
            ),
        )
        assertEquals("", view.currentQuery)
        assertEquals(1, closeRequests)
    }

    @Test
    fun closingIsAConsumedNoOpForBackAndEscape() {
        val view = drawer()
        var closeRequests = 0
        view.onCloseRequested = { closeRequests++ }
        view.open(UiFixtures.apps(12))
        idle()
        var settled = false
        view.slideClosed { settled = true }
        assertTrue(view.isClosing)
        assertEquals(DrawerBackAction.Ignore, view.handleBackStep())
        assertTrue("Escape consumed while closing", view.handleEscape())
        assertEquals(0, closeRequests)
        assertFalse(view.willCloseOnBack())
        Shadows.shadowOf(Looper.getMainLooper())
            .idleFor(Duration.ofSeconds(1))
        assertTrue(settled)
    }

    @Test
    fun onePressViewClosesAtTopWithQueryAndIme() {
        val view = drawer(DrawerBackMode.OnePress)
        view.open(UiFixtures.apps(12), focusSearch = true)
        idle()
        view.searchInput.setText("aur")
        view.keyboardVisible = { true }
        assertTrue(view.willCloseOnBack())
        assertEquals(DrawerBackAction.CloseDrawer, view.handleBackStep())
        // Inside a filter the ladder applies again.
        view.selectFilter(DrawerChip.Work)
        idle()
        assertFalse(view.willCloseOnBack())
        assertEquals(DrawerBackAction.HideKeyboard, view.handleBackStep())
        view.keyboardVisible = { false }
        assertEquals(DrawerBackAction.ClearQuery, view.handleBackStep())
        assertEquals(DrawerBackAction.ClearFilter, view.handleBackStep())
        assertTrue(view.willCloseOnBack())
    }

    @Test
    fun closeRunsZeroBrowseRerenders() {
        val view = drawer()
        var renders = 0
        view.onResultsRendered = { renders++ }
        view.open(UiFixtures.apps(12))
        view.searchInput.setText("aur")
        idle()
        val before = renders
        view.close()
        assertEquals("close() re-rendered browse", before, renders)
        assertEquals("", view.currentQuery)
        assertFalse(view.isOpen)
    }
}
