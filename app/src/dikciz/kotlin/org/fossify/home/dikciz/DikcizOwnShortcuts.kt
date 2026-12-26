package org.fossify.home.dikciz

import android.content.Context
import android.content.pm.ShortcutManager

/**
 * Frecency's static app shortcuts (PL-9.6, res/xml/dikciz_shortcuts).
 * Android ranks and suggests shortcuts by what gets used, so every way
 * of reaching the same place reports it.
 */
internal object DikcizOwnShortcuts {
    const val SEARCH = "frecency_search"
    const val SETTINGS = "frecency_settings"

    fun used(context: Context, id: String) {
        // A hint only: a phone that refuses it changes nothing for the owner.
        runCatching { context.getSystemService(ShortcutManager::class.java)?.reportShortcutUsed(id) }
    }
}

/** The gesture and the app shortcut open the same search: the app list with the field focused. */
internal fun DikcizHomeActivity.openSearch(source: String) {
    openAppDrawer(source)
    appDrawer.searchInput.requestFocus()
    DikcizOwnShortcuts.used(this, DikcizOwnShortcuts.SEARCH)
}
