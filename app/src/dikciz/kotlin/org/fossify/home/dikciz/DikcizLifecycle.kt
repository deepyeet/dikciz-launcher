package org.fossify.home.dikciz

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.net.URI
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lifecycle (design §12; tranche T10): self-healing listener health,
 * self-update awareness (check only, never download/install), scheduled
 * encrypted NAS backup, versioned config sync with CAS/conflict
 * handling, and token-lifecycle completion (expiry/rotation/revoke
 * visibility, expired prune, dormant-holder reaffirmation).
 *
 * Security shape (design §2.1 P1/R6): every piece of lifecycle
 * configuration is security-policy state in private storage
 * (`filesDir/control/lifecycle.json`), never in `/sdcard/Dikciz`
 * config, and excluded from backup/sync/undo. Targets, sources,
 * credentials, the wrapped backup passphrase, heartbeat and dormant
 * reaffirmation are phone-only to set: a scoped token that could point
 * the backup at its own server, or reaffirm itself, would authorise
 * its own exfiltration. Secrets are stored only as Android-Keystore
 * AES-GCM wrapped ciphertext (device-bound); status surfaces report
 * configured booleans, never values, and URLs never carry userinfo.
 *
 * Dormant grants (R4): materially configuring a target/source/
 * heartbeat/passphrase bumps the feature epoch and clears
 * reaffirmations, so scoped/script holders minted before the owner
 * configured anything are suspended until phone reaffirmation.
 *
 * A corrupt state file fails closed: nothing is configured, no
 * schedule runs, and lifecycle commands refuse until a phone reset.
 */
internal object DikcizLifecycle {
    const val TYPE_GET = "lifecycleGet"
    const val TYPE_UPDATE = "lifecycleUpdate"
    const val TYPE_STATUS = "lifecycleStatus"
    const val TYPE_UPDATE_CHECK = "updateCheck"
    const val TYPE_PACKAGES_WATCH = "packagesWatch"
    const val TYPE_NAS_BACKUP_RUN = "nasBackupRun"
    const val TYPE_SYNC_STATUS = "configSyncStatus"
    const val TYPE_SYNC_PUBLISH = "configSyncPublish"
    const val TYPE_SYNC_APPLY = "configSyncApply"
    const val TYPE_TOKEN_LIFECYCLE = "tokenLifecycle"
    const val TYPE_LISTENER_HEAL = "listenerHeal"

    val TYPES = setOf(
        TYPE_GET, TYPE_UPDATE, TYPE_STATUS, TYPE_UPDATE_CHECK,
        TYPE_PACKAGES_WATCH, TYPE_NAS_BACKUP_RUN, TYPE_SYNC_STATUS,
        TYPE_SYNC_PUBLISH, TYPE_SYNC_APPLY, TYPE_TOKEN_LIFECYCLE,
        TYPE_LISTENER_HEAL,
    )

    /** Owner-only, non-delegable lifecycle administration. */
    val OWNER_ONLY_TYPES = setOf(TYPE_GET, TYPE_UPDATE)

    const val ERROR_CORRUPT = "lifecycle_state_corrupt"
    const val ERROR_CONFLICT = "lifecycle_revision_conflict"
    const val ERROR_NOT_CONFIGURED = "lifecycle_not_configured"
    const val ERROR_SUSPENDED = "lifecycle_grant_suspended"
    const val ERROR_SYNC_CONFLICT = "config_sync_conflict"
    const val ERROR_EGRESS = "lifecycle_egress_failed"

    const val TARGET_FOLDER = "folder"
    const val TARGET_HTTPS = "https"
    const val SOURCE_GITHUB = "github"
    const val SOURCE_MANIFEST = "manifest"

    const val MAXIMUM_DOCUMENT_BYTES = 256 * 1024
    const val MAXIMUM_URL_LENGTH = 2048
    const val MAXIMUM_PATH_LENGTH = 1024
    const val MAXIMUM_WATCH_PACKAGES = 64
    const val MAXIMUM_REAFFIRMED = 256
    const val MAXIMUM_RETENTION = 64
    const val MINIMUM_INTERVAL_HOURS = 1
    const val MAXIMUM_INTERVAL_HOURS = 24 * 30
    const val SYNC_MANIFEST_NAME = "frecency-sync-manifest.json"
    const val BACKUP_PREFIX = "frecency-backup-"
    const val SYNC_PREFIX = "frecency-sync-"
    const val BUNDLE_SUFFIX = ".dikciz-backup"

    private const val FILE_NAME = "lifecycle.json"
    private const val VERSION = 1
    private const val KEY_ALIAS = "dikciz-lifecycle-wrap-v1"
    private val lock = Any()
    private val keyLock = Any()

    @android.annotation.SuppressLint("StaticFieldLeak")
    @Volatile private var attachedContext: Context? = null
    @Volatile private var cached: State? = null
    @Volatile private var corruptReason: String? = null
    @Volatile private var inMemoryForTest: Boolean = false

    /** Runtime callback the home activity registers for listenerHeal. */
    @Volatile var healCallback: (() -> JSONObject)? = null

    data class UpdateSource(
        val kind: String = "",
        val url: String = "",
        val checkIntervalHours: Int = 0,
    ) {
        val configured: Boolean get() = kind.isNotEmpty() && url.isNotEmpty()
    }

    data class BackupTarget(
        val kind: String = "",
        val folderPath: String = "",
        val baseUrl: String = "",
        val username: String = "",
        /** Keystore-wrapped password, base64 iv:ciphertext; never plaintext. */
        val wrappedPassword: String = "",
    ) {
        val configured: Boolean
            get() = when (kind) {
                TARGET_FOLDER -> folderPath.isNotEmpty()
                TARGET_HTTPS -> baseUrl.isNotEmpty()
                else -> false
            }
    }

    data class BackupSchedule(
        val enabled: Boolean = false,
        val intervalHours: Int = 24,
        val retention: Int = 7,
        val nextRunAt: Long = 0,
        val lastRunAt: Long = 0,
        val lastState: String = "",
        val lastError: String = "",
        val lastSha256: String = "",
        val lastBytes: Long = 0,
    )

