package org.fossify.home.dikciz

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

/**
 * Freeze/archive apps beyond the hide list (0.57.0 tranche C)
 * plus unused-app detection surfacing.
 *
 * Honest capability boundary: archive does not use the
 * Shizuku/root routes and Frecency is not a device owner, so
 * archive itself cannot force-stop, disable or suspend
 * another app (force-stop is the separate app action). "Archive"
 * here is launcher-level state with teeth inside Frecency: the
 * package leaves drawer, search, dock, groups, catalogue,
 * snapshot, notification projection and shortcut surfaces (it
 * joins the hidden-surface gate), drops out of frecency ranking,
 * and is restorable from Settings or `appArchive`. The app
 * itself keeps running and stays launchable outside Frecency;
 * UI and MCP results say so, never "frozen".
 *
 * Where Android offers its own archive API (API 35+
 * `PackageInstaller.requestArchive`, installer-of-record only),
 * `requestAndroidArchive=true` additionally asks Android to
 * archive. The outcome is reported as requested/failed with the
 * reason; only a later `isArchived` read verifies it, and
 * unarchive asks Android to restore first when the package is
 * actually Android-archived.
 *
 * Unused detection is surfacing only: candidates with reasons,
 * never an automatic archive. Signals are the same aggregates
 * frecency already uses (last-used lookback, launches in window)
 * plus install time; without usage access the result degrades
 * to install-age only and says so.
 */
internal object DikcizAppArchive {
    const val TYPE = "appArchive"
    val TYPES = setOf(TYPE)

    const val ACTION_LIST = "list"
    const val ACTION_ARCHIVE = "archive"
    const val ACTION_UNARCHIVE = "unarchive"
    const val ACTION_UNUSED = "unused"
    val ACTIONS = listOf(
        ACTION_LIST, ACTION_ARCHIVE, ACTION_UNARCHIVE, ACTION_UNUSED,
    )

