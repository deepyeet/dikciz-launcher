package org.fossify.home.dikciz

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2.3-T1 gesture machine: full state x event table,
 * surface/blocked behaviour, and 2,000 seeded random
 * streams ending in IDLE with DR-1/DR-3 intact.
 */
class DikcizGestureMachineTest {

    private val tuning = GestureTuning(
        holdTimeoutMs = 500,
        touchSlopPx = 24f,
    )

    private fun machine() = DikcizGestureMachine(tuning)

    private fun down(
        atMs: Long = 0,
        surface: InteractionSurface = InteractionSurface.HomeAppTile,
        blocked: BlockedState? = null,
        handle: WidgetResizeHandle? = null,
        zone: Boolean = false,
    ) = GestureEvent.Down(
        atMs = atMs,
        xPx = 100f,
        yPx = 100f,
        surface = surface,
        blocked = blocked,
        resizeHandle = handle,
        inDeclaredGestureZone = zone,
    )

    /** Drives a fresh machine into [state] on an app tile. */
    private fun machineIn(state: GestureState): DikcizGestureMachine {
        val machine = machine()
        when (state) {
            GestureState.IDLE -> Unit
            GestureState.PRESSED -> machine.onEvent(down())
            GestureState.HELD -> {
                machine.onEvent(down())
                machine.onEvent(GestureEvent.HoldElapsed(500))
            }
            GestureState.DRAGGING -> {
                machine.onEvent(down())
                machine.onEvent(GestureEvent.HoldElapsed(500))
                machine.onEvent(GestureEvent.Move(600, 200f, 100f))
            }
            GestureState.RESIZING -> machine.onEvent(
                down(
                    surface = InteractionSurface.ResizableWidget,
                    handle = WidgetResizeHandle.TopLeft,
                ),
            )
            GestureState.DROPPED -> {
                machine.onEvent(down())
                machine.onEvent(GestureEvent.HoldElapsed(500))
                machine.onEvent(GestureEvent.Move(600, 200f, 100f))
                machine.onEvent(GestureEvent.Up(700, 200f, 100f))
            }
            GestureState.CANCELLED -> {
                machine.onEvent(down())
                machine.onEvent(GestureEvent.Cancel(100))
            }
        }
        assertEquals(state, machine.state)
        return machine
    }

