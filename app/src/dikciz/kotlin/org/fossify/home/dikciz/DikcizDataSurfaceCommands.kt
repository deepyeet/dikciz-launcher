package org.fossify.home.dikciz

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import android.os.StatFs
import android.provider.CalendarContract
import android.provider.ContactsContract
import java.io.File
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/**
 * Data-surface commands (design §9; tranche T8). Administration
 * (dataSurfaceGet/Update) is owner-only; enrolment, widget
 * consent, file-index enablement/roots and reset are phone-only
 * owner-UI acts. Sensor-trigger definitions and file-index
 * limits/extensions are owner-token authorable (convenience
 * state). Projections are narrow read-only shapes: placed
 * widgets need a per-widget consent bound to the widget's exact
 * source, other actors need the explicit per-kind grant or the
 * dedicated script bucket. There is no data bundle.
 */
internal object DikcizDataSurfaceCommands {
    private fun text(maximum: Int, description: String? = null): JSONObject =
        JSONObject().put("type", "string").put("maxLength", maximum)
            .apply { description?.let { put("description", it) } }

    private fun enumeration(vararg values: String): JSONObject =
        text(64).put("enum", JSONArray(values.toList()))

    private fun integer(minimum: Int, maximum: Int): JSONObject =
        JSONObject().put("type", "integer").put("minimum", minimum)
            .put("maximum", maximum)

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(
            DikcizDataSurface.TYPE_GET, "dikciz_data_surface_get",
            "Read data-surface state: per-domain content enrolments " +
                "(calendar/contacts/sms/callLog/media, read and write, " +
                "with Android permission declared/granted state), " +
                "per-widget projection consents, file-index " +
                "configuration and index summary, and sensor-trigger " +
                "definitions. Owner-only and non-delegable: explicit " +
                "command.dataSurfaceGet grants are inert. Works in " +
                "safe mode.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizDataSurface.TYPE_UPDATE, "dikciz_data_surface_update",
            "Update data-surface state. Owner-only. Enrolments, widget " +
                "consents, file-index enablement/roots and reset are " +
                "phone-only (owner UI) and refused for owner tokens; " +
                "sensor-trigger definitions and file-index " +
                "maximumFiles/extensions may be owner-token authored. " +
                "patch fields: reset, enrolments[{domain,read,write}], " +
                "widgetConsents[{widgetAddress,kind,enabled}] (the " +
                "source hash is captured on the phone from the current " +
                "widget, never supplied), fileIndex{enabled,roots," +
                "maximumFiles,extensions}, sensorTriggers[{id,kind," +
                "enabled,mode,enterThreshold,exitThreshold," +
                "minimumIntervalMilliseconds}] (full replacement list). " +
                "Optional expectedRevision CAS from dataSurfaceGet. " +
                "Disabling the file index destroys the stored index.",
            mapOf(
                "patch" to JSONObject().put("type", "object"),
                "expectedRevision" to text(80),
                "fieldClass" to text(16, "Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only."),
            ),
            setOf("patch"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizDataSurface.TYPE_PROJECTION, "dikciz_data_projection",
            "Read one narrow data projection: agenda (calendar " +
                "instances in the next hours, title/begin/end/allDay/" +
                "location only), contacts (display name, starred, " +
                "hasPhone only; never numbers or emails), frecency " +
                "(ranked labels and components, hidden apps excluded, " +
                "no counts or scores), notifications (the policy-" +
                "filtered important projection, no action tokens), " +
                "device (battery/charging/storage/network), clock " +
                "(time, timezone, next alarm) or weather (current/" +
                "today/hourly/daily for a manually chosen city via " +
                "Open-Meteo; no location permission, city and units " +
                "are request parameters). Agenda/contacts need " +
                "the Android read permission plus phone enrolment and " +
                "degrade to state=unavailable with a reason. Placed " +
                "widgets need a per-widget consent for this exact kind " +
                "and source; other actors need the explicit " +
                "command.dataProjection.kind.<kind> grant. No bundle " +
                "includes projections.",
            mapOf(
                "kind" to enumeration(
                    *DikcizDataSurface.PROJECTION_KINDS.toTypedArray(),
                ),
                "limit" to integer(1, 50),
                "hours" to integer(1, 168),
                "city" to text(80),
                "units" to enumeration(
                    *DikcizWeatherProvider.UNITS.toTypedArray(),
                ),
            ),
            setOf("kind"), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizDataSurface.TYPE_FILE_INDEX_STATUS,
            "dikciz_file_index_status",
            "Read file-index status: enabled, enrolled roots with " +
                "per-root state/counts, indexed entry count, build " +
                "time, staleness and truncation. Metadata only; the " +
                "index never stores file contents. Needs files.read.v2 " +
                "or the explicit command.fileIndexStatus grant. Works " +
                "in safe mode.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizDataSurface.TYPE_FILE_INDEX_REBUILD,
            "dikciz_file_index_rebuild",
            "Rebuild the metadata-only file index from the enrolled " +
                "roots: bounded walk (maximumFiles, depth 12, visited " +
                "and time caps, truncation reported), symlinks never " +
                "followed, hidden entries skipped, the Frecency config " +
                "tree and protected private roots pruned on canonical " +
                "paths. Explicit command.fileIndexRebuild grant only; " +
                "no bundle includes rebuild. Search the result with " +
                "dikciz_search_query collection=files (files.read.v2).",
            emptyMap(), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizDataSurface.TYPE_SENSOR_TRIGGER_STATUS,
            "dikciz_sensor_trigger_status",
            "Read sensor-trigger definitions with per-trigger " +
                "availability (sensor present, permission-free, armed " +
                "by a subscriber) and last coarsened state. Light, " +
                "proximity and motion are permission-free; step needs " +
                "ACTIVITY_RECOGNITION, which this build does not " +
                "declare, so step triggers never arm. Needs " +
                "sensors.read.v2 or the explicit " +
                "command.sensorTriggerStatus grant. Works in safe mode.",
            emptyMap(), readOnly = true,
        ),
    )

