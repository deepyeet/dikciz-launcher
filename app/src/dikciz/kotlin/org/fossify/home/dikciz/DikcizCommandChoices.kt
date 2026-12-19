package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/** Finite choices for older definitions whose descriptions predate enum schemas. */
internal object DikcizCommandChoices {
    private val fields = mapOf(
        "accessibilityAction" to mapOf("action" to DikcizAccessibilityNodeAction.entries.map { it.persistedValue }),
        "appAction" to mapOf("action" to listOf("launch", "addShortcut", "appInfo", "uninstall", "forceStop")),
        "contentWrite" to mapOf("operation" to listOf("create", "update", "delete")),
        "notificationManage" to mapOf("action" to listOf("dismiss", "snooze", "reply")),
        "fileManage" to mapOf("action" to listOf("stat", "copy", "move", "delete", "search")),
        // Only the action/sort/type fields are enums: they are the selector
        // fields explicit command.* grants are generated from. Secondary
        // choices (axis, side, direction, displayStyle) stay description-only
        // so grant combinations do not multiply.
        "pageManage" to mapOf("action" to listOf("create", "delete", "rename", "move", "lock", "setHome")),
        "widgetManage" to mapOf("action" to listOf("delete", "patch", "saveToLibrary")),
        "providerManage" to mapOf("action" to listOf("add", "reconfigure")),
        "appCatalogue" to mapOf("sort" to listOf("label", "foreground", "frecency")),
        "addWidget" to mapOf("widgetType" to listOf("html", "appGroup", "scriptDashboard", "suggestions", "categories")),
        "categoryManage" to mapOf("action" to listOf("create", "rename", "delete", "assign", "unassign")),
    )

    fun apply(tool: JSONObject) {
        val command = requireNotNull(DikcizMcpControlPlane.TOOL_COMMANDS[tool.getString("name")])
        val schema = tool.getJSONObject("inputSchema")
        val properties = schema.getJSONObject("properties")
        fields[command]?.forEach { (name, values) -> properties.getJSONObject(name).put("enum", JSONArray(values)) }
        if (command in setOf("contentQuery", "contentWrite", "contentBatch")) {
            val resource = if (command == "contentBatch") properties.getJSONObject("operations")
                .getJSONObject("items").getJSONObject("properties") else properties
            val resources = DikcizContentData.RESOURCES.filterValues { command == "contentQuery" || it.writable.isNotEmpty() }
            resource.getJSONObject("resource").put("enum", JSONArray(resources.keys.toList()))
            if (command == "contentBatch") resource.getJSONObject("operation").put("enum", JSONArray(listOf("create", "update", "delete")))
        }
    }
}
