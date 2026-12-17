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
import org.json.JSONArray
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
 * - Locale/Tasker plugin edit activity + fire receiver: edit
 *   requires owner confirmation on the phone before a mapping and
 *   its secret are generated; fire checks the mapping secret
 *   digest in constant time.
 * - Share activity: exported SEND/SEND_MULTIPLE/PROCESS_TEXT with
 *   hard bounds; ask-first by default; text-only auto-forward
 *   only to an allowlisted destination; streams never
 *   auto-forward; sender URI grants used once, never persisted
 *   or forwarded.
 * - Shortcut activity: exported, closed kind extra only.
 */

internal class DikcizTermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DikcizBridgeCommands.ACTION_TERMUX_RESULT) return
        DikcizBridges.attach(context)
        DikcizBridgeCommands.onTermuxResult(intent)
    }
}

internal object DikcizBridgeRateLimit {
    private val windowStart = AtomicLong(0)
    private val count = AtomicLong(0)

    /** At most 30 inbound bridge events per rolling minute. */
    fun allow(now: Long = System.currentTimeMillis()): Boolean {
        synchronized(this) {
            if (now - windowStart.get() > 60_000) {
                windowStart.set(now)
                count.set(0)
            }
            return count.incrementAndGet() <= 30
        }
    }
}

internal class DikcizTaskerInboundReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TASKER_EVENT) return
        DikcizBridges.attach(context)
        val accepted = runCatching { handle(context, intent) }
            .getOrDefault(false)
        DikcizBridges.update { state ->
            if (accepted) {
                state.copy(inboundAccepted = state.inboundAccepted + 1)
            } else {
                state.copy(inboundRejected = state.inboundRejected + 1)
            }
        }
    }

    private fun handle(context: Context, intent: Intent): Boolean {
        val state = DikcizBridges.state()
        if (!state.tasker.enabled || !state.taskerInboundEnabled) return false
        if (DikcizBridges.isCorrupt()) return false
        if (!DikcizBridgeRateLimit.allow()) return false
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
        val secrets = listOfNotNull(
            state.taskerSecret,
            state.taskerPreviousSecret?.takeIf {
                now < state.taskerPreviousSecretUntil
            },
        )
        if (secrets.isEmpty()) return false
        val verified = secrets.any { secret ->
            DikcizBridges.constantTimeEquals(
                DikcizBridges.hmacHex(secret, canonical),
                signature.lowercase(),
            )
        }
        if (!verified) return false
        // Replay: nonce must be fresh; cache persisted in private
        // state so process death does not reopen the window.
        var replay = false
        DikcizBridges.update { current ->
            val cutoff = now -
                DikcizBridges.TASKER_TIMESTAMP_WINDOW_MILLISECONDS * 2
            val fresh = current.replayNonces.filter { it.second > cutoff }
            if (fresh.any { it.first == nonce }) {
                replay = true
                current.copy(replayNonces = fresh)
            } else {
                current.copy(
                    replayNonces = (fresh + (nonce to now))
                        .sortedByDescending { it.second }
                        .take(DikcizBridges.MAXIMUM_REPLAY_NONCES),
                )
            }
        }
        if (replay) return false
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
 * nothing is generated until the owner confirms on the phone and
 * enters the event name + fixed variables. The returned bundle
 * carries the mapping id and its secret; Tasker stores it.
 */
internal class DikcizTaskerPluginEditActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DikcizBridges.attach(this)
        val state = DikcizBridges.state()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }
        layout.addView(TextView(this).apply {
            text = "Frecency Tasker plugin"
            textSize = 20f
        })
        if (!state.tasker.enabled || !state.taskerInboundEnabled) {
            layout.addView(TextView(this).apply {
                text = "Enable the Tasker bridge and inbound events " +
                    "in Frecency Settings > Automation > Bridges first."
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
                val mapping = DikcizBridges.PluginMapping(
                    id = DikcizBridges.newId("plugin-"),
                    secretDigest = "",
                    eventName = eventName,
                    variables = variables,
                    createdAt = System.currentTimeMillis(),
                )
                val secret = DikcizBridges.newSecret()
                val stored = mapping.copy(
                    secretDigest = DikcizBridges.sha256Hex(secret),
                )
                DikcizBridges.update { current ->
                    current.copy(
                        pluginMappings =
                            (current.pluginMappings + stored)
                                .takeLast(
                                    DikcizBridges.MAXIMUM_PLUGIN_MAPPINGS,
                                ),
                    )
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
            if (!state.tasker.enabled || !state.taskerInboundEnabled ||
                DikcizBridges.isCorrupt()
            ) {
                return@runCatching false
            }
            if (!DikcizBridgeRateLimit.allow()) return@runCatching false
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
        DikcizBridges.update { current ->
            if (accepted) {
                current.copy(
                    inboundAccepted = current.inboundAccepted + 1,
                )
            } else {
                current.copy(
                    inboundRejected = current.inboundRejected + 1,
                )
            }
        }
    }
}

/**
 * Exported share target. Bounds are enforced before anything is
 * stored; default is ask-first on the phone. Text-only shares
 * may auto-forward to an owner-configured allowlisted
 * destination; streams never auto-forward.
 */
internal class DikcizShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DikcizBridges.attach(this)
        val processText = intent.action == Intent.ACTION_PROCESS_TEXT
        val readOnly = intent.getBooleanExtra(
            Intent.EXTRA_PROCESS_TEXT_READONLY, true,
        )
        val received = receive(intent)
        if (received == null) {
            finishWithToast("Share refused: bounds or type not allowed")
            return
        }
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
            val routed = runCatching {
                DikcizBridgeCommands.routeShareItem(
                    this, received, autoDestination,
                    DikcizActor.ownerUi("shareAutoForward"),
                )
            }.isSuccess
            if (routed) {
                DikcizShareInbox.remove(this, received.id)
                finish()
                return
            }
            // Fall through to ask-first; item stays in inbox.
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
        if (!state.share.enabled) {
            layout.addView(TextView(this).apply {
                text = "Share bridge is disabled; this item is held " +
                    "in the inbox for 24 hours. Enable routing in " +
                    "Settings > Automation > Bridges."
            })
        }
        for (destination in state.shareDestinations) {
            if (!state.share.enabled) break
            if (destination.kind == "muse" &&
                item.streams.isNotEmpty()
            ) {
                continue
            }
            if (destination.kind == "note" && item.text == null) continue
            layout.addView(Button(this).apply {
                text = "Send to " + destination.label
                setOnClickListener {
                    val routed = runCatching {
                        DikcizBridgeCommands.routeShareItem(
                            this@DikcizShareActivity, item, destination,
                            DikcizActor.ownerUi("shareActivity"),
                        )
                    }
                    if (routed.isSuccess) {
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
                        Toast.makeText(
                            this@DikcizShareActivity,
                            "Routing failed; item kept in inbox",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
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
            "shareInbox", "bridges" -> startHome(kind)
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
