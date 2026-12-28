package org.fossify.home.dikciz.drawer

/** What opening the drawer does with the keyboard (D29-4, plan 4.5). */
internal enum class DrawerKeyboardAction { None, FocusOnly, Raise }

internal object DrawerKeyboardPolicy {
    /** Below this window height the keyboard would cover the list. */
    const val SHORT_WINDOW_DP = 480

    fun onArrived(
        openKeyboard: Boolean,
        explicitSearch: Boolean,
        openedByOwner: Boolean,
        windowHeightDp: Int,
        touchExploration: Boolean,
        hardwareKeyboard: Boolean,
    ): DrawerKeyboardAction {
        // A hardware keyboard types into the focused field; the
        // soft keyboard never rises over it.
        if (hardwareKeyboard) {
            return if (explicitSearch || (openKeyboard && openedByOwner)) {
                DrawerKeyboardAction.FocusOnly
            } else {
                DrawerKeyboardAction.None
            }
        }
        // An explicit search request raises in every row, whoever
        // asked: that call asked for search by name.
        if (explicitSearch) return DrawerKeyboardAction.Raise
        // The setting is the owner's opening preference. An
        // automation, job or script opening never raises it.
        if (!openKeyboard || !openedByOwner) {
            return DrawerKeyboardAction.None
        }
        if (touchExploration || windowHeightDp < SHORT_WINDOW_DP) {
            return DrawerKeyboardAction.FocusOnly
        }
        return DrawerKeyboardAction.Raise
    }
}