    data class Heartbeat(
        val enabled: Boolean = false,
        val url: String = "",
        val wrappedToken: String = "",
        val intervalMinutes: Int = 60,
        val lastSentAt: Long = 0,
        val lastState: String = "",
        val lastError: String = "",
    ) {
        val configured: Boolean get() = url.isNotEmpty()
    }

    data class UpdateCheckRecord(
        val checkedAt: Long = 0,
        val currentVersion: String = "",
        val latestVersion: String = "",
        val updateAvailable: Boolean = false,
        val releaseUrl: String = "",
        val apkSha256: String = "",
        val state: String = "",
        val error: String = "",
    )

    data class SyncRecord(
        /** Structural revision this device last published or applied. */
        val baseRevision: String = "",
        val lastPublishedAt: Long = 0,
        val lastAppliedAt: Long = 0,
        val lastRemoteRevision: String = "",
        val lastRemoteDeviceId: String = "",
        val lastState: String = "",
        val lastError: String = "",
    )

    data class TokenPolicy(
        val expiryWarningDays: Int = 14,
        val rotationAgeDays: Int = 90,
    )

    data class State(
        val deviceId: String = "",
        val updateSource: UpdateSource = UpdateSource(),
        val backupTarget: BackupTarget = BackupTarget(),
        val backupSchedule: BackupSchedule = BackupSchedule(),
        /** Keystore-wrapped backup passphrase; empty = not opted in. */
        val wrappedPassphrase: String = "",
        val heartbeat: Heartbeat = Heartbeat(),
        val watchPackages: List<String> = emptyList(),
        /** package -> versionCode recorded when the watch was set. */
        val watchBaselines: Map<String, Long> = emptyMap(),
        val tokenPolicy: TokenPolicy = TokenPolicy(),
        /** tokenId -> last rotation epoch ms (recorded by auth). */
        val tokenRotations: Map<String, Long> = emptyMap(),
        val updateCheck: UpdateCheckRecord = UpdateCheckRecord(),
        val sync: SyncRecord = SyncRecord(),
        /** Dormant-grant epoch: material configuration time. */
        val epoch: Long = 0,
        val reaffirmedHolders: Set<String> = emptySet(),
    ) {
        val passphraseConfigured: Boolean get() = wrappedPassphrase.isNotEmpty()
    }

    fun attach(context: Context) {
        attachedContext = context.applicationContext
        inMemoryForTest = false
        synchronized(lock) { if (cached == null) loadLocked() }
    }

    fun context(): Context? = attachedContext

    private fun file(): File? = attachedContext?.let {
        File(it.filesDir, "control/$FILE_NAME")
    }

    fun state(): State = synchronized(lock) {
        cached?.let { return it }
        loadLocked()
        cached ?: State()
    }

    fun isCorrupt(): Boolean = synchronized(lock) {
        if (cached == null) loadLocked()
        corruptReason != null
    }

    fun corruptReason(): String? = synchronized(lock) {
        if (cached == null) loadLocked()
        corruptReason
    }

    fun revision(state: State = state()): String =
        "sha256:" + DikcizBridges.sha256Hex(
            DikcizBridges.canonical(toDocument(state)),
        )

    fun requireNotCorrupt() {
        if (isCorrupt()) {
            throw DikcizAutomationRequestException(
                ERROR_CORRUPT,
                "Lifecycle state is corrupt and fails closed; " +
                    "reset it from the phone Lifecycle settings",
            )
        }
    }

    /**
     * Transactional update under one lock: corrupt check, CAS and
     * save serialise, so concurrent updates cannot lose changes.
     */
    fun update(
        expectedRevision: String?,
        transform: (State) -> State,
    ): State = synchronized(lock) {
        if (cached == null) loadLocked()
        val current = cached ?: State()
        if (expectedRevision != null &&
            expectedRevision != revision(current)
        ) {
            throw DikcizAutomationRequestException(
                ERROR_CONFLICT,
                "Lifecycle state changed since it was read; " +
                    "re-read lifecycleGet and retry",
            )
        }
        val next = transform(current)
        saveLocked(next)
        cached = next
        corruptReason = null
        next
    }

    /** Runtime bookkeeping write; never CAS-guarded, never widens. */
    fun record(transform: (State) -> State): State = synchronized(lock) {
        if (cached == null) loadLocked()
        if (corruptReason != null) return cached ?: State()
        val current = cached ?: State()
        val next = transform(current)
        // A state parse() would reject on reload must not enter
        // the cache either: caching it would let later reads and
        // revisions describe a document that can never persist,
        // and the next successful save would write the poison.
        // Bookkeeping drops the invalid record instead. (An I/O
        // failure below still caches, as before: the state is
        // valid, only the write failed.)
        if (runCatching { validatedDocument(next) }.isFailure) {
            return current
        }
        runCatching { saveLocked(next) }
        cached = next
        next
    }

    fun reset(): State = synchronized(lock) {
        val fresh = State(deviceId = UUID.randomUUID().toString())
        saveLocked(fresh)
        cached = fresh
        corruptReason = null
        fresh
    }

    /**
     * Canonical (lowercase, hyphenated) form of a deviceId.
     * UUID.fromString also accepts uppercase and short forms
     * ("1-1-1-1-1"); a manifest or bundle name built from those
     * would fail the strict manifest validation every reader
     * applies, so the stored id is canonicalised on load and
     * whenever it is handed out. An unparseable value is
     * returned unchanged for validateState to refuse.
     */
    internal fun canonicalDeviceId(value: String): String =
        if (value.isEmpty()) {
            value
        } else {
            runCatching { UUID.fromString(value).toString() }
                .getOrDefault(value)
        }

    fun ensureDeviceId(): String {
        val current = state()
        val canonical = canonicalDeviceId(current.deviceId)
        if (canonical.isNotEmpty() && canonical == current.deviceId) {
            return canonical
        }
        return record {
            val existing = canonicalDeviceId(it.deviceId)
            it.copy(
                deviceId = existing.ifEmpty {
                    UUID.randomUUID().toString()
                },
            )
        }.deviceId
    }

