package org.fossify.home.dikciz

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * State snapshot + diff (design §3.2). A snapshot is the caller's
 * filtered view, captured under the caller's authority: sections the
 * caller may not read are absent or explicitly unavailable at capture
 * time, and re-filtered on every read/diff so revoking a grant
 * shrinks stored views. Snapshots are actor-bound private records
 * (another actor's ID reads as not-found, never forbidden), bounded
 * in count/size/age. Diffs are capped (DikcizJsonDiff) and report
 * truncation with per-cap counts.
 */
internal object DikcizStateSnapshot {
    const val TYPE_SNAPSHOT = "stateSnapshot"
    const val TYPE_DIFF = "stateDiff"
    val TYPES = setOf(TYPE_SNAPSHOT, TYPE_DIFF)
    const val MAXIMUM_SNAPSHOTS = 64
    const val MAXIMUM_OWNER_SNAPSHOTS = 32
    const val MAXIMUM_ACTOR_SNAPSHOTS = 8
    const val MAXIMUM_SNAPSHOT_BYTES = 256 * 1024
    const val RETENTION_MILLISECONDS = 24L * 60 * 60 * 1000
    private val SECTIONS = listOf("device", "launcher", "foreground", "notifications", "apps")
    private const val MAXIMUM_RECENT_APPS = 20
    private const val MAXIMUM_PACKAGE_SCAN = 500

    private fun text(maximum: Int) = JSONObject().put("type", "string").put("maxLength", maximum)

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(
            TYPE_SNAPSHOT, "frecency_state_snapshot",
            "Capture a bounded, actor-bound state snapshot (device, launcher, foreground, notifications " +
                "counts, apps) filtered by the caller's authority at capture time and re-filtered on read. " +
                "Returns snapshotId and the captured sections; pass baselineId to also diff against an earlier " +
                "snapshot of yours. Stored privately, capped and expiring. Explicit command.stateSnapshot grant only.",
            mapOf(
                "sections" to JSONObject().put("type", "array").put("maxItems", SECTIONS.size)
                    .put("uniqueItems", true).put("items", text(32))
                    .put("description", "Subset of device, launcher, foreground, notifications, apps."),
                "baselineId" to text(36).put("description", "Earlier snapshotId of yours to diff against."),
            ),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            TYPE_DIFF, "frecency_state_diff",
            "Diff two of your state snapshots (fromId/toId) or two client-supplied documents (from/to, each " +
                "capped at 256 KiB). Stored snapshots are re-filtered under your current authority before " +
                "diffing; without hidden authority, aggregate apps/notifications counts in stored snapshots " +
                "null out when a hide list applies (truncated per-package detail cannot subtract a hidden " +
                "package exactly). Output is capped and reports truncated plus per-cap counts. Explicit command.stateDiff grant only.",
            mapOf(
                "fromId" to text(36),
                "toId" to text(36),
                "from" to JSONObject().put("type", "object"),
                "to" to JSONObject().put("type", "object"),
            ),
        ),
    )

    fun validate(type: String, request: JSONObject) {
        when (type) {
            TYPE_SNAPSHOT -> request.optJSONArray("sections")?.let { sections ->
                for (index in 0 until sections.length()) {
                    val section = sections.opt(index) as? String
                        ?: DikcizNativeCommands.invalid("sections must be strings")
                    if (section !in SECTIONS) {
                        DikcizNativeCommands.invalid("Unknown state section: $section")
                    }
                }
            }
            TYPE_DIFF -> {
                val byId = request.has("fromId") || request.has("toId")
                val byDocument = request.has("from") || request.has("to")
                if (byId == byDocument ||
                    (byId && !(request.has("fromId") && request.has("toId"))) ||
                    (byDocument && !(request.has("from") && request.has("to")))
                ) {
                    DikcizNativeCommands.invalid(
                        "Provide exactly fromId+toId or from+to",
                    )
                }
            }
        }
    }

    fun execute(context: Context, type: String, request: JSONObject, actor: DikcizActor?): JSONObject =
        when (type) {
            TYPE_SNAPSHOT -> snapshot(context, request, actor)
            TYPE_DIFF -> diff(context, request, actor)
            else -> DikcizNativeCommands.invalid()
        }

    // ---- authority -------------------------------------------------

    private fun mayRead(actor: DikcizActor?, type: String, probe: JSONObject? = null): Boolean {
        val effective = actor?.effective ?: return false
        if (effective.isOwner) return true
        return DikcizActorPipeline.allowsCommand(effective, type, probe)
    }

    private fun mayReadNotifications(actor: DikcizActor?) =
        mayRead(actor, DikcizNativeCommands.TYPE_NOTIFICATIONS)

    private fun mayReadApps(actor: DikcizActor?) = mayRead(
        actor,
        DikcizAutomationControlPlane.TYPE_APP_CATALOGUE,
        JSONObject().put(DikcizAutomationControlPlane.KEY_SORT, "label"),
    )

    private fun mayReadLauncher(actor: DikcizActor?) =
        mayRead(actor, DikcizAutomationControlPlane.TYPE_HOME_GET) ||
            mayRead(actor, "configGet")

    private fun mayReadForeground(actor: DikcizActor?) =
        actor?.effective?.isOwner == true || DikcizActorPipeline.mayReadUsage(actor)

    /**
     * Re-filter a captured sections document under current authority.
     * Sections the caller may no longer read collapse to the same
     * unavailable shape capture would have produced.
     *
     * [countsMayIncludeHidden] is true for stored snapshots: their
     * aggregate counts were captured under an earlier hide list /
     * authority, and the stored per-package detail is truncated
     * (recentlyInstalled is the newest 20 packages,
     * notifications byPackage the top 50), so a hidden package's
     * contribution cannot be subtracted exactly — a hidden app
     * with several launchable components, or notifications beyond
     * the byPackage cut, would leave a count that still includes
     * it and leaks its presence by difference. Such counts null
     * out on re-filter whenever a hide list applies. Fresh
     * capture passes false: its sections were just built under
     * the same hide list, so their counts already exclude hidden
     * packages exactly and stay numeric.
     */
    internal fun filterSections(
        sections: JSONObject,
        actor: DikcizActor?,
        hiddenPackages: Set<String> = emptySet(),
        countsMayIncludeHidden: Boolean = true,
    ): JSONObject {
        val result = JSONObject(sections.toString())
        // An app hidden after capture must leave stored sections on
        // read for actors without hidden authority.
        if (hiddenPackages.isNotEmpty()) {
            result.optJSONObject("apps")?.let { apps ->
                val recent = apps.optJSONArray("recentlyInstalled")
                if (recent != null) {
                    val kept = JSONArray()
                    for (index in 0 until recent.length()) {
                        val entry = recent.optJSONObject(index) ?: continue
                        if (entry.optString("package") !in hiddenPackages) {
                            kept.put(entry)
                        }
                    }
                    apps.put("recentlyInstalled", kept)
                }
                if (countsMayIncludeHidden && apps.has("launchableCount")) {
                    apps.put("launchableCount", JSONObject.NULL)
                }
            }
            result.optJSONObject("notifications")?.let { notifications ->
                // T9 B8: a hide list makes absence unprovable from
                // this section, whatever the capture-time marker said.
                notifications.put("filtered", true)
                notifications.optJSONObject("byPackage")?.let { byPackage ->
                    hiddenPackages.forEach { packageName ->
                        byPackage.remove(packageName)
                    }
                }
                if (countsMayIncludeHidden && notifications.has("count")) {
                    notifications.put("count", JSONObject.NULL)
                }
            }
            result.optJSONObject("foreground")?.let { foreground ->
                if (foreground.optString("package") in hiddenPackages) {
                    foreground.put("package", JSONObject.NULL)
                        .put("source", "unknown")
                        .put("confidence", "unknown")
                }
            }
        }
        if (result.has("notifications") && !mayReadNotifications(actor)) {
            result.put(
                "notifications",
                JSONObject().put("available", false).put("reason", "grant_required"),
            )
        } else if (result.has("notifications") &&
            !DikcizPrivileged.notificationAllowed(actor)
        ) {
            // Second gate / dormant suspension rechecked on
            // every read (T7 review B2): a snapshot captured
            // while the gate was open collapses once it closes
            // or the holder is suspended, like a revoked grant.
            result.put(
                "notifications",
                JSONObject().put("available", false)
                    .put("reason", DikcizPrivileged.ERROR_DISABLED),
            )
        }
        if (result.has("foreground") &&
            result.optJSONObject("foreground")
                ?.optString("source") == "accessibility" &&
            !DikcizPrivileged.accessibilityAllowed(actor)
        ) {
            // Accessibility-sourced foreground collapses when
            // the second gate closes or the holder suspends;
            // usage-sourced foreground is governed by the usage
            // grant below, not the accessibility gate.
            result.put(
                "foreground",
                JSONObject().put("package", JSONObject.NULL)
                    .put("source", "unknown")
                    .put("confidence", "unknown")
                    .put("reason", DikcizPrivileged.ERROR_DISABLED),
            )
        }
        if (result.has("foreground") && !mayReadForeground(actor)) {
            result.put(
                "foreground",
                JSONObject().put("package", JSONObject.NULL).put("source", "unknown")
                    .put("confidence", "unknown").put("reason", "grant_required"),
            )
        }
        if (result.has("apps") && !mayReadApps(actor)) {
            result.put(
                "apps",
                JSONObject().put("available", false).put("reason", "grant_required"),
            )
        }
        if (result.has("launcher") && !mayReadLauncher(actor)) {
            result.put(
                "launcher",
                JSONObject().put("available", false).put("reason", "grant_required"),
            )
        }
        return result
    }

    // ---- capture ---------------------------------------------------

    private fun snapshot(context: Context, request: JSONObject, actor: DikcizActor?): JSONObject {
        DikcizPrivileged.attach(context)
        val requested = request.optJSONArray("sections")?.let { array ->
            (0 until array.length()).map { array.getString(it) }
        } ?: SECTIONS
        val sections = JSONObject()
        for (section in requested) {
            sections.put(
                section,
                when (section) {
                    "device" -> deviceSection(context)
                    "launcher" -> launcherSection(context, actor)
                    "foreground" -> foregroundSection(context, actor)
                    "notifications" -> notificationsSection(context, actor)
                    "apps" -> appsSection(context, actor)
                    else -> DikcizNativeCommands.invalid("Unknown state section")
                },
            )
        }
        // Fresh capture: sections were just built under this hide
        // list, so counts already exclude hidden packages.
        val filtered = filterSections(
            sections, actor, DikcizHiddenApps.visibleTo(context, actor),
            countsMayIncludeHidden = false,
        )
        val id = UUID.randomUUID().toString()
        val at = System.currentTimeMillis()
        val record = JSONObject()
            .put("snapshotId", id)
            .put("actor", actor?.effective?.label ?: "system:unknown")
            .put("actorKey", actor?.policyKey ?: "system:unknown")
            .put("actorKind", actor?.effective?.kind?.label ?: "system")
            .put("at", at)
            .put("sections", filtered)
        store(context, record)
        val result = JSONObject()
            .put("snapshotId", id).put("at", at).put("sections", filtered)
        request.optString("baselineId").takeIf { it.isNotEmpty() }?.let { baselineId ->
            val baseline = load(context, baselineId, actor)
                ?: DikcizNativeCommands.failure(
                    DikcizNativeCommands.ERROR_NOT_FOUND, "Snapshot not found",
                )
            result.put(
                "diffFromBaseline",
                DikcizJsonDiff.diff(
                    filterSections(
                        baseline.getJSONObject("sections"), actor,
                        DikcizHiddenApps.visibleTo(context, actor),
                    ),
                    filtered,
                ),
            )
        }
        return result
    }

    internal fun deviceSection(context: Context): JSONObject {
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity?.activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
        val audio = context.getSystemService(AudioManager::class.java)
        val notifications = context.getSystemService(NotificationManager::class.java)
        val interruption = notifications?.currentInterruptionFilter
        return JSONObject()
            .put("screenOn", power.isInteractive)
            .put("keyguardLocked", keyguard.isKeyguardLocked)
            .put(
                "batteryPercent",
                if (level >= 0 && scale > 0) level * 100 / scale else JSONObject.NULL,
            )
            .put(
                "charging",
                status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL,
            )
            .put(
                "network",
                JSONObject()
                    .put("available", network != null)
                    .put(
                        "validated",
                        network?.hasCapability(
                            NetworkCapabilities.NET_CAPABILITY_VALIDATED,
                        ) ?: false,
                    )
                    .put("metered", network?.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_NOT_METERED,
                    ) == false)
                    .put("wifi", network?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ?: false)
                    .put(
                        "cellular",
                        network?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ?: false,
                    )
                    .put("vpn", network?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ?: false),
            )
            .put(
                "ringerMode",
                when (audio?.ringerMode) {
                    AudioManager.RINGER_MODE_SILENT -> "silent"
                    AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                    AudioManager.RINGER_MODE_NORMAL -> "normal"
                    else -> JSONObject.NULL
                },
            )
            .put(
                "interruptionFilter",
                when (interruption) {
                    NotificationManager.INTERRUPTION_FILTER_ALL -> "all"
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "priority"
                    NotificationManager.INTERRUPTION_FILTER_NONE -> "none"
                    NotificationManager.INTERRUPTION_FILTER_ALARMS -> "alarms"
                    else -> JSONObject.NULL
                },
            )
    }

    internal fun launcherSection(context: Context, actor: DikcizActor?): JSONObject {
        if (!mayReadLauncher(actor)) {
            return JSONObject().put("available", false).put("reason", "grant_required")
        }
        val store = HomeConfigStore(context)
        // P1.5: quarantine load so a broken item never makes the
        // launcher section unavailable; count + digest only, no
        // raw paths/details.
        val configuration = runCatching {
            if (!store.hasSharedStorageAccess()) null
            else store.loadOrCreate()
        }.getOrNull()
        val document = configuration?.let {
            store.configurationDocument(it)
        }
        return JSONObject()
            .put("available", document != null)
            .put(
                "quarantinedCount",
                configuration?.quarantineReport?.items?.size ?: 0,
            )
            .put(
                "quarantineDigest",
                configuration?.quarantineDigest() ?: "",
            )
            .put("selectedPageId", DikcizRuntimeState.selectedPageId ?: JSONObject.NULL)
            .put("homePageId", DikcizRuntimeState.homePageId ?: JSONObject.NULL)
            .put("profileId", DikcizRuntimeState.profileId ?: JSONObject.NULL)
            .put("safeMode", DikcizRuntimeState.safeMode ?: JSONObject.NULL)
            .put(
                "configRevision",
                document?.let { DikcizCanonicalJson.structuralRevision(it) } ?: JSONObject.NULL,
            )
            .put(
                "configFullRevision",
                document?.let { DikcizCanonicalJson.fullRevision(it) } ?: JSONObject.NULL,
            )
    }

    internal fun foregroundSection(context: Context, actor: DikcizActor?): JSONObject {
        val section = foregroundSectionRaw(context, actor)
        val hidden = DikcizHiddenApps.visibleTo(context, actor)
        if (section.optString("package") in hidden) {
            return JSONObject().put("package", JSONObject.NULL)
                .put("source", "unknown").put("confidence", "unknown")
        }
        return section
    }

    private fun foregroundSectionRaw(context: Context, actor: DikcizActor?): JSONObject {
        if (!mayReadForeground(actor)) {
            return JSONObject().put("package", JSONObject.NULL).put("source", "unknown")
                .put("confidence", "unknown").put("reason", "grant_required")
        }
        // Accessibility-sourced foreground needs the second
        // gate and dormant recheck for this actor (T7 review
        // B2); without it the section falls back to the
        // usage-derived coarse source the usage grant allows.
        DikcizPrivileged.attach(context)
        val accessibilityPackage = runCatching {
            if (DikcizPrivileged.accessibilityAllowed(actor) &&
                DikcizAccessibilityAutomation.isEnabled(context)
            ) {
                DikcizAccessibilityAutomation.foregroundPackage()
            } else {
                null
            }
        }.getOrNull()
        if (accessibilityPackage != null) {
            return JSONObject().put("package", accessibilityPackage)
                .put("source", "accessibility").put("confidence", "exact")
        }
        // Usage-derived foreground is coarse: most recent resume in a
        // bounded window, never presented as exact.
        val usagePackage = runCatching {
            if (DikcizDeviceAccess.state(
                    context, DikcizDeviceAccessRequirement.UsageAccess,
                ) != DikcizDeviceAccessState.Granted
            ) {
                null
            } else {
                val manager = context.getSystemService(
                    android.app.usage.UsageStatsManager::class.java,
                )
                val now = System.currentTimeMillis()
                val events = manager?.queryEvents(now - 10 * 60 * 1000, now)
                var latest: String? = null
                var latestAt = 0L
                val event = android.app.usage.UsageEvents.Event()
                while (events?.hasNextEvent() == true) {
                    events.getNextEvent(event)
                    if (event.eventType ==
                        android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED &&
                        event.timeStamp >= latestAt
                    ) {
                        latestAt = event.timeStamp
                        latest = event.packageName
                    }
                }
                latest
            }
        }.getOrNull()
        return if (usagePackage != null) {
            JSONObject().put("package", usagePackage).put("source", "usage")
                .put("confidence", "coarse")
        } else {
            JSONObject().put("package", JSONObject.NULL).put("source", "unknown")
                .put("confidence", "unknown")
        }
    }

    internal fun notificationsSection(context: Context, actor: DikcizActor?): JSONObject {
        if (!mayReadNotifications(actor)) {
            return JSONObject().put("available", false).put("reason", "grant_required")
        }
        if (!DikcizAutomationStatus.hasNotificationListenerAccess(context)) {
            return JSONObject().put("available", false)
                .put("reason", "notification_listener_not_enabled")
        }
        val current = DikcizNotificationListenerService.currentNotifications()
            ?: return JSONObject().put("available", false)
                .put("reason", "notification_listener_unavailable")
        // T7: second gate, dormant suspension and per-app
        // policy intersect the grant; hidden-mode packages
        // leave the counts. notificationAllowed is the exact
        // requireNotification check (owner-UI exempt), never an
        // enabled-only re-derivation.
        DikcizPrivileged.attach(context)
        if (!DikcizPrivileged.notificationAllowed(actor)) {
            return JSONObject().put("available", false)
                .put("reason", DikcizPrivileged.ERROR_DISABLED)
        }
        val hidden = DikcizHiddenApps.visibleTo(context, actor)
        val visible = current.filter {
            it.packageName !in hidden &&
                DikcizNotificationAccess.visible(actor, it)
        }
        val byPackage = visible.groupingBy { it.packageName }.eachCount()
        return JSONObject()
            .put("available", true)
            .put("count", visible.size)
            // T9 B8: absence proofs need to know the detail is
            // incomplete — byPackage is capped at the top 50
            // packages and hidden/policy-filtered notifications
            // leave the counts entirely.
            .put("byPackageTruncated", byPackage.size > 50)
            .put("filtered", visible.size != current.size)
            .put(
                "byPackage",
                JSONObject().apply {
                    byPackage.entries.sortedByDescending { it.value }.take(50)
                        .forEach { put(it.key, it.value) }
                },
            )
    }

    private fun appsSection(context: Context, actor: DikcizActor?): JSONObject {
        if (!mayReadApps(actor)) {
            return JSONObject().put("available", false).put("reason", "grant_required")
        }
        val hidden = DikcizHiddenApps.visibleTo(context, actor)
        val launchable = DikcizAppCatalogue.load(context.packageManager, context.packageName)
            .filter { it.component.packageName !in hidden }
        val packages = launchable.map { it.component.packageName }.distinct()
        val recent = packages.take(MAXIMUM_PACKAGE_SCAN).mapNotNull { packageName ->
            runCatching {
                packageName to context.packageManager
                    .getPackageInfo(packageName, 0).firstInstallTime
            }.getOrNull()
        }.sortedByDescending { it.second }.take(MAXIMUM_RECENT_APPS)
        return JSONObject()
            .put("available", true)
            .put("launchableCount", launchable.size)
            .put(
                "recentlyInstalled",
                JSONArray(recent.map { (packageName, installedAt) ->
                    JSONObject().put("package", packageName)
                        .put("firstInstallTime", installedAt)
                }),
            )
    }

    /** Grant-filtered sections for verified-action postconditions. */
    internal fun sectionsFor(
        context: Context,
        actor: DikcizActor?,
        names: List<String>,
    ): JSONObject {
        DikcizPrivileged.attach(context)
        val sections = JSONObject()
        for (name in names) {
            sections.put(
                name,
                when (name) {
                    "device" -> deviceSection(context)
                    "launcher" -> launcherSection(context, actor)
                    "foreground" -> foregroundSection(context, actor)
                    "notifications" -> notificationsSection(context, actor)
                    else -> JSONObject().put("available", false)
                },
            )
        }
        return filterSections(
            sections, actor, DikcizHiddenApps.visibleTo(context, actor),
            countsMayIncludeHidden = false,
        )
    }

    // ---- storage ---------------------------------------------------

    private fun directory(context: Context): File {
        DikcizFileCommands.attach(context)
        return File(context.filesDir, "state-snapshots")
            .apply { mkdirs() }
    }

    @Synchronized
    private fun store(context: Context, record: JSONObject) {
        val bytes = record.toString().toByteArray(Charsets.UTF_8)
        if (bytes.size > MAXIMUM_SNAPSHOT_BYTES) {
            DikcizNativeCommands.failure(
                "snapshot_too_large", "State snapshot exceeds the $MAXIMUM_SNAPSHOT_BYTES-byte cap",
            )
        }
        val dir = directory(context)
        prune(dir)
        File(dir, record.getString("snapshotId") + ".json").writeBytes(bytes)
        prune(dir)
    }

    internal data class SnapshotMeta(
        val id: String,
        val partition: String,
        val at: Long,
    )

    /**
     * Snapshot partition is the effective actor's policy key:
     * owner-UI and owner-token are distinct actors for policy
     * pre-satisfaction (a snapshot by one never satisfies the
     * other's requirement), and wrappers partition under their
     * origin. [actorKey] is the stored policy key when present;
     * legacy records derive it from kind/label.
     */
    internal fun partitionOf(
        actorKind: String,
        actorLabel: String,
        actorKey: String = "",
    ): String = when {
        actorKey.isNotEmpty() -> "actor:$actorKey"
        actorKind == "ownerUi" -> "actor:ownerUi"
        actorLabel.isNotEmpty() -> "actor:$actorLabel"
        else -> "actor:$actorKind"
    }

    /**
     * Per-actor eviction partitions, pure for tests: TTL first, then
     * per-partition caps (a flooding actor evicts only its own
     * snapshots, never the owner's), then the global cap evicting
     * non-owner history before the owner's, oldest first.
     */
    internal fun evictions(metas: List<SnapshotMeta>, now: Long): Set<String> {
        val evict = mutableSetOf<String>()
        metas.filter { now - it.at > RETENTION_MILLISECONDS }
            .forEach { evict += it.id }
        var remaining = metas.filter { it.id !in evict }
        for ((partition, group) in remaining.groupBy { it.partition }) {
            val cap = if (partition == "actor:ownerUi" ||
                partition.startsWith("actor:ownerToken:")
            ) {
                MAXIMUM_OWNER_SNAPSHOTS
            } else {
                MAXIMUM_ACTOR_SNAPSHOTS
            }
            val excess = group.size - cap
            if (excess > 0) {
                group.sortedBy { it.at }.take(excess).forEach { evict += it.id }
            }
        }
        remaining = metas.filter { it.id !in evict }
        val globalExcess = remaining.size - MAXIMUM_SNAPSHOTS
        if (globalExcess > 0) {
            remaining
                .sortedWith(
                    compareBy(
                        {
                            it.partition == "actor:ownerUi" ||
                                it.partition.startsWith("actor:ownerToken:")
                        },
                        { it.at },
                    ),
                )
                .take(globalExcess)
                .forEach { evict += it.id }
        }
        return evict
    }

    private fun prune(dir: File) {
        val files = dir.listFiles { file -> file.name.endsWith(".json") } ?: return
        val metas = files.mapNotNull { file ->
            if (file.length() > MAXIMUM_SNAPSHOT_BYTES) {
                // Oversized records are not loadable; evict outright.
                return@mapNotNull SnapshotMeta(
                    file.name.removeSuffix(".json"), "actor:oversized", 0,
                )
            }
            val record = runCatching { JSONObject(file.readText()) }.getOrNull()
                ?: return@mapNotNull SnapshotMeta(
                    file.name.removeSuffix(".json"), "actor:unreadable", 0,
                )
            SnapshotMeta(
                id = file.name.removeSuffix(".json"),
                partition = partitionOf(
                    record.optString("actorKind"), record.optString("actor"),
                    record.optString("actorKey"),
                ),
                at = record.optLong("at", file.lastModified()),
            )
        }
        val evict = evictions(metas, System.currentTimeMillis())
        files.filter { it.name.removeSuffix(".json") in evict }
            .forEach { it.delete() }
    }

    @Synchronized
    private fun load(context: Context, id: String, actor: DikcizActor?): JSONObject? {
        if (!Regex("[a-f0-9-]{36}").matches(id)) return null
        val dir = directory(context)
        prune(dir)
        val file = File(dir, "$id.json")
        if (!file.isFile || file.length() > MAXIMUM_SNAPSHOT_BYTES) return null
        val record = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        val owner = actor?.effective?.isOwner == true
        if (!owner && record.optString("actor") != actor?.effective?.label) return null
        return record
    }

    // ---- policy support (T5) ----------------------------------------

    /** Current config structural revision, or null when unreadable. */
    fun currentConfigStructuralRevision(context: Context): String? {
        val store = HomeConfigStore(context)
        val document = runCatching {
            if (!store.hasSharedStorageAccess()) null
            else store.configurationDocument(store.loadOrCreate())
        }.getOrNull() ?: return null
        return DikcizCanonicalJson.structuralRevision(document)
    }

    /**
     * Whether [actor] captured a snapshot within [withinSeconds]
     * whose relevant sections were actually available (R7): an
     * empty or grant-blocked snapshot never satisfies a policy
     * snapshot requirement. Layout/config families need the
     * launcher section with a config revision equal to the current
     * structural revision (captured after the last structural
     * change); notification families need notifications available;
     * device families need the device section; input/UI families
     * need a known foreground or the device section; anything else
     * needs at least one available section. Same actor only (owner
     * partition for owner kinds).
     */
    fun recentForPolicy(
        context: Context,
        actor: DikcizActor,
        withinSeconds: Int,
        family: String?,
        nowMilliseconds: Long,
    ): Boolean {
        val dir = directory(context)
        val files = dir.listFiles { file -> file.name.endsWith(".json") }
            ?: return false
        val partition = partitionOf(
            actor.effective.kind.label, actor.effective.label,
            actor.policyKey,
        )
        val currentRevision = currentConfigStructuralRevision(context)
        return files.any { file ->
            if (file.length() > MAXIMUM_SNAPSHOT_BYTES) return@any false
            val record = runCatching { JSONObject(file.readText()) }
                .getOrNull() ?: return@any false
            val at = record.optLong("at", 0)
            if (at <= 0 || nowMilliseconds - at > withinSeconds * 1000L) {
                return@any false
            }
            if (partitionOf(
                    record.optString("actorKind"), record.optString("actor"),
                    record.optString("actorKey"),
                ) != partition
            ) {
                return@any false
            }
            val sections = record.optJSONObject("sections")
                ?: return@any false
            sectionSatisfies(sections, family, currentRevision)
        }
    }

    private fun sectionSatisfies(
        sections: JSONObject,
        family: String?,
        currentRevision: String?,
    ): Boolean {
        fun available(name: String): JSONObject? =
            sections.optJSONObject(name)?.takeIf {
                it.optBoolean("available", true)
            }
        return when (family) {
            "layoutMutation", "config", "customApps", "custom_apps" -> {
                val launcher = available("launcher") ?: return false
                val revision = launcher.optString("configRevision")
                revision.isNotEmpty() && revision == currentRevision
            }
            "notificationAct" -> available("notifications") != null
            "deviceControl", "device_control", "dataRead" ->
                available("device") != null
            "inputInjection", "uiControl", "ui_control" -> {
                val foreground = sections.optJSONObject("foreground")
                (foreground != null &&
                    foreground.optString("package").isNotEmpty()) ||
                    available("device") != null
            }
            else -> SECTIONS.any { available(it) != null }
        }
    }

    // ---- diff ------------------------------------------------------

    private fun diff(context: Context, request: JSONObject, actor: DikcizActor?): JSONObject {
        DikcizPrivileged.attach(context)
        val from: JSONObject
        val to: JSONObject
        if (request.has("fromId")) {
            val fromRecord = load(context, request.getString("fromId"), actor)
                ?: DikcizNativeCommands.failure(
                    DikcizNativeCommands.ERROR_NOT_FOUND, "Snapshot not found",
                )
            val toRecord = load(context, request.getString("toId"), actor)
                ?: DikcizNativeCommands.failure(
                    DikcizNativeCommands.ERROR_NOT_FOUND, "Snapshot not found",
                )
            val hidden = DikcizHiddenApps.visibleTo(context, actor)
            from = filterSections(fromRecord.getJSONObject("sections"), actor, hidden)
            to = filterSections(toRecord.getJSONObject("sections"), actor, hidden)
        } else {
            from = clientDocument(request.getJSONObject("from"))
            to = clientDocument(request.getJSONObject("to"))
        }
        return DikcizJsonDiff.diff(from, to)
    }

    private fun clientDocument(document: JSONObject): JSONObject {
        val bytes = DikcizCanonicalJson.canonicalize(document).toByteArray(Charsets.UTF_8)
        if (bytes.size > DikcizJsonDiff.MAXIMUM_CLIENT_DOCUMENT_BYTES) {
            DikcizNativeCommands.invalid(
                "Client document exceeds the ${DikcizJsonDiff.MAXIMUM_CLIENT_DOCUMENT_BYTES}-byte cap",
            )
        }
        return document
    }
}