    fun validate(type: String, request: JSONObject) {
        fun invalid(message: String): Nothing =
            DikcizNativeCommands.invalid(message)
        when (type) {
            DikcizDataSurface.TYPE_UPDATE -> {
                val patch = request.optJSONObject("patch")
                    ?: invalid("patch must be an object")
                val allowed = setOf(
                    "reset", "enrolments", "widgetConsents",
                    "fileIndex", "sensorTriggers",
                )
                if (patch.keys().asSequence().any { it !in allowed }) {
                    invalid("unknown data surface patch field")
                }
                if (patch.length() == 0) invalid("patch is empty")
                if (patch.has("reset") &&
                    patch.opt("reset") !is Boolean
                ) {
                    invalid("reset must be boolean")
                }
            }
            DikcizDataSurface.TYPE_PROJECTION -> {
                val kind = request.getString("kind")
                if (kind !in DikcizDataSurface.PROJECTION_KINDS) {
                    invalid("unknown projection kind")
                }
                if (request.has("hours") && kind != "agenda") {
                    invalid("hours applies to kind=agenda only")
                }
                if ((request.has("city") || request.has("units")) &&
                    kind != "weather"
                ) {
                    invalid("city/units apply to kind=weather only")
                }
                if (kind == "weather") {
                    val city = request.optString("city")
                    DikcizWeatherProvider.validateCity(city)
                        ?.let { invalid(it) }
                    val units = request.optString(
                        "units",
                        DikcizWeatherProvider.UNITS_FAHRENHEIT,
                    )
                    if (units !in DikcizWeatherProvider.UNITS) {
                        invalid("units must be fahrenheit or celsius")
                    }
                }
            }
        }
    }

    fun execute(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizDataSurface.attach(context)
        return when (type) {
            DikcizDataSurface.TYPE_GET -> get(context)
            DikcizDataSurface.TYPE_UPDATE -> update(context, request, actor)
            DikcizDataSurface.TYPE_PROJECTION ->
                projection(context, request, actor)
            DikcizDataSurface.TYPE_FILE_INDEX_STATUS ->
                fileIndexStatus(context)
            DikcizDataSurface.TYPE_FILE_INDEX_REBUILD -> {
                val index = DikcizDataSurface.rebuildIndex(
                    System.currentTimeMillis(),
                )
                fileIndexStatus(context).put(
                    "rebuiltEntries", index.entries.size,
                )
            }
            DikcizDataSurface.TYPE_SENSOR_TRIGGER_STATUS ->
                sensorTriggerStatus(context)
            else -> DikcizNativeCommands.invalid()
        }
    }

    // ---- administration -------------------------------------------------

    private fun domainPermission(domain: String): Pair<String, String> =
        when (domain) {
            "calendar" -> Manifest.permission.READ_CALENDAR to
                Manifest.permission.WRITE_CALENDAR
            "contacts" -> Manifest.permission.READ_CONTACTS to
                Manifest.permission.WRITE_CONTACTS
            "sms" -> Manifest.permission.READ_SMS to
                Manifest.permission.SEND_SMS
            "callLog" -> Manifest.permission.READ_CALL_LOG to
                Manifest.permission.WRITE_CALL_LOG
            else -> Manifest.permission.READ_MEDIA_IMAGES to
                Manifest.permission.READ_MEDIA_IMAGES
        }

