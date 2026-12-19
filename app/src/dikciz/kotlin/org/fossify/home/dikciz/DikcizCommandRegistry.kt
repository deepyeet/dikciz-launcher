package org.fossify.home.dikciz

import org.json.JSONObject

/**
 * T1a classification registry (design R1). The key is a cell:
 * (commandType, selectorPredicate), where the predicate partitions the
 * type's validated requests over its discriminator fields (every string-enum
 * selector plus boolean discriminators with security effect). A missing or
 * invalid discriminator matches no cell and is the deny cell for every
 * non-owner actor. DATA_READ/DATA_WRITE are split by resource domain, each
 * with its own script bucket grant; there is no umbrella data grant.
 *
 * Widget/custom verdicts are final for placed content: there is no grant
 * mechanism on those bridges, so a sensitive cell stays denied however the
 * content was activated. Activation pins (DikcizActivationPins) additionally
 * gate whether owner content runs at all.
 */
internal data class DikcizCommandCell(
    val type: String,
    val predicate: Map<String, String>,
    val bucket: String,
    val scriptGrant: String?,
    val widgetAllowed: Boolean,
    val safeModeAllowed: Boolean,
    val readOnly: Boolean,
    val resultFilterClass: String,
    val schemaFilterClass: String,
    val policyFamily: String,
) {
    val id: String
        get() = if (predicate.isEmpty()) type else type + predicate.entries.sortedBy { it.key }
            .joinToString(",", "[", "]") { it.key + "=" + it.value }
}

internal object DikcizCommandRegistry {
    const val ABSENT = "<absent>"
    const val OTHER = "<other>"
    const val INTENT_ACTION_VIEW = "android.intent.action.VIEW"
    const val INTENT_ACTION_SHOW_ALARMS =
        "android.intent.action.SHOW_ALARMS"
    const val OWNER_COLLECTION = "<owner>"
    const val RESERVED_COLLECTION = "<reserved>"

    /** Local-only command types (none after the 0.53 cleanup). */
    val LOCAL_TYPES = emptySet<String>()

    // Buckets split out of an older bucket so existing script grants do
    // not silently widen: chrome used to ride LAUNCHER/commandLauncher,
    // which would have handed every commandLauncher script chromeSet.
    // LAUNCHER.chrome and CONTROL_KEEPALIVE each need their own grant.


    private fun cell(
        type: String,
        predicate: String,
        bucket: String,
        scriptGrant: String?,
        widget: Boolean,
        safeMode: Boolean,
        readOnly: Boolean,
        resultClass: String,
        schemaClass: String,
        family: String,
    ): DikcizCommandCell = DikcizCommandCell(
        type = type,
        predicate = if (predicate.isEmpty()) emptyMap() else predicate.split("|").associate {
            it.substringBefore("=") to it.substringAfter("=")
        },
        bucket = bucket,
        scriptGrant = scriptGrant,
        widgetAllowed = widget,
        safeModeAllowed = safeMode,
        readOnly = readOnly,
        resultFilterClass = resultClass,
        schemaFilterClass = schemaClass,
        policyFamily = family,
    )

    val SELECTOR_FIELDS: Map<String, List<String>> = mapOf(
        "accessibilityAction" to listOf("action"),
        "agentCardManage" to listOf("action"),
        "agentCardsPolicy" to listOf("action"),
        "addWidget" to listOf("widgetType"),
        "categoryManage" to listOf("action"),
        "appAction" to listOf("action"),
        "appCatalogue" to listOf("sort", "includeHidden"),
        "frecencyExplain" to listOf("includeHidden"),
        "appArchive" to listOf("action"),
        "profileSwitch" to listOf("dryRun"),
        "usageAnalytics" to listOf("includeHidden"),
        "assistantLibrary" to listOf("action"),
        "assistantLibraryManage" to listOf("action"),
        "automationSimulate" to listOf("language"),
        "backupRestore" to listOf("activateAutomation"),
        "contentQuery" to listOf("resource"),
        "contentWrite" to listOf("operation", "resource"),
        "fileManage" to listOf("action"),
        "intent" to listOf("intentType", "action"),
        "notificationManage" to listOf("action"),
        "pageManage" to listOf("action"),
        "providerManage" to listOf("action"),
        "remoteTokens" to listOf("action"),
        "appearanceGet" to listOf("scope"),
        "appearanceSet" to listOf("scope"),
        "scriptManage" to listOf("action"),
        "scriptAuthorityManage" to listOf("action"),
        "resourceControl" to listOf("target"),
        "restart" to listOf("safeMode"),
        "searchIndex" to listOf("action", "collection"),
        "searchQuery" to listOf("collection"),
        "searchRead" to listOf("collection"),
        "shell" to listOf("root", "backend"),
        "shellSessionStart" to listOf("root"),
        "shellStream" to listOf("root"),
        "widgetManage" to listOf("action"),
        // T6 bridge discriminators.
        "intentTyped" to listOf("kind"),
        "museOpen" to listOf("action"),
        "roleRequest" to listOf("role"),
        "shareInboxManage" to listOf("action"),
        // T7 privileged discriminators (design §8).
        "accessibilityGesture" to listOf("gesture"),
        "accessibilityGlobalAction" to listOf("action"),
        // T8 data-surface discriminator.
        "dataProjection" to listOf("kind"),
        // T9 playbook discriminators: dry-run cells are read-only
        // and safe-mode allowed; real runs are neither. Activation
        // action cells are owner-only (pipeline-enforced).
        // T10 lifecycle discriminators: dry-run backup is a
        // read-only validation cell; token lifecycle splits
        // status read from expired prune.
        "tokenLifecycle" to listOf("action"),
    )

