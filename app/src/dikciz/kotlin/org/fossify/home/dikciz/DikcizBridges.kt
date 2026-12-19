package org.fossify.home.dikciz

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * External-app bridges (design §7, R4/R7; tranche T6): Termux,
 * Tasker, Muse, roles/shortcuts and share routing.
 *
 * Enablement and allowlists are security-policy state (design
 * §2.1 P1): private `filesDir/control/bridges.json`, never in the
 * public config document, backup, sync or undo, so a config
 * writer, restore or rollback can neither enable a bridge nor
 * widen its allowlist. Every bridge defaults disabled; enabling
 * (and Tasker secret rotation, plugin-mapping revocation and
 * dormant-holder reaffirmation) is a phone-only owner-UI act.
 * Allowlist/destination edits are owner-only (owner UI or owner
 * token); explicit `command.bridges*` grants and the
 * `commandBridges` script bucket are inert, exactly like policy
 * authoring.
 *
 * Dormant grants (R4): enabling a bridge bumps its private
 * feature epoch and clears reaffirmations. A scoped token created
 * before the epoch that holds the bridge grant, and any
 * script/rule holder (scripts carry no trustworthy creation
 * time), is suspended for that bridge until the owner reaffirms
 * the holder on the phone. Grants issued after enablement are
 * active normally. No enablement silently arms pre-existing
 * holders.
 *
 * A corrupt state file fails closed: every bridge reports
 * disabled and no allowlist is honoured, until the owner repairs
 * it with a phone-only reset (`bridgesUpdate {reset:true}`).
 */
internal object DikcizBridges {
    const val TYPE_GET = "bridgesGet"
    const val TYPE_UPDATE = "bridgesUpdate"
    const val TYPE_TERMUX_STATUS = "termuxStatus"
    const val TYPE_TERMUX_RUN = "termuxRun"
    const val TYPE_TASKER_RUN = "taskerRun"
    const val TYPE_MUSE_STATUS = "museStatus"
    const val TYPE_MUSE_OPEN = "museOpen"
    const val TYPE_ROLES_LIST = "rolesList"
    const val TYPE_ROLE_REQUEST = "roleRequest"
    const val TYPE_APP_SHORTCUTS = "appShortcuts"
    const val TYPE_SHORTCUT_LAUNCH = "shortcutLaunch"
    const val TYPE_SHORTCUT_PIN = "shortcutPin"
    const val TYPE_OWN_SHORTCUTS_PUBLISH = "ownShortcutsPublish"
    const val TYPE_SHARE_SEND = "shareSend"
    const val TYPE_SHARE_INBOX_LIST = "shareInboxList"
    const val TYPE_SHARE_INBOX_MANAGE = "shareInboxManage"
    const val TYPE_INTENT_TYPED = "intentTyped"

    val TYPES = setOf(
        TYPE_GET, TYPE_UPDATE, TYPE_TERMUX_STATUS, TYPE_TERMUX_RUN,
        TYPE_TASKER_RUN, TYPE_MUSE_STATUS, TYPE_MUSE_OPEN,
        TYPE_ROLES_LIST, TYPE_ROLE_REQUEST, TYPE_APP_SHORTCUTS,
        TYPE_SHORTCUT_LAUNCH, TYPE_SHORTCUT_PIN,
        TYPE_OWN_SHORTCUTS_PUBLISH, TYPE_SHARE_SEND,
        TYPE_SHARE_INBOX_LIST, TYPE_SHARE_INBOX_MANAGE,
        TYPE_INTENT_TYPED,
    )

    /** Owner-only, non-delegable bridge administration/content. */
    val OWNER_ONLY_TYPES = setOf(
        TYPE_GET, TYPE_UPDATE, TYPE_OWN_SHORTCUTS_PUBLISH,
        TYPE_SHARE_INBOX_LIST, TYPE_SHARE_INBOX_MANAGE,
    )

    const val BRIDGE_TERMUX = "termux"
    const val BRIDGE_TASKER = "tasker"
    const val BRIDGE_MUSE = "muse"
    const val BRIDGE_SHARE = "share"
    val BRIDGES = listOf(BRIDGE_TERMUX, BRIDGE_TASKER, BRIDGE_MUSE, BRIDGE_SHARE)

    const val TERMUX_PACKAGE = "com.termux"
    const val TERMUX_PERMISSION = "com.termux.permission.RUN_COMMAND"
    const val TERMUX_RUN_COMMAND_SERVICE =
        "com.termux.app.RunCommandService"

    /** Termux build variants for the RUN_COMMAND bridge. */
    const val TERMUX_VARIANT_GOOGLE_PLAY = "google_play"
    const val TERMUX_VARIANT_RUN_COMMAND = "run_command"
    const val TERMUX_VARIANT_UNKNOWN_NO_RUN_COMMAND =
        "unknown_no_run_command"
    const val TERMUX_VARIANT_NOT_INSTALLED = "not_installed"

    /**
     * What the installed Termux build can actually do for this
     * bridge. The Google Play build strips the whole
     * RUN_COMMAND API for Play review: it defines neither
     * [TERMUX_PERMISSION] nor [TERMUX_RUN_COMMAND_SERVICE], so
     * there is no permission to grant, no Settings toggle and
     * `pm grant` fails with "Unknown permission" (verified live
     * 2026-12-19). Only the F-Droid/GitHub builds define it.
     * [detail] is the plain explanation shown in status, run
     * errors and the Bridges checklist; it must never tell the
     * owner to grant a permission that does not exist.
     */
    data class TermuxApiInfo(
        val variant: String,
        val runCommandApiAvailable: Boolean,
        val runCommandServicePresent: Boolean,
        val runCommandPermissionDefined: Boolean,
        val detail: String,
    )