    private fun declaredPermissions(context: Context): Set<String> =
        runCatching {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_PERMISSIONS,
            ).requestedPermissions?.toSet().orEmpty()
        }.getOrDefault(emptySet())

    private fun get(context: Context): JSONObject {
        val state = DikcizDataSurface.state()
        val declared = declaredPermissions(context)
        val enrolments = JSONArray()
        for (domain in DikcizDataSurface.DOMAINS) {
            val enrolment = state.enrolment(domain)
            val (readPermission, writePermission) =
                domainPermission(domain)
            enrolments.put(
                JSONObject()
                    .put("domain", domain)
                    .put("readEnrolled", enrolment.read)
                    .put("writeEnrolled", enrolment.write)
                    .put(
                        "readPermissionDeclared",
                        readPermission in declared,
                    )
                    .put(
                        "readPermissionGranted",
                        context.checkSelfPermission(readPermission) ==
                            PackageManager.PERMISSION_GRANTED,
                    )
                    .put(
                        "writePermissionDeclared",
                        writePermission in declared &&
                            writePermission != readPermission,
                    )
                    .put(
                        "writePermissionGranted",
                        writePermission != readPermission &&
                            context.checkSelfPermission(
                                writePermission,
                            ) == PackageManager.PERMISSION_GRANTED,
                    ),
            )
        }
        return JSONObject()
            .put("corrupt", DikcizDataSurface.isCorrupt())
            .put(
                "corruptReason",
                DikcizDataSurface.corruptReason() ?: JSONObject.NULL,
            )
            .put("revision", DikcizDataSurface.revision(state))
            .put("enrolments", enrolments)
            .put(
                "widgetConsents",
                JSONArray(state.widgetConsents.map { consent ->
                    consent.toJson().put(
                        "current",
                        consentCurrent(context, consent),
                    )
                }),
            )
            .put("fileIndex", fileIndexStatus(context))
            .put(
                "sensorTriggers",
                sensorTriggerStatus(context)
                    .getJSONArray("triggers"),
            )
            .put(
                "projectionKinds",
                JSONArray(DikcizDataSurface.PROJECTION_KINDS),
            )
            .put(
                "projectionFieldsVersion",
                DikcizDataSurface.PROJECTION_FIELDS_VERSION,
            )
    }

    /** True when the consented widget still exists with that source. */
    private fun consentCurrent(
        context: Context,
        consent: DikcizDataSurface.WidgetConsent,
    ): Boolean {
        val widget = resolveWidget(context, consent.widgetAddress)
            ?: return false
        return widgetSourceHash(widget) == consent.sourceHash &&
            consent.fieldsVersion ==
            DikcizDataSurface.PROJECTION_FIELDS_VERSION
    }

    internal fun resolveWidget(
        context: Context,
        widgetAddress: String,
    ): HtmlHomeWidget? {
        val configuration = runCatching {
            HomeConfigStore(context).loadOrCreate()
        }.getOrNull() ?: return null
        val target = configuration.scriptWidgetTarget(widgetAddress)
            ?: return null
        val page = configuration.pages.firstOrNull {
            it.id == target.pageID
        } ?: return null
        return page.widgets.firstOrNull {
            it.id == target.widgetID
        } as? HtmlHomeWidget
    }

    /**
     * Consent source identity (design R2): the exact HTML/CSS/JS
     * the owner approved. Title/enabled/subscriptions are not part
     * of it; any source edit suspends consent.
     */
    internal fun widgetSourceHash(widget: HtmlHomeWidget): String =
        "sha256:" + DikcizBridges.sha256Hex(
            DikcizBridges.canonical(
                JSONObject()
                    .put("html", widget.html)
                    .put("css", widget.css)
                    .put("javascript", widget.javascript),
            ),
        )

    private fun update(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val patch = request.getJSONObject("patch")
        // Derived field class (handler defense in depth): enrolment
        // fields are phone-only for the direct owner-UI actor only,
        // so a nested wrapper around an owner origin never passes.
        val derived = DikcizSettingsPolicy.classify(
            DikcizDataSurface.TYPE_UPDATE, request,
        )
        if (derived == DikcizSettingsPolicy.FieldClass.Unknown) {
            DikcizNativeCommands.invalid("patch has unknown fields")
        }
        DikcizSettingsPolicy.fieldClassClaimError(
            DikcizDataSurface.TYPE_UPDATE, request, derived,
        )?.let { DikcizNativeCommands.invalid(it) }
        if (actor?.effective?.isOwner != true) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "data surface administration is owner-only",
            )
        }
        val phoneOnly =
            derived == DikcizSettingsPolicy.FieldClass.Enrolment
        if (phoneOnly && actor?.kind != DikcizActorKind.OwnerUi) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Enrolment, widget consent, file-index enablement/" +
                    "roots and reset are phone-only (owner UI); " +
                    "owner tokens may author sensor triggers and " +
                    "file-index limits only",
            )
        }
        if (patch.optBoolean("reset")) {
            if (patch.length() != 1) {
                DikcizNativeCommands.invalid(
                    "reset cannot combine with other patch fields",
                )
            }
            if (!DikcizDataSurface.reset()) {
                DikcizNativeCommands.failure(
                    DikcizNativeCommands.ERROR_FAILED,
                    "Data surface state could not be reset",
                )
            }
            DikcizSensorTriggerEngine.reset()
            return get(context).put("state", "reset")
        }
        // Transactional (T8 review B3): corrupt check,
        // expectedRevision CAS, patch application and the save
        // (with index purge/clear on disable or root removal)
        // happen under one lock acquisition in transactUpdate.
        DikcizDataSurface.transactUpdate(
            request.optString("expectedRevision")
                .takeIf { it.isNotEmpty() },
        ) { current ->
            applyPatch(current, patch) { address ->
                resolveWidget(context, address)
                    ?.let(::widgetSourceHash)
            }
        }
        DikcizSensorTriggerEngine.refresh()
        requestAutomationReconfigure(context)
        return get(context).put("state", "saved")
    }

    /**
     * Pure patch application against [current]; [consentHash]
     * captures a widget's current source hash server-side (null
     * when no HTML widget sits at the address). Throws on any
     * invalid field, in which case transactUpdate saves nothing.
     * Extracted so the phone UI's patch shapes and the handler's
     * accepted shapes are tested against each other.
     */
    internal fun applyPatch(
        current: DikcizDataSurface.State,
        patch: JSONObject,
        consentHash: (String) -> String?,
    ): DikcizDataSurface.State {
        var next = current
        patch.optJSONArray("enrolments")?.let { array ->
            if (array.length() > DikcizDataSurface.DOMAINS.size) {
                DikcizNativeCommands.invalid("too many enrolments")
            }
            val enrolments = next.enrolments.toMutableMap()
            val seen = mutableSetOf<String>()
            for (index in 0 until array.length()) {
                val entry = array.optJSONObject(index)
                    ?: DikcizNativeCommands.invalid(
                        "enrolment must be an object",
                    )
                if (entry.keys().asSequence().any {
                        it !in setOf("domain", "read", "write")
                    }
                ) {
                    DikcizNativeCommands.invalid(
                        "unknown enrolment field",
                    )
                }
                val domain = entry.optString("domain")
                if (domain !in DikcizDataSurface.DOMAINS ||
                    !seen.add(domain)
                ) {
                    DikcizNativeCommands.invalid(
                        "enrolment domain is invalid or repeated",
                    )
                }
                val existing = next.enrolment(domain)
                enrolments[domain] = DikcizDataSurface.Enrolment(
                    read = booleanField(entry, "read", existing.read),
                    write = booleanField(
                        entry, "write", existing.write,
                    ),
                )
            }
            next = next.copy(
                enrolments = enrolments.filterValues {
                    it.read || it.write
                },
            )
        }
        patch.optJSONArray("widgetConsents")?.let { array ->
            if (array.length() > DikcizDataSurface.MAXIMUM_CONSENTS) {
                DikcizNativeCommands.invalid("too many consents")
            }
            val consents = next.widgetConsents.toMutableList()
            for (index in 0 until array.length()) {
                val entry = array.optJSONObject(index)
                    ?: DikcizNativeCommands.invalid(
                        "consent must be an object",
                    )
                if (entry.keys().asSequence().any {
                        it !in setOf(
                            "widgetAddress", "kind", "enabled",
                        )
                    }
                ) {
                    DikcizNativeCommands.invalid(
                        "unknown consent field; the source hash is " +
                            "captured on the phone, never supplied",
                    )
                }
                val address = entry.optString("widgetAddress")
                val kind = entry.optString("kind")
                if (kind !in DikcizDataSurface.PROJECTION_KINDS) {
                    DikcizNativeCommands.invalid(
                        "projection kind is invalid",
                    )
                }
                consents.removeAll {
                    it.widgetAddress == address && it.kind == kind
                }
                if (booleanField(entry, "enabled", false)) {
                    val sourceHash = consentHash(address)
                        ?: DikcizNativeCommands.invalid(
                            "no HTML widget at that address",
                        )
                    consents += DikcizDataSurface.WidgetConsent(
                        widgetAddress = address,
                        kind = kind,
                        sourceHash = sourceHash,
                    )
                }
            }
            if (consents.size > DikcizDataSurface.MAXIMUM_CONSENTS) {
                DikcizNativeCommands.invalid("too many consents")
            }
            next = next.copy(widgetConsents = consents)
        }
        patch.optJSONObject("fileIndex")?.let { section ->
            if (section.keys().asSequence().any {
                    it !in setOf(
                        "enabled", "roots", "maximumFiles",
                        "extensions",
                    )
                }
            ) {
                DikcizNativeCommands.invalid(
                    "unknown fileIndex field",
                )
            }
            val existing = next.fileIndex
            val roots = if (section.has("roots")) {
                stringArray(
                    section, "roots",
                    DikcizDataSurface.MAXIMUM_ROOTS,
                    DikcizDataSurface.MAXIMUM_ROOT_LENGTH,
                ).map { root ->
                    // Canonicalise at enrolment: a symlinked root
                    // enrols its real target, which the owner sees
                    // in dataSurfaceGet, never the link spelling.
                    val canonical = runCatching {
                        File(root).canonicalFile
                    }.getOrNull()
                        ?: DikcizNativeCommands.invalid(
                            "root cannot be resolved: $root",
                        )
                    DikcizDataSurface.validateRootPath(
                        canonical.path,
                    )?.let {
                        DikcizNativeCommands.invalid(it)
                    }
                    if (DikcizFileCommands.isProtectedPath(canonical) ||
                        DikcizFileCommands.isCredentialPath(canonical)
                    ) {
                        DikcizNativeCommands.invalid(
                            "root is protected private storage",
                        )
                    }
                    if (!canonical.isDirectory) {
                        DikcizNativeCommands.invalid(
                            "root is not an existing directory: $root",
                        )
                    }
                    canonical.path
                }
            } else {
                existing.roots
            }
            val config = DikcizDataSurface.FileIndexConfig(
                enabled = booleanField(
                    section, "enabled", existing.enabled,
                ),
                roots = roots,
                maximumFiles = if (section.has("maximumFiles")) {
                    DikcizNativeCommands.strictInteger(
                        section.opt("maximumFiles"), 1,
                        DikcizDataSurface.HARD_MAXIMUM_FILES.toLong(),
                    ).toInt()
                } else {
                    existing.maximumFiles
                },
                extensions = if (section.has("extensions")) {
                    stringArray(
                        section, "extensions",
                        DikcizDataSurface.MAXIMUM_EXTENSIONS, 16,
                    ).map { it.lowercase().removePrefix(".") }
                } else {
                    existing.extensions
                },
            )
            DikcizDataSurface.validateFileIndexConfig(config)?.let {
                DikcizNativeCommands.invalid(it)
            }
            next = next.copy(fileIndex = config)
        }
        patch.optJSONArray("sensorTriggers")?.let { array ->
            if (array.length() > DikcizDataSurface.MAXIMUM_TRIGGERS) {
                DikcizNativeCommands.invalid("too many triggers")
            }
            val triggers = (0 until array.length()).map { index ->
                val entry = array.optJSONObject(index)
                    ?: DikcizNativeCommands.invalid(
                        "trigger must be an object",
                    )
                if (entry.keys().asSequence().any {
                        it !in setOf(
                            "id", "kind", "enabled", "mode",
                            "enterThreshold", "exitThreshold",
                            "minimumIntervalMilliseconds",
                        )
                    }
                ) {
                    DikcizNativeCommands.invalid(
                        "unknown trigger field",
                    )
                }
                val trigger = DikcizDataSurface.SensorTrigger(
                    id = entry.optString("id"),
                    kind = entry.optString("kind"),
                    enabled = booleanField(entry, "enabled", false),
                    mode = entry.optString("mode", "above"),
                    enterThreshold = numberField(
                        entry, "enterThreshold",
                    ),
                    exitThreshold = numberField(
                        entry, "exitThreshold",
                    ),
                    minimumIntervalMilliseconds =
                        if (entry.has("minimumIntervalMilliseconds")) {
                            DikcizNativeCommands.strictInteger(
                                entry.opt(
                                    "minimumIntervalMilliseconds",
                                ),
                                1_000, 86_400_000,
                            )
                        } else {
                            60_000
                        },
                )
                DikcizDataSurface.validateTrigger(trigger)?.let {
                    DikcizNativeCommands.invalid(it)
                }
                trigger
            }
            if (triggers.distinctBy { it.id }.size != triggers.size) {
                DikcizNativeCommands.invalid("duplicate trigger id")
            }
            next = next.copy(sensorTriggers = triggers)
        }
        return next
    }

    /**
     * Best-effort automation-service reconfigure so trigger/root
     * changes register promptly. Starting an already-running
     * service re-runs its configure path; failure (background
     * start refusal) leaves the change pending until the next
     * configuration reload, which sensorTriggerStatus reports via
     * the armed flag.
     */
    private fun requestAutomationReconfigure(context: Context) {
        runCatching {
            context.startService(
                Intent(context, DikcizAutomationService::class.java),
            )
        }
    }

    private fun booleanField(
        document: JSONObject,
        key: String,
        fallback: Boolean,
    ): Boolean {
        if (!document.has(key)) return fallback
        return document.opt(key) as? Boolean
            ?: DikcizNativeCommands.invalid("$key must be boolean")
    }

    private fun numberField(document: JSONObject, key: String): Double {
        val value = document.opt(key) as? Number
            ?: DikcizNativeCommands.invalid("$key must be a number")
        val number = value.toDouble()
        if (!number.isFinite()) {
            DikcizNativeCommands.invalid("$key must be finite")
        }
        return number
    }

    private fun stringArray(
        document: JSONObject,
        key: String,
        maximumItems: Int,
        maximumLength: Int,
    ): List<String> {
        val array = document.optJSONArray(key)
            ?: DikcizNativeCommands.invalid("$key must be an array")
        if (array.length() > maximumItems) {
            DikcizNativeCommands.invalid("$key has too many items")
        }
        return (0 until array.length()).map { index ->
            val value = array.opt(index) as? String
                ?: DikcizNativeCommands.invalid(
                    "$key items must be strings",
                )
            if (value.length > maximumLength ||
                value.any(Char::isISOControl)
            ) {
                DikcizNativeCommands.invalid("$key item is invalid")
            }
            value
        }
    }

    // ---- projections ------------------------------------------------------

    private fun projection(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val kind = request.getString("kind")
        val limit = request.optInt("limit", 10)
        // Placed widgets: per-widget consent for this kind and
        // exact source. The notifications kind also honours the
        // T7 important-widget enrolment, which authorised the
        // same policy-filtered projection.
        if (actor?.effective?.kind == DikcizActorKind.HtmlWidget) {
            val address = actor.effective.id
            val consent = DikcizDataSurface.state()
                .consent(address, kind)
            val consented = consent != null &&
                consentCurrent(context, consent)
            val legacyNotifications = kind == "notifications" &&
                address in DikcizPrivileged.notificationPolicy()
                    .importantWidgetAddresses
            if (!consented && !legacyNotifications) {
                throw DikcizAutomationRequestException(
                    DikcizDataSurface.ERROR_NO_CONSENT,
                    "This widget has no current consent for the " +
                        "$kind projection; the owner consents it on " +
                        "the phone in Data surface settings",
                )
            }
        }
        val result = when (kind) {
            "agenda" -> agenda(
                context, limit, request.optInt("hours", 24),
            )
            "contacts" -> contacts(context, limit)
            "frecency" -> frecency(context, limit)
            "notifications" -> notifications(context, limit, actor)
            "device" -> device(context)
            "clock" -> clock(context)
            "weather" -> DikcizWeatherProvider.projection(
                context,
                request.optString("city"),
                request.optString(
                    "units",
                    DikcizWeatherProvider.UNITS_FAHRENHEIT,
                ),
            )
            else -> DikcizNativeCommands.invalid()
        }
        return result
            .put("kind", kind)
            .put(
                "fieldsVersion",
                DikcizDataSurface.PROJECTION_FIELDS_VERSION,
            )
    }

    private fun unavailable(reason: String): JSONObject = JSONObject()
        .put("state", "unavailable")
        .put("reason", reason)
        .put("items", JSONArray())

    private fun agenda(
        context: Context,
        limit: Int,
        hours: Int,
    ): JSONObject {
        if (!DikcizDataSurface.enrolled("calendar", write = false)) {
            return unavailable("enrolment_required")
        }
        if (context.checkSelfPermission(
                Manifest.permission.READ_CALENDAR,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return unavailable("permission_required")
        }
        val now = System.currentTimeMillis()
        val end = now + hours * 3_600_000L
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(now.toString())
            .appendPath(end.toString())
            .build()
        val items = JSONArray()
        try {
            context.contentResolver.query(
                uri,
                arrayOf(
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.ALL_DAY,
                    CalendarContract.Instances.EVENT_LOCATION,
                ),
                null, null,
                CalendarContract.Instances.BEGIN + " ASC",
            )?.use { cursor ->
                while (cursor.moveToNext() && items.length() < limit) {
                    items.put(
                        JSONObject()
                            .put(
                                "title",
                                (cursor.getString(0) ?: "")
                                    .take(120),
                            )
                            .put("beginMilliseconds", cursor.getLong(1))
                            .put("endMilliseconds", cursor.getLong(2))
                            .put("allDay", cursor.getInt(3) != 0)
                            .put(
                                "location",
                                (cursor.getString(4) ?: "")
                                    .take(120),
                            ),
                    )
                }
            }
        } catch (exception: SecurityException) {
            return unavailable("permission_required")
        }
        return JSONObject()
            .put("state", "available")
            .put("items", items)
            .put("rangeStartMilliseconds", now)
            .put("rangeEndMilliseconds", end)
    }

    private fun contacts(context: Context, limit: Int): JSONObject {
        if (!DikcizDataSurface.enrolled("contacts", write = false)) {
            return unavailable("enrolment_required")
        }
        if (context.checkSelfPermission(
                Manifest.permission.READ_CONTACTS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return unavailable("permission_required")
        }
        val items = JSONArray()
        try {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.Contacts.DISPLAY_NAME,
                    ContactsContract.Contacts.STARRED,
                    ContactsContract.Contacts.HAS_PHONE_NUMBER,
                ),
                null, null,
                ContactsContract.Contacts.STARRED + " DESC, " +
                    ContactsContract.Contacts.DISPLAY_NAME + " ASC",
            )?.use { cursor ->
                while (cursor.moveToNext() && items.length() < limit) {
                    val name = cursor.getString(0) ?: continue
                    items.put(
                        JSONObject()
                            .put("displayName", name.take(120))
                            .put("starred", cursor.getInt(1) != 0)
                            .put("hasPhone", cursor.getInt(2) != 0),
                    )
                }
            }
        } catch (exception: SecurityException) {
            return unavailable("permission_required")
        }
        return JSONObject()
            .put("state", "available")
            .put("items", items)
    }

    private fun frecency(context: Context, limit: Int): JSONObject {
        val configuration = runCatching {
            HomeConfigStore(context).loadOrCreate()
        }.getOrNull()
            ?: return unavailable("configuration_unavailable")
        val frecency = configuration.frecency
        val applications = DikcizAppCatalogue.load(
            context.packageManager, context.packageName,
        ).filter {
            it.component.packageName !in frecency.hiddenPackages
        }
        val detailed = DikcizAppUsage.detailed(
            context, frecency.windowDays, includePrevious = false,
        )
        val local = DikcizFrecencySignals.read(
            context, frecency.windowDays,
        )
        val search = local["search"].orEmpty()
        val notifications = local["notifications"].orEmpty()
        val now = System.currentTimeMillis()
        val breakdowns = applications.map { application ->
            val packageName = application.component.packageName
            val base = detailed.current[packageName]
                ?: DikcizAppSignals(packageName)
            val signals = base.copy(
                searchSelectionsByDay = search[packageName].orEmpty(),
                notificationsByDay =
                    notifications[packageName].orEmpty(),
            )
            DikcizFrecencyScoring.breakdown(
                application, signals, frecency, now,
            )
        }
        val ranked = DikcizFrecencyScoring.rank(breakdowns)
            .filter { !it.hidden && !it.excluded }
            .take(limit)
        // Ranked labels/components only: no counts, scores or
        // timing leave through the projection (design R2).
        return JSONObject()
            .put("state", "available")
            .put("usageAvailable", detailed.available)
            .put(
                "items",
                JSONArray(ranked.map { breakdown ->
                    JSONObject()
                        .put("label", breakdown.label.take(120))
                        .put("component", breakdown.component)
                        .put("packageName", breakdown.packageName)
                }),
            )
    }

    private fun notifications(
        context: Context,
        limit: Int,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizPrivileged.attach(context)
        return try {
            val result = DikcizNotificationAccess.important(
                context, actor, limit,
            )
            JSONObject()
                .put("state", "available")
                .put("items", result.getJSONArray("notifications"))
                .put("count", result.optInt("count"))
        } catch (exception: DikcizAutomationRequestException) {
            // Degrade like the other projections instead of
            // erroring the widget; the reason carries no content.
            unavailable(
                when (exception.code) {
                    DikcizPrivileged.ERROR_DISABLED ->
                        "notification_gate_disabled"
                    DikcizPrivileged.ERROR_SUSPENDED ->
                        "grant_suspended"
                    else -> "notification_listener_unavailable"
                },
            )
        }
    }

    private fun device(context: Context): JSONObject {
        val battery = context.registerReceiver(
            null, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )
        val level = battery?.getIntExtra(
            BatteryManager.EXTRA_LEVEL, -1,
        ) ?: -1
        val scale = battery?.getIntExtra(
            BatteryManager.EXTRA_SCALE, -1,
        ) ?: -1
        val plugged = battery?.getIntExtra(
            BatteryManager.EXTRA_PLUGGED, 0,
        ) ?: 0
        val storage = runCatching {
            StatFs(
                android.os.Environment.getDataDirectory().path,
            )
        }.getOrNull()
        val connectivity = context.getSystemService(
            ConnectivityManager::class.java,
        )
        val network = connectivity?.getNetworkCapabilities(
            connectivity.activeNetwork,
        )
        val power = context.getSystemService(PowerManager::class.java)
        return JSONObject()
            .put("state", "available")
            .put(
                "batteryPercent",
                if (level >= 0 && scale > 0) {
                    level * 100 / scale
                } else {
                    JSONObject.NULL
                },
            )
            .put("charging", plugged != 0)
            .put(
                "storageFreeBytes",
                storage?.availableBytes ?: JSONObject.NULL,
            )
            .put(
                "storageTotalBytes",
                storage?.totalBytes ?: JSONObject.NULL,
            )
            .put("networkAvailable", network != null)
            .put(
                "wifi",
                network?.hasTransport(
                    NetworkCapabilities.TRANSPORT_WIFI,
                ) ?: false,
            )
            .put(
                "cellular",
                network?.hasTransport(
                    NetworkCapabilities.TRANSPORT_CELLULAR,
                ) ?: false,
            )
            .put("powerSaveMode", power?.isPowerSaveMode ?: false)
            .put("items", JSONArray())
    }

    private fun clock(context: Context): JSONObject {
        val alarm = context.getSystemService(AlarmManager::class.java)
            ?.nextAlarmClock
        return JSONObject()
            .put("state", "available")
            .put("nowMilliseconds", System.currentTimeMillis())
            .put("timeZone", TimeZone.getDefault().id)
            .put(
                "nextAlarmAtMilliseconds",
                alarm?.triggerTime ?: JSONObject.NULL,
            )
            .put("items", JSONArray())
    }

    // ---- file index / sensor status --------------------------------------

    fun fileIndexStatus(context: Context): JSONObject {
        DikcizDataSurface.attach(context)
        val (state, index) = DikcizDataSurface.snapshot()
        val config = state.fileIndex
        val stale = config.enabled &&
            index.configRevision !=
            DikcizDataSurface.fileIndexConfigRevision(config)
        return JSONObject()
            .put("enabled", config.enabled)
            .put(
                "roots",
                JSONArray(config.roots.map { root ->
                    val report = index.roots.firstOrNull {
                        it.root == root
                    }
                    JSONObject()
                        .put(
                            "rootId",
                            DikcizDataSurface.rootId(root),
                        )
                        .put("root", root)
                        .put(
                            "state",
                            report?.state ?: "not_built",
                        )
                        .put("indexed", report?.indexed ?: 0)
                        .put(
                            "skippedSymlinks",
                            report?.skippedSymlinks ?: 0,
                        )
                        .put(
                            "skippedHidden",
                            report?.skippedHidden ?: 0,
                        )
                        .put(
                            "skippedProtected",
                            report?.skippedProtected ?: 0,
                        )
                        .put(
                            "truncated",
                            report?.truncated ?: false,
                        )
                }),
            )
            .put("maximumFiles", config.maximumFiles)
            .put("extensions", JSONArray(config.extensions))
            .put(
                "indexedEntries",
                // Disabled means destroyed; never report a
                // leftover stored count.
                if (config.enabled) index.entries.size else 0,
            )
            .put(
                "builtAtMilliseconds",
                if (index.builtAtMilliseconds > 0) {
                    index.builtAtMilliseconds
                } else {
                    JSONObject.NULL
                },
            )
            .put("stale", stale)
            .put("truncated", index.truncated)
            .put("metadataOnly", true)
    }

    fun sensorTriggerStatus(context: Context): JSONObject {
        DikcizDataSurface.attach(context)
        val manager = context.getSystemService(
            SensorManager::class.java,
        )
        val triggers = JSONArray()
        val definitions = DikcizDataSurface.snapshot().first
            .sensorTriggers
        for (trigger in definitions) {
            val sensorType = DikcizSensorTriggerEngine
                .sensorType(trigger.kind)
            val present = sensorType != null &&
                manager?.getDefaultSensor(sensorType) != null
            val permissionFree = trigger.kind != "step"
            val armed = trigger.enabled && present &&
                permissionFree &&
                DikcizSensorTriggerEngine.isArmed(trigger.id)
            triggers.put(
                trigger.toJson()
                    .put("sensorPresent", present)
                    .put("permissionFree", permissionFree)
                    .put("armed", armed)
                    .put(
                        "unavailableReason",
                        when {
                            !permissionFree ->
                                "activity_recognition_not_declared"
                            !present -> "sensor_absent"
                            !trigger.enabled -> "disabled"
                            !armed -> "no_subscriber"
                            else -> JSONObject.NULL
                        },
                    )
                    .put(
                        "state",
                        DikcizSensorTriggerEngine.stateOf(trigger.id)
                            ?: JSONObject.NULL,
                    )
                    .put(
                        "valueBand",
                        DikcizSensorTriggerEngine.bandOf(trigger.id)
                            ?: JSONObject.NULL,
                    ),
            )
        }
        return JSONObject().put("triggers", triggers)
    }
}


