package org.fossify.home.dikciz.drawer

import android.content.Context
import org.json.JSONArray

/**
 * Which grouped drawer sections are folded (NS-3). View state on
 * this phone only: never part of the configuration, never in a
 * backup (fate OUT). Bounded; the oldest fold is forgotten first.
 */
internal class DrawerCollapseStore(private val context: Context) {
    private val preferences
        get() = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun load(): Set<String> {
        val stored = preferences.getString(COLLAPSED_KEY, null) ?: return emptySet()
        val array = runCatching { JSONArray(stored) }.getOrNull() ?: return emptySet()
        return bounded(
            (0 until array.length()).mapNotNull { array.opt(it) as? String },
        )
    }

    fun save(sectionKeys: Set<String>) {
        preferences.edit()
            .putString(COLLAPSED_KEY, JSONArray(bounded(sectionKeys).toList()).toString())
            .apply()
    }

    private fun bounded(sectionKeys: Iterable<String>): Set<String> =
        sectionKeys
            .filter { it.isNotEmpty() && it.length <= MAXIMUM_KEY_CHARACTERS }
            .takeLast(MAXIMUM_SECTIONS)
            .toCollection(linkedSetOf())

    companion object {
        const val PREFERENCES = "dikciz_drawer_ui_state"
        const val MAXIMUM_SECTIONS = 64
        private const val MAXIMUM_KEY_CHARACTERS = 96
        private const val COLLAPSED_KEY = "collapsedSections"
    }
}