    /**
     * Pure classifier: the API is available only when the
     * permission is defined AND the service exists. A
     * `googleplay.*` versionName is the Play build even if a
     * future Play build restores the API (then
     * [TermuxApiInfo.runCommandApiAvailable] is true and the
     * normal grant flow applies).
     */
    fun classifyTermuxApi(
        installed: Boolean,
        versionName: String?,
        permissionDefined: Boolean,
        servicePresent: Boolean,
    ): TermuxApiInfo {
        if (!installed) {
            return TermuxApiInfo(
                variant = TERMUX_VARIANT_NOT_INSTALLED,
                runCommandApiAvailable = false,
                runCommandServicePresent = false,
                runCommandPermissionDefined = false,
                detail = "Termux is not installed (or not " +
                    "visible to Frecency).",
            )
        }
        val available = permissionDefined && servicePresent
        val variant = when {
            versionName?.startsWith("googleplay.") == true ->
                TERMUX_VARIANT_GOOGLE_PLAY
            permissionDefined -> TERMUX_VARIANT_RUN_COMMAND
            else -> TERMUX_VARIANT_UNKNOWN_NO_RUN_COMMAND
        }
        val detail = when {
            available ->
                "This Termux build includes the RUN_COMMAND " +
                    "API. Grant RUN_COMMAND to Frecency and " +
                    "set allow-external-apps=true in Termux."
            variant == TERMUX_VARIANT_GOOGLE_PLAY ->
                "Google Play Termux does not include the " +
                    "RUN_COMMAND API: it defines no " +
                    "RUN_COMMAND permission and has no " +
                    "RunCommandService, so there is nothing " +
                    "to grant and no Settings toggle exists. " +
                    "Install the F-Droid or GitHub Termux " +
                    "build to use this bridge. " +
                    TERMUX_VARIANT_SWITCH_NOTE
            !permissionDefined ->
                "This Termux build does not define the " +
                    "RUN_COMMAND permission, so there is " +
                    "nothing to grant. Install the F-Droid " +
                    "or GitHub Termux build to use this " +
                    "bridge. " + TERMUX_VARIANT_SWITCH_NOTE
            else ->
                "This Termux build defines the RUN_COMMAND " +
                    "permission but has no RunCommandService, " +
                    "so commands cannot run. Install the " +
                    "F-Droid or GitHub Termux build to use " +
                    "this bridge. " +
                    TERMUX_VARIANT_SWITCH_NOTE
        }
        return TermuxApiInfo(
            variant = variant,
            runCommandApiAvailable = available,
            runCommandServicePresent = servicePresent,
            runCommandPermissionDefined = permissionDefined,
            detail = detail,
        )
    }

    const val TERMUX_VARIANT_SWITCH_NOTE =
        "Switching Termux variant means a different signer: " +
            "back up your Termux home first, uninstall the " +
            "current build, install the F-Droid/GitHub " +
            "build, restore, and use matching plugins. " +
            "The Muse SSH route into Termux is unaffected."
    const val TASKER_PACKAGE = "net.dinglisch.android.tasker"
    const val TASKER_PACKAGE_MARKET = "net.dinglisch.android.taskerm"
    const val TASKER_PERMISSION = "net.dinglisch.android.tasker.PERMISSION_RUN_TASKS"
    const val MUSE_PACKAGE = "com.facebook.aura"

    const val ERROR_DISABLED = "bridge_disabled"
    const val ERROR_NOT_ENROLLED = "bridge_not_enrolled"
    const val ERROR_SUSPENDED = "bridge_grant_suspended"
    const val ERROR_CONFLICT = "bridges_revision_conflict"
    const val ERROR_CORRUPT = "bridges_state_corrupt"

    const val MAXIMUM_ROOTS = 16
    const val MAXIMUM_TASKS = 64
    const val MAXIMUM_DESTINATIONS = 32
    const val MAXIMUM_PLUGIN_MAPPINGS = 32
    const val MAXIMUM_REAFFIRMED = 256
    const val MAXIMUM_DOCUMENT_BYTES = 256 * 1024
    const val TASKER_TIMESTAMP_WINDOW_MILLISECONDS = 120_000L
    const val TASKER_SECRET_OVERLAP_MILLISECONDS = 24L * 60 * 60 * 1000
    const val MAXIMUM_REPLAY_NONCES = 512

    val DEFAULT_TERMUX_ROOTS = listOf(
        "/data/data/com.termux/files/home",
        "/data/data/com.termux/files/usr",
    )

    val DESTINATION_KINDS = setOf("muse", "app", "chooser", "note")
    val OWN_SHORTCUT_KINDS = setOf(
        "home", "drawer", "askMuse", "askMuseVoice", "askMuseType",
        "shareInbox", "bridges",
    )

    private const val FILE_NAME = "bridges.json"
    private const val VERSION = 1
    private val lock = Any()
    private val random = SecureRandom()

    @Volatile private var attachedContext: Context? = null
    @Volatile private var cached: State? = null
    @Volatile private var corruptReason: String? = null

