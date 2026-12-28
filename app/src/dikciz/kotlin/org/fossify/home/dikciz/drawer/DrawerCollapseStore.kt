package org.fossify.home.dikciz.drawer

import android.content.Context
import org.json.JSONArray

/**
 * Which grouped drawer sections are folded (NS-3). View state on
 * this phone only: never part of the configuration, never in a
 * backup (fate OUT). Bounded; the oldest fold is forgotten first.
 *
 * DW-12: the folds live in RAM after the first read. The host
 * warms the cache off-main at init, [save] writes through, and
 * a warm drawer opening performs zero SharedPreferences reads.
 * This process is the only writer, so the RAM copy cannot go
 * stale behind another writer's back.
 */
internal class DrawerCollapseStore(private val context: Context) {
    private val preferences
        get() = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Volatile
    private var cached: Set<String>? = null

    fun load(): Set<String> {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: readFromPreferences().also { cached = it }
        }
    }

    fun save(sectionKeys: Set<String>) {
        val bounded = bounded(sectionKeys)
        cached = bounded
        preferences.edit()
            .putString(COLLAPSED_KEY, JSONArray(bounded.toList()).toString())
            .apply()
    }

    private fun readFromPreferences(): Set<String> {
        val stored = preferences.getString(COLLAPSED_KEY, null)
            ?: return emptySet()
        val array = runCatching { JSONArray(stored) }.getOrNull()
            ?: return emptySet()
        return bounded(
            (0 until array.length()).mapNotNull { array.opt(it) as? String },
        )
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