    internal fun resetForTest(state: State = State()) {
        synchronized(lock) {
            cached = state
            corruptReason = null
            inMemoryForTest = true
        }
    }

    internal fun installCorruptForTest(reason: String = "test") {
        synchronized(lock) {
            cached = State()
            corruptReason = reason
            inMemoryForTest = true
        }
    }

    private fun loadLocked() {
        val file = file() ?: run {
            cached = State()
            return
        }
        try {
            // AtomicFile read, not File.readText: a crash inside
            // startWrite/finishWrite can leave only the .bak copy,
            // and openRead() is the recovery path that restores it.
            // A direct read would report "no state" and silently
            // drop every configured target/epoch.
            val bytes = AtomicFile(file).openRead().use { input ->
                readBounded(input, MAXIMUM_DOCUMENT_BYTES)
            }
            cached = parse(JSONObject(bytes.toString(Charsets.UTF_8)))
            corruptReason = null
        } catch (_: FileNotFoundException) {
            cached = State()
            corruptReason = null
        } catch (exception: Exception) {
            cached = State()
            corruptReason = exception.javaClass.simpleName
        }
    }

    /** Bounded stream read; oversize is corrupt, never truncated. */
    internal fun readBounded(input: InputStream, maximum: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > maximum) {
                throw IllegalStateException("document too large")
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    /**
     * The document for [state], proven to survive a reload:
     * parse(toDocument(state)) must reproduce the state exactly.
     * validateState alone is not that proof — it checks kinds,
     * URLs and packages but not the parse bounds (string lengths,
     * integer ranges, list/map caps, control characters), so a
     * state assembled from untrusted values (a remote manifest's
     * deviceId/revision, accumulated reaffirmations, an oversized
     * error string) could persist and then fail closed as
     * corrupt on next load, losing every configured target.
     */
    internal fun validatedDocument(state: State): JSONObject {
        val document = toDocument(state)
        require(
            document.toString().toByteArray(Charsets.UTF_8).size <=
                MAXIMUM_DOCUMENT_BYTES,
        ) {
            "lifecycle document too large"
        }
        val roundTripped = parse(JSONObject(document.toString()))
        require(roundTripped == state) {
            "lifecycle state does not round-trip through parse"
        }
        return document
    }

    private fun saveLocked(state: State) {
        // Never persist a state parse() would reject on reload:
        // an unparseable file fails closed and loses everything.
        val document = validatedDocument(state)
        if (inMemoryForTest) return
        val file = file() ?: return
        file.parentFile?.mkdirs()
        val bytes = document.toString()
            .toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAXIMUM_DOCUMENT_BYTES) {
            "lifecycle document too large"
        }
        val atomic = AtomicFile(file)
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

    internal fun toDocument(state: State): JSONObject = JSONObject()
        .put("version", VERSION)
        .put("deviceId", state.deviceId)
        .put(
            "updateSource",
            JSONObject()
                .put("kind", state.updateSource.kind)
                .put("url", state.updateSource.url)
                .put("checkIntervalHours", state.updateSource.checkIntervalHours),
        )
        .put(
            "backupTarget",
            JSONObject()
                .put("kind", state.backupTarget.kind)
                .put("folderPath", state.backupTarget.folderPath)
                .put("baseUrl", state.backupTarget.baseUrl)
                .put("username", state.backupTarget.username)
                .put("wrappedPassword", state.backupTarget.wrappedPassword),
        )
        .put(
            "backupSchedule",
            JSONObject()
                .put("enabled", state.backupSchedule.enabled)
                .put("intervalHours", state.backupSchedule.intervalHours)
                .put("retention", state.backupSchedule.retention)
                .put("nextRunAt", state.backupSchedule.nextRunAt)
                .put("lastRunAt", state.backupSchedule.lastRunAt)
                .put("lastState", state.backupSchedule.lastState)
                .put("lastError", state.backupSchedule.lastError)
                .put("lastSha256", state.backupSchedule.lastSha256)
                .put("lastBytes", state.backupSchedule.lastBytes),
        )
        .put("wrappedPassphrase", state.wrappedPassphrase)
        .put(
            "heartbeat",
            JSONObject()
                .put("enabled", state.heartbeat.enabled)
                .put("url", state.heartbeat.url)
                .put("wrappedToken", state.heartbeat.wrappedToken)
                .put("intervalMinutes", state.heartbeat.intervalMinutes)
                .put("lastSentAt", state.heartbeat.lastSentAt)
                .put("lastState", state.heartbeat.lastState)
                .put("lastError", state.heartbeat.lastError),
        )
        .put("watchPackages", JSONArray(state.watchPackages))
        .put(
            "watchBaselines",
            JSONObject(state.watchBaselines.mapValues { it.value }),
        )
        .put(
            "tokenPolicy",
            JSONObject()
                .put("expiryWarningDays", state.tokenPolicy.expiryWarningDays)
                .put("rotationAgeDays", state.tokenPolicy.rotationAgeDays),
        )
        .put(
            "tokenRotations",
            JSONObject(state.tokenRotations.mapValues { it.value }),
        )
        .put(
            "updateCheck",
            JSONObject()
                .put("checkedAt", state.updateCheck.checkedAt)
                .put("currentVersion", state.updateCheck.currentVersion)
                .put("latestVersion", state.updateCheck.latestVersion)
                .put("updateAvailable", state.updateCheck.updateAvailable)
                .put("releaseUrl", state.updateCheck.releaseUrl)
                .put("apkSha256", state.updateCheck.apkSha256)
                .put("state", state.updateCheck.state)
                .put("error", state.updateCheck.error),
        )
        .put(
            "sync",
            JSONObject()
                .put("baseRevision", state.sync.baseRevision)
                .put("lastPublishedAt", state.sync.lastPublishedAt)
                .put("lastAppliedAt", state.sync.lastAppliedAt)
                .put("lastRemoteRevision", state.sync.lastRemoteRevision)
                .put("lastRemoteDeviceId", state.sync.lastRemoteDeviceId)
                .put("lastState", state.sync.lastState)
                .put("lastError", state.sync.lastError),
        )
        .put("epoch", state.epoch)
        .put(
            "reaffirmedHolders",
            JSONArray(state.reaffirmedHolders.sorted()),
        )

    internal fun parse(document: JSONObject): State {
        DikcizBridges.requireKeys(
            document,
            setOf(
                "version", "deviceId", "updateSource", "backupTarget",
                "backupSchedule", "wrappedPassphrase", "heartbeat",
                "watchPackages", "watchBaselines", "tokenPolicy",
                "tokenRotations", "updateCheck", "sync", "epoch",
                "reaffirmedHolders",
            ),
            "lifecycle",
        )
        if (document.optInt("version", -1) != VERSION) {
            throw IllegalStateException("unsupported lifecycle version")
        }
        fun obj(name: String, keys: Set<String>): JSONObject {
            val value = document.optJSONObject(name)
                ?: throw IllegalStateException("missing $name")
            DikcizBridges.requireKeys(value, keys, name)
            return value
        }
        val source = obj(
            "updateSource",
            setOf("kind", "url", "checkIntervalHours"),
        )
        val target = obj(
            "backupTarget",
            setOf(
                "kind", "folderPath", "baseUrl", "username",
                "wrappedPassword",
            ),
        )
        val schedule = obj(
            "backupSchedule",
            setOf(
                "enabled", "intervalHours", "retention", "nextRunAt",
                "lastRunAt", "lastState", "lastError", "lastSha256",
                "lastBytes",
            ),
        )
        val heartbeat = obj(
            "heartbeat",
            setOf(
                "enabled", "url", "wrappedToken", "intervalMinutes",
                "lastSentAt", "lastState", "lastError",
            ),
        )
        val tokenPolicy = obj(
            "tokenPolicy",
            setOf("expiryWarningDays", "rotationAgeDays"),
        )
        val updateCheck = obj(
            "updateCheck",
            setOf(
                "checkedAt", "currentVersion", "latestVersion",
                "updateAvailable", "releaseUrl", "apkSha256", "state",
                "error",
            ),
        )
        val sync = obj(
            "sync",
            setOf(
                "baseRevision", "lastPublishedAt", "lastAppliedAt",
                "lastRemoteRevision", "lastRemoteDeviceId", "lastState",
                "lastError",
            ),
        )
        val state = State(
            deviceId = canonicalDeviceId(
                boundedString(document, "deviceId", 64),
            ),
            updateSource = UpdateSource(
                kind = boundedString(source, "kind", 16),
                url = boundedString(source, "url", MAXIMUM_URL_LENGTH),
                checkIntervalHours = boundedInt(
                    source, "checkIntervalHours", 0, MAXIMUM_INTERVAL_HOURS,
                ),
            ),
            backupTarget = BackupTarget(
                kind = boundedString(target, "kind", 16),
                folderPath = boundedString(
                    target, "folderPath", MAXIMUM_PATH_LENGTH,
                ),
                baseUrl = boundedString(
                    target, "baseUrl", MAXIMUM_URL_LENGTH,
                ),
                username = boundedString(target, "username", 256),
                wrappedPassword = boundedString(
                    target, "wrappedPassword", 4096,
                ),
            ),
            backupSchedule = BackupSchedule(
                enabled = strictBoolean(schedule, "enabled"),
                intervalHours = boundedInt(
                    schedule, "intervalHours",
                    MINIMUM_INTERVAL_HOURS, MAXIMUM_INTERVAL_HOURS,
                ),
                retention = boundedInt(
                    schedule, "retention", 1, MAXIMUM_RETENTION,
                ),
                nextRunAt = boundedLong(schedule, "nextRunAt"),
                lastRunAt = boundedLong(schedule, "lastRunAt"),
                lastState = boundedString(schedule, "lastState", 64),
                lastError = boundedString(schedule, "lastError", 256),
                lastSha256 = boundedString(schedule, "lastSha256", 64),
                lastBytes = boundedLong(schedule, "lastBytes"),
            ),
            wrappedPassphrase = boundedString(
                document, "wrappedPassphrase", 8192,
            ),
            heartbeat = Heartbeat(
                enabled = strictBoolean(heartbeat, "enabled"),
                url = boundedString(heartbeat, "url", MAXIMUM_URL_LENGTH),
                wrappedToken = boundedString(
                    heartbeat, "wrappedToken", 4096,
                ),
                intervalMinutes = boundedInt(
                    heartbeat, "intervalMinutes", 5, 24 * 60,
                ),
                lastSentAt = boundedLong(heartbeat, "lastSentAt"),
                lastState = boundedString(heartbeat, "lastState", 64),
                lastError = boundedString(heartbeat, "lastError", 256),
            ),
            watchPackages = DikcizBridges.stringList(
                document, "watchPackages",
                MAXIMUM_WATCH_PACKAGES, 256,
            ),
            // -1 is the recorded baseline for a watched package
            // that was not installed when the watch was set.
            watchBaselines = longMap(
                document, "watchBaselines", MAXIMUM_WATCH_PACKAGES,
                minimum = -1,
            ),
            tokenPolicy = TokenPolicy(
                expiryWarningDays = boundedInt(
                    tokenPolicy, "expiryWarningDays", 0, 365,
                ),
                rotationAgeDays = boundedInt(
                    tokenPolicy, "rotationAgeDays", 0, 3650,
                ),
            ),
            tokenRotations = longMap(document, "tokenRotations", 512),
            updateCheck = UpdateCheckRecord(
                checkedAt = boundedLong(updateCheck, "checkedAt"),
                currentVersion = boundedString(
                    updateCheck, "currentVersion", 64,
                ),
                latestVersion = boundedString(
                    updateCheck, "latestVersion", 64,
                ),
                updateAvailable = strictBoolean(
                    updateCheck, "updateAvailable",
                ),
                releaseUrl = boundedString(
                    updateCheck, "releaseUrl", MAXIMUM_URL_LENGTH,
                ),
                apkSha256 = boundedString(updateCheck, "apkSha256", 64),
                state = boundedString(updateCheck, "state", 64),
                error = boundedString(updateCheck, "error", 256),
            ),
            sync = SyncRecord(
                baseRevision = boundedString(sync, "baseRevision", 128),
                lastPublishedAt = boundedLong(sync, "lastPublishedAt"),
                lastAppliedAt = boundedLong(sync, "lastAppliedAt"),
                lastRemoteRevision = boundedString(
                    sync, "lastRemoteRevision", 128,
                ),
                lastRemoteDeviceId = boundedString(
                    sync, "lastRemoteDeviceId", 64,
                ),
                lastState = boundedString(sync, "lastState", 64),
                lastError = boundedString(sync, "lastError", 256),
            ),
            epoch = boundedLong(document, "epoch"),
            reaffirmedHolders = DikcizBridges.stringList(
                document, "reaffirmedHolders",
                MAXIMUM_REAFFIRMED, 160,
            ).toSet(),
        )
        validateState(state)
        return state
    }

    internal fun validateState(state: State) {
        if (state.deviceId.isNotEmpty() &&
            runCatching { UUID.fromString(state.deviceId) }.isFailure
        ) {
            throw IllegalStateException("invalid deviceId")
        }
        if (state.updateSource.kind !in
            setOf("", SOURCE_GITHUB, SOURCE_MANIFEST)
        ) {
            throw IllegalStateException("invalid update source kind")
        }
        if (state.backupTarget.kind !in
            setOf("", TARGET_FOLDER, TARGET_HTTPS)
        ) {
            throw IllegalStateException("invalid backup target kind")
        }
        if (state.updateSource.configured) {
            validateHttpsUrl(state.updateSource.url)
        }
        if (state.backupTarget.kind == TARGET_HTTPS &&
            state.backupTarget.baseUrl.isNotEmpty()
        ) {
            validateHttpsUrl(state.backupTarget.baseUrl)
        }
        if (state.heartbeat.configured) {
            validateHttpsUrl(state.heartbeat.url)
        }
        state.watchPackages.forEach { validatePackageName(it) }
        if (state.watchPackages.distinct().size !=
            state.watchPackages.size
        ) {
            throw IllegalStateException("duplicate watch package")
        }
        if (state.watchBaselines.size > MAXIMUM_WATCH_PACKAGES ||
            state.watchBaselines.values.any { it < -1 }
        ) {
            throw IllegalStateException("invalid watch baseline")
        }
        state.watchBaselines.keys.forEach { validatePackageName(it) }
        if (state.tokenRotations.values.any { it < 0 }) {
            throw IllegalStateException("invalid token rotation")
        }
    }

    private fun boundedString(
        document: JSONObject,
        key: String,
        maximum: Int,
    ): String {
        val value = document.opt(key) as? String
            ?: throw IllegalStateException("invalid $key")
        if (value.length > maximum || value.any(Char::isISOControl)) {
            throw IllegalStateException("invalid $key")
        }
        return value
    }

    private fun boundedInt(
        document: JSONObject,
        key: String,
        minimum: Int,
        maximum: Int,
    ): Int {
        val value = document.opt(key)
        if (value !is Number ||
            value.toDouble() != value.toLong().toDouble() ||
            value.toLong() !in minimum.toLong()..maximum.toLong()
        ) {
            throw IllegalStateException("invalid $key")
        }
        return value.toInt()
    }

    private fun boundedLong(
        document: JSONObject,
        key: String,
        minimum: Long = 0,
    ): Long {
        val value = document.opt(key)
        if (value !is Number ||
            value.toDouble() != value.toLong().toDouble() ||
            value.toLong() < minimum
        ) {
            throw IllegalStateException("invalid $key")
        }
        return value.toLong()
    }

    private fun strictBoolean(document: JSONObject, key: String): Boolean =
        document.opt(key) as? Boolean
            ?: throw IllegalStateException("invalid $key")

    private fun longMap(
        document: JSONObject,
        key: String,
        maximum: Int,
        minimum: Long = 0,
    ): Map<String, Long> {
        val value = document.optJSONObject(key)
            ?: throw IllegalStateException("invalid $key")
        if (value.length() > maximum) {
            throw IllegalStateException("invalid $key")
        }
        return value.keys().asSequence().associateWith { name ->
            if (name.length > 256 || name.any(Char::isISOControl)) {
                throw IllegalStateException("invalid $key entry")
            }
            boundedLong(value, name, minimum)
        }
    }

    // ---- validation helpers (pure) ----

    /**
     * Owner-configured egress URLs: HTTPS only, no userinfo (credentials
     * never ride in a URL), no fragment, bounded. Private/LAN hosts are
     * allowed because the owner configured them on the phone (NAS);
     * callers never supply a URL, so this is not an SSRF surface.
     */
    internal fun validateHttpsUrl(url: String): URI {
        if (url.length > MAXIMUM_URL_LENGTH ||
            url.any { it.isISOControl() || it.isWhitespace() }
        ) {
            throw IllegalArgumentException("invalid URL")
        }
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            throw IllegalArgumentException("invalid URL")
        }
        if (uri.scheme != "https" || uri.host.isNullOrEmpty() ||
            uri.userInfo != null || uri.fragment != null
        ) {
            throw IllegalArgumentException(
                "URL must be https with a host and no credentials/fragment",
            )
        }
        return uri
    }

