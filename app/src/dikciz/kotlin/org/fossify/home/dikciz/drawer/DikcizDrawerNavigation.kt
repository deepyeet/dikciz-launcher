package org.fossify.home.dikciz.drawer

import org.fossify.home.dikciz.DikcizStrictJson
import org.fossify.home.dikciz.HomeConfigException
import org.json.JSONObject

/**
 * D30-1 drawer Back/swipe behaviour. [OnePress] (default):
 * Back or swipe-down at the drawer top closes in one press
 * even with the keyboard/query/scopes up; inside an opened
 * category, an active filter or a gesture scrub it steps
 * through layers first. [Layered]: the full pre-D30-1 ladder.
 */
internal enum class DrawerBackMode(val persistedValue: String) {
    OnePress("one_press"),
    Layered("layered"),
    ;

    companion object {
        fun fromPersistedValue(value: String): DrawerBackMode? =
            entries.firstOrNull { it.persistedValue == value }
    }
}

/**
 * `launcher.drawerNavigation` (D30-1): a strict sibling
 * namespace, because `launcher.drawer` and
 * `launcher.drawerOrganization` are frozen strict shapes
 * older builds quarantine on unknown keys. Builds up to
 * 0.118 copy an unknown sibling under `launcher` verbatim,
 * so this round-trips through a downgrade untouched.
 * Absent (null) means the [DrawerBackMode.OnePress] default
 * and the namespace is omitted entirely (P-3); an explicit
 * choice, including one_press chosen in Settings, is written.
 */
internal data class DikcizDrawerNavigation(
    val backBehavior: DrawerBackMode? = null,
) {
    val isDefault: Boolean
        get() = this == DikcizDrawerNavigation()

    val effectiveBackBehavior: DrawerBackMode
        get() = backBehavior ?: DrawerBackMode.OnePress
}

internal object DikcizDrawerNavigationCodec {
    const val NAMESPACE_KEY = "drawerNavigation"
    const val VERSION_KEY = "version"
    const val BACK_BEHAVIOR_KEY = "backBehavior"
    const val VERSION = 1
    val KEYS = setOf(VERSION_KEY, BACK_BEHAVIOR_KEY)

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): DikcizDrawerNavigation {
        if (!launcher.has(NAMESPACE_KEY) ||
            launcher.isNull(NAMESPACE_KEY)
        ) {
            return DikcizDrawerNavigation()
        }
        val here = "$context.$NAMESPACE_KEY"
        val document = launcher.get(NAMESPACE_KEY) as? JSONObject
            ?: throw HomeConfigException("$here must be an object")
        DikcizStrictJson.requireOnlyKeys(document, KEYS, here)
        DikcizStrictJson.requireVersion(document, here, VERSION)
        val raw = DikcizStrictJson.optionalString(
            document, BACK_BEHAVIOR_KEY, here, MAXIMUM_VALUE_CHARACTERS,
        )
        val mode = raw?.let {
            DrawerBackMode.fromPersistedValue(it)
                ?: throw HomeConfigException(
                    "$here.$BACK_BEHAVIOR_KEY is not a known value: $it",
                )
        }
        return DikcizDrawerNavigation(backBehavior = mode)
    }

    fun validate(
        navigation: DikcizDrawerNavigation,
        context: String,
    ) {
        check(context.isNotBlank())
        check(
            navigation.effectiveBackBehavior.persistedValue.isNotBlank(),
        )
    }

    /** Only an explicit choice is written (P-3). */
    fun DikcizDrawerNavigation.toJson(): JSONObject {
        val document = JSONObject().put(VERSION_KEY, VERSION)
        backBehavior?.let {
            document.put(BACK_BEHAVIOR_KEY, it.persistedValue)
        }
        return document
    }

    private const val MAXIMUM_VALUE_CHARACTERS = 64
}
