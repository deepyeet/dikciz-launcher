package org.fossify.home.dikciz

import java.util.concurrent.Executor
import java.util.concurrent.Executors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * The surface state's debounced write is owned by the process, the executor it was first given by one Home screen.
 * A recreated Home (an Android theme or cut-out change, a wallpaper colour change) shuts that executor down.
 */
class DikcizSurfaceWriteAfterDestroyTest {
    private val scheduled = mutableListOf<() -> Unit>()
    private val written = mutableListOf<DikcizSurfaceStateStore.State>()
    private val schedule = { _: Long, action: () -> Unit ->
        scheduled += action
        val cancel: () -> Unit = { scheduled.remove(action) }
        cancel
    }

    @Before
    @After
    fun forget() = DikcizSurfaceStateHolder.clearForReset()

    private fun adopt(savedAtMs: Long, executor: Executor): DikcizSurfaceStateStore.State {
        val state = DikcizSurfaceStateStore.State(savedAtMs = savedAtMs)
        DikcizSurfaceStateHolder.adoptWith(state, DikcizLearnedEpoch.current(), schedule, executor) { written += it }
        return state
    }

    @Test
    fun aWriteDueAfterItsScreenIsGoneStillHappens() {
        val gone = Executors.newSingleThreadExecutor()
        val first = adopt(1L, gone)
        gone.shutdown()
        scheduled.removeAt(0).invoke()
        assertEquals(listOf(first), written)

        // The new screen's executor is the one used from then on.
        val queued = mutableListOf<Runnable>()
        val second = adopt(2L, Executor { queued += it })
        scheduled.removeAt(0).invoke()
        assertEquals(1, queued.size)
        queued.single().run()
        assertEquals(listOf(first, second), written)
    }
}
