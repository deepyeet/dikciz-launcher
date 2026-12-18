package org.fossify.home.dikciz

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.atomic.AtomicLong
import org.fossify.home.R
import org.json.JSONObject

/**
 * T6 exported/non-exported bridge components (design §7).
 *
 * Exported surface is deliberately small and every entry is
 * checked before anything is trusted:
 * - Termux result receiver: non-exported; token-bound, exactly-once
 *   (logic in DikcizBridgeCommands.onTermuxResult).
 * - Tasker inbound receiver: exported, HMAC-SHA256 over a
 *   canonical payload, ±120 s timestamp, persisted nonce replay
 *   cache, rate-limited, no reflection/forwarding; accepted
 *   events enter the N1 pipeline as actor bridge:tasker, which
 *   can only enqueue custom automation events.
 * - Locale/Tasker plugin edit activity + fire receiver: edit is
 *   honoured only when started for result by Tasker itself (the
 *   calling package is shown to the owner) and requires owner
 *   confirmation on the phone before a mapping and its secret
 *   are generated, rechecked against enabled/corrupt/cap at
 *   confirm time; fire checks the mapping secret digest in
 *   constant time.
 * - Share activity: exported SEND/SEND_MULTIPLE/PROCESS_TEXT with
 *   hard bounds; ask-first by default; text-only auto-forward
 *   only to an allowlisted destination; streams never
 *   auto-forward; sender URI grants used once, never persisted
 *   or forwarded.
 *
 * B3: no exported entry persists anything before the bridge is
 * enabled, the caller is authenticated and the accepted-traffic
 * rate budget allows it. Counters are in-memory only, and each
 * surface has separate pre-auth (CPU guard) and accepted budgets
 * so an unauthenticated flood cannot spend a legitimate sender's
 * allowance or cross-block another bridge.
 * - Shortcut activity: exported, closed kind extra only.
 */

internal class DikcizTermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DikcizBridgeCommands.ACTION_TERMUX_RESULT) return
        DikcizBridges.attach(context)
        DikcizBridgeCommands.onTermuxResult(intent)
    }
}

internal class DikcizBridgeRateLimit(
    private val maximumPerMinute: Int,
) {
    private val windowStart = AtomicLong(0)
    private val count = AtomicLong(0)

    fun allow(now: Long = System.currentTimeMillis()): Boolean {
        synchronized(this) {
            if (now - windowStart.get() > 60_000) {
                windowStart.set(now)
                count.set(0)
            }
            return count.incrementAndGet() <= maximumPerMinute
        }
    }

    internal fun resetForTest() {
        synchronized(this) {
            windowStart.set(0)
            count.set(0)
        }
    }
}

/**
 * Separate budgets per exported surface (B3): a generous pre-auth
 * cap bounds verification CPU, while the accepted budget is spent
 * only by authenticated traffic, so forged floods neither persist
 * state nor exhaust a legitimate sender's allowance.
 */
internal object DikcizBridgeRateLimits {
    val taskerPreAuth = DikcizBridgeRateLimit(300)
    val taskerAccepted = DikcizBridgeRateLimit(30)
    val pluginPreAuth = DikcizBridgeRateLimit(300)
    val pluginAccepted = DikcizBridgeRateLimit(30)
    val shareReceive = DikcizBridgeRateLimit(20)

    internal fun resetForTest() {
        taskerPreAuth.resetForTest()
        taskerAccepted.resetForTest()
        pluginPreAuth.resetForTest()
        pluginAccepted.resetForTest()
        shareReceive.resetForTest()
    }
}

