package org.fossify.home.dikciz

import org.json.JSONObject

/**
 * Verified actions (design §4.1): execute one allowlisted inner
 * command through the full actor pipeline (N1), then poll a
 * postcondition until it holds or the timeout expires. The result
 * never claims more than was observed: a coarse (usage-derived)
 * foreground source can yield `unverified`, never `verified`, and a
 * timeout reports the last observed state.
 *
 * Excluded by construction: shell, Android SDK invoke, config
 * replace, token admin, jobs and nested verifiedAction. `intent` is
 * owner-only because the intent command itself is owner-equivalent.
 */
internal object DikcizVerifiedAction {
    const val TYPE = "verifiedAction"
    const val DEFAULT_TIMEOUT_MILLISECONDS = 5000
    const val MINIMUM_TIMEOUT_MILLISECONDS = 100
    const val MAXIMUM_TIMEOUT_MILLISECONDS = 60_000
    const val DEFAULT_POLL_INTERVAL_MILLISECONDS = 250
    const val MINIMUM_POLL_INTERVAL_MILLISECONDS = 50
    const val MAXIMUM_POLL_INTERVAL_MILLISECONDS = 5000

    val INNER_TYPES = setOf(
        "pageManage", "widgetManage", "addWidget", "gridSet",
        "widgetMove", "widgetResize", "themeApply", "selectPage",
        "layoutApply", "launchApp", "tap", "longPress", "setText",
        "scrollBy", "scrollTo", "accessibilityAction",
        "notificationManage", "appAction", "intent",
    )

    val POSTCONDITION_KINDS = setOf(
        "foregroundPackage", "launcherPage", "semanticNodePresent",
        "semanticNodeAbsent", "accessibilityNodePresent",
        "notificationAbsent", "configRevision", "deviceState",
        "packageInstalled", "packageAbsent",
    )

    private fun invalid(message: String): Nothing =
        throw DikcizAutomationRequestException("validation_failed", message)

    fun validate(request: JSONObject) {
        val action = request.optJSONObject("action")
            ?: invalid("action object is required")
        val innerType = action.optString("type")
        if (innerType !in INNER_TYPES) {
            invalid("inner action type is not allowlisted for verifiedAction")
        }
        val innerRequest = action.optJSONObject("request") ?: JSONObject()
        if (innerType == "appAction" &&
            innerRequest.optString("action") !in setOf("launch", "appInfo")
        ) {
            invalid("verified appAction is limited to launch and appInfo")
        }
        val postcondition = request.optJSONObject("postcondition")
            ?: invalid("postcondition object is required")
        val kind = postcondition.optString("kind")
        if (kind !in POSTCONDITION_KINDS) {
            invalid("postcondition kind is not supported")
        }
        when (kind) {
            "foregroundPackage", "packageInstalled", "packageAbsent",
            "notificationAbsent",
            -> if (postcondition.optString("packageName").isEmpty()) {
                invalid("$kind requires packageName")
            }
            "launcherPage" -> if (postcondition.optString("pageId").isEmpty()) {
                invalid("launcherPage requires pageId")
            }
            "semanticNodePresent", "semanticNodeAbsent",
            "accessibilityNodePresent",
            -> if (postcondition.optString("semanticId").isEmpty() &&
                postcondition.optString("text").isEmpty()
            ) {
                invalid("$kind requires semanticId or text")
            }
            "configRevision" ->
                if (postcondition.optString("revision").isEmpty() &&
                    !postcondition.optBoolean("changedFromActionStart")
                ) {
                    invalid(
                        "configRevision requires revision or " +
                            "changedFromActionStart",
                    )
                }
            "deviceState" -> {
                val field = postcondition.optString("field")
                if (field !in setOf(
                        "screenOn", "keyguardLocked", "charging",
                    ) || !postcondition.has("value")
                ) {
                    invalid(
                        "deviceState requires field screenOn, " +
                            "keyguardLocked or charging, and value",
                    )
                }
            }
        }
        val timeout = request.optInt(
            "timeoutMilliseconds", DEFAULT_TIMEOUT_MILLISECONDS,
        )
        if (timeout !in
            MINIMUM_TIMEOUT_MILLISECONDS..MAXIMUM_TIMEOUT_MILLISECONDS
        ) {
            invalid(
                "timeoutMilliseconds must be " +
                    "$MINIMUM_TIMEOUT_MILLISECONDS.." +
                    "$MAXIMUM_TIMEOUT_MILLISECONDS",
            )
        }
        val poll = request.optInt(
            "pollIntervalMilliseconds",
            DEFAULT_POLL_INTERVAL_MILLISECONDS,
        )
        if (poll !in
            MINIMUM_POLL_INTERVAL_MILLISECONDS..
                MAXIMUM_POLL_INTERVAL_MILLISECONDS
        ) {
            invalid(
                "pollIntervalMilliseconds must be " +
                    "$MINIMUM_POLL_INTERVAL_MILLISECONDS.." +
                    "$MAXIMUM_POLL_INTERVAL_MILLISECONDS",
            )
        }
    }

