package org.fossify.home.dikciz.drawer

/** Who owns a downward drag that started in the open drawer (D29-4). */
internal enum class DrawerDragOwner { Keyboard, List, Dismiss }

internal object DrawerDragPolicy {
    /**
     * A gesture that starts while the keyboard is visible belongs
     * to the keyboard: dragging down puts it away and can never
     * start dismissing the drawer. The next gesture, with the
     * keyboard down, dismisses at the list top and scrolls
     * elsewhere. Null while the drag is still inside touch slop
     * or moving up.
     */
    fun owner(
        imeVisibleAtDown: Boolean,
        listAtTopAtDown: Boolean,
        deltaY: Float,
        touchSlop: Int,
    ): DrawerDragOwner? {
        if (deltaY <= touchSlop) return null
        return when {
            imeVisibleAtDown -> DrawerDragOwner.Keyboard
            listAtTopAtDown -> DrawerDragOwner.Dismiss
            else -> DrawerDragOwner.List
        }
    }
}