internal class DikcizTaskerInboundReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TASKER_EVENT) return
        DikcizBridges.attach(context)
        val accepted = runCatching { handle(context, intent) }
            .getOrDefault(false)
        // B3: counters are in-memory; a rejected broadcast writes
        // nothing to disk.
        if (accepted) {
            DikcizBridgeCounters.inboundAccepted.incrementAndGet()
        } else {
            DikcizBridgeCounters.inboundRejected.incrementAndGet()
        }
    }

    private fun handle(context: Context, intent: Intent): Boolean {
        val state = DikcizBridges.state()
        // Enabled/corrupt first: disabled bridges do no work and
        // persist nothing for unauthenticated traffic.
        if (!DikcizBridges.taskerInboundAllowed(
                state, DikcizBridges.isCorrupt(),
            )
        ) {
            return false
        }
        if (!DikcizBridgeRateLimits.taskerPreAuth.allow()) return false
        // Bound-check every field before any parsing work.
        val eventName = intent.getStringExtra(EXTRA_EVENT) ?: return false
        val timestamp = intent.getLongExtra(EXTRA_TIMESTAMP, -1)
        val nonce = intent.getStringExtra(EXTRA_NONCE) ?: return false
        val signature = intent.getStringExtra(EXTRA_SIGNATURE) ?: return false
        val payloadText = intent.getStringExtra(EXTRA_PAYLOAD) ?: "{}"
        if (!DikcizBridges.validEventName(eventName)) return false
        if (nonce.length !in 16..128 ||
            nonce.any { it.isISOControl() }
        ) {
            return false
        }
        if (signature.length !in 32..128) return false
        if (payloadText.length > MAXIMUM_PAYLOAD_CHARACTERS) return false
        val now = System.currentTimeMillis()
        if (kotlin.math.abs(now - timestamp) >
            DikcizBridges.TASKER_TIMESTAMP_WINDOW_MILLISECONDS
        ) {
            return false
        }
        val payload = runCatching { JSONObject(payloadText) }.getOrNull()
            ?: return false
        if (payload.length() > 32) return false
        val variables = mutableMapOf<String, String>()
        payload.keys().forEach { key ->
            if (!DikcizBridges.validVariableName(key)) return false
            val value = payload.opt(key) as? String ?: return false
            if (value.length > 4096) return false
            variables[key] = value
        }
        // Constant-time HMAC verification against current and
        // (during rotation overlap) previous secret. Signature is
        // over the canonical payload, never a shared-secret
        // equality check on the wire.
        val canonical = DikcizBridges.taskerCanonicalPayload(
            nonce, timestamp, eventName, variables,
        )
        fun verifiedAgainst(candidate: DikcizBridges.State): Boolean {
            val secrets = listOfNotNull(
                candidate.taskerSecret,
                candidate.taskerPreviousSecret?.takeIf {
                    now < candidate.taskerPreviousSecretUntil
                },
            )
            return secrets.any { secret ->
                DikcizBridges.constantTimeEquals(
                    DikcizBridges.hmacHex(secret, canonical),
                    signature.lowercase(),
                )
            }
        }
        if (!verifiedAgainst(state)) return false
        // Authenticated: only now spend the accepted budget and
        // persist the replay nonce.
        if (!DikcizBridgeRateLimits.taskerAccepted.allow()) return false
        // Replay: nonce must be fresh; cache persisted in private
        // state so process death does not reopen the window.
        // B3 recheck inside the update, against the state actually
        // being mutated: a bridge disabled (or secret rotated
        // away) since the first check persists no nonce and
        // enqueues nothing. Throwing aborts the update before
        // any write; a replay returns the state unchanged, which
        // the update treats as a no-op write.
        var nonceAccepted = false
        val updated = runCatching {
            DikcizBridges.update { current ->
                if (!DikcizBridges.taskerInboundAllowed(
                        current, DikcizBridges.isCorrupt(),
                    ) || !verifiedAgainst(current)
                ) {
                    throw IllegalStateException(
                        "tasker inbound no longer allowed",
                    )
                }
                val cutoff = now -
                    DikcizBridges.TASKER_TIMESTAMP_WINDOW_MILLISECONDS * 2
                val fresh = current.replayNonces
                    .filter { it.second > cutoff }
                if (fresh.any { it.first == nonce }) {
                    current
                } else {
                    nonceAccepted = true
                    current.copy(
                        replayNonces = (fresh + (nonce to now))
                            .sortedByDescending { it.second }
                            .take(DikcizBridges.MAXIMUM_REPLAY_NONCES),
                    )
                }
            }
        }.isSuccess
        if (!updated || !nonceAccepted) return false
        // B3 recheck at enqueue: disabled/corrupt since the nonce
        // was persisted means the event does not enter.
        if (!DikcizBridges.taskerInboundAllowed(
                DikcizBridges.state(), DikcizBridges.isCorrupt(),
            )
        ) {
            return false
        }
        DikcizAutomationEventBus.enqueueCustomEvent(
            context,
            eventName,
            "bridge:tasker",
            JSONObject(variables as Map<String, Any>),
            null,
            0,
        )
        return true
    }

    companion object {
        const val ACTION_TASKER_EVENT =
            "eu.psyb0t.dikciz.launcher.TASKER_EVENT"
        const val EXTRA_EVENT = "eu.psyb0t.dikciz.launcher.EVENT"
        const val EXTRA_TIMESTAMP = "eu.psyb0t.dikciz.launcher.TIMESTAMP"
        const val EXTRA_NONCE = "eu.psyb0t.dikciz.launcher.NONCE"
        const val EXTRA_SIGNATURE = "eu.psyb0t.dikciz.launcher.SIGNATURE"
        const val EXTRA_PAYLOAD = "eu.psyb0t.dikciz.launcher.PAYLOAD"
        const val MAXIMUM_PAYLOAD_CHARACTERS = 16_384
    }
}

