package org.fossify.home.dikciz

import android.util.AtomicFile
import at.favre.lib.crypto.bcrypt.BCrypt
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import org.fossify.home.dikciz.DikcizAutomationControlPlane.Companion.KEY_ACTION
import org.fossify.home.dikciz.DikcizRemotePolicy.ACTION_CATALOG
import org.fossify.home.dikciz.DikcizRemotePolicy.ACTION_CREATE
import org.fossify.home.dikciz.DikcizRemotePolicy.ACTION_LIST
import org.fossify.home.dikciz.DikcizRemotePolicy.ACTION_REVOKE
import org.fossify.home.dikciz.DikcizRemotePolicy.ACTION_SELF_DISABLE
import org.fossify.home.dikciz.DikcizRemotePolicy.ACTION_UPDATE
import org.fossify.home.dikciz.DikcizRemotePolicy.KEY_CREATED_AT
import org.fossify.home.dikciz.DikcizRemotePolicy.KEY_DIGEST
import org.fossify.home.dikciz.DikcizRemotePolicy.KEY_ID
import org.fossify.home.dikciz.DikcizRemotePolicy.KEY_NAME
import org.fossify.home.dikciz.DikcizRemotePolicy.KEY_PERMISSIONS
import org.fossify.home.dikciz.DikcizRemotePolicy.KEY_TOKEN
import org.fossify.home.dikciz.DikcizRemotePolicy.KEY_TOKENS
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class DikcizRemoteAccessAuthStatus(
    val configured: Boolean,
    val enabled: Boolean,
    val valid: Boolean,
    val state: String,
    val file: String,
    /** Timed-window deadline (epoch ms); 0 means no deadline. */
    val enabledUntil: Long = 0,
) {
    fun toJson(): JSONObject {
        return JSONObject()
            .put(KEY_CONFIGURED, configured)
            .put(KEY_ENABLED, enabled)
            .put(KEY_VALID, valid)
            .put(KEY_STATE, state)
            .put(KEY_FILE, file)
            .put(KEY_ENABLED_UNTIL, enabledUntil)
    }

    private companion object {
        const val KEY_CONFIGURED = "configured"
        const val KEY_ENABLED = "enabled"
        const val KEY_ENABLED_UNTIL = "enabledUntil"
        const val KEY_FILE = "file"
        const val KEY_STATE = "state"
        const val KEY_VALID = "valid"
    }
}

internal class DikcizRemoteAccessAuthException(
    val code: String,
    message: String,
) : IllegalArgumentException(message)