    @Test
    fun everyStateEventPairHasExpectedResult() {
        // Events are timed inside the gesture where one is
        // live: still/far moves and up at +100ms from the
        // last setup step, hold timer at its due time.
        val events: List<Pair<String, GestureEvent>> = listOf(
            "Down" to down(atMs = 1000),
            "MoveStill" to GestureEvent.Move(1000, 104f, 100f),
            "MoveFar" to GestureEvent.Move(1000, 300f, 100f),
            "HoldElapsed" to GestureEvent.HoldElapsed(1000),
            "Up" to GestureEvent.Up(1000, 100f, 100f),
            "Cancel" to GestureEvent.Cancel(1000),
            "SecondFinger" to GestureEvent.SecondFinger(1000),
            "ExternalCancel" to GestureEvent.ExternalCancel(
                1000,
                GestureCancelReason.PageChanged,
            ),
            "ResizeHandleGrabbed" to GestureEvent.ResizeHandleGrabbed(
                1000,
                WidgetResizeHandle.Top,
            ),
            "Reset" to GestureEvent.Reset(1000),
        )
        // PRESSED setup went down at t=0, so its events at
        // t=1000 are past the hold: MoveStill/Up resolve as
        // held. That is the implicit-hold rule, pinned
        // here and in implicitHoldByEventTime below.
        val expected: Map<GestureState, List<GestureState>> = mapOf(
            GestureState.IDLE to listOf(
                GestureState.PRESSED, GestureState.IDLE,
                GestureState.IDLE, GestureState.IDLE,
                GestureState.IDLE, GestureState.CANCELLED,
                GestureState.CANCELLED, GestureState.CANCELLED,
                GestureState.IDLE, GestureState.IDLE,
            ),
            GestureState.PRESSED to listOf(
                GestureState.PRESSED, GestureState.HELD,
                GestureState.DRAGGING, GestureState.HELD,
                GestureState.IDLE, GestureState.CANCELLED,
                GestureState.CANCELLED, GestureState.CANCELLED,
                GestureState.PRESSED, GestureState.IDLE,
            ),
            GestureState.HELD to listOf(
                GestureState.HELD, GestureState.HELD,
                GestureState.DRAGGING, GestureState.HELD,
                GestureState.IDLE, GestureState.CANCELLED,
                GestureState.CANCELLED, GestureState.CANCELLED,
                GestureState.HELD, GestureState.IDLE,
            ),
            GestureState.DRAGGING to listOf(
                GestureState.DRAGGING, GestureState.DRAGGING,
                GestureState.DRAGGING, GestureState.DRAGGING,
                GestureState.DROPPED, GestureState.CANCELLED,
                GestureState.CANCELLED, GestureState.CANCELLED,
                GestureState.DRAGGING, GestureState.IDLE,
            ),
            GestureState.RESIZING to listOf(
                GestureState.RESIZING, GestureState.RESIZING,
                GestureState.RESIZING, GestureState.RESIZING,
                GestureState.IDLE, GestureState.CANCELLED,
                GestureState.CANCELLED, GestureState.CANCELLED,
                GestureState.RESIZING, GestureState.IDLE,
            ),
            GestureState.DROPPED to listOf(
                GestureState.PRESSED, GestureState.DROPPED,
                GestureState.DROPPED, GestureState.DROPPED,
                GestureState.DROPPED, GestureState.CANCELLED,
                GestureState.CANCELLED, GestureState.CANCELLED,
                GestureState.DROPPED, GestureState.IDLE,
            ),
            GestureState.CANCELLED to listOf(
                GestureState.PRESSED, GestureState.CANCELLED,
                GestureState.CANCELLED, GestureState.CANCELLED,
                GestureState.CANCELLED, GestureState.CANCELLED,
                GestureState.CANCELLED, GestureState.CANCELLED,
                GestureState.CANCELLED, GestureState.IDLE,
            ),
        )
        for ((state, outcomes) in expected) {
            events.forEachIndexed { index, (name, event) ->
                val transition = machineIn(state).onEvent(event)
                assertEquals(
                    "$state + $name",
                    outcomes[index],
                    transition.state,
                )
            }
        }
    }

    @Test
    fun cancelFromEveryStateHasNoCommitEffect() {
        val commitEffects = listOf(
            GestureEffect.DropCommitted::class,
            GestureEffect.Tap::class,
            GestureEffect.ShowAppPopup::class,
            GestureEffect.ResizeFinished::class,
        )
        for (state in GestureState.entries) {
            for (event in listOf(
                GestureEvent.Cancel(1000),
                GestureEvent.SecondFinger(1000),
                GestureEvent.ExternalCancel(
                    1000,
                    GestureCancelReason.ScreenOff,
                ),
            )) {
                val transition = machineIn(state).onEvent(event)
                assertEquals(
                    "$state + $event",
                    GestureState.CANCELLED,
                    transition.state,
                )
                transition.effects.forEach { effect ->
                    assertFalse(
                        "$state + $event emitted $effect",
                        effect::class in commitEffects,
                    )
                }
            }
        }
    }