    data class Destination(
        val id: String,
        val label: String,
        val kind: String,
        val packageName: String? = null,
        val component: String? = null,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("id", id).put("label", label).put("kind", kind)
            .apply {
                packageName?.let { put("packageName", it) }
                component?.let { put("component", it) }
            }
    }

    data class PluginMapping(
        val id: String,
        val eventName: String,
        val variables: Map<String, String>,
        val secretDigest: String,
        val createdAt: Long,
    )

    data class BridgeState(
        val enabled: Boolean = false,
        val epoch: Long = 0,
        val reaffirmedHolders: Set<String> = emptySet(),
    )

    data class State(
        val termux: BridgeState = BridgeState(),
        val termuxRoots: List<String> = DEFAULT_TERMUX_ROOTS,
        val tasker: BridgeState = BridgeState(),
        val taskerInboundEnabled: Boolean = false,
        val taskerTasks: List<String> = emptyList(),
        // HMAC secrets: current plus previous inside its overlap
        // window. Never returned by any command; bridgesGet reports
        // presence and rotation time only.
        val taskerSecret: String? = null,
        val taskerSecretRotatedAt: Long = 0,
        val taskerPreviousSecret: String? = null,
        val taskerPreviousSecretUntil: Long = 0,
        val pluginMappings: List<PluginMapping> = emptyList(),
        val muse: BridgeState = BridgeState(),
        // Owner-configured Muse chat deep-link template
        // (0.57.0); private state, never in public config.
        // Null = no deep link configured; opens fall back to a
        // plain launch and say so. See DikcizMuseIntegration.
        val museDeepLinkTemplate: String? = null,
        val share: BridgeState = BridgeState(),
        val shareDestinations: List<Destination> = listOf(
            Destination("muse", "Ask Muse", "muse"),
            Destination("chooser", "Choose app", "chooser"),
            Destination("note", "Save as note", "note"),
        ),
        // Auto-forward applies to text only, never streams, and
        // only to this allowlisted destination id.
        val shareAutoForwardTextDestinationId: String? = null,
        val replayNonces: List<Pair<String, Long>> = emptyList(),
    ) {
        fun bridge(name: String): BridgeState = when (name) {
            BRIDGE_TERMUX -> termux
            BRIDGE_TASKER -> tasker
            BRIDGE_MUSE -> muse
            else -> share
        }

        fun withBridge(name: String, value: BridgeState): State = when (name) {
            BRIDGE_TERMUX -> copy(termux = value)
            BRIDGE_TASKER -> copy(tasker = value)
            BRIDGE_MUSE -> copy(muse = value)
            else -> copy(share = value)
        }
    }

    fun attach(context: Context) {
        attachedContext = context.applicationContext
        synchronized(lock) { if (cached == null) loadLocked() }
    }

    private fun file(): File? = attachedContext?.let {
        File(it.filesDir, "control/$FILE_NAME")
    }

