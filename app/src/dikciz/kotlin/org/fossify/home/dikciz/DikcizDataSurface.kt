package org.fossify.home.dikciz

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject

/**
 * Data surface (design §9; tranche T8): content-provider access
 * restoration, consented data projections, metadata-only file
 * indexing and permission-free sensor triggers.
 *
 * Security shape, per design §2.1 P1 / §9.1 second gate:
 * - Only READ_CALENDAR and READ_CONTACTS are re-declared. No write
 *   permission is declared, so provider writes stay impossible at
 *   the Android layer whatever enrolment says.
 * - Access needs all three: Android runtime permission, a
 *   per-domain owner enrolment in this private state (default off,
 *   phone-only to change), and the caller's grant. Enrolment is
 *   checked before the permission so an unenrolled caller learns
 *   nothing about permission state.
 * - Placed widgets never reach raw provider data. They may read a
 *   narrow projection only under a per-widget consent keyed by
 *   (widgetAddress, kind, sourceHash, fieldsVersion): moving or
 *   copying a widget creates a new address with no consent, and
 *   editing its source suspends consent until re-approved.
 * - The file index stores metadata only (name, relative path,
 *   size, mtime, extension) for owner-enrolled bounded roots in
 *   private storage. No file contents are read, ever. Roots,
 *   enablement and consents are security-policy state: private,
 *   excluded from backup/sync/undo, phone-only to widen.
 * - Sensor triggers use permission-free sensors only (light,
 *   proximity, accelerometer motion). Step sensors need
 *   ACTIVITY_RECOGNITION, which is not declared, so a step trigger
 *   can be defined but honestly never arms.
 *
 * A corrupt state file fails closed: every enrolment, consent,
 * root and trigger reads as absent until a phone-only reset.
 */
internal object DikcizDataSurface {
    const val TYPE_GET = "dataSurfaceGet"
    const val TYPE_UPDATE = "dataSurfaceUpdate"
    const val TYPE_PROJECTION = "dataProjection"
    const val TYPE_FILE_INDEX_STATUS = "fileIndexStatus"
    const val TYPE_FILE_INDEX_REBUILD = "fileIndexRebuild"
    const val TYPE_SENSOR_TRIGGER_STATUS = "sensorTriggerStatus"

    val TYPES = setOf(
        TYPE_GET, TYPE_UPDATE, TYPE_PROJECTION,
        TYPE_FILE_INDEX_STATUS, TYPE_FILE_INDEX_REBUILD,
        TYPE_SENSOR_TRIGGER_STATUS,
    )

    /** Owner-only, non-delegable data-surface administration. */
    val OWNER_ONLY_TYPES = setOf(TYPE_GET, TYPE_UPDATE)

    const val ERROR_NOT_ENROLLED = "data_not_enrolled"
    const val ERROR_NO_CONSENT = "data_projection_no_consent"
    const val ERROR_CONFLICT = "data_surface_revision_conflict"
    const val ERROR_CORRUPT = "data_surface_state_corrupt"
    const val ERROR_DISABLED = "data_surface_disabled"

    /** Projection kinds; each is its own registry cell and grant. */
    val PROJECTION_KINDS = listOf(
        "agenda", "contacts", "frecency", "notifications",
        "device", "clock", "weather",
    )

    /** Fields version per projection kind; bump on any field change. */
    const val PROJECTION_FIELDS_VERSION = 1

    /** Enrolment domains (content-provider resource families). */
    val DOMAINS = listOf("calendar", "contacts", "sms", "callLog", "media")

    /** Requirement id (DikcizContentData) to enrolment domain. */
    fun domainForRequirement(requirement: String): String? = when (requirement) {
        "calendar" -> "calendar"
        "contacts" -> "contacts"
        "sms" -> "sms"
        "callHistory" -> "callLog"
        "mediaLibrary" -> "media"
        else -> null
    }

    const val MAXIMUM_CONSENTS = 128
    const val MAXIMUM_ROOTS = 16
    const val MAXIMUM_EXTENSIONS = 64
    const val MAXIMUM_TRIGGERS = 32
    const val MAXIMUM_DOCUMENT_BYTES = 512 * 1024
    const val MAXIMUM_INDEX_BYTES = 8 * 1024 * 1024
    const val DEFAULT_MAXIMUM_FILES = 5000
    const val HARD_MAXIMUM_FILES = 20000
    const val MAXIMUM_ROOT_LENGTH = 1024
    const val MAXIMUM_WIDGET_ADDRESS_LENGTH = 160

    private const val FILE_NAME = "data-surface.json"
    private const val INDEX_FILE_NAME = "file-index.json"
    private const val VERSION = 1
    private val lock = Any()
    private val rebuildLock = Any()

    // Application context only (attach() normalises); no leak.
    @android.annotation.SuppressLint("StaticFieldLeak")
    @Volatile private var attachedContext: Context? = null
    @Volatile private var cached: State? = null
    @Volatile private var corruptReason: String? = null
    @Volatile private var cachedIndex: FileIndex? = null
    // JVM unit tests have no filesDir; resetForTest switches the
    // store to in-memory so transactional paths are testable.
    // attach() (every production entry point) switches it back.
    @Volatile private var inMemoryForTest: Boolean = false
    /** Test seam: runs after a rebuild walk, before the save recheck. */
    @Volatile internal var rebuildWalkHookForTest: (() -> Unit)? = null

    data class Enrolment(
        val read: Boolean = false,
        val write: Boolean = false,
    )

