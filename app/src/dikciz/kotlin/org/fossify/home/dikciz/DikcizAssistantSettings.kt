package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import org.json.JSONObject

/**
 * `launcher.assistant` (G9): which app text and links are
 * sent to, chosen on the phone. A strict sibling namespace
 * like `launcher.knownApps`: older builds copy it verbatim
 * and ignore it, so the choice survives a downgrade.
 *
 * Absent means today's behaviour: the Muse app
 * ([DikcizBridges.MUSE_PACKAGE]) when it is installed, and
 * otherwise a system chooser. Only where text and links are
 * sent follows the choice. Archive protection and the
 * pending-notification count stay tied to the fixed Muse
 * package: a chosen app inherits neither trust nor counts.
 * Command names (`museOpen`, `museStatus`) do not change.
 */
internal data class DikcizAssistantSettings(
    /** Flattened component ("package/class"), or null. */
    val component: String? = null,
) {
    val isDefault: Boolean
        get() = this == DikcizAssistantSettings()

    fun componentName(): ComponentName? =
        component?.let { ComponentName.unflattenFromString(it) }
}

internal object DikcizAssistantCodec {
    const val NAMESPACE_KEY = "assistant"
    const val VERSION_KEY = "version"
    const val COMPONENT_KEY = "component"
    const val VERSION = 1
    val KEYS = setOf(VERSION_KEY, COMPONENT_KEY)

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): DikcizAssistantSettings {
        if (!launcher.has(NAMESPACE_KEY) ||
            launcher.isNull(NAMESPACE_KEY)
        ) {
            return DikcizAssistantSettings()
        }
        val here = "$context.$NAMESPACE_KEY"
        val document = launcher.get(NAMESPACE_KEY) as? JSONObject
            ?: throw HomeConfigException("$here must be an object")
        DikcizStrictJson.requireOnlyKeys(document, KEYS, here)
        DikcizStrictJson.requireVersion(document, here, VERSION)
        val component = if (document.has(COMPONENT_KEY)) {
            document.get(COMPONENT_KEY) as? String
                ?: throw HomeConfigException(
                    "$here.$COMPONENT_KEY must be a string",
                )
        } else {
            null
        }
        return DikcizAssistantSettings(component).also {
            validate(it, here)
        }
    }

    fun validate(settings: DikcizAssistantSettings, context: String) {
        check(context.isNotBlank())
        val component = settings.component ?: return
        val parsed = ComponentName.unflattenFromString(component)
            ?: throw HomeConfigException(
                "$context.$COMPONENT_KEY is not a component name",
            )
        if (FrecencyPackages.isOwn(parsed.packageName)) {
            throw HomeConfigException(
                "$context.$COMPONENT_KEY must not name Frecency itself",
            )
        }
    }

    /** Only an explicit choice is written. */
    fun DikcizAssistantSettings.toJson(): JSONObject {
        val document = JSONObject().put(VERSION_KEY, VERSION)
        component?.let { document.put(COMPONENT_KEY, it) }
        return document
    }
}

/** Where a text or link send goes. */
internal enum class DikcizAssistantMode {
    /** The owner chose a component on the phone. */
    Chosen,

    /** No choice: the Muse app, as before G9. */
    DefaultMuse,

    /** No choice and Muse is absent: system chooser. */
    Chooser,
}

internal object DikcizAssistantChoice {
    fun mode(
        settings: DikcizAssistantSettings,
        museInstalled: Boolean,
    ): DikcizAssistantMode = when {
        settings.componentName() != null -> DikcizAssistantMode.Chosen
        museInstalled -> DikcizAssistantMode.DefaultMuse
        else -> DikcizAssistantMode.Chooser
    }

    /** The saved choice; unreadable config means no choice. */
    fun read(context: Context): DikcizAssistantSettings =
        runCatching {
            HomeConfigStore(context).loadOrCreate().assistant
        }.getOrDefault(DikcizAssistantSettings())

    /** Save (or clear, with null) the choice from the phone UI. */
    fun save(context: Context, component: ComponentName?) {
        val store = HomeConfigStore(context)
        store.withConfigurationLock {
            val current = store.loadOrCreate()
            store.save(
                current.copy(
                    assistant = DikcizAssistantSettings(
                        component?.flattenToString(),
                    ),
                ),
                DikcizUndoContext.fromActor(
                    DikcizActor.ownerUi("assistant"),
                    "assistantChoice",
                ),
                knownBefore = current,
            )
        }
    }
}