    /** Current state; corrupt storage fails closed to all-disabled. */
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
                throw IllegalStateException("bridges document too large")
            }
            val document = JSONObject(file.readText(Charsets.UTF_8))
            cached = parse(document)
            corruptReason = null
        } catch (exception: Exception) {
            // Fail closed: no bridge is enabled and no allowlist is
            // honoured from a document we cannot fully validate.
            cached = State()
            corruptReason = exception.javaClass.simpleName
        }
    }

    internal fun parse(document: JSONObject): State {
        requireKeys(
            document,
            setOf(
                "version", "termux", "termuxRoots", "tasker",
                "taskerInboundEnabled", "taskerTasks", "taskerSecret",
                "taskerSecretRotatedAt", "taskerPreviousSecret",
                "taskerPreviousSecretUntil", "pluginMappings", "muse",
                "share", "shareDestinations",
                "shareAutoForwardTextDestinationId", "replayNonces",
                "museDeepLinkTemplate",
                "inboundRejected", "inboundAccepted",
                "termuxResultRejected",
            ),
            "bridges",
        )
        if (document.optInt("version", -1) != VERSION) {
            throw IllegalStateException("unsupported bridges version")
        }
        val destinations = objectList(document, "shareDestinations", MAXIMUM_DESTINATIONS)
            .map { parseDestination(it) }
        if (destinations.map { it.id.lowercase() }.distinct().size != destinations.size) {
            throw IllegalStateException("duplicate destination id")
        }
        val mappings = objectList(document, "pluginMappings", MAXIMUM_PLUGIN_MAPPINGS)
            .map { entry ->
                requireKeys(
                    entry,
                    setOf("id", "eventName", "variables", "secretDigest", "createdAt"),
                    "pluginMapping",
                )
                PluginMapping(
                    id = boundedString(entry, "id", 64),
                    eventName = boundedString(entry, "eventName", 64),
                    variables = stringMap(entry.optJSONObject("variables"), 16, 512),
                    secretDigest = boundedString(entry, "secretDigest", 128),
                    createdAt = entry.optLong("createdAt", 0),
                )
            }
        val nonces = objectList(document, "replayNonces", MAXIMUM_REPLAY_NONCES)
            .map {
                boundedString(it, "nonce", 128) to it.optLong("seenAt", 0)
            }
        return State(
            termux = parseBridge(document.optJSONObject("termux")),
            termuxRoots = stringList(document, "termuxRoots", MAXIMUM_ROOTS, 512)
                .ifEmpty { DEFAULT_TERMUX_ROOTS },
            tasker = parseBridge(document.optJSONObject("tasker")),
            taskerInboundEnabled = document.optBoolean("taskerInboundEnabled", false),
            taskerTasks = stringList(document, "taskerTasks", MAXIMUM_TASKS, 128),
            taskerSecret = document.optString("taskerSecret").ifEmpty { null },
            taskerSecretRotatedAt = document.optLong("taskerSecretRotatedAt", 0),
            taskerPreviousSecret =
                document.optString("taskerPreviousSecret").ifEmpty { null },
            taskerPreviousSecretUntil =
                document.optLong("taskerPreviousSecretUntil", 0),
            pluginMappings = mappings,
            muse = parseBridge(document.optJSONObject("muse")),
            museDeepLinkTemplate =
                document.optString("museDeepLinkTemplate")
                    .ifEmpty { null }
                    ?.also { template ->
                        DikcizMuseIntegration.templateError(template)
                            ?.let { throw IllegalStateException(it) }
                    },
            share = parseBridge(document.optJSONObject("share")),
            shareDestinations = destinations,
            shareAutoForwardTextDestinationId =
                document.optString("shareAutoForwardTextDestinationId")
                    .ifEmpty { null },
            replayNonces = nonces,
            // Legacy inbound/termux counters in pre-0.46.1 documents
            // are accepted and ignored: counters are in-memory only
            // (B3), never persisted by exported receivers.
        )
    }

    private fun parseBridge(document: JSONObject?): BridgeState {
        if (document == null) return BridgeState()
        requireKeys(document, setOf("enabled", "epoch", "reaffirmedHolders"), "bridge")
        return BridgeState(
            enabled = document.optBoolean("enabled", false),
            epoch = document.optLong("epoch", 0),
            reaffirmedHolders = stringList(
                document, "reaffirmedHolders", MAXIMUM_REAFFIRMED, 160,
            ).toSet(),
        )
    }

    internal fun parseDestination(document: JSONObject): Destination {
        requireKeys(
            document,
            setOf("id", "label", "kind", "packageName", "component"),
            "destination",
        )
        val destination = Destination(
            id = boundedString(document, "id", 64),
            label = boundedString(document, "label", 80),
            kind = boundedString(document, "kind", 32),
            packageName = document.optString("packageName").ifEmpty { null },
            component = document.optString("component").ifEmpty { null },
        )
        validateDestination(destination)?.let { throw IllegalStateException(it) }
        return destination
    }

    /** Returns a validation error, or null when the destination is sound. */
    internal fun validateDestination(destination: Destination): String? {
        if (!Regex("[A-Za-z][A-Za-z0-9_-]{0,63}").matches(destination.id)) {
            return "destination id is invalid"
        }
        if (destination.label.isBlank() || destination.label.length > 80 ||
            destination.label.any { it.isISOControl() }
        ) {
            return "destination label is invalid"
        }
        if (destination.kind !in DESTINATION_KINDS) {
            return "destination kind must be one of ${DESTINATION_KINDS.sorted()}"
        }
        if (destination.kind == "app") {
            val packageName = destination.packageName
                ?: return "app destination requires packageName"
            if (!isPackageName(packageName)) return "destination packageName is invalid"
            destination.component?.let { component ->
                val parsed = parseComponent(component)
                    ?: return "destination component is invalid"
                if (parsed.first != packageName) {
                    return "destination component package must match packageName"
                }
            }
        } else if (destination.packageName != null || destination.component != null) {
            return "only app destinations carry packageName/component"
        }
        return null
    }

    /**
     * Pure flattened-component parse (package/class or
     * package/.Class) so validation is unit-testable without
     * Android stubs. Returns package to class, or null.
     */
    internal fun parseComponent(value: String): Pair<String, String>? {
        val packageName = value.substringBefore('/', "")
        val className = value.substringAfter('/', "")
        if (!isPackageName(packageName) || className.isEmpty() ||
            className.length > 255
        ) {
            return null
        }
        val fullClass = if (className.startsWith(".")) {
            packageName + className
        } else {
            className
        }
        if (!Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_$]*)+")
                .matches(fullClass)
        ) {
            return null
        }
        return packageName to fullClass
    }

    internal fun isPackageName(value: String): Boolean =
        Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+").matches(value) &&
            value.length <= 255

    internal fun toDocument(state: State): JSONObject {
        fun bridge(value: BridgeState) = JSONObject()
            .put("enabled", value.enabled)
            .put("epoch", value.epoch)
            .put("reaffirmedHolders", JSONArray(value.reaffirmedHolders.sorted()))
        return JSONObject()
            .put("version", VERSION)
            .put("termux", bridge(state.termux))
            .put("termuxRoots", JSONArray(state.termuxRoots))
            .put("tasker", bridge(state.tasker))
            .put("taskerInboundEnabled", state.taskerInboundEnabled)
            .put("taskerTasks", JSONArray(state.taskerTasks))
            .put("taskerSecret", state.taskerSecret ?: "")
            .put("taskerSecretRotatedAt", state.taskerSecretRotatedAt)
            .put("taskerPreviousSecret", state.taskerPreviousSecret ?: "")
            .put("taskerPreviousSecretUntil", state.taskerPreviousSecretUntil)
            .put(
                "pluginMappings",
                JSONArray(state.pluginMappings.map { mapping ->
                    JSONObject()
                        .put("id", mapping.id)
                        .put("eventName", mapping.eventName)
                        .put("variables", JSONObject(mapping.variables))
                        .put("secretDigest", mapping.secretDigest)
                        .put("createdAt", mapping.createdAt)
                }),
            )
            .put("muse", bridge(state.muse))
            .put("museDeepLinkTemplate", state.museDeepLinkTemplate ?: "")
            .put("share", bridge(state.share))
            .put(
                "shareDestinations",
                JSONArray(state.shareDestinations.map(Destination::toJson)),
            )
            .put(
                "shareAutoForwardTextDestinationId",
                state.shareAutoForwardTextDestinationId ?: "",
            )
            .put(
                "replayNonces",
                JSONArray(state.replayNonces.map { (nonce, seenAt) ->
                    JSONObject().put("nonce", nonce).put("seenAt", seenAt)
                }),
            )
    }

    /** Revision over the non-secret projection (CAS for updates). */
    fun revision(state: State = state()): String {
        val document = toDocument(state)
        // Secrets and replay/counter churn are not part of the
        // authoring revision: an inbound Tasker call must not make
        // the owner's next bridgesUpdate conflict.
        document.remove("taskerSecret")
        document.remove("taskerPreviousSecret")
        document.remove("replayNonces")
        val mappings = document.optJSONArray("pluginMappings")
        if (mappings != null) {
            for (index in 0 until mappings.length()) {
                mappings.optJSONObject(index)?.remove("secretDigest")
            }
        }
        return sha256Hex(canonical(document))
    }

    internal fun canonical(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> value.keys().asSequence().sorted()
            .joinToString(",", "{", "}") { key ->
                JSONObject.quote(key) + ":" + canonical(value.opt(key))
            }
        is JSONArray -> (0 until value.length())
            .joinToString(",", "[", "]") { canonical(value.opt(it)) }
        is String -> JSONObject.quote(value)
        is Boolean, is Number -> value.toString()
        else -> JSONObject.quote(value.toString())
    }

    fun sha256Hex(text: String): String =
        DikcizCanonicalJson.sha256Hex(text.toByteArray(Charsets.UTF_8))

    fun hmacHex(secret: String, canonicalPayload: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return DikcizCanonicalJson.hex(mac.doFinal(canonicalPayload.toByteArray(Charsets.UTF_8)))
    }

    fun constantTimeEquals(left: String, right: String): Boolean =
        MessageDigest.isEqual(
            left.toByteArray(Charsets.UTF_8),
            right.toByteArray(Charsets.UTF_8),
        )

    fun newSecret(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return DikcizCanonicalJson.hex(bytes)
    }

    fun newId(prefix: String): String {
        val bytes = ByteArray(8)
        random.nextBytes(bytes)
        return prefix + DikcizCanonicalJson.hex(bytes)
    }

    /**
     * Persist a mutated state atomically; returns the new state.
     * When stored state is corrupt, updates are no-ops (counters,
     * nonce cache) so a corrupt document is never silently
     * overwritten by defaults; only an explicit owner reset
     * ([force]) clears corruption.
     */
    fun update(
        force: Boolean = false,
        transform: (State) -> State,
    ): State = synchronized(lock) {
        val current = cached ?: run {
            loadLocked()
            cached ?: State()
        }
        if (corruptReason != null && !force) return@synchronized current
        val next = transform(current)
        // A no-op update persists nothing (B3): an exported
        // receiver whose recheck/replay path returns the current
        // state must not create or rewrite the document. A forced
        // reset always writes, even when it equals the fail-closed
        // in-memory default, so corruption is cleared on disk too.
        if (!force && next == current) return@synchronized current
        saveLocked(next)
        cached = next
        corruptReason = null
        next
    }

    private fun saveLocked(state: State) {
        val file = file() ?: return
        file.parentFile?.mkdirs()
        val bytes = toDocument(state).toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAXIMUM_DOCUMENT_BYTES) { "bridges document too large" }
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

    /**
     * Gate for a bridge command: enabled, not corrupt, and the
     * caller not a suspended dormant holder (R4). Owner actors
     * are never suspended. Throws with a stable error code.
     */
    fun requireBridge(actor: DikcizActor?, bridge: String) {
        if (isCorrupt()) {
            throw DikcizAutomationRequestException(
                ERROR_CORRUPT,
                "Bridge state is corrupt and fails closed; " +
                    "reset it from the phone Bridges settings",
            )
        }
        val bridgeState = state().bridge(bridge)
        if (!bridgeState.enabled) {
            throw DikcizAutomationRequestException(
                ERROR_DISABLED,
                "The $bridge bridge is disabled; the owner enables " +
                    "it on the phone in Bridges settings",
            )
        }
        // B5: suspension applies to the whole delegation lineage,
        // not only the effective actor. An owner-tap surface, job
        // or playbook wrapping a suspended dormant holder does not
        // launder it; a direct owner actor (no suspended member in
        // its lineage) is never suspended.
        for (member in actor?.lineage.orEmpty()) {
            if (member.isOwner) continue
            val holder = holderId(member) ?: continue
            if (holder in bridgeState.reaffirmedHolders) continue
            // Legacy alias: 0.46.1 enumerated rule holders as
            // rule:<id>, but rules compile to scripts and run as
            // script:<id>. An owner reaffirmation recorded under
            // the old spelling named this same unit, so honour it
            // rather than leaving the holder suspended forever.
            if (member.kind in setOf(
                    DikcizActorKind.Script, DikcizActorKind.Rule,
                ) && "rule:" + member.id in bridgeState.reaffirmedHolders
            ) {
                continue
            }
            val suspended = when (member.kind) {
                DikcizActorKind.ScopedToken ->
                    (member.access?.createdAt ?: 0) < bridgeState.epoch
                DikcizActorKind.Script, DikcizActorKind.Rule -> true
                else -> false
            }
            if (suspended) {
                throw DikcizAutomationRequestException(
                    ERROR_SUSPENDED,
                    "This grant predates the $bridge bridge enablement " +
                        "and is suspended until the owner reaffirms the " +
                        "holder on the phone (bridgesUpdate reaffirmHolders)",
                )
            }
        }
    }

    /**
     * Reconstruct the author lineage member for an agent-card
     * openMuse action (B5): the card stores only the author label,
     * so a script/rule author maps back to that holder and a token
     * author to its credential id with the holder's creation time
     * (0 = unknown/deleted, which suspends fail-closed). Owner
     * labels map to an owner member. Pure for unit tests.
     */
    internal fun cardAuthorActor(
        label: String,
        tokenCreatedAt: Long?,
    ): DikcizActor = when {
        label.startsWith("script:") ->
            DikcizActor.script(label.removePrefix("script:"), setOf("commandMuse"))
        label.startsWith("rule:") ->
            DikcizActor.rule(label.removePrefix("rule:"), setOf("commandMuse"))
        label.startsWith("ownerUi:") || label.startsWith("ownerToken:") ->
            DikcizActor.ownerUi("agentCardAuthor")
        else -> DikcizActor.token(
            DikcizRemoteAccess(
                label, "scoped", setOf("command.museOpen"),
                createdAt = tokenCreatedAt ?: 0,
            ) { true },
        )
    }

    /** Release and debug packages; both providers are own. */
    val OWN_PACKAGES = listOf(
        "eu.psyb0t.dikciz.launcher",
        "eu.psyb0t.dikciz.launcher.debug",
    )

    /**
     * B1: Frecency's own content authorities (the package itself
     * and any `<package>.<provider>` authority, e.g. the share
     * FileProvider) must never be readable through shareSend or
     * received through the share activity: a scoped holder (or an
     * external sender) naming our own provider could otherwise
     * copy the private share inbox/outbox back out to a
     * destination. The host is what follows the LAST '@'
     * (userinfo precedes it: `content://0@<own>.sharefiles/...`
     * still names our provider), and percent-escapes are decoded
     * first (bounded, repeated) so `0%40<own>.sharefiles` or a
     * double-encoded `%2540` cannot hide the separator. A port
     * suffix and trailing dot are stripped. Pure for unit tests.
     */
    internal fun isOwnAuthority(authority: String?, ownPackage: String): Boolean {
        var normalized = authority?.trim()?.lowercase() ?: return false
        repeat(3) {
            val decoded = percentDecode(normalized)
            if (decoded == normalized) return@repeat
            normalized = decoded
        }
        normalized = normalized.substringAfterLast('@')
            .substringBefore(':').trimEnd('.')
        val own = ownPackage.lowercase()
        return normalized == own || normalized.startsWith("$own.")
    }

    /** Own-authority check against both Frecency packages. */
    internal fun isOwnAuthority(authority: String?): Boolean =
        OWN_PACKAGES.any { isOwnAuthority(authority, it) }

    /** Decode `%XX` escapes; invalid escapes stay literal. Pure. */
    internal fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val decoded = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val hex = if (value[index] == '%' &&
                index + 2 < value.length
            ) {
                value.substring(index + 1, index + 3).toIntOrNull(16)
            } else {
                null
            }
            if (hex != null) {
                decoded.append(hex.toChar())
                index += 3
            } else {
                decoded.append(value[index])
                index += 1
            }
        }
        return decoded.toString()
    }

    /** Authority of a `content://` URI string, or null. Pure. */
    internal fun contentAuthority(uriText: String): String? {
        val rest = when {
            uriText.startsWith("content://", ignoreCase = true) ->
                uriText.substring("content://".length)
            else -> return null
        }
        val authority = rest.substringBefore('/').substringBefore('?')
            .substringBefore('#')
        return authority.ifEmpty { null }
    }

    /**
     * B2: Locale plugin enrolment is only honoured when the
     * activity was started for result by Tasker itself. Any other
     * caller (or a direct launch with no calling package) could
     * otherwise harvest the per-mapping secret the owner confirms.
     */
    internal fun localeCallerAllowed(callingPackage: String?): Boolean =
        callingPackage == TASKER_PACKAGE ||
            callingPackage == TASKER_PACKAGE_MARKET

    /**
     * B2 enrolment recheck, evaluated at confirm time (and again
     * inside the state update): bridge + inbound still enabled,
     * state not corrupt, and the mapping cap not reached. Returns
     * an owner-facing error or null. Pure for unit tests.
     */
    internal fun pluginEnrolmentError(
        state: State,
        corrupt: Boolean,
    ): String? = when {
        corrupt -> "Bridge state is corrupt; reset it in Bridges settings first"
        !state.tasker.enabled || !state.taskerInboundEnabled ->
            "Enable the Tasker bridge and inbound events first"
        state.pluginMappings.size >= MAXIMUM_PLUGIN_MAPPINGS ->
            "Plugin mapping limit reached; revoke a mapping first"
        else -> null
    }

    /**
     * B3 recheck predicates, evaluated again inside the state
     * update that persists a replay nonce and again immediately
     * before enqueueing an accepted event / storing a received
     * share: a bridge disabled (or state corrupted, or a plugin
     * mapping revoked) between the first check and the effect
     * must not let the effect through. Pure for unit tests.
     */
    internal fun taskerInboundAllowed(
        state: State,
        corrupt: Boolean,
    ): Boolean =
        !corrupt && state.tasker.enabled && state.taskerInboundEnabled

    internal fun pluginFireAllowed(
        state: State,
        corrupt: Boolean,
        mappingId: String,
        secretDigest: String,
    ): Boolean = taskerInboundAllowed(state, corrupt) &&
        state.pluginMappings.any { mapping ->
            mapping.id == mappingId &&
                constantTimeEquals(mapping.secretDigest, secretDigest)
        }

    internal fun shareReceiveAllowed(
        state: State,
        corrupt: Boolean,
    ): Boolean = !corrupt && state.share.enabled

    /**
     * B6: security-dialog buttons arm only after the dialog has
     * been visible for a beat, so a tap already in flight (or a
     * dialog auto-opened under the owner's finger) cannot land on
     * an approve/enable control. Pure for unit tests.
     */
    internal fun securityDialogArmed(
        shownAtUptimeMilliseconds: Long,
        downTimeUptimeMilliseconds: Long,
    ): Boolean =
        shownAtUptimeMilliseconds > 0 &&
            downTimeUptimeMilliseconds - shownAtUptimeMilliseconds >=
            SECURITY_DIALOG_ARM_DELAY_MILLISECONDS

    const val SECURITY_DIALOG_ARM_DELAY_MILLISECONDS = 750L

    fun holderId(actor: DikcizActor): String? = when (actor.kind) {
        DikcizActorKind.ScopedToken, DikcizActorKind.OwnerToken ->
            "token:" + (actor.access?.id ?: actor.id)
        // Rules compile to scripts and run under a script actor
        // (DikcizAutomationRuntime), so the runtime holder id is
        // script:<id> for both kinds; enumeration and
        // reaffirmation must name that id or they never match.
        DikcizActorKind.Script, DikcizActorKind.Rule ->
            "script:" + actor.id
        else -> null
    }

    // ---- pure validation helpers (unit-tested) --------------------

    /**
     * Lexical path normalisation for Termux paths: absolute only,
     * no `..` or `.` segments survive, no control characters, no
     * shell metacharacter requirement (argv form makes them inert,
     * but a path is a path). Returns null when invalid.
     */
    internal fun normalizeAbsolutePath(path: String): String? {
        if (path.length !in 1..1024 || !path.startsWith("/") ||
            path.any { it.isISOControl() } || '\\' in path
        ) {
            return null
        }
        val segments = mutableListOf<String>()
        for (segment in path.split("/")) {
            when (segment) {
                "", "." -> Unit
                ".." -> return null
                else -> segments += segment
            }
        }
        if (segments.isEmpty()) return null
        return "/" + segments.joinToString("/")
    }

    internal fun pathUnderRoots(path: String, roots: List<String>): Boolean {
        val normalized = normalizeAbsolutePath(path) ?: return false
        return roots.any { root ->
            val normalizedRoot = normalizeAbsolutePath(root) ?: return@any false
            normalized == normalizedRoot ||
                normalized.startsWith("$normalizedRoot/")
        }
    }

    internal fun validEventName(value: String): Boolean =
        Regex("[A-Za-z][A-Za-z0-9_.-]{0,63}").matches(value)

    internal fun validVariableName(value: String): Boolean =
        Regex("[a-z][a-z0-9_]{0,31}").matches(value)

    /**
     * Canonical Tasker inbound payload for HMAC: sorted
     * `key=value` lines over the authenticated fields. Variables
     * are sorted by name; values are length-prefixed so no
     * concatenation ambiguity exists.
     */
    internal fun taskerCanonicalPayload(
        nonce: String,
        timestamp: Long,
        eventName: String,
        variables: Map<String, String>,
    ): String = buildString {
        append("v1\n")
        append("nonce=").append(nonce.length).append(':').append(nonce).append('\n')
        append("timestamp=").append(timestamp).append('\n')
        append("event=").append(eventName.length).append(':').append(eventName)
        for ((name, value) in variables.toSortedMap()) {
            append('\n').append("var.").append(name).append('=')
                .append(value.length).append(':').append(value)
        }
    }

    // ---- strict JSON helpers ---------------------------------------

    internal fun requireKeys(document: JSONObject, allowed: Set<String>, context: String) {
        val unknown = document.keys().asSequence().toSet() - allowed
        if (unknown.isNotEmpty()) {
            throw IllegalStateException("$context has unknown fields: ${unknown.sorted()}")
        }
    }

    internal fun boundedString(document: JSONObject, key: String, maximum: Int): String {
        val value = document.opt(key) as? String
            ?: throw IllegalStateException("$key must be a string")
        if (value.length > maximum || value.any { it.isISOControl() }) {
            throw IllegalStateException("$key is out of bounds")
        }
        return value
    }

    internal fun stringList(
        document: JSONObject,
        key: String,
        maximumItems: Int,
        maximumLength: Int,
    ): List<String> {
        if (!document.has(key)) return emptyList()
        val array = document.optJSONArray(key)
            ?: throw IllegalStateException("$key must be an array")
        if (array.length() > maximumItems) {
            throw IllegalStateException("$key has too many items")
        }
        return (0 until array.length()).map { index ->
            val value = array.opt(index) as? String
                ?: throw IllegalStateException("$key items must be strings")
            if (value.length > maximumLength || value.any { it.isISOControl() }) {
                throw IllegalStateException("$key item is out of bounds")
            }
            value
        }
    }

    internal fun objectList(
        document: JSONObject,
        key: String,
        maximumItems: Int,
    ): List<JSONObject> {
        if (!document.has(key)) return emptyList()
        val array = document.optJSONArray(key)
            ?: throw IllegalStateException("$key must be an array")
        if (array.length() > maximumItems) {
            throw IllegalStateException("$key has too many items")
        }
        return (0 until array.length()).map { index ->
            array.optJSONObject(index)
                ?: throw IllegalStateException("$key items must be objects")
        }
    }

    internal fun stringMap(
        document: JSONObject?,
        maximumItems: Int,
        maximumValueLength: Int,
    ): Map<String, String> {
        if (document == null) return emptyMap()
        if (document.length() > maximumItems) {
            throw IllegalStateException("too many variables")
        }
        return document.keys().asSequence().associateWith { key ->
            val value = document.opt(key) as? String
                ?: throw IllegalStateException("variable values must be strings")
            if (value.length > maximumValueLength ||
                value.any { it.isISOControl() && it != '\n' && it != '\t' }
            ) {
                throw IllegalStateException("variable value is out of bounds")
            }
            value
        }
    }

    internal fun resetForTest(state: State = State()) {
        synchronized(lock) {
            cached = state
            corruptReason = null
        }
        DikcizBridgeCounters.resetForTest()
    }
}

