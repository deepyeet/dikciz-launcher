package org.fossify.home.dikciz

import org.json.JSONObject

/**
 * PL-2.5 own names (`launcher.appNames`): the owner's
 * name for an app, keyed by serialized target key so a
 * work copy is named separately from the personal copy.
 * At most 512 entries, 40 characters each; empty means
 * the original. Absent namespace is the default, so an
 * untouched configuration stays byte-identical (P-3).
 * Included in backups, left out of shared layouts (the
 * share allowlist never copies this namespace), because
 * names can be private.
 */
internal object DikcizAppNamesCodec {
    const val APP_NAMES_KEY = "appNames"
    const val MAXIMUM_NAMES = 512
    const val MAXIMUM_NAME_CHARACTERS = 40
    private const val MAXIMUM_KEY_CHARACTERS = 512

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): Map<String, String> {
        if (!launcher.has(APP_NAMES_KEY) ||
            launcher.isNull(APP_NAMES_KEY)
        ) {
            return emptyMap()
        }
        val document = launcher.get(APP_NAMES_KEY) as? JSONObject
            ?: throw HomeConfigException(
                "$context.$APP_NAMES_KEY must be an object",
            )
        if (document.length() > MAXIMUM_NAMES) {
            throw HomeConfigException(
                "$context.$APP_NAMES_KEY has more than " +
                    "$MAXIMUM_NAMES names",
            )
        }
        val names = linkedMapOf<String, String>()
        val keys = document.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = document.get(key) as? String
                ?: throw HomeConfigException(
                    "$context.$APP_NAMES_KEY.$key must be a string",
                )
            validateEntry(key, value, context)
            names[key] = value
        }
        return names
    }

    fun validate(names: Map<String, String>, context: String) {
        if (names.size > MAXIMUM_NAMES) {
            throw HomeConfigException(
                "$context.$APP_NAMES_KEY has more than " +
                    "$MAXIMUM_NAMES names",
            )
        }
        names.forEach { (key, value) ->
            validateEntry(key, value, context)
        }
    }

    private fun validateEntry(
        key: String,
        value: String,
        context: String,
    ) {
        if (key.isBlank() || key.length > MAXIMUM_KEY_CHARACTERS) {
            throw HomeConfigException(
                "$context.$APP_NAMES_KEY has an invalid key",
            )
        }
        if (value.isBlank() ||
            value.length > MAXIMUM_NAME_CHARACTERS ||
            value != value.trim()
        ) {
            throw HomeConfigException(
                "$context.$APP_NAMES_KEY.$key must be " +
                    "1 to $MAXIMUM_NAME_CHARACTERS characters",
            )
        }
    }

    fun Map<String, String>.toJson(): JSONObject {
        val document = JSONObject()
        // Sorted keys: stable bytes for the same names.
        keys.sorted().forEach { key -> document.put(key, this[key]) }
        return document
    }

    /** Cleaned owner input, or null for "original name". */
    fun normalize(raw: String): String? =
        raw.trim().take(MAXIMUM_NAME_CHARACTERS)
            .trim().ifBlank { null }

    /**
     * Apply own names to a catalogue. Without names the
     * list is returned untouched — search takes exactly
     * the old path and golden hashes cannot move (P-2).
     */
    fun apply(
        applications: List<DikcizLaunchableApp>,
        names: Map<String, String>,
    ): List<DikcizLaunchableApp> {
        if (names.isEmpty()) return applications
        return applications.map { application ->
            val own = names[application.serializedTargetKey]
                ?: names[application.componentString]
                ?: return@map application
            if (own == application.label) {
                application
            } else {
                application.copy(
                    label = own,
                    originalLabel = application.label,
                )
            }
        }
    }
}