    /**
     * Read authority the postcondition needs, checked before acting so
     * a caller never acts blind and then discovers it cannot verify.
     * Returns a denial reason or null.
     */
    fun postconditionDenial(
        actor: DikcizActor,
        postcondition: JSONObject,
    ): String? {
        if (actor.effective.isOwner) return null
        val kind = postcondition.optString("kind")
        val allowed = when (kind) {
            "foregroundPackage" -> DikcizActorPipeline.mayReadUsage(actor)
            "launcherPage", "configRevision" ->
                DikcizActorPipeline.allowsCommand(actor, "homeGet", JSONObject()) ||
                    DikcizActorPipeline.allowsCommand(actor, "configGet", JSONObject())
            "semanticNodePresent", "semanticNodeAbsent" ->
                DikcizActorPipeline.allowsCommand(actor, "snapshot", JSONObject())
            "accessibilityNodePresent" -> DikcizActorPipeline.allowsCommand(
                actor, "accessibilitySnapshot", JSONObject(),
            )
            // notificationsList only: the state-snapshot
            // notifications section is itself gated by that grant,
            // so stateSnapshot alone cannot verify absence.
            "notificationAbsent" -> DikcizActorPipeline.allowsCommand(
                actor, "notificationsList", JSONObject(),
            )
            "deviceState" -> DikcizActorPipeline.allowsCommand(
                actor, "stateSnapshot", JSONObject(),
            )
            "packageInstalled", "packageAbsent" ->
                DikcizActorPipeline.allowsCommand(actor, "packageInfo", JSONObject()) ||
                    DikcizActorPipeline.allowsCommand(
                        actor, "appCatalogue",
                        JSONObject().put("sort", "label"),
                    )
            else -> false
        }
        return if (allowed) null else
            "postcondition read surface is not granted to this actor"
    }

    internal data class Observation(
        val holds: Boolean,
        /** False when the source cannot prove the condition. */
        val verifiable: Boolean,
        val observed: JSONObject,
    )

