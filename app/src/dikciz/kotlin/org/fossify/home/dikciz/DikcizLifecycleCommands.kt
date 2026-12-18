package org.fossify.home.dikciz

import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import android.os.Environment
import android.util.AtomicFile
import android.util.Base64
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/**
 * T10 lifecycle commands (design §12). Administration is owner-only
 * with phone-only material configuration; operational commands are
 * explicit-grant only (update check is network egress, NAS backup and
 * config sync move encrypted archives, token lifecycle administers
 * credentials). Nothing here downloads or installs an update, widens
 * a listener bind, or stores a credential in config: targets and
 * sources are owner-configured on the phone, secrets are
 * Keystore-wrapped in private state, and every archive is the
 * existing AES-256-GCM backup format (auth/ports/private state
 * excluded, restore preserves destination auth and activation
 * gating).
 */
internal object DikcizLifecycleCommands {
    private const val MAXIMUM_RESPONSE_BYTES = 256 * 1024
    private const val MAXIMUM_ARCHIVE_BYTES = 64 * 1024 * 1024
    private const val CONNECT_TIMEOUT_MILLISECONDS = 10_000
    private const val READ_TIMEOUT_MILLISECONDS = 30_000
    private const val ARCHIVE_READ_TIMEOUT_MILLISECONDS = 120_000

    private fun text(maximum: Int) =
        JSONObject().put("type", "string").put("maxLength", maximum)

    private fun integer(minimum: Int, maximum: Int) =
        JSONObject().put("type", "integer")
            .put("minimum", minimum).put("maximum", maximum)

    private fun bool() = JSONObject().put("type", "boolean")

    private fun obj(description: String) =
        JSONObject().put("type", "object").put("description", description)