/**
 * B3: inbound bridge counters are process-local diagnostics only.
 * Exported receivers must never persist state for unauthenticated,
 * disabled or rate-limited traffic, so accepted/rejected counts
 * live in memory and reset with the process; bridgesGet reports
 * the in-memory values.
 */
internal object DikcizBridgeCounters {
    val inboundAccepted = AtomicLong(0)
    val inboundRejected = AtomicLong(0)
    val termuxResultRejected = AtomicLong(0)

    internal fun resetForTest() {
        inboundAccepted.set(0)
        inboundRejected.set(0)
        termuxResultRejected.set(0)
    }
}

/**
 * B6: authenticated internal handoff for auto-opening security
 * surfaces. HomeActivity is exported, so intent extras alone are
 * unauthenticated: any app could otherwise pop the policy,
 * bridges or device-access dialog under the owner's finger. A
 * legitimate internal sender (policy notification PendingIntent,
 * the non-exported device-access activity) mints a one-time
 * random token for a purpose; only its hash and expiry are kept
 * in private preferences, and the token is consumed on use.
 * Extras without a live token never auto-open a security dialog.
 */
internal object DikcizInternalHandoff {
    const val EXTRA_TOKEN = "eu.psyb0t.dikciz.launcher.HANDOFF_TOKEN"
    private const val PREFERENCES = "internal-handoff"
    private const val TTL_MILLISECONDS = 15L * 60 * 1000
    private val lock = Any()

