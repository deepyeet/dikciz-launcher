package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/** One discovery and validation contract for network and owner command bindings. */
internal object DikcizNativeCommands {
    const val MAXIMUM_LIMIT = 200
    const val DEFAULT_LIMIT = 50
    const val MAXIMUM_TEXT = 4096
    const val MAXIMUM_OFFSET = 1_000_000
    const val MAXIMUM_BATCH = 32
    const val MAXIMUM_COLUMNS = 32
    const val MAXIMUM_RESPONSE_BYTES = 524_288
    const val TYPE_STATUS = "nativeDataStatus"
    const val TYPE_QUERY = "contentQuery"
    const val TYPE_WRITE = "contentWrite"
    const val TYPE_BATCH = "contentBatch"
    const val TYPE_NOTIFICATIONS = "notificationsList"
    const val TYPE_DEVICE_STATE = "deviceState"
    const val TYPE_APP_ICON = "appIcon"
    const val KEY_COMPONENT = "component"
    const val KEY_ICON_SIZE = "sizePixels"
    const val DEFAULT_ICON_SIZE = 64
    const val MINIMUM_ICON_SIZE = 16
    const val MAXIMUM_ICON_SIZE = 128
    const val ERROR_UNAVAILABLE = "native_unavailable"
    const val ERROR_FAILED = "native_operation_failed"
    const val ERROR_NOT_FOUND = "native_record_not_found"
    const val ERROR_READ_ONLY = "native_read_only"
    const val KEY_RESOURCE = "resource"
    const val KEY_ID = "id"
    const val KEY_VALUES = "values"
    const val KEY_OPERATION = "operation"
    const val KEY_OPERATIONS = "operations"
    const val KEY_BACK_REFERENCES = "backReferences"
    const val KEY_COLUMNS = "columns"
    const val KEY_FILTER = "filter"
    const val KEY_QUERY = "query"
    const val KEY_LIMIT = "limit"
    const val KEY_OFFSET = "offset"
    const val KEY_ITEMS = "items"
    const val KEY_HAS_MORE = "hasMore"
    const val KEY_STATE = "state"
    const val KEY_TEXT = "text"
    const val OP_CREATE = "create"
    const val OP_UPDATE = "update"
    const val OP_DELETE = "delete"
    private const val TYPE_STRING = "string"
    private const val TYPE_INTEGER = "integer"
    private const val TYPE_OBJECT = "object"
    private const val TYPE_ARRAY = "array"
    private val ENVELOPE = setOf("type", "requestId")
    private val PAGE_FIELDS = linkedMapOf(
        KEY_LIMIT to integer(1, MAXIMUM_LIMIT, DEFAULT_LIMIT),
        KEY_OFFSET to integer(0, MAXIMUM_OFFSET, 0),
    )
    private val WRITE_FIELDS = linkedMapOf(
        KEY_RESOURCE to string("Resource from nativeDataStatus.resources.", 64),
        KEY_OPERATION to string("create, update or delete. Updates and deletes require one positive row id.", 16),
        KEY_ID to integer(1, Int.MAX_VALUE),
        KEY_VALUES to JSONObject().put("type", TYPE_OBJECT).put("description", "Allowlisted provider columns and primitive values. Unspecified columns remain unchanged."),
        KEY_BACK_REFERENCES to JSONObject().put("type", TYPE_OBJECT).put("description", "Batch-only foreign-key column to earlier create-operation index, within the same provider."),
    )
    data class Definition(
        val type: String,
        val tool: String,
        val description: String,
        val fields: Map<String, JSONObject>,
        val required: Set<String> = emptySet(),
        val readOnly: Boolean = true,
        val mainThread: Boolean = false,
    ) {
        fun toolDocument(): JSONObject {
            val properties = JSONObject()
            fields.forEach { (name, schema) -> properties.put(name, schema) }
            properties.put(DikcizPermissionRequests.KEY_AUTO_REQUEST, JSONObject().put("type", "boolean").put("default", false)
                .put("description", "Owner permission recovery; never grants or retries."))
            properties.put(DikcizSlimAck.KEY_ACK, JSONObject().put("type", "boolean").put("default", false)
                .put("description", "Slim ack instead of full result; stripped before dispatch."))
            properties.put(DikcizFieldProjection.KEY_FIELDS, DikcizFieldProjection.schema())
            return JSONObject().put("name", tool).put("title", type).put("description", description)
                .put("inputSchema", JSONObject().put("type", TYPE_OBJECT).put("properties", properties)
                    .put("required", JSONArray(required.toList())).put("additionalProperties", false))
                .put("annotations", JSONObject().put("readOnlyHint", readOnly).put("destructiveHint", !readOnly)
                    .put("openWorldHint", !readOnly))
        }
    }
    val DEFINITIONS = listOf(
        Definition(TYPE_STATUS, "frecency_native_data_status", "Discover direct Android data resources, columns, operations and permission state. No UI automation or root.", emptyMap()),
        Definition(TYPE_QUERY, "frecency_content_query", "Read one bounded page from an allowlisted Android provider. Filter values use bound arguments. Query is literal substring search. Follow hasMore using offset plus returned item count.",
            PAGE_FIELDS + mapOf(KEY_RESOURCE to WRITE_FIELDS.getValue(KEY_RESOURCE), KEY_QUERY to string("Literal substring matched against the resource search columns.", 256),
                KEY_FILTER to JSONObject().put("type", TYPE_OBJECT).put("description", "Exact equality filters on allowlisted columns. Null matches SQL NULL."),
                KEY_COLUMNS to JSONObject().put("type", TYPE_ARRAY).put("maxItems", MAXIMUM_COLUMNS).put("minItems", 1).put("items", string("Allowlisted column.", 64))), setOf(KEY_RESOURCE)),
        Definition(TYPE_WRITE, "frecency_content_write", "Create, update or delete a single Android provider row. Native data status lists writable resources and columns. Android permissions and provider rules apply.", WRITE_FIELDS - KEY_BACK_REFERENCES, setOf(KEY_RESOURCE, KEY_OPERATION), false),
        Definition(TYPE_BATCH, "frecency_content_batch", "Apply at most 32 validated writes atomically within one Android provider. Earlier create results may supply allowlisted foreign-key back references. No arbitrary URI or SQL.",
            mapOf(KEY_OPERATIONS to JSONObject().put("type", TYPE_ARRAY).put("minItems", 1).put("maxItems", MAXIMUM_BATCH)
                .put("items", JSONObject().put("type", TYPE_OBJECT).put("properties", JSONObject(WRITE_FIELDS)).put("required", JSONArray(listOf(KEY_RESOURCE, KEY_OPERATION))).put("additionalProperties", false))), setOf(KEY_OPERATIONS), false),
        Definition(TYPE_NOTIFICATIONS, "frecency_notifications_list", "Read current notifications directly through the enabled notification listener, including bounded text and short-lived action tokens.", PAGE_FIELDS),
        Definition(TYPE_APP_ICON, "frecency_app_icon", "Read launchable activity icons as bounded encoded images. Use component for one icon or components (up to 32) for a batch in one round trip; results keyed by component under icons. sizePixels defaults to 64, accepts 16 through 128, and buckets to 64/96/128. format png (default) or webp (smaller). Works through the shared HTML and network command API.",
            mapOf(KEY_COMPONENT to string("Exact launchable component from appCatalogue.", 512), DikcizAppIcon.KEY_COMPONENTS to JSONObject().put("type", TYPE_ARRAY).put("maxItems", 32).put("minItems", 1).put("items", string("Exact launchable component from appCatalogue.", 512)), DikcizAppIcon.KEY_FORMAT to string("png or webp.", 8), KEY_ICON_SIZE to integer(MINIMUM_ICON_SIZE, MAXIMUM_ICON_SIZE, DEFAULT_ICON_SIZE))),
        Definition(TYPE_DEVICE_STATE, "frecency_device_state", "Read screen, battery, charging, audio, network, RAM, storage and CPU samples. System CPU may be unavailable under Android restrictions.", emptyMap()),
    ).plus(DikcizBackups.DEFINITIONS).plus(DikcizOperations.DEFINITIONS).plus(DikcizAutomationDebugger.DEFINITIONS).plus(DikcizRemotePolicy.DEFINITIONS).plus(DikcizSearch.DEFINITIONS).plus(DikcizEventJournal.DEFINITIONS).plus(DikcizShellSessions.DEFINITIONS).plus(DikcizNotificationControl.DEFINITIONS).plus(DikcizFileManagement.DEFINITIONS).plus(DikcizCommandJobs.DEFINITIONS).plus(listOf(DikcizCapabilities.DEFINITION)).plus(DikcizStateSnapshot.DEFINITIONS).plus(DikcizUndoCommands.DEFINITIONS).plus(listOf(DikcizIntentCatalogue.DEFINITION)).plus(DikcizAgentCards.DEFINITIONS).plus(DikcizPolicy.DEFINITIONS).plus(DikcizBridgeCommands.DEFINITIONS).plus(DikcizPrivilegedCommands.DEFINITIONS).plus(DikcizDataSurfaceCommands.DEFINITIONS).plus(DikcizLifecycleCommands.DEFINITIONS).plus(DikcizSettingsCommands.DEFINITIONS).plus(DikcizDiagnosticsCommands.DEFINITIONS).plus(DikcizAppArchive.DEFINITIONS).associateBy(Definition::type)
    val FIELDS = DEFINITIONS.mapValues { (_, definition) -> definition.fields.keys }
    val REQUIRED_FIELDS = DEFINITIONS.mapValues { (_, definition) -> definition.required }
    val TOOLS = DEFINITIONS.values.associate { it.tool to it.type }
    val READ_ONLY_TYPES = DEFINITIONS.values.filter(Definition::readOnly).map(Definition::type).toSet()
    val BACKGROUND_TYPES = DEFINITIONS.values.filterNot(Definition::mainThread).map(Definition::type).toSet()

