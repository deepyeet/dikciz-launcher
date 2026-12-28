package org.fossify.home.dikciz.drawer

import org.fossify.home.dikciz.HomeConfigException
import org.json.JSONObject

/**
 * PL-4.2 drawer layout preference (`launcher.drawer.layout`).
 * Grid is the default for both fresh and existing installs;
 * list is one switch away.
 */
internal enum class DrawerLayoutMode(val persistedValue: String) {
    Grid("grid"),
    List("list"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DrawerLayoutMode? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

/**
 * `launcher.drawer` (plan 1.9, PL-4.2): every key is written
 * only when changed from its default, so untouched configs stay
 * byte-identical (P-3). Older versions preserve the namespace
 * verbatim and ignore it.
 */
internal data class DikcizDrawerConfiguration(
    val layout: DrawerLayoutMode = DrawerLayoutMode.Grid,
    // DW-3: both default OFF; explicit search still focuses (focusSearch).
    val openKeyboard: Boolean = false,
    val showSuggestions: Boolean = false,
    val searchHidden: Boolean = false,
) {
    val isDefault: Boolean
        get() = this == DikcizDrawerConfiguration()
}

internal object DikcizDrawerCodec {
    const val DRAWER_KEY = "drawer"
    private const val LAYOUT_KEY = "layout"
    private const val OPEN_KEYBOARD_KEY = "openKeyboard"
    private const val SHOW_SUGGESTIONS_KEY = "showSuggestions"
    private const val SEARCH_HIDDEN_KEY = "searchHidden"
    private val KEYS = setOf(
        LAYOUT_KEY,
        OPEN_KEYBOARD_KEY,
        SHOW_SUGGESTIONS_KEY,
        SEARCH_HIDDEN_KEY,
    )

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): DikcizDrawerConfiguration {
        if (!launcher.has(DRAWER_KEY) || launcher.isNull(DRAWER_KEY)) {
            return DikcizDrawerConfiguration()
        }
        val document = launcher.get(DRAWER_KEY) as? JSONObject
            ?: throw HomeConfigException(
                "$context.$DRAWER_KEY must be an object",
            )
        val keys = document.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key !in KEYS) {
                throw HomeConfigException(
                    "$context.$DRAWER_KEY contains an unsupported field: $key",
                )
            }
        }
        val layout = if (document.has(LAYOUT_KEY)) {
            val value = document.get(LAYOUT_KEY) as? String
                ?: throw HomeConfigException(
                    "$context.$DRAWER_KEY.$LAYOUT_KEY must be a string",
                )
            DrawerLayoutMode.fromPersistedValue(value)
                ?: throw HomeConfigException(
                    "$context.$DRAWER_KEY.$LAYOUT_KEY is not grid or list",
                )
        } else {
            DrawerLayoutMode.Grid
        }
        fun boolean(key: String, fallback: Boolean): Boolean {
            if (!document.has(key)) return fallback
            return document.get(key) as? Boolean
                ?: throw HomeConfigException(
                    "$context.$DRAWER_KEY.$key must be a boolean",
                )
        }
        return DikcizDrawerConfiguration(
            layout = layout,
            openKeyboard = boolean(OPEN_KEYBOARD_KEY, false),
            showSuggestions = boolean(SHOW_SUGGESTIONS_KEY, false),
            searchHidden = boolean(SEARCH_HIDDEN_KEY, false),
        )
    }

    fun validate(
        configuration: DikcizDrawerConfiguration,
        context: String,
    ) {
        check(context.isNotBlank())
        check(configuration.layout.persistedValue.isNotBlank())
    }

    /** Only non-default keys are serialized (P-3). */
    fun DikcizDrawerConfiguration.toJson(): JSONObject {
        val document = JSONObject()
        if (layout != DrawerLayoutMode.Grid) {
            document.put(LAYOUT_KEY, layout.persistedValue)
        }
        if (openKeyboard) document.put(OPEN_KEYBOARD_KEY, true)
        if (showSuggestions) document.put(SHOW_SUGGESTIONS_KEY, true)
        if (searchHidden) document.put(SEARCH_HIDDEN_KEY, true)
        return document
    }

    /** Effective values for inspection endpoints. */
    fun DikcizDrawerConfiguration.effectiveJson(): JSONObject = JSONObject()
        .put(LAYOUT_KEY, layout.persistedValue)
        .put(OPEN_KEYBOARD_KEY, openKeyboard)
        .put(SHOW_SUGGESTIONS_KEY, showSuggestions)
        .put(SEARCH_HIDDEN_KEY, searchHidden)
}
