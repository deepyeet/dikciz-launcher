package org.fossify.home.dikciz

/**
 * Pure screen stack for the settings host (P3a-T1). The root is
 * implicit: an empty stack means the settings start page.
 * [save]/[restore] carry screen names across rotation and
 * process restart; unknown names are dropped, never crash.
 */
internal class SettingsBackStack {
    private val entries = mutableListOf<SettingsScreenId>()

    val depth: Int get() = entries.size

    val current: SettingsScreenId
        get() = entries.lastOrNull() ?: SettingsScreenId.ROOT

    fun open(screen: SettingsScreenId) {
        if (screen == SettingsScreenId.ROOT) {
            entries.clear()
            return
        }
        if (entries.lastOrNull() == screen) return
        entries += screen
    }

    /** Pop one screen; returns the screen now shown, or null at root. */
    fun back(): SettingsScreenId? {
        if (entries.isEmpty()) return null
        entries.removeAt(entries.lastIndex)
        return current
    }

    fun clear() = entries.clear()

    fun save(): List<String> = entries.map { it.name }

    fun restore(saved: List<String>) {
        entries.clear()
        saved.forEach { name ->
            val screen = SettingsScreenId.entries
                .firstOrNull { it.name == name }
            if (screen != null && screen != SettingsScreenId.ROOT &&
                entries.lastOrNull() != screen
            ) {
                entries += screen
            }
        }
    }
}
