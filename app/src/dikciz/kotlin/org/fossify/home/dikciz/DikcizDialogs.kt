package org.fossify.home.dikciz

import android.app.AlertDialog
import android.content.Context
import android.widget.Button
import org.fossify.home.R

/**
 * Semantic role of a dialog or form button. The role, not the
 * button's slot (positive/neutral/negative), decides its styling:
 * a destructive action must never render as the accent-filled
 * primary just because it sits in the positive slot.
 */
internal enum class DikcizButtonRole {
    /** The one recommended action; accent fill. */
    Primary,

    /** Removes, deletes, resets or revokes; destructive tint, never accent fill. */
    Destructive,

    /** Navigation, cancel, close and ordinary actions. */
    Neutral,
}

/**
 * Pure palette + role resolution for dialogs, kept Android-free so
 * the role-to-colour contract is unit-testable. Colours mirror
 * `res/values/colors.xml`; [DikcizUiStyle] paints from here so the
 * dialog surface has exactly one palette.
 */
internal object DikcizDialogPalette {
    // PL-1.7a/1.9: dialog colours are kit roles now
    // (UiTheme.current), light or dark; no separate palette.
    val BACKGROUND: Int
        get() = org.fossify.home.dikciz.ui.UiTheme.current.surfaceRaised
    val SURFACE: Int
        get() = org.fossify.home.dikciz.ui.UiTheme.current.surface
    val FOREGROUND: Int
        get() = org.fossify.home.dikciz.ui.UiTheme.current.onSurface
    val MUTED: Int
        get() = org.fossify.home.dikciz.ui.UiTheme.current.onSurfaceMuted
    val ACCENT: Int
        get() = org.fossify.home.dikciz.ui.UiTheme.current.accent
    val DESTRUCTIVE: Int
        get() = org.fossify.home.dikciz.ui.UiTheme.current.error
    val ERROR: Int
        get() = org.fossify.home.dikciz.ui.UiTheme.current.error

    // Resource-side spellings of the same roles (colors.xml). A
    // caller that painted one of these before styling keeps it:
    // styling must not flatten a deliberate muted/destructive label
    // back to plain foreground.
    private const val RESOURCE_FOREGROUND = 0xFFF2F2F2.toInt()
    private const val RESOURCE_MUTED = 0xFFAFB3BC.toInt()
    private const val RESOURCE_ACCENT = 0xFFFFC43D.toInt()

    /** Fill colour behind a button of [role]; transparent unless primary. */
    fun fillColor(role: DikcizButtonRole): Int = when (role) {
        DikcizButtonRole.Primary -> ACCENT
        DikcizButtonRole.Destructive, DikcizButtonRole.Neutral -> 0
    }

    /** Label colour for a button of [role] in its enabled state. */
    fun textColor(role: DikcizButtonRole): Int = when (role) {
        DikcizButtonRole.Primary ->
            org.fossify.home.dikciz.ui.UiTheme.current.onAccent
        DikcizButtonRole.Destructive -> DESTRUCTIVE
        DikcizButtonRole.Neutral -> FOREGROUND
    }

    /**
     * True when [color] is a deliberate palette choice by the
     * caller (muted, destructive, error or accent) that dialog
     * styling must preserve instead of overwriting.
     */
    fun preservesCallerColor(color: Int): Boolean = color in PRESERVED_CALLER_COLORS

    private val PRESERVED_CALLER_COLORS: Set<Int>
        get() = setOf(
            MUTED,
            RESOURCE_MUTED,
            DESTRUCTIVE,
            ERROR,
            ACCENT,
            RESOURCE_ACCENT,
            RESOURCE_FOREGROUND,
            // Pre-PL-1 palette spellings still in callers.
            0xFFB3BBAA.toInt(),
            0xFFFF8A80.toInt(),
            0xFFFFA6A0.toInt(),
            0xFFF6C85F.toInt(),
            0xFFF1F3EB.toInt(),
        )
}

/**
 * The one dialog builder for Dikciz surfaces. Every dialog is
 * created on the dark panel theme and styled at construction/show
 * time through [style], so no surface falls back to the platform
 * alert look or re-implements button colours.
 *
 * Migration status (0.51.0 Scope C): all `AlertDialog.Builder`
 * sites in the dikciz source set construct through [builder].
 * Remaining non-unified surfaces are the ones that are not
 * AlertDialogs at all (agent-card modal, drawer, operations
 * activity's own modal host) plus any dialog whose positive slot
 * is destructive but whose caller does not yet pass
 * [DikcizButtonRole.Destructive] to [style]/showActiveDialog;
 * those still get the panel theme and neutral styling, only the
 * destructive tint is missing.
 */