    internal fun validatePackageName(name: String) {
        if (!Regex(
                "[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+",
            ).matches(name) || name.length > 256
        ) {
            throw IllegalArgumentException("invalid package name: $name")
        }
    }

    /**
     * Folder target: absolute path under shared storage, never inside
     * the Frecency config tree (backups of backups / sync loops) and
     * never a system directory. Canonicalisation in the handler also
     * refuses symlink escapes.
     */
    internal fun validateFolderPath(
        path: String,
        sharedRoot: String,
        configRoot: String,
    ): String {
        if (path.length > MAXIMUM_PATH_LENGTH ||
            path.any(Char::isISOControl) || '\\' in path
        ) {
            throw IllegalArgumentException("invalid folder path")
        }
        val normalized = path.trimEnd('/').ifEmpty { "/" }
        val root = sharedRoot.trimEnd('/')
        val config = configRoot.trimEnd('/')
        if (normalized != root &&
            !normalized.startsWith("$root/")
        ) {
            throw IllegalArgumentException(
                "backup folder must be under shared storage ($root)",
            )
        }
        if (normalized == config ||
            normalized.startsWith("$config/")
        ) {
            throw IllegalArgumentException(
                "backup folder must not be inside the Frecency config tree",
            )
        }
        if (normalized.split('/').any { it == ".." || it == "." }) {
            throw IllegalArgumentException("invalid folder path")
        }
        return normalized
    }

