package org.fossify.home.dikciz

import org.json.JSONObject

/**
 * Atomic layout batch (design §4.2): operations apply to an in-memory
 * configuration, the whole result is strict-validated, and only then
 * saved once under mandatory revision CAS with one undo entry. Any
 * invalid operation saves nothing and names its index. Dry-run returns
 * the diff against the exact CAS base revision and writes nothing.
 *
 * Provider-widget add is excluded: owner bind approval is not atomic.
 * Each operation maps to the existing single command whose grant the
 * caller must also hold (N1); layoutApply itself needs its own
 * explicit grant, launcher.edit.v3 or commandLayoutApply — never
 * commandLauncher or an older bundle.
 */
internal object DikcizLayoutApply {
    const val TYPE = "layoutApply"
    const val MAXIMUM_OPERATIONS = 64

    val OPERATIONS = setOf(
        "pageCreate", "pageDelete", "pageRename", "pageMove",
        "pageLock", "setHomePage", "widgetAdd", "widgetDelete",
        "widgetPatch", "widgetMove", "widgetResize", "gridSet",
        "themeApply", "selectPage",
    )

    private fun invalid(message: String): Nothing =
        throw DikcizAutomationRequestException("validation_failed", message)

    fun validate(request: JSONObject) {
        val expected = request.optString("expectedConfigRevision")
        if (expected.isEmpty() || expected.length > 128) {
            invalid("expectedConfigRevision is required (mandatory CAS)")
        }
        val operations = request.optJSONArray("operations")
            ?: invalid("operations array is required")
        if (operations.length() !in 1..MAXIMUM_OPERATIONS) {
            invalid("operations must contain 1..$MAXIMUM_OPERATIONS entries")
        }
        for (index in 0 until operations.length()) {
            val operation = operations.optJSONObject(index)
                ?: invalid("operations[$index] must be an object")
            val op = operation.optString("op")
            if (op !in OPERATIONS) {
                invalid("operations[$index].op is not a layout operation")
            }
            fun requireField(field: String) {
                if (!operation.has(field)) {
                    invalid("operations[$index] ($op) requires $field")
                }
            }
            when (op) {
                "pageDelete", "pageRename", "pageMove", "pageLock",
                "setHomePage", "selectPage",
                -> requireField("pageId")
                "widgetDelete", "widgetPatch", "widgetMove",
                "widgetResize",
                -> requireField("widgetAddress")
                "widgetAdd" -> {
                    requireField("widgetType")
                    if (operation.optString("widgetType") ==
                        DikcizCategoriesWidgetMigration
                            .CATEGORIES_WIDGET_TYPE
                    ) {
                        invalid(
                            "operations[$index].widgetType: " +
                                DikcizCategoriesWidgetMigration
                                    .REMOVED_MESSAGE,
                        )
                    }
                    if (operation.optString("widgetType") !in
                        setOf("html", "appGroup", "suggestions")
                    ) {
                        invalid(
                            "operations[$index].widgetType must be html, " +
                                "appGroup or suggestions; provider " +
                                "widgets cannot be added atomically",
                        )
                    }
                }
                "gridSet" -> {
                    requireField("columns")
                    requireField("rows")
                }
                "themeApply" -> requireField("themeId")
            }
            if (op == "pageRename") requireField("title")
            if (op == "pageMove") requireField("direction")
            if (op == "pageLock") requireField("locked")
            if (op == "widgetMove" || op == "widgetResize") {
                requireField("cell")
            }
        }
    }

    /**
     * Class B refusal (P1.5 Decision 2): layoutApply is an atomic
     * whole-layout batch validated against the clean document, so
     * it fails closed while any item is quarantined instead of
     * silently dropping placeholders from the batch result. The
     * caller fixes/removes the broken items (or uses single
     * Class-A commands, which preserve quarantine) first.
     */
    fun requireNotQuarantined(configuration: HomeConfiguration) {
        val report = configuration.quarantineReport
        if (!report.isEmpty) {
            throw DikcizAutomationRequestException(
                "configuration_quarantined",
                "layoutApply is unavailable while " +
                    "${report.items.size} item(s) are quarantined (" +
                    report.items.joinToString { it.id } +
                    "); fix or remove them first",
            )
        }
    }

    /** Existing command whose cell/grant this operation must pass (N1). */
    fun innerCommand(operation: JSONObject): Pair<String, JSONObject> {
        val op = operation.optString("op")
        val request = JSONObject(operation.toString()).apply { remove("op") }
        return when (op) {
            "pageCreate" -> "pageManage" to request.put("action", "create")
            "pageDelete" -> "pageManage" to request.put("action", "delete")
            "pageRename" -> "pageManage" to request.put("action", "rename")
            "pageMove" -> "pageManage" to request.put("action", "move")
            "pageLock" -> "pageManage" to request.put("action", "lock")
            "setHomePage" -> "pageManage" to request.put("action", "setHome")
            "widgetAdd" -> "addWidget" to request
            "widgetDelete" -> "widgetManage" to request.put("action", "delete")
            "widgetPatch" -> "widgetManage" to request.put("action", "patch")
            "widgetMove" -> "widgetMove" to request
            "widgetResize" -> "widgetResize" to request
            "gridSet" -> "gridSet" to request
            "themeApply" -> "themeApply" to request
            "selectPage" -> "selectPage" to request
            else -> invalid("unknown layout operation $op")
        }
    }
}
