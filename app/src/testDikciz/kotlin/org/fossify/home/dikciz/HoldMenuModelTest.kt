package org.fossify.home.dikciz

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** PL-2.1 other-menu table + PL-2.2 touch table. */
class HoldMenuModelTest {
    private fun actions(
        model: HoldMenuModel,
    ): Pair<List<HoldMenuAction>, List<HoldMenuAction>> =
        model.firstPage.map { it.action } to
            model.secondPage.map { it.action }

    @Test
    fun folderTable() {
        assertEquals(
            listOf(
                HoldMenuAction.Open,
                HoldMenuAction.Rename,
                HoldMenuAction.AddApps,
                HoldMenuAction.MoreActions,
            ) to listOf(
                HoldMenuAction.Resize,
                HoldMenuAction.SortByUse,
                HoldMenuAction.TakeAllOut,
                HoldMenuAction.Remove,
            ),
            actions(HoldMenuBuilder.build(HoldMenuKind.Folder, "F")),
        )
    }

    @Test
    fun categoryTable() {
        assertEquals(
            listOf(
                HoldMenuAction.Open,
                HoldMenuAction.Rename,
                HoldMenuAction.AddApps,
                HoldMenuAction.MoreActions,
            ) to listOf(
                HoldMenuAction.MoveUp,
                HoldMenuAction.MoveDown,
                HoldMenuAction.DeleteCategory,
            ),
            actions(
                HoldMenuBuilder.build(HoldMenuKind.Category, "C"),
            ),
        )
        val ends = HoldMenuBuilder.build(
            HoldMenuKind.Category,
            "C",
            canMoveUp = false,
            canMoveDown = false,
        )
        assertFalse(ends.secondPage[0].enabled)
        assertFalse(ends.secondPage[1].enabled)
    }

    @Test
    fun widgetShortcutChromeFreeSpaceTables() {
        assertEquals(
            listOf(
                HoldMenuAction.Configure,
                HoldMenuAction.Style,
                HoldMenuAction.Lock,
                HoldMenuAction.Remove,
                HoldMenuAction.AppInfo,
            ),
            HoldMenuBuilder.build(
                HoldMenuKind.Widget,
                "W",
                canConfigure = true,
            ).firstPage.map { it.action },
        )
        assertEquals(
            HoldMenuAction.Unlock,
            HoldMenuBuilder.build(
                HoldMenuKind.Widget,
                "W",
                widgetLocked = true,
            ).firstPage[1].action,
        )
        assertEquals(
            listOf(
                HoldMenuAction.Remove,
                HoldMenuAction.EditName,
                HoldMenuAction.AppMenu,
            ),
            HoldMenuBuilder.build(
                HoldMenuKind.ShortcutTile,
                "S",
            ).firstPage.map { it.action },
        )
        assertEquals(
            listOf(
                HoldMenuAction.Change,
                HoldMenuAction.Remove,
                HoldMenuAction.AddButton,
            ),
            HoldMenuBuilder.build(
                HoldMenuKind.ChromeButton,
                "B",
            ).firstPage.map { it.action },
        )
        assertEquals(
            listOf(
                HoldMenuAction.AddWidget,
                HoldMenuAction.Wallpaper,
                HoldMenuAction.Pages,
                HoldMenuAction.HomeSettings,
            ),
            HoldMenuBuilder.build(
                HoldMenuKind.FreeSpace,
                "Home",
            ).firstPage.map { it.action },
        )
    }

    @Test
    fun lockedPageReplacesLayoutRowsEverywhere() {
        for (kind in HoldMenuKind.entries) {
            val model = HoldMenuBuilder.build(
                kind,
                "T",
                pageLocked = true,
                canConfigure = true,
            )
            val all = model.firstPage + model.secondPage
            assertFalse(
                kind.name,
                all.any {
                    it.action in listOf(
                        HoldMenuAction.Remove,
                        HoldMenuAction.AddApps,
                        HoldMenuAction.TakeAllOut,
                        HoldMenuAction.DeleteCategory,
                        HoldMenuAction.AddWidget,
                    ) && it.enabled
                },
            )
            assertTrue(
                kind.name,
                all.any { it.action == HoldMenuAction.UnlockPage },
            )
        }
    }

