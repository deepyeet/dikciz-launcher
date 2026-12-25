package org.fossify.home.dikciz

/**
 * PL-2.1/2.7: the non-app rows of the plan 1.8 table as
 * pure code, plus the hold gesture state machine (PL-2.2)
 * every surface shares. No Android types.
 */

internal enum class HoldMenuKind {
    Folder,
    Category,
    Widget,
    ShortcutTile,
    ChromeButton,
    FreeSpace,
}

internal enum class HoldMenuAction {
    Open,
    Rename,
    AddApps,
    MoreActions,
    Resize,
    SortByUse,
    TakeAllOut,
    Remove,
    MoveUp,
    MoveDown,
    DeleteCategory,
    Configure,
    Style,
    Lock,
    Unlock,
    AppInfo,
    EditName,
    AppMenu,
    Change,
    AddButton,
    AddWidget,
    Wallpaper,
    Pages,
    HomeSettings,
    UnlockPage,
}

internal data class HoldMenuRow(
    val action: HoldMenuAction,
    val semanticId: String,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    val opensPage: Boolean = false,
    val notice: AppMenuNotice? = null,
)

internal data class HoldMenuModel(
    val kind: HoldMenuKind,
    val title: String,
    val firstPage: List<HoldMenuRow>,
    val secondPage: List<HoldMenuRow> = emptyList(),
    val appLabel: String? = null,
)

internal object HoldMenuBuilder {
    fun build(
        kind: HoldMenuKind,
        title: String,
        pageLocked: Boolean = false,
        safeMode: Boolean = false,
        widgetLocked: Boolean = false,
        canConfigure: Boolean = false,
        canMoveUp: Boolean = true,
        canMoveDown: Boolean = true,
        appLabel: String? = null,
    ): HoldMenuModel {
        val layoutBlocked = pageLocked || safeMode
        fun row(
            action: HoldMenuAction,
            enabled: Boolean = true,
            destructive: Boolean = false,
            opensPage: Boolean = false,
            notice: AppMenuNotice? = null,
        ) = HoldMenuRow(
            action,
            semanticId(kind, action),
            enabled,
            destructive,
            opensPage,
            notice,
        )
        // Locked page: rows that change the layout are
        // replaced by the way out (plan 1.8).
        fun layoutRow(action: HoldMenuAction): HoldMenuRow =
            if (pageLocked && !safeMode) {
                row(
                    HoldMenuAction.UnlockPage,
                    notice = AppMenuNotice.PageLocked,
                )
            } else {
                row(
                    action,
                    enabled = !layoutBlocked,
                    destructive = action == HoldMenuAction.Remove ||
                        action == HoldMenuAction.DeleteCategory,
                    notice = if (safeMode) {
                        AppMenuNotice.SafeMode
                    } else {
                        null
                    },
                )
            }
        val built = when (kind) {
            HoldMenuKind.Folder -> HoldMenuModel(
                kind,
                title,
                firstPage = listOf(
                    row(HoldMenuAction.Open),
                    row(
                        HoldMenuAction.Rename,
                        enabled = !layoutBlocked,
                    ),
                    layoutRow(HoldMenuAction.AddApps),
                    row(HoldMenuAction.MoreActions, opensPage = true),
                ),
                secondPage = listOf(
                    layoutRow(HoldMenuAction.Resize),
                    row(HoldMenuAction.SortByUse),
                    layoutRow(HoldMenuAction.TakeAllOut),
                    layoutRow(HoldMenuAction.Remove),
                ),
            )
            HoldMenuKind.Category -> HoldMenuModel(
                kind,
                title,
                firstPage = listOf(
                    row(HoldMenuAction.Open),
                    row(
                        HoldMenuAction.Rename,
                        enabled = !layoutBlocked,
                    ),
                    layoutRow(HoldMenuAction.AddApps),
                    row(HoldMenuAction.MoreActions, opensPage = true),
                ),
                secondPage = listOf(
                    row(HoldMenuAction.MoveUp, enabled = canMoveUp),
                    row(HoldMenuAction.MoveDown, enabled = canMoveDown),
                    layoutRow(HoldMenuAction.DeleteCategory),
                ),
            )
            HoldMenuKind.Widget -> HoldMenuModel(
                kind,
                title,
                firstPage = listOfNotNull(
                    if (canConfigure) {
                        row(HoldMenuAction.Configure)
                    } else {
                        null
                    },
                    row(HoldMenuAction.Style),
                    row(
                        if (widgetLocked) {
                            HoldMenuAction.Unlock
                        } else {
                            HoldMenuAction.Lock
                        },
                    ),
                    layoutRow(HoldMenuAction.Remove),
                    row(HoldMenuAction.AppInfo),
                ),
            )
            HoldMenuKind.ShortcutTile -> HoldMenuModel(
                kind,
                title,
                firstPage = listOf(
                    layoutRow(HoldMenuAction.Remove),
                    row(HoldMenuAction.EditName),
                    row(HoldMenuAction.AppMenu),
                ),
            )
            HoldMenuKind.ChromeButton -> HoldMenuModel(
                kind,
                title,
                firstPage = listOf(
                    row(HoldMenuAction.Change),
                    layoutRow(HoldMenuAction.Remove),
                    row(HoldMenuAction.AddButton),
                ),
            )
            HoldMenuKind.FreeSpace -> HoldMenuModel(
                kind,
                title,
                firstPage = listOf(
                    layoutRow(HoldMenuAction.AddWidget),
                    row(HoldMenuAction.Wallpaper),
                    row(HoldMenuAction.Pages),
                    row(HoldMenuAction.HomeSettings),
                ),
            )
        }
        return built.copy(appLabel = appLabel)
    }

