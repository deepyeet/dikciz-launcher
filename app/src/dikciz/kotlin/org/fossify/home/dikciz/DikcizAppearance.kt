package org.fossify.home.dikciz

import org.fossify.home.dikciz.ui.UiMode
import org.json.JSONObject

/**
 * `launcher.appearance` (plan 1.9): mode (PL-1.1),
 * reduceMotion and haptics (PL-1.3). Every key is added only
 * when changed, so an untouched configuration stays
 * byte-identical (P-3): mode absent keeps the existing
 * theme (new installs resolve to System), reduceMotion
 * absent is off, haptics absent is on. Older versions
 * preserve the namespace verbatim and ignore it.
 */
internal data class DikcizAppearanceConfiguration(
    val mode: UiMode? = null,
    val reduceMotion: Boolean = false,
    val haptics: Boolean = true,
) {
    val isDefault: Boolean
        get() = this == DikcizAppearanceConfiguration()
}

internal object DikcizAppearanceCodec {
    const val APPEARANCE_KEY = "appearance"
    private const val MODE_KEY = "mode"
    private const val REDUCE_MOTION_KEY = "reduceMotion"
    private const val HAPTICS_KEY = "haptics"
    private val KEYS = setOf(MODE_KEY, REDUCE_MOTION_KEY, HAPTICS_KEY)

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): DikcizAppearanceConfiguration {
        if (!launcher.has(APPEARANCE_KEY) ||
            launcher.isNull(APPEARANCE_KEY)
        ) {
            return DikcizAppearanceConfiguration()
        }
        val document = launcher.get(APPEARANCE_KEY) as? JSONObject
            ?: throw HomeConfigException(
                "$context.$APPEARANCE_KEY must be an object",
            )
        val keys = document.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key !in KEYS) {
                throw HomeConfigException(
                    "$context.$APPEARANCE_KEY contains an " +
                        "unsupported field: $key",
                )
            }
        }
        val mode = if (document.has(MODE_KEY)) {
            val value = document.get(MODE_KEY) as? String
                ?: throw HomeConfigException(
                    "$context.$APPEARANCE_KEY.$MODE_KEY " +
                        "must be a string",
                )
            UiMode.fromPersistedValue(value)
                ?: throw HomeConfigException(
                    "$context.$APPEARANCE_KEY.$MODE_KEY is " +
                        "not light, dark or system",
                )
        } else {
            null
        }
        fun boolean(key: String, fallback: Boolean): Boolean {
            if (!document.has(key)) return fallback
            return document.get(key) as? Boolean
                ?: throw HomeConfigException(
                    "$context.$APPEARANCE_KEY.$key must be " +
                        "a boolean",
                )
        }
        return DikcizAppearanceConfiguration(
            mode = mode,
            reduceMotion = boolean(REDUCE_MOTION_KEY, false),
            haptics = boolean(HAPTICS_KEY, true),
        )
    }

    fun validate(
        configuration: DikcizAppearanceConfiguration,
        context: String,
    ) {
        // All fields are enum/boolean by construction; the
        // strict boundary is parseOptional. Kept for symmetry
        // with the other namespace codecs.
        check(context.isNotBlank())
        check(configuration.mode?.persistedValue?.isNotBlank() ?: true)
    }

    /** Only changed keys are written (plan 1.9). */
    fun DikcizAppearanceConfiguration.toJson(): JSONObject {
        val document = JSONObject()
        mode?.let { document.put(MODE_KEY, it.persistedValue) }
        if (reduceMotion) document.put(REDUCE_MOTION_KEY, true)
        if (!haptics) document.put(HAPTICS_KEY, false)
        return document
    }
}
