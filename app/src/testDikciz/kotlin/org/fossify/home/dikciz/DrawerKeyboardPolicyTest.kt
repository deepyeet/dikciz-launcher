package org.fossify.home.dikciz

import org.fossify.home.dikciz.drawer.DrawerBackMode
import org.fossify.home.dikciz.drawer.DrawerDragOwner
import org.fossify.home.dikciz.drawer.DrawerDragPolicy
import org.fossify.home.dikciz.drawer.DrawerKeyboardAction
import org.fossify.home.dikciz.drawer.DrawerKeyboardPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

/** D29-4: keyboard-on-open table (plan 4.5) and drag ownership. */
class DrawerKeyboardPolicyTest {
    private fun action(
        openKeyboard: Boolean = true,
        explicitSearch: Boolean = false,
        openedByOwner: Boolean = true,
        windowHeightDp: Int = 800,
        touchExploration: Boolean = false,
        hardwareKeyboard: Boolean = false,
    ) = DrawerKeyboardPolicy.onArrived(
        openKeyboard = openKeyboard,
        explicitSearch = explicitSearch,
        openedByOwner = openedByOwner,
        windowHeightDp = windowHeightDp,
        touchExploration = touchExploration,
        hardwareKeyboard = hardwareKeyboard,
    )

    @Test
    fun `owner opening in portrait raises when the setting is on`() {
        assertEquals(DrawerKeyboardAction.Raise, action())
        assertEquals(
            DrawerKeyboardAction.None,
            action(openKeyboard = false),
        )
    }

    @Test
    fun `automation opening never raises unless search was asked for`() {
        assertEquals(
            DrawerKeyboardAction.None,
            action(openedByOwner = false),
        )
        assertEquals(
            DrawerKeyboardAction.Raise,
            action(openedByOwner = false, explicitSearch = true),
        )
        // Explicit search raises even with the setting off.
        assertEquals(
            DrawerKeyboardAction.Raise,
            action(openKeyboard = false, explicitSearch = true),
        )
    }

    @Test
    fun `actor-less automation tap is not an owner opening`() {
        // Accessibility automation taps arrive with no actor
        // context; DrawerHost feeds the armed click
        // suppression through the launch-origin classifier,
        // so such an opening must not raise the keyboard.
        val openedByOwner =
            DikcizLaunchOriginClassifier.launchOrigin(
                actorKind = null,
                clickSuppressed = true,
            ) == LaunchOrigin.OWNER
        assertEquals(
            DrawerKeyboardAction.None,
            action(openedByOwner = openedByOwner),
        )
        val ownerTap =
            DikcizLaunchOriginClassifier.launchOrigin(
                actorKind = null,
                clickSuppressed = false,
            ) == LaunchOrigin.OWNER
        assertEquals(
            DrawerKeyboardAction.Raise,
            action(openedByOwner = ownerTap),
        )
    }

    @Test
    fun `short window and touch exploration focus without raising`() {
        assertEquals(
            DrawerKeyboardAction.FocusOnly,
            action(windowHeightDp = 479),
        )
        assertEquals(
            DrawerKeyboardAction.Raise,
            action(windowHeightDp = 480),
        )
        assertEquals(
            DrawerKeyboardAction.FocusOnly,
            action(touchExploration = true),
        )
        // An explicit search request still raises in both rows.
        assertEquals(
            DrawerKeyboardAction.Raise,
            action(windowHeightDp = 400, explicitSearch = true),
        )
        assertEquals(
            DrawerKeyboardAction.Raise,
            action(touchExploration = true, explicitSearch = true),
        )
    }

    @Test
    fun `hardware keyboard focuses and never raises the soft keyboard`() {
        assertEquals(
            DrawerKeyboardAction.FocusOnly,
            action(hardwareKeyboard = true),
        )
        assertEquals(
            DrawerKeyboardAction.FocusOnly,
            action(hardwareKeyboard = true, explicitSearch = true),
        )
        assertEquals(
            DrawerKeyboardAction.None,
            action(hardwareKeyboard = true, openKeyboard = false),
        )
    }

