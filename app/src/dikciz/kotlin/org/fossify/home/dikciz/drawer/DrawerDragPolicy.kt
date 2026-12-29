package org.fossify.home.dikciz.drawer

/** Who owns a downward drag that started in the open drawer (D29-4). */
internal enum class DrawerDragOwner { Keyboard, List, Dismiss, LayerStep }

internal object DrawerDragPolicy {
    /**
     * Layered (D29-4): a gesture that starts while the
     * keyboard is visible belongs to the keyboard; dragging
     * down puts it away and can never start dismissing the
     * drawer. The next gesture dismisses at the list top and
     * scrolls elsewhere.
     *
     * OnePress (D30-1, default): at the drawer top a
     * swipe-down at the list top dismisses immediately even
     * with the keyboard up. Inside an opened category, an
     * active filter or a gesture scrub the swipe is layered
     * exactly like Back: scrub cancels first, then the
     * keyboard steals, then one layer step at the list top
     * ([DrawerDragOwner.LayerStep]) instead of closing.
     * Null while still inside touch slop or moving up.
     */
    fun owner(
        imeVisibleAtDown: Boolean,
        listAtTopAtDown: Boolean,
        deltaY: Float,
        touchSlop: Int,
        mode: DrawerBackMode = DrawerBackMode.OnePress,
        hasOpenedCategoryItem: Boolean = false,
        hasActiveFilter: Boolean = false,
        gestureFilterOpen: Boolean = false,
    ): DrawerDragOwner? {
        if (deltaY <= touchSlop) return null
        if (mode == DrawerBackMode.OnePress && gestureFilterOpen) {
            return DrawerDragOwner.LayerStep
        }
        val inSubView = hasOpenedCategoryItem || hasActiveFilter
        return when {
            mode == DrawerBackMode.Layered && imeVisibleAtDown ->
                DrawerDragOwner.Keyboard
            mode == DrawerBackMode.OnePress && inSubView &&
                imeVisibleAtDown -> DrawerDragOwner.Keyboard
            listAtTopAtDown && mode == DrawerBackMode.OnePress &&
                inSubView -> DrawerDragOwner.LayerStep
            listAtTopAtDown -> DrawerDragOwner.Dismiss
            else -> DrawerDragOwner.List
        }
    }
}