    @Test
    fun holdReleasePerSurface() {
        val expected = mapOf(
            InteractionSurface.HomeAppTile to
                GestureEffect.ShowAppPopup(
                    InteractionSurface.HomeAppTile,
                ),
            InteractionSurface.GroupMember to
                GestureEffect.ShowAppPopup(
                    InteractionSurface.GroupMember,
                ),
            InteractionSurface.DrawerCell to
                GestureEffect.ShowAppPopup(
                    InteractionSurface.DrawerCell,
                ),
            InteractionSurface.DockCell to
                GestureEffect.ShowAppPopup(
                    InteractionSurface.DockCell,
                ),
            InteractionSurface.FrequentCell to
                GestureEffect.ShowAppPopup(
                    InteractionSurface.FrequentCell,
                ),
            InteractionSurface.CategoryTile to
                GestureEffect.ShowAppPopup(
                    InteractionSurface.CategoryTile,
                ),
            InteractionSurface.HtmlAppCell to
                GestureEffect.ShowAppPopup(
                    InteractionSurface.HtmlAppCell,
                ),
            InteractionSurface.PopupShortcut to
                GestureEffect.Tap(InteractionSurface.PopupShortcut),
            InteractionSurface.ResizableWidget to
                GestureEffect.ShowResizeFrame,
            InteractionSurface.EmptyHome to
                GestureEffect.ShowEmptySpaceMenu,
        )
        for ((surface, effect) in expected) {
            val machine = machine()
            machine.onEvent(down(surface = surface))
            val held = machine.onEvent(GestureEvent.HoldElapsed(500))
            assertEquals(
                "$surface held",
                listOf(GestureEffect.Held(surface)),
                held.effects,
            )
            val released = machine.onEvent(
                GestureEvent.Up(600, 100f, 100f),
            )
            assertEquals(GestureState.IDLE, released.state)
            assertEquals("$surface release", listOf(effect), released.effects)
        }
    }

    @Test
    fun tapBeforeHoldAndDriftBeforeHold() {
        val tap = machine()
        tap.onEvent(down())
        val tapResult = tap.onEvent(GestureEvent.Up(499, 100f, 100f))
        assertEquals(GestureState.IDLE, tapResult.state)
        assertEquals(
            listOf(GestureEffect.Tap(InteractionSurface.HomeAppTile)),
            tapResult.effects,
        )

        // Drift past slop before the hold kills tap and hold.
        val drift = machine()
        drift.onEvent(down())
        val driftResult = drift.onEvent(
            GestureEvent.Move(100, 200f, 100f),
        )
        assertEquals(GestureState.CANCELLED, driftResult.state)
        assertEquals(
            listOf(
                GestureEffect.Cancelled(
                    GestureCancelReason.MovedBeforeHold,
                ),
            ),
            driftResult.effects,
        )
        // The late hold timer and release do nothing.
        assertTrue(
            drift.onEvent(GestureEvent.HoldElapsed(500))
                .effects.isEmpty(),
        )
        assertTrue(
            drift.onEvent(GestureEvent.Up(600, 200f, 100f))
                .effects.isEmpty(),
        )
    }

    @Test
    fun implicitHoldByEventTime() {
        // Release exactly at the threshold, timer not yet
        // delivered: held release, not a tap.
        val release = machine()
        release.onEvent(down())
        val released = release.onEvent(
            GestureEvent.Up(500, 100f, 100f),
        )
        assertEquals(
            listOf(
                GestureEffect.Held(InteractionSurface.HomeAppTile),
                GestureEffect.ShowAppPopup(
                    InteractionSurface.HomeAppTile,
                ),
            ),
            released.effects,
        )

        // Move past slop after the threshold, timer not
        // yet delivered: hold, then pickup.
        val drag = machine()
        drag.onEvent(down())
        val dragged = drag.onEvent(GestureEvent.Move(500, 200f, 100f))
        assertEquals(GestureState.DRAGGING, dragged.state)
        assertEquals(
            GestureEffect.DragStarted(InteractionSurface.HomeAppTile),
            dragged.effects[1],
        )

        // An early (stale) hold timer does not arm.
        val early = machine()
        early.onEvent(down())
        val earlyResult = early.onEvent(GestureEvent.HoldElapsed(499))
        assertEquals(GestureState.PRESSED, earlyResult.state)
        assertTrue(earlyResult.effects.isEmpty())
    }