    @Test
    fun holdOpensMenuWhileFingerDownLiftKeepsIt() {
        val machine = HoldGestureMachine()
        assertEquals(
            HoldGestureMachine.Effect.None,
            machine.on(HoldGestureMachine.Event.Down),
        )
        assertEquals(
            HoldGestureMachine.Effect.ShowMenu,
            machine.on(HoldGestureMachine.Event.HoldTimeout),
        )
        assertTrue(machine.menuOpen)
        assertEquals(
            HoldGestureMachine.Effect.KeepMenu,
            machine.on(HoldGestureMachine.Event.Up),
        )
        assertEquals(
            HoldGestureMachine.State.Idle,
            machine.state,
        )
    }

    @Test
    fun holdThenMoveClosesMenuAndDrags() {
        val machine = HoldGestureMachine()
        machine.on(HoldGestureMachine.Event.Down)
        machine.on(HoldGestureMachine.Event.HoldTimeout)
        assertEquals(
            HoldGestureMachine.Effect.BeginDrag,
            machine.on(HoldGestureMachine.Event.MoveBeyondSlop),
        )
        assertTrue(machine.dragging)
        assertFalse(machine.menuOpen)
        assertEquals(
            HoldGestureMachine.Effect.FinishDrag,
            machine.on(HoldGestureMachine.Event.Up),
        )
    }

    @Test
    fun driftBeforeHoldIsNotTapOrMenu() {
        val machine = HoldGestureMachine()
        machine.on(HoldGestureMachine.Event.Down)
        machine.on(HoldGestureMachine.Event.MoveBeyondSlop)
        assertEquals(
            HoldGestureMachine.Effect.None,
            machine.on(HoldGestureMachine.Event.HoldTimeout),
        )
        assertEquals(
            HoldGestureMachine.Effect.None,
            machine.on(HoldGestureMachine.Event.Up),
        )
    }

    @Test
    fun secondFingerAndCancelEndWithoutDrag() {
        for (event in listOf(
            HoldGestureMachine.Event.PointerDown,
            HoldGestureMachine.Event.Cancel,
        )) {
            val held = HoldGestureMachine()
            held.on(HoldGestureMachine.Event.Down)
            held.on(HoldGestureMachine.Event.HoldTimeout)
            assertEquals(
                HoldGestureMachine.Effect.CloseMenu,
                held.on(event),
            )
            val dragging = HoldGestureMachine()
            dragging.on(HoldGestureMachine.Event.Down)
            dragging.on(HoldGestureMachine.Event.HoldTimeout)
            dragging.on(HoldGestureMachine.Event.MoveBeyondSlop)
            assertEquals(
                HoldGestureMachine.Effect.CancelDrag,
                dragging.on(event),
            )
        }
    }

    @Test
    fun thousandRandomSequencesNeverDragWithMenuOpen() {
        val random = Random(20261225)
        repeat(1000) {
            val machine = HoldGestureMachine()
            var menuShown = false
            repeat(24) {
                val event = HoldGestureMachine.Event.entries
                    .random(random)
                val effect = machine.on(event)
                if (effect == HoldGestureMachine.Effect.ShowMenu) {
                    menuShown = true
                }
                assertFalse(machine.menuOpen && machine.dragging)
                if (machine.dragging) {
                    assertTrue(menuShown)
                }
            }
            // Any sequence settles: cancel then up is Idle,
            // with no open drag left for the next tap.
            machine.on(HoldGestureMachine.Event.Cancel)
            machine.on(HoldGestureMachine.Event.Up)
            assertEquals(
                HoldGestureMachine.State.Idle,
                machine.state,
            )
            assertFalse(machine.dragging)
        }
    }
}
