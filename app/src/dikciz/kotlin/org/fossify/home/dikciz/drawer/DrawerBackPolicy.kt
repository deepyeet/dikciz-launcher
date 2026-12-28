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
 * sheets): closing no-op, gesture filter, IME, query, scopes,
 * opened category item, active filter, close.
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
    fun resolve(state: DrawerBackState): DrawerBackAction = when {
        state.isClosing -> DrawerBackAction.Ignore
        state.gestureFilterOpen -> DrawerBackAction.DismissGestureFilter
        state.imeVisible -> DrawerBackAction.HideKeyboard
        state.hasQuery -> DrawerBackAction.ClearQuery
        state.scopesExpanded -> DrawerBackAction.CollapseScopes
        state.hasOpenedCategoryItem -> DrawerBackAction.CloseCategoryItem
        state.hasActiveFilter -> DrawerBackAction.ClearFilter
        else -> DrawerBackAction.CloseDrawer
    }

    fun willCloseDrawer(state: DrawerBackState): Boolean =
        resolve(state) == DrawerBackAction.CloseDrawer
}
