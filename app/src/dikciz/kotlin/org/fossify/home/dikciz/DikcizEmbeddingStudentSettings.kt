package org.fossify.home.dikciz

import org.json.JSONObject

/**
 * `launcher.embeddingStudent`: strict sibling
 * namespace, like `launcher.knownApps`, because
 * `launcher.drawerOrganization` is a frozen strict
 * shape older builds quarantine on unknown keys.
 * Builds up to 0.119.1 copy an unknown sibling under
 * `launcher` verbatim, so this round-trips through a
 * downgrade untouched. Absent (null) means student
 * suggestions are on, the smart default, and the
 * namespace is omitted entirely; an explicit choice,
 * including on chosen in Settings, is written. The
 * student only ever suggests; this switch never
 * gates automatic filing.
 */
internal data class DikcizEmbeddingStudentSettings(
    val suggestions: Boolean? = null,
) {
    val isDefault: Boolean
        get() = this == DikcizEmbeddingStudentSettings()

    /** Absent is on (smart default); off abstains. */
    val effectiveSuggestions: Boolean
        get() = suggestions ?: true
}

internal object DikcizEmbeddingStudentCodec {
    const val NAMESPACE_KEY = "embeddingStudent"
    const val VERSION_KEY = "version"
    const val SUGGESTIONS_KEY = "suggestions"
    const val VERSION = 1
    val KEYS = setOf(VERSION_KEY, SUGGESTIONS_KEY)

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): DikcizEmbeddingStudentSettings {
        if (!launcher.has(NAMESPACE_KEY) ||
            launcher.isNull(NAMESPACE_KEY)
        ) {
            return DikcizEmbeddingStudentSettings()
        }
        val here = "$context.$NAMESPACE_KEY"
        val document = launcher.get(NAMESPACE_KEY) as? JSONObject
            ?: throw HomeConfigException("$here must be an object")
        DikcizStrictJson.requireOnlyKeys(document, KEYS, here)
        DikcizStrictJson.requireVersion(document, here, VERSION)
        return DikcizEmbeddingStudentSettings(
            suggestions = if (document.has(SUGGESTIONS_KEY)) {
                DikcizStrictJson.optionalBoolean(
                    document, SUGGESTIONS_KEY, here, true,
                )
            } else {
                null
            },
        )
    }

    fun validate(
        settings: DikcizEmbeddingStudentSettings,
        context: String,
    ) {
        check(context.isNotBlank())
        check(
            settings.suggestions == null ||
                settings.effectiveSuggestions ==
                settings.suggestions,
        )
    }

    /** Only an explicit choice is written. */
    fun DikcizEmbeddingStudentSettings.toJson(): JSONObject {
        val document = JSONObject().put(VERSION_KEY, VERSION)
        suggestions?.let { document.put(SUGGESTIONS_KEY, it) }
        return document
    }
}