    fun validate(type: String, request: JSONObject, envelope: Boolean = false) {
        val definition = DEFINITIONS.getValue(type)
        validateFields(request, definition.fields, definition.required, if (envelope) ENVELOPE else emptySet())
        if (type in DikcizStateSnapshot.TYPES) DikcizStateSnapshot.validate(type, request)
        if (type in DikcizUndoCommands.TYPES) DikcizUndoCommands.validate(type, request)
        if (type == DikcizRemotePolicy.TYPE_TOKENS) DikcizRemotePolicy.validate(request)
        if (type in DikcizSearch.TYPES) DikcizSearch.validate(type, request)
        if (type in DikcizEventJournal.TYPES) DikcizEventJournal.validate(type, request)
        if (type in DikcizShellSessions.TYPES) DikcizShellSessions.validate(type, request)
        if (type in DikcizCommandJobs.TYPES) DikcizCommandJobs.validate(type, request)
        if (type in DikcizBridges.TYPES) DikcizBridgeCommands.validate(type, request)
        if (type in DikcizPrivileged.TYPES) DikcizPrivilegedCommands.validate(type, request)
        if (type in DikcizDataSurface.TYPES) DikcizDataSurfaceCommands.validate(type, request)
        if (type in DikcizLifecycle.TYPES) DikcizLifecycleCommands.validate(type, request)
        if (type == DikcizAppArchive.TYPE) DikcizAppArchive.validate(request)
        when (type) {
            DikcizFileManagement.TYPE -> DikcizFileManagement.validate(request)
            DikcizNotificationControl.TYPE -> DikcizNotificationControl.validate(request)


            TYPE_APP_ICON -> {
                val format = request.optString(DikcizAppIcon.KEY_FORMAT, DikcizAppIcon.FORMAT_PNG)
                if (format != DikcizAppIcon.FORMAT_PNG && format != DikcizAppIcon.FORMAT_WEBP) invalid("Invalid icon format")
                val batch = request.optJSONArray(DikcizAppIcon.KEY_COMPONENTS)
                if (batch != null) {
                    if (batch.length() !in 1..32) invalid("Invalid icon batch")
                    for (index in 0 until batch.length()) {
                        if (android.content.ComponentName.unflattenFromString(batch.optString(index)) == null) invalid("Invalid app component")
                    }
                } else if (android.content.ComponentName.unflattenFromString(request.optString(KEY_COMPONENT)) == null) {
                    invalid("Invalid app component")
                }
            }
            TYPE_QUERY -> DikcizContentData.validateQuery(request)
            TYPE_WRITE -> DikcizContentData.validateWrite(request, false)
            TYPE_BATCH -> {
                val operations = request.getJSONArray(KEY_OPERATIONS)
                if (operations.length() !in 1..MAXIMUM_BATCH) invalid()
                var authority: String? = null
                for (index in 0 until operations.length()) {
                    val operation = operations.optJSONObject(index) ?: invalid()
                    validateFields(operation, WRITE_FIELDS, setOf(KEY_RESOURCE, KEY_OPERATION))
                    val resource = DikcizContentData.validateWrite(operation, true)
                    if (authority != null && authority != resource.uri.authority) invalid("Batches must stay within one provider")
                    authority = resource.uri.authority
                    operation.optJSONObject(KEY_BACK_REFERENCES)?.let { references ->
                        references.keys().forEach { key ->
                            val prior = strictInteger(references.opt(key), 0, (index - 1).toLong())
                            val earlier = operations.getJSONObject(prior.toInt())
                            if (earlier.getString(KEY_OPERATION) != OP_CREATE ||
                                key !in resource.references || earlier.getString(KEY_RESOURCE) != resource.references[key]) invalid("Invalid batch foreign-key reference")
                        }
                    }
                }
            }
        }
    }

