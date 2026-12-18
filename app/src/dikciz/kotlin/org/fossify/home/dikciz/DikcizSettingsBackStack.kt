package org.fossify.home.dikciz

/**
 * How a dialog relates to the settings ancestor stack.
 *
 * Settings pages are AlertDialogs in one activity; without a stack,
 * Back (dialog cancel) dropped the user on the home screen instead
 * of the parent settings page. [Clear] is a root/non-settings
 * dialog, [Keep] is a self-refresh of the current page, [To] pushes
 * the parent page's reopen lambda. Reopen lambdas must be canonical
 * page openers bound with [settingsReopen]: never capture transient
 * secrets, confirmation IDs or script IDs, and never a bare method
 * reference — page openers default to [Clear], so a bare reopen
 * wiped every ancestor below the parent and Back worked one level.
 */
internal sealed interface SettingsBack {
    data object Clear : SettingsBack
    data object Keep : SettingsBack
    data class To(val reopen: () -> Unit) : SettingsBack
}

/**
 * Bind a settings page opener as a Back reopen: the parent page is
 * re-shown with [SettingsBack.Keep], preserving the ancestors still
 * on the stack below it.
 */
internal fun settingsReopen(show: (SettingsBack) -> Unit): () -> Unit =
    { show(SettingsBack.Keep) }

/** Pure ancestor stack; unit-tested without Android. */
internal class DikcizSettingsBackStack {
    private val entries = mutableListOf<() -> Unit>()

    val depth: Int get() = entries.size

    fun apply(back: SettingsBack) {
        when (back) {
            SettingsBack.Clear -> entries.clear()
            SettingsBack.Keep -> Unit
            is SettingsBack.To -> entries += back.reopen
        }
    }

    fun clear() = entries.clear()

    /** Pop the parent reopen lambda, or null at the root. */
    fun pop(): (() -> Unit)? =
        if (entries.isEmpty()) null else entries.removeAt(entries.lastIndex)

    fun snapshot(): List<() -> Unit> = entries.toList()

    fun restore(snapshot: List<() -> Unit>) {
        entries.clear()
        entries += snapshot
    }
}