/**
 * Phone-UI patch construction (T8 review B1). The settings
 * dialog renders dataSurfaceGet output, whose fileIndex.roots
 * are status objects and whose sensorTriggers carry status
 * fields (sensorPresent/armed/state/...) on top of the
 * definition. Feeding those shapes back into dataSurfaceUpdate
 * verbatim is invalid, so every UI patch is built here by
 * whitelisting exactly the fields the handler accepts, and the
 * shapes are unit-tested against applyPatch.
 */
internal object DikcizDataSurfaceUiPatch {
    /** Root path strings from a fileIndex status object. */
    fun rootStrings(fileIndexStatus: JSONObject): List<String> {
        val roots = fileIndexStatus.optJSONArray("roots")
            ?: return emptyList()
        return (0 until roots.length()).mapNotNull { index ->
            when (val entry = roots.opt(index)) {
                is JSONObject ->
                    entry.optString("root").takeIf { it.isNotEmpty() }
                is String -> entry.takeIf { it.isNotEmpty() }
                else -> null
            }
        }
    }

    fun rootsPatch(
        fileIndexStatus: JSONObject,
        root: String,
        add: Boolean,
    ): JSONObject {
        val trimmed = root.trim()
        val roots = rootStrings(fileIndexStatus)
            .filter { it != trimmed }
            .toMutableList()
        if (add && trimmed.isNotEmpty()) roots += trimmed
        return JSONObject().put(
            "fileIndex",
            JSONObject().put("roots", JSONArray(roots)),
        )
    }

