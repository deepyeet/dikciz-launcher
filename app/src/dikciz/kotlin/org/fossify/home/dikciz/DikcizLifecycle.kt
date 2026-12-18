package org.fossify.home.dikciz

import android.content.Context
import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Token lifecycle + listener health (0.53: lifecycle
 * administration, update check, NAS backup, config sync,
 * heartbeat and package watch were removed; only token
 * lifecycle, dormant-grant suspension and listener health
 * remain).
 *
 * State lives in private storage
 * (`filesDir/control/lifecycle.json`), excluded from
 * backup/undo. A pre-0.53 document loads with its removed
 * sections ignored (never written back); deviceId, token
 * policy, token rotations, dormant epoch and reaffirmed
 * holders carry over. A corrupt state file fails closed.
 */
internal object DikcizLifecycle {
    const val TYPE_STATUS = "lifecycleStatus"
    const val TYPE_TOKEN_LIFECYCLE = "tokenLifecycle"
    const val TYPE_LISTENER_HEAL = "listenerHeal"

    val TYPES = setOf(TYPE_STATUS, TYPE_TOKEN_LIFECYCLE, TYPE_LISTENER_HEAL)

    /** No owner-only lifecycle types remain (admin removed 0.53). */
    val OWNER_ONLY_TYPES = emptySet<String>()

    const val ERROR_CORRUPT = "lifecycle_state_corrupt"
    const val ERROR_CONFLICT = "lifecycle_revision_conflict"
    const val ERROR_SUSPENDED = "lifecycle_grant_suspended"
    const val MAXIMUM_DOCUMENT_BYTES = 256 * 1024
    const val MAXIMUM_REAFFIRMED = 256


    private const val FILE_NAME = "lifecycle.json"
    private const val VERSION = 1
    private val lock = Any()

    @android.annotation.SuppressLint("StaticFieldLeak")
    @Volatile private var attachedContext: Context? = null
    @Volatile private var cached: State? = null
    @Volatile private var corruptReason: String? = null
    @Volatile private var inMemoryForTest: Boolean = false

    /** Runtime callback the home activity registers for listenerHeal. */
    @Volatile var healCallback: (() -> JSONObject)? = null




    data class TokenPolicy(
        val expiryWarningDays: Int = 14,
        val rotationAgeDays: Int = 90,
    )

    data class State(
        val deviceId: String = "",
        val tokenPolicy: TokenPolicy = TokenPolicy(),
        /** tokenId -> last rotation epoch ms (recorded by auth). */
        val tokenRotations: Map<String, Long> = emptyMap(),
        /** Dormant-grant epoch (legacy; no longer bumped). */
        val epoch: Long = 0,
        val reaffirmedHolders: Set<String> = emptySet(),
    )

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
                    "reset it from the phone token settings",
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
                    "re-read and retry",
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
            "tokenPolicy",
            JSONObject()
                .put("expiryWarningDays", state.tokenPolicy.expiryWarningDays)
                .put("rotationAgeDays", state.tokenPolicy.rotationAgeDays),
        )
        .put(
            "tokenRotations",
            JSONObject(state.tokenRotations.mapValues { it.value }),
        )
        .put("epoch", state.epoch)
        .put(
            "reaffirmedHolders",
            JSONArray(state.reaffirmedHolders.sorted()),
        )

    internal fun parse(document: JSONObject): State {
        // Legacy sections (updateSource, backupTarget,
        // backupSchedule, wrappedPassphrase, heartbeat,
        // watchPackages, watchBaselines, updateCheck, sync) are
        // accepted and ignored; they are never written back.
        DikcizBridges.requireKeys(
            document,
            setOf(
                "version", "deviceId", "tokenPolicy",
                "tokenRotations", "epoch", "reaffirmedHolders",
                "updateSource", "backupTarget", "backupSchedule",
                "wrappedPassphrase", "heartbeat", "watchPackages",
                "watchBaselines", "updateCheck", "sync",
            ),
            "lifecycle",
        )
        if (document.optInt("version", -1) != VERSION) {
            throw IllegalStateException("unsupported lifecycle version")
        }
        val tokenPolicy = document.optJSONObject("tokenPolicy")
            ?: throw IllegalStateException("missing tokenPolicy")
        DikcizBridges.requireKeys(
            tokenPolicy,
            setOf("expiryWarningDays", "rotationAgeDays"),
            "tokenPolicy",
        )
        val state = State(
            deviceId = canonicalDeviceId(
                boundedString(document, "deviceId", 64),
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

    // ---- dormant grants (R4) ----

    /** Grants whose holders suspend when lifecycle is configured. */
    val DORMANT_GRANTS = setOf(
        "lifecycle.read",
        "command.lifecycleStatus",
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
                        "(token settings)",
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