/**
 * Locale/Tasker plugin edit activity. Any app can launch it, so
 * enrolment is honoured only when Tasker itself started it for
 * result (B2): the calling package is checked and shown, nothing
 * is generated until the owner confirms on the phone, and the
 * enabled/corrupt/cap state is rechecked at confirm time and
 * inside the state update. The returned bundle carries the
 * mapping id and its secret; Tasker stores it.
 */
internal class DikcizTaskerPluginEditActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DikcizBridges.attach(this)
        val state = DikcizBridges.state()
        val caller = callingPackage
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }
        layout.addView(TextView(this).apply {
            text = "Frecency Tasker plugin"
            textSize = 20f
        })
        layout.addView(TextView(this).apply {
            text = "Requested by: " + (caller ?: "unknown caller")
        })
        if (!DikcizBridges.localeCallerAllowed(caller) ||
            intent.action !=
            "com.twofortyfouram.locale.intent.action.EDIT_SETTING"
        ) {
            layout.addView(TextView(this).apply {
                text = "Plugin enrolment is only accepted when " +
                    "Tasker itself opens this screen. No mapping " +
                    "was created."
            })
            layout.addView(Button(this).apply {
                text = "Cancel"
                setOnClickListener {
                    setResult(RESULT_CANCELED)
                    finish()
                }
            })
            setContentView(ScrollView(this).apply { addView(layout) })
            return
        }
        val enrolmentError = DikcizBridges.pluginEnrolmentError(
            state, DikcizBridges.isCorrupt(),
        )
        if (enrolmentError != null) {
            layout.addView(TextView(this).apply {
                text = enrolmentError +
                    " (Frecency Settings > Automation > Bridges)."
            })
            layout.addView(Button(this).apply {
                text = "Cancel"
                setOnClickListener {
                    setResult(RESULT_CANCELED)
                    finish()
                }
            })
            setContentView(ScrollView(this).apply { addView(layout) })
            return
        }
        val eventField = android.widget.EditText(this).apply {
            hint = "Event name (e.g. tasker.doorbell)"
            setSingleLine(true)
        }
        val variablesField = android.widget.EditText(this).apply {
            hint = "Fixed variables, one key=value per line (optional)"
        }
        layout.addView(TextView(this).apply {
            text = "When Tasker fires this action, Frecency enqueues " +
                "the named custom automation event with these fixed " +
                "variables. Confirming creates a per-mapping secret " +
                "stored by Tasker; revoke it any time in Bridges " +
                "settings."
        })
        layout.addView(eventField)
        layout.addView(variablesField)
        layout.addView(Button(this).apply {
            text = "Create mapping"
            setOnClickListener {
                val eventName = eventField.text.toString().trim()
                val variables = parseVariables(
                    variablesField.text.toString(),
                )
                if (!DikcizBridges.validEventName(eventName) ||
                    variables == null
                ) {
                    Toast.makeText(
                        this@DikcizTaskerPluginEditActivity,
                        "Event name or variables invalid",
                        Toast.LENGTH_LONG,
                    ).show()
                    return@setOnClickListener
                }
                // B2: recheck caller, enabled, corrupt and cap at
                // confirm time; the same checks run inside the
                // update so a state change between render and tap
                // cannot enrol into a disabled/full bridge, and a
                // full mapping list rejects instead of evicting.
                if (!DikcizBridges.localeCallerAllowed(callingPackage)) {
                    setResult(RESULT_CANCELED)
                    finish()
                    return@setOnClickListener
                }
                val confirmError = DikcizBridges.pluginEnrolmentError(
                    DikcizBridges.state(), DikcizBridges.isCorrupt(),
                )
                if (confirmError != null) {
                    Toast.makeText(
                        this@DikcizTaskerPluginEditActivity,
                        confirmError,
                        Toast.LENGTH_LONG,
                    ).show()
                    return@setOnClickListener
                }
                val secret = DikcizBridges.newSecret()
                val stored = DikcizBridges.PluginMapping(
                    id = DikcizBridges.newId("plugin-"),
                    secretDigest = DikcizBridges.sha256Hex(secret),
                    eventName = eventName,
                    variables = variables,
                    createdAt = System.currentTimeMillis(),
                )
                val next = runCatching {
                    DikcizBridges.update { current ->
                        val error = DikcizBridges.pluginEnrolmentError(
                            current,
                            corrupt = DikcizBridges.isCorrupt(),
                        )
                        if (error != null) {
                            throw IllegalStateException(error)
                        }
                        current.copy(
                            pluginMappings =
                                current.pluginMappings + stored,
                        )
                    }
                }.getOrNull()
                if (next == null ||
                    next.pluginMappings.none { it.id == stored.id }
                ) {
                    // Nothing stored (corrupt/full/disabled race):
                    // never hand out a secret for a dead mapping.
                    Toast.makeText(
                        this@DikcizTaskerPluginEditActivity,
                        "Mapping was not stored; check Bridges settings",
                        Toast.LENGTH_LONG,
                    ).show()
                    return@setOnClickListener
                }
                val bundle = Bundle().apply {
                    putString(EXTRA_MAPPING_ID, stored.id)
                    putString(EXTRA_MAPPING_SECRET, secret)
                }
                setResult(
                    RESULT_OK,
                    Intent()
                        .putExtra(EXTRA_LOCALE_BUNDLE, bundle)
                        .putExtra(
                            EXTRA_LOCALE_BLURB,
                            "Frecency event: $eventName",
                        ),
                )
                finish()
            }
        })
        layout.addView(Button(this).apply {
            text = "Cancel"
            setOnClickListener {
                setResult(RESULT_CANCELED)
                finish()
            }
        })
        setContentView(ScrollView(this).apply { addView(layout) })
    }

    private fun parseVariables(text: String): Map<String, String>? {
        val variables = linkedMapOf<String, String>()
        for (line in text.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val key = trimmed.substringBefore('=', "").trim()
            val value = trimmed.substringAfter('=', "")
            if (!DikcizBridges.validVariableName(key) ||
                value.length > 1024 || variables.size >= 16
            ) {
                return null
            }
            variables[key] = value
        }
        return variables
    }

    companion object {
        const val EXTRA_LOCALE_BUNDLE =
            "com.twofortyfouram.locale.intent.extra.BUNDLE"
        const val EXTRA_LOCALE_BLURB =
            "com.twofortyfouram.locale.intent.extra.BLURB"
        const val EXTRA_MAPPING_ID =
            "eu.psyb0t.dikciz.launcher.MAPPING_ID"
        const val EXTRA_MAPPING_SECRET =
            "eu.psyb0t.dikciz.launcher.MAPPING_SECRET"
    }
}