    fun fileIndexEnabledPatch(enabled: Boolean): JSONObject =
        JSONObject().put(
            "fileIndex", JSONObject().put("enabled", enabled),
        )

    /** Definition-only trigger objects from a status array. */
    fun triggerDefinitions(statusTriggers: JSONArray): JSONArray {
        val definitions = JSONArray()
        for (index in 0 until statusTriggers.length()) {
            val entry = statusTriggers.optJSONObject(index)
                ?: continue
            definitions.put(triggerDefinition(entry))
        }
        return definitions
    }

    private fun triggerDefinition(entry: JSONObject): JSONObject {
        val definition = JSONObject()
        for (key in TRIGGER_DEFINITION_KEYS) {
            if (entry.has(key) && !entry.isNull(key)) {
                definition.put(key, entry.opt(key))
            }
        }
        return definition
    }

    /**
     * Add/replace ([replacement] non-null) or remove one trigger,
     * preserving every other definition exactly. Replacing keeps
     * the existing minimumIntervalMilliseconds and enabled flag
     * when the replacement does not carry them (the phone form
     * has no fields for either).
     */
    fun triggersPatch(
        statusTriggers: JSONArray,
        id: String,
        replacement: JSONObject?,
    ): JSONObject {
        val next = JSONArray()
        var existing: JSONObject? = null
        for (index in 0 until statusTriggers.length()) {
            val entry = statusTriggers.optJSONObject(index)
                ?: continue
            if (entry.optString("id") == id) {
                existing = entry
            } else {
                next.put(triggerDefinition(entry))
            }
        }
        if (replacement != null) {
            val definition = triggerDefinition(replacement)
            if (!definition.has("minimumIntervalMilliseconds")) {
                existing?.opt("minimumIntervalMilliseconds")
                    ?.let {
                        definition.put(
                            "minimumIntervalMilliseconds", it,
                        )
                    }
            }
            if (!definition.has("enabled")) {
                definition.put(
                    "enabled",
                    existing?.optBoolean("enabled", true) ?: true,
                )
            }
            next.put(definition)
        }
        return JSONObject().put("sensorTriggers", next)
    }