    @Test
    fun `drag starting with the keyboard up belongs to the keyboard`() {
        // Layered mode: even at the list top.
        assertEquals(
            DrawerDragOwner.Keyboard,
            DrawerDragPolicy.owner(
                imeVisibleAtDown = true,
                listAtTopAtDown = true,
                deltaY = 40f,
                touchSlop = 16,
                mode = DrawerBackMode.Layered,
            ),
        )
        assertEquals(
            DrawerDragOwner.Keyboard,
            DrawerDragPolicy.owner(
                imeVisibleAtDown = true,
                listAtTopAtDown = false,
                deltaY = 40f,
                touchSlop = 16,
                mode = DrawerBackMode.Layered,
            ),
        )
    }

    @Test
    fun `one-press swipe closes at top and layers in sub-views`() {
        fun owner(
            ime: Boolean,
            top: Boolean,
            category: Boolean = false,
            filter: Boolean = false,
            scrub: Boolean = false,
        ) = DrawerDragPolicy.owner(
            imeVisibleAtDown = ime,
            listAtTopAtDown = top,
            deltaY = 40f,
            touchSlop = 16,
            mode = DrawerBackMode.OnePress,
            hasOpenedCategoryItem = category,
            hasActiveFilter = filter,
            gestureFilterOpen = scrub,
        )
        // Top level: closes all, keyboard up or not.
        assertEquals(DrawerDragOwner.Dismiss, owner(ime = true, top = true))
        assertEquals(DrawerDragOwner.Dismiss, owner(ime = false, top = true))
        assertEquals(DrawerDragOwner.List, owner(ime = true, top = false))
        // Category/filter: keyboard steals, then one layer step.
        assertEquals(
            DrawerDragOwner.Keyboard,
            owner(ime = true, top = true, category = true),
        )
        assertEquals(
            DrawerDragOwner.LayerStep,
            owner(ime = false, top = true, category = true),
        )
        assertEquals(
            DrawerDragOwner.Keyboard,
            owner(ime = true, top = false, filter = true),
        )
        assertEquals(
            DrawerDragOwner.LayerStep,
            owner(ime = false, top = true, filter = true),
        )
        assertEquals(
            DrawerDragOwner.List,
            owner(ime = false, top = false, filter = true),
        )
        // Scrub cancels first, like Back, even with keyboard up.
        assertEquals(
            DrawerDragOwner.LayerStep,
            owner(ime = true, top = true, scrub = true),
        )
    }

    @Test
    fun `drag without the keyboard dismisses at the top and scrolls elsewhere`() {
        assertEquals(
            DrawerDragOwner.Dismiss,
            DrawerDragPolicy.owner(false, true, 40f, 16),
        )
        assertEquals(
            DrawerDragOwner.List,
            DrawerDragPolicy.owner(false, false, 40f, 16),
        )
        assertNull(DrawerDragPolicy.owner(true, true, 16f, 16))
        assertNull(DrawerDragPolicy.owner(false, true, -40f, 16))
    }

    @Test
    fun `fresh starter opens the keyboard by default`() {
        val starter = DikcizStarter.applyFreshStarter(
            HomeConfiguration(
                version = 1,
                limits = DikcizLimits(
                    maxConfigBytes = 1_000_000,
                    maxComponentCharacters = 512,
                    maxHtmlWidgetDocumentBytes = 262_144,
                    maxHtmlWidgetsPerPage = 8,
                    maxIdentifierCharacters = 64,
                    maxPages = 16,
                    maxTextCharacters = 4096,
                    maxTitleCharacters = 128,
                    maxWidgetsPerPage = 64,
                ),
                logging = DikcizLoggingConfiguration(
                    DikcizLogLevel.Info, 7, 16 * 1024 * 1024,
                ),
                rootNamespaces = JSONObject(),
                launcherNamespaces = JSONObject(),
                pages = listOf(
                    HomePage(
                        "home", "Home", PagePosition(0, 0), emptyList(),
                    ),
                ),
                homePageID = "home",
                selectedPageID = "home",
            ),
        )
        assertTrue(starter.drawer.openKeyboard)
    }
}