    @Test
    fun blockedHoldsNoticeAndNeverDrag() {
        for (blocked in BlockedState.entries) {
            val machine = machine()
            machine.onEvent(down(blocked = blocked))
            val held = machine.onEvent(GestureEvent.HoldElapsed(500))
            assertEquals(GestureState.HELD, held.state)
            if (blocked == BlockedState.DropSaving) {
                assertTrue(
                    "DropSaving is silent",
                    held.effects.isEmpty(),
                )
            } else {
                assertEquals(
                    listOf(GestureEffect.ShowBlockedNotice(blocked)),
                    held.effects,
                )
            }
            // Move past slop: still held, no pickup, and
            // the notice does not repeat.
            val moved = machine.onEvent(
                GestureEvent.Move(600, 300f, 100f),
            )
            assertEquals(GestureState.HELD, moved.state)
            assertTrue(moved.effects.isEmpty())
            val released = machine.onEvent(
                GestureEvent.Up(700, 300f, 100f),
            )
            assertEquals(GestureState.IDLE, released.state)
            assertTrue(released.effects.isEmpty())
        }
        // A tap still launches while blocked.
        val tap = machine()
        tap.onEvent(down(blocked = BlockedState.PageLocked))
        assertEquals(
            listOf(GestureEffect.Tap(InteractionSurface.HomeAppTile)),
            tap.onEvent(GestureEvent.Up(100, 100f, 100f)).effects,
        )
    }

    @Test
    fun gestureZoneOwnsTheGesture() {
        val machine = machine()
        val result = machine.onEvent(down(zone = true))
        assertEquals(GestureState.CANCELLED, result.state)
        assertEquals(
            listOf(GestureEffect.DeferredToGestureZone),
            result.effects,
        )
    }

    @Test
    fun resizePaths() {
        // Handle grab on an open frame.
        val direct = machine()
        val started = direct.onEvent(
            down(
                surface = InteractionSurface.ResizableWidget,
                handle = WidgetResizeHandle.BottomRight,
            ),
        )
        assertEquals(GestureState.RESIZING, started.state)
        assertEquals(
            listOf(
                GestureEffect.ResizeStarted(
                    WidgetResizeHandle.BottomRight,
                ),
            ),
            started.effects,
        )
        val finished = direct.onEvent(
            GestureEvent.Up(100, 150f, 160f),
        )
        assertEquals(GestureState.IDLE, finished.state)
        assertEquals(
            listOf(
                GestureEffect.ResizeFinished(
                    WidgetResizeHandle.BottomRight,
                    150f,
                    160f,
                ),
            ),
            finished.effects,
        )

        // HELD -> RESIZING under the still-down finger.
        val held = machine()
        held.onEvent(
            down(surface = InteractionSurface.ResizableWidget),
        )
        held.onEvent(GestureEvent.HoldElapsed(500))
        val grabbed = held.onEvent(
            GestureEvent.ResizeHandleGrabbed(
                600,
                WidgetResizeHandle.Left,
            ),
        )
        assertEquals(GestureState.RESIZING, grabbed.state)

        // Blocked: a handle touch does not resize.
        val blocked = machine()
        val blockedResult = blocked.onEvent(
            down(
                surface = InteractionSurface.ResizableWidget,
                blocked = BlockedState.WidgetLocked,
                handle = WidgetResizeHandle.Top,
            ),
        )
        assertEquals(GestureState.PRESSED, blockedResult.state)
        val notice = blocked.onEvent(GestureEvent.HoldElapsed(500))
        assertEquals(
            listOf(
                GestureEffect.ShowBlockedNotice(
                    BlockedState.WidgetLocked,
                ),
            ),
            notice.effects,
        )

        // Widget hold + move drags at once (no frame first).
        val widgetDrag = machine()
        widgetDrag.onEvent(
            down(surface = InteractionSurface.ResizableWidget),
        )
        widgetDrag.onEvent(GestureEvent.HoldElapsed(500))
        assertEquals(
            GestureState.DRAGGING,
            widgetDrag.onEvent(
                GestureEvent.Move(600, 200f, 100f),
            ).state,
        )
    }

    @Test
    fun emptyHomeHoldMoveCancels() {
        val machine = machine()
        machine.onEvent(down(surface = InteractionSurface.EmptyHome))
        machine.onEvent(GestureEvent.HoldElapsed(500))
        val result = machine.onEvent(
            GestureEvent.Move(600, 300f, 100f),
        )
        assertEquals(GestureState.CANCELLED, result.state)
        assertEquals(
            listOf(
                GestureEffect.Cancelled(
                    GestureCancelReason.EmptyHomeSwipe,
                ),
            ),
            result.effects,
        )
    }