    fun consentPatch(
        widgetAddress: String,
        kind: String,
        enabled: Boolean,
    ): JSONObject = JSONObject().put(
        "widgetConsents",
        JSONArray().put(
            JSONObject()
                .put("widgetAddress", widgetAddress.trim())
                .put("kind", kind.trim())
                .put("enabled", enabled),
        ),
    )

    /**
     * Placed HTML widgets the owner can consent, as
     * (address, title) with the real H/V address spelling
     * (for example 1H1V-agenda) the handler resolves.
     */
    fun consentCandidates(
        configuration: HomeConfiguration,
    ): List<Pair<String, String>> =
        configuration.pages
            .sortedWith(
                compareBy(
                    { it.position.row }, { it.position.column },
                ),
            )
            .flatMap { page ->
                page.widgets.filterIsInstance<HtmlHomeWidget>()
                    .map { widget ->
                        page.scriptWidgetAddress(widget)
                            .persistedValue to widget.title
                    }
            }

    private val TRIGGER_DEFINITION_KEYS = listOf(
        "id", "kind", "enabled", "mode", "enterThreshold",
        "exitThreshold", "minimumIntervalMilliseconds",
    )
}

/**
 * Sensor-trigger engine: owns evaluators and the armed set the
 * automation service registers. Registration itself lives in
 * [DikcizAutomationService.registerSensors], which only registers
 * a trigger sensor while a script/rule subscribes to
 * sensorTrigger (battery: no subscriber, no sensor). Sampling is
 * deliberately slow: light/proximity are on-change, motion is
 * batched at 1s with report latency, step (if it could arm)
 * would batch at 10s.
 */
