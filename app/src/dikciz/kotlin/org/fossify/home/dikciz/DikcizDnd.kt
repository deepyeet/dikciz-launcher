package org.fossify.home.dikciz

import android.app.NotificationManager
import android.content.Context
import org.json.JSONObject


/**
 * Do Not Disturb (design §6.4, T4 sole home for backlog item 19).
 *
 * `ACCESS_NOTIFICATION_POLICY` is declared in T4 with this
 * justification: it is special access the owner grants/revokes in
 * Android Settings, it carries no data access (no notification
 * content — that would need the separate listener gate),
 * and without declaring it `setInterruptionFilter` can never work
 * even for an owner who wants it. Default is ungranted; every path
 * reports `permission_required` honestly instead of prompting or
 * pretending. Reading the current filter does not require the
 * grant on current Android (the state snapshot already reads it),
 * but a platform refusal is reported, never masked.
 */
internal enum class DikcizDndFilter(
    val persistedValue: String,
    val androidValue: Int,
) {
    All("all", NotificationManager.INTERRUPTION_FILTER_ALL),
    Priority("priority", NotificationManager.INTERRUPTION_FILTER_PRIORITY),
    None("none", NotificationManager.INTERRUPTION_FILTER_NONE),
    Alarms("alarms", NotificationManager.INTERRUPTION_FILTER_ALARMS),
    ;

    companion object {
        fun fromPersistedValue(value: String): DikcizDndFilter? =
            entries.firstOrNull { it.persistedValue == value }

        fun fromAndroidValue(value: Int): DikcizDndFilter? =
            entries.firstOrNull { it.androidValue == value }
    }
}

internal object DikcizDnd {
    const val SETTINGS_ACTION =
        "android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS"

    fun policyAccessGranted(context: Context): Boolean =
        context.hasNotificationPolicyAccess()

    /** Current filter, or null when Android reports unknown/refuses. */
    fun currentFilter(context: Context): DikcizDndFilter? {
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return null
        val value = runCatching { manager.currentInterruptionFilter }
            .getOrNull() ?: return null
        return DikcizDndFilter.fromAndroidValue(value)
    }

    fun document(context: Context): JSONObject {
        val granted = policyAccessGranted(context)
        val filter = currentFilter(context)
        return JSONObject()
            .put("filter", filter?.persistedValue ?: "unknown")
            .put("policyAccessGranted", granted)
            .put("canSet", granted)
            .put(
                "state",
                when {
                    filter == null -> "unavailable"
                    granted -> "available"
                    else -> "read_only"
                },
            )
            .apply {
                if (!granted) {
                    put(
                        "recovery",
                        JSONObject()
                            .put("action", SETTINGS_ACTION)
                            .put(
                                "message",
                                "Grant Do Not Disturb access to Frecency in " +
                                    "Android Settings to let it set the filter. " +
                                    "Nothing is granted by default.",
                            ),
                    )
                }
            }
    }

    /**
     * Set the filter. Returns the resulting document with an honest
     * outcome: `applied`, `permission_required` (no policy access;
     * nothing changed), or `unavailable`.
     */
    fun setFilter(context: Context, filter: DikcizDndFilter): JSONObject {
        if (!policyAccessGranted(context)) {
            return document(context)
                .put("outcome", "permission_required")
                .put("requestedFilter", filter.persistedValue)
        }
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return document(context)
                .put("outcome", "unavailable")
                .put("requestedFilter", filter.persistedValue)
        return try {
            manager.setInterruptionFilter(filter.androidValue)
            document(context)
                .put(
                    "outcome",
                    if (currentFilter(context) == filter) {
                        "applied"
                    } else {
                        "requested"
                    },
                )
                .put("requestedFilter", filter.persistedValue)
        } catch (_: SecurityException) {
            document(context)
                .put("outcome", "permission_required")
                .put("requestedFilter", filter.persistedValue)
        }
    }

    /** Gesture toggle: all -> priority, anything else -> all. */
    fun toggle(context: Context): JSONObject {
        val target = if (currentFilter(context) == DikcizDndFilter.All) {
            DikcizDndFilter.Priority
        } else {
            DikcizDndFilter.All
        }
        return setFilter(context, target)
    }
}

