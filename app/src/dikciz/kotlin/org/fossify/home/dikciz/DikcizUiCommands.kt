package org.fossify.home.dikciz

import org.json.JSONObject

internal object DikcizUiCommands {
    // Enumerated in-process owner-UI surfaces (design R1). The surface
    // string is chosen by the call site in code, never accepted from a
    // request, so it cannot be spoofed by placed content.
    private val SURFACES = setOf(
        "settings:rules", "settings:backups", "settings:companion",
        "settings:operations", "settings:resources", "operations:tools",
        "home:widget-activation",
        "walkthrough:restore",
    )

    fun execute(owner: String, type: String, fields: JSONObject): JSONObject {
        require(owner in SURFACES) { "Unknown owner UI surface: $owner" }
        val request = JSONObject(fields.toString()).put("type", type)
        val reply = DikcizLocalCommands.execute(DikcizActor.ownerUi(owner), request)
        val response = reply.response
        if (response.optString("type") != "result") {
            throw DikcizAutomationRequestException(response.optString("code", "native_operation_failed"),
                response.optString("message", "Phone command failed"))
        }
        reply.delivered()
        return response.getJSONObject("result")
    }
}