    // ---- secret wrapping (Keystore AES-GCM, device-bound) ----

    internal fun wrapSecret(plaintext: String): String =
        wrapWithKey(keystoreKey(), plaintext)

    internal fun unwrapSecret(wrapped: String): String =
        unwrapWithKey(keystoreKey(), wrapped)

    internal fun wrapWithKey(key: SecretKey, plaintext: String): String {
        // AndroidKeyStore AES-GCM keys require randomized
        // encryption (the KeyGenParameterSpec default): supplying
        // a caller IV in ENCRYPT_MODE throws
        // InvalidAlgorithmParameterException on device, so the
        // cipher must generate the IV and we store cipher.iv.
        // The stored iv:ciphertext format is unchanged.
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        require(iv != null && iv.size == 12) {
            "unexpected GCM IV from cipher"
        }
        cipher.updateAAD(KEY_ALIAS.toByteArray(Charsets.US_ASCII))
        val sealed = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val encoder = java.util.Base64.getEncoder()
        return encoder.encodeToString(iv) + ":" +
            encoder.encodeToString(sealed)
    }

    internal fun unwrapWithKey(key: SecretKey, wrapped: String): String {
        val parts = wrapped.split(":", limit = 2)
        require(parts.size == 2) { "invalid wrapped secret" }
        val decoder = java.util.Base64.getDecoder()
        val iv = decoder.decode(parts[0])
        val sealed = decoder.decode(parts[1])
        require(iv.size == 12) { "invalid wrapped secret" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv),
        )
        cipher.updateAAD(KEY_ALIAS.toByteArray(Charsets.US_ASCII))
        return cipher.doFinal(sealed).toString(Charsets.UTF_8)
    }

    internal fun softwareKeyForTest(): SecretKey =
        SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")

    private fun keystoreKey(): SecretKey = synchronized(keyLock) {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply {
            load(null)
        }
        (keyStore.getEntry(KEY_ALIAS, null)
            as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore",
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or
                    KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(
                    KeyProperties.ENCRYPTION_PADDING_NONE,
                )
                .setKeySize(256)
                // Explicit: caller-supplied IVs are refused; the
                // cipher generates a fresh IV per wrap.
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        generator.generateKey()
    }

    // ---- dormant grants (R4) ----

    /** Grants whose holders suspend when lifecycle is configured. */
    val DORMANT_GRANTS = setOf(
        "lifecycle.read",
        "command.lifecycleStatus",
        "command.packagesWatch",
        "command.updateCheck",
        "command.nasBackupRun",
        "command.configSyncStatus",
        "command.configSyncPublish",
        "command.configSyncApply",
        "command.listenerHeal",
        "command.tokenLifecycle",
        "command.tokenLifecycle.action=status",
        "command.tokenLifecycle.action=pruneExpired",
    )

    val DORMANT_SCRIPT_BUCKETS = setOf(
        "commandLifecycle.read",
        "commandLifecycle.run",
        "commandTokenLifecycle",
    )

    /**
     * Material configuration change: bump epoch, clear
     * reaffirmations. Holders minted before [State.epoch] suspend.
     */
    internal fun materialChange(
        state: State,
        now: Long = System.currentTimeMillis(),
    ): State = state.copy(epoch = now, reaffirmedHolders = emptySet())

    /**
     * Dormant suspension for one scoped token, pure for tests.
     * A token minted after the epoch by a pre-epoch parent is the
     * same dormant holder by lineage: checking only the caller's
     * own creation time would let a suspended holder launder its
     * grant through a freshly minted child. Suspension lifts when
     * the owner reaffirms the token itself or every pre-epoch
     * ancestor in its chain. Unknown ancestor creation (0, e.g. a
     * revoked parent) fails closed.
     */
    internal fun tokenDormantSuspended(
        tokenId: String,
        createdAt: Long,
        ancestors: List<Pair<String, Long>>,
        epoch: Long,
        reaffirmedHolders: Set<String>,
    ): Boolean {
        if (epoch == 0L) return false
        if ("token:$tokenId" in reaffirmedHolders) return false
        return (listOf(tokenId to createdAt) + ancestors).any {
            (id, created) ->
            created < epoch && "token:$id" !in reaffirmedHolders
        }
    }

    fun requireNotDormant(actor: DikcizActor?) {
        val current = state()
        if (current.epoch == 0L) return
        for (member in actor?.lineage.orEmpty()) {
            if (member.isOwner) continue
            val holder = DikcizBridges.holderId(member) ?: continue
            if (holder in current.reaffirmedHolders) continue
            val suspended = when (member.kind) {
                DikcizActorKind.ScopedToken -> {
                    val tokenId = member.access?.id ?: member.id
                    val context = attachedContext
                    // Production entry points attach a context
                    // before this gate; ancestry then decides. A
                    // lineage store that cannot be read cannot
                    // prove the token is not a dormant descendant,
                    // so egress fails closed. With no context
                    // (unit tests) only the member itself is known.
                    val ancestors = if (context == null) {
                        emptyList()
                    } else {
                        DikcizRemoteAccessAuth.tokenAncestry(
                            context, tokenId,
                        )?.map { it.id to it.createdAt }
                            ?: throw DikcizAutomationRequestException(
                                ERROR_SUSPENDED,
                                "Token lineage is unavailable; " +
                                    "lifecycle grants fail closed " +
                                    "until it recovers",
                            )
                    }
                    tokenDormantSuspended(
                        tokenId,
                        member.access?.createdAt ?: 0,
                        ancestors,
                        current.epoch,
                        current.reaffirmedHolders,
                    )
                }
                DikcizActorKind.Script, DikcizActorKind.Rule -> true
                else -> false
            }
            if (suspended) {
                throw DikcizAutomationRequestException(
                    ERROR_SUSPENDED,
                    "This grant predates lifecycle configuration and " +
                        "is suspended until the owner reaffirms the " +
                        "holder on the phone " +
                        "(lifecycleUpdate reaffirmHolders)",
                )
            }
        }
    }

    /** Suspended holder ids for owner review (tokens + scripts). */
    fun suspendedHolders(context: Context): List<String> {
        val current = state()
        if (current.epoch == 0L) return emptyList()
        val suspended = sortedSetOf<String>()
        DikcizRemoteAccessAuth.holdersOf(context, DORMANT_GRANTS)
            .forEach { holder ->
                // Post-epoch descendants of a pre-epoch holder are
                // suspended by lineage and must be enumerable so
                // the owner can reaffirm (or revoke) them.
                if (tokenDormantSuspended(
                        holder.id,
                        holder.createdAt,
                        holder.ancestors.map { it.id to it.createdAt },
                        current.epoch,
                        current.reaffirmedHolders,
                    )
                ) {
                    suspended += "token:" + holder.id
                }
            }
        runCatching {
            val configuration = HomeConfigStore(context).loadOrCreate()
            for (automationScript in configuration.automation.scripts) {
                if (!automationScript.enabled) continue
                val script = configuration.scripts.firstOrNull {
                    it.id == automationScript.scriptID
                } ?: continue
                if (!script.enabled) continue
                val policy = configuration.automation
                    .policy(automationScript.policyID) ?: continue
                if (!policy.enabled) continue
                val grants = policy.actions
                    .map { it.persistedValue }.toSet()
                val holder = DikcizBridgeCommands.enumeratedHolder(
                    script.id, grants, DORMANT_SCRIPT_BUCKETS,
                ) ?: continue
                if (holder !in current.reaffirmedHolders) {
                    suspended += holder
                }
            }
        }
        return suspended.toList()
    }

    fun recordTokenRotation(tokenId: String) {
        record { current ->
            val rotations = (current.tokenRotations +
                (tokenId to System.currentTimeMillis()))
                .entries.sortedByDescending { it.value }
                .take(512).associate { it.key to it.value }
            current.copy(tokenRotations = rotations)
        }
    }

    // ---- pure decision logic ----

    /** Semantic version compare; non-numeric suffixes sort after. */
    internal fun compareVersions(left: String, right: String): Int {
        fun parts(version: String): List<String> =
            version.trim().removePrefix("v").removePrefix("V")
                .substringBefore('+').split('.', '-')
        val a = parts(left)
        val b = parts(right)
        for (index in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(index) { "0" }
            val y = b.getOrElse(index) { "0" }
            val xn = x.toLongOrNull()
            val yn = y.toLongOrNull()
            val compared = when {
                xn != null && yn != null -> xn.compareTo(yn)
                xn != null -> -1
                yn != null -> 1
                else -> x.compareTo(y)
            }
            if (compared != 0) return compared
        }
        return 0
    }

    data class ReleaseInfo(
        val latestVersion: String,
        val latestVersionCode: Long,
        val releaseUrl: String,
        val apkSha256: String,
        val apkUrl: String,
    )

    /** Parse a GitHub latest-release document (bounded, strict-ish). */
    internal fun parseGithubRelease(document: JSONObject): ReleaseInfo {
        val tag = document.optString("tag_name")
        if (tag.isBlank() || tag.length > 64) {
            throw IllegalArgumentException("release has no tag_name")
        }
        var sha = ""
        var apkUrl = ""
        val assets = document.optJSONArray("assets")
        if (assets != null) {
            for (index in 0 until minOf(assets.length(), 64)) {
                val asset = assets.optJSONObject(index) ?: continue
                val name = asset.optString("name")
                if (!name.endsWith(".apk", ignoreCase = true)) continue
                apkUrl = asset.optString("browser_download_url")
                val digest = asset.optString("digest")
                if (digest.startsWith("sha256:")) {
                    sha = digest.removePrefix("sha256:").lowercase()
                }
                break
            }
        }
        return ReleaseInfo(
            latestVersion = tag.removePrefix("v"),
            latestVersionCode = 0,
            releaseUrl = document.optString("html_url").take(2048),
            apkSha256 = sha.takeIf { isSha256(it) } ?: "",
            apkUrl = apkUrl.take(2048),
        )
    }

    /** Parse an owner manifest {version, versionCode, releaseUrl, apkSha256, apkUrl}. */
    internal fun parseManifest(document: JSONObject): ReleaseInfo {
        val version = document.optString("version")
        if (version.isBlank() || version.length > 64) {
            throw IllegalArgumentException("manifest has no version")
        }
        val sha = document.optString("apkSha256").lowercase()
        return ReleaseInfo(
            latestVersion = version.removePrefix("v"),
            latestVersionCode = document.optLong("versionCode", 0)
                .coerceAtLeast(0),
            releaseUrl = document.optString("releaseUrl").take(2048),
            apkSha256 = sha.takeIf { isSha256(it) } ?: "",
            apkUrl = document.optString("apkUrl").take(2048),
        )
    }

    internal fun isSha256(value: String): Boolean =
        Regex("[a-f0-9]{64}").matches(value)

    internal fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /**
     * Sync relationship between local, base (last published/applied)
     * and remote revisions. No automatic merge: diverged is a
     * conflict the owner resolves by choosing a side.
     */
    internal fun syncRelationship(
        localRevision: String,
        baseRevision: String,
        remoteRevision: String,
    ): String = when {
        remoteRevision.isEmpty() -> "no_remote"
        localRevision == remoteRevision -> "in_sync"
        baseRevision.isNotEmpty() && localRevision == baseRevision ->
            "behind"
        baseRevision.isNotEmpty() && remoteRevision == baseRevision ->
            "ahead"
        baseRevision.isEmpty() -> "unknown_base"
        else -> "diverged"
    }

    /**
     * Names to delete so only the newest [retention] remain.
     * Bundle names are prefix + deviceId8 + "-" + UTC timestamp +
     * "-" + sha8 + suffix, so plain lexicographic order sorts by
     * device first and would prune another device's newest bundle
     * while keeping this device's oldest. Order by the embedded
     * timestamp (name as tie-break) and only ever consider names
     * matching the exact generated pattern: a foreign file that
     * merely shares the prefix is never retention's to delete.
     */
    internal fun retentionDeletions(
        names: List<String>,
        prefix: String,
        retention: Int,
        keep: Set<String> = emptySet(),
    ): List<String> {
        val pattern = Regex(
            Regex.escape(prefix) +
                "[0-9a-f]{8}-(\\d{14})-[0-9a-f]{8}" +
                Regex.escape(BUNDLE_SUFFIX),
        )
        val candidates = names
            .mapNotNull { name ->
                pattern.matchEntire(name)?.let {
                    name to it.groupValues[1]
                }
            }
            .sortedWith(
                compareByDescending<Pair<String, String>> { it.second }
                    .thenByDescending { it.first },
            )
            .map { it.first }
        return candidates.drop(retention.coerceAtLeast(1))
            .filter { it !in keep }
    }

    data class TokenLifecycleView(
        val state: String,
        val expiresInDays: Long?,
        val credentialAgeDays: Long,
        val rotationDue: Boolean,
    )

    internal fun tokenLifecycleView(
        createdAt: Long,
        lastRotatedAt: Long,
        expiresAt: Long,
        enabled: Boolean,
        effectiveEnabled: Boolean,
        lineageMissing: Boolean,
        now: Long,
        policy: TokenPolicy,
    ): TokenLifecycleView {
        val day = 86_400_000L
        val credentialSince = maxOf(createdAt, lastRotatedAt)
        val ageDays = if (credentialSince > 0) {
            maxOf(0, (now - credentialSince) / day)
        } else {
            0
        }
        val expiresInDays = if (expiresAt > 0) {
            (expiresAt - now) / day
        } else {
            null
        }
        val state = when {
            lineageMissing -> "lineage_missing"
            expiresAt in 1..now -> "expired"
            !enabled -> "disabled"
            !effectiveEnabled -> "effectively_disabled"
            expiresAt > 0 &&
                expiresAt - now <= policy.expiryWarningDays * day ->
                "expiring_soon"
            policy.rotationAgeDays > 0 &&
                ageDays >= policy.rotationAgeDays -> "rotation_due"
            else -> "active"
        }
        return TokenLifecycleView(
            state = state,
            expiresInDays = expiresInDays,
            credentialAgeDays = ageDays,
            rotationDue = policy.rotationAgeDays > 0 &&
                ageDays >= policy.rotationAgeDays,
        )
    }

    /**
     * Crash-loop guard: repeated heals inside a window degrade to a
     * phone-visible state instead of retrying forever. Pure.
     */
    internal fun degradedAfterHeals(
        healTimesElapsed: List<Long>,
        nowElapsed: Long,
        windowMilliseconds: Long = 600_000,
        maximumHeals: Int = 5,
    ): Boolean = healTimesElapsed.count {
        nowElapsed - it in 0..windowMilliseconds
    } >= maximumHeals

    /** Heartbeat payload: identity + health only, never content. */
    internal fun heartbeatPayload(
        instanceId: String?,
        version: String?,
        health: JSONObject,
        auditChainHead: JSONObject,
        now: Long,
    ): JSONObject = JSONObject()
        .put("kind", "frecency-heartbeat")
        .put("version", 1)
        .put("instanceId", instanceId ?: JSONObject.NULL)
        .put("appVersion", version ?: JSONObject.NULL)
        .put("sentAt", now)
        .put("health", health)
        .put("auditChainHead", auditChainHead)
}