/**
 * Locale plugin fire receiver. The mapping secret is a static
 * bearer credential held by Tasker; it is checked by digest in
 * constant time, rate-limited, and revocable per mapping. The
 * broadcast is explicit-component, so observation requires a
 * privileged or rooted observer; replay residual is documented.
 */
internal class DikcizTaskerPluginFireReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        DikcizBridges.attach(context)
        val state = DikcizBridges.state()
        val accepted = runCatching {
            if (!DikcizBridges.taskerInboundAllowed(
                    state, DikcizBridges.isCorrupt(),
                )
            ) {
                return@runCatching false
            }
            if (!DikcizBridgeRateLimits.pluginPreAuth.allow()) {
                return@runCatching false
            }
            val bundle = intent.getBundleExtra(
                DikcizTaskerPluginEditActivity.EXTRA_LOCALE_BUNDLE,
            ) ?: return@runCatching false
            val mappingId = bundle.getString(
                DikcizTaskerPluginEditActivity.EXTRA_MAPPING_ID,
            ) ?: return@runCatching false
            val secret = bundle.getString(
                DikcizTaskerPluginEditActivity.EXTRA_MAPPING_SECRET,
            ) ?: return@runCatching false
            if (mappingId.length > 128 || secret.length !in 32..256) {
                return@runCatching false
            }
            val mapping = state.pluginMappings
                .firstOrNull { it.id == mappingId }
                ?: return@runCatching false
            if (!DikcizBridges.constantTimeEquals(
                    DikcizBridges.sha256Hex(secret),
                    mapping.secretDigest,
                )
            ) {
                return@runCatching false
            }
            // Authenticated: only now spend the accepted budget.
            if (!DikcizBridgeRateLimits.pluginAccepted.allow()) {
                return@runCatching false
            }
            // B3 recheck at enqueue: a mapping revoked (or the
            // bridge disabled/corrupted) since authentication
            // enqueues nothing.
            if (!DikcizBridges.pluginFireAllowed(
                    DikcizBridges.state(), DikcizBridges.isCorrupt(),
                    mapping.id, mapping.secretDigest,
                )
            ) {
                return@runCatching false
            }
            DikcizAutomationEventBus.enqueueCustomEvent(
                context,
                mapping.eventName,
                "bridge:tasker-plugin",
                JSONObject(mapping.variables as Map<String, Any>),
                null,
                0,
            )
            true
        }.getOrDefault(false)
        if (accepted) {
            DikcizBridgeCounters.inboundAccepted.incrementAndGet()
        } else {
            DikcizBridgeCounters.inboundRejected.incrementAndGet()
        }
    }
}

