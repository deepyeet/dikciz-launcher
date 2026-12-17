package org.fossify.home.dikciz

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Notification action tokens (design §8.3, R9). Tokens are minted
 * only inside an authorised notificationsList projection — never
 * on notificationPosted, never in automation events or the
 * journal — and are bound to {actor, package, notification key,
 * action index, action-title hash, policy epoch}. They are
 * single-use with a 60-second life. Redeem re-checks the actor,
 * the second gate, the per-app policy (action vs reply lists),
 * the policy epoch and that the notification is still active
 * with the same action; any mismatch burns the token and fails
 * as target-unavailable. Policy or gate changes clear the
 * registry (see privilegedUpdate).
 */
internal object DikcizNotificationActionRegistry {
    private val entries = LinkedHashMap<String, Entry>()

    internal data class Binding(
        val actorLabel: String,
        val packageName: String,
        val notificationKey: String,
        val actionIndex: Int,
        val titleHash: String,
        val policyEpoch: Long,
        val purposes: Set<String>,
    )

    private data class Entry(
        val binding: Binding,
        val pendingIntent: PendingIntent,
        val title: String,
        val remoteInputs: Array<RemoteInput>,
        val expiresAtElapsedMilliseconds: Long,
    )

    const val PURPOSE_ACTION = "action"
    const val PURPOSE_REPLY = "reply"

    /**
     * Mint bound tokens for one notification's actions and return
     * the actions array for the list projection. Actions the
     * actor may not use (no action purpose, or reply-only action
     * without reply purpose) are omitted entirely.
     */
    fun mint(
        actorLabel: String,
        notification: StatusBarNotification,
        actionAllowed: Boolean,
        replyAllowed: Boolean,
    ): JSONArray = synchronized(this) {
        val now = SystemClock.elapsedRealtime()
        removeExpiredEntries(now)
        val policyEpoch = DikcizPrivileged.notificationPolicy().policyEpoch
        val actions = JSONArray()
        notification.notification.actions?.forEachIndexed { index, action ->
            val pendingIntent = action.actionIntent ?: return@forEachIndexed
            if (actions.length() >= MAXIMUM_ACTIONS_PER_NOTIFICATION) {
                return@forEachIndexed
            }
            val remoteInputs = action.remoteInputs.orEmpty()
                .filter { it.allowFreeFormInput }.toTypedArray()
            val purposes = buildSet {
                if (actionAllowed) add(PURPOSE_ACTION)
                if (replyAllowed && remoteInputs.isNotEmpty()) {
                    add(PURPOSE_REPLY)
                }
            }
            if (purposes.isEmpty()) return@forEachIndexed
            val title = action.title?.toString()
                ?.take(DikcizNativeCommands.MAXIMUM_TEXT).orEmpty()
            val token = UUID.randomUUID().toString()
            entries[token] = Entry(
                binding = Binding(
                    actorLabel = actorLabel,
                    packageName = notification.packageName,
                    notificationKey = notification.key,
                    actionIndex = index,
                    titleHash = DikcizBridges.sha256Hex(title),
                    policyEpoch = policyEpoch,
                    purposes = purposes,
                ),
                pendingIntent = pendingIntent,
                title = title,
                remoteInputs = remoteInputs,
                expiresAtElapsedMilliseconds =
                    now + ACTION_TOKEN_LIFETIME_MILLISECONDS,
            )
            actions.put(
                JSONObject().put("actionToken", token)
                    .put("title", title)
                    .put("supportsReply", remoteInputs.isNotEmpty()),
            )
        }
        removeOverflowEntries()
        actions
    }

    /**
     * Pure redeem validation (unit-tested): returns null when the
     * binding still authorises [purpose] for [actorLabel] under
     * the current policy, else the burn reason.
     */
    internal fun redeemDenial(
        binding: Binding,
        actorLabel: String,
        purpose: String,
        gateEnabled: Boolean,
        policy: DikcizPrivileged.NotificationPolicy,
        scriptAllowedPackages: Set<String>?,
    ): String? = when {
        !gateEnabled -> "notification gate is disabled"
        binding.actorLabel != actorLabel -> "actor mismatch"
        purpose !in binding.purposes -> "purpose not minted"
        binding.policyEpoch != policy.policyEpoch ->
            "notification policy changed since mint"
        policy.modeFor(binding.packageName) ==
            DikcizPrivileged.MODE_HIDDEN ->
            "package is hidden in the notification policy"
        purpose == PURPOSE_ACTION &&
            binding.packageName !in policy.actionAllowedApps ->
            "package is not action-allowed"
        purpose == PURPOSE_REPLY &&
            binding.packageName !in policy.replyAllowedApps ->
            "package is not reply-allowed"
        scriptAllowedPackages != null &&
            binding.packageName !in scriptAllowedPackages ->
            "script policy does not allow this package"
        else -> null
    }

