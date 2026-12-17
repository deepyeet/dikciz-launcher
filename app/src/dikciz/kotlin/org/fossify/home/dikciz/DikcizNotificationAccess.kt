package org.fossify.home.dikciz

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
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
     * Media-allowed, with hidden mode trumping the allowlist:
     * contradictory policy entries (hidden + media-allowed)
     * resolve to the more private one on every media surface —
     * list, control, events and retained replay.
     */
    fun mediaAllowed(actor: DikcizActor?, packageName: String): Boolean =
        isOwnerUi(actor) || (
            packageName in
                DikcizPrivileged.notificationPolicy().mediaAllowedApps &&
                modeFor(actor, packageName) !=
                DikcizPrivileged.MODE_HIDDEN
            )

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

    fun mediaControllers(context: Context): List<MediaController> {
        val manager = context.getSystemService(
            MediaSessionManager::class.java,
        ) ?: DikcizNativeCommands.failure(
            DikcizNativeCommands.ERROR_UNAVAILABLE,
            "Media session service unavailable",
        )
        return try {
            manager.getActiveSessions(
                ComponentName(
                    context, DikcizNotificationListenerService::class.java,
                ),
            )
        } catch (exception: SecurityException) {
            DikcizNativeCommands.failure(
                "native_permission_notificationListener",
                "Enable Android notification-listener access",
            )
        }
    }

    fun mediaProject(
        actor: DikcizActor?,
        controller: MediaController,
    ): JSONObject {
        val full = modeFor(actor, controller.packageName) ==
            DikcizPrivileged.MODE_FULL
        fun metadata(key: String): Any = if (full) {
            controller.metadata?.getString(key)
                ?.take(DikcizNativeCommands.MAXIMUM_TEXT)
                ?: JSONObject.NULL
        } else {
            JSONObject.NULL
        }
        return JSONObject()
            .put("packageName", controller.packageName)
            .put(
                "playbackState",
                controller.playbackState?.state ?: JSONObject.NULL,
            )
            .put(
                "positionMilliseconds",
                controller.playbackState?.position ?: JSONObject.NULL,
            )
            .put("title", metadata(MediaMetadata.METADATA_KEY_TITLE))
            .put("artist", metadata(MediaMetadata.METADATA_KEY_ARTIST))
            .put("album", metadata(MediaMetadata.METADATA_KEY_ALBUM))
            .put(
                "durationMilliseconds",
                // Duration is track content: metadata mode
                // withholds it with title/artist/album, or it
                // fingerprints the track on its own.
                if (full) {
                    controller.metadata
                        ?.getLong(MediaMetadata.METADATA_KEY_DURATION)
                        ?: JSONObject.NULL
                } else {
                    JSONObject.NULL
                },
            )
            .put("mode", modeFor(actor, controller.packageName))
    }

    /** Dispatch one media transport command; caller checked policy. */
    fun dispatchMedia(
        controller: MediaController,
        command: DikcizMediaControlCommand,
        positionMilliseconds: Long?,
    ) {
        val controls = controller.transportControls
        when (command) {
            DikcizMediaControlCommand.Play -> controls.play()
            DikcizMediaControlCommand.Pause -> controls.pause()
            DikcizMediaControlCommand.PlayPause ->
                if (controller.playbackState?.state ==
                    PlaybackState.STATE_PLAYING
                ) {
                    controls.pause()
                } else {
                    controls.play()
                }
            DikcizMediaControlCommand.SkipNext -> controls.skipToNext()
            DikcizMediaControlCommand.SkipPrevious ->
                controls.skipToPrevious()
            DikcizMediaControlCommand.SeekTo ->
                controls.seekTo(positionMilliseconds ?: 0)
        }
    }
}