    fun validateFields(request: JSONObject, fields: Map<String, JSONObject>, required: Set<String>, extra: Set<String> = emptySet()) {
        if (request.keys().asSequence().any { it !in fields && it !in extra } || required.any { !request.has(it) }) invalid()
        for ((key, schema) in fields) {
            if (!request.has(key)) continue
            val value = request.opt(key)
            val enumeration = schema.optJSONArray("enum")
            if (enumeration != null && (0 until enumeration.length()).none { enumeration.opt(it) == value }) invalid()
            val alternatives = schema.optJSONArray("oneOf")
            if (alternatives != null) {
                var matches = 0
                for (index in 0 until alternatives.length()) {
                    try {
                        validateFields(JSONObject().put(key, value), mapOf(key to alternatives.getJSONObject(index)), setOf(key))
                        matches++
                    } catch (exception: DikcizAutomationRequestException) {
                        if (exception.code != "validation_failed") throw exception
                    }
                }
                if (matches != 1) invalid()
                continue
            }
            if (schema.has("const") && schema.opt("const") != value) invalid()
            when (schema.getString("type")) {
                TYPE_STRING -> if (value !is String || value.length < schema.optInt("minLength", 0) || value.length > schema.optInt("maxLength", MAXIMUM_TEXT) || '\u0000' in value) invalid()
                "number" -> {
                    if (value !is Number) invalid()
                    val number = value.toDouble()
                    if (!number.isFinite() || number < schema.optDouble("minimum", -Double.MAX_VALUE) || number > schema.optDouble("maximum", Double.MAX_VALUE)) invalid()
                }
                "boolean" -> if (value !is Boolean) invalid()
                TYPE_INTEGER -> strictInteger(value, schema.optLong("minimum", 0), schema.optLong("maximum", Int.MAX_VALUE.toLong()))
                TYPE_OBJECT -> {
                    if (value !is JSONObject) invalid()
                    schema.optJSONObject("properties")?.let { properties ->
                        val nested = properties.keys().asSequence().associateWith { properties.getJSONObject(it) }
                        val needed = schema.optJSONArray("required")?.let { fields ->
                            (0 until fields.length()).map { fields.getString(it) }.toSet()
                        }.orEmpty()
                        val unknown = if (schema.optBoolean("additionalProperties", true)) value.keys().asSequence().toSet() - nested.keys else emptySet()
                        validateFields(value, nested, needed, unknown)
                    }
                }
                TYPE_ARRAY -> {
                    if (value !is JSONArray || value.length() < schema.optInt("minItems", 0) || value.length() > schema.optInt("maxItems", Int.MAX_VALUE)) invalid()
                    if (schema.optBoolean("uniqueItems", false) && (0 until value.length()).map { value.opt(it).toString() }.distinct().size != value.length()) invalid()
                    schema.optJSONObject("items")?.takeIf { it.has("type") || it.has("oneOf") }?.let { item ->
                        for (index in 0 until value.length()) validateFields(JSONObject().put("item", value.opt(index)),
                            mapOf("item" to item), setOf("item"))
                    }
                }
            }
        }
    }


