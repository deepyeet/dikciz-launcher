package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject

/**
 * Per-app notification policy enforcement (design §8.3, R9).
 * Scoped grants intersect the private policy on every surface:
 * list, dismiss, snooze, reply, action redeem, media list and
 * control, the important-notifications projection and the state
 * snapshot. The default mode is metadata-only (package, time,
 * category, count — no title or text) until the owner opts an
 * app into full mode on the phone; hidden apps leave every
 * surface. Direct owner-UI use is local and not policy-bound;
 * owner tokens are remote and are.
 *
 * There is no OTP/verification-code redaction claim: the
 * metadata default is the protection, and full mode is an
 * explicit per-app owner choice.
 */
internal object DikcizNotificationAccess {
    fun isOwnerUi(actor: DikcizActor?): Boolean =
        actor?.kind == DikcizActorKind.OwnerUi &&
            actor.lineage.all { it.isOwner }

    fun actorLabel(actor: DikcizActor?): String =
        actor?.effective?.label ?: "unknown"

    fun modeFor(actor: DikcizActor?, packageName: String): String =
        if (isOwnerUi(actor)) {
            DikcizPrivileged.MODE_FULL
        } else {
            DikcizPrivileged.notificationPolicy().modeFor(packageName)
        }

    fun visible(
        actor: DikcizActor?,
        notification: StatusBarNotification,
    ): Boolean = modeFor(actor, notification.packageName) !=
        DikcizPrivileged.MODE_HIDDEN

    fun actionAllowed(actor: DikcizActor?, packageName: String): Boolean =
        isOwnerUi(actor) || packageName in
            DikcizPrivileged.notificationPolicy().actionAllowedApps

    fun replyAllowed(actor: DikcizActor?, packageName: String): Boolean =
        isOwnerUi(actor) || packageName in
            DikcizPrivileged.notificationPolicy().replyAllowedApps

    /**
     * One notification as [actor] may see it. Metadata mode
     * carries no title, text, action titles or tokens. Full mode
     * carries title/text and, only when the app is also
     * action/reply-allowed, freshly minted bound action tokens.
     */
    fun project(
        actor: DikcizActor?,
        notification: StatusBarNotification,
        mintTokens: Boolean = true,
    ): JSONObject {
        val mode = modeFor(actor, notification.packageName)
        val document = JSONObject()
            .put("key", notification.key)
            .put("packageName", notification.packageName)
            .put("postTimeMilliseconds", notification.postTime)
            .put(
                "category",
                notification.notification.category ?: JSONObject.NULL,
            )
            .put("mode", mode)
            .put(
                "policyEpoch",
                DikcizPrivileged.notificationPolicy().policyEpoch,
            )
        if (mode != DikcizPrivileged.MODE_FULL) {
            return document
                .put("title", JSONObject.NULL)
                .put("text", JSONObject.NULL)
                .put("actionTokens", JSONArray())
                .put("actions", JSONArray())
        }
        val extras = notification.notification.extras
        document
            .put(
                "title",
                extras.getCharSequence(
                    android.app.Notification.EXTRA_TITLE,
                )?.toString()?.take(DikcizNativeCommands.MAXIMUM_TEXT)
                    ?: JSONObject.NULL,
            )
            .put(
                "text",
                extras.getCharSequence(
                    android.app.Notification.EXTRA_TEXT,
                )?.toString()?.take(DikcizNativeCommands.MAXIMUM_TEXT)
                    ?: JSONObject.NULL,
            )
        val actions = if (mintTokens &&
            (actionAllowed(actor, notification.packageName) ||
                replyAllowed(actor, notification.packageName))
        ) {
            DikcizNotificationActionRegistry.mint(
                actorLabel(actor), notification,
                actionAllowed(actor, notification.packageName),
                replyAllowed(actor, notification.packageName),
            )
        } else {
            JSONArray()
        }
        val tokens = JSONArray()
        for (index in 0 until actions.length()) {
            tokens.put(actions.getJSONObject(index).getString("actionToken"))
        }
        return document.put("actionTokens", tokens).put("actions", actions)
    }

    /**
     * Important-notifications projection for the widget: narrow,
     * policy-filtered, no action tokens ever. Importance is the
     * notification's own ranking signal (ongoing / high category
     * / recent), bounded to [limit].
     */
    fun important(
        context: Context,
        actor: DikcizActor?,
        limit: Int,
    ): JSONObject {
        DikcizPrivileged.requireNotification(actor)
        if (!DikcizAutomationStatus.hasNotificationListenerAccess(context)) {
            DikcizNativeCommands.failure(
                "native_permission_notificationListener",
                "Enable Android notification-listener access",
            )
        }
        val all = DikcizNotificationListenerService.currentNotifications()
            ?: DikcizNativeCommands.failure(
                "notification_listener_unavailable",
                "Android notification listener is not connected",
            )
        val hidden = DikcizHiddenApps.visibleTo(context, actor)
        val visible = all.filter {
            it.packageName !in hidden && visible(actor, it)
        }.sortedWith(
            compareByDescending<StatusBarNotification> {
                importanceRank(it)
            }.thenByDescending { it.postTime },
        ).take(limit)
        return JSONObject()
            .put(
                "notifications",
                JSONArray(visible.map { notification ->
                    project(actor, notification, mintTokens = false)
                        .put("important", importanceRank(notification) > 0)
                }),
            )
            .put("count", visible.size)
            .put(
                "policyEpoch",
                DikcizPrivileged.notificationPolicy().policyEpoch,
            )
    }

    internal fun importanceRank(
        notification: StatusBarNotification,
    ): Int {
        var rank = 0
        if (notification.isOngoing) rank += 2
        if (notification.notification.category in IMPORTANT_CATEGORIES) {
            rank += 2
        }
        if (notification.notification.flags and
            android.app.Notification.FLAG_HIGH_PRIORITY != 0
        ) {
            rank += 1
        }
        return rank
    }

    private val IMPORTANT_CATEGORIES = setOf(
        android.app.Notification.CATEGORY_CALL,
        android.app.Notification.CATEGORY_MESSAGE,
        android.app.Notification.CATEGORY_ALARM,
        android.app.Notification.CATEGORY_REMINDER,
        android.app.Notification.CATEGORY_EVENT,
    )



}