    fun mint(context: Context, purpose: String): String {
        val token = DikcizBridges.newSecret()
        val record = DikcizBridges.sha256Hex(token) + ":" +
            (System.currentTimeMillis() + TTL_MILLISECONDS)
        // Commit (not apply) under the consume lock: the record
        // must be durable and visible before the token can be
        // presented, and mint/consume never interleave.
        synchronized(lock) {
            context.getSharedPreferences(
                PREFERENCES, Context.MODE_PRIVATE,
            ).edit().putString(purpose, record).commit()
        }
        return token
    }

    fun consume(
        context: Context,
        purpose: String,
        token: String?,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        if (token.isNullOrEmpty()) return false
        synchronized(lock) {
            val preferences = context.getSharedPreferences(
                PREFERENCES, Context.MODE_PRIVATE,
            )
            val record = preferences.getString(purpose, null)
                ?: return false
            // Burn only on a hash match: a wrong-token attempt
            // (any app can present extras to the exported home
            // activity) must not destroy the legitimate token.
            // A matching but expired token still burns, as
            // cleanup. The burn commits synchronously and the
            // token is accepted only if that commit landed, so
            // process death cannot resurrect a spent token.
            if (!shouldBurn(record, token)) return false
            val burned = preferences.edit().remove(purpose).commit()
            return burned && recordMatches(record, token, now)
        }
    }

    /** Pure burn decision for unit tests: hash match only. */
    internal fun shouldBurn(record: String, token: String): Boolean =
        DikcizBridges.constantTimeEquals(
            record.substringBefore(':'),
            DikcizBridges.sha256Hex(token),
        )

    /** Pure record check for unit tests. */
    internal fun recordMatches(
        record: String,
        token: String,
        now: Long,
    ): Boolean {
        val hash = record.substringBefore(':')
        val expiresAt = record.substringAfter(':', "").toLongOrNull()
            ?: return false
        return now <= expiresAt &&
            DikcizBridges.constantTimeEquals(
                hash, DikcizBridges.sha256Hex(token),
            )
    }
}