    /** Per-widget projection consent (design R2). */
    data class WidgetConsent(
        val widgetAddress: String,
        val kind: String,
        val sourceHash: String,
        val fieldsVersion: Int = PROJECTION_FIELDS_VERSION,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("widgetAddress", widgetAddress)
            .put("kind", kind)
            .put("sourceHash", sourceHash)
            .put("fieldsVersion", fieldsVersion)
    }

    data class FileIndexConfig(
        val enabled: Boolean = false,
        val roots: List<String> = emptyList(),
        val maximumFiles: Int = DEFAULT_MAXIMUM_FILES,
        val extensions: List<String> = emptyList(),
    )

    /**
     * One sensor trigger. [mode] above: entered at >= enter,
     * exited at <= exit (exit < enter). Below: entered at <= enter,
     * exited at >= exit (exit > enter). The gap is the hysteresis
     * band; readings inside it change nothing.
     */
    data class SensorTrigger(
        val id: String,
        val kind: String,
        val enabled: Boolean = false,
        val mode: String = "above",
        val enterThreshold: Double = 0.0,
        val exitThreshold: Double = 0.0,
        val minimumIntervalMilliseconds: Long = 60_000,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id)
            .put("kind", kind)
            .put("enabled", enabled)
            .put("mode", mode)
            .put("enterThreshold", enterThreshold)
            .put("exitThreshold", exitThreshold)
            .put(
                "minimumIntervalMilliseconds",
                minimumIntervalMilliseconds,
            )
    }

    val TRIGGER_KINDS = listOf("light", "proximity", "motion", "step")

    data class State(
        val enrolments: Map<String, Enrolment> = emptyMap(),
        val widgetConsents: List<WidgetConsent> = emptyList(),
        val fileIndex: FileIndexConfig = FileIndexConfig(),
        val sensorTriggers: List<SensorTrigger> = emptyList(),
    ) {
        fun enrolment(domain: String): Enrolment =
            enrolments[domain] ?: Enrolment()

        fun consent(widgetAddress: String, kind: String): WidgetConsent? =
            widgetConsents.firstOrNull {
                it.widgetAddress == widgetAddress && it.kind == kind
            }
    }

    data class IndexEntry(
        val id: String,
        val rootId: String,
        val name: String,
        val relativePath: String,
        val path: String,
        val sizeBytes: Long,
        val modifiedMilliseconds: Long,
        val extension: String,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id)
            .put("rootId", rootId)
            .put("name", name)
            .put("relativePath", relativePath)
            .put("path", path)
            .put("sizeBytes", sizeBytes)
            .put("modifiedMilliseconds", modifiedMilliseconds)
            .put("extension", extension)
    }

    data class RootReport(
        val rootId: String,
        val root: String,
        val state: String,
        val indexed: Int = 0,
        val skippedSymlinks: Int = 0,
        val skippedHidden: Int = 0,
        val skippedProtected: Int = 0,
        val truncated: Boolean = false,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("rootId", rootId)
            .put("root", root)
            .put("state", state)
            .put("indexed", indexed)
            .put("skippedSymlinks", skippedSymlinks)
            .put("skippedHidden", skippedHidden)
            .put("skippedProtected", skippedProtected)
            .put("truncated", truncated)
    }

    data class FileIndex(
        val builtAtMilliseconds: Long = 0,
        val configRevision: String = "",
        val entries: List<IndexEntry> = emptyList(),
        val roots: List<RootReport> = emptyList(),
        val truncated: Boolean = false,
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

    private fun indexFile(): File? = attachedContext?.let {
        File(it.filesDir, "control/$INDEX_FILE_NAME")
    }

    /** Current state; corrupt storage fails closed to all-off. */
    fun state(): State {
        synchronized(lock) {
            cached?.let { return it }
            loadLocked()
            return cached ?: State()
        }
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

    /** Revision of just the file-index configuration (staleness). */
    fun fileIndexConfigRevision(config: FileIndexConfig): String =
        "sha256:" + DikcizBridges.sha256Hex(
            DikcizBridges.canonical(fileIndexDocument(config)),
        )

    fun enrolment(domain: String): Enrolment = state().enrolment(domain)

    /**
     * Second gate (design §9.1): enrolment is checked before any
     * Android permission, so a caller without enrolment cannot
     * probe permission state, and permission alone never enables
     * a resource.
     */
    fun requireEnrolled(domain: String, write: Boolean) {
        val enrolment = enrolment(domain)
        if (if (write) !enrolment.write else !enrolment.read) {
            throw DikcizAutomationRequestException(
                ERROR_NOT_ENROLLED,
                "The $domain data domain is not enrolled for " +
                    (if (write) "writes" else "reads") +
                    "; the owner enrols it on the phone in Data " +
                    "surface settings",
            )
        }
    }

    internal fun resetForTest(state: State = State()) {
        synchronized(lock) {
            cached = state
            corruptReason = null
            cachedIndex = null
            inMemoryForTest = true
            rebuildWalkHookForTest = null
        }
    }

    internal fun installCorruptForTest(reason: String = "test") {
        synchronized(lock) {
            cached = State()
            corruptReason = reason
            cachedIndex = null
            inMemoryForTest = true
        }
    }

    internal fun installIndexForTest(index: FileIndex?) {
        synchronized(lock) { cachedIndex = index }
    }

    fun enrolled(domain: String, write: Boolean): Boolean {
        val enrolment = enrolment(domain)
        return if (write) enrolment.write else enrolment.read
    }

    /**
     * Observer gate, rechecked at dispatch time (not only at
     * registration): unenrolling a domain or revoking the Android
     * permission stops calendar/contacts observer events even if
     * the observer is still registered and a reconfigure has not
     * landed yet.
     */
    fun observerAllowed(domain: String, permissionGranted: Boolean): Boolean =
        permissionGranted && enrolled(domain, write = false)

    /** Consistent (state, index) pair under one lock acquisition. */
    fun snapshot(): Pair<State, FileIndex> = synchronized(lock) {
        stateLocked() to indexLocked()
    }

    private fun stateLocked(): State {
        cached?.let { return it }
        loadLocked()
        return cached ?: State()
    }

    private fun indexLocked(): FileIndex {
        cachedIndex?.let { return it }
        val loaded = loadIndexLocked()
        cachedIndex = loaded
        return loaded
    }

    private fun loadLocked() {
        val file = file() ?: run {
            cached = State()
            return
        }
        if (!file.isFile) {
            cached = State()
            corruptReason = null
            return
        }
        try {
            if (file.length() > MAXIMUM_DOCUMENT_BYTES) {
                throw IllegalStateException("data surface document too large")
            }
            cached = parse(JSONObject(file.readText(Charsets.UTF_8)))
            corruptReason = null
        } catch (exception: Exception) {
            cached = State()
            corruptReason = exception.javaClass.simpleName
        }
    }

    internal fun parse(document: JSONObject): State {
        DikcizBridges.requireKeys(
            document,
            setOf(
                "version", "enrolments", "widgetConsents",
                "fileIndex", "sensorTriggers",
            ),
            "dataSurface",
        )
        if (document.optInt("version", -1) != VERSION) {
            throw IllegalStateException("unsupported data surface version")
        }
        val enrolmentsDocument = document.optJSONObject("enrolments")
            ?: JSONObject()
        DikcizBridges.requireKeys(
            enrolmentsDocument, DOMAINS.toSet(), "enrolments",
        )
        val enrolments = DOMAINS.associateWith { domain ->
            val entry = enrolmentsDocument.optJSONObject(domain)
                ?: return@associateWith Enrolment()
            DikcizBridges.requireKeys(
                entry, setOf("read", "write"), "enrolment",
            )
            Enrolment(
                read = strictBoolean(entry, "read"),
                write = strictBoolean(entry, "write"),
            )
        }.filterValues { it.read || it.write }
        val consents = DikcizBridges.objectList(
            document, "widgetConsents", MAXIMUM_CONSENTS,
        ).map { entry ->
            DikcizBridges.requireKeys(
                entry,
                setOf(
                    "widgetAddress", "kind", "sourceHash",
                    "fieldsVersion",
                ),
                "widgetConsent",
            )
            val consent = WidgetConsent(
                widgetAddress = DikcizBridges.boundedString(
                    entry, "widgetAddress",
                    MAXIMUM_WIDGET_ADDRESS_LENGTH,
                ),
                kind = DikcizBridges.boundedString(entry, "kind", 32),
                sourceHash = DikcizBridges.boundedString(
                    entry, "sourceHash", 128,
                ),
                fieldsVersion = entry.optInt("fieldsVersion", -1),
            )
            validateConsent(consent)?.let {
                throw IllegalStateException(it)
            }
            consent
        }
        if (consents.distinctBy { it.widgetAddress to it.kind }.size !=
            consents.size
        ) {
            throw IllegalStateException("duplicate widget consent")
        }
        val fileIndexDocument = document.optJSONObject("fileIndex")
            ?: JSONObject()
        DikcizBridges.requireKeys(
            fileIndexDocument,
            setOf("enabled", "roots", "maximumFiles", "extensions"),
            "fileIndex",
        )
        val fileIndex = FileIndexConfig(
            enabled = strictBoolean(fileIndexDocument, "enabled"),
            roots = DikcizBridges.stringList(
                fileIndexDocument, "roots",
                MAXIMUM_ROOTS, MAXIMUM_ROOT_LENGTH,
            ),
            maximumFiles = fileIndexDocument.optInt(
                "maximumFiles", DEFAULT_MAXIMUM_FILES,
            ),
            extensions = DikcizBridges.stringList(
                fileIndexDocument, "extensions",
                MAXIMUM_EXTENSIONS, 16,
            ),
        )
        validateFileIndexConfig(fileIndex)?.let {
            throw IllegalStateException(it)
        }
        val triggers = DikcizBridges.objectList(
            document, "sensorTriggers", MAXIMUM_TRIGGERS,
        ).map { entry ->
            DikcizBridges.requireKeys(
                entry,
                setOf(
                    "id", "kind", "enabled", "mode",
                    "enterThreshold", "exitThreshold",
                    "minimumIntervalMilliseconds",
                ),
                "sensorTrigger",
            )
            val trigger = SensorTrigger(
                id = DikcizBridges.boundedString(entry, "id", 80),
                kind = DikcizBridges.boundedString(entry, "kind", 32),
                enabled = strictBoolean(entry, "enabled"),
                mode = entry.optString("mode", "above"),
                enterThreshold = strictNumber(entry, "enterThreshold"),
                exitThreshold = strictNumber(entry, "exitThreshold"),
                minimumIntervalMilliseconds = entry.optLong(
                    "minimumIntervalMilliseconds", 60_000,
                ),
            )
            validateTrigger(trigger)?.let {
                throw IllegalStateException(it)
            }
            trigger
        }
        if (triggers.distinctBy { it.id }.size != triggers.size) {
            throw IllegalStateException("duplicate sensor trigger")
        }
        return State(enrolments, consents, fileIndex, triggers)
    }

    private fun strictBoolean(document: JSONObject, key: String): Boolean {
        if (!document.has(key)) return false
        return document.opt(key) as? Boolean
            ?: throw IllegalStateException("$key must be boolean")
    }

    private fun strictNumber(document: JSONObject, key: String): Double {
        val value = document.opt(key) as? Number
            ?: throw IllegalStateException("$key must be a number")
        val number = value.toDouble()
        if (!number.isFinite()) {
            throw IllegalStateException("$key must be finite")
        }
        return number
    }

    internal fun validateConsent(consent: WidgetConsent): String? {
        if (consent.widgetAddress.isBlank() ||
            consent.widgetAddress.length >
            MAXIMUM_WIDGET_ADDRESS_LENGTH ||
            consent.widgetAddress.any(Char::isISOControl)
        ) {
            return "widgetAddress is invalid"
        }
        if (consent.kind !in PROJECTION_KINDS) {
            return "projection kind is invalid"
        }
        if (consent.sourceHash.isBlank() ||
            consent.sourceHash.length > 128
        ) {
            return "sourceHash is invalid"
        }
        if (consent.fieldsVersion < 1) return "fieldsVersion is invalid"
        return null
    }

    internal fun validateFileIndexConfig(
        config: FileIndexConfig,
    ): String? {
        if (config.roots.size > MAXIMUM_ROOTS) return "too many roots"
        if (config.roots.distinct().size != config.roots.size) {
            return "duplicate root"
        }
        if (config.maximumFiles !in 1..HARD_MAXIMUM_FILES) {
            return "maximumFiles is outside 1..$HARD_MAXIMUM_FILES"
        }
        if (config.extensions.size > MAXIMUM_EXTENSIONS) {
            return "too many extensions"
        }
        if (config.extensions.any { !EXTENSION_PATTERN.matches(it) }) {
            return "extension is invalid"
        }
        if (config.extensions.distinct().size !=
            config.extensions.size
        ) {
            return "duplicate extension"
        }
        for (root in config.roots) {
            validateRootPath(root)?.let { return it }
        }
        return null
    }

    private val EXTENSION_PATTERN = Regex("[a-z0-9][a-z0-9+_-]{0,15}")
    private val TRIGGER_ID_PATTERN =
        Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,79}")

    /**
     * Lexical root validation (no filesystem access, unit-testable).
     * Canonical/existence checks happen at enrolment and again at
     * walk time. Whole-storage and filesystem roots are refused:
     * roots are explicit bounded subtrees, never "everything".
     */
    internal fun validateRootPath(root: String): String? {
        if (root.isBlank() || root.length > MAXIMUM_ROOT_LENGTH ||
            '\u0000' in root || root.any(Char::isISOControl)
        ) {
            return "root path is invalid"
        }
        val file = File(root)
        if (!file.isAbsolute) return "root must be an absolute path"
        val normalized = normalizePath(root)
        if (normalized == "/" ||
            normalized == "/sdcard" ||
            normalized == "/storage" ||
            normalized == "/storage/emulated" ||
            normalized == "/storage/emulated/0"
        ) {
            return "root must be a bounded subtree, not whole storage"
        }
        if (isDikcizTreePath(normalized)) {
            return "the Frecency config tree cannot be indexed"
        }
        return null
    }

    /** Lexical normalisation: collapse `.`/`..` without touching disk. */
    internal fun normalizePath(path: String): String {
        val segments = mutableListOf<String>()
        for (segment in path.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (segments.isNotEmpty()) {
                    segments.removeAt(segments.lastIndex)
                }
                else -> segments += segment
            }
        }
        return "/" + segments.joinToString("/")
    }

    /**
     * True for `/sdcard/Dikciz` and descendants (and the
     * `/storage/emulated/0/Dikciz` spelling), case-insensitively:
     * the config tree holds scripts, policies and the assistant
     * library and is refused by construction (design §9.3 B11).
     */
    internal fun isDikcizTreePath(normalizedPath: String): Boolean {
        val lower = normalizedPath.lowercase()
        return lower == "/sdcard/dikciz" ||
            lower.startsWith("/sdcard/dikciz/") ||
            lower == "/storage/emulated/0/dikciz" ||
            lower.startsWith("/storage/emulated/0/dikciz/")
    }

    internal fun validateTrigger(trigger: SensorTrigger): String? {
        if (!TRIGGER_ID_PATTERN.matches(trigger.id)) {
            return "trigger id is invalid"
        }
        if (trigger.kind !in TRIGGER_KINDS) return "trigger kind is invalid"
        if (trigger.mode !in setOf("above", "below")) {
            return "trigger mode is invalid"
        }
        if (trigger.kind == "motion" && trigger.mode != "above") {
            return "motion triggers are above-only"
        }
        if (trigger.kind == "step" && trigger.mode != "above") {
            return "step triggers are above-only"
        }
        if (!trigger.enterThreshold.isFinite() ||
            !trigger.exitThreshold.isFinite()
        ) {
            return "thresholds must be finite"
        }
        val range = when (trigger.kind) {
            "light" -> 0.0..200_000.0
            "proximity" -> 0.0..100.0
            "motion" -> 0.0..100.0
            else -> 1.0..1_000_000.0
        }
        if (trigger.enterThreshold !in range ||
            trigger.exitThreshold !in range
        ) {
            return "threshold is outside the ${trigger.kind} range"
        }
        if (trigger.mode == "above" &&
            trigger.exitThreshold >= trigger.enterThreshold
        ) {
            return "above triggers need exitThreshold < enterThreshold " +
                "(the hysteresis band)"
        }
        if (trigger.mode == "below" &&
            trigger.exitThreshold <= trigger.enterThreshold
        ) {
            return "below triggers need exitThreshold > enterThreshold " +
                "(the hysteresis band)"
        }
        if (trigger.minimumIntervalMilliseconds !in 1_000..86_400_000) {
            return "minimumIntervalMilliseconds is outside " +
                "1000..86400000"
        }
        return null
    }

    internal fun toDocument(state: State): JSONObject = JSONObject()
        .put("version", VERSION)
        .put(
            "enrolments",
            JSONObject().apply {
                for (domain in DOMAINS) {
                    val enrolment = state.enrolment(domain)
                    if (enrolment.read || enrolment.write) {
                        put(
                            domain,
                            JSONObject()
                                .put("read", enrolment.read)
                                .put("write", enrolment.write),
                        )
                    }
                }
            },
        )
        .put(
            "widgetConsents",
            JSONArray(state.widgetConsents.map { it.toJson() }),
        )
        .put("fileIndex", fileIndexDocument(state.fileIndex))
        .put(
            "sensorTriggers",
            JSONArray(state.sensorTriggers.map { it.toJson() }),
        )

    private fun fileIndexDocument(config: FileIndexConfig): JSONObject =
        JSONObject()
            .put("enabled", config.enabled)
            .put("roots", JSONArray(config.roots))
            .put("maximumFiles", config.maximumFiles)
            .put("extensions", JSONArray(config.extensions))

    /**
     * Persist [next] atomically and reconcile the stored index
     * with the new file-index configuration in the same lock
     * acquisition: disabling destroys the index, removing a root
     * purges its entries/reports, and any configuration change
     * invalidates the index revision so search stays gated until
     * a rebuild. The in-memory state is only replaced after the
     * write lands, so a failed save never arms anything.
     */
    fun save(next: State): Boolean = synchronized(lock) {
        saveLocked(next)
    }

    private fun saveLocked(next: State): Boolean {
        val previous = stateLocked()
        val file = file()
        if (file == null) {
            if (!inMemoryForTest) return false
            cached = next
            corruptReason = null
            reconcileIndexLocked(previous.fileIndex, next.fileIndex)
            return true
        }
        return try {
            file.parentFile?.mkdirs()
            val atomic = AtomicFile(file)
            val stream = atomic.startWrite()
            try {
                stream.write(
                    toDocument(next).toString()
                        .toByteArray(Charsets.UTF_8),
                )
                atomic.finishWrite(stream)
            } catch (exception: Exception) {
                atomic.failWrite(stream)
                throw exception
            }
            cached = next
            corruptReason = null
            reconcileIndexLocked(previous.fileIndex, next.fileIndex)
            true
        } catch (exception: Exception) {
            false
        }
    }

    /**
     * Transactional update (T8 review B3): the read, the
     * expectedRevision compare-and-swap, [transform] and the save
     * (including index purge/clear) all happen under one lock
     * acquisition, so concurrent updates serialise instead of
     * losing each other's changes and a CAS check can never pass
     * against a state that is then overwritten by a racing save.
     * A throwing [transform] saves nothing.
     */
    fun transactUpdate(
        expectedRevision: String?,
        transform: (State) -> State,
    ): State = synchronized(lock) {
        if (cached == null) loadLocked()
        if (corruptReason != null) {
            throw DikcizAutomationRequestException(
                ERROR_CORRUPT,
                "Data surface state is corrupt and fails closed; " +
                    "reset it on the phone",
            )
        }
        val current = stateLocked()
        if (!expectedRevision.isNullOrEmpty() &&
            expectedRevision != revision(current)
        ) {
            throw DikcizAutomationRequestException(
                ERROR_CONFLICT,
                "Data surface state changed since it was read; " +
                    "re-read and retry",
            )
        }
        val next = transform(current)
        if (!saveLocked(next)) {
            throw DikcizAutomationRequestException(
                DikcizNativeCommands.ERROR_FAILED,
                "Data surface state could not be stored",
            )
        }
        next
    }

    /**
     * Phone-only corrupt-state recovery: back to all-off defaults.
     * State save and index destruction are one transaction, so a
     * racing rebuild or update cannot resurrect either half.
     */
    fun reset(): Boolean = synchronized(lock) {
        saveLocked(State())
    }

    // ---- file index storage -------------------------------------------

    fun index(): FileIndex = synchronized(lock) { indexLocked() }

    /**
     * The index as search may see it (T8 review B2): only while
     * the index is enabled AND the stored index was built from
     * exactly the current configuration revision. Root removal,
     * limit/extension changes and disable all close this gate
     * immediately; only a rebuild against the current
     * configuration reopens it. Entries for roots no longer
     * enrolled are additionally purged from storage at update
     * time (see reconcileIndexLocked).
     */
    fun searchableIndex(): FileIndex = synchronized(lock) {
        val config = stateLocked().fileIndex
        val index = indexLocked()
        if (!config.enabled ||
            index.configRevision != fileIndexConfigRevision(config)
        ) {
            FileIndex()
        } else {
            val rootIds = config.roots.map(::rootId).toSet()
            if (index.entries.all { it.rootId in rootIds }) {
                index
            } else {
                // Defence in depth: a stored index that somehow
                // still names a removed root never serves it.
                index.copy(
                    entries = index.entries.filter {
                        it.rootId in rootIds
                    },
                )
            }
        }
    }

    fun searchableEntryCount(): Int = searchableIndex().entries.size

    private fun loadIndexLocked(): FileIndex {
        val file = indexFile() ?: return FileIndex()
        if (!file.isFile || file.length() > MAXIMUM_INDEX_BYTES) {
            return FileIndex()
        }
        return try {
            val document = JSONObject(file.readText(Charsets.UTF_8))
            if (document.optInt("version", -1) != VERSION) {
                return FileIndex()
            }
            val entriesArray = document.optJSONArray("entries")
                ?: JSONArray()
            if (entriesArray.length() > HARD_MAXIMUM_FILES) {
                return FileIndex()
            }
            val entries = (0 until entriesArray.length()).map { index ->
                val entry = entriesArray.getJSONObject(index)
                IndexEntry(
                    id = entry.getString("id"),
                    rootId = entry.getString("rootId"),
                    name = entry.getString("name"),
                    relativePath = entry.getString("relativePath"),
                    path = entry.getString("path"),
                    sizeBytes = entry.getLong("sizeBytes"),
                    modifiedMilliseconds =
                        entry.getLong("modifiedMilliseconds"),
                    extension = entry.optString("extension"),
                )
            }
            val rootsArray = document.optJSONArray("roots") ?: JSONArray()
            val roots = (0 until rootsArray.length()).map { index ->
                val root = rootsArray.getJSONObject(index)
                RootReport(
                    rootId = root.getString("rootId"),
                    root = root.getString("root"),
                    state = root.getString("state"),
                    indexed = root.optInt("indexed"),
                    skippedSymlinks = root.optInt("skippedSymlinks"),
                    skippedHidden = root.optInt("skippedHidden"),
                    skippedProtected = root.optInt("skippedProtected"),
                    truncated = root.optBoolean("truncated"),
                )
            }
            FileIndex(
                builtAtMilliseconds =
                    document.optLong("builtAtMilliseconds"),
                configRevision = document.optString("configRevision"),
                entries = entries,
                roots = roots,
                truncated = document.optBoolean("truncated"),
            )
        } catch (exception: Exception) {
            // A corrupt index is an empty index, never a partial one.
            FileIndex()
        }
    }

    private fun saveIndexLocked(index: FileIndex): Boolean {
        val file = indexFile()
        if (file == null) {
            if (!inMemoryForTest) return false
            cachedIndex = index
            return true
        }
        return try {
            file.parentFile?.mkdirs()
            val document = JSONObject()
                .put("version", VERSION)
                .put(
                    "builtAtMilliseconds",
                    index.builtAtMilliseconds,
                )
                .put("configRevision", index.configRevision)
                .put("truncated", index.truncated)
                .put(
                    "roots",
                    JSONArray(index.roots.map { it.toJson() }),
                )
                .put(
                    "entries",
                    JSONArray(index.entries.map { it.toJson() }),
                )
            val bytes = document.toString()
                .toByteArray(Charsets.UTF_8)
            if (bytes.size > MAXIMUM_INDEX_BYTES) return false
            val atomic = AtomicFile(file)
            val stream = atomic.startWrite()
            try {
                stream.write(bytes)
                atomic.finishWrite(stream)
            } catch (exception: Exception) {
                atomic.failWrite(stream)
                throw exception
            }
            cachedIndex = index
            true
        } catch (exception: Exception) {
            false
        }
    }

    /**
     * Save a rebuilt index only if the configuration it was
     * walked from is still the current, enabled configuration
     * (T8 review B2/B3). The recheck and the save share the state
     * lock with updates/reset, so a disable, root removal or
     * reset that lands during the walk wins: the stale rebuild
     * is discarded instead of resurrecting purged metadata.
     * Returns false when the configuration moved on.
     */
    internal fun saveIndexIfConfigCurrent(
        index: FileIndex,
        walkedConfigRevision: String,
    ): Boolean = synchronized(lock) {
        val config = stateLocked().fileIndex
        if (!config.enabled ||
            fileIndexConfigRevision(config) != walkedConfigRevision
        ) {
            false
        } else {
            saveIndexLocked(index)
        }
    }

    /**
     * Bring the stored index in line with a just-saved
     * configuration, under the state lock: disabled destroys it;
     * removed roots purge their entries and reports; any other
     * configuration change invalidates the stored revision so
     * the search gate stays closed until a rebuild.
     */
    private fun reconcileIndexLocked(
        previous: FileIndexConfig,
        next: FileIndexConfig,
    ) {
        if (!next.enabled) {
            clearIndexLocked()
            return
        }
        if (previous == next) return
        val index = indexLocked()
        if (index.entries.isEmpty() && index.roots.isEmpty()) return
        val rootIds = next.roots.map(::rootId).toSet()
        val purged = index.copy(
            // Invalidate: the remaining entries were not built
            // from this configuration, so search stays gated
            // until a rebuild even if the old configuration is
            // later restored verbatim.
            configRevision = "",
            entries = index.entries.filter { it.rootId in rootIds },
            roots = index.roots.filter { it.root in next.roots },
        )
        if (!saveIndexLocked(purged)) {
            // Purge could not be stored: destroy the index
            // rather than leave removed-root metadata on disk.
            // (The revision gate already withholds it from
            // search either way.)
            clearIndexLocked()
        }
    }

    /** Disabling the index destroys the stored metadata copy. */
    fun clearIndex() {
        synchronized(lock) { clearIndexLocked() }
    }

    private fun clearIndexLocked() {
        cachedIndex = FileIndex()
        runCatching { indexFile()?.delete() }
    }

    fun rootId(root: String): String =
        "root-" + DikcizBridges.sha256Hex(normalizePath(root))
            .take(12)

    fun entryId(rootId: String, relativePath: String): String =
        DikcizBridges.sha256Hex("$rootId\n$relativePath").take(24)

    /**
     * Rebuild the metadata index from the enrolled roots. Bounded
     * by maximumFiles, depth, visited entries and a wall-clock
     * budget; truncation is reported, never silent. Symlinks are
     * never followed, hidden entries are skipped, and the
     * Frecency config tree / protected private roots are pruned
     * on canonical paths even inside an enrolled ancestor root.
     * File contents are never opened.
     */
    fun rebuildIndex(nowMilliseconds: Long): FileIndex {
        synchronized(rebuildLock) {
            val config = state().fileIndex
            val walkedConfigRevision =
                fileIndexConfigRevision(config)
            if (!config.enabled) {
                throw DikcizAutomationRequestException(
                    ERROR_DISABLED,
                    "The file index is disabled; the owner enables " +
                        "it and enrols roots on the phone in Data " +
                        "surface settings",
                )
            }
            if (config.roots.isEmpty()) {
                throw DikcizAutomationRequestException(
                    ERROR_DISABLED,
                    "No file-index roots are enrolled",
                )
            }
            val deadline = System.nanoTime() +
                REBUILD_BUDGET_NANOSECONDS
            val entries = mutableListOf<IndexEntry>()
            val reports = mutableListOf<RootReport>()
            var visited = 0
            var anyRootReadable = false
            for (rootPath in config.roots) {
                val id = rootId(rootPath)
                val canonicalRoot = runCatching {
                    File(rootPath).canonicalFile
                }.getOrNull()
                if (canonicalRoot == null ||
                    validateRootPath(canonicalRoot.path) != null ||
                    DikcizFileCommands.isProtectedPath(canonicalRoot) ||
                    DikcizFileCommands.isCredentialPath(canonicalRoot)
                ) {
                    reports += RootReport(id, rootPath, "refused")
                    continue
                }
                if (!canonicalRoot.isDirectory) {
                    reports += RootReport(id, rootPath, "missing")
                    continue
                }
                anyRootReadable = true
                var indexed = 0
                var skippedSymlinks = 0
                var skippedHidden = 0
                var skippedProtected = 0
                var truncated = false
                // Breadth-first with sorted children: deterministic
                // truncation (shallow entries survive the cap).
                val queue = ArrayDeque<Pair<File, Int>>()
                queue.add(canonicalRoot to 0)
                while (queue.isNotEmpty()) {
                    if (entries.size >= config.maximumFiles ||
                        visited >= MAXIMUM_VISITED ||
                        System.nanoTime() > deadline
                    ) {
                        truncated = true
                        break
                    }
                    val (directory, depth) = queue.removeFirst()
                    val children = runCatching {
                        directory.listFiles()
                    }.getOrNull()
                    if (children == null) {
                        skippedProtected++
                        continue
                    }
                    for (child in children.sortedBy { it.name }) {
                        visited++
                        if (visited >= MAXIMUM_VISITED ||
                            System.nanoTime() > deadline
                        ) {
                            truncated = true
                            break
                        }
                        if (child.name.startsWith(".")) {
                            skippedHidden++
                            continue
                        }
                        if (Files.isSymbolicLink(child.toPath())) {
                            skippedSymlinks++
                            continue
                        }
                        val canonical = runCatching {
                            child.canonicalFile
                        }.getOrNull() ?: continue
                        // Canonical escape check: a child that
                        // resolves outside the enrolled root (bind
                        // mount, race) is never indexed.
                        if (canonical.path != canonicalRoot.path &&
                            !canonical.path.startsWith(
                                canonicalRoot.path + File.separator,
                            )
                        ) {
                            skippedProtected++
                            continue
                        }
                        if (isDikcizTreePath(
                                normalizePath(canonical.path),
                            ) ||
                            DikcizFileCommands.isProtectedPath(
                                canonical,
                            ) ||
                            DikcizFileCommands.isCredentialPath(
                                canonical,
                            )
                        ) {
                            skippedProtected++
                            continue
                        }
                        if (canonical.isDirectory) {
                            if (depth < MAXIMUM_DEPTH) {
                                queue.add(canonical to depth + 1)
                            } else {
                                truncated = true
                            }
                            continue
                        }
                        if (!canonical.isFile) continue
                        val extension = canonical.extension
                            .lowercase()
                        if (config.extensions.isNotEmpty() &&
                            extension !in config.extensions
                        ) {
                            continue
                        }
                        if (entries.size >= config.maximumFiles) {
                            truncated = true
                            break
                        }
                        val relative = canonical.path.removePrefix(
                            canonicalRoot.path + File.separator,
                        )
                        entries += IndexEntry(
                            id = entryId(id, relative),
                            rootId = id,
                            name = canonical.name.take(
                                MAXIMUM_NAME_CHARACTERS,
                            ),
                            relativePath = relative,
                            path = canonical.path,
                            sizeBytes = canonical.length(),
                            modifiedMilliseconds =
                                canonical.lastModified(),
                            extension = extension,
                        )
                        indexed++
                    }
                }
                reports += RootReport(
                    rootId = id,
                    root = rootPath,
                    state = if (truncated) "truncated" else "indexed",
                    indexed = indexed,
                    skippedSymlinks = skippedSymlinks,
                    skippedHidden = skippedHidden,
                    skippedProtected = skippedProtected,
                    truncated = truncated,
                )
            }
            rebuildWalkHookForTest?.invoke()
            if (!anyRootReadable) {
                // Every root failed: keep the previous index and
                // report honestly instead of replacing it with an
                // empty one that looks like "no files". Still
                // recheck the configuration first: a root removed
                // or index disabled during the walk must not have
                // its purged metadata written back.
                val previous = index()
                val failed = previous.copy(roots = reports)
                if (!saveIndexIfConfigCurrent(
                        failed, walkedConfigRevision,
                    )
                ) {
                    throw rebuildSuperseded()
                }
                return failed
            }
            val built = FileIndex(
                builtAtMilliseconds = nowMilliseconds,
                configRevision = walkedConfigRevision,
                entries = entries,
                roots = reports,
                truncated = reports.any { it.truncated },
            )
            if (!saveIndexIfConfigCurrent(
                    built, walkedConfigRevision,
                )
            ) {
                // Either the configuration changed during the
                // walk (disable/root removal/reset won the race
                // and this result is discarded) or storage
                // failed; distinguish by re-reading the config.
                val current = state().fileIndex
                if (!current.enabled ||
                    fileIndexConfigRevision(current) !=
                    walkedConfigRevision
                ) {
                    throw rebuildSuperseded()
                }
                throw DikcizAutomationRequestException(
                    DikcizNativeCommands.ERROR_FAILED,
                    "The file index could not be stored",
                )
            }
            return built
        }
    }

    private fun rebuildSuperseded(): DikcizAutomationRequestException {
        val config = state().fileIndex
        return if (!config.enabled) {
            DikcizAutomationRequestException(
                ERROR_DISABLED,
                "The file index was disabled during the rebuild; " +
                    "the result was discarded",
            )
        } else {
            DikcizAutomationRequestException(
                ERROR_CONFLICT,
                "The file-index configuration changed during the " +
                    "rebuild; the result was discarded, rebuild " +
                    "again",
            )
        }
    }

    /**
     * Literal token-AND substring search over indexed metadata.
     * Ranking: exact name, name prefix, name substring, path
     * substring; then newest first. No content, no fuzzy widening.
     */
    fun searchIndex(
        query: String,
        limit: Int,
        offset: Int,
    ): Pair<List<IndexEntry>, Int> {
        val tokens = query.lowercase().split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList<IndexEntry>() to 0
        val matches = searchableIndex().entries.mapNotNull { entry ->
            val name = entry.name.lowercase()
            val path = entry.relativePath.lowercase()
            if (!tokens.all { it in name || it in path }) {
                return@mapNotNull null
            }
            val rank = when {
                tokens.size == 1 && name == tokens[0] -> 0
                tokens.all { name.startsWith(it) } -> 1
                tokens.all { it in name } -> 2
                else -> 3
            }
            entry to rank
        }.sortedWith(
            compareBy<Pair<IndexEntry, Int>> { it.second }
                .thenByDescending { it.first.modifiedMilliseconds }
                .thenBy { it.first.relativePath },
        )
        return matches.drop(offset).take(limit).map { it.first } to
            matches.size
    }

    fun indexEntry(id: String): IndexEntry? =
        searchableIndex().entries.firstOrNull { it.id == id }

    private const val MAXIMUM_DEPTH = 12
    private const val MAXIMUM_VISITED = 100_000
    private const val MAXIMUM_NAME_CHARACTERS = 255
    private const val REBUILD_BUDGET_NANOSECONDS =
        30L * 1_000_000_000L
}