/**
 * Exported share target. B3: bridge enabled/not-corrupt and the
 * share receive rate budget are checked before anything is
 * copied or stored, so a disabled bridge persists nothing for
 * unauthenticated senders. Bounds are enforced before storage;
 * default is ask-first on the phone. Text-only shares may
 * auto-forward to an owner-configured allowlisted destination;
 * streams never auto-forward. Stream copying runs off the main
 * thread.
 */
internal class DikcizShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DikcizBridges.attach(this)
        val processText = intent.action == Intent.ACTION_PROCESS_TEXT
        val readOnly = intent.getBooleanExtra(
            Intent.EXTRA_PROCESS_TEXT_READONLY, true,
        )
        val state = DikcizBridges.state()
        if (!DikcizBridges.shareReceiveAllowed(
                state, DikcizBridges.isCorrupt(),
            )
        ) {
            finishWithToast(
                "Share bridge is disabled; nothing was stored. " +
                    "Enable it in Settings > Automation > Bridges.",
            )
            return
        }
        if (!DikcizBridgeRateLimits.shareReceive.allow()) {
            finishWithToast("Share refused: too many shares; try again shortly")
            return
        }
        setContentView(TextView(this).apply {
            text = "Receiving share…"
            setPadding(48, 48, 48, 48)
        })
        val shareIntent = Intent(intent)
        Thread {
            val received = receive(shareIntent)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (received == null) {
                    finishWithToast(
                        "Share refused: bounds or type not allowed",
                    )
                    return@runOnUiThread
                }
                onReceived(received, processText, readOnly)
            }
        }.apply { isDaemon = true }.start()
    }

    private fun onReceived(
        received: DikcizShareInbox.Item,
        processText: Boolean,
        readOnly: Boolean,
    ) {
        val state = DikcizBridges.state()
        // Auto-forward: text-only, allowlisted destination,
        // bridge enabled. Streams always ask.
        val autoDestination = state.shareAutoForwardTextDestinationId
            ?.takeIf {
                state.share.enabled && received.streams.isEmpty() &&
                    received.text != null && !processText
            }
            ?.let { id ->
                state.shareDestinations.firstOrNull { it.id == id }
            }
        if (autoDestination != null) {
            Thread {
                val routed = runCatching {
                    DikcizBridgeCommands.routeShareItem(
                        this, received, autoDestination,
                        DikcizActor.ownerUi("shareAutoForward"),
                    )
                }.isSuccess
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (routed) {
                        DikcizShareInbox.remove(this, received.id)
                        finish()
                    } else {
                        // Ask-first; item stays in inbox.
                        showAsk(received, processText, readOnly)
                    }
                }
            }.apply { isDaemon = true }.start()
            return
        }
        showAsk(received, processText, readOnly)
    }

    private fun receive(intent: Intent): DikcizShareInbox.Item? {
        val text = when (intent.action) {
            Intent.ACTION_PROCESS_TEXT ->
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
                    ?.toString()
            else -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
                ?.toString()
        }
        if (text != null &&
            text.toByteArray(Charsets.UTF_8).size >
            DikcizShareInbox.MAXIMUM_TEXT_BYTES
        ) {
            return null
        }
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
            ?.take(512)
        val streamUris = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                (intent.getParcelableExtra<Parcelable>(Intent.EXTRA_STREAM)
                    as? Uri)?.let { streamUris += it }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra<Parcelable>(
                    Intent.EXTRA_STREAM,
                )?.forEach { parcelable ->
                    (parcelable as? Uri)?.let { streamUris += it }
                }
            }
        }
        if (streamUris.size > DikcizShareInbox.MAXIMUM_STREAMS) return null
        if (text.isNullOrEmpty() && streamUris.isEmpty()) return null
        // B1: refuse Frecency's own content authorities outright
        // (userinfo/%40 spellings included); receiving our own
        // inbox/outbox copy back would launder it into a fresh
        // share. ClipData URIs are checked too, fail-closed,
        // even though only EXTRA_STREAM is read.
        val clipUris = intent.clipData?.let { clip ->
            (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
        }.orEmpty()
        if ((streamUris + clipUris).any { uri ->
                uri.scheme.equals("content", ignoreCase = true) &&
                    DikcizBridges.isOwnAuthority(uri.authority)
            }
        ) {
            return null
        }
        // B3 recheck before storing: the copy runs on a worker
        // thread, so a bridge disabled since onCreate stores
        // nothing.
        if (!DikcizBridges.shareReceiveAllowed(
                DikcizBridges.state(), DikcizBridges.isCorrupt(),
            )
        ) {
            return null
        }
        // Sender grant is used exactly once, inside receive();
        // takePersistableUriPermission is never called and the
        // grant is never forwarded.
        return runCatching {
            DikcizShareInbox.receive(
                this,
                text = text?.ifEmpty { null },
                subject = subject,
                mimeType = intent.type ?: "text/plain",
                streams = streamUris.map { it to null },
                source = if (
                    intent.action == Intent.ACTION_PROCESS_TEXT
                ) {
                    "processText"
                } else {
                    "share"
                },
                // Sender package for share pair ranking when
                // Android reports a referrer; often absent,
                // then the coarse source bucket ranks alone.
                // Internal only, never exposed via MCP JSON.
                sourcePackage = runCatching {
                    referrer?.takeIf {
                        it.scheme == "android-app"
                    }?.host
                }.getOrNull(),
            )
        }.getOrNull()
    }

    private fun showAsk(
        item: DikcizShareInbox.Item,
        processText: Boolean,
        readOnly: Boolean,
    ) {
        val state = DikcizBridges.state()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
            gravity = Gravity.TOP
        }
        layout.addView(TextView(this).apply {
            text = "Shared to Frecency"
            textSize = 20f
        })
        layout.addView(TextView(this).apply {
            text = buildString {
                item.subject?.let { append(it).append("\n\n") }
                item.text?.let { append(it.take(2000)) }
                if (item.streams.isNotEmpty()) {
                    append("\n\n")
                    append(item.streams.size)
                    append(" file(s), ")
                    append(item.streams.sumOf { it.bytes })
                    append(" bytes total. Files stay in Frecency's " +
                        "private inbox until you forward or discard.")
                }
            }
        })
        // Share pair ranking (0.55.0): order buttons by
        // source x content x target habit, why-label on the
        // confident top pick. Ordering only; the owner tap
        // still decides, nothing auto-forwards.
        val eligibleDestinations = if (state.share.enabled) {
            state.shareDestinations.filter { destination ->
                !(destination.kind == "muse" &&
                    item.streams.isNotEmpty()) &&
                    !(destination.kind == "note" &&
                        item.text == null)
            }
        } else {
            emptyList()
        }
        val rankedDestinations =
            DikcizBridgeCommands.rankedShareDestinations(
                this, item, eligibleDestinations,
            )
        for ((destination, ranking) in rankedDestinations) {
            layout.addView(Button(this).apply {
                text = "Send to " + destination.label +
                    (ranking.why?.let { " — $it" } ?: "")
                setOnClickListener {
                    // Forwarding copies streams to the retained
                    // outbox (B4); keep that copy off the main
                    // thread.
                    isEnabled = false
                    Thread {
                        val routed = runCatching {
                            DikcizBridgeCommands.routeShareItem(
                                this@DikcizShareActivity, item,
                                destination,
                                DikcizActor.ownerUi("shareActivity"),
                            )
                        }
                        runOnUiThread {
                            if (isFinishing || isDestroyed) {
                                return@runOnUiThread
                            }
                            if (routed.isSuccess) {
                                // Owner choice trains pair
                                // ranking; auto-forward/MCP
                                // forwards never do.
                                DikcizBridgeCommands
                                    .recordSharePairChoice(
                                        this@DikcizShareActivity,
                                        item, destination,
                                    )
                                DikcizShareInbox.remove(
                                    this@DikcizShareActivity, item.id,
                                )
                                if (processText && !readOnly) {
                                    setResult(
                                        RESULT_OK,
                                        Intent().putExtra(
                                            Intent.EXTRA_PROCESS_TEXT,
                                            item.text ?: "",
                                        ),
                                    )
                                }
                                finish()
                            } else {
                                isEnabled = true
                                Toast.makeText(
                                    this@DikcizShareActivity,
                                    "Routing failed; item kept in inbox",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    }.apply { isDaemon = true }.start()
                }
            })
        }
        layout.addView(Button(this).apply {
            text = "Keep in inbox"
            setOnClickListener { finish() }
        })
        layout.addView(Button(this).apply {
            text = "Discard"
            setOnClickListener {
                DikcizShareInbox.remove(this@DikcizShareActivity, item.id)
                finish()
            }
        })
        setContentView(ScrollView(this).apply { addView(layout) })
    }

    private fun finishWithToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }
}

