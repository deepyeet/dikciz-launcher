package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2.3-X1: a categories tile drag must not commit on
 * cancel. Every row of the release table, with the cancel
 * and second-finger rows exercised from all four states
 * (dragged over a category, dragged elsewhere, held,
 * neither).
 */
class DikcizCategoryDragReleaseTest {

    private data class State(
        val name: String,
        val dragging: Boolean,
        val held: Boolean,
        val overCategory: Boolean,
    )

    private val states = listOf(
        State("dragged over category", dragging = true, held = true, overCategory = true),
        State("dragged elsewhere", dragging = true, held = true, overCategory = false),
        State("held not moved", dragging = false, held = true, overCategory = false),
        State("neither", dragging = false, held = false, overCategory = false),
    )

    private fun outcome(
        event: CategoryTileReleaseEvent,
        state: State,
        editingEnabled: Boolean = true,
    ) = categoryTileReleaseOutcome(
        event = event,
        dragging = state.dragging,
        held = state.held,
        overCategory = state.overCategory,
        editingEnabled = editingEnabled,
    )

    @Test
    fun releaseTableOnUp() {
        assertEquals(
            CategoryTileReleaseOutcome.MoveToCategory,
            outcome(CategoryTileReleaseEvent.Up, states[0]),
        )
        assertEquals(
            CategoryTileReleaseOutcome.Nothing,
            outcome(CategoryTileReleaseEvent.Up, states[1]),
        )
        assertEquals(
            CategoryTileReleaseOutcome.OpenAppPopup,
            outcome(CategoryTileReleaseEvent.Up, states[2]),
        )
        assertEquals(
            CategoryTileReleaseOutcome.Launch,
            outcome(CategoryTileReleaseEvent.Up, states[3]),
        )
    }

    @Test
    fun cancelCommitsNothingFromEveryState() {
        states.forEach { state ->
            assertEquals(
                "cancel while ${state.name}",
                CategoryTileReleaseOutcome.Nothing,
                outcome(CategoryTileReleaseEvent.Cancel, state),
            )
        }
    }

    @Test
    fun secondFingerCommitsNothingFromEveryState() {
        states.forEach { state ->
            assertEquals(
                "second finger while ${state.name}",
                CategoryTileReleaseOutcome.Nothing,
                outcome(CategoryTileReleaseEvent.SecondFinger, state),
            )
        }
    }

    @Test
    fun editingDisabledBlocksMoveButNotPopupOrLaunch() {
        // A lock engaging mid-drag blocks the commit even
        // over a category.
        assertEquals(
            CategoryTileReleaseOutcome.Nothing,
            outcome(
                CategoryTileReleaseEvent.Up,
                states[0],
                editingEnabled = false,
            ),
        )
        // Held release on a locked page still opens the
        // popup (editing-disabled there), as before X1.
        assertEquals(
            CategoryTileReleaseOutcome.OpenAppPopup,
            outcome(
                CategoryTileReleaseEvent.Up,
                states[2],
                editingEnabled = false,
            ),
        )
        assertEquals(
            CategoryTileReleaseOutcome.Launch,
            outcome(
                CategoryTileReleaseEvent.Up,
                states[3],
                editingEnabled = false,
            ),
        )
        // Cancel stays nothing with editing disabled too.
        states.forEach { state ->
            assertEquals(
                "cancel while ${state.name}, editing disabled",
                CategoryTileReleaseOutcome.Nothing,
                outcome(
                    CategoryTileReleaseEvent.Cancel,
                    state,
                    editingEnabled = false,
                ),
            )
        }
    }

    @Test
    fun heldOverCategoryWithoutDragIsPopupNotMove() {
        // The chip under a merely-held tile is not a drop:
        // only a drag commits a move.
        assertEquals(
            CategoryTileReleaseOutcome.OpenAppPopup,
            categoryTileReleaseOutcome(
                event = CategoryTileReleaseEvent.Up,
                dragging = false,
                held = true,
                overCategory = true,
                editingEnabled = true,
            ),
        )
    }
}

/**
 * Wiring pin (source-reading precedent:
 * LauncherDesignTokensTest): the view itself cannot run
 * in this JVM suite, so pin that cancel and second-finger
 * route through the pure decision instead of the old
 * folded release branch.
 */
class DikcizCategoryDragReleaseWiringTest {

    @Test
    fun viewRoutesCancelAndSecondFingerThroughDecision() {
        val candidates = listOf(
            File(
                "app/src/dikciz/kotlin/org/fossify/home/dikciz/" +
                    "DikcizCategoriesWidgetView.kt",
            ),
            File(
                "src/dikciz/kotlin/org/fossify/home/dikciz/" +
                    "DikcizCategoriesWidgetView.kt",
            ),
            File(
                "../app/src/dikciz/kotlin/org/fossify/home/dikciz/" +
                    "DikcizCategoriesWidgetView.kt",
            ),
        )
        val view = candidates.firstOrNull { it.isFile }
            ?.readText() ?: error("categories view source not found")
        assertTrue(view.contains("MotionEvent.ACTION_POINTER_DOWN"))
        assertTrue(view.contains("categoryTileReleaseOutcome("))
        assertTrue(view.contains("CategoryTileReleaseEvent.SecondFinger"))
        assertTrue(view.contains("CategoryTileReleaseEvent.Cancel"))
    }
}