    val DEFINITIONS: List<DikcizNativeCommands.Definition> = listOf(
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_GET, "dikciz_lifecycle_get",
            "Owner-only lifecycle administration read: update source, " +
                "backup target/schedule, heartbeat, watch packages, " +
                "token policy, sync record, dormant epoch and suspended " +
                "holders, with revision CAS value. Secrets are reported " +
                "as configured booleans only; no credential, passphrase " +
                "or wrapped value is returned. Explicit grants are inert.",
            emptyMap(),
        ),
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_UPDATE, "dikciz_lifecycle_update",
            "Owner-only lifecycle administration (sensitive admin; owner token allowed). updateSource, " +
                "backupTarget (folder under shared storage outside the " +
                "config tree, or https base URL with optional username/" +
                "password), backupPassphrase (Keystore-wrapped opt-in for " +
                "scheduled backups; empty string clears), backupSchedule, " +
                "heartbeat (https URL + token), watchPackages and tokenPolicy are admin; " +
                "reaffirmHolders and reset are phone-only enrolment acts. " +
                "Material configuration bumps the dormant epoch: " +
                "pre-existing scoped/script lifecycle holders suspend " +
                "until phone reaffirmation. expectedRevision CAS from " +
                "lifecycleGet. No credential is stored in config; " +
                "passwords/tokens/passphrases are Keystore-wrapped in " +
                "private state and never returned.",
            mapOf(
                "expectedRevision" to text(128),
                "updateSource" to obj(
                    "{kind: github|manifest|\"\", url, checkIntervalHours?}",
                ),
                "backupTarget" to obj(
                    "{kind: folder|https|\"\", folderPath?, baseUrl?, " +
                        "username?, password?}",
                ),
                "backupPassphrase" to text(1024),
                "backupSchedule" to obj(
                    "{enabled, intervalHours, retention}",
                ),
                "heartbeat" to obj(
                    "{enabled, url, token?, intervalMinutes}",
                ),
                "watchPackages" to JSONObject().put("type", "array")
                    .put("maxItems", DikcizLifecycle.MAXIMUM_WATCH_PACKAGES)
                    .put("uniqueItems", true)
                    .put("items", text(256)),
                "tokenPolicy" to obj(
                    "{expiryWarningDays, rotationAgeDays}",
                ),
                "reaffirmHolders" to JSONObject().put("type", "array")
                    .put("maxItems", DikcizLifecycle.MAXIMUM_REAFFIRMED)
                    .put("uniqueItems", true)
                    .put("items", text(160)),
                "reset" to bool(),
                "fieldClass" to text(16),
            ),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_STATUS, "dikciz_lifecycle_status",
            "Lifecycle health: listener state, watchdog last check/" +
                "restarts/degraded, config/journal state, update-check " +
                "record, backup schedule last/next run, sync relationship " +
                "summary and token expiry counts. Scoped callers see " +
                "configured booleans and states, never target paths, " +
                "URLs or credentials. Needs lifecycle.read or explicit grant.",
            emptyMap(),
        ),
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_UPDATE_CHECK, "dikciz_update_check",
            "Check the owner-configured release source (GitHub releases " +
                "API or JSON manifest, https, phone-configured) for a " +
                "newer Frecency version. Check only: never downloads or " +
                "installs. Returns current, latest, updateAvailable, " +
                "releaseUrl and apkSha256 when the source publishes one; " +
                "verify the digest before installing through the " +
                "existing apkInstall flow. Explicit grant only (network egress).",
            emptyMap(),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_PACKAGES_WATCH, "dikciz_packages_watch",
            "Watched sideloaded packages: installed state, versionName/" +
                "versionCode, baseline versionCode recorded when the " +
                "watch was set, and changedSinceBaseline. Play pending " +
                "updates have no general API and are not scraped; " +
                "packageChanged journal events fire on actual updates.",
            emptyMap(),
        ),
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_NAS_BACKUP_RUN, "dikciz_nas_backup_run",
            "Create an encrypted backup archive and write it to the " +
                "owner-configured NAS target (synced folder or https " +
                "PUT/WebDAV), verify by sha256 read-back, and apply " +
                "retention within the target folder and filename " +
                "pattern only. Uses the phone-opted-in Keystore-wrapped " +
                "passphrase, or a caller passphrase for this run. " +
                "dryRun validates configuration without writing. " +
                "Explicit grant only; target/credentials are phone-configured.",
            mapOf(
                "dryRun" to bool(),
                "passphrase" to text(1024),
            ),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_SYNC_STATUS, "dikciz_config_sync_status",
            "Config sync state: local archive revision (structural " +
                "configuration plus archived files/app installs), base " +
                "revision (last published/applied), remote manifest " +
                "revision/device when readable, and relationship " +
                "(in_sync, ahead, behind, diverged, unknown_base, " +
                "no_remote). No automatic merge exists; diverged is a " +
                "conflict to resolve by publishing or applying with force.",
            emptyMap(),
        ),
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_SYNC_PUBLISH, "dikciz_config_sync_publish",
            "Publish the current configuration as an encrypted sync " +
                "bundle plus versioned manifest to the owner-configured " +
                "target. Mandatory CAS: expectedLocalRevision and " +
                "expectedRemoteRevision (\"none\" when no remote manifest " +
                "exists) from configSyncStatus. Diverged remote state " +
                "refuses unless force=true from the owner. Bundle is " +
                "written before the manifest; retention prunes older " +
                "sync bundles only. Explicit grant only.",
            mapOf(
                "expectedLocalRevision" to text(128),
                "expectedRemoteRevision" to text(128),
                "passphrase" to text(1024),
                "force" to bool(),
            ),
            setOf("expectedLocalRevision", "expectedRemoteRevision"),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_SYNC_APPLY, "dikciz_config_sync_apply",
            "Apply the remote sync bundle: verify manifest sha256 and " +
                "staged archive revision, mandatory CAS on " +
                "expectedLocalRevision and expectedRemoteRevision, " +
                "confirm=true, then restore with rollback and undo " +
                "journal. Destination auth/ports/private state are " +
                "preserved; synced executable config arrives inactive " +
                "unless activateAutomation=true from the owner. " +
                "Diverged local state refuses unless force=true from " +
                "the owner. Explicit grant only.",
            mapOf(
                "expectedLocalRevision" to text(128),
                "expectedRemoteRevision" to text(128),
                "passphrase" to text(1024),
                "confirm" to bool(),
                "force" to bool(),
                "activateAutomation" to bool(),
                "allowWithoutUndo" to bool(),
            ),
            setOf(
                "expectedLocalRevision", "expectedRemoteRevision",
                "confirm",
            ),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_TOKEN_LIFECYCLE,
            "dikciz_token_lifecycle",
            "Token lifecycle completion. action=status lists visible " +
                "tokens (owner: all; scoped: self and descendants) with " +
                "expiry state, days to expiry, credential age, rotation " +
                "due, last used, lineage and dormant suspension. " +
                "action=pruneExpired revokes expired tokens the caller " +
                "may administer (optional ids subset) and reports " +
                "orphaned descendants, which become effectively " +
                "disabled rather than silently deleted. Rotation itself " +
                "stays remoteTokens rotate (secret shown once); expiry " +
                "is enforced at authentication. Explicit per-action grants only.",
            mapOf(
                "action" to text(16).put(
                    "enum",
                    JSONArray(listOf("status", "pruneExpired")),
                ),
                "ids" to JSONObject().put("type", "array")
                    .put("maxItems", 512).put("uniqueItems", true)
                    .put(
                        "items",
                        text(16).put("pattern", "^[a-f0-9]{16}$"),
                    ),
            ),
            setOf("action"),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizLifecycle.TYPE_LISTENER_HEAL, "dikciz_listener_heal",
            "Manually rebind both control listeners to the configured " +
                "address/ports (never widening the bind, auth interlock " +
                "unchanged) and return listener health. The watchdog " +
                "already heals automatically with bounded backoff and a " +
                "crash-loop degraded state; this is the explicit retry. " +
                "Explicit grant only.",
            emptyMap(),
            readOnly = false,
        ),
    )

    fun validate(type: String, request: JSONObject) {
        when (type) {
            DikcizLifecycle.TYPE_TOKEN_LIFECYCLE -> {
                val action = request.optString("action")
                if (action !in setOf("status", "pruneExpired")) {
                    DikcizNativeCommands.invalid(
                        "Unknown token lifecycle action",
                    )
                }
                if (action == "status" && request.has("ids")) {
                    DikcizNativeCommands.invalid(
                        "status does not accept ids",
                    )
                }
            }
            DikcizLifecycle.TYPE_UPDATE -> validateUpdate(request)
            DikcizLifecycle.TYPE_NAS_BACKUP_RUN,
            DikcizLifecycle.TYPE_SYNC_PUBLISH,
            DikcizLifecycle.TYPE_SYNC_APPLY,
            -> {
                if (request.has("passphrase")) {
                    val passphrase = request.getString("passphrase")
                    if (passphrase.length !in 12..1024) {
                        DikcizNativeCommands.invalid(
                            "Use a backup passphrase with 12 to 1024 characters",
                        )
                    }
                }
            }
        }
    }

    private fun validateUpdate(request: JSONObject) {
        val fields = setOf(
            "expectedRevision", "updateSource", "backupTarget",
            "backupPassphrase", "backupSchedule", "heartbeat",
            "watchPackages", "tokenPolicy", "reaffirmHolders", "reset",
            "fieldClass",
        )
        if (request.keys().asSequence().any {
                it !in fields && it !in setOf("type", "requestId")
            }
        ) {
            DikcizNativeCommands.invalid()
        }
        if (fields.none(request::has)) {
            DikcizNativeCommands.invalid("Provide a lifecycle update")
        }
        if (request.has("backupPassphrase")) {
            val passphrase = request.getString("backupPassphrase")
            if (passphrase.isNotEmpty() &&
                passphrase.length !in 12..1024
            ) {
                DikcizNativeCommands.invalid(
                    "Use a backup passphrase with 12 to 1024 characters, " +
                        "or empty to clear",
                )
            }
        }
    }

    fun execute(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizLifecycle.attach(context)
        val effective = actor?.effective
        return when (type) {
            DikcizLifecycle.TYPE_GET -> lifecycleGet(context)
            DikcizLifecycle.TYPE_UPDATE ->
                // Direct actor, not effective: phone-only rows must
                // not be satisfiable by a wrapper around owner UI.
                lifecycleUpdate(context, request, actor)
            DikcizLifecycle.TYPE_STATUS -> {
                DikcizLifecycle.requireNotDormant(actor)
                lifecycleStatus(context, effective)
            }
            DikcizLifecycle.TYPE_UPDATE_CHECK -> {
                DikcizLifecycle.requireNotCorrupt()
                DikcizLifecycle.requireNotDormant(actor)
                updateCheck(context)
            }
            DikcizLifecycle.TYPE_PACKAGES_WATCH -> {
                DikcizLifecycle.requireNotDormant(actor)
                packagesWatch(context)
            }
            DikcizLifecycle.TYPE_NAS_BACKUP_RUN -> {
                DikcizLifecycle.requireNotCorrupt()
                DikcizLifecycle.requireNotDormant(actor)
                nasBackupRun(
                    context,
                    dryRun = request.optBoolean("dryRun"),
                    callerPassphrase = request.optString("passphrase")
                        .takeIf { request.has("passphrase") },
                    scheduled = false,
                )
            }
            DikcizLifecycle.TYPE_SYNC_STATUS -> {
                DikcizLifecycle.requireNotDormant(actor)
                syncStatus(context, effective)
            }
            DikcizLifecycle.TYPE_SYNC_PUBLISH -> {
                DikcizLifecycle.requireNotCorrupt()
                DikcizLifecycle.requireNotDormant(actor)
                syncPublish(context, request, effective)
            }
            DikcizLifecycle.TYPE_SYNC_APPLY -> {
                DikcizLifecycle.requireNotCorrupt()
                DikcizLifecycle.requireNotDormant(actor)
                syncApply(context, request, actor)
            }
            DikcizLifecycle.TYPE_TOKEN_LIFECYCLE -> {
                DikcizLifecycle.requireNotDormant(actor)
                tokenLifecycle(context, request, effective)
            }
            DikcizLifecycle.TYPE_LISTENER_HEAL -> {
                DikcizLifecycle.requireNotDormant(actor)
                listenerHeal(effective)
            }
            else -> DikcizNativeCommands.failure(
                "unknown_command", "Unknown lifecycle command",
            )
        }
    }

    // ---- administration ----

    private fun lifecycleGet(context: Context): JSONObject {
        val state = DikcizLifecycle.state()
        return JSONObject()
            .put("revision", DikcizLifecycle.revision(state))
            .put("corrupt", DikcizLifecycle.isCorrupt())
            .put(
                "corruptReason",
                DikcizLifecycle.corruptReason() ?: JSONObject.NULL,
            )
            .put("deviceId", state.deviceId)
            .put(
                "updateSource",
                JSONObject()
                    .put("kind", state.updateSource.kind)
                    .put("url", state.updateSource.url)
                    .put(
                        "checkIntervalHours",
                        state.updateSource.checkIntervalHours,
                    )
                    .put("configured", state.updateSource.configured),
            )
            .put(
                "backupTarget",
                JSONObject()
                    .put("kind", state.backupTarget.kind)
                    .put("folderPath", state.backupTarget.folderPath)
                    .put("baseUrl", state.backupTarget.baseUrl)
                    .put("username", state.backupTarget.username)
                    .put(
                        "passwordConfigured",
                        state.backupTarget.wrappedPassword.isNotEmpty(),
                    )
                    .put("configured", state.backupTarget.configured),
            )
            .put(
                "backupSchedule",
                scheduleJson(state.backupSchedule),
            )
            .put("passphraseConfigured", state.passphraseConfigured)
            .put(
                "heartbeat",
                JSONObject()
                    .put("enabled", state.heartbeat.enabled)
                    .put("url", state.heartbeat.url)
                    .put(
                        "tokenConfigured",
                        state.heartbeat.wrappedToken.isNotEmpty(),
                    )
                    .put(
                        "intervalMinutes",
                        state.heartbeat.intervalMinutes,
                    )
                    .put("lastSentAt", state.heartbeat.lastSentAt)
                    .put("lastState", state.heartbeat.lastState)
                    .put("lastError", state.heartbeat.lastError),
            )
            .put("watchPackages", JSONArray(state.watchPackages))
            .put(
                "tokenPolicy",
                JSONObject()
                    .put(
                        "expiryWarningDays",
                        state.tokenPolicy.expiryWarningDays,
                    )
                    .put(
                        "rotationAgeDays",
                        state.tokenPolicy.rotationAgeDays,
                    ),
            )
            .put("epoch", state.epoch)
            .put(
                "reaffirmedHolders",
                JSONArray(state.reaffirmedHolders.sorted()),
            )
            .put(
                "suspendedHolders",
                JSONArray(DikcizLifecycle.suspendedHolders(context)),
            )
            .put("health", DikcizLifecycleHealth.document(owner = true))
            .put("sync", syncRecordJson(state.sync))
            .put("updateCheck", updateCheckJson(state.updateCheck))
    }

    private fun scheduleJson(
        schedule: DikcizLifecycle.BackupSchedule,
    ): JSONObject = JSONObject()
        .put("enabled", schedule.enabled)
        .put("intervalHours", schedule.intervalHours)
        .put("retention", schedule.retention)
        .put("nextRunAt", schedule.nextRunAt)
        .put("lastRunAt", schedule.lastRunAt)
        .put("lastState", schedule.lastState)
        .put("lastError", schedule.lastError)
        .put("lastSha256", schedule.lastSha256)
        .put("lastBytes", schedule.lastBytes)

    private fun syncRecordJson(
        sync: DikcizLifecycle.SyncRecord,
    ): JSONObject = JSONObject()
        .put("baseRevision", sync.baseRevision)
        .put("lastPublishedAt", sync.lastPublishedAt)
        .put("lastAppliedAt", sync.lastAppliedAt)
        .put("lastRemoteRevision", sync.lastRemoteRevision)
        .put("lastRemoteDeviceId", sync.lastRemoteDeviceId)
        .put("lastState", sync.lastState)
        .put("lastError", sync.lastError)

    private fun updateCheckJson(
        record: DikcizLifecycle.UpdateCheckRecord,
    ): JSONObject = JSONObject()
        .put("checkedAt", record.checkedAt)
        .put("currentVersion", record.currentVersion)
        .put("latestVersion", record.latestVersion)
        .put("updateAvailable", record.updateAvailable)
        .put("releaseUrl", record.releaseUrl)
        .put("apkSha256", record.apkSha256)
        .put("state", record.state)
        .put("error", record.error)

    private fun lifecycleUpdate(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        // Destinations/passphrase/schedule/heartbeat are sensitive
        // admin (owner token, CAS, audit); reaffirmation and reset
        // stay phone-only. Handler re-derives the class because
        // direct execute bypasses dispatch.
        val derived = DikcizSettingsPolicy.classify(
            DikcizLifecycle.TYPE_UPDATE, request,
        )
        if (derived == DikcizSettingsPolicy.FieldClass.Unknown) {
            DikcizNativeCommands.invalid("patch has unknown fields")
        }
        DikcizSettingsPolicy.fieldClassClaimError(
            DikcizLifecycle.TYPE_UPDATE, request, derived,
        )?.let { DikcizNativeCommands.invalid(it) }
        if (actor?.effective?.isOwner != true) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "lifecycle administration is owner-only",
            )
        }
        val phone = actor?.kind == DikcizActorKind.OwnerUi
        if (!phone &&
            derived == DikcizSettingsPolicy.FieldClass.Enrolment
        ) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Lifecycle dormant-holder reaffirmation and reset are " +
                    "phone-only; configure it in Lifecycle settings",
            )
        }
        if (request.optBoolean("reset")) {
            DikcizLifecycle.reset()
            return lifecycleGet(context)
        }
        DikcizLifecycle.requireNotCorrupt()
        val expectedRevision = if (request.has("expectedRevision")) {
            request.getString("expectedRevision")
        } else {
            null
        }
        var material = false
        val next = DikcizLifecycle.update(expectedRevision) { current ->
            var state = current
            if (state.deviceId.isEmpty()) {
                state = state.copy(
                    deviceId = java.util.UUID.randomUUID().toString(),
                )
            }
            request.optJSONObject("updateSource")?.let { patch ->
                requirePatchKeys(
                    patch,
                    setOf("kind", "url", "checkIntervalHours"),
                    "updateSource",
                )
                val kind = patch.optString("kind")
                if (kind !in setOf(
                        "",
                        DikcizLifecycle.SOURCE_GITHUB,
                        DikcizLifecycle.SOURCE_MANIFEST,
                    )
                ) {
                    invalid("updateSource.kind must be github, manifest or empty")
                }
                val url = patch.optString("url")
                if (kind.isEmpty() != url.isEmpty()) {
                    invalid("updateSource kind and url go together")
                }
                if (url.isNotEmpty()) httpsUrl(url, "updateSource.url")
                val interval = patchInt(
                    patch, "checkIntervalHours", 0,
                    DikcizLifecycle.MAXIMUM_INTERVAL_HOURS,
                    state.updateSource.checkIntervalHours,
                )
                val source = DikcizLifecycle.UpdateSource(
                    kind, url, interval,
                )
                if (source != state.updateSource) material = true
                state = state.copy(updateSource = source)
            }
            request.optJSONObject("backupTarget")?.let { patch ->
                requirePatchKeys(
                    patch,
                    setOf(
                        "kind", "folderPath", "baseUrl", "username",
                        "password",
                    ),
                    "backupTarget",
                )
                val kind = patch.optString("kind")
                if (kind !in setOf(
                        "",
                        DikcizLifecycle.TARGET_FOLDER,
                        DikcizLifecycle.TARGET_HTTPS,
                    )
                ) {
                    invalid("backupTarget.kind must be folder, https or empty")
                }
                var folderPath = ""
                var baseUrl = ""
                var username = ""
                var wrappedPassword = ""
                when (kind) {
                    DikcizLifecycle.TARGET_FOLDER -> {
                        folderPath = folderTargetPath(
                            context, patch.optString("folderPath"),
                        )
                    }
                    DikcizLifecycle.TARGET_HTTPS -> {
                        baseUrl = patch.optString("baseUrl")
                            .trimEnd('/')
                        httpsUrl(baseUrl, "backupTarget.baseUrl")
                        username = patch.optString("username")
                        if (username.length > 256 ||
                            username.any(Char::isISOControl)
                        ) {
                            invalid("backupTarget.username is invalid")
                        }
                        wrappedPassword = when {
                            patch.has("password") -> {
                                val password =
                                    patch.getString("password")
                                if (password.isEmpty()) {
                                    ""
                                } else {
                                    if (password.length > 1024) {
                                        invalid("password is too long")
                                    }
                                    wrap(password)
                                }
                            }
                            state.backupTarget.kind ==
                                DikcizLifecycle.TARGET_HTTPS &&
                                state.backupTarget.baseUrl == baseUrl &&
                                state.backupTarget.username == username ->
                                state.backupTarget.wrappedPassword
                            else -> ""
                        }
                    }
                }
                val target = DikcizLifecycle.BackupTarget(
                    kind, folderPath, baseUrl, username, wrappedPassword,
                )
                if (target != state.backupTarget) material = true
                state = state.copy(backupTarget = target)
            }
            if (request.has("backupPassphrase")) {
                val passphrase = request.getString("backupPassphrase")
                val wrapped = if (passphrase.isEmpty()) {
                    ""
                } else {
                    wrap(passphrase)
                }
                if (wrapped != state.wrappedPassphrase) material = true
                state = state.copy(wrappedPassphrase = wrapped)
            }
            request.optJSONObject("backupSchedule")?.let { patch ->
                requirePatchKeys(
                    patch,
                    setOf("enabled", "intervalHours", "retention"),
                    "backupSchedule",
                )
                val enabled = patchBoolean(
                    patch, "enabled", state.backupSchedule.enabled,
                )
                val interval = patchInt(
                    patch, "intervalHours",
                    DikcizLifecycle.MINIMUM_INTERVAL_HOURS,
                    DikcizLifecycle.MAXIMUM_INTERVAL_HOURS,
                    state.backupSchedule.intervalHours,
                )
                val retention = patchInt(
                    patch, "retention", 1,
                    DikcizLifecycle.MAXIMUM_RETENTION,
                    state.backupSchedule.retention,
                )
                val now = System.currentTimeMillis()
                state = state.copy(
                    backupSchedule = state.backupSchedule.copy(
                        enabled = enabled,
                        intervalHours = interval,
                        retention = retention,
                        nextRunAt = if (enabled) {
                            now + interval * 3_600_000L
                        } else {
                            0
                        },
                    ),
                )
            }
            request.optJSONObject("heartbeat")?.let { patch ->
                requirePatchKeys(
                    patch,
                    setOf(
                        "enabled", "url", "token", "intervalMinutes",
                    ),
                    "heartbeat",
                )
                val url = patch.optString("url")
                if (url.isNotEmpty()) httpsUrl(url, "heartbeat.url")
                val enabled = patchBoolean(
                    patch, "enabled", state.heartbeat.enabled,
                )
                if (enabled && url.isEmpty()) {
                    invalid("heartbeat needs a url to enable")
                }
                val wrappedToken = when {
                    patch.has("token") -> {
                        val token = patch.getString("token")
                        if (token.isEmpty()) {
                            ""
                        } else {
                            if (token.length > 1024) {
                                invalid("heartbeat token is too long")
                            }
                            wrap(token)
                        }
                    }
                    state.heartbeat.url == url ->
                        state.heartbeat.wrappedToken
                    else -> ""
                }
                val heartbeat = state.heartbeat.copy(
                    enabled = enabled,
                    url = url,
                    wrappedToken = wrappedToken,
                    intervalMinutes = patchInt(
                        patch, "intervalMinutes", 5, 24 * 60,
                        state.heartbeat.intervalMinutes,
                    ),
                )
                if (heartbeat.copy(
                        lastSentAt = 0, lastState = "", lastError = "",
                    ) != state.heartbeat.copy(
                        lastSentAt = 0, lastState = "", lastError = "",
                    )
                ) {
                    material = true
                }
                state = state.copy(heartbeat = heartbeat)
            }
            request.optJSONArray("watchPackages")?.let { array ->
                val packages = (0 until array.length()).map { index ->
                    array.opt(index) as? String
                        ?: invalid("watchPackages must be strings")
                }
                packages.forEach {
                    try {
                        DikcizLifecycle.validatePackageName(it)
                    } catch (exception: IllegalArgumentException) {
                        invalid(exception.message ?: "invalid package")
                    }
                }
                if (packages.distinct().size != packages.size) {
                    invalid("watchPackages must be unique")
                }
                val baselines = packages.associateWith { name ->
                    installedVersionCode(context, name) ?: -1L
                }
                state = state.copy(
                    watchPackages = packages,
                    watchBaselines = baselines,
                )
            }
            request.optJSONObject("tokenPolicy")?.let { patch ->
                requirePatchKeys(
                    patch,
                    setOf("expiryWarningDays", "rotationAgeDays"),
                    "tokenPolicy",
                )
                state = state.copy(
                    tokenPolicy = DikcizLifecycle.TokenPolicy(
                        expiryWarningDays = patchInt(
                            patch, "expiryWarningDays", 0, 365,
                            state.tokenPolicy.expiryWarningDays,
                        ),
                        rotationAgeDays = patchInt(
                            patch, "rotationAgeDays", 0, 3650,
                            state.tokenPolicy.rotationAgeDays,
                        ),
                    ),
                )
            }
            request.optJSONArray("reaffirmHolders")?.let { array ->
                val holders = (0 until array.length()).map { index ->
                    array.opt(index) as? String
                        ?: invalid("reaffirmHolders must be strings")
                }
                holders.forEach {
                    if (!DikcizBridgeCommands.isHolderId(it)) {
                        invalid("invalid holder id: $it")
                    }
                }
                // The cap is cumulative, not per request: the
                // schema bounds one array, but repeated patches
                // union into the persisted set, and parse()
                // rejects a set over the cap on reload. A
                // material change in the same patch replaces the
                // set with just these holders (below), so only
                // the non-material union is capped here.
                val merged = cumulativeReaffirmed(
                    if (material) {
                        emptySet()
                    } else {
                        state.reaffirmedHolders
                    },
                    holders,
                ) ?: invalid(
                    "reaffirmed holder limit reached " +
                        "(${DikcizLifecycle.MAXIMUM_REAFFIRMED}); " +
                        "materially reconfiguring lifecycle " +
                        "clears older reaffirmations",
                )
                state = state.copy(reaffirmedHolders = merged)
            }
            if (material) {
                // Reaffirmations in the same patch name holders for
                // the new epoch; keep them, clear only older ones.
                val fresh = request.optJSONArray("reaffirmHolders")
                    ?.let { array ->
                        (0 until array.length())
                            .map { array.getString(it) }.toSet()
                    }.orEmpty()
                state = DikcizLifecycle.materialChange(state)
                    .copy(reaffirmedHolders = fresh)
            }
            DikcizLifecycle.validateState(state)
            state
        }
        return lifecycleGet(context)
            .put("revision", DikcizLifecycle.revision(next))
    }

    // ---- status / watch ----

    private fun lifecycleStatus(
        context: Context,
        actor: DikcizActor?,
    ): JSONObject {
        val owner = actor?.isOwner == true
        val state = DikcizLifecycle.state()
        // Token counts only for token/owner-UI callers: a script
        // actor has no access object and must not read as owner.
        val tokens = if (
            actor?.access != null ||
            actor?.kind == DikcizActorKind.OwnerUi
        ) {
            runCatching {
                auth(context).tokenLifecycleSnapshot(actor?.access)
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val now = System.currentTimeMillis()
        val tokenCounts = JSONObject()
            .put("visible", tokens.size)
            .put(
                "expired",
                tokens.count {
                    it.optLong("expiresAt") in 1..now
                },
            )
            .put(
                "expiringSoon",
                tokens.count { token ->
                    val expires = token.optLong("expiresAt")
                    expires > now && expires - now <=
                        state.tokenPolicy.expiryWarningDays *
                        86_400_000L
                },
            )
            .put(
                "lineageMissing",
                tokens.count { it.optBoolean("lineageMissing") },
            )
        val result = JSONObject()
            .put("corrupt", DikcizLifecycle.isCorrupt())
            .put("health", DikcizLifecycleHealth.document(owner))
            .put(
                "updateSourceConfigured",
                state.updateSource.configured,
            )
            .put("updateCheck", updateCheckJson(state.updateCheck))
            .put(
                "backupTargetConfigured",
                state.backupTarget.configured,
            )
            .put("passphraseConfigured", state.passphraseConfigured)
            .put(
                "backupSchedule",
                JSONObject()
                    .put("enabled", state.backupSchedule.enabled)
                    .put(
                        "intervalHours",
                        state.backupSchedule.intervalHours,
                    )
                    .put("nextRunAt", state.backupSchedule.nextRunAt)
                    .put("lastRunAt", state.backupSchedule.lastRunAt)
                    .put("lastState", state.backupSchedule.lastState)
                    .put("lastError", state.backupSchedule.lastError),
            )
            .put(
                "heartbeat",
                JSONObject()
                    .put("enabled", state.heartbeat.enabled)
                    .put("configured", state.heartbeat.configured)
                    .put("lastSentAt", state.heartbeat.lastSentAt)
                    .put("lastState", state.heartbeat.lastState),
            )
            .put("watchPackageCount", state.watchPackages.size)
            .put("sync", syncRecordJson(state.sync))
            .put("tokens", tokenCounts)
            .put("epoch", state.epoch)
        if (owner) {
            result.put("deviceId", state.deviceId)
                .put(
                    "suspendedHolders",
                    JSONArray(
                        DikcizLifecycle.suspendedHolders(context),
                    ),
                )
        }
        return result
    }

    private fun packagesWatch(context: Context): JSONObject {
        val state = DikcizLifecycle.state()
        val items = JSONArray()
        for (name in state.watchPackages) {
            val info = runCatching {
                context.packageManager.getPackageInfo(name, 0)
            }.getOrNull()
            val baseline = state.watchBaselines[name] ?: -1L
            items.put(
                JSONObject()
                    .put("package", name)
                    .put("installed", info != null)
                    .put(
                        "versionName",
                        info?.versionName ?: JSONObject.NULL,
                    )
                    .put(
                        "versionCode",
                        info?.versionCodeLong() ?: JSONObject.NULL,
                    )
                    .put("baselineVersionCode", baseline)
                    .put(
                        "changedSinceBaseline",
                        info != null && baseline >= 0 &&
                            info.versionCodeLong() != baseline,
                    )
                    .put(
                        "pendingUpdateKnown",
                        false,
                    )
                    .put(
                        "pendingUpdateNote",
                        "Play pending updates have no general API; " +
                            "packageChanged journal events report " +
                            "actual updates",
                    ),
            )
        }
        return JSONObject().put("items", items)
            .put("total", state.watchPackages.size)
    }

    private fun installedVersionCode(
        context: Context,
        name: String,
    ): Long? = runCatching {
        context.packageManager.getPackageInfo(name, 0).versionCodeLong()
    }.getOrNull()

    // longVersionCode is API 28; minSdk is 26.
    @Suppress("DEPRECATION")
    private fun PackageInfo.versionCodeLong(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            longVersionCode
        } else {
            versionCode.toLong()
        }

    // ---- update check ----

    fun updateCheck(context: Context): JSONObject {
        val state = DikcizLifecycle.state()
        val source = state.updateSource
        if (!source.configured) {
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_NOT_CONFIGURED,
                "No update source is configured; the owner sets one " +
                    "on the phone in Lifecycle settings",
            )
        }
        val current = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val currentVersion = current?.versionName ?: ""
        val currentCode = current?.versionCodeLong() ?: 0
        val now = System.currentTimeMillis()
        return try {
            val body = httpsGet(
                source.url,
                accept = "application/json",
                maximumBytes = MAXIMUM_RESPONSE_BYTES,
            )
            val document = JSONObject(body.toString(Charsets.UTF_8))
            val release = when (source.kind) {
                DikcizLifecycle.SOURCE_GITHUB ->
                    DikcizLifecycle.parseGithubRelease(document)
                else -> DikcizLifecycle.parseManifest(document)
            }
            val available = when {
                release.latestVersionCode > 0 && currentCode > 0 ->
                    release.latestVersionCode > currentCode
                else -> DikcizLifecycle.compareVersions(
                    release.latestVersion, currentVersion,
                ) > 0
            }
            val record = DikcizLifecycle.UpdateCheckRecord(
                checkedAt = now,
                currentVersion = currentVersion,
                latestVersion = release.latestVersion,
                updateAvailable = available,
                releaseUrl = release.releaseUrl,
                apkSha256 = release.apkSha256,
                state = if (available) "update_available" else "current",
            )
            DikcizLifecycle.record { it.copy(updateCheck = record) }
            updateCheckJson(record)
                .put("currentVersionCode", currentCode)
                .put("latestVersionCode", release.latestVersionCode)
                .put("apkUrl", release.apkUrl)
                .put(
                    "installNote",
                    "Check only: nothing was downloaded or installed. " +
                        "Download the APK, verify apkSha256 when " +
                        "present, then install through apkInstall " +
                        "with Android confirmation.",
                )
        } catch (exception: Exception) {
            if (exception is DikcizAutomationRequestException) {
                throw exception
            }
            val record = state.updateCheck.copy(
                checkedAt = now,
                currentVersion = currentVersion,
                state = "failed",
                error = exception.javaClass.simpleName,
            )
            DikcizLifecycle.record { it.copy(updateCheck = record) }
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_EGRESS,
                "Update check failed (${exception.javaClass.simpleName}); " +
                    "the configured source was not changed",
            )
        }
    }

    // ---- NAS backup ----

    fun nasBackupRun(
        context: Context,
        dryRun: Boolean,
        callerPassphrase: String?,
        scheduled: Boolean,
    ): JSONObject {
        val state = DikcizLifecycle.state()
        val target = state.backupTarget
        if (!target.configured) {
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_NOT_CONFIGURED,
                "No backup target is configured; the owner sets one " +
                    "on the phone in Lifecycle settings",
            )
        }
        val passphrase = resolvePassphrase(state, callerPassphrase)
        if (dryRun) {
            val reachable = when (target.kind) {
                DikcizLifecycle.TARGET_FOLDER -> {
                    val directory = folderDirectory(context, target)
                    directory.isDirectory || directory.mkdirs()
                }
                else -> true
            }
            return JSONObject()
                .put("state", "dry_run")
                .put("targetKind", target.kind)
                .put("targetReachable", reachable)
                .put("passphraseConfigured", passphrase != null)
                .put(
                    "retention",
                    state.backupSchedule.retention,
                )
        }
        if (passphrase == null) {
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_NOT_CONFIGURED,
                "No backup passphrase is available; opt in on the " +
                    "phone or supply a passphrase for this run",
            )
        }
        val startedAt = System.currentTimeMillis()
        return try {
            val (bytes, revision) = passphrase.toCharArray().let {
                try {
                    DikcizBackups.createArchiveBytes(context, it)
                } finally {
                    it.fill('\u0000')
                }
            }
            val sha = DikcizLifecycle.sha256Hex(bytes)
            val name = bundleName(
                DikcizLifecycle.BACKUP_PREFIX,
                DikcizLifecycle.ensureDeviceId(),
                startedAt,
                sha,
            )
            writeTarget(context, target, name, bytes)
            val verified = verifyTarget(context, target, name, sha)
            val deleted = applyRetention(
                context, target,
                DikcizLifecycle.BACKUP_PREFIX,
                state.backupSchedule.retention,
                keep = setOf(name),
            )
            val runState = if (verified) {
                "verified"
            } else {
                "uploaded_unverified"
            }
            DikcizLifecycle.record { current ->
                current.copy(
                    backupSchedule = current.backupSchedule.copy(
                        lastRunAt = startedAt,
                        lastState = runState,
                        lastError = "",
                        lastSha256 = sha,
                        lastBytes = bytes.size.toLong(),
                        nextRunAt = if (
                            current.backupSchedule.enabled
                        ) {
                            startedAt +
                                current.backupSchedule.intervalHours *
                                3_600_000L
                        } else {
                            current.backupSchedule.nextRunAt
                        },
                    ),
                )
            }
            JSONObject()
                .put("state", runState)
                .put("scheduled", scheduled)
                .put("name", name)
                .put("bytes", bytes.size)
                .put("sha256", sha)
                .put("configurationRevision", revision)
                .put("verified", verified)
                .put("retentionDeleted", JSONArray(deleted))
                .put("encrypted", true)
                .put(
                    "message",
                    "Remote credentials, listener settings and " +
                        "private lifecycle state are excluded.",
                )
        } catch (exception: Exception) {
            DikcizLifecycle.record { current ->
                current.copy(
                    backupSchedule = current.backupSchedule.copy(
                        lastRunAt = startedAt,
                        lastState = "failed",
                        lastError = exception.javaClass.simpleName,
                        nextRunAt = if (
                            current.backupSchedule.enabled
                        ) {
                            startedAt +
                                current.backupSchedule.intervalHours *
                                3_600_000L
                        } else {
                            current.backupSchedule.nextRunAt
                        },
                    ),
                )
            }
            if (exception is DikcizAutomationRequestException) {
                throw exception
            }
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_EGRESS,
                "NAS backup failed (${exception.javaClass.simpleName})",
            )
        }
    }

    private fun resolvePassphrase(
        state: DikcizLifecycle.State,
        callerPassphrase: String?,
    ): String? {
        if (callerPassphrase != null) return callerPassphrase
        if (state.wrappedPassphrase.isEmpty()) return null
        return try {
            DikcizLifecycle.unwrapSecret(state.wrappedPassphrase)
        } catch (_: Exception) {
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_NOT_CONFIGURED,
                "Stored backup passphrase cannot be unwrapped " +
                    "(Keystore key unavailable); re-enter it on the phone",
            )
        }
    }

    private fun bundleName(
        prefix: String,
        deviceId: String,
        at: Long,
        sha: String,
    ): String {
        val stamp = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(at))
        return prefix + deviceId.take(8) + "-" + stamp + "-" +
            sha.take(8) + DikcizLifecycle.BUNDLE_SUFFIX
    }

    // ---- config sync ----

    private fun syncStatus(
        context: Context,
        actor: DikcizActor?,
    ): JSONObject {
        val state = DikcizLifecycle.state()
        val localRevision = localRevision(context)
        val remote = readRemoteManifest(context, state)?.manifest
        val relationship = DikcizLifecycle.syncRelationship(
            localRevision,
            state.sync.baseRevision,
            remote?.optString("revision") ?: "",
        )
        val result = JSONObject()
            .put("localRevision", localRevision)
            .put("baseRevision", state.sync.baseRevision)
            .put("relationship", relationship)
            .put("targetConfigured", state.backupTarget.configured)
            .put("sync", syncRecordJson(state.sync))
            .put(
                "remote",
                remote?.let { manifestSummary(it) }
                    ?: JSONObject.NULL,
            )
        if (actor?.isOwner == true) {
            result.put(
                "deviceId",
                DikcizLifecycle.ensureDeviceId(),
            )
        }
        return result
    }

    private fun manifestSummary(manifest: JSONObject): JSONObject =
        JSONObject()
            .put("version", manifest.optInt("version"))
            .put("deviceId", manifest.optString("deviceId"))
            .put("revision", manifest.optString("revision"))
            .put("parentRevision", manifest.optString("parentRevision"))
            .put("createdAt", manifest.optLong("createdAt"))
            .put("bundleName", manifest.optString("bundleName"))
            .put("bundleSha256", manifest.optString("bundleSha256"))
            .put("bundleBytes", manifest.optLong("bundleBytes"))

    private fun localRevision(context: Context): String =
        DikcizBackups.currentArchiveRevision(context)

    /** Remote manifest plus its transport validator, when any. */
    private data class RemoteManifest(
        val manifest: JSONObject,
        val etag: String?,
    )

    private fun readRemoteManifest(
        context: Context,
        state: DikcizLifecycle.State,
    ): RemoteManifest? {
        if (!state.backupTarget.configured) return null
        val read = readTargetWithEtag(
            context, state.backupTarget,
            DikcizLifecycle.SYNC_MANIFEST_NAME,
            MAXIMUM_RESPONSE_BYTES,
            missingOk = true,
        ) ?: return null
        val manifest = try {
            JSONObject(read.first.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_SYNC_CONFLICT,
                "Remote sync manifest is unreadable; refusing to " +
                    "guess remote state",
            )
        }
        validateManifest(manifest)
        return RemoteManifest(manifest, read.second)
    }

    /**
     * Cumulative reaffirmation merge, pure for tests: the union
     * of the persisted set and one patch's holders, or null when
     * the union would exceed the persisted cap parse() enforces
     * on reload. Re-reaffirming an existing holder never counts
     * twice.
     */
    internal fun cumulativeReaffirmed(
        existing: Set<String>,
        holders: List<String>,
    ): Set<String>? {
        val merged = existing + holders
        return merged.takeIf {
            it.size <= DikcizLifecycle.MAXIMUM_REAFFIRMED
        }
    }

    /**
     * Conditional-write headers for the manifest PUT, pure for
     * tests: If-Match with the validator from the recheck read,
     * or If-None-Match * when no manifest existed. Only a strong
     * ETag can ride If-Match: a weak validator (W/"...") never
     * satisfies If-Match's strong comparison, so sending one
     * would 412 every publish against such a server, and
     * stripping the W/ would forge a strong validator the server
     * never issued. A weak, malformed or absent ETag therefore
     * falls back to no header; the recheck plus post-write
     * verification still bound the race there, and a folder
     * target has no conditional primitive at all.
     */
    internal fun conditionalManifestHeaders(
        expectedRemoteRevision: String,
        etag: String?,
    ): Map<String, String> = when {
        expectedRemoteRevision.isEmpty() ->
            mapOf("If-None-Match" to "*")
        isStrongEtag(etag) -> mapOf("If-Match" to etag!!)
        else -> emptyMap()
    }

    /** Strong entity-tag: quoted, bounded, no controls, not W/. */
    internal fun isStrongEtag(etag: String?): Boolean =
        etag != null && etag.length in 2..512 &&
            etag.first() == '"' && etag.last() == '"' &&
            etag.none { it.isISOControl() || it == '\u007f' }

    /**
     * A conditional manifest write must never follow a redirect:
     * the validator names the resource first addressed, so
     * stripping If-Match/If-None-Match and replaying the PUT
     * against the redirect target (the old behaviour) silently
     * turned the CAS write unconditional. Refuse instead; the
     * owner points the target at the final URL. Pure for tests.
     */
    internal fun redirectRefusedForConditional(
        headers: Map<String, String>,
    ): Boolean = headers.keys.any {
        it.equals("If-Match", ignoreCase = true) ||
            it.equals("If-None-Match", ignoreCase = true)
    }

    /**
     * Remote CAS recheck decision, pure for tests: the manifest
     * observed at recheck time must still be the revision the
     * caller based its CAS on.
     */
    internal fun remoteCasSatisfied(
        expectedRemoteRevision: String,
        currentRemoteRevision: String,
    ): Boolean = expectedRemoteRevision == currentRemoteRevision

    /**
     * Publish head verdict, pure for tests, applied after the
     * manifest write, again on the head re-read immediately
     * before retention, and again after retention: "head" (our
     * revision is head), "superseded" (a newer publish built on
     * ours in order), "lost" (an unrelated head won the race),
     * or "bundle_missing" (the head manifest names a bundle
     * retention deleted or that is otherwise absent — never
     * report success over a dangling head).
     */
    internal fun syncHeadVerdict(
        localRevision: String,
        headRevision: String,
        headParentRevision: String,
        headBundleName: String,
        deleted: Set<String>,
        headBundlePresent: Boolean?,
    ): String = when {
        headRevision.isEmpty() -> "lost"
        headBundleName in deleted || headBundlePresent == false ->
            "bundle_missing"
        headRevision == localRevision -> "head"
        headParentRevision == localRevision -> "superseded"
        else -> "lost"
    }

    /**
     * Retention deletion loop, pure-seamed for tests: before
     * each delete, [currentHeadBundle] is consulted again and a
     * candidate that has become the current head bundle since
     * the listing is skipped. Retention ordering is by embedded
     * timestamp, so a concurrent publisher whose clock is behind
     * can land a head bundle that sorts as prunable; the keep
     * set frozen at listing time would delete the live head.
     * If the head cannot be read (an https GET failure, a
     * manifest that stopped validating), pruning stops instead
     * of deleting blind; the caller's final head verification
     * decides whether the publish stands. This narrows the
     * race, it does not close it: the head can still move
     * between the re-check and the delete.
     */
    internal fun executeRetention(
        deletions: List<String>,
        currentHeadBundle: (() -> String?)?,
        delete: (String) -> Boolean,
    ): List<String> {
        val deleted = mutableListOf<String>()
        for (name in deletions) {
            val headBundle = try {
                currentHeadBundle?.invoke()
            } catch (_: Exception) {
                break
            }
            if (name == headBundle) continue
            if (delete(name)) deleted += name
        }
        return deleted
    }

    /**
     * Parent revision for a publish manifest, pure for tests:
     * the remote head being replaced, or the recorded base when
     * no remote exists — but only in the exact sha256 revision
     * shape manifest validation requires. A legacy or otherwise
     * non-sha256 base recorded in private state must not be
     * written into the manifest: every reader (this device
     * included) would then refuse the head it just published.
     * Such a publish records an empty parent instead.
     */
    internal fun parentRevisionForPublish(
        remoteRevision: String,
        baseRevision: String,
    ): String {
        val candidate = remoteRevision.ifEmpty { baseRevision }
        return candidate.takeIf {
            it.startsWith("sha256:") &&
                DikcizLifecycle.isSha256(it.removePrefix("sha256:"))
        } ?: ""
    }

    /**
     * Strict remote-manifest validation. Every field is bounded
     * to what a real publish writes, with exact types (no
     * string-number coercion): deviceId/revision/parentRevision
     * are recorded into private lifecycle state on publish/apply,
     * whose parse bounds (64/128 chars, no controls) an unbounded
     * manifest value would blow past and corrupt the state file
     * on next load. The bundle name must be the exact generated
     * name for this deviceId and bundleSha256, so a manifest
     * cannot point retention/apply at a foreign file.
     */
    internal fun validateManifest(manifest: JSONObject) {
        fun invalidManifest(): Nothing =
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_SYNC_CONFLICT,
                "Remote sync manifest is invalid; refusing to guess " +
                    "remote state",
            )
        val keys = manifest.keys().asSequence().toSet()
        val expected = setOf(
            "version", "deviceId", "revision", "parentRevision",
            "createdAt", "bundleName", "bundleSha256", "bundleBytes",
        )
        if (keys != expected) invalidManifest()
        fun text(key: String): String =
            manifest.opt(key) as? String ?: invalidManifest()
        fun integer(key: String, minimum: Long, maximum: Long): Long {
            val value = manifest.opt(key) as? Number
                ?: invalidManifest()
            val asLong = value.toLong()
            if (value.toDouble() != asLong.toDouble() ||
                asLong !in minimum..maximum
            ) {
                invalidManifest()
            }
            return asLong
        }
        val deviceId = text("deviceId")
        val revision = text("revision")
        val parentRevision = text("parentRevision")
        val bundleName = text("bundleName")
        val bundleSha256 = text("bundleSha256")
        val revisionPattern = Regex("sha256:[0-9a-f]{64}")
        val bundlePattern = Regex(
            Regex.escape(DikcizLifecycle.SYNC_PREFIX) +
                Regex.escape(deviceId.take(8)) +
                "-\\d{14}-" +
                Regex.escape(bundleSha256.take(8)) +
                Regex.escape(DikcizLifecycle.BUNDLE_SUFFIX),
        )
        if (integer("version", 1, 1) != 1L ||
            !Regex(
                "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-" +
                    "[0-9a-f]{4}-[0-9a-f]{12}",
            ).matches(deviceId) ||
            !revisionPattern.matches(revision) ||
            (parentRevision.isNotEmpty() &&
                !revisionPattern.matches(parentRevision)) ||
            !DikcizLifecycle.isSha256(bundleSha256) ||
            !bundlePattern.matches(bundleName)
        ) {
            invalidManifest()
        }
        integer("createdAt", 0, Long.MAX_VALUE)
        integer(
            "bundleBytes", 1, MAXIMUM_ARCHIVE_BYTES.toLong(),
        )
    }

    private fun syncPublish(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val state = DikcizLifecycle.state()
        if (!state.backupTarget.configured) {
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_NOT_CONFIGURED,
                "No sync target is configured; the owner sets the " +
                    "backup target on the phone in Lifecycle settings",
            )
        }
        val passphrase = resolvePassphrase(
            state,
            request.optString("passphrase")
                .takeIf { request.has("passphrase") },
        ) ?: throw DikcizAutomationRequestException(
            DikcizLifecycle.ERROR_NOT_CONFIGURED,
            "No sync passphrase is available; opt in on the phone " +
                "or supply a passphrase for this publish",
        )
        val localRevision = localRevision(context)
        if (request.getString("expectedLocalRevision") != localRevision) {
            throw conflict(
                "local revision changed since it was read",
                localRevision,
                state.sync.baseRevision,
                "",
            )
        }
        val remote = readRemoteManifest(context, state)
        val remoteRevision =
            remote?.manifest?.optString("revision") ?: ""
        val expectedRemote = request.getString("expectedRemoteRevision")
        val expectedRemoteValue =
            if (expectedRemote == "none") "" else expectedRemote
        if (expectedRemoteValue != remoteRevision) {
            throw conflict(
                "remote revision changed since it was read",
                localRevision,
                state.sync.baseRevision,
                remoteRevision,
            )
        }
        val relationship = DikcizLifecycle.syncRelationship(
            localRevision, state.sync.baseRevision, remoteRevision,
        )
        val force = request.optBoolean("force")
        if (relationship in setOf("diverged", "behind", "unknown_base") &&
            !(force && actor?.isOwner == true)
        ) {
            throw conflict(
                "sync is $relationship; publishing would overwrite " +
                    "remote state this device has not applied " +
                    "(owner force=true overrides)",
                localRevision,
                state.sync.baseRevision,
                remoteRevision,
            )
        }
        val startedAt = System.currentTimeMillis()
        val (bytes, revision) = passphrase.toCharArray().let {
            try {
                DikcizBackups.createArchiveBytes(context, it)
            } finally {
                it.fill('\u0000')
            }
        }
        if (revision != localRevision) {
            throw conflict(
                "local configuration changed while publishing",
                revision,
                state.sync.baseRevision,
                remoteRevision,
            )
        }
        val sha = DikcizLifecycle.sha256Hex(bytes)
        val deviceId = DikcizLifecycle.ensureDeviceId()
        val name = bundleName(
            DikcizLifecycle.SYNC_PREFIX, deviceId, startedAt, sha,
        )
        val manifest = JSONObject()
            .put("version", 1)
            .put("deviceId", deviceId)
            .put("revision", localRevision)
            .put(
                "parentRevision",
                parentRevisionForPublish(
                    remoteRevision, state.sync.baseRevision,
                ),
            )
            .put("createdAt", startedAt)
            .put("bundleName", name)
            .put("bundleSha256", sha)
            .put("bundleBytes", bytes.size)
        // The manifest this publish is about to write must pass
        // the same strict validation readers apply, checked
        // before anything is written: a non-canonical deviceId
        // or a non-sha256 revision/parent would otherwise brick
        // the remote head for every device, this one included.
        validateManifest(manifest)
        // Bundle first, manifest last: a crash between them leaves
        // the old manifest pointing at its intact bundle.
        writeTarget(context, state.backupTarget, name, bytes)
        if (!verifyTarget(context, state.backupTarget, name, sha)) {
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_EGRESS,
                "Sync bundle read-back verification failed; " +
                    "manifest was not updated",
            )
        }
        // Remote CAS recheck immediately before the manifest
        // write: archive creation and bundle upload are slow, and
        // another device publishing in that window must not be
        // silently overwritten. The https PUT is conditional on
        // the recheck validator (If-Match with a strong ETag, or
        // If-None-Match when no manifest existed); a weak/absent
        // validator and a folder target have no conditional
        // primitive, so there the recheck plus the post-write
        // verification below bound the race and a lost race is
        // reported as a conflict, never as success. A redirect
        // answer to a conditional PUT fails closed rather than
        // replaying unconditional.
        if (DikcizLifecycle.state().backupTarget != state.backupTarget) {
            throw conflict(
                "sync target changed while publishing; " +
                    "manifest was not updated",
                localRevision,
                state.sync.baseRevision,
                remoteRevision,
            )
        }
        val recheck = readRemoteManifest(context, state)
        val recheckRevision =
            recheck?.manifest?.optString("revision") ?: ""
        if (!remoteCasSatisfied(expectedRemoteValue, recheckRevision)) {
            throw conflict(
                "remote revision changed while publishing; " +
                    "manifest was not updated",
                localRevision,
                state.sync.baseRevision,
                recheckRevision,
            )
        }
        try {
            writeTarget(
                context, state.backupTarget,
                DikcizLifecycle.SYNC_MANIFEST_NAME,
                manifest.toString().toByteArray(Charsets.UTF_8),
                headers = conditionalManifestHeaders(
                    expectedRemoteValue, recheck?.etag,
                ),
            )
        } catch (exception: HttpStatusException) {
            if (exception.status == 412) {
                throw conflict(
                    "remote manifest changed while publishing " +
                        "(conditional write refused)",
                    localRevision,
                    state.sync.baseRevision,
                    recheckRevision,
                )
            }
            throw exception
        }
        // Post-write verification: if a concurrent publisher won
        // the folder race after our recheck, the head manifest is
        // theirs. A manifest whose parent is our revision means
        // we published and were then superseded in order; that
        // is success with the newer head kept. Anything else is
        // a lost race: do not record our revision as base and do
        // not run retention against their bundle.
        fun headVerdict(
            head: JSONObject?,
            deleted: Set<String> = emptySet(),
            checkBundlePresent: Boolean = false,
        ): String {
            val bundleName = head?.optString("bundleName") ?: ""
            val present = if (checkBundlePresent &&
                bundleName.isNotEmpty()
            ) {
                // Folder listing is authoritative; https listing
                // is best-effort PROPFIND, so an unavailable
                // listing (null) proves nothing either way.
                listTarget(context, state.backupTarget)?.let {
                    // A crash-leftover .bak is recoverable through
                    // AtomicFile reads, so it counts as present.
                    bundleName in it || "$bundleName.bak" in it
                }
            } else {
                null
            }
            return syncHeadVerdict(
                localRevision,
                head?.optString("revision") ?: "",
                head?.optString("parentRevision") ?: "",
                bundleName,
                deleted,
                present,
            )
        }
        val head = readRemoteManifest(context, state)?.manifest
        if (headVerdict(head) == "lost") {
            throw conflict(
                "remote manifest was overwritten by a concurrent " +
                    "publish; this publish did not become head",
                localRevision,
                state.sync.baseRevision,
                head?.optString("revision") ?: "",
            )
        }
        // Retention must not prune the live head. The head can
        // move between the post-write verification and the
        // retention listing (a concurrent publish whose embedded
        // timestamp sorts old), so re-read it immediately before
        // retention and keep the current head bundle, re-check
        // the head before each delete on either target kind
        // (an https head re-read is a manifest GET), and
        // re-verify the head — including that its bundle is
        // still present where a listing is available — after
        // retention before recording success. An unavailable
        // https listing proves nothing either way, and a head
        // moving after the final check is outside what any of
        // this can exclude.
        val retentionHead =
            readRemoteManifest(context, state)?.manifest
        if (headVerdict(retentionHead) == "lost") {
            throw conflict(
                "remote manifest was overwritten by a concurrent " +
                    "publish; this publish did not become head",
                localRevision,
                state.sync.baseRevision,
                retentionHead?.optString("revision") ?: "",
            )
        }
        val keep = mutableSetOf(name)
        retentionHead?.optString("bundleName")
            ?.takeIf { it.isNotEmpty() }?.let { keep += it }
        val deleted = applyRetention(
            context, state.backupTarget,
            DikcizLifecycle.SYNC_PREFIX,
            state.backupSchedule.retention,
            keep = keep,
            currentHeadBundle = {
                readRemoteManifest(context, state)
                    ?.manifest?.optString("bundleName")
            },
        )
        val finalHead = readRemoteManifest(context, state)?.manifest
        val finalVerdict = headVerdict(
            finalHead,
            deleted = deleted.toSet(),
            checkBundlePresent = true,
        )
        if (finalVerdict == "lost" ||
            finalVerdict == "bundle_missing"
        ) {
            throw conflict(
                "remote head changed during retention " +
                    "($finalVerdict); this publish is not " +
                    "recorded as head",
                localRevision,
                state.sync.baseRevision,
                finalHead?.optString("revision") ?: "",
            )
        }
        val superseded = finalVerdict == "superseded"
        DikcizLifecycle.record { current ->
            current.copy(
                sync = current.sync.copy(
                    baseRevision = localRevision,
                    lastPublishedAt = startedAt,
                    lastRemoteRevision = localRevision,
                    lastRemoteDeviceId = deviceId,
                    lastState = "published",
                    lastError = "",
                ),
            )
        }
        return JSONObject()
            .put("state", "published")
            .put("relationshipBefore", relationship)
            .put("revision", localRevision)
            .put("parentRevision", manifest.getString("parentRevision"))
            .put("bundleName", name)
            .put("bundleSha256", sha)
            .put("bundleBytes", bytes.size)
            .put("retentionDeleted", JSONArray(deleted))
            .put("supersededByRemote", superseded)
    }

    private fun syncApply(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val effective = actor?.effective
        if (request.opt("confirm") != true) {
            invalid("configSyncApply requires confirm=true")
        }
        val activate = request.optBoolean("activateAutomation")
        if (activate &&
            !DikcizActorContext.mayActivate(actor)
        ) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Only the owner can apply sync with " +
                    "activateAutomation=true",
            )
        }
        val state = DikcizLifecycle.state()
        if (!state.backupTarget.configured) {
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_NOT_CONFIGURED,
                "No sync target is configured; the owner sets the " +
                    "backup target on the phone in Lifecycle settings",
            )
        }
        val passphrase = resolvePassphrase(
            state,
            request.optString("passphrase")
                .takeIf { request.has("passphrase") },
        ) ?: throw DikcizAutomationRequestException(
            DikcizLifecycle.ERROR_NOT_CONFIGURED,
            "No sync passphrase is available; opt in on the phone " +
                "or supply a passphrase for this apply",
        )
        val localRevision = localRevision(context)
        if (request.getString("expectedLocalRevision") != localRevision) {
            throw conflict(
                "local revision changed since it was read",
                localRevision, state.sync.baseRevision, "",
            )
        }
        val manifest = readRemoteManifest(context, state)?.manifest
            ?: throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_SYNC_CONFLICT,
                "No remote sync manifest exists at the target",
            )
        val remoteRevision = manifest.getString("revision")
        if (request.getString("expectedRemoteRevision") !=
            remoteRevision
        ) {
            throw conflict(
                "remote revision changed since it was read",
                localRevision, state.sync.baseRevision, remoteRevision,
            )
        }
        if (localRevision == remoteRevision) {
            DikcizLifecycle.record { current ->
                current.copy(
                    sync = current.sync.copy(
                        baseRevision = remoteRevision,
                        lastRemoteRevision = remoteRevision,
                        lastRemoteDeviceId =
                            manifest.optString("deviceId"),
                        lastState = "in_sync",
                        lastError = "",
                    ),
                )
            }
            return JSONObject()
                .put("state", "in_sync")
                .put("revision", remoteRevision)
                .put("applied", false)
        }
        val relationship = DikcizLifecycle.syncRelationship(
            localRevision, state.sync.baseRevision, remoteRevision,
        )
        val force = request.optBoolean("force")
        if (relationship in setOf("diverged", "ahead", "unknown_base") &&
            !(force && effective?.isOwner == true)
        ) {
            throw conflict(
                "sync is $relationship; applying would overwrite " +
                    "local changes not in the remote bundle " +
                    "(owner force=true overrides; undo journal " +
                    "keeps the previous configuration)",
                localRevision, state.sync.baseRevision, remoteRevision,
            )
        }
        val bundleName = manifest.getString("bundleName")
        val bytes = readTarget(
            context, state.backupTarget, bundleName,
            MAXIMUM_ARCHIVE_BYTES,
            missingOk = false,
        ) ?: throw DikcizAutomationRequestException(
            DikcizLifecycle.ERROR_EGRESS,
            "Sync bundle is missing at the target",
        )
        val sha = DikcizLifecycle.sha256Hex(bytes)
        if (sha != manifest.getString("bundleSha256") ||
            bytes.size.toLong() != manifest.optLong("bundleBytes")
        ) {
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_SYNC_CONFLICT,
                "Sync bundle does not match its manifest sha256/size; " +
                    "nothing was applied",
            )
        }
        val preview = passphrase.toCharArray().let {
            try {
                DikcizBackups.previewArchiveBytes(context, bytes, it)
            } finally {
                it.fill('\u0000')
            }
        }
        if (preview.optString("configurationRevision") !=
            remoteRevision
        ) {
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_SYNC_CONFLICT,
                "Staged archive revision does not match the " +
                    "sync manifest; nothing was applied",
            )
        }
        // Remote CAS recheck immediately before restore: bundle
        // download and preview are slow, and applying a bundle
        // the remote head has moved past would silently roll
        // back the newer publish. The head must still name the
        // exact revision and bundle this apply verified.
        val head = readRemoteManifest(context, state)?.manifest
        if (head == null ||
            !remoteCasSatisfied(
                remoteRevision, head.optString("revision"),
            ) ||
            head.optString("bundleName") != bundleName ||
            head.optString("bundleSha256") != sha
        ) {
            throw conflict(
                "remote revision changed before apply; " +
                    "nothing was applied",
                localRevision,
                state.sync.baseRevision,
                head?.optString("revision") ?: "",
            )
        }
        // Final local CAS inside the restore's canonical lock
        // order (backup -> custom-app -> configuration). Holding
        // the configuration lock here and then taking the backup
        // lock inside restore deadlocked against a concurrent
        // backup create holding the backup lock and waiting for
        // the configuration lock.
        val restored = DikcizBackups.restorePreviewCas(
            context,
            preview.getString("previewId"),
            preview.getString("sha256"),
            activateAutomation = activate,
            allowWithoutUndo =
                request.optBoolean("allowWithoutUndo"),
            actor = actor,
        ) {
            val currentRevision = localRevision(context)
            if (currentRevision != localRevision) {
                throw conflict(
                    "local revision changed before apply",
                    currentRevision,
                    state.sync.baseRevision,
                    remoteRevision,
                )
            }
        }
        val appliedAt = System.currentTimeMillis()
        DikcizLifecycle.record { current ->
            current.copy(
                sync = current.sync.copy(
                    baseRevision = remoteRevision,
                    lastAppliedAt = appliedAt,
                    lastRemoteRevision = remoteRevision,
                    lastRemoteDeviceId = manifest.optString("deviceId"),
                    lastState = "applied",
                    lastError = "",
                ),
            )
        }
        return JSONObject()
            .put("state", "applied")
            .put("applied", true)
            .put("relationshipBefore", relationship)
            .put("revision", remoteRevision)
            .put("previousRevision", localRevision)
            .put("undoId", restored.opt("undoId") ?: JSONObject.NULL)
            .put(
                "automationActivated",
                restored.optBoolean("automationActivated"),
            )
            .put(
                "activatedUnits",
                restored.optJSONArray("activatedUnits") ?: JSONArray(),
            )
            .put(
                "message",
                "Destination auth, ports and private lifecycle state " +
                    "were preserved; synced executable config stays " +
                    "inactive unless the owner activated it.",
            )
    }

    private fun conflict(
        message: String,
        localRevision: String,
        baseRevision: String,
        remoteRevision: String,
    ): DikcizAutomationRequestException =
        DikcizAutomationRequestException(
            DikcizLifecycle.ERROR_SYNC_CONFLICT,
            "$message (local=$localRevision base=$baseRevision " +
                "remote=$remoteRevision)",
        )

    // ---- token lifecycle ----

    private fun tokenLifecycle(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        // Credential administration is token/owner-UI only: the
        // script bucket exists for classification completeness but
        // a script must never enumerate or prune tokens (it has no
        // access object and would otherwise read as phone/owner).
        if (actor?.kind !in setOf(
                DikcizActorKind.OwnerUi,
                DikcizActorKind.OwnerToken,
                DikcizActorKind.ScopedToken,
            )
        ) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Token lifecycle is available to owner and token " +
                    "callers only",
            )
        }
        val state = DikcizLifecycle.state()
        val auth = auth(context)
        val caller = actor?.access
        if (request.getString("action") == "pruneExpired") {
            val ids = request.optJSONArray("ids")?.let { array ->
                (0 until array.length())
                    .map { array.getString(it) }.toSet()
            }
            val result = try {
                auth.pruneExpiredTokens(caller, ids)
            } catch (exception: DikcizRemoteAccessAuthException) {
                throw DikcizAutomationRequestException(
                    exception.code, exception.message.orEmpty(),
                )
            }
            return result.put("action", "pruneExpired")
        }
        val now = System.currentTimeMillis()
        val suspended = DikcizLifecycle.suspendedHolders(context).toSet()
        val items = JSONArray()
        val counts = mutableMapOf<String, Int>()
        for (token in auth.tokenLifecycleSnapshot(caller)) {
            val id = token.getString("id")
            val view = DikcizLifecycle.tokenLifecycleView(
                createdAt = token.optLong("createdAt"),
                lastRotatedAt = state.tokenRotations[id] ?: 0,
                expiresAt = token.optLong("expiresAt"),
                enabled = token.optBoolean("enabled"),
                effectiveEnabled = token.optBoolean("effectiveEnabled"),
                lineageMissing = token.optBoolean("lineageMissing"),
                now = now,
                policy = state.tokenPolicy,
            )
            counts[view.state] = (counts[view.state] ?: 0) + 1
            items.put(
                JSONObject()
                    .put("id", id)
                    .put("name", token.optString("name"))
                    .put(
                        "permissions",
                        token.optJSONArray("permissions") ?: JSONArray(),
                    )
                    .put("enabled", token.optBoolean("enabled"))
                    .put(
                        "effectiveEnabled",
                        token.optBoolean("effectiveEnabled"),
                    )
                    .put(
                        "disabledReason",
                        token.opt("disabledReason") ?: JSONObject.NULL,
                    )
                    .put("createdAt", token.optLong("createdAt"))
                    .put(
                        "lastRotatedAt",
                        state.tokenRotations[id] ?: JSONObject.NULL,
                    )
                    .put("expiresAt", token.optLong("expiresAt"))
                    .put(
                        "expiresInDays",
                        view.expiresInDays ?: JSONObject.NULL,
                    )
                    .put("credentialAgeDays", view.credentialAgeDays)
                    .put("rotationDue", view.rotationDue)
                    .put(
                        "lastUsedAt",
                        token.opt("lastUsedAt") ?: JSONObject.NULL,
                    )
                    .put(
                        "parentId",
                        token.opt("parentId") ?: JSONObject.NULL,
                    )
                    .put(
                        "lineageMissing",
                        token.optBoolean("lineageMissing"),
                    )
                    .put("state", view.state)
                    .put(
                        "dormantSuspended",
                        "token:$id" in suspended,
                    ),
            )
        }
        return JSONObject()
            .put("action", "status")
            .put("items", items)
            .put("total", items.length())
            .put(
                "counts",
                JSONObject(counts.mapValues { it.value }),
            )
            .put(
                "tokenPolicy",
                JSONObject()
                    .put(
                        "expiryWarningDays",
                        state.tokenPolicy.expiryWarningDays,
                    )
                    .put(
                        "rotationAgeDays",
                        state.tokenPolicy.rotationAgeDays,
                    ),
            )
            .put(
                "note",
                "Expiry is enforced at authentication; rotate with " +
                    "remoteTokens action=rotate (new secret shown " +
                    "once, old secret invalid immediately); revoke " +
                    "with remoteTokens action=revoke or pruneExpired " +
                    "here. Dormant-suspended holders need phone " +
                    "reaffirmation in Lifecycle settings.",
            )
    }

    private fun auth(context: Context): DikcizRemoteAccessAuth {
        val store = HomeConfigStore(context)
        return DikcizRemoteAccessAuth(
            context.filesDir,
            checkNotNull(store.configurationFile.parentFile),
            DikcizLogger("lifecycle", store.logDirectory),
        )
    }

    private fun listenerHeal(actor: DikcizActor?): JSONObject {
        val callback = DikcizLifecycle.healCallback
            ?: throw DikcizAutomationRequestException(
                "listener_heal_unavailable",
                "Listener host is not running in this process",
            )
        val health = callback()
        return JSONObject()
            .put("state", "heal_requested")
            .put("health", health)
            .put(
                "note",
                "Rebind uses only the configured address/ports; " +
                    "verify listening state in lifecycleStatus.",
            )
    }

    // ---- scheduler / heartbeat (watchdog tick) ----

    /**
     * Called from the home watchdog poll on a background executor.
     * Runs at most one due scheduled backup, heartbeat and scheduled
     * update check per tick; failures are recorded, never replayed
     * in a storm (next run is always pushed out). A dead process
     * runs nothing: overdue work catches up once on next start.
     */
    fun schedulerTick(context: Context) {
        DikcizLifecycle.attach(context)
        if (DikcizLifecycle.isCorrupt()) return
        val state = DikcizLifecycle.state()
        val now = System.currentTimeMillis()
        val schedule = state.backupSchedule
        if (schedule.enabled && state.backupTarget.configured &&
            state.passphraseConfigured &&
            schedule.nextRunAt in 1..now
        ) {
            val result = runCatching {
                nasBackupRun(
                    context, dryRun = false,
                    callerPassphrase = null, scheduled = true,
                )
            }
            if (result.isFailure) {
                // nasBackupRun records most failures itself; a
                // pre-flight failure (unwrappable passphrase,
                // corrupt target) must still push the next run
                // out instead of retrying every watchdog tick.
                DikcizLifecycle.record { current ->
                    if (current.backupSchedule.nextRunAt in 1..now) {
                        current.copy(
                            backupSchedule =
                                current.backupSchedule.copy(
                                    lastRunAt = now,
                                    lastState = "failed",
                                    lastError = result.exceptionOrNull()
                                        ?.javaClass?.simpleName ?: "",
                                    nextRunAt = now +
                                        current.backupSchedule
                                            .intervalHours * 3_600_000L,
                                ),
                        )
                    } else {
                        current
                    }
                }
            }
        }
        val heartbeat = DikcizLifecycle.state().heartbeat
        if (heartbeat.enabled && heartbeat.configured &&
            now - heartbeat.lastSentAt >=
            heartbeat.intervalMinutes * 60_000L
        ) {
            sendHeartbeat(context)
        }
        val source = DikcizLifecycle.state().updateSource
        if (source.configured && source.checkIntervalHours > 0 &&
            now - DikcizLifecycle.state().updateCheck.checkedAt >=
            source.checkIntervalHours * 3_600_000L
        ) {
            runCatching { updateCheck(context) }
        }
    }

    private fun sendHeartbeat(context: Context) {
        val state = DikcizLifecycle.state()
        val heartbeat = state.heartbeat
        val now = System.currentTimeMillis()
        try {
            val version = runCatching {
                context.packageManager
                    .getPackageInfo(context.packageName, 0).versionName
            }.getOrNull()
            val payload = DikcizLifecycle.heartbeatPayload(
                instanceId = DikcizRuntimeState.instanceId,
                version = version,
                health = DikcizLifecycleHealth.document(owner = false),
                auditChainHead = runCatching {
                    DikcizAudit.chainHead()
                }.getOrDefault(JSONObject()),
                now = now,
            )
            val token = if (heartbeat.wrappedToken.isEmpty()) {
                null
            } else {
                DikcizLifecycle.unwrapSecret(heartbeat.wrappedToken)
            }
            httpsRequest(
                method = "POST",
                url = heartbeat.url,
                body = payload.toString().toByteArray(Charsets.UTF_8),
                contentType = "application/json",
                bearerToken = token,
                maximumResponseBytes = MAXIMUM_RESPONSE_BYTES,
            )
            DikcizLifecycle.record { current ->
                current.copy(
                    heartbeat = current.heartbeat.copy(
                        lastSentAt = now,
                        lastState = "sent",
                        lastError = "",
                    ),
                )
            }
        } catch (exception: Exception) {
            DikcizLifecycle.record { current ->
                current.copy(
                    heartbeat = current.heartbeat.copy(
                        lastSentAt = now,
                        lastState = "failed",
                        lastError = exception.javaClass.simpleName,
                    ),
                )
            }
        }
    }

    // ---- target transport (folder / https) ----

    private fun folderDirectory(
        context: Context,
        target: DikcizLifecycle.BackupTarget,
    ): File {
        val path = folderTargetPath(context, target.folderPath)
        val directory = File(path)
        // Refuse symlink components below shared storage: a planted
        // symlink must not redirect backups outside the target.
        var current = File(
            Environment.getExternalStorageDirectory().absolutePath,
        )
        val relative = directory.absolutePath
            .removePrefix(current.absolutePath).trim('/')
        if (relative.isNotEmpty()) {
            for (part in relative.split('/')) {
                current = File(current, part)
                if (java.nio.file.Files.isSymbolicLink(current.toPath())) {
                    throw DikcizAutomationRequestException(
                        DikcizLifecycle.ERROR_NOT_CONFIGURED,
                        "Backup folder contains a symbolic link; " +
                            "refusing to follow it",
                    )
                }
            }
        }
        return directory
    }

    private fun folderTargetPath(context: Context, path: String): String {
        val sharedRoot =
            Environment.getExternalStorageDirectory().absolutePath
        val configRoot = HomeConfigStore(context)
            .configurationFile.parentFile?.absolutePath ?: ""
        return try {
            DikcizLifecycle.validateFolderPath(path, sharedRoot, configRoot)
        } catch (exception: IllegalArgumentException) {
            invalid(exception.message ?: "invalid backup folder")
        }
    }

    private fun writeTarget(
        context: Context,
        target: DikcizLifecycle.BackupTarget,
        name: String,
        bytes: ByteArray,
        headers: Map<String, String> = emptyMap(),
    ) {
        requireSafeName(name)
        when (target.kind) {
            DikcizLifecycle.TARGET_FOLDER -> {
                val directory = folderDirectory(context, target)
                if (!directory.isDirectory && !directory.mkdirs()) {
                    throw DikcizAutomationRequestException(
                        DikcizLifecycle.ERROR_EGRESS,
                        "Cannot create backup folder",
                    )
                }
                val destination = File(directory, name)
                val atomic = AtomicFile(destination)
                val stream = atomic.startWrite()
                try {
                    stream.write(bytes)
                    stream.flush()
                    atomic.finishWrite(stream)
                } catch (exception: Exception) {
                    atomic.failWrite(stream)
                    throw exception
                }
            }
            DikcizLifecycle.TARGET_HTTPS -> {
                httpsRequest(
                    method = "PUT",
                    url = target.baseUrl + "/" + name,
                    body = bytes,
                    contentType = "application/octet-stream",
                    username = target.username,
                    password = targetPassword(target),
                    maximumResponseBytes = MAXIMUM_RESPONSE_BYTES,
                    headers = headers,
                    archive = true,
                )
            }
            else -> throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_NOT_CONFIGURED,
                "Backup target is not configured",
            )
        }
    }

    private fun readTarget(
        context: Context,
        target: DikcizLifecycle.BackupTarget,
        name: String,
        maximumBytes: Int,
        missingOk: Boolean,
    ): ByteArray? = readTargetWithEtag(
        context, target, name, maximumBytes, missingOk,
    )?.first

    /**
     * Target read plus the https ETag validator when the server
     * provides one (folder targets have none). Folder files are
     * written through AtomicFile, so they are read through it
     * too: a crash mid-manifest-write can leave only the .bak
     * copy, and a direct read would report the manifest missing
     * and let a publish overwrite the real head.
     */
    private fun readTargetWithEtag(
        context: Context,
        target: DikcizLifecycle.BackupTarget,
        name: String,
        maximumBytes: Int,
        missingOk: Boolean,
    ): Pair<ByteArray, String?>? {
        requireSafeName(name)
        return when (target.kind) {
            DikcizLifecycle.TARGET_FOLDER -> {
                val file = File(folderDirectory(context, target), name)
                for (candidate in listOf(file, File(file.path + ".bak"))) {
                    if (java.nio.file.Files.isSymbolicLink(
                            candidate.toPath(),
                        )
                    ) {
                        throw DikcizAutomationRequestException(
                            DikcizLifecycle.ERROR_EGRESS,
                            "Target file $name is a symbolic link; " +
                                "refusing to follow it",
                        )
                    }
                }
                try {
                    AtomicFile(file).openRead().use { input ->
                        readBounded(input, maximumBytes) to null
                    }
                } catch (_: FileNotFoundException) {
                    if (missingOk) {
                        null
                    } else {
                        throw DikcizAutomationRequestException(
                            DikcizLifecycle.ERROR_EGRESS,
                            "Target file $name is missing",
                        )
                    }
                }
            }
            DikcizLifecycle.TARGET_HTTPS -> {
                try {
                    val response = httpsRequestWithEtag(
                        method = "GET",
                        url = target.baseUrl + "/" + name,
                        username = target.username,
                        password = targetPassword(target),
                        maximumResponseBytes = maximumBytes,
                        archive = maximumBytes > MAXIMUM_RESPONSE_BYTES,
                    )
                    response.bytes to response.etag
                } catch (exception: HttpStatusException) {
                    if (missingOk && exception.status == 404) {
                        null
                    } else {
                        throw exception
                    }
                }
            }
            else -> null
        }
    }

    private fun verifyTarget(
        context: Context,
        target: DikcizLifecycle.BackupTarget,
        name: String,
        expectedSha256: String,
    ): Boolean = runCatching {
        val bytes = readTarget(
            context, target, name, MAXIMUM_ARCHIVE_BYTES,
            missingOk = false,
        ) ?: return false
        DikcizLifecycle.sha256Hex(bytes) == expectedSha256
    }.getOrDefault(false)

    private fun applyRetention(
        context: Context,
        target: DikcizLifecycle.BackupTarget,
        prefix: String,
        retention: Int,
        keep: Set<String>,
        currentHeadBundle: (() -> String?)? = null,
    ): List<String> {
        val names = listTarget(context, target) ?: return emptyList()
        val deletions = DikcizLifecycle.retentionDeletions(
            names, prefix, retention, keep,
        )
        return executeRetention(deletions, currentHeadBundle) { name ->
            deleteTarget(context, target, name)
        }
    }

    private fun listTarget(
        context: Context,
        target: DikcizLifecycle.BackupTarget,
    ): List<String>? = when (target.kind) {
        DikcizLifecycle.TARGET_FOLDER -> {
            val directory = folderDirectory(context, target)
            directory.listFiles()
                ?.filter { it.isFile }
                ?.map { it.name }
                .orEmpty()
        }
        DikcizLifecycle.TARGET_HTTPS -> {
            // WebDAV PROPFIND depth 1; unsupported servers simply
            // skip retention (reported as no deletions).
            runCatching {
                val body = httpsRequest(
                    method = "PROPFIND",
                    url = target.baseUrl + "/",
                    body = (
                        "<?xml version=\"1.0\"?>" +
                            "<propfind xmlns=\"DAV:\"><prop>" +
                            "<displayname/></prop></propfind>"
                        ).toByteArray(Charsets.UTF_8),
                    contentType = "application/xml",
                    username = target.username,
                    password = targetPassword(target),
                    maximumResponseBytes = MAXIMUM_RESPONSE_BYTES,
                    headers = mapOf("Depth" to "1"),
                ).toString(Charsets.UTF_8)
                Regex("<[^>]*href[^>]*>([^<]+)</[^>]*href>")
                    .findAll(body)
                    .map {
                        it.groupValues[1].trimEnd('/')
                            .substringAfterLast('/')
                    }
                    .filter { it.isNotEmpty() }
                    .take(1024)
                    .toList()
            }.getOrNull()
        }
        else -> null
    }

    private fun deleteTarget(
        context: Context,
        target: DikcizLifecycle.BackupTarget,
        name: String,
    ): Boolean {
        requireSafeName(name)
        return runCatching {
            when (target.kind) {
                DikcizLifecycle.TARGET_FOLDER -> {
                    val file = File(folderDirectory(context, target), name)
                    val backup = File(file.path + ".bak")
                    if (java.nio.file.Files.isSymbolicLink(file.toPath()) ||
                        java.nio.file.Files.isSymbolicLink(backup.toPath())
                    ) {
                        false
                    } else {
                        // AtomicFile.delete also removes the .bak
                        // copy a crashed write may have left, so
                        // retention does not orphan it.
                        val existed = file.isFile || backup.isFile
                        AtomicFile(file).delete()
                        existed && !file.exists() && !backup.exists()
                    }
                }
                DikcizLifecycle.TARGET_HTTPS -> {
                    httpsRequest(
                        method = "DELETE",
                        url = target.baseUrl + "/" + name,
                        username = target.username,
                        password = targetPassword(target),
                        maximumResponseBytes = MAXIMUM_RESPONSE_BYTES,
                    )
                    true
                }
                else -> false
            }
        }.getOrDefault(false)
    }

    private fun targetPassword(
        target: DikcizLifecycle.BackupTarget,
    ): String? {
        if (target.wrappedPassword.isEmpty()) return null
        return try {
            DikcizLifecycle.unwrapSecret(target.wrappedPassword)
        } catch (_: Exception) {
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_NOT_CONFIGURED,
                "Stored target password cannot be unwrapped; " +
                    "re-enter it on the phone",
            )
        }
    }

    private fun requireSafeName(name: String) {
        if (name.isEmpty() || '/' in name || '\\' in name ||
            name == "." || name == ".." ||
            name.any(Char::isISOControl)
        ) {
            throw DikcizAutomationRequestException(
                DikcizLifecycle.ERROR_EGRESS,
                "Invalid target file name",
            )
        }
    }

    // ---- https client (owner-configured URLs only) ----

    private class HttpStatusException(val status: Int) :
        RuntimeException("HTTP $status")

    private fun httpsGet(
        url: String,
        accept: String,
        maximumBytes: Int,
    ): ByteArray = httpsRequest(
        method = "GET",
        url = url,
        maximumResponseBytes = maximumBytes,
        headers = mapOf("Accept" to accept),
    )

    private data class HttpsResponse(
        val bytes: ByteArray,
        val etag: String?,
    )

    private fun httpsRequest(
        method: String,
        url: String,
        body: ByteArray? = null,
        contentType: String? = null,
        username: String = "",
        password: String? = null,
        bearerToken: String? = null,
        maximumResponseBytes: Int,
        headers: Map<String, String> = emptyMap(),
        archive: Boolean = false,
    ): ByteArray = httpsRequestWithEtag(
        method, url, body, contentType, username, password,
        bearerToken, maximumResponseBytes, headers, archive,
    ).bytes

    /**
     * Bounded HTTPS request to an owner-configured URL. Redirects
     * are followed manually, same-host https only, at most 3, and
     * credentials are never forwarded across a redirect. A
     * conditional request (If-Match/If-None-Match) never follows
     * a redirect at all. Response bodies are capped; errors
     * surface as status/class only. The final response ETag is
     * returned for conditional writes.
     */
    private fun httpsRequestWithEtag(
        method: String,
        url: String,
        body: ByteArray? = null,
        contentType: String? = null,
        username: String = "",
        password: String? = null,
        bearerToken: String? = null,
        maximumResponseBytes: Int,
        headers: Map<String, String> = emptyMap(),
        archive: Boolean = false,
    ): HttpsResponse {
        var currentUrl = url
        var redirects = 0
        while (true) {
            val uri = try {
                DikcizLifecycle.validateHttpsUrl(currentUrl)
            } catch (exception: IllegalArgumentException) {
                throw DikcizAutomationRequestException(
                    DikcizLifecycle.ERROR_NOT_CONFIGURED,
                    exception.message ?: "invalid https URL",
                )
            }
            val connection = URL(currentUrl).openConnection()
                as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.instanceFollowRedirects = false
                connection.connectTimeout = CONNECT_TIMEOUT_MILLISECONDS
                connection.readTimeout = if (archive) {
                    ARCHIVE_READ_TIMEOUT_MILLISECONDS
                } else {
                    READ_TIMEOUT_MILLISECONDS
                }
                connection.setRequestProperty(
                    "User-Agent", "Frecency lifecycle",
                )
                headers.forEach { (name, value) ->
                    connection.setRequestProperty(name, value)
                }
                if (redirects == 0) {
                    if (username.isNotEmpty() && password != null) {
                        val credentials = Base64.encodeToString(
                            "$username:$password"
                                .toByteArray(Charsets.UTF_8),
                            Base64.NO_WRAP,
                        )
                        connection.setRequestProperty(
                            "Authorization", "Basic $credentials",
                        )
                    }
                    if (bearerToken != null) {
                        connection.setRequestProperty(
                            "Authorization", "Bearer $bearerToken",
                        )
                    }
                }
                if (body != null) {
                    connection.doOutput = true
                    connection.setFixedLengthStreamingMode(body.size)
                    contentType?.let {
                        connection.setRequestProperty("Content-Type", it)
                    }
                    connection.outputStream.use { it.write(body) }
                }
                val status = connection.responseCode
                if (status in setOf(301, 302, 303, 307, 308)) {
                    // Conditional-write validators name the exact
                    // resource first addressed. Following the
                    // redirect without them would silently turn
                    // the CAS manifest PUT unconditional, so a
                    // conditional request fails closed here
                    // instead of stripping and replaying.
                    if (redirectRefusedForConditional(headers)) {
                        throw DikcizAutomationRequestException(
                            DikcizLifecycle.ERROR_SYNC_CONFLICT,
                            "Refusing redirect for a conditional " +
                                "manifest write; point the backup " +
                                "target at the final URL",
                        )
                    }
                    val location = connection
                        .getHeaderField("Location")
                        ?: throw HttpStatusException(status)
                    if (++redirects > 3) {
                        throw HttpStatusException(status)
                    }
                    val resolved = uri.resolve(location)
                    if (resolved.scheme != "https" ||
                        resolved.host != uri.host
                    ) {
                        throw DikcizAutomationRequestException(
                            DikcizLifecycle.ERROR_EGRESS,
                            "Refusing cross-host or non-https redirect",
                        )
                    }
                    currentUrl = resolved.toString()
                    continue
                }
                if (status !in 200..299) {
                    throw HttpStatusException(status)
                }
                val etag = connection.getHeaderField("ETag")
                    ?.takeIf { it.isNotEmpty() && it.length <= 512 }
                return HttpsResponse(
                    connection.inputStream.use {
                        readBounded(it, maximumResponseBytes)
                    },
                    etag,
                )
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun readBounded(
        input: InputStream,
        maximumBytes: Int,
    ): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size().toLong() + count > maximumBytes) {
                throw DikcizAutomationRequestException(
                    DikcizLifecycle.ERROR_EGRESS,
                    "Response exceeds size cap",
                )
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    // ---- patch helpers ----

    private fun invalid(message: String): Nothing =
        DikcizNativeCommands.invalid(message)

    private fun httpsUrl(url: String, field: String) {
        try {
            DikcizLifecycle.validateHttpsUrl(url)
        } catch (exception: IllegalArgumentException) {
            invalid("$field: ${exception.message}")
        }
    }

    private fun wrap(secret: String): String = try {
        DikcizLifecycle.wrapSecret(secret)
    } catch (_: Exception) {
        throw DikcizAutomationRequestException(
            DikcizLifecycle.ERROR_NOT_CONFIGURED,
            "Android Keystore is unavailable; secret was not stored",
        )
    }

    private fun requirePatchKeys(
        patch: JSONObject,
        allowed: Set<String>,
        label: String,
    ) {
        if (patch.keys().asSequence().any { it !in allowed }) {
            invalid("$label has unknown fields")
        }
    }

    private fun patchInt(
        patch: JSONObject,
        key: String,
        minimum: Int,
        maximum: Int,
        fallback: Int,
    ): Int {
        if (!patch.has(key)) return fallback
        val value = patch.opt(key)
        if (value !is Number ||
            value.toDouble() != value.toLong().toDouble() ||
            value.toLong() !in minimum.toLong()..maximum.toLong()
        ) {
            invalid("$key must be an integer in $minimum..$maximum")
        }
        return value.toInt()
    }

    private fun patchBoolean(
        patch: JSONObject,
        key: String,
        fallback: Boolean,
    ): Boolean {
        if (!patch.has(key)) return fallback
        return patch.opt(key) as? Boolean
            ?: invalid("$key must be a boolean")
    }
}
