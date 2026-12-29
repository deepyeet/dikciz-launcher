package org.fossify.home.dikciz

import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiField
import org.fossify.home.dikciz.ui.UiPage
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiSectionHeading

/**
 * PL-7.5 page body: the few shapes every power page is made of,
 * drawn by the kit. Armed verbs go through [policyDialogButton]
 * unchanged; only their look is added here.
 */
internal class SettingsPageBody(
    private val activity: DikcizHomeActivity,
) {
    val view: LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 0, 0, uiDp(UiSize.spacingDp[4]))
    }

    private fun margins(top: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            val side = activity.uiDp(UiSize.SCREEN_MARGIN_DP)
            marginStart = side
            marginEnd = side
            topMargin = activity.uiDp(top)
        }

    fun heading(title: CharSequence): TextView =
        uiSectionHeading(activity, title).also { view.addView(it) }

    /** The last section of a page: verbs that remove something. */
    fun dangerHeading(title: CharSequence): TextView =
        heading(title).also { it.setTextColor(UiTheme.current.error) }

    fun text(value: CharSequence, muted: Boolean = false): TextView =
        TextView(activity).apply {
            text = value
            contentDescription = value
            applyUiType(
                UiTypeRole.Body,
                color = if (muted) {
                    UiTheme.current.onSurfaceMuted
                } else {
                    UiTheme.current.onSurface
                },
            )
            setPadding(0, uiDp(UiSize.spacingDp[1]), 0, uiDp(UiSize.spacingDp[1]))
        }.also { view.addView(it, margins()) }

    fun errorText(value: CharSequence): TextView =
        TextView(activity).apply {
            text = value
            contentDescription = value
            applyUiType(UiTypeRole.Body, color = UiTheme.current.error)
            setPadding(0, uiDp(UiSize.spacingDp[1]), 0, uiDp(UiSize.spacingDp[1]))
        }.also { view.addView(it, margins()) }

    /** A state row: what it is, and On / Off / what is missing. */
    fun status(
        title: CharSequence,
        detail: CharSequence,
        state: CharSequence? = null,
    ): UiRow =
        UiRow(activity).configure(
            title = title,
            subtitle = detail,
            trailing = if (state == null) UiRowTrailing.Nothing else UiRowTrailing.Value,
            value = state,
            opens = false,
            readOnly = true,
        ).also { row ->
            view.addView(row)
        }

    /** A row that opens something. */
    fun link(
        title: CharSequence,
        subtitle: CharSequence?,
        semanticID: String?,
        trailing: UiRowTrailing = UiRowTrailing.Arrow,
        onClick: () -> Unit,
    ): UiRow = UiRow(activity).configure(
        title = title,
        subtitle = subtitle,
        trailing = trailing,
        onClick = onClick,
    ).also { row ->
        view.addView(row)
        semanticID?.let { activity.registerAutomationView(it, row) }
    }

    fun button(
        label: CharSequence,
        semanticID: String?,
        kind: UiButtonKind = UiButtonKind.Quiet,
        onClick: () -> Unit,
    ): UiButton = UiButton.create(activity, label, kind, onClick = onClick).also { button ->
        view.addView(button, margins(UiSize.spacingDp[0]))
        semanticID?.let { activity.registerAutomationView(it, button) }
    }

    /** A real-owner-touch verb (the arming is policyDialogButton's). */
    fun armed(
        label: CharSequence,
        semanticID: String,
        role: DikcizButtonRole = DikcizButtonRole.Neutral,
        action: () -> Unit,
    ): Button = activity.styledPolicyButton(label, semanticID, role, action)
        .also { view.addView(it, margins(UiSize.spacingDp[0])) }

    /**
     * A real-owner-touch switch row: displays [checked] using the kit
     * [UiRow] switch and only invokes [action] on an armed real finger
     * touch (synthetic, accessibility, and automation clicks are refused
     * without flipping the visual switch).
     */
    fun armedSwitch(
        title: CharSequence,
        subtitle: CharSequence?,
        checked: Boolean,
        enabled: Boolean,
        semanticID: String,
        action: () -> Unit,
    ): UiRow = UiRow(activity).configure(
        title = title,
        subtitle = subtitle,
        trailing = UiRowTrailing.Switch,
        switchChecked = checked,
    ).also { row ->
        activity.armRealTouchClick(row, semanticID, action)
        row.isEnabled = enabled
        row.alpha = if (enabled) 1f else 0.5f
        view.addView(row)
    }

    fun field(
        label: CharSequence,
        value: CharSequence = "",
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        semanticID: String? = null,
        singleLine: Boolean = true,
    ): EditText {
        val field = UiField(activity).configure(
            label = label,
            value = value,
            inputType = inputType,
            singleLine = singleLine,
        )
        view.addView(field, margins(UiSize.spacingDp[1]))
        semanticID?.let { activity.registerAutomationView(it, field.input) }
        return field.input
    }

    fun add(child: View): View = child.also { view.addView(it, margins()) }
}

/** [policyDialogButton] with the kit look of [role]. */
internal fun DikcizHomeActivity.styledPolicyButton(
    label: CharSequence,
    semanticID: String,
    role: DikcizButtonRole,
    action: () -> Unit,
): Button = policyDialogButton(label.toString(), semanticID, action).also { button ->
    DikcizDialogs.markRole(button, role)
    DikcizUiStyle.pageButton(button, role)
}

/** Explains a refused non-touch click on a real-touch-armed control without altering arming. */
internal fun DikcizHomeActivity.explainRealTouchRequired(view: View) {
    DikcizMessages.show(this, R.string.dikciz_real_touch_required, long = true)
    view.announceForAccessibility(getString(R.string.dikciz_real_touch_required))
}

internal fun DikcizHomeActivity.settingsPage(
    title: CharSequence,
    body: View,
): UiPage = UiPage(
    context = this,
    title = title,
    content = body,
    backLabel = getString(R.string.dikciz_settings_page_back),
    closeLabel = getString(R.string.dikciz_dialog_close),
).also { DikcizUiStyle.tree(body) }

/**
 * 7.6, the one delete rule: the question says what goes and
 * what stays, the button is the verb, and it sits on its own
 * page step. [armed] keeps the real-owner-touch requirement on
 * the verb for pages whose actions already had it.
 */
internal fun DikcizHomeActivity.confirmRemoval(
    title: CharSequence,
    message: CharSequence,
    verb: CharSequence,
    semanticID: String,
    armed: Boolean,
    policyDialog: Boolean = armed,
    reopen: () -> Unit,
    action: () -> Unit,
) {
    deregisterPolicySemanticViews()
    val perform = {
        action()
        popSettingsBack()
        Unit
    }
    val verbButton: Button = if (armed) {
        styledPolicyButton(verb, "$semanticID:confirm", DikcizButtonRole.Destructive, perform)
    } else {
        UiButton.create(this, verb, UiButtonKind.Delete, onClick = perform).also {
            registerAutomationView("$semanticID:confirm", it)
        }
    }
    val holder = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val side = uiDp(UiSize.spacingDp[4])
        setPadding(side, uiDp(UiSize.spacingDp[2]), side, 0)
        addView(
            verbButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(title)
        .setMessage(message)
        .setView(holder)
        .setNegativeButton(R.string.dikciz_dialog_cancel) { _, _ -> popSettingsBack() }
        .create()
    showActiveDialog(
        dialog,
        policyDialog = policyDialog,
        settingsBack = SettingsBack.To(reopen),
        onDismiss = { automationViews.remove("$semanticID:confirm") },
    )
}
