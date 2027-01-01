package org.fossify.home.dikciz

import org.json.JSONObject

/**
 * T1a classification registry (design R1). The key is a cell:
 * (commandType, selectorPredicate), where the predicate partitions the
 * type's validated requests over its discriminator fields (every string-enum
 * selector plus boolean discriminators with security effect). A missing or
 * invalid discriminator matches no cell and is the deny cell for every
 * non-owner actor. DATA_READ/DATA_WRITE are split by resource domain;
 * there is no umbrella data grant. (The script bucket-grant column was
 * removed with the script runtime in 0.97.0.)
 *
 * Widget verdicts are final for placed content: there is no grant
 * mechanism on those bridges, so a sensitive cell stays denied however the
 * content was activated. Activation pins (DikcizActivationPins) additionally
 * gate whether owner content runs at all.
 */
internal data class DikcizCommandCell(
    val type: String,
    val predicate: Map<String, String>,
    val bucket: String,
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



    private fun cell(
        type: String,
        predicate: String,
        bucket: String,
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
        cell("accessibilityAction", "action=click", "UI_CONTROL", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=longClick", "UI_CONTROL", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=focus", "UI_CONTROL", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=clearFocus", "UI_CONTROL", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=scrollForward", "UI_CONTROL", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=scrollBackward", "UI_CONTROL", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=setText", "UI_CONTROL", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=select", "UI_CONTROL", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=copy", "UI_CONTROL", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilityAction", "action=paste", "UI_CONTROL", false, false, false, "standard", "accessibilityClipboard", "inputInjection"),
        cell("accessibilitySnapshot", "", "UI_CONTROL", false, true, true, "standard", "standard", "ui_control"),
        cell("agentCardManage", "action=dismiss", "AGENT_CARDS", false, false, false, "standard", "standard", "agentCards"),
        cell("agentCardManage", "action=snooze", "AGENT_CARDS", false, false, false, "standard", "standard", "agentCards"),
        cell("agentCardPost", "", "AGENT_CARDS", false, false, false, "standard", "standard", "agentCards"),
        cell("agentCardsList", "", "AGENT_CARDS", false, false, false, "standard", "standard", "agentCards"),
        cell("agentCardsPolicy", "action=get", "AGENT_CARDS.policy", false, false, true, "standard", "standard", "agentCards"),
        cell("agentCardsPolicy", "action=set", "AGENT_CARDS.policy", false, false, false, "standard", "standard", "agentCards"),
        cell("activityCancel", "", "AUDIT", false, false, false, "standard", "standard", "audit"),
        cell("activityConfigure", "", "AUDIT", false, false, false, "standard", "standard", "audit"),
        cell("activityRead", "", "AUDIT", false, false, true, "standard", "standard", "audit"),
        cell("addWidget", "widgetType=html", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("addWidget", "widgetType=appGroup", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("addWidget", "widgetType=suggestions", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("appAction", "action=launch", "APPS", true, false, false, "standard", "appActionSubset", "apps"),
        cell("appAction", "action=addShortcut", "LAUNCHER", false, false, false, "standard", "appActionSubset", "layoutMutation"),
        cell("appAction", "action=appInfo", "APPS", true, false, false, "standard", "appActionSubset", "apps"),
        cell("appAction", "action=uninstall", "DEVICE_CONTROL", false, false, false, "standard", "appActionSubset", "device_control"),
        cell("appAction", "action=forceStop", "DEVICE_CONTROL", false, false, false, "standard", "appActionSubset", "device_control"),
        cell("appCatalogue", "sort=label|includeHidden=false", "DATA_READ.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=label|includeHidden=<absent>", "DATA_READ.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=label|includeHidden=true", "LAUNCHER.frecency", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=foreground|includeHidden=false", "DATA_READ.usage", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=foreground|includeHidden=<absent>", "DATA_READ.usage", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=foreground|includeHidden=true", "LAUNCHER.frecency", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=frecency|includeHidden=false", "DATA_READ.usage", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=frecency|includeHidden=<absent>", "DATA_READ.usage", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=frecency|includeHidden=true", "LAUNCHER.frecency", false, false, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=<absent>|includeHidden=false", "DATA_READ.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=<absent>|includeHidden=<absent>", "DATA_READ.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("appCatalogue", "sort=<absent>|includeHidden=true", "LAUNCHER.frecency", false, false, true, "standard", "standard", "dataRead"),
        cell("appIcon", "", "DATA_READ.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("automationDispatch", "", "WRAPPER", true, false, false, "standard", "standard", "wrapper"),
        cell("automationHistory", "", "AUDIT", false, false, true, "standard", "standard", "audit"),
        cell("automationHistoryEvent", "", "AUDIT", false, false, true, "standard", "standard", "audit"),
        cell("automationServiceSync", "", "AUTOMATION", false, false, false, "standard", "standard", "automation"),
        cell("automationStatus", "", "AUDIT", false, true, true, "standard", "standard", "audit"),
        cell("backupCreate", "", "BACKUP", false, false, false, "standard", "standard", "backup"),
        cell("backupPreview", "", "BACKUP", false, false, false, "standard", "standard", "backup"),
        cell("backupRestore", "activateAutomation=true", "BACKUP", false, false, false, "standard", "standard", "backup"),
        cell("backupRestore", "activateAutomation=false", "BACKUP", false, false, false, "standard", "standard", "backup"),
        cell("backupRestore", "activateAutomation=<absent>", "BACKUP", false, false, false, "standard", "standard", "backup"),
        cell("backupsList", "", "BACKUP", false, false, false, "standard", "standard", "backup"),
        cell("capabilities", "", "CAPABILITIES", false, true, true, "standard", "standard", "capabilities"),
        cell("chromeGet", "", "LAUNCHER.chrome", false, true, true, "standard", "standard", "layoutMutation"),
        // T4 cells: dedicated buckets/script grants, denied to
        // widgets and custom apps. Reads are safe-mode allowed;
        // mutations, search execution and DND set are not. Dry-run
        // profile/mode cells write nothing, so they are safe-mode
        // allowed like the reads (docs/code aligned, 0.44.1).
        // Search update/query/execute are split script buckets
        // (0.44.1); registry read rides the update bucket.
        cell("gesturesGet", "", "LAUNCHER.gestures", false, true, true, "standard", "standard", "layoutMutation"),
        cell("gesturesUpdate", "", "LAUNCHER.gestures", false, false, false, "standard", "standard", "layoutMutation"),
        cell("searchProvidersGet", "", "LAUNCHER.searchProviders", false, true, true, "standard", "standard", "t4PrivateState"),
        cell("searchProvidersUpdate", "", "LAUNCHER.searchProviders", false, false, false, "standard", "standard", "layoutMutation"),
        cell("searchProvidersQuery", "", "LAUNCHER.searchProviders", false, false, true, "standard", "standard", "dataRead"),
        cell("searchProviderExecute", "", "DEVICE_CONTROL.searchProvider", false, false, false, "standard", "standard", "deviceControl"),
        cell("profilesList", "", "LAUNCHER.profiles", false, true, true, "standard", "standard", "layoutMutation"),
        cell("profileSwitch", "dryRun=true", "LAUNCHER.profiles", false, true, true, "standard", "standard", "layoutMutation"),
        cell("profileSwitch", "dryRun=false", "LAUNCHER.profiles", false, false, false, "standard", "standard", "layoutMutation"),
        cell("profileSwitch", "dryRun=<absent>", "LAUNCHER.profiles", false, false, false, "standard", "standard", "layoutMutation"),
        cell("profilesUpdate", "", "LAUNCHER.profiles", false, false, false, "standard", "standard", "layoutMutation"),
        // Categories (0.78.0): dedicated bucket/script grant,
        // denied to widgets. List/suggest are safe-mode reads;
        // manage mutations are not.
        cell("categoriesList", "", "LAUNCHER.categories", false, true, true, "standard", "standard", "layoutMutation"),
        cell("categorySuggest", "", "LAUNCHER.categories", false, true, true, "standard", "standard", "layoutMutation"),
        cell("categoryManage", "action=create", "LAUNCHER.categories", false, false, false, "standard", "standard", "layoutMutation"),
        cell("categoryManage", "action=rename", "LAUNCHER.categories", false, false, false, "standard", "standard", "layoutMutation"),
        cell("categoryManage", "action=delete", "LAUNCHER.categories", false, false, false, "standard", "standard", "layoutMutation"),
        cell("categoryManage", "action=assign", "LAUNCHER.categories", false, false, false, "standard", "standard", "layoutMutation"),
        cell("categoryManage", "action=unassign", "LAUNCHER.categories", false, false, false, "standard", "standard", "layoutMutation"),
        // C4: propose writes only the private proposal store;
        // nothing is filed until the owner applies it in
        // Review suggestions. Not safe-mode, not read-only.
        cell("categoryManage", "action=propose", "LAUNCHER.categories", false, false, false, "standard", "standard", "layoutMutation"),
        cell("dndGet", "", "DEVICE_CONTROL.dnd", false, true, true, "standard", "standard", "deviceControl"),
        cell("dndSet", "", "DEVICE_CONTROL.dnd", false, false, false, "standard", "standard", "deviceControl"),
        cell("chromeSet", "", "LAUNCHER.chrome", false, false, false, "standard", "standard", "layoutMutation"),
        // Settings tranche: dedicated buckets (G1). Gets are
        // safe-mode reads; sets are not. limitsSet/controlPortsSet/
        // tsnetSet rides the inert
        // commandSettingsAdmin bucket and are owner-only in the
        // pipeline.
        // Diagnostics ride AUDIT/commandAudit; tsnet/listener
        // status are safe-mode reads, log/crash/bundle are not
        // (bundle safeMode=false explicitly).
        cell("loggingGet", "", "LAUNCHER.logging", false, true, true, "standard", "standard", "settings"),
        cell("loggingSet", "", "LAUNCHER.logging", false, false, false, "standard", "standard", "settings"),
        cell("limitsGet", "", "LAUNCHER.limits", false, true, true, "standard", "standard", "settings"),
        cell("limitsSet", "", "LAUNCHER.limits", false, false, false, "standard", "standard", "settings"),
        cell("appearanceGet", "scope=widgetDefault", "LAUNCHER.appearance", false, true, true, "standard", "standard", "settings"),
        cell("appearanceGet", "scope=background", "LAUNCHER.appearance", false, true, true, "standard", "standard", "settings"),
        cell("appearanceGet", "scope=themeFile", "LAUNCHER.appearance", false, true, true, "standard", "standard", "settings"),
        cell("appearanceSet", "scope=widgetDefault", "LAUNCHER.appearance", false, false, false, "standard", "standard", "settings"),
        cell("appearanceSet", "scope=background", "LAUNCHER.appearance", false, false, false, "standard", "standard", "settings"),
        cell("appearanceGet", "scope=mode", "LAUNCHER.appearance", false, true, true, "standard", "standard", "settings"),
        cell("appearanceSet", "scope=mode", "LAUNCHER.appearance", false, false, false, "standard", "standard", "settings"),
        cell("appearanceGet", "scope=drawer", "LAUNCHER.drawer", false, true, true, "standard", "standard", "settings"),
        cell("appearanceSet", "scope=drawer", "LAUNCHER.drawer", false, false, false, "standard", "standard", "settings"),
        cell("appearanceSet", "scope=themeFile", "LAUNCHER.appearance", false, false, false, "standard", "standard", "settings"),
        cell("controlPortsGet", "", "LAUNCHER.ports", false, true, true, "standard", "standard", "settings"),
        cell("controlPortsSet", "", "LAUNCHER.ports", false, false, false, "standard", "standard", "settings"),
        cell("tsnetSet", "", "LAUNCHER.tsnet", false, false, false, "standard", "standard", "settings"),
        cell("launcherLogsTail", "", "AUDIT", false, false, true, "standard", "standard", "audit"),
        cell("crashLogs", "", "AUDIT", false, false, true, "standard", "standard", "audit"),
        cell("tsnetStatus", "", "AUDIT", false, true, true, "standard", "standard", "audit"),
        cell("listenerStatus", "", "AUDIT", false, true, true, "standard", "standard", "audit"),
        cell("diagnosticsBundle", "", "AUDIT", false, false, true, "standard", "standard", "audit"),
        cell("frecencyGet", "", "LAUNCHER.frecency", false, true, true, "standard", "standard", "layoutMutation"),
        cell("frecencyUpdate", "", "LAUNCHER.frecency", false, false, false, "standard", "standard", "layoutMutation"),
        cell("frecencyExplain", "includeHidden=false", "DATA_READ.usage", false, false, true, "standard", "standard", "dataRead"),
        cell("frecencyExplain", "includeHidden=<absent>", "DATA_READ.usage", false, false, true, "standard", "standard", "dataRead"),
        cell("frecencyExplain", "includeHidden=true", "LAUNCHER.frecency", false, false, true, "standard", "standard", "dataRead"),
        // 0.57.0 app archive: list names hidden-surface packages
        // (frecency cell, handler re-checks hidden authority);
        // unused is a usage read with hidden packages filtered;
        // archive/unarchive mutate launcher state.
        cell("appArchive", "action=list", "LAUNCHER.frecency", false, false, true, "standard", "standard", "dataRead"),
        cell("appArchive", "action=unused", "DATA_READ.usage", false, false, true, "standard", "standard", "dataRead"),
        cell("appArchive", "action=archive", "LAUNCHER.frecency", false, false, false, "standard", "standard", "layoutMutation"),
        cell("appArchive", "action=unarchive", "LAUNCHER.frecency", false, false, false, "standard", "standard", "layoutMutation"),
        cell("configDiff", "", "CONFIG", false, true, true, "standard", "standard", "config"),
        cell("configGet", "", "CONFIG", false, true, true, "standard", "standard", "config"),
        cell("configReplace", "", "CONFIG", false, true, false, "standard", "standard", "config"),
        cell("configSeed", "", "CONFIG", false, true, false, "standard", "standard", "config"),
        cell("configValidate", "", "CONFIG", false, true, true, "standard", "standard", "config"),
        cell("contentBatch", "", "WRAPPER", false, false, false, "standard", "contentResource", "wrapper"),
        cell("contentQuery", "resource=contacts", "DATA_READ.contacts", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=phones", "DATA_READ.contacts", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=emails", "DATA_READ.contacts", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=rawContacts", "DATA_READ.contacts", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=contactData", "DATA_READ.contacts", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=calendars", "DATA_READ.calendar", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=calendarEvents", "DATA_READ.calendar", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=calendarInstances", "DATA_READ.calendar", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentQuery", "resource=calendarReminders", "DATA_READ.calendar", false, false, true, "standard", "contentResource", "dataRead"),
        cell("contentWrite", "operation=create|resource=rawContacts", "DATA_WRITE.contacts", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=create|resource=contactData", "DATA_WRITE.contacts", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=create|resource=calendarEvents", "DATA_WRITE.calendar", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=create|resource=calendarReminders", "DATA_WRITE.calendar", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=update|resource=rawContacts", "DATA_WRITE.contacts", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=update|resource=contactData", "DATA_WRITE.contacts", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=update|resource=calendarEvents", "DATA_WRITE.calendar", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=update|resource=calendarReminders", "DATA_WRITE.calendar", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=delete|resource=rawContacts", "DATA_WRITE.contacts", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=delete|resource=contactData", "DATA_WRITE.contacts", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=delete|resource=calendarEvents", "DATA_WRITE.calendar", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("contentWrite", "operation=delete|resource=calendarReminders", "DATA_WRITE.calendar", false, false, false, "standard", "contentResource", "contentWrite"),
        cell("controlStatus", "", "AUDIT", false, true, true, "controlCommands", "standard", "audit"),
        cell("deviceInfo", "", "DATA_READ.deviceTelemetry", true, true, true, "standard", "standard", "dataRead"),
        cell("deviceState", "", "DATA_READ.deviceTelemetry", true, true, true, "standard", "standard", "dataRead"),
        cell("diagnostics", "", "AUDIT", false, true, true, "standard", "standard", "audit"),
        cell("displayScreenshot", "", "UI_CONTROL", false, true, true, "standard", "standard", "ui_control"),
        cell("eventConsumerAck", "", "AUDIT", false, false, false, "standard", "standard", "audit"),
        cell("eventConsumerForget", "", "AUDIT", false, false, false, "standard", "standard", "audit"),
        cell("eventConsumerRead", "", "AUDIT", false, false, true, "standard", "standard", "audit"),
        cell("eventConsumersList", "", "AUDIT", false, false, true, "standard", "standard", "audit"),
        cell("eventJournalConfigure", "", "AUDIT", false, false, false, "standard", "standard", "audit"),
        cell("eventJournalRead", "", "AUDIT", false, false, true, "standard", "standard", "audit"),
        cell("eventJournalStatus", "", "AUDIT", false, false, true, "standard", "standard", "audit"),
        cell("fileList", "", "DATA_READ.files", false, false, true, "standard", "standard", "dataRead"),
        cell("fileManage", "action=stat", "DATA_READ.files", false, false, true, "standard", "fileActionSubset", "dataRead"),
        cell("fileManage", "action=copy", "DATA_WRITE.files", false, false, false, "standard", "fileActionSubset", "contentWrite"),
        cell("fileManage", "action=move", "DATA_WRITE.files", false, false, false, "standard", "fileActionSubset", "contentWrite"),
        cell("fileManage", "action=delete", "DATA_WRITE.files", false, false, false, "standard", "fileActionSubset", "contentWrite"),
        cell("fileManage", "action=search", "DATA_READ.files", false, false, true, "standard", "fileActionSubset", "dataRead"),
        cell("fileMkdir", "", "DATA_WRITE.files", false, false, false, "standard", "standard", "contentWrite"),
        cell("fileRead", "", "DATA_READ.files", false, false, true, "standard", "standard", "dataRead"),
        cell("fileWrite", "", "DATA_WRITE.files", false, false, false, "standard", "standard", "contentWrite"),
        cell("find", "", "UI_CONTROL", false, true, true, "standard", "standard", "ui_control"),
        cell("gridSet", "", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("homeGet", "", "LAUNCHER", false, true, true, "standard", "standard", "layoutMutation"),
        cell("htmlWidgetRendererCrash", "", "UI_CONTROL", false, false, false, "standard", "standard", "ui_control"),
        // Placed content gets only narrow VIEW (http/https data enforced
        // in the pipeline) plus exact SHOW_ALARMS with no data (0.95.0,
        // clock widget alarm tap; same launch surface as appAction
        // launch, which placed content already holds): arbitrary
        // activity actions (settings screens, exported-component
        // invocation) and broadcasts are denied.
        cell("intentCatalogue", "", "DATA_READ.intentCatalogue", false, false, true, "standard", "standard", "dataRead"),
        cell("intent", "intentType=activity|action=android.intent.action.VIEW", "INTENT", true, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=activity|action=android.intent.action.SHOW_ALARMS", "INTENT", true, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=activity|action=<other>", "INTENT", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=activity|action=<absent>", "INTENT", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=broadcast|action=android.intent.action.VIEW", "INTENT", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=broadcast|action=android.intent.action.SHOW_ALARMS", "INTENT", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=broadcast|action=<other>", "INTENT", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intent", "intentType=broadcast|action=<absent>", "INTENT", false, false, false, "standard", "standard", "bridgeRun"),
        cell("jobCancel", "", "WRAPPER", false, false, false, "standard", "standard", "wrapper"),
        cell("jobStart", "", "WRAPPER", false, false, false, "standard", "standard", "wrapper"),
        cell("jobStatus", "", "WRAPPER", false, false, false, "standard", "standard", "wrapper"),
        cell("jobsList", "", "WRAPPER", false, false, false, "standard", "standard", "wrapper"),
        cell("layoutApply", "", "LAUNCHER.layoutApply", false, false, false, "standard", "standard", "layoutMutation"),
        cell("launchApp", "", "APPS", true, false, false, "standard", "standard", "apps"),
        cell("launcherCatalogue", "", "DATA_READ.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("launcherHandoff", "", "LAUNCHER", false, true, false, "standard", "standard", "layoutMutation"),
        cell("listenerKeepaliveGet", "", "CONTROL_KEEPALIVE", false, true, true, "standard", "standard", "controlKeepalive"),
        cell("listenerKeepaliveSet", "", "CONTROL_KEEPALIVE", false, true, false, "standard", "standard", "controlKeepalive"),
        cell("longPress", "", "UI_CONTROL", false, false, false, "standard", "standard", "inputInjection"),
        cell("nativeDataStatus", "", "AUDIT", false, false, true, "nativeResources", "standard", "audit"),
        cell("notificationManage", "action=dismiss", "DATA_WRITE.notifications", false, false, false, "standard", "standard", "notificationAct"),
        cell("notificationManage", "action=snooze", "DATA_WRITE.notifications", false, false, false, "standard", "standard", "notificationAct"),
        cell("notificationManage", "action=reply", "DATA_WRITE.notifications", false, false, false, "standard", "standard", "notificationAct"),
        cell("notificationsList", "", "DATA_READ.notifications", false, false, true, "standard", "standard", "dataRead"),
        cell("openAutomationSetup", "", "DEVICE_CONTROL", false, false, false, "standard", "standard", "device_control"),
        cell("packageInfo", "", "DATA_READ.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("pageManage", "action=create", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("pageManage", "action=delete", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("pageManage", "action=rename", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("pageManage", "action=move", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("pageManage", "action=lock", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("pageManage", "action=setHome", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("policyConfirm", "", "POLICY", false, true, false, "standard", "standard", "policy"),
        cell("policyGet", "", "POLICY", false, true, true, "standard", "standard", "policy"),
        cell("policySimulate", "", "POLICY", false, true, true, "standard", "standard", "policy"),
        cell("policyUpdate", "", "POLICY", false, true, false, "standard", "standard", "policy"),
        cell("policyValidate", "", "POLICY", false, true, true, "standard", "standard", "policy"),
        cell("providerCatalogue", "", "DATA_READ.appInventory", true, true, true, "standard", "standard", "dataRead"),
        cell("providerManage", "action=add", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("providerManage", "action=reconfigure", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("remoteAccessInfo", "", "TOKENS", false, false, true, "standard", "standard", "tokens"),
        cell("remoteAuthDisable", "", "TOKENS", false, false, false, "standard", "standard", "tokens"),
        cell("remoteAuthEnable", "", "TOKENS", false, false, false, "standard", "standard", "tokens"),
        cell("remoteAuthStatus", "", "TOKENS", false, false, true, "standard", "standard", "tokens"),
        cell("remoteTokens", "action=catalog", "TOKENS", false, false, false, "standard", "standard", "tokens"),
        cell("remoteTokens", "action=list", "TOKENS", false, false, false, "standard", "standard", "tokens"),
        cell("remoteTokens", "action=create", "TOKENS", false, false, false, "standard", "standard", "tokens"),
        cell("remoteTokens", "action=update", "TOKENS", false, false, false, "standard", "standard", "tokens"),
        cell("remoteTokens", "action=revoke", "TOKENS", false, false, false, "standard", "standard", "tokens"),
        cell("remoteTokens", "action=rotate", "TOKENS", false, false, false, "standard", "standard", "tokens"),
        cell("remoteTokens", "action=selfDisable", "TOKENS", false, false, false, "standard", "tokens", "tokens"),
        cell("requestDeviceAccess", "", "DEVICE_CONTROL", false, false, false, "standard", "standard", "device_control"),
        cell("reset", "", "CONFIG", false, true, false, "standard", "standard", "config"),
        cell("resourceControl", "target=widget", "AUDIT", false, false, false, "standard", "standard", "audit"),
        cell("resourceControl", "target=activation", "AUTOMATION", false, false, false, "standard", "standard", "automation"),
        cell("resourceControl", "target=<absent>", "AUDIT", false, false, false, "standard", "standard", "audit"),
        cell("resourceUsage", "", "AUDIT", false, false, true, "standard", "standard", "audit"),
        cell("restart", "safeMode=true", "LAUNCHER", false, true, false, "standard", "restartSafeMode", "layoutMutation"),
        cell("restart", "safeMode=false", "LAUNCHER", false, true, false, "standard", "restartSafeMode", "layoutMutation"),
        cell("restart", "safeMode=<absent>", "LAUNCHER", false, true, false, "standard", "restartSafeMode", "layoutMutation"),
        cell("screenshot", "", "UI_CONTROL", false, true, true, "standard", "standard", "ui_control"),
        cell("scrollBy", "", "UI_CONTROL", false, false, false, "standard", "standard", "inputInjection"),
        cell("scrollTo", "", "UI_CONTROL", false, false, false, "standard", "standard", "inputInjection"),
        cell("searchCollections", "", "DATA_READ.searchOwner", false, false, true, "standard", "standard", "dataRead"),
        cell("searchIndex", "action=upsert|collection=<reserved>", "DATA_WRITE.searchOwner", false, false, false, "standard", "standard", "contentWrite"),
        cell("searchIndex", "action=upsert|collection=<owner>", "DATA_WRITE.searchOwner", false, false, false, "standard", "standard", "contentWrite"),
        cell("searchIndex", "action=remove|collection=<reserved>", "DATA_WRITE.searchOwner", false, false, false, "standard", "standard", "contentWrite"),
        cell("searchIndex", "action=remove|collection=<owner>", "DATA_WRITE.searchOwner", false, false, false, "standard", "standard", "contentWrite"),
        cell("searchIndex", "action=clear|collection=<reserved>", "DATA_WRITE.searchOwner", false, false, false, "standard", "standard", "contentWrite"),
        cell("searchIndex", "action=clear|collection=<owner>", "DATA_WRITE.searchOwner", false, false, false, "standard", "standard", "contentWrite"),
        cell("searchQuery", "collection=docs", "SEARCH_DOCS", true, true, true, "standard", "searchCollection", "search_docs"),
        cell("searchQuery", "collection=tools", "AUDIT", false, false, true, "standard", "searchCollection", "audit"),
        cell("searchQuery", "collection=<owner>", "DATA_READ.searchOwner", false, false, true, "standard", "searchCollection", "dataRead"),
        cell("searchQuery", "collection=<absent>", "DATA_READ.searchOwner", false, false, true, "standard", "searchCollection", "dataRead"),
        cell("searchRead", "collection=docs", "SEARCH_DOCS", true, true, true, "standard", "searchCollection", "search_docs"),
        cell("searchRead", "collection=tools", "AUDIT", false, false, true, "standard", "searchCollection", "audit"),
        cell("searchRead", "collection=<owner>", "DATA_READ.searchOwner", false, false, true, "standard", "searchCollection", "dataRead"),
        cell("searchRead", "collection=<absent>", "DATA_READ.searchOwner", false, false, true, "standard", "searchCollection", "dataRead"),
        // T8: the files collection is its own domain; searchOwner
        // holders do not gain indexed-file metadata (G1).
        cell("searchQuery", "collection=files", "DATA_READ.filesIndex", false, false, true, "standard", "searchCollection", "dataRead"),
        cell("searchRead", "collection=files", "DATA_READ.filesIndex", false, false, true, "standard", "searchCollection", "dataRead"),
        cell("selectPage", "", "NAVIGATION", true, false, false, "standard", "standard", "navigation"),
        cell("setText", "", "UI_CONTROL", false, false, false, "standard", "standard", "inputInjection"),
        // 0.93.0: backend selects app/root/shizuku (shell uid);
        // root stays as the legacy spelling. Every combination
        // is classified so no request shape falls out of the
        // registry; the handler rejects contradictory pairs and
        // the Shizuku gate + dormant suspension apply in-handler.
        cell("shell", "root=true|backend=app", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=true|backend=root", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=true|backend=shizuku", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=true|backend=<absent>", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=false|backend=app", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=false|backend=root", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=false|backend=shizuku", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=false|backend=<absent>", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=<absent>|backend=app", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=<absent>|backend=root", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=<absent>|backend=shizuku", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shell", "root=<absent>|backend=<absent>", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionForget", "", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionRead", "", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionStart", "root=true", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionStart", "root=false", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionStart", "root=<absent>", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionStop", "", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellSessionsList", "", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellStream", "root=true", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellStream", "root=false", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellStream", "root=<absent>", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("shellStreamStop", "", "SHELL", false, false, false, "standard", "standard", "privilegedWrite"),
        cell("snapshot", "", "UI_CONTROL", false, true, true, "standard", "standard", "ui_control"),
        cell("stateDiff", "", "DATA_READ.state", false, true, true, "standard", "standard", "dataRead"),
        cell("stateSnapshot", "", "DATA_READ.state", false, true, false, "standard", "standard", "dataRead"),
        cell("tap", "", "UI_CONTROL", false, false, false, "standard", "standard", "inputInjection"),
        cell("themeApply", "", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("uiDump", "", "UI_CONTROL", false, true, true, "standard", "standard", "ui_control"),
        cell("undoApply", "", "CONFIG", false, true, false, "standard", "standard", "config"),
        cell("undoList", "", "CONFIG", false, true, true, "standard", "standard", "config"),
        cell("undoPreview", "", "CONFIG", false, true, true, "standard", "standard", "config"),
        cell("verifiedAction", "", "WRAPPER", false, false, false, "standard", "standard", "wrapper"),
        // PA4: wrapper like verifiedAction; the inner
        // accessibilityAction check carries inputInjection policy.
        cell("findAct", "", "WRAPPER", false, false, false, "standard", "standard", "wrapper"),
        cell("sequence", "", "WRAPPER", false, false, false, "standard", "standard", "wrapper"),
        // T2-1 batch: read-only wrapper (inners are selector-cell
        // read-only and re-checked individually); safeMode=false
        // mirrors sequence -- recovery reads stay directly callable.
        cell("batch", "", "WRAPPER", false, false, true, "standard", "standard", "wrapper"),
        cell("waitFor", "", "UI_CONTROL", false, true, true, "standard", "standard", "ui_control"),
        cell("usageAnalytics", "includeHidden=false", "DATA_READ.usage", false, false, true, "standard", "standard", "dataRead"),
        cell("usageAnalytics", "includeHidden=<absent>", "DATA_READ.usage", false, false, true, "standard", "standard", "dataRead"),
        cell("usageAnalytics", "includeHidden=true", "LAUNCHER.frecency", false, false, true, "standard", "standard", "dataRead"),
        cell("widgetGet", "", "LAUNCHER", false, true, true, "standard", "standard", "layoutMutation"),
        cell("widgetManage", "action=delete", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("widgetManage", "action=patch", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("widgetManage", "action=saveToLibrary", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("widgetMove", "", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        cell("widgetResize", "", "LAUNCHER", false, false, false, "standard", "standard", "layoutMutation"),
        // T6 bridges (design §7). Every bridge cell is denied to
        // placed content (widget/custom false). Bridge admin and
        // the share inbox are owner-only with inert script buckets;
        // the pipeline additionally refuses scoped tokens outright.
        cell("bridgesGet", "", "BRIDGE.admin", false, true, true, "standard", "standard", "bridgeRun"),
        cell("bridgesUpdate", "", "BRIDGE.admin", false, true, false, "standard", "standard", "bridgeRun"),
        cell("termuxStatus", "", "BRIDGE.termux", false, true, true, "standard", "standard", "dataRead"),
        cell("termuxRun", "", "BRIDGE.termux", false, false, false, "standard", "standard", "bridgeRun"),
        cell("taskerRun", "", "BRIDGE.tasker", false, false, false, "standard", "standard", "bridgeRun"),
        cell("taskerStatus", "", "BRIDGE.tasker", false, true, true, "standard", "standard", "dataRead"),
        cell("taskerList", "", "BRIDGE.tasker", false, true, true, "standard", "standard", "dataRead"),
        cell("taskerGet", "", "BRIDGE.tasker", false, true, true, "standard", "standard", "dataRead"),
        cell("taskerExport", "", "BRIDGE.tasker", false, true, true, "standard", "standard", "dataRead"),
        // T-C writes: not safe-mode, not read-only, widget-denied.
        cell("taskerPut", "", "BRIDGE.tasker", false, false, false, "standard", "standard", "bridgeRun"),
        cell("taskerDelete", "", "BRIDGE.tasker", false, false, false, "standard", "standard", "bridgeRun"),
        cell("taskerImport", "", "BRIDGE.tasker", false, false, false, "standard", "standard", "bridgeRun"),
        // T3-3 assisted persist: write-class bridge cell, no
        // selector fields, so exactly one explicit grant derives.
        cell("taskerPersist", "", "BRIDGE.tasker", false, false, false, "standard", "standard", "bridgeRun"),
        cell("museStatus", "", "BRIDGE.muse", false, true, true, "standard", "standard", "dataRead"),
        cell("museOpen", "action=launch", "BRIDGE.muse", false, false, false, "standard", "standard", "bridgeRun"),
        cell("museOpen", "action=shareText", "BRIDGE.muse", false, false, false, "standard", "standard", "bridgeRun"),
        cell("museOpen", "action=processText", "BRIDGE.muse", false, false, false, "standard", "standard", "bridgeRun"),
        cell("museOpen", "action=deepLink", "BRIDGE.muse", false, false, false, "standard", "standard", "bridgeRun"),
        cell("museOpen", "action=dictate", "BRIDGE.muse", false, false, false, "standard", "standard", "bridgeRun"),
        cell("museOpen", "action=askNotification", "BRIDGE.muse", false, false, false, "standard", "standard", "bridgeRun"),
        cell("rolesList", "", "BRIDGE.roles", false, true, true, "standard", "standard", "dataRead"),
        cell("roleRequest", "role=home", "BRIDGE.roles", false, false, false, "standard", "standard", "bridgeRun"),
        cell("roleRequest", "role=sms", "BRIDGE.roles", false, false, false, "standard", "standard", "bridgeRun"),
        cell("roleRequest", "role=browser", "BRIDGE.roles", false, false, false, "standard", "standard", "bridgeRun"),
        cell("roleRequest", "role=dialer", "BRIDGE.roles", false, false, false, "standard", "standard", "bridgeRun"),
        cell("roleRequest", "role=assistant", "BRIDGE.roles", false, false, false, "standard", "standard", "bridgeRun"),
        cell("appShortcuts", "", "BRIDGE.shortcuts", false, true, true, "standard", "standard", "dataRead"),
        cell("shortcutLaunch", "", "BRIDGE.shortcuts", false, false, false, "standard", "standard", "bridgeRun"),
        cell("shortcutPin", "", "BRIDGE.shortcuts", false, false, false, "standard", "standard", "bridgeRun"),
        cell("ownShortcutsPublish", "", "BRIDGE.shortcuts", false, false, false, "standard", "standard", "bridgeRun"),
        cell("shareSend", "", "BRIDGE.share", false, false, false, "standard", "standard", "bridgeRun"),
        cell("shareInboxList", "", "BRIDGE.share", false, false, true, "standard", "standard", "bridgeRun"),
        cell("shareInboxManage", "action=forward", "BRIDGE.share", false, false, false, "standard", "standard", "bridgeRun"),
        cell("shareInboxManage", "action=discard", "BRIDGE.share", false, false, false, "standard", "standard", "bridgeRun"),
        cell("shareInboxManage", "action=saveNote", "BRIDGE.share", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intentTyped", "kind=activity", "BRIDGE.intent", false, false, false, "standard", "standard", "bridgeRun"),
        cell("intentTyped", "kind=broadcast", "BRIDGE.intent", false, false, false, "standard", "standard", "bridgeRun"),
        // T7 privileged surfaces (design §8, R4/R9). Placed
        // content is denied everywhere except the narrow
        // notificationsImportant projection, whose handler
        // additionally requires the calling widget address to be
        // owner-enrolled in private state. Privileged admin is
        // owner-only with an inert script bucket; the pipeline
        // additionally refuses scoped tokens outright.
        cell("privilegedGet", "", "PRIVILEGED.admin", false, true, true, "standard", "standard", "privilegedWrite"),
        cell("privilegedUpdate", "", "PRIVILEGED.admin", false, true, false, "standard", "standard", "privilegedWrite"),
        cell("accessibilityGesture", "gesture=tap", "UI_CONTROL.gesture", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGesture", "gesture=hold", "UI_CONTROL.gesture", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGesture", "gesture=doubleTap", "UI_CONTROL.gesture", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGesture", "gesture=swipe", "UI_CONTROL.gesture", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGesture", "gesture=twoFingerSwipe", "UI_CONTROL.gesture", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=back", "UI_CONTROL.global", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=home", "UI_CONTROL.global", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=recents", "UI_CONTROL.global", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=notifications", "UI_CONTROL.global", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=quickSettings", "UI_CONTROL.global", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=lockScreen", "UI_CONTROL.global", false, false, false, "standard", "standard", "inputInjection"),
        cell("accessibilityGlobalAction", "action=takeScreenshot", "UI_CONTROL.global", false, false, false, "standard", "standard", "inputInjection"),
        cell("notificationsImportant", "", "DATA_READ.notificationsImportant", true, false, true, "standard", "standard", "dataRead"),
        // T8 data surface (design §9). Administration is owner-only
        // with an inert script bucket. Each projection kind is its
        // own bucket; widget verdict true means only under the
        // per-widget consent the handler enforces (kind + exact
        // source hash), never raw provider access. Custom apps
        // hold no consent and stay denied.
        cell("dataSurfaceGet", "", "DATA_SURFACE.admin", false, true, true, "standard", "standard", "dataSurface"),
        cell("dataSurfaceUpdate", "", "DATA_SURFACE.admin", false, false, false, "standard", "standard", "dataSurface"),
        cell("dataProjection", "kind=agenda", "DATA_READ.projectionAgenda", true, false, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=contacts", "DATA_READ.projectionContacts", true, false, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=frecency", "DATA_READ.projectionFrecency", true, false, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=notifications", "DATA_READ.projectionNotifications", true, false, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=device", "DATA_READ.projectionDevice", true, true, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=clock", "DATA_READ.projectionClock", true, true, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=weather", "DATA_READ.projectionWeather", true, true, true, "standard", "standard", "dataRead"),
        cell("dataProjection", "kind=muse", "DATA_READ.projectionMuse", true, false, true, "standard", "standard", "dataRead"),
        cell("fileIndexStatus", "", "DATA_READ.filesIndex", false, true, true, "standard", "standard", "dataSurface"),
        cell("fileIndexRebuild", "", "DATA_WRITE.filesIndex", false, false, false, "standard", "standard", "dataSurface"),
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
        cell("lifecycleStatus", "", "LIFECYCLE.read", false, true, true, "standard", "standard", "lifecycle"),
        cell("tokenLifecycle", "action=status", "TOKENS.lifecycle", false, false, true, "standard", "standard", "tokens"),
        cell("tokenLifecycle", "action=pruneExpired", "TOKENS.lifecycle", false, false, false, "standard", "standard", "tokens"),
        cell("listenerHeal", "", "LIFECYCLE.run", false, true, false, "standard", "standard", "lifecycle"),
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

