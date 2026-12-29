package org.fossify.home.dikciz.drawer

/**
 * DW-4: one hierarchical Back policy for system Back (API <33
 * `onBackPressed` and API 33-36 `PRIORITY_OVERLAY` predictive
 * Back) and hardware `KEYCODE_ESCAPE`. Pure: the view snapshots
 * its layers into [DrawerBackState], this resolves exactly one
 * step, and the view/host execute it. Predictive-Back peek runs
 * only when [willCloseDrawer] is true, so the slide never leans
 * out for a Back that merely peels a layer.
 *
 * Order (after the overlay host has handled menus/dialogs/
 * sheets): closing no-op and gesture filter always first.
 * Layered then peels IME, query, scopes, opened category
 * item, active filter, close. OnePress (D30-1, default)
 * closes in one press at the drawer top even with IME,
 * query or scopes up, and peels the same ladder only
 * inside an opened category item or an active filter.
 */
internal data class DrawerBackState(
    val isClosing: Boolean = false,
    val gestureFilterOpen: Boolean = false,
    val imeVisible: Boolean = false,
    val hasQuery: Boolean = false,
    val scopesExpanded: Boolean = false,
    val hasOpenedCategoryItem: Boolean = false,
    val hasActiveFilter: Boolean = false,
)

internal enum class DrawerBackAction {
    /** Already leaving: consumed, nothing moves. */
    Ignore,
    DismissGestureFilter,
    HideKeyboard,
    ClearQuery,
    CollapseScopes,
    CloseCategoryItem,
    ClearFilter,
    CloseDrawer,
}

internal object DrawerBackPolicy {
    fun resolve(
        state: DrawerBackState,
        mode: DrawerBackMode = DrawerBackMode.OnePress,
    ): DrawerBackAction = when {
        state.isClosing -> DrawerBackAction.Ignore
        // Mid-scrub Back always cancels the scrub, both modes.
        state.gestureFilterOpen -> DrawerBackAction.DismissGestureFilter
        mode == DrawerBackMode.OnePress &&
            !state.hasOpenedCategoryItem &&
            !state.hasActiveFilter ->
            DrawerBackAction.CloseDrawer
        state.imeVisible -> DrawerBackAction.HideKeyboard
        state.hasQuery -> DrawerBackAction.ClearQuery
        state.scopesExpanded -> DrawerBackAction.CollapseScopes
        state.hasOpenedCategoryItem -> DrawerBackAction.CloseCategoryItem
        state.hasActiveFilter -> DrawerBackAction.ClearFilter
        else -> DrawerBackAction.CloseDrawer
    }

    fun willCloseDrawer(
        state: DrawerBackState,
        mode: DrawerBackMode = DrawerBackMode.OnePress,
    ): Boolean = resolve(state, mode) == DrawerBackAction.CloseDrawer

    /**
     * D30-1 API <33: no overlay Back callback, so the IME
     * would steal Back. Consume it pre-IME only for
     * one-press at the drawer top; layered and sub-views
     * keep the IME/activity ladder.
     */
    fun consumePreImeBack(
        sdkInt: Int,
        state: DrawerBackState,
        mode: DrawerBackMode,
    ): Boolean = sdkInt < 33 &&
        mode == DrawerBackMode.OnePress &&
        !state.gestureFilterOpen &&
        !state.hasOpenedCategoryItem &&
        !state.hasActiveFilter
}