internal object DikcizSensorTriggerEngine {
    private val lock = Any()
    private var evaluators =
        mutableMapOf<String, DikcizSensorTriggerEvaluator>()
    private var stepBaselines = mutableMapOf<String, Long>()
    @Volatile private var armedIds: Set<String> = emptySet()
    @Volatile private var registeredTypes: Set<Int> = emptySet()

    fun sensorType(kind: String): Int? = when (kind) {
        "light" -> Sensor.TYPE_LIGHT
        "proximity" -> Sensor.TYPE_PROXIMITY
        "motion" -> Sensor.TYPE_ACCELEROMETER
        "step" -> Sensor.TYPE_STEP_COUNTER
        else -> null
    }

    /** Sampling period (microseconds) per kind; slow by design. */
    fun samplingPeriodMicroseconds(kind: String): Int = when (kind) {
        "motion" -> 1_000_000
        "step" -> 10_000_000
        else -> SensorManager.SENSOR_DELAY_NORMAL
    }

    fun maximumReportLatencyMicroseconds(kind: String): Int =
        when (kind) {
            "motion" -> 5_000_000
            "step" -> 30_000_000
            else -> 0
        }

    /** Enabled, permission-free triggers (step never arms). */
    fun armableTriggers():
        List<DikcizDataSurface.SensorTrigger> =
        DikcizDataSurface.state().sensorTriggers.filter {
            it.enabled && it.kind != "step"
        }