    @Test
    fun secondDownWhileTrackingIsIgnored() {
        val machine = machineIn(GestureState.DRAGGING)
        val result = machine.onEvent(down(atMs = 1000))
        assertEquals(GestureState.DRAGGING, result.state)
        assertTrue(result.effects.isEmpty())
    }

    @Test
    fun twoThousandSeededStreamsEndIdle() {
        for (seed in 1..2000) {
            val random = Random(seed)
            val machine = machine()
            var atMs = 0L
            var dragActive = false
            repeat(40) {
                atMs += random.nextLong(0, 700)
                val event: GestureEvent = when (random.nextInt(10)) {
                    0 -> down(
                        atMs = atMs,
                        surface = InteractionSurface.entries[
                            random.nextInt(
                                InteractionSurface.entries.size,
                            ),
                        ],
                        blocked = if (random.nextBoolean()) {
                            null
                        } else {
                            BlockedState.entries[
                                random.nextInt(
                                    BlockedState.entries.size,
                                ),
                            ]
                        },
                        handle = if (random.nextBoolean()) {
                            null
                        } else {
                            WidgetResizeHandle.entries[
                                random.nextInt(
                                    WidgetResizeHandle.entries.size,
                                ),
                            ]
                        },
                        zone = random.nextInt(8) == 0,
                    )
                    1, 2, 3 -> GestureEvent.Move(
                        atMs,
                        random.nextFloat() * 400f,
                        random.nextFloat() * 400f,
                    )
                    4 -> GestureEvent.HoldElapsed(atMs)
                    5 -> GestureEvent.Up(
                        atMs,
                        random.nextFloat() * 400f,
                        random.nextFloat() * 400f,
                    )
                    6 -> GestureEvent.Cancel(atMs)
                    7 -> GestureEvent.SecondFinger(atMs)
                    8 -> GestureEvent.ExternalCancel(
                        atMs,
                        GestureCancelReason.entries[
                            random.nextInt(
                                GestureCancelReason.entries.size,
                            ),
                        ],
                    )
                    else -> if (random.nextBoolean()) {
                        GestureEvent.ResizeHandleGrabbed(
                            atMs,
                            WidgetResizeHandle.Top,
                        )
                    } else {
                        GestureEvent.Reset(atMs)
                    }
                }
                val before = machine.state
                val transition = machine.onEvent(event)
                for (effect in transition.effects) {
                    when (effect) {
                        is GestureEffect.DragStarted -> {
                            // HELD, or PRESSED whose hold
                            // elapsed implicitly on this move.
                            assertTrue(
                                "seed $seed drag from $before",
                                before == GestureState.HELD ||
                                    before == GestureState.PRESSED,
                            )
                            assertFalse(
                                "seed $seed second drag (DR-3)",
                                dragActive,
                            )
                            dragActive = true
                        }
                        is GestureEffect.DropCommitted -> {
                            assertEquals(
                                "seed $seed commit from $before",
                                GestureState.DRAGGING,
                                before,
                            )
                            assertTrue(event is GestureEvent.Up)
                            dragActive = false
                        }
                        is GestureEffect.Cancelled ->
                            dragActive = false
                        else -> Unit
                    }
                }
                if (event is GestureEvent.Reset) {
                    dragActive = false
                    assertEquals(GestureState.IDLE, transition.state)
                }
                if (event is GestureEvent.Cancel ||
                    event is GestureEvent.SecondFinger ||
                    event is GestureEvent.ExternalCancel
                ) {
                    assertEquals(
                        "seed $seed cancel ends cancelled (DR-1)",
                        GestureState.CANCELLED,
                        transition.state,
                    )
                    assertFalse(
                        "seed $seed cancel committed",
                        transition.effects.any {
                            it is GestureEffect.DropCommitted
                        },
                    )
                }
            }
            // Every stream can be brought back to IDLE.
            machine.onEvent(GestureEvent.Cancel(atMs + 1))
            val end = machine.onEvent(GestureEvent.Reset(atMs + 2))
            assertEquals("seed $seed ends IDLE", GestureState.IDLE, end.state)
        }
    }
}