    /**
     * Pure evaluation over already-read state, unit-tested. [sections]
     * is the grant-filtered state-snapshot sections document;
     * [semantic] the launcher semantic snapshot; [packageInstalled]
     * and [accessibilityTexts] are direct reads by the caller.
     */
    fun evaluate(
        postcondition: JSONObject,
        sections: JSONObject,
        semantic: JSONObject?,
        packageInstalled: Boolean?,
        accessibilityTexts: List<String>?,
        revisionAtStart: String?,
    ): Observation {
        val kind = postcondition.optString("kind")
        return when (kind) {
            "foregroundPackage" -> {
                val foreground = sections.optJSONObject("foreground")
                    ?: JSONObject()
                val observedPackage = foreground.optString("package")
                    .takeIf { it.isNotEmpty() && !foreground.isNull("package") }
                val exact = foreground.optString("confidence") == "exact"
                Observation(
                    holds = observedPackage ==
                        postcondition.optString("packageName"),
                    // Coarse usage foreground never verifies.
                    verifiable = exact && observedPackage != null,
                    observed = foreground,
                )
            }
            "launcherPage" -> {
                val launcher = sections.optJSONObject("launcher")
                    ?: JSONObject()
                val selected = semantic?.optString("selectedPageId")
                    ?.takeIf { it.isNotEmpty() }
                    ?: launcher.optString("selectedPageId")
                        .takeIf { it.isNotEmpty() && !launcher.isNull("selectedPageId") }
                Observation(
                    holds = selected == postcondition.optString("pageId"),
                    verifiable = selected != null,
                    observed = JSONObject()
                        .put("selectedPageId", selected ?: JSONObject.NULL),
                )
            }
            "semanticNodePresent", "semanticNodeAbsent" -> {
                val nodes = semantic?.optJSONArray("nodes")
                val semanticId = postcondition.optString("semanticId")
                val text = postcondition.optString("text")
                var present = false
                if (nodes != null) {
                    for (index in 0 until nodes.length()) {
                        val node = nodes.optJSONObject(index) ?: continue
                        if ((semanticId.isNotEmpty() &&
                                node.optString("semanticId") == semanticId) ||
                            (text.isNotEmpty() &&
                                node.optString("text").contains(text))
                        ) {
                            present = true
                            break
                        }
                    }
                }
                Observation(
                    holds = if (kind == "semanticNodePresent") present
                    else !present,
                    verifiable = semantic != null,
                    observed = JSONObject().put("present", present),
                )
            }
            "accessibilityNodePresent" -> {
                val text = postcondition.optString("text")
                val semanticId = postcondition.optString("semanticId")
                val needle = text.ifEmpty { semanticId }
                Observation(
                    holds = accessibilityTexts?.any { it.contains(needle) }
                        == true,
                    // Hardened build declares no accessibility service:
                    // unavailable is unverified, never verified.
                    verifiable = accessibilityTexts != null,
                    observed = JSONObject()
                        .put("available", accessibilityTexts != null)
                        .put(
                            "reason",
                            if (accessibilityTexts == null) {
                                "accessibility_service_unavailable"
                            } else {
                                JSONObject.NULL
                            },
                        ),
                )
            }
            "notificationAbsent" -> {
                val notifications = sections.optJSONObject("notifications")
                    ?: JSONObject()
                val available = notifications.optBoolean("available")
                val count = notifications.optJSONObject("byPackage")
                    ?.optInt(postcondition.optString("packageName"), 0) ?: 0
                Observation(
                    holds = available && count == 0,
                    verifiable = available,
                    observed = notifications,
                )
            }
            "configRevision" -> {
                val launcher = sections.optJSONObject("launcher")
                    ?: JSONObject()
                val revision = launcher.optString("configRevision")
                    .takeIf { it.isNotEmpty() && !launcher.isNull("configRevision") }
                val holds = if (postcondition.optBoolean("changedFromActionStart")) {
                    revision != null && revisionAtStart != null &&
                        revision != revisionAtStart
                } else {
                    revision == postcondition.optString("revision")
                }
                Observation(
                    holds = holds,
                    verifiable = revision != null,
                    observed = JSONObject()
                        .put("configRevision", revision ?: JSONObject.NULL)
                        .put(
                            "revisionAtStart",
                            revisionAtStart ?: JSONObject.NULL,
                        ),
                )
            }
            "deviceState" -> {
                val device = sections.optJSONObject("device") ?: JSONObject()
                val field = postcondition.optString("field")
                Observation(
                    holds = device.has(field) &&
                        device.optBoolean(field) ==
                        postcondition.optBoolean("value"),
                    verifiable = device.has(field),
                    observed = JSONObject()
                        .put(field, device.opt(field) ?: JSONObject.NULL),
                )
            }
            "packageInstalled", "packageAbsent" -> Observation(
                holds = if (kind == "packageInstalled") {
                    packageInstalled == true
                } else {
                    packageInstalled == false
                },
                verifiable = packageInstalled != null,
                observed = JSONObject()
                    .put("packageName", postcondition.optString("packageName"))
                    .put(
                        "installed",
                        packageInstalled ?: JSONObject.NULL,
                    ),
            )
            else -> Observation(false, false, JSONObject())
        }
    }
}