    fun setArmed(ids: Set<String>, types: Set<Int>) {
        armedIds = ids
        registeredTypes = types
    }

    fun isArmed(id: String): Boolean = id in armedIds

    fun stateOf(id: String): String? = synchronized(lock) {
        when (evaluators[id]?.entered) {
            true -> "entered"
            false -> "exited"
            null -> null
        }
    }

    fun bandOf(id: String): String? = synchronized(lock) {
        evaluators[id]?.lastValueBand
    }

    /** Drop evaluators whose definition changed or vanished. */
    fun refresh() {
        synchronized(lock) {
            val current = DikcizDataSurface.state().sensorTriggers
                .associateBy { it.id }
            evaluators.keys.retainAll(current.keys)
            stepBaselines.keys.retainAll(current.keys)
            // A threshold/mode edit re-baselines: the next reading
            // establishes state without a spurious event.
            for ((id, evaluator) in evaluators) {
                val trigger = current[id] ?: continue
                if (evaluator.trigger != trigger) {
                    evaluators[id] =
                        DikcizSensorTriggerEvaluator(trigger)
                }
            }
        }
    }

    fun reset() {
        synchronized(lock) {
            evaluators.clear()
            stepBaselines.clear()
        }
        armedIds = emptySet()
        registeredTypes = emptySet()
    }

    /**
     * Feed one raw sensor reading. Returns events to dispatch as
     * (trigger, transition) pairs; the service owns bus delivery.
     */
    fun onSensorValues(
        sensorType: Int,
        values: FloatArray,
        nowMilliseconds: Long,
    ): List<Pair<DikcizDataSurface.SensorTrigger, String>> {
        val fired = mutableListOf<
            Pair<DikcizDataSurface.SensorTrigger, String>,
            >()
        synchronized(lock) {
            for (trigger in armableTriggers()) {
                if (sensorType(trigger.kind) != sensorType) continue
                if (trigger.id !in armedIds) continue
                val value = when (trigger.kind) {
                    "motion" -> {
                        if (values.size < 3) continue
                        DikcizSensorTriggerEvaluator.motionDeviation(
                            values[0], values[1], values[2],
                        )
                    }
                    "step" -> {
                        // Unreachable while step never arms; kept
                        // correct if the permission decision changes.
                        val total = values.firstOrNull()
                            ?.toLong() ?: continue
                        val baseline = stepBaselines[trigger.id]
                        if (baseline == null) {
                            stepBaselines[trigger.id] = total
                            continue
                        }
                        (total - baseline).toDouble()
                    }
                    else -> values.firstOrNull()?.toDouble()
                        ?: continue
                }
                var evaluator = evaluators[trigger.id]
                if (evaluator == null ||
                    evaluator.trigger != trigger
                ) {
                    evaluator =
                        DikcizSensorTriggerEvaluator(trigger)
                    evaluators[trigger.id] = evaluator
                }
                evaluator.onValue(value, nowMilliseconds)?.let {
                    fired += trigger to it
                }
            }
        }
        return fired
    }
}
