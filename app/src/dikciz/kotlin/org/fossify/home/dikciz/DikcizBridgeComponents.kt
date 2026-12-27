package org.fossify.home.dikciz

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.atomic.AtomicLong
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType

/**
 * T6 exported/non-exported bridge components (design §7).
 *
 * Exported surface is deliberately small and every entry is
 * checked before anything is trusted:
 * - Termux result receiver: non-exported; token-bound, exactly-once
 *   (logic in DikcizBridgeCommands.onTermuxResult).
 * - Share activity: exported SEND/SEND_MULTIPLE/PROCESS_TEXT with
 *   hard bounds; ask-first by default; text-only auto-forward
 *   only to an allowlisted destination; streams never
 *   auto-forward; sender URI grants used once, never persisted
 *   or forwarded.
 * - Shortcut activity: exported, closed kind extra only.
 *
 * Tasker inbound components (HMAC receiver, Locale plugin
 * edit/fire) were removed in 0.98.0 with the general-bridge
 * rework: Tasker is outbound-only from Frecency.
 *
 * B3: no exported entry persists anything before the bridge is
 * enabled, the caller is authenticated and the accepted-traffic
 * rate budget allows it. Counters are in-memory only.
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
 * Rate budget per exported surface (B3), so an unauthenticated
 * flood cannot persist state or exhaust a legitimate sender's
 * allowance.
 */
internal object DikcizBridgeRateLimits {
    val shareReceive = DikcizBridgeRateLimit(20)

    internal fun resetForTest() {
        shareReceive.resetForTest()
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
        if (!DikcizPowerMode.isOn(this)) {
            finishWithToast(getString(R.string.dikciz_power_off_refusal))
            return
        }
        val state = DikcizBridges.state()
        if (!DikcizBridges.shareReceiveAllowed(
                state, DikcizBridges.isCorrupt(),
            )
        ) {
            finishWithToast(getString(R.string.dikciz_share_disabled))
            return
        }
        if (!DikcizBridgeRateLimits.shareReceive.allow()) {
            finishWithToast(getString(R.string.dikciz_share_rate))
            return
        }
        setContentView(TextView(this).apply {
            text = getString(R.string.dikciz_share_receiving)
            setPadding(48, 48, 48, 48)
        })
        val shareIntent = Intent(intent)
        Thread {
            val received = receive(shareIntent)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (received == null) {
                    finishWithToast(getString(R.string.dikciz_share_bounds))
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
        if (!DikcizPowerMode.isOn(this) || !DikcizBridges.shareReceiveAllowed(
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
            text = getString(R.string.dikciz_share_shared)
            applyUiType(UiTypeRole.DialogTitle)
        })
        layout.addView(TextView(this).apply {
            text = buildString {
                item.subject?.let { append(it).append("\n\n") }
                item.text?.let { append(it.take(2000)) }
                if (item.streams.isNotEmpty()) {
                    append("\n\n")
                    append(
                        getString(
                            R.string.dikciz_share_files,
                            item.streams.size,
                            item.streams.sumOf { it.bytes },
                        ),
                    )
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
            layout.addView(UiButton.create(
                this,
                getString(R.string.dikciz_share_send_to, destination.label) +
                    (ranking.why?.let { " — $it" } ?: ""),
                UiButtonKind.Quiet,
            ).apply {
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
                                DikcizMessages.show(this@DikcizShareActivity, getString(R.string.dikciz_share_routing_failed), long = true)
                            }
                        }
                    }.apply { isDaemon = true }.start()
                }
            })
        }
        layout.addView(UiButton.create(this, getString(R.string.dikciz_share_keep), UiButtonKind.Quiet) {
            finish()
        })
        layout.addView(UiButton.create(this, getString(R.string.dikciz_share_discard), UiButtonKind.Delete) {
            DikcizShareInbox.remove(this@DikcizShareActivity, item.id)
            finish()
        })
        setContentView(ScrollView(this).apply { addView(layout) })
    }

    private fun finishWithToast(message: String) {
        DikcizMessages.show(this, message, long = true)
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
            "home", "drawer", "search" -> startHome(kind)
            // The same screen Android's own Settings entry opens,
            // which any app may already ask for.
            "settings" -> startSettings()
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

    private fun startSettings() {
        val intent = Intent(this, DikcizHomeActivity::class.java)
            .setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { startActivity(intent) }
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
        if (!DikcizPowerMode.isOn(context) ||
            !DikcizBridges.state().muse.enabled ||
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
                CHANNEL_ID, context.getString(R.string.dikciz_muse_ask_title),
                android.app.NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description =
                    context.getString(R.string.dikciz_muse_channel_description)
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
        ).setLabel(context.getString(R.string.dikciz_muse_ask_title)).build()
        val replyAction = android.app.Notification.Action.Builder(
            null, context.getString(R.string.dikciz_muse_action_ask), pending(ACTION_REPLY, 1),
        ).addRemoteInput(remoteInput).build()
        val dictateAction = android.app.Notification.Action.Builder(
            null, context.getString(R.string.dikciz_muse_action_dictate), pending(ACTION_DICTATE, 2),
        ).build()
        val openAction = android.app.Notification.Action.Builder(
            null, context.getString(R.string.dikciz_muse_action_open), pending(ACTION_OPEN, 3),
        ).build()
        val notification = android.app.Notification.Builder(
            context, CHANNEL_ID,
        )
            .setSmallIcon(R.mipmap.dikciz_launcher_icon)
            .setContentTitle(context.getString(R.string.dikciz_muse_ask_title))
            .setContentText(context.getString(R.string.dikciz_muse_notification_text))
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
                DikcizMessages.show(context, context.getString(if (opened) {
                        R.string.dikciz_muse_sent
                    } else {
                        R.string.dikciz_muse_unavailable
                    }))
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
                getString(R.string.dikciz_muse_ask_title),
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
            DikcizMessages.show(this, getString(R.string.dikciz_muse_no_recognizer), long = true)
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
            DikcizMessages.show(this, getString(R.string.dikciz_muse_unavailable), long = true)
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