internal object DikcizDialogs {
    /**
     * The kit dialog builder. Every dialog created here is
     * styled from the role table when shown, on any show
     * path (showActiveDialog, direct show(), host dialogs),
     * so no surface falls back to the platform alert look
     * in a dark or light launcher (PL-1.7a: 0 bare dialogs).
     * Settings pages remain AlertDialog windows until PL-7
     * moves them into a settings host; their look, roles
     * and button semantics are the kit's already.
     */
    fun builder(context: Context): AlertDialog.Builder =
        KitAlertDialogBuilder(context)

    // Every dialog window currently showing, tracked by its
    // decor view attach state so direct show() callers (grant
    // dialogs) count too, not only showActiveDialog. A kit
    // message in the Home window would render underneath any
    // of these and time out unseen, so DikcizMessages falls
    // back to a toast while one is up. Main thread only.
    private val showingDecors =
        mutableSetOf<android.view.View>()

    val anyDialogShowing: Boolean
        get() = showingDecors.any { it.isAttachedToWindow }

    private fun trackShowing(decor: android.view.View?) {
        decor ?: return
        decor.addOnAttachStateChangeListener(
            object : android.view.View
                .OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(
                    view: android.view.View,
                ) {
                    showingDecors += view
                }

                override fun onViewDetachedFromWindow(
                    view: android.view.View,
                ) {
                    showingDecors -= view
                }
            },
        )
    }

    private class KitAlertDialogBuilder(
        context: Context,
    ) : AlertDialog.Builder(context, R.style.DikcizPanelDialog) {
        override fun create(): AlertDialog {
            val dialog = super.create()
            dialog.setOnShowListener { style(dialog) }
            trackShowing(dialog.window?.decorView)
            return dialog
        }

        override fun show(): AlertDialog {
            val dialog = create()
            dialog.show()
            return dialog
        }
    }

    /** Show a dialog with kit styling, returning it. */
    fun showStyled(
        dialog: AlertDialog,
        positiveRole: DikcizButtonRole? = null,
    ): AlertDialog {
        dialog.show()
        style(dialog, positiveRole)
        return dialog
    }

    /**
     * Records [role] on [button] so later tree styling (which runs
     * when the dialog shows) re-applies the role instead of
     * flattening the button to neutral.
     */
    fun markRole(button: Button, role: DikcizButtonRole) {
        button.setTag(R.id.dikciz_button_role, role)
        DikcizUiStyle.button(button, role)
    }

    fun roleOf(button: Button): DikcizButtonRole? =
        button.getTag(R.id.dikciz_button_role) as? DikcizButtonRole

    // Positive-slot role declared before a dialog is shown, for
    // dialogs whose showing is owned by another surface (the home
    // activity's showActiveDialog) that would otherwise style the
    // positive slot primary. Weak keys: entries die with the
    // dialog. Main-thread only, like the dialogs themselves.
    private val dialogPositiveRoles =
        java.util.WeakHashMap<AlertDialog, DikcizButtonRole>()

    fun markDialogRole(dialog: AlertDialog, role: DikcizButtonRole) {
        dialogPositiveRoles[dialog] = role
    }

    fun dialogRole(dialog: AlertDialog): DikcizButtonRole? =
        dialogPositiveRoles[dialog]

    /**
     * Styles a shown dialog: window surface, content tree, and the
     * action row by role. A role marked on a button with
     * [markRole] wins over the slot defaults passed here.
     */
    fun style(
        dialog: AlertDialog,
        positiveRole: DikcizButtonRole? = null,
        neutralRole: DikcizButtonRole = DikcizButtonRole.Neutral,
    ) {
        DikcizUiStyle.dialog(
            dialog,
            positiveRole ?: dialogRole(dialog) ?: DikcizButtonRole.Primary,
            neutralRole,
        )
    }

    /**
     * A confirmation dialog, created but not shown; the caller
     * owns showing (and any automation registration). The confirm
     * action carries [role] — pass [DikcizButtonRole.Destructive]
     * for removals/resets so it is not accent-filled.
     */
    fun confirm(
        context: Context,
        title: CharSequence,
        message: CharSequence,
        confirmLabel: CharSequence,
        role: DikcizButtonRole = DikcizButtonRole.Primary,
        onConfirm: () -> Unit,
    ): AlertDialog = builder(context)
        .setTitle(title)
        .setMessage(message)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .setPositiveButton(confirmLabel) { _, _ -> onConfirm() }
        .create()
        .also { dialog ->
            markDialogRole(dialog, role)
            dialog.setOnShowListener { style(dialog, positiveRole = role) }
        }
}