/**
 * Own dynamic-shortcut target. Only a closed kind extra is read;
 * no caller text, component or URI can ride a shortcut.
 */
internal class DikcizShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DikcizBridges.attach(this)
        val kind = intent.getStringExtra(EXTRA_KIND)
        when (kind) {
            "home", "drawer" -> startHome(kind)
            "askMuse" -> {
                // Owner tap on own shortcut: bridge gate applies
                // (owner never dormant-suspended); disabled bridge
                // falls back to plain Muse launch reporting.
                val opened = runCatching {
                    DikcizBridgeCommands.openMuse(
                        this, "launch", null,
                        requireBridge = true,
                        actor = DikcizActor.ownerUi("ownShortcut"),
                    )
                }.isSuccess
                if (!opened) startHome("home")
            }
            "askMuseVoice" -> {
                // Owner tap: dictation activity is non-exported
                // and bridge-gates the Muse handoff itself.
                val started = runCatching {
                    startActivity(
                        Intent(this, DikcizDictationActivity::class.java),
                    )
                }.isSuccess
                if (!started) startHome("home")
            }
            "askMuseType" -> {
                if (!DikcizAskMuse.post(this)) startHome("home")
            }
            // B6: this activity is exported, so a shortcut-kind
            // extra is unauthenticated and must never auto-open
            // the bridges/share-inbox security dialog. Land on
            // home; the owner opens Bridges from Settings.
            "shareInbox", "bridges" -> startHome("home")
            else -> Unit
        }
        finish()
    }

    private fun startHome(kind: String) {
        val intent = Intent(this, DikcizHomeActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
            .putExtra(EXTRA_HOME_SURFACE, kind)
        runCatching { startActivity(intent) }
    }

    companion object {
        const val EXTRA_KIND = "eu.psyb0t.dikciz.launcher.SHORTCUT_KIND"
        const val EXTRA_HOME_SURFACE =
            "eu.psyb0t.dikciz.launcher.HOME_SURFACE"
    }
}

