package org.fossify.home.dikciz

import org.json.JSONObject

/**
 * `launcher.knownApps`: a strict sibling namespace,
 * because `launcher.drawerOrganization` is a frozen
 * strict shape older builds quarantine on unknown keys.
 * Builds up to 0.119.1 copy an unknown sibling under
 * `launcher` verbatim, so this round-trips through a
 * downgrade untouched and unquarantined. Absent (null)
 * means automatic filing is on, the smart default, and
 * the namespace is omitted entirely (P-3); an explicit
 * choice, including on chosen in Settings, is written.
 */
internal data class DikcizKnownAppsSettings(
    val autoFile: Boolean? = null,
) {
    val isDefault: Boolean
        get() = this == DikcizKnownAppsSettings()

    /** Absent is on (smart default); off is suggest-only. */
    val effectiveAutoFile: Boolean
        get() = autoFile ?: true
}

internal object DikcizKnownAppsCodec {
    const val NAMESPACE_KEY = "knownApps"
    const val VERSION_KEY = "version"
    const val AUTO_FILE_KEY = "autoFile"
    const val VERSION = 1
    val KEYS = setOf(VERSION_KEY, AUTO_FILE_KEY)

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): DikcizKnownAppsSettings {
        if (!launcher.has(NAMESPACE_KEY) ||
            launcher.isNull(NAMESPACE_KEY)
        ) {
            return DikcizKnownAppsSettings()
        }
        val here = "$context.$NAMESPACE_KEY"
        val document = launcher.get(NAMESPACE_KEY) as? JSONObject
            ?: throw HomeConfigException("$here must be an object")
        DikcizStrictJson.requireOnlyKeys(document, KEYS, here)
        DikcizStrictJson.requireVersion(document, here, VERSION)
        return DikcizKnownAppsSettings(
            autoFile = if (document.has(AUTO_FILE_KEY)) {
                DikcizStrictJson.optionalBoolean(
                    document, AUTO_FILE_KEY, here, true,
                )
            } else {
                null
            },
        )
    }

    fun validate(
        settings: DikcizKnownAppsSettings,
        context: String,
    ) {
        check(context.isNotBlank())
        check(
            settings.autoFile == null ||
                settings.effectiveAutoFile == settings.autoFile,
        )
    }

    /** Only an explicit choice is written (P-3). */
    fun DikcizKnownAppsSettings.toJson(): JSONObject {
        val document = JSONObject().put(VERSION_KEY, VERSION)
        autoFile?.let { document.put(AUTO_FILE_KEY, it) }
        return document
    }
}