/**
 * Pure hysteresis evaluation for sensor triggers, separated from
 * Android sensor plumbing so the state machine is unit-testable.
 * The first reading establishes the baseline without an event;
 * transitions inside the cooldown update state but emit nothing.
 */
internal class DikcizSensorTriggerEvaluator(
    val trigger: DikcizDataSurface.SensorTrigger,
) {
    var entered: Boolean? = null
        private set
    var lastEventMilliseconds: Long = 0
        private set
    var lastValueBand: String? = null
        private set

    /** Returns "entered"/"exited" when an event should fire. */
    fun onValue(value: Double, nowMilliseconds: Long): String? {
        val nowEntered = when (trigger.mode) {
            "above" -> when {
                value >= trigger.enterThreshold -> true
                value <= trigger.exitThreshold -> false
                else -> entered
            }
            else -> when {
                value <= trigger.enterThreshold -> true
                value >= trigger.exitThreshold -> false
                else -> entered
            }
        }
        lastValueBand = band(trigger.kind, value)
        if (entered == null) {
            entered = nowEntered ?: false
            return null
        }
        if (nowEntered == null || nowEntered == entered) return null
        entered = nowEntered
        if (nowMilliseconds - lastEventMilliseconds <
            trigger.minimumIntervalMilliseconds &&
            lastEventMilliseconds != 0L
        ) {
            return null
        }
        lastEventMilliseconds = nowMilliseconds
        return if (nowEntered) "entered" else "exited"
    }

    companion object {
        /** Coarsened value band; raw readings never leave the engine. */
        fun band(kind: String, value: Double): String = when (kind) {
            "light" -> when {
                value < 10 -> "dark"
                value < 100 -> "dim"
                value < 1000 -> "indoor"
                else -> "bright"
            }
            "proximity" -> if (value < 2) "near" else "far"
            "motion" -> when {
                value < 0.5 -> "still"
                value < 3 -> "moving"
                else -> "vigorous"
            }
            else -> "steps"
        }

        /** Motion magnitude deviation from gravity (m/s^2). */
        fun motionDeviation(x: Float, y: Float, z: Float): Double {
            val magnitude = kotlin.math.sqrt(
                (x * x + y * y + z * z).toDouble(),
            )
            return kotlin.math.abs(magnitude - 9.80665)
        }
    }
}