    fun semanticId(kind: HoldMenuKind, action: HoldMenuAction): String {
        val kindPart = when (kind) {
            HoldMenuKind.Folder -> "folder"
            HoldMenuKind.Category -> "category"
            HoldMenuKind.Widget -> "widget"
            HoldMenuKind.ShortcutTile -> "shortcut_tile"
            HoldMenuKind.ChromeButton -> "chrome_button"
            HoldMenuKind.FreeSpace -> "free_space"
        }
        val actionPart = action.name.replace(
            Regex("(?<=[a-z0-9])(?=[A-Z])"),
            "_",
        ).lowercase()
        return "hold_menu:$kindPart:$actionPart"
    }
}

/**
 * PL-2.2 touch table as a pure machine. The menu opens at
 * hold time while the finger is down and reacts to
 * nothing until the lift; moving past the touch tolerance
 * closes it and begins the drag; lifting leaves it open.
 * A second finger or a cancel (call, Home) ends the
 * gesture without a drag and without a layout change.
 */
internal class HoldGestureMachine {
    enum class State { Idle, Pressed, HeldMenuOpen, Dragging, Settled }

    enum class Event {
        Down,
        HoldTimeout,
        MoveBeyondSlop,
        Up,
        Cancel,
        PointerDown,
    }

    enum class Effect {
        None,
        ShowMenu,
        CloseMenu,
        BeginDrag,
        Tap,
        KeepMenu,
        CancelDrag,
        FinishDrag,
    }

    var state: State = State.Idle
        private set

    val menuOpen: Boolean get() = state == State.HeldMenuOpen
    val dragging: Boolean get() = state == State.Dragging

    fun on(event: Event): Effect = when (state) {
        State.Idle -> when (event) {
            Event.Down -> {
                state = State.Pressed
                Effect.None
            }
            else -> Effect.None
        }
        State.Pressed -> when (event) {
            Event.HoldTimeout -> {
                state = State.HeldMenuOpen
                Effect.ShowMenu
            }
            Event.MoveBeyondSlop -> {
                // Drift before the hold: scroll/paging owns it.
                state = State.Settled
                Effect.None
            }
            Event.Up -> {
                state = State.Idle
                Effect.Tap
            }
            Event.Cancel, Event.PointerDown -> {
                state = State.Idle
                Effect.None
            }
            Event.Down -> Effect.None
        }
        State.HeldMenuOpen -> when (event) {
            Event.MoveBeyondSlop -> {
                state = State.Dragging
                Effect.BeginDrag
            }
            Event.Up -> {
                // The menu stays; it can be tapped now.
                state = State.Idle
                Effect.KeepMenu
            }
            Event.Cancel, Event.PointerDown -> {
                state = State.Idle
                Effect.CloseMenu
            }
            else -> Effect.None
        }
        State.Dragging -> when (event) {
            Event.Up -> {
                state = State.Idle
                Effect.FinishDrag
            }
            Event.Cancel, Event.PointerDown -> {
                state = State.Idle
                Effect.CancelDrag
            }
            else -> Effect.None
        }
        State.Settled -> when (event) {
            Event.Up, Event.Cancel, Event.PointerDown -> {
                state = State.Idle
                Effect.None
            }
            else -> Effect.None
        }
    }
}