/**
 * Listener health published by the home activity watchdog and read by
 * lifecycleStatus/capabilities. Unknown stays unknown (nulls) until
 * the activity publishes; nothing here invents a listening claim.
 */
internal object DikcizLifecycleHealth {
    @Volatile var lastCheckAt: Long = 0
    @Volatile var restarts: Int = 0
    @Volatile var lastError: String = ""
    @Volatile var degraded: Boolean = false
    @Volatile var websocketListening: Boolean? = null
    @Volatile var mcpListening: Boolean? = null
    @Volatile var listenAddress: String = ""
    @Volatile var websocketPort: Int = 0
    @Volatile var mcpPort: Int = 0
    @Volatile var configLoaded: Boolean? = null
    @Volatile var journalWritable: Boolean? = null
    @Volatile var addressPresent: Boolean? = null

    fun document(owner: Boolean): JSONObject {
        val listeners = JSONObject()
            .put(
                "websocket",
                JSONObject()
                    .put(
                        "listening",
                        websocketListening ?: JSONObject.NULL,
                    )
                    .put("port", websocketPort),
            )
            .put(
                "mcp",
                JSONObject()
                    .put("listening", mcpListening ?: JSONObject.NULL)
                    .put("port", mcpPort),
            )
        if (owner) {
            listeners.put("listenAddress", listenAddress)
                .put(
                    "addressPresent",
                    addressPresent ?: JSONObject.NULL,
                )
        }
        return JSONObject()
            .put("listeners", listeners)
            .put("lastCheckAt", lastCheckAt)
            .put("restarts", restarts)
            .put("lastError", lastError)
            .put("degraded", degraded)
            .put("configLoaded", configLoaded ?: JSONObject.NULL)
            .put("journalWritable", journalWritable ?: JSONObject.NULL)
    }

    internal fun resetForTest() {
        lastCheckAt = 0
        restarts = 0
        lastError = ""
        degraded = false
        websocketListening = null
        mcpListening = null
        listenAddress = ""
        websocketPort = 0
        mcpPort = 0
        configLoaded = null
        journalWritable = null
        addressPresent = null
    }
}
