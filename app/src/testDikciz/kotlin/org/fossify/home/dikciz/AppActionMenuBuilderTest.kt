package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppActionMenuBuilderTest {
    private fun request(
        surface: AppSurface = AppSurface.DRAWER_ROW,
        isPageLocked: Boolean = false,
        isSafeMode: Boolean = false,
        isSystemApp: Boolean = false,
        canUninstall: Boolean = true,
        shortcuts: List<AppShortcutItem> = emptyList(),
        flags: AppFrecencyFlags = AppFrecencyFlags(),
        why: String? = null,
    ) = AppActionRequest(
        target = AppTargetKey.parse("com.example.app/.Main")!!,
        label = "Example",
        surface = surface,
        isPageLocked = isPageLocked,
        isSafeMode = isSafeMode,
        isSystemApp = isSystemApp,
        canUninstall = canUninstall,
        shortcuts = shortcuts,
        frecencyWhyText = why,
        frecencyFlags = flags,
    )

    private fun shortcut(
        id: String,
        rank: Int,
        manifest: Boolean = false,
        pinned: Boolean = false,
    ) = AppShortcutItem(
        id, id, null, "com.example.app", 0L, rank, manifest, pinned,
    )

    @Test
    fun everySurfaceGetsPopupWithoutLaunchRow() {
        for (surface in AppSurface.entries) {
            val popup = AppActionMenuBuilder.buildPopup(request(surface))
            val actions = popup.quickActions.map { it.action }
            assertTrue(surface.name, AppQuickAction.APP_INFO in actions)
            assertTrue(surface.name, AppQuickAction.HOME_TOGGLE in actions)
            assertTrue(surface.name, AppQuickAction.MORE in actions)
            // No redundant "Launch app" row anywhere in the model.
            assertFalse(
                AppMenuSemanticIds.ALL.any { it.contains("launch") },
            )
        }
    }

    @Test
    fun homeToggleIsRemoveOnHomeAndAddElsewhere() {
        for (surface in AppSurface.entries) {
            val toggle = AppActionMenuBuilder.buildPopup(request(surface))
                .quickActions.first { it.action == AppQuickAction.HOME_TOGGLE }
            val expectRemove = surface == AppSurface.HOME_TILE ||
                surface == AppSurface.GROUP_MEMBER
            assertEquals(surface.name, expectRemove, toggle.isRemove)
        }
    }

    @Test
    fun systemAppHidesUninstall() {
        val popup = AppActionMenuBuilder.buildPopup(
            request(isSystemApp = true),
        )
        assertFalse(
            popup.quickActions.any { it.action == AppQuickAction.UNINSTALL },
        )
        val noUninstall = AppActionMenuBuilder.buildPopup(
            request(canUninstall = false),
        )
        assertFalse(
            noUninstall.quickActions.any {
                it.action == AppQuickAction.UNINSTALL
            },
        )
    }

    @Test
    fun lockedAndSafeModeDisableEditingActions() {
        val lockedRemove = AppActionMenuBuilder.buildPopup(
            request(AppSurface.HOME_TILE, isPageLocked = true),
        )
        assertFalse(
            lockedRemove.quickActions
                .first { it.action == AppQuickAction.HOME_TOGGLE }.enabled,
        )
        assertFalse(lockedRemove.shortcutPinEnabled)
        // Add to Home survives page lock, not safe mode.
        val lockedAdd = AppActionMenuBuilder.buildPopup(
            request(AppSurface.DRAWER_ROW, isPageLocked = true),
        )
        assertTrue(
            lockedAdd.quickActions
                .first { it.action == AppQuickAction.HOME_TOGGLE }.enabled,
        )
        val safeAdd = AppActionMenuBuilder.buildPopup(
            request(AppSurface.DRAWER_ROW, isSafeMode = true),
        )
        assertFalse(
            safeAdd.quickActions
                .first { it.action == AppQuickAction.HOME_TOGGLE }.enabled,
        )
        assertFalse(safeAdd.shortcutPinEnabled)
    }

    @Test
    fun shortcutsDedupSortAndCapAtFour() {
        val popup = AppActionMenuBuilder.buildPopup(
            request(
                shortcuts = listOf(
                    shortcut("dyn2", 2),
                    shortcut("dyn1", 1),
                    shortcut("man1", 5, manifest = true),
                    shortcut("manpin", 9, manifest = true, pinned = true),
                    shortcut("dyn1", 0),
                    shortcut("dyn3", 3),
                ),
            ),
        )
        assertEquals(
            listOf("manpin", "man1", "dyn1", "dyn2"),
            popup.shortcuts.map { it.id },
        )
    }

    @Test
    fun contextualChipsAreSurfaceSpecific() {
        assertEquals(
            AppQuickAction.CATEGORY_MOVE,
            AppActionMenuBuilder.buildPopup(
                request(AppSurface.CATEGORIES_TILE),
            ).contextualChip?.action,
        )
        assertEquals(
            AppQuickAction.MOVE_TO_PAGE,
            AppActionMenuBuilder.buildPopup(
                request(AppSurface.GROUP_MEMBER),
            ).contextualChip?.action,
        )
        assertNull(
            AppActionMenuBuilder.buildPopup(
                request(AppSurface.DRAWER_ROW),
            ).contextualChip,
        )
    }

    @Test
    fun moreSheetRowsReflectFlagsAndConditionals() {
        val more = AppActionMenuBuilder.buildMore(
            request(
                AppSurface.HOME_TILE,
                flags = AppFrecencyFlags(
                    isPinned = true, canForceStop = true,
                ),
                why = "  Often used  ",
            ),
        )
        assertEquals("Often used", more.whyText)
        assertTrue(
            more.actions.first { it.action == AppMoreAction.PIN }.isActive,
        )
        assertTrue(more.actions.any { it.action == AppMoreAction.EDIT })
        val forceStop = more.actions
            .first { it.action == AppMoreAction.FORCE_STOP }
        assertTrue(forceStop.destructive)
        // Drawer rows get no Edit and no Force stop without backend.
        val drawer = AppActionMenuBuilder.buildMore(request())
        assertFalse(drawer.actions.any { it.action == AppMoreAction.EDIT })
        assertFalse(
            drawer.actions.any { it.action == AppMoreAction.FORCE_STOP },
        )
        assertNull(drawer.whyText)
    }

    @Test
    fun popupModelCarriesLockedSafeWorkNotice() {
        // A-14: the view renders/announces why editing is
        // disabled; the model must carry the state.
        val locked = AppActionMenuBuilder.buildPopup(
            request(isPageLocked = true),
        )
        assertTrue(locked.isPageLocked)
        assertFalse(locked.isSafeMode)
        assertFalse(locked.isWorkProfile)
        val workSafe = AppActionMenuBuilder.buildPopup(
            request(isSafeMode = true).copy(
                target = AppTargetKey.parse(
                    "com.example.app/.Main#u10",
                )!!,
            ),
        )
        assertTrue(workSafe.isSafeMode)
        assertTrue(workSafe.isWorkProfile)
    }

    @Test
    fun semanticIdsAreStableAndComplete() {
        assertEquals("app_menu:popup", AppMenuSemanticIds.POPUP)
        assertEquals("app_menu:shortcut:3:pin", AppMenuSemanticIds.shortcutPin(3))
        assertEquals(
            "app_menu:more:force_stop",
            AppMenuSemanticIds.more(AppMoreAction.FORCE_STOP),
        )
        assertEquals(
            AppMenuSemanticIds.ALL.size,
            AppMenuSemanticIds.ALL.toSet().size,
        )
    }
}
