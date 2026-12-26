package org.fossify.home.dikciz

import android.content.Context
import org.fossify.home.R

/** What a right is for, in the owner's words. */
internal data class DikcizAccessPurpose(val title: String, val why: String)

/** PL-8 8.6: the Access screen's cards, everyday purposes first. */
internal object DikcizAccessPurposes {
    private val ORDER = listOf(
        DikcizDeviceAccessRequirement.HomeApp,
        DikcizDeviceAccessRequirement.UsageAccess,
        DikcizDeviceAccessRequirement.Calendar,
        DikcizDeviceAccessRequirement.Contacts,
        DikcizDeviceAccessRequirement.NotificationListener,
        DikcizDeviceAccessRequirement.Notifications,
        DikcizDeviceAccessRequirement.SharedStorage,
        DikcizDeviceAccessRequirement.NotificationPolicy,
        DikcizDeviceAccessRequirement.IgnoreBatteryOptimizations,
        DikcizDeviceAccessRequirement.ExactAlarms,
        DikcizDeviceAccessRequirement.Overlay,
        DikcizDeviceAccessRequirement.Accessibility,
        DikcizDeviceAccessRequirement.RootShell,
    )

    fun ordered(entries: List<DikcizDeviceAccessEntry>): List<DikcizDeviceAccessEntry> =
        entries.sortedBy { ORDER.indexOf(it.requirement) }

    fun of(context: Context, requirement: DikcizDeviceAccessRequirement): DikcizAccessPurpose {
        val private = DikcizInstallState.storagePlace(context) == DikcizStoragePlace.Private
        val (title, why) = when (requirement) {
            DikcizDeviceAccessRequirement.HomeApp ->
                R.string.dikciz_access_home_title to R.string.dikciz_access_home_why
            DikcizDeviceAccessRequirement.UsageAccess ->
                R.string.dikciz_access_usage_title to R.string.dikciz_access_usage_why
            DikcizDeviceAccessRequirement.Calendar ->
                R.string.dikciz_access_calendar_title to R.string.dikciz_access_calendar_why
            DikcizDeviceAccessRequirement.Contacts ->
                R.string.dikciz_access_contacts_title to R.string.dikciz_access_contacts_why
            DikcizDeviceAccessRequirement.NotificationListener ->
                R.string.dikciz_access_listener_title to R.string.dikciz_access_listener_why
            DikcizDeviceAccessRequirement.Notifications ->
                R.string.dikciz_access_post_title to R.string.dikciz_access_post_why
            DikcizDeviceAccessRequirement.SharedStorage -> if (private) {
                R.string.dikciz_access_files_title to R.string.dikciz_access_files_private_why
            } else {
                R.string.dikciz_access_files_title to R.string.dikciz_access_files_shared_why
            }
            DikcizDeviceAccessRequirement.NotificationPolicy ->
                R.string.dikciz_access_dnd_title to R.string.dikciz_access_dnd_why
            DikcizDeviceAccessRequirement.IgnoreBatteryOptimizations ->
                R.string.dikciz_access_battery_title to R.string.dikciz_access_battery_why
            DikcizDeviceAccessRequirement.ExactAlarms ->
                R.string.dikciz_access_alarms_title to R.string.dikciz_access_alarms_why
            DikcizDeviceAccessRequirement.Overlay ->
                R.string.dikciz_access_overlay_title to R.string.dikciz_access_overlay_why
            DikcizDeviceAccessRequirement.Accessibility ->
                R.string.dikciz_access_accessibility_title to R.string.dikciz_access_accessibility_why
            DikcizDeviceAccessRequirement.RootShell ->
                R.string.dikciz_device_access_root_shell to R.string.dikciz_access_root_why
        }
        return DikcizAccessPurpose(context.getString(title), context.getString(why))
    }
}
