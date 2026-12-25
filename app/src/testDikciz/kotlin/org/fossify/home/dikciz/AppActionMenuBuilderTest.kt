package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PL-2.1: plan 1.8 table, cell by cell. */
class AppActionMenuBuilderTest {
    private fun request(
        surface: AppSurface = AppSurface.DRAWER_ROW,
        isPageLocked: Boolean = false,
        isWidgetLocked: Boolean = false,
        isSafeMode: Boolean = false,
        isSystemApp: Boolean = false,
        isUpdatedSystemApp: Boolean = false,
        canUninstall: Boolean = true,
        isSelf: Boolean = false,
        shortcuts: List<AppShortcutItem> = emptyList(),
        flags: AppFrecencyFlags = AppFrecencyFlags(),
        why: String? = null,
        work: Boolean = false,
    ) = AppActionRequest(
        target = AppTargetKey.parse(
            if (work) {
                "com.example.app/.Main#u10"
            } else {
                "com.example.app/.Main"
            },
        )!!,
        label = "Example",
        surface = surface,
        isPageLocked = isPageLocked,
        isWidgetLocked = isWidgetLocked,
        isSafeMode = isSafeMode,
        isSystemApp = isSystemApp,
        isUpdatedSystemApp = isUpdatedSystemApp,
        canUninstall = canUninstall,
        isSelf = isSelf,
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

    private fun quick(
        request: AppActionRequest,
    ): List<AppQuickAction> =
        AppActionMenuBuilder.buildPopup(request)
            .quickActions.map { it.action }

    @Test
    fun appOnHomeFirstPage() {
        assertEquals(
            listOf(
                AppQuickAction.HOME_TOGGLE,
                AppQuickAction.EDIT_NAME,
                AppQuickAction.UNINSTALL,
                AppQuickAction.MORE,
            ),
            quick(request(AppSurface.HOME_TILE)),
        )
        val popup = AppActionMenuBuilder.buildPopup(
            request(AppSurface.HOME_TILE),
        )
        assertTrue(popup.quickActions.first().isRemove)
        assertTrue(popup.headerInfoEnabled)
    }

    @Test
    fun appElsewhereFirstPageAddsToHome() {
        for (surface in AppSurface.entries) {
            if (surface == AppSurface.HOME_TILE ||
                surface == AppSurface.GROUP_MEMBER
            ) {
                continue
            }
            val popup = AppActionMenuBuilder.buildPopup(
                request(surface),
            )
            assertFalse(
                surface.name,
                popup.quickActions
                    .first { it.action == AppQuickAction.HOME_TOGGLE }
                    .isRemove,
            )
            assertTrue(surface.name, popup.headerInfoEnabled)
            assertFalse(
                AppMenuSemanticIds.ALL.any { it.contains("launch") },
            )
        }
    }

    @Test
    fun secondPageOrderAndForceStopAlwaysPresent() {
        val more = AppActionMenuBuilder.buildMore(
            request(AppSurface.HOME_TILE, why = "  Often used  "),
        )
        assertEquals("Often used", more.whyText)
        assertEquals(
            listOf(
                AppMoreAction.PIN,
                AppMoreAction.DEMOTE,
                AppMoreAction.DONT_LEARN,
                AppMoreAction.ADD_CATEGORY,
                AppMoreAction.ADD_FOLDER,
                AppMoreAction.HIDE,
                AppMoreAction.ARCHIVE,
                AppMoreAction.NOTIFICATIONS,
                AppMoreAction.WIDGETS,
                AppMoreAction.STORE,
                AppMoreAction.PROJECT_TRAY,
                AppMoreAction.EDIT,
                AppMoreAction.FORCE_STOP,
            ),
            more.actions.map { it.action },
        )
        // No backend: still present, opens App info, says so.
        val forceStop = more.actions.last()
        assertTrue(forceStop.enabled)
        assertTrue(forceStop.destructive)
        assertEquals(
            AppMenuNotice.ForceStopInAppInfo,
            forceStop.notice,
        )
        val direct = AppActionMenuBuilder.buildMore(
            request(flags = AppFrecencyFlags(canForceStop = true)),
        ).actions.last()
        assertNull(direct.notice)
    }

    @Test
    fun systemAppDisableAndUpdatedSystemUninstallUpdates() {
        assertEquals(
            AppQuickAction.DISABLE,
            quick(request(isSystemApp = true))[2],
        )
        val disable = AppActionMenuBuilder.buildPopup(
            request(isSystemApp = true),
        ).quickActions[2]
        assertEquals(AppMenuNotice.DisableInAppInfo, disable.notice)
        assertEquals(
            AppQuickAction.UNINSTALL_UPDATES,
            quick(
                request(
                    isSystemApp = true,
                    isUpdatedSystemApp = true,
                ),
            )[2],
        )
        // Cannot uninstall and not system: row stays, disabled
        // with the reason (nothing missing silently).
        val blocked = AppActionMenuBuilder.buildPopup(
            request(canUninstall = false),
        ).quickActions[2]
        assertEquals(AppQuickAction.UNINSTALL, blocked.action)
        assertFalse(blocked.enabled)
        assertEquals(AppMenuNotice.CannotUninstall, blocked.notice)
    }

    @Test
    fun selfGetsAddAndSettingsOnly() {
        assertEquals(
            listOf(
                AppQuickAction.HOME_TOGGLE,
                AppQuickAction.SETTINGS,
            ),
            quick(request(isSelf = true)),
        )
        assertTrue(
            AppActionMenuBuilder.buildMore(request(isSelf = true))
                .actions.isEmpty(),
        )
        assertTrue(
            AppActionMenuBuilder.buildPopup(
                request(
                    isSelf = true,
                    shortcuts = listOf(shortcut("a", 0)),
                ),
            ).shortcuts.isEmpty(),
        )
    }

    @Test
    fun lockedPageReplacesLayoutRowWithUnlock() {
        for (surface in AppSurface.entries) {
            val popup = AppActionMenuBuilder.buildPopup(
                request(surface, isPageLocked = true),
            )
            assertEquals(
                surface.name,
                AppQuickAction.UNLOCK_PAGE,
                popup.quickActions.first().action,
            )
            assertFalse(popup.shortcutPinEnabled)
            assertTrue(popup.isPageLocked)
        }
        // Safe mode has no unlock: the row stays, disabled.
        val safe = AppActionMenuBuilder.buildPopup(
            request(isSafeMode = true),
        )
        val toggle = safe.quickActions.first()
        assertEquals(AppQuickAction.HOME_TOGGLE, toggle.action)
        assertFalse(toggle.enabled)
        assertEquals(AppMenuNotice.SafeMode, toggle.notice)
        assertFalse(safe.shortcutPinEnabled)
    }

    @Test
    fun workCopyRowsCarryWorkOnlyNotice() {
        val popup = AppActionMenuBuilder.buildPopup(
            request(work = true),
        )
        assertTrue(popup.isWorkProfile)
        val more = AppActionMenuBuilder.buildMore(request(work = true))
        for (action in listOf(
            AppMoreAction.PIN,
            AppMoreAction.DEMOTE,
            AppMoreAction.DONT_LEARN,
            AppMoreAction.HIDE,
            AppMoreAction.ARCHIVE,
        )) {
            assertEquals(
                action.name,
                AppMenuNotice.WorkCopyOnly,
                more.actions.first { it.action == action }.notice,
            )
        }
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
    fun visibleShortcutsFitSixtyPercentAtLeastTwo() {
        // Pixel-class height: all four fit.
        assertEquals(
            4,
            AppActionMenuBuilder.visibleShortcutCount(915, 4),
        )
        // 360x640: two on page one, rest on page two.
        assertEquals(
            2,
            AppActionMenuBuilder.visibleShortcutCount(640, 4),
        )
        // Small phone still shows two (menu scrolls).
        assertEquals(
            2,
            AppActionMenuBuilder.visibleShortcutCount(568, 4),
        )
        assertEquals(
            1,
            AppActionMenuBuilder.visibleShortcutCount(640, 1),
        )
        assertEquals(
            0,
            AppActionMenuBuilder.visibleShortcutCount(640, 0),
        )
    }

    @Test
    fun contextualRowsMoveToSecondPage() {
        assertTrue(
            AppActionMenuBuilder.buildMore(
                request(AppSurface.CATEGORIES_TILE),
            ).actions.any { it.action == AppMoreAction.CATEGORY_MOVE },
        )
        assertTrue(
            AppActionMenuBuilder.buildMore(
                request(AppSurface.GROUP_MEMBER),
            ).actions.any { it.action == AppMoreAction.MOVE_TO_PAGE },
        )
        assertFalse(
            AppActionMenuBuilder.buildMore(request()).actions.any {
                it.action == AppMoreAction.EDIT
            },
        )
    }

    @Test
    fun scopeMatrixLockedAndSafeKeepFrecencyTogglesEnabled() {
        for (locked in listOf(true, false)) {
            val more = AppActionMenuBuilder.buildMore(
                request(
                    AppSurface.HOME_TILE,
                    isPageLocked = locked,
                    isSafeMode = !locked,
                ),
            )
            for (action in listOf(
                AppMoreAction.PIN,
                AppMoreAction.DEMOTE,
                AppMoreAction.DONT_LEARN,
                AppMoreAction.PROJECT_TRAY,
                AppMoreAction.HIDE,
                AppMoreAction.ARCHIVE,
                AppMoreAction.FORCE_STOP,
            )) {
                assertTrue(
                    "$action locked=$locked",
                    more.actions.first { it.action == action }.enabled,
                )
            }
            assertFalse(
                "EDIT locked=$locked",
                more.actions
                    .first { it.action == AppMoreAction.EDIT }.enabled,
            )
        }
    }

    @Test
    fun widgetLockedPageUnlockedMatrix() {
        // DR-1: widget locked, target page unlocked. Add /
        // Remove / shortcut-pin stay enabled; Edit and the
        // contextual rows (widget-editing axis) disable.
        for (surface in AppSurface.entries) {
            val req = request(surface, isWidgetLocked = true)
            val popup = AppActionMenuBuilder.buildPopup(req)
            assertTrue(
                surface.name,
                popup.quickActions.first().enabled,
            )
            assertTrue(surface.name, popup.shortcutPinEnabled)
            assertFalse(surface.name, popup.isPageLocked)
            AppActionMenuBuilder.buildMore(req).actions
                .filter {
                    it.action in listOf(
                        AppMoreAction.EDIT,
                        AppMoreAction.CATEGORY_MOVE,
                        AppMoreAction.MOVE_TO_PAGE,
                    )
                }
                .forEach { assertFalse(surface.name, it.enabled) }
        }
    }

    @Test
    fun semanticIdsAreStableAndComplete() {
        assertEquals("app_menu:popup", AppMenuSemanticIds.POPUP)
        assertEquals(
            "app_menu:shortcut:3:pin",
            AppMenuSemanticIds.shortcutPin(3),
        )
        assertEquals(
            "app_menu:more:force_stop",
            AppMenuSemanticIds.more(AppMoreAction.FORCE_STOP),
        )
        assertEquals(
            "app_menu:action:category_move",
            AppMenuSemanticIds.more(AppMoreAction.CATEGORY_MOVE),
        )
        assertEquals(
            AppMenuSemanticIds.ALL.size,
            AppMenuSemanticIds.ALL.toSet().size,
        )
    }

    @Test
    fun targetPageLockResolutionExplicitSelectedAndMissing() {
        val pages = listOf("home" to true, "work" to false)
        assertFalse(resolveTargetPageLocked("work", pages, "home"))
        assertTrue(resolveTargetPageLocked("home", pages, "work"))
        assertTrue(resolveTargetPageLocked(null, pages, "home"))
        assertFalse(resolveTargetPageLocked(null, pages, "work"))
        assertTrue(resolveTargetPageLocked(null, emptyList(), null))
        assertTrue(resolveTargetPageLocked("gone", pages, "work"))
        assertTrue(resolveTargetPageLocked(null, pages, null))
    }
}