/**
 * Ask-Muse notification + voice dictation handoff (0.57.0).
 *
 * The notification is Frecency's own: a RemoteInput reply, a
 * Dictate action and an Open action. Reply text goes to Muse's
 * exported SEND handler through the same bridge-gated openMuse
 * path as every other ask surface; nothing is stored. The
 * receiver and dictation activity are non-exported, so only
 * Frecency's own PendingIntents/shortcuts can reach them.
 * Dictation uses the system speech recognizer
 * (RecognizerIntent); Frecency declares no microphone
 * permission and never sees audio, only the transcript the
 * recognizer returns, which is handed to Muse and dropped.
 */
internal object DikcizAskMuse {
    const val CHANNEL_ID = "frecency-ask-muse"
    const val ACTION_REPLY =
        "eu.psyb0t.dikciz.launcher.ASK_MUSE_REPLY"
    const val ACTION_DICTATE =
        "eu.psyb0t.dikciz.launcher.ASK_MUSE_DICTATE"
    const val ACTION_OPEN =
        "eu.psyb0t.dikciz.launcher.ASK_MUSE_OPEN"
    const val REMOTE_INPUT_KEY = "ask_muse_text"

    /** Post (or refresh) the Ask-Muse notification. */
    fun post(context: Context): Boolean {
        DikcizBridges.attach(context)
        if (!DikcizBridges.state().muse.enabled ||
            DikcizBridges.isCorrupt()
        ) {
            return false
        }
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = context.getSystemService(
            android.app.NotificationManager::class.java,
        ) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(
            android.app.NotificationChannel(
                CHANNEL_ID, "Ask Muse",
                android.app.NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description =
                    "Type or dictate a question for Muse"
                setShowBadge(false)
            },
        )
        fun pending(action: String, requestCode: Int) =
            android.app.PendingIntent.getBroadcast(
                context, requestCode,
                Intent(context, DikcizAskMuseReceiver::class.java)
                    .setAction(action),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    android.app.PendingIntent.FLAG_MUTABLE,
            )
        val remoteInput = android.app.RemoteInput.Builder(
            REMOTE_INPUT_KEY,
        ).setLabel("Ask Muse").build()
        val replyAction = android.app.Notification.Action.Builder(
            null, "Ask", pending(ACTION_REPLY, 1),
        ).addRemoteInput(remoteInput).build()
        val dictateAction = android.app.Notification.Action.Builder(
            null, "Dictate", pending(ACTION_DICTATE, 2),
        ).build()
        val openAction = android.app.Notification.Action.Builder(
            null, "Open Muse", pending(ACTION_OPEN, 3),
        ).build()
        val notification = android.app.Notification.Builder(
            context, CHANNEL_ID,
        )
            .setSmallIcon(R.mipmap.dikciz_launcher_icon)
            .setContentTitle("Ask Muse")
            .setContentText("Type or dictate; sent to Muse, not stored")
            .setContentIntent(pending(ACTION_OPEN, 3))
            .addAction(replyAction)
            .addAction(dictateAction)
            .addAction(openAction)
            .setOngoing(true)
            .setShowWhen(false)
            .build()
        return runCatching {
            manager.notify(DikcizNotificationIds.ASK_MUSE, notification)
            true
        }.getOrDefault(false)
    }