internal class DikcizRemoteAccessAuth(
    privateDirectory: File,
    legacyConfigurationDirectory: File,
    private val logger: DikcizLogger,
    private val recordStorage: RecordStorage = AndroidAtomicRecordStorage,
    lineageStorage: LineageStorage? = null,
    logSink: LogSink? = null,
    private val verifyObserver: () -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    // C2 pairing gates. Production reads the phone switches;
    // tests drive them directly. Both fail closed for pairing
    // only: ordinary logins are governed by the record itself
    // and by whether any listener is running.
    private val powerModeOn: () -> Boolean = { DikcizPowerMode.isOn() },
    private val pairingEnabled: () -> Boolean = {
        DikcizPairingSwitch.isOn()
    },
) {
    /**
     * Record-IO seam (FT-1): production uses [AndroidAtomicRecordStorage]
     * (AtomicFile + fd.sync(), byte-identical to the pre-seam code);
     * JVM unit tests inject a plain-file implementation because
     * android.util.AtomicFile is stubbed off-device. The lineage and
     * log seams exist for the same reason: DikcizTokenLineageStore
     * writes through AtomicFile, and DikcizLogger's logcat call throws
     * the android stub before the record is enqueued, so neither can
     * run in a JVM test. Defaults delegate to the production classes
     * unchanged; only tests override them. [verifyObserver] is
     * the same kind of seam: tests count bcrypt verifies and
     * mutate the record mid-verify to prove the out-of-lock
     * verify still fails closed; production leaves it a no-op.
     */
    internal interface RecordStorage {
        fun read(file: File): ByteArray?
        fun write(file: File, bytes: ByteArray)
        fun delete(file: File): Boolean
    }

    internal interface LineageStorage {
        fun read(): DikcizTokenLineageStore.State?
        fun write(state: DikcizTokenLineageStore.State)
    }

    internal interface LogSink {
        fun info(event: String, fields: Map<String, Any>)
        fun warn(event: String, fields: Map<String, Any>)
    }

    private object AndroidAtomicRecordStorage : RecordStorage {
        override fun read(file: File): ByteArray? =
            AtomicFile(file).openRead().use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    // Cap at one byte past the limit: the caller
                    // rejects oversized records without this ever
                    // buffering an unbounded file.
                    if (output.size() > DikcizRemoteAccessAuth.MAXIMUM_RECORD_BYTES) break
                }
                output.toByteArray()
            }

        // detekt: cleanup-rethrow - any atomic-write failure must failWrite before propagating
        @Suppress("TooGenericExceptionCaught")
        override fun write(file: File, bytes: ByteArray) {
            val atomicFile = AtomicFile(file)
            var output: FileOutputStream? = null
            try {
                output = atomicFile.startWrite()
                output.write(bytes)
                output.fd.sync()
                atomicFile.finishWrite(output)
            } catch (exception: Exception) {
                output?.let(atomicFile::failWrite)
                throw exception
            }
        }

        override fun delete(file: File): Boolean {
            // AtomicFile.delete() returns Unit; it removes the base
            // record and its .bak. Remove any .new staging alias too
            // (recordExists() counts it as the record), and report
            // whether a record was present and is now gone.
            val aliases = listOf(
                file,
                File(file.path + ".bak"),
                File(file.path + ".new"),
            )
            val existed = aliases.any { it.exists() }
            AtomicFile(file).delete()
            File(file.path + ".new").delete()
            return existed && aliases.none { it.exists() }
        }
    }

    private class AndroidLineageStorage(file: File) : LineageStorage {
        private val delegate = DikcizTokenLineageStore(file)
        override fun read(): DikcizTokenLineageStore.State? = delegate.read()
        override fun write(state: DikcizTokenLineageStore.State) = delegate.write(state)
    }

    // Hardened fork: auth record lives in private app storage, never shared
    // /sdcard, where any all-files app could delete it to restore open access.
    private val recordFile = File(privateDirectory, "$CONTROL_DIRECTORY_NAME/$RECORD_FILE_NAME")
    private val legacyRecordFile =
        File(legacyConfigurationDirectory, "$CONTROL_DIRECTORY_NAME/$RECORD_FILE_NAME")
    private val lineageStore: LineageStorage = lineageStorage
        ?: AndroidLineageStorage(File(recordFile.parentFile, LINEAGE_FILE_NAME))
    private val log: LogSink = logSink ?: object : LogSink {
        override fun info(event: String, fields: Map<String, Any>) = logger.info(event, fields)
        override fun warn(event: String, fields: Map<String, Any>) = logger.warn(event, fields)
    }

    init {
        migrateLegacyRecord()
    }

    // detekt: boundary - any migration failure leaves the legacy record in place and auth fails closed
    @Suppress("TooGenericExceptionCaught")
    private fun migrateLegacyRecord() {
        try {
            if (recordFile.exists() || !legacyRecordFile.isFile) return
            val parent = recordFile.parentFile ?: return
            if (!parent.exists() && !parent.mkdirs()) return
            legacyRecordFile.copyTo(recordFile, overwrite = false)
            legacyRecordFile.delete()
            File(legacyRecordFile.path + ".bak").delete()
            File(legacyRecordFile.path + ".new").delete()
            log.info("remote_auth_record_migrated", mapOf("from" to "shared_storage"))
        } catch (_: Exception) {
            // Migration failure leaves the legacy record in place; auth still
            // fails closed below until a password is set from the phone.
        }
    }

    private val lockFile = File(recordFile.parentFile, "$RECORD_FILE_NAME.lock")
    private val attenuationCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    private sealed interface Caller {
        val isOwner: Boolean
        val access: DikcizRemoteAccess?
        val label: String
        data object Phone : Caller {
            override val isOwner = true
            override val access: DikcizRemoteAccess? = null
            override val label = ACTOR_PHONE
        }
        data class Remote(override val access: DikcizRemoteAccess) : Caller {
            override val isOwner: Boolean get() = access.isOwner
            override val label: String get() = access.id
        }
    }

    /**
     * Upgrade stamping (R3): first T1a run stamps every pre-existing
     * token owner-created at the upgrade epoch, written and fsynced
     * before token administration proceeds. Failure returns null:
     * token-admin mutations fail closed, ordinary grants continue.
     */
    // detekt: boundary - any lineage read/write failure logs token_lineage_unavailable and returns null (mutations fail closed)
    @Suppress("TooGenericExceptionCaught")
    private fun ensureLineage(record: AuthRecord): DikcizTokenLineageStore.State? {
        return try {
            val existing = lineageStore.read()
            if (existing != null) {
                val tokenIds = record.tokens.map(TokenRecord::id).toSet()
                val pruned = existing.rows.filter { it.tokenId in tokenIds }
                if (pruned.size != existing.rows.size) {
                    val state = existing.copy(rows = pruned)
                    lineageStore.write(state)
                    state
                } else existing
            } else {
                val now = System.currentTimeMillis()
                val state = DikcizTokenLineageStore.State(
                    epoch = now,
                    rows = record.tokens.map { DikcizTokenLineageRow(it.id, null, committed = true, createdAt = now) },
                )
                lineageStore.write(state)
                state
            }
        } catch (_: Exception) {
            log.warn("token_lineage_unavailable", emptyMap())
            null
        }
    }

    private fun linkAttenuated(child: TokenRecord, parent: TokenRecord): Boolean {
        val key = listOf(
            child.permissions.sorted().joinToString(","), child.rules.toString(),
            parent.permissions.sorted().joinToString(","), parent.rules.toString(),
        ).joinToString("|")
        return attenuationCache.computeIfAbsent(key) {
            DikcizTokenAttenuation.grantsAttenuated(parent.permissions, parent.rules, child.permissions, child.rules)
        }
    }

    private fun effectiveState(
        record: AuthRecord,
        rows: List<DikcizTokenLineageRow>,
        token: TokenRecord,
    ): DikcizTokenAttenuation.EffectiveState {
        // A token whose lineage row never committed is a crash
        // between the lineage intent and its commit (pairing
        // included): fail closed until the owner revokes or
        // re-grants it, never silently owner-created.
        val ownRow = rows.firstOrNull { it.tokenId == token.id }
        if (ownRow != null && !ownRow.committed) {
            return DikcizTokenAttenuation.EffectiveState(
                false, REASON_LINEAGE_UNCOMMITTED,
            )
        }
        val byId = record.tokens.associateBy(TokenRecord::id)
        return DikcizTokenAttenuation.effectiveState(
            token.id,
            record.tokens.associate { it.id to it.enabled },
            rows,
        ) { childId, parentId ->
            val child = byId[childId]
            val parent = byId[parentId]
            child != null && parent != null && linkAttenuated(child, parent)
        }
    }

    private fun accessFor(record: AuthRecord, rows: List<DikcizTokenLineageRow>, token: TokenRecord): DikcizRemoteAccess {
        val rates = record.tokens.associate { it.id to it.rules.requestsPerMinute }
        // Shared set = subtree of nearest finite ancestor (siblings share).
        val (aggregateRate, aggregateIds) =
            DikcizTokenAttenuation.aggregateBucket(token.id, rows, rates)
        return DikcizRemoteAccess(
            token.id, token.name, token.permissions, token.rules,
            aggregateRequestsPerMinute = aggregateRate,
            aggregateTokenIds = aggregateIds,
            createdAt = token.createdAt,
        ) {
            locked {
                val current = readState().record
                val present = current?.tokens?.find { it.id == token.id }
                if (current?.let { materializeExpired(it) }?.isEffectivelyEnabled(clock()) != true ||
                    present != token || !token.rules.isActive()
                ) {
                    false
                } else {
                    val currentRows = ensureLineage(current)?.rows.orEmpty()
                    effectiveState(current, currentRows, token).enabled
                }
            }
        }
    }

    private fun <T> locked(write: Boolean = false, action: () -> T): T = synchronized(RECORD_LOCK) {
        // Reentrant on the holding thread: credential currency
        // checks (DikcizRemoteAccess.isCurrent) re-enter locked()
        // from inside executeRemoteCommand's write lock. The
        // synchronized RECORD_LOCK already allows that; a second
        // FileChannel.lock() from the same JVM does not
        // (OverlappingFileLockException off-device, and flock
        // semantics on-device are not a contract to rely on).
        // The outer lock still excludes other processes.
        if (LOCK_DEPTH.get() > 0) return@synchronized action()
        if (!write && !recordExists()) return@synchronized action()
        val parent = recordFile.parentFile
            ?: throw DikcizRemoteAccessAuthException(ERROR_RECORD_WRITE, MESSAGE_RECORD_WRITE_FAILED)
        if (!parent.exists() && !parent.mkdirs()) {
            throw DikcizRemoteAccessAuthException(ERROR_RECORD_WRITE, MESSAGE_RECORD_WRITE_FAILED)
        }
        FileOutputStream(lockFile, true).channel.use { channel ->
            channel.lock().use {
                LOCK_DEPTH.set(LOCK_DEPTH.get() + 1)
                try {
                    action()
                } finally {
                    LOCK_DEPTH.set(LOCK_DEPTH.get() - 1)
                }
            }
        }
    }

    private fun recordExists() = recordFile.exists() ||
        File(recordFile.path + ".bak").exists() || File(recordFile.path + ".new").exists()

    fun status(): DikcizRemoteAccessAuthStatus = locked {
        readState().record?.let { materializeExpired(it) }
        readState().status(recordFile.absolutePath, clock())
    }

    /**
     * Timed enablement: a window whose deadline has passed is a
     * pause. The first observation under the record lock
     * materialises it (persisted enabled=false, deadline
     * cleared) so a later clock rollback cannot revive it, and
     * restarts listeners/tsnet exactly like a manual pause.
     * Returns the record as it stands after materialisation.
     * Callers must hold [locked].
     */
    private fun materializeExpired(record: AuthRecord): AuthRecord {
        if (!record.enabled || record.enabledUntil == 0L ||
            clock() < record.enabledUntil
        ) {
            return record
        }
        val paused = record.copy(enabled = false, enabledUntil = 0)
        writeRecord(paused)
        log.info(EVENT_REMOTE_AUTH_EXPIRED, mapOf(FIELD_ACTOR to ACTOR_SYSTEM))
        restartCallback?.invoke()
        return paused
    }

    /**
     * Resolve a bearer credential exactly once per request.
     *
     * The owner-password bcrypt verify (cost 12) runs OUTSIDE
     * [locked]: holding the global record lock across it let any
     * unauthenticated peer with a syntactically valid bearer stall
     * every other auth check and the watchdog's status() for the
     * full verify duration, repeated per resolve. The snapshot
     * read and the grant both happen under the lock; only the
     * expensive verify is outside it. After a successful verify
     * the record identity is re-checked under the lock (still
     * enabled, same verifier) before granting, so a password
     * rotation or pause that lands during the verify rejects the
     * grant instead of honouring the stale snapshot. Token
     * digests are cheap SHA-256 and stay under the lock, where
     * lineage/effective-state evaluation already ran.
     */
    fun resolve(
        authorization: String?,
        sourceAddress: String? = null,
    ): DikcizRemoteAccess? {
        // Fail closed: no password configured, or auth disabled,
        // means no remote owner access at all. Headerless is
        // never owner.
        val secret = parseBearerPassword(authorization) ?: return null
        val record = locked { readState().record?.let { materializeExpired(it) } }
            ?: return null
        if (!record.isEffectivelyEnabled(clock())) return null
        val tokenId = TOKEN_PATTERN.matchEntire(secret)?.groupValues?.get(1)
        if (tokenId != null) {
            val tokenAccess = locked(write = true) {
                // Re-read under the lock: grant only against the
                // record as it stands now, never the snapshot.
                val current = readState().record?.let { materializeExpired(it) }
                    ?: return@locked null
                if (!current.isEffectivelyEnabled(clock())) return@locked null
                val existing = current.tokens.find { it.id == tokenId }
                if (existing != null) {
                    // An existing id never consults a pairing
                    // claim, even if the typed code fingerprints
                    // a different secret carrying the same id.
                    if (!existing.enabled || !existing.rules.isActive() ||
                        !digestMatches(existing.digest, secret)
                    ) {
                        return@locked null
                    }
                    val rows = ensureLineage(current)?.rows.orEmpty()
                    if (!effectiveState(current, rows, existing).enabled) {
                        return@locked null
                    }
                    return@locked accessFor(current, rows, existing)
                }
                consumePairingClaim(current, tokenId, secret, sourceAddress)
            }
            if (tokenAccess != null) return tokenAccess
            // While a pairing claim is pending, a token-shaped
            // secret that matched no live token and did not
            // claim is a pairing probe (or a wrong code), not
            // an owner login: refuse it without the cost-12
            // owner bcrypt verify, which the client's polling
            // would otherwise burn on every probe. A normal
            // (non-token-shaped) owner password is unaffected,
            // and the fall-through below resumes once no
            // claim is pending.
            if (pairingClaimPending()) return null
            // Fall through to the owner verify, as before: a
            // token-shaped secret that matches no live token may
            // still be the owner password.
        }
        if (!verifies(record, secret)) return null
        return locked {
            val current = readState().record?.let { materializeExpired(it) }
                ?: return@locked null
            if (!current.isEffectivelyEnabled(clock()) ||
                current.verifier != record.verifier
            ) {
                return@locked null
            }
            ownerAccess(current)
        }
    }

    private fun ownerAccess(record: AuthRecord): DikcizRemoteAccess =
        DikcizRemoteAccess(OWNER_ID, "Owner", setOf(DikcizRemotePolicy.OWNER)) {
            locked {
                val current = readState().record?.let { materializeExpired(it) }
                current != null && current.isEffectivelyEnabled(clock()) &&
                    current.verifier == record.verifier
            }
        }

    /**
     * Remote auth administration. [verifiedAccess] is the access
     * the transport already resolved for this request; when it is
     * absent the credential is resolved here, before the write
     * lock is taken, so bcrypt never runs under it. Either way
     * the caller's currency is re-checked under the write lock
     * against the record being mutated, and the capability check
     * (requireCommand: currency + grant + rules) runs there too,
     * exactly where the old in-lock re-resolve enforced them.
     */
    fun executeRemoteCommand(
        commandType: String,
        authorization: String?,
        request: JSONObject = JSONObject(),
        verifiedAccess: DikcizRemoteAccess? = null,
    ): JSONObject {
        if (commandType == DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_STATUS) {
            return status().toJson()
        }
        val access = verifiedAccess ?: resolve(authorization)
            ?: throw DikcizRemoteAccessAuthException(ERROR_AUTH_REQUIRED, MESSAGE_AUTH_REQUIRED)
        return locked(write = true) {
            try {
                access.requireCurrent()
            } catch (exception: DikcizAutomationRequestException) {
                throw DikcizRemoteAccessAuthException(
                    ERROR_AUTH_REQUIRED, MESSAGE_AUTH_REQUIRED,
                ).apply { initCause(exception) }
            }
            if (commandType == DikcizRemotePolicy.TYPE_INFO) {
                return@locked access.toJson()
            }
            access.requireCommand(commandType, request)
            if (commandType == DikcizRemotePolicy.TYPE_TOKENS) {
                return@locked manageTokens(request, Caller.Remote(access))
            }
            val record = requireValidRecord()
            val enabled = when (commandType) {
                DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_ENABLE -> true
                DikcizAutomationControlPlane.TYPE_REMOTE_AUTH_DISABLE -> false
                else -> throw DikcizRemoteAccessAuthException(ERROR_UNKNOWN_COMMAND, MESSAGE_UNKNOWN_COMMAND)
            }
            // Pausing (enabled=false) keeps every token intact:
            // resolve() fails closed while disabled, so no caller
            // gains access and no credential is destroyed. Only
            // clearing the record (which deletes the tokens with
            // it) still requires revoking them first. The actor
            // is the already-verified caller, captured before the
            // write flips enabled=false.
            // Optional timed window on enable only. Absent means
            // indefinite, exactly the pre-timer semantics; a
            // deadline on disable is rejected rather than ignored
            // so no caller believes a pause is timed.
            val durationMinutes = if (request.has(KEY_DURATION_MINUTES)) {
                if (!enabled) {
                    throw DikcizRemoteAccessAuthException(
                        ERROR_UNKNOWN_COMMAND, MESSAGE_DURATION_ON_DISABLE,
                    )
                }
                DikcizNativeCommands.strictInteger(
                    request.opt(KEY_DURATION_MINUTES), 1, MAXIMUM_DURATION_MINUTES,
                )
            } else {
                0L
            }
            val updated = record.copy(
                enabled = enabled,
                enabledUntil = if (enabled && durationMinutes > 0) {
                    clock() + durationMinutes * MILLIS_PER_MINUTE
                } else {
                    0
                },
            )
            writeRecord(updated)
            log.info(EVENT_REMOTE_AUTH_CHANGED, mapOf(FIELD_ACTOR to access.id, FIELD_ENABLED to enabled))
            restartCallback?.invoke()
            RecordState.Valid(updated).status(recordFile.absolutePath, clock()).toJson()
        }
    }


    /**
     * C2: the owner typed a client's pairing code on this
     * phone and chose its name, grants and duration. Holds at
     * most one claim, in memory only, for ten minutes; a new
     * claim replaces the old and process death loses it. The
     * code itself is never stored or logged, only a hash of
     * its fingerprint body. With no record yet, an enabled
     * record is created whose verifier is for a random
     * password that is then discarded, so password login
     * stays impossible until the owner sets a password and
     * only the paired bearer token can log in.
     */
    fun beginPairingClaim(
        codeInput: String,
        name: String,
        permissions: Set<String>,
        durationMs: Long,
        replaceTokenId: String? = null,
    ): DikcizPairingState.Waiting {
        if (!pairingEnabled()) {
            throw DikcizRemoteAccessAuthException(
                ERROR_PAIRING_DISABLED,
                "Pairing is turned off on this phone",
            )
        }
        if (!powerModeOn()) {
            throw DikcizRemoteAccessAuthException(
                ERROR_PAIRING_DISABLED,
                "Power mode is off on this phone",
            )
        }
        val normalized = FrecencyPairCode.normalize(codeInput)
        if (normalized == null || !FrecencyPairCode.hasValidCheck(normalized)) {
            throw DikcizRemoteAccessAuthException(
                ERROR_PAIRING_CHECK_CODE, "Check the code",
            )
        }
        val trimmedName = name.trim()
        try {
            DikcizRemotePolicy.validateName(trimmedName)
        } catch (exception: DikcizAutomationRequestException) {
            throw DikcizRemoteAccessAuthException(
                ERROR_PAIRING_INVALID,
                exception.message ?: "Choose a name for this client",
            ).apply { initCause(exception) }
        }
        val grants = try {
            DikcizRemotePolicy.permissionSet(JSONArray(permissions.toList()))
        } catch (exception: DikcizAutomationRequestException) {
            throw DikcizRemoteAccessAuthException(
                ERROR_PAIRING_INVALID,
                exception.message ?: "Choose what this client may do",
            ).apply { initCause(exception) }
        }
        if (!DikcizPairingChoice.grantsAllowed(grants)) {
            throw DikcizRemoteAccessAuthException(
                ERROR_PAIRING_INVALID,
                "Pairing cannot grant owner, shell, file, " +
                    "whole-configuration, backup, token or " +
                    "policy management, bridge or " +
                    "administration access",
            )
        }
        if (durationMs !in 1..MAXIMUM_PAIRING_DURATION_MS) {
            throw DikcizRemoteAccessAuthException(
                ERROR_PAIRING_INVALID,
                "Choose how long this client may connect",
            )
        }
        if (replaceTokenId != null &&
            !Regex("[a-f0-9]{16}").matches(replaceTokenId)
        ) {
            throw DikcizRemoteAccessAuthException(
                ERROR_PAIRING_INVALID, "Access token not found",
            )
        }
        // Validate against the record as it stands before
        // creating anything: a failed begin must leave no
        // orphan record behind (a created record is enabled
        // with a discarded-password verifier, so creating
        // one for a claim that then fails validation would
        // silently configure remote access). The discarded
        // password is hashed only when no record exists,
        // outside the lock; hashing it on every Connect tap
        // burned a cost-12 bcrypt for nothing.
        fun validateAgainst(record: AuthRecord?) {
            if (record != null &&
                !record.isEffectivelyEnabled(clock())
            ) {
                throw DikcizRemoteAccessAuthException(
                    ERROR_PAIRING_DISABLED,
                    "Remote access is paused. Resume it before " +
                        "connecting a client",
                )
            }
            if (replaceTokenId != null) {
                val replaced = record?.tokens
                    ?.find { it.id == replaceTokenId }
                if (replaced == null ||
                    DikcizRemotePolicy.OWNER !in replaced.permissions
                ) {
                    throw DikcizRemoteAccessAuthException(
                        ERROR_PAIRING_INVALID,
                        "Only a full-owner token can be replaced " +
                            "this way",
                    )
                }
            }
        }
        fun discardedVerifier(): String {
            val discarded = java.util.Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                    ByteArray(TOKEN_SECRET_BYTES)
                        .also(RANDOM::nextBytes),
                ).toCharArray()
            return try {
                BCrypt.withDefaults()
                    .hashToString(BCRYPT_COST, discarded)
            } finally {
                discarded.fill(PASSWORD_CLEAR_CHARACTER)
            }
        }
        val recordMissing = locked(write = true) {
            when (val state = readState()) {
                RecordState.Missing -> {
                    validateAgainst(null)
                    true
                }
                RecordState.Invalid ->
                    throw DikcizRemoteAccessAuthException(
                        ERROR_RECORD_INVALID,
                        MESSAGE_RECORD_INVALID,
                    )
                is RecordState.Valid -> {
                    validateAgainst(
                        materializeExpired(state.record),
                    )
                    false
                }
            }
        }
        val hashedVerifier =
            if (recordMissing) discardedVerifier() else null
        val waiting = locked(write = true) {
            val record = when (val state = readState()) {
                RecordState.Missing -> {
                    // Re-validate before creating: the record
                    // may have been deleted since the peek,
                    // and a replace claim against a missing
                    // record must not create an orphan.
                    validateAgainst(null)
                    val created = AuthRecord(
                        enabled = true,
                        // Null only if the record vanished
                        // between peek and lock; hashing under
                        // the lock in that race is the price of
                        // not hashing on every begin.
                        verifier = hashedVerifier
                            ?: discardedVerifier(),
                        tokens = emptyList(),
                    )
                    writeRecord(created)
                    created
                }
                RecordState.Invalid ->
                    throw DikcizRemoteAccessAuthException(
                        ERROR_RECORD_INVALID,
                        MESSAGE_RECORD_INVALID,
                    )
                is RecordState.Valid ->
                    materializeExpired(state.record)
            }
            validateAgainst(record)
            val claim = PairingClaim(
                recordPath = recordFile.absolutePath,
                bodyHash = FrecencyPairCode.bodyHash(
                    normalized.substring(
                        0, FrecencyPairCode.BODY_CHARACTERS,
                    ),
                ),
                name = trimmedName,
                permissions = grants,
                durationMs = durationMs,
                claimExpiresAt = clock() + PAIRING_CLAIM_MS,
                replaceTokenId = replaceTokenId,
            )
            synchronized(PAIRING_LOCK) {
                pairingClaim = claim
                pairingConnected = null
            }
            DikcizPairingState.Waiting(claim.name, claim.claimExpiresAt)
        }
        restartCallback?.invoke()
        return waiting
    }

    /** What the pairing screen should show for this record. */
    fun pairingState(): DikcizPairingState = synchronized(PAIRING_LOCK) {
        val claim = pairingClaim
        if (claim != null && claim.recordPath == recordFile.absolutePath) {
            if (clock() < claim.claimExpiresAt) {
                return@synchronized DikcizPairingState.Waiting(
                    claim.name, claim.claimExpiresAt,
                )
            }
            pairingClaim = null
        }
        val connected = pairingConnected
        if (connected != null &&
            connected.recordPath == recordFile.absolutePath
        ) {
            DikcizPairingState.Connected(
                connected.name, connected.tokenId,
                connected.sourceAddress, connected.connectedAt,
            )
        } else {
            DikcizPairingState.Idle
        }
    }

    /** A live claim for this record is waiting to be claimed. */
    private fun pairingClaimPending(): Boolean =
        synchronized(PAIRING_LOCK) {
            val claim = pairingClaim
            claim != null &&
                claim.recordPath == recordFile.absolutePath &&
                clock() < claim.claimExpiresAt
        }

    /** Cancel a pending claim; a connected client is kept. */
    fun cancelPairingClaim() {
        synchronized(PAIRING_LOCK) {
            if (pairingClaim?.recordPath == recordFile.absolutePath) {
                pairingClaim = null
            }
        }
    }

    /** Forget the connected notice without revoking. */
    fun dismissPairingConnected() {
        synchronized(PAIRING_LOCK) {
            if (pairingConnected?.recordPath == recordFile.absolutePath) {
                pairingConnected = null
            }
        }
    }

    /**
     * Disconnect the client the pairing screen is showing:
     * revoke its token. This is the owner's remedy when the
     * phone says connected and their client says it is not.
     */
    fun disconnectPairing(): Boolean {
        val connected = synchronized(PAIRING_LOCK) {
            val current = pairingConnected
            if (current?.recordPath == recordFile.absolutePath) {
                pairingConnected = null
                current
            } else {
                null
            }
        } ?: return false
        return try {
            tokenCommandFromPhone(
                JSONObject().put(KEY_ACTION, ACTION_REVOKE)
                    .put(KEY_ID, connected.tokenId),
            )
            true
        // detekt: boundary - already revoked or record gone means disconnected
        } catch (_: DikcizRemoteAccessAuthException) {
            // detekt: boundary - already revoked or record gone means disconnected
            // Already revoked or record gone: disconnected.
            false
        }
    }

    /**
     * One-tap Extend 30 days from the token manager: only the
     * expiry date moves, from the later of now and the
     * current expiry, so the owner's own client never has to
     * pair again. Name, grants, enabled state and rate stay.
     */
    fun extendTokenFromPhone(tokenId: String): JSONObject =
        locked(write = true) {
            val record = requireValidRecord()
            val index = record.tokens.indexOfFirst { it.id == tokenId }
            if (index < 0) {
                throw DikcizRemoteAccessAuthException(
                    "remote_token_not_found", "Access token not found",
                )
            }
            val previous = record.tokens[index]
            if (previous.rules.expiresAt == 0L) {
                throw DikcizRemoteAccessAuthException(
                    ERROR_PAIRING_INVALID,
                    "This token does not expire",
                )
            }
            val extended = previous.copy(
                rules = previous.rules.copy(
                    expiresAt = maxOf(clock(), previous.rules.expiresAt) +
                        EXTEND_MS,
                ),
            )
            val updated = record.tokens.toMutableList()
                .also { it[index] = extended }
            val updatedRecord = record.copy(tokens = updated)
            writeRecord(updatedRecord)
            val rows = ensureLineage(updatedRecord)?.rows.orEmpty()
            log.info(
                "remote_token_changed",
                mapOf(
                    FIELD_ACTOR to ACTOR_PHONE,
                    KEY_ACTION to "extend",
                    KEY_ID to extended.id,
                    KEY_PERMISSIONS to extended.permissions.sorted(),
                    FIELD_ENABLED to extended.enabled,
                ),
            )
            JSONObject().put(KEY_ACTION, "extend")
                .put("item", metadata(updatedRecord, rows, extended))
        }

    /**
     * First ordinary login with a client-made secret whose
     * fingerprint matches the pending claim. Caller holds the
     * record write lock and has already established that no
     * stored token carries this id, the record is effectively
     * enabled, and the secret is token-shaped. Lineage intent
     * is durable before the token record, then committed, in
     * the same order as ACTION_CREATE; any failure leaves no
     * usable token.
     *
     * Cancel, the pairing/power switches and claim expiry do
     * not take the record lock, so they can land while the
     * lineage intent write is in flight. The claim identity,
     * both gates and the expiry are therefore re-checked
     * under [PAIRING_LOCK] immediately before the record
     * write, and that lock is held through the lineage
     * commit, so a cancel serialises either before the
     * re-check (the login aborts, no token) or after the
     * commit (the client is connected). The gates and expiry
     * are checked again after the record write: if they
     * flipped during it, or the lineage commit fails, the
     * original record is restored, so a replaced full-owner
     * token keeps working until the new login has actually
     * succeeded and is never revoked for a pairing that
     * failed. Replacing at the token limit is net-zero and
     * allowed; adding beyond it is not.
     */
    // detekt: boundary - any lineage/record write failure fails the login closed and leaves no usable token
    @Suppress("TooGenericExceptionCaught")
    private fun consumePairingClaim(
        record: AuthRecord,
        tokenId: String,
        secret: String,
        sourceAddress: String?,
    ): DikcizRemoteAccess? {
        if (!pairingEnabled() || !powerModeOn()) return null
        val claim = synchronized(PAIRING_LOCK) { pairingClaim }
            ?: return null
        if (claim.recordPath != recordFile.absolutePath) return null
        if (clock() >= claim.claimExpiresAt) {
            cancelPairingClaim()
            return null
        }
        if (!FrecencyPairCode.bodiesMatch(claim.bodyHash, secret)) {
            return null
        }
        val replaced = claim.replaceTokenId?.let { replaceId ->
            record.tokens.find { it.id == replaceId }
        }
        if (replaced != null &&
            DikcizRemotePolicy.OWNER !in replaced.permissions
        ) {
            // The token the owner chose to replace is no
            // longer a full-owner token; the claim's intent
            // is stale, so fail closed and keep the claim
            // for the owner to cancel.
            return null
        }
        // Net-zero replace at the limit is allowed: the swap
        // write below removes the replaced token as it adds
        // the new one, so the record never exceeds the cap.
        val netTokens = record.tokens.size -
            if (replaced != null) 1 else 0
        if (netTokens >= MAXIMUM_TOKENS) return null
        val lineage = ensureLineage(record) ?: return null
        val now = clock()
        val token = TokenRecord(
            tokenId, claim.name, claim.permissions, true, now,
            digest(secret),
            DikcizTokenRules(expiresAt = now + claim.durationMs),
        )
        var lineageRows = lineage.rows.filter { it.tokenId != tokenId } +
            DikcizTokenLineageRow(
                tokenId, null, committed = false, createdAt = now,
            )
        try {
            lineageStore.write(lineage.copy(rows = lineageRows))
        // detekt: boundary - lineage intent failure fails the pairing login closed
        } catch (_: Exception) {
            log.warn("token_lineage_unavailable", emptyMap())
            return null
        }
        // Re-check under PAIRING_LOCK and hold it through the
        // record write and lineage commit (see the doc
        // comment): cancel, switch-off and expiry landing
        // during the intent write abort the login here,
        // before any token record exists.
        val access = synchronized(PAIRING_LOCK) {
            fun claimStillLive(): Boolean =
                pairingClaim === claim &&
                    claim.recordPath == recordFile.absolutePath &&
                    clock() < claim.claimExpiresAt &&
                    pairingEnabled() && powerModeOn()
            if (!claimStillLive()) {
                if (pairingClaim === claim &&
                    clock() >= claim.claimExpiresAt
                ) {
                    pairingClaim = null
                }
                return@synchronized null
            }
            val updatedTokens = record.tokens
                .filter { it.id != claim.replaceTokenId } + token
            val updatedRecord = record.copy(tokens = updatedTokens)
            try {
                writeRecord(updatedRecord)
            // detekt: boundary - record write failure leaves no token and keeps the claim for retry
            } catch (_: Exception) {
                // Prepared lineage without a token is pruned
                // on the next lineage read; the claim stays
                // for a retry inside its ten minutes, and a
                // replaced token was never touched.
                return@synchronized null
            }
            lineageRows = lineageRows.map { row ->
                if (row.tokenId == tokenId) {
                    row.copy(committed = true)
                } else {
                    row
                }
            }
            val committed = claimStillLive() && try {
                lineageStore.write(lineage.copy(rows = lineageRows))
                true
            // detekt: boundary - lineage commit failure restores the original record below
            } catch (_: Exception) {
                log.warn("token_lineage_unavailable", emptyMap())
                false
            }
            if (!committed) {
                // The new login has not succeeded, so restore
                // the original record exactly: a replaced
                // full-owner token keeps working and the
                // uncommitted new token is removed. The claim
                // is cleared either way, because the new id
                // may now exist in the record (when the
                // restore itself fails) and an existing id
                // never consults a claim again.
                try {
                    writeRecord(record)
                // detekt: boundary - restore failure leaves the new token uncommitted and fail-closed
                } catch (_: Exception) {
                    log.warn(
                        "token_lineage_unavailable", emptyMap(),
                    )
                }
                if (pairingClaim === claim) pairingClaim = null
                return@synchronized null
            }
            pairingClaim = null
            pairingConnected = PairingConnected(
                recordPath = recordFile.absolutePath,
                name = claim.name,
                tokenId = tokenId,
                sourceAddress = sourceAddress,
                connectedAt = now,
            )
            accessFor(updatedRecord, lineageRows, token)
        }
        if (access != null) {
            log.info(
                EVENT_REMOTE_PAIRING_CONNECTED,
                mapOf(
                    FIELD_ACTOR to ACTOR_PHONE,
                    KEY_ACTION to "pair",
                    KEY_ID to tokenId,
                    KEY_PERMISSIONS to claim.permissions.sorted(),
                    FIELD_ENABLED to true,
                ),
            )
        }
        return access
    }

    fun tokenCommandFromPhone(request: JSONObject): JSONObject = locked(write = true) {
        manageTokens(request, Caller.Phone)
    }

    private fun metadata(
        record: AuthRecord,
        rows: List<DikcizTokenLineageRow>,
        token: TokenRecord,
    ): JSONObject {
        val row = rows.firstOrNull { it.tokenId == token.id }
        val effective = effectiveState(record, rows, token)
        return token.metadata()
            .put("parentId", row?.parentId ?: JSONObject.NULL)
            .put("lineageMissing", row == null || !row.committed)
            .put("effectiveEnabled", effective.enabled)
            .put("disabledReason", effective.reason ?: JSONObject.NULL)
    }

    private fun manageTokens(request: JSONObject, caller: Caller): JSONObject {
        DikcizNativeCommands.validate(DikcizRemotePolicy.TYPE_TOKENS, request, envelope = true)
        val action = request.getString(KEY_ACTION)
        if (action == ACTION_CATALOG && caller.isOwner) {
            return JSONObject().put(KEY_PERMISSIONS, DikcizRemotePolicy.catalogue())
        }
        val record = requireValidRecord()
        val lineage = ensureLineage(record)
        val rows = lineage?.rows.orEmpty()
        if (action == ACTION_CATALOG) {
            // Scoped callers see only grants they could actually delegate.
            val catalogue = DikcizRemotePolicy.catalogue()
            val access = caller.access!!
            val delegable = JSONArray()
            for (index in 0 until catalogue.length()) {
                val grant = catalogue.getJSONObject(index)
                val grantId = grant.getString(KEY_ID)
                // Probe with the parent's own rules as the child rules:
                // a restricted parent (SMS allowlist, expiry, rate) can
                // delegate a grant to a child carrying those same rules,
                // so probing with unrestricted child rules would wrongly
                // empty the catalogue.
                if (DikcizTokenAttenuation.grantsAttenuated(
                        access.permissions, access.rules, setOf(grantId), access.rules,
                    )
                ) delegable.put(grant)
            }
            return JSONObject().put(KEY_PERMISSIONS, delegable)
        }
        val callerDescendants = caller.access?.let { DikcizTokenAttenuation.descendants(rows, it.id) }.orEmpty()
        val callerLineageMissing = caller.access?.let { access ->
            rows.none { it.tokenId == access.id && it.committed }
        } ?: false
        fun visible(token: TokenRecord): Boolean = when {
            caller.isOwner -> true
            callerLineageMissing -> token.id == caller.access!!.id
            else -> token.id == caller.access!!.id || token.id in callerDescendants
        }
        if (action == ACTION_LIST) {
            return JSONObject().put(
                KEY_TOKENS,
                JSONArray(record.tokens.filter(::visible).map { metadata(record, rows, it) }),
            )
        }
        // While paused, the phone owner may still administer
        // tokens (e.g. revoke before clearing); remote callers
        // cannot resolve at all while disabled, so this opens
        // nothing remotely.
        if (!record.enabled && caller !is Caller.Phone) throw DikcizRemoteAccessAuthException(
            ERROR_AUTH_REQUIRED, "Enable owner authentication before managing tokens",
        )
        if (action == ACTION_SELF_DISABLE) {
            return selfDisable(record, rows, caller)
        }
        if (lineage == null) throw DikcizRemoteAccessAuthException(
            ERROR_LINEAGE_UNAVAILABLE,
            "Token lineage could not be stamped; token administration is disabled until storage recovers",
        )
        if (callerLineageMissing && action == ACTION_CREATE) throw DikcizRemoteAccessAuthException(
            ERROR_LINEAGE_MISSING,
            "This token has no lineage record and cannot administer other tokens; the owner must adopt or revoke it",
        )
        var createdSecret: String? = null
        var changed: TokenRecord? = null
        var lineageRows = rows
        val updated = record.tokens.toMutableList()
        when (action) {
            ACTION_CREATE -> {
                if (updated.size >= MAXIMUM_TOKENS) throw DikcizRemoteAccessAuthException(
                    "remote_token_limit", "At most $MAXIMUM_TOKENS access tokens may be configured",
                )
                var id: String
                do { id = randomHex(TOKEN_ID_BYTES) } while (updated.any { it.id == id })
                val permissions = DikcizRemotePolicy.permissionSet(request.getJSONArray(KEY_PERMISSIONS))
                val rules = DikcizTokenRules.parse(request)
                if (!caller.isOwner) {
                    val access = caller.access!!
                    if (!DikcizTokenAttenuation.grantsAttenuated(
                            access.permissions, access.rules, permissions, rules,
                        )
                    ) throw DikcizRemoteAccessAuthException(
                        ERROR_ATTENUATION,
                        "A token may only delegate authority it holds itself, with rules at least as strict",
                    )
                }
                // Creation ordering: lineage intent (prepared) is durable
                // before the auth record exists, then committed. A crash
                // leaves prepared-without-token (pruned) or
                // token-without-committed-lineage (fail-closed), never a
                // silently owner-created token.
                lineageRows = rows + DikcizTokenLineageRow(
                    id, caller.access?.takeUnless { it.isOwner }?.id, committed = false,
                    createdAt = System.currentTimeMillis(),
                )
                lineageStore.write(lineage.copy(rows = lineageRows))
                createdSecret = "dkt1.$id." + java.util.Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(ByteArray(TOKEN_SECRET_BYTES).also(RANDOM::nextBytes))
                changed = TokenRecord(
                    id, request.getString(KEY_NAME).trim(), permissions,
                    true, System.currentTimeMillis(), digest(createdSecret), rules,
                )
                updated.add(changed)
            }
            ACTION_UPDATE, ACTION_REVOKE, DikcizRemotePolicy.ACTION_ROTATE -> {
                val index = updated.indexOfFirst { it.id == request.getString(KEY_ID) }
                if (index < 0 || !visible(updated[index])) throw DikcizRemoteAccessAuthException(
                    "remote_token_not_found", "Access token not found",
                )
                val previous = updated[index]
                if (action == DikcizRemotePolicy.ACTION_ROTATE && !caller.isOwner &&
                    previous.id != caller.access!!.id
                ) {
                    // Rotating a descendant hands the ancestor the new
                    // secret: impersonation of the descendant identity
                    // (audit actor, SMS subset). Non-owner rotate is
                    // self-only; revoke/disable of descendants stays
                    // available as a kill switch.
                    throw DikcizRemoteAccessAuthException(
                        ERROR_ATTENUATION,
                        "A token may only rotate its own secret; revoke or disable a descendant instead",
                    )
                }
                if (action == ACTION_REVOKE) {
                    updated.removeAt(index)
                } else if (action == DikcizRemotePolicy.ACTION_ROTATE) {
                    createdSecret = "dkt1.${previous.id}." + java.util.Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(ByteArray(TOKEN_SECRET_BYTES).also(RANDOM::nextBytes))
                    changed = previous.copy(digest = digest(createdSecret))
                    updated[index] = changed
                } else {
                    val candidate = previous.copy(
                        name = if (request.has(KEY_NAME)) request.getString(KEY_NAME).trim() else previous.name,
                        permissions = if (request.has(KEY_PERMISSIONS)) {
                            DikcizRemotePolicy.permissionSet(request.getJSONArray(KEY_PERMISSIONS))
                        } else previous.permissions,
                        enabled = (if (request.has("enabled")) request.getBoolean("enabled") else previous.enabled) &&
                            (if (request.has(KEY_PERMISSIONS)) {
                                DikcizRemotePolicy.permissionSet(
                                    request.getJSONArray(KEY_PERMISSIONS),
                                ).isNotEmpty()
                            } else previous.permissions.isNotEmpty()),
                        rules = DikcizTokenRules.parse(request, previous.rules),
                        droppedPermissions = if (request.has(KEY_PERMISSIONS)) {
                            emptyList()
                        } else previous.droppedPermissions,
                    )
                    val parentId = rows.firstOrNull { it.tokenId == previous.id }?.parentId
                    val parent = parentId?.let { id -> record.tokens.firstOrNull { it.id == id } }
                    if (!caller.isOwner) {
                        // Self-update is attenuated against the parent, or
                        // against current grants for an owner-created token:
                        // it can never widen. Descendant updates are
                        // attenuated against their own parent chain.
                        val ceilingPermissions: Set<String>
                        val ceilingRules: DikcizTokenRules
                        when {
                            parent != null -> {
                                ceilingPermissions = parent.permissions
                                ceilingRules = parent.rules
                            }
                            previous.id == caller.access!!.id -> {
                                ceilingPermissions = previous.permissions
                                ceilingRules = previous.rules
                            }
                            else -> throw DikcizRemoteAccessAuthException(
                                ERROR_LINEAGE_MISSING,
                                "Descendant has no parent record; the owner must adopt or revoke it",
                            )
                        }
                        if (!DikcizTokenAttenuation.grantsAttenuated(
                                ceilingPermissions, ceilingRules, candidate.permissions, candidate.rules,
                            )
                        ) throw DikcizRemoteAccessAuthException(
                            ERROR_ATTENUATION,
                            "Updated authority must stay within the parent token's grants and rules",
                        )
                        if (candidate.enabled && parent != null &&
                            !effectiveState(record, rows, parent).enabled
                        ) throw DikcizRemoteAccessAuthException(
                            ERROR_ATTENUATION,
                            "A token cannot be enabled while its parent is effectively disabled",
                        )
                    } else if (parent != null &&
                        !DikcizTokenAttenuation.grantsAttenuated(
                            parent.permissions, parent.rules, candidate.permissions, candidate.rules,
                        )
                    ) {
                        // Owner adoption: widening a descendant beyond its
                        // parent (or after parent revocation) re-parents it
                        // to owner-created instead of leaving it silently
                        // effectively disabled.
                        lineageRows = rows.map { row ->
                            if (row.tokenId == previous.id) row.copy(parentId = null, committed = true) else row
                        }
                    } else if (caller.isOwner && parentId != null && parent == null) {
                        lineageRows = rows.map { row ->
                            if (row.tokenId == previous.id) row.copy(parentId = null, committed = true) else row
                        }
                    }
                    changed = candidate
                    updated[index] = changed
                }
            }
        }
        val updatedRecord = record.copy(tokens = updated)
        writeRecord(updatedRecord)
        if (action == DikcizRemotePolicy.ACTION_ROTATE && changed != null) {
            // T10 token lifecycle: rotation time lives in private
            // lifecycle state, never in the strict token record.
            runCatching { DikcizLifecycle.recordTokenRotation(changed.id) }
        }
        if (action == ACTION_CREATE && changed != null) {
            lineageRows = lineageRows.map { row ->
                if (row.tokenId == changed.id) row.copy(committed = true) else row
            }
            lineageStore.write(lineage.copy(rows = lineageRows))
        } else if (lineageRows != rows) {
            lineageStore.write(lineage.copy(rows = lineageRows))
        }
        log.info("remote_token_changed", mapOf(
            FIELD_ACTOR to caller.label, KEY_ACTION to action, KEY_ID to (changed?.id ?: request.optString(KEY_ID)),
            KEY_PERMISSIONS to changed?.permissions.orEmpty().sorted(), FIELD_ENABLED to (changed?.enabled ?: false),
        ))
        val visibleUpdated = updated.filter(::visible)
        return JSONObject().put(KEY_ACTION, action)
            .put(KEY_TOKENS, JSONArray(visibleUpdated.map { metadata(updatedRecord, lineageRows, it) })).apply {
                changed?.let { put("item", metadata(updatedRecord, lineageRows, it)) }
                createdSecret?.let { put(KEY_TOKEN, it) }
            }
    }

    /**
     * Self-disable kill switch. The caller comes from the
     * verified credential, never a request id, so it cannot be
     * aimed at another token. A token disables only its own
     * record (kept for owner re-enable; descendants become
     * effectively disabled through lineage). The owner
     * password has no token record, so its self-disable is the
     * global pause. The phone uses its switch/tile instead.
     * Runs even when lineage is unavailable: disabling the
     * caller's own record needs no lineage verdict.
     */
    private fun selfDisable(
        record: AuthRecord,
        rows: List<DikcizTokenLineageRow>,
        caller: Caller,
    ): JSONObject {
        val access = caller.access ?: throw DikcizRemoteAccessAuthException(
            ERROR_AUTH_REQUIRED,
            "selfDisable is for remote credentials; use the phone switch",
        )
        if (access.id == OWNER_ID) {
            val paused = record.copy(enabled = false, enabledUntil = 0)
            writeRecord(paused)
            log.info(
                EVENT_REMOTE_AUTH_CHANGED,
                mapOf(FIELD_ACTOR to access.id, FIELD_ENABLED to false),
            )
            restartCallback?.invoke()
            return JSONObject()
                .put(KEY_ACTION, ACTION_SELF_DISABLE)
                .put("paused", true)
                .put(
                    "status",
                    RecordState.Valid(paused)
                        .status(recordFile.absolutePath, clock()).toJson(),
                )
        }
        val index = record.tokens.indexOfFirst { it.id == access.id }
        if (index < 0) throw DikcizRemoteAccessAuthException(
            "remote_token_not_found", "Access token not found",
        )
        val disabled = record.tokens[index].copy(enabled = false)
        val updated = record.tokens.toMutableList()
            .also { it[index] = disabled }
        val updatedRecord = record.copy(tokens = updated)
        writeRecord(updatedRecord)
        log.info("remote_token_changed", mapOf(
            FIELD_ACTOR to caller.label, KEY_ACTION to ACTION_SELF_DISABLE,
            KEY_ID to disabled.id,
            KEY_PERMISSIONS to disabled.permissions.sorted(),
            FIELD_ENABLED to false,
        ))
        return JSONObject()
            .put(KEY_ACTION, ACTION_SELF_DISABLE)
            .put("item", metadata(updatedRecord, rows, disabled))
    }

    /**
     * T10 token lifecycle snapshot: visible tokens (owner: all;
     * scoped: self + descendants; phone: all) with expiry, lineage
     * and effective-enabled state. No digests or secrets.
     */
    fun tokenLifecycleSnapshot(
        caller: DikcizRemoteAccess?,
    ): List<JSONObject> = locked {
        val record = readState().record ?: return@locked emptyList()
        val rows = ensureLineage(record)?.rows.orEmpty()
        val descendants = caller?.takeUnless { it.isOwner }?.let {
            DikcizTokenAttenuation.descendants(rows, it.id)
        }.orEmpty()
        record.tokens.filter { token ->
            caller == null || caller.isOwner ||
                token.id == caller.id || token.id in descendants
        }.map { metadata(record, rows, it) }
    }

    /**
     * C4: ids of tokens still in force at [now] (present,
     * enabled, unexpired), for withdrawing category
     * proposals whose token expired, was disabled or was
     * revoked. Null when the record cannot be read, so
     * callers defer withdrawal instead of guessing.
     */
    fun liveTokenIds(now: Long): Set<String>? = locked {
        val record = readState().record ?: return@locked null
        record.tokens
            .filter { token ->
                token.enabled &&
                    (token.rules.expiresAt == 0L ||
                        token.rules.expiresAt > now)
            }
            .mapTo(mutableSetOf()) { it.id }
    }

    /**
     * T10: revoke expired tokens the caller may administer (owner/
     * phone: all expired; scoped: expired descendants, never self
     * implicitly). Returns revoked ids. Descendants of a pruned
     * token become effectively disabled (parent missing), exactly
     * as with an ordinary revoke; they are reported, not silently
     * deleted.
     */
    fun pruneExpiredTokens(
        caller: DikcizRemoteAccess?,
        onlyIds: Set<String>?,
    ): JSONObject = locked(write = true) {
        val record = requireValidRecord()
        // Phone (caller == null) may prune while paused;
        // remote callers cannot resolve while disabled anyway.
        if (!record.enabled && caller != null) throw DikcizRemoteAccessAuthException(
            ERROR_AUTH_REQUIRED,
            "Enable owner authentication before managing tokens",
        )
        val lineage = ensureLineage(record)
            ?: throw DikcizRemoteAccessAuthException(
                ERROR_LINEAGE_UNAVAILABLE,
                "Token lineage could not be stamped; token " +
                    "administration is disabled until storage recovers",
            )
        val rows = lineage.rows
        val descendants = caller?.takeUnless { it.isOwner }?.let {
            DikcizTokenAttenuation.descendants(rows, it.id)
        }.orEmpty()
        val now = System.currentTimeMillis()
        val pruned = record.tokens.filter { token ->
            token.rules.expiresAt in 1..now &&
                (onlyIds == null || token.id in onlyIds) &&
                (caller == null || caller.isOwner ||
                    token.id in descendants)
        }
        if (pruned.isNotEmpty()) {
            val prunedIds = pruned.map(TokenRecord::id).toSet()
            writeRecord(
                record.copy(
                    tokens = record.tokens.filter {
                        it.id !in prunedIds
                    },
                ),
            )
            log.info(
                "remote_tokens_pruned_expired",
                mapOf(
                    FIELD_ACTOR to (caller?.id ?: ACTOR_PHONE),
                    "count" to pruned.size,
                ),
            )
        }
        val orphaned = if (pruned.isEmpty()) {
            emptyList()
        } else {
            val prunedIds = pruned.map(TokenRecord::id).toSet()
            record.tokens.filter { it.id !in prunedIds }
                .filter { token ->
                    DikcizTokenAttenuation.descendants(rows, token.id)
                        .isEmpty() &&
                        rows.any {
                            it.tokenId == token.id &&
                                it.parentId in prunedIds
                        }
                }.map(TokenRecord::id)
        }
        JSONObject()
            .put(
                "prunedTokenIds",
                JSONArray(pruned.map(TokenRecord::id).sorted()),
            )
            .put("orphanedDescendantIds", JSONArray(orphaned.sorted()))
    }

    fun setPasswordFromPhone(password: CharArray) {
        try {
            if (!isValidPassword(password)) {
                throw DikcizRemoteAccessAuthException(ERROR_INVALID_PASSWORD, MESSAGE_INVALID_PASSWORD)
            }
            val verifier = BCrypt.withDefaults().hashToString(BCRYPT_COST, password)
            locked(write = true) {
                writeRecord(AuthRecord(enabled = true, verifier = verifier, tokens = readState().record?.tokens.orEmpty()))
            }
            log.info(EVENT_REMOTE_AUTH_CHANGED, mapOf(FIELD_ACTOR to ACTOR_PHONE, FIELD_ENABLED to true))
        } finally {
            password.fill(PASSWORD_CLEAR_CHARACTER)
        }
    }

    /**
     * Phone pause/resume. Disabling is a temporary pause, not
     * a revocation: tokens stay in the record untouched and
     * work again on resume, while resolve() refuses every
     * remote caller in between.
     */
    fun setEnabledFromPhone(
        enabled: Boolean,
        durationMs: Long = 0,
    ) = locked(write = true) {
        require(durationMs in 0..MAXIMUM_DURATION_MS) {
            "Timed window must be 0 to $MAXIMUM_DURATION_MS ms"
        }
        val record = requireValidRecord()
        writeRecord(
            record.copy(
                enabled = enabled,
                enabledUntil = if (enabled && durationMs > 0) {
                    clock() + durationMs
                } else {
                    0
                },
            ),
        )
        log.info(EVENT_REMOTE_AUTH_CHANGED, mapOf(FIELD_ACTOR to ACTOR_PHONE, FIELD_ENABLED to enabled))
    }

    // detekt: boundary - any delete failure converts to DikcizRemoteAccessAuthException
    @Suppress("TooGenericExceptionCaught")
    fun clearPasswordFromPhone() = locked(write = true) {
        if (!recordExists()) return@locked
        readState().record?.let { requireMayClear(it) }
        try {
            recordStorage.delete(recordFile)
            if (recordExists()) throw IllegalStateException(MESSAGE_CLEAR_FAILED)
        } catch (_: Exception) {
            throw DikcizRemoteAccessAuthException(ERROR_RECORD_WRITE, MESSAGE_CLEAR_FAILED)
        }
        cachedRecord = CachedRecord(
            recordFile.absolutePath, recordFingerprint(),
            RecordState.Missing,
        )
        synchronized(PAIRING_LOCK) {
            if (pairingClaim?.recordPath == recordFile.absolutePath) {
                pairingClaim = null
            }
            if (pairingConnected?.recordPath == recordFile.absolutePath) {
                pairingConnected = null
            }
        }
        log.info(EVENT_REMOTE_AUTH_CLEARED, mapOf(FIELD_ACTOR to ACTOR_PHONE))
    }

    /**
     * Clearing deletes the whole record, tokens included, so
     * it stays guarded: the owner revokes tokens explicitly
     * first instead of losing them as a side effect. Pausing
     * (setEnabledFromPhone / remoteAuthDisable) is not
     * clearing and never requires this.
     */
    private fun requireMayClear(record: AuthRecord) {
        if (record.tokens.isNotEmpty()) throw DikcizRemoteAccessAuthException(
            "remote_auth_tokens_exist", "Revoke every access token before clearing authentication (pausing keeps them)",
        )
    }

    private fun requireValidRecord(): AuthRecord = when (val state = readState()) {
        is RecordState.Valid -> materializeExpired(state.record)
        RecordState.Missing -> throw DikcizRemoteAccessAuthException(ERROR_PASSWORD_NOT_CONFIGURED, MESSAGE_PASSWORD_NOT_CONFIGURED)
        RecordState.Invalid -> throw DikcizRemoteAccessAuthException(ERROR_RECORD_INVALID, MESSAGE_RECORD_INVALID)
    }

    private fun verifies(record: AuthRecord, password: String): Boolean {
        verifyObserver()
        val passwordCharacters = password.toCharArray()
        return try {
            BCrypt.verifyer().verify(passwordCharacters, record.verifier).verified
        } catch (_: IllegalArgumentException) {
            false
        } finally {
            passwordCharacters.fill(PASSWORD_CLEAR_CHARACTER)
        }
    }

    private fun parseBearerPassword(authorization: String?): String? {
        if (authorization == null || authorization.length > MAXIMUM_AUTHORIZATION_CHARACTERS) {
            return null
        }
        val separator = authorization.indexOf(SPACE)
        if (separator <= 0 || authorization.indexOf(SPACE, separator + 1) >= 0) {
            return null
        }
        if (!authorization.substring(0, separator).equals(BEARER_SCHEME, ignoreCase = true)) {
            return null
        }
        val password = authorization.substring(separator + 1)
        val passwordCharacters = password.toCharArray()
        return try {
            password.takeIf { isValidPassword(passwordCharacters) }
        } finally {
            passwordCharacters.fill(PASSWORD_CLEAR_CHARACTER)
        }
    }

    private fun isValidPassword(password: CharArray): Boolean {
        if (password.size !in MINIMUM_PASSWORD_CHARACTERS..MAXIMUM_PASSWORD_CHARACTERS) {
            return false
        }
        return password.all(::isBearerPasswordCharacter)
    }

    private fun isBearerPasswordCharacter(character: Char): Boolean {
        return character in LOWERCASE_LETTERS ||
            character in UPPERCASE_LETTERS ||
            character in DIGITS ||
            character in BEARER_PASSWORD_SYMBOLS
    }

    // detekt: boundary - any record-storage write failure converts to DikcizRemoteAccessAuthException
    @Suppress("TooGenericExceptionCaught")
    private fun writeRecord(record: AuthRecord) {
        val parent = recordFile.parentFile
            ?: throw DikcizRemoteAccessAuthException(ERROR_RECORD_WRITE, MESSAGE_RECORD_WRITE_FAILED)
        if (!parent.exists() && !parent.mkdirs()) {
            throw DikcizRemoteAccessAuthException(ERROR_RECORD_WRITE, MESSAGE_RECORD_WRITE_FAILED)
        }
        if (!parent.isDirectory) {
            throw DikcizRemoteAccessAuthException(ERROR_RECORD_WRITE, MESSAGE_RECORD_WRITE_FAILED)
        }
        val serialized = record.toJson().toString(JSON_INDENTATION_SPACES)
        if (serialized.toByteArray(StandardCharsets.UTF_8).size > MAXIMUM_RECORD_BYTES) {
            throw DikcizRemoteAccessAuthException(ERROR_RECORD_WRITE, "Access-token record exceeds storage capacity")
        }
        try {
            recordStorage.write(recordFile, serialized.toByteArray(StandardCharsets.UTF_8))
        } catch (ignored: Exception) {
            throw DikcizRemoteAccessAuthException(ERROR_RECORD_WRITE, MESSAGE_RECORD_WRITE_FAILED)
        }
        // Refresh the parse cache with exactly what a re-read
        // would produce (dropped grants are not persisted, a
        // zero-grant token re-parses disabled), so mtime
        // granularity can never serve the previous record after
        // our own write -- a same-length verifier rotation
        // within one millisecond included.
        val persisted = record.copy(
            tokens = record.tokens.map { token ->
                token.copy(
                    enabled = token.enabled && token.permissions.isNotEmpty(),
                    droppedPermissions = emptyList(),
                )
            },
        )
        cachedRecord = CachedRecord(
            recordFile.absolutePath, recordFingerprint(),
            RecordState.Valid(persisted),
        )
    }

    /**
     * T6 dormant-holder enumeration: enabled scoped tokens holding
     * any of [grants], with creation time, for bridge epoch
     * suspension review. IDs and times only; no secrets, no names.
     */
    fun holdersOf(grants: Set<String>): List<Holder> = locked {
        val record = readState().record ?: return@locked emptyList()
        if (!record.isEffectivelyEnabled(clock())) return@locked emptyList()
        val rows = ensureLineage(record)?.rows.orEmpty()
        record.tokens
            .filter { it.enabled && it.id != OWNER_ID }
            .filter { token -> grants.any { it in token.permissions } }
            .map { token ->
                Holder(
                    token.id, token.createdAt,
                    ancestorsOf(record, rows, token.id),
                )
            }
    }

    /**
     * Ancestor chain for [tokenId], nearest first, with creation
     * times. Null when lineage cannot be read (callers that gate
     * on ancestry fail closed); empty for owner-created tokens.
     * A revoked ancestor keeps its lineage-row creation time, or
     * 0 when even that is gone.
     */
    fun tokenAncestry(tokenId: String): List<Holder>? = locked {
        val record = readState().record
            ?: return@locked if (recordExists()) null else emptyList()
        val lineage = ensureLineage(record) ?: return@locked null
        ancestorsOf(record, lineage.rows, tokenId)
    }

    private fun ancestorsOf(
        record: AuthRecord,
        rows: List<DikcizTokenLineageRow>,
        tokenId: String,
    ): List<Holder> {
        val tokensById = record.tokens.associateBy(TokenRecord::id)
        val rowsById = rows.associateBy(DikcizTokenLineageRow::tokenId)
        return DikcizTokenAttenuation.ancestors(rows, tokenId).map { id ->
            Holder(
                id,
                tokensById[id]?.createdAt
                    ?: rowsById[id]?.createdAt
                    ?: 0,
            )
        }
    }

    /**
     * Parsed-record cache keyed by file fingerprint (path,
     * length, mtime and inode where available, for the record
     * and its AtomicFile .bak/.new aliases; same pattern as
     * DikcizSearchProviderStore). Every resolve/isCurrent/status
     * used to re-read and re-parse the whole record, several
     * times per request. The cache is process-global because
     * several auth instances share the one record file, and
     * every in-process write refreshes it (writeRecord /
     * clearPasswordFromPhone), so only an external writer
     * depends on the fingerprint changing -- AtomicFile writes
     * replace the inode, and any length/mtime change also
     * invalidates. Invalid is never cached: a transient read
     * failure must not brick auth until the file changes.
     * Callers hold [locked] (the snapshot/grant phases of
     * resolve included), so cache access is lock-guarded.
     */
    private fun readState(): RecordState {
        val fingerprint = recordFingerprint()
        cachedRecord?.let { cached ->
            if (cached.path == recordFile.absolutePath &&
                cached.fingerprint == fingerprint
            ) {
                return cached.state
            }
        }
        val state = readStateUncached()
        if (state !is RecordState.Invalid &&
            recordFingerprint() == fingerprint
        ) {
            cachedRecord = CachedRecord(
                recordFile.absolutePath, fingerprint, state,
            )
        }
        return state
    }

    private fun recordFingerprint(): String {
        fun part(candidate: File): String =
            if (candidate.exists()) {
                "${candidate.length()}:${candidate.lastModified()}:" +
                    inodeOf(candidate)
            } else {
                "absent"
            }
        return recordFile.absolutePath + "|" + part(recordFile) +
            "|" + part(File(recordFile.path + ".bak")) +
            "|" + part(File(recordFile.path + ".new"))
    }

    private fun inodeOf(file: File): String =
        runCatching {
            java.nio.file.Files.getAttribute(file.toPath(), "unix:ino")
        }.getOrNull()?.toString() ?: "unknown"

    // detekt: parse fallback - any record read/parse failure is Invalid, so auth fails closed
    @Suppress("TooGenericExceptionCaught")
    private fun readStateUncached(): RecordState {
        if (!recordExists()) return RecordState.Missing
        val document = try {
            val bytes = recordStorage.read(recordFile) ?: return RecordState.Invalid
            if (bytes.size > MAXIMUM_RECORD_BYTES) return RecordState.Invalid
            if (bytes.size < MINIMUM_RECORD_BYTES) return RecordState.Invalid
            JSONObject(String(bytes, StandardCharsets.UTF_8))
        } catch (_: JSONException) {
            return RecordState.Invalid
        } catch (_: Exception) {
            return RecordState.Invalid
        }
        val version = document.opt(KEY_VERSION)
        if (version != RECORD_VERSION && version != TOKEN_RECORD_VERSION &&
            version != TIMED_RECORD_VERSION
        ) {
            return RecordState.Invalid
        }
        // v3 is written only while a timed window is set, so a
        // deadline-free record stays v1/v2 and an old build fails
        // closed on v3 instead of honouring the window forever.
        val expectedKeys = setOf(KEY_VERSION, KEY_ALGORITHM, KEY_COST, KEY_ENABLED, KEY_VERIFIER) +
            (if (document.has(KEY_TOKENS)) setOf(KEY_TOKENS) else emptySet()) +
            (if (version == TIMED_RECORD_VERSION) setOf(KEY_ENABLED_UNTIL) else emptySet())
        if (document.keys().asSequence().toSet() != expectedKeys) {
            return RecordState.Invalid
        }
        if (version != TIMED_RECORD_VERSION && document.has(KEY_ENABLED_UNTIL)) {
            return RecordState.Invalid
        }
        if (document.opt(KEY_ALGORITHM) != BCRYPT_ALGORITHM ||
            document.opt(KEY_COST) != BCRYPT_COST
        ) {
            return RecordState.Invalid
        }
        val enabled = document.opt(KEY_ENABLED) as? Boolean ?: return RecordState.Invalid
        val enabledUntil = if (version == TIMED_RECORD_VERSION) {
            val raw = document.opt(KEY_ENABLED_UNTIL)
            if (raw !is Long && raw !is Int) return RecordState.Invalid
            (raw as Number).toLong().also {
                if (it <= 0) return RecordState.Invalid
            }
        } else {
            0L
        }
        val verifier = document.opt(KEY_VERIFIER) as? String ?: return RecordState.Invalid
        if (!BCRYPT_VERIFIER_PATTERN.matches(verifier)) {
            return RecordState.Invalid
        }
        val tokens = try {
            if (document.has(KEY_TOKENS)) {
                val rows = document.getJSONArray(KEY_TOKENS)
                if (rows.length() > MAXIMUM_TOKENS) return RecordState.Invalid
                (0 until rows.length()).map { TokenRecord.parse(rows.getJSONObject(it)) }.also { parsed ->
                    // A disabled record with tokens is the paused state
                    // (0.102.0): valid, fail-closed in resolve(), and
                    // resumable with the same tokens. It must never
                    // parse as invalid, or pause would brick resume.
                    if (parsed.map(TokenRecord::id).distinct().size != parsed.size) return RecordState.Invalid
                    // Upgrade honesty: unknown stored grants were
                    // dropped inertly (never invalidate the record);
                    // warn once per token/dropped-set per process
                    // and surface the same fact in token metadata.
                    parsed.filter { it.droppedPermissions.isNotEmpty() }
                        .forEach { token ->
                            val key = token.id + ":" +
                                token.droppedPermissions.joinToString(",")
                            if (DROPPED_GRANT_WARNINGS.add(key)) {
                                log.warn(
                                    "remote_token_grants_dropped",
                                    mapOf(
                                        "tokenId" to token.id,
                                        "droppedGrants" to
                                            token.droppedPermissions
                                                .joinToString(","),
                                        "tokenDisabled" to
                                            token.permissions.isEmpty(),
                                    ),
                                )
                            }
                        }
                }
            } else emptyList()
        } catch (_: Exception) {
            return RecordState.Invalid
        }
        return RecordState.Valid(
            AuthRecord(
                enabled = enabled, verifier = verifier, tokens = tokens,
                enabledUntil = enabledUntil,
            ),
        )
    }

    private data class AuthRecord(
        val enabled: Boolean,
        val verifier: String,
        val tokens: List<TokenRecord> = emptyList(),
        /** Timed-window deadline (epoch ms); 0 means indefinite. */
        val enabledUntil: Long = 0,
    ) {
        fun isEffectivelyEnabled(now: Long): Boolean =
            enabled && (enabledUntil == 0L || now < enabledUntil)

        fun toJson(): JSONObject {
            return JSONObject()
                .put(
                    KEY_VERSION,
                    when {
                        enabledUntil != 0L -> TIMED_RECORD_VERSION
                        tokens.isNotEmpty() -> TOKEN_RECORD_VERSION
                        else -> RECORD_VERSION
                    },
                )
                .put(KEY_ALGORITHM, BCRYPT_ALGORITHM)
                .put(KEY_COST, BCRYPT_COST)
                .put(KEY_ENABLED, enabled)
                .put(KEY_VERIFIER, verifier)
                .apply {
                    if (tokens.isNotEmpty()) {
                        put(KEY_TOKENS, JSONArray(tokens.map(TokenRecord::toJson)))
                    }
                    if (enabledUntil != 0L) put(KEY_ENABLED_UNTIL, enabledUntil)
                }
        }
    }

    private data class TokenRecord(
        val id: String,
        val name: String,
        val permissions: Set<String>,
        val enabled: Boolean,
        val createdAt: Long,
        val digest: String,
        val rules: DikcizTokenRules = DikcizTokenRules(),
        // Grants present in the stored record that this build no
        // longer knows (removed features). Dropped inertly at
        // parse; never persisted back, surfaced in metadata so the
        // owner can see why a token lost authority (or was
        // disabled when nothing remained).
        val droppedPermissions: List<String> = emptyList(),
    ) {
        fun metadata() = rules.write(JSONObject().put(KEY_ID, id).put(KEY_NAME, name)
            .put(KEY_PERMISSIONS, JSONArray(permissions.sorted())).put("enabled", enabled).put(KEY_CREATED_AT, createdAt))
            .put("expired", !rules.isActive())
            .put("lastUsedAt", DikcizOperations.lastUsed(id) ?: JSONObject.NULL)
            .apply {
                if (droppedPermissions.isNotEmpty()) {
                    put("droppedPermissions", JSONArray(droppedPermissions))
                    put(
                        "warning",
                        if (permissions.isEmpty()) {
                            "All stored grants were removed in this " +
                                "build; the token is disabled until " +
                                "the owner grants it new permissions."
                        } else {
                            "Stored grants removed in this build " +
                                "were dropped: " +
                                droppedPermissions.joinToString(", ")
                        },
                    )
                }
            }
        fun toJson() = metadata().apply {
            remove("expired"); remove("lastUsedAt")
            remove("droppedPermissions"); remove("warning")
        }.put(KEY_DIGEST, digest)

        companion object {
            fun parse(document: JSONObject): TokenRecord {
                val required = setOf(KEY_ID, KEY_NAME, KEY_PERMISSIONS, "enabled", KEY_CREATED_AT, KEY_DIGEST)
                val keys = document.keys().asSequence().toSet()
                require(keys.containsAll(required) && keys.all { it in required || it in DikcizTokenRules.KEYS })
                val id = document.opt(KEY_ID) as? String ?: error("Invalid token ID")
                require(Regex("[a-f0-9]{16}").matches(id))
                val name = document.opt(KEY_NAME) as? String ?: error("Invalid token name")
                DikcizRemotePolicy.validateName(name)
                val stored = DikcizRemotePolicy.storedPermissionSet(
                    document.getJSONArray(KEY_PERMISSIONS),
                )
                val permissions = stored.kept
                // Zero remaining grants: keep the record (visible,
                // re-grantable, revocable) but force disabled. A
                // zero-grant token must never resolve: base tools
                // require no grant.
                val enabled = (document.opt("enabled") as? Boolean
                    ?: error("Invalid token enabled flag")) &&
                    permissions.isNotEmpty()
                val timestamp = document.opt(KEY_CREATED_AT)
                require(timestamp is Long || timestamp is Int)
                val createdAt = (timestamp as Number).toLong()
                require(createdAt > 0)
                val digest = document.opt(KEY_DIGEST) as? String ?: error("Invalid token digest")
                require(Regex("[a-f0-9]{64}").matches(digest))
                return TokenRecord(
                    id, name, permissions, enabled, createdAt, digest,
                    DikcizTokenRules.parse(document), stored.dropped,
                )
            }
        }
    }

    private sealed interface RecordState {
        val record: AuthRecord?

        fun status(file: String, now: Long): DikcizRemoteAccessAuthStatus

        data object Missing : RecordState {
            override val record: AuthRecord? = null

            override fun status(file: String, now: Long): DikcizRemoteAccessAuthStatus {
                return DikcizRemoteAccessAuthStatus(false, false, true, STATE_UNCONFIGURED, file)
            }
        }

        data object Invalid : RecordState {
            override val record: AuthRecord? = null

            override fun status(file: String, now: Long): DikcizRemoteAccessAuthStatus {
                return DikcizRemoteAccessAuthStatus(true, true, false, STATE_INVALID, file)
            }
        }

        data class Valid(
            override val record: AuthRecord,
        ) : RecordState {
            override fun status(file: String, now: Long): DikcizRemoteAccessAuthStatus {
                val effective = record.isEffectivelyEnabled(now)
                val state = if (effective) STATE_ENABLED else STATE_DISABLED
                return DikcizRemoteAccessAuthStatus(
                    true, effective, true, state, file,
                    enabledUntil = if (effective) record.enabledUntil else 0,
                )
            }
        }
    }

    internal companion object {
        /**
         * Runtime callback the home activity registers so a
         * remote pause/resume also restarts listeners/tsnet
         * (pause tears the node down; resume rebinds fresh),
         * matching the phone tile/settings paths. Invoked
         * after the record write; the activity posts it to
         * the main thread, so no auth lock is held across it.
         */
        @Volatile var restartCallback: (() -> Unit)? = null

        data class Holder(
            val id: String,
            val createdAt: Long,
            val ancestors: List<Holder> = emptyList(),
        )

        /** Bridge dormant-holder enumeration from any context. */
        fun holdersOf(
            context: android.content.Context,
            grants: Set<String>,
        ): List<Holder> = runCatching {
            val store = HomeConfigStore(context)
            DikcizRemoteAccessAuth(
                context.filesDir,
                checkNotNull(store.configurationFile.parentFile),
                DikcizLogger("bridges", store.logDirectory),
            ).holdersOf(grants)
        }.getOrDefault(emptyList())

        /** Token ancestry from any context; null = unavailable. */
        fun tokenAncestry(
            context: android.content.Context,
            tokenId: String,
        ): List<Holder>? = runCatching {
            val store = HomeConfigStore(context)
            DikcizRemoteAccessAuth(
                context.filesDir,
                checkNotNull(store.configurationFile.parentFile),
                DikcizLogger("bridges", store.logDirectory),
            ).tokenAncestry(tokenId)
        }.getOrNull()

        const val ACTOR_PHONE = "phone"
        const val ACTOR_SYSTEM = "system"
        const val KEY_DURATION_MINUTES = "durationMinutes"
        const val KEY_ENABLED_UNTIL = "enabledUntil"
        const val EVENT_REMOTE_AUTH_EXPIRED = "remote_auth_expired"
        const val MESSAGE_DURATION_ON_DISABLE =
            "durationMinutes is only valid when enabling remote access"
        const val MAXIMUM_DURATION_MINUTES = 10080L
        const val MAXIMUM_DURATION_MS = MAXIMUM_DURATION_MINUTES * 60_000L
        private const val MILLIS_PER_MINUTE = 60_000L
        const val BEARER_SCHEME = "Bearer"
        const val BEARER_PASSWORD_SYMBOLS = "-._~+/="
        const val BCRYPT_ALGORITHM = "bcrypt"
        const val BCRYPT_COST = 12
        const val CONTROL_DIRECTORY_NAME = "control"
        const val DIGITS = "0123456789"
        const val ERROR_AUTH_REQUIRED = "remote_auth_required"
        const val ERROR_INVALID_PASSWORD = "remote_auth_password_invalid"
        const val ERROR_PASSWORD_NOT_CONFIGURED = "remote_auth_password_not_configured"
        const val ERROR_RECORD_INVALID = "remote_auth_record_invalid"
        const val ERROR_RECORD_WRITE = "remote_auth_record_write_failed"
        const val ERROR_UNKNOWN_COMMAND = "remote_auth_unknown_command"
        const val EVENT_REMOTE_AUTH_CHANGED = "remote_auth_changed"
        const val EVENT_REMOTE_AUTH_CLEARED = "remote_auth_cleared"
        const val FIELD_ACTOR = "actor"
        const val FIELD_ENABLED = "enabled"
        const val JSON_INDENTATION_SPACES = 2
        const val KEY_ALGORITHM = "algorithm"
        const val KEY_COST = "cost"
        const val KEY_ENABLED = "enabled"
        const val KEY_VERIFIER = "verifier"
        const val KEY_VERSION = "version"
        const val LOWERCASE_LETTERS = "abcdefghijklmnopqrstuvwxyz"
        const val MAXIMUM_AUTHORIZATION_CHARACTERS = 256
        const val MAXIMUM_PASSWORD_CHARACTERS = 72
        const val MAXIMUM_RECORD_BYTES = 8388608L
        const val MESSAGE_AUTH_REQUIRED = "a valid remote bearer credential is required"
        const val MESSAGE_CLEAR_FAILED = "could not clear the remote auth record"
        const val MESSAGE_INVALID_PASSWORD = "password must use 12 to 72 bearer-safe ASCII characters"
        const val MESSAGE_PASSWORD_NOT_CONFIGURED = "no remote password is configured"
        const val MESSAGE_RECORD_INVALID = "the remote auth record is invalid"
        const val MESSAGE_RECORD_WRITE_FAILED = "could not save the remote auth record"
        const val MESSAGE_UNKNOWN_COMMAND = "unknown remote auth command"
        const val MINIMUM_PASSWORD_CHARACTERS = 12
        const val MINIMUM_RECORD_BYTES = 2L
        const val PASSWORD_CLEAR_CHARACTER = '\u0000'
        const val RECORD_FILE_NAME = "remote-auth.json"
        const val LINEAGE_FILE_NAME = "token-lineage.json"
        const val ERROR_ATTENUATION = "remote_token_attenuation_denied"
        const val ERROR_LINEAGE_UNAVAILABLE = "remote_token_lineage_unavailable"
        const val ERROR_LINEAGE_MISSING = "remote_token_lineage_missing"
        private val RECORD_LOCK = Any()
        const val REASON_LINEAGE_UNCOMMITTED = "lineage_uncommitted"
        const val ERROR_PAIRING_CHECK_CODE = "pairing_check_code"
        const val ERROR_PAIRING_DISABLED = "pairing_disabled"
        const val ERROR_PAIRING_INVALID = "pairing_invalid"
        const val EVENT_REMOTE_PAIRING_CONNECTED =
            "remote_pairing_connected"
        const val PAIRING_CLAIM_MS = 10L * 60 * 1000
        const val MAXIMUM_PAIRING_DURATION_MS =
            366L * 24 * 60 * 60 * 1000
        const val EXTEND_MS = 30L * 24 * 60 * 60 * 1000

        /**
         * The one pending pairing claim and the last connected
         * notice, process-global because several auth instances
         * share one record file, bound to that file's path so
         * fixtures never leak claims into each other. Memory
         * only: never persisted, never backed up, and the code
         * is held only as a hash of its fingerprint body.
         */
        private val PAIRING_LOCK = Any()
        private var pairingClaim: PairingClaim? = null
        private var pairingConnected: PairingConnected? = null

        private data class PairingClaim(
            val recordPath: String,
            val bodyHash: ByteArray,
            val name: String,
            val permissions: Set<String>,
            val durationMs: Long,
            val claimExpiresAt: Long,
            val replaceTokenId: String?,
        )

        private data class PairingConnected(
            val recordPath: String,
            val name: String,
            val tokenId: String,
            val sourceAddress: String?,
            val connectedAt: Long,
        )

        private data class CachedRecord(
            val path: String,
            val fingerprint: String,
            val state: RecordState,
        )

        @Volatile
        private var cachedRecord: CachedRecord? = null
        private val LOCK_DEPTH = object : ThreadLocal<Int>() {
            override fun initialValue(): Int = 0
        }
        private val DROPPED_GRANT_WARNINGS =
            java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        private val RANDOM = SecureRandom()
        private val TOKEN_PATTERN = Regex("dkt1\\.([a-f0-9]{16})\\.[A-Za-z0-9_-]{43}")
        internal const val OWNER_ID = "owner"
        private const val TOKEN_RECORD_VERSION = 2
        private const val TIMED_RECORD_VERSION = 3
        private const val MAXIMUM_TOKENS = 32
        private const val TOKEN_ID_BYTES = 8
        private const val TOKEN_SECRET_BYTES = 32

        private fun randomHex(bytes: Int) = DikcizCanonicalJson.hex(ByteArray(bytes).also(RANDOM::nextBytes))
        // Generated tokens carry 256 random bits; SHA-256 verifies keys, while human passwords retain bcrypt.
        private fun digest(secret: String) =
            DikcizCanonicalJson.sha256Hex(secret.toByteArray(StandardCharsets.UTF_8))
        private fun digestMatches(expected: String, secret: String) = MessageDigest.isEqual(
            expected.toByteArray(StandardCharsets.US_ASCII),
            digest(secret).toByteArray(StandardCharsets.US_ASCII),
        )
        const val RECORD_VERSION = 1
        const val SPACE = ' '
        const val STATE_DISABLED = "disabled"
        const val STATE_ENABLED = "enabled"
        const val STATE_INVALID = "invalid"
        const val STATE_UNCONFIGURED = "unconfigured"
        const val UPPERCASE_LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        val BCRYPT_VERIFIER_PATTERN = Regex("^\\$2a\\$12\\$[./A-Za-z0-9]{53}$")
    }
}
