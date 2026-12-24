package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * P2.3-T3a: one drag at a time (DR-3). Every owner pair,
 * every cancel reason with every owner, commit gating,
 * stale tickets, and seeded random runs that must never
 * hold two drags and always end empty.
 */
class DikcizDragSessionTest {

    @Test
    fun secondOwnerIsRefusedAndChangesNothing() {
        for (first in DragOwner.entries) {
            for (second in DragOwner.entries) {
                val session = DikcizDragSession()
                var cancels = 0
                val ticket = session.tryBegin(first, "a") { cancels++ }
                assertNotNull("$first begins", ticket)
                val refused = session.tryBegin(second, "b") { cancels += 100 }
                assertNull("$second refused while $first drags", refused)
                assertEquals(first, session.active)
                assertEquals(0, cancels)
                session.end(ticket!!)
                assertNull(session.active)
                // After end, the second owner may begin.
                assertNotNull(session.tryBegin(second, "b") {})
            }
        }
    }

    @Test
    fun cancelAllCallsOnCancelExactlyOnceForEveryReasonAndOwner() {
        for (owner in DragOwner.entries) {
            for (reason in DragCancelReason.entries) {
                val session = DikcizDragSession()
                val seen = mutableListOf<DragCancelReason>()
                assertNotNull(session.tryBegin(owner, "x") { seen += it })
                session.cancelAll(reason)
                assertEquals(listOf(reason), seen)
                assertNull(session.active)
                // A second cancel is a no-op.
                session.cancelAll(reason)
                assertEquals(listOf(reason), seen)
            }
        }
    }

    @Test
    fun committingDropBlocksNewDragsAndSurvivesCancelAll() {
        val session = DikcizDragSession()
        var cancels = 0
        val ticket = session.tryBegin(DragOwner.HOME_ITEM, "w") { cancels++ }!!
        session.commitStarted(ticket)
        assertTrue(session.isCommitting)
        assertNull(session.tryBegin(DragOwner.EXTERNAL_APP, "app") {})
        session.cancelAll(DragCancelReason.HomePressed)
        assertEquals(0, cancels)
        assertEquals(DragOwner.HOME_ITEM, session.active)
        session.end(ticket)
        assertNull(session.active)
        assertNotNull(session.tryBegin(DragOwner.EXTERNAL_APP, "app") {})
    }

    @Test
    fun transferHandsDragToNewOwnerWithoutFreeingSession() {
        // P2.3 review B2: category tile lift. Exactly one
        // drag throughout; the old cancel never runs, the
        // new cancel runs exactly once, old ticket is stale.
        val session = DikcizDragSession()
        var categoryCancels = 0
        var externalCancels = 0
        val category = session.tryBegin(
            DragOwner.CATEGORY_TILE, "widget",
        ) { categoryCancels++ }!!
        val external = session.transfer(
            category, DragOwner.EXTERNAL_APP, "app",
        ) { externalCancels++ }
        assertNotNull(external)
        assertEquals(DragOwner.EXTERNAL_APP, session.active)
        assertEquals(0, categoryCancels)
        // Nobody else can begin during the transferred drag.
        assertNull(session.tryBegin(DragOwner.HOME_ITEM, "w") {})
        // Stale category ticket cannot end or commit it.
        session.end(category)
        session.commitStarted(category)
        assertEquals(DragOwner.EXTERNAL_APP, session.active)
        assertTrue(!session.isCommitting)
        session.cancelAll(DragCancelReason.SystemCancel)
        assertEquals(0, categoryCancels)
        assertEquals(1, externalCancels)
        assertNull(session.active)
    }

    @Test
    fun transferRefusedChangesNothing() {
        val session = DikcizDragSession()
        var cancels = 0
        val ticket = session.tryBegin(
            DragOwner.CATEGORY_TILE, "widget",
        ) { cancels++ }!!
        // Wrong ticket: refused, owner unchanged.
        val other = DikcizDragSession()
        val foreign = other.tryBegin(DragOwner.HOME_ITEM, "x") {}!!
        assertNull(
            session.transfer(foreign, DragOwner.EXTERNAL_APP, "app") {},
        )
        assertEquals(DragOwner.CATEGORY_TILE, session.active)
        // Committing: refused, owner unchanged.
        session.commitStarted(ticket)
        assertNull(
            session.transfer(ticket, DragOwner.EXTERNAL_APP, "app") {},
        )
        assertEquals(DragOwner.CATEGORY_TILE, session.active)
        session.end(ticket)
        assertEquals(0, cancels)
        assertNull(session.active)
    }

    @Test
    fun staleTicketDoesNothing() {
        val session = DikcizDragSession()
        val first = session.tryBegin(DragOwner.HOME_ITEM, "a") {}!!
        session.end(first)
        val second = session.tryBegin(DragOwner.CATEGORY_TILE, "b") {}!!
        session.end(first)
        session.commitStarted(first)
        assertEquals(DragOwner.CATEGORY_TILE, session.active)
        assertTrue(!session.isCommitting)
        session.end(second)
        assertNull(session.active)
    }

    @Test
    fun seededRandomRunsNeverHoldTwoAndEndEmpty() {
        val random = Random(20261224)
        repeat(2_000) { run ->
            val session = DikcizDragSession()
            var held: DikcizDragSession.Ticket? = null
            var cancelCalls = 0
            repeat(40) {
                when (random.nextInt(4)) {
                    0 -> {
                        val owner = DragOwner.entries[random.nextInt(DragOwner.entries.size)]
                        val ticket = session.tryBegin(owner, "item") { cancelCalls++ }
                        if (held == null && !session.isCommitting) {
                            assertNotNull("run $run: free session must begin", ticket)
                            held = ticket
                        } else {
                            assertNull("run $run: busy session must refuse", ticket)
                        }
                    }
                    1 -> held?.let { session.commitStarted(it) }
                    2 -> {
                        held?.let { session.end(it) }
                        held = null
                    }
                    else -> {
                        val wasCommitting = session.isCommitting
                        val before = cancelCalls
                        session.cancelAll(DragCancelReason.SystemCancel)
                        if (!wasCommitting && held != null) {
                            assertEquals(before + 1, cancelCalls)
                            held = null
                        } else {
                            assertEquals(before, cancelCalls)
                        }
                    }
                }
                // Never two owners: active is the held ticket's
                // owner or null.
                assertEquals(held?.owner, session.active)
            }
            held?.let { session.end(it) }
            assertNull(session.active)
        }
    }
}