    fun strictInteger(value: Any?, minimum: Long, maximum: Long): Long {
        if (value !is Int && value !is Long) invalid()
        val number = (value as Number).toLong()
        if (number !in minimum..maximum) invalid()
        return number
    }

    fun invalid(message: String = "Invalid native command arguments"): Nothing = throw DikcizAutomationRequestException("validation_failed", message)
    fun failure(code: String, message: String): Nothing = throw DikcizAutomationRequestException(code, message)
    fun requirePermission(context: android.content.Context, permission: String, requirement: String) {
        if (context.checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            failure("native_permission_" + requirement, "Android permission is required for this operation")
        }
    }
    fun page(items: List<JSONObject>, request: JSONObject): JSONObject = page(items, request) { it }

    fun <T> page(items: List<T>, request: JSONObject, encode: (T) -> JSONObject): JSONObject {
        val offset = request.optInt(KEY_OFFSET, 0)
        val limit = request.optInt(KEY_LIMIT, DEFAULT_LIMIT)
        return JSONObject().put(KEY_ITEMS, JSONArray(items.drop(offset).take(limit).map(encode)))
            .put(KEY_OFFSET, offset).put(KEY_LIMIT, limit).put(KEY_HAS_MORE, offset.toLong() + limit < items.size)
    }

    private fun string(description: String, maximum: Int): JSONObject = JSONObject().put("type", TYPE_STRING).put("description", description).put("maxLength", maximum)
    private fun integer(minimum: Int, maximum: Int, default: Int? = null): JSONObject = JSONObject().put("type", TYPE_INTEGER).put("minimum", minimum).put("maximum", maximum).apply { default?.let { put("default", it) } }
}
