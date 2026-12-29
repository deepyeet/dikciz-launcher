package org.fossify.home.dikciz

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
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
 * owner-UI acts. File-index limits/extensions are owner-token
 * authorable (convenience state). Projections are narrow read-only shapes: placed
 * widgets need a per-widget consent bound to the widget's exact
 * source, other actors need the explicit per-kind grant or the
 * There is no data bundle.
 */
internal object DikcizDataSurfaceCommands {
    // The Frequent widget asks for the whole launchable pool
    // (0.75.0): filtering/searching must never miss an app
    // just because it ranked below a page-sized cut. The cap
    // still bounds a projection request. The schema maximum
    // must cover this (0.76.0: it stayed at the old 50, so
    // schema validation rejected the widget's limit=512
    // before the consent check and the widget only ever
    // showed its generic load error). Every other kind keeps
    // the prior 50 bound, enforced by clamping in
    // projection() so widening the schema does not widen
    // agenda/contacts/notifications exposure.
    internal const val MAXIMUM_FRECENCY_PROJECTION_LIMIT = 512
    internal const val MAXIMUM_PROJECTION_LIMIT = 50

    /**
     * Effective item cap for one projection request: frecency
     * may take the whole pool, every other kind is clamped to
     * the prior bound whatever the schema accepted.
     */
    internal fun effectiveProjectionLimit(kind: String, limit: Int): Int =
        if (kind == "frecency") {
            limit.coerceIn(1, MAXIMUM_FRECENCY_PROJECTION_LIMIT)
        } else {
            limit.coerceIn(1, MAXIMUM_PROJECTION_LIMIT)
        }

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
            DikcizDataSurface.TYPE_GET, "frecency_data_surface_get",
            "Read data-surface state: per-domain content enrolments " +
                "(calendar/contacts, read and write, " +
                "with Android permission declared/granted state), " +
                "per-widget projection consents, file-index " +
                "configuration and index summary. Owner-only and non-delegable: explicit " +
                "command.dataSurfaceGet grants are inert. Works in " +
                "safe mode.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizDataSurface.TYPE_UPDATE, "frecency_data_surface_update",
            "Update data-surface state. Owner-only. Enrolments, widget " +
                "consents, file-index enablement/roots and reset are " +
                "phone-only (owner UI) and refused for owner tokens; " +
                "file-index maximumFiles/extensions may be " +
                "owner-token authored. " +
                "patch fields: reset, enrolments[{domain,read,write}], " +
                "widgetConsents[{widgetAddress,kind,enabled}] (the " +
                "source hash is captured on the phone from the current " +
                "widget, never supplied), fileIndex{enabled,roots," +
                "maximumFiles,extensions}. " +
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
            DikcizDataSurface.TYPE_PROJECTION, "frecency_data_projection",
            "Read one narrow data projection: agenda (calendar " +
                "instances in the next hours, title/begin/end/allDay/" +
                "location only), contacts (display name, starred, " +
                "hasPhone only; never numbers or emails), frecency " +
                "(whole launchable pool ranked by frecency: label, " +
                "component, package, app category or null, " +
                "predictive-dock flag; hidden apps excluded, no " +
                "counts or scores), notifications (the policy-" +
                "filtered important projection, no action tokens), " +
                "device (battery/charging/storage/network), clock " +
                "(time, timezone, next alarm), muse (bridge/app " +
                "state, pending Muse notification count or null " +
                "when unknown, Frecency approvals pending; counts " +
                "and booleans only, never notification content) " +
                "or weather (current/" +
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
                "limit" to integer(
                    1, MAXIMUM_FRECENCY_PROJECTION_LIMIT,
                ).put(
                    "description",
                    "Item cap. kind=frecency may request up to " +
                        "512 (the whole launchable pool); every " +
                        "other kind is clamped to 50.",
                ),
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
            "frecency_file_index_status",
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
            "frecency_file_index_rebuild",
            "Rebuild the metadata-only file index from the enrolled " +
                "roots: bounded walk (maximumFiles, depth 12, visited " +
                "and time caps, truncation reported), symlinks never " +
                "followed, hidden entries skipped, the Frecency config " +
                "tree and protected private roots pruned on canonical " +
                "paths. Explicit command.fileIndexRebuild grant only; " +
                "no bundle includes rebuild. Search the result with " +
                "frecency_search_query collection=files (files.read.v2).",
            emptyMap(), readOnly = false,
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
            else -> Manifest.permission.READ_CONTACTS to
                Manifest.permission.WRITE_CONTACTS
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
                "projectionKinds",
                JSONArray(DikcizDataSurface.PROJECTION_KINDS),
            )
            // Scalar kept for compatibility; the map is the
            // per-kind truth (weather ahead of the base).
            .put(
                "projectionFieldsVersion",
                DikcizDataSurface.PROJECTION_FIELDS_VERSION,
            )
            .put(
                "projectionFieldsVersions",
                JSONObject(
                    DikcizDataSurface.fieldsVersions(),
                ),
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
            DikcizDataSurface.fieldsVersion(consent.kind)
    }

    internal fun resolveWidget(
        context: Context,
        widgetAddress: String,
    ): HtmlHomeWidget? {
        val configuration = runCatching {
            HomeConfigStore(context).loadOrCreate()
        }.getOrNull() ?: return null
        val target = configuration.widgetTarget(widgetAddress)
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
                    "owner tokens may author file-index " +
                    "limits only; open " +
                    DikcizSettingsPolicy.phoneOnlyPage(DikcizDataSurface.TYPE_UPDATE),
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
                        fieldsVersion =
                            DikcizDataSurface.fieldsVersion(kind),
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
        // Legacy sensorTriggers patch field (removed in 0.53):
        // accepted and ignored so old clients keep working.
        return next
    }

    /**
     * Best-effort automation-service reconfigure so root changes
     * register promptly. Starting an already-running service
     * re-runs its configure path; failure (background start
     * refusal) leaves the change pending until the next
     * configuration reload.
     */
    private fun requestAutomationReconfigure(context: Context) {
        if (!DikcizPowerMode.isOn(context)) return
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
        // Schema accepts up to the frecency pool cap; clamp
        // non-frecency kinds back to their prior bound here.
        val limit = effectiveProjectionLimit(
            kind, request.optInt("limit", 10),
        )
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
            "muse" -> muse(context, actor)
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
                DikcizDataSurface.fieldsVersion(kind),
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
        } catch (ignored: SecurityException) {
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
        } catch (ignored: SecurityException) {
            return unavailable("permission_required")
        }
        return JSONObject()
            .put("state", "available")
            .put("items", items)
    }

    /**
     * Adopt a fresh Frequent pool off-screen (home activity
     * onStop, 0.87.0) so the next return's first widget fetch
     * serves the new order immediately instead of swapping it
     * in under the owner's finger. Runs the full projection;
     * the result is discarded, the cache adoption is the point.
     */
    internal fun prewarmFrequentOrder(context: Context) {
        frecency(context, MAXIMUM_FRECENCY_PROJECTION_LIMIT)
    }

    private fun frecencyPoolJson(
        pool: DikcizFrequentPool,
        limit: Int,
    ): JSONObject {
        val ranked = pool.items
            .take(limit.coerceIn(0, MAXIMUM_FRECENCY_PROJECTION_LIMIT))
        // Ranked labels/components only: no counts, scores or
        // timing leave through the projection (design R2).
        return JSONObject()
            .put("state", "available")
            .put("usageAvailable", pool.usageAvailable)
            .put("total", pool.items.size)
            .put("truncated", ranked.size < pool.items.size)
            .put(
                "items",
                JSONArray(ranked.map { item ->
                    JSONObject()
                        .put("label", item.label)
                        .put("component", item.component)
                        .put("packageName", item.packageName)
                        .put(
                            "category",
                            item.category ?: JSONObject.NULL,
                        )
                        .put("dock", item.dock)
                }),
            )
    }

    private fun frecency(context: Context, limit: Int): JSONObject {
        val configuration = runCatching {
            HomeConfigStore(context).loadOrCreate()
        }.getOrNull()
            ?: return unavailable("configuration_unavailable")
        val frecency = configuration.frecency
        val catalogue = DikcizAppCatalogue.load(
            context.packageManager, context.packageName,
        )
        // Order stability (0.87.0): while Home is visible and
        // not idle, serve the frozen pool. A refetch after
        // return previously recomputed the ranking and swapped
        // Frequent icons ~1s in, under the owner's finger.
        // Blocked/uninstalled packages still drop out of the
        // frozen serve; adoption happens off-screen (prewarm),
        // at idle, or on first fill.
        DikcizFrequentOrderCache.frozenPool(
            homeVisible = DikcizRuntimeState.homeVisible,
            nowMilliseconds = SystemClock.elapsedRealtime(),
            visibleSinceMilliseconds =
                DikcizRuntimeState.homeVisibleSinceMilliseconds,
            lastTouchMilliseconds =
                DikcizRuntimeState.homeLastTouchMilliseconds,
            blockedPackages = frecency.hiddenPackages +
                frecency.excludedPackages,
            installedPackages = catalogue
                .map { it.component.packageName }.toSet(),
        )?.let { frozen ->
            return frecencyPoolJson(frozen, limit)
        }
        val applications = catalogue.filter {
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
        // Frequent selection (0.75.0): the whole launchable
        // pool in frecency rank (pins, then score), hidden/
        // excluded out. Predictive-dock packages stay in the
        // pool flagged `dock` instead of being dropped: the
        // widget hides them only in its unfiltered view, so
        // search/letter filtering can still find them.
        // `category` is the title of the first effective app
        // category containing the component (0.78.0:
        // first-class categories, implicit from enabled app
        // groups until materialised); ungrouped apps fall
        // back to the local suggester's best title (0.80.0)
        // so no giant Other bucket forms, and only truly
        // unknown apps stay null.
        // The dock flag is usage-derived (predictive-dock
        // membership) and is named in the consent text; no
        // counts, scores or timing leave.
        val dockPackages = DikcizDockRowState.predictivePackages
        // Keyed by package: group members may store the short
        // component form (pkg/.Main) while the catalogue
        // flattens long (pkg/pkg.Main).
        val categories = DikcizCategories.effective(configuration)
        val categoryByPackage = mutableMapOf<String, String>()
        for (category in categories) {
            for (component in category.components) {
                categoryByPackage.putIfAbsent(
                    component.substringBefore('/'), category.title,
                )
            }
        }
        // Ungrouped fallback (0.80.0): an app in no category
        // used to land in one giant Ungrouped/Other bucket
        // (68 apps), which made top-N categorization
        // meaningless. Run the same local suggester the
        // category_suggest tool exposes and use its best
        // existing-category or canonical-new-category title
        // as the projection category. Advisory only: config
        // membership is not written; truly unknown apps
        // stay null/Ungrouped.
        val ungroupedApps = applications.filter {
            it.packageName !in categoryByPackage
        }
        if (ungroupedApps.isNotEmpty()) {
            val byPackage = applications.associateBy { it.packageName }
            val suggestions = DikcizCategorySuggester.suggest(
                ungroupedApps,
                categories,
                // Basic signals only on this projection
                // path: no extraction and no graph.
                DikcizCategoryEvidenceSource(
                    classifier = DikcizCategoryClassifierV2(
                        DikcizCategoryModelAssets
                            .forCurrentThread(context),
                    ),
                    installed = applications,
                    blockedPackages = frecency.hiddenPackages +
                        frecency.dontLearnPackages,
                ),
                organization = configuration.categoryOrganization,
                drawerOrganization =
                    configuration.drawerOrganization,
            ) { category ->
                category.components.mapNotNull {
                    byPackage[it.substringBefore('/')]
                }
            }
            for (suggestion in suggestions) {
                val title = suggestion.categoryTitle
                    ?: suggestion.suggestedNewCategory
                if (title != null) {
                    categoryByPackage.putIfAbsent(
                        suggestion.packageName, title,
                    )
                }
            }
        }
        val pool = DikcizFrecencyScoring.rank(breakdowns)
            .filter { !it.hidden && !it.excluded }
            .distinctBy { it.packageName }
        // Adopt the whole pool (not just this request's
        // limit) through hysteresis against the displayed
        // order, then serve the requested slice (0.87.0).
        val adopted = DikcizFrequentOrderCache.adoptFresh(
            fresh = DikcizFrequentPool(
                items = pool
                    .take(MAXIMUM_FRECENCY_PROJECTION_LIMIT)
                    .map { breakdown ->
                        DikcizFrequentPoolItem(
                            label = breakdown.label.take(120),
                            component = breakdown.component,
                            packageName = breakdown.packageName,
                            category = categoryByPackage[
                                breakdown.packageName
                            ]?.take(60),
                            dock = breakdown.packageName in
                                dockPackages,
                        )
                    },
                usageAvailable = detailed.available,
            ),
            scores = pool.associate {
                it.packageName to it.score
            },
            margin = frecency.effectiveHysteresisMargin(),
            pinnedPackages = pool
                .filter { it.pinned || it.tempPinned }
                .map { it.packageName }.toSet(),
        )
        return frecencyPoolJson(adopted, limit)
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

    /**
     * Muse status projection (0.57.0): counts/booleans only.
     * Muse notification count is metadata under the same gates
     * as the notifications projection (privileged gate, listener,
     * per-app policy mode, hidden filter); when any gate cannot
     * report, the count is null (unknown), never zero. No title,
     * text, key or action token leaves through this kind.
     */
    private fun muse(
        context: Context,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizBridges.attach(context)
        val bridge = DikcizBridges.state()
        val launch = context.packageManager
            .getLaunchIntentForPackage(DikcizBridges.MUSE_PACKAGE)
        val installed = DikcizBridgeCommands.packageInfo(
            context, DikcizBridges.MUSE_PACKAGE,
        ) != null
        var notificationsPending: Int? = null
        DikcizPrivileged.attach(context)
        val gateOpen = runCatching {
            DikcizPrivileged.requireNotification(actor)
            true
        }.getOrDefault(false)
        if (gateOpen &&
            DikcizAutomationStatus.hasNotificationListenerAccess(context)
        ) {
            val all = DikcizNotificationListenerService
                .currentNotifications()
            if (all != null) {
                val hidden = DikcizHiddenApps.visibleTo(context, actor)
                notificationsPending = all.count { notification ->
                    notification.packageName ==
                        DikcizBridges.MUSE_PACKAGE &&
                        notification.packageName !in hidden &&
                        DikcizNotificationAccess.visible(
                            actor, notification,
                        )
                }
            }
        }
        val status = DikcizMuseIntegration.Status(
            bridgeEnabled = bridge.muse.enabled &&
                !DikcizBridges.isCorrupt(),
            installed = installed,
            launchable = launch != null,
            deepLinkConfigured =
                bridge.museDeepLinkTemplate != null,
            museNotificationsPending = notificationsPending,
            approvalsPending =
                DikcizPolicy.pendingConfirmationCount(),
        )
        return JSONObject()
            .put("state", status.state)
            .put("bridgeEnabled", status.bridgeEnabled)
            .put("installed", status.installed)
            .put("launchable", status.launchable)
            .put(
                "launchComponent",
                launch?.component?.flattenToString()
                    ?: JSONObject.NULL,
            )
            .put("deepLinkConfigured", status.deepLinkConfigured)
            .put(
                "museNotificationsPending",
                status.museNotificationsPending ?: JSONObject.NULL,
            )
            .put("approvalsPending", status.approvalsPending)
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

    // ---- file index status --------------------------------------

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

}


/**
 * Phone-UI patch construction (T8 review B1). The settings
 * dialog renders dataSurfaceGet output, whose fileIndex.roots
 * are status objects. Feeding those shapes back into
 * dataSurfaceUpdate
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
                        page.widgetAddress(widget)
                            .persistedValue to widget.title
                    }
            }

}