    fun cancel(context: Context) {
        context.getSystemService(
            android.app.NotificationManager::class.java,
        )?.cancel(DikcizNotificationIds.ASK_MUSE)
    }
}

internal class DikcizAskMuseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        DikcizBridges.attach(context)
        val actor = DikcizActor.ownerUi("askMuseNotification")
        when (intent.action) {
            DikcizAskMuse.ACTION_REPLY -> {
                val text = android.app.RemoteInput
                    .getResultsFromIntent(intent)
                    ?.getCharSequence(DikcizAskMuse.REMOTE_INPUT_KEY)
                    ?.toString()?.trim()
                if (text.isNullOrEmpty()) return
                val opened = runCatching {
                    DikcizBridgeCommands.openMuse(
                        context, "shareText", text.take(8192),
                        requireBridge = true, actor = actor,
                    )
                }.isSuccess
                Toast.makeText(
                    context,
                    if (opened) {
                        "Sent to Muse"
                    } else {
                        "Muse bridge is off or Muse is unavailable"
                    },
                    Toast.LENGTH_SHORT,
                ).show()
                // Refresh so the reply field clears for the next ask.
                if (opened) DikcizAskMuse.post(context)
            }
            DikcizAskMuse.ACTION_DICTATE -> {
                runCatching {
                    context.startActivity(
                        Intent(context, DikcizDictationActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
            DikcizAskMuse.ACTION_OPEN -> {
                runCatching {
                    DikcizBridgeCommands.openMuse(
                        context, "launch", null,
                        requireBridge = true, actor = actor,
                    )
                }
            }
        }
    }
}

/**
 * Voice dictation handoff: system recognizer in, transcript to
 * Muse's SEND handler, nothing retained. Non-exported.
 */
internal class DikcizDictationActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DikcizBridges.attach(this)
        val recognizer = Intent(
            android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH,
        ).apply {
            putExtra(
                android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent
                    .LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(
                android.speech.RecognizerIntent.EXTRA_PROMPT,
                "Ask Muse",
            )
            putExtra(
                android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 1,
            )
        }
        val available = runCatching {
            packageManager.queryIntentActivities(recognizer, 0)
                .isNotEmpty()
        }.getOrDefault(false)
        if (!available) {
            Toast.makeText(
                this,
                "No speech recognizer on this device; opening Muse",
                Toast.LENGTH_LONG,
            ).show()
            openMuseFallback()
            finish()
            return
        }
        runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(recognizer, REQUEST_DICTATION)
        }.onFailure {
            openMuseFallback()
            finish()
        }
    }

    @Deprecated("Recognizer result; no AndroidX in this surface")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_DICTATION) {
            finish()
            return
        }
        val transcript = if (resultCode == RESULT_OK) {
            data?.getStringArrayListExtra(
                android.speech.RecognizerIntent.EXTRA_RESULTS,
            )?.firstOrNull()?.trim()
        } else {
            null
        }
        if (transcript.isNullOrEmpty()) {
            finish()
            return
        }
        val opened = runCatching {
            DikcizBridgeCommands.openMuse(
                this, "shareText", transcript.take(8192),
                requireBridge = true,
                actor = DikcizActor.ownerUi("dictation"),
            )
        }.isSuccess
        if (!opened) {
            Toast.makeText(
                this,
                "Muse bridge is off or Muse is unavailable",
                Toast.LENGTH_LONG,
            ).show()
        }
        finish()
    }

    private fun openMuseFallback() {
        runCatching {
            DikcizBridgeCommands.openMuse(
                this, "launch", null,
                requireBridge = true,
                actor = DikcizActor.ownerUi("dictation"),
            )
        }
    }

    companion object {
        private const val REQUEST_DICTATION = 5701
    }
}

/**
 * Android archive/unarchive status receiver (0.57.0).
 * Non-exported; the result is logged only — the authoritative
 * state is the next `isArchived` read in appArchive list, so a
 * spoofed or stale callback can never mark an app archived.
 */
internal class DikcizArchiveResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        // Intentionally no state mutation: see class doc.
    }

    companion object {
        const val ACTION =
            "eu.psyb0t.dikciz.launcher.ARCHIVE_RESULT"
        const val EXTRA_PACKAGE = "packageName"
    }
}