    val CELLS: List<DikcizCommandCell> = listOf(
        cell("accessibilityAction", "action=click", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=longClick", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=focus", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=clearFocus", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=scrollForward", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=scrollBackward", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=setText", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=select", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=copy", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=paste", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilitySnapshot", "", "UI_CONTROL", "commandUiControl", false, true, true, "standard", "standard", "ui_control"),
        cell("agentCardManage", "action=dismiss", "AGENT_CARDS", "commandAgentCards", false, false, false, "standard", "standard", "agentCards"),
        cell("agentCardManage", "action=snooze", "AGENT_CARDS", "commandAgentCards", false, false, false, "standard", "standard", "agentCards"),
        cell("agentCardPost", "", "AGENT_CARDS", "commandAgentCards", false, false, false, "standard", "standard", "agentCards"),
        cell("agentCardsList", "", "AGENT_CARDS", "commandAgentCards", false, false, false, "standard", "standard", "agentCards"),
        cell("agentCardsPolicy", "action=get", "AGENT_CARDS.policy", "commandAgentCardsPolicy", false, false, true, "standard", "standard", "agentCards"),
        cell("agentCardsPolicy", "action=set", "AGENT_CARDS.policy", "commandAgentCardsPolicy", false, false, false, "standard", "standard", "agentCards"),
        cell("activityCancel", "", "AUDIT", "commandAudit", false, false, false, "standard", "standard", "audit"),
        cell("activityConfigure", "", "AUDIT", "commandAudit", false, false, false, "standard", "standard", "audit"),
        cell("activityRead", "", "AUDIT", "commandAudit", false, false, true, "standard", "standard", "audit"),
        cell("addWidget", "widgetType=html", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("addWidget", "widgetType=appGroup", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("addWidget", "widgetType=scriptDashboard", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("addWidget", "widgetType=suggestions", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("addWidget", "widgetType=categories", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("appAction", "action=launch", "APPS", "commandApps", true, false, false, "standard", "appActionSubset", "apps"),
        cell("appAction", "action=addShortcut", "LAUNCHER", "commandLauncher", false, false, false, "standard", "appActionSubset", "layoutMutation"),
        cell("appAction", "action=appInfo", "APPS", "commandApps", true, false, false, "standard", "appActionSubset", "apps"),
        cell("appAction", "action=uninstall", "DEVICE_CONTROL", "commandDeviceControl", false, false, false, "standard", "appActionSubset", "device_control"),
        cell("appAction", "action=forceStop", "DEVICE_CONTROL", "commandDeviceControl", false, false, false, "standard", "appActionSubset", "device_control"),
        cell("appCatalogue", "sort=label|includeHidden=false", "DATA_READ.appInventory", "commandDataRead.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=label|includeHidden=<absent>", "DATA_READ.appInventory", "commandDataRead.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=label|includeHidden=true", "LAUNCHER.frecency", "commandFrecency", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=foreground|includeHidden=false", "DATA_READ.usage", "commandDataRead.usage", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=foreground|includeHidden=<absent>", "DATA_READ.usage", "commandDataRead.usage", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=foreground|includeHidden=true", "LAUNCHER.frecency", "commandFrecency", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=frecency|includeHidden=false", "DATA_READ.usage", "commandFrecencyRead", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=frecency|includeHidden=<absent>", "DATA_READ.usage", "commandFrecencyRead", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=frecency|includeHidden=true", "LAUNCHER.frecency", "commandFrecency", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=<absent>|includeHidden=false", "DATA_READ.appInventory", "commandDataRead.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=<absent>|includeHidden=<absent>", "DATA_READ.appInventory", "commandDataRead.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=<absent>|includeHidden=true", "LAUNCHER.frecency", "commandFrecency", false, false, true, "standard", "standard", "dataRead"),
        cell("appIcon", "", "DATA_READ.appInventory", "commandDataRead.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("assistantLibrary", "action=list", "AUTOMATION", "commandAutomation", false, false, false, "standard", "standard", "automation"),
        cell("assistantLibrary", "action=inspect", "AUTOMATION", "commandAutomation", false, false, false, "standard", "standard", "automation"),
        cell("assistantLibrary", "action=read", "AUTOMATION", "commandAutomation", false, false, false, "standard", "standard", "automation"),
        cell("assistantLibrary", "action=loadSkill", "AUTOMATION", "commandAutomation", false, false, false, "standard", "standard", "automation"),
        cell("assistantLibraryManage", "action=save", "AUTOMATION", "commandAutomation", false, false, false, "standard", "standard", "automation"),
        cell("assistantLibraryManage", "action=setEnabled", "AUTOMATION", "commandAutomation", false, false, false, "standard", "standard", "automation"),
        cell("assistantLibraryManage", "action=delete", "AUTOMATION", "commandAutomation", false, false, false, "standard", "standard", "automation"),
        cell("assistantLibraryValidate", "", "AUTOMATION", "commandAutomation", false, false, true, "standard", "standard", "automation"),
        cell("automationDispatch", "", "WRAPPER", "commandWrapper", true, false, false, "standard", "standard", "wrapper"),
        cell("automationHistory", "", "AUDIT", "commandAudit", false, false, true, "standard", "standard", "audit"),
        cell("automationHistoryEvent", "", "AUDIT", "commandAudit", false, false, true, "standard", "standard", "audit"),
        cell("automationServiceSync", "", "AUTOMATION", "commandAutomation", false, false, false, "standard", "standard", "automation"),
        cell("automationSimulate", "language=lua", "WRAPPER", "commandWrapper", false, false, true, "standard", "standard", "wrapper"),
        cell("automationSimulate", "language=javascript", "WRAPPER", "commandWrapper", false, false, true, "standard", "standard", "wrapper"),
        cell("automationSimulate", "language=<absent>", "WRAPPER", "commandWrapper", false, false, true, "standard", "standard", "wrapper"),
        cell("automationStatus", "", "AUDIT", "commandAudit", false, true, true, "standard", "standard", "audit"),
        cell("automationTrigger", "", "WRAPPER", "commandWrapper", false, false, false, "standard", "standard", "wrapper"),
        cell("backupCreate", "", "BACKUP", "commandBackup", false, false, false, "standard", "standard", "backup"),
        cell("backupPreview", "", "BACKUP", "commandBackup", false, false, false, "standard", "standard", "backup"),
        cell("backupRestore", "activateAutomation=true", "BACKUP", "commandBackup", false, false, false, "standard", "standard", "backup"),
        cell("backupRestore", "activateAutomation=false", "BACKUP", "commandBackup", false, false, false, "standard", "standard", "backup"),
        cell("backupRestore", "activateAutomation=<absent>", "BACKUP", "commandBackup", false, false, false, "standard", "standard", "backup"),
        cell("backupsList", "", "BACKUP", "commandBackup", false, false, false, "standard", "standard", "backup"),
        cell("capabilities", "", "CAPABILITIES", "commandCapabilities", false, true, true, "standard", "standard", "capabilities"),
        cell("chromeGet", "", "LAUNCHER.chrome", "commandLauncherChrome", false, true, true, "standard", "standard", "layoutMutation"),
        // T4 cells: dedicated buckets/script grants, denied to
        // widgets and custom apps. Reads are safe-mode allowed;
        // mutations, search execution and DND set are not. Dry-run
        // profile/mode cells write nothing, so they are safe-mode
        // allowed like the reads (docs/code aligned, 0.44.1).
        // Search update/query/execute are split script buckets
        // (0.44.1); registry read rides the update bucket.
        cell("gesturesGet", "", "LAUNCHER.gestures", "commandGestures", false, true, true, "standard", "standard", "layoutMutation"),
        cell("gesturesUpdate", "", "LAUNCHER.gestures", "commandGestures", false, false, false, "standard", "standard", "layoutMutation"),
        cell("searchProvidersGet", "", "LAUNCHER.searchProviders", "commandSearchProviders.update", false, true, true, "standard", "standard", "t4PrivateState"),
        cell("searchProvidersUpdate", "", "LAUNCHER.searchProviders", "commandSearchProviders.update", false, false, false, "standard", "standard", "layoutMutation"),
        cell("searchProvidersQuery", "", "LAUNCHER.searchProviders", "commandSearchProviders.query", false, false, true, "standard", "standard", "dataRead"),
        cell("searchProviderExecute", "", "DEVICE_CONTROL.searchProvider", "commandSearchProviders.execute", false, false, false, "standard", "standard", "deviceControl"),
        cell("profilesList", "", "LAUNCHER.profiles", "commandProfiles", false, true, true, "standard", "standard", "layoutMutation"),
        cell("profileSwitch", "dryRun=true", "LAUNCHER.profiles", "commandProfiles", false, true, true, "standard", "standard", "layoutMutation"),
        cell("profileSwitch", "dryRun=false", "LAUNCHER.profiles", "commandProfiles", false, false, false, "standard", "standard", "layoutMutation"),
        cell("profileSwitch", "dryRun=<absent>", "LAUNCHER.profiles", "commandProfiles", false, false, false, "standard", "standard", "layoutMutation"),
        cell("profilesUpdate", "", "LAUNCHER.profiles", "commandProfiles", false, false, false, "standard", "standard", "layoutMutation"),
        // Categories (0.78.0): dedicated bucket/script grant,
        // denied to widgets. List/suggest are safe-mode reads;
        // manage mutations are not.
        cell("categoriesList", "", "LAUNCHER.categories", "commandCategories", false, true, true, "standard", "standard", "layoutMutation"),
        cell("categorySuggest", "", "LAUNCHER.categories", "commandCategories", false, true, true, "standard", "standard", "layoutMutation"),
        cell("categoryManage", "action=create", "LAUNCHER.categories", "commandCategories", false, false, false, "standard", "standard", "layoutMutation"),
        cell("categoryManage", "action=rename", "LAUNCHER.categories", "commandCategories", false, false, false, "standard", "standard", "layoutMutation"),
        cell("categoryManage", "action=delete", "LAUNCHER.categories", "commandCategories", false, false, false, "standard", "standard", "layoutMutation"),
        cell("categoryManage", "action=assign", "LAUNCHER.categories", "commandCategories", false, false, false, "standard", "standard", "layoutMutation"),
        cell("categoryManage", "action=unassign", "LAUNCHER.categories", "commandCategories", false, false, false, "standard", "standard", "layoutMutation"),
        cell("dndGet", "", "DEVICE_CONTROL.dnd", "commandDnd.read", false, true, true, "standard", "standard", "deviceControl"),
        cell("dndSet", "", "DEVICE_CONTROL.dnd", "commandDnd", false, false, false, "standard", "standard", "deviceControl"),
        cell("chromeSet", "", "LAUNCHER.chrome", "commandLauncherChrome", false, false, false, "standard", "standard", "layoutMutation"),
        // Settings tranche: dedicated buckets (G1). Gets are
        // safe-mode reads; sets are not. limitsSet/controlPortsSet/
        // tsnetSet/scriptAuthorityManage ride the inert
        // commandSettingsAdmin bucket and are owner-only in the
        // pipeline; scriptManage is delegable explicit only.
        // Diagnostics ride AUDIT/commandAudit; tsnet/listener
        // status are safe-mode reads, log/crash/bundle are not
        // (bundle safeMode=false explicitly).
        cell("loggingGet", "", "LAUNCHER.logging", "commandLauncherLogging", false, true, true, "standard", "standard", "settings"),
        cell("loggingSet", "", "LAUNCHER.logging", "commandLauncherLogging", false, false, false, "standard", "standard", "settings"),
        cell("limitsGet", "", "LAUNCHER.limits", "commandLauncherLimits", false, true, true, "standard", "standard", "settings"),
        cell("limitsSet", "", "LAUNCHER.limits", "commandSettingsAdmin", false, false, false, "standard", "standard", "settings"),
        cell("appearanceGet", "scope=widgetDefault", "LAUNCHER.appearance", "commandLauncherAppearance", false, true, true, "standard", "standard", "settings"),
        cell("appearanceGet", "scope=background", "LAUNCHER.appearance", "commandLauncherAppearance", false, true, true, "standard", "standard", "settings"),
        cell("appearanceGet", "scope=themeFile", "LAUNCHER.appearance", "commandLauncherAppearance", false, true, true, "standard", "standard", "settings"),
        cell("appearanceSet", "scope=widgetDefault", "LAUNCHER.appearance", "commandLauncherAppearance", false, false, false, "standard", "standard", "settings"),
        cell("appearanceSet", "scope=background", "LAUNCHER.appearance", "commandLauncherAppearance", false, false, false, "standard", "standard", "settings"),
        cell("appearanceSet", "scope=themeFile", "LAUNCHER.appearance", "commandSettingsAdmin", false, false, false, "standard", "standard", "settings"),
        cell("scriptManage", "action=create", "LAUNCHER.scripts", "commandScriptManage", false, false, false, "standard", "standard", "settings"),
        cell("scriptManage", "action=update", "LAUNCHER.scripts", "commandScriptManage", false, false, false, "standard", "standard", "settings"),
        cell("scriptManage", "action=delete", "LAUNCHER.scripts", "commandScriptManage", false, false, false, "standard", "standard", "settings"),
        cell("scriptManage", "action=enable", "LAUNCHER.scripts", "commandScriptManage", false, false, false, "standard", "standard", "settings"),
        cell("scriptManage", "action=setSource", "LAUNCHER.scripts", "commandScriptManage", false, false, false, "standard", "standard", "settings"),
        cell("scriptAuthorityManage", "action=policyUpsert", "LAUNCHER.scripts", "commandSettingsAdmin", false, false, false, "standard", "standard", "settings"),
        cell("scriptAuthorityManage", "action=policyDelete", "LAUNCHER.scripts", "commandSettingsAdmin", false, false, false, "standard", "standard", "settings"),
        cell("scriptAuthorityManage", "action=subscriptionUpsert", "LAUNCHER.scripts", "commandSettingsAdmin", false, false, false, "standard", "standard", "settings"),
        cell("scriptAuthorityManage", "action=subscriptionDelete", "LAUNCHER.scripts", "commandSettingsAdmin", false, false, false, "standard", "standard", "settings"),
        cell("controlPortsGet", "", "LAUNCHER.ports", "commandLauncherPorts", false, true, true, "standard", "standard", "settings"),
        cell("controlPortsSet", "", "LAUNCHER.ports", "commandSettingsAdmin", false, false, false, "standard", "standard", "settings"),
        cell("tsnetSet", "", "LAUNCHER.tsnet", "commandSettingsAdmin", false, false, false, "standard", "standard", "settings"),
        cell("launcherLogsTail", "", "AUDIT", "commandAudit", false, false, true, "standard", "standard", "audit"),
        cell("crashLogs", "", "AUDIT", "commandAudit", false, false, true, "standard", "standard", "audit"),
        cell("tsnetStatus", "", "AUDIT", "commandAudit", false, true, true, "standard", "standard", "audit"),
        cell("listenerStatus", "", "AUDIT", "commandAudit", false, true, true, "standard", "standard", "audit"),
        cell("diagnosticsBundle", "", "AUDIT", "commandAudit", false, false, true, "standard", "standard", "audit"),
        cell("frecencyGet", "", "LAUNCHER.frecency", "commandFrecency", false, true, true, "standard", "standard", "layoutMutation"),
        cell("frecencyUpdate", "", "LAUNCHER.frecency", "commandFrecency", false, false, false, "standard", "standard", "layoutMutation"),
        cell("frecencyExplain", "includeHidden=false", "DATA_READ.usage", "commandFrecencyRead", false, false, true, "standard", "standard", "dataRead"),
        cell("frecencyExplain", "includeHidden=<absent>", "DATA_READ.usage", "commandFrecencyRead", false, false, true, "standard", "standard", "dataRead"),
        cell("frecencyExplain", "includeHidden=true", "LAUNCHER.frecency", "commandFrecency", false, false, true, "standard", "standard", "dataRead"),
        // 0.57.0 app archive: list names hidden-surface packages
        // (frecency cell, handler re-checks hidden authority);
        // unused is a usage read with hidden packages filtered;
        // archive/unarchive mutate launcher state.
        cell("appArchive", "action=list", "LAUNCHER.frecency", "commandFrecency", false, false, true, "standard", "standard", "dataRead"),
        cell("appArchive", "action=unused", "DATA_READ.usage", "commandFrecencyRead", false, false, true, "standard", "standard", "dataRead"),
        cell("appArchive", "action=archive", "LAUNCHER.frecency", "commandFrecency", false, false, false, "standard", "standard", "layoutMutation"),
        cell("appArchive", "action=unarchive", "LAUNCHER.frecency", "commandFrecency", false, false, false, "standard", "standard", "layoutMutation"),
        cell("configDiff", "", "CONFIG", "commandConfigDiff", false, true, true, "standard", "standard", "config"),
        cell("configGet", "", "CONFIG", "commandConfig", false, true, true, "standard", "standard", "config"),
        cell("configReplace", "", "CONFIG", "commandConfig", false, true, false, "standard", "standard", "config"),
        cell("configSeed", "", "CONFIG", "commandConfig", false, true, false, "standard", "standard", "config"),
        cell("configValidate", "", "CONFIG", "commandConfig", false, true, true, "standard", "standard", "config"),
        cell("contentBatch", "", "WRAPPER", "commandWrapper", false, false, false, "standard", "contentResource", "wrapper"),
        cell("contentQuery", "resource=contacts", "DATA_READ.contacts", "commandDataRead.contacts", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=phones", "DATA_READ.contacts", "commandDataRead.contacts", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=emails", "DATA_READ.contacts", "commandDataRead.contacts", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=rawContacts", "DATA_READ.contacts", "commandDataRead.contacts", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=contactData", "DATA_READ.contacts", "commandDataRead.contacts", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=calendars", "DATA_READ.calendar", "commandDataRead.calendar", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=calendarEvents", "DATA_READ.calendar", "commandDataRead.calendar", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=calendarInstances", "DATA_READ.calendar", "commandDataRead.calendar", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=calendarReminders", "DATA_READ.calendar", "commandDataRead.calendar", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentWrite", "operation=create|resource=rawContacts", "DATA_WRITE.contacts", "commandDataWrite.contacts", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=create|resource=contactData", "DATA_WRITE.contacts", "commandDataWrite.contacts", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=create|resource=calendarEvents", "DATA_WRITE.calendar", "commandDataWrite.calendar", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=create|resource=calendarReminders", "DATA_WRITE.calendar", "commandDataWrite.calendar", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=update|resource=rawContacts", "DATA_WRITE.contacts", "commandDataWrite.contacts", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=update|resource=contactData", "DATA_WRITE.contacts", "commandDataWrite.contacts", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=update|resource=calendarEvents", "DATA_WRITE.calendar", "commandDataWrite.calendar", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=update|resource=calendarReminders", "DATA_WRITE.calendar", "commandDataWrite.calendar", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=delete|resource=rawContacts", "DATA_WRITE.contacts", "commandDataWrite.contacts", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=delete|resource=contactData", "DATA_WRITE.contacts", "commandDataWrite.contacts", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=delete|resource=calendarEvents", "DATA_WRITE.calendar", "commandDataWrite.calendar", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=delete|resource=calendarReminders", "DATA_WRITE.calendar", "commandDataWrite.calendar", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("controlStatus", "", "AUDIT", "commandAudit", false, true, true, "controlCommands", "standard", "audit"),
        cell("deviceInfo", "", "DATA_READ.deviceTelemetry", "commandDataRead.deviceTelemetry", true, true, true, "standard", "standard", "dataRead"),
        cell("deviceState", "", "DATA_READ.deviceTelemetry", "commandDataRead.deviceTelemetry", true, true, true, "standard", "standard", "dataRead"),
        cell("diagnostics", "", "AUDIT", "commandAudit", false, true, true, "standard", "standard", "audit"),
        cell("displayScreenshot", "", "UI_CONTROL", "commandUiControl", false, true, true, "standard", "standard", "ui_control"),
        cell("eventConsumerAck", "", "AUDIT", "commandAudit", false, false, false, "standard", "standard", "audit"),
        cell("eventConsumerForget", "", "AUDIT", "commandAudit", false, false, false, "standard", "standard", "audit"),
        cell("eventConsumerRead", "", "AUDIT", "commandAudit", false, false, true, "standard", "standard", "audit"),
        cell("eventConsumersList", "", "AUDIT", "commandAudit", false, false, true, "standard", "standard", "audit"),
        cell("eventJournalConfigure", "", "AUDIT", "commandAudit", false, false, false, "standard", "standard", "audit"),
        cell("eventJournalRead", "", "AUDIT", "commandAudit", false, false, true, "standard", "standard", "audit"),
        cell("eventJournalStatus", "", "AUDIT", "commandAudit", false, false, true, "standard", "standard", "audit"),
        cell("fileList", "", "DATA_READ.files", "commandDataRead.files", false, false, true, "standard", "standard", "dataRead"),
        cell("fileManage", "action=stat", "DATA_READ.files", "commandDataRead.files", false, false, true, "standard", "fileActionSubset", "dataRead"),
        cell("fileManage", "action=copy", "DATA_WRITE.files", "commandDataWrite.files", false, false, false, "standard", "fileActionSubset", "contentWrite"),
        cell("fileManage", "action=move", "DATA_WRITE.files", "commandDataWrite.files", false, false, false, "standard", "fileActionSubset", "contentWrite"),
        cell("fileManage", "action=delete", "DATA_WRITE.files", "commandDataWrite.files", false, false, false, "standard", "fileActionSubset", "contentWrite"),
        cell("fileManage", "action=search", "DATA_READ.files", "commandDataRead.files", false, false, true, "standard", "fileActionSubset", "dataRead"),
        cell("fileMkdir", "", "DATA_WRITE.files", "commandDataWrite.files", false, false, false, "standard", "standard", "contentWrite"),
        cell("fileRead", "", "DATA_READ.files", "commandDataRead.files", false, false, true, "standard", "standard", "dataRead"),
        cell("fileWrite", "", "DATA_WRITE.files", "commandDataWrite.files", false, false, false, "standard", "standard", "contentWrite"),
        cell("find", "", "UI_CONTROL", "commandUiControl", false, true, true, "standard", "standard", "ui_control"),
        cell("gridSet", "", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("homeGet", "", "LAUNCHER", "commandLauncher", false, true, true, "standard", "standard", "layoutMutation"),
        cell("htmlWidgetRendererCrash", "", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "standard", "ui_control"),
        // Placed content gets only narrow VIEW (http/https data enforced
        // in the pipeline) plus exact SHOW_ALARMS with no data (0.95.0,
        // clock widget alarm tap; same launch surface as appAction
        // launch, which placed content already holds): arbitrary
        // activity actions (settings screens, exported-component
        // invocation) and broadcasts are denied.
        cell("intentCatalogue", "", "DATA_READ.intentCatalogue", "commandDataRead.intentCatalogue", false, false, true, "standard", "standard", "dataRead"),
        cell("intent", "intentType=activity|action=android.intent.action.VIEW", "INTENT", "commandIntent", true, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=activity|action=android.intent.action.SHOW_ALARMS", "INTENT", "commandIntent", true, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=activity|action=<other>", "INTENT", "commandIntent", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=activity|action=<absent>", "INTENT", "commandIntent", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=broadcast|action=android.intent.action.VIEW", "INTENT", "commandIntent", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=broadcast|action=android.intent.action.SHOW_ALARMS", "INTENT", "commandIntent", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=broadcast|action=<other>", "INTENT", "commandIntent", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=broadcast|action=<absent>", "INTENT", "commandIntent", false, false, false, "standard", "standard", "bridgeRun"),
        cell("jobCancel", "", "WRAPPER", "commandWrapper", false, false, false, "standard", "standard", "wrapper"),
        cell("jobStart", "", "WRAPPER", "commandWrapper", false, false, false, "standard", "standard", "wrapper"),
        cell("jobStatus", "", "WRAPPER", "commandWrapper", false, false, false, "standard", "standard", "wrapper"),
        cell("jobsList", "", "WRAPPER", "commandWrapper", false, false, false, "standard", "standard", "wrapper"),
        cell("layoutApply", "", "LAUNCHER.layoutApply", "commandLayoutApply", false, false, false, "standard", "standard", "layoutMutation"),
        cell("launchApp", "", "APPS", "commandApps", true, false, false, "standard", "standard", "apps"),
        cell("launcherCatalogue", "", "DATA_READ.appInventory", "commandDataRead.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("launcherHandoff", "", "LAUNCHER", "commandLauncher", false, true, false, "standard", "standard", "layoutMutation"),
        cell("listenerKeepaliveGet", "", "CONTROL_KEEPALIVE", "commandControlKeepalive", false, true, true, "standard", "standard", "controlKeepalive"),
        cell("listenerKeepaliveSet", "", "CONTROL_KEEPALIVE", "commandControlKeepalive", false, true, false, "standard", "standard", "controlKeepalive"),
        cell("longPress", "", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "standard", "inputInjection"),
        cell("nativeDataStatus", "", "AUDIT", "commandAudit", false, false, true, "nativeResources", "standard", "audit"),
        cell("notificationManage", "action=dismiss", "DATA_WRITE.notifications", "commandDataWrite.notifications", false, false, false, "standard", "standard", "notificationAct"),
        cell("notificationManage", "action=snooze", "DATA_WRITE.notifications", "commandDataWrite.notifications", false, false, false, "standard", "standard", "notificationAct"),
        cell("notificationManage", "action=reply", "DATA_WRITE.notifications", "commandDataWrite.notifications", false, false, false, "standard", "standard", "notificationAct"),
        cell("notificationsList", "", "DATA_READ.notifications", "commandDataRead.notifications", false, false, true, "standard", "standard", "dataRead"),
        cell("openAutomationSetup", "", "DEVICE_CONTROL", "commandDeviceControl", false, false, false, "standard", "standard", "device_control"),
        cell("packageInfo", "", "DATA_READ.appInventory", "commandDataRead.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("pageManage", "action=create", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("pageManage", "action=delete", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("pageManage", "action=rename", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("pageManage", "action=move", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("pageManage", "action=lock", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("pageManage", "action=setHome", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("policyConfirm", "", "POLICY", "commandPolicy", false, true, false, "standard", "standard", "policy"),
        cell("policyGet", "", "POLICY", "commandPolicy", false, true, true, "standard", "standard", "policy"),
        cell("policySimulate", "", "POLICY", "commandPolicy", false, true, true, "standard", "standard", "policy"),
        cell("policyUpdate", "", "POLICY", "commandPolicy", false, true, false, "standard", "standard", "policy"),
        cell("policyValidate", "", "POLICY", "commandPolicy", false, true, true, "standard", "standard", "policy"),
        cell("providerCatalogue", "", "DATA_READ.appInventory", "commandDataRead.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("providerManage", "action=add", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("providerManage", "action=reconfigure", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("remoteAccessInfo", "", "TOKENS", "commandTokens", false, false, true, "standard", "standard", "tokens"),
        cell("remoteAuthDisable", "", "TOKENS", "commandTokens", false, false, false, "standard", "standard", "tokens"),
        cell("remoteAuthEnable", "", "TOKENS", "commandTokens", false, false, false, "standard", "standard", "tokens"),
        cell("remoteAuthStatus", "", "TOKENS", "commandTokens", false, false, true, "standard", "standard", "tokens"),
        cell("remoteTokens", "action=catalog", "TOKENS", "commandTokens", false, false, false, "standard", "standard", "tokens"),
        cell("remoteTokens", "action=list", "TOKENS", "commandTokens", false, false, false, "standard", "standard", "tokens"),
        cell("remoteTokens", "action=create", "TOKENS", "commandTokens", false, false, false, "standard", "standard", "tokens"),
        cell("remoteTokens", "action=update", "TOKENS", "commandTokens", false, false, false, "standard", "standard", "tokens"),
        cell("remoteTokens", "action=revoke", "TOKENS", "commandTokens", false, false, false, "standard", "standard", "tokens"),
        cell("remoteTokens", "action=rotate", "TOKENS", "commandTokens", false, false, false, "standard", "standard", "tokens"),
        cell("requestDeviceAccess", "", "DEVICE_CONTROL", "commandDeviceControl", false, false, false, "standard", "standard", "device_control"),
        cell("reset", "", "CONFIG", "commandConfig", false, true, false, "standard", "standard", "config"),
        cell("resourceControl", "target=script", "AUDIT", "commandAudit", false, false, false, "standard", "standard", "audit"),
        cell("resourceControl", "target=widget", "AUDIT", "commandAudit", false, false, false, "standard", "standard", "audit"),
        cell("resourceControl", "target=activation", "AUTOMATION", "commandAutomation", false, false, false, "standard", "standard", "automation"),
        cell("resourceControl", "target=<absent>", "AUDIT", "commandAudit", false, false, false, "standard", "standard", "audit"),
        cell("resourceUsage", "", "AUDIT", "commandAudit", false, false, true, "standard", "standard", "audit"),
        cell("restart", "safeMode=true", "LAUNCHER", "commandLauncher", false, true, false, "standard", "restartSafeMode", "layoutMutation"),
        cell("restart", "safeMode=false", "LAUNCHER", "commandLauncher", false, true, false, "standard", "restartSafeMode", "layoutMutation"),
        cell("restart", "safeMode=<absent>", "LAUNCHER", "commandLauncher", false, true, false, "standard", "restartSafeMode", "layoutMutation"),
        cell("screenshot", "", "UI_CONTROL", "commandUiControl", false, true, true, "standard", "standard", "ui_control"),
        cell("scriptLogs", "", "AUDIT", "commandAudit", false, false, true, "standard", "standard", "audit"),
        cell("scrollBy", "", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "standard", "inputInjection"),
        cell("scrollTo", "", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "standard", "inputInjection"),
        cell("searchCollections", "", "DATA_READ.searchOwner", "commandDataRead.searchOwner", false, false, true, "standard", "standard", "dataRead"),
        cell("searchIndex", "action=upsert|collection=<reserved>", "DATA_WRITE.searchOwner", "commandDataWrite.searchOwner", false, false, false, "standard", "standard", "contentWrite"),
        cell("searchIndex", "action=upsert|collection=<owner>", "DATA_WRITE.searchOwner", "commandDataWrite.searchOwner", false, false, false, "standard", "standard", "contentWrite"),
        cell("searchIndex", "action=remove|collection=<reserved>", "DATA_WRITE.searchOwner", "commandDataWrite.searchOwner", false, false, false, "standard", "standard", "contentWrite"),
        cell("searchIndex", "action=remove|collection=<owner>", "DATA_WRITE.searchOwner", "commandDataWrite.searchOwner", false, false, false, "standard", "standard", "contentWrite"),
        cell("searchIndex", "action=clear|collection=<reserved>", "DATA_WRITE.searchOwner", "commandDataWrite.searchOwner", false, false, false, "standard", "standard", "contentWrite"),
        cell("searchIndex", "action=clear|collection=<owner>", "DATA_WRITE.searchOwner", "commandDataWrite.searchOwner", false, false, false, "standard", "standard", "contentWrite"),
        cell("searchQuery", "collection=docs", "SEARCH_DOCS", null, true, true, true, "standard", "searchCollection", "search_docs"),
        cell("searchQuery", "collection=tools", "AUDIT", "commandAudit", false, false, true, "standard", "searchCollection", "audit"),
        cell("searchQuery", "collection=<owner>", "DATA_READ.searchOwner", "commandDataRead.searchOwner", false, false, true, "standard", "searchCollection", "dataRead"),
        cell("searchQuery", "collection=<absent>", "DATA_READ.searchOwner", "commandDataRead.searchOwner", false, false, true, "standard", "searchCollection", "dataRead"),
        cell("searchRead", "collection=docs", "SEARCH_DOCS", null, true, true, true, "standard", "searchCollection", "search_docs"),
        cell("searchRead", "collection=tools", "AUDIT", "commandAudit", false, false, true, "standard", "searchCollection", "audit"),
        cell("searchRead", "collection=<owner>", "DATA_READ.searchOwner", "commandDataRead.searchOwner", false, false, true, "standard", "searchCollection", "dataRead"),
        cell("searchRead", "collection=<absent>", "DATA_READ.searchOwner", "commandDataRead.searchOwner", false, false, true, "standard", "searchCollection", "dataRead"),
        // T8: the files collection is its own domain; searchOwner
        // holders do not gain indexed-file metadata (G1).
        cell("searchQuery", "collection=files", "DATA_READ.filesIndex", "commandDataRead.filesIndex", false, false, true, "standard", "searchCollection", "dataRead"),
        cell("searchRead", "collection=files", "DATA_READ.filesIndex", "commandDataRead.filesIndex", false, false, true, "standard", "searchCollection", "dataRead"),
        cell("selectPage", "", "NAVIGATION", null, true, false, false, "standard", "standard", "navigation"),
        cell("setText", "", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "standard", "inputInjection"),
        // 0.93.0: backend selects app/root/shizuku (shell uid);
        // root stays as the legacy spelling. Every combination
        // is classified so no request shape falls out of the
        // registry; the handler rejects contradictory pairs and
        // the Shizuku gate + dormant suspension apply in-handler.
        cell("shell", "root=true|backend=app", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=true|backend=root", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=true|backend=shizuku", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=true|backend=<absent>", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=false|backend=app", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=false|backend=root", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=false|backend=shizuku", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=false|backend=<absent>", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=<absent>|backend=app", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=<absent>|backend=root", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=<absent>|backend=shizuku", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=<absent>|backend=<absent>", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionForget", "", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionRead", "", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionStart", "root=true", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionStart", "root=false", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionStart", "root=<absent>", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionStop", "", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionsList", "", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellStream", "root=true", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellStream", "root=false", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellStream", "root=<absent>", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellStreamStop", "", "SHELL", "commandShell", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("snapshot", "", "UI_CONTROL", "commandUiControl", false, true, true, "standard", "standard", "ui_control"),
        cell("stateDiff", "", "DATA_READ.state", "commandDataRead.state", false, true, true, "standard", "standard", "dataRead"),
        cell("stateSnapshot", "", "DATA_READ.state", "commandDataRead.state", false, true, false, "standard", "standard", "dataRead"),
        cell("tap", "", "UI_CONTROL", "commandUiControl", false, false, false, "standard", "standard", "inputInjection"),
        cell("themeApply", "", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("uiDump", "", "UI_CONTROL", "commandUiControl", false, true, true, "standard", "standard", "ui_control"),
        cell("undoApply", "", "CONFIG", "commandUndo", false, true, false, "standard", "standard", "config"),
        cell("undoList", "", "CONFIG", "commandUndo", false, true, true, "standard", "standard", "config"),
        cell("undoPreview", "", "CONFIG", "commandUndo", false, true, true, "standard", "standard", "config"),
        cell("verifiedAction", "", "WRAPPER", "commandVerifiedAction", false, false, false, "standard", "standard", "wrapper"),
        cell("sequence", "", "WRAPPER", "commandSequence", false, false, false, "standard", "standard", "wrapper"),
        cell("waitFor", "", "UI_CONTROL", "commandUiControl", false, true, true, "standard", "standard", "ui_control"),
        cell("usageAnalytics", "includeHidden=false", "DATA_READ.usage", "commandFrecencyRead", false, false, true, "standard", "standard", "dataRead"),
        cell("usageAnalytics", "includeHidden=<absent>", "DATA_READ.usage", "commandFrecencyRead", false, false, true, "standard", "standard", "dataRead"),
        cell("usageAnalytics", "includeHidden=true", "LAUNCHER.frecency", "commandFrecency", false, false, true, "standard", "standard", "dataRead"),
        cell("widgetGet", "", "LAUNCHER", "commandLauncher", false, true, true, "standard", "standard", "layoutMutation"),
        cell("widgetManage", "action=delete", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("widgetManage", "action=patch", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("widgetManage", "action=saveToLibrary", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("widgetMove", "", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        cell("widgetResize", "", "LAUNCHER", "commandLauncher", false, false, false, "standard", "standard", "layoutMutation"),
        // T6 bridges (design §7). Every bridge cell is denied to
        // placed content (widget/custom false). Bridge admin and
        // the share inbox are owner-only with inert script buckets;
        // the pipeline additionally refuses scoped tokens outright.
        cell("bridgesGet", "", "BRIDGE.admin", "commandBridges", false, true, true, "standard", "standard", "bridgeRun"),
        cell("bridgesUpdate", "", "BRIDGE.admin", "commandBridges", false, true, false, "standard", "standard", "bridgeRun"),
        cell("termuxStatus", "", "BRIDGE.termux", "commandTermux", false, true, true, "standard", "standard", "dataRead"),
        cell("termuxRun", "", "BRIDGE.termux", "commandTermux", false, false, false, "standard", "standard", "bridgeRun"),
        cell("taskerRun", "", "BRIDGE.tasker", "commandTasker", false, false, false, "standard", "standard", "bridgeRun"),
        cell("museStatus", "", "BRIDGE.muse", "commandMuse", false, true, true, "standard", "standard", "dataRead"),
        cell("museOpen", "action=launch", "BRIDGE.muse", "commandMuse", false, false, false, "standard", "standard", "bridgeRun"),
        cell("museOpen", "action=shareText", "BRIDGE.muse", "commandMuse", false, false, false, "standard", "standard", "bridgeRun"),
        cell("museOpen", "action=processText", "BRIDGE.muse", "commandMuse", false, false, false, "standard", "standard", "bridgeRun"),
        cell("museOpen", "action=deepLink", "BRIDGE.muse", "commandMuse", false, false, false, "standard", "standard", "bridgeRun"),
        cell("museOpen", "action=dictate", "BRIDGE.muse", "commandMuse", false, false, false, "standard", "standard", "bridgeRun"),
        cell("museOpen", "action=askNotification", "BRIDGE.muse", "commandMuse", false, false, false, "standard", "standard", "bridgeRun"),
        cell("rolesList", "", "BRIDGE.roles", "commandRoles", false, true, true, "standard", "standard", "dataRead"),
        cell("roleRequest", "role=home", "BRIDGE.roles", "commandRoles", false, false, false, "standard", "standard", "bridgeRun"),
        cell("roleRequest", "role=sms", "BRIDGE.roles", "commandRoles", false, false, false, "standard", "standard", "bridgeRun"),
        cell("roleRequest", "role=browser", "BRIDGE.roles", "commandRoles", false, false, false, "standard", "standard", "bridgeRun"),
        cell("roleRequest", "role=dialer", "BRIDGE.roles", "commandRoles", false, false, false, "standard", "standard", "bridgeRun"),
        cell("roleRequest", "role=assistant", "BRIDGE.roles", "commandRoles", false, false, false, "standard", "standard", "bridgeRun"),
        cell("appShortcuts", "", "BRIDGE.shortcuts", "commandShortcuts.read", false, true, true, "standard", "standard", "dataRead"),
        cell("shortcutLaunch", "", "BRIDGE.shortcuts", "commandShortcuts", false, false, false, "standard", "standard", "bridgeRun"),
        cell("shortcutPin", "", "BRIDGE.shortcuts", "commandShortcuts", false, false, false, "standard", "standard", "bridgeRun"),
        cell("ownShortcutsPublish", "", "BRIDGE.shortcuts", "commandBridges", false, false, false, "standard", "standard", "bridgeRun"),
        cell("shareSend", "", "BRIDGE.share", "commandShare", false, false, false, "standard", "standard", "bridgeRun"),
        cell("shareInboxList", "", "BRIDGE.share", "commandShareInbox", false, false, true, "standard", "standard", "bridgeRun"),
        cell("shareInboxManage", "action=forward", "BRIDGE.share", "commandShareInbox", false, false, false, "standard", "standard", "bridgeRun"),
        cell("shareInboxManage", "action=discard", "BRIDGE.share", "commandShareInbox", false, false, false, "standard", "standard", "bridgeRun"),
        cell("shareInboxManage", "action=saveNote", "BRIDGE.share", "commandShareInbox", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intentTyped", "kind=activity", "BRIDGE.intent", "commandIntentTyped", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intentTyped", "kind=broadcast", "BRIDGE.intent", "commandIntentTyped", false, false, false, "standard", "standard", "bridgeRun"),
        // T7 privileged surfaces (design §8, R4/R9). Placed
        // content is denied everywhere except the narrow
        // notificationsImportant projection, whose handler
        // additionally requires the calling widget address to be
        // owner-enrolled in private state. Privileged admin is
        // owner-only with an inert script bucket; the pipeline
        // additionally refuses scoped tokens outright.
        cell("privilegedGet", "", "PRIVILEGED.admin", "commandPrivilegedAdmin", false, true, true, "standard", "standard", "privilegedWrite"),
        cell("privilegedUpdate", "", "PRIVILEGED.admin", "commandPrivilegedAdmin", false, true, false, "standard", "standard", "privilegedWrite"),
        cell("accessibilityGesture", "gesture=tap", "UI_CONTROL.gesture", "commandAccessibilityGesture", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGesture", "gesture=hold", "UI_CONTROL.gesture", "commandAccessibilityGesture", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGesture", "gesture=doubleTap", "UI_CONTROL.gesture", "commandAccessibilityGesture", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGesture", "gesture=swipe", "UI_CONTROL.gesture", "commandAccessibilityGesture", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGesture", "gesture=twoFingerSwipe", "UI_CONTROL.gesture", "commandAccessibilityGesture", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=back", "UI_CONTROL.global", "commandAccessibilityGlobal", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=home", "UI_CONTROL.global", "commandAccessibilityGlobal", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=recents", "UI_CONTROL.global", "commandAccessibilityGlobal", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=notifications", "UI_CONTROL.global", "commandAccessibilityGlobal", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=quickSettings", "UI_CONTROL.global", "commandAccessibilityGlobal", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=lockScreen", "UI_CONTROL.global", "commandAccessibilityGlobal", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=takeScreenshot", "UI_CONTROL.global", "commandAccessibilityGlobal", false, false, false, "standard", "standard", "inputInjection"),
        cell("notificationsImportant", "", "DATA_READ.notificationsImportant", "commandDataRead.notificationsImportant", true, false, true, "standard", "standard", "dataRead"),
        // T8 data surface (design §9). Administration is owner-only
        // with an inert script bucket. Each projection kind is its
        // own bucket; widget verdict true means only under the
        // per-widget consent the handler enforces (kind + exact
        // source hash), never raw provider access. Custom apps
        // hold no consent and stay denied.
        cell("dataSurfaceGet", "", "DATA_SURFACE.admin", "commandDataSurfaceAdmin", false, true, true, "standard", "standard", "dataSurface"),
        cell("dataSurfaceUpdate", "", "DATA_SURFACE.admin", "commandDataSurfaceAdmin", false, false, false, "standard", "standard", "dataSurface"),
        cell("dataProjection", "kind=agenda", "DATA_READ.projectionAgenda", "commandDataRead.projectionAgenda", true, false, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=contacts", "DATA_READ.projectionContacts", "commandDataRead.projectionContacts", true, false, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=frecency", "DATA_READ.projectionFrecency", "commandDataRead.projectionFrecency", true, false, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=notifications", "DATA_READ.projectionNotifications", "commandDataRead.projectionNotifications", true, false, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=device", "DATA_READ.projectionDevice", "commandDataRead.projectionDevice", true, true, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=clock", "DATA_READ.projectionClock", "commandDataRead.projectionClock", true, true, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=weather", "DATA_READ.projectionWeather", "commandDataRead.projectionWeather", true, true, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=muse", "DATA_READ.projectionMuse", "commandDataRead.projectionMuse", true, false, true, "standard", "standard", "dataRead"),
        cell("fileIndexStatus", "", "DATA_READ.filesIndex", "commandDataRead.filesIndex", false, true, true, "standard", "standard", "dataSurface"),
        cell("fileIndexRebuild", "", "DATA_WRITE.filesIndex", "commandDataWrite.filesIndex", false, false, false, "standard", "standard", "dataSurface"),
        // T9 playbooks + app state machines (design §10.3). Read
        // cells are safe-mode allowed; authoring, activation and
        // real execution are not. Dry-run cells write nothing.
        // Widgets/custom apps denied everywhere; activation bucket
        // is inert (owner-only). Inner actions re-check their own
        // cells at execution (N1).
        // T10 lifecycle (design §12). Administration bucket is
        // inert (owner-only, material configuration phone-only).
        // Health/status reads are safe-mode allowed (recovery);
        // egress, NAS backup, sync and token prune are not.
        // Widgets/custom apps denied everywhere: no placed content
        // reaches targets, credentials or credential admin.
        cell("lifecycleStatus", "", "LIFECYCLE.read", "commandLifecycle.read", false, true, true, "standard", "standard", "lifecycle"),
        cell("tokenLifecycle", "action=status", "TOKENS.lifecycle", "commandTokenLifecycle", false, false, true, "standard", "standard", "tokens"),
        cell("tokenLifecycle", "action=pruneExpired", "TOKENS.lifecycle", "commandTokenLifecycle", false, false, false, "standard", "standard", "tokens"),
        cell("listenerHeal", "", "LIFECYCLE.run", "commandLifecycle.run", false, true, false, "standard", "standard", "lifecycle"),
    )

    private val byType: Map<String, List<DikcizCommandCell>> = CELLS.groupBy(DikcizCommandCell::type)

    val TYPES: Set<String> get() = byType.keys

    fun cells(type: String): List<DikcizCommandCell> = byType[type].orEmpty()

    /** The single cell a validated request falls in, or null (the deny cell). */
    fun cellFor(type: String, selectors: Map<String, String>): DikcizCommandCell? {
        val candidates = byType[type] ?: return null
        val fields = SELECTOR_FIELDS[type].orEmpty()
        if (selectors.keys != fields.toSet()) return null
        return candidates.singleOrNull { candidate ->
            fields.all { field -> candidate.predicate[field] == selectors[field] }
        }
    }

    /** Extract discriminator values from a request; absent/null is ABSENT. */
    fun selectors(type: String, request: JSONObject?): Map<String, String> {
        val fields = SELECTOR_FIELDS[type].orEmpty()
        if (fields.isEmpty()) return emptyMap()
        return fields.associateWith { field ->
            val value = request?.opt(field)
            when {
                (value == null || value == JSONObject.NULL) && field == "collection" &&
                    type in setOf("searchQuery", "searchRead") -> "docs"
                value == null || value == JSONObject.NULL -> ABSENT
                type == "intent" && field == "action" -> when (value.toString()) {
                    INTENT_ACTION_VIEW -> INTENT_ACTION_VIEW
                    INTENT_ACTION_SHOW_ALARMS -> INTENT_ACTION_SHOW_ALARMS
                    else -> OTHER
                }
                field == "collection" -> collectionPredicate(type, value.toString())
                value is Boolean -> value.toString()
                value is Number -> numberPredicate(value)
                else -> value.toString()
            }
        }
    }

    private fun numberPredicate(value: Number): String {
        val double = value.toDouble()
        return if (double == double.toLong().toDouble()) double.toLong().toString() else value.toString()
    }

    private fun collectionPredicate(type: String, collection: String): String = when (type) {
        "searchIndex" -> if (collection in RESERVED_COLLECTIONS) RESERVED_COLLECTION else OWNER_COLLECTION
        else -> if (collection in setOf("docs", "tools", "files")) collection else OWNER_COLLECTION
    }

    private val RESERVED_COLLECTIONS = setOf("docs", "tools", "tools@scoped", "files")

    /**
     * Types allowed in safe mode: every cell of the type must allow it.
     * Safe mode is a narrowing gate, never a grant: actor/cell verdicts
     * still apply, so a safe cell gives placed content nothing it did
     * not already hold. Content reads (notifications, clipboard,
     * location, files, SIM numbers, event journal, backups, script
     * logs, foreground usage) are not safe; recovery reads (config,
     * status, diagnostics) and the configReplace/reset/restart recovery
     * mutations are, because safe mode exists to repair configuration.
     */
    val SAFE_MODE_TYPES: Set<String> by lazy {
        byType.filterValues { cells -> cells.all(DikcizCommandCell::safeModeAllowed) }.keys
    }
}