    const val DEFAULT_UNUSED_DAYS = 60
    const val MINIMUM_UNUSED_DAYS = 7
    const val MAXIMUM_UNUSED_DAYS = 365
    /** New installs get a grace period before "unused" applies. */
    const val INSTALL_GRACE_DAYS = 14

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(
            TYPE, "frecency_app_archive",
            "Launcher-level app archive (freeze) beyond the hide list, and unused-app " +
                "detection. action=list: archived apps with archivedAt and Android-archive " +
                "state. action=archive/unarchive: move one package in/out of the archive; " +
                "archived apps leave every Frecency surface (drawer/search/dock/groups/" +
                "catalogue/snapshot/notifications/shortcuts) and frecency ranking. This is " +
                "NOT an Android freeze: without root/device-owner Frecency cannot stop or " +
                "disable another app, and the app stays launchable outside Frecency. " +
                "requestAndroidArchive=true additionally asks Android's archive API " +
                "(API 35+, installer-of-record only); the result reports requested/failed, " +
                "never verified. action=unused: surfacing only, candidates not used in " +
                "unusedDays (default 60) with reasons; nothing is archived automatically, " +
                "and without usage access only install age is used and reported. Hidden/" +
                "archived packages are excluded for actors without hidden authority. " +
                "Explicit command.appArchive grant only; archive/unarchive need the " +
                "launcher.frecency cell.",
            mapOf(
                "action" to JSONObject().put("type", "string")
                    .put("maxLength", 16)
                    .put("enum", JSONArray(ACTIONS)),
                "packageName" to JSONObject().put("type", "string")
                    .put("maxLength", 255),
                "requestAndroidArchive" to JSONObject()
                    .put("type", "boolean").put("default", false),
                "unusedDays" to JSONObject().put("type", "integer")
                    .put("minimum", MINIMUM_UNUSED_DAYS)
                    .put("maximum", MAXIMUM_UNUSED_DAYS)
                    .put("default", DEFAULT_UNUSED_DAYS),
                "limit" to JSONObject().put("type", "integer")
                    .put("minimum", 1).put("maximum", 200)
                    .put("default", 50),
                "offset" to JSONObject().put("type", "integer")
                    .put("minimum", 0).put("maximum", 1_000_000)
                    .put("default", 0),
            ),
            setOf("action"), readOnly = false,
        ),
    )

    fun validate(request: JSONObject) {
        val action = request.getString("action")
        val packageName = request.optString("packageName")
        when (action) {
            ACTION_ARCHIVE, ACTION_UNARCHIVE -> {
                if (!DikcizBridges.isPackageName(packageName)) {
                    DikcizNativeCommands.invalid(
                        "packageName is required and must be a package name",
                    )
                }
            }
            ACTION_LIST, ACTION_UNUSED -> {
                if (packageName.isNotEmpty()) {
                    DikcizNativeCommands.invalid(
                        "packageName applies to archive/unarchive only",
                    )
                }
                if (request.optBoolean("requestAndroidArchive", false)) {
                    DikcizNativeCommands.invalid(
                        "requestAndroidArchive applies to archive only",
                    )
                }
            }
            else -> DikcizNativeCommands.invalid("unknown action")
        }
        if (action == ACTION_UNARCHIVE &&
            request.optBoolean("requestAndroidArchive", false)
        ) {
            DikcizNativeCommands.invalid(
                "requestAndroidArchive applies to archive only; " +
                    "unarchive restores an Android-archived package " +
                    "automatically when needed",
            )
        }
        if (request.has("unusedDays") && action != ACTION_UNUSED) {
            DikcizNativeCommands.invalid(
                "unusedDays applies to action=unused only",
            )
        }
    }

    // ---- pure transitions (unit-tested) -----------------------------

    /** Archive [packageName]; idempotent, keeps the first timestamp. */
    internal fun archive(
        configuration: DikcizFrecencyConfiguration,
        packageName: String,
        nowMilliseconds: Long,
        androidArchiveRequested: Boolean = false,
    ): DikcizFrecencyConfiguration {
        val existing = configuration.archived
            .firstOrNull { it.packageName == packageName }
        val entry = existing?.copy(
            androidArchiveRequested = existing.androidArchiveRequested ||
                androidArchiveRequested,
        ) ?: DikcizArchivedApp(
            packageName, nowMilliseconds, androidArchiveRequested,
        )
        return configuration.copy(
            archived = configuration.archived
                .filter { it.packageName != packageName } + entry,
            // An archived app cannot also be a pin/tray member:
            // ranking state that names it would resurrect it on
            // unarchive in a place the owner no longer expects.
            pins = configuration.pins.filter {
                dikcizPackageOfComponent(it) != packageName &&
                    it != packageName
            },
            tempPins = configuration.tempPins.filter {
                dikcizPackageOfComponent(it.pin) != packageName &&
                    it.pin != packageName
            },
        )
    }

    internal fun unarchive(
        configuration: DikcizFrecencyConfiguration,
        packageName: String,
    ): DikcizFrecencyConfiguration = configuration.copy(
        archived = configuration.archived
            .filter { it.packageName != packageName },
    )

    /**
     * Packages that must never be archived from any surface:
     * Frecency itself (both packages), the Muse bridge target
     * while the bridge exists, and caller-supplied role holders
     * (home/dialer/sms/browser resolved by the Android layer).
     */
    internal fun protectedPackages(
        ownPackage: String,
        roleHolders: Set<String>,
    ): Set<String> = roleHolders + ownPackage +
        DikcizBridges.OWN_PACKAGES + DikcizBridges.MUSE_PACKAGE

    internal fun archiveRefusal(
        packageName: String,
        protected: Set<String>,
        installed: Boolean,
    ): String? = when {
        packageName in protected ->
            "protected_package: Frecency, Muse and current role " +
                "holders cannot be archived"
        !installed ->
            "package_not_installed: only installed launchable " +
                "apps can be archived"
        else -> null
    }

    // ---- unused detection (pure, unit-tested) -----------------------

    internal data class UnusedCandidateInput(
        val packageName: String,
        val label: String,
        val installedAtMilliseconds: Long,
        /** 0 = never seen in the lookback (or no usage access). */
        val lastUsedMilliseconds: Long,
        val launchesInWindow: Int,
        val systemApp: Boolean,
    )

    internal data class UnusedCandidate(
        val packageName: String,
        val label: String,
        val daysSinceUsed: Long?,
        val daysSinceInstalled: Long,
        val launchesInWindow: Int,
        val reasons: List<String>,
    )

    /**
     * Candidates are launchable, non-system apps past the install
     * grace period whose last use (or install, when never used)
     * is at least [unusedDays] ago. Pinned/hidden/archived/
     * protected packages are the caller's exclusion set: a pin is
     * an explicit keep, hidden/archived are already handled.
     * Sorted longest-unused first. Surfacing only.
     */
    internal fun unusedCandidates(
        inputs: List<UnusedCandidateInput>,
        excluded: Set<String>,
        unusedDays: Int,
        usageAvailable: Boolean,
        nowMilliseconds: Long,
    ): List<UnusedCandidate> {
        val day = DikcizFrecencyScoring.DAY_MILLISECONDS
        return inputs.mapNotNull { input ->
            if (input.packageName in excluded || input.systemApp) {
                return@mapNotNull null
            }
            val installedDays = if (input.installedAtMilliseconds > 0) {
                (nowMilliseconds - input.installedAtMilliseconds) / day
            } else {
                0L
            }
            if (installedDays < INSTALL_GRACE_DAYS) {
                return@mapNotNull null
            }
            val daysSinceUsed = if (usageAvailable &&
                input.lastUsedMilliseconds > 0
            ) {
                (nowMilliseconds - input.lastUsedMilliseconds) / day
            } else {
                null
            }
            val idleDays = daysSinceUsed ?: installedDays
            if (idleDays < unusedDays) return@mapNotNull null
            val reasons = mutableListOf<String>()
            when {
                !usageAvailable ->
                    reasons += "install_age_only_no_usage_access"
                daysSinceUsed == null ->
                    reasons += "never_used_in_lookback"
                else -> reasons += "not_used_in_${daysSinceUsed}d"
            }
            if (usageAvailable && input.launchesInWindow == 0) {
                reasons += "no_launches_in_window"
            }
            UnusedCandidate(
                packageName = input.packageName,
                label = input.label,
                daysSinceUsed = daysSinceUsed,
                daysSinceInstalled = installedDays,
                launchesInWindow = input.launchesInWindow,
                reasons = reasons,
            )
        }.sortedWith(
            compareByDescending<UnusedCandidate> {
                it.daysSinceUsed ?: it.daysSinceInstalled
            }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.label },
        )
    }

    // ---- Android layer ----------------------------------------------

    fun execute(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val action = request.getString("action")
        return when (action) {
            ACTION_LIST -> list(context, request, actor)
            ACTION_UNUSED -> unused(context, request, actor)
            ACTION_ARCHIVE -> archiveCommand(context, request, actor)
            ACTION_UNARCHIVE -> unarchiveCommand(context, request, actor)
            else -> DikcizNativeCommands.invalid()
        }
    }

    private fun loadConfiguration(context: Context): HomeConfiguration =
        HomeConfigStore(context).loadOrCreate()

    private fun archivedJson(
        context: Context,
        entry: DikcizArchivedApp,
        label: String?,
    ): JSONObject = JSONObject()
        .put("packageName", entry.packageName)
        .put("label", label ?: JSONObject.NULL)
        .put(
            "archivedAtEpochMilliseconds",
            entry.archivedAtEpochMilliseconds,
        )
        .put("androidArchiveRequested", entry.androidArchiveRequested)
        .put(
            "androidArchived",
            androidArchivedState(context, entry.packageName)
                ?: JSONObject.NULL,
        )
        .put("launcherArchiveOnly", true)

    private fun list(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        // The archive list names hidden-surface packages: same
        // authority rule as includeHidden.
        DikcizActorPipeline.requireHiddenAuthority(actor)
        val configuration = loadConfiguration(context)
        val labels = DikcizAppCatalogue.load(
            context.packageManager, context.packageName,
        ).associate { it.component.packageName to it.label }
        val entries = configuration.frecency.archived
            .sortedBy { it.archivedAtEpochMilliseconds }
        return DikcizNativeCommands.page(entries, request) { entry ->
            archivedJson(context, entry, labels[entry.packageName])
        }.put("action", ACTION_LIST)
            .put(
                "note",
                "Launcher-level archive: apps leave every Frecency " +
                    "surface but keep running and stay launchable " +
                    "outside Frecency. androidArchived is null " +
                    "when Android cannot report it.",
            )
    }

    private fun unused(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val unusedDays = request.optInt(
            "unusedDays", DEFAULT_UNUSED_DAYS,
        )
        val configuration = loadConfiguration(context)
        val frecency = configuration.frecency
        val hiddenVisible = DikcizHiddenApps.visibleTo(context, actor)
        val applications = DikcizAppCatalogue.load(
            context.packageManager, context.packageName,
        ).filter { it.component.packageName !in hiddenVisible }
        val detailed = DikcizAppUsage.detailed(
            context,
            windowDays = frecency.windowDays,
            includePrevious = false,
            lookbackDays = maxOf(unusedDays, frecency.windowDays),
        )
        val packageManager = context.packageManager
        val inputs = applications
            .distinctBy { it.component.packageName }
            .map { application ->
                val packageName = application.component.packageName
                val info = runCatching {
                    packageManager.getPackageInfo(packageName, 0)
                }.getOrNull()
                val flags = info?.applicationInfo?.flags ?: 0
                UnusedCandidateInput(
                    packageName = packageName,
                    label = application.label,
                    installedAtMilliseconds =
                        info?.firstInstallTime ?: 0L,
                    lastUsedMilliseconds =
                        detailed.lastUsedByPackage[packageName] ?: 0L,
                    launchesInWindow =
                        detailed.current[packageName]?.launches ?: 0,
                    systemApp =
                        flags and ApplicationInfo.FLAG_SYSTEM != 0,
                )
            }
        val pinnedPackages = (frecency.pins + frecency.tempPins.map { it.pin })
            .mapNotNull { dikcizPackageOfComponent(it) ?: it }
            .toSet()
        val excluded = pinnedPackages + frecency.hiddenPackages +
            protectedPackages(context.packageName, roleHolders(context))
        val candidates = unusedCandidates(
            inputs, excluded, unusedDays,
            usageAvailable = detailed.available,
            nowMilliseconds = System.currentTimeMillis(),
        )
        return DikcizNativeCommands.page(candidates, request) { candidate ->
            JSONObject()
                .put("packageName", candidate.packageName)
                .put("label", candidate.label)
                .put(
                    "daysSinceUsed",
                    candidate.daysSinceUsed ?: JSONObject.NULL,
                )
                .put("daysSinceInstalled", candidate.daysSinceInstalled)
                .put("launchesInWindow", candidate.launchesInWindow)
                .put("reasons", JSONArray(candidate.reasons))
        }.put("action", ACTION_UNUSED)
            .put("unusedDays", unusedDays)
            .put("usageAvailable", detailed.available)
            .put(
                "note",
                "Surfacing only: nothing was archived. Archive a " +
                    "candidate explicitly with action=archive.",
            )
    }

    private fun archiveCommand(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val packageName = request.getString("packageName")
        val installed = isLaunchable(context, packageName)
        archiveRefusal(
            packageName,
            protectedPackages(context.packageName, roleHolders(context)),
            installed,
        )?.let { refusal ->
            throw DikcizAutomationRequestException(
                "app_archive_refused", refusal,
            )
        }
        val requestAndroid = request.optBoolean(
            "requestAndroidArchive", false,
        )
        var androidResult: JSONObject? = null
        if (requestAndroid) {
            androidResult = requestAndroidArchive(context, packageName)
        }
        val now = System.currentTimeMillis()
        val store = HomeConfigStore(context)
        val updated = store.withConfigurationLock {
            val configuration = store.loadOrCreate()
            val next = configuration.copy(
                frecency = archive(
                    configuration.frecency, packageName, now,
                    androidArchiveRequested =
                        androidResult?.optString("state") == "requested",
                ),
            )
            store.save(next, undoContext(actor, "archive $packageName"))
            next
        }
        DikcizHiddenApps.remember(updated.frecency.hiddenPackages)
        val entry = updated.frecency.archived
            .first { it.packageName == packageName }
        return archivedJson(context, entry, labelOf(context, packageName))
            .put("action", ACTION_ARCHIVE)
            .put("state", "archived_in_frecency")
            .apply {
                androidResult?.let { put("androidArchive", it) }
            }
            .put(
                "note",
                "Hidden from every Frecency surface and frecency " +
                    "ranking. Not frozen: the app keeps running " +
                    "and stays launchable outside Frecency.",
            )
    }

    private fun unarchiveCommand(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val packageName = request.getString("packageName")
        var androidResult: JSONObject? = null
        if (androidArchivedState(context, packageName) == true) {
            androidResult = requestAndroidUnarchive(context, packageName)
        }
        val store = HomeConfigStore(context)
        val wasArchived = store.withConfigurationLock {
            val configuration = store.loadOrCreate()
            val was = packageName in
                configuration.frecency.archivedPackages
            if (was) {
                val next = configuration.copy(
                    frecency = unarchive(
                        configuration.frecency, packageName,
                    ),
                )
                store.save(
                    next, undoContext(actor, "unarchive $packageName"),
                )
                DikcizHiddenApps.remember(
                    next.frecency.hiddenPackages,
                )
            }
            was
        }
        return JSONObject()
            .put("action", ACTION_UNARCHIVE)
            .put("packageName", packageName)
            .put(
                "state",
                if (wasArchived) "unarchived" else "was_not_archived",
            )
            .apply {
                androidResult?.let { put("androidUnarchive", it) }
            }
    }

    private fun undoContext(
        actor: DikcizActor?,
        summary: String,
    ): DikcizUndoContext {
        val effective = actor?.effective
        return DikcizUndoContext(
            actorLabel = effective?.id ?: "appArchive",
            actorKind = when (effective?.kind) {
                DikcizActorKind.OwnerUi -> "ownerUi"
                DikcizActorKind.OwnerToken -> "ownerToken"
                DikcizActorKind.ScopedToken -> "scopedToken"
                else -> "ownerUi"
            },
            commandType = TYPE,
            summary = summary,
            owner = effective?.isOwner == true,
        )
    }

    private fun isLaunchable(context: Context, packageName: String): Boolean =
        DikcizAppCatalogue.load(context.packageManager, context.packageName)
            .any { it.component.packageName == packageName }

    private fun labelOf(context: Context, packageName: String): String? =
        DikcizAppCatalogue.load(context.packageManager, context.packageName)
            .firstOrNull { it.component.packageName == packageName }
            ?.label

    /** Current HOME/dialer/sms/browser holders, best effort. */
    internal fun roleHolders(context: Context): Set<String> {
        val packageManager = context.packageManager
        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:")),
            Intent(
                Intent.ACTION_VIEW,
                android.net.Uri.parse("https://example.invalid"),
            ),
        )
        return intents.mapNotNull { intent ->
            runCatching {
                packageManager.resolveActivity(
                    intent, PackageManager.MATCH_DEFAULT_ONLY,
                )?.activityInfo?.packageName
            }.getOrNull()
        }.toSet()
    }

    /**
     * Android-archived state, or null when Android cannot report
     * it (pre-API-35, package gone, or query refused). Never
     * guessed from the launcher archive flag.
     */
    internal fun androidArchivedState(
        context: Context,
        packageName: String,
    ): Boolean? {
        if (Build.VERSION.SDK_INT < 35) return null
        return runCatching {
            val info = context.packageManager
                .getApplicationInfo(packageName, 0)
            info.isArchived
        }.getOrNull()
    }

    private fun archiveStatusIntent(
        context: Context,
        packageName: String,
    ): PendingIntent {
        val intent = Intent(context, DikcizArchiveResultReceiver::class.java)
            .setAction(DikcizArchiveResultReceiver.ACTION)
            .putExtra(
                DikcizArchiveResultReceiver.EXTRA_PACKAGE, packageName,
            )
        return PendingIntent.getBroadcast(
            context,
            packageName.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_MUTABLE,
        )
    }

    // detekt: platform boundary - any PackageInstaller runtime failure is reported as state=failed with class/message, never escapes to caller
    @Suppress("TooGenericExceptionCaught")
    internal fun requestAndroidArchive(
        context: Context,
        packageName: String,
    ): JSONObject {
        if (Build.VERSION.SDK_INT < 35) {
            return JSONObject().put("state", "unavailable")
                .put("reason", "android_archive_requires_api_35")
        }
        return try {
            context.packageManager.packageInstaller.requestArchive(
                packageName, archiveStatusIntent(context, packageName)
                    .intentSender,
            )
            JSONObject().put("state", "requested")
                .put(
                    "note",
                    "Android decides; only the installer of record " +
                        "can archive. Verify later with action=list " +
                        "(androidArchived).",
                )
        } catch (exception: RuntimeException) {
            JSONObject().put("state", "failed")
                .put(
                    "reason",
                    exception.javaClass.simpleName + ": " +
                        (exception.message?.take(200) ?: ""),
                )
        }
    }

    // detekt: platform boundary - any PackageInstaller runtime failure is reported as state=failed with class/message, never escapes to caller
    @Suppress("TooGenericExceptionCaught")
    internal fun requestAndroidUnarchive(
        context: Context,
        packageName: String,
    ): JSONObject {
        if (Build.VERSION.SDK_INT < 35) {
            return JSONObject().put("state", "unavailable")
                .put("reason", "android_archive_requires_api_35")
        }
        return try {
            context.packageManager.packageInstaller.requestUnarchive(
                packageName, archiveStatusIntent(context, packageName)
                    .intentSender,
            )
            JSONObject().put("state", "requested")
                .put(
                    "note",
                    "Android restores the app; it may need network " +
                        "and the installer of record.",
                )
        } catch (exception: RuntimeException) {
            JSONObject().put("state", "failed")
                .put(
                    "reason",
                    exception.javaClass.simpleName + ": " +
                        (exception.message?.take(200) ?: ""),
                )
        }
    }
}