    private fun takeEntry(
        token: String,
        actorLabel: String,
        purpose: String,
        scriptAllowedPackages: Set<String>?,
        ownerUi: Boolean,
    ): Entry? {
        val entry = synchronized(this) {
            removeExpiredEntries(SystemClock.elapsedRealtime())
            // Burn on any redeem attempt, success or mismatch.
            entries.remove(token)
        } ?: return null
        if (!ownerUi) {
            val denial = redeemDenial(
                entry.binding, actorLabel, purpose,
                gateEnabled = DikcizPrivileged.state().notification.enabled &&
                    !DikcizPrivileged.isCorrupt(),
                policy = DikcizPrivileged.notificationPolicy(),
                scriptAllowedPackages = scriptAllowedPackages,
            )
            if (denial != null) return null
        } else if (purpose !in entry.binding.purposes) {
            return null
        }
        // The notification must still be active with the same
        // action at the same index and title.
        val current = DikcizNotificationListenerService
            .currentNotifications()
            ?.firstOrNull { it.key == entry.binding.notificationKey }
            ?: return null
        if (current.packageName != entry.binding.packageName) return null
        val action = current.notification.actions
            ?.getOrNull(entry.binding.actionIndex) ?: return null
        val title = action.title?.toString()
            ?.take(DikcizNativeCommands.MAXIMUM_TEXT).orEmpty()
        if (DikcizBridges.sha256Hex(title) != entry.binding.titleHash) {
            return null
        }
        return entry
    }

    fun consume(
        token: String,
        actor: DikcizActor?,
        scriptAllowedPackages: Set<String>? = null,
    ): DikcizNotificationActionResult {
        val entry = takeEntry(
            token, DikcizNotificationAccess.actorLabel(actor),
            PURPOSE_ACTION, scriptAllowedPackages,
            DikcizNotificationAccess.isOwnerUi(actor),
        ) ?: return DikcizNotificationActionResult.TargetUnavailable
        return try {
            entry.pendingIntent.send()
            DikcizNotificationActionResult.Executed
        } catch (_: PendingIntent.CanceledException) {
            DikcizNotificationActionResult.TargetUnavailable
        } catch (_: SecurityException) {
            DikcizNotificationActionResult.AndroidRejected
        }
    }

    fun reply(
        context: Context,
        token: String,
        text: String,
        actor: DikcizActor?,
    ): DikcizNotificationActionResult {
        val entry = takeEntry(
            token, DikcizNotificationAccess.actorLabel(actor),
            PURPOSE_REPLY, null,
            DikcizNotificationAccess.isOwnerUi(actor),
        ) ?: return DikcizNotificationActionResult.TargetUnavailable
        if (entry.remoteInputs.isEmpty()) {
            return DikcizNotificationActionResult.ReplyUnsupported
        }
        val result = Bundle().apply {
            entry.remoteInputs.forEach { putCharSequence(it.resultKey, text) }
        }
        val fillIn = Intent()
        RemoteInput.addResultsToIntent(entry.remoteInputs, fillIn, result)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            RemoteInput.setResultsSource(
                fillIn, RemoteInput.SOURCE_FREE_FORM_INPUT,
            )
        }
        return try {
            entry.pendingIntent.send(context, 0, fillIn)
            DikcizNotificationActionResult.Executed
        } catch (_: PendingIntent.CanceledException) {
            DikcizNotificationActionResult.TargetUnavailable
        } catch (_: SecurityException) {
            DikcizNotificationActionResult.AndroidRejected
        }
    }

    fun remove(notificationKey: String) = synchronized(this) {
        entries.entries
            .filter { it.value.binding.notificationKey == notificationKey }
            .map(Map.Entry<String, Entry>::key)
            .forEach(entries::remove)
    }

    fun clear() = synchronized(this) { entries.clear() }

    private fun removeExpiredEntries(now: Long) {
        entries.entries
            .filter { it.value.expiresAtElapsedMilliseconds <= now }
            .map(Map.Entry<String, Entry>::key)
            .forEach(entries::remove)
    }

    private fun removeOverflowEntries() {
        while (entries.size > MAXIMUM_ACTION_TOKENS) {
            entries.remove(entries.entries.first().key)
        }
    }

    private const val ACTION_TOKEN_LIFETIME_MILLISECONDS = 60_000L
    private const val MAXIMUM_ACTIONS_PER_NOTIFICATION = 4
    private const val MAXIMUM_ACTION_TOKENS = 128
}

internal enum class DikcizNotificationActionResult {
    Executed,
    TargetUnavailable,
    AndroidRejected,
    ReplyUnsupported,
}
